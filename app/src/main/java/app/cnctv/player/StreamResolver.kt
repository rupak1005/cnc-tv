package app.cnctv.player

import app.cnctv.data.model.Channel
import app.cnctv.data.model.StreamFormatPriority
import org.json.JSONObject

enum class StreamFormat(val shortLabel: String) {
    DASH("MPD"),
    HLS("HLS"),
    MP4("MP4"),
    PROGRESSIVE("Stream"),
    SMOOTH_STREAMING("ISM"),
    RTSP("RTSP"),
    AUTO("Auto")
}

sealed class PlaybackCandidate {
    abstract val url: String
    abstract val userAgent: String
    abstract val cookie: String
    abstract val headers: Map<String, String>
    abstract val sourceIndex: Int
    abstract val provider: String
    abstract val title: String

    data class DirectDashClearKey(
        override val url: String,
        val licenseUrl: String,
        override val userAgent: String,
        override val cookie: String,
        override val headers: Map<String, String>,
        override val sourceIndex: Int,
        override val provider: String = "JioTvPlus",
        override val title: String = ""
    ) : PlaybackCandidate()

    data class DirectDashWidevine(
        override val url: String,
        val licenseUrl: String,
        override val userAgent: String,
        override val cookie: String,
        override val headers: Map<String, String>,
        override val sourceIndex: Int,
        override val provider: String = "JioHotstar2",
        override val title: String = ""
    ) : PlaybackCandidate()

    data class DirectHls(
        override val url: String,
        override val userAgent: String,
        override val cookie: String,
        override val headers: Map<String, String>,
        override val sourceIndex: Int,
        override val provider: String = "JioTvPlus",
        override val title: String = ""
    ) : PlaybackCandidate()

    data class DirectProgressive(
        override val url: String,
        override val userAgent: String,
        override val cookie: String,
        override val headers: Map<String, String>,
        override val sourceIndex: Int,
        override val provider: String = "Direct",
        val format: StreamFormat = StreamFormat.AUTO,
        override val title: String = ""
    ) : PlaybackCandidate()

    data class BridgeProxyHls(
        override val url: String,
        override val userAgent: String,
        override val cookie: String,
        override val headers: Map<String, String>,
        override val sourceIndex: Int,
        override val provider: String = "Bridge",
        override val title: String = ""
    ) : PlaybackCandidate()
}

object StreamResolver {

    const val JTV_DEFAULT_UA =
        "OTT Navigator/1.7.1.4 (Linux;Android 13; en; 1fin92n)"

    /**
     * Detects the streaming/container format from URL path, scheme, and query parameters.
     */
    fun detectFormat(url: String): StreamFormat {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return StreamFormat.AUTO
        val lower = trimmed.lowercase()
        if (lower.startsWith("rtsp://") || lower.startsWith("rtsps://")) return StreamFormat.RTSP
        if (isDashUrl(trimmed)) return StreamFormat.DASH
        if (isHlsUrl(trimmed)) return StreamFormat.HLS

        val pathPart = lower.substringBefore('?').substringBefore('#')
        val queryPart = lower.substringAfter('?', "")

        if (pathPart.contains(".isml") || pathPart.contains(".ism/") ||
            pathPart.endsWith(".ism") || queryPart.contains("format=ism")
        ) {
            return StreamFormat.SMOOTH_STREAMING
        }

        if (pathPart.endsWith(".mp4") || pathPart.endsWith(".m4v") || pathPart.endsWith(".mov") ||
            queryPart.contains("format=mp4") || queryPart.contains("type=mp4")
        ) {
            return StreamFormat.MP4
        }

        val progressiveExts = listOf(
            ".mkv", ".webm", ".avi", ".flv", ".3gp", ".ts", ".mpeg", ".mpg",
            ".mp3", ".aac", ".m4a", ".ogg", ".wav", ".flac"
        )
        if (progressiveExts.any { pathPart.endsWith(it) }) {
            return StreamFormat.PROGRESSIVE
        }

        return StreamFormat.AUTO
    }

