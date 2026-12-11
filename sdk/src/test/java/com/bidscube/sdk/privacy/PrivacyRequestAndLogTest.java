package com.bidscube.sdk.privacy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.bidscube.sdk.httpProvider.HttpProvider;
import com.bidscube.sdk.models.DeviceInfo;
import com.bidscube.sdk.network.PrivacyQuery;
import com.bidscube.sdk.utils.LogRedactor;
import com.bidscube.sdk.utils.SDKLogger;

import com.bidscube.sdk.network.BidscubeCallback;
import com.bidscube.sdk.network.BidscubeResponse;

import org.junit.After;
import org.junit.Test;

import java.net.URLDecoder;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;

public class PrivacyRequestAndLogTest {

    @After
    public void clearTransportHook() {
        HttpProvider.setPrivacyStateSupplier(null);
    }

    @Test
    public void buildersSharePrivacyFieldsAndOmitBlockedIfa() {
        DeviceInfo info = device(null, 1, 1, "CPxx+test", "1YNN", false);
        Map<String, String> image = collect(info, false);
        Map<String, String> video = collect(info, false);
        Map<String, String> nativeAd = collect(info, true);
        assertEquals(image, video);
        assertFalse(image.containsKey("ifa"));
        assertEquals("1", image.get("dnt"));
        assertEquals("1", image.get("gdpr"));
        assertEquals("1YNN", image.get("us_privacy"));
        assertEquals("0", image.get("coppa"));
        assertEquals("1YNN", nativeAd.get("ccpa"));
        assertFalse(image.containsKey("ccpa"));
        assertEquals("CPxx+test", QueryCodec.decode(image.get("gdpr_consent")));
        assertTrue(image.get("gdpr_consent").contains("%2B"));
        assertFalse(image.get("gdpr_consent").contains("+"));
    }

    @Test
    public void gdprConsentRoundTripPreservesPlusPercentAmpersandEquals() {
        String[] inputs = {"a+b", "100%", "a&b", "a=b", "a+b%c&d=e", "CPxx+test"};
        for (String input : inputs) {
            DeviceInfo info = device("id", 0, 0, input, null, false);
            Map<String, String> encoded = collect(info, false);
            String wire = encoded.get("gdpr_consent");
            assertEquals(input, QueryCodec.decode(wire));
            assertFalse("literal plus must be percent-encoded: " + input, wire.contains("+"));
            assertFalse(wire.contains(" "));
            if (input.indexOf('+') >= 0) {
                assertTrue(wire.contains("%2B"));
            }
            if (input.indexOf('%') >= 0) {
                assertTrue(wire.contains("%25"));
            }
            if (input.indexOf('&') >= 0) {
                assertTrue(wire.contains("%26"));
            }
            if (input.indexOf('=') >= 0) {
                assertTrue(wire.contains("%3D"));
            }
        }
    }

