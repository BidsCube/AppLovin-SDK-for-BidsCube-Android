package com.bidscube.sdk.utils;

import java.net.URL;
import java.net.URLDecoder;
import java.util.Locale;

/**
 * Diagnostic formatting that never prints advertising ids, consent strings, or publisher user ids.
 */
public final class LogRedactor {

    private LogRedactor() {
    }

    public static String formatUrl(String prefix, String urlString) {
        String label = prefix != null ? prefix : "request";
        if (urlString == null || urlString.isEmpty()) {
            return label + " [url omitted]";
        }
        try {
            URL url = new URL(urlString);
            String query = url.getQuery();
            StringBuilder formatted = new StringBuilder();
            formatted.append(label).append('\n');
            formatted.append("Base URL: ").append(url.getProtocol()).append("://")
                    .append(url.getHost()).append(url.getPath());
            if (query == null || query.isEmpty()) {
                return formatted.toString();
            }
            formatted.append("\nParameters:");
            String[] params = query.split("&");
            for (String param : params) {
                String[] keyValue = param.split("=", 2);
                if (keyValue.length != 2) {
                    continue;
                }
                String key = decode(keyValue[0]);
                String value = decode(keyValue[1]);
                formatted.append("\n  ").append(key).append(" = ").append(displayValue(key, value));
            }
            return formatted.toString();
        } catch (Exception ignored) {
            return label + " [url omitted: unparsed]";
        }
    }

    static String displayValue(String key, String value) {
        if (value == null || value.isEmpty()) {
            return "absent";
        }
        if (isSensitiveKey(key)) {
            return "present";
        }
        return value;
    }

    static boolean isSensitiveKey(String key) {
        if (key == null) {
            return false;
        }
        String normalized = key.toLowerCase(Locale.US);
        return normalized.equals("ifa")
                || normalized.equals("advertising_id")
                || normalized.equals("advertisingid")
                || normalized.equals("user_id")
                || normalized.equals("userid")
                || normalized.equals("gdpr_consent")
                || normalized.equals("gdprconsent")
                || normalized.equals("us_privacy")
                || normalized.equals("ccpa")
                || normalized.equals("gpp")
                || normalized.equals("gpp_string")
                || normalized.equals("addtl_consent")
                || normalized.contains("tcstring")
                || normalized.contains("iabtcf")
                || normalized.contains("iabgpp");
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, "UTF-8");
        } catch (Exception ignored) {
            return value;
        }
    }
}
