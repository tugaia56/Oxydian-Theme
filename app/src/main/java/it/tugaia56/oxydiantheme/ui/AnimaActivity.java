package it.tugaia56.oxydiantheme.ui;

import android.content.ComponentName;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorSpace;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.util.Size;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.topjohnwu.superuser.Shell;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

import it.tugaia56.oxydiantheme.R;
import it.tugaia56.oxydiantheme.anim.AnimExporter;
import it.tugaia56.oxydiantheme.anim.AnimRenderer;
import it.tugaia56.oxydiantheme.anim.AnimScene;
import it.tugaia56.oxydiantheme.utils.ThemePrefs;
import it.tugaia56.oxydiantheme.utils.VideoWallpaperService;

/** "Anima foto": si sceglie una foto, si dice col dito cosa si muove e il risultato va sulla Home come sfondo video. */
public class AnimaActivity extends AppCompatActivity {

    private static final int SPIN = 0, FLOW = 1, LIGHTS = 2, EFFECTS = 3, UNDO_MAX = 20;
    private static final int[] FX_FLAGS = {AnimScene.FOG, AnimScene.SNOW, AnimScene.RAIN, AnimScene.VINTAGE, AnimScene.STARS};
    private static final int[] FX_NAMES = {R.string.anima_fx_fog, R.string.anima_fx_snow, R.string.anima_fx_rain,
            R.string.anima_fx_vintage, R.string.anima_fx_stars};
    private static final float ZOOM_MAX = 6f;
    private static final float[] WHOLE = {0f, 0f, 1f};
    /** Parte di foto inquadrata: angolo in alto a sinistra (da 0 a 1) e ingrandimento. Si sostituisce intero, mai modificato. */
    private volatile float[] mView = WHOLE;

    private AnimScene mScene;
    private int mBase = 1080;   // larghezza di uno schermo in pixel del video: le grandezze si misurano su questa
    private volatile Bitmap mPhoto;
    private volatile boolean mPhotoDirty;

    private GLSurfaceView mGl;
    private MarkerView mMarkers;
    private AspectFrame mFrame;
    private TextView mEmpty, mTip, mPreviewHint;
    private final TextView[] mTools = new TextView[4];
    private final TextView[] mFx = new TextView[FX_FLAGS.length];
    private LinearLayout mFxBox, mRemoval;
    private SeekBar mSize, mSpeed;
    private TextView mRemoveOne, mRemoveAll;
    private final ArrayList<View> mControls = new ArrayList<>();
    private OnBackPressedCallback mLeavePreview;

    private int mTool = SPIN;
    private final int[] mSizeProgress = {36, 40, 30};
    private int mSpinSpeed = 0;
    private AnimScene.Spin mSpin;     // cerchio scelto
    private AnimScene.Light mLight;   // luce scelta
    private boolean mSliderFromCode, mPreview, mBusy;
    private final ArrayDeque<State> mUndo = new ArrayDeque<>();

    private static final class State {
        final ArrayList<AnimScene.Spin> spins = new ArrayList<>();
        final ArrayList<AnimScene.Light> lights = new ArrayList<>();
        byte[] flow;
        int fx;
    }

