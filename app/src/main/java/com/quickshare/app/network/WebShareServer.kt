package com.quickshare.app.network

import android.content.Context
import com.quickshare.app.QuickShareApp
import com.quickshare.app.model.HistoryItem
import com.quickshare.app.model.SharedFileItem
import com.quickshare.app.util.FileUtils
import com.quickshare.app.util.HistoryManager
import com.quickshare.app.util.NetworkUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

class WebShareServer(
    private val context: Context,
    private val filesProvider: () -> List<SharedFileItem>,
    private val onUploaded: (HistoryItem) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var running = false

    suspend fun start() = withContext(Dispatchers.IO) {
        if (running) return@withContext
        running = true
        try {
            serverSocket = ServerSocket(QuickShareApp.WEB_SHARE_PORT)
            while (running) {
                val client = try { serverSocket?.accept() ?: break } catch (_: Exception) { break }
                try {
                    handleHttp(client)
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

    private fun handleHttp(socket: Socket) {
        val ins = BufferedInputStream(socket.getInputStream(), 65536)
        val out = BufferedOutputStream(socket.getOutputStream(), 65536)

        val requestLine = readLineAscii(ins) ?: return
        val parts = requestLine.split(" ")
        if (parts.size < 2) return
        val method = parts[0]
        val path = parts[1]

        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLineAscii(ins) ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }

        if (method == "GET" && path == "/") {
            serveHome(out)
        } else if (method == "GET" && path.startsWith("/download/")) {
            val idx = path.removePrefix("/download/").toIntOrNull()
            serveDownload(idx, out)
        } else if (method == "POST" && path.startsWith("/upload")) {
            handleUpload(ins, headers, path, out)
        } else {
            val body = "Not Found".toByteArray()
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
            out.write(body)
            out.flush()
        }
    }

    private fun serveHome(out: BufferedOutputStream) {
        val files = filesProvider()
        val sb = StringBuilder()
        sb.append(
            """<!DOCTYPE html><html lang="ar" dir="rtl"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <title>كويك شير - Web Share</title>
            <style>
            body{font-family:system-ui,sans-serif;background:#f8fafc;color:#0f172a;margin:0;padding:20px}
            .box{max-width:620px;margin:0 auto;background:#fff;border-radius:16px;padding:20px;box-shadow:0 4px 20px rgba(0,0,0,.06)}
            h1{color:#0284c7;font-size:22px;margin:0 0 12px}
            .item{display:flex;justify-content:space-between;align-items:center;padding:12px;border:1px solid #e2e8f0;border-radius:12px;margin-bottom:8px}
            .btn{background:#0ea5e9;color:#fff;text-decoration:none;padding:8px 14px;border-radius:10px;font-size:14px;border:none;cursor:pointer}
            .up{margin-top:20px;padding-top:16px;border-top:1px solid #e2e8f0}
            </style></head><body><div class="box">
            <h1>⚡ كويك شير (Web Share)</h1>"""
        )
        if (files.isEmpty()) {
            sb.append("<p>لا توجد ملفات مشاركة حالياً. يمكنك رفع ملفات إلى الهاتف من الأسفل.</p>")
        } else {
            sb.append("<h3>الملفات المتاحة للتحميل:</h3>")
            files.forEachIndexed { idx, f ->
                val sz = NetworkUtils.formatBytes(f.size)
                sb.append("<div class='item'><span>${f.name} <small>($sz)</small></span><a class='btn' href='/download/$idx'>تحميل</a></div>")
            }
        }
        sb.append(
            """<div class="up"><h3>إرسال ملف إلى الهاتف:</h3>
            <input type="file" id="fileInput" multiple>
            <button class="btn" onclick="uploadFiles()">رفع</button>
            <p id="status"></p></div></div>
            <script>
            async function uploadFiles(){
              const input=document.getElementById('fileInput');
              const st=document.getElementById('status');
              if(!input.files.length) return;
              for(const f of input.files){
                st.innerText='جاري رفع: '+f.name;
                await fetch('/upload?name='+encodeURIComponent(f.name),{method:'POST',body:f});
              }
              st.innerText='تم الرفع بنجاح إلى مجلد Download/QuickShare!';
            }
            </script></body></html>"""
        )
        val body = sb.toString().toByteArray(Charsets.UTF_8)
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray()
        )
        out.write(body)
        out.flush()
    }

    private fun serveDownload(index: Int?, out: BufferedOutputStream) {
        val files = filesProvider()
        val f = if (index != null && index in files.indices) files[index] else null
        if (f == null) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
            out.flush()
            return
        }
        val safeName = f.name.replace("\"", "_")
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: ${f.mimeType}\r\n" +
                "Content-Disposition: attachment; filename=\"$safeName\"\r\n" +
                "Content-Length: ${f.size}\r\nConnection: close\r\n\r\n").toByteArray()
        )
        val buf = ByteArray(65536)
        context.contentResolver.openInputStream(f.uri)?.use { ins ->
            while (true) {
                val r = ins.read(buf)
                if (r <= 0) break
                out.write(buf, 0, r)
            }
        }
        out.flush()
    }

    private fun handleUpload(
        ins: BufferedInputStream,
        headers: Map<String, String>,
        path: String,
        out: BufferedOutputStream
    ) {
        val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
        val qIdx = path.indexOf("name=")
        val rawName = if (qIdx >= 0) {
            URLDecoder.decode(path.substring(qIdx + 5).substringBefore('&'), "UTF-8")
        } else {
            "web_${System.currentTimeMillis()}"
        }
        val created = FileUtils.createDownloadOutputStream(context, rawName, "application/octet-stream", "")
        if (created != null && contentLength > 0) {
            val (os, uri) = created
            val buf = ByteArray(65536)
            var rem = contentLength
            os.use {
                while (rem > 0) {
                    val r = ins.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                    if (r <= 0) break
                    it.write(buf, 0, r)
                    rem -= r
                }
                it.flush()
            }
            val item = HistoryItem(rawName, contentLength, "متصفح ويب", true, System.currentTimeMillis(), uri.toString())
            HistoryManager(context).addItem(item)
            onUploaded(item)
        }
        val ok = "OK".toByteArray()
        out.write("HTTP/1.1 200 OK\r\nContent-Length: ${ok.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(ok)
        out.flush()
    }

    private fun readLineAscii(ins: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        while (true) {
            val b = ins.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("UTF-8")
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
        }
        return baos.toString("UTF-8")
    }
}
