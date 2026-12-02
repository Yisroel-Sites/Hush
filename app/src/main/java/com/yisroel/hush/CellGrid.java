package com.yisroel.hush;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** A simple fixed grid: child i goes to row i / cols, column i % cols. */
public class CellGrid extends ViewGroup {
    private int cols, rows;

    public CellGrid(Context c, int cols, int rows) {
        super(c);
        this.cols = Math.max(1, cols);
        this.rows = Math.max(1, rows);
    }

    public void setGrid(int c, int r) {
        cols = Math.max(1, c);
        rows = Math.max(1, r);
        requestLayout();
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int h = MeasureSpec.getSize(hSpec);
        int cw = w / cols, ch = h / rows;
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(
                    MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int cw = (r - l) / cols, ch = (b - t) / rows;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            int c = i % cols, row = i / cols;
            v.layout(c * cw, row * ch, (c + 1) * cw, (row + 1) * ch);
        }
    }

    @Override
    public boolean shouldDelayChildPressedState() {
        return false;
    }
}
