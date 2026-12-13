package aether;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * The app's own question windows: "do you trust this server?" and "what about this playlist?" (Download page),
 * and "delete these files?" (Player).
 */
final class Dialogs {
    private Dialogs() {}

    static final class Entry {
        final String url, title;
        final double seconds;

        Entry(String url, String title, double seconds) {
            this.url = url;
            this.title = title;
            this.seconds = seconds;
        }
    }

    /** What to do with a playlist. */
    static final class Choice {
        static final String EACH = "each", NOW = "now", ALL = "all", ONLY = "only", SINGLE = "single";
        final String mode;
        final List<Entry> entries;

        Choice(String mode, List<Entry> entries) {
            this.mode = mode;
            this.entries = entries;
        }
    }

    static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static JLabel text(String html, int width) {
        JLabel l = new JLabel("<html><body style='width:" + width + "px'>" + html + "</body></html>");
        l.setFont(Theme.font(14f, Font.PLAIN));
        l.setForeground(Theme.TEXT);
        l.setAlignmentX(0f);
        return l;
    }

    private static JDialog dialog(App app, String title, JPanel body, JPanel buttons) {
        JDialog d = new JDialog(app.frame, title, true);
        d.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        JPanel root = new JPanel(new BorderLayout(0, 18));
        root.setBackground(Theme.BG);
        root.setBorder(BorderFactory.createEmptyBorder(22, 24, 18, 24));
        root.add(body, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);
        d.setContentPane(root);
        d.getRootPane().registerKeyboardAction(e -> d.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
        return d;
    }

    private static JPanel buttonRow(JButton... buttons) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        row.setOpaque(false);
        for (JButton b : buttons) row.add(b);
        return row;
    }

    /** The answer to "delete these files?". */
    enum Delete { CANCEL, TRASH, FOREVER }

