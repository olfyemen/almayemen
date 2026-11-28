package com.alma.toolbox.scanner

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import com.alma.toolbox.core.AppJson
import com.alma.toolbox.transfer.Downloads
import kotlinx.serialization.Serializable
import java.io.File
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

@Serializable
data class ScanDoc(val name: String, val uri: String, val date: String, val pages: Int)

/** Image work for the manual scanner, all with Android's built-in graphics (no extra libraries). */
object Scanner {
    const val MAX_SIDE = 2400
    const val PDF_WIDTH = 1240 // ≈ 150 dpi on A4: sharp to read, small to send

    enum class Filter(val label: String) { ORIGINAL("الأصل"), ENHANCE("محسّن"), GRAY("رمادي"), BW("أبيض وأسود") }

    fun dir(ctx: Context) = File(ctx.cacheDir, "shared/scan").apply { mkdirs() }

    /** Decodes a photo no larger than [MAX_SIDE], turned upright by its EXIF tag. */
    fun load(ctx: Context, uri: Uri): Bitmap? = runCatching {
        val cr = ctx.contentResolver
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
        var sample = 1
        while (max(o.outWidth, o.outHeight) / sample > MAX_SIDE * 1.5) sample *= 2
        val bmp = cr.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }!!
        val rot = runCatching {
            cr.openInputStream(uri)!!.use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) }
        }.getOrDefault(1).let { when (it) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f } }
        val big = max(bmp.width, bmp.height)
        val s = if (big > MAX_SIDE) MAX_SIDE.toFloat() / big else 1f
        if (rot == 0f && s == 1f) bmp
        else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot); postScale(s, s) }, true)
    }.getOrNull()

    fun rotate(b: Bitmap, deg: Float): Bitmap = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg) }, true)

    /** Pure: output size for the four corners (x,y of tl, tr, br, bl) in pixels, capped at [cap]. */
    fun outSize(p: FloatArray, cap: Int = MAX_SIDE): Pair<Int, Int> {
        fun d(i: Int, j: Int) = hypot((p[2 * i] - p[2 * j]).toDouble(), (p[2 * i + 1] - p[2 * j + 1]).toDouble())
        var w = max(d(0, 1), d(3, 2)); var h = max(d(0, 3), d(1, 2))
        val big = max(w, h); if (big > cap) { w *= cap / big; h *= cap / big }
        return w.roundToInt().coerceAtLeast(10) to h.roundToInt().coerceAtLeast(10)
    }

    /** Straightens the page: the four corners (normalised 0..1, order tl, tr, br, bl) become a flat rectangle. */
    fun warp(src: Bitmap, norm: List<PointF>): Bitmap {
        val pts = FloatArray(8) { i -> if (i % 2 == 0) norm[i / 2].x * src.width else norm[i / 2].y * src.height }
        val (w, h) = outSize(pts)
        val m = Matrix()
        m.setPolyToPoly(pts, 0,
            floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat()), 0, 4)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).apply { drawColor(Color.WHITE); drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)) }
        return out
    }

    fun filter(b: Bitmap, f: Filter): Bitmap {
        if (f == Filter.ORIGINAL) return b
        if (f == Filter.BW) {
            val w = b.width; val h = b.height
            val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
            val out = threshold(px, w, h)
            return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
        }
        val cm = ColorMatrix()
        if (f == Filter.GRAY) cm.setSaturation(0f) else cm.setSaturation(1.1f)
        val k = if (f == Filter.GRAY) 1.25f else 1.35f
        val t = if (f == Filter.GRAY) -20f else -25f
        cm.postConcat(ColorMatrix(floatArrayOf(k, 0f, 0f, 0f, t, 0f, k, 0f, 0f, t, 0f, 0f, k, 0f, t, 0f, 0f, 0f, 1f, 0f)))
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(cm) })
        return out
    }

    /**
     * Pure: adaptive black & white (Bradley's method with an integral image).
     * Each pixel is compared with the mean of its neighbourhood, so shadows and uneven light disappear.
     */
    fun threshold(px: IntArray, w: Int, h: Int, t: Double = 0.15): IntArray {
        val lum = IntArray(w * h) { val c = px[it]; ((c shr 16 and 255) * 299 + (c shr 8 and 255) * 587 + (c and 255) * 114) / 1000 }
        val integ = LongArray((w + 1) * (h + 1))
        for (y in 0 until h) {
            var row = 0L
            for (x in 0 until w) { row += lum[y * w + x]; integ[(y + 1) * (w + 1) + x + 1] = integ[y * (w + 1) + x + 1] + row }
        }
        val r = max(4, w / 16)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y1 = max(0, y - r); val y2 = minOf(h - 1, y + r)
            for (x in 0 until w) {
                val x1 = max(0, x - r); val x2 = minOf(w - 1, x + r)
                val count = (x2 - x1 + 1) * (y2 - y1 + 1)
                val sum = integ[(y2 + 1) * (w + 1) + x2 + 1] - integ[y1 * (w + 1) + x2 + 1] - integ[(y2 + 1) * (w + 1) + x1] + integ[y1 * (w + 1) + x1]
                out[y * w + x] = if (lum[y * w + x].toLong() * count <= sum * (1.0 - t)) Color.BLACK else Color.WHITE
            }
        }
        return out
    }

    /** Saves a finished page as JPEG in the cache; the screen keeps only file names, not big bitmaps. */
    fun savePage(ctx: Context, b: Bitmap): File {
        val f = File(dir(ctx), "page_${System.nanoTime()}.jpg")
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return f
    }

    fun clearPages(ctx: Context) = dir(ctx).listFiles()?.forEach { if (it.name.startsWith("page_")) it.delete() }

    /** Builds the PDF from the page files into Downloads/حقيبة الما/المستندات الممسوحة. Returns its uri. */
    fun buildPdf(ctx: Context, pages: List<File>, name: String): String {
        val doc = PdfDocument()
        try {
            pages.forEachIndexed { i, f ->
                val bmp = BitmapFactory.decodeFile(f.path) ?: return@forEachIndexed
                val sc = if (bmp.width > PDF_WIDTH) PDF_WIDTH.toFloat() / bmp.width else 1f
                val small = if (sc < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * sc).toInt(), (bmp.height * sc).toInt(), true) else bmp
                // A4 at 72 points per inch, portrait or landscape like the page
                val land = small.width > small.height
                val pw = if (land) 842 else 595; val ph = if (land) 595 else 842
                val page = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, i + 1).create())
                val fit = minOf(pw.toFloat() / small.width, ph.toFloat() / small.height)
                val dw = small.width * fit; val dh = small.height * fit
                page.canvas.drawBitmap(small, null, RectF((pw - dw) / 2, (ph - dh) / 2, (pw + dw) / 2, (ph + dh) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
                doc.finishPage(page)
                if (small !== bmp) small.recycle(); bmp.recycle()
            }
            val t = Downloads.open(ctx, "المستندات الممسوحة", safeName(name) + ".pdf")
            try { t.out.use { doc.writeTo(it) } } finally { t.done() }
            return t.uri
        } finally { doc.close() }
    }

    /** Copies a PDF made by Google's scanner into the same folder. */
    fun copyPdf(ctx: Context, from: Uri, name: String): String {
        val t = Downloads.open(ctx, "المستندات الممسوحة", safeName(name) + ".pdf")
        try { t.out.use { o -> ctx.contentResolver.openInputStream(from)!!.use { it.copyTo(o) } } } finally { t.done() }
        return t.uri
    }

    fun safeName(n: String) = n.trim().replace(Regex("[\\\\/:*?\"<>|]"), "-").ifEmpty { "مستند" }.take(60)

    // ---- recent documents ----
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("scanner", 0)
    fun recent(ctx: Context): List<ScanDoc> = runCatching {
        AppJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(ScanDoc.serializer()), prefs(ctx).getString("recent", "[]")!!)
    }.getOrDefault(emptyList())
    fun addRecent(ctx: Context, d: ScanDoc) = prefs(ctx).edit().putString("recent",
        AppJson.encodeToString(kotlinx.serialization.builtins.ListSerializer(ScanDoc.serializer()), (listOf(d) + recent(ctx)).take(30))).apply()
    fun removeRecent(ctx: Context, uri: String) = prefs(ctx).edit().putString("recent",
        AppJson.encodeToString(kotlinx.serialization.builtins.ListSerializer(ScanDoc.serializer()), recent(ctx).filter { it.uri != uri })).apply()
}
