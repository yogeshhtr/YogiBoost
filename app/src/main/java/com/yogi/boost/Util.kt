package com.yogi.boost

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** Small saved settings and lists. */
object Store {
    private lateinit var sp: SharedPreferences

    fun init(c: Context) {
        sp = c.getSharedPreferences("yogiboost", Context.MODE_PRIVATE)
    }

    fun int(k: String, d: Int = 0) = sp.getInt(k, d)
    fun setInt(k: String, v: Int) = sp.edit().putInt(k, v).apply()
    fun str(k: String, d: String = "") = sp.getString(k, d) ?: d
    fun setStr(k: String, v: String) = sp.edit().putString(k, v).apply()
    fun bool(k: String, d: Boolean = false) = sp.getBoolean(k, d)
    fun setBool(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()

    fun list(k: String): MutableList<String> {
        val out = ArrayList<String>()
        try {
            val a = JSONArray(sp.getString(k, "[]"))
            for (i in 0 until a.length()) out.add(a.getString(i))
        } catch (_: Exception) {}
        return out
    }

    fun setList(k: String, v: List<String>) {
        val a = JSONArray()
        v.forEach { a.put(it) }
        sp.edit().putString(k, a.toString()).apply()
    }

    /** Adds to the front of a saved list, keeping at most [max]. */
    fun push(k: String, v: String, max: Int = 100) {
        val l = list(k)
        l.add(0, v)
        setList(k, l.take(max))
    }
}

/** Background work and posting back to the screen. */
object Work {
    val pool = Executors.newCachedThreadPool()
    val main = Handler(Looper.getMainLooper())

    fun bg(block: () -> Unit) {
        pool.execute {
            try { block() } catch (_: Throwable) {}
        }
    }

    fun ui(block: () -> Unit) {
        main.post(block)
    }
}

fun now(): String = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US).format(Date())
fun clock(): String = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())

fun Context.note(s: String): TextView = label(s, 13f, C.SUB).apply { setPadding(dp(22), dp(2), dp(22), dp(6)) }

fun Context.fieldLabel(s: String): TextView = label(s, 13f, C.SUB, true).apply { setPadding(dp(4), dp(8), 0, 0) }

/** Monospace text for tool output. */
fun Context.mono(s: String, size: Float = 13f, color: Int = C.TEXT): TextView = label(s, size, color).apply {
    typeface = Typeface.MONOSPACE
    setTextIsSelectable(true)
}

fun Context.errorCard(msg: String): View {
    val c = card(0x33FF8A8A)
    c.addView(label("⚠️  $msg", 15f, C.TEXT))
    return c
}

/** A card with a title and (name, value) rows. Long-press copies everything. */
fun Context.infoCard(title: String, rows: List<Pair<String, String>>, icon: String = ""): LinearLayout {
    val c = card(C.CARD2)
    c.addView(label(if (icon.isEmpty()) title else "$icon  $title", 15f, C.ACCENT, true))
    for ((k, v) in rows) {
        val r = hbox()
        r.setPadding(0, dp(5), 0, dp(5))
        r.gravity = Gravity.TOP
        r.addView(label(k, 13f, C.SUB).lin(0, WRAP, 0.9f))
        val vt = label(v, 14f, C.TEXT, true)
        vt.gravity = Gravity.END
        vt.setTextIsSelectable(true)
        r.addView(vt.lin(0, WRAP, 1.3f))
        c.addView(r)
    }
    c.setOnLongClickListener {
        copy(title + "\n" + rows.joinToString("\n") { "${it.first}: ${it.second}" }, "Copied $title")
        true
    }
    return c
}


/** ✅ ⚠️ ❌ levels used by checks. */
enum class Level(val icon: String, val color: Int) {
    OK("✅", 0xFF8EE3A1.toInt()), WARN("⚠️", 0xFFFFD27F.toInt()), BAD("❌", 0xFFFF8A8A.toInt()), INFO("ℹ️", 0xFF7FB2FF.toInt())
}

/** One finding with a fix. */
class Check(val level: Level, val title: String, val detail: String, val fix: String = "")

fun bytesText(b: Double): String = when {
    b >= 1e12 -> String.format(Locale.US, "%.2f TB", b / 1e12)
    b >= 1e9 -> String.format(Locale.US, "%.1f GB", b / 1e9)
    b >= 1e6 -> String.format(Locale.US, "%.0f MB", b / 1e6)
    b >= 1e3 -> String.format(Locale.US, "%.0f KB", b / 1e3)
    else -> String.format(Locale.US, "%.0f B", b)
}

fun f1(v: Double): String = String.format(Locale.US, "%.1f", v)
fun f0(v: Double): String = String.format(Locale.US, "%.0f", v)

fun duration(ms: Long): String {
    val m = ms / 60000
    return when {
        m < 60 -> "$m min"
        m < 1440 -> "${m / 60} h ${m % 60} min"
        else -> "${m / 1440} d ${(m % 1440) / 60} h"
    }
}

/** A check as a card: icon, title, detail and a 💡 fix. */
fun Context.checkCard(c: Check): View {
    val card = card(if (c.level == Level.BAD) 0x33FF8A8A else if (c.level == Level.WARN) 0x22FFD27F else C.CARD)
    val top = hbox()
    top.gravity = Gravity.TOP
    top.addView(label(c.level.icon, 17f).lin(WRAP, WRAP, r = dp(10)))
    val t = vbox()
    t.addView(label(c.title, 15f, C.TEXT, true))
    if (c.detail.isNotEmpty()) t.addView(label(c.detail, 13f, C.SUB))
    if (c.fix.isNotEmpty()) t.addView(label("💡 " + c.fix, 13f, C.ACCENT).lin(t = dp(4)))
    top.addView(t.lin(0, WRAP, 1f))
    card.addView(top)
    return card
}
