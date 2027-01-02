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
import android.os.Build;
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
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

import it.tugaia56.oxydiantheme.R;
import it.tugaia56.oxydiantheme.utils.ThemePrefs;
import it.tugaia56.oxydiantheme.utils.VideoLockWallpaperService;
import it.tugaia56.oxydiantheme.utils.WallpaperTool;
import it.tugaia56.oxydiantheme.utils.VideoWallpaperService;

/** "Sfondo video": scelta del video e del posto (Home, blocco o tutti e due) e ritorno allo sfondo di prima. */
final class VideoWallpaperDialog {
    private VideoWallpaperDialog() {}

    static final int HOME = WallpaperManager.FLAG_SYSTEM;
    static final int LOCK = WallpaperManager.FLAG_LOCK;
    private static final String PREFS = "video_wallpaper";

    /** Il video sul blocco esiste da Android 14. */
    private static boolean lockSupported() {
        return Build.VERSION.SDK_INT >= 34;
    }

    /** La schermata di blocco non ha uno sfondo suo: mostra quello della Home. */
    private static boolean lockFollowsHome(Context c) {
        return lockSupported() && WallpaperManager.getInstance(c).getWallpaperId(LOCK) < 0;
    }

    /** Lo sfondo animato che sta in quel posto, null se li' c'e' un'immagine fissa. */
    private static ComponentName live(Context c, int place) {
        try {
            WallpaperManager wm = WallpaperManager.getInstance(c);
            WallpaperInfo info = lockSupported()
                    ? wm.getWallpaperInfo(place == LOCK && lockFollowsHome(c) ? HOME : place)
                    : place == HOME ? wm.getWallpaperInfo() : null;
            return info == null ? null : info.getComponent();
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean ours(Context c, int place) {
        ComponentName n = live(c, place);
        return n != null && c.getPackageName().equals(n.getPackageName());
    }

    /** Dove c'e' il nostro video: HOME, LOCK, tutti e due (HOME | LOCK) o niente (0). */
    static int places(Context c) {
        return (ours(c, HOME) ? HOME : 0) | (ours(c, LOCK) ? LOCK : 0);
    }

    static boolean active(Context c) {
        return places(c) != 0;
    }

    private static ComponentName service(Context c, int place) {
        return new ComponentName(c, place == LOCK ? VideoLockWallpaperService.class : VideoWallpaperService.class);
    }

    private static File videoOf(Context c, int place) {
        return place == LOCK ? VideoWallpaperService.lockVideoFile(c) : VideoWallpaperService.videoFile(c);
    }

    private static File previousOf(Context c, int place) {
        return place == LOCK ? VideoWallpaperService.lockPreviousFile(c) : VideoWallpaperService.previousFile(c);
    }

    static void show(Activity a, Runnable pick, Runnable changed) {
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(a)
                .setTitle(R.string.video_wallpaper)
                .setMessage(R.string.video_wallpaper_message)
                .setPositiveButton(R.string.video_wallpaper_pick, (d, w) -> pick.run())
                .setNegativeButton(R.string.legend_close, null);
        final int where = places(a);
        if (where != 0) b.setNeutralButton(R.string.video_wallpaper_remove, (d, w) -> {
            if (where == (HOME | LOCK)) askPlace(a, R.string.video_where_remove, p -> remove(a, p, changed));
            else remove(a, where, changed);
        });
        // "Anima foto" e "Salva video" stanno nel corpo della finestra: i tre tasti in basso sono gia' occupati
        LinearLayout box = body(a);
        TextView photo = bodyButton(box, R.string.anima_title);
        TextView save = where != 0 || VideoWallpaperService.videoFile(a).length() > 0
                ? bodyButton(box, R.string.video_wallpaper_save) : null;
        b.setView(box);
        AlertDialog dialog = Dialogs.show(a, b);
        photo.setOnClickListener(v -> {
            dialog.dismiss();
            a.startActivity(new Intent(a, AnimaActivity.class));
        });
        if (save != null) save.setOnClickListener(v -> {
            dialog.dismiss();
            saveCopies(a);
        });
    }

    /** Chiede dove: Home, schermata di blocco o tutte e due. Chiudendo la finestra non succede niente. */
    static void askPlace(Activity a, int title, IntConsumer chosen) {
        if (!lockSupported()) {
            chosen.accept(HOME);
            return;
        }
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(a)
                .setTitle(title)
                .setNegativeButton(android.R.string.cancel, null);
        LinearLayout box = body(a);
        TextView[] buttons = {bodyButton(box, R.string.video_home), bodyButton(box, R.string.video_lock),
                bodyButton(box, R.string.video_both)};
        int[] places = {HOME, LOCK, HOME | LOCK};
        b.setView(box);
        AlertDialog dialog = Dialogs.show(a, b);
        for (int i = 0; i < buttons.length; i++) {
            final int place = places[i];
            buttons[i].setOnClickListener(v -> {
                dialog.dismiss();
                chosen.accept(place);
            });
        }
    }

    private static LinearLayout body(Context c) {
        float d = c.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (24 * d), (int) (8 * d), (int) (24 * d), 0);
        return box;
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

    /** Copia in Movies/Oxydian i video in uso: cosi' si vedono in Galleria e si possono mandare a qualcuno. */
    private static void saveCopies(Activity a) {
        new Thread(() -> {
            List<File> videos = new ArrayList<>();
            int where = places(a);
            File home = VideoWallpaperService.videoFile(a), lock = VideoWallpaperService.lockVideoFile(a);
            if (((where & HOME) != 0 || where == 0) && home.length() > 0) videos.add(home);
            if ((where & LOCK) != 0 && !lockFollowsHome(a) && lock.length() > 0
                    && (videos.isEmpty() || !same(home, lock))) videos.add(lock);
            boolean ok = !videos.isEmpty();
            String now = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(new Date());
            for (File video : videos) ok &= saveCopy(a, video, (video.equals(lock) ? "sfondo_blocco_" : "sfondo_") + now + ".mp4");
            final int message = ok ? R.string.video_wallpaper_saved : R.string.video_wallpaper_save_error;
            new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(a, message, Toast.LENGTH_LONG).show());
        }).start();
    }

    private static boolean saveCopy(Context c, File video, String name) {
        ContentResolver resolver = c.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Oxydian");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri copy = null;
        try {
            copy = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
            try (InputStream in = new FileInputStream(video);
                 OutputStream out = resolver.openOutputStream(copy)) {
                copy(in, out);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(copy, values, null, null);
            return true;
        } catch (Throwable t) {
            Log.w("OxyTheme", "video wallpaper save: " + t);
            if (copy != null) resolver.delete(copy, null, null);
            return false;
        }
    }

    private static boolean same(File a, File b) {
        if (a.length() != b.length()) return false;
        try (InputStream x = new java.io.BufferedInputStream(new FileInputStream(a));
             InputStream y = new java.io.BufferedInputStream(new FileInputStream(b))) {
            for (int n; (n = x.read()) >= 0; ) if (n != y.read()) return false;
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Video scelto dal selettore di file: prima si chiede dove, poi si copia nell'app (il file scelto puo' sparire). */
    static void onPicked(Activity a, Uri uri, Runnable changed) {
        askPlace(a, R.string.video_where, places -> new Thread(() -> {
            boolean ok = false;
            File tmp = new File(a.getFilesDir(), "sfondo_nuovo.tmp");
            try (InputStream in = a.getContentResolver().openInputStream(uri);
                 OutputStream out = new FileOutputStream(tmp)) {
                copy(in, out);
                ok = tmp.length() > 0;
            } catch (Throwable t) {
                Log.w("OxyTheme", "video wallpaper copy: " + t);
            }
            ComponentName pending = ok ? apply(a, tmp, places) : null;
            tmp.delete();
            deliver(a, ok, pending, changed);
        }).start());
    }

    /**
     * Mette il video nei posti scelti. Fuori dal thread dello schermo. Torna null se e' tutto a posto, altrimenti lo
     * sfondo animato che non si e' potuto impostare da soli: lo si mette dalla schermata di sistema.
     */
    static ComponentName apply(Context c, File video, int places) {
        if (places == HOME) {
            splitShared(c);
            if (lockFollowsHome(c)) keepPrevious(c, LOCK);   // serve se il sistema trascina il blocco insieme alla Home
        }
        boolean lockWasOurs = ours(c, LOCK);
        ComponentName pending = null;
        for (int place : new int[]{LOCK, HOME}) {
            if ((places & place) == 0) continue;
            keepPrevious(c, place);
            if (!install(video, videoOf(c, place))) return service(c, place);
            ComponentName target = service(c, place);
            boolean already = target.equals(live(c, place)) && !(place == LOCK && lockFollowsHome(c));
            if (already) continue;
            if (!lockSupported() || !WallpaperTool.set(c, target, place)) pending = target;
        }
        // scelta solo la Home: il blocco deve restare com'era
        if (places == HOME && !lockWasOurs && ours(c, LOCK)) restore(c, LOCK);
        return pending;
    }

    /** Se il blocco mostra il video della Home, gli da' un video suo uguale: cambiando la Home non cambia con lei. */
    private static void splitShared(Context c) {
        if (!lockFollowsHome(c) || !ours(c, HOME)) return;
        File previous = VideoWallpaperService.previousFile(c);
        if (previous.length() > 0) install(previous, VideoWallpaperService.lockPreviousFile(c));
        if (install(VideoWallpaperService.videoFile(c), VideoWallpaperService.lockVideoFile(c))) {
            WallpaperTool.set(c, service(c, LOCK), LOCK);
        }
    }

    private static boolean install(File from, File to) {
        File tmp = new File(to.getPath() + ".tmp");
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(tmp)) {
            copy(in, out);
        } catch (Throwable t) {
            Log.w("OxyTheme", "video wallpaper copy: " + t);
            return false;
        }
        return tmp.renameTo(to);
    }

    /** Dopo apply(): avvisa, oppure apre la schermata di sistema se da soli non si e' riusciti. */
    static void deliver(Activity a, boolean ok, ComponentName pending, Runnable changed) {
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (a.isFinishing()) return;
            if (!ok) {
                Toast.makeText(a, R.string.video_wallpaper_error, Toast.LENGTH_LONG).show();
            } else if (pending == null) {
                Toast.makeText(a, R.string.video_wallpaper_changed, Toast.LENGTH_LONG).show();
            } else {
                try {
                    a.startActivity(new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, pending));
                } catch (Throwable t) {
                    Toast.makeText(a, R.string.video_wallpaper_error, Toast.LENGTH_LONG).show();
                }
            }
            changed.run();
        }, 600);
    }

    /**
     * Ricorda quello che c'e' adesso in quel posto, per "Togli": il nome dello sfondo animato, oppure una copia
     * dell'immagine fissa (con root: l'app da sola non puo' leggerla). Se c'e' gia' il nostro video non cambia niente.
     */
    static void keepPrevious(Context c, int place) {
        try {
            if (ours(c, place)) return;
            String key = "prima_" + place;
            File f = previousOf(c, place);
            f.delete();
            ComponentName other = live(c, place);
            if (other != null) {
                c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(key, other.flattenToString()).apply();
                return;
            }
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(key).apply();
            f.createNewFile();   // creato dall'app: resta suo, root lo riempie soltanto
            int user = android.os.Process.myUid() / 100000;
            String name = place == LOCK && !lockFollowsHome(c) ? "wallpaper_lock_orig" : "wallpaper_orig";
            Shell.cmd("cat /data/system/users/" + user + "/" + name + " > '" + f.getAbsolutePath() + "'").exec();
        } catch (Throwable t) {
            Log.w("OxyTheme", "video wallpaper backup: " + t);
        }
    }

    /** Rimette in quel posto quello che c'era prima del video. */
    private static boolean restore(Context c, int place) {
        try {
            WallpaperManager wm = WallpaperManager.getInstance(c);
            String other = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("prima_" + place, null);
            if (other != null) return WallpaperTool.set(c, ComponentName.unflattenFromString(other), place);
            File f = previousOf(c, place);
            if (!f.exists() && place == LOCK) f = VideoWallpaperService.previousFile(c);   // blocco che seguiva la Home
            if (f.length() > 0) {
                try (InputStream in = new FileInputStream(f)) {
                    wm.setStream(in, null, true, place);
                }
            } else {
                wm.clear(place);
            }
            return true;
        } catch (Throwable t) {
            Log.w("OxyTheme", "video wallpaper remove: " + t);
            return false;
        }
    }

    private static void remove(Activity a, int places, Runnable changed) {
        new Thread(() -> {
            if (places == HOME) splitShared(a);
            boolean ok = true;
            for (int place : new int[]{HOME, LOCK}) if ((places & place) != 0) ok &= restore(a, place);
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
