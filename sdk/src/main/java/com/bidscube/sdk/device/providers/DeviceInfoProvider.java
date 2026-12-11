package com.bidscube.sdk.device.providers;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import androidx.annotation.VisibleForTesting;
import androidx.core.util.Consumer;

import com.bidscube.sdk.config.SDKConfig;
import com.bidscube.sdk.consent.ConsentManager;
import com.bidscube.sdk.models.AdInfo;
import com.bidscube.sdk.models.DeviceInfo;
import com.bidscube.sdk.privacy.AaidCache;
import com.bidscube.sdk.privacy.AdvertisingIdDecision;
import com.bidscube.sdk.privacy.AdvertisingIdFetcher;
import com.bidscube.sdk.privacy.AdvertisingIdPolicy;
import com.bidscube.sdk.privacy.PrivacyResolver;
import com.bidscube.sdk.privacy.PrivacyState;
import com.bidscube.sdk.utils.SDKLogger;
import com.google.android.gms.ads.identifier.AdvertisingIdClient;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class DeviceInfoProvider {

    /** Max wait for an ALLOWED AAID refresh when building an ad URL off the main thread. */
    public static final int AAID_WAIT_TIMEOUT_MS = 2_500;

    @VisibleForTesting
    static volatile AdvertisingIdFetcher.Source testAdvertisingIdSource;

    private final Context context;
    private final ConsentManager consentManager;
    private volatile SDKConfig config;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "bidscube-device-info");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean refreshQueued = new AtomicBoolean(false);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final AaidCache aaidCache = new AaidCache();
    private volatile Consumer<DeviceInfo> deviceInfoListener;

    public DeviceInfoProvider(Context context, SDKConfig config) {
        this.context = context.getApplicationContext();
        this.consentManager = new ConsentManager(context);
        this.config = config;
        if (config != null) {
            consentManager.setDebugConsentGeography(config.isEnableDebugMode());
        }
        this.consentManager.setChangeListener(this::onPrivacyChanged);
    }

    public void updateConfig(SDKConfig config) {
        PrivacyState before = currentPrivacy();
        this.config = config;
        if (config != null) {
            consentManager.setDebugConsentGeography(config.isEnableDebugMode());
        }
        PrivacyState after = currentPrivacy();
        if (!before.aaidFingerprint().equals(after.aaidFingerprint())) {
            invalidateAdvertisingId();
        }
    }

    public void setDeviceInfoListener(Consumer<DeviceInfo> deviceInfoListener) {
        this.deviceInfoListener = deviceInfoListener;
    }

    public void unregister() {
        consentManager.unregisterPreferenceListener();
        executor.shutdownNow();
    }

    public ConsentManager getConsentManager() {
        return consentManager;
    }

    public void getDeviceInfoAsync(Consumer<DeviceInfo> callback) {
        refreshAsync(callback);
    }

    public void getDeviceInfoWithCurrentConsent(Consumer<DeviceInfo> callback) {
        invalidateAdvertisingId();
        refreshAsync(callback);
    }

    public DeviceInfo snapshotForRequest() {
        return snapshotForRequest(false);
    }

    public DeviceInfo snapshotForRequest(boolean waitForAaidWhenAllowed) {
        PrivacyState state = currentPrivacy();
        AdvertisingIdDecision decision = AdvertisingIdPolicy.decide(state);
        if (waitForAaidWhenAllowed
                && decision.outcome == AdvertisingIdDecision.Outcome.ALLOWED
                && aaidCache.ifaFor(state) == null) {
            awaitAaidRefresh(AAID_WAIT_TIMEOUT_MS);
            state = currentPrivacy();
            decision = AdvertisingIdPolicy.decide(state);
        }
        String ifa = aaidCache.ifaFor(state);
        int dnt = ifa != null ? 0 : 1;
        SDKLogger.d("DeviceInfoProvider", "AAID " + decision.outcome + " reason=" + decision.reason
                + " ifaPresent=" + (ifa != null));
        return buildDeviceInfo(state, ifa, dnt);
    }

    private void onPrivacyChanged() {
        invalidateAdvertisingId();
        DeviceInfo stripped = snapshotForRequest();
        publish(stripped);
        refreshAsync(null);
    }

    private void invalidateAdvertisingId() {
        aaidCache.clear();
    }

    private void awaitAaidRefresh(long timeoutMs) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (!refreshQueued.get()) {
                refreshAsync(null);
            }
            return;
        }
        long deadline = System.currentTimeMillis() + Math.max(0, timeoutMs);
        if (!refreshQueued.get()) {
            refreshAsync(null);
        }
        while (System.currentTimeMillis() < deadline) {
            PrivacyState state = currentPrivacy();
            if (aaidCache.ifaFor(state) != null) {
                return;
            }
            if (!refreshQueued.get()) {
                return;
            }
            try {
                Thread.sleep(15);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void refreshAsync(Consumer<DeviceInfo> callback) {
        if (!refreshQueued.compareAndSet(false, true)) {
            if (callback != null) {
                mainHandler.post(() -> callback.accept(snapshotForRequest()));
            }
            return;
        }
        executor.execute(() -> {
            try {
                PrivacyState initial = currentPrivacy();
                AdvertisingIdFetcher.Result result = AdvertisingIdFetcher.fetch(
                        initial,
                        this::currentPrivacy,
                        this::readAdvertisingId);
                PrivacyState latest = currentPrivacy();
                AdvertisingIdDecision latestDecision = AdvertisingIdPolicy.decide(latest);
                if (result.ifa != null && latestDecision.outcome == AdvertisingIdDecision.Outcome.ALLOWED) {
                    aaidCache.store(result.ifa, latest.aaidFingerprint());
                } else {
                    aaidCache.clear();
                }
                String ifa = aaidCache.ifaFor(latest);
                DeviceInfo info = buildDeviceInfo(latest, ifa, ifa != null ? 0 : 1);
                SDKLogger.d("DeviceInfoProvider", "AAID refresh " + latestDecision.outcome
                        + " reason=" + latestDecision.reason
                        + " ifaPresent=" + (ifa != null)
                        + " gdpr=" + (latest.gdpr == null ? "unknown" : latest.gdpr));
                publish(info);
                if (callback != null) {
                    mainHandler.post(() -> callback.accept(info));
                }
            } finally {
                refreshQueued.set(false);
            }
        });
    }

    private void publish(DeviceInfo info) {
        Consumer<DeviceInfo> listener = deviceInfoListener;
        if (listener == null || info == null) {
            return;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            listener.accept(info);
        } else {
            mainHandler.post(() -> listener.accept(info));
        }
    }

    public PrivacyState currentPrivacy() {
        return PrivacyResolver.resolve(config, consentManager.currentSnapshot());
    }

    @VisibleForTesting
    public static void setTestAdvertisingIdSourceForTests(AdvertisingIdFetcher.Source source) {
        testAdvertisingIdSource = source;
    }

    private AdInfo readAdvertisingId() throws Exception {
        AdvertisingIdFetcher.Source test = testAdvertisingIdSource;
        if (test != null) {
            return test.fetch();
        }
        AdvertisingIdClient.Info idInfo = AdvertisingIdClient.getAdvertisingIdInfo(context);
        return new AdInfo(idInfo.getId(), idInfo.isLimitAdTrackingEnabled());
    }

    private DeviceInfo buildDeviceInfo(PrivacyState state, String ifa, int dnt) {
        SDKConfig current = config;
        String bundle = current != null ? current.getRequestBundle() : null;
        String appName = current != null ? current.getAppName() : null;
        String appStoreUrl = "https://play.google.com/store/apps/details?id=" + bundle;
        String language = current != null ? current.getLanguage() : null;
        DisplayMetrics metrics = getDisplayMetrics();
        String userAgent = current != null ? current.getUserAgent() : null;
        String appVersion = current != null ? current.getAppVersion() : null;
        String userId = current != null ? current.getUserId() : null;
        String adAuthority = current != null ? current.getAdRequestAuthority() : DeviceInfo.DEFAULT_AD_REQUEST_AUTHORITY;
        return new DeviceInfo(
                bundle,
                appName,
                appStoreUrl,
                language,
                metrics.widthPixels,
                metrics.heightPixels,
                userAgent,
                ifa,
                dnt,
                appVersion,
                userId,
                state.gdpr,
                state.tcString,
                state.usPrivacy,
                state.coppa,
                adAuthority);
    }

    private DisplayMetrics getDisplayMetrics() {
        DisplayMetrics metrics = new DisplayMetrics();
        WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
        if (wm != null && wm.getDefaultDisplay() != null) {
            try {
                wm.getDefaultDisplay().getRealMetrics(metrics);
            } catch (Exception e) {
                wm.getDefaultDisplay().getMetrics(metrics);
            }
        } else {
            metrics.setTo(context.getResources().getDisplayMetrics());
        }
        return metrics;
    }
}