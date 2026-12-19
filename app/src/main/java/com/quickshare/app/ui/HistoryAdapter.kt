package com.quickshare.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.quickshare.app.databinding.ItemHistoryBinding
import com.quickshare.app.model.HistoryItem
import com.quickshare.app.util.NetworkUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryAdapter(
    private val items: MutableList<HistoryItem>,
    private val onClick: (HistoryItem) -> Unit
) : RecyclerView.Adapter<HistoryAdapter.VH>() {

    private val fmt = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())

    class VH(val b: ItemHistoryBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        return VH(ItemHistoryBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val h = items[position]
        holder.b.tvHistName.text = h.name
        holder.b.tvHistMeta.text = "${NetworkUtils.formatBytes(h.size)} • ${h.peerName} • ${fmt.format(Date(h.timestamp))}"
        holder.b.tvHistDir.text = if (h.isIncoming) "وارد" else "صادر"
        holder.b.root.setOnClickListener { onClick(h) }
    }
}
