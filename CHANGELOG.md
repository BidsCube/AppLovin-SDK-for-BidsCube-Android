# Changelog

All notable changes to the Bidscube Android SDK and AppLovin MAX adapter are documented here.

## [1.2.21] - 2026-12-11

### Fixed

- **MAX privacy / consent:** Map `hasUserConsent`, `isDoNotSell`, and age-restricted signals into runtime `SDKConfig` on init and each load; omit AAID when MAX passes `null` on custom networks. CMP strings (`IABTCF_*`, `IABUSPrivacy_String`) stay live from app prefs, not frozen at init.
- **AAID policy (1.2.15 parity):** Fetch AAID only when consent, GDPR applicability, COPPA, and do-not-sell allow; re-check before HTTP and strip stale `ifa` from queued URLs (`IfaQueryGuard`). Ad URL assembly runs off the main thread; UI is not blocked for up to `AAID_WAIT_TIMEOUT_MS` (2500 ms).
- **Logging / stats:** Production logging default off; redact AAID, TC/US privacy strings, and URLs in logs and optional stats `detail`.

---

## [1.2.20] - 2026-11-03

### Fixed

- Progressive and IMA players keep an already selected audio track. If none is selected, only the first audio track is selected.
- Audio focus is requested before audible playback. A loss pauses the ad. A gain resumes only a session that is still open. Focus is released after completion, close, skip, and error. System volume and an explicit mute are not changed.
- `MediaPlayer.start()` throwing is a playback error. Impression and start pixels are not sent, and the player and focus are released once.
- A show is counted after the first rendered frame or after playback position advances.
- IMA keeps `<Impression>` elements in the VAST and does not ping them again. A creative id is not matched to another ad's `Ad.id`. Wrapper pixels follow the current ad's wrapper-ad chain. An unknown or ambiguous id sends no trackers.
- Tracking HTTP 204 is acceptance. Tracker logs include the host and status, not the full URL. The request is not cancelled because the ad view was destroyed.
- Video ad requests omit `gdpr` and `gdpr_consent` when the value is unknown. They are sent when the SDK config or IAB TCF storage has a real value. A missing flag is not sent as `0`.

---

## [1.2.19] - 2026-10-21

### Fixed

- **MAX `app_id` is optional.** An empty server parameter no longer fails adapter initialization. SSP requests already use the MAX Placement ID as `id` and the Android package name as `bundle`. A set `app_id` is still passed to `SDKConfig.Builder.appId(...)` and does not replace the package `bundle`.

---

## [1.2.18] - 2026-10-21

### Added

- **Android TV:** Leanback / television / Fire TV detection. Video interstitials and rewarded ads stay fullscreen; other video positions also open fullscreen on TV (`VideoTvPolicy.AUTO`).
- **Remote focus:** Skip, Close, and the rewarded leave-confirm default to D-pad focus. The video surface does not take focus. Controls are larger on TV.
- SDK manifest marks `android.hardware.touchscreen` and `android.software.leanback` as not required. `LEANBACK_LAUNCHER` stays in the host app.

---

## [1.2.17] - 2026-10-06

### Fixed

- **AppLovin creative debugger during interstitial:** progressive MP4 now plays on a `TextureView` instead of `VideoView`, so the flip-to-debug button is no longer hidden behind the video surface.
- **Game audio during video ads:** fullscreen interstitial and rewarded open in their own activity, so the host app pauses and its sound does not play over the ad. Audio focus is taken for the duration of the ad and released when it closes.

### Changed

- **Rewarded video:** the Skip button is removed. Device Back before the video ends asks for confirmation; leaving forfeits the reward.
- **Interstitial video:** device Back does not close the ad until the skip offset has elapsed.
- **Early exit:** leaving the app before the linear video finishes does not count the view and does not grant a reward.

---

## [1.2.16] - 2026-09-18

### Fixed

- **Banner click-through:** `BannerViewFactory` opens HTTP/HTTPS click URLs via `CompanionUrlSafety` (`FLAG_ACTIVITY_NEW_TASK`, blocked schemes filtered) — same safe path as VAST companions and native ads.

