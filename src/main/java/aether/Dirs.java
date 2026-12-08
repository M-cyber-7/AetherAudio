package aether;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Where the app keeps its settings, engine copy, temp files and (by default) models and results. */
public final class Dirs {
    private static Path data;
    private static Path work;

    private Dirs() {}

    public static synchronized void init() {
        if (data != null) return;
        String override = System.getProperty("aether.home");
        if (override != null && !override.isEmpty()) {
            data = Paths.get(override);
            work = data;
        } else {
            Path portable = jarDir().resolve("aether-data");
            data = Files.isDirectory(portable) ? portable : Paths.get(System.getProperty("user.home"), ".aether-audio");
            work = Paths.get(System.getProperty("user.home"), "AetherAudio");
        }
        mk(data);
        mk(data.resolve("temp"));
        mk(data.resolve("engine"));
    }

    public static Path data() { init(); return data; }
    public static Path temp() { init(); return data.resolve("temp"); }
    public static Path engineDir() { init(); return data.resolve("engine"); }
    public static Path logFile() { init(); return data.resolve("aether.log"); }

    /** Default folder for models/output/downloads. A "models" folder next to the jar wins for models. */
    public static Path defaultWork(String name) {
        init();
        if (name.equals("models")) {
            Path beside = jarDir().resolve("models");
            if (Files.isDirectory(beside)) return beside;
        }
        return work.resolve(name);
    }

    public static Path jarDir() {
        try {
            Path p = Paths.get(Dirs.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return Files.isDirectory(p) ? p : p.getParent();
        } catch (URISyntaxException | RuntimeException e) {
            return Paths.get(".").toAbsolutePath();
        }
    }

    public static void mk(Path p) {
        try {
            Files.createDirectories(p);
        } catch (IOException ignored) {
        }
    }
}
