package com.dynamical.isla;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.media.AudioManager;
import android.os.Build;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/**
 * Servicio de accesibilidad: así la isla se dibuja encima de todo, también en la
 * pantalla de bloqueo, y Xiaomi no la cierra tan fácil.
 */
public class IslandService extends AccessibilityService {

    static IslandService instance;

    WindowManager wm;
    IslandView view;
    WindowManager.LayoutParams lp;
    long lastDnd;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        view = new IslandView(this, this);
        lp = new WindowManager.LayoutParams(
                1, 1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        try {
            wm.addView(view, lp);
        } catch (Exception e) {
            view = null;
            return;
        }
        KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        Hub.locked = km != null && km.isKeyguardLocked();
        registerReceivers();
        view.reloadPrefs();
    }

    public void refresh() {
        if (view != null) view.refresh();
    }

    void setWindow(int x, int y, int w, int h) {
        if (view == null || lp == null) return;
        if (lp.x == x && lp.y == y && lp.width == w && lp.height == h) return;
        lp.x = x;
        lp.y = y;
        lp.width = Math.max(1, w);
        lp.height = Math.max(1, h);
        try {
            wm.updateViewLayout(view, lp);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ avisos del sistema

    final BroadcastReceiver rx = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (view == null || i.getAction() == null) return;
            Prefs p = view.p;
            switch (i.getAction()) {
                case AudioManager.RINGER_MODE_CHANGED_ACTION: {
                    if (isInitialStickyBroadcast() || !p.fSound) return;
                    if (SystemClock.uptimeMillis() - lastDnd < 1500) return; // lo provocó el modo nocturno
                    int mode = i.getIntExtra(AudioManager.EXTRA_RINGER_MODE, AudioManager.RINGER_MODE_NORMAL);
                    view.flash(mode == AudioManager.RINGER_MODE_NORMAL ? "ring" : "noring", null, 2400);
                    break;
                }
                case NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED: {
                    if (!p.fDnd) return;
                    lastDnd = SystemClock.uptimeMillis();
                    NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                    boolean on = nm.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL;
                    view.flash(on ? "nocheOn" : "nocheOff", null, 2400);
                    break;
                }
                case Intent.ACTION_POWER_CONNECTED:
                    if (p.fCharge) view.flash("carga", null, 2800);
                    break;
                case BluetoothDevice.ACTION_ACL_CONNECTED:
                    if (p.fBt) view.flash("btOn", btName(i), 3000);
                    break;
                case BluetoothDevice.ACTION_ACL_DISCONNECTED:
                    if (p.fBt) view.flash("btOff", btName(i), 2400);
                    break;
                case Intent.ACTION_SCREEN_OFF:
                    Hub.locked = true;
                    Hub.unlocking = false;
                    view.collapse();
                    view.refresh();
                    break;
                case Intent.ACTION_SCREEN_ON: {
                    KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
                    Hub.locked = km != null && km.isKeyguardLocked();
                    view.refresh();
                    break;
                }
                case Intent.ACTION_USER_PRESENT:
                    if (Hub.locked && p.fLock) {
                        Hub.unlocking = true;
                        view.refresh();
                        view.postDelayed(() -> {
                            Hub.locked = false;
                            Hub.unlocking = false;
                            view.refresh();
                        }, 750);
                    } else {
                        Hub.locked = false;
                        view.refresh();
                    }
                    break;
            }
        }
    };

    String btName(Intent i) {
        try {
            BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (d == null) return "Bluetooth";
            String n = null;
            if (Build.VERSION.SDK_INT >= 30) n = d.getAlias();
            if (n == null) n = d.getName();
            return n == null ? "Bluetooth" : n;
        } catch (SecurityException e) {
            return "Bluetooth";
        }
    }

    void registerReceivers() {
        IntentFilter f = new IntentFilter();
        f.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        f.addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED);
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(rx, f);
    }

    void cleanup() {
        try { unregisterReceiver(rx); } catch (Exception ignored) { }
        if (view != null) {
            try { wm.removeView(view); } catch (Exception ignored) { }
        }
        view = null;
        if (instance == this) instance = null;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        cleanup();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        cleanup();
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override
    public void onInterrupt() { }
}
