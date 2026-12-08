package com.dualnet.downloader.engine

import com.dualnet.downloader.model.TransportType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SegmentPlannerTest {

    @Test
    fun `segments cover the file exactly without gaps or overlaps`() {
        val size = 10_000_000L
        val segments = SegmentPlanner.plan(size, minSegmentBytes = 512 * 1024, maxSegments = 8)
        assertTrue(segments.isNotEmpty())
        assertTrue(segments.size <= 8)
        assertEquals(0L, segments.first().start)
        assertEquals(size, segments.last().endExclusive)
        segments.zipWithNext().forEach { (current, next) ->
            assertEquals(current.endExclusive, next.start)
        }
        assertEquals(size, segments.sumOf { it.length })
        assertTrue(SegmentPlanner.coversExactly(segments, size))
    }

    @Test
    fun `small files produce a single segment`() {
        val segments = SegmentPlanner.plan(100L, minSegmentBytes = 1024, maxSegments = 32)
        assertEquals(1, segments.size)
        assertEquals(0L, segments[0].start)
        assertEquals(100L, segments[0].endExclusive)
    }

    @Test
    fun `segment size respects the minimum chunk size`() {
        val segments = SegmentPlanner.plan(5L * 1024 * 1024, minSegmentBytes = 1024 * 1024, maxSegments = 32)
        assertEquals(5, segments.size)
        assertTrue(segments.all { it.length == 1024 * 1024L })
    }

    @Test
    fun `max segments caps the count for huge files`() {
        val segments = SegmentPlanner.plan(10L * 1024 * 1024 * 1024, minSegmentBytes = 1024, maxSegments = 16)
        assertEquals(16, segments.size)
        assertEquals(10L * 1024 * 1024 * 1024, segments.sumOf { it.length })
    }

    @Test
    fun `invalid sizes produce no segments`() {
        assertTrue(SegmentPlanner.plan(0L).isEmpty())
        assertTrue(SegmentPlanner.plan(-5L).isEmpty())
    }

    @Test
    fun `resume validation rejects gaps, overlaps and oversize progress`() {
        val valid = listOf(
            Segment(0, 0, 100, 50),
            Segment(1, 100, 200, 0),
        )
        assertTrue(SegmentPlanner.coversExactly(valid, 200))
        assertFalse(SegmentPlanner.coversExactly(listOf(valid[0]), 200))
        assertFalse(
            SegmentPlanner.coversExactly(
                listOf(Segment(0, 0, 100, 0), Segment(1, 120, 200, 0)),
                200,
            ),
        )
        assertFalse(
            SegmentPlanner.coversExactly(
                listOf(Segment(0, 0, 100, 150), Segment(1, 100, 200, 0)),
                200,
            ),
        )
    }
}

class ContentRangeTest {

    @Test
    fun `parses full range headers`() {
        val parsed = ContentRange.parse("bytes 10-19/100")
        assertNotNull(parsed)
        assertEquals(10L, parsed!!.start)
        assertEquals(19L, parsed.endInclusive)
        assertEquals(100L, parsed.total)
        assertEquals(10L, parsed.length)
    }

    @Test
    fun `parses unknown totals`() {
        val parsed = ContentRange.parse("bytes 0-0/*")
        assertNotNull(parsed)
        assertNull(parsed!!.total)
    }

    @Test
    fun `parses unsatisfied range headers`() {
        val parsed = ContentRange.parse("bytes */1234")
        assertNotNull(parsed)
        assertNull(parsed!!.start)
        assertEquals(1234L, parsed.total)
    }

    @Test
    fun `rejects malformed headers`() {
        assertNull(ContentRange.parse(null))
        assertNull(ContentRange.parse("bytes 10-5/100"))
        assertNull(ContentRange.parse("garbage"))
    }
}

class FileNamesTest {

    @Test
    fun `uses content disposition filename`() {
        assertEquals(
            "report.pdf",
            FileNames.resolve("attachment; filename=\"report.pdf\"", "https://example.com/x"),
        )
    }

    @Test
    fun `decodes RFC 5987 filenames`() {
        assertEquals(
            "فایل نهایی.zip",
            FileNames.resolve(
                "attachment; filename*=UTF-8''%D9%81%D8%A7%DB%8C%D9%84%20%D9%86%D9%87%D8%A7%DB%8C%DB%8C.zip",
                "https://example.com/x",
            ),
        )
    }

