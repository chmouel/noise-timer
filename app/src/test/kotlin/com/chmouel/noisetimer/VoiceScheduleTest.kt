package com.chmouel.noisetimer

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceScheduleTest {
    @Test
    fun `breathing starts silently by default and optional cues follow the first minute`() {
        assertFalse(VoiceSettings().enabled(SleepGuide.BREATHING))
        assertEquals(0.4f, VoiceSettings().volume)
        val schedule = VoiceSchedule(SleepGuide.BREATHING, Random(12))
        assertTrue(schedule.next(0.1)!!.startsWith("breathing/"))
        assertNull(schedule.next(0.1))
        for (start in 10..50 step 10) {
            assertTrue(schedule.next(start.toDouble())!!.endsWith("in"))
            assertNull(schedule.next(start + 3.9))
            assertTrue(schedule.next(start + 4.0)!!.endsWith("out"))
        }
        assertNull(schedule.next(60.0))
        assertTrue(schedule.nextAt.isInfinite())
    }

    @Test
    fun `late starts skip missed cues without replaying the introduction`() {
        val schedule = VoiceSchedule(SleepGuide.BREATHING)
        assertNull(schedule.next(13.9))
        assertNull(schedule.next(13.9))
        assertTrue(schedule.next(14.1)!!.endsWith("out"))
    }
}
