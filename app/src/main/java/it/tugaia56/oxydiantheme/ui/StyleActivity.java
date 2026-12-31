package it.tugaia56.oxydiantheme.ui;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.RadioButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.topjohnwu.superuser.Shell;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import it.tugaia56.oxydiantheme.R;
import it.tugaia56.oxydiantheme.utils.ModuleSetup;
import it.tugaia56.oxydiantheme.utils.ThemePrefs;
import it.tugaia56.oxydiantheme.utils.overlay.OverlayUtil;
import it.tugaia56.oxydiantheme.utils.overlay.compiler.ThemeCompiler;

/**
 * Stili delle icone Wi-Fi e segnale mobile di SystemUI, come overlay (WIFI1 / SIG1).
 * Un solo stile per icona; "Predefinito" toglie l'overlay.
 */
public class StyleActivity extends AppCompatActivity {
    private static final String SYSTEMUI = "com.android.systemui";
    private static final String SETTINGS = "com.android.settings";
    /** Barra di navigazione a 3 tasti su crDroid e simili: la disegna il Taskbar del launcher (com.android.launcher3), con gli stessi nomi di SystemUI. */
    private static final String LAUNCHER3 = "com.android.launcher3";
    private static final String[] TARGET_PKG = {SYSTEMUI, SYSTEMUI, SYSTEMUI, SETTINGS, "it.tugaia56.oxydian", LAUNCHER3};
    private static final String[] SLOTS = {"WIFI1", "SIG1", "NAV1", "ICON1", "ICON2", "NAV2"};
    /** indice "insieme" (Wi-Fi + segnale) nelle sezioni */
    private static final int BOTH = 9;
    private static final String[] PREFIXES = {"WIFI_", "SIG_", "NAV_", "ICP_", "ICP_", "NAV_"};

    /** Riga: titolo di sezione (slot>=0, style==null e header) oppure stile. */
    private static class Row {
        final boolean header;
        final int slot;
        final String style; // "" = predefinito
        final String label;
        /** K_HEADER / K_STYLE (pagine barra di navigazione e Impostazioni) oppure K_OPT / K_SAME / K_APPLY (pagine Wi-Fi e Segnale) */
        final int kind;
        Row(boolean header, int slot, String style, String label) {
            this.header = header; this.slot = slot; this.style = style; this.label = label;
            this.kind = header ? K_HEADER : K_STYLE;
        }
        /** Riga di opzione: id = "icon", "size", "color" (kind K_OPT), "same" (K_SAME), "apply" (K_APPLY). */
        Row(int kind, int slot, String id) {
            this.header = false; this.slot = slot; this.style = id; this.label = ""; this.kind = kind;
        }
    }

    private static final int K_HEADER = 0, K_STYLE = 1, K_OPT = 2, K_SAME = 3, K_APPLY = 4;

    private final List<Row> mRows = new ArrayList<>();
    private final List<Row> mShown = new ArrayList<>();
    private final boolean[] mOpen = new boolean[10]; // sezioni: Wi-Fi+segnale, Wi-Fi, segnale (indice = slot)
    private final String[] mChoice = new String[6];
    /** Pagine Wi-Fi/Segnale: interruttore in alto spento = icone di serie (lo stile scelto resta ricordato in mChoice). */
    private final boolean[] mOff = new boolean[2];
    private boolean mBusy = false;
    private String mMode = "wifi";
    private List<String> mAllDirs = new ArrayList<>();

    /** Esiste lo stile per quell'icona (slot 0 = Wi-Fi, 1 = Segnale)? */
    private boolean styleExists(int slot, String style) {
        return style.isEmpty() || mAllDirs.contains(PREFIXES[slot] + style);
    }

