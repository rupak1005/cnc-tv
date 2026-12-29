package app.cnctv.ui.dialog

import android.app.ActivityManager
import android.app.AlertDialog
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.view.inputmethod.EditorInfo
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.cnctv.R
import app.cnctv.data.model.AspectMode
import app.cnctv.data.model.BufferPreset
import app.cnctv.data.model.RefreshInterval
import app.cnctv.data.model.StreamFormatPriority
import app.cnctv.data.prefs.SettingsStore
import app.cnctv.ui.AccentStyler
import app.cnctv.ui.adapter.SimplePillAdapter
import app.cnctv.ui.adapter.SimplePillItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsOverlay(
    private val context: Context,
    private val rootView: View,
    private val settings: SettingsStore,
    private val onRequestRefresh: () -> Unit,
    private val onManifestChanged: () -> Unit = onRequestRefresh,
    private val onPlaylistsChanged: () -> Unit = onRequestRefresh,
    private val onRefreshZeeTokens: () -> Unit = {},
    private val onFiltersChanged: () -> Unit,
    private val onPlaybackSettingsChanged: () -> Unit,
    private val onBufferSettingsChanged: () -> Unit,
    private val onAccentChanged: (Int) -> Unit,
    private val onOpacityChanged: (Int) -> Unit,
    private val onBlurChanged: (Int) -> Unit,
    private val onThemeStyleChanged: (Boolean) -> Unit = {},
    private val onSequentialNumbersChanged: (Boolean) -> Unit = {},
    private val onFailoverChanged: (Boolean) -> Unit = {},
    private val onToggleChameleon: () -> Unit,
    private val onOpenThemeSwitcher: () -> Unit = {},
    private val onToast: (String) -> Unit = {},
    private val onClearCache: () -> Unit,
    private val onClose: () -> Unit
) {

    interface Host {
        fun getAllDiscoveredLanguages(): List<String>
        fun getAllDiscoveredCategories(): List<String>
        fun getChannelCountSummary(): String
    }

    private enum class Page {
        ROOT,
        MANIFEST,
        EXTRA_PLAYLISTS,
        ZEE_REPO,
        ZEE_FEEDS,
        SAMSUNG_TV,
        SAMSUNG_REGION_PICKER,
        XIAOMI_TV,
        XIAOMI_REGION_PICKER,
        TCL_CHANNEL,
        TCL_REGION_PICKER,
        PUBLIC_IPTV,
        PUBLIC_IPTV_COUNTRY_PICKER,
        CUSTOM_PLAYLISTS,
        CUSTOM_PLAYLIST_DETAIL,
        DISPLAY,
        PLAYBACK,
        STREAM_PRIORITY,
        HIDDEN_LANGUAGES,
        CATEGORIES,
        PREFERRED_AUDIO,
        ACCENT_COLOR
    }

    private var host: Host? = null
    private var currentPage: Page = Page.ROOT
    private var selectedCustomPlaylistIdx: Int = -1
    private var movingCategory: String? = null
    private var movingEnteredAtMs: Long = 0L
    private var movingConfirmedAtMs: Long = 0L
    private var swallowKeyUpAfterLongPress: Boolean = false
    private var swallowKeyUpAfterConfirm: Boolean = false

    private val backBtn: ImageView = rootView.findViewById(R.id.settingsBackBtn)
    private val headerTitle: TextView = rootView.findViewById(R.id.settingsHeaderTitle)
    private val headerSubtitle: TextView = rootView.findViewById(R.id.settingsHeaderSubtitle)
    private val recycler: RecyclerView = rootView.findViewById(R.id.settingsRecyclerView)

    private val adapter = SimplePillAdapter(
        onItemClick = { item -> handleItemClick(item) },
        onItemFocused = {},
        onItemLongClick = { item -> handleItemLongClick(item) },
        onItemKey = { item, keyCode, event -> handleItemKey(item, keyCode, event) }
    )

    init {
        recycler.layoutManager = LinearLayoutManager(context)
        recycler.setHasFixedSize(true)
        recycler.setItemViewCacheSize(16)
        recycler.itemAnimator = null
        recycler.adapter = adapter
        backBtn.setOnClickListener { handleBack() }
    }

    fun attachHost(h: Host) {
        host = h
    }

    fun applyAccent(color: Int) {
        val glass = settings.effectiveLiquidGlass()
        adapter.setAccentColor(color)
        adapter.setLiquidGlass(glass)
        val r = 14f * context.resources.displayMetrics.density
        backBtn.background = AccentStyler.pillBackground(color, r, liquidGlass = glass)
    }

    fun applyTheme(liquidGlass: Boolean, opacityPercent: Int, accentColor: Int? = null) {
        adapter.setLiquidGlass(liquidGlass)
        // Keep full-screen Settings readable on both phone & TV even when user picks low panel opacity (e.g. 20%)
        rootView.background = AccentStyler.glassBackdropDrawable(opacityPercent.coerceAtLeast(92), liquidGlass, accentColor)
    }

    fun isVisible(): Boolean = rootView.visibility == View.VISIBLE

    fun show() {
        rootView.visibility = View.VISIBLE
        navigateTo(Page.ROOT)
    }

    fun hide() {
        movingCategory = null
        swallowKeyUpAfterLongPress = false
        swallowKeyUpAfterConfirm = false
        currentPage = Page.ROOT
        rootView.visibility = View.GONE
    }

    fun handleBack(): Boolean {
        if (!isVisible()) return false
        if (movingCategory != null) {
            val prevCat = movingCategory
            movingCategory = null
            swallowKeyUpAfterLongPress = false
            swallowKeyUpAfterConfirm = false
            renderPage(Page.CATEGORIES, resetFocus = false, focusItemId = prevCat?.let { "edit_cat:$it" })
            return true
        }
        when (currentPage) {
            Page.ROOT -> {
                hide()
                onClose()
            }
            Page.MANIFEST, Page.EXTRA_PLAYLISTS, Page.DISPLAY, Page.PLAYBACK -> navigateTo(Page.ROOT)
            Page.ZEE_REPO,
            Page.SAMSUNG_TV,
            Page.XIAOMI_TV,
            Page.TCL_CHANNEL,
            Page.PUBLIC_IPTV,
            Page.CUSTOM_PLAYLISTS -> navigateTo(Page.EXTRA_PLAYLISTS)
            Page.ZEE_FEEDS -> navigateTo(Page.ZEE_REPO)
            Page.SAMSUNG_REGION_PICKER -> navigateTo(Page.SAMSUNG_TV)
            Page.XIAOMI_REGION_PICKER -> navigateTo(Page.XIAOMI_TV)
            Page.TCL_REGION_PICKER -> navigateTo(Page.TCL_CHANNEL)
            Page.PUBLIC_IPTV_COUNTRY_PICKER -> navigateTo(Page.PUBLIC_IPTV)
            Page.CUSTOM_PLAYLIST_DETAIL -> navigateTo(Page.CUSTOM_PLAYLISTS)
            Page.HIDDEN_LANGUAGES, Page.CATEGORIES, Page.ACCENT_COLOR -> navigateTo(Page.DISPLAY)
            Page.PREFERRED_AUDIO, Page.STREAM_PRIORITY -> navigateTo(Page.PLAYBACK)
        }
        return true
    }

    fun refreshValuesIfVisible() {
        if (!isVisible()) return
        renderPage(currentPage, resetFocus = false)
    }

    private fun navigateTo(page: Page) {
        movingCategory = null
        swallowKeyUpAfterLongPress = false
        swallowKeyUpAfterConfirm = false
        currentPage = page
        renderPage(page, resetFocus = true)
    }

    private fun renderPage(page: Page, resetFocus: Boolean, focusItemId: String? = null) {
        val subtitle = when (page) {
            Page.ROOT -> "Customize sources, appearance, and playback"
            Page.MANIFEST -> "Primary addon manifest & sync schedule"
            Page.EXTRA_PLAYLISTS -> "Manage extra channel providers & custom M3U links"
            Page.ZEE_REPO -> "Community playlists with automatic token checks"
            Page.ZEE_FEEDS -> "Zee M3U, Sony M3U & fresh __hdnea__ token feeds"
            Page.SAMSUNG_TV -> "Free live channels and programme guide"
            Page.SAMSUNG_REGION_PICKER -> "Choose Samsung TV+ regional channel lineup"
            Page.XIAOMI_TV -> "FAST · Free ad-supported live channels"
            Page.XIAOMI_REGION_PICKER -> "Filter Xiaomi TV+ channels by region"
            Page.TCL_CHANNEL -> "FAST · Free ad-supported live channels"
            Page.TCL_REGION_PICKER -> "Filter TCL Channel lineup by region"
            Page.PUBLIC_IPTV -> "Free-to-air community IPTV channels"
            Page.PUBLIC_IPTV_COUNTRY_PICKER -> "Choose iptv-org country or global index"
            Page.CUSTOM_PLAYLISTS -> "Manage M3U and M3U8 IPTV links"
            Page.CUSTOM_PLAYLIST_DETAIL -> "Edit, refresh, or remove this playlist"
            Page.DISPLAY -> "Guide filters, theme style, and layout"
            Page.PLAYBACK -> "Control video quality, audio, and buffering"
            Page.STREAM_PRIORITY -> "Choose preferred stream format order"
            else -> ""
        }
        headerSubtitle.text = subtitle
        headerSubtitle.visibility = if (subtitle.isNotBlank()) View.VISIBLE else View.GONE

        val items: List<SimplePillItem> = when (page) {
            Page.ROOT -> {
                headerTitle.text = "Settings"
                val summary = host?.getChannelCountSummary() ?: ""
                listOf(
                    SimplePillItem(
                        "group_manifest",
                        "Manifest Settings",
                        if (settings.mainManifestEnabled) "On" else "Off",
                        "Manage addon manifest URLs, enable/disable the main manifest, auto-sync schedule, and cached data.\n\n$summary"
                    ),
                    SimplePillItem(
                        "open_extra_playlists",
                        "Extra Playlists & Providers",
                        "${enabledPlaylistCount()} active",
                        "Open dedicated settings pages for Zee Repository, Samsung TV+, Xiaomi TV+, TCL Channel, Public IPTV, and Custom M3U Playlists."
                    ),
                    SimplePillItem(
                        "group_display",
                        "Display & Navigation",
                        "",
                        "Configure hidden languages, skip language selection, channel banner timeout, accent color, Liquid Glass theme, and blur."
                    ),
                    SimplePillItem(
                        "group_playback",
                        "Playback & Streaming",
                        "",
                        "Control video quality, stream format priority, audio, and buffering."
                    ),
                    SimplePillItem(
                        "app_version",
                        "Version",
                        "v${currentVersionName()}",
                        "Installed app version: v${currentVersionName()} (${currentVersionCode()})."
                    )
                )
            }
            Page.MANIFEST -> {
                headerTitle.text = "Manifest Settings"
                val lastSync = if (settings.lastSyncMs > 0L) {
                    SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(settings.lastSyncMs))
                } else "Never"
                val summary = host?.getChannelCountSummary() ?: ""
                listOf(
                    SimplePillItem(
                        "toggle_main_manifest",
                        "Main Manifest",
                        if (settings.mainManifestEnabled) "ON" else "OFF",
                        "Turn the primary Stremio addon manifest ON or OFF. When OFF, the app loads only your enabled Extra Playlists / Custom M3U URLs."
                    ),
                    SimplePillItem(
                        "manifest_urls",
                        "Addon Manifest URLs",
                        "${settings.manifestUrls.size} configured",
                        "Edit or paste Stremio addon manifest.json URL(s), one per line.\n\nActive:\n${settings.manifestUrls.joinToString("\n")}"
                    ),
                    SimplePillItem(
                        "open_extra_playlists",
                        "Extra Playlists & FAST",
                        "${enabledPlaylistCount()} active",
                        "Enable or configure ZeeRepo (Zee + Sony), Samsung TV+, Xiaomi TV+, TCL Channel, Public IPTV (iptv-org), and custom M3U playlists."
                    ),
                    SimplePillItem(
                        "refresh_interval",
                        "Auto-Sync Interval",
                        settings.refreshInterval.label,
                        "How often cached catalogs update automatically:\n• Auto (6h)\n• Daily\n• Weekly\n• Manual Only"
                    ),
                    SimplePillItem(
                        "refresh_now",
                        "Sync Catalogs Now",
                        lastSync,
                        "Immediately fetch the latest channels from your manifest URLs.\n\nLast synced: $lastSync\n$summary"
                    ),
                    SimplePillItem(
                        "clear_cache",
                        "Clear Cached Data",
                        "",
                        "Removes cached channel lists and thumbnail bitmaps from storage."
                    )
                )
            }
            Page.EXTRA_PLAYLISTS -> {
                headerTitle.text = "Extra Playlists"
                listOf(
                    SimplePillItem(
                        "open_zee_repo",
                        "Zee Repository",
                        if (settings.zeePlaylistEnabled) "Enabled" else "Disabled",
                        "Community Zee and Sony playlists with automatic __hdnea__ token refresh from cookie2.json / cookie.json."
                    ),
                    SimplePillItem(
                        "open_samsung_tv",
                        "Samsung TV+",
                        if (settings.samsungTvPlusEnabled) "Enabled" else "Disabled",
                        "Free live channels via i.mjh.nz (with GitHub mirror) and 15-min cached jmp2.uk redirect resolution."
                    ),
                    SimplePillItem(
                        "open_xiaomi_tv",
                        "Xiaomi TV+ (FAST)",
                        if (settings.xiaomiTvPlusEnabled) "Enabled" else "Disabled",
                        "Public Xiaomi FAST playlist (apsattv.com/xiaomi.m3u) with automatic URL macro replacement."
                    ),
                    SimplePillItem(
                        "open_tcl_channel",
                        "TCL Channel (FAST)",
                        if (settings.tclChannelEnabled) "Enabled" else "Disabled",
                        "Public TCL FAST playlist (apsattv.com/tclplus.m3u) with automatic URL macro replacement."
                    ),
                    SimplePillItem(
                        "open_public_iptv",
                        "Public IPTV (iptv-org)",
                        if (settings.publicIptvEnabled) "Enabled" else "Disabled",
                        "Free-to-air community IPTV playlists from iptv-org (global capped at 3,000 channels)."
                    ),
                    SimplePillItem(
                        "open_custom_playlists",
                        "Custom Playlists (M3U)",
                        if (settings.customPlaylists.isNotEmpty()) {
                            "Enabled (${settings.customPlaylists.size}/10)"
                        } else {
                            "Disabled"
                        },
                        "Add up to 10 HTTP/HTTPS M3U or M3U8 IPTV playlist URLs (max 2,500 channels each)."
                    )
                )
            }
            Page.ZEE_REPO -> {
                headerTitle.text = "Zee Repository"
                listOf(
                    SimplePillItem(
                        "toggle_zee",
                        "Enable Zee Repository",
                        if (settings.zeePlaylistEnabled) "On" else "Off",
                        "Try fresh community Zee and Sony streams automatically. Expired or offline endpoints are skipped instantly."
                    ),
                    SimplePillItem(
                        "open_zee_feeds",
                        "Feed & Token Sources",
                        "4 feeds",
                        "Inspect zee.m3u, sony.m3u, cookie2.json, and cookie.json endpoints used for automatic __hdnea__ token updates."
                    ),
                    SimplePillItem(
                        "refresh_zee_tokens",
                        "Refresh Tokens & Playlists",
                        "",
                        "Immediately re-fetch fresh __hdnea__ tokens from cookie2.json & cookie.json and re-sync Zee playlists."
                    )
                )
            }
            Page.ZEE_FEEDS -> {
                headerTitle.text = "Zee Feeds & Tokens"
                listOf(
                    SimplePillItem(
                        "zee_info_m3u",
                        "Zee Playlist (zee.m3u)",
                        "Active",
                        app.cnctv.data.playlist.ZeeRepository.ZEE_M3U_URL
                    ),
                    SimplePillItem(
                        "zee_info_sony",
                        "Sony Playlist (sony.m3u)",
                        "Active",
                        app.cnctv.data.playlist.ZeeRepository.SONY_M3U_URL
                    ),
                    SimplePillItem(
                        "zee_info_cookie2",
                        "Primary Token Feed",
                        "cookie2.json",
                        app.cnctv.data.playlist.ZeeRepository.COOKIE2_JSON_URL
                    ),
                    SimplePillItem(
                        "zee_info_cookie1",
                        "Fallback Token Feed",
                        "cookie.json",
                        app.cnctv.data.playlist.ZeeRepository.COOKIE_JSON_URL
                    ),
                    SimplePillItem(
                        "refresh_zee_tokens",
                        "Refresh Tokens Now",
                        "",
                        "Clears the 10-minute token cache and fetches fresh __hdnea__ tokens immediately."
                    )
                )
            }
            Page.SAMSUNG_TV -> {
                headerTitle.text = "Samsung TV+"
                listOf(
                    SimplePillItem(
                        "toggle_samsung",
                        "Enable Samsung TV+",
                        if (settings.samsungTvPlusEnabled) "On" else "Off",
                        "Adds free Samsung TV+ channels via i.mjh.nz (with GitHub mirror). No account required."
                    ),
                    SimplePillItem(
                        "open_samsung_regions",
                        "Region",
                        regionDisplayName(settings.samsungTvPlusRegion),
                        "Select Samsung TV+ country lineup. Changing region automatically re-syncs your channel guide."
                    ),
                    SimplePillItem(
                        "refresh_now_playlists",
                        "Refresh Samsung Lineup",
                        "",
                        "Immediately re-fetch Samsung TV+ channels and merge matching streams."
                    )
                )
            }
            Page.SAMSUNG_REGION_PICKER -> {
                headerTitle.text = "Samsung TV+ Region"
                SAMSUNG_REGIONS.map { code ->
                    val label = regionDisplayName(code)
                    SimplePillItem(
                        "pick_samsung_region:$code",
                        label,
                        if (settings.samsungTvPlusRegion.equals(code, ignoreCase = true)) "Selected" else "",
                        "Load Samsung TV+ channels for $label and immediately re-sync your guide."
                    )
                }
            }
            Page.XIAOMI_TV -> {
                headerTitle.text = "Xiaomi TV+ (FAST)"
                listOf(
                    SimplePillItem(
                        "toggle_xiaomi",
                        "Enable Xiaomi TV+",
                        if (settings.xiaomiTvPlusEnabled) "On" else "Off",
                        "Loads live FAST channels from apsattv.com/xiaomi.m3u with automatic URL macro replacement. Matching channels merge automatically."
                    ),
                    SimplePillItem(
                        "open_xiaomi_regions",
                        "Region Filter",
                        fastRegionDisplayName(settings.xiaomiRegion),
                        "Open region picker to filter Xiaomi TV+ channels."
                    ),
                    SimplePillItem(
                        "refresh_now_playlists",
                        "Refresh Xiaomi Lineup",
                        "",
                        "Immediately re-fetch Xiaomi TV+ channels."
                    )
                )
            }
            Page.XIAOMI_REGION_PICKER -> {
                headerTitle.text = "Xiaomi Region Filter"
                FAST_REGIONS.map { code ->
                    val label = fastRegionDisplayName(code)
                    SimplePillItem(
                        "pick_xiaomi_region:$code",
                        label,
                        if (settings.xiaomiRegion.equals(code, ignoreCase = true)) "Selected" else "",
                        "Filter Xiaomi TV+ lineup to $label and re-sync immediately."
                    )
                }
            }
            Page.TCL_CHANNEL -> {
                headerTitle.text = "TCL Channel (FAST)"
                listOf(
                    SimplePillItem(
                        "toggle_tcl",
                        "Enable TCL Channel",
                        if (settings.tclChannelEnabled) "On" else "Off",
                        "Loads live FAST channels from apsattv.com/tclplus.m3u with automatic URL macro replacement. Matching channels merge automatically."
                    ),
                    SimplePillItem(
                        "open_tcl_regions",
                        "Region Filter",
                        fastRegionDisplayName(settings.tclRegion),
                        "Open region picker to filter TCL Channel lineup."
                    ),
                    SimplePillItem(
                        "refresh_now_playlists",
                        "Refresh TCL Lineup",
                        "",
                        "Immediately re-fetch TCL Channel lineup."
                    )
                )
            }
            Page.TCL_REGION_PICKER -> {
                headerTitle.text = "TCL Region Filter"
                FAST_REGIONS.map { code ->
                    val label = fastRegionDisplayName(code)
                    SimplePillItem(
                        "pick_tcl_region:$code",
                        label,
                        if (settings.tclRegion.equals(code, ignoreCase = true)) "Selected" else "",
                        "Filter TCL Channel lineup to $label and re-sync immediately."
                    )
                }
            }
            Page.PUBLIC_IPTV -> {
                headerTitle.text = "Public IPTV (iptv-org)"
                listOf(
                    SimplePillItem(
                        "toggle_public_iptv",
                        "Enable Public IPTV",
                        if (settings.publicIptvEnabled) "On" else "Off",
                        "Loads free-to-air community channels from iptv-org (capped at 3,000 channels)."
                    ),
                    SimplePillItem(
                        "open_public_iptv_countries",
                        "Country",
                        regionDisplayName(settings.publicIptvCountry),
                        "Open country picker for iptv-org playlists or All Regions for global index."
                    ),
                    SimplePillItem(
                        "refresh_now_playlists",
                        "Refresh Public IPTV",
                        "",
                        "Immediately re-fetch Public IPTV channels."
                    )
                )
            }
            Page.PUBLIC_IPTV_COUNTRY_PICKER -> {
                headerTitle.text = "Public IPTV Country"
                IPTV_COUNTRIES.map { code ->
                    val label = regionDisplayName(code)
                    SimplePillItem(
                        "pick_iptv_country:$code",
                        label,
                        if (settings.publicIptvCountry.equals(code, ignoreCase = true)) "Selected" else "",
                        "Load iptv-org free-to-air channels for $label and re-sync immediately."
                    )
                }
            }
            Page.CUSTOM_PLAYLISTS -> {
                headerTitle.text = "Custom Playlists"
                val saved = settings.customPlaylists
                val max = app.cnctv.data.playlist.CustomPlaylistValidator.MAX_PLAYLISTS
                val atMax = saved.size >= max
                buildList {
                    if (atMax) {
                        add(
                            SimplePillItem(
                                id = "custom_max_reached",
                                title = "Add Playlist URL",
                                value = "${saved.size}/$max",
                                detailHint = app.cnctv.data.playlist.CustomPlaylistValidator.MAX_REACHED_MESSAGE,
                                subtitle = app.cnctv.data.playlist.CustomPlaylistValidator.MAX_REACHED_MESSAGE,
                                enabled = false
                            )
                        )
                    } else {
                        add(
                            SimplePillItem(
                                id = "edit_custom_playlists",
                                title = "Add Playlist URL",
                                value = "${saved.size}/$max",
                                detailHint = "Add a named HTTP/HTTPS M3U or M3U8 playlist link (up to $max playlists)."
                            )
                        )
                    }
                    saved.forEachIndexed { idx, entry ->
                        add(
                            SimplePillItem(
                                id = "open_custom_detail:$idx",
                                title = entry.name,
                                value = "Manage",
                                detailHint = "Press OK to edit, refresh, or delete ${entry.name}\n\n${entry.url}",
                                subtitle = entry.url
                            )
                        )
                    }
                    if (saved.isNotEmpty()) {
                        add(
                            SimplePillItem(
                                id = "refresh_now_playlists",
                                title = "Refresh Custom Playlists",
                                value = "",
                                detailHint = "Immediately re-fetch all saved custom M3U/M3U8 playlists."
                            )
                        )
                    }
                }
            }
            Page.CUSTOM_PLAYLIST_DETAIL -> {
                val entry = settings.customPlaylists.getOrNull(selectedCustomPlaylistIdx)
                headerTitle.text = entry?.name ?: "Manage Playlist"
                val url = entry?.url.orEmpty()
                headerSubtitle.text = url
                headerSubtitle.visibility = if (url.isNotBlank()) View.VISIBLE else View.GONE
                listOf(
                    SimplePillItem(
                        "custom_detail_edit",
                        "Edit Playlist",
                        "",
                        "Update the name or URL for this playlist and re-sync:\n\n$url"
                    ),
                    SimplePillItem(
                        "refresh_now_playlists",
                        "Refresh Playlist",
                        "",
                        "Re-fetch all saved custom playlists now."
                    ),
                    SimplePillItem(
                        "custom_detail_remove",
                        "Delete Playlist",
                        "",
                        "Delete this playlist and remove its channels from your guide:\n\n$url"
                    )
                )
            }
            Page.DISPLAY -> {
                headerTitle.text = "Display & Navigation"
                val hiddenCount = settings.excludedLanguages.size
                val timeoutLabel = if (settings.bannerTimeoutSeconds == 0) "Never" else "${settings.bannerTimeoutSeconds}s"
                listOf(
                    SimplePillItem(
                        "open_hidden_langs",
                        "Hidden Languages",
                        if (hiddenCount == 0) "None" else "$hiddenCount hidden",
                        "Hide unwanted languages from the Select Language screen and category lists."
                    ),
                    SimplePillItem(
                        "open_categories",
                        "Manage Categories",
                        if (settings.hiddenCategories.isEmpty()) "All visible" else "${settings.hiddenCategories.size} hidden",
                        "Hide unwanted categories or move categories up and down in TV Guide."
                    ),
                    SimplePillItem(
                        "skip_lang_selection",
                        "Skip Language Selection",
                        if (settings.noLanguageFilterMode) "ON" else "OFF",
                        "When ON, clicking a Category opens a combined channel list of all visible languages directly (works with Hidden Languages)."
                    ),
                    SimplePillItem(
                        "banner_timeout",
                        "Channel Banner Timeout",
                        timeoutLabel,
                        "How long the bottom channel popup stays visible before auto-hiding (3s, 5s, 8s, 10s, 15s, or Never)."
                    ),
                    SimplePillItem(
                        "sequential_numbers",
                        "Sequential Channel Numbers",
                        if (settings.sequentialChannelNumbers) "Enabled" else "Disabled",
                        "When Enabled, channels are numbered continuously 1, 2, 3, 4, 5… with no number gaps."
                    ),
                    SimplePillItem(
                        "open_theme_switcher",
                        "Custom Theme Switcher",
                        if (!settings.customThemeEnabled) {
                            "Off (Default)"
                        } else {
                            app.cnctv.ui.ThemePresets.matchingPreset(
                                app.cnctv.ui.ThemeDraft(
                                    settings.accentColorHex,
                                    settings.liquidGlassEnabled,
                                    settings.bgOpacityPercent,
                                    settings.overlayBlurRadius
                                )
                            )?.name ?: "Custom"
                        },
                        "Open the dedicated Appearance Studio with ON/OFF switch, live preview, curated themes, custom hex colors, surface finish, opacity, and blur."
                    ),
                    SimplePillItem(
                        "chameleon",
                        "Launcher Identity",
                        if (settings.chameleonEnabled) "Live TV" else "cnc tv (Default)",
                        "Switch the app launcher name and icon between 'cnc tv' and 'Live TV'."
                    )
                )
            }
            Page.PLAYBACK -> {
                headerTitle.text = "Playback & Streaming"
                val qLabel = when (settings.defaultQualityHeight) {
                    0 -> "Auto"
                    2160 -> "4K (2160p)"
                    else -> "${settings.defaultQualityHeight}p"
                }
                val audioLabel = settings.preferredAudioLang.ifBlank { "Follow Category" }
                val delayLabel = if (settings.liveDelaySeconds == 0) "Live Edge (0s)" else "${settings.liveDelaySeconds}s Behind"
                listOf(
                    SimplePillItem(
                        "default_quality",
                        "Video Quality",
                        qLabel,
                        "Maximum resolution for playback (Auto, 4K, 1080p, 720p, 480p, 360p, 240p)."
                    ),
                    SimplePillItem(
                        "open_stream_priority",
                        "Stream Format Priority",
                        settings.streamFormatPriority.label,
                        "Choose whether to start with Fast Start (HLS First), Best Quality (DASH First), or Auto (Fastest Healthy)."
                    ),
                    SimplePillItem(
                        "aspect_mode",
                        "Aspect Ratio",
                        settings.aspectMode.label,
                        "Choose how video scales on your screen: Fit Screen, Fill / Crop, Stretch, 16:9, or 4:3."
                    ),
                    SimplePillItem(
                        "open_preferred_audio",
                        "Preferred Audio Language",
                        audioLabel,
                        "Choose your default audio language for multi-audio channels."
                    ),
                    SimplePillItem(
                        "buffer_preset",
                        "Stream Buffer Cache",
                        settings.bufferPreset.label,
                        "Higher buffer caches more video ahead to prevent stuttering on slow connections (uses slightly more RAM)."
                    ),
                    SimplePillItem(
                        "live_delay",
                        "Live Playback Delay",
                        delayLabel,
                        "Stay behind the live edge (e.g., 10s Behind) so upcoming video segments are already cached for smoother playback."
                    ),
                    SimplePillItem(
                        "auto_failover",
                        "Auto Server Failover",
                        if (settings.autoFailoverEnabled) "ON" else "OFF",
                        "Automatically switch to a healthy backup server or stream format (MPD/HLS/Bridge) on error, timeout, or buffering stall."
                    )
                )
            }
            Page.STREAM_PRIORITY -> {
                headerTitle.text = "Stream Format Priority"
                val current = settings.streamFormatPriority
                StreamFormatPriority.entries.map { mode ->
                    SimplePillItem(
                        "pick_stream_priority:${mode.name}",
                        mode.label,
                        if (mode == current) "Selected" else "",
                        ""
                    )
                }
            }
            Page.HIDDEN_LANGUAGES -> {
                headerTitle.text = "Hidden Languages"
                val allLangs = allLanguagesList()
                val hidden = settings.excludedLanguages
                allLangs.map { lang ->
                    val enabled = lang !in hidden
                    SimplePillItem(
                        id = "hide_lang:$lang",
                        title = lang,
                        value = "",
                        detailHint = "Ticked = visible in TV Guide & categories. Press OK to toggle $lang.",
                        checked = enabled
                    )
                }
            }
            Page.CATEGORIES -> {
                headerTitle.text = "Manage Categories"
                val cats = orderedCategoriesList()
                val hidden = settings.hiddenCategories
                val list = cats.map { cat ->
                    val visible = cat !in hidden
                    val isMoving = movingCategory == cat
                    SimplePillItem(
                        id = "edit_cat:$cat",
                        title = cat,
                        value = if (isMoving) "↕ MOVING" else "",
                        detailHint = if (isMoving) {
                            "Moving $cat — Press ▲ / ▼ to reorder, OK to confirm."
                        } else {
                            "OK: Show / Hide $cat\nLong-press OK: Move up or down (▲ / ▼, then OK to confirm)."
                        },
                        checked = visible
                    )
                }
                list + SimplePillItem(
                    "reset_cats",
                    "Reset Category Order & Visibility",
                    "",
                    "Restore default category order and enable all categories."
                )
            }
            Page.PREFERRED_AUDIO -> {
                headerTitle.text = "Preferred Audio Language"
                val current = settings.preferredAudioLang
                val choices = listOf("" to "Follow Category Language") + allLanguagesList().map { it to it }
                choices.map { (code, label) ->
                    SimplePillItem(
                        "pref_audio:$code",
                        label,
                        if (current == code) "Selected" else "",
                        "Set '$label' as the default audio track when tuning multi-language channels."
                    )
                }
            }
            Page.ACCENT_COLOR -> {
                headerTitle.text = "Accent Color"
                AccentStyler.PRESETS.map { preset ->
                    val selected = settings.accentColorHex.equals(preset.hex, ignoreCase = true)
                    SimplePillItem(
                        "accent:${preset.hex}",
                        preset.name,
                        if (selected) "Active" else preset.hex,
                        "Apply ${preset.name} (${preset.hex}) across all focus pills and highlights."
                    )
                }
            }
        }

        val itemsUnchangedOrder = currentPage == page
        val previousFocusedPos = if (!resetFocus && focusItemId == null) {
            recycler.focusedChild?.let { recycler.getChildAdapterPosition(it) } ?: -1
        } else -1

        adapter.submitList(items)
        val activeMoving = movingCategory
        val movingPos = if (activeMoving != null && page == Page.CATEGORIES) {
            items.indexOfFirst { it.id == "edit_cat:$activeMoving" }
        } else -1

        if (resetFocus) {
            recycler.scrollToPosition(0)
            recycler.post {
                recycler.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
            }
        } else if (focusItemId != null || movingPos >= 0 || (itemsUnchangedOrder && recycler.focusedChild == null)) {
            val targetPos = when {
                movingPos >= 0 -> movingPos
                focusItemId != null -> items.indexOfFirst { it.id == focusItemId }
                previousFocusedPos in items.indices -> previousFocusedPos
                else -> -1
            }
            if (targetPos >= 0) {
                recycler.post {
                    val vh = recycler.findViewHolderForAdapterPosition(targetPos)
                    if (vh != null) {
                        if (!vh.itemView.hasFocus()) vh.itemView.requestFocus()
                    } else {
                        (recycler.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(targetPos, 80)
                        recycler.post {
                            recycler.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                        }
                    }
                }
            }
        }
    }

    private fun handleItemClick(item: SimplePillItem) {
        when {
            item.id == "group_manifest" -> navigateTo(Page.MANIFEST)
            item.id == "group_display" -> navigateTo(Page.DISPLAY)
            item.id == "group_playback" -> navigateTo(Page.PLAYBACK)
            item.id == "open_stream_priority" -> navigateTo(Page.STREAM_PRIORITY)
            item.id.startsWith("pick_stream_priority:") -> {
                val name = item.id.removePrefix("pick_stream_priority:")
                settings.streamFormatPriority = StreamFormatPriority.fromName(name)
                onPlaybackSettingsChanged()
                navigateTo(Page.PLAYBACK)
            }
            item.id == "app_version" -> Unit
            item.id == "toggle_main_manifest" -> {
                settings.mainManifestEnabled = !settings.mainManifestEnabled
                renderPage(Page.MANIFEST, resetFocus = false)
                onManifestChanged()
            }
            item.id == "manifest_urls" -> showManifestEditorDialog()
            item.id == "open_extra_playlists" -> navigateTo(Page.EXTRA_PLAYLISTS)
            item.id == "open_zee_repo" -> navigateTo(Page.ZEE_REPO)
            item.id == "open_zee_feeds" -> navigateTo(Page.ZEE_FEEDS)
            item.id == "open_samsung_tv" -> navigateTo(Page.SAMSUNG_TV)
            item.id == "open_samsung_regions" -> navigateTo(Page.SAMSUNG_REGION_PICKER)
            item.id == "open_xiaomi_tv" -> navigateTo(Page.XIAOMI_TV)
            item.id == "open_xiaomi_regions" -> navigateTo(Page.XIAOMI_REGION_PICKER)
            item.id == "open_tcl_channel" -> navigateTo(Page.TCL_CHANNEL)
            item.id == "open_tcl_regions" -> navigateTo(Page.TCL_REGION_PICKER)
            item.id == "open_public_iptv" -> navigateTo(Page.PUBLIC_IPTV)
            item.id == "open_public_iptv_countries" -> navigateTo(Page.PUBLIC_IPTV_COUNTRY_PICKER)
            item.id == "open_custom_playlists" -> navigateTo(Page.CUSTOM_PLAYLISTS)
            item.id.startsWith("pick_samsung_region:") -> {
                settings.samsungTvPlusRegion = item.id.removePrefix("pick_samsung_region:")
                navigateTo(Page.SAMSUNG_TV)
                onPlaylistsChanged()
            }
            item.id.startsWith("pick_xiaomi_region:") -> {
                settings.xiaomiRegion = item.id.removePrefix("pick_xiaomi_region:")
                navigateTo(Page.XIAOMI_TV)
                onPlaylistsChanged()
            }
            item.id.startsWith("pick_tcl_region:") -> {
                settings.tclRegion = item.id.removePrefix("pick_tcl_region:")
                navigateTo(Page.TCL_CHANNEL)
                onPlaylistsChanged()
            }
            item.id.startsWith("pick_iptv_country:") -> {
                settings.publicIptvCountry = item.id.removePrefix("pick_iptv_country:")
                navigateTo(Page.PUBLIC_IPTV)
                onPlaylistsChanged()
            }
            item.id.startsWith("open_custom_detail:") -> {
                val idx = item.id.removePrefix("open_custom_detail:").toIntOrNull()
                if (idx != null && idx in settings.customPlaylists.indices) {
                    selectedCustomPlaylistIdx = idx
                    navigateTo(Page.CUSTOM_PLAYLIST_DETAIL)
                }
            }
            item.id == "custom_max_reached" -> {
                onToast(app.cnctv.data.playlist.CustomPlaylistValidator.MAX_REACHED_MESSAGE)
            }
            item.id == "custom_detail_edit" -> {
                if (selectedCustomPlaylistIdx in settings.customPlaylists.indices) {
                    showCustomPlaylistEntryDialog(editingIndex = selectedCustomPlaylistIdx)
                }
            }
            item.id == "custom_detail_remove" -> {
                showDeleteCustomPlaylistConfirm(selectedCustomPlaylistIdx)
            }
            item.id == "refresh_zee_tokens" -> onRefreshZeeTokens()
            item.id == "toggle_zee" -> {
                settings.zeePlaylistEnabled = !settings.zeePlaylistEnabled
                renderPage(Page.ZEE_REPO, resetFocus = false)
                onPlaylistsChanged()
            }
            item.id == "toggle_samsung" -> {
                settings.samsungTvPlusEnabled = !settings.samsungTvPlusEnabled
                renderPage(Page.SAMSUNG_TV, resetFocus = false)
                onPlaylistsChanged()
            }
            item.id == "samsung_region" -> {
                val idx = SAMSUNG_REGIONS.indexOf(settings.samsungTvPlusRegion.lowercase()).coerceAtLeast(0)
                settings.samsungTvPlusRegion = SAMSUNG_REGIONS[(idx + 1) % SAMSUNG_REGIONS.size]
                renderPage(Page.SAMSUNG_TV, resetFocus = false)
                onPlaylistsChanged()
            }
            item.id == "toggle_xiaomi" -> {
                settings.xiaomiTvPlusEnabled = !settings.xiaomiTvPlusEnabled
                renderPage(Page.XIAOMI_TV, resetFocus = false)
                onPlaylistsChanged()
            }
            item.id == "xiaomi_region" -> {
                val idx = FAST_REGIONS.indexOf(settings.xiaomiRegion.lowercase()).coerceAtLeast(0)
                settings.xiaomiRegion = FAST_REGIONS[(idx + 1) % FAST_REGIONS.size]
                renderPage(Page.XIAOMI_TV, resetFocus = false)
                onPlaylistsChanged()
            }
            item.id == "toggle_tcl" -> {
                settings.tclChannelEnabled = !settings.tclChannelEnabled
                renderPage(Page.TCL_CHANNEL, resetFocus = false)
                onPlaylistsChanged()
            }
            item.id == "tcl_region" -> {
                val idx = FAST_REGIONS.indexOf(settings.tclRegion.lowercase()).coerceAtLeast(0)
                settings.tclRegion = FAST_REGIONS[(idx + 1) % FAST_REGIONS.size]
                renderPage(Page.TCL_CHANNEL, resetFocus = false)
                onPlaylistsChanged()
            }
            item.id == "toggle_public_iptv" -> {
                settings.publicIptvEnabled = !settings.publicIptvEnabled
                renderPage(Page.PUBLIC_IPTV, resetFocus = false)
                onPlaylistsChanged()
            }
            item.id == "public_iptv_country" -> {
                val idx = IPTV_COUNTRIES.indexOf(settings.publicIptvCountry.lowercase()).coerceAtLeast(0)
                settings.publicIptvCountry = IPTV_COUNTRIES[(idx + 1) % IPTV_COUNTRIES.size]
                renderPage(Page.PUBLIC_IPTV, resetFocus = false)
                onPlaylistsChanged()
            }
            item.id == "edit_custom_playlists" -> {
                if (settings.customPlaylists.size >= app.cnctv.data.playlist.CustomPlaylistValidator.MAX_PLAYLISTS) {
                    onToast(app.cnctv.data.playlist.CustomPlaylistValidator.MAX_REACHED_MESSAGE)
                } else {
                    showCustomPlaylistEntryDialog(editingIndex = null)
                }
            }
            item.id.startsWith("remove_custom:") -> {
                val idx = item.id.removePrefix("remove_custom:").toIntOrNull()
                if (idx != null && idx in settings.customPlaylists.indices) {
                    showDeleteCustomPlaylistConfirm(idx)
                }
            }
            item.id == "refresh_now_playlists" -> onPlaylistsChanged()
            item.id == "refresh_interval" -> {
                val values = RefreshInterval.entries
                settings.refreshInterval = values[(values.indexOf(settings.refreshInterval) + 1) % values.size]
                renderPage(Page.MANIFEST, resetFocus = false)
            }
            item.id == "refresh_now" -> onRequestRefresh()
            item.id == "clear_cache" -> {
                onClearCache()
                renderPage(Page.MANIFEST, resetFocus = false)
            }
            item.id == "open_hidden_langs" -> navigateTo(Page.HIDDEN_LANGUAGES)
            item.id == "open_categories" -> navigateTo(Page.CATEGORIES)
            item.id == "skip_lang_selection" -> {
                settings.noLanguageFilterMode = !settings.noLanguageFilterMode
                renderPage(Page.DISPLAY, resetFocus = false)
                onFiltersChanged()
            }
            item.id == "banner_timeout" -> {
                val idx = TIMEOUT_STEPS.indexOf(settings.bannerTimeoutSeconds)
                settings.bannerTimeoutSeconds = TIMEOUT_STEPS[(idx + 1) % TIMEOUT_STEPS.size]
                renderPage(Page.DISPLAY, resetFocus = false)
            }
            item.id == "sequential_numbers" -> {
                val next = !settings.sequentialChannelNumbers
                settings.sequentialChannelNumbers = next
                onSequentialNumbersChanged(next)
                renderPage(Page.DISPLAY, resetFocus = false)
            }
            item.id == "open_theme_switcher" -> {
                hide()
                onOpenThemeSwitcher()
            }
            item.id == "open_accent" -> navigateTo(Page.ACCENT_COLOR)
            item.id == "theme_style" -> {
                settings.customThemeEnabled = true
                val next = !settings.liquidGlassEnabled
                settings.liquidGlassEnabled = next
                onThemeStyleChanged(next)
                renderPage(Page.DISPLAY, resetFocus = false)
            }
            item.id == "bg_opacity" -> {
                settings.customThemeEnabled = true
                val idx = OPACITY_STEPS.indexOf(settings.bgOpacityPercent)
                settings.bgOpacityPercent = OPACITY_STEPS[(idx + 1) % OPACITY_STEPS.size]
                onOpacityChanged(settings.bgOpacityPercent)
                renderPage(Page.DISPLAY, resetFocus = false)
            }
            item.id == "overlay_blur" -> {
                if (isBlurSupported(context)) {
                    settings.customThemeEnabled = true
                    val idx = BLUR_STEPS.indexOf(settings.overlayBlurRadius)
                    settings.overlayBlurRadius = BLUR_STEPS[(idx + 1) % BLUR_STEPS.size]
                    onBlurChanged(settings.overlayBlurRadius)
                    renderPage(Page.DISPLAY, resetFocus = false)
                }
            }
            item.id == "chameleon" -> {
                onToggleChameleon()
                renderPage(Page.DISPLAY, resetFocus = false)
            }
            item.id == "default_quality" -> {
                val idx = QUALITY_STEPS.indexOf(settings.defaultQualityHeight)
                settings.defaultQualityHeight = QUALITY_STEPS[(idx + 1) % QUALITY_STEPS.size]
                renderPage(Page.PLAYBACK, resetFocus = false)
                onPlaybackSettingsChanged()
            }
            item.id == "aspect_mode" -> {
                val values = AspectMode.entries
                settings.aspectMode = values[(values.indexOf(settings.aspectMode) + 1) % values.size]
                renderPage(Page.PLAYBACK, resetFocus = false)
                onPlaybackSettingsChanged()
            }
            item.id == "open_preferred_audio" -> navigateTo(Page.PREFERRED_AUDIO)
            item.id == "buffer_preset" -> {
                val values = BufferPreset.entries
                settings.bufferPreset = values[(values.indexOf(settings.bufferPreset) + 1) % values.size]
                renderPage(Page.PLAYBACK, resetFocus = false)
                onBufferSettingsChanged()
            }
            item.id == "live_delay" -> {
                val idx = DELAY_STEPS.indexOf(settings.liveDelaySeconds)
                settings.liveDelaySeconds = DELAY_STEPS[(idx + 1) % DELAY_STEPS.size]
                renderPage(Page.PLAYBACK, resetFocus = false)
                onBufferSettingsChanged()
            }
            item.id == "auto_failover" -> {
                val next = !settings.autoFailoverEnabled
                settings.autoFailoverEnabled = next
                onFailoverChanged(next)
                renderPage(Page.PLAYBACK, resetFocus = false)
            }
            item.id.startsWith("edit_cat:") -> {
                val cat = item.id.removePrefix("edit_cat:")
                val now = SystemClock.uptimeMillis()
                val activeMoving = movingCategory
                if (activeMoving != null) {
                    if (activeMoving == cat && (swallowKeyUpAfterLongPress || (now - movingEnteredAtMs) < 450L)) {
                        swallowKeyUpAfterLongPress = false
                        return
                    }
                    swallowKeyUpAfterLongPress = false
                    if (activeMoving != cat) {
                        val list = orderedCategoriesList().toMutableList()
                        val fromIdx = list.indexOf(activeMoving)
                        val toIdx = list.indexOf(cat)
                        if (fromIdx >= 0 && toIdx >= 0) {
                            list.removeAt(fromIdx)
                            list.add(toIdx, activeMoving)
                            settings.categoryOrder = list
                            onFiltersChanged()
                        }
                    }
                    movingCategory = null
                    movingConfirmedAtMs = now
                    renderPage(Page.CATEGORIES, resetFocus = false, focusItemId = "edit_cat:$activeMoving")
                } else {
                    if ((now - movingConfirmedAtMs) < 350L) return
                    val next = settings.hiddenCategories.toMutableSet()
                    if (cat in next) next.remove(cat) else next.add(cat)
                    settings.hiddenCategories = next
                    onFiltersChanged()
                    renderPage(Page.CATEGORIES, resetFocus = false, focusItemId = item.id)
                }
            }
            item.id == "reset_cats" -> {
                movingCategory = null
                settings.categoryOrder = emptyList()
                settings.hiddenCategories = emptySet()
                onFiltersChanged()
                renderPage(Page.CATEGORIES, resetFocus = false)
            }
            item.id.startsWith("hide_lang:") -> {
                val lang = item.id.removePrefix("hide_lang:")
                val next = settings.excludedLanguages.toMutableSet()
                if (lang in next) next.remove(lang) else next.add(lang)
                settings.excludedLanguages = next
                renderPage(Page.HIDDEN_LANGUAGES, resetFocus = false)
                onFiltersChanged()
            }
            item.id.startsWith("pref_audio:") -> {
                settings.preferredAudioLang = item.id.removePrefix("pref_audio:")
                renderPage(Page.PREFERRED_AUDIO, resetFocus = false)
                onPlaybackSettingsChanged()
            }
            item.id.startsWith("accent:") -> {
                val hex = item.id.removePrefix("accent:")
                settings.customThemeEnabled = true
                settings.accentColorHex = hex
                val color = AccentStyler.parseColor(hex)
                applyAccent(color)
                onAccentChanged(color)
                renderPage(Page.ACCENT_COLOR, resetFocus = false)
            }
        }
    }

    private fun handleItemLongClick(item: SimplePillItem): Boolean {
        if (currentPage == Page.CATEGORIES && item.id.startsWith("edit_cat:")) {
            val cat = item.id.removePrefix("edit_cat:")
            movingCategory = cat
            movingEnteredAtMs = SystemClock.uptimeMillis()
            swallowKeyUpAfterLongPress = true
            swallowKeyUpAfterConfirm = false
            renderPage(Page.CATEGORIES, resetFocus = false, focusItemId = "edit_cat:$cat")
            return true
        }
        return false
    }

    private fun handleItemKey(item: SimplePillItem, keyCode: Int, event: KeyEvent): Boolean {
        if (currentPage != Page.CATEGORIES) return false

        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            if (event.action == KeyEvent.ACTION_UP) {
                if (swallowKeyUpAfterLongPress) {
                    swallowKeyUpAfterLongPress = false
                    return true
                }
                if (swallowKeyUpAfterConfirm) {
                    swallowKeyUpAfterConfirm = false
                    return true
                }
            }
        }

        val cat = movingCategory ?: return false
        if (event.action != KeyEvent.ACTION_DOWN) return false

        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                swallowKeyUpAfterLongPress = false
                moveCategoryBy(cat, -1)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                swallowKeyUpAfterLongPress = false
                moveCategoryBy(cat, +1)
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (event.repeatCount > 0) {
                    return true
                }
                val elapsed = SystemClock.uptimeMillis() - movingEnteredAtMs
                if (swallowKeyUpAfterLongPress || elapsed < 350L) {
                    return true
                }
                movingCategory = null
                swallowKeyUpAfterConfirm = true
                movingConfirmedAtMs = SystemClock.uptimeMillis()
                renderPage(Page.CATEGORIES, resetFocus = false, focusItemId = "edit_cat:$cat")
                true
            }
            else -> false
        }
    }

    private fun moveCategoryBy(cat: String, delta: Int) {
        val list = orderedCategoriesList().toMutableList()
        val idx = list.indexOf(cat)
        val target = idx + delta
        if (idx >= 0 && target in list.indices) {
            list[idx] = list[target]
            list[target] = cat
            settings.categoryOrder = list
            onFiltersChanged()
            renderPage(Page.CATEGORIES, resetFocus = false, focusItemId = "edit_cat:$cat")
        }
    }

    private fun blurLabel(radius: Int): String = when (radius) {
        8 -> "Low"
        18 -> "Medium"
        32 -> "High"
        else -> "Off"
    }

    private fun allLanguagesList(): List<String> =
        (STANDARD_LANGUAGES + host?.getAllDiscoveredLanguages().orEmpty()).distinct()

    private fun orderedCategoriesList(): List<String> {
        val discovered = host?.getAllDiscoveredCategories().orEmpty()
        val order = settings.categoryOrder
        if (order.isEmpty()) return discovered
        val remaining = LinkedHashSet(discovered)
        val result = ArrayList<String>(discovered.size)
        for (c in order) {
            if (remaining.remove(c)) result.add(c)
        }
        result.addAll(remaining)
        return result
    }

    private fun enabledPlaylistCount(): Int {
        var count = 0
        if (settings.zeePlaylistEnabled) count++
        if (settings.samsungTvPlusEnabled) count++
        if (settings.xiaomiTvPlusEnabled) count++
        if (settings.tclChannelEnabled) count++
        if (settings.publicIptvEnabled) count++
        count += settings.customPlaylists.size
        return count
    }

    private fun showCustomPlaylistEntryDialog(editingIndex: Int?) {
        val currentList = settings.customPlaylists
        val existingEntry = editingIndex?.let { currentList.getOrNull(it) }
        val isEdit = existingEntry != null
        val d = context.resources.displayMetrics.density

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((22f * d).toInt(), (14f * d).toInt(), (22f * d).toInt(), (6f * d).toInt())
        }

        val nameLabel = TextView(context).apply {
            text = "Playlist Name"
            textSize = 13f
            setPadding(0, 0, 0, (4f * d).toInt())
        }
        val nameInput = EditText(context).apply {
            setText(existingEntry?.name.orEmpty())
            hint = "e.g. Sports IPTV"
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_NEXT
            setSelection(text.length)
        }

        val urlLabel = TextView(context).apply {
            text = "Playlist URL (M3U / M3U8)"
            textSize = 13f
            setPadding(0, (12f * d).toInt(), 0, (4f * d).toInt())
        }
        val urlInput = EditText(context).apply {
            setText(existingEntry?.url.orEmpty())
            hint = "https://example.com/playlist.m3u8"
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_DONE
            setSelection(text.length)
        }

        container.addView(nameLabel)
        container.addView(nameInput)
        container.addView(urlLabel)
        container.addView(urlInput)

        val dialog = AlertDialog.Builder(context)
            .setTitle(if (isEdit) "Edit Playlist" else "Add Playlist URL")
            .setView(container)
            .setPositiveButton(if (isEdit) "Save Changes" else "Add Playlist", null)
            .setNegativeButton("Cancel", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val latestList = settings.customPlaylists.toMutableList()
                val validation = app.cnctv.data.playlist.CustomPlaylistValidator.validate(
                    rawName = nameInput.text.toString(),
                    rawUrl = urlInput.text.toString(),
                    existing = latestList,
                    editingIndex = if (isEdit) editingIndex else null
                )
                when (validation) {
                    is app.cnctv.data.playlist.CustomPlaylistValidation.Invalid -> {
                        urlInput.error = validation.message
                        urlInput.requestFocus()
                    }
                    is app.cnctv.data.playlist.CustomPlaylistValidation.Valid -> {
                        val savedEntry = validation.entry
                        if (editingIndex != null && editingIndex in latestList.indices) {
                            latestList[editingIndex] = savedEntry
                            settings.customPlaylists = latestList
                            renderPage(Page.CUSTOM_PLAYLIST_DETAIL, resetFocus = false)
                            onToast("Updated \"${savedEntry.name}\"")
                        } else {
                            latestList.add(savedEntry)
                            settings.customPlaylists = latestList
                            renderPage(Page.CUSTOM_PLAYLISTS, resetFocus = false)
                            onToast("Added \"${savedEntry.name}\" (${latestList.size}/10)")
                        }
                        onPlaylistsChanged()
                        dialog.dismiss()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun showDeleteCustomPlaylistConfirm(index: Int) {
        val list = settings.customPlaylists.toMutableList()
        val entry = list.getOrNull(index) ?: return
        AlertDialog.Builder(context)
            .setTitle("Delete Playlist?")
            .setMessage("Remove \"${entry.name}\" from your saved playlists?\n\n${entry.url}")
            .setPositiveButton("Delete") { _, _ ->
                val fresh = settings.customPlaylists.toMutableList()
                val removeIdx = fresh.indexOfFirst { it.url.equals(entry.url, ignoreCase = true) }
                    .takeIf { it >= 0 } ?: index
                if (removeIdx in fresh.indices) {
                    fresh.removeAt(removeIdx)
                    settings.customPlaylists = fresh
                    selectedCustomPlaylistIdx = -1
                    navigateTo(Page.CUSTOM_PLAYLISTS)
                    onToast("Deleted \"${entry.name}\"")
                    onPlaylistsChanged()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun regionDisplayName(code: String): String = when (code.lowercase()) {
        "in" -> "India"
        "us" -> "United States"
        "gb" -> "United Kingdom"
        "ca" -> "Canada"
        "au" -> "Australia"
        "de" -> "Germany"
        "fr" -> "France"
        "es" -> "Spain"
        "it" -> "Italy"
        "at" -> "Austria"
        "ch" -> "Switzerland"
        "kr" -> "South Korea"
        "pk" -> "Pakistan"
        "bd" -> "Bangladesh"
        "ae" -> "UAE"
        "all" -> "All Regions"
        else -> code.uppercase()
    }

    private fun fastRegionDisplayName(code: String): String = when (code.lowercase()) {
        "in" -> "India"
        "us" -> "United States"
        "eu" -> "Europe"
        "gb" -> "United Kingdom"
        else -> "All Regions"
    }

    private fun showManifestEditorDialog() {
        val input = EditText(context).apply {
            setText(settings.manifestUrls.joinToString("\n"))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            maxLines = 6
            setPadding(36, 24, 36, 24)
        }
        AlertDialog.Builder(context)
            .setTitle("Manifest URLs (one per line)")
            .setView(input)
            .setPositiveButton("Save & Sync") { _, _ ->
                val prev = settings.manifestUrls
                val urls = input.text.toString().lines()
                    .map { SettingsStore.resolveManifestInput(it) }
                    .filter { it.isNotEmpty() }
                if (urls.isNotEmpty()) {
                    val changed = urls != prev
                    settings.manifestUrls = urls
                    renderPage(Page.MANIFEST, resetFocus = false)
                    if (changed) onManifestChanged() else onRequestRefresh()
                }
            }
            .setNeutralButton("Reset Default") { _, _ ->
                val prev = settings.manifestUrls
                settings.resetManifestUrls()
                renderPage(Page.MANIFEST, resetFocus = false)
                if (settings.manifestUrls != prev) onManifestChanged() else onRequestRefresh()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun currentVersionName(): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "2.4.0"
    } catch (_: Exception) {
        "2.4.0"
    }

    private fun currentVersionCode(): Long = try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
        else @Suppress("DEPRECATION") info.versionCode.toLong()
    } catch (_: Exception) {
        6L
    }

    companion object {
        private val QUALITY_STEPS = listOf(0, 2160, 1080, 720, 480, 360, 240)
        private val TIMEOUT_STEPS = listOf(3, 5, 8, 10, 15, 0)
        private val DELAY_STEPS = listOf(0, 5, 10, 20, 30)
        private val OPACITY_STEPS = listOf(0, 20, 40, 60, 75, 85, 95, 100)
        private val BLUR_STEPS = listOf(0, 8, 18, 32)
        private val SAMSUNG_REGIONS = listOf("in", "us", "gb", "ca", "de", "fr", "es", "it", "at", "ch", "kr", "all")
        private val FAST_REGIONS = listOf("all", "in", "us", "eu", "gb")
        private val IPTV_COUNTRIES = listOf("in", "all", "us", "gb", "ca", "au", "pk", "bd", "ae")
        private val STANDARD_LANGUAGES = listOf(
            "Hindi", "English", "Tamil", "Telugu", "Malayalam", "Kannada",
            "Bengali", "Marathi", "Gujarati", "Punjabi", "Odia",
            "Bhojpuri", "Assamese", "Urdu", "Others"
        )

        fun isBlurSupported(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            if (am.isLowRamDevice) return false
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            val uiModeMgr = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
            val isTv = uiModeMgr?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
            val minRamBytes = 1_500_000_000L
            return memInfo.totalMem >= minRamBytes
        }
    }
}
