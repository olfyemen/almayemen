package com.almayemen.camera.camera

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.camera.extensions.ExtensionMode
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GridOff
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.almayemen.camera.data.SettingsRepo
import com.almayemen.camera.data.StampBuilder
import com.almayemen.camera.data.StampPos
import com.almayemen.camera.data.StampStyle
import com.almayemen.camera.imaging.Filters
import com.almayemen.camera.imaging.TextLayer
import com.almayemen.camera.ui.Accent
import com.almayemen.camera.ui.Chip
import com.almayemen.camera.ui.ChipRow
import com.almayemen.camera.ui.ColorPicker
import com.almayemen.camera.ui.LabeledSlider
import com.almayemen.camera.ui.OverlayCanvas
import com.almayemen.camera.ui.Panel
import com.almayemen.camera.ui.TextDragLayer
import com.almayemen.camera.ui.TextInputDialog
import com.almayemen.camera.ui.TextLayerControls
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

private enum class Tool(val title: String) { NONE("الأدوات"), FILTERS("🎨 الفلاتر والأوضاع"), TEXTS("🔤 النصوص"), STAMP("📅 ختم التاريخ"), AI("🧠 الذكاء الاصطناعي"), EXT("✨ HDR والليلي"), VIEW("📐 العرض والتصوير") }
private enum class ProParam(val label: String) { ISO("ISO"), SHUTTER("الغالق"), FOCUS("التركيز"), WB("الأبيض"), EV("EV"), MORE("المزيد") }

