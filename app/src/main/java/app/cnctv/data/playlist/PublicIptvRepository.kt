package app.cnctv.data.playlist

import app.cnctv.data.repo.DefaultHttpStreamFetcher
import app.cnctv.data.repo.HttpStreamFetcher

/**
 * Fetches community free-to-air IPTV playlists from `iptv-org` (global index capped at 3,000
 * channels, or country-specific playlist `countries/$code.m3u`).
 */
class PublicIptvRepository(
    private val fetcher: HttpStreamFetcher = DefaultHttpStreamFetcher()
) {
    fun fetchChannels(countryCode: String = DEFAULT_COUNTRY): List<ParsedM3uChannel> {
        val url = resolveUrl(countryCode)
        return try {
            fetcher.openStream(url).use { stream ->
                java.io.BufferedReader(java.io.InputStreamReader(stream, Charsets.UTF_8), 64 * 1024).useLines { lines ->
                    ZeeRepository.parseM3u(
                        lines = lines,
                        provider = PROVIDER_NAME,
                        raw = true,
                        maxChannels = MAX_GLOBAL_CHANNELS
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    companion object {
        const val GLOBAL_INDEX_URL = "https://iptv-org.github.io/iptv/index.m3u"
        const val DEFAULT_COUNTRY = "in"
        const val PROVIDER_NAME = "IPTV-Org"
        const val MAX_GLOBAL_CHANNELS = 20_000

        fun resolveUrl(countryCode: String): String {
            val code = countryCode.trim().lowercase()
            return if (code.isEmpty() || code == "all") {
                GLOBAL_INDEX_URL
            } else {
                "https://iptv-org.github.io/iptv/countries/$code.m3u"
            }
        }
    }
}
