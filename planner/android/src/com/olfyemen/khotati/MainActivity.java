package com.olfyemen.khotati;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.util.Base64;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.OutputStream;

/** غلاف أندرويد بسيط: يعرض واجهة «خطتي» من assets ويوفّر جسراً لحفظ الملفات واستيرادها. */
public class MainActivity extends Activity {
    private static final int REQ_SAVE = 11, REQ_OPEN = 12, REQ_AUTO = 13;
    private String pendingView;
    private boolean pageReady;
    private WebView printView;
    private byte[] pendingBytes;
    private WebView web;
    private ValueCallback<Uri[]> fileCb;
    private String pendingText;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setTextZoom(100);
        pendingView = getIntent().getStringExtra("view");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String url) { pageReady = true; openPendingView(); }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                if (url.startsWith("file:")) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception e) { }
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try { startActivityForResult(Intent.createChooser(i, "اختر ملف النسخة الاحتياطية"), REQ_OPEN); }
                catch (Exception e) { fileCb = null; return false; }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "Android");
        setBarsColor(isNightMode());
        if (b != null) web.restoreState(b);
        else web.loadUrl("file:///android_asset/index.html");
    }

    private boolean isNightMode() {
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private void setBarsColor(boolean dark) {
        if (Build.VERSION.SDK_INT < 21) return;
        Window w = getWindow();
        int c = dark ? Color.parseColor("#0d1417") : Color.parseColor("#f3f5f7");
        w.setStatusBarColor(c);
        w.setNavigationBarColor(dark ? Color.parseColor("#152024") : Color.WHITE);
        if (Build.VERSION.SDK_INT >= 23) {
            int f = w.getDecorView().getSystemUiVisibility();
            f = dark ? (f & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) : (f | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            w.getDecorView().setSystemUiVisibility(f);
        }
    }

    private void openPendingView() {
        if (pendingView == null || !pageReady) return;
        web.evaluateJavascript("window.khOpen && window.khOpen(" + org.json.JSONObject.quote(pendingView) + ")", null);
        pendingView = null;
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        String v = i.getStringExtra("view");
        if (v != null) { pendingView = v; openPendingView(); }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (pageReady) web.evaluateJavascript("window.khFlush && window.khFlush()", null);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pageReady) web.evaluateJavascript("window.khResume && window.khResume()", null);
    }

    @Override
    protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); web.saveState(o); }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.khBack ? String(window.khBack()) : 'false'", new ValueCallback<String>() {
            public void onReceiveValue(String v) {
                if (v == null || !v.contains("true")) MainActivity.super.onBackPressed();
            }
        });
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_OPEN) {
            if (fileCb != null) {
                Uri u = (res == RESULT_OK && data != null) ? data.getData() : null;
                fileCb.onReceiveValue(u != null ? new Uri[]{u} : null);
                fileCb = null;
            }
        } else if (req == REQ_AUTO) {
            boolean ok = false;
            if (res == RESULT_OK && data != null && data.getData() != null) {
                Uri u = data.getData();
                try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION); } catch (Exception e) { }
                Native.prefs(this).edit().putString("abUri", u.toString()).putString("abName", displayName(u)).apply();
                ok = true;
            }
            web.evaluateJavascript("window.khAutoPicked && window.khAutoPicked(" + ok + ")", null);
        } else if (req == REQ_SAVE) {
            boolean ok = false;
            if (res == RESULT_OK && data != null && data.getData() != null && (pendingText != null || pendingBytes != null)) {
                try {
                    OutputStream os = getContentResolver().openOutputStream(data.getData(), "wt");
                    os.write(pendingBytes != null ? pendingBytes : pendingText.getBytes("UTF-8"));
                    os.close();
                    ok = true;
                } catch (Exception e) {
                    Toast.makeText(this, "تعذّر الحفظ: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            }
            pendingText = null;
            pendingBytes = null;
            web.evaluateJavascript("window.khSaved && window.khSaved(" + ok + ")", null);
        }
    }

    class Bridge {
        @JavascriptInterface
        public void saveFile(final String name, final String text) {
            runOnUiThread(new Runnable() {
                public void run() {
                    pendingText = text;
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType(name.endsWith(".json") ? "application/json" : "text/plain");
                    i.putExtra(Intent.EXTRA_TITLE, name);
                    try { startActivityForResult(i, REQ_SAVE); }
                    catch (Exception e) { shareText(text); }
                }
            });
        }

        @JavascriptInterface
        public void share(final String text) { runOnUiThread(new Runnable() { public void run() { shareText(text); } }); }

        @JavascriptInterface
        public void saveFileB64(final String name, final String b64, final String mime) {
            runOnUiThread(new Runnable() {
                public void run() {
                    pendingText = null;
                    pendingBytes = Base64.decode(b64, Base64.DEFAULT);
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType(mime);
                    i.putExtra(Intent.EXTRA_TITLE, name);
                    try { startActivityForResult(i, REQ_SAVE); } catch (Exception e) { Toast.makeText(MainActivity.this, "تعذّر الحفظ", Toast.LENGTH_LONG).show(); }
                }
            });
        }

        @JavascriptInterface
        public void printHtml(final String html, final String name) {
            runOnUiThread(new Runnable() {
                public void run() {
                    final WebView pv = new WebView(MainActivity.this);
                    printView = pv;
                    pv.setWebViewClient(new WebViewClient() {
                        @Override
                        public void onPageFinished(WebView v, String url) {
                            PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
                            pm.print(name, v.createPrintDocumentAdapter(name), new PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build());
                        }
                    });
                    pv.loadDataWithBaseURL("file:///android_asset/", html, "text/html", "UTF-8", null);
                }
            });
        }

        @JavascriptInterface
        public void openUrl(final String url) {
            runOnUiThread(new Runnable() { public void run() { try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception e) { } } });
        }

        @JavascriptInterface
        public int versionCode() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode; } catch (Exception e) { return 0; }
        }

        @JavascriptInterface
        public String takePendingLogs() {
            SharedPreferences p = Native.prefs(MainActivity.this);
            String v = p.getString("pendingLogs", "[]");
            p.edit().remove("pendingLogs").apply();
            return v;
        }

        @JavascriptInterface
        public void updateWidget(String json) { Native.saveWidget(MainActivity.this, json); }

        @JavascriptInterface
        public void setReminders(String json) { Native.saveReminders(MainActivity.this, json); }

        @JavascriptInterface
        public void requestNotifPermission() {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                runOnUiThread(new Runnable() { public void run() { requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 21); } });
            }
        }

        @JavascriptInterface
        public void pickAutoBackup() {
            runOnUiThread(new Runnable() {
                public void run() {
                    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("application/json");
                    i.putExtra(Intent.EXTRA_TITLE, "khotati-auto-backup.json");
                    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                    try { startActivityForResult(i, REQ_AUTO); } catch (Exception e) { Toast.makeText(MainActivity.this, "تعذّر فتح نافذة الملفات", Toast.LENGTH_LONG).show(); }
                }
            });
        }

        @JavascriptInterface
        public void autoBackup(final String json) {
            final SharedPreferences p = Native.prefs(MainActivity.this);
            final String u = p.getString("abUri", null);
            if (u == null) return;
            new Thread(new Runnable() {
                public void run() {
                    String err = "";
                    boolean ok = false;
                    try {
                        OutputStream os = getContentResolver().openOutputStream(Uri.parse(u), "wt");
                        os.write(json.getBytes("UTF-8"));
                        os.close();
                        ok = true;
                    } catch (Exception e) { err = String.valueOf(e.getMessage()); }
                    p.edit().putLong("abLast", System.currentTimeMillis()).putBoolean("abOk", ok).putString("abErr", err).apply();
                }
            }).start();
        }

        @JavascriptInterface
        public String autoBackupInfo() {
            SharedPreferences p = Native.prefs(MainActivity.this);
            try {
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("uri", p.getString("abUri", ""));
                o.put("name", p.getString("abName", ""));
                o.put("last", p.getLong("abLast", 0));
                o.put("ok", p.getBoolean("abOk", false));
                o.put("err", p.getString("abErr", ""));
                return o.toString();
            } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface
        public void clearAutoBackup() { Native.prefs(MainActivity.this).edit().remove("abUri").remove("abName").remove("abLast").apply(); }

        @JavascriptInterface
        public boolean isNight() { return isNightMode(); }

        @JavascriptInterface
        public void setBars(final boolean dark) { runOnUiThread(new Runnable() { public void run() { setBarsColor(dark); } }); }
    }

    private String displayName(Uri u) {
        try {
            Cursor c = getContentResolver().query(u, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null) { try { if (c.moveToFirst()) return c.getString(0); } finally { c.close(); } }
        } catch (Exception e) { }
        return "khotati-auto-backup.json";
    }

    private void shareText(String text) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(i, "مشاركة"));
    }
}
