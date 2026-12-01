package com.yogi.boost

import android.os.Build
import android.view.View
import android.widget.LinearLayout

/** Phone Health Score, what to fix, the health timeline and the buyer report. */
class HealthTab(private val a: MainActivity) {

    fun build(): View {
        val (sv, col) = a.page()
        col.addView(a.header("Health", "One score for your whole phone"))
        val body = a.vbox()
        body.addView(a.note("Checking…"))
        col.addView(body)
        Work.bg {
            val rep = try { Health.report(a) } catch (e: Exception) { null }
            if (rep != null) try { Health.snapshot(a, rep) } catch (_: Exception) {}
            Work.ui { if (a.current == 1) fill(body, rep) }
        }
        return sv
    }

    private fun fill(body: LinearLayout, rep: HealthReport?) {
        body.removeAllViews()
        if (rep == null) { body.addView(a.errorCard("Couldn't build the report")); return }
        val c = a.card(C.CARD2)
        c.addView(ScoreRing(a, rep.score, when {
            rep.score >= 85 -> "Excellent shape"
            rep.score >= 70 -> "Good, a few things to do"
            rep.score >= 50 -> "Needs care"
            else -> "Needs attention"
        }), LinearLayout.LayoutParams(MATCH, a.dp(220)))
        for (p in rep.parts) {
            val r = a.hbox()
            r.addView(a.label("${p.icon} ${p.name}", 14f, C.TEXT, true).lin(a.dp(120), WRAP))
            val b = a.vbox()
            b.addView(a.bar(p.score / 100f, when { p.score >= 80 -> C.ACCENT; p.score >= 55 -> C.GOLD; else -> C.RED }, 8))
            b.addView(a.label(p.note, 11f, C.SUB))
            r.addView(b.lin(0, WRAP, 1f))
            r.addView(a.label("${p.score}", 14f, C.TEXT, true).lin(a.dp(36), WRAP, l = a.dp(8)))
            c.addView(r.lin(t = a.dp(8)))
        }
        body.addView(c)

        if (rep.tips.isNotEmpty()) {
            body.addView(a.section("WHAT TO DO"))
            for (t in rep.tips.take(10)) body.addView(a.checkCard(t))
        } else body.addView(a.note("🎉 Nothing to fix right now."))

        val snaps = Health.snaps()
        body.addView(a.section("HEALTH OVER TIME"))
        val tl = a.card()
        if (snaps.size < 2) tl.addView(a.label("Open this tab on different days: Yogi Boost saves one snapshot a day and draws your phone's health over weeks and months.", 13f, C.SUB))
        else {
            tl.addView(a.label("Health score", 12f, C.SUB))
            tl.addView(LineChart(a, snaps.map { it.t to it.score.toDouble() }, C.ACCENT, "", 0.0, 100.0), LinearLayout.LayoutParams(MATCH, a.dp(110)))
            val caps = snaps.filter { it.capPct > 0 }
            if (caps.size >= 2) {
                tl.addView(a.label("Battery health %", 12f, C.SUB).lin(t = a.dp(8)))
                tl.addView(LineChart(a, caps.map { it.t to it.capPct }, C.GREEN, "%"), LinearLayout.LayoutParams(MATCH, a.dp(100)))
            }
            tl.addView(a.label("Free storage (GB)", 12f, C.SUB).lin(t = a.dp(8)))
            tl.addView(LineChart(a, snaps.map { it.t to it.freeBytes / 1e9 }, C.ACCENT2, ""), LinearLayout.LayoutParams(MATCH, a.dp(100)))
            Health.daysUntilFull(snaps)?.let { tl.addView(a.label("📈 At this rate storage is full in about ${it.toInt()} days.", 13f, C.ORANGE).lin(t = a.dp(6))) }
        }
        body.addView(tl)

        val weekly = Store.bool("weekly", true)
        val wk = a.card()
        wk.addView(a.label("🗓️ Weekly check-up reminder", 15f, C.TEXT, true))
        wk.addView(a.label("A notification once a week to look at your score. Small habits keep a phone fast for years.", 13f, C.SUB))
        wk.addView(a.chip(if (weekly) "On" else "Off", weekly) { Store.setBool("weekly", !weekly); Boost.scheduleCheckup(a); a.show(1) }.lin(WRAP, WRAP, t = a.dp(6)))
        body.addView(wk)

        val buy = a.card(0x337CF08C)
        buy.addView(a.label("🧾 Buyer / seller report", 16f, C.TEXT, true))
        buy.addView(a.label("Buying or selling a used phone? One tap builds an honest report: battery health, integrity, bootloader, patch level, storage, hardware test results. Share it as text.", 13f, C.SUB))
        buy.addView(a.pill("Build & share the report") { report(rep) }.lin(t = a.dp(8)))
        body.addView(buy)
    }

    private fun report(rep: HealthReport) {
        a.toast("Building the report…")
        Work.bg {
            val sb = StringBuilder()
            sb.append("📱 Yogi Boost phone report — ${now()}\n")
            sb.append("${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}) · Android ${Build.VERSION.RELEASE}\n\n")
            sb.append("Phone Health Score: ${rep.score}/100\n")
            for (p in rep.parts) sb.append("  ${p.icon} ${p.name}: ${p.score} — ${p.note}\n")
            val r = Batt.read(a)
            val design = Batt.designCapacity(a)
            val bh = Health.batteryHealth(a)
            sb.append("\n🔋 Battery\n  Android says: ${r.healthText()} · ${f1(r.temp)} °C · ${r.tech}\n")
            if (r.cycles >= 0) sb.append("  Charge cycles (Android): ${r.cycles}\n")
            if (design > 0) sb.append("  Design capacity: $design mAh\n")
            sb.append("  Measured health: ${if (bh != null) "${f0(bh)} %" else "not measured yet"}\n")
            val at = Integrity.attest()
            sb.append("\n🛡️ Integrity (hardware attestation)\n")
            if (at.error.isEmpty()) {
                sb.append("  Security level: ${at.securityLevel}\n  Bootloader locked: ${at.deviceLocked ?: "?"}\n  Verified boot: ${at.bootState}\n  OS patch (chip): ${at.osPatch}\n")
            } else sb.append("  Not available: ${at.error}\n")
            for (cc in Integrity.bootChecks() + Integrity.rootChecks(a)) if (cc.level != Level.INFO) sb.append("  ${cc.level.icon} ${cc.title}\n")
            sb.append("\n⚙️ Software\n  Security patch: ${Build.VERSION.SECURITY_PATCH} (${Sys.patchAgeDays()} days old)\n  Build: ${Build.DISPLAY}\n")
            val (total, free) = Sys.storage()
            sb.append("\n💾 Storage: ${bytesText(total.toDouble())} total, ${bytesText(free.toDouble())} free\n")
            sb.append("🧠 RAM: ${bytesText(Sys.memory(a).totalMem.toDouble())}\n")
            val tests = Store.list("hw_tests")
            if (tests.isNotEmpty()) {
                sb.append("\n🔧 Hardware tests\n")
                for (t in tests) sb.append("  $t\n")
            } else sb.append("\n🔧 Hardware tests: not run (Tools → Hardware test)\n")
            sb.append("\nGenerated on the phone itself by Yogi Boost. Hardware attestation is signed by the phone's security chip.")
            Work.ui { a.shareText(sb.toString()) }
        }
    }
}
