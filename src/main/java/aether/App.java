package aether;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Taskbar;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The main window plus the services every page shares (settings, engine, models, log, toast). */
public final class App {
    public static final String VERSION = "1.2";

    public final Settings settings = new Settings();
    public final Engine engine;
    public final JFrame frame;

    private final List<String> logLines = new ArrayList<>();
    private final List<java.util.function.Consumer<String>> logListeners = new ArrayList<>();
    private final List<Runnable> modelListeners = new ArrayList<>();
    private final List<Runnable> setupListeners = new ArrayList<>();

    private List<Model> models = new ArrayList<>();
    private Model selected;
    private Map<String, Object> setup;     // result of the engine "check" command
    private boolean pythonFound;
    private boolean checking = true;

    private final CardLayout cards = new CardLayout();
    private final Fancy.Stage content = new Fancy.Stage(cards);
    private NavList navList;
    private JPanel sidebar;
    private MiniPlayer mini;
    private javax.swing.JButton modeButton;
    private final List<JComponent> navGaps = new ArrayList<>();
    private final Map<String, NavButton> nav = new LinkedHashMap<>();
    private StatusPill pill;
    private Toast toast;
    private String currentPage = "separate";

    public SeparatePage separate;
    public EditorPage editor;
    public PlayerPage player;
    public ModelsPage modelsPage;
    public DownloadPage download;
    public SettingsPage settingsPage;
    public GuidePage guide;

    private boolean adopted;      // true when this window replaces another one (theme switch)

    public App() {
        this(null);
    }

    /** Builds a window; with {@code prev} it takes over the engine, models and log of the window it replaces. */
    private App(App prev) {
        JFrame.setDefaultLookAndFeelDecorated(true);     // FlatLaf draws a custom title bar on every OS
        frame = new JFrame("Aether Audio");
        engine = new Engine(settings, this::log);
        if (prev != null) {
            engine.adopt(prev.engine);
            models = new ArrayList<>(prev.models);
            selected = prev.selected;
            setup = prev.setup;
            pythonFound = prev.pythonFound;
            checking = false;
            synchronized (prev.logLines) {
                logLines.addAll(prev.logLines);
            }
            adopted = true;
        }
    }

    /** Switches between the light and dark theme by rebuilding the window. Returns false when it cannot right now. */
    public boolean switchTheme(boolean toDark) {
        if (toDark == Theme.isDark()) return true;
        if (isBusy()) {
            toast("Wait until the current job has finished, then switch the theme.", Toast.WARN);
            return false;
        }
        settings.set("theme", toDark ? "dark" : "light");
        final java.awt.Rectangle bounds = frame.getBounds();
        final int state = frame.getExtendedState();
        final String page = currentPage;
        final JFrame old = frame;
        PlayerPage.State playing = player.snapshot();
        player.dispose();                                  // stops the sound of the window being replaced
        Theme.install(toDark);
        App fresh = new App(this);
        fresh.show();
        if ((state & JFrame.MAXIMIZED_BOTH) != 0) fresh.frame.setExtendedState(state);
        else fresh.frame.setBounds(bounds);
        fresh.showPage(page);
        fresh.player.restore(playing);                     // after showing the page, so that nothing flies about
        SwingUtilities.invokeLater(() -> {
            old.setVisible(false);
            old.dispose();
        });
        return true;
    }

    /** True while a separation, export or download is running. */
    public boolean isBusy() {
        return separate.isBusy() || editor.isBusy() || download.isBusy();
    }

    // ================================================================== startup
    public void show() {
        Fx.setEnabled(!"off".equals(settings.get("animations", "on")));
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setIconImages(icons());
        try {
            if (Taskbar.isTaskbarSupported() && Taskbar.getTaskbar().isSupported(Taskbar.Feature.ICON_IMAGE)) {
                Taskbar.getTaskbar().setIconImage(icons().get(icons().size() - 1));
            }
        } catch (RuntimeException ignored) {
        }

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.BG);
        root.add(buildSidebar(), BorderLayout.WEST);

