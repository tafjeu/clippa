package com.clippa.win32;

import com.sun.jna.Memory;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;

/** The Windows "app mode" setting (Settings &gt; Personalization &gt; Colors &gt; Choose your app mode). */
public final class SystemTheme {

    private static final WString KEY = new WString("Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize");
    private static final WString VALUE = new WString("AppsUseLightTheme");

    private SystemTheme() {
    }

    /**
     * True if apps should use the dark theme. Cheap enough to call each time a window opens, so a
     * change in Settings is picked up without restarting. Light when the value is missing (Windows
     * before 10 1809) or cannot be read.
     */
    public static boolean isDark() {
        try {
            Memory data = new Memory(4);
            IntByReference size = new IntByReference(4);
            int rc = Win32.Advapi32.INSTANCE.RegGetValueW(Win32.Advapi32.HKEY_CURRENT_USER, KEY, VALUE,
                    Win32.Advapi32.RRF_RT_REG_DWORD, null, data, size);
            return rc == Win32.Advapi32.ERROR_SUCCESS && data.getInt(0) == 0;
        } catch (RuntimeException | UnsatisfiedLinkError e) {
            return false;
        }
    }
}
