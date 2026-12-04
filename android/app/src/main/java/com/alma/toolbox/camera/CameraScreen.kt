package com.alma.toolbox.camera

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.location.Geocoder
import android.location.LocationManager
import android.media.MediaActionSound
import android.net.Uri
import android.os.Build
import android.view.OrientationEventListener
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.alma.toolbox.core.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private val Dark = Color(0xFF0E0E12)

@Composable
fun CameraScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var s by remember { mutableStateOf(Stamps.load(ctx)) }
    fun set(n: CamSettings) { s = n; Stamps.save(ctx, n) }
    var hasCam by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCam = it }
    var location by remember { mutableStateOf("") }
    val locPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) scope.launch { location = fetchLocation(ctx) } }
    val needLoc = s.stamps.any { it.kind == "location" }
    LaunchedEffect(Unit) { if (!hasCam) camPerm.launch(Manifest.permission.CAMERA) }
    LaunchedEffect(needLoc) {
        if (!needLoc) return@LaunchedEffect
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) location = fetchLocation(ctx)
        else locPerm.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }
    var edit by remember { mutableStateOf<Bitmap?>(null) }
    var stampsOpen by remember { mutableStateOf(false) }
    var lastUri by remember { mutableStateOf<Uri?>(null) }
    var lastThumb by remember { mutableStateOf<Bitmap?>(null) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) scope.launch { edit = withContext(Dispatchers.IO) { loadPhoto(ctx, u) } ?: run { Toast.makeText(ctx, "تعذر فتح الصورة", Toast.LENGTH_SHORT).show(); null } }
    }
    fun saved(uri: Uri, thumb: Bitmap) { lastUri = uri; lastThumb = thumb; Toast.makeText(ctx, "حُفظت في الصور ← حقيبة الما ✓", Toast.LENGTH_SHORT).show() }

    DisposableEffect(Unit) {
        val act = ctx as? Activity
        val old = act?.requestedOrientation
        act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { if (old != null) act.requestedOrientation = old }
    }
    BackHandler(edit != null) { edit = null }

    Surface(Modifier.fillMaxSize(), color = Dark, contentColor = Color.White) {
        val e = edit
        when {
            e != null -> PhotoEditor(e, s, location, ::set, onStamps = { stampsOpen = true }, onClose = { edit = null }) { uri, thumb -> saved(uri, thumb); edit = null }
            !hasCam -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("📷", fontSize = 56.sp)
                Text("امنح إذن الكاميرا للتصوير", fontSize = 18.sp)
                Button(onClick = { camPerm.launch(Manifest.permission.CAMERA) }) { Text("منح الإذن") }
                TextButton(onClick = { gallery.launch("image/*") }) { Text("🖼 تعديل صورة من المعرض", color = Color.White) }
                TextButton(onClick = onBack) { Text("رجوع", color = Color.White) }
            }
            else -> CameraView(s, location, ::set, lastThumb, onBack = onBack, onStamps = { stampsOpen = true }, onGallery = { gallery.launch("image/*") },
                onOpenLast = { lastUri?.let { u -> runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(u, "image/jpeg").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } } },
                onSaved = ::saved)
        }
    }
    if (stampsOpen) StampsDialog(s, ::set) { stampsOpen = false }
}

// ======================= camera =======================
private suspend fun provider(ctx: Context): ProcessCameraProvider = suspendCancellableCoroutine { c ->
    val f = ProcessCameraProvider.getInstance(ctx)
    f.addListener({ c.resume(f.get()) }, ContextCompat.getMainExecutor(ctx))
}

