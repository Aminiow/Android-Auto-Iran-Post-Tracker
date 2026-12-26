package com.aminio.iranposttracker;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Builds the redesigned progress strip and the event timeline used by the parcel sheet, following
 * the four stages of the postal site (قبول → آماده‌سازی → رهسپاری → توزیع).
 */
final class Timeline {

    interface Callback {
        /** The user tapped "See more details" on the acceptance event. */
        void onMoreDetails();
    }

    private Timeline() {}

    // ------------------------------------------------------------------- steps --
    /**
     * Paints the 4-step strip. {@code selected} is tapped/highlighted, {@code reached} is the newest
     * stage the parcel actually achieved.
     */
    static void steps(LinearLayout host, Store.Parcel parcel, int selected, int reached,
                      final StageListener listener) {
        Context c = host.getContext();
        host.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(c);
        String[] icons = { "ic_step_accept", "ic_step_prepare", "ic_step_transit", "ic_step_deliver" };
        int[] titles = { R.string.step_accept, R.string.step_prepare, R.string.step_transit, R.string.step_deliver };
        String[] dates = datesFor(parcel);

        for (int step = 0; step < 4; step++) {
            final int index = step;
            View row = inflater.inflate(R.layout.item_step, host, false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = Ui.dp(c, step == 0 ? 0 : 4);
            lp.rightMargin = Ui.dp(c, step == 3 ? 0 : 4);
            row.setLayoutParams(lp);

            int state = step > reached ? 2 : step == reached ? 1 : 0;
            if (step == selected) state = state == 2 ? 3 : state + 3;   // 3 = selected+todo, 4/5/6 selected
            paint(row, c, state);

            ((ImageView) row.findViewById(R.id.stepIcon)).setImageResource(iconRes(c, icons[step]));
            ((TextView) row.findViewById(R.id.stepTitle)).setText(titles[step]);
            TextView date = row.findViewById(R.id.stepDate);
            date.setText(dates[step] == null || dates[step].isEmpty() ? c.getString(R.string.details_no_date) : dates[step]);
            row.setOnClickListener(v -> { if (listener != null) listener.onStage(index); });
            row.setContentDescription(c.getString(titles[step]));
            host.addView(row);
        }
    }

    interface StageListener { void onStage(int step); }

    private static int iconRes(Context c, String name) {
        return c.getResources().getIdentifier(name, "drawable", c.getPackageName());
    }

    private static void paint(View row, Context c, int state) {
        boolean selected = state >= 3;
        int plain = selected ? state - 3 : state;
        int bg, fg, sub;
        if (plain == 1) {           // current stage: gold
            bg = R.color.gold; fg = R.color.navy_900; sub = R.color.gold_ink;
        } else if (plain == 0) {    // done: navy
            bg = R.color.navy_800; fg = R.color.pt_on_brand; sub = R.color.pt_on_brand_muted;
        } else {                    // not reached yet
            bg = R.color.pt_surface_sunken; fg = R.color.pt_text_muted; sub = R.color.pt_text_faint;
        }
        if (selected && plain == 2) { bg = R.color.gold_soft; fg = R.color.brand_text; sub = R.color.gold_deep; }
        round(row, c, Ui.color(c, bg), selected ? Ui.dp(c, 1.4f) : 0,
                Ui.color(c, selected ? R.color.brand_text : R.color.pt_surface_sunken));
        ((ImageView) row.findViewById(R.id.stepIcon)).setColorFilter(Ui.color(c, fg));
        ((TextView) row.findViewById(R.id.stepTitle)).setTextColor(Ui.color(c, fg));
        ((TextView) row.findViewById(R.id.stepDate)).setTextColor(Ui.color(c, sub));
        row.setActivated(selected);
    }

    private static void round(View view, Context c, int fill, int stroke, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(Ui.dp(c, 14));
        if (stroke > 0) d.setStroke(stroke, strokeColor);
        view.setBackground(d);
    }

    /** Plain text form of the parcel timeline, used by the copy actions. */
    static String text(Context c, Store.Parcel parcel) {
        StringBuilder out = new StringBuilder();
        out.append(parcel.label == null || parcel.label.isEmpty() ? parcel.code : parcel.label).append('\n');
        out.append(parcel.code).append('\n');
        String[] lines = (parcel.events == null ? "" : parcel.events).trim().split("\\r?\\n");
        for (String line : lines) {
            if (line.trim().isEmpty()) continue;
            String[] parts = StatusMapper.parts(line);
            String[] when = StatusMapper.splitWhen(parts[1]);
            out.append("- ").append(parts[0]);
            if (!when[0].isEmpty()) out.append(" · ").append(when[0]);
            if (!when[1].isEmpty()) out.append(" ").append(when[1]);
            if (!parts[2].isEmpty()) out.append(" · ").append(parts[2]);
            out.append('\n');
        }
        if (out.toString().trim().equals((parcel.label == null || parcel.label.isEmpty() ? parcel.code : parcel.label)
                + "\n" + parcel.code)) out.append(c.getString(R.string.details_no_events));
        return out.toString().trim();
    }

    /** First recorded date for every stage, as the stepper shows one date per chevron. */
    static String[] datesFor(Store.Parcel parcel) {
        String[] dates = new String[4];
        String[] lines = (parcel.events == null ? "" : parcel.events).trim().split("\\r?\\n");
        for (String line : lines) {
            if (line.trim().isEmpty()) continue;
            String[] parts = StatusMapper.parts(line);
            int step = StatusMapper.stepForDescription(parts[0]);
            if (step < 0) continue;
            String when = StatusMapper.splitWhen(parts[1])[0];
            if (dates[step] == null || dates[step].isEmpty()) dates[step] = when;
            if (step == 3) dates[3] = when;   // last seen wins for the delivery leg
        }
        return dates;
    }

    // --------------------------------------------------------------- timeline --
    /**
     * Renders events. {@code stage} {@code >= 0} keeps only that stage's rows like the postal site's
     * per-step detail panels; -1 lists everything newest-first grouped by date.
     */
    static void events(LinearLayout host, Store.Parcel parcel, int stage, Callback callback) {
        Context c = host.getContext();
        host.removeAllViews();
        String raw = parcel.events == null ? "" : parcel.events.trim();
        if (raw.isEmpty()) {
            TextView empty = new TextView(c);
            empty.setText(R.string.details_no_events);
            androidx.core.widget.TextViewCompat.setTextAppearance(empty, R.style.TextAppearance_PT_Body);
            empty.setTextColor(Ui.color(c, R.color.pt_text_muted));
            empty.setPadding(0, Ui.dp(c, 10), 0, Ui.dp(c, 4));
            host.addView(empty);
            return;
        }

        String[] lines = raw.split("\\r?\\n");
        String currentDate = null;
        boolean registeredSeen = false;
        int shown = 0;
        LayoutInflater inflater = LayoutInflater.from(c);

        for (int index = 0; index < lines.length; index++) {
            String line = lines[index];
            if (line.trim().isEmpty()) continue;
            String[] parts = StatusMapper.parts(line);
            String description = parts[0];
            String[] when = StatusMapper.splitWhen(parts[1]);
            int step = StatusMapper.stepForDescription(description);
            if (stage >= 0 && step != stage) continue;

            String day = when[0].isEmpty() ? c.getString(R.string.details_no_date) : when[0];
            if (stage < 0 && !day.equals(currentDate)) {
                currentDate = day;
                View head = inflater.inflate(R.layout.item_timeline_day, host, false);
                ((TextView) head.findViewById(R.id.dayLabel)).setText(day);
                host.addView(head);
            }

            View row = inflater.inflate(R.layout.item_timeline_event, host, false);
            TextView title = row.findViewById(R.id.eventTitle);
            title.setText(description);
            Ui.script(title, description);
            TextView time = row.findViewById(R.id.eventTime);
            time.setText(when[1].isEmpty() ? (when[0].isEmpty() ? "—" : when[0]) : when[1]);
            TextView place = row.findViewById(R.id.eventPlace);
            View placeRow = row.findViewById(R.id.eventPlaceRow);
            if (parts[2].isEmpty()) placeRow.setVisibility(View.GONE);
            else { place.setText(parts[2]); Ui.script(place, parts[2]); }

            boolean latest = shown == 0;
            int dotFill = latest ? Ui.color(c, R.color.gold_soft) : Ui.color(c, R.color.pt_surface_sunken);
            int iconTint = latest ? Ui.color(c, R.color.gold_deep) : step >= 0 ? Ui.color(c, R.color.brand_text)
                    : Ui.color(c, R.color.pt_text_faint);
            round(row.findViewById(R.id.eventDot), c, dotFill, latest ? Ui.dp(c, 1.6f) : 0, Ui.color(c, R.color.gold));
            ((ImageView) row.findViewById(R.id.eventDotIcon)).setImageResource(
                    iconRes(c, step < 0 ? "ic_info_circle" : new String[]{"ic_step_accept","ic_step_prepare","ic_step_transit","ic_step_deliver"}[step]));
            ((ImageView) row.findViewById(R.id.eventDotIcon)).setColorFilter(iconTint);
            if (index == lines.length - 1) row.findViewById(R.id.eventConnector).setVisibility(View.INVISIBLE);

            // The postal site only offers the receipt on the acceptance event.
            boolean wantsMobile = StatusMapper.isRegistered(description) && !registeredSeen;
            if (wantsMobile) registeredSeen = true;
            View more = row.findViewById(R.id.linkMore);
            if (wantsMobile && callback != null) {
                more.setVisibility(View.VISIBLE);
                more.setOnClickListener(v -> callback.onMoreDetails());
            }
            host.addView(row);
            shown++;
        }
        if (shown == 0) {
            TextView none = new TextView(c);
            none.setText(R.string.step_not_reached);
            androidx.core.widget.TextViewCompat.setTextAppearance(none, R.style.TextAppearance_PT_Body);
            none.setTextColor(Ui.color(c, R.color.pt_text_muted));
            none.setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 4));
            host.addView(none);
        }
    }
}
