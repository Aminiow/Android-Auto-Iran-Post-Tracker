package com.aminio.iranposttracker;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Iran Post event text to canonical status.
 *
 * <p>The tables and the matching rules below are the ones documented in the v9 brief (§3, "Status
 * mapping and filtering"). They are preserved verbatim from the working website implementation:
 * Persian text is normalised (zero-width-joiner replaced by a space, whitespace collapsed) and the
 * <b>first</b> matching rule wins, so the order of {@link #STATUS_RULES} is significant.
 *
 * <p>On top of that mapping the helper also projects a status onto the four visual stages of the
 * postal site (قبول → آماده‌سازی → رهسپاری → توزیع), which the redesigned timeline / stepper uses.
 */
public final class StatusMapper {

    /** Persian event phrase → canonical English status name. */
    public static final Map<String, String> STATUS_MAPPING = new LinkedHashMap<>();

    /** Ordered keyword rules; the first hit decides the status. */
    public static final String[][] STATUS_RULES = {
            {"مرسوله تحویل گیرنده گردیده است", "Delivered"},
            {"مرسوله جهت توزیع تحویل نامه رسان شده است", "Out for Delivery"},
            {"ورود مرسوله از دفتر پستی", "Entering"},
            {"ورود مرسوله به منطقه پستی", "Arrived at Facility"},
            {"آماده سازی مرسوله جهت ارسال", "Preparing"},
            {"بارگیری جهت ارسال", "Dispatched"},
            {"مرسوله به منطقه پستی", "In Transit"},
            {"قبول مرسوله", "Package Registered"},
    };

    static {
        STATUS_MAPPING.put("قبول مرسوله", "Package Registered");
        STATUS_MAPPING.put("ورود مرسوله از دفتر پستی", "Entering");
        STATUS_MAPPING.put("آماده سازی مرسوله جهت ارسال", "Preparing");
        STATUS_MAPPING.put("بارگیری جهت ارسال", "Dispatched");
        STATUS_MAPPING.put("رهسپار شد", "In Transit");
        STATUS_MAPPING.put("ورود مرسوله به منطقه پستی", "Arrived at Destination Facility");
        STATUS_MAPPING.put("مرسوله جهت توزیع تحویل نامه رسان شده است", "Out for Delivery");
        STATUS_MAPPING.put("مرسوله تحویل گیرنده گردیده است", "Delivered");
    }

    /** Canonical statuses. {@link #UNKNOWN} keeps the website's literal "Unknown" value. */
    public static final String PACKAGE_REGISTERED = "Package Registered";
    public static final String ENTERING = "Entering";
    public static final String PREPARING = "Preparing";
    public static final String DISPATCHED = "Dispatched";
    public static final String IN_TRANSIT = "In Transit";
    public static final String ARRIVED = "Arrived at Facility";
    public static final String OUT_FOR_DELIVERY = "Out for Delivery";
    public static final String DELIVERED = "Delivered";
    public static final String UNKNOWN = "Unknown";

    /** The four stages shown by the stepper. */
    public static final int STEP_NONE = -1;
    public static final int STEP_ACCEPT = 0;
    public static final int STEP_PREPARE = 1;
    public static final int STEP_TRANSIT = 2;
    public static final int STEP_DELIVER = 3;

    private StatusMapper() {}

    /** Zero-width-joiner → space, then collapse runs of whitespace (identical to the website). */
    public static String normalize(String text) {
        if (text == null) return "";
        String out = text.replace('‌', ' ').replace('​', ' ');
        return out.trim().replaceAll("\\s+", " ");
    }

    /** Same semantics as the reference {@code get_status(description)}. */
    public static String getStatus(String description) {
        String normalized = normalize(description);
        for (String[] rule : STATUS_RULES) {
            if (normalized.contains(normalize(rule[0]))) return rule[1];
        }
        // The website keeps a couple of phrases only in STATUS_MAPPING (e.g. رهسپار شد).
        for (Map.Entry<String, String> entry : STATUS_MAPPING.entrySet()) {
            if (normalized.contains(normalize(entry.getKey()))) return canonical(entry.getValue());
        }
        return UNKNOWN;
    }

    /** STATUS_MAPPING uses "Arrived at Destination Facility"; the rules use the short form. */
    private static String canonical(String value) {
        return "Arrived at Destination Facility".equals(value) ? ARRIVED : value;
    }

    /** Stage index (0..3) for a canonical status, or {@link #STEP_NONE}. */
    public static int stepForStatus(String status) {
        if (status == null) return STEP_NONE;
        if (PACKAGE_REGISTERED.equals(status)) return STEP_ACCEPT;
        if (ENTERING.equals(status) || PREPARING.equals(status)) return STEP_PREPARE;
        if (DISPATCHED.equals(status) || IN_TRANSIT.equals(status) || ARRIVED.equals(status)) return STEP_TRANSIT;
        if (OUT_FOR_DELIVERY.equals(status) || DELIVERED.equals(status)) return STEP_DELIVER;
        return STEP_NONE;
    }

    /** Convenience: raw event line → stage index. */
    public static int stepForDescription(String description) {
        return stepForStatus(getStatus(description));
    }

    /** Delivery detection, including the legacy "✓ " marker written by the tracker. */
    public static boolean isDelivered(String text) {
        String value = normalize(text);
        if (value.isEmpty()) return false;
        if (value.startsWith("✓")) return true;
        String lower = value.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("delivered") || value.contains("تحویل گیرنده") || value.contains("تحویل به گیرنده")
                || value.contains("تحویل داده شد") || value.contains("تحویل گردید") || value.contains("تحویل شد")
                || DELIVERED.equals(getStatus(value));
    }

    /** The acceptance stage is the only one that needs a mobile number for its receipt. */
    public static boolean isRegistered(String description) {
        return PACKAGE_REGISTERED.equals(getStatus(description));
    }

    /** newest-first "desc | time | place" lines stored by {@link Tracker}. */
    public static String firstLine(String events) {
        if (events == null) return "";
        String trimmed = events.trim();
        if (trimmed.isEmpty()) return "";
        return trimmed.split("\\r?\\n")[0];
    }

    /** Jalali month names in calendar order (Farvardin … Esfand). */
    private static final String[] JALALI_MONTHS = {
            "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
            "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
    };

    /**
     * Comparable key for a Jalali "… 28 آذر ماه 1405 - 12:55" when string: year·month·day·hour·minute.
     * Returns {@link Long#MIN_VALUE} when nothing parseable is present so callers can ignore the row.
     */
    public static long jalaliKey(String when) {
        String v = normalize(when);
        if (v.isEmpty()) return Long.MIN_VALUE;
        int mah = v.indexOf("ماه");
        String head = mah > 0 ? v.substring(0, mah).trim() : v;
        int month = 0;
        for (int i = 0; i < JALALI_MONTHS.length; i++) {
            if (head.endsWith(JALALI_MONTHS[i])) { month = i + 1; break; }
        }
        String beforeMonth = month > 0 ? head.substring(0, head.length() - JALALI_MONTHS[month - 1].length()).trim() : head;
        int day = 0;
        java.util.regex.Matcher dm = java.util.regex.Pattern.compile("(\\d{1,2})\\s*$").matcher(beforeMonth);
        if (dm.find()) day = Integer.parseInt(dm.group(1));
        int year = 0;
        java.util.regex.Matcher ym = java.util.regex.Pattern.compile("(\\d{4})").matcher(v);
        if (ym.find()) year = Integer.parseInt(ym.group(1));
        int hour = 0, minute = 0;
        java.util.regex.Matcher tm = java.util.regex.Pattern.compile("(\\d{1,2}):(\\d{2})").matcher(v);
        if (tm.find()) { hour = Integer.parseInt(tm.group(1)); minute = Integer.parseInt(tm.group(2)); }
        if (year == 0 && month == 0 && day == 0) return Long.MIN_VALUE;
        return (((long) year * 100 + month) * 100 + day) * 10000L + hour * 100 + minute;
    }

    /** The chronologically newest event line (max Jalali date), falling back to the first line. */
    public static String latestLine(String events) {
        if (events == null) return "";
        String best = "";
        long bestKey = Long.MIN_VALUE;
        for (String line : events.trim().split("\\r?\\n")) {
            if (line.trim().isEmpty()) continue;
            if (best.isEmpty()) best = line;
            long key = jalaliKey(parts(line)[1]);
            if (key > bestKey) { bestKey = key; best = line; }
        }
        return best;
    }

    /** The chronologically oldest event line (the acceptance), falling back to the first line. */
    public static String acceptLine(String events) {
        if (events == null) return "";
        String best = "";
        long bestKey = Long.MAX_VALUE;
        for (String line : events.trim().split("\\r?\\n")) {
            if (line.trim().isEmpty()) continue;
            if (best.isEmpty()) best = line;
            long key = jalaliKey(parts(line)[1]);
            if (key != Long.MIN_VALUE && key < bestKey) { bestKey = key; best = line; }
        }
        return best;
    }

    /** Split one stored event line into {description, when, place}. */
    public static String[] parts(String line) {
        String[] a = (line == null ? "" : line).split("\\s*\\|\\s*", -1);
        String desc = a.length > 0 ? a[0].trim() : "";
        String when = a.length > 1 ? a[1].trim() : "";
        String where = a.length > 2 ? a[2].trim() : "";
        return new String[] { desc, when, where };
    }

    /** "1405-09-17 18:28 - 18:31" → {"1405-09-17", "18:28 - 18:31"} (site splits on the last " - "). */
    public static String[] splitWhen(String when) {
        String value = when == null ? "" : when.trim();
        int cut = value.lastIndexOf(" - ");
        if (cut > 0) return new String[] { value.substring(0, cut).trim(), value.substring(cut + 3).trim() };
        return new String[] { value, "" };
    }

    /** Newest stage reached across all stored events; -1 when nothing is known. */
    public static int reachedStep(String events) {
        int reached = STEP_NONE;
        if (events == null) return reached;
        for (String line : events.trim().split("\\r?\\n")) {
            if (line.trim().isEmpty()) continue;
            int step = stepForDescription(parts(line)[0]);
            if (step > reached) reached = step;
        }
        return reached;
    }
}
