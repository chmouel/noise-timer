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
