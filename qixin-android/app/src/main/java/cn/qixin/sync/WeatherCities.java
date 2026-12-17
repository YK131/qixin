package cn.qixin.sync;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.location.*;
import android.os.*;
import android.widget.*;
import org.json.*;
import java.util.Locale;

/** A foreground, one-shot position request. Never installs a background location listener. */
final class WeatherCities {
    static final String KEY="weather-favorites";
    static final int REQUEST=2311;
    private final MainActivity app;
    private final SharedPreferences prefs;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private LinearLayout favorites;
    private Button locate;
    private LocationListener listener;
    private final Runnable timeout=()->{cancel();message("定位超时，请尝试搜索城市");};
    WeatherCities(MainActivity app) {this.app=app;prefs=DesktopData.tools(app);}

    static int index(JSONArray rows,double lat,double lon) {
        for(int i=0;i<rows.length();i++) {
            JSONObject s=rows.optJSONObject(i);
            if(s!=null && Math.abs(s.optDouble("lat")-lat)<.0001 && Math.abs(s.optDouble("lon")-lon)<.0001) return i;
        }
        return -1;
    }
    void show() {
        cancel();
        LinearLayout top=app.card(app.page());
        app.title(top,prefs.getString("weather-city","南京"));
        locate=app.button(top,"定位当前位置",this::request,true);
        locate.addOnAttachStateChangeListener(new android.view.View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(android.view.View v) {}
            @Override public void onViewDetachedFromWindow(android.view.View v) {
                if(v==locate) {cancel();locate=null;favorites=null;}
            }
        });
        app.label(top,"仅本次获取位置，坐标约取到 1 公里，发送到 Open-Meteo 获取天气。后台只更新已选地点。",12,app.look.muted);
        favorites=app.card(app.page());
        render();
    }

    private void render() {
        favorites.removeAllViews();
        app.title(favorites,"我的城市");
        JSONArray rows=DesktopData.array(prefs.getString(KEY,"[]"));
        double lat=Double.parseDouble(prefs.getString("weather-lat","32.0603"));
        double lon=Double.parseDouble(prefs.getString("weather-lon","118.7969"));
        if(index(rows,lat,lon)<0) app.button(favorites,"＋ 收藏当前地点",()->{
            try {
                rows.put(new JSONObject().put("city",prefs.getString("weather-city","南京")).put("lat",lat).put("lon",lon));
                save(rows);
            } catch(JSONException invalid) {message("无法收藏此地点");}
        },false);
        for(int i=0;i<rows.length();i++) {
            JSONObject place=rows.optJSONObject(i);
            if(place==null) continue;
            final int at=i;
            String name=place.optString("city");
            double x=place.optDouble("lat"),y=place.optDouble("lon");
            LinearLayout row=app.row(favorites);
            Button pick=app.button(row,name,()->app.tools().saveLocation(name,x,y),i==index(rows,lat,lon));
            pick.setSingleLine();pick.setEllipsize(android.text.TextUtils.TruncateAt.END);
            Button remove=app.button(row,"移除",()->{rows.remove(at);save(rows);},false);
            remove.setContentDescription("移除收藏 "+name);
            remove.setLayoutParams(new LinearLayout.LayoutParams(app.dp(68),-2));
        }
    }
    private void save(JSONArray rows) {prefs.edit().putString(KEY,rows.toString()).apply();render();}
    private void message(String text) {Toast.makeText(app,text,Toast.LENGTH_SHORT).show();}
    private void request() {
        if(app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED) {
            app.requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION},REQUEST);
        } else locate();
    }
    void locate() {
        if(locate==null || !locate.isAttachedToWindow()) return;
        if(app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED) {
            message("未授权定位，可以搜索城市或填写坐标");return;
        }
        LocationManager lm=app.getSystemService(LocationManager.class);
        cancel();
        try {
            String provider=null;
            if(Build.VERSION.SDK_INT>=31 && lm.isProviderEnabled(LocationManager.FUSED_PROVIDER)) provider=LocationManager.FUSED_PROVIDER;
            else if(lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) provider=LocationManager.NETWORK_PROVIDER;
            else if(lm.isProviderEnabled(LocationManager.GPS_PROVIDER) &&
                    app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)
                provider=LocationManager.GPS_PROVIDER;
            if(provider==null) {message("没有可用的位置服务，请开启系统定位或搜索城市");return;}
            locate.setText("正在定位…");locate.setEnabled(false);
            listener=new LocationListener() {
                public void onLocationChanged(Location loc) {
                    if(listener!=this) return;
                    cancel();
                    if(!locate.isAttachedToWindow()) return;
                    double x=Math.round(loc.getLatitude()*100)/100d,y=Math.round(loc.getLongitude()*100)/100d;
                    app.tools().saveLocation(String.format(Locale.CHINA,"定位 %.2f, %.2f",x,y),x,y);
                }
                public void onStatusChanged(String p,int status,Bundle extras) {}
                public void onProviderEnabled(String p) {}
                public void onProviderDisabled(String p) {if(listener==this) timeout.run();}
            };
            lm.requestLocationUpdates(provider,0,0,listener,Looper.getMainLooper());
            handler.postDelayed(timeout,15000);
        } catch(SecurityException | IllegalArgumentException error) {cancel();message("暂时无法定位，请搜索城市");}
    }
    void cancel() {
        handler.removeCallbacks(timeout);
        if(listener!=null) {
            try {app.getSystemService(LocationManager.class).removeUpdates(listener);} catch(SecurityException ignored) { }
            listener=null;
        }
        if(locate!=null) {locate.setText("定位当前位置");locate.setEnabled(true);}
    }
}
