package com.clippa.history;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/** Clipboard history (text and images), newest first. Thread-safe. */
public final class ClipHistory {

    private final List<Clip> items = new ArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final int maxItems;
    private final int maxImages;

    /**
     * @param maxItems  most entries kept in all
     * @param maxImages most image entries kept (images are large); the oldest go first
     */
    public ClipHistory(int maxItems, int maxImages) {
        this.maxItems = maxItems;
        this.maxImages = maxImages;
    }

    /** Adds text on top; an existing equal entry is moved to the top instead of duplicated. */
    public void add(String text) {
        if (text != null) {
            add(new TextClip(text));
        }
    }

    /** Adds a clip on top; an existing equal entry is moved to the top instead of duplicated. */
    public void add(Clip clip) {
        if (!isUsable(clip)) {
            return;
        }
        synchronized (this) {
            if (!items.isEmpty() && items.get(0).equals(clip)) {
                return;
            }
            items.remove(clip);
            items.add(0, clip);
            trim();
        }
        fireChanged();
    }

    /** Replaces the content without notifying listeners (used when loading from disk). */
    public synchronized void setAll(List<Clip> loaded) {
        items.clear();
        for (Clip c : loaded) {
            if (isUsable(c) && !items.contains(c)) {
                items.add(c);
            }
        }
        trim();
    }

    public void clear() {
        synchronized (this) {
            items.clear();
        }
        fireChanged();
    }

    public synchronized List<Clip> snapshot() {
        return new ArrayList<>(items);
    }

    public synchronized int size() {
        return items.size();
    }

    /** Items matching the query, case-insensitive. Blank query returns everything. */
    public List<Clip> filter(String query) {
        List<Clip> all = snapshot();
        if (query == null || query.isBlank()) {
            return all;
        }
        String q = query.toLowerCase(Locale.ROOT);
        return all.stream().filter(c -> c.matches(q)).toList();
    }

    public void addListener(Runnable listener) {
        listeners.add(listener);
    }

    private static boolean isUsable(Clip clip) {
        return clip != null && !(clip instanceof TextClip t && t.text().isBlank());
    }

    /** Drops the oldest images over maxImages, then the oldest items over maxItems. */
    private void trim() {
        int images = 0;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i) instanceof ImageClip && ++images > maxImages) {
                items.remove(i--);
            }
        }
        while (items.size() > maxItems) {
            items.remove(items.size() - 1);
        }
    }

    private void fireChanged() {
        for (Runnable l : listeners) {
            l.run();
        }
    }
}
