package it.tugaia56.oxydiantheme.anim;

import android.graphics.Bitmap;
import android.opengl.GLES20;
import android.opengl.GLUtils;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/** Disegna un istante della foto animata. Lo usano sia l'anteprima sia il video finale, quindi sono identici. */
public final class AnimRenderer {

    private static final String VERTEX = "attribute vec2 aPos;\n"
            + "uniform vec4 uView;\n"
            + "varying vec2 vUv;\n"
            + "void main() {\n"
            + "  vUv = uView.xy + vec2((aPos.x + 1.0) * 0.5, (1.0 - aPos.y) * 0.5) * uView.zw;\n"
            + "  gl_Position = vec4(aPos, 0.0, 1.0);\n"
            + "}\n";

    private static final String FRAGMENT = "#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
            + "precision highp float;\n"
            + "#else\n"
            + "precision mediump float;\n"
            + "#endif\n"
            + "varying vec2 vUv;\n"
            + "uniform sampler2D uPhoto;\n"
            + "uniform sampler2D uFlow;\n"
            + "uniform vec2 uSize;\n"
            + "uniform float uT;\n"
            + "uniform float uFlowCycles;\n"
            + "uniform float uLightCycles;\n"
            + "uniform int uSpinN;\n"
            + "uniform vec4 uSpin[6];\n"
            + "uniform int uLightN;\n"
            + "uniform vec4 uLight[24];\n"
            + "uniform float uSec;\n"      // durata del ciclo
            + "uniform vec4 uFx;\n"        // nebbia, neve, pioggia, vintage: 0 o 1
            + "uniform int uStarN;\n"      // stelle cadenti in un ciclo
            + "float hash(vec2 c) { return fract(sin(dot(c, vec2(12.9898, 78.233))) * 43758.5453); }\n"
            + "float noise(vec2 x) {\n"
            + "  vec2 i = floor(x);\n"
            + "  vec2 f = fract(x);\n"
            + "  f = f * f * (3.0 - 2.0 * f);\n"
            + "  return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);\n"
            + "}\n"
            // un piano di fiocchi: griglia che scende di un numero intero di celle in un ciclo, con righe che si ripetono
            + "float flakes(vec2 q, float size, float radius, float speed, float share, float seed) {\n"
            + "  float n = floor(speed * uSec / size + 0.5);\n"
            + "  vec2 g = vec2(q.x / size, q.y / size - uT * n);\n"
            + "  vec2 c = floor(g);\n"
            + "  vec2 k = vec2(c.x + seed, mod(c.y, n));\n"
            + "  if (hash(k) > share) return 0.0;\n"
            + "  vec2 at = vec2(0.3 + 0.4 * hash(k + 17.0), 0.15 + 0.7 * hash(k + 41.0));\n"
            + "  at.x += 0.18 * sin(6.2831853 * (uT * floor(uSec / 5.0) + hash(k + 73.0)));\n"
            + "  float r = radius / size;\n"
            + "  return 1.0 - smoothstep(r * 0.5, r * 1.3, length(fract(g) - at));\n"
            + "}\n"
            + "float drops(vec2 q) {\n"
            + "  float n = floor(1.25 * uSec / 0.14 + 0.5);\n"
            + "  float x = (q.x + q.y * 0.28) / 0.016;\n"
            + "  float col = floor(x);\n"
            + "  float y = q.y / 0.14 - uT * n + hash(vec2(col, 3.0));\n"
            + "  vec2 k = vec2(col, mod(floor(y), n));\n"
            + "  if (hash(k + 5.0) > 0.8) return 0.0;\n"
            + "  float len = 0.18 + 0.16 * hash(k + 11.0);\n"
            + "  float v = (fract(y) - (1.0 - len) * hash(k + 23.0)) / len;\n"
            + "  if (v < 0.0 || v > 1.0) return 0.0;\n"
            + "  float side = abs(fract(x) - 0.2 - 0.6 * hash(k + 31.0));\n"
            + "  return (1.0 - smoothstep(0.03, 0.11, side)) * v * (0.3 + 0.4 * hash(k + 47.0));\n"
            + "}\n"
            + "float shooting(vec2 q) {\n"
            + "  float sum = 0.0;\n"
            + "  float wide = uSize.x / uSize.y;\n"
            + "  for (int i = 0; i < 6; i++) {\n"
            + "    if (i >= uStarN) break;\n"
            + "    float id = float(i) + 1.0;\n"
            + "    float start = (float(i) + 0.5 * hash(vec2(id, 1.0))) / float(uStarN);\n"
            + "    float u = fract(uT - start) * uSec / 1.3;\n"
            + "    if (u >= 1.0) continue;\n"
            + "    float side = hash(vec2(id, 2.0)) < 0.5 ? -1.0 : 1.0;\n"
            + "    vec2 dir = vec2(side * 0.89, 0.45);\n"
            + "    vec2 from = vec2(wide * (0.15 + 0.7 * hash(vec2(id, 3.0))), 0.06 + 0.34 * hash(vec2(id, 4.0)));\n"
            + "    vec2 head = from + dir * (u - 0.5) * 0.3;\n"
            + "    float len = 0.14 * min(1.0, u * 3.0);\n"
            + "    float along = clamp(dot(head - q, dir), 0.0, len);\n"
            + "    float d = length(q - (head - dir * along));\n"
            + "    float tail = 1.0 - along / max(len, 0.001);\n"
            + "    float w = 0.0004 + 0.0016 * tail;\n"
            + "    float light = (1.0 - smoothstep(w * 0.5, w * 1.5, d)) * tail + 0.6 * exp(-dot(q - head, q - head) / 0.000018);\n"
            + "    sum += light * min(1.0, sin(3.1415927 * u) * 1.6);\n"
            + "  }\n"
            + "  return clamp(sum, 0.0, 1.0);\n"
            + "}\n"
            + "void main() {\n"
            + "  vec2 p = vUv * uSize;\n"
            + "  vec3 col = texture2D(uPhoto, vUv).rgb;\n"
            // flusso: due strati sfasati che si danno il cambio
            + "  vec4 f = texture2D(uFlow, vUv);\n"
            + "  if (f.b > 0.004) {\n"
            + "    vec2 dir = (f.rg * 255.0 - 128.0) / 127.0;\n"
            + "    float amp = uSize.y * 0.0145;\n"
            + "    float a = fract(uT * uFlowCycles);\n"
            + "    float b = fract(uT * uFlowCycles + 0.5);\n"
            + "    vec3 ca = texture2D(uPhoto, (p - dir * (a - 0.5) * amp) / uSize).rgb;\n"
            + "    vec3 cb = texture2D(uPhoto, (p - dir * (b - 0.5) * amp) / uSize).rgb;\n"
            + "    col = mix(col, ca * (1.0 - abs(2.0 * a - 1.0)) + cb * (1.0 - abs(2.0 * b - 1.0)), f.b);\n"
            + "  }\n"
            + "  for (int i = 0; i < 6; i++) {\n"
            + "    if (i >= uSpinN) break;\n"
            + "    vec4 s = uSpin[i];\n"
            + "    vec2 d = p - s.xy;\n"
            + "    float dist = length(d);\n"
            + "    if (dist < s.z) {\n"
            + "      float th = 6.2831853 * fract(uT * s.w);\n"
            + "      float c = cos(th);\n"
            + "      float n = sin(th);\n"
            + "      vec2 q = s.xy + vec2(d.x * c + d.y * n, -d.x * n + d.y * c);\n"
            + "      col = mix(col, texture2D(uPhoto, q / uSize).rgb, clamp((s.z - dist) / (s.z * 0.22), 0.0, 1.0));\n"
            + "    }\n"
            + "  }\n"
            + "  for (int i = 0; i < 24; i++) {\n"
            + "    if (i >= uLightN) break;\n"
            + "    vec4 l = uLight[i];\n"
            + "    float s = 0.5 + 0.5 * sin(6.2831853 * (uT * uLightCycles + l.w));\n"
            + "    float r = l.z * (0.75 + 0.5 * s);\n"
            + "    vec2 d = p - l.xy;\n"
            + "    float d2 = dot(d, d);\n"
            + "    if (d2 < r * r * 9.0) {\n"
            + "      float g = exp(-d2 / (r * r)) * (0.12 + 0.5 * s) + exp(-d2 / (r * r * 0.06)) * (0.25 + 0.65 * s);\n"
            + "      col += (1.0 - col) * clamp(g * vec3(1.0, 0.94, 0.76), 0.0, 1.0);\n"
            + "    }\n"
            + "  }\n"
            + "  vec2 q = p / uSize.y;\n"
            + "  if (uFx.x > 0.5) {\n"    // nebbia: due veli che girano piano, piu' fitti in basso
            + "    float th = 6.2831853 * uT;\n"
            + "    vec2 o = vec2(cos(th), 0.35 * sin(th));\n"
            + "    float n = 0.65 * noise(q * vec2(5.0, 11.0) + o * 0.9) + 0.35 * noise(q * vec2(11.0, 22.0) - o * 1.4 + 7.0);\n"
            + "    n = clamp((n - 0.28) * 1.7, 0.0, 1.0);\n"
            + "    float low = (vUv.y - 0.68) / 0.22;\n"
            + "    col = mix(col, vec3(0.77, 0.80, 0.89), min(0.55, n * (0.18 + 0.4 * exp(-low * low))));\n"
            + "  }\n"
            + "  if (uFx.y > 0.5) {\n"    // neve: tre piani, i fiocchi vicini piu' grandi e veloci
            + "    float snow = 0.7 * flakes(q, 0.035, 0.0012, 0.045, 0.6, 0.0) + 0.85 * flakes(q, 0.065, 0.0023, 0.07, 0.7, 31.0)\n"
            + "        + 0.75 * flakes(q, 0.12, 0.0043, 0.11, 0.6, 67.0);\n"
            + "    col = mix(col, vec3(1.0), clamp(snow, 0.0, 1.0));\n"
            + "  }\n"
            + "  if (uFx.z > 0.5) col = mix(col * 0.83, vec3(0.80, 0.86, 1.0), drops(q));\n"
            + "  if (uStarN > 0) col = mix(col, vec3(1.0, 0.97, 0.88), shooting(q));\n"
            + "  if (uFx.w > 0.5) {\n"    // vintage: seppia, bordi scuri, grana, righe
            + "    float g = dot(col, vec3(0.3, 0.59, 0.11));\n"
            + "    col = mix(col, vec3(g * 1.07 + 0.086, g * 0.94 + 0.055, g * 0.72 + 0.039), 0.82);\n"
            + "    vec2 e = (vUv - 0.5) / 0.62;\n"
            + "    col *= 1.0 - 0.55 * clamp(dot(e, e) - 0.25, 0.0, 1.0);\n"
            + "    float frame = floor(uT * uSec * 12.0);\n"
            + "    col *= 0.97 + 0.06 * hash(vec2(frame, 9.0));\n"
            + "    col += (hash(floor(p / 2.5) + vec2(mod(frame, 37.0) * 13.0, mod(frame, 23.0) * 7.0)) - 0.5) * 0.1;\n"
            + "    float slot = floor(frame / 5.0);\n"
            + "    for (int i = 0; i < 2; i++) {\n"
            + "      vec2 k = vec2(slot, float(i) * 5.0 + 1.0);\n"
            + "      if (hash(k) < 0.6 && abs(p.x - uSize.x * hash(k + 2.0)) < uSize.y * 0.0008) col = mix(col, vec3(1.0, 0.95, 0.84), 0.3);\n"
            + "    }\n"
            + "  }\n"
            + "  gl_FragColor = vec4(col, 1.0);\n"
            + "}\n";

