package com.bidscube.sdk.consent;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import com.google.android.ump.ConsentDebugSettings;
import com.google.android.ump.ConsentForm;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.FormError;
import com.google.android.ump.UserMessagingPlatform;

import java.util.concurrent.atomic.AtomicBoolean;

import com.bidscube.sdk.privacy.CmpSnapshot;
import com.bidscube.sdk.privacy.CmpSnapshots;
import com.bidscube.sdk.privacy.SharedPreferencesCmpStore;
import com.bidscube.sdk.utils.SDKLogger;

/**
 * Manages user consent for GDPR and CCPA compliance using Google's User
 * Messaging Platform (UMP)
 * This class handles consent collection, storage, and retrieval for privacy
 * compliance
 */
public class ConsentManager {

    private static final String TAG = "ConsentManager";

    private final Context context;
    private ConsentInformation consentInformationField;
    private SharedPreferences sharedPreferencesField;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener;
    private Runnable changeListener;
    private boolean mockActive;
    private CmpSnapshot mockSnapshot = CmpSnapshot.empty();

    private ConsentForm consentForm;
    private final AtomicBoolean isConsentFormAvailable = new AtomicBoolean(false);
    private volatile boolean debugConsentGeography;

    public ConsentManager(Context context) {
        this.context = context.getApplicationContext();
        this.preferenceListener = (prefs, key) -> {
            if (key == null || isWatchedKey(key)) {
                notifyChanged();
            }
        };
        sharedPreferences().registerOnSharedPreferenceChangeListener(preferenceListener);
    }

    /** Default CMP file used by AndroidX Preference / UMP IAB keys. */
    public static String defaultPreferencesName(String packageName) {
        return packageName + "_preferences";
    }

    private synchronized ConsentInformation consentInformation() {
        if (consentInformationField == null) {
            consentInformationField = UserMessagingPlatform.getConsentInformation(context);
        }
        return consentInformationField;
    }

    private synchronized SharedPreferences sharedPreferences() {
        if (sharedPreferencesField == null) {
            sharedPreferencesField = context.getSharedPreferences(
                    defaultPreferencesName(context.getPackageName()),
                    Context.MODE_PRIVATE);
        }
        return sharedPreferencesField;
    }

    public void setChangeListener(Runnable changeListener) {
        this.changeListener = changeListener;
    }

