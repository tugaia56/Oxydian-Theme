package it.tugaia56.oxydiantheme.utils;

import android.content.Context;

import com.topjohnwu.superuser.Shell;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Scelta unica per tutte le app: card col bordo accento (di serie) oppure card senza bordo in tre tinte (scuro, medio,
 * chiaro). Il Theme riscrive i disegni delle card al momento di costruire l'overlay; il modulo legge la stessa scelta dal
 * valore di sistema {@link #KEY}.
 */
public final class CardBorder {

    /** 0 = card col bordo; 1, 2, 3 = senza bordo, scuro / medio / chiaro. */
    public static final String KEY = "oxy_card_borderless";

    /** Colore di sistema delle card senza bordo, per le scelte 1, 2, 3. */
    private static final String[] FILLS = {"button_material_dark", "holo_light_primary_dark", "holo_primary_dark"};

    /** Disegni che sono card o barre a card (toast e finestre hanno il loro stile a parte). */
    private static final Pattern CARD_FILE = Pattern.compile(
            "(preference_background|custom_preference_background|settingslib_round_background|settingslib_switch_bar_bg_on).*\\.xml");
    private static final Pattern SHAPE = Pattern.compile("<shape\\b[^>]*?>.*?</shape>", Pattern.DOTALL);
    private static final Pattern ACCENT_STROKE = Pattern.compile(
            "\\s*<stroke\\b[^>]*?(accent_material|system_primary|colorAccent|colorPrimary)[^>]*?/>");
    private static final Pattern SOLID = Pattern.compile("<solid\\b[^>]*?/>");

    private static final Map<String, Boolean> HAS_CARDS = new HashMap<>();

    private CardBorder() {}

    /** Fa fede il valore di sistema: la scelta si puo' cambiare anche dal modulo. */
    public static int mode() {
        int mode = ThemePrefs.getCardStyle();
        try {
            mode = android.provider.Settings.Global.getInt(
                    it.tugaia56.oxydiantheme.ThemeApp.getAppContext().getContentResolver(), KEY, mode);
        } catch (Throwable ignored) {}
        return mode < 0 || mode > FILLS.length ? 0 : mode;
    }

    public static boolean borderless() { return mode() > 0; }

    /** Nome del colore di sistema delle card senza bordo nella scelta data (1, 2, 3). */
    public static String fillName(int mode) { return FILLS[Math.max(1, Math.min(FILLS.length, mode)) - 1]; }

    public static void set(int mode) {
        ThemePrefs.setCardStyle(mode);
        Shell.cmd("settings put global " + KEY + " " + mode).exec();
    }

    /** Il tema di questo pacchetto ha card da cambiare? (serve alla firma: si ricostruiscono solo quelli) */
    public static synchronized boolean hasCards(Context ctx, String pkg) {
        Boolean known = HAS_CARDS.get(pkg);
        if (known != null) return known;
        boolean found = false;
        try {
            String root = "CompileOnDemand/" + pkg;
            for (String dir : list(ctx, root)) {
                for (String type : list(ctx, root + "/" + dir + "/res")) {
                    if (!type.startsWith("drawable")) continue;
                    for (String f : list(ctx, root + "/" + dir + "/res/" + type)) found |= CARD_FILE.matcher(f).matches();
                }
            }
        } catch (IOException ignored) {}
        HAS_CARDS.put(pkg, found);
        return found;
    }

    private static String[] list(Context ctx, String path) throws IOException {
        String[] l = ctx.getAssets().list(path);
        return l == null ? new String[0] : l;
    }

    /** Toglie il bordo alle card nella cartella "res" appena copiata dagli assets (file ancora dell'app). */
    public static void apply(File res) {
        final int mode = mode();
        if (mode == 0) return;
        final String fill = "<solid android:color=\"@*android:color/" + fillName(mode) + "\" />";
        File[] types = res.listFiles();
        if (types == null) return;
        for (File type : types) {
            if (!type.getName().startsWith("drawable")) continue;
            File[] files = type.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (!CARD_FILE.matcher(f.getName()).matches()) continue;
                try {
                    String old = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                    String now = strip(old, fill);
                    if (!now.equals(old)) Files.write(f.toPath(), now.getBytes(StandardCharsets.UTF_8));
                } catch (IOException e) {
                    OxyLog.log("CardBorder: " + f.getName() + " " + e);
                }
            }
        }
    }

    /** Ogni forma col bordo accento perde il bordo e si riempie del colore scelto. */
    static String strip(String xml, String fill) {
        Matcher m = SHAPE.matcher(xml);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String shape = m.group();
            if (ACCENT_STROKE.matcher(shape).find()) {
                shape = ACCENT_STROKE.matcher(shape).replaceAll("");
                shape = SOLID.matcher(shape).find()
                        ? SOLID.matcher(shape).replaceFirst(Matcher.quoteReplacement(fill))
                        : shape.replace("</shape>", fill + "</shape>");
            }
            m.appendReplacement(out, Matcher.quoteReplacement(shape));
        }
        m.appendTail(out);
        return out.toString();
    }
}
