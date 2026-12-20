package com.dynamical.isla;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.List;
import java.util.Locale;

/** Lee las notificaciones: música (de cualquier app), llamadas (WhatsApp y teléfono) y temporizadores. */
public class NotiService extends NotificationListenerService {

    static NotiService instance;

    MediaSessionManager msm;
    ComponentName comp;
    MediaController cur;
    String lastTitle;
    boolean lastPlaying;

    final MediaSessionManager.OnActiveSessionsChangedListener sessions = this::pick;

    final MediaController.Callback cb = new MediaController.Callback() {
        @Override public void onPlaybackStateChanged(PlaybackState state) { update(); }
        @Override public void onMetadataChanged(MediaMetadata metadata) { update(); }
        @Override public void onSessionDestroyed() { pick(null); }
    };

    @Override
    public void onListenerConnected() {
        instance = this;
        comp = new ComponentName(this, NotiService.class);
        msm = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
        try {
            msm.addOnActiveSessionsChangedListener(sessions, comp);
            pick(msm.getActiveSessions(comp));
        } catch (Exception ignored) {
        }
        try {
            StatusBarNotification[] all = getActiveNotifications();
            if (all != null) for (StatusBarNotification s : all) handle(s, true);
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onListenerDisconnected() {
        try { msm.removeOnActiveSessionsChangedListener(sessions); } catch (Exception ignored) { }
        if (cur != null) cur.unregisterCallback(cb);
        cur = null;
        if (instance == this) instance = null;
    }

    // ------------------------------------------------------------------ música

    void pick(List<MediaController> list) {
        try {
            if (list == null) list = msm.getActiveSessions(comp);
        } catch (Exception e) {
            return;
        }
        MediaController best = null;
        for (MediaController m : list) {
            PlaybackState s = m.getPlaybackState();
            if (s != null && s.getState() == PlaybackState.STATE_PLAYING) { best = m; break; }
        }
        if (best == null && !list.isEmpty()) best = list.get(0);
        if (cur != null && best != null && cur.getSessionToken().equals(best.getSessionToken())) {
            update();
            return;
        }
        if (cur != null) cur.unregisterCallback(cb);
        cur = best;
        if (cur != null) cur.registerCallback(cb, Hub.main);
        update();
    }

    void update() {
        MediaController c = cur;
        PlaybackState s = c == null ? null : c.getPlaybackState();
        int st = s == null ? PlaybackState.STATE_NONE : s.getState();
        if (c == null || st == PlaybackState.STATE_NONE || st == PlaybackState.STATE_STOPPED || st == PlaybackState.STATE_ERROR) {
            if (Hub.music != null && Hub.music.ctl != null) {
                Hub.music = null;
                Hub.changed();
            }
            lastTitle = null;
            lastPlaying = false;
            return;
        }
        Hub.Music m = new Hub.Music();
        m.ctl = c;
        MediaMetadata md = c.getMetadata();
        if (md != null) {
            m.title = str(md.getString(MediaMetadata.METADATA_KEY_TITLE));
            m.artist = str(md.getString(MediaMetadata.METADATA_KEY_ARTIST));
            if (m.artist.isEmpty()) m.artist = str(md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST));
            m.duration = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
            m.art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (m.art == null) m.art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (m.art == null) m.art = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        }
        if (m.title.isEmpty()) m.title = appName(c.getPackageName());
        m.playing = st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING;
        m.position = Math.max(0, s.getPosition());
        m.updateTime = s.getLastPositionUpdateTime() > 0 ? s.getLastPositionUpdateTime() : SystemClock.elapsedRealtime();
        m.speed = s.getPlaybackSpeed() == 0 ? 1f : s.getPlaybackSpeed();
        boolean fresh = m.playing && (!m.title.equals(lastTitle) || Hub.music == null);
        lastTitle = m.title;
        lastPlaying = m.playing;
        Hub.music = m;
        Hub.changed();
        if (fresh) Hub.musicStarted();
    }

    // ------------------------------------------------------------------ llamadas y temporizadores

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        handle(sbn, false);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        String k = sbn.getKey();
        boolean ch = false;
        if (Hub.call != null && k.equals(Hub.call.key)) { Hub.call = null; ch = true; }
        if (Hub.timer != null && k.equals(Hub.timer.key)) { Hub.timer = null; ch = true; }
        if (ch) Hub.changed();
    }

