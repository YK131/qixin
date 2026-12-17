package cn.qixin.sync;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;
import android.widget.*;
import java.time.*;
import static cn.qixin.sync.GlowForecast.*;

public final class GlowAlerts extends BroadcastReceiver {
    static final int ID=2220;
    static final String ENABLED="glow-enabled";
    private static final String CHANNEL="glow-alert";
    static void control(MainActivity app,LinearLayout parent) {
        Switch s=new Switch(app);
        s.setText("高分霞光提醒"); s.setTextColor(app.look.ink);
        app.look.text(s,16,true); s.setMinHeight(app.dp(46));
        s.setId(R.id.glow_switch);
        s.setChecked(DesktopData.tools(app).getBoolean(ENABLED,false));
        parent.addView(s,new LinearLayout.LayoutParams(-1,-2));
        app.label(parent,"达到 75 分时，尝试在高峰前两小时通知。开启后约每 3 小时联网更新，省电策略可能延迟提醒。",13,app.look.muted);
        s.setOnClickListener(v->{
            if(s.isChecked() && Build.VERSION.SDK_INT>=33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) {
                s.setChecked(false);
                app.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},ID);
            } else enable(app,s.isChecked());
        });
    }
    static void enable(MainActivity app,boolean enable) {
        SharedPreferences prefs=DesktopData.tools(app);
        NotificationManager manager=app.getSystemService(NotificationManager.class);
        if(enable) {
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,"火烧云提醒",NotificationManager.IMPORTANCE_DEFAULT));
            enable=manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL).getImportance()!=0 && SnowJob.schedule(app);
            if(!enable) Toast.makeText(app,"请检查通知权限和后台任务权限",Toast.LENGTH_LONG).show();
        }
        prefs.edit().putBoolean(ENABLED,enable).apply();
        Switch control=app.findViewById(R.id.glow_switch);
        if(control!=null) control.setChecked(enable);
        if(!enable) {
            manager.cancel(ID);
            SnowJob.cancelIfIdle(app);
        }
        update(app,WeatherForecast.cached(prefs));
    }
    static void update(Context c,WeatherForecast weather) {
        SharedPreferences p=DesktopData.tools(c);
        AlarmManager alarms=c.getSystemService(AlarmManager.class);
        PendingIntent trigger=PendingIntent.getBroadcast(c,ID,new Intent(c,GlowAlerts.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        alarms.cancel(trigger);
        if(weather==null) return;
        GlowForecast sky=weather.sky();
        String city=p.getString("weather-city","南京");
        String location=GlowLog.location(p);
        String last=p.getString("glow-sent","");
        LocalDateTime now=sky.localNow();
        if(sky.issued.isBefore(now.minusHours(12)) || sky.issued.isAfter(now.plusHours(1))) return;
        GlowLog.update(p,sky,now);
        if(!p.getBoolean(ENABLED,false)) return;
        for(Event e:sky.events) {
            String key=location+e.at.toLocalDate()+e.name();
            if(e.score<75 || !e.peak.isAfter(now) || key.equals(last)) continue;
            long when=e.peak.minusHours(2).atZone(ZoneId.of(sky.zone)).toInstant().toEpochMilli();
            if(when<=System.currentTimeMillis()) {
                Notification n=new Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.desk_sun)
                        .setContentTitle(city+" · "+e.name()+" "+e.score+" 分")
                        .setContentText(e.window()+"   "+e.direction()+"，留意天空变化")
                        .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true)
                        .setContentIntent(DesktopWidget.open(c,ID,"GLOW",e.at.toLocalDate(),0)).build();
                try { c.getSystemService(NotificationManager.class).notify(ID,n);
                    p.edit().putString("glow-sent",key).apply(); } catch(SecurityException revoked) { }
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,when,trigger);
                break;
            }
        }
    }
    @Override public void onReceive(Context c,Intent intent) {
        update(c,WeatherForecast.cached(DesktopData.tools(c)));
    }
}
