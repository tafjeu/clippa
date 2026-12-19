package com.clippa.clipboard;

import com.clippa.history.ClipHistory;
import com.clippa.history.ImageClip;
import com.clippa.win32.Win32;

import com.sun.jna.Pointer;
import com.sun.jna.WString;

import java.awt.image.BufferedImage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;

/**
 * Reads the clipboard when Windows reports a change ({@link com.clippa.win32.NativeEvents}) and
 * adds its text or image to the history. Reading happens on a worker thread, so the Windows
 * message loop never waits.
 * <p>
 * Text wins when both are there (Excel, for example, puts cells on the clipboard as text and as a
 * picture), unless the text is blank. An image is read from the registered "PNG" format when
 * present (browsers, Office; keeps transparency), otherwise from CF_DIB, which Windows provides for
 * any bitmap (PrintScreen, Snipping Tool, Paint, ...).
 */
public final class ClipboardWatcher {

    private static final int MAX_ATTEMPTS = 10;
    private static final long RETRY_MS = 50;
    /** Images larger than this (raw clipboard bytes) are not kept. */
    private static final long MAX_IMAGE_BYTES = 256L * 1024 * 1024;

    private static final int CF_PNG = Win32.User32.INSTANCE.RegisterClipboardFormatW(new WString("PNG"));

    private final ClipHistory history;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "clippa-clipboard");
        t.setDaemon(true);
        return t;
    });

    public ClipboardWatcher(ClipHistory history) {
        this.history = history;
    }

    /** Called on the Windows message thread for every WM_CLIPBOARDUPDATE. */
    public void clipboardChanged() {
        schedule(1);
    }

    private void schedule(int attempt) {
        executor.schedule(() -> {
            try {
                read(attempt);
            } catch (RuntimeException | OutOfMemoryError e) {
                System.err.println("Cannot read clipboard: " + e);
            }
        }, RETRY_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * Reads straight from the Win32 clipboard. AWT is not used here: its
     * getData/isDataFlavorAvailable converts every format on the clipboard into a DataFlavor and
     * prints noise for formats it cannot map (e.g. IntelliJ's serialized Java objects).
     */
    private void read(int attempt) {
        Win32.User32 user32 = Win32.User32.INSTANCE;

        boolean text = user32.IsClipboardFormatAvailable(Win32.CF_UNICODETEXT);
        boolean png = CF_PNG != 0 && user32.IsClipboardFormatAvailable(CF_PNG);
        boolean dib = !png && user32.IsClipboardFormatAvailable(Win32.CF_DIB);
        if (!text && !png && !dib) {
            return; // nothing Clippa keeps (files, ...)
        }
        if (!user32.OpenClipboard(null)) {
            // another clipboard listener has it open right now: try again shortly
            if (attempt < MAX_ATTEMPTS) {
                schedule(attempt + 1);
            } else {
                System.err.println("Clipboard stayed busy; change not recorded");
            }
            return;
        }
        String readText = null;
        byte[] imageBytes = null;
        try {
            if (text) {
                readText = readLocked(Win32.CF_UNICODETEXT, (p, n) -> p.getWideString(0)); // UTF-16, null-terminated
            }
            // some programs put blank text next to a picture: then the picture counts
            if ((readText == null || readText.isBlank()) && (png || dib)) {
                imageBytes = readLocked(png ? CF_PNG : Win32.CF_DIB,
                        (p, n) -> n <= 0 || n > MAX_IMAGE_BYTES ? null : p.getByteArray(0, n.intValue()));
            }
        } finally {
            user32.CloseClipboard();
        }
        // decode after closing: other programs must not wait for the clipboard while we work
        if (imageBytes != null) {
            BufferedImage image = png ? ClipboardImages.fromPng(imageBytes) : ClipboardImages.fromDib(imageBytes);
            if (image != null) {
                history.add(ImageClip.of(image));
            }
        } else {
            history.add(readText); // null or blank is ignored
        }
    }

    /** Applies reader to the locked memory (and its size) of a clipboard format; the clipboard must be open. */
    private static <T> T readLocked(int format, BiFunction<Pointer, Long, T> reader) {
        Win32.Kernel32 kernel32 = Win32.Kernel32.INSTANCE;
        Pointer handle = Win32.User32.INSTANCE.GetClipboardData(format); // owned by the clipboard
        Pointer data = handle == null ? null : kernel32.GlobalLock(handle);
        if (data == null) {
            return null;
        }
        try {
            return reader.apply(data, kernel32.GlobalSize(handle));
        } finally {
            kernel32.GlobalUnlock(handle);
        }
    }
}
