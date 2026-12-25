package com.baari.common;

import java.util.regex.Pattern;

/**
 * Cleans text that a stranger typed and staff will read. Removes characters nobody can see: control
 * characters (PostgreSQL refuses a NUL byte) and the marks that reverse the writing direction, with
 * which a name could garble the rest of its line on the staff console. The joiners Hindi needs
 * (U+200C, U+200D) stay.
 */
public final class PlainText {

    private static final Pattern INVISIBLE = Pattern.compile("[\\p{Cc}\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]");

    private PlainText() {}

    public static String clean(String text) {
        return INVISIBLE.matcher(text).replaceAll("").strip();
    }
}
