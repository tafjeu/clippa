package com.clippa.history;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * An image clip, kept as PNG bytes ({@link #png()} is not a copy: do not modify). Two clips are
 * equal when their pixels are equal: {@link #id()} is a SHA-256 of the ARGB pixels, so the same
 * picture read back as PNG or as a DIB (e.g. after Clippa itself put it on the clipboard) is
 * recognised and not added twice.
 */
public record ImageClip(byte[] png, int width, int height, String id) implements Clip {

    /** Encodes the image as PNG and computes its id. */
    public static ImageClip of(BufferedImage image) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(image, "png", out)) {
                throw new IllegalStateException("No PNG writer");
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new ImageClip(out.toByteArray(), image.getWidth(), image.getHeight(), pixelHash(image));
    }

    /** Decodes the PNG. */
    public BufferedImage image() {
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
