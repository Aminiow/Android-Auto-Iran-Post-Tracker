package com.aminio.iranposttracker;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.util.ArrayList;
import java.util.List;

/**
 * Parsed "Additional details" (رسید پستی / postal receipt) returned by
 * {@code GET https://tracking.post.ir/Site/ParcelDetail?parcelCode=…}.
 *
 * <p>The upstream fragment is server rendered markup without a stable schema, and the brief does not
 * provide a success sample (only {@code SeeMoreDetails-Fail-PostTrack-Full.html}), so the reader is
 * intentionally tolerant: it harvests label/value pairs from the shapes the postal site is known to
 * use (tables, dl/dt/dd, two-column rows, ".d-flex" pairs, "label : value" text) instead of relying
 * on fixed css selectors. Unknown structures therefore still render as a readable list, and the
 * parser never throws — a future success sample only needs new keys in {@link #LABELS}.
 */
public final class Receipt {

    /** One harvested label/value pair. */
    public static final class Field {
        public final String label;
        public final String value;
        public Field(String label, String value) { this.label = label; this.value = value; }
        @Override public String toString() { return label + "=" + value; }
    }

    public final List<Field> fields = new ArrayList<>();
    public final List<Field> costs = new ArrayList<>();
    public final List<String> chips = new ArrayList<>();
    public String sender = "";
    public String receiver = "";
    public String origin = "";
    public String destination = "";
    public String acceptLine = "";
    public String total = "";
    public String plainText = "";

    /** True when nothing structured could be harvested (a plain failure sentence still has text). */
    public boolean isEmpty() {
        return fields.isEmpty() && costs.isEmpty() && chips.isEmpty()
                && sender.isEmpty() && receiver.isEmpty() && origin.isEmpty() && destination.isEmpty()
                && total.isEmpty();
    }

    /** Maximum harvested rows: a postal receipt never legitimately needs more than this. */
    private static final int LIMIT = 60;

    // label buckets ------------------------------------------------------------
    private static final String[] SENDER_KEYS = { "فرستنده", "فرستنده محترم", "فرستنده:", "فرستنده مرسوله", "sender" };
    private static final String[] RECEIVER_KEYS = { "گیرنده", "گيرنده", "آدرسي", "receiver", "address" };
    private static final String[] ORIGIN_KEYS = { "مرسل", "مبدأ", "شهر مبدأ", "afferent", "origin", "from" };
    private static final String[] DEST_KEYS = { "مقصد", "شهر مقصد", "مقصد مرسوله", "destination", "to" };
    private static final String[] COST_KEYS = { "هزینه", "هزينه", "اجرت", "عرفه", "کارمزد", "بیمه", "قیمت", "مبلغ", "postage", "fee", "charge", "cost" };
    private static final String[] TOTAL_KEYS = { "جمع", "مجموع", "قابل پرداخت", "مبلغ کل", "total" };
    private static final String[] ACCEPT_KEYS = { "قبول", "تاریخ قبول", "ثبت مرسوله", "accepted" };

