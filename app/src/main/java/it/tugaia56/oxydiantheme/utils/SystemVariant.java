package it.tugaia56.oxydiantheme.utils;

import android.content.Context;

import com.topjohnwu.superuser.Shell;

import it.tugaia56.oxydiantheme.R;

/**
 * Versione del sistema per cui compilare l'overlay di SystemUI (le risorse cambiano da una versione
 * all'altra, e su Android puro mancano quelle OnePlus). Scelta manuale oppure automatica.
 */
public final class SystemVariant {
    /** Valori salvati: "" = automatico, oppure uno di questi. */
    public static final String OOS16 = "oos16", OOS15 = "oos15", A16 = "a16", A15 = "a15";
    /** Android 17 (stesse risorse di SystemUI di Android 16) e ColorOS 17 (OnePlus su Android 17: per ora stesse risorse di OxygenOS 16). */
    public static final String A17 = "a17", OOS17 = "oos17";

    private static String sAuto;
    /** RisingOS (proprieta' ro.rising.build.version): per le traduzioni delle sue Impostazioni. */
    private static volatile boolean sRising = false, sRisingChecked = false;

    private SystemVariant() {}

    /** Nome da mostrare per un valore salvato. */
    public static String label(Context ctx, String value) {
        if (value == null || value.isEmpty()) return ctx.getString(R.string.variant_auto);
        switch (value) {
            case OOS17: return "ColorOS 17";
            case OOS16: return "OxygenOS 16";
            case OOS15: return "OxygenOS 15";
            case A17: return "Android 17";
            case A16: return "Android 16";
            case A15: return "Android 15";
            default: return value;
        }
    }

    /** Variante riconosciuta dal telefono (chiamare fuori dal thread principale). */
    public static synchronized String detect() {
        if (!sRisingChecked) {
            try {
                sRising = !String.join("", Shell.cmd("getprop ro.rising.build.version").exec().getOut()).trim().isEmpty();
                sRisingChecked = true;
            } catch (Throwable ignored) {}
        }
        if (sAuto != null) return sAuto;
        int sdk = android.os.Build.VERSION.SDK_INT;
        boolean oplus = false;
        try {
            String v = String.join("", Shell.cmd("getprop ro.build.version.oplusrom").exec().getOut()).trim();
            oplus = !v.isEmpty();
        } catch (Throwable ignored) {}
        // Solo la proprieta' di sistema decide: la presenza di app OnePlus installate a mano (per esempio
        // Giochi) NON vuol dire che il sistema sia OxygenOS (es. crDroid sul OnePlus 7T Pro).
        if (sdk >= 37) sAuto = oplus ? OOS17 : A17;
        else if (sdk >= 36) sAuto = oplus ? OOS16 : A16;
        else sAuto = oplus ? OOS15 : A15;
        return sAuto;
    }

    /** Il sistema e' RisingOS? (vale dopo il riconoscimento della variante). */
    public static boolean isRising() {
        return sRising;
    }

    /** Variante da usare davvero: la scelta salvata, oppure quella riconosciuta (fuori dal thread principale). */
    public static String effective() {
        String saved = ThemePrefs.getSystemVariant();
        return saved.isEmpty() ? detect() : saved;
    }

    /** Serve ancora riconoscere la variante (nessuna scelta salvata e nessun riconoscimento in memoria)? */
    public static boolean needsDetect() {
        return (ThemePrefs.getSystemVariant().isEmpty() && sAuto == null) || !sRisingChecked;
    }

    /** La variante e' gia' stata riconosciuta (o scelta a mano)? */
    public static boolean isKnown() {
        return !ThemePrefs.getSystemVariant().isEmpty() || (sAuto != null && !sAuto.isEmpty());
    }

    /** Sicuramente OxygenOS: variante nota e non Android puro. Prima del riconoscimento risponde false (non si decide niente). */
    public static boolean isOos() {
        return isKnown() && !isPure();
    }

    /** Android puro (non OxygenOS)? Non usa la shell: se la variante non e' ancora nota risponde false. */
    public static boolean isPure() {
        String saved = ThemePrefs.getSystemVariant();
        String v = saved.isEmpty() ? sAuto : saved;
        return A17.equals(v) || A16.equals(v) || A15.equals(v);
    }

    /** ColorOS 17 (OnePlus su Android 17): tastierino PIN nuovo, colorato dal modulo Oxydian con le scelte del Theme. */
    public static boolean isCos17() {
        String saved = ThemePrefs.getSystemVariant();
        return OOS17.equals(saved.isEmpty() ? sAuto : saved);
    }

    /** Suffisso della cartella negli asset: vuoto per OxygenOS 16 (la base). */
    public static String dirSuffix(String variant) {
        switch (variant) {
            case OOS15: return "_OOS15";
            case A17: return "_A16";   // Android 17 usa le stesse risorse di SystemUI di Android 16
            case A16: return "_A16";
            case A15: return "_A15";
            default: return "";
        }
    }
}
