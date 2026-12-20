package com.dynamical.isla;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.os.BatteryManager;
import android.os.Build;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Dibuja la isla encima de todo y escucha lo que pasa en el móvil. */
public class IslandService extends AccessibilityService {

    static IslandService instance;

    WindowManager wm;
    IslandView view;
    WindowManager.LayoutParams lp;
    long lastDnd;
    int lastBat = -1;
    final Map<String, Integer> budLevel = new HashMap<>();
    final Set<String> torchSeen = new HashSet<>();
    CameraManager cam;
    AudioManager audio;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        view = new IslandView(this, this);
        lp = new WindowManager.LayoutParams(1, 1,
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
        view.landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        registerReceivers();
        listenTorch();
        listenMic();
        loadLaunchers();
        Hub.main.post(audioPoll);
        view.reloadPrefs();
    }

    public void refresh() {
        if (view != null) view.refresh();
    }

    void setWindow(int x, int y, int w, int h) {
        if (view == null || lp == null) return;
        if (lp.x == x && lp.y == y && lp.width == w && lp.height == h) return;
        lp.x = x; lp.y = y;
        lp.width = Math.max(1, w);
        lp.height = Math.max(1, h);
        try { wm.updateViewLayout(view, lp); } catch (Exception ignored) { }
    }

