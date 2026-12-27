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

    private fun mixColors(baseRgb: Int, tintColor: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(baseRgb) * inv + Color.red(tintColor) * ratio).roundToInt().coerceIn(0, 255)
        val g = (Color.green(baseRgb) * inv + Color.green(tintColor) * ratio).roundToInt().coerceIn(0, 255)
        val b = (Color.blue(baseRgb) * inv + Color.blue(tintColor) * ratio).roundToInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    /**
     * Multi-layer Liquid Glass panel with theme-tinted translucent fill, true 0%–100% opacity curve,
     * specular top reflection sheen, and crisp luminous hairline border.
     * Falls back to flat translucent dark surface when [liquidGlass] is false.
     */
    fun glassPanelDrawable(
        opacityPercent: Int,
        cornerRadiiPx: FloatArray,
        strokePx: Int,
        liquidGlass: Boolean = true,
        accentColor: Int? = null
    ): Drawable {
        val pct = opacityPercent.coerceIn(0, 100) / 100f
        if (!liquidGlass) {
            val alpha = (pct * 246f).toInt().coerceIn(0, 246)
            val baseDark = Color.rgb(9, 12, 16)
            val tinted = if (accentColor != null) mixColors(baseDark, accentColor, 0.08f) else baseDark
            return GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = cornerRadiiPx
                setColor(Color.argb(alpha, Color.red(tinted), Color.green(tinted), Color.blue(tinted)))
                if (pct > 0f) {
                    setStroke(strokePx.coerceAtLeast(1), Color.argb((26 + pct * 32f).toInt().coerceIn(0, 64), 255, 255, 255))
                }
            }
        }

        // True linear 0% -> 100% opacity response so Surface Opacity visibly transforms glass panels
        val baseTopAlpha = (14 + pct * 218f).toInt().coerceIn(10, 234)
        val baseBotAlpha = (24 + pct * 222f).toInt().coerceIn(18, 246)
        val sheenTopAlpha = (24 + pct * 38f).toInt().coerceIn(20, 68)
        val sheenMidAlpha = (8 + pct * 14f).toInt().coerceIn(6, 24)
        val causticAlpha = (10 + pct * 18f).toInt().coerceIn(8, 30)
        val borderAlpha = (56 + pct * 54f).toInt().coerceIn(52, 118)

        val defaultTop = Color.rgb(24, 34, 52)
        val defaultBot = Color.rgb(10, 16, 28)
        val topRgb = if (accentColor != null) mixColors(defaultTop, accentColor, 0.22f) else defaultTop
        val botRgb = if (accentColor != null) mixColors(defaultBot, accentColor, 0.14f) else defaultBot
        val rimRgb = if (accentColor != null) mixColors(Color.WHITE, accentColor, 0.28f) else Color.WHITE

        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(baseTopAlpha, Color.red(topRgb), Color.green(topRgb), Color.blue(topRgb)),
                Color.argb(baseBotAlpha, Color.red(botRgb), Color.green(botRgb), Color.blue(botRgb))
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = cornerRadiiPx
        }

        val specular = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(sheenTopAlpha, 255, 255, 255),
                Color.argb(sheenMidAlpha, 230, 242, 255),
                Color.argb(0, 255, 255, 255),
                Color.argb(causticAlpha, Color.red(rimRgb), Color.green(rimRgb), Color.blue(rimRgb))
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = cornerRadiiPx
            setStroke(
                strokePx.coerceAtLeast(1),
                Color.argb(borderAlpha, Color.red(rimRgb), Color.green(rimRgb), Color.blue(rimRgb))
            )
        }

        return LayerDrawable(arrayOf(base, specular))
    }

    fun uniformRadii(radiusPx: Float): FloatArray = FloatArray(8) { radiusPx }

    fun topRadii(radiusPx: Float): FloatArray =
        floatArrayOf(radiusPx, radiusPx, radiusPx, radiusPx, 0f, 0f, 0f, 0f)

    fun glassBackdropDrawable(
        opacityPercent: Int,
        liquidGlass: Boolean = true,
        accentColor: Int? = null
    ): Drawable {
        val pct = opacityPercent.coerceIn(0, 100) / 100f
        if (!liquidGlass) {
            val alpha = (pct * 246f).toInt().coerceIn(0, 246)
            val baseDark = Color.rgb(8, 10, 14)
            val tinted = if (accentColor != null) mixColors(baseDark, accentColor, 0.08f) else baseDark
            return GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.argb(alpha, Color.red(tinted), Color.green(tinted), Color.blue(tinted)))
            }
        }
        val topAlpha = (24 + pct * 214f).toInt().coerceIn(20, 240)
        val botAlpha = (38 + pct * 210f).toInt().coerceIn(32, 248)
        val defaultTop = Color.rgb(20, 32, 54)
        val defaultBot = Color.rgb(8, 13, 24)
        val defaultMid = Color.rgb(14, 24, 42)
        val topRgb = if (accentColor != null) mixColors(defaultTop, accentColor, 0.24f) else defaultTop
        val botRgb = if (accentColor != null) mixColors(defaultBot, accentColor, 0.14f) else defaultBot
        val midRgb = if (accentColor != null) mixColors(defaultMid, accentColor, 0.18f) else defaultMid
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                Color.argb(topAlpha, Color.red(topRgb), Color.green(topRgb), Color.blue(topRgb)),
                Color.argb(botAlpha, Color.red(botRgb), Color.green(botRgb), Color.blue(botRgb)),
                Color.argb(topAlpha, Color.red(midRgb), Color.green(midRgb), Color.blue(midRgb))
            )
        )
    }

    fun glassCardDrawable(
        radiusPx: Float,
        strokePx: Int,
        liquidGlass: Boolean = true,
        accentColor: Int? = null
    ): Drawable {
        if (!liquidGlass) {
            return GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setColor(Color.parseColor("#1AFFFFFF"))
            }
        }
        val rimRgb = if (accentColor != null) mixColors(Color.WHITE, accentColor, 0.30f) else Color.WHITE
        val tintRgb = if (accentColor != null) mixColors(Color.parseColor("#DCEEFF"), accentColor, 0.35f) else Color.parseColor("#DCEEFF")
        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(62, 255, 255, 255),
                Color.argb(26, Color.red(tintRgb), Color.green(tintRgb), Color.blue(tintRgb))
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
        }
        val rim = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.argb(72, 255, 255, 255),
                Color.argb(10, 255, 255, 255),
                Color.argb(30, Color.red(rimRgb), Color.green(rimRgb), Color.blue(rimRgb))
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setStroke(
                strokePx.coerceAtLeast(1),
                Color.argb(110, Color.red(rimRgb), Color.green(rimRgb), Color.blue(rimRgb))
            )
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
