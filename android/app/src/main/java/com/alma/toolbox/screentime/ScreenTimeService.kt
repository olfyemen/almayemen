package com.alma.toolbox.screentime

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.alma.toolbox.R
import com.alma.toolbox.Tool
import com.alma.toolbox.core.Notify
import com.alma.toolbox.core.Power

/**
 * Runs only while needed. With the screen off it does nothing (no timers).
 * With the screen on: recounts every minute, shows the small countdown box, and covers apps after the goal.
 */
class ScreenTimeService : Service() {
    private val h = Handler(Looper.getMainLooper())
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private var screenOn = true
    private var baseUsed = 0L
    private var baseAt = 0L
    private var lastBubble = -1L
    private var warned = false
    private var bubbleView: View? = null
    private var lockView: View? = null
    private var lockKind = ""
    // screen-on time counted by the service itself (for the adhkar-only box)
    private var active = 0L
    private var lastTick = 0L
    private var lastDhikrAt = 0L
    private var lastBoxAt = 0L
    // app rules: today's per-app use, refreshed every minute, plus the live time of the app in front
    private var appUse: Map<String, Long> = emptyMap()
    private var appUseAt = 0L
    private var fgSince = 0L
    private var lastFg: String? = null
    private val warnedRule = HashSet<String>()
    private var sleepWarned = ""

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            screenOn = i.action != Intent.ACTION_SCREEN_OFF
            h.removeCallbacks(tick)
            lastTick = 0
            if (screenOn) { baseAt = 0; h.post(tick) } else { hideBubble(); hideLock(); com.alma.toolbox.applock.AppLock.lockAll() }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 7301, note("⏳ وقت الاستخدام يعمل"), type)
        registerReceiver(screen, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT) })
        screenOn = getSystemService(PowerManager::class.java).isInteractive
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "check") { enforce(); AppRules.scheduleNext(this) }
        baseAt = 0
        h.removeCallbacks(tick)
        if (screenOn) h.post(tick)
        return START_STICKY
    }

    private fun note(text: String) = NotificationCompat.Builder(this, Notify.CH_ONGOING).setSmallIcon(R.drawable.ic_notify)
        .setContentTitle(text).setOngoing(true).setSilent(true)
        .setContentIntent(Notify.openApp(this, Tool.SCREEN.id, 73)).build()

    private fun used(): Long {
        val now = System.currentTimeMillis()
        if (baseAt == 0L || now - baseAt > 60_000L) { baseUsed = ScreenTime.todayUsed(this); baseAt = now }
        return baseUsed + (now - baseAt)
    }

    private val tick: Runnable = object : Runnable {
        override fun run() {
            if (!screenOn) return
            val on = ScreenTime.enabled(this@ScreenTimeService)
            val focus = ScreenTime.focusNow(this@ScreenTimeService)
            val ctx = this@ScreenTimeService
            val appLock = com.alma.toolbox.applock.AppLock.enabled(ctx)
            val dhikrOnly = ScreenTime.dhikrOnly(ctx)
            val rd = AppRules.load(ctx)
            val rulesOn = AppRules.active(rd)
            if (!on && !focus && !appLock && !dhikrOnly && !rulesOn) { stopSelf(); return }
            var fast = false
            val nowT = System.currentTimeMillis()
            if (lastTick > 0) active += minOf(nowT - lastTick, 120_000L)
            lastTick = nowT
            if (!on) Notify.nm(ctx).notify(7301, note(when { appLock -> "🔒 قفل التطبيقات يعمل"; rulesOn -> "⏱ قواعد التطبيقات تعمل"; else -> "📿 تذكير الأذكار يعمل" }))
            if (dhikrOnly && !focus && active - lastDhikrAt >= ScreenTime.dhikrEvery(ctx) * 60_000L) {
                lastDhikrAt = active
                if (nowT - lastBoxAt > 90_000L) showBubble(ScreenTime.bubbleMessage(null, ScreenTime.bubbleText(ctx), ScreenTime.nextDhikr(ctx)))
            }
            if (on) {
                val u = used(); val goal = ScreenTime.goalMs(ctx)
                val left = goal - u
                if (lastBubble < 0) lastBubble = u - (u % (if (left <= 3600_000L) 600_000L else 900_000L))
                Notify.nm(ctx).notify(7301, note(if (left > 0) "⏳ المتبقي اليوم ${ScreenTime.clock(left)} من ${ScreenTime.fmt(goal)}" else "⛔ انتهى وقت الاستخدام لليوم"))
                if (left > 0) warned = false
                if (!focus && ScreenTime.bubble(ctx) && left > 0 && ScreenTime.bubbleDue(u, lastBubble, goal)) {
                    lastBubble = u
                    showBubble(ScreenTime.bubbleMessage("⏳ ${ScreenTime.clock(left)}", ScreenTime.bubbleText(ctx),
                        if (ScreenTime.dhikr(ctx)) ScreenTime.nextDhikr(ctx) else null))
                }
                if (left <= 0 && !warned) { warned = true; showBubble("⛔ انتهى وقتك اليوم") }
                if (left <= 0 && ScreenTime.lock(ctx)) fast = true
            }
            if (focus || rulesOn) fast = true
            val fgNow = if (fast || appLock) foreground() else null
            if (fgNow != lastFg) { lastFg = fgNow; fgSince = nowT }
            if (appLock) com.alma.toolbox.applock.AppLock.onForeground(ctx, fgNow)
            // ---- app rules and sleep mode ----
            var ruleBlock: Block? = null
            if (rulesOn && fgNow != null) {
                val today = java.time.LocalDate.now().toString()
                val nowMin = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
                if (nowT - appUseAt > 60_000L) { appUse = ScreenTime.day(ctx, java.time.LocalDate.now()).apps; appUseAt = nowT }
                val rule = rd.rules.firstOrNull { it.pkg == fgNow }
                val usedApp = (appUse[fgNow] ?: 0L) + (nowT - maxOf(appUseAt, fgSince)).coerceAtLeast(0)
                val system = ScreenTime.systemAllowed(ctx)
                if (fgNow !in system) {
                    val b = AppRules.reason(rd, rule, nowMin, nowT, today, usedApp)
                    // sleep mode spares the always-allowed apps (phone, WhatsApp…); a rule on an app applies to it
                    val b2 = if (b == null && AppRules.modeOn(rd)) AppRules.reason(rd, rule, nowMin, nowT, today, usedApp, fgNow in ScreenTime.distracting(ctx)) else b
                    ruleBlock = if (b2 != null && b2.wholePhone && fgNow in ScreenTime.alwaysAllowed(ctx)) null else b2
                    if (rule != null && ruleBlock == null) AppRules.leftMs(rule, nowT, today, usedApp)?.let { left ->
                        val mark = if (left <= 60_000L) "1" else if (left <= 5 * 60_000L) "5" else null
                        if (mark != null && warnedRule.add("$today:${rule.pkg}:$mark:${rule.timerEnd}:${rule.extraMin}"))
                            showBubble("⏳ باقي ${if (mark == "1") "دقيقة" else "5 دقائق"} على «${rule.name}»")
                    }
                }
                if (rd.sleepOn && sleepWarned != today && AppRules.inWindow(nowMin, (rd.sleepFrom - 10 + 1440) % 1440, rd.sleepFrom)) {
                    sleepWarned = today; showBubble("🌙 يبدأ وضع النوم بعد قليل")
                }
            }
            enforce()
            if (ruleBlock != null && fgNow != null && ScreenTime.hasOverlay(ctx)) {
                showRuleLock(fgNow, rd.rules.firstOrNull { it.pkg == fgNow }?.name, ruleBlock)
            } else if (fast && ScreenTime.hasOverlay(ctx)) {
                val fg = fgNow
                val allowed = ScreenTime.alwaysAllowed(ctx)
                when {
                    fg != null && focus && fg in ScreenTime.distracting(ctx) && fg !in allowed -> showLock("focus")
                    fg != null && on && ScreenTime.lock(ctx) && ScreenTime.goalMs(ctx) - used() <= 0 && fg !in allowed -> showLock("goal")
                    fg != null -> hideLock()
                }
            } else hideLock()
            h.postDelayed(this, if (appLock) 900L else if (fast) 1500L else Power.every(ctx, 60_000L, 120_000L))
        }
    }

    // incremental foreground tracking: only the events since the last check are read
    private var fgPkg: String? = null
    private var fgAt = 0L
    private fun foreground(): String? {
        val now = System.currentTimeMillis()
        val from = if (fgAt == 0L || now - fgAt > 10 * 60_000L) now - 30 * 60_000L else fgAt - 1500
        ScreenTime.events(this, from, now).sortedBy { it.t }.forEach { e ->
            when (e.type) {
                ScreenTime.RESUMED -> fgPkg = e.pkg
                ScreenTime.PAUSED, ScreenTime.STOPPED -> if (fgPkg == e.pkg) fgPkg = null
                ScreenTime.SCREEN_OFF -> fgPkg = null
            }
        }
        fgAt = now
        return fgPkg
    }

    private fun params(full: Boolean) = WindowManager.LayoutParams(
        if (full) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
        if (full) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        (if (full) 0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; if (!full) y = 140 }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun showBubble(text: String) {
        if (!ScreenTime.hasOverlay(this)) return
        hideBubble()
        lastBoxAt = System.currentTimeMillis()
        val multi = text.contains('\n')
        val tv = TextView(this).apply {
            this.text = text; setTextColor(Color.WHITE); textSize = if (multi) 18f else 20f; setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER; setLineSpacing(dp(4).toFloat(), 1f); maxWidth = (resources.displayMetrics.widthPixels * 0.86).toInt()
            setPadding(dp(22), dp(10), dp(22), dp(10)); alpha = 0f
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0xE62A2160.toInt()) }
            elevation = dp(6).toFloat()
        }
        runCatching { wm.addView(tv, params(false)); bubbleView = tv }.onFailure { return }
        tv.animate().alpha(1f).setDuration(350).start()
        h.postDelayed({ if (bubbleView === tv) tv.animate().alpha(0f).setDuration(400).withEndAction { hideBubble() }.start() }, if (multi) 6500L else 5000L)
    }

    private fun hideBubble() { bubbleView?.let { runCatching { wm.removeView(it) } }; bubbleView = null }

    private fun showLock(kind: String) {
        if (lockView != null && lockKind == kind) return
        hideLock()
        val ctx = this
        val box = object : LinearLayout(ctx) {
            override fun dispatchKeyEvent(e: KeyEvent): Boolean = if (e.keyCode == KeyEvent.KEYCODE_BACK) true else super.dispatchKeyEvent(e)
        }.apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(0xF51E1B3A.toInt()); setPadding(dp(28), dp(28), dp(28), dp(28)); isClickable = true
        }
        fun label(t: String, size: Float, bold: Boolean = false) = TextView(ctx).apply {
            text = t; setTextColor(Color.WHITE); textSize = size; gravity = Gravity.CENTER
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, dp(6), 0, dp(6))
        }
        fun button(t: String, main: Boolean, act: () -> Unit) = Button(ctx).apply {
            text = t; textSize = 16f; isAllCaps = false
            setTextColor(if (main) Color.WHITE else 0xFF2A2160.toInt())
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(if (main) 0xFF6C5CE7.toInt() else Color.WHITE) }
            layoutParams = LinearLayout.LayoutParams(dp(260), dp(52)).apply { topMargin = dp(10) }
            setOnClickListener { act() }
        }
        if (kind == "focus") {
            box.addView(label("🍅", 54f))
            box.addView(label("وقت التركيز", 24f, true))
            box.addView(label("هذا التطبيق من المشتتات. ارجع له بعد انتهاء جلسة البومودورو.", 15f))
            box.addView(button("الشاشة الرئيسية", true) { goHome() })
            box.addView(button("إيقاف جلسة التركيز", false) { com.alma.toolbox.pomodoro.PomoEngine.reset(ctx); hideLock() })
        } else {
            box.addView(label("⛔", 54f))
            box.addView(label("انتهى وقت الاستخدام لليوم", 24f, true))
            box.addView(label("استخدمت ${ScreenTime.fmt(used())}. اختر مدة إضافية لتكمل، أو ارجع للشاشة الرئيسية.", 15f))
            listOf(15 to "+15 دقيقة", 30 to "+30 دقيقة", 60 to "+ساعة").forEach { (m, t) ->
                box.addView(button(t, m == 15) { ScreenTime.addExtra(ctx, m); warned = false; hideLock(); baseAt = 0 })
            }
            box.addView(button("الشاشة الرئيسية", false) { goHome() })
            box.addView(label("الهاتف والواتساب والتطبيقات المستثناة تعمل دائماً.", 12f))
        }
        runCatching { wm.addView(box, params(true)); lockView = box; lockKind = kind }
    }

    private fun showRuleLock(pkg: String, name: String?, b: Block) {
        val kind = "rule:$pkg:$b"
        if (lockView != null && lockKind == kind) return
        hideLock()
        val ctx = this
        val app = name ?: runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        val box = object : LinearLayout(ctx) {
            override fun dispatchKeyEvent(e: KeyEvent): Boolean = if (e.keyCode == KeyEvent.KEYCODE_BACK) true else super.dispatchKeyEvent(e)
        }.apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(0xF51E1B3A.toInt()); setPadding(dp(28), dp(28), dp(28), dp(28)); isClickable = true
        }
        fun label(t: String, size: Float, bold: Boolean = false) = TextView(ctx).apply {
            text = t; setTextColor(Color.WHITE); textSize = size; gravity = Gravity.CENTER
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, dp(6), 0, dp(6))
        }
        fun button(t: String, main: Boolean, act: () -> Unit) = Button(ctx).apply {
            text = t; textSize = 16f; isAllCaps = false
            setTextColor(if (main) Color.WHITE else 0xFF2A2160.toInt())
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(if (main) 0xFF6C5CE7.toInt() else Color.WHITE) }
            layoutParams = LinearLayout.LayoutParams(dp(260), dp(52)).apply { topMargin = dp(10) }
            setOnClickListener { act() }
        }
        box.addView(label(b.emoji, 54f))
        box.addView(label(b.title, 24f, true))
        box.addView(label(when (b) {
            Block.FOCUS -> "«$app» من المشتتات. ارجع له بعد انتهاء وضع التركيز."
            Block.FAMILY -> "وقت العائلة الآن 💚 الهاتف متاح للمكالمات والواتساب فقط."
            Block.SLEEP -> "وضع النوم يعمل الآن. «$app» مغلق حتى الصباح. تصبح على خير 🌙"
            Block.WINDOW -> "«$app» مسموح فقط في الأوقات التي حددتها."
            Block.LIMIT -> "استخدمت «$app» الوقت المحدد له اليوم."
            Block.TIMER -> "انتهى مؤقت «$app»، وسيبقى مغلقاً بقية اليوم."
        }, 15f))
        box.addView(button("إغلاق التطبيق", true) { goHome(pkg) })
        if (b == Block.LIMIT) box.addView(button("+15 دقيقة لهذا التطبيق", false) { AppRules.addExtra(ctx, pkg, 15); hideLock() })
        if (b == Block.FOCUS || b == Block.FAMILY) box.addView(button("إنهاء ${if (b == Block.FOCUS) "وضع التركيز" else "وقت العائلة"}", false) { AppRules.endMode(ctx); hideLock() })
        box.addView(label("الهاتف والواتساب والتطبيقات المستثناة تعمل دائماً.", 12f))
        runCatching { wm.addView(box, params(true)); lockView = box; lockKind = kind }
    }

    // ---- what the rules have closed: sound, process, internet ----
    private var closedApps = emptySet<String>()
    private var closedWhole = false

    private fun enforce() {
        val ctx = this
        val rd = AppRules.load(ctx)
        val now = System.currentTimeMillis()
        val today = java.time.LocalDate.now().toString()
        val nowMin = java.time.LocalTime.now().let { it.hour * 60 + it.minute }
        if (rd.rules.any { it.limitMin > 0 } && now - appUseAt > 60_000L && ScreenTime.hasUsage(ctx)) {
            appUse = ScreenTime.day(ctx, java.time.LocalDate.now()).apps; appUseAt = now
        }
        val (apps, whole) = if (AppRules.active(rd, now)) AppRules.closedNow(rd, nowMin, now, today, appUse, ScreenTime.distracting(ctx)) else emptySet<String>() to false
        val newly = apps - closedApps
        if ((newly.isNotEmpty() || (whole && !closedWhole)) && rd.muteOnClose) pauseOthersAudio()
        newly.forEach { p -> runCatching { getSystemService(android.app.ActivityManager::class.java).killBackgroundProcesses(p) } }
        closedApps = apps; closedWhole = whole
        val net = rd.netOnClose && com.alma.toolbox.data.DataGuard.vpnReady(ctx)
        if (com.alma.toolbox.data.DataGuard.setRuleNet(ctx, if (net) apps else emptySet(), net && whole)) runCatching { com.alma.toolbox.data.DataGuard.reload(ctx) }
    }

    /** Taking the audio focus makes YouTube, music and most players pause (they treat it as «another app started playing»). */
    private fun pauseOthersAudio() {
        runCatching {
            val am = getSystemService(android.media.AudioManager::class.java)
            val req = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build()).build()
            am.requestAudioFocus(req)
            h.postDelayed({ runCatching { am.abandonAudioFocusRequest(req) } }, 1500)
        }
    }

    /** Home, then close the app's process once it is in the background. */
    private fun goHome(pkg: String) {
        goHome()
        h.postDelayed({ runCatching { getSystemService(android.app.ActivityManager::class.java).killBackgroundProcesses(pkg) } }, 1500)
    }

    private fun goHome() {
        hideLock()
        runCatching { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun hideLock() { lockView?.let { runCatching { wm.removeView(it) } }; lockView = null; lockKind = "" }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(screen) }
        hideBubble(); hideLock()
        super.onDestroy()
    }
}
