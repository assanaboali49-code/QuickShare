package com.quickshare.app.network

import android.content.Context
import com.quickshare.app.model.HistoryItem
import com.quickshare.app.model.PeerDevice
import com.quickshare.app.model.SharedFileItem
import com.quickshare.app.model.TransferProgress
import com.quickshare.app.util.HistoryManager
import com.quickshare.app.util.PrefsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket

object TransferClient {

    suspend fun sendFiles(
        context: Context,
        peer: PeerDevice,
        files: List<SharedFileItem>,
        onProgress: (TransferProgress) -> Unit,
        onResult: (ok: Boolean, message: String) -> Unit
    ) = withContext(Dispatchers.IO) {
        val prefs = PrefsManager(context)
        val history = HistoryManager(context)
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(peer.ip, peer.port), 6000)

            val dos = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), 65536))
            val dis = DataInputStream(socket.getInputStream())

            val filesArr = JSONArray()
            var totalBytes = 0L
            for (f in files) {
                totalBytes += f.size
                filesArr.put(
                    JSONObject().apply {
                        put("name", f.name)
                        put("size", f.size)
                        put("mime", f.mimeType)
                        put("relPath", f.relativePath)
                    }
                )
            }
            val header = JSONObject().apply {
                put("sender", prefs.deviceName)
                put("files", filesArr)
            }

            dos.writeInt(0x51534852) // "QSHR"
            dos.writeUTF(header.toString())
            dos.flush()

            val reply = dis.readUTF()
            when (reply) {
                "REJECT" -> {
                    onResult(false, "رفض ${peer.name} استقبال الملفات")
                    return@withContext
                }
                "WRONG_PIN" -> {
                    onResult(false, "رمز PIN غير صحيح لدى ${peer.name}")
                    return@withContext
                }
                "ACCEPT" -> Unit
                else -> {
                    onResult(false, "رد غير متوقع من ${peer.name}")
                    return@withContext
                }
            }

            val buffer = ByteArray(65536)
            var overallDone = 0L
            val startTime = System.currentTimeMillis()

            for (f in files) {
                val input = context.contentResolver.openInputStream(f.uri) ?: continue
                input.use { ins ->
                    var lastReport = 0L
                    while (true) {
                        val r = ins.read(buffer)
                        if (r <= 0) break
                        dos.write(buffer, 0, r)
                        overallDone += r
                        val now = System.currentTimeMillis()
                        if (now - lastReport > 120) {
                            val elapsedSec = ((now - startTime).coerceAtLeast(1L)) / 1000.0
                            val speedMbps = (overallDone / (1024.0 * 1024.0)) / elapsedSec
                            onProgress(TransferProgress(true, false, f.name, overallDone, totalBytes, speedMbps))
                            lastReport = now
                        }
                    }
                }
                history.addItem(
                    HistoryItem(
                        name = f.name,
                        size = f.size,
                        peerName = peer.name,
                        isIncoming = false,
                        timestamp = System.currentTimeMillis(),
                        savedUri = f.uri.toString()
                    )
                )
            }
            dos.flush()
            onProgress(TransferProgress(false, false, "", totalBytes, totalBytes, 0.0))
            onResult(true, "تم إرسال ${files.size} ملف إلى ${peer.name}")
        } catch (e: Exception) {
            onProgress(TransferProgress(false, false, "", 0L, 0L, 0.0))
            onResult(false, "تعذر الإرسال إلى ${peer.name}: ${e.message}")
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }
}
