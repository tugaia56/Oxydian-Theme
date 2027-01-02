package it.tugaia56.oxydiantheme.utils;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.FutureTask;

/**
 * Mette sullo sfondo i fotogrammi del video, ritagliando la parte che tocca alla pagina della Home. Lo sfondo di un'app
 * non puo' avere una superficie piu' larga dello schermo: lo scorrimento va disegnato a mano.
 */
final class VideoScroller {

    private static final String VERTEX = "attribute vec2 aPos;\n"
            + "uniform mat4 uTex;\n"
            + "uniform vec4 uCrop;\n"
            + "varying vec2 vUv;\n"
            + "void main() {\n"
            + "  vec2 uv = uCrop.xy + (aPos * 0.5 + 0.5) * uCrop.zw;\n"
            + "  vUv = (uTex * vec4(uv, 0.0, 1.0)).xy;\n"
            + "  gl_Position = vec4(aPos, 0.0, 1.0);\n"
            + "}\n";

    private static final String FRAGMENT = "#extension GL_OES_EGL_image_external : require\n"
            + "precision mediump float;\n"
            + "uniform samplerExternalOES uVideo;\n"
            + "varying vec2 vUv;\n"
            + "void main() { gl_FragColor = texture2D(uVideo, vUv); }\n";

    private final HandlerThread mThread = new HandlerThread("video-wallpaper");
    private final Handler mHandler;
    private final float[] mMatrix = new float[16];
    private EGLDisplay mDisplay = EGL14.EGL_NO_DISPLAY;
    private EGLContext mContext = EGL14.EGL_NO_CONTEXT;
    private EGLSurface mSurface = EGL14.EGL_NO_SURFACE;
    private SurfaceTexture mTexture;
    private Surface mInput;
    private FloatBuffer mQuad;
    private int mProgram, mWidth, mHeight, mVideoW, mVideoH;
    private float mOffset = 0.5f;
    private boolean mHasFrame;

    VideoScroller(Surface target, int width, int height) throws Exception {
        mWidth = width;
        mHeight = height;
        mThread.start();
        mHandler = new Handler(mThread.getLooper());
        try {
            run(() -> init(target));
        } catch (Exception e) {
            release();
            throw e;
        }
    }

    /** Dove il lettore deve mandare i fotogrammi. */
    Surface input() { return mInput; }

    void setVideoSize(int w, int h) {
        mHandler.post(() -> {
            mVideoW = w;
            mVideoH = h;
            draw();
        });
    }

    void resize(int w, int h) {
        mHandler.post(() -> {
            mWidth = w;
            mHeight = h;
            draw();
        });
    }

    /** 0 = prima pagina (bordo sinistro del video), 1 = ultima. */
    void setOffset(float x) {
        mHandler.post(() -> {
            if (x == mOffset) return;
            mOffset = x;
            draw();
        });
    }

    /** Aspetta che la superficie sia libera: dopo, il sistema puo' distruggerla o darla a un altro. */
    void release() {
        try {
            run(() -> {
                if (mInput != null) mInput.release();
                if (mTexture != null) mTexture.release();
                if (mDisplay == EGL14.EGL_NO_DISPLAY) return;
                EGL14.eglMakeCurrent(mDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (mSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(mDisplay, mSurface);
                if (mContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(mDisplay, mContext);
                EGL14.eglReleaseThread();
            });
        } catch (Exception ignored) {
        }
        mThread.quitSafely();
    }

    private void run(Runnable r) throws Exception {
        FutureTask<Void> task = new FutureTask<>(r, null);
        mHandler.post(task);
        task.get();
    }

    private void init(Surface target) {
        mDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version = new int[2];
        EGL14.eglInitialize(mDisplay, version, 0, version, 1);
        int[] wanted = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_NONE};
        EGLConfig[] config = new EGLConfig[1];
        int[] count = new int[1];
        EGL14.eglChooseConfig(mDisplay, wanted, 0, config, 0, 1, count, 0);
        mContext = EGL14.eglCreateContext(mDisplay, config[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        mSurface = EGL14.eglCreateWindowSurface(mDisplay, config[0], target, new int[]{EGL14.EGL_NONE}, 0);
        if (!EGL14.eglMakeCurrent(mDisplay, mSurface, mSurface, mContext)) {
            throw new IllegalStateException("egl " + EGL14.eglGetError());
        }
        mProgram = GLES20.glCreateProgram();
        GLES20.glAttachShader(mProgram, shader(GLES20.GL_VERTEX_SHADER, VERTEX));
        GLES20.glAttachShader(mProgram, shader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT));
        GLES20.glLinkProgram(mProgram);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(mProgram, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException("link " + GLES20.glGetProgramInfoLog(mProgram));
        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex[0]);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        mQuad = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        mQuad.put(new float[]{-1, -1, 1, -1, -1, 1, 1, 1}).position(0);
        mTexture = new SurfaceTexture(tex[0]);
        mTexture.setOnFrameAvailableListener(t -> {
            try {
                t.updateTexImage();
                t.getTransformMatrix(mMatrix);
                mHasFrame = true;
                draw();
            } catch (RuntimeException ignored) {   // fotogramma arrivato mentre si chiude
            }
        }, mHandler);
        mInput = new Surface(mTexture);
    }

    private void draw() {
        if (!mHasFrame || mVideoW <= 0 || mVideoH <= 0 || mWidth <= 0 || mHeight <= 0) return;
        // quanta parte del video si vede: riempie lo schermo senza deformarsi
        float ratio = (mWidth / (float) mHeight) / (mVideoW / (float) mVideoH);
        float w = Math.min(1f, ratio), h = Math.min(1f, 1f / ratio);
        GLES20.glViewport(0, 0, mWidth, mHeight);
        GLES20.glUseProgram(mProgram);
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(mProgram, "uTex"), 1, false, mMatrix, 0);
        GLES20.glUniform4f(GLES20.glGetUniformLocation(mProgram, "uCrop"),
                (1f - w) * Math.max(0f, Math.min(1f, mOffset)), (1f - h) / 2f, w, h);
        int pos = GLES20.glGetAttribLocation(mProgram, "aPos");
        GLES20.glEnableVertexAttribArray(pos);
        GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, mQuad);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
        EGL14.eglSwapBuffers(mDisplay, mSurface);
    }

    private static int shader(int type, String source) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, source);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException("shader " + GLES20.glGetShaderInfoLog(s));
        return s;
    }
}
