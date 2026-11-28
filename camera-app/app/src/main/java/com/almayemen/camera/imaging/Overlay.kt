package com.almayemen.camera.imaging

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import com.almayemen.camera.data.AppSettings
import com.almayemen.camera.data.StampPos
import com.almayemen.camera.data.StampStyle
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

/** طبقة نص قابلة للسحب. المواضع نسبية (0..1) والحجم نسبة من أصغر ضلع في الصورة */
data class TextLayer(
    val id: Long = System.nanoTime(),
    val text: String,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val size: Float = 0.07f,
    val color: Int = Color.WHITE,
    val background: Boolean = false,
    val bold: Boolean = true,
    val shadow: Boolean = true,
    val outline: Boolean = false,
    /** تثبيت المكان: لا يتحرك بالسحب */
    val lockPos: Boolean = false,
    /** تثبيت الحجم: لا يتغير بالقرص أو الشريط */
    val lockSize: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("text", text); put("x", x.toDouble()); put("y", y.toDouble())
        put("size", size.toDouble()); put("color", color); put("bg", background)
        put("bold", bold); put("shadow", shadow); put("outline", outline)
        put("lockPos", lockPos); put("lockSize", lockSize)
    }

    companion object {
        fun fromJson(o: JSONObject) = TextLayer(
            id = o.optLong("id", System.nanoTime()),
            text = o.optString("text", ""),
            x = o.optDouble("x", 0.5).toFloat(),
            y = o.optDouble("y", 0.5).toFloat(),
            size = o.optDouble("size", 0.07).toFloat(),
            color = o.optInt("color", Color.WHITE),
            background = o.optBoolean("bg", false),
            bold = o.optBoolean("bold", true),
            shadow = o.optBoolean("shadow", true),
            outline = o.optBoolean("outline", false),
            lockPos = o.optBoolean("lockPos", false),
            lockSize = o.optBoolean("lockSize", false),
        )
    }
}

object OverlayRenderer {

    private fun paintFor(l: TextLayer, base: Float) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = max(4f, l.size * base)
        color = l.color
        typeface = if (l.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        if (l.shadow && !l.background) setShadowLayer(textSize * 0.12f, 0f, textSize * 0.05f, 0xAA000000.toInt())
    }

    fun layerBounds(w: Float, h: Float, l: TextLayer): RectF {
        val base = min(w, h)
        val p = paintFor(l, base)
        val lines = l.text.split('\n')
        val maxW = lines.maxOf { p.measureText(it) }
        val totalH = p.fontSpacing * lines.size
        val pad = p.textSize * 0.35f
        val cx = l.x * w
        val cy = l.y * h
        return RectF(cx - maxW / 2 - pad, cy - totalH / 2 - pad, cx + maxW / 2 + pad, cy + totalH / 2 + pad)
    }

