package aether;

import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Small reusable building blocks: Pond colours on rounded shapes, with short easing animations. */
public final class Widgets {
    private Widgets() {}

    // ------------------------------------------------------------------ text helpers
    public static JLabel label(String text, float size, int style, Color color) {
        JLabel l = new JLabel(text);
        l.setFont(Theme.font(size, style));
        l.setForeground(color);
        return l;
    }

    public static JLabel title(String text) {
        JLabel l = new JLabel(text);
        l.setFont(Theme.display(38f, Font.PLAIN));
        l.setForeground(Theme.TEXT);
        return l;
    }

    public static JLabel muted(String text) {
        return label(text, 13f, Font.PLAIN, Theme.MUTED);
    }

    /** Section heading in the serif display face. */
    public static JLabel heading(String text) {
        JLabel l = new JLabel(text);
        l.setFont(Theme.display(21f, Font.PLAIN));
        l.setForeground(Theme.TEXT);
        return l;
    }

    /** Wrapped paragraph with a fixed pixel width (HTML label). */
    public static JLabel paragraph(String html, int width, Color color) {
        JLabel l = new JLabel("<html><body style='width:" + width + "px'>" + html + "</body></html>");
        l.setFont(Theme.font(14f, Font.PLAIN));
        l.setForeground(color);
        l.setVerticalAlignment(SwingConstants.TOP);
        return l;
    }

