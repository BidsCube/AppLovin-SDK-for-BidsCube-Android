package com.bidscube.sdk.utils;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Replaces the VAST cache and timestamp macros before a tracking GET.
 * Leaves every other token, including {@code [ERRORCODE]}, unchanged.
 */
public final class VastTrackingMacro {

    private VastTrackingMacro() {
    }

    public static String expand(String url) {
        if (url == null || url.isEmpty()) {
            return url;
        }
        String cache = Integer.toString(ThreadLocalRandom.current().nextInt(10000000, 100000000));
        String timestamp = Long.toString(System.currentTimeMillis());
        return url
                .replace("[CACHEBUSTING]", cache)
                .replace("[TIMESTAMP]", timestamp)
                .replace("%5BCACHEBUSTING%5D", cache)
                .replace("%5BTIMESTAMP%5D", timestamp);
    }
}
