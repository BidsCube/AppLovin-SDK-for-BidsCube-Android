package com.bidscube.sdk.utils;

import java.util.Collections;
import java.util.List;

/**
 * Impression URLs are returned only after {@code start} returns normally.
 * A thrown start does not produce tracking URLs.
 */
public final class AdPlaybackStart {

    public static final class Result {
        public final boolean started;
        public final List<String> impressionUrls;

        private Result(boolean started, List<String> impressionUrls) {
            this.started = started;
            this.impressionUrls = impressionUrls;
        }
    }

    private AdPlaybackStart() {
    }

    public static Result attempt(Runnable start, List<String> impressions) {
        try {
            if (start != null) {
                start.run();
            }
        } catch (RuntimeException ex) {
            return new Result(false, Collections.emptyList());
        }
        if (impressions == null) {
            return new Result(true, Collections.emptyList());
        }
        return new Result(true, impressions);
    }

    /**
     * A returned {@code start()} is not a presentation. Count the show only
     * after a frame is rendered or playback position advances, and never after
     * a failed start.
     */
    public static boolean countsAsPresented(Result startResult, boolean renderingStarted,
            boolean positionAdvanced) {
        return startResult != null
                && startResult.started
                && (renderingStarted || positionAdvanced);
    }
}
