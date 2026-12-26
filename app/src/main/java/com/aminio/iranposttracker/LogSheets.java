package com.aminio.iranposttracker;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.widget.NestedScrollView;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.materialswitch.MaterialSwitch;
import java.util.ArrayList;
import java.util.List;

import androidx.core.app.NotificationManagerCompat;

/** Notification history and raw tracking logs, both as redesigned bottom sheets. */
final class LogSheets {

    /** Level filter chips, in order. A log is shown when its level is at or above the selection. */
    private static final String[] LEVEL_KEYS = {"All", "Verbose", "Debug", "Info", "Warning", "Critical", "None"};
    private static final int[] LEVEL_MIN = {-1, Store.LV_VERBOSE, Store.LV_DEBUG, Store.LV_INFO,
            Store.LV_WARNING, Store.LV_CRITICAL, Integer.MAX_VALUE};

    private final MainActivity host;
    private final Context c;
    private BottomSheetDialog current;
    private String key = "";
    private int levelIdx = 0;
    private final List<String[]> filtered = new ArrayList<>();

    LogSheets(MainActivity host) {
        this.host = host;
        this.c = host;
    }

    boolean isOpen() { return current != null && current.isShowing(); }
    String key() { return key; }

    void close() {
        if (current != null && current.isShowing()) current.dismiss();
        current = null;
        key = "";
    }

    /**
     * @param logs true shows the raw diagnostic log (with a level filter), false shows delivered notifications.
     */
    void show(final boolean logs) {
        View root = LayoutInflater.from(c).inflate(R.layout.sheet_log, null);
        TextView kicker = root.findViewById(R.id.logKicker);
        TextView title = root.findViewById(R.id.logTitle);
        View statusCard = root.findViewById(R.id.logStatusCard);
        View levelScroll = root.findViewById(R.id.logLevelScroll);
        final ChipGroup levelGroup = root.findViewById(R.id.logLevelGroup);
        final LinearLayout column = root.findViewById(R.id.logColumn);
        kicker.setText(logs ? R.string.logs_page_kicker : R.string.notify_page_kicker);
        title.setText(logs ? R.string.logs_page_title : R.string.notify_page_title);
        statusCard.setVisibility(logs ? View.GONE : View.VISIBLE);
        levelScroll.setVisibility(logs ? View.VISIBLE : View.GONE);

        if (!logs) {
            final MaterialSwitch toggle = root.findViewById(R.id.logSwitch);
            boolean allowed = NotificationManagerCompat.from(c).areNotificationsEnabled();
            TextView statusTitle = root.findViewById(R.id.logStatusTitle);
            ImageView statusIcon = root.findViewById(R.id.logStatusIcon);
            statusTitle.setText(allowed ? R.string.notify_on_title : R.string.notify_off_title);
            statusIcon.setImageResource(allowed ? R.drawable.ic_bell : R.drawable.ic_bell_off);
            Ui.tint(statusIcon, Ui.color(c, allowed ? R.color.st_delivered : R.color.st_stopped));
            toggle.setChecked(allowed && host.prefs().getBoolean("notificationsEnabled", true));
            toggle.setOnCheckedChangeListener((b, checked) -> {
                host.prefs().edit().putBoolean("notificationsEnabled", checked).apply();
                if (checked) host.enableNotifications();
            });
            root.findViewById(R.id.btnNotifSettings).setOnClickListener(v -> host.openNotificationSettings());

            View batteryCard = root.findViewById(R.id.logBatteryCard);
            boolean ignoring = host.isIgnoringBattery();
            batteryCard.setVisibility(ignoring ? View.GONE : View.VISIBLE);
            if (!ignoring) {
                ImageView batteryIcon = root.findViewById(R.id.logBatteryIcon);
                batteryIcon.setImageResource(R.drawable.ic_battery_alert);
                Ui.tint(batteryIcon, Ui.color(c, R.color.st_expired));
                root.findViewById(R.id.btnBatterySettings).setOnClickListener(v -> host.requestBatteryExemption());
            }
        }

        final List<String[]> rows = host.store().historyRows();

        if (logs) {
            levelGroup.removeAllViews();
            LayoutInflater inflater = LayoutInflater.from(c);
            for (int i = 0; i < LEVEL_KEYS.length; i++) {
                Chip chip = (Chip) inflater.inflate(R.layout.item_filter_chip, levelGroup, false);
                chip.setText(levelChipText(LEVEL_KEYS[i], LEVEL_MIN[i], rows));
                chip.setChecked(i == levelIdx);
                chip.setCheckable(true);
                final int idx = i;
                chip.setOnClickListener(v -> { levelIdx = idx; render(rows, column, true); });
                levelGroup.addView(chip);
            }
        }
        render(rows, column, logs);

        final View sheetToast = root.findViewById(R.id.sheetToast);
        root.findViewById(R.id.btnLogCopy).setOnClickListener(v -> {
            Ui.copy(c, "post-tracker", text(filtered));
            Ui.toast(sheetToast, host, Ui.T_OK, c.getString(logs ? R.string.logs_copied : R.string.notify_copied), 2400);
        });
        root.findViewById(R.id.btnLogClear).setOnClickListener(v -> host.confirm(
                c.getString(logs ? R.string.logs_clear : R.string.notify_clear),
                c.getString(logs ? R.string.logs_clear_confirm : R.string.notify_clear_confirm),
                c.getString(R.string.clear), () -> {
                    if (logs) host.store().clearFiltered(LEVEL_MIN[levelIdx]);
                    else host.store().clearHistory();
                    close();
                    show(logs);
                }));

        open(root, logs ? "logs" : "notifications");
    }

