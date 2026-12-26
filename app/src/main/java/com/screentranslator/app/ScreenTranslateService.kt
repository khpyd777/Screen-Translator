package com.screentranslator.app

import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.pm.ServiceInfo
import android.content.Intent
import android.text.Layout
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.ceil
import kotlin.math.floor

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as ComposeSize
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

private const val FRAME_STROKE_WIDTH_DP = 1f
private const val FRAME_BORDER_INSET_DP = 1.5f
private const val FRAME_CORNER_RADIUS_DP = 12f
private const val GRIP_VISUAL_SIZE_DP = 64f
private const val GRIP_TRIANGLE_FRACTION = 0.42f
private const val GRIP_OUTER_CORNER_RADIUS_DP = FRAME_CORNER_RADIUS_DP
private const val GRIP_INNER_CORNER_RADIUS_DP = 4f
private const val LANDSCAPE_FRAME_HEIGHT_FRACTION = 0.76f

class ScreenTranslateService : Service() {
    companion object {
        const val ACTION_START = "screen.start"
        const val ACTION_PAUSE = "screen.pause"
        const val ACTION_RESUME = "screen.resume"
        const val ACTION_STOP = "screen.stop"
        const val ACTION_UPDATE_TRANSLATION_BACKGROUND_OPACITY = "screen.update_translation_background_opacity"
        const val ACTION_UPDATE_FRAME_BORDER_TRANSPARENCY = "screen.update_frame_border_transparency"
        const val ACTION_UPDATE_TRIANGLE_GRIP_TRANSPARENCY = "screen.update_triangle_grip_transparency"
        const val ACTION_UPDATE_PERIODIC_FRAME_RECHECK = "screen.update_periodic_frame_recheck"
        const val ACTION_UPDATE_SCREEN_FRAME_RATE = "screen.update_screen_frame_rate"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_DATA = "projectionData"
        const val EXTRA_SOURCE_JAPANESE = "sourceJapanese"
        const val EXTRA_TRANSLATION_BACKGROUND_OPACITY = "translationBackgroundOpacity"
        const val EXTRA_FRAME_BORDER_TRANSPARENCY = "frameBorderTransparency"
        const val EXTRA_TRIANGLE_GRIP_TRANSPARENCY = "triangleGripTransparency"
        const val EXTRA_PERIODIC_FRAME_RECHECK_ENABLED = "periodicFrameRecheckEnabled"
        const val EXTRA_SCREEN_FRAME_RATE = "screenFrameRate"
        private const val CHANNEL = "screen_translator"
        private const val NOTIFICATION_ID = 19
        // ScreenFrameRate keeps the previous 40 ms cadence for the Default option.
        private const val LANDSCAPE_DEEP_SCAN_INTERVAL_MS = 8_000L
        private const val PORTRAIT_DEEP_SCAN_INTERVAL_MS = 12_000L
        private const val MAX_TRANSLATION_WORKERS = 6
        private const val CAPTURE_DEBOUNCE_MS = 120L
        private const val CLEAN_CAPTURE_WATCHDOG_MS = 2_000L
        private const val FRAME_COMPARE_WATCHDOG_MS = 4_000L
        private const val PROCESSING_WATCHDOG_MS = 12_000L
        private val ENGLISH_SUBJECT_CUES = setOf(
            "i", "you", "he", "she", "it", "we", "they", "there", "this", "that",
            "these", "those", "who", "what", "which", "the", "a", "an",
            "i'm", "you're", "we're", "they're", "it's", "that's", "there's"
        )
        private val ENGLISH_PREDICATE_CUES = setOf(
            "am", "is", "are", "was", "were", "be", "been", "being", "do", "does",
            "did", "have", "has", "had", "can", "could", "will", "would", "shall",
            "should", "may", "might", "must", "like", "likes", "liked", "love",
            "loves", "loved", "want", "wants", "need", "needs", "make", "makes",
            "made", "take", "takes", "took", "get", "gets", "got", "go", "goes",
            "went", "come", "comes", "came", "play", "plays", "played", "read",
            "reads", "write", "writes", "watch", "watches", "see", "sees", "saw",
            "know", "knows", "think", "thinks", "feel", "feels", "use", "uses",
            "used", "find", "finds", "keep", "keeps", "try", "tries", "help",
            "helps", "work", "works", "live", "lives", "move", "moves", "change",
            "changes", "look", "looks", "give", "gives", "tell", "tells", "show",
            "shows", "start", "starts", "stop", "stops", "open", "opens", "close",
            "closes", "wait", "waits", "enjoy", "enjoys", "prefer", "prefers",
            "mean", "means", "seem", "seems", "become", "becomes", "happen",
            "happens", "arrive", "arrives", "leave", "leaves", "eat", "eats",
            "drink", "drinks", "sleep", "sleeps", "walk", "walks", "run", "runs",
            "study", "studies", "learn", "learns", "chase", "chases", "build",
            "builds", "built", "create", "creates", "created", "include", "includes"
        )
        private val ENGLISH_CONNECTOR_CUES = setOf(
            "to", "of", "in", "on", "at", "for", "with", "from", "by", "as",
            "and", "but", "or", "because", "if", "while", "when", "where",
            "which", "who", "what", "after", "before", "during", "until",
            "since", "than", "so", "although", "about", "into", "through"
        )
    }

    private lateinit var wm: WindowManager
    private var projection: MediaProjection? = null
    // Translation engine is created when screen capture starts and closed with the service.
    private var engine: TranslatorEngine? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var frame: TranslationFrame? = null
    private var frameComposeOwner: OverlayComposeOwner? = null
    private var glasmioGripOverlay: GlasmioGripOverlay? = null
    private var frameDecorationView: View? = null
    private var overlay: FrameLayout? = null
    private var headerOverlay: View? = null
    private var resizeOverlay: View? = null
    private val paused = AtomicBoolean(false)
    private val processing = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val translationCache = ConcurrentHashMap<String, String>()
    private val processingGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private val translationGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var processingWatchdog: Runnable? = null
    private var pendingCaptureRunnable: Runnable? = null
    private var pendingCleanCaptureRunnable: Runnable? = null
    private var cleanCapturePending = false // Accessed only on main thread.
    private var cleanCaptureReady = false // True after the hidden output has passed a draw traversal.
    private var cleanCapturePreDrawObserver: ViewTreeObserver? = null
    private var cleanCapturePreDrawListener: ViewTreeObserver.OnPreDrawListener? = null
    private var cleanCaptureOutput: FrameLayout? = null
    private var cleanCapturePreviousVisibility = View.VISIBLE
    private var cleanCaptureWatchdog: Runnable? = null // Accessed only on main thread.
    private var captureRetryRunnable: Runnable? = null
    @Volatile private var activeTranslationJob: Job? = null
    private var translationRetryAttempt = 0
    private var translationRetryRunnable: Runnable? = null

