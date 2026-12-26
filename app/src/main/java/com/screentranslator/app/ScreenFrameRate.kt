package com.screentranslator.app

/**
 * Target cadence for lightweight MediaProjection frame sampling.
 * Default deliberately preserves the pre-control 40 ms interval.
 */
internal object ScreenFrameRate {
    const val DEFAULT_OPTION = 0
    const val DEFAULT_INTERVAL_NANOS = 40_000_000L

    fun normalize(value: Int): Int = when (value) {
        60, 90, 120 -> value
        else -> DEFAULT_OPTION
    }

    fun intervalNanos(value: Int): Long {
        val normalized = normalize(value)
        if (normalized == DEFAULT_OPTION) return DEFAULT_INTERVAL_NANOS
        return (1_000_000_000L + normalized / 2L) / normalized.toLong()
    }
}
