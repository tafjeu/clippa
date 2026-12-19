package com.clippa.win32;

import com.sun.jna.Native;
import com.sun.jna.Pointer;

import java.awt.Window;

/** Moves keyboard focus between windows of different programs. Window handles are Pointers. */
public final class WindowFocus {

    private WindowFocus() {
    }

    public static Pointer hwndOf(Window window) {
        return Native.getWindowPointer(window);
    }

    /**
     * Brings a window to the foreground. Windows normally only lets the foreground program do that;
     * if the plain call is refused, the input queues are attached for a moment, which lifts the lock.
     */
    public static void activate(Pointer target) {
        if (target == null) {
            return;
        }
        Win32.User32 u = Win32.User32.INSTANCE;
        if (u.SetForegroundWindow(target) && target.equals(u.GetForegroundWindow())) {
            return;
        }
        Pointer current = u.GetForegroundWindow();
        int myThread = Win32.Kernel32.INSTANCE.GetCurrentThreadId();
        int fgThread = current == null ? 0 : u.GetWindowThreadProcessId(current, null);
        if (fgThread == 0 || fgThread == myThread) {
            u.SetForegroundWindow(target);
            return;
        }
        u.AttachThreadInput(myThread, fgThread, true);
        try {
            u.SetForegroundWindow(target);
            u.BringWindowToTop(target);
        } finally {
            u.AttachThreadInput(myThread, fgThread, false);
        }
    }
}
