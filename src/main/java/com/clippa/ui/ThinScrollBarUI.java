package com.clippa.ui;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Rectangle;

/**
 * A slim scroll bar without arrow buttons: a rounded thumb on the list background, in the
 * palette's colours. The Windows look-and-feel scroll bar is always light, which stands out in
 * dark mode.
 */
final class ThinScrollBarUI extends BasicScrollBarUI {

    private static final int WIDTH = 10;
    private static final int THUMB_INSET = 2;

    @Override
    public Dimension getPreferredSize(JComponent c) {
        return new Dimension(WIDTH, super.getPreferredSize(c).height);
    }

    @Override
    protected JButton createDecreaseButton(int orientation) {
        return noButton();
    }

    @Override
    protected JButton createIncreaseButton(int orientation) {
        return noButton();
    }

    @Override
    protected void paintTrack(Graphics g, JComponent c, Rectangle r) {
        g.setColor(Theme.colors().background());
        g.fillRect(r.x, r.y, r.width, r.height);
    }

    @Override
    protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
        if (r.isEmpty() || !scrollbar.isEnabled()) {
            return;
        }
        Theme.paintSmooth(g, g2 -> {
            g2.setColor(isDragging || isThumbRollover()
                    ? Theme.colors().muted() : Theme.colors().scrollThumb());
            int w = r.width - THUMB_INSET * 2;
            g2.fillRoundRect(r.x + THUMB_INSET, r.y + THUMB_INSET, w, r.height - THUMB_INSET * 2, w, w);
        });
    }

    private static JButton noButton() {
        JButton b = new JButton();
        b.setPreferredSize(new Dimension(0, 0));
        b.setMinimumSize(new Dimension(0, 0));
        b.setMaximumSize(new Dimension(0, 0));
        return b;
    }
}