### Added

- **Debug QA ADM injection:** `BidscubeSDK.setQaAdmOverride()` / `clearQaAdmOverrides()` — active only when `SDKConfig.isEnableDebugMode()`; runs the full `getImageAdView()` render path without HTTP.
- **Unit tests:** `BannerAdTraceTest`, `AdmSanitizerTest`, `ImageAdUrlBuilderTest`.
- **`docs/test-app.md`:** banner verification QA without MAX keys.

### Changed

- **`AdDisplayManager.getImageAdView()`:** extracted `renderImageAdViewFromAdm()` (refactor; live SSP behavior unchanged).

---

## [1.2.15] - 2026-09-16

### Fixed

- **SSP `bundle` parameter:** ad requests now send the host app's Android package name (`applicationId`) as `bundle`, not the Bidscube publisher `appId` (e.g. `5421`). `SDKConfig.appId()` remains the SSP registration id; package is auto-detected from the integration `Context`.

---

## [1.2.14] - 2026-09-16

### Fixed

- **Banner impressions (HTML/ADM):** `BannerViewFactory` no longer strips 1×1 SSP impression pixels before `WebView.loadDataWithBaseURL()` — the primary cause of wins without impressions when the creative still rendered.
- **`AdmSanitizer`:** preserves tracking pixels/scripts before and after `wrapper_*` divs; leading `document.write(...)` no longer drops markup that follows the statement.
- **`AdDisplayManager.getImageAdView()`:** clean WebView for MAX banner slots (no debug wrapper); defers `onAdDisplayed` until page finish + container layout (not viewability).
- **AppLovin MAX adapter:** forwards `onAdViewAdDisplayed()` when the SDK reports banner display.

### Added

- **`BannerHtmlPreparer`**, **`BannerAdTrace`**, and regression unit tests for pixel preservation and imp URL network logging (duplicate detection).

---

## [1.2.13] - 2026-08-03

### Added

- **`SDKConfig.Builder.autoClose(boolean)`** — global fullscreen close policy (default **`false`**). `false` keeps the ad open after linear video for IMA post-roll, mini-game, or VAST Companion; `onAdClosed()` fires only on user close. `true` closes immediately after linear video ends or is skipped.
- **`BidscubeVastVideoPlayer.managesPostVideoExperience()`** and **`onAdSessionCompleted()`** — separates linear completion from full ad session (IMA `ALL_ADS_COMPLETED`).
- **`CompanionAd`** model and scoped VAST Companion parsing (HTML > IFrame > Static); **`VideoHtmlCompanionOverlay`** for interactive companions.
- AppLovin MAX init Server Parameter **`auto_close`** (alias `autoClose`); applied once at first SDK init.
- **`onVideoPlaybackFailed()`** for IMA error recovery; diagnostic logs for player selection and post-video actions.

### Fixed

- **IMA lifecycle:** `COMPLETED` keeps player alive for post-video; `ALL_ADS_COMPLETED` releases player and shows SDK Companion when present.
- **Non-IMA:** second `onAdSessionCompleted()` is `NOOP` after companion UI — no restored released player.
- **IMA listeners** registered before `AdsManager.init()`; controlled error handling (no black-screen hang).
- **Companion tracking** scoped to selected `<Companion>`; `creativeView` and click tracking once per display/click.
- **StaticResource Companion** shown again when `autoClose=false`.
- **Idempotent fullscreen cleanup** — single close path; no duplicate `onAdClosed` or duplicate close buttons.
- Unit tests for config, session controller, companion parser, and adapter parameter parsing.

---

## [1.2.12] - 2026-07-31

### Fixed

- **VAST preload on Android 14+ / API 36:** `VastParser` no longer fails when `FEATURE_SECURE_PROCESSING` is unsupported — fixes MAX rewarded/interstitial load error **1002** (`Invalid VAST response`) on preload while direct show could still work.
- **AppLovin MAX Ad Info `Adapter Version: null`:** `getAdapterVersion()` now returns `BuildConfig.VERSION_NAME` instead of a broken `getVersionString(class, "x.y.z")` reflection call.

