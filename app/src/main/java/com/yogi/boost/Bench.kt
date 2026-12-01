package com.yogi.boost

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

/**
 * Small, repeatable benchmarks. The point isn't to beat other phones but to compare YOUR phone with itself over
 * months: a falling score means something is wrong (heat, storage wear, a misbehaving app).
 */
object Bench {

    /** One unit of CPU work: integer + floating maths that compilers can't skip. */
    private fun work(seed: Long): Long {
        var x = seed
        var f = 1.0001
        for (i in 0 until 20000) {
            x = x * 6364136223846793005L + 1442695040888963407L
            f = f * 1.0000001 + (x and 0xFF) * 1e-9
            if (f > 2) f -= 1
        }
        return x xor f.toBits()
    }

    /** Work units per second on [threads] threads for [ms]. */
    fun cpu(threads: Int, ms: Long, stop: AtomicBoolean): Double {
        val count = AtomicLong()
        val end = System.nanoTime() + ms * 1_000_000
        val sink = AtomicLong()
        val ts = (0 until threads).map { k ->
            Thread {
                var local = 0L
                var acc = k.toLong()
                while (System.nanoTime() < end && !stop.get()) { acc = work(acc); local++ }
                count.addAndGet(local)
                sink.addAndGet(acc)
            }.also { it.start() }
        }
        ts.forEach { it.join() }
        return count.get() / (ms / 1000.0)
    }

    /** Memory copy speed in GB/s (copies a 32 MB array back and forth). */
    fun memory(stop: AtomicBoolean): Double {
        val n = 4 * 1024 * 1024
        val a = LongArray(n) { it.toLong() }
        val b = LongArray(n)
        var bytes = 0.0
        val t0 = System.nanoTime()
        var k = 0
        while (System.nanoTime() - t0 < 2_000_000_000L && !stop.get()) {
            if (k % 2 == 0) System.arraycopy(a, 0, b, 0, n) else System.arraycopy(b, 0, a, 0, n)
            bytes += n * 8.0
            k++
        }
        return bytes / ((System.nanoTime() - t0) / 1e9) / 1e9
    }

    class StorageResult(val writeMBs: Double, val readMBs: Double, val randomIops: Double)

    /** Sequential write + read of 256 MB, and 4 KB random reads, in the app's own folder (deleted after). */
    fun storage(c: Context, stop: AtomicBoolean, onStep: (String) -> Unit): StorageResult {
        val f = File(c.filesDir, "bench.tmp")
        val size = 256 * 1024 * 1024
        val buf = ByteArray(4 * 1024 * 1024) { (it * 31).toByte() }
        try {
            onStep("Writing 256 MB…")
            var t0 = System.nanoTime()
            FileOutputStream(f).use { o ->
                var w = 0
                while (w < size && !stop.get()) { o.write(buf); w += buf.size }
                o.fd.sync()
            }
            val write = size / 1e6 / ((System.nanoTime() - t0) / 1e9)
            onStep("Reading 256 MB…")
            t0 = System.nanoTime()
            f.inputStream().use { s -> while (s.read(buf) > 0 && !stop.get()) { } }
            val read = size / 1e6 / ((System.nanoTime() - t0) / 1e9)
            onStep("Random 4 KB reads…")
            val small = ByteArray(4096)
            val rnd = java.util.Random(1)
            var ops = 0
            t0 = System.nanoTime()
            RandomAccessFile(f, "r").use { r ->
                while (System.nanoTime() - t0 < 2_000_000_000L && !stop.get()) {
                    r.seek(rnd.nextInt(size / 4096) * 4096L)
                    r.readFully(small)
                    ops++
                }
            }
            val iops = ops / ((System.nanoTime() - t0) / 1e9)
            return StorageResult(write, read, iops)
        } finally {
            f.delete()
        }
    }

    class ThrottleResult(val points: List<Double>, val temps: List<Double>, val retention: Double, val tempRise: Double)

    /**
     * Full load on every core for [seconds]; measures how much speed is kept at the end compared with the
     * start. Phones that overheat (dust, swollen battery, thick case) keep much less.
     */
    fun throttle(c: Context, seconds: Int, stop: AtomicBoolean, onPoint: (Int, Double, Double) -> Unit): ThrottleResult {
        val pts = ArrayList<Double>()
        val temps = ArrayList<Double>()
        val t0 = Batt.read(c).temp
        val n = seconds / 5
        for (k in 0 until n) {
            if (stop.get()) break
            val score = cpu(Sys.cores(), 5000, stop)
            val t = Batt.read(c).temp
            pts.add(score)
            temps.add(t)
            onPoint(k, score, t)
        }
        if (pts.size < 2) return ThrottleResult(pts, temps, Double.NaN, 0.0)
        val start = pts.take(2).average()
        val end = pts.takeLast(2).average()
        return ThrottleResult(pts, temps, end / start * 100, (temps.lastOrNull() ?: t0) - t0)
    }

    /**
     * Battery internal resistance (experimental): R = ΔV / ΔI between idle and full CPU load.
     * Resistance rises as a battery ages. Needs the phone unplugged.
     */
    fun resistance(c: Context, stop: AtomicBoolean, onStep: (String) -> Unit): Double {
        fun avg(ms: Long): Pair<Double, Double> {
            var v = 0.0; var i = 0.0; var n = 0
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end && !stop.get()) {
                val r = Batt.read(c)
                v += r.mv; i += r.ma; n++
                Thread.sleep(250)
            }
            return if (n == 0) Double.NaN to Double.NaN else v / n to i / n
        }
        if (Batt.read(c).plugged) throw IllegalStateException("Unplug the charger first")
        onStep("Measuring at rest (5 s)… keep the screen still")
        val (v0, i0) = avg(5000)
        onStep("Measuring under load (6 s)…")
        val loadStop = AtomicBoolean(false)
        val loader = Thread { while (!loadStop.get() && !stop.get()) cpu(Sys.cores(), 500, loadStop) }
        loader.start()
        Thread.sleep(1500)
        val (v1, i1) = avg(4500)
        loadStop.set(true)
        loader.join(3000)
        val dI = (i0 - i1) / 1000.0           // amps (draining current is negative)
        val dV = (v0 - v1) / 1000.0           // volts
        if (dI < 0.15 || v0.isNaN()) throw IllegalStateException("The current barely changed (${f0(dI * 1000)} mA), so the result would be noise. This phone may not report live current.")
        return dV / dI * 1000                 // mΩ
    }

    fun mean(v: List<Double>) = if (v.isEmpty()) Double.NaN else v.average()
    fun sd(v: List<Double>): Double {
        if (v.size < 2) return 0.0
        val m = v.average()
        return sqrt(v.sumOf { (it - m) * (it - m) } / (v.size - 1))
    }
}
