package com.dynamical.isla;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Iconos dibujados a mano en una cuadrícula de 24x24. */
public final class Icons {
    private Icons() {}

    static final Paint F = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final Paint S = new Paint(Paint.ANTI_ALIAS_FLAG);

    static {
        F.setStyle(Paint.Style.FILL);
        S.setStyle(Paint.Style.STROKE);
        S.setStrokeCap(Paint.Cap.ROUND);
        S.setStrokeJoin(Paint.Join.ROUND);
    }

    static final Path BELL = parse("M12 2C8.7 2 6 4.7 6 8V11.6L4.3 15C4 15.7 4.5 16.5 5.2 16.5H18.8C19.5 16.5 20 15.7 19.7 15L18 11.6V8C18 4.7 15.3 2 12 2Z");
    static final Path PHONE = parse("M6.6 10.8c1.4 2.8 3.8 5.1 6.6 6.6l2.2-2.2c.3-.3.7-.4 1-.2 1.1.4 2.3.6 3.6.6.6 0 1 .4 1 1V20c0 .6-.4 1-1 1-9.4 0-17-7.6-17-17 0-.6.4-1 1-1h3.5c.6 0 1 .4 1 1 0 1.3.2 2.5.6 3.6.1.3 0 .7-.2 1L6.6 10.8z");
    static final Path HANG = parse("M12 9c-1.6 0-3.15.25-4.6.72v3.1c0 .39-.23.74-.56.9-.98.49-1.87 1.12-2.66 1.85-.18.18-.43.28-.7.28-.28 0-.53-.11-.71-.29L.29 13.08c-.18-.17-.29-.42-.29-.7 0-.28.11-.53.29-.71C3.34 8.78 7.46 7 12 7s8.66 1.78 11.71 4.67c.18.18.29.43.29.71 0 .28-.11.53-.29.71l-2.48 2.48c-.18.18-.43.29-.71.29-.27 0-.52-.11-.7-.28-.79-.74-1.69-1.36-2.67-1.85-.33-.16-.56-.5-.56-.9v-3.1C15.15 9.25 13.6 9 12 9z");
    static final Path BOLT = parse("M13 2L4 14H11L10 22L19 10H12Z");
    static final Path BT = parse("M7.5 8.5L16.5 15.5L12 19.5V4.5L16.5 8.5L7.5 15.5");
    static final Path PLAY = parse("M7 4.5v15c0 .8.9 1.3 1.5.86l12.4-7.5c.6-.4.6-1.3 0-1.72L8.5 3.64C7.9 3.2 7 3.7 7 4.5z");
    static final Path PREV = parse("M11 6.5v11L3 12zM20 6.5v11L12 12z");
    static final Path NEXT = parse("M13 6.5v11l8-5.5zM4 6.5v11l8-5.5z");
    static final Path MOON;

    static {
        Path a = new Path();
        a.addCircle(12, 12, 9, Path.Direction.CW);
        Path b = new Path();
        b.addCircle(17, 7.5f, 7.5f, Path.Direction.CW);
        a.op(b, Path.Op.DIFFERENCE);
        MOON = a;
    }

    /** Empieza a dibujar en la cuadrícula 24x24 centrada en (cx,cy) con tamaño size. */
    static void begin(Canvas c, float cx, float cy, float size) {
        c.save();
        c.translate(cx - size / 2f, cy - size / 2f);
        c.scale(size / 24f, size / 24f);
    }

    static void fill(Canvas c, Path p, int color) {
        F.setColor(color);
        c.drawPath(p, F);
    }

    static void stroke(Canvas c, Path p, int color, float w) {
        S.setColor(color);
        S.setStrokeWidth(w);
        c.drawPath(p, S);
    }

    public static void bell(Canvas c, float cx, float cy, float s, int color, float rot) {
        begin(c, cx, cy, s);
        c.rotate(rot, 12, 3);
        fill(c, BELL, color);
        F.setColor(color);
        c.drawArc(new RectF(9.5f, 15.5f, 14.5f, 20.5f), 0, 180, true, F);
        c.restore();
    }

    public static void bellOff(Canvas c, float cx, float cy, float s, float rot) {
        int red = 0xFFFF453A;
        begin(c, cx, cy, s);
        c.rotate(rot, 12, 3);
        fill(c, BELL, red);
        F.setColor(red);
        c.drawArc(new RectF(9.5f, 15.5f, 14.5f, 20.5f), 0, 180, true, F);
        S.setStrokeWidth(5);
        S.setColor(0xFF000000);
        c.drawLine(3, 3, 21, 21, S);
        S.setStrokeWidth(2.4f);
        S.setColor(red);
        c.drawLine(3, 3, 21, 21, S);
        c.restore();
    }