    /** Asks before files are deleted from the computer. Nothing is chosen by just pressing Enter or Escape. */
    static Delete delete(App app, List<java.io.File> files, boolean canTrash) {
        Delete[] result = {Delete.CANCEL};
        boolean windows = System.getProperty("os.name", "").startsWith("Windows");
        String bin = windows ? "Recycle Bin" : "Trash";
        JPanel body = Widgets.column();
        JLabel head = Widgets.heading(files.size() == 1 ? "Delete this file from your computer?"
                : "Delete these " + files.size() + " files from your computer?");
        head.setAlignmentX(0f);
        body.add(head);
        body.add(Widgets.vgap(10));
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < Math.min(5, files.size()); i++) {
            names.append("<b>").append(escape(files.get(i).getName())).append("</b><br>")
                    .append(escape(String.valueOf(files.get(i).getParent()))).append("<br>");
        }
        if (files.size() > 5) names.append("... and ").append(files.size() - 5).append(" more");
        body.add(text(names.toString(), 430));
        body.add(Widgets.vgap(10));
        body.add(text(canTrash ? "From the " + bin + " you can get a file back. Some drives, such as USB sticks and network "
                + "folders, have no " + bin + " and delete it for good."
                : "This computer has no " + bin + " the app can use: deleted files cannot be brought back.", 430));
        JButton cancel = Widgets.button("Cancel", Widgets.Kind.SECONDARY, null);
        JButton forever = Widgets.button("Delete for good", canTrash ? Widgets.Kind.GHOST : Widgets.Kind.PRIMARY, null);
        JButton trash = Widgets.button("Move to " + bin, Widgets.Kind.PRIMARY, null);
        JDialog d = dialog(app, "Delete from computer", body,
                canTrash ? buttonRow(cancel, forever, trash) : buttonRow(cancel, forever));
        cancel.addActionListener(e -> d.dispose());
        forever.addActionListener(e -> {
            result[0] = Delete.FOREVER;
            d.dispose();
        });
        trash.addActionListener(e -> {
            result[0] = Delete.TRASH;
            d.dispose();
        });
        d.setResizable(false);
        d.pack();
        d.setLocationRelativeTo(app.frame);
        cancel.requestFocusInWindow();
        d.setVisible(true);
        return result[0];
    }

    /** The warning shown before anything is sent through somebody else's machine. */
    static boolean trustThirdParty(App app, boolean cobalt, String server) {
        boolean[] yes = {false};
        JPanel body = Widgets.column();
        JLabel head = Widgets.heading(cobalt ? "You are using someone else's server" : "You are using someone else's proxy");
        head.setAlignmentX(0f);
        body.add(head);
        body.add(Widgets.vgap(10));
        body.add(text("<b>" + escape(server) + "</b> is run by a third party, not by Aether Audio. "
                + (cobalt ? "Its owner can see which links you download and your IP address, and the files you get come from it."
                          : "Its owner can see which sites you connect to, and your traffic passes through it."), 430));
        body.add(Widgets.vgap(10));
        body.add(text("<b>Whether to trust it is your decision and your responsibility.</b> Aether Audio does not run, check or "
                + "endorse it and is not responsible for what it does. Only use a service you trust and whose rules allow "
                + "this, and only download what you have the right to download.", 430));
        JButton ok = Widgets.button("I understand, use it", Widgets.Kind.PRIMARY, null);
        JButton no = Widgets.button("Cancel", Widgets.Kind.SECONDARY, null);
        JDialog d = dialog(app, "Third-party service", body, buttonRow(no, ok));
        ok.addActionListener(e -> {
            yes[0] = true;
            d.dispose();
        });
        no.addActionListener(e -> d.dispose());
        d.setResizable(false);
        d.pack();
        d.setLocationRelativeTo(app.frame);
        d.setVisible(true);
        return yes[0];
    }

    /**
     * Asks which videos to take and in what order to work on them.
     *
     * @param blocker why separating is not possible right now, or null
     * @param single  true when the link also names one particular video
     * @return null when the user backs out
     */
    static Choice playlist(App app, String title, List<Entry> entries, boolean single, String blocker, String settings) {
        boolean[] take = new boolean[entries.size()];
        Arrays.fill(take, true);
        AbstractTableModel model = new AbstractTableModel() {
            @Override public int getRowCount() { return entries.size(); }
            @Override public int getColumnCount() { return 3; }
            @Override public String getColumnName(int c) { return new String[]{"", "Video", "Length"}[c]; }
            @Override public Class<?> getColumnClass(int c) { return c == 0 ? Boolean.class : String.class; }
            @Override public boolean isCellEditable(int r, int c) { return c == 0; }

            @Override
            public Object getValueAt(int r, int c) {
                if (c == 0) return take[r];
                return c == 1 ? entries.get(r).title : SeparatePage.fmt(entries.get(r).seconds);
            }

            @Override
            public void setValueAt(Object v, int r, int c) {
                take[r] = (Boolean) v;
                fireTableCellUpdated(r, c);
            }
        };
        JTable table = new JTable(model);
        Widgets.styleTable(table);
        DefaultTableCellRenderer plain = new DefaultTableCellRenderer();
        plain.putClientProperty("html.disable", Boolean.TRUE);     // titles come from the web: show them as text
        plain.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
        table.getColumnModel().getColumn(1).setCellRenderer(plain);
        table.getColumnModel().getColumn(0).setMaxWidth(52);
        table.getColumnModel().getColumn(2).setMaxWidth(90);

        JPanel body = Widgets.column();
        JLabel head = Widgets.heading(title.length() > 60 ? title.substring(0, 59) + "..." : title);
        head.putClientProperty("html.disable", Boolean.TRUE);
        head.setAlignmentX(0f);
        body.add(head);
        body.add(Widgets.vgap(10));
        JScrollPane sp = new JScrollPane(table);
        sp.getViewport().setBackground(Theme.SURFACE);
        sp.setPreferredSize(new Dimension(560, 220));
        sp.setAlignmentX(0f);
        body.add(sp);
        JPanel pick = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        pick.setOpaque(false);
        pick.setAlignmentX(0f);
        Consumer<Boolean> all = v -> {
            Arrays.fill(take, v);
            model.fireTableDataChanged();
        };
        pick.add(Widgets.button("Select all", Widgets.Kind.GHOST, () -> all.accept(true)));
        pick.add(Widgets.button("Select none", Widgets.Kind.GHOST, () -> all.accept(false)));
        body.add(pick);
        body.add(Widgets.vgap(8));

        JLabel how = Widgets.heading("How should it run?");
        how.setAlignmentX(0f);
        body.add(how);
        body.add(Widgets.vgap(6));
        String[][] options = {
                {Choice.EACH, "One at a time: download a video, separate it, then download the next"},
                {Choice.NOW, "Side by side: keep downloading while finished videos are separated"},
                {Choice.ALL, "Download everything first, then separate them one by one"},
                {Choice.ONLY, "Only download (separate later)"}};
        String saved = app.settings.get("dlThen", Choice.ONLY);
        ButtonGroup group = new ButtonGroup();
        List<JRadioButton> radios = new ArrayList<>();
        for (String[] o : options) {
            JRadioButton r = new JRadioButton(o[1]);
            r.setName(o[0]);
            r.setOpaque(false);
            r.setForeground(Theme.TEXT);
            r.setFont(Theme.font(14f, Font.PLAIN));
            r.setAlignmentX(0f);
            r.setEnabled(blocker == null || o[0].equals(Choice.ONLY));
            r.setSelected(blocker == null ? o[0].equals(saved) : o[0].equals(Choice.ONLY));
            group.add(r);
            radios.add(r);
            body.add(r);
        }
        body.add(Widgets.vgap(6));
        JLabel note = text(escape(blocker != null ? "Separating is not available: " + blocker
                : "Separating uses what is set on the Separate tab now - " + settings + "."), 540);
        note.setFont(Theme.font(13f, Font.PLAIN));
        note.setForeground(blocker != null ? Theme.WARN : Theme.MUTED);
        body.add(note);

        Choice[] result = {null};
        JButton start = Widgets.button("Start", Widgets.Kind.PRIMARY, null);
        JButton one = Widgets.button("Just this video", Widgets.Kind.SECONDARY, null);
        JButton cancel = Widgets.button("Cancel", Widgets.Kind.GHOST, null);
        JDialog d = dialog(app, "Playlist - " + entries.size() + " videos", body,
                single ? buttonRow(cancel, one, start) : buttonRow(cancel, start));
        model.addTableModelListener(e -> {
            int n = 0;
            for (boolean b : take) if (b) n++;
            start.setEnabled(n > 0);
            start.setText(n == take.length ? "Start" : "Start (" + n + ")");
        });
        start.addActionListener(e -> {
            if (table.isEditing()) table.getCellEditor().stopCellEditing();
            List<Entry> chosen = new ArrayList<>();
            for (int i = 0; i < take.length; i++) if (take[i]) chosen.add(entries.get(i));
            String mode = Choice.ONLY;
            for (JRadioButton r : radios) if (r.isSelected()) mode = r.getName();
            if (blocker == null) app.settings.set("dlThen", mode);
            result[0] = new Choice(mode, chosen);
            d.dispose();
        });
        one.addActionListener(e -> {
            result[0] = new Choice(Choice.SINGLE, List.of());
            d.dispose();
        });
        cancel.addActionListener(e -> d.dispose());
        d.pack();
        d.setLocationRelativeTo(app.frame);
        d.setVisible(true);
        return result[0];
    }
}
