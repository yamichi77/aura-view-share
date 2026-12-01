package io.github.yamichi77.auraviewshare

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal fun copyRgbaToArgb(
    source: ByteBuffer,
    width: Int,
    height: Int,
    rowStride: Int,
    pixelStride: Int,
    destination: IntArray,
) {
    val bytes = source.slice().order(ByteOrder.BIG_ENDIAN)
    val pixelCount = width * height
    if (pixelStride == 4 && rowStride % 4 == 0) {
        val rgba = bytes.asIntBuffer()
        if (rowStride == width * 4) {
            rgba.get(destination, 0, pixelCount)
        } else {
            for (row in 0 until height) {
                rgba.position(row * (rowStride / 4))
                rgba.get(destination, row * width, width)
            }
        }
        for (index in 0 until pixelCount) {
            destination[index] = Integer.rotateRight(destination[index], 8)
        }
    } else {
        for (row in 0 until height) {
            for (column in 0 until width) {
                val rgba = bytes.getInt(row * rowStride + column * pixelStride)
                destination[row * width + column] = Integer.rotateRight(rgba, 8)
            }
        }
    }

}

internal fun sampleRgbaBrightness(
    source: ByteBuffer,
    width: Int,
    height: Int,
    rowStride: Int,
    pixelStride: Int,
): Double {
    val bytes = source.slice()
    var luminance = 0L
    var samples = 0
    for (index in 0 until width * height step 257) {
        val offset = index / width * rowStride + index % width * pixelStride
        val red = bytes.get(offset).toInt() and 255
        val green = bytes.get(offset + 1).toInt() and 255
        val blue = bytes.get(offset + 2).toInt() and 255
        luminance += 299 * red + 587 * green + 114 * blue
        samples++
    }
    return luminance / (1000.0 * samples)
}
