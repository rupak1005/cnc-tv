package app.cnctv.ui.adapter

import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import app.cnctv.R
import app.cnctv.data.events.LiveEvent
import app.cnctv.data.events.LiveEventState
import app.cnctv.data.events.LiveEventsRepository
import app.cnctv.data.model.Channel
import app.cnctv.ui.image.ThumbLoader

class LiveEventAdapter(
    private val thumbLoader: ThumbLoader,
    private val channelsProvider: () -> List<Channel> = { emptyList() },
    private val showProviderBadge: Boolean = false,
    private val compactWidthDp: Int = 216,
    private val onEventClick: (LiveEvent) -> Unit
) : RecyclerView.Adapter<LiveEventAdapter.VH>() {

    private var items: List<LiveEvent> = emptyList()
    private val badgeCache = HashMap<String, GradientDrawable>()
    private val splitBgCache = HashMap<String, GradientDrawable>()

    fun submitList(list: List<LiveEvent>) {
        items = list
        notifyDataSetChanged()
    }

    fun refreshCountdowns() {
        if (items.isNotEmpty()) {
            notifyItemRangeChanged(0, items.size, PAYLOAD_TICK)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_live_event_poster_card, parent, false)
        val d = parent.resources.displayMetrics.density
        val cornerPx = 14f * d
        val frame = view.findViewById<View>(R.id.eventPosterFrame)
        if (compactWidthDp != 216) {
            val w = (compactWidthDp * d).toInt()
            val h = ((compactWidthDp * 9f / 16f) * d).toInt()
            (view.layoutParams as? RecyclerView.LayoutParams)?.let { lp ->
                lp.width = w
                view.layoutParams = lp
            }
            frame.layoutParams = frame.layoutParams.apply {
                width = w
                height = h
            }
        }
        // Strictly clip poster image + fallback gradient inside the rounded card corners
        frame.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, cornerPx)
            }
        }
        frame.clipToOutline = true
        return VH(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val ev = items[position]
        val d = holder.itemView.resources.displayMetrics.density
        val title = if (ev.awayName.isNotBlank() && ev.awayName != ev.sport) {
            "${ev.homeName} vs ${ev.awayName}"
        } else {
            ev.homeName
        }

        holder.captionTitle.text = title
        when (ev.state) {
            LiveEventState.LIVE -> {
                holder.statusDot.text = "●"
                holder.statusDot.setTextColor(Color.parseColor("#FF3B30"))
            }
            LiveEventState.UPCOMING -> {
                holder.statusDot.text = "→"
                holder.statusDot.setTextColor(Color.parseColor("#38BDF8"))
            }
            LiveEventState.FINAL -> {
                holder.statusDot.text = "✓"
                holder.statusDot.setTextColor(Color.parseColor("#94A3B8"))
            }
        }

        if (showProviderBadge) {
            val prov = ev.sources.firstOrNull()?.provider
                ?.removeSuffix("LiveEvents")
                ?.removeSuffix("Provider")
                .orEmpty()
                .ifBlank { ev.sectionTitle.removeSuffix(" Live Events").trim() }
            if (prov.isNotBlank()) {
                holder.providerBadge.visibility = View.VISIBLE
                holder.providerBadge.text = prov
            } else {
                holder.providerBadge.visibility = View.GONE
            }
        } else {
            holder.providerBadge.visibility = View.GONE
        }

        if (ev.sources.size > 1) {
            holder.linksCount.visibility = View.VISIBLE
            holder.linksCount.text = "${ev.sources.size}L"
        } else {
            holder.linksCount.visibility = View.GONE
        }

        // Bind fallback split-gradient VS card underneath artwork
        holder.fallbackBox.background = splitGradient(ev.homeColorHex, ev.awayColorHex, 14f * d)
        holder.fallbackLeague.text = ev.league.uppercase()
        holder.homeBadge.text = ev.homeAbbr
        holder.homeBadge.background = circleBadge(ev.homeColorHex)
        holder.homeName.text = ev.homeName
        holder.awayBadge.text = ev.awayAbbr
        holder.awayBadge.background = circleBadge(ev.awayColorHex)
        holder.awayName.text = ev.awayName
        bindStatus(holder, ev)

        // Load actual artwork poster (e.g. card.cncverse.dpdns.org flags/VS banner) over the fallback
        if (ev.posterUrl.isNotBlank()) {
            holder.posterImage.visibility = View.VISIBLE
            holder.fallbackBox.visibility = View.VISIBLE
            thumbLoader.load(
                imageView = holder.posterImage,
                url = ev.posterUrl,
                reqWidth = 432,
                reqHeight = 244,
                showPlaceholder = false,
                autoFit = true,
                fallbackBgColor = Color.TRANSPARENT,
                logoPaddingPx = (8f * d).toInt(),
                onResult = { loaded ->
                    holder.fallbackBox.visibility = if (loaded) View.INVISIBLE else View.VISIBLE
                }
            )
        } else {
            holder.posterImage.tag = null
            holder.posterImage.setImageDrawable(null)
            holder.posterImage.setBackgroundColor(Color.TRANSPARENT)
            holder.posterImage.visibility = View.GONE
            holder.fallbackBox.visibility = View.VISIBLE
        }

        holder.root.setOnClickListener { onEventClick(ev) }
        holder.root.setOnFocusChangeListener { v, hasFocus ->
            holder.posterFrame.isSelected = hasFocus
            v.animate().cancel()
            v.animate()
                .scaleX(if (hasFocus) 1.06f else 1f)
                .scaleY(if (hasFocus) 1.06f else 1f)
                .setDuration(120L)
                .start()
            v.elevation = if (hasFocus) 14f else 0f
            holder.captionTitle.setTextColor(
                if (hasFocus) Color.WHITE else Color.parseColor("#D9FFFFFF")
            )
        }
    }

    override fun onBindViewHolder(holder: VH, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains(PAYLOAD_TICK)) {
            bindStatus(holder, items[position])
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    private fun bindStatus(holder: VH, ev: LiveEvent) {
        val nowMs = System.currentTimeMillis()
        when (ev.state) {
            LiveEventState.LIVE -> {
                holder.fallbackState.text = "● LIVE"
                holder.fallbackState.setTextColor(Color.parseColor("#FF6B81"))
                holder.fallbackTime.text = LiveEventsRepository.formatCountdown(ev, nowMs)
            }
            LiveEventState.UPCOMING -> {
                holder.fallbackState.text = "● UPCOMING"
                holder.fallbackState.setTextColor(Color.parseColor("#C4B5FD"))
                holder.fallbackTime.text = LiveEventsRepository.formatStartTime(ev.startTimeMs)
            }
            LiveEventState.FINAL -> {
                holder.fallbackState.text = "ENDED"
                holder.fallbackState.setTextColor(Color.parseColor("#CBD5E1"))
                holder.fallbackTime.text = ev.statusDetail.ifBlank { "FT" }
            }
        }
    }

    private fun circleBadge(hex: String): GradientDrawable {
        badgeCache[hex]?.let { return it }
        val color = parseSafeColor(hex, "#1E3A8A")
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(2, Color.parseColor("#CCFFFFFF"))
        }.also {
            if (badgeCache.size > 64) badgeCache.clear()
            badgeCache[hex] = it
        }
    }

    private fun splitGradient(leftHex: String, rightHex: String, radiusPx: Float): GradientDrawable {
        val key = "$leftHex|$rightHex|${radiusPx.toInt()}"
        splitBgCache[key]?.let { return it }
        val cLeft = parseSafeColor(leftHex, "#1E3A8A")
        val cRight = parseSafeColor(rightHex, "#0F766E")
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(darken(cLeft, 0.25f), Color.parseColor("#111827"), darken(cRight, 0.25f))
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
        }.also {
            if (splitBgCache.size > 64) splitBgCache.clear()
            splitBgCache[key] = it
        }
    }

    private fun parseSafeColor(hex: String, fallback: String): Int = try {
        Color.parseColor(hex)
    } catch (_: Exception) {
        Color.parseColor(fallback)
    }

    private fun darken(color: Int, factor: Float): Int = Color.argb(
        255,
        (Color.red(color) * (1f - factor)).toInt().coerceIn(0, 255),
        (Color.green(color) * (1f - factor)).toInt().coerceIn(0, 255),
        (Color.blue(color) * (1f - factor)).toInt().coerceIn(0, 255)
    )

    class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val root: View = itemView.findViewById(R.id.eventCardRoot)
        val posterFrame: View = itemView.findViewById(R.id.eventPosterFrame)
        val fallbackBox: View = itemView.findViewById(R.id.eventFallbackBox)
        val fallbackState: TextView = itemView.findViewById(R.id.eventFallbackState)
        val fallbackTime: TextView = itemView.findViewById(R.id.eventFallbackTime)
        val fallbackLeague: TextView = itemView.findViewById(R.id.eventFallbackLeague)
        val homeBadge: TextView = itemView.findViewById(R.id.eventHomeBadge)
        val homeName: TextView = itemView.findViewById(R.id.eventHomeName)
        val awayBadge: TextView = itemView.findViewById(R.id.eventAwayBadge)
        val awayName: TextView = itemView.findViewById(R.id.eventAwayName)
        val posterImage: ImageView = itemView.findViewById(R.id.eventPosterImage)
        val providerBadge: TextView = itemView.findViewById(R.id.eventProviderBadge)
        val linksCount: TextView = itemView.findViewById(R.id.eventLinksCount)
        val statusDot: TextView = itemView.findViewById(R.id.eventStatusDot)
        val captionTitle: TextView = itemView.findViewById(R.id.eventCaptionTitle)
    }

    companion object {
        private const val PAYLOAD_TICK = "tick"
    }
}
