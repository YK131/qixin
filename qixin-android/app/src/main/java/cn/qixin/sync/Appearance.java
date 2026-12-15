package cn.qixin.sync;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.widget.TextView;

/** Device-local visual preferences. The editor works on a separate copy until Apply. */
final class Appearance {
    static final String[] NAMES = {"湖畔绿", "樱花粉", "暮夜蓝", "暖杏色", "山雾灰"};
    static final String[] MODES = {"跟随系统", "浅色", "深色"};
    static final String[] FONTS = {"黑体", "宋体", "圆体"};
    static final int[] TONES = {0xff226650, 0xff9b3e63, 0xff315c98, 0xff914620, 0xff4a5e70};
    static final int[] LIGHTS = {0xff89ddbf, 0xffffacca, 0xffa5cbff, 0xffffbb8e, 0xffbfd3e2};
    int theme, mode, font, size, tracking, blur, opacity, radius;
    boolean motion, haptic, dark, followWidget;
    int accent, solid, ink, muted, gold, page, panel, field, soft, stroke, danger, onSolid;
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("appearance", Context.MODE_PRIVATE);
    }

    Appearance(Context c) {
        SharedPreferences p = prefs(c);
        theme = read(p, "theme", 0, 0, NAMES.length - 1);
        mode = read(p, "mode", 0, 0, 2);
        font = read(p, "font", 0, 0, 2);
        int old = c instanceof MainActivity ? ((MainActivity) c).getPreferences(0).getInt("text-scale", 100) : 100;
        size = read(p, "size", old, 90, 130);
        tracking = read(p, "tracking", 0, 0, 8);
        blur = read(p, "blur", 65, 0, 100);
        opacity = read(p, "opacity", 85, 55, 100);
        radius = read(p, "radius", 24, 0, 32);
        motion = p.getBoolean("motion", true);
        haptic = p.getBoolean("haptic", false);
        followWidget = p.getBoolean("widget", false);
        palette(c);
    }

    private static int read(SharedPreferences p, String key, int fallback, int min, int max) {
        return Math.max(min, Math.min(max, p.getInt(key, fallback)));
    }

    void save(Context c) {
        prefs(c).edit().putInt("theme", theme).putInt("mode", mode).putInt("font", font)
                .putInt("size", size).putInt("tracking", tracking).putInt("blur", blur)
                .putInt("opacity", opacity).putInt("radius", radius).putBoolean("motion", motion)
                .putBoolean("haptic", haptic).putBoolean("widget", followWidget).apply();
    }

    void reset(Context c) {
        theme = mode = font = tracking = 0;
        size = 100; blur = 65; opacity = 85; radius = 24;
        motion = true; haptic = followWidget = false;
        palette(c);
    }

    static int mix(int a, int b, int percent) {
        int x = 100 - percent;
        return Color.rgb((Color.red(a) * x + Color.red(b) * percent) / 100,
                (Color.green(a) * x + Color.green(b) * percent) / 100,
                (Color.blue(a) * x + Color.blue(b) * percent) / 100);
    }

    static int alpha(int color, int a) { return (color & 0xffffff) | (a << 24); }

    void palette(Context c) {
        int night = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        dark = mode == 2 || (mode == 0 && night == Configuration.UI_MODE_NIGHT_YES);
        int tone = TONES[theme];
        accent = dark ? LIGHTS[theme] : tone;
        solid = dark ? mix(tone, LIGHTS[theme], 80) : tone;
        onSolid = dark ? 0xff101b21 : Color.WHITE;
        page = dark ? mix(0xff090e14, tone, 12) : mix(Color.WHITE, tone, 11);
        panel = dark ? mix(0xff151a21, tone, 15) : mix(Color.WHITE, tone, 4);
        field = dark ? mix(0xff212832, tone, 17) : Color.WHITE;
        soft = dark ? mix(0xff232930, tone, 38) : mix(Color.WHITE, tone, 12);
        stroke = mix(panel, accent, dark ? 28 : 20);
        ink = dark ? mix(Color.WHITE, accent, 12) : mix(0xff12171d, tone, 30);
        muted = mix(ink, panel, dark ? 24 : 30);
        gold = dark ? 0xffffca90 : 0xff815324;
        danger = dark ? 0xffffaba3 : 0xffa63d34;
    }

    Typeface face(Context c, boolean heading) {
        if (font == 1 || font == 2)
            return c.getResources().getFont(font == 1 ? R.font.lake_song : R.font.lake_round);
        return heading ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
    }

    void text(TextView v, float sp, boolean heading) {
        v.setTextSize(sp * size / 100f);
        v.setLetterSpacing(tracking / 100f);
        v.setTypeface(face(v.getContext(), heading), heading ? Typeface.BOLD : Typeface.NORMAL);
    }

    boolean animate() { return motion && ValueAnimator.areAnimatorsEnabled(); }

    void feedback(View v) {
        if (animate()) {
            StateListAnimator states = new StateListAnimator();
            states.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_enabled}, zoom(.96f, 85));
            ObjectAnimator release = zoom(1f, 205);
            release.setInterpolator(new OvershootInterpolator(1.2f));
            states.addState(new int[]{}, release);
            v.setStateListAnimator(states);
        } else v.setStateListAnimator(null);
        if (haptic) v.setOnTouchListener((view, event) -> {
            if (view.isEnabled() && view.isPressed() && event.getActionMasked() == MotionEvent.ACTION_UP)
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            return false;
        });
    }

    private static ObjectAnimator zoom(float value, int ms) {
        ObjectAnimator animation = ObjectAnimator.ofPropertyValuesHolder((Object) null,
                PropertyValuesHolder.ofFloat(View.SCALE_X, value),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, value));
        animation.setDuration(ms);
        return animation;
    }
}
