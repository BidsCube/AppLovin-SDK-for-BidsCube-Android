package com.bidscube.sdk.view;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

import com.bidscube.sdk.video.TelevisionDetector;

/**
 * Larger, D-pad focusable chips for Android TV. Phone touch targets stay unchanged.
 */
public final class TvRemoteChrome {

    private TvRemoteChrome() {
    }

    public static boolean isTelevision(Context context) {
        return TelevisionDetector.isTelevision(context);
    }

    public static int controlMinHeightDp(Context context) {
        return isTelevision(context) ? 48 : 36;
    }

    public static int controlTextSp(Context context) {
        return isTelevision(context) ? 16 : 13;
    }

    public static int controlPaddingHDp(Context context) {
        return isTelevision(context) ? 20 : 12;
    }

    public static void applyFocusableChip(View view) {
        if (view == null || !isTelevision(view.getContext())) {
            return;
        }
        view.setFocusable(true);
        view.setFocusableInTouchMode(false);
        view.setOnFocusChangeListener((v, hasFocus) -> v.setBackground(chipBackground(v.getContext(), hasFocus)));
        view.setBackground(chipBackground(view.getContext(), false));
    }

    public static GradientDrawable chipBackground(Context context, boolean focused) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x99000000);
        float density = context.getResources().getDisplayMetrics().density;
        int radius = isTelevision(context) ? 24 : 18;
        bg.setCornerRadius(radius * density);
        if (focused) {
            bg.setStroke(Math.max(2, (int) (3 * density)), 0xFFFFFFFF);
        }
        return bg;
    }
}
