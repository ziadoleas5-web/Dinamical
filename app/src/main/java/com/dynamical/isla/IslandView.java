package com.dynamical.isla;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.provider.AlarmClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * La isla. Regla de oro: lo pequeño va a los lados de la cámara y lo grande va
 * debajo de la cámara, así nunca tapa nada.
 */
public class IslandView extends View {

    static final int WHITE = 0xFFFFFFFF, GREEN = 0xFF30D158, RED = 0xFFFF3B30, ORANGE = 0xFFFF9F0A,
            GRAY = 0xFF8E8E93, PURPLE = 0xFFBF5AF2, YELLOW = 0xFFFFD60A, BLUE = 0xFF0A84FF, DARK = 0xFF2C2C2E;

    final IslandService svc;
    final float dp;
    Prefs p;

    // tamaño animado
    float aw, ah, vw, vh, tw, th, rad, trad;
    boolean animating;
    long lastNs;

    String key = "idle", secondary;
    boolean big;            // true = forma grande (contenido debajo de la cámara)
    float sideW;            // ancho de cada lado en modo pequeño
    long keyAt;

    // avisos cortos
    String trans, transText;
    int transNum = -1;
    boolean transOk = true;
    long transAt;
    final Runnable endTrans = () -> { trans = null; refresh(); };

    String expanded;        // "music","disc","call","timer","rec","live"
    boolean autoOpen;
    final Runnable autoClose = () -> {
        if (autoOpen) { expanded = null; autoOpen = false; refresh(); }
    };

    Hub.Noti noti;
    boolean notiFull;
    final Runnable notiEnd = () -> { if (!notiFull) { noti = null; refresh(); } };

    int face;               // 0 nada, 1 mirando, 2 bien
    long faceAt;
    final Runnable faceEnd = () -> { face = 0; refresh(); };

    boolean edit, landscape;
    long bounceAt, unlockAt, lastTap;
    int winX, winY, winW, winH;
    final int[] loc = new int[2];
    Runnable pendingTap;
    boolean picking, rulerDrag, longDone;
    int pickMode;                 // 0 temporizador, 1 cronómetro, 2 alarma
    int pickMin = 15, alarmMin = -1;
    float dragStartVal;
    final RectF ruler = new RectF();
    final Runnable longPress = () -> { longDone = true; openPicker(pickMode); };

