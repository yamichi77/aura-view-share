package io.github.yamichi77.auraviewshare

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update

internal data class JpegFrame(val sequence: Long, val createdAtMillis: Long, val bytes: ByteArray) {
    fun webSocketPacket(): ByteArray = ByteBuffer.allocate(2 * Long.SIZE_BYTES + bytes.size)
        .order(ByteOrder.BIG_ENDIAN).putLong(sequence).putLong(createdAtMillis).put(bytes).array()
}

internal enum class StreamState(val wireName: String) {
    STREAMING("streaming"), GLASSES_OFF("glasses_off"), STOPPING("stopping"),
}

internal data class StreamSnapshot(
    val status: StreamState,
    val frame: JpegFrame? = null,
    val resumeAtNanos: Long? = null,
)

internal class LatestFrame(initiallyInteractive: Boolean = true) {
    private val state = MutableStateFlow(
        StreamSnapshot(if (initiallyInteractive) StreamState.STREAMING else StreamState.GLASSES_OFF),
    )
    val snapshots = state.asStateFlow()
    val latest get() = state.value.frame
    val updates: Flow<JpegFrame> = state.takeWhile { it.status != StreamState.STOPPING }
        .mapNotNull { it.frame }.distinctUntilChangedBy { it.sequence }

    fun publish(frame: JpegFrame, receivedAtNanos: Long) {
        state.update { current ->
            when {
                current.status == StreamState.STOPPING -> current
                current.resumeAtNanos?.let { receivedAtNanos >= it } == true ->
                    StreamSnapshot(StreamState.STREAMING, frame)
                else -> current.copy(frame = frame)
            }
        }
    }

    fun discardCachedFrame() {
        state.update { current -> if (current.frame == null) current else current.copy(frame = null) }
    }

    fun screenOff() {
        state.update { current ->
            if (current.status == StreamState.STOPPING) current
            else current.copy(status = StreamState.GLASSES_OFF, resumeAtNanos = null)
        }
    }

    fun screenOn(atNanos: Long) {
        state.update { current ->
            if (current.status == StreamState.GLASSES_OFF && current.resumeAtNanos == null) {
                current.copy(resumeAtNanos = atNanos)
            } else current
        }
    }

    fun close() { state.value = StreamSnapshot(StreamState.STOPPING) }
}

internal class FrameAckWindow {
    private var lastSequence = 0L
    private var unacknowledged: JpegFrame? = null

    fun next(latest: JpegFrame?): JpegFrame? {
        if (latest == null || unacknowledged != null || latest.sequence <= lastSequence) return null
        lastSequence = latest.sequence
        unacknowledged = latest
        return latest
    }

    fun acknowledge(sequence: Long): JpegFrame? {
        val frame = unacknowledged ?: return null
        if (frame.sequence != sequence) return null
        unacknowledged = null
        return frame
    }
}
