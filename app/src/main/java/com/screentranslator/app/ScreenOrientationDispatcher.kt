package com.screentranslator.app

/**
 * The orientation selected for one immutable MediaProjection frame.
 * Display and buffer dimensions are captured together so rotation cannot change
 * the processing path halfway through OCR or translation rendering.
 */
internal enum class ScreenOrientation {
    PORTRAIT,
    LANDSCAPE
}

internal data class ScreenOrientationSnapshot(
    val orientation: ScreenOrientation,
    val displayWidth: Int,
    val displayHeight: Int,
    val bufferWidth: Int,
    val bufferHeight: Int,
    val displayRotation: Int,
    val geometryGeneration: Long
)

internal object ScreenOrientationDispatcher {
    fun detectDisplayOrientation(displayWidth: Int, displayHeight: Int): ScreenOrientation? {
        if (displayWidth <= 0 || displayHeight <= 0) return null
        return if (displayWidth > displayHeight) {
            ScreenOrientation.LANDSCAPE
        } else {
            ScreenOrientation.PORTRAIT
        }
    }

    fun createSnapshot(
        displayWidth: Int,
        displayHeight: Int,
        bufferWidth: Int,
        bufferHeight: Int,
        displayRotation: Int,
        geometryGeneration: Long
    ): ScreenOrientationSnapshot? {
        if (bufferWidth <= 0 || bufferHeight <= 0) return null
        val orientation = detectDisplayOrientation(displayWidth, displayHeight) ?: return null
        return ScreenOrientationSnapshot(
            orientation = orientation,
            displayWidth = displayWidth,
            displayHeight = displayHeight,
            bufferWidth = bufferWidth,
            bufferHeight = bufferHeight,
            displayRotation = displayRotation,
            geometryGeneration = geometryGeneration
        )
    }

    fun isCurrent(
        snapshot: ScreenOrientationSnapshot,
        currentDisplayWidth: Int,
        currentDisplayHeight: Int,
        currentGeometryGeneration: Long
    ): Boolean {
        return snapshot.geometryGeneration == currentGeometryGeneration &&
            snapshot.displayWidth == currentDisplayWidth &&
            snapshot.displayHeight == currentDisplayHeight &&
            snapshot.orientation == detectDisplayOrientation(currentDisplayWidth, currentDisplayHeight)
    }

    /**
     * Portrait processing must wait for an old landscape buffer to be replaced.
     * Landscape may legitimately arrive in the device's natural portrait buffer;
     * that case is normalized using the captured display rotation before OCR.
     */
    fun isCaptureBufferReady(
        snapshot: ScreenOrientationSnapshot,
        imageWidth: Int,
        imageHeight: Int
    ): Boolean {
        if (imageWidth <= 0 || imageHeight <= 0) return false
        return when (snapshot.orientation) {
            ScreenOrientation.PORTRAIT -> imageWidth <= imageHeight
            ScreenOrientation.LANDSCAPE -> imageWidth >= imageHeight ||
                snapshot.displayRotation == 1 || snapshot.displayRotation == 3
        }
    }
}
