package com.yogi.boost

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import java.io.File
import kotlin.math.abs
import kotlin.math.exp

/** One battery reading. mA > 0 = charging, < 0 = draining. */
data class Sample(
    val t: Long, val level: Int, val mv: Int, val temp: Double, val ma: Int,
    val status: Int, val plug: Int, val screen: Boolean, val cc: Int
) {
    val plugged get() = plug != 0
    fun encode() = "$t,$level,$mv,$temp,$ma,$status,$plug,${if (screen) 1 else 0},$cc"

    companion object {
        fun decode(s: String): Sample? = try {
            val p = s.split(',')
            Sample(p[0].toLong(), p[1].toInt(), p[2].toInt(), p[3].toDouble(), p[4].toInt(), p[5].toInt(), p[6].toInt(), p[7] == "1", p[8].toInt())
        } catch (_: Exception) { null }
    }
}

/** Everything Android tells us about the battery right now. */
class Reading(
    val level: Int, val mv: Int, val temp: Double, val ma: Int, val avgMa: Int, val status: Int, val plug: Int,
    val health: Int, val tech: String, val cc: Int, val energyNwh: Long, val cycles: Int, val present: Boolean,
    val chargeLeftMs: Long, val currentSupported: Boolean
) {
    val plugged get() = plug != 0
    val charging get() = status == BatteryManager.BATTERY_STATUS_CHARGING
    val watts get() = mv / 1000.0 * abs(ma) / 1000.0

    fun statusText() = when (status) {
        BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
        BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
        BatteryManager.BATTERY_STATUS_FULL -> "Full"
        BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Plugged, not charging"
        else -> "Unknown"
    }

    fun plugText() = when (plug) {
        BatteryManager.BATTERY_PLUGGED_AC -> "Wall charger"
        BatteryManager.BATTERY_PLUGGED_USB -> "USB (computer)"
        BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
        8 -> "Dock"
        else -> "Not plugged"
    }

    fun healthText() = when (health) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheating!"
        BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage!"
        BatteryManager.BATTERY_HEALTH_COLD -> "Too cold"
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "Failure"
        else -> "Unknown"
    }
}

class Session(
    val start: Long, val end: Long, val charging: Boolean, val fromLevel: Int, val toLevel: Int,
    val mah: Double, val avgMa: Double, val maxTemp: Double, val screenOnMs: Long, val ccBased: Boolean
) {
    val minutes get() = (end - start) / 60000.0
    val delta get() = toLevel - fromLevel
}

class Aging(
    val yearLossPct: Double, val calendarPct: Double, val cyclePct: Double,
    val avgTemp: Double, val hotShare: Double, val highSocShare: Double, val cyclesPerYear: Double, val mainCause: String
)

object Batt {

    @SuppressLint("PrivateApi")
    fun designCapacity(c: Context): Int {
        val manual = Store.int("design_mah", 0)
        if (manual > 0) return manual
        return try {
            val cls = Class.forName("com.android.internal.os.PowerProfile")
            val pp = cls.getConstructor(Context::class.java).newInstance(c)
            val v = cls.getMethod("getBatteryCapacity").invoke(pp) as Double
            if (v > 500) v.toInt() else 0
        } catch (_: Throwable) { 0 }
    }

    /** Raw current → mA with the right sign (vendors report µA or mA, + or −). */
    fun toMa(raw: Int, status: Int, plugged: Boolean): Int {
        if (raw == Int.MIN_VALUE || raw == Int.MAX_VALUE || raw == 0) return 0
        val m = if (abs(raw) > 20000) raw / 1000 else raw
        val into = status == BatteryManager.BATTERY_STATUS_CHARGING || (plugged && status != BatteryManager.BATTERY_STATUS_DISCHARGING && status != BatteryManager.BATTERY_STATUS_FULL)
        return if (into) abs(m) else -abs(m)
    }