private fun selector(aspect: String) = ResolutionSelector.Builder().setAspectRatioStrategy(
    if (aspect == "16:9") AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY else AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()

private val extNames = mapOf(ExtensionMode.NONE to "عادي", ExtensionMode.NIGHT to "🌙 ليلي", ExtensionMode.HDR to "HDR", ExtensionMode.AUTO to "تلقائي",
    ExtensionMode.BOKEH to "بورتريه", ExtensionMode.FACE_RETOUCH to "تنعيم")

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun CameraView(
    s: CamSettings, location: String, set: (CamSettings) -> Unit, lastThumb: Bitmap?,
    onBack: () -> Unit, onStamps: () -> Unit, onGallery: () -> Unit, onOpenLast: () -> Unit, onSaved: (Uri, Bitmap) -> Unit,
) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val previewView = remember { PreviewView(ctx).apply {
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE // a TextureView, so the colour filter can be applied live
        scaleType = PreviewView.ScaleType.FIT_CENTER
    } }
    var front by remember { mutableStateOf(false) }
    var ext by remember { mutableIntStateOf(ExtensionMode.NONE) }
    var exts by remember { mutableStateOf(listOf(ExtensionMode.NONE)) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var busy by remember { mutableStateOf(false) }
    var countdown by remember { mutableIntStateOf(0) }
    var focusAt by remember { mutableStateOf<Offset?>(null) }
    var panel by remember { mutableStateOf("looks") } // looks | adjust
    val capture = remember(s.aspect, front, ext) {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).setResolutionSelector(selector(s.aspect)).build()
    }
    LaunchedEffect(s.flash, capture) {
        capture.flashMode = when (s.flash) { "on" -> ImageCapture.FLASH_MODE_ON; "auto" -> ImageCapture.FLASH_MODE_AUTO; else -> ImageCapture.FLASH_MODE_OFF }
    }
    LaunchedEffect(capture) {
        val p = provider(ctx)
        val base = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val em = runCatching { withContext(Dispatchers.IO) { ExtensionsManager.getInstanceAsync(ctx, p).get() } }.getOrNull()
        exts = listOf(ExtensionMode.NONE) + listOf(ExtensionMode.NIGHT, ExtensionMode.HDR, ExtensionMode.AUTO, ExtensionMode.BOKEH, ExtensionMode.FACE_RETOUCH)
            .filter { m -> runCatching { em?.isExtensionAvailable(base, m) == true }.getOrDefault(false) }
        val sel = if (ext != ExtensionMode.NONE && em != null && runCatching { em.isExtensionAvailable(base, ext) }.getOrDefault(false))
            em.getExtensionEnabledCameraSelector(base, ext) else base
        val preview = Preview.Builder().setResolutionSelector(selector(s.aspect)).build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
        runCatching {
            p.unbindAll()
            camera = p.bindToLifecycle(owner, sel, preview, capture)
        }.onFailure { Toast.makeText(ctx, "تعذر تشغيل الكاميرا: ${it.message}", Toast.LENGTH_LONG).show() }
    }
    DisposableEffect(Unit) {
        val l = object : OrientationEventListener(ctx) {
            override fun onOrientationChanged(o: Int) {
                if (o == ORIENTATION_UNKNOWN) return
                capture.targetRotation = when (o) { in 45 until 135 -> Surface.ROTATION_270; in 135 until 225 -> Surface.ROTATION_180; in 225 until 315 -> Surface.ROTATION_90; else -> Surface.ROTATION_0 }
            }
        }
        l.enable()
        onDispose { l.disable(); runCatching { ProcessCameraProvider.getInstance(ctx).get().unbindAll() } }
    }
    // live colour filter on the preview's TextureView
    val m = remember(s.look, s.adjust) { Looks.matrix(Looks.byId(s.look), s.adjust) }
    LaunchedEffect(m, camera) {
        repeat(25) {
            val tv = (0 until previewView.childCount).map { previewView.getChildAt(it) }.firstOrNull { it is TextureView } as TextureView?
            if (tv != null) { tv.setLayerPaint(Paint().apply { colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(m)) }); return@LaunchedEffect }
            delay(120)
        }
    }

    fun shoot() {
        if (busy) return
        busy = true
        scope.launch {
            for (i in s.timer downTo 1) { countdown = i; delay(1000) }
            countdown = 0
            runCatching { MediaActionSound().play(MediaActionSound.SHUTTER_CLICK) }
            capture.takePicture(Executors.newSingleThreadExecutor(), object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(img: ImageProxy) {
                    val r = runCatching {
                        val rot = img.imageInfo.rotationDegrees
                        var b = img.toBitmap()
                        img.close()
                        if (rot != 0) b = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(rot.toFloat()) }, true)
                        if (s.aspect == "1:1") { val side = min(b.width, b.height); b = Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side) }
                        val out = Stamps.process(b, s, StampValues.now(ctx, location))
                        b.recycle()
                        val uri = Stamps.saveToGallery(ctx, out)
                        val th = Bitmap.createScaledBitmap(out, 160, 160 * out.height / out.width, true)
                        out.recycle()
                        uri to th
                    }
                    scope.launch { busy = false; r.onSuccess { (u, t) -> onSaved(u, t) }.onFailure { Toast.makeText(ctx, "تعذر حفظ الصورة", Toast.LENGTH_SHORT).show() } }
                }
                override fun onError(e: ImageCaptureException) { scope.launch { busy = false; Toast.makeText(ctx, "تعذر التصوير", Toast.LENGTH_SHORT).show() } }
            })
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        // top bar
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TopIcon("✕") { onBack() }
            TopIcon(when (s.flash) { "on" -> "⚡"; "auto" -> "⚡A"; else -> "⚡✕" }) { set(s.copy(flash = when (s.flash) { "off" -> "auto"; "auto" -> "on"; else -> "off" })) }
            TopIcon(if (s.timer == 0) "⏱" else "⏱${s.timer}") { set(s.copy(timer = when (s.timer) { 0 -> 3; 3 -> 10; else -> 0 })) }
            TopIcon(if (s.grid) "▦" else "▢") { set(s.copy(grid = !s.grid)) }
            TopIcon(s.aspect) { set(s.copy(aspect = when (s.aspect) { "4:3" -> "16:9"; "16:9" -> "1:1"; else -> "4:3" })) }
            TopIcon(if (s.auto) "✨" else "✨✕") { set(s.copy(auto = !s.auto)); Toast.makeText(ctx, if (!s.auto) "التحسين التلقائي يعمل عند الالتقاط" else "التحسين التلقائي متوقف", Toast.LENGTH_SHORT).show() }
        }
        if (exts.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            exts.forEach { x -> Chip(extNames[x] ?: "", ext == x) { ext = x } }
        }
        // preview
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxWidth().aspectRatio(if (s.aspect == "16:9") 9f / 16f else 3f / 4f)) {
                AndroidView({ previewView }, Modifier.fillMaxSize())
                VignetteLayer(Looks.byId(s.look).vignette + s.adjust.vignette)
                // gestures: drag stamps, tap to focus, pinch to zoom
                StampsLayer(s, location, set, square = s.aspect == "1:1", onTapStamp = onStamps,
                    modifier = Modifier.fillMaxSize()
                        .pointerInput(camera) { detectTapGestures { p ->
                            camera?.let { c ->
                                val pt = previewView.meteringPointFactory.createPoint(p.x, p.y)
                                c.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(pt).build())
                                focusAt = p
                            }
                        } }
                        .pointerInput(camera) { detectTransformGestures { _, _, zoom, _ ->
                            camera?.let { c -> val z = c.cameraInfo.zoomState.value; if (z != null) c.cameraControl.setZoomRatio((z.zoomRatio * zoom).coerceIn(z.minZoomRatio, z.maxZoomRatio)) }
                        } })
                if (s.grid) GridLayer()
                if (s.aspect == "1:1") SquareMask()
                focusAt?.let { f ->
                    LaunchedEffect(f) { delay(900); focusAt = null }
                    Canvas(Modifier.fillMaxSize()) { drawCircle(Color.White, 60f, f, style = androidx.compose.ui.graphics.drawscope.Stroke(4f)) }
                }
                if (countdown > 0) Text("$countdown", Modifier.align(Alignment.Center), fontSize = 96.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
        // exposure
        camera?.let { c ->
            val st = c.cameraInfo.exposureState
            if (st.isExposureCompensationSupported) {
                var ev by remember(c) { mutableFloatStateOf(st.exposureCompensationIndex.toFloat()) }
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("☀", fontSize = 18.sp)
                    Slider(ev, { ev = it; c.cameraControl.setExposureCompensationIndex(it.toInt()) },
                        valueRange = st.exposureCompensationRange.lower.toFloat()..st.exposureCompensationRange.upper.toFloat(), modifier = Modifier.weight(1f))
                }
            }
        }
        // looks / adjust
        Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("🎨 الفلاتر", panel == "looks") { panel = "looks" }
            Chip("🎚 الضبط", panel == "adjust") { panel = "adjust" }
            Chip("✏️ الكتابة والتاريخ (${s.stamps.size})", false) { onStamps() }
        }
        if (panel == "looks") LooksStrip(s, set) else AdjustPanel(s, set, Modifier.heightIn(max = 170.dp))
        // shutter row
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(Color.DarkGray).clickable { if (lastThumb != null) onOpenLast() else onGallery() },
                contentAlignment = Alignment.Center) {
                if (lastThumb != null) Image(lastThumb.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Text("🖼", fontSize = 24.sp)
            }
            Box(Modifier.size(78.dp).clip(CircleShape).border(5.dp, Color.White, CircleShape).padding(8.dp).clip(CircleShape)
                .background(if (busy) Color.Gray else Color.White).clickable(enabled = !busy) { shoot() })
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                TopIcon("🔄") { front = !front; ext = ExtensionMode.NONE }
                Text("تعديل صورة", Modifier.clickable { onGallery() }, fontSize = 11.sp)
            }
        }
    }
}

