package io.github.yamichi77.auraviewshare

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update

internal data class JpegFrame(val sequence: Long, val createdAtMillis: Long, val bytes: ByteArray)

internal class LatestFrame {
    private data class State(val open: Boolean, val frame: JpegFrame?)

    private val state = MutableStateFlow(State(open = true, frame = null))
    val latest get() = state.value.frame
    val updates: Flow<JpegFrame> = state.takeWhile { it.open }.mapNotNull { it.frame }

    fun publish(frame: JpegFrame) {
        state.update { if (it.open) State(open = true, frame) else it }
    }

    fun close() { state.value = State(open = false, frame = null) }
}

private const val BOUNDARY = "aura-view-frame"

internal fun Application.probeRoutes(
    page: String,
    latest: () -> JpegFrame?,
    frames: Flow<JpegFrame>,
    stats: () -> ProbeStats,
    metrics: ProbeMetrics,
    event: (String) -> Unit,
) {
    routing {
        get("/") {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondText(page, ContentType.Text.Html)
        }
        get("/latest.jpg") {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            val frame = latest()
            if (frame == null) {
                call.respondText("No frame yet", status = HttpStatusCode.ServiceUnavailable)
            } else {
                call.respondBytes(frame.bytes, ContentType.Image.JPEG)
                metrics.sent(frame.bytes.size)
            }
        }
        get("/stats.json") {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondText(stats().json(), ContentType.Application.Json)
        }
        get("/stream.mjpg") {
            val peer = call.request.local.remoteAddress
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondBytesWriter(ContentType.parse("multipart/x-mixed-replace; boundary=$BOUNDARY")) {
                metrics.viewers.incrementAndGet()
                event("mjpeg connected address=$peer")
                try {
                    frames.collect { frame ->
                        val header = ("--$BOUNDARY\r\nContent-Type: image/jpeg\r\n" +
                            "Content-Length: ${frame.bytes.size}\r\n\r\n").toByteArray()
                        writeFully(header)
                        writeFully(frame.bytes)
                        writeFully(byteArrayOf(13, 10))
                        flush()
                        metrics.sent(header.size + frame.bytes.size + 2)
                    }
                    writeFully("--$BOUNDARY--\r\n".toByteArray())
                } finally {
                    metrics.viewers.decrementAndGet()
                    event("mjpeg disconnected address=$peer")
                }
            }
        }
    }
}
