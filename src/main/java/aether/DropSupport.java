package aether;

import java.awt.Component;
import java.awt.Container;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetDragEvent;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.dnd.DropTargetEvent;
import java.awt.dnd.DropTargetListener;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/**
 * Drag & drop of files from the file manager onto the window.
 *
 * A DropTarget is installed on every component of the window, because components that already own a
 * drop target (tables, text fields) would otherwise swallow the drop. Works with the Windows/macOS
 * file-list flavor and with the text/uri-list flavor used by many Linux file managers.
 */
public final class DropSupport {
    public interface Handler {
        void filesDropped(List<File> files);

        void dragActive(boolean active);
    }

    private static final DataFlavor URI_LIST = uriList();

    private DropSupport() {}

    /** The "text/uri-list" flavour Linux file managers use for drops, or null if Java cannot make it. */
    private static DataFlavor uriList() {
        try {
            return new DataFlavor("text/uri-list;class=java.lang.String");
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    /** Installs the drop target on {@code root} and everything inside it. */
    public static void install(Component root, Handler handler) {
        DropTargetListener listener = new Listener(handler);
        apply(root, listener);
    }

    /** Puts the drop target on {@code c} and, recursively, on everything inside it. */
    private static void apply(Component c, DropTargetListener l) {
        if (c instanceof javax.swing.JComponent) {
            javax.swing.JComponent jc = (javax.swing.JComponent) c;
            if (jc.getClientProperty("aether.drop") != null) return;   // already wired (e.g. a card moved to another column)
            jc.putClientProperty("aether.drop", Boolean.TRUE);
        }
        c.setDropTarget(new DropTarget(c, DnDConstants.ACTION_COPY | DnDConstants.ACTION_MOVE | DnDConstants.ACTION_LINK, l, true));
        if (c instanceof Container) {
            Container container = (Container) c;
            // components added later (stem chips, table rows, dialogs' content...) get the drop target too
            container.addContainerListener(new java.awt.event.ContainerAdapter() {
                @Override
                public void componentAdded(java.awt.event.ContainerEvent e) {
                    apply(e.getChild(), l);
                }
            });
            for (Component child : container.getComponents()) apply(child, l);
        }
    }

    // ------------------------------------------------------------------ reading the payload
    static boolean supported(Transferable t) {
        return t.isDataFlavorSupported(DataFlavor.javaFileListFlavor)
                || (URI_LIST != null && t.isDataFlavorSupported(URI_LIST))
                || t.isDataFlavorSupported(DataFlavor.stringFlavor);
    }

    /** The files in a drop, whether it arrives as a Java file list (Windows, macOS) or as file:// links (Linux). */
    @SuppressWarnings("unchecked")
    static List<File> read(Transferable t) throws IOException, UnsupportedFlavorException {
        List<File> files = new ArrayList<>();
        if (t.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
            files.addAll((List<File>) t.getTransferData(DataFlavor.javaFileListFlavor));
            return files;
        }
        String text = null;
        if (URI_LIST != null && t.isDataFlavorSupported(URI_LIST)) text = (String) t.getTransferData(URI_LIST);
        else if (t.isDataFlavorSupported(DataFlavor.stringFlavor)) text = (String) t.getTransferData(DataFlavor.stringFlavor);
        if (text != null) {
            for (String line : text.split("\\r?\\n")) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                try {
                    File f = line.startsWith("file:") ? new File(new URI(line)) : new File(line);
                    if (f.exists()) files.add(f);
                } catch (Exception ignored) {
                }
            }
        }
        return files;
    }

    private static final class Listener implements DropTargetListener {
        private final Handler handler;

        Listener(Handler handler) {
            this.handler = handler;
        }

        @Override
        public void dragEnter(DropTargetDragEvent e) {
            if (supported(e.getTransferable())) {
                e.acceptDrag(DnDConstants.ACTION_COPY);
                handler.dragActive(true);
            } else {
                e.rejectDrag();
            }
        }

        @Override
        public void dragOver(DropTargetDragEvent e) {
            if (supported(e.getTransferable())) e.acceptDrag(DnDConstants.ACTION_COPY);
            else e.rejectDrag();
        }

        @Override
        public void dropActionChanged(DropTargetDragEvent e) {
            e.acceptDrag(DnDConstants.ACTION_COPY);
        }

        @Override
        public void dragExit(DropTargetEvent e) {
            handler.dragActive(false);
        }

        @Override
        public void drop(DropTargetDropEvent e) {
            handler.dragActive(false);
            try {
                Transferable t = e.getTransferable();
                if (!supported(t)) {
                    e.rejectDrop();
                    return;
                }
                e.acceptDrop(DnDConstants.ACTION_COPY);
                List<File> files = read(t);
                e.dropComplete(!files.isEmpty());
                if (!files.isEmpty()) handler.filesDropped(files);
            } catch (Exception ex) {
                try {
                    e.dropComplete(false);
                } catch (RuntimeException ignored) {
                }
            }
        }
    }
}
