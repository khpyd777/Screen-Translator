package com.screentranslator.app

import kotlin.math.roundToInt

/**
 * Keep 0% and 100% exclusive to the slider's exact endpoints.
 * Any position inside the track displays at least 1% and at most 99%.
 */
internal fun opacityPercentValue(value: Float): Int {
    val bounded = value.coerceIn(0f, 1f)
    return when {
        bounded <= 0f -> 0
        bounded >= 1f -> 100
        else -> bounded.times(100f).roundToInt().coerceIn(1, 99)
    }
}
