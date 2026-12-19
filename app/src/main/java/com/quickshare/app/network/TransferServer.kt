package com.quickshare.app.network

import android.content.Context
import com.quickshare.app.QuickShareApp
import com.quickshare.app.model.HistoryItem
import com.quickshare.app.model.TransferProgress
import com.quickshare.app.util.FileUtils
import com.quickshare.app.util.HistoryManager
import com.quickshare.app.util.PrefsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.ServerSocket
import java.net.Socket

class TransferServer(
    private val context: Context,
    private val onProgress: (TransferProgress) -> Unit,
    private val onApprovalNeeded: suspend (senderName: String, fileCount: Int, totalSize: Long, pinRequired: Boolean) -> Pair<Boolean, String>,
    private val onFileReceived: (HistoryItem) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var running = false

    suspend fun start() = withContext(Dispatchers.IO) {
        if (running) return@withContext
        running = true
        try {
            serverSocket = ServerSocket(QuickShareApp.TRANSFER_PORT)
            while (running) {
                val client = try {
                    serverSocket?.accept() ?: break
                } catch (_: Exception) {
                    break
                }
                try {
                    handleClient(client)
                } catch (_: Exception) {
                } finally {
                    try { client.close() } catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {
        } finally {
            running = false
        }
    }

    fun stop() {
        running = false
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
    }

    private suspend fun handleClient(socket: Socket) {
        socket.tcpNoDelay = true
        val dis = DataInputStream(BufferedInputStream(socket.getInputStream(), 65536))
        val dos = DataOutputStream(socket.getOutputStream())
        val prefs = PrefsManager(context)
        val history = HistoryManager(context)

        val magic = dis.readInt()
        if (magic != 0x51534852) { // "QSHR"
            dos.writeUTF("REJECT")
            dos.flush()
            return
        }

        val headerJson = dis.readUTF()
        val header = JSONObject(headerJson)
        val senderName = header.optString("sender", "جهاز غير معروف")
        val filesArr = header.getJSONArray("files")
        var totalBytes = 0L
        for (i in 0 until filesArr.length()) {
            totalBytes += filesArr.getJSONObject(i).optLong("size", 0L)
        }

        val pinRequired = prefs.pinEnabled && prefs.pinCode.isNotEmpty()
        if (!prefs.quickSave || pinRequired) {
            val (accepted, enteredPin) = onApprovalNeeded(senderName, filesArr.length(), totalBytes, pinRequired)
            if (!accepted) {
                dos.writeUTF("REJECT")
                dos.flush()
                return
            }
            if (pinRequired && enteredPin != prefs.pinCode) {
                dos.writeUTF("WRONG_PIN")
                dos.flush()
                return
            }
        }

        dos.writeUTF("ACCEPT")
        dos.flush()

        val buffer = ByteArray(65536)
        var overallDone = 0L
        val startTime = System.currentTimeMillis()

        for (i in 0 until filesArr.length()) {
            val fObj = filesArr.getJSONObject(i)
            val fileName = fObj.optString("name", "file_$i")
            val fileSize = fObj.optLong("size", 0L)
            val mimeType = fObj.optString("mime", "application/octet-stream")
            val relPath = fObj.optString("relPath", "")

            val created = FileUtils.createDownloadOutputStream(context, fileName, mimeType, relPath)
            if (created == null) {
                var skipRem = fileSize
                while (skipRem > 0) {
                    val r = dis.read(buffer, 0, minOf(buffer.size.toLong(), skipRem).toInt())
                    if (r <= 0) break
                    skipRem -= r
                }
                continue
            }

            val (outStream, savedUri) = created
            outStream.use { os ->
                var rem = fileSize
                var lastReport = 0L
                while (rem > 0) {
                    val toRead = minOf(buffer.size.toLong(), rem).toInt()
                    val r = dis.read(buffer, 0, toRead)
                    if (r <= 0) break
                    os.write(buffer, 0, r)
                    rem -= r
                    overallDone += r
                    val now = System.currentTimeMillis()
                    if (now - lastReport > 120 || rem == 0L) {
                        val elapsedSec = ((now - startTime).coerceAtLeast(1L)) / 1000.0
                        val speedMbps = (overallDone / (1024.0 * 1024.0)) / elapsedSec
                        onProgress(TransferProgress(true, true, fileName, overallDone, totalBytes, speedMbps))
                        lastReport = now
                    }
                }
                os.flush()
            }

            val hist = HistoryItem(
                name = fileName,
                size = fileSize,
                peerName = senderName,
                isIncoming = true,
                timestamp = System.currentTimeMillis(),
                savedUri = savedUri.toString()
            )
            history.addItem(hist)
            onFileReceived(hist)
        }

        onProgress(TransferProgress(false, true, "", totalBytes, totalBytes, 0.0))
    }
}
