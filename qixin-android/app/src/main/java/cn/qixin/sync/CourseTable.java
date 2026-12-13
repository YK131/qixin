package cn.qixin.sync;

import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

final class CourseTable {
    private static final String[] DAYS = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private final MainActivity app;
    private final SharedPreferences storage;
    private final List<Course> courses = new ArrayList<>();
    private int selectedDay;
    private LinearLayout card;

    private static final class Course {
        final int day;
        final LocalTime start;
        final LocalTime end;
        final String title;
        final String room;

        Course(int day, LocalTime start, LocalTime end, String title, String room) {
            this.day = day;
            this.start = start;
            this.end = end;
            this.title = title;
            this.room = room;
        }

        String time() { return start.format(CLOCK) + " – " + end.format(CLOCK); }

        LocalDateTime next(LocalDateTime now) {
            int offset = Math.floorMod(day - now.getDayOfWeek().getValue(), 7);
            LocalDateTime at = now.toLocalDate().plusDays(offset).atTime(start);
            return at.isBefore(now) ? at.plusWeeks(1) : at;
        }
    }

    CourseTable(MainActivity app) {
        this.app = app;
        storage = app.getSharedPreferences("qixin-timetable", Context.MODE_PRIVATE);
        try {
            JSONArray saved = new JSONArray(storage.getString("weekly", "[]"));
            for (int i = 0; i < saved.length(); i++) {
                JSONObject row = saved.optJSONObject(i);
                if (row == null) continue;
                try {
                    int day = row.getInt("day");
                    LocalTime start = LocalTime.parse(row.getString("start"));
                    LocalTime end = LocalTime.parse(row.getString("end"));
                    if (day >= 1 && day <= 7 && end.isAfter(start)) {
                        courses.add(new Course(day, start, end, row.getString("title"), row.optString("room")));
                    }
                } catch (JSONException | java.time.DateTimeException ignored) { }
            }
        } catch (JSONException ignored) { }
    }

    void show(LinearLayout page) {
        card = app.card(page, 139);
        refresh();
    }

    void detach() { card = null; }

