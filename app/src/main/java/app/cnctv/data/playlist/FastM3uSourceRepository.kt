package app.cnctv.data.playlist

import app.cnctv.data.repo.DefaultHttpStreamFetcher
import app.cnctv.data.repo.HttpStreamFetcher

/**
 * Shared fetcher/parser for public FAST M3U playlists (Xiaomi TV+, TCL Channel)
 * with automatic URL macro replacement via [FastUrlMacroReplacer].
 */
class FastM3uSourceRepository(
    private val fetcher: HttpStreamFetcher = DefaultHttpStreamFetcher()
) {
    fun fetchM3u(
        url: String,
        provider: String,
        maxChannels: Int = 2_000,
        regionFilter: String = "all"
    ): List<ParsedM3uChannel> {
        val text = try {
            fetcher.openStream(url).use { it.bufferedReader(Charsets.UTF_8).readText() }
        } catch (_: Throwable) {
            return emptyList()
        }
        val parsed = ZeeRepository.parseM3u(
            text = text,
            provider = provider,
            raw = true,
            maxChannels = maxChannels,
            applyMacros = true
        )
        val reg = regionFilter.trim().lowercase()
        if (reg.isEmpty() || reg == "all") return parsed
        val tokens = when (reg) {
            "gb" -> listOf("(gb)", "(uk)")
            "us" -> listOf("(us)", "usa")
            "eu" -> listOf("(eu)", "europe")
            "in" -> listOf("(in)", "india")
            else -> listOf("($reg)")
        }
        val filtered = parsed.filter { ch ->
            val lowerName = ch.name.lowercase()
            val lowerGroup = ch.group.lowercase()
            tokens.any { t -> lowerName.contains(t) || lowerGroup.contains(t) }
        }
        return if (filtered.isNotEmpty()) filtered else parsed
    }
}
