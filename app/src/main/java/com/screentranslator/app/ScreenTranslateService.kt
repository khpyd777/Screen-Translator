package com.screentranslator.app

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.text.Layout
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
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
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import com.google.android.gms.tasks.Tasks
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min
import kotlin.math.abs

class ScreenTranslateService : Service() {
    companion object {
        const val ACTION_START = "screen.start"
        const val ACTION_PAUSE = "screen.pause"
        const val ACTION_RESUME = "screen.resume"
        const val ACTION_STOP = "screen.stop"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_DATA = "projectionData"
        const val EXTRA_ONLINE = "online"
        const val EXTRA_SOURCE_JAPANESE = "sourceJapanese"
        const val EXTRA_OPACITY = "opacity"
        private const val CHANNEL = "screen_translator"
        private const val NOTIFICATION_ID = 19
        // Sample screen pixels up to 20 times each second; OCR is event-driven, not periodic.
        private const val FRAME_INTERVAL_MS = 50L
        private const val HIDE_OVERLAY_BEFORE_CAPTURE_MS = 16L
        private const val MAX_BLOCKS_PER_FRAME = 12
        private const val PROCESSING_WATCHDOG_MS = 12_000L
    }

    private lateinit var wm: WindowManager
    private var projection: MediaProjection? = null
    // Translation engine is created when screen capture starts and closed with the service.
    private var engine: TranslatorEngine? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var frame: TranslationFrame? = null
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
    @Volatile private var activeTranslationJob: Job? = null