    private int mProgram, mPhotoTex, mFlowTex, mFlowVersion;
    private AnimScene mFlowScene;
    private FloatBuffer mQuad;
    private final float[] mSpins = new float[AnimScene.MAX_SPINS * 4];
    private final float[] mLights = new float[AnimScene.MAX_LIGHTS * 4];
    private ByteBuffer mFlowBuffer;

    private float mViewX, mViewY, mViewZoom = 1f;

    /** Ingrandimento dell'anteprima: angolo in alto a sinistra (da 0 a 1 della foto) e quante volte. Il video usa tutta la foto. */
    public void setView(float x, float y, float zoom) {
        mViewX = x;
        mViewY = y;
        mViewZoom = zoom;
    }

    /** Da chiamare con il contesto grafico attivo. */
    public void init() {
        mProgram = GLES20.glCreateProgram();
        GLES20.glAttachShader(mProgram, shader(GLES20.GL_VERTEX_SHADER, VERTEX));
        GLES20.glAttachShader(mProgram, shader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT));
        GLES20.glLinkProgram(mProgram);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(mProgram, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException("link: " + GLES20.glGetProgramInfoLog(mProgram));
        int[] tex = new int[2];
        GLES20.glGenTextures(2, tex, 0);
        mPhotoTex = tex[0];
        mFlowTex = tex[1];
        for (int t : tex) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        }
        mQuad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        mQuad.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).position(0);
        mFlowScene = null;
    }

    public void setPhoto(Bitmap photo) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, mPhotoTex);
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, photo, 0);
    }

    /** t = posizione nel ciclo, da 0 a 1. */
    public void draw(AnimScene scene, float t) {
        int spins, lights, fx, seconds;
        float flowCycles, lightCycles;
        synchronized (scene) {
            if (mFlowScene != scene || mFlowVersion != scene.flowVersion) {
                if (mFlowBuffer == null || mFlowBuffer.capacity() != scene.flow.length) mFlowBuffer = ByteBuffer.allocateDirect(scene.flow.length);
                mFlowBuffer.position(0);
                mFlowBuffer.put(scene.flow).position(0);
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, mFlowTex);
                GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4);
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, AnimScene.FLOW_W, scene.flowH, 0,
                        GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, mFlowBuffer);
                mFlowScene = scene;
                mFlowVersion = scene.flowVersion;
            }
            spins = Math.min(scene.spins.size(), AnimScene.MAX_SPINS);
            for (int i = 0; i < spins; i++) {
                AnimScene.Spin s = scene.spins.get(i);
                mSpins[i * 4] = s.x;
                mSpins[i * 4 + 1] = s.y;
                mSpins[i * 4 + 2] = s.r;
                mSpins[i * 4 + 3] = scene.turns(s);
            }
            lights = Math.min(scene.lights.size(), AnimScene.MAX_LIGHTS);
            for (int i = 0; i < lights; i++) {
                AnimScene.Light l = scene.lights.get(i);
                mLights[i * 4] = l.x;
                mLights[i * 4 + 1] = l.y;
                mLights[i * 4 + 2] = l.r;
                mLights[i * 4 + 3] = (i * 0.37f) % 1f;   // ogni luce lampeggia in un momento diverso
            }
            flowCycles = scene.flowCycles();
            lightCycles = scene.lightCycles();
            fx = scene.fx;
            seconds = scene.loopSeconds();
        }
        GLES20.glUseProgram(mProgram);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, mPhotoTex);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, mFlowTex);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glUniform1i(loc("uPhoto"), 0);
        GLES20.glUniform1i(loc("uFlow"), 1);
        GLES20.glUniform4f(loc("uView"), mViewX, mViewY, 1f / mViewZoom, 1f / mViewZoom);
        GLES20.glUniform2f(loc("uSize"), scene.width, scene.height);
        GLES20.glUniform1f(loc("uT"), t);
        GLES20.glUniform1f(loc("uFlowCycles"), flowCycles);
        GLES20.glUniform1f(loc("uLightCycles"), lightCycles);
        GLES20.glUniform1i(loc("uSpinN"), spins);
        GLES20.glUniform4fv(loc("uSpin"), AnimScene.MAX_SPINS, mSpins, 0);
        GLES20.glUniform1i(loc("uLightN"), lights);
        GLES20.glUniform4fv(loc("uLight"), AnimScene.MAX_LIGHTS, mLights, 0);
        GLES20.glUniform1f(loc("uSec"), seconds);
        GLES20.glUniform4f(loc("uFx"), bit(fx, AnimScene.FOG), bit(fx, AnimScene.SNOW), bit(fx, AnimScene.RAIN), bit(fx, AnimScene.VINTAGE));
        GLES20.glUniform1i(loc("uStarN"), (fx & AnimScene.STARS) != 0 ? seconds / 4 : 0);   // una ogni 4 secondi
        int pos = GLES20.glGetAttribLocation(mProgram, "aPos");
        GLES20.glEnableVertexAttribArray(pos);
        GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, mQuad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    private static float bit(int fx, int flag) { return (fx & flag) != 0 ? 1f : 0f; }

    private int loc(String name) { return GLES20.glGetUniformLocation(mProgram, name); }

    private static int shader(int type, String source) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, source);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException("shader: " + GLES20.glGetShaderInfoLog(s));
        return s;
    }
}
