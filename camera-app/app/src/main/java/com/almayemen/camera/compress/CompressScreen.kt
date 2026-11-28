package com.almayemen.camera.compress

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.almayemen.camera.data.ImageOutput
import com.almayemen.camera.data.ImgFormat
import com.almayemen.camera.data.SettingsRepo
import com.almayemen.camera.data.SizePreset
import com.almayemen.camera.data.StampBuilder
import com.almayemen.camera.imaging.ImageTools
import com.almayemen.camera.imaging.MediaSaver
import com.almayemen.camera.imaging.OverlayRenderer
import com.almayemen.camera.imaging.VideoJob
import com.almayemen.camera.imaging.VideoProcessor
import com.almayemen.camera.ui.Accent
import com.almayemen.camera.ui.Chip
import com.almayemen.camera.ui.ChipRow
import com.almayemen.camera.ui.LabeledSlider
import com.almayemen.camera.ui.SectionTitle
import com.almayemen.camera.ui.SwitchRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

class CompressItem(val uri: Uri, val name: String, val isVideo: Boolean, val original: Long) {
    var status by mutableStateOf("في الانتظار")
    var progress by mutableStateOf(-1)
    var result by mutableStateOf(-1L)
    var estimate by mutableStateOf(-1L)
    var outUri by mutableStateOf<Uri?>(null)
}

class CompressViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    val items = mutableStateListOf<CompressItem>()
    var running by mutableStateOf(false); private set
    var video by mutableStateOf(false)

    // خيارات الصور
    var img by mutableStateOf(ImageOutput(ImgFormat.JPEG, 80, 2560, 0, true))

    // خيارات الفيديو
    var hevc by mutableStateOf(true)
    var shortSide by mutableStateOf(720)
    var preset by mutableStateOf(SizePreset.BALANCED)
    var targetMb by mutableStateOf(0f)
    var fps by mutableStateOf(0)
    var removeAudio by mutableStateOf(false)
    var addStamp by mutableStateOf(false)

    val hevcSupported = VideoProcessor.hasEncoder("video/hevc")

    fun add(uris: List<Uri>, isVideo: Boolean) {
        uris.forEach { u ->
            if (items.none { it.uri == u }) {
                items += CompressItem(u, MediaSaver.nameOf(ctx, u) ?: u.lastPathSegment ?: "ملف", isVideo, MediaSaver.sizeOf(ctx, u))
            }
        }
        refreshEstimates()
    }

    fun clear() { if (!running) items.clear() }

    fun job() = VideoJob(
        hevc = hevc, shortSide = shortSide, bpp = preset.bpp, targetMb = targetMb,
        fps = fps, removeAudio = removeAudio,
    )

    fun refreshEstimates() {
        val j = job()
        viewModelScope.launch(Dispatchers.IO) {
            items.filter { it.isVideo }.forEach { it2 ->
                val info = VideoProcessor.probe(ctx, it2.uri) ?: return@forEach
                val e = VideoProcessor.estimateBytes(info, j.copy(hevc = j.hevc && hevcSupported))
                withContext(Dispatchers.Main) { it2.estimate = e }
            }
        }
    }

    fun start() {
        if (running) return
        running = true
        viewModelScope.launch {
            for (it in items.toList()) {
                if (it.result >= 0) continue
                it.status = "جارٍ الضغط…"
                try {
                    if (it.isVideo) compressVideo(it) else compressImage(it)
                } catch (e: Throwable) {
                    Log.e("AlmaCompress", "item", e)
                    it.status = "فشل: ${e.message ?: ""}"
                }
            }
            running = false
        }
    }

    private suspend fun compressImage(item: CompressItem) = withContext(Dispatchers.Default) {
        val decodeMax = if (img.maxDim > 0) img.maxDim else 0
        val b = ImageTools.decode(ctx, item.uri, decodeMax)
        val exif = if (img.keepMeta) MediaSaver.readExif(ctx, item.uri) else null
        val enc = MediaSaver.encode(ctx, b, img)
        MediaSaver.writeExif(enc, System.currentTimeMillis(), null, exif)
        val size = enc.file.length()
        val base = item.name.substringBeforeLast('.')
        val uri = MediaSaver.publishImage(ctx, enc, base + "_small")
        withContext(Dispatchers.Main) {
            item.outUri = uri
            item.result = size
            item.status = if (uri != null) "تم ✓ " + saving(item.original, size) else "تعذر الحفظ"
        }
    }

    private suspend fun compressVideo(item: CompressItem) {
        val out = MediaSaver.tempVideoFile(ctx)
        val info = withContext(Dispatchers.IO) { VideoProcessor.probe(ctx, item.uri) }
        val s = SettingsRepo.current
        val startTime = info?.dateMs ?: System.currentTimeMillis()
        val overlayFn: ((android.graphics.Canvas, Int, Int, Long) -> Unit)? = if (addStamp) {
            { c, w, h, t -> OverlayRenderer.drawStamp(c, w.toFloat(), h.toFloat(), StampBuilder.lines(s, t, null), s) }
        } else null
        val j = job().copy(startTimeMs = startTime, overlay = overlayFn)
        item.progress = 0
        val ok = VideoProcessor.process(ctx, item.uri, out, j) { p -> item.progress = p }
        item.progress = -1
        if (!ok) {
            item.status = "فشل الضغط"
            out.delete()
            return
        }
        val size = out.length()
        val base = item.name.substringBeforeLast('.')
        val uri = withContext(Dispatchers.IO) { MediaSaver.publishVideo(ctx, out, base + "_small", startTime) }
        item.outUri = uri
        item.result = size
        item.status = if (uri != null) "تم ✓ " + saving(item.original, size) else "تعذر الحفظ"
    }

    private fun saving(orig: Long, now: Long): String {
        if (orig <= 0) return MediaSaver.human(now)
        val pct = ((1.0 - now.toDouble() / orig) * 100).roundToInt()
        return "${MediaSaver.human(now)} (وفّرت $pct%)"
    }
}

