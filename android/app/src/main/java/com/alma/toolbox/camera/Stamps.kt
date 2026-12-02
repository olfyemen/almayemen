package com.alma.toolbox.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.alma.toolbox.core.AppJson
import com.alma.toolbox.tools.Hijri
import kotlinx.serialization.Serializable
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Something written or placed on the photo. Positions and sizes are fractions of the photo, so they fit any size. */
@Serializable
data class Stamp(
    val id: Long,
    /** text | date | time | datetime | hijri | day | location | logo */
    val kind: String,
    val text: String = "",
    val x: Float = 0.5f,
    val y: Float = 0.9f,
    /** text height (or logo width) as a fraction of the photo width */
    val size: Float = 0.045f,
    val color: Int = Color.WHITE,
    val bg: Boolean = true,
    val opacity: Float = 1f,
    val bold: Boolean = true,
    val logo: String = "",
)

@Serializable
data class CamTemplate(val name: String, val stamps: List<Stamp>, val look: String = "none", val adjust: Adjust = Adjust())

@Serializable
data class CamSettings(
    val look: String = "none",
    val adjust: Adjust = Adjust(),
    val stamps: List<Stamp> = emptyList(),
    val templates: List<CamTemplate> = emptyList(),
    val grid: Boolean = false,
    /** "4:3" | "16:9" | "1:1" */
    val aspect: String = "4:3",
    val timer: Int = 0,
    val auto: Boolean = true,
    val flash: String = "off",
)

val stampKinds = listOf("text" to "✏️ نص", "date" to "📅 التاريخ", "time" to "🕒 الوقت", "datetime" to "📅🕒 التاريخ والوقت",
    "hijri" to "🌙 التاريخ الهجري", "day" to "📆 اليوم", "location" to "📍 الموقع", "logo" to "🖼 شعار أو صورة")
val stampColors = listOf(Color.WHITE, Color.BLACK, 0xFFFFD60A.toInt(), 0xFFFF3B30.toInt(), 0xFF34C759.toInt(), 0xFF0A84FF.toInt(), 0xFFFF9500.toInt(), 0xFFAF52DE.toInt())

/** What the dynamic stamps show at the moment of the photo. */
data class StampValues(val now: LocalDateTime, val hijri: String, val location: String) {
    fun of(s: Stamp): String = when (s.kind) {
        "date" -> now.format(DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.US))
        "time" -> now.format(DateTimeFormatter.ofPattern("hh:mm a", Locale.US)).replace("AM", "ص").replace("PM", "م")
        "datetime" -> now.format(DateTimeFormatter.ofPattern("yyyy/MM/dd  hh:mm a", Locale.US)).replace("AM", "ص").replace("PM", "م")
        "hijri" -> hijri
        "day" -> listOf("الإثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت", "الأحد")[now.dayOfWeek.value - 1] +
            "  " + now.format(DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.US))
        "location" -> location.ifEmpty { "📍 الموقع غير متوفر" }
        else -> s.text
    }.let { if (s.kind != "text" && s.text.isNotBlank()) s.text + "  " + it else it }

    companion object {
        fun now(ctx: Context, location: String) = LocalDateTime.now().let { t ->
            StampValues(t, Hijri.fromGregorian(t.toLocalDate(), Hijri.adjust(ctx)).toString(), location)
        }
    }
}

object Stamps {
    private val logoCache = HashMap<String, Bitmap?>()
    fun logo(path: String): Bitmap? = logoCache.getOrPut(path) { BitmapFactory.decodeFile(path) }

