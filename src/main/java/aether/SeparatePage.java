package aether;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The main page: add files, pick a model and stems, start the separation. */
public final class SeparatePage extends JPanel {
    static final Set<String> AUDIO = Set.of("wav", "mp3", "flac", "ogg", "m4a", "aac", "wma", "opus", "aiff", "aif");
    static final Set<String> VIDEO = Set.of("mp4", "mkv", "avi", "mov", "webm", "flv", "wmv", "m4v", "ts", "mts");

    static final class Item {
        final File file;
        boolean video;
        double duration = -1;
        String status = "Waiting";

        Item(File file) {
            this.file = file;
            this.video = VIDEO.contains(ext(file.getName()));
        }
    }

    private static String ext(String name) {
        int i = name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    private final App app;
    private final List<Item> items = new ArrayList<>();
    private final List<String[]> results = new ArrayList<>();      // {label, path}
    private final Map<String, Map<String, Boolean>> stemMemory = new HashMap<>();
    private final Map<String, Boolean> stemState = new LinkedHashMap<>();          // saved as audio files
    private final Map<String, Map<String, Boolean>> videoMemory = new HashMap<>();
    private final Map<String, Boolean> videoState = new LinkedHashMap<>();         // put into the video

    private final DropZone dropZone = new DropZone();
    private final QueueModel queueModel = new QueueModel();
    private final JTable queueTable = new JTable(queueModel);
    private final JPanel filesCard = new Widgets.Round(Theme.SURFACE, Theme.BORDER, 18);
    private final JLabel filesCount = Widgets.heading("Files");
    private final JButton removeBtn = Widgets.button("Remove selected", Widgets.Kind.GHOST, this::removeSelected);
    private final JButton clearBtn = Widgets.button("Clear all", Widgets.Kind.GHOST, this::clearAll);
    private final JButton doneBtn = Widgets.button("Remove finished", Widgets.Kind.GHOST, this::removeFinished);
    private final JComboBox<Model> modelBox = new JComboBox<>();
    private final JPanel chips = new JPanel(new Widgets.WrapLayout(FlowLayout.LEFT, 10, 8));
    private final JPanel presets = new JPanel(new Widgets.WrapLayout(FlowLayout.LEFT, 4, 0));
    private final JLabel modelNote = Widgets.muted(" ");
    private final JPanel videoChips = new JPanel(new Widgets.WrapLayout(FlowLayout.LEFT, 10, 8));
    private final JPanel videoPresets = new JPanel(new Widgets.WrapLayout(FlowLayout.LEFT, 4, 0));
    private final JPanel videoTracks = Widgets.column();
    private final JLabel videoHint = Widgets.muted(" ");
    private final JLabel stemsHeading = Widgets.heading("Stems to keep");
    private JPanel stemsSection, videoSection, modeRow, formatRow;
    private Widgets.Segmented videoSeg;
    private final JLabel savePath = Widgets.label("", 14f, Font.PLAIN, Theme.TEXT);
    private final JPanel bannerBox = new JPanel(new BorderLayout());
    private final JPanel banner = new Widgets.Round(Theme.BANNER_BG, Theme.BORDER, 0);
    private final JLabel bannerText = new JLabel();
    private final JPanel resultsCard = new Widgets.Round(Theme.SURFACE, Theme.BORDER, 18);
    private final ResultsModel resultsModel = new ResultsModel();
    private final JTable resultsTable = new JTable(resultsModel);

    private final JLabel stageLabel = Widgets.muted("Add a file to begin");
    private final JProgressBar progress = new Fancy.GlowBar(0, 1000);
    private final JButton startBtn = Widgets.button("Start separation", Widgets.Kind.PRIMARY, this::start);
    private final JButton cancelBtn = Widgets.button("Cancel", Widgets.Kind.DANGER, this::cancel);

    private Widgets.Segmented modeSeg, qualitySeg, formatSeg;
    private boolean updatingModels;
    private boolean processing;
    private Engine.Run run;
    private List<Item> runItems = new ArrayList<>();
    private boolean cancelled;
    private Consumer<Outcome> whenDone;          // set while a playlist is driving the run
    private int sample;                          // the run is a test on this many seconds (0 = whole files)

    /** How a run started by {@link #separateNow} ended. */
    static final class Outcome {
        final int done, failed;
        final boolean cancelled;

        Outcome(int done, int failed, boolean cancelled) {
            this.done = done;
            this.failed = failed;
            this.cancelled = cancelled;
        }
    }

    public SeparatePage(App app) {
        this.app = app;
        setLayout(new BorderLayout());
        setOpaque(false);
        // -------------------------------------------------------------- scrolling column
        Column col = new Column();
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.setBorder(BorderFactory.createEmptyBorder(30, 40, 30, 40));
        col.setOpaque(false);

        Widgets.header(col, "Separate", "Separate", "Split a song or video into vocals, drums, bass and more.");

        buildBanner();
        bannerBox.setOpaque(false);
        bannerBox.setBorder(BorderFactory.createEmptyBorder(0, 0, 16, 0));
        bannerBox.add(banner, BorderLayout.CENTER);
        bannerBox.setVisible(false);

        dropZone.setAlignmentX(0f);
        buildFilesCard();
        buildResultsCard();

        JPanel leftTop = Widgets.column();                      // banner + drop zone + file list
        leftTop.add(Widgets.left(bannerBox));
        leftTop.add(dropZone);
        leftTop.add(Widgets.vgap(16));
        filesCard.setAlignmentX(0f);
        leftTop.add(filesCard);
        leftTop.add(Widgets.vgap(26));

        chips.setOpaque(false);
        presets.setOpaque(false);
        stemsSection = Widgets.column();
        stemsSection.add(Widgets.left(stemsHeading));
        stemsSection.add(Widgets.vgap(10));
        stemsSection.add(Widgets.left(chips));
        stemsSection.add(Widgets.vgap(8));
        stemsSection.add(Widgets.left(presets));
        stemsSection.add(Widgets.vgap(26));
        buildVideoSection();
        JPanel modelBox2 = Widgets.column();
        modelBox2.add(Widgets.left(buildModelRow()));
        modelBox2.add(Widgets.vgap(4));
        modelBox2.add(Widgets.left(modelNote));

        resultsCard.setAlignmentX(0f);
        Responsive layout = new Responsive(1080, 36);
        layout.add(leftTop, 0, 0);
        layout.add(Widgets.section("Model", modelBox2), 1, 1);
        layout.add(stemsSection, 1, 2);
        layout.add(videoSection, 0, 3);
        layout.add(Widgets.section("Output", buildOutputRows()), 1, 4);
        layout.add(resultsCard, 0, 5);
        col.add(layout);

        JScrollPane scroll = new JScrollPane(col, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setOpaque(false);
        scroll.setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        add(scroll, BorderLayout.CENTER);
        add(buildDock(), BorderLayout.SOUTH);

        app.onModelsChanged(this::refreshModels);
        app.onSetupChanged(this::refreshBanner);
        refreshModels();
        refreshBanner();
        refreshFilesCard();
        refreshSavePath();
        refreshControls();
    }

    // ================================================================== building blocks
    private void buildBanner() {
        banner.setLayout(new BorderLayout(14, 0));
        banner.setBorder(BorderFactory.createEmptyBorder(12, 18, 12, 12));
        bannerText.setForeground(Theme.BANNER_FG);
        bannerText.setFont(Theme.font(14f, Font.PLAIN));
        banner.add(bannerText, BorderLayout.CENTER);
        banner.add(Widgets.button("Open Guide", Widgets.Kind.SECONDARY, () -> app.showPage("guide")), BorderLayout.EAST);
        banner.setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));
        banner.setVisible(false);
    }

