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
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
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
import kotlinx.coroutines.launch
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
    }

    private lateinit var wm: WindowManager
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var frame: TranslationFrame? = null
    private var overlay: FrameLayout? = null
    private var paused = AtomicBoolean(false)
    private var processing = AtomicBoolean(false)
    private var engine: TranslatorEngine? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var screenWidth = 0
    private var screenHeight = 0
    private var density = 1f
    private var latinRecognizer: TextRecognizer? = null
    private var japaneseRecognizer: TextRecognizer? = null
    private val translationCache = LinkedHashMap<String, String>()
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
        val notification = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        val builtNotification = notification
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("屏幕实时翻译器正在运行")
            .setContentText("正在识别自由框内的文字")
            .setOngoing(true)
            .build()
        startForeground(NOTIFICATION_ID, builtNotification)

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        @Suppress("DEPRECATION")
        val data = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        else intent.getParcelableExtra(EXTRA_DATA)
        if (data == null || resultCode != Activity.RESULT_OK) { stopSelf(); return }

        engine = TranslatorEngine(intent.getBooleanExtra(EXTRA_ONLINE, false))
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        density = metrics.density
        latinRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        japaneseRecognizer = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        showFrame(intent.getFloatExtra(EXTRA_OPACITY, 0.94f))

        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, mainHandler)
        reader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 3)
        reader?.setOnImageAvailableListener({ source ->
            val image = try { source.acquireLatestImage() } catch (_: Exception) { null }
            if (image != null) processImage(image)
        }, mainHandler)
        virtualDisplay = projection?.createVirtualDisplay(
            "ScreenTranslator", screenWidth, screenHeight, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, mainHandler
        )
    }

    private fun showFrame(alpha: Float) {
        val root = FrameLayout(this)
        // The window itself is transparent. Only translated text labels draw a background;
        // this avoids the large blue rectangle that previously obscured the source screen.
        root.setBackgroundColor(Color.TRANSPARENT)
        val header = TextView(this).apply {
            text = "☰  翻译框（拖动移动）"
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
            setBackgroundColor(Color.rgb(21, 101, 192))
        }
        val output = FrameLayout(this).apply { setBackgroundColor(Color.TRANSPARENT) }
        val resize = TextView(this).apply {
            text = "◢"
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
            setBackgroundColor(0xCC1565C0.toInt())
        }
        root.addView(output, FrameLayout.LayoutParams(-1, -1).apply {
            topMargin = dp(34); bottomMargin = dp(26)
        })
        root.addView(header, FrameLayout.LayoutParams(-1, dp(34), Gravity.TOP))
        root.addView(resize, FrameLayout.LayoutParams(dp(34), dp(26), Gravity.BOTTOM or Gravity.RIGHT))

        val params = WindowManager.LayoutParams(
            (screenWidth * .82f).toInt(), (screenHeight * .42f).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = dp(24)
            y = (screenHeight * .25f).toInt()
            this.alpha = alpha.coerceIn(0.35f, 1f)
        }
        installDrag(header, root, params, false)
        installDrag(resize, root, params, true)
        overlay = root
        frame = TranslationFrame(root, output, params)
        try { wm.addView(root, params) } catch (_: Exception) { stopSelf() }
    }

    private fun installDrag(handle: View, root: View, params: WindowManager.LayoutParams, resizing: Boolean) {
        var downX = 0f
        var downY = 0f
        var startW = 0
        var startH = 0
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startW = params.width; startH = params.height
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (resizing) {
                        params.width = (startW + dx).coerceIn(dp(180), screenWidth)
                        params.height = (startH + dy).coerceIn(dp(140), screenHeight)
                    } else {
                        params.x = (params.x + dx).coerceIn(0, max(0, screenWidth - dp(120)))
                        params.y = (params.y + dy).coerceIn(0, max(0, screenHeight - dp(80)))
                        downX = event.rawX; downY = event.rawY
                    }
                    try { wm.updateViewLayout(root, params) } catch (_: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> true
                else -> true
            }
        }
    }

    private fun processImage(image: Image) {
        if (paused.get() || !processing.compareAndSet(false, true)) { image.close(); return }
        val f = frame
        if (f == null) { image.close(); processing.set(false); return }
        val location = IntArray(2)
        f.output.getLocationOnScreen(location)
        val left = location[0].coerceIn(0, image.width - 1)
        val top = location[1].coerceIn(0, image.height - 1)
        val width = f.output.width.coerceIn(1, image.width - left)
        val height = f.output.height.coerceIn(1, image.height - top)
        val bitmap = try { imageToBitmap(image) } catch (_: Exception) { null }
        image.close()
        if (bitmap == null) { processing.set(false); return }
        val crop = try { Bitmap.createBitmap(bitmap, left, top, width, height) }
        catch (_: Exception) { bitmap.recycle(); processing.set(false); return }
        bitmap.recycle()
        val input = InputImage.fromBitmap(crop, 0)
        val latin = latinRecognizer
        val japanese = japaneseRecognizer
        if (latin == null || japanese == null) { crop.recycle(); processing.set(false); return }

        latin.process(input)
            .addOnSuccessListener { latinResult ->
                japanese.process(input)
                    .addOnSuccessListener { jpResult ->
                        val jpHasKana = jpResult.text.any { it.code in 0x3040..0x30FF }
                        val useJapanese = jpHasKana && jpResult.text.isNotBlank()
                        val chosen = if (useJapanese && jpResult.text.length >= latinResult.text.length) jpResult else latinResult
                        translateLines(crop, chosen.textBlocks.flatMap { it.lines }, useJapanese)
                    }
                    .addOnFailureListener { translateLines(crop, latinResult.textBlocks.flatMap { it.lines }, false) }
            }
            .addOnFailureListener { finishProcessing(crop) }
    }

    private fun translateLines(crop: Bitmap, lines: List<Text.Line>, japanese: Boolean) {
        val candidates = lines.mapNotNull { line ->
            val box = line.boundingBox ?: return@mapNotNull null
            val value = line.text.trim()
            if (value.isBlank()) null else LineItem(Rect(box), value)
        }
        val fingerprint = (if (japanese) "ja|" else "en|") + candidates.joinToString("|") { "${it.bounds.left},${it.bounds.top},${it.bounds.right},${it.bounds.bottom}:${it.text}" }
        if (fingerprint == lastFingerprint) { finishProcessing(crop); return }
        lastFingerprint = fingerprint
        scope.launch {
            try {
                val translated = candidates.map { item ->
                    val key = (if (japanese) "ja:" else "en:") + item.text
                    val result = translationCache[key] ?: (engine?.translate(item.text, japanese) ?: item.text)
                    translationCache[key] = result
                    item.copy(translated = result)
                }
                renderTranslations(frame, crop, translated)
            } catch (_: Exception) {
                // Keep the previous visible translation if a transient translation failure occurs.
            } finally {
                finishProcessing(crop)
            }
        }
    }

    private fun renderTranslations(f: TranslationFrame?, crop: Bitmap, items: List<LineItem>) {
        if (f == null) return
        f.output.removeAllViews()
        items.forEach { item ->
            val box = item.bounds
            val bg = estimateBackground(crop, box)
            val textSize = (box.height() / density * 0.78f).coerceIn(10f, 22f)
            val tv = TextView(this).apply {
                text = item.translated.ifBlank { item.text }
                setTextColor(contrastText(bg))
                this.textSize = textSize
                setPadding(dp(2), 0, dp(2), 0)
                maxLines = 3
                includeFontPadding = false
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    setColor(bg)
                    cornerRadius = dp(2).toFloat()
                }
                contentDescription = "原文：${item.text}"
            }
            val availableWidth = max(dp(42), min(crop.width - box.left, max(box.width() + dp(18), dp(80))))
            val lp = FrameLayout.LayoutParams(availableWidth, max(dp(20), box.height() + dp(4)))
            lp.leftMargin = box.left.coerceAtLeast(0)
            lp.topMargin = box.top.coerceAtLeast(0)
            f.output.addView(tv, lp)
        }
    }

    private fun estimateBackground(bitmap: Bitmap, rect: Rect): Int {
        // Sample just outside the text box so page/background colors are approximated
        // without using the old full-frame tint.
        val x = (rect.left - 3).coerceIn(0, bitmap.width - 1)
        val y = (rect.top - 3).coerceIn(0, bitmap.height - 1)
        val c = bitmap.getPixel(x, y)
        val r = (Color.red(c) * 0.92f + 255 * 0.08f).toInt().coerceIn(0, 255)
        val g = (Color.green(c) * 0.92f + 255 * 0.08f).toInt().coerceIn(0, 255)
        val b = (Color.blue(c) * 0.92f + 255 * 0.08f).toInt().coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    private fun contrastText(background: Int): Int {
        val luminance = (0.299 * Color.red(background) + 0.587 * Color.green(background) + 0.114 * Color.blue(background))
        return if (luminance < 135) Color.WHITE else Color.BLACK
    }

    private fun finishProcessing(bitmap: Bitmap) {
        if (!bitmap.isRecycled) bitmap.recycle()
        processing.set(false)
    }

    private fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val padded = Bitmap.createBitmap(
            image.width + rowPadding / pixelStride, image.height, Bitmap.Config.ARGB_8888
        )
        buffer.rewind()
        padded.copyPixelsFromBuffer(buffer)
        val result = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        padded.recycle()
        return result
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
        latinRecognizer?.close(); japaneseRecognizer?.close()
        try { virtualDisplay?.release(); reader?.close(); projection?.stop() } catch (_: Exception) { }
        try { overlay?.let { wm.removeView(it) } } catch (_: Exception) { }
        super.onDestroy()
    }

    private data class LineItem(val bounds: Rect, val text: String, val translated: String = "")
}

data class TranslationFrame(val root: FrameLayout, val output: FrameLayout, val params: WindowManager.LayoutParams)
