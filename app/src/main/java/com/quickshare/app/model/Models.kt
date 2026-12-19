package com.quickshare.app.model

import android.graphics.drawable.Drawable
import android.net.Uri

data class SharedFileItem(
    val uri: Uri,
    val name: String,
    val size: Long,
    val mimeType: String,
    val relativePath: String = ""
)

data class PeerDevice(
    val id: String,
    val name: String,
    val ip: String,
    val port: Int = 45454,
    val isWifiDirect: Boolean = false,
    val p2pAddress: String = "",
    var selected: Boolean = false
)

data class AppInfoItem(
    val label: String,
    val packageName: String,
    val apkPath: String,
    val size: Long,
    val icon: Drawable?,
    var selected: Boolean = false
)

data class HistoryItem(
    val name: String,
    val size: Long,
    val peerName: String,
    val isIncoming: Boolean,
    val timestamp: Long,
    val savedUri: String = ""
)

data class TransferProgress(
    val active: Boolean,
    val isIncoming: Boolean,
    val fileName: String,
    val bytesDone: Long,
    val totalBytes: Long,
    val speedMbps: Double
) {
    val percent: Int
        get() = if (totalBytes > 0) ((bytesDone * 100) / totalBytes).toInt().coerceIn(0, 100) else 0
}
