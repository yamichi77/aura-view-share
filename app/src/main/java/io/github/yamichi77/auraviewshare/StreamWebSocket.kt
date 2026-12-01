package io.github.yamichi77.auraviewshare

import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.request.*
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

private val pageIdPattern = Regex("[0-9a-f]{32}")

internal fun Application.streamWebSockets(
    frames: LatestFrame,
    width: Int,
    height: Int,
    fps: Int,
    metrics: ProbeMetrics,
    requestEncode: () -> Unit,
    event: (String) -> Unit,
) {
    install(WebSockets) {
        pingPeriodMillis = 5_000
        timeoutMillis = 15_000
        maxFrameSize = 4 * 1024 * 1024L
    }
    val hello = """{"type":"hello","width":$width,"height":$height,"fps":$fps}"""
    routing {
        webSocket("/ws") {
            val address = call.request.local.remoteAddress
            // The page matches its own measurement in /stats.json without using the phone's clock.
            val pageId = call.request.queryParameters["page"]?.takeIf(pageIdPattern::matches)
            val viewerId = metrics.webSocketJoined(pageId)
            try {
                requestEncode()
                event("websocket connected address=$address viewerId=$viewerId")
                send(Frame.Text(hello))
                streamFrames(frames, metrics, viewerId)
            } finally {
                metrics.webSocketLeft(viewerId)
                event("websocket disconnected address=$address viewerId=$viewerId")
            }
        }
    }
}

private suspend fun DefaultWebSocketServerSession.streamFrames(
    frames: LatestFrame,
    metrics: ProbeMetrics,
    viewerId: Long,
) = coroutineScope {
    val window = FrameAckWindow()
    val changed = Channel<Unit>(Channel.CONFLATED)
    val observer = launch { frames.snapshots.collect { changed.trySend(Unit) } }
    var stateSent: StreamState? = null
    try {
        while (true) {
            val snapshot = frames.snapshots.value
            if (snapshot.status != stateSent) {
                send(Frame.Text("""{"type":"state","state":"${snapshot.status.wireName}"}"""))
                stateSent = snapshot.status
            }
            if (snapshot.status == StreamState.STOPPING) {
                close()
                flush()
                break
            }
            window.next(snapshot.frame)?.let { frame ->
                val packet = frame.webSocketPacket()
                send(Frame.Binary(fin = true, data = packet))
                metrics.sent(packet.size)
            }
            val connected = select {
                incoming.onReceiveCatching { incomingFrame ->
                    val receivedAtMillis = System.currentTimeMillis()
                    val sequence = incomingFrame.getOrNull()?.ackSequence()
                    val displayed = sequence?.let(window::acknowledge)
                    if (displayed != null) {
                        // Both timestamps are on AURA. The ACK return trip makes this longer
                        // than one-way display delay from JPEG completion to the browser.
                        metrics.displayed(viewerId, receivedAtMillis - displayed.createdAtMillis)
                    }
                    incomingFrame.isSuccess
                }
                changed.onReceive { true }
            }
            if (!connected) break
        }
    } finally {
        observer.cancel()
    }
}

private fun Frame.ackSequence(): Long? {
    if (this !is Frame.Text || data.size > 256) return null
    val message = try {
        Json.parseToJsonElement(readText()) as? JsonObject ?: return null
    } catch (_: IllegalArgumentException) {
        return null
    }
    if (message["type"] != JsonPrimitive("ack")) return null
    val sequence = message["seq"] as? JsonPrimitive ?: return null
    return sequence.takeUnless { it.isString }?.longOrNull
}
