package aether;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.text.JTextComponent;
import java.awt.AWTEvent;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The media player tab: picture, transport controls and playlist. The playing itself is done by {@link Playback}. */
public final class PlayerPage extends JPanel {
    private static final Color SCREEN_TEXT = new Color(0xE6ECFA);
    private static final Color SCREEN_MUTED = new Color(0x8FA3D0);
    private static final Set<String> EXTRA = Set.of("3gp", "mpg", "mpeg", "vob", "m2ts", "mka", "oga", "ac3");

    private static final class Track {
        final File file;
        String length = "";

        Track(File file) {
            this.file = file;
        }
    }

    private final App app;
    private final DefaultListModel<Track> model = new DefaultListModel<>();
    private final JList<Track> list;
    private final Playback playback;
    private final Screen screen = new Screen();
    private final JPanel body = new JPanel(new BorderLayout(18, 0));
    private final JPanel stage = new JPanel(new BorderLayout(0, 12));
    private final Widgets.Round controls = Widgets.card();
    private final Bar seek = new Bar("Position");
    private final Bar volume = new Bar("Volume");
    private final JLabel nowLabel = Widgets.muted("0:00");
    private final JLabel totalLabel = Widgets.muted("0:00");
    private final JLabel title = new JLabel("Nothing loaded");
    private final JLabel listTitle = Widgets.heading("Playlist");
    private final IconButton playButton, shuffleButton, repeatButton, muteButton, fullButton, monoButton;

    private Track current;
    private BufferedImage cover;
    private int loading;                       // counts load requests, so that a slow one cannot replace a newer one
    private boolean probing;
    private int failures;
    private boolean shuffle, muted;
    private String repeat;                     // off, all, one
    private final Set<Track> played = new HashSet<>();
    private final List<Track> history = new ArrayList<>();
    private final Random random = new Random();

    private final Timer clock = new Timer(100, e -> tick());
    private final KeyEventDispatcher keys = this::key;
    private Runnable changed = () -> {};       // the small player in the sidebar
    private Runnable framed = () -> {};
    private boolean flying;                    // the picture is on its way between the sidebar and here
    private float gearTime = 0.6f;
    private JFrame fullFrame;
    private final Timer idle = new Timer(2500, e -> hideControls());
    private AWTEventListener wake;

