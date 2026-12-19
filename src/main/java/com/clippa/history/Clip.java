package com.clippa.history;

/** One entry of the clipboard history: text or an image. Immutable. */
public sealed interface Clip permits TextClip, ImageClip {

    /** True if this clip matches a search; {@code lowerQuery} is lower case and not blank. */
    boolean matches(String lowerQuery);
}
