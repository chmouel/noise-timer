package com.chmouel.noisetimer

import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordShuffleTest {
    private fun session(seed: Int): List<String> {
        val schedule = VoiceSchedule(SleepGuide.WORD_SHUFFLE, Random(seed))
        val clips = mutableListOf<String>()
        while (schedule.nextAt.isFinite()) {
            val now = schedule.nextAt
            assertTrue(now < 900)
            clips.add(schedule.next(now)!!)
            assertNull(schedule.next(now))
            if (schedule.nextAt.isFinite()) {
                assertEquals(WordShuffle.interval(now), schedule.nextAt - now, 0.701)
            }
        }
        assertNull(schedule.next(900.0))
        assertTrue(clips.first().startsWith("introductions/"))
        assertTrue(clips.size in 78..95)
        return clips.drop(1)
    }

    @Test
    fun `seeded sessions use different categories with no repeated recordings`() {
        assertEquals(session(42), session(42))
        assertNotEquals(session(42), session(43))
        repeat(50) { seed ->
            val clips = session(seed)
            assertEquals(clips.size, clips.distinct().size)
            clips.zipWithNext { a, b -> assertNotEquals(a.substringBefore('_'), b.substringBefore('_')) }
        }
    }

    @Test
    fun `vocabulary matches category sizes and has unique phrases in every language`() {
        val rows = File("../hack/voices/shuffle.tsv").readLines().drop(1).map { it.split('\t') }
        assertEquals(WordShuffle.ids().sorted(), rows.map { it.first() }.sorted())
        for (column in 1..VoiceLanguage.entries.size) {
            assertEquals(500, rows.map { it[column].lowercase() }.distinct().size)
        }
    }

    @Test
    fun `intervals lengthen before the final voice fade`() {
        assertEquals(8.0, WordShuffle.interval(300.0), 0.0)
        assertEquals(11.5, WordShuffle.interval(450.0), 0.0)
        assertEquals(15.0, WordShuffle.interval(600.0), 0.0)
        assertEquals(15.0, WordShuffle.interval(899.0), 0.0)
        val state = NoisePlayerState(PlaybackStatus.PLAYING, guide = SleepGuide.WORD_SHUFFLE)
        assertEquals(0.24f, state.voiceGain(600.0), 1e-6f)
        assertEquals(0.12f, state.voiceGain(750.0), 1e-6f)
        assertEquals(0f, state.voiceGain(900.0), 0f)
        assertEquals(0f, state.copy(volume = 0f).voiceGain(0.0), 0f)
        val fading = state.copy(timerMinutes = 13, remainingMillis = 10_000)
        assertEquals(0.06f, fading.voiceGain(750.0), 1e-6f)
        assertEquals(0.12f, fading.voiceGain(750.0, VoiceSettings()), 1e-6f)
    }

    @Test
    fun `a ten minute shuffle slows and fades without ending the sleep timer`() {
        val schedule = VoiceSchedule(SleepGuide.WORD_SHUFFLE, Random(45), shuffleMinutes = 10)
        val state = NoisePlayerState(
            status = PlaybackStatus.PLAYING,
            timerMinutes = 30,
            guide = SleepGuide.WORD_SHUFFLE,
            durations = GuideDurations(shuffle = 10),
        )
        assertEquals(8.0, WordShuffle.interval(200.0, 10), 0.0)
        assertEquals(15.0, WordShuffle.interval(400.0, 10), 0.0)
        assertEquals(0.12f, state.voiceGain(500.0), 1e-6f)
        assertEquals(0f, state.voiceGain(600.0), 0f)
        var last = 0.0
        while (schedule.nextAt.isFinite()) {
            last = schedule.nextAt
            schedule.next(last)
        }
        assertTrue(last in 579.0..595.0)
        assertNull(schedule.next(600.0))
        schedule.resizeShuffle(15, 610.0)
        assertTrue(schedule.next(610.0)!!.startsWith("shuffle/"))
        schedule.resizeShuffle(5, 615.0)
        assertNull(schedule.next(616.0))
    }

    @Test
    fun `pause freezes a fading voice and timer expiry silences it after countdown reset`() {
        val playing = NoisePlayerState(
            status = PlaybackStatus.PLAYING,
            timerMinutes = 1,
            remainingMillis = 5000,
            guide = SleepGuide.WORD_SHUFFLE,
        )
        val paused = playing.withStatus(PlaybackStatus.PAUSED)
        assertEquals(0f, paused.voiceGain(55.0), 0f)
        assertEquals(0.24f, paused.voiceGain(55.0, VoiceSettings()), 1e-6f)
        assertEquals(0.06f, paused.withStatus(PlaybackStatus.PLAYING).voiceGain(55.0), 1e-6f)
        val expired = playing.withStatus(PlaybackStatus.STOPPED)
        assertEquals(60_000L, expired.remainingMillis)
        assertEquals(0f, expired.voiceGain(60.0), 0f)
        assertEquals(0.24f, expired.voiceGain(60.0, VoiceSettings()), 1e-6f)
    }

    @Test
    fun `changing guides restarts guidance independently of countdown and noise`() {
        val session = GuideSession(SleepGuide.WORD_SHUFFLE)
        session.advance(48_000 * 90, 48_000)
        val changed = session.select(SleepGuide.BREATHING)
        assertEquals(0.0, changed.seconds, 0.0)
        assertEquals(90.0, session.select(SleepGuide.WORD_SHUFFLE).seconds, 0.0)
        val playing = NoisePlayerState(PlaybackStatus.PLAYING, timerMinutes = 5, remainingMillis = 1234)
        assertEquals(1234L, playing.copy(guide = changed.mode).remainingMillis)
        assertFalse(VoiceSettings(cues = true).enabled(SleepGuide.OFF))
    }
}
