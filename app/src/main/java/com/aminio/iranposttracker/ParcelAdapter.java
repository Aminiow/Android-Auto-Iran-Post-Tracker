package com.aminio.iranposttracker;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;

/** Parcel list: cards with an accent rail, stage icon, status pill and per-card actions. */
final class ParcelAdapter extends RecyclerView.Adapter<ParcelAdapter.Holder> {

    interface Listener {
        void onTrack(Store.Parcel parcel);
        void onDetails(Store.Parcel parcel);
        void onDelete(Store.Parcel parcel);
        void onOpened(Store.Parcel parcel);
    }

    private final List<Store.Parcel> items = new ArrayList<>();
    private final Listener listener;

    ParcelAdapter(Listener listener) { this.listener = listener; }

    void submit(final List<Store.Parcel> next) {
        List<Store.Parcel> before = new ArrayList<>(items);
        DiffUtil.DiffResult result = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override public int getOldListSize() { return before.size(); }
            @Override public int getNewListSize() { return next.size(); }
            @Override public boolean areItemsTheSame(int oldPos, int newPos) {
                return before.get(oldPos).id == next.get(newPos).id;
            }
            @Override public boolean areContentsTheSame(int oldPos, int newPos) {
                Store.Parcel a = before.get(oldPos), b = next.get(newPos);
                return eq(a.status, b.status) && eq(a.label, b.label) && eq(a.events, b.events)
                        && eq(a.courier, b.courier) && eq(a.courierImage, b.courierImage) && eq(a.mobile, b.mobile)
                        && a.mobileVisible == b.mobileVisible && eq(a.receipt, b.receipt)
                        && Tracker.UPDATED.contains(a.id) == Tracker.UPDATED.contains(b.id);
            }
        });
        items.clear();
        items.addAll(next);
        result.dispatchUpdatesTo(this);
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    @Override public int getItemCount() { return items.size(); }

    Store.Parcel at(int position) { return items.get(position); }

    @Override public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_parcel, parent, false);
        Ui.fonts(view);
        return new Holder(view);
    }

    @Override public void onBindViewHolder(Holder holder, int position) { holder.bind(items.get(position)); }

    final class Holder extends RecyclerView.ViewHolder {
        private final View accent, tile, metaRow, courierRow, mobileRow, badge;
        private final ImageView stage, courierPhoto, courierGlyph;
        private final TextView title, code, statusPill, event, meta, courier, mobile;
        private final com.google.android.material.button.MaterialButton track, details, delete;

        Holder(View itemView) {
            super(itemView);
            accent = itemView.findViewById(R.id.statusAccent);
            tile = itemView.findViewById(R.id.iconTile);
            stage = itemView.findViewById(R.id.iconStage);
            title = itemView.findViewById(R.id.parcelTitle);
            code = itemView.findViewById(R.id.parcelCode);
            statusPill = itemView.findViewById(R.id.statusPill);
            event = itemView.findViewById(R.id.parcelEvent);
            meta = itemView.findViewById(R.id.eventMeta);
            metaRow = itemView.findViewById(R.id.eventMetaRow);
            courierRow = itemView.findViewById(R.id.courierRow);
            courier = itemView.findViewById(R.id.courierText);
            courierPhoto = itemView.findViewById(R.id.courierPhoto);
            courierGlyph = itemView.findViewById(R.id.courierGlyph);
            mobileRow = itemView.findViewById(R.id.mobileRow);
            mobile = itemView.findViewById(R.id.mobileText);
            badge = itemView.findViewById(R.id.newBadge);
            track = itemView.findViewById(R.id.btnCardTrack);
            details = itemView.findViewById(R.id.btnCardDetails);
            delete = itemView.findViewById(R.id.btnCardDelete);
        }

        void bind(final Store.Parcel parcel) {
            Context c = itemView.getContext();
            boolean delivered = StatusMapper.isDelivered(parcel.status) || StatusMapper.isDelivered(parcel.events);
            int step = Math.max(StatusMapper.reachedStep(parcel.events),
                    StatusMapper.stepForDescription(StatusMapper.parts(StatusMapper.latestLine(parcel.events))[0]));
            int state = stateOf(parcel, delivered);

            String name = parcel.label == null || parcel.label.isEmpty()
                    ? c.getString(R.string.card_default_label, tail(parcel.code, 5)) : parcel.label;
            title.setText(name);
            Ui.script(title, name);
            code.setText(parcel.code);
            String[] latest = StatusMapper.parts(StatusMapper.latestLine(parcel.events));
            boolean hasEvents = latest[0] != null && !latest[0].isEmpty();
            statusPill.setText(pillLabel(c, state, hasEvents ? latest[0] : ""));
            int fg = StatusUi.textColor(c, state);
            ((TextView) itemView.findViewById(R.id.statusPill)).setTextColor(fg);
            pill(statusPill, c, StatusUi.pillBackground(state));
            accent.setBackgroundColor(fg);
            tile.setBackgroundColor(0);
            round(tile, c, StatusUi.tileBackground(c, state));
            stage.setImageResource(StatusUi.stepIcon(step));
            Ui.tint(stage, StatusUi.stepTint(c, step));

            if (hasEvents) {
                event.setText(latest[0]);
                Ui.script(event, latest[0]);
                String day = StatusMapper.splitWhen(latest[1])[0];
                String metaLine = day.isEmpty() ? latest[2]
                        : latest[2].isEmpty() ? day : day + "  ·  " + latest[2];
                if (metaLine.trim().isEmpty()) metaRow.setVisibility(View.GONE);
                else { metaRow.setVisibility(View.VISIBLE); meta.setText(metaLine); }
            } else {
                String fallback = parcel.status == null || parcel.status.isEmpty()
                        ? c.getString(R.string.card_waiting) : parcel.status;
                event.setText(fallback);
                Ui.script(event, fallback);
                metaRow.setVisibility(View.GONE);
            }

            if (parcel.courier == null || parcel.courier.isEmpty()) courierRow.setVisibility(View.GONE);
            else {
                courierRow.setVisibility(View.VISIBLE);
                courier.setText(c.getString(R.string.card_courier, parcel.courier));
                boolean hasPhoto = parcel.courierImage != null && !parcel.courierImage.isEmpty()
                        && !parcel.courierImage.startsWith("http");
                if (hasPhoto) {
                    Ui.loadAvatar(courierPhoto, parcel.courierImage);
                    courierPhoto.setVisibility(View.VISIBLE);
                    if (courierGlyph != null) courierGlyph.setVisibility(View.GONE);
                } else {
                    courierPhoto.setVisibility(View.GONE);
                    if (courierGlyph != null) courierGlyph.setVisibility(View.VISIBLE);
                }
            }
            if (parcel.mobile == null || parcel.mobile.isEmpty() || !parcel.mobileVisible) mobileRow.setVisibility(View.GONE);
            else {
                mobileRow.setVisibility(View.VISIBLE);
                mobile.setText(Valid.formatMobile(parcel.mobile));
            }
            badge.setVisibility(Tracker.UPDATED.contains(parcel.id) ? View.VISIBLE : View.GONE);

            boolean finished = state == StatusUi.S_DELIVERED || state == StatusUi.S_EXPIRED
                    || state == StatusUi.S_INVALID || delivered;
            track.setVisibility(finished ? View.GONE : View.VISIBLE);
            details.setText(c.getString(R.string.cd_details));
            track.setText(c.getString(R.string.track_now));
            delete.setText(c.getString(R.string.delete));
            itemView.setAlpha(finished ? 0.94f : 1f);

            track.setOnClickListener(v -> listener.onTrack(parcel));
            details.setOnClickListener(v -> listener.onDetails(parcel));
            delete.setOnClickListener(v -> listener.onDelete(parcel));
            itemView.setOnClickListener(v -> {
                Tracker.UPDATED.remove(parcel.id);
                listener.onOpened(parcel);
                Ui.pulse(v);
            });
        }

        private int stateOf(Store.Parcel parcel, boolean delivered) {
            String status = parcel.status == null ? "" : parcel.status.toLowerCase(java.util.Locale.ROOT);
            if (delivered || status.startsWith("✓")) return StatusUi.S_DELIVERED;
            if (status.contains("expired") || status.contains("منقضی")) return StatusUi.S_EXPIRED;
            if (status.contains("invalid") || status.contains("نامعتبر")) return StatusUi.S_INVALID;
            if (status.contains("skipped") || status.contains("رد شد")) return StatusUi.S_SKIPPED;
            if (status.contains("stopped") || status.contains("متوقف")) return StatusUi.S_STOPPED;
            return StatusUi.S_ACTIVE;
        }

        private String statusText(Context c, int state) {
            switch (state) {
                case StatusUi.S_DELIVERED: return c.getString(R.string.lbl_delivered);
                case StatusUi.S_EXPIRED: return c.getString(R.string.lbl_expired);
                case StatusUi.S_INVALID: return c.getString(R.string.lbl_invalid);
                case StatusUi.S_SKIPPED: return c.getString(R.string.lbl_skipped);
                case StatusUi.S_STOPPED: return c.getString(R.string.lbl_stopped);
                default: return c.getString(R.string.lbl_active);
            }
        }

        /**
         * The pill shows the granular postal status level (Registered … Out for Delivery … Delivered)
         * whenever the latest event maps to a known one; otherwise it falls back to the coarse state.
         */
        private String pillLabel(Context c, int state, String latestDescription) {
            if (latestDescription != null && !latestDescription.isEmpty()) {
                String canonical = StatusMapper.getStatus(latestDescription);
                if (!StatusMapper.UNKNOWN.equals(canonical)) return c.getString(StatusUi.statusLabelRes(canonical));
            }
            return statusText(c, state);
        }

        private void pill(TextView view, Context c, int backgroundRes) {
            GradientDrawable d = new GradientDrawable();
            d.setColor(Ui.color(c, backgroundRes));
            d.setCornerRadius(Ui.dp(c, 999));
            view.setBackground(d);
        }

        private void round(View view, Context c, int fill) {
            GradientDrawable d = new GradientDrawable();
            d.setColor(fill);
            d.setCornerRadius(Ui.dp(c, 14));
            view.setBackground(d);
        }
    }

    static String tail(String value, int count) {
        if (value == null) return "";
        return value.length() <= count ? value : value.substring(value.length() - count);
    }
}
