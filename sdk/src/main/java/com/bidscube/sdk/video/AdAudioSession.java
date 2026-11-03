package com.bidscube.sdk.video;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;

/**
 * Requests music-stream focus for an ad player and describes the audible state.
 * Player gain stays at 1 unless the integration explicitly mutes. The system
 * stream volume is left unchanged.
 */
public final class AdAudioSession {

    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private AudioManager.OnAudioFocusChangeListener focusListener;
    private boolean focusHeld;
    private boolean explicitMute;
    private Callback callback;
    private int lastFocusResult = AudioManager.AUDIOFOCUS_REQUEST_FAILED;

    public interface Callback {
        void onFocusLost(int focusChange);
        void onFocusGained(int focusChange);
    }

    public void setCallback(Callback callback) {
        this.callback = callback;
    }

    public int lastFocusResult() {
        return lastFocusResult;
    }

    public void setExplicitMute(boolean explicitMute) {
        this.explicitMute = explicitMute;
    }

    public boolean isExplicitMute() {
        return explicitMute;
    }

    /** 0 when the integration asked for mute, otherwise full player gain. */
    public float playerVolume() {
        return explicitMute ? 0f : 1f;
    }

    public boolean request(Context context) {
        if (context == null || explicitMute) {
            lastFocusResult = AudioManager.AUDIOFOCUS_REQUEST_FAILED;
            return false;
        }
        audioManager = (AudioManager) context.getApplicationContext()
                .getSystemService(Context.AUDIO_SERVICE);
        if (audioManager == null) {
            lastFocusResult = AudioManager.AUDIOFOCUS_REQUEST_FAILED;
            return false;
        }
        if (focusHeld) {
            return true;
        }
        int result;
        focusListener = focusChange -> {
            if (callback == null) {
                return;
            }
            if (focusChange == AudioManager.AUDIOFOCUS_LOSS
                    || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                    || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                callback.onFocusLost(focusChange);
            } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN
                    || focusChange == AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) {
                callback.onFocusGained(focusChange);
            }
        };
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                            .build())
                    .setOnAudioFocusChangeListener(focusListener)
                    .build();
            result = audioManager.requestAudioFocus(focusRequest);
        } else {
            result = audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
        }
        focusHeld = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        lastFocusResult = result;
        return focusHeld;
    }

    public void abandon() {
        if (audioManager == null || !focusHeld) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
            audioManager.abandonAudioFocusRequest(focusRequest);
        } else if (focusListener != null) {
            audioManager.abandonAudioFocus(focusListener);
        }
        focusHeld = false;
    }

    public String describe(Context context) {
        int volume = -1;
        int max = -1;
        Context app = context == null ? null : context.getApplicationContext();
        AudioManager manager = audioManager;
        if (manager == null && app != null) {
            manager = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        }
        if (manager != null) {
            volume = manager.getStreamVolume(AudioManager.STREAM_MUSIC);
            max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        }
        return "measuredStream=" + volume + "/" + max
                + " configuredPlayerGain=" + playerVolume()
                + " configuredExplicitMute=" + explicitMute
                + " focusHeld=" + focusHeld
                + " lastFocusResult=" + lastFocusResult
                + " evidence=stream-volume-and-focus-result not microphone";
    }
}
