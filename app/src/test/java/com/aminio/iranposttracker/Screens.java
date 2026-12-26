package com.aminio.iranposttracker;

import android.app.Application;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import androidx.test.core.app.ApplicationProvider;
import java.io.File;
import java.io.FileOutputStream;
import org.robolectric.Shadows;

/** Test helper: lays a window out, renders it to a Bitmap and writes a PNG for visual review. */
final class Screens {

    static final File DIR = new File(System.getProperty("ua.screens", "build/ui-screens"));

    private Screens() {}

    static Application app() { return ApplicationProvider.getApplicationContext(); }

    static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    static int width() { return app().getResources().getDisplayMetrics().widthPixels; }

    static int height() { return app().getResources().getDisplayMetrics().heightPixels; }

    /** Forces a measure/layout pass, exactly as a device would before the first frame. */
    static void layout(android.app.Activity activity) {
        View decor = activity.getWindow().getDecorView();
        int w = width(), h = height();
        decor.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, w, h);
        decor.requestLayout();
        idle();
    }

    static Bitmap capture(View decor) {
        int w = decor.getWidth() > 0 ? decor.getWidth() : width();
        int h = decor.getHeight() > 0 ? decor.getHeight() : height();
        decor.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, w, h);
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xFFFFFFFF);
        decor.draw(canvas);
        return bitmap;
    }

    /** Objective checks that no visible text is clipped and nothing sits outside its container. */
    static void assertNoEllipsis(android.widget.TextView view, String what) {
        android.text.Layout layout = view.getLayout();
        if (layout == null) throw new AssertionError(what + " was never laid out");
        for (int line = 0; line < layout.getLineCount(); line++) {
            int ellipsised = layout.getEllipsisCount(line);
            if (ellipsised != 0) {
                throw new AssertionError(what + " is clipped on line " + line + ": " + view.getText());
            }
        }
    }

    static void assertHasSize(View view, String what) {
        if (view == null) throw new AssertionError(what + " is missing");
        if (view.getWidth() <= 0 || view.getHeight() <= 0) {
            throw new AssertionError(what + " has no size: " + view.getWidth() + "x" + view.getHeight());
        }
    }

    static void assertInside(View child, View parent, String what) {
        android.graphics.Rect a = new android.graphics.Rect();
        android.graphics.Rect b = new android.graphics.Rect();
        child.getGlobalVisibleRect(a);
        parent.getGlobalVisibleRect(b);
        if (!b.contains(a.left, a.top, a.right, a.bottom)) {
            throw new AssertionError(what + " escapes its container " + a + " vs " + b);
        }
    }

    /** The four stepper tiles must share one row (same top, same height). */
    static void assertSameRow(android.view.ViewGroup parent, View child, String what) {
        View first = parent.getChildAt(0);
        if (child.getTop() != first.getTop() || child.getHeight() != first.getHeight()) {
            throw new AssertionError(what + " is not aligned with the other tiles: top=" + child.getTop()
                    + " height=" + child.getHeight() + " vs " + first.getTop() + "/" + first.getHeight());
        }
    }

    static File save(Bitmap bitmap, String name) throws Exception {
        if (!DIR.exists() && !DIR.mkdirs()) throw new IllegalStateException("cannot create " + DIR);
        File out = new File(DIR, name + ".png");
        try (FileOutputStream stream = new FileOutputStream(out)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream);
        }
        return out;
    }

    static File save(View decor, String name) throws Exception { return save(capture(decor), name); }

    static File save(android.app.Activity activity, String name) throws Exception {
        return save(activity.getWindow().getDecorView(), name);
    }

    /**
     * Bottom sheet windows need their own path: the dialog decor is a full-screen scrim whose
     * sheet child is positioned by BottomSheetBehavior, so capturing it directly yields a blank
     * frame. Measure the sheet container itself and draw only that.
     */
    static File saveSheet(Dialog dialog, String name) throws Exception {
        View sheet = dialog.findViewById(R.id.sheetRoot);
        if (sheet == null) sheet = dialog.findViewById(R.id.sheetScroll);
        if (sheet == null) sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        assertNotNullish(sheet, "bottom sheet content for " + name);
        idle();
        int w = sheet.getWidth() > 0 ? sheet.getWidth() : width();
        int h = sheet.getHeight() > 0 ? sheet.getHeight() : Math.max(1, sheet.getMeasuredHeight());
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(androidx.core.content.ContextCompat.getColor(app(), R.color.pt_surface));
        sheet.draw(canvas);
        return save(bitmap, name);
    }

    private static void assertNotNullish(Object value, String message) {
        if (value == null) throw new IllegalStateException(message);
    }

    /** Full-height capture of the scrolling column, so off-screen content can be reviewed too. */
    static File saveColumn(android.app.Activity activity, int viewId, String name) throws Exception {
        View column = activity.findViewById(viewId);
        assertNotNullish(column, "column " + viewId);
        int w = column.getWidth() > 0 ? column.getWidth() : width();
        int h = Math.max(column.getHeight(), column.getMeasuredHeight());
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(androidx.core.content.ContextCompat.getColor(app(), R.color.pt_bg));
        column.draw(canvas);
        return save(bitmap, name);
    }

    /** AlertDialog wrapper so buttons / single-choice lists are reachable on API 21+ styles. */
    static androidx.appcompat.app.AlertDialog alertDialog(Dialog dialog) {
        return (androidx.appcompat.app.AlertDialog) dialog;
    }

    /** Newest showing dialog (sheets, MaterialAlertDialogs) or null. */
    static Dialog lastDialog() {
        Dialog latest = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        if (latest != null && latest.isShowing()) return latest;
        android.app.AlertDialog alert = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        return alert != null && alert.isShowing() ? alert : null;
    }

    static void clickButton(Dialog dialog, int which) {
        Button button = alertDialog(dialog).getButton(which);
        if (button != null) button.performClick();
    }

    static Intent home() { return new Intent(app(), MainActivity.class); }
}