@Composable private fun TopIcon(t: String, onClick: () -> Unit) =
    Box(Modifier.size(46.dp).clip(CircleShape).clickable { onClick() }, contentAlignment = Alignment.Center) { Text(t, fontSize = 18.sp, color = Color.White) }

@Composable private fun Chip(t: String, on: Boolean, onClick: () -> Unit) =
    Text(t, Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) Color(0xFF6C5CE7) else Color(0x33FFFFFF)).clickable { onClick() }.padding(horizontal = 12.dp, vertical = 6.dp),
        color = Color.White, fontSize = 13.sp)

@Composable
internal fun LooksStrip(s: CamSettings, set: (CamSettings) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Looks.all.forEach { l ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { set(s.copy(look = l.id)) }) {
                // a small colour sample of the look
                val cm = androidx.compose.ui.graphics.ColorMatrix(l.m)
                Box(Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).border(if (s.look == l.id) 3.dp else 0.dp, Color(0xFF6C5CE7), RoundedCornerShape(10.dp))) {
                    Image(remember { sampleBitmap() }.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = ColorFilter.colorMatrix(cm))
                }
                Text(l.name, fontSize = 11.sp, color = if (s.look == l.id) Color(0xFFB9AFFF) else Color.White)
            }
        }
    }
}

/** A tiny built-in scene (sky, sun, skin, grass) to show what each look does. */
private var sample: Bitmap? = null
private fun sampleBitmap(): Bitmap = sample ?: Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).also { b ->
    val c = android.graphics.Canvas(b)
    c.drawColor(0xFF6EB6F5.toInt())
    c.drawRect(0f, 30f, 48f, 48f, Paint().apply { color = 0xFF5DAA4A.toInt() })
    c.drawCircle(34f, 14f, 7f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFC83D.toInt() })
    c.drawCircle(14f, 26f, 9f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE7B08A.toInt() })
    sample = b
}

