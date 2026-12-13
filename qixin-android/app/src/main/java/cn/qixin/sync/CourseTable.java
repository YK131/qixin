package cn.qixin.sync;

import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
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
import java.util.HashSet;
import java.util.function.Consumer;

import static cn.qixin.sync.Course.*;

final class CourseTable {
    private final MainActivity app;
    private final CourseStore storage;
    final CourseImport importer;
    private List<Course> courses = new ArrayList<>();
    private LocalDate anchor;
    private int selectedDay, weekOffset;
    private LinearLayout card;
    private boolean readable;

    CourseTable(MainActivity app, AiChat chat) {
        this.app = app;
        importer = new CourseImport(app, this, chat);
        storage = new CourseStore(app, app.serverOrigin(), app.person());
        reload();
    }

    private void reload() {
        anchor = storage.monday();
        try {
            courses = storage.courses();
            readable = true;
        } catch (JSONException | RuntimeException invalid) {
            readable = false;
            toast("本机课表读取失败，已保留原数据");
        }
        CourseAlarm.schedule(app);
        CourseWidget.refresh(app);
        refresh();
    }

    void toast(String message) { Toast.makeText(app, message, Toast.LENGTH_LONG).show(); }

    JSONObject pending() { return storage.pending(); }

    boolean consume(JSONObject row, boolean acknowledged) {
        if (!CourseStore.ID.equals(row.optString("id")) || !"note".equals(row.optString("kind"))) return false;
        if (storage.replaceFromCloud(row, acknowledged)) reload();
        else refresh();
        return true;
    }

