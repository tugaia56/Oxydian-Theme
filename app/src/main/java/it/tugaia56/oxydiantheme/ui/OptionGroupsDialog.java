package it.tugaia56.oxydiantheme.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import it.tugaia56.oxydiantheme.R;
import it.tugaia56.oxydiantheme.utils.ThemePrefs;

/** Finestra a scelta singola per uno o piu' gruppi di opzioni (cartelle OPT/&lt;gruppo&gt; negli asset). */
final class OptionGroupsDialog {
    interface Listener { void onSaved(); }

    private OptionGroupsDialog() {}

    static String pretty(String n) {
        if (n == null || n.isEmpty()) return "";
        if ("Oxyt".equals(n)) return "Oxydian Theme";   // scelta "sfondo del Theme" (menu di spegnimento): nome intero
        n = n.replaceFirst("^[0-9]+_", "");   // prefisso numerico solo per l'ordine delle scelte
        if (n.matches("[0-9]+")) return n + " dp";   // scelte che sono una misura (tondezza degli angoli)
        StringBuilder sb = new StringBuilder();
        for (String p : n.split("_")) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(p.substring(0, 1).toUpperCase(Locale.ROOT)).append(p.substring(1));
        }
        return sb.toString();
    }

    /** Scelte di un gruppo (nomi delle cartelle), nell'ordine alfabetico. */
    static List<String> choices(Context ctx, String pkg, String group) {
        List<String> out = new ArrayList<>();
        try {
            String[] items = ctx.getAssets().list("CompileOnDemand/" + pkg + "/OPT/" + group);
            if (items != null) {
                Arrays.sort(items);
                for (String i : items) if (!i.equals("title.txt")) out.add(i);
            }
        } catch (Exception ignored) {}
        return out;
    }

    static String title(Context ctx, String pkg, String group) {
        try (InputStream in = ctx.getAssets().open("CompileOnDemand/" + pkg + "/OPT/" + group + "/title.txt")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
        } catch (Exception e) {
            return group;
        }
    }

    /** Testo riassuntivo delle scelte attuali (per la scheda). */
    static final String CUSTOM = "@custom";

    /** Gruppi che accettano anche un colore a scelta libera. */
    static boolean allowsCustom(String pkg, String group) {
        return "com.android.systemui".equals(pkg) && ("pinbg".equals(group) || "pinnum".equals(group) || "pindots".equals(group)
                || "pmbg".equals(group) || "pmborder".equals(group) || "pmbtnborder".equals(group) || "pinkeybg".equals(group) || "pinkeyaction".equals(group) || "pinkeyborder".equals(group));
    }

    /**
     * Una tantum: prima "sfondo tasti" colorava anche i pallini e "numeri e pallini" li colorava con i numeri;
     * ora i pallini hanno la loro scelta, che parte da quella che aveva effetto prima.
     */
    static void migratePinSplit() {
        String pkg = "com.android.systemui";
        if (ThemePrefs.isPinSplitDone()) return;
        ThemePrefs.setPinSplitDone();
        if (ThemePrefs.getOption(pkg, "pindots").isEmpty()) {
            if (CUSTOM.equals(ThemePrefs.getOption(pkg, "pinbg"))) {
                ThemePrefs.setCustomColor(pkg + "_pindots", ThemePrefs.getCustomColor(pkg + "_pinbg"));
                ThemePrefs.setOption(pkg, "pindots", CUSTOM);
            } else if (!ThemePrefs.getOption(pkg, "pinnum").isEmpty()) {
                ThemePrefs.setOption(pkg, "pindots", ThemePrefs.getOption(pkg, "pinnum"));
            }
        }
    }

    static String summary(Context ctx, String pkg, String... groups) {
        StringBuilder sb = new StringBuilder();
        for (String g : groups) {
            String c = ThemePrefs.getOption(pkg, g);
            if (CUSTOM.equals(c) && allowsCustom(pkg, g)) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(ctx.getString(R.string.opt_custom)).append(' ')
                        .append(String.format("#%06X", ThemePrefs.getCustomColor(pkg + "_" + g) & 0xFFFFFF));
                continue;
            }
            if (c.isEmpty() || !choices(ctx, pkg, g).contains(c)) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(pretty(c));
        }
        return sb.length() == 0 ? ctx.getString(R.string.options_default) : sb.toString();
    }

    /** Pulsante di scelta con l'anteprima di uno stile disegnata sul bordo destro. */
    private static final class PreviewRadio extends RadioButton {
        private final android.graphics.drawable.Drawable mPreview;

        PreviewRadio(Context ctx, android.graphics.drawable.Drawable preview) {
            super(ctx);
            mPreview = preview;
            setPadding(getPaddingLeft(), getPaddingTop(), preview.getIntrinsicWidth() + (int) (8 * ctx.getResources().getDisplayMetrics().density), getPaddingBottom());
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            int w = mPreview.getIntrinsicWidth(), h = mPreview.getIntrinsicHeight();
            int right = getWidth();
            int top = (getHeight() - h) / 2;
            mPreview.setBounds(right - w, top, right, top + h);
            mPreview.draw(canvas);
        }
    }

    static void show(Context ctx, String pkg, String[] groups, int titleRes, Listener listener) {
        float d = ctx.getResources().getDisplayMetrics().density;
        int pad = (int) (20 * d);
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        if (java.util.Arrays.asList(groups).contains("switch")) {
            // spiegazione degli interruttori (prima stava nella scheda)
            TextView help = new TextView(ctx);
            help.setText(ctx.getString(R.string.card_switch_sub)
                    + (it.tugaia56.oxydiantheme.utils.SystemVariant.isPure() ? "\n" + ctx.getString(R.string.card_switch_pure_note) : ""));
            help.setTextColor(ctx.getColor(R.color.text_dim));
            help.setPadding(0, 0, 0, pad / 2);
            box.addView(help);
        }
        if (java.util.Arrays.asList(groups).contains("progress")) {
            // anteprima: i tre cerchi di sistema (piccolo, medio, grande) col disegno in uso adesso
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(0, pad / 2, 0, pad / 2);
            int[] styles = {android.R.attr.progressBarStyleSmall, android.R.attr.progressBarStyle, android.R.attr.progressBarStyleLarge};
            for (int st : styles) {
                android.widget.ProgressBar pb = new android.widget.ProgressBar(ctx, null, st);
                pb.setIndeterminate(true);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.setMarginEnd(pad);
                row.addView(pb, lp);
            }
            box.addView(row);
        }
        final java.util.Map<String, String> initial = new java.util.HashMap<>();
        final java.util.Map<String, Integer> initialColor = new java.util.HashMap<>();
        for (String g : groups) {
            initial.put(g, ThemePrefs.getOption(pkg, g));
            initialColor.put(g, ThemePrefs.getCustomColor(pkg + "_" + g));
        }
        for (String g : groups) {
            List<String> ch = choices(ctx, pkg, g);
            if (ch.isEmpty()) continue;
            if (groups.length > 1) {
                TextView t = new TextView(ctx);
                t.setText(title(ctx, pkg, g));
                t.setTextColor(ThemePrefs.accentColor());
                t.setTextSize(g.startsWith("pm") ? 17 : 15);
                t.setPadding(0, pad / 2, 0, pad / 4);
                box.addView(t);
            }
            RadioGroup rg = new RadioGroup(ctx);
            String cur = ThemePrefs.getOption(pkg, g);
            List<String> all = new ArrayList<>();
            all.add("");
            all.addAll(ch);
            if (allowsCustom(pkg, g)) all.add(CUSTOM);
            for (String c : all) {
                final boolean cardStyle = "notifstyle".equals(g) || "toaststyle".equals(g) || "dialogstyle".equals(g);
                final boolean withPreview = ("switch".equals(g) || cardStyle) && !CUSTOM.equals(c);
                RadioButton rb = withPreview ? new PreviewRadio(ctx, cardStyle ? new CardStylePreviewDrawable(ctx, g, c) : new SwitchPreviewDrawable(ctx, c)) : new RadioButton(ctx);
                rb.setText(c.isEmpty() ? ctx.getString(R.string.options_default)
                        : CUSTOM.equals(c) ? ctx.getString(R.string.opt_custom) : pretty(c));
                rb.setId(View.generateViewId());
                if (g.startsWith("pm")) rb.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18);   // menu di spegnimento: testo un po' piu' grande
                rb.setChecked(c.equals(cur));
                rb.setButtonTintList(ColorStateList.valueOf(ThemePrefs.accentColor()));
                if (withPreview) {
                    // anteprima dello stile (spento / acceso) a destra, senza doverlo applicare
                    rb.setLayoutParams(new RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    rb.setPadding(rb.getPaddingLeft(), pad / 3, rb.getPaddingRight(), pad / 3);   // piu' spazio tra le righe
                    if (cardStyle) rb.setMinHeight((int) (58 * d));   // anteprime delle card: un po' di aria tra una e l'altra
                }
                rb.setOnClickListener(v -> {
                    if (CUSTOM.equals(c)) {
                        ColorPickDialog.show(ctx, ThemePrefs.getCustomColor(pkg + "_" + g), R.string.opt_custom,
                                color -> ThemePrefs.setCustomColor(pkg + "_" + g, color));
                    }
                    ThemePrefs.setOption(pkg, g, c);
                    for (int i = 0; i < rg.getChildCount(); i++) {
                        RadioButton o = (RadioButton) rg.getChildAt(i);
                        o.setTextColor(o.isChecked() ? ThemePrefs.accentColor() : ctx.getColor(R.color.text));
                    }
                });
                rg.addView(rb);
            }
            for (int i = 0; i < rg.getChildCount(); i++) {
                RadioButton o = (RadioButton) rg.getChildAt(i);
                o.setTextColor(o.isChecked() ? ThemePrefs.accentColor() : ctx.getColor(R.color.text));
            }
            box.addView(rg);
        }
        // Tastierino PIN: in fondo gli effetti dei tasti (li applica il modulo Oxydian)
        final Runnable effects = java.util.Arrays.asList(groups).toString().contains("pin") && PinEffects.available(ctx)
                ? PinEffects.addTo(ctx, box, pad) : null;
        ScrollView sv = new ScrollView(ctx);
        sv.addView(box);
        Dialogs.show(ctx, new MaterialAlertDialogBuilder(ctx)
                .setTitle(titleRes)
                .setView(sv)
                .setNegativeButton(android.R.string.cancel, (dlg, w) -> {
                    for (String g : groups) {
                        ThemePrefs.setOption(pkg, g, initial.get(g));
                        ThemePrefs.setCustomColor(pkg + "_" + g, initialColor.get(g));
                    }
                })
                .setPositiveButton(android.R.string.ok, (dlg, w) -> {
                    if (effects != null) effects.run();
                    listener.onSaved();
                }));
    }
}
