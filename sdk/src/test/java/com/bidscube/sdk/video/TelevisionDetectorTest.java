package com.bidscube.sdk.video;

import com.bidscube.sdk.models.enums.AdPosition;

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TelevisionDetectorTest {

    @After
    public void resetPolicy() {
        VideoTvPolicy.resetFullscreenPolicy();
    }

    @Test
    public void detect_nullInputs_isNotTelevision() {
        assertFalse(TelevisionDetector.detect(false, false, false, false, null, null));
    }

    @Test
    public void detect_featureFlags_areTelevision() {
        assertTrue(TelevisionDetector.detect(true, false, false, false, "Google", "Pixel"));
        assertTrue(TelevisionDetector.detect(false, true, false, false, null, null));
        assertTrue(TelevisionDetector.detect(false, false, true, false, null, null));
        assertTrue(TelevisionDetector.detect(false, false, false, true, "Google", "Pixel"));
    }

    @Test
    public void detect_amazonAftModel_isTelevisionHeuristic() {
        assertTrue(TelevisionDetector.detect(false, false, false, false, "Amazon", "AFTMM"));
        assertTrue(TelevisionDetector.detect(false, false, false, false, "amazon", "aftss"));
    }

    @Test
    public void detect_amazonPhoneTablet_isNotTelevision() {
        assertFalse(TelevisionDetector.detect(false, false, false, false, "Amazon", "KFSUWI"));
        assertFalse(TelevisionDetector.detect(false, false, false, false, "Google", "Pixel 8"));
        assertFalse(TelevisionDetector.detect(false, false, false, false, "samsung", "SM-G991B"));
    }

    @Test
    public void auto_phoneHeaderIsWindowed_fullScreenAndUnknownAreFullscreen() {
        assertFalse(VideoTvPolicy.shouldPresentFullscreen(null, AdPosition.HEADER));
        assertFalse(VideoTvPolicy.shouldPresentFullscreen(null, AdPosition.FOOTER));
        assertFalse(VideoTvPolicy.shouldPresentFullscreen(null, AdPosition.SIDEBAR));
        assertTrue(VideoTvPolicy.shouldPresentFullscreen(null, AdPosition.FULL_SCREEN));
        assertTrue(VideoTvPolicy.shouldPresentFullscreen(null, AdPosition.UNKNOWN));
        assertTrue(VideoTvPolicy.shouldPresentFullscreen(null, null));
    }

    @Test
    public void forcePoliciesOverrideAuto() {
        VideoTvPolicy.setFullscreenPolicy(VideoTvPolicy.FullscreenPolicy.FORCE_FULLSCREEN);
        assertTrue(VideoTvPolicy.shouldPresentFullscreen(null, AdPosition.HEADER));
        VideoTvPolicy.setFullscreenPolicy(VideoTvPolicy.FullscreenPolicy.FORCE_WINDOWED);
        assertFalse(VideoTvPolicy.shouldPresentFullscreen(null, AdPosition.FULL_SCREEN));
        VideoTvPolicy.resetFullscreenPolicy();
        assertTrue(VideoTvPolicy.getFullscreenPolicy() == VideoTvPolicy.FullscreenPolicy.AUTO);
    }
}
