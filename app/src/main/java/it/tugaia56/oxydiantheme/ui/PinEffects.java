package it.tugaia56.oxydiantheme.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.topjohnwu.superuser.Shell;

import it.tugaia56.oxydiantheme.R;
import it.tugaia56.oxydiantheme.utils.SystemVariant;
import it.tugaia56.oxydiantheme.utils.ThemePrefs;

/**
 * Animazione dei tasti del PIN al tocco. Un overlay non puo' farli: la scelta sta qui, accanto
 * ai colori del tastierino, e la applica il modulo Oxydian (legge la proprieta' di sistema). Solo OxygenOS.
 */
final class PinEffects {

    private PinEffects() {}

    private static final String BOUNCE = "pin_fx_bounce";

    /** Animazione: "" nessuna, "1" si ingrandisce, "2" si stringe (il valore della proprieta' letta dal modulo). */
    private static String animation() {
        return ThemePrefs.getOption("pinfx", "anim");
    }

    /** Si possono usare: OxygenOS e modulo installato. */
    static boolean available(Context ctx) {
        if (!SystemVariant.isOos()) return false;
        try {
            ctx.getPackageManager().getPackageInfo("it.tugaia56.oxydian", 0);
            return true;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Aggiunge le scelte in fondo; il Runnable restituito salva la scelta (al tasto OK). */
    static Runnable addTo(Context ctx, LinearLayout box, int pad) {
        TextView title = new TextView(ctx);
        title.setText(R.string.pin_fx_title);
        title.setTextColor(ThemePrefs.accentColor());
        title.setTextSize(15);
        title.setPadding(0, pad, 0, pad / 4);
        box.addView(title);
        final String[] anim = {animation()};
        android.widget.RadioGroup group = new android.widget.RadioGroup(ctx);
        String[] values = {"", "1", "2"};
        int[] labels = {R.string.pin_fx_none, R.string.pin_fx_grow, R.string.pin_fx_shrink};
        Runnable colours = () -> {
            for (int i = 0; i < group.getChildCount(); i++) {
                android.widget.RadioButton o = (android.widget.RadioButton) group.getChildAt(i);
                o.setTextColor(o.isChecked() ? ThemePrefs.accentColor() : ctx.getColor(R.color.text));
            }
        };
        for (int i = 0; i < values.length; i++) {
            android.widget.RadioButton rb = new android.widget.RadioButton(ctx);
            rb.setText(labels[i]);
            rb.setId(android.view.View.generateViewId());
            rb.setButtonTintList(ColorStateList.valueOf(ThemePrefs.accentColor()));
            final String value = values[i];
            rb.setOnClickListener(v -> {
                anim[0] = value;
                colours.run();
            });
            group.addView(rb);
            if (value.equals(anim[0])) rb.setChecked(true);
        }
        colours.run();
        box.addView(group);
        return () -> {
            ThemePrefs.setOption("pinfx", "anim", anim[0]);
            republish();
        };
    }

    /** All'avvio dell'app e dopo ogni cambio. */
    static void republish() {
        // la prima versione aveva solo un interruttore: acceso vale "si ingrandisce"
        if (ThemePrefs.getFlag(BOUNCE)) {
            ThemePrefs.setFlag(BOUNCE, false);
            ThemePrefs.setOption("pinfx", "anim", "1");
        }
        // ColorOS 17: spessore del bordo dei tasti che disegna il modulo (vuoto = nessun bordo scelto)
        String bd = ThemePrefs.getOption("com.android.systemui", "pinkeyborder");
        String stroke = bd.isEmpty() ? "" : bd.endsWith("spesso") ? "3" : "1.5";
        Shell.cmd("resetprop persist.oxytheme.pin_bounce \"" + animation() + "\"",
                "resetprop persist.oxytheme.pin_key_stroke \"" + stroke + "\"",
                "resetprop persist.oxytheme.pin_glass \"\"").submit();   // tolta: si azzera
    }
}
