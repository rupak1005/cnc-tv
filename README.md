<p align="center">
  <img src="docs/assets/banner.jpg" alt="cnc tv — Live Television for Android TV, Mobile & Windows" width="100%" />
</p>

<p align="center">
  <img src="docs/assets/icon.png" alt="cnc tv app icon" width="84" />
</p>

<h1 align="center">cnc tv</h1>

<p align="center">
  <strong>Fast, lightweight live television for Android TV, Fire TV, Android Phones, and Windows 10/11.</strong><br />
  AndroidX Media3 (ExoPlayer) &amp; Rust + WebView2 · Liquid Glass UI · ClearKey &amp; Widevine DRM · Auto Failover
</p>

<p align="center">
  <a href="https://github.com/Imm0rtal001/cnc-tv/releases/latest">
    <img src="https://img.shields.io/github/v/release/Imm0rtal001/cnc-tv?style=flat-square&color=D5101A&label=release" alt="Latest Release" />
  </a>
  <a href="https://github.com/Imm0rtal001/cnc-tv/actions/workflows/build-apk.yml">
    <img src="https://github.com/Imm0rtal001/cnc-tv/actions/workflows/build-apk.yml/badge.svg" alt="Build & Release APK" />
  </a>
  <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024–35)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 7.0+ (API 24–35)" />
  <img src="https://img.shields.io/badge/Windows-10%20%2F%2011%20(x64)-0078D6?style=flat-square&logo=windows&logoColor=white" alt="Windows 10/11 (x64)" />
  <img src="https://img.shields.io/badge/Kotlin-17-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Rust-WebView2-DEA584?style=flat-square&logo=rust&logoColor=white" alt="Rust + WebView2" />
  <img src="https://img.shields.io/badge/Media3-1.4.1-0A84FF?style=flat-square" alt="Media3 ExoPlayer 1.4.1" />
  <img src="https://img.shields.io/badge/APK-~1.2%20MB-10B981?style=flat-square" alt="APK Size ~1.2 MB" />
  <img src="https://img.shields.io/badge/Setup-~2.5%20MB-10B981?style=flat-square" alt="Windows Setup ~2.5 MB" />
</p>

<p align="center">
  <a href="#download--install"><strong>Download</strong></a> ·
  <a href="#features">Features</a> ·
  <a href="#windows-desktop-edition-rust--webview2">Windows</a> ·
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
      String-interned binary cache (<code>CNCT v1</code>) on Android, raw preloaded RAM cache on Windows, HTTP keep-alive, and tiny <strong>~1.2 MB APK / ~2.5 MB Setup</strong> builds.
    </td>
    <td width="33%" valign="top">
      <strong>📺 TV Remote &amp; Desktop First</strong><br />
      D-pad navigation, <code>0–9</code> jump, <code>CH+/CH-</code> zapping, and voice search on TV — plus keyboard shortcuts, click-outside popups, and responsive snap-to-4K layout on Windows.
    </td>
    <td width="33%" valign="top">
      <strong>🎨 Liquid Glass Studio</strong><br />
      10 accent themes, adjustable surface opacity (<code>0%–100%</code>), backdrop blur, Classic Dark mode, seamless borderless Windows chrome, and dual launcher identities.
    </td>
  </tr>
  <tr>
    <td width="33%" valign="top">
      <strong>🛡️ Resilient Playback</strong><br />
      MPEG-DASH (ClearKey &amp; Widevine), HLS, RTSP, SmoothStreaming, pooled connections, built-in DoH DNS fallback on Windows, and fast automatic multi-server failover.
    </td>
    <td width="33%" valign="top">
      <strong>📡 Multi-Source Catalog</strong><br />
      Stremio-compatible addon manifests, custom M3U/M3U8 playlists (up to 10), and built-in FAST channels (Samsung TV+, Xiaomi TV+, TCL, Public IPTV, ZeeRepo).
    </td>
    <td width="33%" valign="top">
      <strong>⏺️ Built-in Recorder (Android)</strong><br />
      Record live HLS streams directly to <code>Movies/cnc_tv/</code> as immediately playable <code>.mp4</code> (with <code>.ts</code> fallback) on TV and phone.
    </td>
  </tr>
