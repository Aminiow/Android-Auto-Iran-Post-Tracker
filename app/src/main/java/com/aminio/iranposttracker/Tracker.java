package com.aminio.iranposttracker;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/** Standalone Iran Post tracker. CAPTCHA is always entered by the user. */
final class Tracker {
    static final String SITE = "https://tracking.post.ir/New";
    static final String BASE = "https://tracking.post.ir";
    static final String VERIFY_URL = BASE + "/Site/VerifyParcelMobile";
    static final String DETAIL_URL = BASE + "/Site/ParcelDetail";
    static final String UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36";
    static final int TIMEOUT = 25000;
    /** Seconds a postal CAPTCHA stays usable; also drives the UI countdown. */
    static final long CAPTCHA_TTL = 60000L;

    static final ConcurrentHashMap<Long, Pending> PENDING = new ConcurrentHashMap<>();
    /** Parcels whose event list changed during the last run; drives the "New" badge. */
    static final java.util.Set<Long> UPDATED = java.util.Collections.newSetFromMap(new ConcurrentHashMap<Long, Boolean>());
    private static final Object RUN_LOCK = new Object();

    static final class Pending { Connection session; Document page; byte[] image; String type; long parcelId; long expiresAt; }
    static final class Report { int success, failed, skipped; }

    // ------------------------------------------------------- progress + re-entrancy --
    /** Phase of a single parcel inside a running batch. */
    static final String PH_LEFT = "left", PH_PROCESSING = "processing", PH_DONE = "done",
            PH_FAILED = "failed", PH_SKIPPED = "skipped", PH_EXPIRED = "expired", PH_INVALID = "invalid";

    static final class ProgressItem {
        final long id; final String name; volatile String phase;
        ProgressItem(long id, String name) { this.id = id; this.name = name; this.phase = PH_LEFT; }
    }

    interface ProgressListener { void onProgress(); }

    /**
     * Only one batch runs at a time. A second request — manual "track all" or the hourly job — is
     * ignored rather than queued, so neither can interrupt the other mid-run.
     */
    private static volatile boolean running = false;
    private static volatile ProgressListener progressListener;
    static final java.util.List<ProgressItem> PROGRESS =
            java.util.Collections.synchronizedList(new java.util.ArrayList<ProgressItem>());
    private static volatile int current = -1;

    static boolean isRunning() { return running; }
    static void setProgressListener(ProgressListener l) { progressListener = l; }
    static int currentProgress() { return current; }

    /** Notifies the UI (if attached) that the batch state changed. Safe off the main thread. */
    static void fireProgress() { ProgressListener l = progressListener; if (l != null) l.onProgress(); }

    // ------------------------------------------------------------ extra details --
    /** Why the "see more details" lookup stopped. */
    static final int OK = 0, NEED_MOBILE = 1, NETWORK = 2, NOT_FOUND = 3, EXPIRED = 4, REJECTED = 5, EMPTY = 6;

    // --------------------------------------- search-POST rejection classification --
    /** Mirrors the reference (Flask) classify_rejection over the postal search answer. */
    static final int REJ_NONE = 0, REJ_INVALID = 1, REJ_EXPIRED = 2, REJ_WRONG_CAPTCHA = 3;
    static final String STATUS_EXPIRED = "Expired · postal data is no longer available";
    static final String STATUS_INVALID = "Invalid · tracking number was rejected";

    /**
     * A parcel is terminal (never tracked again, never notified) once it is delivered, expired or
     * invalid. Shared by the batch skip, the card button and the hourly-job lifecycle.
     */
    static boolean isTerminal(String status, String events) {
        String s = status == null ? "" : status.toLowerCase(Locale.ROOT);
        return (status != null && status.startsWith("✓"))
                || StatusMapper.isDelivered(events)
                || s.contains("expired") || s.contains("invalid")
                || (status != null && (status.contains("منقضی") || status.contains("نامعتبر")));
    }

    /**
     * Writes a parcel's status, but never downgrades a terminal one (delivered / expired / invalid) to a
     * transient label such as "Connection failed" or "CAPTCHA required". Terminal is sticky: once a
     * number is known finished, a later network blip must not resurrect its track button or re-queue it.
     */
    private static void updateStatus(Store store, Store.Parcel p, String newStatus) {
        if (isTerminal(p.status, p.events) && !isTerminal(newStatus, null)) return;
        store.update(p.id, "status", newStatus);
    }
    private static final String[] INVALID_PATS = {
            "نامعتبر", "یافت نشد", "وجود ندارد", "اشتباه است",
            "مرسوله ای با این مشخصات", "مرسوله‌ای با این مشخصات" };
    private static final java.util.regex.Pattern EXPIRED_CODE =
            java.util.regex.Pattern.compile("\\b1002\\b");

