package com.quickshare.app.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.quickshare.app.QuickShareApp
import com.quickshare.app.R

class TransferService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val title = intent?.getStringExtra("title") ?: "كويك شير"
        val text = intent?.getStringExtra("text") ?: "جاري نقل الملفات في الخلفية..."
        val progress = intent?.getIntExtra("progress", -1) ?: -1

        val notif = NotificationCompat.Builder(this, QuickShareApp.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bolt)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .apply {
                if (progress in 0..100) setProgress(100, progress, false)
            }
            .build()

        startForeground(NOTIF_ID, notif)
        return START_NOT_STICKY
    }

    companion object {
        private const val NOTIF_ID = 1001

        fun update(context: Context, title: String, text: String, progress: Int) {
            try {
                val intent = Intent(context, TransferService::class.java).apply {
                    putExtra("title", title)
                    putExtra("text", text)
                    putExtra("progress", progress)
                }
                context.startService(intent)
            } catch (_: Exception) {}
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, TransferService::class.java))
            } catch (_: Exception) {}
        }
    }
}
