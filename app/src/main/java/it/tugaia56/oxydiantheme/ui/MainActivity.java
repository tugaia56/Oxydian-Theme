package it.tugaia56.oxydiantheme.ui;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.topjohnwu.superuser.Shell;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import it.tugaia56.oxydiantheme.R;
import it.tugaia56.oxydiantheme.utils.ModuleSetup;
import it.tugaia56.oxydiantheme.utils.SystemVariant;
import it.tugaia56.oxydiantheme.utils.ThemePrefs;
import it.tugaia56.oxydiantheme.utils.overlay.compiler.ThemeCompiler;

/**
 * Schermata unica: elenco delle app installate per cui c'e' un tema incluso, con un interruttore
 * ciascuna e Applica. Applica compila le selezionate, toglie le altre e (se serve) riaccende.
 */
public class MainActivity extends AppCompatActivity {

    /** Una riga: tema di un'app (cartella APP) oppure un bersaglio Dark Shadow (cartella con sigla). */
    private static class AppEntry {
        final String pkg;
        final String label;
        final String dir;
        final String name;
        final boolean ds;
        final String key;   // chiave delle scelte salvate: il pacchetto, oppure pacchetto#N per le varianti
        final int vid;      // 0 = app normale, da 2 in su = variante
        final String baseLabel;   // nome dell'app senza il nome della variante
        boolean enabled;
        AppEntry(String pkg, String label, boolean enabled) {
            this(pkg, label, "APP", ThemeCompiler.overlayName(pkg), false, enabled, pkg, 0);
        }
        AppEntry(String pkg, String label, String dir, boolean enabled) {
            this(pkg, label, dir, "DS_" + dir, true, enabled, pkg, 0);
        }
        /** Variante di un'app: stesso tema di base, overlay e scelte tutti suoi. */
        AppEntry(String pkg, String label, String baseLabel, int vid, boolean enabled) {
            this(pkg, label, "APP", ThemeCompiler.overlayName(pkg) + "_v" + vid, false, enabled, pkg + "#" + vid, vid, baseLabel);
        }
        private AppEntry(String pkg, String label, String dir, String name, boolean ds, boolean enabled, String key, int vid) {
            this(pkg, label, dir, name, ds, enabled, key, vid, label);
        }
        private AppEntry(String pkg, String label, String dir, String name, boolean ds, boolean enabled, String key, int vid, String baseLabel) {
            this.pkg = pkg; this.label = label; this.dir = dir; this.name = name; this.ds = ds; this.enabled = enabled;
            this.key = key; this.vid = vid; this.baseLabel = baseLabel;
        }
        String overlay() { return ThemeCompiler.namedPackage(name); }
        void saveEnabled() { if (ds) ThemePrefs.setDarkShadowEnabled(pkg, enabled); else ThemePrefs.setAppEnabled(key, enabled); }
        String builtSig() { return ds ? ThemePrefs.getDarkShadowBuilt(pkg) : ThemePrefs.getBuiltSignature(key); }
        void setBuilt(String sig) { if (ds) ThemePrefs.setDarkShadowBuilt(pkg, sig); else ThemePrefs.setBuiltSignature(key, sig); }
        void clearBuilt() { if (ds) ThemePrefs.setDarkShadowBuilt(pkg, ""); else ThemePrefs.clearBuiltSignature(key); }
    }

    /** App che su Android puro non si possono tematizzare (overlay "non valido"). */
    private static final Set<String> PURE_UNSUPPORTED = new HashSet<>(Arrays.asList(
            "com.android.intentresolver", "com.android.server.telecom"));

    /** Bersagli Dark Shadow: pacchetto, cartella negli asset. */
    private static final String[][] DS_TARGETS = {
            {"com.android.settings", "SST"}, {"com.android.systemui", "SUT"}, {"com.android.launcher", "LT"},
            {"com.oneplus.calculator", "CA"}, {"com.oneplus.deskclock", "DC"}, {"com.oneplus.gallery", "GL"},
            {"com.oneplus.oshare", "OS"}, {"com.oplus.apprecover", "AR"}, {"com.oplus.camera", "CM"},
            {"com.oplus.contentportal", "CP"}, {"com.oplus.eyeprotect", "EP"}, {"com.oplus.games", "GA"},
            {"com.oplus.wirelesssettings", "WS"}, {"com.heytap.browser", "BR"},
            {"com.coloros.floatassistant", "FA"}, {"com.coloros.video", "VT"},
            {"android", "SYS"},
    };

