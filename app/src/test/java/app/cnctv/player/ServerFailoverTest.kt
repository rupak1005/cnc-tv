package app.cnctv.player

import app.cnctv.data.model.Channel
import app.cnctv.data.model.RawStreamSpec
import app.cnctv.data.model.StreamSource
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerFailoverTest {

    @Test
    fun isDashUrl_detects_mpd_variants_and_rejects_hls() {
        assertTrue(StreamResolver.isDashUrl("https://cdn.example.com/live/ch1.mpd"))
        assertTrue(StreamResolver.isDashUrl("https://cdn.example.com/live/CH1.MPD?token=abc"))
        assertTrue(StreamResolver.isDashUrl("https://cdn.example.com/dash/stream/manifest"))
        assertTrue(StreamResolver.isDashUrl("https://cdn.example.com/play?id=10&format=mpd"))
        assertTrue(StreamResolver.isDashUrl("https://cdn.example.com/play?protocol=dash"))
        assertFalse(StreamResolver.isDashUrl("https://cdn.example.com/live/ch1.m3u8"))
        assertFalse(StreamResolver.isDashUrl("https://cdn.example.com/dash/playlist.m3u8"))
        assertFalse(StreamResolver.isDashUrl(""))
    }

    @Test
    fun parseBridgeStreamResponse_handles_mpd_clearkey_and_hls_priority() {
        val json = """
            {
              "streams": [
                {
                  "name": "DASH CK",
                  "url": "https://backup1.example/live/ch.mpd?t=1",
                  "clearKey": "00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100"
                },
                {
                  "name": "HLS",
                  "url": "https://backup2.example/live/ch.m3u8"
                }
              ]
            }
        """.trimIndent()

        val parsed = StreamResolver.parseBridgeStreamResponse(json, sourceIndex = 1, provider = "JioTvPlus")
        assertEquals(2, parsed.size)
        assertTrue(parsed[0] is PlaybackCandidate.DirectHls)
        val dash = parsed[1] as PlaybackCandidate.DirectDashClearKey
        assertEquals("https://backup1.example/live/ch.mpd?t=1", dash.url)
        assertTrue(dash.licenseUrl.contains(":"))
    }

    @Test
    fun clearKeyFormatter_normalizes_inline_hex_pairs_and_skips_http_urls() {
        assertNull(ClearKeyFormatter.tryParseInlineLicense("https://sxcce.dpdns.org/jtv/ck/301007"))
        assertNull(ClearKeyFormatter.tryParseInlineLicense("http://license.local/ck"))

        val inlineBytes = ClearKeyFormatter.tryParseInlineLicense(
            "clearkey:00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100"
        )
        assertNotNull(inlineBytes)
        val json = JSONObject(String(inlineBytes!!, Charsets.UTF_8))
        assertEquals("temporary", json.getString("type"))
        val keys = json.getJSONArray("keys")
        assertEquals(1, keys.length())
        assertEquals("oct", keys.getJSONObject(0).getString("kty"))

        val mapBytes = ClearKeyFormatter.normalizeLicenseResponse(
            """{"00112233445566778899aabbccddeeff":"ffeeddccbbaa99887766554433221100"}""".toByteArray()
        )
        assertNotNull(mapBytes)
        val mapJson = JSONObject(String(mapBytes!!, Charsets.UTF_8))
        assertEquals(1, mapJson.getJSONArray("keys").length())

        val passthrough = """{"keys":[{"kty":"oct","kid":"AA","k":"BB"}],"type":"temporary"}"""
        val same = ClearKeyFormatter.normalizeLicenseResponse(passthrough.toByteArray())
        assertEquals(passthrough, String(same!!, Charsets.UTF_8))
    }

    @Test
    fun clearKeyFormatter_supports_multi_key_pairs() {
        val raw = "00112233445566778899aabbccddeeff:ffeeddccbbaa99887766554433221100," +
            "11112222333344445555666677778888:88887777666655554444333322221111"
        val out = ClearKeyFormatter.tryParseInlineLicense(raw)
        assertNotNull(out)
        val json = JSONObject(String(out!!, Charsets.UTF_8))
        assertEquals(2, json.getJSONArray("keys").length())
    }

    @Test
    fun serverHealthTracker_deprioritizes_failing_host_and_recovers_on_success_or_expiry() {
        val tracker = ServerHealthTracker(failureThreshold = 2, baseCooldownMs = 60_000L, maxCooldownMs = 300_000L)
        val ch = Channel(
            number = 1,
            name = "Star Plus",
            normalizedName = "star plus",
            category = "Entertainment",
            languages = listOf("Hindi"),
            isHd = false,
            poster = "",
            sources = listOf(
                StreamSource(
                    addonBase = "https://primary.example/u/1",
                    rawCncId = "cnc:1",
                    provider = "JioTvPlus",
                    streams = listOf(
                        RawStreamSpec("https://primary.example/ch.mpd", "Star Plus", "", "Entertainment", "https://primary.example/ck", "", "", emptyMap())
                    )
                ),
                StreamSource(
                    addonBase = "https://backup.example/u/2",
                    rawCncId = "cnc:2",
                    provider = "JioHotstar2",
                    streams = listOf(
                        RawStreamSpec("https://backup.example/ch.mpd", "Star Plus", "", "Entertainment", "https://backup.example/lic", "", "c=1", emptyMap())
                    )
                )
            )
        )

        val t0 = 1_000_000L
        val initial = StreamResolver.buildDirectCandidates(ch, healthTracker = tracker, nowMs = t0)
        assertEquals("https://primary.example/ch.mpd", initial[0].url)

        tracker.recordCandidateOutcome(initial[0], succeeded = false, nowMs = t0)
        val afterOne = StreamResolver.buildDirectCandidates(ch, healthTracker = tracker, nowMs = t0 + 1_000L)
        assertEquals("https://primary.example/ch.mpd", afterOne[0].url)

        tracker.recordCandidateOutcome(initial[0], succeeded = false, nowMs = t0 + 2_000L)
        val afterTwo = StreamResolver.buildDirectCandidates(ch, healthTracker = tracker, nowMs = t0 + 3_000L)
        assertEquals(2, afterTwo.size)
        assertEquals("https://backup.example/ch.mpd", afterTwo[0].url)
        assertEquals("https://primary.example/ch.mpd", afterTwo[1].url)

        val afterCooldown = StreamResolver.buildDirectCandidates(ch, healthTracker = tracker, nowMs = t0 + 70_000L)
        assertEquals("https://primary.example/ch.mpd", afterCooldown[0].url)

        tracker.recordCandidateOutcome(initial[0], succeeded = false, nowMs = t0 + 80_000L)
        assertTrue(tracker.isDegraded(ServerHealthTracker.extractHostKey("https://primary.example/ch.mpd"), t0 + 81_000L))
        tracker.recordCandidateOutcome(initial[0], succeeded = true, nowMs = t0 + 82_000L)
        assertFalse(tracker.isDegraded(ServerHealthTracker.extractHostKey("https://primary.example/ch.mpd"), t0 + 82_000L))
    }

    @Test
    fun playbackSession_routes_bridge_failover_around_degraded_addon_host() {
        val tracker = ServerHealthTracker(failureThreshold = 2, baseCooldownMs = 60_000L)
        val ch = Channel(
            number = 5,
            name = "Sony SAB",
            normalizedName = "sony sab",
            category = "Entertainment",
            languages = listOf("Hindi"),
            isHd = false,
            poster = "",
            sources = listOf(
                StreamSource("https://down.example/u/1", "cnc:1", "JioTvPlus", emptyList()),
                StreamSource("https://healthy.example/u/2", "cnc:2", "JioHotstar2", emptyList())
            )
        )

        val now = 500_000L
        val downKey = ServerHealthTracker.extractHostKey("https://down.example/u/1")
        tracker.recordFailure(downKey, now)
        tracker.recordFailure(downKey, now + 1_000L)

        val session = PlaybackSession()
        val gen = session.startNewTune(ch, preferredProvider = null, healthTracker = tracker, nowMs = now + 2_000L)
        assertEquals(1, session.nextBridgeSourceIndex(gen))
        assertEquals(0, session.nextBridgeSourceIndex(gen))
        assertEquals(-1, session.nextBridgeSourceIndex(gen))
    }

    @Test
    fun detectFormat_supports_hls_dash_mp4_progressive_smoothstreaming_rtsp_and_auto() {
        assertEquals(StreamFormat.HLS, StreamResolver.detectFormat("https://cdn.example/live/ch.m3u8"))
        assertEquals(StreamFormat.HLS, StreamResolver.detectFormat("https://cdn.example/hls/master?id=1"))
        assertEquals(StreamFormat.DASH, StreamResolver.detectFormat("https://cdn.example/live/ch.mpd"))
        assertEquals(StreamFormat.DASH, StreamResolver.detectFormat("https://cdn.example/dash/stream/manifest"))
        assertEquals(StreamFormat.MP4, StreamResolver.detectFormat("https://cdn.example/vod/movie.mp4"))
        assertEquals(StreamFormat.MP4, StreamResolver.detectFormat("https://cdn.example/play?id=5&format=mp4"))
        assertEquals(StreamFormat.PROGRESSIVE, StreamResolver.detectFormat("https://cdn.example/live/stream.ts"))
        assertEquals(StreamFormat.PROGRESSIVE, StreamResolver.detectFormat("https://cdn.example/vod/clip.mkv"))
        assertEquals(StreamFormat.SMOOTH_STREAMING, StreamResolver.detectFormat("https://cdn.example/live.isml/manifest"))
        assertEquals(StreamFormat.RTSP, StreamResolver.detectFormat("rtsp://cam.example:554/stream1"))
        assertEquals(StreamFormat.AUTO, StreamResolver.detectFormat("https://cdn.example/live/channel?id=42"))
    }

    @Test
    fun buildDirectCandidates_supports_mp4_and_honors_preferred_link_url() {
        val ch = Channel(
            number = 9,
            name = "Multi Link TV",
            normalizedName = "multi link tv",
            category = "Movies",
            languages = listOf("Hindi"),
            isHd = true,
            poster = "",
            sources = listOf(
                StreamSource(
                    addonBase = "https://srv1.example/u/1",
                    rawCncId = "cnc:1",
                    provider = "JioTvPlus",
                    streams = listOf(
                        RawStreamSpec("https://srv1.example/ch.mpd", "4K Feed", "", "Movies", "https://srv1.example/ck", "", "", emptyMap()),
                        RawStreamSpec("https://srv1.example/ch.m3u8", "HD Backup", "", "Movies", "", "", "", emptyMap()),
                        RawStreamSpec("https://srv1.example/ch.mp4", "Direct MP4", "", "Movies", "", "", "", emptyMap())
                    )
                )
            )
        )

        val autoOrder = StreamResolver.buildDirectCandidates(ch, onlyFullHd = false)
        assertEquals(3, autoOrder.size)
        assertTrue(autoOrder[0] is PlaybackCandidate.DirectHls)
        assertTrue(autoOrder[1] is PlaybackCandidate.DirectDashClearKey)
        assertTrue(autoOrder[2] is PlaybackCandidate.DirectProgressive)
        assertEquals(StreamFormat.MP4, (autoOrder[2] as PlaybackCandidate.DirectProgressive).format)

        val pinnedMp4 = StreamResolver.buildDirectCandidates(ch, preferredLinkUrl = "https://srv1.example/ch.mp4")
        assertEquals("https://srv1.example/ch.mp4", pinnedMp4[0].url)
        assertEquals("Link 1 · JioTvPlus (Direct MP4) · MP4", StreamResolver.displayLabel(pinnedMp4[0], 0))
    }

    @Test
    fun prioritizes_full_hd_hls_before_other_hls_dash_and_mp4() {
        val ch = Channel(
            number = 12,
            name = "Star Gold",
            normalizedName = "star gold",
            category = "Movies",
            languages = listOf("Hindi"),
            isHd = true,
            poster = "",
            sources = listOf(
                StreamSource(
                    addonBase = "https://srv.example/u/1",
                    rawCncId = "cnc:1",
                    provider = "JioTvPlus",
                    streams = listOf(
                        RawStreamSpec("https://srv.example/ch.mp4", "MP4 Feed", "", "Movies", "", "", "", emptyMap()),
                        RawStreamSpec("https://srv.example/ch.mpd", "DASH Feed", "", "Movies", "https://srv.example/ck", "", "", emptyMap()),
                        RawStreamSpec("https://srv.example/sd.m3u8", "SD Stream", "", "Movies", "", "", "", emptyMap()),
                        RawStreamSpec("https://srv.example/hd720.m3u8", "720p HD", "", "Movies", "", "", "", emptyMap()),
                        RawStreamSpec("https://srv.example/fhd.m3u8", "1080p Full HD", "", "Movies", "", "", "", emptyMap())
                    )
                )
            )
        )

        val allLinks = StreamResolver.buildDirectCandidates(ch)
        assertEquals(
            listOf(
                "https://srv.example/fhd.m3u8",
                "https://srv.example/hd720.m3u8",
                "https://srv.example/sd.m3u8",
                "https://srv.example/ch.mpd",
                "https://srv.example/ch.mp4"
            ),
            allLinks.map { it.url }
        )

        val fullHdOnly = StreamResolver.buildDirectCandidates(ch, onlyFullHd = true)
        assertEquals(listOf("https://srv.example/fhd.m3u8"), fullHdOnly.map { it.url })
    }

    @Test
    fun formatQualityLabel_formats_4k_and_standard_resolutions() {
        assertEquals("Auto", TvPlayerManager.formatQualityLabel(0))
        assertEquals("240p", TvPlayerManager.formatQualityLabel(240))
        assertEquals("360p", TvPlayerManager.formatQualityLabel(360))
        assertEquals("480p", TvPlayerManager.formatQualityLabel(480))
        assertEquals("720p", TvPlayerManager.formatQualityLabel(720))
        assertEquals("1080p", TvPlayerManager.formatQualityLabel(1080))
        assertEquals("2K (1440p)", TvPlayerManager.formatQualityLabel(1440))
        assertEquals("4K (2160p)", TvPlayerManager.formatQualityLabel(2160))
    }

    @Test
    fun clearKeyFormatter_normalizes_padded_base64_and_dashed_uuids() {
        val padded = """{"keys":[{"kty":"oct","kid":"AB+CD/EF==","k":"12+34/56=="}]}"""
        val normBytes = ClearKeyFormatter.normalizeLicenseResponse(padded.toByteArray())
        assertNotNull(normBytes)
        val normJson = JSONObject(String(normBytes!!, Charsets.UTF_8))
        assertEquals("temporary", normJson.getString("type"))
        val kObj = normJson.getJSONArray("keys").getJSONObject(0)
        assertEquals("AB-CD_EF", kObj.getString("kid"))
        assertEquals("12-34_56", kObj.getString("k"))

        val dashed = "00112233-4455-6677-8899-aabbccddeeff:ffeeddccbbaa99887766554433221100"
        val dashedBytes = ClearKeyFormatter.tryParseInlineLicense(dashed)
        assertNotNull(dashedBytes)
        assertEquals(1, JSONObject(String(dashedBytes!!, Charsets.UTF_8)).getJSONArray("keys").length())
    }

    @Test
    fun clearkey_mpd_with_cookie_is_not_misclassified_as_widevine() {
        val ch = Channel(
            number = 15,
            name = "ClearKey Cookie TV",
            normalizedName = "clearkey cookie tv",
            category = "Entertainment",
            languages = listOf("Hindi"),
            isHd = true,
            poster = "",
            sources = listOf(
                StreamSource(
                    addonBase = "https://srv.example/u/1",
                    rawCncId = "cnc:ck1",
                    provider = "CustomProvider",
                    streams = listOf(
                        RawStreamSpec(
                            url = "https://cdn.example/live/index.mpd",
                            title = "MPD CK",
                            poster = "",
                            nation = "Entertainment",
                            licenseUrl = "https://lic.example/clearkey?id=99",
                            userAgent = "CustomUA",
                            cookie = "hdntl=exp=999",
                            headers = emptyMap()
                        )
                    )
                )
            )
        )
        val candidates = StreamResolver.buildDirectCandidates(ch)
        assertEquals(1, candidates.size)
        assertTrue(candidates[0] is PlaybackCandidate.DirectDashClearKey)
    }

    @Test
    fun clearKeyFormatter_supports_data_uri_and_tracker_prefers_faster_host() {
        val b64 = ClearKeyFormatter.base64UrlEncode(
            """{"keys":[{"kty":"oct","kid":"AA","k":"BB"}],"type":"temporary"}""".toByteArray()
        )
        val parsed = ClearKeyFormatter.tryParseInlineLicense("data:application/json;base64,$b64")
        assertNotNull(parsed)
        assertEquals(1, JSONObject(String(parsed!!, Charsets.UTF_8)).getJSONArray("keys").length())

        val tracker = ServerHealthTracker()
        val slowHost = PlaybackCandidate.DirectHls("https://slow.example/a.m3u8", "", "", emptyMap(), 0, "P")
        val fastHost = PlaybackCandidate.DirectHls("https://fast.example/a.m3u8", "", "", emptyMap(), 1, "P")
        tracker.recordCandidateOutcome(slowHost, succeeded = true, latencyMs = 2_400L)
        tracker.recordCandidateOutcome(fastHost, succeeded = true, latencyMs = 420L)
        val ranked = tracker.rankCandidates(listOf(slowHost, fastHost))
        assertEquals("https://fast.example/a.m3u8", ranked[0].url)
    }

    @Test
    fun httpStatusHelper_classifies_errors_and_detects_updated_streams() {
        assertTrue(HttpStatusHelper.isNonRetryableClientStatus(401))
        assertTrue(HttpStatusHelper.isNonRetryableClientStatus(403))
        assertTrue(HttpStatusHelper.isNonRetryableClientStatus(404))
        assertTrue(HttpStatusHelper.isNonRetryableClientStatus(410))
        assertFalse(HttpStatusHelper.isNonRetryableClientStatus(502))
        assertFalse(HttpStatusHelper.isNonRetryableClientStatus(503))
        assertFalse(HttpStatusHelper.isNonRetryableClientStatus(429))

        assertTrue(HttpStatusHelper.isStaleAuthStatus(401))
        assertTrue(HttpStatusHelper.isStaleAuthStatus(403))
        assertTrue(HttpStatusHelper.isStaleAuthStatus(410))
        assertFalse(HttpStatusHelper.isStaleAuthStatus(404))

        assertEquals("Server refused stream (HTTP 403)", HttpStatusHelper.formatFailureMessage(403))
        assertEquals("Auth required (HTTP 401)", HttpStatusHelper.formatFailureMessage(401))
        assertEquals("Stream not found (HTTP 404)", HttpStatusHelper.formatFailureMessage(404))
        assertEquals("Link expired (HTTP 410)", HttpStatusHelper.formatFailureMessage(410))
        assertEquals("Too many requests (HTTP 429)", HttpStatusHelper.formatFailureMessage(429))
        assertEquals("Server error (HTTP 502)", HttpStatusHelper.formatFailureMessage(502))

        val oldCh = Channel(
            number = 1, name = "Demo", normalizedName = "demo", category = "Movies",
            languages = listOf("Hindi"), isHd = true, poster = "",
            sources = listOf(
                StreamSource(
                    "https://a.example", "id1", "P",
                    listOf(RawStreamSpec("https://cdn.example/a.mpd", "Demo", "", "Movies", "", "", "hdntl=old", emptyMap()))
                )
            )
        )
        val sameCh = oldCh.copy()
        val refreshedCh = oldCh.copy(
            sources = listOf(
                StreamSource(
                    "https://a.example", "id1", "P",
                    listOf(RawStreamSpec("https://cdn.example/a.mpd", "Demo", "", "Movies", "", "", "hdntl=new", emptyMap()))
                )
            )
        )
        assertFalse(HttpStatusHelper.hasDifferentStreams(oldCh, sameCh))
        assertTrue(HttpStatusHelper.hasDifferentStreams(oldCh, refreshedCh))
    }

    @Test
    fun streamFormatPriority_orders_hls_or_dash_first() {
        val ch = Channel(
            number = 5,
            name = "Priority Demo",
            normalizedName = "priority demo",
            category = "Entertainment",
            languages = listOf("Hindi"),
            isHd = true,
            poster = "",
            sources = listOf(
                StreamSource(
                    addonBase = "https://srv.example",
                    rawCncId = "cnc:5",
                    provider = "JioTvPlus",
                    streams = listOf(
                        RawStreamSpec("https://srv.example/live.m3u8", "HD HLS", "", "Entertainment", "", "", "", emptyMap()),
                        RawStreamSpec("https://srv.example/live.mpd", "FHD MPD", "", "Entertainment", "", "", "", emptyMap())
                    )
                )
            )
        )
        val hlsFirst = StreamResolver.buildDirectCandidates(ch, streamPriority = app.cnctv.data.model.StreamFormatPriority.HLS_FIRST)
        assertTrue(hlsFirst[0] is PlaybackCandidate.DirectHls)

        val dashFirst = StreamResolver.buildDirectCandidates(ch, streamPriority = app.cnctv.data.model.StreamFormatPriority.DASH_FIRST)
        assertTrue(dashFirst[0] is PlaybackCandidate.DirectDashClearKey)
    }
}
