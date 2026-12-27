package app.cnctv.data.prefs

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import app.cnctv.data.model.AspectMode
import app.cnctv.data.model.BufferPreset
import app.cnctv.data.model.RefreshInterval
import app.cnctv.data.model.StreamFormatPriority
import org.json.JSONArray
import org.json.JSONObject

class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var manifestUrls: List<String>
        get() {
            val raw = prefs.getString(KEY_MANIFEST_URLS, null)
            if (raw.isNullOrBlank()) return emptyList()
            return raw.lines().map { resolveManifestInput(it) }.filter { it.isNotEmpty() }
        }
        set(value) {
            val joined = value.map { resolveManifestInput(it) }.filter { it.isNotEmpty() }.joinToString("\n")
            prefs.edit().putString(KEY_MANIFEST_URLS, joined).apply()
        }

    var refreshInterval: RefreshInterval
        get() = RefreshInterval.fromName(prefs.getString(KEY_REFRESH_INTERVAL, null))
        set(value) = prefs.edit().putString(KEY_REFRESH_INTERVAL, value.name).apply()

    var lastSyncMs: Long
        get() = prefs.getLong(KEY_LAST_SYNC_MS, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_SYNC_MS, value).apply()

    var catalogSchemaVersion: Int
        get() = prefs.getInt(KEY_CATALOG_SCHEMA_VER, 0)
        set(value) = prefs.edit().putInt(KEY_CATALOG_SCHEMA_VER, value).apply()

    var lastSyncedManifestKey: String
        get() = prefs.getString(KEY_LAST_SYNCED_MANIFEST, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_SYNCED_MANIFEST, value).apply()

    var manifestHasLiveEvents: Boolean
        get() = prefs.getBoolean(KEY_MANIFEST_HAS_LIVE_EVENTS, false)
        set(value) = prefs.edit().putBoolean(KEY_MANIFEST_HAS_LIVE_EVENTS, value).apply()

    var mainManifestEnabled: Boolean
        get() = prefs.getBoolean(KEY_MAIN_MANIFEST_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_MAIN_MANIFEST_ENABLED, value).apply()

    fun effectiveManifestUrls(): List<String> =
        if (mainManifestEnabled) manifestUrls else emptyList()

    var zeePlaylistEnabled: Boolean
        get() = prefs.getBoolean(KEY_ZEE_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_ZEE_ENABLED, value).apply()

    var samsungTvPlusEnabled: Boolean
        get() = prefs.getBoolean(KEY_SAMSUNG_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_SAMSUNG_ENABLED, value).apply()

    var samsungTvPlusRegion: String
        get() = prefs.getString(KEY_SAMSUNG_REGION, "in") ?: "in"
        set(value) = prefs.edit().putString(KEY_SAMSUNG_REGION, value.trim().lowercase().ifBlank { "in" }).apply()

    var xiaomiTvPlusEnabled: Boolean
        get() = prefs.getBoolean(KEY_XIAOMI_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_XIAOMI_ENABLED, value).apply()

    var xiaomiRegion: String
        get() = prefs.getString(KEY_XIAOMI_REGION, "all") ?: "all"
        set(value) = prefs.edit().putString(KEY_XIAOMI_REGION, value.trim().lowercase().ifBlank { "all" }).apply()

    var tclChannelEnabled: Boolean
        get() = prefs.getBoolean(KEY_TCL_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_TCL_ENABLED, value).apply()

    var tclRegion: String
        get() = prefs.getString(KEY_TCL_REGION, "all") ?: "all"
        set(value) = prefs.edit().putString(KEY_TCL_REGION, value.trim().lowercase().ifBlank { "all" }).apply()

    var publicIptvEnabled: Boolean
        get() = prefs.getBoolean(KEY_PUBLIC_IPTV_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_PUBLIC_IPTV_ENABLED, value).apply()

    var publicIptvCountry: String
        get() = prefs.getString(KEY_PUBLIC_IPTV_COUNTRY, "in") ?: "in"
        set(value) = prefs.edit().putString(KEY_PUBLIC_IPTV_COUNTRY, value.trim().lowercase().ifBlank { "in" }).apply()

    var customPlaylists: List<app.cnctv.data.playlist.CustomPlaylistEntry>
        get() {
            val rawJson = prefs.getString(KEY_CUSTOM_PLAYLISTS_JSON, null)
            if (!rawJson.isNullOrBlank()) {
                try {
                    val arr = JSONArray(rawJson)
                    val parsed = buildList(arr.length()) {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val url = obj.optString("url", "").trim()
                            val name = obj.optString("name", "").trim()
                            if (url.isNotEmpty()) {
                                add(app.cnctv.data.playlist.CustomPlaylistEntry(name = name, url = url))
                            }
                        }
                    }
                    return app.cnctv.data.playlist.CustomPlaylistValidator.normalizeList(parsed)
                } catch (_: Exception) {
                }
            }
            val legacyRaw = prefs.getString(KEY_CUSTOM_PLAYLIST_URLS, null) ?: return emptyList()
            val legacyUrls = legacyRaw.lines().map { it.trim() }.filter { it.isNotEmpty() }
            return app.cnctv.data.playlist.CustomPlaylistValidator.migrateLegacyUrls(legacyUrls)
        }
        set(value) {
            val cleaned = app.cnctv.data.playlist.CustomPlaylistValidator.normalizeList(value)
            val arr = JSONArray()
            cleaned.forEach { entry ->
                arr.put(
                    JSONObject()
                        .put("name", entry.name)
                        .put("url", entry.url)
                )
            }
            val legacyJoined = cleaned.joinToString("\n") { it.url }
            prefs.edit()
                .putString(KEY_CUSTOM_PLAYLISTS_JSON, arr.toString())
                .putString(KEY_CUSTOM_PLAYLIST_URLS, legacyJoined)
                .apply()
        }

    var customPlaylistUrls: List<String>
        get() = customPlaylists.map { it.url }
        set(value) {
            val existingByUrl = customPlaylists.associateBy { it.url.lowercase() }
            val merged = value.mapIndexed { idx, rawUrl ->
                val clean = rawUrl.trim()
                val keptName = existingByUrl[clean.lowercase()]?.name
                    ?: app.cnctv.data.playlist.CustomPlaylistValidator.defaultNameForUrl(clean, idx + 1)
                app.cnctv.data.playlist.CustomPlaylistEntry(name = keptName, url = clean)
            }
            customPlaylists = merged
        }

    fun buildPlaylistConfig(): app.cnctv.data.repo.ExtraPlaylistConfig =
        app.cnctv.data.repo.ExtraPlaylistConfig(
            zeeEnabled = zeePlaylistEnabled,
            samsungEnabled = samsungTvPlusEnabled,
            samsungRegion = samsungTvPlusRegion,
            xiaomiEnabled = xiaomiTvPlusEnabled,
            xiaomiRegion = xiaomiRegion,
            tclEnabled = tclChannelEnabled,
            tclRegion = tclRegion,
            publicIptvEnabled = publicIptvEnabled,
            publicIptvCountry = publicIptvCountry,
            customPlaylistUrls = customPlaylistUrls
        )

    var excludedLanguages: Set<String>
        get() = prefs.getStringSet(KEY_EXCLUDED_LANGUAGES, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_EXCLUDED_LANGUAGES, value.toSet()).apply()

    var hiddenCategories: Set<String>
        get() = prefs.getStringSet(KEY_HIDDEN_CATEGORIES, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_HIDDEN_CATEGORIES, value.toSet()).apply()

    var categoryOrder: List<String>
        get() {
            val raw = prefs.getString(KEY_CATEGORY_ORDER, null) ?: return emptyList()
            return try {
                val arr = JSONArray(raw)
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i, "").trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
        set(value) {
            val arr = JSONArray()
            value.forEach { arr.put(it) }
            prefs.edit().putString(KEY_CATEGORY_ORDER, arr.toString()).apply()
        }

    var noLanguageFilterMode: Boolean
        get() = prefs.getBoolean(KEY_NO_LANGUAGE_FILTER, false)
        set(value) = prefs.edit().putBoolean(KEY_NO_LANGUAGE_FILTER, value).apply()

    var bannerTimeoutSeconds: Int
        get() = prefs.getInt(KEY_BANNER_TIMEOUT_SEC, 8)
        set(value) = prefs.edit().putInt(KEY_BANNER_TIMEOUT_SEC, value).apply()

    var hasCompletedSetup: Boolean
        get() = prefs.getBoolean(KEY_SETUP_COMPLETED, false)
        set(value) = prefs.edit().putBoolean(KEY_SETUP_COMPLETED, value).apply()

    var accentColorHex: String
        get() = prefs.getString(KEY_ACCENT_COLOR_HEX, "#0A84FF") ?: "#0A84FF"
        set(value) = prefs.edit().putString(KEY_ACCENT_COLOR_HEX, value).apply()

    var chameleonEnabled: Boolean
        get() = prefs.getBoolean(KEY_CHAMELEON_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_CHAMELEON_ENABLED, value).apply()

    var bgOpacityPercent: Int
        get() = prefs.getInt(KEY_BG_OPACITY_PCT, 85)
        set(value) = prefs.edit().putInt(KEY_BG_OPACITY_PCT, value).apply()

    var overlayBlurRadius: Int
        get() = prefs.getInt(KEY_OVERLAY_BLUR_RADIUS, 18)
        set(value) = prefs.edit().putInt(KEY_OVERLAY_BLUR_RADIUS, value).apply()

    var liquidGlassEnabled: Boolean
        get() = prefs.getBoolean(KEY_LIQUID_GLASS_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_LIQUID_GLASS_ENABLED, value).apply()

    var customThemeEnabled: Boolean
        get() = prefs.getBoolean(KEY_CUSTOM_THEME_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_CUSTOM_THEME_ENABLED, value).apply()

    fun effectiveAccentHex(): String =
        if (customThemeEnabled) accentColorHex else "#0A84FF"

    fun effectiveLiquidGlass(): Boolean =
        if (customThemeEnabled) liquidGlassEnabled else true

    fun effectiveOpacityPercent(): Int =
        if (customThemeEnabled) bgOpacityPercent else 85

    fun effectiveBlurRadius(): Int =
        if (customThemeEnabled) overlayBlurRadius else 18

    var sequentialChannelNumbers: Boolean
        get() = prefs.getBoolean(KEY_SEQUENTIAL_CHANNEL_NUMBERS, true)
        set(value) = prefs.edit().putBoolean(KEY_SEQUENTIAL_CHANNEL_NUMBERS, value).apply()

    var autoFailoverEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUTO_FAILOVER_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_FAILOVER_ENABLED, value).apply()

    var subtitlesEnabled: Boolean
        get() = prefs.getBoolean(KEY_SUBTITLES_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_SUBTITLES_ENABLED, value).apply()

    var defaultQualityHeight: Int
        get() = prefs.getInt(KEY_DEFAULT_QUALITY_HEIGHT, 0)
        set(value) = prefs.edit().putInt(KEY_DEFAULT_QUALITY_HEIGHT, value).apply()

    var preferredAudioLang: String
        get() = prefs.getString(KEY_PREFERRED_AUDIO_LANG, "") ?: ""
        set(value) = prefs.edit().putString(KEY_PREFERRED_AUDIO_LANG, value).apply()

    var bufferPreset: BufferPreset
        get() = BufferPreset.fromName(prefs.getString(KEY_BUFFER_PRESET, null))
        set(value) = prefs.edit().putString(KEY_BUFFER_PRESET, value.name).apply()

    var liveDelaySeconds: Int
        get() = prefs.getInt(KEY_LIVE_DELAY_SEC, 0)
        set(value) = prefs.edit().putInt(KEY_LIVE_DELAY_SEC, value).apply()

    var aspectMode: AspectMode
        get() = AspectMode.fromName(prefs.getString(KEY_ASPECT_MODE, null))
        set(value) = prefs.edit().putString(KEY_ASPECT_MODE, value.name).apply()

    var streamFormatPriority: StreamFormatPriority
        get() = StreamFormatPriority.fromName(prefs.getString(KEY_STREAM_FORMAT_PRIORITY, null))
        set(value) = prefs.edit().putString(KEY_STREAM_FORMAT_PRIORITY, value.name).apply()

    var favourites: Set<String>
        get() = prefs.getStringSet(KEY_FAVOURITES, emptySet())?.toSet() ?: emptySet()
        set(value) = prefs.edit().putStringSet(KEY_FAVOURITES, value.toSet()).apply()

    var recentlyViewed: List<String>
        get() {
            val raw = prefs.getString(KEY_RECENTLY_VIEWED, null) ?: return emptyList()
            return try {
                val arr = JSONArray(raw)
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i, "")
                        if (s.isNotEmpty()) add(s)
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
        set(value) {
            val arr = JSONArray()
            value.take(MAX_RECENT).forEach { arr.put(it) }
            prefs.edit().putString(KEY_RECENTLY_VIEWED, arr.toString()).apply()
        }

    var lastChannelNormalizedName: String?
        get() = prefs.getString(KEY_LAST_CHANNEL, null)
        set(value) = prefs.edit().putString(KEY_LAST_CHANNEL, value).apply()

    fun getPreferredSource(normalizedChannelName: String): String? {
        val raw = prefs.getString(KEY_PREFERRED_SOURCES, null) ?: return null
        return try {
            val obj = JSONObject(raw)
            obj.optString(normalizedChannelName, "").ifBlank { null }
        } catch (_: Exception) {
            null
        }
    }

    fun setPreferredSource(normalizedChannelName: String, provider: String) {
        if (provider.isBlank()) return
        val obj = try {
            val raw = prefs.getString(KEY_PREFERRED_SOURCES, null)
            if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
        if (provider.equals(DEFAULT_FIRST_PROVIDER, ignoreCase = true)) {
            if (obj.has(normalizedChannelName)) {
                obj.remove(normalizedChannelName)
                prefs.edit().putString(KEY_PREFERRED_SOURCES, obj.toString()).apply()
            }
        } else {
            obj.put(normalizedChannelName, provider)
            prefs.edit().putString(KEY_PREFERRED_SOURCES, obj.toString()).apply()
        }
    }

    fun getPreferredLinkUrl(normalizedChannelName: String): String? {
        val raw = prefs.getString(KEY_PREFERRED_LINKS, null) ?: return null
        return try {
            val obj = JSONObject(raw)
            obj.optString(normalizedChannelName, "").ifBlank { null }
        } catch (_: Exception) {
            null
        }
    }

    fun setPreferredLinkUrl(normalizedChannelName: String, url: String?) {
        val obj = try {
            val raw = prefs.getString(KEY_PREFERRED_LINKS, null)
            if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
        if (url.isNullOrBlank()) {
            if (obj.has(normalizedChannelName)) {
                obj.remove(normalizedChannelName)
                prefs.edit().putString(KEY_PREFERRED_LINKS, obj.toString()).apply()
            }
        } else {
            obj.put(normalizedChannelName, url)
            prefs.edit().putString(KEY_PREFERRED_LINKS, obj.toString()).apply()
        }
    }

    fun toggleFavourite(normalizedName: String): Boolean {
        val current = favourites.toMutableSet()
        val added = if (current.contains(normalizedName)) {
            current.remove(normalizedName)
            false
        } else {
            current.add(normalizedName)
            true
        }
        favourites = current
        return added
    }

    fun recordRecentlyViewed(normalizedName: String) {
        val list = recentlyViewed.toMutableList()
        list.remove(normalizedName)
        list.add(0, normalizedName)
        recentlyViewed = list.take(MAX_RECENT)
        lastChannelNormalizedName = normalizedName
    }

    fun resetManifestUrls() {
        manifestUrls = listOf(decodeDefaultManifestUrl())
    }

    companion object {
        private const val DEFAULT_MANIFEST_B64 =
            "aHR0cHM6Ly9jbmN2ZXJzZS5kcGRucy5vcmcvdS9wX2Y3YjhiZDk3MzUyenBwL21hbmlmZXN0Lmpzb24="
        const val DEFAULT_FIRST_PROVIDER = "JioTvPlus"

        fun decodeDefaultManifestUrl(): String =
            String(Base64.decode(DEFAULT_MANIFEST_B64, Base64.DEFAULT), Charsets.UTF_8).trim()

        fun resolveManifestInput(raw: String): String {
            val trimmed = raw.trim()
            return when (trimmed.lowercase()) {
                "cnc", "jio", "mega", "original", "default" -> decodeDefaultManifestUrl()
                else -> trimmed
            }
        }
        private const val PREFS_NAME = "cnctv_settings"
        private const val KEY_MANIFEST_URLS = "manifest_urls"
        private const val KEY_REFRESH_INTERVAL = "refresh_interval"
        private const val KEY_LAST_SYNC_MS = "last_sync_ms"
        private const val KEY_CATALOG_SCHEMA_VER = "catalog_schema_ver"
        private const val KEY_LAST_SYNCED_MANIFEST = "last_synced_manifest_key"
        private const val KEY_MANIFEST_HAS_LIVE_EVENTS = "manifest_has_live_events"
        private const val KEY_MAIN_MANIFEST_ENABLED = "main_manifest_enabled"
        private const val KEY_ZEE_ENABLED = "extra_zee_enabled"
        private const val KEY_SAMSUNG_ENABLED = "extra_samsung_enabled"
        private const val KEY_SAMSUNG_REGION = "extra_samsung_region"
        private const val KEY_XIAOMI_ENABLED = "extra_xiaomi_enabled"
        private const val KEY_XIAOMI_REGION = "extra_xiaomi_region"
        private const val KEY_TCL_ENABLED = "extra_tcl_enabled"
        private const val KEY_TCL_REGION = "extra_tcl_region"
        private const val KEY_PUBLIC_IPTV_ENABLED = "extra_public_iptv_enabled"
        private const val KEY_PUBLIC_IPTV_COUNTRY = "extra_public_iptv_country"
        private const val KEY_CUSTOM_PLAYLIST_URLS = "extra_custom_playlist_urls"
        private const val KEY_CUSTOM_PLAYLISTS_JSON = "extra_custom_playlists_json"
        private const val KEY_EXCLUDED_LANGUAGES = "excluded_languages"
        private const val KEY_HIDDEN_CATEGORIES = "hidden_categories"
        private const val KEY_CATEGORY_ORDER = "category_order"
        private const val KEY_NO_LANGUAGE_FILTER = "no_language_filter"
        private const val KEY_BANNER_TIMEOUT_SEC = "banner_timeout_sec"
        private const val KEY_SETUP_COMPLETED = "setup_completed"
        private const val KEY_ACCENT_COLOR_HEX = "accent_color_hex"
        private const val KEY_CHAMELEON_ENABLED = "chameleon_enabled"
        private const val KEY_BG_OPACITY_PCT = "bg_opacity_pct"
        private const val KEY_OVERLAY_BLUR_RADIUS = "overlay_blur_radius"
        private const val KEY_LIQUID_GLASS_ENABLED = "liquid_glass_enabled"
        private const val KEY_CUSTOM_THEME_ENABLED = "custom_theme_enabled"
        private const val KEY_SEQUENTIAL_CHANNEL_NUMBERS = "sequential_channel_numbers"
        private const val KEY_AUTO_FAILOVER_ENABLED = "auto_failover_enabled"
        private const val KEY_SUBTITLES_ENABLED = "subtitles_enabled"
        private const val KEY_DEFAULT_QUALITY_HEIGHT = "default_quality_height"
        private const val KEY_PREFERRED_AUDIO_LANG = "preferred_audio_lang"
        private const val KEY_BUFFER_PRESET = "buffer_preset"
        private const val KEY_LIVE_DELAY_SEC = "live_delay_sec"
        private const val KEY_ASPECT_MODE = "aspect_mode"
        private const val KEY_STREAM_FORMAT_PRIORITY = "stream_format_priority"
        private const val KEY_FAVOURITES = "favourites"
        private const val KEY_RECENTLY_VIEWED = "recently_viewed"
        private const val KEY_LAST_CHANNEL = "last_channel"
        private const val KEY_PREFERRED_SOURCES = "preferred_sources"
        private const val KEY_PREFERRED_LINKS = "preferred_links"
        private const val MAX_RECENT = 30
    }
}
