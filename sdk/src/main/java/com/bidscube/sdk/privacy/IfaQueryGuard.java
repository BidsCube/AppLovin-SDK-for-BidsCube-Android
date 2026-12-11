package com.bidscube.sdk.privacy;

/**
 * Rewrites privacy query fields on a queued URL from the latest resolved {@link PrivacyState}
 * before the HTTP stack opens the connection.
 * Manual SDKConfig values are already applied inside that state, so they are not replaced by CMP.
 * A stale {@code ifa} is kept only when the privacy fields are unchanged and AAID is still ALLOWED.
 */
public final class IfaQueryGuard {

    private IfaQueryGuard() {
    }

    public static String stripIfNotAllowed(String url, PrivacyState state) {
        return apply(url, state);
    }

    public static String apply(String url, PrivacyState state) {
        if (url == null) {
            return null;
        }
        int queryStart = url.indexOf('?');
        if (queryStart < 0 || state == null) {
            return state == null ? removeQueryParameter(url, "ifa") : url;
        }
        String base = url.substring(0, queryStart);
        String query = url.substring(queryStart + 1);
        String fragment = "";
        int hash = query.indexOf('#');
        if (hash >= 0) {
            fragment = query.substring(hash);
            query = query.substring(0, hash);
        }
        StringBuilder others = new StringBuilder();
        String oldIfaRaw = null;
        boolean hadCcpa = false;
        String oldGdpr = null;
        String oldConsent = null;
        String oldUs = null;
        String oldCoppa = null;
        boolean sawGdpr = false;
        boolean sawConsent = false;
        boolean sawUs = false;
        boolean sawCoppa = false;
        int start = 0;
        while (start <= query.length()) {
            int amp = query.indexOf('&', start);
            int end = amp < 0 ? query.length() : amp;
            String part = query.substring(start, end);
            if (!part.isEmpty()) {
                String name = parameterName(part);
                if (isPrivacyKey(name)) {
                    String value = parameterValue(part);
                    if ("ifa".equals(name)) {
                        oldIfaRaw = part;
                    } else if ("ccpa".equals(name)) {
                        hadCcpa = true;
                    } else if ("gdpr".equals(name)) {
                        sawGdpr = true;
                        oldGdpr = value;
                    } else if ("gdpr_consent".equals(name)) {
                        sawConsent = true;
                        oldConsent = value;
                    } else if ("us_privacy".equals(name)) {
                        sawUs = true;
                        oldUs = value;
                    } else if ("coppa".equals(name)) {
                        sawCoppa = true;
                        oldCoppa = value;
                    }
                } else {
                    if (others.length() > 0) {
                        others.append('&');
                    }
                    others.append(part);
                }
            }
            if (amp < 0) {
                break;
            }
            start = amp + 1;
        }
        boolean changed = privacyChanged(sawGdpr, oldGdpr, sawConsent, oldConsent, sawUs, oldUs, sawCoppa, oldCoppa, state);
        boolean allowIfa = !changed
                && AdvertisingIdPolicy.decide(state).outcome == AdvertisingIdDecision.Outcome.ALLOWED
                && oldIfaRaw != null;
        StringBuilder rebuilt = new StringBuilder(others);
        appendPrivacy(rebuilt, state, hadCcpa, allowIfa ? parameterValue(oldIfaRaw) : null);
        if (rebuilt.length() == 0) {
            return base + fragment;
        }
        return base + '?' + rebuilt + fragment;
    }

    private static boolean privacyChanged(boolean sawGdpr, String oldGdpr, boolean sawConsent, String oldConsent,
                                          boolean sawUs, String oldUs, boolean sawCoppa, String oldCoppa,
                                          PrivacyState state) {
        String gdpr = state.gdpr == null ? null : String.valueOf(state.gdpr);
        String consent = blankToNull(state.tcString);
        String us = blankToNull(state.usPrivacy);
        String coppa = state.coppa == null ? null : (state.coppa ? "1" : "0");
        return !same(sawGdpr, oldGdpr, gdpr)
                || !same(sawConsent, oldConsent, consent)
                || !same(sawUs, oldUs, us)
                || !same(sawCoppa, oldCoppa, coppa);
    }

    private static boolean same(boolean saw, String oldValue, String desired) {
        if (desired == null) {
            return !saw || oldValue == null || oldValue.isEmpty();
        }
        return saw && desired.equals(oldValue);
    }

    private static void appendPrivacy(StringBuilder query, PrivacyState state, boolean includeCcpa, String ifaPlain) {
        if (ifaPlain != null && !ifaPlain.isEmpty()) {
            append(query, "ifa", ifaPlain);
            append(query, "dnt", "0");
        } else {
            append(query, "dnt", "1");
        }
        if (state.gdpr != null) {
            append(query, "gdpr", String.valueOf(state.gdpr));
        }
        String consent = blankToNull(state.tcString);
        if (consent != null) {
            append(query, "gdpr_consent", consent);
        }
        String us = blankToNull(state.usPrivacy);
        if (us != null) {
            append(query, "us_privacy", us);
            if (includeCcpa) {
                append(query, "ccpa", us);
            }
        }
        if (state.coppa != null) {
            append(query, "coppa", state.coppa ? "1" : "0");
        }
    }

    private static void append(StringBuilder query, String name, String plainValue) {
        if (query.length() > 0) {
            query.append('&');
        }
        query.append(QueryCodec.encode(name)).append('=').append(QueryCodec.encode(plainValue));
    }

    private static String blankToNull(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value;
    }

    private static boolean isPrivacyKey(String name) {
        return "ifa".equals(name) || "dnt".equals(name) || "gdpr".equals(name)
                || "gdpr_consent".equals(name) || "us_privacy".equals(name)
                || "ccpa".equals(name) || "coppa".equals(name);
    }

    private static String parameterName(String part) {
        int eq = part.indexOf('=');
        String rawName = eq < 0 ? part : part.substring(0, eq);
        String decoded = QueryCodec.decode(rawName);
        return decoded != null ? decoded : rawName;
    }

    private static String parameterValue(String part) {
        int eq = part.indexOf('=');
        if (eq < 0 || eq == part.length() - 1) {
            return "";
        }
        String decoded = QueryCodec.decode(part.substring(eq + 1));
        return decoded != null ? decoded : "";
    }

    static String removeQueryParameter(String url, String name) {
        int queryStart = url.indexOf('?');
        if (queryStart < 0) {
            return url;
        }
        String base = url.substring(0, queryStart);
        String query = url.substring(queryStart + 1);
        String fragment = "";
        int hash = query.indexOf('#');
        if (hash >= 0) {
            fragment = query.substring(hash);
            query = query.substring(0, hash);
        }
        StringBuilder kept = new StringBuilder();
        int start = 0;
        while (start <= query.length()) {
            int amp = query.indexOf('&', start);
            int end = amp < 0 ? query.length() : amp;
            String part = query.substring(start, end);
            if (!part.isEmpty() && !parameterNameIs(part, name)) {
                if (kept.length() > 0) {
                    kept.append('&');
                }
                kept.append(part);
            }
            if (amp < 0) {
                break;
            }
            start = amp + 1;
        }
        if (kept.length() == 0) {
            return base + fragment;
        }
        return base + '?' + kept + fragment;
    }

    private static boolean parameterNameIs(String part, String name) {
        int eq = part.indexOf('=');
        String rawName = eq < 0 ? part : part.substring(0, eq);
        return name.equals(rawName) || name.equals(QueryCodec.decode(rawName));
    }
}
