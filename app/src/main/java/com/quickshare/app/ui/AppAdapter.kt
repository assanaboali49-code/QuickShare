package com.quickshare.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.quickshare.app.databinding.ItemAppBinding
import com.quickshare.app.model.AppInfoItem
import com.quickshare.app.util.NetworkUtils

class AppAdapter(
    private var items: List<AppInfoItem>
) : RecyclerView.Adapter<AppAdapter.VH>() {

    class VH(val b: ItemAppBinding) : RecyclerView.ViewHolder(b.root)

    fun update(newItems: List<AppInfoItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        return VH(ItemAppBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val app = items[position]
        holder.b.tvAppName.text = app.label
        holder.b.tvAppSize.text = NetworkUtils.formatBytes(app.size)
        if (app.icon != null) holder.b.ivAppIcon.setImageDrawable(app.icon)
        holder.b.cbApp.setOnCheckedChangeListener(null)
        holder.b.cbApp.isChecked = app.selected
        holder.b.cbApp.setOnCheckedChangeListener { _, checked -> app.selected = checked }
        holder.b.root.setOnClickListener {
            app.selected = !app.selected
            holder.b.cbApp.isChecked = app.selected
        }
    }
}
