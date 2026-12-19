package com.clippa.history;

import com.clippa.win32.Dpapi;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Saves the history encrypted with Windows DPAPI ({@link Dpapi}), so only the same Windows user
 * can read it. Inside the encryption: one item per line, newest item first:
 * <ul>
 *   <li>text: Base64 of the UTF-8 text (items with line breaks need no escaping);</li>
 *   <li>image: {@code I:<id>:<width>:<height>}; the PNG is in {@code images/<id>.dat} next to the
 *       history file, also DPAPI-encrypted. Each image file is written once, so a new text clip
 *       does not re-encrypt every image, and files no longer in the history are deleted.</li>
 * </ul>
 * Base64 never contains ':', so the {@code I:} prefix cannot be mistaken for text.
 * <p>
 * A plain {@code history.txt} from older versions is read once, re-saved encrypted, and deleted.
 */
public final class HistoryStore {

    private static final String IMAGE_PREFIX = "I:";
    private static final String IMAGE_EXT = ".dat";

    private final Path file;
    private final Path legacyPlainFile;
    private final Path imageDir;
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "clippa-store");
        t.setDaemon(true);
        return t;
    });
    private ScheduledFuture<?> pending;
    /** Image lines whose file could not be read (maybe only locked for a moment): written back, retried next start. */
    private final List<String> unreadableImageLines = new ArrayList<>();
    /** The history file exists but could not be read nor moved aside: never overwrite it this session. */
    private boolean saveDisabled;

    public HistoryStore(Path file) {
        this.file = file;
        this.legacyPlainFile = file.resolveSibling("history.txt");
        this.imageDir = file.resolveSibling("images");
    }

    public List<Clip> load() {
        if (Files.exists(file)) {
            byte[] encrypted;
            try {
                encrypted = Files.readAllBytes(file);
            } catch (IOException e) { // e.g. locked by a backup tool: the file may be fine, so never overwrite it
                System.err.println("Cannot read history " + file + ", not saving this session: " + e);
                saveDisabled = true;
                return List.of();
            }
            try {
                return decode(Dpapi.unprotect(encrypted));
            } catch (IllegalStateException e) {
                // e.g. file copied from another user/PC: keep it aside, start with an empty history
                System.err.println("Cannot decrypt history " + file + ": " + e.getMessage());
                saveDisabled = !moveAside(file);
                return List.of();
            }
        }
        if (Files.exists(legacyPlainFile)) {
            try {
                List<Clip> items = decode(Files.readAllBytes(legacyPlainFile));
                saveNow(items);
                if (Files.exists(file)) {
                    Files.delete(legacyPlainFile); // only after the encrypted copy is written
                }
                return items;
            } catch (IOException e) {
                System.err.println("Cannot migrate " + legacyPlainFile + ": " + e);
            }
        }
        return List.of();
    }

    /** Saves about one second after the last change, so a burst of copies writes once. */
    public synchronized void scheduleSave(Supplier<List<Clip>> items) {
        if (pending != null) {
            pending.cancel(false);
        }
        pending = executor.schedule(() -> saveLatest(items), 1, TimeUnit.SECONDS);
    }

    /** Takes the snapshot under the store lock, so a save never writes an older state over a newer one. */
    private synchronized void saveLatest(Supplier<List<Clip>> items) {
        saveNow(items.get());
    }

    public synchronized void saveNow(List<Clip> items) {
        if (pending != null) {
            pending.cancel(false);
            pending = null;
        }
        if (saveDisabled) {
            return;
        }
        try {
            Set<String> imageFiles = writeImages(items);
            Files.createDirectories(file.getParent());
            writeAtomically(file, Dpapi.protect(encode(items)));
            // an unreadable history moved aside may still refer to any image: then none are deleted
            if (!hasUnreadableHistory()) {
                deleteImagesExcept(imageFiles); // only after the history no longer refers to them
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("Cannot save history " + file + ": " + e);
        }
    }

    /** "Clear history": also forget the images that could not be read at start-up. */
    public synchronized void forgetUnreadableImages() {
        unreadableImageLines.clear();
    }

    /** Writes the image files that do not exist yet; returns the file names of all images in the history. */
    private Set<String> writeImages(List<Clip> items) throws IOException {
        Set<String> names = new HashSet<>();
        for (String line : unreadableImageLines) {
            names.add(line.split(":")[1] + IMAGE_EXT);
        }
        for (Clip c : items) {
            if (c instanceof ImageClip img) {
                String name = img.id() + IMAGE_EXT;
                names.add(name);
                Path f = imageDir.resolve(name);
                if (!Files.exists(f)) {
                    Files.createDirectories(imageDir);
                    writeAtomically(f, Dpapi.protect(img.png()));
                }
            }
        }
        return names;
    }

    private boolean hasUnreadableHistory() {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(file.getParent(), file.getFileName() + ".unreadable*")) {
            return files.iterator().hasNext();
        } catch (IOException e) {
            return true; // when in doubt, keep the images
        }
    }

    private void deleteImagesExcept(Set<String> keep) {
        if (!Files.isDirectory(imageDir)) {
            return;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(imageDir, "*" + IMAGE_EXT)) {
            for (Path f : files) {
                if (!keep.contains(f.getFileName().toString())) {
                    Files.deleteIfExists(f);
                }
            }
        } catch (IOException e) {
            System.err.println("Cannot clean up " + imageDir + ": " + e);
        }
    }

    private static void writeAtomically(Path target, byte[] content) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.write(tmp, content);
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private byte[] encode(List<Clip> items) {
        StringBuilder sb = new StringBuilder();
        for (Clip c : items) {
            switch (c) {
                case TextClip t -> sb.append(Base64.getEncoder()
                        .encodeToString(t.text().getBytes(StandardCharsets.UTF_8)));
                case ImageClip i -> sb.append(IMAGE_PREFIX).append(i.id())
                        .append(':').append(i.width()).append(':').append(i.height());
            }
            sb.append('\n');
        }
        for (String line : unreadableImageLines) {
            sb.append(line).append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.US_ASCII);
    }

    private List<Clip> decode(byte[] bytes) {
        List<Clip> result = new ArrayList<>();
        for (String line : new String(bytes, StandardCharsets.US_ASCII).split("\\R")) {
            line = line.trim();
            if (line.isEmpty()) {
                continue;
            }
            try {
                if (line.startsWith(IMAGE_PREFIX)) {
                    ImageClip img = loadImage(line);
                    if (img != null) {
                        result.add(img);
                    }
                } else {
                    result.add(new TextClip(new String(Base64.getDecoder().decode(line), StandardCharsets.UTF_8)));
                }
            } catch (IllegalArgumentException badLine) {
                // skip a damaged line, keep the rest
            }
        }
        return result;
    }

    /** Reads {@code I:<id>:<w>:<h>}; null if the image file is missing or unreadable. */
    private ImageClip loadImage(String line) {
        String[] parts = line.split(":");
        if (parts.length != 4 || !parts[1].matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Bad image line");
        }
        Path f = imageDir.resolve(parts[1] + IMAGE_EXT);
        try {
            byte[] png = Dpapi.unprotect(Files.readAllBytes(f));
            return new ImageClip(png, Integer.parseInt(parts[2]), Integer.parseInt(parts[3]), parts[1]);
        } catch (NoSuchFileException e) { // gone for good: dropped
            System.err.println("Missing image " + f);
            return null;
        } catch (IOException e) { // maybe only locked for a moment: keep the line and the file
            unreadableImageLines.add(line);
            System.err.println("Cannot read image " + f + ": " + e.getMessage());
            return null;
        } catch (IllegalStateException e) { // cannot be decrypted: dropped
            System.err.println("Cannot read image " + f + ": " + e.getMessage());
            return null;
        }
    }

    private static boolean moveAside(Path f) {
        Path aside = f.resolveSibling(f.getFileName() + ".unreadable-" + System.currentTimeMillis());
        try {
            Files.move(f, aside);
            System.err.println("Moved to " + aside + "; images are kept while it exists");
            return true;
        } catch (IOException e) {
            System.err.println("Cannot move " + f + " aside, not saving this session: " + e);
            return false;
        }
    }
}
