package aether;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.Scrollable;
import javax.swing.Timer;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Download audio or video from a link or a whole playlist, over this computer's own connection (yt-dlp), through a
 * proxy, or by a cobalt server the user picks. Downloads can be separated by themselves: one by one, while the next
 * ones are still downloading, or after the last one.
 */
public final class DownloadPage extends JPanel {
    private static final String DIRECT = "direct", PROXY = "proxy", COBALT = "cobalt";
    private static final String COBALT_LIST = "https://cobalt.directory/";
    private static final String COBALT_GUIDE = "https://github.com/imputnet/cobalt/blob/main/docs/run-an-instance.md";

    private final App app;
    private final JTextField url = new JTextField();
    private final JTextField server = new JTextField();
    private final JPasswordField apiKey = new JPasswordField();
    private Widgets.Segmented kind;
    private Widgets.Segmented then;                 // what happens after downloading
    private final JLabel thenHint = Widgets.muted(" ");
    private Widgets.Segmented route;
    private final JPanel routeBox = Widgets.column();
    private final JPanel keyRow = new JPanel(new BorderLayout());
    private final JPanel cobaltLinks = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
    private final JLabel routeHint = Widgets.muted(" ");
    private final JButton goBtn = Widgets.button("Download", Widgets.Kind.PRIMARY, this::start);
    private final JButton cancelBtn = Widgets.button("Cancel", Widgets.Kind.DANGER, this::cancel);
    private final JLabel stage = Widgets.muted(" ");
    private final JProgressBar bar = new Fancy.GlowBar(0, 1000);
    private final JLabel savePath = Widgets.label("", 14f, Font.PLAIN, Theme.TEXT);
    private final JLabel note = Widgets.muted(" ");
    private final List<Path> files = new ArrayList<>();
    private final AbstractTableModel model = new AbstractTableModel() {
        private final SimpleDateFormat df = new SimpleDateFormat("yyyy-MM-dd HH:mm");

        @Override public int getRowCount() { return files.size(); }
        @Override public int getColumnCount() { return 3; }
        @Override public String getColumnName(int c) { return new String[]{"File", "Size", "Saved"}[c]; }

        @Override
        public Object getValueAt(int r, int c) {
            Path p = files.get(r);
            try {
                if (c == 0) return p.getFileName().toString();
                if (c == 1) return String.format("%.1f MB", Files.size(p) / 1048576.0);
                return df.format(new Date(Files.getLastModifiedTime(p).toMillis()));
            } catch (IOException e) {
                return "";
            }
        }
    };
    private final JTable table = new JTable(model);
    private final Set<String> trusted = new HashSet<>();      // third-party routes accepted since the app started

    private Engine.Run run;           // the download or playlist listing that is running
    private Timer pause;              // waiting between two playlist videos
    private boolean busy;
    private boolean cancelled;

    // ------------------------------------------------ the playlist being worked through
    private List<Dialogs.Entry> queue;
    private String mode;
    private final List<File> got = new ArrayList<>();
    private int index, failed, failedInRow, separated, notSeparated;
    private boolean separating;
    private String stopReason;
    private boolean severalFiles;                   // numbered names and "Video 3 of 12" messages
    private final List<File> waiting = new ArrayList<>();    // side by side: downloaded, not yet being separated
    private boolean inSeparator;                    // one of our batches is being separated
    private boolean allDownloaded;
    private int runNumber;                               // counts runs, so that a late answer from an old one is ignored

    /** What one download came to. */
    private static final class Result {
        Path path;
        String error;
        boolean blocked, cancelled;
    }

