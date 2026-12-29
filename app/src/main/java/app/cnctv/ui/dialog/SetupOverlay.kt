package app.cnctv.ui.dialog

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.cnctv.R
import app.cnctv.data.prefs.SettingsStore
import app.cnctv.ui.AccentStyler
import app.cnctv.ui.ThemePreset
import app.cnctv.ui.ThemePresets
import app.cnctv.ui.adapter.SimplePillAdapter
import app.cnctv.ui.adapter.SimplePillItem

class SetupOverlay(
    private val context: Context,
    private val rootView: View,
    private val settings: SettingsStore,
    private val onAccentPreview: (Int) -> Unit,
    private val onToast: (String) -> Unit,
    private val onComplete: () -> Unit
) {

    private enum class Step {
        MANIFEST,
        LANGUAGES,
        SKIP_LANGUAGE,
        THEMES
    }

    private val stepLabel: TextView = rootView.findViewById(R.id.setupStepLabel)
    private val titleView: TextView = rootView.findViewById(R.id.setupTitle)
    private val subtitleView: TextView = rootView.findViewById(R.id.setupSubtitle)
    private val manifestInput: EditText = rootView.findViewById(R.id.setupManifestInput)
    private val recycler: RecyclerView = rootView.findViewById(R.id.setupRecyclerView)
    private val themesScroll: ScrollView = rootView.findViewById(R.id.setupThemesScroll)
    private val themesGrid: GridLayout = rootView.findViewById(R.id.setupThemesGrid)
    private val btnSkip: TextView = rootView.findViewById(R.id.btnSetupSkip)
    private val btnBack: TextView = rootView.findViewById(R.id.btnSetupBack)
    private val btnNext: TextView = rootView.findViewById(R.id.btnSetupNext)
    private val themeInterp = DecelerateInterpolator()
    private var themeCardViews: Map<String, View> = emptyMap()
    private var themeCheckViews: Map<String, TextView> = emptyMap()
    private var themeNormalDrawables: Map<String, GradientDrawable> = emptyMap()
    private var themesBuilt = false

    private var currentStep = Step.MANIFEST
    private val selectedLanguages = linkedSetOf("Hindi", "English")
    private var selectedTheme: ThemePreset = ThemePresets.PRESETS.first()
    private var selectedAccentHex = settings.accentColorHex
    private var accentColor = AccentStyler.parseColor(selectedAccentHex)
    private var liquidGlass: Boolean = settings.liquidGlassEnabled

    private val adapter = SimplePillAdapter(
        onItemClick = { item -> handleItemClick(item) },
        onItemFocused = { item ->
            if (currentStep == Step.THEMES && item.id.startsWith("theme:")) {
                val id = item.id.removePrefix("theme:")
                val preset = ThemePresets.PRESETS.firstOrNull { it.id == id } ?: return@SimplePillAdapter
                selectedTheme = preset
                selectedAccentHex = preset.accentHex
                val color = AccentStyler.parseColor(preset.accentHex)
                recycler.post {
                    if (!isVisible() || currentStep != Step.THEMES) return@post
                    applyAccent(color)
                    onAccentPreview(color)
                }
            }
        }
    )

    init {
        recycler.layoutManager = LinearLayoutManager(context)
        recycler.itemAnimator = null
        recycler.adapter = adapter
        btnSkip.setOnClickListener {
            hideKeyboard()
            renderStep(Step.LANGUAGES, resetFocus = true)
        }
        btnBack.setOnClickListener { handleBack() }
        btnNext.setOnClickListener { advanceFromStep() }
        applyAccent(accentColor)
    }

    fun applyAccent(color: Int) {
        accentColor = color
        adapter.setAccentColor(color)
        adapter.setLiquidGlass(liquidGlass)
        val d = context.resources.displayMetrics.density
        val r = 12f * d
        val normalBg = Color.parseColor("#24FFFFFF")
        listOf(btnSkip, btnBack, btnNext).forEach { btn ->
            btn.background = AccentStyler.squareButtonBackground(
                color,
                r,
                (1f * d).toInt().coerceAtLeast(1),
                normalBg,
                liquidGlass = liquidGlass
            )
            btn.setTextColor(AccentStyler.pillTextColor(color))
        }
    }

    fun applyTheme(liquidGlassEnabled: Boolean, opacityPercent: Int, accentColor: Int? = null) {
        liquidGlass = liquidGlassEnabled
        val d = context.resources.displayMetrics.density
        val resolvedAccent = accentColor ?: this.accentColor
        adapter.setLiquidGlass(liquidGlassEnabled)
        // Keep setup overlay backdrop rich & opaque so background loading text never bleeds through
        rootView.background = AccentStyler.glassBackdropDrawable(opacityPercent.coerceAtLeast(94), liquidGlassEnabled, resolvedAccent)
        rootView.findViewById<View>(R.id.setupCardContainer)?.background =
            AccentStyler.glassPanelDrawable(
                opacityPercent = opacityPercent.coerceAtLeast(86),
                cornerRadiiPx = AccentStyler.uniformRadii(24f * d),
                strokePx = (1f * d).toInt().coerceAtLeast(1),
                liquidGlass = liquidGlassEnabled,
                accentColor = resolvedAccent
            )
        applyAccent(resolvedAccent)
    }

    fun isVisible(): Boolean = rootView.visibility == View.VISIBLE

    fun show() {
        rootView.visibility = View.VISIBLE
        manifestInput.setText("")
        if (settings.excludedLanguages.isNotEmpty()) {
            selectedLanguages.clear()
            selectedLanguages.addAll(ALL_LANGUAGES.filter { it !in settings.excludedLanguages })
        }
        renderStep(Step.MANIFEST, resetFocus = true)
    }

    fun showAtSkipLanguageStep() {
        rootView.visibility = View.VISIBLE
        if (settings.excludedLanguages.isNotEmpty()) {
            selectedLanguages.clear()
            selectedLanguages.addAll(ALL_LANGUAGES.filter { it !in settings.excludedLanguages })
        }
        renderStep(Step.SKIP_LANGUAGE, resetFocus = true)
    }

    fun completeFromThemeStep() {
        selectedAccentHex = settings.accentColorHex
        if (selectedLanguages.isNotEmpty()) {
            settings.excludedLanguages = (ALL_LANGUAGES.toSet() - selectedLanguages)
        }
        settings.hasCompletedSetup = true
        hide()
        onComplete()
    }

    fun hide() {
        hideKeyboard()
        rootView.visibility = View.GONE
    }

    private fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(manifestInput.windowToken, 0)
    }

    fun handleBack(): Boolean {
        if (!isVisible()) return false
        when (currentStep) {
            Step.MANIFEST -> return true
            Step.LANGUAGES -> renderStep(Step.MANIFEST, resetFocus = true)
            Step.SKIP_LANGUAGE -> renderStep(Step.LANGUAGES, resetFocus = true)
            Step.THEMES -> renderStep(Step.SKIP_LANGUAGE, resetFocus = true)
        }
        return true
    }

    private fun renderStep(step: Step, resetFocus: Boolean) {
        currentStep = step
        when (step) {
            Step.MANIFEST -> {
                stepLabel.text = "STEP 1 OF 4"
                titleView.text = "Addon Manifest URL"
                subtitleView.text = "Paste your addon manifest.json URL to load channels, or tap Skip to configure later in Settings."
                manifestInput.visibility = View.VISIBLE
                recycler.visibility = View.GONE
                themesScroll.visibility = View.GONE
                btnSkip.visibility = View.VISIBLE
                btnBack.visibility = View.GONE
                btnNext.visibility = View.VISIBLE
                btnNext.text = "Continue"
                if (resetFocus) {
                    manifestInput.post { manifestInput.requestFocus() }
                }
                return
            }
            Step.LANGUAGES -> {
                hideKeyboard()
                manifestInput.visibility = View.GONE
                recycler.visibility = View.VISIBLE
                themesScroll.visibility = View.GONE
                stepLabel.text = "STEP 2 OF 4"
                titleView.text = "Select Your Languages"
                subtitleView.text = "Only channels in your selected languages will be enabled. You can change this anytime in Settings."
                btnSkip.visibility = View.GONE
                btnBack.visibility = View.VISIBLE
                btnNext.visibility = View.VISIBLE
                btnNext.text = "Continue"

                val items = buildList {
                    add(SimplePillItem("select_all", "Enable All Languages", ""))
                    add(SimplePillItem("clear_all", "Clear Selection", ""))
                    for (lang in ALL_LANGUAGES) {
                        val enabled = lang in selectedLanguages
                        add(SimplePillItem("lang:$lang", lang, "", checked = enabled))
                    }
                }
                adapter.submitList(items)
            }
            Step.SKIP_LANGUAGE -> {
                manifestInput.visibility = View.GONE
                recycler.visibility = View.VISIBLE
                themesScroll.visibility = View.GONE
                stepLabel.text = "STEP 3 OF 4"
                titleView.text = "Skip Language Selection?"
                subtitleView.text = "When enabled, selecting a category in TV Guide opens all your enabled channels directly without asking for a language first."
                btnSkip.visibility = View.GONE
                btnBack.visibility = View.VISIBLE
                btnNext.visibility = View.GONE

                adapter.submitList(
                    listOf(
                        SimplePillItem("skip:true", "Yes, Enable (Recommended)", if (settings.noLanguageFilterMode) "Selected" else ""),
                        SimplePillItem("skip:false", "No, Ask Every Time", if (!settings.noLanguageFilterMode) "Selected" else "")
                    )
                )
            }
            Step.THEMES -> {
                manifestInput.visibility = View.GONE
                recycler.visibility = View.GONE
                themesScroll.visibility = View.VISIBLE
                stepLabel.text = "STEP 4 OF 4"
                titleView.text = "Choose Theme"
                subtitleView.text = "Select a Liquid Glass or Matte theme. You can customize opacity, blur, and hex colors anytime in Settings."
                btnSkip.visibility = View.GONE
                btnBack.visibility = View.VISIBLE
                btnNext.visibility = View.VISIBLE
                btnNext.text = "Finish"

                if (!themesBuilt) {
                    buildGlassThemeGrid()
                    themesBuilt = true
                }
                val currentId = ThemePresets.matchingPresetId(
                    app.cnctv.ui.ThemeDraft(
                        settings.accentColorHex,
                        settings.liquidGlassEnabled,
                        settings.bgOpacityPercent,
                        settings.overlayBlurRadius
                    )
                ) ?: ThemePresets.PRESETS.first().id
                selectedTheme = ThemePresets.PRESETS.firstOrNull { it.id == currentId } ?: ThemePresets.PRESETS.first()
                updateGlassThemeCardStyles()
                if (resetFocus) {
                    themesScroll.scrollTo(0, 0)
                    themesScroll.post {
                        themeCardViews[selectedTheme.id]?.requestFocus() ?: btnNext.requestFocus()
                    }
                }
                return
            }
        }

        if (resetFocus) {
            recycler.scrollToPosition(0)
            recycler.post {
                val startIdx = if (step == Step.LANGUAGES) 2 else 0
                recycler.findViewHolderForAdapterPosition(startIdx)?.itemView?.requestFocus()
            }
        }
    }

    private fun handleItemClick(item: SimplePillItem) {
        when {
            item.id == "select_all" -> {
                selectedLanguages.clear()
                selectedLanguages.addAll(ALL_LANGUAGES)
                renderStep(Step.LANGUAGES, resetFocus = false)
            }
            item.id == "clear_all" -> {
                selectedLanguages.clear()
                renderStep(Step.LANGUAGES, resetFocus = false)
            }
            item.id.startsWith("lang:") -> {
                val lang = item.id.removePrefix("lang:")
                if (lang in selectedLanguages) selectedLanguages.remove(lang) else selectedLanguages.add(lang)
                renderStep(Step.LANGUAGES, resetFocus = false)
            }
            item.id.startsWith("skip:") -> {
                settings.noLanguageFilterMode = item.id.removePrefix("skip:") == "true"
                renderStep(Step.THEMES, resetFocus = true)
            }
            item.id.startsWith("theme:") -> {
                val id = item.id.removePrefix("theme:")
                val preset = ThemePresets.PRESETS.firstOrNull { it.id == id } ?: return
                selectedTheme = preset
                applySelectedThemePreset(preset)
                finishSetup()
            }
        }
    }

    private fun applySelectedThemePreset(preset: ThemePreset) {
        selectedAccentHex = preset.accentHex
        settings.customThemeEnabled = true
        settings.accentColorHex = preset.accentHex
        settings.liquidGlassEnabled = preset.liquidGlass
        settings.bgOpacityPercent = preset.opacityPercent
        if (SettingsOverlay.isBlurSupported(context)) {
            settings.overlayBlurRadius = if (preset.liquidGlass) preset.blurRadius else 0
        }
        val color = AccentStyler.parseColor(preset.accentHex)
        applyAccent(color)
        onAccentPreview(color)
    }

    private fun advanceFromStep() {
        when (currentStep) {
            Step.MANIFEST -> {
                val urls = manifestInput.text.toString().lines()
                    .map { SettingsStore.resolveManifestInput(it) }
                    .filter { it.isNotEmpty() }
                if (urls.isEmpty()) {
                    onToast("Enter a manifest URL or tap Skip")
                    return
                }
                settings.manifestUrls = urls
                renderStep(Step.LANGUAGES, resetFocus = true)
            }
            Step.LANGUAGES -> {
                if (selectedLanguages.isEmpty()) {
                    onToast("Select at least one language")
                    return
                }
                settings.excludedLanguages = (ALL_LANGUAGES.toSet() - selectedLanguages)
                renderStep(Step.SKIP_LANGUAGE, resetFocus = true)
            }
            Step.SKIP_LANGUAGE -> renderStep(Step.THEMES, resetFocus = true)
            Step.THEMES -> {
                applySelectedThemePreset(selectedTheme)
                finishSetup()
            }
        }
    }

    private fun buildGlassThemeGrid() {
        themesGrid.removeAllViews()
        themesScroll.isFocusable = false
        themesScroll.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        themesGrid.isFocusable = false

        val d = context.resources.displayMetrics.density
        val gap = (10f * d).roundToInt()
        val padH = (12f * d).roundToInt()
        val padV = (12f * d).roundToInt()
        val cards = LinkedHashMap<String, View>()
        val checks = LinkedHashMap<String, TextView>()
        val normalDrawables = LinkedHashMap<String, GradientDrawable>()
        val orderedCards = ArrayList<View>(ThemePresets.PRESETS.size)
        val presets = ThemePresets.PRESETS
        val total = presets.size

        if (btnBack.id == View.NO_ID) btnBack.id = View.generateViewId()
        if (btnNext.id == View.NO_ID) btnNext.id = View.generateViewId()

        presets.forEachIndexed { idx, preset ->
            val pAccent = AccentStyler.parseColor(preset.accentHex)
            val glassBase = AccentStyler.glassPanelDrawable(
                opacityPercent = 56,
                cornerRadiiPx = AccentStyler.uniformRadii(16f * d),
                strokePx = (1f * d).roundToInt().coerceAtLeast(1),
                liquidGlass = preset.liquidGlass,
                accentColor = pAccent
            )
            val borderStroke = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 16f * d
                setColor(Color.TRANSPARENT)
                setStroke((1f * d).roundToInt().coerceAtLeast(1), Color.argb(if (preset.liquidGlass) 66 else 38, 255, 255, 255))
            }
            val normal = LayerDrawable(arrayOf(glassBase, borderStroke))
            val focused = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 16f * d
                setColor(Color.argb(if (preset.liquidGlass) 150 else 210, Color.red(pAccent) / 4, Color.green(pAccent) / 4, Color.blue(pAccent) / 4))
                setStroke((2.5f * d).roundToInt().coerceAtLeast(2), pAccent)
            }
            val cardBg = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_focused), focused)
                addState(intArrayOf(android.R.attr.state_pressed), focused)
                addState(intArrayOf(), normal)
            }

            val card = LinearLayout(context).apply {
                id = View.generateViewId()
                orientation = LinearLayout.VERTICAL
                isClickable = true
                isFocusable = true
                isFocusableInTouchMode = false
                background = cardBg
                setPadding(padH, padV, padH, padV)
                setOnClickListener {
                    selectedTheme = preset
                    applySelectedThemePreset(preset)
                    finishSetup()
                }
                setOnKeyListener { _, keyCode, event ->
                    if (event.action == KeyEvent.ACTION_UP &&
                        (keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                            keyCode == KeyEvent.KEYCODE_ENTER ||
                            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
                    ) {
                        selectedTheme = preset
                        applySelectedThemePreset(preset)
                        finishSetup()
                        true
                    } else {
                        false
                    }
                }
                setOnFocusChangeListener { v, hasFocus ->
                    v.animate()
                        .scaleX(if (hasFocus) 1.03f else 1f)
                        .scaleY(if (hasFocus) 1.03f else 1f)
                        .setDuration(140L)
                        .setInterpolator(themeInterp)
                        .start()
                    if (hasFocus && isVisible() && currentStep == Step.THEMES) {
                        selectedTheme = preset
                        selectedAccentHex = preset.accentHex
                        updateGlassThemeCardStyles()
                        applyTheme(preset.liquidGlass, preset.opacityPercent, pAccent)
                        onAccentPreview(pAccent)
                        v.post {
                            if (v.isAttachedToWindow) {
                                v.requestRectangleOnScreen(Rect(0, 0, v.width, v.height), false)
                            }
                        }
                    }
                }
            }

            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val bar = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 4f * d
                    setColor(pAccent)
                }
                layoutParams = LinearLayout.LayoutParams((22f * d).roundToInt(), (7f * d).roundToInt()).apply {
                    marginEnd = (8f * d).roundToInt()
                }
            }
            val finishTag = TextView(context).apply {
                text = if (preset.liquidGlass) "GLASS" else "MATTE"
                textSize = 9.5f
                letterSpacing = 0.08f
                setTextColor(Color.parseColor("#B3FFFFFF"))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val check = TextView(context).apply {
                text = "ACTIVE"
                textSize = 9f
                letterSpacing = 0.08f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(pAccent)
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
                ).apply { topMargin = (8f * d).roundToInt() }
            }
            val tag = TextView(context).apply {
                text = preset.tagline.substringAfter("· ").ifBlank { preset.tagline }
                textSize = 11f
                setTextColor(Color.parseColor("#B8FFFFFF"))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (2f * d).roundToInt() }
            }

            card.addView(topRow)
            card.addView(title)
            card.addView(tag)

            val params = GridLayout.LayoutParams(
                GridLayout.spec(idx / 2),
                GridLayout.spec(idx % 2, 1f)
            ).apply {
                width = 0
                height = LinearLayout.LayoutParams.WRAP_CONTENT
                marginEnd = if (idx % 2 == 0) gap else 0
                bottomMargin = gap
            }
            themesGrid.addView(card, params)
            cards[preset.id] = card
            checks[preset.id] = check
            normalDrawables[preset.id] = borderStroke
            orderedCards.add(card)
        }

        // Explicit 2-column D-pad routing so TV remotes move cleanly across cards and down to Back / Finish
        val lastRowStart = ((total - 1) / 2) * 2
        for (i in orderedCards.indices) {
            val c = orderedCards[i]
            val col = i % 2
            c.nextFocusLeftId = if (col == 1) orderedCards[i - 1].id else c.id
            c.nextFocusRightId = if (col == 0 && i + 1 < total) orderedCards[i + 1].id else c.id
            c.nextFocusUpId = if (i >= 2) orderedCards[i - 2].id else c.id
            c.nextFocusDownId = when {
                i + 2 < total -> orderedCards[i + 2].id
                col == 0 -> btnBack.id
                else -> btnNext.id
            }
        }
        if (orderedCards.isNotEmpty()) {
            val bottomLeft = orderedCards[lastRowStart]
            val bottomRight = orderedCards.getOrNull(lastRowStart + 1) ?: bottomLeft
            btnBack.nextFocusUpId = bottomLeft.id
            btnNext.nextFocusUpId = bottomRight.id
            btnBack.nextFocusRightId = btnNext.id
            btnNext.nextFocusLeftId = btnBack.id
        }

        themeCardViews = cards
        themeCheckViews = checks
        themeNormalDrawables = normalDrawables
    }

    private fun updateGlassThemeCardStyles() {
        val d = context.resources.displayMetrics.density
        val strokeNormalPx = (1f * d).roundToInt().coerceAtLeast(1)
        val strokeSelectedPx = (2f * d).roundToInt().coerceAtLeast(2)
        ThemePresets.PRESETS.forEach { preset ->
            val check = themeCheckViews[preset.id]
            val selected = preset.id == selectedTheme.id
            val pAccent = AccentStyler.parseColor(preset.accentHex)
            themeNormalDrawables[preset.id]?.let { normal ->
                val strokeColor = if (selected) {
                    pAccent
                } else if (preset.liquidGlass) {
                    Color.argb(66, 255, 255, 255)
                } else {
                    Color.argb(38, 255, 255, 255)
                }
                normal.setStroke(if (selected) strokeSelectedPx else strokeNormalPx, strokeColor)
            }
            check?.visibility = if (selected) View.VISIBLE else View.INVISIBLE
        }
    }

    private fun finishSetup() {
        if (currentStep == Step.THEMES) {
            settings.customThemeEnabled = true
            settings.accentColorHex = selectedTheme.accentHex
            settings.liquidGlassEnabled = selectedTheme.liquidGlass
            settings.bgOpacityPercent = selectedTheme.opacityPercent
            if (SettingsOverlay.isBlurSupported(context)) {
                settings.overlayBlurRadius = if (selectedTheme.liquidGlass) selectedTheme.blurRadius else 0
            }
        } else {
            settings.accentColorHex = selectedAccentHex
        }
        if (selectedLanguages.isNotEmpty()) {
            settings.excludedLanguages = (ALL_LANGUAGES.toSet() - selectedLanguages)
        }
        settings.hasCompletedSetup = true
        hide()
        onComplete()
    }

    companion object {
        private val ALL_LANGUAGES = listOf(
            "Hindi", "English", "Tamil", "Telugu", "Malayalam", "Kannada",
            "Bengali", "Marathi", "Gujarati", "Punjabi", "Odia",
            "Bhojpuri", "Assamese", "Urdu", "Others"
        )
    }
}
