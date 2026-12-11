package com.bidscube.sdk.privacy;

import com.bidscube.sdk.models.AdInfo;

import java.util.function.Supplier;

/**
 * Fetches an advertising id only after an ALLOWED decision, then checks privacy again
 * so a revocation during the blocking call cannot be published.
 */
public final class AdvertisingIdFetcher {

    public interface Source {
        AdInfo fetch() throws Exception;
    }

    public static final class Result {
        public final String ifa;
        public final int dnt;
        public final AdvertisingIdDecision decision;

        public Result(String ifa, int dnt, AdvertisingIdDecision decision) {
            this.ifa = ifa;
            this.dnt = dnt;
            this.decision = decision;
        }
    }

    private AdvertisingIdFetcher() {
    }

    public static Result fetch(PrivacyState initial, Supplier<PrivacyState> latest, Source source) {
        AdvertisingIdDecision before = AdvertisingIdPolicy.decide(initial);
        if (before.outcome != AdvertisingIdDecision.Outcome.ALLOWED) {
            return blocked(before);
        }
        AdInfo info;
        try {
            info = source != null ? source.fetch() : null;
        } catch (Exception ignored) {
            return blocked(AdvertisingIdDecision.denied(AdvertisingIdDecision.Reason.CLIENT_ERROR));
        }
        PrivacyState now = latest != null ? latest.get() : initial;
        AdvertisingIdDecision after = AdvertisingIdPolicy.decide(now);
        if (after.outcome != AdvertisingIdDecision.Outcome.ALLOWED) {
            return blocked(after);
        }
        if (info == null || info.isLimitAdTracking() || isUnusableId(info.getAdId())) {
            AdvertisingIdDecision.Reason reason = info != null && info.isLimitAdTracking()
                    ? AdvertisingIdDecision.Reason.LIMIT_AD_TRACKING
                    : AdvertisingIdDecision.Reason.EMPTY_ID;
            return blocked(AdvertisingIdDecision.denied(reason));
        }
        return new Result(info.getAdId(), 0, after);
    }

    private static Result blocked(AdvertisingIdDecision decision) {
        return new Result(null, 1, decision);
    }

    static boolean isUnusableId(String id) {
        if (id == null) {
            return true;
        }
        String trimmed = id.trim();
        if (trimmed.isEmpty()) {
            return true;
        }
        return "00000000-0000-0000-0000-000000000000".equalsIgnoreCase(trimmed);
    }
}