        separate = new SeparatePage(this);
        editor = new EditorPage(this);
        player = new PlayerPage(this);
        mini = new MiniPlayer(this, player);               // the Player's place in the sidebar
        sidebar.add(mini, sidebar.getComponentCount() - 1);              // above the engine status
        sidebar.add(Box.createRigidArea(new Dimension(0, 8)), sidebar.getComponentCount() - 1);
        modelsPage = new ModelsPage(this);
        download = new DownloadPage(this);
        settingsPage = new SettingsPage(this);
        guide = new GuidePage(this);
        content.add(separate, "separate");
        content.add(editor, "editor");
        content.add(player, "player");
        content.add(modelsPage, "models");
        content.add(download, "download");
        content.add(settingsPage, "settings");
        content.add(guide, "guide");
        root.add(content, BorderLayout.CENTER);
        frame.setContentPane(root);

        toast = new Toast();
        frame.getLayeredPane().add(toast, JLayeredPane.POPUP_LAYER);

        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int w = Math.min(1180, screen.width - 40), h = Math.min(800, screen.height - 40);
        frame.setSize(w, h);
        frame.setMinimumSize(new Dimension(Math.min(960, w), Math.min(620, h)));
        frame.setLocationRelativeTo(null);

        DropSupport.install(frame.getRootPane(), new DropSupport.Handler() {
            @Override
            public void filesDropped(List<File> files) {
                List<File> modelFiles = new ArrayList<>(), other = new ArrayList<>();
                for (File f : files) (ModelsPage.looksLikeModel(f) ? modelFiles : other).add(f);
                if (!modelFiles.isEmpty()) {
                    showPage("models");
                    modelsPage.addModels(modelFiles);
                }
                if (!other.isEmpty()) {
                    if (currentPage.equals("player")) {
                        player.addFiles(other);          // dropped on the player: they play
                    } else if (currentPage.equals("editor")) {
                        editor.addFiles(other);          // dropped on the editor: stays there
                    } else {
                        showPage("separate");
                        separate.addFiles(other);
                    }
                }
            }

            @Override
            public void dragActive(boolean active) {
                separate.setDragActive(active);
                player.setDragActive(active);
                modelsPage.setDragActive(active);
            }
        });

