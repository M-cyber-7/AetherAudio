package aether;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/** Entry point of the jar. */
public final class Main {
    private Main() {}

    public static void main(String[] args) {
        System.setProperty("sun.java2d.uiScale.enabled", System.getProperty("sun.java2d.uiScale.enabled", "true"));
        if (System.getProperty("os.name", "").toLowerCase().contains("mac")) {
            System.setProperty("apple.awt.application.name", "Aether Audio");
            System.setProperty("apple.laf.useScreenMenuBar", "true");
        }
        try {
            Dirs.init();
            Scaling.prepare();   // must happen before any AWT class is used
        } catch (Throwable ignored) {
        }
        SwingUtilities.invokeLater(() -> {
            try {
                if (Scaling.verifyAndRestart()) return;
                Theme.install("dark".equals(new Settings().get("theme", "light")));
                new App().show();
            } catch (Throwable t) {
                t.printStackTrace();
                JOptionPane.showMessageDialog(null, "Aether Audio could not start:\n" + t, "Aether Audio", JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        });
    }
}
