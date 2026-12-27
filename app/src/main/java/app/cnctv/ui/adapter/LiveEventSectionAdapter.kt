package app.cnctv.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.cnctv.R
import app.cnctv.data.events.LiveEvent
import app.cnctv.data.events.LiveEventSection
import app.cnctv.data.model.Channel
import app.cnctv.ui.image.ThumbLoader

class LiveEventSectionAdapter(
    private val thumbLoader: ThumbLoader,
    private val channelsProvider: () -> List<Channel> = { emptyList() },
    private val onEventClick: (LiveEvent) -> Unit
) : RecyclerView.Adapter<LiveEventSectionAdapter.SectionVH>() {

    private var sections: List<LiveEventSection> = emptyList()
    private val sharedPool = RecyclerView.RecycledViewPool()
    private val childAdapters = ArrayList<LiveEventAdapter>()

    fun submitSections(list: List<LiveEventSection>) {
        sections = list
        notifyDataSetChanged()
    }

    fun refreshCountdowns() {
        for (adapter in childAdapters) {
            adapter.refreshCountdowns()
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SectionVH {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_live_event_section, parent, false)
        val rv = view.findViewById<RecyclerView>(R.id.sectionRecycler)
        rv.layoutManager = LinearLayoutManager(parent.context, LinearLayoutManager.HORIZONTAL, false)
        rv.setRecycledViewPool(sharedPool)
        rv.setHasFixedSize(false)
        rv.itemAnimator = null
        val childAdapter = LiveEventAdapter(
            thumbLoader = thumbLoader,
            channelsProvider = channelsProvider,
            onEventClick = onEventClick
        )
        rv.adapter = childAdapter
        childAdapters.add(childAdapter)
        return SectionVH(view, childAdapter)
    }

    override fun getItemCount(): Int = sections.size

    override fun onBindViewHolder(holder: SectionVH, position: Int) {
        val section = sections[position]
        holder.title.text = section.title
        holder.countBadge.text = section.events.size.toString()
        holder.childAdapter.submitList(section.events)
    }

    class SectionVH(
        itemView: View,
        val childAdapter: LiveEventAdapter
    ) : RecyclerView.ViewHolder(itemView) {
        val title: TextView = itemView.findViewById(R.id.sectionTitle)
        val countBadge: TextView = itemView.findViewById(R.id.sectionCountBadge)
    }
}
