# Clippa

A small clipboard history manager for Windows: it remembers the text and images you copy and lets
you paste any of them again from a popup.

- **Ctrl+`** opens the history at the mouse cursor. Type to search, **↑/↓** (and Page Up/Down)
  to choose, **Enter** to put the item on the clipboard and go back to the window you came
  from (then paste with Ctrl+V). **Esc** closes the popup.
- The tray icon opens the history, clears it, or exits Clippa.
- Keeps the last 1000 items, text and images alike. Copying an item again moves it to the top.
- Follows the Windows light/dark app mode.

## Requirements

- Windows 10 or 11, x64
- Java 17 or later (64-bit)

## Download

The runnable jar of each version is on the [Releases](https://github.com/tafjeu/clippa/releases) page.
Every push builds it too (Actions, artifact `clippa-jar`).

## Build

```
mvn clean package
```

The result is a single runnable jar, `target/clippa.jar` (about 400 KB, JNA included).

## Install

1. Download `clippa-<version>.jar` from [Releases](https://github.com/tafjeu/clippa/releases), or
   build it (above), and copy it to a folder of its own, e.g. `%LOCALAPPDATA%\Clippa\clippa.jar`.
   Don't run `target\clippa.jar` itself: a running Clippa keeps its jar locked, so
   `mvn clean package` could not replace it.
2. Start it once to try it:

   ```
   javaw -jar "%LOCALAPPDATA%\Clippa\clippa.jar"
   ```

   `javaw` opens no console window. Only one Clippa runs at a time; starting it again says so.
3. To start Clippa with Windows, open the Startup folder (`Win+R`, `shell:startup`) and create
   `clippa.bat` there with this one line (use the full path of your `javaw.exe` if it is not on
   the `PATH`, e.g. `"C:\Program Files\Java\jdk-21\bin\javaw.exe"`):

   ```bat
   start "" javaw -jar "%LOCALAPPDATA%\Clippa\clippa.jar"
   ```

   `start` launches Clippa on its own, so the batch window closes right away. Without it the
   console window stays open for as long as Clippa runs.

To update, exit Clippa from its tray menu, replace the jar and start it again.

## Data and privacy

Everything stays on your PC, in `%USERPROFILE%\.clippa`:

| File | Content |
|---|---|
| `history.dat` | the history, encrypted with Windows DPAPI: only your Windows account on this PC can read it |
| `images\*.dat` | one encrypted PNG per image in the history; read only when the image is pasted (the popup shows a small thumbnail kept in `history.dat`), so many images cost almost no memory |
| `clippa.log` | errors only (no clipboard content); rotated at 1 MB to `clippa.log.1` |
| `clippa.lock` | prevents a second running instance |

If `history.dat` cannot be decrypted (for example, copied from another account), it is renamed to
`history.dat.unreadable-<time>` and Clippa starts with an empty history; images are kept while
such a file exists. The data folder of the old name, `~/.jditto`, is renamed to `~/.clippa` on
first start.

## Source layout

| Package | |
|---|---|
| `com.clippa` | `ClippaApp`: start-up, single instance, log, shutdown |
| `com.clippa.win32` | Win32 calls through core JNA: hotkey and clipboard events, focus, DPAPI, dark mode |
| `com.clippa.clipboard` | reads the clipboard on change (text, PNG, DIB), writes the chosen item back |
| `com.clippa.history` | the history (`ClipHistory`), its items and the encrypted store |
| `com.clippa.ui` | popup window, list rows, theme, tray icon |
