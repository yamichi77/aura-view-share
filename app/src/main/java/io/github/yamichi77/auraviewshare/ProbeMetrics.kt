package io.github.yamichi77.auraviewshare

import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

internal fun processCpuTicks(stat: String): Long? {
    // The comm field can contain spaces and parentheses.
    val endOfName = stat.lastIndexOf(')')
    if (endOfName < 0) return null
    val fields = stat.substring(endOfName + 1).trim().split(Regex("\\s+"))
    val user = fields.getOrNull(11)?.toLongOrNull() ?: return null
    val system = fields.getOrNull(12)?.toLongOrNull() ?: return null
    return user + system
}

internal fun cpuPercent(previous: Long?, current: Long?, ticksPerSecond: Long, seconds: Double): Double? {
    if (previous == null || current == null || current < previous || ticksPerSecond <= 0 || seconds <= 0) {
        return null
    }
    return (current - previous) * 100.0 / ticksPerSecond / seconds
}

internal data class ProbeStats(
    val inputFps: Double = 0.0,
    val jpegFps: Double = 0.0,
    val bitmapMsAvg: Double? = null,
    val bitmapMsMax: Double? = null,
    val jpegMsAvg: Double? = null,
    val jpegMsMax: Double? = null,
    val jpegKbAvg: Double? = null,
    val sentKbps: Double = 0.0,
    val brightness: Double? = null,
    val cpuPercent: Double? = null,
    val thermalStatus: Int? = null,
    val thermalHeadroom: Double? = null,
    val batteryTempC: Double? = null,
    val viewers: Int = 0,
) {
    fun fields(): Map<String, Number?> = linkedMapOf(
        "inputFps" to inputFps, "jpegFps" to jpegFps,
        "bitmapMsAvg" to bitmapMsAvg, "bitmapMsMax" to bitmapMsMax,
        "jpegMsAvg" to jpegMsAvg, "jpegMsMax" to jpegMsMax,
        "jpegKbAvg" to jpegKbAvg, "sentKbps" to sentKbps, "brightness" to brightness,
        "cpuPercent" to cpuPercent, "thermalStatus" to thermalStatus,
        "thermalHeadroom" to thermalHeadroom, "batteryTempC" to batteryTempC, "viewers" to viewers,
    )

    fun json() = fields().entries.joinToString(",", "{", "}") { (key, value) ->
        "\"$key\":${value ?: "null"}"
    }

    fun logLine() = fields().entries.joinToString(" ", "stats ") { (key, value) ->
        "$key=${if (value is Double) String.format(Locale.ROOT, "%.2f", value) else value ?: "n/a"}"
    }
}

internal class ProbeMetrics {
    val viewers = AtomicInteger()
    private var inputCount = 0L
    private var jpegCount = 0L
    private var bitmapTotal = 0.0
    private var bitmapMax = 0.0
    private var jpegTotal = 0.0
    private var jpegMax = 0.0
    private var jpegBytes = 0L
    private var luminanceTotal = 0.0
    private var sentBytes = 0L

    @Synchronized
    fun received() { inputCount++ }

    @Synchronized
    fun encoded(bitmapMs: Double, jpegMs: Double, bytes: Int, brightness: Double) {
        jpegCount++
        bitmapTotal += bitmapMs
        bitmapMax = maxOf(bitmapMax, bitmapMs)
        jpegTotal += jpegMs
        jpegMax = maxOf(jpegMax, jpegMs)
        jpegBytes += bytes
        luminanceTotal += brightness
    }

    @Synchronized
    fun sent(bytes: Int) { sentBytes += bytes }

    @Synchronized
    fun sample(seconds: Double): ProbeStats {
        val hasJpeg = jpegCount > 0
        val stats = ProbeStats(
            inputFps = inputCount / seconds,
            jpegFps = jpegCount / seconds,
            bitmapMsAvg = (bitmapTotal / jpegCount).takeIf { hasJpeg },
            bitmapMsMax = bitmapMax.takeIf { hasJpeg },
            jpegMsAvg = (jpegTotal / jpegCount).takeIf { hasJpeg },
            jpegMsMax = jpegMax.takeIf { hasJpeg },
            jpegKbAvg = (jpegBytes / 1000.0 / jpegCount).takeIf { hasJpeg },
            sentKbps = sentBytes * 8.0 / 1000.0 / seconds,
            brightness = (luminanceTotal / jpegCount).takeIf { hasJpeg },
            viewers = viewers.get(),
        )
        inputCount = 0
        jpegCount = 0
        bitmapTotal = 0.0
        bitmapMax = 0.0
        jpegTotal = 0.0
        jpegMax = 0.0
        jpegBytes = 0
        luminanceTotal = 0.0
        sentBytes = 0
        return stats
    }
}
