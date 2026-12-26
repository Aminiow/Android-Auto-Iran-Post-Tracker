package com.aminio.iranposttracker;

import android.content.Context;
import androidx.recyclerview.widget.GridLayoutManager;
import android.view.View;
import androidx.recyclerview.widget.RecyclerView;

/**
 * A grid that measures to the height of all of its rows, so the parcel list can live inside the
 * page's NestedScrollView. A plain RecyclerView asks its layout for the available space, gets 0
 * from an unspecified height spec and renders only the first item or two — the classic
 * "RecyclerView inside a ScrollView shows one row" bug.
 */
final class WrapGridLayoutManager extends GridLayoutManager {

    private static final int UNSPECIFIED_LIMIT = Integer.MAX_VALUE >> 2;

    WrapGridLayoutManager(Context context, int spanCount) {
        super(context, spanCount);
    }

    @Override public void onMeasure(RecyclerView.Recycler recycler, RecyclerView.State state,
                                    int widthSpec, int heightSpec) {
        int height = View.MeasureSpec.getMode(heightSpec) == View.MeasureSpec.UNSPECIFIED
                ? View.MeasureSpec.makeMeasureSpec(UNSPECIFIED_LIMIT, View.MeasureSpec.AT_MOST)
                : heightSpec;
        super.onMeasure(recycler, state, widthSpec, height);
    }
}
