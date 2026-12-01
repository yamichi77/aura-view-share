package io.github.yamichi77.auraviewshare

import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.ceil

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

internal data class ViewerDisplayDelay(
    val viewerId: Long,
    val pageId: String?,
    val displayDelayMsAvg: Double?,
    val displayDelayMsMax: Long?,
    val p50Ms: Double?,
    val p95Ms: Long?,
)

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
    val cpuFrequencyMhz: Double? = null,
    val thermalStatus: Int? = null,
    val thermalHeadroom: Double? = null,
    val batteryTempC: Double? = null,
    val viewers: Int = 0,
    val encoding: Boolean = false,
    val displayDelays: List<ViewerDisplayDelay> = emptyList(),
) {
    private fun fields(): Map<String, Number?> = linkedMapOf(
        "inputFps" to inputFps, "jpegFps" to jpegFps,
        "bitmapMsAvg" to bitmapMsAvg, "bitmapMsMax" to bitmapMsMax,
        "jpegMsAvg" to jpegMsAvg, "jpegMsMax" to jpegMsMax,
        "jpegKbAvg" to jpegKbAvg, "sentKbps" to sentKbps, "brightness" to brightness,
        "cpuPercent" to cpuPercent, "thermalStatus" to thermalStatus,
        "thermalHeadroom" to thermalHeadroom, "batteryTempC" to batteryTempC, "viewers" to viewers,
    ).apply { cpuFrequencyMhz?.let { put("cpuFrequencyMhz", it) } }

    fun json() = buildJsonObject {
        for ((key, value) in fields()) put(key, value)
        put("encoding", encoding)
        put("displayDelays", JsonArray(displayDelays.map { delay ->
            buildJsonObject {
                put("viewerId", delay.viewerId)
                put("pageId", delay.pageId)
                put("displayDelayMsAvg", delay.displayDelayMsAvg)
                put("displayDelayMsMax", delay.displayDelayMsMax)
                put("p50Ms", delay.p50Ms)
                put("p95Ms", delay.p95Ms)
            }
        }))
    }.toString()

    fun logLine() = fields().entries.joinToString(" ", "stats ") { (key, value) ->
        "$key=${format(value)}"
    } + " encoding=$encoding" + displayDelays.joinToString(", ", " displayDelays=[", "]") { delay ->
        "viewerId=${delay.viewerId} displayDelayMsAvg=${format(delay.displayDelayMsAvg)} " +
            "displayDelayMsMax=${format(delay.displayDelayMsMax)} " +
            "p50Ms=${format(delay.p50Ms)} p95Ms=${format(delay.p95Ms)}"
    }

    private fun format(value: Number?) =
        if (value is Double) String.format(Locale.ROOT, "%.2f", value) else value ?: "n/a"
}

internal class ProbeMetrics(private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L }) {
    private data class TimedDelay(val atMillis: Long, val delayMillis: Long)

    private class DelaySamples(val pageId: String?) {
        private var count = 0L
        private var total = 0.0
        private var max: Long? = null
        private val recent = ArrayDeque<TimedDelay>()

        fun record(atMillis: Long, delayMillis: Long) {
            count++
            total += delayMillis
            max = maxOf(max ?: 0, delayMillis)
            expire(atMillis)
            recent.addLast(TimedDelay(atMillis, delayMillis))
        }

        fun snapshot(id: Long, atMillis: Long): ViewerDisplayDelay {
            expire(atMillis)
            val sorted = recent.map { it.delayMillis }.sorted()
            val median = if (sorted.isEmpty()) null else {
                (sorted[(sorted.size - 1) / 2].toDouble() + sorted[sorted.size / 2]) / 2
            }
            val p95 = sorted.getOrNull(ceil(sorted.size * 0.95).toInt() - 1)
            return ViewerDisplayDelay(id, pageId, if (count == 0L) null else total / count, max, median, p95)
        }

        private fun expire(atMillis: Long) {
            while (recent.isNotEmpty() && atMillis - recent.first().atMillis >= 10_000L) {
                recent.removeFirst()
            }
        }
    }

    private val viewerCount = MutableStateFlow(0)
    val viewers = viewerCount.asStateFlow()
    private val webSocketCount = MutableStateFlow(0)
    private val webSocketViewers = mutableMapOf<Long, DelaySamples>()
    private var latestRequestedAt: Long? = null
    private var nextViewerId = 0L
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
    fun viewerJoined() { viewerCount.value++ }

    @Synchronized
    fun viewerLeft() { viewerCount.value-- }

    @Synchronized
    fun latestRequested() { latestRequestedAt = nowMillis() }

    @Synchronized
    fun isEncoding(): Boolean = hasDemand(nowMillis())

    private fun hasDemand(now: Long): Boolean =
        viewerCount.value > 0 || latestRequestedAt?.let { now - it in 0L until 3_000L } == true

    @Synchronized
    fun webSocketJoined(pageId: String?): Long {
        val id = ++nextViewerId
        webSocketViewers[id] = DelaySamples(pageId)
        webSocketCount.value = webSocketViewers.size
        viewerJoined()
        return id
    }

    @Synchronized
    fun webSocketLeft(id: Long) {
        if (webSocketViewers.remove(id) == null) return
        viewerLeft()
        webSocketCount.value = webSocketViewers.size
    }

    suspend fun awaitWebSocketsClosed() {
        webSocketCount.first { it == 0 }
    }

    @Synchronized
    fun displayed(id: Long, delayMillis: Long) {
        val viewer = webSocketViewers[id] ?: return
        if (delayMillis < 0) return
        viewer.record(nowMillis(), delayMillis)
    }

    @Synchronized
    fun withViewers(stats: ProbeStats): ProbeStats {
        val now = nowMillis()
        return stats.copy(
            viewers = viewerCount.value,
            encoding = hasDemand(now),
            displayDelays = webSocketViewers.map { (id, samples) -> samples.snapshot(id, now) },
        )
    }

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
        val stats = withViewers(ProbeStats(
            inputFps = inputCount / seconds,
            jpegFps = jpegCount / seconds,
            bitmapMsAvg = (bitmapTotal / jpegCount).takeIf { hasJpeg },
            bitmapMsMax = bitmapMax.takeIf { hasJpeg },
            jpegMsAvg = (jpegTotal / jpegCount).takeIf { hasJpeg },
            jpegMsMax = jpegMax.takeIf { hasJpeg },
            jpegKbAvg = (jpegBytes / 1000.0 / jpegCount).takeIf { hasJpeg },
            sentKbps = sentBytes * 8.0 / 1000.0 / seconds,
            brightness = (luminanceTotal / jpegCount).takeIf { hasJpeg },
        ))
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
