package com.alma.toolbox.qibla

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.alma.toolbox.core.Stores
import com.alma.toolbox.ui.*
import java.time.Duration
import java.time.ZonedDateTime
import java.util.Locale
import kotlin.math.*

private data class Fix(val lat: Double, val lon: Double, val acc: Float, val source: String)

private fun savedFix(ctx: Context): Fix {
    val p = ctx.getSharedPreferences("qibla", 0)
    if (p.contains("latb")) return Fix(java.lang.Double.longBitsToDouble(p.getLong("latb", 0)),
        java.lang.Double.longBitsToDouble(p.getLong("lonb", 0)), p.getFloat("acc", 0f), "موقعك المحفوظ")
    Stores.init(ctx)
    val s = Stores.silent.value.prayer
    return Fix(s.lat, s.lon, -1f, "مدينة ${s.city} (من إعدادات الصلاة)")
}

private fun saveFix(ctx: Context, l: Location) = ctx.getSharedPreferences("qibla", 0).edit()
    .putLong("latb", l.latitude.toRawBits()).putLong("lonb", l.longitude.toRawBits())
    .putFloat("acc", l.accuracy).apply()

@SuppressLint("MissingPermission")
private fun requestFix(ctx: Context, onFix: (Location?) -> Unit) {
    val lm = ctx.getSystemService(LocationManager::class.java)
    val provider = when {
        lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
        lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
        else -> { onFix(null); return }
    }
    if (Build.VERSION.SDK_INT >= 30) lm.getCurrentLocation(provider, null, ContextCompat.getMainExecutor(ctx)) { onFix(it) }
    else @Suppress("DEPRECATION") lm.requestSingleUpdate(provider, { onFix(it) }, android.os.Looper.getMainLooper())
}

