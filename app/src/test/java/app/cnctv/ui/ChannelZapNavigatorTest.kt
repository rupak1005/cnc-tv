package app.cnctv.ui

import app.cnctv.data.model.Channel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChannelZapNavigatorTest {

    private fun ch(num: Int, name: String) = Channel(
        number = num,
        name = name,
        normalizedName = name.lowercase(),
        category = "Sports",
        languages = listOf("Hindi"),
        isHd = false,
        poster = "",
        sources = emptyList()
    )

    @Test
    fun stepForward_wraps_from_last_channel_to_first() {
        val list = listOf(ch(1, "A"), ch(2, "B"), ch(3, "C"))
        assertEquals("B", ChannelZapNavigator.step(list, current = list[0], delta = +1)?.name)
        assertEquals("A", ChannelZapNavigator.step(list, current = list[2], delta = +1)?.name)
        assertEquals("A", ChannelZapNavigator.step(list, current = null, delta = +1)?.name)
    }

    @Test
    fun stepBackward_wraps_from_first_channel_to_last() {
        val list = listOf(ch(1, "A"), ch(2, "B"), ch(3, "C"))
        assertEquals("C", ChannelZapNavigator.step(list, current = list[0], delta = -1)?.name)
        assertEquals("B", ChannelZapNavigator.step(list, current = list[2], delta = -1)?.name)
        assertNull(ChannelZapNavigator.step(emptyList(), current = null, delta = +1))
    }

    @Test
    fun filteredFallbackPool_excludes_hidden_languages_when_activeList_is_empty() {
        val all = listOf(
            ch(1, "Star Hindi").copy(languages = listOf("Hindi")),
            ch(2, "Sun Tamil").copy(languages = listOf("Tamil"))
        )
        val pool = ChannelZapNavigator.visiblePool(emptyList(), all, excludedLanguages = setOf("Tamil"))
        assertEquals(listOf("Star Hindi"), pool.map { it.name })
    }

    @Test
    fun buildTvGuideKeys_includes_settings_even_when_catalog_is_empty() {
        val keysNoEvents = ChannelZapNavigator.buildTvGuideIds(categories = emptyList(), hasLiveEvents = false)
        assertEquals(listOf("recent", "all", "search", "fav", "hd", "settings"), keysNoEvents)

        val keysWithEvents = ChannelZapNavigator.buildTvGuideIds(categories = emptyList(), hasLiveEvents = true)
        assertEquals(listOf("events", "recent", "all", "search", "fav", "hd", "settings"), keysWithEvents)
    }

    @Test
    fun formatBannerTitle_uses_number_dot_name() {
        assertEquals("612. Disney", ChannelZapNavigator.formatBannerTitle(ch(612, "Disney")))
        assertEquals("AUS vs NZ", ChannelZapNavigator.formatBannerTitle(ch(0, "AUS vs NZ")))
    }

    @Test
    fun findByChannelNumber_matches_exact_number() {
        val all = listOf(ch(10, "Ten"), ch(612, "Disney"))
        assertEquals("Disney", ChannelZapNavigator.findByChannelNumber(all, 612)?.name)
        assertNull(ChannelZapNavigator.findByChannelNumber(all, 999))
    }

    @Test
    fun nearbyChannels_returns_current_plus_three_before_and_after_sorted_by_number() {
        val unsorted = listOf(
            ch(50, "C50"), ch(20, "C20"), ch(80, "C80"), ch(10, "C10"),
            ch(60, "C60"), ch(40, "C40"), ch(90, "C90"), ch(30, "C30"), ch(70, "C70")
        )
        val nearby = ChannelZapNavigator.nearbyChannels(unsorted, current = ch(50, "C50"))
        assertEquals(listOf(20, 30, 40, 50, 60, 70, 80), nearby.map { it.number })
    }

    @Test
    fun nearbyChannels_clamps_near_start_and_end_boundaries() {
        val list = (1..6).map { ch(it * 10, "C${it * 10}") }

        val atStart = ChannelZapNavigator.nearbyChannels(list, current = list.first())
        assertEquals(listOf(10, 20, 30, 40), atStart.map { it.number })

        val second = ChannelZapNavigator.nearbyChannels(list, current = list[1])
        assertEquals(listOf(10, 20, 30, 40, 50), second.map { it.number })

        val atEnd = ChannelZapNavigator.nearbyChannels(list, current = list.last())
        assertEquals(listOf(30, 40, 50, 60), atEnd.map { it.number })
    }

    @Test
    fun nearbyChannels_handles_small_and_single_channel_lists() {
        val single = listOf(ch(101, "Only"))
        assertEquals(listOf(101), ChannelZapNavigator.nearbyChannels(single, single.first()).map { it.number })

        val three = listOf(ch(30, "C30"), ch(10, "C10"), ch(20, "C20"))
        assertEquals(listOf(10, 20, 30), ChannelZapNavigator.nearbyChannels(three, ch(20, "C20")).map { it.number })
    }

    @Test
    fun nearbyChannels_excludes_hidden_languages_and_picks_next_visible() {
        val list = listOf(
            ch(10, "H10").copy(languages = listOf("Hindi")),
            ch(20, "T20").copy(languages = listOf("Tamil")),
            ch(30, "H30").copy(languages = listOf("Hindi")),
            ch(40, "H40").copy(languages = listOf("Hindi")),
            ch(50, "E50").copy(languages = listOf("English")),
            ch(60, "T60").copy(languages = listOf("Tamil")),
            ch(70, "H70").copy(languages = listOf("Hindi")),
            ch(80, "H80").copy(languages = listOf("Hindi")),
            ch(90, "H90").copy(languages = listOf("Hindi"))
        )
        val nearby = ChannelZapNavigator.nearbyChannels(
            channels = list,
            current = list.first { it.number == 50 },
            excludedLanguages = setOf("Tamil")
        )
        assertEquals(listOf(10, 30, 40, 50, 70, 80, 90), nearby.map { it.number })
    }

    @Test
    fun nearbyChannels_keeps_multi_language_channel_when_at_least_one_language_visible() {
        val list = listOf(
            ch(10, "A").copy(languages = listOf("Hindi")),
            ch(20, "B").copy(languages = listOf("Tamil", "Hindi")),
            ch(30, "C").copy(languages = listOf("Tamil"))
        )
        val nearby = ChannelZapNavigator.nearbyChannels(
            channels = list,
            current = list.first { it.number == 10 },
            excludedLanguages = setOf("Tamil")
        )
        assertEquals(listOf(10, 20), nearby.map { it.number })
    }

    @Test
    fun nearbyChannels_does_not_leak_excluded_current_channel() {
        val list = listOf(
            ch(10, "H10").copy(languages = listOf("Hindi")),
            ch(20, "H20").copy(languages = listOf("Hindi")),
            ch(30, "H30").copy(languages = listOf("Hindi")),
            ch(40, "T40").copy(languages = listOf("Tamil")),
            ch(50, "H50").copy(languages = listOf("Hindi")),
            ch(60, "H60").copy(languages = listOf("Hindi"))
        )
        val excludedCurrent = list.first { it.number == 40 }
        val nearby = ChannelZapNavigator.nearbyChannels(
            channels = list,
            current = excludedCurrent,
            excludedLanguages = setOf("Tamil")
        )
        assertEquals(listOf(10, 20, 30, 50, 60), nearby.map { it.number })
    }

    @Test
    fun nearbyChannels_returns_empty_for_null_empty_or_non_positive_channel_number() {
        val list = listOf(ch(10, "H10"), ch(20, "H20"))
        assertEquals(emptyList<Channel>(), ChannelZapNavigator.nearbyChannels(emptyList(), ch(10, "H10")))
        assertEquals(emptyList<Channel>(), ChannelZapNavigator.nearbyChannels(list, null))
        assertEquals(emptyList<Channel>(), ChannelZapNavigator.nearbyChannels(list, ch(0, "Live Event")))
        assertEquals(emptyList<Channel>(), ChannelZapNavigator.nearbyChannels(list, ch(-1, "Invalid")))
        assertEquals(emptyList<Channel>(), ChannelZapNavigator.nearbyChannels(list, ch(10, "H10"), excludedLanguages = setOf("Hindi")))
        assertEquals(emptyList<Channel>(), ChannelZapNavigator.nearbyChannels(list, ch(10, "H10"), radius = -1))
    }

    @Test
    fun nearbyChannels_ignores_non_positive_event_entries_and_breaks_number_ties_deterministically() {
        val list = listOf(
            ch(0, "AUS vs NZ"),
            ch(20, "Beta"),
            ch(20, "Alpha"),
            ch(10, "Ten"),
            ch(30, "Thirty")
        )
        val nearby = ChannelZapNavigator.nearbyChannels(list, ch(20, "Beta"))
        assertEquals(listOf("Ten", "Alpha", "Beta", "Thirty"), nearby.map { it.name })
    }

    @Test
    fun maxDigitsForChannels_scales_dynamically_beyond_10000() {
        assertEquals(4, ChannelZapNavigator.maxDigitsForChannels(emptyList()))
        assertEquals(4, ChannelZapNavigator.maxDigitsForChannels(listOf(ch(500, "A"))))
        assertEquals(5, ChannelZapNavigator.maxDigitsForChannels(listOf(ch(15927, "Star Gold"))))
        assertEquals(6, ChannelZapNavigator.maxDigitsForChannels(listOf(ch(120000, "Global"))))
        assertEquals(
            "2 channels · 1–15927",
            ChannelZapNavigator.channelRangeSummary(listOf(ch(0, "Event"), ch(100, "A"), ch(15927, "B")))
        )
    }

    @Test
    fun orderedNearbyPool_filters_non_positive_and_excluded_languages_and_sorts_deterministically() {
        val list = listOf(
            ch(0, "Live Event"),
            ch(30, "Zeta").copy(languages = listOf("Hindi")),
            ch(10, "Tamil Only").copy(languages = listOf("Tamil")),
            ch(20, "Beta").copy(languages = listOf("Hindi")),
            ch(20, "Alpha").copy(languages = listOf("English")),
            ch(15, "Dual").copy(languages = listOf("Tamil", "Hindi"))
        )
        val pool = ChannelZapNavigator.orderedNearbyPool(list, excludedLanguages = setOf("Tamil"))
        assertEquals(listOf("Dual", "Alpha", "Beta", "Zeta"), pool.map { it.name })
    }

    @Test
    fun circularIndex_wraps_negative_and_overflow_positions() {
        assertEquals(0, ChannelZapNavigator.circularIndex(0, 0))
        assertEquals(0, ChannelZapNavigator.circularIndex(0, 5))
        assertEquals(4, ChannelZapNavigator.circularIndex(-1, 5))
        assertEquals(0, ChannelZapNavigator.circularIndex(-5, 5))
        assertEquals(3, ChannelZapNavigator.circularIndex(-2, 5))
        assertEquals(2, ChannelZapNavigator.circularIndex(7, 5))
    }

    @Test
    fun centerAnchorPosition_allows_infinite_back_and_front_scrolling_centered_on_current() {
        val size = 10
        val anchor = ChannelZapNavigator.centerAnchorPosition(size, targetIndex = 3)
        assertEquals(3, ChannelZapNavigator.circularIndex(anchor, size))
        // Walking 12 channels backward wraps cleanly past channel 0 to channel 1.
        assertEquals(1, ChannelZapNavigator.circularIndex(anchor - 12, size))
        // Walking 12 channels forward wraps cleanly past channel 9 to channel 5.
        assertEquals(5, ChannelZapNavigator.circularIndex(anchor + 12, size))
        val total = ChannelZapNavigator.infiniteItemCount(size)
        assertEquals(size * ChannelZapNavigator.INFINITE_LOOPS, total)
        assertEquals(true, anchor > size * 100 && (total - anchor) > size * 100)

        // Single-channel and empty pools do not repeat unnecessarily.
        assertEquals(0, ChannelZapNavigator.centerAnchorPosition(1, 0))
        assertEquals(1, ChannelZapNavigator.infiniteItemCount(1))
        assertEquals(0, ChannelZapNavigator.infiniteItemCount(0))
    }

    @Test
    fun nearestIndexForChannel_matches_exact_or_falls_back_to_nearest_number() {
        val pool = listOf(ch(10, "A"), ch(20, "B"), ch(40, "D"))
        assertEquals(1, ChannelZapNavigator.nearestIndexForChannel(pool, ch(20, "B")))
        assertEquals(2, ChannelZapNavigator.nearestIndexForChannel(pool, ch(30, "C")))
        assertEquals(2, ChannelZapNavigator.nearestIndexForChannel(pool, ch(99, "Z")))
        assertEquals(0, ChannelZapNavigator.nearestIndexForChannel(pool, null))
        assertEquals(0, ChannelZapNavigator.nearestIndexForChannel(emptyList(), ch(10, "A")))
    }

    @Test
    fun nearbyPoolForSection_uses_selected_section_and_respects_excluded_languages() {
        val movies = listOf(
            ch(205, "Star Gold").copy(category = "Movies", languages = listOf("Hindi")),
            ch(201, "Zee Cinema").copy(category = "Movies", languages = listOf("Hindi")),
            ch(203, "KTV Tamil").copy(category = "Movies", languages = listOf("Tamil"))
        )
        val sports = listOf(
            ch(101, "Star Sports").copy(category = "Sports", languages = listOf("Hindi"))
        )
        val all = movies + sports

        val result = ChannelZapNavigator.nearbyPoolForSection(
            activeList = movies,
            allChannels = all,
            excludedLanguages = setOf("Tamil"),
            isAllFilter = false
        )
        assertEquals(true, result.usedSection)
        assertEquals(listOf("Zee Cinema", "Star Gold"), result.channels.map { it.name })
    }

    @Test
    fun nearbyPoolForSection_falls_back_to_all_when_all_filter_or_empty_section() {
        val movies = listOf(
            ch(201, "KTV Tamil").copy(category = "Movies", languages = listOf("Tamil"))
        )
        val sports = listOf(
            ch(101, "Star Sports").copy(category = "Sports", languages = listOf("Hindi"))
        )
        val all = movies + sports

        // Explicit All filter uses all visible channels
        val allResult = ChannelZapNavigator.nearbyPoolForSection(
            activeList = movies,
            allChannels = all,
            excludedLanguages = emptySet(),
            isAllFilter = true
        )
        assertEquals(false, allResult.usedSection)
        assertEquals(listOf("Star Sports", "KTV Tamil"), allResult.channels.map { it.name })

        // Empty section after language exclusion falls back to all visible channels
        val excludedResult = ChannelZapNavigator.nearbyPoolForSection(
            activeList = movies,
            allChannels = all,
            excludedLanguages = setOf("Tamil"),
            isAllFilter = false
        )
        assertEquals(false, excludedResult.usedSection)
        assertEquals(listOf("Star Sports"), excludedResult.channels.map { it.name })

        // Empty activeList falls back to all visible channels
        val emptyResult = ChannelZapNavigator.nearbyPoolForSection(
            activeList = emptyList(),
            allChannels = all,
            excludedLanguages = emptySet(),
            isAllFilter = false
        )
        assertEquals(false, emptyResult.usedSection)
        assertEquals(listOf("Star Sports", "KTV Tamil"), emptyResult.channels.map { it.name })
    }
}