    /**
     * Scan a search response for an expired / invalid / wrong-captcha rejection. Prefers the
     * {@code #resultsHost} region (where the site renders results and inline errors) and falls back
     * to the whole body, which also covers the JSON {@code {"message": …}} the site returns on 400.
     */
    static int classifyRejection(Document doc) {
        if (doc == null) return REJ_NONE;
        Element host = doc.getElementById("resultsHost");
        String text = StatusMapper.normalize(host != null && !host.text().trim().isEmpty()
                ? host.text() : doc.text());
        if (text.isEmpty()) return REJ_NONE;
        if (text.contains("شش ماه") || EXPIRED_CODE.matcher(text).find()) return REJ_EXPIRED;
        boolean captchaContext = text.contains("کد امنیتی") || text.contains("کپچا");
        for (String p : INVALID_PATS) {
            if (text.contains(p)) {
                // "کد امنیتی نامعتبر" is a wrong-captcha retry, not a bad tracking number.
                if (captchaContext && p.equals("نامعتبر")) return REJ_WRONG_CAPTCHA;
                return REJ_INVALID;
            }
        }
        if (captchaContext) return REJ_WRONG_CAPTCHA;
        return REJ_NONE;
    }

    static final class Details {
        int reason = OK;
        String message = "";
        String html = "";
        Receipt receipt = new Receipt();
        boolean ok() { return reason == OK; }
    }

    /**
     * Unlocks and downloads the acceptance receipt for a parcel: the site requires the customer
     * mobile first ({@code POST /Site/VerifyParcelMobile}) before {@code GET /Site/ParcelDetail}
     * answers. Runs off the main thread; never touches views.
     */
    static Details details(Context context, Store store, Store.Parcel parcel, String mobileOverride) {
        Details out = new Details();
        String mobile = Valid.digits(mobileOverride != null && !mobileOverride.isEmpty() ? mobileOverride : parcel.mobile);
        if (!Valid.isMobile(mobile)) { out.reason = NEED_MOBILE; return out; }
        try {
            Connection session = Jsoup.newSession().timeout(TIMEOUT).userAgent(UA);
            Document page = session.newRequest().url(SITE + "?id=" + parcel.code).get();
            String token = antiforgery(page);

            Connection.Response verify = session.newRequest(VERIFY_URL)
                    .method(Connection.Method.POST)
                    .referrer(SITE + "?id=" + parcel.code)
                    .header("X-Requested-With", "XMLHttpRequest")
                    .header("Accept", "application/json, text/javascript, */*; q=0.01")
                    .header("RequestVerificationToken", token)
                    .ignoreHttpErrors(true).ignoreContentType(true)
                    .data("parcelCode", parcel.code)
                    .data("mobile", mobile)
                    .execute();

            int status = verify.statusCode();
            String body = verify.body() == null ? "" : verify.body();
            if (status >= 400 || looksRejected(body)) {
                out.message = jsonMessage(body);
                out.reason = classifyFailure(body) == 0 ? REJECTED : classifyFailure(body);
                store.log("Details rejected", parcel.code + " · HTTP " + status + " · " + shortHead(body),
                        false, Store.LV_WARNING, Codes.DETAILS_HTTP_REJECT);
                return out;
            }

            Connection.Response detail = session.newRequest(DETAIL_URL)
                    .data("parcelCode", parcel.code)
                    .referrer(SITE + "?id=" + parcel.code)
                    .header("X-Requested-With", "XMLHttpRequest")
                    .ignoreHttpErrors(true).ignoreContentType(true)
                    .execute();
            String html = detail.body() == null ? "" : detail.body();
            int dstatus = detail.statusCode();
            if (dstatus >= 400) {
                out.message = jsonMessage(html);
                out.reason = classifyFailure(html) == 0 ? (dstatus == 404 ? NOT_FOUND : NETWORK) : classifyFailure(html);
                store.log("Details unavailable", parcel.code + " · HTTP " + dstatus + " · " + shortHead(html),
                        false, Store.LV_WARNING, Codes.DETAILS_HTTP_UNAVAIL);
                return out;
            }
            Receipt receipt = Receipt.parse(html);
            if (receipt.isEmpty()) {
                out.reason = classifyFailure(html) == 0 ? NOT_FOUND : classifyFailure(html);
                out.message = plainHead(html);
                store.log("Details empty", parcel.code + " · the postal answer carried no readable fields",
                        false, Store.LV_WARNING, Codes.DETAILS_EMPTY);
                return out;
            }
            out.html = html;
            out.receipt = receipt;
            store.saveReceipt(parcel.id, receipt.encode(), System.currentTimeMillis());
            parcel.receipt = receipt.encode();
            parcel.receiptTime = System.currentTimeMillis();
            store.log("Details unlocked", parcel.code + " · postal receipt fetched",
                    false, Store.LV_INFO, Codes.DETAILS_OK);
            if (context != null) notifyDetails(context, parcel);
            return out;
        } catch (Exception e) {
            out.reason = NETWORK;
            out.message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            store.log("Details failed", parcel.code + " · " + out.message,
                    false, Store.LV_CRITICAL, Codes.DETAILS_NET_FAIL);
            return out;
        }
    }

