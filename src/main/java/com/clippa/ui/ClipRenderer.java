package com.clippa.ui;

import com.clippa.history.Clip;
import com.clippa.history.ImageClip;
import com.clippa.history.TextClip;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.ListCellRenderer;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Insets;
import java.util.function.Function;

/**
 * One row of the popup list. A text row is the text on one line, cut with "..." where the row
 * ends; an image row is a thumbnail followed by the image size. Rows alternate between two
 * backgrounds (zebra stripes); the selected row gets the selection background and an accent bar on
 * the left, the row under the mouse a hover background.
 */
final class ClipRenderer extends JPanel implements ListCellRenderer<Clip> {

    /** Longest title handed to the label; the label itself cuts it to the row width. */
    private static final int TITLE_CHARS = 300;
    /** Only this much of a text is looked at for its row (the rest never fits anyway). */
    private static final int HEAD_CHARS = 4 * TITLE_CHARS;

    private final Function<ImageClip, Icon> thumbnails;
    private final JLabel thumbnail = new JLabel();
    private final JLabel title = new JLabel();
    private boolean selected;
    /** Row under the mouse, painted with the hover background; -1 = none. */
    int hoverIndex = -1;

    ClipRenderer(Function<ImageClip, Icon> thumbnails) {
        super(new BorderLayout(Theme.GAP, 0));
        this.thumbnails = thumbnails;
        setOpaque(false); // paintComponent paints the background, accent bar and separator
        setBorder(BorderFactory.createEmptyBorder(Theme.ROW_PAD_V, Theme.ROW_PAD_H, Theme.ROW_PAD_V, Theme.ROW_PAD_H));

        title.setFont(Theme.TITLE);
        thumbnail.setHorizontalAlignment(SwingConstants.CENTER);
        thumbnail.setPreferredSize(new Dimension(Theme.LEAD_WIDTH, Theme.LEAD_HEIGHT));
        add(thumbnail, BorderLayout.WEST); // hidden on text rows: BorderLayout skips it
        add(title, BorderLayout.CENTER);
    }

    /** Height of a text row. */
    int textRowHeight() {
        title.setText("Ag");
        thumbnail.setVisible(false);
        return getPreferredSize().height;
    }

    @Override
    public Component getListCellRendererComponent(JList<? extends Clip> list, Clip clip, int index,
                                                  boolean isSelected, boolean cellHasFocus) {
        selected = isSelected;
        Theme.Palette c = Theme.colors();
        title.setForeground(c.text());
        setBackground(isSelected ? c.selectedBackground()
                : index == hoverIndex ? c.hoverBackground()
                : index % 2 == 0 ? c.background() : c.stripeBackground());
        switch (clip) {
            case ImageClip img -> {
                thumbnail.setIcon(thumbnails.apply(img));
                thumbnail.setVisible(true);
                title.setText("Image  ·  " + img.width() + " × " + img.height());
            }
            case TextClip t -> {
                thumbnail.setIcon(null);
                thumbnail.setVisible(false);
                title.setText(titleOf(t.text()));
            }
        }
        return this;
    }

    /** True if the text, as a text row shows it, fits a row of the given width without being cut. */
    boolean titleFits(String text, int rowWidth) {
        String head = head(text);
        if (head.length() < text.stripLeading().length()) {
            return false; // longer than any row
        }
        String oneLine = oneLine(head);
        if (oneLine.length() > TITLE_CHARS) {
            return false;
        }
        Insets in = getInsets();
        int available = rowWidth - in.left - in.right;
        return title.getFontMetrics(Theme.TITLE).stringWidth(oneLine) <= available;
    }

    @Override
    protected void paintComponent(Graphics g) {
        g.setColor(getBackground());
        g.fillRect(0, 0, getWidth(), getHeight());
        if (selected) {
            g.setColor(Theme.colors().accent());
            g.fillRect(0, 0, Theme.ACCENT_WIDTH, getHeight());
        }
    }

    private static String head(String text) {
        String s = text.stripLeading();
        return s.length() > HEAD_CHARS ? s.substring(0, HEAD_CHARS) : s;
    }

    private static String oneLine(String s) {
        return s.strip().replaceAll("\\s+", " ");
    }

    private static String titleOf(String text) {
        String oneLine = oneLine(head(text));
        return oneLine.length() > TITLE_CHARS ? oneLine.substring(0, TITLE_CHARS) : oneLine;
    }
}
