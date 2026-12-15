package cn.qixin.sync;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

public final class ReminderReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String title = intent.getStringExtra("title");
        if (title == null || title.isEmpty()) return;
        if ("qixin://reminder/focus".equals(intent.getDataString())) {
            long due = DesktopData.tools(context).getLong("focus-deadline", 0);
            if (due <= 0 || due > System.currentTimeMillis() || due != intent.getLongExtra("deadline", due)) return;
            DesktopWidget.refresh(context, DesktopWidget.Kind.FOCUS);
            if (!CourseAlarm.notifications(context)) return;
        }
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel("qixin_reminders", "栖心提醒",
                NotificationManager.IMPORTANCE_HIGH));
        String link = intent.getStringExtra("link");
        Uri uri = link == null ? null : Uri.parse(link);
        Intent open = uri != null && "https".equals(uri.getScheme()) && uri.getHost() != null
                ? new Intent(Intent.ACTION_VIEW, uri) : new Intent(context, MainActivity.class);
        int key = intent.getDataString() == null ? 0 : intent.getDataString().hashCode();
        PendingIntent tap = PendingIntent.getActivity(context, key, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(context, "qixin_reminders")
                .setContentTitle(title).setContentText("栖心提醒")
                .setSmallIcon(android.R.drawable.ic_dialog_info).setContentIntent(tap)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).build();
        notifications.notify(key, notification);
    }
}
