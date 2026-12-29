package app.cnctv

import android.Manifest
import android.app.Activity
import android.app.PictureInPictureParams
import android.app.SearchManager
import android.app.UiModeManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.Editable
import android.text.TextWatcher
import android.util.Rational
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import kotlin.math.abs
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.media3.common.text.Cue
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.cnctv.data.events.LiveEvent
import app.cnctv.data.events.LiveEventsRepository
import app.cnctv.data.lang.LanguageClassifier
import app.cnctv.data.model.AspectMode
import app.cnctv.data.model.Channel
import app.cnctv.data.model.FilterMode
import app.cnctv.data.prefs.SettingsStore
import app.cnctv.data.repo.CatalogRepository
import app.cnctv.player.AudioTrackOption
import app.cnctv.player.HttpStatusHelper
import app.cnctv.player.PlaybackCandidate
import app.cnctv.player.StreamRecorder
import app.cnctv.player.StreamResolver
import app.cnctv.player.SubtitleTrackOption
import app.cnctv.player.TvPlayerManager
import app.cnctv.player.VideoQualityOption
import app.cnctv.ui.AccentStyler
import app.cnctv.ui.ChannelZapNavigator
import app.cnctv.ui.ParsedVoiceCommand
import app.cnctv.ui.VoiceCommandParser
import app.cnctv.ui.adapter.ChannelAdapter
import app.cnctv.ui.adapter.LiveEventAdapter
import app.cnctv.ui.adapter.MenuAdapter
import app.cnctv.ui.adapter.MenuItem
import app.cnctv.ui.adapter.SimplePillAdapter
import app.cnctv.ui.adapter.SimplePillItem
import app.cnctv.ui.dialog.LiveEventsOverlay
import app.cnctv.ui.dialog.NumberPadOverlay
import app.cnctv.ui.dialog.SettingsOverlay
import app.cnctv.ui.dialog.SetupOverlay
import app.cnctv.ui.dialog.ThemeSwitcherOverlay
import app.cnctv.ui.image.ThumbLoader
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import java.util.concurrent.Executors

class MainActivity : Activity(), TvPlayerManager.Listener, StreamRecorder.Listener, SettingsOverlay.Host {

    private enum class UiState {
        FULLSCREEN,
        BANNER,
        TV_GUIDE,
        LANGUAGE_PICKER,
        CHANNEL_LIST,
        TRACK_PICKER,
        NUM_PAD,
        LIVE_EVENTS,
        SETTINGS,
        THEME_SWITCHER,
        SETUP
    }

    private lateinit var settings: SettingsStore
    private lateinit var repository: CatalogRepository
    private lateinit var liveEventsRepo: LiveEventsRepository
    private lateinit var playerManager: TvPlayerManager
    private lateinit var recorder: StreamRecorder
    private lateinit var thumbLoader: ThumbLoader

    private enum class PickerMode {
        QUALITY,
        LANGUAGES,
        SOURCES
    }

    private lateinit var rootContainer: View
    private lateinit var playerSurface: SurfaceView
    private lateinit var playerTexture: TextureView
    private lateinit var backdropFrostScrim: View
    private lateinit var loadingOverlay: View
    private lateinit var loadingCard: View
    private lateinit var loadingChannelThumb: ImageView
    private lateinit var loadingChannelName: TextView
    private lateinit var loadingStatusText: TextView
    private lateinit var loadingSpinner: ProgressBar
    private lateinit var subtitleView: SubtitleView
    private lateinit var btnPortraitFullscreen: ImageView
    private lateinit var topRightOsdContainer: View
    private var videoWidth: Int = 0
    private var videoHeight: Int = 0
    private var videoPixelRatio: Float = 1f
    private lateinit var bufferingSpinner: ProgressBar
    private lateinit var gestureOsd: TextView
    private lateinit var digitOsd: TextView
    private lateinit var recIndicator: TextView
    private lateinit var toastBadge: TextView

    // Phone Portrait split browser
    private lateinit var portraitBrowserContainer: View
    private lateinit var portraitBackIcon: ImageView
    private lateinit var portraitHeaderTitle: TextView
    private lateinit var portraitSearchContainer: View
    private lateinit var portraitSearchEditText: EditText
    private lateinit var btnPortraitVoiceSearch: ImageView
    private lateinit var portraitTopEventsContainer: View
    private lateinit var portraitTopEventsSeeAll: View
    private lateinit var portraitTopEventsRecycler: RecyclerView
    private lateinit var portraitRecyclerView: RecyclerView
    private lateinit var topEventsAdapter: LiveEventAdapter
    private var cachedTopLiveEvents: List<LiveEvent> = emptyList()

    // Left menu (TV Guide + Language Picker + Search)
    private lateinit var leftMenuContainer: View
    private lateinit var menuBackIcon: ImageView
    private lateinit var menuHeaderTitle: TextView
    private lateinit var menuSubtitle: TextView
    private lateinit var searchBarContainer: View
    private lateinit var searchEditText: EditText
    private lateinit var btnVoiceSearch: ImageView
    private lateinit var menuRecyclerView: RecyclerView

    // Bottom Channel List (Screen 3)
    private lateinit var channelListContainer: View
    private lateinit var channelListBackIcon: ImageView
    private lateinit var channelListHeader: TextView
    private lateinit var chipFilterAll: TextView
    private lateinit var chipFilterFav: TextView
    private lateinit var chipFilterHd: TextView
    private lateinit var channelListClock: TextView
    private lateinit var channelRecyclerView: RecyclerView

    // Bottom Channel Banner (Screen 4)
    private lateinit var bannerContainer: View
    private lateinit var bannerThumb: ImageView
    private lateinit var btnBannerPrevChannel: ImageView
    private lateinit var bannerChannelTitle: TextView
    private lateinit var btnBannerNextChannel: ImageView
    private lateinit var bannerMetaLine: TextView
    private lateinit var bannerClock: TextView
    private lateinit var btnBannerGuide: ImageView
    private lateinit var btnBannerNearby: ImageView
    private lateinit var btnBannerQuality: ImageView
    private lateinit var btnBannerAudio: ImageView
    private lateinit var btnBannerResize: ImageView
    private lateinit var btnBannerNumPad: ImageView
    private lateinit var btnBannerPip: ImageView
    private lateinit var btnBannerInfo: ImageView
    private lateinit var btnBannerPauseResume: ImageView
    private lateinit var btnBannerFav: ImageView
    private lateinit var btnBannerRecord: ImageView

    // Track Picker
    private lateinit var trackPickerContainer: View
    private lateinit var trackPickerTitle: TextView
    private lateinit var trackPickerRecyclerView: RecyclerView

    private lateinit var settingsOverlay: SettingsOverlay
    private lateinit var liveEventsOverlay: LiveEventsOverlay
    private lateinit var themeSwitcherOverlay: ThemeSwitcherOverlay
    private lateinit var numberPadOverlay: NumberPadOverlay
    private lateinit var setupOverlay: SetupOverlay

    private lateinit var menuAdapter: MenuAdapter
    private lateinit var channelAdapter: ChannelAdapter
    private lateinit var trackPickerAdapter: SimplePillAdapter