    void handle(StatusBarNotification sbn, boolean initial) {
        Notification n = sbn.getNotification();
        if (n == null) return;
        Bundle ex = n.extras;
        if (ex == null) ex = new Bundle();
        boolean chrono = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER);

        if (Notification.CATEGORY_CALL.equals(n.category)) {
            Hub.Call c = new Hub.Call();
            c.key = sbn.getKey();
            c.pkg = sbn.getPackageName();
            c.app = c.pkg.contains("whatsapp") ? "WhatsApp" : "Teléfono";
            c.who = str(ex.getCharSequence(Notification.EXTRA_TITLE));
            if (c.who.isEmpty()) c.who = appName(c.pkg);
            c.avatar = bitmap(n.getLargeIcon());

            Notification.Action[] acts = n.actions;
            if (acts != null) {
                for (Notification.Action a : acts) {
                    String t = str(a.title).toLowerCase(Locale.ROOT);
                    if (has(t, "respond", "contest", "answer", "acept", "coger", "atender")) c.answer = a.actionIntent;
                    else if (has(t, "rechaz", "declin", "colgar", "hang", "finaliz", "cortar", "end", "ignor")) c.decline = a.actionIntent;
                }
            }
            boolean ongoing = chrono || (c.answer == null && (n.flags & Notification.FLAG_ONGOING_EVENT) != 0 && n.fullScreenIntent == null);
            c.ringing = !ongoing && (n.fullScreenIntent != null || c.answer != null || (acts != null && acts.length >= 2));
            if (c.ringing && c.answer == null && acts != null && acts.length >= 2) {
                c.decline = acts[0].actionIntent;
                c.answer = acts[acts.length - 1].actionIntent;
            }
            if (!c.ringing && c.decline == null && acts != null && acts.length > 0) {
                c.decline = acts[acts.length - 1].actionIntent;
            }
            Hub.Call old = Hub.call;
            if (chrono && n.when > 0) c.start = n.when;
            else if (old != null && old.key.equals(c.key) && !old.ringing) c.start = old.start;
            else c.start = System.currentTimeMillis();
            Hub.call = c;
            Hub.changed();
            return;
        }

        if (chrono && ex.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN) && n.when > System.currentTimeMillis()) {
            Hub.Timer t = new Hub.Timer();
            t.key = sbn.getKey();
            t.end = n.when;
            Notification.Action[] acts = n.actions;
            if (acts != null && acts.length > 0) t.pause = acts[0].actionIntent;
            if (acts != null && acts.length > 1) t.cancel = acts[1].actionIntent;
            Hub.timer = t;
            Hub.changed();
        }
    }

    // ------------------------------------------------------------------ utilidades

    static boolean has(String t, String... words) {
        for (String w : words) if (t.contains(w)) return true;
        return false;
    }

    static String str(CharSequence s) {
        return s == null ? "" : s.toString();
    }

    String appName(String pkg) {
        try {
            return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    Bitmap bitmap(Icon icon) {
        if (icon == null) return null;
        try {
            Drawable d = icon.loadDrawable(this);
            if (d == null) return null;
            if (d instanceof BitmapDrawable) return ((BitmapDrawable) d).getBitmap();
            int w = Math.max(1, Math.min(256, d.getIntrinsicWidth())), h = Math.max(1, Math.min(256, d.getIntrinsicHeight()));
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            d.setBounds(0, 0, w, h);
            d.draw(c);
            return b;
        } catch (Exception e) {
            return null;
        }
    }
}
