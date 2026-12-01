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
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull

private const val BOUNDARY = "aura-view-frame"

internal fun Application.probeRoutes(
    viewerPage: String,
    probePage: String,
    frames: Flow<JpegFrame>,
    stats: () -> ProbeStats,
    metrics: ProbeMetrics,
    requestEncode: () -> Unit,
    event: (String) -> Unit,
) {
    routing {
        get("/") {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondText(viewerPage, ContentType.Text.Html)
        }
        get("/probe") {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondText(probePage, ContentType.Text.Html)
        }
        get("/latest.jpg") {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            metrics.latestRequested()
            requestEncode()
            val frame = withTimeoutOrNull(1_000) { frames.firstOrNull() }
            if (frame == null) {
                call.respondText("No frame yet", status = HttpStatusCode.ServiceUnavailable)
            } else {
                call.respondBytes(frame.bytes, ContentType.Image.JPEG)
                metrics.sent(frame.bytes.size)
            }
        }
        get("/stats.json") {
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondText(metrics.withViewers(stats()).json(), ContentType.Application.Json)
        }
        get("/stream.mjpg") {
            val peer = call.request.local.remoteAddress
            call.response.header(HttpHeaders.CacheControl, "no-store")
            call.respondBytesWriter(ContentType.parse("multipart/x-mixed-replace; boundary=$BOUNDARY")) {
                metrics.viewerJoined()
                try {
                    requestEncode()
                    event("mjpeg connected address=$peer")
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
                    metrics.viewerLeft()
                    event("mjpeg disconnected address=$peer")
                }
            }
        }
    }
}