    private void render(List<String[]> rows, LinearLayout column, boolean byLevel) {
        filtered.clear();
        int min = LEVEL_MIN[levelIdx];
        for (String[] row : rows) {
            if (byLevel && min != -1) {
                int lvl = parseInt(row.length > 4 ? row[4] : "2", Store.LV_INFO);
                if (min == Integer.MAX_VALUE) continue;   // "None" hides everything
                if (lvl < min) continue;
            }
            filtered.add(row);
        }
        column.removeAllViews();
        if (filtered.isEmpty()) {
            TextView empty = new TextView(c);
            boolean hiddenByLevel = byLevel && min == Integer.MAX_VALUE;
            empty.setText(hiddenByLevel ? R.string.log_level_none : R.string.notify_empty);
            androidx.core.widget.TextViewCompat.setTextAppearance(empty, R.style.TextAppearance_PT_Body);
            empty.setTextColor(Ui.color(c, R.color.pt_text_muted));
            column.addView(empty);
        } else {
            for (String[] row : filtered) column.addView(line(row, byLevel));
        }
    }

    private View line(String[] row, boolean showLevel) {
        int level = parseInt(row.length > 4 ? row[4] : "2", Store.LV_INFO);
        LinearLayout line = new LinearLayout(c);
        line.setOrientation(LinearLayout.HORIZONTAL);
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(c, 10);
        line.setLayoutParams(lp);

        View dot = new View(c);
        android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
        circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        circle.setColor(Ui.color(c, showLevel ? levelColor(level)
                : ("1".equals(row[3]) ? R.color.st_delivered : R.color.pt_outline)));
        dot.setBackground(circle);
        android.widget.LinearLayout.LayoutParams dp = new android.widget.LinearLayout.LayoutParams(
                Ui.dp(c, 8), Ui.dp(c, 8));
        dp.topMargin = Ui.dp(c, 6);
        dot.setLayoutParams(dp);
        line.addView(dot);

        LinearLayout column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setLayoutParams(new android.widget.LinearLayout.LayoutParams(0,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        // time + optional level tag
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView when = new TextView(c);
        when.setText(row[0]);
        androidx.core.widget.TextViewCompat.setTextAppearance(when, R.style.TextAppearance_PT_Code);
        when.setTextColor(Ui.color(c, R.color.pt_text_faint));
        head.addView(when);
        if (showLevel) {
            TextView tag = new TextView(c);
            tag.setText(levelName(level));
            androidx.core.widget.TextViewCompat.setTextAppearance(tag, R.style.TextAppearance_PT_Label);
            tag.setTextColor(Ui.color(c, levelColor(level)));
            android.widget.LinearLayout.LayoutParams tp = new android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            tp.setMarginStart(Ui.dp(c, 8));
            head.addView(tag, tp);
            // Stable error code, so a developer can grep the exact failure from an exported log.
            String code = row.length > 5 ? row[5] : "";
            if (code != null && !code.isEmpty()) {
                TextView codeTag = new TextView(c);
                codeTag.setText(code);
                androidx.core.widget.TextViewCompat.setTextAppearance(codeTag, R.style.TextAppearance_PT_Code);
                codeTag.setTextColor(Ui.color(c, R.color.pt_text_faint));
                android.widget.LinearLayout.LayoutParams cp = new android.widget.LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                cp.setMarginStart(Ui.dp(c, 8));
                head.addView(codeTag, cp);
            }
        }
        column.addView(head);

        TextView title = new TextView(c);
        title.setText(row[1]);
        Ui.script(title, row[1]);
        androidx.core.widget.TextViewCompat.setTextAppearance(title, R.style.TextAppearance_PT_Label);
        title.setTextColor(Ui.color(c, R.color.brand_text));
        column.addView(title);

        TextView detail = new TextView(c);
        String body = row[2] == null || row[2].isEmpty() ? c.getString(R.string.details_no_events) : row[2];
        detail.setText(body);
        Ui.script(detail, body);
        androidx.core.widget.TextViewCompat.setTextAppearance(detail, R.style.TextAppearance_PT_Body);
        detail.setTextColor(Ui.color(c, R.color.pt_text));
        column.addView(detail);
        line.addView(column);
        return line;
    }

    private String text(List<String[]> rows) {
        StringBuilder out = new StringBuilder();
        for (String[] row : rows) {
            int level = parseInt(row.length > 4 ? row[4] : "2", Store.LV_INFO);
            String code = row.length > 5 ? row[5] : "";
            out.append(row[0]).append("  [").append(levelName(level)).append("]");
            if (code != null && !code.isEmpty()) out.append("  #").append(code);
            out.append(" ").append(row[1]).append(" — ").append(row[2]).append('\n');
        }
        return out.toString();
    }

    /** "Label  N" with the count in a level colour; the count is hidden when there is nothing to show. */
    private CharSequence levelChipText(String key, int min, List<String[]> rows) {
        String label = levelLabel(key);
        int count = 0;
        if (min != Integer.MAX_VALUE) {
            for (String[] row : rows) {
                int lvl = parseInt(row.length > 4 ? row[4] : "2", Store.LV_INFO);
                if (min < 0 || lvl >= min) count++;
            }
        }
        if (count <= 0) return label;
        String full = label + "  " + count;
        android.text.SpannableString sp = new android.text.SpannableString(full);
        sp.setSpan(new android.text.style.ForegroundColorSpan(Ui.color(c, levelCountColor(key))),
                label.length(), full.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sp;
    }

    private int levelCountColor(String key) {
        switch (key) {
            case "Verbose": return R.color.pt_text_faint;
            case "Debug": return R.color.st_skipped;
            case "Warning": return R.color.st_expired;
            case "Critical": return R.color.st_invalid;
            case "None": return R.color.pt_text_faint;
            default: return R.color.st_active;
        }
    }

    private String levelLabel(String key) {
        switch (key) {
            case "Verbose": return c.getString(R.string.lvl_verbose);
            case "Debug": return c.getString(R.string.lvl_debug);
            case "Info": return c.getString(R.string.lvl_info);
            case "Warning": return c.getString(R.string.lvl_warning);
            case "Critical": return c.getString(R.string.lvl_critical);
            case "None": return c.getString(R.string.lvl_none);
            default: return c.getString(R.string.lvl_all);
        }
    }

    private String levelName(int level) {
        switch (level) {
            case Store.LV_VERBOSE: return c.getString(R.string.lvl_verbose);
            case Store.LV_DEBUG: return c.getString(R.string.lvl_debug);
            case Store.LV_WARNING: return c.getString(R.string.lvl_warning);
            case Store.LV_CRITICAL: return c.getString(R.string.lvl_critical);
            case Store.LV_INFO: default: return c.getString(R.string.lvl_info);
        }
    }

    private int levelColor(int level) {
        switch (level) {
            case Store.LV_VERBOSE: return R.color.pt_text_faint;
            case Store.LV_DEBUG: return R.color.st_skipped;
            case Store.LV_WARNING: return R.color.st_expired;
            case Store.LV_CRITICAL: return R.color.st_invalid;
            case Store.LV_INFO: default: return R.color.st_active;
        }
    }

    private static int parseInt(String value, int fallback) {
        try { return Integer.parseInt(value.trim()); } catch (Exception e) { return fallback; }
    }

    private void open(View content, String overlayKey) {
        BottomSheetDialog dialog = new BottomSheetDialog(c);
        dialog.setContentView(content);
        Ui.direction(content, host.isPersian());
        Ui.fonts(content);
        try {
            View holder = (View) content.getParent();
            NestedScrollView scroll = content.findViewById(R.id.sheetScroll);
            com.google.android.material.floatingactionbutton.FloatingActionButton top =
                    content.findViewById(R.id.fabLogTop);
            if (scroll != null) {
                scroll.setPadding(scroll.getPaddingLeft(), Ui.dp(c, 8), scroll.getPaddingRight(), Ui.dp(c, 8));
                if (top != null) {
                    top.setOnClickListener(v -> scroll.smoothScrollTo(0, 0));
                    scroll.setOnScrollChangeListener((NestedScrollView sv, int x, int y, int ox, int oy) ->
                            top.setVisibility(y > Ui.dp(c, 200) ? View.VISIBLE : View.GONE));
                }
            }
            if (holder != null) {
                BottomSheetBehavior behavior = BottomSheetBehavior.from(holder);
                behavior.setHideable(false);
                behavior.setSkipCollapsed(true);
                behavior.setFitToContents(true);
                behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            }
        } catch (Exception ignored) {
        }
        key = overlayKey;
        host.overlay(overlayKey);
        dialog.setOnDismissListener(d -> {
            if (current == dialog) { current = null; key = ""; }
            if (host.isUnlocked()) host.overlay("");
        });
        current = dialog;
        dialog.show();
    }
}
