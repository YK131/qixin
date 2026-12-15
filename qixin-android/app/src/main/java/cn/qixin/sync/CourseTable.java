package cn.qixin.sync;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.widget.Toast;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.Chronometer;
import android.widget.ProgressBar;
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
    private List<StudyItem> items = new ArrayList<>();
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
            items = storage.study();
            readable = true;
        } catch (JSONException | RuntimeException invalid) {
            readable = false;
            toast("本机课表读取失败，已保留原数据");
        }
        CourseAlarm.schedule(app);
        CourseWidget.refresh(app);
        DesktopWidget.refresh(app);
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
        SubjectColors palette = new SubjectColors(app);
        palette.assign(courses);
        List<Course> lessons = Course.effective(courses);
        WidgetSchedule live = new WidgetSchedule(lessons, anchor, now.toLocalDate(), now, storage.scope, "");
        Course next = live.focus;
        boolean[] occupied = new boolean[7];
        for (Course course : lessons) if (course.active(week)) occupied[course.day - 1] = true;
        app.homeHeading(card, live.current() ? "上课中" : "下一节课", "＋ 添加课程", () -> edit(null, day));
        if (next == null) {
            app.label(card, courses.isEmpty() ? "还没有安排课程" : "暂无后续课程", 21, app.look.ink).setTypeface(app.look.face(app, true), Typeface.BOLD);
            app.label(card, courses.isEmpty() ? "手动添加，或从课表截图导入。" : "可在课表设置中查看全部课程和学期日期。", 13, app.look.muted);
        } else {
            Course target = next;
            LocalDate date = live.focusDate;
            String when = date.equals(now.toLocalDate()) ? "今天" : date.equals(now.toLocalDate().plusDays(1))
                    ? "明天" : date.format(DateTimeFormatter.ofPattern("M月d日 E", Locale.CHINA));
            LinearLayout hero = app.column();
            card.addView(hero, new LinearLayout.LayoutParams(-1, -2));
            app.label(hero, next.title, 23, palette.text(next.title, app.look.dark)).setTypeface(app.look.face(app, true), Typeface.BOLD);
            app.label(hero, when + "  " + next.time() + (next.room.isEmpty() ? "" : "  ·  " + next.room),
                    14, app.look.accent);
            if (live.countdownMillis() > 0) {
                Chronometer timer = new Chronometer(app);
                timer.setCountDown(true);
                timer.setFormat(live.current() ? "距下课 %s" : "距上课 %s");
                timer.setBase(SystemClock.elapsedRealtime() + live.countdownMillis());
                timer.setTextColor(app.look.accent);
                app.look.text(timer, 15, false);
                hero.addView(timer);
                if (live.current()) {
                    ProgressBar progress = new ProgressBar(app, null, android.R.attr.progressBarStyleHorizontal);
                    progress.setProgressTintList(android.content.res.ColorStateList.valueOf(app.look.accent));
                    progress.setProgress(live.percent());
                    hero.addView(progress, new LinearLayout.LayoutParams(-1, app.dp(12)));
                }
                timer.start();
            }
            hero.setOnClickListener(view -> occurrence(target, date));
            hero.setFocusable(true);
        }

        View divider = new View(app);
        divider.setBackgroundColor(app.look.stroke);
        LinearLayout.LayoutParams rule = new LinearLayout.LayoutParams(-1, app.dp(1));
        rule.setMargins(0, app.dp(10), 0, app.dp(6));
        card.addView(divider, rule);
        float usable = app.getResources().getConfiguration().screenWidthDp * 100f /
                (app.look.size * app.getResources().getConfiguration().fontScale);
        boolean narrow = usable < 310;
        LinearLayout bar = narrow ? null : app.row(card);
        TextView title = app.label(narrow ? card : bar, "课程表", 15, app.look.ink);
        title.setTypeface(app.look.face(app, true), Typeface.BOLD);
        if (narrow) bar = app.row(card);
        else title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        bar.setGravity(Gravity.CENTER_VERTICAL);
        action(bar, "截图导入", importer::pick);
        action(bar, storage.status() + " · 设置", this::settings);
        LinearLayout extras = app.row(card);
        action(extras, "作业与考试", () -> new StudyPanel(app, this).show());
        action(extras, "分享课表", () -> CourseShare.show(app, courses, anchor, monday.plusDays(day - 1)));
        if (!items.isEmpty() && !items.get(0).done) {
            StudyItem first = items.get(0);
            action(card, (first.exam ? "考试 · " : "作业 · ") + first.title + "  " + first.state(now)
                    + " " + first.due.format(CLOCK), () -> new StudyPanel(app, this).show());
        }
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
            cell.setBackground(app.background(selected ? app.look.solid :
                    i == today && weekOffset == 0 ? app.look.soft : Color.TRANSPARENT, 15));
            int ink = selected ? app.look.onSolid : app.look.ink;
            TextView name = app.label(cell, i == today && weekOffset == 0 ? "今" : DAYS[i - 1].substring(1), 12,
                    selected ? app.look.onSolid : app.look.muted);
            name.setGravity(Gravity.CENTER);
            name.setPadding(0, app.dp(4), 0, 0);
            TextView number = app.label(cell, String.valueOf(date.getDayOfMonth()), 16, ink);
            number.setGravity(Gravity.CENTER);
            number.setSingleLine(true);
            number.setAutoSizeTextTypeUniformWithConfiguration(10, Math.round(16 * app.look.size / 100f),
                    1, android.util.TypedValue.COMPLEX_UNIT_SP);
            number.setPadding(0, app.dp(1), 0, app.dp(3));
            number.setTypeface(app.look.face(app, true), Typeface.BOLD);
            View dot = new View(app);
            dot.setBackground(app.background(occupied[i - 1] ? (selected ? app.look.onSolid : app.look.accent)
                    : Color.TRANSPARENT, 3));
            cell.addView(dot, new LinearLayout.LayoutParams(app.dp(4), app.dp(4)));
            cell.setContentDescription(DAYS[i - 1] + " " + date + (occupied[i - 1] ? " 有课" : " 无课"));
            cell.setSelected(selected);
            cell.setFocusable(true);
            cell.setOnClickListener(v -> { selectedDay = weekday == today && weekOffset == 0 ? 0 : weekday; refresh(); });
        }
        if (!occupied[day - 1] && !courses.isEmpty()) {
            app.label(card, (day == today && weekOffset == 0 ? "今天" : DAYS[day - 1]) + "没有课", 14, app.look.muted);
        }
        for (Course course : lessons) {
            if (course.day != day || !course.active(week)) continue;
            boolean current = weekOffset == 0 && day == today && !now.toLocalTime().isBefore(course.start)
                    && now.toLocalTime().isBefore(course.end);
            LinearLayout line = app.row(card);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setMinimumHeight(app.dp(48));
            TextView times = app.label(line, course.start.format(CLOCK) + "\n" + course.end.format(CLOCK),
                    12, app.look.accent);
            times.setLayoutParams(new LinearLayout.LayoutParams(app.dp(56), -2));
            LinearLayout detail = app.column();
            line.addView(detail, new LinearLayout.LayoutParams(0, -2, 1));
            TextView name = app.label(detail, course.title, 16, palette.text(course.title, app.look.dark));
            name.setPadding(0, app.dp(5), 0, 0);
            app.label(detail, (course.room.isEmpty() ? "" : course.room + " · ") + course.pattern()
                    + (course.lead < 0 ? "" : " · " + Course.reminder(course.lead)), 12, app.look.muted)
                    .setPadding(0, 0, 0, app.dp(5));
            app.label(line, current ? "上课中" : "›", current ? 13 : 20, app.look.accent);
            line.setFocusable(true);
            line.setOnClickListener(view -> occurrence(course, monday.plusDays(day - 1)));
        }
    }

    List<StudyItem> study() { return items; }

    String[] courseNames() {
        List<String> names = new ArrayList<>();
        names.add("不关联课程");
        for (Course c : courses) if (!names.contains(c.title)) names.add(c.title);
        return names.toArray(new String[0]);
    }

    boolean updateStudy(StudyItem previous, StudyItem replacement) {
        List<StudyItem> next = new ArrayList<>(items);
        if (previous != null && !next.remove(previous)) { toast("记录已更新，请重新打开"); return false; }
        if (replacement != null) next.add(replacement);
        StudyItem.sort(next);
        return save(anchor, new ArrayList<>(courses), next);
    }

    private void occurrence(Course lesson, LocalDate date) {
        Course series = lesson.original == null ? lesson : lesson.original;
        int source = lesson.original == null ? week(anchor, date) : lesson.originalWeek;
        String[] choices = {"仅调整这一次", "仅停课这一次", "编辑整门课程"};
        new LakeDialog.Builder(app).setTitle(lesson.title + "\n" + date + "  " + lesson.time())
                .setItems(choices, (d, index) -> {
                    if (index == 2) { edit(series, series.day); return; }
                    if (index == 0) { reschedule(series, source, lesson, date); return; }
                    new LakeDialog.Builder(app).setTitle("仅停课这一次？")
                            .setMessage(date + "  " + lesson.title + "\n本次提醒同时取消，可在课表设置恢复。")
                            .setNegativeButton("取消", null).setPositiveButton("确认停课", (confirm, w) ->
                                    replace(series, series.change(source, null), date)).show();
                }).setNegativeButton("取消", null).show();
    }

    private boolean replace(Course series, Course changed, LocalDate target) {
        List<Course> next = new ArrayList<>(courses);
        int position = next.indexOf(series);
        if (position < 0) { toast("课表已更新，请重新打开课程"); return false; }
        next.set(position, changed);
        if (!save(anchor, next)) return false;
        selectDate(target);
        refresh();
        return true;
    }

    private void reschedule(Course series, int source, Course lesson, LocalDate initial) {
        LinearLayout body = app.column();
        body.setPadding(app.dp(18), 0, app.dp(18), app.dp(10));
        ScrollView scroll = new ScrollView(app);
        scroll.addView(body);
        app.label(body, "仅调整本次，沿用课程提醒。原定 " + series.originalDate(anchor, source)
                + "  " + series.time(), 14, app.look.muted);
        LocalDate[] date = {initial};
        Button day = app.button(body, initial.toString(), () -> {}, false);
        day.setOnClickListener(v -> new LakePickers.Date(app, (picker, y, m, d) -> {
            date[0] = LocalDate.of(y, m + 1, d);
            day.setText(date[0].toString());
        }, date[0].getYear(), date[0].getMonthValue() - 1, date[0].getDayOfMonth()).show());
        LocalTime[] times = {lesson.start, lesson.end};
        LinearLayout row = app.row(body);
        timeButton(row, "开始", times, 0);
        timeButton(row, "结束", times, 1);
        EditText room = app.field(body, "教室（选填）", lesson.room, InputType.TYPE_CLASS_TEXT, false);
        LakeDialog dialog = new LakeDialog.Builder(app).setTitle("调课 · " + lesson.title).setView(scroll)
                .setNegativeButton("取消", null).setPositiveButton("保存", null).show();
        dialog.getButton(LakeDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!times[1].isAfter(times[0])) { toast("结束时间需晚于开始时间"); return; }
            String where = MainActivity.value(room).trim();
            if (where.length() > 100) { room.setError("教室最多 100 字"); return; }
            boolean reset = series.originalDate(anchor, source).equals(date[0]) && times[0].equals(series.start)
                    && times[1].equals(series.end) && where.equals(series.room);
            int offset = (int) (date[0].toEpochDay() - anchor.toEpochDay());
            Course changed = reset ? series.restore(source) :
                    series.change(source, new Course.Move(offset, times[0], times[1], where));
            Runnable apply = () -> { if (replace(series, changed, date[0])) dialog.dismiss(); };
            int targetWeek = week(anchor, date[0]);
            for (Course other : Course.effective(courses)) {
                if ((other == series && source == targetWeek) ||
                        (other.original == series && other.originalWeek == source)) continue;
                if (other.day == date[0].getDayOfWeek().getValue() && other.active(targetWeek)
                        && times[0].isBefore(other.end) && times[1].isAfter(other.start)) {
                    new LakeDialog.Builder(app).setTitle("上课时间重叠")
                            .setMessage(other.title + "  " + other.time() + "，仍要调整吗？")
                            .setNegativeButton("返回修改", null)
                            .setPositiveButton("继续", (d, w) -> apply.run()).show();
                    return;
                }
            }
            apply.run();
        });
    }

    private void changes(LinearLayout body, LakeDialog settings) {
        boolean first = true;
        for (Course series : courses) {
            for (int source : series.changes.keySet()) {
                if (first) {
                    app.label(body, "调停课记录 · 点按恢复", 16, app.look.ink).setTypeface(app.look.face(app, true), Typeface.BOLD);
                    first = false;
                }
                Course.Move move = series.changes.get(source);
                LocalDate original = series.originalDate(anchor, source);
                String summary = series.title + "  " + original + "  " + series.time() + "\n"
                        + (move == null ? "本次停课" : "改至 " + anchor.plusDays(move.dayOffset) + "  "
                        + move.start.format(CLOCK) + "–" + move.end.format(CLOCK) + "  " + move.room);
                action(body, summary, () -> new LakeDialog.Builder(app).setTitle("恢复原安排和提醒？")
                        .setMessage(summary).setNegativeButton("取消", null).setPositiveButton("恢复", (d, w) -> {
                            if (replace(series, series.restore(source), original)) settings.dismiss();
                        }).show());
            }
        }
    }

    private TextView action(LinearLayout row, String title, Runnable task) {
        TextView button = app.label(row, title, 13, app.look.accent);
        button.setPadding(app.dp(7), 0, app.dp(7), 0);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(app.dp(40));
        button.setFocusable(true);
        app.look.feedback(button);
        button.setOnClickListener(v -> task.run());
        return button;
    }

    private boolean hasLocal() {
        SharedPreferences local = CourseStore.local(app);
        return !"[]".equals(local.getString("weekly", "[]")) || !"[]".equals(local.getString("study", "[]"));
    }

    private void migrate() {
        SharedPreferences local = CourseStore.local(app);
        new LakeDialog.Builder(app).setTitle("合并到 " + app.person() + "？")
                .setMessage("课程、调停课、作业、考试和提醒设置将上传到当前账号。本机原件保留。账号已有课程时，新增课程按账号的第一周计算。")
                .setNegativeButton("取消", null).setPositiveButton("合并", (d, w) -> {
                    try {
                        merge(CourseStore.read(local), courses.isEmpty() ? CourseStore.anchor(local) : anchor, CourseStore.study(local));
                    } catch (JSONException | RuntimeException invalid) { toast("无法读取本机课表"); }
                }).show();
    }

    private void settings() {
        LinearLayout body = app.column();
        body.setPadding(app.dp(18), 0, app.dp(18), app.dp(12));
        ScrollView scroll = new ScrollView(app);
        scroll.addView(body);
        LakeDialog dialog = new LakeDialog.Builder(app).setTitle("课表设置").setView(scroll)
                .setNegativeButton("关闭", null).create();
        app.button(body, "添加课表到桌面", () -> {
            dialog.dismiss();
            CourseWidget.pin(app);
        }, true);
        action(body, "小组件主题与透明度", () -> {
            dialog.dismiss();
            WidgetStyle.settings(app);
        });
        action(body, "课程配色", () -> {
            dialog.dismiss();
            new SubjectColors(app).choose(app, courses, () -> {
                refresh();
                CourseWidget.refresh(app);
            });
        });
        changes(body, dialog);
        app.label(body, "第一周决定单双周。修改后，课程与调停课日期同时平移，作业和考试日期不变。", 13, app.look.muted);
        app.button(body, "第一周周一  " + anchor, () -> {
            dialog.dismiss();
            new LakePickers.Date(app, (picker, year, month, day) -> {
                LocalDate start = Course.monday(LocalDate.of(year, month + 1, day));
                if (save(start, new ArrayList<>(courses))) { weekOffset = 0; refresh(); }
            }, anchor.getYear(), anchor.getMonthValue() - 1, anchor.getDayOfMonth()).show();
        }, false);
        if (storage.cloud) {
            app.label(body, app.person() + " · " + storage.status() + " · 同步课程、调停课、作业和考试", 13, app.look.muted);
            app.button(body, storage.conflict() ? "选择课表版本" : "立即同步", () -> {
                dialog.dismiss();
                if (storage.conflict()) resolve(); else app.syncNow();
            }, false);
            if (hasLocal()) app.button(body, "合并本机课表", () -> { dialog.dismiss(); migrate(); }, false);
        } else {
            app.button(body, "登录并同步课表", () -> { dialog.dismiss(); app.login(); }, false);
        }
        app.label(body, "点课程可设置上课提醒。通知授权仅对本设备生效。", 13, app.look.muted);
        if (!CourseAlarm.notifications(app)) app.button(body, "开启通知", () -> {
            dialog.dismiss(); notificationSettings();
        }, false);
        if (!CourseAlarm.exact(app)) {
            app.label(body, "当前为普通提醒，系统省电时可能延迟。", 13, app.look.muted);
            app.button(body, "允许准时提醒", () -> {
                dialog.dismiss();
                try {
                    app.startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:" + app.getPackageName())));
                } catch (android.content.ActivityNotFoundException error) { toast("请在系统中允许闹钟和提醒"); }
            }, false);
        }
        app.label(body, "全部课程 · " + courses.size(), 16, app.look.ink).setTypeface(app.look.face(app, true), Typeface.BOLD);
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
                message = "本机 " + courses.size() + " 节，作业考试 " + items.size() + " 项，第一周 " + anchor + "\n云端 "
                        + data.getJSONArray("weekly").length() + " 节，作业考试 " + (data.has("study") ? data.getJSONArray("study").length() : 0) + " 项，第一周 " + data.getString("monday")
                        + "\n所选课表将覆盖另一份，包括调停课、作业、考试和提醒设置。";
            } catch (JSONException invalid) { return; }
        }
        LakeDialog.Builder dialog = new LakeDialog.Builder(app).setTitle("选择保留的课表").setMessage(message)
                .setNegativeButton("稍后", null).setPositiveButton("保留本机", (d, w) -> {
                    if (revision != storage.revision() || !app.owns(this)) { toast("课表已更新，请重新选择"); return; }
                    if (readable && storage.save(anchor, courses, items)) {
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
        return merge(additions, monday, new ArrayList<>());
    }

    private boolean merge(List<Course> additions, LocalDate monday, List<StudyItem> localStudy) {
        List<Course> merged = new ArrayList<>(courses);
        HashSet<String> keys = new HashSet<>();
        for (Course course : courses) keys.add(course.key());
        for (Course course : additions) if (keys.add(course.key())) merged.add(course);
        int count = merged.size() - courses.size();
        List<StudyItem> combined = new ArrayList<>(items);
        HashSet<String> ids = new HashSet<>();
        for (StudyItem i : items) ids.add(i.id);
        for (StudyItem i : localStudy) if (ids.add(i.id)) combined.add(i);
        StudyItem.sort(combined);
        int added = combined.size() - items.size();
        if ((count > 0 || added > 0) && !save(count > 0 ? monday : anchor, merged, combined)) return false;
        toast("已导入 " + count + " 节，跳过重复 " + (additions.size() - count) + " 节"
                + (localStudy.isEmpty() ? "" : "，新增作业考试 " + added + " 项"));
        return true;
    }

    private boolean save(LocalDate monday, List<Course> next) {
        return save(monday, next, items);
    }

    private boolean save(LocalDate monday, List<Course> next, List<StudyItem> study) {
        if (!app.owns(this) || !readable) { toast("请返回首页重新打开课表"); return false; }
        next.sort(Comparator.comparingInt((Course c) -> c.day).thenComparing(c -> c.start));
        if (!storage.save(monday, next, study)) { toast("课表超过同步上限，请减少内容或缩短说明"); return false; }
        boolean enable = next.stream().anyMatch(c -> c.lead >= 0) && courses.stream().noneMatch(c -> c.lead >= 0);
        anchor = monday;
        courses = next;
        items = study;
        CourseAlarm.schedule(app);
        CourseWidget.refresh(app);
        DesktopWidget.refresh(app);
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
            app.label(form, "截图节次  " + row.optString("periods"), 14, app.look.accent);
        EditText name = app.field(form, "课程名称", row.optString("title"), InputType.TYPE_CLASS_TEXT, false);
        EditText room = app.field(form, "教室（选填）", row.optString("room"), InputType.TYPE_CLASS_TEXT, false);
        LinearLayout repeat = app.row(form);
        Button weekday = app.button(repeat, day[0] == 0 ? "选择星期" : DAYS[day[0] - 1], () -> {}, false);
        weekday.setOnClickListener(v -> new LakeDialog.Builder(app).setTitle("上课日")
                .setSingleChoiceItems(DAYS, day[0] - 1, (dialog, index) -> {
                    day[0] = index + 1;
                    weekday.setText(DAYS[index]);
                }).show());
        Button pattern = app.button(repeat, PATTERNS[parity[0]], () -> {}, false);
        pattern.setOnClickListener(v -> new LakeDialog.Builder(app).setTitle("重复周次")
                .setSingleChoiceItems(PATTERNS, parity[0], (dialog, index) -> {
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
        alert.setOnClickListener(v -> new LakeDialog.Builder(app).setTitle("上课提醒")
                .setSingleChoiceItems(choices, java.util.Arrays.binarySearch(LEADS, lead[0]), (dialog, index) -> {
                    lead[0] = LEADS[index];
                    alert.setText("上课提醒 · " + choices[index]);
                }).show());
        app.label(form, "第一周周一 " + monday + " · 可在课表设置中调整", 12, app.look.muted);
        LinearLayout weeks = app.row(form);
        LinearLayout left = app.column(), right = app.column();
        left.setPadding(0, 0, app.dp(5), 0);
        right.setPadding(app.dp(5), 0, 0, 0);
        weeks.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        weeks.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        EditText first = app.field(left, "起始周", row.optString("first", "1"), InputType.TYPE_CLASS_NUMBER, false);
        EditText last = app.field(right, "结束周（可空）", row.optInt("last") == 0 ? "" : row.optString("last"),
                InputType.TYPE_CLASS_NUMBER, false);
        LakeDialog.Builder builder = new LakeDialog.Builder(app)
                .setTitle(draft ? "校对课程" : original == null ? "添加课程" : "编辑课程").setView(scroll)
                .setNegativeButton("取消", null).setPositiveButton(draft ? "确认" : "保存", null);
        if (original != null) builder.setNeutralButton("删除", null);
        LakeDialog dialog = builder.show();
        dialog.getButton(LakeDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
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
            if (original != null && !original.changes.isEmpty()) {
                try { next.add(c.withChanges(original.changes)); }
                catch (IllegalArgumentException invalid) {
                    toast("新周次与调停课记录冲突，请先在课表设置恢复对应记录"); return;
                }
            } else next.add(c);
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
        if (original != null) dialog.getButton(LakeDialog.BUTTON_NEUTRAL).setOnClickListener(v ->
                new LakeDialog.Builder(app).setTitle("删除整门课程、调停课和提醒？").setMessage(original.title)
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
            new LakePickers.Time(app, (picker, hour, minute) -> {
                times[index] = LocalTime.of(hour, minute);
                button.setText(title + " " + times[index].format(CLOCK));
            }, at.getHour(), at.getMinute(), true).show();
        });
    }
}
