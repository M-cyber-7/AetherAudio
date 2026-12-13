package aether;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;

import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;
import java.awt.Color;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.util.Map;
import java.util.Set;

/**
 * Colours, fonts and look-and-feel. The look follows the "Pond" design language (butterfly.so/pond):
 * soft paper cards, rounded shapes, a bright and a deep accent, serif headlines.
 *
 * There are several colour themes ({@link #LOOKS}), each with a light and a dark mode. Pick one with {@link #use} and
 * call {@link #install(boolean)} before building any component: components keep the colours they were built with.
 * To add a theme, add one entry to {@link #LOOKS}; the Appearance tab lists it by itself.
 */
public final class Theme {
    // ---- never change: dark ink sits on the bright accent, white sits on the deep one
    public static final Color INK = new Color(0x0B0D12);

    // Every colour below is one object for the whole run whose value follows the theme. Components may keep them: when
    // the theme changes they show the new colour the next time they are painted, so the window never has to be rebuilt.
    // A colour computed from these must be made with live(), and text that spells a colour out (HTML, FlatLaf styles)
    // must be rebuilt with onChange().

    // ---- change with the theme (same in both modes)
    public static final Color ACCENT = slot();        // bright fill: primary buttons, the chosen menu entry
    public static final Color ACCENT_HI = slot();     // deep shade of the theme colour
    public static final Color BLUE = slot();          // its lighter shade, for shapes on dark backgrounds (blue in "Default")
    public static final Color NAVY = slot();          // darkest shade, for shading on light paper

    // ---- change with the theme and the mode
    public static final Color BG = slot(), SIDEBAR = slot(), SURFACE = slot(), SURFACE2 = slot();
    public static final Color BORDER = slot(), LINE = slot(), BORDER_HI = slot();
    public static final Color TEXT = slot(), MUTED = slot(), DIM = slot();
    public static final Color ACCENT_INK = slot();    // theme colour used for headings / links on the surface
    public static final Color SELECT = slot();        // selected table row
    public static final Color GOOD = slot(), WARN = slot(), BAD = slot();
    public static final Color BANNER_BG = slot(), BANNER_FG = slot();
    public static final Color DANGER_BG = slot(), DANGER_FG = slot(), DANGER_HOVER = slot();

    private static final Color STRONG = live(() -> isDark() ? BLUE : ACCENT_HI);
    private static final Color SCREEN = live(() -> mix(new Color(0x04060C), NAVY, 0.24));

    /** A colour whose value can change while everything that holds it stays as it is. */
    private static final class Live extends Color {
        private final Supplier<Color> from;          // null: set with to()
        private int argb = 0xFF000000;

        Live(Supplier<Color> from) {
            super(0);
            this.from = from;
        }

        @Override
        public int getRGB() {                        // every other method of Color goes through this one
            return from == null ? argb : from.get().getRGB();
        }
    }

    private static Color slot() {
        return new Live(null);
    }

    /** A colour made from theme colours that stays right when the theme changes. */
    static Color live(Supplier<Color> from) {
        return new Live(from);
    }

    private static void to(Color slot, Color value) {
        ((Live) slot).argb = value.getRGB();
    }

    private static void to(Color slot, int rgb) {
        ((Live) slot).argb = 0xFF000000 | rgb;
    }

    /** One colour theme with its two modes. */
    static final class Look {
        final String id, name;
        final Color accent, deep, lighter, shade;
        /** bg, sidebar, surface, surface2, border, line, borderHi, text, muted, dim, accentInk, select */
        private final int[] light, dark;

        private Look(String id, String name, int accent, int deep, int lighter, int shade, int[] light, int[] dark) {
            this.id = id;
            this.name = name;
            this.accent = new Color(accent);
            this.deep = new Color(deep);
            this.lighter = new Color(lighter);
            this.shade = new Color(shade);
            this.light = light;
            this.dark = dark;
        }

        /** The colours of one mode, in the order listed above (used for the previews on the Appearance tab). */
        Color color(boolean darkMode, int index) {
            return new Color((darkMode ? dark : light)[index]);
        }
    }

