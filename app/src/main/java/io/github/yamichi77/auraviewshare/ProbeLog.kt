package io.github.yamichi77.auraviewshare

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.Locale
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal enum class ProbePhase { IDLE, PERMISSION, STARTING, STREAMING }

internal object ProbeUi {
    var phase = ProbePhase.IDLE
    var stopReason: String? = null
    var stats: ProbeStats = ProbeStats()
    var metrics: ProbeMetrics? = null
    var streamStartedAtMs: Long? = null

    fun idle(reason: String? = null) {
        phase = ProbePhase.IDLE
        stopReason = reason
        stats = ProbeStats()
        metrics = null
        streamStartedAtMs = null
    }
}

internal object ProbeLog {
    private const val TAG = "AuraViewProbe"
    private val disk = Executors.newSingleThreadExecutor()
    private var sampleNumber = 0L
    val recent = MutableStateFlow<List<String>>(emptyList())

    fun write(context: Context, message: String, event: Boolean = true) {
        val line = "${Instant.now()} $message"
        Log.i(TAG, line)
        if (event) recent.update { (listOf(line) + it).take(5) }
        store(context) { directory ->
            File(directory, "probe-log.txt").appendText("$line\n")
        }
    }

    fun prepareFrames(context: Context) = store(context) { directory ->
        File(directory, "frames").mkdirs()
    }

    fun sample(context: Context, frame: JpegFrame, label: String) = store(context) { directory ->
        val frames = File(directory, "frames").apply { mkdirs() }
        val name = String.format(
            Locale.ROOT, "%013d-%010d-%06d-%s.jpg",
            System.currentTimeMillis(), frame.sequence, sampleNumber++, label,
        )
        File(frames, name).writeBytes(frame.bytes)
        frames.listFiles { file -> file.isFile && file.extension == "jpg" }
            ?.sortedByDescending { it.name }?.drop(60)?.forEach { it.delete() }
    }

    private fun store(context: Context, operation: (File) -> Unit) {
        val application = context.applicationContext
        disk.execute {
            try {
                val directory = application.getExternalFilesDir(null)
                    ?: throw IOException("External files directory unavailable")
                operation(directory)
            } catch (error: IOException) {
                Log.w(TAG, "${Instant.now()} probe storage: ${error.message}")
            }
        }
    }
}
