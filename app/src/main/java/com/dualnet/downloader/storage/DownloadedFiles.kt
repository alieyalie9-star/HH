package com.dualnet.downloader.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

class DownloadedFiles(private val context: Context) {

    fun openIntent(uriString: String, mimeType: String?): Intent? {
        val uri = toOpenableUri(uriString) ?: return null
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType?.substringBefore(';') ?: "application/octet-stream")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun delete(uriString: String?): Boolean {
        if (uriString.isNullOrBlank()) return false
        val uri = Uri.parse(uriString)
        return if (uri.scheme == "content") {
            runCatching { context.contentResolver.delete(uri, null, null) }.getOrDefault(0) > 0
        } else {
            val path = uri.path ?: return false
            runCatching { File(path).delete() }.getOrDefault(false)
        }
    }

    private fun toOpenableUri(uriString: String): Uri? {
        val uri = Uri.parse(uriString)
        if (uri.scheme == "content") return uri
        if (uri.scheme == "file") {
            val path = uri.path ?: return null
            return runCatching {
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    File(path),
                )
            }.getOrNull()
        }
        return null
    }
}