    private static String antiforgery(Document page) {
        if (page == null) return "";
        Element input = page.selectFirst("input[name=__RequestVerificationToken]");
        return input == null ? "" : input.attr("value");
    }

    /** Value of a form control; jsoup returns "" for a &lt;select&gt;, so resolve the option here. */
    static String value(Element input) {
        if (input == null) return "";
        if (input.tagName().equalsIgnoreCase("select")) {
            Element chosen = input.selectFirst("option[selected]");
            if (chosen == null) chosen = input.selectFirst("option");
            return chosen == null ? input.attr("value") : chosen.attr("value");
        }
        return input.val();
    }

    /** Token helper kept public so tests and future screens can reuse the same rule. */
    static String antiforgeryToken(String html) { return antiforgery(Jsoup.parse(html == null ? "" : html)); }

    private static boolean looksRejected(String body) {
        String value = body == null ? "" : body.toLowerCase(Locale.ROOT);
        return value.contains("\"success\":false") || value.contains("\"succeeded\":false")
                || value.contains("\"isvalid\":false") || value.contains("\"error\"");
    }

    private static int classifyFailure(String body) {
        String value = StatusMapper.normalize(body);
        String lower = value.toLowerCase(Locale.ROOT);
        if (value.contains("شش ماه") || value.contains("6 ماه") || lower.contains("1002") || lower.contains("expired")) return EXPIRED;
        if (value.contains("یافت نشد") || value.contains("پیدا نشد") || lower.contains("not found") || lower.contains("no record")) return NOT_FOUND;
        if (value.contains("نامعتبر") || value.contains("اشتباه") || lower.contains("invalid")) return REJECTED;
        return 0;
    }

    private static String jsonMessage(String body) {
        if (body == null) return "";
        int cut = body.indexOf("\"message\"");
        if (cut < 0) return plainHead(body);
        int from = body.indexOf(':', cut);
        if (from < 0) return "";
        int open = body.indexOf('"', from);
        if (open < 0) return "";
        int close = body.indexOf('"', open + 1);
        if (close < 0) return "";
        return unescapeJson(body.substring(open + 1, close));
    }

