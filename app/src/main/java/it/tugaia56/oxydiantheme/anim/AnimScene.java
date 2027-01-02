package it.tugaia56.oxydiantheme.anim;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;

/**
 * La "ricetta" di una foto animata: cerchi che girano, zone che scorrono, luci, effetti. Le coordinate sono in pixel del video.
 * Le velocita' sono scelte in modo che ogni movimento faccia un numero intero di giri nel ciclo: il video riparte senza scatti.
 */
public final class AnimScene {
    public static final int MAX_SPINS = 6, MAX_LIGHTS = 24, FLOW_W = 270, SPEEDS = 6;
    /** Effetti su tutta la foto, sommabili. */
    public static final int FOG = 1, SNOW = 2, RAIN = 4, VINTAGE = 8, STARS = 16;
    /** Secondi per un giro completo, dal piu' lento al piu' veloce. */
    private static final int[] SPIN_SECONDS = {24, 12, 8, 6, 4, 3};
    /** Durata in secondi di un'onda del flusso e di un lampeggio delle luci. */
    private static final float[] PERIODS = {12f, 6f, 4f, 3f, 2f, 1.5f};

    public static final class Spin {
        public float x, y, r;
        public int speed;
        public Spin(float x, float y, float r, int speed) { this.x = x; this.y = y; this.r = r; this.speed = speed; }
    }

    public static final class Light {
        public float x, y, r;
        public Light(float x, float y, float r) { this.x = x; this.y = y; this.r = r; }
    }

    public final int width, height, flowH;
    public ArrayList<Spin> spins = new ArrayList<>();
    public ArrayList<Light> lights = new ArrayList<>();
    public int flowSpeed = 3, lightSpeed = 2;
    public int fx;
    /** Campo del flusso, 4 byte per cella: direzione x, direzione y (128 = fermo), forza, 255. */
    public byte[] flow;
    /** Cambia a ogni modifica del flusso: chi disegna sa quando ricaricarlo. */
    public int flowVersion = 1;

    public AnimScene(int width, int height) {
        this.width = width;
        this.height = height;
        this.flowH = Math.max(1, Math.round(FLOW_W * (float) height / width));
        this.flow = emptyFlow();
    }

    private byte[] emptyFlow() {
        byte[] f = new byte[FLOW_W * flowH * 4];
        for (int i = 0; i < f.length; i += 4) {
            f[i] = (byte) 128;
            f[i + 1] = (byte) 128;
            f[i + 3] = (byte) 255;
        }
        return f;
    }

    /** La stessa ricetta su una foto piu' larga, con quella di prima al centro. */
    public AnimScene widen(int newWidth) {
        AnimScene s = new AnimScene(newWidth, height);
        float dx = (newWidth - width) / 2f;
        s.flowSpeed = flowSpeed;
        s.lightSpeed = lightSpeed;
        s.fx = fx;
        for (Spin p : spins) s.spins.add(new Spin(p.x + dx, p.y, p.r, p.speed));
        for (Light l : lights) s.lights.add(new Light(l.x + dx, l.y, l.r));
        float cell = newWidth / (float) FLOW_W, old = width / (float) FLOW_W;
        for (int cy = 0; cy < s.flowH; cy++) {
            for (int cx = 0; cx < FLOW_W; cx++) {
                float x = (cx + 0.5f) * cell - dx;
                int ox = (int) Math.floor(x / old), oy = (int) ((cy + 0.5f) * cell / old);
                if (ox < 0 || ox >= FLOW_W || oy >= flowH) continue;
                System.arraycopy(flow, (oy * FLOW_W + ox) * 4, s.flow, (cy * FLOW_W + cx) * 4, 4);
            }
        }
        return s;
    }

    /** Toglie tutto lo scorrimento. Il campo di prima resta intatto per "Annulla". */
    public void clearFlow() {
        flow = emptyFlow();
        flowVersion++;
    }

    public boolean hasFlow() {
        for (int i = 2; i < flow.length; i += 4) if (flow[i] != 0) return true;
        return false;
    }

    public boolean isEmpty() { return spins.isEmpty() && lights.isEmpty() && fx == 0 && !hasFlow(); }

    public int loopSeconds() { return spins.isEmpty() ? 12 : 24; }

