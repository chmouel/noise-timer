package com.chmouel.noisetimer

import org.junit.Assert.assertEquals
import org.junit.Test

class NoisePlayerStateTest {
    private val playing = NoisePlayerState(
        status = PlaybackStatus.PLAYING,
        timerMinutes = 5,
        remainingMillis = 12_345L,
    )

    @Test
    fun `master scales both channels while each channel can be muted independently`() {
        val state = playing.withTimer(30).copy(
            volume = 0.6f,
            guide = SleepGuide.WORD_SHUFFLE,
            voice = VoiceSettings(volume = 0.8f),
        )
        assertEquals(0.6f, state.noiseGain, 0f)
        val quiet = state.copy(noiseVolume = 0.25f)
        assertEquals(0.15f, quiet.noiseGain, 1e-6f)
        assertEquals(0.48f, quiet.voiceGain(10.0), 1e-6f)
        val voiceOnly = quiet.copy(noiseVolume = 0f)
        assertEquals(0f, voiceOnly.noiseGain, 0f)
        assertEquals(quiet.voiceGain(10.0), voiceOnly.voiceGain(10.0), 0f)
        val noiseOnly = quiet.copy(voice = quiet.voice.copy(volume = 0f))
        assertEquals(quiet.noiseGain, noiseOnly.noiseGain, 0f)
        assertEquals(0f, noiseOnly.voiceGain(10.0), 0f)
        val muted = quiet.copy(volume = 0f)
        assertEquals(0f, muted.noiseGain, 0f)
        assertEquals(0f, muted.voiceGain(10.0), 0f)
        assertEquals(0f, muted.voiceGain(10.0, VoiceSettings(volume = 1f)), 0f)
    }

    @Test
    fun `changing the mix while paused keeps the timer and applies on resume`() {
        val paused = playing.copy(guide = SleepGuide.BREATHING).withStatus(PlaybackStatus.PAUSED)
        val mix = paused.copy(noiseVolume = 0.5f, voice = VoiceSettings(cues = true, volume = 0.7f))
        val resumed = mix.withStatus(PlaybackStatus.PLAYING)
        assertEquals(playing.remainingMillis, resumed.remainingMillis)
        assertEquals(0.3f, resumed.noiseGain, 1e-6f)
        val fade = fadeGainFor(playing.remainingMillis, FADE_SECONDS, true)
        assertEquals(0.42f * fade, resumed.voiceGain(12.0), 1e-6f)
        assertEquals(0.3f, resumed.copy(guide = SleepGuide.OFF).noiseGain, 1e-6f)
    }

    @Test
    fun `pause and resume preserve the countdown during fade-out`() {
        val paused = playing.withStatus(PlaybackStatus.PAUSED)
        assertEquals(12_345L, paused.remainingMillis)
        assertEquals(playing, paused.withStatus(PlaybackStatus.PLAYING))
    }

    @Test
    fun `stop clears a paused countdown and keeps the configured duration`() {
        val stopped = playing.withStatus(PlaybackStatus.PAUSED).withStatus(PlaybackStatus.STOPPED)
        assertEquals(NoisePlayerState(timerMinutes = 5), stopped)
        assertEquals(stopped, stopped.withStatus(PlaybackStatus.PAUSED))
    }

    @Test
    fun `changing a paused timer replaces the remaining time without starting playback`() {
        val paused = playing.withStatus(PlaybackStatus.PAUSED)
        assertEquals(NoisePlayerState(status = PlaybackStatus.PAUSED, timerMinutes = 1), paused.withTimer(1))
        assertEquals(0L, paused.withTimer(0).withStatus(PlaybackStatus.PLAYING).remainingMillis)
    }
}
