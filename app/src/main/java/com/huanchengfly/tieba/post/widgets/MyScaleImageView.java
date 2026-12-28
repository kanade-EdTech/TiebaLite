package com.huanchengfly.tieba.post.widgets;

import android.content.Context;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;

import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView;

public class MyScaleImageView extends SubsamplingScaleImageView {
    private final RectF panRemaining = new RectF();
    private int startX, startY;

    public MyScaleImageView(Context context, AttributeSet attr) {
        super(context, attr);
    }

    public MyScaleImageView(Context context) {
        this(context, null);
    }

    @Override
    public boolean canScrollVertically(int direction) {
        if (!isReady() || direction == 0) return false;
        getPanRemaining(panRemaining);
        return (direction < 0 ? panRemaining.top : panRemaining.bottom) > 1f;
    }

    @Override
    public boolean canScrollHorizontally(int direction) {
        if (!isReady() || direction == 0) return false;
        getPanRemaining(panRemaining);
        return (direction < 0 ? panRemaining.left : panRemaining.right) > 1f;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                startX = (int) ev.getX();
                startY = (int) ev.getY();
                getParent().requestDisallowInterceptTouchEvent(true);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                break;
            case MotionEvent.ACTION_MOVE:
                if (ev.getPointerCount() > 1) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                    break;
                }
                int endX = (int) ev.getX();
                int endY = (int) ev.getY();
                int disX = Math.abs(endX - startX);
                int disY = Math.abs(endY - startY);
                if (disX > disY) {
                    getParent().requestDisallowInterceptTouchEvent(canScrollHorizontally(startX - endX));
                } else {
                    getParent().requestDisallowInterceptTouchEvent(canScrollVertically(startY - endY));
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                break;
        }
        return super.dispatchTouchEvent(ev);
    }
}
