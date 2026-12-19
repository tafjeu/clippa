package com.clippa.history;

import com.clippa.win32.Dpapi;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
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
 *   <li>image: {@code I:<id>:<width>:<height>:<thumbnail>} (thumbnail: Base64 PNG; missing in
 *       older files, then made once at load); the PNG is in {@code images/<id>.dat} next to the
 *       history file, also DPAPI-encrypted. Each image file is written once, so a new text clip
 *       does not re-encrypt every image, and files no longer in the history are deleted. Image
 *       files are read only when the picture is needed ({@link ImageClip#png()}).</li>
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

    /**
     * Writes the image files that do not exist yet, after which their clips drop the in-memory PNG;
     * returns the file names of all images in the history.
     */
    private Set<String> writeImages(List<Clip> items) throws IOException {
        Set<String> names = new HashSet<>();
        for (Clip c : items) {
            if (c instanceof ImageClip img) {
                String name = img.id() + IMAGE_EXT;
                names.add(name);
                Path f = imageDir.resolve(name);
                if (!Files.exists(f)) {
                    byte[] png = img.unstoredPng();
                    if (png == null) {
                        System.err.println("Missing image " + f); // deleted from outside; dropped at next start
                        continue;
                    }
                    Files.createDirectories(imageDir);
                    writeAtomically(f, Dpapi.protect(png));
                }
                img.markStored(() -> readImage(f));
            }
        }
        return names;
    }

    private static byte[] readImage(Path f) {
        try {
            return Dpapi.unprotect(Files.readAllBytes(f));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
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
            if (c instanceof ImageClip i) {
                sb.append(IMAGE_PREFIX).append(i.id()).append(':').append(i.width()).append(':').append(i.height())
                        .append(':').append(Base64.getEncoder().encodeToString(i.thumbnailPng()));
            } else {
                sb.append(Base64.getEncoder().encodeToString(((TextClip) c).text().getBytes(StandardCharsets.UTF_8)));
            }
            sb.append('\n');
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

    /**
     * Reads {@code I:<id>:<w>:<h>[:<thumbnail>]}; null if the image file is missing. The image file is
     * read only when the image is pasted, or once here for an old line without a thumbnail.
     */
    private ImageClip loadImage(String line) {
        String[] parts = line.split(":");
        if (parts.length < 4 || parts.length > 5 || !parts[1].matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Bad image line");
        }
        Path f = imageDir.resolve(parts[1] + IMAGE_EXT);
        if (!Files.exists(f)) {
            System.err.println("Missing image " + f);
            return null;
        }
        byte[] thumb;
        if (parts.length == 5) {
            thumb = Base64.getDecoder().decode(parts[4]);
        } else {
            try {
                thumb = ImageClip.thumbnailPng(readImage(f));
            } catch (RuntimeException e) {
                System.err.println("Cannot read image " + f + ": " + e);
                return null;
            }
        }
        return ImageClip.stored(() -> readImage(f), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]),
                parts[1], thumb);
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
