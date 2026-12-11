package com.bidscube.sdk;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.net.Uri;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.bidscube.sdk.R;
import com.bidscube.sdk.activities.FullscreenVideoAdActivity;
import com.bidscube.sdk.ads.AdType;
import com.bidscube.sdk.ads.VideoAdFormat;
import com.bidscube.sdk.ads.VideoAdType;
import com.bidscube.sdk.interfaces.AdCallback;
import com.bidscube.sdk.models.AdRenderContext;
import com.bidscube.sdk.models.CachedVideoAd;
import com.bidscube.sdk.models.CompanionAd;
import com.bidscube.sdk.models.enums.AdPosition;
import com.bidscube.sdk.config.SDKConfig;
import com.bidscube.sdk.errors.AdErrorCode;
import com.bidscube.sdk.errors.BidscubeRequestException;
import com.bidscube.sdk.httpProvider.HttpProvider;

import com.bidscube.sdk.models.DeviceInfo;
import com.bidscube.sdk.stats.SdkStatsReporter;
import com.bidscube.sdk.models.natives.NativeAd;
import com.bidscube.sdk.network.BidscubeCallback;
import com.bidscube.sdk.network.BidscubeResponse;
import com.bidscube.sdk.network.NativeAdParser;
import com.bidscube.sdk.utils.AdmSanitizer;
import com.bidscube.sdk.utils.VastParser;
import com.bidscube.sdk.utils.SDKLogger;
import com.bidscube.sdk.video.BidscubeVastVideoPlayer;
import com.bidscube.sdk.video.DefaultVastVideoPlayerProvider;
import com.bidscube.sdk.video.BidscubeVastVideoPlayerFactory;
import com.bidscube.sdk.video.FullscreenAdHost;
import com.bidscube.sdk.video.FullscreenBackPolicy;
import com.bidscube.sdk.video.VideoPlaybackDebug;
import com.bidscube.sdk.qa.QaAdmOverride;
import com.bidscube.sdk.view.BannerAdTrace;
import com.bidscube.sdk.view.BannerHtmlPreparer;
import com.bidscube.sdk.view.BannerViewFactory;
import com.bidscube.sdk.view.NativeAdView;
import com.bidscube.sdk.view.NativeAdBinder;
import com.bidscube.sdk.view.VideoSkipCloseOverlay;
import com.bidscube.sdk.view.VideoSkipControlOverlay;
import com.bidscube.sdk.video.FullscreenPostVideoAction;
import com.bidscube.sdk.video.FullscreenVideoSessionController;
import com.bidscube.sdk.video.TelevisionDetector;
import com.bidscube.sdk.video.VideoTvPolicy;
import com.bidscube.sdk.view.TvRemoteChrome;
import com.bidscube.sdk.view.VideoEndCardOverlay;
import com.bidscube.sdk.view.VideoHtmlCompanionOverlay;
import com.bumptech.glide.Glide;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.shape.CornerFamily;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

/**
 * Manages the display of different ad types in both full screen and windowed
 * modes
 * <p>
 * Windowed Ad Positioning Behavior:
 * - When a specific position is selected from the spinner (ABOVE_THE_FOLD,
 * BELOW_THE_FOLD,
 * HEADER, FOOTER, SIDEBAR), the ad will be positioned accordingly
 * - When "Unknown" or nothing is selected, ads will display without any
 * alignment or
 * position regulation (natural display)
 * <p>
 * Supported Ad Types:
 * - Image Ads: createImageAdViewWithCloseButton()
 * - Video Ads: showVideoAdWindowedInternal()
 * - Native Ads: showNativeAdWindowed()
 */
public class AdDisplayManager {

    private static final String TAG = "AdDisplayManager";
    private static final String INTEGRATION = "BidscubeIntegration";
    private final Context context;
    private volatile DeviceInfo deviceInfo;
    private final SDKConfig sdkConfig;

    private WebView currentBanner = null;
    private BidscubeVastVideoPlayer currentVideoPlayer = null;
    private NativeAdView currentNativeAd = null;

    private ViewGroup overlayContainer;

    private AdPosition currentAdPosition = AdPosition.UNKNOWN;
    private AdPosition responseAdPosition = AdPosition.UNKNOWN;
    private volatile Activity displayActivity;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<String, CachedVideoAd> videoPreloadCache = new ConcurrentHashMap<>();
    private final Map<String, BidscubeResponse> imagePreloadCache = new ConcurrentHashMap<>();

    public AdDisplayManager(Context context, DeviceInfo deviceInfo, SDKConfig sdkConfig) {
        this.context = context;
        this.deviceInfo = deviceInfo;
        this.sdkConfig = sdkConfig;
    }

    public void setDeviceInfo(DeviceInfo deviceInfo) {
        if (deviceInfo != null) {
            this.deviceInfo = deviceInfo;
        }
    }

    private void reportAdStatFail(String placementId, String format, String message) {
        SdkStatsReporter.reportAdFailure(sdkConfig, placementId, format, message);
    }

