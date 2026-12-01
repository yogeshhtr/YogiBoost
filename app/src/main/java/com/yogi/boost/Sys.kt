package com.yogi.boost

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.sqrt

/** Device, OS and live system readings. */
object Sys {

    /** Reads an Android system property (empty when hidden). */
    fun prop(key: String): String = try {
        val p = ProcessBuilder("getprop", key).redirectErrorStream(true).start()
        val s = p.inputStream.bufferedReader().readText().trim()
        p.waitFor(2, TimeUnit.SECONDS)
        s
    } catch (_: Exception) { "" }

    fun readFile(path: String): String? = try { File(path).readText().trim() } catch (_: Exception) { null }

    // ------------------------------------------------------------ CPU

    fun cores(): Int = Runtime.getRuntime().availableProcessors()

    /** Current and max frequency of each core in MHz (−1 when the kernel hides it). */
    fun coreFreqs(): List<Pair<Int, Int>> = (0 until cores()).map { i ->
        val cur = readFile("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")?.toIntOrNull()?.div(1000) ?: -1
        val max = readFile("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")?.toIntOrNull()?.div(1000) ?: -1
        cur to max
    }

    fun soc(): String {
        if (Build.VERSION.SDK_INT >= 31 && Build.SOC_MODEL != Build.UNKNOWN) return "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}"
        val hw = readFile("/proc/cpuinfo")?.lines()?.firstOrNull { it.startsWith("Hardware") }?.substringAfter(':')?.trim()
        return hw ?: Build.HARDWARE
    }

    /** Hottest readable thermal zone in °C (many phones hide them). */
    fun thermalZones(): List<Pair<String, Double>> {
        val out = ArrayList<Pair<String, Double>>()
        for (i in 0 until 60) {
            val t = readFile("/sys/class/thermal/thermal_zone$i/temp")?.toDoubleOrNull() ?: continue
            val type = readFile("/sys/class/thermal/thermal_zone$i/type") ?: "zone$i"
            val c = if (t > 1000) t / 1000 else t
            if (c in 5.0..120.0) out.add(type to c)
        }
        return out
    }

