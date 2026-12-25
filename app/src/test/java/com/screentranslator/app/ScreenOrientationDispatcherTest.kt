package com.screentranslator.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenOrientationDispatcherTest {
    @Test
    fun detectsOrientationFromCurrentDisplayGeometry() {
        assertEquals(
            ScreenOrientation.PORTRAIT,
            ScreenOrientationDispatcher.detectDisplayOrientation(640, 1280)
        )
        assertEquals(
            ScreenOrientation.LANDSCAPE,
            ScreenOrientationDispatcher.detectDisplayOrientation(1280, 640)
        )
        assertEquals(
            ScreenOrientation.PORTRAIT,
            ScreenOrientationDispatcher.detectDisplayOrientation(800, 800)
        )
        assertNull(ScreenOrientationDispatcher.detectDisplayOrientation(0, 800))
    }

    @Test
    fun rejectsSnapshotAfterDisplayOrientationOrGenerationChanges() {
        val snapshot = ScreenOrientationDispatcher.createSnapshot(
            displayWidth = 640,
            displayHeight = 1280,
            bufferWidth = 640,
            bufferHeight = 1280,
            displayRotation = 0,
            geometryGeneration = 7L
        )
        assertNotNull(snapshot)
        assertTrue(ScreenOrientationDispatcher.isCurrent(snapshot!!, 640, 1280, 7L))
        assertFalse(ScreenOrientationDispatcher.isCurrent(snapshot, 1280, 640, 8L))
        assertFalse(ScreenOrientationDispatcher.isCurrent(snapshot, 640, 1280, 8L))
    }

    @Test
    fun portraitWaitsUntilOldLandscapeCaptureBufferIsReplaced() {
        val snapshot = ScreenOrientationDispatcher.createSnapshot(
            displayWidth = 640,
            displayHeight = 1280,
            bufferWidth = 1280,
            bufferHeight = 640,
            displayRotation = 0,
            geometryGeneration = 2L
        )!!
        assertFalse(ScreenOrientationDispatcher.isCaptureBufferReady(snapshot, 1280, 640))
        assertTrue(ScreenOrientationDispatcher.isCaptureBufferReady(snapshot, 640, 1280))
    }

    @Test
    fun landscapeAcceptsNaturalPortraitBufferOnlyForQuarterTurnRotation() {
        val rotatedSnapshot = ScreenOrientationDispatcher.createSnapshot(
            displayWidth = 1280,
            displayHeight = 640,
            bufferWidth = 640,
            bufferHeight = 1280,
            displayRotation = 1,
            geometryGeneration = 3L
        )!!
        assertTrue(ScreenOrientationDispatcher.isCaptureBufferReady(rotatedSnapshot, 640, 1280))

        val nonRotatedSnapshot = rotatedSnapshot.copy(displayRotation = 0)
        assertFalse(ScreenOrientationDispatcher.isCaptureBufferReady(nonRotatedSnapshot, 640, 1280))
        assertTrue(ScreenOrientationDispatcher.isCaptureBufferReady(nonRotatedSnapshot, 1280, 640))
        assertFalse(ScreenOrientationDispatcher.isCaptureBufferReady(nonRotatedSnapshot, 800, 800))
    }
}