    static final List<Look> LOOKS = List.of(
            new Look("pond", "Default", 0xCEF058, 0x2C4FB8, 0x6E92F5, 0x13296B,
                    new int[]{0xE1EBF7, 0xE1EBF7, 0xF4F8FD, 0xCBD7E8, 0xBCCAE0, 0xD6E0EE, 0x5B6A85, 0x0B0D12, 0x4C5164, 0x8A92A6, 0x1B3A93, 0xCFDCF8},
                    new int[]{0x161A22, 0x11141A, 0x1F242E, 0x2C3340, 0x3B4458, 0x2E3647, 0x8A96AE, 0xE8EDF7, 0xA5B0C6, 0x6C768C, 0xA9C1FF, 0x233A6B}),
            new Look("brass", "Brass", 0xE8B84B, 0x8C4A1C, 0xD9914F, 0x4A2A0E,
                    new int[]{0xF0E7D4, 0xF0E7D4, 0xFBF6EA, 0xDCCDAE, 0xCDBC98, 0xE5D9BE, 0x7D6A48, 0x17110A, 0x5A4E3A, 0x968869, 0x7A3E12, 0xF0DDAE},
                    new int[]{0x1C1813, 0x15120E, 0x27211A, 0x372F25, 0x4B4030, 0x382F24, 0xA28F6C, 0xF2E8D5, 0xC3B498, 0x86775D, 0xF0C27A, 0x4D3A1E}),
            new Look("forest", "Forest", 0x8FE3A6, 0x1D6B45, 0x5FBF8C, 0x0E3A26,
                    new int[]{0xE3EDE3, 0xE3EDE3, 0xF5F9F4, 0xC8D9C8, 0xB5CAB5, 0xD4E2D4, 0x557058, 0x0B140C, 0x46554A, 0x83937F, 0x17603C, 0xCBE5CE},
                    new int[]{0x121A15, 0x0E1511, 0x1A241E, 0x27352C, 0x36493D, 0x29382F, 0x85A08E, 0xE6F0E8, 0xA6BCAD, 0x6B8273, 0x9BE0B4, 0x1F4531}),
            new Look("ocean", "Ocean", 0x7FE3D6, 0x0B6B7D, 0x4CC3D4, 0x07414D,
                    new int[]{0xDEEEF2, 0xDEEEF2, 0xF3FAFB, 0xC3DCE3, 0xB0CED6, 0xD1E5EA, 0x4E7079, 0x07141A, 0x435960, 0x7F969D, 0x0A5D70, 0xC3E8EE},
                    new int[]{0x0E191E, 0x0A1418, 0x152329, 0x20333B, 0x2F4851, 0x23373F, 0x7FA1AC, 0xE3F2F5, 0xA0BCC4, 0x65828B, 0x8FDCEA, 0x14434F}),
            new Look("ember", "Ember", 0xFFBE7A, 0xA8392A, 0xEE7C64, 0x5E1C14,
                    new int[]{0xF6E9E3, 0xF6E9E3, 0xFDF8F5, 0xEBD1C7, 0xDDBFB3, 0xEFDDD5, 0x855B4D, 0x1A0D09, 0x5E4740, 0x9E857D, 0x98301F, 0xF9D6C6},
                    new int[]{0x1D1516, 0x171011, 0x291E1F, 0x3A2B2C, 0x503B3C, 0x3C2D2E, 0xAA8A87, 0xF5E8E5, 0xCBB2AE, 0x8D7370, 0xFFAE9C, 0x582F2A}),
            new Look("graphite", "Graphite", 0xFFD54A, 0x485066, 0x9BA6BF, 0x23262E,
                    new int[]{0xE9EAED, 0xE9EAED, 0xF8F8F9, 0xD2D4DA, 0xC2C5CD, 0xDEE0E5, 0x60646E, 0x0C0D10, 0x484B53, 0x8A8D96, 0x363B47, 0xDADDE6},
                    new int[]{0x141518, 0x101114, 0x1E2024, 0x2B2E34, 0x3B3F47, 0x2F3238, 0x8D929D, 0xECEDF0, 0xAEB2BC, 0x71757F, 0xC3CCE2, 0x353B4A}));

    private static Look look = LOOKS.get(0);
    private static boolean dark;
    private static final Map<String, Color> STEMS = new HashMap<>();

    static {
        STEMS.put("vocals", new Color(0x93AEFF));
        STEMS.put("drums", new Color(0x8FDDF2));
        STEMS.put("bass", new Color(0xCEF058));
        STEMS.put("other", new Color(0xFFC48A));
        STEMS.put("piano", new Color(0x86E3C4));
        STEMS.put("guitar", new Color(0xF5E27A));
        STEMS.put("instrumental", new Color(0xBCCBE4));
        applyPalette(false);
    }

    private static String serif;
    private static String mono;

    private Theme() {}

    public static boolean isDark() {
        return dark;
    }

    /** The id of the colour theme in use, such as "pond". */
    static String lookId() {
        return look.id;
    }

    /** Chooses the colour theme for the next {@link #install}; an unknown id means the first one. */
    static void use(String id) {
        look = LOOKS.stream().filter(l -> l.id.equals(id)).findFirst().orElse(LOOKS.get(0));
    }

