package app.cnctv.data.playlist

import app.cnctv.data.repo.DefaultHttpStreamFetcher
import app.cnctv.data.repo.HttpStreamFetcher
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Downloads and parses user-entered M3U / M3U8 playlists (up to 10 playlists, max 20,000 channels each)
 * in parallel via streaming [ZeeRepository.parseM3u] with `raw = true` and `|Header=Value&...` suffix stripping.
 */
class CustomPlaylistRepository(
    private val fetcher: HttpStreamFetcher = DefaultHttpStreamFetcher()
) {
    fun fetchAll(urls: List<String>, timeoutSeconds: Long = FETCH_TIMEOUT_SECONDS): List<ParsedM3uChannel> {
        val cleaned = urls
            .map { it.trim() }
            .filter {
                it.startsWith("http://", ignoreCase = true) ||
                    it.startsWith("https://", ignoreCase = true)
            }
            .distinctBy { it.lowercase() }
            .take(MAX_PLAYLISTS)

        if (cleaned.isEmpty()) return emptyList()

        val tasks = cleaned.mapIndexed { idx, url ->
            Callable<List<ParsedM3uChannel>> {
                try {
                    fetcher.openStream(url).use { stream ->
                        java.io.BufferedReader(java.io.InputStreamReader(stream, Charsets.UTF_8), 64 * 1024).useLines { lines ->
                            ZeeRepository.parseM3u(
                                lines = lines,
                                provider = "Custom#${idx + 1}",
                                raw = true,
                                maxChannels = MAX_CHANNELS_PER_PLAYLIST
                            )
                        }
                    }
                } catch (_: Throwable) {
                    emptyList()
                }
            }
        }

        val pool = Executors.newFixedThreadPool(tasks.size.coerceAtMost(6))
        val out = ArrayList<ParsedM3uChannel>(1024)
        try {
            val futures = pool.invokeAll(tasks, timeoutSeconds, TimeUnit.SECONDS)
            for (f in futures) {
                if (f.isCancelled) continue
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
        const val MAX_CHANNELS_PER_PLAYLIST = 20_000
        const val FETCH_TIMEOUT_SECONDS = 16L
    }
}
