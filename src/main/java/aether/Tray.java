package aether;

import javax.swing.SwingUtilities;
import java.awt.AWTException;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.desktop.AppReopenedListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The app in the background: its window is put away and an icon in the system tray (Windows: beside the clock,
 * macOS: the menu bar) brings it back.
 *
 * Someone who does not see the icon will start the app again, so while the window is away the app listens on this
 * computer only (the loopback address) and a second start just shows the first one.
 */
final class Tray {
    private static final String CALL = "aether-show", ANSWER = "aether-here";

    private final App app;
    private TrayIcon icon;
    private ServerSocket listener;

    Tray(App app) {
        this.app = app;
        try {                                           // macOS: clicking the Dock icon brings the window back too
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_EVENT_REOPENED)) {
                Desktop.getDesktop().addAppEventListener((AppReopenedListener) e -> SwingUtilities.invokeLater(this::show));
            }
        } catch (RuntimeException ignored) {
        }
    }

    /** Some Linux desktops (GNOME without an extension) have no tray. */
    static boolean supported() {
        try {
            return SystemTray.isSupported();
        } catch (RuntimeException e) {
            return false;
        }
    }

    boolean hidden() {
        return icon != null;
    }

    /** Puts the window away. False when there is no tray to put it in; the window then stays as it is. */
    boolean hide() {
        if (icon != null) return true;
        if (!supported()) return false;
        try {
            SystemTray tray = SystemTray.getSystemTray();
            TrayIcon made = new TrayIcon(picture(tray.getTrayIconSize()), "Aether Audio");
            made.setImageAutoSize(true);
            made.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getButton() == MouseEvent.BUTTON1) show();
                }
            });
            made.addActionListener(e -> show());        // double click, or a press on its notification
            tray.add(made);
            icon = made;
        } catch (AWTException | RuntimeException e) {
            app.log("System tray: " + e.getMessage());
            return false;
        }
        refresh();
        listen();
        app.frame.setVisible(false);
        if (!"yes".equals(app.settings.get("trayExplained", "no"))) {
            app.settings.set("trayExplained", "yes");
            icon.displayMessage("Aether Audio is still running",
                    "Click its icon to open it again, or right-click it to quit.", TrayIcon.MessageType.INFO);
        }
        return true;
    }

    /** Brings the window back and takes the icon away. */
    void show() {
        if (icon == null) return;
        remove();
        app.frame.setVisible(true);
        app.frame.setExtendedState(app.frame.getExtendedState() & ~java.awt.Frame.ICONIFIED);
        app.frame.toFront();
        app.frame.requestFocus();
    }

    void remove() {
        if (listener != null) {
            try {
                listener.close();
            } catch (IOException ignored) {
            }
            listener = null;
            try {
                Files.deleteIfExists(portFile());
            } catch (IOException ignored) {
            }
        }
        if (icon != null) {
            SystemTray.getSystemTray().remove(icon);
            icon = null;
        }
    }

    /** The menu and the tip say what is live, so a microphone is never left on unnoticed. */
    void refresh() {
        if (icon == null) return;
        boolean mic = app.live.mic.running(), output = app.live.output.running();
        PopupMenu menu = new PopupMenu();
        menu.add(item("Open Aether Audio", this::show));
        if (app.canPlay()) menu.add(item("Play / pause", app::playPause));
        if (mic) {
            menu.add(item("Turn the microphone off", () -> {
                app.live.mic.stop();
                app.liveChanged();
            }));
        }
        if (output) {
            menu.add(item("Stop the sound output", () -> {
                app.live.output.stop();
                app.liveChanged();
            }));
        }
        menu.addSeparator();
        menu.add(item("Quit", app::quit));
        icon.setPopupMenu(menu);
        icon.setToolTip(mic ? "Aether Audio - microphone on" : "Aether Audio");
    }

    private static MenuItem item(String text, Runnable action) {
        MenuItem i = new MenuItem(text);
        i.addActionListener(e -> action.run());
        return i;
    }

    /** The logo, drawn from the closest size that is not smaller than the tray's. */
    private static Image picture(Dimension size) {
        for (BufferedImage i : App.icons()) {
            if (i.getWidth() >= size.width) return i;
        }
        return App.icons().get(0);
    }

    // ------------------------------------------------------------------ a second start
    private static Path portFile() {
        return Dirs.data().resolve("running.port");
    }

    private void listen() {
        try {
            ServerSocket server = new ServerSocket(0, 4, InetAddress.getLoopbackAddress());
            Files.write(portFile(), String.valueOf(server.getLocalPort()).getBytes(StandardCharsets.US_ASCII));
            listener = server;
            Thread t = new Thread(() -> {
                while (!server.isClosed()) {
                    try (Socket s = server.accept()) {
                        s.setSoTimeout(1000);
                        if (CALL.equals(line(s))) {
                            s.getOutputStream().write((ANSWER + "\n").getBytes(StandardCharsets.US_ASCII));
                            SwingUtilities.invokeLater(this::show);
                        }
                    } catch (IOException ignored) {     // closed, or something else knocking
                    }
                }
            }, "aether-tray");
            t.setDaemon(true);
            t.start();
        } catch (IOException e) {
            app.log("System tray: " + e.getMessage());
        }
    }

    /** Asks a copy of the app that is in the tray to show itself. True when one did, so this start can end. */
    static boolean wakeRunning() {
        try {
            if (!Files.exists(portFile())) return false;
            int port = Integer.parseInt(new String(Files.readAllBytes(portFile()), StandardCharsets.US_ASCII).trim());
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 500);
                s.setSoTimeout(1500);
                s.getOutputStream().write((CALL + "\n").getBytes(StandardCharsets.US_ASCII));
                return ANSWER.equals(line(s));
            }
        } catch (IOException | RuntimeException e) {
            return false;                               // left over from a copy that has ended
        }
    }

    private static String line(Socket s) throws IOException {
        return new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII)).readLine();
    }
}
