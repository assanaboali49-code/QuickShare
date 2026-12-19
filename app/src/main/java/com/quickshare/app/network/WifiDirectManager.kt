package com.quickshare.app.network

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import com.quickshare.app.model.PeerDevice

class WifiDirectManager(
    private val context: Context,
    private val onStatus: (String) -> Unit,
    private val onPeersChanged: (List<PeerDevice>) -> Unit,
    private val onConnectedIp: (String) -> Unit
) {
    private val manager = context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? = manager?.initialize(context, context.mainLooper, null)
    private var receiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                    if (state != WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                        onStatus("الواي فاي مغلق — شغّل Wi-Fi لاستخدام Wi-Fi Direct")
                    }
                }
                WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                    manager?.requestPeers(channel) { list ->
                        val peers = list.deviceList.map { d: WifiP2pDevice ->
                            PeerDevice(
                                id = "p2p_${d.deviceAddress}",
                                name = d.deviceName.ifBlank { "جهاز Wi-Fi Direct" },
                                ip = "",
                                isWifiDirect = true,
                                p2pAddress = d.deviceAddress
                            )
                        }
                        onPeersChanged(peers)
                    }
                }
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    manager?.requestConnectionInfo(channel) { info ->
                        if (info.groupFormed && info.groupOwnerAddress != null) {
                            val ownerIp = info.groupOwnerAddress.hostAddress ?: ""
                            if (info.isGroupOwner) {
                                onStatus("متصل Wi-Fi Direct (أنت المستضيف)")
                            } else {
                                onStatus("متصل Wi-Fi Direct: $ownerIp")
                                if (ownerIp.isNotEmpty()) onConnectedIp(ownerIp)
                            }
                        }
                    }
                }
            }
        }
    }

    fun register() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        receiverRegistered = true
    }

    fun unregister() {
        if (!receiverRegistered) return
        try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
        receiverRegistered = false
    }

    @SuppressLint("MissingPermission")
    fun discoverPeers() {
        val mgr = manager ?: run {
            onStatus("الجهاز لا يدعم Wi-Fi Direct")
            return
        }
        mgr.discoverPeers(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = onStatus("جاري البحث عبر Wi-Fi Direct...")
            override fun onFailure(reason: Int) = onStatus("تعذر بدء البحث (كود: $reason)")
        })
    }

    @SuppressLint("MissingPermission")
    fun connect(deviceAddress: String) {
        val mgr = manager ?: return
        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
        }
        mgr.connect(channel, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() = onStatus("تم إرسال طلب الاتصال المباشر...")
            override fun onFailure(reason: Int) = onStatus("فشل الاتصال المباشر (كود: $reason)")
        })
    }

    fun disconnect() {
        manager?.removeGroup(channel, null)
    }
}
