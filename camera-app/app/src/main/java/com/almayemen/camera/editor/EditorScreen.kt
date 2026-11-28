package com.almayemen.camera.editor

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.almayemen.camera.data.ImageOutput
import com.almayemen.camera.data.ImgFormat
import com.almayemen.camera.data.SettingsRepo
import com.almayemen.camera.imaging.Adjustments
import com.almayemen.camera.imaging.Filters
import com.almayemen.camera.imaging.ImageTools
import com.almayemen.camera.imaging.TextLayer
import com.almayemen.camera.ui.Accent
import com.almayemen.camera.ui.Chip
import com.almayemen.camera.ui.ChipRow
import com.almayemen.camera.ui.LabeledSlider
import com.almayemen.camera.ui.OverlayCanvas
import com.almayemen.camera.ui.SwitchRow
import com.almayemen.camera.ui.TextDragLayer
import com.almayemen.camera.ui.TextInputDialog
import com.almayemen.camera.ui.TextLayerControls
import kotlin.math.roundToInt

private enum class ETab(val label: String) {
    FILTER("🎨 فلاتر"), ADJUST("🎚 ضبط"), AI("✨ ذكاء"), TEXT("🔤 نص"), STAMP("📅 ختم"), CROP("✂️ قص وتدوير")
}

private enum class AdjParam(val label: String) {
    EXPOSURE("التعريض"), BRIGHT("السطوع"), CONTRAST("التباين"), SAT("التشبع"),
    WARM("الدفء"), TINT("الصبغة"), FADE("البهتان"), VIGNETTE("تظليل الأطراف")
}

