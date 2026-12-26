package com.aminio.iranposttracker;

/**
 * Input validation for postal numbers. Pure java: unit-tested on the JVM (see app/src/test).
 *
 * <p>Digits typed on a Persian keyboard arrive as Arabic-Indic characters (۰-۹ / ٠-٩). The website
 * normalises them client side with {@code normalizeDigits()}, so the app does the same before any
 * comparison, and the value that gets stored is always ASCII.
 */
public final class Valid {

    private Valid() {}

    /** Convert Persian / Arabic digits to ASCII and drop every non-digit character. */
    public static String digits(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= '0' && c <= '9') { out.append(c); continue; }
            int fa = faDigit(c);
            if (fa >= 0) out.append((char) ('0' + fa));
        }
        return out.toString();
    }

    private static int faDigit(char c) {
        if (c >= '۰' && c <= '۹') return c - '۰';          // Extended Arabic-Indic (Persian)
        if (c >= '٠' && c <= '٩') return c - '٠';          // Arabic-Indic
        return -1;
    }

    /** Iran Post tracking numbers are exactly 13, 14 or 24 digits (same rule as tracking.post.ir). */
    public static boolean isTrackingCode(String raw) {
        String d = digits(raw);
        return d.length() == 13 || d.length() == 14 || d.length() == 24;
    }

    /** Any length, digits only, 13..24: used only for the "add" guard rail while typing. */
    public static boolean looksLikeCode(String raw) {
        String d = digits(raw);
        return d.length() >= 13 && d.length() <= 24;
    }

    /** Customer mobile: exactly 11 digits and starts with 09, no country code (see PromptOfUpdateToV9 §2). */
    public static boolean isMobile(String raw) {
        String d = digits(raw);
        return d.length() == 11 && d.startsWith("09");
    }

    /** True while the user is still typing a possibly valid mobile (shorter than 11, right prefix). */
    public static boolean looksLikeMobile(String raw) {
        String d = digits(raw);
        return d.isEmpty() || (d.startsWith("09") && d.length() <= 11);
    }

    /** Display form 09xx xxx xxxx; never used for requests. */
    public static String formatMobile(String raw) {
        String d = digits(raw);
        if (d.length() != 11) return d;
        return d.substring(0, 4) + " " + d.substring(4, 7) + " " + d.substring(7);
    }

    /** Privacy form used when the user chose not to display the number. */
    public static String maskMobile(String raw) {
        String d = digits(raw);
        if (d.length() != 11) return d;
        return d.substring(0, 4) + "•••" + d.substring(7);
    }

    /** Passcodes: at least 4 characters, as in v7/v8. */
    public static boolean isPasscode(String value) {
        return value != null && value.trim().length() >= 4;
    }
}
