package com.yogi.boost

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.storage.StorageManager
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.log10
import kotlin.math.sqrt

/** Cleaning, app usage, hardware tests, benchmarks, throttle test, charger tester, battery resistance. */
class ToolsTab(private val a: MainActivity) {
    private val stop = AtomicBoolean(false)

    private class Tool(val icon: String, val name: String, val sub: String, val open: () -> Unit)

    fun build(): View {
        val (sv, col) = a.page()
        col.addView(a.header("Tools", "Clean, test and measure"))
        val tools = listOf(
            Tool("🧹", "Storage & cleaning", "caches, sleeping apps") { storage() },
            Tool("📊", "App usage", "screen time per app") { usage() },
            Tool("🔧", "Hardware test", "screen, touch, audio, sensors…") { hardware() },
            Tool("🏎️", "Benchmark", "CPU, memory, storage") { bench() },
            Tool("🔥", "Throttle test", "does it slow when hot?") { throttle() },
            Tool("🔌", "Charger & cable test", "real charging watts") { charger() },
            Tool("🧪", "Battery resistance", "aging test (experimental)") { resistance() },
            Tool("🌙", "Maintenance tips", "keep it fast for years") { tips() }
        )
        var row: LinearLayout? = null
        tools.forEachIndexed { i, t ->
            if (i % 2 == 0) row = a.hbox().also { it.setPadding(a.dp(10), 0, a.dp(10), 0); col.addView(it) }
            val c = a.vbox()
            c.background = a.ripple(C.CARD, 20f)
            c.setPadding(a.dp(14), a.dp(14), a.dp(14), a.dp(14))
            c.addView(a.label(t.icon, 24f))
            c.addView(a.label(t.name, 16f, C.TEXT, true))
            c.addView(a.label(t.sub, 12f, C.SUB))
            c.setOnClickListener { c.tick(); t.open() }
            row!!.addView(c, LinearLayout.LayoutParams(0, WRAP, 1f).also { it.setMargins(a.dp(4), a.dp(4), a.dp(4), a.dp(4)) })
        }
        return sv
    }

    private fun page(title: String, desc: String): Pair<ScrollView, LinearLayout> {
        val (sv, col) = a.page()
        val head = a.hbox()
        head.setPadding(a.dp(10), a.dp(10), a.dp(10), 0)
        val bk = a.label("←", 24f, C.ACCENT, true)
        bk.setPadding(a.dp(10), a.dp(2), a.dp(14), a.dp(2))
        bk.setOnClickListener { stop.set(true); a.show(4) }
        head.addView(bk)
        head.addView(a.label(title, 22f, C.TEXT, true).lin(0, WRAP, 1f))
        col.addView(head)
        if (desc.isNotEmpty()) col.addView(a.note(desc))
        stop.set(false)
        a.openSub(sv) { stop.set(true); a.show(4) }
        a.onLeave = { stop.set(true) }
        return sv to col
    }

    private fun needUsage(col: LinearLayout): Boolean {
        if (Usage.allowed(a)) return true
        val c = a.card(0x337CF08C)
        c.addView(a.label("🔓 Allow Usage access", 16f, C.TEXT, true))
        c.addView(a.label("Android only shows app usage and app sizes to apps you allow under Settings → Usage access. Nothing leaves your phone.", 13f, C.SUB))
        c.addView(a.pill("Open the setting") { a.askUsage() }.lin(t = a.dp(8)))
        col.addView(c)
        return false
    }

    // ------------------------------------------------------------ storage & cleaning