    /** Giri di un cerchio in un ciclo. */
    public float turns(Spin s) { return loopSeconds() / (float) SPIN_SECONDS[s.speed]; }

    public float flowCycles() { return loopSeconds() / PERIODS[flowSpeed]; }

    public float lightCycles() { return loopSeconds() / PERIODS[lightSpeed]; }

    /** Colora un tratto: le celle vicine al segmento scorrono nel verso del dito (dx, dy di lunghezza 1). */
    public void stroke(float x0, float y0, float x1, float y1, float dx, float dy, float radius) {
        float cell = width / (float) FLOW_W;
        int cx0 = Math.max(0, (int) ((Math.min(x0, x1) - radius) / cell));
        int cx1 = Math.min(FLOW_W - 1, (int) ((Math.max(x0, x1) + radius) / cell));
        int cy0 = Math.max(0, (int) ((Math.min(y0, y1) - radius) / cell));
        int cy1 = Math.min(flowH - 1, (int) ((Math.max(y0, y1) + radius) / cell));
        float sx = x1 - x0, sy = y1 - y0, len2 = sx * sx + sy * sy;
        for (int cy = cy0; cy <= cy1; cy++) {
            for (int cx = cx0; cx <= cx1; cx++) {
                float px = (cx + 0.5f) * cell, py = (cy + 0.5f) * cell;
                float t = len2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - x0) * sx + (py - y0) * sy) / len2));
                float d = (float) Math.hypot(px - x0 - sx * t, py - y0 - sy * t);
                float a = Math.max(0, Math.min(1, (radius - d) / (radius * 0.5f)));
                if (a <= 0) continue;
                int i = (cy * FLOW_W + cx) * 4;
                float old = (flow[i + 2] & 255) / 255f;
                float vx = dx, vy = dy;
                if (old > 0) {
                    float ox = ((flow[i] & 255) - 128) / 127f, oy = ((flow[i + 1] & 255) - 128) / 127f;
                    vx = ox * (1 - a) + dx * a;
                    vy = oy * (1 - a) + dy * a;
                    float l = (float) Math.hypot(vx, vy);
                    if (l < 0.01f) { vx = dx; vy = dy; } else { vx /= l; vy /= l; }
                }
                flow[i] = (byte) Math.round(128 + vx * 127);
                flow[i + 1] = (byte) Math.round(128 + vy * 127);
                flow[i + 2] = (byte) Math.round(Math.max(old, a) * 255);
            }
        }
        flowVersion++;
    }

    public void write(DataOutputStream out) throws IOException {
        out.writeInt(2);
        out.writeInt(width);
        out.writeInt(height);
        out.writeInt(flowSpeed);
        out.writeInt(lightSpeed);
        out.writeInt(spins.size());
        for (Spin s : spins) { out.writeFloat(s.x); out.writeFloat(s.y); out.writeFloat(s.r); out.writeInt(s.speed); }
        out.writeInt(lights.size());
        for (Light l : lights) { out.writeFloat(l.x); out.writeFloat(l.y); out.writeFloat(l.r); }
        out.write(flow);
        out.writeInt(fx);
    }

    /** Legge una ricetta salvata per un video della stessa misura; null se non va bene. */
    public static AnimScene read(DataInputStream in, int width, int height) throws IOException {
        int version = in.readInt();
        if (version < 1 || version > 2 || in.readInt() != width || in.readInt() != height) return null;
        AnimScene s = new AnimScene(width, height);
        s.flowSpeed = Math.max(0, Math.min(SPEEDS - 1, in.readInt()));
        s.lightSpeed = Math.max(0, Math.min(SPEEDS - 1, in.readInt()));
        int n = in.readInt();
        for (int i = 0; i < n && i < MAX_SPINS; i++) {
            s.spins.add(new Spin(in.readFloat(), in.readFloat(), in.readFloat(), Math.max(0, Math.min(SPEEDS - 1, in.readInt()))));
        }
        n = in.readInt();
        for (int i = 0; i < n && i < MAX_LIGHTS; i++) s.lights.add(new Light(in.readFloat(), in.readFloat(), in.readFloat()));
        in.readFully(s.flow);
        if (version >= 2) s.fx = in.readInt();
        return s;
    }
}