    @Volatile private var screenWidth = 0
    @Volatile private var screenHeight = 0
    @Volatile private var screenGeometryGeneration = 0L
    // Portrait alone excludes the top status bar / display cutout. Landscape uses the full display.
    private var portraitTopLimit = 0
    private var captureWidth = 0
    private var captureHeight = 0
    private var screenDensityDpi = 0
    private var density = 1f
    private var displayManager: DisplayManager? = null
    private var displayListener: DisplayManager.DisplayListener? = null
    private var displayMetricsRefresh: Runnable? = null
    private var geometryFinishRunnable: Runnable? = null
    // Display/inset corrections are deferred while a finger is actively moving the frame.
    // Pair fields: orientationChanged, requestInsets.
    private var pendingOverlayGeometryUpdate: Pair<Boolean, Boolean>? = null
    private var moveHandleParams: WindowManager.LayoutParams? = null
    private var resizeHandleParams: WindowManager.LayoutParams? = null
    private var selectedJapaneseSource = false
    private var translationBackgroundOpacity = 0.80f
    private var frameBorderTransparency = 0.40f
    private var triangleGripTransparency = 0.20f
    private var periodicFrameRecheckEnabled = true
    private var screenFrameRate = ScreenFrameRate.DEFAULT_OPTION
    private var frameIntervalNanos = ScreenFrameRate.intervalNanos(ScreenFrameRate.DEFAULT_OPTION)
    private var latinRecognizer: TextRecognizer? = null
    private var japaneseRecognizer: TextRecognizer? = null
    private var capturePending = false // Accessed only on main thread.
    private var frameCompareGeneration = 0L // Accessed only on main thread.
    private var frameCompareWatchdog: Runnable? = null // Accessed only on main thread.
    // Monotonic timestamp of the last lightweight screen sample, in nanoseconds.
    private var lastCaptureAtNanos = 0L
    private var lastLandscapeDeepScanAt = 0L
    private var lastPortraitDeepScanAt = 0L
    @Volatile private var lastPixelHash = Long.MIN_VALUE
    private var lastVisibleFrameHash = Long.MIN_VALUE
    private val translationTextViews = mutableMapOf<String, TextView>()
    // Visual-only sampling remains active while OCR is intentionally paused for gestures.
    private var glassInteractionActive = false
    // Freeze OCR sampling while the user moves/resizes the capture window.
    private var geometryAdjusting = false
    private var lastRecognizedSignature: String? = null
    // Text identity is independent from OCR coordinates: scrolling moves labels, not translations.
    private var lastTranslationContentSignature: String? = null
    private var latestTranslationCandidates: List<BlockItem> = emptyList()
    private var latestTranslationCaptureRegion: CaptureRegion? = null
    // Full-screen OCR is an auxiliary layout pass, cached by cropped source text identity.
    private var lastCropOcrSourceSignature: String? = null
    private var lastFullScreenAnalysisSourceSignature: String? = null
    private var latestFullScreenLayoutHints: List<FullScreenLayoutHint> = emptyList()
    private var activeTranslationSignature: String? = null
    private var emptyCandidateRounds = 0
    private var emptyCandidateRecheck: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startCapture(intent)
            ACTION_PAUSE -> paused.set(true)
            ACTION_RESUME -> {
                paused.set(false)
                // Resume always requests a fresh OCR pass, including a translation that
                // was waiting for a network retry while the service was paused.
                lastVisibleFrameHash = Long.MIN_VALUE
                lastPixelHash = Long.MIN_VALUE
                lastCaptureAtNanos = 0L
            }
            ACTION_UPDATE_TRANSLATION_BACKGROUND_OPACITY -> {
                translationBackgroundOpacity = intent
                    ?.getFloatExtra(EXTRA_TRANSLATION_BACKGROUND_OPACITY, translationBackgroundOpacity)
                    ?.coerceIn(0f, 1f) ?: translationBackgroundOpacity
                applyTranslationBackgroundOpacity()
                // Slider events can arrive when the service is not active; do not leave
                // an otherwise idle Service instance running just to store the setting.
                if (projection == null) stopSelf(startId)
            }
            ACTION_UPDATE_FRAME_BORDER_TRANSPARENCY -> {
                frameBorderTransparency = intent
                    ?.getFloatExtra(EXTRA_FRAME_BORDER_TRANSPARENCY, frameBorderTransparency)
                    ?.coerceIn(0f, 1f) ?: frameBorderTransparency
                applyFrameBorderTransparency()
                if (projection == null) stopSelf(startId)
            }
            ACTION_UPDATE_TRIANGLE_GRIP_TRANSPARENCY -> {
                triangleGripTransparency = intent
                    ?.getFloatExtra(EXTRA_TRIANGLE_GRIP_TRANSPARENCY, triangleGripTransparency)
                    ?.coerceIn(0f, 1f) ?: triangleGripTransparency
                applyTriangleGripTransparency()
                if (projection == null) stopSelf(startId)
            }
            ACTION_UPDATE_PERIODIC_FRAME_RECHECK -> {
                val enabled = intent?.getBooleanExtra(
                    EXTRA_PERIODIC_FRAME_RECHECK_ENABLED,
                    periodicFrameRecheckEnabled
                ) ?: periodicFrameRecheckEnabled
                if (enabled != periodicFrameRecheckEnabled) {
                    periodicFrameRecheckEnabled = enabled
                    if (enabled) {
                        // Start a fresh interval when the user turns timed review back on.
                        val now = android.os.SystemClock.elapsedRealtime()
                        lastLandscapeDeepScanAt = now
                        lastPortraitDeepScanAt = now
                    }
                    updateHeaderStatus(
                        if (enabled) "画面定时复查已开启"
                        else "画面定时复查已关闭 · 画面变化检测仍运行"
                    )
                }
                if (projection == null) stopSelf(startId)
            }
            ACTION_UPDATE_SCREEN_FRAME_RATE -> {
                val requestedRate = intent?.getIntExtra(
                    EXTRA_SCREEN_FRAME_RATE,
                    screenFrameRate
                ) ?: screenFrameRate
                val normalizedRate = ScreenFrameRate.normalize(requestedRate)
                if (normalizedRate != screenFrameRate) {
                    screenFrameRate = normalizedRate
                    frameIntervalNanos = ScreenFrameRate.intervalNanos(normalizedRate)
                    lastCaptureAtNanos = 0L
                    val rateLabel = if (normalizedRate == ScreenFrameRate.DEFAULT_OPTION) {
                        "默认（约 25 次/秒）"
                    } else {
                        "目标 $normalizedRate 帧/秒"
                    }
                    updateHeaderStatus("屏幕帧率已切换：$rateLabel")
                }
                if (projection == null) stopSelf(startId)
            }
            ACTION_STOP -> stopSelf()
        }
        // Projection tokens are session-bound; after process death fresh user consent is required.
        return START_NOT_STICKY
    }

    private fun startCapture(intent: Intent) {
        if (projection != null) return
        createChannel()
        val notificationBuilder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val openAppPendingIntent = createOpenAppPendingIntent()
        val notification = notificationBuilder
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("屏幕翻译器正在运行")
            .setContentText("正在识别整个屏幕中自由框内的文字")
            .setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(openAppPendingIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
        startForeground(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        )

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        @Suppress("DEPRECATION")
        val data = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_DATA)
        }
        if (data == null || resultCode != Activity.RESULT_OK) {
            stopSelf()
            return
        }

        selectedJapaneseSource = intent.getBooleanExtra(EXTRA_SOURCE_JAPANESE, false)
        periodicFrameRecheckEnabled = intent.getBooleanExtra(
            EXTRA_PERIODIC_FRAME_RECHECK_ENABLED,
            true
        )
        screenFrameRate = ScreenFrameRate.normalize(
            intent.getIntExtra(EXTRA_SCREEN_FRAME_RATE, ScreenFrameRate.DEFAULT_OPTION)
        )
        frameIntervalNanos = ScreenFrameRate.intervalNanos(screenFrameRate)
        engine = TranslatorEngine().also { translator ->
            translator.onStatus = { message -> updateHeaderStatus(message) }
        }
        updateHeaderStatus(
            if (selectedJapaneseSource) "只识别日文 · 翻译为中文" else "只识别英文 · 翻译为中文"
        )
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        captureWidth = screenWidth
        captureHeight = screenHeight
        lastLandscapeDeepScanAt = 0L
        lastPortraitDeepScanAt = 0L
        screenDensityDpi = metrics.densityDpi
        density = metrics.density
        portraitTopLimit = dp(44)

        latinRecognizer = if (selectedJapaneseSource) null
            else TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        japaneseRecognizer = if (selectedJapaneseSource) {
            TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        } else null
        translationBackgroundOpacity = intent.getFloatExtra(
            EXTRA_TRANSLATION_BACKGROUND_OPACITY,
            0.80f
        ).coerceIn(0f, 1f)
        frameBorderTransparency = intent.getFloatExtra(
            EXTRA_FRAME_BORDER_TRANSPARENCY,
            0.40f
        ).coerceIn(0f, 1f)
        triangleGripTransparency = intent.getFloatExtra(
            EXTRA_TRIANGLE_GRIP_TRANSPARENCY,
            0.20f
        ).coerceIn(0f, 1f)
        showFrame(0.88f)

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopSelf()
            }

            override fun onCapturedContentResize(width: Int, height: Int) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    handleCapturedContentResize(width, height)
                }
            }
        }, mainHandler)

        reader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 3)
        reader?.setOnImageAvailableListener({ source -> onFrameAvailable(source) }, mainHandler)
        virtualDisplay = projection?.createVirtualDisplay(
            "ScreenTranslator",
            screenWidth,
            screenHeight,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader?.surface,
            null,
            mainHandler
        )
        registerDisplayChangeListener()
    }


    /**
     * Track the physical display independently from the MediaProjection output.
     * Overlay coordinates always use the physical display; API 34+ projection
     * callbacks provide the exact output Surface dimensions.
     */
    private fun registerDisplayChangeListener() {
        val manager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit

            override fun onDisplayChanged(displayId: Int) {
                if (displayId != wm.defaultDisplay.displayId) return
                displayMetricsRefresh?.let { mainHandler.removeCallbacks(it) }
                val refresh = Runnable {
                    displayMetricsRefresh = null
                    val metrics = DisplayMetrics()
                    @Suppress("DEPRECATION")
                    wm.defaultDisplay.getRealMetrics(metrics)
                    updateScreenGeometry(
                        metrics.widthPixels,
                        metrics.heightPixels,
                        metrics.densityDpi,
                        metrics.density
                    )
                }
                displayMetricsRefresh = refresh
                mainHandler.postDelayed(refresh, 180L)
            }
        }
        displayManager = manager
        displayListener = listener
        manager.registerDisplayListener(listener, mainHandler)
    }

    private fun updateScreenGeometry(width: Int, height: Int, densityDpi: Int, densityValue: Float) {
        if (width <= 0 || height <= 0) return
        val changed = width != screenWidth || height != screenHeight
        density = densityValue
        screenDensityDpi = densityDpi
        if (!changed) return

        val previousOrientation = ScreenOrientationDispatcher.detectDisplayOrientation(screenWidth, screenHeight)
        val nextOrientation = ScreenOrientationDispatcher.detectDisplayOrientation(width, height)
        val orientationChanged = previousOrientation != nextOrientation
        beginGeometryAdjustment()
        screenWidth = width
        screenHeight = height
        // Publish the new dimensions before the volatile generation token.
        screenGeometryGeneration += 1L
        lastLandscapeDeepScanAt = 0L
        lastPortraitDeepScanAt = 0L

        updateOverlayForScreenGeometry(orientationChanged)
        clearTranslationOverlay()

        // Before Android 14 there is no captured-content resize callback.
        // Keep the virtual display and its ImageReader in step with rotation here.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            resizeCaptureSurface(width, height, densityDpi)
        }

        lastVisibleFrameHash = Long.MIN_VALUE
        lastPixelHash = Long.MIN_VALUE
        lastCaptureAtNanos = 0L
        Log.i(
            "ScreenTranslator",
            "Physical display changed to ${width}x${height}; orientationChanged=$orientationChanged"
        )
        scheduleGeometryAdjustmentFinish()
    }

    private fun handleCapturedContentResize(width: Int, height: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || width <= 0 || height <= 0) return

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        updateScreenGeometry(
            metrics.widthPixels,
            metrics.heightPixels,
            metrics.densityDpi,
            metrics.density
        )
        resizeCaptureSurface(width, height, metrics.densityDpi)
        lastVisibleFrameHash = Long.MIN_VALUE
        lastPixelHash = Long.MIN_VALUE
        lastCaptureAtNanos = 0L
        scheduleGeometryAdjustmentFinish()
        Log.i("ScreenTranslator", "Captured content resized to ${width}x${height}")
    }

    private fun resizeCaptureSurface(width: Int, height: Int, densityDpi: Int) {
        if (width <= 0 || height <= 0) return
        if (width == captureWidth && height == captureHeight) return
        val display = virtualDisplay ?: return

        beginGeometryAdjustment()
        val nextReader = try {
            ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        } catch (error: Exception) {
            Log.e("ScreenTranslator", "Unable to recreate ImageReader for display resize", error)
            updateHeaderStatus("屏幕方向已变化，截图缓冲区调整失败")
            return
        }
        nextReader.setOnImageAvailableListener({ source -> onFrameAvailable(source) }, mainHandler)

        try {
            display.resize(width, height, densityDpi)
            display.setSurface(nextReader.surface)
        } catch (error: Exception) {
            nextReader.setOnImageAvailableListener(null, null)
            nextReader.close()
            Log.e("ScreenTranslator", "Unable to resize MediaProjection virtual display", error)
            updateHeaderStatus("屏幕方向已变化，截图画面正在恢复")
            return
        }

        val previousReader = reader
        reader = nextReader
        captureWidth = width
        captureHeight = height
        screenGeometryGeneration += 1L
        previousReader?.setOnImageAvailableListener(null, null)
        try {
            previousReader?.close()
        } catch (error: Exception) {
            Log.w("ScreenTranslator", "Old ImageReader close failed after resize", error)
        }
        lastVisibleFrameHash = Long.MIN_VALUE
        lastPixelHash = Long.MIN_VALUE
        lastCaptureAtNanos = 0L
        scheduleGeometryAdjustmentFinish()
    }

    private fun calculateFrameGeometry(): FrameGeometry {
        val bounds = frameMovementBounds()
        val availableWidth = bounds.width().coerceAtLeast(1)
        val availableHeight = bounds.height().coerceAtLeast(1)
        val minWidth = dp(190).coerceAtMost(availableWidth)
        val minHeight = dp(150).coerceAtMost(availableHeight)

        if (screenWidth > screenHeight) {
            // Landscape uses the complete current display; side cutouts are not excluded.
            val width = (availableWidth * 0.84f).toInt().coerceIn(minWidth, availableWidth)
            val height = (availableHeight * LANDSCAPE_FRAME_HEIGHT_FRACTION)
                .toInt().coerceIn(minHeight, availableHeight)
            val x = bounds.left + (availableWidth - width) / 2
            val y = bounds.top + (availableHeight - height) / 2
            return FrameGeometry(width, height, x, y)
        }

        // Portrait keeps the familiar frame proportions, with only the top inset protected.
        val width = (availableWidth * 0.84f).toInt().coerceIn(minWidth, availableWidth)
        val height = (availableHeight * 0.46f).toInt().coerceIn(minHeight, availableHeight)
        val x = dp(20).coerceIn(bounds.left, (bounds.right - width).coerceAtLeast(bounds.left))
        val preferredY = (screenHeight * 0.18f).toInt()
        val y = preferredY.coerceIn(bounds.top, (bounds.bottom - height).coerceAtLeast(bounds.top))
        return FrameGeometry(width, height, x, y)
    }

    private fun updateOverlayForScreenGeometry(
        orientationChanged: Boolean,
        requestInsets: Boolean = true
    ) {
        val currentFrame = frame ?: return
        if (glassInteractionActive) {
            val pending = pendingOverlayGeometryUpdate
            pendingOverlayGeometryUpdate = Pair(
                (pending?.first == true) || orientationChanged,
                (pending?.second == true) || requestInsets
            )
            Log.i(
                "ScreenTranslator",
                "Deferring overlay geometry correction until the active gesture ends"
            )
            return
        }
        val params = currentFrame.params
        val bounds = frameMovementBounds()
        val availableWidth = bounds.width().coerceAtLeast(1)
        val availableHeight = bounds.height().coerceAtLeast(1)
        val minWidth = dp(190).coerceAtMost(availableWidth)
        val minHeight = dp(150).coerceAtMost(availableHeight)

        if (orientationChanged) {
            val geometry = calculateFrameGeometry()
            params.width = geometry.width
            params.height = geometry.height
            params.x = geometry.x
            params.y = geometry.y
        } else {
            params.width = params.width.coerceIn(minWidth, availableWidth)
            params.height = params.height.coerceIn(minHeight, availableHeight)
            val maxX = (bounds.right - params.width).coerceAtLeast(bounds.left)
            val maxY = (bounds.bottom - params.height).coerceAtLeast(bounds.top)
            params.x = params.x.coerceIn(bounds.left, maxX)
            params.y = params.y.coerceIn(bounds.top, maxY)
        }

        applyFrameLayerGeometry(currentFrame.contentSurface, params.width, params.height, params.x, params.y)
        applyFrameLayerGeometry(currentFrame.controlSurface, params.width, params.height, params.x, params.y)
        currentFrame.rootParams.width = screenWidth
        currentFrame.rootParams.height = screenHeight
        try {
            wm.updateViewLayout(currentFrame.root, currentFrame.rootParams)
            val moveView = headerOverlay ?: return
            val moveParams = moveHandleParams ?: return
            val resizeView = resizeOverlay ?: return
            val resizeParams = resizeHandleParams ?: return
            syncGripWindowsAfterNextLayout(
                currentFrame.controlSurface,
                params.width,
                params.height,
                moveView,
                moveParams,
                resizeView,
                resizeParams
            ) { }
            // Only portrait needs an inset refresh; landscape deliberately ignores all cutouts/bars.
            if (requestInsets && screenWidth <= screenHeight) {
                currentFrame.root.post { currentFrame.root.requestApplyInsets() }
            }
        } catch (error: Exception) {
            Log.e("ScreenTranslator", "Unable to reposition overlay after display rotation", error)
        }
    }

    /** Update only the top portrait exclusion. Landscape intentionally ignores all insets. */
    private fun updatePortraitTopLimit(windowInsets: WindowInsets) {
        // Read only the top status-bar / cutout inset. Do not use side, bottom,
        // navigation-bar, gesture, or rounded-corner values as frame boundaries.
        if (screenWidth > screenHeight || screenHeight <= 0) return
        val top = windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()
        ).top.coerceIn(0, (screenHeight - 1).coerceAtLeast(0))
        if (top == portraitTopLimit) return

        portraitTopLimit = top
        Log.i("ScreenTranslator", "Portrait top limit updated: $portraitTopLimit")
        // Insets are delivered during a view traversal; apply any correction afterwards.
        mainHandler.post {
            if (frame == null || screenWidth > screenHeight) return@post
            if (glassInteractionActive) {
                val pending = pendingOverlayGeometryUpdate
                pendingOverlayGeometryUpdate = Pair(
                    pending?.first == true,
                    pending?.second == true
                )
                Log.i(
                    "ScreenTranslator",
                    "Deferring portrait inset correction until the active gesture ends"
                )
                return@post
            }
            if (!geometryAdjusting) beginGeometryAdjustment()
            updateOverlayForScreenGeometry(orientationChanged = false, requestInsets = false)
            scheduleGeometryAdjustmentFinish()
        }
    }

    private fun frameMovementBounds(): Rect {
        val width = screenWidth.coerceAtLeast(1)
        val height = screenHeight.coerceAtLeast(1)
        // Both orientations use the physical display edges. Only portrait has a top inset.
        val top = if (width > height) 0 else portraitTopLimit.coerceIn(0, height - 1)
        return Rect(0, top, width, height)
    }

    private fun scheduleGeometryAdjustmentFinish() {
        geometryFinishRunnable?.let { mainHandler.removeCallbacks(it) }
        val finish = Runnable {
            geometryFinishRunnable = null
            finishGeometryAdjustment()
        }
        geometryFinishRunnable = finish
        mainHandler.postDelayed(finish, 240L)
    }

    /**
     * Convert the frame's physical-display bounds to the actual MediaProjection buffer.
     * The two coordinate spaces normally match, but can differ on resized captures.
     */
    /**
     * Dispatch frame capture geometry by orientation. Portrait keeps its v3.1.10
     * implementation unchanged; landscape uses its own display-to-buffer conversion.
     */
    private fun captureRegionForView(
        view: View,
        actualBufferWidth: Int? = null,
        actualBufferHeight: Int? = null
    ): CaptureRegion {
        val displayWidth = screenWidth.coerceAtLeast(1)
        val displayHeight = screenHeight.coerceAtLeast(1)
        val bufferWidth = (actualBufferWidth ?: captureWidth).coerceAtLeast(1)
        val bufferHeight = (actualBufferHeight ?: captureHeight).coerceAtLeast(1)
        val displayRotation = try {
            @Suppress("DEPRECATION")
            wm.defaultDisplay.rotation
        } catch (_: Exception) {
            android.view.Surface.ROTATION_0
        }
        val snapshot = ScreenOrientationDispatcher.createSnapshot(
            displayWidth = displayWidth,
            displayHeight = displayHeight,
            bufferWidth = bufferWidth,
            bufferHeight = bufferHeight,
            displayRotation = displayRotation,
            geometryGeneration = screenGeometryGeneration
        ) ?: throw IllegalStateException("Invalid screen orientation geometry")

        Log.d(
            "ScreenTranslator",
            "Orientation dispatch: ${snapshot.orientation} " +
                "display=${snapshot.displayWidth}x${snapshot.displayHeight} " +
                "buffer=${snapshot.bufferWidth}x${snapshot.bufferHeight} " +
                "generation=${snapshot.geometryGeneration}"
        )

        return when (snapshot.orientation) {
            ScreenOrientation.LANDSCAPE -> captureRegionForLandscape(view, snapshot)
            ScreenOrientation.PORTRAIT -> captureRegionForPortrait(view, snapshot)
        }
    }

    /**
     * Landscape capture mapping is independent from portrait. Every capture carries
     * the exact display/buffer geometry and orientation generation selected at capture time.
     */
    private fun captureRegionForLandscape(
        view: View,
        snapshot: ScreenOrientationSnapshot
    ): CaptureRegion {
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        val displayWidth = snapshot.displayWidth
        val displayHeight = snapshot.displayHeight
        val bufferWidth = snapshot.bufferWidth
        val bufferHeight = snapshot.bufferHeight
        val transformedParent = view.parent as? View
        val visibleWidth = (view.width * (transformedParent?.scaleX ?: 1f)).coerceAtLeast(1f)
        val visibleHeight = (view.height * (transformedParent?.scaleY ?: 1f)).coerceAtLeast(1f)

        val matchingOrientation = (displayWidth > displayHeight) == (bufferWidth > bufferHeight)
        val scaleX = bufferWidth.toDouble() / displayWidth.toDouble()
        val scaleY = bufferHeight.toDouble() / displayHeight.toDouble()
        val left = if (matchingOrientation) {
            floor(location[0].toDouble() * scaleX).toInt().coerceIn(0, bufferWidth - 1)
        } else 0
        val top = if (matchingOrientation) {
            floor(location[1].toDouble() * scaleY).toInt().coerceIn(0, bufferHeight - 1)
        } else 0
        val right = if (matchingOrientation) {
            ceil((location[0].toDouble() + visibleWidth) * scaleX).toInt()
                .coerceIn(left + 1, bufferWidth)
        } else bufferWidth
        val bottom = if (matchingOrientation) {
            ceil((location[1].toDouble() + visibleHeight) * scaleY).toInt()
                .coerceIn(top + 1, bufferHeight)
        } else bufferHeight

        val region = CaptureRegion(
            left = left,
            top = top,
            width = right - left,
            height = bottom - top,
            landscapeDisplayWidth = displayWidth,
            landscapeDisplayHeight = displayHeight,
            landscapeBufferWidth = bufferWidth,
            landscapeBufferHeight = bufferHeight,
            landscapeOutputLeftOnScreen = location[0].toFloat(),
            landscapeOutputTopOnScreen = location[1].toFloat(),
            landscapeOutputVisibleWidthOnScreen = visibleWidth,
            landscapeOutputVisibleHeightOnScreen = visibleHeight,
            landscapeOutputWidth = view.width,
            landscapeOutputHeight = view.height,
            orientationSnapshot = snapshot
        )
        Log.i(
            "ScreenTranslator",
            "Landscape watch region display=${displayWidth}x${displayHeight} " +
                "buffer=${bufferWidth}x${bufferHeight} matchingOrientation=$matchingOrientation " +
                "generation=${snapshot.geometryGeneration} region=$region"
        )
        return region
    }

    private fun captureRegionForPortrait(
        view: View,
        snapshot: ScreenOrientationSnapshot
    ): CaptureRegion {
        val location = IntArray(2)
        view.getLocationOnScreen(location)

        val displayWidth = snapshot.displayWidth
        val displayHeight = snapshot.displayHeight
        // Preserve the established portrait mapping; captureWidth/Height track the ImageReader surface.
        val bufferWidth = captureWidth.coerceAtLeast(1)
        val bufferHeight = captureHeight.coerceAtLeast(1)

        val transformedParent = view.parent as? View
        val visibleWidth = ceil(view.width * (transformedParent?.scaleX ?: 1f))
            .toInt().coerceAtLeast(1)
        val visibleHeight = ceil(view.height * (transformedParent?.scaleY ?: 1f))
            .toInt().coerceAtLeast(1)

        val left = (location[0].toLong() * bufferWidth / displayWidth)
            .toInt().coerceIn(0, bufferWidth - 1)
        val top = (location[1].toLong() * bufferHeight / displayHeight)
            .toInt().coerceIn(0, bufferHeight - 1)
        val right = ((location[0] + visibleWidth).toLong() * bufferWidth / displayWidth)
            .toInt().coerceIn(left + 1, bufferWidth)
        val bottom = ((location[1] + visibleHeight).toLong() * bufferHeight / displayHeight)
            .toInt().coerceIn(top + 1, bufferHeight)

        return CaptureRegion(
            left,
            top,
            right - left,
            bottom - top,
            orientationSnapshot = snapshot
        )
    }

    private fun isOrientationSnapshotCurrent(snapshot: ScreenOrientationSnapshot?): Boolean {
        if (snapshot == null) return false
        return ScreenOrientationDispatcher.isCurrent(
            snapshot,
            currentDisplayWidth = screenWidth,
            currentDisplayHeight = screenHeight,
            currentGeometryGeneration = screenGeometryGeneration
        )
    }

    private fun isCaptureBufferReady(
        snapshot: ScreenOrientationSnapshot?,
        imageWidth: Int,
        imageHeight: Int
    ): Boolean {
        if (snapshot == null) return false
        return ScreenOrientationDispatcher.isCaptureBufferReady(snapshot, imageWidth, imageHeight)
    }

    /**
     * Compare the visible frame first. Unchanged frames keep the translation layer on-screen;
     * only a settled visual change or a periodic deep check briefly hides it for clean OCR.
     */
    /**
     * Recognition clock: sample lightweight pixels at about 25 Hz. A pixel change schedules
     * OCR; translation is a separate job and never blocks this sampling/recognition loop.
     */
    private fun onFrameAvailable(source: ImageReader) {
        if (source !== reader) {
            try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
            return
        }
        // A user interaction freezes the whole recognition pipeline first.
        // Do not let a stale clean-capture callback hide the translated text while dragging.
        if (glassInteractionActive || geometryAdjusting) {
            try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
            return
        }
        // Only process an armed clean frame when no gesture is active.
        if (cleanCapturePending) {
            if (cleanCaptureReady) {
                pendingCleanCaptureRunnable?.run()
            } else {
                try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
            }
            return
        }
        if (capturePending) {
            try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
            return
        }
        if (paused.get() || processing.get()) {
            try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
            return
        }
        val now = SystemClock.elapsedRealtime()
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        if (nowNanos - lastCaptureAtNanos < frameIntervalNanos) {
            try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
            return
        }

        val currentFrame = frame
        if (currentFrame == null || currentFrame.output.width < dp(100) || currentFrame.output.height < dp(80)) {
            try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
            return
        }

        capturePending = true
        val compareGeneration = ++frameCompareGeneration
        armFrameCompareWatchdog(compareGeneration)
        lastCaptureAtNanos = nowNanos
        // Hash the full frame. A translation label changing over source text must not
        // mask later changes in that same part of the screen.
        val visibleImage = try { source.acquireLatestImage() } catch (error: Exception) {
            Log.e("ScreenTranslator", "Unable to inspect visible screen frame", error)
            null
        }
        if (visibleImage == null) {
            releaseFrameComparePending(compareGeneration)
            Log.w("ScreenTranslator", "ImageReader returned no frame for change detection")
            scheduleCaptureRetry("屏幕截图暂不可用")
            return
        }

        val region = try {
            captureRegionForView(
                currentFrame.output,
                visibleImage.width,
                visibleImage.height
            )
        } catch (error: Exception) {
            try { visibleImage.close() } catch (_: Exception) { }
            releaseFrameComparePending(compareGeneration)
            Log.e("ScreenTranslator", "Unable to snapshot screen orientation for frame comparison", error)
            scheduleCaptureRetry("屏幕方向正在同步")
            return
        }
        val orientationSnapshot = region.orientationSnapshot
        if (!isOrientationSnapshotCurrent(orientationSnapshot) ||
            !isCaptureBufferReady(orientationSnapshot, visibleImage.width, visibleImage.height)
        ) {
            try { visibleImage.close() } catch (_: Exception) { }
            releaseFrameComparePending(compareGeneration)
            Log.i(
                "ScreenTranslator",
                "Discarding frame while orientation/buffer syncs: " +
                    "display=${screenWidth}x${screenHeight} " +
                    "buffer=${orientationSnapshot?.bufferWidth}x${orientationSnapshot?.bufferHeight}"
            )
            scheduleCaptureRetry("屏幕方向与截图缓冲区正在同步", 450L)
            return
        }

        scope.launch(Dispatchers.Default) {
            val visibleHash = try {
                quickFrameHash(visibleImage, region)
            } catch (error: Exception) {
                Log.w("ScreenTranslator", "Fast pixel sampling failed; scheduling OCR", error)
                null
            } finally {
                try { visibleImage.close() } catch (_: Exception) { }
            }

            withContext(Dispatchers.Main.immediate) {
                if (compareGeneration != frameCompareGeneration) return@withContext
                releaseFrameComparePending(compareGeneration)
                val hash = visibleHash ?: run {
                    lastVisibleFrameHash = Long.MIN_VALUE
                    lastPixelHash = Long.MIN_VALUE
                    return@withContext
                }
                // Deep-scan timing must be independent of ordinary pixel changes.
                // A blinking cursor or animation must not keep resetting the timer and
                // indefinitely postpone the clean OCR pass that reveals text under labels.
                val forceLandscapeDeepScan = periodicFrameRecheckEnabled &&
                    screenWidth > screenHeight &&
                    (lastLandscapeDeepScanAt == 0L ||
                        now - lastLandscapeDeepScanAt >= LANDSCAPE_DEEP_SCAN_INTERVAL_MS)
                val forcePortraitDeepScan = periodicFrameRecheckEnabled &&
                    screenWidth <= screenHeight &&
                    (lastPortraitDeepScanAt == 0L ||
                        now - lastPortraitDeepScanAt >= PORTRAIT_DEEP_SCAN_INTERVAL_MS)
                val frameContentChanged = hash != lastVisibleFrameHash
                // Only a timer-only pass is suppressible by the setting. A genuine
                // visible frame change must still be OCR-processed even at the timer boundary.
                val periodicRecheckTriggered = !frameContentChanged &&
                    (forceLandscapeDeepScan || forcePortraitDeepScan)
                if (!frameContentChanged && !forceLandscapeDeepScan && !forcePortraitDeepScan) {
                    return@withContext
                }
                lastVisibleFrameHash = hash
                if (forceLandscapeDeepScan) {
                    lastLandscapeDeepScanAt = now
                    lastPixelHash = Long.MIN_VALUE
                    Log.i("ScreenTranslator", "Landscape periodic deep scan triggered")
                } else if (forcePortraitDeepScan) {
                    lastPortraitDeepScanAt = now
                    lastPixelHash = Long.MIN_VALUE
                    Log.i("ScreenTranslator", "Portrait periodic deep scan triggered")
                }

                pendingCaptureRunnable?.let { mainHandler.removeCallbacks(it) }
                val captureAfterSettling = Runnable {
                    pendingCaptureRunnable = null
                    if (periodicRecheckTriggered && !periodicFrameRecheckEnabled) return@Runnable
                    if (glassInteractionActive || geometryAdjusting) return@Runnable
                    if (paused.get()) return@Runnable
                    if (processing.get()) {
                        scheduleCaptureRetry("截图确认时识别任务仍在运行")
                        return@Runnable
                    }
                    val activeFrame = frame ?: return@Runnable
                    // Our Chinese labels sit directly over the original source text.
                    // Hide only the text layer briefly so MediaProjection captures the
                    // unobstructed source, while keeping the frame outline visible.
                    val output = activeFrame.output
                    val previousVisibility = output.visibility
                    try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
                    cleanCapturePending = true
                    cleanCaptureReady = false
                    cleanCaptureOutput = output
                    cleanCapturePreviousVisibility = previousVisibility
                    output.visibility = View.INVISIBLE
                    output.invalidate()

                    // If a screen transition or ImageReader stall prevents the clean-frame
                    // callback from running, always restore the overlay and reopen capture.
                    cleanCaptureWatchdog?.let { mainHandler.removeCallbacks(it) }
                    val cleanWatchdog = Runnable {
                        if (!cleanCapturePending || cleanCaptureOutput !== output) return@Runnable
                        pendingCleanCaptureRunnable?.let { mainHandler.removeCallbacks(it) }
                        pendingCleanCaptureRunnable = null
                        removeCleanCapturePreDrawListener()
                        output.visibility = previousVisibility
                        output.invalidate()
                        cleanCaptureOutput = null
                        cleanCapturePending = false
                        cleanCaptureReady = false
                        cleanCaptureWatchdog = null
                        lastVisibleFrameHash = Long.MIN_VALUE
                        lastPixelHash = Long.MIN_VALUE
                        scheduleCaptureRetry("切屏期间截图等待超时")
                        Log.w("ScreenTranslator", "Clean capture watchdog restored the OCR loop")
                    }
                    cleanCaptureWatchdog = cleanWatchdog
                    mainHandler.postDelayed(cleanWatchdog, CLEAN_CAPTURE_WATCHDOG_MS)

                    val captureWithoutTranslation = Runnable {
                        if (glassInteractionActive || geometryAdjusting) {
                            cancelPendingCleanCapture()
                            return@Runnable
                        }
                        if (!cleanCapturePending || !cleanCaptureReady) return@Runnable
                        pendingCleanCaptureRunnable = null
                        cleanCaptureWatchdog?.let { mainHandler.removeCallbacks(it) }
                        cleanCaptureWatchdog = null
                        removeCleanCapturePreDrawListener()
                        val cleanImage = try { source.acquireLatestImage() } catch (error: Exception) {
                            Log.e("ScreenTranslator", "Unable to acquire clean OCR frame", error)
                            null
                        }
                        output.visibility = previousVisibility
                        output.invalidate()
                        if (cleanCaptureOutput === output) cleanCaptureOutput = null
                        cleanCapturePending = false
                        cleanCaptureReady = false

                        if (cleanImage == null) {
                            Log.w("ScreenTranslator", "No clean OCR frame after hidden output was drawn")
                            scheduleCaptureRetry("正式截图帧获取失败")
                        } else {
                            val settledRegion = captureRegionForView(
                                output,
                                cleanImage.width,
                                cleanImage.height
                            )
                            processImage(cleanImage, settledRegion)
                        }
                    }
                    pendingCleanCaptureRunnable = captureWithoutTranslation
                    armCleanCaptureReadiness(output)
                }
                pendingCaptureRunnable = captureAfterSettling
                mainHandler.postDelayed(captureAfterSettling, CAPTURE_DEBOUNCE_MS)
            }
        }
    }

    private fun showFrame(alpha: Float) {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            clipChildren = false
            clipToPadding = false
            setOnApplyWindowInsetsListener { _, insets ->
                updatePortraitTopLimit(insets)
                insets
            }
        }
        val composeOwner = OverlayComposeOwner()
        root.setViewTreeLifecycleOwner(composeOwner)
        root.setViewTreeSavedStateRegistryOwner(composeOwner)
        frameComposeOwner = composeOwner

        // Translation-content layer: text output only; it owns no gesture handling.
        val contentSurface = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            clipChildren = false
            clipToPadding = false
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            pivotX = 0f
            pivotY = 0f
        }
        // Border/control layer: visual frame and glass corner controls.
        // All move/resize gesture handlers are attached to this layer's input targets.
        val controlSurface = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            clipChildren = false
            clipToPadding = false
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            pivotX = 0f
            pivotY = 0f
        }
        val output = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            clipChildren = false
            clipToPadding = false
        }
        val outputInset = dp(3)
        val outputBounds = FrameLayout.LayoutParams(-1, -1).apply {
            topMargin = outputInset
            bottomMargin = outputInset
            leftMargin = outputInset
            rightMargin = outputInset
        }
        contentSurface.addView(output, outputBounds)

        val frameOutline = FrameDecorationView(context = this)
        frameDecorationView = frameOutline
        // Keep the frame border native; only the two triangle buttons use Glasmio.
        val outlineBounds = FrameLayout.LayoutParams(-1, -1)
        controlSurface.addView(frameOutline, outlineBounds)

        val glassGripOverlay = GlasmioGripOverlay(this)
        glasmioGripOverlay = glassGripOverlay
        controlSurface.addView(glassGripOverlay.view, FrameLayout.LayoutParams(-1, -1))
        applyFrameBorderTransparency()
        applyTriangleGripTransparency()

        val initialGeometry = calculateFrameGeometry()
        val initialWidth = initialGeometry.width
        val initialHeight = initialGeometry.height
        val initialX = initialGeometry.x
        val frameTop = initialGeometry.y

        val frameParams = WindowManager.LayoutParams(
            initialWidth, initialHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = initialX
            y = frameTop
            this.alpha = alpha.coerceIn(0.45f, 0.95f)
        }
        fun newFrameLayerParams() = FrameLayout.LayoutParams(initialWidth, initialHeight).apply {
            leftMargin = initialX
            topMargin = frameTop
        }
        root.addView(contentSurface, newFrameLayerParams())
        root.addView(controlSurface, newFrameLayerParams())

        // The full-screen transparent window never changes size during a gesture.
        // Only the child surface is translated/scaled; its labels are not remeasured per frame.
        val rootParams = WindowManager.LayoutParams(
            screenWidth,
            screenHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = 0
            y = 0
            // Keep child margins and screen coordinates on the same full-display origin.
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            // Use the device-reported Android obscuring-touch limit, with a safety margin.
            // This full-screen NOT_TOUCHABLE window must stay below that limit or touches
            // to the underlying app can be blocked across the entire display.
            this.alpha = min(frameParams.alpha, safeOverlayPassThroughAlpha())
        }

        // The visible tile is 64dp, but its actual triangle occupies only 42%.
        // Keep each input window limited to that triangle's bounding square.
        val gripSize = ceil(
            (GRIP_VISUAL_SIZE_DP * GRIP_TRIANGLE_FRACTION + FRAME_BORDER_INSET_DP) * density
        ).toInt().coerceAtLeast(1)
        val gripInset = 0
        val moveHandle = CornerGripView(this, topLeft = true)
        val headerParams = WindowManager.LayoutParams(
            gripSize, gripSize,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = initialX + gripInset
            y = frameTop + gripInset
            // Touch-window x/y must use the same full-display origin as raw touch coordinates.
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            // Input-only window tightly aligned to its matching visible corner triangle.
            this.alpha = 0.92f
        }

        val resize = CornerGripView(this, topLeft = false)
        val resizeParams = WindowManager.LayoutParams(
            gripSize, gripSize,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = initialX + initialWidth - gripSize - gripInset
            y = frameTop + initialHeight - gripSize - gripInset
            // Touch-window x/y must use the same full-display origin as raw touch coordinates.
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            // Input-only window tightly aligned to its matching visible corner triangle.
            this.alpha = 0.92f
        }

        moveHandleParams = headerParams
        resizeHandleParams = resizeParams
        installMoveDrag(
            moveHandle, controlSurface, contentSurface, frameParams,
            moveHandle, headerParams, resize, resizeParams
        )
        installResizeDrag(
            resize, controlSurface, contentSurface, frameParams,
            moveHandle, headerParams, resizeParams
        )
        overlay = root
        headerOverlay = moveHandle
        resizeOverlay = resize
        frame = TranslationFrame(
            root, output, frameParams, contentSurface, controlSurface, rootParams
        )

        try {
            wm.addView(root, rootParams)
            wm.addView(moveHandle, headerParams)
            wm.addView(resize, resizeParams)
            root.post {
                root.requestApplyInsets()
                root.rootWindowInsets?.let { updatePortraitTopLimit(it) }
            }
            controlSurface.postOnAnimation {
                syncGripWindowsToSurface(
                    controlSurface,
                    frameParams.width,
                    frameParams.height,
                    moveHandle,
                    headerParams,
                    resize,
                    resizeParams
                )
            }
            updateHeaderStatus("识别系统已启动；圆角三角玻璃手柄可移动和缩放")
        } catch (error: Exception) {
            Log.e("ScreenTranslator", "Unable to add overlay windows", error)
            try { wm.removeView(root) } catch (_: Exception) { }
            try { wm.removeView(moveHandle) } catch (_: Exception) { }
            try { wm.removeView(resize) } catch (_: Exception) { }
            frameComposeOwner?.destroy()
            frameComposeOwner = null
            glasmioGripOverlay = null
            stopSelf()
        }
    }

    // Keep status in the Android foreground notification; the overlay itself stays clean.
    private fun updateHeaderStatus(message: String) {
        val update = Runnable {
            val builder = if (Build.VERSION.SDK_INT >= 26) {
                Notification.Builder(this, CHANNEL)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(this)
            }
            val notification = builder
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("屏幕翻译器正在运行")
                .setContentText(message.take(90))
                .setCategory(Notification.CATEGORY_SERVICE)
                .setContentIntent(createOpenAppPendingIntent())
                .setOnlyAlertOnce(true)
                .setOngoing(true)
                .build()
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) update.run() else mainHandler.post(update)
    }

    private fun animateSlimePress(
        view: View,
        pressed: Boolean,
        touchX: Float = 0.5f,
        touchY: Float = 0.5f
    ) {
        val topLeft = when (view) {
            headerOverlay -> true
            resizeOverlay -> false
            else -> return
        }
        glasmioGripOverlay?.setGripPressed(topLeft, pressed, touchX, touchY)
    }

    /**
     * Android 12+ blocks touches that pass through an obscuring TYPE_APPLICATION_OVERLAY
     * when its opacity exceeds the device's configured limit. Query that limit instead of
     * assuming every Android build uses the default 0.8 value.
     */
    private fun safeOverlayPassThroughAlpha(): Float {
        val maximumOpacity = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                (getSystemService(Context.INPUT_SERVICE) as? InputManager)
                    ?.getMaximumObscuringOpacityForTouch() ?: 0.8f
            } catch (error: Exception) {
                Log.w("ScreenTranslator", "Unable to read touch obscuring opacity limit", error)
                0.7f
            }
        } else {
            0.8f
        }
        return (maximumOpacity - 0.04f).coerceIn(0f, 0.76f)
    }

    private fun updateGripWindowPositions(
        surface: View,
        frameWidth: Int,
        frameHeight: Int,
        moveHandle: View,
        moveParams: WindowManager.LayoutParams,
        resizeHandle: View,
        resizeParams: WindowManager.LayoutParams
    ) {
        if (surface.width <= 0 || surface.height <= 0 || frameWidth <= 0 || frameHeight <= 0) return

        // Always use the frame's absolute display coordinates. LayoutParams.x/y and
        // raw touch coordinates are not interchangeable with a child's local margins.
        val location = IntArray(2)
        surface.getLocationOnScreen(location)
        moveParams.x = location[0]
        moveParams.y = location[1]
        resizeParams.x = location[0] + frameWidth - resizeParams.width
        resizeParams.y = location[1] + frameHeight - resizeParams.height

        try {
            // Update actual touchable windows, not just View translations.
            wm.updateViewLayout(moveHandle, moveParams)
            wm.updateViewLayout(resizeHandle, resizeParams)
        } catch (error: Exception) {
            Log.w("ScreenTranslator", "Unable to track corner control windows", error)
        }
    }

    private fun syncGripWindowsToSurface(
        surface: View,
        frameWidth: Int,
        frameHeight: Int,
        moveHandle: View,
        moveParams: WindowManager.LayoutParams,
        resizeHandle: View,
        resizeParams: WindowManager.LayoutParams
    ) {
        if (surface.width <= 0 || surface.height <= 0 || frameWidth <= 0 || frameHeight <= 0) return
        updateGripWindowPositions(
            surface, frameWidth, frameHeight,
            moveHandle, moveParams, resizeHandle, resizeParams
        )
    }

    /**
     * Wait until a newly committed base layout has completed before aligning the
     * independent corner hit windows. Gesture commits do not use this path: their
     * persistent visual transforms are already final and are synced immediately.
     */
    private fun syncGripWindowsAfterNextLayout(
        surface: View,
        frameWidth: Int,
        frameHeight: Int,
        moveHandle: View,
        moveParams: WindowManager.LayoutParams,
        resizeHandle: View,
        resizeParams: WindowManager.LayoutParams,
        beforeTouchSync: () -> Unit
    ) {
        // A pending layout callback must never relocate the independent hit windows
        // in the middle of a drag. Let the gesture finish first, then sync once.
        fun syncWhenGestureIsIdle() {
            if (!surface.isAttachedToWindow) return
            if (glassInteractionActive) {
                surface.postOnAnimation { syncWhenGestureIsIdle() }
                return
            }
            beforeTouchSync()
            syncGripWindowsToSurface(
                surface, frameWidth, frameHeight,
                moveHandle, moveParams, resizeHandle, resizeParams
            )
        }

        val observer = surface.viewTreeObserver
        if (!observer.isAlive) {
            surface.post { syncWhenGestureIsIdle() }
            return
        }
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val currentObserver = surface.viewTreeObserver
                if (currentObserver.isAlive) currentObserver.removeOnPreDrawListener(this)
                syncWhenGestureIsIdle()
                return true
            }
        }
        observer.addOnPreDrawListener(listener)
    }

    private fun armFrameCompareWatchdog(generation: Long) {
        frameCompareWatchdog?.let { mainHandler.removeCallbacks(it) }
        val watchdog = Runnable {
            if (generation != frameCompareGeneration || !capturePending) return@Runnable
            frameCompareGeneration += 1L
            frameCompareWatchdog = null
            capturePending = false
            lastVisibleFrameHash = Long.MIN_VALUE
            lastPixelHash = Long.MIN_VALUE
            lastCaptureAtNanos = 0L
            scheduleCaptureRetry("切屏画面检测等待超时")
            Log.w("ScreenTranslator", "Frame comparison watchdog reopened the capture loop")
        }
        frameCompareWatchdog = watchdog
        mainHandler.postDelayed(watchdog, FRAME_COMPARE_WATCHDOG_MS)
    }

    private fun releaseFrameComparePending(generation: Long) {
        if (generation != frameCompareGeneration) return
        frameCompareWatchdog?.let { mainHandler.removeCallbacks(it) }
        frameCompareWatchdog = null
        capturePending = false
    }

    /** Retry failed online translations while the screen content remains unchanged. */
    private fun scheduleTranslationRetry(reason: String) {
        if (paused.get() || projection == null) return
        // Keep retrying a static untranslated frame after transient network/API failures.
        // Back off progressively, then retry at a bounded 30-second interval.
        val delays = longArrayOf(2_000L, 4_000L, 8_000L, 15_000L, 30_000L)
        val delayMs = delays[translationRetryAttempt.coerceAtMost(delays.lastIndex)]
        translationRetryAttempt += 1
        translationRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        val retry = Runnable {
            translationRetryRunnable = null
            if (!paused.get() && projection != null) {
                // Re-open both change-detection gates so unchanged screen content reaches OCR
                // and the online translation pipeline again without user interaction.
                lastVisibleFrameHash = Long.MIN_VALUE
                lastPixelHash = Long.MIN_VALUE
                lastCaptureAtNanos = 0L
            }
        }
        translationRetryRunnable = retry
        mainHandler.postDelayed(retry, delayMs)
        updateHeaderStatus("$reason；${delayMs / 1000L} 秒后自动重试")
    }

    /** Re-open frame and crop hash gates after a transient capture failure. */
    private fun scheduleCaptureRetry(reason: String, delayMs: Long = 900L) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { scheduleCaptureRetry(reason, delayMs) }
            return
        }
        if (paused.get() || projection == null) return
        captureRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        val retry = Runnable {
            captureRetryRunnable = null
            if (!paused.get() && projection != null) {
                lastVisibleFrameHash = Long.MIN_VALUE
                lastPixelHash = Long.MIN_VALUE
                lastCaptureAtNanos = 0L
                Log.i("ScreenTranslator", "Capture retry gates reopened after: $reason")
            }
        }
        captureRetryRunnable = retry
        mainHandler.postDelayed(retry, delayMs.coerceAtLeast(300L))
        updateHeaderStatus("$reason；稍后自动重试")
    }

    private fun armCleanCaptureReadiness(output: FrameLayout) {
        removeCleanCapturePreDrawListener()
        val observer = output.viewTreeObserver
        if (!observer.isAlive) {
            output.postOnAnimation {
                if (cleanCapturePending && cleanCaptureOutput === output) cleanCaptureReady = true
            }
            return
        }

        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (observer.isAlive) observer.removeOnPreDrawListener(this)
                if (cleanCapturePreDrawListener === this) {
                    cleanCapturePreDrawObserver = null
                    cleanCapturePreDrawListener = null
                }
                if (cleanCapturePending && cleanCaptureOutput === output) {
                    cleanCaptureReady = true
                }
                return true
            }
        }
        cleanCapturePreDrawObserver = observer
        cleanCapturePreDrawListener = listener
        observer.addOnPreDrawListener(listener)
    }

    private fun removeCleanCapturePreDrawListener() {
        val observer = cleanCapturePreDrawObserver
        val listener = cleanCapturePreDrawListener
        if (observer?.isAlive == true && listener != null) {
            observer.removeOnPreDrawListener(listener)
        }
        cleanCapturePreDrawObserver = null
        cleanCapturePreDrawListener = null
    }

    private fun cancelPendingCleanCapture() {
        pendingCleanCaptureRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingCleanCaptureRunnable = null
        cleanCaptureWatchdog?.let { mainHandler.removeCallbacks(it) }
        cleanCaptureWatchdog = null
        removeCleanCapturePreDrawListener()
        cleanCaptureOutput?.let { output ->
            output.visibility = cleanCapturePreviousVisibility
            output.invalidate()
        }
        cleanCaptureOutput = null
        cleanCapturePending = false
        cleanCaptureReady = false
    }

    private fun clearTranslationRetry() {
        translationRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        translationRetryRunnable = null
        translationRetryAttempt = 0
    }

    /**
     * Pause frame/OCR work for the duration of a move or resize gesture.
     * Keep the last valid translation visible until the gesture is finished.
     */
    private fun beginGeometryAdjustment() {
        // A previous layout-finish callback must not resume OCR during a new gesture.
        geometryFinishRunnable?.let { mainHandler.removeCallbacks(it) }
        geometryFinishRunnable = null
        if (geometryAdjusting) return
        geometryAdjusting = true

        clearTranslationRetry()
        translationGeneration.incrementAndGet()
        activeTranslationJob?.cancel()
        activeTranslationJob = null
        activeTranslationSignature = null
        lastRecognizedSignature = null

        // Invalidate any OCR crop or recognizer callback already in flight.
        processingGeneration.incrementAndGet()
        processingWatchdog?.let { mainHandler.removeCallbacks(it) }
        processingWatchdog = null
        processing.set(false)

        pendingCaptureRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingCaptureRunnable = null
        cancelPendingCleanCapture()
        captureRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        captureRetryRunnable = null
        emptyCandidateRecheck?.let { mainHandler.removeCallbacks(it) }
        emptyCandidateRecheck = null

        frameCompareWatchdog?.let { mainHandler.removeCallbacks(it) }
        frameCompareWatchdog = null
        frameCompareGeneration += 1L
        capturePending = false
        lastVisibleFrameHash = Long.MIN_VALUE
        lastPixelHash = Long.MIN_VALUE
        lastCaptureAtNanos = 0L
        // Keep the last completed translation visible; only the frame follows the finger.
    }

    /** Resume detection once, after the final window geometry has been applied. */
    private fun finishGeometryAdjustment() {
        if (!geometryAdjusting) return
        if (glassInteractionActive) {
            // A delayed display/inset callback must not reopen frame processing mid-gesture.
            geometryFinishRunnable?.let { mainHandler.removeCallbacks(it) }
            geometryFinishRunnable = null
            return
        }

        val pendingUpdate = pendingOverlayGeometryUpdate
        pendingOverlayGeometryUpdate = null
        if (pendingUpdate != null) {
            updateOverlayForScreenGeometry(
                orientationChanged = pendingUpdate.first,
                requestInsets = pendingUpdate.second
            )
        }

        geometryAdjusting = false
        lastVisibleFrameHash = Long.MIN_VALUE
        lastPixelHash = Long.MIN_VALUE
        lastCaptureAtNanos = 0L
        Log.i("ScreenTranslator", "Geometry adjustment finished; fresh frame comparison enabled")
    }

    /**
     * Apply geometry to one layer. Border/control is the source of truth; translation
     * content receives the same geometry passively and never handles gestures.
     */
    /**
     * Apply a new base layout after display geometry changes. Gesture motion does not
     * call this method; it keeps its visual transform so there is no preview-to-layout
     * handoff when the finger is released.
     */
    /**
     * Apply committed base geometry. During resize release the scale preview may be
     * preserved until the new bounds are measured, then cleared in the pre-draw callback.
     */
    private fun applyFrameLayerGeometry(
        layer: View,
        width: Int,
        height: Int,
        x: Int,
        y: Int,
        preservePreviewScale: Boolean = false
    ) {
        val layout = layer.layoutParams as? FrameLayout.LayoutParams ?: return
        layout.width = width
        layout.height = height
        layout.leftMargin = x
        layout.topMargin = y
        // Commit a moved frame to the new base origin. Keep only the resize preview
        // scale until the next pre-draw, so labels return to their original dp size.
        layer.translationX = 0f
        layer.translationY = 0f
        if (!preservePreviewScale) {
            layer.scaleX = 1f
            layer.scaleY = 1f
        }
        layer.pivotX = 0f
        layer.pivotY = 0f
        layer.layoutParams = layout
    }

    /**
     * Move both sibling layers with translation only. This keeps the translated text,
     * white backing and corner controls at their original size while following the finger.
     */
    private fun applyMovePreviewGeometry(
        controlSurface: View,
        contentSurface: View,
        x: Int,
        y: Int
    ) {
        fun applyToLayer(layer: View) {
            val base = layer.layoutParams as? FrameLayout.LayoutParams ?: return
            layer.translationX = (x - base.leftMargin).toFloat()
            layer.translationY = (y - base.topMargin).toFloat()
        }

        applyToLayer(controlSurface)
        applyToLayer(contentSurface)
    }

    /** Resize preview only; its scale is cleared after the new base layout is ready. */
    private fun applyResizePreviewScale(
        controlSurface: View,
        contentSurface: View,
        width: Int,
        height: Int
    ) {
        fun applyToLayer(layer: View) {
            val base = layer.layoutParams as? FrameLayout.LayoutParams ?: return
            layer.pivotX = 0f
            layer.pivotY = 0f
            layer.scaleX = width.toFloat() / base.width.coerceAtLeast(1)
            layer.scaleY = height.toFloat() / base.height.coerceAtLeast(1)
        }

        applyToLayer(controlSurface)
        applyToLayer(contentSurface)
    }

    private fun installMoveDrag(
        handle: CornerGripView,
        controlSurface: View,
        contentSurface: View,
        frameParams: WindowManager.LayoutParams,
        moveHandle: View,
        moveParams: WindowManager.LayoutParams,
        resizeHandle: View,
        resizeParams: WindowManager.LayoutParams
    ) {
        var downX = 0f
        var downY = 0f
        var startFrameX = 0
        var startFrameY = 0
        var dragging = false
        var appliedDx = 0
        var appliedDy = 0
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        handle.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN &&
                !handle.containsGripTouch(event.x, event.y)
            ) return@setOnTouchListener false

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startFrameX = frameParams.x
                    startFrameY = frameParams.y
                    dragging = false
                    appliedDx = 0
                    appliedDy = 0
                    glassInteractionActive = true
                    beginGeometryAdjustment()
                    val visualTouch = handle.visualTouchPosition(event.x, event.y)
                    animateSlimePress(handle, true, visualTouch.first, visualTouch.second)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                    }
                    if (dragging) {
                        val bounds = frameMovementBounds()
                        val maxX = (bounds.right - frameParams.width).coerceAtLeast(bounds.left)
                        val maxY = (bounds.bottom - frameParams.height).coerceAtLeast(bounds.top)
                        val nextX = (startFrameX + dx).coerceIn(bounds.left, maxX)
                        val nextY = (startFrameY + dy).coerceIn(bounds.top, maxY)
                        appliedDx = nextX - startFrameX
                        appliedDy = nextY - startFrameY
                        // Transform only: do not request a new layout on every touch event.
                        applyMovePreviewGeometry(
                            controlSurface,
                            contentSurface,
                            startFrameX + appliedDx,
                            startFrameY + appliedDy
                        )
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (!dragging &&
                        event.actionMasked == MotionEvent.ACTION_UP &&
                        (abs(dx) > touchSlop || abs(dy) > touchSlop)
                    ) {
                        // Preserve a quick drag even if Android delivered no intermediate MOVE.
                        dragging = true
                    }
                    if (dragging && event.actionMasked == MotionEvent.ACTION_UP) {
                        val bounds = frameMovementBounds()
                        val maxX = (bounds.right - frameParams.width).coerceAtLeast(bounds.left)
                        val maxY = (bounds.bottom - frameParams.height).coerceAtLeast(bounds.top)
                        appliedDx = (startFrameX + dx).coerceIn(bounds.left, maxX) - startFrameX
                        appliedDy = (startFrameY + dy).coerceIn(bounds.top, maxY) - startFrameY
                        applyMovePreviewGeometry(
                            controlSurface,
                            contentSurface,
                            startFrameX + appliedDx,
                            startFrameY + appliedDy
                        )
                    }

                    val wasDragging = dragging
                    dragging = false
                    animateSlimePress(handle, false)
                    glassInteractionActive = false
                    if (wasDragging) {
                        val bounds = frameMovementBounds()
                        val maxX = (bounds.right - frameParams.width).coerceAtLeast(bounds.left)
                        val maxY = (bounds.bottom - frameParams.height).coerceAtLeast(bounds.top)
                        frameParams.x = (startFrameX + appliedDx).coerceIn(bounds.left, maxX)
                        frameParams.y = (startFrameY + appliedDy).coerceIn(bounds.top, maxY)

                        // Keep the exact displayed transform and move both touch windows
                        // to the displayed corners before accepting the next tap.
                        syncGripWindowsToSurface(
                            controlSurface, frameParams.width, frameParams.height,
                            moveHandle, moveParams, resizeHandle, resizeParams
                        )
                    }
                    finishGeometryAdjustment()
                    true
                }
                else -> true
            }
        }
    }

    private fun installResizeDrag(
        handle: CornerGripView,
        controlSurface: View,
        contentSurface: View,
        frameParams: WindowManager.LayoutParams,
        moveHandle: View,
        moveParams: WindowManager.LayoutParams,
        resizeParams: WindowManager.LayoutParams
    ) {
        var downX = 0f
        var downY = 0f
        var startW = 0
        var startH = 0
        var previewW = 0
        var previewH = 0
        var dragging = false
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        handle.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN &&
                !handle.containsGripTouch(event.x, event.y)
            ) return@setOnTouchListener false

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startW = frameParams.width
                    startH = frameParams.height
                    previewW = startW
                    previewH = startH
                    dragging = false
                    // Existing transforms represent the committed visible geometry.
                    controlSurface.pivotX = 0f
                    controlSurface.pivotY = 0f
                    contentSurface.pivotX = 0f
                    contentSurface.pivotY = 0f
                    glassInteractionActive = true
                    beginGeometryAdjustment()
                    val visualTouch = handle.visualTouchPosition(event.x, event.y)
                    animateSlimePress(handle, true, visualTouch.first, visualTouch.second)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                    }
                    if (dragging) {
                        val bounds = frameMovementBounds()
                        val availableWidth = (bounds.right - frameParams.x).coerceAtLeast(1)
                        val minWidth = dp(190).coerceAtMost(availableWidth)
                        previewW = (startW + dx).coerceIn(minWidth, availableWidth)
                        val availableHeight = (bounds.bottom - frameParams.y).coerceAtLeast(1)
                        val minHeight = dp(150).coerceAtMost(availableHeight)
                        previewH = (startH + dy).coerceIn(minHeight, availableHeight)
                        applyResizePreviewScale(
                            controlSurface, contentSurface, previewW, previewH
                        )
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (!dragging &&
                        event.actionMasked == MotionEvent.ACTION_UP &&
                        (abs(dx) > touchSlop || abs(dy) > touchSlop)
                    ) {
                        // Preserve a quick resize even if Android delivered no intermediate MOVE.
                        dragging = true
                    }
                    if (dragging && event.actionMasked == MotionEvent.ACTION_UP) {
                        val bounds = frameMovementBounds()
                        val availableWidth = (bounds.right - frameParams.x).coerceAtLeast(1)
                        val minWidth = dp(190).coerceAtMost(availableWidth)
                        previewW = (startW + dx).coerceIn(minWidth, availableWidth)
                        val availableHeight = (bounds.bottom - frameParams.y).coerceAtLeast(1)
                        val minHeight = dp(150).coerceAtMost(availableHeight)
                        previewH = (startH + dy).coerceIn(minHeight, availableHeight)
                        applyResizePreviewScale(
                            controlSurface, contentSurface, previewW, previewH
                        )
                    }

                    val wasDragging = dragging
                    dragging = false
                    animateSlimePress(handle, false)
                    glassInteractionActive = false
                    if (wasDragging) {
                        frameParams.width = previewW
                        frameParams.height = previewH

                        // Commit the new base dimensions while keeping the visual scale
                        // until pre-draw. Clearing scale and syncing hit windows in that
                        // same traversal prevents a one-frame jump after release.
                        applyFrameLayerGeometry(
                            controlSurface,
                            frameParams.width,
                            frameParams.height,
                            frameParams.x,
                            frameParams.y,
                            preservePreviewScale = true
                        )
                        applyFrameLayerGeometry(
                            contentSurface,
                            frameParams.width,
                            frameParams.height,
                            frameParams.x,
                            frameParams.y,
                            preservePreviewScale = true
                        )
                        syncGripWindowsAfterNextLayout(
                            controlSurface,
                            frameParams.width,
                            frameParams.height,
                            moveHandle,
                            moveParams,
                            handle,
                            resizeParams
                        ) {
                            controlSurface.scaleX = 1f
                            controlSurface.scaleY = 1f
                            contentSurface.scaleX = 1f
                            contentSurface.scaleY = 1f
                            finishGeometryAdjustment()
                        }
                    } else {
                        finishGeometryAdjustment()
                    }
                    true
                }
                else -> true
            }
        }
    }

    private fun processImage(image: Image, region: CaptureRegion) {
        val snapshot = region.orientationSnapshot
        if (!isOrientationSnapshotCurrent(snapshot)) {
            image.close()
            Log.i(
                "ScreenTranslator",
                "Discarding stale capture generation=${snapshot?.geometryGeneration} " +
                    "current=${screenGeometryGeneration}"
            )
            releaseRejectedCaptureFrame("屏幕方向刚刚变化，正在重新获取画面")
            return
        }
        if (!isCaptureBufferReady(snapshot, image.width, image.height)) {
            val bufferWidth = image.width
            val bufferHeight = image.height
            image.close()
            Log.i(
                "ScreenTranslator",
                "Waiting for capture buffer to match ${snapshot?.orientation}: " +
                    "${bufferWidth}x${bufferHeight}, rotation=${snapshot?.displayRotation}"
            )
            releaseRejectedCaptureFrame("截图缓冲区尚未切换到当前方向")
            return
        }

        when (snapshot?.orientation) {
            ScreenOrientation.LANDSCAPE -> processLandscapeImage(image, region)
            ScreenOrientation.PORTRAIT -> processPortraitImage(image, region)
            null -> {
                image.close()
                scheduleCaptureRetry("无法确认当前屏幕方向")
            }
        }
    }

    private fun releaseRejectedCaptureFrame(reason: String) {
        frameCompareWatchdog?.let { mainHandler.removeCallbacks(it) }
        frameCompareWatchdog = null
        frameCompareGeneration += 1L
        capturePending = false
        lastVisibleFrameHash = Long.MIN_VALUE
        lastPixelHash = Long.MIN_VALUE
        lastCaptureAtNanos = 0L
        scheduleCaptureRetry(reason, 450L)
    }

    private fun processPortraitImage(image: Image, region: CaptureRegion) {
        processCapturedImage(image, region, landscapeFullFrame = false)
    }

    private fun processLandscapeImage(image: Image, region: CaptureRegion) {
        processCapturedImage(image, region, landscapeFullFrame = true)
    }

    private fun processCapturedImage(
        image: Image,
        region: CaptureRegion,
        landscapeFullFrame: Boolean
    ) {
        if (glassInteractionActive || geometryAdjusting) {
            image.close()
            return
        }
        if (paused.get() || !processing.compareAndSet(false, true)) {
            image.close()
            return
        }
        val generation = processingGeneration.incrementAndGet()
        val watchdog = Runnable {
            if (processingGeneration.compareAndSet(generation, generation + 1L)) {
                capturePending = false
                lastVisibleFrameHash = Long.MIN_VALUE
                lastPixelHash = Long.MIN_VALUE
                processing.set(false)
                updateHeaderStatus("本轮识别或翻译超时，已自动恢复扫描")
                Log.w("ScreenTranslator", "Processing watchdog recovered generation=" + generation)
            }
        }
        processingWatchdog = watchdog
        mainHandler.postDelayed(watchdog, PROCESSING_WATCHDOG_MS)
        scope.launch(Dispatchers.Default) {
            var crop: Bitmap? = null
            var fullScreenCapture: FullScreenOcrCapture? = null
            var processedRegion = region
            try {
                fullScreenCapture = try {
                    imageToFullScreenOcrCapture(image, region)
                } catch (error: Exception) {
                    Log.w("ScreenTranslator", "Unable to snapshot full screen for layout OCR; cropped OCR will continue", error)
                    null
                }
                if (landscapeFullFrame) {
                    val captured = imageToLandscapeCapture(image, region)
                    crop = captured.first
                    processedRegion = captured.second
                } else {
                    crop = imageToCropBitmap(image, region)
                }
            } catch (error: Exception) {
                Log.e(
                    "ScreenTranslator",
                    "Screen image conversion failed: landscapeFullFrame=$landscapeFullFrame " +
                        "region=$region image=${image.width}x${image.height}",
                    error
                )
                updateHeaderStatus("截图区域异常，正在重试")
            } finally {
                try { image.close() } catch (_: Exception) { }
            }
            val cropped = crop
            if (cropped != null && !isOrientationSnapshotCurrent(processedRegion.orientationSnapshot)) {
                Log.i(
                    "ScreenTranslator",
                    "Discarding converted frame from stale orientation generation=" +
                        "${processedRegion.orientationSnapshot?.geometryGeneration}"
                )
                cropped.recycle()
                recycleFullScreenCapture(fullScreenCapture)
                finishProcessing(cropped, generation)
                scheduleCaptureRetry("处理期间屏幕方向发生变化", 450L)
                return@launch
            }
            if (cropped == null || cropped.width < 80 || cropped.height < 60) {
                val dimensions = cropped?.let { "${it.width}x${it.height}" } ?: "null"
                Log.w("ScreenTranslator", "Captured image is unusable: $dimensions")
                cropped?.recycle()
                recycleFullScreenCapture(fullScreenCapture)
                finishProcessing(cropped, generation)
                scheduleCaptureRetry("截图区域无效，请检查自由框位置或大小")
                return@launch
            }
            Log.i(
                "ScreenTranslator",
                "Captured ${if (landscapeFullFrame) "landscape frame crop" else "portrait crop"} " +
                    "bitmap=${cropped.width}x${cropped.height} region=$processedRegion"
            )
            val pixelHash = if (landscapeFullFrame) {
                quickLandscapeFrameHash(cropped)
            } else {
                quickFrameHash(cropped)
            }
            if (pixelHash == lastPixelHash) {
                recycleFullScreenCapture(fullScreenCapture)
                finishProcessing(cropped, generation)
                return@launch
            }
            lastPixelHash = pixelHash
            updateHeaderStatus(
                if (landscapeFullFrame) "横屏框内截图已获取，正在识别文字" else "正在识别文字"
            )
            withContext(Dispatchers.Main.immediate) {
                if (processingGeneration.get() == generation) {
                    recognizeCrop(cropped, fullScreenCapture, generation, processedRegion)
                } else {
                    recycleFullScreenCapture(fullScreenCapture)
                    finishProcessing(cropped, generation)
                }
            }
        }
    }

    /** Fast, allocation-light sampling directly from the RGBA ImageReader frame. */
    private fun quickFrameHash(image: Image, region: CaptureRegion): Long {
        val plane = image.planes.firstOrNull() ?: return Long.MIN_VALUE
        val buffer = plane.buffer.duplicate()
        val pixelStride = plane.pixelStride.coerceAtLeast(1)
        val rowStride = plane.rowStride
        val base = buffer.position()
        val left = region.left.coerceIn(0, image.width - 1)
        val top = region.top.coerceIn(0, image.height - 1)
        val sampleWidth = region.width.coerceIn(1, image.width - left)
        val sampleHeight = region.height.coerceIn(1, image.height - top)
        val columns = 44
        val rows = 32
        var hash = 1125899906842597L
        for (row in 0 until rows) {
            val y = (top + ((row + 0.5f) * sampleHeight / rows))
                .toInt().coerceIn(top, top + sampleHeight - 1)
            for (column in 0 until columns) {
                val x = (left + ((column + 0.5f) * sampleWidth / columns))
                    .toInt().coerceIn(left, left + sampleWidth - 1)
                val offset = base + y * rowStride + x * pixelStride
                if (offset < 0 || offset + 2 >= buffer.limit()) continue
                val c1 = buffer.get(offset).toInt() and 0xFF
                val c2 = buffer.get(offset + 1).toInt() and 0xFF
                val c3 = buffer.get(offset + 2).toInt() and 0xFF
                val sample = ((c1 shr 3) shl 10) or ((c2 shr 3) shl 5) or (c3 shr 3)
                hash = hash * 31L + sample
            }
        }
        return hash
    }

    private fun quickLandscapeFrameHash(bitmap: Bitmap): Long {
        val columns = min(72, bitmap.width).coerceAtLeast(1)
        val rows = min(48, bitmap.height).coerceAtLeast(1)
        var hash = 1125899906842597L
        for (row in 0 until rows) {
            val y = ((row + 0.5) * bitmap.height / rows).toInt().coerceIn(0, bitmap.height - 1)
            for (column in 0 until columns) {
                val x = ((column + 0.5) * bitmap.width / columns).toInt().coerceIn(0, bitmap.width - 1)
                val pixel = bitmap.getPixel(x, y)
                val sample = ((Color.red(pixel) shr 3) shl 10) or
                    ((Color.green(pixel) shr 3) shl 5) or
                    (Color.blue(pixel) shr 3)
                hash = hash * 31L + sample
            }
        }
        return hash
    }

    /** Dense sampled hash shared by both orientations: unchanged pages skip OCR. */
    private fun quickFrameHash(bitmap: Bitmap): Long = quickLandscapeFrameHash(bitmap)


    private fun recognizeCrop(
        crop: Bitmap,
        fullScreenCapture: FullScreenOcrCapture?,
        generation: Long,
        captureRegion: CaptureRegion
    ) {
        if (processingGeneration.get() != generation) {
            recycleFullScreenCapture(fullScreenCapture)
            finishProcessing(crop, generation)
            return
        }
        // Crop OCR remains the source of translatable text. The full-screen recognizer
        // runs only after this text signature changes, and contributes layout hints only.
        val recognizer = if (selectedJapaneseSource) japaneseRecognizer else latinRecognizer
        if (recognizer == null) {
            recycleFullScreenCapture(fullScreenCapture)
            updateHeaderStatus("OCR 引擎未初始化")
            lastVisibleFrameHash = Long.MIN_VALUE
            lastPixelHash = Long.MIN_VALUE
            finishProcessing(crop, generation)
            return
        }
        val input = try {
            InputImage.fromBitmap(crop, 0)
        } catch (error: Exception) {
            recycleFullScreenCapture(fullScreenCapture)
            Log.e("ScreenTranslator", "Cannot create ML Kit input image", error)
            updateHeaderStatus("图像转换失败")
            lastVisibleFrameHash = Long.MIN_VALUE
            lastPixelHash = Long.MIN_VALUE
            finishProcessing(crop, generation)
            return
        }
        val task = try {
            recognizer.process(input)
        } catch (error: Exception) {
            Log.e("ScreenTranslator", "Selected OCR could not start", error)
            null
        }
        if (task == null) {
            recycleFullScreenCapture(fullScreenCapture)
            updateHeaderStatus("OCR 模型无法启动")
            lastVisibleFrameHash = Long.MIN_VALUE
            lastPixelHash = Long.MIN_VALUE
            finishProcessing(crop, generation)
            return
        }
        task.addOnCompleteListener { completed ->
            if (processingGeneration.get() != generation) {
                recycleFullScreenCapture(fullScreenCapture)
                finishProcessing(crop, generation)
                return@addOnCompleteListener
            }
            if (!completed.isSuccessful) {
                recycleFullScreenCapture(fullScreenCapture)
                Log.w("ScreenTranslator", "Selected OCR recognizer failed", completed.exception)
                updateHeaderStatus(if (selectedJapaneseSource) "日文识别失败，稍后重试" else "英文识别失败，稍后重试")
                lastVisibleFrameHash = Long.MIN_VALUE
                lastPixelHash = Long.MIN_VALUE
                finishProcessing(crop, generation)
                return@addOnCompleteListener
            }

            val result = completed.result
            val sourceSignature = TranslationTextUtils.recognitionContentSignature(
                listOf(result.text to selectedJapaneseSource)
            )
            Log.i(
                "ScreenTranslator",
                "Crop OCR completed; blocks=${result.textBlocks.size} " +
                    "lines=${result.textBlocks.sumOf { it.lines.size }} japanese=$selectedJapaneseSource"
            )

            if (sourceSignature.isBlank()) {
                recycleFullScreenCapture(fullScreenCapture)
                translateBlocks(
                    crop, listOf(result to selectedJapaneseSource),
                    latestFullScreenLayoutHints, generation, captureRegion
                )
                return@addOnCompleteListener
            }

            if (sourceSignature != lastCropOcrSourceSignature) {
                // Invalidate the previous page immediately, before the auxiliary full-screen
                // analysis starts, so an old network response cannot repaint stale text.
                lastCropOcrSourceSignature = sourceSignature
                clearTranslationRetry()
                translationGeneration.incrementAndGet()
                activeTranslationJob?.cancel()
                activeTranslationJob = null
                activeTranslationSignature = null
                // Keep already-rendered labels until crop segmentation can prune only
                // the source items that truly disappeared or changed.
                updateHeaderStatus("框内原文内容变化 · 正在核对对应译文")
            }

            if (sourceSignature == lastFullScreenAnalysisSourceSignature) {
                // Same source text at a new position: reuse the prior full-screen layout analysis.
                recycleFullScreenCapture(fullScreenCapture)
                translateBlocks(
                    crop, listOf(result to selectedJapaneseSource),
                    latestFullScreenLayoutHints, generation, captureRegion
                )
                return@addOnCompleteListener
            }

            if (fullScreenCapture == null) {
                // The full-screen snapshot was unavailable. Record this one attempt and fall
                // back to the existing crop segmentation until the source text changes again.
                lastFullScreenAnalysisSourceSignature = sourceSignature
                latestFullScreenLayoutHints = emptyList()
                translateBlocks(
                    crop, listOf(result to selectedJapaneseSource),
                    emptyList(), generation, captureRegion
                )
                return@addOnCompleteListener
            }

            updateHeaderStatus("原文内容变化 · 正在进行一次全屏段落结构分析")
            val fullScreenInput = try {
                InputImage.fromBitmap(
                    fullScreenCapture.bitmap,
                    fullScreenCapture.rotationDegrees
                )
            } catch (error: Exception) {
                recycleFullScreenCapture(fullScreenCapture)
                Log.w("ScreenTranslator", "Cannot create full-screen OCR input; using cropped OCR layout", error)
                lastFullScreenAnalysisSourceSignature = sourceSignature
                latestFullScreenLayoutHints = emptyList()
                translateBlocks(
                    crop, listOf(result to selectedJapaneseSource),
                    emptyList(), generation, captureRegion
                )
                return@addOnCompleteListener
            }
            val fullScreenTask = try {
                recognizer.process(fullScreenInput)
            } catch (error: Exception) {
                Log.w("ScreenTranslator", "Full-screen layout OCR could not start", error)
                null
            }

            if (fullScreenTask == null) {
                recycleFullScreenCapture(fullScreenCapture)
                lastFullScreenAnalysisSourceSignature = sourceSignature
                latestFullScreenLayoutHints = emptyList()
                translateBlocks(
                    crop, listOf(result to selectedJapaneseSource),
                    emptyList(), generation, captureRegion
                )
                return@addOnCompleteListener
            }

            fullScreenTask.addOnCompleteListener { fullScreenCompleted ->
                recycleFullScreenCapture(fullScreenCapture)
                if (processingGeneration.get() != generation) {
                    finishProcessing(crop, generation)
                    return@addOnCompleteListener
                }

                lastFullScreenAnalysisSourceSignature = sourceSignature
                latestFullScreenLayoutHints = if (fullScreenCompleted.isSuccessful) {
                    buildFullScreenLayoutHints(fullScreenCompleted.result)
                } else {
                    Log.w(
                        "ScreenTranslator",
                        "Full-screen structure OCR failed; using cropped OCR segmentation",
                        fullScreenCompleted.exception
                    )
                    emptyList()
                }
                Log.i(
                    "ScreenTranslator",
                    "Full-screen layout OCR completed; paragraphHints=${latestFullScreenLayoutHints.size}"
                )
                translateBlocks(
                    crop, listOf(result to selectedJapaneseSource),
                    latestFullScreenLayoutHints, generation, captureRegion
                )
            }
        }
    }

    private fun buildFullScreenLayoutHints(result: Text): List<FullScreenLayoutHint> =
        result.textBlocks.flatMap { block ->
            paragraphLineGroups(block.lines).mapNotNull { lines ->
                val text = lines.joinToString(
                    separator = if (selectedJapaneseSource) "" else " "
                ) { it.text.trim() }.trim()
                val lineTexts = lines.map { it.text.trim() }
                if (TranslationTextUtils.isParagraphLayout(
                        text, lines.size, selectedJapaneseSource, lineTexts
                    )
                ) {
                    FullScreenLayoutHint(text, lines.size, lineTexts)
                } else {
                    null
                }
            }
        }
    private fun landscapeFrameBoundsInBitmap(
        captureRegion: CaptureRegion,
        bitmapWidth: Int,
        bitmapHeight: Int
    ): Rect? {
        val snapshot = captureRegion.orientationSnapshot ?: return null
        if (snapshot.orientation != ScreenOrientation.LANDSCAPE ||
            bitmapWidth <= 0 || bitmapHeight <= 0
        ) return null
        val displayWidth = captureRegion.landscapeDisplayWidth.takeIf { it > 0 }
            ?: snapshot.displayWidth
        val displayHeight = captureRegion.landscapeDisplayHeight.takeIf { it > 0 }
            ?: snapshot.displayHeight
        val bufferWidth = captureRegion.landscapeBufferWidth.takeIf { it > 0 } ?: bitmapWidth
        val bufferHeight = captureRegion.landscapeBufferHeight.takeIf { it > 0 } ?: bitmapHeight
        if ((displayWidth > displayHeight) != (bufferWidth > bufferHeight)) {
            Log.e(
                "ScreenTranslator",
                "Landscape bitmap orientation mismatch after normalization: " +
                    "display=${displayWidth}x${displayHeight} buffer=${bufferWidth}x${bufferHeight}"
            )
            return null
        }
        val visibleWidth = captureRegion.landscapeOutputVisibleWidthOnScreen
            .takeIf { it > 0f } ?: return null
        val visibleHeight = captureRegion.landscapeOutputVisibleHeightOnScreen
            .takeIf { it > 0f } ?: return null
        val scaleX = bufferWidth.toDouble() / displayWidth.toDouble()
        val scaleY = bufferHeight.toDouble() / displayHeight.toDouble()
        val left = floor(
            captureRegion.landscapeOutputLeftOnScreen.toDouble() * scaleX
        ).toInt()
        val top = floor(
            captureRegion.landscapeOutputTopOnScreen.toDouble() * scaleY
        ).toInt()
        val right = ceil(
            (captureRegion.landscapeOutputLeftOnScreen.toDouble() + visibleWidth) * scaleX
        ).toInt()
        val bottom = ceil(
            (captureRegion.landscapeOutputTopOnScreen.toDouble() + visibleHeight) * scaleY
        ).toInt()
        val clippedLeft = left.coerceIn(0, bitmapWidth - 1)
        val clippedTop = top.coerceIn(0, bitmapHeight - 1)
        val clippedRight = right.coerceIn(clippedLeft + 1, bitmapWidth)
        val clippedBottom = bottom.coerceIn(clippedTop + 1, bitmapHeight)
        return Rect(clippedLeft, clippedTop, clippedRight, clippedBottom)
    }

    /** Fuse the two OCR recognizers by region and language instead of showing both copies. */
    /**
     * OCR stage ends as soon as text/positions are resolved. Translation runs under its
     * own generation/job and cannot block the next recognition cycle.
     */
    private fun translateBlocks(
        crop: Bitmap,
        results: List<Pair<Text, Boolean>>,
        fullScreenLayoutHints: List<FullScreenLayoutHint>,
        generation: Long,
        captureRegion: CaptureRegion
    ) {
        if (geometryAdjusting) {
            finishProcessing(crop, generation)
            return
        }
        if (processingGeneration.get() != generation) {
            finishProcessing(crop, generation)
            return
        }
        val rawCandidates = results.flatMap { (result, fromJapaneseRecognizer) ->
            result.textBlocks.flatMap blockLoop@{ block ->
                paragraphLineGroups(block.lines).flatMap paragraphLoop@{ paragraphLines ->
                    val paragraphText = paragraphLines.joinToString(
                        separator = if (selectedJapaneseSource) "" else " "
                    ) { it.text.trim() }.trim()
                    val paragraphBounds = unionLineBounds(paragraphLines)
                        ?: return@paragraphLoop emptyList()
                    val fullScreenConfirmedParagraph = fullScreenLayoutHints.any { hint ->
                        TranslationTextUtils.isParagraphLayout(
                            hint.text, hint.lineCount, selectedJapaneseSource, hint.lineTexts
                        ) && TranslationTextUtils.matchesParagraphContext(paragraphText, hint.text)
                    }
                    val keepAsParagraph = isLongParagraph(paragraphLines, selectedJapaneseSource)
                    val languageSpecificWrappedSentence = if (selectedJapaneseSource) {
                        isLikelyJapaneseWrappedSentence(paragraphLines)
                    } else {
                        isLikelyShortEnglishSentence(paragraphLines)
                    }
                    val wrappedShortSentence = isSingleWrappedSentence(
                        paragraphLines,
                        selectedJapaneseSource
                    ) || languageSpecificWrappedSentence
                    if (fullScreenConfirmedParagraph) {
                        // A full-screen multi-line paragraph remains one translation request;
                        // do not split it into sentence fragments or punctuation-sized requests.
                        listOf(
                            BlockItem(
                                bounds = Rect(paragraphBounds),
                                text = paragraphText,
                                lineCount = paragraphLines.size,
                                japaneseSource = selectedJapaneseSource,
                                fromJapaneseRecognizer = fromJapaneseRecognizer
                            )
                        )
                    } else if (keepAsParagraph || wrappedShortSentence) {
                        paragraphSentenceCandidates(
                            paragraphLines,
                            selectedJapaneseSource,
                            fromJapaneseRecognizer,
                            paragraphBounds,
                            paragraphText
                        )
                    } else {
                        paragraphLines.flatMap { line ->
                            if (selectedJapaneseSource) {
                                japaneseLineCandidates(line, fromJapaneseRecognizer)
                            } else {
                                englishLineCandidates(line, fromJapaneseRecognizer)
                            }
                        }
                    }
                }
            }
        }

        val uniqueCandidates = mutableListOf<BlockItem>()
        rawCandidates.sortedByDescending { candidateQuality(it) }.forEach { candidate ->
            val overlapIndex = uniqueCandidates.indexOfFirst { existing ->
                val overlap = overlapRatio(candidate.bounds, existing.bounds) > 0.30f
                val sameParagraph = candidate.paragraphGroupId != null &&
                    candidate.paragraphGroupId == existing.paragraphGroupId
                val duplicateSentenceFromSecondOcrPass =
                    sameParagraph && candidate.text == existing.text && overlap
                if (sameParagraph) duplicateSentenceFromSecondOcrPass else overlap
            }
            if (overlapIndex < 0) uniqueCandidates.add(candidate)
            else if (candidateQuality(candidate) > candidateQuality(uniqueCandidates[overlapIndex])) {
                uniqueCandidates[overlapIndex] = candidate
            }
        }
        val candidates = uniqueCandidates
            .sortedByDescending { candidateQuality(it) }
            .sortedWith(compareBy<BlockItem> { it.bounds.top }.thenBy { it.bounds.left })

        Log.i(
            "ScreenTranslator",
            "OCR candidates=${candidates.size} rawCandidates=${rawCandidates.size} " +
                "language=${if (selectedJapaneseSource) "ja" else "en"}"
        )
        if (candidates.isEmpty()) {
            emptyCandidateRounds++
            translationGeneration.incrementAndGet()
            activeTranslationJob?.cancel()
            activeTranslationJob = null
            activeTranslationSignature = null
            lastRecognizedSignature = null
            // A single missed OCR frame must not blank the translated page.
            if (emptyCandidateRounds >= 2) {
                emptyCandidateRecheck?.let { mainHandler.removeCallbacks(it) }
                emptyCandidateRecheck = null
                clearTranslationOverlay()
                lastTranslationContentSignature = null
                latestTranslationCandidates = emptyList()
                latestTranslationCaptureRegion = null
                lastCropOcrSourceSignature = null
                lastFullScreenAnalysisSourceSignature = null
                latestFullScreenLayoutHints = emptyList()
                updateHeaderStatus("连续两次未识别到原文，已清除旧译文")
                // A transient empty OCR result must not leave a static landscape screen blank.
                scheduleCaptureRetry(
                    if (screenWidth > screenHeight) {
                        "横屏连续未识别到文字，正在重新扫描"
                    } else {
                        "连续未识别到文字，正在重新扫描"
                    },
                    5_000L
                )
            } else {
                updateHeaderStatus(
                    if (screenWidth > screenHeight) {
                        "横屏截图已送入OCR，但翻译框内暂未发现文字，正在复核"
                    } else {
                        "本帧未稳定识别到文字，正在复核；暂时保留现有译文"
                    }
                )
                emptyCandidateRecheck?.let { mainHandler.removeCallbacks(it) }
                val recheck = Runnable {
                    emptyCandidateRecheck = null
                    if (paused.get() || glassInteractionActive || geometryAdjusting || processing.get()) return@Runnable
                    val activeFrame = frame ?: return@Runnable
                    val activeReader = reader ?: return@Runnable
                    val retryImage = try { activeReader.acquireLatestImage() } catch (error: Exception) {
                        Log.w("ScreenTranslator", "Unable to acquire OCR confirmation frame", error)
                        null
                    }
                    if (retryImage == null) {
                        scheduleCaptureRetry("OCR 复核截图获取失败")
                        return@Runnable
                    }
                    val retryRegion = captureRegionForView(
                        activeFrame.output,
                        retryImage.width,
                        retryImage.height
                    )
                    lastPixelHash = Long.MIN_VALUE
                    processImage(retryImage, retryRegion)
                }
                emptyCandidateRecheck = recheck
                mainHandler.postDelayed(recheck, 220L)
            }
            finishProcessing(crop, generation)
            return
        }
        emptyCandidateRounds = 0
        emptyCandidateRecheck?.let { mainHandler.removeCallbacks(it) }
        emptyCandidateRecheck = null

        // OCR coordinates are deliberately excluded: scrolling/repositioning updates labels,
        // while only a changed set of recognized words can invalidate translations.
        latestTranslationCandidates = candidates
        latestTranslationCaptureRegion = captureRegion
        val signature = TranslationTextUtils.recognitionContentSignature(
            candidates.map { it.text to it.japaneseSource }
        )
        val textChanged = signature != lastTranslationContentSignature
        if (textChanged) {
            clearTranslationRetry()
            lastTranslationContentSignature = signature
            lastRecognizedSignature = signature
            translationGeneration.incrementAndGet()
            activeTranslationJob?.cancel()
            activeTranslationJob = null
            activeTranslationSignature = null
            // Prune only labels for source items that disappeared or changed. Existing
            // labels for unchanged paragraphs stay attached and are reused below.
            pruneTranslationOverlayForCandidates(candidates)
            updateHeaderStatus("检测到原文内容变化 · 正在局部更新译文")
        }

        val requestId = translationGeneration.get()
        val cachedItems = candidates.mapNotNull { item ->
            val key = translationCacheKey(item)
            val value = translationCache[key]?.trim().orEmpty()
            if (value.isNotBlank() && !value.equals(item.text, ignoreCase = true)) {
                item.copy(translated = value)
            } else null
        }
        val cachedKeys = cachedItems.map { translationCacheKey(it) }.toSet()
        val missingItems = candidates
            .distinctBy { translationCacheKey(it) }
            .filter { translationCacheKey(it) !in cachedKeys }

        if (cachedItems.isNotEmpty()) {
            // Reposition cached translations from the current OCR boxes and remove old-position labels.
            renderTranslations(
                crop, cachedItems, captureRegion,
                pruneObsoleteLabels = true
            )
        }

        if (missingItems.isEmpty()) {
            updateHeaderStatus(if (textChanged) "已从本地译文缓存即时显示中文" else "文字未变 · 复用译文缓存")
            finishProcessing(crop, generation)
            return
        }

        if (activeTranslationSignature == signature && activeTranslationJob?.isActive == true) {
            finishProcessing(crop, generation)
            return
        }

        activeTranslationSignature = signature
        updateHeaderStatus("OCR 已完成 · 在线翻译并行处理中")
        activeTranslationJob = scope.launch {
            fun currentRenderTargets(): Pair<List<BlockItem>, CaptureRegion> {
                val current = latestTranslationCandidates
                val currentSignature = if (current.isEmpty()) "" else {
                    TranslationTextUtils.recognitionContentSignature(
                        current.map { it.text to it.japaneseSource }
                    )
                }
                return if (currentSignature == signature && latestTranslationCaptureRegion != null) {
                    current to latestTranslationCaptureRegion!!
                } else {
                    candidates to captureRegion
                }
            }
            val workChannel = Channel<BlockItem>(Channel.UNLIMITED)
            val resultsChannel = Channel<Pair<BlockItem, Result<String>>>(Channel.UNLIMITED)
            missingItems.forEach { workChannel.trySend(it) }
            workChannel.close()

            // A continuous pool replaces the old 32-item waves. A slow paragraph no
            // longer prevents workers from starting later paragraphs in the same frame.
            val workers = List(minOf(MAX_TRANSLATION_WORKERS, missingItems.size)) {
                launch {
                    for (item in workChannel) {
                        try {
                            val activeEngine = engine
                                ?: throw IllegalStateException("在线翻译引擎未初始化")
                            val translated = activeEngine.translate(item.text, item.japaneseSource).trim()
                            resultsChannel.send(item to Result.success(translated))
                        } catch (error: Exception) {
                            if (error is kotlinx.coroutines.CancellationException) throw error
                            resultsChannel.send(item to Result.failure(error))
                        }
                    }
                }
            }

            try {
                repeat(missingItems.size) {
                    val (item, result) = resultsChannel.receive()
                    if (requestId != translationGeneration.get()) {
                        workers.forEach { it.cancel() }
                        return@launch
                    }

                    val value = result.getOrNull().orEmpty()
                    if (value.isNotBlank() && !value.equals(item.text, ignoreCase = true)) {
                        val key = translationCacheKey(item)
                        translationCache[key] = value
                        if (translationCache.size > 600) {
                            translationCache.keys.firstOrNull()?.let { translationCache.remove(it) }
                        }

                        // Re-use one translation at every position containing the same
                        // language + normalized source text in the current frame.
                        val (renderCandidates, renderRegion) = currentRenderTargets()
                        val visible = renderCandidates.mapNotNull { candidate ->
                            val translated = translationCache[translationCacheKey(candidate)]
                                ?.trim().orEmpty()
                            if (translated.isNotBlank() &&
                                !translated.equals(candidate.text, ignoreCase = true)
                            ) candidate.copy(translated = translated) else null
                        }.sortedWith(compareBy<BlockItem> { it.bounds.top }.thenBy { it.bounds.left })

                        if (visible.isNotEmpty()) {
                            renderTranslations(crop, visible, renderRegion, pruneObsoleteLabels = true)
                        }
                        updateHeaderStatus(
                            "在线翻译处理中 · 已显示 ${visible.size}/${candidates.size} 段"
                        )
                    } else {
                        val reason = result.exceptionOrNull()?.message
                        Log.w("ScreenTranslator", "Online paragraph translation returned no text", result.exceptionOrNull())
                        updateHeaderStatus(
                            if (reason.isNullOrBlank()) "在线翻译处理中 · 有一段暂未返回"
                            else "在线请求失败：" + reason.take(54)
                        )
                    }
                }
                workers.joinAll()

                if (requestId != translationGeneration.get()) return@launch
                val (finalCandidates, finalRegion) = currentRenderTargets()
                val allTranslated = finalCandidates.mapNotNull { candidate ->
                    translationCache[translationCacheKey(candidate)]
                        ?.trim()
                        ?.takeIf { it.isNotBlank() && !it.equals(candidate.text, ignoreCase = true) }
                        ?.let { candidate.copy(translated = it) }
                }.sortedWith(compareBy<BlockItem> { it.bounds.top }.thenBy { it.bounds.left })
                val missingCount = (finalCandidates.size - allTranslated.size).coerceAtLeast(0)
                if (allTranslated.isNotEmpty()) {
                    renderTranslations(
                        crop, allTranslated, finalRegion,
                        pruneObsoleteLabels = true
                    )
                }

                if (missingCount == 0) {
                    clearTranslationRetry()
                    updateHeaderStatus("在线翻译完成 · " + allTranslated.size + " 段中文")
                } else {
                    Log.w("ScreenTranslator", "Online translation incomplete: $missingCount of ${candidates.size} blocks still missing")
                    scheduleTranslationRetry(
                        if (allTranslated.isEmpty()) "在线翻译暂时没有返回译文"
                        else "还有 $missingCount 段译文未返回"
                    )
                }
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                Log.e("ScreenTranslator", "Online translation pipeline failed", error)
                if (requestId == translationGeneration.get()) {
                    scheduleTranslationRetry(
                        "在线翻译失败：" + (error.message ?: error.javaClass.simpleName).take(45)
                    )
                }
            } finally {
                workChannel.close()
                resultsChannel.close()
                workers.forEach { it.cancel() }
                if (!crop.isRecycled) crop.recycle()
                if (requestId == translationGeneration.get()) {
                    activeTranslationJob = null
                    activeTranslationSignature = null
                }
            }
        }

        // Release the OCR lock immediately. Translation owns the Bitmap until it finishes.
        finishProcessing(null, generation)
    }

    /**
     * Group nearby OCR lines into visual paragraphs. A noticeably larger vertical
     * gap starts a new paragraph, while normal wrapped lines remain together.
     */
    private fun paragraphLineGroups(lines: List<Text.Line>): List<List<Text.Line>> {
        val ordered = lines
            .filter { it.text.isNotBlank() && it.boundingBox != null }
            .sortedWith(compareBy<Text.Line> { it.boundingBox!!.top }.thenBy { it.boundingBox!!.left })
        if (ordered.isEmpty()) return emptyList()

        val groups = mutableListOf<MutableList<Text.Line>>()
        var current = mutableListOf(ordered.first())
        for (line in ordered.drop(1)) {
            val previousBounds = current.last().boundingBox ?: continue
            val currentBounds = line.boundingBox ?: continue
            val referenceHeight = max(previousBounds.height(), currentBounds.height()).coerceAtLeast(1)
            val paragraphGap = max(dp(8), (referenceHeight * 0.78f).toInt())
            if (currentBounds.top - previousBounds.bottom > paragraphGap) {
                groups += current
                current = mutableListOf()
            }
            current += line
        }
        if (current.isNotEmpty()) groups += current
        return groups
    }

    private fun unionLineBounds(lines: List<Text.Line>): Rect? {
        val boxes = lines.mapNotNull { it.boundingBox }
        if (boxes.isEmpty()) return null
        return Rect(boxes.first()).apply { boxes.drop(1).forEach { union(it) } }
    }


    /**
     * Split recognized prose into complete-sentence translation requests.
     * A sentence may span several OCR lines; it is flushed only when its own
     * language-specific sentence terminator is reached. Bounds are estimated
     * from each sentence's text range, then unioned across wrapped lines.
     */

    private fun paragraphSentenceCandidates(
        lines: List<Text.Line>,
        japanese: Boolean,
        fromJapaneseRecognizer: Boolean,
        paragraphBounds: Rect,
        paragraphText: String
    ): List<BlockItem> {
        val candidates = mutableListOf<BlockItem>()
        val currentText = StringBuilder()
        var currentBounds: Rect? = null
        var currentLineCount = 0
        var lastLineIndex = -1
        val groupId = (if (japanese) "ja" else "en") + ":" +
            paragraphBounds.left + ":" + paragraphBounds.top + ":" +
            paragraphBounds.right + ":" + paragraphBounds.bottom + ":" +
            paragraphText.hashCode()

        fun flushSentence() {
            val value = currentText.toString().trim()
            val bounds = currentBounds
            if (value.isNotBlank() && bounds != null) {
                candidates += BlockItem(
                    bounds = Rect(bounds),
                    text = value,
                    lineCount = currentLineCount.coerceAtLeast(1),
                    japaneseSource = japanese,
                    fromJapaneseRecognizer = fromJapaneseRecognizer,
                    paragraphGroupId = groupId,
                    paragraphBounds = Rect(paragraphBounds),
                    paragraphSourceText = paragraphText,
                    paragraphLineCount = lines.size,
                    paragraphSequence = candidates.size
                )
            }
            currentText.setLength(0)
            currentBounds = null
            currentLineCount = 0
            lastLineIndex = -1
        }

        lines.forEachIndexed { lineIndex, line ->
            val lineBounds = line.boundingBox ?: return@forEachIndexed
            val lineText = line.text.trim()
            if (lineText.isBlank()) return@forEachIndexed

            val fragments = if (japanese) {
                splitJapaneseTextByPunctuation(lineText)
            } else {
                splitEnglishTextByPunctuation(lineText)
            }
            fragments.forEach fragmentLoop@{ (value, start, end) ->
                val fragment = value.trim()
                if (fragment.isBlank()) return@fragmentLoop

                if (currentText.isNotEmpty()) {
                    currentText.append(if (japanese) "" else " ")
                }
                currentText.append(fragment)

                if (lastLineIndex != lineIndex) {
                    currentLineCount += 1
                    lastLineIndex = lineIndex
                }

                val fragmentBounds = if (fragments.size == 1) {
                    Rect(lineBounds)
                } else {
                    estimateTextBounds(lineBounds, start, end, lineText.length, line.angle)
                }
                if (currentBounds == null) {
                    currentBounds = Rect(fragmentBounds)
                } else {
                    currentBounds = Rect(currentBounds!!).apply { union(fragmentBounds) }
                }

                val endsSentence = fragment.lastOrNull()?.let { last ->
                    if (japanese) isJapaneseSentenceTerminator(last)
                    else TranslationTextUtils.isEnglishSentenceTerminatorAt(fragment, fragment.lastIndex)
                } ?: false
                if (endsSentence) flushSentence()
            }
        }

        flushSentence()
        val segmentCount = candidates.size
        return candidates.mapIndexed { index, candidate ->
            candidate.copy(paragraphSegmentCount = segmentCount, paragraphSequence = index)
        }
    }
    private fun isLongParagraph(lines: List<Text.Line>, japanese: Boolean): Boolean {
        if (lines.isEmpty()) return false
        val text = lines.joinToString(if (japanese) "" else " ") { it.text.trim() }
        val meaningful = text.count {
            it.isLetterOrDigit() || isJapaneseKana(it) || it.code in 0x4E00..0x9FFF
        }
        val proseLike = if (japanese) {
            isLikelyJapaneseProseText(text, lines.size)
        } else {
            isLikelyEnglishSentenceText(text)
        }
        val looksLikeWordList = if (japanese) {
            isLikelyJapaneseVocabularyList(lines, text, proseLike)
        } else {
            isLikelyEnglishVocabularyList(lines, text, proseLike)
        }
        val minimum = if (japanese) 36 else 52
        val structuredMinimum = if (japanese) 18 else 20
        return !looksLikeWordList && (
            (lines.size >= 2 && meaningful >= minimum) ||
                meaningful >= 90 ||
                (lines.size >= 2 && meaningful >= structuredMinimum && proseLike)
            )
    }
    private fun isSingleWrappedSentence(lines: List<Text.Line>, japanese: Boolean): Boolean {
        if (lines.size < 2) return false
        val text = lines.joinToString(if (japanese) "" else " ") { it.text.trim() }
        val terminatorCount = if (japanese) {
            text.count(::isJapaneseSentenceTerminator)
        } else {
            TranslationTextUtils.countEnglishSentenceTerminators(text)
        }
        val lastCharacter = lines.last().text.trim().lastOrNull() ?: return false
        val endsWithTerminator = if (japanese) {
            isJapaneseSentenceTerminator(lastCharacter)
        } else {
            TranslationTextUtils.isEnglishSentenceTerminatorAt(text, text.lastIndex)
        }
        return terminatorCount == 1 && endsWithTerminator
    }

    /**
     * Merge short English sentences that ML Kit wraps onto a few lines without punctuation.
     * Clearly isolated vocabulary rows do not contain these common sentence cues.
     */

    /**
     * Join an English sentence or short paragraph that OCR wrapped across several
     * rows without punctuation. Grammar cues protect ordinary prose from list splitting.
     */
    private fun isLikelyShortEnglishSentence(lines: List<Text.Line>): Boolean {
        if (lines.size !in 2..8) return false
        val text = lines.joinToString(" ") { it.text.trim() }
        if (TranslationTextUtils.countEnglishSentenceTerminators(text) > 1) return false
        return isLikelyEnglishSentenceText(text)
    }

    private fun isLikelyEnglishSentenceText(text: String): Boolean {
        val words = Regex("[A-Za-z]+(?:['’][A-Za-z]+)*")
            .findAll(text.lowercase())
            .map { it.value }
            .toList()
        if (words.size !in 3..80) return false

        val hasSubjectOrDeterminer = words.any { it in ENGLISH_SUBJECT_CUES }
        val hasPredicate = words.any { word ->
            word in ENGLISH_PREDICATE_CUES ||
                (word.length >= 6 && (word.endsWith("ing") || word.endsWith("ed")))
        }
        val hasConnector = words.any { it in ENGLISH_CONNECTOR_CUES }
        val distinctGrammarCues = words.distinct().count {
            it in ENGLISH_SUBJECT_CUES ||
                it in ENGLISH_PREDICATE_CUES ||
                it in ENGLISH_CONNECTOR_CUES
        }

        return (hasSubjectOrDeterminer && hasPredicate) ||
            (hasPredicate && hasConnector) ||
            (words.size >= 6 && hasSubjectOrDeterminer && hasConnector && distinctGrammarCues >= 3)
    }

    /**
     * Japanese prose is recognized through particles, kana/kanji composition and
     * common predicate endings. A single Japanese word rarely has enough of these
     * signals, while a sentence split across OCR rows normally does.
     */
    private fun isLikelyJapaneseProseText(text: String, lineCount: Int = 1): Boolean {
        val compact = text.filterNot { it.isWhitespace() }
        val meaningful = compact.count {
            it.isLetterOrDigit() || isJapaneseKana(it) || it.code in 0x4E00..0x9FFF
        }
        if (meaningful < 6) return false

        val kanaCount = compact.count(::isJapaneseKana)
        if (kanaCount < 2) return false

        val particles = listOf(
            "は", "が", "を", "に", "で", "と", "も", "の", "へ",
            "から", "まで", "より", "って", "ね", "よ"
        ).count { compact.contains(it) }
        val predicateEndings = listOf(
            "です", "ます", "でした", "ました", "ません", "だった", "である",
            "している", "していた", "して", "する", "した", "いる", "いた",
            "ない", "たい", "れる", "られる", "でしょう", "ください",
            "ので", "けれど", "ながら"
        ).count { compact.contains(it) }

        return particles >= 2 ||
            (particles >= 1 && predicateEndings >= 1) ||
            (lineCount >= 2 && meaningful >= 7 && particles >= 1 && kanaCount >= 2) ||
            (lineCount >= 2 && meaningful >= 30 && kanaCount >= 8)
    }

    /**
     * A Japanese sentence without visible punctuation may still wrap onto several
     * OCR rows. Keep it together when its particles and kana form a prose-like pattern.
     */
    private fun isLikelyJapaneseWrappedSentence(lines: List<Text.Line>): Boolean {
        if (lines.size !in 2..8) return false
        val text = lines.joinToString("") { it.text.trim() }
        if (text.count(::isJapaneseSentenceTerminator) > 1) return false
        return isLikelyJapaneseProseText(text, lines.size)
    }

    private fun isLikelyEnglishVocabularyList(
        lines: List<Text.Line>,
        text: String,
        proseLike: Boolean
    ): Boolean {
        if (lines.size < 2 || proseLike) return false
        return lines.all { line ->
            val value = line.text.trim()
            val meaningful = value.count { it.isLetterOrDigit() }
            val wordCount = Regex("[A-Za-z]+(?:['’][A-Za-z]+)*")
                .findAll(value)
                .count()
            meaningful in 1..18 && wordCount in 1..3 &&
                !TranslationTextUtils.hasEnglishSentenceTerminator(value)
        }
    }

    private fun isLikelyJapaneseVocabularyList(
        lines: List<Text.Line>,
        text: String,
        proseLike: Boolean
    ): Boolean {
        if (lines.size < 2) return false

        val shortEntries = lines.all { line ->
            val value = line.text.trim()
            val meaningful = value.count {
                it.isLetterOrDigit() || isJapaneseKana(it) || it.code in 0x4E00..0x9FFF
            }
            meaningful in 1..12 && value.none(::isJapaneseSentenceTerminator)
        }
        if (!shortEntries) return false

        // Repeated particle endings are a common clue for aligned phrase/word lists.
        val particleEndings = setOf('は', 'が', 'を', 'に', 'で', 'と', 'も', 'の', 'へ')
        val endingCounts = lines.mapNotNull { it.text.trim().lastOrNull() }
            .filter { it in particleEndings }
            .groupingBy { it }
            .eachCount()
        val repeatedParticleEnding = lines.size >= 3 &&
            (endingCounts.values.maxOrNull() ?: 0) >= 2

        return repeatedParticleEnding || !proseLike
    }
    private fun hasClearlySeparatedEnglishWords(
        elements: List<Text.Element>,
        lineAngle: Float
    ): Boolean {
        val vertical = kotlin.math.abs(
            kotlin.math.sin(Math.toRadians(lineAngle.toDouble()))
        ) > 0.7
        val ordered = elements.mapNotNull { it.boundingBox }
            .sortedBy { if (vertical) it.top else it.left }
        if (ordered.size < 2) return false
        var wideGapCount = 0
        val gapCount = ordered.size - 1
        val requiredWideGaps = ((gapCount * 2 + 2) / 3).coerceAtLeast(1)
        for (index in 1 until ordered.size) {
            val previous = ordered[index - 1]
            val current = ordered[index]
            val gap = if (vertical) current.top - previous.bottom else current.left - previous.right
            val reference = if (vertical) {
                max(previous.width(), current.width())
            } else {
                max(previous.height(), current.height())
            }.coerceAtLeast(1)
            if (gap > max(dp(10), (reference * 1.9f).toInt())) wideGapCount += 1
        }
        return wideGapCount >= requiredWideGaps
    }

    /**
     * English short rows are separated by sentence punctuation. Visually spaced
     * vocabulary items are split by their OCR element bounds rather than joined.
     */
    private fun englishLineCandidates(
        line: Text.Line,
        fromJapaneseRecognizer: Boolean
    ): List<BlockItem> {
        val lineBounds = line.boundingBox ?: return emptyList()
        val lineText = line.text.trim()
        if (lineText.isBlank()) return emptyList()

        val elements = line.elements.filter {
            it.text.isNotBlank() && it.boundingBox != null
        }
        val hasSentenceEnd = TranslationTextUtils.hasEnglishSentenceTerminator(lineText)
        // Ordinary spacing inside short sentences must not split every OCR word.
        if (!hasSentenceEnd && elements.size in 2..16 &&
            !isLikelyEnglishSentenceText(lineText) &&
            hasClearlySeparatedEnglishWords(elements, line.angle)
        ) {
            val words = elements.mapNotNull { element ->
                val value = element.text.trim()
                val bounds = element.boundingBox ?: return@mapNotNull null
                val meaningful = value.count { it.isLetterOrDigit() }
                val digitCount = value.count { it.isDigit() }
                if (meaningful < 1 ||
                    (digitCount >= 7 && digitCount.toFloat() / meaningful.coerceAtLeast(1) > 0.82f) ||
                    bounds.width() < dp(4) || bounds.height() < dp(6)
                ) null else BlockItem(
                    bounds = Rect(bounds),
                    text = value,
                    lineCount = 1,
                    japaneseSource = false,
                    fromJapaneseRecognizer = fromJapaneseRecognizer
                )
            }
            if (words.size > 1) return words
        }

        val fragments = splitEnglishTextByPunctuation(lineText)
        return fragments.mapNotNull { (value, start, end) ->
            val bounds = if (fragments.size == 1) {
                Rect(lineBounds)
            } else {
                estimateTextBounds(lineBounds, start, end, lineText.length, line.angle)
            }
            val meaningful = value.count { it.isLetterOrDigit() }
            val digitCount = value.count { it.isDigit() }
            if (meaningful < 1 ||
                (digitCount >= 7 && digitCount.toFloat() / meaningful.coerceAtLeast(1) > 0.82f) ||
                bounds.width() < dp(4) || bounds.height() < dp(6)
            ) null else BlockItem(
                bounds = bounds,
                text = value,
                lineCount = 1,
                japaneseSource = false,
                fromJapaneseRecognizer = fromJapaneseRecognizer
            )
        }
    }

    private fun splitEnglishTextByPunctuation(text: String): List<Triple<String, Int, Int>> =
        TranslationTextUtils.splitEnglishTextByPunctuation(text)

    /**
     * Detect larger visual spaces between OCR elements. Ordinary word spaces stay
     * inside a sentence; large gaps indicate individually laid-out vocabulary.
     */
    private fun hasWideElementSpacing(elements: List<Text.Element>, lineAngle: Float): Boolean {
        val vertical = kotlin.math.abs(kotlin.math.sin(Math.toRadians(lineAngle.toDouble()))) > 0.7
        val ordered = elements.mapNotNull { element ->
            element.boundingBox?.let { element to it }
        }.sortedBy { if (vertical) it.second.top else it.second.left }
        if (ordered.size < 2) return false

        var wideGapCount = 0
        val gapCount = ordered.size - 1
        val requiredWideGaps = ((gapCount + 2) / 2).coerceAtLeast(1)
        for (index in 1 until ordered.size) {
            val previous = ordered[index - 1].second
            val current = ordered[index].second
            val gap = if (vertical) current.top - previous.bottom else current.left - previous.right
            val reference = if (vertical) {
                max(previous.width(), current.width())
            } else {
                max(previous.height(), current.height())
            }.coerceAtLeast(1)
            // Ordinary spaces between words are smaller than the gaps in a laid-out word list.
            if (gap > max(dp(6), (reference * 1.25f).toInt())) wideGapCount += 1
        }
        return wideGapCount >= requiredWideGaps
    }

    /**
     * Split one Japanese OCR line into sentence-sized translation units.
     * ML Kit supplies Symbol bounding boxes, allowing sentence fragments on the
     * same visual line to be positioned independently instead of overlapping.
     */
    private fun japaneseLineCandidates(
        line: Text.Line,
        fromJapaneseRecognizer: Boolean
    ): List<BlockItem> {
        val lineBounds = line.boundingBox ?: return emptyList()
        val lineText = line.text.trim()
        if (lineText.isBlank()) return emptyList()

        val elements = line.elements.filter { it.text.isNotBlank() && it.boundingBox != null }
        if (lineText.none(::isJapaneseSentenceTerminator) &&
            elements.size in 2..16 &&
            hasWideElementSpacing(elements, line.angle) &&
            !isLikelyJapaneseProseText(lineText)
        ) {
            val words = elements.mapNotNull { element ->
                val value = element.text.trim()
                val bounds = element.boundingBox ?: return@mapNotNull null
                val meaningfulChars = value.count {
                    it.isLetterOrDigit() || isJapaneseKana(it) || it.code in 0x4E00..0x9FFF
                }
                val digitCount = value.count { it.isDigit() }
                if (meaningfulChars < 1 ||
                    (digitCount >= 7 && digitCount.toFloat() / meaningfulChars.coerceAtLeast(1) > 0.82f) ||
                    bounds.width() < dp(4) || bounds.height() < dp(6)
                ) null else BlockItem(
                    bounds = Rect(bounds),
                    text = value,
                    lineCount = 1,
                    japaneseSource = true,
                    fromJapaneseRecognizer = fromJapaneseRecognizer
                )
            }
            if (words.size > 1) return words
        }

        val symbols = line.elements.flatMap { element -> element.symbols }
        val allSymbolsHaveBounds = symbols.isNotEmpty() && symbols.all {
            !it.text.isNullOrBlank() && it.boundingBox != null
        }

        val fragments = if (allSymbolsHaveBounds) {
            splitJapaneseSymbols(symbols, line.angle)
        } else {
            splitJapaneseTextByPunctuation(lineText).map { (text, start, end) ->
                text to estimateTextBounds(lineBounds, start, end, lineText.length, line.angle)
            }
        }

        return fragments.mapNotNull { (rawText, rawBounds) ->
            val value = rawText.trim()
            if (value.isBlank()) return@mapNotNull null
            val bounds = Rect(rawBounds)
            val meaningfulChars = value.count {
                it.isLetterOrDigit() || isJapaneseKana(it) || it.code in 0x4E00..0x9FFF
            }
            val digitCount = value.count { it.isDigit() }
            // Japanese replies and short clauses can legitimately be a single glyph.
            if (meaningfulChars < 1 ||
                (digitCount >= 7 && digitCount.toFloat() / meaningfulChars.coerceAtLeast(1) > 0.82f) ||
                bounds.width() < dp(6) || bounds.height() < dp(6)
            ) {
                null
            } else {
                BlockItem(
                    bounds = bounds,
                    text = value,
                    lineCount = 1,
                    japaneseSource = true,
                    fromJapaneseRecognizer = fromJapaneseRecognizer
                )
            }
        }
    }

    private fun splitJapaneseSymbols(
        symbols: List<Text.Symbol>,
        lineAngle: Float
    ): List<Pair<String, Rect>> {
        val result = mutableListOf<Pair<String, Rect>>()
        val text = StringBuilder()
        var bounds: Rect? = null

        fun flush() {
            if (text.isNotEmpty()) {
                val fragmentBounds = bounds?.let { Rect(it) }
                if (fragmentBounds != null) result += text.toString() to fragmentBounds
            }
            text.setLength(0)
            bounds = null
        }

        symbols.forEach { symbol ->
            val symbolText = symbol.text.orEmpty()
            val symbolBounds = symbol.boundingBox ?: return@forEach
            if (symbolText.isEmpty()) return@forEach
            symbolText.forEachIndexed { index, char ->
                text.append(char)
                val charBounds = estimateSymbolCharacterBounds(
                    symbolBounds, index, symbolText.length, lineAngle
                )
                if (bounds == null) {
                    bounds = charBounds
                } else {
                    bounds = Rect(bounds!!).apply { union(charBounds) }
                }
                if (isJapaneseSentenceTerminator(char)) flush()
            }
        }
        flush()
        return result
    }

    /** Keep sentence-ending punctuation attached to the sentence before it. */
    private fun splitJapaneseTextByPunctuation(text: String): List<Triple<String, Int, Int>> {
        val result = mutableListOf<Triple<String, Int, Int>>()
        var start = 0
        text.forEachIndexed { index, char ->
            if (isJapaneseSentenceTerminator(char)) {
                val end = index + 1
                val part = text.substring(start, end).trim()
                if (part.isNotBlank()) result += Triple(part, start, end)
                start = end
            }
        }
        if (start < text.length) {
            val part = text.substring(start).trim()
            if (part.isNotBlank()) result += Triple(part, start, text.length)
        }
        return result
    }

    private fun isJapaneseSentenceTerminator(char: Char): Boolean =
        char == '。' || char == '！' || char == '？' ||
            char == '!' || char == '?' || char == '．'

    private fun estimateTextBounds(
        lineBounds: Rect,
        start: Int,
        end: Int,
        totalLength: Int,        lineAngle: Float
    ): Rect {
        val count = totalLength.coerceAtLeast(1)
        val vertical = kotlin.math.abs(kotlin.math.sin(Math.toRadians(lineAngle.toDouble()))) > 0.7
        return if (vertical) {
            val top = lineBounds.top + lineBounds.height() * start / count
            val bottom = lineBounds.top + lineBounds.height() * end / count
            Rect(lineBounds.left, top, lineBounds.right, bottom.coerceAtLeast(top + 1))
        } else {
            val left = lineBounds.left + lineBounds.width() * start / count
            val right = lineBounds.left + lineBounds.width() * end / count
            Rect(left, lineBounds.top, right.coerceAtLeast(left + 1), lineBounds.bottom)
        }
    }

    private fun estimateSymbolCharacterBounds(
        symbolBounds: Rect,
        index: Int,
        count: Int,
        lineAngle: Float
    ): Rect {
        if (count <= 1) return Rect(symbolBounds)
        val vertical = kotlin.math.abs(kotlin.math.sin(Math.toRadians(lineAngle.toDouble()))) > 0.7
        return if (vertical) {
            val top = symbolBounds.top + symbolBounds.height() * index / count
            val bottom = symbolBounds.top + symbolBounds.height() * (index + 1) / count
            Rect(symbolBounds.left, top, symbolBounds.right, bottom.coerceAtLeast(top + 1))
        } else {
            val left = symbolBounds.left + symbolBounds.width() * index / count
            val right = symbolBounds.left + symbolBounds.width() * (index + 1) / count
            Rect(left, symbolBounds.top, right.coerceAtLeast(left + 1), symbolBounds.bottom)
        }
    }

    private fun candidateQuality(item: BlockItem): Int {
        val meaningful = item.text.count { it.isLetterOrDigit() || isJapaneseKana(it) || it.code in 0x4E00..0x9FFF }
        val kanaBonus = if (item.text.any { isJapaneseKana(it) }) 18 else 0
        val kanjiOnlyJapaneseBonus = if (item.japaneseSource && item.text.any { it.code in 0x4E00..0x9FFF }) 8 else 0
        val recognizerMatchBonus = if (item.japaneseSource == item.fromJapaneseRecognizer) 20 else 0
        return meaningful + kanaBonus + kanjiOnlyJapaneseBonus + recognizerMatchBonus + item.lineCount * 2
    }

    private fun overlapRatio(first: Rect, second: Rect): Float {
        val intersection = Rect(first)
        if (!intersection.intersect(second)) return 0f
        val intersectionArea = intersection.width().toLong() * intersection.height().toLong()
        val smallerArea = min(
            first.width().toLong() * first.height().toLong(),
            second.width().toLong() * second.height().toLong()
        ).coerceAtLeast(1L)
        return intersectionArea.toFloat() / smallerArea.toFloat()
    }

    /**
     * Several network requests may belong to one visual paragraph. Keep those
     * requests independent, but render their translated results in one text label
     * so long Chinese sentences cannot collide with neighboring sentence labels.
     */
    private fun mergeParagraphDisplayItems(
        items: List<BlockItem>,
        includeIncomplete: Boolean = false
    ): List<BlockItem> {
        val merged = items.filter { it.paragraphGroupId == null }.toMutableList()
        val groups = items.filter { it.paragraphGroupId != null }
            .groupBy { it.paragraphGroupId!! }

        groups.values.forEach { rawGroup ->
            val ordered = rawGroup.sortedBy { it.paragraphSequence }
            val first = ordered.first()
            val bounds = unionRect(
                ordered.mapNotNull { it.paragraphBounds } + ordered.map { it.bounds }
            ) ?: return@forEach
            val originalText = first.paragraphSourceText
                ?: ordered.joinToString(if (first.japaneseSource) "" else " ") { it.text }
            val targetText = ordered.joinToString("") { it.translated.trim() }
                .trim()
            if (targetText.isBlank() && !includeIncomplete) return@forEach
            val paragraphLineCount = ordered.mapNotNull { it.paragraphLineCount }.maxOrNull()
                ?: ordered.sumOf { it.lineCount }
            val expectedSegmentCount = ordered.mapNotNull { it.paragraphSegmentCount }.maxOrNull()
                ?: ordered.size

            merged += first.copy(
                bounds = Rect(bounds),
                text = originalText,
                lineCount = paragraphLineCount,
                translated = targetText,
                paragraphComplete = ordered.size >= expectedSegmentCount
            )
        }

        return merged.sortedWith(compareBy<BlockItem> { it.bounds.top }.thenBy { it.bounds.left })
    }

    private fun unionRect(rectangles: List<Rect>): Rect? {
        if (rectangles.isEmpty()) return null
        return Rect(rectangles.first()).apply {
            rectangles.drop(1).forEach { union(it) }
        }
    }

    /** Give each independent OCR item or complete paragraph a stable label key. */
    private fun translationCacheKey(item: BlockItem): String =
        TranslationTextUtils.translationCacheKey(item.text, item.japaneseSource)

    /**
     * Produce deterministic view keys in visual order. OCR position is deliberately
     * excluded; identical repeated labels receive an ordinal to keep separate views.
     */
    private fun translationViewBaseKey(item: BlockItem): String {
        val sourceText = if (item.paragraphGroupId != null) {
            item.paragraphSourceText ?: item.text
        } else {
            item.text
        }
        return TranslationTextUtils.translationCacheKey(sourceText, item.japaneseSource)
    }

    private fun translationViewEntries(
        items: List<BlockItem>,
        occurrenceReferenceItems: List<BlockItem> = items
    ): List<Pair<BlockItem, String>> {
        val referenceOccurrences = mutableMapOf<String, Int>()
        val referenceEntries = occurrenceReferenceItems
            .sortedWith(compareBy<BlockItem> { it.bounds.top }.thenBy { it.bounds.left })
            .map { reference ->
                val baseKey = translationViewBaseKey(reference)
                val occurrence = referenceOccurrences[baseKey] ?: 0
                referenceOccurrences[baseKey] = occurrence + 1
                val sourceText = if (reference.paragraphGroupId != null) {
                    reference.paragraphSourceText ?: reference.text
                } else {
                    reference.text
                }
                reference to TranslationTextUtils.translationViewKey(
                    sourceText, reference.japaneseSource, occurrence
                )
            }

        val unusedReferenceIndices = referenceEntries.indices.toMutableSet()
        val fallbackOccurrences = mutableMapOf<String, Int>()
        return items
            .sortedWith(compareBy<BlockItem> { it.bounds.top }.thenBy { it.bounds.left })
            .map { item ->
                val baseKey = translationViewBaseKey(item)
                // Use the matching full OCR candidate to preserve duplicate ordinals even
                // when only a subset of identical items has finished translating so far.
                val referenceIndex = unusedReferenceIndices
                    .asSequence()
                    .filter { index -> translationViewBaseKey(referenceEntries[index].first) == baseKey }
                    .minByOrNull { index ->
                        val bounds = referenceEntries[index].first.bounds
                        kotlin.math.abs(bounds.left.toLong() - item.bounds.left.toLong()) +
                            kotlin.math.abs(bounds.top.toLong() - item.bounds.top.toLong()) +
                            kotlin.math.abs(bounds.right.toLong() - item.bounds.right.toLong()) +
                            kotlin.math.abs(bounds.bottom.toLong() - item.bounds.bottom.toLong())
                    }
                if (referenceIndex != null) {
                    unusedReferenceIndices.remove(referenceIndex)
                    item to referenceEntries[referenceIndex].second
                } else {
                    val occurrence = fallbackOccurrences[baseKey] ?: 0
                    fallbackOccurrences[baseKey] = occurrence + 1
                    val sourceText = if (item.paragraphGroupId != null) {
                        item.paragraphSourceText ?: item.text
                    } else {
                        item.text
                    }
                    item to TranslationTextUtils.translationViewKey(
                        sourceText, item.japaneseSource, occurrence
                    )
                }
            }
    }

    private fun currentTranslationViewKeys(): Set<String> {
        if (latestTranslationCandidates.isEmpty()) return emptySet()
        val placeholders = mergeParagraphDisplayItems(
            latestTranslationCandidates,
            includeIncomplete = true
        )
        return translationViewEntries(placeholders).mapTo(mutableSetOf()) { it.second }
    }

    /** Remove only labels whose source text no longer exists in the current OCR result. */
    private fun pruneTranslationOverlayForCandidates(candidates: List<BlockItem>) {
        val output = frame?.output ?: return
        val placeholders = mergeParagraphDisplayItems(candidates, includeIncomplete = true)
        val desiredKeys = translationViewEntries(placeholders).mapTo(mutableSetOf()) { it.second }
        val obsoleteKeys = translationTextViews.keys.filter { it !in desiredKeys }
        obsoleteKeys.forEach { key ->
            translationTextViews.remove(key)?.let { output.removeView(it) }
        }
        if (obsoleteKeys.isNotEmpty()) output.invalidate()
    }

    private fun createTranslationBackground(alpha: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(Color.argb(alpha.coerceIn(0, 255), 255, 255, 255))
            cornerRadius = dp(8).toFloat()
        }

    /** Apply the opacity slider to existing translated labels without waiting for OCR. */
    private fun applyTranslationBackgroundOpacity() {
        val alpha = (translationBackgroundOpacity * 255f).toInt().coerceIn(0, 255)
        translationTextViews.values.forEach { label ->
            label.background = createTranslationBackground(alpha)
        }
        frame?.output?.invalidate()
    }

    /** Skip redundant TextView size changes during incremental paragraph renders. */
    private fun setTranslationTextSizeIfChanged(label: TextView, sizeSp: Float) {
        val scaledDensity = resources.displayMetrics.scaledDensity.coerceAtLeast(0.1f)
        val currentSizeSp = label.textSize / scaledDensity
        if (kotlin.math.abs(currentSizeSp - sizeSp) > 0.05f) {
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        }
    }

    private fun keepTranslationLabelsInStableOrder(
        output: FrameLayout,
        orderedLabels: List<TextView>
    ) {
        val attached = orderedLabels.filter { output.indexOfChild(it) >= 0 }
        if (attached.size < 2) return
        val currentOrder = attached.sortedBy { output.indexOfChild(it) }
        if (currentOrder != attached) {
            attached.forEach { label ->
                if (output.indexOfChild(label) >= 0) output.bringChildToFront(label)
            }
        }
    }

    /** The frame outline and triangle controls have independent transparency settings. */
    private fun applyFrameBorderTransparency() {
        frameDecorationView?.alpha = (1f - frameBorderTransparency).coerceIn(0f, 1f)
    }

    private fun applyTriangleGripTransparency() {
        glasmioGripOverlay?.view?.alpha = (1f - triangleGripTransparency).coerceIn(0f, 1f)
    }

    /**
     * OCR, text grouping and online translation remain shared. Only final coordinate
     * conversion and text layout are selected independently by display orientation.
     */
    private fun renderTranslations(
        crop: Bitmap,
        items: List<BlockItem>,
        captureRegion: CaptureRegion,
        pruneObsoleteLabels: Boolean = false
    ) {
        val snapshot = captureRegion.orientationSnapshot
        if (!isOrientationSnapshotCurrent(snapshot)) {
            Log.i(
                "ScreenTranslator",
                "Skipping render from stale orientation generation=${snapshot?.geometryGeneration}"
            )
            return
        }
        val displayItems = mergeParagraphDisplayItems(items)
        if (snapshot?.orientation == ScreenOrientation.LANDSCAPE) {
            val output = frame?.output ?: run {
                Log.w("ScreenTranslator", "Landscape render skipped: overlay output is missing")
                return
            }
            renderLandscapeTranslations(crop, displayItems, output, captureRegion, pruneObsoleteLabels)
        } else {
            renderPortraitTranslations(crop, displayItems, pruneObsoleteLabels)
        }
    }

    /**
     * Convert OCR crop-pixel bounds into landscape output-view pixels independently
     * on each axis. MediaProjection buffer dimensions may differ from display metrics;
     * direct use of crop coordinates in the output view can shift translated labels.
     */
    private fun renderLandscapeTranslations(
        crop: Bitmap,
        items: List<BlockItem>,
        output: FrameLayout,
        captureRegion: CaptureRegion,
        pruneObsoleteLabels: Boolean
    ) {
        if (geometryAdjusting) return
        if (output.width <= 0 || output.height <= 0 || crop.width <= 0 || crop.height <= 0) {
            Log.w(
                "ScreenTranslator",
                "Landscape render deferred: crop=${crop.width}x${crop.height} " +
                    "output=${output.width}x${output.height}"
            )
            return
        }

        val visibleItems = items
            .filter { it.translated.isNotBlank() && !it.translated.equals(it.text, ignoreCase = true) }
            .sortedWith(compareBy<BlockItem> { it.bounds.top }.thenBy { it.bounds.left })
        if (visibleItems.isEmpty()) {
            Log.w("ScreenTranslator", "Landscape render skipped: no non-empty Chinese text")
            return
        }

        val snapshot = captureRegion.orientationSnapshot
        val displayWidth = captureRegion.landscapeDisplayWidth.takeIf { it > 0 }
            ?: snapshot?.displayWidth
            ?: screenWidth.coerceAtLeast(1)
        val displayHeight = captureRegion.landscapeDisplayHeight.takeIf { it > 0 }
            ?: snapshot?.displayHeight
            ?: screenHeight.coerceAtLeast(1)
        val bufferWidth = captureRegion.landscapeBufferWidth.takeIf { it > 0 }
            ?: crop.width.coerceAtLeast(1)
        val bufferHeight = captureRegion.landscapeBufferHeight.takeIf { it > 0 }
            ?: crop.height.coerceAtLeast(1)
        val outputLeftOnScreen = captureRegion.landscapeOutputLeftOnScreen
        val outputTopOnScreen = captureRegion.landscapeOutputTopOnScreen
        val outputVisibleWidth = captureRegion.landscapeOutputVisibleWidthOnScreen
            .takeIf { it > 0f } ?: output.width.toFloat()
        val outputVisibleHeight = captureRegion.landscapeOutputVisibleHeightOnScreen
            .takeIf { it > 0f } ?: output.height.toFloat()
        val outputLocalWidth = captureRegion.landscapeOutputWidth
            .takeIf { it > 0 } ?: output.width
        val outputLocalHeight = captureRegion.landscapeOutputHeight
            .takeIf { it > 0 } ?: output.height

        // Restore OCR crop pixels to absolute buffer coordinates, then display pixels,
        // then output-view local pixels. This retains crop origin and clipped edges.
        val cropOriginScreenX = captureRegion.left.toDouble() *
            displayWidth.toDouble() / bufferWidth.toDouble()
        val cropOriginScreenY = captureRegion.top.toDouble() *
            displayHeight.toDouble() / bufferHeight.toDouble()
        val localPerScreenX = outputLocalWidth.toDouble() / outputVisibleWidth.toDouble()
        val localPerScreenY = outputLocalHeight.toDouble() / outputVisibleHeight.toDouble()

        fun mapLeft(pixel: Int): Int =
            floor(((cropOriginScreenX + pixel.toDouble() * displayWidth / bufferWidth) -
                outputLeftOnScreen.toDouble()) * localPerScreenX).toInt()
        fun mapTop(pixel: Int): Int =
            floor(((cropOriginScreenY + pixel.toDouble() * displayHeight / bufferHeight) -
                outputTopOnScreen.toDouble()) * localPerScreenY).toInt()
        fun mapRight(pixel: Int): Int =
            ceil(((cropOriginScreenX + pixel.toDouble() * displayWidth / bufferWidth) -
                outputLeftOnScreen.toDouble()) * localPerScreenX).toInt()
        fun mapBottom(pixel: Int): Int =
            ceil(((cropOriginScreenY + pixel.toDouble() * displayHeight / bufferHeight) -
                outputTopOnScreen.toDouble()) * localPerScreenY).toInt()

        if (pruneObsoleteLabels) {
            val desiredKeys = currentTranslationViewKeys()
            val obsoleteKeys = translationTextViews.keys.filter { it !in desiredKeys }
            obsoleteKeys.forEach { key ->
                translationTextViews.remove(key)?.let { output.removeView(it) }
            }
        }

        val backgroundAlpha = (translationBackgroundOpacity * 255f).toInt().coerceIn(0, 255)
        val renderedLabels = mutableListOf<TextView>()
        val viewReferenceItems = mergeParagraphDisplayItems(
            latestTranslationCandidates,
            includeIncomplete = true
        )
        val viewEntries = translationViewEntries(visibleItems, viewReferenceItems)
        viewEntries.forEach { (item, key) ->
            val sourceBounds = Rect(item.bounds).apply {
                left = left.coerceIn(0, crop.width - 1)
                top = top.coerceIn(0, crop.height - 1)
                right = right.coerceIn(left + 1, crop.width)
                bottom = bottom.coerceIn(top + 1, crop.height)
            }
            val left = mapLeft(sourceBounds.left).coerceIn(0, output.width - 1)
            val top = mapTop(sourceBounds.top).coerceIn(0, output.height - 1)
            val right = mapRight(sourceBounds.right).coerceIn(left + 1, output.width)
            val bottom = mapBottom(sourceBounds.bottom).coerceIn(top + 1, output.height)
            val bounds = Rect(left, top, right, bottom)

            val label = translationTextViews.getOrPut(key) {
                TextView(this).apply {
                    includeFontPadding = false
                    gravity = Gravity.TOP or Gravity.START
                    setHorizontallyScrolling(false)
                    setLineSpacing(dp(1).toFloat(), 1.04f)
                    breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
                    hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
                    textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                    elevation = 0f
                    contentDescription = "独立中文译文段落"
                    setTextColor(Color.rgb(28, 34, 40))
                    setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
                    setPadding(dp(1), dp(1), dp(1), dp(1))
                    background = createTranslationBackground(backgroundAlpha)
                }.also { created ->
                    output.addView(created)
                }
            }

            val translatedText = item.translated.trim()
            if (label.text.toString() != translatedText) label.text = translatedText

            // Text sizing follows the mapped output-space height, not the capture bitmap's scale.
            val sourceLineHeight = (
                bounds.height().toFloat() / item.lineCount.coerceAtLeast(1)
            ) / density
            var textSizeSp = (sourceLineHeight * 0.88f).coerceIn(9f, 18f)

            val groupedParagraph = item.paragraphGroupId != null
            val requestedWidth = if (groupedParagraph) {
                bounds.width().coerceAtLeast(1)
            } else {
                (output.width - bounds.left).coerceAtLeast(1)
            }
            val availableWidth = TranslationTextUtils.availableLabelWidth(
                bounds.left,
                output.width,
                requestedWidth
            )
            if (label.maxWidth != availableWidth) label.maxWidth = availableWidth
            // Keep the label no wider than its source region, but let its white
            // background wrap to the translated characters instead of filling that region.
            val widthMeasureSpec = View.MeasureSpec.makeMeasureSpec(
                availableWidth,
                View.MeasureSpec.AT_MOST
            )
            val heightMeasureSpec = View.MeasureSpec.makeMeasureSpec(
                output.height.coerceAtLeast(1),
                View.MeasureSpec.AT_MOST
            )
            var measuredHeight = 1
            while (textSizeSp >= 8f) {
                setTranslationTextSizeIfChanged(label, textSizeSp)
                label.measure(widthMeasureSpec, heightMeasureSpec)
                measuredHeight = label.measuredHeight.coerceAtLeast(1)
                val textFitsVertically =
                    (label.measuredHeightAndState and View.MEASURED_STATE_TOO_SMALL) == 0
                if (textFitsVertically) break
                textSizeSp -= 1f
            }
            val finalHeight = measuredHeight
            // Always wrap the measured translated content; source OCR bounds are
            // positioning/wrapping hints, never the white background's final size.
            val desiredWidth = FrameLayout.LayoutParams.WRAP_CONTENT
            val desiredHeight = FrameLayout.LayoutParams.WRAP_CONTENT
            val desiredTop = bounds.top.coerceAtMost((output.height - finalHeight).coerceAtLeast(0))
            val desiredGravity = Gravity.TOP or Gravity.START
            val currentParams = label.layoutParams as? FrameLayout.LayoutParams
            if (currentParams == null || currentParams.width != desiredWidth ||
                currentParams.height != desiredHeight || currentParams.leftMargin != bounds.left ||
                currentParams.topMargin != desiredTop || currentParams.gravity != desiredGravity
            ) {
                val params = currentParams ?: FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
                params.width = desiredWidth
                params.height = desiredHeight
                params.leftMargin = bounds.left
                params.topMargin = desiredTop
                params.gravity = desiredGravity
                label.layoutParams = params
            }
            renderedLabels += label
        }

        // Reorder only when the relative z-order actually differs. The previous
        // per-label bring-to-front loop repeatedly shuffled children on every OCR pass.
        keepTranslationLabelsInStableOrder(output, renderedLabels)
        if (output.visibility != View.VISIBLE) output.visibility = View.VISIBLE
        output.invalidate()
        Log.i(
            "ScreenTranslator",
            "Rendered ${visibleItems.size} separate Chinese paragraph blocks " +
                "using landscape crop-origin mapping display=${displayWidth}x${displayHeight} " +
                "buffer=${bufferWidth}x${bufferHeight}"
        )
    }

    private fun renderPortraitTranslations(
        crop: Bitmap,
        items: List<BlockItem>,
        pruneObsoleteLabels: Boolean
    ) {
        if (geometryAdjusting) return
        val output = frame?.output ?: run {
            Log.w("ScreenTranslator", "Translation render skipped: overlay output is missing")
            return
        }
        val visibleItems = items
            .filter { it.translated.isNotBlank() && !it.translated.equals(it.text, ignoreCase = true) }
            .sortedWith(compareBy<BlockItem> { it.bounds.top }.thenBy { it.bounds.left })
        if (visibleItems.isEmpty()) {
            Log.w("ScreenTranslator", "Translation render skipped: no non-empty Chinese text")
            return
        }

        // During incremental translation callers pass all cached and completed items so far.
        // Remove labels that no longer belong to the current OCR result.
        if (pruneObsoleteLabels) {
            val desiredKeys = currentTranslationViewKeys()
            val obsoleteKeys = translationTextViews.keys.filter { it !in desiredKeys }
            obsoleteKeys.forEach { key ->
                translationTextViews.remove(key)?.let { output.removeView(it) }
            }
        }

        val backgroundAlpha = (translationBackgroundOpacity * 255f).toInt().coerceIn(0, 255)
        val renderedLabels = mutableListOf<TextView>()
        val viewReferenceItems = mergeParagraphDisplayItems(
            latestTranslationCandidates,
            includeIncomplete = true
        )
        val viewEntries = translationViewEntries(visibleItems, viewReferenceItems)
        viewEntries.forEach { (item, key) ->
            val bounds = Rect(item.bounds).apply {
                left = left.coerceIn(0, crop.width - 1)
                top = top.coerceIn(0, crop.height - 1)
                right = right.coerceIn(left + 1, crop.width)
                bottom = bottom.coerceIn(top + 1, crop.height)
            }
            val label = translationTextViews.getOrPut(key) {
                TextView(this).apply {
                    includeFontPadding = false
                    gravity = Gravity.TOP or Gravity.START
                    setHorizontallyScrolling(false)
                    setLineSpacing(dp(1).toFloat(), 1.04f)
                    breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
                    hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
                    textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                    elevation = 0f
                    contentDescription = "独立中文译文段落"
                    setTextColor(Color.rgb(28, 34, 40))
                    setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
                    setPadding(dp(1), dp(1), dp(1), dp(1))
                    background = createTranslationBackground(backgroundAlpha)
                }.also { created ->
                    output.addView(created)
                }
            }

            val translatedText = item.translated.trim()
            if (label.text.toString() != translatedText) label.text = translatedText

            val sourceLineHeight = (
                bounds.height().toFloat() / item.lineCount.coerceAtLeast(1)
            ) / density


            val groupedParagraph = item.paragraphGroupId != null
            val requestedWidth = if (groupedParagraph) {
                bounds.width().coerceAtLeast(1)
            } else {
                (crop.width - bounds.left).coerceAtLeast(1)
            }
            val availableWidth = TranslationTextUtils.availableLabelWidth(
                bounds.left,
                crop.width,
                requestedWidth
            )
            if (label.maxWidth != availableWidth) label.maxWidth = availableWidth
            // Bound wrapping by the remaining frame width while keeping the background
            // no wider than the translated text itself.
            val widthMeasureSpec = View.MeasureSpec.makeMeasureSpec(
                availableWidth,
                View.MeasureSpec.AT_MOST
            )
            val heightMeasureSpec = View.MeasureSpec.makeMeasureSpec(
                crop.height.coerceAtLeast(1),
                View.MeasureSpec.AT_MOST
            )
            var measuredHeight = 1
            var textSizeSp = (sourceLineHeight * 0.88f).coerceIn(9f, 18f)
            while (textSizeSp >= 8f) {
                setTranslationTextSizeIfChanged(label, textSizeSp)
                label.measure(widthMeasureSpec, heightMeasureSpec)
                measuredHeight = label.measuredHeight.coerceAtLeast(1)
                val textFitsVertically =
                    (label.measuredHeightAndState and View.MEASURED_STATE_TOO_SMALL) == 0
                if (textFitsVertically) break
                textSizeSp -= 1f
            }
            val finalHeight = measuredHeight
            // Always wrap the measured translated content; source OCR bounds are
            // positioning/wrapping hints, never the white background's final size.
            val desiredWidth = FrameLayout.LayoutParams.WRAP_CONTENT
            val desiredHeight = FrameLayout.LayoutParams.WRAP_CONTENT
            val desiredTop = bounds.top.coerceAtMost((crop.height - finalHeight).coerceAtLeast(0))
            val desiredGravity = Gravity.TOP or Gravity.START
            val currentParams = label.layoutParams as? FrameLayout.LayoutParams
            if (currentParams == null || currentParams.width != desiredWidth ||
                currentParams.height != desiredHeight || currentParams.leftMargin != bounds.left ||
                currentParams.topMargin != desiredTop || currentParams.gravity != desiredGravity
            ) {
                val params = currentParams ?: FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
                params.width = desiredWidth
                params.height = desiredHeight
                params.leftMargin = bounds.left
                params.topMargin = desiredTop
                params.gravity = desiredGravity
                label.layoutParams = params
            }
            renderedLabels += label
        }

        // Reorder only when the relative z-order actually differs. The previous
        // per-label bring-to-front loop repeatedly shuffled children on every OCR pass.
        keepTranslationLabelsInStableOrder(output, renderedLabels)
        if (output.visibility != View.VISIBLE) output.visibility = View.VISIBLE
        output.invalidate()
        Log.i(
            "ScreenTranslator",
            "Rendered " + visibleItems.size + " separate Chinese paragraph blocks"
        )
    }

    private fun clearTranslationOverlay() {
        val output = frame?.output
        translationTextViews.values.toList().forEach { label -> output?.removeView(label) }
        translationTextViews.clear()
        output?.invalidate()
    }

    private fun isJapaneseKana(char: Char): Boolean =
        char.code in 0x3040..0x309F || char.code in 0x30A0..0x30FF || char.code == 0x30FC

    private fun finishProcessing(bitmap: Bitmap?, generation: Long) {
        bitmap?.let { if (!it.isRecycled) it.recycle() }
        if (processingGeneration.compareAndSet(generation, generation + 1L)) {
            val cleanup = Runnable {
                processingWatchdog?.let { mainHandler.removeCallbacks(it) }
                processingWatchdog = null
                capturePending = false
                processing.set(false)
            }
            if (Looper.myLooper() == Looper.getMainLooper()) cleanup.run() else mainHandler.post(cleanup)
        }
    }

    private fun imageToLandscapeBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val paddedWidth = image.width + rowPadding / pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        try {
            buffer.rewind()
            padded.copyPixelsFromBuffer(buffer)
            val fullFrame = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
            return if (fullFrame === padded) {
                padded.copy(Bitmap.Config.ARGB_8888, false)
                    ?: throw IllegalStateException("Unable to copy landscape screenshot bitmap")
            } else {
                fullFrame
            }
        } finally {
            padded.recycle()
        }
    }

    private fun imageToLandscapeCapture(
        image: Image,
        captureRegion: CaptureRegion
    ): Pair<Bitmap, CaptureRegion> {
        var fullFrame = imageToLandscapeBitmap(image)
        try {
            val originalWidth = fullFrame.width
            val originalHeight = fullFrame.height
            var rotationDegrees = 0f

            // Some devices keep the ImageReader buffer in its natural portrait orientation
            // after the physical display has turned landscape. Normalize pixels before OCR.
            val snapshot = captureRegion.orientationSnapshot
            if (snapshot?.orientation == ScreenOrientation.LANDSCAPE &&
                fullFrame.width < fullFrame.height
            ) {
                val displayRotation = snapshot.displayRotation
                rotationDegrees = when (displayRotation) {
                    android.view.Surface.ROTATION_270 -> -90f
                    else -> 90f
                }
                val matrix = android.graphics.Matrix().apply { postRotate(rotationDegrees) }
                val rotated = Bitmap.createBitmap(
                    fullFrame,
                    0,
                    0,
                    fullFrame.width,
                    fullFrame.height,
                    matrix,
                    true
                )
                if (rotated !== fullFrame) {
                    fullFrame.recycle()
                    fullFrame = rotated
                }
            }

            val normalizedRegion = captureRegion.copy(
                landscapeBufferWidth = fullFrame.width,
                landscapeBufferHeight = fullFrame.height
            )
            val frameBounds = landscapeFrameBoundsInBitmap(
                normalizedRegion,
                fullFrame.width,
                fullFrame.height
            ) ?: Rect(0, 0, fullFrame.width, fullFrame.height)

            if (frameBounds.width() < 80 || frameBounds.height() < 60) {
                throw IllegalStateException(
                    "Landscape frame crop too small: bounds=$frameBounds image=${fullFrame.width}x${fullFrame.height}"
                )
            }

            val frameCrop = Bitmap.createBitmap(
                fullFrame,
                frameBounds.left,
                frameBounds.top,
                frameBounds.width(),
                frameBounds.height()
            )
            val ownedCrop = if (frameCrop === fullFrame) {
                fullFrame.copy(Bitmap.Config.ARGB_8888, false)
                    ?: throw IllegalStateException("Unable to copy landscape OCR crop")
            } else {
                frameCrop
            }
            if (frameCrop !== fullFrame) fullFrame.recycle()

            val mappedRegion = normalizedRegion.copy(
                left = frameBounds.left,
                top = frameBounds.top,
                width = frameBounds.width(),
                height = frameBounds.height()
            )
            Log.i(
                "ScreenTranslator",
                "Landscape frame normalized original=${originalWidth}x${originalHeight} " +
                    "rotation=${rotationDegrees} output=${fullFrame.width}x${fullFrame.height} " +
                    "ocrCrop=${frameBounds} bitmap=${ownedCrop.width}x${ownedCrop.height}"
            )
            return ownedCrop to mappedRegion
        } catch (error: Exception) {
            if (!fullFrame.isRecycled) fullFrame.recycle()
            throw error
        }
    }

    /**
     * Copy the current clean screen frame for optional layout OCR. This does not crop,
     * remap coordinates, or alter the existing portrait/landscape capture branches.
     * For a natural portrait buffer captured while landscape, pass the rotation to ML Kit.
     */
    private fun imageToFullScreenOcrCapture(
        image: Image,
        region: CaptureRegion
    ): FullScreenOcrCapture {
        val bitmap = imageToLandscapeBitmap(image)
        val snapshot = region.orientationSnapshot
        val rotationDegrees = if (
            snapshot?.orientation == ScreenOrientation.LANDSCAPE &&
            bitmap.width < bitmap.height
        ) {
            when (snapshot.displayRotation) {
                android.view.Surface.ROTATION_270 -> 270
                else -> 90
            }
        } else {
            0
        }
        return FullScreenOcrCapture(bitmap, rotationDegrees)
    }

    private fun recycleFullScreenCapture(capture: FullScreenOcrCapture?) {
        capture?.bitmap?.let { if (!it.isRecycled) it.recycle() }
    }

    private fun imageToCropBitmap(image: Image, region: CaptureRegion): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val paddedWidth = image.width + rowPadding / pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        try {
            buffer.rewind()
            padded.copyPixelsFromBuffer(buffer)
            val left = region.left.coerceIn(0, image.width - 1)
            val top = region.top.coerceIn(0, image.height - 1)
            val width = region.width.coerceIn(1, image.width - left)
            val height = region.height.coerceIn(1, image.height - top)
            return Bitmap.createBitmap(padded, left, top, width, height)
        } finally {
            padded.recycle()
        }
    }

    private fun createOpenAppPendingIntent(): PendingIntent {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            this,
            NOTIFICATION_ID,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "屏幕翻译", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    override fun onDestroy() {
        paused.set(true)
        geometryAdjusting = false
        glassInteractionActive = false
        frameCompareWatchdog?.let { mainHandler.removeCallbacks(it) }
        frameCompareWatchdog = null
        frameCompareGeneration += 1L
        capturePending = false
        pendingCaptureRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingCaptureRunnable = null
        cancelPendingCleanCapture()
        captureRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        captureRetryRunnable = null
        emptyCandidateRecheck?.let { mainHandler.removeCallbacks(it) }
        emptyCandidateRecheck = null
        clearTranslationRetry()
        processingGeneration.incrementAndGet()
        translationGeneration.incrementAndGet()
        processing.set(false)
        processingWatchdog?.let { mainHandler.removeCallbacks(it) }
        processingWatchdog = null
        activeTranslationJob?.cancel()
        activeTranslationJob = null
        scope.cancel()
        val engineToClose = engine
        engine = null
        if (engineToClose != null) {
            Thread({
                try {
                    engineToClose.close()
                } catch (error: Exception) {
                    Log.w("ScreenTranslator", "Translator engine close failed", error)
                }
            }, "ScreenTranslator-EngineClose").apply {
                isDaemon = true
                start()
            }
        }
        latinRecognizer?.close()
        japaneseRecognizer?.close()
        latinRecognizer = null
        japaneseRecognizer = null
        displayMetricsRefresh?.let { mainHandler.removeCallbacks(it) }
        displayMetricsRefresh = null
        geometryFinishRunnable?.let { mainHandler.removeCallbacks(it) }
        geometryFinishRunnable = null
        try {
            displayListener?.let { displayManager?.unregisterDisplayListener(it) }
        } catch (error: Exception) {
            Log.w("ScreenTranslator", "Display listener cleanup failed", error)
        }
        displayListener = null
        displayManager = null
        moveHandleParams = null
        resizeHandleParams = null
        try {
            virtualDisplay?.release()
            reader?.setOnImageAvailableListener(null, null)
            reader?.close()
            projection?.stop()
        } catch (_: Exception) { }
        try { overlay?.let { wm.removeView(it) } } catch (_: Exception) { }
        try { headerOverlay?.let { wm.removeView(it) } } catch (_: Exception) { }
        try { resizeOverlay?.let { wm.removeView(it) } } catch (_: Exception) { }
        overlay = null
        headerOverlay = null
        resizeOverlay = null
        glasmioGripOverlay = null
        frameDecorationView = null
        frameComposeOwner?.destroy()
        frameComposeOwner = null
        super.onDestroy()
    }

    private data class CaptureRegion(
        val left: Int,
        val top: Int,
        val width: Int,
        val height: Int,
        // Landscape-only mapping metadata. Portrait leaves these values at defaults.
        val landscapeDisplayWidth: Int = 0,
        val landscapeDisplayHeight: Int = 0,
        val landscapeBufferWidth: Int = 0,
        val landscapeBufferHeight: Int = 0,
        val landscapeOutputLeftOnScreen: Float = 0f,
        val landscapeOutputTopOnScreen: Float = 0f,
        val landscapeOutputVisibleWidthOnScreen: Float = 0f,
        val landscapeOutputVisibleHeightOnScreen: Float = 0f,
        val landscapeOutputWidth: Int = 0,
        val landscapeOutputHeight: Int = 0,
        val orientationSnapshot: ScreenOrientationSnapshot? = null
    )
    private data class FullScreenOcrCapture(
        val bitmap: Bitmap,
        val rotationDegrees: Int
    )
    private data class FullScreenLayoutHint(
        val text: String,
        val lineCount: Int,
        val lineTexts: List<String>
    )
    private data class BlockItem(
        val bounds: Rect,
        val text: String,
        val lineCount: Int,
        val translated: String = "",
        val japaneseSource: Boolean = false,
        val fromJapaneseRecognizer: Boolean = false,
        val paragraphGroupId: String? = null,
        val paragraphBounds: Rect? = null,
        val paragraphSourceText: String? = null,
        val paragraphLineCount: Int? = null,
        val paragraphSequence: Int = 0,
        val paragraphSegmentCount: Int? = null,
        val paragraphComplete: Boolean = false
    )
}

