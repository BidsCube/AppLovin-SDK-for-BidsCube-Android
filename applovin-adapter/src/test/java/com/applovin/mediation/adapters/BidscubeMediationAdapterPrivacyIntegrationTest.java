package com.applovin.mediation.adapters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.Activity;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

import com.applovin.mediation.adapter.MaxAdapter;
import com.applovin.mediation.adapter.MaxAdapterError;
import com.applovin.mediation.adapter.listeners.MaxInterstitialAdapterListener;
import com.applovin.mediation.adapter.parameters.MaxAdapterInitializationParameters;
import com.applovin.mediation.adapter.parameters.MaxAdapterResponseParameters;
import com.applovin.sdk.AppLovinSdk;
import com.bidscube.sdk.BidscubeSDK;
import com.bidscube.sdk.config.SDKConfig;
import com.bidscube.sdk.consent.ConsentManager;
import com.bidscube.sdk.device.providers.DeviceInfoProvider;
import com.bidscube.sdk.httpProvider.HttpProvider;
import com.bidscube.sdk.models.AdInfo;
import com.bidscube.sdk.privacy.CmpSnapshots;
import com.bidscube.sdk.utils.SDKLogger;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

/**
 * Exercises real {@link BidscubeMediationAdapter} entry points with test-controlled MAX parameters.
 * Values documented in reports are supplied by this harness, not production MAX custom placement.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class BidscubeMediationAdapterPrivacyIntegrationTest {

    private static final String TEST_AAID = "11111111-1111-4111-8111-111111111111";
    private static final String PLACEMENT = "max-test-placement";

    private MockWebServer server;
    private Activity activity;
    private BidscubeMediationAdapter adapter;
    @Before
    public void setUp() throws Exception {
        SDKLogger.setLoggingEnabled(false);
        HttpProvider.setBeforeOpenConnectionForTests(null);
        HttpProvider.setOutboundUrlTransformerForTests(
                url -> url != null ? url.replace("https://", "http://") : null);
        DeviceInfoProvider.setTestAdvertisingIdSourceForTests(
                () -> new AdInfo(TEST_AAID, false));
        BidscubeMediationAdapter.resetAdapterStateForTests();
        BidscubeSDK.cleanup();

        server = new MockWebServer();
        server.start();

        activity = Robolectric.setupActivity(Activity.class);
        adapter = new BidscubeMediationAdapter(AppLovinSdk.getInstance(activity));

        writeCmp(activity, 0, "CMP_TC_ALPHA");
    }

    @After
    public void tearDown() throws Exception {
        HttpProvider.setBeforeOpenConnectionForTests(null);
        HttpProvider.setOutboundUrlTransformerForTests(null);
        DeviceInfoProvider.setTestAdvertisingIdSourceForTests(null);
        BidscubeSDK.cleanup();
        BidscubeMediationAdapter.resetAdapterStateForTests();
        if (server != null) {
            server.shutdown();
        }
    }

    @Test
    public void allowThenDenyViaAdapter_loadInterstitial_dropsIfaOnSecondRequest() throws Exception {
        initializeAdapter(true, false, false);
        enqueueImageAdResponse();
        loadInterstitialExpectSuccess(params(true, false, false, serverBundle()));
        RequestSnapshot first = awaitAdRequest();
        assertEquals("0", first.query.get("gdpr"));
        assertTrue(first.hasIfa);

        enqueueImageAdResponse();
        loadInterstitialExpectSuccess(params(false, false, false, serverBundle()));
        RequestSnapshot second = awaitAdRequest();
        assertEquals("0", second.query.get("gdpr"));
        assertFalse(second.hasIfa);
    }

    @Test
    public void nullConsentAfterGrant_doesNotReuseIfa_cmpStringStillSent() throws Exception {
        initializeAdapter(true, false, false);
        enqueueImageAdResponse();
        loadInterstitialExpectSuccess(params(true, false, false, serverBundle()));
        RequestSnapshot first = awaitAdRequest();
        assertTrue(first.hasIfa);

        writeCmp(activity, 0, "CMP_TC_BETA");
        enqueueImageAdResponse();
        loadInterstitialExpectSuccess(params(null, false, false, serverBundle()));
        RequestSnapshot second = awaitAdRequest();
        assertFalse(second.hasIfa);
        assertTrue(second.query.containsKey("gdpr_consent"));
        assertFalse(second.query.get("gdpr_consent").isEmpty());
    }

    @Test
    public void ageRestrictedDuringQueuedRequest_blocksNewLoadAndDropsIfaOnSend() throws Exception {
        initializeAdapter(true, false, false);
        CountDownLatch holdBeforeOpen = new CountDownLatch(1);
        CountDownLatch releaseOpen = new CountDownLatch(1);
        CountDownLatch reachedHook = new CountDownLatch(1);
        HttpProvider.setBeforeOpenConnectionForTests(() -> {
            reachedHook.countDown();
            holdBeforeOpen.countDown();
            try {
                releaseOpen.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        enqueueImageAdResponse();
        AtomicBoolean firstLoaded = new AtomicBoolean(false);
        adapter.loadInterstitialAd(
                params(true, false, false, serverBundle()),
                activity,
                interstitialListener(
                        () -> firstLoaded.set(true),
                        () -> {
                        }));
        assertTrue(reachedHook.await(10, TimeUnit.SECONDS));

        AtomicInteger ageFailures = new AtomicInteger();
        CountDownLatch ageFailLatch = new CountDownLatch(1);
        adapter.loadInterstitialAd(
                params(false, false, true, serverBundle()),
                activity,
                interstitialListener(
                        () -> {
                        },
                        () -> {
                            ageFailures.incrementAndGet();
                            ageFailLatch.countDown();
                        }));
        assertTrue(ageFailLatch.await(5, TimeUnit.SECONDS));
        assertEquals(1, ageFailures.get());

        int requestsBeforeRelease = server.getRequestCount();
        releaseOpen.countDown();
        idleUntil(() -> firstLoaded.get() || server.getRequestCount() > requestsBeforeRelease, 10_000);
        RequestSnapshot sent = awaitAdRequest(requestsBeforeRelease);
        assertNotNull(sent);
        assertFalse(sent.hasIfa);
    }

    @Test
    public void staleInitAllowAfterDeny_doesNotRestoreIfa_freshAllowWorks() throws Exception {
        initializeAdapter(true, false, false);
        enqueueImageAdResponse();
        loadInterstitialExpectSuccess(params(false, false, false, serverBundle()));
        RequestSnapshot denied = awaitAdRequest();
        assertFalse(denied.hasIfa);

        MaxAdapterInitializationParameters staleAllow = initParams(true, false, false, serverBundle());
        CountDownLatch staleInitDone = new CountDownLatch(1);
        adapter.initialize(staleAllow, activity, (status, error) -> staleInitDone.countDown());
        assertTrue(staleInitDone.await(5, TimeUnit.SECONDS));

        enqueueImageAdResponse();
        loadInterstitialExpectSuccess(params(false, false, false, serverBundle()));
        RequestSnapshot stillDenied = awaitAdRequest();
        assertFalse(stillDenied.hasIfa);

        enqueueImageAdResponse();
        loadInterstitialExpectSuccess(params(true, false, false, serverBundle()));
        RequestSnapshot freshAllow = awaitAdRequest();
        assertTrue(freshAllow.hasIfa);
    }

    @Test
    public void loadInterstitial_returnsQuicklyWhileAaidSourceIsSlow() throws Exception {
        initializeAdapter(true, false, false);
        DeviceInfoProvider.setTestAdvertisingIdSourceForTests(() -> {
            Thread.sleep(8_000);
            return new AdInfo(TEST_AAID, false);
        });
        SDKConfig allowed = BidscubeSDK.getRuntimeConfig();
        assertNotNull(allowed);
        BidscubeSDK.updateRuntimeConfig(allowed.toBuilder().hasUserConsent(null).build());
        BidscubeSDK.updateRuntimeConfig(allowed.toBuilder().hasUserConsent(true).build());
        enqueueImageAdResponse();
        long start = System.nanoTime();
        adapter.loadInterstitialAd(params(true, false, false, serverBundle()), activity,
                interstitialListener(() -> {
                }, () -> {
                }));
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        assertTrue("loadInterstitialAd must not block UI for AAID, was " + elapsedMs + "ms", elapsedMs < 250);
        idleUntil(() -> server.getRequestCount() > 0, DeviceInfoProvider.AAID_WAIT_TIMEOUT_MS + 5_000);
        RequestSnapshot snap = awaitAdRequest(0);
        assertEquals("0", snap.query.get("gdpr"));
        assertFalse(snap.hasIfa);
        DeviceInfoProvider.setTestAdvertisingIdSourceForTests(
                () -> new AdInfo(TEST_AAID, false));
    }

    @Test
    public void queuedAllow_denied_staleInit_sendStripsIfaWithoutIntermediateLoad() throws Exception {
        runQueuedAllowStaleCallbackThenAssertNoIfa(StaleCallbackMode.STALE_INIT);
    }

    @Test
    public void queuedAllow_denied_staleShow_sendStripsIfaWithoutIntermediateLoad() throws Exception {
        runQueuedAllowStaleCallbackThenAssertNoIfa(StaleCallbackMode.STALE_SHOW);
    }

    @Test
    public void staleShowAllowAfterDeny_doesNotRestoreIfa() throws Exception {
        initializeAdapter(true, false, false);
        enqueueImageAdResponse();
        loadInterstitialExpectSuccess(params(true, false, false, serverBundle()));
        awaitAdRequest();

        enqueueImageAdResponse();
        loadInterstitialExpectSuccess(params(false, false, false, serverBundle()));
        awaitAdRequest();

        adapter.showInterstitialAd(params(true, false, false, serverBundle()), activity,
                interstitialListener(() -> {
                }, () -> {
                }));

        enqueueImageAdResponse();
        loadInterstitialExpectSuccess(params(null, false, false, serverBundle()));
        RequestSnapshot afterStaleShow = awaitAdRequest();
        assertFalse(afterStaleShow.hasIfa);
    }

    private enum StaleCallbackMode {
        STALE_INIT,
        STALE_SHOW
    }

    private void runQueuedAllowStaleCallbackThenAssertNoIfa(StaleCallbackMode mode) throws Exception {
        initializeAdapter(true, false, false);
        CountDownLatch holdBeforeSend = new CountDownLatch(1);
        CountDownLatch reachedHook = new CountDownLatch(1);
        HttpProvider.setBeforeOpenConnectionForTests(() -> {
            reachedHook.countDown();
            try {
                holdBeforeSend.await(15, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        enqueueImageAdResponse();
        adapter.loadInterstitialAd(params(true, false, false, serverBundle()), activity,
                interstitialListener(() -> {
                }, () -> {
                }));
        assertTrue(reachedHook.await(10, TimeUnit.SECONDS));
        assertEquals(0, server.getRequestCount());

        applyDenyViaRuntimeConfigOnly();

        if (mode == StaleCallbackMode.STALE_INIT) {
            CountDownLatch initDone = new CountDownLatch(1);
            adapter.initialize(initParams(true, false, false, serverBundle()), activity,
                    (status, error) -> initDone.countDown());
            assertTrue(initDone.await(5, TimeUnit.SECONDS));
        } else {
            adapter.showInterstitialAd(params(true, false, false, serverBundle()), activity,
                    interstitialListener(() -> {
                    }, () -> {
                    }));
        }

        holdBeforeSend.countDown();
        idleUntil(() -> server.getRequestCount() > 0, 15_000);
        assertEquals("only the original queued request should be sent", 1, server.getRequestCount());
        RequestSnapshot snap = awaitAdRequest(0);
        assertEquals("0", snap.query.get("gdpr"));
        assertFalse(snap.hasIfa);
    }

    private void applyDenyViaRuntimeConfigOnly() {
        SDKConfig current = BidscubeSDK.getRuntimeConfig();
        assertNotNull(current);
        BidscubeSDK.updateRuntimeConfig(current.toBuilder().hasUserConsent(false).build());
    }

    private void initializeAdapter(Boolean consent, Boolean dns, Boolean ageRestricted) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<MaxAdapter.InitializationStatus> status = new AtomicReference<>();
        adapter.initialize(initParams(consent, dns, ageRestricted, serverBundle()), activity,
                (s, error) -> {
                    status.set(s);
                    latch.countDown();
                });
        idleUntil(() -> latch.getCount() == 0, 15_000);
        assertEquals(0, latch.getCount());
        assertEquals(MaxAdapter.InitializationStatus.INITIALIZED_SUCCESS, status.get());
        assertTrue(BidscubeSDK.isInitialized());
    }

    private Bundle serverBundle() {
        Bundle bundle = new Bundle();
        bundle.putString("request_authority", serverUrlAuthority());
        bundle.putString("creative_type", "image");
        return bundle;
    }

    private String serverUrlAuthority() {
        return server.getHostName() + ":" + server.getPort();
    }

    private void enqueueImageAdResponse() {
        server.enqueue(new MockResponse()
                .setResponseCode(200)
                .setBody("{\"adm\":\"<img src=\\\"https://cdn.example/ad.png\\\" />\",\"position\":2}"));
    }

    private void loadInterstitialExpectSuccess(MaxAdapterResponseParameters parameters, Runnable onLoaded,
            Runnable onFailed) {
        adapter.loadInterstitialAd(parameters, activity, interstitialListener(onLoaded, onFailed));
    }

    private void loadInterstitialExpectSuccess(MaxAdapterResponseParameters parameters) throws Exception {
        CountDownLatch loaded = new CountDownLatch(1);
        AtomicReference<String> fail = new AtomicReference<>();
        loadInterstitialExpectSuccess(parameters, loaded::countDown, () -> fail.set("load failed"));
        idleUntil(() -> loaded.getCount() == 0, 10_000);
        assertEquals(0, loaded.getCount());
        assertNull(fail.get());
    }

    private MaxInterstitialAdapterListener interstitialListener(Runnable onLoaded, Runnable onFailed) {
        MaxInterstitialAdapterListener listener = mock(MaxInterstitialAdapterListener.class);
        doAnswer(inv -> {
            onLoaded.run();
            return null;
        }).when(listener).onInterstitialAdLoaded();
        doAnswer(inv -> {
            onFailed.run();
            return null;
        }).when(listener).onInterstitialAdLoadFailed(org.mockito.ArgumentMatchers.any());
        return listener;
    }

    private RequestSnapshot awaitAdRequest() throws Exception {
        return awaitAdRequest(server.getRequestCount());
    }

    private RequestSnapshot awaitAdRequest(int afterCount) throws Exception {
        idleUntil(() -> server.getRequestCount() > afterCount, 10_000);
        RecordedRequest request = null;
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            RecordedRequest next = server.takeRequest(500, TimeUnit.MILLISECONDS);
            if (next == null) {
                ShadowLooper.idleMainLooper();
                continue;
            }
            Map<String, String> query = parseQuery(next.getRequestUrl().query());
            if (PLACEMENT.equals(query.get("placementId"))) {
                request = next;
                break;
            }
        }
        assertNotNull(request);
        Map<String, String> query = parseQuery(request.getRequestUrl().query());
        boolean hasIfa = query.containsKey("ifa") && query.get("ifa") != null && !query.get("ifa").isEmpty();
        return new RequestSnapshot(redact(query), hasIfa);
    }

    private static Map<String, String> redact(Map<String, String> query) {
        Map<String, String> redacted = new HashMap<>(query);
        if (redacted.containsKey("ifa")) {
            redacted.put("ifa", "<present>");
        }
        String tc = redacted.get("gdpr_consent");
        if (tc != null && !tc.isEmpty()) {
            redacted.put("gdpr_consent", "<tc:" + tc.length() + "chars>");
        }
        return redacted;
    }

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> map = new HashMap<>();
        if (raw == null) {
            return map;
        }
        for (String pair : raw.split("&")) {
            int idx = pair.indexOf('=');
            if (idx <= 0) {
                continue;
            }
            String key = Uri.decode(pair.substring(0, idx));
            String value = Uri.decode(pair.substring(idx + 1));
            map.put(key, value);
        }
        return map;
    }

    private static void writeCmp(Context context, int gdprApplies, String tcString) {
        context.getSharedPreferences(
                ConsentManager.defaultPreferencesName(context.getPackageName()),
                Context.MODE_PRIVATE)
                .edit()
                .putInt(CmpSnapshots.IABTCF_GDPR_APPLIES, gdprApplies)
                .putString(CmpSnapshots.IABTCF_TC_STRING, tcString)
                .apply();
    }

    private MaxAdapterInitializationParameters initParams(Boolean consent, Boolean dns, Boolean ageRestricted,
            Bundle server) {
        MaxAdapterInitializationParameters parameters = mock(MaxAdapterInitializationParameters.class);
        stubParams(parameters, consent, dns, ageRestricted, server);
        return parameters;
    }

    private MaxAdapterResponseParameters params(Boolean consent, Boolean dns, Boolean ageRestricted, Bundle server) {
        MaxAdapterResponseParameters parameters = mock(MaxAdapterResponseParameters.class);
        stubParams(parameters, consent, dns, ageRestricted, server);
        when(parameters.getThirdPartyAdPlacementId()).thenReturn(PLACEMENT);
        return parameters;
    }

    private void stubParams(com.applovin.mediation.adapter.parameters.MaxAdapterParameters parameters,
            Boolean consent, Boolean dns, Boolean ageRestricted, Bundle server) {
        when(parameters.hasUserConsent()).thenReturn(consent);
        when(parameters.isDoNotSell()).thenReturn(dns);
        when(parameters.isAgeRestrictedUser()).thenReturn(ageRestricted);
        when(parameters.isTesting()).thenReturn(false);
        when(parameters.getServerParameters()).thenReturn(server);
    }

    private static void idleUntil(java.util.function.BooleanSupplier condition, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (!condition.getAsBoolean() && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper();
            Thread.yield();
        }
    }

    static final class RequestSnapshot {
        final Map<String, String> query;
        final boolean hasIfa;

        RequestSnapshot(Map<String, String> query, boolean hasIfa) {
            this.query = query;
            this.hasIfa = hasIfa;
        }
    }
}