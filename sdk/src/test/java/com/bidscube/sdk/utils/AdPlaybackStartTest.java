package com.bidscube.sdk.utils;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AdPlaybackStartTest {

    @Test
    public void thrownStart_producesNoTrackingUrls() {
        AtomicInteger calls = new AtomicInteger();
        List<String> impressions = Arrays.asList("https://track.example/impression");

        AdPlaybackStart.Result result = AdPlaybackStart.attempt(() -> {
            calls.incrementAndGet();
            throw new IllegalStateException("start failed");
        }, impressions);

        assertEquals(1, calls.get());
        assertFalse(result.started);
        assertTrue(result.impressionUrls.isEmpty());
        assertFalse(AdPlaybackStart.countsAsPresented(result, true, true));
    }

    @Test
    public void returnedStart_withoutRenderedFrameOrPosition_isNotPresented() {
        AdPlaybackStart.Result result = AdPlaybackStart.attempt(() -> {
        }, Collections.singletonList("https://track.example/impression"));

        assertTrue(result.started);
        assertEquals(Collections.singletonList("https://track.example/impression"), result.impressionUrls);
        assertFalse(AdPlaybackStart.countsAsPresented(result, false, false));
    }

    @Test
    public void renderedFrameOrAdvancedPosition_countsThePreparedUrls() {
        AdPlaybackStart.Result result = AdPlaybackStart.attempt(() -> {
        }, Collections.singletonList("https://track.example/impression"));

        assertTrue(AdPlaybackStart.countsAsPresented(result, true, false));
        assertTrue(AdPlaybackStart.countsAsPresented(result, false, true));
    }
}
