package com.bidscube.sdk.models;

/**
 * Immutable device information model.
 * Includes device info, app info, and GDPR/CCPA/COPPA compliance fields.
 */
public class DeviceInfo {

    /** Default Bidscube SSP host for HTTPS ad requests (path /sdk is appended by URL builders). */
    public static final String DEFAULT_AD_REQUEST_AUTHORITY = "ssp-bcc-ads.com";

    private final String bundle;
    private final String appName;
    private final String appStoreUrl;
    private final String language;
    private final int deviceWidth;
    private final int deviceHeight;
    private final String userAgent;
    private final String ifa;
    private final int dnt;
    private final String appVersion;

    private final int gdpr;
    private final String gdprConsent;
    private final String usPrivacy;
    private final boolean coppa;
    /** HTTPS authority (host[:port]) for ad request URLs, e.g. ssp-bcc-ads.com */
    private final String adRequestAuthority;
    /** Optional publisher user id for {@code user_id} query parameter. */
    private final String userId;

    private static final int DEFAULT_GDPR = -1;
    private static final String DEFAULT_GDPR_CONSENT = "";
    private static final String DEFAULT_US_PRIVACY = "";
    private static final boolean DEFAULT_COPPA = false;

    /**
     * Full constructor with all fields.
     */
    public DeviceInfo(String bundle, String appName, String appStoreUrl, String language,
                      int deviceWidth, int deviceHeight, String userAgent, String ifa,
                      int dnt, String appVersion,
                      int gdpr, String gdprConsent, String usPrivacy, boolean coppa,
                      String adRequestAuthority, String userId) {
        this.bundle = bundle;
        this.appName = appName;
        this.appStoreUrl = appStoreUrl;
        this.language = language;
        this.deviceWidth = deviceWidth;
        this.deviceHeight = deviceHeight;
        this.userAgent = userAgent;
        this.ifa = ifa;
        this.dnt = dnt;
        this.appVersion = appVersion;
        this.gdpr = gdpr;
        this.gdprConsent = gdprConsent;
        this.usPrivacy = usPrivacy;
        this.coppa = coppa;
        this.adRequestAuthority = adRequestAuthority != null && !adRequestAuthority.isEmpty()
                ? adRequestAuthority
                : DEFAULT_AD_REQUEST_AUTHORITY;
        this.userId = normalizeUserId(userId);
    }

    /**
     * Full constructor with all fields (no user id).
     */
    public DeviceInfo(String bundle, String appName, String appStoreUrl, String language,
                      int deviceWidth, int deviceHeight, String userAgent, String ifa,
                      int dnt, String appVersion,
                      int gdpr, String gdprConsent, String usPrivacy, boolean coppa,
                      String adRequestAuthority) {
        this(bundle, appName, appStoreUrl, language, deviceWidth, deviceHeight,
                userAgent, ifa, dnt, appVersion, gdpr, gdprConsent, usPrivacy, coppa,
                adRequestAuthority, null);
    }

    /**
     * Simplified constructor with GDPR/CCPA/COPPA defaults.
     */
    public DeviceInfo(String bundle, String appName, String appStoreUrl, String language,
                      int deviceWidth, int deviceHeight, String userAgent, String ifa,
                      int dnt, String appVersion) {
        this(bundle, appName, appStoreUrl, language, deviceWidth, deviceHeight,
                userAgent, ifa, dnt, appVersion,
                DEFAULT_GDPR, DEFAULT_GDPR_CONSENT, DEFAULT_US_PRIVACY, DEFAULT_COPPA,
                DEFAULT_AD_REQUEST_AUTHORITY);
    }

    public String getBundle() {
        return bundle;
    }

    public String getAppName() {
        return appName;
    }

    public String getAppStoreUrl() {
        return appStoreUrl;
    }

    public String getLanguage() {
        return language;
    }

    public int getDeviceWidth() {
        return deviceWidth;
    }

    public int getDeviceHeight() {
        return deviceHeight;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public String getIfa() {
        return ifa;
    }

    public int getDnt() {
        return dnt;
    }

    public String getAppVersion() {
        return appVersion;
    }

    public String getGdpr() {
        if (gdpr < 0) {
            return "";
        }
        return String.valueOf(gdpr);
    }

    public String getGdprConsent() {
        return gdprConsent;
    }

    public String getUsPrivacy() {
        return usPrivacy;
    }

    public String isCoppa() {
        return coppa ? "1" : "0";
    }

    /**
     * Host (and optional port) used for HTTPS ad requests to Bidscube SSP.
     */
    public String getAdRequestAuthority() {
        return adRequestAuthority;
    }

    public String getUserId() {
        return userId;
    }

    public DeviceInfo withUserId(String userId) {
        return new DeviceInfo(bundle, appName, appStoreUrl, language, deviceWidth, deviceHeight,
                userAgent, ifa, dnt, appVersion, gdpr, gdprConsent, usPrivacy, coppa,
                adRequestAuthority, userId);
    }

    private static String normalizeUserId(String userId) {
        if (userId == null) {
            return null;
        }
        String trimmed = userId.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
