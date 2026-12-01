package com.yogi.boost

import android.content.Context
import kotlin.math.roundToInt

/** A daily snapshot used for the health timeline. */
data class Snap(val t: Long, val score: Int, val capPct: Double, val freeBytes: Long, val cpu: Double, val storageWrite: Double) {
    fun encode() = "$t|$score|$capPct|$freeBytes|$cpu|$storageWrite"

    companion object {
        fun decode(s: String): Snap? = try {
            val p = s.split('|')
            Snap(p[0].toLong(), p[1].toInt(), p[2].toDouble(), p[3].toLong(), p[4].toDouble(), p[5].toDouble())
        } catch (_: Exception) { null }
    }
}

class Part(val name: String, val icon: String, val score: Int, val note: String)

class HealthReport(val score: Int, val parts: List<Part>, val tips: List<Check>)

/** The Phone Health Score: battery, storage, heat, security, performance and upkeep in one number. */
object Health {

    fun snaps(): List<Snap> = Store.list("snaps").mapNotNull { Snap.decode(it) }.sortedBy { it.t }

    /** Estimated battery health in % (null until there's enough data). */
    fun batteryHealth(c: Context): Double? {
        val design = Batt.designCapacity(c)
        if (design <= 0) return null
        val est = Batt.capacityEstimate(Batt.sessions(Batt.samples(c, System.currentTimeMillis() - 60L * 86_400_000L)))
        if (est.isNaN()) return null
        return (est / design * 100).coerceIn(30.0, 110.0)
    }

    /** Linear trend: days until storage is full (null if not filling up). */
    fun daysUntilFull(snaps: List<Snap>): Double? {
        val s = snaps.filter { it.freeBytes > 0 }.takeLast(30)
        if (s.size < 4) return null
        val t0 = s.first().t
        val xs = s.map { (it.t - t0) / 86_400_000.0 }
        val ys = s.map { it.freeBytes.toDouble() }
        val mx = xs.average(); val my = ys.average()
        var sxy = 0.0; var sxx = 0.0
        for (i in xs.indices) { sxy += (xs[i] - mx) * (ys[i] - my); sxx += (xs[i] - mx) * (xs[i] - mx) }
        if (sxx <= 0) return null
        val slope = sxy / sxx                  // bytes per day (negative = filling)
        if (slope >= -1e6) return null         // losing less than 1 MB/day: not a concern
        return ys.last() / -slope
    }