    public void unregisterPreferenceListener() {
        SharedPreferences preferences = sharedPreferencesField;
        if (preferences != null && preferenceListener != null) {
            preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener);
        }
        changeListener = null;
    }

    private void notifyChanged() {
        Runnable listener = changeListener;
        if (listener != null) {
            listener.run();
        }
    }

    private static boolean isWatchedKey(String key) {
        return CmpSnapshots.IABTCF_TC_STRING.equals(key)
                || CmpSnapshots.IABTCF_GDPR_APPLIES.equals(key)
                || CmpSnapshots.IABTCF_ADDTL_CONSENT.equals(key)
                || CmpSnapshots.IABGPP_HDR_GPP_STRING.equals(key)
                || CmpSnapshots.IAB_US_PRIVACY.equals(key);
    }

    /** Live CMP snapshot, or the in-memory mock when a test explicitly activated it. */
    public synchronized CmpSnapshot currentSnapshot() {
        if (mockActive) {
            return mockSnapshot;
        }
        return CmpSnapshots.read(new SharedPreferencesCmpStore(sharedPreferences()));
    }

    /**
     * Check if consent form is available
     *
     * @return true if consent form is available, false otherwise
     */
    public boolean isConsentFormAvailable() {
        return isConsentFormAvailable.get();
    }

    /**
     * Check if user is in EEA or UK (GDPR applies)
     *
     * @return true if GDPR applies, false otherwise
     */
    public boolean isGdprApplicable() {
        return consentInformation().getConsentStatus() == ConsentInformation.ConsentStatus.REQUIRED ||
                consentInformation().getConsentStatus() == ConsentInformation.ConsentStatus.OBTAINED;
    }

    /**
     * Check if user is in California (CCPA applies)
     *
     * @return true if CCPA applies, false otherwise
     */
    public boolean isCcpaApplicable() {

        String language = context.getResources().getConfiguration().locale.getCountry();
        return "US".equals(language) || "CA".equals(language);
    }

    /**
     * Request consent information update
     *
     * @param activity Current activity
     * @param callback Callback for consent information update
     */
    public void requestConsentInfoUpdate(Activity activity, ConsentInfoUpdateCallback callback) {

        ConsentRequestParameters.Builder paramsBuilder = new ConsentRequestParameters.Builder()
                .setTagForUnderAgeOfConsent(false);
        if (debugConsentGeography) {
            ConsentDebugSettings.Builder debugBuilder = new ConsentDebugSettings.Builder(context)
                    .setDebugGeography(ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_EEA);
            String androidId = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ANDROID_ID);
            if (androidId != null && !androidId.isEmpty()) {
                debugBuilder.addTestDeviceHashedId(androidId);
            }
            paramsBuilder.setConsentDebugSettings(debugBuilder.build());
            SDKLogger.d(TAG, "UMP debug geography enabled; test-device id present=" + (androidId != null && !androidId.isEmpty()));
        }
        ConsentRequestParameters params = paramsBuilder.build();

        consentInformation().requestConsentInfoUpdate(
                activity,
                params,
                () -> {
                    SDKLogger.d(TAG, "Consent info updated successfully");
                    isConsentFormAvailable.set(consentInformation().isConsentFormAvailable());
                    callback.onConsentInfoUpdated();
                },
                requestConsentError -> {
                    SDKLogger.e(TAG, "Failed to update consent info: " + requestConsentError.getMessage());
                });
    }

    /**
     * Load and show consent form
     *
     * @param activity Current activity
     * @param callback Callback for consent form events
     */
    public void loadAndShowConsentForm(Activity activity, ConsentFormCallback callback) {
        loadAndShowConsentForm(activity, callback, null);
    }

    public void loadAndShowConsentForm(Activity activity, ConsentFormCallback callback, Runnable onDismissed) {
        if (!isConsentFormAvailable.get()) {
            SDKLogger.w(TAG, "Consent form not available");
            if (callback != null) {
                callback.onConsentFormError(new FormError(1, "Consent form not available"));
            }
            return;
        }

        UserMessagingPlatform.loadConsentForm(
                context,
                loadedForm -> {
                    this.consentForm = loadedForm;
                    loadedForm.show(activity, dismissError -> {
                        notifyChanged();
                        if (onDismissed != null) {
                            onDismissed.run();
                        }
                        if (dismissError != null && callback != null) {
                            callback.onConsentFormError(dismissError);
                        }
                    });
                },
                loadError -> {
                    SDKLogger.e(TAG, "Failed to load consent form");
                    if (callback != null) {
                        callback.onConsentFormError(new FormError(1, "Failed to load consent form"));
                    }
                });
    }

    public void setDebugConsentGeography(boolean enabled) {
        this.debugConsentGeography = enabled;
    }

    /**
     * Get GDPR consent string
     *
     * @return GDPR consent string or empty string if not available
     */
    public String getGdprConsentString() {
        String value = currentSnapshot().tcString;
        return value != null ? value : "";
    }

    /**
     * Get GDPR applies flag
     *
     * @return 1 if GDPR applies, 0 if not, -1 if unknown
     */
    public int getGdprApplies() {
        Integer value = currentSnapshot().gdprApplies;
        return value != null ? value : -1;
    }

    /**
     * Get additional consent string
     *
     * @return Additional consent string or empty string if not available
     */
    public String getAdditionalConsent() {
        String value = currentSnapshot().additionalConsent;
        return value != null ? value : "";
    }

    /**
     * Get GPP string
     *
     * @return GPP string or empty string if not available
     */
    public String getGppString() {
        String value = currentSnapshot().gppString;
        return value != null ? value : "";
    }

    /**
     * Get US Privacy string (CCPA)
     *
     * @return US Privacy string or default value if not available
     */
    public String getUsPrivacyString() {
        String value = currentSnapshot().usPrivacy;
        return value != null ? value : "";
    }

    public boolean isConsentRequired() {
        try {
            return consentInformation().getConsentStatus() == ConsentInformation.ConsentStatus.REQUIRED;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * @return true when the user has obtained consent via UMP or stored IAB consent strings
     */
    public boolean hasAdsConsent() {
        try {
            if (consentInformation().getConsentStatus() == ConsentInformation.ConsentStatus.OBTAINED) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        String tcString = getGdprConsentString();
        return tcString != null && !tcString.isEmpty();
    }

  public boolean hasAnalyticsConsent() {
        return hasAdsConsent();
    }

    /**
     * Reset consent information (for testing purposes)
     */
    public void resetConsent() {
        try {
            consentInformation().reset();
        } catch (Throwable ignored) {
            SDKLogger.w(TAG, "UMP consent reset failed");
        }
        synchronized (this) {
            mockActive = false;
            mockSnapshot = CmpSnapshot.empty();
        }
        isConsentFormAvailable.set(false);
        notifyChanged();
        SDKLogger.d(TAG, "Consent mock cleared; CMP preferences were not rewritten");
    }

    /**
     * Set mock consent data for testing purposes
     * This is useful for testing Polish region scenarios
     */
    public void setMockConsentData(boolean gdprApplies, String gdprConsent, String additionalConsent, String gppString,
            String usPrivacy) {
        synchronized (this) {
            mockActive = true;
            mockSnapshot = new CmpSnapshot(
                    gdprApplies ? 1 : 0,
                    blankToNull(gdprConsent),
                    blankToNull(additionalConsent),
                    blankToNull(gppString),
                    blankToNull(usPrivacy));
        }
        notifyChanged();
        SDKLogger.d(TAG, "In-memory mock consent enabled; CMP storage was not modified");
    }

    private static String blankToNull(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value;
    }

    /**
     * Set Polish region test consent data
     */
    public void setPolishTestConsentData(String testCase) {
        switch (testCase) {
            case "no_consent":
                setMockConsentData(true, "", "", "", "");
                break;
            case "full_consent":
                setMockConsentData(true, "CP1XxR7P1XxR7ABABBENBwCgAAAAAAAAAAYgAAAAAAAA", "", "", "");
                break;
            case "partial_consent":
                setMockConsentData(true, "CP1XxR7P1XxR7ABABBENBwCgAAAAAAAAAAYgAAAAAAAA", "", "", "");
                break;
            case "consent_withdrawn":
                setMockConsentData(true, "", "", "", "");
                break;
            default:
                SDKLogger.w(TAG, "Unknown test case: " + testCase);
        }
    }

    /**
     * Callback for consent information updates
     */
    public interface ConsentInfoUpdateCallback {
        void onConsentInfoUpdated();
    }

    /**
     * Callback for consent form events
     */
    public interface ConsentFormCallback {
        void onConsentFormError(FormError formError);
    }

    /**
     * Get a summary of current consent status for debugging
     *
     * @return String representation of consent status
     */
    public String getConsentSummary() {
        CmpSnapshot snapshot = currentSnapshot();
        StringBuilder summary = new StringBuilder();
        summary.append("gdpr=").append(snapshot.gdprApplies == null ? "unknown" : snapshot.gdprApplies).append('\n');
        summary.append("tcString=").append(snapshot.tcString == null ? "absent" : "present").append('\n');
        summary.append("additionalConsent=").append(snapshot.additionalConsent == null ? "absent" : "present").append('\n');
        summary.append("gpp=").append(snapshot.gppString == null ? "absent" : "present").append('\n');
        summary.append("usPrivacy=").append(snapshot.usPrivacy == null ? "absent" : "present").append('\n');
        summary.append("formAvailable=").append(isConsentFormAvailable.get());
        return summary.toString();
    }
}
