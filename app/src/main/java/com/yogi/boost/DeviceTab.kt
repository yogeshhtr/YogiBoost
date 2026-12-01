package com.yogi.boost

import android.os.Build
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

/** Real-time system readings plus everything about the hardware and software. */
class DeviceTab(private val a: MainActivity) {

    fun build(): View {
        val (sv, col) = a.page()
        col.addView(a.header("Device", "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"))

        // ---- live
        val live = a.card(C.CARD2)
        live.addView(a.label("⏱️ Live", 15f, C.ACCENT, true))
        val freqs = Sys.coreFreqs()
        val coreBox = a.vbox()
        live.addView(coreBox)
        val coreBars = ArrayList<Pair<LinearLayout, TextView>>()
        if (freqs.any { it.first > 0 }) {
            freqs.forEachIndexed { i, _ ->
                val r = a.hbox()
                r.addView(a.label("CPU $i", 11f, C.SUB).lin(a.dp(44), WRAP))
                val holder = a.vbox()
                r.addView(holder.lin(0, WRAP, 1f))
                val t = a.label("", 11f, C.TEXT)
                r.addView(t.lin(a.dp(84), WRAP, l = a.dp(6)))
                coreBox.addView(r)
                coreBars.add(holder to t)
            }
        } else coreBox.addView(a.label("This Android hides CPU speeds from apps.", 12f, C.SUB))
        val ramT = a.label("", 14f, C.TEXT)
        val ramBar = a.vbox()
        val heatT = a.label("", 14f, C.TEXT)
        val upT = a.label("", 13f, C.SUB)
        live.addView(ramT.lin(t = a.dp(8)))
        live.addView(ramBar)
        live.addView(heatT.lin(t = a.dp(6)))
        live.addView(upT.lin(t = a.dp(4)))
        col.addView(live)
        fun upd() {
            val f = Sys.coreFreqs()
            coreBars.forEachIndexed { i, (h, t) ->
                val (cur, max) = f.getOrElse(i) { -1 to -1 }
                h.removeAllViews()
                h.addView(a.bar(if (max > 0 && cur > 0) cur.toFloat() / max else 0f, if (cur > 0 && max > 0 && cur.toFloat() / max > 0.8f) C.ORANGE else C.ACCENT2, 6))
                t.text = if (cur > 0) "$cur / $max MHz" else "off"
            }
            val m = Sys.memory(a)
            val used = m.totalMem - m.availMem
            ramT.text = "🧠 RAM: ${bytesText(used.toDouble())} used of ${bytesText(m.totalMem.toDouble())}" + if (m.lowMemory) "  ⚠️ low" else ""
            ramBar.removeAllViews()
            ramBar.addView(a.bar(used.toFloat() / m.totalMem, if (m.lowMemory) C.RED else C.VIOLET, 6))
            val hr = Sys.headroom(a)
            val b = Batt.read(a)
            heatT.text = "🌡️ Battery ${f1(b.temp)} °C · ${Sys.thermalWord(Sys.thermalStatus(a))}" +
                if (!hr.isNaN()) " · headroom ${String.format(Locale.US, "%.0f", (1 - hr.coerceIn(0f, 1f)) * 100)}% left" else ""
            upT.text = "⏳ Up ${duration(Sys.uptimeMs())} · deep sleep ${f0(Sys.deepSleepShare() * 100)}% of that time"
        }
        upd()
        a.ticker = { upd() }

        // ---- static info
        val (total, free) = Sys.storage()
        val m = Sys.memory(a)
        col.addView(a.infoCard("Device", listOf(
            "Brand / model" to "${Build.BRAND} ${Build.MODEL}",
            "Code name" to Build.DEVICE,
            "Manufacturer" to Build.MANUFACTURER,
            "Board / hardware" to "${Build.BOARD} / ${Build.HARDWARE}"
        ), "📱"))
        val maxF = freqs.maxOfOrNull { it.second } ?: -1
        col.addView(a.infoCard("Processor", listOf(
            "Chip (SoC)" to Sys.soc(),
            "Cores" to "${Sys.cores()}" + (freqs.map { it.second }.filter { it > 0 }.groupingBy { it }.eachCount()
                .entries.sortedByDescending { it.key }.joinToString(" + ", " (", ")") { "${it.value}×${f1(it.key / 1000.0)} GHz" }.takeIf { maxF > 0 } ?: ""),
            "Instruction sets" to Build.SUPPORTED_ABIS.joinToString(", "),
            "Thermal zones readable" to "${Sys.thermalZones().size}"
        ), "⚙️"))
        col.addView(a.infoCard("Memory & storage", listOf(
            "RAM" to bytesText(m.totalMem.toDouble()),
            "Virtual RAM (zram/swap)" to if (Sys.zram() > 0) bytesText(Sys.zram().toDouble()) else "—",
            "Low-memory line" to bytesText(m.threshold.toDouble()),
            "Storage" to "${bytesText(total.toDouble())} (${bytesText(free.toDouble())} free)",
            "Java heap per app" to "${Runtime.getRuntime().maxMemory() / 1048576} MB"
        ), "💾"))
        col.addView(a.infoCard("Display", Sys.display(a), "🖥️"))
        val cams = Sys.cameras(a)
        if (cams.isNotEmpty()) col.addView(a.infoCard("Cameras", cams, "📷"))

        val gps = Sys.pkgVersion(a, "com.google.android.gms")
        col.addView(a.infoCard("Software", listOf(
            "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Security patch" to "${Build.VERSION.SECURITY_PATCH} (${Sys.patchAgeDays()} days ago)",
            "Google Play system update" to (Sys.mainline(a) ?: "—"),
            "Build number" to Build.DISPLAY,
            "Build date" to Sys.buildDate(),
            "Build type" to "${Build.TYPE} · ${Build.TAGS}",
            "Kernel" to Sys.kernel(),
            "Bootloader" to Build.BOOTLOADER,
            "Baseband (modem)" to (Build.getRadioVersion() ?: "—"),
            "Seamless (A/B) updates" to if (Sys.prop("ro.build.ab_update") == "true") "Yes" else "No",
            "Project Treble" to if (Sys.prop("ro.treble.enabled") == "true") "Yes" else "No",
            "Java VM" to (System.getProperty("java.vm.version") ?: "—"),
            "WebView" to Sys.webView(a),
            "Google Play services" to (gps ?: "Not installed"),
            "Play Store" to (Sys.pkgVersion(a, "com.android.vending") ?: "Not installed"),
            "Language / time zone" to "${Locale.getDefault().displayLanguage} · ${java.util.TimeZone.getDefault().id}",
            "Fingerprint" to Build.FINGERPRINT
        ), "🧬"))

        val sensors = Sys.sensors(a)
        col.addView(a.infoCard("Sensors (${sensors.size})", sensors.take(40).map { it.name to "${it.vendor}" }, "🧭"))
        col.addView(a.infoCard("Features", Sys.features(a).map { it.first to if (it.second) "✅ Yes" else "— No" }, "🧩"))
        col.addView(a.note("Long-press any card to copy it."))
        return sv
    }
}