@Composable
internal fun AdjustPanel(s: CamSettings, set: (CamSettings) -> Unit, modifier: Modifier = Modifier) {
    val a = s.adjust
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
        @Composable fun row(label: String, v: Float, range: ClosedFloatingPointRange<Float>, f: (Float) -> Adjust) = Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.width(70.dp), fontSize = 12.sp)
            Slider(v, { set(s.copy(adjust = f(it))) }, valueRange = range, modifier = Modifier.weight(1f).height(32.dp))
        }
        row("الإضاءة", a.brightness, -1f..1f) { a.copy(brightness = it) }
        row("التباين", a.contrast, 0.5f..1.6f) { a.copy(contrast = it) }
        row("التشبع", a.saturation, 0f..2f) { a.copy(saturation = it) }
        row("الدفء", a.warmth, -1f..1f) { a.copy(warmth = it) }
        row("الإطار", a.vignette, 0f..1f) { a.copy(vignette = it) }
        TextButton(onClick = { set(s.copy(adjust = Adjust())) }) { Text("إعادة الضبط", color = Color.White) }
    }
}

@Composable internal fun VignetteLayer(v: Float) {
    if (v <= 0.01f) return
    Canvas(Modifier.fillMaxSize()) {
        val r = sqrt(size.width * size.width + size.height * size.height) / 2
        drawRect(Brush.radialGradient(0f to Color.Transparent, 0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = (v.coerceAtMost(1f) * 0.78f)), radius = r))
    }
}