---

## [1.2.11] - 2026-07-24

### Added

- **`SDKConfig.Builder.userId(String)`** — optional publisher user id sent on every SSP ad request as query parameter **`user_id`** (for server postback attribution).
- **`BidscubeSDK.setUserId(String)`** — update user id after init (e.g. after login).
- AppLovin MAX adapter: reads optional **`user_id`** / **`userId`** from network Server Parameters at init.

---

## [1.2.10] - 2026-07-08

### Added

- AppLovin MAX adapter: **preload on load** for interstitial and rewarded; show uses cached creative (`INVALID_LOAD_STATE` when cache missing).
- AppLovin MAX adapter: structured **`BidscubeSDK.collectSignal()`** (replaces test placeholder).
- SDK: `preloadInterstitialVideoAd`, `preloadRewardedVideoAd`, `preloadImageAd`, video ad cache helpers.
- SDK: consent helpers (`isConsentRequired`, `hasAdsConsent`, `hasAnalyticsConsent`) and `InitializationCallback` for async init completion.
- **SDK Doctor** — build/release CLI (`scripts/sdk_doctor.py`), Gradle tasks `sdkDoctor` / `sdkDoctorRelease`, runtime `BidscubeSDK.runSdkDoctor()`.
- Release CI: tag-ref guard and hard-fail Android SDK platform 36 install in `publish.yml`.
- Test app wired into SDK repo via `:bidscube-testapp-android` Gradle module.

### Changed

- AppLovin MAX adapter: **Native MAX removed** for this release (use standalone SDK for native).
- AppLovin MAX adapter: async SDK init with listener queue; banner click forwarded to MAX.
- Docs: explicit **OpenRTB 2.6 not implemented**; FullWithVideo described as Google IMA-based VAST playback.
- **Post-video end card:** companion preview shown **only** when VAST includes `Companion` / `StaticResource`; no mandatory fallback card when preview is absent.

### Fixed

- Interstitial/rewarded MAX flow: load performs network fetch; show no longer reports loaded without cached creative.
- Removed placeholder **“Learn More”** end-card fallback (SDK Doctor / production hygiene).

---

## [1.2.9] - 2026-06-15

### Added

- VAST **companion preview** on post-video end card (`Companion` → `StaticResource`); existing fallback UI when preview is absent.
- `VideoSkipControlOverlay` — skip countdown from VAST `skipoffset` (`Skip in N` → `Skip`).
- `VideoEndCardOverlay` — companion image + click-through; fallback “Ad ended” + optional linear CTA.
- `VastParser.getCompanionImageUrl`, `getCompanionClickThroughUrl`, `getSkipOffsetMs`.
- `BidscubeSDK.showVideoAdFromVastMarkup` — inline VAST for QA (no SSP).
- `com.bidscube.sdk.qa.QaVastFixtures` — hardcoded no-preview / with-preview VAST payloads.
- Publisher test app: **VAST end card QA** buttons wired to the SDK path.

### Fixed

- AppLovin MAX adapter now passes MAX **`app_id`** server parameter into `SDKConfig.Builder.appId(...)`.

---

## [1.2.8] - 2026-06-04

### Added

- `ProgressiveMp4VastVideoPlayer` — plays inline VAST with progressive `MediaFile` (MP4) via `VideoView` without requiring Google IMA on the host app classpath.
- `AdmSanitizer` — unwraps Bidscube JSON/`document.write` HTML envelopes so image banners render real creative instead of raw `{ "adm":` text.
- `VideoSkipCloseOverlay` — video close control with countdown (default **15** s, or VAST `skipoffset`) then small semi-transparent ✕.

### Fixed

- **Video (fullVideo):** `Failed resolution of: VideoAdPlayer` when the host app does not bundle Google IMA — progressive MP4 VAST (e.g. Remerge/DoorDash creatives) now uses `ProgressiveMp4VastVideoPlayer` first.
- **Image/banner:** malformed `adm` parsing (`admLen=8`), broken images, and narrow banner width in WebView (`BannerViewFactory`, `BidscubeResponseParser`).
- **Video embed:** `getVideoAdView` uses `MATCH_PARENT` when effective position is `FULL_SCREEN`.