    /** Sets every colour for the chosen theme in its light or dark mode. */
    private static void applyPalette(boolean d) {
        dark = d;
        to(ACCENT, look.accent);
        to(ACCENT_HI, look.deep);
        to(BLUE, look.lighter);
        to(NAVY, look.shade);
        Color[] slots = {BG, SIDEBAR, SURFACE, SURFACE2, BORDER, LINE, BORDER_HI, TEXT, MUTED, DIM, ACCENT_INK, SELECT};
        for (int i = 0; i < slots.length; i++) to(slots[i], look.color(d, i));
        // messages keep their meaning, so these depend on the mode only
        to(GOOD, d ? 0x62DC93 : 0x1B7F45);
        to(WARN, d ? 0xF3B64B : 0x9A5B00);
        to(BAD, d ? 0xF58F83 : 0xBE3226);
        to(BANNER_BG, d ? 0x3B3217 : 0xFFF0C2);
        to(BANNER_FG, d ? 0xFCD98A : 0x5A3B00);
        to(DANGER_BG, d ? 0x4A2622 : 0xF7DCD7);
        to(DANGER_FG, d ? 0xFFB4A8 : 0x8E1F12);
        to(DANGER_HOVER, d ? 0x5F312B : 0xF0C3BB);
    }

    // ------------------------------------------------------------------ changing the look of an open window
    private static final String RESTYLE = "aether.restyle";

    /**
     * For what a new theme does not reach by itself, such as a colour written into HTML or a style string: runs
     * {@code restyle} now, and again after every change of theme.
     */
    static void onChange(JComponent c, Runnable restyle) {
        c.putClientProperty(RESTYLE, restyle);
        restyle.run();
    }

    /**
     * Brings {@code c} and everything in it up to date after {@link #install}, leaving out the parts in {@code later}
     * (call this again for each of those, when there is time or when it is about to be shown).
     */
    static void refresh(Component c, Set<? extends Component> later) {
        update(c, later);
        c.invalidate();
        c.validate();
        c.repaint();
    }

    private static void update(Component c, Set<? extends Component> later) {
        if (later.contains(c)) return;
        if (c instanceof JComponent) {
            JComponent j = (JComponent) c;
            j.updateUI();                                       // the look and feel's own colours
            if (j.getComponentPopupMenu() != null) update(j.getComponentPopupMenu(), later);
            Object restyle = j.getClientProperty(RESTYLE);      // and ours that are written out
            if (restyle instanceof Runnable) ((Runnable) restyle).run();
        }
        if (c instanceof Container) {
            for (Component child : ((Container) c).getComponents()) update(child, later);
        }
    }

    /** The bright accent while the mouse is over it. */
    static Color accentHover() {
        return mix(ACCENT, Color.WHITE, 0.35);
    }

    /** The player's picture area: nearly black with a hint of the theme colour, in both modes. */
    static Color screen() {
        return SCREEN;
    }

    public static Color stemColor(String stem) {
        return STEMS.getOrDefault(stem, new Color(0xC3CCDB));
    }

    public static String stemTitle(String stem) {
        if (stem.startsWith("no_")) return "No " + cap(stem.substring(3));
        return cap(stem.replace('_', ' '));
    }

    private static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    public static Font font(float size, int style) {
        Font base = UIManager.getFont("defaultFont");
        if (base == null) base = new Font(Font.SANS_SERIF, Font.PLAIN, 14);
        return base.deriveFont(style, size);
    }

    /** The first of {@code names} that is installed, or null. */
    private static String pick(Set<String> have, String... names) {
        for (String n : names) if (have.contains(n)) return n;
        return null;
    }

