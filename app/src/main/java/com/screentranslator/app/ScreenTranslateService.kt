package com.screentranslator.app

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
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
import android.util.TypedValue
import android.view.Gravity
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
        private const val FRAME_INTERVAL_MS = 350L
        private const val HIDE_OVERLAY_BEFORE_CAPTURE_MS = 42L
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
    private var headerOverlay: TextView? = null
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
        engine = TranslatorEngine(onlineMode)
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
        if (capturePending) return
        if (paused.get() || processing.get()) {
            try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastCaptureAt < FRAME_INTERVAL_MS) {
            try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
            return
        }

        val currentFrame = frame ?: return
        capturePending = true
        try { source.acquireLatestImage()?.close() } catch (_: Exception) { }
        currentFrame.output.visibility = View.INVISIBLE

        mainHandler.postDelayed({
            val cleanImage = try { source.acquireLatestImage() } catch (_: Exception) { null }
            currentFrame.output.visibility = View.VISIBLE
            capturePending = false
            if (cleanImage == null) return@postDelayed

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
        // The content window stays transparent; only per-block translation patches are drawn.
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            clipChildren = false
            clipToPadding = false
        }
        val output = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            clipChildren = false
        }
        val resize = TextView(this).apply {
            text = "◢"
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
            background = glassDrawable(
                intArrayOf(0xE55E75B8.toInt(), 0xCC8F9FD1.toInt()),
                0xCCFFFFFF.toInt(), dp(12).toFloat()
            )
            elevation = dp(8).toFloat()
        }
        root.addView(output, FrameLayout.LayoutParams(-1, -1).apply {
            bottomMargin = dp(34)
            leftMargin = dp(3)
            rightMargin = dp(3)
        })

        val initialWidth = (screenWidth * 0.84f).toInt()
        val initialHeight = (screenHeight * 0.44f).toInt()
        val initialX = dp(20)
        val headerHeight = dp(44)
        val headerTop = (screenHeight * 0.22f).toInt()
        val bodyParams = WindowManager.LayoutParams(
            initialWidth,
            (initialHeight - headerHeight).coerceAtLeast(dp(150)),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = initialX
            y = headerTop + headerHeight
            this.alpha = alpha.coerceIn(0.35f, 0.8f)
        }

        // Separate 44dp header window allows Android's native cross-window blur to
        // affect only the glass title bar, not the whole translation area.
        val header = TextView(this).apply {
            text = "✦  实时翻译  ·  拖动移动"
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(15), 0, dp(15), 0)
            background = glassDrawable(
                intArrayOf(0xC92A3A62.toInt(), 0xB84F6FB7.toInt()),
                0xDFFFFFFF.toInt(), dp(20).toFloat()
            )
            elevation = dp(10).toFloat()
        }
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
            this.alpha = alpha.coerceIn(0.35f, 0.8f)
            if (Build.VERSION.SDK_INT >= 31) setBlurBehindRadius(dp(24))
        }

        val resizeParams = WindowManager.LayoutParams(
            dp(36), dp(30),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = initialX + initialWidth - dp(36)
            y = bodyParams.y + bodyParams.height - dp(30)
            this.alpha = alpha.coerceIn(0.35f, 0.8f)
        }

        installMoveDrag(header, root, bodyParams, header, headerParams, resize, resizeParams)
        installResizeDrag(resize, root, bodyParams, header, headerParams, resizeParams)
        overlay = root
        headerOverlay = header
        resizeOverlay = resize
        frame = TranslationFrame(root, output, bodyParams)
        try {
            wm.addView(root, bodyParams)
            wm.addView(header, headerParams)
            wm.addView(resize, resizeParams)
        } catch (_: Exception) {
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
            } catch (_: Exception) {
                crop?.recycle()
                crop = null
            } finally {
                try { image.close() } catch (_: Exception) { }
            }

            val cropped = crop
            if (cropped == null) {
                processing.set(false)
                return@launch
            }
            val pixelHash = quickFrameHash(cropped)
            if (pixelHash == lastPixelHash) {
                cropped.recycle()
                processing.set(false)
                return@launch
            }
            lastPixelHash = pixelHash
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
        if (latin == null || japanese == null) {
            finishProcessing(crop)
            return
        }

        val input = InputImage.fromBitmap(crop, 0)
        val latinTask = latin.process(input)
        val japaneseTask = japanese.process(input)
        Tasks.whenAllComplete(latinTask, japaneseTask).addOnCompleteListener {
            val latinResult = if (latinTask.isSuccessful) latinTask.result else null
            val japaneseResult = if (japaneseTask.isSuccessful) japaneseTask.result else null
            val availableResults = listOfNotNull(latinResult, japaneseResult)
            if (availableResults.isEmpty()) {
                finishProcessing(crop)
                return@addOnCompleteListener
            }
            translateBlocks(crop, availableResults)
        }
    }

    private fun translateBlocks(crop: Bitmap, results: List<Text>) {
        // Merge both script recognizers so a mixed English/Japanese region does not
        // lose one language just because the other was more common in the frame.
        val rawCandidates = results.flatMap { result ->
            result.textBlocks.mapNotNull { block ->
                val bounds = block.boundingBox ?: return@mapNotNull null
                val lines = block.lines.map { it.text.trim() }.filter { it.isNotBlank() }
                val value = lines.joinToString("\n")
                val meaningfulChars = value.count {
                    it.isLetterOrDigit() || it.code in 0x3040..0x30FF || it.code in 0x4E00..0x9FFF
                }
                if (value.length < 2 || meaningfulChars < 2 || bounds.width() < dp(18) || bounds.height() < dp(10)) {
                    null
                } else {
                    BlockItem(Rect(bounds), value, lines.size)
                }
            }
        }
        val uniqueCandidates = mutableListOf<BlockItem>()
        rawCandidates.sortedByDescending { candidateQuality(it) }.forEach { candidate ->
            val overlapIndex = uniqueCandidates.indexOfFirst { existing ->
                overlapRatio(candidate.bounds, existing.bounds) > 0.55f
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

        val fingerprint = candidates.joinToString("|") {
            val b = it.bounds
            "${it.text}:${b.left / 8},${b.top / 8},${b.right / 8},${b.bottom / 8}"
        }
        if (fingerprint == lastFingerprint) {
            finishProcessing(crop)
            return
        }
        lastFingerprint = fingerprint

        if (candidates.isEmpty()) {
            frame?.output?.removeAllViews()
            finishProcessing(crop)
            return
        }

        scope.launch {
            try {
                val translated = candidates.map { item ->
                    async(Dispatchers.IO) {
                        val japaneseSource = item.text.any { isJapaneseKana(it) }
                        val key = (if (japaneseSource) "ja:" else "en:") + item.text
                        val cached = translationCache[key]
                        val value = cached ?: translationSlots.withPermit {
                            engine?.translate(item.text, japaneseSource) ?: item.text
                        }.also { resultText ->
                            if (!resultText.isBlank()) {
                                translationCache[key] = resultText
                                if (translationCache.size > 500) {
                                    val firstKey = translationCache.keys.firstOrNull()
                                    if (firstKey != null) translationCache.remove(firstKey)
                                }
                            }
                        }
                        item.copy(translated = value)
                    }
                }.awaitAll()
                renderTranslations(crop, translated)
            } catch (_: Exception) {
                // Keep the previous frame and allow the same source frame to retry.
                lastFingerprint = ""
            } finally {
                finishProcessing(crop)
            }
        }
    }

    private fun candidateQuality(item: BlockItem): Int {
        val meaningful = item.text.count { it.isLetterOrDigit() || isJapaneseKana(it) || it.code in 0x4E00..0x9FFF }
        val kanaBonus = if (item.text.any { isJapaneseKana(it) }) 18 else 0
        return meaningful + kanaBonus + item.lineCount * 2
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
        output.removeAllViews()

        items.forEach { item ->
            val box = Rect(item.bounds)
            box.left = box.left.coerceIn(0, crop.width - 1)
            box.top = box.top.coerceIn(0, crop.height - 1)
            box.right = box.right.coerceIn(box.left + 1, crop.width)
            box.bottom = box.bottom.coerceIn(box.top + 1, crop.height)

            val backgroundColor = estimateBackground(crop, box)
            val width = (box.width() + dp(8)).coerceAtMost(crop.width - box.left).coerceAtLeast(dp(40))
            val height = (box.height() + dp(8)).coerceAtLeast(dp(24))
            val label = TextView(this).apply {
                text = item.translated.ifBlank { item.text }
                setTextColor(contrastText(backgroundColor))
                textSize = (box.height() / density / max(1, item.lineCount) * 0.82f).coerceIn(8f, 18f)
                setAutoSizeTextTypeUniformWithConfiguration(8, 18, 1, TypedValue.COMPLEX_UNIT_SP)
                setPadding(dp(4), dp(2), dp(4), dp(2))
                maxLines = max(1, item.lineCount + 1)
                includeFontPadding = false
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(withAlpha(backgroundColor, 0xF2), withAlpha(backgroundColor, 0xE8))
                ).apply {
                    cornerRadius = dp(7).toFloat()
                    setStroke(dp(1), 0xA8FFFFFF.toInt())
                }
                elevation = dp(3).toFloat()
                contentDescription = "已翻译：${item.text}"
            }
            val layoutParams = FrameLayout.LayoutParams(width, height)
            layoutParams.leftMargin = box.left
            layoutParams.topMargin = box.top
            output.addView(label, layoutParams)
        }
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
        resizeOverlay = null
        super.onDestroy()
    }

    private data class CaptureRegion(val left: Int, val top: Int, val width: Int, val height: Int)
    private data class BlockItem(
        val bounds: Rect,
        val text: String,
        val lineCount: Int,
        val translated: String = ""
    )
}

data class TranslationFrame(
    val root: FrameLayout,
    val output: FrameLayout,
    val params: WindowManager.LayoutParams
)
