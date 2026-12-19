package com.clippa.clipboard;

import com.clippa.history.Clip;
import com.clippa.history.ImageClip;
import com.clippa.history.TextClip;
import com.clippa.win32.WindowFocus;
import com.sun.jna.Pointer;

import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;

/** Puts the chosen clip on the clipboard and returns focus to the window that was active before the popup. */
public final class Paster {

    private Paster() {
    }

    /** @param target window to give focus back to (the user pastes with Ctrl+V); null = copy only */
    public static void paste(Clip clip, Pointer target) {
        if (copy(clip)) {
            WindowFocus.activate(target);
        }
    }

    /** Sets the clipboard, retrying while another program holds it open. */
    private static boolean copy(Clip clip) {
        Transferable content;
        try {
            content = switch (clip) {
                case TextClip t -> new StringSelection(t.text());
                // AWT offers it to Windows as CF_DIB and PNG (keeps transparency where the target reads PNG)
                case ImageClip i -> new ImageSelection(i.image());
            };
        } catch (RuntimeException e) {
            System.err.println("Cannot decode image: " + e); // never log clip text
            return false;
        }
        for (int attempt = 0; attempt < 10; attempt++) {
            try {
                Toolkit.getDefaultToolkit().getSystemClipboard().setContents(content, null);
                return true;
            } catch (IllegalStateException busy) {
                try {
                    Thread.sleep(30);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
        }
        return false;
    }

    /** An image for the clipboard; AWT has no ready-made Transferable for one. */
    private record ImageSelection(Image image) implements Transferable {

        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[]{DataFlavor.imageFlavor};
        }

        @Override
        public boolean isDataFlavorSupported(DataFlavor flavor) {
            return DataFlavor.imageFlavor.equals(flavor);
        }

        @Override
        public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(flavor)) {
                throw new UnsupportedFlavorException(flavor);
            }
            return image;
        }
    }
}
