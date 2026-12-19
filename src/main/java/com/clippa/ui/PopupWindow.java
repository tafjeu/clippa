package com.clippa.ui;

import com.clippa.clipboard.Paster;
import com.clippa.history.Clip;
import com.clippa.history.ClipHistory;
import com.clippa.history.ImageClip;
import com.clippa.history.TextClip;
import com.clippa.win32.SystemTheme;
import com.clippa.win32.WindowFocus;

import com.sun.jna.Pointer;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JToolTip;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Insets;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The history popup: a search field on top, the list of clips (see {@link ClipRenderer}), and a
 * footer with the keys and the number of items. All methods run on the EDT.
 */
public final class PopupWindow {

    private static final int WIDTH = 540;
    private static final int HEIGHT = 480;
    private static final int TIP_MAX_WIDTH = 480;
    private static final int TIP_MAX_HEIGHT = 360;

    private final ClipHistory history;
    private final JDialog dialog = new JDialog();
    private final JTextField search = new PlaceholderField("Search clipboard history");
    private final JLabel count = new JLabel();
    private final DefaultListModel<Clip> model = new DefaultListModel<>();
    /** Thumbnails by image id, kept while the image is in the list. */
    private final Map<String, ThumbnailIcon> thumbnails = new HashMap<>();
    private final ClipRenderer renderer = new ClipRenderer(this::thumbnail);
    private final JList<Clip> list = new JList<>(model) {
        /** The image under the mouse when the tooltip text was last asked for; null on a text row. */
        private ImageClip tipImage;

        @Override
        public String getToolTipText(MouseEvent e) {
            tipImage = null;
            int i = rowAt(e.getPoint());
            if (i < 0) {
                return null;
            }
            return switch (model.get(i)) {
                case ImageClip img -> {
                    tipImage = img;
                    // never shown (ImageToolTip paints the picture), but must differ per image, or moving
                    // between two images of the same size would keep the first tooltip
                    yield img.label() + " " + img.id();
                }
                case TextClip t -> textTip(t.text(), i);
            };
        }

        @Override
        public JToolTip createToolTip() {
            JToolTip tip = tipImage == null ? super.createToolTip() : new ImageToolTip(tipImage);
            tip.setComponent(this);
            styleToolTip(tip);
            return tip;
        }

        /** Empty list: a short explanation in the middle instead of a blank area. */
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (model.isEmpty()) {
                boolean searching = !search.getText().isBlank();
                paintEmptyState(g, this,
                        searching ? "No matches" : "Your clipboard history is empty",
                        searching ? "Nothing in the history contains \u201C" + search.getText().strip() + "\u201D."
                                : "Copy some text or an image and it will appear here.");
            }
        }
    };

    private final JPanel content = new JPanel(new BorderLayout());
    private final JPanel header = new JPanel(new BorderLayout(10, 0));
    private final JPanel footer = new JPanel(new BorderLayout());
    private final JScrollPane scroll = new JScrollPane(list,
            ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    private final List<JLabel> keyCaps = new ArrayList<>();
    private final List<JLabel> keyActions = new ArrayList<>();

    /** Window that had focus when the hotkey was pressed; focus returns there after a pick. */
    private Pointer target;

    public PopupWindow(ClipHistory history) {
        this.history = history;

        dialog.setTitle("Clippa");
        dialog.setUndecorated(true);
        dialog.setAlwaysOnTop(true);
        dialog.setDefaultCloseOperation(JDialog.HIDE_ON_CLOSE);

        configureList();

        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { refresh(); }
            @Override public void removeUpdate(DocumentEvent e) { refresh(); }
            @Override public void changedUpdate(DocumentEvent e) { refresh(); }
        });

        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(renderer.textRowHeight());
        scroll.getVerticalScrollBar().setUI(new ThinScrollBarUI());

        search.setFont(Theme.SEARCH);
        search.setBorder(BorderFactory.createEmptyBorder());
        search.setOpaque(false);
        header.add(new JLabel(new SearchIcon()), BorderLayout.WEST);
        header.add(search, BorderLayout.CENTER);
        createFooter();
        content.add(header, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(footer, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.setSize(new Dimension(WIDTH, HEIGHT));

        bindKeys(content);

        Theme.setDark(SystemTheme.isDark());
        applyTheme();

        dialog.addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowLostFocus(WindowEvent e) {
                hide();
            }
        });

        history.addListener(() -> SwingUtilities.invokeLater(() -> {
            if (dialog.isVisible()) {
                Clip selected = list.getSelectedValue();
                refresh();
                int i = selected == null ? -1 : model.indexOf(selected);
                if (i >= 0) {
                    select(i);
                }
            }
        }));
    }

    private void configureList() {
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(renderer);
        list.setFixedCellWidth(100); // small preferred width: rows follow the viewport, titles get "..."
        list.setFocusable(false);    // typing always goes to the search field
        list.setToolTipText("");     // enables tooltips
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && rowAt(e.getPoint()) >= 0) {
                    pasteSelected();
                }
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                setHover(rowAt(e.getPoint()));
            }

            @Override
            public void mouseExited(MouseEvent e) {
                setHover(-1);
            }
        };
        list.addMouseListener(mouse);
        list.addMouseMotionListener(mouse);
    }

    private void createFooter() {
        JPanel keys = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        keys.setOpaque(false);
        addKeyHint(keys, "\u2191\u2193", "Navigate");
        addKeyHint(keys, "Enter", "Paste");
        addKeyHint(keys, "Esc", "Close");
        count.setFont(Theme.SMALL);
        footer.add(keys, BorderLayout.WEST);
        footer.add(count, BorderLayout.EAST);
    }

    private void addKeyHint(JPanel panel, String key, String action) {
        JLabel cap = new JLabel(key);
        cap.setFont(Theme.SMALL);
        cap.setOpaque(true);
        JLabel text = new JLabel(action);
        text.setFont(Theme.SMALL);
        text.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 16));
        keyCaps.add(cap);
        keyActions.add(text);
        panel.add(cap);
        panel.add(text);
    }

    /**
     * Sets the colours of the current palette on every component that keeps a colour of its own
     * (backgrounds, borders, label colours). Rows, icons and the empty-state text read the palette
     * when they paint.
     */
    private void applyTheme() {
        Theme.Palette c = Theme.colors();
        content.setBackground(c.background());
        content.setBorder(BorderFactory.createLineBorder(c.windowBorder()));

        header.setBackground(c.background());
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, c.separator()),
                BorderFactory.createEmptyBorder(12, 16, 12, 16)));
        search.setForeground(c.text());
        search.setCaretColor(c.accent());
        search.setSelectionColor(c.textSelection());
        search.setSelectedTextColor(c.text());

        list.setBackground(c.background());
        scroll.getViewport().setBackground(c.background());
        scroll.getVerticalScrollBar().setBackground(c.background());

        footer.setBackground(c.footerBackground());
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, c.separator()),
                BorderFactory.createEmptyBorder(7, 14, 7, 14)));
        count.setForeground(c.muted());
        for (JLabel cap : keyCaps) {
            cap.setForeground(c.text());
            cap.setBackground(c.keyBackground());
            cap.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(c.keyBorder()),
                    BorderFactory.createEmptyBorder(0, 5, 0, 5)));
        }
        for (JLabel action : keyActions) {
            action.setForeground(c.muted());
        }
        content.repaint();
    }

    private static void styleToolTip(JToolTip tip) {
        Theme.Palette c = Theme.colors();
        tip.setBackground(c.tooltipBackground());
        tip.setForeground(c.text());
        tip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(c.tooltipBorder()),
                BorderFactory.createEmptyBorder(4, 6, 4, 6)));
    }

    private void bindKeys(JComponent root) {
        int whenInWindow = JComponent.WHEN_IN_FOCUSED_WINDOW;
        bind(root, whenInWindow, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "hide", this::hide);
        bind(root, whenInWindow, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "paste", this::pasteSelected);
        bind(search, JComponent.WHEN_FOCUSED, KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "down", () -> move(1));
        bind(search, JComponent.WHEN_FOCUSED, KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), "up", () -> move(-1));
        bind(search, JComponent.WHEN_FOCUSED, KeyStroke.getKeyStroke(KeyEvent.VK_PAGE_DOWN, 0), "pgdn", () -> move(pageSize()));
        bind(search, JComponent.WHEN_FOCUSED, KeyStroke.getKeyStroke(KeyEvent.VK_PAGE_UP, 0), "pgup", () -> move(-pageSize()));
    }

    private static void bind(JComponent c, int condition, KeyStroke key, String name, Runnable action) {
        c.getInputMap(condition).put(key, name);
        c.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    /** Shows the popup at the mouse cursor; target = window to paste into (may be null). */
    public void showFor(Pointer target) {
        // hotkey again while open: the foreground window is this popup, keep the real target
        if (target == null || !dialog.isDisplayable() || !target.equals(WindowFocus.hwndOf(dialog))) {
            this.target = target;
        }
        if (Theme.setDark(SystemTheme.isDark())) { // the Windows setting may have changed since last time
            applyTheme();
        }
        search.setText("");
        setHover(-1);
        refresh();
        placeNearMouse();
        dialog.setVisible(true);
        dialog.toFront();
        WindowFocus.activate(WindowFocus.hwndOf(dialog));
        search.requestFocusInWindow();
    }

    private void hide() {
        dialog.setVisible(false);
    }

    private void refresh() {
        List<Clip> items = history.filter(search.getText());
        model.clear();
        model.addAll(items);
        thumbnails.keySet().retainAll(items.stream()
                .filter(c -> c instanceof ImageClip).map(c -> ((ImageClip) c).id()).collect(Collectors.toSet()));
        if (!items.isEmpty()) {
            select(0);
        }
        updateCount(items.size());
        list.repaint(); // the empty-state text depends on the query
    }

    private void updateCount(int shown) {
        int total = history.size();
        if (search.getText().isBlank()) {
            count.setText(total == 1 ? "1 item" : String.format("%,d items", total));
        } else {
            count.setText(String.format("%,d of %,d", shown, total));
        }
    }

    private void move(int delta) {
        int size = model.size();
        if (size == 0) {
            return;
        }
        select(Math.max(0, Math.min(size - 1, list.getSelectedIndex() + delta)));
    }

    private void select(int i) {
        list.setSelectedIndex(i);
        list.ensureIndexIsVisible(i);
    }

    private int pageSize() {
        return Math.max(1, list.getVisibleRect().height / renderer.textRowHeight() - 1);
    }

    private void setHover(int index) {
        if (renderer.hoverIndex != index) {
            renderer.hoverIndex = index;
            list.repaint();
        }
    }

    /** Row under the point, or -1 (locationToIndex alone gives the last row below the end of the list). */
    private int rowAt(Point p) {
        int i = list.locationToIndex(p);
        return i >= 0 && list.getCellBounds(i, i).contains(p) ? i : -1;
    }

    private int visibleRowWidth(int index) {
        Rectangle cell = list.getCellBounds(index, index);
        Rectangle visible = list.getVisibleRect();
        return Math.min(cell.x + cell.width, visible.x + visible.width) - cell.x;
    }

    private void pasteSelected() {
        Clip clip = list.getSelectedValue();
        if (clip != null) {
            hide();
            Paster.paste(clip, target);
        }
    }

    /** Tooltip of a text row: the whole text (up to 2000 chars), or null if the row shows it all. */
    private String textTip(String s, int row) {
        if (renderer.titleFits(s, visibleRowWidth(row)) && !isMultiLine(s)) {
            return null;
        }
        return "<html><pre>" + escapeHtml(s.length() > 2000 ? s.substring(0, 2000) + "\n..." : s) + "</pre></html>";
    }

    private void placeNearMouse() {
        PointerInfo pi = MouseInfo.getPointerInfo();
        Point p = pi == null ? new Point(100, 100) : pi.getLocation();
        Rectangle screen = usableScreenAt(p);
        int w = dialog.getWidth();
        int h = dialog.getHeight();
        int x = Math.max(screen.x, Math.min(p.x, screen.x + screen.width - w));
        int y = Math.max(screen.y, Math.min(p.y, screen.y + screen.height - h));
        dialog.setLocation(x, y);
    }

    private static Rectangle usableScreenAt(Point p) {
        for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
            GraphicsConfiguration gc = device.getDefaultConfiguration();
            Rectangle b = gc.getBounds();
            if (b.contains(p)) {
                Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
                return new Rectangle(b.x + in.left, b.y + in.top,
                        b.width - in.left - in.right, b.height - in.top - in.bottom);
            }
        }
        return GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
    }

    private Icon thumbnail(ImageClip img) {
        return thumbnails.computeIfAbsent(img.id(), id -> new ThumbnailIcon(img, Theme.LEAD_WIDTH, Theme.LEAD_HEIGHT));
    }

    private static void paintEmptyState(Graphics g, JComponent c, String heading, String detail) {
        Theme.paintSmooth(g, g2 -> {
            Rectangle r = c.getVisibleRect();
            g2.setFont(Theme.TITLE.deriveFont(Font.BOLD, 14f));
            FontMetrics fh = g2.getFontMetrics();
            int y = r.y + r.height / 2 - 4;
            g2.setColor(Theme.colors().text());
            g2.drawString(heading, r.x + (r.width - fh.stringWidth(heading)) / 2, y);
            g2.setFont(Theme.TITLE);
            FontMetrics fd = g2.getFontMetrics();
            g2.setColor(Theme.colors().muted());
            g2.drawString(detail, r.x + (r.width - fd.stringWidth(detail)) / 2, y + fd.getHeight() + 4);
        });
    }

    private static boolean isMultiLine(String s) {
        String t = s.strip();
        return t.indexOf('\n') >= 0 || t.indexOf('\r') >= 0;
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** A text field that shows a grey hint while it is empty. */
    private static final class PlaceholderField extends JTextField {
        private final String placeholder;

        PlaceholderField(String placeholder) {
            this.placeholder = placeholder;
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (getText().isEmpty()) {
                Theme.paintSmooth(g, g2 -> {
                    g2.setFont(getFont());
                    g2.setColor(Theme.colors().placeholder());
                    Insets in = getInsets();
                    FontMetrics fm = g2.getFontMetrics();
                    int y = in.top + (getHeight() - in.top - in.bottom - fm.getHeight()) / 2 + fm.getAscent();
                    g2.drawString(placeholder, in.left + 1, y);
                });
            }
        }
    }

    /** A small magnifying glass drawn with Java 2D, so it looks the same at any scale. */
    private static final class SearchIcon implements Icon {
        private static final int SIZE = 16;

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Theme.paintSmooth(g, g2 -> {
                g2.setColor(Theme.colors().muted());
                g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.drawOval(x + 1, y + 1, 10, 10);
                g2.drawLine(x + 10, y + 10, x + 14, y + 14);
            });
        }

        @Override
        public int getIconWidth() {
            return SIZE;
        }

        @Override
        public int getIconHeight() {
            return SIZE;
        }
    }

    /** A tooltip showing an image, scaled down to TIP_MAX_WIDTH x TIP_MAX_HEIGHT, with its size below. */
    private static final class ImageToolTip extends JToolTip {

        ImageToolTip(ImageClip clip) {
            setLayout(new BorderLayout());
            JLabel label = new JLabel(clip.label(), SwingConstants.CENTER);
            label.setHorizontalTextPosition(SwingConstants.CENTER);
            label.setVerticalTextPosition(SwingConstants.BOTTOM);
            label.setIconTextGap(6);
            label.setFont(Theme.SMALL);
            label.setForeground(Theme.colors().muted());
            try {
                BufferedImage image = clip.image();
                Dimension d = ThumbnailIcon.fit(clip.width(), clip.height(), TIP_MAX_WIDTH, TIP_MAX_HEIGHT);
                boolean smaller = d.width < clip.width() || d.height < clip.height();
                label.setIcon(new ImageIcon(smaller ? ThumbnailIcon.scale(image, d.width, d.height) : image));
            } catch (RuntimeException e) {
                System.err.println("Cannot show " + clip + ": " + e);
            }
            add(label, BorderLayout.CENTER);
        }

        @Override
        public Dimension getPreferredSize() {
            return getLayout().preferredLayoutSize(this); // the label, plus the tooltip border's insets
        }

        @Override
        protected void paintComponent(Graphics g) {
            // background only: the tooltip UI would paint the (technical) tip text over the picture
            g.setColor(getBackground());
            g.fillRect(0, 0, getWidth(), getHeight());
        }
    }
}