    private void attachFullscreenVideoControls(
            FrameLayout frameContainer,
            String vastXml,
            BidscubeVastVideoPlayer videoPlayer,
            String placementId,
            AdCallback callback,
            AtomicBoolean completed,
            AtomicBoolean skipped,
            AtomicBoolean closed,
            AtomicBoolean endCardShown,
            VideoAdFormat format,
            FullscreenVideoAdActivity host) {
        final VideoSkipControlOverlay[] skipOverlay = new VideoSkipControlOverlay[1];
        final VideoEndCardOverlay[] staticEndCard = new VideoEndCardOverlay[1];
        final VideoHtmlCompanionOverlay[] htmlEndCard = new VideoHtmlCompanionOverlay[1];
        final View[] manualCloseButton = new View[1];

        final CompanionAd postVideoCompanion = VastParser.selectPostVideoCompanion(vastXml);
        logFullscreenVideoDiagnostics(videoPlayer, postVideoCompanion, "attach-controls");

        final FullscreenVideoSessionController session = new FullscreenVideoSessionController(
                sdkConfig.isAutoClose(),
                videoPlayer.managesPostVideoExperience(),
                postVideoCompanion);

        final AtomicBoolean viewVoid = new AtomicBoolean(false);
        final AtomicBoolean skippable = new AtomicBoolean(false);
        host.debug((format == VideoAdFormat.REWARDED ? "rewarded" : "interstitial")
                + " #" + placementId);

        final Runnable[] requestCloseRef = new Runnable[1];
        requestCloseRef[0] = () -> {
            FullscreenPostVideoAction action = session.onUserClose();
            applyFullscreenPostVideoAction("USER_CLOSE", action, frameContainer, postVideoCompanion, vastXml,
                    videoPlayer, placementId, callback, closed, skipOverlay, staticEndCard, htmlEndCard,
                    manualCloseButton, host, requestCloseRef[0]);
        };
        final Runnable requestClose = requestCloseRef[0];

        videoPlayer.setOnVideoCompletionListener(new BidscubeVastVideoPlayer.OnVideoCompletionListener() {
            @Override
            public void onVideoCompleted() {
                if (viewVoid.get()) {
                    host.debug("complete ignored — view not counted");
                    return;
                }
                if (session.shouldFireLinearCompleted()) {
                    fireVideoAdCompleted(placementId, callback, completed, skipped, format);
                    host.debug(format == VideoAdFormat.REWARDED ? "completed + reward" : "completed");
                }
                FullscreenPostVideoAction action = session.onLinearCompleted();
                applyFullscreenPostVideoAction("COMPLETED", action, frameContainer, postVideoCompanion, vastXml,
                        videoPlayer, placementId, callback, closed, skipOverlay, staticEndCard, htmlEndCard,
                        manualCloseButton, host, requestClose);
            }

            @Override
            public void onVideoSkipped() {
                if (session.shouldFireSkipped()) {
                    fireVideoAdSkipped(placementId, callback, completed, skipped);
                }
                FullscreenPostVideoAction action = session.onSkipped();
                applyFullscreenPostVideoAction("SKIPPED", action, frameContainer, postVideoCompanion, vastXml,
                        videoPlayer, placementId, callback, closed, skipOverlay, staticEndCard, htmlEndCard,
                        manualCloseButton, host, requestClose);
            }

            @Override
            public void onAdSessionCompleted() {
                if (viewVoid.get() || !session.shouldFireAdSessionCompleted()) {
                    return;
                }
                FullscreenPostVideoAction action = session.onAdSessionCompleted();
                applyFullscreenPostVideoAction("ALL_ADS_COMPLETED", action, frameContainer, postVideoCompanion,
                        vastXml, videoPlayer, placementId, callback, closed, skipOverlay, staticEndCard, htmlEndCard,
                        manualCloseButton, host, requestClose);
            }

            @Override
            public void onVideoPlaybackFailed() {
                FullscreenPostVideoAction action = session.onPlaybackFailed();
                applyFullscreenPostVideoAction("PLAYBACK_FAILED", action, frameContainer, postVideoCompanion,
                        vastXml, videoPlayer, placementId, callback, closed, skipOverlay, staticEndCard, htmlEndCard,
                        manualCloseButton, host, requestClose);
            }
        });

        if (format != VideoAdFormat.REWARDED) {
        skipOverlay[0] = new VideoSkipControlOverlay(context, vastXml, new VideoSkipControlOverlay.OnSkipListener() {
            @Override
            public void onSkipRequested() {
                try {
                    if (!completed.get() && !skipped.get()) {
                        videoPlayer.skipVideo();
                    }
                } catch (Throwable ignored) {
                    if (session.shouldFireSkipped()) {
                        fireVideoAdSkipped(placementId, callback, completed, skipped);
                    }
                    FullscreenPostVideoAction action = session.onSkipped();
                    applyFullscreenPostVideoAction("SDK_SKIP", action, frameContainer, postVideoCompanion, vastXml,
                            videoPlayer, placementId, callback, closed, skipOverlay, staticEndCard, htmlEndCard,
                            manualCloseButton, host, requestClose);
                }
            }

            @Override
            public void onSkipAvailable() {
                skippable.set(true);
                host.debug("skip available");
                if (callback != null && placementId != null) {
                    try {
                        callback.onVideoAdSkippable(placementId);
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
        skipOverlay[0].attach(frameContainer);
        }

        host.attachPlayback(videoPlayer::pausePlayback, () -> {
            if (!viewVoid.get() && !completed.get()) {
                videoPlayer.resumePlayback();
            }
        });
        host.attachBackHandler(() -> handleFullscreenBack(host, format, completed, skippable, videoPlayer, session,
                frameContainer, postVideoCompanion, vastXml, placementId, callback, closed, skipped, skipOverlay,
                staticEndCard, htmlEndCard, manualCloseButton, requestClose, viewVoid));
        host.attachForfeitHandler(() -> forfeitFullscreenView(host, videoPlayer, viewVoid, completed, requestClose));

        host.setOnDismissListener(() -> {
            if (skipOverlay[0] != null) {
                skipOverlay[0].destroy();
                skipOverlay[0] = null;
            }
            if (staticEndCard[0] != null) {
                staticEndCard[0].destroy();
                staticEndCard[0] = null;
            }
            if (htmlEndCard[0] != null) {
                htmlEndCard[0].destroy();
                htmlEndCard[0] = null;
            }
            if (!session.isAdClosed()) {
                requestClose.run();
            }
        });
    }

    private void applyFullscreenPostVideoAction(
            String trigger,
            FullscreenPostVideoAction action,
            FrameLayout frameContainer,
            CompanionAd postVideoCompanion,
            String vastXml,
            BidscubeVastVideoPlayer videoPlayer,
            String placementId,
            AdCallback callback,
            AtomicBoolean closed,
            VideoSkipControlOverlay[] skipOverlay,
            VideoEndCardOverlay[] staticEndCard,
            VideoHtmlCompanionOverlay[] htmlEndCard,
            View[] manualCloseButton,
            FullscreenAdHost host,
            Runnable requestClose) {
        if (action == null || action.isNoop()) {
            SDKLogger.d(TAG, "post-video NOOP trigger=" + trigger + " autoClose=" + sdkConfig.isAutoClose());
            return;
        }
        logPostVideoAction(trigger, videoPlayer, postVideoCompanion, action);
        runOnUiThread(() -> {
            if (action.isRemoveSkipOverlay() && skipOverlay[0] != null) {
                skipOverlay[0].destroy();
                skipOverlay[0] = null;
            }

            if (action.isReleasePlayer()) {
                try {
                    videoPlayer.release();
                } catch (Throwable ignored) {
                }
                if (currentVideoPlayer == videoPlayer) {
                    currentVideoPlayer = null;
                }
            }

            if (action.isHidePlayer()) {
                videoPlayer.setVisibility(View.GONE);
            } else if (action.isKeepPlayerVisible()) {
                videoPlayer.setVisibility(View.VISIBLE);
            }

            if (action.isShowStaticCompanionEndCard() && staticEndCard[0] == null) {
                removeFrameManualClose(frameContainer, manualCloseButton);
                staticEndCard[0] = new VideoEndCardOverlay(context, postVideoCompanion, placementId, callback, () -> {
                    if (staticEndCard[0] != null) {
                        staticEndCard[0].destroy();
                        staticEndCard[0] = null;
                    }
                    requestClose.run();
                });
                staticEndCard[0].attach(frameContainer);
            }

            if (action.isShowHtmlCompanionEndCard() && htmlEndCard[0] == null) {
                removeFrameManualClose(frameContainer, manualCloseButton);
                htmlEndCard[0] = new VideoHtmlCompanionOverlay(context, postVideoCompanion, placementId, callback,
                        () -> {
                            if (htmlEndCard[0] != null) {
                                htmlEndCard[0].destroy();
                                htmlEndCard[0] = null;
                            }
                            requestClose.run();
                        });
                htmlEndCard[0].attach(frameContainer);
            }

            if (action.isShowManualCloseButton() && manualCloseButton[0] == null
                    && staticEndCard[0] == null && htmlEndCard[0] == null) {
                manualCloseButton[0] = buildFullscreenChipCloseControl(requestClose::run);
                mountCloseOnFrame(frameContainer, manualCloseButton[0]);
            }

            if (action.isDismissDialog() && host.isShowing()) {
                host.setOnDismissListener(null);
                host.dismiss();
            }

            if (action.isFireAdClosed()) {
                fireAdClosedOnce(placementId, callback, closed);
            }
        });
    }

    private static void removeFrameManualClose(FrameLayout frameContainer, View[] manualCloseButton) {
        if (manualCloseButton[0] != null) {
            try {
                frameContainer.removeView(manualCloseButton[0]);
            } catch (Throwable ignored) {
            }
            manualCloseButton[0] = null;
        }
    }

    private void logFullscreenVideoDiagnostics(
            BidscubeVastVideoPlayer videoPlayer,
            CompanionAd companion,
            String phase) {
        String companionType = companion == null ? "NONE" : companion.getResourceType().name();
        Log.i(INTEGRATION, "fullscreen video diagnostics phase=" + phase
                + " player=" + videoPlayer.getClass().getSimpleName()
                + " autoClose=" + sdkConfig.isAutoClose()
                + " managesPostVideo=" + videoPlayer.managesPostVideoExperience()
                + " companion=" + companionType);
    }

    private void logPostVideoAction(
            String trigger,
            BidscubeVastVideoPlayer videoPlayer,
            CompanionAd companion,
            FullscreenPostVideoAction action) {
        String companionType = companion == null ? "NONE" : companion.getResourceType().name();
        SDKLogger.d(TAG, "post-video trigger=" + trigger
                + " player=" + videoPlayer.getClass().getSimpleName()
                + " autoClose=" + sdkConfig.isAutoClose()
                + " companion=" + companionType
                + " releasePlayer=" + action.isReleasePlayer()
                + " hidePlayer=" + action.isHidePlayer()
                + " keepPlayerVisible=" + action.isKeepPlayerVisible()
                + " showHtml=" + action.isShowHtmlCompanionEndCard()
                + " showStatic=" + action.isShowStaticCompanionEndCard()
                + " showManualClose=" + action.isShowManualCloseButton()
                + " dismiss=" + action.isDismissDialog()
                + " fireAdClosed=" + action.isFireAdClosed());
    }

    private VideoSkipCloseOverlay attachVideoSkipCloseOverlay(
            FrameLayout frameContainer,
            String vastXml,
            BidscubeVastVideoPlayer videoPlayer,
            String placementId,
            AdCallback callback,
            AtomicBoolean completed,
            AtomicBoolean skipped,
            AtomicBoolean closed,
            Dialog dialog) {
        VideoSkipCloseOverlay overlay = new VideoSkipCloseOverlay(context, vastXml, () -> {
            try {
                if (!completed.get()) {
                    videoPlayer.skipVideo();
                }
            } catch (Throwable ignored) {
                fireVideoAdSkipped(placementId, callback, completed, skipped);
            }
            try {
                videoPlayer.release();
            } catch (Throwable ignored) {
            }
            if (currentVideoPlayer == videoPlayer) {
                currentVideoPlayer = null;
            }
            dialog.dismiss();
            fireAdClosedOnce(placementId, callback, closed);
        });
        overlay.attach(frameContainer);
        dialog.setOnDismissListener(d -> overlay.destroy());
        return overlay;
    }

    private BidscubeVastVideoPlayer createVastVideoPlayer(String adm, String vastRedirectUrl) {
        return createVastVideoPlayer(context, adm, vastRedirectUrl);
    }

    private BidscubeVastVideoPlayer createVastVideoPlayer(Context playbackContext, String adm, String vastRedirectUrl) {
        BidscubeVastVideoPlayerFactory factory = sdkConfig.getVastVideoPlayerFactory();
        if (factory != null) {
            try {
                BidscubeVastVideoPlayer custom = factory.create(playbackContext, adm, vastRedirectUrl);
                if (custom != null) {
                    Log.i(INTEGRATION, "VAST player: custom factory -> " + custom.getClass().getName());
                    return custom;
                }
                SDKLogger.w(TAG, "vastVideoPlayerFactory returned null; using default IMA player");
                Log.w(INTEGRATION, "VAST player: factory returned null; falling back to IMAPlayerHandler");
            } catch (Throwable t) {
                SDKLogger.e(TAG, "vastVideoPlayerFactory failed; using default IMA player: " + t.getMessage(), t);
                Log.e(INTEGRATION, "VAST player: factory threw; falling back to IMAPlayerHandler", t);
            }
        }
        Log.i(INTEGRATION, "VAST player: built-in flavor-specific provider");
        VideoPlaybackDebug.imaDebugMode = sdkConfig.isEnableDebugMode();
        BidscubeVastVideoPlayer player = DefaultVastVideoPlayerProvider.create(playbackContext, adm, vastRedirectUrl);
        Log.i(INTEGRATION, "VAST player selected: " + player.getClass().getSimpleName()
                + " autoClose=" + sdkConfig.isAutoClose()
                + " inlineMediaFile=" + VastParser.validateVastStructure(adm)
                + " htmlCompanion=" + VastParser.hasHtmlCompanion(adm)
                + " staticCompanion=" + VastParser.hasCompanionPreview(adm));
        return player;
    }

    private static void fireAdLoadedAndDisplayed(String placementId, AdCallback callback) {
        if (callback == null || placementId == null) {
            return;
        }
        callback.onAdLoaded(placementId);
        callback.onAdDisplayed(placementId);
    }

    private static void fireAdLoaded(String placementId, AdCallback callback) {
        if (callback != null && placementId != null) {
            callback.onAdLoaded(placementId);
        }
    }

    private static void fireAdDisplayed(String placementId, AdCallback callback) {
        if (callback != null && placementId != null) {
            callback.onAdDisplayed(placementId);
        }
    }

    private void renderImageAdViewFromAdm(String placementId, String adm, int position,
            BannerAdTrace trace, FrameLayout root, TextView loadingText, AdCallback callback) {
        if (position >= 0) {
            setResponseAdPosition(position);
        }
        if (loadingText != null && loadingText.getParent() == root) {
            root.removeView(loadingText);
        }

        trace.admStage("responseAdm", adm);

        if (adm == null || adm.isEmpty()) {
            reportAdStatFail(placementId, "image", "empty_adm");
            if (callback != null) {
                callback.onAdFailed(placementId, -1, "Empty ADM");
            }
            return;
        }

        if (BannerHtmlPreparer.looksLikeVast(adm)) {
            reportAdStatFail(placementId, "image", "vast_in_banner_path");
            SDKLogger.e(TAG, "Banner path received VAST ADM for placement " + placementId);
            if (callback != null) {
                callback.onAdFailed(placementId, -1, "Banner placement returned VAST markup");
            }
            return;
        }

        if (handleRenderOverride(placementId, adm, getEffectiveAdPosition(),
                AdType.Type.IMAGE, callback)) {
            SDKLogger.d(TAG, "Image ad view rendering overridden by host app");
            trace.callbackOrder("onAdLoaded+onAdDisplayed (override)");
            fireAdLoadedAndDisplayed(placementId, callback);
            return;
        }

        WebView bannerWebView = BannerViewFactory.createBanner(
                context,
                adm,
                null,
                trace,
                view -> notifyBannerDisplayedAfterLayout(placementId, view, callback, trace));

        root.addView(bannerWebView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        trace.callbackOrder("onAdLoaded");
        fireAdLoaded(placementId, callback);
        SDKLogger.d(TAG, "Embedded banner WebView created for placement " + placementId);
    }

    private void notifyBannerDisplayedAfterLayout(String placementId, View bannerView,
            AdCallback callback, BannerAdTrace trace) {
        if (bannerView == null) {
            fireAdDisplayed(placementId, callback);
            return;
        }
        final java.util.concurrent.atomic.AtomicBoolean fired = new java.util.concurrent.atomic.AtomicBoolean(false);
        final int[] attempts = {0};
        Runnable tryFire = new Runnable() {
            @Override
            public void run() {
                if (fired.get()) {
                    return;
                }
                attempts[0]++;
                if ((!bannerView.isAttachedToWindow()
                        || bannerView.getWidth() <= 0
                        || bannerView.getHeight() <= 0)
                        && attempts[0] < 30) {
                    bannerView.postDelayed(this, 100);
                    return;
                }
                fired.set(true);
                if (trace != null) {
                    trace.callbackOrder("onAdDisplayed");
                    if (bannerView instanceof WebView) {
                        trace.layout((WebView) bannerView);
                    }
                }
                fireAdDisplayed(placementId, callback);
            }
        };
        bannerView.post(tryFire);
    }

    private static void fireVideoAdUiReady(String placementId, AdCallback callback) {
        if (callback == null || placementId == null) {
            return;
        }
        callback.onAdLoaded(placementId);
        callback.onAdDisplayed(placementId);
        callback.onVideoAdStarted(placementId);
    }

    private static void fireVideoAdCompleted(String placementId, AdCallback callback, AtomicBoolean completed,
            AtomicBoolean skipped, VideoAdFormat format) {
        if (callback == null || placementId == null || skipped.get()) {
            return;
        }
        if (!completed.compareAndSet(false, true)) {
            return;
        }
        try {
            callback.onVideoAdCompleted(placementId);
            if (format == VideoAdFormat.REWARDED) {
                callback.onUserRewarded(placementId);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void fireVideoAdSkipped(String placementId, AdCallback callback, AtomicBoolean completed,
            AtomicBoolean skipped) {
        if (callback == null || placementId == null || completed.get()) {
            return;
        }
        if (!skipped.compareAndSet(false, true)) {
            return;
        }
        try {
            callback.onVideoAdSkipped(placementId);
        } catch (Throwable ignored) {
        }
    }

    private static void fireAdClosed(String placementId, AdCallback callback) {
        if (callback == null || placementId == null) {
            return;
        }
        try {
            callback.onAdClosed(placementId);
        } catch (Throwable ignored) {
        }
    }

    private static void fireAdClosedOnce(String placementId, AdCallback callback, AtomicBoolean closed) {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        fireAdClosed(placementId, callback);
    }

    private static void attachVideoLifecycleCallbacks(BidscubeVastVideoPlayer videoPlayer, String placementId,
            AdCallback callback, AtomicBoolean completed, AtomicBoolean skipped, VideoAdFormat format) {
        if (videoPlayer == null) {
            return;
        }
        videoPlayer.setOnVideoCompletionListener(new BidscubeVastVideoPlayer.OnVideoCompletionListener() {
            @Override
            public void onVideoCompleted() {
                fireVideoAdCompleted(placementId, callback, completed, skipped, format);
            }

            @Override
            public void onVideoSkipped() {
                fireVideoAdSkipped(placementId, callback, completed, skipped);
            }
        });
    }

    /** Semi-transparent chip close for fullscreen post-video (matches skip/close overlay styling). */
    private Button buildFullscreenChipCloseControl(Runnable onDismiss) {
        Button btn = new Button(context);
        btn.setText("✕");
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, TvRemoteChrome.isTelevision(context) ? 16 : 14);
        btn.setTextColor(Color.WHITE);
        btn.setAllCaps(false);
        btn.setBackground(TvRemoteChrome.chipBackground(context, false));
        int padH = overlayDp(context, TvRemoteChrome.isTelevision(context) ? 16 : 10);
        int padV = overlayDp(context, TvRemoteChrome.isTelevision(context) ? 10 : 4);
        btn.setPadding(padH, padV, padH, padV);
        int min = overlayDp(context, TvRemoteChrome.controlMinHeightDp(context));
        btn.setMinWidth(min);
        btn.setMinHeight(min);
        TvRemoteChrome.applyFocusableChip(btn);
        btn.setContentDescription(context.getString(R.string.bidscube_cd_close_ad));
        btn.setOnClickListener(v -> {
            if (onDismiss != null) {
                onDismiss.run();
            }
        });
        return btn;
    }

    private static int overlayDp(Context context, int dp) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, context.getResources().getDisplayMetrics());
    }

    /** Corner close control for overlays / embedded SDK ad slots. */
    private ImageButton buildCloseAdControl(Runnable onDismiss, String placementId, AdCallback callback) {
        ImageButton btn = new ImageButton(context);
        btn.setImageResource(R.drawable.close_small_24);
        btn.setBackgroundColor(0xE0F44336);
        float density = context.getResources().getDisplayMetrics().density;
        int pad = (int) (8 * density + 0.5f);
        btn.setPadding(pad, pad, pad, pad);
        btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btn.setColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN);
        btn.setContentDescription(context.getString(R.string.bidscube_cd_close_ad));
        btn.setElevation(10f * density);
        btn.setOnClickListener(v -> {
            try {
                if (onDismiss != null) {
                    onDismiss.run();
                }
            } catch (Throwable t) {
                SDKLogger.d(TAG, "ad close dismiss: " + t.getMessage());
            }
            fireAdClosed(placementId, callback);
        });
        return btn;
    }

    private static void mountCloseOnFrame(FrameLayout host, View close) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        int m = (int) (4 * host.getResources().getDisplayMetrics().density + 0.5f);
        lp.setMargins(m, m, m, m);
        host.addView(close, lp);
        close.bringToFront();
        if (TvRemoteChrome.isTelevision(host.getContext())) {
            close.requestFocus();
        }
    }

    /**
     * Optional Activity supplied before show/load (e.g. from MAX adapter show callbacks).
     */
    void setDisplayActivity(Activity activity) {
        this.displayActivity = activity;
    }

    Activity getDisplayActivity() {
        return displayActivity;
    }

    private String videoCacheKey(String placementId, VideoAdFormat format) {
        return placementId + ":" + format.name();
    }

    void preloadVideoAd(String placementId, String url, VideoAdFormat format, AdCallback callback) {
        HttpProvider.sendGetRequest(url, new BidscubeCallback() {
            @Override
            public void onSuccess(int responseCode, BidscubeResponse responseBody) {
                final String adm = sanitizeAdm(responseBody.getAdm());
                if (adm == null || adm.isEmpty()) {
                    reportAdStatFail(placementId, "video", "empty_adm");
                    if (callback != null) {
                        callback.onAdFailed(placementId, AdErrorCode.NO_FILL, "Empty video ADM");
                    }
                    return;
                }
                if (!VastParser.validateVastStructure(adm)) {
                    reportAdStatFail(placementId, "video", "invalid_vast");
                    if (callback != null) {
                        callback.onAdFailed(placementId, AdErrorCode.INVALID_RESPONSE, "Invalid VAST response");
                    }
                    return;
                }
                videoPreloadCache.put(videoCacheKey(placementId, format),
                        new CachedVideoAd(placementId, adm, responseBody.getPosition(), format));
                if (callback != null) {
                    callback.onAdLoaded(placementId);
                }
            }

            @Override
            public void onFail(Exception e) {
                deliverAdFailure(placementId, "video", callback, e);
            }
        });
    }

    void preloadImageAd(String placementId, String url, AdCallback callback) {
        HttpProvider.sendGetRequest(url, new BidscubeCallback() {
            @Override
            public void onSuccess(int responseCode, BidscubeResponse responseBody) {
                final String adm = sanitizeAdm(responseBody.getAdm());
                if (adm == null || adm.isEmpty()) {
                    reportAdStatFail(placementId, "image", "empty_adm");
                    if (callback != null) {
                        callback.onAdFailed(placementId, AdErrorCode.NO_FILL, "Empty image ADM");
                    }
                    return;
                }
                imagePreloadCache.put(placementId, responseBody);
                if (callback != null) {
                    callback.onAdLoaded(placementId);
                }
            }

            @Override
            public void onFail(Exception e) {
                deliverAdFailure(placementId, "image", callback, e);
            }
        });
    }

    boolean consumeCachedVideoAd(String placementId, VideoAdFormat format) {
        return videoPreloadCache.containsKey(videoCacheKey(placementId, format));
    }

    boolean consumeCachedImageAd(String placementId) {
        return imagePreloadCache.containsKey(placementId);
    }

    void showCachedVideoAd(String placementId, VideoAdFormat format, AdCallback callback) {
        CachedVideoAd cached = videoPreloadCache.remove(videoCacheKey(placementId, format));
        if (cached == null) {
            if (callback != null) {
                callback.onAdFailed(placementId, AdErrorCode.INVALID_RESPONSE, "No cached video ad");
            }
            return;
        }
        runOnUiThread(() -> presentVideoAdResponse(placementId, cached.getAdm(), cached.getPosition(), format, callback));
    }

    void showCachedImageAd(String placementId, AdCallback callback) {
        BidscubeResponse cached = imagePreloadCache.remove(placementId);
        if (cached == null) {
            if (callback != null) {
                callback.onAdFailed(placementId, AdErrorCode.INVALID_RESPONSE, "No cached image ad");
            }
            return;
        }
        runOnUiThread(() -> presentImageAdResponse(placementId, cached, callback));
    }

    void clearPreloadCache() {
        videoPreloadCache.clear();
        imagePreloadCache.clear();
    }

    // Try to resolve an Activity from display override or the stored Context.
    private Activity resolveActivityContext() {
        Activity display = displayActivity;
        if (display != null && !display.isFinishing()) {
            return display;
        }
        if (context == null) {
            return null;
        }
        if (context instanceof Activity) {
            Activity activity = (Activity) context;
            return activity.isFinishing() ? null : activity;
        }
        android.content.Context ctx = context;
        while (ctx instanceof android.content.ContextWrapper) {
            if (ctx instanceof Activity) {
                Activity activity = (Activity) ctx;
                return activity.isFinishing() ? null : activity;
            }
            ctx = ((android.content.ContextWrapper) ctx).getBaseContext();
            if (ctx == null) {
                break;
            }
        }
        return null;
    }

    private void runOnUiThread(Runnable action) {
        if (action == null) {
            return;
        }
        Activity activity = resolveActivityContext();
        if (activity != null) {
            activity.runOnUiThread(action);
            return;
        }
        mainHandler.post(action);
    }

    private static void invokeAdFailed(AdCallback callback, String placementId, int errorCode, String message) {
        if (callback == null) {
            return;
        }
        try {
            callback.onAdFailed(placementId, errorCode, message);
        } catch (Throwable callbackError) {
            SDKLogger.e(TAG, "AdCallback.onAdFailed threw: " + callbackError.getMessage(), callbackError);
        }
    }

    private void deliverAdFailure(String placementId, String format, AdCallback callback, Throwable error) {
        final int code = AdErrorCode.fromException(error);
        final String message = AdErrorCode.messageFor(error);
        SDKLogger.e(TAG, "Ad request failed (" + format + ") placement=" + placementId
                + " code=" + code + " (" + AdErrorCode.describe(code) + "): " + message, error);
        Log.e(INTEGRATION, format + " ad: request failed placement=" + placementId
                + " code=" + code + " error=" + message, error);
        reportAdStatFail(placementId, format, message);
        runOnUiThread(() -> invokeAdFailed(callback, placementId, code, message));
    }

    private Activity requireActivityForDialog(String placementId, String format, AdCallback callback) {
        Activity activity = resolveActivityContext();
        if (activity == null) {
            deliverAdFailure(placementId, format, callback, new BidscubeRequestException(
                    AdErrorCode.NO_ACTIVITY_CONTEXT,
                    "Activity context is required to display ads. Pass an Activity when showing ads "
                            + "(for example from the MAX adapter show callback)."));
            return null;
        }
        return activity;
    }

    /**
     * Sets the current ad position for windowed ads (manual override)
     */
    public void setAdPosition(AdPosition position) {
        this.currentAdPosition = position;
        SDKLogger.d(TAG, "Manual ad position set to: " + position);
    }

    /**
     * Sets the ad position from response
     */
    public void setResponseAdPosition(int responsePosition) {
        this.responseAdPosition = AdPosition.fromResponseValue(responsePosition);
        SDKLogger.d(TAG,
                "Response ad position set to: " + this.responseAdPosition + " (value: " + responsePosition + ")");
    }

    /**
     * Gets the effective ad position (response position takes precedence)
     */
    public AdPosition getEffectiveAdPosition() {
        if (responseAdPosition != AdPosition.UNKNOWN) {
            return responseAdPosition;
        }
        return currentAdPosition;
    }

    /**
     * Gets the current ad position (manual override)
     */
    public AdPosition getCurrentAdPosition() {
        return currentAdPosition;
    }

    /**
     * Gets the response ad position
     */
    public AdPosition getResponseAdPosition() {
        return responseAdPosition;
    }

    /**
     * Allows host app to intercept rendering if their callback opts-in.
     */
    private boolean handleRenderOverride(String placementId,
                                         String adm,
                                         AdPosition position,
                                         AdType.Type renderType,
                                         AdCallback callback) {
        if (callback == null || adm == null || adm.isEmpty()) {
            return false;
        }
        try {
            // sanitize ADM before passing to the host app so wrappers like document.write(...) are removed
            String cleanAdm = sanitizeAdm(adm);
            AdRenderContext context = new AdRenderContext(placementId, cleanAdm, position, renderType);
            boolean handled = callback.onAdRenderOverride(context);
            if (handled) {
                SDKLogger.d(TAG, "Render override accepted for placement " + placementId + " (" + renderType + ")");
            }
            return handled;
        } catch (Exception e) {
            SDKLogger.e(TAG, "Render override handler threw for placement " + placementId + ": " + e.getMessage());
            return false;
        }
    }

    private String sanitizeAdm(String adm) {
        return AdmSanitizer.sanitize(adm);
    }


    /**
     * Helper method to send HTTP requests and parse responses into BidscubeResponse
     * Reduces code duplication across ad display methods
     */
    private void sendAdRequest(String url, BidscubeCallback callback) {
        HttpProvider.sendGetRequest(url, callback);
    }

    /**
     * Checks if positioning should be applied based on current selection
     *
     * @return true if positioning should be applied, false if no regulation needed
     */
    public boolean shouldApplyPositioning() {
        AdPosition effectivePosition = getEffectiveAdPosition();
        return effectivePosition != AdPosition.UNKNOWN && effectivePosition != AdPosition.FULL_SCREEN;
    }

    /**
     * Gets a human-readable description of the current positioning behavior
     *
     * @return String describing the current positioning behavior
     */
    public String getPositioningDescription() {
        AdPosition effectivePosition = getEffectiveAdPosition();
        if (shouldApplyPositioning()) {
            return "Positioning applied for: " + effectivePosition + " (from " +
                    (responseAdPosition != AdPosition.UNKNOWN ? "response" : "manual") + ")";
        } else {
            return "No position regulation - natural display";
        }
    }

    /**
     * Centers a full screen dialog content
     */
    private void centerFullScreenDialog(Dialog dialog, LinearLayout container) {

        container.setGravity(Gravity.CENTER);

        Window window = dialog.getWindow();
        if (window != null) {
            window.setGravity(Gravity.CENTER);
        }

        SDKLogger.d(TAG, "Centered full screen dialog content");
    }

    /**
     * Centers a full screen dialog content (FrameLayout version)
     */
    private void centerFullScreenDialog(Dialog dialog, FrameLayout container) {

        Window window = dialog.getWindow();
        if (window != null) {
            window.setGravity(Gravity.CENTER);
        }

        SDKLogger.d(TAG, "Centered full screen dialog content (FrameLayout)");
    }

    /**
     * Gets the display name for the current position
     */
    private String getPositionDisplayName() {
        AdPosition effectivePosition = getEffectiveAdPosition();
        switch (effectivePosition) {
            case ABOVE_THE_FOLD:
                return "Above the Fold";
            case MAYBE_DEPENDING_ON_SCREEN_SIZE:
                return "Maybe Depending on Screen Size";
            case BELOW_THE_FOLD:
                return "Below the Fold";
            case HEADER:
                return "Header";
            case FOOTER:
                return "Footer";
            case SIDEBAR:
                return "Sidebar";
            case FULL_SCREEN:
                return "Full Screen";
            case UNKNOWN:
            default:
                return "Center";
        }
    }


    /**
     * Show image ad with display mode determined by response position
     * This method respects the position value from the ad response
     */
    void showImageAdWithResponsePosition(String placementId, String url, AdCallback callback) {
        sendAdRequest(url, new BidscubeCallback() {
            @Override
            public void onSuccess(int responseCode, BidscubeResponse response) {
                runOnUiThread(() -> presentImageAdResponse(placementId, response, callback));
            }

            @Override
            public void onFail(Exception e) {
                deliverAdFailure(placementId, "image", callback, e);
            }
        });
    }

    private void presentImageAdResponse(String placementId, BidscubeResponse response, AdCallback callback) {
        try {
            setResponseAdPosition(response.getPosition());
            AdPosition effectivePosition = getEffectiveAdPosition();

            SDKLogger.d(TAG, "Image ad response position: " + response.getPosition() + " -> " + effectivePosition);

            final String adm = sanitizeAdm(response.getAdm());
            if (adm == null || adm.isEmpty()) {
                SDKLogger.e(TAG, "Empty ADM for placement " + placementId);
                reportAdStatFail(placementId, "image", "empty_adm");
                if (callback != null) callback.onAdFailed(placementId, -1, "Empty ADM");
                return;
            }

            try {
                try {
                    NativeAdBinder.clearAttachedBanner();
                } catch (Throwable ignored) {
                }

                if (currentBanner != null) {
                    currentBanner.destroy();
                    currentBanner = null;
                }
                if (overlayContainer != null && overlayContainer.getParent() instanceof ViewGroup) {
                    ((ViewGroup) overlayContainer.getParent()).removeView(overlayContainer);
                }
                overlayContainer = null;
            } catch (Exception ex) {
                SDKLogger.d(TAG, "Error cleaning previous banner overlay: " + ex.getMessage());
            }

            if (BannerHtmlPreparer.looksLikeVast(adm)) {
                reportAdStatFail(placementId, "image", "vast_in_banner_path");
                SDKLogger.e(TAG, "showImageAd received VAST ADM for placement " + placementId);
                if (callback != null) {
                    callback.onAdFailed(placementId, -1, "Banner placement returned VAST markup");
                }
                return;
            }

            if (handleRenderOverride(placementId, adm, effectivePosition, AdType.Type.IMAGE, callback)) {
                SDKLogger.d(TAG, "Image ad rendering overridden by host for placement " + placementId);
                fireAdLoadedAndDisplayed(placementId, callback);
                return;
            }

            final BannerAdTrace trace = BannerAdTrace.start(placementId, "showImageAd");
            trace.admStage("responseAdm", adm);
            currentBanner = BannerViewFactory.createBanner(context, adm, null, trace,
                    view -> notifyBannerDisplayedAfterLayout(placementId, view, callback, trace));

            int defaultHeightPx = (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 250, context.getResources().getDisplayMetrics());

            FrameLayout.LayoutParams bannerParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);

            if (effectivePosition == AdPosition.FULL_SCREEN) {
                bannerParams.width = ViewGroup.LayoutParams.MATCH_PARENT;
                bannerParams.height = ViewGroup.LayoutParams.MATCH_PARENT;
                bannerParams.gravity = Gravity.CENTER;
            } else {
                switch (effectivePosition) {
                    case HEADER:
                        bannerParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                        break;
                    case FOOTER:
                        bannerParams.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                        break;
                    case SIDEBAR:
                        bannerParams.gravity = Gravity.LEFT | Gravity.CENTER_VERTICAL;
                        break;
                    default:
                        bannerParams.gravity = Gravity.CENTER;
                        break;
                }
            }

            float density = context.getResources().getDisplayMetrics().density;
            int closeBarPx = (int) (48 * density + 0.5f);

            int overlayHeight = (bannerParams.height == ViewGroup.LayoutParams.WRAP_CONTENT)
                    ? defaultHeightPx
                    : bannerParams.height;

            RelativeLayout overlayRoot = new RelativeLayout(context);

            int totalOverlayHeight = (effectivePosition == AdPosition.FULL_SCREEN)
                    ? ViewGroup.LayoutParams.MATCH_PARENT
                    : ViewGroup.LayoutParams.WRAP_CONTENT;

            FrameLayout.LayoutParams overlayParams = new FrameLayout.LayoutParams(
                    bannerParams.width,
                    totalOverlayHeight,
                    bannerParams.gravity);
            overlayRoot.setLayoutParams(overlayParams);
            overlayRoot.setBackgroundColor(Color.parseColor("#33000000"));
            overlayRoot.setClickable(true);

            FrameLayout bannerSlot = new FrameLayout(context);
            bannerSlot.addView(currentBanner, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));

            TextView imageAdLabel = new TextView(context);
            imageAdLabel.setText(context.getString(R.string.bidscube_label_image_ad));
            imageAdLabel.setGravity(Gravity.CENTER);
            imageAdLabel.setTextColor(Color.WHITE);
            imageAdLabel.setBackgroundColor(0xDD2E7D32);
            imageAdLabel.setTextSize(13);
            int labelPadV = (int) (6 * density + 0.5f);
            imageAdLabel.setPadding(0, labelPadV, 0, labelPadV);

            Button closeRow = new Button(context);
            closeRow.setText(context.getString(R.string.bidscube_close_ad_button));
            closeRow.setTextColor(Color.WHITE);
            closeRow.setTextSize(14);
            closeRow.setAllCaps(false);
            closeRow.setBackgroundColor(0xFFE53935);
            closeRow.setMinHeight(closeBarPx);
            int hPad = (int) (12 * density + 0.5f);
            closeRow.setPadding(hPad, (int) (8 * density + 0.5f), hPad, (int) (8 * density + 0.5f));

            Runnable dismissOverlay = () -> {
                try {
                    if (currentBanner != null) {
                        currentBanner.destroy();
                        currentBanner = null;
                    }
                    if (overlayContainer != null
                            && overlayContainer.getParent() instanceof ViewGroup) {
                        ((ViewGroup) overlayContainer.getParent()).removeView(overlayContainer);
                    }
                } catch (Throwable ignored) {
                }
                overlayContainer = null;
            };
            closeRow.setOnClickListener(v -> {
                dismissOverlay.run();
                fireAdClosed(placementId, callback);
            });

            LinearLayout strip = new LinearLayout(context);
            strip.setOrientation(LinearLayout.VERTICAL);
            strip.setId(View.generateViewId());
            int stripId = strip.getId();
            strip.setBackgroundColor(0xEE1B5E20);
            strip.setElevation(18f * density);
            strip.addView(imageAdLabel, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
            strip.addView(closeRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            RelativeLayout.LayoutParams stripLp = new RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            stripLp.addRule(RelativeLayout.ALIGN_PARENT_TOP);
            overlayRoot.addView(strip, stripLp);

            RelativeLayout.LayoutParams slotLp = new RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
            slotLp.addRule(RelativeLayout.BELOW, stripId);
            slotLp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
            if (effectivePosition != AdPosition.FULL_SCREEN) {
                int slotH = (overlayHeight == ViewGroup.LayoutParams.MATCH_PARENT)
                        ? defaultHeightPx
                        : overlayHeight;
                slotLp.height = slotH;
                slotLp.removeRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
            }
            overlayRoot.addView(bannerSlot, slotLp);

            overlayContainer = overlayRoot;

            Activity activity = resolveActivityContext();
            if (activity != null) {
                ViewGroup root = activity.findViewById(android.R.id.content);
                if (root != null) {
                    overlayContainer.setClickable(true);
                    root.addView(overlayContainer);
                    overlayContainer.bringToFront();
                    overlayContainer.requestLayout();
                    if (currentBanner != null) currentBanner.requestLayout();
                    SDKLogger.d(TAG, "Image ad overlay (sized) added to activity content for placement " + placementId);
                    trace.callbackOrder("onAdLoaded");
                    fireAdLoaded(placementId, callback);
                } else {
                    SDKLogger.e(TAG, "Activity root (android.R.id.content) not found");
                    reportAdStatFail(placementId, "image", "activity_root_not_found");
                    if (callback != null)
                        callback.onAdFailed(placementId, -1, "Activity root not found");
                }
            } else {
                SDKLogger.e(TAG, "Could not resolve Activity from Context - ensure SDK initialized with an Activity context");
                reportAdStatFail(placementId, "image", "no_activity_context");
                if (callback != null)
                    callback.onAdFailed(placementId, -1, "Could not resolve Activity from Context");
            }
        } catch (Exception e) {
            SDKLogger.e(TAG, "Error rendering image ad: " + e.getMessage());
            reportAdStatFail(placementId, "image", e.getMessage());
            if (callback != null) callback.onAdFailed(placementId, -1, e.getMessage());
        }
    }


    /**
     * Creates image ad view
     */
    private View createImageAdView(String responseBody) {

        // sanitize ADM wrappers if present
        responseBody = sanitizeAdm(responseBody);

        if (currentBanner != null) {
            currentBanner.destroy();
            currentBanner = null;
        }

        currentBanner = BannerViewFactory.createBanner(context, responseBody);

        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(50, 16, 16, 16);
        container.addView(currentBanner);

        return container;
    }

    /**
     * Creates image ad view with close button
     */
    private ViewGroup createImageAdViewWithCloseButton(String responseBody, Dialog dialog) {

        // sanitize ADM wrappers (document.write etc.) before creating banner view
        responseBody = sanitizeAdm(responseBody);

        if (currentBanner != null) {
            currentBanner.destroy();
            currentBanner = null;
        }

        currentBanner = BannerViewFactory.createBanner(context, responseBody);

        float density = context.getResources().getDisplayMetrics().density;
        int closeBarPx = (int) (48 * density + 0.5f);

        RelativeLayout root = new RelativeLayout(context);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        TextView imageAdLabel = new TextView(context);
        imageAdLabel.setText(context.getString(R.string.bidscube_label_image_ad));
        imageAdLabel.setGravity(Gravity.CENTER);
        imageAdLabel.setTextColor(Color.WHITE);
        imageAdLabel.setBackgroundColor(0xDD2E7D32);
        imageAdLabel.setTextSize(13);
        int labelPadV = (int) (6 * density + 0.5f);
        imageAdLabel.setPadding(0, labelPadV, 0, labelPadV);

        Button closeRow = new Button(context);
        closeRow.setText(context.getString(R.string.bidscube_close_ad_button));
        closeRow.setTextColor(Color.WHITE);
        closeRow.setTextSize(14);
        closeRow.setAllCaps(false);
        closeRow.setBackgroundColor(0xFFE53935);
        closeRow.setMinHeight(closeBarPx);
        int hPad = (int) (12 * density + 0.5f);
        closeRow.setPadding(hPad, (int) (8 * density + 0.5f), hPad, (int) (8 * density + 0.5f));
        closeRow.setOnClickListener(v -> {
            try {
                if (currentBanner != null) {
                    currentBanner.destroy();
                    currentBanner = null;
                }
            } catch (Throwable ignored) {
            }
            try {
                if (dialog != null) {
                    dialog.dismiss();
                }
            } catch (Throwable ignored) {
            }
        });

        LinearLayout strip = new LinearLayout(context);
        strip.setOrientation(LinearLayout.VERTICAL);
        strip.setId(View.generateViewId());
        int stripId = strip.getId();
        strip.setBackgroundColor(0xEE2E7D32);
        strip.setElevation(14f * density);
        strip.addView(imageAdLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        strip.addView(closeRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        RelativeLayout.LayoutParams stripLp = new RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        stripLp.addRule(RelativeLayout.ALIGN_PARENT_TOP);
        root.addView(strip, stripLp);

        final AdPosition position = getCurrentAdPosition();

        FrameLayout bannerSlot = new FrameLayout(context);
        RelativeLayout.LayoutParams slotLp = new RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT);
        slotLp.addRule(RelativeLayout.BELOW, stripId);
        slotLp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
        root.addView(bannerSlot, slotLp);

        FrameLayout.LayoutParams bannerParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);

        if (shouldApplyPositioning()) {
            switch (position) {
                case HEADER:
                    bannerParams.gravity = Gravity.TOP;
                    break;
                case FOOTER:
                    bannerParams.gravity = Gravity.BOTTOM;
                    break;
                default:
                    bannerParams.gravity = Gravity.CENTER;
                    break;
            }
        }

        bannerSlot.addView(currentBanner, bannerParams);

        SDKLogger.d(TAG, "Image ad positioned: " + getPositioningDescription());

        return root;
    }

    /**
     * Show video ad with display mode determined by response position
     * This method respects the position value from the ad response
     */
    void showVideoAdWithResponsePosition(String placementId, String url, AdCallback callback) {
        showVideoAdWithResponsePosition(placementId, url, VideoAdFormat.INTERSTITIAL, callback);
    }

    /**
     * Show a fullscreen video ad directly from inline VAST markup (no network). For QA / debug use.
     */
    void showVideoAdFromVastMarkup(String placementId, String vastXml, AdCallback callback) {
        runOnUiThread(() -> {
            Activity dialogActivity = requireActivityForDialog(placementId, "video", callback);
            if (dialogActivity == null) {
                return;
            }
            try {
                final String adm = sanitizeAdm(vastXml);
                Log.i(INTEGRATION, "video ad: inline VAST placement=" + placementId
                        + " admChars=" + (adm != null ? adm.length() : 0));
                if (!VastParser.validateVastStructure(adm)) {
                    deliverAdFailure(placementId, "video", callback, new BidscubeRequestException(
                            AdErrorCode.DISPLAY_ERROR, "Invalid VAST markup"));
                    return;
                }
                VastParser.analyzeVast(adm);
                displayFullscreenVideoAd(placementId, adm, VideoAdFormat.INTERSTITIAL, callback, dialogActivity);
            } catch (Throwable displayError) {
                deliverAdFailure(placementId, "video", callback, displayError instanceof Exception
                        ? (Exception) displayError
                        : new BidscubeRequestException(AdErrorCode.DISPLAY_ERROR, displayError.getMessage()));
            }
        });
    }

    private void displayFullscreenVideoAd(String placementId, String adm, VideoAdFormat format,
            AdCallback callback, Activity dialogActivity) {
        FullscreenVideoAdActivity.launch(dialogActivity, this, placementId, adm, format, callback);
    }

    /**
     * Binds a fullscreen interstitial or rewarded video into {@link FullscreenVideoAdActivity}.
     * The host activity is paused for the duration, which suspends game audio.
     */
    public void renderFullscreenVideo(FullscreenVideoAdActivity host, FrameLayout frameContainer,
            String placementId, String adm, VideoAdFormat format, AdCallback callback) {
        String vastRedirectUrl = VastParser.getClickThroughUrl(adm);
        BidscubeVastVideoPlayer videoPlayer = createVastVideoPlayer(host, adm, vastRedirectUrl);
        if (!videoPlayer.isVideoSupported()) {
            if (callback != null) {
                callback.onAdFailed(placementId, videoPlayer.getUnsupportedErrorCode(),
                        videoPlayer.getUnsupportedErrorMessage());
            }
            host.finish();
            return;
        }
        AtomicBoolean completed = new AtomicBoolean(false);
        AtomicBoolean skipped = new AtomicBoolean(false);
        AtomicBoolean closed = new AtomicBoolean(false);
        AtomicBoolean endCardShown = new AtomicBoolean(false);
        videoPlayer.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        frameContainer.addView(videoPlayer);
        attachFullscreenVideoControls(frameContainer, adm, videoPlayer, placementId,
                callback, completed, skipped, closed, endCardShown, format, host);

        Log.i(INTEGRATION, "video ad: playVast (fullscreen activity) player="
                + videoPlayer.getClass().getSimpleName());
        videoPlayer.playVast(adm, false);
        currentVideoPlayer = videoPlayer;

        fireVideoAdUiReady(placementId, callback);
        SDKLogger.d(TAG, "Video ad displayed fullscreen activity format=" + format);
    }

    private void handleFullscreenBack(
            FullscreenVideoAdActivity host,
            VideoAdFormat format,
            AtomicBoolean completed,
            AtomicBoolean skippable,
            BidscubeVastVideoPlayer videoPlayer,
            FullscreenVideoSessionController session,
            FrameLayout frameContainer,
            CompanionAd postVideoCompanion,
            String vastXml,
            String placementId,
            AdCallback callback,
            AtomicBoolean closed,
            AtomicBoolean skipped,
            VideoSkipControlOverlay[] skipOverlay,
            VideoEndCardOverlay[] staticEndCard,
            VideoHtmlCompanionOverlay[] htmlEndCard,
            View[] manualCloseButton,
            Runnable requestClose,
            AtomicBoolean viewVoid) {
        FullscreenBackPolicy.Action action = FullscreenBackPolicy.onBack(
                format, completed.get(), skippable.get());
        switch (action) {
            case IGNORE:
                host.debug("back ignored");
                break;
            case CONFIRM_REWARD_FORFEIT:
                host.debug("back — reward warning");
                host.showRewardForfeitWarning(() -> forfeitFullscreenView(
                        host, videoPlayer, viewVoid, completed, requestClose));
                break;
            case SKIP:
                host.debug("back skip");
                try {
                    if (!completed.get() && !skipped.get()) {
                        videoPlayer.skipVideo();
                    }
                } catch (Throwable ignored) {
                    if (session.shouldFireSkipped()) {
                        fireVideoAdSkipped(placementId, callback, completed, skipped);
                    }
                    FullscreenPostVideoAction post = session.onSkipped();
                    applyFullscreenPostVideoAction("BACK_SKIP", post, frameContainer, postVideoCompanion, vastXml,
                            videoPlayer, placementId, callback, closed, skipOverlay, staticEndCard, htmlEndCard,
                            manualCloseButton, host, requestClose);
                }
                break;
            case CLOSE:
                requestClose.run();
                break;
            default:
                break;
        }
    }

    private void forfeitFullscreenView(
            FullscreenVideoAdActivity host,
            BidscubeVastVideoPlayer videoPlayer,
            AtomicBoolean viewVoid,
            AtomicBoolean completed,
            Runnable requestClose) {
        if (!FullscreenBackPolicy.leavingVoidsView(completed.get()) || host.isForfeited()) {
            requestClose.run();
            return;
        }
        viewVoid.set(true);
        host.markForfeited();
        host.debug("left before complete — view not counted");
        try {
            videoPlayer.release();
        } catch (Throwable ignored) {
        }
        if (currentVideoPlayer == videoPlayer) {
            currentVideoPlayer = null;
        }
        requestClose.run();
    }

    void showVideoAdWithResponsePosition(String placementId, String url, VideoAdFormat format, AdCallback callback) {
        HttpProvider.sendGetRequest(url, new BidscubeCallback() {
            @Override
            public void onSuccess(int responseCode, BidscubeResponse responseBody) {
                runOnUiThread(() -> {
                    final String adm = sanitizeAdm(responseBody.getAdm());
                    Log.i(INTEGRATION, "video ad: bid response OK placement=" + placementId + " http=" + responseCode
                            + " admChars=" + (adm != null ? adm.length() : 0)
                            + " responsePos=" + responseBody.getPosition());
                    presentVideoAdResponse(placementId, adm, responseBody.getPosition(), format, callback);
                });
            }

            @Override
            public void onFail(Exception e) {
                deliverAdFailure(placementId, "video", callback, e);
            }
        });
    }

    private void presentVideoAdResponse(String placementId, String adm, int responsePosition,
            VideoAdFormat format, AdCallback callback) {
        Activity dialogActivity = requireActivityForDialog(placementId, "video", callback);
        if (dialogActivity == null) {
            return;
        }
        try {
            setResponseAdPosition(responsePosition);
            AdPosition effectivePosition = getEffectiveAdPosition();

            SDKLogger.d(TAG, "Video ad response position: " + responsePosition + " -> " + effectivePosition);

            if (adm == null || adm.isEmpty()) {
                reportAdStatFail(placementId, "video", "empty_adm");
                if (callback != null) {
                    callback.onAdFailed(placementId, AdErrorCode.NO_FILL, "Empty video ADM");
                }
                return;
            }

            if (handleRenderOverride(placementId, adm, effectivePosition, AdType.Type.VIDEO, callback)) {
                SDKLogger.d(TAG, "Video ad rendering overridden by host app");
                Log.i(INTEGRATION, "video ad: host onAdRenderOverride handled UI");
                fireVideoAdUiReady(placementId, callback);
                return;
            }

            SDKLogger.v("VastResponse", adm);
            VastParser.analyzeVast(adm);
            String vastRedirectUrl = VastParser.getClickThroughUrl(adm);

            if (VideoTvPolicy.shouldPresentFullscreen(dialogActivity, effectivePosition)) {
                SDKLogger.d(TAG, "Fullscreen video ad (position=" + effectivePosition + ", format=" + format
                        + ", tv=" + TelevisionDetector.isTelevision(dialogActivity) + ")");
                displayFullscreenVideoAd(placementId, adm, format, callback, dialogActivity);
                return;
            }

            SDKLogger.d(TAG, "Response indicates windowed display for video ad");

            Dialog dialog = new Dialog(dialogActivity);
            String positionName = getPositionDisplayName();
            dialog.setTitle("Video Ad - " + positionName);

            FrameLayout frameContainer = new FrameLayout(dialogActivity);
            frameContainer.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));

            BidscubeVastVideoPlayer videoPlayer = createVastVideoPlayer(adm, vastRedirectUrl);
            if (!videoPlayer.isVideoSupported()) {
                if (callback != null) {
                    callback.onAdFailed(placementId, videoPlayer.getUnsupportedErrorCode(),
                            videoPlayer.getUnsupportedErrorMessage());
                }
                return;
            }
            AtomicBoolean completed = new AtomicBoolean(false);
            AtomicBoolean skipped = new AtomicBoolean(false);
            AtomicBoolean closed = new AtomicBoolean(false);
            attachVideoLifecycleCallbacks(videoPlayer, placementId, callback, completed, skipped, format);
            int heightPx = (int) TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP, 300, context.getResources().getDisplayMetrics());
            videoPlayer.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, heightPx));

            frameContainer.addView(videoPlayer);
            attachVideoSkipCloseOverlay(frameContainer, adm, videoPlayer, placementId,
                    callback, completed, skipped, closed, dialog);
            dialog.setContentView(frameContainer);

            Window window = dialog.getWindow();
            if (window != null) {
                int dialogWidth = (int) (context.getResources().getDisplayMetrics().widthPixels * 0.8);
                int dialogHeight = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.7);
                positionWindowedDialog(window, dialogWidth, dialogHeight);
            }