    public static void moon(Canvas c, float cx, float cy, float s) {
        begin(c, cx, cy, s);
        fill(c, MOON, 0xFFBF5AF2);
        c.restore();
    }

    public static void sun(Canvas c, float cx, float cy, float s, float spin) {
        int y = 0xFFFFD60A;
        begin(c, cx, cy, s);
        F.setColor(y);
        c.drawCircle(12, 12, 4.5f, F);
        S.setColor(y);
        S.setStrokeWidth(2.4f);
        c.rotate(spin, 12, 12);
        for (int i = 0; i < 8; i++) {
            c.drawLine(12, 1.8f, 12, 4.3f, S);
            c.rotate(45, 12, 12);
        }
        c.restore();
    }

    public static void bluetooth(Canvas c, float cx, float cy, float s, boolean on) {
        begin(c, cx, cy, s);
        F.setColor(on ? 0xFF0A84FF : 0xFF48484A);
        c.drawCircle(12, 12, 12, F);
        stroke(c, BT, on ? 0xFFFFFFFF : 0xFF8E8E93, 1.9f);
        c.restore();
    }

    public static void bolt(Canvas c, float cx, float cy, float s, int color) {
        begin(c, cx, cy, s);
        fill(c, BOLT, color);
        c.restore();
    }

    /** Batería horizontal; h = alto del icono. */
    public static void battery(Canvas c, float left, float cy, float h, int pct, int color) {
        float w = h * 1.9f, k = h / 16f;
        RectF body = new RectF(left, cy - 7 * k, left + 25 * k, cy + 7 * k);
        S.setColor(0xFF5A5A5E);
        S.setStrokeWidth(1.6f * k);
        c.drawRoundRect(body, 4 * k, 4 * k, S);
        F.setColor(color);
        c.drawRoundRect(new RectF(left + 2 * k, cy - 5 * k, left + 2 * k + 21 * k * pct / 100f, cy + 5 * k), 2.2f * k, 2.2f * k, F);
        F.setColor(0xFF5A5A5E);
        c.drawRoundRect(new RectF(left + 26.3f * k, cy - 2.5f * k, left + 28.3f * k, cy + 2.5f * k), k, k, F);
        Path b = new Path();
        float bx = left + 9.5f * k, by = cy - 5.5f * k;
        b.moveTo(bx + 5 * k, by);
        b.lineTo(bx + 1.8f * k, by + 5 * k);
        b.lineTo(bx + 4.4f * k, by + 5 * k);
        b.lineTo(bx + 3.4f * k, by + 9 * k);
        b.lineTo(bx + 6.8f * k, by + 3.8f * k);
        b.lineTo(bx + 4.1f * k, by + 3.8f * k);
        b.close();
        F.setColor(0xFFFFFFFF);
        c.drawPath(b, F);
    }

    public static float batteryWidth(float h) {
        return h * 28.5f / 16f;
    }

    public static void lock(Canvas c, float cx, float cy, float s, float open) {
        begin(c, cx, cy, s);
        F.setColor(0xFFFFFFFF);
        c.drawRoundRect(new RectF(4.5f, 10.5f, 19.5f, 21.5f), 3, 3, F);
        S.setColor(0xFFFFFFFF);
        S.setStrokeWidth(2.4f);
        c.save();
        c.translate(4.5f * open, -2f * open);
        c.rotate(18 * open, 16, 9);
        Path sh = new Path();
        sh.moveTo(8, 10.5f);
        sh.lineTo(8, 7.5f);
        sh.arcTo(new RectF(8, 3.5f, 16, 11.5f), 180, 180);
        sh.lineTo(16, 10.5f - 2.5f * open);
        c.drawPath(sh, S);
        c.restore();
        c.restore();
    }

    public static void phone(Canvas c, float cx, float cy, float s, int color) {
        begin(c, cx, cy, s);
        fill(c, PHONE, color);
        c.restore();
    }

    public static void hang(Canvas c, float cx, float cy, float s) {
        begin(c, cx, cy, s);
        fill(c, HANG, 0xFFFFFFFF);
        c.restore();
    }

    public static void note(Canvas c, float cx, float cy, float s, int color) {
        begin(c, cx, cy, s);
        S.setColor(color);
        S.setStrokeWidth(2);
        Path p = new Path();
        p.moveTo(9, 17.5f);
        p.lineTo(9, 6.2f);
        p.lineTo(19, 4);
        p.lineTo(19, 15.3f);
        c.drawPath(p, S);
        F.setColor(color);
        c.drawCircle(6.6f, 17.6f, 2.6f, F);
        c.drawCircle(16.6f, 15.4f, 2.6f, F);
        c.restore();
    }

