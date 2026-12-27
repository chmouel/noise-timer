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
    fun `spoken guides leave room for speech without pumping between words`() {
        val state = NoisePlayerState(guide = SleepGuide.WORD_SHUFFLE, durations = GuideDurations(shuffle = 10))
        for (type in NoiseType.entries) {
            val mix = backgroundGain(type, state, 0.0, false)
            assertTrue(mix in 0.05..0.15)
            assertEquals(mix, backgroundGain(type, state, 8.0, false), 0.0)
            assertEquals(mix, backgroundGain(type, state, 600.0, false), 0.0)
            assertEquals((1 + mix) / 2, backgroundGain(type, state, 615.0, false), 1e-6)
            assertEquals(1.0, backgroundGain(type, state, 630.0, false), 0.0)
            val plain = state.copy(guide = SleepGuide.BREATHING)
            assertEquals(1.0, backgroundGain(type, plain, 0.0, false), 0.0)
            assertEquals(mix, backgroundGain(type, plain, 0.0, true), 0.0)
            val muted = state.copy(voice = VoiceSettings(volume = 0f))
            assertEquals(1.0, backgroundGain(type, muted, 0.0, false), 0.0)
        }
    }
}
