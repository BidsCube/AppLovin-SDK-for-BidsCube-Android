package com.bidscube.sdk.video;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.Log;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.widget.FrameLayout;

import com.bidscube.sdk.network.TrackerPinger;
import com.bidscube.sdk.utils.AdImpressionPlan;
import com.bidscube.sdk.utils.AdPlaybackStart;
import com.bidscube.sdk.utils.AudioTrackSelector;
import com.bidscube.sdk.utils.SDKLogger;
import com.bidscube.sdk.utils.VastParser;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Plays progressive MP4 from inline VAST ({@code MediaFile} URL) on a {@link TextureView}.
 * A {@link android.view.SurfaceView} would punch through the window and hide the AppLovin
 * creative-debugger button that the flip gesture adds on top of the current activity.
 */
@SuppressLint("ViewConstructor")
public class ProgressiveMp4VastVideoPlayer extends BidscubeVastVideoPlayer {

    private static final String TAG = "ProgressiveMp4Vast";
    private static final long PROGRESS_POLL_MS = 250L;

    private final TextureView textureView;
    private MediaPlayer mediaPlayer;
    private Surface videoSurface;
    private String pendingMediaUrl;
    private boolean surfaceReady;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            pollProgress();
            handler.postDelayed(this, PROGRESS_POLL_MS);
        }
    };

    private final String initialVastMarkup;
    private final String initialClickThroughRedirectUrl;
    private OnVideoCompletionListener completionListener;
    private String vastMarkup;
    private String clickThroughRedirectUrl;
    private final AdAudioSession adAudio = new AdAudioSession();
    private List<String> impressionUrls = Collections.emptyList();
    private List<String> startUrls = Collections.emptyList();
    private List<String> firstQuartileUrls = Collections.emptyList();
    private List<String> midpointUrls = Collections.emptyList();
    private List<String> thirdQuartileUrls = Collections.emptyList();
    private List<String> completeUrls = Collections.emptyList();
    private List<String> clickTrackingUrls = Collections.emptyList();
    private List<String> skipUrls = Collections.emptyList();
    private List<String> closeLinearUrls = Collections.emptyList();
    private List<String> errorUrls = Collections.emptyList();
    private int durationMs;

    private final AtomicBoolean started = new AtomicBoolean(false);
    private final AtomicBoolean completed = new AtomicBoolean(false);
    private final AtomicBoolean skipped = new AtomicBoolean(false);
    private final AtomicBoolean firstQuartileTracked = new AtomicBoolean(false);
    private final AtomicBoolean midpointTracked = new AtomicBoolean(false);
    private final AtomicBoolean thirdQuartileTracked = new AtomicBoolean(false);
    private final AtomicBoolean presentationConfirmed = new AtomicBoolean(false);
    private final AtomicBoolean playbackFailed = new AtomicBoolean(false);
    private boolean playbackClosed;
    private boolean pausedByFocus;
    private AdPlaybackStart.Result pendingStart;

    public ProgressiveMp4VastVideoPlayer(Context context, String vastMarkup, String clickThroughRedirectUrl) {
        super(context);
        this.initialVastMarkup = vastMarkup;
        this.initialClickThroughRedirectUrl = clickThroughRedirectUrl;
        textureView = createConfiguredTextureView(context);
        addView(textureView);
        bindAudioFocus();
    }

    public ProgressiveMp4VastVideoPlayer(Context context, AttributeSet attrs) {
        super(context, attrs);
        this.initialVastMarkup = null;
        this.initialClickThroughRedirectUrl = null;
        textureView = createConfiguredTextureView(context);
        addView(textureView);
        bindAudioFocus();
    }

    private void bindAudioFocus() {
        adAudio.setCallback(new AdAudioSession.Callback() {
            @Override
            public void onFocusLost(int focusChange) {
                if (!canResumeFromFocus()) {
                    return;
                }
                pausedByFocus = true;
                try {
                    if (mediaPlayer != null && mediaPlayer.isPlaying()) {
                        mediaPlayer.pause();
                    }
                } catch (Throwable ignored) {
                }
            }

            @Override
            public void onFocusGained(int focusChange) {
                if (!pausedByFocus || !canResumeFromFocus()) {
                    pausedByFocus = false;
                    return;
                }
                pausedByFocus = false;
                try {
                    if (mediaPlayer != null && started.get() && !mediaPlayer.isPlaying()) {
                        mediaPlayer.start();
                    }
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private boolean canResumeFromFocus() {
        return !playbackClosed && !playbackFailed.get() && !completed.get() && !skipped.get();
    }

    private TextureView createConfiguredTextureView(Context context) {
        TextureView view = new TextureView(context);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT,
                Gravity.CENTER);
        view.setLayoutParams(params);
        view.setOnClickListener(v -> handleClicked());
        view.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
                surfaceReady = true;
                videoSurface = new Surface(surface);
                if (mediaPlayer != null) {
                    mediaPlayer.setSurface(videoSurface);
                }
                if (!TextUtils.isEmpty(pendingMediaUrl)) {
                    String url = pendingMediaUrl;
                    pendingMediaUrl = null;
                    openMedia(url);
                }
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
                surfaceReady = false;
                if (mediaPlayer != null) {
                    mediaPlayer.setSurface(null);
                }
                if (videoSurface != null) {
                    videoSurface.release();
                    videoSurface = null;
                }
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture surface) {
            }
        });
        return view;
    }

    @Override
    public void playVast(String vastTag, boolean isUrl) {
        vastMarkup = !TextUtils.isEmpty(vastTag) ? vastTag : initialVastMarkup;
        clickThroughRedirectUrl = !TextUtils.isEmpty(initialClickThroughRedirectUrl)
                ? initialClickThroughRedirectUrl
                : VastParser.getClickThroughUrl(vastMarkup);

        if (TextUtils.isEmpty(vastMarkup)) {
            handleError("Missing VAST markup");
            return;
        }
        if (isUrl) {
            handleError("Remote VAST URLs are not supported by ProgressiveMp4VastVideoPlayer");
            return;
        }

        String mediaFileUrl = VastParser.getMediaFileUrl(vastMarkup);
        if (TextUtils.isEmpty(mediaFileUrl)) {
            handleError("VAST does not contain a MediaFile URL");
            return;
        }

        AdImpressionPlan.Slot playedAd = AdImpressionPlan.parse(vastMarkup).slotForMedia(mediaFileUrl);
        if (playedAd == null) {
            impressionUrls = Collections.emptyList();
            startUrls = Collections.emptyList();
            firstQuartileUrls = Collections.emptyList();
            midpointUrls = Collections.emptyList();
            thirdQuartileUrls = Collections.emptyList();
            completeUrls = Collections.emptyList();
            clickTrackingUrls = Collections.emptyList();
            skipUrls = Collections.emptyList();
            closeLinearUrls = Collections.emptyList();
            errorUrls = Collections.emptyList();
        } else {
            impressionUrls = playedAd.impressionUrls;
            startUrls = playedAd.tracking("start");
            firstQuartileUrls = playedAd.tracking("firstQuartile");
            midpointUrls = playedAd.tracking("midpoint");
            thirdQuartileUrls = playedAd.tracking("thirdQuartile");
            completeUrls = playedAd.tracking("complete");
            clickTrackingUrls = playedAd.clickTrackingUrls;
            skipUrls = playedAd.tracking("skip");
            closeLinearUrls = playedAd.tracking("closeLinear");
            errorUrls = playedAd.errorUrls;
        }

        resetPlaybackState();
        stopProgressPolling();
        if (!surfaceReady || videoSurface == null) {
            pendingMediaUrl = mediaFileUrl;
            return;
        }
        openMedia(mediaFileUrl);
    }

    private void openMedia(String mediaFileUrl) {
        releasePlayerOnly();
        mediaPlayer = new MediaPlayer();
        mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build());
        if (videoSurface != null) {
            mediaPlayer.setSurface(videoSurface);
        }
        mediaPlayer.setOnPreparedListener(this::onPrepared);
        mediaPlayer.setOnCompletionListener(mp -> onCompleted());
        mediaPlayer.setOnInfoListener((mp, what, extra) -> {
            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                confirmPresentation(true, false);
            }
            return false;
        });
        mediaPlayer.setOnErrorListener((mp, what, extra) -> {
            handleError("MediaPlayer error " + what + " / " + extra);
            return true;
        });
        try {
            mediaPlayer.setDataSource(getContext(), Uri.parse(mediaFileUrl));
            mediaPlayer.prepareAsync();
        } catch (Exception e) {
            handleError("Failed to open media: " + e.getMessage());
        }
    }

    @Override
    public void setOnVideoCompletionListener(OnVideoCompletionListener listener) {
        completionListener = listener;
    }

    @Override
    public void release() {
        playbackClosed = true;
        pausedByFocus = false;
        adAudio.abandon();
        stopProgressPolling();
        pendingMediaUrl = null;
        releasePlayerOnly();
    }

    private void releasePlayerOnly() {
        if (mediaPlayer != null) {
            try {
                mediaPlayer.setOnPreparedListener(null);
                mediaPlayer.setOnCompletionListener(null);
                mediaPlayer.setOnErrorListener(null);
                mediaPlayer.release();
            } catch (Throwable ignored) {
            }
            mediaPlayer = null;
        }
    }

    @Override
    public void pausePlayback() {
        pausedByFocus = false;
        adAudio.abandon();
        try {
            if (mediaPlayer != null && mediaPlayer.isPlaying()) {
                mediaPlayer.pause();
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void resumePlayback() {
        if (!canResumeFromFocus()) {
            return;
        }
        adAudio.request(getContext());
        try {
            if (mediaPlayer != null && started.get() && !mediaPlayer.isPlaying()) {
                mediaPlayer.start();
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void skipVideo() {
        try {
            if (mediaPlayer != null && mediaPlayer.isPlaying()) {
                mediaPlayer.pause();
            }
        } catch (Throwable ignored) {
        }
        markSkipped();
    }

    private void onPrepared(MediaPlayer preparedPlayer) {
        durationMs = preparedPlayer != null ? preparedPlayer.getDuration() : 0;
        if (preparedPlayer != null) {
            selectFirstAudioTrack(preparedPlayer);
            float volume = adAudio.playerVolume();
            preparedPlayer.setVolume(volume, volume);
        }
        boolean focusGranted = adAudio.request(getContext());
        Log.i("BidscubeIntegration", "renderer=ProgressiveMp4 focusRequestGranted=" + focusGranted
                + " " + adAudio.describe(getContext()));
        pendingStart = AdPlaybackStart.attempt(() -> {
            if (preparedPlayer != null) {
                preparedPlayer.start();
            }
        }, impressionUrls);
        if (pendingStart == null || !pendingStart.started) {
            failPlayback("MediaPlayer.start failed");
            return;
        }
        if (started.compareAndSet(false, true)) {
            if (impressionUrls == null || impressionUrls.isEmpty()) {
                SDKLogger.w(TAG, "vast.impression none in markup renderer=ProgressiveMp4");
            }
            startProgressPolling();
        }
    }

    private void confirmPresentation(boolean renderingStarted, boolean positionAdvanced) {
        if (playbackClosed || playbackFailed.get() || completed.get() || skipped.get()) {
            return;
        }
        if (!AdPlaybackStart.countsAsPresented(pendingStart, renderingStarted, positionAdvanced)) {
            return;
        }
        if (!presentationConfirmed.compareAndSet(false, true)) {
            return;
        }
        int selectedTrack = -1;
        try {
            if (mediaPlayer != null) {
                selectedTrack = mediaPlayer.getSelectedTrack(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO);
            }
        } catch (RuntimeException ignored) {
        }
        Log.i("BidscubeIntegration", "renderer=ProgressiveMp4 presentationConfirmed=true"
                + " selectedAudioTrack=" + selectedTrack
                + " " + adAudio.describe(getContext()));
        TrackerPinger.pingUrls("vast.impression", pendingStart.impressionUrls);
        TrackerPinger.pingUrls("vast.start", startUrls);
    }

    private static void selectFirstAudioTrack(MediaPlayer player) {
        try {
            MediaPlayer.TrackInfo[] tracks = player.getTrackInfo();
            if (tracks == null) {
                return;
            }
            boolean[] isAudio = new boolean[tracks.length];
            for (int i = 0; i < tracks.length; i++) {
                isAudio[i] = tracks[i] != null
                        && tracks[i].getTrackType() == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO;
            }
            int already = player.getSelectedTrack(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO);
            int index = AudioTrackSelector.indexToSelect(isAudio, already);
            if (index >= 0) {
                player.selectTrack(index);
            }
        } catch (RuntimeException ignored) {
        }
    }

    private void onCompleted() {
        playbackClosed = true;
        pausedByFocus = false;
        adAudio.abandon();
        stopProgressPolling();
        if (!completed.compareAndSet(false, true)) {
            return;
        }
        TrackerPinger.pingUrls("vast.complete", completeUrls);
        if (completionListener != null) {
            completionListener.onVideoCompleted();
            completionListener.onAdSessionCompleted();
        }
    }

    private void handleClicked() {
        TrackerPinger.pingUrls("vast.clickTracking", clickTrackingUrls);
        if (TextUtils.isEmpty(clickThroughRedirectUrl)) {
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(clickThroughRedirectUrl));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
        } catch (Exception e) {
            SDKLogger.w(TAG, "Failed to open click-through URL: " + e.getMessage());
        }
    }

    private void handleError(String message) {
        if (playbackFailed.get()) {
            return;
        }
        SDKLogger.e(TAG, "Progressive MP4 video error: " + message);
        TrackerPinger.pingUrls("vast.error", errorUrls);
        markSkipped();
    }

    private void failPlayback(String message) {
        if (completed.get() || skipped.get() || !playbackFailed.compareAndSet(false, true)) {
            return;
        }
        playbackClosed = true;
        pausedByFocus = false;
        stopProgressPolling();
        adAudio.abandon();
        releasePlayerOnly();
        SDKLogger.e(TAG, "Progressive MP4 start failed: " + message);
        TrackerPinger.pingUrls("vast.error", errorUrls);
        if (completionListener != null) {
            completionListener.onVideoPlaybackFailed();
        }
    }

    private void markSkipped() {
        if (playbackFailed.get()) {
            return;
        }
        playbackClosed = true;
        pausedByFocus = false;
        adAudio.abandon();
        stopProgressPolling();
        if (completed.get() || !skipped.compareAndSet(false, true)) {
            return;
        }
        TrackerPinger.pingUrls("vast.skip", skipUrls);
        TrackerPinger.pingUrls("vast.closeLinear", closeLinearUrls);
        if (completionListener != null) {
            completionListener.onVideoSkipped();
        }
    }

    private void startProgressPolling() {
        handler.removeCallbacks(progressRunnable);
        handler.postDelayed(progressRunnable, PROGRESS_POLL_MS);
    }

    private void stopProgressPolling() {
        handler.removeCallbacks(progressRunnable);
    }

    private void pollProgress() {
        if (!started.get() || durationMs <= 0 || completed.get() || skipped.get()) {
            return;
        }
        int currentMs;
        try {
            currentMs = mediaPlayer != null ? mediaPlayer.getCurrentPosition() : 0;
        } catch (Throwable ignored) {
            return;
        }
        if (currentMs > 0) {
            confirmPresentation(false, true);
        }

        double progress = (double) currentMs / (double) durationMs;
        if (progress >= 0.25d && firstQuartileTracked.compareAndSet(false, true)) {
            TrackerPinger.pingUrls("vast.firstQuartile", firstQuartileUrls);
        }
        if (progress >= 0.50d && midpointTracked.compareAndSet(false, true)) {
            TrackerPinger.pingUrls("vast.midpoint", midpointUrls);
        }
        if (progress >= 0.75d && thirdQuartileTracked.compareAndSet(false, true)) {
            TrackerPinger.pingUrls("vast.thirdQuartile", thirdQuartileUrls);
        }
    }

    private void resetPlaybackState() {
        durationMs = 0;
        started.set(false);
        completed.set(false);
        skipped.set(false);
        firstQuartileTracked.set(false);
        midpointTracked.set(false);
        thirdQuartileTracked.set(false);
        presentationConfirmed.set(false);
        playbackFailed.set(false);
        playbackClosed = false;
        pausedByFocus = false;
        pendingStart = null;
    }
}
