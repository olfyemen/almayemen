package com.almayemen.camera.imaging

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.location.Location
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.exifinterface.media.ExifInterface
import androidx.heifwriter.HeifWriter
import com.almayemen.camera.data.ImageOutput
import com.almayemen.camera.data.ImgFormat
import com.almayemen.camera.data.LocationInfo
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

object MediaSaver {
    const val ALBUM = "AlmaCamera"

    class Encoded(val file: File, val format: ImgFormat)

    fun fileName(prefix: String = "ALMA"): String =
        prefix + "_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())

    private fun cacheFile(ctx: Context, ext: String): File {
        val dir = File(ctx.cacheDir, "out").apply { mkdirs() }
        return File(dir, "${System.nanoTime()}.$ext")
    }

    fun tempVideoFile(ctx: Context): File = cacheFile(ctx, "mp4")

    private fun writeHeic(b: Bitmap, q: Int, f: File) {
        val w = b.width - b.width % 2
        val h = b.height - b.height % 2
        val src = if (w != b.width || h != b.height) Bitmap.createBitmap(b, 0, 0, w, h) else b
        val writer = HeifWriter.Builder(f.absolutePath, w, h, HeifWriter.INPUT_MODE_BITMAP)
            .setQuality(q.coerceIn(1, 100))
            .setMaxImages(1)
            .build()
        writer.start()
        writer.addBitmap(src)
        writer.stop(15_000)
        writer.close()
    }

    private fun encodeBytes(ctx: Context, b: Bitmap, fmt: ImgFormat, q: Int): ByteArray {
        if (fmt == ImgFormat.HEIC) {
            val f = cacheFile(ctx, "heic")
            try {
                writeHeic(b, q, f)
                return f.readBytes()
            } finally {
                f.delete()
            }
        }
        val bos = ByteArrayOutputStream()
        val cf = when (fmt) {
            ImgFormat.JPEG -> Bitmap.CompressFormat.JPEG
            ImgFormat.PNG -> Bitmap.CompressFormat.PNG
            else -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY
            else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        }
        b.compress(cf, q.coerceIn(1, 100), bos)
        return bos.toByteArray()
    }

    /**
     * ترميز الصورة حسب الإعدادات. عند تحديد حجم مستهدف يبحث عن أعلى جودة
     * تحقق الحجم، ثم يصغّر الأبعاد تدريجياً إن لزم.
     */
    fun encode(ctx: Context, src: Bitmap, out: ImageOutput): Encoded {
        var fmt = out.format
        var b = ImageTools.scaleToMax(src, out.maxDim)
        if (b.hasAlpha() && (fmt == ImgFormat.JPEG || fmt == ImgFormat.HEIC)) b = ImageTools.flattenOn(b, Color.WHITE)

        fun tryEncode(img: Bitmap, q: Int): ByteArray = try {
            encodeBytes(ctx, img, fmt, q)
        } catch (e: Exception) {
            if (fmt == ImgFormat.HEIC) {
                fmt = ImgFormat.JPEG // الجهاز لا يدعم HEIC
                encodeBytes(ctx, img, fmt, q)
            } else throw e
        }

        var bytes: ByteArray
        if (out.targetKb > 0 && fmt != ImgFormat.PNG) {
            val target = out.targetKb * 1024
            var best: ByteArray? = null
            var cur = b
            var attempt = 0
            while (best == null && attempt < 8) {
                // نحافظ على جودة عالية أولاً ونصغّر الأبعاد قليلاً قبل خفض الجودة
                var lo = if (attempt < 6) 62 else 10
                var hi = out.quality.coerceAtLeast(10)
                var iter = 0
                while (lo <= hi && iter < 7) {
                    val mid = (lo + hi) / 2
                    val enc = tryEncode(cur, mid)
                    if (enc.size <= target) { best = enc; lo = mid + 1 } else hi = mid - 1
                    iter++
                }
                if (best == null) {
                    cur = Bitmap.createScaledBitmap(cur, (cur.width * 0.87f).roundToInt().coerceAtLeast(16),
                        (cur.height * 0.87f).roundToInt().coerceAtLeast(16), true)
                }
                attempt++
            }
            bytes = best ?: tryEncode(cur, 8)
        } else {
            bytes = tryEncode(b, out.quality)
        }
        val f = cacheFile(ctx, fmt.ext)
        f.writeBytes(bytes)
        return Encoded(f, fmt)
    }

    private val exifTags = listOf(
        ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_F_NUMBER,
        ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_FLASH,
        ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
    )

    fun readExif(ctx: Context, uri: Uri): ExifInterface? = try {
        ctx.contentResolver.openInputStream(uri)?.use { ExifInterface(it) }
    } catch (_: Exception) {
        null
    }

    /** كتابة بيانات الصورة (التاريخ/الموقع) - مدعوم لـ JPEG و WebP و PNG */
    fun writeExif(enc: Encoded, timeMs: Long, loc: LocationInfo?, copyFrom: ExifInterface? = null) {
        if (enc.format == ImgFormat.HEIC) return
        try {
            val ex = ExifInterface(enc.file.absolutePath)
            if (copyFrom != null) {
                for (t in exifTags) copyFrom.getAttribute(t)?.let { ex.setAttribute(t, it) }
            } else {
                val dt = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(timeMs))
                ex.setAttribute(ExifInterface.TAG_DATETIME, dt)
                ex.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, dt)
                ex.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
                ex.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
                if (loc != null) {
                    ex.setGpsInfo(Location("alma").apply { latitude = loc.lat; longitude = loc.lon; time = timeMs })
                }
            }
            ex.setAttribute(ExifInterface.TAG_SOFTWARE, "Alma Camera")
            ex.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            ex.saveAttributes()
        } catch (_: Exception) {
        }
    }

    fun publishImage(ctx: Context, enc: Encoded, name: String, timeMs: Long = System.currentTimeMillis()): Uri? {
        val cv = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name.${enc.format.ext}")
            put(MediaStore.Images.Media.MIME_TYPE, enc.format.mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + ALBUM)
            put(MediaStore.Images.Media.DATE_TAKEN, timeMs)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        return publish(ctx, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv, enc.file)
    }

    fun publishVideo(ctx: Context, file: File, name: String, timeMs: Long = System.currentTimeMillis()): Uri? {
        val cv = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "$name.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + ALBUM)
            put(MediaStore.Video.Media.DATE_TAKEN, timeMs)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        return publish(ctx, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv, file)
    }

    private fun publish(ctx: Context, collection: Uri, cv: ContentValues, file: File): Uri? {
        val r = ctx.contentResolver
        val uri = r.insert(collection, cv) ?: return null
        return try {
            r.openOutputStream(uri)?.use { os -> file.inputStream().use { it.copyTo(os) } }
            r.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            file.delete()
            uri
        } catch (e: Exception) {
            r.delete(uri, null, null)
            null
        }
    }

    fun sizeOf(ctx: Context, uri: Uri): Long = try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        } ?: -1L
    } catch (_: Exception) {
        -1L
    }

    fun nameOf(ctx: Context, uri: Uri): String? = try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }

    fun human(bytes: Long): String = when {
        bytes < 0 -> "؟"
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    }
}
