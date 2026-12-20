package com.dynamical.isla;

import android.app.PendingIntent;
import android.graphics.Bitmap;
import android.media.session.MediaController;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** Lo que está pasando ahora mismo en el móvil (música, llamada, temporizador, bloqueo). */
public class Hub {

    public static class Music {
        public String title = "", artist = "";
        public Bitmap art;
        public boolean playing;
        public long duration, position, updateTime; // updateTime en SystemClock.elapsedRealtime()
        public float speed = 1f;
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
        public long start; // System.currentTimeMillis()
        public PendingIntent answer, decline;
    }

    public static class Timer {
        public long end;        // System.currentTimeMillis() en que acaba
        public long left;       // ms que quedan si está en pausa
        public boolean running = true;
        public String key = "";
        public PendingIntent pause, cancel;

        public long remaining() {
            return running ? Math.max(0, end - System.currentTimeMillis()) : left;
        }
    }

    public static volatile Music music;
    public static volatile Call call;
    public static volatile Timer timer;
    public static volatile boolean locked, unlocking;

    static final Handler main = new Handler(Looper.getMainLooper());

    /** Avisa a la isla de que algo cambió. */
    public static void changed() {
        main.post(() -> {
            IslandService s = IslandService.instance;
            if (s != null) s.refresh();
        });
    }

    public static void flash(String type, String text, int ms) {
        main.post(() -> {
            IslandService s = IslandService.instance;
            if (s != null && s.view != null) s.view.flash(type, text, ms);
        });
    }

    public static void musicStarted() {
        main.post(() -> {
            IslandService s = IslandService.instance;
            if (s != null && s.view != null) s.view.autoExpandMusic();
        });
    }
}
