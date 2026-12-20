package com.dynamical.isla;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Lee las notificaciones y la música de cualquier app. */
public class NotiService extends NotificationListenerService {

    static NotiService instance;

    MediaSessionManager msm;
    ComponentName comp;
    MediaController cur;
    String lastTitle;
    final Map<String, Long> seen = new HashMap<>();

    static final Pattern SCORE = Pattern.compile("\\d+\\s*[-–]\\s*\\d+");
    static final Pattern STATUS = Pattern.compile("(?i)(\\d+(\\+\\d+)?['’]|descanso|medio tiempo|entretiempo|final(izado)?|prórroga|penaltis|en juego|HT|FT)");
    static final Pattern MESSAGING = Pattern.compile("whatsapp|telegram|messag|sms|mms|snapchat|instagram|facebook|discord|signal|gmail|email|mail");
    static final String[] LIVE_APPS = {
            "com.ubercab", "com.ubercab.eats", "com.grability.rappi", "com.didiglobal.passenger", "com.didiglobal.food",
            "sinet.startup.inDriver", "com.cabify.rider", "com.mobilefootie.wc2010", "de.motain.iliga",
            "com.espn.score_center", "com.sofascore.results", "com.livescore", "com.ue.projects.framework.uecoreeditorial",
            "com.google.android.apps.youtube.music.pwa"
    };

    static final String[] MUSIC_APPS = {
            "com.spotify", "com.google.android.apps.youtube.music", "deezer", "soundcloud", "com.amazon.mp3",
            "com.apple.android.music", "com.miui.player", "com.aspiro.tidal", "audiomack", "pandora",
            "com.sec.android.app.music", "com.shazam", "com.musicplayer", "music"
    };

    static boolean isMusicApp(String pkg) {
        String p = pkg.toLowerCase(Locale.ROOT);
        if (p.equals("com.google.android.youtube")) return false;
        for (String m : MUSIC_APPS) if (p.contains(m)) return true;
        return false;
    }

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

    /** Botón "Borrar" de la isla. */
    static void dismiss(String key) {
        NotiService s = instance;
        if (s == null || key == null || "demo".equals(key)) return;
        try { s.cancelNotification(key); } catch (Exception ignored) { }
    }

