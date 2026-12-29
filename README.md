<p align="center">
  <img src="docs/assets/banner.jpg" alt="cnc tv — Live Television for Android TV & Mobile" width="100%" />
</p>

<p align="center">
  <img src="docs/assets/icon.png" alt="cnc tv app icon" width="84" />
</p>

<h1 align="center">cnc tv</h1>

<p align="center">
  <strong>Fast, lightweight, D-pad-first live television for Android TV, Fire TV, and Android Phones.</strong><br />
  Powered by AndroidX Media3 (ExoPlayer) · Liquid Glass UI · ClearKey &amp; Widevine DRM · Auto Failover
</p>

<p align="center">
  <a href="https://github.com/Imm0rtal001/cnc-tv/releases/latest">
    <img src="https://img.shields.io/github/v/release/Imm0rtal001/cnc-tv?style=flat-square&color=D5101A&label=release" alt="Latest Release" />
  </a>
  <a href="https://github.com/Imm0rtal001/cnc-tv/actions/workflows/build-apk.yml">
    <img src="https://github.com/Imm0rtal001/cnc-tv/actions/workflows/build-apk.yml/badge.svg" alt="Build & Release APK" />
  </a>
  <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024–35)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 7.0+ (API 24–35)" />
  <img src="https://img.shields.io/badge/Kotlin-17-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Media3-1.4.1-0A84FF?style=flat-square" alt="Media3 ExoPlayer 1.4.1" />
  <img src="https://img.shields.io/badge/APK-~1.2%20MB-10B981?style=flat-square" alt="APK Size ~1.2 MB" />
</p>

<p align="center">
  <a href="#download--install"><strong>Download</strong></a> ·
  <a href="#features">Features</a> ·
  <a href="#performance">Performance</a> ·
  <a href="#whats-new-in-v230">What's New</a> ·
  <a href="#building-locally">Build Locally</a> ·
  <a href="#project-structure">Architecture</a>
</p>

---

## Highlights

<table>
  <tr>
    <td width="33%" valign="top">
      <strong>⚡ Built for Speed</strong><br />
      String-interned binary catalog cache (<code>CNCT v1</code>), HTTP keep-alive, parallel manifest sync, and a <strong>~1.2 MB</strong> R8-shrunk APK.
    </td>
    <td width="33%" valign="top">
      <strong>📺 TV Remote First</strong><br />
      Zero-clutter D-pad navigation, physical <code>0–9</code> jump, <code>CH+/CH-</code> zapping, virtual number pad, voice search, and smart auto-hide overlays.
    </td>
    <td width="33%" valign="top">
      <strong>🎨 Liquid Glass Studio</strong><br />
      10 accent themes, adjustable surface opacity (<code>0%–100%</code>), optional Android 12+ GPU blur, Classic Dark mode, and dual launcher identities.
    </td>
  </tr>
  <tr>
    <td width="33%" valign="top">
      <strong>🛡️ Resilient Playback</strong><br />
      MPEG-DASH (ClearKey &amp; Widevine), HLS, RTSP, SmoothStreaming, pooled HTTP/2 zapping, and automatic multi-server failover.
    </td>
    <td width="33%" valign="top">
      <strong>📡 Multi-Source Catalog</strong><br />
      Stremio-compatible addon manifests, custom M3U playlists, and built-in FAST channels (Samsung TV+, Xiaomi TV+, TCL, Public IPTV, ZeeRepo).
    </td>
    <td width="33%" valign="top">
      <strong>⏺️ Built-in Recorder</strong><br />
      Record live HLS streams directly to <code>Movies/cnc_tv/</code> as immediately playable <code>.mp4</code> (with <code>.ts</code> fallback) on TV and phone.
    </td>
  </tr>
</table>

---

## Download & Install

