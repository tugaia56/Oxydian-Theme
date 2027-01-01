package it.tugaia56.oxydiantheme.utils;

import android.util.Log;

/** Passi lunghi del Theme (ricostruzioni, colori di sistema, riavvii dell'interfaccia): solo logcat (tag OxyTheme), nessun file. */
public final class OxyLog {
    private OxyLog() {}

    public static void log(String msg) {
        Log.i("OxyTheme", "[" + Thread.currentThread().getName() + "] " + msg);
    }
}
