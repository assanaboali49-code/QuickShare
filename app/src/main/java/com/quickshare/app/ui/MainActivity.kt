package com.quickshare.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.quickshare.app.QuickShareApp
import com.quickshare.app.R
import com.quickshare.app.databinding.ActivityMainBinding
import com.quickshare.app.model.HistoryItem
import com.quickshare.app.model.PeerDevice
import com.quickshare.app.model.SharedFileItem
import com.quickshare.app.model.TransferProgress
import com.quickshare.app.network.NsdHelper
import com.quickshare.app.network.TransferClient
import com.quickshare.app.network.TransferServer
import com.quickshare.app.network.WifiDirectManager
import com.quickshare.app.service.TransferService
import com.quickshare.app.util.FileUtils
import com.quickshare.app.util.HistoryManager
import com.quickshare.app.util.NetworkUtils
import com.quickshare.app.util.PrefsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.coroutines.resume

class MainActivity : AppCompatActivity() {

    companion object {
        val pendingFiles = mutableListOf<SharedFileItem>()
    }

    private lateinit var b: ActivityMainBinding
    private lateinit var prefs: PrefsManager
    private lateinit var historyManager: HistoryManager

    private val peers = mutableListOf<PeerDevice>()
    private lateinit var peerAdapter: PeerAdapter

    private val historyItems = mutableListOf<HistoryItem>()
    private lateinit var historyAdapter: HistoryAdapter

