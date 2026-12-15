package cn.qixin.sync;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.graphics.drawable.StateListDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.TypefaceSpan;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

final class WidgetStyle {
    private static final String[] NAMES = {"湖畔绿", "暮夜蓝", "暖杏色"};
    private static final int[][] BACKGROUNDS = {
            {R.drawable.course_glass_square, R.drawable.course_glass_soft, R.drawable.course_glass},
            {R.drawable.course_night_square, R.drawable.course_night_soft, R.drawable.course_night},
            {R.drawable.course_apricot_square, R.drawable.course_apricot_soft, R.drawable.course_apricot}
    };
    private static final String[] FAMILIES = {"sans-serif", "serif", "monospace"};
    final int corner, font, face;
    final boolean exams, dark;
    static final int[] FOCUS = {R.drawable.course_focus, R.drawable.course_focus_pink,
            R.drawable.course_focus_blue, R.drawable.course_focus_apricot, R.drawable.course_focus_grey};
    private static final int[] BADGE = {R.drawable.course_badge, R.drawable.course_badge_pink,
            R.drawable.course_badge_blue, R.drawable.course_badge_apricot, R.drawable.course_badge_grey};
    final int tint, focus, badge, badgeInk;
    final SubjectColors colors;
    final int theme, opacity, ink, secondary, accent, background;

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("course-widget-style", Context.MODE_PRIVATE);
    }

    WidgetStyle(Context context) {
        SharedPreferences prefs = prefs(context);
        theme = Math.max(0, Math.min(NAMES.length - 1, prefs.getInt("theme", 0)));
        opacity = Math.max(0, Math.min(100, prefs.getInt("opacity", 100)));
        corner = Math.max(0, Math.min(2, prefs.getInt("corner", 2)));
        font = Math.max(0, Math.min(2, prefs.getInt("font", 1)));
        face = Math.max(0, Math.min(FAMILIES.length - 1, prefs.getInt("face", 0)));
        exams = prefs.getBoolean("exams", true);
        colors = new SubjectColors(context);
        Appearance shared = new Appearance(context);
        int palette = shared.followWidget ? shared.theme : 0;
        focus = FOCUS[palette];
        badge = BADGE[palette];
        badgeInk = Appearance.TONES[palette];
        dark = shared.followWidget ? shared.dark : theme == 1;
        background = BACKGROUNDS[shared.followWidget ? (dark ? 1 : 0) : theme][corner];
        tint = shared.followWidget ? Appearance.alpha(Appearance.mix(shared.panel, shared.accent, 7), 224) : 0;
        ink = shared.followWidget ? shared.ink : theme == 1 ? 0xfff3f8ff : theme == 2 ? 0xff4a291c : 0xff18352d;
        secondary = shared.followWidget ? shared.muted : theme == 1 ? 0xffc4d8ed : theme == 2 ? 0xff7d5035 : 0xff48695f;
        accent = shared.followWidget ? shared.accent : theme == 1 ? 0xffabe5ff : theme == 2 ? 0xff91411c : 0xff21654e;
    }

    CharSequence styled(String text) {
        if (face == 0 || text.isEmpty()) return text;
        SpannableString styled = new SpannableString(text);
        styled.setSpan(new TypefaceSpan(FAMILIES[face]), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return styled;
    }

    float scale() { return scale(font); }
    private static float scale(int index) { return index == 0 ? 0.9f : index == 2 ? 1.15f : 1f; }

    static RadioGroup choices(MainActivity app, LinearLayout body, String title, String[] labels, int initial) {
        app.label(body, title, 14, app.look.muted).setTypeface(LakeUi.MEDIUM);
        RadioGroup group = new RadioGroup(app);
        boolean stacked = app.getResources().getConfiguration().screenWidthDp
                / app.getResources().getConfiguration().fontScale < 280;
        group.setOrientation(stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        group.setBackground(app.background(app.look.soft, 16));
        group.setPadding(app.dp(3), app.dp(3), app.dp(3), app.dp(3));
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1, -2);
        bounds.bottomMargin = app.dp(6);
        body.addView(group, bounds);
        for (int i = 0; i < labels.length; i++) {
            RadioButton button = new RadioButton(app);
            button.setText(labels[i]);
            button.setId(android.view.View.generateViewId());
            button.setButtonDrawable(null);
            button.setGravity(Gravity.CENTER);
            button.setMinHeight(app.dp(46));
            button.setTextSize(14);
            button.setTypeface(LakeUi.MEDIUM);
            button.setPadding(app.dp(2), app.dp(6), app.dp(2), app.dp(6));
            int[] checked = {android.R.attr.state_checked};
            StateListDrawable background = new StateListDrawable();
            background.addState(checked, LakeUi.tile(app, app.look.field, app.look.stroke, 13));
            background.addState(new int[]{android.R.attr.state_pressed}, app.background(app.look.stroke, 13));
            button.setBackground(background);
            button.setTextColor(new ColorStateList(new int[][]{checked, {}},
                    new int[]{app.look.accent, app.look.muted}));
            group.addView(button, stacked ? new RadioGroup.LayoutParams(-1, -2) : new RadioGroup.LayoutParams(0, -2, 1));
            if (initial == i) button.setChecked(true);
        }
        return group;
    }

    private static int selected(RadioGroup group) {
        return group.indexOfChild(group.findViewById(group.getCheckedRadioButtonId()));
    }

    static void settings(MainActivity app) {
        WidgetStyle current = new WidgetStyle(app);
        LinearLayout body = app.column();
        body.setPadding(app.dp(20), 0, app.dp(20), app.dp(12));
        ScrollView scroll = new ScrollView(app);
        scroll.addView(body);
        TextView sample = app.label(body, "高等数学\n08:00 – 09:35  ·  教学楼 201", 16, current.ink);
        sample.setPadding(app.dp(18), app.dp(14), app.dp(18), app.dp(14));
        app.label(body, app.look.followWidget ? "已跟随应用配色。关闭跟随后，将使用下方独立主题。" :
                "外观应用于本机全部课表组件。", 13, app.look.muted);
        RadioGroup themes = choices(app, body, "主题", NAMES, current.theme);
        RadioGroup corners = choices(app, body, "圆角", new String[]{"直角", "小圆角", "大圆角"}, current.corner);
        RadioGroup fonts = choices(app, body, "字号", new String[]{"小", "标准", "大"}, current.font);
        RadioGroup faces = choices(app, body, "字体", new String[]{"系统", "衬线", "等宽"}, current.face);
        CheckBox exams = new CheckBox(app);
        exams.setText("桌面显示考试名称和倒计时");
        exams.setChecked(current.exams);
        body.addView(exams);
        TextView value = app.label(body, "", 15, app.look.ink);
        SeekBar opacity = new SeekBar(app);
        body.addView(opacity, new LinearLayout.LayoutParams(-1, app.dp(48)));
        opacity.setMax(100);
        opacity.setProgress(current.opacity);
        Runnable preview = () -> {
            int index = selected(themes);
            if (index < 0) return;
            value.setText("背景不透明度  " + opacity.getProgress() + "%");
            sample.setBackgroundResource(BACKGROUNDS[index][selected(corners)]);
            sample.setTypeface(Typeface.create(FAMILIES[selected(faces)], Typeface.NORMAL));
            sample.setTextSize(16 * scale(selected(fonts)));
            sample.getBackground().mutate().setAlpha(255 * opacity.getProgress() / 100);
            sample.setTextColor(index == 1 ? 0xfff3f8ff : index == 2 ? 0xff4a291c : 0xff18352d);
        };
        themes.setOnCheckedChangeListener((group, id) -> preview.run());
        corners.setOnCheckedChangeListener((group, id) -> preview.run());
        faces.setOnCheckedChangeListener((group, id) -> preview.run());
        fonts.setOnCheckedChangeListener((group, id) -> preview.run());
        opacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int n, boolean user) { preview.run(); }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        preview.run();
        new LakeDialog.Builder(app).setTitle("小组件外观").setView(scroll)
                .setNegativeButton("取消", null).setNeutralButton("恢复默认", (d, w) -> {
                    prefs(app).edit().clear().apply();
                    CourseWidget.refresh(app);
                }).setPositiveButton("应用", (d, w) -> {
                    int index = selected(themes);
                    prefs(app).edit().putInt("theme", index).putInt("opacity", opacity.getProgress())
                            .putInt("font", selected(fonts)).putInt("corner", selected(corners))
                            .putInt("face", selected(faces)).putBoolean("exams", exams.isChecked()).apply();
                    CourseWidget.refresh(app);
                }).show();
    }
}
