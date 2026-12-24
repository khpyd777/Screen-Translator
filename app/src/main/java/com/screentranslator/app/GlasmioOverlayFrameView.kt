package com.screentranslator.app

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import androidx.compose.foundation.layout.Alignment
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToInt
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlassEmphasis
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.NavigationGlassMaterial
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import kotlin.math.roundToInt

/**
 * Transparent overlay surface that delegates liquid-glass rendering to Glasmio 0.1.7.
 * The captured screen bitmap is supplied only as a CanvasBackdrop source; it is not
 * painted as an opaque screenshot over the application.
 *
 * Translation labels remain in the existing native FrameLayout above this view.
 */
internal class GlasmioOverlayFrameView(
    context: Context,
    darkAppearance: Boolean
) : ComposeView(context) {
    private val backdropImage = mutableStateOf<ImageBitmap?>(null)

    init {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        setContent {
            GlasmioTheme(isDark = darkAppearance) {
                val image = backdropImage.value
                val frameBackdrop = rememberCanvasBackdrop {
                    image?.let { bitmap ->
                        drawImage(
                            bitmap,
                            dstSize = IntSize(
                                size.width.roundToInt().coerceAtLeast(1),
                                size.height.roundToInt().coerceAtLeast(1)
                            )
                        )
                    }
                }

                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val density = LocalDensity.current
                    val frameWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                    val frameHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
                    val gripWidthPx = with(density) { 36.dp.toPx() }
                    val gripInsetPx = with(density) { 1.dp.toPx() }
                    val currentImage = image

                    val topLeftBackdrop = rememberCanvasBackdrop {
                        currentImage?.let { bitmap ->
                            val sourceWidth = (bitmap.width * gripWidthPx / frameWidthPx)
                                .roundToInt().coerceIn(1, bitmap.width)
                            val sourceHeight = (bitmap.height * gripWidthPx / frameHeightPx)
                                .roundToInt().coerceIn(1, bitmap.height)
                            val sourceLeft = (bitmap.width * gripInsetPx / frameWidthPx)
                                .roundToInt().coerceIn(0, bitmap.width - sourceWidth)
                            val sourceTop = (bitmap.height * gripInsetPx / frameHeightPx)
                                .roundToInt().coerceIn(0, bitmap.height - sourceHeight)
                            drawImage(
                                bitmap,
                                srcOffset = IntOffset(sourceLeft, sourceTop),
                                srcSize = IntSize(sourceWidth, sourceHeight),
                                dstSize = IntSize(
                                    size.width.roundToInt().coerceAtLeast(1),
                                    size.height.roundToInt().coerceAtLeast(1)
                                )
                            )
                        }
                    }

                    val bottomRightBackdrop = rememberCanvasBackdrop {
                        currentImage?.let { bitmap ->
                            val sourceWidth = (bitmap.width * gripWidthPx / frameWidthPx)
                                .roundToInt().coerceIn(1, bitmap.width)
                            val sourceHeight = (bitmap.height * gripWidthPx / frameHeightPx)
                                .roundToInt().coerceIn(1, bitmap.height)
                            val sourceLeft = (bitmap.width - sourceWidth -
                                (bitmap.width * gripInsetPx / frameWidthPx).roundToInt())
                                .coerceIn(0, bitmap.width - sourceWidth)
                            val sourceTop = (bitmap.height - sourceHeight -
                                (bitmap.height * gripInsetPx / frameHeightPx).roundToInt())
                                .coerceIn(0, bitmap.height - sourceHeight)
                            drawImage(
                                bitmap,
                                srcOffset = IntOffset(sourceLeft, sourceTop),
                                srcSize = IntSize(sourceWidth, sourceHeight),
                                dstSize = IntSize(
                                    size.width.roundToInt().coerceAtLeast(1),
                                    size.height.roundToInt().coerceAtLeast(1)
                                )
                            )
                        }
                    }

                    Box(Modifier.fillMaxSize()) {
                        GlassSurface(
                            modifier = Modifier.fillMaxSize(),
                            backdrop = frameBackdrop,
                            shape = ContinuousRoundedRectangle(15.dp),
                            emphasis = GlassEmphasis.Regular,
                            material = NavigationGlassMaterial.Clear,
                        ) {}

                        GlassSurface(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(start = 1.dp, top = 1.dp)
                                .size(36.dp),
                            backdrop = topLeftBackdrop,
                            shape = RoundedTriangleGripShape(topLeft = true),
                            emphasis = GlassEmphasis.Regular,
                            material = NavigationGlassMaterial.Clear,
                        ) {}

                        GlassSurface(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 1.dp, bottom = 1.dp)
                                .size(36.dp),
                            backdrop = bottomRightBackdrop,
                            shape = RoundedTriangleGripShape(topLeft = false),
                            emphasis = GlassEmphasis.Regular,
                            material = NavigationGlassMaterial.Clear,
                        ) {}
                    }
                }
            }
        }
    }

    fun updateBackdrop(bitmap: Bitmap?) {
        backdropImage.value = bitmap?.takeUnless { it.isRecycled }?.asImageBitmap()
    }
}

/** Triangle shape only; all glass optics/edge rendering are delegated to Glasmio GlassSurface. */
private class RoundedTriangleGripShape(
    private val topLeft: Boolean
) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val inset = 0.25f * density.density
        val left = inset
        val top = inset
        val right = size.width - inset
        val bottom = size.height - inset
        val frameCorner = 15f * density.density
        val triangleCorner = 5.5f * density.density
        val path = Path()

        if (topLeft) {
            path.moveTo(left + frameCorner, top)
            path.lineTo(right - triangleCorner, top)
            path.quadraticTo(right, top, right, top + triangleCorner)
            path.lineTo(left + triangleCorner, bottom - triangleCorner)
            path.quadraticTo(left, bottom, left, bottom - triangleCorner)
            path.lineTo(left, top + frameCorner)
            path.quadraticTo(left, top, left + frameCorner, top)
        } else {
            path.moveTo(right, top + triangleCorner)
            path.lineTo(right, bottom - frameCorner)
            path.quadraticTo(right, bottom, right - frameCorner, bottom)
            path.lineTo(left + triangleCorner, bottom)
            path.quadraticTo(left, bottom, left, bottom - triangleCorner)
            path.lineTo(right - triangleCorner, top + triangleCorner)
            path.quadraticTo(right, top, right, top + triangleCorner)
        }
        path.close()
        return Outline.Generic(path)
    }
}

internal class OverlayComposeLifecycleOwner : androidx.lifecycle.LifecycleOwner {
    private val lifecycleRegistry = androidx.lifecycle.LifecycleRegistry(this)
    override val lifecycle: androidx.lifecycle.Lifecycle
        get() = lifecycleRegistry

    init {
        lifecycleRegistry.currentState = androidx.lifecycle.Lifecycle.State.CREATED
        lifecycleRegistry.currentState = androidx.lifecycle.Lifecycle.State.STARTED
    }

    fun destroy() {
        lifecycleRegistry.currentState = androidx.lifecycle.Lifecycle.State.DESTROYED
    }
}
