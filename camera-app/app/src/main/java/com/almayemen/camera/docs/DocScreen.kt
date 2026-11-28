package com.almayemen.camera.docs

import android.app.Activity
import android.app.Application
import android.graphics.Bitmap
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.almayemen.camera.data.ImageOutput
import com.almayemen.camera.data.ImgFormat
import com.almayemen.camera.data.SettingsRepo
import com.almayemen.camera.imaging.ImageTools
import com.almayemen.camera.imaging.MediaSaver
import com.almayemen.camera.ui.Accent
import com.almayemen.camera.ui.Chip
import com.almayemen.camera.ui.ChipRow
import com.almayemen.camera.ui.SectionTitle
import com.google.mlkit.vision.documentscanner.GmsDocumentScanner
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class DocViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()

    var pages by mutableStateOf<List<Uri>>(emptyList()); private set
    var thumbs by mutableStateOf<List<Bitmap>>(emptyList()); private set
    var scannerPdf: Uri? = null; private set
    var busy by mutableStateOf<String?>(null); private set
    var text by mutableStateOf("")
    var savedPdf by mutableStateOf<Uri?>(null); private set
    var savedImages by mutableStateOf<List<Uri>>(emptyList()); private set

    val scanner: GmsDocumentScanner by lazy {
        GmsDocumentScanning.getClient(
            GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(true)
                .setPageLimit(60)
                .setResultFormats(
                    GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                    GmsDocumentScannerOptions.RESULT_FORMAT_PDF
                )
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build()
        )
    }

    fun onScanResult(res: GmsDocumentScanningResult?) {
        res ?: return
        val imgs = res.pages?.map { it.imageUri } ?: emptyList()
        setPages(imgs, res.pdf?.uri)
    }

    fun addImages(uris: List<Uri>) = setPages(pages + uris, null)

    private fun setPages(list: List<Uri>, pdf: Uri?) {
        pages = list
        scannerPdf = pdf
        savedPdf = null
        savedImages = emptyList()
        viewModelScope.launch(Dispatchers.IO) {
            val t = list.mapNotNull { u -> try { ImageTools.decode(ctx, u, 360) } catch (_: Exception) { null } }
            withContext(Dispatchers.Main) { thumbs = t }
        }
    }

    fun removePage(i: Int) {
        if (i !in pages.indices) return
        setPages(pages.filterIndexed { idx, _ -> idx != i }, null)
    }

    fun clear() {
        setPages(emptyList(), null)
        text = ""
    }

    private fun run(label: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = label
        viewModelScope.launch {
            try {
                block()
            } catch (e: Throwable) {
                Log.e("AlmaDoc", label, e)
                toast("تعذرت العملية: ${e.message ?: ""}")
            } finally {
                busy = null
            }
        }
    }

    /** يجهز ملف PDF (من الماسح مباشرة أو يبنيه من الصور) ويحفظه في التنزيلات */
    fun ensurePdf(after: (Uri) -> Unit = {}) {
        savedPdf?.let { after(it); return }
        if (pages.isEmpty()) return
        run("إنشاء ملف PDF…") {
            val name = MediaSaver.fileName("SCAN") + ".pdf"
            val uri = withContext(Dispatchers.IO) {
                val pdf = scannerPdf
                if (pdf != null) ShareTools.copyToDownloads(ctx, pdf, name, "application/pdf")
                else ShareTools.saveDownload(ctx, name, "application/pdf") { os -> buildPdf(os) }
            }
            if (uri != null) {
                savedPdf = uri
                toast("تم حفظ PDF في Download/AlmaCamera")
                after(uri)
            } else toast("تعذر حفظ PDF")
        }
    }

    private fun buildPdf(os: java.io.OutputStream) {
        val doc = PdfDocument()
        try {
            pages.forEachIndexed { i, u ->
                val b = ImageTools.flattenOn(ImageTools.decode(ctx, u, 2000), android.graphics.Color.WHITE)
                // صفحة A4 بنسبة الصورة (72 نقطة/بوصة)
                val pw = 595
                val ph = (pw * b.height.toFloat() / b.width).roundToInt().coerceAtLeast(1)
                val page = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, i + 1).create())
                val dst = android.graphics.RectF(0f, 0f, pw.toFloat(), ph.toFloat())
                page.canvas.drawBitmap(b, null, dst, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
                doc.finishPage(page)
            }
            doc.writeTo(os)
        } finally {
            doc.close()
        }
    }

    fun ensureImages(after: (List<Uri>) -> Unit = {}) {
        if (savedImages.isNotEmpty()) { after(savedImages); return }
        if (pages.isEmpty()) return
        run("حفظ الصفحات كصور…") {
            val out = withContext(Dispatchers.Default) {
                val s = SettingsRepo.current
                pages.mapNotNull { u ->
                    val b = ImageTools.decode(ctx, u, 3000)
                    val fmt = if (s.photoFormat == ImgFormat.PNG) ImgFormat.JPEG else s.photoFormat
                    val enc = MediaSaver.encode(ctx, b, ImageOutput(fmt, 85, 0, 0, false))
                    MediaSaver.publishImage(ctx, enc, MediaSaver.fileName("SCAN"))
                }
            }
            savedImages = out
            toast("تم حفظ ${out.size} صفحة في Pictures/AlmaCamera")
            after(out)
        }
    }

    fun ocr() {
        if (pages.isEmpty()) return
        if (!OcrEngine.available(ctx)) { toast("ملفات التعرف على النصوص غير مضمّنة في هذه النسخة"); return }
        run("قراءة النص…") {
            val lang = SettingsRepo.current.ocrLang
            val result = withContext(Dispatchers.Default) {
                val bmps = pages.map { ImageTools.decode(ctx, it, 3000) }
                OcrEngine.recognize(ctx, bmps, lang) { i ->
                    viewModelScope.launch(Dispatchers.Main) { busy = "قراءة النص… صفحة ${i + 1} من ${bmps.size}" }
                }
            }
            text = result.ifBlank { "لم يتم العثور على نص واضح. جرّب صورة أوضح أو لغة أخرى." }
        }
    }

    fun saveText() {
        if (text.isBlank()) return
        run("حفظ النص…") {
            val t = text
            val uri = withContext(Dispatchers.IO) {
                ShareTools.saveDownload(ctx, MediaSaver.fileName("TEXT") + ".txt", "text/plain") { it.write(t.toByteArray()) }
            }
            toast(if (uri != null) "تم حفظ النص في Download/AlmaCamera" else "تعذر الحفظ")
        }
    }

    fun toast(m: String) = android.os.Handler(android.os.Looper.getMainLooper()).post {
        Toast.makeText(ctx, m, Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun DocScreen(vm: DocViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val settings by SettingsRepo.state.collectAsState()
    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) vm.onScanResult(GmsDocumentScanningResult.fromActivityResultIntent(r.data))
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(60)) { uris ->
        if (uris.isNotEmpty()) vm.addImages(uris)
    }
    val startScan = {
        val act = ctx as? Activity
        if (act != null) {
            vm.scanner.getStartScanIntent(act)
                .addOnSuccessListener { sender -> scanLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
                .addOnFailureListener {
                    vm.toast("الماسح يحتاج خدمات Google Play المحدّثة. يمكنك اختيار صور من المعرض بدلاً منه.")
                }
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Color.White) }
            Text("المستندات والنصوص", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (vm.pages.isNotEmpty()) Text("مسح الكل", color = Color.LightGray, fontSize = 13.sp,
                modifier = Modifier.clickable { vm.clear() }.padding(12.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = startScan, modifier = Modifier.weight(1f)) { Text("📄 مسح مستند") }
                OutlinedButton(onClick = {
                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }, modifier = Modifier.weight(1f)) { Text("🖼 من المعرض") }
            }
            if (vm.pages.isEmpty()) {
                Text(
                    "الماسح يكتشف حواف الورقة تلقائياً، يصحح الميلان والمنظور، ويزيل الظلال، مع فلاتر للمستندات.\n" +
                        "بعد المسح يمكنك: الحفظ PDF أو صور، المشاركة، واستخراج النص العربي والإنجليزي.",
                    color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp)
                )
            } else {
                SectionTitle("الصفحات (${vm.pages.size}) — اضغط مطولاً لحذف صفحة")
                LazyRow(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(vm.thumbs) { i, b ->
                        Box(
                            Modifier.size(96.dp, 128.dp).clip(RoundedCornerShape(8.dp)).background(Color.DarkGray)
                                .pointerInput(i) { detectTapGestures(onLongPress = { vm.removePage(i) }) }
                        ) {
                            Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            Text("${i + 1}", color = Color.Black, fontSize = 11.sp,
                                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).background(Accent, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp))
                        }
                    }
                }
                SectionTitle("حفظ ومشاركة")
                ChipRow {
                    Chip("💾 حفظ PDF" + if (vm.savedPdf != null) " ✓" else "") { vm.ensurePdf() }
                    Chip("📤 مشاركة PDF") { vm.ensurePdf { ShareTools.shareUris(ctx, listOf(it), "application/pdf") } }
                    Chip("🖼 حفظ كصور" + if (vm.savedImages.isNotEmpty()) " ✓" else "") { vm.ensureImages() }
                    Chip("📤 مشاركة الصور") { vm.ensureImages { ShareTools.shareUris(ctx, it, "image/*") } }
                }
                SectionTitle("🔤 التعرف على النصوص (OCR)")
                ChipRow {
                    listOf("ara+eng" to "عربي + إنجليزي", "ara" to "عربي", "eng" to "إنجليزي").forEach { (code, l) ->
                        Chip(l, settings.ocrLang == code) { SettingsRepo.update { it.copy(ocrLang = code) } }
                    }
                }
                Button(onClick = vm::ocr, modifier = Modifier.padding(horizontal = 16.dp)) { Text("استخراج النص من الصفحات") }
                if (vm.text.isNotEmpty()) {
                    OutlinedTextField(
                        value = vm.text,
                        onValueChange = { vm.text = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp).padding(16.dp),
                        label = { Text("النص المستخرج (قابل للتعديل)") }
                    )
                    ChipRow {
                        Chip("📋 نسخ") { ShareTools.copy(ctx, vm.text); vm.toast("تم النسخ") }
                        Chip("📤 مشاركة النص") { ShareTools.shareText(ctx, vm.text) }
                        Chip("💾 حفظ ملف نصي") { vm.saveText() }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
        vm.busy?.let { msg ->
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF15191E)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(msg, color = Color.White)
            }
        }
    }
}

