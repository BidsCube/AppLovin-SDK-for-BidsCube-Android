package com.bidscube.sdk.video;

import android.content.Context;

import androidx.annotation.Nullable;

import com.bidscube.sdk.models.enums.AdPosition;

/**
 * Same fullscreen rules as direct BidsCube {@code VideoUiDefaults.shouldShowFullscreen}.
 * {@link FullscreenPolicy#AUTO}: television is always fullscreen; phone uses
 * {@link AdPosition#FULL_SCREEN} / {@link AdPosition#UNKNOWN} / null as fullscreen and
 * header, footer, and sidebar as windowed. {@link FullscreenPolicy#FORCE_WINDOWED} stays
 * windowed on TV as well.
 */
public final class VideoTvPolicy {

    public enum FullscreenPolicy {
        AUTO,
        FORCE_FULLSCREEN,
        FORCE_WINDOWED
    }

    private static volatile FullscreenPolicy fullscreenPolicy = FullscreenPolicy.AUTO;

    private VideoTvPolicy() {
    }

    public static void setFullscreenPolicy(@Nullable FullscreenPolicy policy) {
        fullscreenPolicy = policy != null ? policy : FullscreenPolicy.AUTO;
    }

    public static FullscreenPolicy getFullscreenPolicy() {
        return fullscreenPolicy;
    }

    public static void resetFullscreenPolicy() {
        fullscreenPolicy = FullscreenPolicy.AUTO;
    }

    public static boolean shouldPresentFullscreen(
            @Nullable Context context,
            @Nullable AdPosition position) {
        FullscreenPolicy policy = fullscreenPolicy;
        if (policy == FullscreenPolicy.FORCE_FULLSCREEN) {
            return true;
        }
        if (policy == FullscreenPolicy.FORCE_WINDOWED) {
            return false;
        }
        if (TelevisionDetector.isTelevision(context)) {
            return true;
        }
        return position == null
                || position == AdPosition.FULL_SCREEN
                || position == AdPosition.UNKNOWN;
    }
}
