package it.tugaia56.oxydiantheme.utils;

import android.app.WallpaperColors;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaPlayer;
import android.service.wallpaper.WallpaperService;
import android.util.Log;
import android.view.SurfaceHolder;

import java.io.File;

/** Sfondo della Home fatto da un video in ripetizione, senza audio. Gira solo quando lo si vede. */
public class VideoWallpaperService extends WallpaperService {

    public static File videoFile(Context c) {
        return new File(c.getFilesDir(), "sfondo_video.mp4");
    }

    /** Copia dello sfondo fisso che c'era prima: serve per "Togli" e per non far cambiare i colori di sistema. */
    public static File previousFile(Context c) {
        return new File(c.getFilesDir(), "sfondo_prima.jpg");
    }

    @Override
    public Engine onCreateEngine() {
        return new VideoEngine();
    }

    private final class VideoEngine extends Engine {
        private MediaPlayer mPlayer;
        private long mStamp;

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            super.onSurfaceChanged(holder, format, width, height);
            if (mPlayer == null) open();
        }

        @Override
        public void onVisibilityChanged(boolean visible) {
            super.onVisibilityChanged(visible);
            try {
                if (!visible) {
                    if (mPlayer != null) mPlayer.pause();
                } else if (mPlayer == null || videoFile(VideoWallpaperService.this).lastModified() != mStamp) {
                    open();   // anche quando l'utente ha scelto un altro video
                } else {
                    mPlayer.start();
                }
            } catch (Throwable t) {
                Log.w("OxyTheme", "video wallpaper: " + t);
                release();
            }
        }

        private void open() {
            release();
            File f = videoFile(VideoWallpaperService.this);
            SurfaceHolder holder = getSurfaceHolder();
            if (!f.isFile() || holder.getSurface() == null || !holder.getSurface().isValid()) return;
            try {
                MediaPlayer p = new MediaPlayer();
                mPlayer = p;
                p.setDataSource(f.getAbsolutePath());
                p.setSurface(holder.getSurface());   // setDisplay() non va: gli sfondi non possono tenere acceso lo schermo
                p.setLooping(true);
                p.setVolume(0f, 0f);
                p.prepare();
                p.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING);
                mStamp = f.lastModified();
                if (isVisible()) p.start();
                else p.seekTo(0);
            } catch (Throwable t) {
                Log.w("OxyTheme", "video wallpaper: " + t);
                release();
            }
        }

        private void release() {
            if (mPlayer == null) return;
            try {
                mPlayer.release();
            } catch (Throwable ignored) {}
            mPlayer = null;
        }

        @Override
        public void onSurfaceDestroyed(SurfaceHolder holder) {
            release();
            super.onSurfaceDestroyed(holder);
        }

        @Override
        public void onDestroy() {
            release();
            super.onDestroy();
        }

        @Override
        public WallpaperColors onComputeColors() {
            File f = previousFile(VideoWallpaperService.this);
            if (!f.isFile() || f.length() == 0) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 4;
            Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            return b == null ? null : WallpaperColors.fromBitmap(b);
        }
    }
}
