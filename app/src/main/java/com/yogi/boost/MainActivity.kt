package com.yogi.boost

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

/** Five tabs: Battery, Health, Device, Security, Tools. */
class MainActivity : AppCompatActivity() {
    val handler = Work.main

    private lateinit var content: FrameLayout
    private val nav = mutableListOf<Pair<TextView, TextView>>()
    var current = -1
        private set
    private val tabs = listOf("🔋" to "Battery", "🩺" to "Health", "📱" to "Device", "🛡️" to "Security", "🧰" to "Tools")

    private var subBack: (() -> Unit)? = null
    var onLeave: (() -> Unit)? = null

    /** Called every second while the app is open. */
    var ticker: (() -> Unit)? = null

    /** The button test listens to hardware keys. */
    var keyListener: ((KeyEvent) -> Boolean)? = null

    private val tick = object : Runnable {
        override fun run() {
            try { ticker?.invoke() } catch (_: Exception) {}
            handler.postDelayed(this, 1000)
        }
    }

    private val back = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            val sb = subBack
            when {
                sb != null -> { subBack = null; sb() }
                current != 0 -> show(0)
                else -> {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        Boost.channels(this)
        window.statusBarColor = C.BG
        window.navigationBarColor = C.NAV

        val root = vbox()
        root.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(C.BG, C.BG2, C.NAV))
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val bar = hbox()
        bar.setBackgroundColor(C.NAV)
        bar.setPadding(0, dp(5), 0, dp(5))
        tabs.forEachIndexed { i, (icon, name) ->
            val item = vbox()
            item.gravity = Gravity.CENTER
            item.background = ripple(0x00000000, 14f)
            item.setPadding(0, dp(3), 0, dp(3))
            item.setOnClickListener { if (i != current || subBack != null) { item.tick(); show(i) } }
            val ic = label(icon, 20f)
            ic.gravity = Gravity.CENTER
            val tx = label(name, 11f, C.SUB, true)
            tx.gravity = Gravity.CENTER
            item.addView(ic)
            item.addView(tx)
            bar.addView(item, LinearLayout.LayoutParams(0, WRAP, 1f))
            nav.add(ic to tx)
        }
        root.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP))
        setContentView(root)
        onBackPressedDispatcher.addCallback(this, back)
        Boost.startIfOn(this)
        Boost.scheduleCheckup(this)
        show(Store.int("tab", 0).coerceIn(0, tabs.size - 1))
    }

    fun canNotify(): Boolean = Build.VERSION.SDK_INT < 33 ||
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun askNotify() {
        if (Build.VERSION.SDK_INT >= 33 && !canNotify()) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
    }

    fun askMic() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 4)
    }

    /** Opens the "Usage access" screen (needed for app usage and app sizes). */
    fun askUsage() {
        toast("Find Yogi Boost in the list and allow it")
        try {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).setData(Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            try { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } catch (_: Exception) {}
        }
    }

    fun openAppSettings(pkg: String) {
        try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) } catch (_: Exception) { toast("Can't open") }
    }

    fun open(intent: Intent) {
        try { startActivity(intent) } catch (_: Exception) { toast("Not available on this phone") }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (current >= 0 && subBack == null) show(current)
    }

    fun show(i: Int) {
        onLeave?.invoke()
        onLeave = null
        ticker = null
        keyListener = null
        subBack = null
        current = i
        Store.setInt("tab", i)
        val v: View = when (i) {
            0 -> BatteryTab(this).build()
            1 -> HealthTab(this).build()
            2 -> DeviceTab(this).build()
            3 -> SecurityTab(this).build()
            else -> ToolsTab(this).build()
        }
        setPage(v)
        nav.forEachIndexed { j, (ic, tx) ->
            val on = j == i
            tx.setTextColor(if (on) C.ACCENT else C.SUB)
            ic.alpha = if (on) 1f else 0.5f
            ic.scaleX = if (on) 1.15f else 1f
            ic.scaleY = if (on) 1.15f else 1f
        }
    }

    private fun setPage(v: View) {
        content.removeAllViews()
        content.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    fun openSub(v: View, onBack: () -> Unit) {
        onLeave?.invoke()
        onLeave = null
        ticker = null
        keyListener = null
        setPage(v)
        subBack = onBack
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val l = keyListener
        if (l != null && l(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        back.isEnabled = true
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    override fun onDestroy() {
        onLeave?.invoke()
        super.onDestroy()
    }
}
