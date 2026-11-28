package com.almayemen.camera.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.almayemen.camera.data.DateFmt
import com.almayemen.camera.data.ImgFormat
import com.almayemen.camera.data.SettingsRepo
import com.almayemen.camera.data.SizePreset
import com.almayemen.camera.data.StampPos
import com.almayemen.camera.data.StampStyle
import com.almayemen.camera.data.VideoRes
import com.almayemen.camera.ui.Chip
import com.almayemen.camera.ui.ChipRow
import com.almayemen.camera.ui.ColorPicker
import com.almayemen.camera.ui.LabeledSlider
import com.almayemen.camera.ui.SectionTitle
import com.almayemen.camera.ui.SwitchRow
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(onBack: (rebind: Boolean) -> Unit, onAbout: () -> Unit, requestLocation: () -> Unit) {
    val s by SettingsRepo.state.collectAsState()
    val initial = remember { SettingsRepo.current }
    var kb by remember { mutableStateOf(if (s.photoTargetKb > 0) s.photoTargetKb.toString() else "") }
    val back = {
        val c = SettingsRepo.current
        onBack(
            c.videoRes != initial.videoRes || c.videoStabilize != initial.videoStabilize ||
                c.videoHdr != initial.videoHdr || c.wideAspect != initial.wideAspect
        )
    }
    androidx.activity.compose.BackHandler { back() }

    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Color.White) }
            Text("الإعدادات", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            androidx.compose.material3.OutlinedButton(
                onClick = onAbout,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            ) { Text("ℹ️ حول التطبيق · الإهداء · التحديثات") }
            SectionTitle("📅 ختم التاريخ")
            SwitchRow("تفعيل الختم على الصور والفيديو", s.stampEnabled) { v -> SettingsRepo.update { it.copy(stampEnabled = v) } }
            Text("صيغة التاريخ", color = Color.LightGray, modifier = Modifier.padding(horizontal = 16.dp))
            ChipRow { DateFmt.values().forEach { f -> Chip(f.label, s.stampFormat == f) { SettingsRepo.update { it.copy(stampFormat = f) } } } }
            SwitchRow("إضافة التاريخ الهجري", s.stampHijri, "حسب تقويم أم القرى") { v -> SettingsRepo.update { it.copy(stampHijri = v) } }
            SwitchRow("إضافة الموقع (العنوان)", s.stampLocation, "يحتاج إذن الموقع") { v ->
                if (v) requestLocation()
                SettingsRepo.update { it.copy(stampLocation = v) }
            }
            if (s.stampLocation) SwitchRow("إظهار الإحداثيات", s.stampCoords) { v -> SettingsRepo.update { it.copy(stampCoords = v) } }
            OutlinedTextField(
                value = s.stampCustom,
                onValueChange = { v -> SettingsRepo.update { it.copy(stampCustom = v.take(80)) } },
                label = { Text("سطر إضافي في الختم (اسم، مشروع، رقم…)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            )
            ChipRow { StampStyle.values().forEach { st -> Chip(st.label, s.stampStyle == st) { SettingsRepo.update { it.copy(stampStyle = st) } } } }
            ChipRow { StampPos.values().forEach { p -> Chip(p.label, s.stampPos == p) { SettingsRepo.update { it.copy(stampPos = p) } } } }
            LabeledSlider("حجم الختم", s.stampSize, 0.02f..0.08f, "${(s.stampSize * 1000).roundToInt()}") { v -> SettingsRepo.update { it.copy(stampSize = v) } }
            ColorPicker(s.stampColor) { c -> SettingsRepo.update { it.copy(stampColor = c) } }

            SectionTitle("📷 الصور")
            SwitchRow("📦 صور أقل من 1 ميجا بجودة ممتازة", s.under1Mb, "HEIC بأعلى جودة ممكنة ضمن الحجم (يتجاهل الإعدادات أدناه)") { v -> SettingsRepo.update { it.copy(under1Mb = v) } }
            Text("صيغة الحفظ", color = Color.LightGray, modifier = Modifier.padding(horizontal = 16.dp))
            ChipRow { ImgFormat.values().forEach { f -> Chip(f.label, s.photoFormat == f) { SettingsRepo.update { it.copy(photoFormat = f) } } } }
            LabeledSlider("الجودة", s.photoQuality.toFloat(), 40f..100f, "${s.photoQuality}") { v -> SettingsRepo.update { it.copy(photoQuality = v.roundToInt()) } }
            Text("أقصى أبعاد للصورة", color = Color.LightGray, modifier = Modifier.padding(horizontal = 16.dp))
            ChipRow {
                listOf(0 to "الأصلي", 4000 to "4000", 3000 to "3000", 2560 to "2560", 1920 to "1920", 1280 to "1280")
                    .forEach { (d, l) -> Chip(l, s.photoMaxDim == d) { SettingsRepo.update { it.copy(photoMaxDim = d) } } }
            }
            OutlinedTextField(
                value = kb,
                onValueChange = { v ->
                    kb = v.filter { it.isDigit() }.take(6)
                    SettingsRepo.update { it.copy(photoTargetKb = kb.toIntOrNull() ?: 0) }
                },
                label = { Text("حجم مستهدف لكل صورة KB (فارغ = بدون)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            )
            SwitchRow("تحسين تلقائي بالذكاء لكل صورة", s.aiAutoEnhance, "توازن ألوان وإضاءة تلقائي") { v -> SettingsRepo.update { it.copy(aiAutoEnhance = v) } }
            SwitchRow("حفظ موقع التصوير في بيانات الصورة", s.geoTag) { v ->
                if (v) requestLocation()
                SettingsRepo.update { it.copy(geoTag = v) }
            }
            SwitchRow("السيلفي كالمرآة", s.mirrorFront, "حفظ صورة الكاميرا الأمامية كما تظهر في المعاينة") { v -> SettingsRepo.update { it.copy(mirrorFront = v) } }

            SectionTitle("🎬 الفيديو")
            ChipRow { VideoRes.values().forEach { r -> Chip(r.label, s.videoRes == r) { SettingsRepo.update { it.copy(videoRes = r) } } } }
            SwitchRow("تسجيل الصوت", s.videoAudio) { v -> SettingsRepo.update { it.copy(videoAudio = v) } }
            SwitchRow("تثبيت الفيديو", s.videoStabilize, "إن كان الجهاز يدعمه") { v -> SettingsRepo.update { it.copy(videoStabilize = v) } }
            SwitchRow("فيديو HDR (10-bit HLG)", s.videoHdr, "ألوان وإضاءة أغنى على الأجهزة الداعمة") { v -> SettingsRepo.update { it.copy(videoHdr = v) } }
            SwitchRow("ضغط الفيديو تلقائياً بعد التصوير", s.videoCompressAfter, "بترميز H.265 لتقليل الحجم") { v -> SettingsRepo.update { it.copy(videoCompressAfter = v) } }
            if (s.videoCompressAfter) ChipRow {
                SizePreset.values().forEach { p -> Chip(p.label, s.videoPreset == p) { SettingsRepo.update { it.copy(videoPreset = p) } } }
            }

            SectionTitle("⭐ أوضاعي المحفوظة")
            if (s.presets.isEmpty()) Text("لا توجد أوضاع. احفظها من لوحة الفلاتر في الكاميرا أو المحرر.", color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
            s.presets.forEach { p ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, color = Color.White, fontSize = 15.sp)
                        Text(p.summary, color = Color.Gray, fontSize = 11.sp)
                    }
                    androidx.compose.material3.TextButton(onClick = {
                        SettingsRepo.update { st -> st.copy(presets = st.presets.filter { it.id != p.id }) }
                    }) { Text("حذف", color = Color(0xFFE57373)) }
                }
            }
            androidx.compose.material3.TextButton(onClick = {
                SettingsRepo.update { st -> st.copy(presets = st.presets + com.almayemen.camera.data.UserPreset.builtIn.filter { b -> st.presets.none { it.id == b.id } }) }
            }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("استعادة الأوضاع الجاهزة") }

            SectionTitle("⚙️ عام")
            SwitchRow("خطوط الشبكة", s.grid) { v -> SettingsRepo.update { it.copy(grid = v) } }
            SwitchRow("ميزان الاستواء", s.level) { v -> SettingsRepo.update { it.copy(level = v) } }
            SwitchRow("صوت الغالق", s.shutterSound) { v -> SettingsRepo.update { it.copy(shutterSound = v) } }
            SwitchRow("التصوير بزر الصوت", s.volumeShutter) { v -> SettingsRepo.update { it.copy(volumeShutter = v) } }
            SwitchRow("نسبة 16:9 (بدلاً من 4:3)", s.wideAspect) { v -> SettingsRepo.update { it.copy(wideAspect = v) } }

            Text(
                "كاميرا الما · تصوير احترافي وذكاء اصطناعي على الجهاز بدون إنترنت\nعاشت اليمن",
                color = Color.Gray, fontSize = 12.sp, modifier = Modifier.padding(20.dp)
            )
        }
    }
}
