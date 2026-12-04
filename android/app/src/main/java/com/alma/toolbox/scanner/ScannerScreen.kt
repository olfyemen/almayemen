package com.alma.toolbox.scanner

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PointF
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.alma.toolbox.ui.*
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.hypot

private sealed interface Step {
    data object List : Step
    data class Crop(val src: Bitmap) : Step
    data class Tune(val flat: Bitmap) : Step
}

@Composable
fun ScannerScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<Step>(Step.List) }
    val pages = remember { mutableStateListOf<File>() }
    var busy by remember { mutableStateOf(false) }
    var recent by remember { mutableStateOf(Scanner.recent(ctx)) }
    var saveAsk by remember { mutableStateOf(false) }
    val defName = remember { "مستند ${LocalDate.now()} ${LocalTime.now().toString().take(5).replace(':', '-')}" }

    fun open(uri: String) = runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), "application/pdf").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }.onFailure { Toast.makeText(ctx, "لا يوجد تطبيق لفتح PDF", Toast.LENGTH_SHORT).show() }
    fun share(uri: String) = ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("application/pdf")
        .putExtra(Intent.EXTRA_STREAM, Uri.parse(uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "مشاركة المستند"))
    fun saved(d: ScanDoc) { Scanner.addRecent(ctx, d); recent = Scanner.recent(ctx); Toast.makeText(ctx, "حُفظ في التنزيلات/حقيبة الما/المستندات الممسوحة ✓", Toast.LENGTH_LONG).show() }

    // ---- manual: camera / gallery ----
    val capFile = remember { File(Scanner.dir(ctx), "capture.jpg") }
    fun loadAndCrop(u: Uri) { busy = true; scope.launch {
        val b = withContext(Dispatchers.IO) { Scanner.load(ctx, u) }
        busy = false
        if (b != null) step = Step.Crop(b) else Toast.makeText(ctx, "تعذر فتح الصورة", Toast.LENGTH_SHORT).show()
    } }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) loadAndCrop(Uri.fromFile(capFile)) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> if (u != null) loadAndCrop(u) }
    fun shoot() = runCatching { camera.launch(FileProvider.getUriForFile(ctx, ctx.packageName + ".files", capFile)) }
        .onFailure { Toast.makeText(ctx, "تعذر فتح الكاميرا", Toast.LENGTH_SHORT).show() }
    // the app declares CAMERA, so Android requires it to be granted even for the system camera app
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) shoot() else Toast.makeText(ctx, "امنح إذن الكاميرا للمسح اليدوي", Toast.LENGTH_SHORT).show()
    }
    fun manual() {
        if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) shoot()
        else camPerm.launch(android.Manifest.permission.CAMERA)
    }

    // ---- automatic: Google's scanner (in Google Play services), falls back to manual ----
    val auto = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        if (r.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val res = GmsDocumentScanningResult.fromActivityResultIntent(r.data)
        val pdf = res?.pdf ?: return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val uri = withContext(Dispatchers.IO) { runCatching { Scanner.copyPdf(ctx, pdf.uri, defName) }.getOrNull() }
            busy = false
            if (uri != null) saved(ScanDoc(defName, uri, LocalDate.now().toString(), pdf.pageCount))
            else Toast.makeText(ctx, "تعذر الحفظ", Toast.LENGTH_SHORT).show()
        }
    }
    fun autoScan() {
        val act = ctx as? Activity
        if (act == null) { manual(); return }
        val opts = GmsDocumentScannerOptions.Builder().setGalleryImportAllowed(true).setPageLimit(30)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF).setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL).build()
        runCatching {
            GmsDocumentScanning.getClient(opts).getStartScanIntent(act)
                .addOnSuccessListener { auto.launch(IntentSenderRequest.Builder(it).build()) }
                .addOnFailureListener {
                    Toast.makeText(ctx, "الماسح التلقائي غير متوفر في هذا الهاتف، استعمل المسح اليدوي", Toast.LENGTH_LONG).show(); manual()
                }
        }.onFailure { manual() }
    }

    val s = step
    BackHandler(s != Step.List) { step = Step.List }
    ToolScaffold("📄 ماسح المستندات", if (s == Step.List) onBack else ({ step = Step.List })) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (s) {
                is Step.Crop -> CropStep(s.src, onRotate = { step = Step.Crop(Scanner.rotate(s.src, 90f)) }) { corners ->
                    busy = true; scope.launch {
                        val flat = withContext(Dispatchers.Default) { Scanner.warp(s.src, corners) }
                        busy = false; step = Step.Tune(flat)
                    }
                }
                is Step.Tune -> TuneStep(s.flat) { out ->
                    busy = true; scope.launch {
                        val f = withContext(Dispatchers.IO) { Scanner.savePage(ctx, out) }
                        pages.add(f); busy = false; step = Step.List
                    }
                }
                Step.List -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item {
                        SectionCard {
                            Button(onClick = { autoScan() }, modifier = Modifier.fillMaxWidth().height(54.dp)) { Text("📷 مسح تلقائي", fontSize = 17.sp) }
                            Text("يكتشف حواف الورقة وحده (من خدمات Google). إن لم يتوفر ينتقل إلى اليدوي.", style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { manual() }, modifier = Modifier.weight(1f)) { Text("✋ مسح يدوي") }
                                OutlinedButton(onClick = { gallery.launch("image/*") }, modifier = Modifier.weight(1f)) { Text("🖼 من الصور") }
                            }
                        }
                    }
                    if (pages.isNotEmpty()) item {
                        SectionCard(title = "الصفحات (${pages.size})") {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                pages.forEachIndexed { i, f -> PageThumb(f, i, pages.size,
                                    onLeft = { if (i > 0) { pages.removeAt(i).also { pages.add(i - 1, it) } } },
                                    onDelete = { pages.removeAt(i); f.delete() }) }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { manual() }, modifier = Modifier.weight(1f)) { Text("+ صفحة") }
                                Button(onClick = { saveAsk = true }, modifier = Modifier.weight(1f)) { Text("💾 حفظ PDF") }
                            }
                        }
                    }
                    if (recent.isNotEmpty()) item { Text("آخر المستندات", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) }
                    items(recent, key = { it.uri }) { d ->
                        SectionCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f).clickable { open(d.uri) }) {
                                    Text("📄 " + d.name, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    Text("${fmtDate(d.date)} · ${d.pages} صفحة", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline)
                                }
                                TextButton(onClick = { share(d.uri) }) { Text("مشاركة") }
                                TextButton(onClick = { Scanner.removeRecent(ctx, d.uri); recent = Scanner.recent(ctx) }) { Text("✕") }
                            }
                        }
                    }
                    if (recent.isEmpty() && pages.isEmpty()) item { EmptyState("📄", "صوّر أي ورقة لتصير PDF", "فاتورة، عقد، شهادة، بطاقة…") }
                }
            }
            if (busy) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
    if (saveAsk) {
        var name by remember { mutableStateOf(defName) }
        AlertDialog(onDismissRequest = { saveAsk = false }, title = { Text("حفظ المستند") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true) },
            confirmButton = { Button(onClick = {
                saveAsk = false; busy = true
                val list = pages.toList()
                scope.launch {
                    val uri = withContext(Dispatchers.IO) { runCatching { Scanner.buildPdf(ctx, list, name) }.getOrNull() }
                    busy = false
                    if (uri != null) {
                        saved(ScanDoc(Scanner.safeName(name), uri, LocalDate.now().toString(), list.size))
                        list.forEach { it.delete() }; pages.clear(); share(uri)
                    } else Toast.makeText(ctx, "تعذر الحفظ", Toast.LENGTH_SHORT).show()
                }
            }) { Text("حفظ ومشاركة") } },
            dismissButton = { TextButton(onClick = { saveAsk = false }) { Text("إلغاء") } })
    }
}

