package com.aminio.iranposttracker;

import android.content.Context;

/** Shared colour / icon vocabulary for postal states, so every surface reads the same way. */
final class StatusUi {

    static final int S_ACTIVE = 0, S_DELIVERED = 1, S_STOPPED = 2, S_EXPIRED = 3, S_SKIPPED = 4, S_INVALID = 5;

    /**
     * Filter keys, in chip order. Only real postal stages/levels are offered; the coarse internal
     * states (Active, Stopped, Skipped) were removed in v16 because they are not postal status levels.
     */
    static final String[] FILTERS = {"All", "Accepted", "Prepared", "Dispatched", "Delivery",
            "Delivered", "Expired", "Invalid"};

    static int filterLabel(String key) {
        switch (key) {
            case "Active": return R.string.filter_active;
            case "Accepted": return R.string.filter_accepted;
            case "Prepared": return R.string.filter_prepared;
            case "Dispatched": return R.string.filter_dispatched;
            case "Delivery": return R.string.filter_delivery;
            case "Delivered": return R.string.filter_delivered;
            case "Stopped": return R.string.filter_stopped;
            case "Expired": return R.string.filter_expired;
            case "Skipped": return R.string.filter_skipped;
            case "Invalid": return R.string.filter_invalid;
            default: return R.string.filter_all;
        }
    }

    static int textColor(Context c, int state) {
        return Ui.color(c, colorRes(state));
    }

    static int colorRes(int state) {
        switch (state) {
            case S_DELIVERED: return R.color.st_delivered;
            case S_STOPPED: return R.color.st_stopped;
            case S_EXPIRED: return R.color.st_expired;
            case S_SKIPPED: return R.color.st_skipped;
            case S_INVALID: return R.color.st_invalid;
            default: return R.color.st_active;
        }
    }

    /** Soft pill background for the state (night palette supplies the dark variants). */
    static int pillBackground(int state) {
        switch (state) {
            case S_DELIVERED: return R.color.st_delivered_soft;
            case S_STOPPED: return R.color.st_stopped_soft;
            case S_EXPIRED: return R.color.st_expired_soft;
            case S_SKIPPED: return R.color.st_skipped_soft;
            case S_INVALID: return R.color.st_invalid_soft;
            default: return R.color.st_active_soft;
        }
    }

    static int tileBackground(Context c, int state) {
        return Ui.color(c, pillBackground(state));
    }

    static int stateFromFilter(String filter, Store.Parcel parcel) {
        String status = parcel.status == null ? "" : parcel.status.toLowerCase(java.util.Locale.ROOT);
        String events = parcel.events == null ? "" : parcel.events;
        if (StatusMapper.isDelivered(status) || StatusMapper.isDelivered(events)) return S_DELIVERED;
        if (status.contains("expired") || status.contains("منقضی")) return S_EXPIRED;
        if (status.contains("invalid") || status.contains("نامعتبر")) return S_INVALID;
        if (status.contains("skipped") || status.contains("رد شد")) return S_SKIPPED;
        if (status.contains("stopped") || status.contains("متوقف")) return S_STOPPED;
        return S_ACTIVE;
    }

    /** v8 compatible predicate: does a parcel belong to a filter bucket? */
    static boolean matches(String filter, Store.Parcel parcel) {
        if (filter == null || "All".equals(filter)) return true;
        int state = stateFromFilter(filter, parcel);
        switch (filter) {
            case "Active": return state == S_ACTIVE;
            case "Delivered": return state == S_DELIVERED;
            case "Stopped": return state == S_STOPPED;
            case "Expired": return state == S_EXPIRED;
            case "Skipped": return state == S_SKIPPED;
            case "Invalid": return state == S_INVALID;
            case "Accepted": case "Prepared": case "Dispatched": case "Delivery":
                return filter.equals(stageKey(parcel));
            default: return true;
        }
    }

