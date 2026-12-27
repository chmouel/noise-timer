package com.chmouel.noisetimer

import java.util.Locale
import kotlin.random.Random

enum class VoiceLanguage(val code: String) {
    ENGLISH("en"), FRENCH("fr");

    companion object {
        fun deviceDefault() = if (Locale.getDefault().language == "fr") FRENCH else ENGLISH
    }
}

data class VoiceSettings(
    val cues: Boolean = false,
    val language: VoiceLanguage = VoiceLanguage.deviceDefault(),
    val volume: Float = 0.4f,
) {
    fun enabled(mode: SleepGuide) = mode == SleepGuide.BREATHING && cues
}

internal class VoiceSchedule(private val random: Random = Random.Default) {
    private val introductions = listOf("shoulders", "settle", "tension", "rest", "time", "follow")
    var nextAt = 0.0
        private set

    // Leave the first cycle for the introduction, then cue five full breaths.
    fun next(seconds: Double): String? {
        if (seconds < nextAt) return null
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
