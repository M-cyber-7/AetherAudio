package aether;

import javax.swing.SwingUtilities;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Bridge to the Python side. The AI models (PyTorch) cannot run inside Java, so this class starts
 * the bundled aether_engine.py with the user's Python and talks to it with JSON lines.
 */
public final class Engine {
    public interface Listener {
        void event(Map<String, Object> ev);   // called on the Swing thread
        void finished(int exitCode);          // called on the Swing thread
    }

    /** Handle for a running separation / download. */
    public final class Run {
        private final Process process;
        private final Path flag;

        private Run(Process process, Path flag) {
            this.process = process;
            this.flag = flag;
        }

        /** Ask politely first (the engine cleans up), then force-stop after a while. */
        public void cancel() {
            try {
                Files.writeString(flag, "cancel");
            } catch (IOException ignored) {
            }
            Thread t = new Thread(() -> {
                try {
                    if (!process.waitFor(20, TimeUnit.SECONDS)) process.destroyForcibly();
                } catch (InterruptedException ignored) {
                }
            }, "aether-cancel");
            t.setDaemon(true);
            t.start();
        }

        public boolean alive() {
            return process.isAlive();
        }
    }

    private static final boolean WINDOWS = System.getProperty("os.name").toLowerCase().contains("win");
    private static final String[] EXTRA_BIN = {"/opt/homebrew/bin", "/usr/local/bin", "/usr/bin", "/snap/bin", "/bin"};

    private final Settings settings;
    private final Consumer<String> log;
    private final AtomicInteger counter = new AtomicInteger();
    private final List<Process> live = new ArrayList<>();
    private volatile List<String> python;          // command prefix, e.g. ["py","-3"] or ["/usr/bin/python3"]
    private Path script;

