package aether;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Holds a page's sections. Narrow window: one column, in {@code order}. Wide window (16:9 full screen):
 * two equal columns, each section placed in the column it was given. The switch happens by itself when the
 * width crosses the threshold, so pages use the whole screen instead of a narrow strip.
 */
public final class Responsive extends JPanel {
    private static final class Entry {
        final JComponent comp;
        final int column;
        final int order;

        Entry(JComponent comp, int column, int order) {
            this.comp = comp;
            this.column = column;
            this.order = order;
        }
    }

    private final List<Entry> entries = new ArrayList<>();
    private final int threshold;
    private final int gap;
    private boolean wide;
    private boolean built;

    public Responsive(int threshold, int gap) {
        this.threshold = threshold;
        this.gap = gap;
        setOpaque(false);
        setAlignmentX(Component.LEFT_ALIGNMENT);
    }

    /** column: 0 = left, 1 = right (when wide); order: position when everything is in one column. */
    public Responsive add(JComponent c, int column, int order) {
        entries.add(new Entry(c, column, order));
        c.setAlignmentX(Component.LEFT_ALIGNMENT);
        built = false;
        rebuild();
        return this;
    }

    /** Re-arranges the blocks: one column on narrow windows, two side by side on wide ones. */
    private void rebuild() {
        removeAll();
        List<Entry> sorted = new ArrayList<>(entries);
        sorted.sort(Comparator.comparingInt(e -> e.order));
        if (!wide) {
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            for (Entry e : sorted) add(e.comp);
        } else {
            setLayout(new GridLayout(1, 2, gap, 0));
            for (int col = 0; col < 2; col++) {
                JPanel box = new JPanel();
                box.setOpaque(false);
                box.setLayout(new BoxLayout(box, BoxLayout.Y_AXIS));
                for (Entry e : sorted) if (e.column == col) box.add(e.comp);
                JPanel holder = new JPanel(new BorderLayout());
                holder.setOpaque(false);
                holder.add(box, BorderLayout.NORTH);
                holder.setBorder(BorderFactory.createEmptyBorder());
                add(holder);
            }
        }
        built = true;
        revalidate();
        repaint();
    }

    @Override
    public void setBounds(int x, int y, int w, int h) {
        super.setBounds(x, y, w, h);
        boolean nowWide = w >= threshold;
        if (nowWide != wide) {
            wide = nowWide;
            SwingUtilities.invokeLater(this::rebuild);
        }
    }

    public boolean isWide() {
        return wide && built;
    }
}