/** Native touch-only hit targets; Glasmio renders the matching visible triangles in the frame layer. */
private class CornerGripView(
    context: Context,
    private val topLeft: Boolean
) : View(context) {
    private val density = resources.displayMetrics.density
    private val hitPath = Path()
    private val hitRegion = Region()
    private val clipRegion = Region()

    init {
        contentDescription = if (topLeft) "拖动移动翻译框" else "拖动调整翻译框大小"
        isClickable = false
        isFocusable = false
        setBackgroundColor(Color.TRANSPARENT)
        setLayerType(View.LAYER_TYPE_NONE, null)
    }

    /** Use the same rounded-triangle path as the visible Glasmio button. */
    fun containsGripTouch(x: Float, y: Float): Boolean {
        if (width <= 0 || height <= 0) return false
        val inset = FRAME_BORDER_INSET_DP * density
        val side = GRIP_VISUAL_SIZE_DP * density * GRIP_TRIANGLE_FRACTION
        val outerRadius = GRIP_OUTER_CORNER_RADIUS_DP * density
        val innerRadius = GRIP_INNER_CORNER_RADIUS_DP * density
        val vertices = if (topLeft) {
            arrayOf(
                PointF(inset, inset),
                PointF(inset + side, inset),
                PointF(inset, inset + side)
            )
        } else {
            val right = width - inset
            val bottom = height - inset
            arrayOf(
                PointF(right, bottom),
                PointF(right - side, bottom),
                PointF(right, bottom - side)
            )
        }
        val radii = floatArrayOf(outerRadius, innerRadius, innerRadius)

        fun pointToward(point: PointF, target: PointF, distance: Float): PointF {
            val dx = target.x - point.x
            val dy = target.y - point.y
            val length = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
            val fraction = (distance / length).coerceIn(0f, 0.45f)
            return PointF(point.x + dx * fraction, point.y + dy * fraction)
        }

        val before = Array(3) { index ->
            pointToward(vertices[index], vertices[(index + 2) % 3], radii[index])
        }
        val after = Array(3) { index ->
            pointToward(vertices[index], vertices[(index + 1) % 3], radii[index])
        }
        hitPath.reset()
        hitPath.moveTo(after[0].x, after[0].y)
        for (index in 1 until 3) {
            hitPath.lineTo(before[index].x, before[index].y)
            hitPath.quadTo(vertices[index].x, vertices[index].y, after[index].x, after[index].y)
        }
        hitPath.lineTo(before[0].x, before[0].y)
        hitPath.quadTo(vertices[0].x, vertices[0].y, after[0].x, after[0].y)
        hitPath.close()

        clipRegion.set(0, 0, width, height)
        hitRegion.setPath(hitPath, clipRegion)
        return hitRegion.contains(x.toInt(), y.toInt())
    }

    /** Convert the small touch-window point into the original 64dp visual tile coordinates. */
    fun visualTouchPosition(x: Float, y: Float): Pair<Float, Float> {
        val visualSize = GRIP_VISUAL_SIZE_DP * density
        val visualOffset = if (topLeft) 0f else (visualSize - width).coerceAtLeast(0f)
        return Pair(
            ((x + visualOffset) / visualSize).coerceIn(0f, 1f),
            ((y + visualOffset) / visualSize).coerceIn(0f, 1f)
        )
    }
}