    /** Decode common JSON string escapes (incl. \\uXXXX) so Persian text is matched literally. */
    static String unescapeJson(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                switch (n) {
                    case 'u':
                        if (i + 4 < s.length()) {
                            try { out.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; }
                            catch (NumberFormatException ignored) { out.append(n); }
                        }
                        break;
                    case 'n': out.append('\n'); break;
                    case 't': out.append('\t'); break;
                    case 'r': out.append('\r'); break;
                    case 'b': out.append('\b'); break;
                    case 'f': out.append('\f'); break;
                    case '"': out.append('"'); break;
                    case '\\': out.append('\\'); break;
                    case '/': out.append('/'); break;
                    default: out.append(n);
                }
            } else out.append(ch);
        }
        return out.toString().trim();
    }

    private static String plainHead(String html) {
        String text = html == null ? "" : html.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
        return text.length() > 160 ? text.substring(0, 160) + "…" : text;
    }

    private static String shortHead(String body) {
        String text = body == null ? "" : body.replaceAll("\\s+", " ").trim();
        return text.length() > 90 ? text.substring(0, 90) + "…" : text;
    }

    // ------------------------------------------------------------------- check --
    static Report checkAll(Context context, boolean hourly) {
        if (running) return new Report();
        synchronized (RUN_LOCK) {
            if (running) return new Report();
            running = true;
            Store store = new Store(context);
            Report report = new Report();
            java.util.List<Store.Parcel> all = store.parcels();

            synchronized (PROGRESS) {
                PROGRESS.clear();
                for (Store.Parcel p : all) {
                    String name = p.label == null || p.label.isEmpty() ? p.code : p.label;
                    PROGRESS.add(new ProgressItem(p.id, name));
                }
            }
            current = -1;
            fireProgress();

            try {
                for (int i = 0; i < all.size(); i++) {
                    Store.Parcel p = all.get(i);
                    ProgressItem item = PROGRESS.get(i);
                    current = i;
                    store.log("Checking parcel", item.name + " · " + p.code, false, Store.LV_VERBOSE, Codes.CHECK_START);
                    // Delivered, expired and invalid parcels are terminal: never re-tracked (manual or hourly).
                    if (isTerminal(p.status, p.events)) {
                        report.skipped++; item.phase = PH_SKIPPED; fireProgress(); continue;
                    }
                    item.phase = PH_PROCESSING; fireProgress();
                    Pending pending = check(context, store, p);
                    String lower = p.status == null ? "" : p.status.toLowerCase(Locale.ROOT);
                    if (pending != null) {
                        PENDING.put(p.id, pending); notifyCaptcha(context, pending);
                        report.skipped++; item.phase = PH_SKIPPED;
                    } else if (p.checkedSuccessfully) {
                        report.success++; item.phase = PH_DONE;
                    } else if (lower.contains("expired") || (p.status != null && p.status.contains("منقضی"))) {
                        report.failed++; item.phase = PH_EXPIRED;
                    } else if (lower.contains("invalid") || (p.status != null && p.status.contains("نامعتبر"))) {
                        report.failed++; item.phase = PH_INVALID;
                    } else if (lower.contains("stopped") || lower.contains("skipped")
                            || (p.status != null && p.status.contains("CAPTCHA"))) {
                        report.skipped++; item.phase = PH_SKIPPED;
                    } else {
                        report.failed++; item.phase = PH_FAILED;
                    }
                    fireProgress();
                    pause();
                }
            } finally {
                current = -1;
                running = false;
                fireProgress();
            }

            long now = System.currentTimeMillis();
            context.getSharedPreferences("app", 0).edit().putLong("lastRun", now).apply();
            if (hourly) {
                context.getSharedPreferences("app", 0).edit().putLong("hourlyLast", now)
                        .putInt("hourlySuccess", report.success).putInt("hourlyFailed", report.failed)
                        .putInt("hourlySkipped", report.skipped).apply();
                // Only report when something actionable happened; a run that only skipped terminal
                // parcels (or found nothing to do) stays silent.
                if (report.success + report.failed > 0) notifyHourlyReport(context, report);
            }
            return report;
        }
    }

    private static void pause() {
        try { Thread.sleep(1200); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    static Pending check(Context context, Store store, Store.Parcel p) {
        p.checkedSuccessfully = false;
        try {
            Connection session = Jsoup.newSession().timeout(TIMEOUT).userAgent(UA);
            Connection.Response first = session.newRequest().url(SITE + "?id=" + p.code)
                    .ignoreHttpErrors(true).ignoreContentType(true).execute();
            String firstBody = first.body() == null ? "" : first.body();
            Document page = Jsoup.parse(firstBody, SITE + "?id=" + p.code);
            int firstStatus = first.statusCode();
            store.log("Tracking page loaded", p.code + " · HTTP " + firstStatus + " · scanning for events or a rejection", false, Store.LV_DEBUG, Codes.PAGE_LOADED);
            // The site answers expired / invalid numbers with an HTTP 400 whose body carries the Persian
            // message. Reading that error body (instead of letting jsoup throw) is what lets us label them
            // here rather than misclassifying every rejection as a generic connection failure.
            if (firstStatus >= 400) {
                int rej = classifyRejection(page);
                if (rej == REJ_NONE) rej = classifyRejection(Jsoup.parse(firstBody));
                if (rej == REJ_EXPIRED) {
                    store.update(p.id, "status", STATUS_EXPIRED);
                    store.log("Expired tracking number", p.code + " · postal data is no longer available · HTTP " + firstStatus, false, Store.LV_WARNING, Codes.REJECT_EXPIRED);
                    return null;
                }
                if (rej == REJ_INVALID) {
                    store.update(p.id, "status", STATUS_INVALID);
                    store.log("Invalid tracking number", p.code + " · the postal service rejected the number · HTTP " + firstStatus, false, Store.LV_WARNING, Codes.REJECT_INVALID);
                    return null;
                }
                updateStatus(store, p, "Connection failed · will retry (HTTP " + firstStatus + ")");
                store.log("Tracking HTTP error", p.code + " · HTTP " + firstStatus + " · " + shortHead(firstBody), false, Store.LV_CRITICAL, Codes.CHECK_NET_FAIL);
                return null;
            }
            if (save(context, store, p, page, session)) return null;
            // The postal site also answers some expired / invalid numbers on a 200 page, without ever
            // reaching the CAPTCHA step. Label those here instead of as a connection error.
            int initial = classifyRejection(page);
            if (initial == REJ_EXPIRED) {
                store.update(p.id, "status", STATUS_EXPIRED);
                store.log("Expired tracking number", p.code + " · postal data is no longer available", false, Store.LV_WARNING, Codes.REJECT_EXPIRED);
                return null;
            }
            if (initial == REJ_INVALID) {
                store.update(p.id, "status", STATUS_INVALID);
                store.log("Invalid tracking number", p.code + " · the postal service rejected the number", false, Store.LV_WARNING, Codes.REJECT_INVALID);
                return null;
            }
            Element form = page.selectFirst("#searchForm");
            Element picture = page.selectFirst("#captchaImage[src]");
            if (form == null || picture == null) {
                updateStatus(store, p, "Invalid · postal page did not provide a CAPTCHA form");
                store.log("Invalid tracking response", p.code + " · CAPTCHA form missing", false, Store.LV_WARNING, Codes.FORM_NO_CAPTCHA);
                return null;
            }
            String imageUrl = absoluteImageUrl(picture, SITE + "?id=" + p.code);
            imageUrl += (imageUrl.contains("?") ? "&" : "?") + "_=" + System.currentTimeMillis();
            Connection.Response image = session.newRequest().url(imageUrl).referrer(SITE + "?id=" + p.code)
                    .header("Accept", "image/avif,image/webp,image/png,image/svg+xml,image/*,*/*;q=0.8")
                    .header("X-Requested-With", "XMLHttpRequest").ignoreHttpErrors(true).ignoreContentType(true).execute();
            byte[] bytes = image.bodyAsBytes();
            String type = image.contentType() == null ? "" : image.contentType().toLowerCase(Locale.ROOT);
            if (!isImage(bytes, type)) {
                updateStatus(store, p, "Invalid CAPTCHA image response · HTTP " + image.statusCode());
                store.log("Invalid CAPTCHA image", p.code + " · " + shortHead(new String(bytes, 0,
                        Math.min(bytes.length, 240), java.nio.charset.StandardCharsets.UTF_8)),
                        false, Store.LV_CRITICAL, Codes.CAPTCHA_IMG_BAD);
                return null;
            }
            String autoCode = readSvgCode(bytes, type);
            if (!autoCode.isEmpty()) {
                store.log("Automatic CAPTCHA attempt", p.code + " · submitted the code read from the image", false, Store.LV_DEBUG, Codes.CAPTCHA_AUTO_TRY);
                Document result = submit(session, page, p.code, autoCode);
                if (save(context, store, p, result, session)) return null;
                int rej = classifyRejection(result);
                if (rej == REJ_EXPIRED) {
                    store.update(p.id, "status", STATUS_EXPIRED);
                    store.log("Expired tracking number", p.code + " · postal data is no longer available", false, Store.LV_WARNING, Codes.REJECT_EXPIRED);
                    return null;
                }
                if (rej == REJ_INVALID) {
                    store.update(p.id, "status", STATUS_INVALID);
                    store.log("Invalid tracking number", p.code + " · the postal service rejected the number", false, Store.LV_WARNING, Codes.REJECT_INVALID);
                    return null;
                }
                store.log("Automatic CAPTCHA rejected", p.code + " · asking for a manual code", false, Store.LV_DEBUG, Codes.CAPTCHA_AUTO_REJECT);
                page = Jsoup.parse(session.newRequest().url(SITE + "?id=" + p.code)
                        .ignoreHttpErrors(true).ignoreContentType(true).execute().body(), SITE + "?id=" + p.code);
                picture = page.selectFirst("#captchaImage[src]");
                if (picture == null) {
                    updateStatus(store, p, "Stopped · a fresh CAPTCHA could not be loaded · Skipped"); return null;
                }
                String freshUrl = absoluteImageUrl(picture, SITE + "?id=" + p.code);
                freshUrl += (freshUrl.contains("?") ? "&" : "?") + "_=" + System.currentTimeMillis();
                Connection.Response fresh = session.newRequest().url(freshUrl).referrer(SITE + "?id=" + p.code)
                        .header("Accept", "image/avif,image/webp,image/png,image/svg+xml,image/*,*/*;q=0.8")
                        .ignoreHttpErrors(true).ignoreContentType(true).execute();
                if (!isImage(fresh.bodyAsBytes(), fresh.contentType() == null ? "" : fresh.contentType())) {
                    updateStatus(store, p, "Invalid CAPTCHA image response after automatic attempt");
                    store.log("Invalid CAPTCHA image", p.code + " · refreshed image response was not an image",
                            false, Store.LV_WARNING, Codes.CAPTCHA_IMG_BAD);
                    return null;
                }
                bytes = fresh.bodyAsBytes();
                type = fresh.contentType() == null ? "" : fresh.contentType().toLowerCase(Locale.ROOT);
            }
            if (new String(bytes, 0, Math.min(bytes.length, 512), java.nio.charset.StandardCharsets.UTF_8)
                    .toLowerCase(Locale.ROOT).contains("<svg")) type = "image/svg+xml";
            Pending pending = new Pending();
            pending.session = session; pending.page = page;
            pending.image = bytes; pending.type = type; pending.parcelId = p.id;
            pending.expiresAt = System.currentTimeMillis() + CAPTCHA_TTL;
            updateStatus(store, p, "CAPTCHA required · 60 seconds remaining");
            store.log("Postal security check", p.code + " · CAPTCHA is waiting for manual entry", false, Store.LV_WARNING, Codes.CAPTCHA_MANUAL_WAIT);
            new Handler(Looper.getMainLooper()).postDelayed(() -> expirePending(context, p.id), CAPTCHA_TTL);
            return pending;
        } catch (Exception e) {
            int kind = classifyFailure(e.getMessage() == null ? "" : e.getMessage());
            String out = kind == EXPIRED ? "Expired · postal data is no longer available"
                    : (kind == NOT_FOUND || kind == REJECTED) ? "Invalid · tracking number was rejected"
                    : "Connection failed · will retry";
            String code = kind == 0 ? Codes.CHECK_NET_FAIL
                    : (kind == EXPIRED ? Codes.REJECT_EXPIRED : Codes.REJECT_INVALID);
            updateStatus(store, p, out);
            // Keep the raw exception class + message as the developer-facing reason.
            String detail = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
            store.log(kind == 0 ? "Tracking connection failed" : "Tracking rejected",
                    p.code + " · " + out + " · " + detail,
                    false, kind == 0 ? Store.LV_CRITICAL : Store.LV_WARNING, code);
            return null;
        }
    }

    static void expirePending(Context context, long id) {
        PENDING.remove(id);
        Store store = new Store(context);
        for (Store.Parcel parcel : store.parcels()) {
            if (parcel.id == id) {
                if (parcel.status != null && parcel.status.contains("CAPTCHA required")) {
                    store.update(id, "status", "Stopped · CAPTCHA expired after 60 seconds · Skipped");
                    store.log("CAPTCHA expired", parcel.code + " · stopped and skipped after 60 seconds",
                            false, Store.LV_WARNING, Codes.CAPTCHA_TTL_EXPIRE);
                }
                break;
            }
        }
    }

    private static String absoluteImageUrl(Element picture, String base) throws Exception {
        String url = picture.absUrl("src");
        if (url.isEmpty()) url = new java.net.URI(base).resolve(picture.attr("src")).toString();
        return url;
    }

    /** The postal CAPTCHA is an inline SVG whose digits are plain &lt;text&gt; nodes. */
    static String readSvgCode(byte[] bytes, String type) {
        if (bytes == null) return "";
        String head = new String(bytes, 0, Math.min(bytes.length, 256), java.nio.charset.StandardCharsets.UTF_8).toLowerCase(Locale.ROOT);
        if (!type.toLowerCase(Locale.ROOT).contains("svg") && !head.contains("<svg")) return "";
        try {
            Document svg = Jsoup.parse(new String(bytes, java.nio.charset.StandardCharsets.UTF_8), "",
                    org.jsoup.parser.Parser.xmlParser());
            svg.select("defs,clipPath,mask,symbol,title,desc,metadata,[display=none],[visibility=hidden],[opacity=0]").remove();
            String digits = svg.select("text").text().replaceAll("\\D", "");
            return digits.matches("\\d{3,12}") && !digits.matches("(\\d)\\1{2,}") ? digits : "";
        } catch (Exception e) { return ""; }
    }

    static boolean isImage(byte[] b, String type) {
        if (b == null || b.length < 20) return false;
        String head = new String(b, 0, Math.min(b.length, 512), java.nio.charset.StandardCharsets.UTF_8).trim().toLowerCase(Locale.ROOT);
        return (b[0] == (byte) 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G')
                || (b[0] == (byte) 0xff && b[1] == (byte) 0xd8)
                || head.contains("<svg")
                || head.startsWith("gif87a") || head.startsWith("gif89a")
                || head.contains("webp") || (type != null && type.startsWith("image/"));
    }

    static Document submit(Connection session, Document page, String code, String digits) throws java.io.IOException {
        Connection request = session.newRequest().url(SITE).referrer(SITE + "?id=" + code)
                .ignoreHttpErrors(true).ignoreContentType(true).method(Connection.Method.POST);
        for (Element input : page.select("#searchForm input[name], #searchForm select[name], #searchForm textarea[name]")) {
            String name = input.attr("name");
            if (!name.equals("ParcelCode") && !name.equals("Captcha") && !input.hasAttr("disabled")) request.data(name, input.val());
        }
        Connection.Response resp = request.data("ParcelCode", code).data("Captcha", digits).execute();
        String body = resp.body() == null ? "" : resp.body();
        Document doc = Jsoup.parse(body, SITE);
        // Expired / invalid answers arrive as a JSON 400 (content type application/json), which the old
        // .parse() rejected outright. Surface the JSON "message" into the document so the rejection
        // classifier can read the Persian reason instead of treating it as a transport error.
        String ctype = resp.contentType() == null ? "" : resp.contentType().toLowerCase(Locale.ROOT);
        String trimmed = body.trim();
        if (ctype.contains("json") || trimmed.startsWith("{")) {
            String msg = jsonMessage(body);
            if (msg == null || msg.isEmpty()) msg = plainHead(body);
            if (msg != null && !msg.isEmpty()) doc.body().prependText(" " + msg + " ");
        }
        return doc;
    }

    /** Copy every form field except the two the search POST owns. Public for tests. */
    static java.util.Map<String, String> formFields(Document page) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        if (page == null) return out;
        for (Element input : page.select("#searchForm input[name], #searchForm select[name], #searchForm textarea[name]")) {
            String name = input.attr("name");
            if (name.isEmpty() || name.equals("ParcelCode") || name.equals("Captcha") || input.hasAttr("disabled")) continue;
            out.put(name, value(input));
        }
        return out;
    }

    static boolean save(Context context, Store store, Store.Parcel p, Document page, Connection session) {
        java.util.List<String> eventLines = new java.util.ArrayList<>();
        for (Element item : page.select("#listView .event-item, #trackingResults .event-item")) {
            Element title = item.selectFirst(".event-title");
            if (title == null) continue;
            Element man = title.selectFirst(".show-postman");
            if (man != null && !man.attr("data-fullname").isEmpty()) {
                store.update(p.id, "courier", man.attr("data-fullname"));
                p.courier = man.attr("data-fullname");
            }
            Element photo = man == null ? null : man.selectFirst("img[src]");
            if (photo != null && !photo.absUrl("src").isEmpty()) {
                String url = photo.absUrl("src");
                String local = cacheCourierPhoto(context, session, url, p.id);
                String value = local != null ? local : url;
                store.update(p.id, "courier_img", value);
                p.courierImage = value;
                store.log("Courier photo captured", p.code + " · " + (local != null ? "stored on device" : "url kept"),
                        false, Store.LV_VERBOSE, Codes.PHOTO_OK);
            }
            title.select("button,a").remove();
            String when = "", where = "";
            for (Element span : item.select(".event-meta span")) {
                if (span.selectFirst(".fa-clock") != null) when = span.text();
                if (span.selectFirst(".fa-location-dot") != null) where = span.text();
            }
            eventLines.add(title.text() + " | " + when + " | " + where);
        }
        if (eventLines.isEmpty()) return false;
        // The postal site lists events in DOM order, which is NOT chronological (the acceptance row
        // comes first even though it is the oldest). Sort newest-first by the parsed Jalali date so the
        // first line really is the latest step and the card / timeline reflect the true current state.
        java.util.Collections.sort(eventLines, (a, b) -> Long.compare(
                StatusMapper.jalaliKey(StatusMapper.parts(b)[1]),
                StatusMapper.jalaliKey(StatusMapper.parts(a)[1])));
        String eventsStr = String.join("\n", eventLines) + "\n";
        String latest = eventLines.get(0);
        boolean delivered = StatusMapper.isDelivered(latest);
        boolean fresh = !java.util.Arrays.asList(p.events.split("\n")).contains(latest);
        store.update(p.id, "events", eventsStr);
        store.update(p.id, "status", (delivered ? "✓ " : "") + latest.split(" \\| ")[0]);
        p.events = eventsStr;
        p.status = (delivered ? "✓ " : "") + latest.split(" \\| ")[0];
        p.checkedSuccessfully = true;
        store.log("Events captured", p.code + " · " + eventLines.size()
                + " event(s), latest: " + latest.split(" \\| ")[0], false, Store.LV_INFO, Codes.EVENTS_OK);
        if (fresh) { UPDATED.add(p.id); notify(context, store, p.label.isEmpty() ? p.code : p.label, latest); }
        return true;
    }

    /** Downloads the courier/sender photo with the authenticated session and caches it locally. */
    private static String cacheCourierPhoto(Context context, Connection session, String url, long id) {
        if (session == null || url == null || !url.startsWith("http")) return null;
        try {
            Connection.Response r = session.newRequest(url).ignoreHttpErrors(true).ignoreContentType(true)
                    .header("Accept", "image/avif,image/webp,image/png,image/jpeg,image/*,*/*;q=0.8").execute();
            byte[] b = r.bodyAsBytes();
            if (b == null || b.length < 32) return null;
            java.io.File dir = new java.io.File(context.getFilesDir(), "pics");
            if (!dir.exists()) dir.mkdirs();
            java.io.File f = new java.io.File(dir, id + ".img");
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            out.write(b);
            out.close();
            return f.getAbsolutePath();
        } catch (Exception e) { return null; }
    }

    // ------------------------------------------------------------ notifications --
    static void channels(Context context) {
        if (android.os.Build.VERSION.SDK_INT < 26) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        // The "events" channel (fresh events + receipt) is intentionally SILENT: no sound, no
        // heads-up, it only lands in the shade. Channel importance cannot be lowered in place, so
        // the first v16 launch deletes the old (audible) channel and recreates it at LOW.
        android.content.SharedPreferences prefs = context.getSharedPreferences("tracker_settings", 0);
        if (!prefs.getBoolean("eventsSilentV16", false)) {
            try { manager.deleteNotificationChannel("events"); } catch (Exception ignored) {}
            prefs.edit().putBoolean("eventsSilentV16", true).apply();
        }
        NotificationChannel events = new NotificationChannel("events",
                context.getString(R.string.channel_events), NotificationManager.IMPORTANCE_LOW);
        events.setSound(null, null);
        events.enableVibration(false);
        events.enableLights(false);
        manager.createNotificationChannel(events);
        manager.createNotificationChannel(new NotificationChannel("captcha",
                context.getString(R.string.channel_captcha), NotificationManager.IMPORTANCE_HIGH));
        manager.createNotificationChannel(new NotificationChannel("hourly",
                context.getString(R.string.channel_hourly), NotificationManager.IMPORTANCE_DEFAULT));
    }

    private static boolean allowed(Context context) {
        return context.getSharedPreferences("tracker_settings", 0).getBoolean("notificationsEnabled", true)
                && androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled();
    }

    private static Intent openIntent(Context context) {
        return new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }

    private static int pendingFlags() {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (android.os.Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return flags;
    }

    private static void notifyCaptcha(Context context, Pending pending) {
        if (!allowed(context)) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        channels(context);
        PendingIntent open = PendingIntent.getActivity(context, 12, openIntent(context), pendingFlags());
        manager.notify((int) (pending.parcelId + 700000),
                new androidx.core.app.NotificationCompat.Builder(context, "captcha")
                        .setSmallIcon(R.drawable.ic_stat)
                        .setContentTitle(context.getString(R.string.notif_captcha_title))
                        .setContentText(context.getString(R.string.notif_captcha_body))
                        .setContentIntent(open).setAutoCancel(true)
                        .build());
    }

    private static void notifyDetails(Context context, Store.Parcel parcel) {
        if (!allowed(context)) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        channels(context);
        PendingIntent open = PendingIntent.getActivity(context, 15, openIntent(context), pendingFlags());
        manager.notify((int) (parcel.id + 800000),
                new androidx.core.app.NotificationCompat.Builder(context, "events")
                        .setSmallIcon(R.drawable.ic_stat)
                        .setContentTitle(context.getString(R.string.receipt_kicker))
                        .setContentText(parcel.label.isEmpty() ? parcel.code : parcel.label)
                        .setContentIntent(open).setAutoCancel(true).build());
    }

    private static void notifyHourlyReport(Context context, Report report) {
        if (!allowed(context)) return;
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) return;
        channels(context);
        PendingIntent open = PendingIntent.getActivity(context, 13, openIntent(context), pendingFlags());
        manager.notify(700001, new androidx.core.app.NotificationCompat.Builder(context, "hourly")
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(context.getString(R.string.notif_hourly_title))
                .setContentText(context.getString(R.string.notif_hourly_body,
                        report.success, report.failed, report.skipped))
                .setContentIntent(open).setAutoCancel(true).build());
    }

    /** Public for {@link HourlyJob}: reports the delivery of a single postal event. */
    static void notify(Context context, Store store, String title, String body) {
        NotificationManager manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        boolean allowed = allowed(context) && manager != null;
        if (allowed) {
            channels(context);
            int id = title == null ? 1 : title.hashCode();
            if (id == 0 || id == 700001) id += 1; // never collide with the hourly report id
            PendingIntent open = PendingIntent.getActivity(context, id & 0xff, openIntent(context), pendingFlags());
            manager.notify(id, new androidx.core.app.NotificationCompat.Builder(context, "events")
                    .setSmallIcon(R.drawable.ic_stat)
                    .setContentTitle(title)
                    .setContentText(StatusMapper.normalize(body))
                    .setStyle(new androidx.core.app.NotificationCompat.BigTextStyle().bigText(StatusMapper.normalize(body)))
                    .setPriority(androidx.core.app.NotificationCompat.PRIORITY_LOW)
                    .setSound(null)
                    .setContentIntent(open).setAutoCancel(true)
                    .build());
        }
        store.log(title, body, allowed);
    }
}
