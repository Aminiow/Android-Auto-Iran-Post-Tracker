package com.aminio.iranposttracker;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.widget.NestedScrollView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;

/**
 * The parcel detail sheet: identity header, the four-stage progress strip, the per-stage timeline
 * and the entry point for the accepted-parcel receipt.
 */
final class Sheets {

    private final MainActivity host;
    private final Context c;
    private final Handler main = new Handler(Looper.getMainLooper());

    private BottomSheetDialog current;
    private String currentKey = "";
    /** The open sheet's own toast layer, so toasts render over the sheet rather than behind it. */
    private View sheetToast;

    private Store.Parcel parcel;
    private LinearLayout stepsHost, timelineHost;
    private TextView stageTitle, stageDate;
    private int stage = -1;

    Sheets(MainActivity host) {
        this.host = host;
        this.c = host;
    }

    boolean isOpen() { return current != null && current.isShowing(); }
    String key() { return currentKey; }

    void close() {
        if (current != null && current.isShowing()) current.dismiss();
        current = null;
        currentKey = "";
    }

    /** Entry point used by the list, the CAPTCHA flow and the auto-lock overlay restore. */
    void show(long id) {
        Store.Parcel found = host.store().byId(id);
        if (found == null) { host.refresh(); return; }
        parcel = found;
        stage = -1;
        render();
    }

    void render() {
        final Store.Parcel p = parcel;
        if (p == null) return;
        View root = LayoutInflater.from(c).inflate(R.layout.sheet_parcel, null);
        final View toast = root.findViewById(R.id.sheetToast);
        sheetToast = toast;
        stepsHost = root.findViewById(R.id.stepsHost);
        timelineHost = root.findViewById(R.id.timelineHost);
        stageTitle = root.findViewById(R.id.stageTitle);
        stageDate = root.findViewById(R.id.stageDate);

        TextView heading = root.findViewById(R.id.detailTitle);
        heading.setText(title(p));
        Ui.script(heading, title(p));
        ((TextView) root.findViewById(R.id.detailCode)).setText(p.code);
        root.findViewById(R.id.detailCode).setOnLongClickListener(v -> {
            Ui.copy(c, p.code, p.code);
            Ui.toast(toast, host, Ui.T_OK, c.getString(R.string.code_copied), 2200);
            return true;
        });
        root.findViewById(R.id.btnCopyCode).setOnClickListener(v -> {
            Ui.copy(c, p.code, p.code);
            Ui.toast(toast, host, Ui.T_OK, c.getString(R.string.code_copied), 2200);
        });

        int state = StatusUi.stateFromFilter(null, p);
        TextView status = root.findViewById(R.id.detailStatus);
        status.setText(StatusUi.text(c, state));
        status.setTextColor(StatusUi.textColor(c, state));
        status.setBackground(pill(StatusUi.pillBackground(state)));
        round(root.findViewById(R.id.detailIconTile), Ui.color(c, StatusUi.pillBackground(state)), 16, 0, 0);
        ImageView icon = root.findViewById(R.id.detailIcon);
        int reached = StatusMapper.reachedStep(p.events);
        icon.setImageResource(StatusUi.stepIcon(reached));
        Ui.tint(icon, StatusUi.stepTint(c, reached));

        bindMobile(root, p);
        bindCourier(root, p);
        bindNotice(root, p, state);
        bindReceipt(root, p);

        MaterialButton track = root.findViewById(R.id.btnSheetTrack);
        track.setOnClickListener(v -> {
            host.trackOne(p);
            close();
        });
        root.findViewById(R.id.btnSheetCopy).setOnClickListener(v -> {
            Ui.copy(c, title(p), Timeline.text(c, p));
            Ui.toast(toast, host, Ui.T_OK, c.getString(R.string.timeline_copied), 2200);
        });
        root.findViewById(R.id.btnSheetImage).setOnClickListener(v -> exportTimelineImage(p, toast));
        root.findViewById(R.id.btnSheetDelete).setOnClickListener(v ->
                host.confirmDelete(p, () -> close()));

        open(root, "detail:" + p.id);
        paint();
    }

