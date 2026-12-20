package com.dynamical.isla;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

/** La app: pantalla de entrada, Casa, Personalizar y Ajustes (dibujadas en app.html). */
public class MainActivity extends Activity {

    WebView web;
    ValueCallback<Uri[]> fileCb;
    static final int PICK = 7, BT = 8;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.WHITE);
        getWindow().setNavigationBarColor(Color.WHITE);
        int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        getWindow().getDecorView().setSystemUiVisibility(flags);

        web = new WebView(this);
        web.setBackgroundColor(Color.WHITE);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setTextZoom(100);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try {
                    Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("image/*");
                    startActivityForResult(Intent.createChooser(i, "Elige un fondo"), PICK);
                    return true;
                } catch (Exception e) {
                    fileCb = null;
                    return false;
                }
            }
        });
        web.loadUrl("file:///android_asset/app.html");
        setContentView(web);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.evaluateJavascript("window.onAppResume&&onAppResume()", null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        IslandService s = IslandService.instance;
        if (s != null && s.view != null) s.view.setEdit(false);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == PICK && fileCb != null) {
            Uri[] r = null;
            if (res == RESULT_OK && data != null && data.getData() != null) r = new Uri[]{data.getData()};
            fileCb.onReceiveValue(r);
            fileCb = null;
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] results) {
        super.onRequestPermissionsResult(req, perms, results);
        web.evaluateJavascript("window.onAppResume&&onAppResume()", null);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        web.evaluateJavascript("window.goBack?goBack():false", v -> {
            if (!"true".equals(v)) MainActivity.super.onBackPressed();
        });
    }

    // ------------------------------------------------------------------ permisos

    boolean accOn() {
        if (IslandService.instance != null) return true;
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return s != null && s.contains(getPackageName() + "/");
    }

    boolean notifOn() {
        String s = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return s != null && s.contains(getPackageName() + "/");
    }

    boolean granted(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    boolean btOn() {
        boolean loc = granted(Manifest.permission.ACCESS_FINE_LOCATION);
        if (Build.VERSION.SDK_INT < 31) return loc;
        return granted(Manifest.permission.BLUETOOTH_CONNECT) && granted(Manifest.permission.BLUETOOTH_SCAN) && loc;
    }

    boolean batOn() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    boolean start(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    void appDetails() {
        start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
    }

    @SuppressLint("BatteryLife")
    void openPerm(String n) {
        switch (n) {
            case "acc":
                start(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                break;
            case "notif":
                start(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                break;
            case "bt":
                if (Build.VERSION.SDK_INT >= 31)
                    requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION}, BT);
                else requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, BT);
                break;
            case "bat":
                if (!start(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))))
                    start(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                break;
            case "auto": {
                Prefs.setFlag(this, "auto");
                Intent i = new Intent();
                i.setComponent(new ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"));
                if (!start(i)) appDetails();
                break;
            }
            case "popup": {
                Prefs.setFlag(this, "popup");
                Intent i = new Intent("miui.intent.action.APP_PERM_EDITOR");
                i.setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity");
                i.putExtra("extra_pkgname", getPackageName());
                if (!start(i)) appDetails();
                break;
            }
        }
    }

    // ------------------------------------------------------------------ puente con app.html

    class Bridge {
        @JavascriptInterface
        public String getSettings() {
            return Prefs.raw(MainActivity.this);
        }

        @JavascriptInterface
        public void saveSettings(String json) {
            Prefs.saveRaw(MainActivity.this, json);
            runOnUiThread(() -> {
                IslandService s = IslandService.instance;
                if (s != null && s.view != null) s.view.reloadPrefs();
            });
        }

        @JavascriptInterface
        public String perms() {
            try {
                JSONObject o = new JSONObject();
                o.put("acc", accOn());
                o.put("notif", notifOn());
                o.put("bt", btOn());
                o.put("bat", batOn());
                o.put("auto", Prefs.flag(MainActivity.this, "auto"));
                o.put("popup", Prefs.flag(MainActivity.this, "popup"));
                o.put("xiaomi", Build.MANUFACTURER.toLowerCase().contains("xiaomi") || Build.BRAND.toLowerCase().contains("redmi"));
                o.put("widthDp", getResources().getConfiguration().screenWidthDp);
                return o.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        @JavascriptInterface
        public void openPerm(String n) {
            runOnUiThread(() -> MainActivity.this.openPerm(n));
        }

        @JavascriptInterface
        public void openNotif(String pkg) {
            runOnUiThread(() -> {
                Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                i.putExtra(Settings.EXTRA_APP_PACKAGE, pkg);
                if (!start(i)) start(new Intent(Settings.ACTION_SETTINGS));
            });
        }

        @JavascriptInterface
        public void setEdit(boolean on) {
            runOnUiThread(() -> {
                IslandService s = IslandService.instance;
                if (s != null && s.view != null) s.view.setEdit(on);
            });
        }

        @JavascriptInterface
        public void demo(String what) {
            runOnUiThread(() -> {
                IslandService s = IslandService.instance;
                if (s != null && s.view != null) s.view.demo(what);
            });
        }
    }
}
