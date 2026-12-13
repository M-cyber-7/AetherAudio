package aether;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.Scrollable;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.nio.file.Path;
import java.util.Map;

/** Engine status, device, folders and the activity log. */
public final class SettingsPage extends JPanel {
    private final App app;
    private final JPanel statusRows = new JPanel(new GridBagLayout());
    private final JLabel summary = Widgets.label("", 15f, Font.BOLD, Theme.TEXT);
    private final JTextField pythonField = new JTextField();
    private final JButton install = Widgets.button("Install automatically", Widgets.Kind.PRIMARY, null);
    private final JTextArea logArea = new JTextArea();
    private final JLabel modelsPath = Widgets.label("", 14f, Font.PLAIN, Theme.TEXT);
    private final JLabel outPath = Widgets.label("", 14f, Font.PLAIN, Theme.TEXT);
    private final JLabel dlPath = Widgets.label("", 14f, Font.PLAIN, Theme.TEXT);
    private Widgets.Segmented startSwitch;

    public SettingsPage(App app) {
        this.app = app;
        setLayout(new BorderLayout());
        setOpaque(false);

        JPanel col = new Column();
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.setBorder(BorderFactory.createEmptyBorder(30, 40, 30, 40));
        col.setOpaque(false);

        Widgets.header(col, "Settings", "Settings", "Engine status, where files go, and the activity log.");

        // ---------------------------------------------------------------- engine card
        Widgets.Round engine = card();
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.add(summary, BorderLayout.WEST);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.setOpaque(false);
        install.setToolTipText("Installs Python, FFmpeg, PyTorch and the AI packages - only the ones that are missing");
        actions.add(install);
        actions.add(Widgets.button("Check again", Widgets.Kind.SECONDARY, () -> {
            app.settings.set("pythonPath", pythonField.getText().trim());
            app.recheckSetup();
        }));
        head.add(actions, BorderLayout.EAST);
        head.setAlignmentX(0f);
        engine.add(head);
        engine.add(Widgets.vgap(10));
        statusRows.setOpaque(false);
        statusRows.setAlignmentX(0f);
        engine.add(statusRows);
        engine.add(Widgets.vgap(16));
        engine.add(Widgets.left(Widgets.muted("Python program to use (leave empty to detect automatically)")));
        engine.add(Widgets.vgap(6));
        JPanel pr = new JPanel(new BorderLayout(8, 0));
        pr.setOpaque(false);
        pythonField.setText(app.settings.get("pythonPath", ""));
        pythonField.putClientProperty("JTextField.placeholderText", "Automatic");
        Theme.onChange(pythonField, () -> pythonField.putClientProperty("FlatLaf.style", "arc:999;margin:8,16,8,16;borderWidth:1;focusWidth:0;borderColor:"
                + Theme.hex(Theme.BORDER) + ";focusedBorderColor:" + Theme.hex(Theme.TEXT)));
        pr.add(pythonField, BorderLayout.CENTER);
        pr.add(Widgets.button("Browse", Widgets.Kind.SECONDARY, () -> {
            java.util.List<java.io.File> files = Pickers.files(app.frame, "Choose the Python program", null, false);
            if (!files.isEmpty()) pythonField.setText(files.get(0).getAbsolutePath());
        }), BorderLayout.EAST);
        pr.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        pr.setAlignmentX(0f);
        engine.add(pr);
        engine.setAlignmentX(0f);
        install.addActionListener(e -> Installer.start(app));
        Responsive layout = new Responsive(1080, 36);
        col.add(layout);
        JPanel engineBox = Widgets.column();
        engineBox.add(engine);
        engineBox.add(Widgets.vgap(20));
        layout.add(engineBox, 0, 0);

        // ---------------------------------------------------------------- processing
        Widgets.Round proc = card();
        proc.add(Widgets.left(Widgets.heading("Processing")));
        proc.add(Widgets.vgap(12));
        JPanel dev = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        dev.setOpaque(false);
        dev.add(Widgets.label("Run on", 14f, Font.PLAIN, Theme.TEXT));
        dev.add(new Widgets.Segmented(new String[][]{{"auto", "Automatic"}, {"cuda", "GPU"}, {"cpu", "CPU"}},
                app.settings.get("device", "auto"), v -> app.settings.set("device", v)));
        dev.setAlignmentX(0f);
        proc.add(dev);
        proc.add(Widgets.vgap(8));
        proc.add(Widgets.left(Widgets.muted("Automatic uses the graphics card when there is one, otherwise the CPU (slower).")));
        proc.add(Widgets.vgap(14));
        JPanel vr = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        vr.setOpaque(false);
        vr.add(Widgets.label("Smart VRAM management", 14f, Font.PLAIN, Theme.TEXT));
        vr.add(new Widgets.Segmented(new String[][]{{"on", "On"}, {"off", "Off"}}, app.settings.get("vram", "on"),
                v -> app.settings.set("vram", v)));
        vr.setAlignmentX(0f);
        proc.add(vr);
        proc.add(Widgets.vgap(8));
        proc.add(Widgets.left(Widgets.muted("Fits the work to the free graphics memory, and tries again with smaller pieces if it runs out.")));
        proc.setAlignmentX(0f);
        JPanel procBox = Widgets.column();
        procBox.add(proc);
        procBox.add(Widgets.vgap(20));
        layout.add(procBox, 0, 1);

        // ---------------------------------------------------------------- startup
        Widgets.Round startup = card();
        startup.add(Widgets.left(Widgets.heading("Startup and closing")));
        startup.add(Widgets.vgap(12));
        JPanel su = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        su.setOpaque(false);
        su.add(Widgets.label("Start with the computer", 14f, Font.PLAIN, Theme.TEXT));
        startSwitch = new Widgets.Segmented(new String[][]{{"off", "Off"}, {"on", "On"}},
                app.settings.get("autoStart", "off"), this::setAutoStart);
        su.add(startSwitch);
        su.setAlignmentX(0f);
        startup.add(su);
        startup.add(Widgets.vgap(8));
        boolean possible = AutoStart.command() != null;
        startup.add(Widgets.left(Widgets.muted(possible
                ? "Opens Aether Audio by itself when you sign in to this computer."
                : "Available when the app runs from its .jar or .exe file.")));
        for (java.awt.Component c : startSwitch.getComponents()) c.setEnabled(possible);
        startup.add(Widgets.vgap(16));
        JPanel cl = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        cl.setOpaque(false);
        cl.add(Widgets.label("The close button", 14f, Font.PLAIN, Theme.TEXT));
        boolean tray = Tray.supported();
        cl.add(new Widgets.Segmented(new String[][]{{"quit", "Quits"}, {"minimize", tray ? "Hides to tray" : "Minimizes"}},
                app.settings.get("onClose", "quit"), v -> app.settings.set("onClose", v)));
        cl.add(Widgets.button("Quit now", Widgets.Kind.GHOST, app::quit));
        cl.setAlignmentX(0f);
        startup.add(cl);
        startup.add(Widgets.vgap(8));
        startup.add(Widgets.left(Widgets.muted(tray
                ? "Hidden, the app carries on in the background. Click its tray icon to open it, or right-click it to quit."
                : "This system has no tray: minimized, the app carries on. Close it again from the taskbar, or press Quit now, to stop it.")));
        startup.setAlignmentX(0f);
        JPanel startBox = Widgets.column();
        startBox.add(startup);
        startBox.add(Widgets.vgap(20));
        layout.add(startBox, 0, 2);

        // ---------------------------------------------------------------- folders
        Widgets.Round folders = card();
        folders.add(Widgets.left(Widgets.heading("Folders")));
        folders.add(Widgets.vgap(10));
        folders.add(folderRow("Models", modelsPath, "modelsDir", true));
        folders.add(Widgets.vgap(6));
        folders.add(folderRow("Results", outPath, "outputDir", false));
        folders.add(Widgets.vgap(6));
        folders.add(folderRow("Downloads", dlPath, "downloadsDir", false));
        folders.add(Widgets.vgap(8));
        folders.add(Widgets.left(Widgets.muted("Settings and the engine copy live in: " + Dirs.data())));
        folders.setAlignmentX(0f);
        JPanel foldersBox = Widgets.column();
        foldersBox.add(folders);
        foldersBox.add(Widgets.vgap(20));
        layout.add(foldersBox, 1, 3);

        // ---------------------------------------------------------------- log
        Widgets.Round log = card();
        JPanel lh = new JPanel(new BorderLayout());
        lh.setOpaque(false);
        lh.add(Widgets.heading("Activity log"), BorderLayout.WEST);
        JPanel la = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        la.setOpaque(false);
        la.add(Widgets.button("Copy", Widgets.Kind.GHOST, () ->
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(logArea.getText()), null)));
        la.add(Widgets.button("Clear", Widgets.Kind.GHOST, () -> {
            app.clearLog();
            logArea.setText("");
        }));
        la.add(Widgets.button("Open log file", Widgets.Kind.GHOST, () -> App.open(Dirs.logFile())));
        lh.add(la, BorderLayout.EAST);
        lh.setAlignmentX(0f);
        log.add(lh);
        log.add(Widgets.vgap(10));
        logArea.setEditable(false);
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        logArea.setForeground(Theme.MUTED);
        logArea.setBackground(Theme.BG);
        logArea.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        JScrollPane lsp = new JScrollPane(logArea);
        lsp.setBorder(BorderFactory.createEmptyBorder());
        Widgets.Round logBg = new Widgets.Round(Theme.BG, Theme.BORDER, 0);
        logBg.setLayout(new BorderLayout());
        logBg.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        logBg.add(lsp);
        logBg.setPreferredSize(new Dimension(100, 240));
        logBg.setMaximumSize(new Dimension(Integer.MAX_VALUE, 240));
        logBg.setAlignmentX(0f);
        log.add(logBg);
        log.setAlignmentX(0f);
        JPanel logBox = Widgets.column();
        logBox.add(log);
        logBox.add(Widgets.vgap(20));
        layout.add(logBox, 1, 4);

