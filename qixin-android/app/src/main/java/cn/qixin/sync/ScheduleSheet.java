package cn.qixin.sync;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.json.JSONObject;

final class ScheduleSheet extends LakeDialog {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA);
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);

    private final MainActivity app;
    private LocalDate day;
    private LocalTime time;
    private EditText name;
    private EditText notes;
    private Button dateAction;
    private Button timeAction;
    private Button clearTime;
    private Switch reminder;
    private TextView feedback;
    private Button save;
    private final Save commit;

    interface Save {
        void accept(LocalDate day, LocalTime time, String title, String note, boolean remind);
    }

    ScheduleSheet(MainActivity app, JSONObject data, LocalDate fallbackDate, boolean existing,
                  boolean reminderEnabled, Save commit, Runnable remove) {
        super(new LakeDialog.Builder(app).setTitle(existing ? "编辑日程" : "新建日程")
                .setNegativeButton("取消", null).setPositiveButton("保存", null));
        this.app = app;
        this.commit = commit;
        this.day = LocalDate.parse(data.optString("local_date", fallbackDate.toString()));
        String storedTime = data.optString("start_time");
        this.time = storedTime.isEmpty() ? null : LocalTime.parse(storedTime);
        LinearLayout fields = app.column();
        LinearLayout titleCard = block(fields);
        app.label(titleCard, "日程名称", 13, app.look.muted);
        name = input(titleCard, data.optString("title"), "写下日程名称", false, 500);
        name.setTextSize(20);

        LinearLayout dateTime = block(fields);
        app.label(dateTime, "日期和时间", 13, app.look.muted);
        dateAction = app.button(dateTime, "", this::pickDate, false);
        LinearLayout timeRow = app.row(dateTime);
        timeAction = app.button(timeRow, "", this::pickTime, false);
        clearTime = app.button(timeRow, "清除时间", () -> { time = null; updateDateTime(); }, false);
        fixed(clearTime, 103);
        reminder = new Switch(app);
        reminder.setText("开始时提醒我");
        reminder.setTextSize(15);
        reminder.setTextColor(app.look.ink);
        reminder.setChecked(reminderEnabled);
        reminder.setMinHeight(app.dp(44));
        dateTime.addView(reminder);

        LinearLayout noteCard = block(fields);
        app.label(noteCard, "备注", 13, app.look.muted);
        notes = input(noteCard, data.optString("note"), "添加地点、事项或其他细节", true, 12000);
        if (existing) app.button(fields, "删除日程", remove, false).setTextColor(0xffa7463b);
        feedback = app.label(fields, "", 13, app.look.danger);
        feedback.setVisibility(android.view.View.GONE);
        updateDateTime();
        setBody(fields);
    }

    @Override protected void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        getWindow().setGravity(Gravity.BOTTOM);
        getWindow().getAttributes().y = app.dp(12);
        save = getButton(BUTTON_POSITIVE);
        save.setOnClickListener(v -> submit(commit));
    }

    void pending(boolean value) {
        save.setEnabled(!value);
        save.setText(value ? "保存中" : "保存");
    }

    void error(String message) {
        feedback.setVisibility(android.view.View.VISIBLE);
        feedback.setText(message);
        feedback.post(() -> feedback.requestRectangleOnScreen(
                new android.graphics.Rect(0, 0, feedback.getWidth(), feedback.getHeight())));
    }

    private void updateDateTime() {
        dateAction.setText(day.format(DAY));
        timeAction.setText(time == null ? "全天 · 选择时间" : time.format(HOUR));
        clearTime.setEnabled(time != null);
        reminder.setEnabled(time != null);
        if (time == null) reminder.setChecked(false);
    }

    private void pickDate() {
        new LakePickers.Date(app, (view, y, m, d) -> {
            day = LocalDate.of(y, m + 1, d);
            updateDateTime();
        }, day.getYear(), day.getMonthValue() - 1, day.getDayOfMonth()).show();
    }

    private void pickTime() {
        LocalTime selected = time == null ? LocalTime.now() : time;
        new LakePickers.Time(app, (view, h, m) -> {
            time = LocalTime.of(h, m);
            updateDateTime();
        }, selected.getHour(), selected.getMinute(), true).show();
    }

    private void submit(Save commit) {
        String text = MainActivity.value(name).trim();
        if (text.isEmpty()) {
            error("请填写日程名称");
            name.requestFocus();
            return;
        }
        if (reminder.isChecked() && (time == null || !LocalDateTime.of(day, time).isAfter(LocalDateTime.now()))) {
            error("提醒时间需要晚于现在");
            return;
        }
        commit.accept(day, time, text, MainActivity.value(notes), reminder.isChecked());
    }

    private LinearLayout block(LinearLayout parent) {
        LinearLayout card = app.column();
        card.setPadding(app.dp(14), app.dp(6), app.dp(14), app.dp(10));
        card.setBackground(LakeUi.tile(app, app.look.field, app.look.stroke, 18));
        LinearLayout.LayoutParams box = new LinearLayout.LayoutParams(-1, -2);
        box.bottomMargin = app.dp(10);
        parent.addView(card, box);
        return card;
    }

    private EditText input(LinearLayout parent, String value, String hint, boolean multiLine, int limit) {
        EditText field = new EditText(app);
        field.setTextColor(app.look.ink);
        field.setHintTextColor(app.look.muted);
        app.look.text(field, 16, false);
        field.setSingleLine(!multiLine);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES |
                (multiLine ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setPadding(0, app.dp(8), 0, app.dp(8));
        field.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT));
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
        field.setText(value);
        field.setHint(hint);
        field.setMinHeight(app.dp(multiLine ? 94 : 46));
        parent.addView(field, new LinearLayout.LayoutParams(-1, -2));
        return field;
    }

    private void fixed(Button view, int width) {
        LinearLayout.LayoutParams dimensions = (LinearLayout.LayoutParams) view.getLayoutParams();
        dimensions.width = app.dp(width);
        dimensions.weight = 0;
        view.setLayoutParams(dimensions);
    }
}