@Composable
private fun PageThumb(f: File, i: Int, n: Int, onLeft: () -> Unit, onDelete: () -> Unit) {
    val bmp by produceState<Bitmap?>(null, f) {
        value = withContext(Dispatchers.IO) { android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 }) }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(90.dp, 120.dp).clip(RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Text("${i + 1}", fontWeight = FontWeight.Bold)
        Row {
            if (i > 0) Text("→", Modifier.clickable { onLeft() }.padding(6.dp), fontSize = 18.sp)
            Text("🗑", Modifier.clickable { onDelete() }.padding(6.dp))
        }
    }
}

/** Drag the four corners onto the page's corners. */
@Composable
internal fun CropStep(src: Bitmap, onRotate: () -> Unit, onDone: (List<PointF>) -> Unit) {
    val img = remember(src) { src.asImageBitmap() }
    // normalised corners: tl, tr, br, bl
    var corners by remember(src) { mutableStateOf(listOf(Offset(.08f, .08f), Offset(.92f, .08f), Offset(.92f, .92f), Offset(.08f, .92f))) }
    var dragging by remember { mutableIntStateOf(-1) }
    val accent = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text("اسحب النقاط الأربع إلى زوايا الورقة", fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterHorizontally))
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp)) {
            val bw = constraints.maxWidth.toFloat(); val bh = constraints.maxHeight.toFloat()
            val fit = minOf(bw / src.width, bh / src.height)
            val iw = src.width * fit; val ih = src.height * fit
            val ox = (bw - iw) / 2; val oy = (bh - ih) / 2
            fun toScreen(o: Offset) = Offset(ox + o.x * iw, oy + o.y * ih)
            Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            Canvas(Modifier.fillMaxSize().pointerInput(src) {
                detectDragGestures(
                    onDragStart = { p ->
                        dragging = corners.indices.minByOrNull { val s = toScreen(corners[it]); hypot(s.x - p.x, s.y - p.y) }
                            ?.takeIf { val s = toScreen(corners[it]); hypot(s.x - p.x, s.y - p.y) < 160f } ?: -1
                    },
                    onDragEnd = { dragging = -1 }, onDragCancel = { dragging = -1 },
                ) { ch, d ->
                    ch.consume()
                    if (dragging >= 0) corners = corners.toMutableList().also { l ->
                        val c = l[dragging]
                        l[dragging] = Offset((c.x + d.x / iw).coerceIn(0f, 1f), (c.y + d.y / ih).coerceIn(0f, 1f))
                    }
                }
            }) {
                val pts = corners.map { toScreen(it) }
                val path = Path().apply { moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { lineTo(it.x, it.y) }; close() }
                drawPath(path, accent.copy(alpha = .18f))
                drawPath(path, accent, style = Stroke(5f))
                pts.forEachIndexed { i, p ->
                    drawCircle(Color.White, if (i == dragging) 34f else 26f, p)
                    drawCircle(accent, if (i == dragging) 34f else 26f, p, style = Stroke(6f))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onRotate, modifier = Modifier.weight(1f)) { Text("⟳ تدوير") }
            OutlinedButton(onClick = { corners = listOf(Offset(0f, 0f), Offset(1f, 0f), Offset(1f, 1f), Offset(0f, 1f)) }, modifier = Modifier.weight(1f)) { Text("الصورة كاملة") }
            Button(onClick = { onDone(corners.map { PointF(it.x, it.y) }) }, modifier = Modifier.weight(1f)) { Text("التالي") }
        }
    }
}

@Composable
private fun TuneStep(flat: Bitmap, onDone: (Bitmap) -> Unit) {
    var f by remember { mutableStateOf(Scanner.Filter.ENHANCE) }
    val preview by produceState<Bitmap?>(null, flat, f) {
        value = withContext(Dispatchers.Default) {
            // preview on a smaller copy, fast even for black & white
            val s = minOf(1f, 900f / maxOf(flat.width, flat.height))
            val small = if (s < 1f) Bitmap.createScaledBitmap(flat, (flat.width * s).toInt(), (flat.height * s).toInt(), true) else flat
            Scanner.filter(small, f)
        }
    }
    var working by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            preview?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) } ?: CircularProgressIndicator()
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Scanner.Filter.entries.forEach { x -> FilterChip(f == x, { f = x }, label = { Text(x.label) }) }
        }
        val scope = rememberCoroutineScope()
        Button(onClick = {
            working = true
            scope.launch { val out = withContext(Dispatchers.Default) { Scanner.filter(flat, f) }; onDone(out) }
        }, enabled = !working, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("✓ إضافة الصفحة") }
    }
}
