package app.cnctv.ui.adapter

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.cnctv.R
import app.cnctv.data.model.Channel
import app.cnctv.ui.AccentStyler
import app.cnctv.ui.ChannelZapNavigator
import app.cnctv.ui.image.ThumbLoader

class ChannelAdapter(
    private val thumbLoader: ThumbLoader,
    private val onChannelClick: (Channel) -> Unit,
    private val onChannelLongClick: (Channel) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.Holder>() {

    private var channels: List<Channel> = emptyList()
    private var playingNormalizedName: String? = null
    private var favourites: Set<String> = emptySet()
    private var accentColor: Int = Color.parseColor("#0A84FF")
    private var liquidGlass: Boolean = true
    private var infiniteScroll: Boolean = false
    private var attachedRecyclerView: RecyclerView? = null
    private val metaCache = java.util.IdentityHashMap<Channel, BoundRowMeta>()

    private class BoundRowMeta(val numberText: String, val metaText: String, val linksText: String?)

    init {
        setHasStableIds(true)
    }

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        attachedRecyclerView = recyclerView
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        if (attachedRecyclerView === recyclerView) {
            attachedRecyclerView = null
        }
        super.onDetachedFromRecyclerView(recyclerView)
    }

    private fun isInfiniteActive(): Boolean = infiniteScroll && channels.size > 1

    private fun channelAt(position: Int): Channel =
        channels[if (isInfiniteActive()) ChannelZapNavigator.circularIndex(position, channels.size) else position]

    override fun getItemId(position: Int): Long {
        if (isInfiniteActive()) return position.toLong()
        return channels.getOrNull(position)?.normalizedName?.hashCode()?.toLong() ?: RecyclerView.NO_ID
    }

    fun anchorPositionFor(current: Channel?): Int {
        if (channels.isEmpty()) return 0
        val idx = ChannelZapNavigator.nearestIndexForChannel(channels, current)
        return if (isInfiniteActive()) {
            ChannelZapNavigator.centerAnchorPosition(channels.size, idx)
        } else {
            idx
        }
    }

    fun setAccentColor(color: Int) {
        if (accentColor == color) return
        accentColor = color
        notifyDataSetChanged()
    }

    fun setLiquidGlass(enabled: Boolean) {
        if (liquidGlass == enabled) return
        liquidGlass = enabled
        notifyDataSetChanged()
    }

    fun submit(
        newChannels: List<Channel>,
        playingName: String?,
        favSet: Set<String>,
        infiniteScroll: Boolean = false
    ) {
        val oldChannels = channels
        val oldPlaying = playingNormalizedName
        val oldFavs = favourites
        val wasInfinite = isInfiniteActive()
        val nowInfinite = infiniteScroll && newChannels.size > 1

        channels = newChannels
        playingNormalizedName = playingName
        favourites = favSet
        this.infiniteScroll = nowInfinite
        metaCache.clear()

        if (!wasInfinite && !nowInfinite && oldChannels.isNotEmpty() && newChannels.isNotEmpty() &&
            oldChannels.size <= DIFF_LIMIT && newChannels.size <= DIFF_LIMIT
        ) {
            val diff = androidx.recyclerview.widget.DiffUtil.calculateDiff(
                object : androidx.recyclerview.widget.DiffUtil.Callback() {
                    override fun getOldListSize(): Int = oldChannels.size
                    override fun getNewListSize(): Int = newChannels.size
                    override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                        oldChannels[oldItemPosition].normalizedName == newChannels[newItemPosition].normalizedName
                    override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                        val o = oldChannels[oldItemPosition]
                        val n = newChannels[newItemPosition]
                        if (o.number != n.number || o.name != n.name || o.category != n.category ||
                            o.isHd != n.isHd || o.poster != n.poster || o.languages != n.languages ||
                            o.sources.size != n.sources.size
                        ) return false
                        val playingSame = (o.normalizedName == oldPlaying) == (n.normalizedName == playingName)
                        val favSame = (o.normalizedName in oldFavs) == (n.normalizedName in favSet)
                        return playingSame && favSame
                    }
                },
                /* detectMoves = */ false
            )
            diff.dispatchUpdatesTo(this)
            return
        }
        notifyDataSetChanged()
    }

    fun updateState(playingName: String?, favSet: Set<String>) {
        playingNormalizedName = playingName
        favourites = favSet
        if (channels.isEmpty()) return
        if (isInfiniteActive()) {
            val lm = attachedRecyclerView?.layoutManager as? LinearLayoutManager
            if (lm != null) {
                val first = lm.findFirstVisibleItemPosition()
                val last = lm.findLastVisibleItemPosition()
                val total = itemCount
                if (first >= 0 && last >= first && total > 0) {
                    val start = (first - 4).coerceAtLeast(0)
                    val end = (last + 4).coerceAtMost(total - 1)
                    notifyItemRangeChanged(start, end - start + 1, PAYLOAD_STATE)
                    return
                }
            }
            notifyDataSetChanged()
        } else {
            notifyItemRangeChanged(0, channels.size, PAYLOAD_STATE)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_channel_row, parent, false)
        return Holder(view).also { holder ->
            AccentStyler.applyRoundedPosterClip(holder.thumb, radiusDp = 9f)
            holder.itemView.setOnClickListener {
                holder.boundChannel?.let(onChannelClick)
            }
            holder.itemView.setOnLongClickListener {
                val ch = holder.boundChannel ?: return@setOnLongClickListener false
                onChannelLongClick(ch)
                true
            }
            holder.favIcon.setOnClickListener {
                holder.boundChannel?.let(onChannelLongClick)
            }
        }
    }

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.contains(PAYLOAD_STATE)) {
            val ch = channelAt(position)
            holder.boundChannel = ch
            holder.liveDot.visibility =
                if (ch.normalizedName == playingNormalizedName) View.VISIBLE else View.INVISIBLE
            holder.favIcon.visibility =
                if (ch.normalizedName in favourites) View.VISIBLE else View.GONE
            return
        }
        onBindViewHolder(holder, position)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val ch = channelAt(position)
        holder.boundChannel = ch
        if (holder.boundAccent != accentColor || holder.boundGlass != liquidGlass) {
            holder.boundAccent = accentColor
            holder.boundGlass = liquidGlass
            val r = 12f * holder.itemView.resources.displayMetrics.density
            holder.itemView.background = AccentStyler.pillBackground(
                accentColor,
                r,
                Color.parseColor(if (liquidGlass) "#22FFFFFF" else "#1EFFFFFF"),
                liquidGlass = liquidGlass
            )
            holder.name.setTextColor(AccentStyler.pillTextColor(accentColor))
            holder.number.setTextColor(AccentStyler.pillTextColor(accentColor, Color.parseColor("#B8FFFFFF")))
            holder.meta.setTextColor(AccentStyler.pillTextColor(accentColor, Color.parseColor("#99FFFFFF")))
        }

        val rowMeta = metaCache[ch] ?: run {
            val linkCount = ch.sources.sumOf { it.streams.size }.coerceAtLeast(ch.sources.size)
            BoundRowMeta(
                numberText = ch.number.toString(),
                metaText = "${ch.category} • ${ch.languages.joinToString(", ")}",
                linksText = if (linkCount > 1) "$linkCount Links" else null
            ).also { metaCache[ch] = it }
        }

        holder.number.text = rowMeta.numberText
        holder.name.text = ch.name
        holder.meta.text = rowMeta.metaText
        if (rowMeta.linksText != null) {
            holder.linksBadge.text = rowMeta.linksText
            holder.linksBadge.visibility = View.VISIBLE
        } else {
            holder.linksBadge.visibility = View.GONE
        }
        holder.hdBadge.visibility = if (ch.isHd) View.VISIBLE else View.GONE
        holder.liveDot.visibility =
            if (ch.normalizedName == playingNormalizedName) View.VISIBLE else View.INVISIBLE
        holder.favIcon.visibility =
            if (ch.normalizedName in favourites) View.VISIBLE else View.GONE

        val logoPadPx = (4f * holder.itemView.resources.displayMetrics.density).toInt()
        thumbLoader.load(
            imageView = holder.thumb,
            url = ch.poster,
            reqWidth = 176,
            reqHeight = 100,
            logoPaddingPx = logoPadPx
        )
    }

    override fun getItemCount(): Int =
        if (isInfiniteActive()) ChannelZapNavigator.infiniteItemCount(channels.size) else channels.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        var boundChannel: Channel? = null
        var boundAccent: Int = Int.MIN_VALUE
        var boundGlass: Boolean = false
        val liveDot: View = view.findViewById(R.id.channelLiveDot)
        val number: TextView = view.findViewById(R.id.channelNumber)
        val thumb: ImageView = view.findViewById(R.id.channelThumb)
        val name: TextView = view.findViewById(R.id.channelName)
        val meta: TextView = view.findViewById(R.id.channelMeta)
        val linksBadge: TextView = view.findViewById(R.id.channelLinksBadge)
        val hdBadge: TextView = view.findViewById(R.id.channelHdBadge)
        val favIcon: ImageView = view.findViewById(R.id.channelFavIcon)
    }

    companion object {
        private const val PAYLOAD_STATE = "state"
        private const val DIFF_LIMIT = 2_500
    }
}
