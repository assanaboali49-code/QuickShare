package com.quickshare.app.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.quickshare.app.model.SharedFileItem
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

object FileUtils {

    fun querySharedItem(context: Context, uri: Uri, relativePath: String = ""): SharedFileItem? {
        return try {
            if (uri.scheme == "file") {
                val f = File(uri.path ?: return null)
                val ext = f.extension.lowercase()
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
                return SharedFileItem(uri, f.name, f.length(), mime, relativePath)
            }
            var name = "file_${System.currentTimeMillis()}"
            var size = 0L
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (c.moveToFirst()) {
                    if (nameIdx >= 0) c.getString(nameIdx)?.let { name = it }
                    if (sizeIdx >= 0 && !c.isNull(sizeIdx)) size = c.getLong(sizeIdx)
                }
            }
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
            SharedFileItem(uri, name, size, mime, relativePath)
        } catch (_: Exception) {
            null
        }
    }

    fun collectFolderItems(context: Context, treeUri: Uri): List<SharedFileItem> {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()
        val result = mutableListOf<SharedFileItem>()
        val rootName = root.name ?: "Folder"
        walkDocument(root, rootName, result)
        return result
    }

    private fun walkDocument(dir: DocumentFile, currentRel: String, out: MutableList<SharedFileItem>) {
        for (child in dir.listFiles()) {
            val childName = child.name ?: continue
            if (child.isDirectory) {
                walkDocument(child, "$currentRel/$childName", out)
            } else if (child.isFile) {
                val mime = child.type ?: "application/octet-stream"
                out.add(SharedFileItem(child.uri, childName, child.length(), mime, currentRel))
            }
        }
    }

    fun createDownloadOutputStream(
        context: Context,
        fileName: String,
        mimeType: String,
        relativeSubDir: String
    ): Pair<OutputStream, Uri>? {
        val cleanName = fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val sub = relativeSubDir.trim('/').replace("..", "")
        val fullRel = if (sub.isEmpty()) "QuickShare" else "QuickShare/$sub"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, cleanName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$fullRel")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return null
            val stream = context.contentResolver.openOutputStream(uri) ?: return null
            Pair(stream, uri)
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), fullRel)
            if (!dir.exists()) dir.mkdirs()
            var target = File(dir, cleanName)
            var counter = 1
            while (target.exists()) {
                val dot = cleanName.lastIndexOf('.')
                val alt = if (dot > 0) {
                    "${cleanName.substring(0, dot)}($counter)${cleanName.substring(dot)}"
                } else {
                    "$cleanName($counter)"
                }
                target = File(dir, alt)
                counter++
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
            Pair(FileOutputStream(target), uri)
        }
    }

    fun openFileUri(context: Context, uriString: String) {
        if (uriString.isBlank()) return
        try {
            val uri = Uri.parse(uriString)
            val mime = context.contentResolver.getType(uri) ?: "*/*"
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) { }
    }
}
