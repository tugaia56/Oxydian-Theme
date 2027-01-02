package it.tugaia56.oxydiantheme.ui;

import android.app.Activity;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.topjohnwu.superuser.Shell;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import it.tugaia56.oxydiantheme.R;
import it.tugaia56.oxydiantheme.utils.ThemePrefs;
import it.tugaia56.oxydiantheme.utils.VideoWallpaperService;

/** "Sfondo video": scelta del video, invio alla Home e ritorno allo sfondo di prima. */
final class VideoWallpaperDialog {
    private VideoWallpaperDialog() {}

    static boolean active(Context c) {
        try {
            WallpaperInfo info = WallpaperManager.getInstance(c).getWallpaperInfo();
            return info != null && c.getPackageName().equals(info.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    static void show(Activity a, Runnable pick, Runnable changed) {
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(a)
                .setTitle(R.string.video_wallpaper)
                .setMessage(R.string.video_wallpaper_message)
                .setPositiveButton(R.string.video_wallpaper_pick, (d, w) -> pick.run())
                .setNegativeButton(R.string.legend_close, null);
        if (active(a)) b.setNeutralButton(R.string.video_wallpaper_remove, (d, w) -> remove(a, changed));
        // "Da una foto" e "Salva video" stanno nel corpo della finestra: i tre tasti in basso sono gia' occupati
        float d = a.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (24 * d), (int) (8 * d), (int) (24 * d), 0);
        TextView photo = bodyButton(box, R.string.video_wallpaper_from_photo);
        TextView save = VideoWallpaperService.videoFile(a).length() > 0 ? bodyButton(box, R.string.video_wallpaper_save) : null;
        b.setView(box);
        AlertDialog dialog = Dialogs.show(a, b);
        photo.setOnClickListener(v -> {
            dialog.dismiss();
            a.startActivity(new Intent(a, AnimaActivity.class));
        });
        if (save != null) save.setOnClickListener(v -> {
            dialog.dismiss();
            saveCopy(a);
        });
    }

    private static TextView bodyButton(LinearLayout box, int label) {
        Context c = box.getContext();
        float d = c.getResources().getDisplayMetrics().density;
        int accent = ThemePrefs.accentColor();
        TextView t = new TextView(c);
        t.setText(label);
        t.setTextColor(accent);
        t.setTextSize(15);
        t.setTypeface(null, Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(22 * d);
        pill.setStroke(Math.max(2, (int) d), accent);
        t.setBackground(pill);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (44 * d));
        lp.topMargin = (int) (8 * d);
        box.addView(t, lp);
        return t;
    }

    /** Copia il video della Home in Movies/Oxydian: cosi' si vede in Galleria e si puo' mandare a qualcuno. */
    private static void saveCopy(Activity a) {
        new Thread(() -> {
            ContentResolver resolver = a.getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME,
                    "sfondo_" + new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(new Date()) + ".mp4");
            values.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Oxydian");
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri copy = null;
            boolean ok = false;
            try {
                copy = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
                try (InputStream in = new FileInputStream(VideoWallpaperService.videoFile(a));
                     OutputStream out = resolver.openOutputStream(copy)) {
                    copy(in, out);
                }
                values.clear();
                values.put(MediaStore.MediaColumns.IS_PENDING, 0);
                resolver.update(copy, values, null, null);
                ok = true;
            } catch (Throwable t) {
                Log.w("OxyTheme", "video wallpaper save: " + t);
                if (copy != null) resolver.delete(copy, null, null);
            }
            final int message = ok ? R.string.video_wallpaper_saved : R.string.video_wallpaper_save_error;
            new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(a, message, Toast.LENGTH_LONG).show());
        }).start();
    }

    /** Copia il video nell'app (il file scelto puo' sparire) e apre la schermata di sistema che lo mette sulla Home. */
    static void onPicked(Activity a, Uri uri, Runnable changed) {
        final boolean was = active(a);
        new Thread(() -> {
            boolean ok = false;
            File target = VideoWallpaperService.videoFile(a);
            File tmp = new File(target.getPath() + ".tmp");
            try (InputStream in = a.getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(tmp)) {
                copy(in, out);
                ok = tmp.length() > 0 && tmp.renameTo(target);
            } catch (Throwable t) {
                Log.w("OxyTheme", "video wallpaper copy: " + t);
            }
            if (ok && !was) keepPrevious(a);
            deliver(a, ok, was, changed);
        }).start();
    }

    /** Il video e' al suo posto (ok): la prima volta apre la schermata di sistema che lo mette sulla Home. */
    static void deliver(Activity a, boolean ok, boolean was, Runnable changed) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (a.isFinishing()) return;
            if (!ok) {
                Toast.makeText(a, R.string.video_wallpaper_error, Toast.LENGTH_LONG).show();
            } else if (was) {
                Toast.makeText(a, R.string.video_wallpaper_changed, Toast.LENGTH_LONG).show();
            } else {
                try {
                    a.startActivity(new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                                    new ComponentName(a, VideoWallpaperService.class)));
                } catch (Throwable t) {
                    Toast.makeText(a, R.string.video_wallpaper_error, Toast.LENGTH_LONG).show();
                }
            }
            changed.run();
        });
    }

    /** Salva l'immagine fissa di adesso (con root: l'app da sola non puo' leggerla). */
    static void keepPrevious(Context c) {
        try {
            if (WallpaperManager.getInstance(c).getWallpaperInfo() != null) return;   // era gia' uno sfondo animato
            File f = VideoWallpaperService.previousFile(c);
            f.createNewFile();   // creato dall'app: resta suo, root lo riempie soltanto
            int user = android.os.Process.myUid() / 100000;
            Shell.cmd("cat /data/system/users/" + user + "/wallpaper_orig > '" + f.getAbsolutePath() + "'").exec();
        } catch (Throwable t) {
            Log.w("OxyTheme", "video wallpaper backup: " + t);
        }
    }

    private static void remove(Activity a, Runnable changed) {
        new Thread(() -> {
            boolean ok = false;
            try {
                WallpaperManager wm = WallpaperManager.getInstance(a);
                File f = VideoWallpaperService.previousFile(a);
                if (f.isFile() && f.length() > 0) {
                    try (InputStream in = new FileInputStream(f)) {
                        wm.setStream(in, null, true, WallpaperManager.FLAG_SYSTEM);
                    }
                } else {
                    wm.clear(WallpaperManager.FLAG_SYSTEM);
                }
                ok = true;
            } catch (Throwable t) {
                Log.w("OxyTheme", "video wallpaper remove: " + t);
            }
            final boolean done = ok;
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (a.isFinishing()) return;
                Toast.makeText(a, done ? R.string.video_wallpaper_removed : R.string.video_wallpaper_error, Toast.LENGTH_LONG).show();
                changed.run();
            }, 600);
        }).start();
    }

    private static void copy(InputStream in, OutputStream out) throws java.io.IOException {
        byte[] buf = new byte[65536];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
    }
}