    private void refreshBanner() {
        boolean show = !app.isChecking() && !app.isEngineReady();
        banner.setVisible(show);
        bannerBox.setVisible(show);
        if (show) {
            bannerText.setText("<html><b>The AI engine is not ready.</b>  " + String.join(", ", app.problems()) + ".</html>");
        }
        refreshControls();
    }

    private void buildFilesCard() {
        filesCard.setLayout(new BorderLayout());
        filesCard.setBorder(BorderFactory.createEmptyBorder(10, 6, 6, 6));
        JPanel head = new JPanel(new BorderLayout());
        head.setOpaque(false);
        head.setBorder(BorderFactory.createEmptyBorder(2, 12, 6, 6));
        head.add(filesCount, BorderLayout.WEST);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        actions.setOpaque(false);
        actions.add(doneBtn);
        actions.add(removeBtn);
        actions.add(clearBtn);
        head.add(actions, BorderLayout.EAST);
        filesCard.add(head, BorderLayout.NORTH);

        Widgets.styleTable(queueTable);
        queueTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        queueTable.getColumnModel().getColumn(1).setMaxWidth(90);
        queueTable.getColumnModel().getColumn(2).setMaxWidth(100);
        queueTable.getColumnModel().getColumn(3).setPreferredWidth(150);
        queueTable.getColumnModel().getColumn(3).setMaxWidth(190);
        queueTable.getColumnModel().getColumn(3).setCellRenderer(new StatusRenderer());
        queueTable.getInputMap().put(javax.swing.KeyStroke.getKeyStroke("DELETE"), "del");
        queueTable.getActionMap().put("del", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                removeSelected();
            }
        });
        JScrollPane sp = new JScrollPane(queueTable);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.getViewport().setBackground(Theme.SURFACE);
        filesCard.add(sp, BorderLayout.CENTER);
    }

    private JComponent buildModelRow() {
        JPanel row = new JPanel(new BorderLayout(14, 0));
        row.setOpaque(false);
        modelBox.setRenderer(new ModelRenderer());
        modelBox.setPreferredSize(new Dimension(330, 46));
        Theme.onChange(modelBox, () -> modelBox.putClientProperty("FlatLaf.style", "arc:18;borderColor:" + Theme.hex(Theme.BORDER) + ";padding:4,10,4,6"));
        modelBox.addActionListener(e -> {
            if (updatingModels) return;
            Model m = (Model) modelBox.getSelectedItem();
            if (m != null && !m.usable()) {
                app.toast(m.warningText(), App.Toast.WARN);
                updatingModels = true;
                modelBox.setSelectedItem(app.selectedModel());
                updatingModels = false;
                return;
            }
            rememberStems();
            app.selectModel(m);
        });
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        left.add(modelBox);
        left.add(Widgets.button("Rescan", Widgets.Kind.GHOST, () -> {
            Thread t = new Thread(app::reloadModels);
            t.setDaemon(true);
            t.start();
        }));
        left.add(Widgets.button("Open folder", Widgets.Kind.GHOST, () -> App.open(app.settings.dir("modelsDir"))));
        row.add(left, BorderLayout.WEST);

        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 50));
        return row;
    }

    private JComponent buildOutputRows() {
        JPanel col = Widgets.column();
        // how much of each file: all of it, or a short piece to try a model on first
        JPanel rs = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        rs.setOpaque(false);
        rs.add(new Widgets.Segmented(new String[][]{{"0", "Whole file"}, {"15", "Test 15 s"}, {"30", "30 s"}, {"60", "1 min"}},
                app.settings.get("sample", "0"), v -> {
            app.settings.set("sample", v);
            refreshControls();
        }));
        rs.add(Widgets.muted("   Try a model on a short piece before doing the whole file"));
        rs.setAlignmentX(0f);
        col.add(rs);
        col.add(Widgets.vgap(12));

        JPanel rq = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        rq.setOpaque(false);
        qualitySeg = new Widgets.Segmented(new String[][]{{"fast", "Fast"}, {"balanced", "Balanced"}, {"best", "Best"}},
                app.settings.get("quality", "balanced"), v -> app.settings.set("quality", v));
        rq.add(qualitySeg);
        rq.add(Widgets.muted("   Speed against quality - Best is slowest and uses the most memory"));
        rq.setAlignmentX(0f);
        col.add(rq);
        col.add(Widgets.vgap(12));

        JPanel ro = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        ro.setOpaque(false);
        ro.add(new Widgets.Segmented(new String[][]{{"auto", "Auto"}, {"low", "Low"}, {"medium", "Medium"}, {"high", "High"}, {"max", "Max"}},
                app.settings.get("overlap", "auto"), v -> app.settings.set("overlap", v)));
        ro.add(Widgets.muted("   Overlap: more is smoother where pieces join, and slower"));
        ro.setAlignmentX(0f);
        col.add(ro);
        col.add(Widgets.vgap(12));
        JPanel r1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        r1.setOpaque(false);
        modeSeg = new Widgets.Segmented(new String[][]{{"separate", "Separate files"}, {"combined", "Combined mix"}, {"both", "Both"}},
                app.settings.get("mode", "separate"), v -> {
            app.settings.set("mode", v);
            refreshControls();
        });
        r1.add(modeSeg);
        JLabel hint = Widgets.muted("   One file per stem, a single mix of the ticked stems, or both");
        r1.add(hint);
        r1.setAlignmentX(0f);
        modeRow = r1;
        col.add(r1);
        col.add(Widgets.vgap(12));

        JPanel r2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        r2.setOpaque(false);
        formatSeg = new Widgets.Segmented(new String[][]{{"wav", "WAV"}, {"flac", "FLAC"}, {"mp3", "MP3"}},
                app.settings.get("format", "wav"), v -> app.settings.set("format", v));
        r2.add(formatSeg);
        r2.add(Widgets.muted("   File format (WAV and FLAC are lossless, MP3 is 320 kbps)"));
        r2.setAlignmentX(0f);
        formatRow = r2;
        col.add(r2);
        col.add(Widgets.vgap(12));

        JPanel r4 = new JPanel(new Widgets.WrapLayout(FlowLayout.LEFT, 0, 2));
        r4.setOpaque(false);
        r4.add(Widgets.muted("Save to"));
        r4.add(Box.createHorizontalStrut(10));
        r4.add(savePath);
        r4.add(Box.createHorizontalStrut(6));
        r4.add(Widgets.button("Change", Widgets.Kind.GHOST, () -> {
            Path p = chooseDir(app.settings.dir("outputDir"));
            if (p != null) {
                app.settings.set("outputDir", p.toString());
                refreshSavePath();
            }
        }));
        r4.add(Widgets.button("Open", Widgets.Kind.GHOST, () -> App.open(app.settings.dir("outputDir"))));
        r4.setAlignmentX(0f);
        col.add(r4);
        return col;
    }

    /** Shown when the list has videos: what to make from them, and which tracks go into the new video. */
    private void buildVideoSection() {
        videoSection = Widgets.column();
        videoSection.add(Widgets.left(Widgets.heading("Video files")));
        videoSection.add(Widgets.vgap(10));
        String initial = app.settings.get("videoOutput", app.settings.getBool("replaceVideo", true) ? "both" : "audio");
        videoSeg = new Widgets.Segmented(new String[][]{{"audio", "Audio files"}, {"video", "Video"}, {"both", "Video + audio files"}},
                initial, v -> {
            app.settings.set("videoOutput", v);
            refreshControls();
        });
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        row.setOpaque(false);
        row.add(videoSeg);
        videoSection.add(Widgets.left(row));
        videoSection.add(Widgets.vgap(6));
        videoSection.add(Widgets.left(videoHint));
        videoChips.setOpaque(false);
        videoPresets.setOpaque(false);
        videoTracks.add(Widgets.vgap(14));
        videoTracks.add(Widgets.left(Widgets.label("Tracks to put in the video", 14f, Font.BOLD, Theme.TEXT)));
        videoTracks.add(Widgets.vgap(4));
        videoTracks.add(Widgets.left(videoChips));
        videoTracks.add(Widgets.left(videoPresets));
        videoSection.add(Widgets.left(videoTracks));
        videoSection.add(Widgets.vgap(26));
        videoSection.setVisible(false);
    }

    /** What a video gives: "audio" files, a "video" with new sound, or "both" (older settings are converted). */
    private String videoOutput() {
        return app.settings.get("videoOutput", app.settings.getBool("replaceVideo", true) ? "both" : "audio");
    }

    private void buildResultsCard() {
        resultsCard.setLayout(new BorderLayout());
        resultsCard.setBorder(BorderFactory.createEmptyBorder(14, 6, 10, 6));
        JLabel h = Widgets.heading("Results");
        h.setBorder(BorderFactory.createEmptyBorder(0, 12, 8, 0));
        resultsCard.add(h, BorderLayout.NORTH);
        Widgets.styleTable(resultsTable);
        resultsTable.getColumnModel().getColumn(0).setMaxWidth(240);
        resultsTable.getColumnModel().getColumn(0).setPreferredWidth(180);
        resultsTable.getColumnModel().getColumn(1).setPreferredWidth(520);
        resultsTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) openSelectedResult(false);
            }
        });
        JScrollPane sp = new JScrollPane(resultsTable);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.getViewport().setBackground(Theme.SURFACE);
        sp.setPreferredSize(new Dimension(100, 220));
        resultsCard.add(sp, BorderLayout.CENTER);
        JPanel foot = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        foot.setOpaque(false);
        foot.add(Widgets.button("Open", Widgets.Kind.PRIMARY, () -> openSelectedResult(false)));
        foot.add(Widgets.button("Show in folder", Widgets.Kind.SECONDARY, () -> openSelectedResult(true)));
        foot.add(Widgets.button("Open output folder", Widgets.Kind.GHOST, () -> App.open(app.settings.dir("outputDir"))));
        resultsCard.add(foot, BorderLayout.SOUTH);
        resultsCard.setVisible(false);
    }

    private JComponent buildDock() {
        JPanel dock = new JPanel(new BorderLayout(20, 0));
        dock.setBackground(Theme.SIDEBAR);
        dock.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.LINE), BorderFactory.createEmptyBorder(14, 40, 14, 40)));
        JPanel mid = new JPanel(new BorderLayout(0, 8));
        mid.setOpaque(false);
        stageLabel.setFont(Theme.font(14f, Font.PLAIN));
        mid.add(stageLabel, BorderLayout.NORTH);
        progress.setPreferredSize(new Dimension(100, 12));
        mid.add(progress, BorderLayout.SOUTH);
        dock.add(mid, BorderLayout.CENTER);
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        btns.setOpaque(false);
        cancelBtn.setVisible(false);
        btns.add(cancelBtn);
        btns.add(startBtn);
        dock.add(btns, BorderLayout.EAST);
        return dock;
    }

    // ================================================================== models + stems
    private void refreshModels() {
        updatingModels = true;
        modelBox.removeAllItems();
        for (Model m : app.models()) modelBox.addItem(m);
        modelBox.setSelectedItem(app.selectedModel());
        updatingModels = false;
        modelBox.setEnabled(!app.models().isEmpty());
        if (app.models().isEmpty()) {
            modelNote.setText("No models yet  -  open the Models tab to add one (drop the files there).");
        } else {
            Model m = app.selectedModel();
            modelNote.setText(m == null ? " " : m.label + " model  -  makes " + m.stems.size() + " stems");
        }
        rebuildStems();
        refreshControls();
    }

    /** Keeps the ticked stems of the current model so they come back when it is chosen again. */
    private void rememberStems() {
        Model m = app.selectedModel();
        if (m != null && !stemState.isEmpty()) {
            stemMemory.put(m.id, new LinkedHashMap<>(stemState));
            videoMemory.put(m.id, new LinkedHashMap<>(videoState));
        }
    }

    /** Shows the stem tick boxes of the chosen model (for the audio files and for the video). */
    private void rebuildStems() {
        Model m = app.selectedModel();
        fillChips(m, chips, presets, stemState, stemMemory);
        fillChips(m, videoChips, videoPresets, videoState, videoMemory);
    }

    /** Fills one row of stem tick boxes and its quick choices ("Vocals only", "All", ...) for model {@code m}. */
    private void fillChips(Model m, JPanel row, JPanel quick, Map<String, Boolean> state, Map<String, Map<String, Boolean>> memory) {
        row.removeAll();
        quick.removeAll();
        state.clear();
        if (m != null) {
            Map<String, Boolean> mem = memory.getOrDefault(m.id, Map.of());
            for (String s : m.stems) {
                boolean on = mem.getOrDefault(s, true);
                state.put(s, on);
                row.add(new Widgets.Chip(s, on, v -> {
                    state.put(s, v);
                    refreshControls();
                }));
            }
            addPreset("All", s -> true, row, quick, state);
            addPreset("None", s -> false, row, quick, state);
            if (m.stems.contains("vocals") && m.stems.size() > 2) {
                addPreset("Only vocals", s -> s.equals("vocals"), row, quick, state);
                addPreset("Without vocals", s -> !s.equals("vocals"), row, quick, state);
            }
            if (m.stems.contains("drums") && m.stems.size() > 2) addPreset("Without drums", s -> !s.equals("drums"), row, quick, state);
            if (m.stems.contains("bass") && m.stems.size() > 2) addPreset("Without bass", s -> !s.equals("bass"), row, quick, state);
        } else {
            row.add(Widgets.muted("Choose a model to see its stems."));
        }
        row.revalidate();
        row.repaint();
        quick.revalidate();
        quick.repaint();
    }

    /** Adds one quick-choice button that ticks the stems matching {@code rule} and unticks the rest. */
    private void addPreset(String label, java.util.function.Predicate<String> rule, JPanel row, JPanel quick, Map<String, Boolean> state) {
        quick.add(Widgets.button(label, Widgets.Kind.GHOST, () -> {
            for (String s : new ArrayList<>(state.keySet())) state.put(s, rule.test(s));
            // repaint chips to match
            for (Component c : row.getComponents()) {
                if (c instanceof Widgets.Chip) {
                    Widgets.Chip chip = (Widgets.Chip) c;
                    for (Map.Entry<String, Boolean> e : state.entrySet()) {
                        if (Theme.stemTitle(e.getKey()).equals(chip.getText())) chip.setSelected(e.getValue());
                    }
                }
            }
            row.repaint();
            refreshControls();
        }));
    }

    /** The stems ticked for the audio files. */
    private List<String> chosenStems() {
        return ticked(stemState);
    }

    private static List<String> ticked(Map<String, Boolean> state) {
        List<String> l = new ArrayList<>();
        for (Map.Entry<String, Boolean> e : state.entrySet()) if (e.getValue()) l.add(e.getKey());
        return l;
    }

    // ================================================================== files
    public boolean isBusy() {
        return processing;
    }

    public void setDragActive(boolean on) {
        dropZone.setHighlight(on);
    }

    public void addFiles(List<File> dropped) {
        if (processing) {
            app.toast("Wait for the current run to finish, then add more files.", App.Toast.WARN);
            return;
        }
        List<File> found = new ArrayList<>();
        int skipped = 0;
        for (File f : dropped) {
            if (f.isDirectory()) {
                try (Stream<Path> walk = Files.walk(f.toPath(), 6)) {
                    for (Path p : walk.filter(Files::isRegularFile).sorted().collect(Collectors.toList())) {
                        if (isMedia(p.toFile())) found.add(p.toFile()); else skipped++;
                    }
                } catch (IOException ignored) {
                }
            } else if (isMedia(f)) found.add(f);
            else skipped++;
        }
        List<Item> added = new ArrayList<>();
        for (File f : found) {
            boolean dup = items.stream().anyMatch(i -> i.file.equals(f));
            if (!dup) {
                Item it = new Item(f);
                items.add(it);
                added.add(it);
            }
        }
        queueModel.fireTableDataChanged();
        refreshFilesCard();
        refreshControls();
        if (!added.isEmpty()) app.log("Added " + added.size() + " file(s)");
        if (added.isEmpty() && found.isEmpty()) app.toast("None of those files are audio or video I can read.", App.Toast.WARN);
        else if (skipped > 0) app.toast("Skipped " + skipped + " unsupported file(s).", App.Toast.WARN);
        if (!added.isEmpty() && app.engine.python() != null) probe(added);
    }

    private static boolean isMedia(File f) {
        String e = ext(f.getName());
        return AUDIO.contains(e) || VIDEO.contains(e);
    }

    private void probe(List<Item> list) {
        Thread t = new Thread(() -> {
            try {
                List<Path> paths = list.stream().map(i -> i.file.toPath()).collect(Collectors.toList());
                List<Map<String, Object>> info = app.engine.probe(paths);
                SwingUtilities.invokeLater(() -> {
                    for (Map<String, Object> m : info) {
                        String p = Json.str(m.get("path"), "");
                        for (Item it : list) {
                            if (it.file.toPath().toString().equals(Path.of(p).toString()) || it.file.getPath().equals(p)) {
                                it.duration = Json.num(m.get("duration"), -1);
                                it.video = Json.bool(m.get("video"), it.video);
                            }
                        }
                    }
                    queueModel.fireTableDataChanged();
                    refreshControls();
                });
            } catch (IOException | InterruptedException e) {
                app.log("Could not read file info: " + e.getMessage());
            }
        }, "aether-probe");
        t.setDaemon(true);
        t.start();
    }

    private void removeSelected() {
        if (processing) return;
        int[] rows = queueTable.getSelectedRows();
        for (int i = rows.length - 1; i >= 0; i--) items.remove(queueTable.convertRowIndexToModel(rows[i]));
        queueModel.fireTableDataChanged();
        refreshFilesCard();
        refreshControls();
    }

    private void clearAll() {
        if (processing) return;
        items.clear();
        queueModel.fireTableDataChanged();
        refreshFilesCard();
        refreshControls();
    }

    private void removeFinished() {
        if (processing) return;
        items.removeIf(i -> i.status.equals("Done"));
        queueModel.fireTableDataChanged();
        refreshFilesCard();
        refreshControls();
    }

    private void refreshFilesCard() {
        filesCard.setVisible(!items.isEmpty());
        filesCount.setText("Files (" + items.size() + ")");
        int rows = Math.max(2, Math.min(items.size(), 6));
        filesCard.setMaximumSize(new Dimension(Integer.MAX_VALUE, 90 + rows * 41));
        filesCard.setPreferredSize(new Dimension(100, 90 + rows * 41));
        filesCard.revalidate();
    }

    private void refreshSavePath() {
        String p = app.settings.dir("outputDir").toString();
        savePath.setText(p.length() > 70 ? p.substring(0, 28) + " ... " + p.substring(p.length() - 36) : p);
        savePath.setToolTipText(p);
    }

    private Path chooseDir(Path start) {
        File dir = Pickers.folder(app.frame, "Choose a folder", start.toFile());
        return dir == null ? null : dir.toPath();
    }

    public void browseFiles() {
        List<File> files = Pickers.files(app.frame, "Choose audio or video files", null, true);
        if (!files.isEmpty()) addFiles(files);
    }

    public void browseFolder() {
        Path p = chooseDir(Path.of(System.getProperty("user.home")));
        if (p != null) addFiles(List.of(p.toFile()));
    }

    // ================================================================== running
    private List<Item> pending() {
        return items.stream().filter(i -> !i.status.equals("Done")).collect(Collectors.toList());
    }

    private void refreshControls() {
        boolean anyVideo = items.stream().anyMatch(i -> i.video);
        boolean anyAudio = items.stream().anyMatch(i -> !i.video);
        String vo = videoOutput();
        boolean test = sampleSeconds() > 0;                 // a test gives audio files only
        boolean makesVideo = anyVideo && !vo.equals("audio") && !test;
        boolean needAudio = anyAudio || !anyVideo || !vo.equals("video") || test;
        String go = !test ? "Start separation" : sampleSeconds() >= 60 ? "Test 1 minute" : "Test " + sampleSeconds() + " s";
        if (!processing && !startBtn.getText().equals(go)) startBtn.setText(go);
        videoSection.setVisible(anyVideo && !test);
        videoTracks.setVisible(makesVideo);
        videoHint.setText(vo.equals("audio") ? "Only the sound is saved; no video is written."
                : vo.equals("video") ? "A copy of the video with the new sound. The picture is not re-encoded."
                : "A new video, plus the stems you tick under \"Stems saved as audio files\".");
        stemsHeading.setText(anyVideo ? "Stems saved as audio files" : "Stems to keep");
        stemsSection.setVisible(needAudio);
        modeRow.setVisible(needAudio);
        formatRow.setVisible(needAudio);
        String hint = null;
        if (!processing) {
            if (!app.isEngineReady()) hint = app.isChecking() ? "Checking the AI engine..." : "The AI engine needs setup - see the Guide tab";
            else if (items.isEmpty()) hint = "Add a file to begin";
            else if (pending().isEmpty()) hint = "Everything in the list is done";
            else if (app.selectedModel() == null) hint = "Pick a model";
            else if (needAudio && chosenStems().isEmpty()) hint = "Tick at least one stem";
            else if (makesVideo && ticked(videoState).isEmpty()) hint = "Tick at least one track for the video";
        }
        startBtn.setEnabled(!processing && hint == null);
        cancelBtn.setVisible(processing);
        removeBtn.setEnabled(!processing);
        clearBtn.setEnabled(!processing);
        doneBtn.setEnabled(!processing);
        if (!processing && hint != null) {
            stageLabel.setText(hint);
            stageLabel.setForeground(Theme.MUTED);
            if (items.isEmpty()) progress.setValue(0);
        } else if (!processing && hint == null && progress.getValue() == 0) {
            int n = pending().size();
            stageLabel.setText("Ready - " + n + " file" + (n == 1 ? "" : "s") + " to separate");
            stageLabel.setForeground(Theme.MUTED);
        }
        revalidate();
    }

    private void start() {
        start(pending(), false);
    }

    /** Why a downloaded file could not be separated with the current settings, or null when it can. */
    String whyNot(boolean video) {
        if (!app.isEngineReady()) {
            return app.isChecking() ? "The AI engine is still being checked." : "The AI engine needs setup - see the Guide tab.";
        }
        if (app.selectedModel() == null) return "Pick a model on the Separate tab.";
        String vo = videoOutput();
        if ((!video || !vo.equals("video")) && chosenStems().isEmpty()) return "Tick at least one stem on the Separate tab.";
        if (video && !vo.equals("audio") && ticked(videoState).isEmpty()) return "Tick a track for the video on the Separate tab.";
        return null;
    }

    /** Short description of what a run would do. */
    String settingsSummary() {
        Model m = app.selectedModel();
        return m == null ? "no model chosen" : m.name + ", stems: " + String.join(", ", chosenStems());
    }

    /**
     * Adds these files and separates only them, one after another, with the current settings. {@code done} is called
     * once, on the Swing thread. Returns false, without calling it, when a run is already going or cannot start.
     */
    boolean separateNow(List<File> files, boolean keepResults, Consumer<Outcome> done) {
        if (processing || files.isEmpty()) return false;
        addFiles(files);
        List<Item> mine = new ArrayList<>();
        for (File f : files) {
            for (Item it : items) {
                if (it.file.equals(f)) {
                    it.status = "Waiting";
                    mine.add(it);
                }
            }
        }
        if (mine.isEmpty() || whyNot(mine.get(0).video) != null) return false;
        whenDone = done;
        start(mine, keepResults);
        if (!processing) whenDone = null;
        return processing;
    }

    /** Seconds to test on, or 0 for whole files. */
    private int sampleSeconds() {
        try {
            return Integer.parseInt(app.settings.get("sample", "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void start(List<Item> chosen, boolean keepResults) {
        Model model = app.selectedModel();
        if (processing || model == null) return;
        runItems = chosen;
        if (runItems.isEmpty()) return;
        String vo = videoOutput();
        sample = whenDone == null ? sampleSeconds() : 0;    // files separated after downloading are always done whole
        List<Map<String, Object>> jobs = new ArrayList<>();
        for (Item it : runItems) {
            Map<String, Object> j = new LinkedHashMap<>();
            j.put("input", it.file.getAbsolutePath());
            j.put("model", model.raw);
            j.put("stems", chosenStems());
            j.put("mode", app.settings.get("mode", "separate"));
            j.put("videoStems", ticked(videoState));
            j.put("writeVideo", it.video && !vo.equals("audio") && sample == 0);
            j.put("writeAudio", !it.video || !vo.equals("video") || sample > 0);
            j.put("outDir", app.settings.dir("outputDir").toString());
            j.put("format", app.settings.get("format", "wav"));
            j.put("device", app.settings.get("device", "auto"));
            j.put("quality", app.settings.get("quality", "balanced"));
            j.put("overlap", app.settings.get("overlap", "auto"));
            j.put("smartVram", !"off".equals(app.settings.get("vram", "on")));
            j.put("sample", sample);
            j.put("tempDir", Dirs.temp().toString());
            jobs.add(j);
            it.status = "Waiting";
        }
        if (!keepResults) {
            results.clear();
            resultsModel.fireTableDataChanged();
            resultsCard.setVisible(false);
        }
        queueModel.fireTableDataChanged();
        processing = true;
        cancelled = false;
        progress.setValue(0);
        stageLabel.setForeground(Theme.MUTED);
        stageLabel.setText("Starting...");
        refreshControls();
        app.log("Starting " + jobs.size() + " job(s) with " + model.name);
        try {
            run = app.engine.separate(jobs, new Engine.Listener() {
                @Override
                public void event(Map<String, Object> ev) {
                    onEvent(ev);
                }

                @Override
                public void finished(int exit) {
                    onFinished(exit);
                }
            });
        } catch (IOException e) {
            processing = false;
            app.toast("Could not start the engine: " + e.getMessage(), App.Toast.BAD);
            refreshControls();
        }
    }

    void cancel() {
        if (run != null && processing) {
            cancelled = true;
            cancelBtn.setEnabled(false);
            stageLabel.setText("Cancelling...");
            run.cancel();
        }
    }

    private Item itemAt(Map<String, Object> ev) {
        int i = (int) Json.num(ev.get("index"), -1);
        return i >= 0 && i < runItems.size() ? runItems.get(i) : null;
    }

    private void onEvent(Map<String, Object> ev) {
        String type = Json.str(ev.get("event"), "");
        Item it = itemAt(ev);
        switch (type) {
            case "progress": {
                double idx = Json.num(ev.get("index"), 0);
                double overall = (idx + Json.num(ev.get("fraction"), 0)) / Math.max(runItems.size(), 1);
                progress.setValue((int) (overall * 1000));
                stageLabel.setForeground(Theme.MUTED);
                stageLabel.setText("File " + ((int) idx + 1) + " of " + runItems.size() + "  -  " + Json.str(ev.get("stage"), "")
                        + "  -  " + (int) (overall * 100) + "%");
                break;
            }
            case "job_start":
                if (it != null) it.status = "Processing...";
                app.log("Processing " + (it == null ? "" : it.file.getName()));
                break;
            case "job_done":
                if (it != null) it.status = sample > 0 ? "Tested" : "Done";
                for (Object o : Json.list(ev.get("outputs"))) {
                    Map<String, Object> out = Json.obj(o);
                    results.add(new String[]{Json.str(out.get("label"), ""), Json.str(out.get("path"), "")});
                }
                resultsModel.fireTableDataChanged();
                resultsCard.setVisible(!results.isEmpty());
                break;
            case "job_error":
                if (it != null) it.status = "Failed";
                String msg = Json.str(ev.get("message"), "Unknown error");
                app.log("FAILED " + (it == null ? "" : it.file.getName()) + ": " + msg);
                app.toast(msg, App.Toast.BAD);
                stageLabel.setForeground(Theme.BAD);
                stageLabel.setText(msg.length() > 160 ? msg.substring(0, 160) + "..." : msg);
                break;
            case "job_cancelled":
                if (it != null) it.status = "Cancelled";
                break;
            default:
        }
        queueModel.fireTableDataChanged();
    }

    private void onFinished(int exit) {
        boolean wasProcessing = processing;
        processing = false;
        run = null;
        cancelBtn.setEnabled(true);
        for (Item it : runItems) {
            if (it.status.equals("Processing...") || it.status.equals("Waiting")) it.status = cancelled ? "Cancelled" : "Failed";
        }
        queueModel.fireTableDataChanged();
        long done = runItems.stream().filter(i -> i.status.equals("Done") || i.status.equals("Tested")).count();
        long failed = runItems.stream().filter(i -> i.status.equals("Failed")).count();
        if (wasProcessing) {
            if (cancelled) {
                stageLabel.setForeground(Theme.MUTED);
                stageLabel.setText("Cancelled");
                progress.setValue(0);
            } else if (exit != 0 && done == 0) {
                stageLabel.setForeground(Theme.BAD);
                stageLabel.setText("The engine stopped unexpectedly (code " + exit + "). Open Settings > Log for details.");
                app.toast("The engine stopped unexpectedly. See Settings > Log.", App.Toast.BAD);
            } else if (failed > 0 && done == 0) {
                progress.setValue(0);
            } else {
                progress.setValue(1000);
                stageLabel.setForeground(Theme.GOOD);
                stageLabel.setText("Finished - " + done + " file" + (done == 1 ? "" : "s") + " separated" + (failed > 0 ? ", " + failed + " failed" : ""));
                if (whenDone == null) {                  // a playlist celebrates once, at its end
                    app.toast("Finished - " + done + " file(s) separated.", App.Toast.GOOD);
                    Fx.celebrate(app.frame);
                }
            }
        }
        refreshControls();
        if (!results.isEmpty()) {
            SwingUtilities.invokeLater(() -> resultsCard.scrollRectToVisible(new Rectangle(0, 0, resultsCard.getWidth(), resultsCard.getHeight())));
        }
        Consumer<Outcome> tell = whenDone;
        whenDone = null;
        if (tell != null) tell.accept(new Outcome((int) done, (int) (runItems.size() - done), cancelled));
    }

    private void openSelectedResult(boolean reveal) {
        int row = resultsTable.getSelectedRow();
        if (row < 0 && !results.isEmpty()) row = 0;
        if (row < 0) return;
        Path p = Path.of(results.get(resultsTable.convertRowIndexToModel(row))[1]);
        if (reveal) App.reveal(p); else App.open(p);
    }

    // ================================================================== table models / renderers
    private final class QueueModel extends AbstractTableModel {
        private final String[] cols = {"File", "Type", "Length", "Status"};

        @Override public int getRowCount() { return items.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }

        @Override
        public Object getValueAt(int r, int c) {
            Item it = items.get(r);
            switch (c) {
                case 0: return it.file.getName();
                case 1: return it.video ? "Video" : "Audio";
                case 2: return fmt(it.duration);
                default: return it.status;
            }
        }
    }

    static String fmt(double sec) {
        if (sec < 0) return "-";
        int s = (int) Math.round(sec);
        int h = s / 3600, m = (s % 3600) / 60, r = s % 60;
        return h > 0 ? String.format("%d:%02d:%02d", h, m, r) : String.format("%d:%02d", m, r);
    }

    private final class ResultsModel extends AbstractTableModel {
        @Override public int getRowCount() { return results.size(); }
        @Override public int getColumnCount() { return 2; }
        @Override public String getColumnName(int c) { return c == 0 ? "Output" : "File"; }

        @Override
        public Object getValueAt(int r, int c) {
            String[] row = results.get(r);
            if (c == 0) return row[0].isEmpty() ? row[0] : Character.toUpperCase(row[0].charAt(0)) + row[0].substring(1);
            return Path.of(row[1]).getFileName().toString();
        }
    }

    private static final class StatusRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
            super.getTableCellRendererComponent(t, v, sel, false, r, c);
            String s = String.valueOf(v);
            Color col = Theme.MUTED;
            if (s.equals("Done") || s.equals("Tested")) col = Theme.GOOD;
            else if (s.equals("Failed")) col = Theme.BAD;
            else if (s.startsWith("Processing")) col = Theme.ACCENT_INK;
            else if (s.equals("Cancelled")) col = Theme.WARN;
            setForeground(col);
            setFont(getFont().deriveFont(Font.BOLD));
            setBorder(BorderFactory.createEmptyBorder(0, 14, 0, 14));
            return this;
        }
    }

    private static final class ModelRenderer extends DefaultListCellRenderer {
        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean sel, boolean foc) {
            super.getListCellRendererComponent(list, value, index, sel, foc);
            if (value instanceof Model) {
                Model m = (Model) value;
                String sub = m.label + (m.sizeMb > 0 ? "  -  " + Math.round(m.sizeMb) + " MB" : "") + "  -  " + m.stems.size() + " stems";
                String color = Theme.hex(sel ? Theme.INK : Theme.MUTED);
                String warn = m.warning.isEmpty() ? "" : "  <span style='color:" + (m.usable() ? Theme.hex(Theme.WARN) : Theme.hex(Theme.BAD)) + "'>" + m.warningText() + "</span>";
                setText("<html><b>" + m.name + "</b>  <span style='color:" + color + "'>" + sub + "</span>" + warn + "</html>");
                setForeground(m.usable() ? Theme.TEXT : Theme.DIM);
            } else {
                setText("No models found");
            }
            setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
            return this;
        }
    }

    // ================================================================== drop zone
    private final class DropZone extends Widgets.Round {
        private boolean highlight;
        private final Fx.Field field = new Fx.Field(18);
        private float time = 1.3f;

        DropZone() {
            super(Theme.SURFACE, null, 0);
            setLayout(new java.awt.GridBagLayout());
            setBorder(BorderFactory.createEmptyBorder(58, 20, 22, 20));
            Fx.ambient(this, dt -> {
                time += highlight ? dt * 2.2f : dt;
                field.step(dt, getHeight(), highlight ? 1.8f : 0);
                return true;
            }, () -> highlight);
            JPanel c = Widgets.column();
            JLabel big = Widgets.label("Drop audio or video files here", 26f, Font.PLAIN, Theme.TEXT);
            big.setFont(Theme.display(26f, Font.PLAIN));
            big.setAlignmentX(0.5f);
            JLabel small = Widgets.muted("MP3  WAV  FLAC  M4A  OGG   -   MP4  MKV  MOV  AVI  WEBM   -   or a whole folder");
            small.setAlignmentX(0.5f);
            JPanel btns = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 0));
            btns.setOpaque(false);
            btns.add(Widgets.button("Browse files", Widgets.Kind.PRIMARY, SeparatePage.this::browseFiles));
            btns.add(Widgets.button("Add folder", Widgets.Kind.SECONDARY, SeparatePage.this::browseFolder));
            btns.setAlignmentX(0.5f);
            c.add(big);
            c.add(Widgets.vgap(6));
            c.add(small);
            c.add(Widgets.vgap(18));
            c.add(btns);
            add(c);
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 230));
            setPreferredSize(new Dimension(100, 230));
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
            field.paint(g2, getWidth(), getHeight(), highlight ? 0.95f : 0.55f);
            float gw = highlight ? 108 : 90, gh = highlight ? 44 : 38;
            Decor.crest(g2, getWidth() / 2f, 38, gw, gh, highlight ? time * 1.6f : time, 1f);
            Fancy.dashed(g2, getWidth(), getHeight(), highlight, time);
            g2.dispose();
        }
    }

    /** Column that follows the width of the scroll viewport. */
    private static final class Column extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 200; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }
}
