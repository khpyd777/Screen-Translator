package com.screentranslator.app

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

class ScreenTranslateService : Service() {
    companion object {
        const val ACTION_START = "screen.start"
        const val ACTION_PAUSE = "screen.pause"
        const val ACTION_RESUME = "screen.resume"
        const val ACTION_STOP = "screen.stop"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_DATA = "projectionData"
        const val EXTRA_ONLINE = "online"
        const val EXTRA_OPACITY = "opacity"
        private const val CHANNEL = "screen_translator"
        private const val NOTIFICATION_ID = 19
        private const val FRAME_INTERVAL_MS = 2000L
        private const val HIDE_OVERLAY_BEFORE_CAPTURE_MS = 72L
        private const val MAX_PARALLEL_TRANSLATIONS = 4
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
    private var headerStatusText: TextView? = null
    private var resizeOverlay: TextView? = null
    private val paused = AtomicBoolean(false)
    private val processing = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val translationSlots = Semaphore(MAX_PARALLEL_TRANSLATIONS)
    private val translationCache = ConcurrentHashMap<String, String>()

    private var screenWidth = 0
    private var screenHeight = 0
    private var density = 1f
    private var latinRecognizer: TextRecognizer? = null
    private var japaneseRecognizer: TextRecognizer? = null
    private var capturePending = false // Accessed only on main thread.
    private var lastCaptureAt = 0L
    private var lastPixelHash = Long.MIN_VALUE
    private var lastOcrAttemptAt = 0L
    private var lastFingerprint = ""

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
        engine = TranslatorEngine(onlineMode).also { translator ->
            translator.onStatus = { message -> updateHeaderStatus(message) }
        }
        updateHeaderStatus("只识别自由框内部 · 自动判断英语 / 日语")
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        density = metrics.density

        latinRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        japaneseRecognizer = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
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
     * The translation layer is hidden very briefly before taking each frame.
     * This prevents the next OCR pass from recognizing the app's own translated text.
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
            updateHeaderStatus("识别区域尚未就绪")
            return
        }

        capturePending = true
        // Drain the frame that triggered the callback, hide our own patches, then
        // take the next compositor frame so OCR does not read the translated text.
        try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
        currentFrame.output.visibility = View.INVISIBLE
        updateHeaderStatus("正在截取自由框内部")

        mainHandler.postDelayed({
            val cleanImage = try { source.acquireLatestImage() } catch (error: Exception) {
                Log.e("ScreenTranslator", "Unable to acquire screen frame", error)
                null
            }
            currentFrame.output.visibility = View.VISIBLE
            capturePending = false
            if (cleanImage == null) {
                updateHeaderStatus("屏幕帧为空，正在重试")
                return@postDelayed
            }

            val location = IntArray(2)
            currentFrame.output.getLocationOnScreen(location)
            val region = CaptureRegion(
                left = location[0],
                top = location[1],
                width = currentFrame.output.width,
                height = currentFrame.output.height
            )
            lastCaptureAt = SystemClock.elapsedRealtime()
            processImage(cleanImage, region)
        }, HIDE_OVERLAY_BEFORE_CAPTURE_MS)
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
        val resize = TextView(this).apply {
            text = "◢"
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            background = glassDrawable(
                intArrayOf(0xE8FFFFFF.toInt(), 0xB7D9E3FF.toInt(), 0xD6BFCBFF.toInt()),
                0xF2FFFFFF.toInt(), dp(13).toFloat()
            )
            elevation = dp(14).toFloat()
        }
        val outputBounds = FrameLayout.LayoutParams(-1, -1).apply {
            bottomMargin = dp(34)
            leftMargin = dp(3)
            rightMargin = dp(3)
        }
        root.addView(output, outputBounds)
        // Bright reflective frame: it marks the exact OCR crop and visually reads as glass.
        // The body window is NOT_TOUCHABLE, so this outline does not block the app below.
        val frameOutline = GlassFrameOutlineView(this).apply {
            isClickable = false
            isFocusable = false
        }
        root.addView(frameOutline, FrameLayout.LayoutParams(-1, -1).apply {
            bottomMargin = dp(34)
            leftMargin = dp(3)
            rightMargin = dp(3)
        })