    @Test
    fun `falls back to the url path and decodes it`() {
        assertEquals(
            "my file.bin",
            FileNames.resolve(null, "https://example.com/files/my%20file.bin?token=1"),
        )
    }

    @Test
    fun `sanitizes unsafe characters and keeps a default name`() {
        assertEquals("a_b.bin", FileNames.sanitize("a:b.bin"))
        assertEquals("download.bin", FileNames.fromUrl("https://example.com/"))
    }
}

class AdaptiveAllocatorTest {

    private val allocator = AdaptiveAllocator()

    @Test
    fun `faster transport receives proportionally more connections`() {
        val distribution = allocator.dynamicDistribution(
            active = setOf(TransportType.WIFI, TransportType.CELLULAR),
            speeds = mapOf(TransportType.WIFI to 8_000_000.0, TransportType.CELLULAR to 2_000_000.0),
            totalConnections = 6,
        )
        assertEquals(5, distribution[TransportType.WIFI])
        assertEquals(1, distribution[TransportType.CELLULAR])
        assertEquals(6, distribution.values.sum())
    }

    @Test
    fun `slow transport keeps at least one connection`() {
        val distribution = allocator.dynamicDistribution(
            active = setOf(TransportType.WIFI, TransportType.CELLULAR),
            speeds = mapOf(TransportType.WIFI to 100_000_000.0, TransportType.CELLULAR to 1_000.0),
            totalConnections = 4,
        )
        assertTrue((distribution[TransportType.CELLULAR] ?: 0) >= 1)
        assertEquals(4, distribution.values.sum())
    }

    @Test
    fun `no measurements split evenly`() {
        val distribution = allocator.dynamicDistribution(
            active = setOf(TransportType.WIFI, TransportType.CELLULAR),
            speeds = emptyMap(),
            totalConnections = 6,
        )
        assertEquals(3, distribution[TransportType.WIFI])
        assertEquals(3, distribution[TransportType.CELLULAR])
    }

    @Test
    fun `single transport gets the whole budget`() {
        val distribution = allocator.dynamicDistribution(
            active = setOf(TransportType.WIFI),
            speeds = mapOf(TransportType.WIFI to 1_000.0),
            totalConnections = 8,
        )
        assertEquals(mapOf(TransportType.WIFI to 8), distribution)
        assertTrue(allocator.dynamicDistribution(emptySet(), emptyMap(), 6).isEmpty())
    }

    @Test
    fun `manual mode honours the configured shares`() {
        val distribution = allocator.manualDistribution(
            active = setOf(TransportType.WIFI, TransportType.CELLULAR),
            shares = mapOf(TransportType.WIFI to 3, TransportType.CELLULAR to 1),
            totalConnections = 8,
        )
        assertEquals(6, distribution[TransportType.WIFI])
        assertEquals(2, distribution[TransportType.CELLULAR])
        assertEquals(8, distribution.values.sum())
    }
}

class SpeedMeterTest {

    @Test
    fun `measures bytes per second from sampled deltas`() {
        var now = 0L
        val meter = SpeedMeter(clock = { now })
        meter.add(TransportType.WIFI, 1000)
        now = 1000L
        val first = meter.snapshot()[TransportType.WIFI] ?: 0.0
        assertTrue("expected positive speed, got $first", first > 900.0 && first < 1100.0)

        meter.add(TransportType.WIFI, 2000)
        now = 2000L
        val second = meter.snapshot()[TransportType.WIFI] ?: 0.0
        assertTrue("speed should rise, got $second", second > first)
    }

    @Test
    fun `idle transport decays towards zero`() {
        var now = 0L
        val meter = SpeedMeter(clock = { now }, smoothing = 0.5)
        meter.add(TransportType.CELLULAR, 100_000)
        now = 1000L
        meter.snapshot()
        var last = meter.current(TransportType.CELLULAR)
        repeat(12) {
            now += 1000L
            last = meter.snapshot()[TransportType.CELLULAR] ?: 0.0
        }
        assertTrue("speed should decay, got $last", last < 1.0)
    }
}
