package com.dynamical.isla;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;

import org.json.JSONObject;

/** Ajustes que guarda la pantalla de la app (en JSON) y que lee la isla. */
public class Prefs {
    public boolean active = false;
    public float w = 112, h = 32, cx = -1, top = 4, bw = 0;
    public int bc = Color.BLACK, bar = 0xFF30D158;
    public String callMode = "isla";
    public boolean fMusic = true, fCalls = true, fBt = true, fCharge = true,
            fSound = true, fDnd = true, fLock = true, fTimer = true,
            fNoti = true, fTorch = true, fRec = true, fLive = true, fAlarm = true, fFace = true,
            fBatLow = true, fWallet = true, hideLand = false;

    static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("dyn", Context.MODE_PRIVATE);
    }

    public static String raw(Context c) {
        return sp(c).getString("settings", "{}");
    }

    public static void saveRaw(Context c, String json) {
        sp(c).edit().putString("settings", json).apply();
    }

    public static Prefs load(Context c) {
        Prefs p = new Prefs();
        try {
            JSONObject o = new JSONObject(raw(c));
            p.active = o.optBoolean("active", false);
            p.w = (float) o.optDouble("w", 112);
            p.h = (float) o.optDouble("h", 32);
            p.cx = (float) o.optDouble("cx", -1);
            p.top = (float) o.optDouble("top", 4);
            p.bw = (float) o.optDouble("bw", 0);
            p.bc = color(o.optString("bc", "#000000"), Color.BLACK);
            p.bar = color(o.optString("bar", "#30d158"), 0xFF30D158);
            p.callMode = o.optString("callMode", "isla");
            JSONObject f = o.optJSONObject("feat");
            if (f != null) {
                p.fMusic = f.optBoolean("musica", true);
                p.fCalls = f.optBoolean("llamadas", true);
                p.fBt = f.optBoolean("bluetooth", true);
                p.fCharge = f.optBoolean("carga", true);
                p.fSound = f.optBoolean("sonido", true);
                p.fDnd = f.optBoolean("noche", true);
                p.fLock = f.optBoolean("bloqueo", true);
                p.fTimer = f.optBoolean("temporizador", true);
                p.fNoti = f.optBoolean("notis", true);
                p.fTorch = f.optBoolean("linterna", true);
                p.fRec = f.optBoolean("grabar", true);
                p.fLive = f.optBoolean("envivo", true);
                p.fAlarm = f.optBoolean("alarma", true);
                p.fFace = f.optBoolean("cara2", true);
                p.fBatLow = f.optBoolean("bateria", true);
                p.fWallet = f.optBoolean("wallet", true);
                p.hideLand = f.optBoolean("horizontal2", false);
            }
        } catch (Exception ignored) {
        }
        return p;
    }

    /** Guarda la posición cuando arrastras la isla con el dedo. */
    public static void savePos(Context c, float cx, float top) {
        try {
            JSONObject o = new JSONObject(raw(c));
            o.put("cx", Math.round(cx));
            o.put("top", Math.round(top));
            saveRaw(c, o.toString());
        } catch (Exception ignored) {
        }
    }

    static int color(String s, int def) {
        try {
            return Color.parseColor(s);
        } catch (Exception e) {
            return def;
        }
    }

    static boolean flag(Context c, String k) {
        return sp(c).getBoolean(k, false);
    }

    static void setFlag(Context c, String k) {
        sp(c).edit().putBoolean(k, true).apply();
    }
}
