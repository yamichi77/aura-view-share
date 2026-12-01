package io.github.yamichi77.auraviewshare

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class RgbaPixelsTest {
    @Test
    fun copiesPaddedRowsWithoutDependingOnPaddingAfterTheLastRow() {
        val input = ByteBuffer.allocateDirect(22)
        input.putShort(123)
        input.putInt(0xff0000ff.toInt())
        input.putInt(0x00ff00ff)
        input.putInt(0x11223344)
        input.putInt(0x0000ffff)
        input.putInt(0xffffffff.toInt())
        input.flip()
        input.position(2)

        val output = IntArray(4)
        copyRgbaToArgb(input, 2, 2, 12, 4, output)

        assertArrayEquals(
            intArrayOf(0xffff0000.toInt(), 0xff00ff00.toInt(), 0xff0000ff.toInt(), -1),
            output,
        )
        assertEquals(76.245, sampleRgbaBrightness(input, 2, 2, 12, 4), 0.001)
        assertEquals(2, input.position())
    }

    @Test
    fun supportsPackedRowsAndOpaqueBlack() {
        val input = ByteBuffer.allocate(8).putInt(0x000000ff).putInt(0xff00ff80.toInt())
        input.flip()
        val output = IntArray(2)
        copyRgbaToArgb(input, 2, 1, 8, 4, output)
        assertEquals(0.0, sampleRgbaBrightness(input, 2, 1, 8, 4), 0.0)
        assertArrayEquals(intArrayOf(0xff000000.toInt(), 0x80ff00ff.toInt()), output)
    }

    @Test
    fun supportsNonAlignedPixelAndRowStrides() {
        val input = ByteBuffer.allocate(20)
            .putInt(0xffffffff.toInt()).put(0).putInt(0xff0000ff.toInt()).putShort(0)
            .putInt(0x00ff00ff).put(0).putInt(0x0000ffff)
        input.flip()
        val output = IntArray(4)
        copyRgbaToArgb(input, 2, 2, 11, 5, output)
        assertEquals(255.0, sampleRgbaBrightness(input, 2, 2, 11, 5), 0.0)
        assertArrayEquals(
            intArrayOf(-1, 0xffff0000.toInt(), 0xff00ff00.toInt(), 0xff0000ff.toInt()), output,
        )
    }

    @Test
    fun samplesAcrossPaddedRowsUsingThePixelStride() {
        val input = ByteBuffer.allocate(1_297)
        // The two sampled pixels are index 0 (blue) and index 257 (green).
        input.putInt(0, 0x0000ffff)
        input.putInt(653 + 128 * 5, 0x00ff00ff)
        assertEquals((29.07 + 149.685) / 2, sampleRgbaBrightness(input, 129, 2, 653, 5), 0.001)
    }
}
