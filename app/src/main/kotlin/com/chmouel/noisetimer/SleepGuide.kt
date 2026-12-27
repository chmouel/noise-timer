package com.chmouel.noisetimer

enum class SleepGuide(val durations: List<Int>) {
    OFF(emptyList()),
    BREATHING(listOf(1, 2, 5)),
    WORD_SHUFFLE(listOf(5, 10, 15)),
}

data class GuideDurations(val breathing: Int = 5, val shuffle: Int = 15)

// Only generated frames advance the guide. Keep this session across pauses
// and replace it on stop or a mode change, independently of the sleep timer.
internal class GuideSession(val mode: SleepGuide, @Volatile var durations: GuideDurations = GuideDurations()) {
    @Volatile var seconds = 0.0
        private set

    val gain get() = if (mode == SleepGuide.BREATHING) breathingGain(seconds, durations.breathing) else 1.0

    fun select(next: SleepGuide, limits: GuideDurations = durations): GuideSession {
        if (next != mode) return GuideSession(next, limits)
        durations = limits
        return this
    }

    fun advance(frames: Int, sampleRate: Int): Double {
        seconds += frames.toDouble() / sampleRate
        return gain
    }
}
