package com.bidscube.sdk.privacy;

/**
 * One consistent privacy snapshot for a single request.
 * {@code gdpr} is applicability (1 / 0 / null), not a consent boolean.
 * {@code hasUserConsent} is an explicit integrator signal (true / false / null).
 * {@code tcString} is the raw IAB TC string when present.
 */
public final class PrivacyState {

    public final Integer gdpr;
    public final String tcString;
    public final String additionalConsent;
    public final String gppString;
    public final String usPrivacy;
    public final Boolean hasUserConsent;
    public final Boolean coppa;
    public final Boolean doNotSell;
    /**
     * Raw CMP {@code IABTCF_gdprApplies}, independent of an explicit SDKConfig override.
     * Null when CMP did not provide 0 or 1.
     */
    public final Integer cmpGdprApplies;

    public PrivacyState(Integer gdpr, String tcString, String additionalConsent, String gppString,
                        String usPrivacy, Boolean hasUserConsent, Boolean coppa, Boolean doNotSell) {
        this(gdpr, tcString, additionalConsent, gppString, usPrivacy, hasUserConsent, coppa, doNotSell, null);
    }

    public PrivacyState(Integer gdpr, String tcString, String additionalConsent, String gppString,
                        String usPrivacy, Boolean hasUserConsent, Boolean coppa, Boolean doNotSell,
                        Integer cmpGdprApplies) {
        this.gdpr = gdpr;
        this.tcString = tcString;
        this.additionalConsent = additionalConsent;
        this.gppString = gppString;
        this.usPrivacy = usPrivacy;
        this.hasUserConsent = hasUserConsent;
        this.coppa = coppa;
        this.doNotSell = doNotSell;
        this.cmpGdprApplies = cmpGdprApplies;
    }

    public String aaidFingerprint() {
        return String.valueOf(gdpr) + '|'
                + String.valueOf(cmpGdprApplies) + '|'
                + String.valueOf(hasUserConsent) + '|'
                + String.valueOf(coppa) + '|'
                + String.valueOf(doNotSell) + '|'
                + (tcString == null ? "" : Integer.toHexString(tcString.hashCode()));
    }
}
