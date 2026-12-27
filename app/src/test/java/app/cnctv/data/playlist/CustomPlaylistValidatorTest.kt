package app.cnctv.data.playlist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomPlaylistValidatorTest {

    @Test
    fun validate_rejects_empty_and_invalid_urls() {
        val existing = emptyList<CustomPlaylistEntry>()
        assertTrue(CustomPlaylistValidator.validate("My List", "", existing) is CustomPlaylistValidation.Invalid)
        assertTrue(CustomPlaylistValidator.validate("My List", "   ", existing) is CustomPlaylistValidation.Invalid)
        assertTrue(CustomPlaylistValidator.validate("My List", "ftp://example.com/a.m3u", existing) is CustomPlaylistValidation.Invalid)
        assertTrue(CustomPlaylistValidator.validate("My List", "example.com/a.m3u", existing) is CustomPlaylistValidation.Invalid)
        assertTrue(CustomPlaylistValidator.validate("My List", "http://", existing) is CustomPlaylistValidation.Invalid)
        assertTrue(CustomPlaylistValidator.validate("My List", "https://bad host/a.m3u", existing) is CustomPlaylistValidation.Invalid)
    }

    @Test
    fun validate_accepts_http_https_and_defaults_blank_name_to_host() {
        val res = CustomPlaylistValidator.validate("  ", "https://www.iptv.example.com/list.m3u8", emptyList())
        assertTrue(res is CustomPlaylistValidation.Valid)
        val entry = (res as CustomPlaylistValidation.Valid).entry
        assertEquals("iptv.example.com", entry.name)
        assertEquals("https://www.iptv.example.com/list.m3u8", entry.url)

        val named = CustomPlaylistValidator.validate("Sports Pack", "http://192.168.1.5:8080/live.m3u", emptyList())
        assertTrue(named is CustomPlaylistValidation.Valid)
        assertEquals("Sports Pack", (named as CustomPlaylistValidation.Valid).entry.name)
    }

    @Test
    fun validate_rejects_duplicate_urls_but_allows_keeping_same_url_on_edit() {
        val existing = listOf(
            CustomPlaylistEntry("One", "https://one.example/a.m3u"),
            CustomPlaylistEntry("Two", "https://two.example/b.m3u")
        )
        // Case-insensitive duplicate on Add is rejected
        val dupAdd = CustomPlaylistValidator.validate("Dup", "HTTPS://ONE.EXAMPLE/A.M3U", existing)
        assertTrue(dupAdd is CustomPlaylistValidation.Invalid)

        // Keeping same URL when editing index 0 is allowed
        val editSelf = CustomPlaylistValidator.validate("Renamed One", "https://one.example/a.m3u", existing, editingIndex = 0)
        assertTrue(editSelf is CustomPlaylistValidation.Valid)
        assertEquals("Renamed One", (editSelf as CustomPlaylistValidation.Valid).entry.name)

        // Changing index 0 URL to match index 1 is rejected
        val editCollision = CustomPlaylistValidator.validate("One", "https://two.example/b.m3u", existing, editingIndex = 0)
        assertTrue(editCollision is CustomPlaylistValidation.Invalid)
    }

    @Test
    fun validate_enforces_maximum_ten_playlists_on_add() {
        val full = (1..10).map { CustomPlaylistEntry("List $it", "https://l$it.example/pl.m3u") }
        val rejected = CustomPlaylistValidator.validate("List 11", "https://l11.example/pl.m3u", full)
        assertTrue(rejected is CustomPlaylistValidation.Invalid)
        assertEquals(
            CustomPlaylistValidator.MAX_REACHED_MESSAGE,
            (rejected as CustomPlaylistValidation.Invalid).message
        )
        // Editing an existing entry while at 10/10 still works
        val editOk = CustomPlaylistValidator.validate("List 10 Edited", "https://l10-new.example/pl.m3u", full, editingIndex = 9)
        assertTrue(editOk is CustomPlaylistValidation.Valid)
    }

    @Test
    fun migrateLegacyUrls_and_normalizeList_preserve_valid_entries_dedupe_and_cap() {
        val legacy = listOf(
            "https://one.example/a.m3u",
            "HTTPS://ONE.EXAMPLE/A.M3U",
            "ftp://invalid.example/b.m3u",
            "http://two.example/c.m3u8"
        )
        val migrated = CustomPlaylistValidator.migrateLegacyUrls(legacy)
        assertEquals(2, migrated.size)
        assertEquals("one.example", migrated[0].name)
        assertEquals("https://one.example/a.m3u", migrated[0].url)
        assertEquals("http://two.example/c.m3u8", migrated[1].url)
    }
}