            dialog.show();
            Log.i(INTEGRATION, "video ad: playVast (windowed dialog) player="
                    + videoPlayer.getClass().getSimpleName());
            videoPlayer.playVast(adm, false);
            currentVideoPlayer = videoPlayer;

            fireVideoAdUiReady(placementId, callback);
            SDKLogger.d(TAG, "Video ad displayed windowed with position: " + responsePosition
                    + " -> " + effectivePosition);
        } catch (Throwable displayError) {
            deliverAdFailure(placementId, "video", callback, displayError instanceof Exception
                    ? (Exception) displayError
                    : new BidscubeRequestException(AdErrorCode.DISPLAY_ERROR, displayError.getMessage()));
        }
    }

    /**
     * Shows post-video buttons (exit and install) and hides skip button
     */
    private void showPostVideoButtons(Button exitBtn, Button installBtn, Button skipBtn) {
        exitBtn.setVisibility(View.VISIBLE);
        installBtn.setVisibility(View.VISIBLE);
        skipBtn.setVisibility(View.GONE);
        SDKLogger.d(TAG, "Post-video buttons displayed");
    }

    /**
     * Shows native ad in full screen
     */
    private void showNativeAdFullScreen(String url) {

        HttpProvider.sendGetRequest(url, new BidscubeCallback() {
            @Override
            public void onSuccess(int responseCode, BidscubeResponse responseBody) {
                runOnUiThread(() -> {
                    Activity dialogActivity = resolveActivityContext();
                    if (dialogActivity == null) {
                        SDKLogger.e(TAG, "Cannot show native ad: Activity context required");
                        return;
                    }

                    setResponseAdPosition(responseBody.getPosition());

                    if (getEffectiveAdPosition() == AdPosition.FULL_SCREEN) {
                        SDKLogger.d(TAG, "Response indicates full screen display for native ad");
                    }

                    SDKLogger.d(TAG, "Native ad response received: " + responseBody);

                    Dialog dialog = new Dialog(dialogActivity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);

                    NativeAd nativeAd = NativeAdParser.parseFromAdm(responseBody.getAdm());
                    if (nativeAd != null) {

                        NativeAdView nativeAdView = new NativeAdView(context);

                        nativeAdView.setNativeAd(nativeAd);

                        nativeAdView.setLayoutParams(new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT));

                        Button closeBtn = new Button(context);
                        closeBtn.setText("Close");
                        closeBtn.setBackgroundColor(0xFFF44336);
                        closeBtn.setTextColor(Color.WHITE);
                        closeBtn.setOnClickListener(v -> dialog.dismiss());

                        LinearLayout container = new LinearLayout(context);
                        container.setOrientation(LinearLayout.VERTICAL);
                        container.setPadding(32, 32, 32, 32);
                        container.setGravity(Gravity.CENTER);
                        container.addView(nativeAdView);
                        container.addView(closeBtn);

                        dialog.setContentView(container);

                        Window window = dialog.getWindow();
                        if (window != null) {
                            window.setGravity(Gravity.CENTER);
                        }

                        dialog.show();

                        currentNativeAd = nativeAdView;

                        SDKLogger.d(TAG, "Native ad displayed successfully in full screen with " +
                                (nativeAd.assets != null ? nativeAd.assets.size() : 0) + " assets");
                    } else {

                        showNativeAdErrorDialog(dialog, "Failed to parse native ad from JSON response");
                    }
                });
            }

            @Override
            public void onFail(Exception e) {
                SDKLogger.e(TAG, "Error loading native ad: " + AdErrorCode.messageFor(e), e);
                reportAdStatFail("", "native", AdErrorCode.messageFor(e));
                runOnUiThread(() -> {
                    try {
                        Activity activity = resolveActivityContext();
                        if (activity != null) {
                            showNativeAdErrorDialog(new Dialog(activity),
                                    "Error loading native ad: " + AdErrorCode.messageFor(e));
                        }
                    } catch (Throwable dialogError) {
                        SDKLogger.e(TAG, "Could not show native ad error dialog: " + dialogError.getMessage());
                    }
                });
            }
        });
    }

    /**
     * Shows error dialog for native ad failures
     */
    private void showNativeAdErrorDialog(Dialog dialog, String errorMessage) {
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(32, 32, 32, 32);
        container.setGravity(Gravity.CENTER);

        TextView errorText = new TextView(context);
        errorText.setText("Native Ad Error");
        errorText.setTextSize(20);
        errorText.setTextColor(0xFFF44336);
        errorText.setGravity(Gravity.CENTER);
        errorText.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView messageText = new TextView(context);
        messageText.setText(errorMessage);
        messageText.setTextSize(16);
        messageText.setTextColor(Color.BLACK);
        messageText.setGravity(Gravity.CENTER);
        messageText.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        Button closeBtn = new Button(context);
        closeBtn.setText("Close");
        closeBtn.setBackgroundColor(0xFFF44336);
        closeBtn.setTextColor(Color.WHITE);
        closeBtn.setOnClickListener(v -> dialog.dismiss());
        closeBtn.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        container.addView(errorText);
        container.addView(messageText);
        container.addView(closeBtn);

        dialog.setContentView(container);
        dialog.show();
    }

    /**
     * Shows native ad in full screen mode from a URL
     */
    public void showAdNativeFullScreenFromUrl(String placementId, String url, AdCallback callback) {
        Log.d(TAG, "Loading native ad from URL: " + url);

        HttpProvider.sendGetRequest(url, new BidscubeCallback() {
            @Override
            public void onSuccess(int responseCode, BidscubeResponse responseBody) {
                runOnUiThread(() -> {
                    Log.d(TAG, "Native ad response received from URL: " + responseBody);
                    setResponseAdPosition(responseBody.getPosition());
                    AdPosition effectivePosition = getEffectiveAdPosition();

                    // Parse native ad and give host a typed model to render (backwards-compatible)
                    String sanitized = sanitizeAdm(responseBody.getAdm());
                    com.bidscube.sdk.models.natives.NativeAd nativeAd = null;
                    try {
                        nativeAd = com.bidscube.sdk.network.NativeAdParser.parseFromAdm(sanitized);
                    } catch (Exception e) {
                        SDKLogger.d(TAG, "Failed to parse native ad model: " + e.getMessage());
                    }

                    // First allow host to render using the generic onAdRenderOverride (preferred)
                    boolean hostRendered = false;
                    try {
                        if (callback != null) {
                            com.bidscube.sdk.models.AdRenderContext ctx = new com.bidscube.sdk.models.AdRenderContext(placementId, sanitized, effectivePosition, AdType.Type.NATIVE, nativeAd);
                            hostRendered = callback.onAdRenderOverride(ctx);
                        }
                    } catch (Exception e) {
                        SDKLogger.e(TAG, "Host onAdRenderOverride threw: " + e.getMessage());
                    }

                    // If host implements the generic onAdRenderOverride, call it (pass parsed nativeAd in context)
                    if (!hostRendered) {
                        try {
                            if (callback != null) {
                                com.bidscube.sdk.models.AdRenderContext ctx2 = new com.bidscube.sdk.models.AdRenderContext(placementId, sanitized, effectivePosition, AdType.Type.NATIVE, nativeAd);
                                hostRendered = callback.onAdRenderOverride(ctx2);
                            }
                        } catch (Exception e) {
                            SDKLogger.e(TAG, "Host onAdRenderOverride (fallback) threw: " + e.getMessage());
                        }
                    }

                    if (hostRendered) {
                        com.bidscube.sdk.network.NativeImpressionTracker.fireIfNeeded(nativeAd, "host_render_override_fullscreen_url");
                        SDKLogger.d(TAG, "Native full screen ad rendering handled by host");
                        fireAdLoadedAndDisplayed(placementId, callback);
                        return;
                    }

                    // Fallback to the legacy generic render-override hook (HTML-based) as last resort
                    if (handleRenderOverride(placementId, responseBody.getAdm(), effectivePosition, AdType.Type.NATIVE, callback)) {
                        SDKLogger.d(TAG, "Native full screen ad rendering overridden by host app (legacy)");
                        fireAdLoadedAndDisplayed(placementId, callback);
                        return;
                    }

                    showNativeAdInDialog(sanitized, true, "URL", placementId, callback);
                });
            }

            @Override
            public void onFail(Exception e) {
                deliverAdFailure(placementId, "native", callback, e);
            }
        });
    }

    /**
     * Shows native ad in windowed mode from a URL
     */
    public void showAdNativeWindowedFromUrl(String placementId, String url, AdCallback callback) {
        Log.d(TAG, "Loading native ad from URL (windowed): " + url);

        HttpProvider.sendGetRequest(url, new BidscubeCallback() {
            @Override
            public void onSuccess(int responseCode, BidscubeResponse responseBody) {
                runOnUiThread(() -> {
                    Log.d(TAG, "Native ad response received from URL (windowed): " + responseBody);
                    setResponseAdPosition(responseBody.getPosition());
                    AdPosition effectivePosition = getEffectiveAdPosition();

                    String sanitized = sanitizeAdm(responseBody.getAdm());
                    com.bidscube.sdk.models.natives.NativeAd nativeAd = null;
                    try {
                        nativeAd = com.bidscube.sdk.network.NativeAdParser.parseFromAdm(sanitized);
                    } catch (Exception e) {
                        SDKLogger.d(TAG, "Failed to parse native ad model: " + e.getMessage());
                    }

                    // Preferred: allow host to render via the generic onAdRenderOverride (pass parsed native model)
                    boolean hostRendered = false;
                    try {
                        if (callback != null) {
                            com.bidscube.sdk.models.AdRenderContext ctx = new com.bidscube.sdk.models.AdRenderContext(placementId, sanitized, effectivePosition, AdType.Type.NATIVE, nativeAd);
                            hostRendered = callback.onAdRenderOverride(ctx);
                        }
                    } catch (Exception e) {
                        SDKLogger.e(TAG, "Host onAdRenderOverride threw: " + e.getMessage());
                    }

                    // If host implements the generic onAdRenderOverride, call it (pass parsed nativeAd in context)
                    if (!hostRendered) {
                        try {
                            if (callback != null) {
                                com.bidscube.sdk.models.AdRenderContext ctx2 = new com.bidscube.sdk.models.AdRenderContext(placementId, sanitized, effectivePosition, AdType.Type.NATIVE, nativeAd);
                                hostRendered = callback.onAdRenderOverride(ctx2);
                            }
                        } catch (Exception e) {
                            SDKLogger.e(TAG, "Host onAdRenderOverride (fallback) threw: " + e.getMessage());
                        }
                    }

                    if (hostRendered) {
                        com.bidscube.sdk.network.NativeImpressionTracker.fireIfNeeded(nativeAd, "host_render_override_windowed_url");
                        SDKLogger.d(TAG, "Native windowed ad rendering handled by host");
                        fireAdLoadedAndDisplayed(placementId, callback);
                        return;
                    }

                    if (handleRenderOverride(placementId, responseBody.getAdm(), effectivePosition, AdType.Type.NATIVE, callback)) {
                        SDKLogger.d(TAG, "Native windowed ad rendering overridden by host app (legacy)");
                        fireAdLoadedAndDisplayed(placementId, callback);
                        return;
                    }

                    showNativeAdInDialog(sanitized, false, "URL", placementId, callback);
                });
            }

            @Override
            public void onFail(Exception e) {
                deliverAdFailure(placementId, "native", callback, e);
            }
        });
    }

    /**
     * Get image ad view for integration into layouts (no dialog)
     *
     * @param url      Ad request URL
     * @param callback Callback for ad events
     * @return View that can be added to any layout
     */
    public View getImageAdView(String placementId, String url, AdCallback callback) {
        SDKLogger.d(TAG, "Getting image ad view for integration: " + url);
        final BannerAdTrace trace = BannerAdTrace.start(placementId, url);

        final FrameLayout root = new FrameLayout(context);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.setBackgroundColor(Color.TRANSPARENT);

        TextView loadingText = new TextView(context);
        loadingText.setText("Loading banner...");
        loadingText.setTextColor(Color.DKGRAY);
        loadingText.setTextSize(12);
        loadingText.setGravity(Gravity.CENTER);
        root.addView(loadingText, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));

        final String qaAdm = QaAdmOverride.resolveAdm(sdkConfig, placementId);
        if (qaAdm != null) {
            SDKLogger.d(TAG, "Using QA ADM override for placement " + placementId);
            trace.rawResponse(200, qaAdm);
            runOnUiThread(() -> renderImageAdViewFromAdm(
                    placementId, qaAdm, 0, trace, root, loadingText, callback));
            return root;
        }

        sendAdRequest(url, new BidscubeCallback() {
            @Override
            public void onSuccess(int responseCode, BidscubeResponse response) {
                runOnUiThread(() -> {
                    setResponseAdPosition(response.getPosition());
                    renderImageAdViewFromAdm(
                            placementId,
                            sanitizeAdm(response.getAdm()),
                            response.getPosition(),
                            trace,
                            root,
                            loadingText,
                            callback);
                });
            }

            @Override
            public void onFail(Exception e) {
                deliverAdFailure(placementId, "image", callback, e);
                final String msg = AdErrorCode.messageFor(e);
                runOnUiThread(() -> {
                    try {
                        root.removeView(loadingText);
                        TextView errorText = new TextView(context);
                        errorText.setText("Failed to load ad: " + msg);
                        errorText.setTextColor(Color.DKGRAY);
                        errorText.setTextSize(12);
                        errorText.setGravity(Gravity.CENTER);
                        root.addView(errorText, new FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                Gravity.CENTER));
                    } catch (Throwable uiError) {
                        SDKLogger.e(TAG, "Failed to update image ad view error UI: " + uiError.getMessage());
                    }
                });
            }
        });

        return root;
    }

    /**
     * Get video ad view for integration into layouts (no dialog)
     *
     * @param url      Ad request URL
     * @param callback Callback for ad events
     * @return View that can be added to any layout
     */
    public View getVideoAdView(String placementId, String url, AdCallback callback) {
        SDKLogger.d(TAG, "Getting video ad view for integration: " + url);

        final FrameLayout root = new FrameLayout(context);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        final LinearLayout adInner = new LinearLayout(context);
        adInner.setOrientation(LinearLayout.VERTICAL);
        adInner.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        adInner.setBackgroundColor(Color.parseColor("#1976D2"));
        adInner.setPadding(16, 16, 16, 16);
        root.addView(adInner);

        TextView loadingText = new TextView(context);
        loadingText.setText("Loading video ad...");
        loadingText.setTextColor(Color.WHITE);
        loadingText.setTextSize(14);
        loadingText.setGravity(Gravity.CENTER);
        adInner.addView(loadingText);

        sendAdRequest(url, new BidscubeCallback() {
            @Override
            public void onSuccess(int responseCode, BidscubeResponse responseBody) {
                runOnUiThread(() -> {

                    setResponseAdPosition(responseBody.getPosition());

                    adInner.removeView(loadingText);

                    try {
                        if (handleRenderOverride(placementId, responseBody.getAdm(), getEffectiveAdPosition(), AdType.Type.VIDEO, callback)) {
                            SDKLogger.d(TAG, "Video ad view rendering overridden by host app");
                            fireAdLoadedAndDisplayed(placementId, callback);
                            return;
                        }

                        final String adm = sanitizeAdm(responseBody.getAdm());
                        Log.i(INTEGRATION, "getVideoAdView: bid OK placement=" + placementId + " admChars="
                                + (adm != null ? adm.length() : 0));
                        SDKLogger.v("VastResponse", adm);
                        VastParser.analyzeVast(adm);
                        String vastRedirectUrl = VastParser.getClickThroughUrl(adm);

                        final BidscubeVastVideoPlayer[] playerHolder = new BidscubeVastVideoPlayer[1];
                        BidscubeVastVideoPlayer videoPlayer = createVastVideoPlayer(adm, vastRedirectUrl);
                        if (!videoPlayer.isVideoSupported()) {
                            if (callback != null) {
                                callback.onAdFailed(placementId, videoPlayer.getUnsupportedErrorCode(),
                                        videoPlayer.getUnsupportedErrorMessage());
                            }
                            return;
                        }
                        AtomicBoolean completed = new AtomicBoolean(false);
                        AtomicBoolean skipped = new AtomicBoolean(false);
                        attachVideoLifecycleCallbacks(videoPlayer, placementId, callback, completed, skipped,
                                VideoAdFormat.INTERSTITIAL);
                        playerHolder[0] = videoPlayer;
                        AdPosition embedPosition = getEffectiveAdPosition();
                        int heightPx;
                        if (embedPosition == AdPosition.FULL_SCREEN) {
                            heightPx = ViewGroup.LayoutParams.MATCH_PARENT;
                            root.setLayoutParams(new ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT));
                            adInner.setLayoutParams(new FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT));
                        } else {
                            heightPx = (int) TypedValue.applyDimension(
                                    TypedValue.COMPLEX_UNIT_DIP, 300, context.getResources().getDisplayMetrics());
                        }
                        videoPlayer.setLayoutParams(new FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, heightPx));

                        Button playButton = new Button(context);
                        playButton.setText("▶ PLAY VIDEO AD");
                        playButton.setTextSize(16);
                        playButton.setBackgroundColor(Color.parseColor("#FF5722"));
                        playButton.setTextColor(Color.WHITE);
                        playButton.setPadding(16, 8, 16, 8);
                        playButton.setOnClickListener(v -> {
                            BidscubeVastVideoPlayer p = playerHolder[0];
                            if (p == null) {
                                return;
                            }
                            Log.i(INTEGRATION, "getVideoAdView: user tapped PLAY; playVast player="
                                    + p.getClass().getSimpleName());
                            p.playVast(adm, false);
                            playButton.setVisibility(View.GONE);
                            if (callback != null) {
                                callback.onVideoAdStarted(placementId);
                            }
                        });

                        adInner.addView(videoPlayer);
                        adInner.addView(playButton);

                        ImageButton close = buildCloseAdControl(() -> {
                            BidscubeVastVideoPlayer p = playerHolder[0];
                            if (p != null) {
                                try {
                                    if (!completed.get()) {
                                        p.skipVideo();
                                    }
                                } catch (Throwable ignored) {
                                    fireVideoAdSkipped(placementId, callback, completed, skipped);
                                }
                                try {
                                    p.release();
                                } catch (Throwable ignored) {
                                }
                                playerHolder[0] = null;
                                if (currentVideoPlayer == p) {
                                    currentVideoPlayer = null;
                                }
                            }
                            adInner.removeAllViews();
                            root.setVisibility(View.GONE);
                        }, placementId, callback);
                        mountCloseOnFrame(root, close);

                        fireAdLoadedAndDisplayed(placementId, callback);

                        SDKLogger.d(TAG, "Video ad view created and integrated into container");

                    } catch (Exception e) {
                        SDKLogger.e(TAG, "Error creating video ad view: " + e.getMessage());
                        Log.e(INTEGRATION, "getVideoAdView: build player/view failed placement=" + placementId, e);
                        reportAdStatFail(placementId, "video", e.getMessage());
                        TextView errorText = new TextView(context);
                        errorText.setText("Failed to create video ad: " + e.getMessage());
                        errorText.setTextColor(Color.WHITE);
                        errorText.setTextSize(14);
                        errorText.setGravity(Gravity.CENTER);
                        adInner.addView(errorText);

                        if (callback != null) {
                            callback.onAdFailed(placementId, -1, e.getMessage());
                        }
                    }
                });
            }

            @Override
            public void onFail(Exception e) {
                deliverAdFailure(placementId, "video", callback, e);
                final String msg = AdErrorCode.messageFor(e);
                runOnUiThread(() -> {
                    try {
                        adInner.removeView(loadingText);
                        TextView errorText = new TextView(context);
                        errorText.setText("Failed to load ad: " + msg);
                        errorText.setTextColor(Color.WHITE);
                        errorText.setTextSize(14);
                        errorText.setGravity(Gravity.CENTER);
                        adInner.addView(errorText);
                    } catch (Throwable uiError) {
                        SDKLogger.e(TAG, "Failed to update video ad view error UI: " + uiError.getMessage());
                    }
                });
            }
        });

        return root;
    }

    /**
     * Get native ad view for integration into layouts (no dialog)
     *
     * @param url      Ad request URL
     * @param callback Callback for ad events
     * @return View that can be added to any layout
     */
    public View getNativeAdView(String placementId, String url, AdCallback callback) {
        SDKLogger.d(TAG, "Getting native ad view for integration: " + url);

        final FrameLayout root = new FrameLayout(context);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        final LinearLayout adInner = new LinearLayout(context);
        adInner.setOrientation(LinearLayout.VERTICAL);
        adInner.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        adInner.setBackgroundColor(Color.parseColor("#FF9800"));
        adInner.setPadding(16, 16, 16, 16);
        root.addView(adInner);

        TextView loadingText = new TextView(context);
        loadingText.setText("Loading native ad...");
        loadingText.setTextColor(Color.WHITE);
        loadingText.setTextSize(14);
        loadingText.setGravity(Gravity.CENTER);
        adInner.addView(loadingText);

        sendAdRequest(url, new BidscubeCallback() {
            @Override
            public void onSuccess(int responseCode, BidscubeResponse responseBody) {
                runOnUiThread(() -> {

                    setResponseAdPosition(responseBody.getPosition());

                    adInner.removeView(loadingText);

                    try {
                        SDKLogger.d(TAG, "Native ad response received: " + responseBody);

                        String sanitized = sanitizeAdm(responseBody.getAdm());
                        com.bidscube.sdk.models.natives.NativeAd nativeAd = null;
                        try {
                            nativeAd = NativeAdParser.parseFromAdm(sanitized);
                        } catch (Exception e) {
                            SDKLogger.d(TAG, "Failed to parse native ad model: " + e.getMessage());
                        }

                        // Preferred: allow host to render via the generic onAdRenderOverride (pass parsed native model)
                        boolean hostRendered = false;
                        try {
                            if (callback != null) {
                                AdRenderContext ctx = new AdRenderContext(placementId, sanitized, getEffectiveAdPosition(), AdType.Type.NATIVE, nativeAd);
                                hostRendered = callback.onAdRenderOverride(ctx);
                            }
                        } catch (Exception e) {
                            SDKLogger.e(TAG, "Host onAdRenderOverride threw: " + e.getMessage());
                        }

                        if (hostRendered) {
                            com.bidscube.sdk.network.NativeImpressionTracker.fireIfNeeded(nativeAd, "host_render_override_embedded_view");
                            SDKLogger.d(TAG, "Native ad view handled by host");
                            fireAdLoadedAndDisplayed(placementId, callback);
                            return;
                        }

                        if (handleRenderOverride(placementId, responseBody.getAdm(), getEffectiveAdPosition(), AdType.Type.NATIVE, callback)) {
                            SDKLogger.d(TAG, "Native ad view rendering overridden by host app (legacy)");
                            fireAdLoadedAndDisplayed(placementId, callback);
                            return;
                        }

                        if (nativeAd != null) {

                            NativeAd nativeAdLocal = nativeAd;
                            NativeAdView nativeAdView = new NativeAdView(context);
                            nativeAdView.setNativeAd(nativeAdLocal);
                            nativeAdView.setLayoutParams(new LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.WRAP_CONTENT));

                            adInner.addView(nativeAdView);

                            ImageButton close = buildCloseAdControl(() -> {
                                adInner.removeAllViews();
                                root.setVisibility(View.GONE);
                            }, placementId, callback);
                            mountCloseOnFrame(root, close);

                            fireAdLoadedAndDisplayed(placementId, callback);

                            SDKLogger.d(TAG, "Native ad view created and integrated into container with " +
                                    (nativeAdLocal.assets != null ? nativeAdLocal.assets.size() : 0) + " assets");
                        } else {
                            throw new Exception("Failed to parse native ad from response");
                        }

                    } catch (Exception e) {
                        SDKLogger.e(TAG, "Error creating native ad view: " + e.getMessage());
                        reportAdStatFail(placementId, "native", e.getMessage());
                        TextView errorText = new TextView(context);
                        errorText.setText("Failed to create native ad: " + e.getMessage());
                        errorText.setTextColor(Color.WHITE);
                        errorText.setTextSize(14);
                        errorText.setGravity(Gravity.CENTER);
                        adInner.addView(errorText);

                        if (callback != null) {
                            callback.onAdFailed(placementId, -1, e.getMessage());
                        }
                    }
                });
            }

            @Override
            public void onFail(Exception e) {
                deliverAdFailure(placementId, "native", callback, e);
                final String msg = AdErrorCode.messageFor(e);
                runOnUiThread(() -> {
                    try {
                        adInner.removeView(loadingText);
                        TextView errorText = new TextView(context);
                        errorText.setText("Failed to load ad: " + msg);
                        errorText.setTextColor(Color.WHITE);
                        errorText.setTextSize(14);
                        errorText.setGravity(Gravity.CENTER);
                        adInner.addView(errorText);
                    } catch (Throwable uiError) {
                        SDKLogger.e(TAG, "Failed to update native ad view error UI: " + uiError.getMessage());
                    }
                });
            }
        });

        return root;
    }

    /**
     * Positions a windowed dialog based on the current ad position setting
     */
    public void positionWindowedDialog(Window window, int dialogWidth, int dialogHeight) {
        if (window == null)
            return;

        int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        int screenHeight = context.getResources().getDisplayMetrics().heightPixels;

        window.setLayout(dialogWidth, dialogHeight);

        AdPosition effectivePosition = getEffectiveAdPosition();

        switch (effectivePosition) {
            case ABOVE_THE_FOLD:

                window.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                SDKLogger.d(TAG, "Positioned dialog above the fold");
                break;

            case BELOW_THE_FOLD:

                window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                SDKLogger.d(TAG, "Positioned dialog below the fold");
                break;

            case HEADER:

                window.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
                SDKLogger.d(TAG, "Positioned dialog at header");
                break;

            case FOOTER:

                window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                SDKLogger.d(TAG, "Positioned dialog at footer");
                break;

            case SIDEBAR:

                window.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
                SDKLogger.d(TAG, "Positioned dialog at sidebar");
                break;

            case MAYBE_DEPENDING_ON_SCREEN_SIZE:

                if (screenHeight > screenWidth) {

                    window.setGravity(Gravity.CENTER);
                    SDKLogger.d(TAG, "Portrait mode - positioned dialog in center");
                } else {

                    window.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
                    SDKLogger.d(TAG, "Landscape mode - positioned dialog on right side");
                }
                break;

            case FULL_SCREEN:

                SDKLogger.w(TAG, "Full screen position requested for windowed ad - using center");
                window.setGravity(Gravity.CENTER);
                break;

            case UNKNOWN:
            default:

                SDKLogger.d(TAG, "No position regulation applied - dialog will display naturally");
                break;
        }

        if (shouldApplyPositioning()) {
            SDKLogger.d(TAG, "Positioned windowed dialog with gravity for position: " + effectivePosition);
            SDKLogger.d(TAG, "Dialog size: " + dialogWidth + "x" + dialogHeight);
            SDKLogger.d(TAG, "Screen size: " + screenWidth + "x" + screenHeight);
            SDKLogger.d(TAG, "Gravity set to: " + window.getAttributes().gravity);
        } else {
            SDKLogger.d(TAG, "No positioning applied - dialog will display naturally");
        }
    }

    /**
     * Helper method to show native ad in dialog (full screen or windowed)
     */
    private void showNativeAdInDialog(String jsonData, boolean isFullScreen, String source,
                                      String placementId, AdCallback callback) {
        Activity dialogActivity = requireActivityForDialog(placementId, "native", callback);
        if (dialogActivity == null) {
            return;
        }
        try {

            NativeAd nativeAd = NativeAdParser.parseFromAdm(jsonData);
            if (nativeAd != null) {

                NativeAdView nativeAdView = new NativeAdView(context);

                nativeAdView.setNativeAd(nativeAd);

                Dialog dialog;
                if (isFullScreen) {
                    dialog = new Dialog(dialogActivity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
                } else {
                    dialog = new Dialog(dialogActivity);
                }

                if (isFullScreen) {
                    nativeAdView.setLayoutParams(new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT));
                }

                Button closeBtn = new Button(context);
                closeBtn.setText("Close");
                closeBtn.setBackgroundColor(0xFFF44336);
                closeBtn.setTextColor(Color.WHITE);
                closeBtn.setOnClickListener(v -> dialog.dismiss());

                LinearLayout container = new LinearLayout(context);
                container.setOrientation(LinearLayout.VERTICAL);
                container.setPadding(isFullScreen ? 32 : 16, isFullScreen ? 32 : 16,
                        isFullScreen ? 32 : 16, isFullScreen ? 32 : 16);
                container.addView(nativeAdView);
                container.addView(closeBtn);

                dialog.setContentView(container);

                if (isFullScreen) {
                    centerFullScreenDialog(dialog, container);
                }

                if (!isFullScreen) {
                    Window window = dialog.getWindow();
                    if (window != null) {
                        int dialogWidth = (int) (context.getResources().getDisplayMetrics().widthPixels * 0.8);
                        int dialogHeight = (int) (context.getResources().getDisplayMetrics().heightPixels * 0.6);

                        SDKLogger.d(TAG, "Native ad windowed (flexible) - Current position: " + currentAdPosition);

                    }
                }

                dialog.show();

                currentNativeAd = nativeAdView;

                fireAdLoadedAndDisplayed(placementId, callback);
                SDKLogger.d(TAG, "Native ad displayed successfully from " + source + " in " +
                        (isFullScreen ? "full screen" : "windowed") + " mode");

            } else {
                SDKLogger.e(TAG, "Failed to parse native ad from " + source);
                invokeAdFailed(callback, placementId, AdErrorCode.INVALID_RESPONSE,
                        "Failed to parse native ad from " + source);
                showNativeAdErrorDialog(new Dialog(dialogActivity),
                        "Failed to parse native ad from " + source);
            }
        } catch (Exception e) {
            SDKLogger.e(TAG, "Error showing native ad from " + source + ": " + e.getMessage());
            deliverAdFailure(placementId, "native", callback, e instanceof Exception
                    ? (Exception) e
                    : new BidscubeRequestException(AdErrorCode.DISPLAY_ERROR, e.getMessage()));
            showNativeAdErrorDialog(new Dialog(dialogActivity),
                    "Error showing native ad from " + source + ": " + e.getMessage());
        }
    }

    /**
     * Cleans up resources
     */
    public void cleanup() {
        clearPreloadCache();
        // Clear banners attached by NativeAdBinder
        try {
            NativeAdBinder.clearAttachedBanner();
        } catch (Throwable ignored) {
        }

        if (currentBanner != null) {
            try {
                currentBanner.destroy();
            } catch (Throwable ignored) {
            }
            currentBanner = null;
        }

        if (currentVideoPlayer != null) {
            try {
                currentVideoPlayer.release();
            } catch (Throwable ignored) {
            }
            currentVideoPlayer = null;
        }

        if (currentNativeAd != null) {
            currentNativeAd = null;
        }

        // Remove any overlay container we added to the activity
        try {
            if (overlayContainer != null && overlayContainer.getParent() instanceof ViewGroup) {
                ((ViewGroup) overlayContainer.getParent()).removeView(overlayContainer);
            }
        } catch (Throwable ignored) {
        }
        overlayContainer = null;

        if (context instanceof Activity) {
            Activity activity = (Activity) context;
            activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            activity.getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_VISIBLE);
        }
    }
}
