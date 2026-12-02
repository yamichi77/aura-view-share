package io.github.yamichi77.auraviewshare

import io.github.yamichi77.auraviewshare.ui.elapsedStreamTime
import io.github.yamichi77.auraviewshare.ui.localEventTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class OperatorTimeTest {
    private val tokyo = ZoneId.of("Asia/Tokyo")

    @Test
    fun convertsOnlyTheLeadingTimestampToLocalTime() {
        assertEquals(
            "23:52:51  viewer connected id=2",
            localEventTime("2026-12-02T14:52:51.150623Z  viewer connected id=2", tokyo),
        )
        assertEquals("00:00:00", localEventTime("2026-12-02T15:00:00Z", tokyo))
    }

    @Test
    fun preservesLinesWithoutAReadableLeadingTimestamp() {
        for (line in listOf("", "capture started", "2026-12-02TxxZ  capture started")) {
            assertEquals(line, localEventTime(line, tokyo))
        }
    }

    @Test
    fun showsHoursOnlyWhenElapsedTimeReachesAnHour() {
        assertEquals("00:00", elapsedStreamTime(0))
        assertEquals("12:34", elapsedStreamTime(754))
        assertEquals("1:02:03", elapsedStreamTime(3_723))
    }
}
