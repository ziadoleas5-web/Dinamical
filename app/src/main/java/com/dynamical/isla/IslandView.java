package com.dynamical.isla;

import android.app.PendingIntent;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** La isla: se estira con muelle, dibuja cada estado y responde a toques. */
public class IslandView extends View {

    static final int WHITE = 0xFFFFFFFF, GREEN = 0xFF30D158, RED = 0xFFFF3B30, ORANGE = 0xFFFF9F0A,
            GRAY = 0xFF8E8E93, PURPLE = 0xFFBF5AF2, YELLOW = 0xFFFFD60A, BLUE = 0xFF0A84FF, DARK = 0xFF3A3A3C;

    final IslandService svc;
    final float dp;
    Prefs p;

    // tamaño animado (px) y objetivo
    float aw, ah, vw, vh, tw, th;
    boolean animating;
    long lastNs;

    String geom = "idle", key = "", secondary;
    long keyAt;

    // avisos cortos (Ring, SHHH, Bluetooth…)
    String trans, transText;
    long transAt;
    final Runnable endTrans = () -> { trans = null; refresh(); };

    String expanded;           // "music", "timer", "call"
    boolean autoOpen;
    final Runnable autoClose = () -> {
        if (autoOpen && "music".equals(expanded)) { expanded = null; refresh(); }
        autoOpen = false;
    };

    boolean edit;
    long bounceAt, unlockAt;
    int winX, winY, winW, winH;

