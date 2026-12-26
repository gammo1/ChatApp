package com.example.chatapp;

import android.app.Activity;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

final class PageInsets {
    private PageInsets() { }

    static void install(Activity activity) {
        WindowCompat.setDecorFitsSystemWindows(activity.getWindow(), false);
        activity.getWindow().setStatusBarColor(Color.TRANSPARENT);
        WindowCompat.getInsetsController(activity.getWindow(), activity.getWindow().getDecorView())
                .setAppearanceLightStatusBars(false);
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null || content.getChildCount() == 0) return;
        View root = content.getChildAt(0);
        View header = root.findViewById(R.id.pageHeader);
        int headerHeight = header != null ? header.getLayoutParams().height : 0;
        int headerTop = header != null ? header.getPaddingTop() : 0;
        int headerLeft = header != null ? header.getPaddingLeft() : 0;
        int headerRight = header != null ? header.getPaddingRight() : 0;
        int headerBottom = header != null ? header.getPaddingBottom() : 0;
        int left = root.getPaddingLeft();
        int top = root.getPaddingTop();
        int right = root.getPaddingRight();
        int bottom = root.getPaddingBottom();
        int[] lastHeaderInset = {-1};
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            Insets ime = windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(left + bars.left, top, right + bars.right,
                    bottom + Math.max(bars.bottom, ime.bottom));
            if (header != null) {
                ViewGroup.LayoutParams params = header.getLayoutParams();
                int height = headerHeight + bars.top;
                if (lastHeaderInset[0] != bars.top) {
                    params.height = height;
                    header.setLayoutParams(params);
                    lastHeaderInset[0] = bars.top;
                }
                header.setPadding(headerLeft, headerTop + bars.top, headerRight, headerBottom);
            }
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(root);
    }
}
