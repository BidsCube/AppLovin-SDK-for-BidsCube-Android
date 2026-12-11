package com.bidscube.sdk.network;

import com.bidscube.sdk.models.DeviceInfo;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class VideoAdUrlBuilderConsentTest {

    @Test
    public void build_omitsUnknownGdprAndEmptyConsent() {
        String url = new VideoAdUrlBuilder("22663", device(-1, "")).build().toString();
        assertFalse(url.contains("gdpr="));
        assertFalse(url.contains("gdpr_consent="));
        assertTrue(url.contains("id=22663"));
    }

    @Test
    public void build_sendsExplicitAppliesAndConsent() {
        String url = new VideoAdUrlBuilder("22662", device(1, "CPtest")).build().toString();
        assertTrue(url.contains("gdpr=1"));
        assertTrue(url.contains("gdpr_consent=CPtest"));
    }

    @Test
    public void build_doesNotTreatDenialAsMissing() {
        String url = new VideoAdUrlBuilder("22662", device(1, "")).build().toString();
        assertTrue(url.contains("gdpr=1"));
        assertFalse(url.contains("gdpr_consent="));
    }

    private static DeviceInfo device(int gdpr, String consent) {
        Integer gdprParam = gdpr < 0 ? null : gdpr;
        return new DeviceInfo(
                "com.publisher.game",
                "Test Game",
                "https://play.google.com/store/apps/details?id=com.publisher.game",
                "en",
                1920,
                1080,
                "Mozilla/5.0 test",
                "test-ifa",
                0,
                "1.0.0",
                null,
                gdprParam,
                consent,
                "",
                false,
                DeviceInfo.DEFAULT_AD_REQUEST_AUTHORITY);
    }
}
