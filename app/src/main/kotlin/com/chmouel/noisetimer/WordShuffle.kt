package com.chmouel.noisetimer

import kotlin.random.Random

internal class WordShuffle(random: Random) {
    companion object {
        private val categories = mapOf(
            "object" to 125, "nature" to 100, "landscape" to 75,
            "animal" to 50, "food" to 50, "place" to 50, "texture" to 50,
        )

        fun ids() = categories.flatMap { (category, count) ->
            (1..count).map { "${category}_${it.toString().padStart(3, '0')}" }
        }

        // Each third keeps its role when the guide is shortened.
        fun interval(seconds: Double, minutes: Int = 15) =
            8.0 + 7.0 * (seconds / (minutes * 20.0) - 1).coerceIn(0.0, 1.0)

        fun gain(seconds: Double, minutes: Int) =
            (3 - seconds / (minutes * 20.0)).coerceIn(0.0, 1.0).toFloat()
    }

    private val remaining = ids().toMutableList().apply { shuffle(random) }
    private var previous: String? = null

    fun next(): String? {
        val index = remaining.indexOfFirst { it.substringBefore('_') != previous }
        if (index == -1) return null
        val id = remaining.removeAt(index)
        previous = id.substringBefore('_')
        return "shuffle/$id"
    }
}
