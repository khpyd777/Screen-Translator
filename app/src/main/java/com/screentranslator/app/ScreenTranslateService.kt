package com.screentranslator.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Rect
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
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean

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
    private var lastText = ""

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
        createChannel()
        // minSdk is 26, so use the platform Notification.Builder with the
        // notification channel created above. The framework icon avoids an
        // app R.drawable lookup and keeps this notification build independent
        // of custom drawable resource generation.
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("屏幕实时翻译器正在运行")
            .setContentText("正在识别翻译框内的文字")
            .setOngoing(true)
            .build()
        startForeground(19, notification)
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        @Suppress("DEPRECATION")
        val data = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(EXTRA_DATA, Intent::class.java) else intent.getParcelableExtra(EXTRA_DATA)
        if (data == null || resultCode != Activity.RESULT_OK) { stopSelf(); return }
        engine = TranslatorEngine(intent.getBooleanExtra(EXTRA_ONLINE, false))
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels; screenHeight = metrics.heightPixels; density = metrics.density
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        showFrame(intent.getFloatExtra(EXTRA_OPACITY, 0.94f))
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, data)
        projection?.registerCallback(object : MediaProjection.Callback() { override fun onStop() { stopSelf() } }, mainHandler)
        reader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
        reader?.setOnImageAvailableListener({ source ->
            val image = try { source.acquireLatestImage() } catch (_: Exception) { null }
            if (image != null) processImage(image)
        }, mainHandler)
        virtualDisplay = projection?.createVirtualDisplay("ScreenTranslator", screenWidth, screenHeight, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, mainHandler)
    }

    private fun showFrame(alpha: Float) {
        val root = FrameLayout(this)
        root.setBackgroundColor(0x2200A6FF)
        val header = TextView(this).apply { text = "≡  翻译框（拖动移动）"; setTextColor(0xFFFFFFFF.toInt()); textSize = 12f; setBackgroundColor(0xDD1565C0.toInt()); setPadding(12, 8, 12, 8) }
        val output = FrameLayout(this)
        output.setBackgroundColor(0x11000000)
        val resize = TextView(this).apply { text = "◢"; setTextColor(0xFFFFFFFF.toInt()); textSize = 20f; setBackgroundColor(0xCC1565C0.toInt()); gravity = Gravity.CENTER }
        root.addView(output, FrameLayout.LayoutParams(-1, -1).apply { topMargin = dp(34); bottomMargin = dp(26) })
        root.addView(header, FrameLayout.LayoutParams(-1, dp(34), Gravity.TOP))
        root.addView(resize, FrameLayout.LayoutParams(dp(34), dp(26), Gravity.BOTTOM or Gravity.RIGHT))
        val params = WindowManager.LayoutParams((screenWidth * .82f).toInt(), (screenHeight * .42f).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.LEFT; x = dp(24); y = (screenHeight * .25f).toInt(); this.alpha = alpha }
        installDrag(header, root, params, false)
        installDrag(resize, root, params, true)
        overlay = root; frame = TranslationFrame(root, output, params)
        try { wm.addView(root, params) } catch (_: Exception) { stopSelf() }
    }

    private fun installDrag(handle: View, root: View, params: WindowManager.LayoutParams, resizing: Boolean) {
        var downX = 0f; var downY = 0f; var startW = 0; var startH = 0
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> { downX = event.rawX; downY = event.rawY; startW = params.width; startH = params.height; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt(); val dy = (event.rawY - downY).toInt()
                    if (resizing) { params.width = (startW + dx).coerceIn(dp(180), screenWidth); params.height = (startH + dy).coerceIn(dp(140), screenHeight) }
                    else { params.x = (params.x + dx).coerceIn(0, screenWidth - dp(120)); params.y = (params.y + dy).coerceIn(0, screenHeight - dp(80)); downX = event.rawX; downY = event.rawY }
                    try { wm.updateViewLayout(root, params) } catch (_: Exception) {}; true
                }
                else -> true
            }
        }
    }

    private fun processImage(image: Image) {
        if (paused.get() || !processing.compareAndSet(false, true)) { image.close(); return }
        val f = frame ?: run { image.close(); processing.set(false); return }
        val bounds = Rect(f.params.x, f.params.y + dp(34), f.params.x + f.params.width, f.params.y + f.params.height - dp(26))
        val bitmap = try { imageToBitmap(image) } catch (_: Exception) { null }
        image.close()
        if (bitmap == null) { processing.set(false); return }
        val crop = try { android.graphics.Bitmap.createBitmap(bitmap, bounds.left.coerceIn(0, bitmap.width - 1), bounds.top.coerceIn(0, bitmap.height - 1),
            (bounds.width()).coerceIn(1, bitmap.width - bounds.left.coerceIn(0, bitmap.width - 1)),
            (bounds.height()).coerceIn(1, bitmap.height - bounds.top.coerceIn(0, bitmap.height - 1))) } catch (_: Exception) { bitmap.recycle(); processing.set(false); return }
        bitmap.recycle()
        val input = InputImage.fromBitmap(crop, 0)
        val latin = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val japanese = TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        latin.process(input).addOnSuccessListener { latinResult ->
            japanese.process(input).addOnSuccessListener { jpResult ->
                val jpText = jpResult.text
                val useJapanese = jpText.count { it.code in 0x3040..0x30FF || it.code in 0x4E00..0x9FAF } > 0
                val result = if (useJapanese && jpText.length > latinResult.text.length) jpResult else latinResult
                val sourceText = result.text
                if (sourceText.isBlank() || sourceText == lastText) { finishFrame(crop, latin, japanese); return@addOnSuccessListener }
                lastText = sourceText
                scope.launch {
                    val isJp = useJapanese && result.text == jpText
                    val translations = result.textBlocks.mapNotNull { block ->
                        val text = block.text.trim(); val box = block.boundingBox ?: return@mapNotNull null
                        if (text.isBlank()) null else {
                            val translated = try { engine?.translate(text, isJp) ?: text } catch (_: Exception) { text }
                            Triple(box, translated, text)
                        }
                    }
                    renderTranslations(f, translations)
                    finishFrame(crop, latin, japanese)
                }
            }.addOnFailureListener { finishFrame(crop, latin, japanese) }
        }.addOnFailureListener { finishFrame(crop, latin, japanese) }
    }

    private fun renderTranslations(f: TranslationFrame, items: List<Triple<Rect, String, String>>) {
        f.output.removeAllViews()
        items.forEach { (box, translated, original) ->
            val tv = TextView(this).apply {
                text = translated; textSize = 13f; setTextColor(0xFF111111.toInt()); setBackgroundColor(0xFFF7F7F7.toInt())
                setPadding(dp(3), dp(1), dp(3), dp(1)); maxLines = 4
                contentDescription = "原文：$original"
            }
            val lp = FrameLayout.LayoutParams((box.width() + dp(14)).coerceAtLeast(dp(48)), FrameLayout.LayoutParams.WRAP_CONTENT)
            lp.leftMargin = box.left; lp.topMargin = box.top
            f.output.addView(tv, lp)
        }
    }

    private fun finishFrame(bitmap: android.graphics.Bitmap, latin: com.google.mlkit.vision.text.TextRecognizer, japanese: com.google.mlkit.vision.text.TextRecognizer) {
        bitmap.recycle(); latin.close(); japanese.close(); processing.set(false)
    }

    private fun imageToBitmap(image: Image): android.graphics.Bitmap {
        val plane = image.planes[0]; val buffer = plane.buffer
        val pixelStride = plane.pixelStride; val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val full = android.graphics.Bitmap.createBitmap(image.width + rowPadding / pixelStride, image.height, android.graphics.Bitmap.Config.ARGB_8888)
        full.copyPixelsFromBuffer(buffer)
        return android.graphics.Bitmap.createBitmap(full, 0, 0, image.width, image.height).also { full.recycle() }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "屏幕翻译", NotificationManager.IMPORTANCE_LOW))
    }
    private fun dp(value: Int) = (value * density).toInt()

    override fun onDestroy() {
        paused.set(true); scope.cancel(); engine?.close()
        try { virtualDisplay?.release(); reader?.close(); projection?.stop() } catch (_: Exception) {}
        try { overlay?.let { wm.removeView(it) } } catch (_: Exception) {}
        super.onDestroy()
    }
}

data class TranslationFrame(val root: FrameLayout, val output: FrameLayout, val params: WindowManager.LayoutParams)
