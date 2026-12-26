package com.aminio.iranposttracker;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

/** Renders a parsed {@link Receipt} as cards, chips and label/value rows. */
final class ReceiptView {

    private final Context c;
    private final LinearLayout body;
    private final LayoutInflater inflater;

    private ReceiptView(Context c, LinearLayout body) {
        this.c = c;
        this.body = body;
        this.inflater = LayoutInflater.from(c);
    }

    static void fill(Context c, LinearLayout body, Receipt receipt) {
        new ReceiptView(c, body).render(receipt);
    }

    private void render(Receipt receipt) {
        body.removeAllViews();
        if (receipt.origin.isEmpty() && !receipt.destination.isEmpty()) receipt.origin = c.getString(R.string.receipt_route);
        if (!receipt.origin.isEmpty() || !receipt.destination.isEmpty()) route(receipt);
        if (!receipt.sender.isEmpty() || !receipt.receiver.isEmpty()) people(receipt);
        if (!receipt.chips.isEmpty()) chips(receipt.chips);

        List<Receipt.Field> fields = receipt.fields;
        if (!fields.isEmpty()) {
            kicker(R.string.receipt_fields);
            for (Receipt.Field f : fields) row(f.label, f.value, false);
        }
        if (!receipt.costs.isEmpty() || !receipt.total.isEmpty()) {
            kicker(R.string.receipt_costs);
            for (Receipt.Field f : receipt.costs) row(f.label, f.value, true);
            if (!receipt.total.isEmpty()) row(c.getString(R.string.receipt_total), receipt.total, true);
        }
        if (fields.isEmpty() && receipt.costs.isEmpty() && receipt.total.isEmpty()
                && receipt.sender.isEmpty() && receipt.receiver.isEmpty()
                && receipt.origin.isEmpty() && receipt.destination.isEmpty()) {
            if (!receipt.plainText.trim().isEmpty()) {
                TextView text = new TextView(c);
                androidx.core.widget.TextViewCompat.setTextAppearance(text, R.style.TextAppearance_PT_Body);
                text.setText(receipt.plainText.trim());
                text.setTextColor(Ui.color(c, R.color.pt_text));
                text.setPadding(0, Ui.dp(c, 6), 0, 0);
                body.addView(text);
            } else {
                TextView text = new TextView(c);
                text.setText(R.string.receipt_empty);
                text.setTextColor(Ui.color(c, R.color.pt_text_muted));
                body.addView(text);
            }
        }
        Ui.fonts(body);
    }

    // ------------------------------------------------------------------ pieces --
    private void route(Receipt r) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(android.view.Gravity.CENTER_VERTICAL);
        card.setBackgroundResource(R.drawable.bg_hero);
        int pad = Ui.dp(c, 14);
        card.setPadding(pad, pad, pad, pad);
        card.addView(endpoint(r.origin.isEmpty() ? "—" : r.origin, c.getString(R.string.receipt_origin), true));
        GradientDrawable dot = new GradientDrawable();
        dot.setColor(Ui.color(c, R.color.gold));
        dot.setCornerRadius(Ui.dp(c, 999));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40));
        cp.leftMargin = Ui.dp(c, 8);
        cp.rightMargin = Ui.dp(c, 8);
        ImageView plane = new ImageView(c);
        plane.setImageResource(R.drawable.ic_send);
        LinearLayout wrap = new LinearLayout(c);
        wrap.addView(plane, new LinearLayout.LayoutParams(Ui.dp(c, 20), Ui.dp(c, 20)));
        wrap.setGravity(android.view.Gravity.CENTER);
        wrap.setBackground(dot);
        card.addView(wrap, cp);
        card.addView(endpoint(r.destination.isEmpty() ? "—" : r.destination, c.getString(R.string.receipt_destination), false));
        body.addView(card);
    }

    private View endpoint(String value, String label, boolean first) {
        LinearLayout column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        column.setGravity(first ? android.view.Gravity.START : android.view.Gravity.END);
        column.addView(label(label, 10, Ui.color(c, R.color.pt_on_brand_faint), false));
        column.addView(label(value, 14, Ui.color(c, R.color.pt_on_brand), true));
        return column;
    }

    private void people(Receipt r) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutParams(margins(0, 12, 0, 0));
        if (!r.sender.isEmpty()) row.addView(person(r.sender, R.string.receipt_sender, R.drawable.ic_send, true));
        if (!r.receiver.isEmpty()) row.addView(person(r.receiver, R.string.receipt_receiver, R.drawable.ic_user, r.sender.isEmpty()));
        if (row.getChildCount() > 0) body.addView(row);
    }

    private View person(String value, int labelRes, int iconRes, boolean first) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_person_card);
        int pad = Ui.dp(c, 12);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout top = new LinearLayout(c);
        top.setGravity(android.view.Gravity.CENTER_VERTICAL);
        top.setOrientation(LinearLayout.HORIZONTAL);
        ImageView icon = new ImageView(c);
        icon.setImageResource(iconRes);
        Ui.tint(icon, Ui.color(c, R.color.brand_text));
        top.addView(icon, new LinearLayout.LayoutParams(Ui.dp(c, 16), Ui.dp(c, 16)));
        TextView label = label(c.getString(labelRes), 10, Ui.color(c, R.color.pt_text_faint), false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(c, 6);
        top.addView(label, lp);
        card.addView(top);
        card.addView(label(value, 14, Ui.color(c, R.color.pt_text), true));
        LinearLayout.LayoutParams outer = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        outer.leftMargin = first ? 0 : Ui.dp(c, 8);
        card.setLayoutParams(outer);
        return card;
    }

    private void chips(List<String> values) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.END);
        row.setLayoutParams(margins(0, 12, 0, 0));
        int count = 0;
        for (String value : values) {
            if (count++ > 6) break;
            View chip = inflater.inflate(R.layout.item_receipt_chip, row, false);
            ((TextView) chip.findViewById(R.id.receiptChip)).setText(value);
            row.addView(chip);
        }
        body.addView(row);
    }

    private void kicker(int labelRes) {
        TextView kicker = label(c.getString(labelRes), 10, Ui.color(c, R.color.pt_text_faint), false);
        kicker.setLetterSpacing(0.6f);
        kicker.setLayoutParams(margins(0, 18, 0, 2));
        body.addView(kicker);
    }

    private void row(String label, String value, boolean emphasise) {
        View row = inflater.inflate(R.layout.item_receipt_field, body, false);
        TextView name = row.findViewById(R.id.fieldLabel);
        name.setText(label);
        Ui.script(name, label);
        TextView field = row.findViewById(R.id.fieldValue);
        field.setText(value);
        Ui.script(field, value);
        if (emphasise) field.setTextColor(Ui.color(c, R.color.brand_text));
        body.addView(row);
        View divider = new View(c);
        divider.setBackgroundColor(Ui.color(c, R.color.pt_outline_soft));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1);
        body.addView(divider, lp);
    }

    private TextView label(String value, int sizeSp, int color, boolean bold) {
        TextView view = new TextView(c);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setMaxLines(3);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return view;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private LinearLayout.LayoutParams margins(int l, int t, int r, int b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(Ui.dp(c, l), Ui.dp(c, t), Ui.dp(c, r), Ui.dp(c, b));
        return lp;
    }

}
