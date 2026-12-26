package com.aminio.iranposttracker;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.content.ContextCompat;
import java.util.ArrayList;
import java.util.List;

/** Design-system helpers: tokens, fonts, animated toasts, images, motion. */
final class Ui {

    static final int T_INFO = 0, T_OK = 1, T_WARN = 2, T_ERR = 3;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final List<View> LIVE = new ArrayList<>();
    private static final int MAX_LIVE = 3;

    private Ui() {}

    // ------------------------------------------------------------------ tokens --
    static int dp(Context c, float value) { return (int) (value * c.getResources().getDisplayMetrics().density + 0.5f); }

    static int color(Context c, int res) { return ContextCompat.getColor(c, res); }

    /** Pixel cap used to keep the layout comfortable on tablets and in landscape. */
    static void constrainWidth(View view, int maxDp) {
        ViewGroup parent = (ViewGroup) view.getParent();
        if (parent == null) return;
        int cap = Math.min(parent.getResources().getDisplayMetrics().widthPixels, dp(view.getContext(), maxDp));
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp instanceof FrameLayout.LayoutParams) {
            FrameLayout.LayoutParams flp = (FrameLayout.LayoutParams) lp;
            flp.width = cap;
            flp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
            view.setLayoutParams(flp);
        } else if (lp != null) {
            lp.width = cap;
            view.setLayoutParams(lp);
        }
    }

    // -------------------------------------------------------------------- font --
    private static Typeface cached;
    private static int cachedWeight = -1;

    static Typeface face(Context c, int weight) {
        if (cachedWeight == weight && cached != null) return cached;
        int res = weight >= 700 ? R.font.vazirmatn_bold : weight >= 500 ? R.font.vazirmatn_medium : R.font.vazirmatn_regular;
        try { cached = androidx.core.content.res.ResourcesCompat.getFont(c, res); }
        catch (Exception e) { cached = null; }
        if (cached != null) cachedWeight = weight;
        return cached;
    }

    /**
     * Applies Vazirmatn to an inflated subtree. Styles already carry the family for API 26+; this
     * guarantees it on API 21-25 too, and respects a family that was deliberately left alone (the
     * monospace tracking code).
     */
    static void fonts(View root) {
        if (root == null) return;
        if (root instanceof TextView) {
            TextView tv = (TextView) root;
            Typeface current = tv.getTypeface();
            String family = current == null ? "" : String.valueOf(current);
            if (family.contains("Vazirmatn")) return;
            if (family.toLowerCase(java.util.Locale.ROOT).contains("mono")) return;
            boolean bold = current != null && current.isBold();
            boolean medium = family.toLowerCase(java.util.Locale.ROOT).contains("medium");
            Typeface type = face(tv.getContext(), bold ? 700 : medium ? 500 : 400);
            if (type != null) tv.setTypeface(type);
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) fonts(group.getChildAt(i));
        }
    }

    /**
     * Pins the layout direction of an inflated subtree. RTL for Persian, LTR for English — the
     * locale configuration already implies this, but setting it keeps behaviour identical on every
     * API level and inside dialogs whose window may not inherit the activity configuration.
     */
    static void direction(View root, boolean rightToLeft) {
        if (root == null) return;
        androidx.core.view.ViewCompat.setLayoutDirection(root,
                rightToLeft ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
    }

    /** Persian / Arabic codepoint ranges, used to give mixed-script rows the right base direction. */
    private static final java.util.regex.Pattern RTL_TEXT = java.util.regex.Pattern
            .compile("[\u0590-\u08FF\uFB1D-\uFDFF\uFE70-\uFEFF]");

    static boolean isRightToLeftText(String value) {
        return value != null && RTL_TEXT.matcher(value).find();
    }

    /**
     * Postal event descriptions arrive in Persian even when the app language is English. Setting the
     * base direction per string keeps them right-aligned and punctuation-correct instead of dangling
     * at the left edge of an LTR row.
     */
    static void script(View view, String value) {
        if (!(view instanceof TextView)) return;
        ((TextView) view).setTextDirection(isRightToLeftText(value)
                ? View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
    }

    // ------------------------------------------------------------------ motion --
    static void enter(View view, int anim) {
        try { view.startAnimation(AnimationUtils.loadAnimation(view.getContext(), anim)); }
        catch (Exception ignored) {}
    }

    static void appear(View view) {
        view.setAlpha(0f);
        view.setTranslationY(Ui.dp(view.getContext(), 14));
        view.animate().alpha(1f).translationY(0f).setDuration(300)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
    }

    static void pulse(View view) {
        view.animate().scaleX(1.06f).scaleY(1.06f).setDuration(90)
                .withEndAction(() -> view.animate().scaleX(1f).scaleY(1f).setDuration(140).start()).start();
    }

    static void shake(View view) {
        try { view.startAnimation(AnimationUtils.loadAnimation(view.getContext(), R.anim.pt_shake)); }
        catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ toasts --
    /**
     * Designed status toast that mirrors the postal site's toast stack: icon tile, heading, body,
     * close button and a draining progress bar. Used for every success / failure state instead of
     * android.widget.Toast, which cannot be styled on API 21-29.
     */
    static void toast(Activity activity, int kind, String body) {
        toast(activity, kind, body, kind == T_ERR ? 4600 : 3200);
    }

    static void toast(Activity activity, int kind, String body, long millis) {
        toast(null, activity, kind, null, body, millis);
    }

    static void toast(Activity activity, int kind, String title, String body, long millis) {
        toast(null, activity, kind, title, body, millis);
    }

    /** Sheet variant: render the toast over an explicit host (the open sheet), falling back to the activity. */
    static void toast(View hostView, Activity fallback, int kind, String body) {
        toast(hostView, fallback, kind, null, body, kind == T_ERR ? 4600 : 3200);
    }

    static void toast(View hostView, Activity fallback, int kind, String body, long millis) {
        toast(hostView, fallback, kind, null, body, millis);
    }

    static void toast(View hostView, Activity fallback, int kind, String title, String body, long millis) {
        ViewGroup host = (hostView instanceof ViewGroup) ? (ViewGroup) hostView
                : (fallback != null ? fallback.findViewById(R.id.toastHost) : null);
        Context ctx = host != null ? host.getContext() : fallback;
        if (ctx == null) return;
        String heading = ctx.getString(titleRes(kind));
        String message = body == null ? "" : (title == null || title.isEmpty() ? body : title + " — " + body);
        if (host == null) {
            Toast.makeText(ctx, heading + " — " + message, Toast.LENGTH_LONG).show();
            return;
        }
        View row = LayoutInflater.from(ctx).inflate(R.layout.view_toast_item, host, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        int side = dp(ctx, 14);
        lp.setMargins(side, 0, side, dp(ctx, 8));
        row.setLayoutParams(lp);
        TextView titleView = row.findViewById(R.id.toastTitle);
        TextView bodyView = row.findViewById(R.id.toastBody);
        ImageView icon = row.findViewById(R.id.toastIcon);
        View bar = row.findViewById(R.id.toastBar);
        View close = row.findViewById(R.id.toastClose);
        titleView.setText(heading);
        bodyView.setText(message);
        icon.setImageResource(iconRes(kind));
        tint(icon, accent(ctx, kind));
        bar.setBackgroundColor(accent(ctx, kind));
        close.setOnClickListener(v -> hide(row));
        host.addView(row);
        while (LIVE.size() >= MAX_LIVE && !LIVE.isEmpty()) hide(LIVE.remove(0));
        LIVE.add(row);
        appear(row);
        bar.setScaleX(1f);
        bar.animate().scaleX(0f).setDuration(millis).setStartDelay(140)
                .setInterpolator(new android.view.animation.LinearInterpolator())
                .withEndAction(() -> hide(row)).start();
        MAIN.postDelayed(() -> hide(row), millis + 260);
    }

    private static int titleRes(int kind) {
        switch (kind) {
            case T_OK: return R.string.toast_success;
            case T_WARN: return R.string.toast_warning;
            case T_ERR: return R.string.toast_error;
            default: return R.string.toast_info;
        }
    }

    private static int iconRes(int kind) {
        switch (kind) {
            case T_OK: return R.drawable.ic_check_circle;
            case T_WARN: return R.drawable.ic_alert_triangle;
            case T_ERR: return R.drawable.ic_x_circle;
            default: return R.drawable.ic_info_circle;
        }
    }

    private static int accent(Context a, int kind) {
        switch (kind) {
            case T_OK: return color(a, R.color.st_delivered);
            case T_WARN: return color(a, R.color.gold);
            case T_ERR: return color(a, R.color.st_stopped);
            default: return color(a, R.color.navy_500);
        }
    }

    private static void hide(View row) {
        if (row == null || row.getParent() == null) return;
        LIVE.remove(row);
        row.animate().alpha(0f).scaleY(0.92f).setDuration(180)
                .withEndAction(() -> {
                    Object parent = row.getParent();
                    if (parent instanceof ViewGroup) ((ViewGroup) parent).removeView(row);
                }).start();
    }

    static void tint(ImageView view, int color) {
        androidx.core.widget.ImageViewCompat.setImageTintList(view, android.content.res.ColorStateList.valueOf(color));
    }

    static void tint(View view, int color) {
        Drawable drawable = view.getBackground();
        if (drawable != null) androidx.core.graphics.drawable.DrawableCompat.wrap(drawable)
                .setTint(color);
    }

    /**
     * Loads a locally cached courier/sender photo into an ImageView as a circular avatar.
     * The path is a file written by {@link Tracker}; remote URLs are not fetched here. Shows a
     * placeholder (the view's existing source) and hides nothing, so callers keep the ring visible.
     */
    static void loadAvatar(ImageView view, String path) {
        if (view == null) return;
        android.graphics.Bitmap bmp = null;
        if (path != null && !path.startsWith("http")) {
            java.io.File f = new java.io.File(path);
            if (f.exists()) bmp = android.graphics.BitmapFactory.decodeFile(path);
        }
        if (bmp == null) { view.setClipToOutline(false); return; }
        view.setImageBitmap(circle(bmp));
    }

    /** Centre-crops a bitmap to a square and masks it into a circle. */
    private static android.graphics.Bitmap circle(android.graphics.Bitmap src) {
        int size = Math.min(src.getWidth(), src.getHeight());
        int x = (src.getWidth() - size) / 2;
        int y = (src.getHeight() - size) / 2;
        android.graphics.Bitmap square = android.graphics.Bitmap.createBitmap(src, x, y, size, size);
        android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(out);
        android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);
        paint.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN));
        canvas.drawBitmap(square, 0, 0, paint);
        return out;
    }

    // ------------------------------------------------------------------- utils --
    static void copy(Context c, String label, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText(label, text == null ? "" : text));
        } catch (Exception ignored) {}
    }

    /** Small in-memory image loader for the courier photo; no third-party dependency. */
    private static final LruCache<String, android.graphics.Bitmap> IMAGES =
            new LruCache<String, android.graphics.Bitmap>(6 * 1024 * 1024) {
                @Override protected int sizeOf(String key, android.graphics.Bitmap value) {
                    return value.getByteCount();
                }
            };

    static void load(ImageView target, final String url, final int fallbackRes, final int fallbackTint) {
        if (target == null) return;
        target.setImageResource(fallbackRes);
        tint(target, fallbackTint);
        if (url == null || url.isEmpty()) return;
        android.graphics.Bitmap hit = IMAGES.get(url);
        if (hit != null) { target.setImageBitmap(hit); return; }
        target.setTag(url);
        final ImageView view = target;
        new Thread(() -> {
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                c.setConnectTimeout(9000);
                c.setReadTimeout(9000);
                c.setRequestProperty("User-Agent", Tracker.UA);
                c.setInstanceFollowRedirects(true);
                android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeStream(c.getInputStream());
                c.disconnect();
                if (bitmap == null) return;
                IMAGES.put(url, bitmap);
                MAIN.post(() -> {
                    if (url.equals(view.getTag())) {
                        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        view.setImageBitmap(bitmap);
                    }
                });
            } catch (Exception ignored) {}
        }, "iran-post-image").start();
    }

    static String initials(String value) {
        String name = value == null ? "" : value.trim();
        if (name.isEmpty()) return "؟";
        String[] parts = name.split("\\s+");
        return parts.length == 1 ? parts[0].substring(0, Math.min(1, parts[0].length()))
                : parts[0].substring(0, 1) + parts[parts.length - 1].substring(0, 1);
    }

    // ------------------------------------------------------------- image export --
    /**
     * Renders a view (typically the full receipt body or the timeline column) to a bitmap at its
     * natural content height, so a long, scrolled-off list is captured in full.
     */
    static android.graphics.Bitmap captureView(View view) {
        if (view == null) return null;
        int width = view.getWidth();
        if (width <= 0) width = view.getResources().getDisplayMetrics().widthPixels;
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int height = Math.max(view.getMeasuredHeight(), view.getHeight());
        if (width <= 0 || height <= 0) return null;
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(width, height,
                android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bmp);
        canvas.drawColor(color(view.getContext(), R.color.pt_surface));
        view.layout(0, 0, width, height);
        view.draw(canvas);
        return bmp;
    }

    /** Saves a bitmap into Downloads (MediaStore on API 29+, app external dir with a scan below). */
    static void saveImage(Context ctx, android.graphics.Bitmap bmp, String name, View toastHost, Activity fallback) {
        if (bmp == null) { toast(toastHost, fallback, T_ERR, ctx.getString(R.string.image_failed)); return; }
        try {
            java.io.OutputStream out;
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                android.content.ContentValues v = new android.content.ContentValues();
                v.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name);
                v.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png");
                v.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Downloads");
                v.put(android.provider.MediaStore.Images.Media.IS_PENDING, 1);
                android.content.ContentResolver cr = ctx.getContentResolver();
                android.net.Uri uri = cr.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new java.io.IOException("insert returned null");
                out = cr.openOutputStream(uri);
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
                out.close();
                v.clear();
                v.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0);
                cr.update(uri, v, null, null);
            } else {
                java.io.File dir = ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS);
                if (dir == null) dir = ctx.getFilesDir();
                java.io.File f = new java.io.File(dir, name);
                out = new java.io.FileOutputStream(f);
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
                out.close();
                android.media.MediaScannerConnection.scanFile(ctx, new String[]{f.getAbsolutePath()},
                        new String[]{"image/png"}, null);
            }
            toast(toastHost, fallback, T_OK, ctx.getString(R.string.image_saved, name));
        } catch (Exception e) {
            toast(toastHost, fallback, T_ERR, ctx.getString(R.string.image_failed));
        }
    }
}
