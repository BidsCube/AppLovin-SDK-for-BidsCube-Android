package com.bidscube.sdk.privacy;

/**
 * Automatic CMP values. Null means the key was absent, empty, or not a usable value — not a grant.
 */
public final class CmpSnapshot {

    public final Integer gdprApplies;
    public final String tcString;
    public final String additionalConsent;
    public final String gppString;
    public final String usPrivacy;

    public CmpSnapshot(Integer gdprApplies, String tcString, String additionalConsent, String gppString, String usPrivacy) {
        this.gdprApplies = gdprApplies;
        this.tcString = tcString;
        this.additionalConsent = additionalConsent;
        this.gppString = gppString;
        this.usPrivacy = usPrivacy;
    }

    public static CmpSnapshot empty() {
        return new CmpSnapshot(null, null, null, null, null);
    }
}
