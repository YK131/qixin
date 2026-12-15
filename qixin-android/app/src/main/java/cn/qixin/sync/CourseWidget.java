package cn.qixin.sync;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.SizeF;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.Toast;

import org.json.JSONException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class CourseWidget extends AppWidgetProvider {
    static final String OPEN = "cn.qixin.sync.OPEN_TIMETABLE";
    private static final String MOVE = "cn.qixin.sync.WIDGET_DAY";
    private static final String CYCLE = "cn.qixin.sync.WIDGET_COURSE";
    private static final String SWITCH = "cn.qixin.sync.WIDGET_SWITCH";
    private static final int DAY = 0, WEEK = 1, EXAMS = 2, MORE = 3;
    private static final String TICK = "cn.qixin.sync.WIDGET_REFRESH";
    private static final int FLAGS = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("M月d日", Locale.CHINA);

    static void pin(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        try {
            if (manager.isRequestPinAppWidgetSupported() &&
                    manager.requestPinAppWidget(new ComponentName(context, CourseWidget.class), null, null)) return;
        } catch (IllegalStateException | SecurityException unavailable) { /* launcher requires manual placement */ }
        Toast.makeText(context, "请长按桌面空白处，在小组件中选择「栖心课表」", Toast.LENGTH_LONG).show();
    }

    private static SharedPreferences pages(Context context) {
        return context.getSharedPreferences("course-widget-days", Context.MODE_PRIVATE);
    }

    // Each widget browses independently. All return to today after midnight.
    private static int offset(Context context, int id, LocalDate today) {
        SharedPreferences state = pages(context);
        return state.getLong("day" + id, -1) == today.toEpochDay() ? state.getInt("offset" + id, 0) : 0;
    }

    private static int part(SharedPreferences state, int id, LocalDate today) {
        return state.getLong("day" + id, -1) == today.toEpochDay() ? state.getInt("part" + id, 0) : 0;
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (SWITCH.equals(intent.getAction())) {
            int id = intent.getIntExtra("widget", -1);
            int mode = intent.getIntExtra("mode", DAY);
            SharedPreferences state = pages(context);
            if (mode == MORE) {
                LocalDate today = LocalDate.now();
                state.edit().putLong("day" + id, today.toEpochDay())
                        .putInt("offset" + id, offset(context, id, today))
                        .putInt("part" + id, part(state, id, today) + 1).apply();
            } else {
                state.edit().putInt("mode" + id, mode).remove("part" + id).apply();
            }
            refresh(context, id);
        } else if (MOVE.equals(intent.getAction())) {
            int id = intent.getIntExtra("widget", -1);
            int step = intent.getIntExtra("step", 0);
            LocalDate today = LocalDate.now();
            int delta = step == 0 ? 0 : offset(context, id, today) + step;
            pages(context).edit().remove("part" + id).remove("course" + id).putLong("day" + id, today.toEpochDay())
                    .putInt("offset" + id, Math.max(-365, Math.min(365, delta))).apply();
            refresh(context, id);
        } else if (CYCLE.equals(intent.getAction())) {
            int id = intent.getIntExtra("widget", -1);
            pages(context).edit().putString("course" + id, intent.getStringExtra("selection")).apply();
            refresh(context, id);
        } else if (TICK.equals(intent.getAction())) {
            refresh(context);
        } else super.onReceive(context, intent);
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        refresh(context);
    }

    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        refresh(context, id);
    }

    @Override public void onDeleted(Context context, int[] ids) {
        SharedPreferences.Editor edit = pages(context).edit();
        for (int id : ids) edit.remove("day" + id).remove("offset" + id).remove("course" + id)
                .remove("part" + id).remove("mode" + id);
        edit.apply();
    }

    @Override public void onDisabled(Context context) {
        context.getSystemService(AlarmManager.class).cancel(tick(context));
    }

    private static PendingIntent tick(Context context) {
        return PendingIntent.getBroadcast(context, 0, new Intent(context, CourseWidget.class).setAction(TICK), FLAGS);
    }

    private static PendingIntent mode(Context context, int id, int mode) {
        Intent intent = new Intent(context, CourseWidget.class).setAction(SWITCH)
                .setData(Uri.parse("qixin://widget/mode/" + id + "/" + mode))
                .putExtra("widget", id).putExtra("mode", mode);
        return PendingIntent.getBroadcast(context, 0, intent, FLAGS);
    }

    private static PendingIntent move(Context context, int id, int step) {
        Intent intent = new Intent(context, CourseWidget.class).setAction(MOVE)
                .setData(Uri.parse("qixin://widget/" + id + "/" + step))
                .putExtra("widget", id).putExtra("step", step);
        return PendingIntent.getBroadcast(context, 0, intent, FLAGS);
    }

    private static PendingIntent cycle(Context context, int id, String selection) {
        Intent intent = new Intent(context, CourseWidget.class).setAction(CYCLE)
                .putExtra("widget", id).putExtra("selection", selection);
        return PendingIntent.getBroadcast(context, id, intent, FLAGS);
    }

    private static PendingIntent open(Context context, int id, LocalDate date) {
        Intent intent = new Intent(context, MainActivity.class).setAction(OPEN)
                .setData(Uri.parse("qixin://timetable/" + id + "/" + date.toEpochDay()))
                .putExtra("date", date.toEpochDay())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(context, id, intent, FLAGS);
    }

    static void refresh(Context context) {
        refresh(context, AppWidgetManager.INVALID_APPWIDGET_ID);
    }

    private static void refresh(Context context, int widgetId) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        boolean allWidgets = widgetId == AppWidgetManager.INVALID_APPWIDGET_ID;
        int[] ids = allWidgets ? manager.getAppWidgetIds(new ComponentName(context, CourseWidget.class))
                : new int[]{widgetId};
        if (ids.length == 0) return;
        SharedPreferences storage = CourseStore.active(context);
        LocalDateTime now = LocalDateTime.now();
        LocalDate today = now.toLocalDate();
        LocalDate anchor = CourseStore.anchor(storage);
        List<Course> all;
        try { all = Course.effective(CourseStore.read(storage)); }
        catch (JSONException | RuntimeException invalid) { all = new ArrayList<>(); }
        List<StudyItem> study = new ArrayList<>();
        if (new WidgetStyle(context).exams) {
            try { study = CourseStore.study(storage); }
            catch (JSONException | RuntimeException invalid) { /* Keep courses visible. */ }
        }
        String account = CourseStore.activeScope(context);
        for (int id : ids) {
            LocalDate date = today.plusDays(offset(context, id, today));
            Bundle options = manager.getAppWidgetOptions(id);
            WidgetSchedule schedule = new WidgetSchedule(all, anchor, date, now, account,
                    pages(context).getString("course" + id, ""), study);
            if (schedule.exams.isEmpty() && pages(context).getInt("mode" + id, DAY) == EXAMS)
                pages(context).edit().remove("mode" + id).apply();
            manager.updateAppWidget(id, layouts(context, id, schedule, all.isEmpty(), options));
        }

        // Paging and resizing one widget do not change the shared schedule.
        if (!allWidgets) return;
        // Non-wakeup refreshes never replace or trigger the user's course notifications.
        LocalDateTime boundary = today.plusDays(1).atStartOfDay();
        for (StudyItem item : study) {
            if (item.exam && !item.done && item.due.isAfter(now) && item.due.isBefore(boundary))
                boundary = item.due;
        }
        int week = Course.week(anchor, today);
        for (Course c : all) {
            if (c.day != today.getDayOfWeek().getValue() || !c.active(week)) continue;
            LocalDateTime start = today.atTime(c.start), end = today.atTime(c.end);
            if (start.isAfter(now) && start.isBefore(boundary)) boundary = start;
            if (end.isAfter(now) && end.isBefore(boundary)) boundary = end;
            if (!start.isAfter(now) && end.isAfter(now)) {
                LocalDateTime minute = now.withSecond(0).withNano(0).plusMinutes(1);
                if (minute.isBefore(boundary)) boundary = minute;
            }
        }
        long when = boundary.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (CourseAlarm.exact(context)) {
            try { alarms.setExact(AlarmManager.RTC, when, tick(context)); return; }
            catch (SecurityException revoked) { /* use normal refresh */ }
        }
        alarms.set(AlarmManager.RTC, when, tick(context));
    }

    private static RemoteViews layouts(Context context, int id, WidgetSchedule schedule, boolean empty,
                                       Bundle options) {
        return responsive(options, (width, height) -> render(context, id, schedule, empty, width, height));
    }

    interface Renderer { RemoteViews render(int width, int height); }

    static RemoteViews responsive(Bundle options, Renderer renderer) {
        if (Build.VERSION.SDK_INT >= 31) {
            List<SizeF> sizes = options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES);
            if (sizes != null && !sizes.isEmpty() && sizes.size() <= 16) {
                Map<SizeF, RemoteViews> views = new LinkedHashMap<>();
                for (SizeF size : sizes) {
                    if (size == null || size.getWidth() <= 0 || size.getHeight() <= 0) continue;
                    views.put(size, renderer.render((int) size.getWidth(), (int) size.getHeight()));
                }
                if (!views.isEmpty()) return new RemoteViews(views);
            }
        }
        int height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110);
        int width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250);
        int tall = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height);
        int wide = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width);
        return new RemoteViews(renderer.render(wide, height),
                renderer.render(width, tall));
    }

    private static String location(Course course) {
        return course.room.isEmpty() ? "" : "  ·  " + course.room;
    }

    private static void weekStrip(Context context, RemoteViews view, int id, LocalDate date,
                                  LocalDate today, boolean[] occupied, WidgetStyle style) {
        view.removeAllViews(R.id.strip);
        LocalDate monday = Course.monday(date);
        for (int i = 0; i < 7; i++) {
            LocalDate day = monday.plusDays(i);
            RemoteViews cell = new RemoteViews(context.getPackageName(), R.layout.course_widget_day);
            cell.setTextViewText(R.id.weekday, day.equals(today) ? "今" : Course.DAYS[i].substring(1));
            cell.setTextViewText(R.id.number, Integer.toString(day.getDayOfMonth()));
            cell.setViewVisibility(R.id.dot, occupied[i] ? View.VISIBLE : View.INVISIBLE);
            cell.setContentDescription(R.id.cell, day.format(DATE) + Course.DAYS[i] + (occupied[i] ? " 有课" : " 无课"));
            cell.setImageViewResource(R.id.dot, style.focus);
            if (day.equals(date)) {
                cell.setInt(R.id.cell, "setBackgroundResource", style.focus);
                cell.setTextColor(R.id.weekday, 0xffffffff);
                cell.setTextColor(R.id.number, 0xffffffff);
                cell.setImageViewResource(R.id.dot, style.badge);
            } else {
                cell.setTextColor(R.id.weekday, day.equals(today) ? style.badgeInk : style.secondary);
                cell.setTextColor(R.id.number, day.equals(today) ? 0xff18352d : style.ink);
                if (style.dark && !day.equals(today)) cell.setImageViewResource(R.id.dot, style.badge);
                if (day.equals(today)) cell.setInt(R.id.cell, "setBackgroundResource", style.badge);
                cell.setOnClickPendingIntent(R.id.cell, move(context, id, i + 1 - date.getDayOfWeek().getValue()));
            }
            view.addView(R.id.strip, cell);
        }
    }

    static RemoteViews render(Context context, int id, WidgetSchedule page, boolean empty,
                                      int width, int height) {
        boolean mini = width < 218;
        WidgetStyle style = new WidgetStyle(context);
        style.colors.assign(page.all);
        int mode = pages(context).getInt("mode" + id, DAY);
        if (mode == WEEK && !mini) return weekView(context, id, page, style, width, height);
        if (mode == EXAMS && !page.exams.isEmpty()) return examView(context, id, page, style, width, height);
        RemoteViews view = new RemoteViews(context.getPackageName(),
                mini ? R.layout.course_widget_mini : R.layout.course_widget);
        background(view, style);
        view.setTextColor(R.id.mode, style.accent);
        view.setViewVisibility(R.id.mode, mini && page.exams.isEmpty() ? View.GONE : View.VISIBLE);
        view.setOnClickPendingIntent(R.id.mode, mode(context, id, mini ? EXAMS : WEEK));
        view.setTextColor(R.id.day, style.ink);
        view.setTextColor(R.id.subject, page.focus == null ? style.ink :
                style.colors.text(page.focus.title, style.dark));
        view.setTextColor(R.id.details, style.secondary);
        view.setTextColor(R.id.countdown, style.accent);
        LocalDate date = page.date;
        float scale = Math.max(1f, context.getResources().getConfiguration().fontScale);
        boolean compact = width < 268 || width / scale < 230;
        String weekday = Course.DAYS[date.getDayOfWeek().getValue() - 1];
        String shortDate = date.getMonthValue() + "/" + date.getDayOfMonth();
        long remaining = page.countdownMillis();
        boolean ticking = remaining > 0;
        boolean active = page.current();
        String day = (compact ? shortDate : date.format(DATE)) + " " + weekday;
        if (mini) day = page.today ? "今天" : shortDate;
        else if (ticking && width < 350) day = weekday;
        view.setViewVisibility(R.id.day, !mini && ticking && width < 244 ? View.GONE : View.VISIBLE);
        view.setTextViewText(R.id.day, day);
        view.setContentDescription(R.id.day, date.format(DATE) + " " + weekday);
        view.setOnClickPendingIntent(R.id.board, open(context, id, date));
        if (!mini) {
            String parity = page.week % 2 == 1 ? "单周" : "双周";
            String week = page.week < 1 ? "开学前" : width >= 312 * scale ? "第 " + page.week + " 周 · " + parity
                    : compact ? parity : page.week + " · " + parity;
            view.setTextViewText(R.id.week, week);
            view.setTextColor(R.id.week, style.secondary);
            view.setViewVisibility(R.id.week, ticking ? View.GONE :
                    width < 150 + 104 * scale ? View.INVISIBLE : View.VISIBLE);
            for (int control : new int[]{R.id.previous, R.id.today, R.id.following})
                view.setTextColor(control, style.accent);
            view.setOnClickPendingIntent(R.id.previous, move(context, id, -1));
            view.setOnClickPendingIntent(R.id.today, move(context, id, 0));
            view.setOnClickPendingIntent(R.id.following, move(context, id, 1));
        }
        view.setViewVisibility(R.id.countdown, ticking ? View.VISIBLE : View.GONE);
        view.setChronometerCountDown(R.id.countdown, true);
        boolean tight = mini ? width < 126 : width < 268;
        String format = (tight ? "" : "距") + (active ? "下课 " : "上课 ") + "%s";
        view.setChronometer(R.id.countdown, SystemClock.elapsedRealtime() + remaining, format, ticking);
        textSize(view, R.id.countdown, tight ? 10 : width < 340 ? 12 : 13);
        view.setViewVisibility(R.id.progress, active ? View.VISIBLE : View.GONE);
        view.setProgressBar(R.id.progress, 100, page.percent(), false);
        view.setContentDescription(R.id.progress, "课程进度 " + page.percent() + "%");

        Course focus = page.focus;
        String title, details;
        if (focus != null) {
            title = focus.title;
            String when = date.equals(page.focusDate) ? "" : date.plusDays(1).equals(page.focusDate)
                    ? "明天  " : page.focusDate.format(DATE) + "  ";
            details = when + focus.time() + location(focus);
            if (mini && width < 155) details = focus.time();
            if (mini && !when.isEmpty()) details = when + focus.start.format(Course.CLOCK);
        } else {
            title = empty ? "还没有课程" : !page.daily.isEmpty() ? "今天的课已结束" :
                    page.today ? "今天没有课" : "当天没有课";
            details = empty ? "点此添加课程或导入截图" : "点此查看完整课表";
        }
        PendingIntent target = open(context, id, page.focusDate);
        view.setOnClickPendingIntent(R.id.course, target);
        view.setContentDescription(R.id.course, title + "，" + details + "，打开课表");
        view.setTextViewText(R.id.subject, style.styled(title));
        view.setTextViewText(R.id.details, style.styled(details));

        String status = empty ? "栖心课表" : page.status();
        boolean canCycle = page.nextSelection != null;
        if (canCycle) {
            if (page.index < page.daily.size()) {
                if (!status.isEmpty()) status += "  ";
                status += (page.index + 1) + "/" + page.daily.size();
            }
            status += "  ›";
        }
        if (mini && canCycle) status = page.index < page.daily.size() ?
                (page.index + 1) + "/" + page.daily.size() + " ›" : "回看 ›";
        else if (mini && status.length() > 3) status = empty ? "课表" : "无课";
        view.setTextViewText(R.id.status, status);
        view.setContentDescription(R.id.switcher, canCycle ? status + "，切换课程" : status + "，打开课表");
        view.setOnClickPendingIntent(R.id.switcher, canCycle ? cycle(context, id, page.nextSelection) : target);
        view.setInt(R.id.status, "setBackgroundResource", active ? style.focus : style.badge);
        view.setTextColor(R.id.status, active ? 0xffffffff : style.badgeInk);

        if (mini) {
            textSize(view, R.id.subject, (width < 130 ? 15 : 16) * Math.min(style.scale(), height < 116 ? 1.05f : 1.15f));
            textSize(view, R.id.details, width < 130 ? 11 : 12);
            return view;
        }

        // Constrain only the compact header and hero. Larger widgets retain scaled text.
        float headerScale = Math.min(scale, Math.max(1f, (width - 132) / (compact ? 72f : 98f)));
        float textScale = Math.min(scale, Math.max(1f, Math.min((height - 54) / 48f, width / 208f)));
        if (ticking) headerScale = 1f;
        textSize(view, R.id.day, (compact ? 13 : 14) * headerScale);
        textSize(view, R.id.week, 12 * headerScale);
        float titleScale = Math.min(textScale * style.scale(), Math.max(1.05f, (height - 44) / 50f));
        textSize(view, R.id.subject, (compact ? 17 : 19) * titleScale);
        textSize(view, R.id.status, (compact ? 11 : 12) * textScale);
        textSize(view, R.id.details, (compact ? 13 : 14) * textScale);

        view.removeAllViews(R.id.rows);
        int extra = height - 106 - Math.round((textScale - 1f) * 48);
        boolean strip = extra >= 56 && scale <= 1.3f && width >= 220 * scale;
        view.setViewVisibility(R.id.strip, strip ? View.VISIBLE : View.GONE);
        if (strip) {
            weekStrip(context, view, id, date, page.now.toLocalDate(), page.occupied, style);
            extra -= 56;
        }
        boolean banner = !page.exams.isEmpty() && extra >= 30;
        view.setViewVisibility(R.id.exam_banner, banner ? View.VISIBLE : View.GONE);
        if (banner) {
            StudyItem exam = page.exams.get(0);
            view.setTextViewText(R.id.exam_banner, "考试 · " + exam.state(page.now) + "  "
                    + exam.due.format(Course.CLOCK) + "  " + exam.title + " ›");
            view.setTextColor(R.id.exam_banner, style.accent);
            textSize(view, R.id.exam_banner, 13 * style.scale());
            view.setOnClickPendingIntent(R.id.exam_banner, mode(context, id, EXAMS));
            extra -= 30;
        }
        int slots = Math.min(10, Math.max(0, extra / 36));
        for (int i = 0; i < Math.min(slots, page.rows.size()); i++) {
            Course c = page.rows.get(i);
            RemoteViews row = new RemoteViews(context.getPackageName(), R.layout.course_widget_row);
            row.setTextViewText(R.id.slot, style.styled(c.start.format(Course.CLOCK)));
            boolean ended = page.ended(c);
            String phase = ended ? "已结束 · " : page.inProgress(c) ? "上课中 · " : "";
            row.setTextViewText(R.id.lesson, style.styled(phase + c.title + location(c)));
            row.setTextColor(R.id.slot, ended ? style.secondary : style.accent);
            row.setTextColor(R.id.lesson, style.colors.text(c.title, style.dark));
            textSize(row, R.id.slot, 13 * Math.min(scale, 1.5f));
            textSize(row, R.id.lesson, 14 * Math.min(scale * style.scale(), 1.5f));
            view.addView(R.id.rows, row);
        }
        return view;
    }

    private static void background(RemoteViews view, WidgetStyle style) {
        view.setImageViewResource(R.id.backdrop, style.background);
        view.setInt(R.id.backdrop, "setColorFilter", style.tint);
        view.setInt(R.id.backdrop, "setImageAlpha", style.opacity * 255 / 100);
    }

    private static RemoteViews weekView(Context context, int id, WidgetSchedule page,
                                        WidgetStyle style, int width, int height) {
        RemoteViews view = new RemoteViews(context.getPackageName(), R.layout.course_widget_week);
        background(view, style);
        for (int control : new int[]{R.id.mode, R.id.previous, R.id.today, R.id.following, R.id.exam_mode})
            view.setTextColor(control, style.accent);
        view.setOnClickPendingIntent(R.id.mode, mode(context, id, DAY));
        view.setOnClickPendingIntent(R.id.previous, move(context, id, -7));
        view.setOnClickPendingIntent(R.id.today, move(context, id, 0));
        view.setOnClickPendingIntent(R.id.following, move(context, id, 7));
        view.setViewVisibility(R.id.exam_mode, page.exams.isEmpty() ? View.GONE : View.VISIBLE);
        view.setOnClickPendingIntent(R.id.exam_mode, mode(context, id, EXAMS));

        LocalDate monday = Course.monday(page.date);
        LocalDate today = page.now.toLocalDate();
        int max = 0;
        for (List<Course> lessons : page.days) max = Math.max(max, lessons.size());
        int slots = Math.max(1, Math.min(Math.min(max, 6), (height - 64) / (width < 300 ? 54 : 45)));
        int count = page.weekPages(slots);
        int position = Math.floorMod(part(pages(context), id, today), count);
        String label = page.week < 1 ? "开学前" : "第" + page.week + "周";
        if (max == 0) label = width >= 268 ? label + " · 无课" : "无课";
        if (count > 1) label = (width < 270 ? "" : label + "  ") + (position + 1) + "/" + count + " ›";
        else if (width >= 296) label = monday.getMonthValue() + "/" + monday.getDayOfMonth() + " · " + label;
        view.setTextColor(R.id.week, style.ink);
        view.setTextViewText(R.id.week, label);
        view.setContentDescription(R.id.week, count > 1 ? label + "，切换更多课程" : label + "，打开课表");
        view.setOnClickPendingIntent(R.id.week, count > 1 ? mode(context, id, MORE) : open(context, id, page.date));
        view.removeAllViews(R.id.columns);
        float available = (width - 14) / 7f - 4;
        float blockHeight = (height - 64) / (float) slots - 3;
        float timeFont = Math.min(available / 3.1f, 10 * style.scale());
        float space = Math.max(10, blockHeight - 1.4f * timeFont - 2);
        int lines = space >= 43 ? 3 : space >= 27 || (available < 40 && space >= 23) ? 2 : 1;
        float font = Math.min(Math.min(available / 2, space / (1.35f * lines)), 12 * style.scale());
        if (lines == 1 && available >= 40) font = Math.min(font, (available - 1) / 4);
        for (int d = 0; d < 7; d++) {
            LocalDate date = monday.plusDays(d);
            RemoteViews column = new RemoteViews(context.getPackageName(), R.layout.course_widget_column);
            String name = date.equals(today) ? "今" : Course.DAYS[d].substring(1);
            column.setTextViewText(R.id.weekday, name + " " + date.getDayOfMonth());
            textSize(column, R.id.weekday, Math.min(available / 2.5f, 12 * style.scale()));
            column.setTextColor(R.id.weekday, date.equals(today) ? 0xffffffff : style.secondary);
            if (date.equals(today)) column.setInt(R.id.weekday, "setBackgroundResource", style.focus);
            column.setOnClickPendingIntent(R.id.column, open(context, id, date));
            List<Course> lessons = page.days.get(d);
            StringBuilder description = new StringBuilder(date.format(DATE)).append(Course.DAYS[d]);
            if (lessons.isEmpty()) description.append("，无课");
            column.removeAllViews(R.id.blocks);
            for (int i = 0; i < slots; i++) {
                RemoteViews block = new RemoteViews(context.getPackageName(), R.layout.course_widget_block);
                int index = position * slots + i;
                if (index < lessons.size()) {
                    Course c = lessons.get(index);
                    description.append("，").append(c.time()).append(" ").append(c.title);
                    block.setInt(R.id.block, "setBackgroundResource", style.colors.chip(c.title));
                    int color = style.colors.text(c.title, false);
                    block.setTextColor(R.id.lesson, color);
                    block.setTextColor(R.id.slot, color);
                    block.setTextViewText(R.id.lesson, style.styled(c.title));
                    block.setInt(R.id.lesson, "setMaxLines", lines);
                    block.setTextViewText(R.id.slot, style.styled(c.start.format(Course.CLOCK)));
                    textSize(block, R.id.lesson, font);
                    textSize(block, R.id.slot, timeFont);
                } else if (i == 0 && lessons.isEmpty()) {
                    block.setTextColor(R.id.lesson, style.secondary);
                    block.setTextViewText(R.id.lesson, "—");
                    textSize(block, R.id.lesson, 11);
                } else block.setViewVisibility(R.id.block, View.INVISIBLE);
                column.addView(R.id.blocks, block);
            }
            column.setContentDescription(R.id.column, description.toString());
            view.addView(R.id.columns, column);
        }
        return view;
    }

    private static RemoteViews examView(Context context, int id, WidgetSchedule page,
                                        WidgetStyle style, int width, int height) {
        RemoteViews view = new RemoteViews(context.getPackageName(), R.layout.course_widget_exam);
        background(view, style);
        boolean mini = width < 218;
        view.setOnClickPendingIntent(R.id.mode, mode(context, id, DAY));
        view.setOnClickPendingIntent(R.id.week, mode(context, id, WEEK));
        view.setViewVisibility(R.id.week, mini ? View.GONE : View.VISIBLE);
        view.setTextColor(R.id.mode, style.accent);
        view.setTextColor(R.id.week, style.accent);
        view.setTextColor(R.id.subject, style.ink);
        view.setTextColor(R.id.details, style.secondary);
        view.setTextColor(R.id.status, style.accent);
        view.setTextColor(R.id.countdown, style.accent);
        StudyItem exam = page.exams.get(0);
        Intent show = new Intent(context, MainActivity.class).setAction(OPEN)
                .setData(Uri.parse("qixin://exams/" + id)).putExtra("study", true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        view.setOnClickPendingIntent(R.id.board, PendingIntent.getActivity(context, id, show, FLAGS));
        long days = java.time.temporal.ChronoUnit.DAYS.between(page.now.toLocalDate(), exam.due.toLocalDate());
        String left = days == 0 ? "今天" : days + " 天";
        view.setTextViewText(R.id.status, mini ? left : "最近考试  ·  " + (days == 0 ? left : "还有 " + left));
        view.setTextViewText(R.id.subject, style.styled(exam.title));
        view.setTextViewText(R.id.details, style.styled(exam.due.format(DATE) + "  " + exam.due.format(Course.CLOCK)));
        float scale = Math.min(style.scale(), height < 122 ? 1 : 1.15f);
        textSize(view, R.id.subject, (mini ? 15 : 20) * scale);
        textSize(view, R.id.status, mini ? 12 : 14 * scale);
        textSize(view, R.id.details, (mini ? 11 : 13) * scale);
        textSize(view, R.id.countdown, (mini ? 12 : 14) * scale);
        view.setViewVisibility(R.id.countdown, days == 0 ? View.VISIBLE : View.GONE);
        long remaining = java.time.Duration.between(page.now, exam.due).toMillis();
        view.setChronometerCountDown(R.id.countdown, true);
        view.setChronometer(R.id.countdown, SystemClock.elapsedRealtime() + remaining,
                mini ? "%s" : "距开考 %s", days == 0);
        view.removeAllViews(R.id.rows);
        int slots = Math.min(6, (height - 124) / 36);
        for (int i = 1; i <= slots && i < page.exams.size(); i++) {
            StudyItem next = page.exams.get(i);
            RemoteViews row = new RemoteViews(context.getPackageName(), R.layout.course_widget_row);
            row.setTextViewText(R.id.slot, next.due.format(DATE));
            row.setTextViewText(R.id.lesson, style.styled(next.title));
            row.setTextColor(R.id.slot, style.accent);
            row.setTextColor(R.id.lesson, style.ink);
            textSize(row, R.id.slot, mini ? 10 : 12 * scale);
            textSize(row, R.id.lesson, mini ? 11 : 14 * scale);
            view.addView(R.id.rows, row);
        }
        return view;
    }

    private static void textSize(RemoteViews view, int id, float dp) {
        view.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, dp);
    }
}
