package com.clippa.clipboard;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Decodes image bytes taken from the Windows clipboard. Null if unusable or too large. */
final class ClipboardImages {

    private static final int FILE_HEADER_SIZE = 14;
    private static final int BI_BITFIELDS = 3;
    private static final int BI_ALPHABITFIELDS = 6;
    /** Larger images are not kept: about 160 MB once decoded as ARGB. */
    private static final long MAX_PIXELS = 40_000_000;

    private ClipboardImages() {
    }

    /** The registered "PNG" clipboard format holds a complete PNG file. */
    static BufferedImage fromPng(byte[] png) {
        if (png.length < 24) {
            return null;
        }
        // IHDR follows the 8-byte signature: width and height (big-endian) at offsets 16 and 20
        ByteBuffer b = ByteBuffer.wrap(png);
        return tooLarge(b.getInt(16), b.getInt(20)) ? null : decode(png);
    }

    /**
     * CF_DIB is a BMP file without its 14-byte file header. The header is put back, with the
     * offset of the pixels computed from the info header, and the standard BMP reader does the rest
     * (top-down and bottom-up rows, 1-32 bits per pixel, palettes, bit fields, V4/V5 headers).
     */
    static BufferedImage fromDib(byte[] dib) {
        if (dib.length < 40) {
            return null;
        }
        ByteBuffer info = ByteBuffer.wrap(dib).order(ByteOrder.LITTLE_ENDIAN);
        int headerSize = info.getInt(0);
        if (headerSize < 40 || headerSize > dib.length) {
            return null; // BITMAPCOREHEADER (OS/2) or garbage
        }
        if (tooLarge(info.getInt(4), Math.abs(info.getInt(8)))) {
            return null;
        }
        int bitCount = info.getShort(14) & 0xFFFF;
        int compression = info.getInt(16);
        int colorsUsed = info.getInt(32);

        // with the plain 40-byte header the colour masks follow it; V4/V5 headers contain them
        int masks = headerSize != 40 ? 0
                : compression == BI_BITFIELDS ? 12
                : compression == BI_ALPHABITFIELDS ? 16 : 0;
        int colors = colorsUsed != 0 ? colorsUsed : (bitCount <= 8 ? 1 << bitCount : 0);
        int pixelOffset = FILE_HEADER_SIZE + headerSize + masks + colors * 4;

        ByteBuffer bmp = ByteBuffer.allocate(FILE_HEADER_SIZE + dib.length).order(ByteOrder.LITTLE_ENDIAN);
        bmp.put((byte) 'B').put((byte) 'M')
                .putInt(FILE_HEADER_SIZE + dib.length)
                .putInt(0) // reserved
                .putInt(pixelOffset)
                .put(dib);
        return decode(bmp.array());
    }

    private static boolean tooLarge(int w, int h) {
        return w <= 0 || h <= 0 || (long) w * h > MAX_PIXELS;
    }

    private static BufferedImage decode(byte[] bytes) {
        try {
            return ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