    // ================================================================== música y audios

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
        if (cur != null && best != null && cur.getSessionToken().equals(best.getSessionToken())) { update(); return; }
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
            if (Hub.music != null && Hub.music.ctl != null) { Hub.music = null; Hub.changed(); }
            lastTitle = null;
            return;
        }
        Hub.Music m = new Hub.Music();
        m.ctl = c;
        m.pkg = c.getPackageName();
        m.whatsapp = m.pkg.contains("whatsapp");
        m.musicApp = isMusicApp(m.pkg);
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
        if (m.title.isEmpty()) m.title = appName(m.pkg);
        m.playing = st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING;
        m.position = Math.max(0, s.getPosition());
        m.updateTime = s.getLastPositionUpdateTime() > 0 ? s.getLastPositionUpdateTime() : SystemClock.elapsedRealtime();
        m.speed = s.getPlaybackSpeed() == 0 ? 1f : s.getPlaybackSpeed();
        Hub.Music prev = Hub.music;
        boolean fresh = m.playing && (!m.title.equals(lastTitle) || prev == null);
        if (!m.playing) m.pausedAt = prev != null && !prev.playing && prev.pausedAt > 0 ? prev.pausedAt : System.currentTimeMillis();
        if (m.playing && prev != null && !prev.playing) Hub.unhide("music"); // vuelve a sonar: vuelve a la isla
        lastTitle = m.title;
        Hub.music = m;
        Hub.changed();
        // solo las apps de música se hacen grandes; YouTube, Instagram, TikTok… se quedan pequeñas
        if (fresh && m.musicApp) Hub.musicStarted();
    }

    // ================================================================== notificaciones

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) { handle(sbn, false); }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        String k = sbn.getKey();
        boolean ch = false;
        if (Hub.call != null && k.equals(Hub.call.key)) { Hub.call = null; ch = true; }
        if (Hub.timer != null && k.equals(Hub.timer.key)) { Hub.timer = null; ch = true; }
        if (Hub.live != null && k.equals(Hub.live.key)) {
            if ("rec".equals(Hub.live.kind) || "screen".equals(Hub.live.kind)) {
                Hub.Live l = Hub.live;
                Hub.lastRecPkg = l.pkg;
                Hub.lastRecKind = l.kind;
                Hub.lastRecDur = l.hasChrono ? System.currentTimeMillis() - l.chrono : 0;
                Hub.flash("recSaved", null, 6000);
            }
            Hub.live = null;
            ch = true;
        }
        if (Hub.alarm != null && k.equals(Hub.alarm.key)) { Hub.alarm = null; ch = true; }
        if (ch) Hub.changed();
    }

    void handle(StatusBarNotification sbn, boolean initial) {
        String pkg = sbn.getPackageName();
        if (pkg.equals(getPackageName())) return;
        Notification n = sbn.getNotification();
        if (n == null) return;
        Bundle ex = n.extras == null ? new Bundle() : n.extras;
        boolean ongoing = (n.flags & Notification.FLAG_ONGOING_EVENT) != 0;
        boolean chrono = ex.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER);
        boolean countDown = ex.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN);
        String title = str(ex.getCharSequence(Notification.EXTRA_TITLE));
        String text = str(ex.getCharSequence(Notification.EXTRA_TEXT));
        String lp = pkg.toLowerCase(Locale.ROOT);
        boolean clock = lp.contains("deskclock") || lp.contains("clock");

        // 1) llamadas
        if (Notification.CATEGORY_CALL.equals(n.category)) { call(sbn, n, ex, chrono); return; }

        // 2) alarma sonando
        if (Notification.CATEGORY_ALARM.equals(n.category) || (clock && n.fullScreenIntent != null && !chrono)) {
            Hub.Live l = live(sbn, n, "alarm", title, text);
            pickActions(l, n, new String[]{"pospon", "snooze", "aplaz", "repet"}, new String[]{"descart", "dismiss", "detener", "stop", "parar", "apagar"});
            Hub.alarm = l;
            Hub.changed();
            return;
        }

        // 3) temporizador (cuenta atrás)
        if (chrono && countDown && n.when > System.currentTimeMillis()) {
            Hub.Timer t = new Hub.Timer();
            t.key = sbn.getKey();
            t.end = n.when;
            t.open = n.contentIntent;
            Hub.Timer prev = Hub.timer;
            t.total = prev != null && prev.key.equals(t.key) && prev.total > 0 ? prev.total : t.end - System.currentTimeMillis();
            Notification.Action[] a = n.actions;
            if (a != null && a.length > 0) t.pause = a[0].actionIntent;
            if (a != null && a.length > 1) t.cancel = a[1].actionIntent;
            boolean fresh = Hub.timer == null || !Hub.timer.key.equals(t.key);
            Hub.timer = t;
            Hub.changed();
            if (fresh && !initial) Hub.liveStarted("timer");
            return;
        }

        // 4) cronómetro u otra cosa del reloj (el reloj de Xiaomi a veces no la marca como "fija")
        if (clock) {
            String sub = str(ex.getCharSequence(Notification.EXTRA_SUB_TEXT));
            String info = str(ex.getCharSequence(Notification.EXTRA_INFO_TEXT));
            String bigT = str(ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
            String all = (title + " " + text + " " + sub + " " + info + " " + bigT).toLowerCase(Locale.ROOT);
            boolean sw = all.contains("cronómetro") || all.contains("cronometro") || all.contains("stopwatch") || all.contains("vuelta") || all.contains("lap");
            String t = Hub.Live.timeIn(title + " " + text + " " + sub + " " + info + " " + bigT);
            if (ongoing || sw || chrono || t != null) {
                Hub.Live l = live(sbn, n, "clock", title, text);
                if (t != null && Hub.Live.timeIn(title) == null && Hub.Live.timeIn(text) == null) l.text = t;
                if (chrono && !countDown) { l.hasChrono = true; l.chrono = n.when; }
                else if (t == null) {
                    // sin números a la vista: contamos nosotros desde que apareció
                    Hub.Live old = Hub.live;
                    l.hasChrono = true;
                    l.chrono = old != null && old.key.equals(l.key) && old.hasChrono ? old.chrono : sbn.getPostTime();
                }
                setLive(l, initial);
                return;
            }
        }

        // 5) Google Maps / Waze
        if (ongoing && (lp.equals("com.google.android.apps.maps") || lp.equals("com.waze")
                || Notification.CATEGORY_NAVIGATION.equals(n.category))) {
            Hub.Live l = live(sbn, n, "nav", title, text);
            l.sub = str(ex.getCharSequence(Notification.EXTRA_SUB_TEXT));
            l.big = bitmap(n.getLargeIcon());
            setLive(l, initial);
            return;
        }

        // 6a) grabación de pantalla
        if (ongoing && lp.contains("screenrecorder")) {
            Hub.Live l = live(sbn, n, "screen", title, text);
            Hub.Live old = Hub.live;
            if (chrono) { l.hasChrono = true; l.chrono = n.when; }
            else { l.hasChrono = true; l.chrono = old != null && old.key.equals(l.key) ? old.chrono : sbn.getPostTime(); }
            setLive(l, initial);
            return;
        }

        // 6b) grabadora de voz
        if (ongoing && (lp.contains("soundrecorder") || lp.contains("recorder"))) {
            Hub.Live l = live(sbn, n, "rec", title, text);
            if (chrono) { l.hasChrono = true; l.chrono = n.when; }
            setLive(l, initial);
            return;
        }

        // 7) cosas en vivo: Uber, Rappi, partidos, descargas con progreso…
        int max = ex.getInt(Notification.EXTRA_PROGRESS_MAX, 0);
        boolean indet = ex.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE);
        boolean liveApp = false;
        for (String a : LIVE_APPS) if (lp.equals(a)) liveApp = true;
        if (ongoing && !Notification.CATEGORY_TRANSPORT.equals(n.category) && !ex.containsKey(Notification.EXTRA_MEDIA_SESSION)
                && (liveApp || Notification.CATEGORY_PROGRESS.equals(n.category) || SCORE.matcher(title).find() || (max > 0 && !indet))) {
            Hub.Live l = live(sbn, n, "lv", title, text);
            l.sub = str(ex.getCharSequence(Notification.EXTRA_SUB_TEXT));
            if (max > 0 && !indet) { l.max = max; l.prog = ex.getInt(Notification.EXTRA_PROGRESS, 0); }
            setLive(l, initial);
            return;
        }

        // 8) Google Wallet
        if (lp.contains("walletnfcrel") || lp.contains("wallet")) {
            if (initial || ongoing) return;
            String all = (title + " " + text).toLowerCase(Locale.ROOT);
            boolean fail = all.contains("rechaz") || all.contains("declin") || all.contains("no se pud") || all.contains("error") || all.contains("fall");
            Hub.wallet(!fail, title.isEmpty() ? text : title + (text.isEmpty() ? "" : " · " + text));
            return;
        }

        // 9) resultado de un partido en una notificación normal (Marca, FotMob, ESPN…)
        if (!initial && !ongoing && !MESSAGING.matcher(lp).find() && (SCORE.matcher(title).find() || SCORE.matcher(text).find())) {
            Hub.Live l = live(sbn, n, "lv", SCORE.matcher(title).find() ? title : text, SCORE.matcher(title).find() ? text : title);
            l.key = "score:" + pkg;
            java.util.regex.Matcher st = STATUS.matcher(title + " " + text);
            l.sub = st.find() ? st.group() : "";
            l.expire = System.currentTimeMillis() + 3 * 3600_000L;
            setLive(l, true);
            Hub.liveStarted("live"); // cada gol o cambio se enseña en grande
            return;
        }

        // 10) notificación normal (Snapchat, Instagram, WhatsApp…)
        if (initial || ongoing) return;
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        if (Notification.CATEGORY_TRANSPORT.equals(n.category) || ex.containsKey(Notification.EXTRA_MEDIA_SESSION)) return;
        if (lp.equals("android") || lp.equals("com.android.systemui") || lp.startsWith("com.miui.securit")) return;
        if (title.isEmpty() && text.isEmpty()) return;
        try {
            Ranking r = new Ranking();
            if (getCurrentRanking().getRanking(sbn.getKey(), r) && r.getImportance() < NotificationManager.IMPORTANCE_DEFAULT) return;
        } catch (Exception ignored) {
        }
        // las apps actualizan la misma notificación muchas veces: solo una cada 3 s
        Long last = seen.get(sbn.getKey());
        long now = System.currentTimeMillis();
        seen.put(sbn.getKey(), now);
        if (last != null && now - last < 3000) return;

        Hub.Noti no = new Hub.Noti();
        no.key = sbn.getKey();
        no.pkg = pkg;
        no.app = appName(pkg);
        CharSequence conv = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
        no.title = conv != null ? conv + ": " + title : title;
        CharSequence bigText = ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
        no.text = bigText != null ? bigText.toString() : lastMessage(ex, text);
        no.pic = bitmap(n.getLargeIcon());
        no.open = n.contentIntent;
        Hub.showNoti(no);
    }

    void call(StatusBarNotification sbn, Notification n, Bundle ex, boolean chrono) {
        Hub.Call c = new Hub.Call();
        c.key = sbn.getKey();
        c.pkg = sbn.getPackageName();
        c.app = c.pkg.contains("whatsapp") ? "WhatsApp" : "Teléfono";
        c.who = str(ex.getCharSequence(Notification.EXTRA_TITLE));
        if (c.who.isEmpty()) c.who = appName(c.pkg);
        c.avatar = bitmap(n.getLargeIcon());
        c.open = n.contentIntent;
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
        if (!c.ringing && c.decline == null && acts != null && acts.length > 0) c.decline = acts[acts.length - 1].actionIntent;
        Hub.Call old = Hub.call;
        if (chrono && n.when > 0) c.start = n.when;
        else if (old != null && old.key.equals(c.key) && !old.ringing) c.start = old.start;
        else c.start = System.currentTimeMillis();
        Hub.call = c;
        Hub.changed();
        if (old != null && old.key.equals(c.key) && old.ringing && !c.ringing) Hub.liveStarted("call");
    }

    Hub.Live live(StatusBarNotification sbn, Notification n, String kind, String title, String text) {
        Hub.Live l = new Hub.Live();
        l.key = sbn.getKey();
        l.pkg = sbn.getPackageName();
        l.kind = kind;
        l.title = title;
        l.text = text;
        l.open = n.contentIntent;
        Notification.Action[] a = n.actions;
        if (a != null && a.length > 0) { l.a1 = a[0].actionIntent; l.a1t = str(a[0].title); }
        if (a != null && a.length > 1) { l.a2 = a[1].actionIntent; l.a2t = str(a[1].title); }
        return l;
    }

    void pickActions(Hub.Live l, Notification n, String[] first, String[] second) {
        if (n.actions == null) return;
        for (Notification.Action a : n.actions) {
            String t = str(a.title).toLowerCase(Locale.ROOT);
            if (has(t, first)) { l.a1 = a.actionIntent; l.a1t = str(a.title); }
            else if (has(t, second)) { l.a2 = a.actionIntent; l.a2t = str(a.title); }
        }
    }

    void setLive(Hub.Live l, boolean initial) {
        boolean fresh = Hub.live == null || !Hub.live.key.equals(l.key);
        Hub.live = l;
        Hub.changed();
        if (fresh && !initial) Hub.liveStarted("rec".equals(l.kind) ? "rec" : "live");
    }

    String lastMessage(Bundle ex, String fallback) {
        try {
            Parcelable[] msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (msgs != null && msgs.length > 0 && msgs[msgs.length - 1] instanceof Bundle) {
                CharSequence t = ((Bundle) msgs[msgs.length - 1]).getCharSequence("text");
                if (t != null) return t.toString();
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    // ================================================================== utilidades

    static boolean has(String t, String... words) {
        for (String w : words) if (t.contains(w)) return true;
        return false;
    }

    static String str(CharSequence s) { return s == null ? "" : s.toString(); }

    String appName(String pkg) {
        try {
            return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg;
        }
    }

    Bitmap bitmap(Icon icon) {
        if (icon == null) return null;
        try { return Hub.toBitmap(icon.loadDrawable(this), 256); } catch (Exception e) { return null; }
    }
}
