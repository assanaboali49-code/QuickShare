package com.quickshare.app.ui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.quickshare.app.QuickShareApp
import com.quickshare.app.databinding.ActivityWebShareBinding
import com.quickshare.app.network.WebShareServer
import com.quickshare.app.util.FileUtils
import com.quickshare.app.util.NetworkUtils
import com.quickshare.app.util.QrUtils
import kotlinx.coroutines.launch

class WebShareActivity : AppCompatActivity() {
    private lateinit var b: ActivityWebShareBinding
    private var server: WebShareServer? = null

    private val pickFilesLauncher = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri ->
            FileUtils.querySharedItem(this, uri)?.let { MainActivity.pendingFiles.add(it) }
        }
        updateInfo()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityWebShareBinding.inflate(layoutInflater)
        setContentView(b.root)

        val ip = NetworkUtils.getLocalIpAddress()
        val url = "http://$ip:${QuickShareApp.WEB_SHARE_PORT}"
        b.tvWebUrl.text = url
        b.ivWebQr.setImageBitmap(QrUtils.generateQr(url, 512))
        updateInfo()

        server = WebShareServer(
            context = this,
            filesProvider = { MainActivity.pendingFiles.toList() },
            onUploaded = { item ->
                runOnUiThread {
                    Toast.makeText(this, "تم استقبال ${item.name} من المتصفح", Toast.LENGTH_SHORT).show()
                }
            }
        )
        lifecycleScope.launch { server?.start() }

        b.btnAddWebFiles.setOnClickListener { pickFilesLauncher.launch(arrayOf("*/*")) }
        b.btnStopWebShare.setOnClickListener { finish() }
    }

    private fun updateInfo() {
        b.tvWebInfo.text = "السيرفر نشط • عدد الملفات المتاحة: ${MainActivity.pendingFiles.size}"
    }

    override fun onDestroy() {
        server?.stop()
        super.onDestroy()
    }
}
