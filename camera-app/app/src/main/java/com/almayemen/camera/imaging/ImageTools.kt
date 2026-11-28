package com.almayemen.camera.imaging

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import com.almayemen.camera.data.AppSettings
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

object ImageTools {

    fun decode(ctx: Context, uri: Uri, maxDim: Int = 0): Bitmap {
        val src = ImageDecoder.createSource(ctx.contentResolver, uri)
        return ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = true
            val w = info.size.width
            val h = info.size.height
            val m = max(w, h)
            if (maxDim in 1 until m) {
                val s = maxDim.toFloat() / m
                decoder.setTargetSize(max(1, (w * s).roundToInt()), max(1, (h * s).roundToInt()))
            }
        }.let { if (it.config != Bitmap.Config.ARGB_8888) it.copy(Bitmap.Config.ARGB_8888, true) else it }
    }

    fun scaleToMax(b: Bitmap, maxDim: Int): Bitmap {
        val m = max(b.width, b.height)
        if (maxDim <= 0 || m <= maxDim) return b
        val s = maxDim.toFloat() / m
        return Bitmap.createScaledBitmap(b, max(1, (b.width * s).roundToInt()), max(1, (b.height * s).roundToInt()), true)
    }

    fun rotate(b: Bitmap, deg: Float, flipH: Boolean = false, flipV: Boolean = false): Bitmap {
        if (deg % 360f == 0f && !flipH && !flipV) return b
        val m = Matrix().apply {
            postRotate(deg)
            if (flipH || flipV) postScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f)
        }
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
    }

    /** قص من المنتصف لنسبة عرض/ارتفاع محددة */
    fun cropToAspect(b: Bitmap, ratio: Float): Bitmap {
        val cur = b.width.toFloat() / b.height
        return if (cur > ratio) {
            val nw = (b.height * ratio).roundToInt().coerceIn(1, b.width)
            Bitmap.createBitmap(b, (b.width - nw) / 2, 0, nw, b.height)
        } else {
            val nh = (b.width / ratio).roundToInt().coerceIn(1, b.height)
            Bitmap.createBitmap(b, 0, (b.height - nh) / 2, b.width, nh)
        }
    }

    fun drawVignette(c: Canvas, w: Float, h: Float, strength: Float) {
        if (strength <= 0f) return
        val r = hypot(w, h) / 2f
        val alpha = (strength.coerceIn(0f, 1f) * 220).toInt()
        val shader = RadialGradient(
            w / 2, h / 2, r,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(alpha, 0, 0, 0)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, Paint().apply { this.shader = shader })
    }

    /** يركّب الصورة النهائية: فلتر + تظليل الأطراف + النصوص + الختم */
    fun render(
        base: Bitmap,
        matrix: FloatArray?,
        vignette: Float,
        texts: List<TextLayer>,
        stampLines: List<String>,
        s: AppSettings,
    ): Bitmap {
        val out = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        if (!Filters.isIdentity(matrix)) p.colorFilter = ColorMatrixColorFilter(matrix!!)
        c.drawBitmap(base, 0f, 0f, p)
        val w = base.width.toFloat()
        val h = base.height.toFloat()
        drawVignette(c, w, h, vignette)
        OverlayRenderer.drawAll(c, w, h, texts, stampLines, s)
        return out
    }

    fun applyMatrix(b: Bitmap, m: FloatArray): Bitmap {
        if (Filters.isIdentity(m)) return b
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(m) })
        return out
    }

    private inline fun forEachBand(src: Bitmap, out: Bitmap, crossinline f: (IntArray, Int) -> Unit) {
        val w = src.width
        val h = src.height
        val band = 128
        val row = IntArray(w * band)
        var y0 = 0
        while (y0 < h) {
            val bh = min(band, h - y0)
            src.getPixels(row, 0, w, 0, y0, w, bh)
            f(row, w * bh)
            out.setPixels(row, 0, w, 0, y0, w, bh)
            y0 += bh
        }
    }

    fun applyLut(b: Bitmap, lr: IntArray, lg: IntArray, lb: IntArray): Bitmap {
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        forEachBand(b, out) { px, n ->
            for (i in 0 until n) {
                val p = px[i]
                px[i] = (p and -0x1000000) or (lr[(p shr 16) and 0xFF] shl 16) or
                    (lg[(p shr 8) and 0xFF] shl 8) or lb[p and 0xFF]
            }
        }
        return out
    }

    private fun histograms(b: Bitmap): Array<IntArray> {
        val hist = Array(4) { IntArray(256) }
        val step = max(1, kotlin.math.sqrt(b.width.toDouble() * b.height / 200_000.0).toInt())
        val row = IntArray(b.width)
        var y = 0
        while (y < b.height) {
            b.getPixels(row, 0, b.width, 0, y, b.width, 1)
            var x = 0
            while (x < b.width) {
                val p = row[x]
                val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val bl = p and 0xFF
                hist[0][r]++; hist[1][g]++; hist[2][bl]++
                hist[3][(r * 77 + g * 150 + bl * 29) shr 8]++
                x += step
            }
            y += step
        }
        return hist
    }

    private fun percentile(h: IntArray, p: Double): Int {
        val total = h.sum().toDouble()
        var acc = 0.0
        for (i in 0 until 256) {
            acc += h[i]
            if (acc / total >= p) return i
        }
        return 255
    }

    /** تحسين ذكي تلقائي: توازن أبيض + مستويات + تصحيح الإضاءة المتوسطة */
    fun autoEnhance(b: Bitmap, strength: Float = 1f): Bitmap {
        val hist = histograms(b)
        val loL = percentile(hist[3], 0.005)
        val hiL = percentile(hist[3], 0.995)
        val luts = Array(3) { IntArray(256) }
        // متوسط الإضاءة لتحديد جاما
        var mean = 0.0
        var tot = 0.0
        for (i in 0 until 256) { mean += i * hist[3][i]; tot += hist[3][i] }
        mean = if (tot > 0) mean / tot else 128.0
        val stretchedMean = ((mean - loL) / max(1, hiL - loL)).coerceIn(0.05, 0.95)
        var gamma = ln(0.48) / ln(stretchedMean)
        gamma = 1.0 + (gamma.coerceIn(0.6, 1.5) - 1.0) * 0.6
        for (c in 0..2) {
            val lo = (percentile(hist[c], 0.005) * 0.6 + loL * 0.4)
            val hi = (percentile(hist[c], 0.995) * 0.6 + hiL * 0.4)
            val range = max(1.0, hi - lo)
            for (i in 0 until 256) {
                var v = ((i - lo) / range).coerceIn(0.0, 1.0)
                v = v.pow(gamma)
                val target = v * 255.0
                luts[c][i] = (i + (target - i) * strength).roundToInt().coerceIn(0, 255)
            }
        }
        val leveled = applyLut(b, luts[0], luts[1], luts[2])
        return applyMatrix(leveled, Filters.chain(Filters.saturation(1f + 0.12f * strength)))
    }

    /** HDR ذكي: رفع الظلال وضغط الإضاءات العالية مع حفظ التباين */
    fun smartHdr(b: Bitmap): Bitmap {
        val lut = IntArray(256) { i ->
            val x = i / 255.0
            val shadows = x + 0.55 * x * (1 - x) * (1 - x) * 2.2
            val hl = if (shadows > 0.75) 0.75 + (shadows - 0.75) * 0.75 else shadows
            (hl.coerceIn(0.0, 1.0) * 255).roundToInt()
        }
        val toned = applyLut(b, lut, lut, lut)
        val local = sharpen(toned, 0.6f, radiusScale = 8)
        return applyMatrix(local, Filters.chain(Filters.saturation(1.12f), Filters.contrast(1.04f)))
    }

    /** تعتيم ناعم عبر التصغير المتدرج ثم التكبير */
    fun blur(b: Bitmap, factor: Int = 16): Bitmap {
        val tw = max(4, b.width / factor)
        var cur = b
        while (cur.width / 2 >= tw) {
            cur = Bitmap.createScaledBitmap(cur, max(1, cur.width / 2), max(1, cur.height / 2), true)
        }
        while (cur.width * 2 <= b.width) {
            cur = Bitmap.createScaledBitmap(cur, cur.width * 2, cur.height * 2, true)
        }
        return Bitmap.createScaledBitmap(cur, b.width, b.height, true)
    }

    /** توضيح التفاصيل (Unsharp mask). radiusScale الأكبر = تباين موضعي */
    fun sharpen(b: Bitmap, amount: Float, radiusScale: Int = 2): Bitmap {
        val blurred = if (radiusScale <= 2) {
            val small = Bitmap.createScaledBitmap(b, max(1, b.width / 2), max(1, b.height / 2), true)
            Bitmap.createScaledBitmap(small, b.width, b.height, true)
        } else blur(b, radiusScale)
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        val w = b.width
        val band = 128
        val o = IntArray(w * band)
        val q = IntArray(w * band)
        var y0 = 0
        while (y0 < b.height) {
            val bh = min(band, b.height - y0)
            b.getPixels(o, 0, w, 0, y0, w, bh)
            blurred.getPixels(q, 0, w, 0, y0, w, bh)
            for (i in 0 until w * bh) {
                val p = o[i]; val s = q[i]
                val r = ((p shr 16) and 0xFF); val g = ((p shr 8) and 0xFF); val bl = (p and 0xFF)
                val nr = (r + amount * (r - ((s shr 16) and 0xFF))).roundToInt().coerceIn(0, 255)
                val ng = (g + amount * (g - ((s shr 8) and 0xFF))).roundToInt().coerceIn(0, 255)
                val nb = (bl + amount * (bl - (s and 0xFF))).roundToInt().coerceIn(0, 255)
                o[i] = (p and -0x1000000) or (nr shl 16) or (ng shl 8) or nb
            }
            out.setPixels(o, 0, w, 0, y0, w, bh)
            y0 += bh
        }
        return out
    }

    /** مدرج الإضاءة (64 خانة) لعرضه في الوضع الاحترافي */
    fun lumaHistogram(b: Bitmap): IntArray {
        val bins = IntArray(64)
        val step = max(1, kotlin.math.sqrt(b.width.toDouble() * b.height / 20_000.0).toInt())
        val row = IntArray(b.width)
        var y = 0
        while (y < b.height) {
            b.getPixels(row, 0, b.width, 0, y, b.width, 1)
            var x = 0
            while (x < b.width) {
                val p = row[x]
                val l = (((p shr 16) and 0xFF) * 77 + ((p shr 8) and 0xFF) * 150 + (p and 0xFF) * 29) shr 8
                bins[l shr 2]++
                x += step
            }
            y += step
        }
        return bins
    }

    fun flattenOn(b: Bitmap, color: Int): Bitmap {
        if (!b.hasAlpha()) return b
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(color)
        c.drawBitmap(b, 0f, 0f, null)
        return out
    }
}
