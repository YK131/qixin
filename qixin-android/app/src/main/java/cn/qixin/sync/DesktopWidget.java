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
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;

public abstract class DesktopWidget extends AppWidgetProvider {
    static final String OPEN = "cn.qixin.sync.DESKTOP_OPEN";
    private static final String UPDATE = "cn.qixin.sync.DESKTOP_TICK";
    private static final String BUTTON = "cn.qixin.sync.DESKTOP_BUTTON";
    private static final int FLAGS = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

    // Each type has its own launcher entry. Instance state is keyed by the host's widget ID.
    public static final class Today extends DesktopWidget {}
    public static final class Month extends DesktopWidget {}
    public static final class Tasks extends DesktopWidget {}
    public static final class Agenda extends DesktopWidget {}
    public static final class Homework extends DesktopWidget {}
    public static final class Exams extends DesktopWidget {}
    public static final class Focus extends DesktopWidget {}
    public static final class Reading extends DesktopWidget {}
    public static final class Glow extends DesktopWidget {}
    public static final class Weather extends DesktopWidget {}
    public static final class News extends DesktopWidget {}
    public static final class Mood extends DesktopWidget {}
    public static final class Inbox extends DesktopWidget {}
    public static final class Quick extends DesktopWidget {}

    enum Kind {
        TODAY(Today.class, "今日概览", R.drawable.nav_today, R.string.desk_today_desc),
        MONTH(Month.class, "月历", R.drawable.nav_calendar, R.string.desk_month_desc),
        TASKS(Tasks.class, "今日待办", R.drawable.desk_check, R.string.desk_tasks_desc),
        AGENDA(Agenda.class, "近日日程", R.drawable.nav_calendar, R.string.desk_agenda_desc),
        HOMEWORK(Homework.class, "作业清单", R.drawable.nav_notes, R.string.desk_homework_desc),
        EXAMS(Exams.class, "考试倒计时", R.drawable.nav_calendar, R.string.desk_exams_desc),
        FOCUS(Focus.class, "专注计时", R.drawable.desk_timer, R.string.desk_focus_desc),
        READING(Reading.class, "今日一签", R.drawable.nav_notes, R.string.desk_reading_desc),
        GLOW(Glow.class,"火烧云",R.drawable.desk_sun,R.string.desk_glow_desc),
        WEATHER(Weather.class, "本地天气", R.drawable.desk_sun, R.string.desk_weather_desc),
        NEWS(News.class, "学院公告", R.drawable.desk_news, R.string.desk_news_desc),
        MOOD(Mood.class, "心情足迹", R.drawable.desk_heart, R.string.desk_mood_desc),
        INBOX(Inbox.class, "待办收件箱", R.drawable.desk_inbox, R.string.desk_inbox_desc),
        QUICK(Quick.class, "快捷操作", R.drawable.nav_tools, R.string.desk_quick_desc);

