package com.clippa.ui;

import java.awt.AWTException;
import java.awt.Color;
import java.awt.Font;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.image.BufferedImage;

/** Tray icon with a small menu. */
public final class TrayManager {

    private final TrayIcon icon;

    public TrayManager(String hotkeyName, Runnable showHistory, Runnable clearHistory, Runnable exit) throws AWTException {
        PopupMenu menu = new PopupMenu();
        menu.add(item("Show history (" + hotkeyName + ")", showHistory));
        menu.add(item("Clear history", clearHistory));
        menu.addSeparator();
        menu.add(item("Exit", exit));

        icon = new TrayIcon(createImage(), "Clippa - " + hotkeyName, menu);
        icon.setImageAutoSize(true);
        icon.addActionListener(e -> showHistory.run()); // double-click
        SystemTray.getSystemTray().add(icon);
    }

    public void warn(String message) {
        icon.displayMessage("Clippa", message, TrayIcon.MessageType.WARNING);
    }

    public void remove() {
        SystemTray.getSystemTray().remove(icon);
    }

    private static MenuItem item(String label, Runnable action) {
        MenuItem mi = new MenuItem(label);
        mi.addActionListener(e -> action.run());
        return mi;
    }

    private static BufferedImage createImage() {
        int size = 32;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Theme.paintSmooth(img.getGraphics(), g -> {
            g.setColor(new Color(0x2B6CB0));
            g.fillRoundRect(0, 0, size, size, 8, 8);
            g.setColor(Color.WHITE);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 24));
            g.drawString("C", (size - g.getFontMetrics().stringWidth("C")) / 2, 25);
        });
        return img;
    }
}
