package com.alma.toolbox.solar

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import kotlin.math.*

/** Illustrations drawn in code: no image files, nothing added to the app size. */
private val Sun = Color(0xFFF59E0B)
private val PanelC = Color(0xFF1E3A8A)
private val Ctrl = Color(0xFF0EA5E9)
private val Bat = Color(0xFF16A34A)
private val Inv = Color(0xFF7C3AED)
private val Home = Color(0xFFDC2626)
private val Wire = Color(0xFF64748B)

/** Logical drawing size: the art is drawn at a fixed scale and stretched with the screen density. */
private var W = 0f
private var H = 0f

private fun DrawScope.text(t: String, x: Float, y: Float, color: Color, size: Float = 30f, bold: Boolean = false) {
    val p = Paint().apply { this.color = color.toArgb(); textSize = size; textAlign = Paint.Align.CENTER; isAntiAlias = true; isFakeBoldText = bold }
    drawContext.canvas.nativeCanvas.drawText(t, x, y, p)
}

private fun DrawScope.box(cx: Float, cy: Float, w: Float, h: Float, c: Color, emoji: String, label: String, ink: Color) {
    drawRoundRect(c.copy(alpha = .18f), Offset(cx - w / 2, cy - h / 2), Size(w, h), CornerRadius(18f))
    drawRoundRect(c, Offset(cx - w / 2, cy - h / 2), Size(w, h), CornerRadius(18f), style = Stroke(3f))
    text(emoji, cx, cy + 4, ink, 40f)
    text(label, cx, cy + h / 2 + 34, ink, 26f, true)
}

private fun DrawScope.arrow(a: Offset, b: Offset, c: Color = Wire, w: Float = 5f) {
    drawLine(c, a, b, w, StrokeCap.Round)
    val ang = atan2(b.y - a.y, b.x - a.x)
    val l = 16f
    drawLine(c, b, Offset(b.x - l * cos(ang - 0.5f), b.y - l * sin(ang - 0.5f)), w, StrokeCap.Round)
    drawLine(c, b, Offset(b.x - l * cos(ang + 0.5f), b.y - l * sin(ang + 0.5f)), w, StrokeCap.Round)
}

@Composable
fun SolarArt(key: String) {
    val ink = MaterialTheme.colorScheme.onSurface
    val h = when (key) { "system" -> 230; "daynight" -> 190; "suncurve" -> 190; "series" -> 120; "mppt" -> 170; else -> 200 }
    Canvas(Modifier.fillMaxWidth().height(h.dp)) {
        val k = density / 2.2f
        W = size.width / k; H = size.height / k
        scale(k, k, pivot = Offset.Zero) {
            when (key) {
                "system" -> system(ink)
                "daynight" -> dayNight(ink)
                "water" -> water(ink)
                "series" -> series(ink)
                "mppt" -> mppt(ink)
                "tilt" -> tilt(ink)
                "suncurve" -> sunCurve(ink)
            }
        }
    }
}

// RTL reading: the flow goes from right (sun) to left (home)
private fun DrawScope.system(ink: Color) {
    val w = W; val y1 = H * 0.30f; val y2 = H * 0.74f
    val bw = w * 0.17f; val bh = 70f
    val xs = listOf(w * 0.88f, w * 0.62f, w * 0.36f, w * 0.12f)
    // sun above the panels, with rays towards them
    val sun = Offset(xs[0] + bw / 2 - 6, y1 - bh / 2 - 40)
    drawCircle(Sun, 16f, sun)
    repeat(3) { i -> drawLine(Sun, Offset(sun.x - 14 - i * 12f, sun.y + 12), Offset(sun.x - 24 - i * 12f, sun.y + 26), 3f) }
    box(xs[0], y1, bw, bh, PanelC, "▦", "الألواح", ink)
    box(xs[1], y1, bw, bh, Ctrl, "⚙", "المنظم", ink)
    box(xs[2], y1, bw, bh, Inv, "∿", "الإنفرتر", ink)
    box(xs[3], y1, bw, bh, Home, "🏠", "البيت", ink)
    arrow(Offset(xs[0] - bw / 2, y1), Offset(xs[1] + bw / 2, y1), Sun)
    arrow(Offset(xs[1] - bw / 2, y1), Offset(xs[2] + bw / 2, y1))
    arrow(Offset(xs[2] - bw / 2, y1), Offset(xs[3] + bw / 2, y1), Home)
    // battery hangs from the controller→inverter wire: it charges and gives back (two-way)
    val bx = (xs[1] + xs[2]) / 2
    box(bx, y2, bw, bh, Bat, "🔋", "البطاريات", ink)
    arrow(Offset(bx - 10, y1 + 6), Offset(bx - 10, y2 - bh / 2 - 4), Bat, 4f)
    arrow(Offset(bx + 10, y2 - bh / 2 - 4), Offset(bx + 10, y1 + 6), Bat, 4f)
    text("شحن", bx - 52, (y1 + y2) / 2 + 4, ink, 20f)
    text("تفريغ", bx + 56, (y1 + y2) / 2 + 4, ink, 20f)
    text("DC مستمر", (xs[0] + xs[1]) / 2, y1 - bh / 2 - 10, ink, 20f)
    text("AC 220V", (xs[2] + xs[3]) / 2, y1 - bh / 2 - 10, ink, 20f)
}

