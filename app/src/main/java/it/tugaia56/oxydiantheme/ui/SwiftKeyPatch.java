package it.tugaia56.oxydiantheme.ui;

import android.content.Context;

import com.topjohnwu.superuser.Shell;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import it.tugaia56.oxydiantheme.utils.OxyLog;
import it.tugaia56.oxydiantheme.utils.ThemePrefs;

/**
 * Tema "Personalizzato" di SwiftKey: i colori dei tasti non sono risorse (l'overlay non li raggiunge), stanno nel file
 * style.json del tema. Qui lo si riscrive con i permessi di root secondo le opzioni scelte.
 * <p>
 * Accanto a style.json resta la copia originale (.oxybak). Si toccano solo le nostre voci: per tornare indietro si
 * rimettono quelle voci com'erano nella copia, cosi' le modifiche fatte in SwiftKey (foto, ritaglio...) restano.
 * <p>
 * I comandi passano da {@code nsenter}: la shell root aperta dall'app non vede le cartelle dati delle altre app.
 */
final class SwiftKeyPatch {

    static final String PKG = "com.touchtype.swiftkey";
    /** Gruppi di opzioni (cartelle OPT) che non entrano nell'overlay: li usa solo questa classe. */
    static final String KEYS = "kbkeys";
    static final String TEXT = "kbtext";

    private static final String DIR = "/data/data/" + PKG + "/files/custom_themes";
    private static final String STROKE = "Base Key Stroke";
    private static final String[] OUR_COLORS = {STROKE, "Secondary Characters", "Number Pad Key", "Key Background"};
    private static final int GREY_SYMBOLS = 0xFF707073;
    private static final int GREY_NUMBERS = 0xFFB9B9BD;

    private SwiftKeyPatch() {}

    /** Applica le opzioni salvate sotto key; senza opzioni rimette l'originale. */
    static void apply(Context ctx, String key) {
        String keys = ThemePrefs.getOption(key, KEYS), text = ThemePrefs.getOption(key, TEXT);
        if (keys.isEmpty() && text.isEmpty()) {
            restore(ctx);
            return;
        }
        try {
            List<String> files = themeFiles();
            OxyLog.log("SwiftKey: " + files.size() + " custom theme(s)");
            boolean changed = false;
            for (String file : files) {
                String q = "'" + file + "'", bak = "'" + file + ".oxybak'";
                JSONObject theme = read(ctx, file);
                // non ancora toccato da noi: e' lui l'originale da conservare
                if (!isOurs(theme)) root("cp " + q + " " + bak + " && chcon $(stat -c %C " + q + ") " + bak
                        + " && chown $(stat -c %u:%g " + q + ") " + bak);
                else if (root("[ -f " + bak + " ]").isSuccess()) undo(theme, read(ctx, file + ".oxybak"));
                change(ctx, theme, keys, !text.isEmpty());
                changed |= write(ctx, file, theme);
            }
            if (changed) restartKeyboard();
        } catch (Throwable t) {
            OxyLog.log("SwiftKey: " + t);
        }
    }

    /** Rimette com'erano le voci cambiate da noi. */
    static void restore(Context ctx) {
        try {
            boolean changed = false;
            for (String file : themeFiles()) {
                String bak = "'" + file + ".oxybak'";
                if (!root("[ -f " + bak + " ]").isSuccess()) continue;
                JSONObject theme = read(ctx, file);
                undo(theme, read(ctx, file + ".oxybak"));
                changed |= write(ctx, file, theme);
                root("rm -f " + bak + " '" + file + ".oxymd5'");
            }
            if (changed) restartKeyboard();
        } catch (Throwable t) {
            OxyLog.log("SwiftKey: " + t);
        }
    }

    private static Shell.Result root(String command) {
        return Shell.cmd("nsenter -t 1 -m sh <<'OXYEOF'\n" + command + "\nOXYEOF").exec();
    }

    private static List<String> themeFiles() {
        List<String> out = new ArrayList<>();
        for (String line : root("ls " + DIR + "/*/style.json 2>/dev/null").getOut()) {
            if (line.endsWith("/style.json") && !line.contains("'")) out.add(line);
        }
        return out;
    }

    private static JSONArray keyLayers(JSONObject theme) {
        JSONObject assets = theme.optJSONObject("assets");
        JSONObject shape = assets == null ? null : assets.optJSONObject("Key Shape");
        return shape == null ? null : shape.optJSONArray("layers");
    }

