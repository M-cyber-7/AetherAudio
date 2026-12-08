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
import java.util.Map;
import java.util.Set;

/**
 * Colours, fonts and look-and-feel. The look follows the "Pond" design language (butterfly.so/pond):
 * soft paper cards, rounded shapes, lime and dark-blue accents, serif headlines.
 * Two palettes: light (pale blue paper, black ink) and dark (slate). Call {@link #install(boolean)} before building any component.
 */
public final class Theme {
    // ---- never change with the mode: dark ink sits on lime and pastel fills, white sits on the dark blue
    public static final Color INK = new Color(0x0B0D12);
    public static final Color NAVY = new Color(0x13296B);        // shading on light paper
    public static final Color ACCENT = new Color(0xCEF058);      // lime
    public static final Color ACCENT_HI = new Color(0x2C4FB8);   // dark blue
    public static final Color BLUE = new Color(0x6E92F5);        // its lighter shade, for shapes on dark backgrounds

    // ---- change with the mode
    public static Color BG, SIDEBAR, SURFACE, SURFACE2, BORDER, LINE, BORDER_HI, TEXT, MUTED, DIM;
    public static Color ACCENT_INK;          // blue used for headings / links on the surface
    public static Color SELECT;              // selected table row
    public static Color GOOD, WARN, BAD;
    public static Color BANNER_BG, BANNER_FG;
    public static Color DANGER_BG, DANGER_FG, DANGER_HOVER;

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

    /** Sets every colour for the light or the dark theme. */
    private static void applyPalette(boolean d) {
        dark = d;
        if (!d) {
            BG = new Color(0xE1EBF7);
            SIDEBAR = BG;
            SURFACE = new Color(0xF4F8FD);
            SURFACE2 = new Color(0xCBD7E8);
            BORDER = new Color(0xBCCAE0);
            LINE = new Color(0xD6E0EE);
            BORDER_HI = new Color(0x5B6A85);
            TEXT = INK;
            MUTED = new Color(0x4C5164);
            DIM = new Color(0x8A92A6);
            ACCENT_INK = new Color(0x1B3A93);
            SELECT = new Color(0xCFDCF8);
            GOOD = new Color(0x1B7F45);
            WARN = new Color(0x9A5B00);
            BAD = new Color(0xBE3226);
            BANNER_BG = new Color(0xFFF0C2);
            BANNER_FG = new Color(0x5A3B00);
            DANGER_BG = new Color(0xF7DCD7);
            DANGER_FG = new Color(0x8E1F12);
            DANGER_HOVER = new Color(0xF0C3BB);
        } else {
            BG = new Color(0x161A22);
            SIDEBAR = new Color(0x11141A);
            SURFACE = new Color(0x1F242E);
            SURFACE2 = new Color(0x2C3340);
            BORDER = new Color(0x3B4458);
            LINE = new Color(0x2E3647);
            BORDER_HI = new Color(0x8A96AE);
            TEXT = new Color(0xE8EDF7);
            MUTED = new Color(0xA5B0C6);
            DIM = new Color(0x6C768C);
            ACCENT_INK = new Color(0xA9C1FF);
            SELECT = new Color(0x233A6B);
            GOOD = new Color(0x62DC93);
            WARN = new Color(0xF3B64B);
            BAD = new Color(0xF58F83);
            BANNER_BG = new Color(0x3B3217);
            BANNER_FG = new Color(0xFCD98A);
            DANGER_BG = new Color(0x4A2622);
            DANGER_FG = new Color(0xFFB4A8);
            DANGER_HOVER = new Color(0x5F312B);
        }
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

    /** The blue that stands out on the current background. */
    public static Color blue() {
        return dark ? BLUE : ACCENT_HI;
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
        UIManager.put("ScrollBar.thumb", useDark ? new Color(0x3C4558) : BORDER);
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
        UIManager.put("ToolTip.background", useDark ? new Color(0xE8EDF7) : INK);
        UIManager.put("ToolTip.foreground", useDark ? INK : new Color(0xE1EBF7));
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