    /** Parse a receipt fragment. Returns an empty (but non-null) receipt on unusable input. */
    public static Receipt parse(String html) {
        Receipt out = new Receipt();
        if (html == null || html.trim().isEmpty()) return out;
        Document doc;
        try {
            doc = Jsoup.parse(html);
        } catch (Exception e) {
            out.plainText = html.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
            return out;
        }
        doc.select("script,style,noscript,svg").remove();
        out.plainText = text(doc.body() == null ? doc : doc.body());

        // 1) acceptance headline (the site shows "قبول سه‌شنبه 17 آذر ماه 1405، ساعت 18:28")
        for (Element e : doc.select(".insight-accept, [class*=accept]")) {
            String t = text(e);
            if (!t.isEmpty()) { out.acceptLine = t; break; }
        }
        if (out.acceptLine.isEmpty()) {
            for (Element e : doc.getAllElements()) {
                String t = text(e);
                if (t.startsWith("قبول") && t.length() < 90) { out.acceptLine = t; break; }
            }
        }

        // 2) tabular shapes first: they carry the cleanest label/value pairs
        List<Field> pairs = new ArrayList<>();
        harvestTables(doc, pairs);
        harvestDefinitionLists(doc, pairs);
        harvestRowPairs(doc, pairs);
        harvestColonLines(doc, pairs);
        harvestChipsAndBadges(doc, out.chips);

        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Field f : pairs) {
            if (pairs.size() > LIMIT) break;
            String key = (f.label + "" + f.value).toLowerCase(java.util.Locale.ROOT);
            if (f.label.isEmpty() && f.value.isEmpty()) continue;
            if (!seen.add(key)) continue;
            routeOrCost(out, f);
        }
        return out;
    }

    private static void routeOrCost(Receipt out, Field f) {
        String label = f.label.toLowerCase(java.util.Locale.ROOT);
        String value = f.value;
        if (value.isEmpty()) return;
        if (containsAny(label, TOTAL_KEYS)) {
            if (out.total.isEmpty()) out.total = value;
            addField(out.costs, new Field(clean(f.label), value));
            return;
        }
        if (containsAny(label, COST_KEYS)) { addField(out.costs, new Field(clean(f.label), value)); return; }
        if (out.sender.isEmpty() && startsWithAny(label, SENDER_KEYS)) { out.sender = value; return; }
        if (out.receiver.isEmpty() && containsAny(label, RECEIVER_KEYS)) { out.receiver = value; return; }
        if (out.origin.isEmpty() && startsWithAny(label, ORIGIN_KEYS)) { out.origin = value; return; }
        if (out.destination.isEmpty() && startsWithAny(label, DEST_KEYS)) { out.destination = value; return; }
        addField(out.fields, f);
    }

    private static void addField(List<Field> list, Field f) {
        if (list.size() < LIMIT) list.add(new Field(clean(f.label), clean(f.value)));
    }

    private static void harvestTables(Document doc, List<Field> pairs) {
        for (Element table : doc.select("table")) {
            for (Element row : table.select("tr")) {
                Elements cells = row.select("th,td");
                if (cells.size() < 2) continue;
                String label = text(cells.first());
                String value = text(cells.get(cells.size() - 1));
                if (label.isEmpty() || value.isEmpty() || label.equals(value)) continue;
                pairs.add(new Field(label, value));
            }
        }
    }

    private static void harvestDefinitionLists(Document doc, List<Field> pairs) {
        Elements terms = doc.select("dt");
        Elements values = doc.select("dd");
        int n = Math.min(terms.size(), values.size());
        for (int i = 0; i < n; i++) {
            String label = text(terms.get(i)), value = text(values.get(i));
            if (!label.isEmpty() && !value.isEmpty()) pairs.add(new Field(label, value));
        }
    }

    /**
     * Any element that holds exactly two meaningful children where the first one is a short leaf
     * (span / strong / label / td …) and the second carries the payload. That covers the receipt
     * markup, bootstrap rows and definition-style divs without a fixed selector list.
     */
    private static void harvestRowPairs(Document doc, List<Field> pairs) {
        for (Element row : doc.getAllElements()) {
            String tag = row.tagName();
            if (tag.equals("html") || tag.equals("body") || tag.equals("table") || tag.equals("thead")
                    || tag.equals("tbody") || tag.equals("ul") || tag.equals("ol") || tag.equals("dl")
                    || tag.equals("form") || tag.equals("script") || tag.equals("style")) continue;
            if (row.parent() != null && row.parent().attr("class").contains("receipt-chips")) continue;
            String own = ownText(row);
            if (!own.isEmpty() && indexOfColon(own) > 0) continue;
            List<Element> kids = meaningfulChildren(row);
            if (kids.size() != 2) continue;
            Element head = kids.get(0), tail = kids.get(1);
            if (!leafish(head) || !leafish(tail)) continue;
            String label = text(head), value = text(tail);
            if (label.isEmpty() || value.isEmpty() || label.equals(value)) continue;
            if (label.length() > 48 || value.length() > 200) continue;
            pairs.add(new Field(label, value));
        }
    }

    /** A label/value child must be a leaf or a plain inline wrapper, never a nested block. */
    private static boolean leafish(Element e) {
        if (e.children().size() == 0) return true;
        String tag = e.tagName();
        return tag.equals("span") || tag.equals("b") || tag.equals("strong") || tag.equals("i")
                || tag.equals("small") || tag.equals("label") || tag.equals("a") || tag.equals("em");
    }

    /** Plain "برند : 1,200 ریال" paragraphs, with either latin or persian colon. */
    private static void harvestColonLines(Document doc, List<Field> pairs) {
        for (Element e : doc.getAllElements()) {
            if (e.children().size() > 2) continue;
            String t = text(e);
            int cut = indexOfColon(t);
            if (cut <= 0 || cut > 44) continue;
            String label = t.substring(0, cut).trim();
            String value = t.substring(cut + 1).trim();
            if (label.isEmpty() || value.isEmpty() || label.contains(" ") && label.length() > 40) continue;
            pairs.add(new Field(label, value));
        }
    }

    private static void harvestChipsAndBadges(Document doc, List<String> chips) {
        for (Element e : doc.select(".badge, .chip, .receipt-chips span, [class*=chip] span, [class*=badge]")) {
            String t = text(e);
            if (t.isEmpty() || t.length() > 60 || chips.size() >= 16) continue;
            if (!chips.contains(t)) chips.add(t);
        }
    }

    private static List<Element> meaningfulChildren(Element row) {
        List<Element> kids = new ArrayList<>();
        for (Element child : row.children()) {
            if (child.tagName().equalsIgnoreCase("script")) continue;
            if (child.select("input,button,select").size() > 0) continue;
            if (text(child).isEmpty()) continue;
            kids.add(child);
        }
        if (kids.isEmpty() && row.textNodes().size() > 0) kids.add(row);
        return kids;
    }

    /** Text of the element excluding its children. */
    private static String ownText(Element e) {
        StringBuilder sb = new StringBuilder();
        for (org.jsoup.nodes.TextNode node : e.textNodes()) sb.append(node.text());
        return clean(sb.toString());
    }

    private static String text(Element e) {
        return e == null ? "" : clean(e.text());
    }

    private static int indexOfColon(String value) {
        int a = value.indexOf(':');
        int b = value.indexOf('：');
        int c = value.indexOf('﹕');
        int best = -1;
        for (int i : new int[] { a, b, c }) if (i >= 0 && (best < 0 || i < best)) best = i;
        return best;
    }

    private static boolean startsWithAny(String value, String[] keys) {
        for (String key : keys) if (value.startsWith(key)) return true;
        return false;
    }

    private static boolean containsAny(String value, String[] keys) {
        for (String key : keys) if (value.contains(key)) return true;
        return false;
    }

    private static String clean(String value) {
        if (value == null) return "";
        return value.replace('‌', ' ').replace('​', ' ').replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
    }

    // ------------------------------------------------------------------ store --
    /** Compact, ascii-only encoding so the receipt survives in one SQLite TEXT column. */
    public String encode() {
        StringBuilder sb = new StringBuilder();
        append(sb, "accept", acceptLine);
        append(sb, "from", origin);
        append(sb, "to", destination);
        append(sb, "sender", sender);
        append(sb, "receiver", receiver);
        append(sb, "total", total);
        for (Field f : fields) append(sb, "f", f.label + "\u001f" + f.value);
        for (Field f : costs) append(sb, "c", f.label + "\u001f" + f.value);
        for (String c : chips) append(sb, "h", c);
        append(sb, "text", plainText);
        return sb.toString();
    }

    private static void append(StringBuilder sb, String tag, String value) {
        if (value == null || value.isEmpty()) return;
        sb.append(tag).append('\u001e').append(value.replace('\n', ' ')).append('\u001d');
    }

    public static Receipt decode(String stored) {
        Receipt r = new Receipt();
        if (stored == null || stored.isEmpty()) return r;
        for (String chunk : stored.split("\u001d")) {
            int cut = chunk.indexOf('\u001e');
            if (cut <= 0) continue;
            String tag = chunk.substring(0, cut), value = chunk.substring(cut + 1);
            switch (tag) {
                case "accept": r.acceptLine = value; break;
                case "from": r.origin = value; break;
                case "to": r.destination = value; break;
                case "sender": r.sender = value; break;
                case "receiver": r.receiver = value; break;
                case "total": r.total = value; break;
                case "text": r.plainText = value; break;
                case "f": case "c": {
                    String[] pair = value.split("\u001f", -1);
                    String label = pair.length > 0 ? pair[0] : "";
                    String v2 = pair.length > 1 ? pair[1] : "";
                    if ("f".equals(tag)) r.fields.add(new Field(label, v2)); else r.costs.add(new Field(label, v2));
                    break;
                }
                case "h": r.chips.add(value); break;
                default: break;
            }
        }
        return r;
    }

    /**
     * Text used by the "copy receipt" action. v16: this now carries every harvested detail —
     * sender, receiver, route, all label/value fields, costs, the total and the tag chips — so a
     * single copy captures the whole receipt.
     */
    public String asText() {
        StringBuilder sb = new StringBuilder();
        if (!acceptLine.isEmpty()) sb.append(acceptLine).append('\n');
        if (!origin.isEmpty() || !destination.isEmpty()) sb.append(origin).append(" → ").append(destination).append('\n');
        if (!sender.isEmpty()) sb.append(sender).append('\n');
        if (!receiver.isEmpty()) sb.append(receiver).append('\n');
        for (Field f : fields) sb.append(f.label).append(": ").append(f.value).append('\n');
        for (Field f : costs) sb.append(f.label).append(": ").append(f.value).append('\n');
        if (!total.isEmpty()) sb.append("* ").append(total).append('\n');
        if (!chips.isEmpty()) sb.append(String.join("  ", chips)).append('\n');
        if (sb.length() == 0) sb.append(plainText);
        return sb.toString().trim();
    }
}
