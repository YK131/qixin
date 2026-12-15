package cn.qixin.sync;

import android.animation.ValueAnimator;
import android.graphics.Color;
import android.graphics.Typeface;
import android.icu.util.ChineseCalendar;
import android.icu.util.TimeZone;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class CalendarPanel {
    enum Mode { YEAR, MONTH, WEEK, DAY }

    private static final String[] WEEKDAYS = {"一", "二", "三", "四", "五", "六", "日"};
    private static final String[] LUNAR_MONTHS = {"正月", "二月", "三月", "四月", "五月", "六月",
            "七月", "八月", "九月", "十月", "冬月", "腊月"};
    private static final String[] LUNAR_DAYS = {"初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
            "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
            "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十"};

    private final MainActivity app;
    private final ChineseCalendar lunar = new ChineseCalendar(TimeZone.getTimeZone("UTC"));
    private final Map<String, List<JSONObject>> schedules = new HashMap<>();
    private final Map<String, String> moods = new HashMap<>();
    private final LocalDate today = LocalDate.now();
    private LinearLayout container;
    private LinearLayout grid;
    private LinearLayout modes;
    private LinearLayout heading;
    private TextView handle;
    private ValueAnimator heightAnimation;
    private LocalDate day;
    private Mode mode;

    CalendarPanel(MainActivity app, LocalDate day, Mode mode) {
        this.app = app;
        this.day = day;
        this.mode = mode;
        for (JSONObject row : app.records().values()) {
            JSONObject data = row.optJSONObject("data");
            if (data == null) continue;
            String date = data.optString("local_date");
            if ("schedule".equals(row.optString("kind"))) {
                schedules.computeIfAbsent(date, key -> new ArrayList<>()).add(data);
            } else if ("mood".equals(row.optString("kind"))) {
                moods.put(date, data.optString("mood"));
            }
        }
        for (List<JSONObject> entries : schedules.values()) {
            entries.sort(Comparator.comparing(entry -> entry.optString("start_time")));
        }
    }

    void draw() {
        container = app.card(app.page());
        container.setPadding(app.dp(9), app.dp(9), app.dp(9), app.dp(4));
        heading = app.row(container);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        grid = app.column();
        container.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        handle = center("━━━━", 16, app.look.muted);
        handle.setContentDescription("拖动展开月历或收起为周历");
        container.addView(handle, new LinearLayout.LayoutParams(-1, app.dp(36)));
        handle.setOnClickListener(view -> changeMode(mode == Mode.MONTH ? Mode.WEEK : Mode.MONTH));
        addDragHandle();
        modes = app.row(container);
        render(false);
    }

    private void render(boolean animate) {
        int previousHeight = grid.getHeight();
        if (heightAnimation != null) heightAnimation.cancel();
        grid.getLayoutParams().height = -2;
        grid.removeAllViews();
        modes.removeAllViews();
        heading.removeAllViews();
        TextView caption = center(mode == Mode.YEAR ? day.getYear() + " 年" :
                day.getMonthValue() + " 月", 29, app.look.ink);
        caption.setGravity(Gravity.CENTER_VERTICAL);
        caption.setTypeface(app.look.face(app, true), Typeface.BOLD);
        caption.setSingleLine(true);
        caption.setAutoSizeTextTypeUniformWithConfiguration(13, 29, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        caption.setPadding(app.dp(7), 0, 0, 0);
        heading.addView(caption, new LinearLayout.LayoutParams(0, app.dp(49), 1));
        headerButton("‹", "上一页", () -> shift(-1));
        headerButton("今", "回到今天", () -> select(today, mode));
        headerButton("›", "下一页", () -> shift(1));
        headerButton("＋", "添加日程", () -> app.newRecord(1));
        if (mode == Mode.YEAR) drawYear();
        else if (mode != Mode.DAY) drawDates();
        handle.setVisibility(mode == Mode.YEAR || mode == Mode.DAY ? View.GONE : View.VISIBLE);
        String[] labels = {"年", "月", "周", "日"};
        for (Mode candidate : Mode.values()) {
            app.button(modes, labels[candidate.ordinal()], () -> changeMode(candidate), mode == candidate);
        }
        if (animate && previousHeight > 0 && app.look.animate()) {
            grid.measure(View.MeasureSpec.makeMeasureSpec(grid.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int end = grid.getMeasuredHeight();
            if (end == previousHeight) return;
            grid.getLayoutParams().height = previousHeight;
            heightAnimation = ValueAnimator.ofInt(previousHeight, end);
            heightAnimation.setDuration(225);
            heightAnimation.addUpdateListener(animation -> {
                int height = (int) animation.getAnimatedValue();
                grid.getLayoutParams().height = height == end ? -2 : height;
                grid.requestLayout();
            });
            heightAnimation.start();
        }
    }

    private void headerButton(String title, String description, Runnable action) {
        Button button = app.button(heading, title, action, "＋".equals(title));
        button.setContentDescription(description);
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) button.getLayoutParams();
        params.width = app.dp(42);
        params.height = app.dp(44);
        params.weight = 0;
        params.setMargins(app.dp(2), 0, app.dp(1), 0);
        button.setLayoutParams(params);
        button.setTextSize(19);
    }

    private void drawYear() {
        LinearLayout row = null;
        for (int month = 1; month <= 12; month++) {
            if ((month - 1) % 3 == 0) row = app.row(grid);
            LocalDate target = YearMonth.of(day.getYear(), month).atDay(1);
            app.button(row, month + " 月", () -> select(target, Mode.MONTH), day.getMonthValue() == month);
        }
    }

    private void drawDates() {
        LinearLayout weekdays = app.row(grid);
        for (int i = 0; i < 7; i++) {
            weekdays.addView(center(WEEKDAYS[i], 12, i >= 5 ? app.look.accent : app.look.muted),
                    new LinearLayout.LayoutParams(0, app.dp(33), 1));
        }
        YearMonth month = YearMonth.from(day);
        LocalDate first = mode == Mode.WEEK ? day : month.atDay(1);
        LocalDate start = weekStart(first);
        int count = mode == Mode.WEEK ? 7 : monthCells(month);
        LinearLayout row = null;
        for (int index = 0; index < count; index++) {
            if (index % 7 == 0) row = app.row(grid);
            LocalDate date = start.plusDays(index);
            LinearLayout cell = app.column();
            cell.setMinimumHeight(app.dp(89));
            cell.setPadding(app.dp(2), app.dp(2), app.dp(2), app.dp(4));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
            row.addView(cell, params);
            addDate(cell, date, month.equals(YearMonth.from(date)));
        }
    }

    private void addDate(LinearLayout cell, LocalDate date, boolean inMonth) {
        boolean selected = day.equals(date);
        boolean weekend = date.getDayOfWeek().getValue() >= DayOfWeek.SATURDAY.getValue();
        int ink = selected ? app.look.onSolid : !inMonth ? app.look.muted : weekend ? app.look.accent : app.look.ink;
        LinearLayout badge = app.column();
        badge.setGravity(Gravity.CENTER);
        if (selected || date.equals(today)) badge.setBackground(app.background(selected ? app.look.solid : app.look.soft, 12));
        cell.addView(badge, new LinearLayout.LayoutParams(-1, app.dp(44)));
        TextView number = center(Integer.toString(date.getDayOfMonth()), 17, ink);
        number.setTypeface(app.look.face(app, false), Typeface.BOLD);
        badge.addView(number);
        badge.addView(center(lunarLabel(date), 10, selected ? app.look.onSolid : app.look.muted));
        List<JSONObject> entries = schedules.get(date.toString());
        String mood = moods.get(date.toString());
        int count = entries == null ? 0 : entries.size();
        if (mood != null && count == 0) chip(cell, mood, app.tools().moodColor(mood));
        if (entries != null) {
            int max = count > 2 ? 1 : count;
            for (int i = 0; i < max; i++) chip(cell, entries.get(i).optString("title"), 0xffdcebea);
            if (count > 2) chip(cell, "+" + (count - 1), 0xffe9eee8);
        }
        if (!inMonth) cell.setAlpha(0.62f);
        cell.setContentDescription(date + "，" + count + " 条日程" + (mood == null ? "" : "，心情 " + mood));
        cell.setFocusable(true);
        cell.setOnClickListener(view -> select(date, mode));
        cell.setOnLongClickListener(view -> {
            select(date, mode);
            app.newRecord(1);
            return true;
        });
    }

    private void chip(LinearLayout cell, String title, int color) {
        TextView text = center(title, 10, 0xff193c34);
        text.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setPadding(app.dp(3), 0, app.dp(2), 0);
        text.setBackground(app.background(color, 5));
        LinearLayout.LayoutParams dimensions = new LinearLayout.LayoutParams(-1, app.dp(17));
        dimensions.topMargin = app.dp(2);
        cell.addView(text, dimensions);
    }

    private TextView center(String title, int size, int color) {
        TextView text = new TextView(app);
        text.setText(title);
        text.setGravity(Gravity.CENTER);
        text.setTextSize(size);
        text.setTypeface(app.look.face(app, false));
        text.setTextColor(color);
        text.setIncludeFontPadding(false);
        return text;
    }

    private void addDragHandle() {
        int threshold = Math.max(ViewConfiguration.get(app).getScaledTouchSlop(), app.dp(12));
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float down;

            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        down = event.getRawY();
                        view.getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        return true;
                    case MotionEvent.ACTION_UP:
                        view.getParent().requestDisallowInterceptTouchEvent(false);
                        float distance = event.getRawY() - down;
                        if (Math.abs(distance) < threshold) view.performClick();
                        else changeMode(distance > 0 ? Mode.MONTH : Mode.WEEK);
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        view.getParent().requestDisallowInterceptTouchEvent(false);
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    private void changeMode(Mode next) {
        if (next == mode) return;
        mode = next;
        app.selectCalendarDay(day, mode);
        render(true);
    }

    private void select(LocalDate date, Mode nextMode) {
        app.selectCalendarDay(date, nextMode);
        app.showRecords();
    }

    private void shift(int increment) {
        switch (mode) {
            case YEAR: select(day.plusYears(increment), mode); break;
            case MONTH: select(day.plusMonths(increment), mode); break;
            case WEEK: select(day.plusWeeks(increment), mode); break;
            case DAY: select(day.plusDays(increment), mode); break;
        }
    }

    static LocalDate weekStart(LocalDate date) {
        return date.minusDays(date.getDayOfWeek().getValue() - 1L);
    }

    static int monthCells(YearMonth month) {
        return (month.atDay(1).getDayOfWeek().getValue() - 1 + month.lengthOfMonth() + 6) / 7 * 7;
    }

    private String lunarLabel(LocalDate date) {
        lunar.setTimeInMillis(date.toEpochDay() * 86_400_000L + 43_200_000L);
        int lunarDay = lunar.get(ChineseCalendar.DAY_OF_MONTH);
        if (lunarDay != 1) return LUNAR_DAYS[lunarDay - 1];
        return (lunar.get(ChineseCalendar.IS_LEAP_MONTH) == 1 ? "闰" : "") +
                LUNAR_MONTHS[lunar.get(ChineseCalendar.MONTH)];
    }
}