    private final ActivityResultLauncher<String[]> mPick =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) pick(uri);
            });

    private float mDp;

    private int dp(int v) { return (int) (v * mDp); }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mDp = getResources().getDisplayMetrics().density;
        build();
        mLeavePreview = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() { preview(false); }
        };
        getOnBackPressedDispatcher().addCallback(this, mLeavePreview);
        tool(SPIN);
        load();
    }

    // ── Schermata ────────────────────────────────────────────────────────────

    private void build() {
        int accent = ThemePrefs.accentColor();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getColor(R.color.bg));
        root.setFitsSystemWindows(true);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(8), dp(4), dp(14), dp(4));
        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_back);
        back.setImageTintList(ColorStateList.valueOf(accent));
        back.setBackground(null);
        back.setContentDescription(getString(R.string.btn_back));
        back.setOnClickListener(v -> finish());
        head.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView title = text(getString(R.string.anima_title), 22, getColor(R.color.text));
        title.setTypeface(null, Typeface.BOLD);
        title.setPadding(dp(8), 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView choose = pill(R.string.anima_pick, false, () -> mPick.launch(new String[]{"image/*"}));
        head.addView(choose, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        root.addView(head);
        mControls.add(head);

        FrameLayout stage = new FrameLayout(this);
        mFrame = new AspectFrame(this);
        mGl = new GLSurfaceView(this);
        mGl.setEGLContextClientVersion(2);
        mGl.setRenderer(new Painter());
        mFrame.addView(mGl);
        mMarkers = new MarkerView(this);
        mFrame.addView(mMarkers);
        stage.addView(mFrame, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        mEmpty = text(getString(R.string.anima_no_photo), 16, getColor(R.color.text_dim));
        mEmpty.setGravity(Gravity.CENTER);
        stage.addView(mEmpty, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mPreviewHint = text(getString(R.string.anima_preview_exit), 14, 0xFFFFFFFF);
        mPreviewHint.setShadowLayer(8f, 0f, 0f, 0xFF000000);
        mPreviewHint.setVisibility(View.GONE);
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hintLp.bottomMargin = dp(24);
        stage.addView(mPreviewHint, hintLp);
        root.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout tools = new LinearLayout(this);
        tools.setPadding(dp(10), dp(8), dp(10), 0);
        int[][] names = {{R.string.anima_spin, R.string.anima_spin_hint}, {R.string.anima_flow, R.string.anima_flow_hint},
                {R.string.anima_lights, R.string.anima_lights_hint}, {R.string.anima_fx, R.string.anima_fx_hint}};
        for (int i = 0; i < mTools.length; i++) {
            final int which = i;
            TextView t = text("", 15, getColor(R.color.text));
            t.setGravity(Gravity.CENTER);
            android.text.SpannableString label = new android.text.SpannableString(getString(names[i][0]) + "\n" + getString(names[i][1]));
            int cut = getString(names[i][0]).length();
            label.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, cut, 0);
            label.setSpan(new android.text.style.RelativeSizeSpan(0.75f), cut, label.length(), 0);
            t.setText(label);
            t.setOnClickListener(v -> tool(which));
            mTools[i] = t;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(56), 1f);
            lp.setMargins(dp(3), 0, dp(3), 0);
            tools.addView(t, lp);
        }
        root.addView(tools);
        mControls.add(tools);

        mTip = text("", 13, getColor(R.color.text_dim));
        mTip.setGravity(Gravity.CENTER);
        mTip.setPadding(dp(14), dp(8), dp(14), dp(2));
        root.addView(mTip);
        mControls.add(mTip);

        mSize = slider(root, R.string.anima_size, 100, this::sizeChanged);
        mSpeed = slider(root, R.string.anima_speed, AnimScene.SPEEDS - 1, this::speedChanged);

        mFxBox = new LinearLayout(this);
        mFxBox.setOrientation(LinearLayout.VERTICAL);
        mFxBox.setPadding(dp(10), dp(4), dp(10), 0);
        LinearLayout line = null;
        for (int i = 0; i < FX_FLAGS.length; i++) {
            final int flag = FX_FLAGS[i];
            if (i == 0 || i == 3) {   // tre sopra, due sotto
                line = new LinearLayout(this);
                line.setPadding(0, dp(4), 0, dp(4));
                mFxBox.addView(line);
            }
            mFx[i] = pill(FX_NAMES[i], false, () -> toggleEffect(flag));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            lp.setMargins(dp(4), 0, dp(4), 0);
            line.addView(mFx[i], lp);
        }
        root.addView(mFxBox);
        mControls.add(mFxBox);

        LinearLayout removal = mRemoval = new LinearLayout(this);
        removal.setPadding(dp(10), dp(4), dp(10), 0);
        mRemoveOne = pill(R.string.anima_remove_light_one, false, this::removeOne);
        mRemoveAll = pill(R.string.anima_remove_light_all, false, this::removeAll);
        for (TextView v : new TextView[]{mRemoveOne, mRemoveAll}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(38), 1f);
            lp.setMargins(dp(4), 0, dp(4), 0);
            removal.addView(v, lp);
        }
        root.addView(removal);
        mControls.add(removal);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setPadding(dp(10), dp(8), dp(10), dp(12));
        TextView[] b = {pill(R.string.anima_undo, false, this::undo), pill(R.string.anima_preview, false, () -> preview(true)),
                pill(R.string.anima_home, true, this::toHome)};
        for (TextView v : b) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(46), 1f);
            lp.setMargins(dp(4), 0, dp(4), 0);
            buttons.addView(v, lp);
        }
        root.addView(buttons);
        mControls.add(buttons);
        setContentView(root);
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private GradientDrawable shape(int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(22));
        g.setColor(fill);
        g.setStroke(Math.max(2, dp(1)), ThemePrefs.accentColor());
        return g;
    }

    private TextView pill(int label, boolean full, Runnable onClick) {
        int accent = ThemePrefs.accentColor();
        TextView t = text(getString(label), 15, full ? getColor(R.color.bg) | 0xFF000000 : accent);
        t.setTypeface(null, Typeface.BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setBackground(shape(full ? accent : 0));
        t.setOnClickListener(v -> onClick.run());
        return t;
    }

    private interface SliderListener {
        void changed(int progress);
    }

    private SeekBar slider(LinearLayout root, int label, int max, SliderListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(6), dp(6), dp(6));
        row.addView(text(getString(label), 14, getColor(R.color.text)), new LinearLayout.LayoutParams(dp(92), ViewGroup.LayoutParams.WRAP_CONTENT));
        SeekBar bar = new SeekBar(this);
        bar.setMax(max);
        ColorStateList accent = ColorStateList.valueOf(ThemePrefs.accentColor());
        bar.setProgressTintList(accent);
        bar.setThumbTintList(accent);
        bar.setProgressBackgroundTintList(accent);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                if (!mSliderFromCode) listener.changed(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        row.addView(bar, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(row);
        mControls.add(row);
        return bar;
    }

    private void tool(int which) {
        mTool = which;
        int accent = ThemePrefs.accentColor();
        for (int i = 0; i < mTools.length; i++) {
            mTools[i].setBackground(shape(i == which ? (accent & 0x00FFFFFF) | 0x33000000 : 0));
            mTools[i].setTextColor(i == which ? accent : getColor(R.color.text));
        }
        mTip.setText(getString(which == SPIN ? R.string.anima_tip_spin : which == FLOW ? R.string.anima_tip_flow
                : which == LIGHTS ? R.string.anima_tip_lights : R.string.anima_tip_fx)
                + "\n" + getString(R.string.anima_tip_zoom));
        mRemoveOne.setVisibility(which == FLOW ? View.GONE : View.VISIBLE);   // lo scorrimento non ha pezzi singoli
        mRemoveOne.setText(which == SPIN ? R.string.anima_remove_spin_one : R.string.anima_remove_light_one);
        mRemoveAll.setText(which == SPIN ? R.string.anima_remove_spin_all
                : which == FLOW ? R.string.anima_remove_flow : R.string.anima_remove_light_all);
        int sliders = which == EFFECTS ? View.GONE : View.VISIBLE;
        ((View) mSize.getParent()).setVisibility(sliders);
        ((View) mSpeed.getParent()).setVisibility(sliders);
        mRemoval.setVisibility(sliders);
        mFxBox.setVisibility(which == EFFECTS ? View.VISIBLE : View.GONE);
        showEffects();
        showSliders();
        mMarkers.refreshFlow();
    }

    private void showEffects() {
        int accent = ThemePrefs.accentColor(), fx = mScene != null ? mScene.fx : 0;
        for (int i = 0; i < mFx.length; i++) {
            boolean on = (fx & FX_FLAGS[i]) != 0;
            mFx[i].setBackground(shape(on ? accent : 0));
            mFx[i].setTextColor(on ? getColor(R.color.bg) | 0xFF000000 : accent);
        }
    }

    private void toggleEffect(int flag) {
        if (mScene == null) return;
        remember(snapshot());
        synchronized (mScene) {
            mScene.fx ^= flag;
        }
        showEffects();
    }

    private void showSliders() {
        if (mTool == EFFECTS) return;
        mSliderFromCode = true;
        mSize.setProgress(mSizeProgress[mTool]);
        int speed = 0;
        if (mTool == SPIN) speed = mSpin != null ? mSpin.speed : mSpinSpeed;
        else if (mScene != null) speed = mTool == FLOW ? mScene.flowSpeed : mScene.lightSpeed;
        mSpeed.setProgress(speed);
        mSliderFromCode = false;
    }

    private float sizePx(int tool) {
        float p = mSizeProgress[tool] / 100f;
        if (tool == SPIN) return (0.04f + 0.31f * p) * mBase;
        if (tool == FLOW) return (0.03f + 0.17f * p) * mBase;
        return (0.008f + 0.06f * p) * mBase;
    }

    private void sizeChanged(int progress) {
        mSizeProgress[mTool] = progress;
        if (mScene == null) return;
        synchronized (mScene) {
            if (mTool == SPIN && mSpin != null) mSpin.r = sizePx(SPIN);
            if (mTool == LIGHTS && mLight != null) mLight.r = sizePx(LIGHTS);
        }
        mMarkers.invalidate();
    }

    private void speedChanged(int progress) {
        if (mTool == SPIN) mSpinSpeed = progress;
        if (mScene == null) return;
        synchronized (mScene) {
            if (mTool == SPIN && mSpin != null) mSpin.speed = progress;
            if (mTool == FLOW) mScene.flowSpeed = progress;
            if (mTool == LIGHTS) mScene.lightSpeed = progress;
        }
    }

    private void preview(boolean on) {
        if (on && mScene == null) return;
        mPreview = on;
        mLeavePreview.setEnabled(on);
        for (View v : mControls) v.setVisibility(on ? View.GONE : View.VISIBLE);
        if (!on) tool(mTool);   // rimette nascosto quello che in questo strumento non c'e'

        mPreviewHint.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) mPreviewHint.postDelayed(() -> mPreviewHint.setVisibility(View.GONE), 2500);
        mMarkers.invalidate();
    }

    // ── Annulla ──────────────────────────────────────────────────────────────

    private State snapshot() {
        State s = new State();
        for (AnimScene.Spin p : mScene.spins) s.spins.add(new AnimScene.Spin(p.x, p.y, p.r, p.speed));
        for (AnimScene.Light l : mScene.lights) s.lights.add(new AnimScene.Light(l.x, l.y, l.r));
        s.flow = mScene.flow;
        s.fx = mScene.fx;
        return s;
    }

    private void remember(State s) {
        mUndo.push(s);
        while (mUndo.size() > UNDO_MAX) mUndo.removeLast();
    }

    private void undo() {
        if (mScene == null || mUndo.isEmpty()) return;
        State s = mUndo.pop();
        synchronized (mScene) {
            mScene.spins = s.spins;
            mScene.lights = s.lights;
            mScene.flow = s.flow;
            mScene.fx = s.fx;
            mScene.flowVersion++;
        }
        mSpin = null;
        mLight = null;
        showEffects();
        showSliders();
        mMarkers.refreshFlow();
    }

    // ── Togli ────────────────────────────────────────────────────────────────

    private void removeOne() {
        if (mScene == null) return;
        Object chosen = mTool == SPIN ? mSpin : mLight;
        if (chosen == null) {
            Toast.makeText(this, R.string.anima_remove_pick, Toast.LENGTH_SHORT).show();
            return;
        }
        remember(snapshot());
        synchronized (mScene) {
            if (mTool == SPIN) mScene.spins.remove(mSpin);
            else mScene.lights.remove(mLight);
        }
        removed();
    }

    private void removeAll() {
        if (mScene == null) return;
        if (mTool == SPIN ? mScene.spins.isEmpty() : mTool == LIGHTS ? mScene.lights.isEmpty() : !mScene.hasFlow()) return;
        remember(snapshot());
        synchronized (mScene) {
            if (mTool == SPIN) mScene.spins.clear();
            else if (mTool == LIGHTS) mScene.lights.clear();
            else mScene.clearFlow();
        }
        removed();
    }

    private void removed() {
        mSpin = null;
        mLight = null;
        showSliders();
        mMarkers.refreshFlow();
    }

    // ── Foto e salvataggio ───────────────────────────────────────────────────

    private File photoFile() { return new File(getFilesDir(), "anima_foto.jpg"); }

    private File sceneFile() { return new File(getFilesDir(), "anima.bin"); }

    /** Misura di uno schermo nel video: largo al massimo 1080 e alto un multiplo di 8. */
    private Size screenSize() {
        android.graphics.Rect r = getWindowManager().getMaximumWindowMetrics().getBounds();
        int w = Math.min(r.width(), r.height()), h = Math.max(r.width(), r.height());
        int vw = Math.min(1080, w) & ~1;
        return new Size(vw, Math.round(h * (float) vw / w / 8f) * 8);
    }

    /** Una foto piu' larga dello schermo resta larga (fino a due schermi): sulla Home scorre con le pagine. */
    private static Size videoSize(Size screen, Size photo) {
        int w = Math.round(screen.getHeight() * (float) photo.getWidth() / photo.getHeight() / 8f) * 8;
        w = Math.max(screen.getWidth(), Math.min(screen.getWidth() * 2 & ~7, w));
        return new Size(w - screen.getWidth() < 48 ? screen.getWidth() : w, screen.getHeight());
    }

    /** La foto ritagliata al centro per riempire tutta l'altezza dello schermo. */
    private Bitmap cover(ImageDecoder.Source source, Size screen) throws java.io.IOException {
        final Size[] out_ = new Size[1];
        Bitmap b = ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
            Size s = info.getSize();
            Size size = out_[0] = videoSize(screen, s);
            float k = Math.max(size.getWidth() / (float) s.getWidth(), size.getHeight() / (float) s.getHeight());
            if (k < 1) decoder.setTargetSize((int) Math.ceil(s.getWidth() * k), (int) Math.ceil(s.getHeight() * k));
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
        });
        Size size = out_[0];
        Bitmap out = Bitmap.createBitmap(size.getWidth(), size.getHeight(), Bitmap.Config.ARGB_8888);
        float k = Math.max(size.getWidth() / (float) b.getWidth(), size.getHeight() / (float) b.getHeight());
        Matrix m = new Matrix();
        m.setScale(k, k);
        m.postTranslate((size.getWidth() - b.getWidth() * k) / 2f, (size.getHeight() - b.getHeight() * k) / 2f);
        new Canvas(out).drawBitmap(b, m, new Paint(Paint.FILTER_BITMAP_FLAG));
        b.recycle();
        return out;
    }

    /** All'apertura: l'ultimo lavoro, altrimenti lo sfondo fisso della Home. */
    private void load() {
        final Size size = screenSize();
        mBase = size.getWidth();
        new Thread(() -> {
            Bitmap photo = null;
            AnimScene scene = null;
            try {
                if (photoFile().isFile()) {
                    Bitmap b = BitmapFactory.decodeFile(photoFile().getPath());
                    if (b != null && b.getHeight() == size.getHeight() && b.getWidth() >= size.getWidth()
                            && b.getWidth() <= size.getWidth() * 2) photo = b;
                }
                if (photo != null && sceneFile().isFile()) {
                    try (DataInputStream in = new DataInputStream(new FileInputStream(sceneFile()))) {
                        scene = AnimScene.read(in, photo.getWidth(), photo.getHeight());
                    }
                }
                // lavoro salvato quando la foto veniva tagliata a uno schermo: si riallarga, senza perdere niente
                File previous = VideoWallpaperService.previousFile(this);
                if (photo != null && photo.getWidth() == size.getWidth() && previous.length() > 0) {
                    Bitmap wide = cover(ImageDecoder.createSource(previous), size);
                    if (wide.getWidth() > photo.getWidth() && centred(wide, photo)) {
                        if (scene != null) scene = scene.widen(wide.getWidth());
                        photo = wide;
                        savePhoto(photo);
                        if (scene != null) write(scene);
                    }
                }
                if (photo == null) {
                    File home = VideoWallpaperService.previousFile(this);
                    if (home.length() == 0) VideoWallpaperDialog.keepPrevious(this, VideoWallpaperDialog.HOME);
                    if (home.length() > 0) {
                        photo = cover(ImageDecoder.createSource(home), size);
                        savePhoto(photo);
                    }
                }
            } catch (Throwable t) {
                Log.w("OxyTheme", "anima load: " + t);
            }
            final Bitmap p = photo;
            final AnimScene s = scene;
            runOnUiThread(() -> {
                if (p != null && mScene == null) show(p, s != null ? s : new AnimScene(p.getWidth(), p.getHeight()));
            });
        }).start();
    }

    /** "narrow" e' il pezzo centrale di "wide"? Confronto a campione. */
    private static boolean centred(Bitmap wide, Bitmap narrow) {
        int dx = (wide.getWidth() - narrow.getWidth()) / 2, total = 0, count = 0;
        for (int y = 20; y < narrow.getHeight(); y += 60) {
            for (int x = 20; x < narrow.getWidth(); x += 60) {
                int a = wide.getPixel(x + dx, y), b = narrow.getPixel(x, y);
                total += Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) + Math.abs(((a >> 8) & 255) - ((b >> 8) & 255))
                        + Math.abs((a & 255) - (b & 255));
                count += 3;
            }
        }
        return total / Math.max(1, count) < 12;
    }

    private void pick(Uri uri) {
        final Size size = screenSize();
        mBase = size.getWidth();
        new Thread(() -> {
            Bitmap photo = null;
            try {
                photo = cover(ImageDecoder.createSource(getContentResolver(), uri), size);
                savePhoto(photo);
                sceneFile().delete();
            } catch (Throwable t) {
                Log.w("OxyTheme", "anima photo: " + t);
            }
            final Bitmap p = photo;
            runOnUiThread(() -> {
                if (p == null) Toast.makeText(this, R.string.anima_photo_error, Toast.LENGTH_LONG).show();
                else show(p, new AnimScene(p.getWidth(), p.getHeight()));
            });
        }).start();
    }

    private void savePhoto(Bitmap photo) throws java.io.IOException {
        try (FileOutputStream out = new FileOutputStream(photoFile())) {
            photo.compress(Bitmap.CompressFormat.JPEG, 95, out);
        }
    }

    private void show(Bitmap photo, AnimScene scene) {
        mScene = scene;
        mPhoto = photo;
        mView = WHOLE;
        mPhotoDirty = true;
        mUndo.clear();
        mSpin = null;
        mLight = null;
        mEmpty.setVisibility(View.GONE);
        mFrame.setAspect(scene.width, scene.height);
        showEffects();
        showSliders();
        mMarkers.refreshFlow();
    }

    private void saveScene() {
        if (mScene != null) write(mScene);
    }

    private void write(AnimScene scene) {
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(sceneFile()))) {
            synchronized (scene) {
                scene.write(out);
            }
        } catch (Throwable t) {
            Log.w("OxyTheme", "anima save: " + t);
        }
    }

    private void toHome() {
        if (mBusy) return;
        if (mScene == null || mScene.isEmpty()) {
            Toast.makeText(this, mScene == null ? R.string.anima_no_photo : R.string.anima_empty, Toast.LENGTH_LONG).show();
            return;
        }
        VideoWallpaperDialog.askPlace(this, R.string.video_where, this::export);
    }

    /** Prepara il video e lo mette nei posti scelti. */
    private void export(int places) {
        if (mBusy || mScene == null) return;
        mBusy = true;
        saveScene();
        final Dialogs.Busy busy = Dialogs.showBusy(this, R.string.anima_working, R.string.anima_working_msg);
        final AnimScene scene = mScene;
        final Bitmap photo = mPhoto;
        mGl.onPause();   // la scheda grafica serve al video
        new Thread(() -> {
            boolean ok = false;
            ComponentName pending = null;
            File tmp = new File(getFilesDir(), "anima_video.tmp");
            try {
                AnimExporter.export(photo, scene, tmp, percent -> busy.update(percent + "%"));
                ok = tmp.length() > 0;
                if (ok) pending = VideoWallpaperDialog.apply(this, tmp, places);
            } catch (Throwable t) {
                Log.w("OxyTheme", "anima video: " + t);
            }
            tmp.delete();
            final boolean done = ok;
            final ComponentName left = pending;
            runOnUiThread(() -> {
                mBusy = false;
                busy.dismissNow();
                mGl.onResume();
                VideoWallpaperDialog.deliver(this, done, left, () -> {});
            });
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (mGl != null && !mBusy) mGl.onResume();
    }

    @Override
    protected void onPause() {
        saveScene();
        if (mGl != null && !mBusy) mGl.onPause();
        super.onPause();
    }

    // ── Anteprima ────────────────────────────────────────────────────────────

    private final class Painter implements GLSurfaceView.Renderer {
        private final AnimRenderer mRenderer = new AnimRenderer();
        private AnimScene mDrawn;

        @Override
        public void onSurfaceCreated(GL10 gl, EGLConfig config) {
            mRenderer.init();
            mDrawn = null;
        }

        @Override
        public void onSurfaceChanged(GL10 gl, int width, int height) {
            GLES20.glViewport(0, 0, width, height);
        }

        @Override
        public void onDrawFrame(GL10 gl) {
            AnimScene scene = mScene;
            Bitmap photo = mPhoto;
            if (scene == null || photo == null) {
                int bg = getColor(R.color.bg);
                GLES20.glClearColor(((bg >> 16) & 255) / 255f, ((bg >> 8) & 255) / 255f, (bg & 255) / 255f, 1f);
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
                return;
            }
            if (mPhotoDirty || mDrawn != scene) {
                mPhotoDirty = false;
                mDrawn = scene;
                mRenderer.setPhoto(photo);
            }
            float[] v = mPreview ? WHOLE : mView;
            mRenderer.setView(v[0], v[1], v[2]);
            long loop = scene.loopSeconds() * 1000L;
            mRenderer.draw(scene, (SystemClock.uptimeMillis() % loop) / (float) loop);
        }
    }

    /** Tiene i figli nelle proporzioni dello schermo, il piu' grandi possibile. */
    private static final class AspectFrame extends FrameLayout {
        private int mW = 9, mH = 20;

        AspectFrame(Context c) { super(c); }

        void setAspect(int w, int h) {
            mW = w;
            mH = h;
            requestLayout();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int maxW = MeasureSpec.getSize(widthSpec), maxH = MeasureSpec.getSize(heightSpec);
            int w = maxW, h = (int) ((long) maxW * mH / mW);
            if (h > maxH) {
                h = maxH;
                w = (int) ((long) maxH * mW / mH);
            }
            super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
        }
    }

    // ── Segni sopra la foto e tocco ──────────────────────────────────────────

    private final class MarkerView extends View {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Bitmap mFlowTint;
        private State mBefore;
        private float mLastX, mLastY, mDirX, mDirY, mGrabX, mGrabY;
        private boolean mDrawing, mMoved, mPushed, mPinching;
        private float mStartSpan, mStartZoom, mAnchorX, mAnchorY;

        MarkerView(Context c) { super(c); }

        /** Le zone che scorrono, velate di bianco (l'accento su un cielo dello stesso colore non si vede). */
        void refreshFlow() {
            if (mScene == null) {
                mFlowTint = null;
            } else {
                int w = AnimScene.FLOW_W, h = mScene.flowH;
                int[] px = new int[w * h];
                byte[] flow = mScene.flow;
                for (int i = 0; i < px.length; i++) px[i] = (((flow[i * 4 + 2] & 255) / 2) << 24) | 0x00FFFFFF;
                if (mFlowTint == null || mFlowTint.getHeight() != h) mFlowTint = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                mFlowTint.setPixels(px, 0, w, 0, 0, w, h);
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            if (mScene == null || mPreview) return;
            float[] v = mView;
            float z = v[2], k = getWidth() / (float) mScene.width * z, ox = v[0] * getWidth() * z, oy = v[1] * getHeight() * z;
            int accent = ThemePrefs.accentColor();
            if (mTool == FLOW && mFlowTint != null) {
                mPaint.setAlpha(255);
                mPaint.setFilterBitmap(true);
                c.drawBitmap(mFlowTint, null, new RectF(-ox, -oy, getWidth() * z - ox, getHeight() * z - oy), mPaint);
            }
            mPaint.setStrokeWidth(dp(2));
            if (mTool == SPIN) {
                for (AnimScene.Spin s : mScene.spins) {
                    float x = s.x * k - ox, y = s.y * k - oy, r = s.r * k;
                    if (s == mSpin) {
                        mPaint.setStyle(Paint.Style.FILL);
                        mPaint.setColor((accent & 0x00FFFFFF) | 0x33000000);
                        c.drawCircle(x, y, r, mPaint);
                    }
                    mPaint.setStyle(Paint.Style.STROKE);
                    mPaint.setColor(0xFFFFFFFF);
                    c.drawCircle(x, y, r, mPaint);
                    float a = r + dp(8);
                    c.drawArc(new RectF(x - a, y - a, x + a, y + a), 200, 140, false, mPaint);
                    // punta della freccia alla fine dell'arco (340 gradi), nel verso del giro
                    double end = Math.toRadians(340);
                    float ex = x + a * (float) Math.cos(end), ey = y + a * (float) Math.sin(end);
                    float tx = -(float) Math.sin(end), ty = (float) Math.cos(end);
                    Path head = new Path();
                    head.moveTo(ex + tx * dp(9), ey + ty * dp(9));
                    head.lineTo(ex - ty * dp(5), ey + tx * dp(5));
                    head.lineTo(ex + ty * dp(5), ey - tx * dp(5));
                    head.close();
                    mPaint.setStyle(Paint.Style.FILL);
                    c.drawPath(head, mPaint);
                    c.drawCircle(x, y, dp(3), mPaint);
                }
            } else if (mTool == LIGHTS) {
                mPaint.setStyle(Paint.Style.STROKE);
                for (AnimScene.Light l : mScene.lights) {
                    float r = Math.max(dp(6), l.r * k), x = l.x * k - ox, y = l.y * k - oy;
                    if (l == mLight) {
                        mPaint.setStyle(Paint.Style.FILL);
                        mPaint.setColor((accent & 0x00FFFFFF) | 0xB3000000);
                        c.drawCircle(x, y, r, mPaint);
                        mPaint.setStyle(Paint.Style.STROKE);
                        mPaint.setColor(0xFFFFFFFF);
                        c.drawCircle(x, y, r + dp(4), mPaint);
                    }
                    mPaint.setColor(0xFFFFFFFF);
                    c.drawCircle(x, y, r, mPaint);
                }
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (mPreview) {
                if (e.getActionMasked() == MotionEvent.ACTION_UP) preview(false);
                return true;
            }
            if (mScene == null) return false;
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                startPinch(e);
                return true;
            }
            if (action == MotionEvent.ACTION_DOWN) mPinching = false;
            if (mPinching) {   // finche' non si alzano tutte le dita non si disegna
                if (action == MotionEvent.ACTION_MOVE && e.getPointerCount() >= 2) pinch(e);
                return true;
            }
            float[] v = mView;
            float k = getWidth() / (float) mScene.width * v[2];
            float x = (e.getX() + v[0] * getWidth() * v[2]) / k, y = (e.getY() + v[1] * getHeight() * v[2]) / k;
            if (action == MotionEvent.ACTION_DOWN) {
                getParent().requestDisallowInterceptTouchEvent(true);
                down(x, y);
            } else if (action == MotionEvent.ACTION_MOVE && mDrawing) {
                move(x, y, k);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                mDrawing = false;
                mBefore = null;
            }
            invalidate();
            return true;
        }

        /** Due dita: si ingrandisce e si sposta la foto. */
        private void startPinch(MotionEvent e) {
            if (!mPinching) {
                // il primo dito, appoggiato un attimo prima, puo' aver gia' messo qualcosa: si rimette com'era
                if (mPushed && e.getEventTime() - e.getDownTime() < 350) undo();
                mPushed = false;
                mDrawing = false;
                mBefore = null;
                mPinching = true;
            }
            float[] v = mView;
            mStartSpan = span(e);
            mStartZoom = v[2];
            mAnchorX = v[0] + (e.getX(0) + e.getX(1)) / 2f / getWidth() / v[2];
            mAnchorY = v[1] + (e.getY(0) + e.getY(1)) / 2f / getHeight() / v[2];
        }

        private void pinch(MotionEvent e) {
            float zoom = Math.max(1f, Math.min(ZOOM_MAX, mStartZoom * span(e) / mStartSpan)), max = 1f - 1f / zoom;
            float x = mAnchorX - (e.getX(0) + e.getX(1)) / 2f / getWidth() / zoom;
            float y = mAnchorY - (e.getY(0) + e.getY(1)) / 2f / getHeight() / zoom;
            mView = new float[]{Math.max(0f, Math.min(max, x)), Math.max(0f, Math.min(max, y)), zoom};
            invalidate();
        }

        private float span(MotionEvent e) {
            return Math.max(1f, (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)));
        }

        private void down(float x, float y) {
            mPushed = false;
            mBefore = snapshot();
            mMoved = false;
            mDrawing = true;
            mLastX = x;
            mLastY = y;
            mDirX = mDirY = 0;
            if (mTool == FLOW) return;
            if (mTool == EFFECTS) {   // gli effetti si scelgono coi tasti, sulla foto non si disegna
                mDrawing = false;
                return;
            }
            synchronized (mScene) {
                if (mTool == SPIN) {
                    mSpin = null;
                    for (AnimScene.Spin s : mScene.spins) {
                        if (Math.hypot(x - s.x, y - s.y) < Math.max(s.r * 0.7f, mBase * 0.05f / mView[2])) mSpin = s;
                    }
                    if (mSpin == null) {
                        if (mScene.spins.size() >= AnimScene.MAX_SPINS) {
                            full();
                            return;
                        }
                        mSpin = new AnimScene.Spin(x, y, sizePx(SPIN), mSpinSpeed);
                        mScene.spins.add(mSpin);
                        keep();
                    } else {
                        mSizeProgress[SPIN] = Math.max(0, Math.min(100, Math.round((mSpin.r / mBase - 0.04f) / 0.31f * 100)));
                    }
                    mGrabX = mSpin.x - x;
                    mGrabY = mSpin.y - y;
                } else {
                    mLight = null;
                    for (AnimScene.Light l : mScene.lights) {
                        if (Math.hypot(x - l.x, y - l.y) < Math.max(l.r * 1.5f, mBase * 0.04f / mView[2])) mLight = l;
                    }
                    if (mLight == null) {
                        if (mScene.lights.size() >= AnimScene.MAX_LIGHTS) {
                            full();
                            return;
                        }
                        mLight = new AnimScene.Light(x, y, sizePx(LIGHTS));
                        mScene.lights.add(mLight);
                        keep();
                    } else {
                        mSizeProgress[LIGHTS] = Math.max(0, Math.min(100, Math.round((mLight.r / mBase - 0.008f) / 0.06f * 100)));
                    }
                    mGrabX = mLight.x - x;
                    mGrabY = mLight.y - y;
                }
            }
            showSliders();
        }

        private void full() {
            mDrawing = false;
            Toast.makeText(AnimaActivity.this, R.string.anima_max, Toast.LENGTH_SHORT).show();
        }

        /** Mette da parte lo stato di prima del gesto, una volta sola. */
        private void keep() {
            if (mBefore != null) {
                remember(mBefore);
                mPushed = true;
            }
            mBefore = null;
        }

        private void move(float x, float y, float k) {
            float dist = (float) Math.hypot(x - mLastX, y - mLastY);
            // un dito fermo trema un po': sotto i pochi punti non e' uno spostamento
            if (dist * k < dp(mTool == FLOW || mMoved ? 3 : 8)) return;
            mMoved = true;
            if (mTool == FLOW) {
                float sx = (x - mLastX) / dist, sy = (y - mLastY) / dist;
                float dx = mDirX * 0.5f + sx * 0.5f, dy = mDirY * 0.5f + sy * 0.5f;
                float len = (float) Math.hypot(dx, dy);
                if (len < 0.01f) { dx = sx; dy = sy; } else { dx /= len; dy /= len; }
                synchronized (mScene) {
                    if (mBefore != null) {
                        mScene.flow = mScene.flow.clone();   // quello di prima resta intatto per "Annulla"
                        keep();
                    }
                    mScene.stroke(mLastX, mLastY, x, y, dx, dy, sizePx(FLOW) / mView[2]);   // ingrandito, il tratto e' piu' fine
                }
                mDirX = dx;
                mDirY = dy;
                mLastX = x;
                mLastY = y;
                refreshFlow();
                return;
            }
            keep();
            synchronized (mScene) {
                if (mTool == SPIN && mSpin != null) {
                    mSpin.x = x + mGrabX;
                    mSpin.y = y + mGrabY;
                } else if (mTool == LIGHTS && mLight != null) {
                    mLight.x = x + mGrabX;
                    mLight.y = y + mGrabY;
                }
            }
        }
    }
}
