package cn.qixin.sync;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.TextView;

final class LakeUi {
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final int[] ENABLED = {android.R.attr.state_enabled};
    private static final int[] ANY = {};
    private LakeUi() {}

    static GradientDrawable tile(MainActivity app, int fill, int stroke, int radius) {
        GradientDrawable shape = app.background(fill, radius);
        if (stroke != 0) shape.setStroke(Math.max(1, app.dp(1)), stroke);
        return shape;
    }

    static RippleDrawable ripple(MainActivity app, int fill, int stroke, boolean solid) {
        return new RippleDrawable(ColorStateList.valueOf(solid ? 0x33ffffff : 0x19236652),
                tile(app, fill, stroke, 15), null);
    }

    static void input(MainActivity app, EditText entry) {
        boolean multi = (entry.getInputType() & android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
        entry.setTextColor(app.look.ink);
        entry.setHintTextColor(app.look.muted);
        app.look.text(entry, 16, false);
        entry.setHighlightColor(Appearance.alpha(app.look.accent, 70));
        entry.setGravity(Gravity.START | (multi ? Gravity.TOP : Gravity.CENTER_VERTICAL));
        entry.setBackgroundTintList(null);
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, tile(app, app.look.field, app.look.accent, 14));
        states.addState(ANY, tile(app, app.look.field, app.look.stroke, 14));
        entry.setBackground(states);
        entry.setMinHeight(Math.max(entry.getMinHeight(), app.dp(50)));
        entry.setPadding(app.dp(14), app.dp(11), app.dp(14), app.dp(11));
        entry.setLineSpacing(app.dp(2), 1f);
    }

    static void button(MainActivity app, Button b, boolean primary, boolean danger) {
        int ink = danger ? app.look.danger : app.look.accent;
        int fill = primary ? (danger ? app.look.danger : app.look.solid)
                : danger ? Appearance.mix(app.look.panel, app.look.danger, 12) : app.look.soft;
        b.setBackgroundTintList(null);
        app.look.feedback(b);
        b.setAllCaps(false);
        app.look.text(b, 15, false);
        if (app.look.font == 0) b.setTypeface(MEDIUM);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(app.dp(48));
        b.setGravity(Gravity.CENTER);
        b.setBackground(ripple(app, fill, 0, primary));
        b.setPadding(app.dp(6), app.dp(9), app.dp(6), app.dp(9));
        b.setTextColor(new ColorStateList(new int[][]{ENABLED, ANY},
                new int[]{primary ? app.look.onSolid : ink, app.look.muted}));
    }

    static void option(MainActivity app, TextView row, boolean selected) {
        row.setTextColor(selected ? app.look.accent : app.look.ink);
        app.look.text(row, 16, selected);
        row.setLineSpacing(app.dp(2), 1f);
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setMinHeight(app.dp(52));
        row.setPadding(app.dp(16), app.dp(12), app.dp(14), app.dp(12));
        row.setCompoundDrawablePadding(app.dp(8));
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, selected ? R.drawable.lake_check : R.drawable.lake_arrow, 0);
        row.setBackground(ripple(app, selected ? app.look.soft : app.look.field, selected ? app.look.accent : app.look.stroke, false));
    }

    // Only walk the supplied form. Never restyle the platform picker or list internals.
    static void form(MainActivity app, View view) {
        if (view instanceof ListView) return;
        if (view instanceof android.widget.SeekBar) {
            android.widget.SeekBar bar = (android.widget.SeekBar) view;
            bar.setProgressTintList(ColorStateList.valueOf(app.look.accent));
            bar.setProgressBackgroundTintList(ColorStateList.valueOf(app.look.stroke));
            bar.setThumbTintList(ColorStateList.valueOf(app.look.accent));
            return;
        }
        if (view instanceof RadioButton) return;
        if (view instanceof CompoundButton) {
            CompoundButton check = (CompoundButton) view;
            check.setTextColor(app.look.ink);
            check.setMinHeight(app.dp(48));
            app.look.text(check, 15, false);
            ColorStateList checked = new ColorStateList(new int[][]{{android.R.attr.state_checked}, ANY},
                    new int[]{app.look.accent, app.look.muted});
            check.setButtonTintList(checked);
            if (check instanceof android.widget.Switch) {
                android.widget.Switch toggle = (android.widget.Switch) check;
                toggle.setThumbTintList(checked);
                toggle.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, ANY},
                        new int[]{Appearance.alpha(app.look.accent, 100), app.look.stroke}));
            }
            check.setLineSpacing(app.dp(2), 1f);
        } else if (view instanceof Button) {
            Button b = (Button) view;
            boolean primary = Boolean.TRUE.equals(b.getTag(R.id.panel_primary));
            button(app, b, primary, b.getCurrentTextColor() == 0xffa7463b);
            ViewGroup.LayoutParams lp = b.getLayoutParams();
            if (lp != null) lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            if (lp instanceof LinearLayout.LayoutParams && b.getParent() instanceof LinearLayout) {
                LinearLayout row = (LinearLayout) b.getParent();
                if (row.getOrientation() == LinearLayout.HORIZONTAL)
                    ((LinearLayout.LayoutParams) lp).rightMargin = row.indexOfChild(b) == row.getChildCount() - 1 ? 0 : app.dp(8);
            }
        } else if (view instanceof TextView && !(view instanceof EditText)) {
            TextView text = (TextView) view;
            text.setLineSpacing(app.dp(2), 1.08f);
            if (text.isClickable() && text.getBackground() == null && !text.isTextSelectable()) {
                option(app, text, false);
                if (text.getLayoutParams() instanceof LinearLayout.LayoutParams)
                    ((LinearLayout.LayoutParams) text.getLayoutParams()).bottomMargin = app.dp(6);
            }
        } else if (view instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) view;
            for (int i = 0; i < parent.getChildCount(); i++) form(app, parent.getChildAt(i));
        }
    }
}
