package io.github.yamichi77.auraviewshare

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import java.io.ByteArrayOutputStream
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
    private val pixels = IntArray(width * height)
    private val output = ByteArrayOutputStream()
    private val events = ConcurrentLinkedQueue<SampleEvent>()
    private val intervalMillis = (1000L + settings.fps - 1) / settings.fps
    private var bitmap: Bitmap? = null
    private var pending: Pending? = null
    private var nextEncodeAt = 0L
    private var scheduled = false
    private var sequence = 0L
    @Volatile private var closed = false

    init {
        reader.setOnImageAvailableListener({ source ->
            if (!closed) {
                try {
                    source.acquireLatestImage()?.let { image ->
                        metrics.received()
                        pending?.image?.close()
                        pending = Pending(image, SystemClock.elapsedRealtimeNanos())
                        // Keep one scheduled encode even if the producer never sends another image.
                        if (!scheduled) {
                            scheduled = true
                            handler.postAtTime(encodePending, maxOf(nextEncodeAt, SystemClock.uptimeMillis()))
                        }
                    }
                } catch (error: Exception) {
                    onError(error)
                }
            }
        }, handler)
    }

    private val encodePending = Runnable {
        scheduled = false
        if (!closed) {
            pending?.let { frame ->
                pending = null
                nextEncodeAt = SystemClock.uptimeMillis() + intervalMillis
                try {
                    encode(frame)
                } catch (error: Exception) {
                    onError(error)
                }
            }
        }
    }

    private fun encode(pending: Pending) {
        val bitmapStart = SystemClock.elapsedRealtimeNanos()
        val brightness = pending.image.use { image ->
            val plane = image.planes[0]
            copyRgbaToArgb(plane.buffer, width, height, plane.rowStride, plane.pixelStride, pixels)
        }
        val target = bitmap ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            .also { it.setHasAlpha(false); bitmap = it }
        target.setPixels(pixels, 0, width, 0, 0, width, height)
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

    fun sampleAfter(label: String) {
        events.add(SampleEvent(label, SystemClock.elapsedRealtimeNanos()))
    }

    fun close(lastFrame: JpegFrame?) {
        closed = true
        handler.post {
            handler.removeCallbacks(encodePending)
            pending?.image?.close()
            pending = null
            reader.close()
            bitmap?.recycle()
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