    private boolean isWifiOrSignal() { return "wifi".equals(mMode) || "signal".equals(mMode); }
    private Button mApply;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_styles);
        mApply = findViewById(R.id.btn_apply);
        String m = getIntent().getStringExtra("mode");
        if (m != null) mMode = m;
        Button optBtn = findViewById(R.id.btn_icon_options);
        optBtn.setVisibility("settings".equals(mMode) ? View.VISIBLE : View.GONE);
        optBtn.setOnClickListener(v -> showIconOptions());
        // pagine Wi-Fi e Segnale: tutto e' nell'elenco (opzioni, interruttore, Applica); qui restano solo i controlli di barra e Impostazioni
        boolean ws = isWifiOrSignal();
        for (int k = 0; k <= 1; k++) mOff[k] = ThemePrefs.getStyle(SLOTS[k]).isEmpty();
        if (ws) ((TextView) findViewById(R.id.notice)).setText("signal".equals(mMode) ? R.string.styles_notice_signal : R.string.styles_notice_wifi);
        findViewById(R.id.row_same).setVisibility(View.GONE);
        mApply.setVisibility(ws ? View.GONE : View.VISIBLE);
        Button sizeBtn = findViewById(R.id.btn_icon_size);
        sizeBtn.setVisibility("nav".equals(mMode) ? View.VISIBLE : View.GONE);
        sizeBtn.setOnClickListener(v -> showIconSize());
        findViewById(R.id.btn_color_wifi).setVisibility(View.GONE);
        findViewById(R.id.btn_color_mobile).setVisibility(View.GONE);
        com.google.android.material.materialswitch.MaterialSwitch enableSw = findViewById(R.id.sw_enable);
        enableSw.setVisibility(ws ? View.VISIBLE : View.GONE);
        if (ws) {
            final int es = "signal".equals(mMode) ? 1 : 0;
            enableSw.setChecked(!mOff[es]);
            enableSw.setOnCheckedChangeListener((bt, on) -> {
                mOff[es] = !on;
                // riacceso senza uno stile ricordato: si apre l'elenco per sceglierne uno
                if (on && mChoice[es].isEmpty()) mOpen[es] = true;
                refreshShown();
                RecyclerView rv = findViewById(R.id.list);
                if (rv.getAdapter() != null) rv.getAdapter().notifyDataSetChanged();
            });
        }
        Button navColorBtn = findViewById(R.id.btn_color_nav);
        navColorBtn.setVisibility("nav".equals(mMode) ? View.VISIBLE : View.GONE);
        navColorBtn.setText(getString(R.string.color_nav_title) + "  \u00b7  " + IconColorDialog.summary(this, "nav"));
        navColorBtn.setOnClickListener(v -> IconColorDialog.show(this, "nav", R.string.color_nav_title, () -> {
            navColorBtn.setText(getString(R.string.color_nav_title) + "  \u00b7  " + IconColorDialog.summary(this, "nav"));
            // maniglia/pillola: overlay di SystemUI rifatto dalla pagina principale; tasti: Oxydian dopo il riavvio dell'interfaccia
            ThemePrefs.setNavPending(true);
            final android.content.Context app = getApplicationContext();
            new Thread(() -> {
                // tasti nel launcher (Android puro): il colore e' dentro l'overlay NAV2
                if (!ThemePrefs.getStyle("NAV2").isEmpty() || IconColorDialog.value("nav") != null) {
                    if (ThemePrefs.getStyle("NAV2").isEmpty()) ThemePrefs.setStyle("NAV2", "none");
                    rebuildStale(app);
                }
                runOnUiThread(this::finish);   // la pagina principale rifa l'overlay e riavvia l'interfaccia
            }).start();
        }));
        android.widget.ImageButton back = findViewById(R.id.btn_back);
        back.setImageTintList(android.content.res.ColorStateList.valueOf(ThemePrefs.accentColor()));
        back.setOnClickListener(v -> finish());
        ((TextView) findViewById(R.id.title)).setText("nav".equals(mMode) ? R.string.card_nav : "settings".equals(mMode) ? R.string.card_settings
                : "signal".equals(mMode) ? R.string.card_signal : R.string.card_wifi);
        if ("nav".equals(mMode)) mOpen[2] = true;
        if ("settings".equals(mMode)) mOpen[3] = true;
        RecyclerView list = findViewById(R.id.list);
        list.setLayoutManager(new LinearLayoutManager(this));
        for (int i = 0; i < SLOTS.length; i++) mChoice[i] = ThemePrefs.getStyle(SLOTS[i]);
        // icona spenta: si ricorda l'ultimo stile, cosi' riaccendendo si torna a quello
        for (int k = 0; k <= 1; k++) if (mChoice[k].isEmpty()) mChoice[k] = ThemePrefs.getLastStyle(SLOTS[k]);
        buildRows();
        // scelte salvate per uno stile che non esiste per quell'icona (versioni precedenti): tornano a predefinito
        for (int k = 0; k <= 1; k++) if (!styleExists(k, mChoice[k])) mChoice[k] = "";
        refreshShown();
        list.setAdapter(new Adapter());
        mApply.setOnClickListener(v -> onApply());
        Tint.tree(findViewById(android.R.id.content));
    }

    private void buildRows() {
        String[] dirs = new String[0];
        try {
            String[] l = getAssets().list("CompileOnDemand/" + SYSTEMUI);
            String[] l2 = getAssets().list("CompileOnDemand/" + SETTINGS);
            List<String> both = new ArrayList<>();
            if (l != null) both.addAll(Arrays.asList(l));
            if (l2 != null) both.addAll(Arrays.asList(l2));
            dirs = both.toArray(new String[0]);
        } catch (Exception ignored) {}
        Arrays.sort(dirs);
        mAllDirs = Arrays.asList(dirs);
        int[] titles = {R.string.section_wifi, R.string.section_signal, R.string.section_nav, R.string.card_settings};
        for (int s = 0; s < SLOTS.length; s++) {
            if (s == 4 || s == 5) continue; // ICON2 (icona di Oxydian in Impostazioni) segue ICON1, NAV2 (launcher) segue NAV1
            boolean inMode = s == 0 ? "wifi".equals(mMode) : s == 1 ? "signal".equals(mMode) : s == 2 ? "nav".equals(mMode) : "settings".equals(mMode);
            if (!inMode) continue;
            boolean ws = s <= 1;
            if (ws) mRows.add(new Row(K_OPT, s, "icon"));
            else {
                mRows.add(new Row(true, s, null, getString(titles[s])));
                mRows.add(new Row(false, s, "", getString(R.string.style_none)));
            }
            for (String d : dirs) {
                if (!d.startsWith(PREFIXES[s])) continue;
                String name = d.substring(PREFIXES[s].length());
                String label = pretty(name);
                // stile che esiste solo per questa icona (non per l'altra)
                if (s <= 1 && !mAllDirs.contains(PREFIXES[1 - s] + name))
                    label += "  ·  " + getString(s == 0 ? R.string.only_wifi : R.string.only_signal);
                mRows.add(new Row(false, s, name, label));
            }
            if (ws) {
                mRows.add(new Row(K_OPT, s, "size"));
                mRows.add(new Row(K_OPT, s, "color"));
                mRows.add(new Row(K_SAME, s, "same"));
                mRows.add(new Row(K_APPLY, s, "apply"));
            }
        }
    }

    /** Solo le righe delle sezioni aperte (le intestazioni si vedono sempre). */
    private void refreshShown() {
        mShown.clear();
        for (Row r : mRows) {
            if (r.kind == K_STYLE) {
                if (mOpen[r.slot] && !(r.slot <= 1 && mOff[r.slot])) mShown.add(r);
            } else mShown.add(r);
        }
    }

    private String currentLabel(int slot) {
        if (slot == BOTH) {
            return mChoice[0].isEmpty() || !mChoice[0].equals(mChoice[1]) ? "" : pretty(mChoice[0]);
        }
        return mChoice[slot].isEmpty() ? "" : pretty(mChoice[slot]);
    }

    private static String pretty(String n) {
        if (n.equals("oneui")) return "One UI";
        switch (n) {
            case "pui_v1": return "PUI v1";
            case "pui_v2": return "PUI v2";
            case "pui_v3": return "PUI v3";
            case "hos": return "HOS";
            case "oos": return "ColorOS / OOS";
            case "oos_stock": return "ColorOS / OOS Stock";
            default: break;
        }
        String[] parts = n.split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(p.substring(0, 1).toUpperCase(Locale.ROOT)).append(p.substring(1));
        }
        return sb.toString();
    }

    private class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public int getItemViewType(int pos) {
            Row r = mShown.get(pos);
            return r.kind == K_HEADER ? 0 : r.kind == K_STYLE ? 1 : r.kind == K_APPLY ? 4 : 2;
        }

        @NonNull @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            if (type == 0) {
                TextView t = new TextView(parent.getContext());
                t.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                int pad = (int) (12 * getResources().getDisplayMetrics().density);
                t.setPadding(pad, pad * 2, pad, pad / 2);
                t.setTextSize(15);
                t.setTextColor(it.tugaia56.oxydiantheme.utils.ThemePrefs.accentColor());
                return new RecyclerView.ViewHolder(t) {};
            }
            if (type == 2) {
                return new RecyclerView.ViewHolder(LayoutInflater.from(parent.getContext())
                        .inflate(R.layout.item_option, parent, false)) {};
            }
            if (type == 4) {
                View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_apply, parent, false);
                Tint.tree(v);
                return new RecyclerView.ViewHolder(v) {};
            }
            return new RecyclerView.ViewHolder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_style, parent, false)) {};
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder h, int pos) {
            Row r = mShown.get(pos);
            if (r.kind == K_APPLY) {
                Button b = h.itemView.findViewById(R.id.btn_apply);
                b.setEnabled(!mBusy);
                b.setOnClickListener(v -> onApply());
                return;
            }
            if (r.kind == K_OPT || r.kind == K_SAME) {
                bindOption(h.itemView, r);
                return;
            }
            if (r.header) {
                String cur = currentLabel(r.slot);
                ((TextView) h.itemView).setText((mOpen[r.slot] ? "▾  " : "▸  ") + r.label
                        + (cur.isEmpty() ? "" : "  ·  " + cur));
                h.itemView.setOnClickListener(v -> {
                    mOpen[r.slot] = !mOpen[r.slot];
                    refreshShown();
                    notifyDataSetChanged();
                });
                return;
            }
            boolean sel = r.slot == BOTH
                    ? (r.style.equals(mChoice[0]) && r.style.equals(mChoice[1]))
                    : r.style.equals(mChoice[r.slot]);
            TextView nameView = h.itemView.findViewById(R.id.name);
            nameView.setText(r.label);
            nameView.setTextColor(sel ? ThemePrefs.accentColor() : getColor(R.color.text));
            fillPreviews(h.itemView.findViewById(R.id.previews), r, sel);
            RadioButton rb = h.itemView.findViewById(R.id.radio);
            rb.setChecked(sel);
            h.itemView.setOnClickListener(v -> {
                if (mBusy) return;
                if (ThemePrefs.isSameIcon() && (r.slot == 0 || r.slot == 1)) {
                    if (styleExists(0, r.style) && styleExists(1, r.style)) {
                        mChoice[0] = r.style;
                        mChoice[1] = r.style;
                    } else {
                        // stile presente solo per una delle due icone: cambia solo quella
                        mChoice[r.slot] = r.style;
                        Toast.makeText(StyleActivity.this, R.string.same_only_one, Toast.LENGTH_LONG).show();
                    }
                } else mChoice[r.slot] = r.style;
                refreshShown();
                notifyDataSetChanged();
            });
        }

        @Override public int getItemCount() { return mShown.size(); }
    }

    private void refreshList() {
        refreshShown();
        RecyclerView rv = findViewById(R.id.list);
        if (rv.getAdapter() != null) rv.getAdapter().notifyDataSetChanged();
    }

    /** Righe di opzione delle pagine Wi-Fi e Segnale: titolo, riassunto della scelta attuale e, per l'icona, le anteprime. */
    private void bindOption(View v, Row r) {
        final int s = r.slot;
        final boolean off = mOff[s];
        TextView title = v.findViewById(R.id.opt_title);
        TextView summary = v.findViewById(R.id.opt_summary);
        android.widget.LinearLayout previews = v.findViewById(R.id.opt_previews);
        com.google.android.material.materialswitch.MaterialSwitch sw = v.findViewById(R.id.opt_switch);
        sw.setOnCheckedChangeListener(null);
        sw.setVisibility(View.GONE);
        previews.removeAllViews();
        previews.setVisibility(View.GONE);
        v.setOnClickListener(null);
        v.setAlpha(1f);
        if (r.kind == K_SAME) {
            title.setText(R.string.section_both);
            summary.setVisibility(View.GONE);
            sw.setVisibility(View.VISIBLE);
            sw.setChecked(ThemePrefs.isSameIcon());
            Tint.sw(sw);
            sw.setOnCheckedChangeListener((bt, on) -> {
                ThemePrefs.setSameIcon(on);
                if (on) {
                    // si parte dall'icona della pagina in cui ci si trova
                    int src = s;
                    if (styleExists(0, mChoice[src]) && styleExists(1, mChoice[src])) {
                        mChoice[0] = mChoice[src];
                        mChoice[1] = mChoice[src];
                    }
                    refreshList();
                }
            });
            v.setOnClickListener(x -> sw.toggle());
            v.setAlpha(off ? 0.4f : 1f);
            sw.setEnabled(!off);
            if (off) v.setOnClickListener(null);
            return;
        }
        summary.setVisibility(View.VISIBLE);
        v.setAlpha(off ? 0.4f : 1f);
        if ("icon".equals(r.style)) {
            title.setText(s == 0 ? R.string.section_wifi : R.string.section_signal);
            String cur = mChoice[s].isEmpty() ? getString(R.string.style_none) : pretty(mChoice[s]);
            summary.setText((mOpen[s] && !off ? "▾  " : "▸  ") + cur);
            if (!mChoice[s].isEmpty()) {
                previews.setVisibility(View.VISIBLE);
                fillPreviews(previews, new Row(false, s, mChoice[s], ""), false);
            }
            if (!off) v.setOnClickListener(x -> {
                mOpen[s] = !mOpen[s];
                refreshList();
            });
        } else if ("size".equals(r.style)) {
            title.setText(R.string.icon_size_title);
            summary.setText(ThemePrefs.getIconSize() + " dp");
            if (!off) v.setOnClickListener(x -> showIconSize());
        } else {
            final String kind = s == 0 ? "wifi" : "mobile";
            final int titleRes = s == 0 ? R.string.color_wifi_title : R.string.color_mobile_title;
            title.setText(titleRes);
            summary.setText(IconColorDialog.summary(this, kind));
            if (!off) v.setOnClickListener(x -> IconColorDialog.show(this, kind, titleRes, () -> {
                refreshList();
                rebuildThenRestart();
            }));
        }
    }

    /** Anteprima: le icone dello stile (stesse risorse che finiscono nell'overlay), colorate come la barra. */
    private void fillPreviews(android.widget.LinearLayout box, Row r, boolean selected) {
        box.removeAllViews();
        if (r.style.isEmpty()) { box.setVisibility(View.GONE); return; }
        box.setVisibility(View.VISIBLE);
        List<String> names = new ArrayList<>();
        if (r.slot == 0 || r.slot == BOTH) {
            for (int i : r.slot == 0 ? new int[]{1, 2, 3, 4} : new int[]{2, 4}) names.add("pv_wifi_" + r.style + "_" + i);
        }
        if (r.slot == 1 || r.slot == BOTH) {
            for (int i : r.slot == 1 ? new int[]{1, 2, 3, 4} : new int[]{2, 4}) names.add("pv_sig_" + r.style + "_" + i);
        }
        if (r.slot == 2) {
            for (String part : new String[]{"back", "home", "recent"}) names.add("pv_nav_" + r.style + "_" + part);
        }
        if (r.slot == 3) {
            for (String part : new String[]{"wifi", "wallpaper", "battery", "about"}) names.add("pv_set_" + r.style + "_" + part);
        }
        float d = getResources().getDisplayMetrics().density;
        int size = (int) (22 * d), gap = (int) (10 * d);
        int tint = selected ? ThemePrefs.accentColor() : getColor(R.color.text);
        for (String n : names) {
            int id = getResources().getIdentifier(n, "drawable", getPackageName());
            if (id == 0) continue;
            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setImageResource(id);
            if (r.slot != 3) {
                iv.setImageTintList(android.content.res.ColorStateList.valueOf(tint));
            } else if ("oos".equals(r.style)) {
                // OOS: icone bianche dentro un cerchio con l'accento
                iv.setImageTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE));
                android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
                circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                circle.setColor(0x00000000);
                circle.setStroke((int) (1.5f * d), ThemePrefs.accentColor());
                iv.setBackground(circle);
                int pp = (int) (4 * d);
                iv.setPadding(pp, pp, pp, pp);
            } else if (!"oos_stock".equals(r.style)) {
                // PUI e HOS: tinta con l'accento. OOS Stock: colori originali
                iv.setImageTintList(android.content.res.ColorStateList.valueOf(ThemePrefs.accentColor()));
            }
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(size, size);
            lp.setMarginEnd(gap);
            box.addView(iv, lp);
        }
    }

    private static Map<String, String> states() {
        Map<String, String> out = new HashMap<>();
        try {
            for (String line : Shell.cmd("cmd overlay list | grep " + ThemeCompiler.PREFIX).exec().getOut()) {
                line = line.trim();
                if (line.length() > 4) out.put(line.substring(3).trim(), line.substring(0, 3));
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static boolean batchOpenFinal(List<String> a, List<String> b, List<String> c) {
        return !a.isEmpty() || !b.isEmpty() || !c.isEmpty();
    }

    // ── Pack icone Impostazioni: risorse dinamiche e opzioni ─────────────────

    private static final int OPT_BG_COLOR = 0, OPT_SOLID = 1, OPT_SHAPE = 2, OPT_ICON_COLOR = 3;

    /**
     * Le opzioni dei pack icone sono separate per famiglia: i tre stili PUI hanno le loro (prefisso "pui_"),
     * gli altri (OOS, HOS, OOS Stock) usano quelle di sempre, cosi' si puo' avere bianco negli uni e accento negli altri.
     */
    private static String optFamily(String pack) {
        return pack != null && pack.startsWith("pui_") ? "pui_" : "";
    }

    private static String iconOptsKey(String pack) {
        String f = optFamily(pack);
        return ThemePrefs.getIconOpt(f + "bgcolor", 0) + "," + ThemePrefs.getIconOpt(f + "solid", 0) + ","
                + ThemePrefs.getIconOpt(f + "shape", 0) + "," + ThemePrefs.getIconOpt(f + "iconcolor", 0)
                + "," + (GradBorder.isOn() ? String.join("/", GradBorder.overlayValues()) + "@" + GradBorder.overlayAngle() : "off");
    }

    private static String colorHex(int choice) {
        switch (choice) {
            case 0: return String.format("#%08X", ThemePrefs.accentColor());
            case 1: return "#FFFFFF";
            default: return "#000000";
        }
    }

    /** Stesse risorse (res/values/Obsidian.xml) che costruiva Oxydian per ogni pack. */
    private static String settingsValuesXml(String pack) {
        String f = optFamily(pack);
        int bgColor = ThemePrefs.getIconOpt(f + "bgcolor", 0);
        boolean solid = ThemePrefs.getIconOpt(f + "solid", 0) == 1;
        int shape = ThemePrefs.getIconOpt(f + "shape", 0);
        int iconColor = ThemePrefs.getIconOpt(f + "iconcolor", 0);
        String head = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n";
        if ("oos_stock".equals(pack)) {
            return head + "    <color name=\"bg_color\">#00000000</color>\n"
                    + "    <color name=\"solid_bg_color\">#00000000</color>\n"
                    + "    <dimen name=\"top_left\">0dp</dimen>\n    <dimen name=\"top_right\">0dp</dimen>\n"
                    + "    <dimen name=\"bottom_left\">0dp</dimen>\n    <dimen name=\"bottom_right\">0dp</dimen>\n</resources>";
        }
        if (pack.startsWith("pui_")) {
            return head + "    <color name=\"monet_color\">" + colorHex(iconColor) + "</color>\n</resources>";
        }
        StringBuilder sb = new StringBuilder(head);
        sb.append("    <color name=\"bg_color\">").append(colorHex(bgColor)).append("</color>\n");
        sb.append("    <color name=\"solid_bg_color\">").append(solid ? colorHex(bgColor) : "#00000000").append("</color>\n");
        sb.append("    <color name=\"icon_color\">").append(colorHex(iconColor)).append("</color>\n");
        String[] c;
        switch (shape) {
            case 1: c = new String[]{"15dp", "15dp", "15dp", "15dp"}; break;
            case 2: c = new String[]{"4.0dp", "4.0dp", "4.0dp", "4.0dp"}; break;
            case 3: c = new String[]{"90.0dp", "90.0dp", "90.0dp", "24.0dp"}; break;
            case 4: c = new String[]{"2.0dp", "14.0dp", "14.0dp", "2.0dp"}; break;
            default: c = new String[]{"18dp", "18dp", "18dp", "18dp"}; break;
        }
        sb.append("    <dimen name=\"top_left\">").append(c[0]).append("</dimen>\n");
        sb.append("    <dimen name=\"top_right\">").append(c[1]).append("</dimen>\n");
        sb.append("    <dimen name=\"bottom_left\">").append(c[2]).append("</dimen>\n");
        sb.append("    <dimen name=\"bottom_right\">").append(c[3]).append("</dimen>\n");
        // Bordo sfumato: anello in sfumatura sopra il bordo normale; trasparente se spento o se il bordo non e' in accento.
        boolean grad = GradBorder.isOn() && bgColor == 0;
        String[] gv = GradBorder.overlayValues();
        for (int i = 0; i < 3; i++) {
            sb.append("    <color name=\"oxy_grad_c").append(i + 1).append("\">").append(grad ? gv[i] : "#00000000").append("</color>\n");
        }
        sb.append("    <integer name=\"oxy_grad_angle\">").append(grad ? GradBorder.overlayAngle() : 315).append("</integer>\n");
        sb.append("    <color name=\"oxy_grad_mask\">").append(!grad ? "#00000000"
                : solid ? colorHex(bgColor) : "@*android:color/system_background_dark").append("</color>\n");
        String[] nm = {"top_left_in", "top_right_in", "bottom_left_in", "bottom_right_in"};
        for (int i = 0; i < 4; i++) {
            float r = Math.max(0f, Float.parseFloat(c[i].replace("dp", "")) - 1.5f);
            sb.append("    <dimen name=\"").append(nm[i]).append("\">").append(r).append("dp</dimen>\n");
        }
        return sb.append("</resources>").toString();
    }

    private void addGroup(android.widget.LinearLayout box, int titleRes, String optKey, int[] entryRes, int pad) {
        TextView t = new TextView(this);
        t.setText(titleRes);
        t.setTextColor(ThemePrefs.accentColor());
        t.setTextSize(15);
        t.setPadding(0, pad / 2, 0, pad / 4);
        box.addView(t);
        android.widget.RadioGroup rg = new android.widget.RadioGroup(this);
        int cur = ThemePrefs.getIconOpt(optKey, 0);
        for (int i = 0; i < entryRes.length; i++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setText(entryRes[i]);
            rb.setId(View.generateViewId());
            rb.setChecked(i == cur);
            rb.setButtonTintList(android.content.res.ColorStateList.valueOf(ThemePrefs.accentColor()));
            final int idx = i;
            rb.setOnClickListener(v -> {
                ThemePrefs.setIconOpt(optKey, idx);
                for (int k = 0; k < rg.getChildCount(); k++) {
                    android.widget.RadioButton o = (android.widget.RadioButton) rg.getChildAt(k);
                    o.setTextColor(o.isChecked() ? ThemePrefs.accentColor() : getColor(R.color.text));
                }
            });
            rg.addView(rb);
        }
        for (int k = 0; k < rg.getChildCount(); k++) {
            android.widget.RadioButton o = (android.widget.RadioButton) rg.getChildAt(k);
            o.setTextColor(o.isChecked() ? ThemePrefs.accentColor() : getColor(R.color.text));
        }
        box.addView(rg);
    }

    private void showIconOptions() {
        String pack = mChoice[3];
        if (pack.isEmpty() || "oos_stock".equals(pack)) {
            Toast.makeText(this, pack.isEmpty() ? R.string.icopt_pick_first : R.string.icopt_none, Toast.LENGTH_LONG).show();
            return;
        }
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        int[] colors = {R.string.icopt_accent, R.string.icopt_white, R.string.icopt_black};
        if (!pack.startsWith("pui_")) {
            addGroup(box, R.string.icopt_bg_color, optFamily(pack) + "bgcolor", colors, pad);
            addGroup(box, R.string.icopt_solid, optFamily(pack) + "solid", new int[]{R.string.icopt_no, R.string.icopt_yes}, pad);
            addGroup(box, R.string.icopt_shape, optFamily(pack) + "shape", new int[]{R.string.icopt_circle, R.string.icopt_squircle,
                    R.string.icopt_rounded, R.string.icopt_teardrop, R.string.icopt_diamond}, pad);
        }
        addGroup(box, R.string.icopt_icon_color, optFamily(pack) + "iconcolor", colors, pad);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.icopt_title)
                .setView(sv)
                .setPositiveButton(android.R.string.ok, null));
    }

    /** Il colore scelto e' scritto nei disegni dell'overlay: va rifatto, poi si riavvia l'interfaccia. */
    private void rebuildThenRestart() {
        final android.content.Context app = getApplicationContext();
        Toast.makeText(this, R.string.working, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            rebuildStale(app);
            runOnUiThread(this::restartUi);
        }).start();
    }

    private void restartUi() {
        Toast.makeText(this, R.string.restart_ui_toast, Toast.LENGTH_SHORT).show();
        new Thread(() -> it.tugaia56.oxydiantheme.utils.UiRestart.run()).start();
    }

    private void showIconSize() {
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        android.widget.RadioGroup rg = new android.widget.RadioGroup(this);
        final boolean navSize = "nav".equals(mMode);
        final int defDp = navSize ? 24 : 15;
        int cur = navSize ? ThemePrefs.getNavSize() : ThemePrefs.getIconSize();
        for (int dp = navSize ? 18 : 12; dp <= (navSize ? 36 : 20); dp++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(this);
            rb.setText(dp + " dp" + (dp == defDp ? " (" + getString(R.string.options_default).toLowerCase() + ")" : ""));
            rb.setId(View.generateViewId());
            rb.setChecked(dp == cur);
            rb.setButtonTintList(android.content.res.ColorStateList.valueOf(ThemePrefs.accentColor()));
            final int v = dp;
            rb.setOnClickListener(x -> {
                if (navSize) ThemePrefs.setNavSize(v); else ThemePrefs.setIconSize(v);
                for (int k = 0; k < rg.getChildCount(); k++) {
                    android.widget.RadioButton o = (android.widget.RadioButton) rg.getChildAt(k);
                    o.setTextColor(o.isChecked() ? ThemePrefs.accentColor() : getColor(R.color.text));
                }
            });
            rg.addView(rb);
        }
        for (int k = 0; k < rg.getChildCount(); k++) {
            android.widget.RadioButton o = (android.widget.RadioButton) rg.getChildAt(k);
            o.setTextColor(o.isChecked() ? ThemePrefs.accentColor() : getColor(R.color.text));
        }
        box.addView(rg);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        Dialogs.show(this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.icon_size_title)
                .setView(sv)
                .setOnDismissListener(d -> refreshList())
                .setPositiveButton(android.R.string.ok, null));
        Toast.makeText(this, R.string.icon_size_hint, Toast.LENGTH_LONG).show();
    }

    /** Dimensione da applicare allo slot (0 = di serie / non prevista). */
    private static int sizeFor(int i) {
        if (i <= 1) return ThemePrefs.getIconSize();
        if (i == 2 || i == 5) return ThemePrefs.getNavSize() == 24 ? 0 : ThemePrefs.getNavSize();
        return 0;
    }

    private static String sizeKey(int i) {
        if (i <= 1) return ":s" + ThemePrefs.getIconSize() + colorKey(i);
        if (i == 2) return ":s" + ThemePrefs.getNavSize();
        if (i == 5) {
            Integer c = IconColorDialog.value("nav");
            return ":s" + ThemePrefs.getNavSize() + (c == null ? "" : ":c" + Integer.toHexString(c));
        }
        return "";
    }

    /** Valori extra dell'overlay dello slot: pack icone di Impostazioni (3, 4) oppure colore dei tasti nel launcher (5). */
    private static String valuesFor(int i, String style) {
        if (i == 3 || i == 4) return settingsValuesXml(style);
        if (i == 5) {
            Integer c = IconColorDialog.value("nav");
            if (c == null) return null;
            String hex = String.format("#FF%06X", c & 0xFFFFFF);
            return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n"
                    + "    <color name=\"taskbar_nav_icon_light_color\">" + hex + "</color>\n"
                    + "    <color name=\"taskbar_nav_icon_dark_color\">" + hex + "</color>\n"
                    + "    <color name=\"taskbar_nav_icon_light_color_on_home\">" + hex + "</color>\n"
                    + "    <color name=\"taskbar_nav_icon_dark_color_on_home\">" + hex + "</color>\n</resources>";
        }
        return null;
    }

    /** Colore scelto per le icone di quello slot (0 = Wi-Fi, 1 = segnale), null = predefinito. */
    private static Integer slotColor(int i) {
        return i == 0 ? IconColorDialog.value("wifi") : i == 1 ? IconColorDialog.value("mobile") : null;
    }

    private static String colorKey(int i) {
        Integer c = slotColor(i);
        return c == null ? "" : ":c" + Integer.toHexString(c);
    }

    /**
     * Cambiato l'accento: gli stili gia' scelti (icone Wi-Fi/segnale, pack icone Impostazioni) hanno l'accento scritto dentro
     * quando vengono costruiti, quindi vanno rifatti. Non riavvia SystemUI (lo si chiede all'utente alla fine).
     * Chiamare fuori dal thread principale.
     */
    static void rebuildStale(Context ctx) {
        it.tugaia56.oxydiantheme.utils.OxyLog.log("rebuildStale: reading states");
        Map<String, String> before = states();
        List<String> refresh = new ArrayList<>();
        long updated = 0;
        updated = MainActivity.updatedTime(ctx);
        String accent = String.format("%08X", ThemePrefs.accentColor()) + ":" + updated;
        boolean batchOpen = false;
        try {
            for (int i = 0; i < SLOTS.length; i++) {
                String slot = SLOTS[i], ov = ThemeCompiler.namedPackage(slot);
                String style = ThemePrefs.getStyle(slot);
                if (style.isEmpty()) continue;
                if (i == 4 || i == 5) {
                    try { ctx.getPackageManager().getPackageInfo(TARGET_PKG[i], 0); }
                    catch (Exception notInstalled) { continue; }
                }
                String st = before.get(ov);
                boolean active = "[x]".equals(st);
                String sig = style + ":" + accent + ":" + MainActivity.assetHash(TARGET_PKG[i]) + ((i == 3 || i == 4) ? ":" + iconOptsKey(style) : "")
                        + sizeKey(i);
                if (sig.equals(ThemePrefs.getStyleBuilt(slot))) continue;
                if (!batchOpen) { ThemeCompiler.beginBatch(); batchOpen = true; }
                it.tugaia56.oxydiantheme.utils.OxyLog.log("rebuildStale: build " + slot + " (" + style + ")");
                try {
                    if (!ThemeCompiler.buildNamedInBatch(TARGET_PKG[i], PREFIXES[i] + style, slot, null,
                            valuesFor(i, style),
                            sizeFor(i), slotColor(i))) {
                        ThemePrefs.setStyleBuilt(slot, sig);
                        if (active) refresh.add(ov);
                    }
                } catch (Throwable t) {
                    android.util.Log.e("OxyTheme", "style " + slot + " rebuild failed", t);
                }
            }
            // il bordo delle card di Impostazioni (Android puro) non e' fra gli stili qui sopra: va rifatto anche lui
            String cards = ThemeCompiler.namedPackage(SettingsCards.OVERLAY_NAME);
            if (SettingsCards.usesBorder(ThemePrefs.getSettingsCards()) && before.get(cards) != null
                    && !SettingsCards.signature(ctx).equals(ThemePrefs.getStyleBuilt(SettingsCards.OVERLAY_NAME))) {
                if (!batchOpen) { ThemeCompiler.beginBatch(); batchOpen = true; }
                it.tugaia56.oxydiantheme.utils.OxyLog.log("rebuildStale: build settings cards");
                try {
                    if (!SettingsCards.build(ctx) && "[x]".equals(before.get(cards))) refresh.add(cards);
                } catch (Throwable t) {
                    android.util.Log.e("OxyTheme", "settings cards rebuild failed", t);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            it.tugaia56.oxydiantheme.utils.OxyLog.log("rebuildStale: endBatch refresh=" + refresh.size());
            if (batchOpen) ThemeCompiler.endBatch(refresh);
            it.tugaia56.oxydiantheme.utils.OxyLog.log("rebuildStale: endBatch done");
        }
    }

    private void onApply() {
        if (mBusy) return;
        mBusy = true;
        mApply.setEnabled(false);
        Toast.makeText(this, R.string.working, Toast.LENGTH_SHORT).show();
        final String[] choice = mChoice.clone();
        for (int k = 0; k <= 1; k++) {
            if (!choice[k].isEmpty()) ThemePrefs.setLastStyle(SLOTS[k], choice[k]);
            if (mOff[k]) choice[k] = "";
        }
        if (isWifiOrSignal()) refreshList();
        // uno stile inesistente per quell'icona (non dovrebbe succedere) si ignora: resta quello di prima
        for (int k = 0; k <= 1; k++) if (!styleExists(k, choice[k])) choice[k] = "";
        choice[4] = choice[3];
        choice[5] = choice[2];
        if (choice[5].isEmpty() && IconColorDialog.value("nav") != null) choice[5] = "none";   // solo il colore dei tasti
        new Thread(() -> {
            int failed = 0;
            boolean removed = false, notActive = false;
            Map<String, String> before = states();
            List<String> refresh = new ArrayList<>(), toEnable = new ArrayList<>(),
                    toDisable = new ArrayList<>(), toRemove = new ArrayList<>();
            long updated = 0;
            updated = MainActivity.updatedTime(this);
            String accent = String.format("%08X", ThemePrefs.accentColor()) + ":" + updated;
            boolean batchOpen = false;
            try {
                ModuleSetup.ensure();
                for (int i = 0; i < SLOTS.length; i++) {
                    if (i == 4 || i == 5) {
                        // l'icona di Oxydian dentro Impostazioni / i tasti nel launcher: solo se quell'app e' installata
                        try { getPackageManager().getPackageInfo(TARGET_PKG[i], 0); }
                        catch (Exception notInstalled) { continue; }
                    }
                    String slot = SLOTS[i], ov = ThemeCompiler.namedPackage(slot);
                    String st = before.get(ov);
                    boolean active = "[x]".equals(st);
                    ThemePrefs.setStyle(slot, choice[i]);
                    if (choice[i].isEmpty()) {
                        if (active) toDisable.add(ov);
                        if (st != null) removed = true;
                        toRemove.add(slot);
                        ThemePrefs.setStyleBuilt(slot, "");
                        continue;
                    }
                    String sig = choice[i] + ":" + accent + ((i == 3 || i == 4) ? ":" + iconOptsKey(choice[i]) : "") + sizeKey(i);
                    if ("[ ]".equals(st)) toEnable.add(ov);
                    if (active && sig.equals(ThemePrefs.getStyleBuilt(slot))) continue;
                    if (!batchOpen) { ThemeCompiler.beginBatch(); batchOpen = true; }
                    try {
                        if (ThemeCompiler.buildNamedInBatch(TARGET_PKG[i], PREFIXES[i] + choice[i], slot, null,
                                valuesFor(i, choice[i]),
                                sizeFor(i), slotColor(i))) {
                            failed++;
                        } else {
                            ThemePrefs.setStyleBuilt(slot, sig);
                            if (active) refresh.add(ov);
                            else if (st == null) notActive = true;
                        }
                    } catch (Throwable t) {
                        failed++;
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (batchOpen) ThemeCompiler.endBatch(refresh);
            }
            ThemeCompiler.disable(toDisable);
            if (!toEnable.isEmpty()) OverlayUtil.enableOverlays(toEnable.toArray(new String[0]));
            ThemeCompiler.removeNamedApks(toRemove);
            // la barra di stato non rilegge da sola le icone cambiate: la si riavvia (schermo di blocco per un attimo)
            if (batchOpenFinal(refresh, toEnable, toDisable)) it.tugaia56.oxydiantheme.utils.UiRestart.run();

            final int f = failed;
            final boolean fRemoved = removed, fNeedReboot = notActive;
            new Handler(Looper.getMainLooper()).post(() -> {
                mBusy = false;
                mApply.setEnabled(true);
                if (isWifiOrSignal()) refreshList();
                String msg;
                if (f > 0) msg = getString(R.string.failed_n, f);
                else if (fNeedReboot) msg = getString(R.string.applied_reboot);
                else msg = getString(R.string.applied);
                Toast.makeText(StyleActivity.this, msg, Toast.LENGTH_LONG).show();
                if (fRemoved) {
                    Dialogs.show(StyleActivity.this, new com.google.android.material.dialog.MaterialAlertDialogBuilder(StyleActivity.this)
                            .setTitle(R.string.off_title)
                            .setMessage(R.string.styles_off_note)
                            .setPositiveButton(android.R.string.ok, null));
                }
            });
        }).start();
    }
}
