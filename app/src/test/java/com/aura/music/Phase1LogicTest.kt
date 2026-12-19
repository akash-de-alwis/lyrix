package com.aura.music

import com.aura.music.ui.components.initialOf
import com.aura.music.util.DayPart
import com.aura.music.util.formatDuration
import org.junit.Assert.assertEquals
import org.junit.Test

class Phase1LogicTest {

    @Test
    fun greetingFollowsTimeOfDay() {
        assertEquals(DayPart.Morning, DayPart.fromHour(7))
        assertEquals(DayPart.Afternoon, DayPart.fromHour(13))
        assertEquals(DayPart.Evening, DayPart.fromHour(19))
        assertEquals(DayPart.Night, DayPart.fromHour(23))
        assertEquals(DayPart.Night, DayPart.fromHour(2))
    }

    @Test
    fun durationsFormatLikeAPlayer() {
        assertEquals("3:07", formatDuration(187_000))
        assertEquals("0:00", formatDuration(-5))
        assertEquals("1:02:45", formatDuration(3_765_000))
    }

    @Test
    fun initialsWorkForEnglishAndSinhala() {
        assertEquals("L", initialOf("luna Vale"))
        assertEquals("න", initialOf("නදී පෙරේරා"))
        assertEquals("?", initialOf("  "))
    }
}
