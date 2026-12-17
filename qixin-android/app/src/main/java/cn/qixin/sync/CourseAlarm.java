package cn.qixin.sync;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;

import org.json.JSONException;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

public final class CourseAlarm extends BroadcastReceiver {
    private static final String FIRE = "cn.qixin.sync.COURSE_DUE";

    static boolean exact(Context context) {
        return Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    static boolean notifications(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel("qixin_reminders");
        return manager.areNotificationsEnabled() && (channel == null ||
                channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    private static PendingIntent alarm(Context context, long due, int flags) {
        Intent fire = new Intent(context, CourseAlarm.class).setAction(FIRE).putExtra("due", due);
        return PendingIntent.getBroadcast(context, 120, fire, flags | PendingIntent.FLAG_IMMUTABLE);
    }

    static void schedule(Context context) {
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        PendingIntent old = alarm(context, 0, PendingIntent.FLAG_NO_CREATE);
        if (old != null) { manager.cancel(old); old.cancel(); }
        SharedPreferences prefs = CourseStore.active(context);
        long earliest = Long.MAX_VALUE;
        LocalDateTime now = LocalDateTime.now();
        LocalDate anchor = CourseStore.anchor(prefs);
        try {
            for (Course course : Course.effective(CourseStore.read(prefs))) {
                if (course.lead < 0) continue;
                LocalDateTime start = course.next(anchor, now.plusMinutes(course.lead).plusNanos(1));
                if (start == null) continue;
                long at = start.minusMinutes(course.lead).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                earliest = Math.min(earliest, at);
            }
        } catch (JSONException | RuntimeException invalid) { return; }
        prefs.edit().putLong("due", earliest).apply();
        if (earliest == Long.MAX_VALUE) return;
        PendingIntent fire = alarm(context, earliest, PendingIntent.FLAG_UPDATE_CURRENT);
        if (exact(context)) {
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, earliest, fire);
                return;
            } catch (SecurityException revoked) { /* permission changed */ }
        }
        manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, earliest, fire);
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (!FIRE.equals(intent.getAction())) {
            schedule(context);
            CourseWidget.refresh(context);
            FocusTimer.restore(context);
            GlowAlerts.update(context,WeatherForecast.cached(DesktopData.tools(context)));
            DesktopWidget.refresh(context);
            return;
        }
        SharedPreferences prefs = CourseStore.active(context);
        long due = intent.getLongExtra("due", 0);
        if (due <= 0 || due != prefs.getLong("due", 0)) return;
        schedule(context);
        if (!notifications(context)) return;
        LocalDateTime since = LocalDateTime.ofInstant(Instant.ofEpochMilli(due), ZoneId.systemDefault());
        LocalDateTime now = LocalDateTime.now();
        try {
            List<Course> courses = Course.effective(CourseStore.read(prefs));
            for (Course course : courses) {
                if (course.lead < 0) continue;
                LocalDateTime start = course.next(CourseStore.anchor(prefs), since.plusMinutes(course.lead));
                if (start == null || start.minusMinutes(course.lead).isAfter(now)
                        || !start.toLocalDate().atTime(course.end).isAfter(now)) continue;
                String title = start.format(Course.CLOCK) + "  " + course.title +
                        (course.room.isEmpty() ? "" : " · " + course.room);
                new ReminderReceiver().onReceive(context, new Intent()
                        .setData(Uri.parse("qixin://course/" + course.key().hashCode()))
                        .putExtra("title", title));
            }
        } catch (JSONException | SecurityException ignored) { }
    }
}