    public static void timer(Canvas c, float cx, float cy, float s, int color) {
        begin(c, cx, cy, s);
        S.setColor(color);
        S.setStrokeWidth(2.4f);
        c.drawCircle(12, 13, 8, S);
        c.drawLine(12, 13, 12, 9, S);
        c.drawLine(9.5f, 2.5f, 14.5f, 2.5f, S);
        c.restore();
    }

    public static void play(Canvas c, float cx, float cy, float s, int color) {
        begin(c, cx, cy, s);
        fill(c, PLAY, color);
        c.restore();
    }

    public static void pause(Canvas c, float cx, float cy, float s, int color) {
        begin(c, cx, cy, s);
        F.setColor(color);
        c.drawRoundRect(new RectF(5.5f, 4, 10, 20), 1.5f, 1.5f, F);
        c.drawRoundRect(new RectF(14, 4, 18.5f, 20), 1.5f, 1.5f, F);
        c.restore();
    }

    public static void prev(Canvas c, float cx, float cy, float s) {
        begin(c, cx, cy, s);
        fill(c, PREV, 0xFFFFFFFF);
        c.restore();
    }

    public static void next(Canvas c, float cx, float cy, float s) {
        begin(c, cx, cy, s);
        fill(c, NEXT, 0xFFFFFFFF);
        c.restore();
    }

    public static void x(Canvas c, float cx, float cy, float s) {
        begin(c, cx, cy, s);
        S.setColor(0xFFFFFFFF);
        S.setStrokeWidth(3);
        c.drawLine(6, 6, 18, 18, S);
        c.drawLine(18, 6, 6, 18, S);
        c.restore();
    }


    public static void buds(Canvas c, float cx, float cy, float s, int color) {
        begin(c, cx, cy, s);
        F.setColor(color);
        // auricular izquierdo y derecho: cabeza redonda + palito
        c.drawCircle(7, 7.5f, 3.6f, F);
        c.drawRoundRect(new RectF(6.6f, 8, 9.4f, 20), 1.4f, 1.4f, F);
        c.drawCircle(17, 7.5f, 3.6f, F);
        c.drawRoundRect(new RectF(14.6f, 8, 17.4f, 20), 1.4f, 1.4f, F);
        c.restore();
    }

    public static void torch(Canvas c, float cx, float cy, float s, int color) {
        begin(c, cx, cy, s);
        F.setColor(color);
        Path head = new Path();
        head.moveTo(6.5f, 3);
        head.lineTo(17.5f, 3);
        head.lineTo(17.5f, 6);
        head.lineTo(15, 10);
        head.lineTo(9, 10);
        head.lineTo(6.5f, 6);
        head.close();
        c.drawPath(head, F);
        c.drawRoundRect(new RectF(9, 10.8f, 15, 22), 1.6f, 1.6f, F);
        F.setColor(0xFF000000);
        c.drawCircle(12, 14.5f, 1.2f, F);
        c.restore();
    }

    public static void mic(Canvas c, float cx, float cy, float s, int color) {
        begin(c, cx, cy, s);
        F.setColor(color);
        c.drawRoundRect(new RectF(9, 2.5f, 15, 14.5f), 3, 3, F);
        S.setColor(color);
        S.setStrokeWidth(2);
        c.drawArc(new RectF(5.5f, 5, 18.5f, 18), 0, 180, false, S);
        c.drawLine(12, 18, 12, 21.5f, S);
        c.restore();
    }

    /** Carita de desbloqueo facial (esquinas + ojos + boca). */
    public static void face(Canvas c, float cx, float cy, float s, int color) {
        begin(c, cx, cy, s);
        S.setColor(color);
        S.setStrokeWidth(1.6f);
        Path p = new Path();
        p.moveTo(2, 7); p.lineTo(2, 4); p.quadTo(2, 2, 4, 2); p.lineTo(7, 2);
        p.moveTo(17, 2); p.lineTo(20, 2); p.quadTo(22, 2, 22, 4); p.lineTo(22, 7);
        p.moveTo(22, 17); p.lineTo(22, 20); p.quadTo(22, 22, 20, 22); p.lineTo(17, 22);
        p.moveTo(7, 22); p.lineTo(4, 22); p.quadTo(2, 22, 2, 20); p.lineTo(2, 17);
        c.drawPath(p, S);
        c.drawLine(8.5f, 8.5f, 8.5f, 10.5f, S);
        c.drawLine(15.5f, 8.5f, 15.5f, 10.5f, S);
        Path n = new Path();
        n.moveTo(12, 8.5f); n.lineTo(12, 13); n.lineTo(11, 13);
        c.drawPath(n, S);
        c.drawArc(new RectF(8.5f, 12.5f, 15.5f, 17.5f), 20, 140, false, S);
        c.restore();
    }

