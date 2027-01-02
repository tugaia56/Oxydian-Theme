package it.tugaia56.oxydiantheme.utils;

import android.app.WallpaperColors;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.media.MediaPlayer;
import android.service.wallpaper.WallpaperService;
import android.util.Log;
import android.view.SurfaceHolder;

import java.io.File;

/**
 * Sfondo fatto da un video in ripetizione, senza audio. Gira solo quando lo si vede. Un video piu' largo dello schermo
 * scorre con le pagine della Home: la parte da mostrare la disegna {@link VideoScroller}. Questo e' quello della Home;
 * quello del blocco e' {@link VideoLockWallpaperService}.
 */
public class VideoWallpaperService extends WallpaperService {

    public static File videoFile(Context c) {
        return new File(c.getFilesDir(), "sfondo_video.mp4");
    }

    /** Copia dello sfondo fisso che c'era prima: serve per "Togli" e per non far cambiare i colori di sistema. */
    public static File previousFile(Context c) {
        return new File(c.getFilesDir(), "sfondo_prima.jpg");
    }

    public static File lockVideoFile(Context c) {
        return new File(c.getFilesDir(), "sfondo_blocco.mp4");
    }

    public static File lockPreviousFile(Context c) {
        return new File(c.getFilesDir(), "sfondo_blocco_prima.jpg");
    }

    File video() {
        return videoFile(this);
    }

    File previous() {
        return previousFile(this);
    }

    boolean scrolls() {
        return true;
    }

    @Override
    public Engine onCreateEngine() {
        return new VideoEngine();
    }

    private final class VideoEngine extends Engine {
        private MediaPlayer mPlayer;
        private VideoScroller mScreen;
        private long mStamp;
        private float mOffset = 0.5f;   // pagina della Home: 0 la prima, 1 l'ultima

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            super.onSurfaceChanged(holder, format, width, height);
            if (mPlayer == null) open();
            else if (mScreen != null) mScreen.resize(width, height);
        }

        @Override
        public void onOffsetsChanged(float xOffset, float yOffset, float xStep, float yStep, int xPixels, int yPixels) {
            if (!scrolls()) return;
            mOffset = xOffset;
            if (mScreen != null) mScreen.setOffset(xOffset);
        }

        @Override
        public void onVisibilityChanged(boolean visible) {
            super.onVisibilityChanged(visible);
            try {
                if (!visible) {
                    if (mPlayer != null) mPlayer.pause();
                } else if (mPlayer == null || video().lastModified() != mStamp) {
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
            File f = video();
            SurfaceHolder holder = getSurfaceHolder();
            if (!f.isFile() || holder.getSurface() == null || !holder.getSurface().isValid()) return;
            try {
                MediaPlayer p = new MediaPlayer();
                mPlayer = p;
                p.setDataSource(f.getAbsolutePath());
                Rect size = holder.getSurfaceFrame();
                mScreen = new VideoScroller(holder.getSurface(), size.width(), size.height());
                mScreen.setOffset(mOffset);
                p.setSurface(mScreen.input());
                p.setLooping(true);
                p.setVolume(0f, 0f);
                p.prepare();
                mScreen.setVideoSize(p.getVideoWidth(), p.getVideoHeight());
                mStamp = f.lastModified();
                if (isVisible()) p.start();
                else p.seekTo(0);
            } catch (Throwable t) {
                Log.w("OxyTheme", "video wallpaper: " + t);
                release();
            }
        }

        private void release() {
            if (mPlayer != null) {
                try {
                    mPlayer.release();
                } catch (Throwable ignored) {}
                mPlayer = null;
            }
            if (mScreen != null) {
                mScreen.release();
                mScreen = null;
            }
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
            File f = previous();
            if (!f.isFile() || f.length() == 0) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 4;
            Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            return b == null ? null : WallpaperColors.fromBitmap(b);
        }
    }
}
