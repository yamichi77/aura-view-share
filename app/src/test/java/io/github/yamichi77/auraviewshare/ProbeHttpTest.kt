package io.github.yamichi77.auraviewshare

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProbeHttpTest {
    private val jpeg = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xd9.toByte())
    private val frame = JpegFrame(1, 123, jpeg)

    @Test
    fun servesTheProbePageLatestImageAndJson() = testApplication {
        val frames = LatestFrame()
        val page = File("src/main/assets/probe.html").readText()
        application {
            probeRoutes(page, { frames.latest }, frames.updates, { ProbeStats() }, ProbeMetrics(), {})
        }
        val root = client.get("/")
        assertEquals(HttpStatusCode.OK, root.status)
        assertTrue(root.headers[HttpHeaders.ContentType].orEmpty().startsWith("text/html"))
        assertTrue(root.bodyAsText().contains("<img src=\"/stream.mjpg\""))
        assertTrue(root.bodyAsText().contains("fetch('/stats.json'"))

        assertEquals(HttpStatusCode.ServiceUnavailable, client.get("/latest.jpg").status)
        frames.publish(frame)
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
    }

    @Test
    fun writesAMultipartJpegWithTheAdvertisedBoundaryAndLength() = testApplication {
        val metrics = ProbeMetrics()
        val events = mutableListOf<String>()
        application {
            probeRoutes("", { frame }, flowOf(frame), { ProbeStats() }, metrics, events::add)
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
        assertEquals(0, metrics.viewers.get())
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
        frames.publish(frame)
        first.await()
        frames.publish(frame.copy(sequence = 2))
        frames.publish(frame.copy(sequence = 3))
        resume.complete(Unit)
        newest.await()
        frames.close()
        client.join()

        assertEquals(listOf(1L, 3L), received)
        frames.publish(frame.copy(sequence = 4))
        assertNull(frames.latest)
    }
}
