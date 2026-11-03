package com.bidscube.sdk.network;

import android.text.TextUtils;

import com.bidscube.sdk.utils.SDKLogger;
import com.bidscube.sdk.utils.VastTrackingMacro;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fire-and-forget HTTP pinger for tracking endpoints.
 * A tracking HTTP 204 is acceptance. The executor outlives the ad view.
 */
public final class TrackerPinger {

    private static final String TAG = "TrackerPinger";
    private static final ExecutorService TRACKER_EXECUTOR = Executors.newCachedThreadPool();

    private TrackerPinger() {
    }

    public static int pingUrls(List<String> urls) {
        return pingUrls("tracker", urls);
    }

    public static int pingUrls(String source, List<String> urls) {
        if (urls == null || urls.isEmpty()) {
            SDKLogger.d(TAG, "No trackers to fire for source: " + source);
            return 0;
        }

        int fired = 0;
        for (String url : urls) {
            if (pingUrl(source, url)) {
                fired++;
            }
        }
        SDKLogger.d(TAG, "Queued " + fired + "/" + urls.size() + " trackers for source: " + source);
        return fired;
    }

    public static boolean pingUrl(String url) {
        return pingUrl("tracker", url);
    }

    public static boolean isTrackingAccepted(int responseCode) {
        return responseCode >= 200 && responseCode < 300;
    }

    public static boolean pingUrl(String source, String url) {
        if (TextUtils.isEmpty(url)) {
            SDKLogger.w(TAG, "Skipping empty tracker URL for source: " + source);
            return false;
        }

        final String trackerUrl = VastTrackingMacro.expand(url.trim());
        if (trackerUrl.isEmpty()) {
            SDKLogger.w(TAG, "Skipping blank tracker URL for source: " + source);
            return false;
        }

        SDKLogger.d(TAG, "Queue tracker [" + source + "] host=" + hostOf(trackerUrl));

        TRACKER_EXECUTOR.execute(() -> {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(trackerUrl).openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(10000);
                connection.setInstanceFollowRedirects(true);

                int responseCode = connection.getResponseCode();
                boolean accepted = isTrackingAccepted(responseCode);
                SDKLogger.d(TAG, "Tracker " + (accepted ? "accepted" : "failed")
                        + " [" + source + "] http=" + responseCode + " host=" + hostOf(trackerUrl));
            } catch (Exception e) {
                SDKLogger.w(TAG, "Tracker ping failed [" + source + "] host=" + hostOf(trackerUrl)
                        + " error=" + e.getMessage());
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        });

        return true;
    }

    static String hostOf(String url) {
        try {
            String host = new URL(url).getHost();
            return host == null || host.isEmpty() ? "invalid-url" : host;
        } catch (Exception ignored) {
            return "invalid-url";
        }
    }
}