Grab the latest pre-built release APK directly from **[GitHub Releases](https://github.com/Imm0rtal001/cnc-tv/releases/latest)** — every push to `main` and every `v*` / `cnctv*` tag is automatically tested, built, checksummed, and published via GitHub Actions.

| Requirement | Detail |
| --- | --- |
| **Platform** | Android TV, Google TV, Fire TV, Android Phones & Tablets |
| **Min / Target SDK** | Android 7.0 (API 24) / Android 15 (API 35) |
| **Install Size** | **~1.2 MB** compressed release APK (R8 minified, resource shrunk) |
| **Verification** | Every release includes a `.sha256` checksum asset |

> **Sideloading tip:** Automated builds without custom signing secrets use the Android Debug certificate. If you previously installed a build signed with a different key, uninstall it once before installing the new APK.

---

## Features

### 1. First-Time Setup Wizard
- **Manifest Configuration** — Enter one or more Stremio-compatible addon `manifest.json` URLs on first launch.
- **Language Filtering** — Pick which channel languages are enabled across the catalog (editable anytime in Settings).
- **Skip Language Selection** — Optionally bypass the per-category language picker and jump straight into all enabled channels.
- **Theme Preview** — Choose from 10 accent presets with live preview.

### 2. TV Guide, Live Events & Navigation
- **Smart Categories & Quick Lists** — *Recently Viewed*, *All*, *Search* (text & voice input), *My Favourites*, *HD Channels*, and normalized categories (*News*, *Entertainment*, *Movies*, *Sports*, *Kids*, *Music*, etc.).
- **Live Events Hub** — Event poster cards, live countdown timers, category filters, and automatic background refresh.
- **Auto-Hide Overlays** — TV Guide auto-hides after **10s** of inactivity (paused during search); Channel Banner auto-hides after **8s** by default (configurable `3s–15s` or `Never`).
- **Effortless Channel Zapping** — Physical remote `0–9` entry (2s auto-jump), `CH+`/`CH-` (`PROG +/-`, `PAGE_UP`/`PAGE_DOWN`), banner `<` / `>` controls, virtual `123` Number Pad, and double-`Back` exit protection.

### 3. Playback Engine & Controls
- **AndroidX Media3 (ExoPlayer 1.4.1)** — Supports **MPEG-DASH** (ClearKey & Widevine DRM), **HLS**, **RTSP**, **SmoothStreaming**, and bridge proxy fallback streams.
- **Multi-Server Auto Failover** — Pooled OkHttp HTTP/2 clients with fast timeouts, stream health tracking, and seamless candidate fallback.
- **Instant Video Quality Switching** — Forces the highest-bitrate track matching the chosen resolution and flushes stale buffers immediately.
- **Multi-Audio & Aspect Modes** — Per-channel audio switching, global preferred audio language, and *Fit Screen*, *Fill / Crop*, *Stretch*, *16:9*, *4:3*.
- **Buffer Cache & Live Delay** — `Low`, `Balanced`, `High`, and `Extra High` RAM buffers paired with `0s–30s` live-edge delay for smooth playback on unstable networks.

### 4. Stream Recording (TV & Phone)
- Records live HLS streams from the live edge directly into `Movies/cnc_tv/` (`.mp4` via `MediaExtractor` + `MediaMuxer` for muxed `.ts`, fMP4, and demuxed A/V, with automatic `.ts` fallback).
- Properly clears `MediaStore.Video.Media.IS_PENDING` on stop so recordings play immediately on Android TV media players (including TCL Android TV) and phones.

### 5. Phone-Only Extras
- **Picture-in-Picture (PiP)** — Press Home or tap the PiP button in the banner to float playback (Android 8.0+).
- **Swipe Gestures** — Vertical swipe on the left half adjusts brightness; right half adjusts media volume.

### 6. Display & Appearance Customization
- **10 Accent Presets** with automatic dark/light text contrast (including Pure White).
- **Surface Opacity (`0%–100%`)** across menus, banners, and overlays.
- **Optional GPU Blur (Android 12+)** via `RenderEffect` (OFF by default for zero overhead on low-end TV sticks).
- **Launcher Identity** — Toggle app name and icon between **`cnc tv`** and **`Live TV`**.

---

## Performance

Engineered to stay fast and light on low-RAM TV sticks and older set-top boxes (JDK 21 measurements):

| Path | Before | After | Improvement |
| --- | ---: | ---: | ---: |
| Catalog cache load (5,000 channels) | 92.59 ms / 36.59 MB (NDJSON) | **11.62 ms / 4.42 MB** (`CNCT v1`) | **7.97× faster** · **−87.9% alloc** · **−50.2% size** |
| FAST macro replacement (10,000 URLs) | 248.25 ms / 75.72 MB | **60.93 ms / 18.50 MB** | **4.07× faster** · **−75.6% alloc** |
| Category normalization (10,000 calls) | 18.69 ms / 20.73 MB | **8.52 ms / 2.04 MB** | **2.19× faster** · **−90.2% alloc** |
| Streaming catalog JSON parser (5,000 metas) | 138.78 ms | **81.77 ms** | **1.70× faster** |
| Search filtering ×5 (10,000 channels) | 3.36 MB alloc | **0.20 MB alloc** | **−94.0% alloc** |
| Release APK (R8 + resource shrinking) | 2.7 MB (6.35 MB raw) | **~1.2 MB (2.47 MB raw)** | **~−52% APK** · **−61.2% raw** |

*Legacy NDJSON and `JSONArray` catalog caches migrate transparently to `CNCT v1` on first refresh. Dynamic non-Latin channel scripts fall back cleanly to Android system fonts.*

---

## What's New in v2.3.0

- **Version row in Settings** displaying the installed version (`v2.3.0`, `versionCode 5`).
- **Removed Donate entry** from the Settings menu (kept `com.google.zxing:core:3.5.3` while `DonateOverlay.kt` remains in the source tree so builds stay green).
- **Performance & Size Pass** — `CNCT v1` binary cache, pooled OkHttp across player & recorder, `DiffUtil` adapters, debounced search, shared bounded I/O pool, and subsetted Google Sans fonts.
- **Automated CI & Releases** — GitHub Actions workflow runs unit tests, builds the R8 release APK, and publishes formatted releases with **What's New**, **Build Info**, and SHA-256 checksums on pushes to `main` and `v*` / `cnctv*` tags.

---

## Building Locally

### Prerequisites
- **JDK 17**
- **Android SDK** (`compileSdk 35`, `minSdk 24`, `targetSdk 35`)
- **Gradle Wrapper** (included in the repository)

### Linux / macOS
```bash
# Run unit tests
bash ./gradlew testDebugUnitTest

# Build debug APK -> app/build/outputs/apk/debug/app-debug.apk
bash ./gradlew assembleDebug

# Build R8-minified release APK -> app/build/outputs/apk/release/app-release.apk
bash ./gradlew assembleRelease
```

### Windows (PowerShell)
```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
.\gradlew.bat assembleRelease
```

### Release Signing (Optional)
Create a local `keystore.properties` (git-ignored) at the repo root, or configure GitHub Actions secrets (`SIGNING_KEY_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`):
```properties
storeFile=path/to/release-keystore.jks
storePassword=your-store-password
keyAlias=your-key-alias
keyPassword=your-key-password
```

---

## Project Structure

```text
cnc-tv/
├── .github/workflows/build-apk.yml   # Automated test, build & GitHub Release pipeline
├── docs/assets/                      # README banner & app icon assets
└── app/src/
    ├── main/java/app/cnctv/
    │   ├── MainActivity.kt           # TV Guide, D-pad, search, PiP & gesture controller
    │   ├── data/
    │   │   ├── events/               # LiveEventsRepository & feed parsers
    │   │   ├── lang/                 # LanguageClassifier (channel_rules.json)
    │   │   ├── model/                # Channel, StreamSource, FilterMode, settings enums
    │   │   ├── playlist/             # Custom M3U, Samsung TV+, Xiaomi, TCL, Public IPTV, Zee
    │   │   ├── prefs/                # SettingsStore
    │   │   └── repo/                 # CatalogRepository (CNCT v1), CncPayloadDecoder, SharedNetworkPool
    │   ├── player/                   # TvPlayerManager, StreamResolver, ServerFailover, StreamRecorder
    │   └── ui/                       # ThemePresets, AccentStyler, ThumbLoader, adapters & overlays
    └── test/                         # 11 JUnit unit test suites
```

---

## Disclaimer

**cnc tv** is a media player client only. It does not host, provide, or distribute any media streams, channels, or copyrighted content. Users are solely responsible for configuring their own lawful addon manifests and playlists.

---

<p align="center">
  Made for fast, clean live television on every screen.<br />
  <a href="https://github.com/Imm0rtal001/cnc-tv/issues">Report an Issue</a> ·
  <a href="https://github.com/Imm0rtal001/cnc-tv/releases">All Releases</a>
</p>
