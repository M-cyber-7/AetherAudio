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
    public static final String VERSION = "2.0";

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
    LiveAudio live;                                     // microphone, voice and output sound
    private Tray tray;                                  // the app running with its window put away
    private final LiveLine liveLine = new LiveLine();
    private NavList navList;
    private JPanel sidebar;
    private MiniPlayer mini;
    private ModeToggle modeToggle;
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
    public AppearancePage appearance;
    public SettingsPage settingsPage;
    public GuidePage guide;


    public App() {
        JFrame.setDefaultLookAndFeelDecorated(true);     // FlatLaf draws a custom title bar on every OS
        frame = new JFrame("Aether Audio");
        engine = new Engine(settings, this::log);
    }

    /**
     * Changes the colour theme and / or the light and dark mode of the open window. Nothing is closed or reloaded;
     * the new look spreads from {@code from} (see {@link Wave#origin}).
     */
    void switchLook(String look, boolean toDark, java.awt.Point from) {
        if (toDark == Theme.isDark() && look.equals(Theme.lookId())) return;
        settings.set("theme", toDark ? "dark" : "light");
        settings.set("palette", look);
        Wave.reveal(frame, from, () -> {
            Theme.use(look);
            Theme.install(toDark);
            showNewColors();
            setIcons();                                  // the logo wears the theme's colours
            return true;
        });
    }

    // the pages not on screen are brought up to date after the wave, so that the change itself is quick
    private final java.util.Set<java.awt.Component> stale = new java.util.LinkedHashSet<>();
    private javax.swing.Timer catchUp;

    /** Changes what decorates the app (gears, waves, ...), spreading from {@code from}. */
    void switchDecor(String style, java.awt.Point from) {
        if (style.equals(Decor.id())) return;
        settings.set("decor", style);
        Wave.reveal(frame, from, () -> {
            Decor.use(style);
            showNewColors();                               // banners keep a picture that has to be drawn again
            return true;
        });
    }

    private void showNewColors() {
        stale.clear();
        for (java.awt.Component page : content.getComponents()) if (!page.isVisible()) stale.add(page);
        for (java.awt.Window w : java.awt.Window.getWindows()) {
            if (w.isDisplayable()) Theme.refresh(w, stale);
        }
        if (catchUp != null) catchUp.stop();
        catchUp = new javax.swing.Timer(40, e -> {
            if (stale.isEmpty()) ((javax.swing.Timer) e.getSource()).stop();
            else freshen(stale.iterator().next());           // one at a time, so the window stays responsive
        });
        catchUp.setInitialDelay(700);
        catchUp.start();
    }

    private void freshen(java.awt.Component page) {
        if (stale.remove(page)) Theme.refresh(page, java.util.Set.of());
    }

    /** True while a separation, export or download is running. */
    public boolean isBusy() {
        return separate.isBusy() || editor.isBusy() || download.isBusy();
    }

    /** The window and taskbar icons, in the colours of the theme in use. */
    private void setIcons() {
        frame.setIconImages(icons());
        try {
            if (Taskbar.isTaskbarSupported() && Taskbar.getTaskbar().isSupported(Taskbar.Feature.ICON_IMAGE)) {
                Taskbar.getTaskbar().setIconImage(icons().get(icons().size() - 1));
            }
        } catch (RuntimeException ignored) {
        }
    }

    private final Map<String, java.awt.Component> pages = new LinkedHashMap<>();

    private void addPage(JComponent page, String key) {
        pages.put(key, page);
        content.add(page, key);
    }

    // ================================================================== startup
    public void show() {
        Fx.setEnabled(!"off".equals(settings.get("animations", "on")));
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                close();
            }
        });
        setIcons();

        JComponent side = buildSidebar();
        JPanel root = new Backdrop(side);                   // the washes of colour behind everything
        root.add(side, BorderLayout.WEST);

        tray = new Tray(this);
        live = new LiveAudio(settings);                    // opens no device until a Start button is pressed
        live.changed = () -> SwingUtilities.invokeLater(this::liveChanged);
        separate = new SeparatePage(this);
        editor = new EditorPage(this);
        player = new PlayerPage(this);
        mini = new MiniPlayer(this, player);               // the Player's place in the sidebar
        sidebar.add(mini, sidebar.getComponentCount() - 1);              // above the engine status
        sidebar.add(Box.createRigidArea(new Dimension(0, 8)), sidebar.getComponentCount() - 1);
        modelsPage = new ModelsPage(this);
        download = new DownloadPage(this);
        appearance = new AppearancePage(this);
        settingsPage = new SettingsPage(this);
        guide = new GuidePage(this);
        addPage(separate, "separate");
        addPage(editor, "editor");
        addPage(player, "player");
        addPage(modelsPage, "models");
        addPage(download, "download");
        addPage(appearance, "appearance");
        addPage(settingsPage, "settings");
        addPage(guide, "guide");
        addPage(new MicPage(this), "mic");
        addPage(new VoicePage(this), "voice");
        addPage(new OutputPage(this), "output");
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
        if (Fx.enabled()) Splash.show(frame);
        frame.setVisible(true);
        // only after the window exists: FlatLaf's title bar (Linux) fails with a NullPointerException before that
        frame.getRootPane().putClientProperty("JRootPane.titleBarBackground", Theme.BG);
        frame.getRootPane().putClientProperty("JRootPane.titleBarForeground", Theme.TEXT);
        frame.getRootPane().putClientProperty("JRootPane.titleBarShowIcon", true);
        Scaling.watch(frame);
        log("Aether Audio " + VERSION + " started (Java " + System.getProperty("java.version") + ", "
                + System.getProperty("os.name") + ", interface " + Math.round(Scaling.current() * 100) + "%)");
        startBackgroundSetup();
        keepStartupEntry();
    }

    /** "Start with the computer" names the file the app runs from: rewrite it if the app has been moved since. */
    private void keepStartupEntry() {
        if (!"on".equals(settings.get("autoStart", "off")) || AutoStart.command() == null) return;
        String now = AutoStart.commandLine(AutoStart.command());
        if (now.equals(settings.get("autoStartCommand", ""))) return;
        Thread t = new Thread(() -> {
            try {
                if (!AutoStart.isOn()) return;                   // switched off outside the app: leave it off
                AutoStart.set(true);
                settings.set("autoStartCommand", now);
            } catch (IOException e) {
                log("Start with the computer: " + e.getMessage());
            }
        }, "aether-startup-entry");
        t.setDaemon(true);
        t.start();
    }

    /** The microphone or the sound routing was switched on or off: the sidebar shows a dot beside what is live. */
    void liveChanged() {
        sidebar.repaint();
        tray.refresh();
    }

    /** From the tray menu. */
    boolean canPlay() {
        return player.hasTracks();
    }

    void playPause() {
        player.toggle();
    }

    private boolean closing;

    /**
     * The window's close button: go on in the background, or stop, as chosen in Settings. Where there is no system
     * tray the window is minimized instead, and closing it again from the taskbar stops.
     */
    private void close() {
        if (!closing && "minimize".equals(settings.get("onClose", "quit")) && frame.isShowing()) {
            if (tray.hide()) return;
            if ((frame.getExtendedState() & JFrame.ICONIFIED) == 0) {
                frame.setExtendedState(frame.getExtendedState() | JFrame.ICONIFIED);   // keeps "maximized" for later
                return;
            }
        }
        quit();
    }

    /** Tear the window down, then stop. Asking again skips the show. */
    void quit() {
        tray.remove();
        if (closing || !Fx.enabled() || !frame.isShowing() || (frame.getExtendedState() & JFrame.ICONIFIED) != 0) {
            System.exit(0);
        }
        closing = true;
        live.stopAll();
        javax.swing.Timer atLatest = new javax.swing.Timer(3000, e -> System.exit(0));   // whatever happens
        atLatest.start();
        try {
            if (player.isPlaying()) player.toggle();
            Teardown.run(frame, () -> System.exit(0));
        } catch (RuntimeException e) {
            log("Closing animation: " + e);
            System.exit(0);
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
        freshen(pages.get(key));                              // in case the theme changed since it was last shown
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
        for (String[] n : new String[][]{{"separate", "Separate"}, {"editor", "Editor"}, {"models", "Models"}, {"download", "Download"}, {"appearance", "Appearance"}, {"settings", "Settings"}, {"guide", "Guide"},
                {"mic", "Microphone"}, {"voice", "Voice changer"}, {"output", "Sound output"}}) {
            if (n[0].equals("mic")) {                             // the live sound tools sit under a line
                liveLine.setAlignmentX(0f);
                navList.add(liveLine);
            }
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
        modeToggle = new ModeToggle(this, 200, 48);
        modeToggle.setAlignmentX(0f);
        side.add(modeToggle);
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
        int high = sidebar.getHeight();
        boolean tight = high < 760;
        sidebar.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, Theme.LINE),
                BorderFactory.createEmptyBorder(tight ? 10 : 24, 18, tight ? 8 : 20, 18)));
        liveLine.height = tight ? 20 : 30;

        // share the height between the menu rows, the mode switch and the small player
        int fixed = sidebar.getInsets().top + sidebar.getInsets().bottom + liveLine.height;
        for (java.awt.Component c : sidebar.getComponents()) {
            if (c != mini && c != navList && c != modeToggle) fixed += c.getPreferredSize().height;
        }
        int rows = nav.size(), toggle = modeToggle.getPreferredSize().height;
        int row = (high - fixed - toggle - 146) / rows;           // with a picture in the small player
        boolean showToggle = true;
        if (row < 34) {
            row = (high - fixed - toggle - 96) / rows;            // the player in its small form
            if (row < 30) {                                       // a very short window: the switch goes
                showToggle = false;                               // (it is on the Appearance tab too)
                row = (high - fixed - 96) / rows;
            }
        }
        int gapSize = row >= 46 ? 6 : row >= 34 ? 2 : 0;
        for (NavButton b : nav.values()) {
            b.height = Math.max(26, Math.min(42, row - gapSize));
            b.setMaximumSize(new Dimension(Integer.MAX_VALUE, b.height));
        }
        for (JComponent gap : navGaps) {
            Dimension d = new Dimension(0, gapSize);
            gap.setPreferredSize(d);
            gap.setMinimumSize(d);
            gap.setMaximumSize(d);
        }
        modeToggle.setVisible(showToggle);
        navList.revalidate();
        int used = sidebar.getInsets().top + sidebar.getInsets().bottom;
        for (java.awt.Component c : sidebar.getComponents()) {
            if (c != mini && c.isVisible()) used += c.getPreferredSize().height;
        }
        mini.setRoom(sidebar.getHeight() - used);
        sidebar.revalidate();
    }

    /** The line between the file tools and the live sound tools. */
    private static final class LiveLine extends JComponent {
        int height = 30;

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, height);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, height);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Widgets.smooth(g);
            g2.setFont(Theme.font(11f, Font.BOLD));
            g2.setColor(Theme.DIM);
            int middle = getHeight() / 2 + 1;
            g2.drawString("LIVE", 16, middle + g2.getFontMetrics().getAscent() / 2 - 1);
            g2.setColor(Theme.LINE);
            int from = 16 + g2.getFontMetrics().stringWidth("LIVE") + 10;
            g2.fillRect(from, middle, getWidth() - from, 1);
            g2.dispose();
        }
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
            Decor.token(g2, getWidth() - 22, top + chosen.getHeight() / 2f, 9, top / 14f, Fx.alpha(Theme.INK, 0.55f));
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
            boolean running = kind.equals("mic") ? live != null && live.mic.running()
                    : kind.equals("output") && live != null && live.output.running();
            if (running) {                                   // never leave the microphone on without saying so
                g2.setColor(on ? Theme.INK : Theme.GOOD);
                g2.fillOval(getWidth() - (on ? 36 : 18), getHeight() / 2 - 4, 8, 8);
            }
            g2.dispose();
        }
    }

    /** Draws the menu icon {@code kind} in an {@code s}-pixel square at x, y, in the current colour. */
    private static void drawIcon(Graphics2D g, String kind, int x, int y, int s) {
        switch (kind) {
            case "separate": {                       // two meshed cogs, or whatever the decoration style turns
                Color ink = g.getColor();
                Decor.token(g, x + 7f, y + 11f, 7.2f, 0.2f, ink);
                Decor.token(g, x + 14.5f, y + 4.5f, 4.8f, 0.1f, ink);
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
            case "appearance": {                     // painter's palette
                Path2D p = new Path2D.Double();
                p.moveTo(x + 9, y + 1);
                p.curveTo(x + 14, y + 1, x + 17, y + 4.5, x + 17, y + 8);
                p.curveTo(x + 17, y + 12.5, x + 11, y + 10.5, x + 11, y + 13.5);
                p.curveTo(x + 11, y + 15, x + 12.5, y + 17, x + 9, y + 17);
                p.curveTo(x + 4.5, y + 17, x + 1, y + 13.5, x + 1, y + 9);
                p.curveTo(x + 1, y + 4.5, x + 4.5, y + 1, x + 9, y + 1);
                p.closePath();
                g.draw(p);
                g.fillOval(x + 4, y + 9, 3, 3);
                g.fillOval(x + 5, y + 4, 3, 3);
                g.fillOval(x + 11, y + 4, 3, 3);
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
            case "mic": {
                g.drawRoundRect(x + 6, y + 1, 6, 10, 6, 6);
                g.drawArc(x + 3, y + 4, 12, 10, 180, 180);
                g.drawLine(x + 9, y + 14, x + 9, y + 17);
                g.drawLine(x + 5, y + 17, x + 13, y + 17);
                break;
            }
            case "voice": {                          // a sound wave
                int[] tall = {3, 9, 16, 7, 12, 4};
                for (int i = 0; i < tall.length; i++) {
                    int at = x + 1 + i * 3 + (i > 0 ? 1 : 0);
                    g.drawLine(at, y + 9 - tall[i] / 2, at, y + 9 + tall[i] / 2);
                }
                break;
            }
            case "output": {                         // headphones
                g.drawArc(x + 2, y + 2, 14, 15, 0, 180);
                g.drawRoundRect(x + 1, y + 9, 4, 7, 3, 3);
                g.drawRoundRect(x + 13, y + 9, 4, 7, 3, 3);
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
