package com.bidscube.sdk.privacy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.bidscube.sdk.models.AdInfo;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public class PrivacyPolicyTest {

    @Test
    public void readsTcStringFromDefaultStore() {
        MapCmpStore store = new MapCmpStore();
        store.put(CmpSnapshots.IABTCF_TC_STRING, "CPxxActual");
        assertEquals("CPxxActual", CmpSnapshots.read(store).tcString);
    }

    @Test
    public void privateStoreIsNotConsultedByReader() {
        MapCmpStore cmp = new MapCmpStore();
        MapCmpStore ignoredPrivate = new MapCmpStore();
        ignoredPrivate.put(CmpSnapshots.IABTCF_TC_STRING, "stale-private");
        assertNull(CmpSnapshots.read(cmp).tcString);
        assertEquals("stale-private", CmpSnapshots.read(ignoredPrivate).tcString);
    }

    @Test
    public void missingGdprAppliesIsUnknown() {
        assertNull(CmpSnapshots.read(new MapCmpStore()).gdprApplies);
    }

    @Test
    public void gdprAppliesZeroAndOneArePreserved() {
        MapCmpStore zero = new MapCmpStore();
        zero.put(CmpSnapshots.IABTCF_GDPR_APPLIES, 0);
        MapCmpStore one = new MapCmpStore();
        one.put(CmpSnapshots.IABTCF_GDPR_APPLIES, 1);
        assertEquals(Integer.valueOf(0), CmpSnapshots.read(zero).gdprApplies);
        assertEquals(Integer.valueOf(1), CmpSnapshots.read(one).gdprApplies);
    }

    @Test
    public void wrongTypeDoesNotCrashOrGrant() {
        MapCmpStore store = new MapCmpStore();
        store.put(CmpSnapshots.IABTCF_GDPR_APPLIES, Boolean.TRUE);
        store.put(CmpSnapshots.IABTCF_TC_STRING, 15);
        CmpSnapshot snapshot = CmpSnapshots.read(store);
        assertNull(snapshot.gdprApplies);
        assertNull(snapshot.tcString);
    }

    @Test
    public void deletingTcStringDropsAutomaticValue() {
        MapCmpStore store = new MapCmpStore();
        store.put(CmpSnapshots.IABTCF_TC_STRING, "CPxx");
        assertEquals("CPxx", CmpSnapshots.read(store).tcString);
        store.remove(CmpSnapshots.IABTCF_TC_STRING);
        assertNull(CmpSnapshots.read(store).tcString);
    }

    @Test
    public void explicitGdprOverridesCmpAndFalseIsKept() {
        MapCmpStore store = new MapCmpStore();
        store.put(CmpSnapshots.IABTCF_GDPR_APPLIES, 0);
        PrivacyState overridden = PrivacyResolver.resolve(1, null, null, null, false, null, CmpSnapshots.read(store));
        assertEquals(Integer.valueOf(1), overridden.gdpr);
        assertEquals(Boolean.FALSE, overridden.hasUserConsent);

        PrivacyState automatic = PrivacyResolver.resolve(null, null, null, null, null, null, CmpSnapshots.read(store));
        assertEquals(Integer.valueOf(0), automatic.gdpr);
        assertNull(automatic.hasUserConsent);
    }

    @Test
    public void configGdprZeroDoesNotOverrideCmpAppliesForAaid() {
        MapCmpStore store = new MapCmpStore();
        store.put(CmpSnapshots.IABTCF_GDPR_APPLIES, 1);
        PrivacyState conflict = PrivacyResolver.resolve(
                0, null, null, false, true, false, CmpSnapshots.read(store));
        assertEquals(Integer.valueOf(0), conflict.gdpr);
        assertEquals(Integer.valueOf(1), conflict.cmpGdprApplies);
        assertEquals(AdvertisingIdDecision.Reason.CMP_GDPR_APPLIES, AdvertisingIdPolicy.decide(conflict).reason);
        AtomicInteger calls = new AtomicInteger();
        AdvertisingIdFetcher.Result result = AdvertisingIdFetcher.fetch(conflict, () -> conflict, () -> {
            calls.incrementAndGet();
            return new AdInfo("should-not", false);
        });
        assertEquals(0, calls.get());
        assertNull(result.ifa);
    }

    @Test
    public void restrictiveSignalBlocksPermissiveFallback() {
        PrivacyState conflict = PrivacyResolver.resolve(0, null, null, true, true, null, CmpSnapshot.empty());
        assertEquals(AdvertisingIdDecision.Outcome.DENIED, AdvertisingIdPolicy.decide(conflict).outcome);
        assertEquals(AdvertisingIdDecision.Reason.COPPA, AdvertisingIdPolicy.decide(conflict).reason);
    }

    @Test
    public void consentFalseDoesNotFetchAaid() {
        AtomicInteger calls = new AtomicInteger();
        PrivacyState denied = allowedBase(Boolean.FALSE);
        AdvertisingIdFetcher.Result result = AdvertisingIdFetcher.fetch(denied, () -> denied, () -> {
            calls.incrementAndGet();
            return new AdInfo("should-not", false);
        });
        assertEquals(0, calls.get());
        assertNull(result.ifa);
    }

    @Test
    public void coppaDoesNotFetchAaid() {
        AtomicInteger calls = new AtomicInteger();
        PrivacyState state = new PrivacyState(0, null, null, null, null, true, true, null);
        AdvertisingIdFetcher.Result result = AdvertisingIdFetcher.fetch(state, () -> state, () -> {
            calls.incrementAndGet();
            return new AdInfo("should-not", false);
        });
        assertEquals(0, calls.get());
        assertNull(result.ifa);
    }

    @Test
    public void unknownPermissionOmitsAaid() {
        PrivacyState unknown = new PrivacyState(0, null, null, null, null, null, false, null);
        assertEquals(AdvertisingIdDecision.Outcome.UNKNOWN, AdvertisingIdPolicy.decide(unknown).outcome);
        AdvertisingIdFetcher.Result result = AdvertisingIdFetcher.fetch(unknown, () -> unknown, () -> new AdInfo("x", false));
        assertNull(result.ifa);
    }

    @Test
    public void limitAdTrackingOmitsAaid() {
        PrivacyState allowed = allowedBase(Boolean.TRUE);
        AdvertisingIdFetcher.Result result = AdvertisingIdFetcher.fetch(
                allowed, () -> allowed, () -> new AdInfo("00000000-0000-0000-0000-000000000000", true));
        assertNull(result.ifa);
        assertEquals(1, result.dnt);
    }

    @Test
    public void clientErrorDoesNotCrashOrInventId() {
        PrivacyState allowed = allowedBase(Boolean.TRUE);
        AdvertisingIdFetcher.Result result = AdvertisingIdFetcher.fetch(allowed, () -> allowed, () -> {
            throw new IllegalStateException("gms down");
        });
        assertNull(result.ifa);
        assertEquals(AdvertisingIdDecision.Reason.CLIENT_ERROR, result.decision.reason);
    }

    @Test
    public void confirmedAllowedStateReturnsAaid() {
        PrivacyState allowed = allowedBase(Boolean.TRUE);
        AdvertisingIdFetcher.Result result = AdvertisingIdFetcher.fetch(
                allowed, () -> allowed, () -> new AdInfo("test-aaid", false));
        assertEquals("test-aaid", result.ifa);
        assertEquals(0, result.dnt);
    }

    @Test
    public void revocationDuringFetchDropsAaid() throws Exception {
        PrivacyState allowed = allowedBase(Boolean.TRUE);
        AtomicReference<PrivacyState> live = new AtomicReference<>(allowed);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        Thread worker = new Thread(() -> {
            AdvertisingIdFetcher.Result result = AdvertisingIdFetcher.fetch(live.get(), live::get, () -> {
                calls.incrementAndGet();
                started.countDown();
                release.await();
                return new AdInfo("late-aaid", false);
            });
            assertNull(result.ifa);
            assertEquals(AdvertisingIdDecision.Reason.CONSENT_DENIED, result.decision.reason);
        });
        worker.start();
        started.await();
        live.set(allowedBase(Boolean.FALSE));
        release.countDown();
        worker.join(2000);
        assertFalse(worker.isAlive());
        assertEquals(1, calls.get());
    }

    @Test
    public void revocationBetweenRequestsDropsCachedAaid() {
        PrivacyState allowed = allowedBase(Boolean.TRUE);
        AaidCache cache = new AaidCache();
        cache.store("test-aaid", allowed.aaidFingerprint());
        assertEquals("test-aaid", cache.ifaFor(allowed));
        PrivacyState denied = allowedBase(Boolean.FALSE);
        assertNull(cache.ifaFor(denied));
        cache.clear();
        assertNull(cache.ifaFor(allowed));
    }

    @Test
    public void consentFalseKeepsGdprAppliesOne() {
        PrivacyState state = PrivacyResolver.resolve(1, "CPxx", null, false, false, null, CmpSnapshot.empty());
        assertEquals(Integer.valueOf(1), state.gdpr);
        assertEquals("CPxx", state.tcString);
        assertEquals(AdvertisingIdDecision.Outcome.DENIED, AdvertisingIdPolicy.decide(state).outcome);
    }

    @Test
    public void nonEmptyTcStringIsNotAGrant() {
        PrivacyState state = PrivacyResolver.resolve(1, null, null, null, null, null,
                new CmpSnapshot(1, "CPxx", null, null, null));
        assertEquals("CPxx", state.tcString);
        assertNull(state.hasUserConsent);
        assertEquals(AdvertisingIdDecision.Outcome.UNKNOWN, AdvertisingIdPolicy.decide(state).outcome);
    }

    @Test
    public void explicitConsentDoesNotBypassUnresolvedTcfWhenGdprApplies() {
        PrivacyState state = PrivacyResolver.resolve(1, "CPxx", null, false, true, null, CmpSnapshot.empty());
        assertEquals(AdvertisingIdDecision.Reason.TCF_PURPOSES_UNVERIFIED, AdvertisingIdPolicy.decide(state).reason);
    }

    @Test
    public void adsConsentIsNotAnalyticsConsent() {
        PrivacyState state = allowedBase(Boolean.TRUE);
        assertEquals(Boolean.TRUE, state.hasUserConsent);
        assertEquals(AdvertisingIdDecision.Outcome.ALLOWED, AdvertisingIdPolicy.decide(state).outcome);
    }

    @Test
    public void doNotSellDoesNotInventUsPrivacyString() {
        PrivacyState state = PrivacyResolver.resolve(0, null, null, false, true, true, CmpSnapshot.empty());
        assertNull(state.usPrivacy);
        assertEquals(AdvertisingIdDecision.Reason.DO_NOT_SELL, AdvertisingIdPolicy.decide(state).reason);
    }

    private static PrivacyState allowedBase(Boolean hasUserConsent) {
        return new PrivacyState(0, null, null, null, null, hasUserConsent, false, false);
    }
}
