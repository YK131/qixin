package cn.qixin.sync;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.os.Build;
import android.widget.*;
import org.json.*;
import java.util.*;

public final class CampusJob extends JobService {
    static final int ID=2687;
    static final String CHANNEL="campus-updates";
    private final Map<Integer,Thread> workers=new HashMap<>();

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(CHANNEL,MODE_PRIVATE);
    }

    static void controls(MainActivity app, LinearLayout panel) {
        SharedPreferences p=prefs(app);
        boolean on=p.getBoolean("on",false);
        app.button(panel,on?"关闭后台提醒":"开启后台提醒",()->{
            if(!on && Build.VERSION.SDK_INT>=33 && app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=0){
                app.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},ID);
                return;
            }
            configure(app,!on);
        },false);
        app.label(panel,"首次检查不提醒。联网时约每 30 分钟检查六个栏目首页，实际时间由系统安排。"+p.getString("status",""),13,app.look.muted);
    }

    static synchronized void configure(MainActivity app,boolean on) {
        JobScheduler scheduler=app.getSystemService(JobScheduler.class);
        NotificationManager manager=app.getSystemService(NotificationManager.class);
        scheduler.cancel(ID);
        scheduler.cancel(ID+1);
        prefs(app).edit().clear().apply();
        if(on){
            manager.createNotificationChannel(new NotificationChannel(CHANNEL,"校园通知",NotificationManager.IMPORTANCE_DEFAULT));
            ComponentName service=new ComponentName(app,CampusJob.class);
            if(!manager.areNotificationsEnabled() || manager.getNotificationChannel(CHANNEL).getImportance()==0){
                Toast.makeText(app,"请在系统设置中允许校园通知",Toast.LENGTH_LONG).show();
            } else if(scheduler.schedule(new JobInfo.Builder(ID,service).setPeriodic(1800000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).build())==JobScheduler.RESULT_SUCCESS){
                prefs(app).edit().putBoolean("on",true).putString("status","正在建立基线").apply();
                scheduler.schedule(new JobInfo.Builder(ID+1,service).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
            } else Toast.makeText(app,"系统未能安排检查",Toast.LENGTH_SHORT).show();
        } else manager.cancel(ID);
        app.tools().campus(0,false);
    }

    static JSONArray compare(JSONArray old,JSONArray rows,String key,Map<String,String> fresh) {
        Set<String> previous=new LinkedHashSet<>(), next=new LinkedHashSet<>();
        for(int i=0;i<old.length();i++) previous.add(old.optString(i));
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);
            String url=row.optString("url"), title=row.optString("title");
            next.add(url);
            if(!previous.isEmpty() && !previous.contains(url) && Campus.category(key,title)>=0) fresh.put(url,title);
        }
        for(String url:previous) if(next.size()<300) next.add(url);
        return new JSONArray(next);
    }

    @Override public boolean onStartJob(JobParameters params) {
        if(!prefs(this).getBoolean("on",false)) return false;
        Thread worker=new Thread(()->{
            Map<String,JSONArray> results=new LinkedHashMap<>();
            for(String key:new String[]{"cbxx","kwyxjz","xyfdjz","jsxm","jwxx","tzgg"}){
                if(Thread.currentThread().isInterrupted()) return;
                try { results.put(key,Campus.fetch(key)); } catch(Exception unavailable) { /* retain baseline */ }
            }
            Thread owner=Thread.currentThread();
            new android.os.Handler(getMainLooper()).post(()->{
                if(workers.get(params.getJobId())!=owner) return;
                workers.remove(params.getJobId());
                try { finishCheck(results); } catch(Exception e) { prefs(this).edit().putString("status","检查失败，稍后重试").apply(); }
                jobFinished(params,false);
            });
        });
        workers.put(params.getJobId(),worker);
        worker.start();
        return true;
    }

    private void finishCheck(Map<String,JSONArray> results) throws Exception {
        SharedPreferences p=prefs(this);
        NotificationManager manager=getSystemService(NotificationManager.class);
        if(!p.getBoolean("on",false)||!manager.areNotificationsEnabled()||manager.getNotificationChannel(CHANNEL).getImportance()==0)return;
        SharedPreferences.Editor editor=p.edit();
        Map<String,String> fresh=new LinkedHashMap<>();
        int tab=0;
        for(String key:results.keySet()){
            int before=fresh.size();
            editor.putString(key,compare(new JSONArray(p.getString(key,"[]")),results.get(key),key,fresh).toString());
            if(before==0 && !fresh.isEmpty()) {
                String title=fresh.values().iterator().next();
                tab=Campus.category(key,title);
            }
        }
        if(!fresh.isEmpty()){
            String title=fresh.values().iterator().next();
            Intent open=new Intent(this,MainActivity.class).setAction(DesktopWidget.OPEN)
                .putExtra("page","CAMPUS").putExtra("category",tab).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
            String summary=String.join("\n",fresh.values());
            manager.notify(ID,new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("校园通知 · 新增 "+fresh.size()+" 条").setContentText(title)
                .setStyle(new Notification.BigTextStyle().bigText(summary.substring(0,Math.min(450,summary.length()))))
                .setContentIntent(PendingIntent.getActivity(this,ID,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true).build());
        }
        editor.putString("status","上次检查 "+java.text.DateFormat.getDateTimeInstance().format(new Date())+" · 成功 "+results.size()+"/6").apply();
    }

    @Override public boolean onStopJob(JobParameters params) {
        Thread worker=workers.remove(params.getJobId());
        if(worker!=null) worker.interrupt();
        return false;
    }
}
