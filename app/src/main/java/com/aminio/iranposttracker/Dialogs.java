package com.aminio.iranposttracker;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioGroup;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/** Every dialog of the app: add parcel, mobile gate, CAPTCHA, appearance, lock settings, passcode. */
final class Dialogs {

    private final MainActivity host;
    private final Context c;
    private final LayoutInflater inflater;
    private AlertDialog current;
    private String key = "";

    Dialogs(MainActivity host) {
        this.host = host;
        this.c = host;
        this.inflater = LayoutInflater.from(host);
    }

    boolean isOpen() { return current != null && current.isShowing(); }
    String key() { return key; }

    void dismiss() {
        if (current != null && current.isShowing()) current.dismiss();
        current = null;
        key = "";
    }

    private AlertDialog show(View content, String overlayKey, boolean cancelable) {
        current = new MaterialAlertDialogBuilder(c)
                .setView(content)
                .setCancelable(cancelable)
                .create();
        Ui.fonts(content);
        Ui.direction(content, host.isPersian());
        key = overlayKey;
        host.overlay(overlayKey);
        current.setOnDismissListener(d -> {
            if (overlayKey.equals(key)) key = "";
            if (host.isUnlocked()) host.overlay("");
        });
        current.show();
        return current;
    }

    // ------------------------------------------------------------- digits fields --
    /** Keeps numeric fields ASCII and strips anything the postal site would reject. */
    private static void digitsOnly(final TextInputEditText field, final int max, final TextView counter,
                                   final TextInputLayout layout) {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int cnt, int after) {}
            @Override public void onTextChanged(CharSequence s, int st, int before, int count) {}
            @Override public void afterTextChanged(Editable editable) {
                String clean = Valid.digits(editable.toString());
                if (max > 0 && clean.length() > max) clean = clean.substring(0, max);
                if (!clean.equals(editable.toString())) {
                    editable.replace(0, editable.length(), clean);
                }
                if (counter != null) counter.setText(c0(field).getString(R.string.mobile_digits_count, clean.length()));
                if (layout != null && layout.isErrorEnabled()) layout.setError(null);
            }
        });
    }

    private static Context c0(View v) { return v.getContext(); }

    // ---------------------------------------------------------------- add parcel --
    void addParcel(final String prefillLabel) {
        View root = inflater.inflate(R.layout.dialog_add_parcel, null);
        final TextInputLayout codeLayout = root.findViewById(R.id.codeLayout);
        final TextInputEditText code = root.findViewById(R.id.codeField);
        final TextInputEditText label = root.findViewById(R.id.nameField);
        final TextInputEditText mobile = root.findViewById(R.id.mobileField);
        final TextInputLayout mobileLayout = root.findViewById(R.id.mobileLayout);
        final TextView count = root.findViewById(R.id.codeCount);
        final MaterialSwitch showMobile = root.findViewById(R.id.showMobile);
        if (prefillLabel != null && !prefillLabel.isEmpty()) label.setText(prefillLabel);

        code.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable e) {
                String digits = Valid.digits(e.toString());
                if (!digits.equals(e.toString())) e.replace(0, e.length(), digits);
                count.setText(c.getString(R.string.mobile_digits_count, digits.length()));
                codeLayout.setError(null);
            }
        });
        digitsOnly(mobile, 11, null, mobileLayout);
        code.setText("");

        root.findViewById(R.id.btnPrimary).setOnClickListener(v -> {
            String value = Valid.digits(code.getText().toString());
            String number = Valid.digits(mobile.getText().toString());
            boolean bad = false;
            if (value.isEmpty()) { codeLayout.setError(c.getString(R.string.err_code_empty)); bad = true; }
            else if (!Valid.isTrackingCode(value)) { codeLayout.setError(c.getString(R.string.err_code_invalid)); bad = true; }
            if (!number.isEmpty() && !Valid.isMobile(number)) {
                mobileLayout.setError(c.getString(R.string.err_mobile_invalid)); bad = true;
            }
            if (bad) { Ui.shake(root.findViewById(R.id.dialogRoot)); return; }
            if (!host.addParcel(value, label.getText().toString().trim(), number, showMobile.isChecked())) {
                mobileLayout.setError(null);
                codeLayout.setError(c.getString(R.string.err_duplicate));
                Ui.shake(codeLayout);
                return;
            }
            dismiss();
        });
        View cancel = root.findViewById(R.id.btnNegative);
        if (cancel != null) cancel.setOnClickListener(v -> dismiss());
        View close = root.findViewById(R.id.btnDismiss);
        if (close != null) close.setOnClickListener(v -> dismiss());
        show(root, "add", true);
    }

    // ---------------------------------------------------------------- mobile gate --
    interface DetailsCallback { void onResult(Tracker.Details result); }

    void phoneGate(final Store.Parcel parcel, final boolean prefill, final DetailsCallback callback) {
        View root = inflater.inflate(R.layout.dialog_phone_gate, null);
        final TextInputLayout layout = root.findViewById(R.id.gateMobileLayout);
        final TextInputEditText field = root.findViewById(R.id.gateMobileField);
        final MaterialSwitch visible = root.findViewById(R.id.gateShowMobile);
        final MaterialButton submit = root.findViewById(R.id.btnGateSubmit);
        final ProgressBar progress = root.findViewById(R.id.gateProgress);
        ((TextView) root.findViewById(R.id.gateCode)).setText(parcel.code);
        if (prefill && parcel.mobile != null && !parcel.mobile.isEmpty()) field.setText(Valid.formatMobile(parcel.mobile));
        visible.setChecked(parcel.mobileVisible);
        digitsOnly(field, 11, null, layout);
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int d) {}
            @Override public void afterTextChanged(Editable e) { layout.setError(null); }
        });

        submit.setOnClickListener(v -> {
            String number = Valid.digits(field.getText().toString());
            if (number.isEmpty()) {
                layout.setError(c.getString(R.string.err_mobile_empty));
                Ui.shake(layout);
                return;
            }
            if (!Valid.isMobile(number)) {
                layout.setError(c.getString(R.string.err_mobile_invalid));
                Ui.shake(layout);
                return;
            }
            layout.setError(null);
            submit.setEnabled(false);
            submit.setText(R.string.phone_gate_verifying);
            progress.setVisibility(View.VISIBLE);
            host.setMobileAndLoad(parcel, number, visible.isChecked(), result -> {
                submit.setEnabled(true);
                submit.setText(R.string.phone_gate_submit);
                progress.setVisibility(View.GONE);
                if (result == null || result.ok()) {
                    dismiss();
                    Ui.toast(host, Ui.T_OK, c.getString(R.string.phone_gate_saved), 2400);
                } else if (result.reason == Tracker.NOT_FOUND || result.reason == Tracker.REJECTED
                        || result.reason == Tracker.EXPIRED) {
                    layout.setError(message(result));
                }
                if (callback != null) callback.onResult(result);
            });
        });
        View close = root.findViewById(R.id.btnDismiss);
        if (close != null) close.setOnClickListener(v -> dismiss());
        show(root, "gate:" + parcel.id, true);
    }

    private String message(Tracker.Details result) {
        switch (result.reason) {
            case Tracker.NETWORK: return c.getString(R.string.receipt_network);
            case Tracker.EXPIRED: return c.getString(R.string.receipt_expired);
            case Tracker.NEED_MOBILE: return c.getString(R.string.receipt_missing_mobile);
            default: return result.message == null || result.message.isEmpty()
                    ? c.getString(R.string.receipt_unavailable) : result.message;
        }
    }

    // ------------------------------------------------------------------- captcha --
    interface CaptchaSubmit { void send(String value); }

    void captcha(final Store.Parcel parcel, final byte[] image, final String type, final long expiresAt,
                 final CaptchaSubmit submit) {
        if (isOpen() && "captcha".equals(key)) return;
        View root = inflater.inflate(R.layout.dialog_captcha, null);
        final TextInputLayout layout = root.findViewById(R.id.captchaLayout);
        final TextInputEditText field = root.findViewById(R.id.captchaField);
        final TextView countdown = root.findViewById(R.id.captchaCountdown);
        final LinearProgressIndicator bar = root.findViewById(R.id.captchaBar);
        ImageView picture = root.findViewById(R.id.captchaImage);
        WebView web = root.findViewById(R.id.captchaWeb);
        ProgressBar loading = root.findViewById(R.id.captchaLoading);
        loading.setVisibility(View.GONE);
        root.findViewById(R.id.captchaFrame).setBackgroundResource(R.drawable.bg_captcha_frame);

        boolean svg = type != null && type.toLowerCase(java.util.Locale.ROOT).contains("svg")
                || headIsSvg(image);
        if (svg) {
            picture.setVisibility(View.GONE);
            web.setVisibility(View.VISIBLE);
            web.getSettings().setJavaScriptEnabled(false);
            web.getSettings().setAllowFileAccess(false);
            String data = android.util.Base64.encodeToString(image, android.util.Base64.NO_WRAP);
            web.loadDataWithBaseURL("https://tracking.post.ir/",
                    "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>"
                            + "<body style='margin:0;background:#fff;display:flex;justify-content:center;align-items:center;min-height:110px'>"
                            + "<img style='max-width:100%;max-height:120px;object-fit:contain' src='data:image/svg+xml;base64,"
                            + data + "'></body></html>", "text/html", "UTF-8", null);
        } else {
            web.setVisibility(View.GONE);
            picture.setVisibility(View.VISIBLE);
            android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeByteArray(image, 0, image.length);
            if (bitmap != null) picture.setImageBitmap(bitmap);
        }

        final long[] tick = new long[]{System.currentTimeMillis()};
        final Runnable[] holder = new Runnable[1];
        holder[0] = () -> {
            if (!isOpen()) return;
            long left = expiresAt - System.currentTimeMillis();
            if (left <= 0) {
                dismiss();
                host.captchaExpired(parcel);
                return;
            }
            countdown.setText(c.getString(R.string.captcha_expires, (int) ((left + 999) / 1000)));
            bar.setProgress((int) Math.min(100, left * 100 / Tracker.CAPTCHA_TTL));
            tick[0] = left;
            main.postDelayed(holder[0], 500);
        };
        main.post(holder[0]);
        bar.setMax((int) Tracker.CAPTCHA_TTL / 1000);
        bar.setProgress((int) Tracker.CAPTCHA_TTL / 1000);

        root.findViewById(R.id.btnCaptchaSubmit).setOnClickListener(v -> {
            String value = field.getText().toString().trim();
            if (value.isEmpty()) {
                layout.setError(c.getString(R.string.captcha_empty));
                Ui.shake(layout);
                return;
            }
            if (System.currentTimeMillis() >= expiresAt) {
                dismiss();
                host.captchaExpired(parcel);
                return;
            }
            dismiss();
            submit.send(value);
        });
        root.findViewById(R.id.btnCaptchaLater).setOnClickListener(v -> dismiss());
        field.setOnEditorActionListener((tv, actionId, event) -> {
            View button = root.findViewById(R.id.btnCaptchaSubmit);
            if (button != null) button.performClick();
            return true;
        });
        show(root, "captcha", true);
    }

    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

    private static boolean headIsSvg(byte[] bytes) {
        if (bytes == null) return false;
        String head = new String(bytes, 0, Math.min(bytes.length, 512)).toLowerCase(java.util.Locale.ROOT).trim();
        return head.contains("<svg");
    }

    // ---------------------------------------------------------------- appearance --
    void appearance() {
        View root = inflater.inflate(R.layout.dialog_appearance, null);
        MaterialButtonToggleGroup themes = root.findViewById(R.id.themeGroup);
        MaterialButtonToggleGroup langs = root.findViewById(R.id.langGroup);
        String theme = host.themeName();
        themes.check("dark".equals(theme) ? R.id.themeDark : R.id.themeLight);
        langs.check(host.isPersian() ? R.id.langFa : R.id.langEn);
        root.findViewById(R.id.btnPrimary).setOnClickListener(v -> {
            String newTheme = themes.getCheckedButtonId() == R.id.themeDark ? "dark" : "light";
            boolean fa = langs.getCheckedButtonId() == R.id.langFa;
            dismiss();
            host.applyAppearance(newTheme, fa);
        });
        root.findViewById(R.id.btnNegative).setOnClickListener(v -> dismiss());
        show(root, "appearance", true);
    }

    void language() {
        String[] items = {c.getString(R.string.lang_fa), c.getString(R.string.lang_en)};
        final boolean toPersian = !host.isPersian();
        current = new MaterialAlertDialogBuilder(c)
                .setTitle(R.string.appearance_section_language)
                .setSingleChoiceItems(items, host.isPersian() ? 0 : 1, (dialog, which) -> {
                    dialog.dismiss();
                    host.applyAppearance(host.themeName(), which == 0);
                })
                .setNegativeButton(R.string.cancel, null)
                .create();
        Ui.fonts(current.getWindow() == null ? null : current.getWindow().getDecorView());
        key = "language";
        host.overlay(key);
        current.setOnDismissListener(d -> { key = ""; host.overlay(""); });
        current.show();
    }

    // -------------------------------------------------------------- lock settings --
    void lockSettings() {
        View root = inflater.inflate(R.layout.dialog_lock_settings, null);
        final MaterialSwitch enabled = root.findViewById(R.id.lockEnable);
        final RadioGroup modes = root.findViewById(R.id.lockModes);
        final TextInputEditText hours = root.findViewById(R.id.lockHoursField);
        final TextInputEditText minutes = root.findViewById(R.id.lockMinutesField);
        final TextInputEditText seconds = root.findViewById(R.id.lockSecondsField);
        final TextView note = root.findViewById(R.id.lockOffNote);

        android.content.SharedPreferences p = host.prefs();
        enabled.setChecked(p.getBoolean("lockEnabled", true));
        note.setVisibility(enabled.isChecked() ? View.GONE : View.VISIBLE);
        enabled.setOnCheckedChangeListener((b, checked) -> note.setVisibility(checked ? View.GONE : View.VISIBLE));
        String mode = p.getString("lockMode", "duration");
        modes.check("immediate".equals(mode) ? R.id.modeImmediate : "never".equals(mode) ? R.id.modeNever : R.id.modeDuration);
        long ms = p.getLong("lockMs", 300_000L);
        hours.setText(String.valueOf(ms / 3_600_000L));
        minutes.setText(String.valueOf(ms % 3_600_000L / 60_000L));
        seconds.setText(String.valueOf(ms % 60_000L / 1000L));

        root.findViewById(R.id.btnPrimary).setOnClickListener(v -> {
            long duration = (num(hours) * 3600 + num(minutes) * 60 + num(seconds)) * 1000L;
            if (enabled.isChecked() && modes.getCheckedRadioButtonId() == R.id.modeDuration && duration < 1000) {
                ((TextInputLayout) root.findViewById(R.id.lockSecondsLayout))
                        .setError(c.getString(R.string.lock_min_one_second));
                return;
            }
            String chosen = modes.getCheckedRadioButtonId() == R.id.modeImmediate ? "immediate"
                    : modes.getCheckedRadioButtonId() == R.id.modeNever ? "never" : "duration";
            host.saveLock(enabled.isChecked(), chosen, duration);
            dismiss();
        });
        root.findViewById(R.id.btnChangeCode).setOnClickListener(v -> {
            dismiss();
            host.openPasscode(false);
        });
        root.findViewById(R.id.btnRecovery).setOnClickListener(v -> {
            dismiss();
            host.forgotPasscode();
        });
        root.findViewById(R.id.btnLockNow).setOnClickListener(v -> {
            dismiss();
            host.lockNow();
        });
        show(root, "lockSettings", true);
    }

    private static long num(TextView field) {
        try { return Math.max(0, Long.parseLong(field.getText().toString().trim())); }
        catch (Exception e) { return 0; }
    }

    // ------------------------------------------------------------------ passcode --
    void passcode(final boolean verified) {
        View root = inflater.inflate(R.layout.dialog_passcode, null);
        final TextInputLayout currentLayout = root.findViewById(R.id.pcCurrentLayout);
        final TextInputEditText currentField = root.findViewById(R.id.pcCurrentField);
        final TextInputEditText one = root.findViewById(R.id.pcNewField);
        final TextInputEditText two = root.findViewById(R.id.pcConfirmField);
        currentLayout.setVisibility(verified ? View.GONE : View.VISIBLE);
        root.findViewById(R.id.btnPrimary).setOnClickListener(v -> {
            String old = currentField.getText().toString();
            String next = one.getText().toString();
            String again = two.getText().toString();
            if (!verified && !host.passcodeMatches(old)) {
                currentLayout.setError(c.getString(R.string.err_current_passcode));
                Ui.shake(currentLayout);
                return;
            }
            if (!Valid.isPasscode(next)) {
                ((TextInputLayout) root.findViewById(R.id.pcNewLayout)).setError(c.getString(R.string.err_passcode_short));
                return;
            }
            if (!next.equals(again)) {
                ((TextInputLayout) root.findViewById(R.id.pcConfirmLayout)).setError(c.getString(R.string.err_passcode_match));
                return;
            }
            host.setPasscode(next);
            dismiss();
            Ui.toast(host, Ui.T_OK, c.getString(R.string.passcode_updated), 2400);
        });
        root.findViewById(R.id.btnNegative).setOnClickListener(v -> dismiss());
        show(root, verified ? "resetPasscode" : "passcode", true);
    }

    // -------------------------------------------------------------------- prompts --
    void confirm(String title, String message, String positive, Runnable onYes) {
        current = new MaterialAlertDialogBuilder(c)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(positive, (d, w) -> onYes.run())
                .create();
        key = "confirm";
        current.setOnDismissListener(d -> { key = ""; host.overlay(""); });
        Ui.fonts(current.getWindow() == null ? null : current.getWindow().getDecorView());
        current.show();
    }

    /** A three-way choice: positive and neutral run a callback, negative just dismisses. */
    void confirm3(String title, String message, String positive, String neutral, Runnable onPositive, Runnable onNeutral) {
        current = new MaterialAlertDialogBuilder(c)
                .setTitle(title)
                .setMessage(message)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(positive, (d, w) -> onPositive.run())
                .setNeutralButton(neutral, (d, w) -> onNeutral.run())
                .create();
        key = "confirm";
        current.setOnDismissListener(d -> { key = ""; host.overlay(""); });
        Ui.fonts(current.getWindow() == null ? null : current.getWindow().getDecorView());
        current.show();
    }

    void recoveryPrompt() {
        current = new MaterialAlertDialogBuilder(c)
                .setTitle(R.string.recovery_prompt_title)
                .setMessage(R.string.recovery_prompt_body)
                .setNegativeButton(R.string.later, (d, w) -> host.afterRecoveryPrompt(false))
                .setPositiveButton(R.string.recovery_save_file, (d, w) -> host.saveRecoveryFile())
                .create();
        Ui.fonts(current.getWindow() == null ? null : current.getWindow().getDecorView());
        current.show();
    }

    void recoveryChoice() {
        current = new MaterialAlertDialogBuilder(c)
                .setTitle(R.string.recovery_choose_title)
                .setMessage(R.string.recovery_choose_body)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.recovery_choose_file, (d, w) -> host.chooseRecoveryFile())
                .create();
        Ui.fonts(current.getWindow() == null ? null : current.getWindow().getDecorView());
        current.show();
    }

    void notificationPrompt() {
        current = new MaterialAlertDialogBuilder(c)
                .setTitle(R.string.notify_prompt_title)
                .setMessage(R.string.notify_prompt_body)
                .setNegativeButton(R.string.notify_disable, (d, w) -> host.setNotificationsEnabled(false))
                .setPositiveButton(R.string.notify_enable, (d, w) -> host.enableNotifications())
                .create();
        Ui.fonts(current.getWindow() == null ? null : current.getWindow().getDecorView());
        current.show();
    }

    /** The CAPTCHA countdown needs to stop when the dialog is gone. */
    void stopTicking() { main.removeCallbacksAndMessages(null); }
}
