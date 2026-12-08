package aether;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Persistent user settings (plain .properties file). */
public final class Settings {
    private final Properties p = new Properties();
    private final Path file = Dirs.data().resolve("settings.properties");

    public Settings() {
        if (Files.exists(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                p.load(in);
            } catch (IOException ignored) {
            }
        }
    }

    public String get(String key, String def) {
        return p.getProperty(key, def);
    }

    public boolean getBool(String key, boolean def) {
        return Boolean.parseBoolean(p.getProperty(key, String.valueOf(def)));
    }

    public synchronized void set(String key, String value) {
        if (value == null) p.remove(key); else p.setProperty(key, value);
        save();
    }

    public void set(String key, boolean value) {
        set(key, String.valueOf(value));
    }

    private void save() {
        try (OutputStream out = Files.newOutputStream(file)) {
            p.store(out, "Aether Audio settings");
        } catch (IOException ignored) {
        }
    }

    // -------- typed helpers
    public Path dir(String key) {
        String def = Dirs.defaultWork(key.replace("Dir", "")).toString();
        Path d = Path.of(get(key, def));
        Dirs.mk(d);
        return d;
    }
}