/** One icon with a label under it. */
private fun DrawScope.icon(e: String, x: Float, y: Float, ink: Color) = text(e, x, y + 14, ink, 40f)

private fun DrawScope.dayNight(ink: Color) {
    val w = W; val hh = H
    // day half (right)
    drawRoundRect(Sun.copy(alpha = .12f), Offset(w / 2 + 6, 0f), Size(w / 2 - 6, hh), CornerRadius(20f))
    drawRoundRect(Color(0xFF1E293B).copy(alpha = .25f), Offset(0f, 0f), Size(w / 2 - 6, hh), CornerRadius(20f))
    text("☀️ النهار", w * 0.75f, 40f, ink, 30f, true)
    text("🌙 الليل", w * 0.25f, 40f, ink, 30f, true)
    // day: panels → home and panels → battery (arrows drawn, so the direction never flips)
    val px = w * 0.88f; val hx = w * 0.62f; val y = hh * 0.45f; val y2 = hh * 0.75f
    icon("▦", px, y, ink); icon("🏠", hx, y, ink); icon("🔋", hx, y2, ink)
    arrow(Offset(px - 30, y), Offset(hx + 32, y), Sun)
    arrow(Offset(px - 24, y + 18), Offset(hx + 30, y2 - 8), Bat)
    text("شحن", (px + hx) / 2 + 14, y2 + 14, ink, 22f)
    // night: battery → home
    val bx = w * 0.38f; val hx2 = w * 0.12f
    icon("🔋", bx, y, ink); icon("🏠", hx2, y, ink)
    arrow(Offset(bx - 30, y), Offset(hx2 + 32, y), Bat)
    text("البطارية وحدها", w * 0.25f, y2 + 14, ink, 24f)
}

private fun DrawScope.water(ink: Color) {
    val w = W; val hh = H
    // tank on the right: height = volts
    val tx = w * 0.7f; val tw = w * 0.2f; val top = 30f; val bottom = hh - 50f
    drawRect(Ctrl.copy(alpha = .15f), Offset(tx, top), Size(tw, bottom - top))
    drawRect(Ctrl.copy(alpha = .6f), Offset(tx, top + 40), Size(tw, bottom - top - 40))
    drawRect(Wire, Offset(tx, top), Size(tw, bottom - top), style = Stroke(3f))
    arrow(Offset(tx + tw + 20, bottom), Offset(tx + tw + 20, top + 40), Inv, 4f)
    text("الفولت = الارتفاع", tx + tw / 2, hh - 12, ink, 24f, true)
    // pipe: amps = flow
    val py = bottom - 40
    drawRect(Ctrl.copy(alpha = .6f), Offset(w * 0.2f, py - 14), Size(tx - w * 0.2f, 28f))
    repeat(3) { i -> arrow(Offset(tx - 30 - i * 90f, py), Offset(tx - 80 - i * 90f, py), Color.White, 4f) }
    text("الأمبير = كمية الجريان", w * 0.42f, py - 30, ink, 24f, true)
    // wheel: watts = work done
    val c = Offset(w * 0.12f, py)
    drawCircle(Sun, 40f, c, style = Stroke(6f))
    repeat(6) { i -> val a = i * PI / 3; drawLine(Sun, c, Offset(c.x + 40 * cos(a).toFloat(), c.y + 40 * sin(a).toFloat()), 4f) }
    text("الواط = الشغل", c.x, py - 56, ink, 24f, true)
}

private fun DrawScope.battery(cx: Float, cy: Float, label: String, ink: Color) {
    drawRoundRect(Bat.copy(alpha = .2f), Offset(cx - 45, cy - 30), Size(90f, 60f), CornerRadius(10f))
    drawRoundRect(Bat, Offset(cx - 45, cy - 30), Size(90f, 60f), CornerRadius(10f), style = Stroke(3f))
    text("+", cx + 28, cy - 36, Home, 28f, true); text("−", cx - 28, cy - 36, ink, 28f, true)
    text(label, cx, cy + 10, ink, 20f, true)
}

