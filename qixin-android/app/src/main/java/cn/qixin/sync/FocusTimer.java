package cn.qixin.sync;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.Intent;
import android.net.Uri;

/** The activity and the launcher operate the same timer and the same reminder. */
final class FocusTimer {
    static void command(Context c, String command) {
        SharedPreferences prefs = DesktopData.tools(c);
        long now = System.currentTimeMillis();
        long due = prefs.getLong("focus-deadline", 0);
        long paused = prefs.getLong("focus-paused-ms", 0);
        String title = prefs.getString("focus-title", "专注结束");
        switch (command) {
            case "start":
            case "rest":
                if (due > now || paused > 0) return;
                boolean rest = "rest".equals(command);
                due = now + (rest ? 5 : 25) * 60000L;
                title = rest ? "休息结束" : "专注结束";
                break;
            case "pause":
                if (due <= now) return;
                paused = due - now;
                due = 0;
                break;
            case "resume":
                if (paused <= 0) return;
                due = now + paused;
                paused = 0;
                break;
            case "stop":
                due = paused = 0;
                break;
            default: return;
        }
        prefs.edit().putLong("focus-deadline", due).putLong("focus-paused-ms", paused)
                .putString("focus-title", title).apply();
        schedule(c, due, title);
        DesktopWidget.refresh(c, DesktopWidget.Kind.FOCUS);
    }

    static void restore(Context c) {
        SharedPreferences prefs = DesktopData.tools(c);
        long due = prefs.getLong("focus-deadline", 0);
        if (due > System.currentTimeMillis()) schedule(c, due, prefs.getString("focus-title", "专注结束"));
    }

    private static void schedule(Context c, long due, String title) {
        AlarmManager alarms = c.getSystemService(AlarmManager.class);
        Intent intent = new Intent(c, ReminderReceiver.class).setData(Uri.parse("qixin://reminder/focus"))
                .putExtra("title", title).putExtra("deadline", due);
        PendingIntent alarm = PendingIntent.getBroadcast(c, "focus".hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (due == 0) { alarms.cancel(alarm); return; }
        if (CourseAlarm.exact(c)) {
            try { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, alarm); return; }
            catch (SecurityException revoked) { /* Normal alarm fallback. */ }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due, alarm);
    }
}