    /** Tic dibujado poco a poco (t de 0 a 1). */
    public static void check(Canvas c, float cx, float cy, float s, int color, float t) {
        begin(c, cx, cy, s);
        S.setColor(color);
        S.setStrokeWidth(2.6f);
        Path p = new Path();
        p.moveTo(6, 12.5f);
        if (t < 0.4f) {
            float k = t / 0.4f;
            p.lineTo(6 + 4 * k, 12.5f + 4 * k);
        } else {
            float k = Math.min(1, (t - 0.4f) / 0.6f);
            p.lineTo(10, 16.5f);
            p.lineTo(10 + 8.5f * k, 16.5f - 9.5f * k);
        }
        c.drawPath(p, S);
        c.restore();
    }

    public static void cross(Canvas c, float cx, float cy, float s, int color) {
        begin(c, cx, cy, s);
        S.setColor(color);
        S.setStrokeWidth(2.6f);
        c.drawLine(7, 7, 17, 17, S);
        c.drawLine(17, 7, 7, 17, S);
        c.restore();
    }

    public static void stopwatch(Canvas c, float cx, float cy, float s, int color, float angle) {
        begin(c, cx, cy, s);
        S.setColor(color);
        S.setStrokeWidth(2.2f);
        c.drawCircle(12, 13.5f, 8, S);
        c.drawLine(10, 2.5f, 14, 2.5f, S);
        c.drawLine(12, 2.5f, 12, 5.5f, S);
        c.save();
        c.rotate(angle, 12, 13.5f);
        c.drawLine(12, 13.5f, 12, 8.5f, S);
        c.restore();
        c.restore();
    }

    /** Flecha de giro por si Maps no manda su dibujo. */
    public static void arrow(Canvas c, float cx, float cy, float s, int color) {
        begin(c, cx, cy, s);
        S.setColor(color);
        S.setStrokeWidth(2.6f);
        Path p = new Path();
        p.moveTo(8, 21);
        p.lineTo(8, 12);
        p.quadTo(8, 8, 12, 8);
        p.lineTo(19, 8);
        c.drawPath(p, S);
        Path h = new Path();
        h.moveTo(15, 4);
        h.lineTo(19.5f, 8);
        h.lineTo(15, 12);
        c.drawPath(h, S);
        c.restore();
    }

    public static void speaker(Canvas c, float cx, float cy, float s, int color) {
        begin(c, cx, cy, s);
        F.setColor(color);
        Path p = new Path();
        p.moveTo(3, 9); p.lineTo(7, 9); p.lineTo(12, 4.5f); p.lineTo(12, 19.5f); p.lineTo(7, 15); p.lineTo(3, 15); p.close();
        c.drawPath(p, F);
        S.setColor(color);
        S.setStrokeWidth(2);
        c.drawArc(new RectF(10, 8, 18, 16), -55, 110, false, S);
        c.drawArc(new RectF(9, 4.5f, 22, 19.5f), -55, 110, false, S);
        c.restore();
    }

    /** Elegir por dónde suena (altavoz, auriculares…). */
    public static void output(Canvas c, float cx, float cy, float s, int color) {
        begin(c, cx, cy, s);
        S.setColor(color);
        S.setStrokeWidth(1.8f);
        c.drawArc(new RectF(4, 3, 20, 19), 140, 260, false, S);
        c.drawArc(new RectF(8, 7, 16, 15), 140, 260, false, S);
        F.setColor(color);
        Path t = new Path();
        t.moveTo(12, 14); t.lineTo(17, 21.5f); t.lineTo(7, 21.5f); t.close();
        c.drawPath(t, F);
        c.restore();
    }

    /** Botón de parar: aro blanco con cuadrado rojo. */
    public static void stopBtn(Canvas c, float cx, float cy, float s) {
        begin(c, cx, cy, s);
        S.setColor(0xFFFFFFFF);
        S.setStrokeWidth(2);
        c.drawCircle(12, 12, 10.5f, S);
        F.setColor(0xFFFF3B30);
        c.drawRoundRect(new RectF(7.5f, 7.5f, 16.5f, 16.5f), 2, 2, F);
        c.restore();
    }

