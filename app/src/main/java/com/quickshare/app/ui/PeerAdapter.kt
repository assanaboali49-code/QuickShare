package com.quickshare.app.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.quickshare.app.databinding.ItemPeerBinding
import com.quickshare.app.model.PeerDevice

class PeerAdapter(
    private val items: MutableList<PeerDevice>,
    private val onWifiDirectClick: (PeerDevice) -> Unit
) : RecyclerView.Adapter<PeerAdapter.VH>() {

    class VH(val b: ItemPeerBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        return VH(ItemPeerBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val peer = items[position]
        holder.b.tvPeerName.text = peer.name
        holder.b.tvPeerSub.text = if (peer.isWifiDirect && peer.ip.isEmpty()) peer.p2pAddress else peer.ip
        holder.b.tvPeerType.text = if (peer.isWifiDirect) "Wi-Fi Direct" else "Wi-Fi"
        holder.b.cbPeerSelected.setOnCheckedChangeListener(null)
        holder.b.cbPeerSelected.isChecked = peer.selected
        holder.b.cbPeerSelected.setOnCheckedChangeListener { _, checked -> peer.selected = checked }
        holder.b.root.setOnClickListener {
            if (peer.isWifiDirect && peer.ip.isEmpty()) {
                onWifiDirectClick(peer)
            } else {
                peer.selected = !peer.selected
                holder.b.cbPeerSelected.isChecked = peer.selected
            }
        }
    }
}
