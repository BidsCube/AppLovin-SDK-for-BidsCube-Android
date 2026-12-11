package com.bidscube.sdk.privacy;

/**
 * Reads standard IAB CMP keys. Does not write preferences and does not invent consent.
 */
public final class CmpSnapshots {

    public static final String IABTCF_TC_STRING = "IABTCF_TCString";
    public static final String IABTCF_GDPR_APPLIES = "IABTCF_gdprApplies";
    public static final String IABTCF_ADDTL_CONSENT = "IABTCF_AddtlConsent";
    public static final String IABGPP_HDR_GPP_STRING = "IABGPP_HDR_GppString";
    public static final String IAB_US_PRIVACY = "IABUSPrivacy_String";

    private CmpSnapshots() {
    }

    public static CmpSnapshot read(CmpPreferenceStore store) {
        if (store == null) {
            return CmpSnapshot.empty();
        }
        return new CmpSnapshot(
                readGdprApplies(store),
                readPresentString(store, IABTCF_TC_STRING),
                readPresentString(store, IABTCF_ADDTL_CONSENT),
                readPresentString(store, IABGPP_HDR_GPP_STRING),
                readPresentString(store, IAB_US_PRIVACY));
    }

    private static Integer readGdprApplies(CmpPreferenceStore store) {
        if (!store.contains(IABTCF_GDPR_APPLIES)) {
            return null;
        }
        return store.getZeroOrOne(IABTCF_GDPR_APPLIES);
    }

    private static String readPresentString(CmpPreferenceStore store, String key) {
        if (!store.contains(key)) {
            return null;
        }
        String value = store.getString(key);
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : value;
    }
}
