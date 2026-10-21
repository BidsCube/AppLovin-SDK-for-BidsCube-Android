package com.bidscube.sdk.video;

import android.app.UiModeManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.Locale;

/**
 * Android TV / Google TV / Leanback / Fire TV detection used for remote focus and fullscreen policy.
 */
public final class TelevisionDetector {

    private TelevisionDetector() {
    }

    public static boolean isTelevision(@Nullable Context context) {
        if (context == null) {
            return false;
        }
        boolean leanback = false;
        boolean televisionFeature = false;
        boolean fireTv = false;
        boolean uiModeTelevision = false;
        try {
            PackageManager pm = context.getPackageManager();
            if (pm != null) {
                leanback = pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
                        || pm.hasSystemFeature("android.software.leanback");
                televisionFeature = pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION);
                fireTv = pm.hasSystemFeature("amazon.hardware.fire_tv");
            }
        } catch (Throwable ignored) {
            // fall through to UI mode / model heuristic
        }
        try {
            UiModeManager uiMode = (UiModeManager) context.getSystemService(Context.UI_MODE_SERVICE);
            uiModeTelevision = uiMode != null
                    && uiMode.getCurrentModeType() == Configuration.UI_MODE_TYPE_TELEVISION;
        } catch (Throwable ignored) {
            // fall through
        }
        return detect(leanback, televisionFeature, fireTv, uiModeTelevision,
                android.os.Build.MANUFACTURER, android.os.Build.MODEL);
    }

    @VisibleForTesting
    public static boolean detect(
            boolean hasLeanback,
            boolean hasTelevisionFeature,
            boolean hasFireTvFeature,
            boolean uiModeTelevision,
            @Nullable String manufacturer,
            @Nullable String model) {
        if (hasLeanback || hasTelevisionFeature || hasFireTvFeature || uiModeTelevision) {
            return true;
        }
        if (manufacturer == null || model == null) {
            return false;
        }
        String maker = manufacturer.trim();
        String device = model.trim();
        if (maker.isEmpty() || device.isEmpty()) {
            return false;
        }
        return "amazon".equalsIgnoreCase(maker)
                && device.toUpperCase(Locale.US).startsWith("AFT");
    }
}