    /**
     * Infers the actual stream format from an HTTP probe's Content-Type, first bytes, and
     * final redirected URL. Used when a stream fails with unsupported/malformed format errors
     * (e.g. extensionless IPTV URLs serving `#EXTM3U`, or `.m3u8` URLs serving raw MPEG-TS).
     */
    fun detectFormatFromProbe(
        contentType: String,
        prefixBytes: ByteArray,
        finalUrl: String
    ): StreamFormat? {
        val urlFormat = detectFormat(finalUrl)
        if (urlFormat != StreamFormat.AUTO) return urlFormat

        val ct = contentType.trim().lowercase()
        when {
            ct.contains("mpegurl") || ct.contains("x-mpegurl") || ct.contains("vnd.apple.mpegurl") ->
                return StreamFormat.HLS
            ct.contains("dash+xml") || ct.contains("application/mpd") ->
                return StreamFormat.DASH
            ct.contains("vnd.ms-sstr") ->
                return StreamFormat.SMOOTH_STREAMING
            ct.contains("video/mp2t") || ct.contains("video/x-matroska") ||
                ct.contains("video/webm") || ct.contains("video/x-flv") ||
                ct.contains("audio/aac") || ct.contains("audio/mpeg") ->
                return StreamFormat.PROGRESSIVE
            ct.contains("video/mp4") ->
                return StreamFormat.MP4
        }

        if (prefixBytes.isNotEmpty()) {
            val text = try {
                String(prefixBytes, 0, minOf(prefixBytes.size, 512), Charsets.UTF_8)
                    .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
            } catch (_: Exception) {
                ""
            }
            if (text.startsWith("#EXTM3U", ignoreCase = true) || text.startsWith("#EXTINF", ignoreCase = true)) {
                return StreamFormat.HLS
            }
            if (text.contains("<MPD", ignoreCase = true) || text.contains("urn:mpeg:dash:schema:mpd", ignoreCase = true)) {
                return StreamFormat.DASH
            }
            if (text.contains("<SmoothStreamingMedia", ignoreCase = true)) {
                return StreamFormat.SMOOTH_STREAMING
            }
            if (prefixBytes.size >= 8 &&
                prefixBytes[4] == 'f'.code.toByte() &&
                prefixBytes[5] == 't'.code.toByte() &&
                prefixBytes[6] == 'y'.code.toByte() &&
                prefixBytes[7] == 'p'.code.toByte()
            ) {
                return StreamFormat.MP4
            }
            if (prefixBytes.size >= 4 &&
                prefixBytes[0] == 0x1A.toByte() &&
                prefixBytes[1] == 0x45.toByte() &&
                prefixBytes[2] == 0xDF.toByte() &&
                prefixBytes[3] == 0xA3.toByte()
            ) {
                return StreamFormat.PROGRESSIVE
            }
            if (prefixBytes.size >= 3 &&
                prefixBytes[0] == 'F'.code.toByte() &&
                prefixBytes[1] == 'L'.code.toByte() &&
                prefixBytes[2] == 'V'.code.toByte()
            ) {
                return StreamFormat.PROGRESSIVE
            }
            if (prefixBytes[0] == 0x47.toByte() &&
                (prefixBytes.size < 189 || prefixBytes[188] == 0x47.toByte())
            ) {
                return StreamFormat.PROGRESSIVE
            }
        }
        return null
    }

