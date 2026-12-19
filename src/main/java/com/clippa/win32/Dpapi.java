package com.clippa.win32;

import com.sun.jna.Memory;
import com.sun.jna.WString;

import java.nio.charset.StandardCharsets;

/**
 * Windows DPAPI ({@code CryptProtectData}/{@code CryptUnprotectData}): encrypts bytes with a key
 * that Windows derives from the current user's logon credentials. Only the same Windows user on
 * the same machine can decrypt; Clippa never sees or stores a key.
 */
public final class Dpapi {

    /** Extra secret mixed into the key, so other programs calling DPAPI for this user can't
     *  decrypt Clippa's data by accident (it is not a real secret: it's in the jar).
     *  Keep the old "jDitto" text: changing it would make every existing history.dat unreadable. */
    private static final byte[] ENTROPY = "jDitto clipboard history v1".getBytes(StandardCharsets.UTF_8);

    private Dpapi() {
    }

    public static byte[] protect(byte[] plain) {
        Win32.DATA_BLOB out = new Win32.DATA_BLOB();
        boolean ok = Win32.Crypt32.INSTANCE.CryptProtectData(blob(plain), new WString("Clippa history"),
                blob(ENTROPY), null, null, Win32.Crypt32.CRYPTPROTECT_UI_FORBIDDEN, out);
        if (!ok) {
            throw new IllegalStateException("CryptProtectData failed");
        }
        return takeAndFree(out);
    }

    /** @throws IllegalStateException if the data was encrypted by another user/machine or is damaged */
    public static byte[] unprotect(byte[] encrypted) {
        Win32.DATA_BLOB out = new Win32.DATA_BLOB();
        boolean ok = Win32.Crypt32.INSTANCE.CryptUnprotectData(blob(encrypted), null,
                blob(ENTROPY), null, null, Win32.Crypt32.CRYPTPROTECT_UI_FORBIDDEN, out);
        if (!ok) {
            throw new IllegalStateException("CryptUnprotectData failed");
        }
        return takeAndFree(out);
    }

    private static Win32.DATA_BLOB blob(byte[] bytes) {
        Win32.DATA_BLOB b = new Win32.DATA_BLOB();
        Memory m = new Memory(Math.max(1, bytes.length)); // Memory cannot be 0 bytes
        m.write(0, bytes, 0, bytes.length);
        b.cbData = bytes.length;
        b.pbData = m;
        return b;
    }

    /** Copies the output blob into Java and frees the memory Windows allocated for it. */
    private static byte[] takeAndFree(Win32.DATA_BLOB out) {
        try {
            return out.pbData == null ? new byte[0] : out.pbData.getByteArray(0, out.cbData);
        } finally {
            if (out.pbData != null) {
                Win32.Kernel32.INSTANCE.LocalFree(out.pbData);
            }
        }
    }
}
