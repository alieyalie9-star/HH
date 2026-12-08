package com.dualnet.downloader.engine

import java.io.File

/** Stores the in-progress `.part` file for a download. */
interface PartFileStore {
    fun partFile(downloadId: Long): File

    fun deletePart(downloadId: Long): Boolean
}

class FilePartFileStore(private val directory: File) : PartFileStore {
    override fun partFile(downloadId: Long): File {
        if (!directory.exists()) directory.mkdirs()
        return File(directory, "download_$downloadId.part")
    }

    override fun deletePart(downloadId: Long): Boolean = partFile(downloadId).delete()
}
