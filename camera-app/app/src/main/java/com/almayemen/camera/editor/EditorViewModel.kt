package com.almayemen.camera.editor

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.almayemen.camera.data.ImageOutput
import com.almayemen.camera.data.ImgFormat
import com.almayemen.camera.data.SettingsRepo
import com.almayemen.camera.data.StampBuilder
import com.almayemen.camera.imaging.Adjustments
import com.almayemen.camera.imaging.AiTools
import com.almayemen.camera.imaging.Filters
import com.almayemen.camera.imaging.ImageTools
import com.almayemen.camera.imaging.MediaSaver
import com.almayemen.camera.imaging.TextLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()

    var source: Uri? = null; private set
    var base by mutableStateOf<Bitmap?>(null); private set
    private val undo = ArrayDeque<Bitmap>()
    var canUndo by mutableStateOf(false); private set

    var filterId by mutableStateOf("none")
    var intensity by mutableFloatStateOf(1f)
    var adj by mutableStateOf(Adjustments())
    var texts by mutableStateOf<List<TextLayer>>(emptyList())
    var stamp by mutableStateOf(false)
    var busy by mutableStateOf<String?>(null); private set
    var originalSize by mutableStateOf(-1L); private set
    var savedInfo by mutableStateOf<String?>(null)
    var lastSaved by mutableStateOf<Uri?>(null)

    fun applyPreset(p: com.almayemen.camera.data.UserPreset) {
        filterId = p.filterId; intensity = p.intensity; adj = p.adj
    }

    fun currentPreset(name: String) = com.almayemen.camera.data.UserPreset(
        name = name, filterId = filterId, intensity = intensity, adj = adj
    )
    var showOriginal by mutableStateOf(false)
    var photoTime: Long = System.currentTimeMillis(); private set
    private var exif: ExifInterface? = null

    val matrix: FloatArray get() = Filters.combined(Filters.byId(filterId), intensity, adj)

    fun load(uri: Uri) {
        if (source == uri) return
        source = uri
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val b = ImageTools.decode(ctx, uri, 4096)
                val ex = MediaSaver.readExif(ctx, uri)
                val t = ex?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let {
                    try { SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(it)?.time } catch (_: Exception) { null }
                }
                val size = MediaSaver.sizeOf(ctx, uri)
                withContext(Dispatchers.Main) {
                    base = b; exif = ex; photoTime = t ?: System.currentTimeMillis(); originalSize = size
                }
            } catch (e: Exception) {
                Log.e("AlmaEdit", "load", e)
                toast("تعذر فتح الصورة")
            }
        }
    }

    private fun push(b: Bitmap) {
        base?.let { undo.addLast(it) }
        while (undo.size > 6) undo.removeFirst()
        base = b
        canUndo = undo.isNotEmpty()
    }

    fun undo() {
        val prev = undo.removeLastOrNull() ?: return
        base = prev
        canUndo = undo.isNotEmpty()
    }

    private fun op(label: String, f: suspend (Bitmap) -> Bitmap) {
        val b = base ?: return
        if (busy != null) return
        busy = label
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val r = f(b)
                withContext(Dispatchers.Main) { push(r) }
            } catch (e: Throwable) {
                Log.e("AlmaEdit", label, e)
                toast("تعذرت العملية: ${e.message ?: ""}")
            } finally {
                withContext(Dispatchers.Main) { busy = null }
            }
        }
    }

    fun autoEnhance() = op("تحسين ذكي…") { ImageTools.autoEnhance(it) }
    fun smartHdr() = op("HDR ذكي…") { ImageTools.smartHdr(it) }
    fun sharpen() = op("توضيح التفاصيل…") { ImageTools.sharpen(it, 0.8f) }
    fun portrait() = op("عزل الشخص وتمويه الخلفية…") { AiTools.portraitBlur(it) }
    fun colorSplash() = op("لون على الشخص فقط…") { AiTools.colorSplash(it) }
    fun removeBg(white: Boolean) = op("إزالة الخلفية…") { AiTools.removeBackground(it, if (white) Color.WHITE else null) }
    fun rotate(deg: Float) = op("تدوير…") { ImageTools.rotate(it, deg) }
    fun flip() = op("قلب…") { ImageTools.rotate(it, 0f, flipH = true) }
    fun crop(ratio: Float) = op("قص…") { ImageTools.cropToAspect(it, ratio) }

    fun smartFilter() {
        val b = base ?: return
        if (busy != null) return
        busy = "تحليل المشهد…"
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val sug = AiTools.suggest(AiTools.sceneLabels(b))
                val enhanced = ImageTools.autoEnhance(b, 0.7f)
                withContext(Dispatchers.Main) {
                    push(enhanced)
                    if (sug != null) {
                        filterId = sug.filterId
                        intensity = 0.8f
                        toast("المشهد: ${sug.sceneAr} ← فلتر ${Filters.byId(sug.filterId).name}")
                    } else toast("تم التحسين التلقائي")
                }
            } catch (e: Throwable) {
                toast("تعذر التحليل")
            } finally {
                withContext(Dispatchers.Main) { busy = null }
            }
        }
    }

    fun stampLines(): List<String> = if (stamp) StampBuilder.lines(SettingsRepo.current, photoTime, null) else emptyList()

    fun save(out: ImageOutput, onDone: (Uri?) -> Unit) {
        val b = base ?: return
        if (busy != null) return
        busy = "جارٍ الحفظ…"
        val m = matrix
        val vig = adj.vignette
        val t = texts
        val lines = stampLines()
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val s = SettingsRepo.current
                val rendered = ImageTools.render(b, m, vig, t, lines, s)
                val enc = MediaSaver.encode(ctx, rendered, out)
                MediaSaver.writeExif(enc, photoTime, null, if (out.keepMeta) exif else null)
                val size = enc.file.length()
                val uri = MediaSaver.publishImage(ctx, enc, MediaSaver.fileName("EDIT"))
                withContext(Dispatchers.Main) {
                    savedInfo = "تم الحفظ (${enc.format.label}) — ${MediaSaver.human(size)}" +
                        if (originalSize > 0) " بدلاً من ${MediaSaver.human(originalSize)}" else ""
                    lastSaved = uri
                    onDone(uri)
                }
            } catch (e: Throwable) {
                Log.e("AlmaEdit", "save", e)
                toast("تعذر الحفظ: ${e.message}")
            } finally {
                withContext(Dispatchers.Main) { busy = null }
            }
        }
    }

    val hasAlpha: Boolean get() = base?.hasAlpha() == true

    fun defaultOutput(): ImageOutput {
        val s = SettingsRepo.current
        return ImageOutput(if (hasAlpha) ImgFormat.PNG else s.photoFormat, s.photoQuality, s.photoMaxDim, s.photoTargetKb, true)
    }

    private fun toast(msg: String) = android.os.Handler(android.os.Looper.getMainLooper()).post {
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
    }
}