    private final List<AppEntry> mApps = new ArrayList<>();
    private final List<AppEntry> mVisible = new ArrayList<>(); // senza "Colori di sistema" (ha la sua scheda)
    private RecyclerView mList;
    private TextView mStatus;
    private android.widget.ImageButton mWarn;
    private int mWarnCount = 0;
    private android.widget.CheckBox mMaster;
    private boolean mSyncMaster;
    private boolean mFabOpen;
    private final androidx.activity.OnBackPressedCallback mFabBack = new androidx.activity.OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() { closeFab(); }
    };
    // stato del lavoro in corso: statico, perche' l'attivita' viene ricreata quando gli overlay cambiano le risorse
    private static boolean mBusy = false;
    private static MainActivity sActivity;
    private static Dialogs.Busy sBusyDialog;
    private static String sBusyText = "";

    // Stato di ogni app, con gli stessi colori di Substratum
    private static final int ST_NONE = 0, ST_ACTIVE = 1, ST_DISABLED = 2, ST_REBOOT = 3, ST_INVALID = 4;
    private final Map<String, Integer> mState = new HashMap<>();

    private final androidx.activity.result.ActivityResultLauncher<String> mBackupSave =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"), uri -> {
                if (uri == null) return;
                Toast.makeText(this, writeBackup(uri) ? R.string.backup_saved : R.string.backup_error, Toast.LENGTH_LONG).show();
            });

    /** Cartella dei backup: si sceglie una volta, poi "Salva backup" scrive li' senza chiedere. */
    private final androidx.activity.result.ActivityResultLauncher<android.net.Uri> mBackupFolderPick =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(), uri -> {
                if (uri == null) return;
                try {
                    getContentResolver().takePersistableUriPermission(uri,
                            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                } catch (Throwable ignored) {}
                ThemePrefs.setBackupFolder(uri.toString());
                refreshCards();
            });

    private boolean writeBackup(android.net.Uri uri) {
        try (java.io.OutputStream out = getContentResolver().openOutputStream(uri)) {
            out.write(ThemePrefs.exportJson().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Salva nella cartella scelta; se non c'e' o non e' piu' disponibile chiede dove salvare. */
    private void saveBackup() {
        String name = ThemePrefs.backupStamp() + "_OxydianTheme-backup.json";
        String tree = ThemePrefs.getBackupFolder();
        if (!tree.isEmpty()) {
            try {
                android.net.Uri t = android.net.Uri.parse(tree);
                android.net.Uri dir = android.provider.DocumentsContract.buildDocumentUriUsingTree(t, android.provider.DocumentsContract.getTreeDocumentId(t));
                android.net.Uri f = android.provider.DocumentsContract.createDocument(getContentResolver(), dir, "application/json", name);
                if (f != null && writeBackup(f)) {
                    Toast.makeText(this, R.string.backup_saved, Toast.LENGTH_LONG).show();
                    return;
                }
            } catch (Throwable ignored) {}
            Toast.makeText(this, R.string.backup_folder_gone, Toast.LENGTH_LONG).show();
        }
        mBackupSave.launch(name);
    }

    /** Toglie solo i backup del Theme (*_OxydianTheme-backup.json) dalla cartella scelta, dopo conferma col numero. */
    private void confirmDeleteBackups() {
        final String tree = ThemePrefs.getBackupFolder();
        if (tree.isEmpty()) {
            Toast.makeText(this, R.string.backup_delete_need_folder, Toast.LENGTH_LONG).show();
            return;
        }
        new Thread(() -> {
            java.util.List<android.net.Uri> found = new java.util.ArrayList<>();
            try {
                android.net.Uri t = android.net.Uri.parse(tree);
                android.net.Uri children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(t,
                        android.provider.DocumentsContract.getTreeDocumentId(t));
                try (android.database.Cursor c = getContentResolver().query(children, new String[]{
                        android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
                    while (c != null && c.moveToNext()) {
                        String name = c.getString(1);
                        if (name != null && name.endsWith("_OxydianTheme-backup.json"))
                            found.add(android.provider.DocumentsContract.buildDocumentUriUsingTree(t, c.getString(0)));
                    }
                }
            } catch (Throwable ignored) {}
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (found.isEmpty()) {
                    Toast.makeText(this, R.string.backup_delete_none, Toast.LENGTH_SHORT).show();
                    return;
                }
                Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setMessage(getString(R.string.backup_delete_confirm, found.size()))
                        .setPositiveButton(R.string.backup_delete_button, (d, w) -> new Thread(() -> {
                            int n = 0;
                            for (android.net.Uri u : found) {
                                try { if (android.provider.DocumentsContract.deleteDocument(getContentResolver(), u)) n++; } catch (Throwable ignored) {}
                            }
                            final int done = n;
                            runOnUiThread(() -> Toast.makeText(this, getString(R.string.backup_delete_done, done), Toast.LENGTH_SHORT).show());
                        }).start())
                        .setNegativeButton(android.R.string.cancel, null));
            });
        }).start();
    }

    private String backupFolderLabel() {
        String tree = ThemePrefs.getBackupFolder();
        if (tree.isEmpty()) return getString(R.string.backup_folder_ask);
        try {
            String id = android.provider.DocumentsContract.getTreeDocumentId(android.net.Uri.parse(tree));
            int c = id.indexOf(':');
            if (c >= 0) {
                String vol = id.substring(0, c), rel = id.substring(c + 1);
                String base = vol.equals("primary") ? "/sdcard" : "/storage/" + vol;
                return rel.isEmpty() ? base : base + "/" + rel;
            }
        } catch (Throwable ignored) {}
        String seg = android.net.Uri.parse(tree).getLastPathSegment();
        return seg == null ? tree : seg;
    }

    private void backupFolderDialog() {
        com.google.android.material.dialog.MaterialAlertDialogBuilder b = new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.card_backup_folder)
                .setMessage(getString(R.string.backup_folder_message, backupFolderLabel()))
                .setPositiveButton(R.string.backup_folder_pick, (d, w) -> mBackupFolderPick.launch(null))
                .setNegativeButton(R.string.legend_close, null);
        if (!ThemePrefs.getBackupFolder().isEmpty())
            b.setNeutralButton(R.string.backup_folder_ask, (d, w) -> { ThemePrefs.setBackupFolder(""); refreshCards(); });
        Dialogs.show(this, b);
    }

    private final androidx.activity.result.ActivityResultLauncher<String[]> mBackupLoad =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.OpenDocument(), uri -> {
                if (uri == null) return;
                try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                    String text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    if (ThemePrefs.importJson(text)) {
                        Toast.makeText(this, R.string.backup_restored, Toast.LENGTH_LONG).show();
                        recreate();
                    } else {
                        Toast.makeText(this, R.string.backup_error, Toast.LENGTH_LONG).show();
                    }
                } catch (Throwable t) {
                    Toast.makeText(this, R.string.backup_error, Toast.LENGTH_LONG).show();
                }
            });

    private TextView mSubTasker;

    /** Integrazione Tasker: interruttore e istruzioni d'uso. */
    private void taskerDialog() {
        final boolean on = ThemePrefs.isTaskerEnabled();
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.card_tasker)
                .setMessage(R.string.tasker_help)
                .setPositiveButton(on ? R.string.tasker_turn_off : R.string.tasker_turn_on, (d, w) -> {
                    ThemePrefs.setTaskerEnabled(!on);
                    refreshCards();
                })
                .setNeutralButton(R.string.tasker_guide, (d, w) -> taskerGuide())
                .setNegativeButton(R.string.legend_close, null));
    }

    /** Guida passo passo per Tasker / MacroDroid. */
    private void taskerGuide() {
        TextView t = new TextView(this);
        // titoli dei capitoli (righe in maiuscolo o "1. ...") in grassetto e nel colore accento, con riga vuota prima
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        boolean first = true;
        for (String line : getString(R.string.tasker_guide_text).split("\n", -1)) {
            if (line.trim().isEmpty()) continue;   // le righe vuote le decido io
            boolean heading = line.matches("^[0-9]\\. .*") || (line.equals(line.toUpperCase(java.util.Locale.ROOT)) && !line.startsWith("\u2022"));
            if (!first) {
                if (heading) {
                    sb.append("\n\n");
                } else {
                    sb.append("\n");
                }
            }
            int start = sb.length();
            sb.append(line);
            if (!heading) {
                // punto elenco: le righe lunghe vanno a capo allineate al testo, non sotto il puntino
                int ind = (int) (14 * getResources().getDisplayMetrics().density);
                sb.setSpan(new android.text.style.LeadingMarginSpan.Standard(0, ind), start, sb.length(), 0);
            }
            if (heading) {
                sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), start, sb.length(), 0);
                sb.setSpan(new android.text.style.ForegroundColorSpan(ThemePrefs.accentColor()), start, sb.length(), 0);
                sb.setSpan(new android.text.style.RelativeSizeSpan(1.1f), start, sb.length(), 0);
            }
            first = false;
        }
        t.setText(sb);
        t.setLineSpacing(0f, 1.2f);
        t.setTextColor(getColor(R.color.text));
        t.setTextSize(14);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        t.setPadding(pad, pad / 2, pad, 0);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(t);
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.tasker_guide)
                .setView(sv)
                .setPositiveButton(R.string.legend_close, null));
    }

    private void backupDialog() {
        float d = getResources().getDisplayMetrics().density;
        android.widget.LinearLayout col = new android.widget.LinearLayout(this);
        col.setOrientation(android.widget.LinearLayout.VERTICAL);
        col.setPadding((int) (22 * d), (int) (4 * d), (int) (22 * d), 0);
        TextView msg = new TextView(this);
        msg.setText(R.string.backup_message);
        msg.setTextColor(getColor(R.color.text_dim));
        msg.setTextSize(14);
        msg.setPadding(0, 0, 0, (int) (8 * d));
        col.addView(msg);
        TextView[] subs = new TextView[4];
        int[] titles = {R.string.card_backup_date, R.string.card_backup_time, R.string.card_backup_folder, R.string.backup_delete_title};
        Runnable[] actions = {() -> backupNameDialog(true), () -> backupNameDialog(false), this::backupFolderDialog, this::confirmDeleteBackups};
        android.util.TypedValue ripple = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        for (int i = 0; i < 4; i++) {
            android.widget.LinearLayout row = new android.widget.LinearLayout(this);
            row.setOrientation(android.widget.LinearLayout.VERTICAL);
            row.setPadding(0, (int) (10 * d), 0, (int) (10 * d));
            row.setBackgroundResource(ripple.resourceId);
            row.setClickable(true);
            TextView t = new TextView(this);
            t.setText(titles[i]);
            t.setTextColor(getColor(R.color.text));
            t.setTextSize(15);
            t.setTypeface(null, android.graphics.Typeface.BOLD);
            TextView sub = new TextView(this);
            sub.setTextColor(getColor(R.color.text_dim));
            sub.setTextSize(12);
            row.addView(t);
            row.addView(sub);
            final Runnable a = actions[i];
            row.setOnClickListener(v -> a.run());
            subs[i] = sub;
            col.addView(row);
        }
        mBackupRowsRefresh = () -> {
            subs[0].setText(stampExample(ThemePrefs.getBackupDate()));
            String bt = ThemePrefs.getBackupTime();
            subs[1].setText(bt.isEmpty() ? getString(R.string.backup_time_none) : stampExample(bt));
            subs[2].setText(backupFolderLabel());
            subs[3].setText(R.string.backup_delete_summary);
        };
        mBackupRowsRefresh.run();
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.card_backup)
                .setView(col)
                .setPositiveButton(R.string.backup_save, (dd, w) -> saveBackup())
                .setNeutralButton(R.string.backup_restore, (dd, w) -> mBackupLoad.launch(new String[]{"application/json", "text/plain", "*/*"}))
                .setNegativeButton(R.string.legend_close, null)
                .setOnDismissListener(dd -> mBackupRowsRefresh = null));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        OptionGroupsDialog.migratePinSplit();
        setContentView(R.layout.activity_main);
        mList = findViewById(R.id.list);
        mStatus = findViewById(R.id.status);
        mWarn = findViewById(R.id.btn_warn);
        mWarn.setImageTintList(android.content.res.ColorStateList.valueOf(0xFFFFC107));
        mWarn.setOnClickListener(v -> showWarning());
        android.widget.ImageButton infoBtn0 = findViewById(R.id.btn_info);
        infoBtn0.setImageTintList(android.content.res.ColorStateList.valueOf(ThemePrefs.accentColor()));
        infoBtn0.setOnClickListener(v -> showLegend());
        mList.setLayoutManager(new LinearLayoutManager(this));
        mList.setAdapter(new Adapter());
        // check generale in alto: seleziona tutte / nessuna (come il check di ogni overlay)
        mMaster = findViewById(R.id.master_check);
        mMaster.setButtonTintList(android.content.res.ColorStateList.valueOf(ThemePrefs.accentColor()));
        mMaster.setOnCheckedChangeListener((b, c) -> { if (!mSyncMaster) setAll(c); });
        mList.getAdapter().registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
            @Override public void onChanged() { syncMaster(); }
        });
        setupCards();
        if (savedInstanceState == null) mTab = TAB_IDS[Math.max(0, Math.min(3, ThemePrefs.getDefaultTab()))];
        else mTab = savedInstanceState.getInt("tab", mTab);
        // dal modulo Oxydian (bordo sfumato cambiato): pagina Overlay con i temi accesi gia' spuntati
        if (savedInstanceState == null && getIntent().getBooleanExtra("oxy_rebuild", false)) {
            mTab = R.id.nav_themes;
            mPreselectActive = true;
        }
        setupBottomNav();
        setupFab();
        if (savedInstanceState == null && ThemePrefs.isWelcomeOnStart()) findViewById(R.id.title).post(this::showWelcome);
        buildInfoPage();
        SystemColorsDialog.republish(this);
        IconColorDialog.republish();
        PinEffects.republish();
        NotifStyle.republish();

        loadApps();
        setupModuleAsync();
        Tint.tree(findViewById(android.R.id.content));
    }

    // ── Schede dell'intestazione ─────────────────────────────────────────────

    private final List<View> mCards = new ArrayList<>();
    private TextView mSubAccent, mSubBg, mSubWifi, mSubSignal, mSubNav, mSubSettings;
    private View mSwitchCard, mSwitchSpacer, mIconPackCard, mIconPackSpacer;
    private android.widget.LinearLayout mRow3, mRow3b;
    private View mBlurCard, mPinCard, mNotifCard, mWifiCard, mSignalCard, mSCardsCard, mClockColorCard, mSbColorCard, mBatPctCard, mCardBorderCard, mNotifStyleRow, mPowerMenuCard, mDialogStyleRow, mRoundnessRow, mRoundCard;
    private TextView mSubPowerMenu;
    private TextView mSubBatPct;
    private TextView mSubNotifStyle, mSubToastStyle, mSubDialogStyle, mSubGradBorder, mSubCardBorder, mSubRoundness, mSubVolume, mSubNotifRadius;
    private View mNotifRadiusRow, mNotifRadiusCard;
    private boolean mModuleToastStyleOn = false, mModuleDialogStyleOn = false;
    /** OxygenOS: il modulo Oxydian ha uno stile notifiche acceso (proprieta' persist.obsidian.dst.notif_preset): vince il suo raggio. */
    private boolean mModuleNotifStyleOn = false;
    private android.widget.LinearLayout mClockColorRow;
    private Boolean mStatusRowsPure = null;
    private TextView mSubSCards, mSubClockColor, mSubBlur;
    private TextView mSubPin, mSubDefaultTab, mSubSbColor;

    private View makeCard(int titleRes, TextView[] subOut, Runnable onClick) {
        return makeCard(getString(titleRes), subOut, onClick);
    }

    private View makeCard(CharSequence title, TextView[] subOut, Runnable onClick) {
        float d = getResources().getDisplayMetrics().density;
        android.widget.LinearLayout card = new android.widget.LinearLayout(this);
        card.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (14 * d);
        card.setPadding(pad, pad, pad, pad);
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        int m = (int) (4 * d);
        lp.setMargins(m, m, m, m);
        card.setLayoutParams(lp);
        card.setClickable(true);
        card.setFocusable(true);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(getColor(R.color.text));
        t.setTextSize(15);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        TextView sub = new TextView(this);
        sub.setTextColor(getColor(R.color.text_dim));
        sub.setTextSize(12);
        sub.setPadding(0, (int) (4 * d), 0, 0);
        card.addView(t);
        card.addView(sub);
        card.setOnClickListener(v -> onClick.run());
        subOut[0] = sub;
        mCards.add(card);
        return card;
    }

    private TextView mSubProgress, mSubActivity, mSubSwitch;
    private static final String SYSTEMUI_PKG = "com.android.systemui";

    /** Aggiornamento automatico acceso di serie: la prima volta si chiede il permesso per le notifiche. */
    private void askNotificationsOnce() {
        try {
            android.content.SharedPreferences sp = getSharedPreferences("theme_prefs", MODE_PRIVATE);
            if (sp.getBoolean("notif_asked", false) || !ThemePrefs.isAutoUpdate()) return;
            sp.edit().putBoolean("notif_asked", true).apply();
            if (android.os.Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 71);
            }
        } catch (Throwable ignored) {}
    }

    private void setupCards() {
        askNotificationsOnce();
        android.widget.LinearLayout r1 = findViewById(R.id.cards_row1);
        android.widget.LinearLayout r2 = findViewById(R.id.cards_row2);
        android.widget.LinearLayout r3 = findViewById(R.id.cards_row3);
        android.widget.LinearLayout r4 = findViewById(R.id.cards_row4);
        TextView[] s = new TextView[1];
        // Pagina Colori
        r1.addView(makeCard(R.string.card_accent, s, () -> openColors(0)));
        mSubAccent = s[0];
        r1.addView(makeCard(R.string.card_background, s, () -> openColors(1)));
        mSubBg = s[0];
        android.widget.LinearLayout r6 = findViewById(R.id.cards_row6);
        mSbColorCard = makeCard(R.string.card_sbcolor, s, this::statusBarColorDialog);
        r6.addView(mSbColorCard);
        mSubSbColor = s[0];
        setupCategoryCards(s);
        // riga sotto le icone della barra di stato: orologio (solo Android puro) e, accanto, un posto libero per una card futura
        mClockColorCard = makeCard(R.string.card_clockcolor, s, this::clockColorDialog);
        mSubClockColor = s[0];
        android.widget.LinearLayout clockRow = new android.widget.LinearLayout(this);
        clockRow.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        mBatPctCard = makeCard(R.string.card_batpctcolor, s, this::batPctColorDialog);
        mSubBatPct = s[0];
        ViewGroup catsParent = (ViewGroup) findViewById(R.id.cards_cats).getParent();
        catsParent.addView(clockRow, catsParent.indexOfChild(findViewById(R.id.cards_row6)) + 1, new android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mClockColorRow = clockRow;
        // bordo delle card: scelta unica per tutte le app (Theme e modulo), accanto a "% batteria"
        mCardBorderCard = makeCard(R.string.card_cardborder, s, this::chooseCardBorder);
        mSubCardBorder = s[0];
        // collegamento al modulo Oxydian (come il modulo ha quello al Theme), in fondo alla pagina Colori
        android.widget.LinearLayout r8 = new android.widget.LinearLayout(this);
        r8.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        catsParent.addView(r8, catsParent.indexOfChild(clockRow) + 1, new android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View modCard = makeCard(R.string.card_module, s, () -> {
            android.content.Intent mi = getPackageManager().getLaunchIntentForPackage("it.tugaia56.oxydian");
            if (mi == null) { Toast.makeText(this, R.string.module_not_installed, Toast.LENGTH_LONG).show(); return; }
            startActivity(mi);
        });
        s[0].setText(R.string.card_module_sub);
        setCardHeight(modCard, ViewGroup.LayoutParams.WRAP_CONTENT);
        r8.addView(modCard);
        View r8Spacer = new View(this);
        r8Spacer.setLayoutParams(new android.widget.LinearLayout.LayoutParams(0, 0, 1f));
        r8.addView(r8Spacer);
        mStatusRowsPure = null;
        // Pagina Mods
        android.widget.LinearLayout r0 = findViewById(R.id.cards_row0);
        r0.addView(makeCard(R.string.card_variant, s, this::variantDialog));
        mSubVariant = s[0];
        android.widget.LinearLayout r5 = findViewById(R.id.cards_row5);
        r2.addView(makeCard(R.string.card_progress, s, () -> openGroups(SystemColorsDialog.PKG, new String[]{"progress"}, R.string.card_progress)));
        mSubProgress = s[0];
        r2.addView(makeCard(R.string.card_activity, s, this::toggleHideActivity));
        mSubActivity = s[0];
        mPinCard = makeCard(R.string.card_pin, s, () -> openGroups(SYSTEMUI_PKG, pinGroups(), R.string.card_pin));
        r3.addView(mPinCard);
        mSubPin = s[0];
        mIconPackCard = makeCard(R.string.card_settings, s, () -> openStyles("settings"));
        r3.addView(mIconPackCard);
        mSubSettings = s[0];
        // su Android puro (A17) i pack icone di Impostazioni non funzionano ancora: la scheda si nasconde (un posto libero tiene "Tastierino PIN" a meta' larghezza)
        mIconPackSpacer = new View(this);
        mIconPackSpacer.setLayoutParams(new android.widget.LinearLayout.LayoutParams(0, 0, 1f));
        r3.addView(mIconPackSpacer);
        mSCardsCard = makeCard(R.string.card_scards, s, () -> SettingsCards.show(this, this::refreshCards));
        // le due card nuove (solo Android) stanno in una riga a parte, altrimenti la riga con Tasti PIN e Pack Icone diventa troppo stretta
        android.widget.LinearLayout r3b = new android.widget.LinearLayout(this);
        r3b.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        ViewGroup r3p = (ViewGroup) r3.getParent();
        r3p.addView(r3b, r3p.indexOfChild(r3) + 1, new android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        r3b.addView(mSCardsCard);
        mRow3 = r3;
        mRow3b = r3b;
        mSubSCards = s[0];
        // sfocatura delle finestre (solo Android puro): interruttore dell'impostazione di sistema disable_window_blurs
        mBlurCard = makeCard(R.string.card_blur, s, this::toggleBlur);
        mSubBlur = s[0];
        setCardHeight(mBlurCard, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3b.addView(mBlurCard);
        // stile delle notifiche (solo Android): riga sotto, con un posto libero accanto
        android.widget.LinearLayout r3c = new android.widget.LinearLayout(this);
        r3c.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        r3p.addView(r3c, r3p.indexOfChild(r3b) + 1, new android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mNotifCard = makeCard(R.string.card_notifstyle, s, () -> openGroups(SYSTEMUI_PKG, new String[]{"notifstyle"}, R.string.card_notifstyle));
        mSubNotifStyle = s[0];
        setCardHeight(mNotifCard, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3c.addView(mNotifCard);
        // stile dei toast (accanto): overlay del sistema, come le notifiche
        View toastCard = makeCard(R.string.card_toaststyle, s, () -> openGroups(SystemColorsDialog.PKG, new String[]{"toaststyle"}, R.string.card_toaststyle));
        mSubToastStyle = s[0];
        setCardHeight(toastCard, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3c.addView(toastCard);
        mNotifStyleRow = r3c;
        // stile delle finestre di dialogo (solo Android): riga propria, visibile come quella delle notifiche
        android.widget.LinearLayout r3e = new android.widget.LinearLayout(this);
        r3e.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        r3p.addView(r3e, r3p.indexOfChild(r3c) + 1, new android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View dlgCard = makeCard(R.string.card_dialogstyle, s, () -> openGroups(SystemColorsDialog.PKG, new String[]{"dialogstyle"}, R.string.card_dialogstyle));
        mSubDialogStyle = s[0];
        setCardHeight(dlgCard, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3e.addView(dlgCard);
        // bordo sfumato (accanto): colori della sfumatura, usati dagli stili "con bordo sfumato"
        View gbCard = makeCard(R.string.card_gradborder, s, () -> GradBorderDialog.show(this, this::applySysStyles));
        mSubGradBorder = s[0];
        setCardHeight(gbCard, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3e.addView(gbCard);
        mDialogStyleRow = r3e;
        // tondezza degli angoli (solo Android puro): finestre di dialogo, fogli in basso, pulsanti
        android.widget.LinearLayout r3f = new android.widget.LinearLayout(this);
        r3f.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        r3p.addView(r3f, r3p.indexOfChild(r3e) + 1, new android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View roundCard = makeCard(R.string.card_roundness, s, () -> openGroups(SystemColorsDialog.PKG, new String[]{"roundness"}, R.string.card_roundness));
        mSubRoundness = s[0];
        mRoundCard = roundCard;
        setCardHeight(roundCard, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3f.addView(roundCard);
        // stile del pannello del volume (accanto): sfondo e bordo del Theme, solo Android puro
        View volCard = makeCard(R.string.card_volumestyle, s, () -> OptionGroupsDialog.show(this, SYSTEMUI_PKG, new String[]{"volumestyle"}, R.string.card_volumestyle, this::applyVolumeStyle));
        mSubVolume = s[0];
        setCardHeight(volCard, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3f.addView(volCard);
        mRoundnessRow = r3f;
        // raggio degli angoli delle notifiche (solo OxygenOS): overlay della misura notification_corner_radius, senza Xposed
        android.widget.LinearLayout r3g = new android.widget.LinearLayout(this);
        r3g.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        r3p.addView(r3g, r3p.indexOfChild(r3f) + 1, new android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View nrCard = makeCard(R.string.card_cornerradius, s, this::showCornerRadiusMenu);
        mNotifRadiusCard = nrCard;
        mSubNotifRadius = s[0];
        setCardHeight(nrCard, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3g.addView(nrCard);
        mNotifRadiusRow = r3g;
        // menu di spegnimento (solo Android puro): sfondo e bordo, nella riga del tastierino PIN (al posto del posto libero)
        View pmCard = makeCard(R.string.card_powermenu, s, () -> openGroups(SYSTEMUI_PKG, new String[]{"pmbg", "pmborder", "pmbtnborder"}, R.string.card_powermenu));
        mSubPowerMenu = s[0];
        setCardHeight(pmCard, ViewGroup.LayoutParams.WRAP_CONTENT);
        r3.addView(pmCard, r3.indexOfChild(mIconPackSpacer));
        mPowerMenuCard = pmCard;
        mWifiCard = makeCard(R.string.card_wifi, s, () -> openStyles("wifi"));
        r4.addView(mWifiCard);
        mSubWifi = s[0];
        mSignalCard = makeCard(R.string.card_signal, s, () -> openStyles("signal"));
        r4.addView(mSignalCard);
        mSubSignal = s[0];
        r5.addView(makeCard(R.string.card_nav, s, () -> openStyles("nav")));
        mSubNav = s[0];
        r5.addView(makeCard(R.string.card_tasker, s, this::taskerDialog));
        mSubTasker = s[0];
        // Riavvia interfaccia (era nelle Impostazioni)
        android.widget.LinearLayout r7 = findViewById(R.id.cards_row7);
        r7.addView(makeCard(R.string.restart_ui, s, () -> {
            Toast.makeText(this, R.string.restart_ui_toast, Toast.LENGTH_SHORT).show();
            new Thread(() -> it.tugaia56.oxydiantheme.utils.UiRestart.run()).start();
        }));
        s[0].setText(R.string.card_restart_sub);
        mSwitchCard = makeCard(R.string.card_switch, s, () -> openGroups(SystemColorsDialog.PKG, new String[]{"switch"}, R.string.card_switch));
        r7.addView(mSwitchCard);
        mSubSwitch = s[0];
        // su Android puro (A17) gli interruttori di Impostazioni sono di un altro tipo: la scheda si nasconde, un posto libero tiene "Riavvia interfaccia" a meta' larghezza
        mSwitchSpacer = new View(this);
        mSwitchSpacer.setLayoutParams(new android.widget.LinearLayout.LayoutParams(0, 0, 1f));
        r7.addView(mSwitchSpacer);
        // Sfondo video e Anima foto: riga a parte
        android.widget.LinearLayout r9 = new android.widget.LinearLayout(this);
        r9.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        ((ViewGroup) r7.getParent()).addView(r9, new android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View videoCard = makeCard(R.string.video_wallpaper, s, () -> VideoWallpaperDialog.show(this,
                () -> mVideoPick.launch(new String[]{"video/*"}), this::refreshCards));
        mSubVideo = s[0];
        setCardHeight(videoCard, ViewGroup.LayoutParams.WRAP_CONTENT);   // da sola nella riga: con MATCH_PARENT resterebbe alta zero
        r9.addView(videoCard);
        View animaCard = makeCard(R.string.anima_title, s, () -> startActivity(new android.content.Intent(this, AnimaActivity.class)));
        s[0].setText(R.string.anima_card_sub);
        setCardHeight(animaCard, ViewGroup.LayoutParams.WRAP_CONTENT);
        r9.addView(animaCard);
        refreshCards();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", mTab);
    }

    // ── Barra di navigazione in basso ────────────────────────────────────────

    private int mTab = R.id.nav_themes;

    private static final int[] TAB_IDS = {R.id.nav_themes, R.id.nav_colors, R.id.nav_icons, R.id.nav_info};

    private TextView mSubVariant, mSubVideo;

    private final androidx.activity.result.ActivityResultLauncher<String[]> mVideoPick =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) VideoWallpaperDialog.onPicked(this, uri, this::refreshCards);
            });

    /** Versione del sistema per cui compilare SystemUI. */
    private void variantDialog() {
        final String[] values = {"", SystemVariant.OOS17, SystemVariant.OOS16, SystemVariant.OOS15, SystemVariant.A17, SystemVariant.A16, SystemVariant.A15};
        String[] names = new String[values.length];
        for (int i = 0; i < values.length; i++) names[i] = SystemVariant.label(this, values[i]);
        int cur = Arrays.asList(values).indexOf(ThemePrefs.getSystemVariant());
        final int[] sel = {Math.max(0, cur)};
        // spiegazione + scelte nello stesso contenuto (con setMessage Android nasconde l'elenco)
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        TextView help = new TextView(this);
        help.setText(R.string.variant_help);
        help.setTextColor(getColor(R.color.text_dim));
        help.setTextSize(13);
        help.setPadding(0, 0, 0, pad / 2);
        box.addView(help);
        // versione riconosciuta dal telefono (serve la shell root: fuori dal thread principale)
        new Thread(() -> {
            String det = SystemVariant.label(this, SystemVariant.detect());
            runOnUiThread(() -> help.setText(getString(R.string.variant_help) + "\n\n" + getString(R.string.variant_detected, det)));
        }).start();
        android.widget.RadioGroup rg = new android.widget.RadioGroup(this);
        for (int i = 0; i < values.length; i++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setText(names[i]);
            rb.setId(View.generateViewId());
            rb.setChecked(i == sel[0]);
            rb.setButtonTintList(android.content.res.ColorStateList.valueOf(ThemePrefs.accentColor()));
            final int idx = i;
            rb.setOnClickListener(v -> sel[0] = idx);
            rg.addView(rb);
        }
        box.addView(rg);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.card_variant)
                .setView(sv)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    ThemePrefs.setSystemVariant(values[sel[0]]);
                    refreshCards();
                    // SystemUI va rifatto con la nuova versione
                    for (AppEntry e : mApps) if (e.ds && SYSTEMUI_PKG.equals(e.pkg) && e.enabled) {
                        onApply(SYSTEMUI_PKG, false);
                        break;
                    }
                }));
    }

    /** Righe formato data / ora / cartella nel riquadro del backup, aperte solo quando il riquadro e' visibile. */
    private Runnable mBackupRowsRefresh;

    /** Esempio di adesso + spiegazione del formato (in italiano: giorno-mese-anno ecc.). */
    private String backupLabel(String p) {
        int d;
        switch (p) {
            case "dd-MM-yyyy": d = R.string.bf_dmy; break;
            case "dd-MM-yy": d = R.string.bf_dmy_short; break;
            case "yyyy-MM-dd": d = R.string.bf_ymd; break;
            case "yyyyMMdd": d = R.string.bf_ymd_compact; break;
            case "HH:mm": d = R.string.bf_hm; break;
            case "HH:mm:ss": d = R.string.bf_hms; break;
            case "HHmm": d = R.string.bf_hm_compact; break;
            case "hh:mm a": d = R.string.bf_hm12; break;
            default: return p.isEmpty() ? getString(R.string.backup_time_none) : stampExample(p);
        }
        return stampExample(p) + "\n(" + getString(d) + ")";
    }

    private static String stampExample(String pattern) {
        return pattern.isEmpty() ? "" : ThemePrefs.fileSafe(new java.text.SimpleDateFormat(pattern, java.util.Locale.ROOT).format(new java.util.Date()));
    }

    /** Data o ora nel nome del file di backup. */
    private void backupNameDialog(boolean date) {
        String[] values = date ? ThemePrefs.BACKUP_DATES : ThemePrefs.BACKUP_TIMES;
        String[] names = new String[values.length];
        for (int i = 0; i < values.length; i++)
            names[i] = backupLabel(values[i]);
        final int[] sel = {Math.max(0, Arrays.asList(values).indexOf(date ? ThemePrefs.getBackupDate() : ThemePrefs.getBackupTime()))};
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(date ? R.string.card_backup_date : R.string.card_backup_time)
                .setSingleChoiceItems(names, sel[0], (d, w) -> sel[0] = w)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    if (date) ThemePrefs.setBackupDate(values[sel[0]]); else ThemePrefs.setBackupTime(values[sel[0]]);
                    refreshCards();
                }));
    }

    private void defaultTabDialog() {
        String[] names = {getString(R.string.tab_themes), getString(R.string.tab_colors), getString(R.string.tab_icons), getString(R.string.tab_info)};
        final int[] sel = {ThemePrefs.getDefaultTab()};
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.card_default_tab)
                .setSingleChoiceItems(names, sel[0], (d, w) -> sel[0] = w)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    ThemePrefs.setDefaultTab(sel[0]);
                    refreshCards();
                }));
    }

    // ── FAB con le azioni (solo nella pagina Overlay) ────────────────────────

    private void setupFab() {
        getOnBackPressedDispatcher().addCallback(this, mFabBack);
        findViewById(R.id.fab).setOnClickListener(v -> { if (mFabOpen) closeFab(); else openFab(); });
        findViewById(R.id.fab_scrim).setOnClickListener(v -> closeFab());
        tintFab();
        findViewById(R.id.fab).setVisibility(mTab == R.id.nav_themes ? View.VISIBLE : View.GONE);
    }

    private void tintFab() {
        com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton fab = findViewById(R.id.fab);
        if (fab == null) return;
        fab.setBackgroundTintList(android.content.res.ColorStateList.valueOf(ThemePrefs.accentColor()));
        fab.setIconTint(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
        fab.setTextColor(0xFFFFFFFF);
        updateFabCount();
    }

    private void openFab() {
        if (mBusy) return;
        mFabOpen = true;
        mFabBack.setEnabled(true);
        buildFabMenu();
        View scrim = findViewById(R.id.fab_scrim);
        android.widget.LinearLayout menu = findViewById(R.id.fab_menu);
        scrim.animate().cancel();
        menu.animate().cancel();
        scrim.setAlpha(0f);
        scrim.setVisibility(View.VISIBLE);
        scrim.animate().alpha(1f).setDuration(150).start();
        menu.setAlpha(1f);
        menu.setVisibility(View.VISIBLE);
        float d = getResources().getDisplayMetrics().density;
        int n = menu.getChildCount();
        for (int i = 0; i < n; i++) {
            View r = menu.getChildAt(n - 1 - i);   // prima le voci vicine al FAB
            r.setAlpha(0f);
            r.setTranslationY(16 * d);
            r.animate().alpha(1f).translationY(0f).setStartDelay(i * 25L).setDuration(160).start();
        }
        // col menu aperto il pulsante sparisce e il riquadro scende al suo posto (si chiude toccando fuori o con "indietro")
        findViewById(R.id.fab).setVisibility(View.INVISIBLE);
        android.view.ViewGroup.MarginLayoutParams mlp = (android.view.ViewGroup.MarginLayoutParams) menu.getLayoutParams();
        mlp.bottomMargin = (int) (16 * d);
        menu.setLayoutParams(mlp);
    }

    private void closeFab() {
        if (!mFabOpen) return;
        mFabOpen = false;
        mFabBack.setEnabled(false);
        final View scrim = findViewById(R.id.fab_scrim);
        final android.widget.LinearLayout menu = findViewById(R.id.fab_menu);
        scrim.animate().alpha(0f).setDuration(120).withEndAction(() -> { if (!mFabOpen) scrim.setVisibility(View.GONE); }).start();
        menu.animate().alpha(0f).setDuration(120).withEndAction(() -> { if (!mFabOpen) menu.setVisibility(View.GONE); }).start();
        findViewById(R.id.fab).setVisibility(mTab == R.id.nav_themes ? View.VISIBLE : View.GONE);
    }

    private void buildFabMenu() {
        android.widget.LinearLayout menu = findViewById(R.id.fab_menu);
        menu.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        // un unico riquadro con il bordo (quello delle card del Theme) che contiene tutte le voci
        menu.setBackground(CardBorderDialog.card(this, 14 * d, d, ThemePrefs.accentColor()));
        menu.setPadding((int) (6 * d), (int) (6 * d), (int) (6 * d), (int) (6 * d));
        menu.setElevation(6 * d);
        // dall'alto in basso; in fondo (vicino al FAB) le azioni sugli overlay spuntati
        addFabRow(menu, R.string.fab_reboot, R.drawable.ic_fab_power, false, () ->
                Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.fab_reboot)
                        .setMessage(R.string.fab_reboot_msg)
                        .setNegativeButton(R.string.btn_cancel, null)
                        .setPositiveButton(android.R.string.ok, (dd, w) -> new Thread(() -> Shell.cmd("svc power reboot").exec()).start())));
        addFabRow(menu, R.string.restart_ui, R.drawable.ic_restart_thin, false, () -> {
            Toast.makeText(this, R.string.restart_ui_toast, Toast.LENGTH_SHORT).show();
            new Thread(() -> it.tugaia56.oxydiantheme.utils.UiRestart.run()).start();
        });
        addFabDivider(menu);
        // Selezione rapida: salta gli overlay gia' attivi e spunta solo gli altri (nuovi o spenti)
        addFabRow(menu, R.string.fab_select_inactive, R.drawable.ic_fab_check, false, this::selectInactive);
        addFabDivider(menu);
        // Cambia stato: gli attivi si spengono e i spenti si accendono
        addFabRow(menu, R.string.fab_toggle_sel, R.drawable.ic_fab_swap, false, () -> runSelected(ACT_TOGGLE));
        addFabRow(menu, R.string.fab_disable_sel, R.drawable.ic_fab_block, false, () -> runSelected(ACT_DISABLE));
        // Attiva = riaccendere un overlay gia' costruito; Installa = costruirne uno che ancora non c'e' (la procedura e' la stessa)
        addFabRow(menu, R.string.fab_enable_sel, R.drawable.ic_fab_play, false, () -> runSelected(ACT_ACTIVATE, true));
        addFabDivider(menu);
        addFabRow(menu, R.string.fab_uninstall_sel, R.drawable.ic_fab_delete, false, this::uninstallSelected);
        addFabRow(menu, R.string.fab_install_sel, R.drawable.ic_fab_check, false, () -> runSelected(ACT_ACTIVATE, false));
    }

    /** Riga sottile che separa i gruppi di voci dentro il riquadro. */
    private void addFabDivider(android.widget.LinearLayout menu) {
        float d = getResources().getDisplayMetrics().density;
        // non deve allargare il riquadro: nella prima misura vale zero, poi prende la larghezza della voce piu' lunga
        View line = new View(this) {
            @Override protected void onMeasure(int w, int h) {
                setMeasuredDimension(MeasureSpec.getMode(w) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(w) : 0, MeasureSpec.getSize(h));
            }
        };
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, (int) d));
        lp.setMargins((int) (8 * d), (int) (3 * d), (int) (8 * d), (int) (3 * d));
        line.setLayoutParams(lp);
        line.setBackgroundColor((ThemePrefs.accentColor() & 0x00FFFFFF) | 0x40000000);
        menu.addView(line);
    }

    /** Una voce del menu: icona in accento e testo, senza sfondo proprio (il riquadro e' unico). */
    private void addFabRow(android.widget.LinearLayout menu, int label, int icon, boolean main, Runnable action) {
        float d = getResources().getDisplayMetrics().density;
        int acc = ThemePrefs.accentColor();
        android.widget.LinearLayout row = new android.widget.LinearLayout(this);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setPadding((int) (10 * d), (int) (8 * d), (int) (14 * d), (int) (8 * d));
        android.util.TypedValue ripple = new android.util.TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        row.setBackgroundResource(ripple.resourceId);

        android.widget.ImageView ic = new android.widget.ImageView(this);
        ic.setLayoutParams(new android.widget.LinearLayout.LayoutParams((int) (18 * d), (int) (18 * d)));
        ic.setImageResource(icon);
        ic.setImageTintList(android.content.res.ColorStateList.valueOf(acc));
        row.addView(ic);

        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(getColor(R.color.text));
        t.setTextSize(14);
        t.setPadding((int) (12 * d), 0, 0, 0);
        row.addView(t);

        row.setOnClickListener(v -> { closeFab(); action.run(); });
        menu.addView(row);
    }

    private void setupBottomNav() {
        com.google.android.material.bottomnavigation.BottomNavigationView nav = findViewById(R.id.bottom_nav);
        nav.setOnItemSelectedListener(item -> {
            showTab(item.getItemId());
            return true;
        });
        nav.setSelectedItemId(mTab);
        showTab(mTab);
        tintBottomNav();
    }

    private void showTab(int id) {
        mTab = id;
        findViewById(R.id.page_themes).setVisibility(id == R.id.nav_themes ? View.VISIBLE : View.GONE);
        findViewById(R.id.page_colors).setVisibility(id == R.id.nav_colors ? View.VISIBLE : View.GONE);
        findViewById(R.id.page_icons).setVisibility(id == R.id.nav_icons ? View.VISIBLE : View.GONE);
        findViewById(R.id.page_info).setVisibility(id == R.id.nav_info ? View.VISIBLE : View.GONE);
        int title = id == R.id.nav_colors ? R.string.tab_colors : id == R.id.nav_icons ? R.string.tab_icons
                : id == R.id.nav_info ? R.string.tab_info : R.string.title_apps;
        ((TextView) findViewById(R.id.title)).setText(title);
        updateNotice();
        View infoBtn = findViewById(R.id.btn_info);
        if (infoBtn != null) infoBtn.setVisibility(id == R.id.nav_themes ? View.VISIBLE : View.GONE);
        View fabView = findViewById(R.id.fab);
        if (fabView != null) {
            if (id != R.id.nav_themes) closeFab();
            fabView.setVisibility(id == R.id.nav_themes ? View.VISIBLE : View.GONE);
        }
    }

    private void tintBottomNav() {
        com.google.android.material.bottomnavigation.BottomNavigationView nav = findViewById(R.id.bottom_nav);
        if (nav == null) return;
        int acc = ThemePrefs.accentColor();
        int[][] st = {{android.R.attr.state_checked}, {}};
        android.content.res.ColorStateList c = new android.content.res.ColorStateList(st, new int[]{acc, 0xFF9E9E9E});
        nav.setItemIconTintList(c);
        nav.setItemTextColor(c);
        nav.setItemActiveIndicatorColor(android.content.res.ColorStateList.valueOf((acc & 0xFFFFFF) | 0x33000000));
    }

    // ── Pagina Info: come funziona + legenda dei colori ──────────────────────

    private void buildInfoPage() {
        android.widget.LinearLayout box = findViewById(R.id.info_box);
        box.removeAllViews();
        android.widget.LinearLayout row = new android.widget.LinearLayout(this);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        TextView[] sub = new TextView[1];
        row.addView(makeCard(R.string.card_info, sub, this::showLegend));
        sub[0].setText(R.string.card_info_sub);
        row.addView(makeCard(R.string.card_default_tab, sub, this::defaultTabDialog));
        mSubDefaultTab = sub[0];
        box.addView(row);
        android.widget.LinearLayout row2 = new android.widget.LinearLayout(this);
        row2.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row2.addView(makeCard(R.string.card_update, sub, () -> SettingsPage.updatesMenu(this)));
        sub[0].setText(R.string.card_update_sub);
        row2.addView(makeCard(R.string.card_backup, sub, this::backupDialog));
        sub[0].setText(R.string.card_backup_sub);
        box.addView(row2);
        android.widget.LinearLayout row3 = new android.widget.LinearLayout(this);
        row3.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row3.addView(makeCard(R.string.card_about, sub, () -> SettingsPage.about(this)));
        sub[0].setText(R.string.card_about_sub);
        row3.addView(makeCard(R.string.card_credits, sub, () -> SettingsPage.credits(this)));
        sub[0].setText(R.string.card_credits_sub);
        box.addView(row3);
        TextView ver = new TextView(this);
        String v = "";
        try { v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) {}
        ver.setText("Oxydian Theme " + v);
        ver.setTextColor(getColor(R.color.text_dim));
        ver.setTextSize(12);
        ver.setPadding(0, (int) (24 * getResources().getDisplayMetrics().density), 0, 0);
        box.addView(ver);
        refreshCards();
    }

    /** Nasconde / mostra le frecce di entrata e uscita dell'attivita' di rete: un tocco e si applica. */
    private void toggleHideActivity() {
        boolean on = ThemePrefs.getOption(SYSTEMUI_PKG, "icons").isEmpty();
        ThemePrefs.setOption(SYSTEMUI_PKG, "icons", on ? "Nascondi_entrata_uscita" : "");
        syncEnabled(SYSTEMUI_PKG);
        refreshCards();
        mList.getAdapter().notifyDataSetChanged();
        onApply(SYSTEMUI_PKG, false);
    }

    /** Una scheda "Raggio angoli" per notifiche, toast e finestre (OxygenOS); la parte spenta dal modulo si vede nel riassunto. */
    private String cornerSummary(boolean blocked, String pkg, String group) {
        return blocked ? getString(R.string.cr_module_on) : OptionGroupsDialog.summary(this, pkg, group);
    }

    private void updateNotifRadiusCard() {
        if (mSubNotifRadius == null) return;
        String[][] lines = {
                {getString(R.string.cr_notif), cornerSummary(mModuleNotifStyleOn, SYSTEMUI_PKG, "notifradius")},
                {getString(R.string.cr_toast), cornerSummary(mModuleToastStyleOn, SYSTEMUI_PKG, "toastradius")},
                {getString(R.string.cr_dialog), cornerSummary(mModuleDialogStyleOn, SystemColorsDialog.PKG, "dialogradius")}};
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
        for (String[] l : lines) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(l[0]).append(": ");
            int start = sb.length();
            sb.append(l[1]);
            sb.setSpan(new android.text.style.ForegroundColorSpan(ThemePrefs.accentColor()), start, sb.length(), 0);
        }
        mSubNotifRadius.setText(sb);
    }

    /** Elenco con le tre scelte; una voce spenta (stile del modulo attivo) mostra solo un avviso. */
    private void showCornerRadiusMenu() {
        final String no = ThemePrefs.getOption(SYSTEMUI_PKG, "notifradius"), to = ThemePrefs.getOption(SYSTEMUI_PKG, "toastradius"),
                dlo = ThemePrefs.getOption(SystemColorsDialog.PKG, "dialogradius");
        final String allSum = mModuleNotifStyleOn ? getString(R.string.cr_module_on)
                : (no.equals(to) && no.equals(dlo)) ? OptionGroupsDialog.summary(this, SYSTEMUI_PKG, "notifradius") : getString(R.string.cr_mixed);
        final String[] titles = {getString(R.string.cr_notif), getString(R.string.cr_toast), getString(R.string.cr_dialog), getString(R.string.cr_all)};
        final String[] sums = {
                cornerSummary(mModuleNotifStyleOn, SYSTEMUI_PKG, "notifradius"),
                cornerSummary(mModuleToastStyleOn, SYSTEMUI_PKG, "toastradius"),
                cornerSummary(mModuleDialogStyleOn, SystemColorsDialog.PKG, "dialogradius"),
                allSum};
        final float dens = getResources().getDisplayMetrics().density;
        // due righe per voce, come nel modulo: titolo e sotto il valore scelto in colore accento
        final android.widget.ListAdapter rows = new android.widget.BaseAdapter() {
            @Override public int getCount() { return titles.length; }
            @Override public Object getItem(int i) { return titles[i]; }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View cv, android.view.ViewGroup parent) {
                android.widget.LinearLayout row = new android.widget.LinearLayout(MainActivity.this);
                row.setOrientation(android.widget.LinearLayout.VERTICAL);
                row.setPadding((int) (24 * dens), (int) (12 * dens), (int) (24 * dens), (int) (12 * dens));
                android.widget.TextView t = new android.widget.TextView(MainActivity.this);
                t.setText(titles[i]);
                t.setTextSize(16);
                t.setTextColor(com.google.android.material.color.MaterialColors.getColor(MainActivity.this, android.R.attr.textColorPrimary, 0xFF000000));
                android.widget.TextView v = new android.widget.TextView(MainActivity.this);
                v.setText(sums[i]);
                v.setTextSize(14);
                v.setTextColor(ThemePrefs.accentColor());
                row.addView(t);
                row.addView(v);
                return row;
            }
        };
        com.google.android.material.dialog.MaterialAlertDialogBuilder crb = new com.google.android.material.dialog.MaterialAlertDialogBuilder(this);
        if (mModuleNotifStyleOn || mModuleToastStyleOn || mModuleDialogStyleOn) {
            // Un avviso sotto il titolo: il modulo decide il raggio finche' il suo interruttore e' acceso.
            android.widget.LinearLayout head = new android.widget.LinearLayout(this);
            head.setOrientation(android.widget.LinearLayout.VERTICAL);
            int hp = (int) (24 * getResources().getDisplayMetrics().density);
            head.setPadding(hp, hp, hp, (int) (8 * getResources().getDisplayMetrics().density));
            android.widget.TextView t1 = new android.widget.TextView(this);
            t1.setText(R.string.card_cornerradius);
            t1.setTextSize(20);
            t1.setTextColor(com.google.android.material.color.MaterialColors.getColor(this, android.R.attr.textColorPrimary, 0xFF000000));
            android.widget.TextView t2 = new android.widget.TextView(this);
            t2.setText(R.string.cr_hint);
            t2.setTextSize(14);
            t2.setPadding(0, (int) (8 * getResources().getDisplayMetrics().density), 0, 0);
            t2.setTextColor(ThemePrefs.accentColor());
            head.addView(t1);
            head.addView(t2);
            crb.setCustomTitle(head);
        } else {
            crb.setTitle(R.string.card_cornerradius);
        }
        Dialogs.show(this, crb
                .setAdapter(rows, (dlg, which) -> {
                    if (which == 3) { showAllCornersDialog(); return; }
                    final boolean blocked = which == 0 ? mModuleNotifStyleOn : which == 1 ? mModuleToastStyleOn : mModuleDialogStyleOn;
                    if (blocked) {
                        android.widget.Toast.makeText(this, which == 0 ? R.string.notifradius_blocked : which == 1 ? R.string.toastradius_blocked : R.string.dialogradius_blocked,
                                android.widget.Toast.LENGTH_LONG).show();
                        return;
                    }
                    final String pkg = which <= 1 ? SYSTEMUI_PKG : SystemColorsDialog.PKG;
                    final String group = which == 0 ? "notifradius" : which == 1 ? "toastradius" : "dialogradius";
                    final int title = which == 0 ? R.string.card_notifradius : which == 1 ? R.string.card_toastradius : R.string.card_dialogradius;
                    OptionGroupsDialog.show(this, pkg, new String[]{group}, title, () -> {
                        if (which == 1) { applyToastRadius(); return; }
                        syncEnabled(pkg);
                        refreshCards();
                        mList.getAdapter().notifyDataSetChanged();
                        onApply(pkg, false);
                    });
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    /** Un solo raggio per notifiche, toast e finestre: una sola scelta e un solo "Installa" (un solo riavvio dell'interfaccia). */
    private void showAllCornersDialog() {
        if (mModuleNotifStyleOn) {
            android.widget.Toast.makeText(this, R.string.notifradius_blocked, android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        final java.util.List<String> ch = OptionGroupsDialog.choices(this, SYSTEMUI_PKG, "notifradius");
        final String[] names = new String[ch.size() + 1];
        names[0] = getString(R.string.options_default);
        for (int i = 0; i < ch.size(); i++) names[i + 1] = OptionGroupsDialog.pretty(ch.get(i));
        final String cur = ThemePrefs.getOption(SYSTEMUI_PKG, "notifradius");
        int sel = 0;
        for (int i = 0; i < ch.size(); i++) if (ch.get(i).equals(cur)) sel = i + 1;
        final int[] pick = {sel};
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.cr_all)
                .setSingleChoiceItems(names, sel, (d, w) -> pick[0] = w)
                .setPositiveButton(R.string.btn_apply, (d, w) -> {
                    final String c = pick[0] == 0 ? "" : ch.get(pick[0] - 1);
                    ThemePrefs.setOption(SYSTEMUI_PKG, "notifradius", c);
                    ThemePrefs.setOption(SYSTEMUI_PKG, "toastradius", c);
                    ThemePrefs.setOption(SystemColorsDialog.PKG, "dialogradius", c);
                    syncEnabled(SYSTEMUI_PKG);
                    syncEnabled(SystemColorsDialog.PKG);
                    refreshCards();
                    mList.getAdapter().notifyDataSetChanged();
                    java.util.List<AppEntry> t = new ArrayList<>();
                    for (AppEntry e : mApps) if (e.ds && (SystemColorsDialog.PKG.equals(e.pkg) || SYSTEMUI_PKG.equals(e.pkg))) t.add(e);
                    if (t.isEmpty()) { onApply(SYSTEMUI_PKG, false); return; }
                    runAction(t, t.get(0).enabled ? ACT_ACTIVATE : ACT_DISABLE);
                })
                .setNegativeButton(R.string.btn_cancel, null));
    }

    /** Il tema di un bersaglio (colori di sistema / SystemUI) si accende da solo se si sceglie qualcosa. */
    private void syncEnabled(String pkg) {
        boolean any;
        if (SystemColorsDialog.PKG.equals(pkg)) {
            any = !ThemePrefs.getOption(pkg, "accent").isEmpty() || !ThemePrefs.getOption(pkg, "background").isEmpty()
                    || !ThemePrefs.getOption(pkg, "progress").isEmpty() || !ThemePrefs.getOption(pkg, "switch").isEmpty()
                    || !ThemePrefs.getOption(pkg, "dialogradius").isEmpty()
                    || !ThemePrefs.getOption(pkg, "toaststyle").isEmpty() || !ThemePrefs.getOption(pkg, "dialogstyle").isEmpty() || !ThemePrefs.getOption(pkg, "roundness").isEmpty() || !ThemePrefs.getOption(pkg, "volumetrack").isEmpty();
            ThemePrefs.setDarkShadowEnabled(pkg, any);
        } else {
            any = !ThemePrefs.getOption(pkg, "notifradius").isEmpty() || !ThemePrefs.getOption(pkg, "toastradius").isEmpty() || !ThemePrefs.getOption(pkg, "pinnum").isEmpty() || !ThemePrefs.getOption(pkg, "pinbg").isEmpty()
                    || !ThemePrefs.getOption(pkg, "pindots").isEmpty()
                    || !ThemePrefs.getOption(pkg, "icons").isEmpty() || !ThemePrefs.getIconColor("nav").isEmpty() || usesPinKeys(pkg) || !ThemePrefs.getOption(pkg, "pinkeybg").isEmpty() || !ThemePrefs.getOption(pkg, "pinkeyborder").isEmpty() || !ThemePrefs.getOption(pkg, "pinkeyaction").isEmpty() || !ThemePrefs.getOption(pkg, "roundness").isEmpty() || !ThemePrefs.getOption(pkg, "volumestyle").isEmpty();
            if (any) ThemePrefs.setDarkShadowEnabled(pkg, true);
        }
        for (AppEntry e : mApps) if (e.ds && e.pkg.equals(pkg)) e.enabled = ThemePrefs.isDarkShadowEnabled(pkg);
    }

    /** Interruttori OnePlus (Impostazioni ecc.): li ridisegna Oxydian, acceso da questa proprieta'. */
    private static void applySwitchProp() {
        String o = ThemePrefs.getOption(SystemColorsDialog.PKG, "switch");
        String v = o.isEmpty() ? "\"\"" : o.toLowerCase(java.util.Locale.ROOT);
        new Thread(() -> com.topjohnwu.superuser.Shell.cmd("setprop persist.oxytheme.switchstyle " + v).exec()).start();
    }

    private void openGroups(String pkg, String[] groups, int titleRes) {
        OptionGroupsDialog.show(this, pkg, groups, titleRes, () -> {
            if (Arrays.asList(groups).contains("roundness")) { applyRoundness(pkg); return; }
            if (Arrays.asList(groups).contains("switch")) applySwitchProp();
            syncEnabled(pkg);
            refreshCards();
            mList.getAdapter().notifyDataSetChanged();
            onApply(pkg, false);
        });
    }

    /** Tondezza degli angoli: la scelta vale per il sistema (framework) e, se c'e', anche per SystemUI (RisingOS no: li' non serve). */
    private void applyRoundness(String pkg) {
        String choice = ThemePrefs.getOption(pkg, "roundness");
        boolean sysUi = !SystemVariant.isRising();
        if (sysUi) { ThemePrefs.setOption(SYSTEMUI_PKG, "roundness", choice); syncEnabled(SYSTEMUI_PKG); }
        syncEnabled(pkg);
        refreshCards();
        mList.getAdapter().notifyDataSetChanged();
        List<AppEntry> t = new ArrayList<>();
        for (AppEntry e : mApps) if (e.ds && (pkg.equals(e.pkg) || (sysUi && SYSTEMUI_PKG.equals(e.pkg)))) t.add(e);
        if (!t.isEmpty()) runAction(t, t.get(0).enabled ? ACT_ACTIVATE : ACT_DISABLE);
    }

    /** Raggio dei toast di OxygenOS: li disegna SystemUI (toast_*_line_bg, misure oplus_toast_*_radius): stesso bersaglio delle notifiche. */
    private void applyToastRadius() {
        syncEnabled(SYSTEMUI_PKG);
        refreshCards();
        mList.getAdapter().notifyDataSetChanged();
        onApply(SYSTEMUI_PKG, false);
    }

    /** Stile del volume: lo sfondo e' di SystemUI, il fondo della barra e' un colore di sistema (framework): la scelta vale per tutti e due. */
    private void applyVolumeStyle() {
        String choice = ThemePrefs.getOption(SYSTEMUI_PKG, "volumestyle");
        ThemePrefs.setOption(SystemColorsDialog.PKG, "volumetrack", choice.isEmpty() ? "" : "Leanback");
        syncEnabled(SYSTEMUI_PKG);
        syncEnabled(SystemColorsDialog.PKG);
        refreshCards();
        mList.getAdapter().notifyDataSetChanged();
        List<AppEntry> t = new ArrayList<>();
        for (AppEntry e : mApps) if (e.ds && (SystemColorsDialog.PKG.equals(e.pkg) || SYSTEMUI_PKG.equals(e.pkg))) t.add(e);
        if (t.isEmpty()) { onApply(SYSTEMUI_PKG, false); return; }
        runAction(t, t.get(0).enabled ? ACT_ACTIVATE : ACT_DISABLE);
    }

    /** Pallino del colore a sinistra del testo. */
    private void setDot(TextView t, int color) {
        float d = getResources().getDisplayMetrics().density;
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(color | 0xFF000000);
        g.setStroke((int) (1.5f * d), 0x88FFFFFF);
        int size = (int) (16 * d);
        g.setSize(size, size);
        g.setBounds(0, 0, size, size);
        t.setCompoundDrawablesRelative(g, null, null, null);
        t.setCompoundDrawablePadding((int) (8 * d));
        t.setGravity(android.view.Gravity.CENTER_VERTICAL);
    }

    private void openStyles(String mode) {
        startActivity(new android.content.Intent(this, StyleActivity.class).putExtra("mode", mode));
    }

    /** Due card (accenti e sfondi per categoria): toccandole si sceglie la categoria e si apre l'elenco con i suoi colori. */
    private final TextView[] mSubCat = new TextView[2];
    private final List<List<ColorCategories.Cat>> mCats = new ArrayList<>();

    private void setupCategoryCards(TextView[] s) {
        android.widget.LinearLayout box = findViewById(R.id.cards_cats);
        mCats.clear();
        android.widget.LinearLayout row = new android.widget.LinearLayout(this);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        box.addView(row, new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        for (int which = 0; which < 2; which++) {
            final int w = which;
            final List<ColorCategories.Cat> cats = ColorCategories.load(this, which == 0 ? "accent" : "background");
            mCats.add(cats);
            row.addView(makeCard(which == 0 ? R.string.cat_accents_title : R.string.cat_backgrounds_title, s, () -> chooseCategory(w, cats)));
            mSubCat[which] = s[0];
        }
    }

    /** Pagina con le card delle categorie: la scelta torna qui e apre i colori di quella categoria. */
    private final androidx.activity.result.ActivityResultLauncher<android.content.Intent> mCatPage =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(), r -> {
                android.content.Intent data = r.getData();
                if (r.getResultCode() != RESULT_OK || data == null) return;
                int w = data.getIntExtra("which", 0), idx = data.getIntExtra("index", -1);
                if (w < 0 || w >= mCats.size() || idx < 0 || idx >= mCats.get(w).size()) return;
                ColorCategories.Cat c = mCats.get(w).get(idx);
                openColors(w, c.names, c.title);
            });

    private void chooseCategory(int which, List<ColorCategories.Cat> cats) {
        if (cats.isEmpty()) { openColors(which); return; }
        mCatPage.launch(new android.content.Intent(this, CategoriesActivity.class).putExtra("which", which));
    }

    /**
     * Un solo colore per le icone della barra di stato: Wi-Fi e segnale (scritto nei loro overlay) e la batteria
     * (colori di SystemUI creati al volo). Poi si riavvia l'interfaccia per vederlo.
     */
    /** Icone e orologio della barra di stato uno accanto all'altro, "% batteria" e "Bordo delle card" nella riga sotto. */
    private void arrangeStatusRows(boolean pure) {
        if (mClockColorRow == null || mBatPctCard == null) return;
        if (mStatusRowsPure != null) return;
        mStatusRowsPure = pure;
        android.widget.LinearLayout r6 = findViewById(R.id.cards_row6);
        for (View v : new View[]{mSbColorCard, mClockColorCard, mBatPctCard}) {
            if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
        }
        // stessa disposizione su OxygenOS e Android puro: icone e orologio vicini, sotto "% batteria"
        setCardHeight(mSbColorCard, ViewGroup.LayoutParams.MATCH_PARENT);
        setCardHeight(mClockColorCard, ViewGroup.LayoutParams.MATCH_PARENT);
        r6.addView(mSbColorCard);
        r6.addView(mClockColorCard);
        // l'altezza della riga sotto viene dalle card (con MATCH_PARENT e senza altro contenuto si schiaccia)
        setCardHeight(mBatPctCard, ViewGroup.LayoutParams.WRAP_CONTENT);
        mClockColorRow.addView(mBatPctCard);
        setCardHeight(mCardBorderCard, ViewGroup.LayoutParams.MATCH_PARENT);
        mClockColorRow.addView(mCardBorderCard);
        mClockColorRow.setVisibility(View.VISIBLE);
    }

    /** Sfocatura delle finestre accesa? (impostazione di sistema: 0 = accesa) */
    private boolean blurOn() {
        try {
            return android.provider.Settings.Global.getInt(getContentResolver(), "disable_window_blurs", 0) == 0;
        } catch (Throwable t) {
            return true;
        }
    }

    private void chooseCardBorder() {
        CardBorderDialog.show(this, mode -> new Thread(() -> {
            it.tugaia56.oxydiantheme.utils.CardBorder.set(mode);
            runOnUiThread(() -> {
                refreshCards();
                Toast.makeText(this, R.string.cardborder_apply, Toast.LENGTH_LONG).show();
            });
        }).start());
    }

    private void toggleBlur() {
        final boolean turnOff = blurOn();
        new Thread(() -> {
            com.topjohnwu.superuser.Shell.cmd("settings put global disable_window_blurs " + (turnOff ? 1 : 0)).exec();
            runOnUiThread(() -> {
                refreshCards();
                Toast.makeText(this, turnOff ? R.string.blur_now_off : R.string.blur_now_on, Toast.LENGTH_SHORT).show();
            });
        }).start();
    }

    /** Il modulo Oxydian e' installato? (senza root: basta il gestore dei pacchetti) */
    private boolean moduleInstalled() {
        try {
            getPackageManager().getPackageInfo("it.tugaia56.oxydian", 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Gruppi del tastierino PIN: OxygenOS (tastierino OnePlus) o Android puro (tastierino di sistema). */
    private static String[] pinGroups() {
        if (SystemVariant.isCos17()) return new String[]{"pinkeybg", "pinkeyborder", "pindots", "pinnum"};
        return SystemVariant.isPure() ? new String[]{"pinkeybg", "pinkeyaction", "pinkeyborder"} : new String[]{"pinbg", "pindots", "pinnum"};
    }

    private static void setCardHeight(View card, int h) {
        ViewGroup.LayoutParams lp = card.getLayoutParams();
        lp.height = h;
        card.setLayoutParams(lp);
    }

    private void clockColorDialog() { statusBarTextColorDialog("clock", R.string.card_clockcolor); }

    private void batPctColorDialog() { statusBarTextColorDialog("batpct", R.string.card_batpctcolor); }

    /**
     * Colore dell'orologio o del numero della batteria. Android puro: si riavvia l'interfaccia (una volta). OxygenOS: niente riavvio
     * (con i molti overlay di colore la barra di stato si bloccherebbe): il modulo lo applica al prossimo aggiornamento di ora/batteria.
     */
    private void statusBarTextColorDialog(String kind, int titleRes) {
        IconColorDialog.show(this, kind, titleRes, () -> {
            IconColorDialog.republish();
            refreshCards();
            if (SystemVariant.isPure()) {
                Toast.makeText(this, R.string.restart_ui_toast, Toast.LENGTH_SHORT).show();
                new Thread(() -> it.tugaia56.oxydiantheme.utils.UiRestart.run()).start();
            } else if ("clock".equals(kind)) {
                // un cambio d'ora fa ridisegnare subito l'orologio con il nuovo colore
                new Thread(() -> com.topjohnwu.superuser.Shell.cmd("am broadcast -a android.intent.action.TIME_SET >/dev/null 2>&1").exec()).start();
            }
        });
    }

    private void statusBarColorDialog() {
        IconColorDialog.show(this, "all", R.string.card_sbcolor, () -> {
            String n = ThemePrefs.getIconColor("all");
            ThemePrefs.setIconColor("wifi", n);
            ThemePrefs.setIconColor("mobile", n);
            IconColorDialog.republish();
            refreshCards();
            Toast.makeText(this, R.string.working, Toast.LENGTH_SHORT).show();
            final android.content.Context app = getApplicationContext();
            final boolean on = ThemePrefs.isDarkShadowEnabled(SystemColorsDialog.PKG);
            new Thread(() -> {
                StyleActivity.rebuildStale(app);
                if (!AospTheme.isAosp()) AospTheme.apply(app, on);
                runOnUiThread(() -> {
                    Toast.makeText(this, R.string.restart_ui_toast, Toast.LENGTH_SHORT).show();
                    new Thread(() -> it.tugaia56.oxydiantheme.utils.UiRestart.run()).start();
                });
            }).start();
        });
    }

    private void openColors(int which) { openColors(which, null, null); }

    private void openColors(int which, java.util.Set<String> only, String title) {
        SystemColorsDialog.show(this, which, color -> {
            for (AppEntry e : mApps) {
                if (e.ds && SystemColorsDialog.PKG.equals(e.pkg)) e.enabled = ThemePrefs.isDarkShadowEnabled(e.pkg);
            }
            mStatus.setTextColor(color);
            Tint.tree(findViewById(android.R.id.content));
            refreshCards();
            mList.getAdapter().notifyDataSetChanged();
            onApply(SystemColorsDialog.PKG, false);
        }, only, title);
    }

    private static String prettyPack(String n) {
        switch (n) {
            case "pui_v1": return "PUI v1";
            case "pui_v2": return "PUI v2";
            case "pui_v3": return "PUI v3";
            case "hos": return "HOS";
            case "oos": return "ColorOS / OOS";
            case "oos_stock": return "ColorOS / OOS Stock";
            default: return pretty(n);
        }
    }

    private static String pretty(String n) {
        if (n == null || n.isEmpty()) return "";
        if (n.equals("oneui")) return "One UI";
        StringBuilder sb = new StringBuilder();
        for (String p : n.split("_")) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(p.substring(0, 1).toUpperCase(Locale.ROOT)).append(p.substring(1));
        }
        return sb.toString();
    }

    /** Bordo accento e scelte attuali nelle schede. */
    private void refreshCards() {
        if (mStatus != null) mStatus.setTextColor(ThemePrefs.accentColor());
        tintBottomNav();
        tintFab();
        if (mMaster != null) mMaster.setButtonTintList(android.content.res.ColorStateList.valueOf(ThemePrefs.accentColor()));
        float d = getResources().getDisplayMetrics().density;
        for (View c : mCards) c.setBackground(CardBorderDialog.card(this, 14 * d, d, ThemePrefs.accentColor()));
        String def = getString(R.string.options_default);
        String acc = ThemePrefs.getOption(SystemColorsDialog.PKG, "accent");
        String bg = ThemePrefs.getOption(SystemColorsDialog.PKG, "background");
        for (int w = 0; w < 2 && w < mCats.size(); w++) {
            // colore scelto (se sta in una delle categorie) oppure quante categorie ci sono
            String cur = w == 0 ? acc : bg;
            boolean inCat = false;
            for (ColorCategories.Cat cat : mCats.get(w)) if (cat.names.contains(cur)) { inCat = true; break; }
            if (mSubCat[w] != null) mSubCat[w].setText(inCat ? SystemColorsDialog.displayName(this, cur, pretty(cur)) : getString(R.string.cat_categories, mCats.get(w).size()));
            if (mSubCat[w] != null) mSubCat[w].setTextColor(inCat ? ThemePrefs.accentColor() : getColor(R.color.text_dim));
        }
        mSubAccent.setText(acc.isEmpty() ? def : OptionGroupsDialog.CUSTOM.equals(acc) ? getString(R.string.opt_custom) : pretty(acc));
        mSubBg.setText(bg.isEmpty() ? def : OptionGroupsDialog.CUSTOM.equals(bg) ? getString(R.string.opt_custom) : SystemColorsDialog.displayName(this, bg, pretty(bg)));
        Integer ca = SystemColorsDialog.currentAccent(this), cb = SystemColorsDialog.currentBg(this);
        setDot(mSubAccent, ca != null ? ca : ThemePrefs.DEFAULT_ACCENT);
        setDot(mSubBg, cb != null ? cb : 0xFF1B2029);
        mSubAccent.setTextColor(ThemePrefs.accentColor());
        mSubBg.setTextColor(ThemePrefs.accentColor());
        String w = ThemePrefs.getStyle("WIFI1"), sg = ThemePrefs.getStyle("SIG1");
        mSubWifi.setText(w.isEmpty() ? def : pretty(w));
        mSubSignal.setText(sg.isEmpty() ? def : pretty(sg));
        // gli stili del segnale usano i nomi delle icone di OxygenOS: su Android puro (A17) non sono ancora adattati
        // RisingOS e crDroid hanno i loro stili per le icone Wi-Fi e segnale (Impostazioni): nel Theme restano solo per OxygenOS
        int wifiSigVis = SystemVariant.isPure() ? View.GONE : View.VISIBLE;
        if (mWifiCard != null) mWifiCard.setVisibility(wifiSigVis);
        if (mSignalCard != null) mSignalCard.setVisibility(wifiSigVis);
        // le card di Impostazioni si scelgono solo su Android puro (su OxygenOS le gestisce il tema di sistema)
        if (mSubCardBorder != null) mSubCardBorder.setText(CardBorderDialog.label(it.tugaia56.oxydiantheme.utils.CardBorder.mode()));
        if (mSCardsCard != null) mSCardsCard.setVisibility(SystemVariant.isPure() ? View.VISIBLE : View.GONE);
        if (mSubSCards != null) mSubSCards.setText(SettingsCards.label(this, ThemePrefs.getSettingsCards()));
        // su Android puro la scheda accanto (Pack Icone) e' nascosta: senza altezza propria la riga si schiaccia e il tastierino sparisce
        if (mPinCard != null) setCardHeight(mPinCard, SystemVariant.isPure() ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT);
        if (mIconPackCard != null) mIconPackCard.setVisibility(SystemVariant.isPure() ? View.GONE : View.VISIBLE);
        // la scheda Interruttori c'e' su tutte le ROM; su Android puro vale solo per le altre app (le app di sistema hanno interruttori di un altro tipo)
        if (mSwitchCard != null) mSwitchCard.setVisibility(View.VISIBLE);
        if (mSwitchSpacer != null) mSwitchSpacer.setVisibility(View.GONE);
        if (mBlurCard != null) mBlurCard.setVisibility(SystemVariant.isPure() ? View.VISIBLE : View.GONE);
        if (mSubBlur != null) {
            boolean bo = blurOn();
            mSubBlur.setText(bo ? R.string.gb_on : R.string.gb_off);
            mSubBlur.setTextColor(bo ? ThemePrefs.accentColor() : getColor(R.color.text_dim));
        }
        // notifiche, toast, dialog e bordo sfumato come overlay: solo su Android puro (RisingOS, crDroid, ecc.); su OxygenOS li fa il modulo Oxydian
        if (mNotifStyleRow != null) mNotifStyleRow.setVisibility(SystemVariant.isPure() ? View.VISIBLE : View.GONE);
        if (mDialogStyleRow != null) mDialogStyleRow.setVisibility(SystemVariant.isPure() ? View.VISIBLE : View.GONE);
        if (mNotifRadiusRow != null) mNotifRadiusRow.setVisibility(SystemVariant.isOos() ? View.VISIBLE : View.GONE);
        if (mRoundnessRow != null) mRoundnessRow.setVisibility(SystemVariant.isPure() && !SystemVariant.isRising() ? View.VISIBLE : View.GONE);   // Tondezza e Stile del volume: su RisingOS niente (SystemUI non e' del Theme)
        // Tondezza angoli: su RisingOS non si vede nessun effetto (le finestre di sistema hanno forme proprie e SystemUI non e' del Theme): scheda nascosta
        if (mRoundCard != null) mRoundCard.setVisibility(SystemVariant.isRising() ? View.GONE : View.VISIBLE);
        for (String pk : new String[]{SYSTEMUI_PKG, SystemColorsDialog.PKG}) {
            String rc = ThemePrefs.getOption(pk, "roundness");
            // RisingOS: niente tondezza; misure tolte dall'elenco (oltre 32 dp non si vede differenza): la scelta torna a Predefinito
            if (!rc.isEmpty() && (SystemVariant.isRising() || !OptionGroupsDialog.choices(this, pk, "roundness").contains(rc)))
                ThemePrefs.setOption(pk, "roundness", "");
        }
        // tasti del PIN: la scelta "Blur" e' stata tolta (colore trasparente: faceva andare in crash la schermata di blocco): torna a Predefinito
        for (String g : new String[]{"pinkeybg", "pinkeyaction"}) {
            String pv = ThemePrefs.getOption(SYSTEMUI_PKG, g);
            if (!pv.isEmpty() && !OptionGroupsDialog.CUSTOM.equals(pv) && !OptionGroupsDialog.choices(this, SYSTEMUI_PKG, g).contains(pv))
                ThemePrefs.setOption(SYSTEMUI_PKG, g, "");
        }
        if (SystemVariant.isRising()) {
            // stile del volume: stessa cosa, il pannello e' di SystemUI
            if (!ThemePrefs.getOption(SYSTEMUI_PKG, "volumestyle").isEmpty()) ThemePrefs.setOption(SYSTEMUI_PKG, "volumestyle", "");
            if (!ThemePrefs.getOption(SystemColorsDialog.PKG, "volumetrack").isEmpty()) ThemePrefs.setOption(SystemColorsDialog.PKG, "volumetrack", "");
        }
        if (SystemVariant.isOos()) {
            // scelte fatte in prove precedenti: via, cosi' al prossimo "Installa" gli overlay si rifanno senza questi stili
            for (String g : new String[]{"notifstyle", "volumestyle", "roundness"}) if (!ThemePrefs.getOption(SYSTEMUI_PKG, g).isEmpty()) ThemePrefs.setOption(SYSTEMUI_PKG, g, "");
            for (String g : new String[]{"toaststyle", "dialogstyle", "roundness", "volumetrack"}) if (!ThemePrefs.getOption(SystemColorsDialog.PKG, g).isEmpty()) ThemePrefs.setOption(SystemColorsDialog.PKG, g, "");
        }
        // Il menu di spegnimento in Compose (RisingOS: impostazione secure global_actions_use_compose_dialog=1) non usa questi
        // overlay: la scheda si nasconde e le scelte per quel menu stanno nel modulo Oxydian (Varie)
        boolean composeMenu = false;
        try { composeMenu = android.provider.Settings.Secure.getInt(getContentResolver(), "global_actions_use_compose_dialog", 0) == 1; } catch (Throwable ignored) {}
        boolean pmShown = SystemVariant.isPure() && !composeMenu;
        if (mPowerMenuCard != null) mPowerMenuCard.setVisibility(pmShown ? View.VISIBLE : View.GONE);
        // RisingOS: senza il menu di spegnimento nel Theme, la Card di Impostazioni sale nella riga del tastierino PIN; altrove resta nella sua riga
        boolean cardsInPinRow = SystemVariant.isRising() && !pmShown;
        if (mSCardsCard != null && mRow3 != null && mRow3b != null) {
            ViewGroup want = cardsInPinRow ? mRow3 : mRow3b;
            if (mSCardsCard.getParent() != want) {
                if (mSCardsCard.getParent() instanceof ViewGroup) ((ViewGroup) mSCardsCard.getParent()).removeView(mSCardsCard);
                if (cardsInPinRow) {
                    setCardHeight(mSCardsCard, ViewGroup.LayoutParams.WRAP_CONTENT);
                    mRow3.addView(mSCardsCard, mRow3.indexOfChild(mIconPackSpacer));
                } else {
                    mRow3b.addView(mSCardsCard, 0);
                }
            }
        }
        // nella riga del tastierino PIN: il posto libero serve solo quando non ci sono altre schede accanto
        if (mIconPackSpacer != null) mIconPackSpacer.setVisibility(SystemVariant.isPure() && !pmShown && !cardsInPinRow ? View.VISIBLE : View.GONE);
        if (mSubPowerMenu != null) mSubPowerMenu.setText(OptionGroupsDialog.summary(this, SYSTEMUI_PKG, "pmbg", "pmborder", "pmbtnborder"));
        if (mSubNotifStyle != null) mSubNotifStyle.setText(OptionGroupsDialog.summary(this, SYSTEMUI_PKG, "notifstyle"));
        if (mSubVolume != null) mSubVolume.setText(OptionGroupsDialog.summary(this, SYSTEMUI_PKG, "volumestyle"));
        if (mSubNotifRadius != null) updateNotifRadiusCard();
        if (SystemVariant.isOos() && mNotifRadiusRow != null) {
            // il modulo con uno stile notifiche acceso usa il suo raggio: la scheda si spegne con una scritta
            com.topjohnwu.superuser.Shell.cmd("echo n=$(getprop persist.obsidian.dst.notif_preset)", "echo t=$(getprop persist.obsidian.dst.toast_preset)", "echo d=$(getprop persist.obsidian.dst.dlg_preset)", "echo c=$(getprop persist.obsidian.dst.corner_on)").submit(r -> {
                boolean pn = false, pt = false, pd = false, cornerOff = false, cornerOn = false;
                for (String line : r.getOut()) {
                    String l = line.trim();
                    if (l.startsWith("n=")) pn = l.length() > 2;
                    else if (l.startsWith("t=")) pt = l.length() > 2;
                    else if (l.startsWith("d=")) pd = l.length() > 2;
                    else if (l.equals("c=1")) cornerOn = true;
                    else if (l.equals("c=0")) cornerOff = true;   // interruttore "Raggio angoli del modulo" spento: il raggio lo decide il Theme
                }
                // raggio notifiche: con l'interruttore del modulo acceso lo decide il modulo anche con stile "Nessuno";
                // idem toast e finestre (dal 2026-11-21 il modulo applica il raggio anche senza stile)
                final boolean fn = cornerOn, ft = cornerOn, fd = cornerOn;
                runOnUiThread(() -> {
                    if (fn != mModuleNotifStyleOn || ft != mModuleToastStyleOn || fd != mModuleDialogStyleOn) {
                        mModuleNotifStyleOn = fn; mModuleToastStyleOn = ft; mModuleDialogStyleOn = fd;
                        updateNotifRadiusCard();
                    }
                });
            });
        }
        if (mSubToastStyle != null) mSubToastStyle.setText(OptionGroupsDialog.summary(this, SystemColorsDialog.PKG, "toaststyle"));
        if (mSubGradBorder != null) mSubGradBorder.setText(GradBorderDialog.summary(this));
        if (mSubDialogStyle != null) mSubDialogStyle.setText(OptionGroupsDialog.summary(this, SystemColorsDialog.PKG, "dialogstyle"));
        if (mSubRoundness != null) mSubRoundness.setText(OptionGroupsDialog.summary(this, SystemColorsDialog.PKG, "roundness"));
        String nv = ThemePrefs.getStyle("NAV1");
        mSubNav.setText(nv.isEmpty() ? def : pretty(nv));
        if (mSubSbColor != null) mSubSbColor.setText(IconColorDialog.summary(this, "all"));
        // colori separati di orologio e numero della batteria (li applica il modulo Oxydian)
        arrangeStatusRows(SystemVariant.isPure());
        if (mSubClockColor != null) mSubClockColor.setText(IconColorDialog.summary(this, "clock"));
        if (mSubBatPct != null) mSubBatPct.setText(IconColorDialog.summary(this, "batpct"));
        if (mSubVariant != null) {
            mSubVariant.setText(SystemVariant.label(this, ThemePrefs.getSystemVariant()) + "\n" + getString(R.string.card_variant_sub));
        }
        if (mBackupRowsRefresh != null) mBackupRowsRefresh.run();
        if (mSubTasker != null)
            mSubTasker.setText(ThemePrefs.isTaskerEnabled() ? R.string.state_on_simple : R.string.state_off);
        if (mSubVideo != null) {
            boolean video = VideoWallpaperDialog.active(this);
            mSubVideo.setText(video ? R.string.state_on_simple : R.string.state_off);
            mSubVideo.setTextColor(video ? ThemePrefs.accentColor() : getColor(R.color.text_dim));
        }
        if (mSubDefaultTab != null) {
            String[] names = {getString(R.string.tab_themes), getString(R.string.tab_colors), getString(R.string.tab_icons), getString(R.string.tab_info)};
            mSubDefaultTab.setText(names[Math.max(0, Math.min(3, ThemePrefs.getDefaultTab()))]);
        }
        mSubProgress.setText(OptionGroupsDialog.summary(this, SystemColorsDialog.PKG, "progress"));
        {
            // "In uso: nome" subito sotto il titolo (nome nel colore dell'accento), poi la descrizione
            String name = OptionGroupsDialog.summary(this, SystemColorsDialog.PKG, "switch");
            String line = getString(R.string.switch_in_use, name);
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(line);
            sb.setSpan(new android.text.style.ForegroundColorSpan(getColor(R.color.text)), 0, line.length(), 0);   // "In uso:" bianco
            int st = line.length() - name.length();
            if (st >= 0) sb.setSpan(new android.text.style.ForegroundColorSpan(ThemePrefs.accentColor()), st, line.length(), 0);
            mSubSwitch.setText(sb);
        }
        mSubPin.setText(OptionGroupsDialog.summary(this, SYSTEMUI_PKG, pinGroups()));
        boolean hideOn = !ThemePrefs.getOption(SYSTEMUI_PKG, "icons").isEmpty();
        mSubActivity.setText(hideOn ? getString(R.string.state_on_full) : getString(R.string.state_off));
        mSubActivity.setTextColor(hideOn ? ThemePrefs.accentColor() : getColor(R.color.text_dim));
        setDot(mSubActivity, hideOn ? ThemePrefs.accentColor() : 0xFF555A66);
        String ic = ThemePrefs.getStyle("ICON1");
        mSubSettings.setText(ic.isEmpty() ? def : prettyPack(ic));
        // pagina Mods: il nome scelto sotto il titolo nel colore dell'accento (come "Icone attività di rete")
        int accent = ThemePrefs.accentColor();
        for (TextView sub : new TextView[]{mSubWifi, mSubSignal, mSubSCards, mSubPowerMenu, mSubNotifStyle, mSubVolume, mSubToastStyle,
                mSubGradBorder, mSubDialogStyle, mSubRoundness, mSubNav, mSubProgress, mSubPin, mSubSettings}) {
            if (sub != null) sub.setTextColor(accent);
        }
        if (mSubCardBorder != null) mSubCardBorder.setTextColor(it.tugaia56.oxydiantheme.utils.CardBorder.borderless() ? getColor(R.color.text_dim) : accent);
        if (mSubTasker != null) mSubTasker.setTextColor(ThemePrefs.isTaskerEnabled() ? accent : getColor(R.color.text_dim));
        if (mSubVariant != null) accentFirstLine(mSubVariant, accent);   // sotto c'e' la spiegazione, resta grigia
    }

    private void accentFirstLine(TextView sub, int accent) {
        String text = sub.getText().toString();
        int end = text.indexOf('\n');
        android.text.SpannableString s = new android.text.SpannableString(text);
        s.setSpan(new android.text.style.ForegroundColorSpan(accent), 0, end < 0 ? text.length() : end, 0);
        sub.setText(s);
    }

    @Override
    protected void onResume() {
        super.onResume();
        sActivity = this;
        if (mBusy) busyShow();
        else { busyHide(); showRestartDialogIfPending(); }
        if (mSubAccent != null) refreshCards();
        refreshStates();
        if (ThemePrefs.isNavPending() && !mBusy) {
            // colore icone navigazione cambiato nella pagina Icone: rifa SystemUI e riavvia l'interfaccia
            ThemePrefs.setNavPending(false);
            mRestartUiAfter = true;
            syncEnabled(SYSTEMUI_PKG);
            mList.getAdapter().notifyDataSetChanged();
            onApply(SYSTEMUI_PKG, false);
        }
    }

    /** Legge lo stato reale di ogni overlay (attivo, solo installato, da riavviare, non valido). */
    private void refreshStates() {
        new Thread(() -> {
            Map<String, Integer> st = new HashMap<>();
            try {
                Set<String> store = new HashSet<>();
                for (String f : Shell.cmd("ls " + it.tugaia56.oxydiantheme.utils.ModuleConstants.STORE_DIR).exec().getOut())
                    store.add(f.trim().replace(".apk", ".overlay"));
                Set<String> live = new HashSet<>();
                for (String f : Shell.cmd("ls " + it.tugaia56.oxydiantheme.utils.ModuleConstants.SYSTEM_OVERLAY_DIR + " | grep " + ThemeCompiler.PREFIX).exec().getOut())
                    live.add(f.trim().replace(".apk", ".overlay"));
                Map<String, String> sys = new HashMap<>();
                for (String line : Shell.cmd("cmd overlay list | grep " + ThemeCompiler.PREFIX).exec().getOut()) {
                    line = line.trim();
                    if (line.length() > 4) sys.put(line.substring(3).trim(), line.substring(0, 3));
                }
                for (AppEntry e : new ArrayList<>(mApps)) {
                    String ov = e.overlay();
                    String m = sys.get(ov);
                    int s;
                    if ("[x]".equals(m)) s = ST_ACTIVE;
                    else if ("[ ]".equals(m)) s = (!store.isEmpty() && !store.contains(ov)) ? ST_NONE : ST_DISABLED;   // spento e tolto dallo store = disinstallato (il sistema lo ricorda fino al riavvio)
                    else if (m != null && live.contains(ov)) s = ST_INVALID;  // "---" ma l'APK c'e': davvero non valido
                    else if (store.contains(ov)) s = ST_REBOOT;  // APK pronto, il sistema non lo conosce ancora
                    else if (m != null) s = store.isEmpty() ? ST_DISABLED : ST_NONE;   // tolto dallo store (disinstallato): il sistema lo ricorda fino al riavvio, ma per noi non c'e' piu'
                    else s = ST_NONE;
                    st.put(e.name, s);
                }
            } catch (Throwable ignored) {}
            new Handler(Looper.getMainLooper()).post(() -> {
                mState.clear();
                mState.putAll(st);
                if (mPreselectActive && !mVisible.isEmpty()) {
                    mPreselectActive = false;
                    mSelected.clear();
                    for (AppEntry e : mVisible) {
                        Integer state = mState.get(e.name);
                        if (state != null && state == ST_ACTIVE) mSelected.add(e.name);
                    }
                }
                mList.getAdapter().notifyDataSetChanged();
            });
        }).start();
    }

    /** Avviso di benvenuto: si mostra una volta sola, con una breve spiegazione di cosa fa l'app. */
    private void showWelcome() {
        if (isFinishing()) return;
        TextView body = new TextView(this);
        body.setText(getString(R.string.welcome_body).replace("\\n", "\n"));
        body.setTextColor(getColor(R.color.text));
        body.setTextSize(15);
        int pad = (int) (22 * getResources().getDisplayMetrics().density);
        body.setPadding(pad, pad / 2, pad, 0);
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.welcome_title)
                .setView(scroll(body))
                .setNeutralButton(R.string.btn_legend, (d, w) -> showLegend())
                .setPositiveButton(R.string.welcome_ok, null));
    }

    // ── Legenda dei colori ───────────────────────────────────────────────────

    private android.widget.ScrollView scroll(View v) {
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(v);
        return sv;
    }

    private void showLegend() {
        int[][] rows = {
                {ThemePrefsAccent(), R.string.state_active, R.string.legend_active_desc},
                {getColor(R.color.state_disabled), R.string.state_disabled, R.string.legend_disabled_desc},
                {getColor(R.color.state_not_active), R.string.state_reboot, R.string.legend_reboot_desc},
                {getColor(R.color.state_invalid), R.string.state_invalid, R.string.legend_invalid_desc},
                {getColor(R.color.state_not_installed), R.string.state_none, R.string.legend_none_desc},
        };
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        TextView how = new TextView(this);
        how.setText(R.string.notice);
        how.setTextColor(getColor(R.color.text));
        how.setTextSize(14);
        box.addView(how);
        // benvenuto: interruttore sempre qui, e pulsante per rivederlo subito
        android.widget.CheckBox welcomeCb = new android.widget.CheckBox(this);
        welcomeCb.setText(R.string.welcome_option);
        welcomeCb.setTextColor(getColor(R.color.text));
        welcomeCb.setTextSize(15);
        welcomeCb.setButtonTintList(android.content.res.ColorStateList.valueOf(ThemePrefs.accentColor()));
        welcomeCb.setChecked(ThemePrefs.isWelcomeOnStart());
        welcomeCb.setOnCheckedChangeListener((b, on) -> ThemePrefs.setWelcomeOnStart(on));
        welcomeCb.setPadding(0, pad / 2, 0, 0);
        box.addView(welcomeCb);
        TextView welcomeNow = new TextView(this);
        welcomeNow.setText(R.string.welcome_show_now);
        welcomeNow.setTextColor(ThemePrefs.accentColor());
        welcomeNow.setTextSize(15);
        welcomeNow.setPadding(0, pad / 2, 0, pad / 4);
        welcomeNow.setOnClickListener(v -> showWelcome());
        box.addView(welcomeNow);
        TextView legendTitle = new TextView(this);
        legendTitle.setText(R.string.legend_title);
        legendTitle.setTextColor(ThemePrefs.accentColor());
        legendTitle.setTextSize(15);
        legendTitle.setPadding(0, pad, 0, 0);
        box.addView(legendTitle);
        for (int[] r : rows) {
            TextView name = new TextView(this);
            name.setText(r[1]);
            name.setTextColor(r[0]);
            name.setTextSize(16);
            name.setPadding(0, pad / 2, 0, 0);
            TextView desc = new TextView(this);
            desc.setText(r[2]);
            desc.setTextColor(getColor(R.color.text_dim));
            desc.setTextSize(13);
            box.addView(name);
            box.addView(desc);
        }
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.info_title)
                .setView(scroll(box))
                .setPositiveButton(R.string.legend_close, null));
    }

    private static int ThemePrefsAccent() {
        return ThemePrefs.accentColor();
    }

    // ── Modulo root ──────────────────────────────────────────────────────────

    private void setupModuleAsync() {
        mStatus.setText("…");
        new Thread(() -> {
            String msg;
            if (!ModuleSetup.hasRoot()) {
                msg = getString(R.string.status_no_root);
            } else {
                try {
                    msg = ModuleSetup.ensure() ? getString(R.string.status_reboot) : getString(R.string.status_ok);
                } catch (Throwable t) {
                    msg = String.valueOf(t);
                }
            }
            final String m = msg;
            new Handler(Looper.getMainLooper()).post(() -> mStatus.setText(m));
        }).start();
    }

    // ── Elenco ───────────────────────────────────────────────────────────────

    /** App di sistema che il PackageManager dell'app non vede (pacchetto -> nome da mostrare). */
    private static final java.util.Map<String, String> PM_BLIND = new java.util.HashMap<>();
    static { PM_BLIND.put("org.lineageos.aperture", "Fotocamera (Aperture)"); }

    private static boolean rootHasPackage(String pkg) {
        try {
            for (String l : com.topjohnwu.superuser.Shell.cmd("pm list packages " + pkg).exec().getOut()) if (l.trim().equals("package:" + pkg)) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    private void loadApps() {
        if (SystemVariant.needsDetect()) {
            // il riconoscimento usa la shell: fuori dal thread principale, poi si ricarica l'elenco
            new Thread(() -> {
                SystemVariant.detect();
                runOnUiThread(() -> { loadApps(); refreshCards(); });
            }).start();
        }
        mApps.clear();
        PackageManager pm = getPackageManager();
        try {
            String[] dirs = getAssets().list("CompileOnDemand");
            if (dirs != null) for (String pkg : dirs) {
                String[] sub = getAssets().list("CompileOnDemand/" + pkg);
                if (sub == null || !Arrays.asList(sub).contains("APP")) continue;
                // su Android puro (verificato su crDroid, A17) il sistema li rifiuta ("non valido"): IntentResolver non ha le
                // risorse dichiarate modificabili, Telecom ha spostato le sue in un altro pacchetto
                // ColorOS 17 (Android 17) uguale: le due righe spariscono e un overlay rimasto da prima si toglie
                if ((SystemVariant.isPure() || SystemVariant.isCos17()) && PURE_UNSUPPORTED.contains(pkg)) {
                    if (SystemVariant.isCos17() && ThemePrefs.isAppEnabled(pkg)) {
                        ThemePrefs.setAppEnabled(pkg, false);
                        ThemeCompiler.removeNamedApks(java.util.Collections.singletonList(ThemeCompiler.overlayName(pkg)));
                    }
                    continue;
                }
                // traduzione delle Impostazioni di RisingOS: solo su RisingOS (altrove le sue scritte non esistono)
                if ("com.android.settings".equals(pkg) && !SystemVariant.isRising()) continue;
                // traduzione di SystemUI: solo su RisingOS e senza riga propria (si fa insieme a quella delle Impostazioni)
                if (SYSTEMUI_PKG.equals(pkg) && !SystemVariant.isRising()) continue;
                try {
                    ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                    mApps.add(new AppEntry(pkg, String.valueOf(pm.getApplicationLabel(ai)), ThemePrefs.isAppEnabled(pkg)));
                } catch (PackageManager.NameNotFoundException ignored) {
                    // app non installata: nessuna riga
                    // alcune app di sistema (Fotocamera/Aperture su RisingOS) non sono visibili al PackageManager dell'app anche con
                    // QUERY_ALL_PACKAGES: si controlla con root e si usa un nome fisso
                    String alt = PM_BLIND.get(pkg);
                    if (alt != null && rootHasPackage(pkg)) {
                        mApps.add(new AppEntry(pkg, alt, ThemePrefs.isAppEnabled(pkg)));
                        it.tugaia56.oxydiantheme.utils.OxyLog.log("loadApps: " + pkg + " aggiunta con root come " + alt);
                    }
                }
            }
        } catch (Exception ignored) {}
        // varianti create dall'utente: una riga in piu' per ognuna, accanto all'app
        List<AppEntry> variants = new ArrayList<>();
        for (AppEntry b : mApps) {
            if (b.ds) continue;
            for (int id : ThemePrefs.getVariantIds(b.pkg))
                variants.add(new AppEntry(b.pkg, b.label + " \u00b7 " + variantDisplay(b.pkg, id), b.label, id, ThemePrefs.isAppEnabled(b.pkg + "#" + id)));
        }
        mApps.addAll(variants);
        // riga base disinstallata dall'utente mentre esistono varianti: sparisce dalla vista (le varianti restano)
        mApps.removeIf(e -> e.vid == 0 && !e.ds && ThemePrefs.isBaseHidden(e.pkg) && !ThemePrefs.getVariantIds(e.pkg).isEmpty());
        mApps.sort(Comparator.comparing(e -> e.label.toLowerCase(Locale.ROOT)));
        List<AppEntry> dsList = new ArrayList<>();
        for (String[] t : DS_TARGETS) {
            // le Impostazioni dell'overlay sono fatte per OxygenOS: su Android puro (crDroid, ecc.) cambierebbero i colori
            // delle icone dell'elenco (cerchio e simbolo dello stesso accento) senza che serva
            if ("SST".equals(t[1]) && SystemVariant.isPure()) continue;
            // su RisingOS la voce "UI di sistema" non serve: nascosta anche qui
            if ("SUT".equals(t[1]) && SystemVariant.isRising()) continue;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(t[0], 0);
                dsList.add(new AppEntry(t[0], "android".equals(t[0]) ? getString(R.string.system_colors) : String.valueOf(pm.getApplicationLabel(ai)), t[1],
                        ThemePrefs.isDarkShadowEnabled(t[0])));
            } catch (PackageManager.NameNotFoundException ignored) {
                // bersaglio non presente su questo telefono
            }
        }
        mApps.addAll(dsList);
        mApps.sort(Comparator.comparing(e -> e.label.toLowerCase(Locale.ROOT)));
        mVisible.clear();
        for (AppEntry e : mApps) if (!(e.ds && SystemColorsDialog.PKG.equals(e.pkg)) && !isHiddenSysUi(e)) mVisible.add(e);
        mList.getAdapter().notifyDataSetChanged();
        updateNotice();
        mList.post(this::checkRomChanged);   // dopo che la finestra e' pronta
    }

    private void updateNotice() {
        int selected = 0;
        for (AppEntry e : mApps) if (e.enabled) selected++;
        mWarnCount = selected;
        if (mWarn != null) mWarn.setVisibility(selected > 10 && mTab == R.id.nav_themes ? View.VISIBLE : View.GONE);
    }

    private void showWarning() {
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.warn_title)
                .setMessage(getString(R.string.many_warning, mWarnCount))
                .setPositiveButton(android.R.string.ok, null));
    }

    /** Aperto dal modulo per rifare i temi: si spuntano quelli accesi appena si conosce il loro stato. */
    private boolean mPreselectActive;

    /** Voci spuntate (solo per la prossima azione: si svuotano dopo Attiva / Disattiva / Rimuovi). */
    private final Set<String> mSelected = new HashSet<>();

    private void setAll(boolean on) {
        if (mBusy) { syncMaster(); return; }
        mSelected.clear();
        if (on) for (AppEntry e : mVisible) mSelected.add(e.name);
        mList.getAdapter().notifyDataSetChanged();
    }

    /** Spunta solo le voci il cui overlay non e' attivo (mai installato o spento); quelle attive restano libere. */
    private void selectInactive() {
        if (mBusy) return;
        closeFab();
        mSelected.clear();
        int n = 0;
        for (AppEntry e : mVisible) {
            Integer st = mState.get(e.name);
            if (st == null || st == ST_NONE || st == ST_DISABLED) { mSelected.add(e.name); n++; }
        }
        mList.getAdapter().notifyDataSetChanged();
        syncMaster();
        Toast.makeText(this, n == 0 ? getString(R.string.select_inactive_none)
                : getResources().getQuantityString(R.plurals.select_inactive_done, n, n), Toast.LENGTH_SHORT).show();
    }

    /** Numero delle voci spuntate nel FAB: a pillola con il numero quando ce n'e' almeno una. */
    private void updateFabCount() {
        com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton fab = findViewById(R.id.fab);
        if (fab == null) return;
        int n = 0;
        for (AppEntry e : mVisible) if (mSelected.contains(e.name)) n++;
        if (n > 0) {
            fab.setText(getResources().getQuantityString(R.plurals.fab_count, n, n));
            fab.extend();
        } else {
            fab.shrink();
        }
    }

    /** Il check generale e' spuntato solo se tutte le voci visibili sono spuntate. */
    private void syncMaster() {
        updateFabCount();
        if (mMaster == null) return;
        boolean all = !mVisible.isEmpty();
        for (AppEntry e : mVisible) if (!mSelected.contains(e.name)) { all = false; break; }
        mSyncMaster = true;
        mMaster.setChecked(all);
        mSyncMaster = false;
    }

    private class Adapter extends RecyclerView.Adapter<Adapter.VH> {
        class VH extends RecyclerView.ViewHolder {
            final TextView name, pkg, opts, stat;
            final Button opt;
            final android.widget.CheckBox sw;
            VH(View v) {
                super(v);
                opt = v.findViewById(R.id.opt);
                name = v.findViewById(R.id.name);
                pkg = v.findViewById(R.id.pkg);
                opts = v.findViewById(R.id.opts);
                stat = v.findViewById(R.id.stat);
                sw = v.findViewById(R.id.sw);
            }
        }

        @NonNull @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_app, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int pos) {
            AppEntry e = mVisible.get(pos);
            h.name.setText(rowLabel(e));
            h.pkg.setText(e.pkg);
            String lines = e.ds ? "" : optionLines(e);
            h.opts.setText(lines);
            h.opts.setTextColor(it.tugaia56.oxydiantheme.utils.ThemePrefs.accentColor());
            h.opts.setVisibility(lines.isEmpty() ? View.GONE : View.VISIBLE);
            Integer stObj = mState.get(e.name);
            int stv = stObj == null ? ST_NONE : stObj;
            int color; int label;
            switch (stv) {
                case ST_ACTIVE:   color = it.tugaia56.oxydiantheme.utils.ThemePrefs.accentColor(); label = R.string.state_active; break;
                case ST_DISABLED: color = getColor(R.color.state_disabled); label = R.string.state_disabled; break;
                case ST_REBOOT:   color = getColor(R.color.state_not_active); label = R.string.state_reboot; break;
                case ST_INVALID:  color = getColor(R.color.state_invalid); label = R.string.state_invalid; break;
                default:          color = getColor(R.color.state_not_installed); label = R.string.state_none; break;
            }
            h.name.setTextColor(color);
            h.stat.setTextColor(color);
            h.stat.setText(getString(label));
            h.sw.setButtonTintList(android.content.res.ColorStateList.valueOf(ThemePrefs.accentColor()));
            h.sw.setOnCheckedChangeListener(null);
            h.sw.setChecked(mSelected.contains(e.name));
            h.sw.setOnCheckedChangeListener((b, checked) -> {
                if (checked) mSelected.add(e.name); else mSelected.remove(e.name);
                syncMaster();
            });
            boolean hasOpt = !e.ds && !optionGroups(MainActivity.this, e.pkg).isEmpty();
            h.opt.setVisibility(hasOpt ? View.VISIBLE : View.GONE);
            Tint.button((com.google.android.material.button.MaterialButton) h.opt);
            h.opt.setOnClickListener(v -> showOptions(e));
            // tocco sulla riga = spunta (come in Substratum)
            h.itemView.setOnClickListener(v -> h.sw.toggle());
        }

        @Override
        public int getItemCount() { return mVisible.size(); }
    }

    // ── Opzioni dei temi ─────────────────────────────────────────────────────

    static class OptGroup {
        String id, title;
        List<String> choices = new ArrayList<>();
    }

    private static final Map<String, List<OptGroup>> mOptCache = new HashMap<>();

    static List<OptGroup> optionGroups(Context ctx, String pkg) {
        List<OptGroup> cached = mOptCache.get(pkg);
        if (cached != null) return cached;
        List<OptGroup> out = new ArrayList<>();
        // la variante non e' ancora nota: l'elenco non si tiene in memoria (dipende da OxygenOS / Android puro)
        if (SystemVariant.isKnown()) mOptCache.put(pkg, out);
        try {
            String base = "CompileOnDemand/" + pkg + "/OPT";
            String[] groups = ctx.getAssets().list(base);
            if (groups == null) return out;
            Arrays.sort(groups);
            for (String g : groups) {
                // menu di spegnimento: esiste solo su Android puro
                if (("pmbg".equals(g) || "pmborder".equals(g) || "pmbtnborder".equals(g)) && SystemVariant.isOos()) continue;
                // tastierino PIN: OxygenOS ha le sue scelte (pinbg, pindots, pinnum), Android puro quelle dei tasti di sistema (pinkey*)
                if (("pinbg".equals(g) || "pindots".equals(g) || "pinnum".equals(g)) && SystemVariant.isPure()) continue;
                // ColorOS 17: sfondo e bordo dei tasti separati (li mette sui tasti il modulo Oxydian) al posto di "pinbg"
                boolean cos17Key = SystemVariant.isCos17() && ("pinkeybg".equals(g) || "pinkeyborder".equals(g));
                if (g.startsWith("pinkey") && SystemVariant.isOos() && !cos17Key) continue;
                if ("pinbg".equals(g) && SystemVariant.isCos17()) continue;
                // stili di notifiche, toast e dialog: solo Android puro (su OxygenOS li fa il modulo)
                if (("notifstyle".equals(g) || "toaststyle".equals(g) || "dialogstyle".equals(g) || "roundness".equals(g) || "volumestyle".equals(g) || "volumetrack".equals(g)) && SystemVariant.isOos()) continue;
                if (("roundness".equals(g) || "volumestyle".equals(g) || "volumetrack".equals(g)) && SystemVariant.isRising()) continue;
                String[] items = ctx.getAssets().list(base + "/" + g);
                if (items == null) continue;
                OptGroup og = new OptGroup();
                og.id = g;
                og.title = g;
                Arrays.sort(items);
                for (String item : items) {
                    if (item.equals("title.txt")) {
                        try (java.io.InputStream in = ctx.getAssets().open(base + "/" + g + "/title.txt")) {
                            og.title = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
                        }
                    } else {
                        og.choices.add(item);
                    }
                }
                if (!og.choices.isEmpty() || appAllowsCustom(pkg, g)) out.add(og);
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Scelte attuali sotto forma di testo (entra nella firma: se cambiano, il tema va rifatto). */
    static String optsKey(Context ctx, String pkg, boolean ds) { return optsKey(ctx, pkg, ds, pkg); }

    static String optsKey(Context ctx, String pkg, boolean ds, String key) {
        StringBuilder sb = new StringBuilder();
        if (ds && SystemColorsDialog.PKG.equals(pkg)) {
            sb.append("|tw=").append(ThemePrefs.getAccSat()).append(',').append(ThemePrefs.getBgSat())
                    .append(',').append(ThemePrefs.getBgLight());
        }
        if (ds && SYSTEMUI_PKG.equals(pkg)) sb.append("|nav=").append(ThemePrefs.getIconColor("nav")).append("|pmv=2");   // pmv: versione dei colori del menu di spegnimento (Emergenza rosso fisso)
        for (OptGroup g : optionGroups(ctx, pkg)) {
            String c = ThemePrefs.getOption(key, g.id);
            sb.append('|').append(g.id).append('=').append(c);
            if (OptionGroupsDialog.CUSTOM.equals(c)) sb.append(String.format("#%08X", ThemePrefs.getCustomColor(key + "_" + g.id)));
            if (SystemColorsDialog.TRANSPARENCY_CUSTOM.equals(c)) sb.append('@').append(ThemePrefs.getTransparency());
        }
        if (usesGrad(pkg)) sb.append("|grad=").append(String.join(",", gradValues(pkg))).append(GradBorder.isOn() ? "@" + GradBorder.overlayAngle() : "");
        if (usesPinKeys(pkg)) sb.append("|pk=v1");
        if (SoundProfileColors.PKG.equals(pkg) && SoundProfileColors.followsColours())
            sb.append("|tint=").append(ThemePrefs.accentColor()).append(',').append(SystemColorsDialog.effBg(ctx));
        if (SwiftKeyPatch.PKG.equals(pkg) && !ThemePrefs.getOption(key, SwiftKeyPatch.KEYS).isEmpty())
            sb.append("|kbacc=").append(SystemColorsDialog.effAccent(ctx));
        return sb.toString();
    }

    /** Colore del bordo del menu di spegnimento: "Accento", colore libero o nessuno (trasparente). */
    private static String pmBorderValue(String pkg, String group, String sel) {
        if (OptionGroupsDialog.CUSTOM.equals(sel)) return hex8(0xFF000000 | (ThemePrefs.getCustomColor(pkg + "_" + group) & 0xFFFFFF));
        if ("Accento".equals(sel)) return "@*android:color/accent_material_dark";
        return "#00000000";
    }

    private static String hex8(int c) { return String.format("#%08X", c); }

    /** Colori a scelta libera del PIN (stesse risorse che creava Oxydian), o null se non servono. */
    /** Una scelta del tastierino PIN di sistema (Android puro) e' attiva? */
    static boolean usesPinKeys(String pkg) {
        if (!SYSTEMUI_PKG.equals(pkg) || !SystemVariant.isPure()) return false;
        return !ThemePrefs.getOption(pkg, "pinkeyborder").isEmpty();
    }

    /** Bordo dei tasti del tastierino PIN di sistema (colore e forma dei tasti li anima il codice di SystemUI: restano quelli di sistema). */
    static String pinKeyValues(Context ctx, String pkg) {
        if (SYSTEMUI_PKG.equals(pkg) && SystemVariant.isCos17()) return cos17PinKeyValues(ctx, pkg);
        if (!SYSTEMUI_PKG.equals(pkg) || !SystemVariant.isPure()) return "";
        StringBuilder out = new StringBuilder();
        // tasti Indietro e Invio: colore di sfondo proprio di SystemUI (di serie semitrasparente)
        String act = ThemePrefs.getOption(pkg, "pinkeyaction");
        if (!act.isEmpty()) {
            String v;
            if (OptionGroupsDialog.CUSTOM.equals(act)) v = hex8(0xFF000000 | (ThemePrefs.getCustomColor(pkg + "_pinkeyaction") & 0xFFFFFF));
            else if ("Nero".equals(act)) v = "#FF000000";
            else if ("Accento".equals(act)) v = "@*android:color/accent_material_dark";
            else v = "@*android:color/system_background_dark";
            out.append("    <color name=\"pin_bouncer_action_button_bg\">").append(v).append("</color>\n");
        }
        if (!usesPinKeys(pkg)) return out.toString();
        String bdSel = ThemePrefs.getOption(pkg, "pinkeyborder");
        String stroke = "Accento_spesso".equals(bdSel) ? "3dp" : "1.5dp";
        String border = OptionGroupsDialog.CUSTOM.equals(bdSel)
                ? hex8(0xFF000000 | (ThemePrefs.getCustomColor(pkg + "_pinkeyborder") & 0xFFFFFF)) : "@*android:color/accent_material_dark";
        return out + "    <color name=\"oxy_pinkey_bg\">@*android:color/system_surface_effect_1_dark</color>\n"
                + "    <color name=\"oxy_pinkey_border\">" + border + "</color>\n"
                + "    <dimen name=\"oxy_pinkey_stroke\">" + stroke + "</dimen>\n"
                + "    <dimen name=\"oxy_pinkey_radius\">10dp</dimen>\n";
    }

    /**
     * ColorOS 17: il tastierino nuovo non legge piu' i colori coui_numeric_keyboard_*; il modulo Oxydian (PinKeyColorMod)
     * legge queste due risorse e le mette sui tasti: riempimento = inner_gradient_color_1 (pieno), bordo = border_color.
     * Colori scritti per esteso (non @android:color/...): dopo un riavvio della UI i colori di sistema del Theme arrivano
     * qualche secondo dopo, quando i tasti sono gia' stati creati, e i tasti restavano col colore provvisorio di Monet.
     */
    static String cos17PinKeyValues(Context ctx, String pkg) {
        Integer acc = SystemColorsDialog.effAccent(ctx), bgc = SystemColorsDialog.effBg(ctx);
        String accV = acc != null ? hex8(0xFF000000 | acc) : "@*android:color/accent_material_dark";
        StringBuilder out = new StringBuilder();
        String bg = ThemePrefs.getOption(pkg, "pinkeybg");
        if (!bg.isEmpty()) {
            String v;
            if (OptionGroupsDialog.CUSTOM.equals(bg)) v = hex8(0xFF000000 | (ThemePrefs.getCustomColor(pkg + "_pinkeybg") & 0xFFFFFF));
            else if ("Nero".equals(bg)) v = "#FF000000";
            else if ("Accento".equals(bg)) v = accV;
            else v = bgc != null ? hex8(0xFF000000 | bgc) : "@*android:color/system_background_dark";
            out.append("    <color name=\"coui_numeric_keyboard_inner_gradient_color_1\">").append(v).append("</color>\n");
        }
        String bd = ThemePrefs.getOption(pkg, "pinkeyborder");
        PinEffects.republish();   // spessore del bordo (persist.oxytheme.pin_key_stroke), letto dal modulo
        if (!bd.isEmpty()) {
            String v = OptionGroupsDialog.CUSTOM.equals(bd)
                    ? hex8(0xFF000000 | (ThemePrefs.getCustomColor(pkg + "_pinkeyborder") & 0xFFFFFF)) : accV;
            out.append("    <color name=\"coui_numeric_keyboard_border_color\">").append(v).append("</color>\n");
        }
        return out.toString();
    }

    /** Uno stile scelto di questo pacchetto usa il bordo sfumato (nome che finisce in "sfumato")? */
    /** Fossify Messages: bordi (popup, dialog, bolle) sempre con i colori del modulo; sfumatura spenta = bordo pieno. */
    private static final String FOSSIFY = "org.fossify.messages";

    static String[] gradValues(String pkg) {
        return FOSSIFY.equals(pkg) || GradPackages.has(pkg) ? GradBorder.overlayValuesOrSolid() : GradBorder.overlayValues();
    }

    static boolean usesGrad(String pkg) {
        if (FOSSIFY.equals(pkg) || GradPackages.has(pkg)) return true;
        for (String g : new String[]{"notifstyle", "toaststyle", "dialogstyle"})
            if (ThemePrefs.getOption(pkg, g).endsWith("sfumato")) return true;
        return false;
    }

    /** Colori del bordo sfumato per gli stili "con bordo sfumato" (solo se servono). */
    static String gradColors(String pkg) {
        if (!usesGrad(pkg)) return "";
        String[] v = gradValues(pkg);
        return "    <color name=\"oxy_grad_c1\">" + v[0] + "</color>\n"
                + "    <color name=\"oxy_grad_c2\">" + v[1] + "</color>\n"
                + "    <color name=\"oxy_grad_c3\">" + v[2] + "</color>\n"
                + "    <integer name=\"oxy_grad_angle\">" + (GradBorder.isOn() ? GradBorder.overlayAngle() : 315) + "</integer>\n";
    }

    static String customValuesXml(Context ctx, String pkg, boolean ds) {
        if (ds && SystemColorsDialog.PKG.equals(pkg)) {
            StringBuilder body = new StringBuilder();
            String accSel = ThemePrefs.getOption(pkg, "accent"), bgSel = ThemePrefs.getOption(pkg, "background");
            boolean accTw = !accSel.isEmpty() && ThemePrefs.getAccSat() != 100;
            boolean bgTw = !bgSel.isEmpty() && (ThemePrefs.getBgSat() != 100 || ThemePrefs.getBgLight() != 0);
            if (OptionGroupsDialog.CUSTOM.equals(accSel) || accTw) {
                String b = CustomPalette.baseBody(ctx, "accent", accSel, ThemePrefs.getCustomColor(pkg + "_accent"));
                if (accTw) b = CustomPalette.tweakBody(b, ThemePrefs.getAccSat(), 0);
                body.append(b);
            }
            if (OptionGroupsDialog.CUSTOM.equals(bgSel) || SystemColorsDialog.TRANSPARENCY_CUSTOM.equals(bgSel) || bgTw) {
                String b = CustomPalette.baseBody(ctx, "background", bgSel, ThemePrefs.getCustomColor(pkg + "_background"));
                if (bgTw) {
                    b = CustomPalette.tweakBody(b, ThemePrefs.getBgSat(), ThemePrefs.getBgLight());
                }
                body.append(b);
            }
            body.append(gradColors(pkg));
            return body.length() == 0 ? null : "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>" + body + "</resources>";
        }
        String rpl = (ds ? "" : rippleRefs(pkg)) + gradColors(pkg) + pinKeyValues(ctx, pkg) + appCustomValues(pkg);
        if (!ds || !"com.android.systemui".equals(pkg))
            return rpl.isEmpty() ? null : "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n" + rpl + "</resources>";
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n");
        boolean any = !rpl.isEmpty();
        sb.append(rpl);
        if (OptionGroupsDialog.CUSTOM.equals(ThemePrefs.getOption(pkg, "pinbg")) && !SystemVariant.isCos17()) {
            int rgb = ThemePrefs.getCustomColor(pkg + "_pinbg") & 0xFFFFFF;
            String[][] m = {
                    {"coui_numeric_keyboard_border_color", hex8(0xFF000000 | rgb)},
                    {"coui_numeric_keyboard_inner_gradient_color_1", hex8(0x80000000 | rgb)},
                    {"coui_numeric_keyboard_inner_gradient_color_2", hex8(0x80000000 | rgb)},
                    {"coui_numeric_keyboard_upper_inner_shadow_color", hex8(0xFF000000 | rgb)},
                    {"coui_numeric_keyboard_outer_gradient_color_1", hex8(0xCC000000 | rgb)},
                    {"coui_numeric_keyboard_outer_gradient_color_2", hex8(0x40000000 | rgb)},
                    {"coui_numeric_keyboard_outer_gradient_color_3", hex8(0x21000000 | rgb)},
            };
            for (String[] c : m) sb.append("    <color name=\"").append(c[0]).append("\">").append(c[1]).append("</color>\n");
            any = true;
        }
        if (OptionGroupsDialog.CUSTOM.equals(ThemePrefs.getOption(pkg, "pindots"))) {
            int rgb = ThemePrefs.getCustomColor(pkg + "_pindots") & 0xFFFFFF;
            String[][] m = {
                    {"coui_simple_lock_transparent_filled_rectangle_icon_color", hex8(0xFF000000 | rgb)},
                    {"coui_simple_lock_transparent_outlined_rectangle_icon_color", hex8(0x59000000 | rgb)},
            };
            for (String[] c : m) sb.append("    <color name=\"").append(c[0]).append("\">").append(c[1]).append("</color>\n");
            any = true;
        }
        if (OptionGroupsDialog.CUSTOM.equals(ThemePrefs.getOption(pkg, "pinnum"))) {
            int rgb = ThemePrefs.getCustomColor(pkg + "_pinnum") & 0xFFFFFF;
            for (String n : new String[]{"coui_numeric_keyboard_number_color", "coui_numeric_keyboard_dark_word_text_normal_color",
                    "coui_numeric_keyboard_dark_word_text_normal_light_color"})
                sb.append("    <color name=\"").append(n).append("\">").append(hex8(0xFF000000 | rgb)).append("</color>\n");
            any = true;
        }
        // Menu di spegnimento (solo Android puro): sfondo del riquadro, bordo del riquadro e bordo dei pulsanti, usati dai due disegni di PMBASE
        String pmBg = ThemePrefs.getOption(pkg, "pmbg"), pmBorder = ThemePrefs.getOption(pkg, "pmborder"), pmBtn = ThemePrefs.getOption(pkg, "pmbtnborder");
        if (SystemVariant.isPure() && (!pmBg.isEmpty() || !pmBorder.isEmpty() || !pmBtn.isEmpty())) {
            // "Oxyt" = system_background_dark (il colore di sfondo del Theme): background_dark ha una variante notte del sistema che vince
            String bgVal;
            if (OptionGroupsDialog.CUSTOM.equals(pmBg)) bgVal = hex8(0xFF000000 | (ThemePrefs.getCustomColor(pkg + "_pmbg") & 0xFFFFFF));
            else if ("Oxyt".equals(pmBg)) bgVal = "@*android:color/system_background_dark";
            else if ("Accento".equals(pmBg)) bgVal = "@*android:color/accent_material_dark";
            else if ("Nero".equals(pmBg)) bgVal = "#FF000000";
            else bgVal = "@*android:color/system_surface_container_low_dark";   // di serie
            sb.append("    <color name=\"oxy_pm_bg\">").append(bgVal).append("</color>\n");
            if (!pmBg.isEmpty()) {
                // il riquadro e' coperto da un colore "effetto" blu semitrasparente (system_surface_effect_0_dark): si cambiano
                // anche i colori propri del menu
                for (String n : new String[]{"global_actions_grid_background", "global_actions_grid_background_blur", "global_actions_grid_background_blur_fallback"})
                    sb.append("    <color name=\"").append(n).append("\">").append(bgVal).append("</color>\n");
            }
            sb.append("    <color name=\"oxy_pm_border\">").append(pmBorderValue(pkg, "pmborder", pmBorder)).append("</color>\n");
            sb.append("    <color name=\"oxy_pm_btn_border\">").append(pmBorderValue(pkg, "pmbtnborder", pmBtn)).append("</color>\n");
            // pulsanti: colore oxyt quando hanno il bordo, altrimenti quello di serie di Android
            sb.append("    <color name=\"oxy_pm_btn_bg\">").append(pmBtn.isEmpty() ? "@*android:color/button_material_dark" : "@*android:color/system_background_dark").append("</color>\n");
            // Emergenza: rosso fisso (holo_red_dark), non dipende da "Opacita' tocco" ne' dall'accento; stella bianca
            sb.append("    <color name=\"global_actions_lite_emergency_background\">@*android:color/holo_red_dark</color>\n");
            sb.append("    <color name=\"global_actions_lite_emergency_icon\">#FFFFFFFF</color>\n");
            any = true;
        }
        Integer nav = IconColorDialog.value("nav");
        if (nav != null) {
            // pillola dei gesti e icona della barra; i tre tasti li colora Oxydian
            String h = hex8(0xFF000000 | (nav & 0xFFFFFF));
            for (String n : new String[]{"navigation_bar_home_handle_dark_color", "navigation_bar_home_handle_light_color", "navigation_bar_icon_color"})
                sb.append("    <color name=\"").append(n).append("\">").append(h).append("</color>\n");
            any = true;
        }
        return any ? sb.append("</resources>").toString() : null;
    }

    /** Opzioni delle app con colore a scelta libera: pacchetto, gruppo (cartella OPT), colore dell'app da cambiare. */
    private static final String[][] APP_CUSTOM = {
            {"Orion.Soft", "cards", ""},    // i colori li scrive SoundProfileColors (values-v34)
            {"Orion.Soft", "header", ""},
            {"com.wunderground.android.weather", "widget", "background_light"},   // sfondo del widget (di serie trasparente)
            // Fossify Messages: bolle ricevute e inviate (il quarto valore e' il colore di serie)
            {"org.fossify.messages", "bubblein", "oxy_bubble_in", "#44888888"},
            {"org.fossify.messages", "bubbleout", "oxy_bubble_out", "@android:color/system_accent1_400"},
    };

    private static boolean appAllowsCustom(String pkg, String group) {
        for (String[] c : APP_CUSTOM) if (c[0].equals(pkg) && c[1].equals(group)) return true;
        return false;
    }

    private static String appCustomValues(String pkg) {
        StringBuilder sb = new StringBuilder();
        for (String[] c : APP_CUSTOM) {
            if (!c[0].equals(pkg) || c[2].isEmpty()) continue;
            if (!OptionGroupsDialog.CUSTOM.equals(ThemePrefs.getOption(pkg, c[1]))) {
                // colore di serie (quarto valore), sempre scritto se l'app lo richiama dai suoi disegni
                if (c.length > 3) sb.append("    <color name=\"").append(c[2]).append("\">").append(c[3]).append("</color>\n");
                continue;
            }
            sb.append("    <color name=\"").append(c[2]).append("\">")
                    .append(hex8(ThemePrefs.getCustomColor(pkg + "_" + c[1]))).append("</color>\n");   // con la trasparenza scelta
        }
        return sb.toString();
    }

    private static final java.util.Set<String> RIPPLE_APP_PKGS = new java.util.HashSet<>(java.util.Arrays.asList(
            "com.android.phone", "com.android.server.telecom", "com.android.printspooler", "com.oppo.quicksearchbox"));

    /** Colori dell'onda nelle app Google (Material): stessi nomi in quasi tutte, quelli assenti non fanno danni. */
    private static final String[] GOOGLE_RIPPLE_NAMES = {
            "dialpad_key_ripple_color", "dialpad_key_button_ripple_color", "dialer_ripple_color",
            "ripple_material_dark", "ripple_material_light",
            "m3_button_ripple_color_selector", "m3_card_ripple_color", "m3_chip_ripple_color",
            "m3_control_ripple_color_selector", "m3_efab_ripple_color_selector", "m3_fab_ripple_color_selector",
            "m3_list_item_ripple_color_selector", "m3_navigation_bar_ripple_color_selector",
            "m3_navigation_item_ripple_color", "m3_navigation_rail_ripple_color_selector",
            "m3_selection_control_ripple_color_selector", "m3_simple_item_ripple_color",
            "m3_tabs_ripple_color", "m3_tabs_ripple_color_secondary", "m3_text_button_ripple_color_selector",
            "m3_tonal_button_ripple_color_selector",
            "mtrl_btn_ripple_color", "mtrl_btn_text_btn_ripple_color", "mtrl_card_view_ripple",
            "mtrl_choice_chip_ripple_color", "mtrl_fab_ripple_color", "mtrl_navigation_bar_ripple_color",
            "mtrl_on_surface_ripple_color", "mtrl_tabs_ripple_color",
            "google_bottom_nav_ripple_color_selector", "google_btn_filled_btn_ripple_color", "google_btn_ripple_color",
            "google_card_ripple", "google_chip_ripple_color", "google_fab_ripple_color",
            "google_tabs_ripple_color_selector", "google_navigation_rail_item_ripple_color"};

    private static boolean isGoogleApp(String pkg) {
        return pkg != null && (pkg.startsWith("com.google.") || "app.revanced.android.gms".equals(pkg));
    }

    private static boolean usesRipple(String pkg) {
        return RIPPLE_APP_PKGS.contains(pkg) || isGoogleApp(pkg);
    }

    /** Onda del tocco in accento nelle app che usano nomi propri: riferimenti al colore di sistema, seguono l'accento senza rifarle. */
    private static String rippleRefs(String pkg) {
        String[] names;
        if (isGoogleApp(pkg)) names = GOOGLE_RIPPLE_NAMES;
        else if (RIPPLE_APP_PKGS.contains(pkg)) names = new String[]{"coui_color_press", "coui_color_press_dark", "coui_color_press_light",
                "coui_color_card_pressed", "coui_color_card_pressed_dark", "coui_color_card_pressed_light"};
        else return "";
        StringBuilder sb = new StringBuilder();
        for (String n : names) sb.append("    <color name=\"").append(n).append("\">@*android:color/ripple_material_dark</color>\n");
        return sb.toString();
    }

    /** Percorsi negli asset delle scelte da sovrapporre alla base. */
    static List<String> optionPaths(Context ctx, String pkg) { return optionPaths(ctx, pkg, pkg); }

    /** key = dove sono salvate le scelte (il pacchetto, o pacchetto#N per una variante). */
    static List<String> optionPaths(Context ctx, String pkg, String key) {
        List<String> out = new ArrayList<>();
        for (OptGroup g : optionGroups(ctx, pkg)) {
            if (SwiftKeyPatch.KEYS.equals(g.id) || SwiftKeyPatch.TEXT.equals(g.id)) continue;   // vedi SwiftKeyPatch
            String c = ThemePrefs.getOption(key, g.id);
            if (!c.isEmpty() && g.choices.contains(c)) out.add("CompileOnDemand/" + pkg + "/OPT/" + g.id + "/" + c);
        }
        // menu di spegnimento: se sfondo o bordo sono scelti (anche a colore libero) servono i due disegni di base
        if ("com.android.systemui".equals(pkg) && SystemVariant.isPure()
                && (!ThemePrefs.getOption(pkg, "pmbg").isEmpty() || !ThemePrefs.getOption(pkg, "pmborder").isEmpty()
                || !ThemePrefs.getOption(pkg, "pmbtnborder").isEmpty()))
            out.add("CompileOnDemand/" + pkg + "/PMBASE");
        // tastierino PIN di sistema: il disegno dei tasti (colori, bordo e raggio sono nei values generati)
        if (usesPinKeys(pkg)) out.add("CompileOnDemand/" + pkg + "/PINKEYBASE");
        return out;
    }

    /** Nomi delle opzioni scelte (per esempio lo sfondo), separati da virgola; vuoto se non c'e' nessuna scelta. */
    private String optionSummary(String pkg, String key) {
        StringBuilder sb = new StringBuilder();
        for (OptGroup g : optionGroups(this, pkg)) {
            String ch = ThemePrefs.getOption(key, g.id);
            if (ch.isEmpty()) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(ch.replace('_', ' '));
        }
        return sb.toString();
    }

    /** Nome mostrato per una variante: quello scelto dall'utente, oppure (se e' rimasto quello automatico) il nome delle opzioni scelte, per esempio lo sfondo. */
    private String variantDisplay(String pkg, int id) {
        String name = ThemePrefs.getVariantName(pkg, id);
        boolean auto = name.isEmpty() || name.equals(getString(R.string.variant_default_name, id)) || name.equals(String.valueOf(id));
        if (!auto) return name;
        String ch = optionSummary(pkg, pkg + "#" + id);
        return ch.isEmpty() ? getString(R.string.variant_default_name, id) : ch;
    }

    /** Nome della riga: nome dell'app; le opzioni scelte stanno sotto, una per riga (vedi optionLines). */
    private String rowLabel(AppEntry e) {
        if (e.ds) return e.label;
        if (e.vid != 0) {
            // solo il nome scelto dall'utente: per le varianti con nome automatico bastano le righe delle opzioni sotto
            String name = ThemePrefs.getVariantName(e.pkg, e.vid);
            boolean auto = name.isEmpty() || name.equals(String.valueOf(e.vid)) || name.equals(getString(R.string.variant_default_name, e.vid));
            return auto ? e.baseLabel : e.baseLabel + " · " + name;
        }
        return e.label;
    }

    /** Una riga per ogni opzione scelta: "Pulsante - Con bordo". Se l'app ha varianti e nessuna scelta: "Predefinito". */
    private String optionLines(AppEntry e) {
        String key = e.vid != 0 ? e.pkg + "#" + e.vid : e.pkg;
        StringBuilder sb = new StringBuilder();
        for (OptGroup g : optionGroups(this, e.pkg)) {
            String ch = ThemePrefs.getOption(key, g.id);
            if (ch.isEmpty()) continue;
            // via la sigla davanti al nome della scelta ("1 - Con bordo", "C - Accento pieno")
            String name = OptionGroupsDialog.CUSTOM.equals(ch) ? getString(R.string.opt_custom)
                    : ch.replaceFirst("^([0-9]+|[A-Z]) - ", "").replace('_', ' ');
            if (sb.length() > 0) sb.append('\n');
            sb.append(g.title).append(" - ").append(name);
        }
        if (sb.length() == 0 && e.vid == 0 && !ThemePrefs.getVariantIds(e.pkg).isEmpty()) return getString(R.string.options_default);
        return sb.toString();
    }

    /** Crea una variante dell'app: un secondo overlay con le sue opzioni. */
    private void variantAddDialog(AppEntry e) {
        if (mBusy) return;
        android.widget.EditText in = new android.widget.EditText(this);
        int nextId = 2;
        for (int i : ThemePrefs.getVariantIds(e.pkg)) if (i >= nextId) nextId = i + 1;
        final int shownId = nextId;
        // il nome proposto e' quello dello sfondo (o delle opzioni) scelto adesso; senza scelte "Variante N"
        final String sum = optionSummary(e.pkg, e.key);
        final String proposed = sum.isEmpty() ? getString(R.string.variant_default_name, shownId) : sum;
        in.setHint(R.string.variant_name_hint);
        in.setText(proposed);
        in.setSelectAllOnFocus(true);
        in.setTextColor(getColor(R.color.text));
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        android.widget.FrameLayout box = new android.widget.FrameLayout(this);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(in);
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.variant_name_title)
                .setView(box)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.variant_create, (d, w) -> {
                    String name = in.getText().toString().trim();
                    // nome lasciato com'era proposto: resta "automatico" e segue le opzioni della variante
                    boolean auto = name.isEmpty() || name.equals(proposed) || name.equals(getString(R.string.variant_default_name, shownId));
                    int id = ThemePrefs.addVariant(e.pkg, auto ? "" : name);
                    // la variante nasce con le scelte fatte adesso
                    String newKey = e.pkg + "#" + id;
                    for (OptGroup g : optionGroups(this, e.pkg)) {
                        String ch = ThemePrefs.getOption(e.key, g.id);
                        if (ch.isEmpty()) continue;
                        ThemePrefs.setOption(newKey, g.id, ch);
                        if (OptionGroupsDialog.CUSTOM.equals(ch)) ThemePrefs.setCustomColor(newKey + "_" + g.id, ThemePrefs.getCustomColor(e.key + "_" + g.id));
                    }
                    loadApps();
                    Toast.makeText(this, R.string.variant_created, Toast.LENGTH_LONG).show();
                }));
    }

    /** Disinstalla: toglie gli overlay spuntati; le varianti spariscono anche dalla lista (le app di base restano, come con Rimuovi). */
    private void uninstallSelected() {
        if (mBusy) return;
        final List<AppEntry> targets = new ArrayList<>();
        for (AppEntry e : mVisible) if (mSelected.contains(e.name)) targets.add(e);
        if (targets.isEmpty()) {
            Toast.makeText(this, R.string.select_first, Toast.LENGTH_SHORT).show();
            return;
        }
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.btn_uninstall)
                .setMessage(getString(R.string.uninstall_confirm, targets.size()))
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.btn_uninstall, (d, w) -> {
                    for (AppEntry e : targets) if (e.vid != 0) ThemePrefs.removeVariant(e.pkg, e.vid);
                    // riga base con varianti: si nasconde anche lei (la ritrovi quando togli le varianti)
                    for (AppEntry e : targets) if (e.vid == 0 && !e.ds && !ThemePrefs.getVariantIds(e.pkg).isEmpty()) ThemePrefs.setBaseHidden(e.pkg, true);
                    loadApps();   // le righe delle varianti e della base nascosta spariscono subito
                    runAction(targets, ACT_REMOVE);
                }));
    }

    /** Toglie una variante: si toglie il suo overlay e tutte le sue scelte. */
    private void variantDeleteDialog(AppEntry e) {
        if (mBusy) return;
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.variant_delete)
                .setMessage(getString(R.string.variant_delete_confirm, e.baseLabel + " \u00b7 " + variantDisplay(e.pkg, e.vid)))
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.variant_delete, (d, w) -> {
                    ThemePrefs.removeVariant(e.pkg, e.vid);
                    loadApps();   // la riga sparisce subito
                    List<AppEntry> one = new ArrayList<>();
                    one.add(e);
                    runAction(one, ACT_REMOVE);
                }));
    }

    /** MacroDroid: le due opzioni valgono per due stili diversi della schermata iniziale, se ne tiene una sola. */
    private static String excludedGroup(String pkg, String group) {
        if (!"com.arlosoft.macrodroid".equals(pkg)) return null;
        return "tiles".equals(group) ? "buttons" : "buttons".equals(group) ? "tiles" : null;
    }

    private void showOptions(AppEntry e) {
        List<OptGroup> groups = optionGroups(this, e.pkg);
        if (groups.isEmpty()) return;
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        final Map<String, android.widget.RadioGroup> radios = new HashMap<>();
        for (OptGroup g : groups) {
            TextView t = new TextView(this);
            t.setText(g.title);
            t.setTextColor(ThemePrefs.accentColor());
            t.setTextSize(15);
            t.setPadding(0, pad / 2, 0, pad / 4);
            box.addView(t);
            android.widget.RadioGroup rg = new android.widget.RadioGroup(this);
            String cur = ThemePrefs.getOption(e.key, g.id);
            List<String> all = new ArrayList<>();
            all.add("");
            all.addAll(g.choices);
            if (e.vid == 0 && appAllowsCustom(e.pkg, g.id)) all.add(OptionGroupsDialog.CUSTOM);
            for (String c : all) {
                android.widget.RadioButton rb = new android.widget.RadioButton(this);
                rb.setText(c.isEmpty() ? getString(R.string.options_default)
                        : OptionGroupsDialog.CUSTOM.equals(c) ? getString(R.string.opt_custom) : c.replace('_', ' '));
                rb.setId(View.generateViewId());
                rb.setChecked(c.equals(cur));
                rb.setButtonTintList(android.content.res.ColorStateList.valueOf(ThemePrefs.accentColor()));
                final String choice = c;
                rb.setOnClickListener(v -> {
                    if (OptionGroupsDialog.CUSTOM.equals(choice) && SoundProfileColors.PKG.equals(e.pkg)) {
                        // colori pieni, con le sfumature scure dello sfondo in testa
                        ColorPickDialog.showDark(this, ThemePrefs.getCustomColor(e.key + "_" + g.id), R.string.opt_custom,
                                color -> ThemePrefs.setCustomColor(e.key + "_" + g.id, color));
                    } else if (OptionGroupsDialog.CUSTOM.equals(choice)) {
                        ColorPickDialog.show(this, ThemePrefs.getCustomColor(e.key + "_" + g.id), R.string.opt_custom, true,
                                color -> ThemePrefs.setCustomColor(e.key + "_" + g.id, color));
                    }
                    ThemePrefs.setOption(e.key, g.id, choice);
                    // gruppi alternativi: scegliendone uno, l'altro torna su Predefinito
                    String other = choice.isEmpty() ? null : excludedGroup(e.pkg, g.id);
                    android.widget.RadioGroup org = other == null ? null : radios.get(other);
                    if (org != null) {
                        ThemePrefs.setOption(e.key, other, "");
                        ((android.widget.RadioButton) org.getChildAt(0)).setChecked(true);
                        for (int i = 0; i < org.getChildCount(); i++) {
                            android.widget.RadioButton o = (android.widget.RadioButton) org.getChildAt(i);
                            o.setTextColor(o.isChecked() ? ThemePrefs.accentColor() : getColor(R.color.text));
                        }
                    }
                    if (!e.ds) mList.getAdapter().notifyDataSetChanged();   // il nome della riga segue le opzioni scelte
                    for (int i = 0; i < rg.getChildCount(); i++) {
                        android.widget.RadioButton o = (android.widget.RadioButton) rg.getChildAt(i);
                        o.setTextColor(o.isChecked() ? ThemePrefs.accentColor() : getColor(R.color.text));
                    }
                });
                rg.addView(rb);
            }
            for (int i = 0; i < rg.getChildCount(); i++) {
                android.widget.RadioButton o = (android.widget.RadioButton) rg.getChildAt(i);
                o.setTextColor(o.isChecked() ? ThemePrefs.accentColor() : getColor(R.color.text));
            }
            box.addView(rg);
            radios.put(g.id, rg);
        }
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        com.google.android.material.dialog.MaterialAlertDialogBuilder ob = new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.options_title) + " – " + e.label)
                .setView(sv)
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.variant_add, (d, w) -> variantAddDialog(e));
        if (e.vid != 0) ob.setNegativeButton(R.string.variant_delete, (d, w) -> variantDeleteDialog(e));
        // il nome di una variante segue le opzioni scelte: a finestra chiusa la riga si aggiorna
        ob.setOnDismissListener(d -> { if (e.vid != 0) loadApps(); });
        Dialogs.show(this, ob);
        Toast.makeText(this, R.string.options_note, Toast.LENGTH_SHORT).show();
    }

    // ── Applica ──────────────────────────────────────────────────────────────

    /** Stato di ogni overlay di tema nel sistema: nome completo -> "[x]", "[ ]" oppure "---". */
    static Map<String, String> overlayStates() {
        Map<String, String> out = new HashMap<>();
        try {
            for (String line : Shell.cmd("cmd overlay list | grep " + ThemeCompiler.PREFIX).exec().getOut()) {
                line = line.trim();
                if (line.length() > 4) out.put(line.substring(3).trim(), line.substring(0, 3));
            }
        } catch (Throwable ignored) {}
        return out;
    }

    /** Overlay di tema attualmente abilitati nel sistema (nomi completi). */
    static Set<String> enabledOverlays() {
        Set<String> out = new HashSet<>();
        try {
            for (String line : Shell.cmd("cmd overlay list | grep " + ThemeCompiler.PREFIX).exec().getOut()) {
                line = line.trim();
                if (line.startsWith("[x]")) out.add(line.substring(3).trim());
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static final int ACT_ACTIVATE = 0, ACT_DISABLE = 1, ACT_REMOVE = 2, ACT_TOGGLE = 3;
    private boolean mRestartUiAfter;

    /** Azione sulle voci spuntate nella lista. */
    private void runSelected(int action) { runSelected(action, false); }

    /** Due varianti della stessa app da accendere insieme non hanno senso: ne vince una sola. */
    private static boolean twoOfSameApp(List<AppEntry> list) {
        Set<String> seen = new HashSet<>();
        for (AppEntry e : list) if (!e.ds && !seen.add(e.pkg)) return true;
        return false;
    }

    private void runSelected(int action, boolean enableLabel) {
        if (mBusy) return;
        List<AppEntry> targets = new ArrayList<>();
        for (AppEntry e : mVisible) if (mSelected.contains(e.name)) targets.add(e);
        if (targets.isEmpty()) {
            Toast.makeText(this, R.string.select_first, Toast.LENGTH_SHORT).show();
            return;
        }
        if (action == ACT_ACTIVATE && twoOfSameApp(targets)) {
            Toast.makeText(this, R.string.one_variant, Toast.LENGTH_LONG).show();
            return;
        }
        if (action == ACT_TOGGLE) {
            List<AppEntry> eligible = new ArrayList<>();
            int on = 0, off = 0;
            for (AppEntry e : targets) {
                Integer st = mState.get(e.name);
                if (st == null) continue;
                if (st == ST_ACTIVE) { on++; eligible.add(e); }
                else if (st == ST_DISABLED) { off++; eligible.add(e); }
            }
            if (eligible.isEmpty()) {
                Toast.makeText(this, R.string.toggle_none, Toast.LENGTH_SHORT).show();
                return;
            }
            List<AppEntry> turningOn = new ArrayList<>();
            for (AppEntry e : eligible) { Integer st = mState.get(e.name); if (st != null && st == ST_DISABLED) turningOn.add(e); }
            if (twoOfSameApp(turningOn)) {
                Toast.makeText(this, R.string.one_variant, Toast.LENGTH_LONG).show();
                return;
            }
            Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.btn_toggle)
                    .setMessage(getString(R.string.toggle_confirm, off, on))
                    .setPositiveButton(R.string.btn_toggle, (d, w) -> runAction(eligible, ACT_TOGGLE))
                    .setNegativeButton(R.string.btn_cancel, null));
            return;
        }
        final int n = targets.size();
        final boolean enableOnly = action == ACT_ACTIVATE && enableLabel;
        final int title = action == ACT_ACTIVATE ? (enableOnly ? R.string.btn_enable : R.string.btn_activate) : action == ACT_DISABLE ? R.string.btn_disable : R.string.btn_remove;
        final int msg = action == ACT_ACTIVATE ? (enableOnly ? R.plurals.confirm_enable : R.plurals.confirm_install) : action == ACT_DISABLE ? R.plurals.confirm_disable : R.plurals.confirm_remove;
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setMessage(getResources().getQuantityString(msg, n, n))
                .setPositiveButton(title, (d, w) -> runAction(targets, action))
                .setNegativeButton(R.string.btn_cancel, null));
    }

    /** Per le schede (colori, PIN, icone...): applica solo la voce Dark Shadow indicata secondo il suo stato. */
    /** Rifa gli overlay di sistema (notifiche, toast, dialog) dopo un cambio dei colori del bordo sfumato. */
    private void applySysStyles() {
        refreshCards();
        List<AppEntry> t = new ArrayList<>();
        for (AppEntry e : mApps) if ((e.ds && SystemColorsDialog.PKG.equals(e.pkg)) || isHiddenSysUi(e)) t.add(e);
        if (!t.isEmpty()) runAction(t, ACT_ACTIVATE);
    }

    private void onApply(String onlyPkg, boolean ignored) {
        List<AppEntry> t = new ArrayList<>();
        for (AppEntry e : mApps) if (e.ds && onlyPkg.equals(e.pkg)) t.add(e);
        // RisingOS: SystemUI non ha la riga Dark Shadow, le scelte (stile notifiche, ecc.) viaggiano nella riga nascosta
        if (t.isEmpty()) for (AppEntry e : mApps) if (isHiddenSysUi(e) && onlyPkg.equals(e.pkg)) {
            runAction(Collections.singletonList(e), ACT_ACTIVATE);
            return;
        }
        if (t.isEmpty()) return;
        runAction(t, t.get(0).enabled ? ACT_ACTIVATE : ACT_DISABLE);
    }

    private void setButtonsEnabled(boolean on) {
        View fab = findViewById(R.id.fab);
        if (fab == null) return;
        fab.setEnabled(on);
        fab.setAlpha(on ? 1f : 0.5f);
        if (!on && mFabOpen) closeFab();
    }

    /** La traduzione di SystemUI (solo RisingOS) non ha riga: segue quella delle Impostazioni. */
    private static boolean isHiddenSysUi(AppEntry e) { return !e.ds && SYSTEMUI_PKG.equals(e.pkg); }

    private List<AppEntry> withHiddenSysUi(List<AppEntry> in) {
        boolean settings = false;
        for (AppEntry e : in) if (!e.ds && "com.android.settings".equals(e.pkg)) settings = true;
        List<AppEntry> out = new ArrayList<>(in);
        if (settings) for (AppEntry e : mApps) if (isHiddenSysUi(e) && !out.contains(e)) out.add(e);
        return out;
    }

    private void runAction(final List<AppEntry> targetsIn, final int action) {
        final List<AppEntry> targets = withHiddenSysUi(targetsIn);
        it.tugaia56.oxydiantheme.utils.OxyLog.log("runAction action=" + action + " targets=" + targets.size());
        if (mBusy) return;
        mBusy = true;
        setButtonsEnabled(false);
        sBusyText = "";
        busyShow();
        // "Cambia stato": ogni overlay fa il contrario di com'e' ora (attivo -> spento, spento -> acceso)
        final Map<String, Integer> actMap = new HashMap<>();
        int firstAct = action;
        if (action == ACT_TOGGLE) {
            firstAct = -1;
            for (AppEntry e : targetsIn) {
                Integer st = mState.get(e.name);
                int a = (st != null && st == ST_ACTIVE) ? ACT_DISABLE : ACT_ACTIVATE;
                actMap.put(e.name, a);
                if (firstAct < 0) firstAct = a;
            }
        }
        final int dfltAct = firstAct;
        final java.util.function.ToIntFunction<AppEntry> actFor = e -> {
            if (actMap.isEmpty()) return action;
            Integer a = actMap.get(e.name);
            return a != null ? a : dfltAct;
        };
        boolean anyAct = false;
        for (AppEntry e : targets) if (actFor.applyAsInt(e) == ACT_ACTIVATE) { anyAct = true; break; }
        final boolean anyActivate = anyAct;
        final int groupAction = action == ACT_TOGGLE ? (anyActivate ? ACT_ACTIVATE : ACT_DISABLE) : action;
        for (AppEntry e : targets) {
            e.enabled = actFor.applyAsInt(e) == ACT_ACTIVATE;   // stato voluto: acceso solo dopo Attiva
            e.saveEnabled();
        }
        // accendendo una variante si spengono le altre della stessa app (e l'app di base)
        // (se la nuova variante non e' ancora nota al sistema, l'altra resta accesa finche' non si riavvia: dopo il riavvio vale l'elenco)
        final Map<String, String> siblingOff = new HashMap<>();   // overlay da spegnere -> overlay che si accende
        for (AppEntry e : targets) {
            if (e.ds || actFor.applyAsInt(e) != ACT_ACTIVATE) continue;
            for (AppEntry s : mApps) {
                if (s.ds || s == e || !s.pkg.equals(e.pkg) || targets.contains(s)) continue;
                siblingOff.put(s.overlay(), e.overlay());
                if (s.enabled) { s.enabled = false; s.saveEnabled(); }
            }
        }
        final List<AppEntry> all = new ArrayList<>(mApps);
        new Thread(() -> {
            int failed = 0;
            Set<String> before = enabledOverlays();
            Map<String, String> stateBefore = overlayStates();
            List<String> toEnable = new ArrayList<>();
            String signature = signature();
            List<String> refresh = new ArrayList<>(), toDisable = new ArrayList<>(), toRemove = new ArrayList<>();
            boolean batchOpen = false;
            try {
                it.tugaia56.oxydiantheme.utils.OxyLog.log("runAction: thread started, ensuring module");
                ModuleSetup.ensure();
                it.tugaia56.oxydiantheme.utils.OxyLog.log("runAction: module ready");
                // KernelSU: le app con un overlay del Theme devono vedere i file dei moduli (Smonta moduli spento)
                if (anyActivate) {
                    java.util.Set<String> seen = new java.util.HashSet<>();
                    for (AppEntry e : targets) if (actFor.applyAsInt(e) == ACT_ACTIVATE && seen.add(e.pkg)) it.tugaia56.oxydiantheme.utils.KsuProfile.allowOverlays(e.pkg);
                }
                int step = 0;
                for (AppEntry e : targets) {
                    step++;
                    busyUpdate(getString(R.string.busy_progress, step, targets.size(), e.name));
                    boolean active = before.contains(e.overlay());
                    final int ea = actFor.applyAsInt(e);
                    // SwiftKey: il tema Personalizzato e' un file, si scrive (o si ripristina) qui, anche se l'overlay non cambia
                    if (SwiftKeyPatch.PKG.equals(e.pkg)) {
                        if (ea == ACT_ACTIVATE) SwiftKeyPatch.apply(this, e.key);
                        else SwiftKeyPatch.restore(this);
                    }
                    if (ea != ACT_ACTIVATE) {
                        if (active) toDisable.add(e.overlay());
                        if (ea == ACT_REMOVE) {
                            toRemove.add(e.name);
                            e.clearBuilt();
                        }
                        continue;
                    }
                    boolean known = "[ ]".equals(stateBefore.get(e.overlay()));
                    if (known) toEnable.add(e.overlay());
                    // gia' compilata (attiva o solo spenta) con lo stesso accento/versione: si salta
                    String variantTag = SYSTEMUI_PKG.equals(e.pkg) && e.ds ? SystemVariant.effective() : "";
                    String assetDir = e.dir;
                    if (!variantTag.isEmpty() && "SUT".equals(e.dir)) {
                        String cand = e.dir + SystemVariant.dirSuffix(variantTag);
                        try {
                            String[] have = getAssets().list("CompileOnDemand/" + e.pkg);
                            if (have != null && Arrays.asList(have).contains(cand)) assetDir = cand;
                        } catch (Exception ignored) {}
                    }
                    final String sigE = signatureFor(this, e);
                    if ((active || known) && (sigE + optsKey(this, e.pkg, e.ds, e.key) + "|var=" + variantTag).equals(e.builtSig())) continue;
                    if (!batchOpen) { ThemeCompiler.beginBatch(); batchOpen = true; }
                    it.tugaia56.oxydiantheme.utils.OxyLog.log("build " + e.name);
                    try {
                        if (ThemeCompiler.buildNamedInBatch(e.pkg, assetDir, e.name, optionPaths(this, e.pkg, e.key), customValuesXml(this, e.pkg, e.ds))) {
                            failed++;
                        } else {
                            e.setBuilt(sigE + optsKey(this, e.pkg, e.ds, e.key) + "|var=" + variantTag);
                            if (active) refresh.add(e.overlay());
                        }
                    } catch (Throwable t) {
                        android.util.Log.e("OxyTheme", "build " + e.name + " failed", t);
                        failed++;
                    }
                }
            } catch (Throwable t) {
                android.util.Log.e("OxyTheme", "action failed", t);
            } finally {
                if (batchOpen) ThemeCompiler.endBatch(refresh);
            }
            it.tugaia56.oxydiantheme.utils.OxyLog.log("builds done (failed=" + failed + "), enabling/finishing");
            for (Map.Entry<String, String> so : siblingOff.entrySet()) {
                boolean newKnown = stateBefore.get(so.getValue()) != null;   // la variante che si accende esiste gia' per il sistema
                if (newKnown && before.contains(so.getKey()) && !toDisable.contains(so.getKey())) toDisable.add(so.getKey());
            }
            ThemeCompiler.disable(toDisable);
            if (!toEnable.isEmpty())
                it.tugaia56.oxydiantheme.utils.overlay.OverlayUtil.enableOverlays(toEnable.toArray(new String[0]));
            ThemeCompiler.removeNamedApks(toRemove);
            // elenco dei temi da accendere ad ogni avvio (lo legge il modulo)
            List<String> wanted = new ArrayList<>();
            for (AppEntry e : all) if (e.enabled) wanted.add(e.overlay());
            if (SettingsCards.usesBorder(ThemePrefs.getSettingsCards())) wanted.add(SettingsCards.overlayPackage());
            ThemeCompiler.writeEnabledList(wanted);
            // Android puro: l'accento va dato anche al sistema (colore di partenza)
            boolean sysTarget = false;
            for (AppEntry e : targets) if (e.ds && SystemColorsDialog.PKG.equals(e.pkg)) { sysTarget = true; break; }
            if (sysTarget && groupAction == ACT_ACTIVATE) ThemePrefs.setUiRestartPending(true);
            if (sysTarget) AospTheme.apply(MainActivity.this, groupAction == ACT_ACTIVATE);
            // icone Wi-Fi/segnale e pack icone Impostazioni hanno l'accento scritto dentro: si rifanno anche loro
            if (groupAction == ACT_ACTIVATE) { busyUpdate(getString(R.string.busy_styles)); it.tugaia56.oxydiantheme.utils.OxyLog.log("rebuildStale start"); StyleActivity.rebuildStale(MainActivity.this); it.tugaia56.oxydiantheme.utils.OxyLog.log("rebuildStale end"); }
            // colori di sistema gia' scelti: si riapplicano anche quando si installa un'altra app
            if (!(sysTarget && groupAction == ACT_ACTIVATE) && anyActivate && ThemePrefs.isDarkShadowEnabled(SystemColorsDialog.PKG)) AospTheme.apply(MainActivity.this, true);

            Set<String> after = enabledOverlays();
            int notYetActive = 0;
            for (AppEntry e : targets) if (actFor.applyAsInt(e) == ACT_ACTIVATE && !after.contains(e.overlay())) notYetActive++;
            it.tugaia56.oxydiantheme.utils.OxyLog.log("action thread finished");
            busyHide();
            final int f = failed, n = notYetActive, removedCount = toRemove.size();
            final boolean autoRebuild = sysTarget && groupAction == ACT_ACTIVATE;
            new Handler(Looper.getMainLooper()).post(() -> {
                // l'attivita' puo' essere stata ricreata mentre si lavorava (gli overlay cambiano le risorse): si usa quella viva
                MainActivity act = sActivity;
                if (act == null) {
                    mBusy = false;
                    if (autoRebuild) ThemePrefs.setUiRestartPending(true);
                    return;
                }
                act.completeRun(f, n, removedCount, autoRebuild);
            });
        }).start();
    }

    /** Tutte le finestre di attesa create finora: se l'app viene ricreata mentre lavora ne puo' restare una orfana, che va chiusa comunque. */
    private static final java.util.List<Dialogs.Busy> sBusyAll = new java.util.ArrayList<>();

    private static void busyShow() {
        MainActivity a = sActivity;
        if (a == null) return;
        if (sBusyDialog != null && sActivity != null && sBusyAll.contains(sBusyDialog) && sBusyDialog.isShowingOn(a)) return;
        busyHide();   // niente finestre doppie o rimaste dell'attivita' di prima
        sBusyDialog = Dialogs.showBusy(a, R.string.busy_title, R.string.busy_message);
        sBusyAll.add(sBusyDialog);
        sBusyDialog.update(sBusyText);
    }

    private static void busyUpdate(String text) {
        sBusyText = text;
        if (sBusyDialog != null) sBusyDialog.update(text);
    }

    private static void busyHide() {
        sBusyDialog = null;
        for (Dialogs.Busy d : new java.util.ArrayList<>(sBusyAll)) d.dismiss();
        sBusyAll.clear();
    }

    /** Dopo aver rifatto i temi: il nuovo accento in SystemUI si vede solo riavviando l'interfaccia. */
    private static androidx.appcompat.app.AlertDialog sRestartDialog;

    /** Testo del riavvio, con l'icona di riavvio dell'intestazione al posto di "@@". */
    private CharSequence restartMessage() {
        String text = getString(R.string.restart_needed_message);
        int at = text.indexOf("@@");
        if (at < 0) return text;
        android.text.SpannableString sp = new android.text.SpannableString(text);
        try {
            android.graphics.drawable.Drawable ic = getDrawable(R.drawable.ic_restart_thin).mutate();
            ic.setTint(ThemePrefs.accentColor());
            int size = (int) (20 * getResources().getDisplayMetrics().density);
            ic.setBounds(0, 0, size, size);
            sp.setSpan(new android.text.style.ImageSpan(ic, android.text.style.ImageSpan.ALIGN_BOTTOM), at, at + 2,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } catch (Throwable ignored) {}
        return sp;
    }

    private void showRestartDialogIfPending() {
        if (!ThemePrefs.isUiRestartPending() || mBusy) return;
        if (sRestartDialog != null && sRestartDialog.isShowing()) return;
        // il segno "da riavviare" si toglie solo quando l'utente sceglie: se l'attivita' viene ricreata la finestra sparisce e
        // alla riapertura si rimostra
        androidx.appcompat.app.AlertDialog d = new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.restart_needed_title)
                .setMessage(restartMessage())
                .setCancelable(false)
                .setPositiveButton(R.string.restart_now, (dlg, w) -> {
                    ThemePrefs.setUiRestartPending(false);
                    Toast.makeText(this, R.string.restart_ui_toast, Toast.LENGTH_SHORT).show();
                    new Thread(() -> it.tugaia56.oxydiantheme.utils.UiRestart.run()).start();
                })
                .setNegativeButton(R.string.restart_later, (dlg, w) -> ThemePrefs.setUiRestartPending(false))
                .create();
        Dialogs.style(this, d);
        d.show();
        int acc = ThemePrefs.accentColor();
        if (d.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE) != null) d.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setTextColor(acc);
        if (d.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE) != null) d.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE).setTextColor(acc);
        sRestartDialog = d;
    }

    @Override
    protected void onDestroy() {
        // la finestra di attesa e' legata a questa attivita': si toglie, ma il lavoro continua e si rimostra alla nuova
        if (sBusyDialog != null && sActivity == this) { Dialogs.Busy d = sBusyDialog; sBusyDialog = null; d.dismissNow(); }
        if (sRestartDialog != null) { try { sRestartDialog.dismiss(); } catch (Throwable ignored) {} sRestartDialog = null; }
        if (sActivity == this) sActivity = null;
        super.onDestroy();
    }

    private void completeRun(final int f, final int n, final int removedCount, final boolean autoRebuild) {
            mBusy = false;
            busyHide();   // l'attivita' ricreata a fine lavoro puo' aver rimostrato la finestra di attesa: va chiusa qui
            setButtonsEnabled(true);
            mSelected.clear();
            String msg;
            if (f > 0) msg = getString(R.string.failed_n, f);
            else if (n > 0) msg = getString(R.string.applied_reboot);
            else msg = getString(R.string.applied);
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            refreshStates();
            updateNotice();
            // cambiato l'accento dai colori di sistema: i temi delle app gia' accesi vanno rifatti con il nuovo
            // accento (ognuno ha l'accento scritto dentro quando viene costruito): lo si fa da soli
            if (autoRebuild) {
                List<AppEntry> stale = new ArrayList<>();
                for (AppEntry e : mApps) {
                    if (!e.enabled || (e.ds && SystemColorsDialog.PKG.equals(e.pkg))) continue;
                    String b = e.builtSig();
                    // confronto completo (la firma e' seguita da "|"): con lo sfondo predefinito la firma e' piu' corta e prima combaciava con qualsiasi sfondo
                    // "|rpl=" = fatto con la vecchia opzione del tocco, che scriveva il colore dentro il tema
                    if (b != null && !b.isEmpty() && (!b.startsWith(signatureFor(this, e) + "|") || b.contains("|rpl="))) stale.add(e);
                }
                ThemePrefs.setUiRestartPending(true);
                if (!stale.isEmpty()) {
                    runAction(stale, ACT_ACTIVATE);
                }
            }
            if (!(autoRebuild && mBusy)) showRestartDialogIfPending();
            if (mRestartUiAfter) {
                mRestartUiAfter = false;
                Toast.makeText(this, R.string.restart_ui_toast, Toast.LENGTH_SHORT).show();
                new Thread(() -> it.tugaia56.oxydiantheme.utils.UiRestart.run()).start();
            }
            if (removedCount > 0) {
                Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.off_title)
                        .setMessage(R.string.off_message)
                        .setPositiveButton(android.R.string.ok, null));
            }
    }

    /** Cambia se si reinstalla l'app o si cambia accento: allora gli overlay vanno rifatti. */
    private String signature() {
        return signature(this);
    }

    static String signature(Context ctx) {
        return updatedTime(ctx) + ":" + String.format("%08X", ThemePrefs.accentColor()) + BackgroundRemap.key();
    }

    /**
     * Versione di compilazione dei temi: cambia solo con un aggiornamento vero del Theme (numero di versione) o quando si alza
     * ASSET_REV (da fare ogni volta che si cambiano i file dei temi o il modo di compilarli). Non e' piu' l'ora di installazione:
     * reinstallare lo stesso Theme non fa rifare tutte le app.
     */
    static final int ASSET_REV = 44;

    private static java.util.Map<String, String> assetHashes;

    /** Impronta dei file del tema di un pacchetto (calcolata al build): cambia quando si modificano i suoi file. */
    static synchronized String assetHash(String pkg) {
        if (assetHashes == null) {
            assetHashes = new java.util.HashMap<>();
            for (String part : it.tugaia56.oxydiantheme.BuildConfig.ASSET_HASHES.split(";")) {
                int i = part.indexOf('=');
                if (i > 0) assetHashes.put(part.substring(0, i), part.substring(i + 1));
            }
        }
        String h = assetHashes.get(pkg);
        return h == null ? "" : h;
    }

    static long updatedTime(Context ctx) {
        try {
            long theme = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).getLongVersionCode() * 1000L + ASSET_REV;
            // anche la build del sistema: dopo un aggiornamento i colori privati del framework cambiano numero e i temi gia'
            // costruiti puntano a colori sbagliati (card bianche), quindi vanno rifatti
            return theme * 4_000_000_000L + (romKey().hashCode() & 0x7FFFFFFF);
        } catch (Exception ignored) { return 0; }
    }

    static String romKey() {
        return android.os.Build.DISPLAY + "|" + android.os.Build.VERSION.INCREMENTAL;
    }

    private static boolean sRomAsked;

    /** Il sistema e' stato aggiornato da quando si sono costruiti i temi: si chiede di rifare quelli accesi. */
    private void checkRomChanged() {
        if (sRomAsked || mBusy || SystemVariant.needsDetect()) return;
        final String now = romKey(), saved = ThemePrefs.getRomKey();
        final List<AppEntry> active = new ArrayList<>();
        for (AppEntry e : mApps) if (e.enabled) active.add(e);
        if (saved.isEmpty() || saved.equals(now) || active.isEmpty()) {
            if (!saved.equals(now)) ThemePrefs.setRomKey(now);
            return;
        }
        sRomAsked = true;
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.rom_changed_title)
                .setMessage(R.string.rom_changed_message)
                .setNegativeButton(R.string.rom_changed_later, null)
                .setPositiveButton(R.string.rom_changed_now, (d, w) -> {
                    ThemePrefs.setRomKey(now);
                    runAction(active, ACT_ACTIVATE);
                }));
    }

    /**
     * Firma di compilazione di un tema: dipende solo da quello che il tema contiene davvero. Un tema che usa solo i colori del
     * framework non dipende ne' dall'accento ne' dallo sfondo (li cambia l'overlay del framework da solo); uno con l'accento scritto
     * fisso dipende dall'accento, uno con i colori dello sfondo predefinito scritti fissi dipende dallo sfondo. Cosi' cambiando accento
     * o sfondo si rifanno solo quelli che servono. "Colori di sistema" (DS_SYS) si rifa' sempre.
     */
    static String signatureFor(Context ctx, AppEntry e) {
        if (e.ds && SystemColorsDialog.PKG.equals(e.pkg)) return signature(ctx);
        int dep = colorDependence(ctx, e);
        StringBuilder sb = new StringBuilder().append(updatedTime(ctx)).append('.').append(assetHash(e.pkg)).append(':');
        if ((dep & 1) != 0) sb.append(String.format("%08X", ThemePrefs.accentColor()));
        if ((dep & 2) != 0) sb.append(BackgroundRemap.key());
        if (it.tugaia56.oxydiantheme.utils.CardBorder.borderless() && it.tugaia56.oxydiantheme.utils.CardBorder.hasCards(ctx, e.pkg)) sb.append(":nb").append(it.tugaia56.oxydiantheme.utils.CardBorder.mode());
        return sb.toString();
    }

    private static final java.util.Map<String, Integer> DEPENDENCE = new java.util.HashMap<>();

    /** Bit 0: dipende dall'accento, bit 1: dipende dallo sfondo. */
    static synchronized int colorDependence(Context ctx, AppEntry e) {
        List<String> opts = optionPaths(ctx, e.pkg, e.key);
        final String key = e.pkg + "|" + (e.ds ? e.dir : "APP") + "|" + opts.hashCode() + "|" + assetHash(e.pkg);
        Integer c = DEPENDENCE.get(key);
        if (c != null) return c;
        // la scansione dei file del tema (assets) e' lenta (decine di secondi per tutti): il risultato si salva per versione del Theme
        final long ver = updatedTime(ctx);
        int saved = ThemePrefs.getDependence(key, ver);
        if (saved >= 0) { DEPENDENCE.put(key, saved); return saved; }
        int dep = 3;   // nel dubbio dipende da tutti e due
        try {
            java.util.regex.Pattern accent = java.util.regex.Pattern.compile("#([0-9a-f]{2})?908dff", java.util.regex.Pattern.CASE_INSENSITIVE);   // solo i colori scritti (con #), non i nomi che li contengono
            StringBuilder re = new StringBuilder();
            for (int p : BackgroundRemap.defaultPalette(ctx)) re.append(re.length() == 0 ? "" : "|").append(String.format("%06x", p));
            java.util.regex.Pattern bg = re.length() == 0 ? null : java.util.regex.Pattern.compile("#([0-9a-f]{2})?(" + re + ")", java.util.regex.Pattern.CASE_INSENSITIVE);
            // i temi di sistema (DS) hanno anche il riferimento al colore del framework "cotto" dentro: dipendono dall'accento
            java.util.regex.Pattern ref = null;   // il riferimento al colore del framework resta tale anche nei temi di sistema (tranne DS_SYS)
            List<String> paths = new ArrayList<>();
            String root = "CompileOnDemand/" + e.pkg;
            if (e.ds) {
                String[] kids = ctx.getAssets().list(root);
                if (kids != null) for (String k : kids) if (k.equals(e.dir) || k.startsWith(e.dir + "_")) paths.add(root + "/" + k);
            } else {
                paths.add(root + "/APP");
            }
            paths.addAll(opts);
            dep = 0;
            for (String p : paths) {
                if ((dep & 1) == 0 && scanFixed(ctx.getAssets(), p, accent)) dep |= 1;
                if ((dep & 1) == 0 && ref != null && scanFixed(ctx.getAssets(), p, ref)) dep |= 1;
                if ((dep & 2) == 0 && bg != null && scanFixed(ctx.getAssets(), p, bg)) dep |= 2;
            }
        } catch (Throwable t) { dep = 3; }
        DEPENDENCE.put(key, dep);
        ThemePrefs.setDependence(key, ver, dep);
        return dep;
    }

    private static boolean scanFixed(android.content.res.AssetManager am, String path, java.util.regex.Pattern pat) throws java.io.IOException {
        String[] kids = am.list(path);
        if (kids == null || kids.length == 0) {
            if (!path.endsWith(".xml")) return false;
            try (java.io.InputStream in = am.open(path)) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                return pat.matcher(bo.toString("UTF-8")).find();
            }
        }
        for (String k : kids) if (scanFixed(am, path + "/" + k, pat)) return true;
        return false;
    }
}