@Composable
fun CameraScreen(
    vm: CameraViewModel,
    onOpenEditor: (Uri) -> Unit,
    onOpenVideo: (Uri) -> Unit,
    onPickToEdit: () -> Unit,
    onCompress: () -> Unit,
    onSettings: () -> Unit,
    onDocs: () -> Unit,
    requestLocation: () -> Unit,
) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val settings by SettingsRepo.state.collectAsState()
    val previewView = remember {
        PreviewView(ctx).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    DisposableEffect(owner) {
        vm.attach(owner, previewView)
        onDispose { vm.detach() }
    }
    var tool by remember { mutableStateOf(Tool.NONE) }
    var sheetOpen by remember { mutableStateOf(false) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val openTool: (Tool) -> Unit = { t -> tool = t; sheetOpen = true }
    var proParam by remember { mutableStateOf(ProParam.ISO) }
    var selectedText by remember { mutableStateOf<Long?>(null) }
    var editingText by remember { mutableStateOf<TextLayer?>(null) }
    var addingText by remember { mutableStateOf(false) }

    val now by produceState(System.currentTimeMillis()) {
        while (true) { value = System.currentTimeMillis(); delay(1000) }
    }
    val stampLines = if (settings.stampEnabled) StampBuilder.lines(settings, now, vm.location.latest) else emptyList()

    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        // ===== الشريط العلوي =====
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, "الإعدادات", tint = Color.White) }
            IconButton(onClick = vm::cycleFlash) {
                Icon(
                    when (vm.flash) {
                        FlashMode.OFF -> Icons.Filled.FlashOff
                        FlashMode.AUTO -> Icons.Filled.FlashAuto
                        FlashMode.ON -> Icons.Filled.FlashOn
                        FlashMode.TORCH -> Icons.Filled.Highlight
                    }, "الفلاش", tint = if (vm.flash == FlashMode.OFF) Color.White else Accent,
                    modifier = Modifier.rotate(vm.uiRotation)
                )
            }
            Box(Modifier.clickable { vm.cycleTimer() }.padding(8.dp), contentAlignment = Alignment.Center) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Timer, "المؤقت", tint = if (vm.timerSec > 0) Accent else Color.White)
                    if (vm.timerSec > 0) Text("${vm.timerSec}", color = Accent, fontSize = 13.sp)
                }
            }
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(if (vm.pro) Accent else Color(0x33FFFFFF))
                    .clickable { vm.togglePro() }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(if (vm.pro) "احترافي PRO" else "عادي", color = if (vm.pro) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }

        // ===== المعاينة =====
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val ratio = if (settings.wideAspect) 9f / 16f else 3f / 4f
            Box(Modifier.fillMaxWidth().aspectRatio(ratio)) {
                AndroidView(
                    factory = {
                        previewView.also { pv -> attachGestures(ctx, pv, vm) }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                val frame = vm.liveFrame
                if (frame != null && (vm.filterId != "none" || !vm.adj.isNeutral)) {
                    Image(
                        bitmap = frame.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        colorFilter = ColorFilter.colorMatrix(ColorMatrix(vm.filterMatrix())),
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (settings.grid) GridOverlay()
                val editingTexts = sheetOpen && tool == Tool.TEXTS
                OverlayCanvas(settings.cameraTexts, stampLines, settings, if (editingTexts) selectedText else null)
                if (editingTexts) {
                    TextDragLayer(
                        texts = settings.cameraTexts,
                        onSelect = { selectedText = it },
                        onMove = { id, dx, dy ->
                            SettingsRepo.update { s ->
                                s.copy(cameraTexts = s.cameraTexts.map {
                                    if (it.id == id) it.copy(x = (it.x + dx).coerceIn(0f, 1f), y = (it.y + dy).coerceIn(0f, 1f)) else it
                                })
                            }
                        },
                        onDoubleTap = { id -> editingText = settings.cameraTexts.firstOrNull { it.id == id } },
                        onResize = { id, z ->
                            SettingsRepo.update { s -> s.copy(cameraTexts = s.cameraTexts.map {
                                if (it.id == id) it.copy(size = (it.size * z).coerceIn(0.02f, 0.25f)) else it
                            }) }
                        }
                    )
                }
                if (settings.level) LevelIndicator()
                if (!sheetOpen) ActiveBadges(vm, settings, Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 56.dp), openTool)
                FocusRing(vm)
                if (vm.pro && vm.showHistogram) vm.histogram?.let { Histogram(it, Modifier.align(Alignment.TopStart).padding(8.dp)) }
                if (vm.pro) {
                    Text(
                        "ISO ${vm.liveIso} · ${CameraViewModel.shutterLabel(vm.liveExposure)} · " +
                            focusLabel(vm.liveFocus),
                        color = Color.White, fontSize = 11.sp,
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                            .background(Color(0x88000000), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
                if (vm.isRecording) {
                    val sec = vm.recordNanos / 1_000_000_000L
                    Text(
                        (if (vm.isPaused) "❚❚ " else "● ") + String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60),
                        color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.TopCenter).padding(10.dp)
                            .background(Color(0xCCD32F2F), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                if (vm.countdown > 0) {
                    Text("${vm.countdown}", color = Color.White, fontSize = 96.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center))
                }
                vm.suggestion?.let { sug ->
                    Box(
                        Modifier.align(Alignment.TopCenter).padding(top = 44.dp)
                            .clip(RoundedCornerShape(50)).background(Color(0xDD1E88E5))
                            .clickable { vm.applySuggestion() }.padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text("✨ مشهد: ${sug.sceneAr} — اضغط لتطبيق فلتر «${Filters.byId(sug.filterId).name}»", color = Color.White, fontSize = 12.sp)
                    }
                }
                ShutterFlash(vm.flashTick)
                ZoomBar(vm, Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp))
                vm.busyText?.let { t ->
                    Column(
                        Modifier.align(Alignment.BottomStart).padding(8.dp)
                            .background(Panel, RoundedCornerShape(10.dp)).padding(10.dp).width(180.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(t, color = Color.White, fontSize = 11.sp)
                        }
                        if (vm.busyProgress >= 0) {
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(progress = { vm.busyProgress / 100f }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }

        // ===== لوحة الأدوات (تظهر وتختفي) =====
        Column(Modifier.fillMaxWidth().background(Color(0xFF0B0D10))) {
            if (vm.pro) ProPanel(vm, proParam) { proParam = it }
            androidx.compose.animation.AnimatedVisibility(visible = sheetOpen) {
                Column(Modifier.fillMaxWidth().heightIn(max = 330.dp).verticalScroll(rememberScrollState())) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (tool != Tool.NONE) Text("‹ رجوع", color = Accent, fontSize = 14.sp,
                            modifier = Modifier.clickable { tool = Tool.NONE }.padding(8.dp))
                        Text(tool.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(horizontal = 6.dp))
                        Text("✕", color = Color.White, fontSize = 18.sp, modifier = Modifier.clickable { sheetOpen = false; tool = Tool.NONE }.padding(8.dp))
                    }
                    when (tool) {
                        Tool.NONE -> ToolsGrid(vm, settings, openTool, onDocs, onPickToEdit, onCompress) {
                            vm.lastUri?.let { u -> com.almayemen.camera.docs.ShareTools.shareUris(ctx, listOf(u), if (vm.lastIsVideo) "video/*" else "image/*") }
                        }
                        Tool.FILTERS -> FiltersPanel(vm)
                        Tool.TEXTS -> {
                            val sel = settings.cameraTexts.firstOrNull { it.id == selectedText }
                            ChipRow {
                                Chip("➕ نص جديد") { addingText = true }
                                if (settings.cameraTexts.isNotEmpty()) {
                                    val allLocked = settings.cameraTexts.all { it.lockPos && it.lockSize }
                                    Chip(if (allLocked) "🔓 فك تثبيت الكل" else "🔒 تثبيت الكل", allLocked) {
                                        SettingsRepo.update { st -> st.copy(cameraTexts = st.cameraTexts.map { it.copy(lockPos = !allLocked, lockSize = !allLocked) }) }
                                    }
                                }
                                settings.cameraTexts.forEach { t ->
                                    Chip((if (t.lockPos) "📌" else "") + t.text.take(14), t.id == selectedText) { selectedText = t.id }
                                }
                            }
                            if (settings.cameraTexts.isEmpty()) Text("  أضف نصاً يظهر على كل صورة وفيديو. اسحبه بإصبع وكبّره بإصبعين.", color = Color.Gray, fontSize = 12.sp)
                            if (sel != null) {
                                TextLayerControls(
                                    sel,
                                    onChange = { n -> SettingsRepo.update { s -> s.copy(cameraTexts = s.cameraTexts.map { if (it.id == n.id) n else it }) } },
                                    onEdit = { editingText = sel },
                                    onDelete = {
                                        SettingsRepo.update { s -> s.copy(cameraTexts = s.cameraTexts.filter { it.id != sel.id }) }
                                        selectedText = null
                                    }
                                )
                            } else if (settings.cameraTexts.isNotEmpty()) Text("  اختر نصاً لتعديله أو المسه على الشاشة", color = Color.Gray, fontSize = 12.sp)
                        }
                        Tool.STAMP -> StampPanel(vm, requestLocation)
                        Tool.AI -> Column {
                            SwitchLine("😊 التقاط تلقائي عند الابتسامة", vm.smileShutter) { vm.toggleSmile() }
                            SwitchLine("🧠 كشف المشهد واقتراح فلتر", vm.aiScene) { vm.toggleAiScene() }
                            SwitchLine("✨ تحسين تلقائي لكل صورة", settings.aiAutoEnhance) { SettingsRepo.update { it.copy(aiAutoEnhance = !it.aiAutoEnhance) } }
                        }
                        Tool.EXT -> {
                            if (vm.mode != CamMode.PHOTO || vm.pro) Text("  متاح في وضع «صورة» العادي فقط", color = Color.Gray, fontSize = 12.sp)
                            else if (vm.availableExt.isEmpty()) Text("  هاتفك لا يوفر إضافات HDR/ليلي للكاميرا", color = Color.Gray, fontSize = 12.sp)
                            else ChipRow {
                                Chip("عادي", vm.extension == ExtensionMode.NONE) { vm.selectExtension(ExtensionMode.NONE) }
                                vm.availableExt.forEach { e -> Chip(e.label, vm.extension == e.mode) { vm.selectExtension(e.mode) } }
                            }
                        }
                        Tool.VIEW -> Column {
                            SwitchLine("📦 صور أقل من 1 ميجا بجودة ممتازة", settings.under1Mb) { SettingsRepo.update { it.copy(under1Mb = !it.under1Mb) } }
                            SwitchLine("خطوط الشبكة", settings.grid) { SettingsRepo.update { it.copy(grid = !it.grid) } }
                            SwitchLine("ميزان الاستواء", settings.level) { SettingsRepo.update { it.copy(level = !it.level) } }
                            SwitchLine("نسبة 16:9", settings.wideAspect) {
                                SettingsRepo.update { it.copy(wideAspect = !it.wideAspect) }
                                vm.onSettingsChanged(true)
                            }
                            SwitchLine("صوت الغالق", settings.shutterSound) { SettingsRepo.update { it.copy(shutterSound = !it.shutterSound) } }
                            SwitchLine("التصوير بزر الصوت", settings.volumeShutter) { SettingsRepo.update { it.copy(volumeShutter = !it.volumeShutter) } }
                        }
                    }
                }
            }
        }

        // ===== الأوضاع =====
        Row(
            Modifier.fillMaxWidth().background(Color.Black).padding(vertical = 6.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(if (sheetOpen) Accent else Color(0x33FFFFFF))
                    .clickable { sheetOpen = !sheetOpen; if (!sheetOpen) tool = Tool.NONE }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) { Text(if (sheetOpen) "✕ إخفاء" else "🧰 الأدوات", color = if (sheetOpen) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.weight(1f))
            CamMode.values().forEach { m ->
                Text(
                    m.label,
                    color = if (vm.mode == m) Accent else Color.White,
                    fontWeight = if (vm.mode == m) FontWeight.Bold else FontWeight.Normal,
                    fontSize = 15.sp,
                    modifier = Modifier.clickable { vm.setModeTo(m) }.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(60.dp))
        }

        // ===== أزرار التصوير =====
        Row(
            Modifier.fillMaxWidth().height(110.dp).background(Color.Black).padding(horizontal = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // الصورة الأخيرة
            Box(
                Modifier.size(54.dp).clip(CircleShape).background(Color(0xFF222222))
                    .border(2.dp, Color.White, CircleShape)
                    .clickable {
                        vm.lastUri?.let { if (vm.lastIsVideo) onOpenVideo(it) else onOpenEditor(it) } ?: onPickToEdit()
                    },
                contentAlignment = Alignment.Center
            ) {
                val th = vm.lastThumb
                if (th != null) Image(th.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Icon(Icons.Filled.PhotoLibrary, "المعرض", tint = Color.White)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (vm.isRecording) {
                    IconButton(onClick = vm::togglePause) {
                        Icon(if (vm.isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause, "إيقاف مؤقت", tint = Color.White)
                    }
                    Spacer(Modifier.width(8.dp))
                }
                ShutterButton(vm)
            }
            IconButton(onClick = vm::switchCamera, modifier = Modifier.size(54.dp).clip(CircleShape).background(Color(0x33FFFFFF))) {
                Icon(Icons.Filled.Cameraswitch, "تبديل الكاميرا", tint = Color.White, modifier = Modifier.rotate(vm.uiRotation))
            }
        }
    }

    if (addingText) {
        TextInputDialog("نص على الكاميرا", "", onDismiss = { addingText = false }) { t ->
            addingText = false
            if (t.isNotBlank()) {
                val layer = TextLayer(text = t, y = 0.12f + 0.08f * settings.cameraTexts.size, size = 0.06f)
                SettingsRepo.update { it.copy(cameraTexts = it.cameraTexts + layer) }
                selectedText = layer.id
            }
        }
    }
    editingText?.let { l ->
        TextInputDialog("تعديل النص", l.text, onDismiss = { editingText = null }) { t ->
            editingText = null
            SettingsRepo.update { s -> s.copy(cameraTexts = s.cameraTexts.map { if (it.id == l.id) it.copy(text = t) else it }) }
        }
    }
}

fun focusLabel(d: Float): String = if (d <= 0.01f) "∞" else String.format(Locale.US, "%.2fm", 1f / d)

@SuppressLint("ClickableViewAccessibility")
private fun attachGestures(ctx: Context, pv: PreviewView, vm: CameraViewModel) {
    val scale = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            vm.zoomBy(detector.scaleFactor)
            return true
        }
    })
    val tap = GestureDetector(ctx, object : GestureDetector.SimpleOnGestureListener() {
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            vm.focusAt(e.x, e.y); return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            vm.switchCamera(); return true
        }
    })
    pv.setOnTouchListener { _, ev ->
        scale.onTouchEvent(ev)
        if (!scale.isInProgress) tap.onTouchEvent(ev)
        true
    }
}

@Composable
private fun ShutterButton(vm: CameraViewModel) {
    val isVideo = vm.mode == CamMode.VIDEO
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    Box(
        Modifier.size(78.dp).clip(CircleShape).border(4.dp, Color.White, CircleShape)
            .clickable {
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                vm.shutter()
            },
        contentAlignment = Alignment.Center
    ) {
        when {
            isVideo && vm.isRecording -> Box(Modifier.size(30.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFE53935)))
            isVideo -> Box(Modifier.size(62.dp).clip(CircleShape).background(Color(0xFFE53935)))
            vm.countdown > 0 -> Box(Modifier.size(62.dp).clip(CircleShape).background(Color(0x55FFFFFF)))
            else -> Box(Modifier.size(62.dp).clip(CircleShape).background(if (vm.mode == CamMode.PORTRAIT) Accent else Color.White))
        }
    }
}

@Composable
private fun ZoomBar(vm: CameraViewModel, modifier: Modifier) {
    val stops = buildList {
        if (vm.minZoom < 0.95f) add(vm.minZoom)
        add(1f)
        if (vm.maxZoom >= 2f) add(2f)
        if (vm.maxZoom >= 5f) add(5f)
        if (vm.maxZoom >= 10f) add(10f)
    }
    if (stops.size <= 1 && vm.maxZoom <= 1f) return
    Row(
        modifier.clip(RoundedCornerShape(50)).background(Color(0x66000000)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        stops.forEach { z ->
            val active = abs(vm.zoom - z) < 0.05f || (z == stops.last() && vm.zoom > z) ||
                (vm.zoom > z && stops.firstOrNull { it > z }?.let { vm.zoom < it } == true)
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(if (active) Color(0x33FFFFFF) else Color.Transparent)
                    .clickable { vm.setZoomRatio(z) },
                contentAlignment = Alignment.Center
            ) {
                val label = if (active) String.format(Locale.US, "%.1f", vm.zoom) + "×"
                else (if (z < 1f) String.format(Locale.US, "%.1f", z) else z.roundToInt().toString())
                Text(label, color = if (active) Accent else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun GridOverlay() {
    Canvas(Modifier.fillMaxSize()) {
        val c = Color(0x66FFFFFF)
        for (i in 1..2) {
            drawLine(c, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 1.5f)
            drawLine(c, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 1.5f)
        }
    }
}

@Composable
private fun LevelIndicator() {
    val ctx = LocalContext.current
    var roll by remember { mutableFloatStateOf(0f) }
    DisposableEffect(Unit) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val r = Math.toDegrees(atan2(e.values[0].toDouble(), e.values[1].toDouble())).toFloat()
                roll = roll * 0.8f + r * 0.2f
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        if (acc != null) sm.registerListener(l, acc, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(l) }
    }
    // أقرب اتجاه (عمودي/أفقي)
    val nearest = listOf(-180f, -90f, 0f, 90f, 180f).minBy { abs(roll - it) }
    val dev = roll - nearest
    if (abs(dev) > 20f) return
    val level = abs(dev) < 1.2f
    Canvas(Modifier.fillMaxSize()) {
        val cx = size.width / 2
        val cy = size.height / 2
        val len = size.width * 0.18f
        val color = if (level) Color(0xFF66BB6A) else Color.White
        drawLine(Color(0x88FFFFFF), Offset(cx - len * 1.4f, cy), Offset(cx - len * 1.05f, cy), 3f)
        drawLine(Color(0x88FFFFFF), Offset(cx + len * 1.05f, cy), Offset(cx + len * 1.4f, cy), 3f)
        val rad = Math.toRadians(-dev.toDouble())
        val dx = (len * kotlin.math.cos(rad)).toFloat()
        val dy = (len * kotlin.math.sin(rad)).toFloat()
        drawLine(color, Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), if (level) 5f else 3f)
    }
}

@Composable
private fun FocusRing(vm: CameraViewModel) {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(vm.focusTick) {
        if (vm.focusTick == 0) return@LaunchedEffect
        alpha.snapTo(1f)
        delay(900)
        alpha.animateTo(0f, tween(400))
    }
    val p = vm.focusPoint ?: return
    if (alpha.value <= 0f) return
    Canvas(Modifier.fillMaxSize()) {
        drawCircle(Accent.copy(alpha = alpha.value), radius = 60f, center = Offset(p.first, p.second), style = Stroke(4f))
        drawCircle(Accent.copy(alpha = alpha.value), radius = 6f, center = Offset(p.first, p.second))
    }
}

@Composable
private fun ShutterFlash(tick: Int) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(tick) {
        if (tick == 0) return@LaunchedEffect
        a.snapTo(0.85f)
        a.animateTo(0f, tween(250))
    }
    if (a.value > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = a.value)))
}

@Composable
private fun Histogram(bins: IntArray, modifier: Modifier) {
    Canvas(modifier.size(120.dp, 56.dp).background(Color(0x88000000), RoundedCornerShape(6.dp))) {
        val maxV = (bins.maxOrNull() ?: 1).coerceAtLeast(1).toFloat()
        val bw = size.width / bins.size
        bins.forEachIndexed { i, v ->
            val h = size.height * 0.9f * (v / maxV)
            drawRect(Color(0xCCFFFFFF), topLeft = Offset(i * bw, size.height - h), size = androidx.compose.ui.geometry.Size(bw, h))
        }
    }
}

@Composable
private fun FiltersPanel(vm: CameraViewModel) {
    val s by SettingsRepo.state.collectAsState()
    var naming by remember { mutableStateOf(false) }
    Column {
        ChipRow {
            Chip("💾 حفظ الوضع الحالي") { naming = true }
            Chip("↺ بدون") { vm.clearLook() }
            s.presets.forEach { p -> Chip("⭐ " + p.name) { vm.applyPreset(p) } }
        }
        if (naming) TextInputDialog("اسم الوضع (يحفظ الفلتر والضبط وإعدادات PRO)", "", { naming = false }) { name ->
            naming = false
            if (name.isNotBlank()) {
                SettingsRepo.update { it.copy(presets = it.presets + vm.currentPreset(name.trim())) }
                vm.toast("تم حفظ الوضع «${name.trim()}»")
            }
        }
        ChipRow {
            Filters.presets.forEach { f ->
                Row(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(if (vm.filterId == f.id) Accent else Color(0x33FFFFFF))
                        .clickable { vm.setFilter(f.id) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(Color(f.swatch)))
                    Spacer(Modifier.width(6.dp))
                    Text(f.name, color = if (vm.filterId == f.id) Color.Black else Color.White, fontSize = 13.sp)
                }
            }
        }
        if (vm.filterId != "none") {
            LabeledSlider("الشدة", vm.filterIntensity, 0f..1f, "${(vm.filterIntensity * 100).roundToInt()}%") { vm.updateFilterIntensity(it) }
        }
    }
}

@Composable
private fun StampPanel(vm: CameraViewModel, requestLocation: () -> Unit) {
    val s by SettingsRepo.state.collectAsState()
    Column {
        ChipRow {
            Chip(if (s.stampEnabled) "✓ الختم مفعّل" else "تفعيل الختم", s.stampEnabled) {
                SettingsRepo.update { it.copy(stampEnabled = !it.stampEnabled) }
            }
            Chip("هجري", s.stampHijri) { SettingsRepo.update { it.copy(stampHijri = !it.stampHijri) } }
            Chip("📍 الموقع", s.stampLocation) {
                if (!s.stampLocation && !vm.location.hasPermission()) requestLocation()
                SettingsRepo.update { it.copy(stampLocation = !it.stampLocation) }
                vm.onSettingsChanged(false)
            }
            StampStyle.values().forEach { st -> Chip(st.label, s.stampStyle == st) { SettingsRepo.update { it.copy(stampStyle = st) } } }
        }
        ChipRow {
            StampPos.values().forEach { p -> Chip(p.label, s.stampPos == p) { SettingsRepo.update { it.copy(stampPos = p) } } }
        }
        ChipRow {
            com.almayemen.camera.data.DateFmt.values().forEach { f ->
                Chip(f.label, s.stampFormat == f) { SettingsRepo.update { it.copy(stampFormat = f) } }
            }
        }
        LabeledSlider("الحجم", s.stampSize, 0.02f..0.08f, "${(s.stampSize * 1000).roundToInt()}") { v -> SettingsRepo.update { it.copy(stampSize = v) } }
        ColorPicker(s.stampColor) { c -> SettingsRepo.update { it.copy(stampColor = c) } }
    }
}

@Composable
private fun ProPanel(vm: CameraViewModel, param: ProParam, onParam: (ProParam) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        when (param) {
            ProParam.ISO -> {
                if (!vm.manualSensor) Text("  هذه الكاميرا لا تدعم التحكم اليدوي بالحساسية", color = Color.Gray, fontSize = 12.sp)
                else {
                    val t = (ln(vm.iso.toFloat() / vm.isoMin) / ln(vm.isoMax.toFloat() / vm.isoMin)).coerceIn(0f, 1f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Chip("تلقائي", !vm.isoManual, Modifier.padding(start = 8.dp)) { vm.setIsoAuto() }
                        LabeledSlider("ISO", t, 0f..1f, "${vm.iso}") { v ->
                            vm.setIsoValue((vm.isoMin * (vm.isoMax.toFloat() / vm.isoMin).pow(v)).roundToInt())
                        }
                    }
                }
            }
            ProParam.SHUTTER -> {
                if (!vm.manualSensor) Text("  هذه الكاميرا لا تدعم التحكم اليدوي بالغالق", color = Color.Gray, fontSize = 12.sp)
                else {
                    val stops = CameraViewModel.shutterStops.filter { it in vm.expMin..vm.expMax }.ifEmpty { listOf(vm.exposureNs) }
                    val idx = stops.indexOfFirst { it >= vm.exposureNs }.let { if (it < 0) stops.lastIndex else it }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Chip("تلقائي", !vm.shutterManual, Modifier.padding(start = 8.dp)) { vm.setShutterAuto() }
                        LabeledSlider("السرعة", idx.toFloat(), 0f..stops.lastIndex.coerceAtLeast(1).toFloat(), CameraViewModel.shutterLabel(vm.exposureNs)) { v ->
                            vm.setShutterValue(stops[v.roundToInt().coerceIn(0, stops.lastIndex)])
                        }
                    }
                }
            }
            ProParam.FOCUS -> {
                if (vm.minFocus <= 0f) Text("  العدسة ذات تركيز ثابت", color = Color.Gray, fontSize = 12.sp)
                else Row(verticalAlignment = Alignment.CenterVertically) {
                    Chip("تلقائي AF", !vm.focusManual, Modifier.padding(start = 8.dp)) { vm.setFocusAuto() }
                    LabeledSlider("المسافة", vm.focusDist, 0f..vm.minFocus, focusLabel(vm.focusDist)) { vm.setFocusValue(it) }
                }
            }
            ProParam.WB -> ChipRow {
                listOf(
                    CaptureRequest.CONTROL_AWB_MODE_AUTO to "تلقائي",
                    CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT to "☀️ شمس",
                    CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT to "☁️ غائم",
                    CaptureRequest.CONTROL_AWB_MODE_SHADE to "🌳 ظل",
                    CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT to "💡 مصباح",
                    CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT to "🔦 فلورسنت",
                    CaptureRequest.CONTROL_AWB_MODE_TWILIGHT to "🌆 غسق",
                ).forEach { (m, l) -> Chip(l, vm.awb == m) { vm.setWb(m) } }
            }
            ProParam.EV -> {
                if (vm.evMax > vm.evMin) {
                    LabeledSlider("تعويض", vm.evIndex.toFloat(), vm.evMin.toFloat()..vm.evMax.toFloat(),
                        String.format(Locale.US, "%+.1f", vm.evIndex * vm.evStep)) { vm.setEv(it.roundToInt()) }
                }
            }
            ProParam.MORE -> ChipRow {
                Chip("تقليل الضوضاء", vm.noiseReduction) { vm.toggleNr() }
                Chip("حدة الحواف", vm.edgeEnhance) { vm.toggleEdge() }
                Chip("المدرج التكراري", vm.showHistogram) { vm.toggleHistogram() }
            }
        }
        ChipRow {
            ProParam.values().forEach { p -> Chip(p.label, p == param) { onParam(p) } }
        }
    }
}


@Composable
private fun SwitchLine(title: String, checked: Boolean, onToggle: () -> Unit) {
    com.almayemen.camera.ui.SwitchRow(title, checked) { onToggle() }
}

/** شبكة الأدوات المرتبة */
@Composable
private fun ToolsGrid(
    vm: CameraViewModel,
    s: com.almayemen.camera.data.AppSettings,
    open: (Tool) -> Unit,
    onDocs: () -> Unit,
    onPickToEdit: () -> Unit,
    onCompress: () -> Unit,
    onShare: () -> Unit,
) {
    data class T(val icon: String, val label: String, val active: Boolean, val action: () -> Unit)
    val capture = listOf(
        T("🎨", "فلاتر وأوضاع", vm.filterId != "none" || !vm.adj.isNeutral) { open(Tool.FILTERS) },
        T("🔤", "نصوص", s.cameraTexts.isNotEmpty()) { open(Tool.TEXTS) },
        T("📅", "ختم التاريخ", s.stampEnabled) { open(Tool.STAMP) },
        T("🧠", "ذكاء", vm.smileShutter || vm.aiScene || s.aiAutoEnhance) { open(Tool.AI) },
        T("✨", "HDR وليلي", vm.extension != ExtensionMode.NONE) { open(Tool.EXT) },
        T("📐", "العرض والحجم", s.grid || s.wideAspect || s.under1Mb) { open(Tool.VIEW) },
    )
    val more = buildList {
        add(T("📄", "مستندات ونصوص", false, onDocs))
        add(T("🖼", "تعديل صورة", false, onPickToEdit))
        add(T("🗜", "ضغط الحجم", false, onCompress))
        if (vm.lastUri != null) add(T("📤", "مشاركة آخر لقطة", false, onShare))
    }
    @Composable
    fun Section(title: String, items: List<T>) {
        Text(title, color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(start = 14.dp, top = 4.dp))
        items.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { t ->
                    Column(
                        Modifier.weight(1f).padding(4.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (t.active) Accent.copy(alpha = 0.25f) else Color(0x22FFFFFF))
                            .clickable { t.action() }.padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(t.icon, fontSize = 22.sp)
                        Text(t.label, color = if (t.active) Accent else Color.White, fontSize = 11.sp, maxLines = 1)
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    Section("التصوير", capture)
    Section("أدوات أخرى", more)
}

/** شارات صغيرة تبين الميزات المفعّلة عند إخفاء الأدوات */
@Composable
private fun ActiveBadges(vm: CameraViewModel, s: com.almayemen.camera.data.AppSettings, modifier: Modifier, open: (Tool) -> Unit) {
    val items = buildList {
        if (vm.filterId != "none") add("🎨 " + Filters.byId(vm.filterId).name to Tool.FILTERS)
        if (s.stampEnabled) add("📅 ختم" to Tool.STAMP)
        if (s.under1Mb) add("📦 أقل من 1MB" to Tool.VIEW)
        if (s.cameraTexts.isNotEmpty()) add("🔤 ${s.cameraTexts.size}" to Tool.TEXTS)
        if (vm.smileShutter) add("😊" to Tool.AI)
        if (vm.extension != ExtensionMode.NONE) add("✨ " + (vm.availableExt.firstOrNull { it.mode == vm.extension }?.label ?: "") to Tool.EXT)
    }
    if (items.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { (label, t) ->
            Text(
                label, color = Color.White, fontSize = 11.sp,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0x88000000))
                    .clickable { open(t) }.padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}
