package com.bidscube.sdk.privacy;

/**
 * Holds an advertising id only while the privacy fingerprint that allowed it is unchanged.
 */
public final class AaidCache {

    private String ifa;
    private String fingerprint;

    public synchronized void store(String ifa, String fingerprint) {
        this.ifa = ifa;
        this.fingerprint = fingerprint;
    }

    public synchronized void clear() {
        ifa = null;
        fingerprint = null;
    }

    public synchronized String ifaFor(PrivacyState state) {
        if (state == null || ifa == null || fingerprint == null) {
            return null;
        }
        if (AdvertisingIdPolicy.decide(state).outcome != AdvertisingIdDecision.Outcome.ALLOWED) {
            return null;
        }
        if (!fingerprint.equals(state.aaidFingerprint())) {
            return null;
        }
        return ifa;
    }
}
