package com.clippa.ui;

import com.clippa.history.ImageClip;

import javax.swing.Icon;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.image.BufferedImage;

/**
 * The clip's thumbnail with a thin frame. Its size is known from the clip, so the list can lay out
 * all rows; the small thumbnail PNG is decoded when the row is first painted, then kept. The full
 * image is never read here.
 */
final class ThumbnailIcon implements Icon {

    private final ImageClip clip;
    private final Dimension size;
    private BufferedImage thumb;
    private boolean failed;

    ThumbnailIcon(ImageClip clip) {
        this.clip = clip;
        this.size = clip.thumbnailSize();
    }

    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
        if (thumb == null && !failed) {
            try {
                thumb = clip.thumbnail();
            } catch (RuntimeException e) {
                failed = true;
                System.err.println("Cannot show " + clip + ": " + e);
            }
        }
        if (thumb != null) {
            g.drawImage(thumb, x, y, size.width, size.height, null);
        }
        g.setColor(Theme.colors().windowBorder());
        g.drawRect(x, y, size.width - 1, size.height - 1);
    }

    @Override
    public int getIconWidth() {
        return size.width;
    }

    @Override
    public int getIconHeight() {
        return size.height;
    }
}