@Composable
fun EditorScreen(vm: EditorViewModel, uri: Uri, onOcr: (Uri) -> Unit, onBack: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var naming by remember { mutableStateOf(false) }
    LaunchedEffect(uri) { vm.load(uri) }
    val settings by SettingsRepo.state.collectAsState()
    var tab by remember { mutableStateOf(ETab.FILTER) }
    var adjParam by remember { mutableStateOf(AdjParam.EXPOSURE) }
    var selected by remember { mutableStateOf<Long?>(null) }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TextLayer?>(null) }
    var saveDialog by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Color.White) }
            Text("محرر الصور", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(
                "قبل/بعد", color = Color.White, fontSize = 13.sp,
                modifier = Modifier.pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        vm.showOriginal = true
                        tryAwaitRelease()
                        vm.showOriginal = false
                    })
                }.padding(10.dp)
            )
            IconButton(onClick = vm::undo, enabled = vm.canUndo) {
                Icon(Icons.AutoMirrored.Filled.Undo, "تراجع", tint = if (vm.canUndo) Color.White else Color.DarkGray)
            }
            IconButton(onClick = { saveDialog = true }) { Icon(Icons.Filled.Check, "حفظ", tint = Accent) }
        }

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val b = vm.base
            if (b == null) {
                CircularProgressIndicator()
            } else {
                val preview = remember(b) { ImageTools.scaleToMax(b, 1800) }
                val r = preview.width.toFloat() / preview.height
                val boxR = maxWidth / maxHeight
                val w = if (boxR > r) maxHeight * r else maxWidth
                val h = if (boxR > r) maxHeight else maxWidth / r
                Box(Modifier.size(w, h)) {
                    val original = vm.showOriginal
                    Image(
                        preview.asImageBitmap(), null,
                        contentScale = ContentScale.FillBounds,
                        colorFilter = if (original) null else ColorFilter.colorMatrix(ColorMatrix(vm.matrix)),
                        modifier = Modifier.fillMaxSize()
                    )
                    if (!original) {
                        val vig = vm.adj.vignette
                        if (vig > 0f) Canvas(Modifier.fillMaxSize()) {
                            drawIntoCanvas { ImageTools.drawVignette(it.nativeCanvas, size.width, size.height, vig) }
                        }
                        OverlayCanvas(vm.texts, vm.stampLines(), settings, if (tab == ETab.TEXT) selected else null)
                        if (tab == ETab.TEXT) {
                            TextDragLayer(
                                vm.texts,
                                onSelect = { selected = it },
                                onMove = { id, dx, dy ->
                                    vm.texts = vm.texts.map {
                                        if (it.id == id) it.copy(x = (it.x + dx).coerceIn(0f, 1f), y = (it.y + dy).coerceIn(0f, 1f)) else it
                                    }
                                },
                                onDoubleTap = { id -> editing = vm.texts.firstOrNull { it.id == id } },
                                onResize = { id, z ->
                                    vm.texts = vm.texts.map { if (it.id == id) it.copy(size = (it.size * z).coerceIn(0.02f, 0.25f)) else it }
                                }
                            )
                        }
                    }
                }
            }
            vm.busy?.let { msg ->
                Row(
                    Modifier.align(Alignment.Center).background(Color(0xDD000000), RoundedCornerShape(12.dp)).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(msg, color = Color.White)
                }
            }
            vm.savedInfo?.let { info ->
                Column(
                    Modifier.align(Alignment.TopCenter).padding(8.dp)
                        .background(Accent, RoundedCornerShape(8.dp)).padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(info, color = Color.Black, fontSize = 13.sp)
                    Row {
                        vm.lastSaved?.let { u ->
                            TextButton(onClick = {
                                com.almayemen.camera.docs.ShareTools.shareUris(ctx, listOf(u), "image/*")
                            }) { Text("📤 مشاركة", color = Color.Black) }
                        }
                        TextButton(onClick = { vm.savedInfo = null }) { Text("إغلاق", color = Color.Black) }
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().background(Color(0xFF0B0D10)).padding(vertical = 4.dp)) {
            when (tab) {
                ETab.FILTER -> {
                    ChipRow {
                        Chip("💾 حفظ كوضع") { naming = true }
                        settings.presets.forEach { p -> Chip("⭐ " + p.name) { vm.applyPreset(p) } }
                    }
                    ChipRow {
                        Filters.presets.forEach { f ->
                            Row(
                                Modifier.clip(RoundedCornerShape(50))
                                    .background(if (vm.filterId == f.id) Accent else Color(0x33FFFFFF))
                                    .clickable { vm.filterId = f.id }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.size(14.dp).clip(CircleShape).background(Color(f.swatch)))
                                Spacer(Modifier.width(6.dp))
                                Text(f.name, color = if (vm.filterId == f.id) Color.Black else Color.White, fontSize = 13.sp)
                            }
                        }
                    }
                    if (vm.filterId != "none") LabeledSlider("الشدة", vm.intensity, 0f..1f, "${(vm.intensity * 100).roundToInt()}%") { vm.intensity = it }
                }
                ETab.ADJUST -> {
                    val a = vm.adj
                    val v = when (adjParam) {
                        AdjParam.EXPOSURE -> a.exposure; AdjParam.BRIGHT -> a.brightness; AdjParam.CONTRAST -> a.contrast
                        AdjParam.SAT -> a.saturation; AdjParam.WARM -> a.warmth; AdjParam.TINT -> a.tint
                        AdjParam.FADE -> a.fade; AdjParam.VIGNETTE -> a.vignette
                    }
                    val range = if (adjParam == AdjParam.FADE || adjParam == AdjParam.VIGNETTE) 0f..1f else -1f..1f
                    LabeledSlider(adjParam.label, v, range, "${(v * 100).roundToInt()}") { n ->
                        vm.adj = when (adjParam) {
                            AdjParam.EXPOSURE -> a.copy(exposure = n); AdjParam.BRIGHT -> a.copy(brightness = n)
                            AdjParam.CONTRAST -> a.copy(contrast = n); AdjParam.SAT -> a.copy(saturation = n)
                            AdjParam.WARM -> a.copy(warmth = n); AdjParam.TINT -> a.copy(tint = n)
                            AdjParam.FADE -> a.copy(fade = n); AdjParam.VIGNETTE -> a.copy(vignette = n)
                        }
                    }
                    ChipRow {
                        AdjParam.values().forEach { p -> Chip(p.label, p == adjParam) { adjParam = p } }
                        Chip("↺ إعادة") { vm.adj = Adjustments() }
                    }
                }
                ETab.AI -> {
                    ChipRow {
                        Chip("✨ تحسين تلقائي") { vm.autoEnhance() }
                        Chip("🎯 فلتر ذكي حسب المشهد") { vm.smartFilter() }
                        Chip("🌗 HDR ذكي") { vm.smartHdr() }
                        Chip("🔍 توضيح التفاصيل") { vm.sharpen() }
                        Chip("🔤 استخراج النص") { onOcr(uri) }
                    }
                    ChipRow {
                        Chip("👤 بورتريه (تمويه الخلفية)") { vm.portrait() }
                        Chip("🌈 لون الشخص فقط") { vm.colorSplash() }
                        Chip("✂️ إزالة الخلفية (شفافة)") { vm.removeBg(false) }
                        Chip("⬜ خلفية بيضاء") { vm.removeBg(true) }
                    }
                    Text(
                        "  كل المعالجة تتم على جهازك بدون إنترنت",
                        color = Color.Gray, fontSize = 11.sp
                    )
                }
                ETab.TEXT -> {
                    val sel = vm.texts.firstOrNull { it.id == selected }
                    ChipRow {
                        Chip("➕ إضافة نص") { adding = true }
                        vm.texts.forEach { t -> Chip(t.text.take(14), t.id == selected) { selected = t.id } }
                    }
                    if (sel != null) TextLayerControls(
                        sel,
                        onChange = { n -> vm.texts = vm.texts.map { if (it.id == n.id) n else it } },
                        onEdit = { editing = sel },
                        onDelete = { vm.texts = vm.texts.filter { it.id != sel.id }; selected = null }
                    )
                }
                ETab.STAMP -> {
                    SwitchRow("إضافة ختم التاريخ", vm.stamp, "يستخدم تاريخ التقاط الصورة الأصلي إن وُجد. الشكل من إعدادات الختم") { vm.stamp = it }
                }
                ETab.CROP -> {
                    ChipRow {
                        Chip("⟲ يسار") { vm.rotate(-90f) }
                        Chip("⟳ يمين") { vm.rotate(90f) }
                        Chip("⇋ قلب") { vm.flip() }
                    }
                    ChipRow {
                        listOf("1:1" to 1f, "4:5" to 0.8f, "3:4" to 0.75f, "4:3" to 4f / 3f, "9:16" to 9f / 16f, "16:9" to 16f / 9f, "2:1" to 2f)
                            .forEach { (l, r) -> Chip(l) { vm.crop(r) } }
                    }
                }
            }
            ChipRow {
                ETab.values().forEach { t -> Chip(t.label, t == tab) { tab = t } }
            }
        }
    }

    if (adding) TextInputDialog("نص جديد", "", { adding = false }) { t ->
        adding = false
        if (t.isNotBlank()) {
            val l = TextLayer(text = t, y = 0.5f + 0.08f * vm.texts.size)
            vm.texts = vm.texts + l
            selected = l.id
        }
    }
    editing?.let { l ->
        TextInputDialog("تعديل النص", l.text, { editing = null }) { t ->
            editing = null
            vm.texts = vm.texts.map { if (it.id == l.id) it.copy(text = t) else it }
        }
    }
    if (naming) TextInputDialog("اسم الوضع", "", { naming = false }) { name ->
        naming = false
        if (name.isNotBlank()) SettingsRepo.update { it.copy(presets = it.presets + vm.currentPreset(name.trim())) }
    }
    if (saveDialog) SaveDialog(vm.defaultOutput(), onDismiss = { saveDialog = false }) { out ->
        saveDialog = false
        vm.save(out) {}
    }
}

