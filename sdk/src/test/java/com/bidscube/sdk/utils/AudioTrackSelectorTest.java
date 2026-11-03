package com.bidscube.sdk.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class AudioTrackSelectorTest {

    @Test
    public void oneAudioTrack_selectsThatTrack() {
        assertEquals(1, AudioTrackSelector.indexToSelect(new boolean[] {false, true}, -1));
    }

    @Test
    public void severalAudioTracks_selectsTheFirstOnly() {
        assertEquals(0, AudioTrackSelector.indexToSelect(new boolean[] {true, false, true}, -1));
    }

    @Test
    public void alreadySelectedAudioTrack_isLeftAlone() {
        assertEquals(-1, AudioTrackSelector.indexToSelect(new boolean[] {true, true}, 2));
    }

    @Test
    public void noAudioTrack_selectsNothing() {
        assertEquals(-1, AudioTrackSelector.indexToSelect(new boolean[] {false, false}, -1));
        assertEquals(-1, AudioTrackSelector.indexToSelect(null, -1));
    }
}