    fun read(c: Context): Reading {
        val i: Intent? = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val bm = c.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100)?.takeIf { it > 0 } ?: 100
        val level = (i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1) * 100 / scale
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, 0) ?: 0
        val plug = i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val rawNow = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val rawAvg = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
        val cc = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER).let { if (it == Int.MIN_VALUE || it <= 0) -1 else it }
        val energy = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_ENERGY_COUNTER)
        val cycles = if (Build.VERSION.SDK_INT >= 34) i?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1) ?: -1 else -1
        val left = if (Build.VERSION.SDK_INT >= 28) bm.computeChargeTimeRemaining() else -1L
        return Reading(
            level = level,
            mv = i?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0,
            temp = (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0,
            ma = toMa(rawNow, status, plug != 0),
            avgMa = toMa(rawAvg, status, plug != 0),
            status = status,
            plug = plug,
            health = i?.getIntExtra(BatteryManager.EXTRA_HEALTH, 0) ?: 0,
            tech = i?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY) ?: "—",
            cc = cc,
            energyNwh = if (energy == Long.MIN_VALUE) -1 else energy,
            cycles = cycles,
            present = i?.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true) ?: true,
            chargeLeftMs = left,
            currentSupported = rawNow != Int.MIN_VALUE && rawNow != 0
        )
    }

    // ------------------------------------------------------------ the log

    private fun file(c: Context) = File(c.filesDir, "battery.csv")

    fun append(c: Context, s: Sample) {
        val f = file(c)
        f.appendText(s.encode() + "\n")
        if (f.length() > 3_000_000) {
            val keep = f.readLines().takeLast(30000)
            f.writeText(keep.joinToString("\n", postfix = "\n"))
        }
    }

    fun samples(c: Context, sinceMs: Long = 0): List<Sample> {
        val f = file(c)
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull { Sample.decode(it) }.filter { it.t >= sinceMs }
    }

    fun clearLog(c: Context) {
        file(c).delete()
    }

    // ------------------------------------------------------------ analysis (pure)

    /** Splits the log into charging and draining stretches. */
    fun sessions(list: List<Sample>, maxGapMs: Long = 2 * 3_600_000L): List<Session> {
        val out = ArrayList<Session>()
        var i = 0
        while (i < list.size) {
            var j = i
            while (j + 1 < list.size && list[j + 1].plugged == list[i].plugged && list[j + 1].t - list[j].t <= maxGapMs) j++
            if (j > i) {
                val seg = list.subList(i, j + 1)
                val first = seg.first()
                val last = seg.last()
                var mahI = 0.0
                var onMs = 0L
                for (k in 1 until seg.size) {
                    val dt = (seg[k].t - seg[k - 1].t) / 3_600_000.0
                    mahI += seg[k - 1].ma * dt
                    if (seg[k - 1].screen) onMs += seg[k].t - seg[k - 1].t
                }
                val ccOk = first.cc > 0 && last.cc > 0
                val mah = if (ccOk) (last.cc - first.cc) / 1000.0 else mahI
                val hours = (last.t - first.t) / 3_600_000.0
                out.add(Session(first.t, last.t, first.plugged, first.level, last.level, mah,
                    if (hours > 0) mahI / hours else 0.0, seg.maxOf { it.temp }, onMs, ccOk))
            }
            i = j + 1
        }
        return out
    }

    /** Estimated real capacity (mAh): charge added ÷ % added, median of good sessions. */
    fun capacityEstimate(sessions: List<Session>): Double {
        val est = sessions.filter { it.charging && it.delta >= 15 && it.mah > 0 }
            .map { it.mah / (it.delta / 100.0) }
            .filter { it in 500.0..20000.0 }
            .takeLast(12)
            .sorted()
        return if (est.isEmpty()) Double.NaN else est[est.size / 2]
    }

    /** Full cycles counted from the log: every 100 % drained = 1 cycle. */
    fun cyclesLogged(list: List<Sample>): Double {
        var drop = 0
        for (k in 1 until list.size) {
            val d = list[k - 1].level - list[k].level
            if (d > 0 && !list[k].plugged) drop += d
        }
        return drop / 100.0
    }

    /** Average drain in %/hour with the screen on and off (discharging only). */
    fun drain(list: List<Sample>): Pair<Double, Double> {
        var onPct = 0.0; var onH = 0.0; var offPct = 0.0; var offH = 0.0
        for (k in 1 until list.size) {
            val a = list[k - 1]
            val b = list[k]
            if (a.plugged || b.plugged) continue
            val h = (b.t - a.t) / 3_600_000.0
            if (h <= 0 || h > 3) continue
            val d = (a.level - b.level).toDouble()
            if (a.screen) { onPct += d; onH += h } else { offPct += d; offH += h }
        }
        return (if (onH > 0.2) onPct / onH else Double.NaN) to (if (offH > 0.5) offPct / offH else Double.NaN)
    }

    /**
     * Semi-empirical lithium-ion aging estimate. Calendar aging grows with temperature (Arrhenius,
     * Ea ≈ 50 kJ/mol) and with high state of charge; cycle aging ≈ 0.04 % per full cycle at 25 °C.
     * Calibrated so a phone kept at 25 °C and 50 % loses about 2 %/year to calendar aging.
     */
    fun aging(list: List<Sample>): Aging? {
        if (list.size < 20) return null
        val span = (list.last().t - list.first().t) / 3_600_000.0
        if (span < 6) return null
        var calW = 0.0; var hours = 0.0; var tempSum = 0.0; var hot = 0.0; var high = 0.0
        var heatExtra = 0.0; var socExtra = 0.0
        for (k in 1 until list.size) {
            val a = list[k - 1]
            val h = (list[k].t - a.t) / 3_600_000.0
            if (h <= 0 || h > 3) continue
            val arr = arrhenius(a.temp)
            val soc = a.level / 100.0
            val socF = 0.4 + 1.2 * soc
            calW += arr * socF * h
            heatExtra += (arr - 1).coerceAtLeast(0.0) * socF * h
            socExtra += arr * (socF - 1).coerceAtLeast(0.0) * h
            hours += h
            tempSum += a.temp * h
            if (a.temp >= 40) hot += h
            if (a.level >= 80) high += h
        }
        if (hours < 6) return null
        val calendar = 2.0 * calW / hours                                // % per year
        val cycles = cyclesLogged(list)
        val cyclesPerYear = cycles / hours * 8766
        val avgT = tempSum / hours
        val cycle = cyclesPerYear * 0.04 * Math.sqrt(arrhenius(avgT))
        val heatPart = 2.0 * heatExtra / hours
        val socPart = 2.0 * socExtra / hours
        val cause = when {
            heatPart >= socPart && heatPart >= cycle && heatPart > 0.5 -> "heat"
            socPart >= cycle && socPart > 0.5 -> "high charge"
            cycle > 1 -> "charge cycles"
            else -> "normal aging"
        }
        return Aging(calendar + cycle, calendar, cycle, avgT, hot / hours, high / hours, cyclesPerYear, cause)
    }

    fun arrhenius(tempC: Double): Double =
        exp(50000.0 / 8.314 * (1 / 298.15 - 1 / (tempC.coerceIn(-20.0, 70.0) + 273.15)))

    /** Charger rating from battery-side watts. */
    fun chargerWord(w: Double): String = when {
        w < 2.5 -> "Very slow (old USB port or bad cable)"
        w < 7 -> "Slow (5 W class)"
        w < 15 -> "Normal (10 W class)"
        w < 25 -> "Fast (18–25 W class)"
        else -> "Very fast (25 W+)"
    }
}
