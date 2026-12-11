package com.applovin.mediation.adapters;

import android.os.Bundle;

import androidx.annotation.Nullable;

import com.applovin.mediation.adapter.parameters.MaxAdapterParameters;
import com.bidscube.sdk.BidscubeSDK;
import com.bidscube.sdk.config.SDKConfig;

/**
 * Maps AppLovin MAX privacy signals into {@link SDKConfig} without freezing CMP strings.
 * <p>
 * MAX custom networks may return {@code null} for {@link MaxAdapterParameters#hasUserConsent()} and
 * {@link MaxAdapterParameters#isDoNotSell()} — treat null as unknown (no AAID), not as consent.
 * A prior explicit denial ({@code false} / {@code doNotSell=true}) is preserved when MAX omits the flag.
 */
final class BidscubeMaxPrivacy {

    private BidscubeMaxPrivacy() {
    }

    static boolean isAgeRestricted(@Nullable MaxAdapterParameters parameters) {
        if (parameters == null) {
            return false;
        }
        Boolean restricted = parameters.isAgeRestrictedUser();
        return restricted != null && restricted;
    }

    /**
     * @return updated config applied to the SDK, or null when Bidscube is not initialized yet
     */
    @Nullable
    static SDKConfig applyToSdk(@Nullable MaxAdapterParameters parameters) {
        return applyToSdk(parameters, true);
    }

  /**
     * @param allowConsentGrant when false (e.g. show), do not upgrade {@code false} denial to {@code true}
     */
    @Nullable
    static SDKConfig applyToSdk(@Nullable MaxAdapterParameters parameters, boolean allowConsentGrant) {
        if (parameters == null || !BidscubeSDK.isInitialized()) {
            return null;
        }
        SDKConfig current = BidscubeSDK.getRuntimeConfig();
        if (current == null) {
            return null;
        }
        SDKConfig.Builder builder = current.toBuilder();
        mergeHasUserConsent(builder, current.getHasUserConsent(), parameters.hasUserConsent(),
                allowConsentGrant);
        mergeDoNotSell(builder, current.getDoNotSell(), parameters.isDoNotSell(), allowConsentGrant);
        if (isAgeRestricted(parameters)) {
            builder.coppa(true);
        }
        builder.enableLogging(resolveLogging(parameters));
        SDKConfig merged = builder.build();
        BidscubeSDK.updateRuntimeConfig(merged);
        return merged;
    }

    static void mergeIntoBuilder(SDKConfig.Builder builder, @Nullable SDKConfig previous,
            @Nullable MaxAdapterParameters parameters) {
        if (builder == null || parameters == null) {
            return;
        }
        mergeHasUserConsent(builder, previous != null ? previous.getHasUserConsent() : null,
                parameters.hasUserConsent(), true);
        mergeDoNotSell(builder, previous != null ? previous.getDoNotSell() : null, parameters.isDoNotSell(), true);
        if (isAgeRestricted(parameters)) {
            builder.coppa(true);
        }
        builder.enableLogging(resolveLogging(parameters));
    }

    static boolean resolveLogging(MaxAdapterParameters parameters) {
        if (parameters == null) {
            return false;
        }
        if (parameters.isTesting()) {
            return true;
        }
        Bundle server = parameters.getServerParameters();
        if (server == null) {
            return false;
        }
        String flag = server.getString("enable_logging");
        if (flag == null || flag.isEmpty()) {
            flag = server.getString("enableLogging");
        }
        if (flag == null) {
            return false;
        }
        String normalized = flag.trim().toLowerCase();
        return "1".equals(normalized) || "true".equals(normalized) || "yes".equals(normalized);
    }

    private static void mergeHasUserConsent(SDKConfig.Builder builder, Boolean previous, Boolean maxValue,
            boolean allowConsentGrant) {
        if (maxValue != null) {
            if (Boolean.TRUE.equals(maxValue) && Boolean.FALSE.equals(previous) && !allowConsentGrant) {
                builder.hasUserConsent(false);
                return;
            }
            builder.hasUserConsent(maxValue);
            return;
        }
        if (Boolean.FALSE.equals(previous)) {
            builder.hasUserConsent(false);
        } else {
            builder.hasUserConsent(null);
        }
    }

    private static void mergeDoNotSell(SDKConfig.Builder builder, Boolean previous, Boolean maxValue,
            boolean allowConsentGrant) {
        if (maxValue != null) {
            if (Boolean.FALSE.equals(maxValue) && Boolean.TRUE.equals(previous) && !allowConsentGrant) {
                builder.doNotSell(true);
                return;
            }
            builder.doNotSell(maxValue);
            return;
        }
        if (Boolean.TRUE.equals(previous)) {
            builder.doNotSell(true);
        } else {
            builder.doNotSell(null);
        }
    }
}