/** A single, fully in-bounds frame stroke; the transparent centre reveals the translation layer. */
private class FrameDecorationView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
    }
    private val borderRect = RectF()

    init {
        setBackgroundColor(Color.TRANSPARENT)
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun dp(value: Float): Float = value * density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val stroke = dp(FRAME_STROKE_WIDTH_DP)
        val inset = dp(FRAME_BORDER_INSET_DP)
        borderPaint.strokeWidth = stroke
        borderRect.set(inset, inset, width - inset, height - inset)
        val cornerRadius = dp(FRAME_CORNER_RADIUS_DP)
        canvas.drawRoundRect(borderRect, cornerRadius, cornerRadius, borderPaint)
    }
}

/**
 * Glasmio renders only the move/resize triangles. The outer frame stroke remains native.
 * The transparent ComposeView lives inside the transformed frame surface, so the visuals
 * naturally follow the frame during drag and resize previews.
 */
private class GlasmioGripOverlay(context: Context) {
    private val moveGripPressed = mutableStateOf(false)
    private val resizeGripPressed = mutableStateOf(false)

    val view: ComposeView = ComposeView(context).apply {
        setBackgroundColor(Color.TRANSPARENT)
        isClickable = false
        isFocusable = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        setContent {
            Box(Modifier.fillMaxSize()) {
                val moveProgress by animateFloatAsState(
                    targetValue = if (moveGripPressed.value) 1f else 0f,
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
                    label = "move-triangle-press"
                )
                val resizeProgress by animateFloatAsState(
                    targetValue = if (resizeGripPressed.value) 1f else 0f,
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
                    label = "resize-triangle-press"
                )

                val moveShape = remember { RoundedCornerTriangleShape(topLeft = true) }
                val resizeShape = remember { RoundedCornerTriangleShape(topLeft = false) }

                Box(
                    Modifier.align(Alignment.TopStart)
                        .size(GRIP_VISUAL_SIZE_DP.dp)
                        .graphicsLayer {
                            val scale = 1f - moveProgress * 0.045f
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin(0f, 0f)
                        }
                        .triangleGlassFace(moveShape)
                )

                Box(
                    Modifier.align(Alignment.BottomEnd)
                        .size(GRIP_VISUAL_SIZE_DP.dp)
                        .graphicsLayer {
                            val scale = 1f - resizeProgress * 0.045f
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin(1f, 1f)
                        }
                        .triangleGlassFace(resizeShape)
                )
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    fun setGripPressed(
        topLeft: Boolean,
        pressed: Boolean,
        touchX: Float = 0.5f,
        touchY: Float = 0.5f
    ) {
        if (topLeft) {
            moveGripPressed.value = pressed
        } else {
            resizeGripPressed.value = pressed
        }
    }
}

/** Translucent gradient face with one perimeter rim and no internal highlight. */
private fun Modifier.triangleGlassFace(shape: Shape): Modifier =
    background(
        brush = Brush.linearGradient(
            colors = listOf(
                ComposeColor.White.copy(alpha = 0.42f),
                ComposeColor.White.copy(alpha = 0.28f),
                ComposeColor.White.copy(alpha = 0.20f)
            )
        ),
        shape = shape
    ).border(
        width = 0.7.dp,
        brush = Brush.linearGradient(
            colors = listOf(
                ComposeColor.White.copy(alpha = 0.68f),
                ComposeColor.White.copy(alpha = 0.38f),
                ComposeColor.White.copy(alpha = 0.52f)
            )
        ),
        shape = shape
    )

/** Same soft three-corner geometry used by the Glasmio buttons in the original 2.6.0 design. */
private class RoundedCornerTriangleShape(private val topLeft: Boolean) : Shape {
    override fun createOutline(
        size: ComposeSize,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val edgeInset = with(density) { FRAME_BORDER_INSET_DP.dp.toPx() }
        val outerCornerRadius = with(density) { GRIP_OUTER_CORNER_RADIUS_DP.dp.toPx() }
        val innerCornerRadius = with(density) { GRIP_INNER_CORNER_RADIUS_DP.dp.toPx() }
        return Outline.Generic(
            roundedCornerTrianglePath(
                bounds = size,
                side = min(size.width, size.height) * GRIP_TRIANGLE_FRACTION,
                edgeInset = edgeInset,
                topLeft = topLeft,
                outerCornerRadius = outerCornerRadius,
                innerCornerRadius = innerCornerRadius
            )
        )
    }
}

private fun roundedCornerTrianglePath(
    bounds: ComposeSize,
    side: Float,
    edgeInset: Float,
    topLeft: Boolean,
    outerCornerRadius: Float,
    innerCornerRadius: Float
): ComposePath {
    val left = edgeInset
    val top = edgeInset
    val right = (bounds.width - edgeInset).coerceAtLeast(left + 1f)
    val bottom = (bounds.height - edgeInset).coerceAtLeast(top + 1f)
    val limitedSide = side.coerceAtMost(min(right - left, bottom - top))
    val vertices = if (topLeft) {
        listOf(Offset(left, top), Offset(left + limitedSide, top), Offset(left, top + limitedSide))
    } else {
        listOf(
            Offset(right, bottom),
            Offset(right - limitedSide, bottom),
            Offset(right, bottom - limitedSide)
        )
    }
    // The corner touching the frame uses the exact frame radius; the two inward tips
    // use a smaller radius so their rounded transitions do not form a second inset arc.
    val radii = floatArrayOf(
        outerCornerRadius,
        innerCornerRadius,
        innerCornerRadius
    )

    fun pointToward(point: Offset, target: Offset, distance: Float): Offset {
        val dx = target.x - point.x
        val dy = target.y - point.y
        val length = sqrt(dx * dx + dy * dy).coerceAtLeast(1f)
        val fraction = (distance / length).coerceIn(0f, 0.45f)
        return Offset(point.x + dx * fraction, point.y + dy * fraction)
    }

    val before = Array(vertices.size) { index ->
        pointToward(vertices[index], vertices[(index + vertices.size - 1) % vertices.size], radii[index])
    }
    val after = Array(vertices.size) { index ->
        pointToward(vertices[index], vertices[(index + 1) % vertices.size], radii[index])
    }
    return ComposePath().apply {
        moveTo(after[0].x, after[0].y)
        for (index in 1 until vertices.size) {
            lineTo(before[index].x, before[index].y)
            quadraticTo(vertices[index].x, vertices[index].y, after[index].x, after[index].y)
        }
        lineTo(before[0].x, before[0].y)
        quadraticTo(vertices[0].x, vertices[0].y, after[0].x, after[0].y)
        close()
    }
}

/** Required ViewTree lifecycle and saved-state owners for a ComposeView hosted by a Service. */
private class OverlayComposeOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    init {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        lifecycleRegistry.currentState = Lifecycle.State.STARTED
    }

    fun destroy() {
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
    }
}

private data class FrameGeometry(
    val width: Int,
    val height: Int,
    val x: Int,
    val y: Int
)

private data class TranslationFrame(
    val root: FrameLayout,
    val output: FrameLayout,
    val params: WindowManager.LayoutParams,
    val contentSurface: FrameLayout,
    val controlSurface: FrameLayout,
    val rootParams: WindowManager.LayoutParams
)

