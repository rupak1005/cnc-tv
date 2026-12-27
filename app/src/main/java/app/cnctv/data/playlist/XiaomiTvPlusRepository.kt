package app.cnctv.data.playlist

import app.cnctv.data.repo.DefaultHttpStreamFetcher
import app.cnctv.data.repo.HttpStreamFetcher
import org.json.JSONObject

/**
 * Loads Xiaomi TV+ channels from the public M3U fallback (`https://www.apsattv.com/xiaomi.m3u`)
 * with macro replacement via [FastUrlMacroReplacer].
 *
 * Note: Xiaomi's `/mitv/guide` and `/mitv/pluto/token` endpoints require Xiaomi's private
 * HmacSHA1 signing secret (`opaque=<hmac>`), which is not bundled in this app. For Pluto TV
 * URLs (`.pluto.tv/` or `://pluto.tv/`), [TvPlayerManager] still attaches `plutotv-device-dnt: 1`
 * (and `Authorization: Bearer <token>` if an optional signed token URL is configured).
 */
class XiaomiTvPlusRepository(
    private val fetcher: HttpStreamFetcher = DefaultHttpStreamFetcher()
) {
    private val fastRepo = FastM3uSourceRepository(fetcher)

    fun fetchChannels(maxChannels: Int = 1_500, regionFilter: String = "all"): List<ParsedM3uChannel> =
        fastRepo.fetchM3u(
            url = XIAOMI_M3U_URL,
            provider = PROVIDER_NAME,
            maxChannels = maxChannels,
            regionFilter = regionFilter
        )

    /**
     * Optional helper to read a Pluto TV bearer token if the user supplies a signed token URL.
     */
    fun fetchPlutoBearerToken(tokenUrl: String): String? {
        if (!tokenUrl.startsWith("http://", ignoreCase = true) &&
            !tokenUrl.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        return try {
            val text = fetcher.openStream(tokenUrl).use { it.bufferedReader(Charsets.UTF_8).readText() }
            val root = JSONObject(text)
            root.optString("token", "")
                .ifBlank { root.optString("accessToken", "") }
                .ifBlank { root.optJSONObject("data")?.optString("token", "").orEmpty() }
                .trim()
                .ifBlank { null }
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        const val XIAOMI_M3U_URL = "https://www.apsattv.com/xiaomi.m3u"
        const val PROVIDER_NAME = "XiaomiTV+"
        const val PLUTO_DNT_HEADER = "plutotv-device-dnt"
        const val PLUTO_DNT_VALUE = "1"
    }
}
