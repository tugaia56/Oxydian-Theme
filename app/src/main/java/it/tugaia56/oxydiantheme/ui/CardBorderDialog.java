package it.tugaia56.oxydiantheme.ui;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.function.IntConsumer;

import it.tugaia56.oxydiantheme.R;
import it.tugaia56.oxydiantheme.utils.CardBorder;
import it.tugaia56.oxydiantheme.utils.ThemePrefs;

/** Scelta del bordo delle card: con bordo, o senza bordo in tre tinte, ognuna con un campione accanto. */
final class CardBorderDialog {

    private CardBorderDialog() {}

    private static final int[] LABELS = {R.string.cardborder_on, R.string.cardborder_dark, R.string.cardborder_mid, R.string.cardborder_light};

    static int label(int mode) { return LABELS[mode]; }

    static void show(Activity act, IntConsumer onChoose) {
        final float dp = act.getResources().getDisplayMetrics().density;
        final int accent = ThemePrefs.accentColor();
        Integer bgc = SystemColorsDialog.currentBg(act);
        final int bg = 0xFF000000 | (bgc != null ? bgc : 0x1B2029);
        final int current = CardBorder.mode();

        LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding((int) (12 * dp), (int) (8 * dp), (int) (12 * dp), (int) (4 * dp));
        final AlertDialog[] ref = new AlertDialog[1];
        for (int i = 0; i < LABELS.length; i++) {
            final int mode = i;
            LinearLayout row = new LinearLayout(act);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding((int) (8 * dp), (int) (10 * dp), (int) (8 * dp), (int) (10 * dp));
            RadioButton rb = new RadioButton(act);
            rb.setChecked(mode == current);
            rb.setClickable(false);
            rb.setButtonTintList(ColorStateList.valueOf(accent));
            row.addView(rb);
            TextView tv = new TextView(act);
            tv.setText(LABELS[mode]);
            tv.setTextSize(16);
            tv.setTextColor(0xFFFFFFFF);
            row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            GradientDrawable card = new GradientDrawable();
            card.setCornerRadius(10 * dp);
            if (mode == 0) {
                card.setColor(bg);
                card.setStroke(Math.max(1, (int) (1.5f * dp)), accent);
            } else {
                int id = Resources.getSystem().getIdentifier(CardBorder.fillName(mode), "color", "android");
                card.setColor(act.getResources().getColor(id, null));
            }
            View sample = new View(act);
            sample.setBackground(card);
            row.addView(sample, new LinearLayout.LayoutParams((int) (72 * dp), (int) (34 * dp)));

            row.setOnClickListener(v -> {
                if (ref[0] != null) ref[0].dismiss();
                onChoose.accept(mode);
            });
            list.addView(row);
        }
        AlertDialog d = new MaterialAlertDialogBuilder(act)
                .setTitle(R.string.card_cardborder)
                .setView(list)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        Dialogs.style(act, d);
        // lo sfondo della finestra e' quello del Theme: i campioni si vedono come saranno le card
        ref[0] = d;
        d.show();
        android.widget.Button neg = d.getButton(AlertDialog.BUTTON_NEGATIVE);
        if (neg != null) neg.setTextColor(accent);
    }
}
