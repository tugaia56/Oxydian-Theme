package it.tugaia56.oxydiantheme.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import it.tugaia56.oxydiantheme.R;
import it.tugaia56.oxydiantheme.utils.ThemePrefs;

/**
 * Colori di sistema: accento e sfondo scelti tra i preset di Dark Shadow Theme (overlay su "android").
 * Salva le scelte come opzioni dell'overlay e usa l'accento anche per i temi delle app.
 */
final class SystemColorsDialog {
    static final String PKG = "android";
    private static final String BASE = "CompileOnDemand/android/OPT/";

    interface Listener { void onSaved(int accentColor); }

    /** Sfondo trasparente a scelta: non ha una cartella negli asset, il corpo si genera da Transparency_Medium. */
    static final String TRANSPARENCY_CUSTOM = "Transparency_Custom";
    private static final String[] TRANSPARENCIES = {"Transparency_Lower", "Transparency_Medium",
            "Transparency_Higher", "Transparency_Crazy_Full", TRANSPARENCY_CUSTOM};

    private SystemColorsDialog() {}

    /** Opacita' (0-255) del nero della trasparenza libera: 100% di trasparenza = 0. */
    static int customAlpha() { return ((100 - ThemePrefs.getTransparency()) * 255 + 50) / 100; }

    /** Nome tradotto di una trasparenza; per gli altri sfondi torna fallback. */
    static String displayName(Context ctx, String name, String fallback) {
        if (name == null) return fallback;
        switch (name) {
            case "Transparency_Lower": return ctx.getString(R.string.transp_lower);
            case "Transparency_Medium": return ctx.getString(R.string.transp_medium);
            case "Transparency_Higher": return ctx.getString(R.string.transp_higher);
            case "Transparency_Crazy_Full": return ctx.getString(R.string.transp_full);
            case TRANSPARENCY_CUSTOM: return ctx.getString(R.string.transp_custom) + " " + ThemePrefs.getTransparency() + "%";
            default: return fallback;
        }
    }

    private static class Swatch {
        final String name;   // cartella negli asset ("" = predefinito)
        final int color;
        Swatch(String name, int color) { this.name = name; this.color = color; }
    }

    private static int parseColor(Context ctx, String path, String resName, int fallback) {
        try (InputStream in = ctx.getAssets().open(path)) {
            String s = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("name=\"" + resName + "\">\\s*(#[0-9a-fA-F]{6,8})\\s*<").matcher(s);
            if (m.find()) return Color.parseColor(m.group(1)) | 0xFF000000;
        } catch (Exception ignored) {}
        return fallback;
    }

    private static List<Swatch> load(Context ctx, String group, String file, String resName) {
        List<Swatch> out = new ArrayList<>();
        try {
            String[] names = ctx.getAssets().list(BASE + group);
            if (names == null) return out;
            Arrays.sort(names);
            for (String n : names) {
                if (n.equals("title.txt")) continue;
                int c = parseColor(ctx, BASE + group + "/" + n + "/res/values/" + file, resName, 0xFF808080);
                out.add(new Swatch(n, c));
            }
        } catch (Exception ignored) {}
        if ("background".equals(group)) {
            // trasparenze in fondo, dalla piu' scura alla totale, poi quella libera
            for (String t : TRANSPARENCIES) {
                Swatch found = TRANSPARENCY_CUSTOM.equals(t) ? new Swatch(t, 0xFF000000) : null;
                for (Swatch sw : out) if (sw.name.equals(t)) found = sw;
                if (found != null) { out.remove(found); out.add(found); }
            }
        }
        return out;
    }

