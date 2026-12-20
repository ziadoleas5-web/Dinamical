package com.dynamical.isla;

import android.app.PendingIntent;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.session.MediaController;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.HashMap;
import java.util.Map;

/** Lo que está pasando ahora mismo en el móvil. */
public class Hub {

    public static class Music {
        public String title = "", artist = "", pkg = "";
        public Bitmap art;
        public boolean playing, whatsapp, musicApp;
        public long duration, position, updateTime;
        public float speed = 1f;
        public long pausedAt; // cuándo se pausó (0 = sonando)
        public MediaController ctl; // null = demostración

        public long now() {
            if (!playing) return position;
            long p = position + (long) ((SystemClock.elapsedRealtime() - updateTime) * speed);
            return duration > 0 ? Math.min(p, duration) : p;
        }
    }

    public static class Call {
        public String who = "", app = "", pkg = "", key = "";
        public Bitmap avatar;
        public boolean ringing;
        public long start;
        public PendingIntent answer, decline, open;
    }

    public static class Timer {
        public long end, left, total;
        public boolean running = true;
        public String key = "";
        public PendingIntent pause, cancel, open;

        public long remaining() {
            return running ? Math.max(0, end - System.currentTimeMillis()) : left;
        }
    }

    /** Actividad "en vivo": Maps, cronómetro, grabadora, Uber, partidos, alarma… */
    public static class Live {
        public String key = "", pkg = "", kind = "lv", title = "", text = "", sub = "";
        public Bitmap big;
        public boolean hasChrono, countDown;
        public long chrono;            // System.currentTimeMillis() de referencia
        public int prog = -1, max;
        public PendingIntent open, a1, a2;
        public String a1t = "", a2t = "";
        public long expire; // 0 = no caduca
        public long acc;    // tiempo guardado al pausar el cronómetro propio

        /** Texto de tiempo: cronómetro si lo hay; si no, el texto que manda la app. */
        public String clock() {
            if (!hasChrono && acc > 0) return IslandView.fmt(acc);
            if (hasChrono) {
                long ms = countDown ? chrono - System.currentTimeMillis() : System.currentTimeMillis() - chrono;
                return IslandView.fmt(Math.max(0, ms) + (countDown ? 999 : 0));
            }
            String t = timeIn(title);
            if (t == null) t = timeIn(text);
            return t == null ? title : t;
        }

        static String timeIn(String s) {
            if (s == null) return null;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d{1,2}(:\\d{2}){1,2}").matcher(s);
            return m.find() ? m.group() : null;
        }
    }

    /** Sonido de una app sin reproductor (TikTok, Instagram…). */
    public static class AppAudio {
        public String pkg = "";
        public boolean playing;
        public long changedAt;
    }

    /** Notificación normal (Snapchat, WhatsApp, Instagram…). */
    public static class Noti {
        public String key = "", pkg = "", app = "", title = "", text = "";
        public Bitmap pic;
        public PendingIntent open;
    }

    public static volatile Music music;
    public static volatile Call call;
    public static volatile Timer timer;
    public static volatile Live live, alarm;
    public static volatile boolean locked, unlocking;
    public static volatile long recStart; // 0 = no se está grabando
    public static volatile String lastRecPkg;
    public static volatile String lastRecKind = "rec";
    public static volatile long lastRecDur;
    public static volatile AppAudio appAudio;
    public static volatile String fgPkg = ""; // app que tienes abierta ahora

    static final Handler main = new Handler(Looper.getMainLooper());
    static final Map<String, Bitmap> icons = new HashMap<>();

    static IslandView view() {
        IslandService s = IslandService.instance;
        return s == null ? null : s.view;
    }

    public static void changed() {
        main.post(() -> { IslandView v = view(); if (v != null) v.refresh(); });
    }

    public static void flash(String type, String text, int ms) {
        main.post(() -> { IslandView v = view(); if (v != null) v.flash(type, text, ms); });
    }

    public static void musicStarted() {
        main.post(() -> { IslandView v = view(); if (v != null) v.peek("music", 5000); });
    }

    public static void unhide(String type) {
        main.post(() -> { IslandView v = view(); if (v != null) { v.unhide(type); v.refresh(); } });
    }

    public static void liveStarted(String which) {
        main.post(() -> { IslandView v = view(); if (v != null) v.peek(which, 5000); });
    }

    public static void showNoti(Noti n) {
        main.post(() -> { IslandView v = view(); if (v != null) v.showNoti(n); });
    }

    public static void wallet(boolean ok, String text) {
        main.post(() -> { IslandView v = view(); if (v != null) v.wallet(ok, text); });
    }

    /** Icono real de una app instalada (se guarda para no cargarlo cada vez). */
    public static Bitmap appIcon(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) return null;
        synchronized (icons) {
            if (icons.containsKey(pkg)) return icons.get(pkg);
        }
        Bitmap b = null;
        try {
            Drawable d = c.getPackageManager().getApplicationIcon(pkg);
            b = toBitmap(d, 144);
        } catch (Exception ignored) {
        }
        synchronized (icons) {
            icons.put(pkg, b);
        }
        return b;
    }

    public static Bitmap toBitmap(Drawable d, int max) {
        if (d == null) return null;
        if (d instanceof BitmapDrawable && ((BitmapDrawable) d).getBitmap() != null) return ((BitmapDrawable) d).getBitmap();
        int w = d.getIntrinsicWidth() > 0 ? Math.min(max, d.getIntrinsicWidth()) : max;
        int h = d.getIntrinsicHeight() > 0 ? Math.min(max, d.getIntrinsicHeight()) : max;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        d.setBounds(0, 0, w, h);
        d.draw(c);
        return b;
    }
}
