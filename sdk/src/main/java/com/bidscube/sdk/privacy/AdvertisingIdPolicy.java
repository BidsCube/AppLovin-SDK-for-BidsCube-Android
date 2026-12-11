package com.bidscube.sdk.privacy;

/**
 * Single AAID gate. UNKNOWN and DENIED both mean: do not fetch and do not send.
 * There is no TCF purpose parser and no BidsCube vendor id in this SDK, so GDPR-applicable
 * traffic stays UNKNOWN even when {@code hasUserConsent} is explicitly true.
 * A CMP {@code IABTCF_gdprApplies=1} blocks AAID even if SDKConfig says {@code gdpr=0}.
 */
public final class AdvertisingIdPolicy {

    private AdvertisingIdPolicy() {
    }

    public static AdvertisingIdDecision decide(PrivacyState state) {
        if (state == null) {
            return AdvertisingIdDecision.unknown(AdvertisingIdDecision.Reason.CONSENT_UNKNOWN);
        }
        if (Boolean.TRUE.equals(state.coppa)) {
            return AdvertisingIdDecision.denied(AdvertisingIdDecision.Reason.COPPA);
        }
        if (Boolean.TRUE.equals(state.doNotSell)) {
            return AdvertisingIdDecision.denied(AdvertisingIdDecision.Reason.DO_NOT_SELL);
        }
        if (Boolean.FALSE.equals(state.hasUserConsent)) {
            return AdvertisingIdDecision.denied(AdvertisingIdDecision.Reason.CONSENT_DENIED);
        }
        if (state.hasUserConsent == null) {
            return AdvertisingIdDecision.unknown(AdvertisingIdDecision.Reason.CONSENT_UNKNOWN);
        }
        if (state.cmpGdprApplies != null && state.cmpGdprApplies == 1) {
            return AdvertisingIdDecision.unknown(AdvertisingIdDecision.Reason.CMP_GDPR_APPLIES);
        }
        if (state.gdpr == null) {
            return AdvertisingIdDecision.unknown(AdvertisingIdDecision.Reason.GDPR_APPLICABILITY_UNKNOWN);
        }
        if (state.gdpr == 1) {
            return AdvertisingIdDecision.unknown(AdvertisingIdDecision.Reason.TCF_PURPOSES_UNVERIFIED);
        }
        if (state.gdpr == 0) {
            return AdvertisingIdDecision.allowed();
        }
        return AdvertisingIdDecision.unknown(AdvertisingIdDecision.Reason.GDPR_APPLICABILITY_UNKNOWN);
    }
}
