package cn.qixin.sync;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

final class SubjectColors {
    private static final String[] NAMES = {"松绿", "湖蓝", "紫藤", "琥珀", "玫红", "青蓝", "珊瑚", "橄榄"};
    private static final int[] INK = {0xff126049, 0xff1d5597, 0xff623c9c, 0xff854a05,
            0xff9c2a55, 0xff12606e, 0xff9b3d1b, 0xff495f15};
    private static final int[] LIGHT = {0xff8eedcb, 0xffa3ceff, 0xffd6bbff, 0xffffd18c,
            0xffffacc7, 0xff8ce4eb, 0xffffb691, 0xffcfed8b};
    private static final int[] CHIP = {R.drawable.subject_green, R.drawable.subject_blue,
            R.drawable.subject_purple, R.drawable.subject_gold, R.drawable.subject_rose,
            R.drawable.subject_aqua, R.drawable.subject_peach, R.drawable.subject_olive};

    private final SharedPreferences prefs;
    private final Map<String, Integer> assigned = new HashMap<>();

    SubjectColors(Context context) {
        prefs = context.getSharedPreferences(CourseStore.activeScope(context) + "-colors", Context.MODE_PRIVATE);
    }

    // Use the entire timetable so week changes and one-off moves keep the same colors.
    void assign(List<Course> courses) {
        assigned.clear();
        TreeSet<String> automatic = new TreeSet<>();
        int[] counts = new int[NAMES.length];
        for (Course course : courses) {
            if (assigned.containsKey(course.title)) continue;
            int color = prefs.getInt(course.title, -1);
            if (color >= 0 && color < counts.length) {
                assigned.put(course.title, color);
                counts[color]++;
            } else automatic.add(course.title);
        }
        for (String title : automatic) {
            int start = Math.floorMod(title.hashCode(), counts.length);
            int best = start;
            for (int i = 1; i < counts.length; i++) {
                int candidate = (start + i) % counts.length;
                if (counts[candidate] < counts[best]) best = candidate;
            }
            assigned.put(title, best);
            counts[best]++;
        }
    }

    int index(String title) {
        Integer chosen = assigned.get(title);
        if (chosen != null) return chosen;
        int value = prefs.getInt(title, -1);
        return value >= 0 && value < NAMES.length ? value : Math.floorMod(title.hashCode(), NAMES.length);
    }

    int text(String title, boolean dark) { return (dark ? LIGHT : INK)[index(title)]; }
    int chip(String title) { return CHIP[index(title)]; }

    void choose(MainActivity app, List<Course> courses, Runnable update) {
        LinearLayout list = app.column();
        list.setPadding(app.dp(20), 0, app.dp(20), app.dp(12));
        ScrollView scroll = new ScrollView(app);
        scroll.addView(list);
        app.label(list, "点课程选颜色。同名课程和临时调课共用颜色，仅保存在本机当前账号。", 13, MainActivity.MUTED);
        java.util.Set<String> titles = new java.util.LinkedHashSet<>();
        for (Course c : courses) titles.add(c.title);
        if (titles.isEmpty()) app.label(list, "添加课程后会自动分配颜色。", 15, MainActivity.INK);
        assign(courses);
        Map<String, TextView> rows = new HashMap<>();
        Runnable repaint = () -> {
            assign(courses);
            for (String name : rows.keySet()) paint(rows.get(name), index(name));
            update.run();
        };
        for (String title : titles) {
            TextView row = swatch(app, list, title, index(title));
            rows.put(title, row);
            row.setOnClickListener(v -> {
                LinearLayout choices = app.column();
                choices.setPadding(app.dp(20), 0, app.dp(20), app.dp(8));
                ScrollView options = new ScrollView(app);
                options.addView(choices);
                AlertDialog dialog = new AlertDialog.Builder(app).setTitle(title).setView(options)
                        .setNegativeButton("取消", null).setNeutralButton("自动配色", (d, w) -> {
                            prefs.edit().remove(title).apply();
                            repaint.run();
                        }).create();
                for (int i = 0; i < NAMES.length; i++) {
                    int color = i;
                    swatch(app, choices, NAMES[i] + (i == index(title) ? "  ✓" : ""), i).setOnClickListener(choice -> {
                        prefs.edit().putInt(title, color).apply();
                        dialog.dismiss();
                        repaint.run();
                    });
                }
                dialog.show();
            });
        }
        new AlertDialog.Builder(app).setTitle("课程配色").setView(scroll).setNegativeButton("完成", null).show();
    }

    private static TextView swatch(MainActivity app, LinearLayout list, String label, int color) {
        TextView view = app.label(list, label, 15, INK[color]);
        view.setMinHeight(app.dp(46));
        view.setGravity(android.view.Gravity.CENTER_VERTICAL);
        view.setPadding(app.dp(14), app.dp(4), app.dp(14), app.dp(4));
        view.setFocusable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, app.dp(6), 0, 0);
        view.setLayoutParams(lp);
        paint(view, color);
        return view;
    }

    private static void paint(TextView view, int index) {
        view.setTextColor(INK[index]);
        view.setBackgroundResource(CHIP[index]);
    }
}
