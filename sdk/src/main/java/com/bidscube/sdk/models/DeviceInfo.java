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
    private final String userId;

    /** {@code null} means applicability is unknown and must not be sent as {@code gdpr=-1}. */
    private final Integer gdpr;
    private final String gdprConsent;
    private final String usPrivacy;
    /** {@code null} means unset and must not be sent as {@code coppa=0} by default. */
    private final Boolean coppa;
    private final String adRequestAuthority;

    public DeviceInfo(String bundle, String appName, String appStoreUrl, String language,
            int deviceWidth, int deviceHeight, String userAgent, String ifa,
            int dnt, String appVersion, String userId,
            Integer gdpr, String gdprConsent, String usPrivacy, Boolean coppa) {
        this(bundle, appName, appStoreUrl, language, deviceWidth, deviceHeight,
                userAgent, ifa, dnt, appVersion, userId, gdpr, gdprConsent, usPrivacy, coppa,
                DEFAULT_AD_REQUEST_AUTHORITY);
    }

    public DeviceInfo(String bundle, String appName, String appStoreUrl, String language,
            int deviceWidth, int deviceHeight, String userAgent, String ifa,
            int dnt, String appVersion, String userId,
            Integer gdpr, String gdprConsent, String usPrivacy, Boolean coppa,
            String adRequestAuthority) {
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
        this.userId = normalizeUserId(userId);
        this.gdpr = gdpr;
        this.gdprConsent = gdprConsent;
        this.usPrivacy = usPrivacy;
        this.coppa = coppa;
        this.adRequestAuthority = adRequestAuthority != null && !adRequestAuthority.isEmpty()
                ? adRequestAuthority
                : DEFAULT_AD_REQUEST_AUTHORITY;
    }

    /** @deprecated Prefer constructor with {@link Integer} gdpr and {@link Boolean} coppa. */
    @Deprecated
    public DeviceInfo(String bundle, String appName, String appStoreUrl, String language,
            int deviceWidth, int deviceHeight, String userAgent, String ifa,
            int dnt, String appVersion,
            int gdpr, String gdprConsent, String usPrivacy, boolean coppa,
            String adRequestAuthority) {
        this(bundle, appName, appStoreUrl, language, deviceWidth, deviceHeight,
                userAgent, ifa, dnt, appVersion, null,
                gdpr < 0 ? null : gdpr,
                gdprConsent,
                usPrivacy,
                coppa,
                adRequestAuthority);
    }

    public DeviceInfo(String bundle, String appName, String appStoreUrl, String language,
            int deviceWidth, int deviceHeight, String userAgent, String ifa,
            int dnt, String appVersion) {
        this(bundle, appName, appStoreUrl, language, deviceWidth, deviceHeight,
                userAgent, ifa, dnt, appVersion, null, null, null, null, null,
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

    public String getUserId() {
        return userId;
    }

    /** Wire value for {@code gdpr}, or null when applicability is unknown. */
    public String getGdpr() {
        return gdpr == null ? null : String.valueOf(gdpr);
    }

    public String getGdprConsent() {
        return gdprConsent;
    }

    public String getUsPrivacy() {
        return usPrivacy;
    }

    /** {@code "1"}, {@code "0"}, or null when COPPA was not set. */
    public String isCoppa() {
        if (coppa == null) {
            return null;
        }
        return coppa ? "1" : "0";
    }

    public String getAdRequestAuthority() {
        return adRequestAuthority;
    }

    public DeviceInfo withUserId(String userId) {
        return new DeviceInfo(bundle, appName, appStoreUrl, language, deviceWidth, deviceHeight,
                userAgent, ifa, dnt, appVersion, userId, gdpr, gdprConsent, usPrivacy, coppa,
                adRequestAuthority);
    }

    private static String normalizeUserId(String userId) {
        if (userId == null) {
            return null;
        }
        String trimmed = userId.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}