@Composable internal fun GridLayer() = Canvas(Modifier.fillMaxSize()) {
    val c = Color.White.copy(alpha = .45f)
    for (i in 1..2) {
        drawLine(c, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 2f)
        drawLine(c, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 2f)
    }
}

@Composable private fun SquareMask() = Canvas(Modifier.fillMaxSize()) {
    val side = min(size.width, size.height); val top = (size.height - side) / 2
    drawRect(Color.Black.copy(alpha = .7f), Offset.Zero, androidx.compose.ui.geometry.Size(size.width, top))
    drawRect(Color.Black.copy(alpha = .7f), Offset(0f, top + side), androidx.compose.ui.geometry.Size(size.width, top))
}

/** Draws the stamps exactly as they will be on the photo, and lets you drag them. */
@Composable
internal fun StampsLayer(s: CamSettings, location: String, set: (CamSettings) -> Unit, square: Boolean, onTapStamp: () -> Unit, modifier: Modifier) {
    val ctx = LocalContext.current
    var bounds by remember { mutableStateOf<Map<Long, RectF>>(emptyMap()) }
    var area by remember { mutableStateOf(RectF()) }
    var live by remember { mutableStateOf(s.stamps) }
    LaunchedEffect(s.stamps) { live = s.stamps }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); tick++ } } // keep the time stamp current
    val values = remember(location, tick) { StampValues.now(ctx, location) }
    Canvas(modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val p = Offset(down.position.x - area.left, down.position.y - area.top)
            val id = bounds.entries.lastOrNull { it.value.contains(p.x, p.y) }?.key ?: return@awaitEachGesture
            down.consume()
            var moved = 0f
            drag(down.id) { ch ->
                val d = ch.positionChange(); moved += kotlin.math.abs(d.x) + kotlin.math.abs(d.y); ch.consume()
                live = live.map { if (it.id == id) it.copy(x = (it.x + d.x / area.width()).coerceIn(0.02f, 0.98f), y = (it.y + d.y / area.height()).coerceIn(0.02f, 0.98f)) else it }
            }
            if (moved < 12f) onTapStamp() else set(s.copy(stamps = live))
        }
    }) {
        val side = min(size.width, size.height)
        area = if (square) RectF(0f, (size.height - side) / 2, size.width, (size.height + side) / 2) else RectF(0f, 0f, size.width, size.height)
        drawIntoCanvas { c ->
            c.nativeCanvas.save(); c.nativeCanvas.translate(area.left, area.top)
            bounds = Stamps.draw(c.nativeCanvas, area.width(), area.height(), live, values)
            c.nativeCanvas.restore()
        }
    }
}

// ======================= edit a photo from the gallery =======================
private fun loadPhoto(ctx: Context, u: Uri): Bitmap? = runCatching {
    val cr = ctx.contentResolver
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    cr.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, o) }
    var sample = 1
    while (max(o.outWidth, o.outHeight) / sample > 4096) sample *= 2
    val b = cr.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }!!
    val rot = runCatching { cr.openInputStream(u)!!.use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) } }
        .getOrDefault(1).let { when (it) { 6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f } }
    if (rot == 0f) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(rot) }, true)
}.getOrNull()