@Composable
fun QiblaScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var fix by remember { mutableStateOf(savedFix(ctx)) }
    var locating by remember { mutableStateOf(false) }
    var heading by remember { mutableStateOf<Double?>(null) }
    var accuracy by remember { mutableIntStateOf(SensorManager.SENSOR_STATUS_ACCURACY_HIGH) }
    var field by remember { mutableFloatStateOf(45f) }
    var flat by remember { mutableStateOf(true) }
    var noSensor by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(ZonedDateTime.now()) }

    fun locate() {
        locating = true
        requestFix(ctx) { l ->
            locating = false
            if (l != null) { saveFix(ctx, l); fix = Fix(l.latitude, l.longitude, l.accuracy, "GPS الآن") }
            else android.widget.Toast.makeText(ctx, "شغّل الموقع (GPS) في الهاتف ثم أعد المحاولة", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) locate() }
    fun askLocate() {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) locate()
        else perm.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) locate()
        while (true) { kotlinx.coroutines.delay(30_000); now = ZonedDateTime.now() }
    }

    val declination = remember(fix) { GeomagneticField(fix.lat.toFloat(), fix.lon.toFloat(), 0f, System.currentTimeMillis()).declination.toDouble() }
    val qibla = remember(fix) { QiblaMath.bearing(fix.lat, fix.lon) }

    // compass: rotation vector (fused gyro + magnetometer + accelerometer), magnetic -> true north with declination
    DisposableEffect(Unit) {
        val act = ctx as? Activity
        val oldOrientation = act?.requestedOrientation
        act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val sm = ctx.getSystemService(SensorManager::class.java)
        val rv = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val mag = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var sx = 0.0; var sy = 0.0
        val r = FloatArray(9); val out = FloatArray(9); val o = FloatArray(3)
        var grav: FloatArray? = null; var geo: FloatArray? = null
        fun push(az: Double) {
            // smooth on the unit circle (no jump at 359°→0°)
            val a = 0.12
            sx = sx * (1 - a) + cos(Math.toRadians(az)) * a; sy = sy * (1 - a) + sin(Math.toRadians(az)) * a
            heading = QiblaMath.norm(Math.toDegrees(atan2(sy, sx)) + declination)
        }
        fun fromMatrix() {
            flat = abs(r[8]) >= 0.7f // device z axis close to vertical
            if (flat) SensorManager.getOrientation(r, o)
            else { SensorManager.remapCoordinateSystem(r, SensorManager.AXIS_X, SensorManager.AXIS_Z, out); SensorManager.getOrientation(out, o) }
            push(Math.toDegrees(o[0].toDouble()))
        }
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                when (e.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> { SensorManager.getRotationMatrixFromVector(r, e.values); fromMatrix() }
                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        field = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
                        if (rv == null) { geo = e.values.clone(); val g = grav; if (g != null && SensorManager.getRotationMatrix(r, null, g, e.values)) fromMatrix() }
                    }
                    Sensor.TYPE_ACCELEROMETER -> grav = e.values.clone()
                }
            }
            override fun onAccuracyChanged(s: Sensor, a: Int) { if (s.type == Sensor.TYPE_MAGNETIC_FIELD || s.type == Sensor.TYPE_ROTATION_VECTOR) accuracy = a }
        }
        if (rv == null && (mag == null || acc == null)) noSensor = true
        rv?.let { sm.registerListener(l, it, SensorManager.SENSOR_DELAY_GAME) }
        mag?.let { sm.registerListener(l, it, SensorManager.SENSOR_DELAY_UI) }
        if (rv == null) acc?.let { sm.registerListener(l, it, SensorManager.SENSOR_DELAY_GAME) }
        onDispose { sm.unregisterListener(l); if (oldOrientation != null) act.requestedOrientation = oldOrientation }
    }

    val h = heading
    val off = if (h != null) QiblaMath.diff(h, qibla) else null
    val aligned = off != null && abs(off) <= 3
    var buzzed by remember { mutableStateOf(false) }
    LaunchedEffect(aligned) {
        if (aligned && !buzzed) {
            buzzed = true
            runCatching { ctx.getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE)) }
        }
        if (!aligned) buzzed = false
    }

    ToolScaffold("🧭 اتجاه القبلة", onBack) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (noSensor) Banner("هذا الهاتف ليس فيه حساس بوصلة. استعمل «التحقق بالشمس» في الأسفل.", "حسناً") {}
            Text(when {
                h == null -> "جارٍ قراءة البوصلة…"
                aligned -> "✅ أنت متجه إلى القبلة"
                off!! > 0 -> "استدر يميناً ${off.roundToInt()}°"
                else -> "استدر يساراً ${(-off!!).roundToInt()}°"
            }, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = if (aligned) Good else MaterialTheme.colorScheme.onBackground)
            Dial(h ?: 0.0, qibla, aligned)
            if (!flat) Text("📱 الهاتف مرفوع: يُقاس الاتجاه الذي تنظر إليه الكاميرا", style = MaterialTheme.typography.bodySmall)
            if (accuracy < SensorManager.SENSOR_STATUS_ACCURACY_HIGH || field < 20 || field > 70) Banner(
                if (field < 20 || field > 70) "⚠ تداخل مغناطيسي (${field.roundToInt()} µT). ابتعد عن الحديد والسماعات والأجهزة، وأزل الجراب المغناطيسي."
                else "⚠ البوصلة تحتاج معايرة: حرّك الهاتف في الهواء على شكل رقم 8 عدة مرات.", "تم", Warn) { accuracy = SensorManager.SENSOR_STATUS_ACCURACY_HIGH }

            SectionCard {
                ValueRow("اتجاه القبلة", String.format(Locale.US, "%.1f° من الشمال الحقيقي (%s)", qibla, QiblaMath.compass8(qibla)))
                ValueRow("المسافة إلى الكعبة", String.format(Locale.US, "%,.0f كم", QiblaMath.distanceKm(fix.lat, fix.lon)))
                ValueRow("الموقع", fix.source + if (fix.acc > 0) " ±${fix.acc.roundToInt()} م" else "")
                ValueRow("انحراف الشمال المغناطيسي", String.format(Locale.US, "%.1f° (مُصحَّح تلقائياً)", declination))
                Button(onClick = { askLocate() }, enabled = !locating, modifier = Modifier.fillMaxWidth()) {
                    Text(if (locating) "جارٍ تحديد موقعك…" else "📍 تحديد موقعي بدقة (GPS)")
                }
            }

            val (sunAz, sunEl) = remember(fix, now) { QiblaMath.sun(fix.lat, fix.lon, now) }
            SectionCard(title = "🌞 التحقق بالشمس (لا يحتاج بوصلة)") {
                if (sunEl > 3) {
                    val d = QiblaMath.diff(sunAz, qibla)
                    Text(String.format(Locale.US, "الشمس الآن في اتجاه %.0f°.", sunAz))
                    Text(when {
                        abs(d) < 2 -> "القبلة في اتجاه الشمس تماماً الآن."
                        d > 0 -> String.format(Locale.US, "قف ووجهك إلى الشمس، ثم استدر يميناً %.0f°.", d)
                        else -> String.format(Locale.US, "قف ووجهك إلى الشمس، ثم استدر يساراً %.0f°.", -d)
                    }, fontWeight = FontWeight.SemiBold)
                    Text("أو: ظلّ عصا قائمة يشير الآن إلى عكس اتجاه الشمس، أي إلى ${String.format(Locale.US, "%.0f°", QiblaMath.norm(sunAz + 180))}.",
                        style = MaterialTheme.typography.bodySmall)
                } else Text("الشمس غير ظاهرة الآن. هذه الطريقة تعمل في النهار.", style = MaterialTheme.typography.bodySmall)
                val next = remember(now) { QiblaMath.nextOverhead(now) }
                val left = Duration.between(now, next)
                Text("☀️ تعامد الشمس على الكعبة: " + next.withZoneSameInstant(java.time.ZoneId.systemDefault()).let {
                    String.format(Locale.US, "%d/%d الساعة %d:%02d", it.dayOfMonth, it.monthValue, it.hour, it.minute) } +
                    (if (left.toDays() > 0) " (بعد ${left.toDays()} يوم)" else ""), style = MaterialTheme.typography.bodySmall)
                Text("في تلك الدقيقة يكون اتجاه الشمس هو اتجاه القبلة بالضبط لكل من يراها، فهو أدق طريقة للتأكد.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
            }
            Text("للدقة: ضع الهاتف مستوياً، وابتعد عن المعادن، وحدّد موقعك بالـGPS مرة واحدة على الأقل.",
                style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
internal fun Dial(heading: Double, qibla: Double, aligned: Boolean) {
    val primary = MaterialTheme.colorScheme.primary
    val onBg = MaterialTheme.colorScheme.onSurface
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(Modifier.size(300.dp)) {
        val c = Offset(size.width / 2, size.height / 2)
        val rad = size.minDimension / 2 - 46f
        rotate(-heading.toFloat(), c) {
            drawCircle(track, rad, c)
            drawCircle(primary, rad, c, style = androidx.compose.ui.graphics.drawscope.Stroke(4f))
            for (i in 0 until 72) {
                val a = Math.toRadians(i * 5.0)
                val len = if (i % 18 == 0) 30f else if (i % 2 == 0) 16f else 8f
                val s = Offset(c.x + (rad - len) * sin(a).toFloat(), c.y - (rad - len) * cos(a).toFloat())
                val e = Offset(c.x + rad * sin(a).toFloat(), c.y - rad * cos(a).toFloat())
                drawLine(onBg.copy(alpha = if (i % 18 == 0) 1f else .5f), s, e, if (i % 18 == 0) 4f else 2f)
            }
            val paint = android.graphics.Paint().apply { textSize = 44f; textAlign = android.graphics.Paint.Align.CENTER; isAntiAlias = true; isFakeBoldText = true }
            listOf(0 to "ش", 90 to "شر", 180 to "ج", 270 to "غ").forEach { (d, t) ->
                val a = Math.toRadians(d.toDouble())
                paint.color = if (d == 0) android.graphics.Color.rgb(220, 38, 38) else android.graphics.Color.GRAY
                drawContext.canvas.nativeCanvas.drawText(t, c.x + (rad - 60) * sin(a).toFloat(), c.y - (rad - 60) * cos(a).toFloat() + 15, paint)
            }
            // qibla line + kaaba
            val q = Math.toRadians(qibla)
            val tip = Offset(c.x + (rad - 40) * sin(q).toFloat(), c.y - (rad - 40) * cos(q).toFloat())
            drawLine(if (aligned) Good else primary, c, tip, 10f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawCircle(if (aligned) Good else primary, 12f, c)
            paint.textSize = 64f
            drawContext.canvas.nativeCanvas.drawText("🕋", tip.x, tip.y + 22, paint)
        }
        // fixed pointer above the dial: where the top of the phone points
        val tri = androidx.compose.ui.graphics.Path().apply { moveTo(c.x, c.y - rad - 4); lineTo(c.x - 22, c.y - rad - 40); lineTo(c.x + 22, c.y - rad - 40); close() }
        drawPath(tri, if (aligned) Good else Bad)
    }
}
