package cn.qixin.sync;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Switch;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.concurrent.TimeUnit;

/** Only scheduled after the user explicitly opts into weather alerts for the configured location. */
public final class SnowJob extends JobService {
    static final int PERMISSION = 128;
    private static final int ID = 1810;
    static final String ENABLED = "snow-enabled";
    private static final String CHANNEL = "qixin_snow";
    private Thread worker;

    static void toggle(MainActivity app, Switch control) {
        if (control.isChecked() && Build.VERSION.SDK_INT >= 33
                && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            control.setChecked(false);
            app.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, PERMISSION);
            return;
        }
        configure(app,control.isChecked());
    }

    static boolean schedule(Context app) {
        JobInfo job=new JobInfo.Builder(ID,new ComponentName(app,SnowJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
                .setPeriodic(TimeUnit.HOURS.toMillis(3)).build();
        try { return app.getSystemService(JobScheduler.class).schedule(job)==JobScheduler.RESULT_SUCCESS; }
        catch(IllegalStateException | SecurityException unavailable) { return false; }
    }

    private static boolean needed(SharedPreferences p) {
        return p.getBoolean(ENABLED,false) || p.getBoolean(GlowAlerts.ENABLED,false) || p.getBoolean(SevereWeather.ENABLED,false);
    }
    static void cancelIfIdle(Context c) {
        if(!needed(DesktopData.tools(c))) c.getSystemService(JobScheduler.class).cancel(ID);
    }

    static void configure(MainActivity app, boolean enable) {
        SharedPreferences prefs = DesktopData.tools(app);

        NotificationManager notices = app.getSystemService(NotificationManager.class);
        boolean active = false;
        String error = "";
        if (enable) {
            notices.createNotificationChannel(new NotificationChannel(CHANNEL,"降雪提醒",NotificationManager.IMPORTANCE_DEFAULT));
            if (!notices.areNotificationsEnabled() || notices.getNotificationChannel(CHANNEL).getImportance()==NotificationManager.IMPORTANCE_NONE) {
                error = "请先在系统设置中允许栖心发送降雪通知。";
            } else {
                active=schedule(app);
                if (!active) error = "暂时无法安排后台检查，请稍后再试。";
            }
        }
        prefs.edit().putBoolean(ENABLED,active).apply();
        if (!active) {
            cancelIfIdle(app);
            notices.cancel(ID);
        } else if (System.currentTimeMillis()-prefs.getLong("weather-fetched",0)<3600000) {
            WeatherForecast cached = WeatherForecast.cached(prefs);
            if (cached != null) notifyIfNeeded(app,cached);
        }
        Switch control = app.findViewById(R.id.snow_switch);
        if (control != null) control.setChecked(active);
        if (!error.isEmpty()) Toast.makeText(app,error,Toast.LENGTH_LONG).show();
    }

    static void notifyIfNeeded(Context c, WeatherForecast forecast) {
        SharedPreferences prefs = DesktopData.tools(c);
        if (!prefs.getBoolean(ENABLED,false)) return;
        WeatherForecast.Hour snow = forecast.nextSnow();
        if (snow == null || snow.time.isAfter(forecast.now.time.plusHours(24))) return;
        String day = snow.time.toLocalDate().toString();
        String today = forecast.now.time.toLocalDate().toString();
        if (day.equals(prefs.getString("snow-event","")) || today.equals(prefs.getString("snow-sent",""))) return;
        NotificationManager notices = c.getSystemService(NotificationManager.class);
        NotificationChannel channel = notices.getNotificationChannel(CHANNEL);
        if (!notices.areNotificationsEnabled() || channel == null || channel.getImportance()==NotificationManager.IMPORTANCE_NONE) return;
        Notification alert = new Notification.Builder(c,CHANNEL)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(prefs.getString("weather-city","南京")+" · 降雪提醒")
                .setContentText(forecast.snowNotice()+"，注意保暖和路面结冰。")
                .setContentIntent(DesktopWidget.open(c,ID,"WEATHER",snow.time.toLocalDate(),0))
                .setAutoCancel(true).setVisibility(Notification.VISIBILITY_PRIVATE).build();
        try {
            notices.notify(ID,alert);
            prefs.edit().putString("snow-event",day).putString("snow-sent",today).apply();
        } catch (SecurityException revoked) { /* Permission changed while posting. */ }
    }

    @Override public boolean onStartJob(JobParameters params) {
        SharedPreferences prefs = DesktopData.tools(this);
        if (!needed(prefs)) return false;
        long age = System.currentTimeMillis()-prefs.getLong("weather-fetched",0);
        if (age >= 0 && age < TimeUnit.MINUTES.toMillis(30)) return false;
        String endpoint = WeatherForecast.endpoint(prefs);
        worker = new Thread(() -> {
            Thread task = Thread.currentThread();
            JSONObject raw = null;
            try { raw = GlowData.fetch(endpoint); }
            catch (Exception unavailable) { /* Keep last forecast until the next check. */ }
            JSONObject result = raw;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (worker != task) return;
                worker = null;
                try {
                    if (result != null && needed(prefs) && endpoint.equals(WeatherForecast.endpoint(prefs)))
                        WeatherForecast.store(this,result);
                } finally { jobFinished(params,false); }
            });
        },"Qixin-Snow");
        worker.start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        if (worker != null) worker.interrupt();
        worker = null;
        return false;
    }
}
