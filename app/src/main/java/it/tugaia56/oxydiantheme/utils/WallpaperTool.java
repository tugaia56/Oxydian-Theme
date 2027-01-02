package it.tugaia56.oxydiantheme.utils;

import android.content.ComponentName;
import android.content.Context;
import android.os.IBinder;
import android.util.Log;

import com.topjohnwu.superuser.Shell;

import java.lang.reflect.Method;

/**
 * Mette uno sfondo animato sulla Home o sulla schermata di blocco senza passare dalla schermata di sistema. Un'app
 * normale non puo' farlo, l'utente di ADB si': la classe viene lanciata con quell'utente (su 2000) dentro app_process.
 */
public final class WallpaperTool {
    private static final int SHELL_UID = 2000;

    private WallpaperTool() {}

    /** Da chiamare fuori dal thread dello schermo. "which" e' WallpaperManager.FLAG_SYSTEM o FLAG_LOCK. */
    public static boolean set(Context c, ComponentName component, int which) {
        String command = "CLASSPATH='" + c.getApplicationInfo().sourceDir + "' app_process /system/bin "
                + WallpaperTool.class.getName() + " '" + component.flattenToString() + "' " + which + " "
                + (android.os.Process.myUid() / 100000) + " 2>&1";
        Shell.Result r = Shell.cmd("su " + SHELL_UID + " -c \"" + command + "\"").exec();
        boolean ok = r.getOut().contains("ok");
        if (!ok) Log.w("OxyTheme", "wallpaper tool: " + r.getCode() + " " + r.getOut());
        return ok;
    }

    public static void main(String[] args) throws Exception {
        ComponentName component = ComponentName.unflattenFromString(args[0]);
        int which = Integer.parseInt(args[1]), user = Integer.parseInt(args[2]);
        Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "wallpaper");
        Object service = Class.forName("android.app.IWallpaperManager$Stub").getMethod("asInterface", IBinder.class).invoke(null, binder);
        for (Method m : Class.forName("android.app.IWallpaperManager").getMethods()) {
            if (!m.getName().equals("setWallpaperComponentChecked")) continue;
            Object what = component;
            Class<?> type = m.getParameterTypes()[0];
            if (type != ComponentName.class) {   // Android 16 e oltre: il componente sta dentro una "descrizione"
                Class<?> builder = Class.forName(type.getName() + "$Builder");
                Object b = builder.getConstructor().newInstance();
                builder.getMethod("setComponent", ComponentName.class).invoke(b, component);
                what = builder.getMethod("build").invoke(b);
            }
            m.invoke(service, what, "com.android.shell", which, user);
            System.out.println("ok");
            return;
        }
        System.exit(1);
    }
}
