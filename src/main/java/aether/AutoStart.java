package aether;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * "Start when the computer starts", for the signed-in user only (no administrator rights):
 * <ul>
 * <li>Windows: a value under HKCU\...\CurrentVersion\Run (also listed in Task Manager &gt; Startup apps)</li>
 * <li>macOS: a launch agent in ~/Library/LaunchAgents</li>
 * <li>Linux: a .desktop file in ~/.config/autostart</li>
 * </ul>
 * The entry names the .exe or .jar where it is now; if the app is moved, the entry is rewritten the next time it runs.
 */
final class AutoStart {
    private AutoStart() {}

    private static final String NAME = "Aether Audio";
    private static final String RUN_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run";

    private static String os() {
        return System.getProperty("os.name", "").toLowerCase();
    }

    private static boolean windows() {
        return os().startsWith("windows");
    }

    private static boolean mac() {
        return os().contains("mac");
    }

    /** The program and arguments that open this copy of the app, or null when it is not running from a .jar or .exe. */
    static List<String> command() {
        try {
            Path app = Paths.get(AutoStart.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            String name = app.getFileName().toString().toLowerCase();
            if (windows() && name.endsWith(".exe")) return List.of(app.toString());
            if (!name.endsWith(".jar")) return null;
            Path java = Paths.get(System.getProperty("java.home"), "bin", windows() ? "javaw.exe" : "java");
            return List.of(java.toString(), "-jar", app.toString());
        } catch (URISyntaxException | RuntimeException e) {
            return null;
        }
    }

    /** The command as one line, as the Windows Run key wants it. */
    static String commandLine(List<String> command) {
        StringBuilder s = new StringBuilder();
        for (String part : command) {
            if (s.length() > 0) s.append(' ');
            s.append(part.equals("-jar") ? part : "\"" + part + "\"");
        }
        return s.toString();
    }

    private static Path file() {
        String home = System.getProperty("user.home");
        return mac() ? Paths.get(home, "Library", "LaunchAgents", "com.aetheraudio.app.plist")
                : Paths.get(home, ".config", "autostart", "aether-audio.desktop");
    }

    /** Whether the computer is set to start the app (asks the system, so changes made there are seen). */
    static boolean isOn() {
        if (!windows()) return Files.exists(file());
        try {
            return reg("query", RUN_KEY, "/v", NAME) == 0;
        } catch (IOException e) {
            return false;
        }
    }

    static void set(boolean on) throws IOException {
        List<String> command = command();
        if (on && command == null) throw new IOException("This only works when the app runs from its .jar or .exe file.");
        if (windows()) {
            if (on) {
                // imported from a file: no quoting rules of a command line to get wrong, and any letters in the path work
                Path f = Dirs.temp().resolve("autostart.reg");
                Files.write(f, ('\ufeff' + regText(commandLine(command))).getBytes(StandardCharsets.UTF_16LE));
                int code = reg("import", f.toString());
                Files.deleteIfExists(f);
                if (code != 0) throw new IOException("Windows did not accept the startup entry.");
            } else if (isOn() && reg("delete", RUN_KEY, "/v", NAME, "/f") != 0) {
                throw new IOException("Windows did not remove the startup entry.");
            }
            return;
        }
        Path f = file();
        if (!on) {
            Files.deleteIfExists(f);
            return;
        }
        Files.createDirectories(f.getParent());
        Files.writeString(f, mac() ? plist(command) : desktop(command), StandardCharsets.UTF_8);
    }

    /** The registry file that adds the Run value. */
    static String regText(String commandLine) {
        String escaped = commandLine.replace("\\", "\\\\").replace("\"", "\\\"");
        return "Windows Registry Editor Version 5.00\r\n\r\n"
                + "[HKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Run]\r\n"
                + "\"" + NAME + "\"=\"" + escaped + "\"\r\n";
    }

    static String plist(List<String> command) {
        StringBuilder args = new StringBuilder();
        for (String part : command) {
            args.append("        <string>")
                    .append(part.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"))
                    .append("</string>\n");
        }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n"
                + "<plist version=\"1.0\">\n<dict>\n"
                + "    <key>Label</key>\n    <string>com.aetheraudio.app</string>\n"
                + "    <key>ProgramArguments</key>\n    <array>\n" + args + "    </array>\n"
                + "    <key>RunAtLoad</key>\n    <true/>\n"
                + "</dict>\n</plist>\n";
    }

    static String desktop(List<String> command) {
        StringBuilder exec = new StringBuilder();
        for (String part : command) {
            if (exec.length() > 0) exec.append(' ');
            String safe = part.replace("\\", "\\\\\\\\").replace("\"", "\\\\\"").replace("`", "\\\\`")
                    .replace("$", "\\\\$").replace("%", "%%");
            exec.append('"').append(safe).append('"');
        }
        return "[Desktop Entry]\nType=Application\nName=" + NAME + "\nExec=" + exec + "\nTerminal=false\n";
    }

    /** Runs Windows' own reg.exe (by its full path) and returns its exit code. */
    private static int reg(String... args) throws IOException {
        String root = System.getenv("SystemRoot");
        List<String> command = new ArrayList<>();
        command.add((root == null ? "C:\\Windows" : root) + "\\System32\\reg.exe");
        command.addAll(List.of(args));
        Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
        p.getInputStream().readAllBytes();
        try {
            if (!p.waitFor(20, TimeUnit.SECONDS)) {
                p.destroy();
                throw new IOException("reg.exe did not answer.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted.");
        }
        return p.exitValue();
    }
}
