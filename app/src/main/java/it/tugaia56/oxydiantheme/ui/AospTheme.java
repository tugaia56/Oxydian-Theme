package it.tugaia56.oxydiantheme.ui;

import android.content.Context;

import com.topjohnwu.superuser.Shell;

import org.json.JSONObject;

import it.tugaia56.oxydiantheme.utils.SystemVariant;
import it.tugaia56.oxydiantheme.utils.ThemePrefs;

/**
 * Su Android puro (15/16) il sistema calcola da solo la tavolozza dei colori (Material You) con
 * overlay che vincono sui nostri. Quindi l'accento si passa al sistema stesso come "colore di
 * partenza" (impostazione theme_customization_overlay_packages): il pannello rapido e il resto di
 * SystemUI lo seguono. Su OxygenOS non si usa.
 */
public final class AospTheme {
    private static final String KEY = "theme_customization_overlay_packages";
    private static final String SOURCE = "android.theme.customization.color_source";
    private static final String PALETTE = "android.theme.customization.system_palette";
    private static final String ACCENT = "android.theme.customization.accent_color";
    private static final String STYLE = "android.theme.customization.theme_style";

    private AospTheme() {}

    private static final int COUNT = 40;

    private static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }

    /** Testo/icona sopra l'accento: scuro se l'accento e' chiaro, chiaro se e' scuro. */
    private static int onColor(int c) {
        double lum = (0.2126 * ((c >> 16) & 255) + 0.7152 * ((c >> 8) & 255) + 0.0722 * (c & 255)) / 255.0;
        return lum > 0.5 ? mix(c, 0xFF000000, 0.85f) : mix(c, 0xFFFFFFFF, 0.9f);
    }

    /**
     * I colori scelti si scrivono sopra quelli di Material You (overlay creati al volo, con la
     * priorita' piu' alta): riquadri, cursori, pulsanti e superfici di Impostazioni/pannello.
     * accent null = li toglie.
     */
    static void applyFixedColors(Integer accent, Integer bg) {
        applyFixedColors(accent, bg, false);
    }

    /**
     * @param rolesOnly true su OxygenOS: solo i colori "di ruolo" della palette dinamica (pulsanti, selettori,
     *                  contenitori) che app come Calendar e Traduttore leggono direttamente dal sistema e che un
     *                  tema per singola app non puo' cambiare. Testo e icone sopra l'accento: bianchi.
     */
    static void applyFixedColors(Integer accent, Integer bg, boolean rolesOnly) {
        // Il sistema rifa' i suoi colori qualche secondo dopo il cambio di impostazione e si rimette davanti: si aspetta
        if (!rolesOnly && sWaitForSystem) {
            long t0 = android.os.SystemClock.uptimeMillis();
            // aspetta che il sistema abbia rifatto i suoi colori (finiscono in cima), al massimo 6 secondi
            while (android.os.SystemClock.uptimeMillis() - t0 < 6000) {
                if (!topIsOurs()) { android.os.SystemClock.sleep(1000); break; }
                android.os.SystemClock.sleep(300);
            }
            sWaitForSystem = false;
            it.tugaia56.oxydiantheme.utils.OxyLog.log("applyFixedColors: waited " + (android.os.SystemClock.uptimeMillis() - t0) + " ms for the system colours");
        }
        java.util.List<String> cmds = new java.util.ArrayList<>();
        java.util.LinkedHashMap<String, Integer> m = new java.util.LinkedHashMap<>();
        if (accent != null) {
            int a = 0xFF000000 | accent, on = onColor(a), w = 0xFFFFFFFF;
            m.put("system_primary_dark", a);
            m.put("system_on_primary_dark", rolesOnly ? w : on);
            m.put("system_primary_container_dark", a);
            m.put("system_on_primary_container_dark", w);
            // un po' piu' scuro dell'accento: nelle app che usano il contenitore secondario come sfondo della voce selezionata
            // e il colore primario per l'icona (es. KernelSU), a tinta uguale l'icona sparirebbe
            m.put("system_secondary_container_dark", mix(a, 0xFF000000, 0.35f));
            m.put("system_on_secondary_container_dark", w);
            if (!rolesOnly) {
                m.put("system_surface_tint_dark", a);
                m.put("system_control_activated_dark", a);
                m.put("system_shade_active_dark", a);
                m.put("system_on_shade_active_dark", on);
                // contorno dell'orologio nella barra di stato (crDroid, stile "Contorno"): usa questa tinta dell'accento di Android
                m.put("system_accent1_300", a);
            }
        }
        if (bg != null && rolesOnly) {
            // OxygenOS: le app a colori dinamici (Droid-ify, Drive, APKUpdater...) leggono dal sistema sfondo e superfici:
            // pagine e card sul colore di sfondo scelto, contenitori alti sul colore delle card (poco piu' chiaro)
            int b = 0xFF000000 | bg, card = mix(b, 0xFFFFFFFF, 0.075f);
            m.put("system_background_dark", b);
            m.put("system_surface_dark", b);
            m.put("system_surface_dim_dark", b);
            m.put("system_surface_container_lowest_dark", b);
            m.put("system_surface_container_low_dark", b);
            m.put("system_surface_container_dark", b);
            m.put("system_surface_container_high_dark", card);
            m.put("system_surface_container_highest_dark", card);
            // superficie "chiara" (card e pillole di Wallet): come button_material_light, non il grigio viola di Android
            m.put("system_surface_bright_dark", mix(b, 0xFFFFFFFF, 0.095f));
        } else if (bg != null) {
            int b = 0xFF000000 | bg, w = 0xFFFFFFFF;
            // Sfondo "Trasparente": su Android puro la finestra di Impostazioni e' opaca; solo se il modulo Oxydian e' installato
            // (rende trasparente quella finestra) i colori di sfondo diventano semitrasparenti, altrimenti si scurirebbe e basta
            Integer ta = SystemColorsDialog.aospAlpha(ThemePrefs.getOption(SystemColorsDialog.PKG, "background"));
            if (ta != null && !hasOxydianModule()) ta = null;
            // Solo sfondo, superficie e card di Impostazioni sono trasparenti; i contenitori (usati anche dalle finestre sfocate di
            // SystemUI) restano pieni: con colori trasparenti li' SystemUI andava in crash ("Cannot round NaN value") e LSPosed
            // entrava in modalita' sicura
            // colori "vecchi" del framework: li legge l'app del Theme stessa (e le app a colori fissi); su Android puro nessuno li imposta
            m.put("background_dark", b);
            m.put("button_material_dark", mix(b, w, 0.04f));
            m.put("system_background_dark", fade(b, ta));
            m.put("system_surface_dark", fade(b, ta));
            m.put("system_surface_dim_dark", b);
            m.put("system_surface_container_lowest_dark", mix(b, 0xFF000000, 0.4f));
            m.put("system_surface_container_low_dark", mix(b, w, 0.03f));
            m.put("system_surface_container_dark", mix(b, w, 0.06f));
            m.put("system_surface_container_high_dark", mix(b, w, 0.09f));
            m.put("system_surface_container_highest_dark", mix(b, w, 0.12f));
            // le card di Impostazioni usano questo colore: piu' coprenti dello sfondo, per tenere il testo leggibile
            // (card "Trasparenti": con lo sfondo trasparente hanno la sua stessa opacita', altrimenti una fissa)
            Integer cardAlpha = null;
            if ((SettingsCards.GLASS.equals(ThemePrefs.getSettingsCards()) || SettingsCards.GLASS_BORDER.equals(ThemePrefs.getSettingsCards())) && hasOxydianModule())
                cardAlpha = ta != null ? ta : 0xB3;
            // card "Trasparenti con bordo": riempimento nel colore di sfondo del Theme (semitrasparente), non piu' chiaro
            boolean glassBorder = SettingsCards.GLASS_BORDER.equals(ThemePrefs.getSettingsCards());
            m.put("system_surface_bright_dark", fade(glassBorder ? b : mix(b, w, 0.15f), cardAlpha));
            m.put("system_surface_variant_dark", mix(b, w, 0.12f));
            m.put("system_shade_inactive_dark", mix(b, w, 0.10f));
            // colore dei tasti del tastierino PIN di sistema (e di altre superfici di SystemUI): di serie lo sfondo un po' schiarito
            int keyBg = mix(b, w, 0.10f);
            String kb = ThemePrefs.getOption("com.android.systemui", "pinkeybg");
            if ("Sfondo_del_tema".equals(kb)) keyBg = b;
            else if ("Nero".equals(kb)) keyBg = 0xFF000000;
            else if ("Accento".equals(kb) && accent != null) keyBg = 0xFF000000 | accent;
            else if (OptionGroupsDialog.CUSTOM.equals(kb)) keyBg = 0xFF000000 | (ThemePrefs.getCustomColor("com.android.systemui_pinkeybg") & 0xFFFFFF);
            m.put("system_surface_effect_1_dark", keyBg);
        }
        // le app a colori dinamici (es. Android Auto) usano come sfondo i "neutri" scuri di sistema: senza questi restano blu/viola
        // (stessa corrispondenza dell'overlay "Sfondo" di android, che pero' sta sotto ai colori automatici del sistema)
        if (bg != null) {
            for (String n : new String[]{"system_neutral1_800", "system_neutral1_900", "system_neutral2_800", "system_neutral2_900"}) {
                m.put(n, 0xFF000000 | bg);
            }
        }
        // Stile del volume: il fondo delle barre del volume (Compose) usa questi due ruoli di superficie; con uno stile scelto
        // prendono background_leanback_dark (#3e424d), un po' piu' chiaro del solito
        String vtrack = ThemePrefs.getOption(SystemColorsDialog.PKG, "volumetrack");
        if ("Leanback".equals(vtrack)) {
            // barre del pannello laterale (ruoli "piu' alta" e "variante") e del foglio grande + pillola dei sottotitoli ("alta"): button_material_light
            m.put("system_surface_container_highest_dark", 0xFF30353F);
            m.put("system_surface_variant_dark", 0xFF30353F);
            m.put("system_surface_container_high_dark", 0xFF30353F);
            // sfondo del foglio grande del volume (verificato con una prova a colori): ruolo "effetto 0", di serie un azzurro a meta' trasparenza
            Integer tb = m.get("system_surface_dark");
            if (tb == null && bg != null) tb = 0xFF000000 | bg;
            m.put("system_surface_effect_0_dark", 0xFF000000 | ((tb != null ? tb : 0xFF1B2029) & 0xFFFFFF));
        }
        // Colore scelto per le icone della barra di stato (comando unico): la percentuale della batteria e le altre icone a un
        // solo colore leggono questi colori di SystemUI (verificato su OxygenOS 16); Wi-Fi e segnale li fa lo stile (WIFI1/SIG1)
        Integer barColor = rolesOnly ? IconColorDialog.value("all") : null;
        if (barColor != null) {
            int rgb = barColor & 0xFFFFFF;
            m.put("systemui:light_mode_icon_color_single_tone", 0xCC000000 | rgb);
            m.put("systemui:light_mode_icon_color_dual_tone_fill", 0xF0000000 | rgb);
            m.put("systemui:light_mode_icon_color_dual_tone_background", 0x4D000000 | rgb);
            // riempimento della batteria di serie quando non e' in carica (verificato su OxygenOS 16)
            m.put("systemui:light_mode_icon_color_progress_forground", 0xB5000000 | rgb);
            // e quando e' in carica (di serie prende l'accento; vooc/svooc1/pps sono i tipi di ricarica veloce)
            m.put("systemui:battery_progress_bar_color_vooc", 0xFF000000 | rgb);
            m.put("systemui:battery_progress_bar_color_svooc1", 0xFF000000 | rgb);
            m.put("systemui:battery_progress_bar_color_pps", 0xFF000000 | rgb);
        }
        // Stessi colori dell'ultima volta e overlay gia' tutti accesi: non si rifa' niente. Ogni giro (spegni/accendi
        // fino a 14 overlay, poi ripetuto due volte in background) fa ridisegnare tutte le app aperte e blocca il
        // telefono per un minuto; succedeva anche cambiando solo lo stile degli interruttori o installando un'altra app.
        final String sigFile = it.tugaia56.oxydiantheme.utils.ModuleConstants.MODULE_DIR + "/fixedcolors.sig";
        final String fastFile = it.tugaia56.oxydiantheme.utils.ModuleConstants.MODULE_DIR + "/fixedcolors_fast.sh";
        final String sig = (rolesOnly ? "r" : "a") + m.size() + ":" + m.toString().hashCode();
        final boolean valuesSame = sig.equals(firstLine("cat " + sigFile + " 2>/dev/null")) && enabledFix() == m.size();
        if (valuesSame && topIsOurs() && "yes".equals(firstLine("[ -f " + fastFile + " ] && echo yes"))) { it.tugaia56.oxydiantheme.utils.OxyLog.log("applyFixedColors: unchanged, skipped"); return; }
        it.tugaia56.oxydiantheme.utils.OxyLog.log("applyFixedColors: " + m.size() + " colours, valuesSame=" + valuesSame);
        // "cmds" va nello script di avvio (crea gli overlay), "run" e' quello che si esegue adesso: se i valori sono gli stessi non si
        // ricreano (ogni comando fa ridisegnare le app), si rimette solo in ordine
        java.util.List<String> run = new java.util.ArrayList<>();
        // versione "veloce" per l'avvio: crea gli overlay (spariscono ad ogni riavvio), poi legge l'elenco UNA volta e li accende
        // con 2 comandi ciascuno (niente spegni/riaccendi: sono appena nati); parte appena il servizio overlay risponde, cosi'
        // l'accento c'e' gia' quando compare il PIN iniziale
        java.util.List<String> fast = new java.util.ArrayList<>(), fastOn = new java.util.ArrayList<>();
        int i = 0;
        for (java.util.Map.Entry<String, Integer> e : m.entrySet()) {
            long v = e.getValue() & 0xFFFFFFFFL;
            // chiavi "systemui:nome" = colori di SystemUI (barra di stato), le altre sono colori di "android"
            String key = e.getKey();
            String target = "android", res = "android:color/" + key;
            if (key.startsWith("systemui:")) { target = "com.android.systemui"; res = "com.android.systemui:color/" + key.substring(9); }
            final String fab = "cmd overlay fabricate --target " + target + " --name oxyfix" + i + " " + res + " 0x1c " + v;
            cmds.add(fab);
            fast.add(fab);
            fastOn.add("P=$(echo \"$L\" | grep -o \"[A-Za-z0-9_.]*:oxyfix" + i + "$\" | head -1); [ -n \"$P\" ] || P=com.android.shell:oxyfix" + i
                    + "; cmd overlay enable --user 0 $P; cmd overlay set-priority $P highest");
            if (!valuesSame) run.add(fab);
            final int cmdStart = cmds.size();
            // l'identificativo dell'overlay creato dipende da chi lancia il comando (da "adb shell" e' com.android.shell,
            // all'avvio dal modulo puo' essere diverso): si legge dall'elenco invece di darlo per scontato
            cmds.add("P=$(cmd overlay list 2>/dev/null | grep -o \"[A-Za-z0-9_.]*:oxyfix" + i + "$\" | head -1); "
                    + "[ -n \"$P\" ] || P=com.android.shell:oxyfix" + i + "; echo \"fixedcolors oxyfix" + i + " -> $P\"");
            // disable+enable prima di set-priority: senza, a volte resta dietro ai colori del sistema
            cmds.add("cmd overlay disable --user 0 $P");
            cmds.add("cmd overlay enable --user 0 $P");
            cmds.add("cmd overlay set-priority $P highest");
            run.addAll(cmds.subList(cmdStart, cmds.size()));
            i++;
        }
        // quelli in piu' si spengono con un solo giro sull'elenco reale (solo quelli che esistono), non con 30+ comandi alla cieca
        final int used = i;
        final String extra = "for n in $(cmd overlay list 2>/dev/null | grep \"^\\[x\\] com.android.shell:oxyfix\" | sed \"s/.*oxyfix//\"); do "
                + "[ \"$n\" -ge " + used + " ] && cmd overlay disable --user 0 com.android.shell:oxyfix$n; done";
        cmds.add(extra);
        run.add(extra);
        long t1 = android.os.SystemClock.uptimeMillis();
        Shell.cmd(run.toArray(new String[0])).exec();
        it.tugaia56.oxydiantheme.utils.OxyLog.log("applyFixedColors: ran " + run.size() + " commands in " + (android.os.SystemClock.uptimeMillis() - t1) + " ms");
        Shell.cmd("printf '%s' '" + sig + "' > " + sigFile).exec();
        // dopo un riavvio gli overlay creati al volo spariscono: il modulo rilancia questo elenco ad ogni avvio
        String file = it.tugaia56.oxydiantheme.utils.ModuleConstants.MODULE_DIR + "/fixedcolors.sh";
        if (m.isEmpty()) {
            Shell.cmd("rm -f " + file + " " + fastFile).exec();
        } else {
            StringBuilder fb = new StringBuilder("printf '%s\n'");
            for (String c : fast) fb.append(" '").append(c).append("'");
            fb.append(" 'L=$(cmd overlay list 2>/dev/null)'");
            for (String c : fastOn) fb.append(" '").append(c).append("'");
            fb.append(" > ").append(fastFile);
            Shell.cmd(fb.toString(), "chmod 755 " + fastFile).exec();
            StringBuilder sb = new StringBuilder("printf '%s\n'");
            for (String c : cmds) sb.append(" '").append(c).append("'");
            sb.append(" > ").append(file);
            Shell.cmd(sb.toString(), "chmod 755 " + file).exec();
            // subito dopo "Installa" il sistema rifa' i suoi colori e si rimette davanti a questi: si ripassa un
            // paio di volte, in background, dopo qualche secondo
            // (solo se serve: se i colori di sistema tornano davanti, una volta; prima erano due giri completi sempre, a 8 e 28 secondi)
            Shell.cmd("nohup sh -c 'n=0; while [ $n -lt 25 ]; do sleep 2; n=$((n+1)); "
                    + "t=$(cmd overlay list --user 0 android 2>/dev/null | grep \"^\\[x\\]\" | tail -1); "
                    + "case \"$t\" in *oxyfix*) ;; *) sh " + file + "; break;; esac; done' >/dev/null 2>&1 &").exec();
        }
    }

    /** Stesso colore con la trasparenza data (null = invariato). */
    private static int fade(int color, Integer alpha) {
        return alpha == null ? color : (alpha << 24) | (color & 0xFFFFFF);
    }

    /** Il modulo Oxydian e' installato (serve per la finestra trasparente di Impostazioni su Android puro)? */
    static boolean hasOxydianModule() {
        return "package:it.tugaia56.oxydian".equals(firstLine("pm list packages it.tugaia56.oxydian | grep -x package:it.tugaia56.oxydian"));
    }

    private static String firstLine(String cmd) {
        java.util.List<String> o = Shell.cmd(cmd).exec().getOut();
        return o.isEmpty() ? "" : o.get(0).trim();
    }

    /** Vero dopo aver cambiato l'impostazione dei colori di sistema: il sistema li rifa' e si rimette davanti. */
    private static volatile boolean sWaitForSystem = false;

    /** L'ultimo overlay acceso di "android" e' uno dei nostri (oxyfix), cioe' stiamo davanti ai colori del sistema? */
    private static boolean topIsOurs() {
        if (!firstLine("cmd overlay list --user 0 android 2>/dev/null | grep '^\\[x\\]' | tail -1").contains("oxyfix")) return false;
        // anche tra gli overlay di SystemUI: se il tema di SystemUI (DS_SUT) e' stato riacceso dopo gli "oxyfix" dei colori delle icone
        // di stato, sta sopra e ne copre i colori
        return "ok".equals(firstLine("l=$(cmd overlay list --user 0 com.android.systemui 2>/dev/null | grep '^\\[x\\]'); "
                + "if echo \"$l\" | grep -q oxyfix && ! echo \"$l\" | tail -1 | grep -q oxyfix; then echo bad; else echo ok; fi"));
    }

    /** Quanti overlay oxyfix sono accesi adesso (-1 se non si riesce a leggere). */
    private static int enabledFix() {
        try { return Integer.parseInt(firstLine("cmd overlay list 2>/dev/null | grep -c \"^\\[x\\] .*:oxyfix\"")); }
        catch (NumberFormatException e) { return -1; }
    }

    /** True se la variante in uso e' Android puro (non OxygenOS). */
    public static boolean isAosp() {
        String v = SystemVariant.effective();
        return SystemVariant.A17.equals(v) || SystemVariant.A16.equals(v) || SystemVariant.A15.equals(v);
    }

    /**
     * @param enabled true = usa l'accento scelto; false = torna ai colori dello sfondo del telefono
     * Chiamare fuori dal thread principale.
     */
    public static void apply(Context ctx, boolean enabled) {
        it.tugaia56.oxydiantheme.utils.OxyLog.log("AospTheme.apply start enabled=" + enabled);
        try { applyImpl(ctx, enabled); } finally { it.tugaia56.oxydiantheme.utils.OxyLog.log("AospTheme.apply end"); }
    }

    private static void applyImpl(Context ctx, boolean enabled) {
        try {
            if (!isAosp()) {
                // OxygenOS: niente impostazioni di sistema, solo i colori di ruolo dell'accento scelto
                Integer eff = enabled ? SystemColorsDialog.effAccent(ctx) : null;
                // sfondo scelto (non i trasparenti: li gestisce Oxydian) per le superfici delle app a colori dinamici
                Integer surf = enabled && !SystemColorsDialog.isTransparentBg(ThemePrefs.getOption(SystemColorsDialog.PKG, "background"))
                        ? SystemColorsDialog.effBg(ctx) : null;
                applyFixedColors(eff, surf, true);
                // "Personalizzato" e i colori COUI di sistema seguono l'accento scelto (come faceva il vecchio modulo Oxydian)
                if (enabled) OplusColorEngine.apply(eff != null ? eff : ThemePrefs.accentColor());
                else OplusColorEngine.clearSaved();
                return;
            }
            String current = String.join("", Shell.cmd("settings get secure " + KEY).exec().getOut()).trim();
            if (current.isEmpty() || current.equals("null")) current = "{}";
            // copia dell'impostazione originale, una volta sola, per poterla rimettere
            if (ThemePrefs.getAospBackup().isEmpty() && !current.contains(PALETTE)) ThemePrefs.setAospBackup(current);
            JSONObject o = new JSONObject(current);
            Integer accent = enabled ? SystemColorsDialog.effAccent(ctx) : null;
            Integer bg = enabled ? SystemColorsDialog.effBg(ctx) : null;
            if (accent != null || bg != null) {
                // Lo sfondo grande del pannello lo calcola il sistema dal colore di partenza: si parte dallo sfondo scelto
                String seed = String.format("%06X", (bg != null ? bg : accent) & 0xFFFFFF);
                o.put(SOURCE, "preset");
                o.put(PALETTE, seed);
                o.put(ACCENT, accent != null ? String.format("%06X", accent & 0xFFFFFF) : seed);
                // Tonal Spot riproduce lo sfondo scelto quasi identico; Vibrant lo renderebbe piu' vivace
                o.put(STYLE, bg != null || ThemePrefs.getAccSat() < 90 ? "TONAL_SPOT" : "VIBRANT");
            } else {
                o.remove(PALETTE);
                o.remove(ACCENT);
                o.put(SOURCE, "home_wallpaper");
                String old = "TONAL_SPOT";
                try { old = new JSONObject(ThemePrefs.getAospBackup().isEmpty() ? "{}" : ThemePrefs.getAospBackup()).optString(STYLE, "TONAL_SPOT"); } catch (Throwable ignored) {}
                o.put(STYLE, old);
            }
            // Stessa impostazione di prima (a parte l'ora): non si riscrive, altrimenti il sistema rifa' i suoi colori e si rimette davanti
            // (o e' partito dall'impostazione attuale: ha ancora la vecchia ora, va tolta anche da li')
            JSONObject prev = new JSONObject(current);
            prev.remove("_applied_timestamp");
            o.remove("_applied_timestamp");
            final boolean same = prev.toString().equals(o.toString());
            it.tugaia56.oxydiantheme.utils.OxyLog.log("AospTheme: system colour setting " + (same ? "unchanged" : "changed"));
            if (!same) {
                o.put("_applied_timestamp", System.currentTimeMillis());
                Shell.cmd("settings put secure " + KEY + " '" + o.toString().replace("'", "") + "'").exec();
            }
            sWaitForSystem = !same;
            applyFixedColors(accent, bg);
            // la finestra di Impostazioni diventa trasparente (modulo Oxydian) solo con uno sfondo "Trasparente" scelto qui
            it.tugaia56.oxydiantheme.utils.ThemeProps.publishSettingsWindow(enabled
                    && SystemColorsDialog.oxydianAlpha(ThemePrefs.getOption(SystemColorsDialog.PKG, "background")) != null
                    && hasOxydianModule());
            // Impostazioni, se e' aperta in memoria, tiene i vecchi colori finche' non riparte: la si chiude (si riapre da sola al prossimo uso)
            Shell.cmd("am force-stop com.android.settings").submit();
        } catch (Throwable ignored) {}
    }
}
