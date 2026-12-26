package com.screentranslator.app

import org.junit.Assert.assertEquals
import org.junit.Test

class OpacityPercentTest {
    @Test
    fun onlyExactLeftEndpointDisplaysZero() {
        assertEquals(0, opacityPercentValue(0f))
        assertEquals(1, opacityPercentValue(0.0001f))
        assertEquals(1, opacityPercentValue(0.004f))
    }

    @Test
    fun onlyExactRightEndpointDisplaysOneHundred() {
        assertEquals(99, opacityPercentValue(0.996f))
        assertEquals(99, opacityPercentValue(0.9999f))
        assertEquals(100, opacityPercentValue(1f))
    }

    @Test
    fun middlePositionsRemainRoundedAndBounded() {
        assertEquals(25, opacityPercentValue(0.25f))
        assertEquals(50, opacityPercentValue(0.5f))
        assertEquals(75, opacityPercentValue(0.75f))
    }
}
