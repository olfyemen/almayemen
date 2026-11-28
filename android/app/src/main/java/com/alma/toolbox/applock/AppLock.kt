package com.alma.toolbox.applock

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.alma.toolbox.ledger.askBiometric
import com.alma.toolbox.ledger.bioAvailable
import com.alma.toolbox.ui.AlmaTheme
import com.alma.toolbox.ui.Bad
import java.security.MessageDigest

/** Lock chosen apps behind a PIN / fingerprint. The watcher lives in ScreenTimeService. */
object AppLock {
    const val LEAVE = "leave"; const val SCREEN = "screen"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("applock", 0)
    fun hash(pin: String): String = MessageDigest.getInstance("SHA-256").digest(("alma-applock:" + pin).toByteArray()).joinToString("") { "%02x".format(it) }

    fun pinHash(ctx: Context) = prefs(ctx).getString("pin", "") ?: ""
    fun pinLength(ctx: Context) = prefs(ctx).getInt("len", 4)
    fun setPin(ctx: Context, pin: String) = prefs(ctx).edit().putString("pin", hash(pin)).putInt("len", pin.length).apply()
    fun check(ctx: Context, pin: String) = pinHash(ctx).isNotEmpty() && hash(pin) == pinHash(ctx)

    fun enabled(ctx: Context) = prefs(ctx).getBoolean("on", false) && pinHash(ctx).isNotEmpty()
    fun setEnabled(ctx: Context, v: Boolean) { prefs(ctx).edit().putBoolean("on", v).apply(); com.alma.toolbox.screentime.ScreenTime.sync(ctx) }
    fun bio(ctx: Context) = prefs(ctx).getBoolean("bio", true)
    fun setBio(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("bio", v).apply()
    fun relock(ctx: Context) = prefs(ctx).getString("relock", LEAVE) ?: LEAVE
    fun setRelock(ctx: Context, v: String) = prefs(ctx).edit().putString("relock", v).apply()
    fun apps(ctx: Context): Set<String> = prefs(ctx).getStringSet("apps", emptySet())?.toSet() ?: emptySet()
    fun setApp(ctx: Context, pkg: String, v: Boolean) = prefs(ctx).edit().putStringSet("apps",
        apps(ctx).toMutableSet().also { if (v) it.add(pkg) else it.remove(pkg) }).apply()

    // ---- session state (in memory) ----
    private val unlocked = HashSet<String>()
    @Volatile var showing = false
    fun unlock(pkg: String) { synchronized(unlocked) { unlocked.add(pkg) } }
    fun isUnlocked(pkg: String) = synchronized(unlocked) { pkg in unlocked }
    fun lockAll() = synchronized(unlocked) { unlocked.clear() }

    /**
     * Pure decision for one foreground change. Returns the package to lock now, or null.
     * Also updates [unlockedSet] for the «re-lock when leaving» mode.
     */
    fun decide(fg: String?, prevFg: String?, locked: Set<String>, unlockedSet: MutableSet<String>, relockOnLeave: Boolean, self: String): String? {
        if (fg == null || fg == self) return null
        if (relockOnLeave && prevFg != null && prevFg != fg && prevFg != self) unlockedSet.remove(prevFg)
        return if (fg in locked && fg !in unlockedSet) fg else null
    }

    /** Called by the watcher on every foreground app it sees. */
    private var prev: String? = null
    private var lastLaunch = 0L
    fun onForeground(ctx: Context, fg: String?) {
        val target = synchronized(unlocked) { decide(fg, prev, apps(ctx), unlocked, relock(ctx) == LEAVE, ctx.packageName) }
        if (fg != null && fg != ctx.packageName) prev = fg
        if (target != null && (!showing || System.currentTimeMillis() - lastLaunch > 4000)) {
            lastLaunch = System.currentTimeMillis()
            runCatching {
                ctx.startActivity(Intent(ctx, LockActivity::class.java).putExtra("pkg", target)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
            }
        }
    }
}

/** Full-screen PIN / fingerprint gate shown over a locked app. */
class LockActivity : FragmentActivity() {
    private var pkg = ""
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pkg = intent.getStringExtra("pkg") ?: run { finish(); return }
        AppLock.showing = true
        setContent { AlmaTheme { LockPad(this, pkg, onOk = { AppLock.unlock(pkg); finish() }, onHome = { goHome() }) } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); intent.getStringExtra("pkg")?.let { pkg = it; recreate() } }
    private fun goHome() { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }
    override fun onStop() { super.onStop(); if (!isChangingConfigurations && !AppLock.isUnlocked(pkg)) finish() }
    override fun onDestroy() { AppLock.showing = false; super.onDestroy() }
}

@Composable
private fun LockPad(act: FragmentActivity, pkg: String, onOk: () -> Unit, onHome: () -> Unit) {
    val ctx = act
    val name = remember { runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg) }
    val len = AppLock.pinLength(ctx).coerceAtLeast(4)
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val useBio = AppLock.bio(ctx) && bioAvailable(ctx)
    BackHandler { onHome() }
    LaunchedEffect(Unit) { if (useBio) askBiometric(ctx, "فتح «$name»") { onOk() } }
    fun press(c: String) {
        error = false
        pin = if (c == "⌫") pin.dropLast(1) else (pin + c).take(8)
        if (pin.length >= 4 && AppLock.check(ctx, pin)) onOk()
        else if (pin.length >= len && c != "⌫") { error = true; pin = "" }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("🔒", fontSize = 56.sp)
            Text("«$name» مقفل", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(if (error) "رمز خاطئ، حاول مجدداً" else "أدخل رمز قفل التطبيقات", color = if (error) Bad else MaterialTheme.colorScheme.outline)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(len) { i -> Box(Modifier.size(16.dp).clip(CircleShape).background(if (i < pin.length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)) }
            }
            Spacer(Modifier.height(24.dp))
            listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf(if (useBio) "👆" else "", "0", "⌫")).forEach { r ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(6.dp)) {
                    r.forEach { k ->
                        Box(Modifier.size(72.dp).clip(CircleShape).background(if (k.isEmpty()) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.surfaceVariant)
                            .clickable(enabled = k.isNotEmpty()) { if (k == "👆") askBiometric(ctx, "فتح «$name»") { onOk() } else press(k) },
                            contentAlignment = Alignment.Center) { Text(k, fontSize = 26.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
            TextButton(onClick = onHome) { Text("الشاشة الرئيسية") }
        }
    }
}
