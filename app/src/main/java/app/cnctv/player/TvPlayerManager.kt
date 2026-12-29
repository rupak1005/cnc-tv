package app.cnctv.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSessionManager
import androidx.media3.exoplayer.drm.ExoMediaDrm
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.drm.LocalMediaDrmCallback
import androidx.media3.exoplayer.drm.MediaDrmCallback
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.smoothstreaming.SsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import app.cnctv.data.model.BufferPreset
import app.cnctv.data.model.Channel
import app.cnctv.data.model.StreamFormatPriority
import app.cnctv.data.playlist.FastUrlMacroReplacer
import app.cnctv.data.playlist.SamsungTvPlusRepository
import app.cnctv.data.playlist.XiaomiTvPlusRepository
import app.cnctv.data.playlist.ZeeRepository
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max

data class VideoQualityOption(val maxHeight: Int, val label: String)
data class AudioTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val languageCode: String,
    val channelHint: String = "",
    val isSelected: Boolean = false
)
data class SubtitleTrackOption(
    val groupIndex: Int,
    val trackIndex: Int,
    val label: String,
    val languageCode: String,
    val isSelected: Boolean = false
)
data class ActiveStreamSnapshot(val channel: Channel, val candidate: PlaybackCandidate?)

@OptIn(UnstableApi::class)
class TvPlayerManager(
    private val context: Context,
    private val surfaceView: SurfaceView,
    private val textureView: TextureView? = null,
    private val listener: Listener,
    initialBufferPreset: BufferPreset = BufferPreset.BALANCED,
    initialLiveDelaySeconds: Int = 0,
    initialUseTextureView: Boolean = false,
    initialAutoFailoverEnabled: Boolean = true,
    initialSubtitlesEnabled: Boolean = false,
    initialStreamFormatPriority: StreamFormatPriority = StreamFormatPriority.HLS_FIRST
) {

    interface Listener {
        fun onPlaybackStateChanged(isBuffering: Boolean, isPlaying: Boolean)
        fun onVideoSizeChanged(width: Int, height: Int, pixelWidthHeightRatio: Float)
        fun onTracksUpdated()
        fun onSourceInfoChanged(label: String)
        fun onSourceSucceeded(channelNormalizedName: String, provider: String)
        fun onChannelFailed(message: String)
        fun onStaleLinkDetected(channel: Channel, httpStatus: Int) {}
        fun onFailoverEvent(reason: String, nextServerLabel: String) {}
        fun onCues(cues: List<Cue>) {}
        fun onRenderedFirstFrame() {}
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newCachedThreadPool()
    private val session = PlaybackSession()
    private val healthTracker = ServerHealthTracker()
    private val activeBridgeCall = AtomicReference<okhttp3.Call?>(null)
    private var currentFallbackFuture: Future<*>? = null
    private var prefetchFuture: Future<*>? = null
    private var pendingPrefetchRunnable: Runnable? = null
    private val fetchedBridgeSourceIndices = HashSet<Int>()
    private val inFlightBridgeSourceIndices = HashSet<Int>()
    @Volatile private var awaitingBridgeFallback: Boolean = false

    private var bufferPreset: BufferPreset = initialBufferPreset
    private var liveDelaySeconds: Int = initialLiveDelaySeconds
    private var useTextureView: Boolean = initialUseTextureView && textureView != null
    private var autoFailoverEnabled: Boolean = initialAutoFailoverEnabled
    private var subtitlesEnabled: Boolean = initialSubtitlesEnabled
    private var streamFormatPriority: StreamFormatPriority = initialStreamFormatPriority

    private var activeChannel: Channel? = null
    private var activePreferredProvider: String? = null
    private var activePreferredLinkUrl: String? = null
    private var activePreferredLangName: String? = null
    private var activeCandidate: PlaybackCandidate? = null
    private var candidates: MutableList<PlaybackCandidate> = mutableListOf()
    private var candidateIndex = -1
    private var isManualLinkPinned = false
    private var widevineForcedL3ForCurrent = false
    private var currentCandidateReachedReady = false
    private var autoRetryCount: Int = 0
    private var pendingAutoRetryRunnable: Runnable? = null
    private var preferredLangCode: String? = null
    private var activeMaxHeight: Int = 0
    private var activeExactHeight: Int = 0
    private var isStoppedForBackground = false
    private var isUserPaused = false
    private var lastResumeUptimeMs: Long = 0L
    private var candidateStartUptimeMs: Long = 0L
    private var lastGen: Long = 0L
    private var lastErrorMessage: String = ""
    private var lastHttpStatusCode: Int = 0
    private var dashSchemeSwappedForCurrent: Boolean = false
    private var dashHttp1FallbackForCurrent: Boolean = false
    private var hlsChunklessDisabledForCurrent: Boolean = false
    private var zeeTokenRetriedForCurrent: Boolean = false
    private var lastPreparedWasDash: Boolean? = null
    private val triedFormatsForCurrent = HashSet<StreamFormat>()
    private var formatProbeInFlight: Boolean = false

    // Shared HTTP/2 connection-pooled OkHttpClient tuned for Android TV & Fire TV Stick instant zapping
    private val sharedOkHttpClient: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(Dispatcher().apply {
            maxRequests = 48
            maxRequestsPerHost = 12
        })
        .connectionPool(ConnectionPool(12, 3, TimeUnit.MINUTES))
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val dashOkHttpClient: OkHttpClient = sharedOkHttpClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    val recordingHttpClient: OkHttpClient = sharedOkHttpClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    // Dedicated HTTP/1.1 fallback client for DASH/MPD servers that reset HTTP/2 streams
    private val dashHttp1Client: OkHttpClient = dashOkHttpClient.newBuilder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .build()

    // Dedicated HTTP/1.1 client with generous read timeout for chunked DASH-to-HLS fMP4 remux proxies (/d/live.m3u8)
    private val bridgeOkHttpClient: OkHttpClient = sharedOkHttpClient.newBuilder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    // Resilient timeouts for live HLS/progressive segments on variable WiFi/mobile networks
    private val fastOkHttpClient: OkHttpClient = sharedOkHttpClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val stallWatchdogRunnable = Runnable {
        if (isStoppedForBackground || isUserPaused || isManualLinkPinned) return@Runnable
        val gen = currentActiveGeneration()
        if (gen < 0) return@Runnable
        val cand = activeCandidate ?: return@Runnable
        if (!hasRenderedFirstFrame ||
            player.playbackState == Player.STATE_BUFFERING ||
            player.playbackState == Player.STATE_IDLE
        ) {
            val wasPlaying = currentCandidateReachedReady && hasRenderedFirstFrame
            val hasMoreCandidates = candidateIndex + 1 < candidates.size
            val hasUnfetchedBridge = synchronized(fetchedBridgeSourceIndices) {
                inFlightBridgeSourceIndices.isNotEmpty()
            }
            // Don't kill a live stream that was already playing over a brief rebuffer when no backup exists
            if (wasPlaying && !hasMoreCandidates && !hasUnfetchedBridge && player.playbackState == Player.STATE_BUFFERING) {
                Log.d(TAG, "Brief rebuffer on active stream with no backup — continuing playback: ${cand.url}")
                scheduleStallWatchdog(rebufferTimeoutFor(cand))
                return@Runnable
            }
            healthTracker.recordCandidateOutcome(cand, succeeded = false)
            val reason = when {
                wasPlaying -> "Stream stalled"
                cand is PlaybackCandidate.BridgeProxyHls -> "Proxy timeout"
                else -> "Connection timeout"
            }
            Log.w(TAG, "$reason on ${cand.url}, automatically switching server")
            tryNextCandidateOrFallback(gen, failoverReason = reason)
        }
    }

    private var hasRenderedFirstFrame = false

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val buffering = playbackState == Player.STATE_BUFFERING
            val playing = playbackState == Player.STATE_READY && player.playWhenReady
            listener.onPlaybackStateChanged(buffering, playing)
            when (playbackState) {
                Player.STATE_READY -> {
                    currentCandidateReachedReady = true
                    autoRetryCount = 0
                    lastErrorMessage = ""
                    lastHttpStatusCode = 0
                    val ch = activeChannel
                    val cand = activeCandidate
                    if (ch != null && cand != null) {
                        healthTracker.recordCandidateOutcome(cand, succeeded = true)
                        listener.onSourceSucceeded(ch.normalizedName, cand.provider)
                    }
                    // Keep watchdog running until real video frame renders so black screens still fail over in Auto mode
                    if (hasRenderedFirstFrame || isManualLinkPinned) {
                        cancelStallWatchdog()
                    } else if (!isStoppedForBackground && !isUserPaused) {
                        scheduleStallWatchdog(initialTimeoutFor(activeCandidate))
                    }
                }
                Player.STATE_BUFFERING -> {
                    if (!isManualLinkPinned && !isStoppedForBackground && !isUserPaused && activeCandidate != null) {
                        scheduleStallWatchdog(
                            if (currentCandidateReachedReady && hasRenderedFirstFrame) {
                                rebufferTimeoutFor(activeCandidate)
                            } else {
                                initialTimeoutFor(activeCandidate)
                            }
                        )
                    }
                }
                Player.STATE_ENDED -> {
                    cancelStallWatchdog()
                    val gen = currentActiveGeneration()
                    if (!isManualLinkPinned && !isStoppedForBackground && !isUserPaused && gen >= 0) {
                        activeCandidate?.let { healthTracker.recordCandidateOutcome(it, succeeded = false) }
                        mainHandler.post { tryNextCandidateOrFallback(gen, failoverReason = "Stream ended") }
                    }
                }
                Player.STATE_IDLE -> cancelStallWatchdog()
            }
        }

        override fun onRenderedFirstFrame() {
            hasRenderedFirstFrame = true
            autoRetryCount = 0
            cancelStallWatchdog()
            val cand = activeCandidate
            if (cand != null && candidateStartUptimeMs > 0L) {
                val startupMs = (SystemClock.uptimeMillis() - candidateStartUptimeMs).coerceAtLeast(1L)
                healthTracker.recordCandidateOutcome(cand, succeeded = true, latencyMs = startupMs)
                Log.d(TAG, "First frame rendered in ${startupMs}ms for ${cand.url}")
            }
            listener.onRenderedFirstFrame()
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                listener.onVideoSizeChanged(
                    videoSize.width,
                    videoSize.height,
                    videoSize.pixelWidthHeightRatio
                )
            }
        }

        override fun onCues(cueGroup: CueGroup) {
            listener.onCues(cueGroup.cues)
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (activeExactHeight > 0) {
                val selectedMatches = tracks.groups.any { g ->
                    g.type == C.TRACK_TYPE_VIDEO && g.isSelected &&
                        (0 until g.length).any { i -> g.isTrackSelected(i) && g.getTrackFormat(i).height == activeExactHeight }
                }
                val hasTarget = tracks.groups.any { g ->
                    g.type == C.TRACK_TYPE_VIDEO &&
                        (0 until g.length).any { i -> g.getTrackFormat(i).height == activeExactHeight }
                }
                if (hasTarget && !selectedMatches) {
                    applyTrackConstraints(clearAudioOverride = false, clearVideoOverride = false)
                }
            }
            listener.onTracksUpdated()
        }

        override fun onPlayerError(error: PlaybackException) {
            cancelStallWatchdog()
            val cand = activeCandidate
            val httpCode = extractHttpStatusCode(error)
            if (httpCode > 0) {
                lastHttpStatusCode = httpCode
            }
            val reason = classifyErrorReason(error, httpCode)
            lastErrorMessage = "$reason (${error.errorCodeName})"
            Log.e(TAG, "Player error [$reason / http=$httpCode / ${error.errorCodeName}] url=${cand?.url}", error)

            val recentlyResumed = lastResumeUptimeMs > 0L &&
                (SystemClock.uptimeMillis() - lastResumeUptimeMs) in 1L..8_000L
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW ||
                (recentlyResumed && player.isCurrentMediaItemLive)
            ) {
                lastResumeUptimeMs = 0L
                isUserPaused = false
                player.seekToDefaultPosition()
                player.prepare()
                player.playWhenReady = true
                return
            }

            // Automatic Widevine L3 <-> L1 fallback on the same MPD link before switching servers
            if (cand is PlaybackCandidate.DirectDashWidevine &&
                !widevineForcedL3ForCurrent &&
                isDrmError(error)
            ) {
                widevineForcedL3ForCurrent = true
                Log.w(TAG, "Retrying Widevine MPD with hardware default securityLevel: ${cand.url}")
                mainHandler.post {
                    if (session.isActiveGeneration(lastGen)) {
                        prepareWithExoPlayer(cand, forceWidevineL3 = false)
                    }
                }
                return
            }

            // Automatic ClearKey <-> Widevine cross-scheme retry if an MPD's DRM scheme was misclassified
            if (!dashSchemeSwappedForCurrent && isDrmError(error)) {
                val swapped: PlaybackCandidate? = when (cand) {
                    is PlaybackCandidate.DirectDashClearKey -> if (cand.licenseUrl.startsWith("http", ignoreCase = true)) {
                        PlaybackCandidate.DirectDashWidevine(
                            cand.url, cand.licenseUrl, cand.userAgent, cand.cookie, cand.headers, cand.sourceIndex, cand.provider, cand.title
                        )
                    } else null
                    is PlaybackCandidate.DirectDashWidevine -> PlaybackCandidate.DirectDashClearKey(
                        cand.url, cand.licenseUrl, cand.userAgent, cand.cookie, cand.headers, cand.sourceIndex, cand.provider, cand.title
                    )
                    else -> null
                }
                if (swapped != null) {
                    dashSchemeSwappedForCurrent = true
                    Log.w(TAG, "Retrying MPD with alternate DRM scheme: ${swapped::class.simpleName}")
                    mainHandler.post {
                        if (session.isActiveGeneration(lastGen)) {
                            prepareWithExoPlayer(swapped, forceWidevineL3 = true)
                        }
                    }
                    return
                }
            }

            // Automatic HTTP/1.1 retry for DASH/MPD servers that reset HTTP/2 streams
            if ((cand is PlaybackCandidate.DirectDashClearKey || cand is PlaybackCandidate.DirectDashWidevine) &&
                !dashHttp1FallbackForCurrent &&
                (error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT)
            ) {
                dashHttp1FallbackForCurrent = true
                Log.w(TAG, "Retrying MPD over HTTP/1.1: ${cand.url}")
                mainHandler.post {
                    if (session.isActiveGeneration(lastGen)) {
                        prepareWithExoPlayer(cand, forceWidevineL3 = !widevineForcedL3ForCurrent)
                    }
                }
                return
            }

            // Automatic HLS chunkless-off retry for HLS fMP4/CMAF proxies or non-standard playlists
            if (cand is PlaybackCandidate.DirectHls &&
                !hlsChunklessDisabledForCurrent &&
                (error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ||
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED)
            ) {
                hlsChunklessDisabledForCurrent = true
                Log.w(TAG, "Retrying HLS with chunkless preparation disabled: ${cand.url}")
                mainHandler.post {
                    if (session.isActiveGeneration(lastGen)) {
                        prepareWithExoPlayer(cand, forceWidevineL3 = true)
                    }
                }
                return
            }

            // Automatic format-sniffing & container fallback when a stream reports unsupported/malformed format
            // (e.g. extensionless IPTV URLs serving HLS/DASH, or .m3u8 URLs serving raw MPEG-TS).
            if (cand != null &&
                !formatProbeInFlight &&
                isFormatError(error) &&
                (cand.url.startsWith("http://", ignoreCase = true) || cand.url.startsWith("https://", ignoreCase = true))
            ) {
                val gen = currentActiveGeneration()
                if (gen >= 0) {
                    probeAndRetryAlternateFormatAsync(gen, cand, reason)
                    return
                }
            }

            // Automatic ZeeAuthLazy token refresh once on HTTP 401/403/410 for __hdnea__/Jio streams
            if (cand != null &&
                !zeeTokenRetriedForCurrent &&
                HttpStatusHelper.isStaleAuthStatus(httpCode) &&
                ZeeRepository.isHdneaCandidate(cand.url, cand.cookie)
            ) {
                zeeTokenRetriedForCurrent = true
                val gen = lastGen
                Log.w(TAG, "Attempting ZeeAuthLazy token refresh after HTTP $httpCode: ${cand.url}")
                ioExecutor.execute {
                    val (freshUrl, freshCookie) = ZeeRepository.applyLazyTokenRefresh(
                        url = cand.url,
                        cookie = cand.cookie,
                        title = cand.title.ifBlank { activeChannel?.name.orEmpty() },
                        forceFetch = true
                    )
                    val changed = freshUrl != cand.url || freshCookie != cand.cookie
                    mainHandler.post {
                        if (!session.isActiveGeneration(gen)) return@post
                        if (changed) {
                            val updated = copyCandidateWithAuth(cand, freshUrl, freshCookie)
                            activeCandidate = updated
                            prepareWithExoPlayer(updated, forceWidevineL3 = true)
                        } else if (isManualLinkPinned) {
                            listener.onPlaybackStateChanged(isBuffering = false, isPlaying = false)
                            listener.onChannelFailed(friendlyFailureMessage())
                            activeChannel?.let { listener.onStaleLinkDetected(it, httpCode) }
                        } else {
                            tryNextCandidateOrFallback(gen, failoverReason = reason)
                        }
                    }
                }
                return
            }

            if (cand != null) {
                healthTracker.recordCandidateOutcome(cand, succeeded = false)
            }

            val gen = currentActiveGeneration()
            if (gen >= 0) {
                if (isManualLinkPinned) {
                    listener.onPlaybackStateChanged(isBuffering = false, isPlaying = false)
                    val detail = friendlyFailureMessage()
                    listener.onChannelFailed(
                        if (detail == "Channel temporarily unavailable") "Selected link unavailable" else detail
                    )
                    val ch = activeChannel
                    if (ch != null && HttpStatusHelper.isStaleAuthStatus(lastHttpStatusCode)) {
                        listener.onStaleLinkDetected(ch, lastHttpStatusCode)
                    }
                } else {
                    mainHandler.post { tryNextCandidateOrFallback(gen, failoverReason = reason) }
                }
            }
        }
    }

    private var player: ExoPlayer = buildPlayer()

    private fun buildPlayer(): ExoPlayer {
        val delayMs = liveDelaySeconds * 1000
        val minBuf = max(bufferPreset.minBufferMs, delayMs + 4_000)
        val maxBuf = max(bufferPreset.maxBufferMs, minBuf + 15_000)
        val playbackBufMs = bufferPreset.playbackBufferMs.coerceAtLeast(1_000).coerceAtMost(minBuf)
        val rebufferMs = bufferPreset.rebufferMs.coerceAtLeast(2_000).coerceAtMost(minBuf)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(minBuf, maxBuf, playbackBufMs, rebufferMs)
            .setBackBuffer(8_000, true)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        // Stable live-TV ABR selector: avoid premature upswitches that starve playback and freeze frames
        val adaptiveFactory = AdaptiveTrackSelection.Factory(
            /* minDurationForQualityIncreaseMs = */ 6_000,
            /* maxDurationForQualityDecreaseMs = */ 15_000,
            /* minDurationToRetainAfterDiscardMs = */ 10_000,
            /* bandwidthFraction = */ 0.70f
        )
        val trackSelector = DefaultTrackSelector(context.applicationContext, adaptiveFactory)
        val bandwidthMeter = DefaultBandwidthMeter.Builder(context.applicationContext)
            .setInitialBitrateEstimate(1_500_000L)
            .build()

        val renderersFactory = DefaultRenderersFactory(context.applicationContext)
            .setEnableDecoderFallback(true)
            // Disable async MediaCodec queueing to prevent rainbow/grey macroblock corruption on ClearKey/DRM live MPDs
            .forceDisableMediaCodecAsynchronousQueueing()
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(context.applicationContext, renderersFactory)
            .setTrackSelector(trackSelector)
            .setBandwidthMeter(bandwidthMeter)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
                if (useTextureView && textureView != null) {
                    setVideoTextureView(textureView)
                } else {
                    surfaceView.setSecure(false)
                    setVideoSurfaceView(surfaceView)
                }
                playWhenReady = true
                addListener(playerListener)
            }
    }

    fun setUseTextureView(enable: Boolean) {
        val targetUseTexture = enable && textureView != null
        if (useTextureView == targetUseTexture) return
        useTextureView = targetUseTexture
        if (useTextureView && textureView != null) {
            player.clearVideoSurfaceView(surfaceView)
            player.setVideoTextureView(textureView)
        } else {
            textureView?.let { player.clearVideoTextureView(it) }
            surfaceView.setSecure(false)
            player.setVideoSurfaceView(surfaceView)
        }
    }

    private fun currentActiveGeneration(): Long =
        if (session.isActiveGeneration(lastGen)) lastGen else -1L

    fun setAutoFailoverEnabled(enabled: Boolean) {
        autoFailoverEnabled = enabled
        if (!enabled) cancelStallWatchdog()
    }

    fun resetFailoverHealth() {
        healthTracker.reset()
    }

    fun playChannel(
        channel: Channel,
        preferredProvider: String?,
        preferredLanguageName: String?,
        defaultMaxHeight: Int,
        preferredLinkUrl: String? = null
    ) {
        autoRetryCount = 0
        playChannelInternal(channel, preferredProvider, preferredLanguageName, defaultMaxHeight, preferredLinkUrl)
    }

    private fun playChannelInternal(
        channel: Channel,
        preferredProvider: String?,
        preferredLanguageName: String?,
        defaultMaxHeight: Int,
        preferredLinkUrl: String? = null
    ) {
        cancelStallWatchdog()
        cancelInFlightFallback()
        listener.onCues(emptyList())

        isStoppedForBackground = false
        isUserPaused = false
        lastResumeUptimeMs = 0L
        currentCandidateReachedReady = false
        hasRenderedFirstFrame = false
        widevineForcedL3ForCurrent = false
        lastErrorMessage = ""
        lastHttpStatusCode = 0
        synchronized(fetchedBridgeSourceIndices) {
            fetchedBridgeSourceIndices.clear()
            inFlightBridgeSourceIndices.clear()
        }
        awaitingBridgeFallback = false

        val tracker = if (preferredLinkUrl.isNullOrBlank()) healthTracker else null
        val gen = session.startNewTune(channel, preferredProvider, tracker)
        lastGen = gen
        activeChannel = channel
        activePreferredProvider = preferredProvider
        activePreferredLinkUrl = preferredLinkUrl
        activePreferredLangName = preferredLanguageName
        activeCandidate = null
        preferredLangCode = mapLanguageToIso(preferredLanguageName)
        activeMaxHeight = defaultMaxHeight
        activeExactHeight = 0

        candidates = StreamResolver.buildDirectCandidates(
            channel = channel,
            preferredProvider = preferredProvider,
            healthTracker = tracker,
            preferredLinkUrl = preferredLinkUrl,
            streamPriority = streamFormatPriority
        ).toMutableList()

        isManualLinkPinned = !preferredLinkUrl.isNullOrBlank() &&
            candidates.any { it.url == preferredLinkUrl }
        candidateIndex = -1
        listener.onPlaybackStateChanged(isBuffering = true, isPlaying = false)

        if (candidates.isEmpty()) {
            player.stop()
            player.clearMediaItems()
            tryBridgeFallbackAsync(gen, failoverReason = null)
        } else {
            // Delay backup prefetch slightly so it never competes with first-frame loading on zap
            schedulePrefetchBackupLinks(gen, channel)
            tryNextCandidateOrFallback(gen, failoverReason = null)
        }
    }

    private fun schedulePrefetchBackupLinks(gen: Long, channel: Channel) {
        pendingPrefetchRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            if (session.isActiveGeneration(gen)) {
                prefetchBackupLinksAsync(gen, channel)
            }
        }
        pendingPrefetchRunnable = r
        mainHandler.postDelayed(r, PREFETCH_DELAY_MS)
    }

    fun getAvailableCandidates(): List<PlaybackCandidate> = candidates.toList()

    fun getActiveCandidate(): PlaybackCandidate? = activeCandidate

    fun isManualLinkPinned(): Boolean = isManualLinkPinned

    fun selectCandidate(candidate: PlaybackCandidate) {
        val gen = currentActiveGeneration().takeIf { it >= 0 } ?: return
        cancelStallWatchdog()
        cancelInFlightFallback()
        listener.onCues(emptyList())
        isUserPaused = false
        isManualLinkPinned = true
        activePreferredLinkUrl = candidate.url
        widevineForcedL3ForCurrent = false
        val idx = candidates.indexOfFirst { it.url == candidate.url && it.provider == candidate.provider }
        if (idx >= 0) {
            candidateIndex = idx
        } else {
            candidates.add(candidate)
            candidateIndex = candidates.lastIndex
        }
        prepareCandidate(candidates[candidateIndex], forceWidevineL3 = true)
    }

    fun selectAutomaticMode() {
        val ch = activeChannel ?: return
        playChannel(
            channel = ch,
            preferredProvider = activePreferredProvider,
            preferredLanguageName = activePreferredLangName,
            defaultMaxHeight = activeMaxHeight,
            preferredLinkUrl = null
        )
    }

    private fun prefetchBackupLinksAsync(gen: Long, channel: Channel) {
        if (channel.sources.isEmpty()) return
        prefetchFuture?.cancel(true)
        val ordered = StreamResolver.orderSourcesForChannel(channel, activePreferredProvider)
        prefetchFuture = ioExecutor.submit {
            for ((srcIdx, source) in ordered) {
                if (!session.isActiveGeneration(gen) || Thread.currentThread().isInterrupted) return@submit
                if (source.addonBase.isBlank() || source.rawCncId.isBlank()) continue
                val shouldFetch = synchronized(fetchedBridgeSourceIndices) {
                    if (srcIdx in fetchedBridgeSourceIndices || srcIdx in inFlightBridgeSourceIndices) {
                        false
                    } else {
                        inFlightBridgeSourceIndices.add(srcIdx)
                    }
                }
                if (!shouldFetch) continue
                val fetched = try {
                    fetchBridgeForSource(gen, source, srcIdx)
                } finally {
                    synchronized(fetchedBridgeSourceIndices) {
                        inFlightBridgeSourceIndices.remove(srcIdx)
                        if (session.isActiveGeneration(gen) && !Thread.currentThread().isInterrupted) {
                            fetchedBridgeSourceIndices.add(srcIdx)
                        }
                    }
                }
                if (session.isActiveGeneration(gen)) {
                    val ranked = if (autoFailoverEnabled) healthTracker.rankCandidates(fetched) else fetched
                    mainHandler.post {
                        if (!session.isActiveGeneration(gen)) return@post
                        val insertAt = candidates.size
                        for (c in ranked) {
                            if (candidates.none { it.url == c.url }) {
                                candidates.add(c)
                            }
                        }
                        if (awaitingBridgeFallback) {
                            if (candidates.size > insertAt) {
                                awaitingBridgeFallback = false
                                candidateIndex = insertAt - 1
                                tryNextCandidateOrFallback(gen, failoverReason = null)
                            } else {
                                val stillInFlight = synchronized(fetchedBridgeSourceIndices) {
                                    inFlightBridgeSourceIndices.isNotEmpty()
                                }
                                if (!stillInFlight) {
                                    awaitingBridgeFallback = false
                                    tryBridgeFallbackAsync(gen, failoverReason = null)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun fetchBackupLinksAsync(onLoaded: (Int) -> Unit) {
        val channel = activeChannel ?: run {
            onLoaded(0)
            return
        }
        val gen = currentActiveGeneration().takeIf { it >= 0 } ?: run {
            onLoaded(0)
            return
        }
        val ordered = StreamResolver.orderSourcesForChannel(channel, activePreferredProvider)
        ioExecutor.execute {
            val discovered = ArrayList<PlaybackCandidate>()
            for ((srcIdx, source) in ordered) {
                if (!session.isActiveGeneration(gen)) return@execute
                if (source.addonBase.isBlank() || source.rawCncId.isBlank()) continue
                synchronized(fetchedBridgeSourceIndices) { fetchedBridgeSourceIndices.add(srcIdx) }
                discovered.addAll(fetchBridgeForSource(gen, source, srcIdx))
            }
            mainHandler.post {
                if (!session.isActiveGeneration(gen)) return@post
                var added = 0
                val ranked = if (autoFailoverEnabled) healthTracker.rankCandidates(discovered) else discovered
                for (c in ranked) {
                    if (candidates.none { it.url == c.url }) {
                        candidates.add(c)
                        added++
                    }
                }
                onLoaded(added)
            }
        }
    }

    fun getActiveStreamSnapshot(): ActiveStreamSnapshot? {
        val ch = activeChannel ?: return null
        return ActiveStreamSnapshot(ch, activeCandidate)
    }

    fun getLastErrorMessage(): String = lastErrorMessage

    fun setStreamFormatPriority(priority: StreamFormatPriority) {
        streamFormatPriority = priority
    }

    fun updatePreferences(preferredLanguageName: String?, defaultMaxHeight: Int) {
        activePreferredLangName = preferredLanguageName
        preferredLangCode = mapLanguageToIso(preferredLanguageName)
        activeMaxHeight = defaultMaxHeight
        activeExactHeight = 0
        applyTrackConstraints(clearAudioOverride = false, clearVideoOverride = true)
    }

    fun updateBufferSettings(preset: BufferPreset, delaySeconds: Int) {
        if (bufferPreset == preset && liveDelaySeconds == delaySeconds) return
        bufferPreset = preset
        liveDelaySeconds = delaySeconds
        val old = player
        old.removeListener(playerListener)
        old.release()
        player = buildPlayer()
        val ch = activeChannel
        if (ch != null && !isStoppedForBackground) {
            playChannel(ch, activePreferredProvider, activePreferredLangName, activeMaxHeight, activePreferredLinkUrl)
        }
    }

    fun stopForBackground() {
        isStoppedForBackground = true
        isUserPaused = false
        lastResumeUptimeMs = 0L
        session.invalidate()
        cancelStallWatchdog()
        cancelInFlightFallback()
        player.playWhenReady = false
        player.stop()
        player.clearMediaItems()
        listener.onCues(emptyList())
        listener.onPlaybackStateChanged(isBuffering = false, isPlaying = false)
    }

    fun resumeCurrentChannel() {
        if (!isStoppedForBackground) return
        isUserPaused = false
        val ch = activeChannel ?: return
        playChannel(ch, activePreferredProvider, activePreferredLangName, activeMaxHeight, activePreferredLinkUrl)
    }

    fun isPaused(): Boolean = isUserPaused

    fun togglePauseResume(): Boolean {
        val ch = activeChannel ?: return false
        return if (!isUserPaused) {
            isUserPaused = true
            cancelStallWatchdog()
            player.playWhenReady = false
            listener.onPlaybackStateChanged(isBuffering = false, isPlaying = false)
            true
        } else {
            isUserPaused = false
            lastResumeUptimeMs = SystemClock.uptimeMillis()
            val state = player.playbackState
            if (isStoppedForBackground || state == Player.STATE_IDLE || state == Player.STATE_ENDED) {
                playChannel(ch, activePreferredProvider, activePreferredLangName, activeMaxHeight, activePreferredLinkUrl)
            } else {
                player.playWhenReady = true
            }
            false
        }
    }

    private fun scheduleStallWatchdog(timeoutMs: Long) {
        mainHandler.removeCallbacks(stallWatchdogRunnable)
        mainHandler.postDelayed(stallWatchdogRunnable, timeoutMs)
    }

    private fun cancelStallWatchdog() {
        mainHandler.removeCallbacks(stallWatchdogRunnable)
    }

    private fun cancelInFlightFallback() {
        pendingPrefetchRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingPrefetchRunnable = null
        pendingAutoRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingAutoRetryRunnable = null
        awaitingBridgeFallback = false
        formatProbeInFlight = false
        synchronized(fetchedBridgeSourceIndices) { inFlightBridgeSourceIndices.clear() }
        currentFallbackFuture?.cancel(true)
        currentFallbackFuture = null
        prefetchFuture?.cancel(true)
        prefetchFuture = null
        activeBridgeCall.getAndSet(null)?.cancel()
    }

    private fun isFormatError(error: PlaybackException): Boolean = when (error.errorCode) {
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE -> true
        else -> false
    }

    private fun candidateFormatOf(cand: PlaybackCandidate): StreamFormat = when (cand) {
        is PlaybackCandidate.DirectDashClearKey,
        is PlaybackCandidate.DirectDashWidevine -> StreamFormat.DASH
        is PlaybackCandidate.DirectHls,
        is PlaybackCandidate.BridgeProxyHls -> StreamFormat.HLS
        is PlaybackCandidate.DirectProgressive -> cand.format
    }

    private fun rebuildCandidateWithFormat(
        cand: PlaybackCandidate,
        targetFormat: StreamFormat,
        newUrl: String
    ): PlaybackCandidate = when (targetFormat) {
        StreamFormat.HLS -> {
            if (StreamResolver.isBridgeProxyUrl(newUrl)) {
                PlaybackCandidate.BridgeProxyHls(
                    url = newUrl,
                    userAgent = cand.userAgent,
                    cookie = cand.cookie,
                    headers = cand.headers,
                    sourceIndex = cand.sourceIndex,
                    provider = cand.provider,
                    title = cand.title
                )
            } else {
                PlaybackCandidate.DirectHls(
                    url = newUrl,
                    userAgent = cand.userAgent,
                    cookie = cand.cookie,
                    headers = cand.headers,
                    sourceIndex = cand.sourceIndex,
                    provider = cand.provider,
                    title = cand.title
                )
            }
        }
        StreamFormat.DASH -> {
            val lic = when (cand) {
                is PlaybackCandidate.DirectDashClearKey -> cand.licenseUrl
                is PlaybackCandidate.DirectDashWidevine -> cand.licenseUrl
                else -> ""
            }
            PlaybackCandidate.DirectDashClearKey(
                url = newUrl,
                licenseUrl = lic,
                userAgent = cand.userAgent,
                cookie = cand.cookie,
                headers = cand.headers,
                sourceIndex = cand.sourceIndex,
                provider = cand.provider,
                title = cand.title
            )
        }
        StreamFormat.SMOOTH_STREAMING,
        StreamFormat.MP4,
        StreamFormat.PROGRESSIVE,
        StreamFormat.RTSP,
        StreamFormat.AUTO -> PlaybackCandidate.DirectProgressive(
            url = newUrl,
            userAgent = cand.userAgent,
            cookie = cand.cookie,
            headers = cand.headers,
            sourceIndex = cand.sourceIndex,
            provider = cand.provider,
            format = targetFormat,
            title = cand.title
        )
    }

    private fun probeAndRetryAlternateFormatAsync(
        gen: Long,
        cand: PlaybackCandidate,
        originalReason: String
    ) {
        val currentFmt = candidateFormatOf(cand)
        triedFormatsForCurrent.add(currentFmt)
        formatProbeInFlight = true
        ioExecutor.execute {
            var sniffedFormat: StreamFormat? = null
            var finalUrl = cand.url
            try {
                val reqBuilder = Request.Builder()
                    .url(cand.url)
                    .get()
                    .header("Range", "bytes=0-1023")
                    .header("User-Agent", cand.userAgent.ifBlank { "cnc-tv/1.0 (AndroidTV)" })
                if (cand.cookie.isNotBlank()) {
                    reqBuilder.header("Cookie", cand.cookie)
                }
                for ((k, v) in cand.headers) {
                    if (!k.equals("User-Agent", ignoreCase = true) &&
                        !k.equals("Cookie", ignoreCase = true) &&
                        !k.equals("Range", ignoreCase = true) &&
                        v.isNotEmpty()
                    ) {
                        reqBuilder.header(k, v)
                    }
                }
                sharedOkHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    finalUrl = resp.request.url.toString()
                    val contentType = resp.header("Content-Type").orEmpty()
                    val buf = ByteArray(1024)
                    var readTotal = 0
                    resp.body?.byteStream()?.use { stream ->
                        while (readTotal < buf.size) {
                            val n = stream.read(buf, readTotal, buf.size - readTotal)
                            if (n <= 0) break
                            readTotal += n
                        }
                    }
                    val prefix = if (readTotal == buf.size) buf else buf.copyOf(readTotal)
                    sniffedFormat = StreamResolver.detectFormatFromProbe(contentType, prefix, finalUrl)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Format probe failed for ${cand.url}: ${e.message}")
            }

            mainHandler.post {
                formatProbeInFlight = false
                if (!session.isActiveGeneration(gen)) return@post
                val fallbackOrder = when (currentFmt) {
                    StreamFormat.HLS -> listOf(StreamFormat.PROGRESSIVE, StreamFormat.DASH)
                    StreamFormat.DASH -> listOf(StreamFormat.HLS, StreamFormat.PROGRESSIVE)
                    else -> listOf(StreamFormat.HLS, StreamFormat.DASH)
                }
                val chosen = listOfNotNull(sniffedFormat)
                    .plus(fallbackOrder)
                    .firstOrNull { it != StreamFormat.AUTO && it !in triedFormatsForCurrent }
                if (chosen != null) {
                    triedFormatsForCurrent.add(chosen)
                    hlsChunklessDisabledForCurrent = (chosen == StreamFormat.HLS)
                    val retried = rebuildCandidateWithFormat(cand, chosen, finalUrl)
                    activeCandidate = retried
                    Log.w(TAG, "Retrying ${cand.url} with alternate format $chosen (sniffed=$sniffedFormat)")
                    prepareWithExoPlayer(retried, forceWidevineL3 = true)
                } else {
                    healthTracker.recordCandidateOutcome(cand, succeeded = false)
                    if (isManualLinkPinned) {
                        listener.onPlaybackStateChanged(isBuffering = false, isPlaying = false)
                        listener.onChannelFailed(friendlyFailureMessage())
                    } else {
                        tryNextCandidateOrFallback(gen, failoverReason = originalReason)
                    }
                }
            }
        }
    }

    private fun isDrmError(error: PlaybackException): Boolean = when (error.errorCode) {
        PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
        PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR,
        PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION,
        PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED,
        PlaybackException.ERROR_CODE_DRM_SYSTEM_ERROR,
        PlaybackException.ERROR_CODE_DRM_UNSPECIFIED -> true
        else -> false
    }

    private fun extractHttpStatusCode(error: Throwable?): Int {
        var cur: Throwable? = error
        var depth = 0
        while (cur != null && depth < 12) {
            if (cur is HttpDataSource.InvalidResponseCodeException) {
                return cur.responseCode
            }
            cur = cur.cause
            depth++
        }
        return 0
    }

    private fun classifyErrorReason(error: PlaybackException, httpCode: Int = 0): String = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Network error"
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
            if (httpCode > 0) "Server error HTTP $httpCode" else "Server error"
        PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED -> "HTTP blocked"
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> "Unsupported format"
        PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
        PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR,
        PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION,
        PlaybackException.ERROR_CODE_DRM_SCHEME_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED,
        PlaybackException.ERROR_CODE_DRM_SYSTEM_ERROR -> "DRM error"
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED -> "Decoder error"
        else -> "Playback error"
    }

    private fun tryNextCandidateOrFallback(gen: Long, failoverReason: String? = null) {
        if (!session.isActiveGeneration(gen)) return
        cancelStallWatchdog()
        candidateIndex++
        if (candidateIndex < candidates.size) {
            val next = candidates[candidateIndex]
            widevineForcedL3ForCurrent = false
            if (failoverReason != null && autoFailoverEnabled) {
                listener.onFailoverEvent(failoverReason, StreamResolver.displayLabel(next, candidateIndex))
            }
            // Start Widevine with L3 first (matching original cnctv behavior so L1 CDMs never hang sideloaded APKs)
            prepareCandidate(next, forceWidevineL3 = true)
        } else {
            tryBridgeFallbackAsync(gen, failoverReason)
        }
    }

    private fun fetchBridgeForSource(
        gen: Long,
        source: app.cnctv.data.model.StreamSource,
        sourceIdx: Int
    ): List<PlaybackCandidate> {
        if (!session.isActiveGeneration(gen)) return emptyList()
        if (source.addonBase.isBlank() || source.rawCncId.isBlank()) return emptyList()
        var call: okhttp3.Call? = null
        val addonHostKey = ServerHealthTracker.extractHostKey(source.addonBase)
        return try {
            val encodedId = URLEncoder.encode(source.rawCncId, "UTF-8")
            val ep = "${source.addonBase}/stream/tv/$encodedId.json"
            val req = Request.Builder()
                .url(ep)
                .get()
                .header("User-Agent", "cnc-tv/1.0 (AndroidTV)")
                .build()
            call = sharedOkHttpClient.newCall(req)
            activeBridgeCall.set(call)
            call.execute().use { resp ->
                if (resp.isSuccessful && session.isActiveGeneration(gen)) {
                    val body = resp.body?.string().orEmpty()
                    healthTracker.recordSuccess(addonHostKey)
                    StreamResolver.parseBridgeStreamResponse(body, sourceIdx, source.provider)
                } else {
                    healthTracker.recordFailure(addonHostKey)
                    emptyList()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Bridge lookup failed for ${source.provider}: ${e.message}")
            healthTracker.recordFailure(addonHostKey)
            emptyList()
        } finally {
            activeBridgeCall.compareAndSet(call, null)
        }
    }

    private fun tryBridgeFallbackAsync(gen: Long, failoverReason: String? = null) {
        val channel = activeChannel ?: return
        var sourceIdx = session.nextBridgeSourceIndex(gen)
        while (sourceIdx >= 0 && synchronized(fetchedBridgeSourceIndices) {
                sourceIdx in fetchedBridgeSourceIndices || sourceIdx in inFlightBridgeSourceIndices
            }
        ) {
            sourceIdx = session.nextBridgeSourceIndex(gen)
        }
        if (sourceIdx < 0) {
            val waitingForPrefetch = synchronized(fetchedBridgeSourceIndices) {
                inFlightBridgeSourceIndices.isNotEmpty()
            }
            if (waitingForPrefetch) {
                awaitingBridgeFallback = true
                listener.onPlaybackStateChanged(isBuffering = true, isPlaying = false)
                Log.d(TAG, "Waiting for in-flight bridge prefetch before reporting failure")
                return
            }
            awaitingBridgeFallback = false
            cancelStallWatchdog()
            val permanentClientError = HttpStatusHelper.isNonRetryableClientStatus(lastHttpStatusCode)
            if (!isManualLinkPinned &&
                !isStoppedForBackground &&
                !isUserPaused &&
                !permanentClientError &&
                autoRetryCount < MAX_AUTO_RETRIES
            ) {
                autoRetryCount++
                val delayMs = autoRetryCount * 1_500L
                val chToRetry = channel
                val prefProv = activePreferredProvider
                val prefLang = activePreferredLangName
                val maxH = activeMaxHeight
                val prefLink = activePreferredLinkUrl
                listener.onPlaybackStateChanged(isBuffering = true, isPlaying = false)
                listener.onSourceInfoChanged("Reconnecting ($autoRetryCount/$MAX_AUTO_RETRIES)...")
                pendingAutoRetryRunnable?.let { mainHandler.removeCallbacks(it) }
                val r = Runnable {
                    pendingAutoRetryRunnable = null
                    if (session.isActiveGeneration(gen) && !isStoppedForBackground && !isUserPaused) {
                        playChannelInternal(chToRetry, prefProv, prefLang, maxH, prefLink)
                    }
                }
                pendingAutoRetryRunnable = r
                mainHandler.postDelayed(r, delayMs)
                return
            }
            listener.onPlaybackStateChanged(isBuffering = false, isPlaying = false)
            listener.onChannelFailed(friendlyFailureMessage())
            if (HttpStatusHelper.isStaleAuthStatus(lastHttpStatusCode)) {
                listener.onStaleLinkDetected(channel, lastHttpStatusCode)
            }
            return
        }
        synchronized(fetchedBridgeSourceIndices) {
            inFlightBridgeSourceIndices.add(sourceIdx)
        }
        val source = channel.sources.getOrNull(sourceIdx) ?: run {
            synchronized(fetchedBridgeSourceIndices) {
                inFlightBridgeSourceIndices.remove(sourceIdx)
                fetchedBridgeSourceIndices.add(sourceIdx)
            }
            tryBridgeFallbackAsync(gen, failoverReason)
            return
        }

        if (failoverReason != null && autoFailoverEnabled) {
            listener.onFailoverEvent(failoverReason, "${source.provider} backup")
        }
        listener.onPlaybackStateChanged(isBuffering = true, isPlaying = false)
        currentFallbackFuture = ioExecutor.submit {
            val bridgeCandidates = try {
                fetchBridgeForSource(gen, source, sourceIdx)
            } finally {
                synchronized(fetchedBridgeSourceIndices) {
                    inFlightBridgeSourceIndices.remove(sourceIdx)
                    if (session.isActiveGeneration(gen)) {
                        fetchedBridgeSourceIndices.add(sourceIdx)
                    }
                }
            }
            mainHandler.post {
                if (!session.isActiveGeneration(gen)) return@post
                if (bridgeCandidates.isEmpty()) {
                    tryBridgeFallbackAsync(gen, failoverReason = "No backup stream")
                } else {
                    val ranked = if (autoFailoverEnabled) healthTracker.rankCandidates(bridgeCandidates) else bridgeCandidates
                    val insertAt = candidates.size
                    for (c in ranked) {
                        if (candidates.none { it.url == c.url }) {
                            candidates.add(c)
                        }
                    }
                    if (candidates.size > insertAt) {
                        awaitingBridgeFallback = false
                        candidateIndex = insertAt - 1
                        tryNextCandidateOrFallback(gen, failoverReason = null)
                    } else {
                        tryBridgeFallbackAsync(gen, failoverReason = "No new backup link")
                    }
                }
            }
        }
    }

    private fun friendlyFailureMessage(): String = when {
        lastErrorMessage.contains("DRM", ignoreCase = true) -> "DRM license failed"
        lastHttpStatusCode > 0 -> HttpStatusHelper.formatFailureMessage(lastHttpStatusCode)
        lastErrorMessage.contains("Server error", ignoreCase = true) -> "Server refused stream"
        lastErrorMessage.contains("Network error", ignoreCase = true) -> "Network error"
        lastErrorMessage.contains("Unsupported format", ignoreCase = true) -> "Unsupported stream format"
        lastErrorMessage.contains("HTTP blocked", ignoreCase = true) -> "HTTP stream blocked"
        lastErrorMessage.contains("Decoder error", ignoreCase = true) -> "Decoder error"
        else -> "Channel temporarily unavailable"
    }

    private fun initialTimeoutFor(cand: PlaybackCandidate?): Long = when (cand) {
        is PlaybackCandidate.BridgeProxyHls -> BRIDGE_CONNECT_TIMEOUT_MS
        is PlaybackCandidate.DirectDashClearKey,
        is PlaybackCandidate.DirectDashWidevine -> DASH_CONNECT_TIMEOUT_MS
        else -> CONNECT_TIMEOUT_MS
    }

    private fun rebufferTimeoutFor(cand: PlaybackCandidate?): Long = when (cand) {
        is PlaybackCandidate.BridgeProxyHls -> BRIDGE_REBUFFER_TIMEOUT_MS
        else -> REBUFFER_TIMEOUT_MS
    }

    private fun prepareCandidate(cand: PlaybackCandidate, forceWidevineL3: Boolean) {
        activeCandidate = cand
        currentCandidateReachedReady = false
        hasRenderedFirstFrame = false
        dashSchemeSwappedForCurrent = false
        dashHttp1FallbackForCurrent = false
        hlsChunklessDisabledForCurrent = false
        zeeTokenRetriedForCurrent = false
        formatProbeInFlight = false
        triedFormatsForCurrent.clear()
        candidateStartUptimeMs = SystemClock.uptimeMillis()
        val label = StreamResolver.displayLabel(cand, candidateIndex)
        listener.onSourceInfoChanged(label)
        if (SamsungTvPlusRepository.isJmp2Url(cand.url)) {
            val gen = lastGen
            ioExecutor.execute {
                val resolvedUrl = SamsungTvPlusRepository.resolveJmp2Redirect(cand.url)
                val updated = copyCandidateWithUrl(cand, resolvedUrl)
                mainHandler.post {
                    if (session.isActiveGeneration(gen) && activeCandidate === cand) {
                        activeCandidate = updated
                        prepareWithExoPlayer(updated, forceWidevineL3)
                    }
                }
            }
            return
        }
        if (ZeeRepository.isHdneaCandidate(cand.url, cand.cookie) &&
            ZeeRepository.isTokenExpiringSoon(cand.url, cand.cookie)
        ) {
            val gen = lastGen
            ioExecutor.execute {
                val (freshUrl, freshCookie) = ZeeRepository.applyLazyTokenRefresh(
                    url = cand.url,
                    cookie = cand.cookie,
                    title = cand.title.ifBlank { activeChannel?.name.orEmpty() },
                    forceFetch = false
                )
                val updated = copyCandidateWithAuth(cand, freshUrl, freshCookie)
                mainHandler.post {
                    if (session.isActiveGeneration(gen) && activeCandidate === cand) {
                        activeCandidate = updated
                        prepareWithExoPlayer(updated, forceWidevineL3)
                    }
                }
            }
            return
        }
        prepareWithExoPlayer(cand, forceWidevineL3)
    }

    private fun copyCandidateWithAuth(
        cand: PlaybackCandidate,
        newUrl: String,
        newCookie: String
    ): PlaybackCandidate {
        if (newUrl == cand.url && newCookie == cand.cookie) return cand
        return when (cand) {
            is PlaybackCandidate.DirectHls -> cand.copy(url = newUrl, cookie = newCookie)
            is PlaybackCandidate.DirectDashClearKey -> cand.copy(url = newUrl, cookie = newCookie)
            is PlaybackCandidate.DirectDashWidevine -> cand.copy(url = newUrl, cookie = newCookie)
            is PlaybackCandidate.DirectProgressive -> cand.copy(url = newUrl, cookie = newCookie)
            is PlaybackCandidate.BridgeProxyHls -> cand.copy(url = newUrl, cookie = newCookie)
        }
    }

    private fun copyCandidateWithUrl(cand: PlaybackCandidate, newUrl: String): PlaybackCandidate {
        if (newUrl == cand.url) return cand
        val detected = StreamResolver.detectFormat(newUrl)
        return when (cand) {
            is PlaybackCandidate.DirectHls -> cand.copy(url = newUrl)
            is PlaybackCandidate.DirectDashClearKey -> cand.copy(url = newUrl)
            is PlaybackCandidate.DirectDashWidevine -> cand.copy(url = newUrl)
            is PlaybackCandidate.DirectProgressive -> when (detected) {
                StreamFormat.HLS -> PlaybackCandidate.DirectHls(
                    url = newUrl,
                    userAgent = cand.userAgent,
                    cookie = cand.cookie,
                    headers = cand.headers,
                    sourceIndex = cand.sourceIndex,
                    provider = cand.provider,
                    title = cand.title
                )
                StreamFormat.DASH -> PlaybackCandidate.DirectDashClearKey(
                    url = newUrl,
                    licenseUrl = "",
                    userAgent = cand.userAgent,
                    cookie = cand.cookie,
                    headers = cand.headers,
                    sourceIndex = cand.sourceIndex,
                    provider = cand.provider,
                    title = cand.title
                )
                else -> cand.copy(url = newUrl, format = detected)
            }
            is PlaybackCandidate.BridgeProxyHls -> cand.copy(url = newUrl)
        }
    }

    private fun prepareWithExoPlayer(cand: PlaybackCandidate, forceWidevineL3: Boolean) {
        val isDash = cand is PlaybackCandidate.DirectDashClearKey || cand is PlaybackCandidate.DirectDashWidevine
        // Recreate ExoPlayer when switching between HLS and MPD/DRM so hardware MediaCodec never carries
        // stale reference frames or color-format state that causes green/pink macroblock corruption.
        val prevWasDash = lastPreparedWasDash
        if (prevWasDash != null && prevWasDash != isDash) {
            try {
                val old = player
                old.removeListener(playerListener)
                old.stop()
                old.clearMediaItems()
                old.release()
            } catch (_: Throwable) {
            }
            player = buildPlayer()
        }
        lastPreparedWasDash = isDash

        if (useTextureView && textureView != null) {
            player.setVideoTextureView(textureView)
        } else {
            surfaceView.setSecure(false)
            player.clearVideoSurfaceView(surfaceView)
            player.setVideoSurfaceView(surfaceView)
        }
        val label = StreamResolver.displayLabel(cand, candidateIndex)
        val dataSourceFactory = buildHttpDataSourceFactory(cand)
        Log.d(TAG, "Preparing via ExoPlayer [$label] url=${cand.url} forceL3=$forceWidevineL3")

        val mediaItemBuilder = MediaItem.Builder().setUri(Uri.parse(cand.url))
        when (cand) {
            is PlaybackCandidate.DirectDashClearKey,
            is PlaybackCandidate.DirectDashWidevine -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
            is PlaybackCandidate.DirectHls,
            is PlaybackCandidate.BridgeProxyHls -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            is PlaybackCandidate.DirectProgressive -> {
                when (cand.format) {
                    StreamFormat.MP4 -> mediaItemBuilder.setMimeType(MimeTypes.VIDEO_MP4)
                    StreamFormat.SMOOTH_STREAMING -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_SS)
                    StreamFormat.RTSP -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_RTSP)
                    else -> Unit // Let ExoPlayer sniff container format (MKV, WebM, TS, FLV, AAC, etc.)
                }
            }
        }

        if (liveDelaySeconds > 0 && cand !is PlaybackCandidate.DirectProgressive) {
            mediaItemBuilder.setLiveConfiguration(
                MediaItem.LiveConfiguration.Builder()
                    .setTargetOffsetMs(liveDelaySeconds * 1000L)
                    .build()
            )
        }
        val mediaItem = mediaItemBuilder.build()
        val isBridgeProxy = cand is PlaybackCandidate.BridgeProxyHls
        val minRetries = when {
            isDash -> DASH_MIN_RETRY_COUNT
            isBridgeProxy -> BRIDGE_MIN_RETRY_COUNT
            autoFailoverEnabled && !isManualLinkPinned -> FAILOVER_MIN_RETRY_COUNT
            else -> DefaultLoadErrorHandlingPolicy.DEFAULT_MIN_LOADABLE_RETRY_COUNT
        }
        val loadErrorPolicy = object : DefaultLoadErrorHandlingPolicy(minRetries) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val code = extractHttpStatusCode(loadErrorInfo.exception)
                // Don't waste retries on permanent/refused HTTP statuses (401/403/404/410) — fail over immediately
                if (HttpStatusHelper.isNonRetryableClientStatus(code)) {
                    return C.TIME_UNSET
                }
                return super.getRetryDelayMsFor(loadErrorInfo)
            }
        }

        val mediaSource: MediaSource = when (cand) {
            is PlaybackCandidate.DirectDashClearKey -> {
                DashMediaSource.Factory(dataSourceFactory)
                    .setDrmSessionManagerProvider {
                        if (cand.licenseUrl.isNotBlank()) {
                            buildClearKeyDrmManager(cand.licenseUrl, cand.userAgent, cand.cookie, cand.headers)
                        } else {
                            DrmSessionManager.DRM_UNSUPPORTED
                        }
                    }
                    .setLoadErrorHandlingPolicy(loadErrorPolicy)
                    .createMediaSource(mediaItem)
            }
            is PlaybackCandidate.DirectDashWidevine -> {
                DashMediaSource.Factory(dataSourceFactory)
                    .setDrmSessionManagerProvider {
                        buildWidevineDrmManager(cand.licenseUrl, dataSourceFactory, forceL3 = forceWidevineL3)
                    }
                    .setLoadErrorHandlingPolicy(loadErrorPolicy)
                    .createMediaSource(mediaItem)
            }
            is PlaybackCandidate.BridgeProxyHls -> {
                // Chunked fMP4/CMAF DASH-to-HLS proxy streams (/d/live.m3u8) expose EXT-X-MAP init segments;
                // disabling chunkless preparation avoids track/codec mismatches during startup.
                HlsMediaSource.Factory(dataSourceFactory)
                    .setAllowChunklessPreparation(false)
                    .setLoadErrorHandlingPolicy(loadErrorPolicy)
                    .createMediaSource(mediaItem)
            }
            is PlaybackCandidate.DirectHls -> {
                HlsMediaSource.Factory(dataSourceFactory)
                    .setAllowChunklessPreparation(!hlsChunklessDisabledForCurrent)
                    .setLoadErrorHandlingPolicy(loadErrorPolicy)
                    .createMediaSource(mediaItem)
            }
            is PlaybackCandidate.DirectProgressive -> {
                when (cand.format) {
                    StreamFormat.SMOOTH_STREAMING -> {
                        SsMediaSource.Factory(dataSourceFactory)
                            .setLoadErrorHandlingPolicy(loadErrorPolicy)
                            .createMediaSource(mediaItem)
                    }
                    StreamFormat.RTSP -> {
                        RtspMediaSource.Factory()
                            .setTimeoutMs(CONNECT_TIMEOUT_MS)
                            .createMediaSource(mediaItem)
                    }
                    else -> {
                        val extractorsFactory = DefaultExtractorsFactory()
                            .setConstantBitrateSeekingEnabled(true)
                            .setTsExtractorFlags(
                                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
                            )
                        DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
                            .setLoadErrorHandlingPolicy(loadErrorPolicy)
                            .createMediaSource(mediaItem)
                    }
                }
            }
        }

        // Stop previous pipeline cleanly so HLS <-> MPD switches never leave decoder/DRM stuck buffering
        player.stop()
        player.clearMediaItems()
        player.setMediaSource(mediaSource, true)
        applyTrackConstraints(clearAudioOverride = true, clearVideoOverride = false)
        player.prepare()
        player.playWhenReady = true
        listener.onPlaybackStateChanged(isBuffering = true, isPlaying = false)

        if (!isManualLinkPinned && !isStoppedForBackground && !isUserPaused) {
            scheduleStallWatchdog(
                if (currentCandidateReachedReady && hasRenderedFirstFrame) {
                    rebufferTimeoutFor(cand)
                } else {
                    initialTimeoutFor(cand)
                }
            )
        }
    }

    private fun buildHttpDataSourceFactory(cand: PlaybackCandidate): OkHttpDataSource.Factory {
        val headers = LinkedHashMap<String, String>()
        var resolvedUa = cand.userAgent.trim()
        var resolvedCookie = cand.cookie.trim()
        for ((k, v) in cand.headers) {
            when {
                k.equals("User-Agent", ignoreCase = true) -> if (resolvedUa.isBlank()) resolvedUa = v.trim()
                k.equals("Cookie", ignoreCase = true) -> if (resolvedCookie.isBlank()) resolvedCookie = v.trim()
                v.isNotEmpty() -> headers[k] = v
            }
        }
        if (resolvedCookie.isNotBlank()) {
            headers["Cookie"] = resolvedCookie
        }
        if (FastUrlMacroReplacer.isPlutoTvUrl(cand.url)) {
            headers.putIfAbsent(XiaomiTvPlusRepository.PLUTO_DNT_HEADER, XiaomiTvPlusRepository.PLUTO_DNT_VALUE)
        }
        val isDash = cand is PlaybackCandidate.DirectDashClearKey || cand is PlaybackCandidate.DirectDashWidevine
        val client = when {
            cand is PlaybackCandidate.BridgeProxyHls -> bridgeOkHttpClient
            isDash && dashHttp1FallbackForCurrent -> dashHttp1Client
            isDash -> dashOkHttpClient
            else -> fastOkHttpClient
        }
        return OkHttpDataSource.Factory(client)
            .setUserAgent(resolvedUa.ifBlank { "cnc-tv/1.0 (AndroidTV)" })
            .apply {
                if (headers.isNotEmpty()) setDefaultRequestProperties(headers)
            }
    }

    private fun buildClearKeyDrmManager(
        licenseUrl: String,
        userAgent: String,
        cookie: String,
        extraHeaders: Map<String, String>
    ): DrmSessionManager {
        val inlineBytes = ClearKeyFormatter.tryParseInlineLicense(licenseUrl)
        val callback: MediaDrmCallback = if (inlineBytes != null) {
            // Official zero-network ClearKey handler for inline hex pairs, JWK JSON, and data: URIs
            LocalMediaDrmCallback(inlineBytes)
        } else {
            object : MediaDrmCallback {
                override fun executeProvisionRequest(
                    uuid: UUID,
                    request: ExoMediaDrm.ProvisionRequest
                ): ByteArray = ByteArray(0)

                override fun executeKeyRequest(
                    uuid: UUID,
                    request: ExoMediaDrm.KeyRequest
                ): ByteArray {
                    if (!licenseUrl.startsWith("http://", ignoreCase = true) &&
                        !licenseUrl.startsWith("https://", ignoreCase = true)
                    ) {
                        throw IllegalStateException("Unsupported ClearKey license format")
                    }
                    val ua = userAgent.ifBlank { StreamResolver.JTV_DEFAULT_UA }
                    val cleanHeaders = LinkedHashMap<String, String>()
                    extraHeaders.forEach { (k, v) ->
                        if (!k.equals("User-Agent", ignoreCase = true) &&
                            !k.equals("Cookie", ignoreCase = true) &&
                            v.isNotEmpty()
                        ) {
                            cleanHeaders[k] = v
                        }
                    }

                    // 1) Try clean GET first (matches standard JioTvPlus /ck/ endpoints without unsolicited Origin/Referer)
                    val drmClient = if (dashHttp1FallbackForCurrent) dashHttp1Client else dashOkHttpClient
                    val originHint = activeCandidate?.url?.let { u ->
                        try {
                            val parsed = URL(u)
                            "${parsed.protocol}://${parsed.authority}"
                        } catch (_: Exception) {
                            ""
                        }
                    }.orEmpty()
                    val hasReferer = cleanHeaders.keys.any { it.equals("Referer", ignoreCase = true) }
                    val hasOrigin = cleanHeaders.keys.any { it.equals("Origin", ignoreCase = true) }

                    fun executeGet(includeDerivedOrigin: Boolean): Pair<Int, ByteArray?> {
                        val getReq = Request.Builder()
                            .url(licenseUrl)
                            .get()
                            .header("User-Agent", ua)
                            .header("Accept", "application/json, */*")
                            .apply {
                                if (includeDerivedOrigin && originHint.isNotBlank()) {
                                    if (!hasReferer) header("Referer", "$originHint/")
                                    if (!hasOrigin) header("Origin", originHint)
                                }
                                if (cookie.isNotBlank()) header("Cookie", cookie)
                                cleanHeaders.forEach { (k, v) -> header(k, v) }
                            }
                            .build()
                        var status = -1
                        val result = try {
                            drmClient.newCall(getReq).execute().use { resp ->
                                status = resp.code
                                val raw = resp.body?.bytes() ?: ByteArray(0)
                                Log.d(TAG, "ClearKey GET $licenseUrl (origin=$includeDerivedOrigin) -> HTTP $status (${raw.size}b)")
                                if (resp.isSuccessful && raw.isNotEmpty()) {
                                    ClearKeyFormatter.normalizeLicenseResponse(raw)
                                        ?: if (String(raw, Charsets.UTF_8).trimStart().startsWith("{")) raw else null
                                } else {
                                    null
                                }
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "ClearKey GET failed (origin=$includeDerivedOrigin): ${e.message}")
                            null
                        }
                        return status to result
                    }

                    var (getStatus, getResult) = executeGet(includeDerivedOrigin = false)
                    if (getResult != null) return getResult

                    // 1b) If server rejected clean GET with 403 and no explicit Origin/Referer was set, retry with derived origin headers
                    if (getStatus == 403 && originHint.isNotBlank() && (!hasReferer || !hasOrigin)) {
                        val retry = executeGet(includeDerivedOrigin = true)
                        getStatus = retry.first
                        getResult = retry.second
                        if (getResult != null) return getResult
                    }

                    // 2) Fallback: W3C ClearKey JSON POST
                    val shouldTryPost = getStatus == -1 || getStatus == 400 || getStatus == 403 || getStatus == 405 || getStatus == 415 || getStatus in 200..299
                    if (!shouldTryPost) {
                        throw IllegalStateException("ClearKey HTTP $getStatus")
                    }
                    val postBody = request.data.toRequestBody("application/json".toMediaType())
                    val postReq = Request.Builder()
                        .url(licenseUrl)
                        .post(postBody)
                        .header("User-Agent", ua)
                        .header("Accept", "application/json, */*")
                        .apply {
                            if (originHint.isNotBlank()) {
                                if (!hasReferer) header("Referer", "$originHint/")
                                if (!hasOrigin) header("Origin", originHint)
                            }
                            if (cookie.isNotBlank()) header("Cookie", cookie)
                            cleanHeaders.forEach { (k, v) -> header(k, v) }
                        }
                        .build()

                    drmClient.newCall(postReq).execute().use { resp ->
                        val code = resp.code
                        val raw = resp.body?.bytes() ?: ByteArray(0)
                        Log.d(TAG, "ClearKey POST $licenseUrl -> HTTP $code (${raw.size}b)")
                        if (!resp.isSuccessful) throw IllegalStateException("ClearKey POST HTTP $code")
                        return ClearKeyFormatter.normalizeLicenseResponse(raw) ?: raw
                    }
                }
            }
        }
        val builder = DefaultDrmSessionManager.Builder()
            .setUuidAndExoMediaDrmProvider(C.CLEARKEY_UUID, FrameworkMediaDrm.DEFAULT_PROVIDER)
        if (inlineBytes != null) {
            // Multi-key ClearKey (e.g. JioTvPlus drmKeys with separate audio/video KIDs)
            // requires multi-session support so each track acquires its key independently.
            builder.setMultiSession(true)
        }
        return builder.build(callback)
    }

    private fun buildWidevineDrmManager(
        licenseUrl: String,
        httpFactory: OkHttpDataSource.Factory,
        forceL3: Boolean
    ): DrmSessionManager {
        val callback = HttpMediaDrmCallback(licenseUrl, httpFactory)
        val provider = if (forceL3) {
            ExoMediaDrm.Provider { uuid ->
                val drm = FrameworkMediaDrm.DEFAULT_PROVIDER.acquireExoMediaDrm(uuid)
                try {
                    (drm as? FrameworkMediaDrm)?.setPropertyString("securityLevel", "L3")
                } catch (_: Throwable) {
                }
                drm
            }
        } else {
            FrameworkMediaDrm.DEFAULT_PROVIDER
        }
        return DefaultDrmSessionManager.Builder()
            .setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID, provider)
            .setMultiSession(true)
            .build(callback)
    }

    private fun applyTrackConstraints(clearAudioOverride: Boolean, clearVideoOverride: Boolean = false) {
        val builder = player.trackSelectionParameters.buildUpon()
        if (clearAudioOverride) {
            builder.clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        }
        if (clearVideoOverride || activeExactHeight <= 0) {
            builder.clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        }
        if (activeExactHeight > 0) {
            var appliedOverride = false
            for (group in player.currentTracks.groups) {
                if (group.type != C.TRACK_TYPE_VIDEO) continue
                var bestIdx = -1
                var bestBitrate = Int.MIN_VALUE
                for (i in 0 until group.length) {
                    if (!group.isTrackSupported(i)) continue
                    val fmt = group.getTrackFormat(i)
                    if (fmt.height == activeExactHeight && fmt.bitrate >= bestBitrate) {
                        bestBitrate = fmt.bitrate
                        bestIdx = i
                    }
                }
                if (bestIdx >= 0) {
                    builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, bestIdx))
                    appliedOverride = true
                    break
                }
            }
            if (appliedOverride) {
                builder.clearVideoSizeConstraints()
            } else {
                builder.setMinVideoSize(0, 0)
                builder.setMaxVideoSize(Int.MAX_VALUE, activeExactHeight)
            }
        } else if (activeMaxHeight > 0) {
            builder.clearVideoSizeConstraints()
            builder.setMaxVideoSize(Int.MAX_VALUE, activeMaxHeight)
        } else {
            builder.clearVideoSizeConstraints()
        }
        val lang = preferredLangCode
        if (!lang.isNullOrBlank()) {
            builder.setPreferredAudioLanguage(lang)
        } else {
            builder.setPreferredAudioLanguages()
        }
        if (subtitlesEnabled) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setSelectUndeterminedTextLanguage(true)
            builder.setIgnoredTextSelectionFlags(0)
            if (!lang.isNullOrBlank()) {
                builder.setPreferredTextLanguage(lang)
            }
        } else {
            builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        }
        player.trackSelectionParameters = builder.build()
    }

    fun getAvailableVideoQualities(): List<VideoQualityOption> {
        val heights = LinkedHashSet<Int>()
        for (group in player.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_VIDEO) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val h = group.getTrackFormat(i).height
                if (h > 0) heights.add(h)
            }
        }
        val sorted = heights.sortedDescending().map { h ->
            VideoQualityOption(h, formatQualityLabel(h))
        }
        return listOf(VideoQualityOption(0, "Auto")) + sorted
    }

    fun selectVideoQuality(maxHeight: Int) {
        activeExactHeight = maxHeight
        activeMaxHeight = maxHeight
        applyTrackConstraints(clearAudioOverride = false, clearVideoOverride = maxHeight <= 0)
        if (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING) {
            if (player.isCurrentMediaItemLive) {
                player.seekToDefaultPosition()
            } else {
                player.seekTo(player.currentPosition)
            }
        }
    }

    fun getAvailableAudioTracks(): List<AudioTrackOption> {
        val tracks = ArrayList<AudioTrackOption>()
        var trackCounter = 0
        player.currentTracks.groups.forEachIndexed { gIdx, group ->
            if (group.type != C.TRACK_TYPE_AUDIO) return@forEachIndexed
            for (tIdx in 0 until group.length) {
                trackCounter++
                val fmt = group.getTrackFormat(tIdx)
                val rawCode = fmt.language.orEmpty().trim()
                val shortCode = isoToShortCode(rawCode)
                val displayName = isoToDisplayName(rawCode)
                val label = fmt.label?.trim()?.takeIf { it.isNotEmpty() && !it.equals(rawCode, ignoreCase = true) }
                    ?.let { lbl -> if (shortCode != "UND" && !lbl.contains(shortCode, ignoreCase = true)) "$lbl ($shortCode)" else lbl }
                    ?: if (shortCode == "UND") "Audio $trackCounter (UND)" else "$displayName ($shortCode)"
                val chHint = when (fmt.channelCount) {
                    6 -> "5.1"
                    8 -> "7.1"
                    2 -> "Stereo"
                    1 -> "Mono"
                    else -> ""
                }
                tracks.add(
                    AudioTrackOption(
                        groupIndex = gIdx,
                        trackIndex = tIdx,
                        label = label,
                        languageCode = shortCode,
                        channelHint = chHint,
                        isSelected = group.isTrackSelected(tIdx)
                    )
                )
            }
        }
        return tracks
    }

    fun selectAudioTrack(option: AudioTrackOption) {
        val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        if (group.type != C.TRACK_TYPE_AUDIO || option.trackIndex !in 0 until group.length) return
        val params = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
        player.trackSelectionParameters = params
    }

    fun getAvailableSubtitleTracks(): List<SubtitleTrackOption> {
        val tracks = ArrayList<SubtitleTrackOption>()
        var subCounter = 0
        player.currentTracks.groups.forEachIndexed { gIdx, group ->
            if (group.type != C.TRACK_TYPE_TEXT) return@forEachIndexed
            for (tIdx in 0 until group.length) {
                subCounter++
                val fmt = group.getTrackFormat(tIdx)
                val rawCode = fmt.language.orEmpty().trim()
                val shortCode = isoToShortCode(rawCode)
                val displayName = isoToDisplayName(rawCode)
                val label = fmt.label?.trim()?.takeIf { it.isNotEmpty() && !it.equals(rawCode, ignoreCase = true) }
                    ?.let { lbl -> if (shortCode != "UND" && !lbl.contains(shortCode, ignoreCase = true)) "$lbl ($shortCode)" else lbl }
                    ?: if (shortCode == "UND") "Subtitle $subCounter (UND)" else "$displayName ($shortCode)"
                tracks.add(
                    SubtitleTrackOption(
                        groupIndex = gIdx,
                        trackIndex = tIdx,
                        label = label,
                        languageCode = shortCode,
                        isSelected = group.isTrackSelected(tIdx)
                    )
                )
            }
        }
        return tracks
    }

    fun selectSubtitleTrack(option: SubtitleTrackOption) {
        subtitlesEnabled = true
        val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        if (group.type != C.TRACK_TYPE_TEXT || option.trackIndex !in 0 until group.length) return
        val params = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setSelectUndeterminedTextLanguage(true)
            .setIgnoredTextSelectionFlags(0)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
            .build()
        player.trackSelectionParameters = params
    }

    fun setSubtitlesEnabled(enabled: Boolean) {
        subtitlesEnabled = enabled
        val builder = player.trackSelectionParameters.buildUpon()
        if (enabled) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.setSelectUndeterminedTextLanguage(true)
            builder.setIgnoredTextSelectionFlags(0)
            val available = getAvailableSubtitleTracks()
            if (available.isNotEmpty()) {
                val prefIso = preferredLangCode
                val pick = available.firstOrNull {
                    !prefIso.isNullOrBlank() && it.languageCode.startsWith(prefIso, ignoreCase = true)
                } ?: available.first()
                val group = player.currentTracks.groups.getOrNull(pick.groupIndex)
                if (group != null && pick.trackIndex in 0 until group.length) {
                    builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, pick.trackIndex))
                }
            }
        } else {
            builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            listener.onCues(emptyList())
        }
        player.trackSelectionParameters = builder.build()
    }

    fun disableSubtitles() {
        setSubtitlesEnabled(false)
    }

    fun isSubtitlesEnabled(): Boolean = subtitlesEnabled

    fun isSubtitlesDisabled(): Boolean =
        !subtitlesEnabled || player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)

    fun currentSelectedHeightLabel(): String {
        if (activeMaxHeight > 0) return formatQualityLabel(activeMaxHeight)
        for (group in player.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_VIDEO || !group.isSelected) continue
            for (i in 0 until group.length) {
                if (group.isTrackSelected(i)) {
                    val h = group.getTrackFormat(i).height
                    if (h > 0) return "Auto (${formatQualityLabel(h)})"
                }
            }
        }
        return "Auto"
    }

    fun currentSelectedAudioLabel(): String {
        for (group in player.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO || !group.isSelected) continue
            for (i in 0 until group.length) {
                if (group.isTrackSelected(i)) {
                    val fmt = group.getTrackFormat(i)
                    return fmt.label?.takeIf { it.isNotBlank() } ?: isoToDisplayName(fmt.language ?: "")
                }
            }
        }
        return "Default"
    }

    fun currentSelectedSubtitleLabel(): String {
        if (!subtitlesEnabled) return "Off"
        if (isSubtitlesDisabled()) return "Off"
        for (group in player.currentTracks.groups) {
            if (group.type != C.TRACK_TYPE_TEXT || !group.isSelected) continue
            for (i in 0 until group.length) {
                if (group.isTrackSelected(i)) {
                    val fmt = group.getTrackFormat(i)
                    return fmt.label?.takeIf { it.isNotBlank() } ?: isoToDisplayName(fmt.language ?: "")
                }
            }
        }
        return "Off"
    }

    fun release() {
        session.invalidate()
        cancelStallWatchdog()
        cancelInFlightFallback()
        ioExecutor.shutdownNow()
        player.release()
    }

    companion object {
        private const val TAG = "CncTvPlayer"
        private const val CONNECT_TIMEOUT_MS = 8_000L
        private const val DASH_CONNECT_TIMEOUT_MS = 12_000L
        private const val BRIDGE_CONNECT_TIMEOUT_MS = 18_000L
        private const val REBUFFER_TIMEOUT_MS = 10_000L
        private const val BRIDGE_REBUFFER_TIMEOUT_MS = 14_000L
        private const val MAX_AUTO_RETRIES = 2
        private const val PREFETCH_DELAY_MS = 800L
        private const val FAILOVER_MIN_RETRY_COUNT = 1
        private const val DASH_MIN_RETRY_COUNT = 3
        private const val BRIDGE_MIN_RETRY_COUNT = 3

        fun formatQualityLabel(height: Int): String = when {
            height >= 2160 -> "4K (${height}p)"
            height >= 1440 -> "2K (${height}p)"
            height > 0 -> "${height}p"
            else -> "Auto"
        }

        fun mapLanguageToIso(langName: String?): String? = when (langName?.lowercase()?.trim()) {
            "hindi" -> "hi"
            "english" -> "en"
            "tamil" -> "ta"
            "telugu" -> "te"
            "malayalam" -> "ml"
            "kannada" -> "kn"
            "bengali" -> "bn"
            "marathi" -> "mr"
            "gujarati" -> "gu"
            "punjabi" -> "pa"
            "odia" -> "or"
            "urdu" -> "ur"
            "assamese" -> "as"
            "bhojpuri" -> "bho"
            else -> null
        }

        fun isoToShortCode(code: String): String {
            val clean = code.lowercase().trim().substringBefore('-').substringBefore('_')
            return when (clean) {
                "hi", "hin" -> "HIN"
                "en", "eng" -> "ENG"
                "ta", "tam" -> "TAM"
                "te", "tel" -> "TEL"
                "ml", "mal" -> "MAL"
                "kn", "kan" -> "KAN"
                "bn", "ben" -> "BEN"
                "mr", "mar" -> "MAR"
                "gu", "guj" -> "GUJ"
                "pa", "pan" -> "PAN"
                "or", "ori", "od" -> "ORI"
                "ur", "urd" -> "URD"
                "as", "asm" -> "ASM"
                "bho" -> "BHO"
                "es", "spa" -> "SPA"
                "fr", "fra", "fre" -> "FRA"
                "ar", "ara" -> "ARA"
                "de", "deu", "ger" -> "DEU"
                "it", "ita" -> "ITA"
                "pt", "por" -> "POR"
                "ru", "rus" -> "RUS"
                "ja", "jpn" -> "JPN"
                "ko", "kor" -> "KOR"
                "zh", "zho", "chi" -> "ZHO"
                "tr", "tur" -> "TUR"
                "ne", "nep" -> "NEP"
                "", "und", "qaa" -> "UND"
                else -> clean.take(3).uppercase()
            }
        }

        fun isoToDisplayName(code: String): String {
            val clean = code.lowercase().trim().substringBefore('-').substringBefore('_')
            return when (clean) {
                "hi", "hin" -> "Hindi"
                "en", "eng" -> "English"
                "ta", "tam" -> "Tamil"
                "te", "tel" -> "Telugu"
                "ml", "mal" -> "Malayalam"
                "kn", "kan" -> "Kannada"
                "bn", "ben" -> "Bengali"
                "mr", "mar" -> "Marathi"
                "gu", "guj" -> "Gujarati"
                "pa", "pan" -> "Punjabi"
                "or", "ori", "od" -> "Odia"
                "ur", "urd" -> "Urdu"
                "as", "asm" -> "Assamese"
                "bho" -> "Bhojpuri"
                "es", "spa" -> "Spanish"
                "fr", "fra", "fre" -> "French"
                "ar", "ara" -> "Arabic"
                "de", "deu", "ger" -> "German"
                "it", "ita" -> "Italian"
                "pt", "por" -> "Portuguese"
                "ru", "rus" -> "Russian"
                "ja", "jpn" -> "Japanese"
                "ko", "kor" -> "Korean"
                "zh", "zho", "chi" -> "Chinese"
                "tr", "tur" -> "Turkish"
                "ne", "nep" -> "Nepali"
                "", "und", "qaa" -> "Default Audio"
                else -> code.uppercase()
            }
        }
    }
}
