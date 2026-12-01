package io.github.yamichi77.auraviewshare

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProbeHttpTest {
    private val jpeg = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xd9.toByte())
    private val frame = JpegFrame(1, 123, jpeg)

    @Test
    fun servesBothPagesLatestImageAndJson() = testApplication {
        val frames = LatestFrame()
        val viewer = File("src/main/assets/viewer.html").readText()
        val probe = File("src/main/assets/probe.html").readText()
        val metrics = ProbeMetrics()
        var requests = 0
        application {
            probeRoutes(viewer, probe, frames.updates, { ProbeStats() }, metrics, {
                assertTrue(metrics.isEncoding())
                if (++requests == 2) frames.publish(frame, 0)
            }, {})
        }
        val root = client.get("/")
        assertEquals(HttpStatusCode.OK, root.status)
        assertTrue(root.headers[HttpHeaders.ContentType].orEmpty().startsWith("text/html"))
        assertEquals(viewer, root.bodyAsText())
        val probeResponse = client.get("/probe")
        assertEquals(HttpStatusCode.OK, probeResponse.status)
        assertTrue(probeResponse.headers[HttpHeaders.ContentType].orEmpty().startsWith("text/html"))
        assertEquals(probe, probeResponse.bodyAsText())

        assertEquals(HttpStatusCode.ServiceUnavailable, client.get("/latest.jpg").status)
        val latest = client.get("/latest.jpg")
        assertEquals(HttpStatusCode.OK, latest.status)
        assertEquals("image/jpeg", latest.headers[HttpHeaders.ContentType])
        assertEquals("no-store", latest.headers[HttpHeaders.CacheControl])
        assertArrayEquals(jpeg, latest.bodyAsBytes())

        val stats = client.get("/stats.json")
        assertEquals(HttpStatusCode.OK, stats.status)
        assertTrue(stats.headers[HttpHeaders.ContentType].orEmpty().startsWith("application/json"))
        assertTrue(stats.bodyAsText().contains("\"inputFps\":0.0"))
        assertTrue(stats.bodyAsText().contains("\"thermalHeadroom\":null"))
        assertTrue(stats.bodyAsText().contains("\"viewers\":0"))
        assertTrue(stats.bodyAsText().contains("\"encoding\":true"))
    }

    @Test
    fun writesAMultipartJpegWithTheAdvertisedBoundaryAndLength() = testApplication {
        val metrics = ProbeMetrics()
        val events = mutableListOf<String>()
        application {
            probeRoutes("", "", flowOf(frame), { ProbeStats() }, metrics, {
                assertTrue(metrics.isEncoding())
            }, events::add)
        }
        val response = client.get("/stream.mjpg")
        assertEquals(HttpStatusCode.OK, response.status)
        val type = response.headers[HttpHeaders.ContentType].orEmpty()
        assertTrue(type.startsWith("multipart/x-mixed-replace; boundary="))
        val boundary = type.substringAfter("boundary=")
        val part = "--$boundary\r\nContent-Type: image/jpeg\r\nContent-Length: 4\r\n\r\n".toByteArray()
        assertArrayEquals(part + jpeg + "\r\n--$boundary--\r\n".toByteArray(), response.bodyAsBytes())
        assertTrue(events[0].startsWith("mjpeg connected address="))
        assertTrue(events[1].startsWith("mjpeg disconnected address="))
        assertEquals(0, metrics.viewers.value)
    }

    @Test
    fun streamsOnlyOneFrameUntilAckAndDeliversStateChangesEvenWhenWaiting() = testApplication {
        val frames = LatestFrame()
        val metrics = ProbeMetrics()
        val pageId = "a".repeat(32)
        application {
            probeRoutes("", "", frames.updates, { ProbeStats() }, metrics, {}, {})
            streamWebSockets(frames, 960, 600, 15, metrics, {
                assertTrue(metrics.isEncoding())
                frames.publish(frame.copy(createdAtMillis = System.currentTimeMillis()), 100)
            }, {})
        }
        val viewer = createClient { install(WebSockets) }

        withTimeout(5_000) {
            viewer.webSocket("/ws?page=$pageId") {
                assertEquals(
                    """{"type":"hello","width":960,"height":600,"fps":15}""",
                    (incoming.receive() as Frame.Text).readText(),
                )
                assertEquals("""{"type":"state","state":"streaming"}""", (incoming.receive() as Frame.Text).readText())
                assertEquals(1L, ByteBuffer.wrap((incoming.receive() as Frame.Binary).data).long)

                frames.publish(frame.copy(sequence = 2), 200)
                frames.publish(frame.copy(sequence = 3), 300)
                frames.screenOff()
                assertEquals("""{"type":"state","state":"glasses_off"}""", (incoming.receive() as Frame.Text).readText())
                send(Frame.Text("""{"type":"ack","seq":2}"""))
                assertNull(withTimeoutOrNull(150) { incoming.receive() })

                send(Frame.Text("""{"seq":1,"type":"ack"}"""))
                assertEquals(3L, ByteBuffer.wrap((incoming.receive() as Frame.Binary).data).long)
                val stats = Json.parseToJsonElement(client.get("/stats.json").bodyAsText()).jsonObject
                assertEquals("1", stats.getValue("viewers").jsonPrimitive.content)
                val delay = stats.getValue("displayDelays").jsonArray.single().jsonObject
                assertEquals(pageId, delay.getValue("pageId").jsonPrimitive.content)
                assertTrue(delay.getValue("displayDelayMsAvg").jsonPrimitive.content.toDouble() >= 0)
                assertTrue(delay.getValue("displayDelayMsMax").jsonPrimitive.content.toLong() >= 0)
                assertTrue(delay.getValue("p50Ms").jsonPrimitive.content.toDouble() >= 0)
                assertTrue(delay.getValue("p95Ms").jsonPrimitive.content.toLong() >= 0)

                frames.screenOn(400)
                frames.publish(frame.copy(sequence = 4), 400)
                assertEquals("""{"type":"state","state":"streaming"}""", (incoming.receive() as Frame.Text).readText())
                frames.close()
                assertEquals("""{"type":"state","state":"stopping"}""", (incoming.receive() as Frame.Text).readText())
                assertTrue(incoming.receiveCatching().isClosed)
            }
            metrics.awaitWebSocketsClosed()
        }
        assertEquals(0, metrics.viewers.value)
    }

    @Test
    fun skipsIntermediateFramesAndClosesCollectors() = runTest {
        val frames = LatestFrame()
        val first = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val newest = CompletableDeferred<Unit>()
        val received = mutableListOf<Long>()

        val client = launch {
            frames.updates.collect {
                received.add(it.sequence)
                if (it.sequence == 1L) {
                    first.complete(Unit)
                    resume.await()
                } else {
                    newest.complete(Unit)
                }
            }
        }
        frames.publish(frame, 100)
        first.await()
        frames.publish(frame.copy(sequence = 2), 200)
        frames.publish(frame.copy(sequence = 3), 300)
        resume.complete(Unit)
        newest.await()
        frames.close()
        client.join()

        assertEquals(listOf(1L, 3L), received)
        frames.publish(frame.copy(sequence = 4), 400)
        assertNull(frames.latest)
    }
}