    /**
     * Detects whether a URL points to an MPEG-DASH (.mpd) manifest, including URLs with
     * query parameters, uppercase extensions, or `/dash/` manifest paths.
     */
    fun isDashUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        if (lower.isEmpty()) return false
        if (lower.contains(".mpd")) return true
        val pathPart = lower.substringBefore('?').substringBefore('#')
        if (pathPart.endsWith("/mpd") || (pathPart.contains("/dash/") && !pathPart.endsWith(".m3u8"))) {
            return true
        }
        val queryPart = lower.substringAfter('?', "")
        return queryPart.contains("format=mpd") ||
            queryPart.contains("type=mpd") ||
            queryPart.contains("protocol=dash")
    }

    fun isBridgeProxyUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        return lower.contains("/d/live.m3u8") ||
            lower.contains("/d/lm/") ||
            lower.startsWith("http://13.") ||
            lower.startsWith("https://13.")
    }

    fun isHlsUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        if (lower.isEmpty()) return false
        if (lower.contains(".m3u8") || lower.contains(".m3u")) return true
        val pathPart = lower.substringBefore('?').substringBefore('#')
        if (pathPart.endsWith("/hls") || pathPart.contains("/hls/") && !pathPart.endsWith(".mp4")) {
            return true
        }
        val queryPart = lower.substringAfter('?', "")
        return queryPart.contains("format=hls") ||
            queryPart.contains("type=hls") ||
            queryPart.contains("protocol=hls")
    }

    fun formatTag(cand: PlaybackCandidate): String = when (cand) {
        is PlaybackCandidate.DirectDashClearKey -> if (cand.licenseUrl.isNotBlank()) "MPD CK" else "MPD"
        is PlaybackCandidate.DirectDashWidevine -> "MPD WV"
        is PlaybackCandidate.DirectHls -> "HLS"
        is PlaybackCandidate.BridgeProxyHls -> "HLS Proxy"
        is PlaybackCandidate.DirectProgressive -> cand.format.shortLabel
    }

    fun compactLabel(cand: PlaybackCandidate, linkIndex: Int = -1): String {
        val prefix = if (linkIndex >= 0) "Link ${linkIndex + 1}" else "Link"
        val rank = hlsQualityRank(cand.title, cand.url)
        val qualityTag = when {
            rank == 0 -> " · Full HD"
            rank == 1 -> " · HD"
            else -> ""
        }
        val fmt = when (cand) {
            is PlaybackCandidate.DirectDashClearKey -> "MPD"
            is PlaybackCandidate.DirectDashWidevine -> "MPD"
            is PlaybackCandidate.DirectHls,
            is PlaybackCandidate.BridgeProxyHls -> "HLS"
            is PlaybackCandidate.DirectProgressive -> cand.format.shortLabel
        }
        return "$prefix$qualityTag · $fmt"
    }

    fun displayLabel(cand: PlaybackCandidate, linkIndex: Int = -1): String {
        val prefix = if (linkIndex >= 0) "Link ${linkIndex + 1} · " else ""
        val customTitle = cand.title.trim().takeIf { it.isNotEmpty() && !it.equals(cand.provider, ignoreCase = true) }
        val sourceName = if (customTitle != null) "${cand.provider} ($customTitle)" else cand.provider
        return "$prefix$sourceName · ${formatTag(cand)}"
    }

    fun orderSourcesForChannel(
        channel: Channel,
        preferredProvider: String? = null
    ): List<Pair<Int, app.cnctv.data.model.StreamSource>> {
        return channel.sources.mapIndexed { idx, src -> idx to src }
            .sortedBy { (_, src) ->
                when {
                    !preferredProvider.isNullOrBlank() &&
                        src.provider.equals(preferredProvider, ignoreCase = true) -> 0
                    src.provider.equals("JioTvPlus", ignoreCase = true) -> 1
                    src.provider.equals("JioHotstar2", ignoreCase = true) -> 2
                    else -> 3
                }
            }
    }

    private val HD_TOKEN_REGEX = Regex("(^|[^a-z])hd([^a-z]|$)")

    private fun hlsQualityRank(title: String, url: String): Int {
        val text = "$title $url".lowercase()
        return when {
            text.contains("full hd") || text.contains("fullhd") ||
                text.contains("fhd") || text.contains("1080") ||
                text.contains("4k") || text.contains("2160") || text.contains("uhd") -> 0
            text.contains("720") || HD_TOKEN_REGEX.containsMatchIn(text) -> 1
            else -> 2
        }
    }

    /**
     * Filters candidates so only Full HD links (1080p / FHD / 4K) are loaded when available.
     * Falls back cleanly to HD links, then all links only if no higher-tier links exist.
     */
    fun filterFullHdPreferred(list: List<PlaybackCandidate>): List<PlaybackCandidate> {
        if (list.size <= 1) return list
        val fullHd = list.filter { hlsQualityRank(it.title, it.url) == 0 }
        if (fullHd.isNotEmpty()) return fullHd
        val hd = list.filter { hlsQualityRank(it.title, it.url) == 1 }
        if (hd.isNotEmpty()) return hd
        return list
    }

    fun buildDirectCandidates(
        channel: Channel,
        preferredProvider: String? = null,
        healthTracker: ServerHealthTracker? = null,
        nowMs: Long = System.currentTimeMillis(),
        preferredLinkUrl: String? = null,
        onlyFullHd: Boolean = false,
        streamPriority: StreamFormatPriority = StreamFormatPriority.HLS_FIRST
    ): List<PlaybackCandidate> {
        val result = ArrayList<PlaybackCandidate>()
        for ((sourceIdx, source) in orderSourcesForChannel(channel, preferredProvider)) {
            val hlsList = ArrayList<PlaybackCandidate>()
            val dashList = ArrayList<PlaybackCandidate>()
            val otherList = ArrayList<PlaybackCandidate>()

            for (spec in source.streams) {
                val url = spec.url.trim()
                if (url.isEmpty()) continue
                val lowerUrl = url.lowercase()
                val defaultUa = if (source.provider.equals("JioTvPlus", ignoreCase = true) ||
                    source.provider.equals("ZeeRepo", ignoreCase = true) ||
                    lowerUrl.contains("jiotvpllive.cdn.jio.com") ||
                    lowerUrl.contains("jiotvbpkmob.cdn.jio.com")
                ) {
                    JTV_DEFAULT_UA
                } else {
                    ""
                }
                val ua = spec.userAgent.ifBlank { defaultUa }
                val format = detectFormat(url)

                when (format) {
                    StreamFormat.HLS -> {
                        if (isBridgeProxyUrl(url)) {
                            hlsList.add(
                                PlaybackCandidate.BridgeProxyHls(
                                    url = url,
                                    userAgent = ua,
                                    cookie = spec.cookie,
                                    headers = spec.headers,
                                    sourceIndex = sourceIdx,
                                    provider = source.provider,
                                    title = spec.title
                                )
                            )
                        } else {
                            hlsList.add(
                                PlaybackCandidate.DirectHls(
                                    url = url,
                                    userAgent = ua,
                                    cookie = spec.cookie,
                                    headers = spec.headers,
                                    sourceIndex = sourceIdx,
                                    provider = source.provider,
                                    title = spec.title
                                )
                            )
                        }
                    }
                    StreamFormat.DASH -> {
                        val isWidevine = isWidevineStream(source.provider, spec.licenseUrl, spec.cookie)
                        if (isWidevine && spec.licenseUrl.isNotBlank()) {
                            dashList.add(
                                PlaybackCandidate.DirectDashWidevine(
                                    url = url,
                                    licenseUrl = spec.licenseUrl,
                                    userAgent = ua,
                                    cookie = spec.cookie,
                                    headers = spec.headers,
                                    sourceIndex = sourceIdx,
                                    provider = source.provider,
                                    title = spec.title
                                )
                            )
                        } else {
                            dashList.add(
                                PlaybackCandidate.DirectDashClearKey(
                                    url = url,
                                    licenseUrl = spec.licenseUrl,
                                    userAgent = ua,
                                    cookie = spec.cookie,
                                    headers = spec.headers,
                                    sourceIndex = sourceIdx,
                                    provider = source.provider,
                                    title = spec.title
                                )
                            )
                        }
                    }
                    StreamFormat.MP4,
                    StreamFormat.PROGRESSIVE,
                    StreamFormat.SMOOTH_STREAMING,
                    StreamFormat.RTSP,
                    StreamFormat.AUTO -> {
                        otherList.add(
                            PlaybackCandidate.DirectProgressive(
                                url = url,
                                userAgent = ua,
                                cookie = spec.cookie,
                                headers = spec.headers,
                                sourceIndex = sourceIdx,
                                provider = source.provider,
                                format = format,
                                title = spec.title
                            )
                        )
                    }
                }
            }

            hlsList.sortBy { hlsQualityRank(it.title, it.url) }
            when (streamPriority) {
                StreamFormatPriority.DASH_FIRST -> {
                    result.addAll(dashList)
                    result.addAll(hlsList)
                    result.addAll(otherList)
                }
                StreamFormatPriority.HLS_FIRST,
                StreamFormatPriority.AUTO_FASTEST -> {
                    result.addAll(hlsList)
                    result.addAll(dashList)
                    result.addAll(otherList)
                }
            }
        }

        val filtered = if (onlyFullHd && preferredLinkUrl.isNullOrBlank()) {
            filterFullHdPreferred(result)
        } else {
            result
        }
        val ranked = healthTracker?.rankCandidates(filtered, nowMs) ?: filtered
        if (!preferredLinkUrl.isNullOrBlank()) {
            val matchIdx = ranked.indexOfFirst { it.url == preferredLinkUrl }
            if (matchIdx > 0) {
                val reordered = ArrayList<PlaybackCandidate>(ranked.size)
                reordered.add(ranked[matchIdx])
                for (i in ranked.indices) {
                    if (i != matchIdx) reordered.add(ranked[i])
                }
                return reordered
            }
        }
        return ranked
    }

    private fun isWidevineStream(provider: String, licenseUrl: String, cookie: String): Boolean {
        if (licenseUrl.isBlank()) return false
        if (ClearKeyFormatter.tryParseInlineLicense(licenseUrl) != null) return false
        val lowerLic = licenseUrl.lowercase()
        // Explicit ClearKey markers, JioTvPlus, and ZeeRepo ALWAYS use ClearKey
        if (provider.equals("JioTvPlus", ignoreCase = true) ||
            provider.equals("ZeeRepo", ignoreCase = true) ||
            lowerLic.contains("clearkey") ||
            lowerLic.contains("/ck/") ||
            lowerLic.contains("/ck?") ||
            lowerLic.contains("kid=") ||
            lowerLic.contains("keyid=")
        ) {
            return false
        }
        return provider.contains("Hotstar", ignoreCase = true) ||
            lowerLic.contains("hotstar") ||
            lowerLic.contains("widevine") ||
            lowerLic.contains("/wv") ||
            cookie.isNotBlank()
    }

    fun parseBridgeStreamResponse(
        json: String,
        sourceIndex: Int = 0,
        provider: String = "Bridge"
    ): List<PlaybackCandidate> {
        val root = JSONObject(json)
        val arr = root.optJSONArray("streams") ?: return emptyList()
        val proxyCandidates = ArrayList<PlaybackCandidate>()
        val dashCandidates = ArrayList<PlaybackCandidate>()
        val hlsCandidates = ArrayList<PlaybackCandidate>()
        val otherCandidates = ArrayList<PlaybackCandidate>()

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (obj.has("externalUrl") && obj.optString("url", "").isBlank()) continue
            val url = obj.optString("url", "").trim()
            if (url.isEmpty()) continue

            val title = obj.optString("name", "").ifBlank { obj.optString("title", "") }.trim()

            val reqHeaders = obj.optJSONObject("behaviorHints")
                ?.optJSONObject("proxyHeaders")
                ?.optJSONObject("request")
            val headersMap = LinkedHashMap<String, String>()
            var ua = ""
            var cookie = ""
            if (reqHeaders != null) {
                val keys = reqHeaders.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = reqHeaders.optString(k, "")
                    if (v.isNotEmpty()) {
                        if (k.equals("User-Agent", ignoreCase = true)) ua = v
                        else if (k.equals("Cookie", ignoreCase = true)) cookie = v
                        else headersMap[k] = v
                    }
                }
            }

            val licenseUrl = app.cnctv.data.repo.CncPayloadDecoder.extractLicenseMaterial(obj)

            val isBridgeProxy = isBridgeProxyUrl(url)
            val format = detectFormat(url)
            when {
                isBridgeProxy -> {
                    proxyCandidates.add(
                        PlaybackCandidate.BridgeProxyHls(
                            url = url,
                            userAgent = ua,
                            cookie = cookie,
                            headers = headersMap,
                            sourceIndex = sourceIndex,
                            provider = provider,
                            title = title
                        )
                    )
                }
                format == StreamFormat.DASH -> {
                    val isWidevine = isWidevineStream(provider, licenseUrl, cookie)
                    if (isWidevine && licenseUrl.isNotBlank()) {
                        dashCandidates.add(
                            PlaybackCandidate.DirectDashWidevine(
                                url = url,
                                licenseUrl = licenseUrl,
                                userAgent = ua,
                                cookie = cookie,
                                headers = headersMap,
                                sourceIndex = sourceIndex,
                                provider = provider,
                                title = title
                            )
                        )
                    } else {
                        dashCandidates.add(
                            PlaybackCandidate.DirectDashClearKey(
                                url = url,
                                licenseUrl = licenseUrl,
                                userAgent = ua,
                                cookie = cookie,
                                headers = headersMap,
                                sourceIndex = sourceIndex,
                                provider = provider,
                                title = title
                            )
                        )
                    }
                }
                format == StreamFormat.HLS -> {
                    hlsCandidates.add(
                        PlaybackCandidate.DirectHls(
                            url = url,
                            userAgent = ua,
                            cookie = cookie,
                            headers = headersMap,
                            sourceIndex = sourceIndex,
                            provider = provider,
                            title = title
                        )
                    )
                }
                else -> {
                    otherCandidates.add(
                        PlaybackCandidate.DirectProgressive(
                            url = url,
                            userAgent = ua,
                            cookie = cookie,
                            headers = headersMap,
                            sourceIndex = sourceIndex,
                            provider = provider,
                            format = format,
                            title = title
                        )
                    )
                }
            }
        }
        hlsCandidates.sortBy { hlsQualityRank(it.title, it.url) }
        return proxyCandidates + hlsCandidates + dashCandidates + otherCandidates
    }
}

class PlaybackSession {
    private var generation: Long = 0L
    private var orderedBridgeIndices: List<Int> = emptyList()
    private var nextBridgePos: Int = 0

    @Synchronized
    fun startNewTune(
        ch: Channel,
        preferredProvider: String? = null,
        healthTracker: ServerHealthTracker? = null,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        generation++
        val baseOrder = StreamResolver.orderSourcesForChannel(ch, preferredProvider)
        val ranked = healthTracker?.rankSourcePairs(baseOrder, nowMs) ?: baseOrder
        orderedBridgeIndices = ranked
            .filter { (_, src) -> src.addonBase.isNotBlank() && src.rawCncId.isNotBlank() }
            .map { it.first }
        nextBridgePos = 0
        return generation
    }

    @Synchronized
    fun invalidate(): Long {
        generation++
        return generation
    }

    @Synchronized
    fun isActiveGeneration(gen: Long): Boolean = gen == generation

    @Synchronized
    fun nextBridgeSourceIndex(gen: Long): Int {
        if (gen != generation) return -1
        if (nextBridgePos >= orderedBridgeIndices.size) return -1
        return orderedBridgeIndices[nextBridgePos++]
    }
}
