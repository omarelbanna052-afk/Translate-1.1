package com.screentranslator

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.*
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.*
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlin.concurrent.thread
import kotlin.math.abs

class BubbleService : Service() {
    private lateinit var windows: WindowManager
    private var bubble: TextView? = null
    private var result: View? = null
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private val main = Handler(Looper.getMainLooper())
    private var busy = false
    private var alive = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>("data")
        if (data == null || projection != null) { if (projection == null) stopSelf(); return START_NOT_STICKY }
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel("bubble", "مترجم الشاشة", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, "bubble")
            .setSmallIcon(R.drawable.ic_fg).setContentTitle("مترجم الشاشة شغال").build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, notification)

        val manager = getSystemService(MediaProjectionManager::class.java)
        projection = manager.getMediaProjection(intent.getIntExtra("code", Activity.RESULT_CANCELED), data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, main)
        val m = metrics()
        display = projection?.createVirtualDisplay("screen", m.widthPixels, m.heightPixels, m.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, null, null, main)
        windows = getSystemService(WindowManager::class.java)
        showBubble()
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun metrics() = DisplayMetrics().also {
        getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(it)
    }

    private fun params(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.LEFT }

    private fun showBubble() {
        val size = (60 * resources.displayMetrics.density).toInt()
        val p = params(size, size, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply { x = 20; y = 300 }
        val view = TextView(this).apply {
            text = "ترجم"; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(Color.parseColor("#4F46E5"))
            }
        }
        var startX = 0; var startY = 0; var downX = 0f; var downY = 0f; var moved = false
        view.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { startX = p.x; startY = p.y; downX = e.rawX; downY = e.rawY; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (abs(dx) > 20 || abs(dy) > 20) moved = true
                    if (moved) { p.x = startX + dx.toInt(); p.y = startY + dy.toInt(); windows.updateViewLayout(v, p) }
                }
                MotionEvent.ACTION_UP -> if (!moved) capture()
            }
            true
        }
        windows.addView(view, p)
        bubble = view
    }

    private fun capture() {
        if (busy) return
        busy = true
        closeResult()
        bubble?.visibility = View.INVISIBLE
        main.postDelayed({
            val m = metrics()
            val reader = ImageReader.newInstance(m.widthPixels, m.heightPixels, PixelFormat.RGBA_8888, 2)
            var done = false
            fun finish(bitmap: Bitmap?) {
                if (done) return
                done = true
                display?.surface = null
                reader.close()
                bubble?.visibility = View.VISIBLE
                if (bitmap == null) fail("مقدرتش أصور الشاشة") else translate(bitmap)
            }
            reader.setOnImageAvailableListener({
                if (!done) it.acquireLatestImage()?.use { image ->
                    val plane = image.planes[0]
                    val rowWidth = plane.rowStride / plane.pixelStride
                    val full = Bitmap.createBitmap(rowWidth, image.height, Bitmap.Config.ARGB_8888)
                    full.copyPixelsFromBuffer(plane.buffer)
                    val cropped = Bitmap.createBitmap(full, 0, 0, image.width, image.height)
                    main.post { finish(cropped) }
                }
            }, Handler(HandlerThread("capture").apply { start() }.looper).also { handler ->
                main.postDelayed({ handler.looper.quitSafely() }, 4000)
            })
            display?.resize(m.widthPixels, m.heightPixels, m.densityDpi)
            display?.surface = reader.surface
            main.postDelayed({ finish(null) }, 3000)
        }, 250)
    }

    private fun translate(bitmap: Bitmap) {
        val prefs = getSharedPreferences("lang", MODE_PRIVATE)
        val from = prefs.getString("from", "en")!!
        val to = prefs.getString("to", "ar")!!
        bubble?.text = "…"
        thread {
            val translator = Translation.getClient(
                TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build())
            try {
                Tasks.await(translator.downloadModelIfNeeded())
                val blocks = readScreen(this, bitmap, from)
                val translated = blocks.map { Block(Tasks.await(translator.translate(it.text)), it.box) }
                main.post {
                    if (!alive) return@post
                    if (translated.isEmpty()) fail("ملقيتش كلام على الشاشة") else showResult(translated)
                }
            } catch (e: Exception) {
                main.post { if (alive) fail("حصلت مشكلة. اتأكد من الإنترنت أول مرة") }
            } finally {
                translator.close()
                main.post { busy = false; bubble?.text = "ترجم" }
            }
        }
    }

    private fun fail(message: String) {
        busy = false
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    /** بيكتب الترجمة فوق مكان الكلام الأصلي */
    private fun showResult(blocks: List<Block>) {
        val layer = FrameLayout(this).apply {
            setBackgroundColor(Color.argb(60, 0, 0, 0))
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setOnClickListener { closeResult() }
        }
        val p = params(-1, -1, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        if (Build.VERSION.SDK_INT >= 28) p.layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        windows.addView(layer, p)
        result = layer
        layer.post {
            val origin = IntArray(2).also { layer.getLocationOnScreen(it) }
            for (block in blocks) {
                val view = TextView(this).apply {
                    text = block.text
                    setTextColor(Color.BLACK)
                    setBackgroundColor(Color.WHITE)
                    textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                    gravity = Gravity.CENTER
                    setAutoSizeTextTypeUniformWithConfiguration(8, 22, 1, TypedValue.COMPLEX_UNIT_SP)
                }
                layer.addView(view, FrameLayout.LayoutParams(block.box.width(), block.box.height()).apply {
                    leftMargin = block.box.left - origin[0]
                    topMargin = block.box.top - origin[1]
                })
            }
        }
    }

    private fun closeResult() {
        result?.let { windows.removeView(it) }
        result = null
    }

    override fun onDestroy() {
        alive = false
        if (::windows.isInitialized) { closeResult(); bubble?.let { windows.removeView(it) } }
        display?.release()
        projection?.stop()
        super.onDestroy()
    }
}
