package app.cnctv.data.playlist

import app.cnctv.data.repo.DefaultHttpStreamFetcher
import app.cnctv.data.repo.HttpStreamFetcher
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Downloads and parses user-entered M3U / M3U8 playlists (up to 10 playlists, max 2,500 channels each)
 * in parallel via [ZeeRepository.parseM3u] with `raw = true` and `|Header=Value&...` suffix stripping.
 */
class CustomPlaylistRepository(
    private val fetcher: HttpStreamFetcher = DefaultHttpStreamFetcher()
) {
    fun fetchAll(urls: List<String>): List<ParsedM3uChannel> {
        val cleaned = urls
            .map { it.trim() }
            .filter {
                it.startsWith("http://", ignoreCase = true) ||
                    it.startsWith("https://", ignoreCase = true)
            }
            .distinct()
            .take(MAX_PLAYLISTS)

        if (cleaned.isEmpty()) return emptyList()

        val tasks = cleaned.mapIndexed { idx, url ->
            Callable<List<ParsedM3uChannel>> {
                try {
                    val text = fetcher.openStream(url).use { it.bufferedReader(Charsets.UTF_8).readText() }
                    ZeeRepository.parseM3u(
                        text = text,
                        provider = "Custom#${idx + 1}",
                        raw = true,
                        maxChannels = MAX_CHANNELS_PER_PLAYLIST
                    )
                } catch (_: Throwable) {
                    emptyList()
                }
            }
        }

        val pool = Executors.newFixedThreadPool(tasks.size.coerceAtMost(4))
        val out = ArrayList<ParsedM3uChannel>()
        try {
            val futures = pool.invokeAll(tasks)
            for (f in futures) {
                try {
                    out.addAll(f.get())
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        } finally {
            pool.shutdownNow()
        }
        return out
    }

    companion object {
        const val MAX_PLAYLISTS = 10
        const val MAX_CHANNELS_PER_PLAYLIST = 2_500
    }
}
