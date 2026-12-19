package com.clippa.win32;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.WString;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;

/**
 * The few Win32 functions Clippa needs, declared directly on top of core JNA
 * (no jna-platform). Handles (HWND, HINSTANCE) and pointer-sized values
 * (WPARAM, LPARAM, LRESULT) are plain {@link Pointer}s; Java boolean maps to BOOL.
 */
public interface Win32 {

    int WM_HOTKEY = 0x0312;
    int WM_CLIPBOARDUPDATE = 0x031D;

    /** Clipboard format: UTF-16 text. */
    int CF_UNICODETEXT = 13;

    /** Clipboard format: device-independent bitmap (BITMAPINFO header + pixels, no file header). */
    int CF_DIB = 8;

    /** Parent for a message-only window: invisible, receives messages only. */
    Pointer HWND_MESSAGE = new Pointer(-3);

    /** Window procedure: called by Windows for every message sent to the window. */
    interface WndProc extends StdCallLibrary.StdCallCallback {
        Pointer callback(Pointer hWnd, int msg, Pointer wParam, Pointer lParam);
    }

    interface User32 extends StdCallLibrary {
        User32 INSTANCE = Native.load("user32", User32.class);

        // window + message loop
        short RegisterClassExW(WNDCLASSEX wc);

        boolean UnregisterClassW(WString className, Pointer hInstance);

        Pointer CreateWindowExW(int exStyle, WString className, WString windowName, int style,
                                int x, int y, int width, int height,
                                Pointer parent, Pointer menu, Pointer hInstance, Pointer param);

        boolean DestroyWindow(Pointer hWnd);

        Pointer DefWindowProcW(Pointer hWnd, int msg, Pointer wParam, Pointer lParam);

        int GetMessageW(MSG msg, Pointer hWnd, int msgFilterMin, int msgFilterMax);

        Pointer DispatchMessageW(MSG msg);


        // hotkey + clipboard notifications
        boolean RegisterHotKey(Pointer hWnd, int id, int fsModifiers, int vk);

        boolean UnregisterHotKey(Pointer hWnd, int id);

        boolean AddClipboardFormatListener(Pointer hWnd);

        boolean RemoveClipboardFormatListener(Pointer hWnd);

        // clipboard reading
        boolean IsClipboardFormatAvailable(int format);

        boolean OpenClipboard(Pointer hWndNewOwner);

        Pointer GetClipboardData(int format);

        boolean CloseClipboard();

        /** Id of a named clipboard format such as "PNG"; the same name always gives the same id. */
        int RegisterClipboardFormatW(WString formatName);

        // focus
        Pointer GetForegroundWindow();

        boolean SetForegroundWindow(Pointer hWnd);

        boolean BringWindowToTop(Pointer hWnd);

        int GetWindowThreadProcessId(Pointer hWnd, Pointer processId);

        boolean AttachThreadInput(int idAttach, int idAttachTo, boolean attach);
    }

    interface Kernel32 extends StdCallLibrary {
        Kernel32 INSTANCE = Native.load("kernel32", Kernel32.class);

        int GetCurrentThreadId();

        Pointer GetModuleHandleW(WString moduleName);

        Pointer LocalFree(Pointer hMem);

        Pointer GlobalLock(Pointer hMem);

        boolean GlobalUnlock(Pointer hMem);

        /** Size in bytes of a global memory block (SIZE_T: 64-bit, Clippa ships x64 only). */
        long GlobalSize(Pointer hMem);
    }

    /** Registry reading. */
    interface Advapi32 extends StdCallLibrary {
        Advapi32 INSTANCE = Native.load("advapi32", Advapi32.class);

        /** HKEY_CURRENT_USER: the predefined handle (LONG)0x80000001, sign-extended to pointer size. */
        Pointer HKEY_CURRENT_USER = new Pointer((long) 0x80000001);

        /** RegGetValue flag: accept only REG_DWORD. */
        int RRF_RT_REG_DWORD = 0x00000010;

        int ERROR_SUCCESS = 0;

        int RegGetValueW(Pointer hKey, WString subKey, WString valueName, int flags,
                         Pointer type, Pointer data, IntByReference dataSize);
    }

    /** DPAPI: encryption with a key derived from the Windows user's logon credentials. */
    interface Crypt32 extends StdCallLibrary {
        Crypt32 INSTANCE = Native.load("crypt32", Crypt32.class);

        int CRYPTPROTECT_UI_FORBIDDEN = 0x1;

        boolean CryptProtectData(DATA_BLOB dataIn, WString description, DATA_BLOB optionalEntropy,
                                 Pointer reserved, Pointer promptStruct, int flags, DATA_BLOB dataOut);

        boolean CryptUnprotectData(DATA_BLOB dataIn, Pointer description, DATA_BLOB optionalEntropy,
                                   Pointer reserved, Pointer promptStruct, int flags, DATA_BLOB dataOut);
    }

    /** Win32 DATA_BLOB (CRYPT_INTEGER_BLOB) structure. */
    @Structure.FieldOrder({"cbData", "pbData"})
    class DATA_BLOB extends Structure {
        public int cbData;
        public Pointer pbData;
    }

    /** Win32 MSG structure. */
    @Structure.FieldOrder({"hwnd", "message", "wParam", "lParam", "time", "ptX", "ptY", "lPrivate"})
    class MSG extends Structure {
        public Pointer hwnd;
        public int message;
        public Pointer wParam;
        public Pointer lParam;
        public int time;
        public int ptX;
        public int ptY;
        public int lPrivate;
    }

    /** Win32 WNDCLASSEXW structure. */
    @Structure.FieldOrder({"cbSize", "style", "lpfnWndProc", "cbClsExtra", "cbWndExtra", "hInstance",
            "hIcon", "hCursor", "hbrBackground", "lpszMenuName", "lpszClassName", "hIconSm"})
    class WNDCLASSEX extends Structure {
        public int cbSize;
        public int style;
        public WndProc lpfnWndProc;
        public int cbClsExtra;
        public int cbWndExtra;
        public Pointer hInstance;
        public Pointer hIcon;
        public Pointer hCursor;
        public Pointer hbrBackground;
        public WString lpszMenuName;
        public WString lpszClassName;
        public Pointer hIconSm;

        public WNDCLASSEX() {
            cbSize = size();
        }
    }
}
