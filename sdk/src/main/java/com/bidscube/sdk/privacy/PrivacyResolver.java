package com.bidscube.sdk.privacy;

import com.bidscube.sdk.config.SDKConfig;

/**
 * Source order per field: explicit {@link SDKConfig} value, then CMP, then unknown.
 * A null config field means "automatic". False, 0, and empty explicit strings are real values.
 */
public final class PrivacyResolver {

    private PrivacyResolver() {
    }

    public static PrivacyState resolve(SDKConfig config, CmpSnapshot cmp) {
        return resolve(
                config != null ? config.getGdpr() : null,
                config != null ? config.getGdprConsent() : null,
                config != null ? config.getUsPrivacy() : null,
                config != null ? config.getCoppa() : null,
                config != null ? config.getHasUserConsent() : null,
                config != null ? config.getDoNotSell() : null,
                cmp);
    }

    /**
     * @param gdprConsent null reads CMP; non-null is an explicit override (empty means no string)
     * @param usPrivacy null reads CMP; non-null is an explicit override
     */
    public static PrivacyState resolve(Integer gdpr, String gdprConsent, String usPrivacy,
                                       Boolean coppa, Boolean hasUserConsent, Boolean doNotSell,
                                       CmpSnapshot cmp) {
        CmpSnapshot automatic = cmp != null ? cmp : CmpSnapshot.empty();
        Integer resolvedGdpr = gdpr != null ? gdpr : automatic.gdprApplies;
        String tc = gdprConsent != null ? emptyToNull(gdprConsent) : automatic.tcString;
        String resolvedUsPrivacy = usPrivacy != null ? emptyToNull(usPrivacy) : automatic.usPrivacy;
        return new PrivacyState(
                normalizeGdpr(resolvedGdpr),
                tc,
                automatic.additionalConsent,
                automatic.gppString,
                resolvedUsPrivacy,
                hasUserConsent,
                coppa,
                doNotSell,
                automatic.gdprApplies);
    }

    static Integer normalizeGdpr(Integer gdpr) {
        if (gdpr == null) {
            return null;
        }
        if (gdpr == 0 || gdpr == 1) {
            return gdpr;
        }
        return null;
    }

    private static String emptyToNull(String value) {
        if (value == null) {
            return null;
        }
        return value.trim().isEmpty() ? null : value;
    }
}