    final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG), border = new Paint(Paint.ANTI_ALIAS_FLAG),
            dash = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
            bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    final TextPaint txt = new TextPaint(Paint.ANTI_ALIAS_FLAG);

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
        txt.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        p = Prefs.load(ctx);
    }

    // ------------------------------------------------------------------ estado

    public void reloadPrefs() {
        p = Prefs.load(getContext());
        refresh();
    }

    public void setEdit(boolean on) {
        edit = on;
        refresh();
    }

    float screenW() { return getResources().getDisplayMetrics().widthPixels; }

    float cxPx() { return p.cx < 0 ? screenW() / 2f : p.cx * dp; }

    boolean showCall() {
        return Hub.call != null && p.fCalls && !"sistema".equals(p.callMode);
    }

    boolean ringing() { return showCall() && Hub.call.ringing; }

    String primary() {
        if (showCall()) return "call";
        if (Hub.locked && p.fLock) return "lock";
        if (Hub.timer != null && p.fTimer) return "timer";
        if (Hub.music != null && p.fMusic) return "music";
        return null;
    }

    String second(String pr) {
        if (Hub.timer != null && p.fTimer && !"timer".equals(pr)) return "timer";
        if (Hub.music != null && p.fMusic && !"music".equals(pr)) return "music";
        return null;
    }

    void compute() {
        secondary = null;
        if (trans != null) { geom = "btOn".equals(trans) ? "cmpL" : "cmp"; key = "t:" + trans; return; }
        if (ringing()) { geom = "call"; key = "cr"; return; }
        if ("music".equals(expanded) && Hub.music != null && p.fMusic) { geom = "music"; key = "mx"; return; }
        if ("timer".equals(expanded) && Hub.timer != null && p.fTimer) { geom = "timer"; key = "tx"; return; }
        if ("call".equals(expanded) && showCall()) { geom = "call"; key = "ca"; return; }
        expanded = null;
        String pr = primary();
        if ("call".equals(pr)) { geom = "cmp"; key = "cc"; }
        else if ("lock".equals(pr)) { geom = "cmpS"; key = "lk"; }
        else if ("timer".equals(pr)) { geom = "cmp"; key = "tc"; }
        else if ("music".equals(pr)) { geom = "cmp"; key = "mc"; }
        else { geom = "idle"; key = "idle"; }
        if ("cmp".equals(geom)) secondary = second(pr);
    }

    float[] dims(String g) {
        float W = p.w * dp, H = p.h * dp, SW = screenW();
        switch (g) {
            case "cmp": return new float[]{Math.min(SW - 12 * dp, Math.max(W + 120 * dp, W * 1.6f)), H};
            case "cmpS": return new float[]{W + 58 * dp, H};
            case "cmpL": return new float[]{Math.min(SW - 12 * dp, Math.max(W + 170 * dp, W * 1.9f)), H};
            case "music": return new float[]{SW - 14 * dp, 168 * dp};
            case "call": return new float[]{SW - 14 * dp, 82 * dp};
            case "timer": return new float[]{SW - 14 * dp, 76 * dp};
            default: return new float[]{W, H};
        }
    }

    RectF rectFor(float w, float h) {
        float SW = screenW(), m = 6 * dp;
        float left = cxPx() - w / 2f;
        left = Math.max(m, Math.min(SW - m - w, left));
        float top = p.top * dp;
        return new RectF(left, top, left + w, top + h);
    }

    RectF bubbleRect(RectF r) {
        float s = r.height();
        float left = Math.min(screenW() - s - 4 * dp, r.right + 6 * dp);
        return new RectF(left, r.top, left + s, r.top + s);
    }

    public void refresh() {
        if (p == null) p = Prefs.load(getContext());
        if (!p.active) {
            setVisibility(GONE);
            svc.setWindow(0, 0, 1, 1);
            return;
        }
        setVisibility(VISIBLE);
        String old = key;
        compute();
        if (!key.equals(old)) keyAt = SystemClock.uptimeMillis();
        if ("lk".equals(key) && Hub.unlocking && unlockAt == 0) unlockAt = SystemClock.uptimeMillis();
        if (!Hub.unlocking) unlockAt = 0;
        float[] d = dims(geom);
        tw = d[0];
        th = d[1];
        if (aw <= 0) { aw = tw; ah = th; }
        animating = true;
        lastNs = 0;
        fitWindow(true);
        invalidate();
    }

    void fitWindow(boolean union) {
        RectF u = rectFor(aw, ah);
        if (union) u.union(rectFor(tw, th));
        if (secondary != null) u.union(bubbleRect(rectFor(union ? tw : aw, union ? th : ah)));
        float pad = (p.bw + 7) * dp;
        winX = (int) Math.floor(u.left - pad);
        winY = (int) Math.floor(u.top - pad);
        winW = (int) Math.ceil(u.width() + 2 * pad);
        winH = (int) Math.ceil(u.height() + 2 * pad);
        svc.setWindow(winX, winY, winW, winH);
    }

    // ------------------------------------------------------------------ acciones externas

    public void flash(String type, String text, int ms) {
        if (p == null || !p.active) return;
        trans = type;
        transText = text;
        transAt = SystemClock.uptimeMillis();
        expanded = null;
        autoOpen = false;
        removeCallbacks(endTrans);
        postDelayed(endTrans, ms);
        refresh();
    }

    public void autoExpandMusic() {
        if (ringing() || trans != null || p == null || !p.fMusic) return;
        expanded = "music";
        autoOpen = true;
        removeCallbacks(autoClose);
        postDelayed(autoClose, 3200);
        refresh();
    }

    public void collapse() {
        if (expanded != null && !ringing()) { expanded = null; refresh(); }
    }

    /** Botones de "Probar animaciones" de la app. */
    public void demo(String what) {
        long now = System.currentTimeMillis();
        switch (what) {
            case "music": {
                Hub.Music m = new Hub.Music();
                m.title = "Canción de prueba";
                m.artist = "Dynamical";
                m.playing = true;
                m.duration = 203000;
                m.updateTime = SystemClock.elapsedRealtime();
                Hub.music = m;
                autoExpandMusic();
                break;
            }
            case "pause": {
                Hub.Music m = Hub.music;
                if (m == null) { demo("music"); return; }
                act("pp");
                break;
            }
            case "call": {
                Hub.Call c = new Hub.Call();
                c.who = "Mamá";
                c.app = "WhatsApp";
                c.pkg = "demo";
                c.ringing = true;
                Hub.call = c;
                refresh();
                break;
            }
            case "ring": flash("ring", null, 2400); break;
            case "noring": flash("noring", null, 2400); break;
            case "dndOn": flash("nocheOn", null, 2400); break;
            case "dndOff": flash("nocheOff", null, 2400); break;
            case "bt": flash("btOn", "Mis AirPods", 3000); break;
            case "btOff": flash("btOff", "Mis AirPods", 2400); break;
            case "charge": flash("carga", null, 2800); break;
            case "timer": {
                Hub.Timer t = new Hub.Timer();
                t.key = "demo";
                t.end = now + 10500;
                Hub.timer = t;
                refresh();
                break;
            }
            case "lock": {
                Hub.locked = true;
                Hub.unlocking = false;
                refresh();
                postDelayed(() -> { Hub.unlocking = true; refresh(); }, 2200);
                postDelayed(() -> { Hub.locked = false; Hub.unlocking = false; refresh(); }, 3000);
                break;
            }
            case "clear":
                Hub.music = null; Hub.call = null; Hub.timer = null; expanded = null;
                refresh();
                break;
        }
    }

    void act(String id) {
        Hub.Music m = Hub.music;
        Hub.Call c = Hub.call;
        Hub.Timer t = Hub.timer;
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
                    break;
                case "next":
                    if (m != null && m.ctl != null) m.ctl.getTransportControls().skipToNext();
                    else if (m != null) { m.position = 0; m.updateTime = SystemClock.elapsedRealtime(); }
                    break;
                case "prev":
                    if (m != null && m.ctl != null) m.ctl.getTransportControls().skipToPrevious();
                    else if (m != null) { m.position = 0; m.updateTime = SystemClock.elapsedRealtime(); }
                    break;
                case "si":
                    if (c == null) break;
                    if (c.answer != null) send(c.answer);
                    c.ringing = false;
                    c.start = System.currentTimeMillis();
                    expanded = null;
                    break;
                case "no":
                    if (c == null) break;
                    if (c.decline != null) send(c.decline);
                    Hub.call = null;
                    expanded = null;
                    break;
                case "tpp":
                    if (t == null) break;
                    if (t.pause != null) send(t.pause);
                    if (t.running) { t.left = t.remaining(); t.running = false; }
                    else { t.end = System.currentTimeMillis() + t.left; t.running = true; }
                    break;
                case "tx":
                    if (t == null) break;
                    if (t.cancel != null) send(t.cancel);
                    Hub.timer = null;
                    expanded = null;
                    break;
            }
        } catch (Exception ignored) {
        }
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        refresh();
    }

    static void send(PendingIntent pi) {
        try { pi.send(); } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ toques

    float downX, downY, dragCx, dragTop;
    boolean moved;

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getRawX(), y = e.getRawY();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_OUTSIDE:
                collapse();
                return true;
            case MotionEvent.ACTION_DOWN:
                downX = x; downY = y; moved = false;
                dragCx = cxPx(); dragTop = p.top * dp;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(x - downX) + Math.abs(y - downY) > 8 * dp) moved = true;
                if (edit && moved && "idle".equals(geom)) {
                    float sw = screenW();
                    float ncx = Math.max(aw / 2 + 4 * dp, Math.min(sw - aw / 2 - 4 * dp, dragCx + (x - downX)));
                    float ntop = Math.max(0, Math.min(300 * dp, dragTop + (y - downY)));
                    p.cx = ncx / dp;
                    p.top = ntop / dp;
                    fitWindow(false);
                    invalidate();
                } else if (!edit && moved && (y - downY) > 30 * dp && "idle".equals(geom) == false && expanded == null) {
                    // deslizar hacia abajo sobre la isla la abre
                    String pr = primary();
                    if ("music".equals(pr) || "timer".equals(pr) || ("call".equals(pr) && !Hub.call.ringing)) {
                        expanded = pr;
                        refresh();
                    }
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (edit && moved) {
                    Prefs.savePos(getContext(), p.cx, p.top);
                    return true;
                }
                if (!moved) tap(x, y);
                return true;
        }
        return super.onTouchEvent(e);
    }

    void tap(float x, float y) {
        for (Btn b : btns) {
            RectF hit = new RectF(b.r);
            hit.inset(-6 * dp, -6 * dp);
            if (hit.contains(x, y)) { act(b.id); return; }
        }
        if (secondary != null && bubbleRect(rectFor(aw, ah)).contains(x, y)) {
            expanded = secondary;
            refresh();
            return;
        }
        if (trans != null) return;
        if (expanded != null) { collapse(); return; }
        String pr = primary();
        if ("music".equals(pr) || "timer".equals(pr) || ("call".equals(pr) && !Hub.call.ringing)) {
            expanded = pr;
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            refresh();
        } else {
            bounceAt = SystemClock.uptimeMillis();
            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            invalidate();
        }
    }

    // ------------------------------------------------------------------ dibujo

    @Override
    protected void onDraw(Canvas c) {
        long ns = System.nanoTime();
        float dt = lastNs == 0 ? 0.016f : Math.min(0.033f, (ns - lastNs) / 1e9f);
        lastNs = ns;
        long now = SystemClock.uptimeMillis();

        // ¿se acabó el temporizador?
        Hub.Timer tm = Hub.timer;
        if (tm != null && tm.running && tm.remaining() <= 0) {
            Hub.timer = null;
            post(() -> flash("tiempo", null, 3000));
        }

        if (animating) {
            float k = 260f, damp = 2f * (float) Math.sqrt(k) * 0.62f;
            vw += (k * (tw - aw) - damp * vw) * dt;
            aw += vw * dt;
            vh += (k * (th - ah) - damp * vh) * dt;
            ah += vh * dt;
            if (Math.abs(tw - aw) < 0.5f && Math.abs(th - ah) < 0.5f && Math.abs(vw) < 8 && Math.abs(vh) < 8) {
                aw = tw; ah = th; vw = 0; vh = 0;
                animating = false;
                fitWindow(false);
            }
        }

        c.save();
        c.translate(-winX, -winY);
        RectF r = rectFor(aw, ah);

        float bt = (now - bounceAt) / 350f;
        if (bt >= 0 && bt < 1) {
            float s = 1f + 0.12f * (float) Math.sin(Math.PI * bt);
            c.scale(s, s, r.centerX(), r.centerY());
        }

        float rad = Math.min(ah / 2f, ("music".equals(geom) ? 46 : 42) * dp);
        if (p.bw > 0) {
            border.setColor(p.bc);
            border.setStrokeWidth(p.bw * dp);
            RectF br = new RectF(r);
            br.inset(-p.bw * dp / 2f, -p.bw * dp / 2f);
            c.drawRoundRect(br, rad + p.bw * dp / 2f, rad + p.bw * dp / 2f, border);
        }
        c.drawRoundRect(r, rad, rad, bg);
        if (edit) {
            RectF er = new RectF(r);
            er.inset(-4 * dp, -4 * dp);
            c.drawRoundRect(er, rad + 4 * dp, rad + 4 * dp, dash);
        }

        float alpha = Math.max(0, Math.min(1, (now - keyAt - 110) / 240f));
        btns.clear();
        if (!"idle".equals(geom) && alpha > 0) {
            c.save();
            Path clip = new Path();
            clip.addRoundRect(r, rad, rad, Path.Direction.CW);
            c.clipPath(clip);
            int sl = c.saveLayerAlpha(r, (int) (alpha * 255));
            content(c, r, now);
            c.restoreToCount(sl);
            c.restore();
        }

        if (secondary != null && !animating) {
            RectF b = bubbleRect(r);
            c.drawOval(b, bg);
            float is = b.height() * 0.62f;
            if ("timer".equals(secondary)) Icons.timer(c, b.centerX(), b.centerY(), is, ORANGE);
            else musicIcon(c, b.centerX(), b.centerY(), is, now);
        }
        c.restore();

        if (animating || !"idle".equals(geom) || alpha < 1 || (bt >= 0 && bt < 1)) postInvalidateOnAnimation();
    }

    void content(Canvas c, RectF r, long now) {
        float H = r.height();
        float pad = p.h * dp * 0.32f;
        float lx = r.left + pad, rx = r.right - pad, cy = r.centerY();
        float is = p.h * dp * 0.62f;
        float ts = p.h * dp * 0.42f;
        txt.setTextSize(ts);
        float t = (now - transAt) / 1000f;
        float shake = t < 1.5f ? (float) (Math.sin(t * 22) * 18 * (1 - t / 1.5f)) : 0;
        float rise = t < 0.7f ? (float) Math.pow(1 - t / 0.7f, 3) * is * 0.9f : 0;

        switch (key) {
            case "t:ring":
                Icons.bell(c, lx + is / 2, cy, is, WHITE, shake);
                right(c, "Ring ring!", rx, cy, WHITE);
                break;
            case "t:noring":
                Icons.bellOff(c, lx + is / 2, cy, is, shake);
                right(c, "No ring", rx, cy, 0xFFFF453A);
                break;
            case "t:nocheOn":
                Icons.moon(c, lx + is / 2, cy + rise, is);
                right(c, "SHHH…", rx, cy, PURPLE);
                break;
            case "t:nocheOff":
                Icons.sun(c, lx + is / 2, cy + rise, is, t * 60);
                right(c, "BZZZ! \uD83D\uDC1D", rx, cy, YELLOW);
                break;
            case "t:carga": {
                int pct = battery();
                Icons.bolt(c, lx + is / 2, cy, is, GREEN);
                left(c, "Cargando", lx + is + 6 * dp, cy, WHITE);
                float bwid = Icons.batteryWidth(is);
                Icons.battery(c, rx - bwid, cy, is, pct, GREEN);
                right(c, pct + "%", rx - bwid - 6 * dp, cy, GREEN);
                break;
            }
            case "t:btOn": {
                Icons.bluetooth(c, lx + is / 2, cy + rise, is, true);
                txt.setTextSize(ts);
                float statusW = txt.measureText("Conectado");
                float avail = rx - statusW - 12 * dp - (lx + is + 7 * dp);
                left(c, ell(transText == null ? "Bluetooth" : transText, avail), lx + is + 7 * dp, cy, WHITE);
                right(c, "Conectado", rx, cy, BLUE);
                break;
            }
            case "t:btOff":
                Icons.bluetooth(c, lx + is / 2, cy, is, false);
                right(c, "Desconectado", rx, cy, GRAY);
                break;
            case "t:tiempo":
                c.save();
                c.rotate(shake, lx + is / 2, cy);
                Icons.timer(c, lx + is / 2, cy, is, ORANGE);
                c.restore();
                right(c, "¡Tiempo!", rx, cy, ORANGE);
                break;
            case "mc": {
                Hub.Music m = Hub.music;
                if (m == null) break;
                musicIcon(c, lx + is / 2, cy, is, now);
                drawEq(c, rx, cy, H * 0.6f, p.bar, m.playing, now);
                break;
            }
            case "tc": {
                Hub.Timer tmr = Hub.timer;
                if (tmr == null) break;
                Icons.timer(c, lx + is / 2, cy, is, ORANGE);
                right(c, fmt(tmr.remaining() + 999), rx, cy, ORANGE);
                break;
            }
            case "cc": {
                Hub.Call call = Hub.call;
                if (call == null) break;
                Icons.phone(c, lx + is * 0.45f, cy, is * 0.9f, GREEN);
                left(c, fmt(System.currentTimeMillis() - call.start), lx + is + 4 * dp, cy, GREEN);
                drawEq(c, rx, cy, H * 0.6f, GREEN, true, now);
                break;
            }
            case "lk": {
                float open = unlockAt == 0 ? 0 : Math.min(1, (now - unlockAt) / 300f);
                Icons.lock(c, lx + is / 2, cy, is, open);
                break;
            }
            case "mx": drawMusicBig(c, r, now); break;
            case "cr": drawCallRinging(c, r); break;
            case "ca": drawCallActive(c, r); break;
            case "tx": drawTimerBig(c, r); break;
        }
    }

    // ---------- piezas

    void musicIcon(Canvas c, float cx, float cy, float s, long now) {
        Hub.Music m = Hub.music;
        float k = (m != null && m.playing) ? 1f - 0.06f * (0.5f + 0.5f * (float) Math.sin(now / 1000f * 5.2f)) : 1f;
        float hs = s * k / 2f;
        RectF d = new RectF(cx - hs, cy - hs, cx + hs, cy + hs);
        art(c, d, s * 0.18f, m == null ? null : m.art);
    }

    void art(Canvas c, RectF d, float rad, Bitmap b) {
        c.save();
        Path pth = new Path();
        pth.addRoundRect(d, rad, rad, Path.Direction.CW);
        c.clipPath(pth);
        if (b != null && !b.isRecycled()) {
            c.drawBitmap(b, null, d, bmp);
        } else {
            fill.setShader(new LinearGradient(d.left, d.top, d.right, d.bottom,
                    new int[]{0xFFFF375F, 0xFFFF2D55, PURPLE}, null, Shader.TileMode.CLAMP));
            c.drawRect(d, fill);
            fill.setShader(null);
            Icons.note(c, d.centerX(), d.centerY(), d.width() * 0.68f, WHITE);
        }
        c.restore();
    }

    void drawEq(Canvas c, float right, float cy, float h, int color, boolean on, long now) {
        float bw = 3 * dp, gap = 2 * dp, t = now / 1000f;
        float[] fr = {5.5f, 9f, 7f, 10.5f, 8f};
        fill.setColor(on ? color : 0xFF7C7C80);
        for (int i = 0; i < 5; i++) {
            float ph = 0.5f + 0.5f * (float) Math.sin(t * fr[i] * (on ? 1f : 0.3f) + i * 1.3f);
            float hh = on ? h * (0.2f + 0.8f * ph) : h * (0.15f + 0.3f * ph);
            float x = right - (5 - i) * (bw + gap) + gap;
            c.drawRoundRect(new RectF(x, cy - hh / 2, x + bw, cy + hh / 2), bw / 2, bw / 2, fill);
        }
    }

    void drawMusicBig(Canvas c, RectF r, long now) {
        Hub.Music m = Hub.music;
        if (m == null) return;
        float L = r.left + 20 * dp, R = r.right - 20 * dp, T = r.top + 18 * dp;
        art(c, new RectF(L, T, L + 52 * dp, T + 52 * dp), 12 * dp, m.art);
        float tx = L + 64 * dp, eqW = 23 * dp;
        txt.setTextSize(15 * dp);
        left(c, ell(m.title, R - eqW - 10 * dp - tx), tx, T + 17 * dp, WHITE);
        txt.setTextSize(13 * dp);
        left(c, ell(m.artist, R - eqW - 10 * dp - tx), tx, T + 37 * dp, GRAY);
        drawEq(c, R, T + 26 * dp, 20 * dp, p.bar, m.playing, now);

        long pos = m.now();
        float py = T + 76 * dp;
        txt.setTextSize(11 * dp);
        left(c, fmt(pos), L, py, GRAY);
        right(c, m.duration > 0 ? "-" + fmt(m.duration - pos) : "", R, py, GRAY);
        float bl = L + 38 * dp, br = R - 42 * dp;
        fill.setColor(DARK);
        c.drawRoundRect(new RectF(bl, py - 2.5f * dp, br, py + 2.5f * dp), 3 * dp, 3 * dp, fill);
        if (m.duration > 0) {
            fill.setColor(WHITE);
            c.drawRoundRect(new RectF(bl, py - 2.5f * dp, bl + (br - bl) * Math.min(1f, pos / (float) m.duration), py + 2.5f * dp), 3 * dp, 3 * dp, fill);
        }

        float cy = T + 118 * dp, cx = r.centerX();
        Icons.prev(c, cx - 80 * dp, cy, 26 * dp);
        if (m.playing) Icons.pause(c, cx, cy, 34 * dp, WHITE);
        else Icons.play(c, cx, cy, 34 * dp, WHITE);
        Icons.next(c, cx + 80 * dp, cy, 26 * dp);
        float b = 26 * dp;
        btns.add(new Btn(new RectF(cx - 80 * dp - b, cy - b, cx - 80 * dp + b, cy + b), "prev"));
        btns.add(new Btn(new RectF(cx - b, cy - b, cx + b, cy + b), "pp"));
        btns.add(new Btn(new RectF(cx + 80 * dp - b, cy - b, cx + 80 * dp + b, cy + b), "next"));
    }

    void avatar(Canvas c, float cx, float cy, float s, Hub.Call call) {
        RectF d = new RectF(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2);
        if (call.avatar != null && !call.avatar.isRecycled()) {
            c.save();
            Path pth = new Path();
            pth.addOval(d, Path.Direction.CW);
            c.clipPath(pth);
            c.drawBitmap(call.avatar, null, d, bmp);
            c.restore();
        } else {
            fill.setShader(new LinearGradient(d.left, d.top, d.right, d.bottom, 0xFF8E8E93, 0xFF48484A, Shader.TileMode.CLAMP));
            c.drawOval(d, fill);
            fill.setShader(null);
            txt.setTextSize(s * 0.42f);
            txt.setTextAlign(Paint.Align.CENTER);
            txt.setColor(WHITE);
            String ini = call.who.isEmpty() ? "?" : call.who.substring(0, 1).toUpperCase();
            c.drawText(ini, cx, cy + s * 0.15f, txt);
            txt.setTextAlign(Paint.Align.LEFT);
        }
    }

    void circleBtn(Canvas c, float cx, float cy, float rr, int color, String id) {
        fill.setColor(color);
        c.drawCircle(cx, cy, rr, fill);
        btns.add(new Btn(new RectF(cx - rr, cy - rr, cx + rr, cy + rr), id));
    }

    void drawCallRinging(Canvas c, RectF r) {
        Hub.Call call = Hub.call;
        if (call == null) return;
        float L = r.left + 15 * dp, cy = r.centerY(), rr = 25 * dp;
        avatar(c, L + 26 * dp, cy, 52 * dp, call);
        float gx = r.right - 15 * dp - rr, rxb = gx - 2 * rr - 12 * dp;
        circleBtn(c, rxb, cy, rr, RED, "no");
        Icons.hang(c, rxb, cy, 24 * dp);
        circleBtn(c, gx, cy, rr, GREEN, "si");
        Icons.phone(c, gx, cy, 24 * dp, WHITE);
        float tx = L + 64 * dp, avail = rxb - rr - 8 * dp - tx;
        boolean wa = call.pkg.contains("whatsapp") || "WhatsApp".equals(call.app);
        txt.setTextSize(12 * dp);
        left(c, ell(wa ? "Llamada de WhatsApp" : call.app, avail), tx, cy - 9 * dp, wa ? GREEN : GRAY);
        txt.setTextSize(19 * dp);
        left(c, ell(call.who, avail), tx, cy + 13 * dp, WHITE);
    }

    void drawCallActive(Canvas c, RectF r) {
        Hub.Call call = Hub.call;
        if (call == null) return;
        float L = r.left + 15 * dp, cy = r.centerY(), rr = 25 * dp;
        avatar(c, L + 26 * dp, cy, 52 * dp, call);
        float hx = r.right - 15 * dp - rr;
        circleBtn(c, hx, cy, rr, RED, "no");
        Icons.hang(c, hx, cy, 24 * dp);
        float tx = L + 64 * dp, avail = hx - rr - 8 * dp - tx;
        txt.setTextSize(12 * dp);
        left(c, fmt(System.currentTimeMillis() - call.start), tx, cy - 9 * dp, GREEN);
        txt.setTextSize(19 * dp);
        left(c, ell(call.who, avail), tx, cy + 13 * dp, WHITE);
    }

    void drawTimerBig(Canvas c, RectF r) {
        Hub.Timer t = Hub.timer;
        if (t == null) return;
        float L = r.left + 14 * dp, cy = r.centerY(), rr = 23 * dp;
        circleBtn(c, L + rr, cy, rr, 0xFF5A3A00, "tpp");
        if (t.running) Icons.pause(c, L + rr, cy, 22 * dp, ORANGE);
        else Icons.play(c, L + rr, cy, 22 * dp, ORANGE);
        float xx = L + rr * 3 + 8 * dp;
        circleBtn(c, xx, cy, rr, DARK, "tx");
        Icons.x(c, xx, cy, 20 * dp);
        txt.setTextSize(14 * dp);
        left(c, "Temporizador", xx + rr + 12 * dp, cy, ORANGE);
        txt.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        txt.setTextSize(38 * dp);
        right(c, fmt(t.remaining() + 999), r.right - 18 * dp, cy, ORANGE);
        txt.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
    }

    // ---------- texto

    void left(Canvas c, String s, float x, float cy, int color) {
        txt.setColor(color);
        txt.setTextAlign(Paint.Align.LEFT);
        c.drawText(s, x, cy + txt.getTextSize() * 0.35f, txt);
    }

    void right(Canvas c, String s, float x, float cy, int color) {
        txt.setColor(color);
        txt.setTextAlign(Paint.Align.RIGHT);
        c.drawText(s, x, cy + txt.getTextSize() * 0.35f, txt);
        txt.setTextAlign(Paint.Align.LEFT);
    }

    String ell(String s, float w) {
        if (s == null) return "";
        if (w <= 0) return "";
        return TextUtils.ellipsize(s, txt, w, TextUtils.TruncateAt.END).toString();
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
