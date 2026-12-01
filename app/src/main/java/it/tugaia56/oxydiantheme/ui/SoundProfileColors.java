package it.tugaia56.oxydiantheme.ui;

import com.topjohnwu.superuser.Shell;

import it.tugaia56.oxydiantheme.utils.ThemePrefs;

/**
 * Sound Profile: colori calcolati o scelti liberamente per card (e menu laterale, che usa lo stesso colore) e intestazione.
 * Vanno in values-v34, come quelli di base: in values/ perderebbero contro i colori dinamici dell'app. Le scelte "fisse"
 * sono invece cartelle OPT.
 */
public final class SoundProfileColors {

    public static final String PKG = "Orion.Soft";
    private static final String CARDS = "cards";
    private static final String HEADER = "header";
    private static final String TINT = "2 - Tocco di accento";

    private SoundProfileColors() {}

    /** Chiamata dal compilatore dopo le opzioni: source e' la cartella con le risorse dell'overlay. */
    public static void write(String source) {
        String cards = ThemePrefs.getOption(PKG, CARDS), header = ThemePrefs.getOption(PKG, HEADER);
        if (OptionGroupsDialog.CUSTOM.equals(cards)) {
            file(source, "oxy_cards", "m3_sys_color_dynamic_dark_surface_container_low", ThemePrefs.getCustomColor(PKG + "_" + CARDS));
        } else if (TINT.equals(cards)) {
            file(source, "oxy_cards", "m3_sys_color_dynamic_dark_surface_container_low", tint());
        }
        if (OptionGroupsDialog.CUSTOM.equals(header)) {
            file(source, "oxy_header", "m3_sys_color_dynamic_dark_surface_variant", ThemePrefs.getCustomColor(PKG + "_" + HEADER));
        }
    }

    /** Vero se la scelta dipende da accento e sfondo (entra nella firma: cambiando colori va rifatto). */
    static boolean followsColours() {
        return TINT.equals(ThemePrefs.getOption(PKG, CARDS));
    }

    private static void file(String source, String file, String name, int color) {
        String xml = "<resources><color name=\"" + name + "\">" + String.format("#%08X", 0xFF000000 | color) + "</color></resources>";
        Shell.cmd("mkdir -p \"" + source + "/res/values-v34\"",
                "printf '%s' '" + xml + "' > \"" + source + "/res/values-v34/" + file + ".xml\"").exec();
    }

    /** Colore pieno fatto dallo sfondo con il 30% di accento (trasparente farebbe vedere sotto il menu laterale). */
    private static int tint() {
        int bg = 0x1B2029;
        for (String line : Shell.cmd("cmd overlay lookup android android:color/background_dark").exec().getOut()) {
            int i = line.lastIndexOf('#');
            if (i >= 0) {
                try {
                    bg = (int) Long.parseLong(line.substring(i + 1).trim(), 16);
                } catch (NumberFormatException ignored) {}
            }
        }
        int accent = ThemePrefs.accentColor(), mix = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            mix |= Math.round(((bg >> shift) & 255) * 0.7f + ((accent >> shift) & 255) * 0.3f) << shift;
        }
        return mix;
    }
}
