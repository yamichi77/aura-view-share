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
        metrics.viewers.set(2)

        val stats = metrics.sample(2.5)
        assertEquals(
            ProbeStats(
                inputFps = 6.0, jpegFps = 0.8, bitmapMsAvg = 2.0, bitmapMsMax = 3.0,
                jpegMsAvg = 6.0, jpegMsMax = 7.0, jpegKbAvg = 3.0, sentKbps = 24.0,
                brightness = 150.0, viewers = 2,
            ),
            stats,
        )
        assertEquals(ProbeStats(viewers = 2), metrics.sample(5.0))
    }
}
