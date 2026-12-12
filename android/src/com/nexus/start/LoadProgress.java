package com.nexus.start;

import android.content.Context;
import android.view.View;

/** Fixed height: page loads never resize the WebView or change its scroll position. */
final class LoadProgress extends View {
    private int target = 100;

    LoadProgress(Context context, int color) {
        super(context);
        setBackgroundColor(color);
        setPivotX(0);
        setAlpha(0);
        animate().setInterpolator(new android.view.animation.DecelerateInterpolator());
    }

    void bind(int value) {
        animate().cancel();
        target = Math.max(4, value);
        setScaleX(target / 100f);
        setAlpha(target < 100 ? 1 : 0);
    }

    void begin() {
        if (target >= 100) bind(4);
    }

    void advance(int value) {
        if (value <= target) return;
        target = value;
        animate().cancel();
        animate().scaleX(value / 100f).setDuration(130).withEndAction(() -> {
            if (target == 100) animate().alpha(0).setDuration(130).start();
        }).start();
    }
}