    /** Chooses the heading and code fonts from those installed on this computer. */
    private static void loadFamilies() {
        if (serif != null) return;
        Set<String> have = new HashSet<>();
        Collections.addAll(have, GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
        serif = pick(have, "Georgia", "Palatino Linotype", "Palatino", "Book Antiqua", "Times New Roman", "DejaVu Serif");
        if (serif == null) serif = Font.SERIF;
        mono = pick(have, "Geist Mono", "Consolas", "Menlo", "DejaVu Sans Mono", "Courier New");
        if (mono == null) mono = Font.MONOSPACED;
    }

    /** Serif display face for titles (Georgia, falling back to any serif). */
    public static Font display(float size, int style) {
        loadFamilies();
        return new Font(serif, style, Math.round(size));
    }

    public static Font mono(float size, int style) {
        loadFamilies();
        return new Font(mono, style, Math.round(size));
    }

    public static String monoFamily() {
        loadFamilies();
        return mono;
    }

    public static String hex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    public static Color mix(Color a, Color b, double t) {
        return new Color(
                (int) (a.getRed() + (b.getRed() - a.getRed()) * t),
                (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    /** The theme colour that stands out on the current background. */
    public static Color blue() {
        return STRONG;
    }

    /** Fill of a drop area while files are dragged over it. */
    public static Color dropHighlight() {
        return mix(SURFACE, ACCENT, dark ? 0.26 : 0.55);
    }

    /** Installs FlatLaf with the chosen palette. Call before creating any component. */
    public static void install(boolean useDark) {
        applyPalette(useDark);
        FlatLaf.setGlobalExtraDefaults(Collections.singletonMap("@accentColor", hex(ACCENT_HI)));
        if (useDark) FlatDarkLaf.setup(); else FlatLightLaf.setup();

        UIManager.put("Panel.background", BG);
        UIManager.put("Viewport.background", BG);
        UIManager.put("ScrollPane.background", BG);
        UIManager.put("Label.foreground", TEXT);
        UIManager.put("Component.arc", 16);
        UIManager.put("Button.arc", 999);
        UIManager.put("TextComponent.arc", 16);
        UIManager.put("ProgressBar.arc", 999);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.thumbInsets", new java.awt.Insets(2, 2, 2, 2));
        UIManager.put("ScrollBar.width", 12);
        UIManager.put("List.selectionArc", 10);
        UIManager.put("PopupMenu.borderCornerRadius", 12);
        UIManager.put("ScrollBar.showButtons", false);
        UIManager.put("ScrollBar.thumb", BORDER);
        UIManager.put("ScrollBar.hoverThumbColor", BORDER_HI);
        UIManager.put("ScrollBar.pressedThumbColor", BORDER_HI);
        UIManager.put("ScrollBar.track", BG);
        UIManager.put("Component.focusWidth", 0);
        UIManager.put("Component.focusColor", blue());
        UIManager.put("Component.borderColor", BORDER);
        UIManager.put("TextField.background", SURFACE);
        UIManager.put("TextField.foreground", TEXT);
        UIManager.put("TextField.caretForeground", TEXT);
        UIManager.put("PasswordField.background", SURFACE);
        UIManager.put("PasswordField.foreground", TEXT);
        UIManager.put("PasswordField.caretForeground", TEXT);
        UIManager.put("TextField.selectionBackground", ACCENT_HI);
        UIManager.put("TextField.selectionForeground", Color.WHITE);
        UIManager.put("TextArea.background", SURFACE);
        UIManager.put("TextArea.foreground", TEXT);
        UIManager.put("EditorPane.selectionBackground", ACCENT_HI);
        UIManager.put("EditorPane.selectionForeground", Color.WHITE);
        UIManager.put("ComboBox.background", SURFACE);
        UIManager.put("ComboBox.foreground", TEXT);
        UIManager.put("ComboBox.buttonBackground", SURFACE);
        UIManager.put("ComboBox.buttonArrowColor", TEXT);
        UIManager.put("ComboBox.selectionBackground", ACCENT);
        UIManager.put("ComboBox.selectionForeground", INK);
        UIManager.put("Table.background", SURFACE);
        UIManager.put("Table.foreground", TEXT);
        UIManager.put("Table.selectionBackground", SELECT);
        UIManager.put("Table.selectionForeground", TEXT);
        UIManager.put("Table.selectionInactiveBackground", SELECT);
        UIManager.put("Table.selectionInactiveForeground", TEXT);
        UIManager.put("TableHeader.background", SURFACE);
        UIManager.put("TableHeader.foreground", MUTED);
        UIManager.put("TableHeader.separatorColor", SURFACE);
        UIManager.put("TableHeader.bottomSeparatorColor", BORDER);
        UIManager.put("Table.gridColor", LINE);
        UIManager.put("Separator.foreground", BORDER);
        UIManager.put("ToolTip.background", useDark ? TEXT : INK);
        UIManager.put("ToolTip.foreground", useDark ? INK : BG);
        UIManager.put("ToolTip.border", javax.swing.BorderFactory.createEmptyBorder(5, 8, 5, 8));
        UIManager.put("PopupMenu.background", SURFACE);
        UIManager.put("PopupMenu.borderColor", BORDER);
        UIManager.put("List.background", SURFACE);
        UIManager.put("List.foreground", TEXT);
        UIManager.put("OptionPane.background", BG);
        UIManager.put("Button.background", SURFACE);

        Font f = UIManager.getFont("defaultFont");
        if (f != null) UIManager.put("defaultFont", new FontUIResource(f.deriveFont(14f)));
    }
}