    /**
     * Postal stage bucket of a parcel's latest event: {@code Accepted / Prepared / Dispatched /
     * Delivery / Delivered}, or {@code null} for expired / invalid / not-yet-tracked parcels.
     */
    static String stageKey(Store.Parcel parcel) {
        if (parcel == null) return null;
        String status = parcel.status == null ? "" : parcel.status.toLowerCase(java.util.Locale.ROOT);
        String events = parcel.events == null ? "" : parcel.events;
        if (StatusMapper.isDelivered(status) || StatusMapper.isDelivered(events)) return "Delivered";
        if (status.contains("expired") || status.contains("invalid") || status.contains("skipped")
                || status.contains("stopped") || status.contains("منقضی") || status.contains("نامعتبر")
                || status.contains("رد شد") || status.contains("متوقف")) return null;
        String desc = StatusMapper.parts(StatusMapper.latestLine(events))[0];
        if (desc.isEmpty()) return null;
        String canonical = StatusMapper.getStatus(desc);
        if (StatusMapper.PACKAGE_REGISTERED.equals(canonical)) return "Accepted";
        if (StatusMapper.ENTERING.equals(canonical) || StatusMapper.PREPARING.equals(canonical)) return "Prepared";
        if (StatusMapper.DISPATCHED.equals(canonical) || StatusMapper.IN_TRANSIT.equals(canonical)
                || StatusMapper.ARRIVED.equals(canonical)) return "Dispatched";
        if (StatusMapper.OUT_FOR_DELIVERY.equals(canonical)) return "Delivery";
        if (StatusMapper.DELIVERED.equals(canonical)) return "Delivered";
        return null;
    }

    /** How many parcels fall into a filter bucket (used for the chip counts). */
    static int count(String filter, java.util.List<Store.Parcel> parcels) {
        if (parcels == null) return 0;
        int n = 0;
        for (Store.Parcel p : parcels) if (matches(filter, p)) n++;
        return n;
    }

    /** Colour resource for a filter chip's count, matching the state it stands for. */
    static int countColor(String filter) {
        switch (filter) {
            case "Active": case "Accepted": case "Prepared": case "Dispatched": case "Delivery":
                return R.color.st_active;
            case "Delivered": return R.color.st_delivered;
            case "Stopped": return R.color.st_stopped;
            case "Expired": return R.color.st_expired;
            case "Skipped": return R.color.st_skipped;
            case "Invalid": return R.color.st_invalid;
            default: return R.color.st_active;
        }
    }

    /** Icon for one of the four postal stages. */
    static int stepIcon(int step) {
        switch (step) {
            case 0: return R.drawable.ic_step_accept;
            case 1: return R.drawable.ic_step_prepare;
            case 2: return R.drawable.ic_step_transit;
            case 3: return R.drawable.ic_step_deliver;
            default: return R.drawable.ic_inbox;
        }
    }

    static int stepTint(Context c, int step) {
        return Ui.color(c, step < 0 ? R.color.pt_text_muted : step == 3 ? R.color.st_delivered : R.color.brand_text);
    }

    /** Localised pill label for a list/detail card state. */
    static String text(Context c, int state) {
        switch (state) {
            case S_DELIVERED: return c.getString(R.string.lbl_delivered);
            case S_STOPPED: return c.getString(R.string.lbl_stopped);
            case S_EXPIRED: return c.getString(R.string.lbl_expired);
            case S_SKIPPED: return c.getString(R.string.lbl_skipped);
            case S_INVALID: return c.getString(R.string.lbl_invalid);
            default: return c.getString(R.string.lbl_active);
        }
    }

    /** Localised label of a canonical status name produced by {@link StatusMapper}. */
    static int statusLabelRes(String canonical) {
        if (StatusMapper.PACKAGE_REGISTERED.equals(canonical)) return R.string.status_registered;
        if (StatusMapper.ENTERING.equals(canonical)) return R.string.status_entering;
        if (StatusMapper.PREPARING.equals(canonical)) return R.string.status_preparing;
        if (StatusMapper.DISPATCHED.equals(canonical)) return R.string.status_dispatched;
        if (StatusMapper.IN_TRANSIT.equals(canonical)) return R.string.status_transit;
        if (StatusMapper.ARRIVED.equals(canonical)) return R.string.status_arrived;
        if (StatusMapper.OUT_FOR_DELIVERY.equals(canonical)) return R.string.status_out_for_delivery;
        if (StatusMapper.DELIVERED.equals(canonical)) return R.string.status_delivered;
        return R.string.status_unknown;
    }
}
