package com.yogi.boost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoostTest {
    private val h = 3_600_000L
    private val CHARGING = 2
    private val DISCHARGING = 3

    private fun s(t: Long, level: Int, ma: Int, plug: Int, cc: Int = -1, temp: Double = 30.0, screen: Boolean = false) =
        Sample(t, level, 4000, temp, ma, if (plug != 0) CHARGING else DISCHARGING, plug, screen, cc)

    @Test fun currentUnits() {
        assertEquals(1500, Batt.toMa(1_500_000, CHARGING, true))      // µA → mA
        assertEquals(-450, Batt.toMa(450_000, DISCHARGING, false))     // sign from status
        assertEquals(-450, Batt.toMa(-450, DISCHARGING, false))        // already mA
        assertEquals(1200, Batt.toMa(-1200, CHARGING, true))           // vendor with reversed sign
        assertEquals(0, Batt.toMa(Int.MIN_VALUE, CHARGING, true))      // not supported
    }

    @Test fun sampleRoundTrip() {
        val x = Sample(123L, 55, 3912, 31.5, -420, 3, 0, true, 2_400_000)
        assertEquals(x, Sample.decode(x.encode()))
    }

    @Test fun sessionsAndCapacity() {
        // charge 20 % → 80 % adding 3000 mAh (charge counter in µAh) → 5000 mAh full
        val list = listOf(
            s(0, 20, 2000, 1, 1_000_000), s(h / 2, 50, 2000, 1, 2_500_000), s(h, 80, 2000, 1, 4_000_000),
            s(h + 60_000, 80, -300, 0, 4_000_000), s(3 * h, 60, -300, 0, 3_000_000)
        )
        val ss = Batt.sessions(list)
        assertEquals(2, ss.size)
        assertTrue(ss[0].charging)
        assertEquals(60, ss[0].delta)
        assertEquals(3000.0, ss[0].mah, 1e-9)
        assertTrue(ss[0].ccBased)
        assertEquals(5000.0, Batt.capacityEstimate(ss), 1e-9)
        assertEquals(0.2, Batt.cyclesLogged(list), 1e-9)
    }

    @Test fun capacityWithoutChargeCounter() {
        // no charge counter: integrate 1000 mA over 2 h = 2000 mAh for 40 % → 5000 mAh
        val list = (0..8).map { k -> s(k * h / 4, 40 + k * 5, 1000, 1) }
        val ss = Batt.sessions(list)
        assertEquals(1, ss.size)
        assertEquals(2000.0, ss[0].mah, 1e-6)
        assertEquals(5000.0, Batt.capacityEstimate(ss), 1e-6)
    }

    @Test fun sessionsBreakOnGaps() {
        val list = listOf(s(0, 90, -200, 0), s(h, 85, -200, 0), s(5 * h, 70, -200, 0), s(6 * h, 65, -200, 0))
        assertEquals(2, Batt.sessions(list).size)
    }

    @Test fun drain() {
        val list = listOf(
            s(0, 100, -500, 0, screen = true), s(h, 90, -500, 0, screen = false), s(3 * h, 88, -50, 0, screen = false)
        )
        val (on, off) = Batt.drain(list)
        assertEquals(10.0, on, 1e-9)
        assertEquals(1.0, off, 1e-9)
    }

    @Test fun agingModel() {
        assertEquals(1.0, Batt.arrhenius(25.0), 1e-9)
        assertTrue(Batt.arrhenius(35.0) > 1.8)        // ~2× faster per +10 °C
        val cool = (0..48).map { k -> s(k * h, 50, -100, 0, temp = 25.0) }
        val hot = (0..48).map { k -> s(k * h, 95, -100, 0, temp = 42.0) }
        val a1 = Batt.aging(cool)!!
        val a2 = Batt.aging(hot)!!
        assertEquals(2.0, a1.calendarPct, 1e-6)       // calibrated: 25 °C, 50 % → 2 %/year
        assertTrue(a2.yearLossPct > 3 * a1.yearLossPct)
        assertEquals("heat", a2.mainCause)
        assertNull(Batt.aging(cool.take(3)))
    }

    @Test fun derParser() {
        // [704] EXPLICIT SEQUENCE { OCTET STRING(2), BOOLEAN true, ENUMERATED 0 }
        val rot = byteArrayOf(0x30, 0x0A, 0x04, 0x02, 0x11, 0x22, 0x01, 0x01, 0xFF.toByte(), 0x0A, 0x01, 0x00)
        val tagged = byteArrayOf(0xBF.toByte(), 0x85.toByte(), 0x40, rot.size.toByte()) + rot
        val t = Der.parse(tagged, 0)
        assertEquals(704, t.tagNumber)
        assertEquals(2, t.tagClass)
        val seq = Der.children(t.value)[0]
        val f = Der.children(seq.value)
        assertEquals(3, f.size)
        assertEquals(-1, f[1].value[0].toInt())        // true
        assertEquals(0L, Der.int(f[2].value))
        assertEquals(-1L, Der.int(byteArrayOf(0xFF.toByte())))
        assertEquals(300L, Der.int(byteArrayOf(0x01, 0x2C)))
        // long-form length
        val big = byteArrayOf(0x04, 0x81.toByte(), 0x80.toByte()) + ByteArray(128)
        assertEquals(128, Der.parse(big, 0).value.size)
    }

    @Test fun storageForecast() {
        val day = 86_400_000L
        val filling = (0..9).map { Snap(it * day, 80, 0.0, 20_000_000_000L - it * 500_000_000L, 0.0, 0.0) }
        val d = Health.daysUntilFull(filling)
        assertNotNull(d)
        assertEquals(31.0, d!!, 0.5)                   // 15.5 GB left at 0.5 GB/day
        val steady = (0..9).map { Snap(it * day, 80, 0.0, 20_000_000_000L, 0.0, 0.0) }
        assertNull(Health.daysUntilFull(steady))
        val snap = Snap(1L, 77, 91.5, 123L, 4.5, 300.0)
        assertEquals(snap, Snap.decode(snap.encode()))
    }

    @Test fun chargerWords() {
        assertTrue(Batt.chargerWord(4.5).startsWith("Slow"))
        assertTrue(Batt.chargerWord(20.0).startsWith("Fast"))
        assertTrue(Batt.chargerWord(1.0).startsWith("Very slow"))
    }
}