    private static GradientDrawable circle(int fill, boolean selected, boolean stock, int accent) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        g.setStroke(selected ? 7 : 2, selected ? Color.WHITE : (stock ? accent : 0x55FFFFFF));
        return g;
    }

    private static void section(Context ctx, LinearLayout box, int titleRes, List<Swatch> items,
                                String[] selection, int idx, int pad, boolean plain) {
        final float d = ctx.getResources().getDisplayMetrics().density;
        final String key = PKG + "_" + (idx == 0 ? "accent" : "background");
        // elenco completo: Predefinito, tutti i preset (pallino + nome), Personalizzato
        final List<Swatch> all = new ArrayList<>();
        if (!plain) all.add(new Swatch(OptionGroupsDialog.CUSTOM, ThemePrefs.getCustomColor(key)));
        all.addAll(items);
        if (!plain) all.add(new Swatch("", idx == 0 ? ThemePrefs.DEFAULT_ACCENT : 0xFF1B2029)); // Predefinito, in fondo

        final List<TextView> labels = new ArrayList<>();
        final List<View> dots = new ArrayList<>();
        final List<View> radios = new ArrayList<>();
        Runnable refresh = () -> {
            int acc = ThemePrefs.accentColor();
            for (int i = 0; i < all.size(); i++) {
                Swatch s = all.get(i);
                boolean sel = s.name.equals(selection[idx]);
                labels.get(i).setTextColor(sel ? acc : ctx.getColor(R.color.text));
                int fill = s.name.equals(OptionGroupsDialog.CUSTOM) ? ThemePrefs.getCustomColor(key) : s.color;
                dots.get(i).setBackground(circle(fill, sel, s.name.isEmpty(), acc));
                ((android.widget.RadioButton) radios.get(i)).setChecked(sel);
            }
        };
        for (int i = 0; i < all.size(); i++) {
            final Swatch s = all.get(i);
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
            row.setClickable(true);

            View dot = new View(ctx);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams((int) (26 * d), (int) (26 * d));
            dlp.setMarginEnd((int) (14 * d));
            row.addView(dot, dlp);

            TextView label = new TextView(ctx);
            label.setTextSize(16);
            String text;
            if (s.name.isEmpty()) text = ctx.getString(R.string.options_default);
            else if (s.name.equals(OptionGroupsDialog.CUSTOM)) {
                text = ctx.getString(R.string.opt_custom) + String.format(" #%06X", ThemePrefs.getCustomColor(key) & 0xFFFFFF);
            } else text = displayName(ctx, s.name, s.name.replace('_', ' '));
            label.setText(text);
            row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            android.widget.RadioButton rb = new android.widget.RadioButton(ctx);
            rb.setClickable(false);
            rb.setFocusable(false);
            rb.setButtonTintList(android.content.res.ColorStateList.valueOf(ThemePrefs.accentColor()));
            row.addView(rb);

            labels.add(label);
            dots.add(dot);
            radios.add(rb);
            row.setOnClickListener(x -> {
                if (s.name.equals(OptionGroupsDialog.CUSTOM)) {
                    ColorPickDialog.show(ctx, ThemePrefs.getCustomColor(key), R.string.opt_custom, color -> {
                        ThemePrefs.setCustomColor(key, color);
                        selection[idx] = OptionGroupsDialog.CUSTOM;
                        label.setText(ctx.getString(R.string.opt_custom) + String.format(" #%06X", color & 0xFFFFFF));
                        refresh.run();
                    });
                    return;
                }
                if (s.name.equals(TRANSPARENCY_CUSTOM)) {
                    transparencyDialog(ctx, () -> {
                        selection[idx] = TRANSPARENCY_CUSTOM;
                        label.setText(displayName(ctx, s.name, s.name));
                        refresh.run();
                    });
                    return;
                }
                selection[idx] = s.name;
                refresh.run();
            });
            box.addView(row);
        }
        refresh.run();
    }

    /** Cursore della trasparenza libera: da 60% (sotto lo sfondo sembra nero) a 100%. */
    private static void transparencyDialog(Context ctx, Runnable chosen) {
        int pad = (int) (16 * ctx.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, 0, pad, 0);
        final int[] value = {ThemePrefs.getTransparency()};
        slider(ctx, box, R.string.transp_amount, 60, 100, 1, value, false, 75);
        Dialogs.show(ctx, new MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.transp_custom)
                .setView(box)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dlg, w) -> {
                    ThemePrefs.setTransparency(value[0]);
                    chosen.run();
                }));
    }

    /** Nome della cartella del preset corrispondente a un nome qualsiasi (maiuscole e spazi ignorati), o null. */
    static String matchPreset(Context ctx, String group, String name) {
        if (name == null) return null;
        String want = name.trim().replace(' ', '_');
        try {
            String[] names = ctx.getAssets().list(BASE + group);
            if (names == null) return null;
            for (String n : names) if (!n.equals("title.txt") && n.equalsIgnoreCase(want)) return n;
        } catch (Exception ignored) {}
        return null;
    }

    /** Riporta le scelte salvate (come se si fosse premuto OK nella finestra): accento dell'app, tema acceso, proprieta' di sistema. */
    static void commitFromPrefs(Context ctx) {
        String a = ThemePrefs.getOption(PKG, "accent"), b = ThemePrefs.getOption(PKG, "background");
        Integer ea = effAccent(ctx);
        int c = a.isEmpty() ? ThemePrefs.DEFAULT_ACCENT : (ea != null ? ea : ThemePrefs.accentColor());
        ThemePrefs.setAccentColor(c);
        ThemePrefs.setDarkShadowEnabled(PKG, !(a.isEmpty() && b.isEmpty() && ThemePrefs.getOption(PKG, "progress").isEmpty()));
        republish(ctx);
    }

    /** Accento effettivo: quello scelto con la saturazione impostata (null = predefinito). */
    static Integer effAccent(Context ctx) {
        Integer a = currentAccent(ctx);
        if (a == null) return null;
        int sat = ThemePrefs.getAccSat();
        if (sat == 100) return a;
        return 0xFF000000 | CustomPalette.tweakColor(a & 0xFFFFFF, sat, 0);
    }

    /** Sfondo effettivo: quello scelto con saturazione e luminosita' (null = predefinito). */
    static Integer effBg(Context ctx) {
        Integer b = currentBg(ctx);
        if (b == null) return null;
        int sat = ThemePrefs.getBgSat(), light = ThemePrefs.getBgLight();
        if (sat == 100 && light == 0) return b;
        return 0xFF000000 | CustomPalette.tweakColor(b & 0xFFFFFF, sat, light);
    }

    /** Accento scelto (null = predefinito). */
    static Integer currentAccent(Context ctx) {
        String a = ThemePrefs.getOption(PKG, "accent");
        if (a.isEmpty()) return null;
        if (OptionGroupsDialog.CUSTOM.equals(a)) return ThemePrefs.getCustomColor(PKG + "_accent");
        for (Swatch sw : load(ctx, "accent", "type1a.xml", "accent_material_dark")) if (sw.name.equals(a)) return sw.color;
        return null;
    }

    /** Sfondo di sistema scelto (null = predefinito). */
    static Integer currentBg(Context ctx) {
        String b = ThemePrefs.getOption(PKG, "background");
        if (b.isEmpty()) return null;
        if (OptionGroupsDialog.CUSTOM.equals(b)) return ThemePrefs.getCustomColor(PKG + "_background");
        for (Swatch sw : load(ctx, "background", "type1b.xml", "background_dark")) if (sw.name.equals(b)) return sw.color;
        return null;
    }

    /** Sfondi con trasparenza: pubblicati come colore diventerebbero neri pieni in Oxydian, e lo sfondo DST di Oxydian li coprirebbe. */
    static boolean isTransparentBg(String name) { return name != null && name.startsWith("Transparency_"); }

    /** Opacita' del nero di Oxydian per ogni livello: come Impostazioni (che impila piu' strati) ma su uno strato solo. */
    static Integer oxydianAlpha(String name) {
        if (!isTransparentBg(name)) return null;
        switch (name) {
            case "Transparency_Lower": return 0xD0;
            case "Transparency_Medium": return 0x8C;
            case "Transparency_Higher": return 0x46;
            case TRANSPARENCY_CUSTOM: {
                // stessi punti dei livelli fissi (#20 -> 46, #40 -> 8C, #60 -> D2), poi fino al nero pieno
                int a = customAlpha();
                return a <= 0x60 ? a * 35 / 16 : 0xD2 + (a - 0x60) * (0xFF - 0xD2) / (0xFF - 0x60);
            }
            default: return 0x00;
        }
    }

    /**
     * Opacita' dello sfondo "Trasparente" su Android puro (Impostazioni con la finestra trasparente): gli stessi valori che il
     * Theme usa per il proprio sfondo (background_dark di Transparency_Lower/Medium/Higher: #60/#40/#20), cosi' Impostazioni
     * e il Theme hanno lo stesso aspetto. Il minimo non e' 0 per non rendere trasparente del tutto i colori di sistema.
     */
    static Integer aospAlpha(String name) {
        if (!isTransparentBg(name)) return null;
        switch (name) {
            case "Transparency_Lower": return 0x60;
            case "Transparency_Medium": return 0x40;
            case "Transparency_Higher": return 0x20;
            case TRANSPARENCY_CUSTOM: return Math.max(0x10, customAlpha());
            default: return 0x10;
        }
    }

    static void republish(Context ctx) {
        String a = ThemePrefs.getOption(PKG, "accent"), b = ThemePrefs.getOption(PKG, "background");
        Integer accent = null, bgc = null;
        for (Swatch sw : load(ctx, "accent", "type1a.xml", "accent_material_dark")) if (!a.isEmpty() && sw.name.equals(a)) accent = sw.color;
        for (Swatch sw : load(ctx, "background", "type1b.xml", "background_dark")) if (!b.isEmpty() && sw.name.equals(b)) bgc = sw.color;
        if (OptionGroupsDialog.CUSTOM.equals(a)) accent = ThemePrefs.getCustomColor(PKG + "_accent");
        if (OptionGroupsDialog.CUSTOM.equals(b)) bgc = ThemePrefs.getCustomColor(PKG + "_background");
        Integer ea = effAccent(ctx), eb = effBg(ctx);
        Integer pubBg = eb != null ? eb : bgc;
        if (isTransparentBg(b)) {
            pubBg = null;
            new Thread(it.tugaia56.oxydiantheme.utils.OxydianLink::disableDstBackground).start();
        }
        it.tugaia56.oxydiantheme.utils.ThemeProps.publish(ea != null ? ea : accent, pubBg, oxydianAlpha(b));
    }

    private static TextView note(Context ctx, int textRes) {
        TextView t = new TextView(ctx);
        t.setText(textRes);
        t.setTextColor(ctx.getColor(R.color.text_dim));
        t.setTextSize(12);
        t.setPadding(0, (int) (10 * ctx.getResources().getDisplayMetrics().density), 0, 0);
        return t;
    }

    /** Cursore con titolo e valore: min..max a passi di step; il valore scelto torna in value[0]. */
    private static void slider(Context ctx, LinearLayout box, int titleRes, int min, int max, int step,
                               int[] value, boolean signed, int def) {
        float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout head = new LinearLayout(ctx);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        head.setPadding(0, (int) (14 * d), 0, 0);
        TextView label = new TextView(ctx);
        label.setTextColor(ctx.getColor(R.color.text));
        label.setTextSize(15);
        head.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView reset = new TextView(ctx);
        reset.setText(R.string.tweak_reset);
        reset.setTextColor(ThemePrefs.accentColor());
        reset.setTextSize(14);
        reset.setPadding((int) (12 * d), (int) (6 * d), (int) (4 * d), (int) (6 * d));
        head.addView(reset);
        box.addView(head);
        android.widget.SeekBar bar = new android.widget.SeekBar(ctx);
        bar.setMax((max - min) / step);
        bar.setProgress((value[0] - min) / step);
        int acc = ThemePrefs.accentColor();
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(acc));
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(acc));
        Runnable show = () -> label.setText(ctx.getString(titleRes) + ": "
                + (signed && value[0] > 0 ? "+" : "") + value[0] + (signed ? "" : "%"));
        show.run();
        bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar s, int p, boolean user) {
                value[0] = min + p * step;
                show.run();
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar s) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar s) {}
        });
        reset.setOnClickListener(v -> bar.setProgress((def - min) / step));
        box.addView(bar);
    }

    /** @param which 0 = solo accento, 1 = solo sfondo */
    static void show(Context ctx, int which, Listener listener) {
        show(ctx, which, listener, null, null);
    }

    /** Come sopra, ma con solo i colori di una categoria (only = cartelle ammesse, title = titolo della finestra). */
    static void show(Context ctx, int which, Listener listener, java.util.Set<String> only, String title) {
        float d = ctx.getResources().getDisplayMetrics().density;
        int pad = (int) (16 * d);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);

        List<Swatch> acc = load(ctx, "accent", "type1a.xml", "accent_material_dark");
        List<Swatch> bg = load(ctx, "background", "type1b.xml", "background_dark");
        final String[] sel = {ThemePrefs.getOption(PKG, "accent"), ThemePrefs.getOption(PKG, "background")};

        if (which == 0) {
            List<Swatch> shown = acc;
            if (only != null) {
                shown = new ArrayList<>();
                for (Swatch sw : acc) if (only.contains(sw.name)) shown.add(sw);
            }
            section(ctx, box, R.string.sys_accent, shown, sel, 0, pad, only != null);
        } else {
            List<Swatch> shown = bg;
            if (only != null) {
                shown = new ArrayList<>();
                for (Swatch sw : bg) if (only.contains(sw.name)) shown.add(sw);
            }
            section(ctx, box, R.string.sys_background, shown, sel, 1, pad, only != null);
        }

        // ritocchi (valgono con un colore scelto, non con Predefinito)
        final int[] accSat = {ThemePrefs.getAccSat()};
        final int[] bgSat = {ThemePrefs.getBgSat()};
        final int[] bgLight = {ThemePrefs.getBgLight()};
        if (which == 0) {
            slider(ctx, box, R.string.tweak_sat_accent, 0, 200, 5, accSat, false, 100);
        } else {
            slider(ctx, box, R.string.tweak_sat_bg, 0, 200, 5, bgSat, false, 100);
            slider(ctx, box, R.string.tweak_light_bg, -10, 10, 1, bgLight, true, 0);
        }
        box.addView(note(ctx, which == 0 ? R.string.tweak_note_accent : R.string.tweak_note));
        box.addView(note(ctx, R.string.rebuild_notice));

        ScrollView sv = new ScrollView(ctx);
        sv.addView(box);
        Dialogs.show(ctx, new MaterialAlertDialogBuilder(ctx)
                .setTitle(title != null ? title : ctx.getString(which == 0 ? R.string.card_accent : R.string.card_background))
                .setView(sv)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dlg, w) -> {
                    ThemePrefs.setOption(PKG, "accent", sel[0]);
                    ThemePrefs.setOption(PKG, "background", sel[1]);
                    if (which == 0) {
                        ThemePrefs.setAccSat(accSat[0]);
                    } else {
                        ThemePrefs.setBgSat(bgSat[0]);
                        ThemePrefs.setBgLight(bgLight[0]);
                    }
                    int c = ThemePrefs.accentColor();
                    for (Swatch s : acc) if (s.name.equals(sel[0])) c = s.color;
                    if (OptionGroupsDialog.CUSTOM.equals(sel[0])) c = ThemePrefs.getCustomColor(PKG + "_accent");
                    if (sel[0].isEmpty()) c = ThemePrefs.DEFAULT_ACCENT;
                    Integer tweakedAccent = effAccent(ctx);
                    if (tweakedAccent != null && !sel[0].isEmpty()) c = tweakedAccent;
                    ThemePrefs.setAccentColor(c);
                    ThemePrefs.setDarkShadowEnabled(PKG, !(sel[0].isEmpty() && sel[1].isEmpty() && ThemePrefs.getOption(PKG, "progress").isEmpty()));
                    Integer bgColor = null;
                    for (Swatch sw : bg) if (!sel[1].isEmpty() && sw.name.equals(sel[1])) bgColor = sw.color;
                    if (OptionGroupsDialog.CUSTOM.equals(sel[1])) bgColor = ThemePrefs.getCustomColor(PKG + "_background");
                    Integer tweakedBg = effBg(ctx);
                    if (tweakedBg != null && !sel[1].isEmpty()) bgColor = tweakedBg;
                    if (isTransparentBg(sel[1])) {
                        bgColor = null;
                        new Thread(it.tugaia56.oxydiantheme.utils.OxydianLink::disableDstBackground).start();
                    }
                    it.tugaia56.oxydiantheme.utils.ThemeProps.publish(sel[0].isEmpty() ? null : c, bgColor, oxydianAlpha(sel[1]));
                    listener.onSaved(c);
                }));
    }
}
