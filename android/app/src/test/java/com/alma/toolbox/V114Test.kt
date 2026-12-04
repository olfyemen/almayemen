package com.alma.toolbox

import com.alma.toolbox.applock.AppLock
import com.alma.toolbox.qibla.QiblaMath
import com.alma.toolbox.solar.Appliance
import com.alma.toolbox.solar.SolarCalc
import com.alma.toolbox.solar.SolarData
import com.alma.toolbox.solar.solarArticles
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class V114Test {
    @Test fun qiblaBearingsMatchPublishedValues() {
        assertEquals(136.1, QiblaMath.bearing(30.0444, 31.2357), 0.3)   // Cairo
        assertEquals(119.0, QiblaMath.bearing(51.5, -0.12), 0.3)        // London
        assertEquals(326.3, QiblaMath.bearing(15.3694, 44.1910), 0.3)   // Sanaa
        assertEquals(0.0, QiblaMath.distanceKm(QiblaMath.KAABA_LAT, QiblaMath.KAABA_LON), 0.01)
        assertEquals(1280.0, QiblaMath.distanceKm(30.0444, 31.2357), 20.0)   // Cairo–Makkah ≈ 1280 km
        assertEquals(-20.0, QiblaMath.diff(10.0, 350.0), 1e-9)
        assertEquals(20.0, QiblaMath.diff(350.0, 10.0), 1e-9)
    }

    @Test fun sunIsOverTheKaabaOnItsDay() {
        val t = ZonedDateTime.of(2026, 5, 28, 12, 18, 0, 0, ZoneOffset.ofHours(3))
        val (_, el) = QiblaMath.sun(QiblaMath.KAABA_LAT, QiblaMath.KAABA_LON, t)
        assertTrue("elevation $el", el > 88.5)
        // and from Cairo, the sun's direction then is the qibla
        val (az, _) = QiblaMath.sun(30.0444, 31.2357, t)
        assertEquals(QiblaMath.bearing(30.0444, 31.2357), az, 2.0)
        val next = QiblaMath.nextOverhead(ZonedDateTime.of(2026, 6, 1, 0, 0, 0, 0, ZoneOffset.UTC))
        assertEquals(7, next.monthValue); assertEquals(16, next.dayOfMonth)
    }

    @Test fun solarSizing() {
        val d = SolarData(items = listOf(
            Appliance(1, "لمبات", 10, 6, dayHours = 0.0, nightHours = 6.0),
            Appliance(2, "مروحة", 75, 2, dayHours = 6.0, nightHours = 2.0, motor = true),
        ), sunHours = 5.5, battery = "lithium", batteryV = 12, batteryAh = 200, panelW = 550)
        val r = SolarCalc.compute(d)
        assertEquals(210, r.peakW)
        assertEquals(900.0, r.dayWh, 1e-6)
        assertEquals(660.0, r.nightWh, 1e-6)
        assertEquals(12, r.systemV)
        assertEquals(300, r.inverterW)                          // max(262.5, 180) -> 300
        assertEquals(660 / (0.8 * 0.9), r.batteryWh, 1e-6)      // 916.7 Wh
        assertEquals(1, r.batParallel)
        assertEquals(1, r.panels)                               // 1560/0.9/0.95/4.4 ≈ 415 W
        assertEquals(60, r.controllerA)                         // 550/12*1.25 ≈ 57 A
        // 48 V batteries force a 48 V system
        assertEquals(48, SolarCalc.compute(d.copy(batteryV = 48)).systemV)
        // nothing at night: no batteries needed
        assertEquals(0, SolarCalc.compute(d.copy(items = listOf(Appliance(1, "مضخة", 750, 1, 2.0, 0.0, true)))).batParallel)
    }

    @Test fun articlesAreWellFormed() {
        val keys = setOf("system", "daynight", "water", "series", "mppt", "tilt", "suncurve")
        assertTrue(solarArticles.size >= 12)
        assertEquals(solarArticles.size, solarArticles.map { it.id }.toSet().size)
        solarArticles.forEach { a ->
            assertTrue(a.level in 1..3)
            Regex("\\[\\[(\\w+)]]").findAll(a.body).forEach { assertTrue("${a.title}: ${it.value}", it.groupValues[1] in keys) }
        }
    }

    @Test fun appLockDecisions() {
        val locked = setOf("wa", "gallery")
        val unl = mutableSetOf<String>()
        assertEquals("wa", AppLock.decide("wa", "home", locked, unl, true, "me"))
        unl += "wa"
        assertNull(AppLock.decide("wa", "wa", locked, unl, true, "me"))          // still inside, unlocked
        assertNull(AppLock.decide("me", "wa", locked, unl, true, "me"))          // our lock screen doesn't count
        assertNull(AppLock.decide("home", "wa", locked, unl, true, "me"))        // left WhatsApp ...
        assertFalse("wa" in unl)                                                 // ... so it locks again
        unl += "wa"
        assertNull(AppLock.decide("home", "wa", locked, unl, false, "me"))       // screen-off mode keeps it open
        assertTrue("wa" in unl)
        assertNull(AppLock.decide("calc", "home", locked, unl, true, "me"))
    }
}