        showPage("separate");
        frame.setVisible(true);
        // only after the window exists: FlatLaf's title bar (Linux) fails with a NullPointerException before that
        frame.getRootPane().putClientProperty("JRootPane.titleBarBackground", Theme.BG);
        frame.getRootPane().putClientProperty("JRootPane.titleBarForeground", Theme.TEXT);
        frame.getRootPane().putClientProperty("JRootPane.titleBarShowIcon", true);
        Scaling.watch(frame);
        if (adopted) {
            fireSetup();
        } else {
            log("Aether Audio " + VERSION + " started (Java " + System.getProperty("java.version") + ", "
                    + System.getProperty("os.name") + ", interface " + Math.round(Scaling.current() * 100) + "%)");
            startBackgroundSetup();
        }
    }

    /** Find Python, check the AI components and scan the models folder - all off the UI thread. */
    private void startBackgroundSetup() {
        checking = true;
        fireSetup();
        Thread t = new Thread(() -> {
            boolean found = engine.detectPython();
            Map<String, Object> result = null;
            if (found) {
                try {
                    result = engine.check();
                } catch (IOException | InterruptedException e) {
                    log("Setup check failed: " + e.getMessage());
                }
            }
            Map<String, Object> finalResult = result;
            SwingUtilities.invokeLater(() -> {
                pythonFound = found;
                setup = finalResult;
                checking = false;
                fireSetup();
                if (!isEngineReady()) {
                    toast("The AI engine is not set up yet: open Settings and press Install automatically.", Toast.WARN);
                }
            });
            reloadModels();
        }, "aether-setup");
        t.setDaemon(true);
        t.start();
    }

    /** Looks for Python, FFmpeg and the AI packages again (after the user installed something). */
    public void recheckSetup() {
        startBackgroundSetup();
    }

    // ================================================================== state
    public boolean isChecking() { return checking; }
    public boolean isPythonFound() { return pythonFound; }
    public Map<String, Object> setup() { return setup; }

    /** A yes/no value from the engine's setup report. */
    private boolean flag(String key) {
        return setup != null && Json.bool(setup.get(key), false);
    }

    /** What is missing for the engine to work (empty when ready). */
    public List<String> problems() {
        List<String> p = new ArrayList<>();
        if (!pythonFound) {
            p.add("Python 3.10 or newer was not found");
            return p;
        }
        if (setup == null) {
            p.add("The engine check did not finish");
            return p;
        }
        if (setup.get("torch") == null) p.add("PyTorch is not installed");
        if (!flag("numpy")) p.add("numpy is not installed");
        if (!flag("soundfile")) p.add("soundfile is not installed");
        if (!flag("yaml")) p.add("PyYAML is not installed");
        if (!flag("demucs")) p.add("demucs " + missing("demucs"));
        if (!flag("audio_separator")) p.add("audio-separator " + missing("audio_separator"));
        if (setup.get("ffmpeg") == null) p.add("FFmpeg was not found");
        return p;
    }

    private String missing(String module) {
        return setup.get(module + "_error") != null ? "failed to load" : "is not installed";
    }

    public boolean isEngineReady() {
        return !checking && problems().isEmpty();
    }

    public String gpuText() {
        if (setup == null) return null;
        Object gpu = setup.get("gpu");
        if (gpu != null) return String.valueOf(gpu);
        if (Json.bool(setup.get("mps"), false)) return "Apple GPU (Metal)";
        return "CPU only";
    }

    public List<Model> models() { return models; }
    public Model selectedModel() { return selected; }

    public void selectModel(Model m) {
        selected = m;
        if (m != null) settings.set("lastModel", m.id);
        for (Runnable r : new ArrayList<>(modelListeners)) r.run();
    }

    public void onModelsChanged(Runnable r) { modelListeners.add(r); }
    public void onSetupChanged(Runnable r) { setupListeners.add(r); }

    /** Tells every page that the setup report changed. */
    private void fireSetup() {
        SwingUtilities.invokeLater(() -> {
            pill.refresh();
            for (Runnable r : new ArrayList<>(setupListeners)) r.run();
        });
    }

    /** Re-scan the models folder (safe to call from any thread). */
    public void reloadModels() {
        Path dir = settings.dir("modelsDir");
        List<Model> found = new ArrayList<>();
        if (engine.python() != null) {
            try {
                found = engine.scan(dir);
            } catch (IOException | InterruptedException e) {
                log("Model scan failed: " + e.getMessage());
            }
        }
        List<Model> result = found;
        SwingUtilities.invokeLater(() -> {
            models = result;
            String last = settings.get("lastModel", "");
            Model pick = null;
            for (Model m : models) if (m.id.equals(last) && m.usable()) pick = m;
            if (pick == null) for (Model m : models) if (m.usable()) { pick = m; break; }
            selectModel(pick);
            log("Found " + models.size() + " model(s) in " + dir);
        });
    }

    // ================================================================== log + toast
    public void log(String line) {
        String stamped = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")) + "  " + line;
        synchronized (logLines) {
            logLines.add(stamped);
            if (logLines.size() > 2000) logLines.remove(0);
        }
        try {
            Files.writeString(Dirs.logFile(), stamped + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
        }
        SwingUtilities.invokeLater(() -> {
            for (var l : new ArrayList<>(logListeners)) l.accept(stamped);
        });
    }

    public List<String> logSnapshot() {
        synchronized (logLines) {
            return new ArrayList<>(logLines);
        }
    }

    public void onLog(java.util.function.Consumer<String> l) { logListeners.add(l); }

    public void clearLog() {
        synchronized (logLines) {
            logLines.clear();
        }
    }

    public void toast(String message, int kind) {
        SwingUtilities.invokeLater(() -> toast.show(frame.getLayeredPane(), message, kind));
    }

    // ================================================================== navigation + files
    public void showPage(String key) {
        boolean moved = !key.equals(currentPage);
        boolean opening = key.equals("player"), leaving = currentPage.equals("player");
        currentPage = key;
        cards.show(content, key);
        navList.select(nav.get(key));
        mini.setOpen(opening);
        if (moved && (opening || leaving) && frame.isShowing()) {
            frame.validate();                              // the new page needs its size before the picture flies
            mini.fly(opening);
        }
        for (Map.Entry<String, NavButton> e : nav.entrySet()) e.getValue().setSelected(e.getKey().equals(key));
        if (moved) content.enter();
        if (key.equals("download")) download.refreshList();
        if (key.equals("models")) modelsPage.refresh();
    }

    /** Opens a file or folder with the program the system uses for it. Never blocks the window. */
    public static void open(Path p) {
        Thread t = new Thread(() -> {
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                    Desktop.getDesktop().open(p.toFile());
                    return;
                }
            } catch (IOException | RuntimeException ignored) {
                // fall through to the system command
            }
            systemOpen(p.toString());
        }, "aether-open");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Hands a path or web address to the operating system's own "open" command
     * (explorer / open / xdg-open). Returns false when that did not start.
     */
    static boolean systemOpen(String target) {
        String os = System.getProperty("os.name").toLowerCase();
        String[] cmd = os.contains("win") ? new String[]{"explorer", target}
                : os.contains("mac") ? new String[]{"open", target} : new String[]{"xdg-open", target};
        try {
            new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Opens the folder and selects the file where the OS supports it. */
    public static void reveal(Path file) {
        try {
            String os = System.getProperty("os.name").toLowerCase();
            if (os.contains("win")) new ProcessBuilder("explorer", "/select,", file.toString()).start();
            else if (os.contains("mac")) new ProcessBuilder("open", "-R", file.toString()).start();
            else open(file.getParent());
        } catch (IOException e) {
            open(file.getParent());
        }
    }

    // ================================================================== sidebar
    private JComponent buildSidebar() {
        JPanel side = new JPanel();
        sidebar = side;
        side.setBackground(Theme.SIDEBAR);
        side.setLayout(new BoxLayout(side, BoxLayout.Y_AXIS));
        side.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, 1, Theme.LINE), BorderFactory.createEmptyBorder(24, 18, 20, 18)));
        side.setPreferredSize(new Dimension(236, 100));

        JPanel logo = new JPanel(new BorderLayout(12, 0));
        logo.setOpaque(false);
        logo.setAlignmentX(0f);
        logo.setMaximumSize(new Dimension(Integer.MAX_VALUE, 52));
        JLabel mark = new JLabel(Logo.icon(46));
        JLabel name = new JLabel("<html>Aether<br>Audio</html>");
        name.setFont(Theme.display(19f, Font.ITALIC));
        name.setForeground(Theme.TEXT);
        logo.add(mark, BorderLayout.WEST);
        logo.add(name, BorderLayout.CENTER);
        side.add(logo);
        side.add(Box.createRigidArea(new Dimension(0, 14)));
        side.add(Widgets.rule());
        side.add(Box.createRigidArea(new Dimension(0, 18)));

        navList = new NavList();
        for (String[] n : new String[][]{{"separate", "Separate"}, {"editor", "Editor"}, {"models", "Models"}, {"download", "Download"}, {"settings", "Settings"}, {"guide", "Guide"}}) {
            NavButton b = new NavButton(n[0], n[1]);
            b.addActionListener(e -> showPage(n[0]));
            b.setAlignmentX(0f);
            b.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
            nav.put(n[0], b);
            navList.add(b);
            JComponent gap = (JComponent) Box.createRigidArea(new Dimension(0, 6));
            navGaps.add(gap);
            navList.add(gap);
        }
        side.add(navList);
        side.add(Box.createVerticalGlue());
        javax.swing.JButton modeBtn = Widgets.button(Theme.isDark() ? "Switch to light mode" : "Switch to dark mode",
                Widgets.Kind.GHOST, () -> switchTheme(!Theme.isDark()));
        modeBtn.setAlignmentX(0f);
        modeBtn.setHorizontalAlignment(javax.swing.SwingConstants.LEFT);
        modeBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        side.add(modeBtn);
        modeButton = modeBtn;
        side.add(Box.createRigidArea(new Dimension(0, 10)));
        pill = new StatusPill();
        pill.setAlignmentX(0f);
        side.add(pill);
        java.awt.event.ComponentAdapter refit = new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                fitSidebar();
            }
        };
        side.addComponentListener(refit);
        pill.addComponentListener(refit);                  // the engine status can grow by a line
        return side;
    }

    /** On a short window the menu closes up, and the small player takes whatever height is left. */
    private void fitSidebar() {
        if (mini == null) return;
        boolean tight = sidebar.getHeight() < 700;
        sidebar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, Theme.LINE),
                BorderFactory.createEmptyBorder(tight ? 12 : 24, 18, tight ? 8 : 20, 18)));
        for (NavButton b : nav.values()) {
            b.height = tight ? 34 : 42;
            b.setMaximumSize(new Dimension(Integer.MAX_VALUE, b.height));
        }
        for (JComponent gap : navGaps) {
            Dimension d = new Dimension(0, tight ? 2 : 6);
            gap.setPreferredSize(d);
            gap.setMinimumSize(d);
            gap.setMaximumSize(d);
        }
        modeButton.setVisible(sidebar.getHeight() >= 560);     // the same switch is in Settings
        navList.revalidate();
        int used = sidebar.getInsets().top + sidebar.getInsets().bottom;
        for (java.awt.Component c : sidebar.getComponents()) {
            if (c != mini && c.isVisible()) used += c.getPreferredSize().height;
        }
        mini.setRoom(sidebar.getHeight() - used);
        sidebar.revalidate();
    }

    /** The menu; the lime highlight glides to the chosen entry. */
    private static final class NavList extends JPanel {
        private final Fx.Anim offset = new Fx.Anim(this, 0, 17f).epsilon(0.5f);
        private JToggleButton chosen;

        NavList() {
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setAlignmentX(0f);
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }

        void select(JToggleButton b) {
            if (b == chosen) return;
            if (b == null) {                          // a page without a menu entry (the player)
                chosen = null;
                repaint();
                return;
            }
            float from = chosen == null || chosen.getHeight() == 0 ? 0 : chosen.getY() + offset.get() - b.getY();
            chosen = b;
            offset.snap(from);
            offset.to(0);
        }

        @Override
        protected void paintComponent(Graphics g) {
            if (chosen == null) return;
            Graphics2D g2 = Widgets.smooth(g);
            g2.setColor(Theme.ACCENT);
            int top = chosen.getY() + Math.round(offset.get());
            g2.fillRoundRect(0, top, getWidth(), chosen.getHeight(), 24, 24);
            // the cog rolls while the highlight travels
            Gears.gear(g2, getWidth() - 22, top + chosen.getHeight() / 2f, 9, 8, (top) / 14f, Fx.alpha(Theme.INK, 0.55f));
            g2.dispose();
        }
    }

    private final class NavButton extends JToggleButton {
        private final String kind;
        private final Fx.Anim hover = new Fx.Anim(this, 0, 15f);
        int height = 42;

        NavButton(String kind, String text) {
            super(text);
            this.kind = kind;
            setFocusable(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setHorizontalAlignment(LEFT);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFont(Theme.font(15f, Font.PLAIN));
            setBorder(BorderFactory.createEmptyBorder(0, 46, 0, 10));
            getModel().addChangeListener(e -> hover.to(getModel().isRollover() ? 1 : 0));
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, height);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Widgets.smooth(g);
            boolean on = isSelected();
            float h = hover.get();
            if (!on && h > 0) {
                g2.setColor(Fx.alpha(Theme.SURFACE2, h));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 24, 24);
            }
            int nudge = on ? 0 : Math.round(h * 4);
            g2.setColor(on ? Theme.INK : Theme.mix(Theme.MUTED, Theme.TEXT, h));
            g2.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            drawIcon(g2, kind, 16 + nudge, getHeight() / 2 - 9, 18);
            g2.setFont(getFont().deriveFont(on ? Font.BOLD : Font.PLAIN));
            int ty = (getHeight() + g2.getFontMetrics().getAscent() - g2.getFontMetrics().getDescent()) / 2;
            g2.drawString(getText(), 46 + nudge, ty);
            g2.dispose();
        }
    }

    /** Draws the menu icon {@code kind} in an {@code s}-pixel square at x, y, in the current colour. */
    private static void drawIcon(Graphics2D g, String kind, int x, int y, int s) {
        switch (kind) {
            case "separate": {                       // two meshed cogs
                Color ink = g.getColor();
                Gears.gear(g, x + 7f, y + 11f, 7.2f, 8, 0.2f, ink);
                Gears.gear(g, x + 14.5f, y + 4.5f, 4.8f, 6, 0.1f, ink);
                break;
            }
            case "editor": {                         // film frame
                g.drawRoundRect(x + 1, y + 3, s - 2, s - 6, 5, 5);
                g.drawLine(x + 5, y + 3, x + 5, y + s - 3);
                g.drawLine(x + s - 5, y + 3, x + s - 5, y + s - 3);
                g.drawLine(x + 1, y + s / 2, x + 5, y + s / 2);
                g.drawLine(x + s - 5, y + s / 2, x + s - 1, y + s / 2);
                break;
            }
            case "models": {                         // stacked layers
                for (int i = 0; i < 3; i++) {
                    Path2D p = new Path2D.Double();
                    int oy = y + 3 + i * 5;
                    p.moveTo(x + 1, oy + 3);
                    p.lineTo(x + s / 2, oy);
                    p.lineTo(x + s - 1, oy + 3);
                    p.lineTo(x + s / 2, oy + 6);
                    p.closePath();
                    if (i == 2) g.draw(p);
                    else {
                        Path2D top = new Path2D.Double();
                        top.moveTo(x + 1, oy + 3);
                        top.lineTo(x + s / 2, oy + 6);
                        top.lineTo(x + s - 1, oy + 3);
                        g.draw(top);
                    }
                }
                break;
            }
            case "download": {
                g.drawLine(x + s / 2, y + 2, x + s / 2, y + s - 6);
                Path2D p = new Path2D.Double();
                p.moveTo(x + s / 2 - 5, y + s - 10);
                p.lineTo(x + s / 2, y + s - 5);
                p.lineTo(x + s / 2 + 5, y + s - 10);
                g.draw(p);
                g.drawLine(x + 2, y + s - 1, x + s - 2, y + s - 1);
                break;
            }
            case "settings": {                       // sliders
                g.drawLine(x + 2, y + 4, x + s - 2, y + 4);
                g.drawLine(x + 2, y + s / 2, x + s - 2, y + s / 2);
                g.drawLine(x + 2, y + s - 4, x + s - 2, y + s - 4);
                g.fillOval(x + 10, y + 1, 6, 6);
                g.fillOval(x + 3, y + s / 2 - 3, 6, 6);
                g.fillOval(x + 9, y + s - 7, 6, 6);
                break;
            }
            default: {                               // guide: open book
                Path2D p = new Path2D.Double();
                p.moveTo(x + 1, y + 4);
                p.lineTo(x + s / 2, y + 6);
                p.lineTo(x + s - 1, y + 4);
                p.lineTo(x + s - 1, y + s - 3);
                p.lineTo(x + s / 2, y + s - 1);
                p.lineTo(x + 1, y + s - 3);
                p.closePath();
                g.draw(p);
                g.drawLine(x + s / 2, y + 6, x + s / 2, y + s - 1);
            }
        }
    }

    /** Small status box at the bottom of the sidebar. */
    private final class StatusPill extends Widgets.Round {
        private final JLabel line1 = new JLabel();
        private final JLabel line2 = new JLabel();
        private Color dot = Theme.DIM;
        private float pulse;

        StatusPill() {
            super(Theme.SURFACE, Theme.BORDER, 0);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setBorder(BorderFactory.createEmptyBorder(11, 32, 11, 12));
            line1.setFont(Theme.font(13f, Font.BOLD));
            line1.setForeground(Theme.TEXT);
            line2.setFont(Theme.font(12f, Font.PLAIN));
            line2.setForeground(Theme.MUTED);
            add(line1);
            add(line2);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 65));
            Fx.ambient(this, dt -> {
                pulse += dt;
                return checking;
            });
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    showPage(isEngineReady() ? "settings" : "guide");
                }
            });
            refresh();
        }

        void refresh() {
            if (checking) {
                dot = Theme.WARN;
                line1.setText("Checking engine...");
                line2.setText("one moment");
            } else if (isEngineReady()) {
                dot = Theme.GOOD;
                line1.setText("Engine ready");
                String g = gpuText();
                line2.setText(g == null ? "" : ellipsize(g, 24));
            } else {
                dot = Theme.BAD;
                line1.setText("Setup needed");
                line2.setText("Click to see how");
            }
            repaint();
        }

        private String ellipsize(String s, int max) {
            return s.length() <= max ? s : s.substring(0, max - 1) + "...";
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = Widgets.smooth(g);
            int cy = (getHeight() - 3) / 2;
            float p = checking && Fx.enabled() ? pulse % 1f : 0.45f;
            g2.setColor(Fx.alpha(dot, checking ? 0.45f * (1 - p) : 0.22f));
            int halo = Math.round(10 + p * 12);
            g2.fillOval(19 - halo / 2, cy - halo / 2, halo, halo);
            g2.setColor(dot);
            g2.fillOval(14, cy - 5, 10, 10);
            g2.dispose();
        }
    }

    // ================================================================== icon
    public static List<BufferedImage> icons() {
        return Logo.images();
    }

    // ================================================================== toast
    public static final class Toast extends Widgets.Round {
        public static final int INFO = 0, GOOD = 1, WARN = 2, BAD = 3;
        private final JLabel text = new JLabel();
        private Timer timer;
        private final Fx.Anim slide = new Fx.Anim(this, 0, 13f).epsilon(0.005f);
        private int restX;

        Toast() {
            super(Theme.ACCENT_HI, null, 0);
            setShadow(true);
            setLayout(new BorderLayout());
            setBorder(BorderFactory.createEmptyBorder(13, 20, 16, 20));
            text.setFont(Theme.font(14f, Font.PLAIN));
            text.setForeground(Color.WHITE);
            add(text);
            putClientProperty("aether.drop", Boolean.TRUE);
            setVisible(false);
            slide.onStep(() -> setLocation(restX + Math.round((1 - slide.get()) * (getWidth() + 30)), getY()));
        }

        void show(JLayeredPane pane, String msg, int kind) {
            setFill(kind == GOOD ? Theme.ACCENT : kind == WARN ? new Color(0xFFD68A) : kind == BAD ? new Color(0xF7B7AE) : Theme.ACCENT_HI);
            text.setForeground(kind == INFO ? Color.WHITE : Theme.INK);
            String html = msg.length() > 140 ? msg.substring(0, 139) + "..." : msg;
            text.setText("<html><body style='width:340px'>" + html.replace("<", "&lt;") + "</body></html>");
            Dimension d = getPreferredSize();
            restX = pane.getWidth() - d.width - 24;
            setBounds(restX, 58, d.width, d.height);
            setVisible(true);
            pane.moveToFront(this);
            slide.snap(0);
            slide.to(1);                                     // slides in from the right edge
            if (timer != null) timer.stop();
            timer = new Timer(kind == BAD ? 7000 : 4200, e -> slide.to(0, () -> setVisible(false)));
            timer.setRepeats(false);
            timer.start();
        }
    }
}