    /** Draws every stamp on [c] (a photo or the preview area of size w×h). Returns each stamp's bounds for touch. */
    fun draw(c: Canvas, w: Float, h: Float, stamps: List<Stamp>, v: StampValues): Map<Long, RectF> {
        val out = HashMap<Long, RectF>()
        stamps.forEach { s ->
            val cx = s.x * w; val cy = s.y * h
            val alpha = (s.opacity.coerceIn(0.1f, 1f) * 255).toInt()
            if (s.kind == "logo") {
                val b = logo(s.logo) ?: return@forEach
                val lw = s.size * 5 * w; val lh = lw * b.height / b.width
                val r = RectF(cx - lw / 2, cy - lh / 2, cx + lw / 2, cy + lh / 2)
                c.drawBitmap(b, null, r, Paint(Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha })
                out[s.id] = r
                return@forEach
            }
            val text = v.of(s)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = s.color; this.alpha = alpha; textSize = s.size * w; textAlign = Paint.Align.CENTER
                isFakeBoldText = s.bold
                if (!s.bg) setShadowLayer(textSize * 0.12f, 0f, textSize * 0.05f, Color.argb(alpha * 2 / 3, 0, 0, 0))
            }
            val lines = text.split('\n')
            val lineH = p.textSize * 1.25f
            val tw = lines.maxOf { p.measureText(it) }
            val th = lineH * lines.size
            val pad = p.textSize * 0.35f
            val r = RectF(cx - tw / 2 - pad, cy - th / 2 - pad, cx + tw / 2 + pad, cy + th / 2 + pad)
            if (s.bg) {
                val bgc = if (Color.luminance(s.color) > 0.5f) Color.BLACK else Color.WHITE
                c.drawRoundRect(r, pad, pad, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgc; this.alpha = (alpha * 0.45f).toInt() })
            }
            lines.forEachIndexed { i, l -> c.drawText(l, cx, cy - th / 2 + lineH * i + p.textSize, p) }
            out[s.id] = r
        }
        return out
    }

    /** Radial darkening of the corners, strength 0..1. */
    fun vignette(c: Canvas, w: Float, h: Float, strength: Float) {
        if (strength <= 0.01f) return
        val r = sqrt(w * w + h * h) / 2
        val g = RadialGradient(w / 2, h / 2, r, intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb((strength.coerceAtMost(1f) * 200).toInt(), 0, 0, 0)),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, Paint().apply { shader = g })
    }

    /** Applies look + sliders + auto enhance + vignette + stamps. Returns a new bitmap; [src] may be recycled by the caller. */
    fun process(src: Bitmap, s: CamSettings, v: StampValues): Bitmap {
        val look = Looks.byId(s.look)
        var m = Looks.matrix(look, s.adjust)
        if (s.auto) {
            val (k, off) = Looks.autoLevels(histogram(src))
            if (k != 1f) m = Looks.concat(Looks.scale(k, k, k, off), m)
        }
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawBitmap(src, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(ColorMatrix(m)) })
        vignette(c, out.width.toFloat(), out.height.toFloat(), look.vignette + s.adjust.vignette)
        draw(c, out.width.toFloat(), out.height.toFloat(), s.stamps, v)
        return out
    }

    /** Luminance histogram on a thumbnail (fast). */
    fun histogram(b: Bitmap): IntArray {
        val sc = min(1f, 256f / max(b.width, b.height))
        val t = Bitmap.createScaledBitmap(b, max(1, (b.width * sc).toInt()), max(1, (b.height * sc).toInt()), true)
        val px = IntArray(t.width * t.height); t.getPixels(px, 0, t.width, 0, 0, t.width, t.height)
        if (t !== b) t.recycle()
        val h = IntArray(256)
        px.forEach { p -> h[((p shr 16 and 255) * 299 + (p shr 8 and 255) * 587 + (p and 255) * 114) / 1000]++ }
        return h
    }

    /** Saves to Pictures/حقيبة الما in the gallery. Returns the uri. */
    fun saveToGallery(ctx: Context, b: Bitmap): Uri {
        val name = "ALMA_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)) + ".jpg"
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/حقيبة الما"); put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: error("تعذر الحفظ")
            ctx.contentResolver.openOutputStream(uri)!!.use { b.compress(Bitmap.CompressFormat.JPEG, 94, it) }
            ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            return uri
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "حقيبة الما").apply { mkdirs() }
        val f = File(dir, name)
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 94, it) }
        android.media.MediaScannerConnection.scanFile(ctx, arrayOf(f.path), arrayOf("image/jpeg"), null)
        return Uri.fromFile(f)
    }

    /** Copies a chosen logo into the app (max 800 px), so it keeps working if the original is deleted. */
    fun importLogo(ctx: Context, uri: Uri): String? = runCatching {
        val b = ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) }!!
        val sc = min(1f, 800f / max(b.width, b.height))
        val s = if (sc < 1f) Bitmap.createScaledBitmap(b, (b.width * sc).toInt(), (b.height * sc).toInt(), true) else b
        val f = File(File(ctx.filesDir, "camera").apply { mkdirs() }, "logo_${System.currentTimeMillis()}.png")
        f.outputStream().use { s.compress(Bitmap.CompressFormat.PNG, 100, it) }
        f.path
    }.getOrNull()

    // ---- settings ----
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("camera", 0)
    fun load(ctx: Context): CamSettings = runCatching { AppJson.decodeFromString(CamSettings.serializer(), prefs(ctx).getString("data", null)!!) }.getOrDefault(CamSettings())
    fun save(ctx: Context, s: CamSettings) = prefs(ctx).edit().putString("data", AppJson.encodeToString(CamSettings.serializer(), s)).apply()
}
