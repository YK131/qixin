package cn.qixin.sync;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.widget.Button;

/** Retain platform keyboard, locale and accessibility handling for both pickers. */
final class LakePickers {
    private LakePickers() {}

    private static void style(AlertDialog dialog, MainActivity app) {
        if (!app.look.animate()) dialog.getWindow().setWindowAnimations(0);
        dialog.getWindow().setBackgroundDrawable(app.background(app.look.panel, app.look.radius));
        dialog.getWindow().getDecorView().setClipToOutline(true);
        for (int id : new int[]{AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_POSITIVE}) {
            Button button = dialog.getButton(id);
            if (button == null) continue;
            LakeUi.button(app, button, id == AlertDialog.BUTTON_POSITIVE, false);
            button.setBackground(new android.graphics.drawable.InsetDrawable(button.getBackground(),
                    app.dp(4), app.dp(2), app.dp(4), app.dp(2)));
            button.setPadding(app.dp(20), app.dp(6), app.dp(20), app.dp(6));
        }
    }

    static final class Date extends DatePickerDialog {
        private final MainActivity app;
        Date(MainActivity app, OnDateSetListener listener, int year, int month, int day) {
            super(app, app.look.dark ? R.style.LakePickerDark : R.style.LakePicker, listener, year, month, day);
            this.app = app;
        }
        @Override public void onStart() { super.onStart(); style(this, app); }
    }

    static final class Time extends TimePickerDialog {
        private final MainActivity app;
        Time(MainActivity app, OnTimeSetListener listener, int hour, int minute, boolean use24Hour) {
            super(app, app.look.dark ? R.style.LakePickerDark : R.style.LakePicker, listener, hour, minute, use24Hour);
            this.app = app;
        }
        @Override public void onStart() { super.onStart(); style(this, app); }
    }
}
