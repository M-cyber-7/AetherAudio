package aether;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * "Install automatically": puts the programs the AI engine needs on this computer, but only those that are missing.
 *
 * <ul>
 * <li>Python and FFmpeg come from the system's own package manager: winget (Windows), Homebrew (macOS), or
 *     apt / dnf / pacman (Linux, where the system asks for the password itself).</li>
 * <li>PyTorch and the other AI packages go into the private environment {@code ~/aether-venv}, or, when the person
 *     already set up their own Python with PyTorch, only the missing packages are added to that one.</li>
 * </ul>
 *
 * It works in three parts: {@link #look} inspects the computer, {@link #plan} turns that into a list of commands
 * (no side effects, so it can be checked on its own), and {@link Job} runs them after the person pressed Install.
 */
final class Installer {
    private Installer() {}

    private static final String OS = System.getProperty("os.name", "").toLowerCase().startsWith("windows") ? "windows"
            : System.getProperty("os.name", "").toLowerCase().contains("mac") ? "mac" : "linux";
    private static final String PYTHON_WINGET = "Python.Python.3.12", FFMPEG_WINGET = "Gyan.FFmpeg";

    private static boolean busy;                       // only one installation at a time

    // ================================================================== what is on this computer
    /** The facts the plan is made from. */
    static final class Facts {
        String os = OS;
        List<String> python;              // the Python the app uses now, or null
        boolean privatePython;            // ... and it is the one in ~/aether-venv
        Map<String, Object> setup;        // the engine's report about that Python, or null
        boolean ffmpeg;
        String basePython;                // a Python that can create ~/aether-venv, or null
        String gpu, driver;               // NVIDIA card and driver version, or null
        String manager;                   // "winget", path of brew, "apt-get", "dnf", "pacman", or null
        boolean pkexec = true;            // Linux: the system's password window is available
    }

    /** One command to run. {@code command} is asked for only when its turn comes: earlier steps install things. */
    static final class Step {
        interface Command {
            List<String> get() throws IOException;
        }

        interface Check {
            boolean done();
        }

        final String title, size;
        final Command command;
        final Check installed;            // some installers report an error when the thing is already there

        Step(String title, String size, Command command, Check installed) {
            this.title = title;
            this.size = size;
            this.command = command;
            this.installed = installed;
        }
    }

    static final class Plan {
        final List<Step> steps = new ArrayList<>();
        final List<String> byHand = new ArrayList<>();   // what cannot be installed automatically here
        boolean newEnvironment;
    }

    private static Path venvPython(String os) {
        Path venv = Paths.get(System.getProperty("user.home"), "aether-venv");
        return os.equals("windows") ? venv.resolve("Scripts").resolve("python.exe") : venv.resolve("bin").resolve("python");
    }

    /** Looks at the computer. Runs a few small programs, so call it away from the Swing thread. */
    static Facts look(App app) {
        Facts f = new Facts();
        app.engine.detectPython();
        f.python = app.engine.python();
        f.privatePython = f.python != null && f.python.get(0).equals(venvPython(f.os).toString());
        if (f.python != null) {
            try {
                f.setup = app.engine.check();
            } catch (IOException e) {
                app.log("Install: the setup check failed: " + e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        f.ffmpeg = f.setup != null && f.setup.get("ffmpeg") != null || findFfmpeg() != null;
        f.basePython = findBasePython(f.os);
        String smi = output("nvidia-smi", "--query-gpu=name,driver_version", "--format=csv,noheader");
        if (smi != null && smi.contains(",")) {
            String[] first = smi.split("\\R")[0].split(",");
            f.gpu = first[0].trim();
            f.driver = first[1].trim();
        }
        if (f.os.equals("windows")) {
            if (output("winget", "--version") != null) f.manager = "winget";
        } else if (f.os.equals("mac")) {
            f.manager = firstFile("/opt/homebrew/bin/brew", "/usr/local/bin/brew");
        } else {
            for (String m : new String[]{"apt-get", "dnf", "pacman"}) {
                if (firstFile("/usr/bin/" + m, "/bin/" + m) != null) {
                    f.manager = m;
                    break;
                }
            }
            f.pkexec = firstFile("/usr/bin/pkexec", "/bin/pkexec") != null;
        }
        return f;
    }

    // ================================================================== the plan
    /** True when the NVIDIA card or its driver is too old for the newest PyTorch build. */
    static boolean oldCard(String gpu, String driver) {
        int major = 0;
        try {
            major = Integer.parseInt(driver.split("\\.")[0].trim());
        } catch (RuntimeException ignored) {
        }
        return major < 580 || gpu.matches("(?i).*(GTX\\s*(7|9|10)\\d\\d|GT\\s*\\d{3,4}|MX\\d{3}|Quadro\\s+[KMP]\\d|TITAN X).*");
    }

    private static boolean has(Map<String, Object> setup, String key) {
        return setup != null && Json.bool(setup.get(key), false);
    }

    /** Turns the facts into the commands that install what is missing. Changes nothing. */
    static Plan plan(Facts f, boolean useGpu) {
        Plan plan = new Plan();
        boolean hasTorch = f.setup != null && f.setup.get("torch") != null;
        // a Python the person set up themselves (with PyTorch) or our own environment gets the missing packages added
        boolean keep = f.python != null && (f.privatePython || hasTorch);
        boolean cuda = useGpu && f.gpu != null && !f.os.equals("mac");

        List<String> packages = new ArrayList<>();
        if (!keep || !has(f.setup, "numpy")) packages.add("numpy");
        if (!keep || !has(f.setup, "soundfile")) packages.add("soundfile");
        if (!keep || !has(f.setup, "yaml")) packages.add("pyyaml");
        if (!keep || !has(f.setup, "demucs")) {
            packages.add("audioread");
            packages.add("demucs");
        }
        if (!keep || !has(f.setup, "yt_dlp")) packages.add("yt-dlp");
        if (!keep || !has(f.setup, "audio_separator")) {
            if (!packages.contains("audioread")) packages.add("audioread");
            packages.add("audio-separator[" + (cuda ? "gpu" : "cpu") + "]");
        }
        boolean needTorch = !keep || !hasTorch;
        boolean needPython = !keep && f.basePython == null;
        plan.newEnvironment = !keep;

        systemPrograms(plan, f, needPython, !f.ffmpeg);
        if (needPython && !plan.byHand.isEmpty()) {       // without Python nothing further can be installed
            plan.byHand.add("The AI packages: press Install automatically again once Python is installed.");
            return plan;
        }

        String python = keep ? null : venvPython(f.os).toString();
        List<String> target = keep ? f.python : List.of(python);
        if (!keep) {
            plan.steps.add(new Step("Create a private Python environment (~/aether-venv)", "", () -> {
                String base = f.basePython != null ? f.basePython : findBasePython(f.os);
                if (base == null) throw new IOException("No suitable Python (3.10 to 3.13) was found to build it with.");
                return List.of(base, "-m", "venv", Paths.get(python).getParent().getParent().toString());
            }, null));
        }
        if (needTorch) {
            List<String> args = new ArrayList<>(List.of("torch", "torchaudio"));
            String size = cuda ? "about 3 GB" : "about 300 MB";
            if (cuda && f.os.equals("windows")) {
                args.add("--index-url");
                args.add("https://download.pytorch.org/whl/" + (oldCard(f.gpu, f.driver) ? "cu126" : "cu130"));
            } else if (!cuda && f.os.equals("linux")) {
                args.add("--index-url");
                args.add("https://download.pytorch.org/whl/cpu");
            }
            plan.steps.add(pip("Install PyTorch" + (cuda ? " for your NVIDIA card" : ""), size, target, args));
        }
        if (!packages.isEmpty()) {
            List<String> names = new ArrayList<>(packages);
            names.replaceAll(n -> n.replaceAll("\\[.*]", ""));
            plan.steps.add(pip("Install the AI packages: " + String.join(", ", names), keep ? "" : "about 500 MB",
                    target, packages));
        }
        return plan;
    }

    private static Step pip(String title, String size, List<String> python, List<String> args) {
        List<String> cmd = new ArrayList<>(python);
        cmd.addAll(List.of("-m", "pip", "install", "--progress-bar", "off", "--disable-pip-version-check"));
        cmd.addAll(args);
        return new Step(title, size, () -> cmd, null);
    }

    /** The steps that need the system's package manager: Python itself and FFmpeg. */
    private static void systemPrograms(Plan plan, Facts f, boolean python, boolean ffmpeg) {
        if (!python && !ffmpeg) return;
        boolean linux = f.os.equals("linux");
        if (f.manager == null || linux && !f.pkexec) {
            String why = f.os.equals("windows") ? "Windows' installer \"winget\" was not found (install \"App Installer\" from "
                    + "the Microsoft Store)" : f.os.equals("mac") ? "Homebrew (brew.sh) is not installed"
                    : "this system has no supported package manager with a password window";
            if (python) plan.byHand.add("Python 3.12: " + why + ". You can get it from python.org.");
            if (ffmpeg) plan.byHand.add("FFmpeg: " + why + ". You can get it from ffmpeg.org.");
            return;
        }
        if (f.os.equals("windows")) {
            if (python) {
                plan.steps.add(new Step("Install Python 3.12 (winget)", "about 30 MB",
                        () -> winget(PYTHON_WINGET, "--scope", "user"), () -> findBasePython("windows") != null));
            }
            if (ffmpeg) {
                plan.steps.add(new Step("Install FFmpeg (winget)", "about 250 MB",
                        () -> winget(FFMPEG_WINGET), () -> findFfmpeg() != null));
            }
        } else if (f.os.equals("mac")) {
            if (python) plan.steps.add(new Step("Install Python 3.12 (Homebrew)", "",
                    () -> List.of(f.manager, "install", "python@3.12"), () -> findBasePython("mac") != null));
            if (ffmpeg) plan.steps.add(new Step("Install FFmpeg (Homebrew)", "",
                    () -> List.of(f.manager, "install", "ffmpeg"), () -> findFfmpeg() != null));
        } else {
            // everything in one command, so that the password is asked for once
            List<String> cmd = new ArrayList<>(List.of("pkexec", f.manager));
            if (f.manager.equals("pacman")) cmd.addAll(List.of("-S", "--noconfirm", "--needed"));
            else cmd.addAll(List.of("install", "-y"));
            if (python) {
                if (f.manager.equals("apt-get")) cmd.addAll(List.of("python3", "python3-venv", "python3-pip"));
                else if (f.manager.equals("dnf")) cmd.addAll(List.of("python3", "python3-pip"));
                else cmd.addAll(List.of("python", "python-pip"));
            }
            if (ffmpeg) cmd.add(f.manager.equals("dnf") ? "ffmpeg-free" : "ffmpeg");
            String what = python && ffmpeg ? "Python and FFmpeg" : python ? "Python" : "FFmpeg";
            plan.steps.add(new Step("Install " + what + " (your system asks for the password)", "", () -> cmd, null));
        }
    }

    private static List<String> winget(String id, String... more) {
        List<String> cmd = new ArrayList<>(List.of("winget", "install", "-e", "--id", id, "--source", "winget",
                "--accept-package-agreements", "--accept-source-agreements", "--disable-interactivity"));
        cmd.addAll(List.of(more));
        return cmd;
    }

    // ================================================================== finding programs
    private static String firstFile(String... paths) {
        for (String p : paths) if (new File(p).isFile()) return p;
        return null;
    }

    /**
     * Folders where programs installed while the app is running end up. Windows only tells new programs about a
     * changed PATH, so these are added to the engine's PATH by hand.
     */
    static List<String> extraPath() {
        List<String> dirs = new ArrayList<>();
        String local = System.getenv("LOCALAPPDATA");
        if (!OS.equals("windows") || local == null) return dirs;
        Path winget = Paths.get(local, "Microsoft", "WinGet");
        if (Files.isDirectory(winget.resolve("Links"))) dirs.add(winget.resolve("Links").toString());
        try (Stream<Path> packages = Files.list(winget.resolve("Packages"))) {
            packages.filter(p -> p.getFileName().toString().startsWith(FFMPEG_WINGET + "_")).forEach(p -> {
                try (Stream<Path> builds = Files.list(p)) {
                    builds.map(b -> b.resolve("bin")).filter(Files::isDirectory).forEach(b -> dirs.add(b.toString()));
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
        return dirs;
    }

    /** The ffmpeg program, looked for on PATH and in the usual install places, or null. */
    static String findFfmpeg() {
        String name = OS.equals("windows") ? "ffmpeg.exe" : "ffmpeg";
        List<String> dirs = new ArrayList<>(List.of(System.getenv().getOrDefault("PATH", "").split(File.pathSeparator)));
        dirs.addAll(extraPath());
        dirs.addAll(List.of("/opt/homebrew/bin", "/usr/local/bin", "/usr/bin", "/snap/bin"));
        for (String d : dirs) {
            if (!d.isBlank() && new File(d, name).isFile()) return new File(d, name).getPath();
        }
        return null;
    }

    /**
     * A Python that can build the private environment: 3.10 to 3.13 (some AI packages are not ready for newer ones;
     * on Linux the system's newer Python is accepted, as there is no other).
     */
    static String findBasePython(String os) {
        List<String> candidates = new ArrayList<>();
        if (os.equals("windows")) {
            for (String root : new String[]{System.getenv("LOCALAPPDATA") + "\\Programs\\Python", System.getenv("ProgramFiles")}) {
                for (String v : new String[]{"312", "311", "313", "310"}) candidates.add(root + "\\Python" + v + "\\python.exe");
            }
            candidates.add("python");
            candidates.add("py");
        } else {
            for (String v : new String[]{"3.12", "3.11", "3.13", "3.10"}) {
                candidates.add("/opt/homebrew/bin/python" + v);
                candidates.add("/usr/local/bin/python" + v);
            }
            candidates.add("python3");
        }
        String newest = os.equals("linux") ? "99" : "13";
        for (String c : candidates) {
            if (c.contains(File.separator) && !new File(c).isFile()) continue;
            // prints the real program's path, so that "py" and "python" work in later commands too
            String out = output(c, "-c", "import sys, venv, ensurepip\n"
                    + "print(sys.executable if (3, 10) <= sys.version_info[:2] <= (3, " + newest + ") else '')");
            if (out != null && !out.isBlank()) return out.trim();
        }
        return null;
    }

    /** What a small program printed, or null when it could not run or failed. */
    private static String output(String... cmd) {
        try {
            Process p = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            p.getOutputStream().close();
            byte[] out = p.getInputStream().readAllBytes();
            if (!p.waitFor(20, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            return p.exitValue() == 0 ? new String(out, StandardCharsets.UTF_8) : null;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    // ================================================================== running the plan
    /** Runs the steps one after another, in the calling thread. */
    static final class Job {
        private final List<Step> steps;
        private final Consumer<String> line, stage;
        private volatile boolean cancelled;
        private volatile Process process;

        Job(List<Step> steps, Consumer<String> stage, Consumer<String> line) {
            this.steps = steps;
            this.stage = stage;
            this.line = line;
        }

        void cancel() {
            cancelled = true;
            Process p = process;
            if (p != null) {
                p.descendants().forEach(ProcessHandle::destroyForcibly);
                p.destroyForcibly();
            }
        }

        /** Null when everything worked, otherwise what went wrong. */
        String run() {
            int n = 0;
            for (Step step : steps) {
                if (cancelled) return "Cancelled.";
                stage.accept("Step " + ++n + " of " + steps.size() + ": " + step.title);
                try {
                    List<String> cmd = step.command.get();
                    line.accept("> " + String.join(" ", cmd));
                    ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
                    pb.environment().put("PYTHONUTF8", "1");
                    pb.environment().put("PYTHONUNBUFFERED", "1");
                    process = pb.start();
                    process.getOutputStream().close();
                    if (cancelled) cancel();
                    read(process.getInputStream());
                    int code = process.waitFor();
                    if (cancelled) return "Cancelled.";
                    if (code != 0 && (step.installed == null || !step.installed.done())) {
                        return step.title + " failed (code " + code + "). The lines above say why.";
                    }
                } catch (IOException e) {
                    return step.title + " could not run: " + e.getMessage();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return "Stopped.";
                }
            }
            return null;
        }

        /** Passes the output on line by line, leaving out progress bars and spinners. */
        private void read(InputStream in) throws IOException {
            java.io.Reader r = new java.io.InputStreamReader(in, StandardCharsets.UTF_8);
            StringBuilder b = new StringBuilder();
            for (int c = r.read(); ; c = r.read()) {
                if (c == '\n' || c == '\r' || c < 0) {
                    String s = b.toString().stripTrailing();
                    b.setLength(0);
                    if (!s.matches("[\\s\\-\\\\|/]*") && s.indexOf('█') < 0 && s.indexOf('▒') < 0) line.accept(s);
                    if (c < 0) return;
                } else {
                    b.append((char) c);
                }
            }
        }
    }

    // ================================================================== the windows
    /** The "Install automatically" button: look, show the plan, and run it once the person agrees. */
    static void start(App app) {
        if (busy) {
            app.toast("The installation is already running.", App.Toast.WARN);
            return;
        }
        if (app.isBusy()) {
            app.toast("Wait until the current job has finished.", App.Toast.WARN);
            return;
        }
        busy = true;
        app.toast("Checking what is missing...", App.Toast.GOOD);
        Thread t = new Thread(() -> {
            Facts facts = look(app);
            SwingUtilities.invokeLater(() -> confirm(app, facts));
        }, "aether-install-check");
        t.setDaemon(true);
        t.start();
    }

    private static JLabel text(String html) {
        JLabel l = new JLabel("<html><body style='width:460px'>" + html + "</body></html>");
        l.setFont(Theme.font(14f, Font.PLAIN));
        l.setForeground(Theme.TEXT);
        l.setAlignmentX(0f);
        return l;
    }

    private static String describe(Plan plan) {
        StringBuilder s = new StringBuilder("<ol>");
        for (Step step : plan.steps) {
            s.append("<li>").append(Dialogs.escape(step.title));
            if (!step.size.isEmpty()) s.append(" <i>(").append(step.size).append(")</i>");
            s.append("</li>");
        }
        return s.append("</ol>").toString();
    }

    private static String byHand(Plan plan) {
        StringBuilder s = new StringBuilder("<b>You have to install these yourself:</b><ul>");
        for (String what : plan.byHand) s.append("<li>").append(Dialogs.escape(what)).append("</li>");
        return s.append("</ul>").toString();
    }

    private static void confirm(App app, Facts facts) {
        boolean[] gpu = {facts.gpu != null};
        Plan first = plan(facts, gpu[0]);
        if (first.steps.isEmpty() && first.byHand.isEmpty()) {
            busy = false;
            app.toast("Everything the engine needs is already installed.", App.Toast.GOOD);
            app.recheckSetup();
            return;
        }
        JDialog d = new JDialog(app.frame, "Install automatically", true);
        JPanel body = Widgets.column();
        JLabel head = Widgets.heading("Install what is missing");
        head.setAlignmentX(0f);
        body.add(head);
        body.add(Widgets.vgap(8));
        JLabel list = text(describe(first));
        body.add(list);
        if (!first.byHand.isEmpty()) body.add(text(byHand(first)));
        if (facts.gpu != null && !facts.os.equals("mac")) {
            JCheckBox box = new JCheckBox("Use my NVIDIA card (" + facts.gpu + "): much faster, bigger download", true);
            box.setOpaque(false);
            box.setForeground(Theme.TEXT);
            box.setFont(Theme.font(14f, Font.PLAIN));
            box.setAlignmentX(0f);
            box.addActionListener(e -> {
                gpu[0] = box.isSelected();
                list.setText("<html><body style='width:460px'>" + describe(plan(facts, gpu[0])) + "</body></html>");
                d.pack();
            });
            body.add(box);
            body.add(Widgets.vgap(8));
        }
        body.add(text("The downloads come from the makers of these programs (Microsoft winget or your system's package "
                + "manager, python.org / PyPI, pytorch.org). This needs an internet connection and several GB of free "
                + "disk space, and can take a long while. <b>By pressing Install you accept the licence terms of these "
                + "programs.</b>"));

        boolean[] yes = {false};
        JButton go = Widgets.button("Install", Widgets.Kind.PRIMARY, null);
        JButton no = Widgets.button("Cancel", Widgets.Kind.SECONDARY, null);
        go.setEnabled(!first.steps.isEmpty());
        go.addActionListener(e -> {
            yes[0] = true;
            d.dispose();
        });
        no.addActionListener(e -> d.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        buttons.setOpaque(false);
        buttons.add(no);
        buttons.add(go);
        JPanel root = new JPanel(new BorderLayout(0, 18));
        root.setBackground(Theme.BG);
        root.setBorder(BorderFactory.createEmptyBorder(22, 24, 18, 24));
        root.add(body, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        d.setContentPane(root);
        d.pack();
        d.setLocationRelativeTo(app.frame);
        d.setVisible(true);                              // waits here until a button is pressed
        if (yes[0]) progress(app, plan(facts, gpu[0]));
        else busy = false;
    }

    /** The window that shows the installation running. The rest of the app stays usable. */
    private static void progress(App app, Plan plan) {
        JDialog d = new JDialog(app.frame, "Installing", false);
        JLabel stage = Widgets.label("Starting...", 14f, Font.BOLD, Theme.TEXT);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        JTextArea out = new JTextArea();
        out.setEditable(false);
        out.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        out.setBackground(Theme.SURFACE);
        out.setForeground(Theme.TEXT);
        JScrollPane scroll = new JScrollPane(out);
        scroll.setPreferredSize(new Dimension(680, 320));

        Path logFile = Dirs.data().resolve("install.log");
        try {
            Files.deleteIfExists(logFile);
        } catch (IOException ignored) {
        }
        Job job = new Job(plan.steps,
                s -> {
                    app.log("Install: " + s);
                    SwingUtilities.invokeLater(() -> stage.setText(s));
                },
                s -> {
                    try {
                        Files.writeString(logFile, s + System.lineSeparator(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    } catch (IOException ignored) {
                    }
                    SwingUtilities.invokeLater(() -> {
                        out.append(s + "\n");
                        if (out.getLineCount() > 600) out.replaceRange("", 0, out.getDocument().getLength() / 4);
                        out.setCaretPosition(out.getDocument().getLength());
                    });
                });

        boolean[] over = {false};
        JButton button = Widgets.button("Cancel", Widgets.Kind.SECONDARY, null);
        Runnable close = () -> {
            if (over[0]) {
                d.dispose();
            } else {
                stage.setText("Cancelling...");
                job.cancel();
            }
        };
        button.addActionListener(e -> close.run());
        d.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        d.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                close.run();
            }
        });
        Thread onQuit = new Thread(job::cancel);
        Runtime.getRuntime().addShutdownHook(onQuit);

        JPanel north = Widgets.column();
        north.add(Widgets.left(stage));
        north.add(Widgets.vgap(8));
        bar.setAlignmentX(0f);
        north.add(bar);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.setOpaque(false);
        buttons.add(button);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(Theme.BG);
        root.setBorder(BorderFactory.createEmptyBorder(18, 20, 16, 20));
        root.add(north, BorderLayout.NORTH);
        root.add(scroll, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        d.setContentPane(root);
        d.pack();
        d.setLocationRelativeTo(app.frame);
        d.setVisible(true);

        Thread t = new Thread(() -> {
            String problem = job.run();
            SwingUtilities.invokeLater(() -> {
                over[0] = true;
                busy = false;
                bar.setIndeterminate(false);
                bar.setValue(problem == null ? 100 : 0);
                button.setText("Close");
                if (problem == null) {
                    stage.setText("Finished. Checking the engine again...");
                    // a Python chosen earlier in Settings would hide the environment that was just made
                    if (plan.newEnvironment) app.settings.set("pythonPath", null);
                } else {
                    stage.setText(problem);
                    out.append(problem + "\nEverything printed here is also in " + logFile + "\n");
                    app.log("Install: " + problem);
                }
                app.recheckSetup();
            });
        }, "aether-install");
        t.setDaemon(true);
        t.start();
    }
}
