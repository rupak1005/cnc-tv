package app.cnctv.ui.adapter

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.recyclerview.widget.RecyclerView
import app.cnctv.R
import app.cnctv.ui.AccentStyler

data class MenuItem(
    val id: String,
    val title: String,
    @DrawableRes val iconRes: Int,
    val countLabel: String = ""
)

class MenuAdapter(
    private val onItemClick: (MenuItem) -> Unit
) : RecyclerView.Adapter<MenuAdapter.Holder>() {

    private var items: List<MenuItem> = emptyList()
    private var accentColor: Int = Color.parseColor("#0A84FF")
    private var liquidGlass: Boolean = true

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

    fun submitList(newItems: List<MenuItem>) {
        val oldItems = items
        items = newItems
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
            .inflate(R.layout.item_menu_row, parent, false)
        return Holder(view).apply {
            itemView.setOnClickListener { boundItem?.let(onItemClick) }
        }
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.boundItem = item
        if (holder.boundAccent != accentColor || holder.boundGlass != liquidGlass) {
            holder.boundAccent = accentColor
            holder.boundGlass = liquidGlass
            val r = 24f * holder.itemView.resources.displayMetrics.density
            holder.itemView.background = AccentStyler.pillBackground(accentColor, r, liquidGlass = liquidGlass)
            val tint = AccentStyler.pillTextColor(accentColor)
            holder.title.setTextColor(tint)
            holder.icon.imageTintList = tint
            holder.count.setTextColor(AccentStyler.pillTextColor(accentColor, Color.parseColor("#99FFFFFF")))
        }
        holder.icon.setImageResource(item.iconRes)
        holder.title.text = item.title
        holder.count.text = item.countLabel
        holder.count.visibility = if (item.countLabel.isEmpty()) View.GONE else View.VISIBLE
    }

    override fun getItemCount(): Int = items.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        var boundItem: MenuItem? = null
        var boundAccent: Int = Int.MIN_VALUE
        var boundGlass: Boolean = false
        val icon: ImageView = view.findViewById(R.id.menuItemIcon)
        val title: TextView = view.findViewById(R.id.menuItemTitle)
        val count: TextView = view.findViewById(R.id.menuItemCount)
    }
}
