package cn.qixin.sync;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.provider.Settings;
import android.widget.*;
import java.time.*;

/** Explicitly started outdoor countdown. Weather warnings never request promotion. */
public final class WeatherSession extends BroadcastReceiver {
    static final int ID=2312;
    private static final String CHANNEL="weather-trip",UNTIL="trip-until",PENDING="trip-request";
    static void show(MainActivity app,LinearLayout parent) {
        LinearLayout card=app.card(parent);
        app.title(card,"户外计时");
        Chronometer timer=new Chronometer(app);
        timer.setCountDown(true);
        timer.setTextColor(app.look.accent);app.look.text(timer,23,true);
        card.addView(timer);
        LinearLayout row=app.row(card);
        Button end=app.button(card,"结束计时",()->{stop(app);render(app);},false);
        end.setId(R.id.trip_end);
        timer.setId(R.id.trip_clock);row.setId(R.id.trip_choices);
        for(int minutes:new int[]{30,60,120}) {
            app.button(row,minutes+" 分钟",()->{
                if(Build.VERSION.SDK_INT>=33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) {
                    DesktopData.tools(app).edit().putInt(PENDING,minutes).apply();
                    app.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},ID);
                } else start(app,minutes);
            },false);
        }
        timer.setOnChronometerTickListener(t->{if(t.getBase()<=SystemClock.elapsedRealtime() || !DesktopData.tools(app).contains(UNTIL)) {t.stop();render(app);}});
        String support=Build.VERSION.SDK_INT>=36 && app.getSystemService(NotificationManager.class).canPostPromotedNotifications()
                ?"已允许实时通知，状态栏样式由系统决定。":"使用普通倒计时通知。实时展示取决于系统版本与通知权限。";
        app.label(card,"手动开始一次户外活动，通知显示倒计时和出发时的降雨预报。"+support,12,app.look.muted);
        if(Build.VERSION.SDK_INT>=36 && !app.getSystemService(NotificationManager.class).canPostPromotedNotifications()) {
            Intent settings=new Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE,app.getPackageName());
            if(settings.resolveActivity(app.getPackageManager())!=null)
                app.button(card,"管理实时通知",()->{
                    try { app.startActivity(settings); }
                    catch(ActivityNotFoundException | SecurityException unavailable) {
                        Toast.makeText(app,"请在系统通知设置内查看",Toast.LENGTH_SHORT).show();
                    }
                },false);
        }
        render(app,card);
    }
    static void render(MainActivity app) {
        LinearLayout root=app.page();
        if(root.findViewById(R.id.trip_clock)!=null) render(app,root);
    }
    private static void render(MainActivity app,LinearLayout parent) {
        long remaining=DesktopData.tools(app).getLong(UNTIL,0)-System.currentTimeMillis();
        Chronometer timer=parent.findViewById(R.id.trip_clock);
        boolean active=remaining>0;
        timer.setVisibility(active?0:8);
        parent.findViewById(R.id.trip_choices).setVisibility(active?8:0);
        parent.findViewById(R.id.trip_end).setVisibility(active?0:8);
        if(active) {timer.setBase(SystemClock.elapsedRealtime()+remaining);timer.start();}
        else timer.stop();
    }
    static void permission(MainActivity app,boolean granted) {
        SharedPreferences p=DesktopData.tools(app);
        int duration=p.getInt(PENDING,0);p.edit().remove(PENDING).apply();
        if(granted && duration>0 && app.findViewById(R.id.trip_clock)!=null) start(app,duration);
    }
    static void start(MainActivity app,int minutes) {
        SharedPreferences prefs=DesktopData.tools(app);
        long duration=minutes*60000L,until=System.currentTimeMillis()+duration;
        NotificationManager nm=app.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL,"户外计时",NotificationManager.IMPORTANCE_DEFAULT));
        if(!nm.areNotificationsEnabled() || nm.getNotificationChannel(CHANNEL).getImportance()==0) {
            Toast.makeText(app,"请允许户外计时通知",Toast.LENGTH_SHORT).show();return;
        }
        WeatherForecast f=WeatherForecast.cached(prefs);
        String note="户外活动 · "+minutes+" 分钟";
        if(f!=null) {
            LocalDateTime now=f.sky().localNow();
            WeatherInsights.Rain rain=new WeatherInsights.Rain(f,now);
            if(rain.amount!=null) note="出发时预报 · "+rain.headline(now);
        }
        PendingIntent cancel=PendingIntent.getBroadcast(app,ID,new Intent(app,WeatherSession.class),PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b=new Notification.Builder(app,CHANNEL)
                .setSmallIcon(R.drawable.desk_sun).setContentTitle(prefs.getString("weather-city","南京")+" · 户外计时")
                .setContentText(note).setOnlyAlertOnce(true).setOngoing(true).setVisibility(Notification.VISIBILITY_PRIVATE)
                .setWhen(until).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true).setTimeoutAfter(duration)
                .setContentIntent(DesktopWidget.open(app,ID,"WEATHER",LocalDate.now(),0))
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"结束计时",cancel).build());
        try {
            nm.notify(ID,notification(b,Build.VERSION.SDK_INT>=36 && nm.canPostPromotedNotifications()));
            prefs.edit().putLong(UNTIL,until).apply();render(app);
        } catch(SecurityException denied) {Toast.makeText(app,"计时通知未获授权",Toast.LENGTH_SHORT).show();}
    }
    static Notification notification(Notification.Builder b,boolean allowed) {
        if(Build.VERSION.SDK_INT<36 || !allowed) return b.build();
        Bundle extra=new Bundle();
        extra.putBoolean("android.requestPromotedOngoing",true);
        // Keep the system chronometer available for the status chip.
        b.addExtras(extra);
        Notification current=b.build();
        if(current.hasPromotableCharacteristics() || Build.VERSION.SDK_INT!=36) return current;
        // Early Android 16 used the inverse colorization requirement. Only use that
        // format when the local framework rejects the modern format and accepts this one.
        Notification legacy=b.setColorized(true).build();
        return legacy.hasPromotableCharacteristics()?legacy:b.setColorized(false).build();
    }
    static void stop(Context c) {
        DesktopData.tools(c).edit().remove(UNTIL).remove(PENDING).apply();
        c.getSystemService(NotificationManager.class).cancel(ID);
    }
    @Override public void onReceive(Context c,Intent i) {stop(c);}
}
