package com.bidscube.sdk.stats;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SdkStatsReporterRedactionTest {

    @Test
    public void detailRedactsSensitiveQueryMarkers() {
        String raw = "HTTP failed https://ssp.example/sdk?ifa=MARKER_AAID&user_id=u1&gdpr_consent=CPxx";
        String redacted = SdkStatsReporter.redactDetail(raw);
        assertFalse(redacted.contains("MARKER_AAID"));
        assertFalse(redacted.contains("u1"));
        assertFalse(redacted.contains("CPxx"));
        assertTrue(redacted.contains("ifa=[redacted]"));
    }
}