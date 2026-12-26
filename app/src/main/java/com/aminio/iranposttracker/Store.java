package com.aminio.iranposttracker;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.List;

/** Local SQLite store: parcels, their captured mobile number, the last receipt and the log. */
final class Store extends SQLiteOpenHelper {
    static final int DB_VERSION = 7;

    /** Diagnostic log severities. A log is shown when its level is at or above the filter threshold. */
    static final int LV_VERBOSE = 0, LV_DEBUG = 1, LV_INFO = 2, LV_WARNING = 3, LV_CRITICAL = 4;

    static final class Parcel {
        long id;
        String code = "", label = "", events = "", status = "", courier = "", courierImage = "";
        String mobile = "";
        boolean mobileVisible = true;
        String receipt = "";
        long receiptTime;
        long added;
        boolean checkedSuccessfully;
    }

    private final Context ctx;

    Store(Context c) { super(c.getApplicationContext(), "tracker.db", null, DB_VERSION); this.ctx = c.getApplicationContext(); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE parcels(id INTEGER PRIMARY KEY, code TEXT UNIQUE, label TEXT,"
                + " events TEXT DEFAULT '', status TEXT DEFAULT '', courier TEXT DEFAULT '',"
                + " courier_img TEXT DEFAULT '', mobile TEXT DEFAULT '', mobile_visible INTEGER DEFAULT 1,"
                + " receipt TEXT DEFAULT '', receipt_time INTEGER DEFAULT 0, added INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE history(id INTEGER PRIMARY KEY, time INTEGER, title TEXT, body TEXT, sent INTEGER, level INTEGER DEFAULT 2, code TEXT DEFAULT '')");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE parcels ADD COLUMN courier TEXT DEFAULT ''");
        if (oldVersion < 3) db.execSQL("ALTER TABLE parcels ADD COLUMN courier_img TEXT DEFAULT ''");
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE parcels ADD COLUMN mobile TEXT DEFAULT ''");
            db.execSQL("ALTER TABLE parcels ADD COLUMN mobile_visible INTEGER DEFAULT 1");
            db.execSQL("ALTER TABLE parcels ADD COLUMN receipt TEXT DEFAULT ''");
            db.execSQL("ALTER TABLE parcels ADD COLUMN receipt_time INTEGER DEFAULT 0");
        }
        if (oldVersion < 5) db.execSQL("ALTER TABLE history ADD COLUMN level INTEGER DEFAULT 2");
        if (oldVersion < 6) db.execSQL("ALTER TABLE history ADD COLUMN code TEXT DEFAULT ''");
        if (oldVersion < 7) db.execSQL("ALTER TABLE parcels ADD COLUMN added INTEGER DEFAULT 0");
    }

    private static String text(Cursor c, int index) {
        String value = index < c.getColumnCount() ? c.getString(index) : null;
        return value == null ? "" : value;
    }

    List<Parcel> parcels() {
        List<Parcel> list = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,code,label,events,status,courier,courier_img,mobile,mobile_visible,receipt,receipt_time,added"
                        + " FROM parcels ORDER BY id DESC", null)) {
            while (c.moveToNext()) {
                Parcel p = new Parcel();
                p.id = c.getLong(0);
                p.code = text(c, 1);
                p.label = text(c, 2);
                p.events = text(c, 3);
                p.status = text(c, 4);
                p.courier = text(c, 5);
                p.courierImage = text(c, 6);
                p.mobile = text(c, 7);
                p.mobileVisible = c.getInt(8) != 0;
                p.receipt = text(c, 9);
                p.receiptTime = c.getLong(10);
                p.added = c.getLong(11);
                list.add(p);
            }
        }
        return list;
    }

    Parcel byId(long id) {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,code,label,events,status,courier,courier_img,mobile,mobile_visible,receipt,receipt_time,added"
                        + " FROM parcels WHERE id=?", new String[]{String.valueOf(id)})) {
            if (c.moveToNext()) {
                Parcel p = new Parcel();
                p.id = c.getLong(0);
                p.code = text(c, 1); p.label = text(c, 2); p.events = text(c, 3); p.status = text(c, 4);
                p.courier = text(c, 5); p.courierImage = text(c, 6); p.mobile = text(c, 7);
                p.mobileVisible = c.getInt(8) != 0; p.receipt = text(c, 9); p.receiptTime = c.getLong(10);
                p.added = c.getLong(11);
                return p;
            }
        }
        return null;
    }

    boolean add(String code, String label) { return add(code, label, "", true); }

    boolean add(String code, String label, String mobile, boolean mobileVisible) {
        ContentValues v = new ContentValues();
        v.put("code", code);
        v.put("label", label == null ? "" : label);
        v.put("mobile", mobile == null ? "" : Valid.digits(mobile));
        v.put("mobile_visible", mobileVisible ? 1 : 0);
        v.put("added", System.currentTimeMillis());
        return getWritableDatabase().insert("parcels", null, v) != -1;
    }

    /** Whitelisted column names: keeps {@link #update} from being an arbitrary SQL sink. */
    void update(long id, String column, String value) {
        if (!column.matches("events|status|courier|courier_img|label|mobile|receipt")) return;
        ContentValues v = new ContentValues();
        v.put(column, value);
        getWritableDatabase().update("parcels", v, "id=?", new String[]{String.valueOf(id)});
    }

    void setMobile(long id, String mobile, boolean visible) {
        ContentValues v = new ContentValues();
        v.put("mobile", mobile == null ? "" : Valid.digits(mobile));
        v.put("mobile_visible", visible ? 1 : 0);
        getWritableDatabase().update("parcels", v, "id=?", new String[]{String.valueOf(id)});
    }

    void saveReceipt(long id, String encoded, long when) {
        ContentValues v = new ContentValues();
        v.put("receipt", encoded);
        v.put("receipt_time", when);
        getWritableDatabase().update("parcels", v, "id=?", new String[]{String.valueOf(id)});
    }

    void delete(long id) { getWritableDatabase().delete("parcels", "id=?", new String[]{String.valueOf(id)}); }

    /** True when at least one parcel still needs tracking (i.e. is not delivered/expired/invalid). */
    boolean hasTrackable() {
        for (Parcel p : parcels()) if (!Tracker.isTerminal(p.status, p.events)) return true;
        return false;
    }

    /** Remove every parcel and log row (used by a replace-import). */
    void clearAll() {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("parcels", null, null);
        db.delete("history", null, null);
    }

    /** Insert or, when the tracking number already exists, overwrite it (merge-import). */
    void importParcel(Parcel p) {
        ContentValues v = new ContentValues();
        v.put("code", p.code);
        v.put("label", p.label == null ? "" : p.label);
        v.put("events", p.events == null ? "" : p.events);
        v.put("status", p.status == null ? "" : p.status);
        v.put("courier", p.courier == null ? "" : p.courier);
        v.put("courier_img", p.courierImage == null ? "" : p.courierImage);
        v.put("mobile", p.mobile == null ? "" : p.mobile);
        v.put("mobile_visible", p.mobileVisible ? 1 : 0);
        v.put("receipt", p.receipt == null ? "" : p.receipt);
        v.put("receipt_time", p.receiptTime);
        v.put("added", p.added);
        getWritableDatabase().insertWithOnConflict("parcels", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Append a historical log row, preserving its original timestamp, level and error code. */
    void importHistory(long time, String title, String body, boolean sent, int level, String code) {
        ContentValues v = new ContentValues();
        v.put("time", time);
        v.put("title", title);
        v.put("body", body);
        v.put("sent", sent ? 1 : 0);
        v.put("level", level);
        v.put("code", code == null ? "" : code);
        getWritableDatabase().insert("history", null, v);
    }

    void log(String title, String body, boolean sent) { log(title, body, sent, LV_INFO, ""); }

    void log(String title, String body, boolean sent, int level) { log(title, body, sent, level, ""); }

    /** Log with a stable {@link Codes} identifier so a developer can grep the failure later. */
    void log(String title, String body, boolean sent, int level, String code) {
        ContentValues v = new ContentValues();
        v.put("time", System.currentTimeMillis());
        v.put("title", title);
        v.put("body", body);
        v.put("sent", sent ? 1 : 0);
        v.put("level", level);
        v.put("code", code == null ? "" : code);
        getWritableDatabase().insert("history", null, v);
    }

    void clearHistory() { getWritableDatabase().delete("history", null, null); }

    /** Delete only the rows matching the current level filter. {@code min<0}=all, {@code Integer.MAX}=none. */
    void clearFiltered(int min) {
        if (min < 0) { clearHistory(); return; }
        if (min == Integer.MAX_VALUE) return;
        getWritableDatabase().delete("history", "level >= ?", new String[]{String.valueOf(min)});
    }

    String history() {
        StringBuilder out = new StringBuilder();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT time,title,body,sent FROM history ORDER BY id DESC LIMIT 200", null)) {
            while (c.moveToNext()) {
                out.append(android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", c.getLong(0)))
                        .append(c.getInt(3) == 1 ? "  ✓ " : "  • ").append(text(c, 1)).append('\n')
                        .append(text(c, 2)).append("\n\n");
            }
        }
        return out.toString();
    }

    /** Rows of the notification log, newest first — used by the redesigned log sheet. */
    List<String[]> historyRows() {
        List<String[]> rows = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT time,title,body,sent,level,code FROM history ORDER BY id DESC LIMIT 400", null)) {
            while (c.moveToNext()) {
                rows.add(new String[]{
                        android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", c.getLong(0)).toString(),
                        text(c, 1), text(c, 2), c.getInt(3) == 1 ? "1" : "0",
                        String.valueOf(c.getInt(4)), text(c, 5)});
            }
        }
        return rows;
    }

    // ------------------------------------------------------------ backup / restore --
    static final int BACKUP_FORMAT = 1;
    /** The non-secret preference keys carried in a backup. */
    private static final String[] BACKUP_PREFS =
            {"theme", "language", "notificationsEnabled", "lockEnabled", "lockMode", "lockMs"};

    /** Base64 of a locally cached courier photo, so it survives a restore on another install/device. */
    private String encodePhoto(String path) {
        try {
            if (path == null || path.isEmpty() || path.startsWith("http")) return null;
            java.io.File f = new java.io.File(path);
            if (!f.exists()) return null;
            return android.util.Base64.encodeToString(
                    java.nio.file.Files.readAllBytes(f.toPath()), android.util.Base64.NO_WRAP);
        } catch (Exception e) { return null; }
    }

    /** Writes an embedded photo back to the pics cache and returns its local path (null if none). */
    private String decodePhoto(String code, String b64) {
        try {
            if (b64 == null || b64.isEmpty()) return null;
            byte[] b = android.util.Base64.decode(b64, android.util.Base64.NO_WRAP);
            if (b == null || b.length == 0) return null;
            java.io.File dir = new java.io.File(ctx.getFilesDir(), "pics");
            if (!dir.exists()) dir.mkdirs();
            java.io.File f = new java.io.File(dir, code + ".img");
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            out.write(b);
            out.close();
            return f.getAbsolutePath();
        } catch (Exception e) { return null; }
    }

    /** Portable JSON snapshot of parcels, logs and settings. */
    String exportJson() {
        try {
            org.json.JSONObject root = new org.json.JSONObject();
            root.put("app", "com.aminio.iranposttracker");
            root.put("format", BACKUP_FORMAT);
            root.put("exported", System.currentTimeMillis());

            org.json.JSONArray parcels = new org.json.JSONArray();
            for (Parcel p : parcels()) {
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("code", p.code); o.put("label", p.label); o.put("events", p.events);
                o.put("status", p.status); o.put("courier", p.courier); o.put("courierImage", p.courierImage);
                o.put("mobile", p.mobile); o.put("mobileVisible", p.mobileVisible);
                o.put("receipt", p.receipt); o.put("receiptTime", p.receiptTime);
                o.put("added", p.added);
                String photo = encodePhoto(p.courierImage);
                if (photo != null) o.put("courierImageB64", photo);
                parcels.put(o);
            }
            root.put("parcels", parcels);

            org.json.JSONArray history = new org.json.JSONArray();
            try (Cursor c = getReadableDatabase().rawQuery(
                    "SELECT time,title,body,sent,level,code FROM history ORDER BY time ASC", null)) {
                while (c.moveToNext()) {
                    org.json.JSONObject h = new org.json.JSONObject();
                    h.put("time", c.getLong(0)); h.put("title", text(c, 1)); h.put("body", text(c, 2));
                    h.put("sent", c.getInt(3) == 1); h.put("level", c.getInt(4)); h.put("code", text(c, 5));
                    history.put(h);
                }
            }
            root.put("history", history);

            org.json.JSONObject settings = new org.json.JSONObject();
            android.content.SharedPreferences prefs =
                    ctx.getSharedPreferences("tracker_settings", Context.MODE_PRIVATE);
            for (String key : BACKUP_PREFS) {
                Object value = prefs.getAll().get(key);
                if (value instanceof Boolean) settings.put(key, (Boolean) value);
                else if (value instanceof Long) settings.put(key, (Long) value);
                else if (value instanceof Integer) settings.put(key, (Integer) value);
                else if (value != null) settings.put(key, value.toString());
            }
            root.put("settings", settings);
            return root.toString(2);
        } catch (Exception e) { return ""; }
    }

    /** Restore a snapshot. @return {parcels, history, settings} applied; empty array on bad input. */
    int[] importJson(String json, boolean replace) {
        try {
            org.json.JSONObject root = new org.json.JSONObject(json);
            if (!root.has("parcels")) return new int[0];
            if (replace) clearAll();

            int parcelCount = 0, historyCount = 0;
            org.json.JSONArray parcels = root.optJSONArray("parcels");
            if (parcels != null) {
                for (int i = 0; i < parcels.length(); i++) {
                    org.json.JSONObject o = parcels.optJSONObject(i);
                    if (o == null) continue;
                    String code = Valid.digits(o.optString("code"));
                    if (code.isEmpty()) continue;
                    Parcel p = new Parcel();
                    p.code = code;
                    p.label = o.optString("label");
                    p.events = o.optString("events");
                    p.status = o.optString("status");
                    p.courier = o.optString("courier");
                    p.courierImage = o.optString("courierImage");
                    p.mobile = Valid.digits(o.optString("mobile"));
                    p.mobileVisible = o.optBoolean("mobileVisible", true);
                    p.receipt = o.optString("receipt");
                    p.receiptTime = o.optLong("receiptTime");
                    p.added = o.optLong("added", 0);
                    String photoPath = decodePhoto(code, o.optString("courierImageB64"));
                    if (photoPath != null) p.courierImage = photoPath;
                    importParcel(p);
                    parcelCount++;
                }
            }
            org.json.JSONArray history = root.optJSONArray("history");
            if (history != null) {
                for (int i = 0; i < history.length(); i++) {
                    org.json.JSONObject h = history.optJSONObject(i);
                    if (h == null) continue;
                    importHistory(h.optLong("time", System.currentTimeMillis()), h.optString("title"),
                            h.optString("body"), h.optBoolean("sent"), h.optInt("level", LV_INFO),
                            h.optString("code", ""));
                    historyCount++;
                }
            }
            int settingsCount = 0;
            org.json.JSONObject settings = root.optJSONObject("settings");
            if (settings != null) {
                android.content.SharedPreferences.Editor editor =
                        ctx.getSharedPreferences("tracker_settings", Context.MODE_PRIVATE).edit();
                java.util.Iterator<String> keys = settings.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    if (!java.util.Arrays.asList(BACKUP_PREFS).contains(key)) continue;
                    Object value = settings.get(key);
                    if (value instanceof Boolean) editor.putBoolean(key, (Boolean) value);
                    else if (value instanceof Long) editor.putLong(key, (Long) value);
                    else if (value instanceof Integer) editor.putLong(key, ((Integer) value).longValue());
                    else editor.putString(key, String.valueOf(value));
                    settingsCount++;
                }
                editor.apply();
            }
            return new int[]{parcelCount, historyCount, settingsCount};
        } catch (Exception e) { return new int[0]; }
    }
}