    /** En horizontal (vídeos, juegos) la isla se esconde. */
    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (view != null) view.setLandscape(c.orientation == Configuration.ORIENTATION_LANDSCAPE);
    }

    // ------------------------------------------------------------------ avisos del sistema

    static final String BT_BATTERY = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED";
    static final String BT_BATTERY_EXTRA = "android.bluetooth.device.extra.BATTERY_LEVEL";

    final BroadcastReceiver rx = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (view == null || i.getAction() == null) return;
            Prefs p = view.p;
            switch (i.getAction()) {
                case AudioManager.RINGER_MODE_CHANGED_ACTION: {
                    if (isInitialStickyBroadcast() || !p.fSound) return;
                    if (SystemClock.uptimeMillis() - lastDnd < 1500) return;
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
                case Intent.ACTION_BATTERY_CHANGED: {
                    int lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                    int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                    boolean plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
                    if (lvl < 0 || scale <= 0) return;
                    int pct = lvl * 100 / scale;
                    if (lastBat >= 0 && !plugged && p.fBatLow) {
                        for (int t : new int[]{20, 10, 5, 2}) {
                            if (pct <= t && lastBat > t) { view.flash("batlow", null, pct, true, 3500); break; }
                        }
                    }
                    lastBat = pct;
                    break;
                }
                case BluetoothDevice.ACTION_ACL_CONNECTED: {
                    if (!p.fBt) return;
                    BluetoothDevice d = device(i);
                    if (isAudio(d)) {
                        int lvl = budBattery(d);
                        if (d != null) budLevel.put(d.getAddress(), lvl);
                        view.flash("buds", name(d), lvl, true, 4000);
                        budsName = name(d);
                        budsConnected = true;
                        bleLevel = -1;
                        scanBuds(); // AirPods y muchas imitaciones anuncian su batería por Bluetooth
                    } else {
                        view.flash("bt", name(d), 3000);
                    }
                    break;
                }
                case BluetoothDevice.ACTION_ACL_DISCONNECTED: {
                    BluetoothDevice d = device(i);
                    if (d != null) budLevel.remove(d.getAddress());
                    if (isAudio(d)) { budsConnected = false; stopScan(); Hub.main.removeCallbacks(rescan); }
                    if (p.fBt) view.flash("btOff", name(d), 2400);
                    break;
                }
                case BT_BATTERY: {
                    if (!p.fBt) return;
                    BluetoothDevice d = device(i);
                    int lvl = i.getIntExtra(BT_BATTERY_EXTRA, -1);
                    if (d == null || lvl < 0) return;
                    Integer old = budLevel.get(d.getAddress());
                    budLevel.put(d.getAddress(), lvl);
                    // primera vez tras conectar, o al bajar de 10 en 10 (y en 5)
                    boolean show = old == null || old < 0 || (lvl / 10 < old / 10) || (lvl <= 5 && old > 5);
                    if (show) view.flash("buds", name(d), lvl, true, 4000);
                    gotSystemLevel = true;
                    break;
                }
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
                    if (Hub.locked) view.faceScan();
                    break;
                }
                case Intent.ACTION_USER_PRESENT:
                    if (view.faceOk()) {
                        view.postDelayed(() -> { Hub.locked = false; Hub.unlocking = false; view.refresh(); }, 1100);
                    } else if (Hub.locked && p.fLock) {
                        Hub.unlocking = true;
                        view.refresh();
                        view.postDelayed(() -> { Hub.locked = false; Hub.unlocking = false; view.refresh(); }, 750);
                    } else {
                        Hub.locked = false;
                        view.refresh();
                    }
                    break;
            }
        }
    };

    BluetoothDevice device(Intent i) {
        try { return i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE); } catch (Exception e) { return null; }
    }

    String name(BluetoothDevice d) {
        if (d == null) return "Bluetooth";
        try {
            String n = null;
            if (Build.VERSION.SDK_INT >= 30) n = d.getAlias();
            if (n == null) n = d.getName();
            return n == null ? "Bluetooth" : n;
        } catch (SecurityException e) {
            return "Bluetooth";
        }
    }

    boolean isAudio(BluetoothDevice d) {
        try {
            BluetoothClass bc = d == null ? null : d.getBluetoothClass();
            if (bc == null) return false;
            return bc.getMajorDeviceClass() == BluetoothClass.Device.Major.AUDIO_VIDEO;
        } catch (SecurityException e) {
            return false;
        }
    }

    /** Batería de los auriculares (Android la tiene, pero escondida). -1 si no se sabe. */
    int budBattery(BluetoothDevice d) {
        if (d == null) return -1;
        try {
            Object v = d.getClass().getMethod("getBatteryLevel").invoke(d);
            return v instanceof Integer ? (Integer) v : -1;
        } catch (Throwable e) {
            return -1;
        }
    }

    // ------------------------------------------------------------------ batería de AirPods por Bluetooth LE

    boolean budsConnected, scanning, gotSystemLevel;
    String budsName = "AirPods";
    int bleLevel = -1;
    BluetoothLeScanner scanner;
    final Runnable stopScanR = this::stopScan;
    final Runnable rescan = this::scanBuds;

    final ScanCallback scanCb = new ScanCallback() {
        @Override
        public void onScanResult(int type, ScanResult r) {
            ScanRecord rec = r.getScanRecord();
            if (rec == null || r.getRssi() < -68) return; // solo los que están pegados al móvil
            int lvl = parsePods(rec.getManufacturerSpecificData(76));
            if (lvl < 0) return;
            stopScan();
            int old = bleLevel;
            bleLevel = lvl;
            boolean show = old < 0 || (lvl / 10 < old / 10) || (lvl <= 5 && old > 5);
            if (show && view != null && !gotSystemLevel) view.flash("buds", budsName, lvl, true, 4000);
        }
    };

    void scanBuds() {
        if (view == null || !view.p.fBt || !budsConnected || scanning) return;
        try {
            BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
            BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
            if (ad == null || !ad.isEnabled()) return;
            scanner = ad.getBluetoothLeScanner();
            if (scanner == null) return;
            ScanFilter f = new ScanFilter.Builder().setManufacturerData(76, new byte[]{7}, new byte[]{(byte) 0xFF}).build();
            ScanSettings s = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
            scanner.startScan(Collections.singletonList(f), s, scanCb);
            scanning = true;
            Hub.main.postDelayed(stopScanR, 12000);
        } catch (Exception ignored) {
        }
        Hub.main.removeCallbacks(rescan);
        Hub.main.postDelayed(rescan, 4 * 60_000); // volver a mirar cada 4 minutos
    }

    void stopScan() {
        Hub.main.removeCallbacks(stopScanR);
        if (!scanning) return;
        scanning = false;
        try { scanner.stopScan(scanCb); } catch (Exception ignored) { }
    }

    /** Lee el anuncio "proximity pairing" de Apple: batería de cada auricular. Devuelve el más bajo. */
    static int parsePods(byte[] d) {
        if (d == null || d.length != 27 || d[0] != 7) return -1;
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02X", b));
        String s = sb.toString();
        try {
            boolean flip = (Integer.parseInt("" + s.charAt(10), 16) & 0x2) == 0;
            int left = Integer.parseInt("" + s.charAt(flip ? 12 : 13), 16);
            int right = Integer.parseInt("" + s.charAt(flip ? 13 : 12), 16);
            int l = pod(left), r = pod(right);
            if (l < 0 && r < 0) return -1;
            if (l < 0) return r;
            if (r < 0) return l;
            return Math.min(l, r);
        } catch (Exception e) {
            return -1;
        }
    }

    static int pod(int v) {
        if (v == 10) return 100;
        if (v >= 0 && v < 10) return v * 10 + 5;
        return -1;
    }

    void registerReceivers() {
        IntentFilter f = new IntentFilter();
        f.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
        f.addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED);
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        f.addAction(BT_BATTERY);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(rx, f);
    }

    // ------------------------------------------------------------------ linterna

    final CameraManager.TorchCallback torchCb = new CameraManager.TorchCallback() {
        @Override
        public void onTorchModeChanged(String id, boolean on) {
            if (!torchSeen.contains(id)) { torchSeen.add(id); return; } // la primera es el estado actual
            if (view == null || !view.p.fTorch) return;
            if (on) view.flash("torch", null, 2400);
            else view.flash("torchOff", null, 1800);
        }
    };

    void listenTorch() {
        try {
            cam = (CameraManager) getSystemService(CAMERA_SERVICE);
            cam.registerTorchCallback(torchCb, Hub.main);
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ micrófono (grabadora, notas de voz)

    final AudioManager.AudioRecordingCallback recCb = new AudioManager.AudioRecordingCallback() {
        @Override
        public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
            checkMic(configs);
        }
    };

    void listenMic() {
        try {
            audio = (AudioManager) getSystemService(AUDIO_SERVICE);
            audio.registerAudioRecordingCallback(recCb, Hub.main);
            checkMic(audio.getActiveRecordingConfigurations());
        } catch (Exception ignored) {
        }
    }

    void checkMic(List<AudioRecordingConfiguration> configs) {
        boolean rec = false;
        if (configs != null) {
            for (AudioRecordingConfiguration c : configs) {
                int src = c.getClientAudioSource();
                if (src == MediaRecorder.AudioSource.VOICE_RECOGNITION || src == 1999 /* palabra clave "Ok Google" */) continue;
                if (Build.VERSION.SDK_INT >= 29 && c.isClientSilenced()) continue;
                rec = true;
            }
        }
        if (Hub.call != null) rec = false; // en llamada ya sale la llamada
        if (rec && Hub.recStart == 0) {
            Hub.recStart = System.currentTimeMillis();
            if (view != null) view.peek("rec", 4000);
        } else if (!rec && Hub.recStart != 0) {
            Hub.recStart = 0;
        }
        if (view != null) view.refresh();
    }

    // ------------------------------------------------------------------ limpieza

    void cleanup() {
        try { unregisterReceiver(rx); } catch (Exception ignored) { }
        try { if (cam != null) cam.unregisterTorchCallback(torchCb); } catch (Exception ignored) { }
        stopScan();
        Hub.main.removeCallbacks(rescan);
        Hub.main.removeCallbacks(audioPoll);
        try { if (audio != null) audio.unregisterAudioRecordingCallback(recCb); } catch (Exception ignored) { }
        if (view != null) {
            try { wm.removeView(view); } catch (Exception ignored) { }
        }
        view = null;
        if (instance == this) instance = null;
    }

    @Override
    public boolean onUnbind(Intent intent) { cleanup(); return super.onUnbind(intent); }

    @Override
    public void onDestroy() { cleanup(); super.onDestroy(); }

    // ------------------------------------------------------------------ qué app está abierta y si suena

    final Set<String> launchers = new HashSet<>();

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null || e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || e.getPackageName() == null) return;
        String pk = e.getPackageName().toString();
        if (pk.equals(getPackageName()) || pk.equals("com.android.systemui") || pk.equals("android")) return;
        Hub.fgPkg = pk;
    }

    void loadLaunchers() {
        try {
            Intent h = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            for (android.content.pm.ResolveInfo ri : getPackageManager().queryIntentActivities(h, 0))
                launchers.add(ri.activityInfo.packageName);
        } catch (Exception ignored) {
        }
    }

    boolean realApp(String pk) {
        return pk != null && !pk.isEmpty() && !launchers.contains(pk) && !pk.equals(getPackageName())
                && !pk.startsWith("com.android.settings") && !pk.equals("com.miui.securitycenter");
    }

    final Runnable audioPoll = new Runnable() {
        @Override
        public void run() {
            checkAppAudio();
            Hub.main.postDelayed(this, 1000);
        }
    };

    /** YouTube, TikTok, Instagram…: logo de la app y ondas (verdes si suena, grises en pausa). */
    void checkAppAudio() {
        if (audio == null || view == null) return;
        boolean active = audio.isMusicActive();
        Hub.Music m = Hub.music;
        boolean session = m != null && m.ctl != null && m.playing;
        Hub.AppAudio a = Hub.appAudio;
        long now = System.currentTimeMillis();
        if (session || Hub.call != null) {
            if (a != null) { Hub.appAudio = null; view.refresh(); }
            return;
        }
        if (active) {
            if (a == null || !a.playing) {
                String pk = a != null ? a.pkg : Hub.fgPkg;
                if (!realApp(pk)) return;
                Hub.AppAudio n = new Hub.AppAudio();
                n.pkg = pk;
                n.playing = true;
                Hub.appAudio = n;
                view.refresh();
            }
        } else if (a != null && a.playing) {
            a.playing = false;
            a.changedAt = now;
            view.refresh();
        } else if (a != null && now - a.changedAt > 6000) {
            Hub.appAudio = null;
            view.refresh();
        }
    }

    int rotation() {
        try { return wm.getDefaultDisplay().getRotation(); } catch (Exception e) { return 0; }
    }

    @Override
    public void onInterrupt() { }
}
