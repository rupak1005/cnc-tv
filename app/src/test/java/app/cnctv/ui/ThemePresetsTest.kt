package app.cnctv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemePresetsTest {

    @Test
    fun normalizeHex_accepts_3_and_6_digit_hex_and_rejects_invalid() {
        assertEquals("#0A84FF", ThemePresets.normalizeHex("#0a84ff"))
        assertEquals("#0A84FF", ThemePresets.normalizeHex("0a84ff"))
        assertEquals("#FFFFFF", ThemePresets.normalizeHex("#fff"))
        assertEquals("#112233", ThemePresets.normalizeHex("123"))
        assertNull(ThemePresets.normalizeHex("#12345"))
        assertNull(ThemePresets.normalizeHex("not-a-color"))
        assertNull(ThemePresets.normalizeHex(""))
    }

    @Test
    fun presets_have_unique_ids_valid_hex_and_matching_roundtrip() {
        val ids = ThemePresets.PRESETS.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        ThemePresets.PRESETS.forEach { preset ->
            assertTrue("Invalid accent ${preset.accentHex}", ThemePresets.isValidHex(preset.accentHex))
            assertTrue("Invalid surface ${preset.surfacePreviewHex}", ThemePresets.isValidHex(preset.surfacePreviewHex))
            val draft = ThemePresets.draftFromPreset(preset)
            assertEquals(preset.id, ThemePresets.matchingPresetId(draft))
            assertNotNull(ThemePresets.matchingPreset(draft))
        }
    }

    @Test
    fun matchingPresetId_returns_null_when_user_customizes_any_property() {
        val base = ThemePresets.draftFromPreset(ThemePresets.PRESETS.first())
        assertNull(ThemePresets.matchingPresetId(base.copy(opacityPercent = 40)))
        assertNull(ThemePresets.matchingPresetId(base.copy(accentHex = "#123456")))
        assertNull(ThemePresets.matchingPresetId(base.copy(liquidGlass = false)))
    }

    @Test
    fun recommendedOnAccentHex_picks_high_contrast_foreground() {
        assertEquals("#0B0E13", ThemePresets.recommendedOnAccentHex("#F1F5F9"))
        assertEquals("#0B0E13", ThemePresets.recommendedOnAccentHex("#F59E0B"))
        assertEquals("#FFFFFF", ThemePresets.recommendedOnAccentHex("#0B0E13"))
        assertTrue(ThemePresets.contrastRatio("#0B0E13", "#F1F5F9") >= 14.0)
        assertTrue(ThemePresets.contrastRatio("#FFFFFF", "#0B0E13") >= 14.0)
    }
}
