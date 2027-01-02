package it.tugaia56.oxydiantheme.anim;

import android.graphics.Bitmap;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;

/** Scrive un ciclo della foto animata in un video mp4 (H.264), con la scheda grafica. Non chiamare dal thread principale. */
public final class AnimExporter {

    public interface Progress {
        void at(int percent);
    }

    private static final int FPS = 24;
    private static final int EGL_RECORDABLE_ANDROID = 0x3142;

    private MediaCodec mCodec;
    private MediaMuxer mMuxer;
    private int mTrack = -1;
    private final MediaCodec.BufferInfo mInfo = new MediaCodec.BufferInfo();

    public static void export(Bitmap photo, AnimScene scene, File out, Progress progress) throws Exception {
        new AnimExporter().run(photo, scene, out, progress);
    }

    private void run(Bitmap photo, AnimScene scene, File out, Progress progress) throws Exception {
        EGLDisplay display = EGL14.EGL_NO_DISPLAY;
        EGLContext context = EGL14.EGL_NO_CONTEXT;
        EGLSurface surface = EGL14.EGL_NO_SURFACE;
        Surface input = null;
        boolean muxed = false;
        try {
            int width = scene.width, height = scene.height;
            mCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            MediaCodecInfo.VideoCapabilities caps = mCodec.getCodecInfo()
                    .getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).getVideoCapabilities();
            for (float k = 0.9f; !caps.isSizeSupported(width, height) && k > 0.35f; k -= 0.1f) {   // video piu' piccolo
                width = Math.round(scene.width * k / 8f) * 8;
                height = Math.round(scene.height * k / 8f) * 8;
            }
            MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            format.setInteger(MediaFormat.KEY_BIT_RATE, (int) (6_000_000L * Math.max(width, 1080) / 1080));
            format.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2);
            mCodec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            input = mCodec.createInputSurface();
            mCodec.start();
            mMuxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);

            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] version = new int[2];
            EGL14.eglInitialize(display, version, 0, version, 1);
            int[] wanted = {EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE};
            EGLConfig[] configs = new EGLConfig[1];
            int[] count = new int[1];
            EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0);
            if (count[0] == 0) throw new IllegalStateException("no EGL config");
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                    new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
            surface = EGL14.eglCreateWindowSurface(display, configs[0], input, new int[]{EGL14.EGL_NONE}, 0);
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) throw new IllegalStateException("eglMakeCurrent");

            AnimRenderer renderer = new AnimRenderer();
            renderer.init();
            renderer.setPhoto(photo);
            GLES20.glViewport(0, 0, width, height);

            int frames = (scene.isEmpty() ? 1 : scene.loopSeconds()) * FPS;   // foto ferma: basta un secondo
            for (int i = 0; i < frames; i++) {
                drain(false);
                renderer.draw(scene, i / (float) frames);
                EGLExt.eglPresentationTimeANDROID(display, surface, i * 1_000_000_000L / FPS);
                if (!EGL14.eglSwapBuffers(display, surface)) throw new IllegalStateException("eglSwapBuffers");
                if (progress != null && i % 6 == 0) progress.at(i * 100 / frames);
            }
            mCodec.signalEndOfInputStream();
            drain(true);
            mMuxer.stop();
            muxed = true;
        } finally {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
                EGL14.eglReleaseThread();
            }
            if (mCodec != null) {
                try { mCodec.stop(); } catch (Throwable ignored) {}
                mCodec.release();
            }
            if (input != null) input.release();
            if (mMuxer != null) {
                try { mMuxer.release(); } catch (Throwable ignored) {}
            }
            if (!muxed) out.delete();
        }
    }

    private void drain(boolean end) {
        long last = System.currentTimeMillis();
        while (true) {
            int index = mCodec.dequeueOutputBuffer(mInfo, end ? 10_000 : 0);
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!end) return;
                if (System.currentTimeMillis() - last > 10_000) throw new IllegalStateException("encoder stalled");
            } else if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                mTrack = mMuxer.addTrack(mCodec.getOutputFormat());
                mMuxer.start();
            } else if (index >= 0) {
                ByteBuffer data = mCodec.getOutputBuffer(index);
                if ((mInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) mInfo.size = 0;
                if (mInfo.size > 0 && mTrack >= 0 && data != null) {
                    data.position(mInfo.offset);
                    data.limit(mInfo.offset + mInfo.size);
                    mMuxer.writeSampleData(mTrack, data, mInfo);
                }
                mCodec.releaseOutputBuffer(index, false);
                last = System.currentTimeMillis();
                if ((mInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return;
            }
        }
    }
}
