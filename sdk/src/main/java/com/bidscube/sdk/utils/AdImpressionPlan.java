package com.bidscube.sdk.utils;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Impression and linear trackers grouped by VAST {@code Ad}.
 * Starting one ad does not release trackers that belong to another ad.
 * This class is the owner of those pixels when the caller removes the
 * {@code Impression} elements before handing the XML to a player that would
 * otherwise send them itself.
 */
public final class AdImpressionPlan {

    public static final class Slot {
        public final String adId;
        public final List<String> impressionUrls;
        public final List<String> mediaUrls;
        public final List<String> clickTrackingUrls;
        private final Map<String, List<String>> tracking;
        public final List<String> errorUrls;

        Slot(String adId, List<String> impressionUrls, List<String> mediaUrls,
                List<String> clickTrackingUrls, Map<String, List<String>> tracking, List<String> errorUrls) {
            this.adId = adId == null ? "" : adId;
            this.impressionUrls = impressionUrls;
            this.mediaUrls = mediaUrls;
            this.clickTrackingUrls = clickTrackingUrls;
            this.tracking = tracking;
            this.errorUrls = errorUrls;
        }

        public List<String> tracking(String eventName) {
            if (eventName == null) {
                return Collections.emptyList();
            }
            List<String> urls = tracking.get(eventName.toLowerCase(Locale.US));
            return urls == null ? Collections.emptyList() : urls;
        }
    }

    private final List<Slot> slots;
    private final boolean[] fired;

    private AdImpressionPlan(List<Slot> slots) {
        this.slots = slots;
        this.fired = new boolean[slots.size()];
    }

    public static AdImpressionPlan parse(String vastXml) {
        Document doc = VastParser.parseDocument(vastXml);
        if (doc == null) {
            return new AdImpressionPlan(Collections.emptyList());
        }
        NodeList adNodes = doc.getElementsByTagName("Ad");
        List<Slot> slots = new ArrayList<>();
        for (int i = 0; i < adNodes.getLength(); i++) {
            Node node = adNodes.item(i);
            if (!(node instanceof Element)) {
                continue;
            }
            slots.add(readSlot((Element) node));
        }
        return new AdImpressionPlan(slots);
    }

    public List<Slot> slots() {
        return Collections.unmodifiableList(slots);
    }

    /**
     * Trackers for the ad that owns {@code mediaUrl}. Other ads are not included.
     */
    public Slot slotForMedia(String mediaUrl) {
        if (mediaUrl == null || mediaUrl.trim().isEmpty()) {
            return null;
        }
        String wanted = mediaUrl.trim();
        for (Slot slot : slots) {
            for (String media : slot.mediaUrls) {
                if (wanted.equals(media)) {
                    return slot;
                }
            }
        }
        return null;
    }

    /**
     * Identifiers for one started ad. Creative ids are intentionally absent:
     * a creative id must not be compared with another ad's {@code Ad.id}.
     */
    public static final class PlaybackIds {
        public final String adId;
        public final List<String> wrapperAdIds;

        public PlaybackIds(String adId, List<String> wrapperAdIds) {
            this.adId = adId == null ? "" : adId.trim();
            if (wrapperAdIds == null || wrapperAdIds.isEmpty()) {
                this.wrapperAdIds = Collections.emptyList();
            } else {
                List<String> copy = new ArrayList<>();
                for (String id : wrapperAdIds) {
                    if (id != null && !id.trim().isEmpty() && !copy.contains(id.trim())) {
                        copy.add(id.trim());
                    }
                }
                this.wrapperAdIds = Collections.unmodifiableList(copy);
            }
        }

        /**
         * IMA reports several id namespaces. Only the ad id and the wrapper-ad
         * chain are kept. Creative ids are dropped so they cannot select a
         * different ad that happens to reuse the same string.
         */
        public static PlaybackIds fromIma(String adId, String creativeId, String creativeAdId,
                String[] wrapperAdIds, String[] wrapperCreativeIds) {
            return new PlaybackIds(adId, wrapperAdIds == null
                    ? Collections.emptyList()
                    : java.util.Arrays.asList(wrapperAdIds));
        }
    }

    /**
     * Impressions for this start. A repeated ad id does not select another ad.
     * An unknown id selects nothing. More than one slot with the same ad id
     * selects nothing.
     */
    public List<String> onAdStarted(String adId) {
        return onAdStarted(new PlaybackIds(adId, Collections.emptyList()));
    }

    public List<String> onAdStarted(PlaybackIds playbackIds) {
        if (playbackIds == null) {
            return Collections.emptyList();
        }
        List<Integer> matched = new ArrayList<>();
        if (!playbackIds.adId.isEmpty()) {
            for (int i = 0; i < slots.size(); i++) {
                if (playbackIds.adId.equals(slots.get(i).adId)) {
                    matched.add(i);
                }
            }
            if (matched.size() > 1) {
                return Collections.emptyList();
            }
        }
        for (String wrapperId : playbackIds.wrapperAdIds) {
            List<Integer> hits = new ArrayList<>();
            for (int i = 0; i < slots.size(); i++) {
                if (wrapperId.equals(slots.get(i).adId) && !matched.contains(i)) {
                    hits.add(i);
                }
            }
            if (hits.size() == 1) {
                matched.add(hits.get(0));
            }
        }
        if (matched.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> urls = new ArrayList<>();
        for (int index : matched) {
            if (fired[index]) {
                continue;
            }
            fired[index] = true;
            urls.addAll(slots.get(index).impressionUrls);
        }
        return Collections.unmodifiableList(urls);
    }

    public int firedCount() {
        int count = 0;
        for (boolean value : fired) {
            if (value) {
                count++;
            }
        }
        return count;
    }

    private static Slot readSlot(Element ad) {
        String adId = ad.getAttribute("id");
        List<String> impressions = textOf(ad, "Impression");
        List<String> media = textOf(ad, "MediaFile");
        Map<String, List<String>> tracking = new LinkedHashMap<>();
        NodeList trackingNodes = ad.getElementsByTagName("Tracking");
        for (int i = 0; i < trackingNodes.getLength(); i++) {
            Node node = trackingNodes.item(i);
            if (!(node instanceof Element)) {
                continue;
            }
            Element element = (Element) node;
            String eventName = element.getAttribute("event");
            String url = text(element);
            if (eventName == null || eventName.trim().isEmpty() || url == null) {
                continue;
            }
            String key = eventName.trim().toLowerCase(Locale.US);
            List<String> bucket = tracking.get(key);
            if (bucket == null) {
                bucket = new ArrayList<>();
                tracking.put(key, bucket);
            }
            if (!bucket.contains(url)) {
                bucket.add(url);
            }
        }
        return new Slot(
                adId == null ? "" : adId.trim(),
                Collections.unmodifiableList(impressions),
                Collections.unmodifiableList(media),
                Collections.unmodifiableList(textOf(ad, "ClickTracking")),
                tracking,
                Collections.unmodifiableList(textOf(ad, "Error")));
    }

    private static List<String> textOf(Element root, String tagName) {
        List<String> urls = new ArrayList<>();
        NodeList nodes = root.getElementsByTagName(tagName);
        for (int i = 0; i < nodes.getLength(); i++) {
            String url = text(nodes.item(i));
            if (url != null && !urls.contains(url)) {
                urls.add(url);
            }
        }
        return urls;
    }

    private static String text(Node node) {
        if (node == null) {
            return null;
        }
        String value = node.getTextContent();
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