@Composable
private fun PhotoEditor(src: Bitmap, s: CamSettings, location: String, set: (CamSettings) -> Unit, onStamps: () -> Unit, onClose: () -> Unit, onSaved: (Uri, Bitmap) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var panel by remember { mutableStateOf("looks") }
    var busy by remember { mutableStateOf(false) }
    val img = remember(src) { src.asImageBitmap() }
    val autoM = remember(src) { Looks.autoLevels(Stamps.histogram(src)) }
    val m = remember(s.look, s.adjust, s.auto) {
        var x = Looks.matrix(Looks.byId(s.look), s.adjust)
        if (s.auto && autoM.first != 1f) x = Looks.concat(Looks.scale(autoM.first, autoM.first, autoM.first, autoM.second), x)
        x
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TopIcon("✕") { onClose() }
            Text("تعديل الصورة", Modifier.weight(1f), fontWeight = FontWeight.Bold)
            TopIcon(if (s.auto) "✨" else "✨✕") { set(s.copy(auto = !s.auto)) }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val ratio = src.width.toFloat() / src.height
            val w = min(maxWidth.value, maxHeight.value * ratio)
            Box(Modifier.size(w.dp, (w / ratio).dp)) {
                Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, colorFilter = ColorFilter.colorMatrix(androidx.compose.ui.graphics.ColorMatrix(m)))
                VignetteLayer(Looks.byId(s.look).vignette + s.adjust.vignette)
                StampsLayer(s, location, set, square = false, onTapStamp = onStamps, modifier = Modifier.fillMaxSize())
            }
            if (busy) CircularProgressIndicator()
        }
        Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("🎨 الفلاتر", panel == "looks") { panel = "looks" }
            Chip("🎚 الضبط", panel == "adjust") { panel = "adjust" }
            Chip("✏️ الكتابة والتاريخ (${s.stamps.size})", false) { onStamps() }
        }
        if (panel == "looks") LooksStrip(s, set) else AdjustPanel(s, set, Modifier.heightIn(max = 170.dp))
        Button(onClick = {
            busy = true
            scope.launch {
                val r = withContext(Dispatchers.Default) { runCatching {
                    val out = Stamps.process(src, s, StampValues.now(ctx, location))
                    val uri = Stamps.saveToGallery(ctx, out)
                    uri to Bitmap.createScaledBitmap(out, 160, 160 * out.height / out.width, true)
                } }
                busy = false
                r.onSuccess { (u, t) -> onSaved(u, t) }.onFailure { Toast.makeText(ctx, "تعذر الحفظ", Toast.LENGTH_SHORT).show() }
            }
        }, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(16.dp).height(52.dp)) { Text("💾 حفظ نسخة في الصور") }
    }
}

