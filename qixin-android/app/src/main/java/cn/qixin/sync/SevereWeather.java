package cn.qixin.sync;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;
import android.widget.*;
import java.util.*;
import static cn.qixin.sync.WeatherForecast.*;

/** App-defined travel cautions. Never represent these as official alerts. */
final class SevereWeather {
    static final String ENABLED="weather-risks";
    static final int ID=2310;
    private static final String CHANNEL="weather-risk";

    static Map<String,String> risks(WeatherForecast f) {
        Map<String,String> results=new LinkedHashMap<>();
        double rain=0;

        for(Hour h:f.hours) {
            if(!h.time.isAfter(f.now.time) || h.time.isAfter(f.now.time.plusHours(24))) continue;
            String at=h.time.format(STAMP)+"  ";
            if(h.amount>=0 && !snowy(h.code)) {
                rain+=h.amount;
                if(h.amount>=20) results.putIfAbsent("暴雨",at+"小时降水 "+mm(h.amount)+"，当心积水");
            }
            if(h.temp>=35) results.putIfAbsent("高温",at+degrees(h.temp)+"，减少户外暴晒");
            if(h.gust>=62 || h.wind>=39) results.putIfAbsent("大风",at+
                    (h.gust>=62?"阵风 "+unit(h.gust," km/h"):"风速 "+unit(h.wind," km/h"))+"，远离临时搭建物");
            if(h.code==56 || h.code==57 || h.code==66 || h.code==67 ||
                    h.temp<=0 && (h.amount>0 || h.snowfall>0 || snowy(h.code)))
                results.putIfAbsent("道路结冰",at+"有湿滑风险，减速慢行");
            if(f.now.temp-h.temp>=8 && h.temp<=4)
                results.putIfAbsent("寒潮",at+"较当前降温 "+degrees(f.now.temp-h.temp)+" 至 "+degrees(h.temp)+"，注意保暖");
        }
        if(rain>=50) results.putIfAbsent("暴雨","未来 24 小时预计降水至少 "+mm(rain)+"，留意积水");
        return results;
    }

    static void render(MainActivity app,LinearLayout parent,WeatherForecast f) {
        Map<String,String> list=risks(f);
        if(list.isEmpty()) return;
        LinearLayout card=app.card(parent);
        int ink=app.look.dark?0xffffc78e:0xff924320;
        app.look.text(app.label(card,"出行风险  ·  未来 24 小时",16,ink),16,true);
        for(Map.Entry<String,String> e:list.entrySet())
            app.label(card,e.getKey()+"  "+e.getValue(),14,app.look.ink);
        app.label(card,"EC 预报估算，以当地气象台预警为准。",12,app.look.muted);
    }

    static void control(MainActivity app,LinearLayout parent) {
        Switch sw=new Switch(app);
        sw.setId(R.id.risk_switch);
        sw.setText("极端天气提醒");
        sw.setTextColor(app.look.ink);
        app.look.text(sw,16,true);sw.setMinHeight(app.dp(48));
        sw.setChecked(DesktopData.tools(app).getBoolean(ENABLED,false));
        parent.addView(sw,new LinearLayout.LayoutParams(-1,-2));
        app.label(parent,"约每 3 小时联网检查暴雨、寒潮、大风、高温和道路结冰风险。同类每天最多一次，不能替代官方预警。",13,app.look.muted);
        sw.setOnClickListener(v->{
            if(sw.isChecked() && Build.VERSION.SDK_INT>=33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) {
                sw.setChecked(false);
                app.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},ID);
            } else enable(app,sw.isChecked());
        });
    }

    static void enable(MainActivity app,boolean on) {
        SharedPreferences p=DesktopData.tools(app);
        NotificationManager nm=app.getSystemService(NotificationManager.class);
        if(on) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL,"出行风险提醒",NotificationManager.IMPORTANCE_DEFAULT));
            on=nm.areNotificationsEnabled() && nm.getNotificationChannel(CHANNEL).getImportance()!=0 && SnowJob.schedule(app);
            if(!on) Toast.makeText(app,"请检查系统通知和后台任务权限",Toast.LENGTH_SHORT).show();
        }
        p.edit().putBoolean(ENABLED,on).apply();
        Switch sw=app.findViewById(R.id.risk_switch);
        if(sw!=null) sw.setChecked(on);
        if(!on) {nm.cancel(ID);SnowJob.cancelIfIdle(app);}
        else if(System.currentTimeMillis()-p.getLong("weather-fetched",0)<3600000)
            check(app,WeatherForecast.cached(p));
    }

    static void check(Context c,WeatherForecast f) {
        SharedPreferences prefs=DesktopData.tools(c);
        if(f==null || !prefs.getBoolean(ENABLED,false)) return;
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        if(!nm.areNotificationsEnabled() || nm.getNotificationChannel(CHANNEL)==null ||
                nm.getNotificationChannel(CHANNEL).getImportance()==0) return;
        String day=f.now.time.toLocalDate().toString();
        ArrayList<String> labels=new ArrayList<>();
        StringJoiner detail=new StringJoiner("\n");
        SharedPreferences.Editor sent=prefs.edit();
        Map<String,String> list=risks(f);
        if(list.isEmpty()) {nm.cancel(ID);return;}
        for(Map.Entry<String,String> risk:list.entrySet()) {
            String name=risk.getKey(),key="risk-"+name;
            detail.add(name+"  "+risk.getValue());
            if(day.equals(prefs.getString(key,""))) continue;
            labels.add(name);sent.putString(key,day);
        }
        if(labels.isEmpty()) return;
        Notification n=new Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.desk_sun)
                .setContentTitle(prefs.getString("weather-city","南京")+" · "+String.join("、",labels)+"风险")
                .setContentText("未来 24 小时出行提示 · EC 估算")
                .setStyle(new Notification.BigTextStyle().bigText(detail+"\n以当地气象台预警为准。"))
                .setContentIntent(DesktopWidget.open(c,ID,"WEATHER",f.now.time.toLocalDate(),0))
                .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setTimeoutAfter(86400000L).build();
        try {nm.notify(ID,n);sent.apply();} catch(SecurityException revoked) { }
    }

    static void clear(Context app) {
        app.getSystemService(NotificationManager.class).cancel(ID);
        SharedPreferences.Editor edit=DesktopData.tools(app).edit();
        for(String type:new String[]{"暴雨","高温","大风","寒潮","道路结冰"}) edit.remove("risk-"+type);
        edit.apply();
    }
}
