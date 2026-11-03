package com.bidscube.sdk.utils;

import org.junit.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AdImpressionPlanTest {

    private static final String TWO_ADS = ""
            + "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<VAST version=\"3.0\">"
            + "<Ad id=\"first\"><InLine>"
            + "<Impression><![CDATA[https://track.example/first]]></Impression>"
            + "<Error>https://track.example/first-error</Error>"
            + "<Creatives><Creative><Linear>"
            + "<TrackingEvents><Tracking event=\"start\"><![CDATA[https://track.example/first-start]]></Tracking></TrackingEvents>"
            + "<MediaFiles><MediaFile><![CDATA[https://cdn.example/first.mp4]]></MediaFile></MediaFiles>"
            + "</Linear></Creative></Creatives>"
            + "</InLine></Ad>"
            + "<Ad id=\"second\"><InLine>"
            + "<Impression><![CDATA[https://track.example/second]]></Impression>"
            + "<Error>https://track.example/second-error</Error>"
            + "<Creatives><Creative><Linear>"
            + "<TrackingEvents><Tracking event=\"start\"><![CDATA[https://track.example/second-start]]></Tracking></TrackingEvents>"
            + "<MediaFiles><MediaFile><![CDATA[https://cdn.example/second.mp4]]></MediaFile></MediaFiles>"
            + "</Linear></Creative></Creatives>"
            + "</InLine></Ad>"
            + "</VAST>";

    @Test
    public void firstStart_doesNotReleaseSecondAd() {
        AdImpressionPlan plan = AdImpressionPlan.parse(TWO_ADS);

        List<String> first = plan.onAdStarted("first");

        assertEquals(1, first.size());
        assertEquals("https://track.example/first", first.get(0));
        assertEquals(1, plan.firedCount());
        assertFalse(first.contains("https://track.example/second"));
    }

    @Test
    public void secondStart_isSeparateFromTheFirst() {
        AdImpressionPlan plan = AdImpressionPlan.parse(TWO_ADS);

        plan.onAdStarted("first");
        List<String> second = plan.onAdStarted("second");

        assertEquals(Collections.singletonList("https://track.example/second"), second);
        assertEquals(2, plan.firedCount());
        assertTrue(plan.onAdStarted("second").isEmpty());
    }

    @Test
    public void mediaSelection_keepsOnlyThePlayedAd() {
        AdImpressionPlan.Slot played = AdImpressionPlan.parse(TWO_ADS)
                .slotForMedia("https://cdn.example/first.mp4");

        assertEquals("first", played.adId);
        assertEquals("https://track.example/first", played.impressionUrls.get(0));
        assertEquals("https://track.example/first-start", played.tracking("start").get(0));
        assertEquals("https://track.example/first-error", played.errorUrls.get(0));
        assertFalse(played.impressionUrls.contains("https://track.example/second"));
        assertFalse(played.tracking("start").contains("https://track.example/second-start"));
    }

    @Test
    public void unknownId_inMultiAd_doesNotSelectAnyAd() {
        AdImpressionPlan plan = AdImpressionPlan.parse(TWO_ADS);

        List<String> started = plan.onAdStarted("creative-that-is-not-the-ad-id");

        assertTrue(started.isEmpty());
        assertEquals(0, plan.firedCount());
    }

    @Test
    public void repeatedStart_doesNotAdvanceToTheNextAd() {
        AdImpressionPlan plan = AdImpressionPlan.parse(TWO_ADS);

        assertEquals("https://track.example/first", plan.onAdStarted("first").get(0));
        assertTrue(plan.onAdStarted("first").isEmpty());
        assertEquals(1, plan.firedCount());
        assertEquals("https://track.example/second", plan.onAdStarted("second").get(0));
    }

    @Test
    public void startOrder_followsTheReportedAd_notDocumentOrder() {
        AdImpressionPlan plan = AdImpressionPlan.parse(TWO_ADS);

        assertEquals("https://track.example/second", plan.onAdStarted("second").get(0));
        assertEquals("https://track.example/first", plan.onAdStarted("first").get(0));
    }

    @Test
    public void secondAd_neverStarted_isNotFired() {
        AdImpressionPlan plan = AdImpressionPlan.parse(TWO_ADS);

        plan.onAdStarted("first");

        assertEquals(1, plan.firedCount());
        assertEquals("second", plan.slots().get(1).adId);
    }

    @Test
    public void wrapperChain_firesCurrentAdAndItsWrapper() {
        String vast = ""
                + "<VAST version=\"3.0\">"
                + "<Ad id=\"wrap\"><Wrapper>"
                + "<Impression>https://track.example/wrap</Impression>"
                + "<VASTAdTagURI>https://ads.example/tag</VASTAdTagURI>"
                + "</Wrapper></Ad>"
                + "<Ad id=\"inline\"><InLine>"
                + "<Impression>https://track.example/inline</Impression>"
                + "<Creatives><Creative><Linear><MediaFiles>"
                + "<MediaFile>https://cdn.example/inline.mp4</MediaFile>"
                + "</MediaFiles></Linear></Creative></Creatives>"
                + "</InLine></Ad></VAST>";
        AdImpressionPlan plan = AdImpressionPlan.parse(vast);

        List<String> started = plan.onAdStarted(AdImpressionPlan.PlaybackIds.fromIma(
                "inline", "inner-creative", "wrap", new String[] {"wrap"}, new String[] {"inner-creative"}));

        assertEquals(2, started.size());
        assertTrue(started.contains("https://track.example/wrap"));
        assertTrue(started.contains("https://track.example/inline"));
        assertEquals(2, plan.firedCount());
    }

    @Test
    public void creativeIdMatchingAnotherAdId_doesNotFireThatAd() {
        String vast = ""
                + "<VAST version=\"3.0\">"
                + "<Ad id=\"A\"><InLine>"
                + "<Impression>https://track.example/A</Impression>"
                + "<Creatives><Creative id=\"B\"><Linear><MediaFiles>"
                + "<MediaFile>https://cdn.example/a.mp4</MediaFile>"
                + "</MediaFiles></Linear></Creative></Creatives>"
                + "</InLine></Ad>"
                + "<Ad id=\"B\"><InLine>"
                + "<Impression>https://track.example/B</Impression>"
                + "<Creatives><Creative><Linear><MediaFiles>"
                + "<MediaFile>https://cdn.example/b.mp4</MediaFile>"
                + "</MediaFiles></Linear></Creative></Creatives>"
                + "</InLine></Ad></VAST>";
        AdImpressionPlan plan = AdImpressionPlan.parse(vast);

        List<String> started = plan.onAdStarted(AdImpressionPlan.PlaybackIds.fromIma(
                "A", "B", "B", null, new String[] {"B"}));

        assertEquals(Collections.singletonList("https://track.example/A"), started);
        assertEquals(1, plan.firedCount());
        assertTrue(plan.onAdStarted("A").isEmpty());
        assertEquals(Collections.singletonList("https://track.example/B"), plan.onAdStarted("B"));
    }

    @Test
    public void duplicateAdId_sendsNothing() {
        String vast = ""
                + "<VAST version=\"3.0\">"
                + "<Ad id=\"A\"><InLine><Impression>https://track.example/one</Impression></InLine></Ad>"
                + "<Ad id=\"A\"><InLine><Impression>https://track.example/two</Impression></InLine></Ad>"
                + "</VAST>";
        AdImpressionPlan plan = AdImpressionPlan.parse(vast);

        assertTrue(plan.onAdStarted("A").isEmpty());
        assertEquals(0, plan.firedCount());
    }
}
