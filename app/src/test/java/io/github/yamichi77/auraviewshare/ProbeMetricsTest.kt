package io.github.yamichi77.auraviewshare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProbeMetricsTest {
    @Test
    fun parsesProcessTicksAndReportsOneCoreAsOneHundredPercent() {
        val stat = "42 (name with a ) in it) S 1 2 3 4 5 6 7 8 9 10 120 80 0 0"
        assertEquals(200L, processCpuTicks(stat))
        assertEquals(150.0, cpuPercent(200, 500, 100, 2.0)!!, 0.0)
        assertNull(processCpuTicks("42 (truncated) S"))
        assertNull(cpuPercent(null, 200, 100, 2.0))
    }

    @Test
    fun samplesQuantitiesOverElapsedTimeAndResetsPerInterval() {
        val metrics = ProbeMetrics()
        repeat(15) { metrics.received() }
        metrics.encoded(1.0, 5.0, 2_000, 100.0)
        metrics.encoded(3.0, 7.0, 4_000, 200.0)
        metrics.sent(7_500)
        repeat(2) { metrics.viewerJoined() }

        val stats = metrics.sample(2.5)
        assertEquals(
            ProbeStats(
                inputFps = 6.0, jpegFps = 0.8, bitmapMsAvg = 2.0, bitmapMsMax = 3.0,
                jpegMsAvg = 6.0, jpegMsMax = 7.0, jpegKbAvg = 3.0, sentKbps = 24.0,
                brightness = 150.0, viewers = 2, encoding = true,
            ),
            stats,
        )
        assertEquals(ProbeStats(viewers = 2, encoding = true), metrics.sample(5.0))
    }

    @Test
    fun countsBothProtocolsAndKeepsDelaySamplesPerWebSocketViewer() {
        val metrics = ProbeMetrics()
        metrics.viewerJoined()
        val first = metrics.webSocketJoined("first")
        val second = metrics.webSocketJoined("second")
        metrics.displayed(first, 30)
        metrics.displayed(first, 50)
        metrics.displayed(second, 90)

        val stats = metrics.sample(5.0)
        assertEquals(3, stats.viewers)
        assertEquals(
            listOf(
                ViewerDisplayDelay(first, "first", 40.0, 50, 40.0, 50),
                ViewerDisplayDelay(second, "second", 90.0, 90, 90.0, 90),
            ),
            stats.displayDelays,
        )
        assertEquals(stats.displayDelays, metrics.sample(5.0).displayDelays)
        metrics.webSocketLeft(first)
        metrics.viewerLeft()
        val remaining = metrics.withViewers(stats)
        assertEquals(1, remaining.viewers)
        assertEquals(second, remaining.displayDelays.single().viewerId)
    }

    @Test
    fun rollsPercentilesOverTenSecondsAndKeepsTheSessionAverageAndMax() {
        var now = 0L
        val metrics = ProbeMetrics { now }
        val viewer = metrics.webSocketJoined("page")
        metrics.displayed(viewer, 18_000)
        now = 1_000
        for (delay in 1L..19L) metrics.displayed(viewer, delay)
        assertEquals(
            ViewerDisplayDelay(viewer, "page", 909.5, 18_000, 10.5, 19),
            metrics.withViewers(ProbeStats()).displayDelays.single(),
        )

        now = 10_000
        assertEquals(
            ViewerDisplayDelay(viewer, "page", 909.5, 18_000, 10.0, 19),
            metrics.withViewers(ProbeStats()).displayDelays.single(),
        )
        now = 11_000
        assertEquals(
            ViewerDisplayDelay(viewer, "page", 909.5, 18_000, null, null),
            metrics.withViewers(ProbeStats()).displayDelays.single(),
        )
    }
}