    /** Re-draws the strip + list for the selected stage without reopening the sheet. */
    private void paint() {
        final Store.Parcel p = parcel;
        int reached = StatusMapper.reachedStep(p.events);
        int selected = stage < 0 ? Math.max(reached, 0) : stage;
        stage = selected;
        Timeline.steps(stepsHost, p, selected, reached, step -> {
            stage = step;
            paint();
        });
        stageTitle.setText(c.getString(R.string.stage_details, stepName(selected)));
        String date = Timeline.datesFor(p)[Math.max(0, Math.min(3, selected))];
        stageDate.setText(c.getString(R.string.stage_date,
                date == null || date.isEmpty() ? c.getString(R.string.details_no_date) : date));
        stageDate.setVisibility(View.VISIBLE);
        Timeline.events(timelineHost, p, stage, () -> openReceiptFlow());
        Ui.appear(timelineHost);
    }

    private String stepName(int index) {
        int[] res = {R.string.step_accept, R.string.step_prepare, R.string.step_transit, R.string.step_deliver};
        return c.getString(res[index < 0 ? 0 : Math.min(3, index)]);
    }

    /** Renders the FULL tracking timeline (all steps, oldest→newest) to a PNG in Downloads. */
    private void exportTimelineImage(final Store.Parcel p, final View toast) {
        int width = c.getResources().getDisplayMetrics().widthPixels;
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(c, 16);
        col.setPadding(pad, pad, pad, pad);
        TextView head = new TextView(c);
        head.setText(title(p));
        head.setTextSize(18);
        head.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        head.setTextColor(Ui.color(c, R.color.pt_text));
        col.addView(head);
        TextView code = new TextView(c);
        code.setText(p.code);
        code.setTextSize(13);
        code.setTextColor(Ui.color(c, R.color.pt_text_muted));
        code.setTextDirection(View.TEXT_DIRECTION_LTR);
        col.addView(code);
        View gap = new View(c);
        gap.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 8)));
        col.addView(gap);
        Timeline.events(col, p, -1, null);
        Ui.fonts(col);
        col.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        col.layout(0, 0, width, col.getMeasuredHeight());
        Ui.saveImage(c, Ui.captureView(col), "iranpost-timeline-" + p.code + ".png", toast, host);
    }

    // ------------------------------------------------------------------ mobile --
    private void bindMobile(View root, final Store.Parcel p) {
        LinearLayout row = root.findViewById(R.id.detailMobileRow);
        TextView value = root.findViewById(R.id.detailMobile);
        TextView change = root.findViewById(R.id.btnSetMobile);
        boolean known = p.mobile != null && !p.mobile.isEmpty();
        row.setVisibility(known ? View.VISIBLE : View.GONE);
        if (!known) {
            value.setText("");
            change.setText(R.string.field_mobile);
        } else {
            value.setText(p.mobileVisible ? Valid.formatMobile(p.mobile) : Valid.maskMobile(p.mobile));
            change.setText(R.string.change);
        }
        change.setOnClickListener(v -> host.phoneGate(p, this::refreshReceiptCard));
    }

    /** Shows the delivery courier and, when cached, their photo. Hidden entirely when unknown. */
    private void bindCourier(View root, Store.Parcel p) {
        View card = root.findViewById(R.id.courierCard);
        boolean hasName = p.courier != null && !p.courier.isEmpty();
        if (!hasName) { card.setVisibility(View.GONE); return; }
        card.setVisibility(View.VISIBLE);
        ((TextView) root.findViewById(R.id.courierName)).setText(p.courier);
        ImageView avatar = root.findViewById(R.id.courierAvatar);
        boolean hasPhoto = p.courierImage != null && !p.courierImage.isEmpty() && !p.courierImage.startsWith("http");
        if (hasPhoto) {
            Ui.loadAvatar(avatar, p.courierImage);
            androidx.core.widget.ImageViewCompat.setImageTintList(avatar, null);
        } else {
            avatar.setImageResource(R.drawable.ic_user);
            Ui.tint(avatar, Ui.color(c, R.color.st_delivered));
        }
    }

    private void bindNotice(View root, Store.Parcel p, int state) {
        LinearLayout notice = root.findViewById(R.id.detailsNotice);
        String message = p.status == null ? "" : p.status;
        if (state == StatusUi.S_ACTIVE || message.isEmpty()) {
            notice.setVisibility(View.GONE);
            return;
        }
        notice.setVisibility(View.VISIBLE);
        ((TextView) root.findViewById(R.id.detailsNoticeText)).setText(message);
        ImageView icon = root.findViewById(R.id.detailsNoticeIcon);
        int background, tint;
        switch (state) {
            case StatusUi.S_DELIVERED:
                background = R.drawable.bg_notice_ok; tint = R.color.notice_ok_fg;
                icon.setImageResource(R.drawable.ic_check_circle);
                break;
            case StatusUi.S_SKIPPED:
                background = R.drawable.bg_notice_info; tint = R.color.notice_info_fg;
                icon.setImageResource(R.drawable.ic_info_circle);
                break;
            default:
                background = R.drawable.bg_notice_danger; tint = R.color.notice_danger_fg;
                icon.setImageResource(R.drawable.ic_alert_triangle);
        }
        notice.setBackgroundResource(background);
        icon.setColorFilter(Ui.color(c, tint));
        ((TextView) root.findViewById(R.id.detailsNoticeText))
                .setTextColor(Ui.color(c, tint));
    }

    // ----------------------------------------------------------------- receipt --
    private MaterialButton receiptButton;

    private void bindReceipt(View root, final Store.Parcel p) {
        receiptButton = root.findViewById(R.id.btnReceipt);
        TextView note = root.findViewById(R.id.receiptCardNote);
        boolean stored = p.receipt != null && !p.receipt.isEmpty();
        receiptButton.setText(R.string.receipt_button);
        note.setText(stored && p.receiptTime > 0
                ? c.getString(R.string.receipt_stored_at,
                android.text.format.DateFormat.format("yyyy-MM-dd HH:mm", p.receiptTime))
                : c.getString(R.string.details_no_mobile_note));
        root.findViewById(R.id.receiptCard).setOnClickListener(v -> openReceiptFlow());
        receiptButton.setOnClickListener(v -> openReceiptFlow());
    }

    private void refreshReceiptCard() {
        if (receiptButton != null) {
            boolean stored = parcel.receipt != null && !parcel.receipt.isEmpty();
            receiptButton.setText(R.string.receipt_button);
        }
    }

    private void openReceiptFlow() {
        if (parcel == null) return;
        boolean needsMobile = parcel.mobile == null || parcel.mobile.isEmpty();
        if (needsMobile) {
            Ui.toast(sheetToast, host, Ui.T_WARN, c.getString(R.string.receipt_missing_mobile), 3200);
            host.phoneGate(parcel, this::refreshReceiptCard);
            return;
        }
        host.loadReceipt(parcel, result -> showReceipt(result));
    }

    /** Opens the receipt sheet for a specific parcel and result. */
    void preview(Store.Parcel target, Tracker.Details result) {
        if (target != null) parcel = target;
        showReceipt(result);
    }

    /** Fill the sheet with the receipt sheet on top (kept as its own view so the timeline stays). */
    void showReceipt(Tracker.Details result) {
        if (result == null) return;
        View root = LayoutInflater.from(c).inflate(R.layout.sheet_receipt, null);
        sheetToast = root.findViewById(R.id.sheetToast);
        LinearLayout body = root.findViewById(R.id.receiptBody);
        View loading = root.findViewById(R.id.receiptLoading);
        LinearLayout error = root.findViewById(R.id.receiptError);
        TextView errorText = root.findViewById(R.id.receiptErrorText);
        ((TextView) root.findViewById(R.id.receiptCode)).setText(parcel.code);
        String accept = result.receipt.acceptLine == null || result.receipt.acceptLine.isEmpty()
                ? StatusMapper.splitWhen(StatusMapper.parts(
                StatusMapper.acceptLine(parcel.events))[1])[0] : result.receipt.acceptLine;
        ((TextView) root.findViewById(R.id.receiptAccept))
                .setText(c.getString(R.string.receipt_accept, accept));
        loading.setVisibility(View.GONE);

        if (!result.ok()) {
            error.setVisibility(View.VISIBLE);
            errorText.setText(message(result));
            MaterialButton retry = root.findViewById(R.id.btnReceiptRetry);
            retry.setOnClickListener(v -> {
                close();
                openReceiptFlow();
            });
            root.findViewById(R.id.btnReceiptRefresh).setVisibility(View.GONE);
            root.findViewById(R.id.btnReceiptCopy).setVisibility(View.GONE);
            open(root, "receipt:" + parcel.id);
            Ui.toast(sheetToast, host, errorKind(result), message(result), 4200);
            return;
        }

        error.setVisibility(View.GONE);
        body.setVisibility(View.VISIBLE);
        ReceiptView.fill(c, body, result.receipt);
        root.findViewById(R.id.btnReceiptRefresh).setOnClickListener(v -> {
            close();
            host.loadReceipt(parcel, renewed -> showReceipt(renewed));
        });
        root.findViewById(R.id.btnReceiptCopy).setOnClickListener(v -> {
            String full = title(parcel) + "\n" + parcel.code + "\n" + result.receipt.asText();
            Ui.copy(c, title(parcel), full);
            Ui.toast(root.findViewById(R.id.sheetToast), host, Ui.T_OK, c.getString(R.string.notify_copied), 2200);
        });
        root.findViewById(R.id.btnReceiptImage).setOnClickListener(v -> {
            android.graphics.Bitmap bmp = Ui.captureView(body);
            Ui.saveImage(c, bmp, "iranpost-receipt-" + parcel.code + ".png", root.findViewById(R.id.sheetToast), host);
        });
        open(root, "receipt:" + parcel.id);
    }

    private int errorKind(Tracker.Details result) {
        return result.reason == Tracker.NETWORK ? Ui.T_ERR : Ui.T_WARN;
    }

    private String message(Tracker.Details result) {
        switch (result.reason) {
            case Tracker.NEED_MOBILE: return c.getString(R.string.receipt_missing_mobile);
            case Tracker.NETWORK: return c.getString(R.string.receipt_network);
            case Tracker.EXPIRED: return c.getString(R.string.receipt_expired);
            case Tracker.REJECTED: return result.message == null || result.message.isEmpty()
                    ? c.getString(R.string.receipt_rejected) : result.message;
            default: return result.message == null || result.message.isEmpty()
                    ? c.getString(R.string.receipt_unavailable) : result.message;
        }
    }

    // ------------------------------------------------------------------ shared --
    private void open(View content, String key) {
        BottomSheetDialog dialog = new BottomSheetDialog(c);
        dialog.setContentView(content);
        Ui.direction(content, host.isPersian());
        Ui.fonts(content);
        try {
            View holder = (View) content.getParent();
            NestedScrollView scroll = content.findViewById(R.id.sheetScroll);
            if (scroll != null) scroll.setPadding(scroll.getPaddingLeft(), 0, scroll.getPaddingRight(), 0);
            if (holder != null) {
                BottomSheetBehavior behavior = BottomSheetBehavior.from(holder);
                behavior.setHideable(false);
                behavior.setFitToContents(true);
                behavior.setSkipCollapsed(true);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            }
        } catch (Exception ignored) {
        }
        currentKey = key;
        host.overlay(key);
        dialog.setOnDismissListener(d -> {
            if (current == dialog) { current = null; currentKey = ""; }
            // while the app is locking, keep the key so the sheet can be restored after unlocking
            if (host.isUnlocked()) host.overlay("");
        });
        current = dialog;
        dialog.show();
    }

    String title(Store.Parcel p) {
        return p == null ? "" : (p.label == null || p.label.isEmpty()
                ? c.getString(R.string.card_default_label, ParcelAdapter.tail(p.code, 5)) : p.label);
    }

    private GradientDrawable pill(int colorRes) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Ui.color(c, colorRes));
        d.setCornerRadius(Ui.dp(c, 999));
        return d;
    }

    private void round(View view, int fill, int radius, int stroke, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(Ui.dp(c, radius));
        if (stroke > 0) d.setStroke(Ui.dp(c, stroke), strokeColor);
        view.setBackground(d);
    }

    void dismissQuietly() { close(); }
}
