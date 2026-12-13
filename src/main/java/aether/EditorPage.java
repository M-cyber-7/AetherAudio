package aether;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Simple video / audio editor: take a video, drop or keep its sound, add one or more audio files,
 * and save the result as a new video and/or one mixed audio file. Without a video it just combines audio files.
 */
public final class EditorPage extends JPanel {
    private static final class Track {
        final File file;
        int volume = 100;
        double start = 0;
        double duration = -1;
        boolean flip;

        /** Meant to cancel the same sound in the video: flipped here, or received from someone who flipped it. */
        boolean cancels() {
            return flip || received();
        }

        boolean received() {
            return file.getName().toLowerCase(Locale.ROOT).contains("flipped");
        }

        Track(File file) {
            this.file = file;
        }
    }

    private final App app;
    private File video;
    private double videoDuration = -1;
    private Boolean videoHasAudio;                    // null = not known (yet)
    private final List<Track> tracks = new ArrayList<>();
    private final List<String[]> results = new ArrayList<>();      // {label, path}

    private final JLabel videoName = Widgets.label("No video chosen", 14f, Font.BOLD, Theme.TEXT);
    private final JLabel videoInfo = Widgets.muted("Optional - without a video the audio files are combined into one file.");
    private final JButton removeVideoBtn = Widgets.button("Remove video", Widgets.Kind.GHOST, this::clearVideo);
    private final JPanel originalBox = Widgets.column();
    private final JPanel originalVolumeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
    private final Widgets.Segmented originalSeg;
    private final JSlider originalVolume = new JSlider(0, 200, 100);
    private final JLabel originalVolumeText = Widgets.muted("100%");
    private boolean keepOriginal;

    private final TrackModel trackModel = new TrackModel();
    private final JTable trackTable = new JTable(trackModel);
    private final JButton removeTrackBtn = Widgets.button("Remove selected", Widgets.Kind.GHOST, this::removeTracks);

    private final Widgets.Segmented outputSeg;
    private final Widgets.Segmented formatSeg;
    private final JPanel outputRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    private final JPanel formatRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    private final JLabel savePath = Widgets.label("", 14f, Font.PLAIN, Theme.TEXT);

    private final JPanel resultsCard = Widgets.card();
    private final javax.swing.JTextArea resultNotes = new javax.swing.JTextArea();
    private final ResultsModel resultsModel = new ResultsModel();
    private final JTable resultsTable = new JTable(resultsModel);

    private final JLabel stageLabel = Widgets.muted("Add a video or audio files to begin");
    private final JProgressBar progress = new Fancy.GlowBar(0, 1000);
    private final JButton exportBtn = Widgets.button("Export", Widgets.Kind.PRIMARY, this::export);
    private final JButton cancelBtn = Widgets.button("Cancel", Widgets.Kind.DANGER, this::cancel);

    private boolean mono, denoise, loudness;            // sound options
    private int fadeIn, fadeOut;

    private boolean processing;
    private Engine.Run run;
    private boolean answered;      // the engine sent ed_done / ed_error / ed_cancelled

