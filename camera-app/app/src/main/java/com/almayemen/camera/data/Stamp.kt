package com.almayemen.camera.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.icu.util.ULocale
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

data class LocationInfo(val lat: Double, val lon: Double, val address: String?)

object StampBuilder {

    fun lines(s: AppSettings, timeMs: Long, loc: LocationInfo?): List<String> {
        val out = mutableListOf<String>()
        val locale = if (s.stampFormat.arabicNames) Locale("ar") else Locale.US
        out += java.text.SimpleDateFormat(s.stampFormat.pattern, locale).format(Date(timeMs))
        if (s.stampHijri) out += hijri(timeMs)
        if (s.stampLocation && loc != null) {
            loc.address?.takeIf { it.isNotBlank() }?.let { out += it }
            if (s.stampCoords) out += String.format(Locale.US, "%.5f, %.5f", loc.lat, loc.lon)
        }
        if (s.stampCustom.isNotBlank()) out += s.stampCustom.trim()
        return out
    }

    fun hijri(timeMs: Long): String = try {
        val fmt = android.icu.text.SimpleDateFormat(
            "d MMMM y 'هـ'",
            ULocale("ar@calendar=islamic-umalqura;numbers=latn")
        )
        fmt.format(Date(timeMs))
    } catch (e: Exception) {
        ""
    }
}

/** يتابع الموقع لإضافته للختم وبيانات الصورة (بدون خدمات جوجل) */
class LocationHelper(private val ctx: Context) : LocationListener {
    @Volatile
    var latest: LocationInfo? = null
        private set
    private val lm = ctx.getSystemService(LocationManager::class.java)
    private val exec = Executors.newSingleThreadExecutor()
    private var running = false
    private var lastGeocoded: Location? = null

    fun hasPermission() = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
        ctx, Manifest.permission.ACCESS_COARSE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun start() {
        if (running || !hasPermission() || lm == null) return
        running = true
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                if (lm.isProviderEnabled(p)) {
                    lm.getLastKnownLocation(p)?.let { onLocationChanged(it) }
                    lm.requestLocationUpdates(p, 5000L, 10f, this, Looper.getMainLooper())
                }
            } catch (_: Exception) {
            }
        }
    }

    fun stop() {
        if (!running) return
        running = false
        try { lm?.removeUpdates(this) } catch (_: Exception) {}
    }

    override fun onLocationChanged(location: Location) {
        val prevAddr = latest?.address
        val near = lastGeocoded?.let { it.distanceTo(location) < 80f } ?: false
        latest = LocationInfo(location.latitude, location.longitude, if (near) prevAddr else prevAddr)
        if (!near) {
            lastGeocoded = location
            exec.execute {
                try {
                    @Suppress("DEPRECATION")
                    val list = Geocoder(ctx, Locale("ar")).getFromLocation(location.latitude, location.longitude, 1)
                    val a = list?.firstOrNull()
                    if (a != null) {
                        val parts = listOfNotNull(a.thoroughfare, a.subLocality, a.locality, a.subAdminArea, a.adminArea, a.countryName)
                            .map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(4)
                        val addr = if (parts.isNotEmpty()) parts.joinToString("، ") else a.getAddressLine(0)
                        latest = LocationInfo(location.latitude, location.longitude, addr)
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}
}
