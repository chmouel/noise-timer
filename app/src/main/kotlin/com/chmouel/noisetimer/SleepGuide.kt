package com.chmouel.noisetimer

enum class SleepGuide { OFF, BREATHING, WORD_SHUFFLE }

// Only generated frames advance the guide. Keep this session across pauses
// and replace it on stop or a mode change, independently of the sleep timer.
internal class GuideSession(val mode: SleepGuide) {
    @Volatile var seconds = 0.0
        private set

    fun advance(frames: Int, sampleRate: Int): Double {
        seconds += frames.toDouble() / sampleRate
        return if (mode == SleepGuide.BREATHING) breathingGain(seconds) else 1.0
    }
}