    /** Vuelta del cronómetro (bandera). */
    public static void lap(Canvas c, float cx, float cy, float s, int color) {
        begin(c, cx, cy, s);
        S.setColor(color);
        S.setStrokeWidth(2);
        c.drawCircle(12, 12, 9, S);
        F.setColor(color);
        c.drawRect(11, 7, 13, 17, F);
        c.drawRect(9.5f, 7, 13, 9, F);
        c.restore();
    }

    /** Aro del temporizador: se va vaciando. */
    public static void timerRing(Canvas c, float cx, float cy, float s, int color, float frac) {
        begin(c, cx, cy, s);
        S.setColor(0x55FF9F0A);
        S.setStrokeWidth(2.6f);
        c.drawCircle(12, 12, 9, S);
        S.setColor(color);
        c.drawArc(new RectF(3, 3, 21, 21), -90, 360 * Math.max(0, Math.min(1, frac)), false, S);
        c.restore();
    }

    public static void recDot(Canvas c, float cx, float cy, float s) {
        F.setColor(0xFFFF3B30);
        c.drawCircle(cx, cy, s * 0.22f, F);
    }

    public static void alarmBell(Canvas c, float cx, float cy, float s, int color, float rot) {
        bell(c, cx, cy, s, color, rot);
    }

    // ---------- lector mínimo de rutas SVG (M L H V C S Q Z, mayúsculas y minúsculas) ----------
    static Path parse(String d) {
        Path p = new Path();
        Matcher m = Pattern.compile("[MmLlHhVvCcSsQqZz]|-?(?:\\d+\\.?\\d*|\\.\\d+)").matcher(d);
        List<String> t = new ArrayList<>();
        while (m.find()) t.add(m.group());
        int i = 0;
        char cmd = 'M', last = ' ';
        float x = 0, y = 0, sx = 0, sy = 0, lcx = 0, lcy = 0;
        while (i < t.size()) {
            String tk = t.get(i);
            char ch = tk.charAt(0);
            if (Character.isLetter(ch)) {
                cmd = ch;
                i++;
                if (cmd == 'Z' || cmd == 'z') {
                    p.close();
                    x = sx;
                    y = sy;
                    last = cmd;
                    continue;
                }
            }
            switch (cmd) {
                case 'M': case 'm': {
                    float a = f(t, i++), b = f(t, i++);
                    if (cmd == 'm') { a += x; b += y; }
                    x = a; y = b; sx = x; sy = y;
                    p.moveTo(x, y);
                    cmd = cmd == 'm' ? 'l' : 'L';
                    break;
                }
                case 'L': case 'l': {
                    float a = f(t, i++), b = f(t, i++);
                    if (cmd == 'l') { a += x; b += y; }
                    x = a; y = b;
                    p.lineTo(x, y);
                    break;
                }
                case 'H': case 'h': {
                    float a = f(t, i++);
                    x = cmd == 'h' ? x + a : a;
                    p.lineTo(x, y);
                    break;
                }
                case 'V': case 'v': {
                    float a = f(t, i++);
                    y = cmd == 'v' ? y + a : a;
                    p.lineTo(x, y);
                    break;
                }
                case 'C': case 'c': {
                    float x1 = f(t, i++), y1 = f(t, i++), x2 = f(t, i++), y2 = f(t, i++), x3 = f(t, i++), y3 = f(t, i++);
                    if (cmd == 'c') { x1 += x; y1 += y; x2 += x; y2 += y; x3 += x; y3 += y; }
                    p.cubicTo(x1, y1, x2, y2, x3, y3);
                    lcx = x2; lcy = y2; x = x3; y = y3;
                    break;
                }
                case 'S': case 's': {
                    float x1 = x, y1 = y;
                    if ("CcSs".indexOf(last) >= 0) { x1 = 2 * x - lcx; y1 = 2 * y - lcy; }
                    float x2 = f(t, i++), y2 = f(t, i++), x3 = f(t, i++), y3 = f(t, i++);
                    if (cmd == 's') { x2 += x; y2 += y; x3 += x; y3 += y; }
                    p.cubicTo(x1, y1, x2, y2, x3, y3);
                    lcx = x2; lcy = y2; x = x3; y = y3;
                    break;
                }
                case 'Q': case 'q': {
                    float x1 = f(t, i++), y1 = f(t, i++), x2 = f(t, i++), y2 = f(t, i++);
                    if (cmd == 'q') { x1 += x; y1 += y; x2 += x; y2 += y; }
                    p.quadTo(x1, y1, x2, y2);
                    x = x2; y = y2;
                    break;
                }
                default:
                    i++;
            }
            last = cmd;
        }
        return p;
    }

    static float f(List<String> t, int i) {
        return i < t.size() ? Float.parseFloat(t.get(i)) : 0f;
    }
}