    public EditorPage(App app) {
        this.app = app;
        setLayout(new BorderLayout());
        setOpaque(false);

        originalSeg = new Widgets.Segmented(new String[][]{{"remove", "Remove it"}, {"keep", "Keep and mix"}}, "remove", v -> {
            keepOriginal = v.equals("keep");
            changed();
        });
        outputSeg = new Widgets.Segmented(new String[][]{{"video", "Video"}, {"audio", "Audio only"}, {"both", "Video + audio"}},
                app.settings.get("editorOutput", "video"), v -> {
            app.settings.set("editorOutput", v);
            changed();
        });
        formatSeg = new Widgets.Segmented(new String[][]{{"wav", "WAV"}, {"flac", "FLAC"}, {"mp3", "MP3"}},
                app.settings.get("editorFormat", "wav"), v -> app.settings.set("editorFormat", v));

        Column col = new Column();
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.setBorder(BorderFactory.createEmptyBorder(30, 40, 30, 40));
        col.setOpaque(false);
        Widgets.header(col, "Editor", "Video editor", "Replace the sound of a video, add new tracks, or combine audio files.");

        resultsCard.setAlignmentX(0f);
        buildResultsCard();
        Responsive layout = new Responsive(1080, 36);
        layout.add(buildVideoBlock(), 0, 0);
        layout.add(buildTracksBlock(), 1, 1);
        layout.add(Widgets.section("Sound options", buildSoundBlock()), 0, 2);
        layout.add(Widgets.section("Save as", buildOutputBlock()), 0, 3);
        layout.add(resultsCard, 1, 4);
        col.add(layout);

        JScrollPane scroll = new JScrollPane(col, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setOpaque(false);
        scroll.setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        add(scroll, BorderLayout.CENTER);
        add(buildDock(), BorderLayout.SOUTH);

        app.onSetupChanged(this::refresh);
        refreshSavePath();
        refresh();
    }

    // ================================================================== layout
    private JComponent buildVideoBlock() {
        Widgets.Round card = Widgets.card();
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(BorderFactory.createEmptyBorder(16, 18, 16, 18));
        card.add(Widgets.left(videoName));
        card.add(Widgets.vgap(4));
        card.add(Widgets.left(videoInfo));
        card.add(Widgets.vgap(12));
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        btns.setOpaque(false);
        btns.add(Widgets.button("Choose video", Widgets.Kind.SECONDARY, this::browseVideo));
        btns.add(javax.swing.Box.createHorizontalStrut(8));
        btns.add(removeVideoBtn);
        card.add(Widgets.left(btns));

        originalBox.add(Widgets.vgap(18));
        originalBox.add(Widgets.left(Widgets.label("The video's own sound", 14f, Font.BOLD, Theme.TEXT)));
        originalBox.add(Widgets.vgap(6));
        JPanel segRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        segRow.setOpaque(false);
        segRow.add(originalSeg);
        originalBox.add(Widgets.left(segRow));
        originalBox.add(Widgets.vgap(8));
        originalVolumeRow.setOpaque(false);
        originalVolume.setOpaque(false);
        originalVolume.setPreferredSize(new Dimension(220, 28));
        originalVolume.addChangeListener(e -> originalVolumeText.setText(originalVolume.getValue() + "%"));
        originalVolumeRow.add(Widgets.muted("Volume"));
        originalVolumeRow.add(originalVolume);
        originalVolumeRow.add(originalVolumeText);
        originalBox.add(Widgets.left(originalVolumeRow));
        card.add(Widgets.left(originalBox));
        card.setAlignmentX(0f);
        return Widgets.section("Video", card);
    }

    private JComponent buildTracksBlock() {
        Widgets.Round card = Widgets.card();
        card.setLayout(new BorderLayout());
        card.setBorder(BorderFactory.createEmptyBorder(10, 6, 8, 6));
        JPanel head = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        head.setOpaque(false);
        head.setBorder(BorderFactory.createEmptyBorder(0, 4, 8, 0));
        head.add(Widgets.button("Add audio files", Widgets.Kind.PRIMARY, this::browseAudio));
        head.add(removeTrackBtn);
        card.add(head, BorderLayout.NORTH);

        Widgets.styleTable(trackTable);
        trackTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        trackTable.putClientProperty("terminateEditOnFocusLost", true);
        trackTable.getColumnModel().getColumn(0).setPreferredWidth(260);
        for (int c = 1; c < 5; c++) {
            trackTable.getColumnModel().getColumn(c).setPreferredWidth(c == 1 ? 56 : c == 3 ? 120 : 90);
            trackTable.getColumnModel().getColumn(c).setMaxWidth(c == 1 ? 64 : 130);
        }
        trackTable.getInputMap().put(javax.swing.KeyStroke.getKeyStroke("DELETE"), "del");
        trackTable.getActionMap().put("del", new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                removeTracks();
            }
        });
        trackTable.getSelectionModel().addListSelectionListener(e -> removeTrackBtn.setEnabled(!processing && trackTable.getSelectedRowCount() > 0));
        JScrollPane sp = new JScrollPane(trackTable);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.getViewport().setBackground(Theme.SURFACE);
        sp.setPreferredSize(new Dimension(100, 200));
        card.add(sp, BorderLayout.CENTER);
        JLabel hint = Widgets.muted("<html>Drop audio files here. Click a volume or start time to change it.<br>"
                + "<b>Flip</b> turns a sound upside down, so that it cancels the same sound.</html>");
        hint.setBorder(BorderFactory.createEmptyBorder(8, 12, 0, 0));
        card.add(hint, BorderLayout.SOUTH);
        card.setAlignmentX(0f);
        return Widgets.section("New audio tracks", card);
    }

    private JComponent buildSoundBlock() {
        JPanel col = Widgets.column();
        col.add(option("Channels", new String[][]{{"", "Stereo"}, {"1", "Mono"}}, v -> mono = !v.isEmpty()));
        col.add(Widgets.vgap(10));
        col.add(option("Reduce noise", new String[][]{{"", "Off"}, {"1", "On"}}, v -> denoise = !v.isEmpty()));
        col.add(Widgets.vgap(10));
        col.add(option("Even out loudness", new String[][]{{"", "Off"}, {"1", "On"}}, v -> loudness = !v.isEmpty()));
        col.add(Widgets.vgap(10));
        col.add(option("Fade in", new String[][]{{"0", "Off"}, {"2", "2 s"}, {"5", "5 s"}}, v -> fadeIn = Integer.parseInt(v)));
        col.add(Widgets.vgap(10));
        col.add(option("Fade out", new String[][]{{"0", "Off"}, {"2", "2 s"}, {"5", "5 s"}}, v -> fadeOut = Integer.parseInt(v)));
        col.add(Widgets.vgap(8));
        col.add(Widgets.left(Widgets.muted("These change the finished mix, including the video's own sound if you keep it.")));
        return col;
    }

    /** A name and a switch beside it; the first choice is the one switched on to begin with. */
    private JComponent option(String name, String[][] choices, java.util.function.Consumer<String> chosen) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        row.setOpaque(false);
        JLabel label = Widgets.label(name, 14f, Font.PLAIN, Theme.TEXT);
        label.setPreferredSize(new Dimension(150, 26));
        row.add(label);
        row.add(new Widgets.Segmented(choices, choices[0][0], v -> {
            chosen.accept(v);
            changed();
        }));
        return Widgets.left(row);
    }

    private JComponent buildOutputBlock() {
        JPanel col = Widgets.column();
        outputRow.setOpaque(false);
        outputRow.add(outputSeg);
        col.add(Widgets.left(outputRow));
        col.add(Widgets.vgap(12));
        formatRow.setOpaque(false);
        formatRow.add(formatSeg);
        formatRow.add(Widgets.muted("   Format of the audio file"));
        col.add(Widgets.left(formatRow));
        col.add(Widgets.vgap(12));
        JPanel r = new JPanel(new Widgets.WrapLayout(FlowLayout.LEFT, 0, 2));
        r.setOpaque(false);
        r.add(Widgets.muted("Save to"));
        r.add(javax.swing.Box.createHorizontalStrut(10));
        r.add(savePath);
        r.add(javax.swing.Box.createHorizontalStrut(6));
        r.add(Widgets.button("Change", Widgets.Kind.GHOST, () -> {
            File dir = Pickers.folder(app.frame, "Choose where results are saved", app.settings.dir("outputDir").toFile());
            if (dir != null) {
                app.settings.set("outputDir", dir.getAbsolutePath());
                refreshSavePath();
            }
        }));
        col.add(Widgets.left(r));
        return col;
    }

    private void buildResultsCard() {
        resultsCard.setLayout(new BorderLayout());
        resultsCard.setBorder(BorderFactory.createEmptyBorder(14, 6, 10, 6));
        JLabel h = Widgets.heading("Results");
        h.setBorder(BorderFactory.createEmptyBorder(0, 12, 8, 0));
        resultNotes.setEditable(false);
        resultNotes.setFocusable(false);
        resultNotes.setLineWrap(true);
        resultNotes.setWrapStyleWord(true);
        resultNotes.setOpaque(false);
        resultNotes.setFont(Theme.font(13f, Font.PLAIN));
        resultNotes.setForeground(Theme.TEXT);
        resultNotes.setBorder(BorderFactory.createEmptyBorder(0, 12, 10, 12));
        resultNotes.setVisible(false);
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(h, BorderLayout.NORTH);
        top.add(resultNotes, BorderLayout.CENTER);
        resultsCard.add(top, BorderLayout.NORTH);
        Widgets.styleTable(resultsTable);
        resultsTable.getColumnModel().getColumn(0).setMaxWidth(160);
        resultsTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) openResult(false);
            }
        });
        JScrollPane sp = new JScrollPane(resultsTable);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.getViewport().setBackground(Theme.SURFACE);
        sp.setPreferredSize(new Dimension(100, 150));
        resultsCard.add(sp, BorderLayout.CENTER);
        JPanel foot = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        foot.setOpaque(false);
        foot.add(Widgets.button("Open", Widgets.Kind.PRIMARY, () -> openResult(false)));
        foot.add(Widgets.button("Show in folder", Widgets.Kind.SECONDARY, () -> openResult(true)));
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
        btns.add(exportBtn);
        dock.add(btns, BorderLayout.EAST);
        return dock;
    }

    // ================================================================== input
    public boolean isBusy() {
        return processing;
    }

    private static String ext(File f) {
        String n = f.getName();
        int i = n.lastIndexOf('.');
        return i < 0 ? "" : n.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    /** Files from a drop: a video goes into the video slot, audio files become tracks. */
    public void addFiles(List<File> files) {
        if (processing) {
            app.toast("Wait for the export to finish.", App.Toast.WARN);
            return;
        }
        int skipped = 0, extraVideos = 0;
        File newVideo = null;
        List<Track> added = new ArrayList<>();
        for (File f : files) {
            if (SeparatePage.VIDEO.contains(ext(f))) {
                if (newVideo == null) newVideo = f; else extraVideos++;
            } else if (SeparatePage.AUDIO.contains(ext(f))) {
                Track t = new Track(f);
                tracks.add(t);
                added.add(t);
            } else skipped++;
        }
        if (newVideo != null) setVideo(newVideo);
        // someone's flipped file next to a video: it can only cancel if the video keeps its own sound
        if (video != null && !keepOriginal && (newVideo != null || !added.isEmpty()) && tracks.stream().anyMatch(Track::received)) {
            keepOriginal = true;
            originalSeg.select("keep");
            originalVolume.setValue(100);
            app.toast("Keeping the video's own sound, so the flipped file can cancel out of it.", App.Toast.GOOD);
        }
        trackModel.fireTableDataChanged();
        changed();
        if (!added.isEmpty()) probeTracks(added);
        if (extraVideos > 0) app.toast("Only one video at a time - the first one was used.", App.Toast.WARN);
        else if (skipped > 0) app.toast("Skipped " + skipped + " unsupported file(s).", App.Toast.WARN);
    }

    /** Uses {@code f} as the video and reads its length and whether it has sound in the background. */
    private void setVideo(File f) {
        video = f;
        videoDuration = -1;
        videoHasAudio = null;
        progress.setValue(0);
        if (app.engine.python() == null) return;
        probe(List.of(f.toPath()), info -> {
            if (!f.equals(video)) return;
            videoDuration = Json.num(info.get("duration"), -1);
            videoHasAudio = info.get("audio") == null ? null : Json.bool(info.get("audio"), true);
            refresh();
        });
    }

    private void probeTracks(List<Track> list) {
        if (app.engine.python() == null) return;
        List<Path> paths = list.stream().map(t -> t.file.toPath()).collect(Collectors.toList());
        probe(paths, info -> {
            String p = Json.str(info.get("path"), "");
            for (Track t : list) {
                if (t.file.toPath().toString().equals(p)) t.duration = Json.num(info.get("duration"), -1);
            }
            trackModel.fireTableRowsUpdated(0, Math.max(0, tracks.size() - 1));
        });
    }

    /** Reads file information through the engine on a background thread; results arrive on the window thread. */
    private void probe(List<Path> paths, java.util.function.Consumer<Map<String, Object>> onInfo) {
        Thread t = new Thread(() -> {
            try {
                List<Map<String, Object>> infos = app.engine.probe(paths);
                SwingUtilities.invokeLater(() -> infos.forEach(onInfo));
            } catch (IOException | InterruptedException e) {
                app.log("Could not read file info: " + e.getMessage());
            }
        }, "aether-probe");
        t.setDaemon(true);
        t.start();
    }

    private void clearVideo() {
        if (processing) return;
        video = null;
        videoDuration = -1;
        videoHasAudio = null;
        progress.setValue(0);
        refresh();
    }

    private void removeTracks() {
        if (processing) return;
        if (trackTable.isEditing()) trackTable.getCellEditor().cancelCellEditing();
        int[] rows = trackTable.getSelectedRows();
        for (int i = rows.length - 1; i >= 0; i--) tracks.remove(rows[i]);
        trackModel.fireTableDataChanged();
        changed();
    }

    private void browseVideo() {
        List<File> files = Pickers.files(app.frame, "Choose a video", null, false);
        if (files.isEmpty()) return;
        if (SeparatePage.VIDEO.contains(ext(files.get(0)))) addFiles(files);
        else app.toast("That is not a video file.", App.Toast.WARN);
    }

    private void browseAudio() {
        List<File> files = Pickers.files(app.frame, "Choose audio files", null, true);
        if (!files.isEmpty()) addFiles(files);
    }

    // ================================================================== state
    private String outputChoice() {
        return video == null ? "audio" : app.settings.get("editorOutput", "video");
    }

    private boolean keepsOriginal() {
        return video != null && keepOriginal && !Boolean.FALSE.equals(videoHasAudio);
    }

    /** The input changed: the last export's "Finished" no longer applies. */
    private void changed() {
        if (!processing) progress.setValue(0);
        refresh();
    }

    private void refresh() {
        boolean has = video != null;
        videoName.setText(has ? video.getName() : "No video chosen");
        videoName.setToolTipText(has ? video.getAbsolutePath() : null);
        videoInfo.setText(!has ? "Optional - without a video the audio files are combined into one file."
                : (videoDuration >= 0 ? "Length " + SeparatePage.fmt(videoDuration) : "Video") + (Boolean.FALSE.equals(videoHasAudio) ? "  -  has no sound" : ""));
        removeVideoBtn.setVisible(has);
        originalBox.setVisible(has && !Boolean.FALSE.equals(videoHasAudio));
        originalVolumeRow.setVisible(keepOriginal);
        outputRow.setVisible(has);
        formatRow.setVisible(!outputChoice().equals("video"));

        String hint = null;
        Map<String, Object> setup = app.setup();
        if (app.isChecking()) hint = "Checking the engine...";
        else if (app.engine.python() == null || setup == null || setup.get("ffmpeg") == null) hint = "The editor needs Python and FFmpeg - see the Guide tab";
        else if (!has && tracks.isEmpty()) hint = "Add a video or audio files to begin";
        else if (!outputChoice().equals("video") && tracks.isEmpty() && !keepsOriginal()) hint = "Add an audio track, or keep the video's sound";

        exportBtn.setEnabled(!processing && hint == null);
        cancelBtn.setVisible(processing);
        removeVideoBtn.setEnabled(!processing);
        removeTrackBtn.setEnabled(!processing && trackTable.getSelectedRowCount() > 0);
        if (!processing && progress.getValue() < 1000) {
            stageLabel.setForeground(Theme.MUTED);
            stageLabel.setText(hint != null ? hint : summary());
        }
        revalidate();
        repaint();
    }

    /** One sentence saying what Export will do. */
    private String summary() {
        long cancelling = tracks.stream().filter(Track::cancels).count();
        if (keepsOriginal() && cancelling > 0) {
            return "Ready - cancel " + (cancelling == 1 ? "the flipped track" : cancelling + " flipped tracks") + " out of the video's sound";
        }
        if (!tracks.isEmpty() && tracks.stream().allMatch(t -> t.flip)) {
            if (outputChoice().equals("audio")) return "Ready - save the flipped sound, to cancel it somewhere else";
            return "To cancel it in this video choose Keep and mix. For a file to send, remove the video.";
        }
        int n = tracks.size() + (keepsOriginal() ? 1 : 0);
        if (video == null) return "Ready - combine " + n + " audio file" + (n == 1 ? "" : "s") + " into one";
        if (n == 0) return "Ready - save the video without any sound";
        return "Ready - " + n + " track" + (n == 1 ? "" : "s") + (keepsOriginal() ? " (including the video's own sound)" : " (the video's own sound is removed)");
    }

    private void refreshSavePath() {
        String p = app.settings.dir("outputDir").toString();
        savePath.setText(p.length() > 60 ? p.substring(0, 22) + " ... " + p.substring(p.length() - 32) : p);
        savePath.setToolTipText(p);
    }

    // ================================================================== export
    private void export() {
        if (processing) return;
        if (trackTable.isEditing()) trackTable.getCellEditor().stopCellEditing();
        String choice = outputChoice();
        List<Map<String, Object>> list = new ArrayList<>();
        for (Track t : tracks) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("path", t.file.getAbsolutePath());
            m.put("volume", t.volume);
            m.put("start", t.start);
            m.put("flip", t.flip);
            list.add(m);
        }
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("video", video == null ? "" : video.getAbsolutePath());
        req.put("keepOriginal", keepsOriginal());
        req.put("originalVolume", originalVolume.getValue());
        req.put("tracks", list);
        req.put("mono", mono);
        req.put("denoise", denoise);
        req.put("loudness", loudness);
        req.put("fadeIn", fadeIn);
        req.put("fadeOut", fadeOut);
        req.put("writeVideo", video != null && !choice.equals("audio"));
        req.put("writeAudio", !choice.equals("video"));
        req.put("format", app.settings.get("editorFormat", "wav"));
        req.put("outDir", app.settings.dir("outputDir").toString());
        req.put("tempDir", Dirs.temp().toString());

        results.clear();
        resultsModel.fireTableDataChanged();
        resultsCard.setVisible(false);
        resultNotes.setVisible(false);
        processing = true;
        answered = false;
        progress.setValue(0);
        stageLabel.setForeground(Theme.MUTED);
        stageLabel.setText("Starting...");
        refresh();
        app.log("Editor export started");
        try {
            run = app.engine.edit(req, new Engine.Listener() {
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
            refresh();
        }
    }

    private void cancel() {
        if (run != null && processing) {
            cancelBtn.setEnabled(false);
            stageLabel.setText("Cancelling...");
            run.cancel();
        }
    }

    /** One progress / result / error line from the engine during an export. */
    private void onEvent(Map<String, Object> ev) {
        switch (Json.str(ev.get("event"), "")) {
            case "ed_progress": {
                double f = Json.num(ev.get("fraction"), 0);
                progress.setValue((int) (f * 999));
                stageLabel.setText(Json.str(ev.get("stage"), "") + "  -  " + (int) (f * 100) + "%");
                break;
            }
            case "ed_done":
                answered = true;
                for (Object o : Json.list(ev.get("outputs"))) {
                    Map<String, Object> out = Json.obj(o);
                    results.add(new String[]{Json.str(out.get("label"), ""), Json.str(out.get("path"), "")});
                }
                resultsModel.fireTableDataChanged();
                String notes = Json.list(ev.get("notes")).stream().map(String::valueOf).collect(Collectors.joining("\n"));
                resultNotes.setText(notes);
                resultNotes.setVisible(!notes.isEmpty());
                if (!notes.isEmpty()) app.log("Editor: " + notes);
                resultsCard.setVisible(true);
                resultsCard.revalidate();
                progress.setValue(1000);
                stageLabel.setForeground(Theme.GOOD);
                stageLabel.setText("Finished");
                app.toast("Export finished.", App.Toast.GOOD);
                Fx.celebrate(app.frame);
                break;
            case "ed_error": {
                answered = true;
                String msg = Json.str(ev.get("message"), "Unknown error");
                app.log("Editor export FAILED: " + msg);
                app.toast(msg, App.Toast.BAD);
                progress.setValue(0);
                stageLabel.setForeground(Theme.BAD);
                stageLabel.setText(msg.length() > 160 ? msg.substring(0, 160) + "..." : msg);
                break;
            }
            case "ed_cancelled":
                answered = true;
                progress.setValue(0);
                stageLabel.setForeground(Theme.MUTED);
                stageLabel.setText("Cancelled");
                break;
            default:
        }
    }

    /** The engine process ended; reports a crash if it ended without saying why. */
    private void onFinished(int exit) {
        processing = false;
        run = null;
        cancelBtn.setEnabled(true);
        if (!answered) {
            progress.setValue(0);
            stageLabel.setForeground(Theme.BAD);
            stageLabel.setText("The engine stopped unexpectedly (code " + exit + "). Open Settings > Log for details.");
        }
        String text = stageLabel.getText();
        java.awt.Color color = stageLabel.getForeground();
        refresh();
        stageLabel.setText(text);              // keep the outcome visible until something changes
        stageLabel.setForeground(color);
    }

    private void openResult(boolean reveal) {
        int row = resultsTable.getSelectedRow();
        if (row < 0 && !results.isEmpty()) row = 0;
        if (row < 0) return;
        Path p = Path.of(results.get(row)[1]);
        if (reveal) App.reveal(p); else App.open(p);
    }

    // ================================================================== tables
    private final class TrackModel extends AbstractTableModel {
        private final String[] cols = {"Audio file", "Flip", "Volume %", "Starts at (s)", "Length"};

        @Override public int getRowCount() { return tracks.size(); }
        @Override public int getColumnCount() { return cols.length; }
        @Override public String getColumnName(int c) { return cols[c]; }
        @Override public Class<?> getColumnClass(int c) { return c == 1 ? Boolean.class : String.class; }
        @Override public boolean isCellEditable(int r, int c) { return !processing && c >= 1 && c <= 3; }

        @Override
        public Object getValueAt(int r, int c) {
            Track t = tracks.get(r);
            switch (c) {
                case 0: return t.file.getName();
                case 1: return t.flip;
                case 2: return String.valueOf(t.volume);
                case 3: return t.start == Math.floor(t.start) ? String.valueOf((long) t.start) : String.valueOf(t.start);
                default: return SeparatePage.fmt(t.duration);
            }
        }

        @Override
        public void setValueAt(Object value, int r, int c) {
            if (r >= tracks.size()) return;
            if (c == 1) {
                tracks.get(r).flip = Boolean.TRUE.equals(value);
                fireTableCellUpdated(r, c);
                changed();
                return;
            }
            try {
                double v = Double.parseDouble(String.valueOf(value).trim().replace(',', '.').replace("%", ""));
                if (!Double.isFinite(v) || v < 0) throw new NumberFormatException();
                if (c == 2) tracks.get(r).volume = (int) Math.round(Math.min(v, 400));
                else tracks.get(r).start = Math.round(Math.min(v, 36000) * 100) / 100.0;
            } catch (NumberFormatException e) {
                app.toast(c == 2 ? "Volume is a number from 0 to 400." : "The start time is a number of seconds, for example 12.5.", App.Toast.WARN);
            }
            fireTableCellUpdated(r, c);
        }
    }

    private final class ResultsModel extends AbstractTableModel {
        @Override public int getRowCount() { return results.size(); }
        @Override public int getColumnCount() { return 2; }
        @Override public String getColumnName(int c) { return c == 0 ? "Output" : "File"; }

        @Override
        public Object getValueAt(int r, int c) {
            String[] row = results.get(r);
            return c == 0 ? row[0] : Path.of(row[1]).getFileName().toString();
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
