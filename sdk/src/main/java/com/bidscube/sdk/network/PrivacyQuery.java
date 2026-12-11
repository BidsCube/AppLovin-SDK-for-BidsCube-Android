package com.bidscube.sdk.network;

import android.net.Uri;

import com.bidscube.sdk.models.DeviceInfo;
import com.bidscube.sdk.privacy.QueryCodec;

/**
 * Writes the privacy query fields the SDK already uses on native requests.
 * Unknown values are omitted. Blocked AAID is omitted rather than sent as an empty or placeholder id.
 */
public final class PrivacyQuery {

    public interface Writer {
        void put(String name, String value);
    }

    private PrivacyQuery() {
    }

    /**
     * Appends privacy parameters using {@link QueryCodec} so the builder stub's
     * {@code appendQueryParameter} cannot turn a literal {@code +} into a space.
     */
    public static Uri appendTo(Uri.Builder builder, DeviceInfo deviceInfo, boolean includeCcpaAlias) {
        String privacy = encodedQuery(deviceInfo, includeCcpaAlias);
        Uri built = builder.build();
        if (privacy == null || privacy.isEmpty()) {
            return built;
        }
        String existing = built.getEncodedQuery();
        String merged = existing == null || existing.isEmpty() ? privacy : existing + "&" + privacy;
        return built.buildUpon().encodedQuery(merged).build();
    }

    public static String encodedQuery(DeviceInfo deviceInfo, boolean includeCcpaAlias) {
        StringBuilder query = new StringBuilder();
        appendEncoded((name, encodedValue) -> {
            if (query.length() > 0) {
                query.append('&');
            }
            query.append(QueryCodec.encode(name)).append('=').append(encodedValue);
        }, deviceInfo, includeCcpaAlias);
        return query.toString();
    }

    /** Percent-encodes values so a literal {@code +} stays {@code %2B} on the wire. */
    public static void appendEncoded(Writer writer, DeviceInfo deviceInfo, boolean includeCcpaAlias) {
        if (writer == null) {
            return;
        }
        append((name, value) -> writer.put(name, QueryCodec.encode(value)), deviceInfo, includeCcpaAlias);
    }

    public static void append(Writer writer, DeviceInfo deviceInfo, boolean includeCcpaAlias) {
        if (writer == null || deviceInfo == null) {
            return;
        }
        String ifa = deviceInfo.getIfa();
        if (ifa != null && !ifa.trim().isEmpty()) {
            writer.put("ifa", ifa);
        }
        writer.put("dnt", String.valueOf(deviceInfo.getDnt()));
        String gdpr = deviceInfo.getGdpr();
        if (gdpr != null) {
            writer.put("gdpr", gdpr);
        }
        String consent = deviceInfo.getGdprConsent();
        if (consent != null && !consent.isEmpty()) {
            writer.put("gdpr_consent", consent);
        }
        String usPrivacy = deviceInfo.getUsPrivacy();
        if (usPrivacy != null && !usPrivacy.isEmpty()) {
            writer.put("us_privacy", usPrivacy);
            if (includeCcpaAlias) {
                writer.put("ccpa", usPrivacy);
            }
        }
        String coppa = deviceInfo.isCoppa();
        if (coppa != null) {
            writer.put("coppa", coppa);
        }
    }
}