// ======================= stamps & templates =======================
@Composable
internal fun StampsDialog(s: CamSettings, set: (CamSettings) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var tplName by remember { mutableStateOf("") }
    var logoFor by remember { mutableStateOf<Long?>(null) }
    val logoPick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        val id = logoFor ?: return@rememberLauncherForActivityResult
        if (u != null) Stamps.importLogo(ctx, u)?.let { path -> set(s.copy(stamps = s.stamps.map { if (it.id == id) it.copy(logo = path) else it })) }
        logoFor = null
    }
    fun upd(st: Stamp) = set(s.copy(stamps = s.stamps.map { if (it.id == st.id) st else it }))
    AlertDialog(onDismissRequest = onDismiss, title = { Text("الكتابة والتاريخ على الصور") }, text = {
        Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("إضافة:", fontWeight = FontWeight.Bold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                stampKinds.forEach { (k, l) ->
                    AssistChip(onClick = {
                        val y = (0.9f - 0.08f * s.stamps.size).coerceAtLeast(0.1f)
                        val st = Stamp(newId(), k, y = y, size = if (k == "logo") 0.05f else 0.045f, text = if (k == "text") "اكتب هنا" else "")
                        set(s.copy(stamps = s.stamps + st))
                        if (k == "logo") { logoFor = st.id; logoPick.launch("image/*") }
                    }, label = { Text(l) })
                }
            }
            s.stamps.forEach { st ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stampKinds.firstOrNull { it.first == st.kind }?.second ?: "", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            TextButton(onClick = { set(s.copy(stamps = s.stamps.filter { it.id != st.id })) }) { Text("حذف", color = MaterialTheme.colorScheme.error) }
                        }
                        if (st.kind == "logo") OutlinedButton(onClick = { logoFor = st.id; logoPick.launch("image/*") }) { Text(if (st.logo.isEmpty()) "اختيار الصورة" else "تغيير الصورة") }
                        else OutlinedTextField(st.text, { upd(st.copy(text = it)) }, label = { Text(if (st.kind == "text") "النص" else "كلمة قبله (اختياري)") }, modifier = Modifier.fillMaxWidth())
                        Text("الحجم", style = MaterialTheme.typography.labelSmall)
                        Slider(st.size, { upd(st.copy(size = it)) }, valueRange = 0.02f..0.12f)
                        if (st.kind != "logo") {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                stampColors.forEach { c ->
                                    Box(Modifier.size(28.dp).clip(CircleShape).background(Color(c))
                                        .border(if (st.color == c) 3.dp else 1.dp, if (st.color == c) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape)
                                        .clickable { upd(st.copy(color = c)) })
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(st.bg, { upd(st.copy(bg = it)) }); Text("خلفية")
                                Checkbox(st.bold, { upd(st.copy(bold = it)) }); Text("عريض")
                            }
                        }
                        Text("الشفافية", style = MaterialTheme.typography.labelSmall)
                        Slider(st.opacity, { upd(st.copy(opacity = it)) }, valueRange = 0.1f..1f)
                    }
                }
            }
            if (s.stamps.isNotEmpty()) Text("💡 اسحب أي كتابة على الشاشة لتغيير مكانها، والمس الكتابة لفتح هذه النافذة.", style = MaterialTheme.typography.bodySmall)
            HorizontalDivider()
            Text("القوالب", fontWeight = FontWeight.Bold)
            s.templates.forEach { t ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("📋 " + t.name, Modifier.weight(1f))
                    TextButton(onClick = { set(s.copy(stamps = t.stamps.map { it.copy(id = newId()) }, look = t.look, adjust = t.adjust)) }) { Text("تطبيق") }
                    TextButton(onClick = { set(s.copy(templates = s.templates - t)) }) { Text("✕") }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(tplName, { tplName = it }, placeholder = { Text("اسم القالب، مثلاً: صور العمل") }, singleLine = true, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    set(s.copy(templates = s.templates.filter { it.name != tplName.trim() } + CamTemplate(tplName.trim(), s.stamps, s.look, s.adjust))); tplName = ""
                }, enabled = tplName.isNotBlank()) { Text("حفظ") }
            }
            Text("القالب يحفظ الكتابات والفلتر والضبط الحالي.", style = MaterialTheme.typography.labelSmall)
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("تم") } })
}

// ======================= location =======================
@SuppressLint("MissingPermission")
private suspend fun fetchLocation(ctx: Context): String {
    val lm = ctx.getSystemService(LocationManager::class.java)
    val provider = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) } ?: return ""
    val loc = runCatching {
        lm.getLastKnownLocation(provider)?.takeIf { System.currentTimeMillis() - it.time < 10 * 60_000L } ?: suspendCancellableCoroutine { c ->
            if (Build.VERSION.SDK_INT >= 30) lm.getCurrentLocation(provider, null, ContextCompat.getMainExecutor(ctx)) { c.resume(it) }
            else @Suppress("DEPRECATION") lm.requestSingleUpdate(provider, { c.resume(it) }, android.os.Looper.getMainLooper())
        }
    }.getOrNull() ?: return ""
    val coords = String.format(java.util.Locale.US, "%.5f, %.5f", loc.latitude, loc.longitude)
    val place = withContext(Dispatchers.IO) {
        runCatching {
            @Suppress("DEPRECATION")
            Geocoder(ctx, java.util.Locale("ar")).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()?.let { a ->
                listOfNotNull(a.subLocality, a.locality, a.adminArea).distinct().joinToString("، ")
            }
        }.getOrNull()
    }
    return if (place.isNullOrBlank()) "📍 $coords" else "📍 $place\n$coords"
}
