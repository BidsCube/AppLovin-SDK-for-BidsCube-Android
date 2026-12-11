# Bidscube + AppLovin MAX Integration

**Adapter version 1.2.21** · Maven group `com.bidscube` (`v1.2.21`)

AppLovin MAX mediation adapter for Bidscube SDK. Use Bidscube as a custom network in AppLovin MAX.

**Related docs:** [Main README](../README.md) · [Error codes](../docs/errors.md) · [CHANGELOG](../CHANGELOG.md) · [RELEASE](../RELEASE.md)

## Requirements

- **Android** minSdk 24+
- **AppLovin MAX SDK** 13.0.0+
- **One** Bidscube adapter artifact at **1.2.21** for your video mode (see [Android AAR modes](#android-aar-modes))
- AppLovin **SDK Key** and **Ad Units**
- A MAX **Placement ID** per ad unit. Server parameter **`app_id`** is optional.

## Android AAR modes

Pick **one** adapter artifact. Each bundles the matching Bidscube SDK runtime transitively via Maven POM.

| Mode | Maven artifact | Video support |
|------|----------------|---------------|
| **LiteNoVideo** | `com.bidscube:applovin-bidscube-max-adapter-lite-no-video:1.2.21` | Banner / static image only; Native MAX is not supported |
| **WebViewVideoNoDesugar** | `com.bidscube:applovin-bidscube-max-adapter-webview-video:1.2.21` | WebView / HTML5 |
| **LegacyMediaVideoNoDesugar** | `com.bidscube:applovin-bidscube-max-adapter-legacy-media-video:1.2.21` | VideoView / MediaPlayer |
| **FullWithVideo** | `com.bidscube:applovin-bidscube-max-adapter-full-video:1.2.21` | Google IMA-based VAST playback |

The first three modes should **not** require `coreLibraryDesugaring` in the host app. **FullWithVideo** may require it. **FullWithVideo** uses Google IMA-based VAST playback; Media3 dependencies may be present transitively but IMA is the primary built-in player path.

**MAX Dashboard adapter class** (all modes): `com.applovin.mediation.adapters.BidscubeMediationAdapter`

## Add the Adapter

**Option A — Maven (recommended)**

Add the AppLovin MAX SDK and **one** Bidscube adapter for your video mode:

**`app/build.gradle`** or **`app/build.gradle.kts`**:

```groovy
repositories {
    google()
    mavenCentral()
}

dependencies {
    implementation 'com.applovin:applovin-sdk:13.0.0@aar'
    implementation 'com.bidscube:applovin-bidscube-max-adapter-full-video:1.2.21@aar'
}
```

**Option B — Local AAR**

Build from this repository:

```bash
export BidscubeVersion=1.2.21
export BidscubeAdapterVersion=1.2.21
./gradlew :applovin-adapter:stageReleaseAars -PskipSigning=true
# applovin-adapter/build/staged-aars/applovin-bidscube-max-adapter-*-1.2.21.aar
```

Copy the AAR for your mode into `app/libs/` and add:

```groovy
dependencies {
    implementation 'com.applovin:applovin-sdk:13.0.0@aar'
    implementation files('libs/applovin-bidscube-max-adapter-full-video-1.2.21.aar')
}
```

When using local AARs without Maven, also add the matching SDK AAR from `sdk/build/staged-aars/` unless you resolve it from Maven Central.

**Option C — Gradle module**

Copy the `applovin-adapter` and `sdk` modules from this repository into your project. Select the **same** `videoMode` flavor in both modules. Do **not** use `missingDimensionStrategy` to force `fullVideo`.

## AppLovin MAX Dashboard Setup

Use [AppLovin’s guide for custom SDK networks](https://support.axon.ai/en/max/mediated-network-guides/integrating-custom-sdk-networks/):

1. Open the **AppLovin MAX Dashboard** and select your app (bundle ID must match your **Bundle Identifier**).
2. Go to **MAX → Mediation → Manage → Networks**.
3. Click **Click here to add a Custom Network** and fill in:
   - **Network Type**: **SDK**
   - **Name**: `Bidscube`
   - **Android Adapter Class Name**: `com.applovin.mediation.adapters.BidscubeMediationAdapter`
4. Go to **MAX → Mediation → Manage → Ad Units**, select an ad unit, enable **Bidscube** and set the values for that placement.

## MAX Parameters

- **Android Adapter Class Name**: `com.applovin.mediation.adapters.BidscubeMediationAdapter`
- **`app_id`** (optional): passed to `SDKConfig.Builder.appId(...)` when set. Empty does not fail init. SSP requests do not use this value; they use the Placement ID and the Android package as `bundle`.
- **Placement ID**: the Bidscube placement used for the specific MAX ad unit request
- **`request_authority`** (optional, **Server Parameters**): value passed to `SDKConfig.Builder.adRequestAuthority(...)`. Use **host** only (`my.trycloudflare.com`), **`host:port`** (`127.0.0.1:8787`), or a pasted prefix **`https://host/`** (scheme/path/query stripped by the SDK). If omitted, the SDK default host is used.
- **`ssp_host`** (optional): alias for `request_authority` if `request_authority` is empty
- **`auto_close`** (optional, **init** Server Parameters; alias `autoClose`): `true` or `false`. Passed to `SDKConfig.Builder.autoClose(...)`. Default **`false`**. Read **once** at first SDK init (global for the process). When `false`, fullscreen video stays open after linear playback; when `true`, closes immediately after linear video ends or is skipped.

The adapter reads an optional `app_id` from **Server Parameters**. The ad request uses the MAX **Placement ID** field.

## Adapter behavior (1.2.21)

| MAX API | Bidscube SDK call | Notes |
|---------|-------------------|--------|
| Interstitial load | `preloadInterstitialVideoAd` or `preloadImageAd` | Network request during load; no fill fails at load |
| Interstitial show | `showInterstitialVideoAd` or `showImageAd` | Displays cached creative from load |
| Rewarded load | `preloadRewardedVideoAd` | Network request during load |
| Rewarded show | `showRewardedVideoAd` | Reward only on `onUserRewarded` |
| Native | **Not supported** | Native MAX is not implemented in this release |
| Signal collection | `BidscubeSDK.collectSignal()` | Structured JSON; no PII |

Show failures are reported as MAX **display failed** when no cached creative exists or display fails.

### Consent API

`isConsentRequired()`, `hasAdsConsent()`, and `hasAnalyticsConsent()` read from Google UMP / IAB consent strings. When the SDK was initialized with application context (typical for MAX), call `BidscubeSDK.setDisplayActivity(activity)` before consent UI methods.

### MAX privacy signals (custom network)

On **initialize** and before every **load/show**, the adapter maps AppLovin MAX parameters into `SDKConfig` (without copying IAB strings into permanent config — CMP keys stay live in `SharedPreferences`):

| MAX (`MaxAdapterParameters`) | SDK |
|------------------------------|-----|
| `hasUserConsent()` | `SDKConfig.hasUserConsent` — `null` = unknown (no AAID); `false` blocks AAID |
| `isDoNotSell()` | `SDKConfig.doNotSell` — no synthetic `us_privacy` string |
| `isAgeRestrictedUser() == true` | init/load/show fail; `coppa(true)` when SDK already running |
| `isTesting()` / server `enable_logging` | `enableLogging` (production default **off**) |

**Custom networks:** MAX may pass **`null`** for consent flags. BidsCube then runs **without AAID** until a non-null grant is available; IAB fields (`IABTCF_gdprApplies`, `IABTCF_TCString`, `IABUSPrivacy_String`) still come from the app CMP store on each request.

**Child-directed apps:** when `isAgeRestrictedUser()` is true, the adapter does not initialize Bidscube / does not load ads. Publishers should also disable the Bidscube network for child users in MAX.

### OpenRTB 2.6

OpenRTB 2.6-style podded video response parsing is **not implemented** in this Android AppLovin adapter package yet.

**This release supports:**

- raw VAST
- root JSON `adm`
- regular Bidscube video/image request flow

**This release does not support:**

- `bids[]`
- `seatbid[].bid[]`
- `slotinpod`
- `poddur`
- `rqddurs`
- podded video playback

If OpenRTB 2.6 podded video is a release requirement, implement the OpenRTB response parser before shipping.

## Troubleshooting

- If the network initializes but ads do not load, verify the MAX **Placement ID**. **`app_id`** is optional.
- If MAX does not recognize the custom network, verify the Android adapter class name is `com.applovin.mediation.adapters.BidscubeMediationAdapter`.
- Run consent before initializing AppLovin MAX and loading ads.
- For **LiteNoVideo**, rewarded and interstitial video requests fail gracefully (unsupported / no fill) — use a video-capable adapter artifact if you need video.
- If reward never fires, confirm you are on **1.2.16+** — reward is only forwarded from `onUserRewarded`.
- **Show / request failures:** see [Error codes](../docs/errors.md) — e.g. code **204** = SSP no fill, **1004** = missing Activity (fixed in 1.2.16+ with official adapter).

## Release

- **Artifacts:** `com.bidscube:applovin-bidscube-max-adapter-*` (four variants at **1.2.21**)
- **Version source:** `BidscubeAdapterVersion` env var, default `1.2.21`
- **Full maintainer guide:** [RELEASE.md](../RELEASE.md)

```bash
export BidscubeVersion=1.2.21
export BidscubeAdapterVersion=1.2.21
./gradlew clean stageAllReleaseAars -PskipSigning=true
```

For Maven publishing, provide `mavenCentralUsername` and `mavenCentralPassword`; signing uses GPG (`useGpgCmd()`).
