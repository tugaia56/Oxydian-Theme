package it.tugaia56.oxydiantheme.utils;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;

import it.tugaia56.oxydiantheme.ThemeApp;

/** Impostazioni di Oxydian Theme (app attive, colore accento, firma delle build). */
public final class ThemePrefs {
    private static final String FILE = "theme_prefs";
    public static final int DEFAULT_ACCENT = 0xFF908DFF;

    private ThemePrefs() {}

    /** Controllo automatico degli aggiornamenti (acceso di serie). */
    public static boolean isAutoUpdate() { return sp().getBoolean("auto_update", true); }

    public static void setAutoUpdate(boolean on) { sp().edit().putBoolean("auto_update", on).commit(); }

    private static SharedPreferences sp() {
        return ThemeApp.getAppContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static boolean isAppEnabled(String pkg) { return sp().getBoolean("app_enabled_" + pkg, false); }

    public static void setAppEnabled(String pkg, boolean on) { sp().edit().putBoolean("app_enabled_" + pkg, on).commit(); }

    public static String getBuiltSignature(String pkg) { return sp().getString("app_built_" + pkg, ""); }

    public static void setBuiltSignature(String pkg, String sig) { sp().edit().putString("app_built_" + pkg, sig).commit(); }

    public static void clearBuiltSignature(String pkg) { sp().edit().remove("app_built_" + pkg).commit(); }

    /** Accento usato nei temi: scelto dall'utente (default viola Oxydian). */
    public static int accentColor() { return sp().getInt("accent", DEFAULT_ACCENT); }

    public static void setAccentColor(int color) { sp().edit().putInt("accent", color).commit(); }

    /** Stile scelto per un'icona (slot WIFI1 / SIG1); stringa vuota = nessuno. */
    public static String getStyle(String slot) { return sp().getString("style_" + slot, ""); }

    public static void setStyle(String slot, String style) { sp().edit().putString("style_" + slot, style == null ? "" : style).commit(); }

    /** Ultimo stile scelto per un'icona, ricordato quando l'interruttore della pagina la spegne (stile vuoto). */
    public static String getLastStyle(String slot) { return sp().getString("last_style_" + slot, ""); }

    public static void setLastStyle(String slot, String style) { sp().edit().putString("last_style_" + slot, style == null ? "" : style).commit(); }

    public static boolean isPinSplitDone() { return sp().getBoolean("pin_split_done", false); }
    public static void setPinSplitDone() { sp().edit().putBoolean("pin_split_done", true).commit(); }
    public static boolean isUiRestartPending() { return sp().getBoolean("ui_restart_pending", false); }
    public static void setUiRestartPending(boolean v) { sp().edit().putBoolean("ui_restart_pending", v).commit(); }
    public static String getStyleBuilt(String slot) { return sp().getString("style_built_" + slot, ""); }

    public static void setStyleBuilt(String slot, String sig) { sp().edit().putString("style_built_" + slot, sig).commit(); }

    public static boolean isDarkShadowEnabled(String pkg) { return sp().getBoolean("ds_enabled_" + pkg, false); }

    public static void setDarkShadowEnabled(String pkg, boolean on) { sp().edit().putBoolean("ds_enabled_" + pkg, on).commit(); }

    public static String getDarkShadowBuilt(String pkg) { return sp().getString("ds_built_" + pkg, ""); }

    public static void setDarkShadowBuilt(String pkg, String sig) { sp().edit().putString("ds_built_" + pkg, sig).commit(); }

    /** Scelta dell'utente in un gruppo di opzioni di un tema; stringa vuota = predefinito. */
    public static String getOption(String pkg, String group) { return legacy(group, sp().getString("opt_" + pkg + "_" + group, "")); }

    /** Nomi di preset rinominati: la scelta salvata (o l'extra di Tasker) col vecchio nome vale per il nuovo. */
    public static String legacy(String group, String choice) {
        if ("background".equals(group) && "Blue_Gray_Dark".equals(choice)) return "Midnight_Slate";
        if ("accent".equals(group)) {
            if ("Pale_Blue".equals(choice)) return "Pastel_Blue";
            if ("Pink".equals(choice)) return "Pastel_Pink";
            if ("Green_New".equals(choice)) return "Pastel_Green";
        }
        return choice;
    }

    public static void setOption(String pkg, String group, String choice) { sp().edit().putString("opt_" + pkg + "_" + group, choice == null ? "" : choice).commit(); }

    /** Opzioni dei pack icone Impostazioni (colore/forma sfondo, colore icona). */
    public static int getIconOpt(String key, int def) { return sp().getInt("icopt_" + key, def); }

    public static void setIconOpt(String key, int value) { sp().edit().putInt("icopt_" + key, value).commit(); }

    /** Dimensione delle icone Wi-Fi e segnale in dp (15 = stock). */
    public static int getIconSize() { return sp().getInt("icon_size_dp", 15); }

    public static void setIconSize(int dp) { sp().edit().putInt("icon_size_dp", dp).commit(); }

    /** Colore scelto per l'icona Wi-Fi ("wifi") o del segnale mobile ("mobile"): nome, "" = predefinito. */
    public static boolean getFlag(String key) { return sp().getBoolean(key, false); }

    public static void setFlag(String key, boolean on) { sp().edit().putBoolean(key, on).commit(); }

    public static String getIconColor(String kind) { return sp().getString("icon_color_" + kind, ""); }

    public static void setIconColor(String kind, String name) { sp().edit().putString("icon_color_" + kind, name == null ? "" : name).commit(); }

    /** Colore a scelta libera di un gruppo di opzioni (es. "pinbg", "pinnum"). */
    public static int getCustomColor(String key) { return sp().getInt("custom_" + key, 0xFFFFFFFF); }

    public static void setCustomColor(String key, int color) { sp().edit().putInt("custom_" + key, color).commit(); }

    // ── Backup e ripristino ──────────────────────────────────────────────────

    /** Tutte le scelte (overlay accesi, colori, opzioni) in un testo JSON. */
    public static String exportJson() {
        try {
            JSONObject all = new JSONObject();
            for (java.util.Map.Entry<String, ?> e : sp().getAll().entrySet()) {
                if (BACKUP_FOLDER_KEY.equals(e.getKey())) continue;
                Object v = e.getValue();
                JSONObject o = new JSONObject();
                if (v instanceof Boolean) o.put("t", "b");
                else if (v instanceof Integer) o.put("t", "i");
                else if (v instanceof Long) o.put("t", "l");
                else if (v instanceof Float) o.put("t", "f");
                else o.put("t", "s");
                o.put("v", v);
                all.put(e.getKey(), o);
            }
            JSONObject root = new JSONObject();
            root.put("app", "oxydian-theme");
            root.put("version", 1);
            root.put("prefs", all);
            return root.toString(2);
        } catch (Exception ex) {
            return "";
        }
    }

    /** @return true se il file era un backup valido e le scelte sono state ripristinate */
    public static boolean importJson(String text) {
        try {
            JSONObject root = new JSONObject(text);
            if (!"oxydian-theme".equals(root.optString("app"))) return false;
            JSONObject all = root.getJSONObject("prefs");
            String folder = getBackupFolder();
            SharedPreferences.Editor ed = sp().edit();
            ed.clear();
            if (!folder.isEmpty()) ed.putString(BACKUP_FOLDER_KEY, folder);
            java.util.Iterator<String> it = all.keys();
            while (it.hasNext()) {
                String k = it.next();
                // le firme delle ultime build non valgono su un altro telefono/stato: si rifanno
                if (k.startsWith("ds_built_") || k.startsWith("app_built_") || k.startsWith("style_built_") || BACKUP_FOLDER_KEY.equals(k)) continue;
                JSONObject o = all.getJSONObject(k);
                switch (o.getString("t")) {
                    case "b": ed.putBoolean(k, o.getBoolean("v")); break;
                    case "i": ed.putInt(k, o.getInt("v")); break;
                    case "l": ed.putLong(k, o.getLong("v")); break;
                    case "f": ed.putFloat(k, (float) o.getDouble("v")); break;
                    default: ed.putString(k, o.getString("v")); break;
                }
            }
            ed.commit();
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    /** Wi-Fi e Segnale usano sempre lo stesso stile (interruttore nella pagina delle icone). */
    public static boolean isSameIcon() { return sp().getBoolean("same_icon", false); }

    public static void setSameIcon(boolean on) { sp().edit().putBoolean("same_icon", on).commit(); }



    /** Pagina che si apre all'avvio: 0 Overlay, 1 Colori, 2 Mods, 3 Impostazioni. */
    // ── Varianti di un'app: piu' overlay della stessa app, ognuno con le sue opzioni (chiave "pacchetto#N") ──
    public static java.util.List<Integer> getVariantIds(String pkg) {
        java.util.List<Integer> out = new java.util.ArrayList<>();
        String s = sp().getString("variants_" + pkg, "");
        for (String x : s.split(",")) {
            try { if (!x.trim().isEmpty()) out.add(Integer.parseInt(x.trim())); } catch (NumberFormatException ignored) {}
        }
        return out;
    }

    private static void putVariantIds(String pkg, java.util.List<Integer> ids) {
        StringBuilder sb = new StringBuilder();
        for (int i : ids) { if (sb.length() > 0) sb.append(','); sb.append(i); }
        sp().edit().putString("variants_" + pkg, sb.toString()).commit();
    }

    /** Crea una variante nuova e ne restituisce il numero (da 2 in su). */
    public static int addVariant(String pkg, String name) {
        java.util.List<Integer> ids = getVariantIds(pkg);
        int id = 2;
        for (int i : ids) if (i >= id) id = i + 1;
        ids.add(id);
        putVariantIds(pkg, ids);
        sp().edit().putString("varname_" + pkg + "#" + id, name).commit();
        return id;
    }

    public static String getVariantName(String pkg, int id) {
        return sp().getString("varname_" + pkg + "#" + id, String.valueOf(id));
    }

    /** Riga base nascosta: l'utente l'ha disinstallata e restano delle varianti (la riga torna quando le varianti finiscono). */
    public static boolean isBaseHidden(String pkg) { return sp().getBoolean("base_hidden_" + pkg, false); }
    public static void setBaseHidden(String pkg, boolean hidden) {
        if (hidden) sp().edit().putBoolean("base_hidden_" + pkg, true).commit();
        else sp().edit().remove("base_hidden_" + pkg).commit();
    }

    /** Toglie una variante e tutte le sue scelte salvate. */
    public static void removeVariant(String pkg, int id) {
        java.util.List<Integer> ids = getVariantIds(pkg);
        ids.remove(Integer.valueOf(id));
        putVariantIds(pkg, ids);
        if (ids.isEmpty()) setBaseHidden(pkg, false);   // senza varianti la riga base torna
        String key = pkg + "#" + id;
        android.content.SharedPreferences.Editor ed = sp().edit();
        ed.remove("varname_" + key);
        for (String k : new java.util.ArrayList<>(sp().getAll().keySet())) {
            if (k.startsWith("opt_" + key + "_") || k.startsWith("custom_" + key + "_") || k.endsWith(key)) ed.remove(k);
        }
        ed.commit();
    }

    public static boolean isWelcomeOnStart() { return sp().getBoolean("welcome_on_start", false); }
    public static void setWelcomeOnStart(boolean on) { sp().edit().putBoolean("welcome_on_start", on).apply(); }

    public static int getDefaultTab() { return sp().getInt("default_tab", 0); }

    public static void setDefaultTab(int tab) { sp().edit().putInt("default_tab", tab).commit(); }

    /** Colore icone navigazione cambiato: la pagina principale rifa l'overlay di SystemUI al ritorno. */
    public static boolean isNavPending() { return sp().getBoolean("nav_pending", false); }

    public static void setNavPending(boolean on) { sp().edit().putBoolean("nav_pending", on).commit(); }

    /** Ritocchi ai colori di sistema: saturazione accento/sfondo (%), luminosita' sfondo (punti %), nero puro. */
    public static int getAccSat() { return sp().getInt("tweak_acc_sat", 100); }
    public static void setAccSat(int v) { sp().edit().putInt("tweak_acc_sat", v).commit(); }
    public static int getBgSat() { return sp().getInt("tweak_bg_sat", 100); }
    public static void setBgSat(int v) { sp().edit().putInt("tweak_bg_sat", v).commit(); }
    /** Sfondo "Trasparenza libera": percentuale di trasparenza. */
    public static int getTransparency() { return Math.max(60, sp().getInt("bg_transparency", 75)); }
    public static void setTransparency(int v) { sp().edit().putInt("bg_transparency", v).commit(); }
    public static int getBgLight() { return sp().getInt("tweak_bg_light", 0); }
    public static void setBgLight(int v) { sp().edit().putInt("tweak_bg_light", v).commit(); }

    /** Integrazione con Tasker/MacroDroid (broadcast per cambiare i colori): spenta di default. */
    public static boolean isTaskerEnabled() { return sp().getBoolean("tasker_enabled", false); }
    public static void setTaskerEnabled(boolean on) { sp().edit().putBoolean("tasker_enabled", on).commit(); }

    /** Versione del sistema scelta per SystemUI ("" = automatica). */
    /** Stile delle card di Impostazioni su Android puro: "" = piene, "glass" = trasparenti, "border" = con bordo. */
    /** Stile delle card, scelta unica per tutte le app (vedi CardBorder). */
    public static int getCardStyle() { return sp().getInt("card_style", 0); }
    public static void setCardStyle(int v) { sp().edit().putInt("card_style", v).commit(); }

    public static String getSettingsCards() { return sp().getString("settings_cards", ""); }
    public static void setSettingsCards(String v) { sp().edit().putString("settings_cards", v == null ? "" : v).commit(); }

    /** Opacita' (percentuale di quella di serie) dello sfondo del pannello rapido e delle notifiche su Android puro; 100 = di serie. */
    public static int getShadeAlpha() { return sp().getInt("shade_alpha", 100); }
    public static void setShadeAlpha(int v) { sp().edit().putInt("shade_alpha", v).commit(); }

    /** Stile delle notifiche su Android puro (id di Oxydian, es. DSTNFNO50); vuoto = di serie. */
    public static String getNotifStyle() { return sp().getString("notif_style", ""); }
    public static void setNotifStyle(String v) { sp().edit().putString("notif_style", v == null ? "" : v).commit(); }

    /** Risultato (salvato) di "il tema di questa app ha colori fissi?" per la versione del Theme indicata: -1 = non noto. */
    public static int getFixedColors(String pkg, long version) { return sp().getInt("fixedcol_" + version + "_" + pkg, -1); }

    public static void setFixedColors(String pkg, long version, boolean fixed) {
        sp().edit().putInt("fixedcol_" + version + "_" + pkg, fixed ? 1 : 0).apply();
    }

    /** Dimensione (dp) delle icone della barra di navigazione; 24 = di serie. */
    public static int getNavSize() { return sp().getInt("nav_icon_size_dp", 24); }

    public static void setNavSize(int dp) { sp().edit().putInt("nav_icon_size_dp", dp).commit(); }

    /** Da cosa dipende un tema (bit 0 = accento, bit 1 = sfondo), salvato per versione del Theme: -1 = non noto. */
    /** Build del sistema con cui sono stati costruiti i temi (vuoto = mai registrata). */
    public static String getRomKey() { return sp().getString("rom_key", ""); }

    public static void setRomKey(String key) { sp().edit().putString("rom_key", key).commit(); }

    public static int getDependence(String key, long version) { return sp().getInt("dep_" + version + "_" + key, -1); }

    public static void setDependence(String key, long version, int v) { sp().edit().putInt("dep_" + version + "_" + key, v).apply(); }

    public static String getSystemVariant() { return sp().getString("system_variant", ""); }
    public static void setSystemVariant(String v) { sp().edit().putString("system_variant", v == null ? "" : v).commit(); }

    /** Data e ora nel nome del file di backup (""= nessuna ora). */
    public static String getBackupDate() { return sp().getString("backup_name_date", java.util.Locale.getDefault().getLanguage().equals("it") ? "dd-MM-yyyy" : "yyyy-MM-dd"); }
    public static void setBackupDate(String v) { sp().edit().putString("backup_name_date", v).commit(); }
    public static String getBackupTime() {
        String t = sp().getString("backup_name_time", "HH:mm");
        switch (t) {   // valori delle prime versioni, con il trattino
            case "HH-mm": return "HH:mm";
            case "HH-mm-ss": return "HH:mm:ss";
            case "hh-mm-a": return "hh:mm a";
            default: return t;
        }
    }
    /** Nel nome del file i due punti normali non sono ammessi (Windows): si usano quelli gemelli, identici alla vista. */
    public static String fileSafe(String s) { return s.replace(':', '∶'); }
    public static void setBackupTime(String v) { sp().edit().putString("backup_name_time", v).commit(); }

    /** Cartella scelta per i backup (indirizzo ad albero di Android); "" = si chiede dove salvare ogni volta. Non entra nei backup. */
    public static final String BACKUP_FOLDER_KEY = "backup_folder";
    public static String getBackupFolder() { return sp().getString(BACKUP_FOLDER_KEY, ""); }
    public static void setBackupFolder(String v) { sp().edit().putString(BACKUP_FOLDER_KEY, v == null ? "" : v).commit(); }

    public static final String[] BACKUP_DATES = {"dd-MM-yyyy", "dd-MM-yy", "yyyy-MM-dd", "yyyyMMdd"};
    public static final String[] BACKUP_TIMES = {"HH:mm", "HH:mm:ss", "HHmm", "hh:mm a", ""};

    /** Data (e ora) di adesso come richiesto nelle impostazioni, per il nome del backup. */
    public static String backupStamp() {
        java.util.Date now = new java.util.Date();
        String s = new java.text.SimpleDateFormat(getBackupDate(), java.util.Locale.ROOT).format(now);
        String t = getBackupTime();
        if (!t.isEmpty()) s += "_" + fileSafe(new java.text.SimpleDateFormat(t, java.util.Locale.ROOT).format(now));
        return s;
    }

    /** Impostazione colori di Android puro com'era prima del nostro intervento. */
    public static String getAospBackup() { return sp().getString("aosp_backup", ""); }
    public static void setAospBackup(String v) { sp().edit().putString("aosp_backup", v == null ? "" : v).commit(); }
}
