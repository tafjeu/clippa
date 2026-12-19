package com.clippa.ui;

import com.clippa.history.ImageClip;

import javax.swing.Icon;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * A scaled-down image with a thin frame. Its size is known from the clip, so the list can lay out
 * all rows; the PNG is only decoded when the row is first painted (visible), then kept.
 */
final class ThumbnailIcon implements Icon {

    private final ImageClip clip;
    private final int width;
    private final int height;
    private BufferedImage thumb;
    private boolean failed;

    ThumbnailIcon(ImageClip clip, int maxWidth, int maxHeight) {
        this.clip = clip;
        Dimension d = fit(clip.width(), clip.height(), maxWidth, maxHeight);
        this.width = d.width;
        this.height = d.height;
    }

    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
        if (thumb == null && !failed) {
            try {
                thumb = scale(clip.image(), width, height);
            } catch (RuntimeException e) {
                failed = true;
                System.err.println("Cannot show " + clip + ": " + e);
            }
        }
        if (thumb != null) {
            g.drawImage(thumb, x, y, null);
        }
        g.setColor(Theme.colors().windowBorder());
        g.drawRect(x, y, width - 1, height - 1);
    }

    @Override
    public int getIconWidth() {
        return width;
    }

    @Override
    public int getIconHeight() {
        return height;
    }

    /** Size of w x h scaled down (never up) to fit maxW x maxH. */
    static Dimension fit(int w, int h, int maxW, int maxH) {
        double s = Math.min(1.0, Math.min((double) maxW / w, (double) maxH / h));
        return new Dimension(Math.max(1, (int) Math.round(w * s)), Math.max(1, (int) Math.round(h * s)));
    }

    static BufferedImage scale(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }
}