### Changed

- `fullVideo` `DefaultVastVideoPlayerProvider` prefers progressive MP4 when VAST contains a `MediaFile` URL; falls back to IMA only when IMA is on the classpath and inline media is absent.

---

## [1.2.7] - 2026-06-04

### Added

- Structured ad error codes in `com.bidscube.sdk.errors.AdErrorCode` (delivered via `AdCallback.onAdFailed`).
- `BidscubeSDK.setDisplayActivity(Activity)` for MAX / Application-context integrations.
- [docs/errors.md](docs/errors.md) — error code reference for integrators and support.

### Fixed

- **Crash:** `ClassCastException` (`Application` cannot be cast to `Activity`) when an ad HTTP request failed after MAX init with Application context.
- **Crash:** unhandled failures on background HTTP threads no longer terminate the process; errors are reported through `onAdFailed` on the main thread.
- HTTP **204 No Content** mapped to `AdErrorCode.NO_FILL` (204) with a clear English message instead of a generic HTTP error.

### Changed

- `HttpProvider` returns `BidscubeRequestException` with stable codes for HTTP, parse, and network failures.
- `AdDisplayManager` uses safe main-thread dispatch (`Activity` or main `Handler`) for all success/error UI paths.
- AppLovin MAX adapter binds the show `Activity` via `BidscubeSDK.setDisplayActivity` before interstitial, rewarded, banner, and native calls.

---

## [1.2.6] - 2026-06-02

### Added

- **Four Android AAR modes** for both the core SDK and the AppLovin MAX adapter:
  - **LiteNoVideo** — image / banner / native only; no video stack
  - **WebViewVideoNoDesugar** — HTML5 video via WebView
  - **LegacyMediaVideoNoDesugar** — legacy `VideoView` / `MediaPlayer` path
  - **FullWithVideo** — Media3 + Google IMA
- Maven artifacts:
  - SDK: `com.bidscube:sdk-lite-no-video`, `sdk-webview-video`, `sdk-legacy-media-video`, `sdk-full-video`
  - Adapter: `com.bidscube:applovin-bidscube-max-adapter-lite-no-video`, `…-webview-video`, `…-legacy-media-video`, `…-full-video`
- Gradle tasks: `:sdk:stageReleaseAars`, `:applovin-adapter:stageReleaseAars`, `stageAllReleaseAars` (exports 8 versioned AAR files).
- Flavor-specific SDK source sets and video player providers per mode.
- Public SDK APIs: `showInterstitialVideoAd`, `showRewardedVideoAd`, `onUserRewarded` callback.

### Changed

- AppLovin MAX adapter now builds with matching `videoMode` flavors instead of a single release AAR forced to `fullVideo`.
- Each adapter publication POM depends on the **matching** SDK artifact (not all on `sdk-full-video`).
- MAX interstitial uses `showInterstitialVideoAd` (video) or `showImageAd` (static); MAX rewarded uses `showRewardedVideoAd`.
- Reward is forwarded to MAX only from `onUserRewarded` (not from close / skip / `onVideoAdCompleted`).
- Interstitial / rewarded show failures use MAX **display failed** callbacks.
- Documentation rewritten for multi-mode Maven coordinates and release checklist.

### Deprecated

- Single-artifact coordinates `com.bidscube:bidscube-sdk` and `com.bidscube:applovin-bidscube-adapter` — use the mode-specific artifacts above.

### Fixed

- `liteNoVideo` / `webViewVideo` / `legacyMediaVideo` builds no longer pull Media3 or Google IMA transitively.
- No `ClassNotFoundException` in lite mode when video APIs are called — SDK returns unsupported / no-fill errors instead.

---

## [1.0.3.1] - prior release

- AppLovin MAX adapter built against AppLovin SDK 13.0.x.
- Single `release` AAR for SDK and adapter.
