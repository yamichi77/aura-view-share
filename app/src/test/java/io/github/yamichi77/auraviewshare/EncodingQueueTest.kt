package io.github.yamichi77.auraviewshare

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EncodingQueueTest {
    @Test
    fun aViewerWakesTheEncoderWithoutAnotherIncomingImage() {
        var now = 100L
        val metrics = ProbeMetrics { now }
        val queue = EncodingQueue<String>(67)
        queue.replace("old")
        assertEquals("old", queue.replace("latest"))
        assertNull(queue.readyAt(metrics.isEncoding(), now))
        assertNull(queue.takeReady(metrics.isEncoding(), now))

        val viewer = metrics.webSocketJoined(null)
        assertEquals(now, queue.readyAt(metrics.isEncoding(), now))
        assertEquals("latest", queue.takeReady(metrics.isEncoding(), now))
        assertNull(queue.readyAt(metrics.isEncoding(), now))

        queue.replace("next")
        now += 20
        assertEquals(167L, queue.readyAt(metrics.isEncoding(), now))
        assertNull(queue.takeReady(metrics.isEncoding(), now))
        metrics.webSocketLeft(viewer)
        now = 167
        assertNull(queue.takeReady(metrics.isEncoding(), now))
        metrics.viewerJoined()
        assertEquals("next", queue.takeReady(metrics.isEncoding(), now))
    }

    @Test
    fun latestJpegRequestKeepsDemandForThreeSecondsAndRenewsIt() {
        var now = 0L
        val metrics = ProbeMetrics { now }
        assertFalse(metrics.withViewers(ProbeStats()).encoding)
        metrics.latestRequested()
        now = 2_999
        assertTrue(metrics.withViewers(ProbeStats()).encoding)
        metrics.latestRequested()
        now = 5_998
        assertTrue(metrics.isEncoding())
        now = 5_999
        assertFalse(metrics.isEncoding())
    }
}
