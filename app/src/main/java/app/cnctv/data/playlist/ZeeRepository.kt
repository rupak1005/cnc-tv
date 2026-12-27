package app.cnctv.data.playlist

import app.cnctv.data.repo.DefaultHttpStreamFetcher
import app.cnctv.data.repo.HttpStreamFetcher
import org.json.JSONObject
import java.net.URLDecoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors

data class ParsedM3uChannel(
    val name: String,
    val url: String,
    val logo: String = "",
    val group: String = "",
    val language: String = "",
    val tvgId: String = "",
    val provider: String = "M3U",
    val licenseUrl: String = "",
    val userAgent: String = "",
    val cookie: String = "",
    val headers: Map<String, String> = emptyMap()
)

/**
 * Fetches and parses ZeeRepo community playlists (`zee.m3u`, `sony.m3u`) and refreshes
 * `__hdnea__` query/cookie tokens from `cookie2.json` (fallback: `cookie.json`) when fresher.
 *
 * Also provides the shared M3U/M3U8 parser used by `PublicIptvRepository`,
 * `CustomPlaylistRepository`, and `FastM3uSourceRepository`.
 */
class ZeeRepository(
    private val fetcher: HttpStreamFetcher = DefaultHttpStreamFetcher()
) {

    data class FreshToken(
        val channelId: String,
        val normalizedName: String,
        val pathSlug: String,
        val hdneaToken: String,
        val expEpoch: Long
    )

    fun fetchChannels(maxPerPlaylist: Int = 2_000): List<ParsedM3uChannel> {
        // Fetch cookie2.json, cookie.json, zee.m3u, and sony.m3u in parallel for fast sync
        val pool = Executors.newFixedThreadPool(4)
        val result = ArrayList<ParsedM3uChannel>(128)
        try {
            val tokensFuture = pool.submit(Callable { fetchFreshTokens() })
            val zeeFuture = pool.submit(Callable { fetchTextSafe(ZEE_M3U_URL) })
            val sonyFuture = pool.submit(Callable { fetchTextSafe(SONY_M3U_URL) })

            val tokens = try { tokensFuture.get() } catch (_: Throwable) { emptyList() }
            val zeeText = try { zeeFuture.get() } catch (_: Throwable) { null }
            val sonyText = try { sonyFuture.get() } catch (_: Throwable) { null }

            if (!zeeText.isNullOrBlank()) {
                val parsedZee = parseM3u(
                    text = zeeText,
                    provider = PROVIDER_ZEE,
                    raw = false,
                    maxChannels = maxPerPlaylist
                )
                result.addAll(parsedZee.map { ch -> applyFresherTokenIfAvailable(ch, tokens) })
            }
            if (!sonyText.isNullOrBlank()) {
                val parsedSony = parseM3u(
                    text = sonyText,
                    provider = PROVIDER_SONY,
                    raw = true,
                    maxChannels = maxPerPlaylist
                )
                result.addAll(parsedSony)
            }
        } finally {
            pool.shutdownNow()
        }
        return result
    }

    private fun fetchFreshTokens(): List<FreshToken> {
        val pool = Executors.newFixedThreadPool(2)
        val merged = ArrayList<FreshToken>(1024)
        try {
            val f2 = pool.submit(Callable { fetchTextSafe(COOKIE2_JSON_URL) })
            val f1 = pool.submit(Callable { fetchTextSafe(COOKIE_JSON_URL) })
            try { f2.get()?.let { merged.addAll(parseCookieFeed(it)) } } catch (_: Throwable) {}
            try { f1.get()?.let { merged.addAll(parseCookieFeed(it)) } } catch (_: Throwable) {}
        } finally {
            pool.shutdownNow()
        }
        if (merged.isEmpty()) return emptyList()
        return dedupeFreshestTokens(merged).also { fresh ->
            synchronized(tokenLock) {
                cachedTokens = fresh
                cachedTokensAtMs = System.currentTimeMillis()
            }
        }
    }

    private fun fetchTextSafe(url: String): String? = try {
        fetcher.openStream(url).use { it.bufferedReader(Charsets.UTF_8).readText() }
    } catch (_: Throwable) {
        null
    }

    companion object {
        const val ZEE_M3U_URL =
            "https://raw.githubusercontent.com/rathee-ashish/zee-playlist/main/zee.m3u"
        const val SONY_M3U_URL =
            "https://vk-playlist.pages.dev/sony.m3u"
        const val COOKIE2_JSON_URL =
            "https://allinonereborn2.online/jtv-fetch/jstarcookie/cookie2.json"
        const val COOKIE_JSON_URL =
            "https://allinonereborn2.online/jtv-fetch/jstarcookie/cookie.json"

        const val PROVIDER_ZEE = "ZeeRepo"
        const val PROVIDER_SONY = "ZeeSony"
        const val TOKEN_CACHE_TTL_MS = 10L * 60L * 1000L // 10 minutes
        private const val TOKEN_REFRESH_SKEW_SEC = 300L // refresh if expiring within 5 min

        private val tokenLock = Any()
        @Volatile private var cachedTokens: List<FreshToken> = emptyList()
        @Volatile private var cachedTokensAtMs: Long = 0L

        private val ATTR_REGEX = Regex("""([A-Za-z0-9\-]+)\s*=\s*"([^"]*)"""")
        private val HDNEA_REGEX = Regex("""__hdnea__=([^&;\s]+)""")
        private val EXP_REGEX = Regex("""exp=(\d{9,12})""")
        private val CLEARKEY_PAIR_REGEX = Regex("""^[0-9a-fA-F\-]{16,72}:[0-9a-fA-F\-]{16,72}$""")

        fun isHdneaCandidate(url: String, cookie: String): Boolean {
            val lowerUrl = url.lowercase()
            return lowerUrl.contains("__hdnea__=") ||
                cookie.contains("__hdnea__=", ignoreCase = true) ||
                lowerUrl.contains("jiotvpllive.cdn.jio.com") ||
                lowerUrl.contains("jiotvbpkmob.cdn.jio.com")
        }

        fun isTokenExpiringSoon(
            url: String,
            cookie: String,
            nowEpochSec: Long = System.currentTimeMillis() / 1000L,
            skewSec: Long = TOKEN_REFRESH_SKEW_SEC
        ): Boolean {
            val exp = extractExp(url).takeIf { it > 0L } ?: extractExp(cookie)
            return exp == 0L || exp <= (nowEpochSec + skewSec)
        }

        fun clearTokenCache() {
            synchronized(tokenLock) {
                cachedTokens = emptyList()
                cachedTokensAtMs = 0L
            }
        }

        /**
         * ZeeAuthLazy: lazily fetches and caches merged `__hdnea__` tokens from
         * `cookie2.json` and `cookie.json` (10-min TTL unless [force] is true).
         */
        fun refreshTokenCache(
            fetcher: HttpStreamFetcher = DefaultHttpStreamFetcher(),
            force: Boolean = false,
            nowMs: Long = System.currentTimeMillis()
        ): List<FreshToken> {
            synchronized(tokenLock) {
                if (!force && cachedTokens.isNotEmpty() && (nowMs - cachedTokensAtMs) < TOKEN_CACHE_TTL_MS) {
                    return cachedTokens
                }
            }
            val merged = ArrayList<FreshToken>(1024)
            try {
                fetcher.openStream(COOKIE2_JSON_URL).use {
                    merged.addAll(parseCookieFeed(it.bufferedReader(Charsets.UTF_8).readText()))
                }
            } catch (_: Throwable) {
            }
            try {
                fetcher.openStream(COOKIE_JSON_URL).use {
                    merged.addAll(parseCookieFeed(it.bufferedReader(Charsets.UTF_8).readText()))
                }
            } catch (_: Throwable) {
            }
            val deduped = dedupeFreshestTokens(merged)
            if (deduped.isNotEmpty()) {
                synchronized(tokenLock) {
                    cachedTokens = deduped
                    cachedTokensAtMs = nowMs
                }
            }
            return synchronized(tokenLock) { cachedTokens }
        }

        fun applyLazyTokenRefresh(
            url: String,
            cookie: String,
            title: String,
            forceFetch: Boolean = false,
            fetcher: HttpStreamFetcher = DefaultHttpStreamFetcher()
        ): Pair<String, String> {
            if (!isHdneaCandidate(url, cookie)) return url to cookie
            val tokens = refreshTokenCache(fetcher = fetcher, force = forceFetch)
            if (tokens.isEmpty()) return url to cookie
            val dummy = ParsedM3uChannel(name = title, url = url, cookie = cookie)
            val updated = applyFresherTokenIfAvailable(dummy, tokens)
            return updated.url to updated.cookie
        }

        private fun dedupeFreshestTokens(raw: List<FreshToken>): List<FreshToken> {
            val bestBySlug = LinkedHashMap<String, FreshToken>()
            val bestById = LinkedHashMap<String, FreshToken>()
            val bestByName = LinkedHashMap<String, FreshToken>()
            val all = ArrayList<FreshToken>(raw.size)
            for (t in raw) {
                if (t.pathSlug.isNotEmpty()) {
                    val prev = bestBySlug[t.pathSlug]
                    if (prev == null || t.expEpoch > prev.expEpoch) bestBySlug[t.pathSlug] = t
                }
                if (t.channelId.isNotEmpty()) {
                    val prev = bestById[t.channelId]
                    if (prev == null || t.expEpoch > prev.expEpoch) bestById[t.channelId] = t
                }
                if (t.normalizedName.isNotEmpty()) {
                    val prev = bestByName[t.normalizedName]
                    if (prev == null || t.expEpoch > prev.expEpoch) bestByName[t.normalizedName] = t
                }
            }
            val seen = HashSet<String>()
            for (t in bestBySlug.values + bestById.values + bestByName.values) {
                val k = "${t.channelId}|${t.pathSlug}|${t.normalizedName}|${t.expEpoch}"
                if (seen.add(k)) all.add(t)
            }
            return all.sortedByDescending { it.expEpoch }
        }

        /**
         * Parses `cookie2.json` / `cookie.json` feeds into normalized `__hdnea__` token entries.
         */
        fun parseCookieFeed(jsonText: String): List<FreshToken> {
            val out = ArrayList<FreshToken>()
            try {
                val root = JSONObject(jsonText)
                val keys = listOf("successful_results", "failed_results", "results", "channels")
                var foundAnyArray = false
                for (key in keys) {
                    val arr = root.optJSONArray(key) ?: continue
                    foundAnyArray = true
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val errFinalUrl = obj.optJSONObject("error_details")
                            ?.optString("final_url", "")
                            .orEmpty()
                        val finalUrl = errFinalUrl
                            .ifBlank { obj.optString("final_url", "") }
                            .ifBlank { obj.optString("url", "") }
                            .trim()
                        val rawCookie = obj.optString("cookie", "").trim()
                        val tokenMatch = HDNEA_REGEX.find(finalUrl) ?: HDNEA_REGEX.find(rawCookie) ?: continue
                        val hdneaToken = "__hdnea__=${tokenMatch.groupValues[1]}"
                        val exp = extractExp(hdneaToken)
                        if (exp <= 0L) continue
                        val chId = obj.optString("channel_id", "").ifBlank { obj.optString("id", "") }.trim()
                        val chName = obj.optString("channel_name", "").ifBlank { obj.optString("name", "") }.trim()
                        val pathSlug = extractJioPathSlug(finalUrl)
                        out.add(
                            FreshToken(
                                channelId = chId,
                                normalizedName = normalizeName(chName),
                                pathSlug = pathSlug,
                                hdneaToken = hdneaToken,
                                expEpoch = exp
                            )
                        )
                    }
                }
                if (!foundAnyArray) return emptyList()
            } catch (_: Throwable) {
            }
            return out
        }

        fun applyFresherTokenIfAvailable(
            ch: ParsedM3uChannel,
            tokens: List<FreshToken>
        ): ParsedM3uChannel {
            if (tokens.isEmpty()) return ch
            val slug = extractJioPathSlug(ch.url)
            val normName = normalizeName(ch.name)
            val match = tokens.firstOrNull { ch.tvgId.isNotBlank() && it.channelId == ch.tvgId }
                ?: tokens.firstOrNull { slug.isNotEmpty() && it.pathSlug.equals(slug, ignoreCase = true) }
                ?: tokens.firstOrNull { normName.isNotEmpty() && it.normalizedName == normName }
                ?: return ch

            val existingExp = extractExp(ch.url).takeIf { it > 0L } ?: extractExp(ch.cookie)
            if (match.expEpoch <= existingExp) return ch

            val updatedUrl = if (HDNEA_REGEX.containsMatchIn(ch.url)) {
                HDNEA_REGEX.replace(ch.url, match.hdneaToken)
            } else {
                val sep = if (ch.url.contains('?')) '&' else '?'
                "${ch.url}$sep${match.hdneaToken}"
            }

            val updatedCookie = when {
                ch.cookie.isBlank() -> match.hdneaToken
                HDNEA_REGEX.containsMatchIn(ch.cookie) -> HDNEA_REGEX.replace(ch.cookie, match.hdneaToken)
                else -> "${ch.cookie}; ${match.hdneaToken}"
            }

            return ch.copy(url = updatedUrl, cookie = updatedCookie)
        }

        /**
         * Parses an M3U / M3U8 playlist into [ParsedM3uChannel] items.
         * Supports `#EXTINF`, `#EXTVLCOPT`, `#KODIPROP` (ClearKey/Widevine + stream headers),
         * and literal `url|Header=Value&...` suffixes.
         */
        fun parseM3u(
            text: String,
            provider: String = "M3U",
            raw: Boolean = true,
            maxChannels: Int = 20_000,
            applyMacros: Boolean = false
        ): List<ParsedM3uChannel> {
            if (text.isBlank() || maxChannels <= 0) return emptyList()
            return parseM3u(text.lineSequence(), provider, raw, maxChannels, applyMacros)
        }

        /**
         * Streaming line-by-line M3U / M3U8 parser so heavy playlists (10MB+ / 50k+ lines)
         * stop reading the instant [maxChannels] is reached without buffering the full file in RAM.
         */
        fun parseM3u(
            lines: Sequence<String>,
            provider: String = "M3U",
            raw: Boolean = true,
            maxChannels: Int = 20_000,
            applyMacros: Boolean = false
        ): List<ParsedM3uChannel> {
            if (maxChannels <= 0) return emptyList()
            val result = ArrayList<ParsedM3uChannel>(maxChannels.coerceAtMost(1024))

            var curName = ""
            var curLogo = ""
            var curGroup = ""
            var curLang = ""
            var curTvgId = ""
            var curUa = ""
            var curCookie = ""
            var curLicense = ""
            var curHeaders = LinkedHashMap<String, String>()

            fun resetMeta() {
                curName = ""
                curLogo = ""
                curGroup = ""
                curLang = ""
                curTvgId = ""
                curUa = ""
                curCookie = ""
                curLicense = ""
                curHeaders = LinkedHashMap()
            }

            var isFirstLine = true
            for (rawLine in lines) {
                if (result.size >= maxChannels) break
                val line = (if (isFirstLine) rawLine.removePrefix("\uFEFF") else rawLine).trim()
                isFirstLine = false
                if (line.isEmpty()) continue

                when {
                    line.startsWith("#EXTINF", ignoreCase = true) -> {
                        resetMeta()
                        val attrsPart = line.substringBeforeLast(',', line)
                        val titlePart = line.substringAfterLast(',', "").trim()
                        for (m in ATTR_REGEX.findAll(attrsPart)) {
                            val k = m.groupValues[1].lowercase()
                            val v = m.groupValues[2].trim()
                            when (k) {
                                "tvg-id" -> curTvgId = v
                                "tvg-name" -> if (curName.isBlank()) curName = v
                                "tvg-logo" -> curLogo = v
                                "group-title" -> curGroup = v
                                "tvg-language" -> curLang = v
                            }
                        }
                        if (titlePart.isNotBlank()) curName = titlePart
                    }
                    line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                        val opt = line.substringAfter(':').trim()
                        val eqIdx = opt.indexOf('=')
                        if (eqIdx > 0) {
                            val k = opt.substring(0, eqIdx).trim().lowercase()
                            val v = opt.substring(eqIdx + 1).trim()
                            if (v.isNotEmpty()) {
                                when (k) {
                                    "http-user-agent" -> curUa = v
                                    "http-referrer", "http-referer" -> curHeaders["Referer"] = v
                                    "http-origin" -> curHeaders["Origin"] = v
                                    "http-cookie" -> curCookie = v
                                }
                            }
                        }
                    }
                    line.startsWith("#KODIPROP:", ignoreCase = true) -> {
                        val opt = line.substringAfter(':').trim()
                        val eqIdx = opt.indexOf('=')
                        if (eqIdx > 0) {
                            val k = opt.substring(0, eqIdx).trim().lowercase()
                            val v = opt.substring(eqIdx + 1).trim()
                            if (v.isNotEmpty()) {
                                when (k) {
                                    "inputstream.adaptive.license_key" -> curLicense = v
                                    "inputstream.adaptive.stream_headers" -> parseHeaderPairs(v, curHeaders) { hk, hv ->
                                        when {
                                            hk.equals("User-Agent", ignoreCase = true) -> if (curUa.isBlank()) curUa = hv
                                            hk.equals("Cookie", ignoreCase = true) -> if (curCookie.isBlank()) curCookie = hv
                                            else -> curHeaders[hk] = hv
                                        }
                                    }
                                }
                            }
                        }
                    }
                    line.startsWith("#EXTHTTP:", ignoreCase = true) -> {
                        val jsonStr = line.substringAfter(':').trim()
                        try {
                            val obj = JSONObject(jsonStr)
                            val ck = obj.optString("cookie", "").ifBlank { obj.optString("Cookie", "") }.trim()
                            if (ck.isNotEmpty()) curCookie = ck
                            val ref = obj.optString("Referer", "").ifBlank { obj.optString("referer", "") }.trim()
                            if (ref.isNotEmpty()) curHeaders["Referer"] = ref
                            val ori = obj.optString("Origin", "").ifBlank { obj.optString("origin", "") }.trim()
                            if (ori.isNotEmpty()) curHeaders["Origin"] = ori
                            val ua = obj.optString("User-Agent", "").ifBlank { obj.optString("user-agent", "") }.trim()
                            if (ua.isNotEmpty()) curUa = ua
                        } catch (_: Throwable) {
                        }
                    }
                    line.startsWith("#") -> Unit
                    line.startsWith("http://", ignoreCase = true) ||
                        line.startsWith("https://", ignoreCase = true) ||
                        line.startsWith("rtsp://", ignoreCase = true) ||
                        line.startsWith("rtsps://", ignoreCase = true) -> {
                        val (rawBaseUrl, suffixUa, suffixCookie, suffixHeaders) = splitPipeHeaders(line)
                        val normalizedBaseUrl = rawBaseUrl
                            .replace("://jiotvpllive.cdn.jio.com//bpk-tv/", "://jiotvpllive.cdn.jio.com/bpk-tv/")
                        val mergedHeaders = LinkedHashMap<String, String>(curHeaders)
                        mergedHeaders.putAll(suffixHeaders)
                        val resolvedUa = suffixUa.ifBlank { curUa }.ifBlank {
                            if (normalizedBaseUrl.contains("jio.com", ignoreCase = true)) {
                                app.cnctv.player.StreamResolver.JTV_DEFAULT_UA
                            } else {
                                ""
                            }
                        }
                        val resolvedCookie = suffixCookie.ifBlank { curCookie }.ifBlank {
                            HDNEA_REGEX.find(normalizedBaseUrl)?.let { "__hdnea__=${it.groupValues[1]}" }.orEmpty()
                        }
                        val withCookieToken = if (!HDNEA_REGEX.containsMatchIn(normalizedBaseUrl) &&
                            HDNEA_REGEX.containsMatchIn(resolvedCookie)
                        ) {
                            val tok = HDNEA_REGEX.find(resolvedCookie)!!.value
                            val sep = if (normalizedBaseUrl.contains('?')) '&' else '?'
                            "$normalizedBaseUrl$sep$tok"
                        } else {
                            normalizedBaseUrl
                        }
                        val finalUrl = if (applyMacros) FastUrlMacroReplacer.replace(withCookieToken) else withCookieToken
                        if (finalUrl.isNotBlank()) {
                            val finalLicense = when {
                                raw && curLicense.isNotBlank() -> curLicense
                                curLicense.isNotBlank() -> curLicense
                                else -> ""
                            }
                            val displayName = curName.ifBlank {
                                finalUrl.substringAfterLast('/').substringBefore('?').ifBlank { "Channel" }
                            }
                            result.add(
                                ParsedM3uChannel(
                                    name = displayName,
                                    url = finalUrl,
                                    logo = curLogo,
                                    group = curGroup,
                                    language = curLang,
                                    tvgId = curTvgId,
                                    provider = provider,
                                    licenseUrl = sanitizeLicense(finalLicense),
                                    userAgent = resolvedUa,
                                    cookie = resolvedCookie,
                                    headers = mergedHeaders
                                )
                            )
                        }
                        resetMeta()
                    }
                }
            }

            return result
        }

        internal data class PipeResult(
            val url: String,
            val userAgent: String,
            val cookie: String,
            val headers: Map<String, String>
        )

        internal fun splitPipeHeaders(rawLine: String): PipeResult {
            val pipeIdx = rawLine.indexOf('|')
            if (pipeIdx <= 0) return PipeResult(rawLine.trim(), "", "", emptyMap())
            val urlPart = rawLine.substring(0, pipeIdx).trim()
            val headerPart = rawLine.substring(pipeIdx + 1).trim()
            var ua = ""
            var cookie = ""
            val headers = LinkedHashMap<String, String>()
            parseHeaderPairs(headerPart, headers) { k, v ->
                when {
                    k.equals("User-Agent", ignoreCase = true) -> ua = v
                    k.equals("Cookie", ignoreCase = true) -> cookie = v
                    else -> headers[k] = v
                }
            }
            return PipeResult(urlPart, ua, cookie, headers)
        }

        private fun parseHeaderPairs(
            headerStr: String,
            @Suppress("UNUSED_PARAMETER") target: MutableMap<String, String>,
            onPair: (String, String) -> Unit
        ) {
            for (token in headerStr.split('&')) {
                val eq = token.indexOf('=')
                if (eq <= 0) continue
                val key = token.substring(0, eq).trim()
                val rawVal = token.substring(eq + 1).trim()
                if (key.isEmpty() || rawVal.isEmpty()) continue
                val decoded = try {
                    URLDecoder.decode(rawVal.replace("+", "%2B"), "UTF-8")
                } catch (_: Exception) {
                    rawVal
                }
                onPair(key, decoded)
            }
        }

        private fun sanitizeLicense(raw: String): String {
            val t = raw.trim()
            if (t.isEmpty()) return ""
            if (t.startsWith("http://", ignoreCase = true) ||
                t.startsWith("https://", ignoreCase = true) ||
                t.startsWith("{")
            ) {
                return t
            }
            val pairs = t.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
            return if (pairs.isNotEmpty() && pairs.all { CLEARKEY_PAIR_REGEX.matches(it) }) t else t
        }

        internal fun extractExp(text: String): Long =
            EXP_REGEX.find(text)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L

        internal fun extractJioPathSlug(url: String): String {
            val lower = url.lowercase()
            val marker = "/bpk-tv/"
            val idx = lower.indexOf(marker)
            if (idx < 0) return ""
            return lower.substring(idx + marker.length).substringBefore('/').trim()
        }

        private fun normalizeName(s: String): String =
            s.lowercase()
                .replace("&", "and")
                .replace(Regex("[^a-z0-9]"), "")
    }
}
