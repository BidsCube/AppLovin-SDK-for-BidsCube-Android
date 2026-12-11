package com.bidscube.sdk.stats;

import android.net.Uri;

import com.bidscube.sdk.config.SDKConfig;
import com.bidscube.sdk.models.DeviceInfo;
import com.bidscube.sdk.network.SspAdUriHelper;
import com.bidscube.sdk.network.TrackerPinger;
import com.bidscube.sdk.utils.LogRedactor;
import com.bidscube.sdk.utils.SDKLogger;

/**
 * Optional HTTPS GET beacons to a host chosen by the integrator. When {@link SDKConfig#getStatsRequestAuthority()}
 * is unset, this class performs no network I/O.
 */
public final class SdkStatsReporter {

    private static final String TAG = "SdkStatsReporter";
    private static final String PATH_COLLECT = "collect";

    private SdkStatsReporter() {
    }

    public static void reportSdkInit(SDKConfig config, DeviceInfo deviceInfo) {
        if (config == null || deviceInfo == null) {
            return;
        }
        report(config, "sdk_init",
                "bundle", safe(deviceInfo.getBundle()),
                "av", safe(deviceInfo.getAppVersion()),
                "ad_host", safe(deviceInfo.getAdRequestAuthority()));
    }

    public static void reportAdFailure(SDKConfig config, String placementId, String format, String detail) {
        if (config == null) {
            return;
        }
        report(config, "ad_fail",
                "pid", safe(placementId),
                "fmt", safe(format),
                "detail", truncate(redactDetail(safe(detail)), 400));
    }

    private static void report(SDKConfig config, String event, String... queryPairs) {
        String auth = config.getStatsRequestAuthority();
        if (auth == null || auth.trim().isEmpty()) {
            return;
        }
        try {
            Uri.Builder b = SspAdUriHelper.newHttpsPathUriBuilder(auth.trim(), PATH_COLLECT);
            b.appendQueryParameter("e", event);
            for (int i = 0; i + 1 < queryPairs.length; i += 2) {
                String k = queryPairs[i];
                String v = queryPairs[i + 1];
                if (k != null && v != null) {
                    b.appendQueryParameter(k, v);
                }
            }
            String url = b.build().toString();
            SDKLogger.d(TAG, LogRedactor.formatUrl("optional stats", url));
            TrackerPinger.pingUrl("sdk.stats", url);
        } catch (Exception e) {
            SDKLogger.w(TAG, "optional stats skipped: " + e.getMessage());
        }
    }

    static String redactDetail(String detail) {
        if (detail == null || detail.isEmpty()) {
            return detail;
        }
        return detail.replaceAll("(?i)(ifa|user_id|userid|gdpr_consent|us_privacy|ccpa)=[^&\\s\"']+", "$1=[redacted]");
    }

    private static String safe(String s) {
        return s != null ? s : "";
    }

    private static String truncate(String s, int max) {
        if (s == null || s.length() <= max) {
            return s;
        }
        return s.substring(0, max);
    }
}