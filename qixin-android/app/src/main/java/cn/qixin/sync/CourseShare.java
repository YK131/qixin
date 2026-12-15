package cn.qixin.sync;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalDate;
import java.util.List;

final class CourseShare {
    static String text(List<Course> series, LocalDate anchor, LocalDate selected, boolean fullWeek, boolean rooms) {
        LocalDate start = fullWeek ? Course.monday(selected) : selected;
        int week = Course.week(anchor, start);
        StringBuilder message = new StringBuilder("栖心课表 · ").append(start);
        if (fullWeek) message.append(" 至 ").append(start.plusDays(6));
        if (week > 0) message.append("  第").append(week).append("周");
        List<Course> lessons = Course.effective(series);
        for (int i = 0; i < (fullWeek ? 7 : 1); i++) {
            LocalDate day = start.plusDays(i);
            int number = day.getDayOfWeek().getValue();
            message.append("\n\n").append(Course.DAYS[number - 1]).append("  ")
                    .append(day.getMonthValue()).append("/").append(day.getDayOfMonth());
            boolean found = false;
            for (Course c : lessons) {
                if (c.day != number || !c.active(week)) continue;
                found = true;
                message.append("\n").append(c.time()).append("  ").append(c.title);
                if (c.original != null) message.append("（调课）");
                if (rooms && !c.room.isEmpty()) message.append("  ·  ").append(c.room);
            }
            if (!found) message.append("  无课");
        }
        return message.toString();
    }

    static void show(MainActivity app, List<Course> series, LocalDate anchor, LocalDate selected) {
        LinearLayout body = app.column();
        body.setPadding(app.dp(18), 0, app.dp(18), app.dp(10));
        ScrollView scroll = new ScrollView(app);
        scroll.addView(body);
        CheckBox week = new CheckBox(app), rooms = new CheckBox(app);
        week.setText("分享整周（取消勾选只分享所选日）");
        week.setChecked(true);
        rooms.setText("包含教室");
        body.addView(week);
        body.addView(rooms);
        app.label(body, "仅分享下方文字，不包含账号、提醒、作业和考试。", 13, app.look.muted);
        TextView preview = app.label(body, "", 15, app.look.ink);
        preview.setTextIsSelectable(true);
        preview.setBackground(LakeUi.tile(app, app.look.field, app.look.stroke, 16));
        preview.setPadding(app.dp(16), app.dp(14), app.dp(16), app.dp(14));
        Runnable update = () -> preview.setText(text(series, anchor, selected, week.isChecked(), rooms.isChecked()));
        week.setOnCheckedChangeListener((v, checked) -> update.run());
        rooms.setOnCheckedChangeListener((v, checked) -> update.run());
        update.run();
        new LakeDialog.Builder(app).setTitle("分享课表").setView(scroll).setNegativeButton("取消", null)
                .setNeutralButton("复制", (d, w) -> {
                    app.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("栖心课表", preview.getText()));
                    Toast.makeText(app, "已复制课表", Toast.LENGTH_SHORT).show();
                }).setPositiveButton("分享", (d, w) -> {
                    Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, preview.getText().toString());
                    app.startActivity(Intent.createChooser(send, "分享课表"));
                }).show();
    }
}
