package aether;

import javax.swing.JFileChooser;
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.FileDialog;
import java.awt.Frame;
import java.awt.SecondaryLoop;
import java.awt.Toolkit;
import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Asking for files and folders. On Windows with Java 22+ this is the File Explorer window; elsewhere (and should
 * that ever fail) it is what Java offers: FileDialog for files, its own chooser for folders.
 * Call on the event thread; the app keeps drawing while a window is open.
 */
final class Pickers {
    private static boolean open;

    private Pickers() {
    }

    /** The chosen folder, or null. */
    static File folder(Component parent, String title, File start) {
        if (open) return null;
        open = true;
        try {
            List<File> chosen = system(title, start, true, false, new String[0]);
            if (chosen != null) return chosen.isEmpty() ? null : chosen.get(0);
            Frame frame = parent instanceof Frame ? (Frame) parent : null;
            if (mac() && frame != null) {                      // the Finder's own folder window
                String old = System.getProperty("apple.awt.fileDialogForDirectories");
                System.setProperty("apple.awt.fileDialogForDirectories", "true");
                try {
                    FileDialog fd = new FileDialog(frame, title, FileDialog.LOAD);
                    if (start != null && start.isDirectory()) fd.setDirectory(start.getAbsolutePath());
                    fd.setVisible(true);
                    return fd.getFile() == null ? null : new File(fd.getDirectory(), fd.getFile());
                } finally {
                    if (old == null) System.clearProperty("apple.awt.fileDialogForDirectories");
                    else System.setProperty("apple.awt.fileDialogForDirectories", old);
                }
            }
            JFileChooser fc = new JFileChooser(start);
            fc.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            fc.setDialogTitle(title);
            return fc.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION ? fc.getSelectedFile() : null;
        } finally {
            open = false;
        }
    }

    /**
     * The chosen files, empty when cancelled.
     *
     * @param filters pairs of name and pattern, such as "Models", "*.th;*.yaml"; none shows all files
     */
    static List<File> files(Frame parent, String title, File start, boolean several, String... filters) {
        if (open) return List.of();
        open = true;
        try {
            List<File> chosen = system(title, start, false, several, filters);
            if (chosen != null) return chosen;
            FileDialog fd = new FileDialog(parent, title, FileDialog.LOAD);
            fd.setMultipleMode(several);
            if (start != null && start.isDirectory()) fd.setDirectory(start.getAbsolutePath());
            if (filters.length > 1 && windows()) fd.setFile(filters[1]);           // how Windows takes a filter here
            else if (filters.length > 1) fd.setFilenameFilter((dir, name) -> matches(name, filters[1]));  // macOS, Linux
            fd.setVisible(true);
            return List.of(fd.getFiles());
        } finally {
            open = false;
        }
    }

    private static boolean windows() {
        return System.getProperty("os.name").startsWith("Windows");
    }

    private static boolean mac() {
        return System.getProperty("os.name").toLowerCase().contains("mac");
    }

    /** True when {@code name} fits a pattern list such as "*.th;*.yaml" (case ignored). */
    static boolean matches(String name, String patterns) {
        String lower = name.toLowerCase();
        for (String p : patterns.split(";")) {
            p = p.trim().toLowerCase();
            if (p.equals("*.*") || p.equals("*") || (p.startsWith("*.") && lower.endsWith(p.substring(1)))) return true;
        }
        return false;
    }

    /** The File Explorer window: what was chosen, or null when it is not available here. */
    private static List<File> system(String title, File start, boolean folder, boolean several, String[] filters) {
        if (!windows() || Runtime.version().feature() < 22) return null;
        try {
            Method pick = Class.forName("aether.WinPicker").getDeclaredMethod("pick", String.class, String.class,
                    boolean.class, boolean.class, String[].class);
            pick.setAccessible(true);
            String from = start != null && start.isDirectory() ? start.getAbsolutePath() : null;
            Object[] answer = new Object[2];                   // {paths, failure}
            SecondaryLoop loop = EventQueue.isDispatchThread() ? Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop() : null;
            Thread window = new Thread(() -> {
                try {
                    answer[0] = pick.invoke(null, title, from, folder, several, filters);
                } catch (Throwable e) {
                    answer[1] = e.getCause() != null ? e.getCause() : e;
                } finally {
                    if (loop != null) loop.exit();
                }
            }, "aether-file-window");
            window.setDaemon(true);
            if (loop != null) {
                EventQueue.invokeLater(window::start);         // starts once the loop below is running
                loop.enter();
            } else {
                window.start();
            }
            window.join();
            if (answer[1] != null) throw (Throwable) answer[1];
            List<File> out = new ArrayList<>();
            for (String path : (String[]) answer[0]) out.add(new File(path));
            return out;
        } catch (Throwable e) {                                // not built in, or Windows said no
            System.err.println("File Explorer window unavailable: " + e);
            return null;
        }
    }
}
