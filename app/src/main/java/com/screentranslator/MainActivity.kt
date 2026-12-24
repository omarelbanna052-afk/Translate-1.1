package com.screentranslator

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*

class MainActivity : Activity() {
    private lateinit var from: Spinner
    private lateinit var to: Spinner

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad * 2, pad, pad)
        }
        fun label(t: String, size: Float) = TextView(this).apply {
            text = t; textSize = size; gravity = Gravity.CENTER; setPadding(0, pad / 2, 0, pad / 4)
        }.also { box.addView(it) }
        fun spinner(items: List<Pair<String, String>>) = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items.map { it.second })
        }.also { box.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        fun button(t: String, action: () -> Unit) = Button(this).apply {
            text = t; setOnClickListener { action() }
        }.also { box.addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = pad / 2 }) }

        box.addView(ImageView(this).apply { setImageResource(R.mipmap.ic_launcher) }, pad * 4, pad * 4)
        label("مترجم الشاشة", 24f)
        label("من لغة", 16f); from = spinner(SOURCES)
        label("إلى لغة", 16f); to = spinner(LANGUAGES)
        val prefs = getSharedPreferences("lang", MODE_PRIVATE)
        from.setSelection(SOURCES.indexOfFirst { it.first == prefs.getString("from", "en") }.coerceAtLeast(0))
        to.setSelection(LANGUAGES.indexOfFirst { it.first == prefs.getString("to", "ar") }.coerceAtLeast(0))
        button("شغّل الزرار العايم") { start() }
        button("إيقاف") { stopService(Intent(this, BubbleService::class.java)) }
        label("افتح أي تطبيق ودوس على الزرار العايم (ترجم). دوس على الترجمة علشان تقفلها. أول مرة محتاجة إنترنت لتحميل اللغة.", 14f)
        setContentView(ScrollView(this).apply { addView(box) })
    }

    private fun start() {
        val source = SOURCES[from.selectedItemPosition].first
        val target = LANGUAGES[to.selectedItemPosition].first
        if (source == target) return toast("اختار لغتين مختلفتين")
        getSharedPreferences("lang", MODE_PRIVATE).edit().putString("from", source).putString("to", target).apply()
        if (!Settings.canDrawOverlays(this)) {
            toast("فعّل إذن الظهور فوق التطبيقات وارجع دوس تاني")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        val manager = getSystemService(MediaProjectionManager::class.java)
        stopService(Intent(this, BubbleService::class.java))
        startActivityForResult(manager.createScreenCaptureIntent(), 1)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 1 || resultCode != RESULT_OK || data == null) return
        startForegroundService(Intent(this, BubbleService::class.java).putExtra("code", resultCode).putExtra("data", data))
        moveTaskToBack(true)
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
}
