package com.yisroel.hush;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * One home page: the app grid fills the page, and widgets sit on top,
 * each covering a block of cells. A widget's tag is int[]{row, col, spanX, spanY}.
 */
public class PageLayout extends ViewGroup {
    private final int cols, rows, pad;

    public PageLayout(Context c, int cols, int rows) {
        super(c);
        this.cols = Math.max(1, cols);
        this.rows = Math.max(1, rows);
        this.pad = (int) (4 * c.getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec), h = MeasureSpec.getSize(hSpec);
        int cw = w / cols, ch = h / rows;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getTag() instanceof int[]) {
                int[] t = (int[]) v.getTag();
                v.measure(MeasureSpec.makeMeasureSpec(Math.max(1, t[2] * cw - 2 * pad), MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(Math.max(1, t[3] * ch - 2 * pad), MeasureSpec.EXACTLY));
            } else {
                v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            }
        }
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, h = b - t, cw = w / cols, ch = h / rows;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getTag() instanceof int[]) {
                int[] g = (int[]) v.getTag();
                int x = g[1] * cw + pad, y = g[0] * ch + pad;
                v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
            } else {
                v.layout(0, 0, w, h);
            }
        }
    }
}
