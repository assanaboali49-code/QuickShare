package com.quickshare.app.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.quickshare.app.QuickShareApp
import com.quickshare.app.databinding.ActivityQrCodeBinding
import com.quickshare.app.util.NetworkUtils
import com.quickshare.app.util.PrefsManager
import com.quickshare.app.util.QrUtils
import org.json.JSONObject

class QrCodeActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = ActivityQrCodeBinding.inflate(layoutInflater)
        setContentView(b.root)

        val ip = NetworkUtils.getLocalIpAddress()
        val name = PrefsManager(this).deviceName
        val payload = JSONObject().apply {
            put("app", "quickshare")
            put("name", name)
            put("ip", ip)
            put("port", QuickShareApp.TRANSFER_PORT)
        }.toString()

        b.ivPairQr.setImageBitmap(QrUtils.generateQr(payload, 520))
        b.tvPairDetails.text = "$name\n$ip"
        b.btnCloseQr.setOnClickListener { finish() }
    }
}