    private fun storage() {
        val (_, col) = page("🧹 Storage & cleaning", "Honest cleaning: Android doesn't let any app wipe other apps' caches (apps that claim to are only clearing their own). Here you see exactly where space goes and clean it in one tap each.")
        val (total, free) = Sys.storage()
        col.addView(a.infoCard("Storage", listOf("Total" to bytesText(total.toDouble()), "Free" to "${bytesText(free.toDouble())} (${f0(free * 100.0 / total)} %)"), "💾"))
        val acts = a.hbox()
        acts.setPadding(a.dp(16), 0, a.dp(16), 0)
        acts.addView(a.pill("🧽 Android's cleaner") {
            a.open(Intent(if (Build.VERSION.SDK_INT >= 25) StorageManager.ACTION_MANAGE_STORAGE else android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
        }.lin(0, WRAP, 1f, r = a.dp(6)))
        acts.addView(a.pill("Clear this app's cache", C.KEY_OP) {
            val n = a.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            a.cacheDir.deleteRecursively()
            a.toast("Freed ${bytesText(n.toDouble())}")
        }.lin(0, WRAP, 1f))
        col.addView(acts)
        if (!needUsage(col)) return
        val box = a.vbox()
        box.addView(a.note("Measuring every app…"))
        col.addView(box)
        Work.bg {
            val map = Usage.storageMap(a)
            val sizes = Usage.sizes(a)
            val sleeping = try { Usage.sleeping(a, 30) } catch (_: Exception) { emptyList() }
            Work.ui {
                if (a.current != 4) return@ui
                box.removeAllViews()
                if (map.isNotEmpty()) {
                    val c = a.card(C.CARD2)
                    c.addView(a.label("Where your space goes", 15f, C.ACCENT, true))
                    for ((k, v) in map) {
                        c.addView(a.resultRow(k, bytesText(v.toDouble())))
                        c.addView(a.bar((v.toDouble() / total).toFloat(), if (k.contains("Free")) C.GREEN else C.ACCENT2, 5))
                    }
                    box.addView(c)
                }
                val caches = sizes.filter { it.cache > 1_000_000 }.sortedByDescending { it.cache }
                box.addView(a.section("BIGGEST APP CACHES · total ${bytesText(caches.sumOf { it.cache }.toDouble())}"))
                box.addView(a.note("Cache is safe to clear: tap an app → Storage → Clear cache. (Not 'Clear data'.)"))
                val cc = a.card()
                for (s in caches.take(25)) {
                    val r = a.resultRow(s.name, bytesText(s.cache.toDouble()), if (s.cache > 500_000_000) C.ORANGE else C.TEXT)
                    r.setOnClickListener { a.openAppSettings(s.pkg) }
                    cc.addView(r)
                }
                if (caches.isEmpty()) cc.addView(a.label("No big caches. 👍", 13f, C.SUB))
                box.addView(cc)
                box.addView(a.section("BIGGEST APPS (app + data)"))
                val bc = a.card()
                for (s in sizes.sortedByDescending { it.app + it.data }.take(15)) {
                    val r = a.resultRow(s.name, bytesText((s.app + s.data).toDouble()))
                    r.setOnClickListener { a.openAppSettings(s.pkg) }
                    bc.addView(r)
                }
                box.addView(bc)
                box.addView(a.section("SLEEPING APPS (not opened in 30+ days)"))
                val sc = a.card()
                if (sleeping.isEmpty()) sc.addView(a.label("None! You use all your apps.", 13f, C.SUB))
                val bySize = sizes.associateBy { it.pkg }
                var reclaim = 0L
                for (s in sleeping.take(40)) {
                    val size = bySize[s.pkg]?.let { it.app + it.data + it.cache } ?: 0L
                    reclaim += size
                    val r = a.hbox()
                    r.setPadding(0, a.dp(5), 0, a.dp(5))
                    val t = a.vbox()
                    t.addView(a.label(s.name, 14f, C.TEXT, true))
                    t.addView(a.label((if (s.lastUsed > 0) "last used ${(System.currentTimeMillis() - s.lastUsed) / 86_400_000L} days ago" else "never opened") +
                        if (size > 0) " · ${bytesText(size.toDouble())}" else "", 11f, C.SUB))
                    r.addView(t.lin(0, WRAP, 1f))
                    r.addView(a.chip("Uninstall", false) { a.open(Intent(Intent.ACTION_DELETE, Uri.parse("package:${s.pkg}"))) })
                    sc.addView(r)
                }
                if (reclaim > 0) sc.addView(a.label("Uninstalling all of these frees about ${bytesText(reclaim.toDouble())}.", 13f, C.ACCENT).lin(t = a.dp(6)))
                box.addView(sc)
                box.addView(a.note("For big files, duplicates and downloads, use Yogi Files' cleaner."))
            }
        }
    }

    // ------------------------------------------------------------ app usage

    private fun usage() {
        val (_, col) = page("📊 App usage", "Screen time per app. Apps you use most usually drain the most battery.")
        if (!needUsage(col)) return
        var hours = 24
        val box = a.vbox()
        val chips = a.hbox()
        chips.setPadding(a.dp(14), 0, a.dp(14), 0)
        fun load() {
            chips.removeAllViews()
            for ((h, n) in listOf(24 to "Today (24 h)", 168 to "7 days")) chips.addView(a.chip(n, h == hours) { hours = h; load() })
            box.removeAllViews()
            val list = Usage.screenTime(a, hours)
            val total = list.sumOf { it.fgMs }
            box.addView(a.infoCard("Total screen time", listOf("All apps" to duration(total), "Per day" to duration(total * 24 / hours)), "📱"))
            val c = a.card()
            val max = list.firstOrNull()?.fgMs ?: 1
            for (u in list.take(30)) {
                c.addView(a.resultRow(u.name, duration(u.fgMs)))
                c.addView(a.bar(u.fgMs.toFloat() / max, C.ACCENT2, 5))
            }
            box.addView(c)
        }
        col.addView(chips)
        col.addView(box)
        load()
    }

    // ------------------------------------------------------------ hardware test

    private fun saveTest(name: String, pass: Boolean) {
        val list = Store.list("hw_tests").filter { !it.contains(" $name ") }
        Store.setList("hw_tests", (list + "${if (pass) "✅" else "❌"} $name  (${now()})").sortedBy { it.substringAfter(' ') })
    }

    private fun hardware() {
        val (_, col) = page("🔧 Hardware test", "Test each part, then tap Works or Broken. Results go into the buyer report on the Health tab.")
        val done = Store.list("hw_tests")
        fun test(icon: String, name: String, how: String, run: (TextView) -> Unit) {
            val c = a.card()
            val top = a.hbox()
            top.addView(a.label("$icon  $name", 16f, C.TEXT, true).lin(0, WRAP, 1f))
            val res = done.firstOrNull { it.contains(" $name ") }
            top.addView(a.label(res?.take(1) ?: "", 16f))
            c.addView(top)
            c.addView(a.label(how, 12f, C.SUB))
            val out = a.label("", 14f, C.ACCENT2, true)
            c.addView(out)
            val r = a.hbox()
            r.addView(a.chip("▶ Test", false) { run(out) })
            r.addView(a.chip("✓ Works", false) { saveTest(name, true); a.toast("$name: works"); hardware() })
            r.addView(a.chip("✗ Broken", false) { saveTest(name, false); a.toast("$name: broken"); hardware() })
            c.addView(r.lin(t = a.dp(6)))
            col.addView(c)
        }
        test("🎨", "Screen colours", "Full-screen red, green, blue, white, black and grey. Look for dead or stuck pixels and burn-in. Tap to change, back to finish.") { colors() }
        test("👆", "Touch", "Paint the whole screen with your finger; every square should turn green. Shows how many fingers it sees.") { touch() }
        test("🔊", "Speaker", "Plays a rising tone from the loudspeaker.") { out ->
            Work.bg {
                try {
                    val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
                    for (t in listOf(ToneGenerator.TONE_DTMF_1, ToneGenerator.TONE_DTMF_5, ToneGenerator.TONE_DTMF_9, ToneGenerator.TONE_DTMF_D)) { tg.startTone(t, 400); Thread.sleep(500) }
                    tg.release()
                } catch (_: Exception) {}
            }
            out.text = "🔊 Playing… turn the volume up"
        }
        test("📞", "Earpiece", "Hold the phone to your ear: the tone should come from the top speaker.") { out ->
            Work.bg {
                val am = a.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val old = am.mode
                try {
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                    am.isSpeakerphoneOn = false
                    val tg = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 100)
                    tg.startTone(ToneGenerator.TONE_DTMF_5, 2000)
                    Thread.sleep(2200)
                    tg.release()
                } catch (_: Exception) {} finally { am.mode = old }
            }
            out.text = "📞 Playing for 2 seconds…"
        }
        test("🎙️", "Microphone", "Speak or clap: the level should jump.") { out -> mic(out) }
        test("📳", "Vibration", "Short-long-short buzz.") { out ->
            val v = a.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 150, 150, 600, 150, 150), -1))
            else v.vibrate(longArrayOf(0, 150, 150, 600, 150, 150), -1)
            out.text = if (v.hasVibrator()) "📳 Buzzing…" else "This phone reports no vibration motor"
        }
        test("🔦", "Flashlight", "Turns the camera flash on for 2 seconds.") { out ->
            try {
                val cm = a.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                if (id == null) out.text = "No flash found" else {
                    cm.setTorchMode(id, true)
                    out.text = "🔦 On…"
                    a.handler.postDelayed({ try { cm.setTorchMode(id, false) } catch (_: Exception) {}; out.text = "Done" }, 2000)
                }
            } catch (e: Exception) { out.text = "Can't control the flash: ${e.message}" }
        }
        test("🔘", "Volume buttons", "Press volume up, then volume down.") { out ->
            var up = false
            var down = false
            out.text = "Press volume up and down…"
            a.keyListener = { e ->
                if (e.action == KeyEvent.ACTION_DOWN) {
                    if (e.keyCode == KeyEvent.KEYCODE_VOLUME_UP) up = true
                    if (e.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) down = true
                    out.text = "Up ${if (up) "✅" else "…"}   Down ${if (down) "✅" else "…"}"
                }
                e.keyCode == KeyEvent.KEYCODE_VOLUME_UP || e.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
            }
        }
        test("🧭", "Sensors", "Live readings: tilt, turn, cover the top (proximity), shine a light.") { out -> sensors(out) }
        test("🔌", "Charging port", "Plug the charger in and out.") { out ->
            a.ticker = {
                val r = Batt.read(a)
                out.text = if (r.plugged) "🔌 Plugged: ${r.plugText()} · ${r.statusText()}" + if (r.currentSupported) " · ${r.ma} mA" else "" else "Not plugged — plug it in"
            }
        }
        val pass = done.count { it.startsWith("✅") }
        val fail = done.count { it.startsWith("❌") }
        if (done.isNotEmpty()) col.addView(a.note("So far: $pass working, $fail broken."))
        a.onLeave = { stop.set(true); a.keyListener = null }
    }

    /** Full-screen colour test. */
    private fun colors() {
        val colors = intArrayOf(Color.RED, Color.GREEN, Color.BLUE, Color.WHITE, Color.BLACK, Color.GRAY, 0xFF7F7F7F.toInt())
        var i = 0
        val d = Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val v = View(a)
        v.setBackgroundColor(colors[0])
        v.setOnClickListener { i = (i + 1) % colors.size; v.setBackgroundColor(colors[i]) }
        d.setContentView(v)
        d.show()
    }

    /** Full-screen touch grid. */
    private fun touch() {
        val d = Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        d.setContentView(TouchGrid(a) { d.dismiss() }, ViewGroup.LayoutParams(MATCH, MATCH))
        d.show()
    }

    private fun mic(out: TextView) {
        if (a.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            a.askMic(); out.text = "Allow the microphone, then tap Test again"; return
        }
        val rate = 16000
        val size = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096)
        Work.bg {
            val rec = try { AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size) } catch (_: SecurityException) { null }
            if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { Work.ui { out.text = "Can't open the microphone" }; return@bg }
            val buf = ShortArray(size / 2)
            rec.startRecording()
            val end = System.currentTimeMillis() + 8000
            var peak = 0.0
            while (System.currentTimeMillis() < end && !stop.get()) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                var s = 0.0
                for (k in 0 until n) s += buf[k] * buf[k].toDouble()
                val db = 20 * log10(sqrt(s / n).coerceAtLeast(1.0))
                if (db > peak) peak = db
                val bars = "█".repeat((db / 6).toInt().coerceIn(0, 15))
                Work.ui { out.text = "🎙️ ${f0(db)} dB  $bars   (peak ${f0(peak)})" }
            }
            rec.stop()
            rec.release()
            Work.ui { out.text = "Done · loudest ${f0(peak)} dB " + if (peak > 55) "✅ mic works" else "⚠️ very quiet, mic may be blocked" }
        }
    }

    private fun sensors(out: TextView) {
        val sm = a.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val types = listOf(Sensor.TYPE_ACCELEROMETER to "Tilt", Sensor.TYPE_GYROSCOPE to "Turn", Sensor.TYPE_MAGNETIC_FIELD to "Compass",
            Sensor.TYPE_PROXIMITY to "Proximity", Sensor.TYPE_LIGHT to "Light", Sensor.TYPE_PRESSURE to "Pressure")
        val vals = LinkedHashMap<String, String>()
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val name = types.firstOrNull { it.first == e.sensor.type }?.second ?: return
                vals[name] = when (e.sensor.type) {
                    Sensor.TYPE_PROXIMITY -> if (e.values[0] < e.sensor.maximumRange) "NEAR (${f1(e.values[0].toDouble())} cm)" else "far"
                    Sensor.TYPE_LIGHT -> "${f0(e.values[0].toDouble())} lux"
                    Sensor.TYPE_PRESSURE -> "${f1(e.values[0].toDouble())} hPa"
                    else -> e.values.take(3).joinToString("  ") { String.format(Locale.US, "%+.1f", it) }
                }
                out.text = vals.entries.joinToString("\n") { "${it.key}: ${it.value}" }
            }
            override fun onAccuracyChanged(s: Sensor?, acc: Int) {}
        }
        for ((t, n) in types) {
            val s = sm.getDefaultSensor(t)
            if (s == null) vals[n] = "— not present" else sm.registerListener(l, s, SensorManager.SENSOR_DELAY_UI)
        }
        out.text = vals.entries.joinToString("\n") { "${it.key}: ${it.value}" }
        a.onLeave = { sm.unregisterListener(l); stop.set(true); a.keyListener = null }
    }

    // ------------------------------------------------------------ benchmark

    private fun bench() {
        val (_, col) = page("🏎️ Benchmark", "Measures your phone against ITSELF over time. Run it every few weeks: a big drop means heat, a nearly full storage or a misbehaving app.")
        val status = a.label("", 14f, C.ACCENT2, true)
        status.setPadding(a.dp(22), 0, a.dp(22), 0)
        val out = a.vbox()
        val btn = a.pill("▶ Run benchmark (≈ 20 s)") {}
        btn.setOnClickListener {
            btn.isEnabled = false
            out.removeAllViews()
            Work.bg {
                try {
                    Work.ui { status.text = "CPU, one core…" }
                    val single = Bench.cpu(1, 3000, stop)
                    Work.ui { status.text = "CPU, all ${Sys.cores()} cores…" }
                    val multi = Bench.cpu(Sys.cores(), 3000, stop)
                    Work.ui { status.text = "Memory…" }
                    val mem = Bench.memory(stop)
                    val st = Bench.storage(a, stop) { s -> Work.ui { status.text = s } }
                    if (stop.get()) return@bg
                    val t = System.currentTimeMillis()
                    Store.push("bench_cpu", "$t|$multi", 60)
                    Store.push("bench_single", "$t|$single", 60)
                    Store.push("bench_mem", "$t|$mem", 60)
                    Store.push("bench_storage", "$t|${st.writeMBs}|${st.readMBs}|${st.randomIops}", 60)
                    Work.ui {
                        status.text = "✅ Done"
                        out.addView(a.infoCard("Results", listOf(
                            "CPU single-core" to "${f0(single)} pts",
                            "CPU multi-core" to "${f0(multi)} pts (${f1(multi / single)}× single)",
                            "Memory copy" to "${f1(mem)} GB/s",
                            "Storage write" to "${f0(st.writeMBs)} MB/s",
                            "Storage read" to "${f0(st.readMBs)} MB/s",
                            "Random 4K reads" to "${f0(st.randomIops)} per second"
                        ), "🏎️"))
                        history(out)
                    }
                } catch (e: Exception) {
                    Work.ui { out.addView(a.errorCard(e.message ?: "Benchmark failed")) }
                } finally { Work.ui { btn.isEnabled = true } }
            }
        }
        col.addView(btn.lin(l = a.dp(16), t = a.dp(6), r = a.dp(16)))
        col.addView(status)
        col.addView(out)
        history(out)
    }

    private fun history(out: LinearLayout) {
        val cpu = Store.list("bench_cpu").mapNotNull { s -> s.split('|').let { p -> p.getOrNull(1)?.toDoubleOrNull()?.let { p[0].toLong() to it } } }.reversed()
        val sto = Store.list("bench_storage").mapNotNull { s -> s.split('|').let { p -> p.getOrNull(1)?.toDoubleOrNull()?.let { p[0].toLong() to it } } }.reversed()
        if (cpu.size < 2) return
        val c = a.card()
        c.addView(a.label("Multi-core over time (now ${f0(cpu.last().second / cpu.first().second * 100)} % of the first run)", 12f, C.SUB))
        c.addView(LineChart(a, cpu, C.ACCENT, ""), LinearLayout.LayoutParams(MATCH, a.dp(100)))
        if (sto.size >= 2) {
            c.addView(a.label("Storage write MB/s over time (falling = flash wear or nearly full)", 12f, C.SUB).lin(t = a.dp(8)))
            c.addView(LineChart(a, sto, C.ACCENT2, ""), LinearLayout.LayoutParams(MATCH, a.dp(100)))
        }
        out.addView(c)
    }

    // ------------------------------------------------------------ throttle

    private fun throttle() {
        val (_, col) = page("🔥 Throttle test", "Runs every core flat out for 60 seconds. Good phones keep 80 %+ of their speed; a big drop means poor cooling (dust, a thick case, a swelling battery). The phone gets warm — that's normal.")
        val chartBox = a.vbox()
        val status = a.label("", 14f, C.ACCENT2, true)
        status.setPadding(a.dp(22), 0, a.dp(22), 0)
        val out = a.vbox()
        val btn = a.pill("▶ Start 60-second test") {}
        btn.setOnClickListener {
            btn.isEnabled = false
            out.removeAllViews()
            val line = LiveLine(a, C.ORANGE, 12)
            chartBox.removeAllViews()
            chartBox.addView(line, LinearLayout.LayoutParams(MATCH, a.dp(120)))
            Work.bg {
                val r = Bench.throttle(a, 60, stop) { k, score, temp -> Work.ui { line.add(score); status.text = "${(k + 1) * 5} s · ${f0(score)} pts · ${f1(temp)} °C" } }
                Work.ui {
                    btn.isEnabled = true
                    if (r.retention.isNaN()) return@ui
                    Store.push("throttle", "${System.currentTimeMillis()}|${r.retention}", 30)
                    out.addView(a.infoCard("Result", listOf(
                        "Speed kept" to "${f0(r.retention)} %",
                        "Battery warmed by" to "${f1(r.tempRise)} °C",
                        "Verdict" to when {
                            r.retention >= 85 -> "✅ Excellent cooling"
                            r.retention >= 70 -> "🙂 Normal for a phone"
                            r.retention >= 55 -> "⚠️ Throttles a lot: remove the case and retest"
                            else -> "❌ Heavy throttling: cooling problem or a weak chip"
                        }
                    ), "🔥"))
                }
            }
        }
        col.addView(btn.lin(l = a.dp(16), t = a.dp(6), r = a.dp(16)))
        col.addView(status)
        col.addView(chartBox)
        col.addView(out)
    }

    // ------------------------------------------------------------ charger

    private fun charger() {
        val (_, col) = page("🔌 Charger & cable test", "Plug in, keep the screen on and wait 20 seconds. Shows the real power reaching the battery. Test each charger and cable you own: bad cables are the #1 cause of slow charging. (Test below 80 %: phones slow down near full.)")
        val big = a.label("—", 40f, C.ACCENT, true)
        big.gravity = Gravity.CENTER
        col.addView(big, LinearLayout.LayoutParams(MATCH, WRAP))
        val sub = a.label("", 14f, C.TEXT)
        sub.gravity = Gravity.CENTER
        col.addView(sub, LinearLayout.LayoutParams(MATCH, WRAP))
        val line = LiveLine(a, C.ACCENT, 40)
        col.addView(line, LinearLayout.LayoutParams(MATCH, a.dp(90)).also { it.setMargins(a.dp(16), a.dp(8), a.dp(16), 0) })
        val samples = ArrayList<Double>()
        a.ticker = {
            val r = Batt.read(a)
            if (!r.plugged) {
                big.text = "Plug in"
                sub.text = "Waiting for a charger…"
                samples.clear()
            } else if (!r.currentSupported) {
                big.text = "?"
                sub.text = "This phone doesn't report charging current."
            } else {
                samples.add(r.watts)
                while (samples.size > 20) samples.removeAt(0)
                val avg = samples.average()
                big.text = "${f1(avg)} W"
                sub.text = "${r.ma} mA at ${f1(r.mv / 1000.0)} V · ${r.plugText()} · ${r.level}%\n${Batt.chargerWord(avg)}"
                line.add(r.watts)
            }
        }
        val name = a.input("Name this charger/cable (e.g. 'Samsung 25W + white cable')")
        val w = a.vbox()
        w.setPadding(a.dp(16), a.dp(10), a.dp(16), 0)
        w.addView(name)
        col.addView(w)
        val hist = a.vbox()
        col.addView(a.pill("💾 Save this result") {
            if (samples.size < 10) { a.toast("Wait about 20 seconds while plugged in"); return@pill }
            Store.push("chargers", "${now()}|${name.text.toString().ifBlank { "Charger" }}|${samples.average()}|${Batt.read(a).level}", 30)
            showChargers(hist)
        }.lin(l = a.dp(16), t = a.dp(8), r = a.dp(16)))
        col.addView(hist)
        showChargers(hist)
    }

    private fun showChargers(box: LinearLayout) {
        box.removeAllViews()
        val list = Store.list("chargers").mapNotNull { s -> s.split('|').takeIf { it.size >= 4 } }
        if (list.isEmpty()) return
        box.addView(a.infoCard("Your chargers (fastest first)", list.sortedByDescending { it[2].toDoubleOrNull() ?: 0.0 }.map { p ->
            p[1] to "${f1(p[2].toDoubleOrNull() ?: 0.0)} W at ${p[3]}%"
        }, "🔌"))
    }

    // ------------------------------------------------------------ resistance

    private fun resistance() {
        val (_, col) = page("🧪 Battery resistance", "Experimental. A battery's internal resistance rises as it ages: it's why old phones shut off suddenly at 20 % in the cold. The test briefly loads the CPU and watches the voltage dip. Unplug first and keep the screen on.")
        val status = a.label("", 14f, C.ACCENT2, true)
        status.setPadding(a.dp(22), 0, a.dp(22), 0)
        val out = a.vbox()
        val btn = a.pill("▶ Measure (≈ 12 s)") {}
        btn.setOnClickListener {
            btn.isEnabled = false
            out.removeAllViews()
            Work.bg {
                try {
                    val r = Bench.resistance(a, stop) { s -> Work.ui { status.text = s } }
                    Store.push("resistance", "${System.currentTimeMillis()}|$r", 40)
                    Work.ui {
                        status.text = "✅ Done"
                        out.addView(a.infoCard("Result", listOf(
                            "Resistance" to "${f0(r)} mΩ",
                            "Meaning" to when {
                                r < 120 -> "Low: healthy battery"
                                r < 220 -> "Normal"
                                r < 350 -> "High: worn, may shut down early in the cold"
                                else -> "Very high: replacement recommended"
                            },
                            "Note" to "Includes the phone's wiring. Compare with your own earlier results, not other phones."
                        ), "🧪"))
                        val h = Store.list("resistance").mapNotNull { s -> s.split('|').let { p -> p.getOrNull(1)?.toDoubleOrNull()?.let { p[0].toLong() to it } } }.reversed()
                        if (h.size >= 2) {
                            val c = a.card()
                            c.addView(a.label("Your resistance over time", 12f, C.SUB))
                            c.addView(LineChart(a, h, C.ORANGE, ""), LinearLayout.LayoutParams(MATCH, a.dp(100)))
                            out.addView(c)
                        }
                    }
                } catch (e: Exception) {
                    Work.ui { status.text = ""; out.addView(a.errorCard(e.message ?: "Test failed")) }
                } finally { Work.ui { btn.isEnabled = true } }
            }
        }
        col.addView(btn.lin(l = a.dp(16), t = a.dp(6), r = a.dp(16)))
        col.addView(status)
        col.addView(out)
    }

    // ------------------------------------------------------------ tips

    private fun tips() {
        val (_, col) = page("🌙 Maintenance tips", "")
        val list = listOf(
            "🔋 Charge between 20 % and 80 % when you can; use your phone's 'Protect battery' / 'Adaptive charging' option.",
            "🌡️ Heat ages batteries fastest: don't game or navigate while fast-charging, and never leave the phone in the sun or a car.",
            "🔌 Use a good cable: a cheap cable can halve charging speed and heat the port.",
            "🔄 Restart once a week: it clears stuck processes and memory leaks.",
            "💾 Keep 15 %+ storage free: flash memory slows down (and wears faster) when almost full.",
            "🧹 Clear the cache of your biggest apps every month or two (Tools → Storage).",
            "📦 Uninstall apps you haven't opened in 30 days: fewer apps = fewer background wake-ups.",
            "🛡️ Install every security update; check the patch age on the Security tab.",
            "🧩 Avoid 'cleaner', 'booster' and 'battery saver' apps that kill other apps: Android restarts them and it costs MORE battery.",
            "🌙 Dark mode and a lower refresh rate save real battery on OLED screens.",
            "📶 Weak signal drains fast: in poor coverage use Wi-Fi calling or airplane mode at night.",
            "🧼 Clean the charging port gently with a wooden toothpick when charging gets loose.",
            "📈 Run the benchmark every few weeks: if it slows down, something changed."
        )
        val c = a.card()
        for (t in list) c.addView(a.label(t, 14f, C.TEXT).lin(t = a.dp(6)))
        col.addView(c)
    }
}

