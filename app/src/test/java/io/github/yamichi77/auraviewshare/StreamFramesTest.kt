package io.github.yamichi77.auraviewshare

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamFramesTest {
    @Test
    fun putsTwoBigEndianInt64FieldsBeforeTheJpeg() {
        val frame = JpegFrame(0x0102030405060708, 0x1112131415161718, byteArrayOf(-1, -40, -1, -39))
        assertArrayEquals(
            byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 0x11, 0x12, 0x13, 0x14, 0x15, 0x16, 0x17, 0x18, -1, -40, -1, -39),
            frame.webSocketPacket(),
        )
    }

    @Test
    fun sendsTheNewestUnsentFrameOnMatchingAckEvenIfCaptureHasPaused() {
        val window = FrameAckWindow()
        val first = frame(1)
        val last = frame(3)
        assertEquals(first, window.next(first))
        assertNull(window.next(frame(2)))
        assertNull(window.acknowledge(2))
        assertNull(window.next(last))
        assertEquals(first, window.acknowledge(1))
        assertEquals(last, window.next(last))
        assertNull(window.acknowledge(1))
        assertEquals(last, window.acknowledge(3))
        assertNull(window.next(last))
    }

    @Test
    fun remainsOffUntilAFrameReceivedAfterScreenOnIsEncoded() {
        val frames = LatestFrame()
        frames.publish(frame(1), 100)
        frames.screenOff()
        assertEquals(StreamState.GLASSES_OFF, frames.snapshots.value.status)
        assertEquals(1L, frames.latest?.sequence)

        frames.screenOn(300)
        frames.publish(frame(2), 200)
        assertEquals(StreamState.GLASSES_OFF, frames.snapshots.value.status)
        frames.publish(frame(3), 300)
        assertEquals(StreamState.STREAMING, frames.snapshots.value.status)
        assertEquals(3L, frames.latest?.sequence)
    }

    private fun frame(sequence: Long) = JpegFrame(sequence, 123, byteArrayOf())
}
