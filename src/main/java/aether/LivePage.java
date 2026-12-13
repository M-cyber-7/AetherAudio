package aether;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.HierarchyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/**
 * What the three live sound tabs (Microphone, Voice changer, Sound output) have in common: the scrolling column of
 * cards, sliders, device lists, level meters and the microphone's Start button.
 */
class LivePage extends JPanel {
    final App app;
    final LiveAudio live;
    final Responsive layout = new Responsive(1080, 36);              // two columns when there is room

    private final List<Runnable> whenShown = new ArrayList<>(), whileShown = new ArrayList<>();
    private final Timer timer = new Timer(50, e -> whileShown.forEach(Runnable::run));

    LivePage(App app, String title, String subtitle) {
        this.app = app;
        this.live = app.live;
        setLayout(new BorderLayout());
        setOpaque(false);

        JPanel col = new Column();
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.setBorder(BorderFactory.createEmptyBorder(30, 40, 30, 40));
        col.setOpaque(false);
        Widgets.header(col, title, title, subtitle);
        col.add(layout);
        JScrollPane scroll = new JScrollPane(col, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setOpaque(false);
        scroll.setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        add(scroll, BorderLayout.CENTER);

        // meters and device lists are only kept up to date while the page is on screen
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) return;
            if (isShowing()) {
                whenShown.forEach(Runnable::run);
                timer.start();
            } else {
                timer.stop();
            }
        });
    }

    void whenShown(Runnable r) {
        whenShown.add(r);
    }

    void whileShown(Runnable r) {
        whileShown.add(r);
    }

    // ------------------------------------------------------------------ layout pieces
    Widgets.Round card(String title, int column, int order) {
        Widgets.Round r = new Widgets.Round(Theme.SURFACE, Theme.BORDER, 18);
        r.setLayout(new BoxLayout(r, BoxLayout.Y_AXIS));
        r.setBorder(BorderFactory.createEmptyBorder(20, 22, 20, 22));
        r.setAlignmentX(0f);
        r.add(Widgets.left(Widgets.heading(title)));
        r.add(Widgets.vgap(12));
        JPanel box = Widgets.column();
        box.add(r);
        box.add(Widgets.vgap(20));
        layout.add(box, column, order);
        return r;
    }

    /** A line of muted text that wraps. */
    static JComponent note(String text) {
        return Widgets.left(Widgets.paragraph(text, 380, Theme.MUTED));
    }

    static JPanel row(String name, JComponent... parts) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 2));
        p.setOpaque(false);
        if (name != null) {
            JLabel label = Widgets.label(name, 14f, Font.PLAIN, Theme.TEXT);
            label.setPreferredSize(new Dimension(150, 28));
            p.add(label);
        }
        for (JComponent c : parts) p.add(c);
        p.setAlignmentX(0f);
        p.setMaximumSize(new Dimension(Integer.MAX_VALUE, p.getPreferredSize().height));
        return p;
    }

    /** A slider with its value written beside it. */
    static JPanel slider(String name, int min, int max, int value, IntFunction<String> text, IntConsumer changed) {
        JSlider s = new JSlider(min, max, Math.max(min, Math.min(max, value)));
        s.setOpaque(false);
        s.setFocusable(false);
        s.setPreferredSize(new Dimension(190, 28));
        JLabel shown = Widgets.muted(text.apply(s.getValue()));
        shown.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 0));
        s.addChangeListener(e -> {
            shown.setText(text.apply(s.getValue()));
            changed.accept(s.getValue());
        });
        JPanel p = row(name, s, shown);
        p.putClientProperty("slider", s);
        return p;
    }

    // ------------------------------------------------------------------ devices
    private static final class Device {
        final String value, label;

        Device(String value, String label) {
            this.value = value;
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    /**
     * A list of sound devices that remembers its choice in the settings under {@code key}. {@code first} are choices
     * that are not devices, as {value, label} pairs.
     */
    JPanel devices(String name, String key, String def, boolean inputs, String[][] first, Runnable changed) {
        JComboBox<Device> box = new JComboBox<>();
        box.setPreferredSize(new Dimension(250, 32));
        box.setFocusable(false);
        boolean[] filling = {false};
        box.addActionListener(e -> {
            Device d = (Device) box.getSelectedItem();
            if (filling[0] || d == null) return;
            app.settings.set(key, d.value);
            changed.run();
        });
        whenShown(() -> {                                       // asking Windows for the list takes a moment
            Thread t = new Thread(() -> {
                List<String> names = inputs ? LiveAudio.inputs() : LiveAudio.outputs();
                SwingUtilities.invokeLater(() -> {
                    String chosen = app.settings.get(key, def);
                    filling[0] = true;
                    box.removeAllItems();
                    for (String[] f : first) box.addItem(new Device(f[0], f[1]));
                    if (inputs && key.equals("outSource")) {    // the cables first: those are what this is for
                        names.sort((a, b) -> Boolean.compare(!LiveAudio.looksVirtual(a), !LiveAudio.looksVirtual(b)));
                    }
                    for (String n : names) box.addItem(new Device(n, n));
                    int at = -1;
                    for (int i = 0; i < box.getItemCount(); i++) {
                        if (box.getItemAt(i).value.equals(chosen)) at = i;
                    }
                    if (at < 0) {
                        box.addItem(new Device(chosen, chosen + " (not connected)"));
                        at = box.getItemCount() - 1;
                    }
                    box.setSelectedIndex(at);
                    filling[0] = false;
                });
            }, "aether-devices");
            t.setDaemon(true);
            t.start();
        });
        return row(name, box);
    }

    // ------------------------------------------------------------------ meters
    /** A level bar from -60 dB to full; {@code mark} draws a line at another level (the noise gate). */
    static final class Meter extends JComponent {
        private float shown = -60, mark = Float.NaN;

        Meter() {
            setPreferredSize(new Dimension(250, 12));
        }

        void set(float level, float markDb) {
            float db = Math.max(-60, Math.min(0, Dsp.toDb(level)));
            float next = db > shown ? db : Math.max(db, shown - 2.5f);       // falls slowly enough to be read
            if (next != shown || markDb != mark) {
                shown = next;
                mark = markDb;
                repaint();
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Widgets.smooth(g);
            int w = getWidth(), h = Math.min(getHeight(), 10), y = (getHeight() - h) / 2;
            g2.setColor(Theme.SURFACE2);
            g2.fillRoundRect(0, y, w, h, h, h);
            int fill = Math.round((shown + 60) / 60f * w);
            if (fill > 0) {
                g2.setColor(shown > -3 ? Theme.DANGER_FG : Theme.GOOD);
                g2.fillRoundRect(0, y, Math.max(h, fill), h, h, h);
            }
            if (mark > -60) {
                g2.setColor(Theme.TEXT);
                g2.fillRect(Math.round((mark + 60) / 60f * w) - 1, y - 2, 2, h + 4);
            }
            g2.dispose();
        }
    }

    // ------------------------------------------------------------------ the microphone's switch
    /** Start / Stop, what is going on, and how loud the voice comes in and goes out. */
    JPanel micSwitch() {
        JPanel col = Widgets.column();
        JButton button = Widgets.button("Start microphone", Widgets.Kind.PRIMARY, null);
        JLabel state = Widgets.muted("Off");
        state.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 0));
        Meter in = new Meter(), out = new Meter();
        Runnable show = () -> {
            boolean on = live.mic.running();
            String text = on ? "Stop microphone" : "Start microphone";
            if (!button.getText().equals(text)) button.setText(text);
            String why = live.micProblem != null ? live.micProblem : live.mic.error();
            String says = on ? "Listening" + (live.voice.gateOpen ? "" : " - below the noise gate") : why != null ? why : "Off";
            if (!state.getText().equals(says)) {
                state.setText(says);
                state.setToolTipText(says);
                state.setForeground(on ? Theme.GOOD : why != null ? Theme.DANGER_FG : Theme.MUTED);
            }
            float gate = live.voice.gate > -89 ? live.voice.gate : Float.NaN;
            in.set(on ? live.voice.inputPeak : 0, gate);
            out.set(on ? live.voice.outputPeak : 0, Float.NaN);
        };
        button.addActionListener(e -> {
            if (live.mic.running()) {
                live.mic.stop();
            } else {
                String why = live.startMic();
                if (why != null) app.toast(why, App.Toast.WARN);
            }
            app.liveChanged();
            show.run();
        });
        whenShown(show);
        whileShown(show);
        col.add(row(null, button, state));
        col.add(Widgets.vgap(10));
        col.add(row("Coming in", in));
        col.add(row("Going out", out));
        col.setAlignmentX(0f);
        return col;
    }

    /** After a device was changed: carry on with the new one. */
    void restartMic() {
        if (!live.mic.running()) return;
        String why = live.startMic();
        if (why != null) app.toast(why, App.Toast.WARN);
        app.liveChanged();
    }

    static String decibels(int v) {
        return (v > 0 ? "+" : "") + v + " dB";
    }

    private static final class Column extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 200; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }
}
