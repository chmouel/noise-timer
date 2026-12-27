package com.chmouel.noisetimer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideSessionTest {
    @Test
    fun `four second rise and six second fall repeat six times a minute`() {
        repeat(12) {
            val start = it * 10.0
            assertEquals(0.473, breathingGain(start), 1e-6)
            assertEquals(0.7365, breathingGain(start + 2), 1e-6)
            assertEquals(1.0, breathingGain(start + 4), 1e-6)
            assertEquals(0.7365, breathingGain(start + 7), 1e-6)
        }
    }

    @Test
    fun `depth tapers from two minutes to five without a final jump`() {
        assertEquals(0.473, breathingGain(120.0), 1e-6)
        assertEquals(0.7365, breathingGain(210.0), 1e-6)
        assertEquals(1.0, breathingGain(299.999), 1e-5)
        assertEquals(1.0, breathingGain(300.0), 0.0)
        assertEquals(1.0, breathingGain(600.0), 0.0)
    }

    @Test
    fun `shorter breathing keeps ten second cycles and tapers to the selected limit`() {
        val session = GuideSession(SleepGuide.BREATHING, GuideDurations(breathing = 2))
        assertEquals(1.0, session.advance(4 * 48000, 48000), 1e-6)
        assertEquals(0.473, session.advance(36 * 48000, 48000), 1e-6)
        assertTrue(session.advance(20 * 48000, 48000) in 0.48..0.99)
        session.select(SleepGuide.BREATHING, GuideDurations(breathing = 1))
        assertEquals(60.0, session.seconds, 0.0)
        assertEquals(1.0, session.gain, 0.0)
        assertEquals(1.0, session.advance(10 * 48000, 48000), 0.0)
    }

    @Test
    fun `only generated frames progress across a pause and sample rate change`() {
        val session = GuideSession(SleepGuide.BREATHING)
        val halfway = session.advance(2 * 44100, 44100)
        assertEquals(halfway, session.advance(0, 48000), 0.0)
        assertEquals(1.0, session.advance(2 * 48000, 48000), 1e-6)
    }

    @Test
    fun `breathing cannot amplify the fading master volume`() {
        val session = GuideSession(SleepGuide.BREATHING)
        for (ms in 20_000 downTo 1) {
            val level = 0.6 * fadeGainFor(ms.toLong(), 20, true)
            assertTrue(level * session.advance(48, 48000) in 0.0..level)
        }
        assertEquals(1.0, GuideSession(SleepGuide.OFF).advance(48, 48000), 0.0)
    }

    @Test
    fun `ending speech or muting the voice never raises the background`() {
        val shuffle = NoisePlayerState(
            status = PlaybackStatus.PLAYING,
            guide = SleepGuide.WORD_SHUFFLE,
            durations = GuideDurations(shuffle = 10),
            noiseVolume = 0.45f,
        )
        val breathing = shuffle.copy(guide = SleepGuide.BREATHING, voice = VoiceSettings(cues = true))
        for (type in NoiseType.entries) {
            for (state in listOf(shuffle, breathing)) {
                val mix = backgroundGain(type, state, false)
                assertTrue(mix in 0.05..0.15)
                val muted = state.copy(voice = state.voice.copy(volume = 0f))
                assertEquals(mix, backgroundGain(type, muted, false), 0.0)
                assertEquals(mix, backgroundGain(type, state, true), 0.0)
                val resumed = state.withStatus(PlaybackStatus.PAUSED).withStatus(PlaybackStatus.PLAYING)
                assertEquals(mix, backgroundGain(type, resumed, false), 0.0)
            }
        }
    }

    @Test
    fun `plain noise and unspoken breathing only use the quieter mix during preview`() {
        for (type in NoiseType.entries) {
            val spoken = NoisePlayerState(guide = SleepGuide.WORD_SHUFFLE)
            for (guide in listOf(SleepGuide.OFF, SleepGuide.BREATHING)) {
                val state = NoisePlayerState(guide = guide)
                assertEquals(1.0, backgroundGain(type, state, false), 0.0)
                assertEquals(backgroundGain(type, spoken, false), backgroundGain(type, state, true), 0.0)
            }
        }
    }

    @Test
    fun `leaving a spoken guide returns to plain noise gradually without overshooting`() {
        val spoken = NoisePlayerState(guide = SleepGuide.WORD_SHUFFLE)
        for (type in NoiseType.entries) {
            val initial = backgroundGain(type, spoken, false)
            var gain = initial
            repeat(400) { buffer ->
                val step = backgroundStep(gain, 1.0, frames = 1200, sampleRate = 48000)
                val next = gain + 1200 * step
                assertTrue(next in gain..1.0)
                gain = next
                if (buffer == 39) assertTrue(gain in initial..initial * 1.42)
            }
            assertEquals(1.0, gain, 1e-6)
            assertEquals(0.0, backgroundStep(gain, gain, 1200, 48000), 0.0)
        }
    }
}
