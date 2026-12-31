package com.liskovsoft.smartyoutubetv2.common.utils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Small display-only text normalisations shared by TV and the phone UI. */
public final class DisplayText {
    // "1.2m subscribers" / "1,2m subs" / "850m" -> capital M. Locales can hand us a lower-case
    // unit even though YouTube's own UI prints "M"; the app standardises on capital M.
    private static final Pattern LOWER_MILLIONS =
            Pattern.compile("(?u)(\\d(?:[.,]\\d+)?)\\s*m(?=\\s*(?:subscribers?|subs?\\b|$|[^\\p{L}]))",
                    Pattern.CASE_INSENSITIVE);

    private DisplayText() {
    }

    public static CharSequence fixMillions(CharSequence text) {
        if (text == null || text.length() == 0) {
            return text;
        }
        // Hot path: card binds call this for every meta line. An already-capitalised (or
        // million-free) string cannot match a lowercase unit, so skip the regex entirely.
        if (!containsLowercaseM(text)) {
            return text;
        }
        Matcher matcher = LOWER_MILLIONS.matcher(text);
        if (!matcher.find()) {
            return text;
        }
        StringBuffer out = new StringBuffer();
        do {
            matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group(1) + "M"));
        } while (matcher.find());
        matcher.appendTail(out);
        return out.toString();
    }

    private static boolean containsLowercaseM(CharSequence text) {
        for (int i = 0, n = text.length(); i < n; i++) {
            if (text.charAt(i) == 'm') {
                return true;
            }
        }
        return false;
    }

    public static String fixMillions(String text) {
        if (text == null || text.length() == 0) {
            return text;
        }
        CharSequence fixed = fixMillions((CharSequence) text);
        return fixed instanceof String ? (String) fixed : fixed.toString();
    }
}