        val initialWidth = (screenWidth * 0.84f).toInt()
        val headerHeight = dp(56)
        val initialHeight = (screenHeight * 0.46f).toInt()
        val initialX = dp(20)
        val headerTop = (screenHeight * 0.18f).toInt()
        val bodyParams = WindowManager.LayoutParams(
            initialWidth,
            (initialHeight - headerHeight).coerceAtLeast(dp(160)),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = initialX
            y = headerTop + headerHeight
            this.alpha = alpha.coerceIn(0.45f, 0.92f)
        }

        // A layered glass surface: soft milky tint, white edge, specular top line
        // and a subtle violet reflection. System blur is enabled when supported.
        val header = FrameLayout(this).apply {
            background = glassDrawable(
                intArrayOf(0xB92A3039.toInt(), 0xAC232A34.toInt(), 0xB91B222B.toInt()),
                0x88FFFFFF.toInt(), dp(24).toFloat()
            )
            elevation = dp(18).toFloat()
            clipChildren = true
            clipToPadding = true
        }
        val sheen = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0x00FFFFFF, 0x55FFFFFF, 0x00FFFFFF)
            ).apply { cornerRadius = dp(1).toFloat() }
        }
        header.addView(sheen, FrameLayout.LayoutParams(-1, dp(2)).apply {
            leftMargin = dp(22)
            rightMargin = dp(22)
            topMargin = dp(3)
        })
        // One restrained static specular highlight; avoids the distracting moving glare.
        val iconBadge = TextView(this).apply {
            text = "✦"
            setTextColor(Color.WHITE)
            textSize = 17f
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF566574.toInt(), 0xFF303B48.toInt())
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(1), 0x88FFFFFF.toInt())
            }
            elevation = dp(5).toFloat()
        }
        header.addView(iconBadge, FrameLayout.LayoutParams(dp(34), dp(34)).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.LEFT
            leftMargin = dp(12)
        })
        val title = TextView(this).apply {
            text = "自动识别英语 / 日语  →  简体中文"
            setTextColor(0xFFF3F6FA.toInt())
            textSize = 13f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setShadowLayer(dp(1).toFloat(), 0f, 1f, 0x55FFFFFF)
        }
        header.addView(title, FrameLayout.LayoutParams(-1, -1).apply {
            leftMargin = dp(56)
            rightMargin = dp(16)
            topMargin = dp(3)
        })

        val headerFlags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            (if (Build.VERSION.SDK_INT >= 31) WindowManager.LayoutParams.FLAG_BLUR_BEHIND else 0)
        val headerParams = WindowManager.LayoutParams(
            initialWidth,
            headerHeight,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            headerFlags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = initialX
            y = headerTop
            // Keep the glass chrome clear even when the translation patch opacity is reduced.
            this.alpha = 0.94f
            // Android 12+ cross-window blur. It is optional and may be disabled by the system.
            if (Build.VERSION.SDK_INT >= 31) setBlurBehindRadius(dp(18))
        }

        val resizeParams = WindowManager.LayoutParams(
            dp(38), dp(34),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = initialX + initialWidth - dp(38)
            y = bodyParams.y + bodyParams.height - dp(34)
            this.alpha = 0.96f
        }

        installMoveDrag(header, root, bodyParams, header, headerParams, resize, resizeParams)
        installResizeDrag(resize, root, bodyParams, header, headerParams, resizeParams)
        overlay = root
        headerOverlay = header
        headerStatusText = title
        resizeOverlay = resize
        frame = TranslationFrame(root, output, bodyParams)
        try {
            wm.addView(root, bodyParams)
            wm.addView(header, headerParams)
            wm.addView(resize, resizeParams)
            updateHeaderStatus("框内自动识别英语 / 日语")
        } catch (error: Exception) {
            Log.e("ScreenTranslator", "Unable to add overlay windows", error)
            try { wm.removeView(root) } catch (_: Exception) { }
            try { wm.removeView(header) } catch (_: Exception) { }
            try { wm.removeView(resize) } catch (_: Exception) { }
            stopSelf()
        }
    }

    private fun glassDrawable(colors: IntArray, strokeColor: Int, radius: Float): GradientDrawable {
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            cornerRadius = radius
            setStroke(dp(1), strokeColor)
        }
    }

    private fun updateHeaderStatus(message: String) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            headerStatusText?.text = "实时翻译  ·  $message"
        } else {
            mainHandler.post {
                headerStatusText?.text = "实时翻译  ·  $message"
            }
        }
    }

    private fun installMoveDrag(
        handle: View,
        body: View,
        bodyParams: WindowManager.LayoutParams,
        header: View,
        headerParams: WindowManager.LayoutParams,
        resizeHandle: View,
        resizeParams: WindowManager.LayoutParams
    ) {
        var lastX = 0f
        var lastY = 0f
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = event.rawX
                    lastY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - lastX).toInt()
                    val dy = (event.rawY - lastY).toInt()
                    bodyParams.x = (bodyParams.x + dx).coerceIn(0, max(0, screenWidth - bodyParams.width))
                    bodyParams.y = (bodyParams.y + dy).coerceIn(dp(44), max(dp(44), screenHeight - dp(90)))
                    headerParams.x = bodyParams.x
                    headerParams.y = bodyParams.y - headerParams.height
                    resizeParams.x = bodyParams.x + bodyParams.width - resizeParams.width
                    resizeParams.y = bodyParams.y + bodyParams.height - resizeParams.height
                    lastX = event.rawX
                    lastY = event.rawY
                    try { wm.updateViewLayout(body, bodyParams) } catch (_: Exception) { }
                    try { wm.updateViewLayout(header, headerParams) } catch (_: Exception) { }
                    try { wm.updateViewLayout(resizeHandle, resizeParams) } catch (_: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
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
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startW = bodyParams.width
                    startH = bodyParams.height
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    bodyParams.width = (startW + dx).coerceIn(dp(190), screenWidth)
                    val maxBodyHeight = (screenHeight - bodyParams.y).coerceAtLeast(dp(150))
                    bodyParams.height = (startH + dy).coerceIn(dp(150), maxBodyHeight)
                    headerParams.width = bodyParams.width
                    resizeParams.x = bodyParams.x + bodyParams.width - resizeParams.width
                    resizeParams.y = bodyParams.y + bodyParams.height - resizeParams.height
                    try { wm.updateViewLayout(body, bodyParams) } catch (_: Exception) { }
                    try { wm.updateViewLayout(header, headerParams) } catch (_: Exception) { }
                    try { wm.updateViewLayout(handle, resizeParams) } catch (_: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
    }

    private fun processImage(image: Image, region: CaptureRegion) {
        if (paused.get() || !processing.compareAndSet(false, true)) {
            image.close()
            return
        }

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
                processing.set(false)
                updateHeaderStatus("截图区域太小，请放大自由框")
                return@launch
            }

            val pixelHash = quickFrameHash(cropped)
            val now = SystemClock.elapsedRealtime()
            // Retry a static frame every 2.8 seconds. This prevents one transient
            // OCR/model initialization failure from permanently freezing translation.
            if (pixelHash == lastPixelHash && now - lastOcrAttemptAt < 1800L) {
                cropped.recycle()
                processing.set(false)
                return@launch
            }
            lastPixelHash = pixelHash
            lastOcrAttemptAt = now
            updateHeaderStatus("正在识别文字")
            withContext(Dispatchers.Main.immediate) {
                recognizeCrop(cropped)
            }
        }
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

    private fun recognizeCrop(crop: Bitmap) {
        val latin = latinRecognizer
        val japanese = japaneseRecognizer
        if (latin == null && japanese == null) {
            updateHeaderStatus("OCR 引擎未初始化")
            lastPixelHash = Long.MIN_VALUE
            finishProcessing(crop)
            return
        }

        val input = try { InputImage.fromBitmap(crop, 0) } catch (error: Exception) {
            Log.e("ScreenTranslator", "Cannot create ML Kit input image", error)
            updateHeaderStatus("图像转换失败")
            lastPixelHash = Long.MIN_VALUE
            finishProcessing(crop)
            return
        }
        // Each ML Kit recognizer can fail synchronously on some devices when its
        // optional model is unavailable. Isolate failures so one language never
        // prevents the other recognizer from producing results.
        val latinTask = try { latin?.process(input) } catch (error: Exception) {
            Log.e("ScreenTranslator", "Latin OCR could not start", error)
            null
        }
        val japaneseTask = try { japanese?.process(input) } catch (error: Exception) {
            Log.e("ScreenTranslator", "Japanese OCR could not start", error)
            null
        }
        val tasks = listOfNotNull(latinTask, japaneseTask)
        if (tasks.isEmpty()) {
            updateHeaderStatus("OCR 模型无法启动")
            lastPixelHash = Long.MIN_VALUE
            finishProcessing(crop)
            return
        }
        Tasks.whenAllComplete(tasks).addOnCompleteListener {
            try {
                val availableResults = buildList {
                    if (latinTask?.isSuccessful == true) add(latinTask.result to false)
                    if (japaneseTask?.isSuccessful == true) add(japaneseTask.result to true)
                }
                if (availableResults.isEmpty()) {
                    Log.w("ScreenTranslator", "Both OCR recognizers failed")
                    updateHeaderStatus("OCR 识别失败，稍后重试")
                    lastPixelHash = Long.MIN_VALUE
                    finishProcessing(crop)
                    return@addOnCompleteListener
                }
                translateBlocks(crop, availableResults)
            } catch (error: Exception) {
                Log.e("ScreenTranslator", "OCR result handling failed", error)
                updateHeaderStatus("OCR 处理失败，正在重试")
                lastPixelHash = Long.MIN_VALUE
                finishProcessing(crop)
            }
        }
    }

    /** Translate individual OCR lines so every Chinese result stays near its source line. */
    private fun translateBlocks(crop: Bitmap, results: List<Pair<Text, Boolean>>) {
        val rawCandidates = results.flatMap { (result, fromJapaneseRecognizer) ->
            result.textBlocks.flatMap { block ->
                block.lines.mapNotNull { line ->
                    val bounds = line.boundingBox ?: return@mapNotNull null
                    val value = line.text.trim()
                    val meaningfulChars = value.count {
                        it.isLetterOrDigit() || it.code in 0x3040..0x30FF || it.code in 0x4E00..0x9FFF
                    }
                    if (value.length < 2 || meaningfulChars < 2 || bounds.width() < dp(16) || bounds.height() < dp(8)) {
                        null
                    } else {
                        val hasKana = value.any { isJapaneseKana(it) }
                        val hasHan = value.any { it.code in 0x4E00..0x9FFF }
                        val hasLatin = value.any { it in 'A'..'Z' || it in 'a'..'z' }
                        val isJapaneseLine = hasKana || (fromJapaneseRecognizer && hasHan && !hasLatin)
                        BlockItem(
                            bounds = Rect(bounds),
                            text = value,
                            lineCount = 1,
                            japaneseSource = isJapaneseLine
                        )
                    }
                }
            }
        }

        val uniqueCandidates = mutableListOf<BlockItem>()
        rawCandidates.sortedByDescending { candidateQuality(it) }.forEach { candidate ->
            val overlapIndex = uniqueCandidates.indexOfFirst { existing ->
                overlapRatio(candidate.bounds, existing.bounds) > 0.48f
            }
            if (overlapIndex < 0) {
                uniqueCandidates.add(candidate)
            } else if (candidateQuality(candidate) > candidateQuality(uniqueCandidates[overlapIndex])) {
                uniqueCandidates[overlapIndex] = candidate
            }
        }
        val candidates = uniqueCandidates.sortedWith(
            compareBy<BlockItem> { it.bounds.top }.thenBy { it.bounds.left }
        )

        if (candidates.isEmpty()) {
            updateHeaderStatus("没有识别到文字，请移动或放大翻译框")
            frame?.output?.removeAllViews()
            lastFingerprint = ""
            finishProcessing(crop)
            return
        }

        val fingerprint = candidates.joinToString("|") {
            val b = it.bounds
            "${it.text}:${b.left / 8},${b.top / 8},${b.right / 8},${b.bottom / 8}"
        }
        if (fingerprint == lastFingerprint && (frame?.output?.childCount ?: 0) > 0) {
            updateHeaderStatus("已翻译 ${candidates.size} 行")
            finishProcessing(crop)
            return
        }

        // Clear stale translations for a new page, then paint each line as soon as it returns.
        // Waiting for the slowest line before drawing used to leave the entire frame blank.
        frame?.output?.removeAllViews()
        updateHeaderStatus("已识别 ${candidates.size} 行 · 正在请求中文译文")
        scope.launch {
            val completedItems = mutableListOf<BlockItem>()
            var completedCount = 0
            var successCount = 0
            try {
                val jobs = candidates.map { item ->
                    launch {
                        try {
                            val japaneseSource = item.japaneseSource || item.text.any { isJapaneseKana(it) }
                            val key = (if (japaneseSource) "ja:" else "en:") + item.text
                            val cached = translationCache[key]
                            val value = cached ?: translationSlots.withPermit {
                                withContext(Dispatchers.IO) {
                                    val activeEngine = engine ?: throw IllegalStateException("翻译引擎未初始化")
                                    activeEngine.translate(item.text, japaneseSource).trim()
                                }
                            }.also { resultText ->
                                if (resultText.isNotBlank() && !resultText.equals(item.text, ignoreCase = true)) {
                                    translationCache[key] = resultText
                                    if (translationCache.size > 600) {
                                        translationCache.keys.firstOrNull()?.let { translationCache.remove(it) }
                                    }
                                }
                            }

                            completedCount++
                            if (value.isNotBlank() && !value.equals(item.text, ignoreCase = true)) {
                                completedItems.add(item.copy(translated = value))
                                successCount++
                                // Render progressively; the user sees fast lines without waiting for the slowest one.
                                renderTranslations(crop, completedItems.toList())
                                updateHeaderStatus("已翻译 $successCount / ${candidates.size} 行")
                            }
                        } catch (error: Exception) {
                            if (error is kotlinx.coroutines.CancellationException) throw error
                            completedCount++
                            Log.w("ScreenTranslator", "A line could not be translated: ${item.text}", error)
                        }
                    }
                }
                jobs.forEach { it.join() }
                if (successCount > 0) {
                    lastFingerprint = fingerprint
                    updateHeaderStatus("已覆盖 $successCount 行中文 · 继续刷新")
                } else {
                    lastFingerprint = ""
                    updateHeaderStatus("没有收到中文译文；请检查在线网络或离线模型")
                    Log.w("ScreenTranslator", "No translated line returned for ${candidates.size} OCR candidates")
                }
            } catch (error: Exception) {
                Log.e("ScreenTranslator", "Translation pipeline failed", error)
                lastFingerprint = ""
                updateHeaderStatus("翻译流程异常，下一轮自动重试")
            } finally {
                finishProcessing(crop)
            }
        }
    }

    private fun candidateQuality(item: BlockItem): Int {
        val meaningful = item.text.count { it.isLetterOrDigit() || isJapaneseKana(it) || it.code in 0x4E00..0x9FFF }
        val kanaBonus = if (item.text.any { isJapaneseKana(it) }) 18 else 0
        val kanjiOnlyJapaneseBonus = if (item.japaneseSource && item.text.any { it.code in 0x4E00..0x9FFF }) 8 else 0
        return meaningful + kanaBonus + kanjiOnlyJapaneseBonus + item.lineCount * 2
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

    private fun renderTranslations(crop: Bitmap, items: List<BlockItem>) {
        val output = frame?.output ?: return
        val visibleItems = items.filter {
            it.translated.isNotBlank() && !it.translated.equals(it.text, ignoreCase = true)
        }
        if (visibleItems.isEmpty()) return

        output.visibility = View.VISIBLE
        output.removeAllViews()
        visibleItems.forEach { item ->
            val box = Rect(item.bounds)
            box.left = box.left.coerceIn(0, crop.width - 1)
            box.top = box.top.coerceIn(0, crop.height - 1)
            box.right = box.right.coerceIn(box.left + 1, crop.width)
            box.bottom = box.bottom.coerceIn(box.top + 1, crop.height)

            val backgroundColor = estimateBackground(crop, box)
            val availableWidth = (crop.width - box.left).coerceAtLeast(dp(36))
            val labelWidth = (box.width() + dp(52)).coerceAtMost(availableWidth).coerceAtLeast(dp(48))
            val labelHeight = (box.height() + dp(7)).coerceAtLeast(dp(22))
            val label = TextView(this).apply {
                text = item.translated
                setTextColor(contrastText(backgroundColor))
                textSize = (box.height() / density * 0.82f).coerceIn(9f, 18f)
                setAutoSizeTextTypeUniformWithConfiguration(8, 18, 1, TypedValue.COMPLEX_UNIT_SP)
                setPadding(dp(3), dp(1), dp(3), dp(1))
                maxLines = 1
                includeFontPadding = false
                gravity = Gravity.CENTER_VERTICAL
                ellipsize = android.text.TextUtils.TruncateAt.END
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(withAlpha(backgroundColor, 0xF8), withAlpha(backgroundColor, 0xF3))
                ).apply {
                    cornerRadius = dp(3).toFloat()
                    setStroke(dp(1), 0x44FFFFFF.toInt())
                }
                elevation = dp(2).toFloat()
                contentDescription = "译文：${item.translated}；原文：${item.text}"
            }
            val layoutParams = FrameLayout.LayoutParams(labelWidth, labelHeight)
            layoutParams.leftMargin = box.left
            layoutParams.topMargin = max(0, box.top - dp(1))
            output.addView(label, layoutParams)
        }
        output.visibility = View.VISIBLE
        output.invalidate()
        Log.i("ScreenTranslator", "Rendered ${visibleItems.size} translated overlay lines in ${output.width}x${output.height}")
    }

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

    private fun finishProcessing(bitmap: Bitmap) {
        if (!bitmap.isRecycled) bitmap.recycle()
        processing.set(false)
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
        scope.cancel()
        engine?.close()
        engine = null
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
        headerStatusText = null
        resizeOverlay = null
        super.onDestroy()
    }

    private data class CaptureRegion(val left: Int, val top: Int, val width: Int, val height: Int)
    private data class BlockItem(
        val bounds: Rect,
        val text: String,
        val lineCount: Int,
        val translated: String = "",
        val japaneseSource: Boolean = false
    )
}

