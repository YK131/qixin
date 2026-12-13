package cn.qixin.sync;

import android.app.DatePickerDialog;
import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import org.json.JSONObject;

final class ScheduleSheet extends Dialog {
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

    interface Save {
        void accept(LocalDate day, LocalTime time, String title, String note, boolean remind);
    }

    ScheduleSheet(MainActivity app, JSONObject data, LocalDate fallbackDate, boolean existing,
                  boolean reminderEnabled, Save commit, Runnable remove) {
        super(app);
        this.app = app;
        this.day = LocalDate.parse(data.optString("local_date", fallbackDate.toString()));
        String storedTime = data.optString("start_time");
        this.time = storedTime.isEmpty() ? null : LocalTime.parse(storedTime);
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout surface = app.column();
        surface.setBackground(app.background(0xfff3f7f3, 27));
        surface.setPadding(app.dp(18), app.dp(4), app.dp(18), app.dp(12));
        TextView grip = app.label(surface, "━━━━", 16, 0xff9dada5);
        grip.setGravity(Gravity.CENTER);

        LinearLayout header = app.row(surface);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button dismiss = app.button(header, "取消", this::dismiss, false);
        fixed(dismiss, 60);
        TextView caption = new TextView(app);
        caption.setText(existing ? "编辑日程" : "新建日程");
        caption.setTextSize(22);
        caption.setTextColor(MainActivity.INK);
        caption.setGravity(Gravity.CENTER);
        caption.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(caption, new LinearLayout.LayoutParams(0, -2, 1));
        save = app.button(header, "保存", () -> submit(commit), true);
        fixed(save, 60);

        ScrollView scroll = new ScrollView(app);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(false);
        surface.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout fields = app.column();
        fields.setPadding(0, app.dp(12), 0, 0);
        scroll.addView(fields);

        LinearLayout titleCard = block(fields);
        app.label(titleCard, "日程名称", 13, MainActivity.MUTED);
        name = input(titleCard, data.optString("title"), "写下日程名称", false, 500);
        name.setTextSize(20);

        LinearLayout dateTime = block(fields);
        app.label(dateTime, "日期和时间", 13, MainActivity.MUTED);
        dateAction = app.button(dateTime, "", this::pickDate, false);
        LinearLayout timeRow = app.row(dateTime);
        timeAction = app.button(timeRow, "", this::pickTime, false);
        clearTime = app.button(timeRow, "清除时间", () -> { time = null; updateDateTime(); }, false);
        fixed(clearTime, 103);
        reminder = new Switch(app);
        reminder.setText("开始时提醒我");
        reminder.setTextSize(15);
        reminder.setTextColor(MainActivity.INK);
        reminder.setChecked(reminderEnabled);
        reminder.setMinHeight(app.dp(44));
        dateTime.addView(reminder);

        LinearLayout noteCard = block(fields);
        app.label(noteCard, "备注", 13, MainActivity.MUTED);
        notes = input(noteCard, data.optString("note"), "添加地点、事项或其他细节", true, 12000);
        if (existing) app.button(fields, "删除日程", remove, false).setTextColor(0xffa7463b);
        feedback = app.label(surface, "", 13, 0xffa7463b);
        feedback.setVisibility(android.view.View.GONE);
        updateDateTime();
        surface.setFocusableInTouchMode(true);
        setContentView(surface);
        surface.requestFocus();
    }

    @Override public void show() {
        super.show();
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM);
        int height = getContext().getResources().getDisplayMetrics().heightPixels;
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, Math.min(height * 88 / 100, app.dp(720)));
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE |
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        window.setWindowAnimations(android.R.style.Animation_InputMethod);
    }

    void pending(boolean value) {
        save.setEnabled(!value);
        save.setText(value ? "保存中" : "保存");
    }

    void error(String message) {
        feedback.setVisibility(android.view.View.VISIBLE);
        feedback.setText(message);
    }

    private void updateDateTime() {
        dateAction.setText(day.format(DAY));
        timeAction.setText(time == null ? "全天 · 选择时间" : time.format(HOUR));
        clearTime.setEnabled(time != null);
        reminder.setEnabled(time != null);
        if (time == null) reminder.setChecked(false);
    }

    private void pickDate() {
        new DatePickerDialog(app, (view, y, m, d) -> {
            day = LocalDate.of(y, m + 1, d);
            updateDateTime();
        }, day.getYear(), day.getMonthValue() - 1, day.getDayOfMonth()).show();
    }

    private void pickTime() {
        LocalTime selected = time == null ? LocalTime.now() : time;
        new TimePickerDialog(app, (view, h, m) -> {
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
        card.setBackground(app.background(0xfffefffd, 18));
        LinearLayout.LayoutParams box = new LinearLayout.LayoutParams(-1, -2);
        box.bottomMargin = app.dp(10);
        parent.addView(card, box);
        return card;
    }

    private EditText input(LinearLayout parent, String value, String hint, boolean multiLine, int limit) {
        EditText field = new EditText(app);
        field.setTextColor(MainActivity.INK);
        field.setHintTextColor(MainActivity.MUTED);
        field.setTextSize(16);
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