    final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), border = new Paint(Paint.ANTI_ALIAS_FLAG),
            dash = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
            bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    final TextPaint txt = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    final Typeface bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD),
            light = Typeface.create("sans-serif-light", Typeface.NORMAL),
            regular = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL);

    static class Btn {
        final RectF r; final String id;
        Btn(RectF r, String id) { this.r = r; this.id = id; }
    }
    final List<Btn> btns = new ArrayList<>();

    public IslandView(Context ctx, IslandService svc) {
        super(ctx);
        this.svc = svc;
        dp = ctx.getResources().getDisplayMetrics().density;
        bg.setColor(Color.BLACK);
        border.setStyle(Paint.Style.STROKE);
        dash.setStyle(Paint.Style.STROKE);
        dash.setColor(ORANGE);
        dash.setStrokeWidth(2 * dp);
        dash.setPathEffect(new DashPathEffect(new float[]{8 * dp, 5 * dp}, 0));
        txt.setTypeface(bold);
        p = Prefs.load(ctx);
    }

    // ================================================================== estado

    public void reloadPrefs() { p = Prefs.load(getContext()); refresh(); }

    public void setEdit(boolean on) { edit = on; refresh(); }

    public void setLandscape(boolean on) { landscape = on; refresh(); }

    float screenW() { return getResources().getDisplayMetrics().widthPixels; }

    float cxPx() { return p.cx < 0 ? screenW() / 2f : p.cx * dp; }

    float H() { return p.h * dp; }

    float W() { return p.w * dp; }

    boolean showCall() { return Hub.call != null && p.fCalls && !"sistema".equals(p.callMode); }

    boolean ringing() { return showCall() && Hub.call.ringing; }

    boolean alarmOn() { return Hub.alarm != null && p.fAlarm; }

    boolean screenRec() { return Hub.live != null && "screen".equals(Hub.live.kind); }

    boolean recOn() {
        return p.fRec && (Hub.recStart > 0 || (Hub.live != null && ("rec".equals(Hub.live.kind) || "screen".equals(Hub.live.kind))));
    }

    boolean liveOn() {
        Hub.Live l = Hub.live;
        if (l != null && l.expire > 0 && System.currentTimeMillis() > l.expire) { Hub.live = null; return false; }
        return l != null && p.fLive && !"rec".equals(l.kind) && !"screen".equals(l.kind);
    }

    final java.util.Set<String> hidden = new java.util.HashSet<>();
    String front;   // lo que pusiste delante deslizando a la izquierda

    boolean musicVisible() {
        Hub.Music m = Hub.music;
        return m != null && p.fMusic && (m.playing || m.pausedAt == 0 || System.currentTimeMillis() - m.pausedAt < 10_000);
    }

    /** Actividades que hay ahora, en orden de importancia (sin las que quitaste). */
    java.util.List<String> present() {
        java.util.List<String> l = new java.util.ArrayList<>();
        if (recOn()) l.add("rec");
        if (liveOn()) l.add("live");
        if (Hub.timer != null && p.fTimer) l.add("timer");
        if (musicVisible()) l.add("music");
        if (Hub.appAudio != null && p.fMusic) l.add("app");
        l.removeAll(hidden);
        if (front != null && l.remove(front)) l.add(0, front);
        return l;
    }

    String primary() {
        if (showCall()) return "call";
        if (Hub.locked && p.fLock) return "lock";
        java.util.List<String> l = present();
        return l.isEmpty() ? null : l.get(0);
    }

    public void unhide(String type) { hidden.remove(type); }

    String second(String pr) {
        if ("lock".equals(pr) && musicVisible()) return "music";
        if ("call".equals(pr) || "lock".equals(pr)) {
            java.util.List<String> l = present();
            return l.isEmpty() ? null : l.get(0);
        }
        java.util.List<String> l = present();
        return l.size() > 1 ? l.get(1) : null;
    }

    String compactKey(String pr) {
        if (pr == null) return "idle";
        switch (pr) {
            case "call": return "cc";
            case "lock": return "lk";
            case "rec": return screenRec() ? "sc" : "rc";
            case "live": return "nav".equals(Hub.live.kind) ? "nav" : "clock".equals(Hub.live.kind) ? "sw" : "lv";
            case "timer": return "tc";
            case "music": return "mc";
            case "app": return "aa";
        }
        return "idle";
    }

    String bigKey(String e) {
        switch (e) {
            case "music": return Hub.music != null && p.fMusic ? "mx" : null;
            case "disc": return Hub.music != null && p.fMusic ? "disc" : null;
            case "call": return showCall() && !Hub.call.ringing ? "ca" : null;
            case "timer": return Hub.timer != null && p.fTimer ? "tx" : null;
            case "rec": return recOn() ? (screenRec() ? "scx" : "rx") : null;
            case "live":
                if (!liveOn()) return null;
                return "nav".equals(Hub.live.kind) ? "navx" : "clock".equals(Hub.live.kind) ? "swx" : "lvx";
        }
        return null;
    }

    void compute() {
        secondary = null;
        big = true;
        if (landscape) { big = false; key = ringing() ? "landCall" : "land"; return; }
        if (picking) { key = "pick"; return; }
        if (face == 1) { key = "face"; return; }
        if (face == 2) { key = "faceok"; return; }
        if (trans != null) {
            if ("torch".equals(trans) || "wallet".equals(trans) || "buds".equals(trans) || "bt".equals(trans) || "recSaved".equals(trans)) { key = "t:" + trans; return; }
            big = false; key = "t:" + trans; return;
        }
        if (ringing()) { key = "cr"; return; }
        if (alarmOn()) { key = "alx"; return; }
        if (noti != null) { key = notiFull ? "nf" : "np"; return; }
        if (expanded != null) {
            String k = bigKey(expanded);
            if (k != null) { key = k; return; }
            expanded = null;
            autoOpen = false;
        }
        big = false;
        String pr = primary();
        key = compactKey(pr);
        if (!"idle".equals(key)) secondary = second(pr);
    }

    // ================================================================== medidas

    /** Alto extra para que el contenido grande quede debajo de la cámara. */
    float head() { return H() + 8 * dp; }

    /** {ancho, alto, radio} de la forma objetivo. */
    float[] target() {
        float SW = screenW(), full = SW - 14 * dp;
        if (!big) {
            if ("idle".equals(key)) return new float[]{W(), H(), H() / 2};
            if ("land".equals(key)) return new float[]{H(), W(), H() / 2};
            if ("landCall".equals(key)) return new float[]{156 * dp, 50 * dp, 25 * dp};
            // música y apps con sonido: con el tamaño que tú diseñaste
            if ("mc".equals(key) || "aa".equals(key)) return new float[]{W(), H(), H() / 2};
            sideW = sides();
            float w = Math.min(SW - 12 * dp, W() + 2 * (sideW + pad()));
            return new float[]{w, H(), H() / 2};
        }
        switch (key) {
            case "face": case "faceok": return new float[]{124 * dp, Math.max(124 * dp, head() + 92 * dp), 38 * dp};
            case "t:torch": return new float[]{176 * dp, head() + 190 * dp, 46 * dp};
            case "disc": return new float[]{190 * dp, 190 * dp, 95 * dp};
            case "mx": return new float[]{full, head() + 130 * dp, 44 * dp};
            case "cr": return new float[]{full, head() + 62 * dp, 40 * dp};
            case "ca": return new float[]{full, head() + 112 * dp, 40 * dp};
            case "alx": return new float[]{full, head() + 66 * dp, 40 * dp};
            case "tx": case "swx": return new float[]{full, head() + 58 * dp, 40 * dp};
            case "rx": return new float[]{full, head() + 60 * dp, 40 * dp};
            case "navx": case "lvx": return new float[]{full, head() + 84 * dp, 40 * dp};
            case "np": return new float[]{full, head() + 62 * dp, 40 * dp};
            case "nf": return new float[]{full, head() + notiFullH(full), 38 * dp};
            case "t:wallet": return new float[]{full, head() + 96 * dp, 40 * dp};
            case "t:buds": case "t:bt": return new float[]{full, head() + 56 * dp, 40 * dp};
            case "pick": return new float[]{full, head() + 186 * dp, 42 * dp};
            case "t:recSaved": return new float[]{full, head() + 104 * dp, 40 * dp};
            case "scx": return new float[]{full, head() + 60 * dp, 40 * dp};
        }
        return new float[]{W(), H(), H() / 2};
    }

    float pad() { return H() * 0.3f; }

    RectF rectFor(float w, float h) {
        if ("land".equals(key) || "landCall".equals(key)) {
            // en horizontal la cámara queda en un lado: pastilla vertical encima de ella
            float SH = getResources().getDisplayMetrics().heightPixels;
            int rot = svc.rotation();
            float x = rot == android.view.Surface.ROTATION_270 ? screenW() - p.top * dp - w : p.top * dp;
            return new RectF(x, SH / 2f - h / 2f, x + w, SH / 2f + h / 2f);
        }
        float SW = screenW(), m = 6 * dp;
        float left = cxPx() - w / 2f;
        left = Math.max(m, Math.min(SW - m - w, left));
        float top = p.top * dp;
        return new RectF(left, top, left + w, top + h);
    }

    RectF bubbleRect(RectF r) {
        float s = r.height();
        float w = s;
        if ("timer".equals(secondary)) {
            txt.setTypeface(bold); txt.setTextSize(ts());
            w = s * 0.32f + is() + 4 * dp + txt.measureText(timerShort()) + s * 0.32f;
        }
        float left = Math.min(screenW() - w - 4 * dp, r.right + 6 * dp);
        return new RectF(left, r.top, left + w, r.top + s);
    }

    public void refresh() {
        if (p == null) p = Prefs.load(getContext());
        if (!p.active || (landscape && p.hideLand)) {
            setVisibility(GONE);
            svc.setWindow(0, -10, 1, 1);
            return;
        }
        setVisibility(VISIBLE);
        String old = key;
        compute();
        if (!key.equals(old)) keyAt = SystemClock.uptimeMillis();
        if ("lk".equals(key) && Hub.unlocking && unlockAt == 0) unlockAt = SystemClock.uptimeMillis();
        if (!Hub.unlocking) unlockAt = 0;
        float[] t = target();
        tw = t[0]; th = t[1]; trad = t[2];
        if (aw <= 0 || key.startsWith("land") || old.startsWith("land")) { aw = tw; ah = th; rad = trad; vw = 0; vh = 0; }
        animating = true;
        lastNs = 0;
        fitWindow(true);
        invalidate();
    }

    void fitWindow(boolean union) {
        RectF u = rectFor(aw, ah);
        RectF t = rectFor(tw, th);
        if (union) u.union(t);
        if (secondary != null) u.union(bubbleRect(union ? t : rectFor(aw, ah)));
        float pd = (p.bw + 7) * dp;
        winX = (int) Math.floor(u.left - pd);
        winY = (int) Math.floor(u.top - pd);
        winW = (int) Math.ceil(u.width() + 2 * pd);
        winH = (int) Math.ceil(u.height() + 2 * pd);
        svc.setWindow(winX, winY, winW, winH);
    }

    // ================================================================== acciones de fuera

    public void flash(String type, String text, int ms) { flash(type, text, -1, true, ms); }

    public void flash(String type, String text, int num, boolean ok, int ms) {
        if (p == null || !p.active) return;
        trans = type; transText = text; transNum = num; transOk = ok;
        transAt = SystemClock.uptimeMillis();
        removeCallbacks(endTrans);
        postDelayed(endTrans, ms);
        refresh();
    }

    /** Se pone grande unos segundos y luego vuelve a pequeño. */
    public void peek(String what, int ms) {
        if (what != null) hidden.remove(what);
        if (p == null || !p.active || ringing() || alarmOn() || trans != null || noti != null) return;
        if (expanded != null && !autoOpen) return; // el usuario lo abrió: no molestar
        expanded = what;
        autoOpen = true;
        removeCallbacks(autoClose);
        postDelayed(autoClose, ms);
        refresh();
    }

    public void showNoti(Hub.Noti n) {
        if (p == null || !p.active || !p.fNoti || ringing() || alarmOn()) return;
        if (n.pkg.equals(Hub.fgPkg)) return; // ya estás en esa app: no molestar
        noti = n;
        notiFull = false;
        expanded = null;
        removeCallbacks(notiEnd);
        postDelayed(notiEnd, 4500);
        refresh();
    }

    public void wallet(boolean ok, String text) {
        if (p != null && p.fWallet) flash("wallet", text, -1, ok, 4500);
    }

    public void faceScan() {
        if (p == null || !p.fFace || !p.fLock) return;
        face = 1;
        faceAt = SystemClock.uptimeMillis();
        removeCallbacks(faceEnd);
        postDelayed(faceEnd, 4000);
        refresh();
    }

    /** Devuelve true si estaba mirando la cara (y enseña el tic). */
    public boolean faceOk() {
        if (face != 1) return false;
        face = 2;
        faceAt = SystemClock.uptimeMillis();
        removeCallbacks(faceEnd);
        postDelayed(faceEnd, 1100);
        refresh();
        return true;
    }

    public void openPicker(int mode) {
        if (p == null || !p.active) return;
        picking = true;
        pickMode = mode;
        if (alarmMin < 0) {
            java.util.Calendar cal = java.util.Calendar.getInstance();
            alarmMin = ((cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE) + 60) / 5 * 5) % 1440;
        }
        expanded = null;
        noti = null;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        refresh();
    }

    public void collapse() {
        if (picking) { picking = false; refresh(); return; }
        boolean ch = false;
        if (notiFull || noti != null) { noti = null; notiFull = false; ch = true; }
        if (expanded != null) { expanded = null; autoOpen = false; ch = true; }
        if (ch) refresh();
    }

    // ================================================================== demostraciones

    public void demo(String what) {
        long now = System.currentTimeMillis();
        switch (what) {
            case "music": {
                Hub.Music m = new Hub.Music();
                m.title = "Canción de prueba"; m.artist = "Dynamical"; m.playing = true; m.musicApp = true;
                m.duration = 203000; m.updateTime = SystemClock.elapsedRealtime();
                Hub.music = m;
                peek("music", 5000);
                break;
            }
            case "pause":
                if (Hub.music != null) act("pp");
                else if (Hub.appAudio != null) { Hub.appAudio.playing = !Hub.appAudio.playing; refresh(); }
                else demo("music");
                break;
            case "app": {
                Hub.AppAudio a = new Hub.AppAudio();
                a.pkg = "com.android.chrome"; a.playing = true;
                Hub.appAudio = a;
                refresh();
                break;
            }
            case "wa": {
                Hub.Music m = new Hub.Music();
                m.title = "Mamá"; m.artist = "Audio de WhatsApp"; m.playing = true; m.whatsapp = true;
                m.pkg = "com.whatsapp"; m.duration = 42000; m.updateTime = SystemClock.elapsedRealtime();
                Hub.music = m;
                peek("music", 5000);
                break;
            }
            case "call": {
                Hub.Call c = new Hub.Call();
                c.who = "Mamá"; c.app = "WhatsApp"; c.pkg = "com.whatsapp"; c.ringing = true;
                Hub.call = c;
                refresh();
                break;
            }
            case "ring": flash("ring", null, 2400); break;
            case "noring": flash("noring", null, 2400); break;
            case "dndOn": flash("nocheOn", null, 2400); break;
            case "dndOff": flash("nocheOff", null, 2400); break;
            case "bt": flash("bt", "JBL Flip 5", 3000); break;
            case "buds": flash("buds", "AirPods 4", 90, true, 4000); break;
            case "budsLow": flash("buds", "AirPods 4", 10, true, 4000); break;
            case "btOff": flash("btOff", "AirPods 4", 2400); break;
            case "charge": flash("carga", null, 2800); break;
            case "batlow": flash("batlow", null, 19, true, 3500); break;
            case "torch": flash("torch", null, 2400); break;
            case "timer10": {
                Hub.Timer t = new Hub.Timer();
                t.key = "demo"; t.end = now + 10500; t.total = 10500;
                Hub.timer = t;
                peek("timer", 4000);
                break;
            }
            case "timer": {
                Hub.Timer t = new Hub.Timer();
                t.key = "demo"; t.end = now + 12 * 60_000; t.total = 12 * 60_000;
                Hub.timer = t;
                peek("timer", 5000);
                break;
            }
            case "stopwatch": {
                Hub.Live l = new Hub.Live();
                l.kind = "clock"; l.key = "demo"; l.pkg = "com.android.deskclock"; l.title = "Cronómetro";
                l.hasChrono = true; l.chrono = now; l.a1t = "Pausar"; l.a2t = "Vuelta";
                Hub.live = l;
                peek("live", 5000);
                break;
            }
            case "nav": {
                Hub.Live l = new Hub.Live();
                l.kind = "nav"; l.key = "demo"; l.pkg = "com.google.android.apps.maps";
                l.title = "300 m"; l.text = "Gira a la derecha en Calle 72"; l.sub = "12 min · 4,2 km";
                Hub.live = l;
                peek("live", 5000);
                break;
            }
            case "score": {
                Hub.Live l = new Hub.Live();
                l.kind = "lv"; l.key = "demo"; l.pkg = "com.android.chrome";
                l.title = "Real Madrid 2 - 1 Barcelona"; l.text = "Descanso · 45'";
                Hub.live = l;
                peek("live", 5000);
                break;
            }
            case "ride": {
                Hub.Live l = new Hub.Live();
                l.kind = "lv"; l.key = "demo"; l.pkg = "com.android.chrome";
                l.title = "Tu conductor llega en 3 min"; l.text = "Toyota blanco · ABC123"; l.prog = 70; l.max = 100;
                Hub.live = l;
                peek("live", 5000);
                break;
            }
            case "pick0": openPicker(0); break;
            case "pick1": openPicker(1); break;
            case "pick2": openPicker(2); break;
            case "screen": {
                Hub.Live l = new Hub.Live();
                l.kind = "screen"; l.key = "demo"; l.pkg = "com.miui.screenrecorder"; l.title = "Grabación de pantalla";
                l.hasChrono = true; l.chrono = now; l.a1t = "Detener";
                Hub.live = l;
                peek("rec", 5000);
                break;
            }
            case "rec": {
                Hub.Live l = new Hub.Live();
                l.kind = "rec"; l.key = "demo"; l.pkg = "com.android.soundrecorder"; l.title = "Grabando";
                l.hasChrono = true; l.chrono = now; l.a1t = "Pausar"; l.a2t = "Detener";
                Hub.live = l;
                Hub.recStart = now;
                peek("rec", 5000);
                postDelayed(() -> { if (Hub.live != null && "demo".equals(Hub.live.key) && "rec".equals(Hub.live.kind)) { Hub.lastRecKind = "rec"; Hub.lastRecDur = 12000; Hub.live = null; Hub.recStart = 0; Hub.lastRecPkg = "com.android.soundrecorder"; flash("recSaved", null, 6000); } }, 12000);
                break;
            }
            case "alarm": {
                Hub.Live l = new Hub.Live();
                l.kind = "alarm"; l.key = "demo"; l.title = "7:00"; l.text = "Despertador";
                l.a1t = "Posponer"; l.a2t = "Descartar";
                Hub.alarm = l;
                refresh();
                break;
            }
            case "noti": {
                Hub.Noti n = new Hub.Noti();
                n.key = "demo"; n.pkg = "com.android.chrome"; n.app = "Snapchat"; n.title = "Carlos";
                n.text = "¡Ey! ¿Vienes esta tarde al partido? Llevo el balón nuevo y los demás ya están allí.";
                showNoti(n);
                break;
            }
            case "wallet": wallet(true, "Pago de 12.500 $ en Burger King"); break;
            case "walletFail": wallet(false, "Pago rechazado"); break;
            case "face": {
                Hub.locked = true; refresh();
                boolean was = p.fFace; p.fFace = true; faceScan(); p.fFace = was;
                postDelayed(() -> { if (faceOk()) postDelayed(() -> { Hub.locked = false; refresh(); }, 1100); }, 1800);
                break;
            }
            case "lock": {
                Hub.locked = true; Hub.unlocking = false; refresh();
                postDelayed(() -> { Hub.unlocking = true; refresh(); }, 8000);
                postDelayed(() -> { Hub.locked = false; Hub.unlocking = false; refresh(); }, 8800);
                break;
            }
            case "clear":
                Hub.music = null; Hub.call = null; Hub.timer = null; Hub.live = null; Hub.alarm = null;
                Hub.recStart = 0; Hub.appAudio = null; expanded = null; noti = null; trans = null; face = 0;
                refresh();
                break;
        }
    }

    // ================================================================== botones

    void act(String id) {
        Hub.Music m = Hub.music;
        Hub.Call c = Hub.call;
        Hub.Timer t = Hub.timer;
        Hub.Live lv = Hub.live, al = Hub.alarm;
        try {
            switch (id) {
                case "pp":
                    if (m == null) break;
                    if (m.ctl != null) {
                        if (m.playing) m.ctl.getTransportControls().pause();
                        else m.ctl.getTransportControls().play();
                    }
                    m.position = m.now();
                    m.updateTime = SystemClock.elapsedRealtime();
                    m.playing = !m.playing;
                    m.pausedAt = m.playing ? 0 : System.currentTimeMillis();
                    break;
                case "next":
                case "prev":
                    if (m != null && m.ctl != null) {
                        if ("next".equals(id)) m.ctl.getTransportControls().skipToNext();
                        else m.ctl.getTransportControls().skipToPrevious();
                    } else if (m != null) { m.position = 0; m.updateTime = SystemClock.elapsedRealtime(); }
                    break;
                case "si":
                    if (c == null) break;
                    send(c.answer);
                    c.ringing = false;
                    c.start = System.currentTimeMillis();
                    expanded = "call";
                    autoOpen = true;
                    removeCallbacks(autoClose);
                    postDelayed(autoClose, 5000);
                    break;
                case "no":
                    if (c == null) break;
                    send(c.decline);
                    Hub.call = null;
                    expanded = null;
                    break;
                case "tpp":
                    if (t == null) break;
                    send(t.pause);
                    if (t.running) { t.left = t.remaining(); t.running = false; }
                    else { t.end = System.currentTimeMillis() + t.left; t.running = true; }
                    break;
                case "tx":
                    if (t == null) break;
                    send(t.cancel);
                    Hub.timer = null;
                    expanded = null;
                    break;
                case "pm0": pickMode = 0; break;
                case "pm1": pickMode = 1; break;
                case "pm2": pickMode = 2; break;
                case "pCancel": picking = false; break;
                case "pGo": startOwn(); break;
                case "l1":
                    if (lv != null && "own".equals(lv.key)) {
                        long nowMs = System.currentTimeMillis();
                        if (lv.hasChrono) { lv.acc = nowMs - lv.chrono; lv.hasChrono = false; lv.a1t = "Seguir"; }
                        else { lv.chrono = nowMs - lv.acc; lv.hasChrono = true; lv.a1t = "Pausar"; }
                        break;
                    }
                    if (lv != null) send(lv.a1);
                    if (lv != null && lv.a1 == null && "clock".equals(lv.kind) && lv.hasChrono) {
                        // demostración: pausar/seguir
                        lv.a1t = "Pausar".equals(lv.a1t) ? "Seguir" : "Pausar";
                    }
                    break;
                case "l2":
                    if (lv != null && "own".equals(lv.key)) { Hub.live = null; expanded = null; break; }
                    if (lv != null) send(lv.a2);
                    break;
                case "lOpen":
                    if (lv != null) { if (lv.open != null) send(lv.open); else launch(lv.pkg); }
                    expanded = null;
                    break;
                case "al1":
                    if (al != null) send(al.a1);
                    Hub.alarm = null;
                    break;
                case "al2":
                    if (al != null) send(al.a2);
                    Hub.alarm = null;
                    break;
                case "out": {
                    Intent i = new Intent("com.android.settings.panel.action.MEDIA_OUTPUT");
                    if (m != null && m.ctl != null) i.putExtra("com.android.settings.panel.extra.PACKAGE_NAME", m.ctl.getPackageName());
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try { getContext().startActivity(i); }
                    catch (Exception e) {
                        Intent b = new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS);
                        b.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        getContext().startActivity(b);
                    }
                    break;
                }
                case "spk": {
                    android.media.AudioManager am = (android.media.AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
                    am.setSpeakerphoneOn(!am.isSpeakerphoneOn());
                    break;
                }
                case "mute": {
                    android.media.AudioManager am = (android.media.AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
                    am.setMicrophoneMute(!am.isMicrophoneMute());
                    break;
                }
                case "recStop": {
                    Hub.Live l = Hub.live;
                    if (l != null) {
                        if (has(l.a2t, "deten", "stop", "parar", "finaliz", "guardar", "listo")) send(l.a2);
                        else if (has(l.a1t, "deten", "stop", "parar", "finaliz", "guardar", "listo")) send(l.a1);
                        else if (l.a2 != null) send(l.a2);
                        else send(l.a1);
                        if ("demo".equals(l.key)) {
                            Hub.lastRecKind = l.kind; Hub.lastRecPkg = l.pkg;
                            Hub.lastRecDur = System.currentTimeMillis() - (l.hasChrono ? l.chrono : Hub.recStart);
                            Hub.live = null; Hub.recStart = 0;
                            expanded = null;
                            post(() -> flash("recSaved", null, 6000));
                        }
                    }
                    break;
                }
                case "recView":
                    if ("screen".equals(Hub.lastRecKind)) { launch("com.miui.gallery"); }
                    else launch(Hub.lastRecPkg);
                    trans = null;
                    break;
                case "recClose":
                    trans = null;
                    break;
                case "nOpen":
                    if (noti != null) send(noti.open);
                    noti = null; notiFull = false;
                    break;
                case "nDel":
                    if (noti != null) NotiService.dismiss(noti.key);
                    noti = null; notiFull = false;
                    break;
            }
        } catch (Exception ignored) {
        }
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        refresh();
    }

    static void send(PendingIntent pi) {
        if (pi == null) return;
        try { pi.send(); } catch (Exception ignored) { }
    }

    /** Doble toque: abre la app de lo que se está mostrando. */
    void openApp() {
        Context c = getContext();
        try {
            if ("aa".equals(key)) {
                Hub.AppAudio a = Hub.appAudio;
                if (a != null) launch(a.pkg);
            } else if (key.startsWith("m") || "disc".equals(key)) {
                Hub.Music m = Hub.music;
                if (m != null && m.ctl != null && m.ctl.getSessionActivity() != null) { send(m.ctl.getSessionActivity()); }
                else if (m != null) launch(m.ctl != null ? m.ctl.getPackageName() : m.pkg);
            } else if (key.startsWith("c")) {
                if (Hub.call != null) { if (Hub.call.open != null) send(Hub.call.open); else launch(Hub.call.pkg); }
            } else if ("rc".equals(key) || "rx".equals(key) || key.startsWith("nav") || key.startsWith("sw") || key.startsWith("lv")) {
                Hub.Live l = Hub.live;
                if (l != null) { if (l.open != null) send(l.open); else launch(l.pkg); }
            } else if (key.startsWith("t")) {
                Hub.Timer t = Hub.timer;
                if (t != null && t.open != null) send(t.open);
                else {
                    Intent i = new Intent(AlarmClock.ACTION_SHOW_TIMERS);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    c.startActivity(i);
                }
            } else if ("np".equals(key) || "nf".equals(key)) {
                if (noti != null) send(noti.open);
                noti = null;
            }
        } catch (Exception ignored) {
        }
        expanded = null;
        autoOpen = false;
        refresh();
    }

    void launch(String pkg) {
        if (pkg == null || pkg.isEmpty()) return;
        Intent i = getContext().getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { getContext().startActivity(i); } catch (Exception ignored) { }
    }

    // ================================================================== toques

    float downX, downY, dragCx, dragTop;
    boolean moved;

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getRawX(), y = e.getRawY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_OUTSIDE:
                if (!ringing() && !alarmOn()) collapse();
                return true;
            case MotionEvent.ACTION_DOWN:
                downX = x; downY = y; moved = false; longDone = false; rulerDrag = false;
                dragCx = cxPx(); dragTop = p.top * dp;
                if (picking && ruler.contains(x, y)) { rulerDrag = true; dragStartVal = pickMode == 2 ? alarmMin : pickMin; return true; }
                if (!edit && !big && !"land".equals(key) && !"landCall".equals(key)) postDelayed(longPress, 450);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(x - downX) + Math.abs(y - downY) > 8 * dp) { moved = true; removeCallbacks(longPress); }
                if (rulerDrag) {
                    float steps = (downX - x) / (9 * dp);
                    if (pickMode == 2) alarmMin = (int) (((Math.round(dragStartVal / 5f + steps) * 5) % 1440 + 1440) % 1440);
                    else pickMin = Math.max(1, Math.min(180, Math.round(dragStartVal + steps)));
                    invalidate();
                    return true;
                }
                if (edit && moved && "idle".equals(key)) {
                    float sw = screenW();
                    p.cx = Math.max(aw / 2 + 4 * dp, Math.min(sw - aw / 2 - 4 * dp, dragCx + (x - downX))) / dp;
                    p.top = Math.max(0, Math.min(300 * dp, dragTop + (y - downY))) / dp;
                    fitWindow(false);
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                removeCallbacks(longPress);
                if (rulerDrag) { rulerDrag = false; if (moved) { haptic(); return true; } }
                if (longDone) return true;
                if (edit && moved) { Prefs.savePos(getContext(), p.cx, p.top); return true; }
                if (!moved) { tap(x, y); return true; }
                float dx = x - downX, dy = y - downY;
                if (!big && Math.abs(dx) > 40 * dp && Math.abs(dx) > Math.abs(dy)) {
                    String pr = primary();
                    if (dx > 0 && pr != null && !"call".equals(pr) && !"lock".equals(pr)) {
                        hidden.add(pr);                 // a la derecha: quitar
                        if (pr.equals(front)) front = null;
                    } else if (dx < 0 && secondary != null) {
                        front = secondary;              // a la izquierda: traer el de al lado
                    }
                    haptic();
                    refresh();
                } else if (dy > 30 * dp && !big) openBig();   // hacia abajo: abrir
                return true;
        }
        return super.onTouchEvent(e);
    }

    void openBig() {
        String pr = primary();
        if (pr == null || "lock".equals(pr) && Hub.music == null) return;
        if ("lock".equals(pr)) pr = "disc";
        if ("call".equals(pr) && Hub.call.ringing) return;
        expanded = pr;
        autoOpen = false;
        refresh();
    }

    void tap(float x, float y) {
        for (Btn b : btns) {
            RectF hit = new RectF(b.r);
            hit.inset(-6 * dp, -6 * dp);
            if (hit.contains(x, y)) { cancelPending(); act(b.id); return; }
        }
        if ("land".equals(key)) return;
        if ("landCall".equals(key)) return;
        if (pendingTap != null) {
            // segundo toque rápido: abrir la app
            cancelPending();
            if (!"idle".equals(key) && !"lk".equals(key)) openApp();
            return;
        }
        pendingTap = () -> { pendingTap = null; singleTap(x, y); };
        postDelayed(pendingTap, 230);
    }

    void cancelPending() {
        if (pendingTap != null) { removeCallbacks(pendingTap); pendingTap = null; }
    }

    void singleTap(float x, float y) {
        long now = SystemClock.uptimeMillis();
        if (secondary != null && bubbleRect(rectFor(aw, ah)).contains(x, y)) {
            expanded = ("lk".equals(key) && "music".equals(secondary)) ? "disc" : secondary;
            autoOpen = false;
            haptic();
            refresh();
            return;
        }
        if ("recSaved".equals(trans)) { trans = null; refresh(); return; }
        if (trans != null || face != 0) return;
        if ("np".equals(key)) { notiFull = true; removeCallbacks(notiEnd); haptic(); refresh(); return; }
        if (big) {
            // un toque en grande = cerrar
            if (!ringing() && !alarmOn()) { removeCallbacks(autoClose); collapse(); }
            return;
        }
        String pr = primary();
        if (pr != null && !"lock".equals(pr) && !"app".equals(pr)) {
            expanded = pr;
            autoOpen = false;
            haptic();
            refresh();
        } else {
            bounceAt = now;
            haptic();
            invalidate();
        }
    }

    void haptic() { performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); }

    // ================================================================== dibujo

    @Override
    protected void onDraw(Canvas c) {
        long ns = System.nanoTime();
        float dt = lastNs == 0 ? 0.016f : Math.min(0.033f, (ns - lastNs) / 1e9f);
        lastNs = ns;
        long now = SystemClock.uptimeMillis();

        Hub.Music mm = Hub.music;
        if (mm != null && !mm.playing && mm.pausedAt > 0 && System.currentTimeMillis() - mm.pausedAt >= 10_000
                && ("mc".equals(key) || "music".equals(secondary))) post(this::refresh);
        Hub.Timer tm = Hub.timer;
        if (tm != null && tm.running && tm.remaining() <= 0) {
            Hub.timer = null;
            if ("own".equals(tm.key)) ringNow();
            post(() -> flash("tiempo", null, 3000));
        }

        if (animating) {
            float k = 240f, damp = 2f * (float) Math.sqrt(k) * 0.64f;
            vw += (k * (tw - aw) - damp * vw) * dt; aw += vw * dt;
            vh += (k * (th - ah) - damp * vh) * dt; ah += vh * dt;
            rad += (trad - rad) * Math.min(1, dt * 14);
            if (Math.abs(tw - aw) < 0.5f && Math.abs(th - ah) < 0.5f && Math.abs(vw) < 8 && Math.abs(vh) < 8) {
                aw = tw; ah = th; vw = 0; vh = 0; rad = trad;
                animating = false;
                post(() -> { if (!animating) fitWindow(false); });
            }
        }

        c.save();
        getLocationOnScreen(loc);
        c.translate(-loc[0], -loc[1]);
        RectF r = rectFor(aw, ah);

        float bt = (now - bounceAt) / 350f;
        if (bt >= 0 && bt < 1) {
            float s = 1f + 0.12f * (float) Math.sin(Math.PI * bt);
            c.scale(s, s, r.centerX(), r.centerY());
        }

        float rr = Math.min(rad, Math.min(ah, aw) / 2f);
        if (p.bw > 0) {
            border.setColor(p.bc);
            border.setStrokeWidth(p.bw * dp);
            RectF br = new RectF(r);
            br.inset(-p.bw * dp / 2f, -p.bw * dp / 2f);
            c.drawRoundRect(br, rr + p.bw * dp / 2f, rr + p.bw * dp / 2f, border);
        }
        c.drawRoundRect(r, rr, rr, bg);
        if (edit) {
            RectF er = new RectF(r);
            er.inset(-4 * dp, -4 * dp);
            c.drawRoundRect(er, rr + 4 * dp, rr + 4 * dp, dash);
        }

        float alpha = Math.max(0, Math.min(1, (now - keyAt - 110) / 240f));
        btns.clear();
        boolean empty = "idle".equals(key) || "land".equals(key);
        if ("landCall".equals(key)) drawLandCall(c, r);
        if (!empty && !"landCall".equals(key) && alpha > 0) {
            c.save();
            Path clip = new Path();
            clip.addRoundRect(r, rr, rr, Path.Direction.CW);
            c.clipPath(clip);
            int sl = c.saveLayerAlpha(r, (int) (alpha * 255));
            if (big) drawBig(c, r, now);
            else drawCompact(c, r, now);
            c.restoreToCount(sl);
            c.restore();
        }

        if (secondary != null && !animating) {
            RectF b = bubbleRect(r);
            c.drawRoundRect(b, b.height() / 2, b.height() / 2, bg);
            float is = b.height() * 0.66f;
            switch (secondary) {
                case "timer": {
                    float ii = is();
                    Icons.timerRing(c, b.left + b.height() * 0.32f + ii / 2, b.centerY(), ii, ORANGE, timerFrac());
                    txt.setTypeface(bold); txt.setTextSize(ts());
                    right(c, timerShort(), b.right - b.height() * 0.32f, b.centerY(), ORANGE);
                    break;
                }
                case "rec": Icons.mic(c, b.centerX(), b.centerY(), is, RED); break;
                case "live": appIcon(c, b.centerX(), b.centerY(), is, Hub.live == null ? null : Hub.live.pkg); break;
                default: disc(c, b.centerX(), b.centerY(), is, now); break;
            }
        }
        c.restore();

        if (animating || !empty || alpha < 1 || (bt >= 0 && bt < 1) || secondary != null)
            postInvalidateOnAnimation();
    }

    // ------------------------------------------------------------------ modo pequeño
    // Cada lado es una lista de "piezas". Lo de la izquierda empieza en el borde izquierdo,
    // lo de la derecha acaba en el borde derecho, y el centro (tu isla) queda libre para la cámara.

    interface Part { float w(); void draw(Canvas c, float x, float cy, long now); }

    float is() { return H() * 0.62f; }

    float ts() { return H() * 0.42f; }

    Part icon(float s, IconDraw d) {
        return new Part() {
            public float w() { return s; }
            public void draw(Canvas c, float x, float cy, long now) { d.d(c, x + s / 2, cy, s, now); }
        };
    }

    interface IconDraw { void d(Canvas c, float cx, float cy, float s, long now); }

    Part text(String s, int color) {
        txt.setTypeface(bold);
        txt.setTextSize(ts());
        String e = TextUtils.ellipsize(s == null ? "" : s, txt, 118 * dp, TextUtils.TruncateAt.END).toString();
        float w = txt.measureText(e);
        return new Part() {
            public float w() { return w; }
            public void draw(Canvas c, float x, float cy, long now) {
                txt.setTypeface(bold); txt.setTextSize(ts());
                left(c, e, x, cy, color);
            }
        };
    }

    Part liveText(java.util.concurrent.Callable<String> f, String sample, int color) {
        txt.setTypeface(bold);
        txt.setTextSize(ts());
        float w = txt.measureText(sample);
        return new Part() {
            public float w() { return w; }
            public void draw(Canvas c, float x, float cy, long now) {
                String s;
                try { s = f.call(); } catch (Exception e) { s = ""; }
                txt.setTypeface(bold); txt.setTextSize(ts());
                txt.setColor(color);
                txt.setTextAlign(Paint.Align.RIGHT);
                c.drawText(s, x + w, cy + txt.getTextSize() * 0.35f, txt);
                txt.setTextAlign(Paint.Align.LEFT);
            }
        };
    }

    Part wave(int color, boolean on, int n) {
        float bw = 2.2f * dp, gap = 1.8f * dp;
        return new Part() {
            public float w() { return n * bw + (n - 1) * gap; }
            public void draw(Canvas c, float x, float cy, long now) { drawWave(c, x, cy, H() * 0.58f, color, on, n, now); }
        };
    }

    Part gap(float d) {
        return new Part() {
            public float w() { return d * dp; }
            public void draw(Canvas c, float x, float cy, long now) { }
        };
    }

    float sum(Part[] ps) { float s = 0; for (Part q : ps) s += q.w(); return s; }

    Part[][] parts() {
        float s = is();
        Hub.Music m = Hub.music;
        float t = (SystemClock.uptimeMillis() - transAt) / 1000f;
        switch (key) {
            case "t:ring": return new Part[][]{{icon(s, (c, x, y, z, n) -> Icons.bell(c, x, y, z, WHITE, shake(n)))}, {text("Ring ring!", WHITE)}};
            case "t:noring": return new Part[][]{{icon(s, (c, x, y, z, n) -> Icons.bellOff(c, x, y, z, shake(n)))}, {text("No ring", 0xFFFF453A)}};
            case "t:nocheOn": return new Part[][]{{icon(s, (c, x, y, z, n) -> Icons.moon(c, x, y + rise(n, z), z))}, {text("SHHH…", PURPLE)}};
            case "t:nocheOff": return new Part[][]{{icon(s, (c, x, y, z, n) -> Icons.sun(c, x, y + rise(n, z), z, (n - transAt) * 0.06f))}, {text("BZZZ! \uD83D\uDC1D", YELLOW)}};
            case "t:carga": {
                int pct = battery();
                int col = pct <= 20 ? RED : GREEN;
                return new Part[][]{{text("Recargando", WHITE)},
                        {text(pct + "%", col), gap(5), batteryPart(pct, col)}};
            }
            case "t:batlow": {
                int pct = transNum;
                return new Part[][]{{batteryPart(pct, RED)}, {text(pct + "%", RED)}};
            }
            case "t:bt": return new Part[][]{{icon(s, (c, x, y, z, n) -> Icons.bluetooth(c, x, y + rise(n, z), z, true)), gap(6), text(transText, WHITE)}, {text("Conectado", BLUE)}};
            case "t:buds": {
                int lvl = transNum;
                int col = lvl >= 0 && lvl <= 10 ? RED : GREEN;
                Part[] right = lvl >= 0
                        ? new Part[]{text(lvl + "%", col), gap(5), icon(s, (c, x, y, z, n) -> ring(c, x, y, z, lvl, col))}
                        : new Part[]{text("Conectado", GREEN)};
                return new Part[][]{{icon(s, (c, x, y, z, n) -> Icons.buds(c, x, y + rise(n, z), z, WHITE))}, right};
            }
            case "t:btOff": return new Part[][]{{icon(s, (c, x, y, z, n) -> Icons.bluetooth(c, x, y, z, false))}, {text("Desconectado", GRAY)}};
            case "t:tiempo": return new Part[][]{{icon(s, (c, x, y, z, n) -> { c.save(); c.rotate(shake(n), x, y); Icons.timer(c, x, y, z, ORANGE); c.restore(); })}, {text("¡Tiempo!", ORANGE)}};
            case "t:recSaved": return new Part[][]{{icon(s, (c, x, y, z, n) -> Icons.mic(c, x, y, z, WHITE))}, {text("Guardada · Escuchar", GREEN)}};
            case "t:alarmSet": return new Part[][]{{icon(s, (c, x, y, z, n) -> Icons.alarmBell(c, x, y, z, ORANGE, shake(n)))}, {text(transText, ORANGE)}};
            case "t:torchOff": return new Part[][]{{icon(s, (c, x, y, z, n) -> Icons.torch(c, x, y, z, GRAY))}, {text("Apagada", GRAY)}};
            case "mc": {
                if (m == null) break;
                Part l = m.musicApp ? icon(s, (c, x, y, z, n) -> disc(c, x, y, z, n))
                        : icon(s, (c, x, y, z, n) -> appIcon(c, x, y, z, m.pkg));
                return new Part[][]{{l}, {wave(m.whatsapp ? GREEN : p.bar, m.playing, 7)}};
            }
            case "aa": {
                Hub.AppAudio a = Hub.appAudio;
                if (a == null) break;
                return new Part[][]{{icon(s, (c, x, y, z, n) -> appIcon(c, x, y, z, a.pkg))}, {wave(p.bar, a.playing, 7)}};
            }
            case "tc": return new Part[][]{{icon(s, (c, x, y, z, n) -> Icons.timerRing(c, x, y, z, ORANGE, timerFrac()))},
                    {liveText(this::timerShort, "00:00", ORANGE)}};
            case "cc": return new Part[][]{{icon(s * 0.9f, (c, x, y, z, n) -> Icons.phone(c, x, y, z, GREEN)), gap(4),
                    liveText(() -> Hub.call == null ? "" : fmt(System.currentTimeMillis() - Hub.call.start), "00:00", GREEN)},
                    {wave(GREEN, true, 7)}};
            case "lk": return new Part[][]{{icon(s, (c, x, y, z, n) -> Icons.lock(c, x, y, z, unlockAt == 0 ? 0 : Math.min(1, (n - unlockAt) / 300f)))}, {}};
            case "rc": return new Part[][]{{wave(RED, true, 9)}, {liveText(this::recTime, "00:00", RED)}};
            case "sc": return new Part[][]{{icon(s, (c, x, y, z, n) -> Icons.recDot(c, x, y, z))}, {liveText(this::recTime, "00:00", RED)}};
            case "nav": {
                Hub.Live l = Hub.live;
                if (l == null) break;
                return new Part[][]{{icon(s, (c, x, y, z, n) -> navArrow(c, x, y, z, l))}, {text(l.title, BLUE)}};
            }
            case "sw": {
                Hub.Live l = Hub.live;
                if (l == null) break;
                return new Part[][]{{icon(s, (c, x, y, z, n) -> Icons.stopwatch(c, x, y, z, YELLOW, (n % 60000) * 0.006f))},
                        {liveText(l::clock, "00:00:0", YELLOW)}};
            }
            case "lv": {
                Hub.Live l = Hub.live;
                if (l == null) break;
                return new Part[][]{{icon(s, (c, x, y, z, n) -> appIcon(c, x, y, z, l.pkg))}, {text(shortLive(l), WHITE)}};
            }
        }
        return new Part[][]{{}, {}};
    }

    float sides() {
        Part[][] ps = parts();
        return Math.max(sum(ps[0]), sum(ps[1]));
    }

    void drawCompact(Canvas c, RectF r, long now) {
        Part[][] ps = parts();
        float cy = r.centerY();
        float x = r.left + pad();
        for (Part q : ps[0]) { q.draw(c, x, cy, now); x += q.w(); }
        float xr = r.right - pad() - sum(ps[1]);
        for (Part q : ps[1]) { q.draw(c, xr, cy, now); xr += q.w(); }
    }

    float shake(long now) {
        float t = (now - transAt) / 1000f;
        return t < 1.5f ? (float) (Math.sin(t * 22) * 18 * (1 - t / 1.5f)) : 0;
    }

    float rise(long now, float s) {
        float t = (now - transAt) / 1000f;
        return t < 0.7f ? (float) Math.pow(1 - t / 0.7f, 3) * s * 0.9f : 0;
    }

    Part batteryPart(int pct, int col) {
        float h = is();
        float w = Icons.batteryWidth(h);
        return new Part() {
            public float w() { return w; }
            public void draw(Canvas c, float x, float cy, long now) { Icons.battery(c, x, cy, h, pct, col); }
        };
    }

    String recTime() {
        Hub.Live l = Hub.live;
        if (l != null && "rec".equals(l.kind) && (l.hasChrono || Hub.recStart == 0)) return l.clock();
        return Hub.recStart > 0 ? fmt(System.currentTimeMillis() - Hub.recStart) : "";
    }

    static String shortLive(Hub.Live l) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+\\s*[-–:]\\s*\\d+").matcher(l.title);
        if (m.find()) return m.group().replace(" ", "");
        if (l.prog >= 0 && l.max > 0) return (l.prog * 100 / l.max) + "%";
        java.util.regex.Matcher t = java.util.regex.Pattern.compile("\\d+\\s*min").matcher(l.title + " " + l.text);
        if (t.find()) return t.group();
        return l.title;
    }

    // ------------------------------------------------------------------ modo grande

    /** Zona de contenido: debajo de la cámara. */
    RectF area(RectF r) {
        return new RectF(r.left + 18 * dp, r.top + head(), r.right - 18 * dp, r.bottom - 12 * dp);
    }

    void drawBig(Canvas c, RectF r, long now) {
        RectF a = area(r);
        switch (key) {
            case "mx": drawMusic(c, a, now); break;
            case "pick": drawPick(c, a); break;
            case "t:buds": drawBuds(c, a); break;
            case "t:bt": drawBtStrip(c, a); break;
            case "t:recSaved": drawRecSaved(c, a); break;
            case "scx": drawScreenRec(c, a); break;
            case "disc": drawDisc(c, r, now); break;
            case "cr": drawCall(c, a, true); break;
            case "ca": drawCall(c, a, false); break;
            case "alx": drawAlarm(c, a, now); break;
            case "tx": drawTimer(c, a); break;
            case "swx": drawStopwatch(c, a, now); break;
            case "rx": drawRec(c, a, now); break;
            case "navx": drawNav(c, a); break;
            case "lvx": drawLive(c, a); break;
            case "np": drawNotiPreview(c, a); break;
            case "nf": drawNotiFull(c, a); break;
            case "t:torch": drawTorch(c, r, now); break;
            case "t:wallet": drawWallet(c, a, now); break;
            case "face": case "faceok": drawFace(c, r, now); break;
        }
    }

    void drawMusic(Canvas c, RectF a, long now) {
        Hub.Music m = Hub.music;
        if (m == null) return;
        float y0 = a.top, L = a.left, R = a.right;
        RectF art = new RectF(L, y0, L + 54 * dp, y0 + 54 * dp);
        if (m.whatsapp) {
            if (m.art != null) circleBitmap(c, art, m.art);
            else appIcon(c, art.centerX(), art.centerY(), art.width(), m.pkg);
        } else {
            artSquare(c, art, 12 * dp, m.art);
        }
        float tx = L + 66 * dp, waveW = 7 * 4 * dp;
        txt.setTypeface(bold); txt.setTextSize(15.5f * dp);
        left(c, ell(m.title, R - waveW - 12 * dp - tx), tx, y0 + 18 * dp, WHITE);
        txt.setTypeface(regular); txt.setTextSize(13 * dp);
        left(c, ell(m.whatsapp ? "Escuchando audio" : m.artist, R - waveW - 12 * dp - tx), tx, y0 + 38 * dp, GRAY);
        drawWave(c, R - waveW, y0 + 27 * dp, 22 * dp, m.whatsapp ? GREEN : p.bar, m.playing, 7, now);

        long pos = m.now();
        float py = y0 + 78 * dp;
        txt.setTypeface(bold); txt.setTextSize(11 * dp);
        left(c, fmt(pos), L, py, GRAY);
        right(c, m.duration > 0 ? "-" + fmt(m.duration - pos) : "", R, py, GRAY);
        float bl = L + 40 * dp, br = R - 44 * dp;
        fill.setColor(0xFF3A3A3C);
        c.drawRoundRect(new RectF(bl, py - 2.5f * dp, br, py + 2.5f * dp), 3 * dp, 3 * dp, fill);
        if (m.duration > 0) {
            fill.setColor(WHITE);
            c.drawRoundRect(new RectF(bl, py - 2.5f * dp, bl + (br - bl) * Math.min(1f, pos / (float) m.duration), py + 2.5f * dp), 3 * dp, 3 * dp, fill);
        }
        float cy = y0 + 112 * dp, cx = (L + R) / 2;
        Icons.prev(c, cx - 80 * dp, cy, 26 * dp);
        if (m.playing) Icons.pause(c, cx, cy, 34 * dp, WHITE); else Icons.play(c, cx, cy, 34 * dp, WHITE);
        Icons.next(c, cx + 80 * dp, cy, 26 * dp);
        Icons.output(c, R - 10 * dp, cy, 22 * dp, 0xFFAEAEB2);
        float b = 26 * dp;
        btns.add(new Btn(new RectF(R - 32 * dp, cy - b, R + 12 * dp, cy + b), "out"));
        btns.add(new Btn(new RectF(cx - 80 * dp - b, cy - b, cx - 80 * dp + b, cy + b), "prev"));
        btns.add(new Btn(new RectF(cx - b, cy - b, cx + b, cy + b), "pp"));
        btns.add(new Btn(new RectF(cx + 80 * dp - b, cy - b, cx + 80 * dp + b, cy + b), "next"));
    }

    /** Reproductor redondo (solo con el móvil bloqueado). */
    void drawDisc(Canvas c, RectF r, long now) {
        Hub.Music m = Hub.music;
        if (m == null) return;
        float cx = r.centerX(), cy = r.centerY() + 10 * dp, s = 96 * dp;
        disc(c, cx, cy, s, now);
        fill.setColor(0x99000000);
        c.drawCircle(cx, cy, 22 * dp, fill);
        if (m.playing) Icons.pause(c, cx, cy, 24 * dp, WHITE); else Icons.play(c, cx + 2 * dp, cy, 24 * dp, WHITE);
        Icons.prev(c, cx - 70 * dp, cy, 22 * dp);
        Icons.next(c, cx + 70 * dp, cy, 22 * dp);
        float b = 24 * dp;
        btns.add(new Btn(new RectF(cx - b, cy - b, cx + b, cy + b), "pp"));
        btns.add(new Btn(new RectF(cx - 70 * dp - b, cy - b, cx - 70 * dp + b, cy + b), "prev"));
        btns.add(new Btn(new RectF(cx + 70 * dp - b, cy - b, cx + 70 * dp + b, cy + b), "next"));
        txt.setTypeface(bold); txt.setTextSize(11 * dp);
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setColor(GRAY);
        c.drawText(ell(m.title, 120 * dp), cx, cy + s / 2 + 18 * dp, txt);
        txt.setTextAlign(Paint.Align.LEFT);
    }

    void drawCall(Canvas c, RectF a, boolean ringing) {
        Hub.Call call = Hub.call;
        if (call == null) return;
        boolean wa = call.pkg.contains("whatsapp");
        float rr = 26 * dp;
        float cy = ringing ? a.centerY() : a.top + 24 * dp;
        float half = (ringing ? 27 : 22) * dp;
        RectF av = new RectF(a.left, cy - half, a.left + 2 * half, cy + half);
        if (call.avatar != null) circleBitmap(c, av, call.avatar);
        else initial(c, av, call.who);
        if (!call.pkg.isEmpty() && !"demo".equals(call.pkg) && !call.pkg.contains("dialer") && !call.pkg.contains("incallui") && !call.pkg.contains("telecom"))
            appIcon(c, av.right - 6 * dp, av.bottom - 6 * dp, 18 * dp, call.pkg);
        float tx = av.right + 12 * dp;
        if (ringing) {
            float gx = a.right - rr;
            circleBtn(c, gx, cy, rr, GREEN, "si");
            Icons.phone(c, gx, cy, 24 * dp, WHITE);
            float hx = gx - 2 * rr - 12 * dp;
            circleBtn(c, hx, cy, rr, RED, "no");
            Icons.hang(c, hx, cy, 24 * dp);
            float avail = hx - rr - 8 * dp - tx;
            txt.setTypeface(regular); txt.setTextSize(12.5f * dp);
            left(c, ell(wa ? "WhatsApp" : "Móvil", avail), tx, cy - 10 * dp, GRAY);
            txt.setTypeface(bold); txt.setTextSize(19 * dp);
            left(c, ell(call.who, avail), tx, cy + 12 * dp, WHITE);
            return;
        }
        txt.setTypeface(bold); txt.setTextSize(16 * dp);
        left(c, ell(call.who, a.right - tx), tx, cy - 9 * dp, WHITE);
        txt.setTypeface(regular); txt.setTextSize(12.5f * dp);
        left(c, (wa ? "WhatsApp · " : "") + fmt(System.currentTimeMillis() - call.start), tx, cy + 11 * dp, GREEN);
        android.media.AudioManager am = (android.media.AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
        boolean spk = am != null && am.isSpeakerphoneOn(), mute = am != null && am.isMicrophoneMute();
        float by = a.bottom - 26 * dp, br = 25 * dp, gapX = (a.width() - 2 * br) / 2;
        float x1 = a.left + br, x2 = x1 + gapX, x3 = x2 + gapX;
        circleBtn(c, x1, by, br, spk ? WHITE : 0xFF3A3A3C, "spk");
        Icons.speaker(c, x1, by, 22 * dp, spk ? 0xFF000000 : WHITE);
        circleBtn(c, x2, by, br, mute ? WHITE : 0xFF3A3A3C, "mute");
        Icons.mic(c, x2, by, 22 * dp, mute ? RED : WHITE);
        if (mute) { border.setColor(RED); border.setStrokeWidth(2.2f * dp); c.drawLine(x2 - 9 * dp, by - 9 * dp, x2 + 9 * dp, by + 9 * dp, border); }
        circleBtn(c, x3, by, br, RED, "no");
        Icons.x(c, x3, by, 20 * dp);
    }

    void drawAlarm(Canvas c, RectF a, long now) {
        Hub.Live l = Hub.alarm;
        if (l == null) return;
        float cy = a.centerY();
        fill.setColor(0xFF5A3A00);
        c.drawCircle(a.left + 26 * dp, cy, 26 * dp, fill);
        float rot = (float) Math.sin(now / 1000f * 20) * 14;
        Icons.alarmBell(c, a.left + 26 * dp, cy, 28 * dp, ORANGE, rot);
        float bx = a.right;
        float w2 = pill(c, bx, cy, "Descartar", ORANGE, 0xFF000000, "al2");
        float w1 = pill(c, bx - w2 - 8 * dp, cy, "Posponer", 0xFF3A3A3C, WHITE, "al1");
        float tx = a.left + 64 * dp, avail = bx - w2 - w1 - 20 * dp - tx;
        txt.setTypeface(regular); txt.setTextSize(12.5f * dp);
        left(c, ell(l.text.isEmpty() ? "Alarma" : l.text, avail), tx, cy - 10 * dp, ORANGE);
        txt.setTypeface(bold); txt.setTextSize(20 * dp);
        left(c, ell(l.title, avail), tx, cy + 12 * dp, WHITE);
    }

    void drawTimer(Canvas c, RectF a) {
        Hub.Timer t = Hub.timer;
        if (t == null) return;
        float cy = a.centerY(), rr = 23 * dp, L = a.left;
        circleBtn(c, L + rr, cy, rr, 0xFF5A3A00, "tpp");
        if (t.running) Icons.pause(c, L + rr, cy, 22 * dp, ORANGE); else Icons.play(c, L + rr + 1 * dp, cy, 22 * dp, ORANGE);
        float xx = L + rr * 3 + 8 * dp;
        circleBtn(c, xx, cy, rr, 0xFF3A3A3C, "tx");
        Icons.x(c, xx, cy, 20 * dp);
        txt.setTypeface(bold); txt.setTextSize(14 * dp);
        left(c, "Temporizador", xx + rr + 12 * dp, cy, ORANGE);
        txt.setTypeface(light); txt.setTextSize(38 * dp);
        right(c, fmt(t.remaining() + 999), a.right, cy, ORANGE);
    }

    void drawStopwatch(Canvas c, RectF a, long now) {
        Hub.Live l = Hub.live;
        if (l == null) return;
        float cy = a.centerY(), rr = 23 * dp, L = a.left;
        circleBtn(c, L + rr, cy, rr, 0xFF3A3A3C, "l1");
        if ("Seguir".equals(l.a1t) || has(l.a1t, "inici", "start", "reanud", "segui", "contin"))
            Icons.play(c, L + rr + 1 * dp, cy, 22 * dp, WHITE);
        else Icons.pause(c, L + rr, cy, 22 * dp, WHITE);
        float xx = L + rr * 3 + 10 * dp;
        circleBtn(c, xx, cy, rr, 0xFF3A3A3C, "l2");
        if ("own".equals(l.key)) Icons.x(c, xx, cy, 20 * dp); else Icons.lap(c, xx, cy, 24 * dp, WHITE);
        txt.setTypeface(bold); txt.setTextSize(40 * dp);
        right(c, l.clock(), a.right, cy, YELLOW);
    }


    void drawRec(Canvas c, RectF a, long now) {
        float cy = a.centerY();
        float stopX = a.right - 22 * dp;
        Icons.stopBtn(c, stopX, cy, 40 * dp);
        btns.add(new Btn(new RectF(stopX - 22 * dp, cy - 22 * dp, stopX + 22 * dp, cy + 22 * dp), "recStop"));
        txt.setTypeface(bold); txt.setTextSize(18 * dp);
        right(c, recTime(), stopX - 30 * dp, cy, RED);
        float wl = a.left, wr = stopX - 92 * dp;
        fill.setColor(0x88FF3B30);
        for (float x = wl; x < wr; x += 5 * dp) c.drawCircle(x, cy, 1.1f * dp, fill);
        drawWave(c, wl + (wr - wl) * 0.45f, cy, 26 * dp, RED, true, 9, now);
    }

    float pillLeft(Canvas c, float leftX, float cy, String label, int bgc, int fg, String id) {
        txt.setTypeface(bold); txt.setTextSize(13.5f * dp);
        float w = txt.measureText(label) + 28 * dp;
        return pill(c, leftX + w, cy, label, bgc, fg, id);
    }

    void drawBuds(Canvas c, RectF a) {
        float cy = a.centerY();
        Icons.buds(c, a.left + 20 * dp, cy, 38 * dp, WHITE);
        int lvl = transNum;
        float right = a.right;
        if (lvl >= 0) {
            int col = lvl <= 10 ? RED : GREEN;
            float rr = 21 * dp;
            ring(c, right - rr, cy, rr * 2, lvl, col);
            txt.setTypeface(bold); txt.setTextSize(15 * dp);
            txt.setTextAlign(Paint.Align.CENTER);
            txt.setColor(col);
            c.drawText(String.valueOf(lvl), right - rr, cy + 5 * dp, txt);
            txt.setTextAlign(Paint.Align.LEFT);
            right -= rr * 2 + 10 * dp;
        }
        float tx = a.left + 52 * dp;
        txt.setTypeface(regular); txt.setTextSize(12.5f * dp);
        left(c, "Conectados", tx, cy - 10 * dp, GRAY);
        txt.setTypeface(bold); txt.setTextSize(17 * dp);
        left(c, ell(transText, right - tx), tx, cy + 11 * dp, WHITE);
    }

    void drawBtStrip(Canvas c, RectF a) {
        float cy = a.centerY();
        Icons.bluetooth(c, a.left + 20 * dp, cy, 38 * dp, true);
        float tx = a.left + 52 * dp;
        txt.setTypeface(regular); txt.setTextSize(12.5f * dp);
        left(c, "Conectado", tx, cy - 10 * dp, BLUE);
        txt.setTypeface(bold); txt.setTextSize(17 * dp);
        left(c, ell(transText, a.right - tx), tx, cy + 11 * dp, WHITE);
    }

    void drawScreenRec(Canvas c, RectF a) {
        float cy = a.centerY();
        float stopX = a.right - 22 * dp;
        Icons.stopBtn(c, stopX, cy, 42 * dp);
        btns.add(new Btn(new RectF(stopX - 22 * dp, cy - 22 * dp, stopX + 22 * dp, cy + 22 * dp), "recStop"));
        Icons.recDot(c, a.left + 6 * dp, cy - 11 * dp, 26 * dp);
        txt.setTypeface(bold); txt.setTextSize(16 * dp);
        left(c, recTime(), a.left + 16 * dp, cy - 11 * dp, RED);
        left(c, "Grabación de pantalla", a.left, cy + 11 * dp, WHITE);
    }

    void drawRecSaved(Canvas c, RectF a) {
        boolean screen = "screen".equals(Hub.lastRecKind);
        float y0 = a.top + 12 * dp;
        Icons.recDot(c, a.left + 6 * dp, y0, 26 * dp);
        txt.setTypeface(bold); txt.setTextSize(16 * dp);
        left(c, fmt(Hub.lastRecDur), a.left + 16 * dp, y0, RED);
        left(c, screen ? "Grabación guardada en Galería" : "Nota de voz guardada", a.left, y0 + 22 * dp, WHITE);
        float by = a.bottom - 22 * dp, half = (a.width() - 10 * dp) / 2;
        btnRect(c, new RectF(a.left, by - 20 * dp, a.left + half, by + 20 * dp), 0xFF3A3A3C, screen ? "Ver" : "Escuchar", WHITE, "recView");
        btnRect(c, new RectF(a.right - half, by - 20 * dp, a.right, by + 20 * dp), 0xFF3A1210, "Cerrar", 0xFFFF453A, "recClose");
    }

    void drawLandCall(Canvas c, RectF r) {
        Hub.Call call = Hub.call;
        if (call == null) return;
        float cy = r.centerY(), rr = 19 * dp;
        RectF av = new RectF(r.left + 6 * dp, cy - 19 * dp, r.left + 44 * dp, cy + 19 * dp);
        if (call.avatar != null) circleBitmap(c, av, call.avatar); else initial(c, av, call.who);
        float x2 = r.right - 6 * dp - rr, x1 = x2 - 2 * rr - 8 * dp;
        circleBtn(c, x1, cy, rr, 0xFFFF6B3D, "no");
        Icons.x(c, x1, cy, 18 * dp);
        circleBtn(c, x2, cy, rr, BLUE, "si");
        Icons.check(c, x2, cy, 26 * dp, WHITE, 1);
    }

    float timerFrac() {
        Hub.Timer t = Hub.timer;
        if (t == null || t.total <= 0) return 1;
        return t.remaining() / (float) t.total;
    }

    String timerShort() {
        Hub.Timer t = Hub.timer;
        if (t == null) return "";
        long ms = t.remaining();
        if (ms >= 60_000) return ((ms + 59_999) / 60_000) + " min";
        return fmt(ms + 999);
    }

    /** Selector de reloj: pestañas, número grande, regla de rayitas naranja y botones. */
    void drawPick(Canvas c, RectF a) {
        String[] tabs = {"Temporizador", "Cronómetro", "Alarma"};
        float x = a.left, ty = a.top + 14 * dp;
        txt.setTypeface(bold); txt.setTextSize(13 * dp);
        for (int i = 0; i < 3; i++) {
            float w = txt.measureText(tabs[i]) + 24 * dp;
            RectF b = new RectF(x, ty - 14 * dp, x + w, ty + 14 * dp);
            fill.setColor(i == pickMode ? ORANGE : 0xFF2C2C2E);
            c.drawRoundRect(b, 14 * dp, 14 * dp, fill);
            txt.setTextAlign(Paint.Align.CENTER);
            txt.setColor(i == pickMode ? 0xFF000000 : WHITE);
            c.drawText(tabs[i], b.centerX(), ty + 4.5f * dp, txt);
            txt.setTextAlign(Paint.Align.LEFT);
            btns.add(new Btn(b, "pm" + i));
            x += w + 6 * dp;
        }
        float vy = a.top + 62 * dp;
        String label, val;
        if (pickMode == 0) { label = "Iniciar temporizador"; val = pickMin >= 60 ? (pickMin / 60) + ":" + String.format("%02d", pickMin % 60) + ":00" : pickMin + ":00"; }
        else if (pickMode == 1) { label = "Iniciar cronómetro"; val = "00:00"; }
        else { label = "Poner alarma"; val = String.format("%d:%02d", alarmMin / 60, alarmMin % 60); }
        txt.setTypeface(bold); txt.setTextSize(14 * dp);
        left(c, label, a.left, vy, ORANGE);
        txt.setTypeface(light); txt.setTextSize(40 * dp);
        right(c, val, a.right, vy, ORANGE);
        txt.setTypeface(bold);
        // regla de rayitas (no en cronómetro)
        float ry = a.top + 112 * dp;
        ruler.set(a.left, ry - 24 * dp, a.right, ry + 24 * dp);
        if (pickMode != 1) {
            float step = 9 * dp, cx = a.centerX();
            float value = pickMode == 2 ? alarmMin / 5f : pickMin;
            border.setStrokeCap(Paint.Cap.ROUND);
            for (int k = -40; k <= 40; k++) {
                float lx = cx + k * step;
                if (lx < a.left || lx > a.right) continue;
                float v = value + k;
                boolean major = Math.round(v) % (pickMode == 2 ? 12 : 5) == 0;
                float h = (major ? 30 : 18) * dp;
                float fade = 1f - Math.abs(k) / 40f;
                int alpha = (int) (255 * Math.max(0.15f, fade));
                border.setColor(k <= 0 ? ((alpha << 24) | 0x00FF9F0A) : ((alpha << 24) | 0x00FFFFFF));
                border.setStrokeWidth((major ? 2.4f : 1.6f) * dp);
                c.drawLine(lx, ry - h / 2, lx, ry + h / 2, border);
            }
            border.setColor(ORANGE);
            border.setStrokeWidth(3.2f * dp);
            c.drawLine(cx, ry - 22 * dp, cx, ry + 22 * dp, border);
            border.setStrokeCap(Paint.Cap.BUTT);
        } else {
            txt.setTypeface(regular); txt.setTextSize(13 * dp);
            txt.setTextAlign(Paint.Align.CENTER);
            txt.setColor(GRAY);
            c.drawText("Cuenta hacia arriba hasta que lo pares", a.centerX(), ry + 4 * dp, txt);
            txt.setTextAlign(Paint.Align.LEFT);
            txt.setTypeface(bold);
        }
        float by = a.bottom - 20 * dp, half = (a.width() - 10 * dp) / 2;
        btnRect(c, new RectF(a.left, by - 20 * dp, a.left + half, by + 20 * dp), 0xFF3A3A3C, "Cancelar", WHITE, "pCancel");
        btnRect(c, new RectF(a.right - half, by - 20 * dp, a.right, by + 20 * dp), ORANGE, pickMode == 2 ? "Poner" : "Iniciar", 0xFF000000, "pGo");
    }

    void startOwn() {
        long now = System.currentTimeMillis();
        if (pickMode == 0) {
            Hub.Timer t = new Hub.Timer();
            t.key = "own";
            t.total = pickMin * 60_000L;
            t.end = now + t.total;
            Hub.timer = t;
            picking = false;
            peek("timer", 3000);
        } else if (pickMode == 1) {
            Hub.Live l = new Hub.Live();
            l.kind = "clock"; l.key = "own"; l.pkg = getContext().getPackageName(); l.title = "Cronómetro";
            l.hasChrono = true; l.chrono = now; l.a1t = "Pausar";
            Hub.live = l;
            picking = false;
            peek("live", 3000);
        } else {
            Intent i = new Intent(AlarmClock.ACTION_SET_ALARM);
            i.putExtra(AlarmClock.EXTRA_HOUR, alarmMin / 60);
            i.putExtra(AlarmClock.EXTRA_MINUTES, alarmMin % 60);
            i.putExtra(AlarmClock.EXTRA_MESSAGE, "Dynamical");
            i.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { getContext().startActivity(i); } catch (Exception ignored) { }
            picking = false;
            flash("alarmSet", String.format("%d:%02d", alarmMin / 60, alarmMin % 60), 2600);
        }
    }

    /** Sonido y vibración cuando acaba tu temporizador. */
    void ringNow() {
        try {
            android.media.Ringtone r = android.media.RingtoneManager.getRingtone(getContext(),
                    android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM));
            if (r != null) { r.play(); postDelayed(r::stop, 6000); }
        } catch (Exception ignored) { }
        try {
            android.os.Vibrator v = (android.os.Vibrator) getContext().getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(android.os.VibrationEffect.createWaveform(new long[]{0, 400, 250, 400, 250, 600}, -1));
        } catch (Exception ignored) { }
    }

    void drawNav(Canvas c, RectF a) {
        Hub.Live l = Hub.live;
        if (l == null) return;
        float y0 = a.top;
        RectF ar = new RectF(a.left, y0 + 4 * dp, a.left + 60 * dp, y0 + 64 * dp);
        navArrow(c, ar.centerX(), ar.centerY(), ar.width(), l);
        float tx = ar.right + 14 * dp, avail = a.right - 34 * dp - tx;
        txt.setTypeface(bold); txt.setTextSize(28 * dp);
        left(c, ell(l.title, avail), tx, y0 + 20 * dp, WHITE);
        txt.setTypeface(regular); txt.setTextSize(14 * dp);
        left(c, ell(l.text, a.right - tx), tx, y0 + 46 * dp, 0xFFD1D1D6);
        txt.setTextSize(12.5f * dp);
        left(c, ell(l.sub, a.right - tx), tx, y0 + 68 * dp, GREEN);
        appIcon(c, a.right - 13 * dp, y0 + 13 * dp, 26 * dp, l.pkg);
    }

    void drawLive(Canvas c, RectF a) {
        Hub.Live l = Hub.live;
        if (l == null) return;
        float y0 = a.top;
        appIcon(c, a.left + 22 * dp, y0 + 24 * dp, 44 * dp, l.pkg);
        float tx = a.left + 58 * dp, avail = a.right - tx;
        txt.setTypeface(bold); txt.setTextSize(17 * dp);
        left(c, ell(l.title, avail), tx, y0 + 14 * dp, WHITE);
        txt.setTypeface(regular); txt.setTextSize(13.5f * dp);
        left(c, ell(l.text, avail), tx, y0 + 36 * dp, 0xFFD1D1D6);
        if (l.prog >= 0 && l.max > 0) {
            float py = y0 + 66 * dp;
            fill.setColor(0xFF3A3A3C);
            c.drawRoundRect(new RectF(a.left, py - 3 * dp, a.right, py + 3 * dp), 3 * dp, 3 * dp, fill);
            fill.setColor(GREEN);
            c.drawRoundRect(new RectF(a.left, py - 3 * dp, a.left + (a.width()) * Math.min(1f, l.prog / (float) l.max), py + 3 * dp), 3 * dp, 3 * dp, fill);
        } else if (!l.sub.isEmpty()) {
            txt.setTextSize(12.5f * dp);
            left(c, ell(l.sub, avail), tx, y0 + 58 * dp, GRAY);
        }
    }

    void drawNotiPreview(Canvas c, RectF a) {
        Hub.Noti n = noti;
        if (n == null) return;
        float cy = a.centerY();
        RectF av = new RectF(a.left, cy - 27 * dp, a.left + 54 * dp, cy + 27 * dp);
        if (n.pic != null && !n.pic.isRecycled()) circleBitmap(c, av, n.pic);
        else appIcon(c, av.centerX(), av.centerY(), av.width(), n.pkg);
        appIcon(c, a.right - 16 * dp, cy, 32 * dp, n.pkg);
        float tx = a.left + 66 * dp, avail = a.right - 44 * dp - tx;
        boolean chat = NotiService.MESSAGING.matcher(n.pkg.toLowerCase()).find();
        txt.setTypeface(regular); txt.setTextSize(12.5f * dp);
        left(c, ell(chat ? "Te ha enviado un mensaje" : n.app, avail), tx, cy - 10 * dp, GRAY);
        txt.setTypeface(bold); txt.setTextSize(19 * dp);
        left(c, ell(n.title.isEmpty() ? n.app : n.title, avail), tx, cy + 12 * dp, WHITE);
    }

    float notiFullH(float fullW) {
        Hub.Noti n = noti;
        if (n == null) return 120 * dp;
        StaticLayout sl = notiLayout(n, fullW - 36 * dp);
        return 44 * dp + 8 * dp + sl.getHeight() + 14 * dp + 40 * dp;
    }

    StaticLayout notiLayout(Hub.Noti n, float w) {
        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextSize(14.5f * dp);
        tp.setColor(0xFFE5E5EA);
        return StaticLayout.Builder.obtain(n.text, 0, n.text.length(), tp, (int) Math.max(10, w))
                .setMaxLines(6).setEllipsize(TextUtils.TruncateAt.END).setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
    }

    void drawNotiFull(Canvas c, RectF a) {
        Hub.Noti n = noti;
        if (n == null) return;
        float y0 = a.top;
        notiAvatar(c, a.left + 20 * dp, y0 + 20 * dp, 40 * dp, n);
        float tx = a.left + 52 * dp;
        txt.setTypeface(bold); txt.setTextSize(16 * dp);
        left(c, ell(n.title.isEmpty() ? n.app : n.title, a.right - tx), tx, y0 + 11 * dp, WHITE);
        txt.setTypeface(regular); txt.setTextSize(12 * dp);
        left(c, ell(n.app, a.right - tx), tx, y0 + 30 * dp, GRAY);
        StaticLayout sl = notiLayout(n, a.width());
        c.save();
        c.translate(a.left, y0 + 52 * dp);
        sl.draw(c);
        c.restore();
        float by = y0 + 52 * dp + sl.getHeight() + 14 * dp + 20 * dp;
        float half = (a.width() - 10 * dp) / 2;
        btnRect(c, new RectF(a.left, by - 20 * dp, a.left + half, by + 20 * dp), WHITE, "Abrir", 0xFF000000, "nOpen");
        btnRect(c, new RectF(a.right - half, by - 20 * dp, a.right, by + 20 * dp), 0xFF3A3A3C, "Borrar", 0xFFFF453A, "nDel");
    }

    void drawTorch(Canvas c, RectF r, long now) {
        float cx = r.centerX();
        float t = Math.min(1, (now - transAt) / 500f);
        float ease = 1 - (float) Math.pow(1 - t, 3);
        float headY = r.bottom - 92 * dp;
        float rad = 96 * dp;
        RectF arc = new RectF(cx - rad, headY - rad, cx + rad, headY + rad);
        Path beam = new Path();
        beam.moveTo(cx - 9 * dp, headY);
        beam.arcTo(arc, 248, 44 * ease);
        beam.lineTo(cx + 9 * dp, headY);
        beam.close();
        fill.setShader(new LinearGradient(cx, headY, cx, headY - rad, new int[]{0xFFFFFFFF, 0xAAE6E6FF, 0x00FFFFFF}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawPath(beam, fill);
        fill.setShader(null);
        fill.setColor(0xCCFFFFFF);
        for (int i = 0; i <= 18; i++) {
            double ang = Math.toRadians(245 + i * 50.0 / 18);
            c.drawCircle(cx + (float) Math.cos(ang) * (rad + 6 * dp), headY + (float) Math.sin(ang) * (rad + 6 * dp), 1.2f * dp, fill);
        }
        Icons.sun(c, cx + 30 * dp, headY - 34 * dp, 13 * dp, 0);
        fill.setShader(new RadialGradient(cx, headY, 40 * dp, new int[]{0x88FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
        c.drawCircle(cx, headY, 40 * dp * ease, fill);
        fill.setShader(null);
        border.setStrokeCap(Paint.Cap.ROUND);
        border.setColor(WHITE);
        border.setStrokeWidth(2.2f * dp);
        c.drawArc(new RectF(cx - 9 * dp, headY - 12 * dp, cx + 9 * dp, headY + 6 * dp), 225, 90, false, border);
        c.drawArc(new RectF(cx - 15 * dp, headY - 18 * dp, cx + 15 * dp, headY + 12 * dp), 230, 80, false, border);
        border.setStrokeCap(Paint.Cap.BUTT);
        Icons.torch(c, cx, headY + 34 * dp, 54 * dp, WHITE);
    }

    void drawWallet(Canvas c, RectF a, long now) {
        float y0 = a.top, t = Math.min(1, (now - transAt) / 500f);
        // dos tarjetas
        RectF c1 = new RectF(a.left, y0 + 6 * dp, a.left + 76 * dp, y0 + 54 * dp);
        RectF c2 = new RectF(c1.left + 14 * dp, c1.top + 14 * dp, c1.right + 14 * dp, c1.bottom + 14 * dp);
        fill.setShader(new LinearGradient(c1.left, c1.top, c1.right, c1.bottom, 0xFF1F3A93, 0xFF0A84FF, Shader.TileMode.CLAMP));
        c.drawRoundRect(c1, 8 * dp, 8 * dp, fill);
        fill.setShader(new LinearGradient(c2.left, c2.top, c2.right, c2.bottom, 0xFF2C2C2E, 0xFF8E7A4C, Shader.TileMode.CLAMP));
        c.drawRoundRect(c2, 8 * dp, 8 * dp, fill);
        fill.setShader(null);
        fill.setColor(0xFFD4B65A);
        c.drawRoundRect(new RectF(c2.left + 10 * dp, c2.top + 14 * dp, c2.left + 24 * dp, c2.top + 24 * dp), 2 * dp, 2 * dp, fill);
        // tic o cruz
        float cx = a.right - 26 * dp, cy = y0 + 36 * dp;
        fill.setColor(transOk ? GREEN : RED);
        c.drawCircle(cx, cy, 26 * dp * Math.min(1, t * 1.4f), fill);
        if (transOk) Icons.check(c, cx, cy, 34 * dp, WHITE, t);
        else Icons.cross(c, cx, cy, 30 * dp, WHITE);
        float tx = c2.right + 14 * dp, avail = cx - 34 * dp - tx;
        txt.setTypeface(bold); txt.setTextSize(17 * dp);
        left(c, transOk ? "Pagado" : "No se pagó", tx, y0 + 26 * dp, transOk ? GREEN : RED);
        txt.setTypeface(regular); txt.setTextSize(12.5f * dp);
        left(c, ell(transText, avail), tx, y0 + 48 * dp, 0xFFD1D1D6);
    }

    void drawFace(Canvas c, RectF r, long now) {
        float cx = r.centerX(), cy = r.top + head() + (r.bottom - r.top - head()) / 2 - 4 * dp;
        float t = (now - faceAt) / 1000f;
        if (face == 2) {
            float k = Math.min(1, t / 0.45f);
            border.setStrokeWidth(3 * dp);
            border.setColor(GREEN);
            c.drawArc(new RectF(cx - 30 * dp, cy - 30 * dp, cx + 30 * dp, cy + 30 * dp), -90, 360 * k, false, border);
            Icons.check(c, cx, cy, 40 * dp, GREEN, Math.max(0, (t - 0.25f) / 0.5f));
        } else {
            float s = 64 * dp * (1 + 0.05f * (float) Math.sin(t * 6));
            Icons.face(c, cx, cy, s, GREEN);
        }
    }

    // ------------------------------------------------------------------ piezas de dibujo

    void disc(Canvas c, float cx, float cy, float s, long now) {
        Hub.Music m = Hub.music;
        float ang = (m != null && m.playing) ? (now % 4000) / 4000f * 360f : 0;
        if (m != null && !m.playing) ang = (m.position / 40f) % 360;
        c.save();
        c.rotate(ang, cx, cy);
        RectF d = new RectF(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2);
        if (m != null && m.art != null && !m.art.isRecycled()) {
            circleBitmap(c, d, m.art);
        } else {
            fill.setColor(0xFF1C1C1E);
            c.drawOval(d, fill);
            border.setStrokeWidth(Math.max(1, s * 0.02f));
            border.setColor(0xFF3A3A3C);
            c.drawCircle(cx, cy, s * 0.36f, border);
            c.drawCircle(cx, cy, s * 0.26f, border);
            fill.setShader(new LinearGradient(cx - s * 0.18f, cy - s * 0.18f, cx + s * 0.18f, cy + s * 0.18f, 0xFFFF375F, PURPLE, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, s * 0.18f, fill);
            fill.setShader(null);
        }
        fill.setColor(0xFF000000);
        c.drawCircle(cx, cy, s * 0.07f, fill);
        c.restore();
    }

    void ring(Canvas c, float cx, float cy, float s, int pct, int col) {
        border.setStrokeWidth(s * 0.14f);
        border.setColor(0xFF3A3A3C);
        float r = s / 2 - s * 0.07f;
        c.drawCircle(cx, cy, r, border);
        border.setColor(col);
        border.setStrokeCap(Paint.Cap.ROUND);
        c.drawArc(new RectF(cx - r, cy - r, cx + r, cy + r), -90, 360f * Math.max(0, Math.min(100, pct)) / 100f, false, border);
        border.setStrokeCap(Paint.Cap.BUTT);
    }

    void drawWave(Canvas c, float x, float cy, float h, int color, boolean on, int n, long now) {
        float bw = 2.2f * dp, gap = 1.8f * dp, t = now / 1000f;
        fill.setColor(on ? color : 0xFF7C7C80);
        for (int i = 0; i < n; i++) {
            float ph = 0.5f + 0.5f * (float) Math.sin(t * (6f + (i * 37 % 7)) * (on ? 1f : 0.3f) + i * 1.7f);
            float env = 0.55f + 0.45f * (float) Math.sin(Math.PI * (i + 0.5f) / n);
            float hh = on ? h * env * (0.25f + 0.75f * ph) : h * env * (0.15f + 0.3f * ph);
            float bx = x + i * (bw + gap);
            c.drawRoundRect(new RectF(bx, cy - hh / 2, bx + bw, cy + hh / 2), bw / 2, bw / 2, fill);
        }
    }

    void navArrow(Canvas c, float cx, float cy, float s, Hub.Live l) {
        if (l.big != null && !l.big.isRecycled()) {
            c.drawBitmap(l.big, null, new RectF(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2), bmp);
        } else {
            Icons.arrow(c, cx, cy, s, WHITE);
        }
    }

    void appIcon(Canvas c, float cx, float cy, float s, String pkg) {
        Bitmap b = Hub.appIcon(getContext(), pkg);
        RectF d = new RectF(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2);
        if (b != null) {
            c.save();
            Path pth = new Path();
            pth.addRoundRect(d, s * 0.24f, s * 0.24f, Path.Direction.CW);
            c.clipPath(pth);
            c.drawBitmap(b, null, d, bmp);
            c.restore();
        } else {
            fill.setColor(0xFF3A3A3C);
            c.drawRoundRect(d, s * 0.24f, s * 0.24f, fill);
        }
    }

    void notiAvatar(Canvas c, float cx, float cy, float s, Hub.Noti n) {
        RectF d = new RectF(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2);
        if (n.pic != null && !n.pic.isRecycled()) {
            circleBitmap(c, d, n.pic);
            appIcon(c, d.right - s * 0.16f, d.bottom - s * 0.16f, s * 0.42f, n.pkg);
        } else {
            appIcon(c, cx, cy, s, n.pkg);
        }
    }

    void artSquare(Canvas c, RectF d, float radius, Bitmap b) {
        c.save();
        Path pth = new Path();
        pth.addRoundRect(d, radius, radius, Path.Direction.CW);
        c.clipPath(pth);
        if (b != null && !b.isRecycled()) c.drawBitmap(b, null, d, bmp);
        else {
            fill.setShader(new LinearGradient(d.left, d.top, d.right, d.bottom, new int[]{0xFFFF375F, 0xFFFF2D55, PURPLE}, null, Shader.TileMode.CLAMP));
            c.drawRect(d, fill);
            fill.setShader(null);
            Icons.note(c, d.centerX(), d.centerY(), d.width() * 0.6f, WHITE);
        }
        c.restore();
    }

    void circleBitmap(Canvas c, RectF d, Bitmap b) {
        c.save();
        Path pth = new Path();
        pth.addOval(d, Path.Direction.CW);
        c.clipPath(pth);
        // recorte cuadrado centrado para que no se deforme
        int w = b.getWidth(), h = b.getHeight(), m = Math.min(w, h);
        android.graphics.Rect src = new android.graphics.Rect((w - m) / 2, (h - m) / 2, (w - m) / 2 + m, (h - m) / 2 + m);
        c.drawBitmap(b, src, d, bmp);
        c.restore();
    }

    void initial(Canvas c, RectF d, String who) {
        fill.setShader(new LinearGradient(d.left, d.top, d.right, d.bottom, 0xFF8E8E93, 0xFF48484A, Shader.TileMode.CLAMP));
        c.drawOval(d, fill);
        fill.setShader(null);
        txt.setTypeface(bold); txt.setTextSize(d.height() * 0.42f);
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setColor(WHITE);
        c.drawText(who == null || who.isEmpty() ? "?" : who.substring(0, 1).toUpperCase(), d.centerX(), d.centerY() + d.height() * 0.15f, txt);
        txt.setTextAlign(Paint.Align.LEFT);
    }

    void circleBtn(Canvas c, float cx, float cy, float r, int color, String id) {
        fill.setColor(color);
        c.drawCircle(cx, cy, r, fill);
        btns.add(new Btn(new RectF(cx - r, cy - r, cx + r, cy + r), id));
    }

    /** Botón tipo pastilla alineado a la derecha en x. Devuelve su ancho. */
    float pill(Canvas c, float rightX, float cy, String label, int bgc, int fg, String id) {
        txt.setTypeface(bold); txt.setTextSize(13.5f * dp);
        float w = txt.measureText(label) + 28 * dp;
        RectF b = new RectF(rightX - w, cy - 19 * dp, rightX, cy + 19 * dp);
        fill.setColor(bgc);
        c.drawRoundRect(b, 19 * dp, 19 * dp, fill);
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setColor(fg);
        c.drawText(label, b.centerX(), cy + txt.getTextSize() * 0.35f, txt);
        txt.setTextAlign(Paint.Align.LEFT);
        btns.add(new Btn(b, id));
        return w;
    }

    void btnRect(Canvas c, RectF b, int bgc, String label, int fg, String id) {
        fill.setColor(bgc);
        c.drawRoundRect(b, b.height() / 2, b.height() / 2, fill);
        txt.setTypeface(bold); txt.setTextSize(14.5f * dp);
        txt.setTextAlign(Paint.Align.CENTER);
        txt.setColor(fg);
        c.drawText(label, b.centerX(), b.centerY() + txt.getTextSize() * 0.35f, txt);
        txt.setTextAlign(Paint.Align.LEFT);
        btns.add(new Btn(b, id));
    }

    // ------------------------------------------------------------------ texto

    void left(Canvas c, String s, float x, float cy, int color) {
        txt.setColor(color);
        txt.setTextAlign(Paint.Align.LEFT);
        c.drawText(s == null ? "" : s, x, cy + txt.getTextSize() * 0.35f, txt);
    }

    void right(Canvas c, String s, float x, float cy, int color) {
        txt.setColor(color);
        txt.setTextAlign(Paint.Align.RIGHT);
        c.drawText(s == null ? "" : s, x, cy + txt.getTextSize() * 0.35f, txt);
        txt.setTextAlign(Paint.Align.LEFT);
    }

    String ell(String s, float w) {
        if (s == null || w <= 0) return "";
        return TextUtils.ellipsize(s, txt, w, TextUtils.TruncateAt.END).toString();
    }

    static boolean has(String t, String... words) {
        if (t == null) return false;
        String l = t.toLowerCase();
        for (String w : words) if (l.contains(w)) return true;
        return false;
    }

    static String fmt(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        String ss = (sec < 10 ? "0" : "") + sec;
        if (h > 0) return h + ":" + (m < 10 ? "0" : "") + m + ":" + ss;
        return m + ":" + ss;
    }

    int battery() {
        try {
            BatteryManager bm = (BatteryManager) getContext().getSystemService(Context.BATTERY_SERVICE);
            int v = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            return v > 0 ? v : 50;
        } catch (Exception e) {
            return 50;
        }
    }
}
