package io.github.yamichi77.auraviewshare.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

private val eventClock = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)

internal fun localEventTime(line: String, zone: ZoneId = ZoneId.systemDefault()): String {
    val end = line.indexOfFirst { it.isWhitespace() }.takeIf { it >= 0 } ?: line.length
    val instant = try {
        Instant.parse(line.substring(0, end))
    } catch (_: DateTimeParseException) {
        return line
    }
    return eventClock.format(instant.atZone(zone)) + line.substring(end)
}

internal fun elapsedStreamTime(seconds: Long): String {
    val hours = seconds / 3_600
    val minutes = seconds / 60 % 60
    val remainder = seconds % 60
    return if (hours == 0L) {
        String.format(Locale.ROOT, "%02d:%02d", minutes, remainder)
    } else {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, remainder)
    }
}