    private var screenWidth = 0
    private var screenHeight = 0
    private var density = 1f
    private var selectedJapaneseSource = false
    private var latinRecognizer: TextRecognizer? = null
    private var japaneseRecognizer: TextRecognizer? = null
    private var capturePending = false // Accessed only on main thread.
    private var lastCaptureAt = 0L
    @Volatile private var lastPixelHash = Long.MIN_VALUE
    private var lastVisibleFrameHash = Long.MIN_VALUE
    private var pendingVisualChange = false
    private val translationBlockViews = linkedMapOf<String, TextView>()
    private var lastRecognizedSignature: String? = null
    private var activeTranslationSignature: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startCapture(intent)
            ACTION_PAUSE -> paused.set(true)
            ACTION_RESUME -> paused.set(false)
            ACTION_STOP -> stopSelf()
        }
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
        val notification = notificationBuilder
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("屏幕实时翻译器正在运行")
            .setContentText("正在识别自由框内的文字")
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, notification)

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

        val onlineMode = intent.getBooleanExtra(EXTRA_ONLINE, false)
        selectedJapaneseSource = intent.getBooleanExtra(EXTRA_SOURCE_JAPANESE, false)
        engine = TranslatorEngine(onlineMode, this).also { translator ->
            translator.onStatus = { message -> updateHeaderStatus(message) }
        }
        if (!onlineMode) {
            val offlineEngine = engine
            scope.launch(Dispatchers.IO) {
                try {
                    offlineEngine?.warmUp(selectedJapaneseSource)
                    updateHeaderStatus("离线翻译引擎已预热，等待识别到新文字")
                } catch (error: Exception) {
                    Log.w("ScreenTranslator", "Offline translator warm-up failed", error)
                    updateHeaderStatus("离线引擎预热失败：" + (error.message ?: error.javaClass.simpleName))
                }
            }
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
        density = metrics.density

        latinRecognizer = if (selectedJapaneseSource) null
            else TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        japaneseRecognizer = if (selectedJapaneseSource) {
            TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        } else null
        showFrame(intent.getFloatExtra(EXTRA_OPACITY, 0.92f))

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopSelf()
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
    }

    /**
     * Compare the visible frame first. Unchanged frames keep the translation layer on-screen;
     * only a settled visual change or a periodic deep check briefly hides it for clean OCR.
     */
    /**
     * Recognition clock: sample lightweight pixels at 20 Hz. A pixel change schedules
     * OCR; translation is a separate job and never blocks this sampling/recognition loop.
     */
    private fun onFrameAvailable(source: ImageReader) {
        if (capturePending) {
            try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
            return
        }
        if (paused.get() || processing.get()) {
            try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastCaptureAt < FRAME_INTERVAL_MS) {
            try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
            return
        }

        val currentFrame = frame
        if (currentFrame == null || currentFrame.output.width < dp(100) || currentFrame.output.height < dp(80)) {
            try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
            return
        }

        capturePending = true
        val location = IntArray(2)
        currentFrame.output.getLocationOnScreen(location)
        val region = CaptureRegion(
            left = location[0],
            top = location[1],
            width = currentFrame.output.width,
            height = currentFrame.output.height
        )
        val visibleImage = try { source.acquireLatestImage() } catch (error: Exception) {
            Log.e("ScreenTranslator", "Unable to inspect visible screen frame", error)
            null
        }
        if (visibleImage == null) {
            capturePending = false
            return
        }
        lastCaptureAt = now

        scope.launch(Dispatchers.Default) {
            var visibleHash: Long? = null
            try {
                visibleHash = quickFrameHash(visibleImage, region)
            } catch (error: Exception) {
                Log.w("ScreenTranslator", "Fast pixel sampling failed; scheduling OCR", error)
            } finally {
                try { visibleImage.close() } catch (_: Exception) { }
            }

            withContext(Dispatchers.Main.immediate) {
                val hash = visibleHash

                if (hash == null || hash != lastVisibleFrameHash) {
                    if (hash != null) lastVisibleFrameHash = hash
                    pendingVisualChange = true
                }

                if (!pendingVisualChange) {
                    capturePending = false
                    return@withContext
                }

                pendingVisualChange = false
                currentFrame.output.visibility = View.INVISIBLE
                updateHeaderStatus("画面变化 · OCR 文字识别中")

                mainHandler.postDelayed({
                    val cleanImage = try { source.acquireLatestImage() } catch (error: Exception) {
                        Log.e("ScreenTranslator", "Unable to acquire clean screen frame", error)
                        null
                    }
                    currentFrame.output.visibility = View.VISIBLE
                    capturePending = false
                    if (cleanImage == null) {
                        updateHeaderStatus("截图帧暂不可用，等待下一次变化")
                        return@postDelayed
                    }
                    processImage(cleanImage, region)
                }, HIDE_OVERLAY_BEFORE_CAPTURE_MS)
            }
        }
    }

    private fun showFrame(alpha: Float) {
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            clipChildren = false
            clipToPadding = false
        }
        val output = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            clipChildren = false
            clipToPadding = false
        }
        val outputBounds = FrameLayout.LayoutParams(-1, -1).apply {
            topMargin = dp(3)
            bottomMargin = dp(3)
            leftMargin = dp(3)
            rightMargin = dp(3)
        }

        // One animated glass line only; no nested borders or duplicate rims.
        root.addView(output, outputBounds)
        val frameOutline = GlassFrameOutlineView(this).apply {
            isClickable = false
            isFocusable = false
        }
        root.addView(frameOutline, FrameLayout.LayoutParams(-1, -1))

        val initialWidth = (screenWidth * 0.84f).toInt()
        val initialHeight = (screenHeight * 0.46f).toInt().coerceAtLeast(dp(240))
        val initialX = dp(20)
        val frameTop = (screenHeight * 0.18f).toInt()
        val bodyParams = WindowManager.LayoutParams(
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
            this.alpha = alpha.coerceIn(0.45f, 0.92f)
        }

        val eyeControl = EyeControlView(this, initiallyOpen = false)
        val moveLabel = TextView(this).apply {
            text = "调整位置"
            setTextColor(0xFF315D70.toInt())
            textSize = 9f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL or Gravity.LEFT
            includeFontPadding = false
            setPadding(dp(3), 0, dp(8), 0)
            this.alpha = 0f
            visibility = View.GONE
            isClickable = false
            isFocusable = false
        }
        val moveHandle = FrameLayout(this).apply {
            background = glassDrawable(
                intArrayOf(0xEFFFFFFF.toInt(), 0xE6C7EEF0.toInt(), 0xE6A9DCE4.toInt()),
                0xFFFFFFFF.toInt(),
                dp(11).toFloat()
            )
            elevation = dp(5).toFloat()
            this.alpha = 0.92f
            clipChildren = true
            clipToPadding = true
            addView(GlassReflectionView(this@ScreenTranslateService, 11f), FrameLayout.LayoutParams(-1, -1))
            contentDescription = "轻点眼睛展开调整位置；拖动可移动翻译框"
            addView(eyeControl, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.LEFT or Gravity.CENTER_VERTICAL))
            addView(moveLabel, FrameLayout.LayoutParams(-1, -1).apply { leftMargin = dp(25) })
        }
        val headerParams = WindowManager.LayoutParams(
            dp(24), dp(24),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            this.x = initialX + dp(2)
            this.y = frameTop + dp(2)
            this.alpha = 1f
        }

        val resize = FrameLayout(this).apply {
            background = glassDrawable(
                intArrayOf(0x66FFFFFF, 0x4477C7D6, 0x556DC5D2),
                0x88FFFFFF.toInt(),
                dp(11).toFloat()
            )
            elevation = dp(5).toFloat()
            this.alpha = 0.50f
            clipChildren = true
            clipToPadding = true
            addView(GlassReflectionView(this@ScreenTranslateService, 11f), FrameLayout.LayoutParams(-1, -1))
            addView(TextView(this@ScreenTranslateService).apply {
                text = "↘"
                setTextColor(0xFF315D70.toInt())
                textSize = 9.5f
                typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                gravity = Gravity.CENTER
                includeFontPadding = false
                isClickable = false
                isFocusable = false
                contentDescription = "拖动调整翻译框大小"
            }, FrameLayout.LayoutParams(-1, -1))
        }
        val resizeParams = WindowManager.LayoutParams(
            dp(24), dp(24),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            this.x = initialX + initialWidth - dp(27)
            this.y = frameTop + initialHeight - dp(27)
            this.alpha = 1f
        }

        var moveExpanded = false
        var moveWidthAnimator: ValueAnimator? = null
        fun setMoveExpanded(expanded: Boolean) {
            if (moveExpanded == expanded) return
            moveExpanded = expanded
            eyeControl.setEyeOpen(expanded)
            if (expanded) {
                moveLabel.visibility = View.VISIBLE
                moveLabel.animate().cancel()
                moveLabel.animate().alpha(1f).setDuration(130L).start()
            } else {
                moveLabel.animate().cancel()
                moveLabel.animate().alpha(0f).setDuration(110L).withEndAction {
                    if (!moveExpanded) moveLabel.visibility = View.GONE
                }.start()
            }
            moveWidthAnimator?.cancel()
            val targetWidth = if (expanded) dp(96) else dp(24)
            moveWidthAnimator = ValueAnimator.ofInt(headerParams.width, targetWidth).apply {
                duration = 190L
                interpolator = OvershootInterpolator(0.8f)
                addUpdateListener { animator ->
                    headerParams.width = animator.animatedValue as Int
                    try { wm.updateViewLayout(moveHandle, headerParams) } catch (_: Exception) { }
                }
                start()
            }
        }

        applyGlassBlur(headerParams, 18)
        applyGlassBlur(resizeParams, 18)
        installMoveDrag(moveHandle, root, bodyParams, moveHandle, headerParams, resize, resizeParams) {
            setMoveExpanded(!moveExpanded)
        }
        installResizeDrag(resize, root, bodyParams, moveHandle, headerParams, resizeParams)
        overlay = root
        headerOverlay = moveHandle
        resizeOverlay = resize
        frame = TranslationFrame(root, output, bodyParams)
        try {
            wm.addView(root, bodyParams)
            wm.addView(moveHandle, headerParams)
            wm.addView(resize, resizeParams)
            updateHeaderStatus("识别系统已启动；移动手柄可拖动，右下角可缩放")
        } catch (error: Exception) {
            Log.e("ScreenTranslator", "Unable to add overlay windows", error)
            try { wm.removeView(root) } catch (_: Exception) { }
            try { wm.removeView(moveHandle) } catch (_: Exception) { }
            try { wm.removeView(resize) } catch (_: Exception) { }
            stopSelf()
        }
    }

    private fun applyGlassBlur(params: WindowManager.LayoutParams, radiusDp: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                if (wm.isCrossWindowBlurEnabled) {
                    params.flags = params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                    params.setBlurBehindRadius(dp(radiusDp))
                }
            } catch (error: Exception) {
                Log.w("ScreenTranslator", "Cross-window blur unavailable; using reflective glass fallback", error)
            }
        }
    }

    private fun glassDrawable(colors: IntArray, strokeColor: Int, radius: Float): GradientDrawable {
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = radius
            setStroke(dp(1), strokeColor)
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
                .setContentTitle("屏幕实时翻译器正在运行")
                .setContentText(message.take(90))
                .setOngoing(true)
                .build()
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) update.run() else mainHandler.post(update)
    }

    private fun animateSlimePress(view: View, pressed: Boolean) {
        view.animate().cancel()
        if (pressed) {
            view.animate()
                .scaleX(0.82f)
                .scaleY(1.16f)
                .alpha(0.82f)
                .setDuration(105L)
                .setInterpolator(OvershootInterpolator(1.8f))
                .start()
        } else {
            view.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(0.92f)
                .setDuration(280L)
                .setInterpolator(OvershootInterpolator(2.8f))
                .start()
        }
    }

    /** Geometry changes invalidate old OCR/results and clear translated labels immediately. */
    private fun invalidateGeometryCapture() {
        translationGeneration.incrementAndGet()
        activeTranslationJob?.cancel()
        activeTranslationJob = null
        activeTranslationSignature = null
        lastVisibleFrameHash = Long.MIN_VALUE
        lastPixelHash = Long.MIN_VALUE
        lastRecognizedSignature = null
        pendingVisualChange = true
        clearTranslationOverlay()
    }

    private fun installMoveDrag(
        handle: View,
        body: View,
        bodyParams: WindowManager.LayoutParams,
        header: View,
        headerParams: WindowManager.LayoutParams,
        resizeHandle: View,
        resizeParams: WindowManager.LayoutParams,
        onEyeToggle: () -> Unit
    ) {
        var downX = 0f
        var downY = 0f
        var downLocalX = 0f
        var startBodyX = 0
        var startBodyY = 0
        var dragging = false
        var layoutUpdatePosted = false

        // Coalesce the three window updates to one display frame, using the latest coordinates.
        fun scheduleLayoutUpdate() {
            if (layoutUpdatePosted) return
            layoutUpdatePosted = true
            body.postOnAnimation {
                layoutUpdatePosted = false
                try { wm.updateViewLayout(body, bodyParams) } catch (_: Exception) { }
                try { wm.updateViewLayout(header, headerParams) } catch (_: Exception) { }
                try { wm.updateViewLayout(resizeHandle, resizeParams) } catch (_: Exception) { }
            }
        }

        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    downLocalX = event.x
                    startBodyX = bodyParams.x
                    startBodyY = bodyParams.y
                    dragging = false
                    animateSlimePress(handle, true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (!dragging && (abs(dx) > dp(5) || abs(dy) > dp(5))) {
                        dragging = true
                        invalidateGeometryCapture()
                        // Release the squashed button as soon as the gesture becomes a drag.
                        animateSlimePress(handle, false)
                    }
                    if (dragging) {
                        bodyParams.x = (startBodyX + dx).coerceIn(0, max(0, screenWidth - bodyParams.width))
                        bodyParams.y = (startBodyY + dy).coerceIn(dp(44), max(dp(44), screenHeight - dp(90)))
                        headerParams.x = bodyParams.x + dp(2)
                        headerParams.y = bodyParams.y + dp(2)
                        resizeParams.x = bodyParams.x + bodyParams.width - resizeParams.width - dp(2)
                        resizeParams.y = bodyParams.y + bodyParams.height - resizeParams.height - dp(2)
                        scheduleLayoutUpdate()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    animateSlimePress(handle, false)
                    if (!dragging && downLocalX <= dp(24)) onEyeToggle()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    animateSlimePress(handle, false)
                    true
                }
                else -> true
            }
        }
    }

    private fun installResizeDrag(
        handle: View,
        body: View,
        bodyParams: WindowManager.LayoutParams,
        header: View,
        headerParams: WindowManager.LayoutParams,
        resizeParams: WindowManager.LayoutParams
    ) {
        var downX = 0f
        var downY = 0f
        var startW = 0
        var startH = 0
        var dragging = false
        var layoutUpdatePosted = false

        fun scheduleLayoutUpdate() {
            if (layoutUpdatePosted) return
            layoutUpdatePosted = true
            body.postOnAnimation {
                layoutUpdatePosted = false
                try { wm.updateViewLayout(body, bodyParams) } catch (_: Exception) { }
                try { wm.updateViewLayout(header, headerParams) } catch (_: Exception) { }
                try { wm.updateViewLayout(handle, resizeParams) } catch (_: Exception) { }
            }
        }

        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startW = bodyParams.width
                    startH = bodyParams.height
                    dragging = false
                    animateSlimePress(handle, true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (!dragging && (abs(dx) > dp(3) || abs(dy) > dp(3))) {
                        dragging = true
                        invalidateGeometryCapture()
                        animateSlimePress(handle, false)
                    }
                    if (dragging) {
                        val maxWidth = (screenWidth - bodyParams.x).coerceAtLeast(dp(190))
                        bodyParams.width = (startW + dx).coerceIn(dp(190), maxWidth)
                        val maxBodyHeight = (screenHeight - bodyParams.y).coerceAtLeast(dp(150))
                        bodyParams.height = (startH + dy).coerceIn(dp(150), maxBodyHeight)
                        headerParams.x = bodyParams.x + dp(2)
                        headerParams.y = bodyParams.y + dp(2)
                        resizeParams.x = bodyParams.x + bodyParams.width - resizeParams.width - dp(2)
                        resizeParams.y = bodyParams.y + bodyParams.height - resizeParams.height - dp(2)
                        scheduleLayoutUpdate()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    animateSlimePress(handle, false)
                    true
                }
                else -> true
            }
        }
    }

    private fun processImage(image: Image, region: CaptureRegion) {
        if (paused.get() || !processing.compareAndSet(false, true)) {
            image.close()
            return
        }
        val generation = processingGeneration.incrementAndGet()
        val watchdog = Runnable {
            if (processingGeneration.compareAndSet(generation, generation + 1L)) {
                capturePending = false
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
            try {
                crop = imageToCropBitmap(image, region)
            } catch (error: Exception) {
                Log.e("ScreenTranslator", "Screen crop failed: region=$region image=${image.width}x${image.height}", error)
                updateHeaderStatus("截图区域异常，正在重试")
            } finally {
                try { image.close() } catch (_: Exception) { }
            }

            val cropped = crop
            if (cropped == null || cropped.width < 80 || cropped.height < 60) {
                cropped?.recycle()
                finishProcessing(cropped, generation)
                updateHeaderStatus("截图区域太小，请放大自由框")
                return@launch
            }

            val pixelHash = quickFrameHash(cropped)
            if (pixelHash == lastPixelHash) {
                finishProcessing(cropped, generation)
                return@launch
            }
            lastPixelHash = pixelHash
            updateHeaderStatus("正在识别文字")
            withContext(Dispatchers.Main.immediate) {
                if (processingGeneration.get() == generation) recognizeCrop(cropped, generation)
                else finishProcessing(cropped, generation)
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

    /** Cheap sampled hash: unchanged pages skip OCR entirely. */
    private fun quickFrameHash(bitmap: Bitmap): Long {
        val columns = 24
        val rows = 24
        val stepX = max(1, bitmap.width / columns)
        val stepY = max(1, bitmap.height / rows)
        var hash = 1125899906842597L
        var y = stepY / 2
        while (y < bitmap.height) {
            var x = stepX / 2
            while (x < bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                val quantized = ((Color.red(pixel) shr 4) shl 8) or
                    ((Color.green(pixel) shr 4) shl 4) or
                    (Color.blue(pixel) shr 4)
                hash = hash * 31L + quantized
                x += stepX
            }
            y += stepY
        }
        return hash
    }

    private fun recognizeCrop(crop: Bitmap, generation: Long) {
        if (processingGeneration.get() != generation) {
            finishProcessing(crop, generation)
            return
        }
        val latin = latinRecognizer
        val japanese = japaneseRecognizer
        if (latin == null && japanese == null) {
            updateHeaderStatus("OCR 引擎未初始化")
            lastPixelHash = Long.MIN_VALUE
            finishProcessing(crop, generation)
            return
        }

        val input = try { InputImage.fromBitmap(crop, 0) } catch (error: Exception) {
            Log.e("ScreenTranslator", "Cannot create ML Kit input image", error)
            updateHeaderStatus("图像转换失败")
            lastPixelHash = Long.MIN_VALUE
            finishProcessing(crop, generation)
            return
        }
        val latinTask = if (!selectedJapaneseSource) {
            try { latin?.process(input) } catch (error: Exception) {
                Log.e("ScreenTranslator", "English OCR could not start", error)
                null
            }
        } else null
        val japaneseTask = if (selectedJapaneseSource) {
            try { japanese?.process(input) } catch (error: Exception) {
                Log.e("ScreenTranslator", "Japanese OCR could not start", error)
                null
            }
        } else null
        val tasks = listOfNotNull(latinTask, japaneseTask)
        if (tasks.isEmpty()) {
            updateHeaderStatus("OCR 模型无法启动")
            lastPixelHash = Long.MIN_VALUE
            finishProcessing(crop, generation)
            return
        }
        Tasks.whenAllComplete(tasks).addOnCompleteListener {
            if (processingGeneration.get() != generation) {
                finishProcessing(crop, generation)
                return@addOnCompleteListener
            }
            try {
                val availableResults = buildList {
                    if (!selectedJapaneseSource && latinTask?.isSuccessful == true) {
                        add(latinTask.result to false)
                    }
                    if (selectedJapaneseSource && japaneseTask?.isSuccessful == true) {
                        add(japaneseTask.result to true)
                    }
                }
                if (availableResults.isEmpty()) {
                    Log.w("ScreenTranslator", "Selected OCR recognizer failed")
                    updateHeaderStatus(if (selectedJapaneseSource) "日文识别失败，稍后重试" else "英文识别失败，稍后重试")
                    lastPixelHash = Long.MIN_VALUE
                    finishProcessing(crop, generation)
                    return@addOnCompleteListener
                }
                translateBlocks(crop, availableResults, generation)
            } catch (error: Exception) {
                Log.e("ScreenTranslator", "OCR result handling failed", error)
                updateHeaderStatus("OCR 处理失败，正在重试")
                lastPixelHash = Long.MIN_VALUE
                finishProcessing(crop, generation)
            }
        }
    }

    /** Fuse the two OCR recognizers by region and language instead of showing both copies. */
    /**
     * OCR stage ends as soon as text/positions are resolved. Translation runs under its
     * own generation/job and cannot block the next recognition cycle.
     */
    private fun translateBlocks(crop: Bitmap, results: List<Pair<Text, Boolean>>, generation: Long) {
        if (processingGeneration.get() != generation) {
            finishProcessing(crop, generation)
            return
        }
        val rawCandidates = results.flatMap { (result, fromJapaneseRecognizer) ->
            result.textBlocks.mapNotNull { block ->
                val bounds = block.boundingBox ?: return@mapNotNull null
                val lineTexts = block.lines.map { it.text.trim() }.filter { it.isNotBlank() }
                if (lineTexts.isEmpty()) return@mapNotNull null
                // The user explicitly selected the source language before starting capture.
                // Do not classify/detect language in the OCR stage.
                val japaneseBlock = selectedJapaneseSource
                val value = lineTexts.joinToString(if (selectedJapaneseSource) "" else " ").trim()
                val meaningfulChars = value.count {
                    it.isLetterOrDigit() || isJapaneseKana(it) || it.code in 0x4E00..0x9FFF
                }
                val digitCount = value.count { it.isDigit() }
                if (value.length < 2 || meaningfulChars < 2 ||
                    (digitCount >= 7 && digitCount.toFloat() / meaningfulChars.coerceAtLeast(1) > 0.82f) ||
                    bounds.width() < dp(16) || bounds.height() < dp(8)
                ) {
                    null
                } else {
                    BlockItem(
                        bounds = Rect(bounds),
                        text = value,
                        lineCount = lineTexts.size,
                        japaneseSource = japaneseBlock,
                        fromJapaneseRecognizer = fromJapaneseRecognizer
                    )
                }
            }
        }

        val uniqueCandidates = mutableListOf<BlockItem>()
        rawCandidates.sortedByDescending { candidateQuality(it) }.forEach { candidate ->
            val overlapIndex = uniqueCandidates.indexOfFirst { existing ->
                overlapRatio(candidate.bounds, existing.bounds) > 0.30f
            }
            if (overlapIndex < 0) uniqueCandidates.add(candidate)
            else if (candidateQuality(candidate) > candidateQuality(uniqueCandidates[overlapIndex])) {
                uniqueCandidates[overlapIndex] = candidate
            }
        }
        val candidates = uniqueCandidates
            .sortedByDescending { candidateQuality(it) }
            .take(MAX_BLOCKS_PER_FRAME)
            .sortedWith(compareBy<BlockItem> { it.bounds.top }.thenBy { it.bounds.left })

        if (candidates.isEmpty()) {
            translationGeneration.incrementAndGet()
            activeTranslationJob?.cancel()
            activeTranslationJob = null
            activeTranslationSignature = null
            lastRecognizedSignature = null
            clearTranslationOverlay()
            updateHeaderStatus("OCR 未找到原文字，已立即清除旧译文")
            finishProcessing(crop, generation)
            return
        }

        // The signature tracks language, text and coarse block geometry, not raw pixel animation.
        val signature = candidates.joinToString(separator = "|") { item ->
            val cell = dp(12).coerceAtLeast(1)
            (if (item.japaneseSource) "ja:" else "en:") +
                (item.bounds.left / cell) + ":" + (item.bounds.top / cell) + ":" +
                (item.bounds.width() / cell) + ":" + (item.bounds.height() / cell) + ":" +
                item.text
        }
        val textChanged = signature != lastRecognizedSignature
        if (textChanged) {
            lastRecognizedSignature = signature
            translationGeneration.incrementAndGet()
            activeTranslationJob?.cancel()
            activeTranslationJob = null
            activeTranslationSignature = null
            // Old Chinese is removed synchronously before a new translation request starts.
            clearTranslationOverlay()
            updateHeaderStatus("识别到文字变化 · 旧译文已清除 · 正在翻译新文字")
        }

        val requestId = translationGeneration.get()
        val keepKeys = candidates.map { blockViewKey(it) }.toSet()
        val cachedItems = candidates.mapNotNull { item ->
            val key = (if (item.japaneseSource) "ja:" else "en:") + item.text
            val value = translationCache[key]?.trim().orEmpty()
            if (value.isNotBlank() && !value.equals(item.text, ignoreCase = true)) {
                item.copy(translated = value)
            } else null
        }
        val cachedKeys = cachedItems.map {
            (if (it.japaneseSource) "ja:" else "en:") + it.text
        }.toSet()
        val missingItems = candidates.filter { item ->
            val key = (if (item.japaneseSource) "ja:" else "en:") + item.text
            key !in cachedKeys
        }

        if (cachedItems.isNotEmpty()) renderTranslations(crop, cachedItems)

        if (missingItems.isEmpty()) {
            pruneTranslationViews(keepKeys)
            updateHeaderStatus(if (textChanged) "已从本地译文缓存即时显示中文" else "文字未变 · 复用译文缓存")
            finishProcessing(crop, generation)
            return
        }

        if (activeTranslationSignature == signature && activeTranslationJob?.isActive == true) {
            finishProcessing(crop, generation)
            return
        }

        activeTranslationSignature = signature
        updateHeaderStatus("OCR 已完成 · 本地翻译开始逐段处理，完成一段就显示一段")
        activeTranslationJob = scope.launch {
            val translatedItems = mutableListOf<BlockItem>()
            try {
                for ((index, item) in missingItems.withIndex()) {
                    if (requestId != translationGeneration.get()) return@launch
                    try {
                        val key = (if (item.japaneseSource) "ja:" else "en:") + item.text
                        val activeEngine = engine
                            ?: throw IllegalStateException("翻译引擎未初始化")
                        val value = withContext(Dispatchers.IO) {
                            activeEngine.translate(item.text, item.japaneseSource).trim()
                        }

                        if (requestId != translationGeneration.get()) return@launch
                        if (value.isNotBlank() && !value.equals(item.text, ignoreCase = true)) {
                            translationCache[key] = value
                            if (translationCache.size > 600) {
                                translationCache.keys.firstOrNull()?.let { translationCache.remove(it) }
                            }
                            translatedItems += item.copy(translated = value)

                            // Render each paragraph immediately; slow offline inference no longer
                            // leaves the whole translation frame blank until every block finishes.
                            val partialItems = (cachedItems + translatedItems)
                                .sortedWith(compareBy<BlockItem> { it.bounds.top }.thenBy { it.bounds.left })
                            renderTranslations(crop, partialItems)
                            pruneTranslationViews(keepKeys)
                            updateHeaderStatus(
                                "本地翻译处理中 · 已显示 ${translatedItems.size}/${missingItems.size} 段中文"
                            )
                        } else {
                            updateHeaderStatus("本地翻译处理中 · 第 ${index + 1} 段暂未返回有效中文")
                        }
                    } catch (error: Exception) {
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        Log.w("ScreenTranslator", "Paragraph ${index + 1} translation failed: " + item.text, error)
                        if (requestId == translationGeneration.get()) {
                            updateHeaderStatus("第 ${index + 1} 段翻译失败，继续处理其他文字")
                        }
                    }
                }

                if (requestId != translationGeneration.get()) return@launch
                val allTranslated = (cachedItems + translatedItems)
                    .sortedWith(compareBy<BlockItem> { it.bounds.top }.thenBy { it.bounds.left })
                if (allTranslated.isNotEmpty()) {
                    renderTranslations(crop, allTranslated)
                    pruneTranslationViews(keepKeys)
                    updateHeaderStatus("翻译完成 · " + allTranslated.size + " 段中文已更新")
                } else {
                    updateHeaderStatus("新文字已识别，但本地翻译未返回有效中文；请检查模型状态")
                    Log.w("ScreenTranslator", "Translation returned no usable text for new OCR signature")
                }
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                Log.e("ScreenTranslator", "Translation pipeline failed", error)
                if (requestId == translationGeneration.get()) {
                    updateHeaderStatus("新文字已识别；翻译失败：" + (error.message ?: error.javaClass.simpleName))
                }
            } finally {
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

    /** Reuse one TextView per language/position so an updated OCR string never flashes a replacement view. */
    private fun renderTranslations(crop: Bitmap, items: List<BlockItem>) {
        val output = frame?.output ?: return
        val visibleItems = items
            .filter { it.translated.isNotBlank() && !it.translated.equals(it.text, ignoreCase = true) }
            .sortedWith(compareBy<BlockItem> { it.bounds.top }.thenBy { it.bounds.left })
        if (visibleItems.isEmpty()) return

        visibleItems.forEach { item ->
            val box = Rect(item.bounds).apply {
                left = left.coerceIn(0, crop.width - 1)
                top = top.coerceIn(0, crop.height - 1)
                right = right.coerceIn(left + 1, crop.width)
                bottom = bottom.coerceIn(top + 1, crop.height)
            }
            val key = blockViewKey(item)
            val existing = translationBlockViews[key]
            val label = existing ?: TextView(this).apply {
                includeFontPadding = false
                gravity = Gravity.TOP or Gravity.START
                maxLines = 6
                ellipsize = android.text.TextUtils.TruncateAt.END
                setHorizontallyScrolling(false)
                setLineSpacing(dp(1).toFloat(), 1.04f)
                breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
                hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                setPadding(dp(5), dp(3), dp(5), dp(3))
                elevation = dp(2).toFloat()
                contentDescription = "中文译文"
            }.also {
                translationBlockViews[key] = it
                output.addView(it)
            }

            val translatedText = item.translated.trim()
            if (label.text.toString() != translatedText) label.text = translatedText
            val backgroundColor = estimateBackground(crop, box)
            val previousColor = label.tag as? Int
            if (previousColor == null || colorDistance(previousColor, backgroundColor) > 24) {
                label.setTextColor(contrastText(backgroundColor))
                label.background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(
                        withAlpha(Color.WHITE, 0xE8),
                        withAlpha(backgroundColor, 0xD8),
                        withAlpha(Color.WHITE, 0xD2)
                    )
                ).apply {
                    cornerRadius = dp(7).toFloat()
                    setStroke(dp(1), withAlpha(Color.WHITE, 0x72))
                }
                label.tag = backgroundColor
            }
            label.setShadowLayer(dp(1).toFloat(), 0f, dp(1).toFloat(), 0x44000000)

            val sourceLineHeight = (box.height() / item.lineCount.coerceAtLeast(1)).toFloat() / density
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, (sourceLineHeight * 0.88f).coerceIn(9f, 18f))
            val availableWidth = (crop.width - box.left).coerceAtLeast(dp(48))
            val desiredWidth = (box.width() + dp(12)).coerceAtLeast(dp(48))
            val params = (label.layoutParams as? FrameLayout.LayoutParams)
                ?: FrameLayout.LayoutParams(desiredWidth, FrameLayout.LayoutParams.WRAP_CONTENT)
            params.width = desiredWidth.coerceAtMost(availableWidth)
            params.height = FrameLayout.LayoutParams.WRAP_CONTENT
            if (existing == null) {
                params.leftMargin = box.left
                params.topMargin = box.top
            } else {
                params.leftMargin += ((box.left - params.leftMargin) * 0.35f).toInt()
                params.topMargin += ((box.top - params.topMargin) * 0.35f).toInt()
            }
            label.layoutParams = params
        }

        if (output.visibility != View.VISIBLE) output.visibility = View.VISIBLE
        output.invalidate()
        Log.i("ScreenTranslator", "Updated " + visibleItems.size + " stable Chinese paragraph views")
    }

    private fun blockViewKey(item: BlockItem): String {
        val language = if (item.japaneseSource) "ja" else "en"
        val cell = dp(12).coerceAtLeast(1)
        return language + ":" + (item.bounds.left / cell) + ":" + (item.bounds.top / cell)
    }

    private fun pruneTranslationViews(keepKeys: Set<String>) {
        val output = frame?.output ?: return
        val stale = translationBlockViews.keys.filterNot { it in keepKeys }
        stale.forEach { key ->
            translationBlockViews.remove(key)?.let { output.removeView(it) }
        }
        output.invalidate()
    }

    private fun clearTranslationOverlay() {
        val output = frame?.output ?: return
        translationBlockViews.values.toList().forEach { output.removeView(it) }
        translationBlockViews.clear()
        output.invalidate()
    }

    private fun colorDistance(first: Int, second: Int): Int =
        abs(Color.red(first) - Color.red(second)) +
            abs(Color.green(first) - Color.green(second)) +
            abs(Color.blue(first) - Color.blue(second))

    /** Sample the border around a text block; using a median reduces contamination by glyph pixels. */
    private fun estimateBackground(bitmap: Bitmap, rect: Rect): Int {
        val samples = ArrayList<Int>(24)
        val stepX = max(1, rect.width() / 6)
        val stepY = max(1, rect.height() / 4)
        for (x in rect.left until rect.right step stepX) {
            val top = (rect.top - dp(3)).coerceIn(0, bitmap.height - 1)
            val bottom = (rect.bottom + dp(3)).coerceIn(0, bitmap.height - 1)
            samples.add(bitmap.getPixel(x.coerceIn(0, bitmap.width - 1), top))
            samples.add(bitmap.getPixel(x.coerceIn(0, bitmap.width - 1), bottom))
        }
        for (y in rect.top until rect.bottom step stepY) {
            val left = (rect.left - dp(3)).coerceIn(0, bitmap.width - 1)
            val right = (rect.right + dp(3)).coerceIn(0, bitmap.width - 1)
            samples.add(bitmap.getPixel(left, y.coerceIn(0, bitmap.height - 1)))
            samples.add(bitmap.getPixel(right, y.coerceIn(0, bitmap.height - 1)))
        }
        if (samples.isEmpty()) return Color.WHITE
        fun median(channel: (Int) -> Int): Int = samples.map { color -> channel(color) }.sorted()[samples.size / 2]
        val r = median { Color.red(it) }
        val g = median { Color.green(it) }
        val b = median { Color.blue(it) }
        return Color.rgb(r, g, b)
    }

    private fun withAlpha(color: Int, alpha: Int): Int = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    private fun contrastText(background: Int): Int {
        val luminance = 0.299 * Color.red(background) + 0.587 * Color.green(background) + 0.114 * Color.blue(background)
        return if (luminance < 138) Color.WHITE else Color.rgb(24, 30, 44)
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
                    Log.w("ScreenTranslator", "Offline engine close failed", error)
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
        super.onDestroy()
    }

    private data class CaptureRegion(val left: Int, val top: Int, val width: Int, val height: Int)
    private data class BlockItem(
        val bounds: Rect,
        val text: String,
        val lineCount: Int,
        val translated: String = "",
        val japaneseSource: Boolean = false,
        val fromJapaneseRecognizer: Boolean = false
    )
}

/** Soft breathing corner reflection; there is no travelling horizontal light strip. */
private class GlassReflectionView(context: Context, cornerRadiusDp: Float = 28f) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = android.graphics.Path()
    private var intensity = 0.18f
    private var animator: ValueAnimator? = null
    private val radius = cornerRadiusDp * resources.displayMetrics.density

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator = ValueAnimator.ofFloat(0.14f, 0.34f).apply {
            duration = 2600L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = LinearInterpolator()
            addUpdateListener {
                intensity = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        path.reset()
        path.addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, android.graphics.Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(path)
        paint.shader = RadialGradient(
            width * 0.16f,
            height * 0.08f,
            max(width, height) * 0.95f,
            intArrayOf(0x88FFFFFF.toInt(), 0x2D9EEAFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.38f, 1f),
            Shader.TileMode.CLAMP
        )
        paint.alpha = (intensity * 255f).toInt().coerceIn(0, 255)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
        paint.alpha = 255
        paint.shader = null
        canvas.restoreToCount(save)
    }
}

/** Single animated glass light-line; intentionally no inner or duplicate outline. */
private class GlassFrameOutlineView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val bounds = RectF()
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.25f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var animator: ValueAnimator? = null
    private var intensity = 0.48f

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator = ValueAnimator.ofFloat(0.28f, 0.78f).apply {
            duration = 2300L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = LinearInterpolator()
            addUpdateListener {
                intensity = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val inset = 1.5f * density
        bounds.set(inset, inset, width - inset, height - inset)
        linePaint.alpha = (95f + intensity * 130f).toInt().coerceIn(0, 255)
        linePaint.shader = LinearGradient(
            0f,
            0f,
            width.toFloat(),
            height.toFloat(),
            intArrayOf(0xCFFFFFFF.toInt(), 0xAA8DE7E6.toInt(), 0x88A8D5FF.toInt(), 0xCFFFFFFF.toInt()),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(bounds, 14f * density, 14f * density, linePaint)
        linePaint.shader = null
        linePaint.alpha = 255
    }
}

data class TranslationFrame(
    val root: FrameLayout,
    val output: FrameLayout,
    val params: WindowManager.LayoutParams
)


/** Compact eye glyph stays visible when the move label is collapsed. */
private class EyeControlView(
    context: Context,
    initiallyOpen: Boolean
) : View(context) {
    private val density = resources.displayMetrics.density
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF7FCFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.05f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val pupilPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF7FCFF.toInt()
        style = Paint.Style.FILL
    }
    private val path = Path()
    private var eyeOpen = initiallyOpen

    init {
        // The parent glass capsule owns touch handling so a drag beginning on the eye can move the frame.
        isClickable = false
        isFocusable = false
        contentDescription = if (initiallyOpen) "收起调整位置手柄" else "展开调整位置手柄"
    }

    fun setEyeOpen(open: Boolean) {
        eyeOpen = open
        contentDescription = if (open) "收起调整位置手柄" else "展开调整位置手柄"
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val halfWidth = 5.2f * density
        val halfHeight = 3.2f * density
        path.reset()
        path.moveTo(cx - halfWidth, cy)
        path.cubicTo(cx - halfWidth * 0.45f, cy - halfHeight * 1.35f, cx + halfWidth * 0.45f, cy - halfHeight * 1.35f, cx + halfWidth, cy)
        path.cubicTo(cx + halfWidth * 0.45f, cy + halfHeight * 1.35f, cx - halfWidth * 0.45f, cy + halfHeight * 1.35f, cx - halfWidth, cy)
        canvas.drawPath(path, eyePaint)
        if (eyeOpen) {
            canvas.drawCircle(cx, cy, 1.4f * density, pupilPaint)
        } else {
            canvas.drawLine(cx - 6f * density, cy + 5.5f * density, cx + 6f * density, cy - 5.5f * density, eyePaint)
        }
    }
}
