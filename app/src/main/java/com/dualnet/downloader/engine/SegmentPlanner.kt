package com.dualnet.downloader.engine

/**
 * Splits a file into disjoint, contiguous segments. Segment count grows with file size up to
 * [maxSegments] so that adaptive scheduling has enough work units without flooding with tiny
 * requests.
 */
object SegmentPlanner {

    const val DEFAULT_MIN_SEGMENT_BYTES: Long = 1L shl 20
    const val DEFAULT_MAX_SEGMENTS: Int = 32

    fun plan(
        totalBytes: Long,
        minSegmentBytes: Long = DEFAULT_MIN_SEGMENT_BYTES,
        maxSegments: Int = DEFAULT_MAX_SEGMENTS,
    ): List<Segment> {
        if (totalBytes <= 0L) return emptyList()
        val minChunk = minSegmentBytes.coerceAtLeast(1L)
        val maxCount = maxSegments.coerceAtLeast(1)
        val chunkCeiling = ceilDiv(totalBytes, minChunk).coerceAtMost(maxCount.toLong())
        val targetChunks = chunkCeiling.coerceAtLeast(1L)
        val chunkSize = ceilDiv(totalBytes, targetChunks).coerceAtLeast(1L)

        val segments = ArrayList<Segment>(targetChunks.toInt())
        var start = 0L
        var index = 0
        while (start < totalBytes) {
            val end = (start + chunkSize).coerceAtMost(totalBytes)
            segments.add(Segment(index = index, start = start, endExclusive = end))
            start = end
            index++
        }
        return segments
    }

    /** True when [segments] cover `[0, totalBytes)` exactly, without gaps or overlaps. */
    fun coversExactly(segments: List<Segment>, totalBytes: Long): Boolean {
        if (segments.isEmpty()) return false
        var expectedStart = 0L
        for (segment in segments.sortedBy { it.start }) {
            if (segment.start != expectedStart) return false
            if (segment.endExclusive <= segment.start) return false
            if (segment.downloadedBytes < 0 || segment.downloadedBytes > segment.length) return false
            expectedStart = segment.endExclusive
        }
        return expectedStart == totalBytes
    }

    private fun ceilDiv(value: Long, divisor: Long): Long = (value + divisor - 1) / divisor
}
