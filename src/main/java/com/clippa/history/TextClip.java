package com.clippa.history;

import java.util.Locale;
import java.util.Objects;

/** A text clip. */
public record TextClip(String text) implements Clip {

    public TextClip {
        Objects.requireNonNull(text, "text");
    }

    @Override
    public boolean matches(String lowerQuery) {
        return text.toLowerCase(Locale.ROOT).contains(lowerQuery);
    }
}