    private val bgExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val clockFormat = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())

    private var rawLoadedChannels: List<Channel> = emptyList()
    private var allChannels: List<Channel> = emptyList()
    private var activeZapList: List<Channel> = emptyList()
    private var searchPreviewResults: List<Channel> = emptyList()
    private var currentChannel: Channel? = null
    private var activeFilterMode: FilterMode = FilterMode.All
    private var activeFilterLabel: String = "All"
    private var selectedCategory: String? = null
    private var cameFromLanguagePicker: Boolean = false
    private var isNearbyList: Boolean = false
    private var displayedNearbyList: List<Channel> = emptyList()
    private var isSearchMode: Boolean = false

    private var uiState: UiState = UiState.TV_GUIDE
    private var lastBannerFocusedViewId: Int = R.id.btnBannerPauseResume
    private var lastLayoutWidth: Int = 0
    private var lastLayoutHeight: Int = 0
    private var lastLayoutPortrait: Boolean? = null
    private var sourceStatusLabel: String = ""
    private var lastBackPressMs: Long = 0L
    private var exitBackCount: Int = 0
    private var pendingRecordAfterPermission = false
    private var lastAutoRefreshForStaleMs: Long = 0L
    private var lastAutoRefreshedChannelKey: String = ""
    private var autoRefreshInFlight: Boolean = false
    private var pendingStartupRefresh: Boolean = false
    private val startupRefreshRunnable = Runnable {
        if (pendingStartupRefresh) {
            pendingStartupRefresh = false
            triggerManifestRefresh(showFeedback = false, pruneRemovedChannels = true)
        }
    }

    private val digitBuffer = StringBuilder()

    private var qualityOptions: List<VideoQualityOption> = emptyList()
    private var audioOptions: List<AudioTrackOption> = emptyList()
    private var subtitleOptions: List<SubtitleTrackOption> = emptyList()
    private var sourceOptions: List<PlaybackCandidate> = emptyList()
    private var pickerMode: PickerMode = PickerMode.QUALITY

    private val isTvDevice: Boolean by lazy {
        val uiModeMgr = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        uiModeMgr?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    }
    private var isInPipMode: Boolean = false
    private var hasVideoFrameVisible: Boolean = false
    private var channelFailedShowing: Boolean = false
    private var errorToastActive: Boolean = false
    private var lastKnownOrientation: Int = Configuration.ORIENTATION_UNDEFINED
    private var pendingUnlockTargetOrientation: Int? = null
    private var orientationUnlockListener: OrientationEventListener? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var isVoiceListening: Boolean = false
    private var pendingVoiceSearchAfterPermission: Boolean = false
    private var pendingSearchRunnable: Runnable? = null
    private data class PendingVoiceCommand(val rawQuery: String, val forcePlay: Boolean)
    private var pendingVoiceCommand: PendingVoiceCommand? = null

    private fun isSystemAutoRotateEnabled(): Boolean = try {
        Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
    } catch (_: Throwable) {
        false
    }

    private fun ensureOrientationUnlockListener(): OrientationEventListener {
        orientationUnlockListener?.let { return it }
        val listener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                val target = pendingUnlockTargetOrientation ?: run {
                    disable()
                    return
                }
                if (!isSystemAutoRotateEnabled()) return
                val matchesTarget = when (target) {
                    Configuration.ORIENTATION_LANDSCAPE -> orientation in 60..120 || orientation in 240..300
                    Configuration.ORIENTATION_PORTRAIT -> orientation <= 30 || orientation >= 330
                    else -> false
                }
                if (matchesTarget) {
                    pendingUnlockTargetOrientation = null
                    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    disable()
                }
            }
        }
        orientationUnlockListener = listener
        return listener
    }

    private fun requestTemporaryOrientation(activityOrientation: Int, targetConfigOrientation: Int) {
        if (isTvDevice) return
        requestedOrientation = activityOrientation
        pendingUnlockTargetOrientation = targetConfigOrientation
        val listener = ensureOrientationUnlockListener()
        if (listener.canDetectOrientation()) {
            listener.enable()
        }
    }

    private val hideGestureOsdRunnable = Runnable {
        gestureOsd.visibility = View.GONE
    }

    private val hideBannerRunnable = Runnable {
        if (uiState == UiState.BANNER) {
            setUiState(UiState.FULLSCREEN)
        }
    }

    private val hideTvGuideRunnable = Runnable {
        if (uiState == UiState.TV_GUIDE && !isSearchMode) {
            setUiState(UiState.FULLSCREEN)
        }
    }

    private val commitDigitsRunnable = Runnable {
        commitDirectDigits()
    }

    private val hideToastRunnable = Runnable {
        errorToastActive = false
        toastBadge.visibility = View.GONE
    }

    private fun hideErrorToast() {
        if (!errorToastActive) return
        errorToastActive = false
        mainHandler.removeCallbacks(hideToastRunnable)
        toastBadge.visibility = View.GONE
    }

    private val clockTickRunnable = object : Runnable {
        override fun run() {
            val nowText = clockFormat.format(Date())
            channelListClock.text = nowText
            bannerClock.text = nowText
            mainHandler.postDelayed(this, 30_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        requestedOrientation = if (isTvDevice) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        lastKnownOrientation = resources.configuration.orientation
        setContentView(R.layout.activity_main)

        settings = SettingsStore(this)
        val rulesJson = assets.open("channel_rules.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val classifier = LanguageClassifier(rulesJson)
        repository = CatalogRepository(File(filesDir, "catalog_cache.json"), classifier)
        liveEventsRepo = LiveEventsRepository(File(filesDir, "live_events_cache.json"))
        thumbLoader = ThumbLoader(File(cacheDir, "thumb_cache"))

        bindViews()
        playerSurface.setSecure(false)
        val initialBlur = SettingsOverlay.isBlurSupported(this) &&
            settings.effectiveLiquidGlass() &&
            settings.effectiveBlurRadius() > 0
        playerManager = TvPlayerManager(
            context = this,
            surfaceView = playerSurface,
            textureView = playerTexture,
            listener = this,
            initialBufferPreset = settings.bufferPreset,
            initialLiveDelaySeconds = settings.liveDelaySeconds,
            initialUseTextureView = initialBlur,
            initialAutoFailoverEnabled = settings.autoFailoverEnabled,
            initialSubtitlesEnabled = settings.subtitlesEnabled,
            initialStreamFormatPriority = settings.streamFormatPriority
        )
        recorder = StreamRecorder(this, this, playerManager.recordingHttpClient)
        setupAdapters()
        setupBannerActions()
        setupSearchInput()
        setupVideoTouchAndGestures()
        applyAccentTheme(AccentStyler.parseColor(settings.effectiveAccentHex()))
        applyBackgroundOpacity(settings.effectiveOpacityPercent())

        setUiState(if (settings.hasCompletedSetup) UiState.TV_GUIDE else UiState.SETUP)
        applyResponsiveLayout()
        updateVideoSurfaceAndBlur()
        handleVoiceOrSearchIntent(intent)
        loadCatalogsOnStartup()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleVoiceOrSearchIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        mainHandler.removeCallbacks(clockTickRunnable)
        mainHandler.post(clockTickRunnable)
        if (!isTvDevice && pendingUnlockTargetOrientation != null) {
            ensureOrientationUnlockListener().takeIf { it.canDetectOrientation() }?.enable()
        }
        playerManager.resumeCurrentChannel()
    }

    override fun onResume() {
        super.onResume()
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val prevOrientation = lastKnownOrientation
        lastKnownOrientation = newConfig.orientation
        val orientationChanged = prevOrientation != Configuration.ORIENTATION_UNDEFINED &&
            prevOrientation != newConfig.orientation
        if (!isTvDevice && !isInPipMode && orientationChanged) {
            when (newConfig.orientation) {
                Configuration.ORIENTATION_LANDSCAPE -> {
                    if (uiState == UiState.TV_GUIDE && !isSearchMode) {
                        setUiState(UiState.FULLSCREEN)
                    }
                }
                Configuration.ORIENTATION_PORTRAIT -> {
                    if (uiState == UiState.FULLSCREEN || uiState == UiState.BANNER) {
                        setUiState(UiState.TV_GUIDE)
                    }
                }
            }
        }
        rootContainer.post {
            applyResponsiveLayout()
            applyAspectRatio()
            refreshPortraitOrOverlayVisibility()
        }
    }

    override fun onStop() {
        super.onStop()
        cancelInAppSpeechRecognizer()
        orientationUnlockListener?.disable()
        mainHandler.removeCallbacks(clockTickRunnable)
        mainHandler.removeCallbacks(hideBannerRunnable)
        mainHandler.removeCallbacks(hideTvGuideRunnable)
        mainHandler.removeCallbacks(commitDigitsRunnable)
        playerManager.stopForBackground()
    }

    private fun bindViews() {
        rootContainer = findViewById(R.id.rootContainer)
        playerSurface = findViewById(R.id.playerSurface)
        playerTexture = findViewById(R.id.playerTexture)
        backdropFrostScrim = findViewById(R.id.backdropFrostScrim)
        loadingOverlay = findViewById(R.id.loadingOverlay)
        loadingCard = findViewById(R.id.loadingCard)
        loadingChannelThumb = findViewById(R.id.loadingChannelThumb)
        AccentStyler.applyRoundedPosterClip(loadingChannelThumb, radiusDp = 12f)
        loadingCard.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (loadingOverlay.visibility == View.VISIBLE) {
                updateLoadingCardPosition()
            }
        }
        loadingChannelName = findViewById(R.id.loadingChannelName)
        loadingStatusText = findViewById(R.id.loadingStatusText)
        loadingSpinner = findViewById(R.id.loadingSpinner)
        subtitleView = findViewById(R.id.subtitleView)
        subtitleView.setStyle(
            CaptionStyleCompat(
                Color.WHITE,
                Color.parseColor("#99080E18"),
                Color.TRANSPARENT,
                CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                Color.BLACK,
                null
            )
        )
        subtitleView.setApplyEmbeddedStyles(true)
        subtitleView.setApplyEmbeddedFontSizes(true)
        btnPortraitFullscreen = findViewById(R.id.btnPortraitFullscreen)
        topRightOsdContainer = findViewById(R.id.topRightOsdContainer)
        bufferingSpinner = findViewById(R.id.bufferingSpinner)
        gestureOsd = findViewById(R.id.gestureOsd)
        digitOsd = findViewById(R.id.digitOsd)
        recIndicator = findViewById(R.id.recIndicator)
        toastBadge = findViewById(R.id.toastBadge)

        portraitBrowserContainer = findViewById(R.id.portraitBrowserContainer)
        portraitBackIcon = findViewById(R.id.portraitBackIcon)
        portraitHeaderTitle = findViewById(R.id.portraitHeaderTitle)
        portraitSearchContainer = findViewById(R.id.portraitSearchContainer)
        portraitSearchEditText = findViewById(R.id.portraitSearchEditText)
        btnPortraitVoiceSearch = findViewById(R.id.btnPortraitVoiceSearch)
        portraitTopEventsContainer = findViewById(R.id.portraitTopEventsContainer)
        portraitTopEventsSeeAll = findViewById(R.id.portraitTopEventsSeeAll)
        portraitTopEventsRecycler = findViewById(R.id.portraitTopEventsRecycler)
        portraitRecyclerView = findViewById(R.id.portraitRecyclerView)

        leftMenuContainer = findViewById(R.id.leftMenuContainer)
        menuBackIcon = findViewById(R.id.menuBackIcon)
        menuHeaderTitle = findViewById(R.id.menuHeaderTitle)
        menuSubtitle = findViewById(R.id.menuSubtitle)
        searchBarContainer = findViewById(R.id.searchBarContainer)
        searchEditText = findViewById(R.id.searchEditText)
        btnVoiceSearch = findViewById(R.id.btnVoiceSearch)
        menuRecyclerView = findViewById(R.id.menuRecyclerView)

        channelListContainer = findViewById(R.id.channelListContainer)
        channelListBackIcon = findViewById(R.id.channelListBackIcon)
        channelListHeader = findViewById(R.id.channelListHeader)
        chipFilterAll = findViewById(R.id.chipFilterAll)
        chipFilterFav = findViewById(R.id.chipFilterFav)
        chipFilterHd = findViewById(R.id.chipFilterHd)
        channelListClock = findViewById(R.id.channelListClock)
        channelRecyclerView = findViewById(R.id.channelRecyclerView)

        bannerContainer = findViewById(R.id.bannerContainer)
        bannerThumb = findViewById(R.id.bannerThumb)
        AccentStyler.applyRoundedPosterClip(bannerThumb, radiusDp = 12f)
        bannerContainer.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (loadingOverlay.visibility == View.VISIBLE) {
                updateLoadingCardPosition()
            }
        }
        btnBannerPrevChannel = findViewById(R.id.btnBannerPrevChannel)
        bannerChannelTitle = findViewById(R.id.bannerChannelTitle)
        btnBannerNextChannel = findViewById(R.id.btnBannerNextChannel)
        bannerMetaLine = findViewById(R.id.bannerMetaLine)
        bannerClock = findViewById(R.id.bannerClock)
        btnBannerGuide = findViewById(R.id.btnBannerGuide)
        btnBannerNearby = findViewById(R.id.btnBannerNearby)
        btnBannerQuality = findViewById(R.id.btnBannerQuality)
        btnBannerAudio = findViewById(R.id.btnBannerAudio)
        btnBannerResize = findViewById(R.id.btnBannerResize)
        btnBannerNumPad = findViewById(R.id.btnBannerNumPad)
        btnBannerPip = findViewById(R.id.btnBannerPip)
        btnBannerInfo = findViewById(R.id.btnBannerInfo)
        btnBannerPauseResume = findViewById(R.id.btnBannerPauseResume)
        btnBannerFav = findViewById(R.id.btnBannerFav)
        btnBannerRecord = findViewById(R.id.btnBannerRecord)

        trackPickerContainer = findViewById(R.id.trackPickerContainer)
        trackPickerTitle = findViewById(R.id.trackPickerTitle)
        trackPickerRecyclerView = findViewById(R.id.trackPickerRecyclerView)

        settingsOverlay = SettingsOverlay(
            context = this,
            rootView = findViewById(R.id.settingsInclude),
            settings = settings,
            onRequestRefresh = { triggerManifestRefresh(showFeedback = true) },
            onManifestChanged = { onManifestLinksChanged() },
            onPlaylistsChanged = { onExtraPlaylistsChanged() },
            onRefreshZeeTokens = { refreshZeeTokensAndPlaylists() },
            onFiltersChanged = { onFiltersUpdated() },
            onPlaybackSettingsChanged = {
                playerManager.setStreamFormatPriority(settings.streamFormatPriority)
                playerManager.updatePreferences(
                    preferredLanguageName = preferredLangOverride(),
                    defaultMaxHeight = settings.defaultQualityHeight
                )
                applyAspectRatio()
                updateBannerLabels()
            },
            onBufferSettingsChanged = {
                playerManager.updateBufferSettings(settings.bufferPreset, settings.liveDelaySeconds)
                showToast("Buffer: ${settings.bufferPreset.label} · Delay: ${settings.liveDelaySeconds}s")
            },
            onAccentChanged = { color ->
                applyAccentTheme(color)
                applyBackgroundOpacity(settings.effectiveOpacityPercent())
            },
            onOpacityChanged = { pct ->
                applyBackgroundOpacity(pct)
            },
            onBlurChanged = { _ ->
                updateVideoSurfaceAndBlur()
                applyBackgroundOpacity(settings.effectiveOpacityPercent())
            },
            onThemeStyleChanged = { enabled ->
                applyBackgroundOpacity(settings.effectiveOpacityPercent())
                applyAccentTheme(AccentStyler.parseColor(settings.effectiveAccentHex()))
                updateVideoSurfaceAndBlur()
                showToast(if (enabled) "Theme: Liquid Glass" else "Theme: Classic Dark")
            },
            onSequentialNumbersChanged = { enabled ->
                applyLoadedChannels(rawLoadedChannels, autoTuneIfIdle = false)
                showToast(if (enabled) "Sequential Channel Numbers: Enabled" else "Sequential Channel Numbers: Disabled")
            },
            onFailoverChanged = { enabled ->
                playerManager.setAutoFailoverEnabled(enabled)
                if (enabled) playerManager.resetFailoverHealth()
                showToast(if (enabled) "Auto Server Failover: ON" else "Auto Server Failover: OFF")
            },
            onToggleChameleon = { toggleChameleonMode() },
            onOpenThemeSwitcher = { setUiState(UiState.THEME_SWITCHER) },
            onToast = { msg -> showToast(msg) },
            onClearCache = {
                thumbLoader.clear(clearDisk = true)
                File(filesDir, "catalog_cache.json").delete()
                File(filesDir, "live_events_cache.json").delete()
                settings.lastSyncMs = 0L
                settings.lastSyncedManifestKey = ""
                showToast("Cache cleared")
            },
            onClose = { setUiState(UiState.TV_GUIDE) }
        )
        settingsOverlay.attachHost(this)

        themeSwitcherOverlay = ThemeSwitcherOverlay(
            context = this,
            rootView = findViewById(R.id.themeSwitcherInclude),
            settings = settings,
            onApplyTheme = { _, label ->
                applyBackgroundOpacity(settings.effectiveOpacityPercent())
                applyAccentTheme(AccentStyler.parseColor(settings.effectiveAccentHex()))
                updateVideoSurfaceAndBlur()
                showToast("Theme applied: $label")
            },
            onToast = { msg -> showToast(msg) },
            onClose = { setUiState(UiState.SETTINGS) }
        )

        liveEventsOverlay = LiveEventsOverlay(
            context = this,
            rootView = findViewById(R.id.liveEventsInclude),
            repository = liveEventsRepo,
            thumbLoader = thumbLoader,
            manifestUrlsProvider = { settings.manifestUrls },
            channelsProvider = {
                ChannelZapNavigator.visiblePool(allChannels, allChannels, settings.excludedLanguages)
            },
            isPortraitProvider = { isPhonePortrait() },
            onEventsLoaded = { events ->
                cachedTopLiveEvents = buildInterleavedTopEvents(events)
                updatePortraitTopEventsVisibility()
            },
            onEventWatch = { ev -> playLiveEvent(ev) },
            onOpenSports = {
                openChannelList(FilterMode.Category("Sports", null), "Sports", fromLang = false)
            },
            onOpenTvGuide = { setUiState(UiState.TV_GUIDE) },
            onOpenSearch = {
                setUiState(UiState.TV_GUIDE)
                onMenuItemSelected(MenuItem("search", "Search", R.drawable.ic_search))
            },
            onClose = { setUiState(UiState.TV_GUIDE) }
        )

        numberPadOverlay = NumberPadOverlay(
            context = this,
            rootView = findViewById(R.id.numPadInclude),
            lookupPreview = { num -> ChannelZapNavigator.findByChannelNumber(allChannels, num) },
            onSubmitNumber = { num -> jumpToChannelNumber(num) },
            onClose = { setUiState(UiState.BANNER) },
            getMaxDigits = { ChannelZapNavigator.maxDigitsForChannels(allChannels) },
            getChannelSummary = { ChannelZapNavigator.channelRangeSummary(allChannels) }
        )

        setupOverlay = SetupOverlay(
            context = this,
            rootView = findViewById(R.id.setupInclude),
            settings = settings,
            onAccentPreview = { color -> applyAccentTheme(color) },
            onToast = { msg -> showToast(msg) },
            onComplete = {
                applyBackgroundOpacity(settings.effectiveOpacityPercent())
                applyAccentTheme(AccentStyler.parseColor(settings.effectiveAccentHex()))
                updateVideoSurfaceAndBlur()
                onFiltersUpdated()
                if (settings.effectiveManifestUrls().isNotEmpty() || settings.buildPlaylistConfig().hasAnyEnabled()) {
                    triggerManifestRefresh(showFeedback = true)
                }
                val visible = ChannelZapNavigator.visiblePool(activeZapList, allChannels, settings.excludedLanguages)
                if (visible.isNotEmpty()) {
                    val lastName = settings.lastChannelNormalizedName
                    val initial = visible.firstOrNull { it.normalizedName == lastName } ?: visible.first()
                    tuneChannel(initial, settings.preferredAudioLang.ifBlank { null })
                }
                setUiState(UiState.TV_GUIDE)
            }
        )

        rootContainer.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val w = right - left
            val h = bottom - top
            val portrait = isPhonePortrait()
            if (w != lastLayoutWidth || h != lastLayoutHeight || portrait != lastLayoutPortrait) {
                val portraitChanged = lastLayoutPortrait != null && portrait != lastLayoutPortrait
                lastLayoutWidth = w
                lastLayoutHeight = h
                lastLayoutPortrait = portrait
                applyResponsiveLayout()
                applyAspectRatio()
                if (portraitChanged) {
                    refreshPortraitOrOverlayVisibility()
                }
            }
        }
        menuBackIcon.setOnClickListener { @Suppress("DEPRECATION") onBackPressed() }
        channelListBackIcon.setOnClickListener { @Suppress("DEPRECATION") onBackPressed() }
        portraitBackIcon.setOnClickListener { @Suppress("DEPRECATION") onBackPressed() }
        btnPortraitFullscreen.setOnClickListener {
            requestTemporaryOrientation(
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                Configuration.ORIENTATION_LANDSCAPE
            )
            setUiState(UiState.FULLSCREEN)
        }
        btnBannerPip.visibility =
            if (!isTvDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) View.VISIBLE else View.GONE
    }

    private fun isPhonePortrait(): Boolean =
        !isTvDevice && !isInPipMode && resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    private fun portraitVideoHeightPx(): Int {
        val w = if (rootContainer.width > 0) rootContainer.width else resources.displayMetrics.widthPixels
        return (w * 9f / 16f).roundToInt().coerceAtLeast(180)
    }

    private fun applyResponsiveLayout() {
        val dm = resources.displayMetrics
        val d = dm.density
        val portrait = isPhonePortrait()

        // Left menu width on landscape
        val maxMenuW = (280f * d).roundToInt()
        val menuLp = leftMenuContainer.layoutParams
        val targetMenuW = if (dm.widthPixels < (600f * d)) (dm.widthPixels * 0.68f).roundToInt().coerceAtMost(maxMenuW) else maxMenuW
        if (menuLp.width != targetMenuW) {
            menuLp.width = targetMenuW
            leftMenuContainer.layoutParams = menuLp
        }

        // Portrait split browser below upper 16:9 video area
        val videoH = portraitVideoHeightPx()
        val rootH = if (rootContainer.height > 0) rootContainer.height else dm.heightPixels
        if (portrait) {
            val bLp = portraitBrowserContainer.layoutParams as FrameLayout.LayoutParams
            val targetH = (rootH - videoH).coerceAtLeast(200)
            if (bLp.height != targetH) {
                bLp.height = targetH
                portraitBrowserContainer.layoutParams = bLp
            }
            val fsLp = btnPortraitFullscreen.layoutParams as FrameLayout.LayoutParams
            val margin10 = (10f * d).roundToInt()
            val desiredTop = (videoH - fsLp.height - margin10).coerceAtLeast(margin10)
            if (fsLp.topMargin != desiredTop || fsLp.marginEnd != margin10) {
                fsLp.topMargin = desiredTop
                fsLp.marginEnd = margin10
                btnPortraitFullscreen.layoutParams = fsLp
            }
        }
        if (::themeSwitcherOverlay.isInitialized && themeSwitcherOverlay.isVisible()) {
            themeSwitcherOverlay.syncOrientationLayout()
        }
        updateLoadingCardPosition()

        // Make Settings / Setup / Donate responsive on narrow portrait screens
        val narrow = dm.widthPixels < (600f * d)
        findViewById<LinearLayout>(R.id.settingsInclude)?.let { root ->
            val targetOrientation = if (narrow) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            if (root.orientation != targetOrientation) root.orientation = targetOrientation
            val pad = ((if (narrow) 18f else 36f) * d).roundToInt()
            if (root.paddingLeft != pad || root.paddingTop != pad) {
                root.setPadding(pad, pad, pad, pad)
            }
            findViewById<View>(R.id.settingsListColumn)?.let { col ->
                val lp = col.layoutParams as LinearLayout.LayoutParams
                val targetW = if (narrow) LinearLayout.LayoutParams.MATCH_PARENT else (640f * d).roundToInt()
                val targetH = LinearLayout.LayoutParams.MATCH_PARENT
                if (lp.width != targetW || lp.height != targetH) {
                    lp.width = targetW
                    lp.height = targetH
                    col.layoutParams = lp
                }
            }
        }
        findViewById<View>(R.id.setupCardContainer)?.let { card ->
            val lp = card.layoutParams as FrameLayout.LayoutParams
            val targetW = if (dm.widthPixels < (680f * d)) FrameLayout.LayoutParams.MATCH_PARENT else (640f * d).roundToInt()
            if (lp.width != targetW) {
                lp.width = targetW
                card.layoutParams = lp
            }
        }
    }

    private fun setupVideoTouchAndGestures() {
        playerSurface.isFocusable = false
        playerSurface.isFocusableInTouchMode = false
        playerTexture.isFocusable = false
        playerTexture.isFocusableInTouchMode = false
        if (isTvDevice) {
            return
        }

        val audioMgr = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audioMgr.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var startX = 0f
        var startY = 0f
        var isDragging = false
        var dragLeft = false
        var startVolFloat = 0f
        var startBrightness = 0.5f

        val touchListener = View.OnTouchListener { v, event ->
            if (isInPipMode) return@OnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.x
                    startY = event.y
                    isDragging = false
                    dragLeft = startX < (v.width / 2f)
                    startVolFloat = audioMgr.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                    val curB = window.attributes.screenBrightness
                    startBrightness = if (curB >= 0f) {
                        curB
                    } else {
                        val sysB = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
                        (sysB / 255f).coerceIn(0.05f, 1f)
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isPhonePortrait() || (uiState != UiState.FULLSCREEN && uiState != UiState.BANNER)) {
                        return@OnTouchListener false
                    }
                    val dx = event.x - startX
                    val dy = startY - event.y
                    if (!isDragging && abs(dy) > touchSlop && abs(dy) > abs(dx)) {
                        isDragging = true
                    }
                    if (isDragging && v.height > 0) {
                        val fraction = dy / (v.height * 0.65f)
                        if (dragLeft) {
                            val nextB = (startBrightness + fraction).coerceIn(0.02f, 1f)
                            val lp = window.attributes
                            lp.screenBrightness = nextB
                            window.attributes = lp
                            showGestureOsd("Brightness: ${(nextB * 100f).roundToInt()}%")
                        } else {
                            val nextVolF = (startVolFloat + fraction * maxVol).coerceIn(0f, maxVol.toFloat())
                            audioMgr.setStreamVolume(AudioManager.STREAM_MUSIC, nextVolF.roundToInt(), 0)
                            val pct = ((nextVolF / maxVol) * 100f).roundToInt().coerceIn(0, 100)
                            showGestureOsd("Volume: $pct%")
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!isDragging && event.actionMasked == MotionEvent.ACTION_UP) {
                        handleVideoTap()
                    }
                    if (isDragging) {
                        mainHandler.removeCallbacks(hideGestureOsdRunnable)
                        mainHandler.postDelayed(hideGestureOsdRunnable, 900L)
                    }
                    isDragging = false
                    true
                }
                else -> false
            }
        }
        playerSurface.setOnTouchListener(touchListener)
        playerTexture.setOnTouchListener(touchListener)
        playerSurface.isFocusable = false
        playerSurface.isFocusableInTouchMode = false
        playerTexture.isFocusable = false
        playerTexture.isFocusableInTouchMode = false
    }

    private fun handleVideoTap() {
        if (isPhonePortrait()) return
        when (uiState) {
            UiState.FULLSCREEN -> setUiState(UiState.BANNER)
            UiState.BANNER -> setUiState(UiState.FULLSCREEN)
            UiState.TRACK_PICKER -> setUiState(UiState.BANNER)
            UiState.TV_GUIDE, UiState.LANGUAGE_PICKER -> {
                if (isSearchMode) {
                    hideSoftKeyboard()
                    isSearchMode = false
                }
                setUiState(UiState.FULLSCREEN)
            }
            else -> Unit
        }
    }

    private fun showGestureOsd(label: String) {
        mainHandler.removeCallbacks(hideGestureOsdRunnable)
        gestureOsd.text = label
        gestureOsd.visibility = View.VISIBLE
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!isTvDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            currentChannel != null && uiState != UiState.SETUP && !isFinishing
        ) {
            enterPipMode()
        }
    }

    private fun enterPipMode() {
        if (isTvDevice || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val ratio = if (videoWidth > 0 && videoHeight > 0) {
            val r = (videoWidth.toFloat() * videoPixelRatio) / videoHeight.toFloat()
            val clamped = r.coerceIn(0.45f, 2.35f)
            Rational((clamped * 100).roundToInt(), 100)
        } else {
            Rational(16, 9)
        }
        try {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(ratio)
                .build()
            enterPictureInPictureMode(params)
        } catch (_: Exception) {
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            setUiState(UiState.FULLSCREEN)
            recIndicator.visibility = View.GONE
            toastBadge.visibility = View.GONE
            digitOsd.visibility = View.GONE
            gestureOsd.visibility = View.GONE
        } else if (recorder.isRecording()) {
            recIndicator.visibility = View.VISIBLE
        }
        updateVideoSurfaceAndBlur()
        rootContainer.post {
            applyResponsiveLayout()
            applyAspectRatio()
            refreshPortraitOrOverlayVisibility()
        }
    }

    private fun applyAccentTheme(color: Int) {
        val glass = settings.effectiveLiquidGlass()
        menuAdapter.setLiquidGlass(glass)
        channelAdapter.setLiquidGlass(glass)
        trackPickerAdapter.setLiquidGlass(glass)
        menuAdapter.setAccentColor(color)
        channelAdapter.setAccentColor(color)
        trackPickerAdapter.setAccentColor(color)
        settingsOverlay.applyAccent(color)
        numberPadOverlay.applyAccent(color)

        val d = resources.displayMetrics.density
        val sqRadius = 13f * d
        val strokePx = (1f * d).roundToInt().coerceAtLeast(1)
        val normalBg = Color.parseColor("#24FFFFFF")
        listOf(
            btnBannerPrevChannel, btnBannerNextChannel, btnBannerNearby,
            btnBannerGuide, btnBannerQuality, btnBannerAudio, btnBannerResize, btnBannerNumPad, btnBannerPip, btnBannerInfo,
            btnBannerPauseResume, btnBannerFav, btnBannerRecord, btnPortraitFullscreen
        ).forEach { btn ->
            btn.background = AccentStyler.squareButtonBackground(
                color,
                sqRadius,
                strokePx,
                normalBg,
                liquidGlass = glass
            )
        }
        val iconTint = AccentStyler.pillTextColor(color)
        listOf(
            btnBannerPrevChannel, btnBannerNextChannel, btnBannerNearby,
            btnBannerGuide, btnBannerQuality, btnBannerAudio, btnBannerResize, btnBannerNumPad, btnBannerPip, btnBannerInfo,
            btnBannerPauseResume, btnPortraitFullscreen
        ).forEach { btn ->
            btn.imageTintList = iconTint
        }
        val chipRadius = 15f * d
        listOf(chipFilterAll, chipFilterFav, chipFilterHd).forEach { chip ->
            chip.background = AccentStyler.pillBackground(color, chipRadius, normalBg, liquidGlass = glass)
            chip.setTextColor(AccentStyler.pillTextColor(color))
        }
        updateFilterChipSelection()
        btnVoiceSearch.background = AccentStyler.pillBackground(color, 21f * d, normalBg, liquidGlass = glass)
        btnVoiceSearch.imageTintList = iconTint
        btnPortraitVoiceSearch.background = AccentStyler.pillBackground(color, 21f * d, normalBg, liquidGlass = glass)
        btnPortraitVoiceSearch.imageTintList = iconTint
        setupOverlay.applyAccent(color)
        liveEventsOverlay.applyTheme(glass, color)
        updateBannerLabels()
    }

    private fun applyBackgroundOpacity(percent: Int) {
        val glass = settings.effectiveLiquidGlass()
        val accent = AccentStyler.parseColor(settings.effectiveAccentHex())
        val d = resources.displayMetrics.density
        val strokePx = (1f * d).roundToInt().coerceAtLeast(1)

        leftMenuContainer.background = AccentStyler.glassPanelDrawable(
            opacityPercent = percent,
            cornerRadiiPx = AccentStyler.uniformRadii(22f * d),
            strokePx = strokePx,
            liquidGlass = glass,
            accentColor = accent
        )
        channelListContainer.background = AccentStyler.glassPanelDrawable(
            opacityPercent = percent,
            cornerRadiiPx = AccentStyler.uniformRadii(24f * d),
            strokePx = strokePx,
            liquidGlass = glass,
            accentColor = accent
        )
        bannerContainer.background = AccentStyler.glassPanelDrawable(
            opacityPercent = percent,
            cornerRadiiPx = AccentStyler.uniformRadii(24f * d),
            strokePx = strokePx,
            liquidGlass = glass,
            accentColor = accent
        )
        trackPickerContainer.background = AccentStyler.glassPanelDrawable(
            opacityPercent = percent,
            cornerRadiiPx = AccentStyler.uniformRadii(20f * d),
            strokePx = strokePx,
            liquidGlass = glass,
            accentColor = accent
        )
        portraitBrowserContainer.background = AccentStyler.glassPanelDrawable(
            opacityPercent = percent,
            cornerRadiiPx = AccentStyler.topRadii(20f * d),
            strokePx = strokePx,
            liquidGlass = glass,
            accentColor = accent
        )
        settingsOverlay.applyTheme(glass, percent, accent)
        setupOverlay.applyTheme(glass, percent, accent)
        numberPadOverlay.applyTheme(glass, percent, accent)
        liveEventsOverlay.applyTheme(glass, accent, percent)

        if (!glass) {
            val alpha = ((percent.coerceIn(0, 100) / 100f) * 255f).roundToInt().coerceIn(0, 255)
            val classic = Color.argb(alpha, 7, 10, 14)
            toastBadge.setBackgroundColor(classic.takeIf { percent > 0 } ?: Color.parseColor("#CC0B0E13"))
            digitOsd.setBackgroundColor(Color.parseColor("#D90B0E13"))
            gestureOsd.setBackgroundColor(Color.parseColor("#CC0B0E13"))
            recIndicator.setBackgroundColor(Color.parseColor("#D9B71C1C"))
        } else {
            val osdBg = AccentStyler.glassPanelDrawable(
                opacityPercent = percent.coerceAtLeast(35),
                cornerRadiiPx = AccentStyler.uniformRadii(14f * d),
                strokePx = strokePx,
                liquidGlass = true,
                accentColor = accent
            )
            toastBadge.background = osdBg.constantState?.newDrawable()?.mutate() ?: osdBg
            digitOsd.background = osdBg.constantState?.newDrawable()?.mutate() ?: osdBg
            gestureOsd.background = osdBg.constantState?.newDrawable()?.mutate() ?: osdBg
            recIndicator.setBackgroundResource(R.drawable.bg_glass_rec)
        }
    }

    private fun toggleChameleonMode() {
        val nextEnabled = !settings.chameleonEnabled
        val pm = packageManager
        val defaultComp = ComponentName(this, "app.cnctv.LauncherDefault")
        val liveTvComp = ComponentName(this, "app.cnctv.LauncherLiveTv")
        try {
            pm.setComponentEnabledSetting(
                defaultComp,
                if (nextEnabled) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            pm.setComponentEnabledSetting(
                liveTvComp,
                if (nextEnabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
            settings.chameleonEnabled = nextEnabled
            showToast(
                if (nextEnabled) "Launcher identity set to 'Live TV'"
                else "Launcher identity set to 'cnc tv'"
            )
        } catch (e: Exception) {
            showToast("Launcher update failed: ${e.message ?: "unsupported"}")
        }
    }

    private fun setupAdapters() {
        menuAdapter = MenuAdapter { item -> onMenuItemSelected(item) }
        menuRecyclerView.layoutManager = LinearLayoutManager(this)
        menuRecyclerView.setItemViewCacheSize(24)
        menuRecyclerView.itemAnimator = null
        menuRecyclerView.adapter = menuAdapter

        channelAdapter = ChannelAdapter(
            thumbLoader = thumbLoader,
            onChannelClick = { ch ->
                tuneChannel(ch, preferredLangOverride())
                if (!isPhonePortrait()) {
                    setUiState(UiState.BANNER)
                }
            },
            onChannelLongClick = { ch ->
                val added = settings.toggleFavourite(ch.normalizedName)
                channelAdapter.updateState(currentChannel?.normalizedName, settings.favourites)
                updateBannerLabels()
                showToast(if (added) "Added to My Favourites" else "Removed from My Favourites")
            }
        )
        channelRecyclerView.layoutManager = LinearLayoutManager(this)
        channelRecyclerView.setItemViewCacheSize(24)
        channelRecyclerView.itemAnimator = null
        channelRecyclerView.adapter = channelAdapter
        channelRecyclerView.setItemViewCacheSize(24)
        channelRecyclerView.recycledViewPool.setMaxRecycledViews(0, 24)
        menuRecyclerView.setItemViewCacheSize(24)
        menuRecyclerView.recycledViewPool.setMaxRecycledViews(0, 24)

        portraitRecyclerView.layoutManager = LinearLayoutManager(this)
        portraitRecyclerView.setItemViewCacheSize(24)
        portraitRecyclerView.itemAnimator = null
        portraitRecyclerView.adapter = menuAdapter

        topEventsAdapter = LiveEventAdapter(
            thumbLoader = thumbLoader,
            channelsProvider = {
                ChannelZapNavigator.visiblePool(allChannels, allChannels, settings.excludedLanguages)
            },
            showProviderBadge = true,
            compactWidthDp = 168,
            onEventClick = { ev -> playLiveEvent(ev) }
        )
        portraitTopEventsRecycler.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        portraitTopEventsRecycler.itemAnimator = null
        portraitTopEventsRecycler.adapter = topEventsAdapter
        portraitTopEventsSeeAll.setOnClickListener { setUiState(UiState.LIVE_EVENTS) }

        trackPickerAdapter = SimplePillAdapter(
            onItemClick = { item -> onTrackPickerSelected(item) }
        )
        trackPickerRecyclerView.layoutManager = LinearLayoutManager(this)
        trackPickerRecyclerView.setItemViewCacheSize(16)
        trackPickerRecyclerView.itemAnimator = null
        trackPickerRecyclerView.adapter = trackPickerAdapter
    }

    private fun setupBannerActions() {
        val bannerButtons = listOf(
            btnBannerPrevChannel, btnBannerNextChannel, btnBannerNearby,
            btnBannerGuide, btnBannerInfo, btnBannerQuality, btnBannerAudio, btnBannerResize,
            btnBannerNumPad, btnBannerPip, btnBannerPauseResume, btnBannerFav, btnBannerRecord
        )
        bannerButtons.forEach { btn ->
            btn.setOnFocusChangeListener { v, hasFocus ->
                if (hasFocus) lastBannerFocusedViewId = v.id
            }
        }
        btnBannerPrevChannel.setOnClickListener {
            lastBannerFocusedViewId = it.id
            zapBy(-1)
            resetBannerAutoHide()
        }
        btnBannerNextChannel.setOnClickListener {
            lastBannerFocusedViewId = it.id
            zapBy(+1)
            resetBannerAutoHide()
        }
        btnBannerGuide.setOnClickListener {
            lastBannerFocusedViewId = it.id
            setUiState(UiState.TV_GUIDE)
        }
        btnBannerNearby.setOnClickListener {
            lastBannerFocusedViewId = it.id
            openNearbyChannels()
        }
        btnBannerInfo.visibility = View.VISIBLE
        btnBannerInfo.setOnClickListener {
            lastBannerFocusedViewId = it.id
            openSourcesPicker()
        }
        btnBannerQuality.setOnClickListener {
            lastBannerFocusedViewId = it.id
            openQualityPicker()
        }
        btnBannerAudio.setOnClickListener {
            lastBannerFocusedViewId = it.id
            openLanguagesPicker()
        }
        btnBannerResize.setOnClickListener {
            lastBannerFocusedViewId = it.id
            cycleAspectMode()
            resetBannerAutoHide()
        }
        chipFilterAll.setOnClickListener {
            openChannelList(FilterMode.All, "All Channels", fromLang = false)
        }
        chipFilterFav.setOnClickListener {
            openChannelList(FilterMode.Favourites, "My Favourites", fromLang = false)
        }
        chipFilterHd.setOnClickListener {
            openChannelList(FilterMode.HdChannels, "HD Channels", fromLang = false)
        }
        btnBannerFav.setOnClickListener {
            lastBannerFocusedViewId = it.id
            val ch = currentChannel ?: return@setOnClickListener
            val added = settings.toggleFavourite(ch.normalizedName)
            updateBannerLabels()
            channelAdapter.updateState(ch.normalizedName, settings.favourites)
            showToast(if (added) "Added to My Favourites" else "Removed from My Favourites")
            resetBannerAutoHide()
        }
        btnBannerNumPad.setOnClickListener {
            lastBannerFocusedViewId = it.id
            setUiState(UiState.NUM_PAD)
        }
        btnBannerPip.setOnClickListener {
            lastBannerFocusedViewId = it.id
            enterPipMode()
        }
        btnBannerRecord.setOnClickListener {
            lastBannerFocusedViewId = it.id
            toggleRecording()
        }
        btnBannerPauseResume.setOnClickListener {
            lastBannerFocusedViewId = it.id
            togglePauseResumePlayback()
        }
    }

    private fun togglePauseResumePlayback() {
        val paused = playerManager.togglePauseResume()
        updateBannerLabels()
        resetBannerAutoHide()
        showToast(if (paused) "Paused" else "Resuming")
    }

    private fun toggleRecording() {
        if (recorder.isRecording()) {
            recorder.stop()
            updateBannerLabels()
            return
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingRecordAfterPermission = true
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_STORAGE_PERM)
            return
        }
        val snap = playerManager.getActiveStreamSnapshot()
        if (snap == null) {
            showToast("No active channel to record")
            return
        }
        showToast("Starting recording...")
        recorder.start(snap.channel, snap.candidate)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_AUDIO_PERM && pendingVoiceSearchAfterPermission) {
            pendingVoiceSearchAfterPermission = false
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                startInAppSpeechRecognizer()
            } else {
                focusSearchWithKeyboardFallback("Allow microphone access or use your remote/keyboard mic")
            }
            return
        }
        if (requestCode == REQ_STORAGE_PERM && pendingRecordAfterPermission) {
            pendingRecordAfterPermission = false
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                toggleRecording()
            } else {
                showToast("Storage permission needed — please allow Files permission in App Settings")
                if (!shouldShowRequestPermissionRationale(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                    try {
                        startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", packageName, null)
                            )
                        )
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun setupSearchInput() {
        btnVoiceSearch.setOnClickListener { launchVoiceSearch() }
        btnPortraitVoiceSearch.setOnClickListener { launchVoiceSearch() }
        searchEditText.setOnEditorActionListener { _, _, _ ->
            val q = searchEditText.text?.toString()?.trim().orEmpty()
            hideSoftKeyboard()
            if (q.isNotEmpty()) {
                isSearchMode = false
                openChannelList(FilterMode.Search(q), "Search: $q", fromLang = false)
            }
            true
        }
        val searchWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                pendingSearchRunnable?.let { mainHandler.removeCallbacks(it) }
                if (!isSearchMode) return
                val query = s?.toString()?.trim().orEmpty()
                if (query.isEmpty()) {
                    searchPreviewResults = emptyList()
                    menuAdapter.submitList(emptyList())
                    return
                }
                val task = Runnable {
                    if (!isSearchMode) return@Runnable
                    applyInstantSearchPreview(query, focusFirstResult = false)
                }
                pendingSearchRunnable = task
                mainHandler.postDelayed(task, 100L)
            }
        }
        searchEditText.addTextChangedListener(searchWatcher)
        portraitSearchEditText.addTextChangedListener(searchWatcher)
        portraitSearchEditText.setOnEditorActionListener { _, _, _ ->
            val q = portraitSearchEditText.text?.toString()?.trim().orEmpty()
            hideSoftKeyboard()
            if (q.isNotEmpty()) {
                isSearchMode = false
                openChannelList(FilterMode.Search(q), "Search: $q", fromLang = false)
            }
            true
        }
    }

    private fun activeSearchEditText(): EditText =
        if (isPhonePortrait()) portraitSearchEditText else searchEditText

    private fun openSearchUi(clearList: Boolean = false) {
        if (uiState != UiState.TV_GUIDE) {
            setUiState(UiState.TV_GUIDE)
        }
        isSearchMode = true
        mainHandler.removeCallbacks(hideTvGuideRunnable)
        if (isPhonePortrait()) {
            leftMenuContainer.visibility = View.GONE
            searchBarContainer.visibility = View.GONE
            portraitBrowserContainer.visibility = View.VISIBLE
            portraitSearchContainer.visibility = View.VISIBLE
            portraitTopEventsContainer.visibility = View.GONE
        } else {
            portraitBrowserContainer.visibility = View.GONE
            portraitSearchContainer.visibility = View.GONE
            leftMenuContainer.visibility = View.VISIBLE
            searchBarContainer.visibility = View.VISIBLE
        }
        if (clearList) {
            searchPreviewResults = emptyList()
            menuAdapter.submitList(emptyList())
        }
    }

    private fun applyInstantSearchPreview(query: String, focusFirstResult: Boolean) {
        val results = repository.filterChannels(
            channels = allChannels,
            filterMode = FilterMode.Search(query),
            excludedLanguages = settings.excludedLanguages,
            favourites = settings.favourites,
            recentNames = settings.recentlyViewed
        )
        searchPreviewResults = results
        val searchItems = results.take(40).map { ch ->
            MenuItem("search_ch:${ch.normalizedName}", ch.name, iconForCategory(ch.category), "${ch.number}")
        }
        menuAdapter.submitList(searchItems)
        if (focusFirstResult && searchItems.isNotEmpty()) {
            val rv = if (isPhonePortrait()) portraitRecyclerView else menuRecyclerView
            rv.post {
                if (isSearchMode) {
                    rv.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                }
            }
        }
    }

    private fun buildVoiceRecognitionIntent(): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.voice_search_prompt))
        }

    private fun launchVoiceSearch() {
        openSearchUi(clearList = false)
        cancelInAppSpeechRecognizer()
        hideSoftKeyboard()

        val intent = buildVoiceRecognitionIntent()
        val hasSystemRecognizerActivity = try {
            intent.resolveActivity(packageManager) != null
        } catch (_: Throwable) {
            false
        }
        if (hasSystemRecognizerActivity) {
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQ_VOICE_SEARCH)
                return
            } catch (_: ActivityNotFoundException) {
                // Fall through to in-app SpeechRecognizer / Fire TV remote mic fallback
            } catch (_: SecurityException) {
                // Fall through to in-app SpeechRecognizer / Fire TV remote mic fallback
            } catch (_: Exception) {
                // Fall through to in-app SpeechRecognizer / Fire TV remote mic fallback
            }
        }

        val canUseInAppRecognizer = try {
            SpeechRecognizer.isRecognitionAvailable(this)
        } catch (_: Throwable) {
            false
        }
        if (canUseInAppRecognizer) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startInAppSpeechRecognizer()
            } else {
                pendingVoiceSearchAfterPermission = true
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO_PERM)
            }
            return
        }

        // Fire TV Stick / AOSP devices without third-party speech APIs:
        // open the keyboard where the Alexa / remote microphone key works natively.
        focusSearchWithKeyboardFallback("Press the mic button on your remote or keyboard to speak")
    }

    private fun startInAppSpeechRecognizer() {
        cancelInAppSpeechRecognizer()
        try {
            val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer = recognizer
            isVoiceListening = true
            updateVoiceButtonListeningState(true)
            showToast("Listening… Speak channel name")
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    updateVoiceButtonListeningState(false)
                }

                override fun onError(error: Int) {
                    val wasListening = isVoiceListening
                    cancelInAppSpeechRecognizer()
                    if (!wasListening) return
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> showToast("Didn't catch that — try again")
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> showToast("Voice search needs an internet connection")
                        else -> focusSearchWithKeyboardFallback("Press the mic button on your remote or keyboard to speak")
                    }
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val spoken = matches?.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                    cancelInAppSpeechRecognizer()
                    if (spoken.isNotEmpty()) {
                        handleSpokenQuery(spoken, forcePlay = false)
                    } else {
                        showToast("Didn't catch that — try again")
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull { it.isNotBlank() }
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotEmpty() && isSearchMode) {
                        val box = activeSearchEditText()
                        box.setText(partial)
                        box.setSelection(partial.length)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            val listenIntent = buildVoiceRecognitionIntent().apply {
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }
            recognizer.startListening(listenIntent)
        } catch (_: Throwable) {
            cancelInAppSpeechRecognizer()
            focusSearchWithKeyboardFallback("Press the mic button on your remote or keyboard to speak")
        }
    }

    private fun cancelInAppSpeechRecognizer() {
        isVoiceListening = false
        updateVoiceButtonListeningState(false)
        speechRecognizer?.let { r ->
            try {
                r.cancel()
            } catch (_: Throwable) {
            }
            try {
                r.destroy()
            } catch (_: Throwable) {
            }
        }
        speechRecognizer = null
    }

    private fun updateVoiceButtonListeningState(listening: Boolean) {
        val alpha = if (listening) 0.65f else 1f
        val tint = if (listening) ColorStateList.valueOf(Color.parseColor("#FF5252")) else null
        if (::btnVoiceSearch.isInitialized) {
            btnVoiceSearch.alpha = alpha
            if (tint != null) {
                btnVoiceSearch.imageTintList = tint
            }
        }
        if (::btnPortraitVoiceSearch.isInitialized) {
            btnPortraitVoiceSearch.alpha = alpha
            if (tint != null) {
                btnPortraitVoiceSearch.imageTintList = tint
            }
        }
        if (!listening && ::settings.isInitialized) {
            val accent = AccentStyler.parseColor(settings.effectiveAccentHex())
            val iconTint = AccentStyler.pillTextColor(accent)
            if (::btnVoiceSearch.isInitialized) btnVoiceSearch.imageTintList = iconTint
            if (::btnPortraitVoiceSearch.isInitialized) btnPortraitVoiceSearch.imageTintList = iconTint
        }
    }

    private fun focusSearchWithKeyboardFallback(message: String) {
        openSearchUi(clearList = false)
        val box = activeSearchEditText()
        box.requestFocus()
        box.post {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(box, InputMethodManager.SHOW_IMPLICIT)
        }
        showToast(message)
    }

    private fun handleVoiceOrSearchIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action ?: return
        val isPlayAction = action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH
        val isSearchAction = action == Intent.ACTION_SEARCH || action == ACTION_GMS_SEARCH
        if (!isPlayAction && !isSearchAction) return

        val query = sequenceOf(
            intent.getStringExtra(SearchManager.QUERY),
            intent.getStringExtra(MediaStore.EXTRA_MEDIA_TITLE),
            intent.getStringExtra(Intent.EXTRA_TEXT)
        ).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()

        // Clear action so configuration changes/recreation won't re-trigger the command
        intent.action = Intent.ACTION_MAIN
        if (query.isNotEmpty()) {
            handleSpokenQuery(query, forcePlay = isPlayAction)
        } else {
            launchVoiceSearch()
        }
    }

    private fun handleSpokenQuery(rawText: String, forcePlay: Boolean) {
        val cleanedRaw = rawText.trim()
        if (cleanedRaw.isEmpty()) return
        if (allChannels.isEmpty()) {
            pendingVoiceCommand = PendingVoiceCommand(cleanedRaw, forcePlay)
            showToast("Searching once channels load…")
            return
        }
        pendingVoiceCommand = null
        val parsed = VoiceCommandParser.parse(cleanedRaw, defaultToPlay = forcePlay)
        if (parsed.channelNumber != null) {
            val match = allChannels.firstOrNull { it.number == parsed.channelNumber }
            if (match != null) {
                isSearchMode = false
                hideSoftKeyboard()
                tuneChannel(match, preferredLangOverride())
                if (!isPhonePortrait()) setUiState(UiState.BANNER)
                showToast("Playing ${match.number}. ${match.name}")
                return
            }
        }
        val query = parsed.query.ifBlank { cleanedRaw }
        if (parsed.action == ParsedVoiceCommand.Action.PLAY) {
            val matches = repository.filterChannels(
                channels = allChannels,
                filterMode = FilterMode.Search(query),
                excludedLanguages = settings.excludedLanguages,
                favourites = settings.favourites,
                recentNames = settings.recentlyViewed
            )
            val normQ = query.lowercase(Locale.ROOT)
            val best = matches.firstOrNull { it.name.equals(query, ignoreCase = true) }
                ?: matches.firstOrNull { it.normalizedName.equals(normQ, ignoreCase = true) }
                ?: matches.firstOrNull { it.name.lowercase(Locale.ROOT).startsWith(normQ) }
                ?: matches.firstOrNull()
            if (best != null) {
                isSearchMode = false
                hideSoftKeyboard()
                activeFilterMode = FilterMode.Search(query)
                activeFilterLabel = "Search: $query"
                activeZapList = matches
                tuneChannel(best, preferredLangOverride())
                if (!isPhonePortrait()) setUiState(UiState.BANNER)
                showToast("Playing ${best.name}")
                return
            }
            showToast("No channel found for \"$query\"")
        }

        openSearchUi(clearList = false)
        pendingSearchRunnable?.let { mainHandler.removeCallbacks(it) }
        val box = activeSearchEditText()
        box.setText(query)
        box.setSelection(query.length)
        pendingSearchRunnable?.let { mainHandler.removeCallbacks(it) }
        applyInstantSearchPreview(query, focusFirstResult = true)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VOICE_SEARCH && resultCode == RESULT_OK) {
            val matches = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
            if (spoken.isNotEmpty()) {
                handleSpokenQuery(spoken, forcePlay = false)
            }
        }
    }

    private fun hideSoftKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(searchEditText.windowToken, 0)
        imm?.hideSoftInputFromWindow(portraitSearchEditText.windowToken, 0)
    }

    private fun showLoadingBackdrop(channel: Channel?, status: String, showSpinner: Boolean = true) {
        hasVideoFrameVisible = false
        loadingOverlay.animate().cancel()
        loadingOverlay.alpha = 1f
        loadingOverlay.visibility = View.VISIBLE
        loadingSpinner.visibility = if (showSpinner) View.VISIBLE else View.GONE
        loadingStatusText.text = status
        if (channel != null) {
            loadingChannelName.text = ChannelZapNavigator.formatBannerTitle(channel)
            if (channel.poster.isNotBlank()) {
                loadingChannelThumb.visibility = View.VISIBLE
                val logoPadPx = (8f * resources.displayMetrics.density).toInt()
                thumbLoader.load(
                    imageView = loadingChannelThumb,
                    url = channel.poster,
                    reqWidth = 320,
                    reqHeight = 180,
                    logoPaddingPx = logoPadPx
                )
            } else {
                loadingChannelThumb.visibility = View.GONE
            }
        } else {
            loadingChannelName.text = "cnc tv"
            loadingChannelThumb.visibility = View.GONE
        }
        updateLoadingCardPosition()
    }

    private fun updateLoadingCardPosition() {
        val d = resources.displayMetrics.density
        val lp = loadingCard.layoutParams as? FrameLayout.LayoutParams
        if (lp != null && (lp.bottomMargin != 0 || lp.topMargin != 0)) {
            lp.bottomMargin = 0
            lp.topMargin = 0
            loadingCard.layoutParams = lp
        }
        val totalH = if (rootContainer.height > 0) rootContainer.height else resources.displayMetrics.heightPixels
        val cardH = if (loadingCard.height > 0) loadingCard.height else (196f * d).roundToInt()
        val portrait = isPhonePortrait()
        val targetTranslationY = when {
            portrait -> {
                val videoH = portraitVideoHeightPx()
                val desiredCenterY = (videoH / 2f).coerceAtLeast(cardH / 2f + 8f * d)
                desiredCenterY - (totalH / 2f)
            }
            bannerContainer.visibility == View.VISIBLE -> {
                val bannerH = if (bannerContainer.height > 0) bannerContainer.height else (128f * d).roundToInt()
                val bannerBottomMargin = (bannerContainer.layoutParams as? FrameLayout.LayoutParams)?.bottomMargin
                    ?: (20f * d).roundToInt()
                val bannerTop = (totalH - bannerH - bannerBottomMargin).coerceAtLeast(cardH)
                val minCenterY = cardH / 2f + 16f * d
                val desiredCenterY = (bannerTop / 2f).coerceAtLeast(minCenterY)
                desiredCenterY - (totalH / 2f)
            }
            else -> 0f
        }
        if (loadingCard.translationY != targetTranslationY) {
            loadingCard.translationY = targetTranslationY
        }
        val spinnerTranslationY = if (portrait) {
            (portraitVideoHeightPx() / 2f) - (totalH / 2f)
        } else {
            0f
        }
        if (bufferingSpinner.translationY != spinnerTranslationY) {
            bufferingSpinner.translationY = spinnerTranslationY
        }
    }

    private fun hideLoadingBackdrop() {
        hasVideoFrameVisible = true
        channelFailedShowing = false
        hideErrorToast()
        bufferingSpinner.visibility = View.GONE
        if (loadingOverlay.visibility != View.VISIBLE) return
        loadingOverlay.animate()
            .alpha(0f)
            .setDuration(50L)
            .withEndAction {
                if (hasVideoFrameVisible) {
                    loadingOverlay.visibility = View.GONE
                    loadingOverlay.alpha = 1f
                }
            }
            .start()
    }

    private fun loadCatalogsOnStartup() {
        if (uiState != UiState.SETUP) {
            showLoadingBackdrop(null, "Loading channels...", showSpinner = true)
        }
        bgExecutor.execute {
            val cached = repository.loadCachedCatalogs()
            val hasCache = cached.isNotEmpty()
            bgExecutor.execute {
                val cachedEvents = liveEventsRepo.loadCached()
                mainHandler.post {
                    if (cachedEvents.isNotEmpty() && settings.manifestHasLiveEvents) {
                        cachedTopLiveEvents = buildInterleavedTopEvents(cachedEvents)
                        updatePortraitTopEventsVisibility()
                    }
                }
            }
            mainHandler.post {
                if (hasCache) {
                    applyLoadedChannels(cached, autoTuneIfIdle = true)
                }
                val activeManifestKey = if (settings.mainManifestEnabled) settings.manifestUrls.joinToString("\n") else "OFF"
                val manifestSwitched = activeManifestKey.isNotEmpty() &&
                    settings.lastSyncedManifestKey.isNotEmpty() &&
                    settings.lastSyncedManifestKey != activeManifestKey
                val needsSchemaUpdate = settings.catalogSchemaVersion < 8
                val needsRefresh = manifestSwitched || needsSchemaUpdate || CatalogRepository.shouldRefresh(
                    nowMs = System.currentTimeMillis(),
                    lastSyncMs = settings.lastSyncMs,
                    interval = settings.refreshInterval,
                    hasCache = hasCache
                )
                val hasAnySource = settings.effectiveManifestUrls().isNotEmpty() ||
                    settings.buildPlaylistConfig().hasAnyEnabled()
                if (hasAnySource) {
                    if (manifestSwitched) {
                        onManifestLinksChanged()
                    } else if (hasCache) {
                        // Start automatic background refresh right away so all playlists update within 20s
                        pendingStartupRefresh = true
                        mainHandler.removeCallbacks(startupRefreshRunnable)
                        mainHandler.postDelayed(startupRefreshRunnable, 500L)
                    } else {
                        triggerManifestRefresh(showFeedback = true, pruneRemovedChannels = true)
                    }
                }
            }
        }
    }

    private fun onManifestLinksChanged() {
        settings.manifestHasLiveEvents = false
        cachedTopLiveEvents = emptyList()
        updatePortraitTopEventsVisibility()
        playerManager.resetFailoverHealth()
        liveEventsOverlay.invalidateAndRefresh(forceFetchNow = false)
        if (uiState == UiState.TV_GUIDE && !isSearchMode) renderTvGuideMenu()
        val urls = settings.effectiveManifestUrls()
        val playlistConfig = settings.buildPlaylistConfig()
        if (urls.isEmpty() && !playlistConfig.hasAnyEnabled()) {
            clearAllChannelsAndStop("All sources turned off — guide cleared")
            return
        }
        triggerManifestRefresh(showFeedback = true, resetForNewManifest = true)
    }

    private fun onExtraPlaylistsChanged() {
        val urls = settings.effectiveManifestUrls()
        val playlistConfig = settings.buildPlaylistConfig()
        if (urls.isEmpty() && !playlistConfig.hasAnyEnabled()) {
            clearAllChannelsAndStop("All playlists turned off — guide cleared")
            return
        }
        playerManager.resetFailoverHealth()
        triggerManifestRefresh(showFeedback = true, pruneRemovedChannels = true)
    }

    private fun clearAllChannelsAndStop(message: String) {
        File(filesDir, "catalog_cache.json").delete()
        playerManager.stopForBackground()
        rawLoadedChannels = emptyList()
        allChannels = emptyList()
        activeZapList = emptyList()
        currentChannel = null
        selectedCategory = null
        activeFilterMode = FilterMode.All
        activeFilterLabel = "All"
        settings.manifestHasLiveEvents = false
        cachedTopLiveEvents = emptyList()
        updatePortraitTopEventsVisibility()
        channelAdapter.submit(emptyList(), null, settings.favourites)
        renderTvGuideMenu()
        settingsOverlay.refreshValuesIfVisible()
        showToast(message)
    }

    private fun refreshZeeTokensAndPlaylists() {
        showToast("Refreshing Zee tokens & playlists...")
        bgExecutor.execute {
            app.cnctv.data.playlist.ZeeRepository.clearTokenCache()
            val count = app.cnctv.data.playlist.ZeeRepository.refreshTokenCache(force = true).size
            mainHandler.post {
                showToast(if (count > 0) "Refreshed $count Zee tokens — syncing..." else "Token feed unavailable — syncing playlists...")
                triggerManifestRefresh(showFeedback = true, pruneRemovedChannels = true)
            }
        }
    }

    private fun triggerManifestRefresh(
        showFeedback: Boolean,
        resetForNewManifest: Boolean = false,
        pruneRemovedChannels: Boolean = false
    ) {
        val urls = settings.effectiveManifestUrls()
        val manifestKey = if (settings.mainManifestEnabled) urls.joinToString("\n") else "OFF"
        val playlistConfig = settings.buildPlaylistConfig()
        if (urls.isEmpty() && !playlistConfig.hasAnyEnabled()) {
            clearAllChannelsAndStop("All playlists turned off — guide cleared")
            return
        }
        if (showFeedback) {
            showToast(
                when {
                    resetForNewManifest -> "Source changed — syncing..."
                    pruneRemovedChannels -> "Updating playlists..."
                    else -> "Syncing channels..."
                }
            )
        }
        val allowPartialFailover = (urls.isEmpty() && playlistConfig.hasAnyEnabled()) ||
            ((resetForNewManifest || pruneRemovedChannels || allChannels.isEmpty()) && (urls.size > 1 || playlistConfig.hasAnyEnabled()))
        val syncStartedMs = System.currentTimeMillis()
        bgExecutor.execute {
            val supportsLiveEvents = if (urls.isNotEmpty()) liveEventsRepo.hasLiveEventsSupport(urls) else false
            val res = repository.refreshFromManifests(
                manifestUrls = urls,
                allowPartial = allowPartialFailover,
                extraPlaylists = playlistConfig
            )
            mainHandler.post {
                settings.manifestHasLiveEvents = supportsLiveEvents
                res.onSuccess { fresh ->
                    settings.lastSyncMs = System.currentTimeMillis()
                    settings.catalogSchemaVersion = 8
                    settings.lastSyncedManifestKey = manifestKey
                    if (resetForNewManifest) {
                        thumbLoader.clear()
                        currentChannel = null
                        selectedCategory = null
                        activeFilterMode = FilterMode.All
                        activeFilterLabel = "All"
                        liveEventsOverlay.invalidateAndRefresh(forceFetchNow = supportsLiveEvents)
                    } else if (pruneRemovedChannels) {
                        val curKey = currentChannel?.normalizedName
                        if (curKey != null && fresh.none { it.normalizedName == curKey }) {
                            playerManager.stopForBackground()
                            currentChannel = null
                        }
                        if (selectedCategory != null && fresh.none { it.category.equals(selectedCategory, ignoreCase = true) }) {
                            selectedCategory = null
                            activeFilterMode = FilterMode.All
                            activeFilterLabel = "All"
                        }
                    } else if (supportsLiveEvents) {
                        liveEventsOverlay.refreshAsync(force = true)
                    }
                    applyLoadedChannels(fresh, autoTuneIfIdle = currentChannel == null)
                    renderTvGuideMenu()
                    settingsOverlay.refreshValuesIfVisible()
                    if (showFeedback) {
                        val secs = ((System.currentTimeMillis() - syncStartedMs) / 100L) / 10.0
                        showToast("Synced ${fresh.size} channels in ${secs}s")
                    }
                }.onFailure { err ->
                    if (uiState == UiState.TV_GUIDE && !isSearchMode) renderTvGuideMenu()
                    if (showFeedback) showToast("Sync failed: ${err.message ?: "Network error"}")
                }
            }
        }
    }

    private fun playLiveEvent(ev: LiveEvent) {
        if (ev.sources.isEmpty()) {
            showToast("No live stream link available for this event")
            return
        }
        val eventChannel = LiveEventsRepository.toPlayableChannel(ev)
        tuneChannel(eventChannel, preferredLangOverride())
        showToast("${ev.homeAbbr} vs ${ev.awayAbbr} · ${eventChannel.sources.size} link(s)")
        setUiState(if (isPhonePortrait()) UiState.FULLSCREEN else UiState.BANNER)
    }

    private fun buildInterleavedTopEvents(events: List<LiveEvent>): List<LiveEvent> {
        val sections = LiveEventsRepository.groupIntoSections(events)
        if (sections.isEmpty()) return emptyList()
        val result = ArrayList<LiveEvent>(20)
        var round = 0
        while (result.size < 20) {
            var addedAny = false
            for (sec in sections) {
                val ev = sec.events.getOrNull(round) ?: continue
                result.add(ev)
                addedAny = true
                if (result.size >= 20) break
            }
            if (!addedAny) break
            round++
        }
        return result
    }

    private fun updatePortraitTopEventsVisibility() {
        val shouldShow = isPhonePortrait() &&
            settings.manifestHasLiveEvents &&
            !isSearchMode &&
            (uiState == UiState.TV_GUIDE || uiState == UiState.FULLSCREEN || uiState == UiState.BANNER) &&
            cachedTopLiveEvents.isNotEmpty()
        portraitTopEventsContainer.visibility = if (shouldShow) View.VISIBLE else View.GONE
        if (shouldShow) {
            topEventsAdapter.submitList(cachedTopLiveEvents)
        }
    }

    private fun applyLoadedChannels(channels: List<Channel>, autoTuneIfIdle: Boolean) {
        rawLoadedChannels = channels
        val numbered = if (settings.sequentialChannelNumbers) {
            CatalogRepository.renumberSequentially(channels)
        } else {
            channels
        }
        allChannels = numbered
        currentChannel?.let { cur ->
            numbered.firstOrNull { it.normalizedName == cur.normalizedName }?.let { updated ->
                if (updated.number != cur.number) {
                    currentChannel = updated
                    updateBannerLabels()
                }
            }
        }
        activeZapList = repository.filterChannels(
            channels = allChannels,
            filterMode = activeFilterMode,
            excludedLanguages = settings.excludedLanguages,
            favourites = settings.favourites,
            recentNames = settings.recentlyViewed
        )
        if (uiState == UiState.TV_GUIDE && !isSearchMode) {
            val hadFocus = menuRecyclerView.focusedChild != null
            renderTvGuideMenu()
            if (!hadFocus) {
                scrollMenuToTopAndFocusFirst()
            }
        }
        if (uiState == UiState.CHANNEL_LIST) {
            val hadFocus = channelRecyclerView.focusedChild != null
            var nearbyTitle: String? = null
            val listToShow = if (isNearbyList) {
                val resolved = ChannelZapNavigator.nearbyPoolForSection(
                    activeList = activeZapList,
                    allChannels = allChannels,
                    excludedLanguages = settings.excludedLanguages,
                    isAllFilter = activeFilterMode is FilterMode.All
                )
                nearbyTitle = if (resolved.usedSection) {
                    "Nearby · $activeFilterLabel · ${resolved.channels.size}"
                } else {
                    "Nearby Channels · ${resolved.channels.size}"
                }
                resolved.channels.also { displayedNearbyList = it }
            } else {
                activeZapList
            }
            channelAdapter.submit(
                newChannels = listToShow,
                playingName = currentChannel?.normalizedName,
                favSet = settings.favourites,
                infiniteScroll = isNearbyList && listToShow.size > 1
            )
            if (nearbyTitle != null) {
                channelListHeader.text = nearbyTitle
                portraitHeaderTitle.text = nearbyTitle
            }
            if (hadFocus && !isPhonePortrait()) {
                val lm = channelRecyclerView.layoutManager as? LinearLayoutManager
                val focusIdx = (lm?.findFirstVisibleItemPosition() ?: 0).coerceAtLeast(0)
                channelRecyclerView.post {
                    if (uiState == UiState.CHANNEL_LIST && channelRecyclerView.focusedChild == null) {
                        channelRecyclerView.findViewHolderForAdapterPosition(focusIdx)?.itemView?.requestFocus()
                    }
                }
            }
        }
        val queuedVoice = pendingVoiceCommand
        if (queuedVoice != null && allChannels.isNotEmpty()) {
            pendingVoiceCommand = null
            handleSpokenQuery(queuedVoice.rawQuery, queuedVoice.forcePlay)
            return
        }
        val visibleChannels = ChannelZapNavigator.visiblePool(activeZapList, allChannels, settings.excludedLanguages)
        if (autoTuneIfIdle && settings.hasCompletedSetup && currentChannel == null && visibleChannels.isNotEmpty()) {
            val lastName = settings.lastChannelNormalizedName
            val initial = visibleChannels.firstOrNull { it.normalizedName == lastName } ?: visibleChannels.first()
            tuneChannel(initial, settings.preferredAudioLang.ifBlank { null })
        }
    }

    private fun renderTvGuideMenu() {
        isSearchMode = false
        menuBackIcon.visibility = View.GONE
        menuHeaderTitle.text = "TV Guide"
        menuSubtitle.visibility = View.GONE
        searchBarContainer.visibility = View.GONE
        portraitBackIcon.visibility = View.GONE
        portraitHeaderTitle.text = "TV Guide"
        portraitSearchContainer.visibility = View.GONE
        updatePortraitTopEventsVisibility()

        val categories = repository.buildCategories(
            channels = allChannels,
            excludedLanguages = settings.excludedLanguages,
            hiddenCategories = settings.hiddenCategories,
            categoryOrder = settings.categoryOrder
        )
        val items = ChannelZapNavigator.buildTvGuideIds(
            categories = categories,
            hasLiveEvents = settings.manifestHasLiveEvents
        ).map { key ->
            when (key) {
                "events" -> MenuItem(key, "Live Events", R.drawable.ic_live_events)
                "recent" -> MenuItem(key, "Recently Viewed", R.drawable.ic_recent)
                "all" -> MenuItem(key, "All", R.drawable.ic_all)
                "search" -> MenuItem(key, "Search", R.drawable.ic_search)
                "fav" -> MenuItem(key, "My Favourites", R.drawable.ic_heart)
                "hd" -> MenuItem(key, "HD Channels", R.drawable.ic_hd)
                "settings" -> MenuItem(key, "Settings", R.drawable.ic_settings)
                else -> {
                    val cat = key.removePrefix("cat:")
                    MenuItem(key, cat, iconForCategory(cat))
                }
            }
        }
        menuAdapter.submitList(items)
    }

    private fun renderLanguageMenu(category: String) {
        isSearchMode = false
        selectedCategory = category
        menuBackIcon.visibility = View.VISIBLE
        menuHeaderTitle.text = category
        menuSubtitle.visibility = View.VISIBLE
        searchBarContainer.visibility = View.GONE
        portraitBackIcon.visibility = View.VISIBLE
        portraitHeaderTitle.text = "$category · Language"
        portraitSearchContainer.visibility = View.GONE
        portraitTopEventsContainer.visibility = View.GONE

        val langs = repository.buildLanguagesForCategory(allChannels, category, settings.excludedLanguages)
        val items = ArrayList<MenuItem>(langs.size + 1)
        items.add(MenuItem("lang:All", "All Languages", R.drawable.ic_all))
        for (lang in langs) {
            items.add(MenuItem("lang:$lang", lang, R.drawable.ic_category))
        }
        menuAdapter.submitList(items)
    }

    private fun scrollMenuToTopAndFocusFirst() {
        val lm = menuRecyclerView.layoutManager as? LinearLayoutManager
        lm?.scrollToPositionWithOffset(0, 0)
        menuRecyclerView.post {
            if (uiState == UiState.TV_GUIDE || uiState == UiState.LANGUAGE_PICKER) {
                menuRecyclerView.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
            }
        }
    }

    private fun onMenuItemSelected(item: MenuItem) {
        when {
            item.id == "events" -> setUiState(UiState.LIVE_EVENTS)
            item.id == "recent" -> openChannelList(FilterMode.RecentlyViewed, "Recently Viewed", fromLang = false)
            item.id == "all" -> openChannelList(FilterMode.All, "All Channels", fromLang = false)
            item.id == "fav" -> openChannelList(FilterMode.Favourites, "My Favourites", fromLang = false)
            item.id == "hd" -> openChannelList(FilterMode.HdChannels, "HD Channels", fromLang = false)
            item.id == "search" -> {
                openSearchUi(clearList = true)
                val box = activeSearchEditText()
                box.setText("")
                box.requestFocus()
            }
            item.id.startsWith("search_ch:") -> {
                val norm = item.id.removePrefix("search_ch:")
                val ch = searchPreviewResults.firstOrNull { it.normalizedName == norm }
                    ?: allChannels.firstOrNull { it.normalizedName == norm }
                hideSoftKeyboard()
                if (ch != null) {
                    val q = if (isPhonePortrait()) {
                        portraitSearchEditText.text?.toString()?.trim().orEmpty()
                    } else {
                        searchEditText.text?.toString()?.trim().orEmpty()
                    }
                    if (q.isNotEmpty()) {
                        activeFilterMode = FilterMode.Search(q)
                        activeFilterLabel = "Search: $q"
                        activeZapList = searchPreviewResults
                    }
                    isSearchMode = false
                    tuneChannel(ch, preferredLangOverride())
                    if (!isPhonePortrait()) {
                        setUiState(UiState.BANNER)
                    }
                }
            }
            item.id == "settings" -> setUiState(UiState.SETTINGS)
            item.id.startsWith("cat:") -> {
                val category = item.id.removePrefix("cat:")
                if (settings.noLanguageFilterMode) {
                    openChannelList(
                        FilterMode.Category(category, language = null),
                        category,
                        fromLang = false
                    )
                } else {
                    selectedCategory = category
                    setUiState(UiState.LANGUAGE_PICKER)
                }
            }
            item.id.startsWith("lang:") -> {
                val lang = item.id.removePrefix("lang:")
                val cat = selectedCategory ?: return
                val mode = FilterMode.Category(cat, if (lang == "All") null else lang)
                val label = if (lang == "All") cat else "$cat • $lang"
                openChannelList(mode, label, fromLang = true)
            }
        }
    }

    private fun openChannelList(mode: FilterMode, label: String, fromLang: Boolean) {
        val list = repository.filterChannels(
            channels = allChannels,
            filterMode = mode,
            excludedLanguages = settings.excludedLanguages,
            favourites = settings.favourites,
            recentNames = settings.recentlyViewed
        )
        if (list.isEmpty()) {
            showToast("No channels in $label")
            return
        }
        isNearbyList = false
        displayedNearbyList = emptyList()
        activeFilterMode = mode
        activeFilterLabel = label
        activeZapList = list
        cameFromLanguagePicker = fromLang
        channelListHeader.text = "$label · ${list.size}"
        portraitBackIcon.visibility = View.VISIBLE
        portraitHeaderTitle.text = "$label · ${list.size}"
        portraitSearchContainer.visibility = View.GONE
        portraitTopEventsContainer.visibility = View.GONE
        channelAdapter.submit(list, currentChannel?.normalizedName, settings.favourites)
        updateFilterChipSelection()
        setUiState(UiState.CHANNEL_LIST)
    }

    private fun openNearbyChannels() {
        val current = currentChannel ?: run {
            showToast("No active channel")
            return
        }
        val resolved = ChannelZapNavigator.nearbyPoolForSection(
            activeList = activeZapList,
            allChannels = allChannels,
            excludedLanguages = settings.excludedLanguages,
            isAllFilter = activeFilterMode is FilterMode.All
        )
        val nearbyPool = resolved.channels
        if (nearbyPool.isEmpty()) {
            showToast("No nearby channels")
            return
        }
        val headerText = if (resolved.usedSection) {
            "Nearby · $activeFilterLabel · ${nearbyPool.size}"
        } else {
            "Nearby Channels · ${nearbyPool.size}"
        }
        isNearbyList = true
        displayedNearbyList = nearbyPool
        cameFromLanguagePicker = false
        channelListHeader.text = headerText
        portraitBackIcon.visibility = View.VISIBLE
        portraitHeaderTitle.text = headerText
        portraitSearchContainer.visibility = View.GONE
        portraitTopEventsContainer.visibility = View.GONE
        channelAdapter.submit(
            newChannels = nearbyPool,
            playingName = current.normalizedName,
            favSet = settings.favourites,
            infiniteScroll = nearbyPool.size > 1
        )
        updateFilterChipSelection()
        setUiState(UiState.CHANNEL_LIST)
    }

    private fun updateFilterChipSelection() {
        chipFilterAll.isSelected = !isNearbyList && activeFilterMode is FilterMode.All
        chipFilterFav.isSelected = !isNearbyList && activeFilterMode is FilterMode.Favourites
        chipFilterHd.isSelected = !isNearbyList && activeFilterMode is FilterMode.HdChannels
    }

    private fun onFiltersUpdated() {
        if (uiState == UiState.TV_GUIDE) renderTvGuideMenu()
        activeZapList = repository.filterChannels(
            channels = allChannels,
            filterMode = activeFilterMode,
            excludedLanguages = settings.excludedLanguages,
            favourites = settings.favourites,
            recentNames = settings.recentlyViewed
        )
    }

    private fun tuneChannel(channel: Channel, preferredLanguage: String?) {
        currentChannel = channel
        sourceStatusLabel = ""
        channelFailedShowing = false
        showLoadingBackdrop(channel, "Buffering stream...", showSpinner = true)
        settings.recordRecentlyViewed(channel.normalizedName)
        channelAdapter.updateState(channel.normalizedName, settings.favourites)
        updateBannerLabels()
        val rememberedProvider = settings.getPreferredSource(channel.normalizedName)
        val rememberedLinkUrl = settings.getPreferredLinkUrl(channel.normalizedName)
        playerManager.playChannel(
            channel = channel,
            preferredProvider = rememberedProvider,
            preferredLanguageName = preferredLanguage,
            defaultMaxHeight = settings.defaultQualityHeight,
            preferredLinkUrl = rememberedLinkUrl
        )
    }

    private fun jumpToChannelNumber(number: Int) {
        val match = ChannelZapNavigator.findByChannelNumber(allChannels, number)
        if (match == null) {
            showToast("Channel #$number not found")
            return
        }
        tuneChannel(match, preferredLangOverride())
        setUiState(UiState.BANNER)
    }

    private fun handleDigitInput(digit: Int) {
        val maxDigits = ChannelZapNavigator.maxDigitsForChannels(allChannels)
        if (digitBuffer.length >= maxDigits) digitBuffer.setLength(0)
        digitBuffer.append(digit)
        val typed = digitBuffer.toString().toIntOrNull()
        val match = typed?.let { ChannelZapNavigator.findByChannelNumber(allChannels, it) }
        digitOsd.text = if (match != null) {
            "${digitBuffer}_ · ${match.name}"
        } else {
            "${digitBuffer}_"
        }
        digitOsd.visibility = View.VISIBLE
        mainHandler.removeCallbacks(commitDigitsRunnable)
        mainHandler.postDelayed(commitDigitsRunnable, 2_000L)
    }

    private fun commitDirectDigits() {
        mainHandler.removeCallbacks(commitDigitsRunnable)
        val num = digitBuffer.toString().toIntOrNull()
        digitBuffer.setLength(0)
        digitOsd.visibility = View.GONE
        if (num != null) {
            jumpToChannelNumber(num)
        }
    }

    private fun preferredLangOverride(): String? {
        val explicit = settings.preferredAudioLang
        if (explicit.isNotBlank()) return explicit
        val mode = activeFilterMode
        return if (mode is FilterMode.Category) mode.language else null
    }

    private fun zapBy(delta: Int) {
        val pool = ChannelZapNavigator.visiblePool(activeZapList, allChannels, settings.excludedLanguages)
        val next = ChannelZapNavigator.step(pool, currentChannel, delta) ?: return
        tuneChannel(next, preferredLangOverride())
        if (uiState == UiState.FULLSCREEN || uiState == UiState.BANNER) {
            setUiState(UiState.BANNER)
        }
    }

    private fun updateBannerLabels() {
        val ch = currentChannel ?: return
        bannerChannelTitle.text = ChannelZapNavigator.formatBannerTitle(ch)
        val logoPadPx = (8f * resources.displayMetrics.density).toInt()
        thumbLoader.load(
            imageView = bannerThumb,
            url = ch.poster,
            reqWidth = 304,
            reqHeight = 172,
            logoPaddingPx = logoPadPx
        )
        bannerMetaLine.visibility = View.GONE

        val isFav = ch.normalizedName in settings.favourites
        btnBannerFav.setImageResource(if (isFav) R.drawable.ic_heart else R.drawable.ic_heart_outline)
        btnBannerFav.imageTintList = if (isFav) {
            ColorStateList.valueOf(Color.parseColor("#FF3B30"))
        } else {
            AccentStyler.pillTextColor(AccentStyler.parseColor(settings.effectiveAccentHex()))
        }

        val isRec = recorder.isRecording()
        btnBannerRecord.setImageResource(if (isRec) R.drawable.ic_stop else R.drawable.ic_record)
        btnBannerRecord.imageTintList = null

        val isPaused = playerManager.isPaused()
        btnBannerPauseResume.setImageResource(if (isPaused) R.drawable.ic_play else R.drawable.ic_pause)
        btnBannerPauseResume.contentDescription = if (isPaused) "Resume" else "Pause"
    }

    private fun openQualityPicker() {
        pickerMode = PickerMode.QUALITY
        qualityOptions = playerManager.getAvailableVideoQualities()
        val currentLabel = playerManager.currentSelectedHeightLabel()
        trackPickerTitle.text = "Video Quality"
        trackPickerAdapter.submitList(
            qualityOptions.map { opt ->
                val selected = (opt.maxHeight == 0 && settings.defaultQualityHeight == 0 && currentLabel.startsWith("Auto")) ||
                    currentLabel == opt.label
                SimplePillItem("q:${opt.maxHeight}", opt.label, if (selected) "Active" else "")
            }
        )
        setUiState(UiState.TRACK_PICKER)
    }

    private fun openLanguagesPicker() {
        pickerMode = PickerMode.LANGUAGES
        audioOptions = playerManager.getAvailableAudioTracks()
        subtitleOptions = playerManager.getAvailableSubtitleTracks()

        val items = ArrayList<SimplePillItem>(audioOptions.size + subtitleOptions.size + 4)
        if (audioOptions.isNotEmpty()) {
            audioOptions.forEachIndexed { idx, opt ->
                val tag = buildString {
                    append("Audio")
                    if (opt.channelHint.isNotBlank()) append(" · ${opt.channelHint}")
                    if (opt.isSelected) append(" · Active")
                }
                items.add(SimplePillItem("a:$idx", opt.label, tag))
            }
        } else {
            items.add(SimplePillItem("a:default", "Default Audio (UND)", "Audio · Active"))
        }

        val subsOn = settings.subtitlesEnabled
        items.add(
            SimplePillItem(
                "sub:toggle",
                "Subtitles (CC)",
                if (subsOn) "ON" else "OFF"
            )
        )
        subtitleOptions.forEachIndexed { idx, opt ->
            val tag = buildString {
                append("CC")
                if (subsOn && opt.isSelected) append(" · Active")
            }
            items.add(SimplePillItem("sub:$idx", opt.label, tag))
        }

        trackPickerTitle.text = "Audio & Subtitles"
        trackPickerAdapter.submitList(items)
        setUiState(UiState.TRACK_PICKER)
    }

    private fun openSourcesPicker() {
        val ch = currentChannel ?: run {
            showToast("No active channel")
            return
        }
        pickerMode = PickerMode.SOURCES
        sourceOptions = playerManager.getAvailableCandidates()
        val activeCand = playerManager.getActiveCandidate()
        val isPinned = playerManager.isManualLinkPinned()
        val items = ArrayList<SimplePillItem>(sourceOptions.size + 2)
        items.add(
            SimplePillItem(
                id = "src:auto",
                title = "Auto",
                value = if (!isPinned) "Active" else "Switch to Auto"
            )
        )
        sourceOptions.forEachIndexed { idx, cand ->
            val isPlaying = activeCand != null && activeCand.url == cand.url && activeCand.provider == cand.provider
            val status = when {
                isPlaying && isPinned -> "Manual · Playing"
                isPlaying -> "Playing"
                else -> "Manual"
            }
            items.add(
                SimplePillItem(
                    id = "src:$idx",
                    title = StreamResolver.compactLabel(cand, idx),
                    value = status
                )
            )
        }
        items.add(
            SimplePillItem(
                id = "src:fetch_backup",
                title = "Load Backup Links",
                value = ""
            )
        )
        trackPickerTitle.text = "Links · ${ch.name}"
        trackPickerAdapter.submitList(items)
        setUiState(UiState.TRACK_PICKER)
    }

    private fun onTrackPickerSelected(item: SimplePillItem) {
        when (pickerMode) {
            PickerMode.QUALITY -> {
                if (item.id.startsWith("q:")) {
                    val h = item.id.removePrefix("q:").toIntOrNull() ?: 0
                    playerManager.selectVideoQuality(h)
                }
            }
            PickerMode.LANGUAGES -> {
                when {
                    item.id == "a:default" -> Unit
                    item.id.startsWith("a:") -> {
                        val idx = item.id.removePrefix("a:").toIntOrNull() ?: 0
                        audioOptions.getOrNull(idx)?.let { playerManager.selectAudioTrack(it) }
                    }
                    item.id == "sub:toggle" -> {
                        val next = !settings.subtitlesEnabled
                        settings.subtitlesEnabled = next
                        playerManager.setSubtitlesEnabled(next)
                        showToast(if (next) "Subtitles: ON" else "Subtitles: OFF")
                    }
                    item.id.startsWith("sub:") -> {
                        val idx = item.id.removePrefix("sub:").toIntOrNull() ?: 0
                        subtitleOptions.getOrNull(idx)?.let {
                            settings.subtitlesEnabled = true
                            playerManager.selectSubtitleTrack(it)
                            showToast("Subtitles: ${it.label}")
                        }
                    }
                }
            }
            PickerMode.SOURCES -> {
                val ch = currentChannel
                when {
                    item.id == "src:auto" -> {
                        ch?.let { settings.setPreferredLinkUrl(it.normalizedName, null) }
                        playerManager.selectAutomaticMode()
                        showToast("Auto Mode")
                    }
                    item.id == "src:fetch_backup" -> {
                        showToast("Loading backup links...")
                        playerManager.fetchBackupLinksAsync { added ->
                            if (added > 0) {
                                showToast("Loaded $added backup link(s)")
                            } else {
                                showToast("All available links loaded")
                            }
                            openSourcesPicker()
                        }
                        return
                    }
                    item.id.startsWith("src:") -> {
                        val idx = item.id.removePrefix("src:").toIntOrNull() ?: return
                        val chosen = sourceOptions.getOrNull(idx) ?: return
                        ch?.let {
                            settings.setPreferredLinkUrl(it.normalizedName, chosen.url)
                            showLoadingBackdrop(it, "Buffering...", showSpinner = true)
                        }
                        playerManager.selectCandidate(chosen)
                        showToast("Manual · ${StreamResolver.compactLabel(chosen, idx)}")
                    }
                }
            }
        }
        updateBannerLabels()
        setUiState(UiState.BANNER)
    }

    private fun setUiState(next: UiState) {
        uiState = next
        mainHandler.removeCallbacks(hideBannerRunnable)
        mainHandler.removeCallbacks(hideTvGuideRunnable)

        refreshPortraitOrOverlayVisibility()
        if (next != UiState.BANNER) {
            bannerMetaLine.visibility = View.GONE
        }

        if (next == UiState.LIVE_EVENTS) liveEventsOverlay.show() else liveEventsOverlay.hide()
        if (next == UiState.SETTINGS) settingsOverlay.show() else settingsOverlay.hide()
        if (next == UiState.THEME_SWITCHER) themeSwitcherOverlay.show() else themeSwitcherOverlay.hide()
        if (next == UiState.NUM_PAD) numberPadOverlay.show() else numberPadOverlay.hide()
        if (next == UiState.SETUP) setupOverlay.show() else setupOverlay.hide()

        when (next) {
            UiState.TV_GUIDE -> {
                renderTvGuideMenu()
                if (isPhonePortrait()) {
                    portraitRecyclerView.adapter = menuAdapter
                    portraitRecyclerView.scrollToPosition(0)
                } else {
                    scrollMenuToTopAndFocusFirst()
                    resetTvGuideAutoHide()
                }
            }
            UiState.LANGUAGE_PICKER -> {
                selectedCategory?.let { renderLanguageMenu(it) }
                if (isPhonePortrait()) {
                    portraitRecyclerView.adapter = menuAdapter
                    portraitRecyclerView.scrollToPosition(0)
                } else {
                    scrollMenuToTopAndFocusFirst()
                }
            }
            UiState.CHANNEL_LIST -> {
                val targetPos = if (isNearbyList) {
                    channelAdapter.anchorPositionFor(currentChannel)
                } else {
                    activeZapList.indexOfFirst { it.normalizedName == currentChannel?.normalizedName }
                        .coerceAtLeast(0)
                }
                val rowHalfPx = (35f * resources.displayMetrics.density).roundToInt()
                if (isPhonePortrait()) {
                    portraitRecyclerView.adapter = channelAdapter
                    val lm = portraitRecyclerView.layoutManager as? LinearLayoutManager
                    val h = portraitRecyclerView.height
                    val initialOffset = if (isNearbyList) {
                        val baseH = if (h > 0) h else (560f * resources.displayMetrics.density).roundToInt()
                        (baseH / 2 - rowHalfPx).coerceAtLeast(0)
                    } else {
                        20
                    }
                    lm?.scrollToPositionWithOffset(targetPos, initialOffset)
                    if (isNearbyList && h == 0) {
                        portraitRecyclerView.post {
                            if (uiState == UiState.CHANNEL_LIST && isNearbyList && portraitRecyclerView.height > 0) {
                                lm?.scrollToPositionWithOffset(
                                    targetPos,
                                    (portraitRecyclerView.height / 2 - rowHalfPx).coerceAtLeast(0)
                                )
                            }
                        }
                    }
                } else {
                    val lm = channelRecyclerView.layoutManager as? LinearLayoutManager
                    val h = channelRecyclerView.height
                    val initialOffset = if (isNearbyList) {
                        val baseH = if (h > 0) h else (420f * resources.displayMetrics.density).roundToInt()
                        (baseH / 2 - rowHalfPx).coerceAtLeast(0)
                    } else {
                        40
                    }
                    lm?.scrollToPositionWithOffset(targetPos, initialOffset)
                    channelRecyclerView.post {
                        if (uiState != UiState.CHANNEL_LIST) return@post
                        if (isNearbyList && h == 0 && channelRecyclerView.height > 0) {
                            lm?.scrollToPositionWithOffset(
                                targetPos,
                                (channelRecyclerView.height / 2 - rowHalfPx).coerceAtLeast(0)
                            )
                            channelRecyclerView.post {
                                if (uiState != UiState.CHANNEL_LIST) return@post
                                val vh = channelRecyclerView.findViewHolderForAdapterPosition(targetPos)
                                    ?: lm?.findFirstVisibleItemPosition()?.takeIf { it >= 0 }
                                        ?.let { channelRecyclerView.findViewHolderForAdapterPosition(it) }
                                vh?.itemView?.requestFocus()
                            }
                        } else {
                            val vh = channelRecyclerView.findViewHolderForAdapterPosition(targetPos)
                                ?: lm?.findFirstVisibleItemPosition()?.takeIf { it >= 0 }
                                    ?.let { channelRecyclerView.findViewHolderForAdapterPosition(it) }
                            vh?.itemView?.requestFocus()
                        }
                    }
                }
            }
            UiState.BANNER -> {
                updateBannerLabels()
                resetBannerAutoHide()
                bannerContainer.post {
                    if (uiState != UiState.BANNER) return@post
                    val target = findViewById<View>(lastBannerFocusedViewId)
                        ?.takeIf { it.visibility == View.VISIBLE && it.isFocusable }
                        ?: btnBannerPauseResume
                    if (!target.hasFocus()) target.requestFocus()
                }
            }
            UiState.TRACK_PICKER -> {
                trackPickerRecyclerView.post {
                    trackPickerRecyclerView.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                }
            }
            UiState.FULLSCREEN, UiState.LIVE_EVENTS, UiState.SETTINGS, UiState.THEME_SWITCHER, UiState.NUM_PAD, UiState.SETUP -> Unit
        }
        updateVideoSurfaceAndBlur()
    }

    private fun refreshPortraitOrOverlayVisibility() {
        val portrait = isPhonePortrait()
        val isModal = uiState == UiState.LIVE_EVENTS || uiState == UiState.SETTINGS || uiState == UiState.THEME_SWITCHER ||
            uiState == UiState.SETUP || uiState == UiState.NUM_PAD
        if (uiState == UiState.LIVE_EVENTS) {
            liveEventsOverlay.syncOrientationLayout()
        }
        if (uiState == UiState.THEME_SWITCHER) {
            themeSwitcherOverlay.syncOrientationLayout()
        }

        if (portrait) {
            leftMenuContainer.visibility = View.GONE
            channelListContainer.visibility = View.GONE
            bannerContainer.visibility = View.GONE
            trackPickerContainer.visibility = View.GONE
            portraitBrowserContainer.visibility = if (isModal) View.GONE else View.VISIBLE
            btnPortraitFullscreen.visibility = if (isModal) View.GONE else View.VISIBLE
            if (uiState == UiState.FULLSCREEN || uiState == UiState.BANNER) {
                portraitRecyclerView.adapter = menuAdapter
                renderTvGuideMenu()
            }
        } else {
            portraitBrowserContainer.visibility = View.GONE
            btnPortraitFullscreen.visibility = View.GONE
            leftMenuContainer.visibility =
                if (uiState == UiState.TV_GUIDE || uiState == UiState.LANGUAGE_PICKER) View.VISIBLE else View.GONE
            channelListContainer.visibility =
                if (uiState == UiState.CHANNEL_LIST) View.VISIBLE else View.GONE
            bannerContainer.visibility =
                if (uiState == UiState.BANNER) View.VISIBLE else View.GONE
            trackPickerContainer.visibility =
                if (uiState == UiState.TRACK_PICKER) View.VISIBLE else View.GONE
        }
        updateLoadingCardPosition()
    }

    private fun updateVideoSurfaceAndBlur() {
        val glass = settings.effectiveLiquidGlass()
        val desiredRadius = if (glass) settings.effectiveBlurRadius() else 0
        val canGpuBlur = SettingsOverlay.isBlurSupported(this) && glass
        val useGpuBlur = canGpuBlur && desiredRadius > 0 && !isInPipMode
        val targetSurfaceVis = if (useGpuBlur) View.GONE else View.VISIBLE
        val targetTextureVis = if (useGpuBlur) View.VISIBLE else View.GONE
        if (playerSurface.visibility != targetSurfaceVis) {
            playerSurface.visibility = targetSurfaceVis
        }
        if (playerTexture.visibility != targetTextureVis) {
            playerTexture.visibility = targetTextureVis
        }
        playerManager.setUseTextureView(useGpuBlur)
        val showOverlayEffect = uiState != UiState.FULLSCREEN && !isInPipMode && desiredRadius > 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (useGpuBlur && showOverlayEffect) {
                val r = desiredRadius.toFloat()
                playerTexture.setRenderEffect(
                    RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP)
                )
            } else {
                playerTexture.setRenderEffect(null)
            }
        }
        // On Fire TV Stick / Android TV < 12 (or when GPU RenderEffect is unavailable),
        // render a smooth theme-tinted frosted scrim behind overlays scaled by blur level.
        if (showOverlayEffect && !useGpuBlur) {
            val accent = AccentStyler.parseColor(settings.effectiveAccentHex())
            val alpha = when {
                desiredRadius >= 32 -> 170
                desiredRadius >= 18 -> 124
                else -> 76
            }
            val r = (Color.red(accent) * 0.16f + 10f).toInt().coerceIn(0, 255)
            val g = (Color.green(accent) * 0.16f + 14f).toInt().coerceIn(0, 255)
            val b = (Color.blue(accent) * 0.16f + 22f).toInt().coerceIn(0, 255)
            backdropFrostScrim.setBackgroundColor(Color.argb(alpha, r, g, b))
            if (backdropFrostScrim.visibility != View.VISIBLE) {
                backdropFrostScrim.visibility = View.VISIBLE
            }
        } else if (backdropFrostScrim.visibility != View.GONE) {
            backdropFrostScrim.visibility = View.GONE
        }
    }

    private fun resetBannerAutoHide() {
        mainHandler.removeCallbacks(hideBannerRunnable)
        val timeoutSec = settings.bannerTimeoutSeconds
        if (uiState == UiState.BANNER && timeoutSec > 0) {
            mainHandler.postDelayed(hideBannerRunnable, timeoutSec * 1000L)
        }
    }

    private fun resetTvGuideAutoHide() {
        mainHandler.removeCallbacks(hideTvGuideRunnable)
        if (uiState == UiState.TV_GUIDE && !isSearchMode) {
            mainHandler.postDelayed(hideTvGuideRunnable, TV_GUIDE_TIMEOUT_MS)
        }
    }

    private fun showToast(msg: String, isError: Boolean = false) {
        errorToastActive = isError
        mainHandler.removeCallbacks(hideToastRunnable)
        toastBadge.text = msg
        toastBadge.visibility = View.VISIBLE
        mainHandler.postDelayed(hideToastRunnable, 2_800L)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (uiState == UiState.BANNER) resetBannerAutoHide()
            else if (uiState == UiState.TV_GUIDE && !isSearchMode) resetTvGuideAutoHide()

            if (!isPhonePortrait() && (event.keyCode == KeyEvent.KEYCODE_DPAD_UP || event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN)) {
                if (uiState == UiState.CHANNEL_LIST && channelRecyclerView.focusedChild == null) {
                    val lm = channelRecyclerView.layoutManager as? LinearLayoutManager
                    val first = (lm?.findFirstVisibleItemPosition() ?: 0).coerceAtLeast(0)
                    channelRecyclerView.findViewHolderForAdapterPosition(first)?.itemView?.requestFocus()
                    return true
                }
                if ((uiState == UiState.TV_GUIDE || uiState == UiState.LANGUAGE_PICKER) &&
                    !isSearchMode && menuRecyclerView.focusedChild == null
                ) {
                    val lm = menuRecyclerView.layoutManager as? LinearLayoutManager
                    val first = (lm?.findFirstVisibleItemPosition() ?: 0).coerceAtLeast(0)
                    menuRecyclerView.findViewHolderForAdapterPosition(first)?.itemView?.requestFocus()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (uiState == UiState.SETUP) return super.onKeyDown(keyCode, event)
        // Direct channel number keys from any TV remote (outside Search text box)
        if (!isSearchMode && (uiState == UiState.FULLSCREEN || uiState == UiState.BANNER)) {
            val digit = keyCodeToDigit(keyCode)
            if (digit >= 0) {
                handleDigitInput(digit)
                return true
            }
            if (digitBuffer.isNotEmpty() && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)) {
                commitDirectDigits()
                return true
            }
        }

        if (keyCode == KeyEvent.KEYCODE_CHANNEL_UP || keyCode == KeyEvent.KEYCODE_PAGE_UP) {
            zapBy(+1)
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN || keyCode == KeyEvent.KEYCODE_PAGE_DOWN) {
            zapBy(-1)
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_TV_NUMBER_ENTRY) {
            setUiState(UiState.NUM_PAD)
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_SEARCH ||
            keyCode == KeyEvent.KEYCODE_VOICE_ASSIST ||
            keyCode == KeyEvent.KEYCODE_ASSIST
        ) {
            if (event.repeatCount == 0) {
                launchVoiceSearch()
            }
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            setUiState(if (uiState == UiState.TV_GUIDE) UiState.FULLSCREEN else UiState.TV_GUIDE)
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
            (keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE && !playerManager.isPaused()) ||
            (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY && playerManager.isPaused())
        ) {
            lastBannerFocusedViewId = R.id.btnBannerPauseResume
            playerManager.togglePauseResume()
            setUiState(UiState.BANNER)
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY) {
            lastBannerFocusedViewId = R.id.btnBannerPauseResume
            setUiState(UiState.BANNER)
            return true
        }

        if (uiState == UiState.FULLSCREEN) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    setUiState(UiState.BANNER)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    setUiState(UiState.TV_GUIDE)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun keyCodeToDigit(keyCode: Int): Int = when (keyCode) {
        KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> 0
        KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> 1
        KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> 2
        KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> 3
        KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4 -> 4
        KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5 -> 5
        KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_NUMPAD_6 -> 6
        KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_NUMPAD_7 -> 7
        KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_NUMPAD_8 -> 8
        KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> 9
        else -> -1
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (isVoiceListening) {
            cancelInAppSpeechRecognizer()
            showToast("Voice search cancelled")
            return
        }
        if (digitBuffer.isNotEmpty()) {
            digitBuffer.setLength(0)
            mainHandler.removeCallbacks(commitDigitsRunnable)
            digitOsd.visibility = View.GONE
            return
        }
        when (uiState) {
            UiState.SETUP -> setupOverlay.handleBack()
            UiState.LIVE_EVENTS -> liveEventsOverlay.handleBack()
            UiState.THEME_SWITCHER -> themeSwitcherOverlay.handleBack()
            UiState.NUM_PAD -> numberPadOverlay.handleBack()
            UiState.SETTINGS -> {
                if (!settingsOverlay.handleBack()) setUiState(UiState.TV_GUIDE)
            }
            UiState.TRACK_PICKER -> setUiState(UiState.BANNER)
            UiState.BANNER -> setUiState(UiState.FULLSCREEN)
            UiState.CHANNEL_LIST -> {
                if (isNearbyList) {
                    isNearbyList = false
                    displayedNearbyList = emptyList()
                    setUiState(UiState.BANNER)
                } else if (cameFromLanguagePicker && selectedCategory != null) {
                    setUiState(UiState.LANGUAGE_PICKER)
                } else {
                    setUiState(UiState.TV_GUIDE)
                }
            }
            UiState.LANGUAGE_PICKER -> setUiState(UiState.TV_GUIDE)
            UiState.TV_GUIDE -> {
                if (isSearchMode) {
                    hideSoftKeyboard()
                    renderTvGuideMenu()
                    if (!isPhonePortrait()) scrollMenuToTopAndFocusFirst()
                    return
                }
                if (isPhonePortrait()) {
                    val now = System.currentTimeMillis()
                    if (now - lastBackPressMs <= 2_500L) {
                        finish()
                    } else {
                        lastBackPressMs = now
                        showToast("Press Back again to exit")
                    }
                    return
                }
                lastBackPressMs = System.currentTimeMillis()
                exitBackCount = 1
                setUiState(UiState.FULLSCREEN)
            }
            UiState.FULLSCREEN -> {
                if (!isTvDevice && !isPhonePortrait()) {
                    requestTemporaryOrientation(
                        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                        Configuration.ORIENTATION_PORTRAIT
                    )
                    setUiState(UiState.TV_GUIDE)
                    return
                }
                val now = System.currentTimeMillis()
                if (now - lastBackPressMs <= 2_500L && exitBackCount >= 1) {
                    finish()
                } else {
                    lastBackPressMs = now
                    exitBackCount = 0
                    setUiState(UiState.TV_GUIDE)
                }
            }
        }
    }

    // TvPlayerManager.Listener
    override fun onPlaybackStateChanged(isBuffering: Boolean, isPlaying: Boolean) {
        if (channelFailedShowing && !isPlaying && !isBuffering) {
            bufferingSpinner.visibility = View.GONE
            loadingSpinner.visibility = View.GONE
            return
        }
        if (isPlaying || isBuffering) {
            channelFailedShowing = false
            if (isPlaying) hideErrorToast()
        }
        if (!hasVideoFrameVisible) {
            bufferingSpinner.visibility = View.GONE
            loadingSpinner.visibility = if (isBuffering || !isPlaying) View.VISIBLE else View.GONE
            if (isBuffering && currentChannel != null) {
                loadingStatusText.text = "Buffering..."
            }
        } else {
            bufferingSpinner.visibility = if (isBuffering) View.VISIBLE else View.GONE
        }
    }

    override fun onRenderedFirstFrame() {
        hideLoadingBackdrop()
        if (pendingStartupRefresh) {
            pendingStartupRefresh = false
            mainHandler.removeCallbacks(startupRefreshRunnable)
            mainHandler.postDelayed({
                triggerManifestRefresh(showFeedback = false, pruneRemovedChannels = true)
            }, 400L)
        }
    }

    override fun onVideoSizeChanged(width: Int, height: Int, pixelWidthHeightRatio: Float) {
        videoWidth = width
        videoHeight = height
        videoPixelRatio = pixelWidthHeightRatio
        applyAspectRatio()
    }

    private fun applyAspectRatio() {
        val portrait = isPhonePortrait()
        val cw = rootContainer.width
        val ch = if (portrait) portraitVideoHeightPx() else rootContainer.height
        if (cw <= 0 || ch <= 0) return

        val containerRatio = cw.toFloat() / ch.toFloat()
        val videoRatio = if (videoWidth > 0 && videoHeight > 0) {
            (videoWidth.toFloat() * videoPixelRatio) / videoHeight.toFloat()
        } else {
            containerRatio
        }

        val (targetW, targetH) = when {
            portrait -> when (settings.aspectMode) {
                AspectMode.FILL -> {
                    if (containerRatio > videoRatio) cw to (cw / videoRatio).roundToInt()
                    else (ch * videoRatio).roundToInt() to ch
                }
                AspectMode.STRETCH -> cw to ch
                else -> fitBox(cw, ch, videoRatio)
            }
            settings.aspectMode == AspectMode.FILL -> {
                if (containerRatio > videoRatio) cw to (cw / videoRatio).roundToInt()
                else (ch * videoRatio).roundToInt() to ch
            }
            settings.aspectMode == AspectMode.STRETCH -> cw to ch
            settings.aspectMode == AspectMode.FIT -> fitBox(cw, ch, videoRatio)
            settings.aspectMode == AspectMode.RATIO_16_9 -> fitBox(cw, ch, 16f / 9f)
            settings.aspectMode == AspectMode.RATIO_4_3 -> fitBox(cw, ch, 4f / 3f)
            else -> fitBox(cw, ch, videoRatio)
        }

        val targetGravity = if (portrait) (Gravity.TOP or Gravity.CENTER_HORIZONTAL) else Gravity.CENTER
        val lpSurface = playerSurface.layoutParams as? FrameLayout.LayoutParams
        if (lpSurface != null && (lpSurface.width != targetW || lpSurface.height != targetH || lpSurface.gravity != targetGravity)) {
            lpSurface.width = targetW
            lpSurface.height = targetH
            lpSurface.gravity = targetGravity
            playerSurface.layoutParams = lpSurface
        }
        val lpTexture = playerTexture.layoutParams as? FrameLayout.LayoutParams
        if (lpTexture != null && (lpTexture.width != targetW || lpTexture.height != targetH || lpTexture.gravity != targetGravity)) {
            lpTexture.width = targetW
            lpTexture.height = targetH
            lpTexture.gravity = targetGravity
            playerTexture.layoutParams = lpTexture
        }
    }

    private fun cycleAspectMode() {
        val modes = AspectMode.entries
        val next = modes[(modes.indexOf(settings.aspectMode) + 1) % modes.size]
        settings.aspectMode = next
        applyAspectRatio()
        showToast("Resize: ${next.label}")
    }

    private fun fitBox(cw: Int, ch: Int, ratio: Float): Pair<Int, Int> {
        val containerRatio = cw.toFloat() / ch.toFloat()
        return if (containerRatio > ratio) {
            (ch * ratio).roundToInt() to ch
        } else {
            cw to (cw / ratio).roundToInt()
        }
    }

    override fun onTracksUpdated() {
        if (uiState == UiState.BANNER) updateBannerLabels()
    }

    override fun onSourceInfoChanged(label: String) {
        sourceStatusLabel = label
    }

    override fun onSourceSucceeded(channelNormalizedName: String, provider: String) {
        settings.setPreferredSource(channelNormalizedName, provider)
    }

    override fun onChannelFailed(message: String) {
        channelFailedShowing = true
        val clean = if (message.contains("ERROR_CODE_", ignoreCase = true)) {
            "Channel temporarily unavailable"
        } else {
            message
        }
        bufferingSpinner.visibility = View.GONE
        loadingSpinner.visibility = View.GONE
        if (!hasVideoFrameVisible) {
            showLoadingBackdrop(currentChannel, clean, showSpinner = false)
            showToast(clean, isError = true)
        }
    }

    override fun onStaleLinkDetected(channel: Channel, httpStatus: Int) {
        if (channel.number <= 0) return // Live Events use their own event links, not the TV catalog manifest
        val urls = settings.effectiveManifestUrls()
        if (urls.isEmpty() || autoRefreshInFlight) return
        val nowMs = System.currentTimeMillis()
        if (lastAutoRefreshedChannelKey == channel.normalizedName &&
            (nowMs - lastAutoRefreshForStaleMs) < 120_000L
        ) {
            return
        }
        if ((nowMs - lastAutoRefreshForStaleMs) < 60_000L) return

        autoRefreshInFlight = true
        lastAutoRefreshForStaleMs = nowMs
        lastAutoRefreshedChannelKey = channel.normalizedName
        val targetKey = channel.normalizedName
        val statusMsg = "Link expired (HTTP $httpStatus) — refreshing catalog..."
        if (!hasVideoFrameVisible) {
            showLoadingBackdrop(channel, statusMsg, showSpinner = true)
        } else {
            showToast(statusMsg)
        }

        val manifestKey = urls.joinToString("\n")
        val playlistConfig = settings.buildPlaylistConfig()
        bgExecutor.execute {
            val res = repository.refreshFromManifests(
                manifestUrls = urls,
                allowPartial = false,
                extraPlaylists = playlistConfig
            )
            mainHandler.post {
                autoRefreshInFlight = false
                res.onSuccess { fresh ->
                    settings.lastSyncMs = System.currentTimeMillis()
                    settings.catalogSchemaVersion = 8
                    settings.lastSyncedManifestKey = manifestKey
                    applyLoadedChannels(fresh, autoTuneIfIdle = false)
                    if (currentChannel?.normalizedName == targetKey) {
                        val updated = fresh.firstOrNull { it.normalizedName == targetKey }
                        if (updated != null && HttpStatusHelper.hasDifferentStreams(channel, updated)) {
                            showToast("Updated link found — retrying...")
                            tuneChannel(updated, preferredLangOverride())
                        } else {
                            val finalMsg = "Server refused stream (HTTP $httpStatus) — try another source"
                            if (!hasVideoFrameVisible) {
                                showLoadingBackdrop(currentChannel, finalMsg, showSpinner = false)
                            }
                            showToast(finalMsg)
                        }
                    }
                }.onFailure {
                    if (currentChannel?.normalizedName == targetKey) {
                        val finalMsg = "Server refused stream (HTTP $httpStatus)"
                        if (!hasVideoFrameVisible) {
                            showLoadingBackdrop(currentChannel, finalMsg, showSpinner = false)
                        }
                        showToast(finalMsg)
                    }
                }
            }
        }
    }

    override fun onFailoverEvent(reason: String, nextServerLabel: String) {
        // Switch links silently in the background without displaying switch notifications on screen
        sourceStatusLabel = nextServerLabel
    }

    override fun onCues(cues: List<Cue>) {
        subtitleView.setCues(cues)
    }

    // StreamRecorder.Listener
    override fun onRecordingStarted(channelName: String) {
        recIndicator.text = "REC 00:00"
        recIndicator.visibility = View.VISIBLE
        updateBannerLabels()
        showToast("Recording $channelName")
    }

    override fun onRecordingProgress(elapsedSeconds: Int, totalBytes: Long) {
        val m = elapsedSeconds / 60
        val s = elapsedSeconds % 60
        recIndicator.text = String.format(Locale.US, "REC %02d:%02d", m, s)
    }

    override fun onRecordingStopped(savedLocation: String) {
        recIndicator.visibility = View.GONE
        updateBannerLabels()
        showToast("Saved: $savedLocation")
    }

    override fun onRecordingError(message: String) {
        recIndicator.visibility = View.GONE
        updateBannerLabels()
        showToast(message)
    }

    // SettingsOverlay.Host
    override fun getAllDiscoveredLanguages(): List<String> =
        allChannels.flatMap { it.languages }.distinct().sorted()

    override fun getAllDiscoveredCategories(): List<String> =
        repository.buildCategories(allChannels, settings.excludedLanguages)

    override fun getChannelCountSummary(): String =
        "Loaded ${allChannels.size} channels"

    override fun onDestroy() {
        super.onDestroy()
        cancelInAppSpeechRecognizer()
        orientationUnlockListener?.disable()
        orientationUnlockListener = null
        mainHandler.removeCallbacksAndMessages(null)
        bgExecutor.shutdownNow()
        recorder.release()
        liveEventsOverlay.release()
        playerManager.release()
        thumbLoader.shutdown()
    }

    private fun iconForCategory(category: String): Int = when (category.lowercase()) {
        "news" -> R.drawable.ic_news
        "sports" -> R.drawable.ic_sports
        "movies" -> R.drawable.ic_movies
        "music" -> R.drawable.ic_music
        "entertainment" -> R.drawable.ic_entertainment
        "kids" -> R.drawable.ic_kids
        "infotainment" -> R.drawable.ic_infotainment
        "lifestyle" -> R.drawable.ic_lifestyle
        "devotional" -> R.drawable.ic_devotional
        "educational" -> R.drawable.ic_educational
        "business" -> R.drawable.ic_business
        "comedy" -> R.drawable.ic_comedy
        "shopping" -> R.drawable.ic_shopping
        "others" -> R.drawable.ic_others
        else -> R.drawable.ic_category
    }

    companion object {
        private const val ACTION_GMS_SEARCH = "com.google.android.gms.actions.SEARCH_ACTION"
        private const val REQ_VOICE_SEARCH = 2001
        private const val REQ_STORAGE_PERM = 2002
        private const val REQ_AUDIO_PERM = 2003
        private const val TV_GUIDE_TIMEOUT_MS = 10_000L
    }
}
