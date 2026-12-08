package com.dualnet.downloader.storage

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException

data class SavedFile(val uri: Uri, val displayName: String)

/**
 * Copies a finished `.part` file into the user's Downloads folder.
 *
 * Android 10+ uses MediaStore with `IS_PENDING`, so the file only becomes visible once it is
 * complete. Android 8–9 falls back to the legacy public Downloads directory (this needs the
 * `WRITE_EXTERNAL_STORAGE` permission that is declared with `maxSdkVersion=28`).
 */
class MediaStoreSaver(private val context: Context) {

    fun save(partFile: File, fileName: String, mimeType: String?): SavedFile {
        if (!partFile.exists()) throw IOException("فایل موقت دانلود یافت نشد.")
        val mime = mimeType?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() }
            ?: guessMimeType(fileName)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveModern(partFile, fileName, mime)
        } else {
            saveLegacy(partFile, fileName)
        }
    }

    private fun saveModern(partFile: File, fileName: String, mimeType: String): SavedFile {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mimeType)
            put(
                MediaStore.Downloads.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + File.separator + FOLDER_NAME,
            )
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values)
            ?: throw IOException("ساخت فایل در پوشه دانلودها ممکن نبود.")
        try {
            resolver.openOutputStream(uri)?.use { output ->
                partFile.inputStream().use { input ->
                    input.copyTo(output, DEFAULT_BUFFER_SIZE)
                }
            } ?: throw IOException("نوشتن در پوشه دانلودها ممکن نبود.")
            val publish = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(uri, publish, null, null)
            return SavedFile(uri, fileName)
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun saveLegacy(partFile: File, fileName: String): SavedFile {
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val directory = File(downloads, FOLDER_NAME)
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("ساخت پوشه دانلودها ممکن نبود.")
        }
        val target = uniqueFile(directory, fileName)
        partFile.copyTo(target, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), null, null)
        return SavedFile(Uri.fromFile(target), target.name)
    }

    private fun uniqueFile(directory: File, fileName: String): File {
        val base = fileName.substringBeforeLast('.', fileName)
        val extension = fileName.substringAfterLast('.', "")
        var candidate = File(directory, fileName)
        var index = 1
        while (candidate.exists() && index < 1000) {
            val name = if (extension.isNotEmpty()) "$base ($index).$extension" else "$base ($index)"
            candidate = File(directory, name)
            index++
        }
        return candidate
    }

    fun guessMimeType(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase()) {
        "zip" -> "application/zip"
        "apk" -> "application/vnd.android.package-archive"
        "pdf" -> "application/pdf"
        "mp4", "mkv", "webm" -> "video/mp4"
        "mp3", "m4a", "ogg", "wav" -> "audio/mpeg"
        "iso" -> "application/x-iso9660-image"
        "rar" -> "application/x-rar-compressed"
        "7z" -> "application/x-7z-compressed"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "txt" -> "text/plain"
        "json" -> "application/json"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        else -> "application/octet-stream"
    }

    companion object {
        private const val FOLDER_NAME = "DualNet"
    }
}
