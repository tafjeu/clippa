package com.clippa.history;

import javax.imageio.ImageIO;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Supplier;

/**
 * An image clip. Only its size, {@link #id()} and a small {@link #thumbnail()} (made when the image
 * is copied) stay in memory. The full PNG is kept in memory only until {@link HistoryStore} has
 * written it to its encrypted file; from then on it is read from that file when the image is
 * pasted ({@link #png()}, {@link #image()}), so a long history of screenshots costs almost no memory.
 * <p>
 * Two clips are equal when their pixels are equal: the id is a SHA-256 of the ARGB pixels, so the
 * same picture read back as PNG or as a DIB (e.g. after Clippa itself put it on the clipboard) is
 * recognised and not added twice.
 */
public final class ImageClip implements Clip {

    /** The thumbnail fits this box (the image is scaled down, never up). */
    public static final int THUMB_WIDTH = 56;
    public static final int THUMB_HEIGHT = 40;

    private final int width;
    private final int height;
    private final String id;
    /** PNG of the thumbnail. */
    private final byte[] thumbPng;
    /** The PNG while it is not on disk yet; null once stored. */
    private volatile byte[] png;
    /** Reads the PNG from disk; null while not stored. */
    private volatile Supplier<byte[]> stored;

    private ImageClip(byte[] png, Supplier<byte[]> stored, int width, int height, String id, byte[] thumbPng) {
        this.png = png;
        this.stored = stored;
        this.width = width;
        this.height = height;
        this.id = id;
        this.thumbPng = thumbPng;
    }

    /** Encodes the image as PNG, makes its thumbnail and computes its id. */
    public static ImageClip of(BufferedImage image) {
        return new ImageClip(toPng(image), null, image.getWidth(), image.getHeight(), pixelHash(image),
                thumbnailPng(image));
    }

    /** A clip whose PNG is on disk, read by {@code reader} when needed. */
    static ImageClip stored(Supplier<byte[]> reader, int width, int height, String id, byte[] thumbPng) {
        return new ImageClip(null, reader, width, height, id, thumbPng);
    }

    /** Size of the thumbnail: the image scaled down (never up) to fit THUMB_WIDTH x THUMB_HEIGHT. */
    public Dimension thumbnailSize() {
        return thumbnailSize(width, height);
    }

    private static Dimension thumbnailSize(int w, int h) {
        double s = Math.min(1.0, Math.min((double) THUMB_WIDTH / w, (double) THUMB_HEIGHT / h));
        return new Dimension(Math.max(1, (int) Math.round(w * s)), Math.max(1, (int) Math.round(h * s)));
    }

    /** Thumbnail PNG made from a full PNG (for history lines saved without one). */
    static byte[] thumbnailPng(byte[] png) {
        return thumbnailPng(decode(png));
    }

    private static byte[] thumbnailPng(BufferedImage image) {
        Dimension d = thumbnailSize(image.getWidth(), image.getHeight());
        BufferedImage out = new BufferedImage(d.width, d.height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(image, 0, 0, out.getWidth(), out.getHeight(), null);
        } finally {
            g.dispose();
        }
        return toPng(out);
    }

    /** The thumbnail, decoded (small: cheap). */
    public BufferedImage thumbnail() {
        return decode(thumbPng);
    }

    byte[] thumbnailPng() {
        return thumbPng;
    }

    /** The PNG bytes (not a copy: do not modify); read from disk if stored. */
    public byte[] png() {
        byte[] p = png;
        return p != null ? p : stored.get();
    }

    /** The PNG if it is still only in memory (not written yet), else null. */
    byte[] unstoredPng() {
        return png;
    }

    /** The PNG is now on disk: drop the in-memory copy. */
    void markStored(Supplier<byte[]> reader) {
        stored = reader; // first, so png() always finds one of the two
        png = null;
    }

    /** Decodes the full image (read from disk if stored). */
    public BufferedImage image() {
        return decode(png());
    }

    private static BufferedImage decode(byte[] png) {
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(png));
            if (img == null) {
                throw new IllegalStateException("Not a PNG image");
            }
            return img;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] toPng(BufferedImage image) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(image, "png", out)) {
                throw new IllegalStateException("No PNG writer");
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public String id() {
        return id;
    }

    /** Text shown in tooltips and logs, e.g. "Image 1920 × 1080". */
    public String label() {
        return "Image " + width + " × " + height;
    }

    @Override
    public boolean matches(String lowerQuery) {
        return ("image " + width + "x" + height + " " + width + " × " + height).contains(lowerQuery);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ImageClip other && id.equals(other.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return label();
    }

    private static String pixelHash(BufferedImage image) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            int w = image.getWidth();
            int h = image.getHeight();
            md.update(ByteBuffer.allocate(8).putInt(w).putInt(h).array());
            int[] row = new int[w];
            ByteBuffer bytes = ByteBuffer.allocate(w * 4);
            for (int y = 0; y < h; y++) {
                image.getRGB(0, y, w, 1, row, 0, w); // ARGB, whatever the image type
                bytes.clear();
                bytes.asIntBuffer().put(row);
                md.update(bytes.array());
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
