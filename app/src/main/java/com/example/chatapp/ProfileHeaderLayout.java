package com.example.chatapp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.util.AttributeSet;
import android.widget.FrameLayout;

public class ProfileHeaderLayout extends FrameLayout {
    private final Path clip = new Path();

    public ProfileHeaderLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        setClipToPadding(false);
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float depth = Math.min(h * .38f, 56 * getResources().getDisplayMetrics().density);
        clip.reset();
        clip.moveTo(0, 0);
        clip.lineTo(w, 0);
        clip.lineTo(w, h);
        clip.cubicTo(w * .75f, h - depth, w * .25f, h - depth, 0, h);
        clip.close();
        int save = canvas.save();
        canvas.clipPath(clip);
        super.dispatchDraw(canvas);
        canvas.restoreToCount(save);
    }
}