@Composable
fun CompressScreen(vm: CompressViewModel, onBack: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { uris ->
        if (uris.isNotEmpty()) vm.add(uris, false)
    }
    val pickVideos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if (uris.isNotEmpty()) vm.add(uris, true)
    }
    var mbText by remember { mutableStateOf("") }
    var kbText by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Color.White) }
            Text("ضغط الصور والفيديو", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        ChipRow {
            Chip("🖼 صور", !vm.video) { vm.video = false }
            Chip("🎬 فيديو", vm.video) { vm.video = true }
        }
        LazyColumn(Modifier.weight(1f)) {
            item {
                if (!vm.video) {
                    SectionTitle("مستوى سريع")
                    ChipRow {
                        Chip("عالي الجودة") { vm.img = vm.img.copy(quality = 90, maxDim = 0, targetKb = 0); kbText = "" }
                        Chip("متوازن") { vm.img = vm.img.copy(quality = 80, maxDim = 2560, targetKb = 0); kbText = "" }
                        Chip("صغير") { vm.img = vm.img.copy(quality = 70, maxDim = 1600, targetKb = 0); kbText = "" }
                        Chip("واتساب") { vm.img = vm.img.copy(quality = 72, maxDim = 1600, targetKb = 300); kbText = "300" }
                        Chip("أصغر حجم") { vm.img = vm.img.copy(quality = 55, maxDim = 1080, targetKb = 0); kbText = "" }
                    }
                    SectionTitle("الصيغة")
                    ChipRow { ImgFormat.values().forEach { f -> Chip(f.label, vm.img.format == f) { vm.img = vm.img.copy(format = f) } } }
                    if (vm.img.format != ImgFormat.PNG) {
                        LabeledSlider("الجودة", vm.img.quality.toFloat(), 10f..100f, "${vm.img.quality}") { vm.img = vm.img.copy(quality = it.roundToInt()) }
                    }
                    SectionTitle("أقصى أبعاد")
                    ChipRow {
                        listOf(0 to "الأصلي", 4000 to "4000", 2560 to "2560", 1920 to "1920", 1600 to "1600", 1280 to "1280", 1080 to "1080", 720 to "720")
                            .forEach { (d, l) -> Chip(l, vm.img.maxDim == d) { vm.img = vm.img.copy(maxDim = d) } }
                    }
                    OutlinedTextField(
                        value = kbText,
                        onValueChange = { v -> kbText = v.filter { it.isDigit() }.take(6); vm.img = vm.img.copy(targetKb = kbText.toIntOrNull() ?: 0) },
                        label = { Text("حجم مستهدف لكل صورة (KB) - اختياري") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    )
                    SwitchRow("الاحتفاظ بالبيانات الوصفية", vm.img.keepMeta, "التاريخ والموقع ونوع الكاميرا") { vm.img = vm.img.copy(keepMeta = it) }
                } else {
                    SectionTitle("الترميز")
                    ChipRow {
                        Chip("H.265 (HEVC) أصغر" + if (!vm.hevcSupported) " - غير مدعوم" else "", vm.hevc) { vm.hevc = true; vm.refreshEstimates() }
                        Chip("H.264 متوافق أكثر", !vm.hevc) { vm.hevc = false; vm.refreshEstimates() }
                    }
                    SectionTitle("الدقة")
                    ChipRow {
                        listOf(0 to "الأصلية", 1080 to "1080p", 720 to "720p", 540 to "540p", 480 to "480p", 360 to "360p")
                            .forEach { (d, l) -> Chip(l, vm.shortSide == d) { vm.shortSide = d; vm.refreshEstimates() } }
                    }
                    SectionTitle("الجودة / الحجم")
                    ChipRow {
                        SizePreset.values().forEach { p -> Chip(p.label, vm.preset == p && vm.targetMb <= 0f) { vm.preset = p; vm.targetMb = 0f; mbText = ""; vm.refreshEstimates() } }
                    }
                    OutlinedTextField(
                        value = mbText,
                        onValueChange = { v ->
                            mbText = v.filter { it.isDigit() || it == '.' }.take(6)
                            vm.targetMb = mbText.toFloatOrNull() ?: 0f
                            vm.refreshEstimates()
                        },
                        label = { Text("أو حجم مستهدف لكل فيديو (MB)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    )
                    SectionTitle("معدل الإطارات")
                    ChipRow {
                        listOf(0 to "الأصلي", 30 to "30", 24 to "24", 15 to "15").forEach { (f, l) -> Chip(l, vm.fps == f) { vm.fps = f; vm.refreshEstimates() } }
                    }
                    SwitchRow("حذف الصوت", vm.removeAudio, "يقلل الحجم أكثر") { vm.removeAudio = it; vm.refreshEstimates() }
                    SwitchRow("إضافة ختم التاريخ", vm.addStamp, "بتاريخ تصوير الفيديو وبشكل الختم من الإعدادات") { vm.addStamp = it }
                }
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = {
                        if (vm.video) pickVideos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        else pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) { Text(if (vm.video) "➕ اختيار فيديوهات" else "➕ اختيار صور") }
                    Button(onClick = vm::start, enabled = !vm.running && vm.items.isNotEmpty()) { Text(if (vm.running) "جارٍ العمل…" else "ابدأ الضغط") }
                    if (vm.items.isNotEmpty() && !vm.running) OutlinedButton(onClick = vm::clear) { Text("مسح") }
                }
                val done = vm.items.filter { it.result >= 0 }
                if (done.isNotEmpty()) {
                    val before = done.sumOf { maxOf(0L, it.original) }
                    val after = done.sumOf { it.result }
                    Text(
                        "المجموع: ${MediaSaver.human(before)} ← ${MediaSaver.human(after)}",
                        color = Accent, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    val outs = done.mapNotNull { it.outUri }
                    if (outs.isNotEmpty()) OutlinedButton(
                        onClick = {
                            com.almayemen.camera.docs.ShareTools.shareUris(ctx, outs, if (done.all { it.isVideo }) "video/*" else if (done.none { it.isVideo }) "image/*" else "*/*")
                        },
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    ) { Text("📤 مشاركة الملفات المضغوطة (${outs.size})") }
                }
            }
            items(vm.items, key = { it.uri.toString() }) { it2 ->
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                        .background(Color(0xFF15191E), RoundedCornerShape(10.dp)).padding(10.dp)
                ) {
                    Text((if (it2.isVideo) "🎬 " else "🖼 ") + it2.name, color = Color.White, fontSize = 14.sp, maxLines = 1)
                    Spacer(Modifier.height(2.dp))
                    val est = if (it2.isVideo && it2.estimate > 0 && it2.result < 0) " · المتوقع ≈ ${MediaSaver.human(it2.estimate)}" else ""
                    Text("الأصلي: ${MediaSaver.human(it2.original)}$est", color = Color.Gray, fontSize = 12.sp)
                    Text(it2.status, color = if (it2.result >= 0) Color(0xFF81C784) else Color.LightGray, fontSize = 12.sp)
                    if (it2.progress >= 0) LinearProgressIndicator(progress = { it2.progress / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }
            item {
                Text(
                    "الملفات المضغوطة تُحفظ في Pictures/AlmaCamera و Movies/AlmaCamera ولا يتم حذف الأصل.",
                    color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(16.dp)
                )
            }
        }
    }
}

@Suppress("unused")
private fun fmt(v: Float) = String.format(Locale.US, "%.1f", v)
