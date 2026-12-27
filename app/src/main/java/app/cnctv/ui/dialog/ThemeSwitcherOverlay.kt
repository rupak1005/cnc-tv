package app.cnctv.ui.dialog

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.cnctv.R
import app.cnctv.data.prefs.SettingsStore
import app.cnctv.ui.AccentStyler
import app.cnctv.ui.ThemeDraft
import app.cnctv.ui.ThemePreset
import app.cnctv.ui.ThemePresets
import kotlin.math.roundToInt

class ThemeSwitcherOverlay(
    private val context: Context,
    private val rootView: View,
    private val settings: SettingsStore,
    private val onApplyTheme: (ThemeDraft, String) -> Unit,
    private val onToast: (String) -> Unit,
    private val onClose: () -> Unit
) {

    private val d: Float = context.resources.displayMetrics.density
    private val blurSupported: Boolean = SettingsOverlay.isBlurSupported(context)
    private val interp = DecelerateInterpolator()

    private val columns: LinearLayout = rootView.findViewById(R.id.themeSwitcherColumns)
    private val previewColumn: LinearLayout = rootView.findViewById(R.id.themePreviewColumn)
    private val controlsColumn: LinearLayout = rootView.findViewById(R.id.themeControlsColumn)
    private val backBtn: ImageView = rootView.findViewById(R.id.themeBackBtn)
    private val eyebrowLabel: TextView = rootView.findViewById(R.id.themeEyebrowLabel)
    private val toggleEnabledBtn: TextView = rootView.findViewById(R.id.themeToggleEnabledBtn)
    private val activeLabel: TextView = rootView.findViewById(R.id.themeActiveLabel)

    private val previewStage: FrameLayout = rootView.findViewById(R.id.themePreviewStage)
    private val previewGlow: View = rootView.findViewById(R.id.themePreviewGlow)
    private val previewBadge: TextView = rootView.findViewById(R.id.themePreviewBadge)
    private val contrastBadge: TextView = rootView.findViewById(R.id.themeContrastBadge)
    private val previewBanner: LinearLayout = rootView.findViewById(R.id.themePreviewBanner)
    private val previewDot: View = rootView.findViewById(R.id.themePreviewDot)
    private val previewFinishTag: TextView = rootView.findViewById(R.id.themePreviewFinishTag)
    private val previewPrimaryPill: TextView = rootView.findViewById(R.id.themePreviewPrimaryPill)
    private val previewSecondaryPill: TextView = rootView.findViewById(R.id.themePreviewSecondaryPill)
    private val swatchSurface: View = rootView.findViewById(R.id.themeSwatchSurface)
    private val swatchAccent: View = rootView.findViewById(R.id.themeSwatchAccent)
    private val swatchText: View = rootView.findViewById(R.id.themeSwatchText)
    private val tokenReadout: TextView = rootView.findViewById(R.id.themeTokenReadout)

    private val presetGrid: GridLayout = rootView.findViewById(R.id.themePresetGrid)
    private val accentRow: LinearLayout = rootView.findViewById(R.id.themeAccentRow)
    private val finishGlassBtn: TextView = rootView.findViewById(R.id.themeFinishGlass)
    private val finishClassicBtn: TextView = rootView.findViewById(R.id.themeFinishClassic)
    private val opacityHeader: TextView = rootView.findViewById(R.id.themeOpacityHeader)
    private val opacityRow: LinearLayout = rootView.findViewById(R.id.themeOpacityRow)
    private val blurHeader: TextView = rootView.findViewById(R.id.themeBlurHeader)
    private val blurRow: LinearLayout = rootView.findViewById(R.id.themeBlurRow)
    private val cancelBtn: TextView = rootView.findViewById(R.id.themeCancelBtn)
    private val applyBtn: TextView = rootView.findViewById(R.id.themeApplyBtn)

    private var draft = ThemeDraft("#0A84FF", true, 85, 18)
    private var draftEnabled = true
    private var setupStepMode = false
    private var presetCardViews: Map<String, View> = emptyMap()
    private var presetCheckViews: Map<String, TextView> = emptyMap()
    private var accentSwatchViews: Map<String, View> = emptyMap()
    private var opacityChipViews: Map<Int, TextView> = emptyMap()
    private var blurChipViews: Map<Int, TextView> = emptyMap()
    private var builtOnce = false

    init {
        backBtn.setOnClickListener { handleBack() }
        cancelBtn.setOnClickListener { handleBack() }
        applyBtn.setOnClickListener { commitDraft() }
        toggleEnabledBtn.setOnClickListener {
            draftEnabled = !draftEnabled
            renderDraft()
        }
        finishGlassBtn.setOnClickListener {
            draftEnabled = true
            draft = draft.copy(liquidGlass = true)
            renderDraft()
        }
        finishClassicBtn.setOnClickListener {
            draftEnabled = true
            draft = draft.copy(liquidGlass = false, blurRadius = 0)
            renderDraft()
        }
    }

    fun configureForSetupStep(enabled: Boolean) {
        setupStepMode = enabled
        eyebrowLabel.text = if (enabled) "STEP 4 OF 4" else "APPEARANCE STUDIO"
        cancelBtn.text = if (enabled) "Back" else "Cancel"
    }

    fun isVisible(): Boolean = rootView.visibility == View.VISIBLE

    fun show() {
        draftEnabled = settings.customThemeEnabled
        draft = ThemeDraft(
            accentHex = settings.accentColorHex,
            liquidGlass = settings.liquidGlassEnabled,
            opacityPercent = settings.bgOpacityPercent,
            blurRadius = settings.overlayBlurRadius
        ).normalized()
        if (!builtOnce) {
            buildControls()
            builtOnce = true
        }
        syncOrientationLayout()
        renderDraft(animate = false)
        rootView.alpha = 0f
        rootView.visibility = View.VISIBLE
        rootView.animate().alpha(1f).setDuration(180L).setInterpolator(interp).start()
        rootView.post {
            val activeId = ThemePresets.matchingPresetId(draft) ?: ThemePresets.PRESETS.first().id
            presetCardViews[activeId]?.requestFocus() ?: applyBtn.requestFocus()
        }
    }

    fun hide() {
        rootView.animate().cancel()
        rootView.visibility = View.GONE
    }

    fun handleBack(): Boolean {
        if (!isVisible()) return false
        hide()
        onClose()
        return true
    }

    fun syncOrientationLayout() {
        val dm = context.resources.displayMetrics
        val narrow = dm.widthPixels < (680f * d)
        val padH = ((if (narrow) 18f else 42f) * d).roundToInt()
        val padV = ((if (narrow) 18f else 24f) * d).roundToInt()
        rootView.setPadding(padH, padV, padH, padV)
        columns.orientation = if (narrow) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL

        val pLp = previewColumn.layoutParams as LinearLayout.LayoutParams
        val cLp = controlsColumn.layoutParams as LinearLayout.LayoutParams
        if (narrow) {
            pLp.width = LinearLayout.LayoutParams.MATCH_PARENT
            pLp.height = LinearLayout.LayoutParams.WRAP_CONTENT
            pLp.weight = 0f
            pLp.marginEnd = 0
            pLp.bottomMargin = (14f * d).roundToInt()

            cLp.width = LinearLayout.LayoutParams.MATCH_PARENT
            cLp.height = 0
            cLp.weight = 1f
            presetGrid.columnCount = 2
        } else {
            pLp.width = 0
            pLp.height = LinearLayout.LayoutParams.MATCH_PARENT
            pLp.weight = 0.43f
            pLp.marginEnd = (26f * d).roundToInt()
            pLp.bottomMargin = 0

            cLp.width = 0
            cLp.height = LinearLayout.LayoutParams.MATCH_PARENT
            cLp.weight = 0.57f
            presetGrid.columnCount = 2
        }
        previewColumn.layoutParams = pLp
        controlsColumn.layoutParams = cLp
        val stagePad = ((if (narrow) 12f else 18f) * d).roundToInt()
        previewStage.setPadding(stagePad, stagePad, stagePad, stagePad)
        val bannerPad = ((if (narrow) 11f else 16f) * d).roundToInt()
        previewBanner.setPadding(bannerPad, bannerPad, bannerPad, bannerPad)
        val sLp = previewStage.layoutParams as LinearLayout.LayoutParams
        if (narrow) {
            previewStage.minimumHeight = 0
            sLp.height = (206f * d).roundToInt()
            sLp.weight = 0f
            sLp.topMargin = (10f * d).roundToInt()
        } else {
            previewStage.minimumHeight = (220f * d).roundToInt()
            sLp.height = 0
            sLp.weight = 1f
            sLp.topMargin = (18f * d).roundToInt()
        }
        previewStage.layoutParams = sLp
        val pillPadV = ((if (narrow) 5f else 8f) * d).roundToInt()
        val pillPadH = ((if (narrow) 12f else 16f) * d).roundToInt()
        previewPrimaryPill.setPadding(pillPadH, pillPadV, pillPadH, pillPadV)
        previewSecondaryPill.setPadding(pillPadH, pillPadV, pillPadH, pillPadV)
        (previewPrimaryPill.parent as? LinearLayout)?.let { row ->
            val rLp = row.layoutParams as? LinearLayout.LayoutParams
            if (rLp != null) {
                rLp.topMargin = ((if (narrow) 8f else 14f) * d).roundToInt()
                row.layoutParams = rLp
            }
        }
        (swatchSurface.parent as? LinearLayout)?.let { row ->
            val rLp = row.layoutParams as? LinearLayout.LayoutParams
            if (rLp != null) {
                rLp.topMargin = ((if (narrow) 8f else 14f) * d).roundToInt()
                row.layoutParams = rLp
            }
        }
    }

    private fun buildControls() {
        // 1. Curated preset cards (2-column grid)
        presetGrid.removeAllViews()
        val cards = LinkedHashMap<String, View>()
        val checks = LinkedHashMap<String, TextView>()
        val gap = (8f * d).roundToInt()

        ThemePresets.PRESETS.forEachIndexed { idx, preset ->
            val (card, check) = createPresetCard(preset)
            val params = GridLayout.LayoutParams(
                GridLayout.spec(idx / 2),
                GridLayout.spec(idx % 2, 1f)
            ).apply {
                width = 0
                height = LinearLayout.LayoutParams.WRAP_CONTENT
                marginEnd = if (idx % 2 == 0) gap else 0
                bottomMargin = gap
            }
            presetGrid.addView(card, params)
            cards[preset.id] = card
            checks[preset.id] = check
        }
        presetCardViews = cards
        presetCheckViews = checks

        // 2. Accent color swatch tokens + custom hex button (compact so all fit cleanly on TV)
        accentRow.removeAllViews()
        val swatches = LinkedHashMap<String, View>()
        val isNarrow = context.resources.displayMetrics.widthPixels < (680f * d)
        val swatchSize = ((if (isNarrow) 34f else 28f) * d).roundToInt()
        val swatchGap = ((if (isNarrow) 9f else 6f) * d).roundToInt()
        AccentStyler.PRESETS.forEach { preset ->
            val dot = View(context).apply {
                isClickable = true
                isFocusable = true
                contentDescription = preset.name
                layoutParams = LinearLayout.LayoutParams(swatchSize, swatchSize).apply {
                    marginEnd = swatchGap
                }
                setOnClickListener {
                    draftEnabled = true
                    draft = draft.copy(accentHex = preset.hex.uppercase())
                    renderDraft()
                }
                attachFocusScale(this, 1.12f)
            }
            accentRow.addView(dot)
            swatches[preset.hex.uppercase()] = dot
        }
        val hexBtn = TextView(context).apply {
            text = "# HEX"
            textSize = 11f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            isClickable = true
            isFocusable = true
            val hPad = (12f * d).roundToInt()
            setPadding(hPad, 0, hPad, 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                swatchSize
            )
            setOnClickListener { showCustomHexDialog() }
            attachFocusScale(this, 1.05f)
        }
        accentRow.addView(hexBtn)
        accentSwatchViews = swatches

        // 3. Opacity step chips
        opacityRow.removeAllViews()
        val opChips = LinkedHashMap<Int, TextView>()
        ThemePresets.OPACITY_STEPS.forEach { pct ->
            val chip = createStepChip("$pct%") {
                draftEnabled = true
                draft = draft.copy(opacityPercent = pct)
                renderDraft()
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (38f * d).roundToInt()
            ).apply { marginEnd = (8f * d).roundToInt() }
            opacityRow.addView(chip, lp)
            opChips[pct] = chip
        }
        opacityChipViews = opChips

        // 4. Blur chips — always shown on TV/Fire TV Stick & phones (GPU RenderEffect on API 31+, frosted haze on API 24–30)
        blurHeader.visibility = View.VISIBLE
        blurRow.visibility = View.VISIBLE
        blurHeader.text = if (blurSupported) "BACKDROP BLUR" else "BACKDROP BLUR · FROSTED MODE"
        blurRow.removeAllViews()
        val blChips = LinkedHashMap<Int, TextView>()
        ThemePresets.BLUR_STEPS.forEachIndexed { idx, radius ->
            val chip = createStepChip(ThemePresets.blurLabel(radius)) {
                draftEnabled = true
                draft = draft.copy(
                    blurRadius = radius,
                    liquidGlass = if (radius > 0) true else draft.liquidGlass
                )
                renderDraft()
            }
            val lp = LinearLayout.LayoutParams(0, (36f * d).roundToInt(), 1f).apply {
                marginEnd = if (idx < ThemePresets.BLUR_STEPS.lastIndex) (8f * d).roundToInt() else 0
            }
            blurRow.addView(chip, lp)
            blChips[radius] = chip
        }
        blurChipViews = blChips

        attachFocusScale(toggleEnabledBtn, 1.04f)
        attachFocusScale(finishGlassBtn, 1.02f)
        attachFocusScale(finishClassicBtn, 1.02f)
        attachFocusScale(applyBtn, 1.02f)
        attachFocusScale(cancelBtn, 1.02f)
    }

    private fun createPresetCard(preset: ThemePreset): Pair<View, TextView> {
        val padH = (11f * d).roundToInt()
        val padV = (9f * d).roundToInt()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(padH, padV, padH, padV)
            setOnClickListener {
                draftEnabled = true
                draft = ThemePresets.draftFromPreset(preset)
                renderDraft()
            }
            attachFocusScale(this, 1.03f)
        }

        // Top row: accent bar + finish badge + active check
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val bar = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 4f * d
                setColor(AccentStyler.parseColor(preset.accentHex))
            }
            layoutParams = LinearLayout.LayoutParams((22f * d).roundToInt(), (6f * d).roundToInt()).apply {
                marginEnd = (8f * d).roundToInt()
            }
        }
        val finishTag = TextView(context).apply {
            text = if (preset.liquidGlass) "GLASS" else "MATTE"
            textSize = 9f
            letterSpacing = 0.1f
            setTextColor(Color.parseColor("#8AFFFFFF"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val check = TextView(context).apply {
            text = "ACTIVE"
            textSize = 9f
            letterSpacing = 0.08f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(AccentStyler.parseColor(preset.accentHex))
            visibility = View.INVISIBLE
        }
        topRow.addView(bar)
        topRow.addView(finishTag)
        topRow.addView(check)

        val title = TextView(context).apply {
            text = preset.name
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (6f * d).roundToInt() }
        }
        val tagline = TextView(context).apply {
            text = preset.tagline
            textSize = 10.5f
            setTextColor(Color.parseColor("#8CFFFFFF"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (2f * d).roundToInt() }
        }

        card.addView(topRow)
        card.addView(title)
        card.addView(tagline)
        return card to check
    }

    private fun createStepChip(label: String, onClick: () -> Unit): TextView =
        TextView(context).apply {
            text = label
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            gravity = Gravity.CENTER
            minWidth = (52f * d).roundToInt()
            val hPad = (12f * d).roundToInt()
            setPadding(hPad, 0, hPad, 0)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            attachFocusScale(this, 1.04f)
        }

    private fun attachFocusScale(view: View, scale: Float) {
        view.setOnFocusChangeListener { v, hasFocus ->
            v.animate()
                .scaleX(if (hasFocus) scale else 1f)
                .scaleY(if (hasFocus) scale else 1f)
                .setDuration(140L)
                .setInterpolator(interp)
                .start()
        }
    }

    private fun renderDraft(animate: Boolean = true) {
        val effectiveDraft = if (draftEnabled) draft.normalized() else ThemeDraft("#0A84FF", true, 85, 18)
        val norm = effectiveDraft
        val accentInt = AccentStyler.parseColor(norm.accentHex)
        val onAccentInt = AccentStyler.parseColor(ThemePresets.recommendedOnAccentHex(norm.accentHex))
        val matchedPreset = ThemePresets.matchingPreset(norm)
        val matchedId = if (draftEnabled) matchedPreset?.id else null
        val strokePx = (1f * d).roundToInt().coerceAtLeast(1)

        // ON / OFF pill styling
        toggleEnabledBtn.text = if (draftEnabled) "ON" else "OFF"
        toggleEnabledBtn.background = toggleChipBackground(draftEnabled, accentInt, 17f * d)
        toggleEnabledBtn.setTextColor(toggleChipTextColor(draftEnabled, onAccentInt))
        controlsColumn.alpha = 1f
        presetGrid.alpha = if (draftEnabled) 1f else 0.5f
        accentRow.alpha = if (draftEnabled) 1f else 0.5f
        finishGlassBtn.alpha = if (draftEnabled) 1f else 0.5f
        finishClassicBtn.alpha = if (draftEnabled) 1f else 0.5f
        opacityRow.alpha = if (draftEnabled) 1f else 0.5f
        blurRow.alpha = if (draftEnabled && norm.liquidGlass) 1f else 0.45f

        // Subtle animated pulse on stage when switching
        if (animate) {
            previewBanner.animate().alpha(0.72f).setDuration(70L).withEndAction {
                previewBanner.animate().alpha(1f).setDuration(150L).setInterpolator(interp).start()
            }.start()
        }

        // Back button
        backBtn.background = AccentStyler.pillBackground(accentInt, 17f * d, Color.parseColor("#1FFFFFFF"), norm.liquidGlass)
        backBtn.imageTintList = AccentStyler.pillTextColor(accentInt)

        // Header description
        val nameLabel = if (!draftEnabled) "Default (Obsidian Glass)" else (matchedPreset?.name ?: "Custom Theme")
        activeLabel.text = if (draftEnabled) {
            "Previewing $nameLabel · Tap Apply to save."
        } else {
            "Custom Theme is OFF · App will use default Obsidian Glass."
        }

        // Stage backdrop: ambient tinted studio frame (distinct from existing Settings UI)
        val stageBg = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                blendColor(Color.parseColor("#0A0D13"), accentInt, if (norm.liquidGlass) 0.24f else 0.12f),
                Color.parseColor("#080B10"),
                blendColor(Color.parseColor("#0C1119"), accentInt, if (norm.liquidGlass) 0.12f else 0.04f)
            )
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 22f * d
            setStroke(strokePx, Color.argb(64, 255, 255, 255))
        }
        previewStage.background = stageBg

        // Smooth full-bleed feathered ambient glow (never a hard unblurred circle on API < 31 / Fire TV Stick!)
        AccentStyler.applyRoundedPosterClip(previewStage, radiusDp = 20f, withRim = false)
        val glowShape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = 175f * d
            colors = intArrayOf(
                Color.argb(if (norm.liquidGlass) 115 else 42, Color.red(accentInt), Color.green(accentInt), Color.blue(accentInt)),
                Color.argb(if (norm.liquidGlass) 52 else 18, Color.red(accentInt), Color.green(accentInt), Color.blue(accentInt)),
                Color.argb(if (norm.liquidGlass) 18 else 6, 255, 255, 255),
                Color.TRANSPARENT
            )
            setGradientCenter(0.32f, 0.45f)
        }
        previewGlow.background = glowShape
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (norm.liquidGlass && norm.blurRadius > 0) {
                val r = (norm.blurRadius * 1.4f).coerceAtLeast(4f)
                previewGlow.setRenderEffect(RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))
            } else {
                previewGlow.setRenderEffect(null)
            }
        }
        previewGlow.alpha = when {
            !norm.liquidGlass -> 0.25f
            norm.blurRadius >= 32 -> 1f
            norm.blurRadius >= 18 -> 0.85f
            norm.blurRadius >= 8 -> 0.68f
            else -> 0.45f
        }

        // Mini badge & contrast badge
        previewBadge.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 20f * d
            setColor(Color.argb(46, Color.red(accentInt), Color.green(accentInt), Color.blue(accentInt)))
            setStroke(strokePx, Color.argb(120, Color.red(accentInt), Color.green(accentInt), Color.blue(accentInt)))
        }
        previewBadge.setTextColor(Color.WHITE)
        contrastBadge.text = ThemePresets.contrastBadgeLabel(norm.accentHex)
        contrastBadge.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 20f * d
            setColor(Color.parseColor("#33000000"))
            setStroke(strokePx, Color.parseColor("#33FFFFFF"))
        }

        // Mock banner inside stage using actual AccentStyler drawable so preview is 100% honest
        previewBanner.background = AccentStyler.glassPanelDrawable(
            opacityPercent = norm.opacityPercent,
            cornerRadiiPx = AccentStyler.uniformRadii(18f * d),
            strokePx = strokePx,
            liquidGlass = norm.liquidGlass,
            accentColor = accentInt
        )
        previewDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accentInt)
        }
        val finishWord = if (norm.liquidGlass) "GLASS" else "MATTE"
        previewFinishTag.text = "$finishWord · ${norm.opacityPercent}%"

        previewPrimaryPill.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 11f * d
            setColor(accentInt)
            if (norm.liquidGlass) setStroke(strokePx, Color.parseColor("#99FFFFFF"))
        }
        previewPrimaryPill.setTextColor(onAccentInt)

        previewSecondaryPill.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 11f * d
            setColor(Color.parseColor("#1FFFFFFF"))
            setStroke(strokePx, Color.parseColor("#38FFFFFF"))
        }

        // Swatch strip
        val surfacePreviewHex = matchedPreset?.surfacePreviewHex ?: if (norm.liquidGlass) "#101B2E" else "#0A0C10"
        swatchSurface.background = swatchCircle(AccentStyler.parseColor(surfacePreviewHex), Color.parseColor("#4DFFFFFF"))
        swatchAccent.background = swatchCircle(accentInt, Color.parseColor("#66FFFFFF"))
        swatchText.background = swatchCircle(onAccentInt, Color.parseColor("#4DFFFFFF"))
        val blurText = if (norm.liquidGlass) " · Blur ${ThemePresets.blurLabel(norm.blurRadius)}" else ""
        tokenReadout.text = "${norm.accentHex} · Opacity ${norm.opacityPercent}%$blurText"

        // Preset cards
        ThemePresets.PRESETS.forEach { preset ->
            val card = presetCardViews[preset.id] ?: return@forEach
            val check = presetCheckViews[preset.id]
            val selected = preset.id == matchedId
            val pAccent = AccentStyler.parseColor(preset.accentHex)
            val pSurface = AccentStyler.parseColor(preset.surfacePreviewHex)

            val focused = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14f * d
                setColor(blendColor(pSurface, pAccent, 0.24f))
                setStroke((2f * d).roundToInt(), pAccent)
            }
            val normal = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14f * d
                setColor(if (selected) blendColor(pSurface, pAccent, 0.16f) else pSurface)
                setStroke(
                    if (selected) (1.5f * d).roundToInt() else strokePx,
                    if (selected) pAccent else Color.parseColor("#2EFFFFFF")
                )
            }
            card.background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), focused)
                addState(intArrayOf(), normal)
            }
            check?.visibility = if (selected) View.VISIBLE else View.INVISIBLE
        }

        // Accent swatches
        AccentStyler.PRESETS.forEach { preset ->
            val dot = accentSwatchViews[preset.hex.uppercase()] ?: return@forEach
            val selected = norm.accentHex.equals(preset.hex, ignoreCase = true)
            val c = AccentStyler.parseColor(preset.hex)
            val focusState = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(c)
                setStroke((3f * d).roundToInt(), Color.WHITE)
            }
            val normalState = if (selected) {
                val outer = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke((2f * d).roundToInt(), Color.WHITE)
                }
                val inner = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                }
                LayerDrawable(arrayOf(outer, inner)).apply {
                    val inset = (4f * d).roundToInt()
                    setLayerInset(1, inset, inset, inset, inset)
                }
            } else {
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    setStroke(strokePx, Color.parseColor("#47FFFFFF"))
                }
            }
            dot.background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), focusState)
                addState(intArrayOf(), normalState)
            }
        }
        // Style # HEX button (last child of accentRow)
        (accentRow.getChildAt(accentRow.childCount - 1) as? TextView)?.let { hexBtn ->
            val isCustomHex = AccentStyler.PRESETS.none { it.hex.equals(norm.accentHex, ignoreCase = true) }
            hexBtn.background = toggleChipBackground(isCustomHex, accentInt, 18f * d)
            hexBtn.setTextColor(toggleChipTextColor(isCustomHex, onAccentInt))
        }

        // Surface Finish segmented toggle
        finishGlassBtn.background = toggleChipBackground(norm.liquidGlass, accentInt, 12f * d)
        finishGlassBtn.setTextColor(toggleChipTextColor(norm.liquidGlass, onAccentInt))
        finishClassicBtn.background = toggleChipBackground(!norm.liquidGlass, accentInt, 12f * d)
        finishClassicBtn.setTextColor(toggleChipTextColor(!norm.liquidGlass, onAccentInt))

        // Opacity chips
        opacityHeader.text = "SURFACE OPACITY · ${norm.opacityPercent}%"
        opacityChipViews.forEach { (pct, chip) ->
            val active = norm.opacityPercent == pct
            chip.background = toggleChipBackground(active, accentInt, 10f * d)
            chip.setTextColor(toggleChipTextColor(active, onAccentInt))
        }

        // Blur chips
        blurHeader.alpha = if (norm.liquidGlass) 1f else 0.45f
        blurChipViews.forEach { (radius, chip) ->
            val active = norm.liquidGlass && norm.blurRadius == radius
            chip.alpha = if (norm.liquidGlass) 1f else 0.45f
            chip.background = toggleChipBackground(active, accentInt, 10f * d)
            chip.setTextColor(toggleChipTextColor(active, onAccentInt))
        }

        // Footer buttons
        cancelBtn.background = AccentStyler.pillBackground(
            accentInt,
            12f * d,
            Color.parseColor("#14FFFFFF"),
            liquidGlass = norm.liquidGlass
        )
        cancelBtn.setTextColor(AccentStyler.pillTextColor(accentInt, Color.parseColor("#D9FFFFFF")))

        val applyNormal = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 12f * d
            setColor(accentInt)
            if (norm.liquidGlass) setStroke(strokePx, Color.parseColor("#80FFFFFF"))
        }
        val applyFocused = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 12f * d
            setColor(accentInt)
            setStroke((2f * d).roundToInt(), Color.WHITE)
        }
        applyBtn.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), applyFocused)
            addState(intArrayOf(), applyNormal)
        }
        applyBtn.setTextColor(onAccentInt)
        applyBtn.text = when {
            setupStepMode -> "Finish"
            !draftEnabled -> "Apply Default Theme (OFF)"
            matchedPreset != null -> "Apply ${matchedPreset.name}"
            else -> "Apply Custom Theme"
        }
    }

    private fun toggleChipBackground(active: Boolean, accentInt: Int, radiusPx: Float): StateListDrawable {
        val strokePx = (1f * d).roundToInt().coerceAtLeast(1)
        val focused = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(if (active) accentInt else Color.parseColor("#33FFFFFF"))
            setStroke((2f * d).roundToInt(), Color.WHITE)
        }
        val normal = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(if (active) accentInt else Color.parseColor("#14FFFFFF"))
            setStroke(strokePx, if (active) accentInt else Color.parseColor("#2EFFFFFF"))
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(), normal)
        }
    }

    private fun toggleChipTextColor(active: Boolean, onAccentInt: Int): Int =
        if (active) onAccentInt else Color.parseColor("#D9FFFFFF")

    private fun swatchCircle(fill: Int, stroke: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            setStroke((1f * d).roundToInt().coerceAtLeast(1), stroke)
        }

    private fun blendColor(base: Int, tint: Int, ratio: Float): Int {
        val inv = 1f - ratio
        val r = (Color.red(base) * inv + Color.red(tint) * ratio).roundToInt().coerceIn(0, 255)
        val g = (Color.green(base) * inv + Color.green(tint) * ratio).roundToInt().coerceIn(0, 255)
        val b = (Color.blue(base) * inv + Color.blue(tint) * ratio).roundToInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun showCustomHexDialog() {
        val input = EditText(context).apply {
            setText(draft.accentHex)
            hint = "#0A84FF"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setPadding(36, 24, 36, 24)
            setSelection(text.length)
        }
        AlertDialog.Builder(context)
            .setTitle("Custom Accent Hex")
            .setMessage("Enter a 3 or 6 digit hex color (e.g. #00E5FF)")
            .setView(input)
            .setPositiveButton("Use Color") { _, _ ->
                val norm = ThemePresets.normalizeHex(input.text.toString())
                if (norm != null) {
                    draftEnabled = true
                    draft = draft.copy(accentHex = norm)
                    renderDraft()
                } else {
                    onToast("Invalid hex color — try #0A84FF")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun commitDraft() {
        settings.customThemeEnabled = draftEnabled
        val norm = draft.normalized()
        if (draftEnabled) {
            settings.accentColorHex = norm.accentHex
            settings.liquidGlassEnabled = norm.liquidGlass
            settings.bgOpacityPercent = norm.opacityPercent
            settings.overlayBlurRadius = if (norm.liquidGlass) norm.blurRadius else 0
        }
        val label = if (!draftEnabled) {
            "Default Theme (Custom OFF)"
        } else {
            ThemePresets.matchingPreset(norm)?.name ?: "Custom Theme (${norm.accentHex})"
        }
        val wasSetup = setupStepMode
        hide()
        onApplyTheme(norm, label)
        if (!wasSetup) {
            onClose()
        }
    }
}
