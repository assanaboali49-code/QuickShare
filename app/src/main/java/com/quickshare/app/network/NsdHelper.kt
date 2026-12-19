package com.quickshare.app.network

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.quickshare.app.QuickShareApp
import com.quickshare.app.model.PeerDevice
import com.quickshare.app.util.NetworkUtils

class NsdHelper(
    context: Context,
    private val deviceNameProvider: () -> String,
    private val onPeerFound: (PeerDevice) -> Unit,
    private val onPeerLost: (String) -> Unit
) {
    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var isDiscovering = false
    private var registeredName = ""

    fun registerService(port: Int = QuickShareApp.TRANSFER_PORT) {
        unregisterService()
        val info = NsdServiceInfo().apply {
            serviceName = "QS_${deviceNameProvider().take(24)}"
            serviceType = QuickShareApp.SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                registeredName = serviceInfo.serviceName
            }
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        registrationListener = listener
        try {
            nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {}
    }

    fun startDiscovery() {
        stopDiscovery()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) { isDiscovering = true }
            override fun onServiceFound(service: NsdServiceInfo) {
                if (!service.serviceType.contains("quickshare")) return
                if (service.serviceName == registeredName) return
                try {
                    nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            val ip = serviceInfo.host?.hostAddress ?: return
                            if (ip == NetworkUtils.getLocalIpAddress()) return
                            val displayName = serviceInfo.serviceName.removePrefix("QS_")
                            onPeerFound(
                                PeerDevice(
                                    id = "lan_$ip",
                                    name = displayName,
                                    ip = ip,
                                    port = serviceInfo.port,
                                    isWifiDirect = false
                                )
                            )
                        }
                    })
                } catch (_: Exception) {}
            }
            override fun onServiceLost(service: NsdServiceInfo) {
                onPeerLost(service.serviceName.removePrefix("QS_"))
            }
            override fun onDiscoveryStopped(serviceType: String) { isDiscovering = false }
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { isDiscovering = false }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) { isDiscovering = false }
        }
        discoveryListener = listener
        try {
            nsdManager.discoverServices(QuickShareApp.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {}
    }

    fun stopDiscovery() {
        if (discoveryListener != null && isDiscovering) {
            try { nsdManager.stopServiceDiscovery(discoveryListener) } catch (_: Exception) {}
        }
        isDiscovering = false
        discoveryListener = null
    }

    fun unregisterService() {
        registrationListener?.let {
            try { nsdManager.unregisterService(it) } catch (_: Exception) {}
        }
        registrationListener = null
    }
}
