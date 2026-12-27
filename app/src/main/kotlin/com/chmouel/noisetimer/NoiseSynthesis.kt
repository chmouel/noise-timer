package com.chmouel.noisetimer

import kotlin.math.max

/**
 * Pure, JVM-testable noise synthesis math, factored out of [NoiseEngine] so
 * it can be unit tested without touching Android framework classes
 * (AudioTrack, SystemClock, etc).
 */

/**
 * Paul Kellet's refined pink noise filter. Holds its own running filter
 * state (b0-b6) across calls, one instance per playback session.
 */
class PinkNoiseFilter {
    private var b0 = 0.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var b3 = 0.0
    private var b4 = 0.0
    private var b5 = 0.0
    private var b6 = 0.0

    /** Feed one white-noise sample in [-1, 1], get the next pink-noise sample out. */
    fun next(white: Double): Double {
        b0 = 0.99886 * b0 + white * 0.0555179
        b1 = 0.99332 * b1 + white * 0.0750759
        b2 = 0.96900 * b2 + white * 0.1538520
        b3 = 0.86650 * b3 + white * 0.3104856
        b4 = 0.55000 * b4 + white * 0.5329522
        b5 = -0.7616 * b5 - white * 0.0168980
        val pink = b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362
        b6 = white * 0.115926
        return pink * 0.11
    }
}

/**
 * Brown (red) noise leaky integrator. Returns the new *raw* integrator
 * state (not gain-scaled) — callers keep this as their running state and
 * apply the output gain (see [NoiseEngine]'s x3.5 scale-up) themselves,
 * since scaling before feeding back into the integrator would make it
 * diverge.
 */
fun nextBrownSample(previousBrown: Double, white: Double): Double {
    return (previousBrown + 0.02 * white) / 1.02
}

/**
 * Fade-out gain for the last [fadeSeconds] of a running sleep timer.
 * Returns 1f (no attenuation) when fade-out is disabled, there's no timer
 * running (remainingMillis <= 0 meaning "no timer"), or there's more than
 * [fadeSeconds] left; ramps linearly down to 0f as remainingMillis
 * approaches zero.
 */
fun fadeGainFor(remainingMillis: Long, fadeSeconds: Int, fadeEnabled: Boolean): Float {
    if (!fadeEnabled) return 1f
    val fadeWindowMillis = fadeSeconds * 1000f
    if (remainingMillis <= 0 || remainingMillis > fadeWindowMillis) return 1f
    return max(0f, remainingMillis / fadeWindowMillis)
}

/** One four-second rise and six-second fall, from -6.5 dB up to unity. */
internal fun breathingGain(seconds: Double, minutes: Int = 5): Double {
    val end = minutes * 60.0
    if (seconds >= end) return 1.0
    val cycle = seconds % 10
    val phase = if (cycle < 4) cycle / 4 else (10 - cycle) / 6
    val depth = 0.527 * minOf(1.0, (end - seconds) / (end * 0.6))
    return 1 - depth * (1 + kotlin.math.cos(Math.PI * phase)) / 2
}

/**
 * Keep the noise below speech throughout the spoken part, including the
 * pauses between words. White noise has about 6 dB more energy in the
 * speech band than pink or brown. Ease back to full level after the voice.
 */
internal fun backgroundGain(
    type: NoiseType,
    state: NoisePlayerState,
    seconds: Double,
    preview: Boolean,
): Double {
    val underVoice = if (type == NoiseType.WHITE) 0.065 else 0.13
    if (preview) return underVoice
    if (state.voice.volume == 0f || !state.voice.enabled(state.guide)) return 1.0
    val end = if (state.guide == SleepGuide.BREATHING) 58.0 else state.durations.shuffle * 60.0
    if (seconds < end) return underVoice
    if (seconds >= end + 30) return 1.0
    val progress = (seconds - end) / 30
    return underVoice + (1 - underVoice) * (1 - kotlin.math.cos(Math.PI * progress)) / 2
}