    void selectDate(LocalDate date) {
        LocalDate today = LocalDate.now();
        selectedDay = date.equals(today) ? 0 : date.getDayOfWeek().getValue();
        weekOffset = week(anchor, date) - week(anchor, today);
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
        LocalDate monday = Course.monday(now.toLocalDate()).plusWeeks(weekOffset);
        int week = Course.week(anchor, monday);
        Course next = null;
        LocalDateTime soonest = LocalDateTime.MAX;
        boolean[] occupied = new boolean[7];
        for (Course course : courses) {
            if (course.active(week)) occupied[course.day - 1] = true;
            LocalDateTime at = course.next(anchor, now);
            if (at != null && at.isBefore(soonest)) {
                next = course;
                soonest = at;
            }
        }
        app.homeHeading(card, "下一节课", "＋ 添加课程", () -> edit(null, day));
        if (next == null) {
            app.label(card, courses.isEmpty() ? "还没有安排课程" : "暂无后续课程", 21, MainActivity.INK).setTypeface(Typeface.DEFAULT_BOLD);
            app.label(card, courses.isEmpty() ? "手动添加，或从课表截图导入。" : "可在课表设置中查看全部课程和学期日期。", 13, MainActivity.MUTED);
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
        action(bar, "截图导入", importer::pick);
        action(bar, storage.status() + " · 设置", this::settings);
        LinearLayout navigation = app.row(card);
        navigation.setGravity(Gravity.CENTER_VERTICAL);
        action(navigation, "‹ 上周", () -> { if (weekOffset > -520) weekOffset--; refresh(); });
        String summary = week < 1 ? "开学前" : "第 " + week + " 周 · " + (week % 2 == 1 ? "单周" : "双周");
        TextView period = action(navigation, summary + (weekOffset == 0 ? "" : "  回今天"), () -> {
            selectedDay = weekOffset = 0;
            refresh();
        });
        period.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        action(navigation, "下周 ›", () -> { if (weekOffset < 520) weekOffset++; refresh(); });
        if (storage.conflict()) action(card, "云端和本机课表不同，点此选择版本", this::resolve);
        else if (storage.cloud && courses.isEmpty() && hasLocal()) action(card, "合并本机课表到当前账号", this::migrate);
        if (courses.stream().anyMatch(c -> c.lead >= 0) && !CourseAlarm.notifications(app))
            action(card, "课程通知未开启 · 去设置", this::notificationSettings);
        LinearLayout strip = app.row(card);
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
                    i == today && weekOffset == 0 ? 0xffe3efe8 : Color.TRANSPARENT, 15));
            int ink = selected ? Color.WHITE : MainActivity.INK;
            TextView name = app.label(cell, i == today && weekOffset == 0 ? "今" : DAYS[i - 1].substring(1), 12,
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
            cell.setOnClickListener(v -> { selectedDay = weekday == today && weekOffset == 0 ? 0 : weekday; refresh(); });
        }
        if (!occupied[day - 1] && !courses.isEmpty()) {
            app.label(card, (day == today && weekOffset == 0 ? "今天" : DAYS[day - 1]) + "没有课", 14, MainActivity.MUTED);
        }
        for (Course course : courses) {
            if (course.day != day || !course.active(week)) continue;
            boolean current = weekOffset == 0 && day == today && !now.toLocalTime().isBefore(course.start)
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
            name.setPadding(0, app.dp(5), 0, 0);
            app.label(detail, (course.room.isEmpty() ? "" : course.room + " · ") + course.pattern()
                    + (course.lead < 0 ? "" : " · " + Course.reminder(course.lead)), 12, MainActivity.MUTED)
                    .setPadding(0, 0, 0, app.dp(5));
            app.label(line, current ? "上课中" : "›", current ? 13 : 20, MainActivity.ACCENT);
            line.setFocusable(true);
            line.setOnClickListener(view -> edit(course, course.day));
        }
    }

    private TextView action(LinearLayout row, String title, Runnable task) {
        TextView button = app.label(row, title, 13, MainActivity.ACCENT);
        button.setPadding(app.dp(7), 0, app.dp(7), 0);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(app.dp(40));
        button.setFocusable(true);
        button.setOnClickListener(v -> task.run());
        return button;
    }

    private boolean hasLocal() {
        return !"[]".equals(CourseStore.local(app).getString("weekly", "[]"));
    }

    private void migrate() {
        SharedPreferences local = CourseStore.local(app);
        new AlertDialog.Builder(app).setTitle("合并到 " + app.person() + "？")
                .setMessage("课程和提醒设置将上传到当前账号。本机原件保留。账号已有课程时，新增课程按账号的第一周计算。")
                .setNegativeButton("取消", null).setPositiveButton("合并", (d, w) -> {
                    try {
                        merge(CourseStore.read(local), courses.isEmpty() ? CourseStore.anchor(local) : anchor);
                    } catch (JSONException | RuntimeException invalid) { toast("无法读取本机课表"); }
                }).show();
    }

    private void settings() {
        LinearLayout body = app.column();
        body.setPadding(app.dp(18), 0, app.dp(18), app.dp(12));
        ScrollView scroll = new ScrollView(app);
        scroll.addView(body);
        AlertDialog dialog = new AlertDialog.Builder(app).setTitle("课表设置").setView(scroll)
                .setNegativeButton("关闭", null).create();
        app.button(body, "添加课表到桌面", () -> {
            dialog.dismiss();
            CourseWidget.pin(app);
        }, true);
        app.label(body, "从第一周周一开始计算单双周。选择任意日期会自动对齐到当周周一。", 13, MainActivity.MUTED);
        app.button(body, "第一周周一  " + anchor, () -> {
            dialog.dismiss();
            new DatePickerDialog(app, (picker, year, month, day) -> {
                LocalDate start = Course.monday(LocalDate.of(year, month + 1, day));
                if (save(start, new ArrayList<>(courses))) { weekOffset = 0; refresh(); }
            }, anchor.getYear(), anchor.getMonthValue() - 1, anchor.getDayOfMonth()).show();
        }, false);
        if (storage.cloud) {
            app.label(body, app.person() + " · " + storage.status() + " · 自动同步课程、周次和提醒", 13, MainActivity.MUTED);
            app.button(body, storage.conflict() ? "选择课表版本" : "立即同步", () -> {
                dialog.dismiss();
                if (storage.conflict()) resolve(); else app.syncNow();
            }, false);
            if (hasLocal()) app.button(body, "合并本机课表", () -> { dialog.dismiss(); migrate(); }, false);
        } else {
            app.button(body, "登录并同步课表", () -> { dialog.dismiss(); app.login(); }, false);
        }
        app.label(body, "点课程可设置上课提醒。通知授权仅对本设备生效。", 13, MainActivity.MUTED);
        if (!CourseAlarm.notifications(app)) app.button(body, "开启通知", () -> {
            dialog.dismiss(); notificationSettings();
        }, false);
        if (!CourseAlarm.exact(app)) {
            app.label(body, "当前为普通提醒，系统省电时可能延迟。", 13, MainActivity.MUTED);
            app.button(body, "允许准时提醒", () -> {
                dialog.dismiss();
                try {
                    app.startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:" + app.getPackageName())));
                } catch (android.content.ActivityNotFoundException error) { toast("请在系统中允许闹钟和提醒"); }
            }, false);
        }
        app.label(body, "全部课程 · " + courses.size(), 16, MainActivity.INK).setTypeface(Typeface.DEFAULT_BOLD);
        for (Course c : courses) {
            action(body, DAYS[c.day - 1] + "  " + c.time() + "  " + c.pattern() + "\n" + c.title, () -> {
                dialog.dismiss(); edit(c, c.day);
            });
        }
        dialog.show();
    }

    private void notificationSettings() {
        try {
            app.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, app.getPackageName()));
        } catch (android.content.ActivityNotFoundException error) { toast("请在系统设置中开启栖心通知"); }
    }

    private void resolve() {
        long revision = storage.revision();
        String remote = storage.remote();
        String message = "云端记录已被删除或格式不兼容。可保留本机课表并重新上传。";
        if (!remote.isEmpty()) {
            try {
                JSONObject data = new JSONObject(remote);
                message = "本机 " + courses.size() + " 节，第一周 " + anchor + "\n云端 "
                        + data.getJSONArray("weekly").length() + " 节，第一周 " + data.getString("monday")
                        + "\n所选课表将覆盖另一份，包括提醒设置。";
            } catch (JSONException invalid) { return; }
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(app).setTitle("选择保留的课表").setMessage(message)
                .setNegativeButton("稍后", null).setPositiveButton("保留本机", (d, w) -> {
                    if (revision != storage.revision() || !app.owns(this)) { toast("课表已更新，请重新选择"); return; }
                    if (readable && storage.save(anchor, courses)) {
                        storage.keepLocal();
                        refresh();
                        app.syncCourses();
                    }
                });
        if (!remote.isEmpty()) dialog.setNeutralButton("使用云端", (d, w) -> {
            if (revision != storage.revision() || !app.owns(this)) { toast("课表已更新，请重新选择"); return; }
            try { storage.useRemote(); reload(); }
            catch (JSONException invalid) { toast("无法读取云端课表"); }
        });
        dialog.show();
    }

    LocalDate firstMonday() { return anchor; }

    boolean merge(List<Course> additions, LocalDate monday) {
        List<Course> merged = new ArrayList<>(courses);
        HashSet<String> keys = new HashSet<>();
        for (Course course : courses) keys.add(course.key());
        for (Course course : additions) if (keys.add(course.key())) merged.add(course);
        int count = merged.size() - courses.size();
        if (count > 0 && !save(monday, merged)) return false;
        toast("已导入 " + count + " 节，跳过重复 " + (additions.size() - count) + " 节");
        return true;
    }

    private boolean save(LocalDate monday, List<Course> next) {
        if (!app.owns(this) || !readable) { toast("请返回首页重新打开课表"); return false; }
        next.sort(Comparator.comparingInt((Course c) -> c.day).thenComparing(c -> c.start));
        if (!storage.save(monday, next)) { toast("课表超过同步上限，请减少课程或缩短名称"); return false; }
        boolean enable = next.stream().anyMatch(c -> c.lead >= 0) && courses.stream().noneMatch(c -> c.lead >= 0);
        anchor = monday;
        courses = next;
        CourseAlarm.schedule(app);
        CourseWidget.refresh(app);
        refresh();
        if (storage.cloud) app.syncCourses();
        if (enable) {
            if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED)
                app.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 121);
            else if (!CourseAlarm.notifications(app)) toast("请在课表设置中开启通知");
            else if (!CourseAlarm.exact(app)) toast("普通提醒可能延迟，可在课表设置中允许准时提醒");
        }
        return true;
    }

    private void edit(Course original, int day) {
        try { form(original, original == null ? new JSONObject().put("day", day) : original.json(), anchor, null); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    void editDraft(JSONObject row, LocalDate monday, Consumer<Course> corrected) { form(null, row, monday, corrected); }

    private LocalTime time(JSONObject row, String key, LocalTime fallback) {
        try { return LocalTime.parse(row.optString(key)); }
        catch (java.time.DateTimeException invalid) { return fallback; }
    }

    private void form(Course original, JSONObject row, LocalDate monday, Consumer<Course> corrected) {
        boolean draft = corrected != null;
        int initialDay = row.optInt("day", 0);
        int[] day = {initialDay >= 1 && initialDay <= 7 ? initialDay : 0};
        int[] parity = {row.optInt("parity", 0)};
        if (parity[0] < 0 || parity[0] > 2) parity[0] = 0;
        int[] lead = {original == null ? row.optInt("lead", -1) : original.lead};
        LinearLayout form = app.column();
        form.setPadding(app.dp(20), app.dp(6), app.dp(20), app.dp(10));
        ScrollView scroll = new ScrollView(app);
        scroll.addView(form);
        if (draft && !row.optString("periods").isEmpty())
            app.label(form, "截图节次  " + row.optString("periods"), 14, MainActivity.ACCENT);
        EditText name = app.field(form, "课程名称", row.optString("title"), InputType.TYPE_CLASS_TEXT, false);
        EditText room = app.field(form, "教室（选填）", row.optString("room"), InputType.TYPE_CLASS_TEXT, false);
        LinearLayout repeat = app.row(form);
        Button weekday = app.button(repeat, day[0] == 0 ? "选择星期" : DAYS[day[0] - 1], () -> {}, false);
        weekday.setOnClickListener(v -> new AlertDialog.Builder(app).setTitle("上课日")
                .setItems(DAYS, (dialog, index) -> {
                    day[0] = index + 1;
                    weekday.setText(DAYS[index]);
                }).show());
        Button pattern = app.button(repeat, PATTERNS[parity[0]], () -> {}, false);
        pattern.setOnClickListener(v -> new AlertDialog.Builder(app).setTitle("重复周次")
                .setItems(PATTERNS, (dialog, index) -> {
                    parity[0] = index;
                    pattern.setText(PATTERNS[index]);
                }).show());
        LocalTime[] times = {time(row, "start", draft ? null : LocalTime.of(8, 0)),
                time(row, "end", draft ? null : LocalTime.of(9, 35))};
        LinearLayout controls = app.row(form);
        timeButton(controls, "开始", times, 0);
        timeButton(controls, "结束", times, 1);
        String[] choices = new String[LEADS.length];
        for (int i = 0; i < LEADS.length; i++) choices[i] = reminder(LEADS[i]);
        Button alert = app.button(form, "上课提醒 · " + reminder(lead[0]), () -> {}, false);
        alert.setOnClickListener(v -> new AlertDialog.Builder(app).setTitle("上课提醒")
                .setItems(choices, (dialog, index) -> {
                    lead[0] = LEADS[index];
                    alert.setText("上课提醒 · " + choices[index]);
                }).show());
        app.label(form, "第一周周一 " + monday + " · 可在课表设置中调整", 12, MainActivity.MUTED);
        LinearLayout weeks = app.row(form);
        LinearLayout left = app.column(), right = app.column();
        weeks.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        weeks.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        EditText first = app.field(left, "起始周", row.optString("first", "1"), InputType.TYPE_CLASS_NUMBER, false);
        EditText last = app.field(right, "结束周（可空）", row.optInt("last") == 0 ? "" : row.optString("last"),
                InputType.TYPE_CLASS_NUMBER, false);
        AlertDialog.Builder builder = new AlertDialog.Builder(app)
                .setTitle(draft ? "校对课程" : original == null ? "添加课程" : "编辑课程").setView(scroll)
                .setNegativeButton("取消", null).setPositiveButton(draft ? "确认" : "保存", null);
        if (original != null) builder.setNeutralButton("删除", null);
        AlertDialog dialog = builder.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String title = MainActivity.value(name).trim();
            if (title.isEmpty() || title.length() > 100) { name.setError("请填写 1–100 字的课程名"); return; }
            if (MainActivity.value(room).length() > 100) { room.setError("教室最多 100 字"); return; }
            if (day[0] == 0) { toast("请选择上课日"); return; }
            if (times[0] == null || times[1] == null || !times[1].isAfter(times[0])) {
                toast("请填写起止时间，结束时间需晚于开始时间"); return;
            }
            Course c;
            try {
                c = new Course(day[0], times[0], times[1], title, MainActivity.value(room), parity[0],
                        Integer.parseInt(MainActivity.value(first)),
                        MainActivity.value(last).isEmpty() ? 0 : Integer.parseInt(MainActivity.value(last)), lead[0]);
            } catch (IllegalArgumentException invalid) {
                toast("周次需在 1–99 之间，且范围内需有符合单双周的课程"); return;
            }
            if (draft) { corrected.accept(c); dialog.dismiss(); return; }
            List<Course> next = new ArrayList<>(courses);
            if (original != null && !next.remove(original)) { toast("课表已更新，请重新打开课程"); return; }
            if (next.stream().anyMatch(item -> item.key().equals(c.key()))) { toast("这节课已存在"); return; }
            next.add(c);
            if (!save(anchor, next)) return;
            selectedDay = day[0] == LocalDate.now().getDayOfWeek().getValue() ? 0 : day[0];
            int current = week(anchor, LocalDate.now());
            if (!c.active(current + weekOffset)) {
                int chosen = Math.max(c.first, current);
                if (c.last > 0 && chosen >= c.last) chosen = c.last;
                if (!c.active(chosen)) chosen += c.last == chosen ? -1 : 1;
                weekOffset = chosen - current;
            }
            refresh();
            dialog.dismiss();
        });
        if (original != null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v ->
                new AlertDialog.Builder(app).setTitle("删除这节课和后续提醒？").setMessage(original.title)
                        .setNegativeButton("取消", null).setPositiveButton("删除", (confirm, which) -> {
                            List<Course> next = new ArrayList<>(courses);
                            if (!next.remove(original)) { toast("课表已更新，请重新打开课程"); return; }
                            if (save(anchor, next)) dialog.dismiss();
                        }).show());
    }

    private void timeButton(LinearLayout controls, String title, LocalTime[] times, int index) {
        Button button = app.button(controls, title + (times[index] == null ? " 待补" : " " + times[index].format(CLOCK)),
                () -> {}, false);
        button.setOnClickListener(v -> {
            LocalTime at = times[index] == null ? LocalTime.of(8 + index, 0) : times[index];
            new TimePickerDialog(app, (picker, hour, minute) -> {
                times[index] = LocalTime.of(hour, minute);
                button.setText(title + " " + times[index].format(CLOCK));
            }, at.getHour(), at.getMinute(), true).show();
        });
    }
}
