package app.cnctv.data.events

import app.cnctv.data.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveEventsRepositoryTest {

    @Test
    fun parses_espn_scoreboard_header_and_sorts_live_first() {
        val nowMs = LiveEventsRepository.parseIsoDateMs("2026-12-26T06:00:00Z")
        val sampleJson = """
            {
              "sports": [{
                "leagues": [{
                  "name": "Trans-Tasman Trophy",
                  "events": [
                    {
                      "id": "up1",
                      "date": "2026-12-26T08:00:00Z",
                      "fullStatus": { "type": { "state": "pre", "shortDetail": "Scheduled" } },
                      "competitors": [
                        { "displayName": "South Africa", "abbreviation": "SA", "color": "#166534" },
                        { "displayName": "England", "abbreviation": "ENG", "color": "#991B1B" }
                      ]
                    },
                    {
                      "id": "lv1",
                      "date": "2026-12-26T04:00:00Z",
                      "fullStatus": { "type": { "state": "in", "shortDetail": "Live" } },
                      "competitors": [
                        { "displayName": "Australia", "abbreviation": "AUS", "color": "#1E3A8A", "score": "210/4" },
                        { "displayName": "New Zealand", "abbreviation": "NZ", "color": "#0F172A", "score": "" }
                      ]
                    }
                  ]
                }]
              }]
            }
        """.trimIndent()

        val parsed = LiveEventsRepository.parseScoreboardHeader("Cricket", sampleJson, nowMs)
        val sorted = LiveEventsRepository.sortAndTrim(parsed, nowMs)
        assertEquals(2, sorted.size)
        assertEquals(LiveEventState.LIVE, sorted[0].state)
        assertEquals("AUS", sorted[0].homeAbbr)
        assertEquals("NZ", sorted[0].awayAbbr)
        assertEquals("2:00:00", LiveEventsRepository.formatCountdown(sorted[0], nowMs))
        assertEquals("in 2:00:00", LiveEventsRepository.formatCountdown(sorted[1], nowMs))

        val liveOnly = LiveEventsRepository.filterEvents(sorted, LiveEventFilter.LIVE, nowMs)
        assertEquals(1, liveOnly.size)
        assertEquals("lv1", liveOnly[0].id)
    }

    @Test
    fun formatCountdown_handles_starting_soon_and_hours() {
        val nowMs = LiveEventsRepository.parseIsoDateMs("2026-12-26T10:00:00Z")
        val soon = LiveEvent(
            "1", "Cricket", "BBL", LiveEventState.UPCOMING,
            nowMs + 15 * 60_000L, "Scheduled", "Sixers", "SIX", "#BE185D", "", "Heat", "HEA", "#0F766E", ""
        )
        val later = soon.copy(id = "2", startTimeMs = nowMs + 4 * 3_600_000L)
        assertEquals("Starting soon", LiveEventsRepository.formatCountdown(soon, nowMs))
        assertEquals("in 4 hours", LiveEventsRepository.formatCountdown(later, nowMs))
    }

    @Test
    fun matches_best_sports_channel_for_cricket_event() {
        val ev = LiveEvent(
            "1", "Cricket", "Test", LiveEventState.LIVE, 0L, "Live",
            "Australia", "AUS", "#1E3A8A", "", "New Zealand", "NZ", "#0F172A", ""
        )
        val channels = listOf(
            Channel(1, "News 24", "news 24", "News", listOf("Hindi"), false, "", emptyList()),
            Channel(2, "Sony Sports Ten 2 HD", "sony sports ten 2 hd", "Sports", listOf("English"), true, "", emptyList()),
            Channel(3, "Star Sports 1 HD", "star sports 1 hd", "Sports", listOf("Hindi"), true, "", emptyList())
        )
        val matched = LiveEventsRepository.matchSportsChannel(ev, channels)
        assertTrue(matched?.name == "Star Sports 1 HD")
    }

    @Test
    fun parses_and_merges_cricify_and_playz_manifest_live_events() {
        val cricifyPayload = """CricifyLiveEvents::{"eventId":15610,"title":"Australia vs New Zealand","poster":"https://card.cncverse.dpdns.org/?title=Trans-Tasman+Trophy&teamA=Australia&teamB=New+Zealand&time=Dec+25%2C+2026+11%3A30+PM+UTC&isLive=true&isEnded=false","formats":[{"title":"WILLOW"}]}"""
        val playzPayload = """PlayZTVLiveEvents::{"eventId":59,"title":"Australia vs New Zealand","poster":"https://card.cncverse.dpdns.org/?title=Trans-Tasman+Trophy&teamA=Australia&teamB=New+Zealand&time=Dec+25%2C+2026+11%3A30+PM+UTC&isLive=true&isEnded=false","formats":[{"title":"TNT SPORTS"}]}"""
        val b64 = java.util.Base64.getEncoder()
        val cricId = "cnc:" + b64.encodeToString(cricifyPayload.toByteArray(Charsets.UTF_8))
        val playzId = "cnc:" + b64.encodeToString(playzPayload.toByteArray(Charsets.UTF_8))
        val cricCatalog = """{"metas":[{"id":"$cricId","name":"🔴 Australia vs New Zealand"}]}"""
        val playzCatalog = """{"metas":[{"id":"$playzId","name":"🔴 Australia vs New Zealand"}]}"""

        val cricList = LiveEventsRepository.parseManifestLiveEventsCatalog(cricCatalog, "https://cncverse.dpdns.org/u/x")
        val playzList = LiveEventsRepository.parseManifestLiveEventsCatalog(playzCatalog, "https://cncverse.dpdns.org/u/x")
        val merged = LiveEventsRepository.mergeEvents(cricList + playzList, emptyList())

        assertEquals(1, merged.size)
        assertEquals(LiveEventState.LIVE, merged[0].state)
        assertEquals(2, merged[0].sources.size)
        assertEquals("Cricket", merged[0].sport)
        val playable = LiveEventsRepository.toPlayableChannel(merged[0])
        assertEquals(2, playable.sources.size)

        val sections = LiveEventsRepository.groupIntoSections(cricList + playzList)
        assertEquals(2, sections.size)
        assertTrue(sections[0].title.contains("PlayZTV"))
        assertTrue(sections[1].title.contains("Cricify"))
        assertTrue(sections[0].events[0].posterUrl.contains("card.cncverse.dpdns.org"))
    }

    @Test
    fun detects_generic_live_event_catalogs_and_uses_only_event_own_sources() {
        assertTrue(LiveEventsRepository.isLiveEventsCatalog("cnc_PlayZTVLiveEvents_tv", "PlayZTV Live Events"))
        assertTrue(LiveEventsRepository.isLiveEventsCatalog("sports_live_events", "Sports"))
        assertTrue(LiveEventsRepository.isLiveEventsCatalog("custom_1", "Live Events"))
        assertTrue(!LiveEventsRepository.isLiveEventsCatalog("cnc_SportzXHighlights_tv", "Highlights"))

        val eventSrc = app.cnctv.data.model.StreamSource("https://a.org/u/t", "cnc:ev1", "PlayZTVLiveEvents", emptyList())
        val ev = LiveEvent(
            "ev_1", "Cricket", "Test", LiveEventState.LIVE, 0L, "Live",
            "Australia", "AUS", "#1E3A8A", "", "New Zealand", "NZ", "#0F172A", "",
            sources = listOf(eventSrc)
        )
        val playable = LiveEventsRepository.toPlayableChannel(ev)
        assertEquals(1, playable.sources.size)
        assertEquals("cnc:ev1", playable.sources[0].rawCncId)
        assertEquals("PlayZTVLiveEvents", playable.sources[0].provider)
    }
}
