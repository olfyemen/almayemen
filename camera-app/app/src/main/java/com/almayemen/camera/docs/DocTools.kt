package com.almayemen.camera.docs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.almayemen.camera.imaging.Filters
import com.almayemen.camera.imaging.ImageTools
import com.almayemen.camera.imaging.MediaSaver
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import kotlin.math.max

/** التعرف على النصوص (OCR) بالعربية والإنجليزية - يعمل بدون إنترنت */
object OcrEngine {
    private val lock = Any()

    /** ينسخ ملفات اللغات من داخل التطبيق إلى مجلد الملفات (مرة واحدة) */
    private fun prepare(ctx: Context): File? {
        val base = File(ctx.filesDir, "ocr")
        val dir = File(base, "tessdata").apply { mkdirs() }
        val assets = try { ctx.assets.list("tessdata")?.toList() ?: emptyList() } catch (_: Exception) { emptyList() }
        if (assets.isEmpty()) return null
        for (name in assets) {
            val f = File(dir, name)
            if (!f.exists() || f.length() == 0L) {
                ctx.assets.open("tessdata/$name").use { i -> f.outputStream().use { i.copyTo(it) } }
            }
        }
        return base
    }

    fun available(ctx: Context): Boolean = try {
        (ctx.assets.list("tessdata")?.isNotEmpty()) == true
    } catch (_: Exception) {
        false
    }

    /** تجهيز الصورة: تدرج رمادي + تباين + حجم مناسب */
    private fun preprocess(b: Bitmap): Bitmap {
        val m = max(b.width, b.height)
        val scaled = when {
            m > 3000 -> ImageTools.scaleToMax(b, 3000)
            m < 1200 -> Bitmap.createScaledBitmap(b, b.width * 2, b.height * 2, true)
            else -> b
        }
        val flat = ImageTools.flattenOn(scaled, android.graphics.Color.WHITE)
        return ImageTools.applyMatrix(flat, Filters.chain(Filters.saturation(0f), Filters.contrast(1.3f)))
    }

    fun recognize(ctx: Context, bitmaps: List<Bitmap>, lang: String, onPage: (Int) -> Unit = {}): String = synchronized(lock) {
        val base = prepare(ctx) ?: throw IllegalStateException("ملفات اللغات غير موجودة")
        val api = TessBaseAPI()
        try {
            if (!api.init(base.absolutePath, lang)) throw IllegalStateException("تعذر تهيئة محرك النصوص")
            api.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            val sb = StringBuilder()
            bitmaps.forEachIndexed { i, b ->
                onPage(i)
                api.setImage(preprocess(b))
                val t: String = api.getUTF8Text() ?: ""
                if (bitmaps.size > 1) sb.append("— صفحة ${i + 1} —\n")
                sb.append(t.trim()).append("\n\n")
                api.clear()
            }
            sb.toString().trim()
        } finally {
            try { api.recycle() } catch (e: Exception) { Log.w("AlmaOcr", "recycle", e) }
        }
    }
}

object ShareTools {
    fun shareUris(ctx: Context, uris: List<Uri>, mime: String, title: String = "مشاركة") {
        if (uris.isEmpty()) return
        val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uris[0])
        } else Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = mime
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = ClipData.newRawUri("", uris[0]).also { c -> uris.drop(1).forEach { c.addItem(ClipData.Item(it)) } }
        ctx.startActivity(Intent.createChooser(i, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun shareText(ctx: Context, text: String) {
        val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
        ctx.startActivity(Intent.createChooser(i, "مشاركة النص").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun copy(ctx: Context, text: String) {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText("text", text))
    }

    /** حفظ ملف عام (PDF/نص) في مجلد التنزيلات */
    fun saveDownload(ctx: Context, name: String, mime: String, write: (java.io.OutputStream) -> Unit): Uri? {
        val cv = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + MediaSaver.ALBUM)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val r = ctx.contentResolver
        val uri = r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: return null
        return try {
            r.openOutputStream(uri)?.use(write)
            r.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            r.delete(uri, null, null)
            null
        }
    }

    fun copyToDownloads(ctx: Context, src: Uri, name: String, mime: String): Uri? =
        saveDownload(ctx, name, mime) { os -> ctx.contentResolver.openInputStream(src)?.use { it.copyTo(os) } }
}
