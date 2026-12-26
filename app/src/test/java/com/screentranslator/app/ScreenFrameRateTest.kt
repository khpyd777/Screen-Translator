package com.screentranslator.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenFrameRateTest {
    @Test
    fun defaultPreservesThePreviousSamplingInterval() {
        assertEquals(40_000_000L, ScreenFrameRate.intervalNanos(ScreenFrameRate.DEFAULT_OPTION))
    }

    @Test
    fun supportedRatesUseTheirRequestedCadence() {
        assertEquals(16_666_667L, ScreenFrameRate.intervalNanos(60))
        assertEquals(11_111_111L, ScreenFrameRate.intervalNanos(90))
        assertEquals(8_333_333L, ScreenFrameRate.intervalNanos(120))
    }

    @Test
    fun unsupportedRatesFallBackToDefault() {
        assertEquals(ScreenFrameRate.DEFAULT_OPTION, ScreenFrameRate.normalize(30))
        assertEquals(40_000_000L, ScreenFrameRate.intervalNanos(30))
    }
}