    fun report(c: Context): HealthReport {
        val parts = ArrayList<Part>()
        val tips = ArrayList<Check>()

        // battery
        val bh = batteryHealth(c)
        val r = Batt.read(c)
        val bScore = when {
            bh != null -> ((bh - 60) / 40 * 100).roundToInt().coerceIn(0, 100)
            r.health == android.os.BatteryManager.BATTERY_HEALTH_GOOD -> 85
            else -> 50
        }
        parts.add(Part("Battery", "🔋", bScore, if (bh != null) "≈ ${f0(bh)}% of original capacity" else "Android says: ${r.healthText()}"))
        if (bh != null && bh < 80) tips.add(Check(Level.WARN, "Battery has worn to about ${f0(bh)}%", "Below 80% most phones feel it: shorter days, sudden shutdowns in the cold.",
            "A battery replacement is usually much cheaper than a new phone."))
        if (!Store.bool("monitor", false)) tips.add(Check(Level.INFO, "Turn on the battery monitor", "Yogi Boost needs a few charges to measure real capacity and wear.", "Battery tab → Start monitoring."))

        // storage
        val (total, free) = Sys.storage()
        val freePct = free * 100.0 / total
        val sScore = when { freePct > 25 -> 100; freePct > 15 -> 80; freePct > 10 -> 55; freePct > 5 -> 30; else -> 10 }
        parts.add(Part("Storage", "💾", sScore, "${f0(freePct)}% free (${bytesText(free.toDouble())})"))
        if (freePct < 12) tips.add(Check(Level.WARN, "Storage is almost full (${f0(freePct)}% free)", "Phones slow down and apps crash with under 10% free.",
            "Tools → Storage & cleaning."))
        daysUntilFull(snaps())?.let { d -> if (d < 60) tips.add(Check(Level.WARN, "Storage will be full in about ${d.toInt()} days", "At the rate it's been filling up.", "Move photos and videos to a computer or cloud.")) }

        // heat
        val ts = Sys.thermalStatus(c)
        val hScore = when {
            ts >= 3 -> 20; ts == 2 -> 55; ts == 1 -> 80
            r.temp >= 45 -> 30; r.temp >= 40 -> 65
            else -> 100
        }
        parts.add(Part("Temperature", "🌡️", hScore, "Battery ${f1(r.temp)} °C · ${Sys.thermalWord(ts)}"))
        if (r.temp >= 40) tips.add(Check(Level.WARN, "The phone is warm (${f1(r.temp)} °C)", "Heat is the battery's worst enemy.", "Avoid gaming while charging; remove thick cases."))

        // security
        val sec = Integrity.settingsChecks(c) + Integrity.rootChecks(c).filter { it.level == Level.BAD }
        val secScore = (100 - sec.sumOf { when (it.level) { Level.BAD -> 30; Level.WARN -> 12; else -> 0 }.toInt() }).coerceIn(0, 100)
        parts.add(Part("Security", "🛡️", secScore, "${sec.count { it.level == Level.BAD }} problems, ${sec.count { it.level == Level.WARN }} warnings"))
        tips.addAll(sec.filter { it.level == Level.BAD || it.level == Level.WARN })

        // performance vs your first benchmark
        val bench = Store.list("bench_cpu").mapNotNull { it.substringAfter('|').toDoubleOrNull() }
        // newest result first in the list
        val pScore = if (bench.size >= 2) (bench.first() / bench.last() * 100).roundToInt().coerceIn(0, 100) else 80
        parts.add(Part("Performance", "⚡", pScore, if (bench.size >= 2) "${pScore}% of your first benchmark" else "Run a benchmark in Tools to track this"))
        if (bench.size >= 2 && pScore < 80) tips.add(Check(Level.WARN, "The phone is ${100 - pScore}% slower than when first tested", "Usually heat, a nearly-full storage or a background app.",
            "Restart, free some storage, and run the throttle test in Tools."))

        // upkeep
        val up = Sys.uptimeMs()
        var uScore = 100
        if (up > 7 * 86_400_000L) { uScore -= 30; tips.add(Check(Level.INFO, "Not restarted for ${up / 86_400_000L} days", "A weekly restart clears stuck processes and memory leaks.", "Hold the power button → Restart.")) }
        val mem = Sys.memory(c)
        if (mem.lowMemory) { uScore -= 30; tips.add(Check(Level.WARN, "Memory is running low right now", "Apps will reload when you switch between them.", "Close games and heavy apps, or restart.")) }
        val sleep = Sys.deepSleepShare()
        if (up > 6 * 3_600_000L && sleep < 0.35) { uScore -= 20; tips.add(Check(Level.WARN, "The phone rarely sleeps (${f0(sleep * 100)}% deep sleep)", "Something keeps it awake and drains the battery.",
            "Battery tab → look at screen-off drain; check apps with high background use.")) }
        parts.add(Part("Upkeep", "🧹", uScore.coerceIn(0, 100), "Up ${duration(up)} · ${f0(sleep * 100)}% deep sleep"))

        val weights = mapOf("Battery" to 0.25, "Storage" to 0.2, "Temperature" to 0.15, "Security" to 0.2, "Performance" to 0.1, "Upkeep" to 0.1)
        val score = parts.sumOf { it.score * (weights[it.name] ?: 0.0) }.roundToInt().coerceIn(0, 100)
        val ordered = tips.sortedBy { when (it.level) { Level.BAD -> 0; Level.WARN -> 1; Level.INFO -> 2; Level.OK -> 3 } }
        return HealthReport(score, parts, ordered)
    }

    /** Saves at most one snapshot per day. */
    fun snapshot(c: Context, rep: HealthReport) {
        val list = snaps()
        val now = System.currentTimeMillis()
        if (list.isNotEmpty() && now - list.last().t < 20 * 3_600_000L) return
        val bench = Store.list("bench_cpu").firstOrNull()?.substringAfter('|')?.toDoubleOrNull() ?: 0.0
        val sw = Store.list("bench_storage").firstOrNull()?.split('|')?.getOrNull(1)?.toDoubleOrNull() ?: 0.0
        val s = Snap(now, rep.score, batteryHealth(c) ?: 0.0, Sys.storage().second, bench, sw)
        Store.setList("snaps", (list.map { it.encode() } + s.encode()).takeLast(400))
    }
}
