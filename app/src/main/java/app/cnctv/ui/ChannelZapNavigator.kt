package app.cnctv.ui

import app.cnctv.data.model.Channel

object ChannelZapNavigator {
    fun step(list: List<Channel>, current: Channel?, delta: Int): Channel? {
        if (list.isEmpty()) return null
        if (current == null) return list.first()
        val idx = list.indexOfFirst { it.normalizedName == current.normalizedName }
        if (idx < 0) return list.first()
        val next = ((idx + delta) % list.size + list.size) % list.size
        return list[next]
    }

    fun visiblePool(
        activeList: List<Channel>,
        allChannels: List<Channel>,
        excludedLanguages: Set<String>
    ): List<Channel> {
        if (activeList.isNotEmpty()) return activeList
        return allChannels.filter { ch -> ch.languages.any { it !in excludedLanguages } }
    }

    fun buildTvGuideIds(categories: List<String>, hasLiveEvents: Boolean = false): List<String> =
        buildList(categories.size + 7) {
            if (hasLiveEvents) add("events")
            add("recent")
            add("all")
            add("search")
            add("fav")
            add("hd")
            for (cat in categories) add("cat:$cat")
            add("settings")
        }

    fun formatBannerTitle(channel: Channel): String =
        if (channel.number > 0) "${channel.number}. ${channel.name}" else channel.name

    fun findByChannelNumber(channels: List<Channel>, number: Int): Channel? =
        channels.firstOrNull { it.number == number }

    /**
     * Computes how many digits the on-screen Number Pad and TV remote digit keys should accept,
     * scaling dynamically with the loaded channel count and highest channel number (min 4, max 7).
     */
    fun maxDigitsForChannels(channels: List<Channel>): Int {
        val highestNumber = channels.maxOfOrNull { it.number } ?: 0
        val maxVal = maxOf(highestNumber, channels.size)
        return maxVal.coerceAtLeast(1).toString().length.coerceIn(4, 7)
    }

    fun channelRangeSummary(channels: List<Channel>): String {
        val numbered = channels.filter { it.number > 0 }
        if (numbered.isEmpty()) return "No channels loaded"
        val maxNum = numbered.maxOf { it.number }
        return "${numbered.size} channels · 1–$maxNum"
    }

    const val INFINITE_LOOPS = 1_000

    data class NearbySectionResult(
        val channels: List<Channel>,
        val usedSection: Boolean
    )

    fun orderedNearbyPool(
        channels: List<Channel>,
        excludedLanguages: Set<String> = emptySet()
    ): List<Channel> {
        if (channels.isEmpty()) return emptyList()
        return channels
            .filter { ch -> ch.number > 0 && ch.languages.any { it !in excludedLanguages } }
            .sortedWith(compareBy<Channel> { it.number }.thenBy { it.name }.thenBy { it.normalizedName })
    }

    /**
     * Resolves the Nearby Channels pool for the currently selected section (e.g. Movies, Sports,
     * Favourites, HD, Search). When the active filter is All or the section has no visible
     * numbered channels, falls back to all visible channels.
     */
    fun nearbyPoolForSection(
        activeList: List<Channel>,
        allChannels: List<Channel>,
        excludedLanguages: Set<String> = emptySet(),
        isAllFilter: Boolean = false
    ): NearbySectionResult {
        if (!isAllFilter && activeList.isNotEmpty()) {
            val sectionPool = orderedNearbyPool(activeList, excludedLanguages)
            if (sectionPool.isNotEmpty()) {
                return NearbySectionResult(channels = sectionPool, usedSection = true)
            }
        }
        return NearbySectionResult(
            channels = orderedNearbyPool(allChannels, excludedLanguages),
            usedSection = false
        )
    }

    fun circularIndex(position: Int, size: Int): Int {
        if (size <= 0) return 0
        return ((position % size) + size) % size
    }

    fun infiniteLoopCount(size: Int): Int {
        if (size <= 1) return 1
        val maxSafe = (Int.MAX_VALUE / 2) / size
        return maxSafe.coerceIn(1, INFINITE_LOOPS)
    }

    fun infiniteItemCount(size: Int): Int {
        if (size <= 1) return size.coerceAtLeast(0)
        return size * infiniteLoopCount(size)
    }

    fun centerAnchorPosition(size: Int, targetIndex: Int): Int {
        if (size <= 1) return 0
        val safeIdx = circularIndex(targetIndex, size)
        val middleBlock = (infiniteLoopCount(size) / 2) * size
        return middleBlock + safeIdx
    }

    fun nearestIndexForChannel(sortedPool: List<Channel>, current: Channel?): Int {
        if (sortedPool.isEmpty() || current == null) return 0
        val exact = sortedPool.indexOfFirst { it.normalizedName == current.normalizedName }
        if (exact >= 0) return exact
        val nextAtOrAfter = sortedPool.indexOfFirst { it.number >= current.number }
        return if (nextAtOrAfter >= 0) nextAtOrAfter else sortedPool.lastIndex
    }

    fun nearbyChannels(
        channels: List<Channel>,
        current: Channel?,
        excludedLanguages: Set<String> = emptySet(),
        radius: Int = 3
    ): List<Channel> {
        if (current == null || current.number <= 0 || channels.isEmpty() || radius < 0) {
            return emptyList()
        }
        val visibleSorted = orderedNearbyPool(channels, excludedLanguages)
        if (visibleSorted.isEmpty()) return emptyList()

        val idx = visibleSorted.indexOfFirst { it.normalizedName == current.normalizedName }
        if (idx >= 0) {
            val start = (idx - radius).coerceAtLeast(0)
            val end = (idx + radius + 1).coerceAtMost(visibleSorted.size)
            return visibleSorted.subList(start, end)
        }

        // Current channel is not in visibleSorted (e.g., excluded by language or removed):
        // return nearest visible channels before and after its channel number without leaking it.
        if (radius == 0) return emptyList()
        val before = visibleSorted.filter { it.number < current.number }.takeLast(radius)
        val after = visibleSorted.filter { it.number >= current.number }.take(radius)
        return before + after
    }
}