/** Paint the screen: every cell you touch turns green; shows coverage and the number of fingers. */
@SuppressLint("ViewConstructor")
class TouchGrid(ctx: Context, private val onDone: () -> Unit) : View(ctx) {
    private val cols = 10
    private val rows = 18
    private val hit = Array(rows) { BooleanArray(cols) }
    private val d = resources.displayMetrics.density
    private val on = Paint().apply { color = 0xFF2E7D32.toInt() }
    private val line = Paint().apply { color = 0x55FFFFFF; strokeWidth = 1f }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 18 * d; textAlign = Paint.Align.CENTER }
    private var fingers = 0
    private var maxFingers = 0

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.BLACK)
        val w = width / cols.toFloat()
        val h = height / rows.toFloat()
        var count = 0
        for (r in 0 until rows) for (k in 0 until cols) {
            if (hit[r][k]) { c.drawRect(k * w, r * h, (k + 1) * w, (r + 1) * h, on); count++ }
        }
        for (k in 1 until cols) c.drawLine(k * w, 0f, k * w, height.toFloat(), line)
        for (r in 1 until rows) c.drawLine(0f, r * h, width.toFloat(), r * h, line)
        val pct = count * 100 / (rows * cols)
        c.drawText("$pct % covered · fingers now $fingers (max $maxFingers)", width / 2f, height / 2f, txt)
        c.drawText(if (pct >= 100) "✅ Perfect! Tap with 3 fingers to close" else "Paint every square · 3-finger tap closes", width / 2f, height / 2f + 26 * d, txt)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        fingers = if (e.actionMasked == MotionEvent.ACTION_UP) 0 else e.pointerCount
        if (fingers > maxFingers) maxFingers = fingers
        if (e.pointerCount >= 3 && e.actionMasked == MotionEvent.ACTION_POINTER_DOWN) { onDone(); return true }
        for (p in 0 until e.pointerCount) {
            val k = (e.getX(p) / width * cols).toInt().coerceIn(0, cols - 1)
            val r = (e.getY(p) / height * rows).toInt().coerceIn(0, rows - 1)
            hit[r][k] = true
            for (hI in 0 until e.historySize) {
                val hk = (e.getHistoricalX(p, hI) / width * cols).toInt().coerceIn(0, cols - 1)
                val hr = (e.getHistoricalY(p, hI) / height * rows).toInt().coerceIn(0, rows - 1)
                hit[hr][hk] = true
            }
        }
        invalidate()
        return true
    }
}
