package it.tugaia56.oxydiantheme.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import it.tugaia56.oxydiantheme.R;
import it.tugaia56.oxydiantheme.utils.ThemePrefs;
import it.tugaia56.oxydiantheme.utils.ThemeProps;

/**
 * Colore delle icone Wi-Fi e segnale mobile. Non e' un overlay: il sistema OnePlus le ricolora da
 * solo, quindi la scelta viene pubblicata come proprieta' di sistema e la applica Oxydian (hook).
 */
final class IconColorDialog {
    /** nome mostrato, colore (0 = segue l'accento scelto) */
    private static final Object[][] COLORS = {
            {"Accento", 0},
            {"Bianco", 0xFFFFFFFF},
            {"Nero", 0xFF000000},
            {"Rosso", 0xFFFF3B30},
            {"Arancione", 0xFFFF9500},
            {"Giallo", 0xFFFFD60A},
            {"Verde", 0xFF34C759},
            {"Azzurro", 0xFF00B8D4},
            {"Blu", 0xFF2962FF},
            {"Viola", 0xFFAA00FF},
            {"Rosa", 0xFFFF4081},
    };

    interface Listener { void onSaved(); }

    private IconColorDialog() {}

    private static int colorOf(String name) {
        if (name.startsWith("#")) {
            try { return Color.parseColor(name); } catch (IllegalArgumentException e) { return 0xFFFFFFFF; }
        }
        for (Object[] c : COLORS) {
            if (c[0].equals(name)) {
                int v = (Integer) c[1];
                return v == 0 ? ThemePrefs.accentColor() : v;
            }
        }
        return 0;
    }

    /** Colore scelto per quel tipo (null = predefinito). */
    static Integer value(String kind) {
        String n = ThemePrefs.getIconColor(kind);
        return n.isEmpty() ? null : colorOf(n);
    }

    static String summary(Context ctx, String kind) {
        String n = ThemePrefs.getIconColor(kind);
        if (simple(kind)) {
            // le tre card: Predefinito / Accento / Personalizzato (un vecchio colore a nome conta come personalizzato)
            if (n.isEmpty()) return ctx.getString(R.string.options_default);
            return ctx.getString("Accento".equals(n) ? R.string.opt_accent : R.string.opt_custom);
        }
        if (n.startsWith("#")) return ctx.getString(R.string.opt_custom);
        return n.isEmpty() ? ctx.getString(R.string.options_default) : n;
    }

    private static boolean simple(String kind) {
        return "all".equals(kind) || "clock".equals(kind) || "batpct".equals(kind);
    }

