package app.cnctv.ui

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.view.ViewOutlineProvider
import kotlin.math.roundToInt

data class AccentPreset(val name: String, val hex: String)

object AccentStyler {
    val PRESETS = listOf(
        AccentPreset("Ocean Blue", "#0A84FF"),
        AccentPreset("Crimson Red", "#E53935"),
        AccentPreset("Emerald", "#10B981"),
        AccentPreset("Amber Gold", "#F59E0B"),
        AccentPreset("Violet", "#8B5CF6"),
        AccentPreset("Coral Pink", "#FF375F"),
        AccentPreset("Teal", "#14B8A6"),
        AccentPreset("Indigo", "#6366F1"),
        AccentPreset("Sunset Orange", "#FF6B35"),
        AccentPreset("Pure White", "#F1F5F9")
    )

    fun parseColor(hex: String): Int = try {
        Color.parseColor(hex)
    } catch (_: Exception) {
        Color.parseColor("#0A84FF")
    }

    fun isLightColor(color: Int): Boolean {
        val luminance = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0
        return luminance > 0.62
    }

    fun focusedTextColor(accentColor: Int): Int =
        if (isLightColor(accentColor)) Color.parseColor("#0B0E13") else Color.WHITE

    private fun brighten(color: Int, factor: Float): Int {
        val r = (Color.red(color) + ((255 - Color.red(color)) * factor)).toInt().coerceIn(0, 255)
        val g = (Color.green(color) + ((255 - Color.green(color)) * factor)).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) + ((255 - Color.blue(color)) * factor)).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(color), r, g, b)
    }

    private fun darken(color: Int, factor: Float): Int {
        val r = (Color.red(color) * (1f - factor)).toInt().coerceIn(0, 255)
        val g = (Color.green(color) * (1f - factor)).toInt().coerceIn(0, 255)
        val b = (Color.blue(color) * (1f - factor)).toInt().coerceIn(0, 255)
        return Color.argb(Color.alpha(color), r, g, b)
    }

    /**
     * Multi-layer Liquid Glass panel with deep sapphire-obsidian translucent fill,
     * specular top reflection sheen, and crisp luminous hairline border.
     * Falls back to flat translucent dark surface when [liquidGlass] is false.
     */
    fun glassPanelDrawable(
        opacityPercent: Int,
        cornerRadiiPx: FloatArray,
        strokePx: Int,
        liquidGlass: Boolean = true
    ): Drawable {
        val pct = opacityPercent.coerceIn(0, 100) / 100f
        if (!liquidGlass) {
            val alpha = (pct * 255f).toInt().coerceIn(0, 255)
            return GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = cornerRadiiPx
                setColor(Color.argb(alpha, 7, 10, 14))
            }
        }

        // iOS-style Liquid Glass: highly translucent crystalline base, glossy specular top reflection,
        // subtle bottom caustic bounce, and luminous hairline rim stroke.
        val baseTopAlpha = (38 + pct * 92f).toInt().coerceIn(28, 134)
        val baseBotAlpha = (56 + pct * 108f).toInt().coerceIn(42, 162)
        val sheenTopAlpha = (38 + pct * 30f).toInt().coerceIn(34, 72)
        val sheenMidAlpha = (12 + pct * 10f).toInt().coerceIn(10, 26)
        val causticAlpha = (16 + pct * 16f).toInt().coerceIn(14, 34)
        val borderAlpha = (68 + pct * 38f).toInt().coerceIn(64, 118)

        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(baseTopAlpha, 26, 42, 68),
                Color.argb(baseBotAlpha, 10, 18, 34)
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = cornerRadiiPx
        }

        val specular = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(sheenTopAlpha, 255, 255, 255),
                Color.argb(sheenMidAlpha, 224, 240, 255),
                Color.argb(0, 255, 255, 255),
                Color.argb(causticAlpha, 182, 224, 255)
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = cornerRadiiPx
            setStroke(strokePx.coerceAtLeast(1), Color.argb(borderAlpha, 255, 255, 255))
        }

        return LayerDrawable(arrayOf(base, specular))
    }

    fun uniformRadii(radiusPx: Float): FloatArray = FloatArray(8) { radiusPx }

    fun topRadii(radiusPx: Float): FloatArray =
        floatArrayOf(radiusPx, radiusPx, radiusPx, radiusPx, 0f, 0f, 0f, 0f)

    fun glassBackdropDrawable(opacityPercent: Int, liquidGlass: Boolean = true): Drawable {
        val pct = opacityPercent.coerceIn(0, 100) / 100f
        if (!liquidGlass) {
            val alpha = (pct * 240f).toInt().coerceIn(0, 240)
            return GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.argb(alpha, 7, 10, 14))
            }
        }
        val topAlpha = (74 + pct * 96f).toInt().coerceIn(68, 176)
        val botAlpha = (98 + pct * 104f).toInt().coerceIn(88, 204)
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                Color.argb(topAlpha, 22, 38, 66),
                Color.argb(botAlpha, 8, 14, 28),
                Color.argb(topAlpha, 16, 30, 56)
            )
        )
    }

    fun glassCardDrawable(radiusPx: Float, strokePx: Int, liquidGlass: Boolean = true): Drawable {
        if (!liquidGlass) {
            return GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setColor(Color.parseColor("#1AFFFFFF"))
            }
        }
        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#3DFFFFFF"), Color.parseColor("#14DCEEFF"))
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
        }
        val rim = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#47FFFFFF"), Color.parseColor("#0AFFFFFF"), Color.parseColor("#1AB8DCFF"))
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setStroke(strokePx.coerceAtLeast(1), Color.parseColor("#6EFFFFFF"))
        }
        return LayerDrawable(arrayOf(base, rim))
    }

    private val textColorCache = HashMap<Long, ColorStateList>()
    private val pillStateCache = HashMap<String, Drawable.ConstantState>()

    fun clearCaches() {
        textColorCache.clear()
        pillStateCache.clear()
    }

    fun pillBackground(
        accentColor: Int,
        radiusPx: Float,
        normalColor: Int = Color.TRANSPARENT,
        liquidGlass: Boolean = true
    ): StateListDrawable {
        val cacheKey = "$accentColor|${radiusPx.toInt()}|$normalColor|$liquidGlass"
        pillStateCache[cacheKey]?.newDrawable()?.mutate()?.let { cached ->
            if (cached is StateListDrawable) return cached
        }
        val focused: Drawable = if (liquidGlass) {
            val base = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(brighten(accentColor, 0.22f), darken(accentColor, 0.08f))
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
            }
            val rim = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#38FFFFFF"), Color.TRANSPARENT)
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setStroke(2, Color.parseColor("#B8FFFFFF"))
            }
            LayerDrawable(arrayOf(base, rim))
        } else {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setColor(accentColor)
            }
        }

        val selected = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(Color.argb(64, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
            if (liquidGlass) {
                setStroke(
                    2,
                    Color.argb(128, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
                )
            }
        }

        val normal: Drawable = if (liquidGlass && normalColor != Color.TRANSPARENT) {
            val base = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.argb((Color.alpha(normalColor) * 1.25f).toInt().coerceAtMost(96), 255, 255, 255),
                    Color.argb((Color.alpha(normalColor) * 0.72f).toInt().coerceAtLeast(16), 255, 255, 255)
                )
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
            }
            val rim = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setColor(Color.TRANSPARENT)
                setStroke(1, Color.parseColor("#33FFFFFF"))
            }
            LayerDrawable(arrayOf(base, rim))
        } else {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setColor(normalColor)
            }
        }

        val built = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_selected), selected)
            addState(intArrayOf(), normal)
        }
        built.constantState?.let {
            if (pillStateCache.size > 64) pillStateCache.clear()
            pillStateCache[cacheKey] = it
        }
        return built
    }

    fun squareButtonBackground(
        accentColor: Int,
        radiusPx: Float,
        strokePx: Int = 2,
        normalColor: Int = Color.parseColor("#24FFFFFF"),
        normalStrokeColor: Int = Color.parseColor("#47FFFFFF"),
        liquidGlass: Boolean = true
    ): StateListDrawable {
        val cacheKey = "sq|$accentColor|${radiusPx.toInt()}|$strokePx|$normalColor|$normalStrokeColor|$liquidGlass"
        pillStateCache[cacheKey]?.newDrawable()?.mutate()?.let { cached ->
            if (cached is StateListDrawable) return cached
        }
        val focused: Drawable = if (liquidGlass) {
            val base = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(brighten(accentColor, 0.24f), darken(accentColor, 0.08f))
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
            }
            val rim = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#40FFFFFF"), Color.TRANSPARENT)
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setStroke(strokePx.coerceAtLeast(1), Color.parseColor("#CCFFFFFF"))
            }
            LayerDrawable(arrayOf(base, rim))
        } else {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setColor(accentColor)
                setStroke(strokePx, Color.parseColor("#99FFFFFF"))
            }
        }

        val selected = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(Color.argb(72, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)))
            setStroke(strokePx, accentColor)
        }

        val normal: Drawable = if (liquidGlass) {
            val base = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#33FFFFFF"), Color.parseColor("#14FFFFFF"))
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
            }
            val rim = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#22FFFFFF"), Color.TRANSPARENT)
            ).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setStroke(strokePx.coerceAtLeast(1), normalStrokeColor)
            }
            LayerDrawable(arrayOf(base, rim))
        } else {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setColor(normalColor)
                setStroke(strokePx, normalStrokeColor)
            }
        }

        val built = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_selected), selected)
            addState(intArrayOf(), normal)
        }
        built.constantState?.let {
            if (pillStateCache.size > 64) pillStateCache.clear()
            pillStateCache[cacheKey] = it
        }
        return built
    }

    fun pillTextColor(accentColor: Int, normalColor: Int = Color.WHITE): ColorStateList {
        val key = (accentColor.toLong() shl 32) or (normalColor.toLong() and 0xFFFFFFFFL)
        textColorCache[key]?.let { return it }
        val focusedColor = focusedTextColor(accentColor)
        val states = arrayOf(
            intArrayOf(android.R.attr.state_focused),
            intArrayOf(android.R.attr.state_pressed),
            intArrayOf()
        )
        val colors = intArrayOf(
            focusedColor,
            focusedColor,
            normalColor
        )
        return ColorStateList(states, colors).also {
            if (textColorCache.size > 64) textColorCache.clear()
            textColorCache[key] = it
        }
    }

    /**
     * Strictly clips any poster/thumbnail view (and its background/content) to a rounded rectangle
     * using ViewOutlineProvider, zeroes out padding so artwork reaches the rim edge-to-edge,
     * and optionally draws a crisp hairline foreground rim matching the exact same corner radius.
     */
    fun applyRoundedPosterClip(
        view: View,
        radiusDp: Float,
        withRim: Boolean = true,
        rimColor: Int = Color.parseColor("#3DFFFFFF"),
        rimWidthDp: Float = 1f
    ) {
        val d = view.resources.displayMetrics.density
        val radiusPx = radiusDp * d
        view.setPadding(0, 0, 0, 0)
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, radiusPx)
            }
        }
        view.clipToOutline = true
        if (withRim) {
            val strokePx = (rimWidthDp * d).roundToInt().coerceAtLeast(1)
            view.foreground = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setColor(Color.TRANSPARENT)
                setStroke(strokePx, rimColor)
            }
        }
    }
}
