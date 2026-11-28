package com.almayemen.camera.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.almayemen.camera.data.AppSettings
import com.almayemen.camera.imaging.OverlayRenderer
import com.almayemen.camera.imaging.TextLayer

val Accent = Color(0xFFFFB300)
val Panel = Color(0xCC111418)

@Composable
fun AlmaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = Color.Black,
            secondary = Color(0xFF4FC3F7),
            background = Color.Black,
            surface = Color(0xFF15191E),
        )
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { content() }
    }
}

/** زر صغير بشكل رقاقة */
@Composable
fun Chip(text: String, selected: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Accent else Color(0x33FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = if (selected) Color.Black else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ChipRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onChange: (Float) -> Unit,
) {
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 13.sp, modifier = Modifier.width(86.dp))
        Slider(value = value, onValueChange = onChange, valueRange = range, enabled = enabled, modifier = Modifier.weight(1f))
        Text(valueText, color = Accent, fontSize = 12.sp, modifier = Modifier.width(56.dp), textAlign = TextAlign.Center)
    }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp)
            if (subtitle != null) Text(subtitle, color = Color(0xFF9AA4AE), fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** يرسم النصوص والختم فوق المعاينة بنفس طريقة رسمها في الملف النهائي */
@Composable
fun OverlayCanvas(texts: List<TextLayer>, stampLines: List<String>, settings: AppSettings, selectedId: Long? = null) {
    Canvas(Modifier.fillMaxSize()) {
        drawIntoCanvas { c ->
            OverlayRenderer.drawAll(c.nativeCanvas, size.width, size.height, texts, stampLines, settings)
            if (selectedId != null) {
                texts.firstOrNull { it.id == selectedId }?.let { l ->
                    val r = OverlayRenderer.layerBounds(size.width, size.height, l)
                    val p = android.graphics.Paint().apply {
                        style = android.graphics.Paint.Style.STROKE
                        strokeWidth = 3f
                        color = android.graphics.Color.rgb(255, 179, 0)
                        pathEffect = android.graphics.DashPathEffect(floatArrayOf(14f, 10f), 0f)
                    }
                    c.nativeCanvas.drawRoundRect(r, 12f, 12f, p)
                }
            }
        }
    }
}

/**
 * طبقة تحريك النصوص: إصبع واحد للتحريك، إصبعان للتكبير/التصغير،
 * لمستان للتعديل. تحترم تثبيت المكان والحجم.
 */
@Composable
fun TextDragLayer(
    texts: List<TextLayer>,
    onSelect: (Long?) -> Unit,
    onMove: (Long, Float, Float) -> Unit,
    onDoubleTap: (Long) -> Unit = {},
    onResize: (Long, Float) -> Unit = { _, _ -> },
) {
    val current by rememberUpdatedState(texts)
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { pos ->
                        current.lastOrNull {
                            OverlayRenderer.layerBounds(size.width.toFloat(), size.height.toFloat(), it).contains(pos.x, pos.y)
                        }?.let { onDoubleTap(it.id) }
                    }
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val hit = current.lastOrNull { OverlayRenderer.layerBounds(w, h, it).contains(down.position.x, down.position.y) }
                    onSelect(hit?.id)
                    if (hit == null) return@awaitEachGesture
                    val id = hit.id
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) break
                        val layer = current.firstOrNull { it.id == id } ?: break
                        val pan = event.calculatePan()
                        val zoom = event.calculateZoom()
                        if (!layer.lockPos && (pan.x != 0f || pan.y != 0f)) onMove(id, pan.x / w, pan.y / h)
                        if (!layer.lockSize && zoom != 1f) onResize(id, zoom)
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                }
            }
    )
}

val palette = listOf(
    0xFFFFFFFF, 0xFF000000, 0xFFFFB300, 0xFFFF8F00, 0xFFE53935, 0xFFD81B60,
    0xFF8E24AA, 0xFF3949AB, 0xFF039BE5, 0xFF00ACC1, 0xFF43A047, 0xFFC0CA33, 0xFFFDD835, 0xFF6D4C41,
).map { it.toInt() }

@Composable
fun ColorPicker(selected: Int, onPick: (Int) -> Unit) {
    LazyRow(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(palette) { c ->
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color(c))
                    .border(if (c == selected) 3.dp else 1.dp, if (c == selected) Accent else Color.Gray, CircleShape)
                    .clickable { onPick(c) }
            )
        }
    }
}

/** نافذة إضافة/تعديل نص */
@Composable
fun TextInputDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(value = value, onValueChange = { value = it }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Text("يمكنك كتابة عدة أسطر. اسحب النص لتحريكه، والمس مرتين لتعديله.", fontSize = 12.sp, color = Color.Gray)
            }
        },
        confirmButton = { TextButton(onClick = { onDone(value) }) { Text("تم") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

/** أدوات تحرير طبقة النص المحددة */
@Composable
fun TextLayerControls(layer: TextLayer, onChange: (TextLayer) -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        ChipRow {
            Chip(if (layer.lockPos) "📌 المكان مثبّت" else "📍 تثبيت المكان", layer.lockPos) { onChange(layer.copy(lockPos = !layer.lockPos)) }
            Chip(if (layer.lockSize) "🔒 الحجم مثبّت" else "🔓 تثبيت الحجم", layer.lockSize) { onChange(layer.copy(lockSize = !layer.lockSize)) }
            Chip("✏️ تعديل") { onEdit() }
            Chip("🗑 حذف") { onDelete() }
        }
        if (!layer.lockPos) ChipRow {
            Text("المكان:", color = Color.Gray, fontSize = 12.sp)
            listOf("أعلى" to 0.1f, "وسط" to 0.5f, "أسفل" to 0.88f).forEach { (l, y) -> Chip(l) { onChange(layer.copy(y = y)) } }
            listOf("يمين" to 0.8f, "منتصف" to 0.5f, "يسار" to 0.2f).forEach { (l, x) -> Chip(l) { onChange(layer.copy(x = x)) } }
        }
        LabeledSlider(
            if (layer.lockSize) "الحجم 🔒" else "الحجم", layer.size, 0.02f..0.25f, "${(layer.size * 100).toInt()}",
            enabled = !layer.lockSize
        ) { onChange(layer.copy(size = it)) }
        ChipRow {
            Chip("عريض", layer.bold) { onChange(layer.copy(bold = !layer.bold)) }
            Chip("خلفية", layer.background) { onChange(layer.copy(background = !layer.background)) }
            Chip("ظل", layer.shadow) { onChange(layer.copy(shadow = !layer.shadow)) }
            Chip("حدود", layer.outline) { onChange(layer.copy(outline = !layer.outline)) }
        }
        ColorPicker(layer.color) { onChange(layer.copy(color = it)) }
    }
}

@Composable
fun SectionTitle(t: String) {
    Text(t, color = Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 6.dp))
}