    fun thermalStatus(c: Context): Int {
        if (Build.VERSION.SDK_INT < 29) return -1
        return (c.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus
    }

    fun thermalWord(s: Int) = when (s) {
        0 -> "Cool ✅"
        1 -> "Light (warm)"
        2 -> "Moderate: slowing down a little"
        3 -> "Severe: slowed down"
        4 -> "Critical!"
        5 -> "Emergency!"
        6 -> "Shutting down!"
        else -> "—"
    }

    /** How close to throttling, 0 = cool … 1 = throttling now (Android 11+). */
    fun headroom(c: Context): Float {
        if (Build.VERSION.SDK_INT < 30) return Float.NaN
        return (c.getSystemService(Context.POWER_SERVICE) as PowerManager).getThermalHeadroom(10)
    }

    // ------------------------------------------------------------ memory & storage

    fun memory(c: Context): ActivityManager.MemoryInfo {
        val mi = ActivityManager.MemoryInfo()
        (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        return mi
    }

    /** (total, free) bytes of the main storage. */
    fun storage(): Pair<Long, Long> {
        val s = StatFs(Environment.getDataDirectory().path)
        return s.totalBytes to s.availableBytes
    }

    fun zram(): Long = readFile("/proc/meminfo")?.lines()?.firstOrNull { it.startsWith("SwapTotal") }
        ?.filter { it.isDigit() }?.toLongOrNull()?.times(1024) ?: 0L

    // ------------------------------------------------------------ time

    fun uptimeMs() = SystemClock.elapsedRealtime()

    /** Share of time since boot the phone spent in deep sleep (higher = better battery). */
    fun deepSleepShare(): Double {
        val all = SystemClock.elapsedRealtime().toDouble()
        val awake = SystemClock.uptimeMillis().toDouble()
        return if (all <= 0) 0.0 else ((all - awake) / all).coerceIn(0.0, 1.0)
    }

    // ------------------------------------------------------------ OS & software

    /** Days since the security patch (Build.VERSION.SECURITY_PATCH). */
    fun patchAgeDays(): Long {
        return try {
            val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(Build.VERSION.SECURITY_PATCH)!!
            (System.currentTimeMillis() - d.time) / 86_400_000L
        } catch (_: Exception) { -1 }
    }

    fun pkgVersion(c: Context, pkg: String): String? = try {
        val pi = c.packageManager.getPackageInfo(pkg, 0)
        pi.versionName
    } catch (_: Exception) { null }

    fun webView(c: Context): String =
        if (Build.VERSION.SDK_INT >= 26) android.webkit.WebView.getCurrentWebViewPackage()?.let { "${it.packageName.substringAfterLast('.')} ${it.versionName}" } ?: "—"
        else "—"

    /** The "Google Play system update" (Mainline) version, if there is one. */
    fun mainline(c: Context): String? = pkgVersion(c, "com.google.android.modulemetadata")
        ?: pkgVersion(c, "com.android.modulemetadata")

    fun kernel(): String = System.getProperty("os.version") ?: "—"

    fun buildDate(): String = SimpleDateFormat("d MMM yyyy", Locale.US).format(java.util.Date(Build.TIME))

    // ------------------------------------------------------------ display, sensors, cameras

    @Suppress("DEPRECATION")
    fun display(c: Context): List<Pair<String, String>> {
        val wm = c.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val d = wm.defaultDisplay
        val m = DisplayMetrics()
        d.getRealMetrics(m)
        val inches = sqrt((m.widthPixels / m.xdpi).let { it * it } + (m.heightPixels / m.ydpi).let { it * it }.toDouble())
        val rates = d.supportedModes.map { it.refreshRate.toInt() }.distinct().sorted()
        val out = arrayListOf(
            "Resolution" to "${m.widthPixels} × ${m.heightPixels}",
            "Density" to "${m.densityDpi} dpi (${String.format(Locale.US, "%.1f", m.density)}×)",
            "Size (approx.)" to String.format(Locale.US, "%.1f\"", inches),
            "Refresh rates" to rates.joinToString(" / ") { "$it Hz" },
            "Current refresh" to "${d.refreshRate.toInt()} Hz"
        )
        if (Build.VERSION.SDK_INT >= 26) {
            val hdr = d.hdrCapabilities?.supportedHdrTypes?.map {
                when (it) { 1 -> "Dolby Vision"; 2 -> "HDR10"; 3 -> "HLG"; 4 -> "HDR10+"; else -> "HDR" }
            } ?: emptyList()
            out.add("HDR" to hdr.joinToString(", ").ifEmpty { "No" })
            out.add("Wide colour" to if (d.isWideColorGamut) "Yes" else "No")
        }
        return out
    }

    fun sensors(c: Context): List<Sensor> = (c.getSystemService(Context.SENSOR_SERVICE) as SensorManager).getSensorList(Sensor.TYPE_ALL)

    fun cameras(c: Context): List<Pair<String, String>> = try {
        val cm = c.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        cm.cameraIdList.map { id ->
            val ch = cm.getCameraCharacteristics(id)
            val facing = when (ch.get(CameraCharacteristics.LENS_FACING)) {
                CameraCharacteristics.LENS_FACING_FRONT -> "Front"
                CameraCharacteristics.LENS_FACING_BACK -> "Back"
                else -> "External"
            }
            val px = ch.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
            val mp = if (px != null) px.width * px.height / 1e6 else 0.0
            val flash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val ois = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)?.any { it == 1 } == true
            "$facing camera $id" to "${String.format(Locale.US, "%.1f", mp)} MP" + (if (flash) " · flash" else "") + (if (ois) " · OIS" else "")
        }
    } catch (_: Exception) { emptyList() }

    fun features(c: Context): List<Pair<String, Boolean>> {
        val pm = c.packageManager
        fun f(name: String) = pm.hasSystemFeature(name)
        return listOf(
            "NFC" to f(PackageManager.FEATURE_NFC),
            "Fingerprint" to f(PackageManager.FEATURE_FINGERPRINT),
            "Face unlock (hardware)" to (Build.VERSION.SDK_INT >= 29 && f(PackageManager.FEATURE_FACE)),
            "Bluetooth" to f(PackageManager.FEATURE_BLUETOOTH),
            "Bluetooth LE" to f(PackageManager.FEATURE_BLUETOOTH_LE),
            "GPS" to f(PackageManager.FEATURE_LOCATION_GPS),
            "Infrared remote" to f(PackageManager.FEATURE_CONSUMER_IR),
            "5 GHz Wi-Fi Aware" to f(PackageManager.FEATURE_WIFI_AWARE),
            "Wi-Fi Direct" to f(PackageManager.FEATURE_WIFI_DIRECT),
            "Telephony" to f(PackageManager.FEATURE_TELEPHONY),
            "eSIM" to (Build.VERSION.SDK_INT >= 28 && f(PackageManager.FEATURE_TELEPHONY_EUICC)),
            "USB host (OTG)" to f(PackageManager.FEATURE_USB_HOST),
            "Barometer" to f(PackageManager.FEATURE_SENSOR_BAROMETER),
            "Step counter" to f(PackageManager.FEATURE_SENSOR_STEP_COUNTER),
            "Gyroscope" to f(PackageManager.FEATURE_SENSOR_GYROSCOPE),
            "StrongBox security chip" to (Build.VERSION.SDK_INT >= 28 && f(PackageManager.FEATURE_STRONGBOX_KEYSTORE)),
            "Vulkan graphics" to (Build.VERSION.SDK_INT >= 24 && f(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL))
        )
    }
}
