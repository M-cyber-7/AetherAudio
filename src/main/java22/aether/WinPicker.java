package aether;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

/**
 * The File Explorer "Open" / "Select Folder" window (IFileOpenDialog). Java's own FileDialog shows the small
 * pre-Vista window instead, and has none for folders.
 * Needs Java 22 or newer, so it is compiled separately and only ever loaded by name from {@link Pickers}.
 */
final class WinPicker {
    private static final int PICK_FOLDERS = 0x20, FILE_SYSTEM_ONLY = 0x40, KEEP_WORKING_DIR = 0x8,
            SEVERAL = 0x200, MUST_EXIST = 0x1000;
    private static final int CANCELLED = 0x800704C7;
    private static final int FILE_SYSTEM_PATH = 0x80058000;
    // positions in the COM method tables
    private static final int RELEASE = 2, SHOW = 3, SET_FILE_TYPES = 4, SET_OPTIONS = 9, GET_OPTIONS = 10, SET_FOLDER = 12,
            SET_TITLE = 17, GET_RESULTS = 27, GET_DISPLAY_NAME = 5, GET_COUNT = 7, GET_ITEM_AT = 8;

    private static final Linker LINKER = Linker.nativeLinker();

    private WinPicker() {
    }

    /**
     * Shows the window and returns what was chosen (nothing when cancelled). Blocks; call it on a thread of its own.
     *
     * @param filters pairs of name and pattern, such as {"Pictures", "*.png;*.jpg"}; empty for all files
     */
    static String[] pick(String title, String startFolder, boolean folder, boolean several, String[] filters) throws Throwable {
        try (Arena arena = Arena.ofConfined()) {
            SymbolLookup ole = SymbolLookup.libraryLookup("ole32.dll", arena);
            SymbolLookup shell = SymbolLookup.libraryLookup("shell32.dll", arena);
            MethodHandle initialize = function(ole, "CoInitializeEx", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT));
            MethodHandle uninitialize = function(ole, "CoUninitialize", FunctionDescriptor.ofVoid());
            MethodHandle create = function(ole, "CoCreateInstance",
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS));
            MethodHandle free = function(ole, "CoTaskMemFree", FunctionDescriptor.ofVoid(ADDRESS));
            MethodHandle itemFromPath = function(shell, "SHCreateItemFromParsingName",
                    FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS, ADDRESS));

            int started = (int) initialize.invoke(MemorySegment.NULL, 0x2 | 0x4);       // single-threaded apartment
            if (started < 0) throw new IllegalStateException("CoInitializeEx " + Integer.toHexString(started));
            MemorySegment dialog = null;
            try {
                MemorySegment out = arena.allocate(ADDRESS);
                check((int) create.invoke(guid(arena, "DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7"), MemorySegment.NULL, 1,
                        guid(arena, "D57C7288-D4AD-4768-BE02-9D969532D960"), out), "CoCreateInstance");
                dialog = out.get(ADDRESS, 0);

                MemorySegment options = arena.allocate(JAVA_INT);
                check(call(dialog, GET_OPTIONS, options), "GetOptions");
                check((int) method(dialog, SET_OPTIONS, JAVA_INT).invoke(dialog,
                        options.get(JAVA_INT, 0) | FILE_SYSTEM_ONLY | KEEP_WORKING_DIR | (folder ? PICK_FOLDERS : MUST_EXIST)
                                | (several ? SEVERAL : 0)), "SetOptions");
                call(dialog, SET_TITLE, wide(arena, title));
                if (filters.length > 1) {
                    MemorySegment types = arena.allocate(ADDRESS, filters.length);          // {name, pattern} structs
                    for (int i = 0; i < filters.length; i++) types.setAtIndex(ADDRESS, i, wide(arena, filters[i]));
                    check((int) method(dialog, SET_FILE_TYPES, JAVA_INT, ADDRESS).invoke(dialog, filters.length / 2, types), "SetFileTypes");
                }
                if (startFolder != null) {
                    MemorySegment item = arena.allocate(ADDRESS);
                    int found = (int) itemFromPath.invoke(wide(arena, startFolder), MemorySegment.NULL,
                            guid(arena, "43826D1E-E718-42EE-BC55-A1E261C37BFE"), item);
                    if (found >= 0) {
                        MemorySegment from = item.get(ADDRESS, 0);
                        call(dialog, SET_FOLDER, from);
                        release(from);
                    }
                }

                int shown = call(dialog, SHOW, ourFrontWindow(arena));
                if (shown == CANCELLED) return new String[0];
                check(shown, "Show");

                MemorySegment result = arena.allocate(ADDRESS);
                check(call(dialog, GET_RESULTS, result), "GetResults");
                MemorySegment items = result.get(ADDRESS, 0);
                MemorySegment number = arena.allocate(JAVA_INT);
                check(call(items, GET_COUNT, number), "GetCount");
                String[] paths = new String[number.get(JAVA_INT, 0)];
                for (int i = 0; i < paths.length; i++) {
                    MemorySegment one = arena.allocate(ADDRESS);
                    check((int) method(items, GET_ITEM_AT, JAVA_INT, ADDRESS).invoke(items, i, one), "GetItemAt");
                    MemorySegment item = one.get(ADDRESS, 0);
                    MemorySegment name = arena.allocate(ADDRESS);
                    int named = (int) method(item, GET_DISPLAY_NAME, JAVA_INT, ADDRESS).invoke(item, FILE_SYSTEM_PATH, name);
                    release(item);
                    check(named, "GetDisplayName");
                    MemorySegment text = name.get(ADDRESS, 0);
                    paths[i] = text.reinterpret(65536).getString(0, StandardCharsets.UTF_16LE);
                    free.invoke(text);
                }
                release(items);
                return paths;
            } finally {
                if (dialog != null) release(dialog);
                uninitialize.invoke();
            }
        }
    }

    /** The app's window the user just clicked in, so the folder window sits on top of it and blocks it. */
    private static MemorySegment ourFrontWindow(Arena arena) throws Throwable {
        SymbolLookup user = SymbolLookup.libraryLookup("user32.dll", arena);
        SymbolLookup kernel = SymbolLookup.libraryLookup("kernel32.dll", arena);
        MemorySegment front = (MemorySegment) function(user, "GetForegroundWindow", FunctionDescriptor.of(ADDRESS)).invoke();
        MemorySegment owner = arena.allocate(JAVA_INT);
        function(user, "GetWindowThreadProcessId", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS)).invoke(front, owner);
        int us = (int) function(kernel, "GetCurrentProcessId", FunctionDescriptor.of(JAVA_INT)).invoke();
        return owner.get(JAVA_INT, 0) == us ? front : MemorySegment.NULL;
    }

    private static MethodHandle function(SymbolLookup library, String name, FunctionDescriptor type) {
        return LINKER.downcallHandle(library.find(name).orElseThrow(), type);
    }

    /** A method of a COM object returning an HRESULT; {@code args} are the parameters after "this". */
    private static MethodHandle method(MemorySegment object, int index, MemoryLayout... args) {
        MemorySegment table = object.reinterpret(ADDRESS.byteSize()).get(ADDRESS, 0).reinterpret((index + 1) * ADDRESS.byteSize());
        MemoryLayout[] all = new MemoryLayout[args.length + 1];
        all[0] = ADDRESS;
        System.arraycopy(args, 0, all, 1, args.length);
        return LINKER.downcallHandle(table.getAtIndex(ADDRESS, index), FunctionDescriptor.of(JAVA_INT, all));
    }

    private static int call(MemorySegment object, int index, MemorySegment argument) throws Throwable {
        return (int) method(object, index, ADDRESS).invoke(object, argument);
    }

    private static void release(MemorySegment object) throws Throwable {
        int ignored = (int) method(object, RELEASE).invoke(object);
    }

    private static void check(int result, String what) {
        if (result < 0) throw new IllegalStateException(what + " failed: 0x" + Integer.toHexString(result));
    }

    private static MemorySegment wide(Arena arena, String text) {
        return arena.allocateFrom(text, StandardCharsets.UTF_16LE);
    }

    private static MemorySegment guid(Arena arena, String text) {
        UUID id = UUID.fromString(text);
        long high = id.getMostSignificantBits(), low = id.getLeastSignificantBits();
        MemorySegment g = arena.allocate(16, 4);
        g.set(JAVA_INT, 0, (int) (high >>> 32));
        g.set(java.lang.foreign.ValueLayout.JAVA_SHORT, 4, (short) (high >>> 16));
        g.set(java.lang.foreign.ValueLayout.JAVA_SHORT, 6, (short) high);
        g.set(JAVA_LONG.withByteAlignment(4), 8, Long.reverseBytes(low));       // the last 8 bytes are in written order
        return g;
    }
}
