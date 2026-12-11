package com.bidscube.sdk.httpProvider;

import com.bidscube.sdk.network.BidscubeCallback;
import com.bidscube.sdk.network.BidscubeResponse;
import com.bidscube.sdk.utils.SDKLogger;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.SocketPolicy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HttpProviderTest {

    private MockWebServer server;
    private int previousConnect;
    private int previousRead;

    @Before
    public void setUp() throws Exception {
        SDKLogger.setLoggingEnabled(false);
        previousConnect = HttpProvider.connectTimeoutMs;
        previousRead = HttpProvider.readTimeoutMs;
        HttpProvider.connectTimeoutMs = 400;
        HttpProvider.readTimeoutMs = 400;
        server = new MockWebServer();
        server.start();
    }

    @After
    public void tearDown() throws Exception {
        HttpProvider.connectTimeoutMs = previousConnect;
        HttpProvider.readTimeoutMs = previousRead;
        server.shutdown();
    }

    @Test
    public void http200ParsesAdm() throws Exception {
        server.enqueue(new MockResponse()
                .setResponseCode(200)
                .setBody("{\"adm\":\"<div>banner</div>\",\"position\":2}"));
        Result result = request(server.url("/ad").toString());
        assertNull(result.error);
        assertNotNull(result.response);
        assertEquals(200, result.code);
        assertEquals("<div>banner</div>", result.response.getAdm());
        assertEquals(2, result.response.getPosition());
    }

    @Test
    public void http204IsNoFillNotFailure() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(204));
        Result result = request(server.url("/ad").toString());
        assertNull(result.response);
        assertNotNull(result.error);
        assertTrue(result.error.getMessage().toLowerCase().contains("no fill")
                || result.error.getMessage().contains("204"));
    }

    @Test
    public void invalidAdmFailsParse() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(200).setBody(""));
        Result result = request(server.url("/ad").toString());
        assertNull(result.response);
        assertNotNull(result.error);
        assertTrue(result.error.getMessage().toLowerCase().contains("parse")
                || result.error.getMessage().toLowerCase().contains("response"));
    }

    @Test
    public void timeoutIsFailure() throws Exception {
        server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
        Result result = request(server.url("/ad").toString());
        assertNull(result.response);
        assertNotNull(result.error);
    }

    private Result request(String url) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<BidscubeResponse> response = new AtomicReference<>();
        AtomicReference<Exception> error = new AtomicReference<>();
        AtomicInteger code = new AtomicInteger(-1);
        HttpProvider.sendGetRequest(url, new BidscubeCallback() {
            @Override
            public void onSuccess(int responseCode, BidscubeResponse body) {
                code.set(responseCode);
                response.set(body);
                latch.countDown();
            }

            @Override
            public void onFail(Exception e) {
                error.set(e);
                latch.countDown();
            }
        });
        long deadline = System.currentTimeMillis() + 5000;
        while (latch.getCount() > 0 && System.currentTimeMillis() < deadline) {
            ShadowLooper.idleMainLooper();
            Thread.yield();
        }
        assertTrue(latch.getCount() == 0);
        Result result = new Result();
        result.code = code.get();
        result.response = response.get();
        result.error = error.get();
        return result;
    }

    private static final class Result {
        int code;
        BidscubeResponse response;
        Exception error;
    }
}
