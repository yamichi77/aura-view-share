package io.github.yamichi77.auraviewshare

/** Holds the newest unencoded frame until there is demand and the FPS limit allows it. */
internal class EncodingQueue<T : Any>(private val intervalMillis: Long) {
    private var pending: T? = null
    private var nextEncodeAt = 0L

    fun replace(frame: T?): T? {
        val previous = pending
        pending = frame
        return previous
    }

    fun readyAt(encoding: Boolean, now: Long): Long? =
        if (encoding && pending != null) maxOf(now, nextEncodeAt) else null

    fun takeReady(encoding: Boolean, now: Long): T? {
        if (readyAt(encoding, now) != now) return null
        nextEncodeAt = now + intervalMillis
        return replace(null)
    }
}
