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
 * Scelta unica per tutte le app: card col bordo accento (di serie) oppure card senza bordo, piene in button_material_dark.
 * Il Theme riscrive i disegni delle card al momento di costruire l'overlay; il modulo legge la stessa scelta dal valore di
 * sistema {@link #KEY}.
 */
public final class CardBorder {

    /** 1 = card senza bordo; 0 = card col bordo. */
    public static final String KEY = "oxy_card_borderless";

    /** Disegni che sono card o barre a card (toast e finestre hanno il loro stile a parte). */
    private static final Pattern CARD_FILE = Pattern.compile(
            "(preference_background|custom_preference_background|settingslib_round_background|settingslib_switch_bar_bg_on).*\\.xml");
    private static final Pattern SHAPE = Pattern.compile("<shape\\b[^>]*?>.*?</shape>", Pattern.DOTALL);
    private static final Pattern ACCENT_STROKE = Pattern.compile(
            "\\s*<stroke\\b[^>]*?(accent_material|system_primary|colorAccent|colorPrimary)[^>]*?/>");
    private static final Pattern SOLID = Pattern.compile("<solid\\b[^>]*?/>");
    private static final String FILL = "<solid android:color=\"@*android:color/button_material_dark\" />";

    private static final Map<String, Boolean> HAS_CARDS = new HashMap<>();

    private CardBorder() {}

    /** Fa fede il valore di sistema: la scelta si puo' cambiare anche dal modulo. */
    public static boolean borderless() {
        boolean saved = ThemePrefs.isCardsBorderless();
        try {
            return android.provider.Settings.Global.getInt(
                    it.tugaia56.oxydiantheme.ThemeApp.getAppContext().getContentResolver(), KEY, saved ? 1 : 0) == 1;
        } catch (Throwable t) {
            return saved;
        }
    }

    public static void set(boolean borderless) {
        ThemePrefs.setCardsBorderless(borderless);
        Shell.cmd("settings put global " + KEY + " " + (borderless ? 1 : 0)).exec();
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
        if (!borderless()) return;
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
                    String now = strip(old);
                    if (!now.equals(old)) Files.write(f.toPath(), now.getBytes(StandardCharsets.UTF_8));
                } catch (IOException e) {
                    OxyLog.log("CardBorder: " + f.getName() + " " + e);
                }
            }
        }
    }

    /** Ogni forma col bordo accento perde il bordo e si riempie di button_material_dark. */
    static String strip(String xml) {
        Matcher m = SHAPE.matcher(xml);
        StringBuffer out = new StringBuffer();
        while (m.find()) {
            String shape = m.group();
            if (ACCENT_STROKE.matcher(shape).find()) {
                shape = ACCENT_STROKE.matcher(shape).replaceAll("");
                shape = SOLID.matcher(shape).find()
                        ? SOLID.matcher(shape).replaceFirst(Matcher.quoteReplacement(FILL))
                        : shape.replace("</shape>", FILL + "</shape>");
            }
            m.appendReplacement(out, Matcher.quoteReplacement(shape));
        }
        m.appendTail(out);
        return out.toString();
    }
}