    void refresh() {
        if (card == null || card.getParent() != app.page()) return;
        card.removeAllViews();
        LocalDateTime now = LocalDateTime.now();
        int today = now.getDayOfWeek().getValue();
        int day = selectedDay == 0 ? today : selectedDay;
        Course next = null;
        LocalDateTime soonest = LocalDateTime.MAX;
        boolean[] occupied = new boolean[7];
        for (Course course : courses) {
            occupied[course.day - 1] = true;
            LocalDateTime at = course.next(now);
            if (at.isBefore(soonest)) {
                next = course;
                soonest = at;
            }
        }
        app.homeHeading(card, "下一节课", "＋ 添加课程", () -> edit(null, day));
        if (next == null) {
            app.label(card, "还没有安排课程", 21, MainActivity.INK).setTypeface(Typeface.DEFAULT_BOLD);
            app.label(card, "添加课程后，在这里查看上课时间和教室。", 13, MainActivity.MUTED);
        } else {
            Course target = next;
            LocalDate date = soonest.toLocalDate();
            String when = date.equals(now.toLocalDate()) ? "今天" : date.equals(now.toLocalDate().plusDays(1))
                    ? "明天" : date.format(DateTimeFormatter.ofPattern("M月d日 E", Locale.CHINA));
            LinearLayout hero = app.column();
            card.addView(hero, new LinearLayout.LayoutParams(-1, -2));
            app.label(hero, next.title, 23, MainActivity.INK).setTypeface(Typeface.DEFAULT_BOLD);
            app.label(hero, when + "  " + next.time() + (next.room.isEmpty() ? "" : "  ·  " + next.room),
                    14, MainActivity.ACCENT);
            hero.setOnClickListener(view -> edit(target, target.day));
            hero.setFocusable(true);
        }

        View divider = new View(app);
        divider.setBackgroundColor(0x1854635e);
        LinearLayout.LayoutParams rule = new LinearLayout.LayoutParams(-1, app.dp(1));
        rule.setMargins(0, app.dp(10), 0, app.dp(6));
        card.addView(divider, rule);
        LinearLayout bar = app.row(card);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = app.label(bar, "课程表", 15, MainActivity.INK);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        app.label(bar, "每周重复 · 仅本机", 12, MainActivity.MUTED);
        LinearLayout strip = app.row(card);
        LocalDate monday = now.toLocalDate().minusDays(today - 1);
        for (int i = 1; i <= 7; i++) {
            int weekday = i;
            boolean selected = i == day;
            LocalDate date = monday.plusDays(i - 1);
            LinearLayout cell = app.column();
            cell.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -2, 1);
            size.setMargins(app.dp(1), app.dp(3), app.dp(1), app.dp(4));
            strip.addView(cell, size);
            cell.setMinimumHeight(app.dp(60));
            cell.setBackground(app.background(selected ? MainActivity.ACCENT :
                    i == today ? 0xffe3efe8 : Color.TRANSPARENT, 15));
            int ink = selected ? Color.WHITE : MainActivity.INK;
            TextView name = app.label(cell, i == today ? "今" : DAYS[i - 1].substring(1), 12,
                    selected ? 0xffd9eee4 : MainActivity.MUTED);
            name.setGravity(Gravity.CENTER);
            name.setPadding(0, app.dp(4), 0, 0);
            TextView number = app.label(cell, String.valueOf(date.getDayOfMonth()), 16, ink);
            number.setGravity(Gravity.CENTER);
            number.setPadding(0, app.dp(1), 0, app.dp(3));
            number.setTypeface(Typeface.DEFAULT_BOLD);
            View dot = new View(app);
            dot.setBackground(app.background(occupied[i - 1] ? (selected ? Color.WHITE : MainActivity.ACCENT)
                    : Color.TRANSPARENT, 3));
            cell.addView(dot, new LinearLayout.LayoutParams(app.dp(4), app.dp(4)));
            cell.setContentDescription(DAYS[i - 1] + " " + date + (occupied[i - 1] ? " 有课" : " 无课"));
            cell.setSelected(selected);
            cell.setFocusable(true);
            cell.setOnClickListener(v -> { selectedDay = weekday == today ? 0 : weekday; refresh(); });
        }
        if (!occupied[day - 1] && !courses.isEmpty()) {
            app.label(card, (day == today ? "今天" : DAYS[day - 1]) + "没有课", 14, MainActivity.MUTED);
        }
        for (Course course : courses) {
            if (course.day != day) continue;
            boolean current = day == today && !now.toLocalTime().isBefore(course.start)
                    && now.toLocalTime().isBefore(course.end);
            LinearLayout line = app.row(card);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setMinimumHeight(app.dp(48));
            TextView times = app.label(line, course.start.format(CLOCK) + "\n" + course.end.format(CLOCK),
                    12, MainActivity.ACCENT);
            times.setLayoutParams(new LinearLayout.LayoutParams(app.dp(56), -2));
            LinearLayout detail = app.column();
            line.addView(detail, new LinearLayout.LayoutParams(0, -2, 1));
            TextView name = app.label(detail, course.title, 16, MainActivity.INK);
            if (!course.room.isEmpty()) {
                name.setPadding(0, app.dp(5), 0, 0);
                app.label(detail, course.room, 13, MainActivity.MUTED).setPadding(0, 0, 0, app.dp(5));
            }
            app.label(line, current ? "上课中" : "›", current ? 13 : 20, MainActivity.ACCENT);
            line.setFocusable(true);
            line.setOnClickListener(view -> edit(course, course.day));
        }
    }

    private void save() {
        courses.sort(Comparator.comparingInt((Course c) -> c.day).thenComparing(c -> c.start));
        JSONArray rows = new JSONArray();
        for (Course course : courses) {
            try {
                rows.put(new JSONObject().put("title", course.title).put("room", course.room)
                        .put("day", course.day).put("start", course.start.toString()).put("end", course.end.toString()));
            } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        }
        storage.edit().putString("weekly", rows.toString()).apply();
        refresh();
    }

    private void edit(Course original, int initialDay) {
        LinearLayout form = app.column();
        form.setPadding(app.dp(20), app.dp(6), app.dp(20), app.dp(10));
        ScrollView scroll = new ScrollView(app);
        scroll.addView(form);
        EditText name = app.field(form, "课程名称", original == null ? "" : original.title, InputType.TYPE_CLASS_TEXT, false);
        EditText room = app.field(form, "教室（选填）", original == null ? "" : original.room, InputType.TYPE_CLASS_TEXT, false);
        int[] day = {initialDay};
        Button weekday = app.button(form, "每" + DAYS[initialDay - 1], () -> {}, false);
        weekday.setOnClickListener(v -> new AlertDialog.Builder(app).setTitle("上课日")
                .setItems(DAYS, (dialog, index) -> {
                    day[0] = index + 1;
                    weekday.setText("每" + DAYS[index]);
                }).show());
        LocalTime[] times = original == null ? new LocalTime[]{LocalTime.of(8, 0), LocalTime.of(9, 35)}
                : new LocalTime[]{original.start, original.end};
        LinearLayout controls = app.row(form);
        timeButton(controls, "开始", times, 0);
        timeButton(controls, "结束", times, 1);
        TextView error = app.label(form, "", 13, 0xff983a32);
        error.setVisibility(View.GONE);
        AlertDialog.Builder builder = new AlertDialog.Builder(app)
                .setTitle(original == null ? "添加课程" : "编辑课程").setView(scroll)
                .setNegativeButton("取消", null).setPositiveButton("保存", null);
        if (original != null) builder.setNeutralButton("删除", null);
        AlertDialog dialog = builder.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String title = MainActivity.value(name).trim();
            if (title.isEmpty()) { name.setError("请填写课程名称"); return; }
            if (!times[1].isAfter(times[0])) {
                error.setText("结束时间需要晚于开始时间");
                error.setVisibility(View.VISIBLE);
                return;
            }
            if (original != null) courses.remove(original);
            courses.add(new Course(day[0], times[0], times[1], title, MainActivity.value(room).trim()));
            selectedDay = day[0] == LocalDate.now().getDayOfWeek().getValue() ? 0 : day[0];
            save();
            dialog.dismiss();
        });
        if (original != null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v ->
                new AlertDialog.Builder(app).setTitle("删除每周的这节课？").setMessage(original.title)
                        .setNegativeButton("取消", null).setPositiveButton("删除", (alert, which) -> {
                            courses.remove(original);
                            save();
                            dialog.dismiss();
                        }).show());
    }

    private void timeButton(LinearLayout controls, String title, LocalTime[] times, int index) {
        Button button = app.button(controls, title + " " + times[index].format(CLOCK), () -> {}, false);
        button.setOnClickListener(v -> new TimePickerDialog(app, (picker, hour, minute) -> {
            times[index] = LocalTime.of(hour, minute);
            button.setText(title + " " + times[index].format(CLOCK));
        }, times[index].getHour(), times[index].getMinute(), true).show());
    }
}