    public DownloadPage(App app) {
        this.app = app;
        setLayout(new BorderLayout());
        setOpaque(false);

        JPanel col = new Column();
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.setBorder(BorderFactory.createEmptyBorder(30, 40, 30, 40));
        col.setOpaque(false);

        Widgets.header(col, "Download", "Download", "Get audio or video from a link or a whole playlist, then separate it.");

        Widgets.Round card = new Widgets.Round(Theme.SURFACE, Theme.BORDER, 18);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(BorderFactory.createEmptyBorder(20, 22, 20, 22));
        card.setAlignmentX(0f);

        card.add(Widgets.left(Widgets.heading("Link")));
        card.add(Widgets.vgap(10));
        JPanel urlRow = new JPanel(new BorderLayout(10, 0));
        urlRow.setOpaque(false);
        pill(url, "Paste a video or playlist link - or several links with spaces between them");
        url.addActionListener(e -> start());
        urlRow.add(url, BorderLayout.CENTER);
        urlRow.add(Widgets.button("Paste", Widgets.Kind.SECONDARY, this::paste), BorderLayout.EAST);
        urlRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));
        urlRow.setAlignmentX(0f);
        card.add(urlRow);
        card.add(Widgets.vgap(16));

        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        row2.setOpaque(false);
        kind = new Widgets.Segmented(new String[][]{{"audio", "Audio (WAV)"}, {"video", "Video (MP4)"}},
                app.settings.get("dlKind", "audio"), v -> app.settings.set("dlKind", v));
        row2.add(kind);
        row2.add(goBtn);
        cancelBtn.setVisible(false);
        row2.add(cancelBtn);
        row2.setAlignmentX(0f);
        card.add(row2);
        card.add(Widgets.vgap(16));

        card.add(Widgets.left(Widgets.muted("After downloading, separate")));
        card.add(Widgets.vgap(6));
        then = new Widgets.Segmented(new String[][]{{Dialogs.Choice.ONLY, "Not now"}, {Dialogs.Choice.EACH, "One by one"},
                {Dialogs.Choice.NOW, "Side by side"}, {Dialogs.Choice.ALL, "All at the end"}},
                thenMode(), v -> {
            app.settings.set("dlThen", v);
            refreshThen();
        });
        JPanel thenRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));   // keeps the switch its own width
        thenRow.setOpaque(false);
        thenRow.setAlignmentX(0f);
        thenRow.add(then);
        card.add(thenRow);
        card.add(Widgets.vgap(6));
        card.add(Widgets.left(thenHint));
        refreshThen();
        card.add(Widgets.vgap(16));

        buildRoute(card);

        bar.setAlignmentX(0f);
        card.add(bar);
        card.add(Widgets.vgap(6));
        card.add(Widgets.left(stage));
        card.add(Widgets.vgap(4));
        card.add(Widgets.left(note));
        Responsive layout = new Responsive(1080, 36);
        col.add(layout);
        JPanel leftBox = Widgets.column();
        leftBox.add(card);
        leftBox.add(Widgets.vgap(22));

        JPanel saveRow = new JPanel(new Widgets.WrapLayout(FlowLayout.LEFT, 8, 2));      // long paths push the buttons down
        saveRow.setOpaque(false);
        saveRow.add(Widgets.muted("Saved to"));
        saveRow.add(savePath);
        saveRow.add(Widgets.button("Change", Widgets.Kind.GHOST, () -> {
            java.io.File dir = Pickers.folder(app.frame, "Choose where downloads are saved", app.settings.dir("downloadsDir").toFile());
            if (dir != null) {
                app.settings.set("downloadsDir", dir.getAbsolutePath());
                refreshList();
            }
        }));
        saveRow.add(Widgets.button("Open", Widgets.Kind.GHOST, () -> App.open(app.settings.dir("downloadsDir"))));
        saveRow.setAlignmentX(0f);
        leftBox.add(saveRow);
        leftBox.add(Widgets.vgap(14));
        layout.add(leftBox, 0, 0);

        Widgets.Round list = new Widgets.Round(Theme.SURFACE, Theme.BORDER, 18);
        list.setLayout(new BorderLayout());
        list.setBorder(BorderFactory.createEmptyBorder(14, 6, 10, 6));
        JLabel h = Widgets.heading("Downloaded files");
        h.setBorder(BorderFactory.createEmptyBorder(0, 12, 8, 0));
        list.add(h, BorderLayout.NORTH);
        Widgets.styleTable(table);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setPreferredWidth(260);
        table.getColumnModel().getColumn(1).setMinWidth(80);
        table.getColumnModel().getColumn(1).setMaxWidth(110);
        table.getColumnModel().getColumn(2).setMinWidth(140);
        table.getColumnModel().getColumn(2).setMaxWidth(170);
        JScrollPane sp = new JScrollPane(table);
        sp.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.LINE));
        sp.getViewport().setBackground(Theme.SURFACE);
        sp.setPreferredSize(new Dimension(100, 240));
        list.add(sp, BorderLayout.CENTER);
        JPanel foot = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
        foot.setOpaque(false);
        foot.add(Widgets.button("Separate this file", Widgets.Kind.PRIMARY, this::sendToSeparate));
        foot.add(Widgets.button("Open", Widgets.Kind.SECONDARY, () -> withSelected(false)));
        foot.add(Widgets.button("Show in folder", Widgets.Kind.GHOST, () -> withSelected(true)));
        list.add(foot, BorderLayout.SOUTH);
        list.setAlignmentX(0f);
        layout.add(list, 1, 1);

        JScrollPane scroll = new JScrollPane(col, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setOpaque(false);
        scroll.setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        add(scroll, BorderLayout.CENTER);

        app.onSetupChanged(this::refreshNote);
        refreshRoute();
        refreshList();
    }

    private static void pill(JTextField field, String placeholder) {
        field.putClientProperty("JTextField.placeholderText", placeholder);
        Theme.onChange(field, () -> field.putClientProperty("FlatLaf.style", "arc:999;margin:8,16,8,16;borderWidth:1;focusWidth:0;borderColor:"
                + Theme.hex(Theme.BORDER) + ";focusedBorderColor:" + Theme.hex(Theme.TEXT)));
    }

    // ================================================================== route
    private void buildRoute(JPanel card) {
        card.add(Widgets.left(Widgets.muted("Download through")));
        card.add(Widgets.vgap(6));
        route = new Widgets.Segmented(new String[][]{{DIRECT, "My connection"}, {PROXY, "Proxy"}, {COBALT, "Cobalt server"}},
                app.settings.get("dlRoute", DIRECT), this::chooseRoute);
        JPanel routeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));      // keeps the switch its own width
        routeRow.setOpaque(false);
        routeRow.add(route);
        routeRow.setAlignmentX(0f);
        card.add(routeRow);
        card.add(Widgets.vgap(8));

        pill(server, "");
        server.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        server.setAlignmentX(0f);
        routeBox.add(server);
        pill(apiKey, "API key - only if the server's owner gave you one");
        keyRow.setOpaque(false);
        keyRow.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));
        keyRow.add(apiKey);
        keyRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 52));
        keyRow.setAlignmentX(0f);
        routeBox.add(keyRow);
        cobaltLinks.setOpaque(false);
        cobaltLinks.add(Widgets.button("Find community servers", Widgets.Kind.GHOST, () -> browse(app, COBALT_LIST)));
        cobaltLinks.add(Widgets.button("Run your own", Widgets.Kind.GHOST, () -> browse(app, COBALT_GUIDE)));
        cobaltLinks.setAlignmentX(0f);
        routeBox.add(cobaltLinks);
        routeBox.add(Widgets.vgap(4));
        routeBox.add(Widgets.left(routeHint));
        routeBox.add(Widgets.vgap(10));
        routeBox.setAlignmentX(0f);
        card.add(routeBox);
        card.add(Widgets.vgap(6));
    }

    private String currentRoute() {
        String r = app.settings.get("dlRoute", DIRECT);
        return r.equals(PROXY) || r.equals(COBALT) ? r : DIRECT;
    }

    /** Switches the download route, asking once per session before a third-party one is used. */
    private void chooseRoute(String r) {
        saveServer();                                       // keep what was typed for the route we are leaving
        if (!r.equals(DIRECT) && !trusted.contains(r)) {
            String saved = app.settings.get(r + "Server", "").trim();
            if (!Dialogs.trustThirdParty(app, r.equals(COBALT), saved.isEmpty() ? "The address you enter" : saved)) {
                route.select(currentRoute());
                return;
            }
            trusted.add(r);
        }
        app.settings.set("dlRoute", r);
        refreshRoute();
    }

    private void saveServer() {
        String r = currentRoute();
        if (r.equals(DIRECT) || !routeBox.isVisible()) return;
        app.settings.set(r + "Server", server.getText().trim());
        if (r.equals(COBALT)) app.settings.set("cobaltKey", new String(apiKey.getPassword()).trim());
    }

    private void refreshRoute() {
        String r = currentRoute();
        routeBox.setVisible(!r.equals(DIRECT));
        if (!r.equals(DIRECT)) {
            boolean cobalt = r.equals(COBALT);
            server.putClientProperty("JTextField.placeholderText", cobalt
                    ? "Server API address, for example https://cobalt-api.example.org"
                    : "Proxy address, for example http://host:8080 or socks5://host:1080");
            server.setText(app.settings.get(r + "Server", ""));
            apiKey.setText(app.settings.get("cobaltKey", ""));
            keyRow.setVisible(cobalt);
            cobaltLinks.setVisible(cobalt);
            routeHint.setText("<html><body style='width:420px'>" + (cobalt
                    ? "The server fetches the video, so the site sees the server instead of you."
                    : "Downloads leave through this proxy instead of your own address.")
                    + " It is a third party: trusting it is up to you, not this app.</body></html>");
            server.repaint();
        }
        refreshNote();
        revalidate();
        repaint();
    }

    /** Opens a web page in the user's browser; if that is impossible the address is copied instead. */
    static void browse(App app, String address) {
        try {
            if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                java.awt.Desktop.getDesktop().browse(URI.create(address));
            } else if (!App.systemOpen(address)) {
                throw new java.io.IOException("no browser");
            }
        } catch (Exception e) {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(address), null);
            app.toast("Could not open a browser. The address was copied.", App.Toast.WARN);
        }
    }

    /** The route as the engine wants it, or null (with a message) when the user still has something to do. */
    private Map<String, Object> routeRequest() {
        String r = currentRoute();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("route", r);
        if (r.equals(DIRECT)) return m;
        saveServer();
        String address = server.getText().trim();
        if (address.isEmpty()) {
            app.toast(r.equals(COBALT) ? "Enter the address of a cobalt server." : "Enter the address of your proxy.", App.Toast.WARN);
            server.requestFocusInWindow();
            return null;
        }
        if (!address.contains("://")) address = (r.equals(COBALT) ? "https://" : "http://") + address;
        if (!address.matches(r.equals(COBALT) ? "(?i)^https?://[^\\s]+" : "(?i)^(https?|socks4a?|socks5h?)://[^\\s]+")) {
            app.toast("That server address does not look right.", App.Toast.WARN);
            return null;
        }
        if (!trusted.contains(r)) {                         // the route was remembered from last time
            if (!Dialogs.trustThirdParty(app, r.equals(COBALT), address)) return null;
            trusted.add(r);
        }
        m.put("server", address);
        if (r.equals(COBALT)) m.put("key", new String(apiKey.getPassword()).trim());
        return m;
    }

    // ================================================================== state
    private void refreshNote() {
        Map<String, Object> s = app.setup();
        boolean missing = !app.isChecking() && (!app.isPythonFound() || s == null || !Json.bool(s.get("yt_dlp"), false));
        if (missing) {
            note.setForeground(Theme.WARN);
            note.setText(currentRoute().equals(COBALT) ? "Playlists need the yt-dlp package. See the Guide tab, 'One-time setup'."
                    : "Downloading needs the yt-dlp package (and FFmpeg). See the Guide tab, 'One-time setup'.");
        } else {
            note.setForeground(Theme.MUTED);
            note.setText(" ");
        }
    }

    public boolean isBusy() {
        return busy;
    }

    public void refreshList() {
        Path dir = app.settings.dir("downloadsDir");
        String p = dir.toString();
        savePath.setText(p.length() > 70 ? p.substring(0, 28) + " ... " + p.substring(p.length() - 36) : p);
        savePath.setToolTipText(p);
        files.clear();
        try (Stream<Path> s = Files.list(dir)) {
            files.addAll(s.filter(Files::isRegularFile)
                    .filter(f -> {
                        String n = f.getFileName().toString().toLowerCase();
                        return !n.endsWith(".part") && !n.endsWith(".ytdl") && !n.startsWith(".");
                    })
                    .sorted(Comparator.comparingLong((Path f) -> f.toFile().lastModified()).reversed())
                    .collect(Collectors.toList()));
        } catch (IOException ignored) {
        }
        model.fireTableDataChanged();
    }

    private void paste() {
        try {
            Object t = Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            if (t != null) url.setText(t.toString().trim());
        } catch (Exception ignored) {
        }
    }

    private void setBusy(boolean b) {
        busy = b;
        goBtn.setEnabled(!b);
        cancelBtn.setVisible(b);
        cancelBtn.setEnabled(true);
        url.setEnabled(!b);
        server.setEnabled(!b);
        apiKey.setEnabled(!b);
        for (Component c : kind.getComponents()) c.setEnabled(!b);
        for (Component c : route.getComponents()) c.setEnabled(!b);
        for (Component c : then.getComponents()) c.setEnabled(!b);
    }

    private void say(Color color, String message) {
        stage.setForeground(color);
        String m = message.length() > 260 ? message.substring(0, 260) + "..." : message;
        stage.setText("<html><body style='width:430px'>" + Dialogs.escape(m) + "</body></html>");
    }

    private String thenMode() {
        return app.settings.get("dlThen", Dialogs.Choice.ONLY);
    }

    private void refreshThen() {
        String m = thenMode();
        thenHint.setText(m.equals(Dialogs.Choice.EACH) ? "Download a file, separate it, then download the next one."
                : m.equals(Dialogs.Choice.NOW) ? "Keep downloading while the finished files are separated."
                : m.equals(Dialogs.Choice.ALL) ? "Download every file first, then separate them all."
                : "Files are only saved; separate them when you like.");
        thenHint.setToolTipText(m.equals(Dialogs.Choice.ONLY) ? null : "Uses the model and stems chosen on the Separate tab.");
    }

    // ================================================================== starting
    private static boolean namesPlaylist(String link) {
        return link.matches("(?i).*([?&]list=|/playlists?[/?]|/sets/|/album/|/channel/|youtube\\.com/(@|c/|user/)).*");
    }

    /** True for a link that names one video, even if it also mentions a playlist (YouTube's watch?v=...&list=...). */
    private static boolean namesVideo(String link) {
        return link.matches("(?i).*([?&]v=|youtu\\.be/|/shorts/).*");
    }

    /** The Download button: checks the link, then downloads one video or first asks the engine for the playlist. */
    private void start() {
        if (busy) return;
        String link = url.getText().trim();
        if (link.isEmpty()) {
            app.toast("Paste a link first.", App.Toast.WARN);
            return;
        }
        String[] links = link.split("\\s+");
        boolean several = links.length > 1;
        for (String l : links) several &= l.matches("(?i)^https?://.+");
        if (!link.matches("(?i)^https?://.+") || (links.length > 1 && !several)) {
            app.toast("That does not look like a web link (it should start with http).", App.Toast.WARN);
            return;
        }
        if (app.engine.python() == null) {
            app.toast("Python was not found - see the Guide tab.", App.Toast.BAD);
            return;
        }
        Map<String, Object> via = routeRequest();
        if (via == null) return;
        cancelled = false;
        bar.setValue(0);
        boolean playlist = !several && namesPlaylist(link);
        if (!playlist && !thenMode().equals(Dialogs.Choice.ONLY)) {      // say now, not after a long download
            String why = app.separate.whyNot("video".equals(app.settings.get("dlKind", "audio")));
            if (why != null) {
                app.toast("Cannot separate yet: " + why + " Or choose 'Not now'.", App.Toast.WARN);
                return;
            }
        }
        if (several) {
            List<Dialogs.Entry> entries = new ArrayList<>();
            for (String l : links) entries.add(new Dialogs.Entry(l, l, -1));
            runQueue(entries, thenMode(), true);
        } else if (playlist) {
            listPlaylist(link, via);
        } else {
            single(link);
        }
    }

    /** Downloads one link and separates it when "After downloading" says so. */
    private void single(String link) {
        if (!thenMode().equals(Dialogs.Choice.ONLY)
                && app.separate.whyNot("video".equals(app.settings.get("dlKind", "audio"))) == null) {
            runQueue(List.of(new Dialogs.Entry(link, link, -1)), Dialogs.Choice.EACH, false);
            return;
        }
        setBusy(true);
        say(Theme.MUTED, "Starting...");
        downloadOne(link, false, f -> bar.setValue((int) (f * 1000)), "", r -> {
            setBusy(false);
            if (r.path != null) {
                bar.setValue(1000);
                say(Theme.GOOD, "Saved: " + r.path.getFileName());
                app.toast("Download finished.", App.Toast.GOOD);
                url.setText("");
            } else {
                bar.setValue(0);
                if (r.cancelled) say(Theme.MUTED, "Cancelled");
                else say(Theme.BAD, r.error + hint(r));
            }
        });
    }

    /** Extra advice for a download the site refused. */
    private String hint(Result r) {
        if (!r.blocked) return "";
        return currentRoute().equals(DIRECT)
                ? " - The site seems to be blocking your address. Try later, or choose another route under 'Download through'."
                : " - The site seems to be blocking this server. Try later or use another one.";
    }

    /** Runs one download; {@code done} is called exactly once. */
    private void downloadOne(String link, boolean inPlaylist, Consumer<Double> progress, String prefix, Consumer<Result> done) {
        Map<String, Object> request = routeRequest();
        Result result = new Result();
        if (request == null) {
            result.cancelled = true;
            done.accept(result);
            return;
        }
        request.put("url", link);
        request.put("video", "video".equals(app.settings.get("dlKind", "audio")));
        request.put("outDir", app.settings.dir("downloadsDir").toString());
        request.put("inPlaylist", inPlaylist);
        try {
            run = app.engine.download(request, new Engine.Listener() {
                @Override
                public void event(Map<String, Object> ev) {
                    switch (Json.str(ev.get("event"), "")) {
                        case "dl_progress":
                            progress.accept(Json.num(ev.get("fraction"), 0));
                            say(Theme.MUTED, prefix + Json.str(ev.get("stage"), ""));
                            break;
                        case "dl_done":
                            result.path = Path.of(Json.str(ev.get("path"), ""));
                            break;
                        case "dl_error":
                            result.error = Json.str(ev.get("message"), "Download failed.");
                            result.blocked = Json.bool(ev.get("blocked"), false);
                            app.log("Download failed: " + result.error);
                            break;
                        case "dl_cancelled":
                            result.cancelled = true;
                            break;
                        default:
                    }
                }

                @Override
                public void finished(int exit) {
                    run = null;
                    if (result.path == null && result.error == null && !result.cancelled) {
                        if (cancelled) result.cancelled = true;
                        else result.error = "The downloader stopped unexpectedly. See Settings > Log. (Is yt-dlp installed?)";
                    }
                    refreshList();
                    done.accept(result);
                }
            });
        } catch (IOException e) {
            result.error = "Could not start the downloader: " + e.getMessage();
            done.accept(result);
        }
    }

    // ================================================================== playlists
    private void listPlaylist(String link, Map<String, Object> request) {
        setBusy(true);
        bar.setIndeterminate(true);
        say(Theme.MUTED, "Reading the playlist...");
        request.put("url", link);
        Map<String, Object> answer = new LinkedHashMap<>();
        try {
            run = app.engine.playlist(request, new Engine.Listener() {
                @Override
                public void event(Map<String, Object> ev) {
                    answer.putAll(ev);
                }

                @Override
                public void finished(int exit) {
                    run = null;
                    bar.setIndeterminate(false);
                    setBusy(false);
                    listed(link, answer);
                }
            });
        } catch (IOException e) {
            bar.setIndeterminate(false);
            setBusy(false);
            say(Theme.BAD, "Could not start the downloader: " + e.getMessage());
        }
    }

    /** The engine listed a playlist: lets the user pick entries and how to process them, then starts. */
    private void listed(String link, Map<String, Object> answer) {
        if (cancelled) {
            say(Theme.MUTED, "Cancelled");
            return;
        }
        List<Dialogs.Entry> entries = new ArrayList<>();
        if (answer.get("items") != null) {
            for (Object o : Json.list(answer.get("items"))) {
                Map<String, Object> m = Json.obj(o);
                entries.add(new Dialogs.Entry(Json.str(m.get("url"), ""), Json.str(m.get("title"), ""),
                        Json.num(m.get("duration"), -1)));
            }
        }
        boolean isList = Json.bool(answer.get("playlist"), false);
        if (entries.isEmpty()) {
            String why = Json.str(answer.get("message"), "The playlist is empty or private.");
            app.log("Playlist: " + why);
            if (namesVideo(link) || (answer.get("items") != null && !isList)) {     // there is still one video to get
                if (!isList && answer.get("items") == null) app.toast("Could not read the playlist - downloading just this video.", App.Toast.WARN);
                single(link);
            } else {
                say(Theme.BAD, why);
            }
            return;
        }
        boolean video = "video".equals(app.settings.get("dlKind", "audio"));
        Dialogs.Choice choice = Dialogs.playlist(app, Json.str(answer.get("title"), "Playlist"), entries,
                namesVideo(link), app.separate.whyNot(video), app.separate.settingsSummary());
        if (choice == null) say(Theme.MUTED, "Cancelled");
        else if (choice.mode.equals(Dialogs.Choice.SINGLE)) single(link);
        else {
            then.select(thenMode());                        // the box remembers what was picked in it
            refreshThen();
            runQueue(choice.entries, choice.mode, true);
        }
    }

    /** Starts working through several downloads (or one that is to be separated) in the chosen mode. */
    private void runQueue(List<Dialogs.Entry> entries, String how, boolean several) {
        queue = entries;
        mode = how;
        severalFiles = several;
        runNumber++;
        got.clear();
        waiting.clear();
        inSeparator = allDownloaded = false;
        index = failed = failedInRow = separated = notSeparated = 0;
        stopReason = null;
        separating = false;
        cancelled = false;
        setBusy(true);
        bar.setValue(0);
        app.log("Downloading " + queue.size() + " file(s), mode " + mode);
        next();
    }

    /** "Video 3 of 12 - ", for status lines. */
    private String position() {
        if (!severalFiles) return "";
        return "Video " + Math.min(index + 1, queue.size()) + " of " + queue.size() + " - ";
    }

    /**
     * The playlist loop: downloads the next entry, separates it if the mode says so, then calls itself again.
     * Stops when the list is done, cancelled, or too many downloads in a row failed.
     */
    private void next() {
        if (queue == null) return;
        if (cancelled) {
            finishPlaylist();
            return;
        }
        if (index >= queue.size() || stopReason != null) {
            if (mode.equals(Dialogs.Choice.NOW)) {
                allDownloaded = true;
                if (!inSeparator && waiting.isEmpty()) {
                    finishPlaylist();
                } else {
                    bar.setIndeterminate(true);
                    say(Theme.MUTED, "Downloads done - separating the rest. The Separate tab shows the details.");
                    feed();
                }
            } else if (mode.equals(Dialogs.Choice.ALL) && !got.isEmpty() && !separating) {
                separating = true;
                separate(new ArrayList<>(got), this::finishPlaylist);
            } else {
                finishPlaylist();
            }
            return;
        }
        say(Theme.MUTED, position() + "starting...");
        int n = queue.size();
        downloadOne(queue.get(index).url, severalFiles, f -> bar.setValue((int) ((index + f * 0.9) / n * 1000)), position(), r -> {
            if (r.cancelled) {
                cancelled = true;
                finishPlaylist();
                return;
            }
            if (r.path == null) {
                failed++;
                failedInRow++;
                say(Theme.BAD, position() + r.error);
                if (!severalFiles) stopReason = r.error + hint(r);
                if (r.blocked || failedInRow >= 3) {        // carrying on would only make a block worse
                    stopReason = r.error + hint(r);
                }
                index++;
                waitThenNext();
                return;
            }
            failedInRow = 0;
            got.add(r.path.toFile());
            if (mode.equals(Dialogs.Choice.EACH)) {
                separate(List.of(r.path.toFile()), () -> {
                    index++;
                    waitThenNext();
                });
            } else if (mode.equals(Dialogs.Choice.NOW)) {
                waiting.add(r.path.toFile());
                feed();
                index++;
                waitThenNext();
            } else {
                index++;
                waitThenNext();
            }
        });
    }

    /** A short rest between videos: sites are quicker to block a rapid stream of requests. */
    private void waitThenNext() {
        if (index >= queue.size() || stopReason != null || cancelled) {
            next();
            return;
        }
        say(Theme.MUTED, position() + "short pause before the next download...");
        later(4000, this::next);
    }

    /** Runs {@code then} after {@code millis} without blocking the window (cancelling stops it). */
    private void later(int millis, Runnable then) {
        pause = new Timer(millis, e -> {
            pause = null;
            then.run();
        });
        pause.setRepeats(false);
        pause.start();
    }

    /**
     * Side by side: gives the Separate tab whatever has been downloaded since its last batch. Downloads carry on
     * meanwhile; the run ends when both are through.
     */
    private void feed() {
        if (queue == null || inSeparator || waiting.isEmpty() || cancelled) return;
        int mine = runNumber;
        if (app.separate.isBusy()) {                        // the user's own run: look again shortly
            Timer again = new Timer(2000, e -> {
                if (mine == runNumber) feed();
            });
            again.setRepeats(false);
            again.start();
            return;
        }
        List<File> batch = new ArrayList<>(waiting);
        waiting.clear();
        inSeparator = true;
        boolean started = app.separate.separateNow(batch, separated + notSeparated > 0, outcome -> {
            if (mine != runNumber || queue == null) return;
            inSeparator = false;
            separated += outcome.done;
            notSeparated += outcome.failed;
            if (outcome.cancelled) stopAll();
            else if (allDownloaded && waiting.isEmpty()) finishPlaylist();
            else feed();
        });
        if (!started) {
            inSeparator = false;
            String why = app.separate.whyNot("video".equals(app.settings.get("dlKind", "audio")));
            stopReason = "Could not start separating. " + (why == null ? "See the Separate tab." : why);
            if (allDownloaded) finishPlaylist();            // otherwise the download loop ends the run
        }
    }

    /** Stops the downloading part and ends the run. */
    private void stopAll() {
        cancelled = true;
        if (pause != null) {                               // resting between videos or waiting for the Separate tab
            pause.stop();
            pause = null;
            finishPlaylist();
        } else if (run != null) {
            run.cancel();                                  // its answer ends the run
        } else {
            finishPlaylist();
        }
    }

    /** Hands files to the Separate tab and calls {@code then} once it is done (waits if it is busy). */
    private void separate(List<File> what, Runnable then) {
        if (app.separate.isBusy()) {
            say(Theme.MUTED, "Waiting for the Separate tab to finish its current run...");
            later(2000, () -> separate(what, then));
            return;
        }
        say(Theme.MUTED, (severalFiles && mode.equals(Dialogs.Choice.EACH) ? position() + "separating"
                : "Separating " + what.size() + " file(s)") + " - the Separate tab shows the details");
        if (mode.equals(Dialogs.Choice.ALL)) bar.setIndeterminate(true);
        int mine = runNumber;
        inSeparator = true;
        boolean started = app.separate.separateNow(what, separated + notSeparated > 0, outcome -> {
            if (mine != runNumber || queue == null) return;
            inSeparator = false;
            bar.setIndeterminate(false);
            separated += outcome.done;
            notSeparated += outcome.failed;
            if (outcome.cancelled) {
                cancelled = true;
                finishPlaylist();
            } else {
                then.run();
            }
        });
        if (!started) {
            inSeparator = false;
            bar.setIndeterminate(false);
            String why = app.separate.whyNot("video".equals(app.settings.get("dlKind", "audio")));
            stopReason = "Could not start separating. " + (why == null ? "See the Separate tab." : why);
            finishPlaylist();
        }
    }

    /** Writes the summary line of a finished or stopped playlist and resets the page. */
    private void finishPlaylist() {
        if (queue == null) return;
        int total = queue.size();
        StringBuilder s = new StringBuilder(cancelled ? "Stopped. " : "Finished. ");
        s.append(got.size()).append(" of ").append(total).append(" downloaded");
        if (!mode.equals(Dialogs.Choice.ONLY)) s.append(", ").append(separated).append(" separated");
        if (failed > 0) s.append(", ").append(failed).append(" failed to download");
        if (notSeparated > 0 && !cancelled) s.append(", ").append(notSeparated).append(" failed to separate");
        s.append('.');
        if (stopReason != null) s.append(' ').append(stopReason);
        if (!severalFiles && got.isEmpty() && stopReason != null) s = new StringBuilder(stopReason);
        boolean clean = !cancelled && stopReason == null && failed == 0 && notSeparated == 0;
        queue = null;
        setBusy(false);
        bar.setIndeterminate(false);
        bar.setValue(clean ? 1000 : 0);
        say(clean ? Theme.GOOD : cancelled ? Theme.MUTED : Theme.BAD, s.toString());
        app.log(s.toString());
        if (clean) {
            url.setText("");
            app.toast(s.toString(), App.Toast.GOOD);
            Fx.celebrate(app.frame);
        } else if (!cancelled) {
            app.toast(s.toString(), App.Toast.WARN);
        }
        refreshList();
    }

    private void cancel() {
        cancelled = true;
        cancelBtn.setEnabled(false);
        say(Theme.MUTED, "Cancelling...");
        boolean separatingOurs = inSeparator;
        if (separatingOurs) app.separate.cancel();
        if (queue == null) {                               // a plain download or the reading of a playlist
            if (run != null) run.cancel();
        } else if (pause != null || run != null || !separatingOurs) {
            stopAll();
        }                                                  // else the Separate tab's answer ends the run
    }

    // ================================================================== the list of files
    private Path selected() {
        int r = table.getSelectedRow();
        if (r < 0 && !files.isEmpty()) r = 0;
        return r < 0 ? null : files.get(table.convertRowIndexToModel(r));
    }

    private void withSelected(boolean reveal) {
        Path p = selected();
        if (p == null) return;
        if (reveal) App.reveal(p); else App.open(p);
    }

    private void sendToSeparate() {
        Path p = selected();
        if (p == null) {
            app.toast("There is no downloaded file yet.", App.Toast.WARN);
            return;
        }
        app.showPage("separate");
        app.separate.addFiles(List.of(p.toFile()));
    }

    private static final class Column extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 200; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }
}