    /** Ha gia' il nostro bordo o il nostro grigio? */
    private static boolean isOurs(JSONObject theme) throws org.json.JSONException {
        JSONArray layers = keyLayers(theme);
        if (layers != null && layers.length() > 0 && layers.getJSONObject(0).getJSONObject("asset").has("stroke")) return true;
        return theme.getJSONObject("palette").optInt("Secondary Characters") == GREY_SYMBOLS;
    }

    private static void undo(JSONObject theme, JSONObject original) throws org.json.JSONException {
        JSONObject palette = theme.getJSONObject("palette"), old = original.getJSONObject("palette");
        for (String name : OUR_COLORS) if (old.has(name)) palette.put(name, old.getInt(name));
        JSONArray layers = keyLayers(theme), oldLayers = keyLayers(original);
        if (layers == null) return;
        for (int i = 0; i < layers.length(); i++) {
            JSONObject asset = layers.getJSONObject(i).getJSONObject("asset");
            Object stroke = oldLayers == null || i >= oldLayers.length() ? null
                    : oldLayers.getJSONObject(i).getJSONObject("asset").opt("stroke");
            if (stroke == null) asset.remove("stroke");
            else asset.put("stroke", stroke);
        }
    }

    /** true se il file e' cambiato. */
    private static boolean write(Context ctx, String file, JSONObject theme) throws Exception {
        File staged = stage(ctx);
        try (FileOutputStream out = new FileOutputStream(staged)) {
            out.write(theme.toString().getBytes(StandardCharsets.UTF_8));
        }
        String wanted = "'" + staged.getAbsolutePath() + "'", q = "'" + file + "'";
        boolean changed = !root("cmp -s " + wanted + " " + q).isSuccess();
        // cat sopra il file esistente: proprietario, permessi ed etichetta restano quelli di SwiftKey
        if (changed && !root("cat " + wanted + " > " + q).isSuccess()) OxyLog.log("SwiftKey: write failed");
        staged.delete();
        return changed;
    }

    private static void change(Context ctx, JSONObject theme, String keys, boolean greyText) throws org.json.JSONException {
        JSONObject palette = theme.getJSONObject("palette");
        if (greyText) {
            palette.put("Secondary Characters", GREY_SYMBOLS);
            palette.put("Number Pad Key", GREY_NUMBERS);
        }
        if (keys.isEmpty()) return;
        JSONArray layers = keyLayers(theme);
        if (layers == null) {
            // senza "Bordi dei tasti" il tema non ha la forma del tasto su cui disegnare il bordo
            OxyLog.log("SwiftKey: key borders are off in the custom theme");
            return;
        }
        palette.put(STROKE, accent(ctx));
        for (int i = 0; i < layers.length(); i++) {
            JSONObject color = new JSONObject().put("from", "THEME").put("color", STROKE);
            layers.getJSONObject(i).getJSONObject("asset").put("stroke", new JSONObject().put("color", color).put("width", 1));
        }
        if (keys.startsWith("2")) palette.put("Key Background", 0);   // "Solo bordo accento"
    }

    /** L'accento scelto nel Theme; se e' quello predefinito, quello che il sistema usa adesso. */
    private static int accent(Context ctx) {
        Integer chosen = SystemColorsDialog.effAccent(ctx);
        if (chosen != null) return 0xFF000000 | chosen;
        for (String line : Shell.cmd("cmd overlay lookup android android:color/accent_material_dark").exec().getOut()) {
            int i = line.lastIndexOf('#');
            if (i >= 0) {
                try {
                    return 0xFF000000 | (int) Long.parseLong(line.substring(i + 1).trim(), 16);
                } catch (NumberFormatException ignored) {}
            }
        }
        return 0xFF908DFF;
    }

    /** File d'appoggio creato dall'app, cosi' resta leggibile anche dopo che root ci ha scritto sopra. */
    private static File stage(Context ctx) throws IOException {
        File file = new File(ctx.getCacheDir(), "swiftkey_style.json");
        file.delete();
        file.createNewFile();
        return file;
    }

    private static JSONObject read(Context ctx, String path) throws Exception {
        File staged = stage(ctx);
        root("cat '" + path + "' > '" + staged.getAbsolutePath() + "'");
        byte[] data = new byte[(int) staged.length()];
        try (FileInputStream in = new FileInputStream(staged)) {
            int off = 0, n;
            while (off < data.length && (n = in.read(data, off, data.length - off)) > 0) off += n;
        }
        staged.delete();
        return new JSONObject(new String(data, StandardCharsets.UTF_8));
    }

    /** Solo kill: con force-stop Android cambierebbe la tastiera predefinita. */
    private static void restartKeyboard() {
        root("kill $(pidof " + PKG + ") 2>/dev/null");
    }
}
