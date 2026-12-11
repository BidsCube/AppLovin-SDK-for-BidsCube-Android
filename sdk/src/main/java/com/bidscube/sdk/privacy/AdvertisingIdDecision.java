package com.bidscube.sdk.privacy;

public final class AdvertisingIdDecision {

    public enum Outcome {
        ALLOWED,
        DENIED,
        UNKNOWN
    }

    public enum Reason {
        ALLOWED,
        COPPA,
        DO_NOT_SELL,
        CONSENT_DENIED,
        CONSENT_UNKNOWN,
        GDPR_APPLICABILITY_UNKNOWN,
        TCF_PURPOSES_UNVERIFIED,
        CMP_GDPR_APPLIES,
        LIMIT_AD_TRACKING,
        CLIENT_ERROR,
        EMPTY_ID
    }

    public final Outcome outcome;
    public final Reason reason;

    public AdvertisingIdDecision(Outcome outcome, Reason reason) {
        this.outcome = outcome;
        this.reason = reason;
    }

    public static AdvertisingIdDecision allowed() {
        return new AdvertisingIdDecision(Outcome.ALLOWED, Reason.ALLOWED);
    }

    public static AdvertisingIdDecision denied(Reason reason) {
        return new AdvertisingIdDecision(Outcome.DENIED, reason);
    }

    public static AdvertisingIdDecision unknown(Reason reason) {
        return new AdvertisingIdDecision(Outcome.UNKNOWN, reason);
    }
}
