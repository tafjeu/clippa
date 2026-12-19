package com.clippa;

import com.clippa.clipboard.ClipboardWatcher;
import com.clippa.history.ClipHistory;
import com.clippa.history.HistoryStore;
import com.clippa.ui.PopupWindow;
import com.clippa.ui.TrayManager;
import com.clippa.win32.NativeEvents;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.AWTException;
import java.awt.SystemTray;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;

/** Entry point: a small clipboard history manager (text and images, Windows x64). */
public final class ClippaApp {

    private static final int MAX_ITEMS = 200;
    /** Images are large (kept in memory and on disk), so fewer of them. */
    private static final int MAX_IMAGES = 30;
    private static final String HOTKEY_NAME = "Ctrl+`";
    private static final long MAX_LOG_BYTES = 1_000_000;

    /** Single-instance lock, held until the process ends: must stay reachable, GC would release it. */
    private static FileChannel lock;
    /** Problems found before {@link #redirectErrors} opened the log. */
    private static final StringBuilder STARTUP_NOTES = new StringBuilder();

    private final ClipHistory history = new ClipHistory(MAX_ITEMS, MAX_IMAGES);
    private final HistoryStore store;
    private final ClipboardWatcher watcher = new ClipboardWatcher(history);
    private TrayManager tray;

    private ClippaApp(Path dir) {
        store = new HistoryStore(dir.resolve("history.dat"));
    }

    public static void main(String[] args) {
        if (!System.getProperty("os.name", "").toLowerCase().startsWith("windows")
                || !"amd64".equals(System.getProperty("os.arch"))) {
            System.err.println("Clippa uses the Win32 API and runs on Windows x64 (64-bit Java) only.");
            System.exit(1);
        }
        Path dir = dataDir();
        try {
            Files.createDirectories(dir);
            lock = FileChannel.open(dir.resolve("clippa.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            if (lock.tryLock() == null) {
                JOptionPane.showMessageDialog(null, "Clippa is already running (see the tray icon, or press "
                        + HOTKEY_NAME + ").", "Clippa", JOptionPane.INFORMATION_MESSAGE);
                System.exit(0);
            }
        } catch (IOException e) {
            STARTUP_NOTES.append("Cannot lock ").append(dir).append(", running without the single-instance check: ")
                    .append(e).append('\n');
        }
        redirectErrors(dir);
        System.err.print(STARTUP_NOTES); // messages from before the log was open
        SwingUtilities.invokeLater(() -> {
            try {
                new ClippaApp(dir).start();
            } catch (Throwable t) { // e.g. no tray, JNA cannot load: javaw would otherwise exit without a word
                t.printStackTrace();
                JOptionPane.showMessageDialog(null, "Clippa cannot start: " + t, "Clippa", JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        });
    }

    /** {@code ~/.clippa}; the folder of the old name ({@code ~/.jditto}) is renamed to it once. */
    private static Path dataDir() {
        Path home = Path.of(System.getProperty("user.home"));
        Path dir = home.resolve(".clippa");
        Path old = home.resolve(".jditto");
        if (!Files.exists(dir) && Files.isDirectory(old)) {
            try {
                Files.move(old, dir);
            } catch (IOException e) {
                STARTUP_NOTES.append("Cannot rename ").append(old).append(" to ").append(dir).append(": ")
                        .append(e).append('\n');
                return old; // keep using the old folder rather than lose the history
            }
        }
        return dir;
    }

    /** javaw has no console: errors go to {@code clippa.log} in the data folder (one old log kept). */
    private static void redirectErrors(Path dir) {
        try {
            Path log = dir.resolve("clippa.log");
            if (Files.isRegularFile(log) && Files.size(log) > MAX_LOG_BYTES) {
                Files.move(log, dir.resolve("clippa.log.1"), StandardCopyOption.REPLACE_EXISTING);
            }
            System.setErr(new PrintStream(new FileOutputStream(log.toFile(), true), true, StandardCharsets.UTF_8));
            System.err.println("--- Clippa started " + LocalDateTime.now());
        } catch (IOException e) {
            System.err.println("Cannot open log: " + e); // keep the console
        }
    }

    private void start() throws AWTException {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // default look and feel is fine
        }
        if (!SystemTray.isSupported()) {
            throw new IllegalStateException("System tray is not supported");
        }

        history.setAll(store.load());
        history.addListener(() -> store.scheduleSave(history::snapshot));

        PopupWindow popup = new PopupWindow(history);
        tray = new TrayManager(HOTKEY_NAME,
                () -> popup.showFor(null), // from the tray: copy only, no paste target
                () -> {
                    store.forgetUnreadableImages();
                    history.clear();
                },
                this::exit);

        NativeEvents events = new NativeEvents(NativeEvents.MOD_CONTROL, NativeEvents.VK_OEM_3,
                fg -> SwingUtilities.invokeLater(() -> popup.showFor(fg)), watcher::clipboardChanged);
        if (!events.start()) {
            tray.warn(HOTKEY_NAME + " is already used by another program.\nUse the tray icon to open the history.");
        }

        Runtime.getRuntime().addShutdownHook(new Thread(() -> store.saveNow(history.snapshot())));
    }

    /** The shutdown hook saves; Windows drops the hotkey and clipboard listener with the process. */
    private void exit() {
        tray.remove();
        System.exit(0);
    }
}
