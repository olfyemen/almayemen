package com.alma.toolbox.qibla

import java.time.ZonedDateTime
import java.time.ZoneOffset
import kotlin.math.*

/** Pure math for the qibla, so it can be tested. */
object QiblaMath {
    /** The Kaaba. */
    const val KAABA_LAT = 21.422487
    const val KAABA_LON = 39.826206

    private fun rad(d: Double) = Math.toRadians(d)
    private fun deg(r: Double) = Math.toDegrees(r)
    fun norm(a: Double) = ((a % 360) + 360) % 360
    /** Signed smallest difference b - a in (-180, 180]. */
    fun diff(a: Double, b: Double): Double { val d = norm(b - a); return if (d > 180) d - 360 else d }

    /** Great-circle initial bearing from (lat, lon) to the Kaaba, degrees from true north. */
    fun bearing(lat: Double, lon: Double): Double {
        val p1 = rad(lat); val p2 = rad(KAABA_LAT); val dl = rad(KAABA_LON - lon)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return norm(deg(atan2(y, x)))
    }

    /** Distance to the Kaaba in km (haversine). */
    fun distanceKm(lat: Double, lon: Double): Double {
        val p1 = rad(lat); val p2 = rad(KAABA_LAT)
        val a = sin((p2 - p1) / 2).pow(2) + cos(p1) * cos(p2) * sin(rad(KAABA_LON - lon) / 2).pow(2)
        return 6371.0088 * 2 * atan2(sqrt(a), sqrt(1 - a))
    }

    /** Sun azimuth (from true north) and elevation, degrees (NOAA approximation, error well under 1°). */
    fun sun(lat: Double, lon: Double, t: ZonedDateTime): Pair<Double, Double> {
        val u = t.withZoneSameInstant(ZoneOffset.UTC)
        val hour = u.hour + u.minute / 60.0 + u.second / 3600.0
        val g = 2 * PI / (if (u.toLocalDate().isLeapYear) 366 else 365) * (u.dayOfYear - 1 + (hour - 12) / 24)
        val eqt = 229.18 * (0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g))
        val decl = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) + 0.000907 * sin(2 * g) -
            0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
        val tst = hour * 60 + eqt + 4 * lon
        val ha = rad(tst / 4 - 180)
        val la = rad(lat)
        val cosZen = (sin(la) * sin(decl) + cos(la) * cos(decl) * cos(ha)).coerceIn(-1.0, 1.0)
        val zen = acos(cosZen)
        val az = atan2(sin(ha), cos(ha) * sin(la) - tan(decl) * cos(la))
        return norm(deg(az) + 180) to (90 - deg(zen))
    }

    /**
     * The two days a year the sun is right above the Kaaba: at that moment, wherever the sun is visible,
     * facing the sun = facing the qibla. (28 May 12:18 and 16 July 12:27, Makkah time = UTC+3.)
     */
    fun nextOverhead(now: ZonedDateTime): ZonedDateTime {
        val mk = ZoneOffset.ofHours(3)
        val y = now.withZoneSameInstant(mk).year
        val list = (y..y + 1).flatMap { yy ->
            listOf(ZonedDateTime.of(yy, 5, 28, 12, 18, 0, 0, mk), ZonedDateTime.of(yy, 7, 16, 12, 27, 0, 0, mk))
        }
        return list.first { it.isAfter(now.minusMinutes(5)) }
    }

    fun compass8(a: Double): String = listOf("الشمال", "الشمال الشرقي", "الشرق", "الجنوب الشرقي", "الجنوب", "الجنوب الغربي", "الغرب", "الشمال الغربي")[(((norm(a) + 22.5) / 45).toInt()) % 8]
}
