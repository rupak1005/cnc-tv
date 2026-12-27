package app.cnctv.data.playlist

import app.cnctv.data.repo.DefaultHttpStreamFetcher
import app.cnctv.data.repo.HttpStreamFetcher
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream

/**
 * Fetches Samsung TV+ channels from `i.mjh.nz/SamsungTVPlus/.channels.json.gz` (with GitHub mirror).
 * Supports direct `url` values and fallback `https://jmp2.uk/${slug.replace("{id}", key)}` templates,
 * resolving 302 targets via `HEAD` with a 15-minute in-memory cache.
 */
class SamsungTvPlusRepository(
    private val fetcher: HttpStreamFetcher = DefaultHttpStreamFetcher()
) {

    fun fetchChannels(regionCode: String = DEFAULT_REGION, maxChannels: Int = 1_500): List<ParsedM3uChannel> {
        val jsonText = fetchGzipJson(PRIMARY_URL) ?: fetchGzipJson(MIRROR_URL) ?: return emptyList()
        return parseCatalogJson(jsonText, regionCode, maxChannels)
    }

    private fun fetchGzipJson(url: String): String? = try {
        fetcher.openStream(url).use { raw ->
            val stream: InputStream = try {
                GZIPInputStream(raw)
            } catch (_: Exception) {
                return null
            }
            stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
    } catch (_: Throwable) {
        null
    }

    companion object {
        const val PRIMARY_URL = "https://i.mjh.nz/SamsungTVPlus/.channels.json.gz"
        const val MIRROR_URL =
            "https://raw.githubusercontent.com/matthuisman/i.mjh.nz/master/SamsungTVPlus/.channels.json.gz"
        const val DEFAULT_REGION = "in"
        const val PROVIDER_NAME = "SamsungTV+"
        const val REDIRECT_CACHE_TTL_MS = 15L * 60L * 1000L // 15 minutes

        private data class CachedRedirect(val targetUrl: String, val expiresAtMs: Long)

        private val redirectCache = ConcurrentHashMap<String, CachedRedirect>()

        fun parseCatalogJson(
            jsonText: String,
            regionCode: String = DEFAULT_REGION,
            maxChannels: Int = 1_500
        ): List<ParsedM3uChannel> {
            val out = ArrayList<ParsedM3uChannel>()
            try {
                val root = JSONObject(jsonText)
                val slug = root.optString("slug", "stvp-{id}").ifBlank { "stvp-{id}" }
                val regions = root.optJSONObject("regions") ?: return emptyList()

                val targetRegions: List<String> = when (regionCode.lowercase().trim()) {
                    "all" -> {
                        val list = ArrayList<String>()
                        val keys = regions.keys()
                        while (keys.hasNext()) list.add(keys.next())
                        list.sorted()
                    }
                    else -> listOf(regionCode.lowercase().trim())
                }

                for (code in targetRegions) {
                    if (out.size >= maxChannels) break
                    val regObj = regions.optJSONObject(code) ?: continue
                    val channelsObj = regObj.optJSONObject("channels") ?: continue
                    val chKeys = channelsObj.keys()
                    while (chKeys.hasNext() && out.size < maxChannels) {
                        val key = chKeys.next()
                        val chObj = channelsObj.optJSONObject(key) ?: continue
                        val name = chObj.optString("name", "").trim()
                        if (name.isEmpty()) continue
                        val directUrl = chObj.optString("url", "").trim()
                        val streamUrl = if (directUrl.startsWith("http://", ignoreCase = true) ||
                            directUrl.startsWith("https://", ignoreCase = true)
                        ) {
                            directUrl
                        } else {
                            "https://jmp2.uk/${slug.replace("{id}", key)}"
                        }
                        val logo = chObj.optString("logo", "").trim()
                        val group = chObj.optString("group", "Entertainment").ifBlank { "Entertainment" }
                        val lang = inferRegionLanguage(code)
                        out.add(
                            ParsedM3uChannel(
                                name = name,
                                url = streamUrl,
                                logo = logo,
                                group = group,
                                language = lang,
                                tvgId = key,
                                provider = PROVIDER_NAME
                            )
                        )
                    }
                }
            } catch (_: Throwable) {
            }
            return out
        }

        fun isJmp2Url(url: String): Boolean =
            url.startsWith("https://jmp2.uk/", ignoreCase = true) ||
                url.startsWith("http://jmp2.uk/", ignoreCase = true)

        /**
         * Resolves `https://jmp2.uk/...` 302 redirects via HEAD and caches the target URL for 15 minutes.
         * Safe to call on a background thread; falls back to [url] if resolution fails.
         */
        fun resolveJmp2Redirect(url: String, nowMs: Long = System.currentTimeMillis()): String {
            if (!isJmp2Url(url)) return url
            redirectCache[url]?.let { cached ->
                if (nowMs < cached.expiresAtMs && cached.targetUrl.isNotBlank()) {
                    return cached.targetUrl
                }
            }
            var conn: HttpURLConnection? = null
            return try {
                conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "HEAD"
                    instanceFollowRedirects = false
                    connectTimeout = 5_000
                    readTimeout = 5_000
                    setRequestProperty("User-Agent", "cnc-tv/1.0 (AndroidTV)")
                }
                val code = conn.responseCode
                val location = conn.getHeaderField("Location")?.trim().orEmpty()
                val resolved = if (code in 300..399 && location.startsWith("http", ignoreCase = true)) {
                    location
                } else {
                    url
                }
                if (resolved != url) {
                    redirectCache[url] = CachedRedirect(resolved, nowMs + REDIRECT_CACHE_TTL_MS)
                }
                resolved
            } catch (_: Exception) {
                url
            } finally {
                try {
                    conn?.disconnect()
                } catch (_: Exception) {
                }
            }
        }

        fun clearRedirectCache() {
            redirectCache.clear()
        }

        private fun inferRegionLanguage(regionCode: String): String = when (regionCode.lowercase()) {
            "in" -> "Hindi"
            "us", "gb", "ca" -> "English"
            "es" -> "Spanish"
            "fr" -> "French"
            "de", "at", "ch" -> "German"
            "it" -> "Italian"
            "kr" -> "Korean"
            else -> "English"
        }
    }
}