    fun drawTextLayer(c: Canvas, w: Float, h: Float, l: TextLayer) {
        if (l.text.isBlank()) return
        val base = min(w, h)
        val p = paintFor(l, base)
        val lines = l.text.split('\n')
        val widths = lines.map { p.measureText(it) }
        val lineH = p.fontSpacing
        val totalH = lineH * lines.size
        val cx = l.x * w
        val cy = l.y * h
        if (l.background) {
            val r = layerBounds(w, h, l)
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
            c.drawRoundRect(r, p.textSize * 0.3f, p.textSize * 0.3f, bg)
        }
        var baseline = cy - totalH / 2 - p.fontMetrics.ascent
        lines.forEachIndexed { i, s ->
            val x = cx - widths[i] / 2
            if (l.outline) {
                val stroke = TextPaint(p).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = textSize * 0.09f
                    color = if (isLight(l.color)) Color.BLACK else Color.WHITE
                    clearShadowLayer()
                }
                c.drawText(s, x, baseline, stroke)
            }
            c.drawText(s, x, baseline, p)
            baseline += lineH
        }
    }

    private fun isLight(color: Int): Boolean {
        val r = Color.red(color); val g = Color.green(color); val b = Color.blue(color)
        return (0.299 * r + 0.587 * g + 0.114 * b) > 150
    }

    fun drawStamp(c: Canvas, w: Float, h: Float, lines: List<String>, s: AppSettings) {
        if (lines.isEmpty()) return
        val base = min(w, h)
        val ts = max(6f, base * s.stampSize)
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = ts }
        when (s.stampStyle) {
            StampStyle.CLASSIC -> {
                p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                p.color = s.stampColor
                p.setShadowLayer(ts * 0.35f, 0f, 0f, (s.stampColor and 0x00FFFFFF) or 0xAA000000.toInt())
            }
            StampStyle.MODERN -> {
                p.typeface = Typeface.DEFAULT_BOLD
                p.color = Color.WHITE
            }
            StampStyle.MINIMAL -> {
                p.typeface = Typeface.DEFAULT
                p.color = s.stampColor
                p.setShadowLayer(ts * 0.15f, 0f, ts * 0.06f, 0xCC000000.toInt())
            }
        }
        // السطر الأول (التاريخ) أكبر قليلاً
        val sizes = lines.mapIndexed { i, _ -> if (i == 0) ts else ts * 0.78f }
        val widths = lines.mapIndexed { i, t -> p.textSize = sizes[i]; p.measureText(t) }
        val heights = sizes.map { sz -> p.textSize = sz; p.fontSpacing }
        val blockW = widths.max()
        val blockH = heights.sum()
        val margin = base * 0.035f
        val pad = if (s.stampStyle == StampStyle.MODERN) ts * 0.55f else 0f
        val accent = if (s.stampStyle == StampStyle.MODERN) ts * 0.22f else 0f
        val boxW = blockW + pad * 2 + accent
        val boxH = blockH + pad * 2
        val left = when (s.stampPos) {
            StampPos.BOTTOM_RIGHT, StampPos.TOP_RIGHT -> w - margin - boxW
            StampPos.BOTTOM_LEFT, StampPos.TOP_LEFT -> margin
            StampPos.BOTTOM_CENTER -> (w - boxW) / 2
        }
        val top = when (s.stampPos) {
            StampPos.TOP_LEFT, StampPos.TOP_RIGHT -> margin
            else -> h - margin - boxH
        }
        if (s.stampStyle == StampStyle.MODERN) {
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xA0000000.toInt() }
            c.drawRoundRect(RectF(left, top, left + boxW, top + boxH), ts * 0.4f, ts * 0.4f, bg)
            val ac = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.stampColor }
            val ax = if (s.stampPos == StampPos.BOTTOM_LEFT || s.stampPos == StampPos.TOP_LEFT) left + pad * 0.5f
            else left + boxW - pad * 0.5f - accent
            c.drawRoundRect(RectF(ax, top + pad, ax + accent, top + boxH - pad), accent, accent, ac)
        }
        val innerLeft = if (s.stampStyle == StampStyle.MODERN &&
            (s.stampPos == StampPos.BOTTOM_LEFT || s.stampPos == StampPos.TOP_LEFT)) left + pad + accent else left + pad
        var y = top + pad
        lines.forEachIndexed { i, t ->
            p.textSize = sizes[i]
            val x = when (s.stampPos) {
                StampPos.BOTTOM_RIGHT, StampPos.TOP_RIGHT -> innerLeft + blockW - widths[i]
                StampPos.BOTTOM_LEFT, StampPos.TOP_LEFT -> innerLeft
                StampPos.BOTTOM_CENTER -> innerLeft + (blockW - widths[i]) / 2
            }
            c.drawText(t, x, y - p.fontMetrics.ascent, p)
            y += heights[i]
        }
    }

    fun drawAll(c: Canvas, w: Float, h: Float, texts: List<TextLayer>, stampLines: List<String>, s: AppSettings) {
        texts.forEach { drawTextLayer(c, w, h, it) }
        drawStamp(c, w, h, stampLines, s)
    }
}