    public Engine(Settings settings, Consumer<String> log) {
        this.settings = settings;
        this.log = log;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            synchronized (live) {
                for (Process p : live) p.destroyForcibly();
            }
        }));
    }

    /** Takes over the Python that another Engine instance already found (used when the window is rebuilt). */
    public void adopt(Engine other) {
        this.python = other.python;
    }

    // ------------------------------------------------------------------ python discovery
    public List<String> python() {
        return python;
    }

    public String pythonText() {
        return python == null ? null : String.join(" ", python);
    }

    /** Finds a working Python. Returns false when none was found. */
    public synchronized boolean detectPython() {
        python = null;
        List<List<String>> candidates = new ArrayList<>();
        String chosen = settings.get("pythonPath", "").trim();
        if (!chosen.isEmpty()) candidates.add(List.of(chosen));
        String env = System.getenv("AETHER_PYTHON");
        if (env != null && !env.isBlank()) candidates.add(List.of(env));
        // the private environment created by the Guide's setup steps
        Path home = Path.of(System.getProperty("user.home"));
        Path venvPy = WINDOWS ? home.resolve("aether-venv").resolve("Scripts").resolve("python.exe")
                : home.resolve("aether-venv").resolve("bin").resolve("python");
        if (Files.isRegularFile(venvPy)) candidates.add(List.of(venvPy.toString()));
        if (WINDOWS) {
            candidates.add(List.of("py", "-3"));
            candidates.add(List.of("python"));
            candidates.add(List.of("python3"));
        } else {
            candidates.add(List.of("python3"));
            candidates.add(List.of("python"));
            for (String d : EXTRA_BIN) candidates.add(List.of(d + "/python3"));
        }
        for (List<String> c : candidates) {
            if (works(c)) {
                python = c;
                log.accept("Using Python: " + String.join(" ", c));
                return true;
            }
        }
        log.accept("No working Python found.");
        return false;
    }

    /** Runs the candidate Python once and checks that it is 3.10 or newer. */
    private boolean works(List<String> cmd) {
        try {
            List<String> full = new ArrayList<>(cmd);
            full.addAll(List.of("-c", "import sys; assert sys.version_info >= (3, 10); print('ok')"));
            Process p = builder(full).start();
            p.getOutputStream().close();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            drain(p.getErrorStream());
            if (!p.waitFor(15, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return false;
            }
            return p.exitValue() == 0 && out.contains("ok");
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ plumbing
    private ProcessBuilder builder(List<String> cmd) {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        Map<String, String> env = pb.environment();
        env.put("PYTHONIOENCODING", "utf-8");
        env.put("PYTHONUNBUFFERED", "1");
        env.put("PYTHONUTF8", "1");
        env.put("KMP_DUPLICATE_LIB_OK", "TRUE");
        StringBuilder path = new StringBuilder(env.getOrDefault("PATH", ""));
        if (!WINDOWS) {
            for (String d : EXTRA_BIN) {
                if (new File(d).isDirectory() && !path.toString().contains(d)) path.append(File.pathSeparator).append(d);
            }
        }
        for (String d : Installer.extraPath()) {
            if (!path.toString().contains(d)) path.append(File.pathSeparator).append(d);
        }
        env.put("PATH", path.toString());
        return pb;
    }

    private static void drain(InputStream in) {
        Thread t = new Thread(() -> {
            try {
                in.readAllBytes();
            } catch (IOException ignored) {
            }
        });
        t.setDaemon(true);
        t.start();
    }

    /** Copies the Python engine out of the jar into the data folder (only when it changed) and returns its path. */
    private synchronized Path script() throws IOException {
        if (script != null) return script;
        Path target = Dirs.engineDir().resolve("aether_engine.py");
        try (InputStream in = Engine.class.getResourceAsStream("/engine/aether_engine.py")) {
            if (in == null) throw new IOException("Engine script is missing from the jar.");
            byte[] bytes = in.readAllBytes();
            if (!Files.exists(target) || !Arrays.equals(Files.readAllBytes(target), bytes)) Files.write(target, bytes);
        }
        script = target;
        return target;
    }

    /** The full command line for one engine call: python + engine script + arguments. */
    private List<String> command(String... args) throws IOException {
        if (python == null) throw new IOException("Python was not found. Open Settings and pick your Python.");
        List<String> cmd = new ArrayList<>(python);
        cmd.add(script().toString());
        cmd.addAll(Arrays.asList(args));
        return cmd;
    }

    /** Copies everything the engine prints on stderr into the app's log, tagged with {@code tag}. */
    private void pumpStderr(Process p, String tag) {
        Thread t = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getErrorStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (!line.isBlank()) log.accept("[" + tag + "] " + line);
                }
            } catch (IOException ignored) {
            }
        }, "aether-stderr");
        t.setDaemon(true);
        t.start();
    }

    /** Runs a short command and returns the stdout lines. */
    private List<String> capture(int timeoutSec, String... args) throws IOException, InterruptedException {
        Process p = builder(command(args)).start();
        p.getOutputStream().close();
        pumpStderr(p, args[0]);
        List<String> lines = new ArrayList<>();
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) lines.add(line);
            } catch (IOException ignored) {
            }
        });
        reader.start();
        if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IOException("The engine did not answer in time (" + args[0] + ").");
        }
        reader.join(2000);
        return lines;
    }

    // ------------------------------------------------------------------ quick commands (blocking)
    public Map<String, Object> check() throws IOException, InterruptedException {
        List<String> lines = capture(120, "check");
        for (int i = lines.size() - 1; i >= 0; i--) {
            if (lines.get(i).startsWith("{")) return Json.obj(Json.parse(lines.get(i)));
        }
        throw new IOException("The setup check returned nothing.");
    }

    /** Asks the engine which models are in {@code dir}. */
    public List<Model> scan(Path dir) throws IOException, InterruptedException {
        List<String> lines = capture(60, "scan", dir.toString());
        List<Model> out = new ArrayList<>();
        for (String l : lines) {
            if (!l.startsWith("[")) continue;
            for (Object o : Json.list(Json.parse(l))) out.add(new Model(Json.obj(o)));
        }
        return out;
    }

    /** Asks the engine for length, sound and video information of each file (one JSON line per file). */
    public List<Map<String, Object>> probe(List<Path> files) throws IOException, InterruptedException {
        List<String> args = new ArrayList<>();
        args.add("probe");
        for (Path f : files) args.add(f.toString());
        List<Map<String, Object>> out = new ArrayList<>();
        for (String l : capture(120, args.toArray(new String[0]))) {
            if (l.startsWith("{")) out.add(Json.obj(Json.parse(l)));
        }
        return out;
    }

    // ------------------------------------------------------------------ long-running commands
    public Run separate(List<Map<String, Object>> jobs, Listener listener) throws IOException {
        return start("separate", Map.of("jobs", jobs), listener);
    }

    /** {@code request}: url, video, outDir and the route (see aether_engine.py). */
    public Run download(Map<String, Object> request, Listener listener) throws IOException {
        return start("download", request, listener);
    }

    /** Lists the videos of a playlist link without downloading them. */
    public Run playlist(Map<String, Object> request, Listener listener) throws IOException {
        return start("playlist", request, listener);
    }

    /** Video / audio editor job (FFmpeg only). */
    public Run edit(Map<String, Object> request, Listener listener) throws IOException {
        return start("edit", request, listener);
    }

    /**
     * Starts a long engine job. The request goes in a JSON file; cancelling creates the flag file, which the
     * engine watches. Each JSON line the engine prints becomes one {@link Listener#event} call.
     */
    private Run start(String cmd, Map<String, Object> request, Listener listener) throws IOException {
        int id = counter.incrementAndGet();
        Path req = Dirs.temp().resolve("request-" + id + ".json");
        Path flag = Dirs.temp().resolve("cancel-" + id + ".flag");
        Files.deleteIfExists(flag);
        Files.writeString(req, Json.write(request), StandardCharsets.UTF_8);
        Process p = builder(command(cmd, req.toString(), flag.toString())).start();
        p.getOutputStream().close();
        synchronized (live) {
            live.add(p);
        }
        pumpStderr(p, cmd);
        Run run = new Run(p, flag);
        Thread t = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (!line.startsWith("{")) continue;
                    try {
                        Map<String, Object> ev = Json.obj(Json.parse(line));
                        SwingUtilities.invokeLater(() -> listener.event(ev));
                    } catch (RuntimeException bad) {
                        log.accept("Unreadable engine line: " + line);
                    }
                }
            } catch (IOException ignored) {
            }
            int code;
            try {
                code = p.waitFor();
            } catch (InterruptedException e) {
                code = -1;
            }
            final int exit = code;
            synchronized (live) {
                live.remove(p);
            }
            try {
                Files.deleteIfExists(req);
                Files.deleteIfExists(flag);
            } catch (IOException ignored) {
            }
            SwingUtilities.invokeLater(() -> listener.finished(exit));
        }, "aether-" + cmd);
        t.setDaemon(true);
        t.start();
        return run;
    }
}
