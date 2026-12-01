package com.yogi.boost

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Live battery, capacity & wear, sessions, drain and charging habits. */
class BatteryTab(private val a: MainActivity) {

    fun build(): View {
        val (sv, col) = a.page()
        col.addView(a.header("Battery", "Live readings, real capacity and wear"))
        val r0 = Batt.read(a)

        // ---- live
        val live = a.card(C.CARD2)
        val top = a.hbox()
        val lvl = a.label("${r0.level}%", 48f, C.ACCENT, true)
        top.addView(lvl.lin(0, WRAP, 1f))
        val st = a.label("", 14f, C.TEXT, true)
        st.gravity = Gravity.END
        top.addView(st.lin(0, WRAP, 1.3f))
        live.addView(top)
        live.addView(a.bar(r0.level / 100f, C.ACCENT, 10))
        val grid = a.vbox()
        live.addView(grid)
        val curLine = LiveLine(a, C.ACCENT2)
        live.addView(a.label("Current (mA) · live", 11f, C.SUB).lin(t = a.dp(8)))
        live.addView(curLine, LinearLayout.LayoutParams(MATCH, a.dp(56)))
        col.addView(live)
        val cells = ArrayList<TextView>()
        val names = listOf("Current", "Power", "Temperature", "Voltage", "Health (Android)", "Charge left", "Cycles", "Technology")
        var row: LinearLayout? = null
        names.forEachIndexed { i, n ->
            if (i % 2 == 0) row = a.hbox().also { grid.addView(it.lin(t = a.dp(6))) }
            val b = a.vbox()
            b.addView(a.label(n, 11f, C.SUB))
            val v = a.label("—", 16f, C.TEXT, true)
            b.addView(v)
            cells.add(v)
            row!!.addView(b.lin(0, WRAP, 1f))
        }
        val logged = f1(Batt.cyclesLogged(Batt.samples(a)))
        fun upd() {
            val r = Batt.read(a)
            lvl.text = "${r.level}%"
            st.text = r.statusText() + if (r.plugged) "\n${r.plugText()}" else ""
            cells[0].text = if (r.currentSupported) "${if (r.ma > 0) "+" else ""}${r.ma} mA" else "not reported"
            cells[0].setTextColor(if (r.ma > 0) C.ACCENT else C.TEXT)
            cells[1].text = if (r.currentSupported) "${f1(r.watts)} W" else "—"
            cells[2].text = "${f1(r.temp)} °C"
            cells[2].setTextColor(when { r.temp >= 42 -> C.RED; r.temp >= 38 -> C.GOLD; else -> C.TEXT })
            cells[3].text = "${f1(r.mv / 1000.0)} V"
            cells[4].text = r.healthText()
            cells[5].text = if (r.cc > 0) "${r.cc / 1000} mAh" else "—"
            cells[6].text = if (r.cycles >= 0) "${r.cycles} (Android)" else "$logged logged"
            cells[7].text = r.tech
            if (r.currentSupported) curLine.add(r.ma.toDouble())
        }
        upd()
        a.ticker = { upd() }

        // ---- monitor
        val on = Store.bool("monitor", false)
        val mon = a.card()
        mon.addView(a.label(if (on) "🟢 Battery monitor is running" else "⚪ Battery monitor is off", 16f, if (on) C.ACCENT else C.TEXT, true))
        mon.addView(a.label("Logs level, current and temperature in the background (tiny battery cost) to measure real capacity, wear, drain and charging habits. Also gives the charge-limit and heat alarms.", 13f, C.SUB))
        mon.addView(a.pill(if (on) "Stop monitoring" else "▶ Start monitoring", if (on) C.KEY_OP else C.ACCENT) {
            Store.setBool("monitor", !on)
            if (!on) { a.askNotify(); Boost.startIfOn(a) } else Boost.stop(a)
            a.show(0)
        }.lin(t = a.dp(8)))
        col.addView(mon)

        // ---- charge limit & heat
        val lim = a.card()
        val limitOn = Store.bool("limit_on", true)
        lim.addView(a.label("🔌 Charge-limit alarm", 15f, C.ACCENT, true))
        lim.addView(a.label("Lithium batteries last longest between 20 % and 80 %. Get a reminder to unplug.", 13f, C.SUB))
        val limits = listOf(70, 75, 80, 85, 90, 95, 100)
        val lr = a.hbox()
        lr.addView(a.picker(limits.map { "Alert at $it %" }, limits.indexOf(Store.int("limit", 80)).coerceAtLeast(2)) { Store.setInt("limit", limits[it]) }.lin(0, WRAP, 1f, r = a.dp(6)))
        lr.addView(a.chip(if (limitOn) "On" else "Off", limitOn) { Store.setBool("limit_on", !limitOn); a.show(0) })
        lim.addView(lr)
        val heats = listOf(38, 40, 42, 45)
        val hotOn = Store.bool("hot_on", true)
        val hr = a.hbox()
        hr.addView(a.picker(heats.map { "Heat alert at $it °C" }, heats.indexOf(Store.int("hot", 42)).coerceAtLeast(2)) { Store.setInt("hot", heats[it]) }.lin(0, WRAP, 1f, r = a.dp(6)))
        hr.addView(a.chip(if (hotOn) "On" else "Off", hotOn) { Store.setBool("hot_on", !hotOn); a.show(0) })
        lim.addView(hr)
        if (!on) lim.addView(a.label("Needs the battery monitor running.", 12f, C.ORANGE))
        col.addView(lim)

        // ---- analysis
        val all = Batt.samples(a, System.currentTimeMillis() - 60L * 86_400_000L)
        val sessions = Batt.sessions(all)
        val design = Batt.designCapacity(a)
        val est = Batt.capacityEstimate(sessions)

        val cap = a.card(C.CARD2)
        cap.addView(a.label("🩺 Battery health (capacity)", 15f, C.ACCENT, true))
        cap.addView(a.resultRow("Design capacity", if (design > 0) "$design mAh" else "unknown — tap to enter"))
        cap.addView(a.resultRow("Measured capacity", if (est.isNaN()) "needs a charge of 15 %+ with monitoring on" else "${f0(est)} mAh"))
        if (!est.isNaN() && design > 0) {
            val h = est / design * 100
            cap.addView(a.resultRow("Health", "${f0(h)} %", when { h >= 85 -> C.GREEN; h >= 75 -> C.GOLD; else -> C.RED }, true))
            cap.addView(a.bar((h / 100).toFloat().coerceIn(0f, 1f), when { h >= 85 -> C.GREEN; h >= 75 -> C.GOLD; else -> C.RED }, 8))
            cap.addView(a.label(when {
                h >= 90 -> "Like new."
                h >= 80 -> "Normal wear. Lasts most of a day."
                h >= 70 -> "Noticeably worn: consider a replacement within a year."
                else -> "Heavily worn: replacing the battery will feel like a new phone."
            }, 13f, C.SUB).lin(t = a.dp(4)))
        }
        cap.addView(a.label("Measured from real charge sessions (charge counter ÷ % added, median of the last 12). It gets more accurate with every charge.", 11f, C.SUB).lin(t = a.dp(6)))
        cap.setOnClickListener { editDesign(design) }
        col.addView(cap)

        Batt.aging(all)?.let { ag ->
            val c = a.card()
            c.addView(a.label("🔮 Wear forecast (next 12 months)", 15f, C.ACCENT, true))
            c.addView(a.label("≈ ${f1(ag.yearLossPct)} % capacity loss per year at your current habits", 18f, C.TEXT, true).lin(t = a.dp(4)))
            c.addView(a.resultRow("From time & heat (calendar)", "${f1(ag.calendarPct)} %"))
            c.addView(a.resultRow("From charge cycles", "${f1(ag.cyclePct)} %  (${f0(ag.cyclesPerYear)} cycles/yr)"))
            c.addView(a.resultRow("Average battery temperature", "${f1(ag.avgTemp)} °C"))
            c.addView(a.resultRow("Time above 40 °C", "${f1(ag.hotShare * 100)} %"))
            c.addView(a.resultRow("Time above 80 % charge", "${f0(ag.highSocShare * 100)} %"))
            c.addView(a.label("Main cause: ${ag.mainCause}. " + when (ag.mainCause) {
                "heat" -> "Keep it cooler: no gaming while charging, no sun, thinner case."
                "high charge" -> "Unplug around 80 % (use the charge-limit alarm), avoid charging to 100 % overnight."
                "charge cycles" -> "Heavy use; normal. Lower brightness and refresh rate help."
                else -> "Your habits are battery-friendly. 👍"
            }, 13f, C.SUB).lin(t = a.dp(6)))
            c.addView(a.label("Estimate from a semi-empirical lithium-ion model (Arrhenius heat factor + state-of-charge + cycles).", 11f, C.SUB).lin(t = a.dp(4)))
            col.addView(c)
        }

        val (onRate, offRate) = Batt.drain(all.filter { it.t > System.currentTimeMillis() - 7L * 86_400_000L })
        if (!onRate.isNaN() || !offRate.isNaN()) {
            val r = Batt.read(a)
            val rows = ArrayList<Pair<String, String>>()
            if (!onRate.isNaN()) rows.add("Screen on" to "${f1(onRate)} %/h  →  ${f1(100 / onRate)} h per full charge")
            if (!offRate.isNaN()) rows.add("Screen off (standby)" to "${f1(offRate)} %/h")
            if (!onRate.isNaN() && !r.plugged) rows.add("Left now (screen on)" to "${f1(r.level / onRate)} h")
            if (!offRate.isNaN() && offRate > 1.5) rows.add("⚠️ Standby drain" to "High — an app keeps the phone awake")
            rows.add("Deep sleep since boot" to "${f0(Sys.deepSleepShare() * 100)} %")
            col.addView(a.infoCard("Drain (last 7 days)", rows, "📉"))
        }

        // charts
        val last2 = all.filter { it.t > System.currentTimeMillis() - 2 * 86_400_000L }
        if (last2.size >= 3) {
            val bands = Batt.sessions(last2).filter { it.charging }.map { it.start to it.end }
            col.addView(a.section("LAST 48 HOURS · green = charging"))
            val ch = a.card()
            ch.addView(a.label("Charge level", 12f, C.SUB))
            ch.addView(LineChart(a, last2.map { it.t to it.level.toDouble() }, C.ACCENT, "%", 0.0, 100.0, bands), LinearLayout.LayoutParams(MATCH, a.dp(140)))
            ch.addView(a.label("Temperature", 12f, C.SUB).lin(t = a.dp(8)))
            ch.addView(LineChart(a, last2.map { it.t to it.temp }, C.ORANGE, "°", null, null, bands), LinearLayout.LayoutParams(MATCH, a.dp(110)))
            col.addView(ch)
        }

        // sessions
        val charges = sessions.filter { it.charging && it.delta >= 3 }.takeLast(10).reversed()
        if (charges.isNotEmpty()) {
            col.addView(a.section("CHARGING SESSIONS"))
            val f = SimpleDateFormat("d MMM HH:mm", Locale.US)
            val c = a.card()
            for (s in charges) {
                val capTxt = if (s.delta >= 15 && s.mah > 0) " · ≈${f0(s.mah / (s.delta / 100.0))} mAh full" else ""
                c.addView(a.label("${f.format(Date(s.start))}  ·  ${s.fromLevel}% → ${s.toLevel}%  in ${duration(s.end - s.start)}", 14f, C.TEXT, true).lin(t = a.dp(6)))
                c.addView(a.label("+${f0(s.mah)} mAh · avg ${f0(s.avgMa)} mA · max ${f1(s.maxTemp)} °C$capTxt", 12f, if (s.maxTemp >= 42) C.ORANGE else C.SUB))
            }
            col.addView(c)
            // habits
            val full = sessions.count { it.charging && it.toLevel >= 99 && it.minutes > 120 }
            val hot = charges.count { it.maxTemp >= 40 }
            val deep = sessions.count { it.charging && it.fromLevel <= 10 }
            val score = (100 - full * 8 - hot * 10 - deep * 6).coerceIn(0, 100)
            col.addView(a.infoCard("Charging habits score: $score / 100", listOf(
                "Long stays at 100 %" to "$full times",
                "Charged while hot (40 °C+)" to "$hot times",
                "Charged from almost empty (≤10 %)" to "$deep times",
                "Tip" to when {
                    full > hot && full > deep -> "Unplug around 80–90 %; turn on 'Adaptive/Protect battery' charging if your phone has it."
                    hot >= deep && hot > 0 -> "Charge in a cool place, without games or a thick case."
                    deep > 0 -> "Plug in before 20 %; deep discharges stress the battery."
                    else -> "Great habits! 🌱"
                }
            ), "🌱"))
        }
        col.addView(a.note("Current readings come straight from the battery chip. A few phones report them roughly or not at all; capacity then uses Android's charge counter."))
        return sv
    }

    private fun editDesign(cur: Int) {
        val e = a.input("Design capacity in mAh (e.g. 5000)", true, if (cur > 0) cur.toString() else "")
        AlertDialog.Builder(a).setTitle("Battery design capacity").setMessage("It's on the box or the maker's spec page. Leave empty to use what Android reports.")
            .setView(a.padded(e))
            .setPositiveButton("Save") { _, _ -> Store.setInt("design_mah", e.text.toString().toIntOrNull() ?: 0); a.show(0) }
            .setNegativeButton("Cancel", null).show()
    }
}
