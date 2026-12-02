package com.yisroel.hush;

import android.appwidget.AppWidgetHostView;
import android.content.Context;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

/** A widget that still works normally, but long-press opens its menu and long-press + move drags it. */
public class HushWidgetView extends AppWidgetHostView {

    public interface Handler {
        void onLongPress(HushWidgetView v);
        void onDragOut(HushWidgetView v);
    }

    public Handler handler;
    private boolean longPressed;
    private float downX, downY;
    private final int slop;
    private final Runnable longPress;

    public HushWidgetView(Context c) {
        super(c);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        longPress = () -> {
            longPressed = true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
            if (handler != null) handler.onLongPress(this);
        };
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                longPressed = false;
                downX = ev.getRawX();
                downY = ev.getRawY();
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
                break;
            case MotionEvent.ACTION_MOVE:
                if (!longPressed && Math.hypot(ev.getRawX() - downX, ev.getRawY() - downY) > slop)
                    removeCallbacks(longPress);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                removeCallbacks(longPress);
                break;
        }
        return longPressed;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (longPressed) {
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_MOVE
                    && Math.hypot(ev.getRawX() - downX, ev.getRawY() - downY) > slop * 2) {
                longPressed = false;
                if (handler != null) handler.onDragOut(this);
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                longPressed = false;
            }
            return true;
        }
        return super.onTouchEvent(ev);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        float d = getResources().getDisplayMetrics().density;
        int wd = (int) (w / d), hd = (int) (h / d);
        try {
            updateAppWidgetSize(null, wd, hd, wd, hd);
        } catch (Exception ignored) {}
    }
}
