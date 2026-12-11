package com.bidscube.sdk.device.providers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import com.bidscube.sdk.config.SDKConfig;
import com.bidscube.sdk.consent.ConsentManager;
import com.bidscube.sdk.models.AdInfo;
import com.bidscube.sdk.privacy.CmpSnapshots;
import com.bidscube.sdk.utils.SDKLogger;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class DeviceInfoProviderAaidWaitTest {

    @Before
    public void setUp() {
        SDKLogger.setLoggingEnabled(false);
    }

    @After
    public void tearDown() {
        DeviceInfoProvider.setTestAdvertisingIdSourceForTests(null);
    }

    @Test
    public void mainThreadSnapshotDoesNotBlockForSlowAaid() throws Exception {
        DeviceInfoProvider.setTestAdvertisingIdSourceForTests(() -> {
            Thread.sleep(5_000);
            return new AdInfo("slow-aaid", false);
        });
        Context context = RuntimeEnvironment.getApplication();
        writeGdprNotApplies(context);
        SDKConfig config = new SDKConfig.Builder(context)
                .hasUserConsent(true)
                .build();
        DeviceInfoProvider provider = new DeviceInfoProvider(context, config);

        long start = System.nanoTime();
        provider.snapshotForRequest(true);
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;
        assertTrue("main thread must not wait for AAID, was " + elapsedMs + "ms",
                elapsedMs < 200);
        provider.unregister();
    }

    @Test
    public void backgroundAllowedWaitsUpToTimeoutThenOmitsIfa() throws Exception {
        DeviceInfoProvider.setTestAdvertisingIdSourceForTests(() -> {
            Thread.sleep(5_000);
            return new AdInfo("slow-aaid", false);
        });
        Context context = RuntimeEnvironment.getApplication();
        writeGdprNotApplies(context);
        SDKConfig config = new SDKConfig.Builder(context)
                .hasUserConsent(true)
                .build();
        DeviceInfoProvider provider = new DeviceInfoProvider(context, config);
        CountDownLatch done = new CountDownLatch(1);
        AtomicLong elapsedMs = new AtomicLong();
        Thread worker = new Thread(() -> {
            long start = System.nanoTime();
            String ifa = provider.snapshotForRequest(true).getIfa();
            elapsedMs.set((System.nanoTime() - start) / 1_000_000);
            assertTrue(ifa == null || ifa.isEmpty());
            done.countDown();
        });
        worker.start();
        assertTrue(done.await(6, TimeUnit.SECONDS));
        assertTrue(elapsedMs.get() >= DeviceInfoProvider.AAID_WAIT_TIMEOUT_MS - 200);
        assertTrue(elapsedMs.get() < DeviceInfoProvider.AAID_WAIT_TIMEOUT_MS + 1_500);
        provider.unregister();
    }

    @Test
    public void deniedSkipsWaitAndDoesNotCallSlowSource() throws Exception {
        AtomicLong fetchCalls = new AtomicLong();
        DeviceInfoProvider.setTestAdvertisingIdSourceForTests(() -> {
            fetchCalls.incrementAndGet();
            Thread.sleep(5_000);
            return new AdInfo("slow-aaid", false);
        });
        Context context = RuntimeEnvironment.getApplication();
        SDKConfig config = new SDKConfig.Builder(context)
                .hasUserConsent(false)
                .build();
        DeviceInfoProvider provider = new DeviceInfoProvider(context, config);
        CountDownLatch done = new CountDownLatch(1);
        AtomicLong elapsedMs = new AtomicLong();
        Thread worker = new Thread(() -> {
            long start = System.nanoTime();
            String ifa = provider.snapshotForRequest(true).getIfa();
            elapsedMs.set((System.nanoTime() - start) / 1_000_000);
            assertTrue(ifa == null || ifa.isEmpty());
            done.countDown();
        });
        worker.start();
        assertTrue(done.await(2, TimeUnit.SECONDS));
        assertTrue("DENIED must not wait for AAID", elapsedMs.get() < 500);
        assertFalse(fetchCalls.get() > 0);
        provider.unregister();
    }

    @Test
    public void unknownConsentSkipsAaidWait() throws Exception {
        AtomicLong fetchCalls = new AtomicLong();
        DeviceInfoProvider.setTestAdvertisingIdSourceForTests(() -> {
            fetchCalls.incrementAndGet();
            return new AdInfo("x", false);
        });
        Context context = RuntimeEnvironment.getApplication();
        SDKConfig config = new SDKConfig.Builder(context).build();
        DeviceInfoProvider provider = new DeviceInfoProvider(context, config);
        String ifa = provider.snapshotForRequest(true).getIfa();
        assertTrue(ifa == null || ifa.isEmpty());
        assertFalse(fetchCalls.get() > 0);
        provider.unregister();
        ShadowLooper.idleMainLooper();
    }

    private static void writeGdprNotApplies(Context context) {
        context.getSharedPreferences(
                ConsentManager.defaultPreferencesName(context.getPackageName()),
                Context.MODE_PRIVATE)
                .edit()
                .putInt(CmpSnapshots.IABTCF_GDPR_APPLIES, 0)
                .apply();
    }
}