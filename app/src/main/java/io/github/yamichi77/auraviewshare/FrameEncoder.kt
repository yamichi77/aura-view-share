package io.github.yamichi77.auraviewshare

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentLinkedQueue

internal class FrameEncoder(
    private val context: Context,
    private val settings: CaptureSettings,
    private val frames: LatestFrame,
    private val metrics: ProbeMetrics,
    private val onError: (Exception) -> Unit,
) {
    private data class Pending(val image: Image, val receivedAt: Long)
    private data class SampleEvent(val label: String, val at: Long)

    private val width = settings.size.width
    private val height = settings.size.height
    private val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
    val surface get() = reader.surface
    private val worker = HandlerThread("AuraViewJpeg").apply { start() }
    private val handler = Handler(worker.looper)
    private var fallbackPixels: IntArray? = null
    private val output = ByteArrayOutputStream()
    private val events = ConcurrentLinkedQueue<SampleEvent>()
    private val queue = EncodingQueue<Pending>((1000L + settings.fps - 1) / settings.fps)
    private var bitmap: Bitmap? = null
    private var paddedBitmap: Bitmap? = null
    private var paddedBuffer: ByteBuffer? = null
    private var cropCanvas: Canvas? = null
    private val crop = Rect(0, 0, width, height)
    private var scheduled = false
    private var sequence = 0L
    @Volatile private var closed = false

    private val encodePending = Runnable {
        scheduled = false
        if (!closed) {
            val encoding = metrics.isEncoding()
            val frame = queue.takeReady(encoding, SystemClock.uptimeMillis())
            if (frame != null) {
                try {
                    encode(frame)
                } catch (error: Exception) {
                    onError(error)
                }
            } else if (!encoding) {
                // The retained image must be served in preference to an older JPEG.
                frames.discardCachedFrame()
            }
        }
    }

    init {
        reader.setOnImageAvailableListener({ source ->
            if (!closed) {
                try {
                    source.acquireLatestImage()?.let { image ->
                        metrics.received()
                        queue.replace(Pending(image, SystemClock.elapsedRealtimeNanos()))?.image?.close()
                        val encoding = metrics.isEncoding()
                        if (!encoding) frames.discardCachedFrame()
                        scheduleEncode(encoding)
                    }
                } catch (error: Exception) {
                    onError(error)
                }
            }
        }, handler)
    }

    private fun scheduleEncode(encoding: Boolean) {
        if (closed || scheduled) return
        val at = queue.readyAt(encoding, SystemClock.uptimeMillis()) ?: return
        scheduled = handler.postAtTime(encodePending, at)
    }

    fun requestEncode() {
        handler.post { scheduleEncode(metrics.isEncoding()) }
    }

    private fun encode(pending: Pending) {
        val bitmapStart = SystemClock.elapsedRealtimeNanos()
        val target = bitmap ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            it.setHasAlpha(false)
            bitmap = it
        }
        val brightness = pending.image.use { image ->
            val plane = image.planes[0]
            val source = plane.buffer
            val luminance = sampleRgbaBrightness(source, width, height, plane.rowStride, plane.pixelStride)
            copyToBitmap(source, plane.rowStride, plane.pixelStride, target)
            luminance
        }
        val jpegStart = SystemClock.elapsedRealtimeNanos()
        output.reset()
        check(target.compress(Bitmap.CompressFormat.JPEG, settings.quality, output)) {
            "JPEG compression failed"
        }
        val bytes = output.toByteArray()
        val jpegEnd = SystemClock.elapsedRealtimeNanos()
        val frame = JpegFrame(++sequence, System.currentTimeMillis(), bytes)
        metrics.encoded((jpegStart - bitmapStart) / 1e6, (jpegEnd - jpegStart) / 1e6, bytes.size, brightness)
        frames.publish(frame, pending.receivedAt)
        while (true) {
            val event = events.peek() ?: break
            if (event.at > pending.receivedAt) break
            events.poll()
            ProbeLog.sample(context, frame, event.label)
        }
    }

    private fun copyToBitmap(source: ByteBuffer, rowStride: Int, pixelStride: Int, target: Bitmap) {
        if (pixelStride != 4 || rowStride % 4 != 0) {
            val pixels = fallbackPixels ?: IntArray(width * height).also { fallbackPixels = it }
            copyRgbaToArgb(source, width, height, rowStride, pixelStride, pixels)
            target.setPixels(pixels, 0, width, 0, 0, width, height)
            return
        }
        if (rowStride == target.rowBytes) {
            target.copyPixelsFromBuffer(source)
            return
        }

        val paddedWidth = rowStride / 4
        val padded = paddedBitmap?.takeIf { it.width == paddedWidth }
            ?: Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888).also {
                it.setHasAlpha(false)
                paddedBitmap?.recycle()
                paddedBitmap = it
            }
        val pixels = if (source.remaining() >= padded.byteCount) source else {
            // Image.Plane can omit the padding at the end of the last row.
            val buffer = paddedBuffer?.takeIf { it.capacity() == padded.byteCount }
                ?: ByteBuffer.allocateDirect(padded.byteCount).also { paddedBuffer = it }
            buffer.clear()
            buffer.put(source)
            buffer.rewind()
            buffer
        }
        padded.copyPixelsFromBuffer(pixels)
        val canvas = cropCanvas ?: Canvas(target).also { cropCanvas = it }
        canvas.drawBitmap(padded, crop, crop, null)
    }

    fun sampleAfter(label: String) {
        if (metrics.isEncoding()) events.add(SampleEvent(label, SystemClock.elapsedRealtimeNanos()))
    }

    fun close(lastFrame: JpegFrame?) {
        closed = true
        handler.post {
            handler.removeCallbacks(encodePending)
            queue.replace(null)?.image?.close()
            reader.close()
            bitmap?.recycle()
            paddedBitmap?.recycle()
            while (true) {
                val event = events.poll() ?: break
                if (lastFrame != null) {
                    ProbeLog.sample(context, lastFrame, "${event.label}-last-before")
                }
            }
            worker.quitSafely()
        }
    }
}
