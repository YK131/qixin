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
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.Toast;

import org.json.JSONException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class CourseWidget extends AppWidgetProvider {
    static final String OPEN = "cn.qixin.sync.OPEN_TIMETABLE";
    private static final String MOVE = "cn.qixin.sync.WIDGET_DAY";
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

    @Override public void onReceive(Context context, Intent intent) {
        if (MOVE.equals(intent.getAction())) {
            int id = intent.getIntExtra("widget", -1);
            int step = intent.getIntExtra("step", 0);
            LocalDate today = LocalDate.now();
            int delta = step == 0 ? 0 : offset(context, id, today) + step;
            pages(context).edit().putLong("day" + id, today.toEpochDay())
                    .putInt("offset" + id, Math.max(-365, Math.min(365, delta))).apply();
            refresh(context);
        } else if (TICK.equals(intent.getAction())) {
            refresh(context);
        } else super.onReceive(context, intent);
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        refresh(context);
    }

    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        refresh(context);
    }

    @Override public void onDeleted(Context context, int[] ids) {
        SharedPreferences.Editor edit = pages(context).edit();
        for (int id : ids) edit.remove("day" + id).remove("offset" + id);
        edit.apply();
    }

    @Override public void onDisabled(Context context) {
        context.getSystemService(AlarmManager.class).cancel(tick(context));
    }

    private static PendingIntent tick(Context context) {
        return PendingIntent.getBroadcast(context, 0, new Intent(context, CourseWidget.class).setAction(TICK), FLAGS);
    }

    private static PendingIntent move(Context context, int id, int step) {
        Intent intent = new Intent(context, CourseWidget.class).setAction(MOVE)
                .setData(Uri.parse("qixin://widget/" + id + "/" + step))
                .putExtra("widget", id).putExtra("step", step);
        return PendingIntent.getBroadcast(context, 0, intent, FLAGS);
    }

    static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, CourseWidget.class));
        if (ids.length == 0) return;
        SharedPreferences storage = CourseStore.active(context);
        LocalDateTime now = LocalDateTime.now();
        LocalDate today = now.toLocalDate();
        LocalDate anchor = CourseStore.anchor(storage);
        List<Course> all;
        try { all = CourseStore.read(storage); }
        catch (JSONException | RuntimeException invalid) { all = new ArrayList<>(); }
        all.sort(Comparator.comparing(c -> c.start));
        for (int id : ids) {
            LocalDate date = today.plusDays(offset(context, id, today));
            Bundle options = manager.getAppWidgetOptions(id);
            int height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110);
            int width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250);
            int tall = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height);
            int wide = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width);
            RemoteViews portrait = render(context, id, all, anchor, date, now, width, tall);
            RemoteViews landscape = render(context, id, all, anchor, date, now, wide, height);
            manager.updateAppWidget(id, new RemoteViews(landscape, portrait));
        }

        // Non-wakeup refreshes never replace or trigger the user's course notifications.
        LocalDateTime boundary = today.plusDays(1).atStartOfDay();
        int week = Course.week(anchor, today);
        for (Course c : all) {
            if (c.day != today.getDayOfWeek().getValue() || !c.active(week)) continue;
            LocalDateTime start = today.atTime(c.start), end = today.atTime(c.end);
            if (start.isAfter(now) && start.isBefore(boundary)) boundary = start;
            if (end.isAfter(now) && end.isBefore(boundary)) boundary = end;
        }
        long when = boundary.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        if (CourseAlarm.exact(context)) {
            try { alarms.setExact(AlarmManager.RTC, when, tick(context)); return; }
            catch (SecurityException revoked) { /* use normal refresh */ }
        }
        alarms.set(AlarmManager.RTC, when, tick(context));
    }

    private static String location(Course course) {
        return course.room.isEmpty() ? "" : "  ·  " + course.room;
    }

    private static void weekStrip(Context context, RemoteViews view, int id, LocalDate date,
                                  LocalDate today, List<Course> all, int week) {
        boolean[] occupied = new boolean[7];
        for (Course course : all) if (course.active(week)) occupied[course.day - 1] = true;
        view.setViewVisibility(R.id.strip, View.VISIBLE);
        view.removeAllViews(R.id.strip);
        LocalDate monday = Course.monday(date);
        for (int i = 0; i < 7; i++) {
            LocalDate day = monday.plusDays(i);
            RemoteViews cell = new RemoteViews(context.getPackageName(), R.layout.course_widget_day);
            cell.setTextViewText(R.id.weekday, day.equals(today) ? "今" : Course.DAYS[i].substring(1));
            cell.setTextViewText(R.id.number, Integer.toString(day.getDayOfMonth()));
            cell.setViewVisibility(R.id.dot, occupied[i] ? View.VISIBLE : View.INVISIBLE);
            cell.setContentDescription(R.id.cell, day.format(DATE) + Course.DAYS[i] + (occupied[i] ? " 有课" : " 无课"));
            if (day.equals(date)) {
                cell.setInt(R.id.cell, "setBackgroundResource", R.drawable.course_focus);
                cell.setTextColor(R.id.weekday, 0xffe0f3ea);
                cell.setTextColor(R.id.number, 0xffffffff);
                cell.setImageViewResource(R.id.dot, R.drawable.course_badge);
            } else {
                if (day.equals(today)) cell.setInt(R.id.cell, "setBackgroundResource", R.drawable.course_badge);
                cell.setOnClickPendingIntent(R.id.cell, move(context, id, i + 1 - date.getDayOfWeek().getValue()));
            }
            view.addView(R.id.strip, cell);
        }
    }

    private static RemoteViews render(Context context, int id, List<Course> all, LocalDate anchor,
                                      LocalDate date, LocalDateTime now, int width, int height) {
        RemoteViews view = new RemoteViews(context.getPackageName(), R.layout.course_widget);
        boolean today = date.equals(now.toLocalDate());
        int day = date.getDayOfWeek().getValue();
        int week = Course.week(anchor, date);
        view.setTextViewText(R.id.day, date.format(DATE) + " " + Course.DAYS[day - 1]);
        String parity = week % 2 == 1 ? "单周" : "双周";
        view.setTextViewText(R.id.week, week < 1 ? "开学前" : width < 286 ? (width < 245 ? parity : week + " · " + parity) : "第 " + week + " 周 · " + parity);
        view.setOnClickPendingIntent(R.id.previous, move(context, id, -1));
        view.setOnClickPendingIntent(R.id.today, move(context, id, 0));
        view.setOnClickPendingIntent(R.id.following, move(context, id, 1));
        Intent open = new Intent(context, MainActivity.class).setAction(OPEN).putExtra("date", date.toEpochDay())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        view.setOnClickPendingIntent(R.id.board, PendingIntent.getActivity(context, id, open, FLAGS));

        List<Course> daily = new ArrayList<>();
        Course focus = null, next = null;
        LocalDateTime soonest = LocalDateTime.MAX;
        for (Course course : all) {
            if (course.day == day && course.active(week)) {
                daily.add(course);
                if (focus == null && (!today || now.toLocalTime().isBefore(course.end))) focus = course;
            }
            if (today) {
                LocalDateTime start = course.next(anchor, now);
                if (start != null && start.isBefore(soonest)) { next = course; soonest = start; }
            }
        }
        String title, details, status;
        if (focus != null) {
            title = focus.title;
            details = focus.time() + location(focus);
            status = !today ? "共 " + daily.size() + " 节" :
                    now.toLocalTime().isBefore(focus.start) ? "下一节" : "上课中";
        } else if (today && next != null) {
            title = next.title;
            String when = date.plusDays(1).equals(soonest.toLocalDate()) ? "明天" : soonest.format(DATE);
            status = daily.isEmpty() ? "今日无课" : "今日已结束";
            details = when + "  " + next.time() + location(next);
        } else {
            title = all.isEmpty() ? "还没有课程" : !daily.isEmpty() ? "今天的课已结束" :
                    today ? "今天没有课" : "当天没有课";
            details = all.isEmpty() ? "点此添加课程或导入截图" : "点此查看完整课表";
            status = "栖心课表";
        }
        view.setTextViewText(R.id.subject, title);
        view.setTextViewText(R.id.details, details);
        view.setTextViewText(R.id.status, status);
        view.removeAllViews(R.id.rows);
        float scale = Math.max(1f, context.getResources().getConfiguration().fontScale);
        int extra = height - 106 - Math.round((scale - 1f) * 52);
        if (extra >= 56 && scale <= 1.3f) {
            weekStrip(context, view, id, date, now.toLocalDate(), all, week);
            extra -= 56;
        }
        int slots = Math.min(10, Math.max(0, extra / 36));
        if (focus != null) daily.remove(focus);
        if (today) daily.sort(Comparator.comparing(c -> !now.toLocalTime().isBefore(c.end)));
        for (int i = 0; i < Math.min(slots, daily.size()); i++) {
            Course c = daily.get(i);
            RemoteViews row = new RemoteViews(context.getPackageName(), R.layout.course_widget_row);
            row.setTextViewText(R.id.slot, c.start.format(Course.CLOCK));
            String ended = today && !now.toLocalTime().isBefore(c.end) ? "已结束 · " : "";
            row.setTextViewText(R.id.lesson, ended + c.title + location(c));
            view.addView(R.id.rows, row);
        }
        return view;
    }
}
