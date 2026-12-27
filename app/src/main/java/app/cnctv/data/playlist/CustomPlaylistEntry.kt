package app.cnctv.data.playlist

import java.net.URI

data class CustomPlaylistEntry(
    val name: String,
    val url: String
)

sealed class CustomPlaylistValidation {
    data class Valid(val entry: CustomPlaylistEntry) : CustomPlaylistValidation()
    data class Invalid(val message: String) : CustomPlaylistValidation()
}

object CustomPlaylistValidator {
    const val MAX_PLAYLISTS = 10
    const val MAX_REACHED_MESSAGE = "Maximum 10 playlists reached"

    fun validate(
        rawName: String,
        rawUrl: String,
        existing: List<CustomPlaylistEntry>,
        editingIndex: Int? = null
    ): CustomPlaylistValidation {
        val url = rawUrl.trim()
        if (url.isEmpty()) {
            return CustomPlaylistValidation.Invalid("Please enter a playlist URL")
        }
        if (!isValidHttpUrl(url)) {
            return CustomPlaylistValidation.Invalid("URL must start with http:// or https://")
        }
        if (editingIndex == null && existing.size >= MAX_PLAYLISTS) {
            return CustomPlaylistValidation.Invalid(MAX_REACHED_MESSAGE)
        }
        val isDuplicate = existing.withIndex().any { (idx, entry) ->
            idx != editingIndex && entry.url.trim().equals(url, ignoreCase = true)
        }
        if (isDuplicate) {
            return CustomPlaylistValidation.Invalid("This playlist URL is already saved")
        }
        val fallbackNum = (editingIndex ?: existing.size) + 1
        val finalName = rawName.trim().ifBlank { defaultNameForUrl(url, fallbackNum) }
        return CustomPlaylistValidation.Valid(CustomPlaylistEntry(name = finalName, url = url))
    }

    fun isValidHttpUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return false
        }
        if (trimmed.any { it.isWhitespace() }) return false
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase()
            (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    fun defaultNameForUrl(url: String, fallbackNumber: Int): String {
        return try {
            val uri = URI(url.trim())
            val host = uri.host?.removePrefix("www.")?.takeIf { it.isNotBlank() }
            host ?: "Playlist $fallbackNumber"
        } catch (_: Exception) {
            "Playlist $fallbackNumber"
        }
    }

    fun normalizeList(entries: List<CustomPlaylistEntry>): List<CustomPlaylistEntry> {
        val seenUrls = HashSet<String>()
        val result = ArrayList<CustomPlaylistEntry>()
        for (entry in entries) {
            val cleanUrl = entry.url.trim()
            if (!isValidHttpUrl(cleanUrl)) continue
            if (!seenUrls.add(cleanUrl.lowercase())) continue
            val cleanName = entry.name.trim().ifBlank { defaultNameForUrl(cleanUrl, result.size + 1) }
            result.add(CustomPlaylistEntry(name = cleanName, url = cleanUrl))
            if (result.size >= MAX_PLAYLISTS) break
        }
        return result
    }

    fun migrateLegacyUrls(urls: List<String>): List<CustomPlaylistEntry> =
        normalizeList(
            urls.mapIndexed { idx, url ->
                CustomPlaylistEntry(
                    name = defaultNameForUrl(url, idx + 1),
                    url = url
                )
            }
        )
}
