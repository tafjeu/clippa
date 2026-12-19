package com.clippa.win32;

import com.sun.jna.Pointer;
import com.sun.jna.WString;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;

/**
 * Receives Windows events without polling: the global hotkey and clipboard changes.
 * <p>
 * Both are delivered as window messages, so a dedicated thread creates an invisible
 * <em>message-only window</em> ({@code HWND_MESSAGE} parent) and runs the message loop:
 * <ul>
 *   <li>{@code RegisterHotKey(hwnd, ...)} makes Windows post {@code WM_HOTKEY} to it;</li>
 *   <li>{@code AddClipboardFormatListener(hwnd)} makes Windows send {@code WM_CLIPBOARDUPDATE}
 *       to it every time any program changes the clipboard.</li>
 * </ul>
 * The callbacks run on that thread and must return quickly.
 */
public final class NativeEvents {

    public static final int MOD_CONTROL = 0x0002;
    private static final int MOD_NOREPEAT = 0x4000;

    /** The key left of "1" on US keyboards: ` / ~ */
    public static final int VK_OEM_3 = 0xC0;

    private static final int HOTKEY_ID = 1;
    private static final WString CLASS_NAME = new WString("ClippaMessageWindow");

    private final Win32.User32 user32 = Win32.User32.INSTANCE;
    private final int modifiers;
    private final int virtualKey;
    private final Consumer<Pointer> onHotkey;
    private final Runnable onClipboardChanged;
    /** Kept in a field: JNA callbacks must stay reachable or the GC frees the native stub. */
    private final Win32.WndProc wndProc = this::windowProc;

    /**
     * @param onHotkey           the hotkey was pressed; gets the window that had focus
     * @param onClipboardChanged some program changed the clipboard
     */
    public NativeEvents(int modifiers, int virtualKey, Consumer<Pointer> onHotkey, Runnable onClipboardChanged) {
        this.modifiers = modifiers | MOD_NOREPEAT;
        this.virtualKey = virtualKey;
        this.onHotkey = onHotkey;
        this.onClipboardChanged = onClipboardChanged;
    }

    /**
     * Creates the window on a new thread and starts listening.
     *
     * @return false if the hotkey is taken by another program (clipboard monitoring still runs)
     * @throws IllegalStateException if the window or the clipboard listener cannot be created
     */
    public boolean start() {
        CompletableFuture<Boolean> started = new CompletableFuture<>();
        Thread thread = new Thread(() -> run(started), "clippa-win32");
        thread.setDaemon(true);
        thread.start();
        try {
            return started.join();
        } catch (CompletionException e) {
            throw new IllegalStateException("Cannot listen to Windows events: " + e.getCause(), e.getCause());
        }
    }

    private void run(CompletableFuture<Boolean> started) {
        try {
            listen(started);
        } catch (Throwable t) {
            if (!started.completeExceptionally(t)) {
                t.printStackTrace(); // failed after start-up
            }
        }
    }

    /** Runs the message loop until the process ends (or GetMessage fails). */
    private void listen(CompletableFuture<Boolean> started) {
        Pointer hInstance = Win32.Kernel32.INSTANCE.GetModuleHandleW(null);

        Win32.WNDCLASSEX wc = new Win32.WNDCLASSEX();
        wc.lpfnWndProc = wndProc;
        wc.hInstance = hInstance;
        wc.lpszClassName = CLASS_NAME;
        if (user32.RegisterClassExW(wc) == 0) {
            started.completeExceptionally(new IllegalStateException("RegisterClassEx failed"));
            return;
        }
        Pointer h = user32.CreateWindowExW(0, CLASS_NAME, new WString("Clippa"), 0, 0, 0, 0, 0,
                Win32.HWND_MESSAGE, null, hInstance, null);
        if (h == null) {
            user32.UnregisterClassW(CLASS_NAME, hInstance);
            started.completeExceptionally(new IllegalStateException("CreateWindowEx failed"));
            return;
        }
        boolean clipboardOk = user32.AddClipboardFormatListener(h);
        boolean hotkeyOk = clipboardOk && user32.RegisterHotKey(h, HOTKEY_ID, modifiers, virtualKey);
        try {
            if (!clipboardOk) {
                started.completeExceptionally(new IllegalStateException("AddClipboardFormatListener failed"));
                return;
            }
            started.complete(hotkeyOk);

            Win32.MSG msg = new Win32.MSG();
            // GetMessage returns 0 on WM_QUIT and -1 on error
            while (user32.GetMessageW(msg, null, 0, 0) > 0) {
                user32.DispatchMessageW(msg); // calls windowProc
            }
        } finally {
            if (hotkeyOk) {
                user32.UnregisterHotKey(h, HOTKEY_ID);
            }
            if (clipboardOk) {
                user32.RemoveClipboardFormatListener(h);
            }
            user32.DestroyWindow(h);
            user32.UnregisterClassW(CLASS_NAME, hInstance);
        }
    }

    private Pointer windowProc(Pointer h, int msg, Pointer wParam, Pointer lParam) {
        try {
            switch (msg) {
                case Win32.WM_CLIPBOARDUPDATE -> {
                    onClipboardChanged.run();
                    return null; // LRESULT 0 = handled
                }
                case Win32.WM_HOTKEY -> {
                    if (Pointer.nativeValue(wParam) == HOTKEY_ID) {
                        onHotkey.accept(user32.GetForegroundWindow());
                    }
                    return null;
                }
                default -> {
                }
            }
        } catch (Throwable t) {
            // an exception must never travel back into Windows' native code
            t.printStackTrace();
        }
        return user32.DefWindowProcW(h, msg, wParam, lParam);
    }
}
