package com.chmouel.noisetimer

import java.util.Locale
import kotlin.random.Random

enum class VoiceLanguage(val code: String) {
    ENGLISH("en"), FRENCH("fr"), SPANISH("es"), PORTUGUESE("pt"),
    GERMAN("de"), ITALIAN("it"), HINDI("hi");

    companion object {
        fun deviceDefault(locale: Locale = Locale.getDefault()) =
            entries.find { it.code == locale.language } ?: ENGLISH
    }
}

data class VoiceSettings(
    val cues: Boolean = false,
    val language: VoiceLanguage = VoiceLanguage.deviceDefault(),
    val volume: Float = 0.4f,
) {
    fun enabled(mode: SleepGuide) =
        mode == SleepGuide.WORD_SHUFFLE || (mode == SleepGuide.BREATHING && cues)
}

internal class VoiceSchedule(
    private val mode: SleepGuide,
    private val random: Random = Random.Default,
    private var shuffleMinutes: Int = 15,
) {
    private val shuffle by lazy { WordShuffle(random) }
    private val shuffleIntros = listOf("picture", "pass", "object", "imagine", "wander")
    private val introductions = listOf("shoulders", "settle", "tension", "rest", "time", "follow")
    var nextAt = 0.0
        private set

    fun next(seconds: Double): String? {
        if (seconds < nextAt) return null
        return when (mode) {
            SleepGuide.OFF -> null
            SleepGuide.BREATHING -> breath(seconds)
            SleepGuide.WORD_SHUFFLE -> word(seconds)
        }
    }

    fun resizeShuffle(minutes: Int, elapsed: Double) {
        shuffleMinutes = minutes
        if (!nextAt.isFinite() && elapsed < minutes * 60 - 5) nextAt = elapsed
        if (nextAt >= minutes * 60 - 5) nextAt = Double.POSITIVE_INFINITY
    }

    private fun word(seconds: Double): String? {
        val intro = nextAt == 0.0
        val following = seconds + WordShuffle.interval(seconds, shuffleMinutes) + random.nextDouble(-0.7, 0.7)
        // Leave room for the last phrase to finish.
        val cutoff = shuffleMinutes * 60 - 5
        nextAt = if (following < cutoff) following else Double.POSITIVE_INFINITY
        if (seconds >= cutoff) return null
        return if (intro) "introductions/${shuffleIntros.random(random)}" else shuffle.next()
    }

    // Leave the first cycle for the introduction, then cue five full breaths.
    private fun breath(seconds: Double): String? {
        val at = nextAt
        nextAt = when {
            at == 0.0 -> 10.0
            at >= 54.0 -> Double.POSITIVE_INFINITY
            at % 10 == 0.0 -> at + 4
            else -> at + 6
        }
        if (seconds - at > 1.0) return null
        val clip = when {
            at == 0.0 -> introductions.random(random)
            at % 10 == 0.0 -> if (random.nextBoolean()) "in" else "slow_in"
            else -> if (random.nextBoolean()) "out" else "slow_out"
        }
        return "breathing/$clip"
    }
}
