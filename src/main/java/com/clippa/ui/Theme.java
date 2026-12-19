package com.clippa.ui;

import com.clippa.history.ImageClip;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * Colours, fonts and sizes of the popup, in one place. Colours come from the current
 * {@link Palette} ({@link #colors()}): light or dark, switched by {@link #setDark(boolean)}.
 * Painting code reads the palette each time it paints, so a switch only needs a repaint.
 */
final class Theme {

    /** All colours of the popup. */
    record Palette(
            Color background,
            /** Background of every second row (zebra stripes). */
            Color stripeBackground,
            Color footerBackground,
            Color windowBorder,
            Color separator,
            Color text,
            Color muted,
            Color placeholder,
            Color accent,
            Color selectedBackground,
            Color hoverBackground,
            Color textSelection,
            Color keyBackground,
            Color keyBorder,
            Color scrollThumb,
            Color tooltipBackground,
            Color tooltipBorder) {
    }

    static final Palette LIGHT = new Palette(
            Color.WHITE,
            new Color(0xF4F6F9),
            new Color(0xF7F8FA),
            new Color(0xC9CED6),
            new Color(0xECEEF1),
            new Color(0x1F2328),
            new Color(0x6B7280),
            new Color(0x9AA1AB),
            new Color(0x2563EB),
            new Color(0xE8F0FE),
            new Color(0xEAEDF2),
            new Color(0xD3E2FD),
            Color.WHITE,
            new Color(0xD5D9DF),
            new Color(0xC9CED6),
            Color.WHITE,
            new Color(0xC9CED6));

    /** Close to the Windows 11 dark theme: near-black greys, light text, a lighter blue accent. */
    static final Palette DARK = new Palette(
            new Color(0x202020),
            new Color(0x272727),
            new Color(0x1A1A1A),
            new Color(0x454545),
            new Color(0x2D2D2D),
            new Color(0xE8E8E8),
            new Color(0x9DA3AD),
            new Color(0x80868F),
            new Color(0x60A5FA),
            new Color(0x1F3A5C),
            new Color(0x313131),
            new Color(0x2C5287),
            new Color(0x2A2A2A),
            new Color(0x4A4A4A),
            new Color(0x4F4F4F),
            new Color(0x2B2B2B),
            new Color(0x4A4A4A));

    private static volatile Palette colors = LIGHT;

    private static final String FAMILY = pickFamily("Segoe UI", "Tahoma");

    static final Font SEARCH = new Font(FAMILY, Font.PLAIN, 15);
    static final Font TITLE = new Font(FAMILY, Font.PLAIN, 13);
    /** Footer and image tooltip captions. */
    static final Font SMALL = new Font(FAMILY, Font.PLAIN, 11);

    /** Thumbnail box at the left of an image row. */
    static final int LEAD_WIDTH = ImageClip.THUMB_WIDTH;
    static final int LEAD_HEIGHT = ImageClip.THUMB_HEIGHT;
    static final int ROW_PAD_V = 9;
    static final int ROW_PAD_H = 12;
    /** Width of the selection bar at the left edge of a row. */
    static final int ACCENT_WIDTH = 3;
    static final int GAP = 12;

    private Theme() {
    }

    static Palette colors() {
        return colors;
    }

    /** Switches the palette; returns true if it changed. */
    static boolean setDark(boolean dark) {
        Palette next = dark ? DARK : LIGHT;
        if (colors == next) {
            return false;
        }
        colors = next;
        return true;
    }

    /** Paints on a copy of g with shape and text antialiasing on. */
    static void paintSmooth(Graphics g, Consumer<Graphics2D> painter) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            painter.accept(g2);
        } finally {
            g2.dispose();
        }
    }

    private static String pickFamily(String... candidates) {
        List<String> installed = List.of(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
        return Arrays.stream(candidates).filter(installed::contains).findFirst().orElse(Font.SANS_SERIF);
    }
}