/** Soft diagonal highlight that travels across the draggable glass title bar. */
private class GlassReflectionView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = android.graphics.Path()
    private var phase = 0f
    private var animator: ValueAnimator? = null
    private val radius = 28f * resources.displayMetrics.density

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator = ValueAnimator.ofFloat(-0.35f, 1.35f).apply {
            duration = 3600L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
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
        val center = width * phase
        val stripe = width * 0.17f
        paint.shader = LinearGradient(
            center - stripe, 0f, center + stripe, height.toFloat(),
            intArrayOf(0x00FFFFFF, 0x30FFFFFF, 0x68FFFFFF, 0x20D7F4FF, 0x00FFFFFF),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
        canvas.restoreToCount(save)
    }
}

/** Animated glass edge with a cool luminous rim and a moving specular reflection. */
private class GlassFrameOutlineView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val bounds = RectF()
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        color = 0x388FC6D8
        setShadowLayer(3f * density, 0f, 0f, 0x448FC6D8)
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.25f * density
    }
    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.65f * density
        color = 0x88FFFFFF.toInt()
    }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        strokeCap = Paint.Cap.ROUND
    }
    private var phase = 0f
    private var animator: ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 6200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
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
        val inset = 2.5f * density
        bounds.set(inset, inset, width - inset, height - inset)
        val radius = 13f * density
        canvas.drawRoundRect(bounds, radius, radius, glowPaint)
        rimPaint.shader = LinearGradient(
            0f, 0f, width.toFloat(), height.toFloat(),
            intArrayOf(0xEFFFFFFF.toInt(), 0xAFCEDAE1.toInt(), 0x9FB5CBD4.toInt(), 0xBFFFFFFF.toInt()),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(bounds, radius, radius, rimPaint)
        rimPaint.shader = null
        val inner = RectF(bounds).apply { inset(1.5f * density, 1.5f * density) }
        canvas.drawRoundRect(inner, radius - density, radius - density, innerPaint)

        // A narrow traveling highlight gives the edge a dynamic, reflective glass glint.
        val centerX = (width * phase).coerceIn(8f * density, width - 8f * density)
        val glowWidth = 22f * density
        val startX = (centerX - glowWidth).coerceAtLeast(inset)
        val endX = (centerX + glowWidth).coerceAtMost(width - inset)
        sheenPaint.shader = LinearGradient(
            startX, 0f, endX.coerceAtLeast(startX + 1f), 0f,
            intArrayOf(0x00FFFFFF, 0xDDF4FAFF.toInt(), 0x00FFFFFF),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawLine(startX, inset, endX, inset, sheenPaint)
        sheenPaint.shader = null
    }
}

data class TranslationFrame(
    val root: FrameLayout,
    val output: FrameLayout,
    val params: WindowManager.LayoutParams
)
