package aether;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The Models tab: see what is installed, add models (button or drag and drop), remove them. */
public final class ModelsPage extends JPanel {
    static final Set<String> WEIGHTS = Set.of("th", "ckpt", "onnx", "pth");
    static final Set<String> CONFIGS = Set.of("yaml", "yml");

    private final App app;
    private final List<Model> rows = new ArrayList<>();
    private final TableModel model = new TableModel();
    private final JTable table = new JTable(model);
    private final DropCard dropCard = new DropCard();
    private final Widgets.Round listCard = Widgets.card();
    private final JLabel listTitle = Widgets.heading("Installed models");
    private final JLabel emptyNote = Widgets.muted("Nothing installed yet. Add a model above to get started.");
    private final JLabel detail = Widgets.muted(" ");
    private final JLabel folderPath = Widgets.label("", 14f, Font.PLAIN, Theme.TEXT);
    private final JProgressBar busyBar = new Fancy.GlowBar();
    private final JLabel busyText = Widgets.muted(" ");
    private final JPanel busyRow = new JPanel(new BorderLayout(14, 0));
    private final List<JComponent> actions = new ArrayList<>();
    private boolean busy;
    private JPanel listFoot;

    public ModelsPage(App app) {
        this.app = app;
        setLayout(new BorderLayout());
        setOpaque(false);

        JPanel col = new Column();
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.setBorder(BorderFactory.createEmptyBorder(30, 40, 30, 40));
        col.setOpaque(false);

        Widgets.header(col, "Models", "Models", "The AI models that do the separating. Add the ones you want, remove the ones you do not.");

        Responsive layout = new Responsive(1080, 36);
        col.add(layout);
        JPanel dropBox = Widgets.column();
        dropCard.setAlignmentX(0f);
        dropBox.add(dropCard);
        dropBox.add(Widgets.vgap(10));

        busyRow.setOpaque(false);
        busyBar.setIndeterminate(true);
        busyBar.setPreferredSize(new Dimension(180, 8));
        busyRow.add(busyBar, BorderLayout.WEST);
        busyRow.add(busyText, BorderLayout.CENTER);
        busyRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 24));
        busyRow.setAlignmentX(0f);
        busyRow.setVisible(false);
        dropBox.add(busyRow);
        dropBox.add(Widgets.vgap(14));
        layout.add(dropBox, 0, 0);

        // ------------------------------------------------------------ installed list
        listCard.setLayout(new BorderLayout());
        listCard.setBorder(BorderFactory.createEmptyBorder(16, 6, 8, 6));
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.setBorder(BorderFactory.createEmptyBorder(0, 14, 10, 8));
        head.add(listTitle, BorderLayout.WEST);
        JPanel ha = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        ha.setOpaque(false);
        ha.add(track(Widgets.button("Rescan", Widgets.Kind.GHOST, this::rescan)));
        ha.add(Widgets.button("Open folder", Widgets.Kind.GHOST, () -> App.open(app.settings.dir("modelsDir"))));
        head.add(ha, BorderLayout.EAST);
        listCard.add(head, BorderLayout.NORTH);

        Widgets.styleTable(table);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.setRowHeight(46);
        table.getColumnModel().getColumn(0).setPreferredWidth(220);
        table.getColumnModel().getColumn(0).setMinWidth(130);
        table.getColumnModel().getColumn(1).setMinWidth(80);
        table.getColumnModel().getColumn(1).setPreferredWidth(85);
        table.getColumnModel().getColumn(1).setMaxWidth(130);
        table.getColumnModel().getColumn(2).setMinWidth(78);
        table.getColumnModel().getColumn(2).setPreferredWidth(80);
        table.getColumnModel().getColumn(2).setMaxWidth(100);
        table.getColumnModel().getColumn(3).setMinWidth(135);
        table.getColumnModel().getColumn(3).setPreferredWidth(135);
        table.getColumnModel().getColumn(3).setMaxWidth(170);
        table.getColumnModel().getColumn(4).setMinWidth(72);
        table.getColumnModel().getColumn(4).setPreferredWidth(80);
        table.getColumnModel().getColumn(3).setCellRenderer(new StemsRenderer());
        table.getColumnModel().getColumn(4).setCellRenderer(new StatusRenderer());
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) refreshDetail();
        });
        table.getInputMap().put(javax.swing.KeyStroke.getKeyStroke("DELETE"), "del");
        table.getActionMap().put("del", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                removeSelected();
            }
        });
        table.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) useSelected();
            }
        });
        JScrollPane sp = new JScrollPane(table);
        sp.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.LINE));
        sp.getViewport().setBackground(Theme.SURFACE);
        sp.setPreferredSize(new Dimension(100, 300));
        JPanel center = new JPanel(new BorderLayout());
        center.setOpaque(false);
        center.add(sp, BorderLayout.CENTER);
        emptyNote.setBorder(BorderFactory.createEmptyBorder(14, 14, 6, 14));
        center.add(emptyNote, BorderLayout.SOUTH);
        listCard.add(center, BorderLayout.CENTER);

        JPanel foot = new JPanel(new BorderLayout());
        foot.setOpaque(false);
        foot.setBorder(BorderFactory.createEmptyBorder(6, 8, 4, 8));
        JPanel fb = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        fb.setOpaque(false);
        fb.add(track(Widgets.button("Use for separation", Widgets.Kind.PRIMARY, this::useSelected)));
        fb.add(track(Widgets.button("Remove selected", Widgets.Kind.DANGER, this::removeSelected)));
        foot.add(fb, BorderLayout.NORTH);
        detail.setBorder(BorderFactory.createEmptyBorder(2, 10, 6, 10));
        foot.add(detail, BorderLayout.SOUTH);
        listFoot = foot;
        listCard.add(foot, BorderLayout.SOUTH);
        listCard.setAlignmentX(0f);
        JPanel listBox = Widgets.column();
        listBox.add(listCard);
        listBox.add(Widgets.vgap(20));
        layout.add(listBox, 1, 2);

        // ------------------------------------------------------------ folder + help
        JPanel fr = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        fr.setOpaque(false);
        fr.add(Widgets.muted("Models folder"));
        fr.add(javax.swing.Box.createHorizontalStrut(10));
        fr.add(folderPath);
        fr.add(javax.swing.Box.createHorizontalStrut(6));
        fr.add(track(Widgets.button("Change", Widgets.Kind.GHOST, this::changeFolder)));
        fr.setAlignmentX(0f);
        JPanel folderBox = Widgets.column();
        folderBox.add(fr);
        folderBox.add(Widgets.vgap(16));
        layout.add(folderBox, 0, 3);

        Widgets.Round help = Widgets.card();
        help.setLayout(new BoxLayout(help, BoxLayout.Y_AXIS));
        help.setBorder(BorderFactory.createEmptyBorder(18, 22, 18, 22));
        help.add(Widgets.left(Widgets.heading("Which files make a model?")));
        help.add(Widgets.vgap(8));
        GuidePage.Wrap helpText = new GuidePage.Wrap(
                "<b>Roformer / MDX23C</b>: a <code>.ckpt</code> plus its <code>.yaml</code> config. "
                        + "<b>Demucs</b>: a <code>.yaml</code> plus the <code>.th</code> files it names. "
                        + "<b>MDX</b>: one <code>.onnx</code> file. <b>VR</b>: one <code>.pth</code> file.<br><br>"
                        + "Select or drop all the files of a model <b>together</b> (or drop the folder that holds them) so they stay side by side. "
                        + "Removing a model sends its files to the Recycle Bin / Trash, so you can still get them back.", Theme.MUTED);
        helpText.setAlignmentX(0f);
        help.add(helpText);
        help.setAlignmentX(0f);
        layout.add(help, 0, 4);
        layout.add(moreModels(), 1, 5);

        JScrollPane scroll = new JScrollPane(col, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setOpaque(false);
        scroll.setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        add(scroll, BorderLayout.CENTER);

        app.onModelsChanged(this::refresh);
        refresh();
    }

    /** Remembers a control that must be disabled while files are being copied. */
    private <T extends JComponent> T track(T c) {
        actions.add(c);
        return c;
    }

    // ================================================================== file kinds
    /** True for a model file (weights or config) or a folder that contains weights. */
    public static boolean looksLikeModel(File f) {
        if (f.isDirectory()) {
            try (Stream<Path> w = Files.walk(f.toPath(), 3)) {
                return w.limit(3000).anyMatch(p -> Files.isRegularFile(p) && WEIGHTS.contains(ext(p.getFileName().toString())));
            } catch (IOException e) {
                return false;
            }
        }
        String e = ext(f.getName());
        return WEIGHTS.contains(e) || CONFIGS.contains(e);
    }

    private static String ext(String name) {
        int i = name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    // ================================================================== table state
    public void refresh() {
        rows.clear();
        rows.addAll(app.models());
        model.fireTableDataChanged();
        double total = rows.stream().mapToDouble(m -> m.sizeMb).sum();
        listTitle.setText("Installed models (" + rows.size() + (rows.isEmpty() ? ")" : ")  -  " + sizeText(total)));
        emptyNote.setVisible(rows.isEmpty());
        if (listFoot != null) listFoot.setVisible(!rows.isEmpty());
        Path dir = app.settings.dir("modelsDir");
        String p = dir.toString();
        folderPath.setText(p.length() > 70 ? p.substring(0, 28) + " ... " + p.substring(p.length() - 36) : p);
        folderPath.setToolTipText(p);
        refreshDetail();
        applyBusy();
    }

    private static String sizeText(double mb) {
        return mb >= 1024 ? String.format("%.1f GB", mb / 1024) : String.format("%.0f MB", mb);
    }

    private void refreshDetail() {
        int[] sel = table.getSelectedRows();
        if (sel.length == 0) {
            detail.setText(rows.isEmpty() ? " " : "Select a model to see where it lives. Double-click one to use it.");
        } else if (sel.length == 1) {
            Model m = rows.get(table.convertRowIndexToModel(sel[0]));
            detail.setText(m.files.isEmpty() ? m.path : String.join("   |   ", m.files.stream().map(f -> Path.of(f).getFileName().toString()).collect(Collectors.toList())));
        } else {
            detail.setText(sel.length + " models selected");
        }
    }

    /** The models selected in the table, in table order. */
    private List<Model> selectedModels() {
        List<Model> out = new ArrayList<>();
        for (int r : table.getSelectedRows()) out.add(rows.get(table.convertRowIndexToModel(r)));
        return out;
    }

    // ================================================================== adding
    public void setDragActive(boolean on) {
        dropCard.setHighlight(on);
    }

    private void browseFiles() {
        String last = app.settings.get("lastModelBrowse", "");
        List<File> files = Pickers.files(app.frame, "Choose model files (select all files of a model together)",
                last.isEmpty() ? null : new File(last), true,
                "Model files", "*.th;*.ckpt;*.onnx;*.pth;*.yaml;*.yml", "All files", "*.*");
        if (!files.isEmpty()) {
            app.settings.set("lastModelBrowse", files.get(0).getParent());
            addModels(files);
        }
    }

    private void browseFolder() {
        String last = app.settings.get("lastModelBrowse", "");
        File dir = Pickers.folder(app.frame, "Choose a folder that contains a model", last.isEmpty() ? null : new File(last));
        if (dir != null) addModels(List.of(dir));
    }

    /** Copies model files / model folders into the models folder (in the background), then rescans. */
    public void addModels(List<File> dropped) {
        if (busy) {
            app.toast("Wait for the current copy to finish.", App.Toast.WARN);
            return;
        }
        if (app.engine.python() == null) {
            app.log("Adding models while Python is missing: the list will fill in once the engine is set up.");
        }
        Path root = app.settings.dir("modelsDir");
        setBusy(true, "Preparing...");
        Thread t = new Thread(() -> {
            int copied = 0, existed = 0, skipped = 0;
            List<String> errors = new ArrayList<>();
            try {
                // 1) gather (source file, destination file)
                Map<Path, Path> plan = new java.util.LinkedHashMap<>();
                for (File f : dropped) {
                    if (f.isDirectory()) {
                        Path base = f.toPath();
                        Path dest = root.resolve(f.getName());
                        try (Stream<Path> walk = Files.walk(base)) {
                            for (Path p : walk.filter(Files::isRegularFile).collect(Collectors.toList())) {
                                String e = ext(p.getFileName().toString());
                                if (WEIGHTS.contains(e) || CONFIGS.contains(e) || e.equals("json")) plan.put(p, dest.resolve(base.relativize(p).toString()));
                                else skipped++;
                            }
                        }
                    } else {
                        String e = ext(f.getName());
                        if (WEIGHTS.contains(e) || CONFIGS.contains(e)) plan.put(f.toPath(), root.resolve(f.getName()));
                        else skipped++;
                    }
                }
                if (plan.isEmpty()) {
                    SwingUtilities.invokeLater(() -> app.toast("Those are not model files (.th .ckpt .onnx .pth .yaml).", App.Toast.WARN));
                    return;
                }
                int i = 0;
                for (Map.Entry<Path, Path> e : plan.entrySet()) {
                    i++;
                    Path src = e.getKey(), dst = e.getValue();
                    final String msg = "Copying " + i + " of " + plan.size() + ":  " + src.getFileName();
                    SwingUtilities.invokeLater(() -> busyText.setText(msg));
                    if (src.toAbsolutePath().normalize().equals(dst.toAbsolutePath().normalize())) {
                        existed++;
                        continue;
                    }
                    if (Files.exists(dst) && Files.size(dst) == Files.size(src)) {
                        existed++;
                        continue;
                    }
                    try {
                        Files.createDirectories(dst.getParent());
                        Path tmp = dst.resolveSibling(dst.getFileName() + ".part");
                        Files.copy(src, tmp, StandardCopyOption.REPLACE_EXISTING);
                        Files.move(tmp, dst, StandardCopyOption.REPLACE_EXISTING);
                        copied++;
                    } catch (IOException ex) {
                        errors.add(src.getFileName() + ": " + ex.getMessage());
                    }
                }
            } catch (IOException ex) {
                errors.add(ex.getMessage());
            } finally {
                final int c = copied, ex = existed, sk = skipped;
                final List<String> errs = errors;
                SwingUtilities.invokeLater(() -> busyText.setText("Scanning models..."));
                app.reloadModels();
                SwingUtilities.invokeLater(() -> {
                    setBusy(false, "");
                    app.log("Models: copied " + c + ", already there " + ex + ", skipped " + sk + (errs.isEmpty() ? "" : ", errors: " + errs));
                    if (!errs.isEmpty()) app.toast("Could not copy: " + errs.get(0), App.Toast.BAD);
                    else if (c > 0) app.toast("Added " + c + " file" + (c == 1 ? "" : "s") + " - " + app.models().size() + " model(s) available."
                            + warnHint(), App.Toast.GOOD);
                    else if (ex > 0) app.toast("Those files are already in the models folder.", App.Toast.INFO);
                });
            }
        }, "aether-add-models");
        t.setDaemon(true);
        t.start();
    }

    /** A short note for the status line when some model is missing a file. */
    private String warnHint() {
        for (Model m : app.models()) if (!m.warning.isEmpty() && !m.usable()) return "  Some models still need a file - see Status.";
        return "";
    }

    // ================================================================== removing
    private boolean canTrash() {
        return Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH);
    }

    private void removeSelected() {
        if (busy) return;
        List<Model> sel = selectedModels();
        if (sel.isEmpty()) {
            app.toast("Select the model(s) to remove first.", App.Toast.INFO);
            return;
        }
        Path root = app.settings.dir("modelsDir").toAbsolutePath().normalize();
        // a file is removed only when no model that stays still needs it (config files can be shared)
        Set<String> keep = new LinkedHashSet<>();
        for (Model m : rows) if (!sel.contains(m)) keep.addAll(m.files);
        Set<Path> toRemove = new LinkedHashSet<>();
        double mb = 0;
        for (Model m : sel) {
            for (String f : m.files) {
                Path p = Path.of(f).toAbsolutePath().normalize();
                if (keep.contains(f) || !p.startsWith(root) || !Files.exists(p)) continue;
                toRemove.add(p);
            }
            mb += m.sizeMb;
        }
        if (toRemove.isEmpty()) {
            app.toast("Nothing to remove - the files are shared with another model or outside the models folder.", App.Toast.WARN);
            return;
        }
        StringBuilder msg = new StringBuilder();
        msg.append(sel.size() == 1 ? "Remove \"" + sel.get(0).name + "\"?" : "Remove " + sel.size() + " models?").append("\n\n");
        int shown = 0;
        for (Path p : toRemove) {
            if (shown++ >= 8) {
                msg.append("... and ").append(toRemove.size() - 8).append(" more file(s)\n");
                break;
            }
            msg.append("   ").append(root.relativize(p)).append('\n');
        }
        msg.append("\n").append(canTrash() ? "The files will be moved to the Recycle Bin / Trash, so you can restore them."
                : "This computer has no trash that Java can use - the files will be DELETED for good.");
        int choice = JOptionPane.showConfirmDialog(app.frame, msg.toString(), "Remove models",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) return;

        setBusy(true, "Removing...");
        final boolean trash = canTrash();
        Thread t = new Thread(() -> {
            int ok = 0;
            List<String> errors = new ArrayList<>();
            for (Path p : toRemove) {
                try {
                    if (trash && Desktop.getDesktop().moveToTrash(p.toFile())) ok++;
                    else {
                        Files.deleteIfExists(p);
                        ok++;
                    }
                } catch (IOException | RuntimeException ex) {
                    errors.add(p.getFileName() + ": " + ex.getMessage());
                }
            }
            // tidy: remove empty folders inside the models folder
            for (Path p : toRemove) {
                Path dir = p.getParent();
                while (dir != null && !dir.equals(root) && dir.startsWith(root)) {
                    try (Stream<Path> s = Files.list(dir)) {
                        if (s.findAny().isPresent()) break;
                    } catch (IOException ex) {
                        break;
                    }
                    try {
                        Files.deleteIfExists(dir);
                    } catch (IOException ex) {
                        break;
                    }
                    dir = dir.getParent();
                }
            }
            final int done = ok;
            app.reloadModels();
            SwingUtilities.invokeLater(() -> {
                setBusy(false, "");
                app.log("Removed " + done + " model file(s)" + (errors.isEmpty() ? "" : "; errors: " + errors));
                if (errors.isEmpty()) app.toast("Removed " + done + " file" + (done == 1 ? "" : "s") + (trash ? " (moved to the Recycle Bin)." : "."), App.Toast.GOOD);
                else app.toast("Could not remove: " + errors.get(0), App.Toast.BAD);
            });
        }, "aether-remove-models");
        t.setDaemon(true);
        t.start();
    }

    // ================================================================== other actions
    private void useSelected() {
        List<Model> sel = selectedModels();
        if (sel.isEmpty()) {
            app.toast("Select a model first.", App.Toast.INFO);
            return;
        }
        Model m = sel.get(0);
        if (!m.usable()) {
            app.toast(m.warningText(), App.Toast.WARN);
            return;
        }
        app.selectModel(m);
        app.toast("\"" + m.name + "\" will be used for separation.", App.Toast.GOOD);
        app.showPage("separate");
    }

    private void rescan() {
        if (busy) return;
        setBusy(true, "Scanning models...");
        Thread t = new Thread(() -> {
            app.reloadModels();
            SwingUtilities.invokeLater(() -> setBusy(false, ""));
        }, "aether-rescan");
        t.setDaemon(true);
        t.start();
    }

    private void changeFolder() {
        File dir = Pickers.folder(app.frame, "Choose the models folder", app.settings.dir("modelsDir").toFile());
        if (dir != null) {
            app.settings.set("modelsDir", dir.getAbsolutePath());
            rescan();
        }
    }

    private void setBusy(boolean b, String text) {
        busy = b;
        busyText.setText(text);
        busyRow.setVisible(b);
        applyBusy();
    }

    /** Enables or disables the page's controls to match {@code busy}. */
    private void applyBusy() {
        for (JComponent c : actions) c.setEnabled(!busy);
        dropCard.setEnabledButtons(!busy);
    }

    // ================================================================== where to get models
    private static final String HF = "https://huggingface.co/";

    /** {name, what it is for, files to download, page under huggingface.co}. Pages and file names checked December 2026. */
    private static final String[][] MORE = {
            {"BS-RoFormer Resurrection", "Vocals. Small (about 200 MB), a good first try. The files with <i>Inst</i> in the name give the instrumental.",
                    "<code>BS-Roformer-Resurrection.ckpt</code> + <code>BS-Roformer-Resurrection-Config.yaml</code>",
                    "pcunwa/BS-Roformer-Resurrection"},
            {"Mel-Band RoFormer Instrumental", "A clean backing track without the singing (about 900 MB).",
                    "<code>mel_band_roformer_instrumental_becruily.ckpt</code> + <code>config_instrumental_becruily.yaml</code>",
                    "becruily/mel-band-roformer-instrumental"},
            {"Mel-Band RoFormer Karaoke", "Takes out the lead voice for karaoke (about 1.7 GB).",
                    "<code>mel_band_roformer_karaoke_becruily.ckpt</code> + <code>config_karaoke_becruily.yaml</code>",
                    "becruily/mel-band-roformer-karaoke"},
            {"De-reverb", "Removes room echo from vocals (about 900 MB, GPL-3.0).",
                    "<code>dereverb_mel_band_roformer_anvuew_sdr_19.1729.ckpt</code> + <code>dereverb_mel_band_roformer_anvuew.yaml</code>",
                    "anvuew/dereverb_mel_band_roformer"},
            {"UVR model collection", "Many models of every type: MDX-Net, VR, MDX23C, Demucs, RoFormer.",
                    "open the <code>models</code> folder on the page", "Politrees/UVR_resources"},
    };

    private JComponent moreModels() {
        Widgets.Round card = Widgets.card();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(BorderFactory.createEmptyBorder(18, 22, 18, 22));
        card.add(Widgets.left(Widgets.heading("Get more models")));
        card.add(Widgets.vgap(8));
        GuidePage.Wrap intro = new GuidePage.Wrap("Popular free models on Hugging Face, made by their own authors. Download "
                + "<b>both files</b> of a model, then drop them here together. New models do not always work with the engine, "
                + "and each has its own terms of use. Some model files can run code on your computer, so only add models "
                + "from authors you trust.", Theme.MUTED);
        intro.setAlignmentX(0f);
        card.add(intro);
        for (String[] m : MORE) {
            card.add(Widgets.vgap(12));
            card.add(Widgets.rule());
            card.add(Widgets.vgap(10));
            JPanel row = new JPanel(new BorderLayout(14, 0));
            row.setOpaque(false);
            row.setAlignmentX(0f);
            row.add(new GuidePage.Wrap("<b>" + m[0] + "</b><br>" + m[1] + "<br>" + m[2], Theme.MUTED), BorderLayout.CENTER);
            JPanel side = new JPanel(new BorderLayout());
            side.setOpaque(false);
            JButton open = Widgets.button("Open page", Widgets.Kind.SECONDARY, () -> DownloadPage.browse(app, HF + m[3]));
            open.setToolTipText(HF + m[3]);
            side.add(open, BorderLayout.NORTH);
            row.add(side, BorderLayout.EAST);
            card.add(row);
        }
        card.add(Widgets.vgap(12));
        card.add(Widgets.left(Widgets.button("Search Hugging Face for more", Widgets.Kind.GHOST,
                () -> DownloadPage.browse(app, HF + "models?search=roformer"))));
        card.setAlignmentX(0f);
        return card;
    }

    // ================================================================== table pieces
    private final class TableModel extends AbstractTableModel {
        private final String[] cols = {"Model", "Type", "Size", "Stems", "Status"};

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }

        @Override
        public Object getValueAt(int r, int c) {
            Model m = rows.get(r);
            switch (c) {
                case 0: return m == app.selectedModel() ? m.name + "   (in use)" : m.name;
                case 1: return m.label;
                case 2: return sizeText(m.sizeMb);
                case 3: return m;
                default: return m;
            }
        }
    }

    private static final class StemsRenderer extends DefaultTableCellRenderer {
        private List<String> stems = new ArrayList<>();

        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
            super.getTableCellRendererComponent(t, "", sel, false, r, c);
            stems = v instanceof Model ? ((Model) v).stems : new ArrayList<>();
            setToolTipText(stems.stream().map(Theme::stemTitle).collect(Collectors.joining(", ")));
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = Widgets.smooth(g);
            int x = 14, y = getHeight() / 2 - 6;
            for (String s : stems) {
                g2.setColor(Theme.stemColor(s));
                g2.fillOval(x, y, 12, 12);
                g2.setColor(Theme.mix(Theme.stemColor(s), Theme.INK, 0.4));
                g2.setStroke(new BasicStroke(1f));
                g2.drawOval(x, y, 12, 12);
                x += 17;
            }
            g2.dispose();
        }
    }

    private static final class StatusRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
            Model m = (Model) v;
            String text;
            Color col;
            if (m.warning.isEmpty()) {
                text = "Ready";
                col = Theme.GOOD;
            } else if (m.usable()) {
                text = m.warningText();
                col = Theme.WARN;
            } else {
                text = m.warningText();
                col = Theme.BAD;
            }
            super.getTableCellRendererComponent(t, text, sel, false, r, c);
            setForeground(col);
            setToolTipText(text);
            setFont(getFont().deriveFont(m.warning.isEmpty() ? Font.BOLD : Font.PLAIN));
            setBorder(BorderFactory.createEmptyBorder(0, 14, 0, 14));
            return this;
        }
    }

    /** Drop area with the two add buttons. */
    private final class DropCard extends Widgets.Round {
        private boolean highlight;
        private final List<JComponent> btns = new ArrayList<>();
        private final Fx.Field field = new Fx.Field(12);
        private float time;

        DropCard() {
            super(Theme.SURFACE, null, 0);
            setLayout(new BorderLayout(0, 14));
            setBorder(BorderFactory.createEmptyBorder(22, 26, 22, 26));
            Fx.ambient(this, dt -> {
                time += dt;
                field.step(dt, getHeight(), highlight ? 1.8f : 0);
                return true;
            }, () -> highlight);
            JPanel text = Widgets.column();
            JLabel big = Widgets.label("Drop models here", 19f, Font.PLAIN, Theme.TEXT);
            big.setFont(Theme.display(21f, Font.PLAIN));
            big.setAlignmentX(0f);
            JLabel small = Widgets.muted(".ckpt + .yaml   -   .th + .yaml   -   .onnx   -   .pth");
            small.setAlignmentX(0f);
            JLabel small2 = Widgets.muted("Copied into your models folder - your originals stay put.");
            small2.setAlignmentX(0f);
            text.add(big);
            text.add(Widgets.vgap(6));
            text.add(small);
            text.add(Widgets.vgap(2));
            text.add(small2);
            add(text, BorderLayout.CENTER);
            JPanel b = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
            b.setOpaque(false);
            JComponent a1 = Widgets.button("Add model files", Widgets.Kind.PRIMARY, ModelsPage.this::browseFiles);
            JComponent a2 = Widgets.button("Add folder", Widgets.Kind.SECONDARY, ModelsPage.this::browseFolder);
            btns.add(a1);
            btns.add(a2);
            b.add(a1);
            b.add(javax.swing.Box.createHorizontalStrut(10));
            b.add(a2);
            add(b, BorderLayout.SOUTH);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 178));
            setPreferredSize(new Dimension(100, 178));
        }

        void setEnabledButtons(boolean on) {
            for (JComponent c : btns) c.setEnabled(on);
        }

        void setHighlight(boolean on) {
            highlight = on;
            setFill(on ? Theme.dropHighlight() : Theme.SURFACE);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            field.paint(g2, getWidth(), getHeight(), highlight ? 0.95f : 0.4f);
            Fancy.dashed(g2, getWidth(), getHeight(), highlight, time);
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
