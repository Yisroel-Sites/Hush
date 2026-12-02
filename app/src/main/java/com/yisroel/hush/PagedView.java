package com.yisroel.hush;

import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.Scroller;

/** Side-by-side pages you swipe between, plus up/down swipe detection. */
public class PagedView extends ViewGroup {

    public interface Listener {
        void onPageChanged(int page);
        void onSwipeUp();
        void onSwipeDown();
    }

    private final Scroller scroller;
    private VelocityTracker vt;
    private final int slop, minFling;
    private float downX, downY, lastX;
    private int mode; // 0 = undecided, 1 = sideways, 2 = up/down
    private int page;
    private Listener listener;

    public PagedView(Context c) {
        super(c);
        scroller = new Scroller(c, new DecelerateInterpolator(1.6f));
        ViewConfiguration vc = ViewConfiguration.get(c);
        slop = vc.getScaledTouchSlop();
        minFling = vc.getScaledMinimumFlingVelocity() * 4;
    }

    public void setListener(Listener l) { listener = l; }
    public int getPage() { return page; }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int h = MeasureSpec.getSize(hSpec);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(
                    MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, h = b - t;
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).layout(i * w, 0, (i + 1) * w, h);
        }
        if (scroller.isFinished()) scrollTo(page * w, 0);
    }

    public void setPage(int p, boolean animate) {
        int n = Math.max(1, getChildCount());
        p = Math.max(0, Math.min(p, n - 1));
        int w = getWidth();
        if (w > 0) {
            if (animate) {
                int dx = p * w - getScrollX();
                scroller.startScroll(getScrollX(), 0, dx, 0, Math.min(420, 220 + Math.abs(dx) / 4));
                postInvalidateOnAnimation();
            } else {
                scroller.forceFinished(true);
                scrollTo(p * w, 0);
            }
        }
        page = p;
        if (listener != null) listener.onPageChanged(p);
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.getCurrX(), 0);
            postInvalidateOnAnimation();
        }
    }

    private boolean detect(MotionEvent ev) {
        if (mode != 0) return true;
        float dx = ev.getX() - downX, dy = ev.getY() - downY;
        if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) {
            mode = 1;
            lastX = ev.getX();
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx)) {
            mode = 2;
            return true;
        }
        return false;
    }

    private void track(MotionEvent ev) {
        if (vt == null) vt = VelocityTracker.obtain();
        vt.addMovement(ev);
    }

    private void recycle() {
        if (vt != null) { vt.recycle(); vt = null; }
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                recycle();
                track(ev);
                downX = lastX = ev.getX();
                downY = ev.getY();
                mode = 0;
                if (!scroller.isFinished()) {
                    scroller.abortAnimation();
                    mode = 1;
                    return true;
                }
                return false;
            case MotionEvent.ACTION_MOVE:
                track(ev);
                return detect(ev);
            default:
                return false;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        track(ev);
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = lastX = ev.getX();
                downY = ev.getY();
                mode = 0;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (mode == 0) detect(ev);
                if (mode == 1) {
                    float d = lastX - ev.getX();
                    lastX = ev.getX();
                    int max = Math.max(0, (getChildCount() - 1) * getWidth());
                    float nx = getScrollX() + d;
                    if (nx < 0 || nx > max) d *= 0.35f;
                    scrollBy((int) d, 0);
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (mode == 1) {
                    int target;
                    float v = 0;
                    if (vt != null) {
                        vt.computeCurrentVelocity(1000);
                        v = vt.getXVelocity();
                    }
                    if (v < -minFling) target = page + 1;
                    else if (v > minFling) target = page - 1;
                    else target = Math.round(getScrollX() / (float) Math.max(1, getWidth()));
                    setPage(target, true);
                } else if (mode == 2 && listener != null) {
                    float dy = ev.getY() - downY;
                    if (dy < -slop * 3) listener.onSwipeUp();
                    else if (dy > slop * 3) listener.onSwipeDown();
                }
                mode = 0;
                recycle();
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (mode == 1) setPage(Math.round(getScrollX() / (float) Math.max(1, getWidth())), true);
                mode = 0;
                recycle();
                return true;
        }
        return true;
    }
}