private fun DrawScope.series(ink: Color) {
    val w = W; val y = 70f; val y2 = 150f
    // series (right)
    text("توالي", w * 0.75f, 22f, ink, 28f, true)
    battery(w * 0.62f, y, "12V", ink); battery(w * 0.88f, y, "12V", ink)
    drawLine(Home, Offset(w * 0.62f + 28, y - 30), Offset(w * 0.88f - 28, y - 30), 4f) // + of one to − of the other
    text("= 24V · 200Ah", w * 0.75f, y2 + 20, ink, 26f, true)
    // parallel (left)
    text("توازي", w * 0.25f, 22f, ink, 28f, true)
    battery(w * 0.12f, y, "12V", ink); battery(w * 0.38f, y, "12V", ink)
    drawLine(Home, Offset(w * 0.12f + 28, y - 30), Offset(w * 0.38f + 28, y - 30), 4f)
    drawLine(ink, Offset(w * 0.12f - 28, y + 30), Offset(w * 0.12f - 28, y + 50), 4f)
    drawLine(ink, Offset(w * 0.38f - 28, y + 30), Offset(w * 0.38f - 28, y + 50), 4f)
    drawLine(ink, Offset(w * 0.12f - 28, y + 50), Offset(w * 0.38f - 28, y + 50), 4f)
    text("= 12V · 400Ah", w * 0.25f, y2 + 20, ink, 26f, true)
    drawLine(Wire.copy(alpha = .4f), Offset(w / 2, 10f), Offset(w / 2, H - 10), 2f)
}

private fun DrawScope.mppt(ink: Color) {
    val w = W; val base = H - 40
    val bh = base - 70f
    fun bars(cx: Float, title: String, kept: Float) {
        text(title, cx, 30f, ink, 28f, true)
        val bw = 70f
        drawRect(PanelC.copy(alpha = .25f), Offset(cx - bw - 10, base - bh), Size(bw, bh))
        text("الألواح", cx - bw / 2 - 10, base + 30, ink, 22f)
        drawRect(Bat, Offset(cx + 10, base - bh * kept), Size(bw, bh * kept))
        drawRect(Bat, Offset(cx + 10, base - bh), Size(bw, bh), style = Stroke(2f))
        text("${(kept * 100).roundToInt()}%", cx + 10 + bw / 2, base - bh * kept + 34, Color.White, 24f, true)
        text("للبطارية", cx + 10 + bw / 2, base + 30, ink, 22f)
    }
    bars(w * 0.75f, "MPPT", 0.95f)
    bars(w * 0.25f, "PWM", 0.72f)
}

private fun DrawScope.tilt(ink: Color) {
    val w = W; val g = H - 40
    drawLine(Wire, Offset(20f, g), Offset(w - 20, g), 4f)
    text("← الجنوب", w * 0.1f, g + 30, ink, 24f, true)
    text("الشمال →", w * 0.9f, g + 30, ink, 24f, true)
    // panel tilted 15° facing south (left)
    val pivot = Offset(w * 0.62f, g - 30)
    val len = w * 0.32f
    val a = Math.toRadians(15.0)
    val low = Offset(pivot.x - len * cos(a).toFloat(), g - 30)
    // draw: high edge at the north (right), low edge at the south (left)
    val high = Offset(pivot.x, g - 30 - len * sin(a).toFloat())
    drawLine(PanelC, Offset(low.x, g - 30), high, 14f, StrokeCap.Round)
    drawLine(Wire, high, Offset(high.x, g), 4f)
    drawLine(Wire, Offset(low.x, g - 30), Offset(low.x, g), 4f)
    text("الميل ≈ 15°", (low.x + high.x) / 2, g + 30, ink, 24f, true)
    // sun rays from the south-up
    drawCircle(Sun, 26f, Offset(w * 0.12f, 50f))
    repeat(3) { i -> arrow(Offset(w * 0.18f + i * 30, 70f + i * 10), Offset(low.x + 60 + i * 70, g - 50 - i * 12), Sun, 3f) }
}

private fun DrawScope.sunCurve(ink: Color) {
    val w = W; val base = H - 40; val top = 30f
    val left = 30f; val right = w - 30
    val path = Path()
    for (i in 0..60) {
        val t = i / 60f
        val x = right - (right - left) * t // RTL: morning on the right
        val y = base - (base - top) * sin(PI * t).pow(1.6).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path, Sun, style = Stroke(5f))
    // equivalent block of full-strength hours
    val bw = (right - left) * 0.42f
    drawRect(Sun.copy(alpha = .22f), Offset((left + right) / 2 - bw / 2, top), Size(bw, base - top))
    drawLine(Wire, Offset(left, base), Offset(right, base), 3f)
    text("6 ص", right, base + 30, ink, 22f); text("12 ظ", (left + right) / 2, base + 30, ink, 22f); text("6 م", left, base + 30, ink, 22f)
    text("ساعات الذروة ≈ 5.5", (left + right) / 2, (top + base) / 2 + 20, ink, 26f, true)
}
