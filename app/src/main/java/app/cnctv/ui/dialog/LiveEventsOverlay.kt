package app.cnctv.ui.dialog

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.cnctv.R
import app.cnctv.data.events.LiveEvent
import app.cnctv.data.events.LiveEventFilter
import app.cnctv.data.events.LiveEventsRepository
import app.cnctv.data.model.Channel
import app.cnctv.ui.AccentStyler
import app.cnctv.ui.adapter.LiveEventSectionAdapter
import app.cnctv.ui.image.ThumbLoader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class LiveEventsOverlay(
    private val context: Context,
    private val rootView: View,
    private val repository: LiveEventsRepository,
    private val thumbLoader: ThumbLoader,
    private val manifestUrlsProvider: () -> List<String>,
    private val channelsProvider: () -> List<Channel> = { emptyList() },
    private val isPortraitProvider: () -> Boolean,
    private val onEventsLoaded: (List<LiveEvent>) -> Unit = {},
    private val onEventWatch: (LiveEvent) -> Unit,
    private val onOpenSports: () -> Unit,
    private val onOpenTvGuide: () -> Unit,
    private val onOpenSearch: () -> Unit,
    private val onClose: () -> Unit
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val updatedFmt = SimpleDateFormat("hh:mm a", Locale.getDefault())

    private val leftRail: View = rootView.findViewById(R.id.eventsLeftRail)
    private val railBtnEvents: TextView = rootView.findViewById(R.id.railBtnEvents)
    private val railBtnSports: TextView = rootView.findViewById(R.id.railBtnSports)
    private val railBtnTvChannels: TextView = rootView.findViewById(R.id.railBtnTvChannels)
    private val railBtnSearch: TextView = rootView.findViewById(R.id.railBtnSearch)
    private val railBtnRefresh: TextView = rootView.findViewById(R.id.railBtnRefresh)

    private val eventsUpdatedHint: TextView = rootView.findViewById(R.id.eventsUpdatedHint)
    private val portraitEvSearchBtn: TextView = rootView.findViewById(R.id.portraitEvSearchBtn)
    private val filterChipsRow: LinearLayout = rootView.findViewById(R.id.eventsFilterChipsRow)
    private val sectionsRecycler: RecyclerView = rootView.findViewById(R.id.eventsSectionsRecycler)
    private val emptyText: TextView = rootView.findViewById(R.id.eventsEmptyText)

    private val bottomNav: View = rootView.findViewById(R.id.portraitEvBottomNav)
    private val bottomBtnEvents: TextView = rootView.findViewById(R.id.bottomBtnEvents)
    private val bottomBtnSports: TextView = rootView.findViewById(R.id.bottomBtnSports)
    private val bottomBtnTv: TextView = rootView.findViewById(R.id.bottomBtnTv)

    private val sectionAdapter = LiveEventSectionAdapter(thumbLoader, channelsProvider) { onEventWatch(it) }
    private val chipViews = LinkedHashMap<LiveEventFilter, TextView>()

    private var allEvents: List<LiveEvent> = emptyList()
    private var activeFilter: LiveEventFilter = LiveEventFilter.ALL
    private var lastFetchMs: Long = 0L
    private var accentColor: Int = Color.parseColor("#0A84FF")
    private var liquidGlass: Boolean = true
    private var isVisible: Boolean = false
    private var isFetching: Boolean = false

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!isVisible) return
            sectionAdapter.refreshCountdowns()
            mainHandler.postDelayed(this, 1_000L)
        }
    }

    private val autoRefreshRunnable = object : Runnable {
        override fun run() {
            if (!isVisible) return
            refreshAsync(force = true)
            mainHandler.postDelayed(this, LiveEventsRepository.AUTO_REFRESH_INTERVAL_MS)
        }
    }

    init {
        sectionsRecycler.layoutManager = LinearLayoutManager(context)
        sectionsRecycler.itemAnimator = null
        sectionsRecycler.adapter = sectionAdapter

        railBtnEvents.setOnClickListener { setFilter(LiveEventFilter.ALL) }
        railBtnSports.setOnClickListener { onOpenSports() }
        railBtnTvChannels.setOnClickListener { onOpenTvGuide() }
        railBtnSearch.setOnClickListener { onOpenSearch() }
        railBtnRefresh.setOnClickListener { refreshAsync(force = true) }

        portraitEvSearchBtn.setOnClickListener { onOpenSearch() }
        bottomBtnEvents.setOnClickListener { setFilter(LiveEventFilter.ALL) }
        bottomBtnSports.setOnClickListener { onOpenSports() }
        bottomBtnTv.setOnClickListener { onOpenTvGuide() }

        buildFilterChips()
        applyTheme(liquidGlass, accentColor)
    }

    private fun buildFilterChips() {
        val d = context.resources.displayMetrics.density
        filterChipsRow.removeAllViews()
        chipViews.clear()
        val filters = listOf(
            LiveEventFilter.ALL,
            LiveEventFilter.LIVE,
            LiveEventFilter.TODAY,
            LiveEventFilter.CRICKET,
            LiveEventFilter.FOOTBALL,
            LiveEventFilter.BASKETBALL,
            LiveEventFilter.MMA
        )
        for (f in filters) {
            val tv = TextView(context).apply {
                text = f.label
                gravity = Gravity.CENTER
                includeFontPadding = false
                maxLines = 1
                textSize = 13f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                // Zero vertical padding + generous height so text descenders (e.g. 'y' in Today) never clip
                setPadding((18f * d).toInt(), 0, (18f * d).toInt(), 0)
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    (36f * d).toInt()
                ).apply {
                    marginEnd = (8f * d).toInt()
                }
                setOnClickListener { setFilter(f) }
            }
            chipViews[f] = tv
            filterChipsRow.addView(tv)
        }
    }

    fun applyTheme(liquidGlassEnabled: Boolean, accent: Int) {
        liquidGlass = liquidGlassEnabled
        accentColor = accent
        if (liquidGlass) {
            rootView.setBackgroundResource(R.drawable.bg_events_backdrop)
        } else {
            rootView.setBackgroundColor(Color.parseColor("#F0070A0E"))
        }
        styleNavButtons()
        styleFilterChips()
    }

    private fun styleNavButtons() {
        val d = context.resources.displayMetrics.density
        val r = 20f * d
        val activeBg = AccentStyler.pillBackground(Color.parseColor("#F1F5F9"), r, Color.parseColor("#F1F5F9"), liquidGlass)
        val idleBg = AccentStyler.pillBackground(accentColor, r, Color.parseColor("#24FFFFFF"), liquidGlass)
        val activeText = Color.parseColor("#0B0E13")
        val idleText = AccentStyler.pillTextColor(accentColor, Color.WHITE)

        listOf(railBtnEvents, bottomBtnEvents).forEach {
            it.background = activeBg.constantState?.newDrawable()?.mutate() ?: activeBg
            it.setTextColor(activeText)
        }
        listOf(railBtnSports, railBtnTvChannels, railBtnSearch, railBtnRefresh, portraitEvSearchBtn, bottomBtnSports, bottomBtnTv).forEach {
            it.background = idleBg.constantState?.newDrawable()?.mutate() ?: idleBg
            it.setTextColor(idleText)
        }
    }

    private fun styleFilterChips() {
        val d = context.resources.displayMetrics.density
        val r = 18f * d
        for ((f, tv) in chipViews) {
            if (activeFilter == f) {
                val focused = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = r
                    setColor(Color.WHITE)
                    setStroke(2, accentColor)
                }
                val normal = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = r
                    setColor(Color.parseColor("#F1F5F9"))
                }
                tv.background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_focused), focused)
                    addState(intArrayOf(), normal)
                }
                tv.setTextColor(Color.parseColor("#0B0E13"))
            } else {
                tv.background = AccentStyler.pillBackground(
                    accentColor = accentColor,
                    radiusPx = r,
                    normalColor = Color.parseColor("#26FFFFFF"),
                    liquidGlass = liquidGlass
                )
                tv.setTextColor(AccentStyler.pillTextColor(accentColor, Color.WHITE))
            }
        }
    }

    fun show() {
        isVisible = true
        rootView.visibility = View.VISIBLE
        syncOrientationLayout()

        if (allEvents.isEmpty()) {
            allEvents = repository.loadCached()
        }
        renderSections()

        val stale = (System.currentTimeMillis() - lastFetchMs) >= LiveEventsRepository.AUTO_REFRESH_INTERVAL_MS
        if (allEvents.isEmpty() || stale) {
            refreshAsync(force = true)
        }

        mainHandler.removeCallbacks(tickRunnable)
        mainHandler.postDelayed(tickRunnable, 1_000L)
        mainHandler.removeCallbacks(autoRefreshRunnable)
        mainHandler.postDelayed(autoRefreshRunnable, LiveEventsRepository.AUTO_REFRESH_INTERVAL_MS)

        if (!isPortraitProvider()) {
            sectionsRecycler.post {
                if (!isVisible) return@post
                val firstSection = sectionsRecycler.findViewHolderForAdapterPosition(0)?.itemView
                val childRv = firstSection?.findViewById<RecyclerView>(R.id.sectionRecycler)
                childRv?.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                    ?: railBtnEvents.requestFocus()
            }
        }
    }

    fun hide() {
        isVisible = false
        rootView.visibility = View.GONE
        mainHandler.removeCallbacks(tickRunnable)
        mainHandler.removeCallbacks(autoRefreshRunnable)
    }

    fun syncOrientationLayout() {
        val portrait = isPortraitProvider()
        leftRail.visibility = if (portrait) View.GONE else View.VISIBLE
        bottomNav.visibility = if (portrait) View.VISIBLE else View.GONE
        portraitEvSearchBtn.visibility = if (portrait) View.VISIBLE else View.GONE
    }

    fun handleBack(): Boolean {
        onClose()
        return true
    }

    private fun setFilter(filter: LiveEventFilter) {
        activeFilter = filter
        styleFilterChips()
        renderSections()
    }

    fun invalidateAndRefresh(forceFetchNow: Boolean = false) {
        allEvents = emptyList()
        lastFetchMs = 0L
        repository.clearCache()
        if (isVisible) {
            renderSections()
            refreshAsync(force = true)
        } else if (forceFetchNow) {
            refreshAsync(force = true)
        }
    }

    fun refreshAsync(force: Boolean = false) {
        if (isFetching) return
        if (!force && (System.currentTimeMillis() - lastFetchMs) < 20_000L) return
        isFetching = true
        eventsUpdatedHint.text = "Updating..."
        ioExecutor.execute {
            val fresh = repository.fetchManifestLiveEventsOnly(manifestUrls = manifestUrlsProvider())
            mainHandler.post {
                isFetching = false
                lastFetchMs = System.currentTimeMillis()
                if (fresh.isNotEmpty()) {
                    allEvents = fresh
                } else {
                    allEvents = emptyList()
                }
                onEventsLoaded(allEvents)
                eventsUpdatedHint.text = "Updated ${updatedFmt.format(Date(lastFetchMs))}"
                if (isVisible) {
                    renderSections()
                }
            }
        }
    }

    private fun renderSections() {
        val nowMs = System.currentTimeMillis()
        val filtered = LiveEventsRepository.filterEvents(allEvents, activeFilter, nowMs)
        val sections = LiveEventsRepository.groupIntoSections(filtered)

        if (sections.isEmpty()) {
            sectionsRecycler.visibility = View.GONE
            emptyText.visibility = View.VISIBLE
            emptyText.text = if (isFetching) "Loading live events..." else "No matching live events right now"
        } else {
            emptyText.visibility = View.GONE
            sectionsRecycler.visibility = View.VISIBLE
            sectionAdapter.submitSections(sections)
        }
    }

    fun release() {
        hide()
        ioExecutor.shutdownNow()
    }
}
