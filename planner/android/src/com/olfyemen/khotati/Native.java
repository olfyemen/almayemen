package com.olfyemen.khotati;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.widget.RemoteViews;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** أدوات مشتركة: التذكيرات والودجت. البيانات تأتي جاهزة من واجهة JS وتُخزَّن في SharedPreferences. */
final class Native {
    static final String PREFS = "khotati";
    static final String CH = "kh_reminders";
    static final int FLAG_IMMUTABLE = 0x04000000; // PendingIntent.FLAG_IMMUTABLE (API 23)

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /* ---------- التذكيرات ---------- */
    static void saveReminders(Context c, String json) {
        prefs(c).edit().putString("rem", json).apply();
        scheduleNext(c);
    }

    static void scheduleNext(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = PendingIntent.getBroadcast(c, 1, new Intent(c, ReminderReceiver.class).setAction("kh.REMIND"),
                PendingIntent.FLAG_UPDATE_CURRENT | FLAG_IMMUTABLE);
        am.cancel(pi);
        long now = System.currentTimeMillis(), next = 0;
        try {
            JSONArray a = new JSONArray(prefs(c).getString("rem", "[]"));
            for (int i = 0; i < a.length(); i++) {
                long t = a.getJSONObject(i).getLong("t");
                if (t > now + 5000 && (next == 0 || t < next)) next = t;
            }
        } catch (Exception e) { }
        if (next == 0) return;
        if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
        else am.set(AlarmManager.RTC_WAKEUP, next, pi);
    }

    /** يعرض كل تذكير حان وقته (خلال آخر ساعتين) ولم يُعرض بعد، ثم يجدول التالي. */
    static void fireDue(Context c) {
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis(), last = p.getLong("lastFired", 0), maxT = last;
        try {
            JSONArray a = new JSONArray(p.getString("rem", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                long t = o.getLong("t");
                if (t <= now + 60000 && t > last && t > now - 2 * 3600000L) {
                    notify(c, (int) (t / 60000 % 100000), o.optString("title"), o.optString("body"), o.optString("v"), o.optString("k"), o.optJSONArray("acts"));
                }
                if (t <= now + 60000 && t > maxT) maxT = t;
            }
        } catch (Exception e) { }
        p.edit().putLong("lastFired", maxT).apply();
        scheduleNext(c);
    }

    static void ensureChannel(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            Class<?> ch = Class.forName("android.app.NotificationChannel");
            Object o = ch.getConstructor(String.class, CharSequence.class, int.class).newInstance(CH, "التذكيرات", 3);
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            nm.getClass().getMethod("createNotificationChannel", ch).invoke(nm, o);
        } catch (Exception e) { }
    }

    /** زر «تم» في الإشعار: يُخزَّن التسجيل ويُطبَّق عند فتح التطبيق. */
    static void logFromNotification(Context c, Intent i) {
        SharedPreferences p = prefs(c);
        try {
            JSONArray q = new JSONArray(p.getString("pendingLogs", "[]"));
            q.put(new JSONObject().put("k", i.getStringExtra("k")).put("h", i.getStringExtra("h")));
            p.edit().putString("pendingLogs", q.toString()).apply();
            JSONArray acts = new JSONArray(i.getStringExtra("acts")), rest = new JSONArray();
            String done = "";
            for (int j = 0; j < acts.length(); j++) {
                JSONObject a = acts.getJSONObject(j);
                if (a.optString("id").equals(i.getStringExtra("h"))) done = a.optString("l").replace("✓ ", ""); else rest.put(a);
            }
            String body = "✓ سُجّل: " + done + (rest.length() > 0 ? "" : " — أحسنت! 🌟");
            notify(c, i.getIntExtra("nid", 0), i.getStringExtra("title"), body, "habits", i.getStringExtra("k"), rest.length() > 0 ? rest : null);
        } catch (Exception e) { }
    }

    static void notify(Context c, int id, String title, String body, String view) { notify(c, id, title, body, view, null, null); }

    static void notify(Context c, int id, String title, String body, String view, String dayKey, JSONArray acts) {
        ensureChannel(c);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            try { b = Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(c, CH); }
            catch (Exception e) { b = new Notification.Builder(c); }
        } else b = new Notification.Builder(c);
        Intent open = new Intent(c, MainActivity.class).putExtra("view", view)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, id, open, PendingIntent.FLAG_UPDATE_CURRENT | FLAG_IMMUTABLE);
        b.setSmallIcon(R.drawable.ic_notif).setContentTitle(title).setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(pi).setAutoCancel(true).setColor(0xff0f766e);
        if (acts != null && dayKey != null) {
            for (int j = 0; j < acts.length() && j < 3; j++) {
                JSONObject a = acts.optJSONObject(j);
                if (a == null) continue;
                Intent li = new Intent(c, ReminderReceiver.class).setAction("kh.LOG")
                        .putExtra("h", a.optString("id")).putExtra("k", dayKey).putExtra("nid", id)
                        .putExtra("title", title).putExtra("acts", acts.toString());
                PendingIntent lp = PendingIntent.getBroadcast(c, id * 10 + j + 7, li, PendingIntent.FLAG_UPDATE_CURRENT | FLAG_IMMUTABLE);
                b.addAction(R.drawable.ic_notif, a.optString("l"), lp);
            }
        }
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(id, b.build());
    }

    /* ---------- الودجت ---------- */
    static void saveWidget(Context c, String json) {
        prefs(c).edit().putString("widget", json).apply();
        refreshWidgets(c);
    }

    static void refreshWidgets(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        int[] ids = m.getAppWidgetIds(new ComponentName(c, WidgetProvider.class));
        if (ids != null && ids.length > 0) m.updateAppWidget(ids, widgetViews(c));
    }

    static RemoteViews widgetViews(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        try {
            JSONObject o = new JSONObject(prefs(c).getString("widget", "{}"));
            String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
            boolean fresh = today.equals(o.optString("day"));
            v.setTextViewText(R.id.w_date, fresh ? o.optString("date", "خطتي") : "خطتي");
            v.setTextViewText(R.id.w_habits, fresh ? "✅ " + o.optString("habits") : "");
            v.setProgressBar(R.id.w_bar, 100, fresh ? o.optInt("pct") : 0, false);
            v.setTextViewText(R.id.w_month, o.optString("month"));
            v.setTextViewText(R.id.w_top, fresh ? o.optString("top") : o.optString("emptyDay", "افتح التطبيق لبدء يومك"));
            v.setTextViewText(R.id.w_tip, fresh ? "💡 " + o.optString("tip") : "");
        } catch (Exception e) { }
        Intent open = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        v.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | FLAG_IMMUTABLE));
        return v;
    }
}