    PlayerPage(App app) {
        this.app = app;
        playback = new Playback(new Playback.Listener() {
            @Override
            public void frame() {
                screen.repaint();
                framed.run();
            }

            @Override
            public void ended() {
                SwingUtilities.invokeLater(() -> {
                    if (playback.finished()) onEnded();
                });
            }

            @Override
            public void failed(String why) {
                int asked = loading;
                SwingUtilities.invokeLater(() -> {
                    if (asked == loading) onFailed(why);
                });
            }
        });
        shuffle = "on".equals(app.settings.get("playerShuffle", "off"));
        repeat = app.settings.get("playerRepeat", "off");
        double vol = 0.8;
        try {
            vol = Double.parseDouble(app.settings.get("playerVolume", "0.8"));
        } catch (NumberFormatException ignored) {
        }
        volume.value = (float) Math.max(0, Math.min(1, vol));
        playback.volume(volume.value);

        setOpaque(false);                                   // the app's background shows through
        setLayout(new BorderLayout(0, 14));
        setBorder(BorderFactory.createEmptyBorder(22, 28, 24, 28));

        JPanel head = Widgets.column();
        head.add(Widgets.left(Widgets.tag("Player")));
        head.add(Widgets.vgap(6));
        title.setFont(Theme.display(24f, Font.PLAIN));
        title.setForeground(Theme.TEXT);
        title.setMinimumSize(new Dimension(10, 30));
        head.add(Widgets.left(title));
        add(head, BorderLayout.NORTH);

        // ---------------------------------------------------------------- transport
        IconButton prev = new IconButton("prev", "Previous (P)", this::previous);
        IconButton back = new IconButton("back", "Back 10 seconds (Left arrow)", () -> skip(-10));
        playButton = new IconButton("play", "Play / pause (Space)", this::toggle);
        playButton.primary = true;
        IconButton stopButton = new IconButton("stop", "Stop (S)", this::stopPlaying);
        IconButton fwd = new IconButton("forward", "Forward 10 seconds (Right arrow)", () -> skip(10));
        IconButton nextButton = new IconButton("next", "Next (N)", this::next);
        shuffleButton = new IconButton("shuffle", "Shuffle", this::toggleShuffle);
        repeatButton = new IconButton("repeat", "Repeat", this::cycleRepeat);
        muteButton = new IconButton("volume", "Mute (M)", this::toggleMute);
        monoButton = new IconButton("mono", "Mono: the same sound in both ears (O)", this::toggleMono);
        monoButton.on = "on".equals(app.settings.get("playerMono", "off"));
        playback.mono(monoButton.on);
        playback.equalizer(app.live.playerEq);
        fullButton = new IconButton("full", "Full screen (F)", () -> setFullScreen(fullFrame == null));
        shuffleButton.on = shuffle;
        showRepeat();
        showMute();

        controls.setLayout(new BorderLayout(0, 6));
        controls.setBorder(BorderFactory.createEmptyBorder(12, 16, 10, 16));
        JPanel seekRow = new JPanel(new BorderLayout(10, 0));
        seekRow.setOpaque(false);
        seekRow.add(nowLabel, BorderLayout.WEST);
        seekRow.add(seek, BorderLayout.CENTER);
        seekRow.add(totalLabel, BorderLayout.EAST);
        controls.add(seekRow, BorderLayout.NORTH);

        JPanel row = new JPanel(new Widgets.WrapLayout(FlowLayout.CENTER, 18, 2));
        row.setOpaque(false);
        row.add(group(prev, back, playButton, fwd, nextButton, stopButton));
        row.add(group(shuffleButton, repeatButton));
        volume.setPreferredSize(new Dimension(96, 22));
        row.add(group(muteButton, volume));
        row.add(group(monoButton));
        row.add(group(fullButton));
        controls.add(row, BorderLayout.CENTER);
        controls.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                row.revalidate();                       // the buttons may now need more or fewer lines
            }
        });

        seek.moving = v -> {
            Playback.Info i = playback.info();
            if (i != null) nowLabel.setText(time(v * i.duration));
        };
        seek.done = v -> {
            Playback.Info i = playback.info();
            if (i != null && i.duration > 0) playback.seek(v * i.duration);
            tick();
        };
        volume.moving = v -> setVolume(v);
        volume.done = v -> app.settings.set("playerVolume", String.format(java.util.Locale.ROOT, "%.2f", v));

        stage.setOpaque(false);
        stage.add(screen, BorderLayout.CENTER);
        stage.add(controls, BorderLayout.SOUTH);

        // ---------------------------------------------------------------- playlist
        list = new JList<Track>(model) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (model.isEmpty()) {
                    Graphics2D g2 = Widgets.smooth(g);
                    g2.setFont(Theme.font(13f, Font.PLAIN));
                    g2.setColor(Theme.MUTED);
                    centered(g2, "Add files or drop them here", getWidth(), 34);
                    g2.dispose();
                }
            }

            @Override
            public boolean getScrollableTracksViewportWidth() {
                return true;                            // long names are cut off, not scrolled sideways
            }
        };
        list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        list.setFixedCellHeight(34);
        list.setBackground(Theme.SURFACE);
        list.setSelectionBackground(Theme.SELECT);
        list.setSelectionForeground(Theme.TEXT);
        list.setCellRenderer(new Cell());
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                if (e.getClickCount() == 2 && i >= 0 && list.getCellBounds(i, i).contains(e.getPoint())) choose(model.get(i));
            }
        });
        list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "play");
        list.getActionMap().put("play", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (list.getSelectedValue() != null) choose(list.getSelectedValue());
            }
        });
        for (int code : new int[]{KeyEvent.VK_DELETE, KeyEvent.VK_BACK_SPACE}) {
            list.getInputMap().put(KeyStroke.getKeyStroke(code, 0), "remove");
        }
        list.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, KeyEvent.SHIFT_DOWN_MASK), "delete");
        list.getActionMap().put("delete", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                deleteSelected();
            }
        });
        list.getActionMap().put("remove", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                removeSelected();
            }
        });

        Widgets.Round side = Widgets.card();
        side.setLayout(new BorderLayout(0, 10));
        side.setBorder(BorderFactory.createEmptyBorder(14, 12, 12, 12));
        JPanel top = Widgets.column();
        top.add(Widgets.left(listTitle));
        top.add(Widgets.vgap(8));
        JPanel adds = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        adds.setOpaque(false);
        adds.add(Widgets.button("Add files", Widgets.Kind.PRIMARY, this::chooseFiles));
        adds.add(javax.swing.Box.createHorizontalStrut(8));
        adds.add(Widgets.button("Add folder", Widgets.Kind.SECONDARY, this::chooseFolder));
        top.add(Widgets.left(adds));
        side.add(top, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(list);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(17);
        side.add(scroll, BorderLayout.CENTER);
        JPanel edits = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        edits.setOpaque(false);
        edits.add(Widgets.button("Remove", Widgets.Kind.GHOST, this::removeSelected));
        edits.add(Widgets.button("Clear", Widgets.Kind.GHOST, this::clear));
        javax.swing.JButton wipe = Widgets.button("Delete file", Widgets.Kind.GHOST, this::deleteSelected);
        wipe.setToolTipText("Delete from this computer, not only from the playlist (Shift+Delete)");
        edits.add(wipe);
        side.add(edits, BorderLayout.SOUTH);
        side.setPreferredSize(new Dimension(280, 100));

        body.setOpaque(false);
        body.add(stage, BorderLayout.CENTER);
        body.add(side, BorderLayout.EAST);
        add(body, BorderLayout.CENTER);
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                side.setPreferredSize(new Dimension(Math.max(268, Math.min(360, Math.round(getWidth() * 0.27f))), 100));
                revalidate();
            }
        });

        idle.setRepeats(false);
        clock.start();
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keys);
        tick();
    }

    private static JPanel group(JComponent... parts) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 4));
        p.setOpaque(false);
        for (JComponent c : parts) p.add(c);
        return p;
    }

    // ================================================================== playlist
    private static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase();
    }

    /** Whether the player should accept this file, judged by its extension. */
    private static boolean playable(File f) {
        String e = extension(f.getName());
        return SeparatePage.AUDIO.contains(e) || SeparatePage.VIDEO.contains(e) || EXTRA.contains(e);
    }

    /** Adds files and whole folders. If nothing is playing, the first one added starts. */
    void addFiles(List<File> files) {
        List<Track> added = new ArrayList<>();
        for (File f : files) {
            if (f.isDirectory()) {
                try (Stream<Path> walk = Files.walk(f.toPath(), 6)) {
                    for (Path p : walk.filter(Files::isRegularFile).sorted().collect(Collectors.toList())) {
                        if (playable(p.toFile())) added.add(new Track(p.toFile()));
                    }
                } catch (IOException | java.io.UncheckedIOException ignored) {
                }
            } else if (f.isFile() && playable(f)) {
                added.add(new Track(f.getAbsoluteFile()));
            }
        }
        if (added.isEmpty()) {
            app.toast("There is no audio or video file in what you added.", App.Toast.WARN);
            return;
        }
        for (Track t : added) model.addElement(t);
        countChanged();
        boolean paused = !playback.playing() && playback.position() > 0.5;
        if (!probing && !playback.playing() && !paused) choose(added.get(0));
    }

    /** Updates the playlist title and repaints after tracks were added or removed. */
    private void countChanged() {
        listTitle.setText(model.isEmpty() ? "Playlist" : "Playlist (" + model.size() + ")");
        list.repaint();
        screen.repaint();
    }

    /** Both file windows start where the Separate tab saves its results (Settings &gt; Folders &gt; Results). */
    private File startFolder() {
        return app.settings.dir("outputDir").toFile();
    }

    private void chooseFiles() {
        List<File> files = Pickers.files(app.frame, "Choose audio or video files", startFolder(), true);
        if (!files.isEmpty()) addFiles(files);
    }

    private void chooseFolder() {
        File dir = Pickers.folder(app.frame, "Choose a folder with music or videos", startFolder());
        if (dir != null) addFiles(List.of(dir));
    }

    private void removeSelected() {
        List<Track> gone = list.getSelectedValuesList();
        if (gone.isEmpty()) return;
        if (gone.contains(current)) unload();
        for (Track t : gone) model.removeElement(t);
        history.removeAll(gone);
        played.removeAll(gone);
        countChanged();
    }

    /**
     * Deletes files from the computer: the selected ones, or the loaded one when nothing is selected. Asks first,
     * offering the Recycle Bin / Trash or deleting for good.
     */
    private void deleteSelected() {
        List<Track> chosen = list.getSelectedValuesList();
        if (chosen.isEmpty() && current != null) chosen = List.of(current);
        if (chosen.isEmpty()) {
            app.toast("Select a file in the playlist first.", App.Toast.WARN);
            return;
        }
        Set<File> files = new LinkedHashSet<>();
        for (Track t : chosen) files.add(t.file);
        Dialogs.Delete how = Dialogs.delete(app, new ArrayList<>(files), canTrash());
        if (how != Dialogs.Delete.CANCEL) delete(files, how == Dialogs.Delete.TRASH);
    }

    private static boolean canTrash() {
        return Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.MOVE_TO_TRASH);
    }

    /** Lets go of the files, deletes them in the background, then takes the deleted ones off the playlist. */
    void delete(Set<File> files, boolean toTrash) {
        if (current != null && files.contains(current.file)) {
            playback.release();                               // Windows cannot delete a file that is being read
            unload();
        }
        Thread thread = new Thread(() -> {
            Set<File> gone = new HashSet<>();
            for (File f : files) if (deleteFile(f, toTrash)) gone.add(f);
            SwingUtilities.invokeLater(() -> {
                for (int i = model.size() - 1; i >= 0; i--) if (gone.contains(model.get(i).file)) model.remove(i);
                history.removeIf(t -> gone.contains(t.file));
                played.removeIf(t -> gone.contains(t.file));
                countChanged();
                for (File f : gone) app.log("Player: " + (toTrash ? "moved to the bin: " : "deleted: ") + f);
                int left = files.size() - gone.size();
                if (left > 0) {
                    app.toast((left == 1 ? "A file" : left + " files") + " could not be deleted. It may be open in "
                            + "another program, or you may not be allowed to delete it.", App.Toast.BAD);
                } else {
                    app.toast(gone.size() == 1 ? "File deleted." : gone.size() + " files deleted.", App.Toast.GOOD);
                }
            });
        }, "aether-delete");
        thread.start();
    }

    /** True when the file is gone afterwards. Tries a few times: a program reading it may need a moment to close. */
    private static boolean deleteFile(File f, boolean toTrash) {
        for (int attempt = 0; attempt < 10; attempt++) {
            if (!f.exists()) return true;
            try {
                if (toTrash ? Desktop.getDesktop().moveToTrash(f) : Files.deleteIfExists(f.toPath())) return true;
            } catch (IOException | RuntimeException ignored) {
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                return false;
            }
        }
        return !f.exists();
    }

    private void clear() {
        unload();
        model.clear();
        history.clear();
        played.clear();
        countChanged();
    }

    /** Stops and forgets the current track, leaving the playlist as it is. */
    private void unload() {
        loading++;
        probing = false;
        playback.close();
        current = null;
        cover = null;
        title.setText("Nothing loaded");
        tick();
        screen.repaint();
    }

    // ================================================================== playing
    private String ffmpeg() {
        Map<String, Object> setup = app.setup();
        Object found = setup == null ? null : setup.get("ffmpeg");
        return found == null ? "ffmpeg" : String.valueOf(found);
    }

    /** The user picked this track. */
    private void choose(Track t) {
        failures = 0;
        if (current != null && current != t) history.add(current);
        load(t, true, 0);
    }

    /**
     * Opens a track: FFmpeg describes it in the background, then it starts at {@code at} seconds if {@code start}.
     * A newer load makes an older one that is still being described give up.
     */
    private void load(Track t, boolean start, double at) {
        int request = ++loading;
        playback.close();
        current = t;
        cover = null;
        probing = true;
        played.add(t);
        title.setText(t.file.getName());
        title.setToolTipText(t.file.getAbsolutePath());
        int index = model.indexOf(t);
        if (index >= 0) list.ensureIndexIsVisible(index);
        list.repaint();
        screen.repaint();
        if (!t.file.isFile()) {
            onFailed("The file is no longer there: " + t.file.getName());
            return;
        }
        String ffmpeg = ffmpeg();
        Thread thread = new Thread(() -> {
            Playback.Info info = null;
            BufferedImage art = null;
            String problem = null;
            try {
                info = Playback.probe(ffmpeg, t.file);
                if (!info.audio && !info.video) problem = "This file could not be played. It may be damaged or of an unknown type.";
                else if (info.cover && !info.video) art = Playback.cover(ffmpeg, t.file);
            } catch (IOException e) {
                problem = "FFmpeg was not found. It is needed to play files - see the Guide tab.";
            } catch (InterruptedException e) {
                return;
            }
            Playback.Info what = info;
            BufferedImage picture = art;
            String why = problem;
            SwingUtilities.invokeLater(() -> {
                if (request != loading) return;             // something else was chosen meanwhile
                if (why != null) {
                    onFailed(why);
                    return;
                }
                probing = false;
                cover = picture;
                t.length = what.duration > 0 ? time(what.duration) : "";
                playback.open(ffmpeg, t.file, what);
                if (at > 0) playback.seek(at);
                if (start) playback.play();
                else playback.cue();
                if (playback.noSound() && what.video) app.toast("No speakers or headphones were found.", App.Toast.WARN);
                tick();
                list.repaint();
                screen.repaint();
            });
        }, "aether-probe");
        thread.setDaemon(true);
        thread.start();
    }

    void toggle() {
        if (probing) return;
        if (current == null) {
            if (model.isEmpty()) chooseFiles();
            else choose(list.getSelectedValue() != null ? list.getSelectedValue() : model.get(0));
        } else if (playback.info() == null) {
            choose(current);                                // it failed before: try again
        } else if (playback.playing()) {
            playback.pause();
        } else {
            playback.play();
        }
        tick();
        screen.repaint();
    }

    private void stopPlaying() {
        playback.stop();
        tick();
        screen.repaint();
    }

    void skip(double seconds) {
        if (playback.info() == null) return;
        playback.seek(playback.position() + seconds);
        tick();
    }

    /** The track after the current one, taking shuffle and repeat into account (null at the end). */
    private Track following() {
        int size = model.size();
        if (size == 0) return null;
        if (shuffle) {
            List<Track> left = new ArrayList<>();
            for (int i = 0; i < size; i++) if (model.get(i) != current && !played.contains(model.get(i))) left.add(model.get(i));
            if (left.isEmpty()) {
                if (!repeat.equals("all")) return null;
                played.clear();
                for (int i = 0; i < size; i++) if (model.get(i) != current) left.add(model.get(i));
                if (left.isEmpty()) return current;
            }
            return left.get(random.nextInt(left.size()));
        }
        int i = model.indexOf(current);
        if (i + 1 < size) return model.get(i + 1);
        return repeat.equals("all") ? model.get(0) : null;
    }

    private void next() {
        Track t = following();
        if (t != null) choose(t);
    }

    /** Goes to the start of the track, or - when already there - to the one before. */
    private void previous() {
        if (current == null) return;
        if (playback.position() > 3) {
            playback.seek(0);
        } else if (shuffle && !history.isEmpty()) {
            load(history.remove(history.size() - 1), true, 0);
        } else {
            int i = model.indexOf(current);
            if (i > 0) load(model.get(i - 1), true, 0);
            else if (repeat.equals("all") && model.size() > 1) load(model.get(model.size() - 1), true, 0);
            else playback.seek(0);
        }
        tick();
    }

    /** The track played to the end: repeat it, or move on to the next. */
    private void onEnded() {
        failures = 0;
        if (repeat.equals("one")) {
            playback.play();
        } else {
            Track t = following();
            if (t != null) {
                history.add(current);
                load(t, true, 0);
            } else {
                playback.stop();
                played.clear();
            }
        }
        tick();
        screen.repaint();
    }

    /** A track could not be played: say so and try the next one (but never loop over broken files). */
    private void onFailed(String why) {
        probing = false;
        playback.close();
        app.toast(why, App.Toast.BAD);
        app.log("Player: " + why);
        Track t = following();
        if (t != null && t != current && ++failures < model.size()) load(t, true, 0);   // carry on with the next one
        else tick();
        screen.repaint();
    }

    private void toggleShuffle() {
        shuffle = !shuffle;
        shuffleButton.on = shuffle;
        shuffleButton.repaint();
        played.clear();
        if (current != null) played.add(current);
        app.settings.set("playerShuffle", shuffle ? "on" : "off");
    }

    private void cycleRepeat() {
        repeat = repeat.equals("off") ? "all" : repeat.equals("all") ? "one" : "off";
        app.settings.set("playerRepeat", repeat);
        showRepeat();
    }

    private void showRepeat() {
        repeatButton.on = !repeat.equals("off");
        repeatButton.icon = repeat.equals("one") ? "repeat1" : "repeat";
        repeatButton.setToolTipText(repeat.equals("one") ? "Repeating this track" : repeat.equals("all") ? "Repeating the playlist" : "Repeat is off");
        repeatButton.repaint();
    }

    private void setVolume(float v) {
        volume.value = Math.max(0, Math.min(1, v));
        muted = false;
        playback.volume(volume.value);
        showMute();
        volume.repaint();
    }

    private void toggleMono() {
        monoButton.on = !monoButton.on;
        playback.mono(monoButton.on);
        app.settings.set("playerMono", monoButton.on ? "on" : "off");
        monoButton.repaint();
    }

    private void toggleMute() {
        muted = !muted;
        playback.volume(muted ? 0 : volume.value);
        showMute();
    }

    private void showMute() {
        muteButton.on = muted;
        muteButton.icon = muted || volume.value <= 0.001f ? "muted" : "volume";
        muteButton.repaint();
    }

    private static String time(double seconds) {
        int s = (int) Math.max(0, Math.round(Math.floor(seconds)));
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
    }

    /** Ten times a second: keeps the position, times and the play button up to date. */
    private void tick() {
        Playback.Info info = playback.info();
        double duration = info == null ? 0 : info.duration;
        double at = playback.position();
        seek.setEnabled(duration > 0);
        if (!seek.dragging) {
            float v = duration > 0 ? (float) (at / duration) : 0;
            if (Math.abs(v - seek.value) > 0.0001f) {
                seek.value = v;
                seek.repaint();
            }
            nowLabel.setText(time(at));
        }
        totalLabel.setText(time(duration));
        String icon = playback.playing() || probing ? "pause" : "play";
        if (!icon.equals(playButton.icon)) {
            playButton.icon = icon;
            playButton.repaint();
        }
        changed.run();
    }

    // ================================================================== for the small player in the sidebar
    void watch(Runnable onChange, Runnable onFrame) {
        changed = onChange;
        framed = onFrame;
    }

    /** Name of the loaded file, or null. */
    String trackName() {
        return current == null ? null : current.file.getName();
    }

    boolean hasTracks() {
        return !model.isEmpty();
    }

    boolean isPlaying() {
        return playback.playing();
    }

    float progress() {
        Playback.Info i = playback.info();
        return i == null || i.duration <= 0 ? 0 : (float) Math.min(1, playback.position() / i.duration);
    }

    /** Moves the gears shown for sound without pictures; true when they need repainting. */
    boolean turnGears(float seconds) {
        Playback.Info i = playback.info();
        if (!playback.playing() || (i != null && i.video)) return false;
        gearTime += seconds;
        return true;
    }

    /** Where the big screen is, in the coordinates of {@code target}. */
    java.awt.Rectangle screenBounds(Component target) {
        return SwingUtilities.convertRectangle(screen.getParent(), screen.getBounds(), target);
    }

    void setFlying(boolean on) {
        flying = on;
        screen.repaint();
    }

    /** What is playing, as a rounded picture: the video, the cover, or turning gears. */
    void art(Graphics2D g, int x, int y, int w, int h, float arc) {
        RoundRectangle2D shape = new RoundRectangle2D.Float(x, y, w, h, arc, arc);
        g.setColor(Theme.screen());
        g.fill(shape);
        Graphics2D g2 = (Graphics2D) g.create();
        g2.clip(shape);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        Playback.Info info = playback.info();
        BufferedImage picture = playback.picture();
        if (info != null && info.video && picture != null) {
            fit(g2, picture, x, y, w, h);
        } else if (cover != null) {
            int pad = Math.min(20, h / 14);
            fit(g2, cover, x + pad, y + pad, w - 2 * pad, h - 2 * pad);
        } else {
            boolean small = h < 160;
            float gw = Math.min(w * (small ? 0.8f : 0.5f), 340), gh = Math.min(h * (small ? 0.74f : 0.46f), 220);
            float middle = y + h * (small ? 0.5f : 0.43f), left = x + (w - gw) / 2;
            Decor.screen(g2, left, middle - gh / 2, gw, gh, gearTime, info == null ? 0.55f : 0.95f);
        }
        g2.dispose();
    }

    private static void fit(Graphics2D g, BufferedImage image, int x, int y, int w, int h) {
        double k = Math.min((double) w / image.getWidth(), (double) h / image.getHeight());
        int iw = (int) Math.round(image.getWidth() * k), ih = (int) Math.round(image.getHeight() * k);
        g.drawImage(image, x + (w - iw) / 2, y + (h - ih) / 2, iw, ih, null);
    }

    // ================================================================== full screen and keys
    private void setFullScreen(boolean on) {
        if (on == (fullFrame != null)) return;
        if (on) {
            GraphicsConfiguration gc = app.frame.getGraphicsConfiguration();
            fullFrame = new JFrame("Aether Audio - Player", gc);
            fullFrame.getRootPane().setWindowDecorationStyle(JRootPane.NONE);
            if (!fullFrame.isUndecorated()) fullFrame.setUndecorated(true);
            fullFrame.setIconImages(App.icons());
            fullFrame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
            fullFrame.addWindowListener(new WindowAdapter() {
                @Override
                public void windowClosing(WindowEvent e) {
                    setFullScreen(false);
                }
            });
            body.remove(stage);
            JPanel root = new JPanel(new BorderLayout());
            root.setBackground(Theme.screen());
            root.add(stage, BorderLayout.CENTER);
            stage.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
            fullFrame.setContentPane(root);
            fullFrame.setBounds(gc.getBounds());
            fullButton.icon = "window";
            fullButton.setToolTipText("Leave full screen (Esc)");
            fullFrame.setVisible(true);
            fullFrame.toFront();
            wake = e -> {
                if (e.getID() == MouseEvent.MOUSE_MOVED || e.getID() == MouseEvent.MOUSE_DRAGGED) showControls();
            };
            Toolkit.getDefaultToolkit().addAWTEventListener(wake, AWTEvent.MOUSE_MOTION_EVENT_MASK);
            idle.restart();
        } else {
            idle.stop();
            Toolkit.getDefaultToolkit().removeAWTEventListener(wake);
            showControls();
            idle.stop();
            fullFrame.getContentPane().remove(stage);
            fullFrame.dispose();
            fullFrame = null;
            fullButton.icon = "full";
            fullButton.setToolTipText("Full screen (F)");
            body.add(stage, BorderLayout.CENTER);
        }
        body.revalidate();
        body.repaint();
        screen.repaint();
    }

    private void showControls() {
        if (!controls.isVisible()) {
            controls.setVisible(true);
            stage.revalidate();
        }
        screen.setCursor(Cursor.getDefaultCursor());
        if (fullFrame != null) idle.restart();
    }

    private void hideControls() {
        if (fullFrame == null || !playback.playing() || controls.getMousePosition(true) != null || seek.dragging || volume.dragging) {
            if (fullFrame != null) idle.restart();
            return;
        }
        controls.setVisible(false);
        stage.revalidate();
        screen.setCursor(Toolkit.getDefaultToolkit().createCustomCursor(
                new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), new Point(0, 0), "none"));
    }

    private boolean key(KeyEvent e) {
        if (e.getID() != KeyEvent.KEY_PRESSED || e.isControlDown() || e.isAltDown() || e.isMetaDown()) return false;
        Window focused = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusedWindow();
        boolean here = fullFrame != null ? focused == fullFrame : focused == app.frame && isShowing();
        if (!here || e.getComponent() instanceof JTextComponent) return false;
        boolean inList = e.getComponent() == list;
        switch (e.getKeyCode()) {
            case KeyEvent.VK_SPACE:
            case KeyEvent.VK_K: toggle(); break;
            case KeyEvent.VK_LEFT: skip(-10); break;
            case KeyEvent.VK_RIGHT: skip(10); break;
            case KeyEvent.VK_UP:
                if (inList) return false;
                setVolume(volume.value + 0.05f);
                break;
            case KeyEvent.VK_DOWN:
                if (inList) return false;
                setVolume(volume.value - 0.05f);
                break;
            case KeyEvent.VK_M: toggleMute(); break;
            case KeyEvent.VK_O: toggleMono(); break;
            case KeyEvent.VK_F: setFullScreen(fullFrame == null); break;
            case KeyEvent.VK_ESCAPE:
                if (fullFrame == null) return false;
                setFullScreen(false);
                break;
            case KeyEvent.VK_N: next(); break;
            case KeyEvent.VK_P: previous(); break;
            case KeyEvent.VK_S: stopPlaying(); break;
            default: return false;
        }
        if (fullFrame != null) showControls();
        return true;
    }

    // ================================================================== window life
    void setDragActive(boolean on) {
        screen.drag = on;
        screen.repaint();
    }

    // ================================================================== parts
    private static void centered(Graphics2D g, String text, int width, int y) {
        FontMetrics fm = g.getFontMetrics();
        while (text.length() > 4 && fm.stringWidth(text) > width - 24) text = text.substring(0, text.length() - 4) + "...";
        g.drawString(text, (width - fm.stringWidth(text)) / 2, y);
    }

    /** Where the video shows. For sound without pictures: the cover, or turning gears. */
    private final class Screen extends JPanel {
        boolean drag;

        Screen() {
            setOpaque(false);
            setPreferredSize(new Dimension(320, 180));
            Fx.ambient(this, dt -> playback != null && turnGears(dt), () -> playback != null && playback.playing());
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) return;
                    if (e.getClickCount() == 2) setFullScreen(fullFrame == null);
                    if (current != null || !model.isEmpty()) toggle();
                    else if (e.getClickCount() == 1) chooseFiles();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Widgets.smooth(g);
            int w = getWidth(), h = getHeight();
            float arc = fullFrame == null ? 28 : 0;
            if (flying) {                                       // the picture is still on its way here
                g2.setColor(Theme.screen());
                g2.fill(new RoundRectangle2D.Float(0, 0, w, h, arc, arc));
                g2.dispose();
                return;
            }
            art(g2, 0, 0, w, h, arc);
            Playback.Info info = playback.info();
            if (current == null) {
                g2.setColor(SCREEN_TEXT);
                g2.setFont(Theme.display(22f, Font.PLAIN));
                centered(g2, "Drop video or audio here", w, Math.round(h * 0.78f));
                g2.setColor(SCREEN_MUTED);
                g2.setFont(Theme.font(13f, Font.PLAIN));
                centered(g2, "or click to choose files", w, Math.round(h * 0.78f) + 24);
            } else if (cover == null && (info == null || !info.video)) {
                g2.setColor(SCREEN_TEXT);
                g2.setFont(Theme.display(18f, Font.PLAIN));
                centered(g2, current.file.getName(), w, Math.round(h * 0.80f));
            }
            if (drag) {
                g2.setColor(Theme.ACCENT);
                g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 10f, new float[]{7f, 8f}, 0f));
                g2.draw(new RoundRectangle2D.Float(8, 8, w - 17, h - 17, 22, 22));
            }
            g2.dispose();
        }
    }

    /** One line of the playlist: a turning-gear mark on the current track, the name, and its length once known. */
    private final class Cell extends DefaultListCellRenderer {
        private String length = "";

        @Override
        public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected, boolean focus) {
            Track t = (Track) value;
            super.getListCellRendererComponent(l, t.file.getName(), index, selected, false);
            boolean on = t == current;
            length = t.length;
            setFont(Theme.font(13f, on ? Font.BOLD : Font.PLAIN));
            setForeground(on ? Theme.ACCENT_INK : Theme.TEXT);
            setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 52));
            setIcon(new Icon() {
                @Override
                public void paintIcon(Component c, Graphics g, int x, int y) {
                    if (!on) return;
                    Graphics2D g2 = Widgets.smooth(g);
                    Decor.token(g2, x + 7, y + 7, 7, 0.2f, Theme.blue());
                    g2.dispose();
                }

                @Override
                public int getIconWidth() {
                    return 14;
                }

                @Override
                public int getIconHeight() {
                    return 14;
                }
            });
            setIconTextGap(8);
            setToolTipText(t.file.getAbsolutePath());
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (length.isEmpty()) return;
            Graphics2D g2 = Widgets.smooth(g);
            g2.setFont(Theme.font(12f, Font.PLAIN));
            g2.setColor(Theme.MUTED);
            g2.drawString(length, getWidth() - g2.getFontMetrics().stringWidth(length) - 8,
                    (getHeight() + g2.getFontMetrics().getAscent() - g2.getFontMetrics().getDescent()) / 2);
            g2.dispose();
        }
    }

    /** A slider with a small cog as its knob. Clicking jumps there; dragging reports as it goes. */
    private static final class Bar extends JComponent {
        float value;
        boolean dragging;
        Consumer<Float> moving = v -> {}, done = v -> {};

        Bar(String name) {
            setName(name);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setPreferredSize(new Dimension(100, 22));
            MouseAdapter mouse = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (!isEnabled() || !SwingUtilities.isLeftMouseButton(e)) return;
                    dragging = true;
                    set(e.getX());
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (dragging) set(e.getX());
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!dragging) return;
                    dragging = false;
                    done.accept(value);
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
        }

        private void set(int x) {
            value = Math.max(0, Math.min(1, (x - 9f) / Math.max(1, getWidth() - 18)));
            moving.accept(value);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Widgets.smooth(g);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            float w = getWidth(), cy = getHeight() / 2f, x = 9 + value * (w - 18);
            g2.setColor(Theme.SURFACE2);
            g2.fill(new RoundRectangle2D.Float(3, cy - 3, w - 6, 6, 6, 6));
            if (isEnabled()) {
                g2.setPaint(new GradientPaint(0, 0, Theme.blue(), w, 0, Theme.isDark() ? Theme.ACCENT : Theme.BLUE));
                g2.fill(new RoundRectangle2D.Float(3, cy - 3, x - 3, 6, 6, 6));
                Decor.token(g2, x, cy, 9, value * 40, Theme.isDark() ? Theme.BLUE : Theme.NAVY);
            }
            g2.dispose();
        }
    }

    /** A round button with a drawn symbol. */
    static final class IconButton extends JButton {
        String icon;
        boolean primary, on, small;
        private final Fx.Anim hover = new Fx.Anim(this, 0, 16f);

        IconButton(String icon, String tip, Runnable action) {
            this.icon = icon;
            setToolTipText(tip);
            getAccessibleContext().setAccessibleName(tip);
            setFocusable(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setBorder(BorderFactory.createEmptyBorder());
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            getModel().addChangeListener(e -> hover.to(getModel().isRollover() ? 1 : 0));
            addActionListener(e -> action.run());
        }

        @Override
        public Dimension getPreferredSize() {
            if (small) return primary ? new Dimension(36, 36) : new Dimension(30, 30);
            return primary ? new Dimension(48, 48) : new Dimension(36, 36);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = Widgets.smooth(g);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            float d = Math.min(getWidth(), getHeight()) - 1, h = hover.get();
            Color ink;
            if (!isEnabled()) {
                g2.setColor(Fx.alpha(Theme.SURFACE2, 0));
                ink = Theme.DIM;
            } else if (primary) {
                g2.setColor(Theme.mix(Theme.ACCENT, Theme.accentHover(), h));
                ink = Theme.INK;
            } else if (on) {
                g2.setColor(Theme.ACCENT_HI);
                ink = Color.WHITE;
            } else {
                g2.setColor(Fx.alpha(Theme.SURFACE2, h));
                ink = Theme.TEXT;
            }
            g2.fill(new Ellipse2D.Float(0.5f, 0.5f, d, d));
            g2.translate(getWidth() / 2.0, getHeight() / 2.0);
            if (primary && !small) g2.scale(1.25, 1.25);
            else if (small && !primary) g2.scale(0.92, 0.92);
            g2.setColor(ink);
            g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            symbol(g2);
            g2.dispose();
        }

        private static void triangle(Graphics2D g, float x1, float y1, float x2, float y2, float x3, float y3) {
            Path2D p = new Path2D.Float();
            p.moveTo(x1, y1);
            p.lineTo(x2, y2);
            p.lineTo(x3, y3);
            p.closePath();
            g.fill(p);
            g.draw(p);                                   // rounds the corners
        }

        private static void line(Graphics2D g, double x1, double y1, double x2, double y2) {
            g.draw(new Line2D.Double(x1, y1, x2, y2));
        }

        private void symbol(Graphics2D g) {
            switch (icon) {
                case "play":
                    triangle(g, -4, -7, 7, 0, -4, 7);
                    break;
                case "pause":
                    g.fill(new RoundRectangle2D.Float(-6, -7, 4, 14, 2, 2));
                    g.fill(new RoundRectangle2D.Float(2, -7, 4, 14, 2, 2));
                    break;
                case "stop":
                    g.fill(new RoundRectangle2D.Float(-6, -6, 12, 12, 3, 3));
                    break;
                case "prev":
                    triangle(g, 6, -6, -3, 0, 6, 6);
                    line(g, -6, -6, -6, 6);
                    break;
                case "next":
                    triangle(g, -6, -6, 3, 0, -6, 6);
                    line(g, 6, -6, 6, 6);
                    break;
                case "back":
                case "forward": {
                    boolean back = icon.equals("back");
                    g.draw(new Arc2D.Float(-9, -9, 18, 18, back ? 120 : 60, back ? 300 : -300, Arc2D.OPEN));
                    float s = back ? -1 : 1;             // arrow head at the open end, at the top
                    line(g, s * 4.5, -7.8, s * 1.2, -9.6);
                    line(g, s * 4.5, -7.8, s * 2.6, -4.6);
                    g.setFont(Theme.font(8f, Font.BOLD));
                    g.drawString("10", -g.getFontMetrics().stringWidth("10") / 2f, 3.2f);
                    break;
                }
                case "shuffle": {
                    Path2D p = new Path2D.Float();
                    p.moveTo(-8, 5);
                    p.curveTo(-1, 5, -1, -5, 7, -5);
                    p.moveTo(-8, -5);
                    p.curveTo(-1, -5, -1, 5, 7, 5);
                    g.draw(p);
                    line(g, 8, -5, 5, -8);
                    line(g, 8, -5, 5, -2);
                    line(g, 8, 5, 5, 2);
                    line(g, 8, 5, 5, 8);
                    break;
                }
                case "repeat":
                case "repeat1": {
                    Path2D p = new Path2D.Float();
                    p.moveTo(-8, 1);
                    p.curveTo(-8, -4, -6, -5, -2, -5);
                    p.lineTo(6, -5);
                    p.moveTo(8, -1);
                    p.curveTo(8, 4, 6, 5, 2, 5);
                    p.lineTo(-6, 5);
                    g.draw(p);
                    line(g, 6.5, -5, 3.5, -8);
                    line(g, 6.5, -5, 3.5, -2);
                    line(g, -6.5, 5, -3.5, 2);
                    line(g, -6.5, 5, -3.5, 8);
                    if (icon.equals("repeat1")) {
                        line(g, 0.5, -2, 0.5, 2.5);
                        line(g, 0.5, -2, -1, -0.8);
                    }
                    break;
                }
                case "mono": {                       // two channels side by side, or one in the middle when on
                    g.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    if (on) {
                        g.draw(new Ellipse2D.Float(-8, -8, 16, 16));
                        g.fill(new Ellipse2D.Float(-3, -3, 6, 6));
                    } else {
                        g.draw(new Ellipse2D.Float(-10, -6, 12, 12));
                        g.draw(new Ellipse2D.Float(-2, -6, 12, 12));
                    }
                    break;
                }
                case "volume":
                case "muted": {
                    Path2D p = new Path2D.Float();
                    p.moveTo(-8, -3);
                    p.lineTo(-4, -3);
                    p.lineTo(1, -7);
                    p.lineTo(1, 7);
                    p.lineTo(-4, 3);
                    p.lineTo(-8, 3);
                    p.closePath();
                    g.fill(p);
                    g.draw(p);
                    if (icon.equals("volume")) {
                        g.draw(new Arc2D.Float(-1, -4, 7, 8, -60, 120, Arc2D.OPEN));
                        g.draw(new Arc2D.Float(-3, -7.5f, 12, 15, -58, 116, Arc2D.OPEN));
                    } else {
                        line(g, 4, -3, 9, 3);
                        line(g, 9, -3, 4, 3);
                    }
                    break;
                }
                case "full":
                case "window": {
                    boolean out = icon.equals("full");
                    for (int sx = -1; sx <= 1; sx += 2) {
                        for (int sy = -1; sy <= 1; sy += 2) {
                            double cx = sx * (out ? 7 : 3), cy = sy * (out ? 7 : 3), arm = out ? -4 : 4;
                            line(g, cx, cy, cx + sx * arm, cy);
                            line(g, cx, cy, cx, cy + sy * arm);
                        }
                    }
                    break;
                }
                default:
            }
        }
    }
}
