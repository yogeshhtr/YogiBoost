package com.yogi.boost

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Process
import android.os.storage.StorageManager

/** App usage time, app storage (app / data / cache) and sleeping apps. Needs "Usage access". */
object Usage {

    fun allowed(c: Context): Boolean {
        val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        @Suppress("DEPRECATION")
        val m = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        return m == AppOpsManager.MODE_ALLOWED
    }

    class AppUse(val pkg: String, val name: String, val fgMs: Long, val lastUsed: Long)

    private fun label(c: Context, pkg: String): String = try {
        c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg }

    private fun isUserApp(c: Context, pkg: String): Boolean = try {
        c.packageManager.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM == 0
    } catch (_: Exception) { false }

    /** Foreground time per app over the last [hours] (screen time). */
    fun screenTime(c: Context, hours: Int = 24): List<AppUse> {
        val um = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val stats = um.queryAndAggregateUsageStats(end - hours * 3_600_000L, end)
        return stats.values.filter { it.totalTimeInForeground > 60_000 }
            .map { AppUse(it.packageName, label(c, it.packageName), it.totalTimeInForeground, it.lastTimeUsed) }
            .sortedByDescending { it.fgMs }
    }

    /** User apps not opened for [days] days (or never in the record). */
    fun sleeping(c: Context, days: Int = 30): List<AppUse> {
        val um = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val stats = um.queryAndAggregateUsageStats(end - 365L * 86_400_000L, end)
        val pm = c.packageManager
        @Suppress("DEPRECATION")
        val apps = pm.getInstalledApplications(0).filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 && it.packageName != c.packageName }
        val cutoff = end - days * 86_400_000L
        return apps.mapNotNull { ai ->
            val last = stats[ai.packageName]?.lastTimeUsed ?: 0L
            val installed = try { pm.getPackageInfo(ai.packageName, 0).firstInstallTime } catch (_: Exception) { 0L }
            if (last < cutoff && installed < cutoff) AppUse(ai.packageName, pm.getApplicationLabel(ai).toString(), 0, last) else null
        }.sortedBy { it.lastUsed }
    }

    class AppSize(val pkg: String, val name: String, val app: Long, val data: Long, val cache: Long)

    /** App, data and cache size of every user app (Android 8+). */
    fun sizes(c: Context): List<AppSize> {
        if (Build.VERSION.SDK_INT < 26) return emptyList()
        val ssm = c.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
        val pm = c.packageManager
        @Suppress("DEPRECATION")
        val apps = pm.getInstalledApplications(0)
        val out = ArrayList<AppSize>()
        for (ai in apps) {
            if (!isUserApp(c, ai.packageName) && ai.packageName != c.packageName) continue
            try {
                val s = ssm.queryStatsForPackage(StorageManager.UUID_DEFAULT, ai.packageName, Process.myUserHandle())
                out.add(AppSize(ai.packageName, pm.getApplicationLabel(ai).toString(), s.appBytes, s.dataBytes, s.cacheBytes))
            } catch (_: Exception) {}
        }
        return out
    }

    /** What fills the storage: apps, photos & videos, audio… (Android 8+). */
    fun storageMap(c: Context): List<Pair<String, Long>> {
        if (Build.VERSION.SDK_INT < 26) return emptyList()
        return try {
            val ssm = c.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
            val e = ssm.queryExternalStatsForUser(StorageManager.UUID_DEFAULT, Process.myUserHandle())
            val total = ssm.getTotalBytes(StorageManager.UUID_DEFAULT)
            val free = ssm.getFreeBytes(StorageManager.UUID_DEFAULT)
            val apps = sizes(c).sumOf { it.app + it.data }
            val known = e.imageBytes + e.videoBytes + e.audioBytes + apps
            val other = (e.totalBytes - e.imageBytes - e.videoBytes - e.audioBytes).coerceAtLeast(0)
            listOf(
                "🖼️ Photos" to e.imageBytes,
                "🎬 Videos" to e.videoBytes,
                "🎵 Audio" to e.audioBytes,
                "📦 Your apps & their data" to apps,
                "📁 Other files (downloads, documents…)" to other,
                "⚙️ Android system & system apps" to (total - free - known - other).coerceAtLeast(0),
                "🟢 Free" to free
            )
        } catch (_: Exception) { emptyList() }
    }
}