        final Class<? extends DesktopWidget> provider;
        final String label;
        final int icon, description;
        Kind(Class<? extends DesktopWidget> provider, String label, int icon, int description) {
            this.provider = provider;
            this.label = label;
            this.icon = icon;
            this.description = description;
        }
        int[] ids(Context c) {
            return AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, provider));
        }
    }

    private static final Kind[] RECORDS = {Kind.TODAY, Kind.MONTH, Kind.TASKS, Kind.AGENDA, Kind.MOOD};

    private static final EnumSet<Kind> DATED = EnumSet.of(Kind.GLOW,Kind.TODAY, Kind.MONTH, Kind.AGENDA,
            Kind.TASKS, Kind.MOOD, Kind.HOMEWORK, Kind.EXAMS, Kind.READING);
    private static WeakReference<MainActivity> pinSource = new WeakReference<>(null);

    static boolean needsRecords(Context c) {
        for (Kind kind : RECORDS) if (kind.ids(c).length > 0) return true;
        return false;
    }

    static void pin(MainActivity c, Kind kind) {
        AppWidgetManager manager = AppWidgetManager.getInstance(c);
        try {
            if (manager.isRequestPinAppWidgetSupported()
                    && manager.requestPinAppWidget(new ComponentName(c, kind.provider), null, null)) {
                // Wait for the launcher to accept a pin before storing any account data.
                pinSource = new WeakReference<>(c);
                return;
            }
        } catch (IllegalStateException | SecurityException ignored) { }
        Toast.makeText(c, "长按桌面空白处，在小组件中选择「栖心" + kind.label + "」", Toast.LENGTH_LONG).show();
    }

    static PendingIntent open(Context c, int id, String target, LocalDate date, int offset) {
        Intent intent = new Intent(c, MainActivity.class).setAction(OPEN)
                .setData(Uri.parse("qixin://desktop/" + id + "/" + target + "/" + date.toEpochDay() + "/" + offset))
                .putExtra("page", target).putExtra("date", date.toEpochDay()).putExtra("offset", offset)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, id, intent, FLAGS);
    }

    static PendingIntent button(Context c, Kind kind, int id, String command) {
        Intent intent = new Intent(c, kind.provider).setAction(BUTTON)
                .setData(Uri.parse("qixin://desktop/button/" + id + "/" + command))
                .putExtra("widget", id).putExtra("command", command);
        return PendingIntent.getBroadcast(c, id, intent, FLAGS);
    }

    static int offset(SharedPreferences prefs, int id, LocalDate today) {
        return prefs.getLong("day" + id, -1) == today.toEpochDay() ? prefs.getInt("offset" + id, 0) : 0;
    }

    private Kind kind() {
        for (Kind type : Kind.values()) if (type.provider == getClass()) return type;
        throw new IllegalStateException();
    }

    @Override public void onReceive(Context c, Intent intent) {
        if (UPDATE.equals(intent.getAction())) { refresh(c); return; }
        if (!BUTTON.equals(intent.getAction())) { super.onReceive(c, intent); return; }
        Kind kind = kind();
        int id = intent.getIntExtra("widget", -1);
        String command = intent.getStringExtra("command");
        boolean placed = false;
        for (int placedId : kind.ids(c)) if (placedId == id) placed = true;
        if (!placed || command == null) return;
        if (kind == Kind.FOCUS) {
            FocusTimer.command(c, command);
            return;
        }
        LocalDate today = LocalDate.now();
        SharedPreferences prefs = DesktopData.state(c);
        int value = offset(prefs, id, today);
        if (kind == Kind.MONTH) {
            value = "reset".equals(command) ? 0 : Math.max(-120, Math.min(120, value + ("prev".equals(command) ? -1 : 1)));
        } else if (kind == Kind.WEATHER) {
            WeatherForecast forecast = WeatherForecast.cached(DesktopData.tools(c));
            if (forecast == null) return;
            int pages = (forecast.hours.size()+5)/6;
            value = Math.floorMod(value + ("prev".equals(command) ? -1 : 1),pages);
        } else if (kind == Kind.READING) value++;
        else return;
        prefs.edit().putLong("day" + id, today.toEpochDay()).putInt("offset" + id, value).apply();
        update(c, new DesktopData(c), kind, id);
    }

    @Override public void onUpdate(Context c, AppWidgetManager manager, int[] ids) {
        MainActivity app = pinSource.get();
        if (app != null && !app.isDestroyed() && app.hasSynced() && app.signedIn()
                && !DesktopData.state(c).contains("owner") && needsRecords(c)) {
            pinSource.clear();
            app.updateDesktop();
        }
        refresh(c, kind());
    }

    @Override public void onAppWidgetOptionsChanged(Context c, AppWidgetManager manager, int id, Bundle options) {
        update(c, new DesktopData(c), kind(), id);
    }

    @Override public void onDeleted(Context c, int[] ids) {
        SharedPreferences.Editor edit = DesktopData.state(c).edit();
        for (int id : ids) edit.remove("day" + id).remove("offset" + id);
        edit.apply();
    }

    @Override public void onDisabled(Context c) {
        if (!needsRecords(c)) DesktopData.clear(c);
        refresh(c);
    }

    static void refreshRecords(Context c) { refresh(c, RECORDS); }

    static void refresh(Context c, Kind... kinds) {
        DesktopData data = null;
        boolean dated = false;
        for (Kind kind : kinds.length == 0 ? Kind.values() : kinds) {
            for (int id : kind.ids(c)) {
                if (data == null) data = new DesktopData(c);
                dated |= DATED.contains(kind);
                update(c, data, kind, id);
            }
        }
        // One non-wakeup alarm for all date-sensitive cards, independent of timetable notifications.
        if (!dated && kinds.length != 0) return;
        AlarmManager alarms = c.getSystemService(AlarmManager.class);
        PendingIntent tick = PendingIntent.getBroadcast(c, 0, new Intent(c, Today.class).setAction(UPDATE), FLAGS);
        if (!dated) { alarms.cancel(tick); return; }
        long at = data.nextUpdate().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        if (CourseAlarm.exact(c)) {
            try { alarms.setExact(AlarmManager.RTC, at, tick); return; }
            catch (SecurityException revoked) { /* Inexact fallback. */ }
        }
        alarms.set(AlarmManager.RTC, at, tick);
    }

    private static void update(Context c, DesktopData data, Kind kind, int id) {
        AppWidgetManager manager = AppWidgetManager.getInstance(c);
        Bundle options = manager.getAppWidgetOptions(id);
        manager.updateAppWidget(id, CourseWidget.responsive(options,
                (w, h) -> new DesktopCard(c, data, kind, id, w, h).render()));
    }
}
