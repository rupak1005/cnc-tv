package app.cnctv.ui.adapter

import android.graphics.Color
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import app.cnctv.R
import app.cnctv.ui.AccentStyler

data class SimplePillItem(
    val id: String,
    val title: String,
    val value: String = "",
    val detailHint: String = "",
    val checked: Boolean? = null,
    val subtitle: String = "",
    val enabled: Boolean = true
)

class SimplePillAdapter(
    private val onItemClick: (SimplePillItem) -> Unit,
    private val onItemFocused: (SimplePillItem) -> Unit = {},
    private val onItemLongClick: (SimplePillItem) -> Boolean = { false },
    private val onItemKey: (SimplePillItem, Int, KeyEvent) -> Boolean = { _, _, _ -> false }
) : RecyclerView.Adapter<SimplePillAdapter.Holder>() {

    private var items: List<SimplePillItem> = emptyList()
    private var accentColor: Int = Color.parseColor("#0A84FF")
    private var liquidGlass: Boolean = true

    fun setAccentColor(color: Int) {
        if (accentColor == color) return
        accentColor = color
        if (items.isNotEmpty()) {
            notifyItemRangeChanged(0, items.size, PAYLOAD_ACCENT)
        }
    }

    fun setLiquidGlass(enabled: Boolean) {
        if (liquidGlass == enabled) return
        liquidGlass = enabled
        if (items.isNotEmpty()) {
            notifyItemRangeChanged(0, items.size, PAYLOAD_ACCENT)
        }
    }

    fun submitList(newItems: List<SimplePillItem>) {
        val oldItems = items
        items = newItems
        if (oldItems.size == newItems.size && oldItems.indices.all { oldItems[it].id == newItems[it].id }) {
            for (i in newItems.indices) {
                if (oldItems[i] != newItems[i]) {
                    notifyItemChanged(i, PAYLOAD_CONTENT)
                }
            }
            return
        }
        if (oldItems.isEmpty() || newItems.isEmpty()) {
            notifyDataSetChanged()
            return
        }
        val diff = androidx.recyclerview.widget.DiffUtil.calculateDiff(
            object : androidx.recyclerview.widget.DiffUtil.Callback() {
                override fun getOldListSize(): Int = oldItems.size
                override fun getNewListSize(): Int = newItems.size
                override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                    oldItems[oldItemPosition].id == newItems[newItemPosition].id
                override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                    oldItems[oldItemPosition] == newItems[newItemPosition]
            },
            /* detectMoves = */ false
        )
        diff.dispatchUpdatesTo(this)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_simple_pill, parent, false)
        return Holder(view).apply {
            itemView.setOnClickListener { boundItem?.let(onItemClick) }
            itemView.setOnLongClickListener { boundItem?.let(onItemLongClick) ?: false }
            itemView.setOnKeyListener { _, keyCode, event ->
                boundItem?.let { onItemKey(it, keyCode, event) } ?: false
            }
            itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) boundItem?.let(onItemFocused)
            }
        }
    }

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty()) {
            onBindViewHolder(holder, position)
            return
        }
        val item = items[position]
        holder.boundItem = item
        if (payloads.contains(PAYLOAD_ACCENT)) {
            bindColors(holder, item)
        }
        if (payloads.contains(PAYLOAD_CONTENT)) {
            bindContent(holder, item)
        }
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.boundItem = item
        bindColors(holder, item)
        bindContent(holder, item)
    }

    private fun bindColors(holder: Holder, item: SimplePillItem) {
        val r = 24f * holder.itemView.resources.displayMetrics.density
        holder.itemView.background = AccentStyler.pillBackground(accentColor, r, liquidGlass = liquidGlass)
        holder.title.setTextColor(AccentStyler.pillTextColor(accentColor))
        holder.subtitle.setTextColor(AccentStyler.pillTextColor(accentColor, Color.parseColor("#99FFFFFF")))
        holder.value.setTextColor(AccentStyler.pillTextColor(accentColor, Color.parseColor("#CCFFFFFF")))
        if (item.checked != null) {
            holder.checkIcon.imageTintList = AccentStyler.pillTextColor(accentColor)
        }
    }

    private fun bindContent(holder: Holder, item: SimplePillItem) {
        holder.title.text = item.title
        holder.subtitle.text = item.subtitle
        holder.subtitle.visibility = if (item.subtitle.isEmpty()) View.GONE else View.VISIBLE
        val d = holder.itemView.resources.displayMetrics.density
        val padH = (14f * d).toInt()
        val padV = if (item.subtitle.isEmpty()) 0 else (8f * d).toInt()
        holder.itemView.setPadding(padH, padV, padH, padV)
        holder.itemView.alpha = if (item.enabled) 1f else 0.55f
        holder.value.text = item.value
        holder.value.visibility = if (item.value.isEmpty()) View.GONE else View.VISIBLE

        if (item.checked != null) {
            holder.checkIcon.visibility = View.VISIBLE
            holder.checkIcon.setImageResource(
                if (item.checked) R.drawable.ic_checkbox_checked else R.drawable.ic_checkbox_unchecked
            )
            holder.checkIcon.imageTintList = AccentStyler.pillTextColor(accentColor)
        } else {
            holder.checkIcon.visibility = View.GONE
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.simpleTitle)
        val subtitle: TextView = view.findViewById(R.id.simpleSubtitle)
        val value: TextView = view.findViewById(R.id.simpleValue)
        val checkIcon: ImageView = view.findViewById(R.id.simpleCheckIcon)
        var boundItem: SimplePillItem? = null
    }

    companion object {
        private const val PAYLOAD_CONTENT = "content"
        private const val PAYLOAD_ACCENT = "accent"
    }
}
