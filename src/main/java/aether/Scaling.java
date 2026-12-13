package aether;

import javax.swing.JFrame;
import javax.swing.RepaintManager;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.DisplayMode;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Makes the whole interface (text, icons, spacing) scale with the screen.
 *
 * The design is tuned for a 1920x1080 screen. On a bigger screen (2K, 4K, ultrawide) at 100% operating-system
 * scaling everything would look tiny, so the program raises Java's UI scale to match the screen.
 *
 * On Windows the scale is changed while the program runs: the two numbers Java itself rewrites when the Windows
 * display scaling changes are set, and the open window is told that its screen has changed (see {@link #applyLive}).
 * The window stays open. That needs "Add-Opens: java.desktop/sun.awt" in the jar's manifest. Where it is not possible (Linux), the program
 * restarts itself with Java's start-up option instead; the value is remembered and applied directly on later starts.
 *
 * Settings key "uiScale": "auto" (default) or a number such as "1.5". Key "autoScale": the value found by auto mode.
 */
public final class Scaling {
    private static final String PROP = "sun.java2d.uiScale";
    private static final String GUARD = "aether.relaunched";

    private Scaling() {}

    /** Whether this app changes the interface size itself (macOS does it on its own). */
    private static boolean supported() {
        String os = System.getProperty("os.name", "").toLowerCase();
        return !os.contains("mac");   // macOS already scales by itself
    }

    /** A scale such as "1.5" from settings, or 0 when it is missing or out of range. */
    private static double parse(String s) {
        try {
            double v = Double.parseDouble(s.trim());
            return v >= 0.75 && v <= 4 ? v : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    /** Call before any AWT/Swing class is touched: applies the remembered scale. */
    public static void prepare() {
        // where the size can be set while running, Java's start-up option is left alone: verifyAndRestart() applies it
        if (!supported() || canApplyLive() || System.getProperty(PROP) != null) return;
        Settings s = new Settings();
        String pref = s.get("uiScale", "auto");
        double v = pref.equals("auto") ? parse(s.get("autoScale", "")) : parse(pref);
        if (v > 0) System.setProperty(PROP, String.valueOf(v));
    }

    /** Scale that suits the physical resolution of the main screen, (1.0 for 1080p and smaller). */
    private static double wanted(DisplayMode m) {
        double t = Math.min(m.getHeight() / 1080.0, m.getWidth() / 1920.0);
        t = Math.round(t * 100) / 100.0;
        return Math.max(1.0, Math.min(3.0, t));
    }

    /**
     * Call on the Swing thread once the toolkit is up. Returns true when the program has started a fresh copy of
     * itself with the right scale (the caller must then stop starting up).
     */
    public static boolean verifyAndRestart() {
        if (!supported() || System.getProperty(GUARD) != null) return false;
        try {
            Settings s = new Settings();
            String pref = s.get("uiScale", "auto");
            GraphicsDevice d = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
            double current = d.getDefaultConfiguration().getDefaultTransform().getScaleX();
            boolean overridden = System.getProperty(PROP) != null;
            Double target;   // null = no override (use the operating system's scale)

            if (!pref.equals("auto")) {
                double v = parse(pref);
                if (v <= 0) return false;
                if (Math.abs(v - current) < 0.05) {
                    if (canApplyLive()) chosen = (float) v;    // already right: just keep it that way
                    return false;
                }
                target = v;
            } else {
                double t = wanted(d.getDisplayMode());
                if (!overridden) {
                    if (current >= t * 0.9) return false;      // the operating system already scales enough
                    target = t;
                } else {
                    if (Math.abs(t - current) < 0.05) return false;
                    target = t > 1.05 ? t : null;               // screen is small again: back to the system scale
                }
                s.set("autoScale", target == null ? null : String.valueOf(target));
            }
            if (apply(target)) return false;               // no window exists yet, so nothing else to do
            return relaunch(target, true);
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ changing it while the program runs
    private static float chosen;           // scale set while running; 0 = none, or each screen's own
    private static Timer keeper;
    private static final Map<GraphicsDevice, Float> own = new HashMap<>();
    private static Rectangle wanted;       // place and size the user gave the window, in real screen pixels
    private static Rectangle placed;       // the bounds resize() set last; anything else means the user changed them

    /**
     * Switches the open window to the interface size in the settings, without closing it. The window keeps its place
     * and size on the screen; everything in it stays as it is, running jobs included. Returns false when this
     * computer cannot do it (the caller then offers a restart).
     */
    static boolean applyLive(JFrame frame) {
        try {
            if (!canApplyLive()) return false;
            String pref = new Settings().get("uiScale", "auto");
            Double target = null;
            if (!pref.equals("auto")) {
                double v = parse(pref);
                if (v > 0) target = v;
            } else {
                GraphicsDevice d = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
                double system = ownScale(d), t = wanted(d.getDisplayMode());
                if (system < t * 0.9 && t > 1.05) target = t;
                new Settings().set("autoScale", target == null ? null : String.valueOf(target));
            }
            probe();                                          // fail before touching the window
            resize(frame, target);
            watch(frame);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean windows() {
        return System.getProperty("os.name", "").toLowerCase().startsWith("windows");
    }

    /** Windows, and Java lets us reach the screen classes (does not touch any AWT class). */
    private static boolean canApplyLive() {
        return windows() && ModuleLayer.boot().findModule("java.desktop")
                .map(m -> m.isOpen("sun.awt", Scaling.class.getModule())).orElse(false);
    }

    /** A private field or method of Java's Windows screen class (needs the Add-Opens line in the manifest). */
    private static Object member(String name, Class<?>... args) throws Exception {
        Class<?> c = Class.forName("sun.awt.Win32GraphicsDevice");
        if (args.length > 0) {
            Method m = c.getDeclaredMethod(name, args);
            m.setAccessible(true);
            return m;
        }
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    /** Fails early when this Java does not have the internals live resizing relies on. */
    private static void probe() throws Exception {
        member("scaleX");
        member("scaleY");
        member("screen");
        member("defaultConfig");
        member("configs");
        member("topLevels");
        member("setNativeScale", int.class, float.class, float.class);
    }

    /** The scale Windows gave a screen: noted before we change it, because Java forgets it afterwards. */
    private static float ownScale(GraphicsDevice d) {
        return own.computeIfAbsent(d, k -> (float) k.getDefaultConfiguration().getDefaultTransform().getScaleX());
    }

    /** Sets the scale of every screen; null gives each screen its Windows scaling back. */
    private static boolean apply(Double target) {
        try {
            if (!windows()) return false;
            probe();
            for (GraphicsDevice d : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                float was = ownScale(d);                  // note it before the first change
                float v = target == null ? was : target.floatValue();
                ((Field) member("scaleX")).setFloat(d, v);
                ((Field) member("scaleY")).setFloat(d, v);
                int screen = ((Field) member("screen")).getInt(d);
                ((Method) member("setNativeScale", int.class, float.class, float.class)).invoke(d, screen, v, v);
            }
            chosen = target == null ? 0 : target.floatValue();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * What Java does when Windows reports a new scale, without its first step of asking Windows for the old one back:
     * every screen forgets what it remembered and tells its windows.
     */
    private static void tellWindows() throws Exception {
        for (GraphicsDevice d : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            ((Field) member("defaultConfig")).set(d, null);
            ((Field) member("configs")).set(d, null);
            Object windows = ((Field) member("topLevels")).get(d);
            windows.getClass().getMethod("notifyListeners").invoke(windows);
        }
    }

    /** Sets the place and size Java believes a window has, without moving the window. */
    private static void noteBounds(Component c, int x, int y, int width, int height) throws Exception {
        Object access = Class.forName("sun.awt.AWTAccessor").getMethod("getComponentAccessor").invoke(null);
        Class<?> type = Class.forName("sun.awt.AWTAccessor$ComponentAccessor");
        type.getMethod("setLocation", Component.class, int.class, int.class).invoke(access, c, x, y);
        type.getMethod("setSize", Component.class, int.class, int.class).invoke(access, c, width, height);
    }

    /**
     * Gives the open window the new scale, keeping its place and size on the screen.
     *
     * A small window at a large scale may have to grow to stay usable. The size the user had is remembered in real
     * pixels, so going back to the smaller scale gives the old window back instead of keeping it big.
     */
    private static void resize(JFrame frame, Double target) throws Exception {
        GraphicsConfiguration gc = frame.getGraphicsConfiguration();
        double before = gc.getDefaultTransform().getScaleX();
        Rectangle old = frame.getBounds(), was = gc.getBounds();
        boolean maximized = (frame.getExtendedState() & JFrame.MAXIMIZED_BOTH) != 0;
        if (!maximized && ( wanted == null || !old.equals(placed))) {
            wanted = new Rectangle((int) Math.round((old.x - was.x) * before), (int) Math.round((old.y - was.y) * before),
                    (int) Math.round(old.width * before), (int) Math.round(old.height * before));
        }
        // for a maximised window the pixels it covers now, which stay the same
        Rectangle covered = new Rectangle((int) Math.round((old.x - was.x) * before), (int) Math.round((old.y - was.y) * before),
                (int) Math.round(old.width * before), (int) Math.round(old.height * before));
        apply(target);
        tellWindows();
        // Swing's repaint manager goes on drawing with the old scale (content twice too big, pieces in the wrong
        // places), so it gets a new one
        RepaintManager.setCurrentManager(null);
        double after = gc.getDefaultTransform().getScaleX();
        Rectangle now = gc.getBounds();
        Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        Rectangle screen = new Rectangle(now.x + in.left, now.y + in.top,
                now.width - in.left - in.right, now.height - in.top - in.bottom);
        Dimension min = new Dimension(Math.min(960, screen.width - 40), Math.min(620, screen.height - 40));
        frame.setMinimumSize(min);
        if (maximized) {
            // the window stays where it is; only Java's idea of its size in the new units is brought up to date
            // (setBounds would do that too, but it takes a window out of the maximised state)
            noteBounds(frame, (int) Math.round(now.x + covered.x / after), (int) Math.round(now.y + covered.y / after),
                    (int) Math.round(covered.width / after), (int) Math.round(covered.height / after));
            tellWindows();                                    // again, for drawing surfaces of that size
        } else {
            Rectangle px = wanted != null ? wanted : covered;
            int w = (int) Math.min(screen.width, Math.max(min.width, Math.round(px.width / after)));
            int h = (int) Math.min(screen.height, Math.max(min.height, Math.round(px.height / after)));
            int x = (int) Math.max(screen.x, Math.min(screen.x + screen.width - w, now.x + Math.round(px.x / after)));
            int y = (int) Math.max(screen.y, Math.min(screen.y + screen.height - h, now.y + Math.round(px.y / after)));
            frame.setBounds(x, y, w, h);
            placed = frame.getBounds();
        }
        measureAgain(frame);
        // Java queues handing the new screen settings to the components, and text is measured with those
        SwingUtilities.invokeLater(() -> measureAgain(frame));
    }

    private static void measureAgain(JFrame frame) {
        forget(frame);
        frame.validate();
        frame.repaint();
    }

    private static void forget(Component c) {
        c.invalidate();                                       // drops the sizes remembered for it
        if (c instanceof Container) {
            for (Component child : ((Container) c).getComponents()) forget(child);
        }
    }

    /** Windows resets the scale when a screen is plugged in or its settings change: put the chosen one back. */
    static void watch(JFrame frame) {
        if (keeper != null) keeper.stop();
        keeper = null;
        if (chosen <= 0) return;
        keeper = new Timer(2000, e -> {
            if (!frame.isDisplayable()) return;
            for (Window w : frame.getOwnedWindows()) if (w.isShowing()) return;   // not under an open dialog
            double now = frame.getGraphicsConfiguration().getDefaultTransform().getScaleX();
            if (chosen > 0 && Math.abs(now - chosen) > 0.02) {
                own.clear();                              // Windows has set its own values again
                try {
                    resize(frame, (double) chosen);
                } catch (Exception failed) {
                    keeper.stop();                        // Java without these internals: leave the size alone
                }
            }
        });
        keeper.start();
    }

    /** Restarts the program (where the size cannot be changed live). */
    public static boolean restart() {
        try {
            Settings s = new Settings();
            String pref = s.get("uiScale", "auto");
            Double target = null;
            if (!pref.equals("auto")) {
                double v = parse(pref);
                if (v > 0) target = v;
            } else {
                double v = parse(s.get("autoScale", ""));
                if (v > 0) target = v;
            }
            return relaunch(target, false);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Starts a second copy of the app with the new scale and returns true if that worked (Linux, old Java). */
    private static boolean relaunch(Double scale, boolean atStartup) {
        try {
            String exe = ProcessHandle.current().info().command().orElse(null);
            if (exe == null) return false;
            List<String> cmd = new ArrayList<>();
            cmd.add(exe);
            try {
                for (String a : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
                    if (a.startsWith("-D" + PROP + "=") || a.startsWith("-D" + GUARD + "=")) continue;
                    cmd.add(a);
                }
            } catch (Throwable ignored) {
            }
            if (scale != null) cmd.add("-D" + PROP + "=" + scale);
            cmd.add("-D" + GUARD + "=1");
            File self = new File(Scaling.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (self.isFile()) {
                cmd.add("-jar");
                cmd.add(self.getPath());
            } else {
                cmd.add("-cp");
                cmd.add(System.getProperty("java.class.path"));
                cmd.add("aether.Main");
            }
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            pb.redirectError(ProcessBuilder.Redirect.DISCARD);
            pb.start();
            if (atStartup) Runtime.getRuntime().halt(0);   // nothing shown yet, nothing to clean up
            else System.exit(0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Current effective scale, for display (e.g. 1.33). */
    public static double current() {
        try {
            return GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
                    .getDefaultConfiguration().getDefaultTransform().getScaleX();
        } catch (Throwable t) {
            return 1.0;
        }
    }
}