/** خيارات الحفظ والضغط */
@Composable
fun SaveDialog(initial: ImageOutput, title: String = "حفظ الصورة", onDismiss: () -> Unit, onSave: (ImageOutput) -> Unit) {
    var o by remember { mutableStateOf(initial) }
    var kbText by remember { mutableStateOf(if (initial.targetKb > 0) initial.targetKb.toString() else "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("الصيغة", fontWeight = FontWeight.Bold)
                ChipRow { ImgFormat.values().forEach { f -> Chip(f.label, o.format == f) { o = o.copy(format = f) } } }
                if (o.format != ImgFormat.PNG) {
                    LabeledSlider("الجودة", o.quality.toFloat(), 10f..100f, "${o.quality}") { o = o.copy(quality = it.roundToInt()) }
                }
                Text("أقصى أبعاد", fontWeight = FontWeight.Bold)
                ChipRow {
                    listOf(0 to "الأصلي", 4000 to "4000", 2560 to "2560", 1920 to "1920", 1280 to "1280", 1080 to "1080", 720 to "720")
                        .forEach { (d, l) -> Chip(l, o.maxDim == d) { o = o.copy(maxDim = d) } }
                }
                if (o.format != ImgFormat.PNG) {
                    OutlinedTextField(
                        value = kbText,
                        onValueChange = { v -> kbText = v.filter { it.isDigit() }.take(6); o = o.copy(targetKb = kbText.toIntOrNull() ?: 0) },
                        label = { Text("حجم مستهدف بالكيلوبايت (اختياري)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    ChipRow {
                        listOf(100, 200, 500, 1000).forEach { k -> Chip("$k KB", o.targetKb == k) { kbText = "$k"; o = o.copy(targetKb = k) } }
                    }
                }
                SwitchRow("الاحتفاظ بالبيانات الوصفية", o.keepMeta, "التاريخ ونوع الجهاز والموقع إن وُجد") { o = o.copy(keepMeta = it) }
                Text(
                    "💡 HEIC يعطي نصف حجم JPEG تقريباً بنفس الجودة. WebP مناسب للمشاركة والويب.",
                    fontSize = 12.sp, color = Color.Gray
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(o) }) { Text("حفظ") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}