    // ------------------------------------------------------------------ page header
    /** Pill label such as "/ Separate". */
    public static JComponent tag(String text) {
        JLabel t = new JLabel("/  " + text) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = smooth(g);
                g2.setColor(Theme.ACCENT_HI);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
                g2.dispose();
                super.paintComponent(g);
            }
        };
        t.setFont(Theme.font(12f, Font.BOLD));
        t.setForeground(Color.WHITE);
        t.setBorder(BorderFactory.createEmptyBorder(4, 12, 4, 12));
        return t;
    }

    /** Thin soft divider. */
    public static JComponent rule() {
        JComponent c = new JComponent() {
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(Theme.LINE);
                g.fillRect(0, 0, getWidth(), 1);
            }
        };
        c.setPreferredSize(new Dimension(10, 1));
        c.setMaximumSize(new Dimension(Integer.MAX_VALUE, 1));
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        return c;
    }

    /** The banner with tag, serif title and subtitle - the top of every page. */
    public static void header(JPanel col, String tag, String title, String subtitle) {
        col.add(new Fancy.Hero(left(tag(tag)), left(title(title)), left(label(subtitle, 14f, Font.PLAIN, Theme.live(() -> Theme.mix(Theme.MUTED, Theme.TEXT, 0.55))))));
        col.add(vgap(24));
    }

    /**
     * For controls that paint themselves: true while {@code c} has the focus because the keyboard moved it there, which
     * is when it should show a ring (not merely because the window opened or it was clicked).
     */
    static java.util.function.BooleanSupplier keyboardFocus(javax.swing.JComponent c) {
        boolean[] on = {false};
        c.addKeyListener(new java.awt.event.KeyAdapter() {
            @Override
            public void keyReleased(java.awt.event.KeyEvent e) {     // the Tab that brought the focus ends here
                if (e.getKeyCode() == java.awt.event.KeyEvent.VK_TAB) {
                    on[0] = true;
                    c.repaint();
                }
            }
        });
        c.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                on[0] = false;
                c.repaint();
            }
        });
        return () -> on[0];
    }

    static Graphics2D smooth(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        return g2;
    }

    // ------------------------------------------------------------------ buttons
    public enum Kind { PRIMARY, SECONDARY, GHOST, DANGER }

    public static JButton button(String text, Kind kind, Runnable action) {
        JButton b = new PillButton(text, kind);
        if (action != null) b.addActionListener(e -> action.run());
        return b;
    }

    /** Pill-shaped button: the colour fades on hover and a ripple spreads from where it was pressed. */
    private static final class PillButton extends JButton {
        private final Kind kind;
        private final Fx.Anim hover = new Fx.Anim(this, 0, 16f);
        private final Fx.Anim ripple = new Fx.Anim(this, 1, 7f).epsilon(0.02f);
        private final Point pressed = new Point();

        PillButton(String text, Kind kind) {
            super(text);
            this.kind = kind;
            setFocusable(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setContentAreaFilled(false);
            setBorderPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            Color fg = kind == Kind.PRIMARY ? Theme.INK : kind == Kind.DANGER ? Theme.DANGER_FG : kind == Kind.GHOST ? Theme.MUTED : Theme.TEXT;
            String margin = kind == Kind.GHOST ? "5,12,5,12" : "8,18,8,18";
            Theme.onChange(this, () -> putClientProperty("FlatLaf.style", "foreground:" + Theme.hex(fg) + ";disabledText:"
                    + Theme.hex(Theme.DIM) + ";focusWidth:0;margin:" + margin + (kind == Kind.PRIMARY ? ";font:bold" : "")));
            getModel().addChangeListener(e -> hover.to(getModel().isRollover() && isEnabled() ? 1 : 0));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (!isEnabled() || !Fx.enabled()) return;
                    pressed.setLocation(e.getPoint());
                    ripple.snap(0);
                    ripple.to(1);
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            float w = getWidth() - 1, h = getHeight() - 1;
            RoundRectangle2D shape = new RoundRectangle2D.Float(0.5f, 0.5f, w, h, h, h);
            float t = hover.get();
            Color fill, line = null;
            if (kind == Kind.GHOST) {
                fill = Fx.alpha(Theme.SURFACE2, t);
            } else if (!isEnabled()) {
                fill = Theme.SURFACE2;
                line = Theme.LINE;
            } else if (kind == Kind.PRIMARY) {
                fill = Theme.mix(Theme.ACCENT, Theme.accentHover(), t);
                line = Theme.mix(Theme.ACCENT, Theme.INK, Theme.isDark() ? 0.0 : 0.28);
            } else if (kind == Kind.DANGER) {
                fill = Theme.mix(Theme.DANGER_BG, Theme.DANGER_HOVER, t);
                line = Theme.mix(Theme.DANGER_BG, Theme.DANGER_FG, 0.3);
            } else {
                fill = Theme.mix(Theme.SURFACE, Theme.SURFACE2, t);
                line = Theme.mix(Theme.BORDER, Theme.blue(), t);
            }
            g2.setColor(fill);
            g2.fill(shape);
            float r = ripple.get();
            if (r < 1) {
                Graphics2D clipped = (Graphics2D) g2.create();
                clipped.clip(shape);
                float radius = 8 + r * w;
                clipped.setColor(Fx.alpha(kind == Kind.PRIMARY ? Color.WHITE : Theme.blue(), (1 - r) * (kind == Kind.PRIMARY ? 0.6f : 0.35f)));
                clipped.fill(new Ellipse2D.Float(pressed.x - radius, pressed.y - radius, radius * 2, radius * 2));
                clipped.dispose();
            }
            if (line != null) {
                g2.setColor(line);
                g2.draw(shape);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    // ------------------------------------------------------------------ rounded box
    /** Rounded panel with an optional outline; cards on the page also get a soft shadow. */
    public static class Round extends JPanel {
        private Color fill;
        private Color line;
        private int radius = 16;
        private boolean shadow;

        public Round(Color fill, Color line, int arc) {
            this.fill = fill;
            this.line = line;
            this.shadow = fill == Theme.SURFACE && line != null;
            setOpaque(false);
        }

        public void setFill(Color c) { fill = c; repaint(); }
        public void setLine(Color c) { line = c; repaint(); }

        /** Corner radius; a negative value makes the ends fully round. */
        public void setRadius(int r) { radius = r; }

        public void setShadow(boolean on) { shadow = on; }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            int w = getWidth(), h = getHeight() - (shadow ? 3 : 0);
            float arc = radius < 0 ? h : radius * 2;
            if (shadow) {
                g2.setColor(new Color(11, 13, 40, Theme.isDark() ? 46 : 13));
                g2.fill(new RoundRectangle2D.Float(1, 3, w - 2, h, arc, arc));
                g2.fill(new RoundRectangle2D.Float(0, 1, w, h, arc, arc));
            }
            if (fill != null) {
                g2.setColor(fill);
                g2.fill(new RoundRectangle2D.Float(0, 0, w, h, arc, arc));
            }
            if (line != null) {
                g2.setColor(line);
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, arc, arc));
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Standard card: light fill, soft outline, rounded. */
    public static Round card() {
        return new Round(Theme.SURFACE, Theme.BORDER, 0);
    }

    // ------------------------------------------------------------------ segmented control
    /** A row of choices; the lime highlight slides to the chosen one. */
    public static class Segmented extends Round {
        private final List<JToggleButton> buttons = new ArrayList<>();
        private final List<String> values = new ArrayList<>();
        private Consumer<String> listener;
        private final Fx.Anim slide = new Fx.Anim(this, 1, 18f).epsilon(0.01f);
        private Rectangle from, target, current;

        public Segmented(String[][] options, String selected, Consumer<String> listener) {
            super(Theme.SURFACE, Theme.BORDER, 0);
            setRadius(-1);
            setShadow(false);
            this.listener = listener;
            setLayout(new FlowLayout(FlowLayout.LEFT, 0, 0));
            setBorder(BorderFactory.createEmptyBorder(3, 3, 3, 3));
            ButtonGroup group = new ButtonGroup();
            for (String[] o : options) {
                JToggleButton b = new JToggleButton(o[1]);
                b.setFocusable(false);
                b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                b.setContentAreaFilled(false);
                b.setBorderPainted(false);
                b.setOpaque(false);
                b.setRolloverEnabled(true);
                b.putClientProperty("FlatLaf.style", "focusWidth:0;margin:6,15,6,15");
                b.setForeground(Theme.MUTED);
                b.addChangeListener(e -> b.setForeground(b.isSelected() ? Theme.INK : Theme.MUTED));
                b.getModel().addChangeListener(e -> repaint());
                final String value = o[0];
                b.addActionListener(e -> {
                    if (this.listener != null) this.listener.accept(value);
                });
                group.add(b);
                add(b);
                buttons.add(b);
                values.add(value);
            }
            select(selected);
        }

        public void select(String value) {
            int i = values.indexOf(value);
            if (i < 0) i = 0;
            buttons.get(i).setSelected(true);
        }

        public void setOnChange(Consumer<String> l) { this.listener = l; }

        private Rectangle highlight() {
            for (JToggleButton b : buttons) {
                if (!b.isSelected()) continue;
                Rectangle to = b.getBounds();
                if (!to.equals(target)) {                   // the choice moved: glide from where we were
                    boolean glide = target != null && current != null && to.width > 0 && to.y == current.y;
                    target = to;
                    if (glide) {
                        from = current;
                        slide.snap(0);
                        slide.to(1);
                    } else {
                        from = null;
                    }
                }
                float t = from == null ? 1 : slide.get();
                if (t >= 1) return current = to;
                return current = new Rectangle(Math.round(from.x + (to.x - from.x) * t), to.y,
                        Math.round(from.width + (to.width - from.width) * t), to.height);
            }
            return null;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = smooth(g);
            for (JToggleButton b : buttons) {
                if (!b.isSelected() && b.getModel().isRollover()) {
                    g2.setColor(Theme.SURFACE2);
                    g2.fillRoundRect(b.getX(), b.getY(), b.getWidth(), b.getHeight(), b.getHeight(), b.getHeight());
                }
            }
            Rectangle r = highlight();
            if (r != null) {
                g2.setColor(Theme.ACCENT);
                g2.fillRoundRect(r.x, r.y, r.width, r.height, r.height, r.height);
            }
            g2.dispose();
        }
    }

    // ------------------------------------------------------------------ stem chip
    public static class Chip extends JToggleButton {
        private final Color color;
        private final Fx.Anim checked;
        private final Fx.Anim hover = new Fx.Anim(this, 0, 16f);

        public Chip(String stem, boolean on, Consumer<Boolean> listener) {
            super(Theme.stemTitle(stem), on);
            color = Theme.stemColor(stem);
            checked = new Fx.Anim(this, on ? 1 : 0, 15f);
            setFocusable(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setRolloverEnabled(true);
            setFont(Theme.font(14f, Font.BOLD));
            setMargin(new Insets(0, 0, 0, 0));
            setBorder(BorderFactory.createEmptyBorder(10, 40, 10, 18));
            addItemListener(e -> checked.to(isSelected() ? 1 : 0));
            getModel().addChangeListener(e -> hover.to(getModel().isRollover() ? 1 : 0));
            addActionListener(e -> {
                if (isSelected()) Fx.pop(this, 22, getHeight() / 2, color);
                listener.accept(isSelected());
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = smooth(g);
            float t = Math.max(0, Math.min(1, checked.get()));
            float w = getWidth() - 1, h = getHeight() - 1;
            RoundRectangle2D shape = new RoundRectangle2D.Float(0.5f, 0.5f, w, h, h, h);
            g2.setColor(Theme.mix(Theme.mix(Theme.SURFACE, color, hover.get() * 0.2), color, t));
            g2.fill(shape);
            g2.setColor(Theme.mix(Theme.BORDER, Theme.mix(color, Theme.INK, 0.28), Math.max(t, hover.get() * 0.7f)));
            g2.draw(shape);
            float cy = getHeight() / 2f;
            g2.setColor(Theme.DIM);
            if (t < 1) g2.draw(new Ellipse2D.Float(14.5f, cy - 7.5f, 15, 15));
            if (t > 0) {
                float d = 16 * t;
                g2.setColor(Theme.INK);
                g2.fill(new Ellipse2D.Float(22 - d / 2, cy - d / 2, d, d));
                g2.setColor(color);
                g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                Path2D tick = new Path2D.Float();
                tick.moveTo(22 - 4 * t, cy);
                tick.lineTo(22 - t, cy + 3 * t);
                tick.lineTo(22 + 4 * t, cy - 3 * t);
                g2.draw(tick);
            }
            g2.setFont(getFont());
            g2.setColor(Theme.mix(Theme.MUTED, Theme.INK, t));
            int ty = (getHeight() + g2.getFontMetrics().getAscent() - g2.getFontMetrics().getDescent()) / 2;
            g2.drawString(getText(), 40, ty);
            g2.dispose();
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            return new Dimension(getFontMetrics(getFont()).stringWidth(getText()) + 60, Math.max(d.height, 42));
        }
    }

    // ------------------------------------------------------------------ wrap layout
    /** FlowLayout that wraps onto several rows according to the container width. */
    public static class WrapLayout extends FlowLayout {
        public WrapLayout(int align, int hgap, int vgap) {
            super(align, hgap, vgap);
        }

        @Override
        public Dimension preferredLayoutSize(Container target) {
            return size(target, true);
        }

        @Override
        public Dimension minimumLayoutSize(Container target) {
            Dimension d = size(target, false);
            d.width -= getHgap() + 1;
            return d;
        }

        private Dimension size(Container target, boolean preferred) {
            synchronized (target.getTreeLock()) {
                int targetWidth = target.getSize().width;
                Container c = target;
                while (c.getSize().width == 0 && c.getParent() != null) c = c.getParent();
                targetWidth = c.getSize().width;
                if (targetWidth == 0) targetWidth = Integer.MAX_VALUE;
                int hgap = getHgap(), vgap = getVgap();
                Insets in = target.getInsets();
                int maxWidth = targetWidth - (in.left + in.right + hgap * 2);
                Dimension dim = new Dimension(0, 0);
                int rowW = 0, rowH = 0;
                for (Component m : target.getComponents()) {
                    if (!m.isVisible()) continue;
                    Dimension d = preferred ? m.getPreferredSize() : m.getMinimumSize();
                    if (rowW + d.width > maxWidth && rowW > 0) {
                        dim.width = Math.max(dim.width, rowW);
                        dim.height += rowH + vgap;
                        rowW = 0;
                        rowH = 0;
                    }
                    if (rowW != 0) rowW += hgap;
                    rowW += d.width;
                    rowH = Math.max(rowH, d.height);
                }
                dim.width = Math.max(dim.width, rowW);
                dim.height += rowH;
                dim.width += in.left + in.right + hgap * 2;
                dim.height += in.top + in.bottom + vgap * 2;
                return dim;
            }
        }
    }

    // ------------------------------------------------------------------ tables
    public static void styleTable(JTable t) {
        t.setRowHeight(40);
        t.setShowVerticalLines(false);
        t.setShowHorizontalLines(true);
        t.setIntercellSpacing(new Dimension(0, 1));
        t.setFillsViewportHeight(true);
        t.setFocusable(true);
        t.setBackground(Theme.SURFACE);
        t.setGridColor(Theme.LINE);
        t.setBorder(BorderFactory.createEmptyBorder());
        JTableHeader h = t.getTableHeader();
        h.setReorderingAllowed(false);
        h.setPreferredSize(new Dimension(10, 36));
        h.setDefaultRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable tb, Object v, boolean sel, boolean foc, int r, int c) {
                super.getTableCellRendererComponent(tb, v, false, false, r, c);
                setHorizontalAlignment(SwingConstants.LEFT);
                setOpaque(true);
                setBackground(Theme.SURFACE);
                setForeground(Theme.MUTED);
                setFont(Theme.font(12f, Font.BOLD));
                setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.LINE),
                        BorderFactory.createEmptyBorder(0, 14, 0, 14)));
                return this;
            }
        });
        DefaultTableCellRenderer pad = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable tb, Object v, boolean sel, boolean foc, int r, int c) {
                super.getTableCellRendererComponent(tb, v, sel, false, r, c);
                setBorder(BorderFactory.createEmptyBorder(0, 14, 0, 14));
                return this;
            }
        };
        t.setDefaultRenderer(Object.class, pad);
        t.setDefaultRenderer(String.class, pad);
    }

    /** Heading followed by content, with space below - one block of a page. */
    public static JPanel section(String heading, JComponent... parts) {
        JPanel p = column();
        p.add(left(heading(heading)));
        p.add(vgap(10));
        for (JComponent c : parts) p.add(left(c));
        p.add(vgap(26));
        return p;
    }

    public static JComponent vgap(int h) {
        return (JComponent) Box.createRigidArea(new Dimension(0, h));
    }

    public static JPanel column() {
        JPanel p = new JPanel();
        p.setOpaque(false);
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        return p;
    }

    public static <T extends JComponent> T left(T c) {
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        return c;
    }

    public static void setText(AbstractButton b, String t) {
        b.setText(t);
    }
}
