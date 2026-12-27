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
        val text = try {
            fetcher.openStream(url).use { it.bufferedReader(Charsets.UTF_8).readText() }
        } catch (_: Throwable) {
            return emptyList()
        }
        return ZeeRepository.parseM3u(
            text = text,
            provider = PROVIDER_NAME,
            raw = true,
            maxChannels = MAX_GLOBAL_CHANNELS
        )
    }

    companion object {
        const val GLOBAL_INDEX_URL = "https://iptv-org.github.io/iptv/index.m3u"
        const val DEFAULT_COUNTRY = "in"
        const val PROVIDER_NAME = "IPTV-Org"
        const val MAX_GLOBAL_CHANNELS = 3_000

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
