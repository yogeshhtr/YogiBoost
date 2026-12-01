package com.yogi.boost

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Records the battery in the background (every 1 % change, and at least every 5 min while charging or
 * every 15 min otherwise), keeps a live notification, and raises the charge-limit and heat alarms.
 */
class BoostService : Service() {
    private var last: Sample? = null
    private var limitFired = false
    private var heatFired = 0L

    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = record(i.action == Intent.ACTION_SCREEN_ON || i.action == Intent.ACTION_SCREEN_OFF)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        Boost.channels(this)
        val n = note(Batt.read(this))
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        val f = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        f.addAction(Intent.ACTION_SCREEN_ON)
        f.addAction(Intent.ACTION_SCREEN_OFF)
        f.addAction(Intent.ACTION_POWER_CONNECTED)
        f.addAction(Intent.ACTION_POWER_DISCONNECTED)
        ContextCompat.registerReceiver(this, rx, f, ContextCompat.RECEIVER_NOT_EXPORTED)
        record(true)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        try { unregisterReceiver(rx) } catch (_: Exception) {}
        super.onDestroy()
    }

    private fun record(force: Boolean) {
        val r = Batt.read(this)
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val s = Sample(System.currentTimeMillis(), r.level, r.mv, r.temp, r.ma, r.status, r.plug, pm.isInteractive, r.cc)
        val p = last
        val due = p == null || force || p.level != s.level || p.plugged != s.plugged || p.screen != s.screen ||
            s.t - p.t >= (if (s.plugged) 300_000L else 900_000L)
        if (!due) return
        last = s
        try { Batt.append(this, s) } catch (_: Exception) {}
        try { NotificationManagerCompat.from(this).notify(1, note(r)) } catch (_: SecurityException) {}
        alarms(r)
    }

    private fun alarms(r: Reading) {
        val limit = Store.int("limit", 80)
        if (Store.bool("limit_on", true) && r.plugged && r.level >= limit && !limitFired) {
            limitFired = true
            Boost.alert(this, 2, "🔌 Battery at ${r.level}%", "Unplug now to keep the battery healthy (your limit: $limit%).")
        }
        if (!r.plugged) limitFired = false
        val hot = Store.int("hot", 42)
        if (Store.bool("hot_on", true) && r.temp >= hot && System.currentTimeMillis() - heatFired > 30 * 60_000L) {
            heatFired = System.currentTimeMillis()
            Boost.alert(this, 3, "🔥 Battery is hot: ${f1(r.temp)} °C",
                if (r.plugged) "Unplug or remove the case; heat while charging ages the battery fastest." else "Close heavy apps and keep the phone out of the sun.")
        }
    }

    private fun note(r: Reading): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val ma = if (r.currentSupported) "  ·  ${if (r.ma > 0) "+" else ""}${r.ma} mA" else ""
        return NotificationCompat.Builder(this, Boost.CH_LIVE)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("${r.level}%  ·  ${f1(r.temp)} °C$ma")
            .setContentText(r.statusText() + if (r.plugged) " · ${r.plugText()}" else "")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Store.init(c)
        Boost.startIfOn(c)
        Boost.scheduleCheckup(c)
    }
}

/** The weekly "time for a check-up" reminder. */
class CheckupReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Store.init(c)
        Boost.channels(c)
        Boost.alert(c, 4, "🩺 Weekly phone check-up", "Tap to see your Phone Health Score and this week's tips.")
        Boost.scheduleCheckup(c)
    }
}

object Boost {
    const val CH_LIVE = "live"
    const val CH_ALERT = "alerts"

    fun channels(c: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(CH_LIVE, "Battery monitor", NotificationManager.IMPORTANCE_MIN))
            nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Battery alerts & check-ups", NotificationManager.IMPORTANCE_HIGH))
        }
    }

    fun alert(c: Context, id: Int, title: String, text: String) {
        val open = PendingIntent.getActivity(c, id, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, CH_ALERT)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try { NotificationManagerCompat.from(c).notify(id, n) } catch (_: SecurityException) {}
    }

    fun startIfOn(c: Context) {
        if (!Store.bool("monitor", false)) return
        try { ContextCompat.startForegroundService(c, Intent(c, BoostService::class.java)) } catch (_: Exception) {}
    }

    fun stop(c: Context) {
        c.stopService(Intent(c, BoostService::class.java))
    }

    fun scheduleCheckup(c: Context) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(c, 9, Intent(c, CheckupReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (!Store.bool("weekly", true)) { am.cancel(pi); return }
        val now = System.currentTimeMillis()
        var at = Store.str("checkup_at", "0").toLongOrNull() ?: 0L
        if (at <= now + 60_000L) {
            at = now + 7L * 86_400_000L
            Store.setStr("checkup_at", at.toString())
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }
}
