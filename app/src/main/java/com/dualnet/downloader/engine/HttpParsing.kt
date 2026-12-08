package com.dualnet.downloader.engine

import java.net.URI
import java.net.URLDecoder

/** Parsed `Content-Range` header. `total` is null when the server sent `*`. */
data class ContentRange(
    val start: Long?,
    val endInclusive: Long?,
    val total: Long?,
) {
    val length: Long?
        get() {
            val s = start ?: return null
            val e = endInclusive ?: return null
            return e - s + 1
        }

    companion object {
        private val RANGE = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)
        private val UNSATISFIED = Regex("""bytes\s+\*/(\d+|\*)""", RegexOption.IGNORE_CASE)

        fun parse(header: String?): ContentRange? {
            if (header.isNullOrBlank()) return null
            RANGE.find(header.trim())?.let { match ->
                val start = match.groupValues[1].toLongOrNull() ?: return null
                val end = match.groupValues[2].toLongOrNull() ?: return null
                val totalRaw = match.groupValues[3]
                val total = if (totalRaw == "*") null else totalRaw.toLongOrNull()
                if (end < start) return null
                return ContentRange(start, end, total)
            }
            UNSATISFIED.find(header.trim())?.let { match ->
                val totalRaw = match.groupValues[1]
                val total = if (totalRaw == "*") null else totalRaw.toLongOrNull()
                return ContentRange(null, null, total)
            }
            return null
        }
    }
}

object FileNames {
    /**
     * Resolves a display file name from `Content-Disposition`, falling back to the URL path.
     * The result is sanitised and never empty.
     */
    fun resolve(contentDisposition: String?, url: String): String {
        parseContentDisposition(contentDisposition)?.let { name ->
            val clean = sanitize(name)
            if (clean.isNotBlank()) return clean
        }
        val fromPath = pathName(url)
        return sanitize(fromPath).ifBlank { "download.bin" }
    }

    fun fromUrl(url: String): String = sanitize(pathName(url)).ifBlank { "download.bin" }

    private fun pathName(url: String): String {
        val path = try {
            URI(url).rawPath.orEmpty()
        } catch (_: Exception) {
            url.substringBefore('?').substringBefore('#')
        }
        val last = path.trimEnd('/').substringAfterLast('/')
        return try {
            URLDecoder.decode(last, "UTF-8")
        } catch (_: Exception) {
            last
        }
    }

    private fun parseContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        // RFC 5987: filename*=UTF-8''name%20with%20spaces
        val extended = Regex("""filename\*\s*=\s*([^']*)'[^']*'([^;]+)""", RegexOption.IGNORE_CASE)
            .find(header)
        if (extended != null) {
            val raw = extended.groupValues[2].trim().trim('"')
            val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrNull()
            if (!decoded.isNullOrBlank()) return decoded
        }
        val plain = Regex("""filename\s*=\s*(?:"([^"]+)"|([^;]+))""", RegexOption.IGNORE_CASE)
            .find(header) ?: return null
        return plain.groupValues[1].ifBlank { plain.groupValues[2] }.trim()
    }

    fun sanitize(name: String): String {
        val cleaned = name
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("""[\u0000-\u001F<>:"|?*]"""), "_")
            .trim()
            .trim('.')
        return if (cleaned.length > 180) cleaned.take(180) else cleaned
    }
}
