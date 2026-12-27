package app.cnctv.data.playlist

import app.cnctv.data.repo.HttpStreamFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class PlaylistRepositoriesTest {

    @Test
    fun parseM3u_extracts_kodiprop_extvlcopt_and_pipe_headers() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="167" tvg-name="Zee TV HD" tvg-logo="https://img.example/zee.png" group-title="Entertainment" tvg-language="Hindi",Zee TV HD
            #KODIPROP:inputstream.adaptive.license_type=clearkey
            #KODIPROP:inputstream.adaptive.license_key=11111111111111111111111111111111:22222222222222222222222222222222
            #EXTVLCOPT:http-user-agent=VlcUA/1.0
            https://cdn.example/bpk-tv/ZeeTVHD_BTS/WDVLive/index.mpd?__hdnea__=st=100~exp=200~hmac=old|Referer=https%3A%2F%2Fexample.com%2F&Cookie=foo%3Dbar
        """.trimIndent()

        val list = ZeeRepository.parseM3u(m3u, provider = "ZeeRepo", raw = false)
        assertEquals(1, list.size)
        val ch = list[0]
        assertEquals("Zee TV HD", ch.name)
        assertEquals("167", ch.tvgId)
        assertEquals("Entertainment", ch.group)
        assertEquals("Hindi", ch.language)
        assertEquals("https://img.example/zee.png", ch.logo)
        assertEquals("11111111111111111111111111111111:22222222222222222222222222222222", ch.licenseUrl)
        assertEquals("VlcUA/1.0", ch.userAgent)
        assertEquals("foo=bar", ch.cookie)
        assertEquals("https://example.com/", ch.headers["Referer"])
        assertEquals("https://cdn.example/bpk-tv/ZeeTVHD_BTS/WDVLive/index.mpd?__hdnea__=st=100~exp=200~hmac=old", ch.url)
    }

    @Test
    fun zeeTokenRefresh_replaces_only_when_fresher() {
        val cookieJson = """
            {
              "successful_results": [
                {
                  "channel_id": "167",
                  "channel_name": "Zee TV HD",
                  "final_url": "https://jiotvpllive.cdn.jio.com/bpk-tv/ZeeTVHD_BTS/WDVLive/index.mpd?__hdnea__=st=500~exp=9999999999~hmac=fresh"
                }
              ]
            }
        """.trimIndent()
        val tokens = ZeeRepository.parseCookieFeed(cookieJson)
        assertEquals(1, tokens.size)

        val staleCh = ParsedM3uChannel(
            name = "Zee TV HD",
            tvgId = "167",
            url = "https://jiotvpllive.cdn.jio.com/bpk-tv/ZeeTVHD_BTS/WDVLive/index.mpd?__hdnea__=st=100~exp=200~hmac=old"
        )
        val refreshed = ZeeRepository.applyFresherTokenIfAvailable(staleCh, tokens)
        assertTrue(refreshed.url.contains("hmac=fresh"))
        assertTrue(refreshed.cookie.contains("hmac=fresh"))

        val alreadyNewer = ParsedM3uChannel(
            name = "Zee TV HD",
            tvgId = "167",
            url = "https://jiotvpllive.cdn.jio.com/bpk-tv/ZeeTVHD_BTS/WDVLive/index.mpd?__hdnea__=st=999~exp=99999999999~hmac=newest"
        )
        val kept = ZeeRepository.applyFresherTokenIfAvailable(alreadyNewer, tokens)
        assertTrue(kept.url.contains("hmac=newest"))
    }

    @Test
    fun samsungCatalog_uses_direct_url_or_jmp2_template() {
        val json = """
            {
              "slug": "stvp-{id}",
              "regions": {
                "in": {
                  "name": "India",
                  "channels": {
                    "INBC123": { "name": "Direct Ch", "group": "News", "url": "https://cdn.example/live.m3u8", "logo": "https://img.example/1.png" },
                    "INBC456": { "name": "Redirect Ch", "group": "Movies", "logo": "https://img.example/2.png" }
                  }
                }
              }
            }
        """.trimIndent()
        val items = SamsungTvPlusRepository.parseCatalogJson(json, regionCode = "in")
        assertEquals(2, items.size)
        val direct = items.first { it.tvgId == "INBC123" }
        val redirect = items.first { it.tvgId == "INBC456" }
        assertEquals("https://cdn.example/live.m3u8", direct.url)
        assertEquals("https://jmp2.uk/stvp-INBC456", redirect.url)
        assertTrue(SamsungTvPlusRepository.isJmp2Url(redirect.url))
        assertFalse(SamsungTvPlusRepository.isJmp2Url(direct.url))
    }

    @Test
    fun macroReplacer_replaces_tcl_and_xiaomi_macros_and_detects_pluto() {
        val tclUrl = "https://d3.example/hls/master.m3u8?ads.ifa=%5BIFA%5D&ads.lmt=%5BLMT%5D&rdid={DEVICE_ID}&dnt={DNT}&device[did]=REPLACE_ME"
        val replaced = FastUrlMacroReplacer.replace(tclUrl, deviceId = "dev-123")
        assertFalse(replaced.contains("%5BIFA%5D"))
        assertFalse(replaced.contains("{DEVICE_ID}"))
        assertFalse(replaced.contains("REPLACE_ME"))
        assertTrue(replaced.contains("ads.ifa=dev-123"))
        assertTrue(replaced.contains("ads.lmt=1"))
        assertTrue(replaced.contains("rdid=dev-123"))
        assertTrue(replaced.contains("dnt=1"))

        assertTrue(FastUrlMacroReplacer.isPlutoTvUrl("https://service-stitcher.clusters.pluto.tv/v1/stitch/embed/hls/channel/1/master.m3u8"))
        assertTrue(FastUrlMacroReplacer.isPlutoTvUrl("https://pluto.tv/live/master.m3u8"))
        assertFalse(FastUrlMacroReplacer.isPlutoTvUrl("https://example.com/pluto.m3u8"))
    }

    @Test
    fun publicIptv_and_customPlaylists_resolve_and_cap_properly() {
        assertEquals(PublicIptvRepository.GLOBAL_INDEX_URL, PublicIptvRepository.resolveUrl("all"))
        assertEquals("https://iptv-org.github.io/iptv/countries/in.m3u", PublicIptvRepository.resolveUrl("IN"))

        val fakeM3u = "#EXTM3U\n#EXTINF:-1,Ch A\nhttps://example.com/a.m3u8|Referer=https%3A%2F%2Fref.example%2F\n"
        val fakeFetcher = object : HttpStreamFetcher {
            override fun openStream(url: String): InputStream =
                ByteArrayInputStream(fakeM3u.toByteArray(Charsets.UTF_8))
        }
        val urls = (1..15).map { "https://list$it.example/pl.m3u" }
        val custom = CustomPlaylistRepository(fakeFetcher).fetchAll(urls)
        // Capped at 10 playlists × 1 channel each
        assertEquals(10, custom.size)
        assertEquals("https://ref.example/", custom[0].headers["Referer"])
    }

    @Test
    fun customPlaylists_still_loads_working_playlists_when_one_url_fails() {
        val fakeFetcher = object : HttpStreamFetcher {
            override fun openStream(url: String): InputStream {
                if (url.contains("broken.example")) {
                    throw java.io.IOException("Simulated 404")
                }
                val body = "#EXTM3U\n#EXTINF:-1,Ch from $url\nhttps://stream.example/live.m3u8\n"
                return ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
            }
        }
        val urls = listOf(
            "https://ok1.example/a.m3u",
            "https://broken.example/fail.m3u",
            "https://ok2.example/b.m3u"
        )
        val loaded = CustomPlaylistRepository(fakeFetcher).fetchAll(urls)
        assertEquals(2, loaded.size)
    }

    @Test
    fun parseM3u_streaming_stops_early_at_maxChannels_without_consuming_entire_heavy_playlist() {
        var linesConsumed = 0
        val lazyHeavyStream = sequence {
            yield("#EXTM3U")
            for (i in 1..50_000) {
                linesConsumed++
                yield("#EXTINF:-1,Heavy Ch $i")
                yield("https://stream.example/ch$i.m3u8")
            }
        }
        val parsed = ZeeRepository.parseM3u(lazyHeavyStream, provider = "HeavyTest", raw = true, maxChannels = 5)
        assertEquals(5, parsed.size)
        assertTrue("Expected early stop, consumed $linesConsumed lines", linesConsumed <= 6)
    }

    @Test
    fun parseM3u_loads_20000_channels_fast_via_streaming() {
        val heavy20k = sequence {
            yield("#EXTM3U")
            for (i in 1..20_000) {
                yield("#EXTINF:-1 group-title=\"General\",Ch $i")
                yield("https://stream.example/live/$i.m3u8")
            }
        }
        val start = System.currentTimeMillis()
        val parsed = ZeeRepository.parseM3u(heavy20k, provider = "Heavy20k", raw = true, maxChannels = 20_000)
        val elapsedMs = System.currentTimeMillis() - start
        assertEquals(20_000, parsed.size)
        assertTrue("20k streaming parse took too long: ${elapsedMs}ms", elapsedMs < 10_000L)
    }

    @Test
    fun zeeParser_supports_exthttp_failedResults_and_skips_bridge_for_m3u_sources() {
        val m3u = """
            #EXTM3U
            #EXTINF:-1 tvg-id="165",Zee Cinema HD
            #EXTHTTP:{"cookie":"__hdnea__=st=10~exp=500~hmac=abc","Referer":"https://www.jiotv.com/","Origin":"https://www.jiotv.com","User-Agent":"ExtHttpUA/2.0"}
            https://jiotvpllive.cdn.jio.com//bpk-tv/ZeeCinemaHD_BTS/WDVLive/index.mpd
        """.trimIndent()
        val parsed = ZeeRepository.parseM3u(m3u, provider = "ZeeRepo", raw = true)
        assertEquals(1, parsed.size)
        assertEquals("ExtHttpUA/2.0", parsed[0].userAgent)
        assertEquals("https://www.jiotv.com/", parsed[0].headers["Referer"])
        assertEquals("https://www.jiotv.com", parsed[0].headers["Origin"])
        assertTrue(parsed[0].url.contains("jiotvpllive.cdn.jio.com/bpk-tv/"))
        assertTrue(parsed[0].url.contains("__hdnea__=st=10~exp=500~hmac=abc"))

        val cookieJson = """
            {
              "failed_results": [
                {
                  "channel_id": "165",
                  "channel_name": "Zee Cinema HD",
                  "error_details": {
                    "final_url": "https://jiotvpllive.cdn.jio.com/bpk-tv/ZeeCinemaHD_BTS/WDVLive/index.mpd?__hdnea__=st=20~exp=9999999999~hmac=failedok"
                  }
                }
              ]
            }
        """.trimIndent()
        val tokens = ZeeRepository.parseCookieFeed(cookieJson)
        assertEquals(1, tokens.size)
        val refreshed = ZeeRepository.applyFresherTokenIfAvailable(parsed[0], tokens)
        assertTrue(refreshed.url.contains("hmac=failedok"))

        val macroOut = FastUrlMacroReplacer.replace(
            "https://fast.example/live.m3u8?dnt=REPLACE_ME&gdpr=REPLACE_ME&ifa_type=REPLACE_ME"
        )
        assertTrue(macroOut.contains("dnt=1"))
        assertTrue(macroOut.contains("gdpr=0"))
        assertTrue(macroOut.contains("ifa_type=aaid"))

        val ch = app.cnctv.data.model.Channel(
            number = 1,
            name = "M3U Only",
            normalizedName = "m3uonly",
            category = "News",
            languages = listOf("English"),
            isHd = false,
            poster = "",
            sources = listOf(
                app.cnctv.data.model.StreamSource(
                    addonBase = "",
                    rawCncId = "m3u:IPTV-Org:1",
                    provider = "IPTV-Org",
                    streams = emptyList()
                )
            )
        )
        val session = app.cnctv.player.PlaybackSession()
        val gen = session.startNewTune(ch)
        assertEquals(-1, session.nextBridgeSourceIndex(gen))
    }

    @Test
    fun zeeAuthLazy_caches_and_refreshes_expiring_hdnea_tokens() {
        ZeeRepository.clearTokenCache()
        val cookie2 = """
            {"successful_results":[{"channel_id":"165","channel_name":"Zee Cinema HD","final_url":"https://jiotvpllive.cdn.jio.com/bpk-tv/ZeeCinemaHD_BTS/WDVLive/index.mpd?__hdnea__=st=100~exp=9999999999~hmac=c2fresh"}]}
        """.trimIndent()
        val cookie1 = """
            {"successful_results":[{"channel_id":"167","channel_name":"Zee TV HD","final_url":"https://jiotvpllive.cdn.jio.com/bpk-tv/ZeeTVHD_BTS/WDVLive/index.mpd?__hdnea__=st=100~exp=9999999999~hmac=c1fresh"}]}
        """.trimIndent()
        val fakeFetcher = object : HttpStreamFetcher {
            override fun openStream(url: String): InputStream {
                val body = if (url.contains("cookie2")) cookie2 else cookie1
                return ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
            }
        }
        assertTrue(ZeeRepository.isHdneaCandidate("https://jiotvpllive.cdn.jio.com/bpk-tv/ZeeTVHD_BTS/WDVLive/index.mpd", ""))
        assertTrue(ZeeRepository.isTokenExpiringSoon("https://x/?__hdnea__=st=1~exp=200~hmac=old", "", nowEpochSec = 1000L))

        val (freshUrl, freshCookie) = ZeeRepository.applyLazyTokenRefresh(
            url = "https://jiotvpllive.cdn.jio.com/bpk-tv/ZeeTVHD_BTS/WDVLive/index.mpd?__hdnea__=st=1~exp=200~hmac=old",
            cookie = "",
            title = "Zee TV HD",
            forceFetch = true,
            fetcher = fakeFetcher
        )
        assertTrue(freshUrl.contains("hmac=c1fresh"))
        assertTrue(freshCookie.contains("hmac=c1fresh"))

        val (freshUrl2, _) = ZeeRepository.applyLazyTokenRefresh(
            url = "https://jiotvpllive.cdn.jio.com/bpk-tv/ZeeCinemaHD_BTS/WDVLive/index.mpd?__hdnea__=st=1~exp=200~hmac=old",
            cookie = "",
            title = "Zee Cinema HD",
            forceFetch = false,
            fetcher = fakeFetcher
        )
        assertTrue(freshUrl2.contains("hmac=c2fresh"))
    }
}
