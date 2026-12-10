package it.tugaia56.oxydiantheme.ui;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Pacchetti i cui disegni (cartella APP) hanno il bordo "sfumato": per questi il Theme scrive i colori oxy_grad_c1..3
 *  (quelli del "Bordo sfumato" del modulo; sfumatura spenta = bordo pieno in accento). Generato dallo script di conversione. */
final class GradPackages {
    private static final Set<String> PKGS = new HashSet<>(Arrays.asList(
            "Orion.Soft",
            "android",
            "com.aimp.player",
            "com.amazon.dee.app",
            "com.android.cellbroadcastreceiver",
            "com.android.intentresolver",
            "com.android.launcher",
            "com.android.phone",
            "com.android.printspooler",
            "com.android.server.telecom",
            "com.android.settings",
            "com.android.settings.intelligence",
            "com.android.systemui",
            "com.android.wallpaper.livepicker",
            "com.arlosoft.macrodroid",
            "com.box.android",
            "com.bug.hookvip",
            "com.coloros.floatassistant",
            "com.coloros.video",
            "com.dropbox.android",
            "com.dynamixsoftware.printershare",
            "com.gamma.scan2",
            "com.google.android.apps.adm",
            "com.google.android.apps.authenticator2",
            "com.google.android.apps.docs",
            "com.google.android.apps.docs.editors.docs",
            "com.google.android.apps.nbu.files",
            "com.google.android.apps.paidtasks",
            "com.google.android.apps.subscriptions.red",
            "com.google.android.apps.translate",
            "com.google.android.apps.youtube.music",
            "com.google.android.calculator",
            "com.google.android.calendar",
            "com.google.android.deskclock",
            "com.google.android.dialer",
            "com.google.android.gm",
            "com.google.android.googlequicksearchbox",
            "com.google.android.packageinstaller",
            "com.google.android.projection.gearhead",
            "com.google.android.youtube",
            "com.hesung.dreo",
            "com.hiqrecorder.full",
            "com.instagram.android",
            "com.microsoft.skydrive",
            "com.oneplus.calculator",
            "com.oneplus.deskclock",
            "com.oneplus.filemanager",
            "com.oneplus.gallery",
            "com.oneplus.oshare",
            "com.oplus.apprecover",
            "com.oplus.camera",
            "com.oplus.contentportal",
            "com.oplus.eyeprotect",
            "com.oplus.games",
            "com.oplus.wirelesssettings",
            "com.oppo.quicksearchbox",
            "com.safeincloud.free",
            "com.teslacoilsw.launcher",
            "com.tplink.tether",
            "com.ttxapps.dropsync",
            "com.ttxapps.onesyncv2",
            "com.wmods.wppenhacer",
            "com.wstxda.switchai",
            "gr.nikolasspyr.integritycheck",
            "org.fdroid.fdroid",
            "org.mozilla.firefox",
            "org.skvalex.cr"));

    private GradPackages() {}

    static boolean has(String pkg) { return PKGS.contains(pkg); }
}