    /** Predefinito, Accento, Personalizzato: come le scelte del Tastierino PIN. */
    private static void showSimple(Context ctx, String kind, int titleRes, Listener listener) {
        final String saved = ThemePrefs.getIconColor(kind);
        final String[] sel = {saved};
        int pad = (int) (20 * ctx.getResources().getDisplayMetrics().density);
        android.widget.RadioGroup group = new android.widget.RadioGroup(ctx);
        group.setPadding(pad, pad / 2, pad, 0);
        int[] labels = {R.string.options_default, R.string.opt_accent, R.string.opt_custom};
        int checked = saved.isEmpty() ? 0 : "Accento".equals(saved) ? 1 : 2;
        Runnable colours = () -> {
            for (int i = 0; i < group.getChildCount(); i++) {
                android.widget.RadioButton o = (android.widget.RadioButton) group.getChildAt(i);
                o.setTextColor(o.isChecked() ? ThemePrefs.accentColor() : ctx.getColor(R.color.text));
            }
        };
        for (int i = 0; i < labels.length; i++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(ctx);
            CharSequence label = ctx.getString(labels[i]);
            if (i == 0 && !"all".equals(kind)) label = label + " (" + ctx.getString(R.string.clock_same_as_icons).toLowerCase() + ")";
            rb.setText(label);
            rb.setId(View.generateViewId());
            rb.setButtonTintList(ColorStateList.valueOf(ThemePrefs.accentColor()));
            final int choice = i;
            rb.setOnClickListener(v -> {
                if (choice == 0) sel[0] = "";
                else if (choice == 1) sel[0] = "Accento";
                else {
                    int start = sel[0].isEmpty() || "Accento".equals(sel[0]) ? 0xFFFFFFFF : colorOf(sel[0]);
                    sel[0] = String.format("#%06X", start & 0xFFFFFF);
                    ColorPickDialog.show(ctx, start, R.string.opt_custom, false,
                            color -> sel[0] = String.format("#%06X", color & 0xFFFFFF));
                }
                colours.run();
            });
            group.addView(rb);
        }
        ((android.widget.RadioButton) group.getChildAt(checked)).setChecked(true);
        colours.run();
        Dialogs.show(ctx, new MaterialAlertDialogBuilder(ctx)
                .setTitle(titleRes)
                .setView(group)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dlg, w) -> {
                    ThemePrefs.setIconColor(kind, sel[0]);
                    republish();
                    listener.onSaved();
                }));
    }

    /** Pubblica la scelta attuale come proprieta' di sistema (all'avvio dell'app e dopo ogni cambio). */
    static void republish() {
        String w = ThemePrefs.getIconColor("wifi"), m = ThemePrefs.getIconColor("mobile");
        ThemeProps.publishIconColors(w.isEmpty() ? null : colorOf(w), m.isEmpty() ? null : colorOf(m));
        ThemeProps.publishNavColor(value("nav"));
        ThemeProps.publishBatteryColor(value("all"));
        ThemeProps.publishClockColor(value("clock"));
        ThemeProps.publishBatteryPctColor(value("batpct"));
    }

    private static String summary0(Context ctx, String kind) {
        return ("clock".equals(kind) || "batpct".equals(kind)) ? ctx.getString(R.string.clock_same_as_icons) : ctx.getString(R.string.options_default);
    }

    private static GradientDrawable circle(int fill, boolean selected, int accent) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        g.setStroke(selected ? 7 : 2, selected ? Color.WHITE : (fill == 0xFF2A2A30 ? accent : 0x55FFFFFF));
        return g;
    }

    static void show(Context ctx, String kind, int titleRes, Listener listener) {
        if (simple(kind)) {
            showSimple(ctx, kind, titleRes, listener);
            return;
        }
        float d = ctx.getResources().getDisplayMetrics().density;
        int pad = (int) (16 * d);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);

        final String[] sel = {ThemePrefs.getIconColor(kind)};
        GridLayout grid = new GridLayout(ctx);
        grid.setColumnCount(6);
        int cell = (int) (44 * d), m = (int) (4 * d);
        TextView name = new TextView(ctx);
        name.setTextColor(ctx.getColor(R.color.text_dim));
        name.setTextSize(13);
        name.setPadding(0, pad / 2, 0, 0);

        final int count = COLORS.length + 1;
        final int[] fills = new int[count];
        final String[] names = new String[count];
        fills[0] = 0xFF2A2A30;
        names[0] = "";
        for (int i = 0; i < COLORS.length; i++) {
            names[i + 1] = (String) COLORS[i][0];
            fills[i + 1] = colorOf(names[i + 1]);
        }
        Runnable refresh = () -> {
            for (int i = 0; i < count; i++) {
                grid.getChildAt(i).setBackground(circle(fills[i], names[i].equals(sel[0]), ThemePrefs.accentColor()));
            }
            name.setText(sel[0].isEmpty() ? summary0(ctx, kind) : sel[0].startsWith("#") ? ctx.getString(R.string.opt_custom) : sel[0]);
        };
        for (int i = 0; i < count; i++) {
            View v = new View(ctx);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = cell;
            lp.height = cell;
            lp.setMargins(m, m, m, m);
            v.setLayoutParams(lp);
            final String n = names[i];
            v.setOnClickListener(x -> { sel[0] = n; refresh.run(); });
            grid.addView(v);
        }
        box.addView(grid);
        box.addView(name);
        refresh.run();

        ScrollView sv = new ScrollView(ctx);
        sv.addView(box);
        Dialogs.show(ctx, new MaterialAlertDialogBuilder(ctx)
                .setTitle(titleRes)
                .setView(sv)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dlg, w) -> {
                    ThemePrefs.setIconColor(kind, sel[0]);
                    republish();
                    listener.onSaved();
                }));
    }
}
