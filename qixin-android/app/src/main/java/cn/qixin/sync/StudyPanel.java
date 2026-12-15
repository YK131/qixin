package cn.qixin.sync;

import android.graphics.Typeface;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import static cn.qixin.sync.MainActivity.*;

final class StudyPanel {
    private final MainActivity app;
    private final CourseTable table;

    StudyPanel(MainActivity app, CourseTable table) {
        this.app = app;
        this.table = table;
    }

    void show() {
        if (!app.owns(table)) return;
        LinearLayout body = app.column();
        body.setPadding(app.dp(18), 0, app.dp(18), app.dp(10));
        ScrollView scroll = new ScrollView(app);
        scroll.addView(body);
        LakeDialog dialog = new LakeDialog.Builder(app).setTitle("作业与考试").setView(scroll)
                .setNegativeButton("关闭", null).create();
        LinearLayout actions = app.row(body);
        app.button(actions, "＋ 作业", () -> { dialog.dismiss(); edit(null, false); }, true);
        app.button(actions, "＋ 考试", () -> { dialog.dismiss(); edit(null, true); }, false);
        app.label(body, app.person().isEmpty() ? "保存在本机，登录后可合并到账号。" :
                "随当前账号课表同步，分享课表时不包含这些内容。", 12, app.look.muted);
        List<StudyItem> items = table.study();
        if (items.isEmpty()) app.label(body, "还没有作业和考试。添加后会按时间排列。", 14, app.look.ink);
        LocalDateTime now = LocalDateTime.now();
        boolean completed = false;
        for (StudyItem item : items) {
            if (item.done && !completed) {
                completed = true;
                app.label(body, "已完成", 14, app.look.muted);
            }
            LinearLayout row = app.row(body);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(LakeUi.tile(app, app.look.field, app.look.stroke, 16));
            row.setPadding(app.dp(14), app.dp(8), app.dp(10), app.dp(8));
            ((LinearLayout.LayoutParams) row.getLayoutParams()).topMargin = app.dp(8);
            LinearLayout info = app.column();
            row.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            TextView title = app.label(info, (item.exam ? "考试 · " : "作业 · ") + item.title, 16, item.done ? app.look.muted : app.look.ink);
            title.setTypeface(app.look.face(app, true), Typeface.BOLD);
            String detail = item.state(now) + "  " + item.due.toLocalDate() + " " + item.due.format(Course.CLOCK);
            if (!item.course.isEmpty()) detail += "\n" + item.course;
            if (!item.room.isEmpty()) detail += "  " + item.room;
            if (!item.seat.isEmpty()) detail += "  座位 " + item.seat;
            app.label(info, detail, 13, !item.done && now.isAfter(item.due) ? app.look.danger : app.look.accent);
            if (!item.notes.isEmpty()) app.label(info, item.notes, 13, app.look.muted).setMaxLines(2);
            info.setFocusable(true);
            info.setOnClickListener(v -> { dialog.dismiss(); edit(item, item.exam); });
            Button toggle = app.button(row, item.done ? "恢复" : "完成", () -> {
                if (table.updateStudy(item, item.toggle())) { dialog.dismiss(); show(); }
            }, false);
            toggle.setLayoutParams(new LinearLayout.LayoutParams(app.dp(64), app.dp(48)));
        }
        dialog.show();
    }

    void edit(StudyItem item, boolean exam) {
        LinearLayout body = app.column();
        body.setPadding(app.dp(18), 0, app.dp(18), app.dp(12));
        ScrollView scroll = new ScrollView(app);
        scroll.addView(body);
        EditText title = app.field(body, exam ? "考试名称" : "作业名称", item == null ? "" : item.title,
                InputType.TYPE_CLASS_TEXT, false);
        String[] course = {item == null ? "" : item.course};
        Button subject = app.button(body, course[0].isEmpty() ? "关联课程（可选）" : course[0], () -> {}, false);
        subject.setOnClickListener(v -> {
            String[] choices = table.courseNames();
            int chosen = course[0].isEmpty() ? 0 : java.util.Arrays.asList(choices).indexOf(course[0]);
            new LakeDialog.Builder(app).setTitle("选择课程").setSingleChoiceItems(choices, chosen, (d, index) -> {
                course[0] = index == 0 ? "" : choices[index];
                subject.setText(index == 0 ? "关联课程（可选）" : course[0]);
            }).show();
        });
        LocalDate[] date = {item == null ? LocalDate.now().plusDays(1) : item.due.toLocalDate()};
        LocalTime[] time = {item == null ? (exam ? LocalTime.of(9, 0) : LocalTime.of(23, 59)) : item.due.toLocalTime()};
        app.label(body, exam ? "开考时间" : "截止时间", 14, app.look.ink);
        LinearLayout when = app.row(body);
        Button day = app.button(when, date[0].toString(), () -> {}, false);
        day.setOnClickListener(v -> new LakePickers.Date(app, (picker, y, m, d) -> {
            date[0] = LocalDate.of(y, m + 1, d);
            day.setText(date[0].toString());
        }, date[0].getYear(), date[0].getMonthValue() - 1, date[0].getDayOfMonth()).show());
        Button hour = app.button(when, time[0].format(Course.CLOCK), () -> {}, false);
        hour.setOnClickListener(v -> new LakePickers.Time(app, (picker, h, m) -> {
            time[0] = LocalTime.of(h, m);
            hour.setText(time[0].format(Course.CLOCK));
        }, time[0].getHour(), time[0].getMinute(), true).show());
        EditText room = exam ? app.field(body, "考场", item == null ? "" : item.room, InputType.TYPE_CLASS_TEXT, false) : null;
        EditText seat = exam ? app.field(body, "座位号", item == null ? "" : item.seat, InputType.TYPE_CLASS_TEXT, false) : null;
        EditText notes = app.field(body, exam ? "复习计划" : "作业要求", item == null ? "" : item.notes,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, true);
        LakeDialog.Builder builder = new LakeDialog.Builder(app).setTitle((item == null ? "添加" : "编辑") + (exam ? "考试" : "作业"))
                .setView(scroll).setNegativeButton("取消", (d, w) -> show()).setPositiveButton("保存", null);
        if (item != null) builder.setNeutralButton("删除", null);
        LakeDialog dialog = builder.show();
        dialog.getButton(LakeDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (value(title).trim().isEmpty()) { title.setError("请填写名称"); return; }
            try {
                StudyItem updated = new StudyItem(item == null ? UUID.randomUUID().toString() : item.id,
                        exam, value(title), course[0], date[0].atTime(time[0]), exam ? value(room) : "",
                        exam ? value(seat) : "", value(notes), item != null && item.done);
                if (table.updateStudy(item, updated)) { dialog.dismiss(); show(); }
            } catch (IllegalArgumentException invalid) {
                table.toast("名称和考场最多 100 字，座位号 40 字，说明 2000 字");
            }
        });
        if (item != null) dialog.getButton(LakeDialog.BUTTON_NEUTRAL).setOnClickListener(v ->
                new LakeDialog.Builder(app).setTitle(item.exam ? "删除这场考试？" : "删除这项作业？").setMessage(item.title)
                        .setNegativeButton("取消", null).setPositiveButton("删除", (d, w) -> {
                            if (table.updateStudy(item, null)) { dialog.dismiss(); show(); }
                        }).show());
    }
}