    private var nsdHelper: NsdHelper? = null
    private var wifiDirectManager: WifiDirectManager? = null
    private var transferServer: TransferServer? = null

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refreshNetworkBadge()
        startDiscoveryServices()
    }

    private val pickFilesLauncher = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNullOrEmpty()) return@registerForActivityResult
        var added = 0
        uris.forEach { uri ->
            FileUtils.querySharedItem(this, uri)?.let {
                pendingFiles.add(it)
                added++
            }
        }
        updatePendingUi()
        if (added > 0) switchTab(1)
    }

    private val pickFolderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        if (treeUri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) { FileUtils.collectFolderItems(this@MainActivity, treeUri) }
            if (found.isNotEmpty()) {
                pendingFiles.addAll(found)
                updatePendingUi()
                Toast.makeText(this@MainActivity, "تم تجهيز ${found.size} ملف من المجلد", Toast.LENGTH_SHORT).show()
                switchTab(1)
            } else {
                Toast.makeText(this@MainActivity, "المجلد فارغ", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private val pickAppsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        updatePendingUi()
        if (pendingFiles.isNotEmpty()) switchTab(1)
    }

    private val qrScanLauncher = registerForActivityResult(ScanContract()) { result ->
        val raw = result.contents ?: return@registerForActivityResult
        try {
            val obj = JSONObject(raw)
            if (obj.optString("app") == "quickshare") {
                val ip = obj.optString("ip")
                val name = obj.optString("name", ip)
                val port = obj.optInt("port", QuickShareApp.TRANSFER_PORT)
                addOrUpdatePeer(PeerDevice("qr_$ip", name, ip, port, false, selected = true))
                Toast.makeText(this, "تمت إضافة $name", Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(this, "كود QR غير صالح", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        prefs = PrefsManager(this)
        historyManager = HistoryManager(this)

        setupRecyclerViews()
        setupClickListeners()
        loadSettingsUi()
        loadHistory()
        updatePendingUi()
        refreshNetworkBadge()
        requestNeededPermissions()
        startTransferServer()

        if (intent?.getBooleanExtra("open_peers", false) == true) {
            switchTab(1)
        }
    }

    private fun setupRecyclerViews() {
        peerAdapter = PeerAdapter(peers) { p2pPeer ->
            wifiDirectManager?.connect(p2pPeer.p2pAddress)
        }
        b.rvPeers.layoutManager = LinearLayoutManager(this)
        b.rvPeers.adapter = peerAdapter

        historyAdapter = HistoryAdapter(historyItems) { h ->
            FileUtils.openFileUri(this, h.savedUri)
        }
        b.rvHistory.layoutManager = LinearLayoutManager(this)
        b.rvHistory.adapter = historyAdapter
    }

    private fun setupClickListeners() {
        b.tabHome.setOnClickListener { switchTab(0) }
        b.tabPeers.setOnClickListener { switchTab(1) }
        b.tabHistory.setOnClickListener { loadHistory(); switchTab(2) }
        b.tabSettings.setOnClickListener { switchTab(3) }

        b.btnPickFiles.setOnClickListener { pickFilesLauncher.launch(arrayOf("*/*")) }
        b.btnPickFolder.setOnClickListener { pickFolderLauncher.launch(null) }
        b.btnPickApps.setOnClickListener { pickAppsLauncher.launch(Intent(this, AppsPickerActivity::class.java)) }
        b.btnReceiveMode.setOnClickListener { startActivity(Intent(this, QrCodeActivity::class.java)) }
        b.cardWebShare.setOnClickListener { startActivity(Intent(this, WebShareActivity::class.java)) }

        b.btnClearQueue.setOnClickListener {
            pendingFiles.clear()
            updatePendingUi()
        }

        b.cardWifiDirect.setOnClickListener {
            wifiDirectManager?.discoverPeers()
            switchTab(1)
        }

        b.btnRefreshPeers.setOnClickListener {
            refreshNetworkBadge()
            nsdHelper?.startDiscovery()
            wifiDirectManager?.discoverPeers()
            Toast.makeText(this, "جاري تحديث قائمة الأجهزة...", Toast.LENGTH_SHORT).show()
        }

        b.btnScanQr.setOnClickListener {
            val opts = ScanOptions().apply {
                setPrompt("امسح كود QR من جهاز المستقبل")
                setBeepEnabled(false)
                setOrientationLocked(true)
            }
            qrScanLauncher.launch(opts)
        }

        b.btnAddManualIp.setOnClickListener {
            val ip = b.etManualIp.text.toString().trim()
            if (ip.isEmpty() || !ip.contains('.')) {
                Toast.makeText(this, "أدخل عنوان IP صحيح", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            addOrUpdatePeer(PeerDevice("man_$ip", "جهاز ($ip)", ip, QuickShareApp.TRANSFER_PORT, selected = true))
            b.etManualIp.text?.clear()
        }

        b.btnSendToSelected.setOnClickListener { sendQueuedFilesToSelectedPeers() }

        b.btnClearHistory.setOnClickListener {
            historyManager.clear()
            loadHistory()
        }

        b.btnSaveSettings.setOnClickListener {
            prefs.deviceName = b.etDeviceName.text.toString().ifBlank { prefs.deviceName }
            prefs.quickSave = b.switchQuickSave.isChecked
            prefs.pinEnabled = b.switchPinEnabled.isChecked
            prefs.pinCode = b.etPinCode.text.toString()
            nsdHelper?.registerService(QuickShareApp.TRANSFER_PORT)
            Toast.makeText(this, "تم حفظ الإعدادات", Toast.LENGTH_SHORT).show()
        }
    }

    private fun switchTab(index: Int) {
        b.panelHome.visibility = if (index == 0) View.VISIBLE else View.GONE
        b.panelPeers.visibility = if (index == 1) View.VISIBLE else View.GONE
        b.panelHistory.visibility = if (index == 2) View.VISIBLE else View.GONE
        b.panelSettings.visibility = if (index == 3) View.VISIBLE else View.GONE
    }

    private fun loadSettingsUi() {
        b.etDeviceName.setText(prefs.deviceName)
        b.switchQuickSave.isChecked = prefs.quickSave
        b.switchPinEnabled.isChecked = prefs.pinEnabled
        b.etPinCode.setText(prefs.pinCode)
    }

    private fun loadHistory() {
        historyItems.clear()
        historyItems.addAll(historyManager.getItems())
        historyAdapter.notifyDataSetChanged()
    }

    private fun updatePendingUi() {
        if (pendingFiles.isEmpty()) {
            b.cardPendingQueue.visibility = View.GONE
        } else {
            b.cardPendingQueue.visibility = View.VISIBLE
            val total = pendingFiles.sumOf { it.size }
            b.tvPendingCount.text = "جاهز للإرسال: ${pendingFiles.size} ملف (${NetworkUtils.formatBytes(total)})"
        }
    }

    private fun refreshNetworkBadge() {
        val ip = NetworkUtils.getLocalIpAddress()
        b.tvIpBadge.text = if (ip == "127.0.0.1") "غير متصل" else ip
    }

    private fun addOrUpdatePeer(peer: PeerDevice) {
        runOnUiThread {
            val idx = peers.indexOfFirst { (peer.ip.isNotEmpty() && it.ip == peer.ip) || it.id == peer.id }
            if (idx >= 0) {
                peers[idx] = peer.copy(selected = peers[idx].selected || peer.selected)
                peerAdapter.notifyItemChanged(idx)
            } else {
                peers.add(peer)
                peerAdapter.notifyItemInserted(peers.size - 1)
            }
        }
    }

    private fun startDiscoveryServices() {
        if (nsdHelper == null) {
            nsdHelper = NsdHelper(
                context = this,
                deviceNameProvider = { prefs.deviceName },
                onPeerFound = { addOrUpdatePeer(it) },
                onPeerLost = { name ->
                    runOnUiThread {
                        val idx = peers.indexOfFirst { !it.isWifiDirect && it.name == name }
                        if (idx >= 0) {
                            peers.removeAt(idx)
                            peerAdapter.notifyItemRemoved(idx)
                        }
                    }
                }
            )
        }
        nsdHelper?.registerService(QuickShareApp.TRANSFER_PORT)
        nsdHelper?.startDiscovery()

        if (wifiDirectManager == null) {
            wifiDirectManager = WifiDirectManager(
                context = this,
                onStatus = { msg -> runOnUiThread { b.tvWifiDirectStatus.text = msg } },
                onPeersChanged = { list -> list.forEach { addOrUpdatePeer(it) } },
                onConnectedIp = { ip ->
                    addOrUpdatePeer(PeerDevice("p2p_ip_$ip", "Wi-Fi Direct ($ip)", ip, QuickShareApp.TRANSFER_PORT, isWifiDirect = true, selected = true))
                }
            )
        }
        wifiDirectManager?.register()
    }

    private fun startTransferServer() {
        transferServer = TransferServer(
            context = this,
            onProgress = { p -> renderProgress(p) },
            onApprovalNeeded = { sender, count, size, pinRequired ->
                withContext(Dispatchers.Main) {
                    showIncomingDialog(sender, count, size, pinRequired)
                }
            },
            onFileReceived = { item ->
                runOnUiThread {
                    historyItems.add(0, item)
                    historyAdapter.notifyItemInserted(0)
                    Toast.makeText(this, "تم حفظ: ${item.name}", Toast.LENGTH_SHORT).show()
                }
            }
        )
        lifecycleScope.launch { transferServer?.start() }
    }

    private suspend fun showIncomingDialog(
        sender: String,
        count: Int,
        size: Long,
        pinRequired: Boolean
    ): Pair<Boolean, String> = suspendCancellableCoroutine { cont ->
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_incoming, null)
        view.findViewById<TextView>(R.id.tvIncomingMsg).text =
            "يريد $sender إرسال $count ملف (${NetworkUtils.formatBytes(size)}) إليك."
        val etPin = view.findViewById<EditText>(R.id.etIncomingPin)
        if (pinRequired) etPin.visibility = View.VISIBLE

        val dialog = AlertDialog.Builder(this)
            .setTitle("ملفات واردة")
            .setView(view)
            .setCancelable(false)
            .setPositiveButton("قبول") { _, _ ->
                if (cont.isActive) cont.resume(Pair(true, etPin.text.toString().trim()))
            }
            .setNegativeButton("رفض") { _, _ ->
                if (cont.isActive) cont.resume(Pair(false, ""))
            }
            .create()
        dialog.show()
        cont.invokeOnCancellation { dialog.dismiss() }
    }

    private fun sendQueuedFilesToSelectedPeers() {
        if (pendingFiles.isEmpty()) {
            Toast.makeText(this, "اختر ملفات للإرسال أولاً من الرئيسية", Toast.LENGTH_SHORT).show()
            switchTab(0)
            return
        }
        val targets = peers.filter { it.selected && it.ip.isNotEmpty() }
        if (targets.isEmpty()) {
            Toast.makeText(this, "حدد جهازاً متصلاً واحداً على الأقل", Toast.LENGTH_SHORT).show()
            return
        }
        val snapshot = pendingFiles.toList()
        targets.forEach { target ->
            lifecycleScope.launch {
                TransferClient.sendFiles(
                    context = this@MainActivity,
                    peer = target,
                    files = snapshot,
                    onProgress = { p -> renderProgress(p) },
                    onResult = { ok, msg ->
                        runOnUiThread {
                            Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
                            if (ok) loadHistory()
                        }
                    }
                )
            }
        }
    }

    private fun renderProgress(p: TransferProgress) {
        runOnUiThread {
            if (!p.active) {
                b.cardTransferProgress.visibility = View.GONE
                TransferService.stop(this)
                return@runOnUiThread
            }
            b.cardTransferProgress.visibility = View.VISIBLE
            val dir = if (p.isIncoming) "استقبال" else "إرسال"
            val speedStr = String.format("%.1f MB/s", p.speedMbps)
            b.tvTransferTitle.text = "$dir: ${p.fileName}"
            b.tvTransferSpeed.text = speedStr
            b.progressTransfer.progress = p.percent
            b.tvTransferDetail.text = "${p.percent}% • ${NetworkUtils.formatBytes(p.bytesDone)} / ${NetworkUtils.formatBytes(p.totalBytes)}"
            TransferService.update(this, "$dir الملفات ($speedStr)", p.fileName, p.percent)
        }
    }

    private fun requestNeededPermissions() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.NEARBY_WIFI_DEVICES)
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
            perms.add(Manifest.permission.READ_MEDIA_IMAGES)
            perms.add(Manifest.permission.READ_MEDIA_VIDEO)
            perms.add(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION)
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        perms.add(Manifest.permission.CAMERA)
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permLauncher.launch(missing.toTypedArray())
        } else {
            startDiscoveryServices()
        }
    }

    override fun onDestroy() {
        nsdHelper?.stopDiscovery()
        nsdHelper?.unregisterService()
        wifiDirectManager?.unregister()
        transferServer?.stop()
        TransferService.stop(this)
        super.onDestroy()
    }
}
