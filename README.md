cnc tv v2.0.0 — Release Notes

Package: app.cnctv · Version: 2.0.0 (versionCode 2) · Min SDK: Android 7.0 (API 24) · Target SDK: Android 15 (API 35)
APK: app-release.apk (2.68 MB, universal, R8-minified & resource-shrunk)
Source: cnctv-source-v2.0.0.zip (1.71 MB, 138 files)

Highlights
Pure Media3 ExoPlayer 1.4.1 (MPV Removed): Lightweight 2.68 MB universal APK with no native .so bloat. Supports HLS, fMP4/CMAF, DASH/MPD, SmoothStreaming, RTSP/RTSPS, and progressive formats (MP4, MKV, WebM, AVI, FLV, TS), plus HTTP cleartext stream support (network_security_config.xml).
Auto DRM Decoding & Playback Stability:
Automatically extracts inline ClearKey keys (hex and Base64/Base64URL), multi-key drmKeys, nested DRM payloads, and remote license URLs (licenseUrl, drmLicense, pipe-delimited headers).
Multi-session ClearKey playback with automatic retry fallbacks (GET → Referer/Origin GET → POST JSON, Widevine L3/default, ClearKey ↔ Widevine, HTTP/2 → HTTP/1.1, and chunkless-off HLS).
Dedicated BridgeProxyHls client tuning (HTTP/1.1, extended connect/rebuffer timeouts) for proxy HLS streams.
Fixed ClearKey MPD rainbow/grey macroblock corruption by disabling MediaCodec async queueing and recreating ExoPlayer cleanly across HLS ↔ MPD switches.
Automatic & Manual Server Failover: Multi-link support per channel with an Auto Failover mode and a Manual Link Picker (including Load Backup Links), preferring HD/Full HD streams first.
Live Events Hub (Manifest-Gated):
Shown automatically only when the active manifest supports live-event catalogs (hidden otherwise).
Horizontal poster-card rows grouped by provider (e.g., PlayZTV, Cricify, SKTech, SportzX, etc.) with a combined top Live Events row in portrait mode.
Uses each event's own stream links and cross-provider backup event links (no fallback to unrelated TV channels).
Full Android TV D-pad focus support with crisp 3dp white focus border, zoom-on-focus elevation, and auto-focus on open.
Liquid Glass UI & Poster Auto-Fit:
Liquid Glass theme (default ON, toggleable to Classic Dark) with translucent frosted panels, accent presets, and Resize Player (Fit / Fill / Stretch / 16:9 / 4:3).
Unified Rounded Poster Cards across the bottom banner, loading overlay, channel list, and Live Events with ViewOutlineProvider clipping and 1dp hairline rims — zero inner padding gaps or double borders.
Smart ThumbLoader Auto-Fit (ARGB_8888): Full-bleed posters/banners use CENTER_CROP edge-to-edge; solid-background logo boxes use FIT_CENTER with seamless corner-color fill; transparent PNG logos keep clean inner breathing room.
Centered Transparent Loader: Removed the frosted box behind the loading/buffering indicator and centered it cleanly above the bottom banner (dead-center in fullscreen, upper video area on portrait phones).
Audio, Subtitles & Catalog Cleanup:
Combined Audio & Subtitles (CC) picker with clear language labels and ISO codes (e.g., English (ENG), Hindi (HIN), Tamil (TAM), Telugu (TEL)), channel hints (5.1, Stereo, etc.), active selection state, and CC ON/OFF toggle.
Default manifest preset (cnc) points to the active CNC manifest; switching manifests automatically resets health state, clears cached events/thumbnails, and re-syncs channels and DRM keys.
Collapsed fragmented categories into clean main categories (Live Events, Sports, Movies, Entertainment, News, Music, Kids, etc.) and filtered out dead paywall/fallback stub streams.
