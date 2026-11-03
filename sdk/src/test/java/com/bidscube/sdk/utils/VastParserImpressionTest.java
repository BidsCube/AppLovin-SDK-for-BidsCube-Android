package com.bidscube.sdk.utils;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VastParserImpressionTest {

    private static final String VAST = ""
            + "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
            + "<VAST version=\"3.0\">"
            + "<Ad><Wrapper>"
            + "<Impression><![CDATA[https://track.example/wrapper]]></Impression>"
            + "<VASTAdTagURI><![CDATA[https://ads.example/vast]]></VASTAdTagURI>"
            + "</Wrapper></Ad>"
            + "<Ad><InLine>"
            + "<Impression>https://track.example/inline</Impression>"
            + "<Creatives><Creative><Linear>"
            + "<MediaFiles><MediaFile type=\"video/mp4\"><![CDATA[https://cdn.example/ad.mp4]]></MediaFile></MediaFiles>"
            + "</Linear></Creative></Creatives>"
            + "</InLine></Ad>"
            + "</VAST>";

    @Test
    public void impressionUrls_keepWrapperAndInline() {
        List<String> urls = VastParser.getImpressionUrls(VAST);
        assertEquals(2, urls.size());
        assertEquals("https://track.example/wrapper", urls.get(0));
        assertEquals("https://track.example/inline", urls.get(1));
    }

    @Test
    public void withoutImpressionElements_removesPixelsAndKeepsMedia() {
        String stripped = VastParser.withoutImpressionElements(VAST);
        assertTrue(VastParser.getImpressionUrls(stripped).isEmpty());
        assertTrue(stripped.contains("https://cdn.example/ad.mp4"));
        assertFalse(stripped.contains("https://track.example/wrapper"));
        assertFalse(stripped.contains("https://track.example/inline"));
    }
}
