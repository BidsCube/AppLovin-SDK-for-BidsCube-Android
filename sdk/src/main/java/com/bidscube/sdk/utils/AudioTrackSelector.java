package com.bidscube.sdk.utils;

/**
 * Picks at most one audio track. A track the player already selected is left
 * alone. Otherwise only the first audio track is chosen, never every track.
 */
public final class AudioTrackSelector {

    private AudioTrackSelector() {
    }

    /**
     * @param isAudio true for each track that is an audio track
     * @param alreadySelectedAudioIndex index already selected for audio, or -1
     * @return track index to select, or -1 to leave the player unchanged
     */
    public static int indexToSelect(boolean[] isAudio, int alreadySelectedAudioIndex) {
        if (alreadySelectedAudioIndex >= 0) {
            return -1;
        }
        if (isAudio == null) {
            return -1;
        }
        for (int i = 0; i < isAudio.length; i++) {
            if (isAudio[i]) {
                return i;
            }
        }
        return -1;
    }
}
