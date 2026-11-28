package com.almayemen.camera.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.almayemen.camera.BuildConfig
import com.almayemen.camera.data.DEFAULT_DEDICATION
import com.almayemen.camera.data.SettingsRepo
import com.almayemen.camera.ui.Accent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val RELEASE_API = "https://api.github.com/repos/olfyemen/almayemen/releases/tags/camera-latest"
private const val RELEASE_PAGE = "https://github.com/olfyemen/almayemen/releases/tag/camera-latest"

data class UpdateInfo(val build: Int, val apkUrl: String?)

object Updater {
    /** يقرأ رقم البناء من وصف الإصدار ("build: 12") ورابط ملف APK */
    fun check(): UpdateInfo? = try {
        val c = URL(RELEASE_API).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        val body = c.inputStream.bufferedReader().use { it.readText() }
        c.disconnect()
        val o = JSONObject(body)
        val build = Regex("build:\\s*(\\d+)").find(o.optString("body"))?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val assets = o.optJSONArray("assets")
        var apk: String? = null
        if (assets != null) for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name") == "AlmaCamera.apk") apk = a.optString("browser_download_url")
        }
        UpdateInfo(build, apk)
    } catch (_: Exception) {
        null
    }

    fun open(ctx: Context, url: String) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val s by SettingsRepo.state.collectAsState()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(s.aboutName) }
    var phone by remember { mutableStateOf(s.aboutPhone) }
    var note by remember { mutableStateOf(s.aboutNote) }
    var dedication by remember { mutableStateOf(s.dedication) }
    var checking by remember { mutableStateOf(false) }
    var updateMsg by remember { mutableStateOf<String?>(null) }
    var updateUrl by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Color.White) }
            Text("حول التطبيق", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                if (editing) SettingsRepo.update {
                    it.copy(aboutName = name.trim(), aboutPhone = phone.trim(), aboutNote = note.trim(), dedication = dedication.trim())
                }
                editing = !editing
            }) { Text(if (editing) "حفظ" else "تعديل", color = Accent) }
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(12.dp))
            Text("📷", fontSize = 56.sp)
            Text("كاميرا الما", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("الإصدار ${BuildConfig.VERSION_NAME} (بناء ${BuildConfig.VERSION_CODE})", color = Color.Gray, fontSize = 13.sp)
            Spacer(Modifier.height(18.dp))

            if (editing) {
                OutlinedTextField(name, { name = it }, label = { Text("الاسم") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(phone, { phone = it }, label = { Text("رقم التلفون") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("وصف") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(dedication, { dedication = it }, label = { Text("الإهداء") }, minLines = 6, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { dedication = DEFAULT_DEDICATION }) { Text("استعادة نص الإهداء الأصلي") }
            } else {
                Column(
                    Modifier.fillMaxWidth().background(Color(0xFF15191E), RoundedCornerShape(14.dp)).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(s.aboutName, color = Accent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    if (s.aboutNote.isNotBlank()) Text(s.aboutNote, color = Color.LightGray, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(s.aboutPhone, color = Color.White, fontSize = 18.sp)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { Updater.open(ctx, "tel:" + s.aboutPhone) }) { Text("📞 اتصال") }
                        OutlinedButton(onClick = {
                            val digits = s.aboutPhone.filter { it.isDigit() }.trimStart('0')
                            Updater.open(ctx, "https://wa.me/$digits")
                        }) { Text("💬 واتساب") }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Column(
                    Modifier.fillMaxWidth().background(Color(0xFF1B2A1E), RoundedCornerShape(14.dp)).padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(s.dedication, color = Color(0xFFE8F5E9), fontSize = 15.sp, lineHeight = 26.sp, textAlign = TextAlign.Center)
                }
            }

            Spacer(Modifier.height(20.dp))
            Button(
                onClick = {
                    checking = true
                    updateMsg = null
                    scope.launch {
                        val info = withContext(Dispatchers.IO) { Updater.check() }
                        checking = false
                        when {
                            info == null -> { updateMsg = "تعذر الاتصال. تأكد من الإنترنت."; updateUrl = RELEASE_PAGE }
                            info.build > BuildConfig.VERSION_CODE -> {
                                updateMsg = "يوجد إصدار جديد (بناء ${info.build}) 🎉"
                                updateUrl = info.apkUrl ?: RELEASE_PAGE
                            }
                            else -> { updateMsg = "أنت تستخدم آخر إصدار ✓"; updateUrl = null }
                        }
                    }
                },
                enabled = !checking
            ) {
                if (checking) CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
                else Text("🔄 التحقق من التحديثات")
            }
            updateMsg?.let { Text(it, color = Color.White, modifier = Modifier.padding(top = 8.dp)) }
            updateUrl?.let { u ->
                OutlinedButton(onClick = { Updater.open(ctx, u) }, modifier = Modifier.padding(top = 6.dp)) {
                    Text(if (u.endsWith(".apk")) "⬇️ تنزيل التحديث" else "فتح صفحة الإصدارات")
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                "تصوير احترافي، ختم التاريخ والموقع، فلاتر، ذكاء اصطناعي على الجهاز، مسح المستندات والتعرف على النصوص، وضغط الحجم.\nعاشت اليمن 🇾🇪",
                color = Color.Gray, fontSize = 12.sp, textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
