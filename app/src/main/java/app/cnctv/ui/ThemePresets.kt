package app.cnctv.ui

import kotlin.math.pow

data class ThemePreset(
    val id: String,
    val name: String,
    val tagline: String,
    val accentHex: String,
    val liquidGlass: Boolean,
    val opacityPercent: Int,
    val blurRadius: Int,
    val surfacePreviewHex: String,
    val rimPreviewHex: String
)

data class ThemeDraft(
    val accentHex: String,
    val liquidGlass: Boolean,
    val opacityPercent: Int,
    val blurRadius: Int
) {
    fun normalized(): ThemeDraft = copy(
        accentHex = ThemePresets.normalizeHex(accentHex) ?: "#0A84FF",
        opacityPercent = opacityPercent.coerceIn(0, 100),
        blurRadius = blurRadius.coerceIn(0, 32)
    )
}

object ThemePresets {

    val PRESETS: List<ThemePreset> = listOf(
        ThemePreset(
            id = "obsidian_glass",
            name = "Obsidian Glass",
            tagline = "Deep sapphire translucency · Ocean Blue",
            accentHex = "#0A84FF",
            liquidGlass = true,
            opacityPercent = 85,
            blurRadius = 18,
            surfacePreviewHex = "#101B2E",
            rimPreviewHex = "#6EA8FE"
        ),
        ThemePreset(
            id = "cinema_noir",
            name = "Cinema Noir",
            tagline = "Matte theater black · Broadcast Crimson",
            accentHex = "#E53935",
            liquidGlass = false,
            opacityPercent = 92,
            blurRadius = 0,
            surfacePreviewHex = "#0C0E12",
            rimPreviewHex = "#424856"
        ),
        ThemePreset(
            id = "swiss_editorial",
            name = "Swiss Editorial",
            tagline = "High-contrast monochrome · Pure White",
            accentHex = "#F1F5F9",
            liquidGlass = true,
            opacityPercent = 88,
            blurRadius = 8,
            surfacePreviewHex = "#16191F",
            rimPreviewHex = "#CBD5E1"
        ),
        ThemePreset(
            id = "emerald_studio",
            name = "Emerald Studio",
            tagline = "Calm broadcast dark glass · Emerald",
            accentHex = "#10B981",
            liquidGlass = true,
            opacityPercent = 80,
            blurRadius = 18,
            surfacePreviewHex = "#0C1E1A",
            rimPreviewHex = "#34D399"
        ),
        ThemePreset(
            id = "amber_lounge",
            name = "Amber Lounge",
            tagline = "Warm late-night focus · Amber Gold",
            accentHex = "#F59E0B",
            liquidGlass = true,
            opacityPercent = 86,
            blurRadius = 18,
            surfacePreviewHex = "#1E170D",
            rimPreviewHex = "#FBBF24"
        ),
        ThemePreset(
            id = "nordic_teal",
            name = "Nordic Teal",
            tagline = "Airy Scandinavian frost · Teal",
            accentHex = "#14B8A6",
            liquidGlass = true,
            opacityPercent = 78,
            blurRadius = 18,
            surfacePreviewHex = "#0D1E22",
            rimPreviewHex = "#5EEAD4"
        ),
        ThemePreset(
            id = "velvet_dusk",
            name = "Velvet Dusk",
            tagline = "Muted midnight glass · Soft Violet",
            accentHex = "#8B5CF6",
            liquidGlass = true,
            opacityPercent = 82,
            blurRadius = 18,
            surfacePreviewHex = "#18132B",
            rimPreviewHex = "#A78BFA"
        ),
        ThemePreset(
            id = "coral_pulse",
            name = "Coral Pulse",
            tagline = "Crisp live-sports energy · Coral Pink",
            accentHex = "#FF375F",
            liquidGlass = true,
            opacityPercent = 80,
            blurRadius = 18,
            surfacePreviewHex = "#211119",
            rimPreviewHex = "#FB7185"
        )
    )

    val OPACITY_STEPS: List<Int> = listOf(20, 40, 60, 75, 85, 95, 100)
    val BLUR_STEPS: List<Int> = listOf(0, 8, 18, 32)

    fun normalizeHex(raw: String): String? {
        val cleaned = raw.trim().removePrefix("#").uppercase()
        val expanded = when (cleaned.length) {
            3 -> buildString(6) { cleaned.forEach { append(it); append(it) } }
            6 -> cleaned
            else -> return null
        }
        if (!expanded.all { it in '0'..'9' || it in 'A'..'F' }) return null
        return "#$expanded"
    }

    fun isValidHex(raw: String): Boolean = normalizeHex(raw) != null

    fun matchingPresetId(draft: ThemeDraft): String? {
        val n = draft.normalized()
        return PRESETS.firstOrNull { preset ->
            preset.accentHex.equals(n.accentHex, ignoreCase = true) &&
                preset.liquidGlass == n.liquidGlass &&
                preset.opacityPercent == n.opacityPercent &&
                preset.blurRadius == n.blurRadius
        }?.id
    }

    fun matchingPreset(draft: ThemeDraft): ThemePreset? {
        val id = matchingPresetId(draft) ?: return null
        return PRESETS.firstOrNull { it.id == id }
    }

    fun draftFromPreset(preset: ThemePreset): ThemeDraft = ThemeDraft(
        accentHex = preset.accentHex,
        liquidGlass = preset.liquidGlass,
        opacityPercent = preset.opacityPercent,
        blurRadius = preset.blurRadius
    )

    fun blurLabel(radius: Int): String = when (radius) {
        8 -> "Low"
        18 -> "Med"
        32 -> "High"
        else -> "Off"
    }

    fun hexToRgb(hex: String): Triple<Int, Int, Int>? {
        val norm = normalizeHex(hex) ?: return null
        val value = norm.substring(1).toIntOrNull(16) ?: return null
        return Triple((value shr 16) and 0xFF, (value shr 8) and 0xFF, value and 0xFF)
    }

    fun relativeLuminance(hex: String): Double {
        val (r, g, b) = hexToRgb(hex) ?: return 0.0
        fun channel(c: Int): Double {
            val s = c / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
    }

    fun contrastRatio(fgHex: String, bgHex: String): Double {
        val l1 = relativeLuminance(fgHex)
        val l2 = relativeLuminance(bgHex)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    fun recommendedOnAccentHex(accentHex: String): String {
        val onLight = contrastRatio("#0B0E13", accentHex)
        val onDark = contrastRatio("#FFFFFF", accentHex)
        return if (onLight >= onDark) "#0B0E13" else "#FFFFFF"
    }

    fun contrastBadgeLabel(accentHex: String): String {
        val fg = recommendedOnAccentHex(accentHex)
        val ratio = contrastRatio(fg, accentHex)
        val grade = when {
            ratio >= 7.0 -> "AAA"
            ratio >= 4.5 -> "AA"
            else -> "AA Large"
        }
        return String.format("%.1f:1 · %s", ratio, grade)
    }
}