        col.add(Widgets.left(Widgets.muted("Aether Audio " + App.VERSION + "  -  Java " + System.getProperty("java.version")
                + "  -  " + System.getProperty("os.name"))));

        JScrollPane scroll = new JScrollPane(col, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setOpaque(false);
        scroll.setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        add(scroll, BorderLayout.CENTER);

        for (String line : app.logSnapshot()) logArea.append(line + "\n");
        app.onLog(line -> {
            logArea.append(line + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
        app.onSetupChanged(this::refreshStatus);
        refreshStatus();
        refreshPaths();
        if (possible) readAutoStart();
    }

    /** Shows what the system really has: the entry may have been switched off outside the app. */
    private void readAutoStart() {
        background(() -> {
            boolean on = AutoStart.isOn();
            javax.swing.SwingUtilities.invokeLater(() -> {
                app.settings.set("autoStart", on ? "on" : "off");
                startSwitch.select(on ? "on" : "off");
            });
        });
    }

    private void setAutoStart(String value) {
        boolean on = value.equals("on");
        background(() -> {
            String failed = null;
            try {
                AutoStart.set(on);
            } catch (java.io.IOException e) {
                failed = e.getMessage();
            }
            String why = failed;
            javax.swing.SwingUtilities.invokeLater(() -> {
                if (why == null) {
                    app.settings.set("autoStart", value);
                    app.settings.set("autoStartCommand", on ? AutoStart.commandLine(AutoStart.command()) : null);
                } else {
                    app.log("Start with the computer: " + why);
                    app.toast(why, App.Toast.BAD);
                    readAutoStart();
                }
            });
        });
    }

    private static void background(Runnable work) {
        Thread t = new Thread(work, "aether-startup-entry");
        t.setDaemon(true);
        t.start();
    }

    private static Widgets.Round card() {
        Widgets.Round r = new Widgets.Round(Theme.SURFACE, Theme.BORDER, 18);
        r.setLayout(new BoxLayout(r, BoxLayout.Y_AXIS));
        r.setBorder(BorderFactory.createEmptyBorder(20, 22, 20, 22));
        return r;
    }

    private JComponent folderRow(String name, JLabel path, String key, boolean models) {
        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setOpaque(false);
        JLabel n = Widgets.label(name, 14f, Font.BOLD, Theme.TEXT);
        n.setPreferredSize(new Dimension(96, 30));
        row.add(n, BorderLayout.WEST);
        row.add(path, BorderLayout.CENTER);
        JPanel b = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        b.setOpaque(false);
        b.add(Widgets.button("Change", Widgets.Kind.GHOST, () -> {
            java.io.File dir = Pickers.folder(app.frame, "Choose a folder", app.settings.dir(key).toFile());
            if (dir != null) {
                app.settings.set(key, dir.getAbsolutePath());
                refreshPaths();
                if (models) {
                    Thread t = new Thread(app::reloadModels);
                    t.setDaemon(true);
                    t.start();
                }
            }
        }));
        b.add(Widgets.button("Open", Widgets.Kind.GHOST, () -> App.open(app.settings.dir(key))));
        row.add(b, BorderLayout.EAST);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        row.setAlignmentX(0f);
        return row;
    }

    private void refreshPaths() {
        set(modelsPath, app.settings.dir("modelsDir"));
        set(outPath, app.settings.dir("outputDir"));
        set(dlPath, app.settings.dir("downloadsDir"));
        if (app.guide != null) app.guide.refresh();
    }

    private static void set(JLabel l, Path p) {
        String s = p.toString();
        l.setText(s.length() > 62 ? s.substring(0, 22) + " ... " + s.substring(s.length() - 36) : s);
        l.setToolTipText(s);
    }

    // ------------------------------------------------------------------ status rows
    private void refreshStatus() {
        statusRows.removeAll();
        install.setVisible(!app.isChecking() && !app.isEngineReady());
        int row = 0;
        Map<String, Object> s = app.setup();
        if (app.isChecking()) {
            summary.setText("Checking the AI engine...");
            summary.setForeground(Theme.MUTED);
        } else if (app.isEngineReady()) {
            summary.setText("AI engine ready");
            summary.setForeground(Theme.GOOD);
        } else {
            summary.setText("AI engine needs setup");
            summary.setForeground(Theme.WARN);
        }
        if (!app.isChecking()) {
            row = add(row, "Python", app.isPythonFound(), app.isPythonFound()
                    ? (s != null ? "Version " + s.get("python") + "  (" + app.engine.pythonText() + ")" : app.engine.pythonText())
                    : "Not found - install Python 3.10 or newer");
            if (s != null) {
                Object torch = s.get("torch");
                row = add(row, "PyTorch", torch != null, torch != null ? "Version " + torch
                        : (s.get("torchError") != null ? "Failed to load: " + s.get("torchError") : "Not installed"));
                row = add(row, "Graphics", true, app.gpuText());
                row = add(row, "demucs", Json.bool(s.get("demucs"), false), packageText(s, "demucs"));
                row = add(row, "audio-separator", Json.bool(s.get("audio_separator"), false), packageText(s, "audio_separator"));
                boolean base = Json.bool(s.get("numpy"), false) && Json.bool(s.get("soundfile"), false) && Json.bool(s.get("yaml"), false);
                row = add(row, "numpy, soundfile, PyYAML", base, base ? "Installed" : "Not all installed");
                row = add(row, "yt-dlp (downloads)", Json.bool(s.get("yt_dlp"), false), Json.bool(s.get("yt_dlp"), false) ? "Installed" : "Not installed (only needed for the Download tab)");
                Object ff = s.get("ffmpeg");
                row = add(row, "FFmpeg", ff != null, ff != null ? String.valueOf(ff) : "Not found");
            }
        }
        statusRows.revalidate();
        statusRows.repaint();
    }

    private static String packageText(Map<String, Object> s, String module) {
        if (Json.bool(s.get(module), false)) return "Installed";
        Object error = s.get(module + "_error");
        return error != null ? "Failed to load: " + error : "Not installed";
    }

    private int add(int row, String name, boolean ok, String detail) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = row;
        c.insets = new Insets(4, 0, 4, 12);
        c.anchor = GridBagConstraints.WEST;
        c.gridx = 0;
        statusRows.add(new Dot(ok), c);
        c.gridx = 1;
        statusRows.add(Widgets.label(name, 14f, Font.BOLD, Theme.TEXT), c);
        c.gridx = 2;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        JLabel d = Widgets.label(detail == null ? "" : detail, 13f, Font.PLAIN, Theme.MUTED);
        d.setToolTipText(detail);
        statusRows.add(d, c);
        return row + 1;
    }

    private static final class Dot extends JComponent {
        private final boolean ok;

        Dot(boolean ok) {
            this.ok = ok;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(14, 14);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(ok ? Theme.GOOD : Theme.BAD);
            g2.fillOval(2, 2, 10, 10);
            g2.dispose();
        }
    }

    private static final class Column extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 200; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }
}