    @Test
    public void queuedRequestDropsCachedIfaWhenConsentRevokedBeforeSend() throws Exception {
        PrivacyState allowed = new PrivacyState(0, null, null, null, null, true, false, false);
        AtomicReference<PrivacyState> live = new AtomicReference<>(allowed);
        HttpProvider.setPrivacyStateSupplier(live::get);
        String queued = "https://ssp-bcc-ads.com/sdk?gdpr=0&ifa=old-aaid&dnt=0&gdpr_consent=CPxx%2Btest";
        CountDownLatch queuedLatch = new CountDownLatch(1);
        CountDownLatch releaseSend = new CountDownLatch(1);
        AtomicReference<String> sent = new AtomicReference<>();
        Thread transport = new Thread(() -> {
            queuedLatch.countDown();
            try {
                releaseSend.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            sent.set(HttpProvider.prepareOutboundUrl(queued));
        });
        transport.start();
        queuedLatch.await();
        live.set(new PrivacyState(1, "CPxx", null, null, null, false, false, false));
        releaseSend.countDown();
        transport.join(2000);
        assertFalse(transport.isAlive());
        String outbound = sent.get();
        assertFalse(outbound.contains("ifa="));
        assertFalse(outbound.contains("old-aaid"));
        assertFalse(outbound.contains("CPxx%2Btest"));
        assertTrue(outbound.contains("gdpr=1"));
        assertTrue(outbound.contains("gdpr_consent=CPxx"));
    }

    @Test
    public void queuedRequestRefreshesAutomaticCmpFieldsAndDropsStaleIfa() throws Exception {
        PrivacyState original = new PrivacyState(0, "OLD_TC", null, null, "1YNN", true, false, false, 0);
        AtomicReference<PrivacyState> live = new AtomicReference<>(original);
        HttpProvider.setPrivacyStateSupplier(live::get);
        String queued = "https://ssp-bcc-ads.com/sdk?bundle=com.example.app&placementId=99"
                + "&gdpr=0&gdpr_consent=OLD_TC&us_privacy=1YNN&coppa=0&ifa=old-aaid&dnt=0";
        CountDownLatch queuedLatch = new CountDownLatch(1);
        CountDownLatch releaseSend = new CountDownLatch(1);
        AtomicReference<String> sent = new AtomicReference<>();
        Thread transport = new Thread(() -> {
            queuedLatch.countDown();
            try {
                releaseSend.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            sent.set(HttpProvider.prepareOutboundUrl(queued));
        });
        transport.start();
        queuedLatch.await();
        live.set(new PrivacyState(1, "NEW_TC", null, null, "1YYN", false, true, false, 1));
        releaseSend.countDown();
        transport.join(2000);
        assertFalse(transport.isAlive());
        String outbound = sent.get();
        assertTrue(outbound.contains("bundle=com.example.app"));
        assertTrue(outbound.contains("placementId=99"));
        assertFalse(outbound.contains("old-aaid"));
        assertFalse(outbound.contains("OLD_TC"));
        assertFalse(outbound.contains("1YNN"));
        assertTrue(outbound.contains("gdpr=1"));
        assertTrue(outbound.contains("gdpr_consent=NEW_TC"));
        assertTrue(outbound.contains("us_privacy=1YYN"));
        assertTrue(outbound.contains("coppa=1"));
    }

    @Test
    public void manualOverrideIsNotReplacedByLaterCmpValue() throws Exception {
        AtomicReference<PrivacyState> live = new AtomicReference<>(
                new PrivacyState(0, "PINNED", null, null, null, true, false, false, 0));
        HttpProvider.setPrivacyStateSupplier(live::get);
        String queued = "https://ssp-bcc-ads.com/sdk?bundle=com.example.app&gdpr=0&gdpr_consent=PINNED&ifa=old-aaid&dnt=0";
        CountDownLatch queuedLatch = new CountDownLatch(1);
        CountDownLatch releaseSend = new CountDownLatch(1);
        AtomicReference<String> sent = new AtomicReference<>();
        Thread transport = new Thread(() -> {
            queuedLatch.countDown();
            try {
                releaseSend.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            sent.set(HttpProvider.prepareOutboundUrl(queued));
        });
        transport.start();
        queuedLatch.await();
        live.set(new PrivacyState(0, "PINNED", null, null, null, true, false, false, 1));
        releaseSend.countDown();
        transport.join(2000);
        String outbound = sent.get();
        assertTrue(outbound.contains("gdpr=0"));
        assertTrue(outbound.contains("gdpr_consent=PINNED"));
        assertFalse(outbound.contains("NEW_FROM_CMP"));
        assertFalse(outbound.contains("old-aaid"));
        assertTrue(outbound.contains("bundle=com.example.app"));
    }

    @Test
    public void mockWebServerReceivesSingleEncodedPrivacyQuery() throws Exception {
        String input = "a+b%c&d=e";
        MockWebServer server = new MockWebServer();
        server.start();
        try {
            server.enqueue(new MockResponse().setResponseCode(204));
            HttpProvider.setPrivacyStateSupplier(() ->
                    new PrivacyState(0, input, null, null, "1YNN", true, false, false, 0));
            String queued = server.url("/sdk?bundle=com.example.app&placementId=99"
                    + "&gdpr=0&gdpr_consent=OLD_TC&us_privacy=1---&ifa=old-aaid&dnt=0").toString();
            CountDownLatch done = new CountDownLatch(1);
            HttpProvider.sendGetRequest(queued, new BidscubeCallback() {
                @Override
                public void onSuccess(int responseCode, BidscubeResponse response) {
                    done.countDown();
                }

                @Override
                public void onFail(Exception error) {
                    done.countDown();
                }
            });
            RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
            assertTrue(done.await(5, TimeUnit.SECONDS));
            String raw = request.getPath();
            assertTrue(raw.contains("bundle=com.example.app"));
            assertTrue(raw.contains("placementId=99"));
            assertFalse(raw.contains("old-aaid"));
            assertFalse(raw.contains("OLD_TC"));
            assertFalse(raw.contains("1---"));
            assertFalse(raw.contains("%252B"));
            assertFalse(raw.contains("%2525"));
            assertFalse(raw.contains("%2526"));
            assertFalse(raw.contains("%253D"));
            String consent = queryValue(raw, "gdpr_consent");
            assertTrue(consent.contains("%2B"));
            assertTrue(consent.contains("%25"));
            assertTrue(consent.contains("%26"));
            assertTrue(consent.contains("%3D"));
            assertFalse(consent.contains("+"));
            assertEquals(input, URLDecoder.decode(consent, "UTF-8"));
        } finally {
            server.shutdown();
        }
    }

    private static String queryValue(String pathAndQuery, String name) {
        int q = pathAndQuery.indexOf('?');
        String query = q < 0 ? pathAndQuery : pathAndQuery.substring(q + 1);
        for (String part : query.split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0 && name.equals(part.substring(0, eq))) {
                return part.substring(eq + 1);
            }
        }
        return "";
    }

    @Test
    public void unknownGdprIsOmitted() {
        DeviceInfo info = device(null, 1, null, null, null, null);
        Map<String, String> query = collect(info, false);
        assertFalse(query.containsKey("gdpr"));
        assertFalse(query.containsKey("gdpr_consent"));
        assertFalse(query.containsKey("ifa"));
        assertFalse(query.containsKey("coppa"));
    }

    @Test
    public void updatedConfigDoesNotKeepOldIfaWhenPermissionChanges() {
        PrivacyState allowed = new PrivacyState(0, null, null, null, null, true, false, false);
        AaidCache cache = new AaidCache();
        cache.store("old-aaid", allowed.aaidFingerprint());
        DeviceInfo first = device(cache.ifaFor(allowed), 0, 0, null, null, false);
        assertEquals("old-aaid", first.getIfa());
        PrivacyState denied = new PrivacyState(1, "CPxx", null, null, null, false, false, false);
        assertNull(cache.ifaFor(denied));
        DeviceInfo second = device(cache.ifaFor(denied), 1, 1, "CPxx", null, false);
        assertNull(second.getIfa());
        assertEquals("1", second.getGdpr());
        assertFalse(collect(second, false).containsKey("ifa"));
    }

    @Test
    public void loggingRedactsSecretsAndDropsUnparsedUrls() {
        SDKLogger.setLoggingEnabled(false);
        assertFalse(SDKLogger.isLoggingEnabled());
        SDKLogger.setLoggingEnabled(true);
        assertTrue(SDKLogger.isLoggingEnabled());
        SDKLogger.setLoggingEnabled(false);

        String formatted = LogRedactor.formatUrl("GET",
                "https://ssp-bcc-ads.com/sdk?ifa=secret-aaid&user_id=user-1&gdpr_consent=CPxx&gdpr=1");
        assertFalse(formatted.contains("secret-aaid"));
        assertFalse(formatted.contains("user-1"));
        assertFalse(formatted.contains("CPxx"));
        assertTrue(formatted.contains("ifa = present"));
        assertTrue(formatted.contains("gdpr = 1"));

        String broken = LogRedactor.formatUrl("GET", "::::not a url ifa=secret-aaid");
        assertFalse(broken.contains("secret-aaid"));
        assertTrue(broken.contains("unparsed"));
    }

    private static Map<String, String> collect(DeviceInfo info, boolean ccpaAlias) {
        Map<String, String> values = new LinkedHashMap<>();
        PrivacyQuery.appendEncoded(values::put, info, ccpaAlias);
        return values;
    }

    private static DeviceInfo device(String ifa, int dnt, Integer gdpr, String consent, String usPrivacy, Boolean coppa) {
        return new DeviceInfo(
                "com.example.app",
                "Example",
                "https://play.google.com/store/apps/details?id=com.example.app",
                "en",
                1080,
                1920,
                "TestUA",
                ifa,
                dnt,
                "1.0.0",
                "pub-user",
                gdpr,
                consent,
                usPrivacy,
                coppa);
    }
}
