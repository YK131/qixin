package cn.qixin.sync;

import android.graphics.*;
import android.widget.ImageView;
import android.widget.LinearLayout;
import org.json.*;
import java.io.*;
import java.net.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import static java.lang.Math.*;

/** JMA Himawari B13 infrared display tiles. Brightness is a proxy only, not optical depth. */
final class Satellite {
    static final String ROOT="https://www.jma.go.jp/bosai/himawari/data/satimg/";
    static final DateTimeFormatter FORMAT=DateTimeFormatter.ofPattern("yyyyMMddHHmmss",Locale.ROOT);
    final Bitmap tile;
    final double fraction;
    final LocalDateTime utc;
    final int x,y;
    final String url;
    Satellite(double lat,double lon,String time) {
        utc=LocalDateTime.parse(time,FORMAT);
        double u=(lon+180)/360*32, v=(1-log(tan(PI/4+toRadians(lat)/2))/PI)*16;
        x=(int)((u-floor(u))*256); y=(int)((v-floor(v))*256);
        url=ROOT+time+"/fd/"+time+"/B13/TBB/5/"+(int)u+"/"+(int)v+".jpg";
        tile=null;
        fraction=Double.NaN;
    }
    private Satellite(Satellite region,Bitmap b) throws IOException {
        tile=b; utc=region.utc; url=region.url; x=region.x; y=region.y;
        if(b==null || b.getWidth()!=256 || b.getHeight()!=256) throw new IOException();
        int count=0,bright=0;
        for(int j=max(0,y-10);j<=min(255,y+10);j++)
            for(int i=max(0,x-10);i<=min(255,x+10);i++) {
                int pixel=b.getPixel(i,j);
                if(Color.alpha(pixel)<128 || Color.red(pixel)<5) continue;
                count++;
                if(Color.red(pixel)>138) bright++;
            }
        if(count<90) throw new IOException();
        fraction=bright/(double)count;
    }

    static Satellite latest(double lat,double lon) throws Exception {
        if(!(lat>=-60 && lat<=65 && lon>76 && lon<180)) throw new IOException();
        JSONArray times=new JSONArray(ToolPages.getText(ROOT+"targetTimes_fd.json",3500,5000));
        String newest="";
        for(int i=0;i<times.length();i++) {
            String t=times.getJSONObject(i).optString("basetime");
            if(t.matches("[0-9]{14}") && t.compareTo(newest)>0) newest=t;
        }
        Satellite region=new Satellite(lat,lon,newest);
        HttpURLConnection conn=(HttpURLConnection)new URL(region.url).openConnection();
        conn.setConnectTimeout(4000); conn.setReadTimeout(5000); conn.setInstanceFollowRedirects(false);
        try(InputStream input=conn.getInputStream()) {
            return new Satellite(region,BitmapFactory.decodeStream(input));
        } finally { conn.disconnect(); }
    }

    static JSONObject observeIfClose(JSONObject raw) throws Exception {
        JSONObject daily=raw.getJSONObject("daily");
        ZoneId zone=ZoneId.of(raw.getString("timezone"));
        LocalDateTime now=LocalDateTime.now(zone);
        if(!now.toLocalDate().toString().equals(daily.getJSONArray("time").getString(0))) return null;
        for(String key:new String[]{"sunrise","sunset"}) {
            String t=daily.getJSONArray(key).optString(0);
            if(t.length()<16) continue;
            long remaining=Duration.between(now,LocalDateTime.parse(t)).toMinutes();
            if(remaining< -15 || remaining>60) continue;
            Satellite sat=latest(raw.getDouble("latitude"),raw.getDouble("longitude"));
            long age=Duration.between(sat.utc,LocalDateTime.now(ZoneOffset.UTC)).toMinutes();
            if(age<0 || age>40) return null;
            return new JSONObject().put("utc",sat.utc.toString()).put("bright",sat.fraction);
        }
        return null;
    }

    static double correction(JSONObject raw,LocalDateTime at) {
        JSONObject obs=raw.optJSONObject("satellite");
        if(obs==null) return 0;
        try {
            LocalDateTime local=LocalDateTime.parse(obs.optString("utc")).atOffset(ZoneOffset.UTC)
                    .atZoneSameInstant(ZoneId.of(raw.optString("timezone"))).toLocalDateTime();
            long minutes=Duration.between(local,at).toMinutes();
            if(minutes< -15 || minutes>95) return 0;
            GlowForecast.Sky cloud=GlowForecast.Sky.at(raw.optJSONObject("hourly"),local);
            double bright=obs.optDouble("bright");
            if(cloud==null || !(bright>=0 && bright<=1)) return 0;
            double predicted=GlowForecast.clamp(GlowLog.proxy(cloud)+raw.optDouble("qixin_proxy_bias",0));
            // Disagreement reduces confidence in colour, never convert a satellite picture into a probability.
            return -min(6,abs(bright-predicted)*8);
        } catch(DateTimeException invalid) {return 0;}
    }

    static void show(MainActivity app,LinearLayout area,double lat,double lon,String zone) {
        area.removeAllViews();
        app.label(area,"加载葵花卫星红外云图…",14,app.look.muted);
        final Satellite[] frame=new Satellite[1];
        app.tools().load(()->{frame[0]=latest(lat,lon);return new JSONObject();},ignored->{
            if(!area.isAttachedToWindow()) return;
            Satellite s=frame[0];
            area.removeAllViews();
            Bitmap image=s.tile.copy(Bitmap.Config.ARGB_8888,true);
            Canvas canvas=new Canvas(image);
            Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2);p.setColor(0xffffa952);
            canvas.drawCircle(s.x,s.y,6,p);
            ImageView view=new ImageView(app);
            view.setImageBitmap(image);view.setAdjustViewBounds(true);
            area.addView(view,new LinearLayout.LayoutParams(-1,-2));
            app.label(area,"日本气象厅 Himawari · B13 红外\n"+s.utc.atOffset(ZoneOffset.UTC).atZoneSameInstant(ZoneId.of(zone)).format(WeatherForecast.STAMP)
                    +" 当地时间 · 橙圈为所选地点\n亮区多为较冷云顶。周边亮区占比 "+WeatherForecast.unit(100*s.fraction,"%")+"，不能直接当成云量。",13,app.look.muted);
        },()->{
            area.removeAllViews();
            app.label(area,"本地区暂无可用的葵花卫星图像，请稍后重试。",14,app.look.muted);
        });
    }
}
