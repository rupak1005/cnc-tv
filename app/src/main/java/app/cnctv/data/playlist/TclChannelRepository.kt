package app.cnctv.data.playlist

import app.cnctv.data.repo.DefaultHttpStreamFetcher
import app.cnctv.data.repo.HttpStreamFetcher

/**
 * Loads TCL Channel FAST streams from the public M3U fallback (`https://www.apsattv.com/tclplus.m3u`)
 * with SSAI/ad-tech URL macro replacement via [FastUrlMacroReplacer].
 *
 * Note: TCL's `hwlauncher-o.api.leiniao.com/api/v4/waterfall/tabs` and `/columns` endpoints
 * require TCL's private `TCL1-HMAC-SHA256` signing secret, which is not bundled in this app.
 */
class TclChannelRepository(
    private val fetcher: HttpStreamFetcher = DefaultHttpStreamFetcher()
) {
    private val fastRepo = FastM3uSourceRepository(fetcher)

    fun fetchChannels(maxChannels: Int = 2_000, regionFilter: String = "all"): List<ParsedM3uChannel> =
        fastRepo.fetchM3u(
            url = TCL_M3U_URL,
            provider = PROVIDER_NAME,
            maxChannels = maxChannels,
            regionFilter = regionFilter
        )

    companion object {
        const val TCL_M3U_URL = "https://www.apsattv.com/tclplus.m3u"
        const val PROVIDER_NAME = "TCLChannel"
    }
}
