package aether;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.text.DefaultCaret;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.StyleSheet;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.LinkedHashMap;
import java.util.Map;

/** The Guide tab: explains the app and every feature, so it can be handed to someone who has never seen it. */
public final class GuidePage extends JPanel {
    private final App app;
    private final JScrollPane scroll;
    private final JPanel col = new Column();
    private final Responsive layout = new Responsive(1080, 28);
    private int cardCount;
    private final Map<String, JComponent> anchors = new LinkedHashMap<>();
    private Wrap folderInfo;
    private JPanel setupBox;
    private String os = detectOs();
    private boolean gpu = true;
    private final Fx.Anim glide = new Fx.Anim(this, 0, 11f).epsilon(0.8f);

    public GuidePage(App app) {
        this.app = app;
        setLayout(new BorderLayout());
        setOpaque(false);
        col.setLayout(new BoxLayout(col, BoxLayout.Y_AXIS));
        col.setBorder(BorderFactory.createEmptyBorder(30, 40, 40, 40));
        col.setOpaque(false);

        Widgets.header(col, "Guide", "Guide", "Everything you need to know to use Aether Audio.");
        col.add(jumpBar());
        col.add(Widgets.vgap(20));
        col.add(layout);

        overview();
        quickStart();
        setup();
        models();
        separateTab();
        editorTab();
        playerTab();
        downloadTab();
        appearanceTab();
        settingsTab();
        liveTabs();
        troubleshooting();

        scroll = new JScrollPane(col, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setOpaque(false);
        scroll.setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(24);
        add(scroll, BorderLayout.CENTER);
        glide.onStep(() -> scroll.getViewport().setViewPosition(new Point(0, Math.round(glide.get()))));
        refresh();
    }

    /** "windows", "mac" or "linux": which setup instructions to show first. */
    private static String detectOs() {
        String n = System.getProperty("os.name", "").toLowerCase();
        if (n.contains("win")) return "windows";
        if (n.contains("mac")) return "mac";
        return "linux";
    }

    /** Called when folders change in Settings. */
    public void refresh() {
        if (folderInfo != null) {
            folderInfo.setHtml("Your models folder right now: <code>" + esc(app.settings.dir("modelsDir").toString()) + "</code>");
        }
    }

    // ================================================================== layout helpers
    private JComponent jumpBar() {
        JPanel bar = new JPanel(new Widgets.WrapLayout(FlowLayout.LEFT, 6, 6));
        bar.setOpaque(false);
        String[][] items = {{"overview", "Overview"}, {"quick", "Quick start"}, {"setup", "One-time setup"}, {"models", "Models tab"},
                {"separate", "Separate tab"}, {"editor", "Editor tab"}, {"player", "Player tab"}, {"download", "Download tab"}, {"appearance", "Appearance tab"}, {"settings", "Settings tab"}, {"live", "Live sound"}, {"help", "Troubleshooting"}};
        for (String[] it : items) {
            bar.add(Widgets.button(it[1], Widgets.Kind.SECONDARY, () -> jump(it[0])));
        }
        bar.setAlignmentX(0f);
        bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 120));
        return bar;
    }

    /** Scrolls smoothly to a section of the guide. */
    private void jump(String key) {
        JComponent c = anchors.get(key);
        if (c == null) return;
        int y = SwingUtilities.convertPoint(c.getParent(), c.getLocation(), col).y;
        int max = Math.max(0, col.getHeight() - scroll.getViewport().getHeight());
        glide.snap(scroll.getViewport().getViewPosition().y);
        glide.to(Math.min(max, Math.max(0, y - 12)));
    }

    private Widgets.Round card(String key, String title) {
        Widgets.Round r = new Widgets.Round(Theme.SURFACE, Theme.BORDER, 0);
        r.setLayout(new BoxLayout(r, BoxLayout.Y_AXIS));
        r.setBorder(BorderFactory.createEmptyBorder(20, 24, 20, 24));
        r.setAlignmentX(0f);
        r.add(Widgets.left(Widgets.heading(title)));
        r.add(Widgets.vgap(10));
        anchors.put(key, r);
        JPanel box = Widgets.column();                 // card + space below
        box.add(r);
        box.add(Widgets.vgap(18));
        // wide windows: two columns (left: overview, quick start, models, download, settings; right: setup, separate, help)
        boolean right = key.equals("setup") || key.equals("separate") || key.equals("editor") || key.equals("help");
        layout.add(box, right ? 1 : 0, cardCount++);
        return r;
    }

    private void p(JPanel card, String html) {
        Wrap w = new Wrap(html, Theme.TEXT);
        w.setAlignmentX(0f);
        card.add(w);
        card.add(Widgets.vgap(8));
    }

    private void h(JPanel card, String text) {
        card.add(Widgets.vgap(6));
        card.add(Widgets.left(Widgets.label(text, 15f, Font.BOLD, Theme.ACCENT_INK)));
        card.add(Widgets.vgap(6));
    }

    private void step(JPanel card, int n, String title, String html) {
        JPanel row = new JPanel(new BorderLayout(14, 0));
        row.setOpaque(false);
        row.add(new Badge(n), BorderLayout.WEST);
        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        JLabel t = Widgets.label(title, 15f, Font.BOLD, Theme.TEXT);
        t.setAlignmentX(0f);
        text.add(t);
        text.add(Widgets.vgap(3));
        Wrap w = new Wrap(html, Theme.MUTED);
        w.setAlignmentX(0f);
        text.add(w);
        row.add(text, BorderLayout.CENTER);
        row.setAlignmentX(0f);
        card.add(row);
        card.add(Widgets.vgap(12));
    }

    private JComponent code(String... lines) {
        Widgets.Round box = new Widgets.Round(Theme.BG, Theme.BORDER, 0);
        box.setLayout(new BorderLayout(10, 0));
        box.setBorder(BorderFactory.createEmptyBorder(8, 14, 8, 8));
        StringBuilder html = new StringBuilder();
        StringBuilder raw = new StringBuilder();
        for (String l : lines) {
            if (html.length() > 0) {
                html.append("<br>");
                raw.append('\n');
            }
            int lead = 0;
            while (lead < l.length() && l.charAt(lead) == ' ') lead++;
            html.append("<code>").append("&nbsp;".repeat(lead)).append(esc(l.substring(lead))).append("</code>");
            raw.append(l);
        }
        Wrap w = new Wrap(html.toString(), Theme.TEXT);
        w.setOpaque(false);
        box.add(w, BorderLayout.CENTER);
        JPanel b = new JPanel(new BorderLayout());
        b.setOpaque(false);
        b.add(Widgets.button("Copy", Widgets.Kind.GHOST, () -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(raw.toString()), null);
            app.toast("Copied to the clipboard.", App.Toast.GOOD);
        }), BorderLayout.NORTH);
        box.add(b, BorderLayout.EAST);
        box.setAlignmentX(0f);
        return box;
    }

    private void faq(JPanel card, String q, String a) {
        card.add(Widgets.left(Widgets.label(q, 14f, Font.BOLD, Theme.TEXT)));
        card.add(Widgets.vgap(3));
        Wrap w = new Wrap(a, Theme.MUTED);
        w.setAlignmentX(0f);
        card.add(w);
        card.add(Widgets.vgap(14));
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    // ================================================================== sections
    private void overview() {
        Widgets.Round c = card("overview", "What is Aether Audio?");
        p(c, "Aether Audio takes a song (or the sound of a video) and splits it into its separate parts - <b>vocals, drums, bass, other instruments</b> "
                + "and more - using AI models. Those parts are called <b>stems</b>. Typical uses: karaoke tracks, acapellas, instrumentals, "
                + "practice-along tracks (mute your own instrument), remixes and sampling, and cleaning up the audio of a video.");
        p(c, "Everything runs <b>on your own computer</b>. Your files are never uploaded anywhere. "
                + "(The Download tab talks to the internet, to fetch the link you give it - and if you choose a proxy or a "
                + "server there, that link goes to it. The first use of an MDX-Net or VR model also downloads a small list of "
                + "model settings from GitHub.)");
        h(c, "The tabs");
        p(c, "<ul><li><b>Separate</b> - add files, choose a model and the stems you want, press Start. This is where you will spend your time.</li>"
                + "<li><b>Editor</b> - change the sound of a video: remove it or keep it, add new audio files, or combine audio files into one.</li>"
                + "<li><b>Player</b> - the small box above the engine status: play your music and videos, including what the app has just made.</li>"
                + "<li><b>Models</b> - see the AI models you have, add new ones by drag and drop or a button, and remove the ones you do not need.</li>"
                + "<li><b>Download</b> - paste a video or playlist link (YouTube and similar), save the audio or video and separate it.</li>"
                + "<li><b>Settings</b> - shows whether the AI engine is ready, lets you choose GPU/CPU and the folders, and keeps a log for troubleshooting.</li>"
                + "<li><b>Guide</b> - this page.</li>"
                + "<li><b>Microphone</b>, <b>Voice changer</b> and <b>Sound output</b> (under the <b>Live</b> line) - your microphone and speakers, as you use them.</li></ul>");
        h(c, "Good to know before you start");
        p(c, "<ul><li>The <code>.jar</code> file is only the program window. The AI itself runs inside <b>Python</b>, so every computer needs the "
                + "<b>one-time setup</b> below (about 10 minutes, mostly waiting for downloads).</li>"
                + "<li>AI <b>models are not included</b> - they are large files with their own licences. You put the ones you want in the models folder.</li>"
                + "<li>The same file runs on Windows, macOS and Linux. It needs <b>Java 11 or newer</b> installed.</li></ul>");
    }

    private void quickStart() {
        Widgets.Round c = card("quick", "Quick start");
        step(c, 1, "Do the one-time setup", "Follow the steps in <b>One-time setup</b> below. When it is finished, the badge at the bottom-left of the window says <b>Engine ready</b>.");
        step(c, 2, "Add a model", "Open the <b>Models</b> tab and drop your model files onto it (or press <b>Add model files</b>). They are copied for you and appear in the list at once.");
        step(c, 3, "Add your files", "<b>Drag and drop</b> audio or video files anywhere onto the window - or press <b>Browse files</b>. You can add as many as you like; they run one after another.");
        step(c, 4, "Choose what you want", "Pick the model, tick the stems you want to keep (for a karaoke track press <b>Without vocals</b>), and choose WAV, FLAC or MP3.");
        step(c, 5, "Press Start separation", "A progress bar runs along the bottom. When it is done, the files are listed under <b>Results</b> - double-click one to play it.");
    }

    private void setup() {
        Widgets.Round c = card("setup", "One-time setup (per computer)");
        p(c, "You only do this once. Choose your computer type to see the exact commands. Press <b>Copy</b>, then paste them into a terminal "
                + "(Windows: <b>PowerShell</b>; macOS: <b>Terminal</b>; Linux: your terminal). The status list in <b>Settings</b> shows what is still missing.");
        JPanel pick = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        pick.setOpaque(false);
        pick.add(new Widgets.Segmented(new String[][]{{"windows", "Windows"}, {"mac", "macOS"}, {"linux", "Linux"}}, os, v -> {
            os = v;
            rebuildSetup();
        }));
        pick.add(new Widgets.Segmented(new String[][]{{"gpu", "NVIDIA graphics card"}, {"cpu", "No NVIDIA card"}}, "gpu", v -> {
            gpu = v.equals("gpu");
            rebuildSetup();
        }));
        pick.setAlignmentX(0f);
        p(c, "<b>The quick way:</b> press the button below. Aether Audio looks for what is missing, shows you the list, and "
                + "installs it after you agree. The steps further down do the same by hand.");
        c.add(Widgets.left(Widgets.button("Install automatically", Widgets.Kind.PRIMARY, () -> Installer.start(app))));
        c.add(Widgets.vgap(16));
        c.add(pick);
        c.add(Widgets.vgap(14));
        setupBox = new JPanel();
        setupBox.setOpaque(false);
        setupBox.setLayout(new BoxLayout(setupBox, BoxLayout.Y_AXIS));
        setupBox.setAlignmentX(0f);
        c.add(setupBox);
        rebuildSetup();
    }

    /** Writes the setup steps for the chosen system and GPU / CPU choice. */
    private void rebuildSetup() {
        setupBox.removeAll();
        boolean win = os.equals("windows"), mac = os.equals("mac");
        boolean cuda = gpu && !mac;
        String venvPython = win ? "& \"$HOME\\aether-venv\\Scripts\\python.exe\"" : "~/aether-venv/bin/python";

        // 1. Python
        step(setupBox, 1, "Install Python (3.10 or newer)",
                win ? "Install it from the Microsoft Store / <code>python.org</code> (tick <b>Add python.exe to PATH</b>), or run:"
                        : mac ? "Install it with Homebrew (<code>brew.sh</code>), or from <code>python.org</code>:"
                        : "Use your package manager (shown for Debian/Ubuntu - use dnf/pacman on other distributions):");
        setupBox.add(code(win ? new String[]{"winget install Python.Python.3.12"}
                : mac ? new String[]{"brew install python"}
                : new String[]{"sudo apt install python3 python3-venv python3-pip"}));
        setupBox.add(Widgets.vgap(14));

        // 2. Private environment
        step(setupBox, 2, "Create a private Python environment",
                "This keeps the AI packages separate from everything else on your computer. Aether Audio finds it automatically.");
        setupBox.add(code(win ? new String[]{"py -3 -m venv \"$HOME\\aether-venv\""}
                : new String[]{"python3 -m venv ~/aether-venv"}));
        setupBox.add(Widgets.vgap(14));

        // 3. Packages
        String torch;
        if (win) torch = cuda ? venvPython + " -m pip install torch torchaudio --index-url https://download.pytorch.org/whl/cu130"
                : venvPython + " -m pip install torch torchaudio";
        else if (mac) torch = venvPython + " -m pip install torch torchaudio";
        else torch = cuda ? venvPython + " -m pip install torch torchaudio"
                : venvPython + " -m pip install torch torchaudio --index-url https://download.pytorch.org/whl/cpu";
        String rest = venvPython + " -m pip install numpy soundfile pyyaml audioread demucs yt-dlp \"audio-separator[" + (cuda ? "gpu" : "cpu") + "]\"";
        step(setupBox, 3, "Install the AI packages",
                "Two commands - the first one is large (1-3 GB), so it takes a while. "
                        + (mac ? "Apple-silicon Macs use their graphics chip automatically." : cuda
                        ? "This version uses your NVIDIA card (update its driver first). For a GTX 10-series or older card, use "
                        + "<code>--index-url https://download.pytorch.org/whl/cu126</code> in the first command."
                        : "This version runs on the CPU only: slower, but works everywhere."));
        setupBox.add(code(torch));
        setupBox.add(Widgets.vgap(8));
        setupBox.add(code(rest));
        setupBox.add(Widgets.vgap(14));

        // 4. FFmpeg
        step(setupBox, 4, "Install FFmpeg",
                "FFmpeg reads and writes audio and video files. Close and re-open Aether Audio afterwards.");
        setupBox.add(code(win ? new String[]{"winget install Gyan.FFmpeg"}
                : mac ? new String[]{"brew install ffmpeg"}
                : new String[]{"sudo apt install ffmpeg"}));
        setupBox.add(Widgets.vgap(14));

        step(setupBox, 5, "Check it worked",
                "Open the <b>Settings</b> tab and press <b>Check again</b>. Every line should have a green dot (yt-dlp is only needed for the Download tab).");
        setupBox.revalidate();
        setupBox.repaint();
    }

    private void models() {
        Widgets.Round c = card("models", "The Models tab");
        p(c, "A <b>model</b> is the trained AI that does the splitting. Different models give different stems and different quality. "
                + "The <b>Models</b> tab shows every model Aether Audio can find, with its type, size, the stems it makes (the little coloured squares) and whether it is ready.");
        h(c, "Add a model");
        p(c, "<ul><li><b>Drag and drop</b> the model files (or the folder that holds them) onto the window - on the Models tab, or on any tab.</li>"
                + "<li>Or press <b>Add model files</b> (pick all files of a model together) or <b>Add folder</b>.</li>"
                + "<li>The files are <b>copied</b> into the models folder and the list refreshes by itself. Your originals stay where they were.</li></ul>");
        h(c, "Remove a model");
        p(c, "Select one or more rows and press <b>Remove selected</b> (or the Delete key). You are asked to confirm; the files then go to the "
                + "<b>Recycle Bin / Trash</b>, so you can still get them back. A config file shared with another model is left alone.");
        h(c, "Use a model");
        p(c, "Double-click a row or press <b>Use for separation</b>. You can also choose it in the drop-down on the Separate tab. "
                + "The row marked <b>(in use)</b> is the current one.");
        h(c, "Which files make a model?");
        p(c, "<ul>"
                + "<li><b>Demucs</b> - a <code>.yaml</code> file together with the <code>.th</code> files it lists. Usually 4 stems: vocals, drums, bass, other (some have piano and guitar).</li>"
                + "<li><b>Roformer / MDX23C</b> - a <code>.ckpt</code> file with its <code>.yaml</code> config. Very good vocal and instrumental separation.</li>"
                + "<li><b>MDX</b> - a single <code>.onnx</code> file. Two stems, such as vocals and instrumental.</li>"
                + "<li><b>VR</b> - a single <code>.pth</code> file. Two stems; good for removing echo, noise and backing vocals.</li></ul>");
        folderInfo = new Wrap("", Theme.TEXT);
        folderInfo.setAlignmentX(0f);
        c.add(folderInfo);
        c.add(Widgets.vgap(8));
        JPanel b = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        b.setOpaque(false);
        b.add(Widgets.button("Open the Models tab", Widgets.Kind.PRIMARY, () -> app.showPage("models")));
        b.add(Widgets.button("Open models folder", Widgets.Kind.SECONDARY, () -> App.open(app.settings.dir("modelsDir"))));
        b.setAlignmentX(0f);
        c.add(b);
        c.add(Widgets.vgap(12));
        p(c, "Where to get models: the <b>Get more models</b> box on the Models tab lists good ones on Hugging Face with the exact files "
                + "to take. <b>Open page</b> shows the model in your browser; download both files from its <b>Files</b> section and drop them "
                + "on the Models tab together. Download only models whose licence allows what you want to do. Some model files (for example Demucs <code>.th</code>) can run code on your computer when loaded, so only use models from authors you trust. "
                + "Models are not included with this app. A model with a red <b>Status</b> is missing a file, usually its <code>.yaml</code>: add it and the status turns green.");
    }

    private void separateTab() {
        Widgets.Round c = card("separate", "The Separate tab, step by step");
        h(c, "1. Add files");
        p(c, "<ul><li><b>Drag and drop</b> files or whole folders anywhere onto the window. The drop area lights up and its outline starts moving while you hold them over it. "
                + "Dropping while on another tab brings you back here.</li>"
                + "<li>Or press <b>Browse files</b> / <b>Add folder</b>.</li>"
                + "<li>Audio: MP3, WAV, FLAC, OGG, M4A, AAC, WMA, OPUS, AIFF. Video: MP4, MKV, AVI, MOV, WEBM, FLV, WMV, M4V.</li>"
                + "<li>Select rows and press <b>Delete</b> (or <b>Remove selected</b>) to take files out of the list. <b>Remove finished</b> clears the ones that are done.</li></ul>");
        h(c, "2. Pick a model");
        p(c, "The drop-down lists every model found. Under it you can see what kind it is and how many stems it makes. <b>Rescan</b> looks at the models folder again; "
                + "<b>Open folder</b> shows it. To add or remove models use the <b>Models</b> tab.");
        h(c, "3. Choose the stems to keep");
        p(c, "Each coloured chip is one part of the song. <b>Lit chips are what you will get</b>; click a chip to switch it on or off. Shortcuts under the chips:");
        p(c, "<ul><li><b>All</b> / <b>None</b> - everything or nothing.</li>"
                + "<li><b>Only vocals</b> - an acapella.</li>"
                + "<li><b>Without vocals</b> - an instrumental / karaoke track.</li>"
                + "<li><b>Without drums</b> / <b>Without bass</b> - a play-along track for a drummer or bassist.</li></ul>");
        p(c, "Your choice is remembered for each model. Two-stem models show names like <i>Vocals</i> and <i>Instrumental</i>.");
        h(c, "4. Choose the output");
        p(c, "<ul><li><b>Test 15 s / 30 s / 1 min</b> - try a model on a short piece from about a third of the way in. You get the stems and the untouched "
                + "piece to compare with, in a folder named after the model; the file stays in the list. Choose <b>Whole file</b> to do it properly.</li>"
                + "<li><b>Overlap</b> - how much neighbouring pieces overlap while the model works. <b>Auto</b> follows the quality setting; more is smoother at the joins and slower. VR models have no overlap.</li>"
                + "<li><b>Quality</b> - <b>Fast</b> is quickest and slightly rougher, <b>Balanced</b> is the sensible default, <b>Best</b> is slowest, uses the most memory and sounds best.</li>"
                + "<li><b>Separate files</b> - one file for every lit stem.</li>"
                + "<li><b>Combined mix</b> - the lit stems mixed back together into a single file (for example lit = drums + bass + other gives a track without vocals).</li>"
                + "<li><b>Both</b> - the single files and the mix.</li>"
                + "<li><b>WAV</b> is lossless (big files), <b>FLAC</b> is lossless and smaller, <b>MP3</b> is 320 kbps and smallest.</li>"
                + "<li><b>Save to</b> - the folder for results. <b>Open</b> shows it in your file manager.</li></ul>");
        h(c, "Working with videos");
        p(c, "When your list contains a video, a <b>Video files</b> box appears. Choose what to make from the videos:");
        p(c, "<ul><li><b>Audio files</b> - only the stems, as audio.</li>"
                + "<li><b>Video</b> - a copy of the video with new sound (the picture is copied without re-encoding; audio is AAC 320 kbps).</li>"
                + "<li><b>Video + audio files</b> - both.</li></ul>");
        p(c, "For the video, tick the <b>Tracks to put in the video</b>. The audio files have their own ticks under <b>Stems saved as audio files</b>, so you "
                + "can mix and match. Example: put only <b>vocals</b> in the video, and save <b>drums</b> and <b>bass</b> as separate audio files.");
        h(c, "5. Start, watch, cancel");
        p(c, "<b>Start separation</b> processes the files one after another. The bar at the bottom shows the file number, the stage and the percentage. "
                + "<b>Cancel</b> stops it (it can take a few seconds to react). A file that fails is marked red and the rest continue. "
                + "The first run of a model is slower because it has to load first.");
        h(c, "6. Results");
        p(c, "Results are listed under the file list. <b>Double-click</b> a row (or press Open) to play it, <b>Show in folder</b> to locate it. Files are saved like this:");
        c.add(code("<Results folder>/<song name>/<song name> (vocals).wav", "<Results folder>/<song name>/<song name> [mix drums+bass+other].wav",
                "<Results folder>/<song name>/<song name> (new audio).mp4"));
    }

    private void editorTab() {
        Widgets.Round c = card("editor", "The Editor tab");
        p(c, "A simple video sound editor. It does not use any AI model - only FFmpeg.");
        p(c, "<ul><li><b>Video</b> - press <b>Choose video</b> or drop one onto this tab.</li>"
                + "<li><b>The video's own sound</b> - <b>Remove it</b>, or <b>Keep and mix</b> it with your new tracks at the volume you set.</li>"
                + "<li><b>New audio tracks</b> - add one or more audio files; they play together. Click <b>Volume %</b> (100 = unchanged) "
                + "or <b>Starts at</b> (seconds into the video) to change them.</li>"
                + "<li><b>Sound options</b> - make the result <b>Mono</b>, <b>Reduce noise</b>, <b>Even out loudness</b>, or <b>Fade</b> it in and out. They are left out for a flipped file.</li>"
                + "<li><b>Save as</b> - the new <b>Video</b>, <b>Audio only</b> (everything mixed into one file), or both.</li></ul>");
        p(c, "The new video keeps the length of the original: sound that runs longer is cut off, and the rest is silent. "
                + "With no tracks and the sound removed you get a silent video.");
        p(c, "<b>Just combining audio:</b> leave the video empty, add the audio files and press <b>Export</b> to get one mixed file. "
                + "Tracks are layered on top of each other; to play one after another, set each <b>Starts at</b> to where the previous one ends.");
        p(c, "The editor never overwrites a file: a second export is saved as <code>name (edited) 2</code>.");

        h(c, "Flip: remove the music from a friend's copy of a video");
        p(c, "Ticking <b>Flip</b> turns a sound upside down. Played together with the original it cancels out. So if you and a friend "
                + "have the same video, you can send them just one sound file that removes its music.");
        p(c, "<b>You:</b><ol><li>On the <b>Separate</b> tab, split the video and keep the <b>music</b> (everything except vocals; "
                + "<b>Combined mix</b> gives it as one file).</li>"
                + "<li>On the <b>Editor</b> tab add that music file <b>without a video</b> and tick <b>Flip</b>.</li>"
                + "<li>Press <b>Export</b> and send the <code>(flipped)</code> file.</li></ol>");
        p(c, "<b>Your friend:</b><ol><li>On the <b>Editor</b> tab chooses the video, then adds your file. "
                + "<b>Keep and mix</b> is switched on by itself (Flip stays unticked).</li>"
                + "<li>Presses <b>Export</b>. The new video has the music cancelled.</li></ol>");
        p(c, "The app finds where your file sits in their video and how loud it is, and says what it found under <b>Results</b>. "
                + "For this it needs the AI packages from the one-time setup.");
        p(c, "<ul><li>It works best when both of you have <b>the very same video file</b>. Another upload or quality of it may "
                + "leave faint music, or not match at all.</li>"
                + "<li>It removes only what the AI recognised as music: anything it missed stays.</li>"
                + "<li>Send the file as it is (WAV or FLAC). Chat apps that convert it to MP3 or a voice message spoil the effect, "
                + "so send it as a <b>file</b>.</li></ul>");
    }

    private void playerTab() {
        Widgets.Round c = card("player", "The Player tab");
        p(c, "The small box in the menu, just above the engine status, is the player. It shows what is playing, with <b>10 seconds back</b>, "
                + "<b>play / pause</b> and <b>10 seconds forward</b>. Click the box (anywhere but a button) to open the Player tab; "
                + "go to another tab and the picture slides back into the box and keeps playing.");
        p(c, "Plays music and video. Press <b>Add files</b> or <b>Add folder</b>, or drop files onto this tab. The first one starts "
                + "by itself; double-click any line of the playlist to play it. Both buttons start in the folder where the "
                + "Separate tab saves its results. <b>Remove</b> and <b>Clear</b> only empty the list, your files are not touched.");
        p(c, "<b>Delete file</b> (or <b>Shift+Delete</b>) deletes the selected files from your computer, or the one that is loaded "
                + "when nothing is selected. It asks first: move them to the Recycle Bin / Trash, or delete them for good.");
        p(c, "<ul><li><b>Previous</b>, <b>10 seconds back</b>, <b>Play / pause</b>, <b>10 seconds forward</b>, <b>Next</b> and <b>Stop</b>.</li>"
                + "<li>Click or drag the long bar to move through the track.</li>"
                + "<li><b>Shuffle</b> plays the list in random order. <b>Repeat</b> switches between off, the whole list, and one track.</li>"
                + "<li>The speaker mutes; the short bar sets the volume.</li>"
                + "<li>The two circles switch to <b>mono</b> (the same sound in both ears), or press <b>O</b>.</li>"
                + "<li><b>Full screen</b> (or double-click the picture). The controls hide while you watch and come back when you move the mouse.</li></ul>");
        h(c, "Keyboard");
        p(c, "<ul><li><b>Space</b> - play or pause &nbsp; <b>S</b> - stop</li>"
                + "<li><b>Left / Right</b> - 10 seconds back or forward &nbsp; <b>Up / Down</b> - volume &nbsp; <b>M</b> - mute</li>"
                + "<li><b>N / P</b> - next or previous &nbsp; <b>F</b> - full screen &nbsp; <b>Esc</b> - leave full screen</li></ul>");
        p(c, "It uses FFmpeg (part of the one-time setup), so it plays nearly every format. Playing carries on while you use "
                + "other tabs. Subtitles are not shown, and large videos are shown at up to 1080p and 30 frames a second.");
    }

    private void downloadTab() {
        Widgets.Round c = card("download", "The Download tab");
        p(c, "Paste a link to a video or song page (YouTube and most other sites that yt-dlp supports), choose <b>Audio (WAV)</b> or <b>Video (MP4)</b>, "
                + "and press <b>Download</b>. The file is saved in the Downloads folder and appears in the list below, where <b>Separate this file</b> sends it to the Separate tab in one click.");
        h(c, "Separate after downloading");
        p(c, "<ul><li><b>Not now</b> - the files are only saved.</li>"
                + "<li><b>One by one</b> - download a file, separate it, then download the next.</li>"
                + "<li><b>Side by side</b> - keep downloading while the finished files are being separated.</li>"
                + "<li><b>All at the end</b> - download every file first, then separate them all.</li></ul>");
        p(c, "For several files, paste a playlist link, or several links with spaces between them.");
        h(c, "Playlists");
        p(c, "Paste a playlist link. A box lists its videos - untick the ones you do not want - and asks how to run:");
        p(c, "<ul><li><b>One at a time</b> - download a video, separate it, then download the next.</li>"
                + "<li><b>Side by side</b> - keep downloading while finished videos are separated.</li>"
                + "<li><b>Download everything first</b> - then separate the files one by one.</li>"
                + "<li><b>Only download</b> - separate later yourself.</li></ul>");
        p(c, "Separating uses the model, stems and output you have set on the <b>Separate</b> tab, so set those first. The app rests a few "
                + "seconds between videos. A video that fails is skipped; if the site starts refusing you, the playlist stops so the block does "
                + "not get worse. <b>Cancel</b> stops the whole playlist.");
        h(c, "Download through");
        p(c, "<ul><li><b>My connection</b> - the normal way: the site sees your own internet address.</li>"
                + "<li><b>Proxy</b> - the same downloader, sent through a proxy you type in (<code>http://host:port</code> or <code>socks5://host:port</code>).</li>"
                + "<li><b>Cobalt server</b> - a server running the open-source program <b>cobalt</b> fetches the video and passes it to you. Enter the "
                + "server's <b>API address</b> (not its web page) and the API key if its owner gave you one.</li></ul>");
        p(c, "<b>A proxy or a server belongs to someone else.</b> Its owner can see what you download, and whether to trust it is your "
                + "decision and your responsibility, not this app's. The app warns you before using one.");
        p(c, "No server is built in: the official cobalt server does not allow other programs to use it, and community servers come and go. "
                + "<b>Find community servers</b> opens a list of them (ask the owner whether apps may use it; many only work in their own web page). "
                + "The dependable choice is to <b>run your own</b> on a machine with a different internet address. A playlist's list of videos "
                + "is read over your own connection (or the proxy), even when a cobalt server does the downloading. The key is saved as plain text "
                + "in the app's settings file.");
        h(c, "Needed for it to work");
        p(c, "The <code>yt-dlp</code> package and FFmpeg (both are part of the one-time setup). Only download things you have the right to use. "
                + "If downloads suddenly stop working, the website probably changed - update yt-dlp (see Troubleshooting).");
    }

    private void appearanceTab() {
        Widgets.Round c = card("appearance", "The Appearance tab");
        p(c, "<ul><li><b>Mode</b> - press the picture switch to swap between <b>Dark Mode</b> and <b>Light Mode</b>; the one not in use peeks out from behind. The same switch is at the bottom of the sidebar.</li>"
                + "<li><b>Color theme</b> - Default, Brass, Forest, Ocean, Ember and Graphite, each with a light and a dark side. Press the left half of a card for light, the right half for dark.</li>"
                + "<li><b>Decoration</b> - what turns and drifts around the app: <b>Steampunk</b> gears, <b>Waves</b>, <b>Cyberpunk</b>, <b>Space</b>, or <b>Minimal</b> for none.</li>"
                + "<li><b>Animations</b> - turns all motion <b>On</b> or <b>Off</b>, including the opening page and the closing animation; motion also pauses by itself while you work in another window.</li>"
                + "<li><b>Interface size</b> - <b>Auto</b> by default: on a 2K or 4K screen the whole interface is enlarged to match. Pick 100% - 250% to set it yourself. On Windows it changes at once; on Linux the app offers to restart.</li></ul>");
        p(c, "Your choices are remembered. A change spreads over the window like a wave from where you clicked; nothing is closed, and running jobs and playback carry on.");
    }

    private void settingsTab() {
        Widgets.Round c = card("settings", "The Settings tab");
        p(c, "<ul><li><b>Status list</b> - green dot = fine, red dot = missing. <b>Check again</b> re-tests after you installed something.</li>"
                + "<li><b>Python program</b> - normally automatic. Fill it in only if you installed Python somewhere unusual.</li>"
                + "<li><b>Run on</b> - <b>Automatic</b> uses an NVIDIA or Apple graphics chip when available, otherwise the CPU. Choose <b>CPU</b> if the GPU runs out of memory.</li>"
                + "<li><b>Smart VRAM management</b> - fits the work to the free memory of the graphics card; if it runs out, it tries again with smaller pieces and at last on the processor.</li>"
                + "<li><b>The close button</b> - <b>Quits</b>, or <b>Hides to tray</b>: the window goes away and playback, jobs and the microphone carry on. "
                + "The icon beside the clock (on macOS in the menu bar; on Windows it may be under the <b>^</b> arrow) opens it again; right-click it for "
                + "<b>Quit</b>, play / pause and turning the microphone off. Starting the app again also brings it back. "
                + "A system without a tray minimizes the window instead.</li>"
                + "<li><b>Start with the computer</b> - opens Aether Audio when you sign in. Turn it off here (on Windows it is also listed in Task Manager under Startup apps).</li>"
                + "<li><b>Folders</b> - where models are read from and where results and downloads are saved. Change or open any of them.</li>"
                + "<li><b>Activity log</b> - technical messages. If something goes wrong, press <b>Copy</b> and send it to whoever helps you.</li></ul>");
        p(c, "<b>Full screen:</b> on a wide window (for example a 16:9 monitor) every tab uses the whole width and splits into two columns; on a small window it stacks in one column.");
        p(c, "The small badge at the bottom-left shows the engine state at any time. Click it to jump here (or to this guide when setup is needed).");
    }

    private void liveTabs() {
        Widgets.Round c = card("live", "Live sound");
        p(c, "The three tabs under the <b>Live</b> line work on sound as it happens. Nothing is opened until you press a Start button, "
                + "and nothing is recorded or sent anywhere. A dot beside the tab shows that it is running; it keeps running while you use other tabs.");
        h(c, "Microphone");
        p(c, "<ul><li>Choose your microphone, press <b>Start microphone</b> and watch the two bars: what comes in and what goes out.</li>"
                + "<li><b>Hear myself on</b> - plays your voice back. Use headphones, or the speakers feed back into the microphone.</li>"
                + "<li><b>Sensitivity</b> makes you louder or quieter. <b>Noise gate</b> is silent below the level you set.</li>"
                + "<li><b>Noise cancellation</b> takes out steady noise such as fans and hiss. <b>Learn my room's noise</b> makes it more exact: press it and stay quiet for two seconds.</li>"
                + "<li><b>Low cut</b> removes rumble; <b>Automatic level</b> evens out how loud you are.</li></ul>");
        h(c, "Voice changer");
        p(c, "Pick a voice (child, deep, robot, alien, radio, echo...) and talk. <b>Fine tune pitch</b> moves it up or down. "
                + "It arrives a fraction of a second after you speak.");
        h(c, "Sound output");
        p(c, "A ten-band <b>equalizer</b> with presets, loudness, left / right balance and mono. It works on the app's own Player straight away.");
        h(c, "Using them with other programs");
        p(c, "Windows, macOS and Linux do not let a program change another program's sound by itself. It needs a <b>virtual audio cable</b>, "
                + "a free extra program you install yourself (for example VB-CABLE).");
        p(c, "<ul><li><b>Your voice in calls and games:</b> set <b>Send to</b> (Microphone tab) to <b>CABLE Input</b>, and choose <b>CABLE Output</b> as the microphone in that program.</li>"
                + "<li><b>All sound you hear:</b> make <b>CABLE Input</b> the system's output; on the Sound output tab take the sound from <b>CABLE Output</b> "
                + "and play it on your speakers. Set your speakers as the output again when you stop.</li></ul>");
    }

    private void troubleshooting() {
        Widgets.Round c = card("help", "Troubleshooting");
        faq(c, "The badge says \"Setup needed\"",
                "Open Settings and press <b>Install automatically</b>. Or look for red dots, follow the matching step in "
                        + "<b>One-time setup</b>, then press <b>Check again</b>.");
        faq(c, "The automatic installation failed",
                "The installation window shows why, and the same lines are kept in <code>install.log</code> in the settings folder. "
                        + "Check the internet connection and free disk space, then press the button again: it only installs what is "
                        + "still missing.");
        faq(c, "A package says \"Failed to load\" in Settings",
                "The package is installed but something it needs is not. The line shows what is missing; for <code>audioread</code>, run the "
                        + "second command of the setup steps again, then press <b>Check again</b>.");
        faq(c, "\"Python was not found\"",
                "Install Python 3.10+ (on Windows tick <b>Add python.exe to PATH</b>), then <b>Check again</b>. If it is installed in an unusual place, put the full path of "
                        + "<code>python</code> into <b>Settings &gt; Python program</b>.");
        faq(c, "My model list is empty",
                "Open the <b>Models</b> tab and add a model (drop its files there). If you keep models somewhere else, change the <b>Models folder</b> on that tab. Press <b>Rescan</b> after copying files in by hand.");
        faq(c, "A model has a warning or cannot be selected",
                "It is usually missing its <code>.yaml</code> config (put it beside the <code>.ckpt</code>) or a <code>.th</code> file of a Demucs model.");
        faq(c, "Drag and drop does nothing",
                "Drop onto the Aether Audio window. On Windows, if the app was started \"as administrator\", Explorer cannot drop files into it - start it normally. "
                        + "On some Linux desktops (certain Wayland setups) drops are not delivered to Java programs - use <b>Browse files</b> or start the app under X11. "
                        + "Files of unsupported types are skipped with a message.");
        faq(c, "It is very slow",
                "On a CPU a song can take several minutes. Use a graphics card (NVIDIA on Windows/Linux, Apple silicon on Mac), pick <b>Fast</b> quality, or a lighter model.");
        faq(c, "Out of memory / the engine stopped unexpectedly",
                "Choose <b>Fast</b>, close other programs, or set <b>Run on: CPU</b> in Settings. Very long files need more memory. The Activity log shows the exact error.");
        faq(c, "FFmpeg was not found",
                "Install FFmpeg (step 4 of the setup) and restart Aether Audio so it sees the new PATH.");
        faq(c, "Downloads fail",
                "Check the link opens in a browser. Then update the downloader and try again:");
        c.add(code(os.equals("windows") ? "& \"$HOME\\aether-venv\\Scripts\\python.exe\" -m pip install -U yt-dlp"
                : "~/aether-venv/bin/python -m pip install -U yt-dlp"));
        c.add(Widgets.vgap(14));
        faq(c, "YouTube says to confirm you are not a bot, or \"too many requests\"",
                "It is limiting your internet address after many downloads. Wait some hours, or on the Download tab choose a different route "
                        + "under <b>Download through</b> (read the warning about third parties).");
        faq(c, "Starting the app",
                "Windows: double-click <code>Run Aether Audio.bat</code>. macOS / Linux: run <code>sh run.sh</code> in the app's folder. "
                        + "Double-clicking <code>AetherAudio.jar</code> or running <code>java -jar AetherAudio.jar</code> works everywhere (the terminal shows messages if it does not start). "
                        + "Java 11 or newer is required. On macOS, if the double-click is blocked, right-click the file and choose Open.");
        faq(c, "Starting over",
                "Settings are stored in: <code>" + esc(Dirs.data().toString()) + "</code>. Close the app and delete that folder to reset everything (your results and models are not in it).");
    }

    // ================================================================== small components
    /** Numbered circle. */
    private static final class Badge extends JComponent {
        private final int n;

        Badge(int n) {
            this.n = n;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(28, 28);
        }

        @Override
        public Dimension getMaximumSize() {
            return getPreferredSize();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setColor(Theme.ACCENT);
            g2.fillOval(0, 0, 28, 28);
            g2.setColor(Theme.INK);
            g2.setFont(Theme.font(13f, Font.BOLD));
            String s = String.valueOf(n);
            int w = g2.getFontMetrics().stringWidth(s);
            g2.drawString(s, (28 - w) / 2, 18);
            g2.dispose();
        }
    }

    /** Wrapping HTML text that takes its width from the parent. */
    static final class Wrap extends JEditorPane {
        private static final StyleSheet PLAIN = new HTMLEditorKit().getStyleSheet();     // Java's own, as it starts
        private String body = "";

        Wrap(String html, Color color) {
            ((DefaultCaret) getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
            putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
            setEditable(false);
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder());
            body = html;
            Theme.onChange(this, () -> style(color));
        }

        /** The style sheet spells the colours out, so it is made again when the theme changes. */
        private void style(Color color) {
            StyleSheet ss = new StyleSheet();
            ss.addStyleSheet(PLAIN);
            ss.addRule("body { color: " + Theme.hex(color) + "; margin: 0; }");
            ss.addRule("b { color: " + Theme.hex(Theme.TEXT) + "; }");
            ss.addRule("code { font-family: " + Theme.monoFamily() + "; color: " + Theme.hex(Theme.ACCENT_INK) + "; }");
            ss.addRule("ul { margin-top: 2px; margin-bottom: 2px; margin-left: 18px; }");
            ss.addRule("li { margin-bottom: 4px; }");
            // not kit.setStyleSheet(ss): that replaces the sheet of every HTML text in the program, and each new one
            // would then stack on all the ones before it
            HTMLEditorKit kit = new HTMLEditorKit() {
                @Override
                public StyleSheet getStyleSheet() {
                    return ss;
                }
            };
            setContentType("text/html");
            setEditorKit(kit);
            setFont(Theme.font(14f, Font.PLAIN));
            setForeground(color);
            setHtml(body);
        }

        void setHtml(String html) {
            body = html;
            setText("<html><body>" + html + "</body></html>");
        }

        @Override
        public Dimension getPreferredSize() {
            // use the width the layout last gave us; before the first layout, estimate from the parent
            int w = getWidth();
            if (w <= 0) {
                Container p = getParent();
                w = p != null && p.getWidth() > 0 ? p.getWidth() - p.getInsets().left - p.getInsets().right - 60 : 560;
            }
            setSize(Math.max(w, 100), Short.MAX_VALUE);
            Dimension d = super.getPreferredSize();
            return new Dimension(Math.max(w, 100), d.height);
        }

        @Override
        public void setBounds(int x, int y, int w, int h) {
            boolean changed = w != getWidth();
            super.setBounds(x, y, w, h);
            if (changed) SwingUtilities.invokeLater(this::revalidate);   // text height depends on width: lay out again
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }
    }

    private static final class Column extends JPanel implements Scrollable {
        @Override public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
        @Override public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 24; }
        @Override public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 240; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }
}
