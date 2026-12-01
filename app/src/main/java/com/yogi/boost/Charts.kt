package com.yogi.boost

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A time chart: one line, optional shaded "charging" bands, min/max labels. */
@SuppressLint("ViewConstructor")
class LineChart(
    ctx: Context, private val pts: List<Pair<Long, Double>>, private val color: Int, private val unit: String,
    private val fixedMin: Double? = null, private val fixedMax: Double? = null, private val bands: List<Pair<Long, Long>> = emptyList()
) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@LineChart.color; style = Paint.Style.STROKE; strokeWidth = 2 * d }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = (this@LineChart.color and 0x00FFFFFF) or 0x30000000 }
    private val band = Paint().apply { this.color = 0x1A7CF08C }
    private val grid = Paint().apply { this.color = 0x22FFFFFF }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = C.SUB; textSize = 10 * d }

    override fun onDraw(c: Canvas) {
        if (pts.size < 2 || width == 0) {
            txt.textAlign = Paint.Align.CENTER
            c.drawText("Not enough data yet", width / 2f, height / 2f, txt)
            return
        }
        val t0 = pts.first().first
        val t1 = pts.last().first.coerceAtLeast(t0 + 1)
        var lo = fixedMin ?: pts.minOf { it.second }
        var hi = fixedMax ?: pts.maxOf { it.second }
        if (hi - lo < 1e-9) { hi += 1; lo -= 1 }
        val top = 6 * d
        val bottom = height - 14 * d
        fun x(t: Long) = ((t - t0).toDouble() / (t1 - t0) * width).toFloat()
        fun y(v: Double) = (bottom - (v - lo) / (hi - lo) * (bottom - top)).toFloat()
        for ((a, b) in bands) c.drawRect(x(a.coerceAtLeast(t0)), top, x(b.coerceAtMost(t1)), bottom, band)
        for (k in 0..3) { val yy = top + (bottom - top) * k / 3; c.drawLine(0f, yy, width.toFloat(), yy, grid) }
        val p = Path()
        val f = Path()
        pts.forEachIndexed { i, (t, v) ->
            if (i == 0) { p.moveTo(x(t), y(v)); f.moveTo(x(t), bottom); f.lineTo(x(t), y(v)) } else { p.lineTo(x(t), y(v)); f.lineTo(x(t), y(v)) }
        }
        f.lineTo(x(pts.last().first), bottom)
        f.close()
        c.drawPath(f, fill)
        c.drawPath(p, line)
        txt.textAlign = Paint.Align.LEFT
        c.drawText("${fmt(hi)}$unit", 2 * d, top + 10 * d, txt)
        c.drawText("${fmt(lo)}$unit", 2 * d, bottom - 2 * d, txt)
        val span = t1 - t0
        val df = SimpleDateFormat(if (span > 2 * 86_400_000L) "d MMM" else "HH:mm", Locale.US)
        c.drawText(df.format(Date(t0)), 2 * d, height - 2 * d, txt)
        txt.textAlign = Paint.Align.RIGHT
        c.drawText(df.format(Date(t1)), width - 2 * d, height - 2 * d, txt)
    }

    private fun fmt(v: Double) = if (Math.abs(v) >= 100) String.format(Locale.US, "%.0f", v) else String.format(Locale.US, "%.1f", v)
}

/** A live line that scrolls (last [maxPoints] values). */
@SuppressLint("ViewConstructor")
class LiveLine(ctx: Context, private val color: Int, private val maxPoints: Int = 60) : View(ctx) {
    private val values = ArrayList<Double>()
    private val d = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@LiveLine.color; style = Paint.Style.STROKE; strokeWidth = 2 * d }
    private val zero = Paint().apply { this.color = 0x33FFFFFF }

    fun add(v: Double) {
        values.add(v)
        while (values.size > maxPoints) values.removeAt(0)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        if (values.size < 2) return
        var lo = values.minOrNull()!!
        var hi = values.maxOrNull()!!
        if (lo > 0) lo = 0.0
        if (hi < 0) hi = 0.0
        if (hi - lo < 1e-9) hi = lo + 1
        fun y(v: Double) = (height - 2 * d - (v - lo) / (hi - lo) * (height - 4 * d)).toFloat()
        c.drawLine(0f, y(0.0), width.toFloat(), y(0.0), zero)
        val p = Path()
        values.forEachIndexed { i, v ->
            val x = i.toFloat() / (maxPoints - 1) * width
            if (i == 0) p.moveTo(x, y(v)) else p.lineTo(x, y(v))
        }
        c.drawPath(p, line)
    }
}

/** Score ring: 0–100 with a colour from red to green. */
@SuppressLint("ViewConstructor")
class ScoreRing(ctx: Context, private val score: Int, private val caption: String) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 16 * d; this.color = 0x22FFFFFF }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 16 * d; strokeCap = Paint.Cap.ROUND }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = C.TEXT; textSize = 46 * d; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = C.SUB; textSize = 13 * d; textAlign = Paint.Align.CENTER }

    override fun onDraw(c: Canvas) {
        val r = minOf(width, height) / 2f - 14 * d
        val cx = width / 2f
        val cy = height / 2f
        val rect = android.graphics.RectF(cx - r, cy - r, cx + r, cy + r)
        c.drawArc(rect, 135f, 270f, false, track)
        arc.color = when { score >= 80 -> C.ACCENT; score >= 60 -> C.GOLD; score >= 40 -> C.ORANGE; else -> C.RED }
        c.drawArc(rect, 135f, 270f * score / 100f, false, arc)
        c.drawText("$score", cx, cy + 14 * d, big)
        c.drawText(caption, cx, cy + 38 * d, small)
    }
}