</table>

---

## Download & Install

Grab the latest pre-built releases directly from **[GitHub Releases](https://github.com/Imm0rtal001/cnc-tv/releases/latest)**.

| Platform | Artifact | Requirement | Install Size |
| --- | --- | --- | --- |
| **Android TV / Google TV / Fire TV / Mobile** | `app-release.apk` | Android 7.0+ (API 24–35) | **~1.2 MB** (R8 minified, resource shrunk) |
| **Windows Desktop (64-bit)** | `cnc-tv-rust-setup-2.3.0.exe` | Windows 10 / 11 (x64) + WebView2 Runtime | **~2.52 MB** (NSIS installer, per-user) |

> **Verification & Install Notes:**
> - **Android:** Automated builds without custom signing secrets use the Android Debug certificate. If switching signing keys, uninstall the previous APK once before installing. Every Android release includes a `.sha256` checksum asset.
> - **Windows:** Unsigned builds may show Windows SmartScreen (*"Windows protected your PC"*) — click **More info → Run anyway**. Installing starts fresh at the 4-step Setup Wizard, and uninstalling removes all app data, cache, and settings cleanly.

---

## Features

### 1. First-Time Setup Wizard
- **Manifest Configuration** — Enter one or more Stremio-compatible addon `manifest.json` URLs on first launch (or skip to configure later in Settings).
- **Language Filtering** — Pick enabled channel languages (with an **All Languages** toggle on Windows) — editable anytime in Settings.
- **Skip Language Selection** — Optionally bypass the per-category language picker and jump straight into all enabled channels.
- **Theme Preview** — Choose from 10 accent presets with live preview.

### 2. TV Guide, Live Events & Navigation
- **Smart Categories & Quick Lists** — *Recently Viewed*, *All Channels*, *Search*, *My Favourites*, *HD Channels*, and normalized main categories (*News*, *Entertainment*, *Movies*, *Sports*, *Kids*, *Music*, etc.).
- **Live Events Hub** — Horizontal poster cards grouped by provider, live/upcoming/ended status pills, countdown/sync info, and isolated manifest-driven updates.
- **Auto-Hide Overlays** — Smart auto-hide for TV Guide and Channel Banner (`3s–15s` or `Never`).
- **Effortless Channel Zapping** — Physical remote `0–9` entry, `CH+`/`CH-` (`PROG +/-`, `PAGE_UP`/`PAGE_DOWN`), banner `<` / `>` controls, virtual `123` Number Pad, infinite section-scoped *Nearby Channels*, and double-`Back` exit protection.

### 3. Playback Engine & Controls
- **Android (`Media3 / ExoPlayer 1.4.1`)** — **MPEG-DASH** (ClearKey & Widevine DRM), **HLS**, **RTSP**, **SmoothStreaming**, and bridge proxy fallback streams.
- **Windows (`Rust axum Proxy + hls.js + Shaka Player`)** — Connection-pooled HTTP proxy with keep-alive, `no-store` live manifest rewriting, ClearKey DRM support, **HLS-first fast start**, **background backup-link preloading**, and smart **3s failover** on unresponsive streams (without falsely timing out active HD downloads).
- **Instant Video Quality Switching** — Forces the highest-bitrate track matching the chosen resolution and flushes stale buffers immediately (or starts fast in `Auto` and ramps up cleanly).
- **Multi-Audio & Aspect Modes** — Per-channel audio/subtitle switching, global preferred audio language, and *Fit Screen*, *Fill / Crop*, *Stretch*, *16:9*, *4:3*.
- **Buffer Cache & Live Delay** — Configurable RAM buffer presets and live-edge delay for smooth playback on unstable networks.

### 4. Stream Recording (Android TV & Phone)
- Records live HLS streams from the live edge directly into `Movies/cnc_tv/` (`.mp4` via `MediaExtractor` + `MediaMuxer` for muxed `.ts`, fMP4, and demuxed A/V, with automatic `.ts` fallback).
- Properly clears `MediaStore.Video.Media.IS_PENDING` on stop so recordings play immediately on Android TV media players (including TCL Android TV) and phones.

### 5. Phone-Only Extras
- **Picture-in-Picture (PiP)** — Press Home or tap the PiP button in the banner to float playback (Android 8.0+).
- **Swipe Gestures** — Vertical swipe on the left half adjusts brightness; right half adjusts media volume.

### 6. Display & Appearance Customization
- **10 Accent Presets** with automatic dark/light text contrast (including Pure White).
- **Surface Opacity (`0%–100%`)** across menus, banners, and overlays.
- **Backdrop Blur** — Optional GPU blur on Android 12+ (`RenderEffect`) and live CSS backdrop blur on Windows.
- **Launcher Identity** — Toggle app name and icon between **`cnc tv`** (default) and **`Live TV`** on both Android and Windows (updates live title bar, window title, and taskbar icon on Windows).

---

## Windows Desktop Edition (Rust + WebView2)

Built with a native **Rust** backend (`axum`, `tokio`, `reqwest`/`rustls`, `tao`, `wry` WebView2) and a zero-bloat embedded Liquid Glass UI:

- **Seamless Frameless Chrome** — Custom translucent Liquid Glass title bar with Windows 11 rounded corners and OS accent border removed via `DwmSetWindowAttribute` (`DWMWA_BORDER_COLOR = DWMWA_COLOR_NONE`).
- **Live Background Playback** — Returning from the player to *TV Guide*, *Channel List*, or *Live Events* keeps the active channel playing live behind the frosted glass overlay.
- **HLS-First Fast Failover** — Defaults to **HLS first**, pre-fetches exact-channel backup links silently in the background while Link 1 buffers, switches dead streams in **~3s**, and keeps active slow HD downloads buffering smoothly without false `Timeout` errors.
- **Built-in DoH DNS Fallback** — Automatically falls back to Google / Cloudflare DNS-over-HTTPS (with cached pinned `reqwest` clients) if local OS DNS fails to resolve CDN hosts such as `*.cdn.jio.com`.
- **Responsive Across All Displays** — Scales cleanly from `720×480` snapped windows through `1280×720` / `1366×768` laptops up to `1920×1080` and `4K` monitors.
- **Clean Desktop UX** — Locked browser right-click context menu (`Loop`, `Save video`, `Copy link`, `PiP`), click-outside dismissal on popups and number pad (no cluttered `×` buttons), `24-hour` clock (`dd MMM, HH:mm`), and embedded multi-size app/setup icon (`16×16`–`256×256`).

### Windows Keyboard Shortcuts

| Key | Action |
| --- | --- |
| `Up` / `Down` | Previous / Next channel |
| `0–9` | Jump to channel number |
| `Enter` / Click video | Toggle player control banner / fullscreen |
| `Space` | Play / Pause |
| `M` | Mute / Unmute |
| `G` | Toggle TV Guide |
| `N` | Infinite section-scoped Nearby Channels |
| `F` | Toggle fullscreen |
| `D` | Toggle player diagnostics overlay |
| `Esc` / `Backspace` | Dismiss popup / return to TV Guide |

---

## Performance

Engineered to stay fast and light on low-RAM TV sticks, older set-top boxes, and everyday Windows PCs:

### Android (JDK 21 Measurements)

| Path | Before | After | Improvement |
| --- | ---: | ---: | ---: |
| Catalog cache load (5,000 channels) | 92.59 ms / 36.59 MB (NDJSON) | **11.62 ms / 4.42 MB** (`CNCT v1`) | **7.97× faster** · **−87.9% alloc** · **−50.2% size** |
| FAST macro replacement (10,000 URLs) | 248.25 ms / 75.72 MB | **60.93 ms / 18.50 MB** | **4.07× faster** · **−75.6% alloc** |
| Category normalization (10,000 calls) | 18.69 ms / 20.73 MB | **8.52 ms / 2.04 MB** | **2.19× faster** · **−90.2% alloc** |
| Streaming catalog JSON parser (5,000 metas) | 138.78 ms | **81.77 ms** | **1.70× faster** |
| Search filtering ×5 (10,000 channels) | 3.36 MB alloc | **0.20 MB alloc** | **−94.0% alloc** |
| Release APK (R8 + resource shrinking) | 2.7 MB (6.35 MB raw) | **~1.2 MB (2.47 MB raw)** | **~−52% APK** · **−61.2% raw** |

*Windows Rust release profile uses `opt-level = 3`, `lto = "thin"`, `strip = true`, `codegen-units = 1`, pooled HTTP keep-alive clients, and raw in-memory catalog preloading for a **~2.52 MB** compressed NSIS installer.*

---

## What's New in v2.3.0

### Android
- **Version row in Settings** displaying the installed version (`v2.3.0`, `versionCode 5`).
- **Removed Donate screen & ZXing** — removed the Settings entry along with unused `DonateOverlay.kt`, `overlay_donate.xml`, `ic_donate.xml`, and `com.google.zxing:core:3.5.3` for a smaller APK.
- **Performance & Size Pass** — `CNCT v1` binary cache, pooled OkHttp across player & recorder, `DiffUtil` adapters, debounced search, shared bounded I/O pool, and subsetted Google Sans fonts.
- **Automated CI & Releases** — GitHub Actions workflow runs unit tests, builds the R8 release APK, and publishes formatted releases with SHA-256 checksums.

### Windows (Rust + WebView2)
- **Full Rust + WebView2 Desktop Edition** (`cnc-tv-rust-setup-2.3.0.exe`, ~2.52 MB, embedded `cnc tv` multi-size icon & version metadata).
- **Seamless Liquid Glass Window** — Borderless frameless title bar with Windows 11 rounded corners and no OS accent border line.
- **HLS-First & Fast 3s Failover** — Defaults to HLS, preloads exact-channel backup links silently in the background, uses pooled `reqwest` streaming clients without mid-segment cutoffs, and adds a progress-aware watchdog so slow HD channels never falsely show `Timeout`.
- **Live Channel Behind TV Guide** — Pressing Back keeps the running channel playing smoothly behind the frosted sidebar.
- **Launcher Identity Switcher** — Toggle between **`cnc tv`** (default) and **`Live TV`** directly in *Display & Navigation*, updating title bar and taskbar icons live.
- **Clean Popups & Locked Context Menu** — Removed `×` buttons from popups in favor of click-outside dismissal, and locked WebView2 right-click media menus.
- **Responsive Layout** — Scales cleanly from `720×480` snapped windows to `1920×1080` and `4K` displays.
- **Fresh Install & Full Uninstall Cleanup** — Per-user NSIS installer launches at Setup Steps 1–4 after install and removes all app data cleanly on uninstall.

---

## Building Locally

### Android

**Prerequisites:** JDK 17 · Android SDK (`compileSdk 35`, `minSdk 24`, `targetSdk 35`) · Gradle Wrapper (included)

```bash
# Linux / macOS
bash ./gradlew testDebugUnitTest
bash ./gradlew assembleDebug     # -> app/build/outputs/apk/debug/app-debug.apk
bash ./gradlew assembleRelease   # -> app/build/outputs/apk/release/app-release.apk
```

```powershell
# Windows (PowerShell)
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
.\gradlew.bat assembleRelease
```

### Windows Desktop (Rust + WebView2)

**Prerequisites:** Rust (`stable-x86_64-pc-windows-gnu` or `msvc`) · MinGW-w64 (e.g. `C:\mingw64\bin` for `gnu` toolchain) · WebView2 Runtime · NSIS 3.x (`makensis.exe`, optional for installer)

```powershell
cd cnctv-rust

# Run unit tests
cargo test

# Build optimized release binary -> target\release\cnc-tv-debug.exe
cargo build --release

# Stage binary and build NSIS setup installer -> dist\cnc-tv-rust-setup-2.3.0.exe
Copy-Item "target\release\cnc-tv-debug.exe" "dist\cnc-tv.exe" -Force
makensis.exe installer.nsi
```

### Code Signing (Optional)

- **Android:** Create a local git-ignored `keystore.properties` at the repo root (or set GitHub Actions secrets `SIGNING_KEY_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
- **Windows:** Sign `dist\cnc-tv.exe` before running `makensis.exe`, then sign `dist\cnc-tv-rust-setup-2.3.0.exe` using `signtool` with an OV/EV certificate or Azure Trusted Signing:
  ```powershell
  signtool sign /fd SHA256 /tr http://timestamp.digicert.com /td SHA256 /f "C:\path\to\cert.pfx" /p $env:CODESIGN_PASS "dist\cnc-tv.exe"
  makensis.exe installer.nsi
  signtool sign /fd SHA256 /tr http://timestamp.digicert.com /td SHA256 /f "C:\path\to\cert.pfx" /p $env:CODESIGN_PASS "dist\cnc-tv-rust-setup-2.3.0.exe"
  ```

---

## Project Structure

```text
cnc-tv/
├── .github/workflows/build-apk.yml   # Automated Android test, build & GitHub Release pipeline
├── docs/assets/                      # README banner & app icon assets
├── app/src/                          # Android TV / Fire TV / Mobile (Kotlin + Media3)
│   ├── main/java/app/cnctv/
│   │   ├── MainActivity.kt           # TV Guide, D-pad, search, PiP & gesture controller
│   │   ├── data/
│   │   │   ├── events/               # LiveEventsRepository & feed parsers
│   │   │   ├── lang/                 # LanguageClassifier (channel_rules.json)
│   │   │   ├── model/                # Channel, StreamSource, FilterMode, settings enums
│   │   │   ├── playlist/             # Custom M3U, Samsung TV+, Xiaomi, TCL, Public IPTV, Zee
│   │   │   ├── prefs/                # SettingsStore
│   │   │   └── repo/                 # CatalogRepository (CNCT v1), CncPayloadDecoder, SharedNetworkPool
│   │   ├── player/                   # TvPlayerManager, StreamResolver, ServerFailover, StreamRecorder
│   │   └── ui/                       # ThemePresets, AccentStyler, ThumbLoader, adapters & overlays
│   └── test/                         # 11 JUnit unit test suites
└── cnctv-rust/                       # Windows Desktop Edition (Rust + WebView2)
    ├── Cargo.toml / build.rs / app.rc / installer.nsi
    ├── src/
    │   ├── main.rs                   # Frameless tao/wry window, DWM glass chrome, WM_SETICON identity
    │   ├── proxy.rs                  # axum loopback proxy, pooled reqwest, DoH DNS, manifest rewriter
    │   ├── catalog.rs                # Sync, ClearKey payload decoder, M3U/FAST parsers, unit tests
    │   ├── models.rs                 # Settings, Channel, StreamSource & API models
    │   └── store.rs                  # %APPDATA%\cnc tv persistence & cache
    └── assets/                       # Embedded Liquid Glass UI (index.html, styles.css, app.js, hls.min.js, shaka, icons)
```

---

## Disclaimer

**cnc tv** is a media player client only. It does not host, provide, or distribute any media streams, channels, or copyrighted content. Users are solely responsible for configuring their own lawful addon manifests and playlists.

---

<p align="center">
  Made for fast, clean live television on every screen — Android TV, Mobile &amp; Windows.<br />
  <a href="https://github.com/Imm0rtal001/cnc-tv/issues">Report an Issue</a> ·
  <a href="https://github.com/Imm0rtal001/cnc-tv/releases">All Releases</a>
</p>
