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
        int spins, lights;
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
        int pos = GLES20.glGetAttribLocation(mProgram, "aPos");
        GLES20.glEnableVertexAttribArray(pos);
        GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, mQuad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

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
