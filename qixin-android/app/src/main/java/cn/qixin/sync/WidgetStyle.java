package cn.qixin.sync;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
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
    final boolean exams;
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
        background = BACKGROUNDS[theme][corner];
        ink = theme == 1 ? 0xfff3f8ff : theme == 2 ? 0xff4a291c : 0xff18352d;
        secondary = theme == 1 ? 0xffc4d8ed : theme == 2 ? 0xff7d5035 : 0xff48695f;
        accent = theme == 1 ? 0xffabe5ff : theme == 2 ? 0xff91411c : 0xff21654e;
    }

    CharSequence styled(String text) {
        if (face == 0 || text.isEmpty()) return text;
        SpannableString styled = new SpannableString(text);
        styled.setSpan(new TypefaceSpan(FAMILIES[face]), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return styled;
    }

    float scale() { return scale(font); }
    private static float scale(int index) { return index == 0 ? 0.9f : index == 2 ? 1.15f : 1f; }

    private static RadioGroup choices(MainActivity app, LinearLayout body, String title, String[] labels, int initial) {
        app.label(body, title, 14, MainActivity.INK);
        RadioGroup group = new RadioGroup(app);
        group.setOrientation(LinearLayout.HORIZONTAL);
        body.addView(group);
        for (int i = 0; i < labels.length; i++) {
            RadioButton button = new RadioButton(app);
            button.setText(labels[i]);
            button.setId(android.view.View.generateViewId());
            group.addView(button, new RadioGroup.LayoutParams(0, -2, 1));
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
        app.label(body, "外观应用于本机全部课表组件。拉宽后点「周」看整周，点「考」看最近考试。", 13, MainActivity.MUTED);
        RadioGroup themes = new RadioGroup(app);
        body.addView(themes);
        for (int i = 0; i < NAMES.length; i++) {
            RadioButton choice = new RadioButton(app);
            choice.setText(NAMES[i]);
            choice.setId(android.view.View.generateViewId());
            choice.setMinHeight(app.dp(44));
            themes.addView(choice);
            if (i == current.theme) choice.setChecked(true);
        }
        RadioGroup corners = choices(app, body, "圆角", new String[]{"直角", "小圆角", "大圆角"}, current.corner);
        RadioGroup fonts = choices(app, body, "字号", new String[]{"小", "标准", "大"}, current.font);
        RadioGroup faces = choices(app, body, "字体", new String[]{"系统", "衬线", "等宽"}, current.face);
        CheckBox exams = new CheckBox(app);
        exams.setText("桌面显示考试名称和倒计时");
        exams.setChecked(current.exams);
        body.addView(exams);
        TextView value = app.label(body, "", 15, MainActivity.INK);
        SeekBar opacity = new SeekBar(app);
        body.addView(opacity, new LinearLayout.LayoutParams(-1, app.dp(48)));
        opacity.setMax(100);
        opacity.setProgress(current.opacity);
        TextView sample = app.label(body, "高等数学\n08:00 – 09:35  ·  教学楼 201", 16, current.ink);
        sample.setPadding(app.dp(18), app.dp(16), app.dp(18), app.dp(16));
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
        new AlertDialog.Builder(app).setTitle("小组件外观").setView(scroll)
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
