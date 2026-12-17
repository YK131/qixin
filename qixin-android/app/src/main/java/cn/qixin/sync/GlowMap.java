package cn.qixin.sync;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import android.net.Uri;
import org.json.*;
import java.time.*;
import java.util.*;
import static cn.qixin.sync.GlowForecast.*;
import static java.lang.Math.*;

final class GlowMap extends View {
    static final String CITIES="北京 39.90 116.41\n天津 39.12 117.20\n石家庄 38.04 114.51\n太原 37.87 112.55\n呼和浩特 40.84 111.75\n沈阳 41.81 123.43\n长春 43.82 125.32\n哈尔滨 45.80 126.54\n上海 31.23 121.47\n南京 32.06 118.80\n杭州 30.27 120.16\n合肥 31.82 117.23\n福州 26.08 119.30\n南昌 28.68 115.86\n济南 36.65 117.12\n郑州 34.75 113.62\n武汉 30.59 114.30\n长沙 28.23 112.94\n广州 23.13 113.27\n南宁 22.82 108.37\n海口 20.04 110.20\n重庆 29.56 106.55\n成都 30.57 104.07\n贵阳 26.65 106.63\n昆明 25.04 102.71\n拉萨 29.65 91.12\n西安 34.34 108.94\n兰州 36.06 103.83\n西宁 36.62 101.78\n银川 38.49 106.23\n乌鲁木齐 43.82 87.62\n香港 22.32 114.17\n澳门 22.20 113.54\n台北 25.03 121.56\n喀什 39.47 75.99\n三亚 18.25 109.51\n日喀则 29.27 88.88\n敦煌 40.14 94.66\n大连 38.92 121.61\n青岛 36.07 120.38\n深圳 22.54 114.06\n厦门 24.48 118.09\n大理 25.61 100.27\n阿勒泰 47.84 88.14\n海拉尔 49.21 119.74\n漠河 52.97 122.54\n佳木斯 46.80 130.32\n格尔木 36.41 94.90";
    private static final String PARKS="玄武湖公园 32.075 118.797\n鱼嘴湿地公园 31.970 118.685\n幕燕滨江风貌区 32.135 118.796\n石臼湖 31.46 118.89\n颐和园 39.999 116.275\n景山公园 39.925 116.396\n外滩 31.240 121.490\n世纪公园 31.217 121.550\n西湖白堤 30.258 120.145\n湘湖 30.144 120.215\n东湖绿道 30.556 114.379\n海珠湖 23.068 113.311\n深圳湾公园 22.522 114.001\n兴隆湖 30.417 104.078\n苏州金鸡湖 31.313 120.707\n巢湖岸边 31.707 117.321\n厦门环岛路 24.434 118.138\n青岛奥帆中心 36.057 120.396\n橘子洲 28.182 112.965\n大明湖 36.675 117.022\n滇池海埂公园 24.957 102.657";
    static class Site {
        final String name;
        final double lat,lon;
        double distance;
        Event event;
        Site(String name,double lat,double lon){this.name=name;this.lat=lat;this.lon=lon;}
        String text() {
            return name+"   "+(event==null?"—":event.score+" 分   "+event.window());
        }
    }

    static List<Site> sites(String list) {
        List<Site> result=new ArrayList<>();
        for(String line:list.split("\n")) {
            String[] a=line.split(" ");
            result.add(new Site(a[0],Double.parseDouble(a[1]),Double.parseDouble(a[2])));
        }
        return result;
    }
    static String url(List<Site> sites,String zone) {
        StringJoiner x=new StringJoiner(","),y=new StringJoiner(",");
        for(Site s:sites){x.add(Double.toString(s.lat));y.add(Double.toString(s.lon));}
        return "https://api.open-meteo.com/v1/forecast?latitude="+x+"&longitude="+y
                +"&hourly=cloud_cover_low,cloud_cover_mid,cloud_cover_high,precipitation,visibility&daily=sunrise,sunset&forecast_days=7&timezone="
                +Uri.encode(zone)+"&models=ecmwf_ifs";
    }
    static void estimate(List<Site> points,JSONArray raw,Event selected) {
        for(int i=0;i<points.size();i++) {
            JSONObject data=raw.optJSONObject(i);
            if(data==null) continue;
            try {
                JSONObject days=data.getJSONObject("daily"),hourly=data.getJSONObject("hourly");
                JSONArray times=days.getJSONArray(selected.dawn?"sunrise":"sunset");
                Site site=points.get(i);
                for(int j=0;j<times.length();j++) {
                    String stamp=times.optString(j);
                    if(!stamp.startsWith(selected.at.toLocalDate().toString())) continue;
                    LocalDateTime at=LocalDateTime.parse(stamp);
                    Geometry g=new Geometry(at.toLocalDate(),site.lat,selected.dawn);
                    if(!Double.isFinite(g.azimuth)) continue;
                    Sky[] series={Sky.at(hourly,at.minusHours(1)),Sky.at(hourly,at),Sky.at(hourly,at.plusHours(1))};
                    if(series[1]!=null) site.event=new Event(selected.dawn,at,g,series[1],series,new Sky[3][15],new GlowAir(data,at));
                }
            } catch(JSONException | DateTimeException missing) { /* Leave this city unscored. */ }
        }
    }

    static List<Site> nearby(double lat,double lon) {
        List<Site> points=sites(PARKS);
        try {
            String query="[out:json][timeout:8];(nwr[\"tourism\"=\"viewpoint\"][\"name\"](around:15000,"+lat+","+lon+");"
                    +"nwr[\"leisure\"=\"park\"][\"name\"](around:15000,"+lat+","+lon+"););out center 40;";
            String reply=ToolPages.getText("https://overpass.kumi.systems/api/interpreter?data="+Uri.encode(query),3500,9000);
            JSONArray list=new JSONObject(reply).getJSONArray("elements");
            for(int i=0;i<list.length();i++) {
                JSONObject place=list.getJSONObject(i),pos=place.optJSONObject("center");
                if(pos==null) pos=place;
                points.add(new Site(place.getJSONObject("tags").getString("name"),pos.getDouble("lat"),pos.getDouble("lon")));
            }
        } catch(Exception offline) { /* Static candidates below. */ }
        for(Site p:points) p.distance=111*hypot(p.lat-lat,(p.lon-lon)*cos(toRadians(lat)));
        points.removeIf(p->!(p.distance<=35));
        points.sort(Comparator.comparingDouble(p->p.distance));
        Set<String> used=new HashSet<>();
        points.removeIf(p->!used.add(p.name));
        return new ArrayList<>(points.subList(0,min(10,points.size())));
    }

    static void load(MainActivity app,LinearLayout parent,Event event,GlowForecast sky,boolean local) {
        parent.removeAllViews();
        app.label(parent,local?"正在查找附近公园和观景台…":"正在加载 48 城 EC 云量…",14,app.look.muted);
        List<Site> points=new ArrayList<>();
        app.tools().load(()->{
            points.addAll(local?nearby(sky.lat,sky.lon):sites(CITIES));
            if(!points.isEmpty()) {
                String reply=ToolPages.getText(url(points,local?sky.zone:"Asia/Shanghai"),6000,13000);
                estimate(points,reply.trim().startsWith("[")?new JSONArray(reply):new JSONArray().put(new JSONObject(reply)),event);
            }
            return new JSONObject();
        },ignored->{
            if(!parent.isAttachedToWindow()) return;
            parent.removeAllViews();
            points.removeIf(p->p.event==null);
            points.sort(Comparator.comparingInt((Site p)->p.event.score).reversed());
            if(points.isEmpty()) {
                app.label(parent,local ? "未取得附近点位。请选择面向"+event.direction()+"的开阔公共区域，避开山体和高楼。"
                        : "所选日期暂无可用的城市预报。",14,app.look.muted);
                return;
            }
            app.label(parent,WeatherForecast.date(event.at.toLocalDate())+event.name()+" · "+(local?"附近候选点":"全国城市热力图 · 北京时间"),15,app.look.ink);
            if(!local) parent.addView(new GlowMap(app,points,parent),0,new LinearLayout.LayoutParams(-1,app.dp(235)));
            for(Site s:points.subList(0,min(points.size(),5))) {
                String extra=local?String.format(Locale.CHINA,"\n约 %.1f km · %.4f, %.4f",s.distance,s.lat,s.lon):"";
                app.label(parent,s.text()+extra,14,app.look.ink);
            }
            app.label(parent,"仅用当地 EC 云量和能见度等基础数据粗排，未计入远方光路。"
                    +(local?"候选点来自内置清单及 © OpenStreetMap 贡献者。请核对开放时间与安全性。":"点选色斑查看城市。蓝色偏弱，黄色一般，橙红较佳。空白处无采样。"),12,app.look.muted);
        },()->{
            parent.removeAllViews();
            app.label(parent,"暂时无法加载区域预报，请稍后重试。",14,app.look.muted);
        });
    }

    final List<Site> points;
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    final TextView choice;
    Site picked;
    GlowMap(MainActivity app,List<Site> points,LinearLayout parent) {
        super(app); this.points=points; picked=points.get(0);
        choice=app.label(parent,picked.text(),15,app.look.accent);
        setClickable(true);setContentDescription("全国城市观赏指数热力图");
    }
    float x(Site p){return (float)((p.lon-72)/63*getWidth());}
    float y(Site p){return (float)((56-p.lat)/41*getHeight());}
    @Override protected void onDraw(Canvas c) {
        float w=getWidth(),h=getHeight(),r=w*.065f;
        paint.setColor(0xff182a40);c.drawRoundRect(0,0,w,h,18,18,paint);
        for(Site s:points) {
            int col=s.event.score>=75?0xffff624a:s.event.score>=55?0xffffa44c:s.event.score>=30?0xffffd871:0xff639cd4;
            paint.setShader(new RadialGradient(x(s),y(s),r,Appearance.alpha(col,165),Appearance.alpha(col,0),Shader.TileMode.CLAMP));
            c.drawCircle(x(s),y(s),r,paint);paint.setShader(null);paint.setColor(col);c.drawCircle(x(s),y(s),r*.15f,paint);
        }
        paint.setColor(0xffffffff);paint.setTextSize(w*.038f);
        float tx=min(w-paint.measureText(picked.name)-6,x(picked)+r*.35f);
        c.drawText(picked.name,tx,max(r,y(picked)-r*.25f),paint);
        c.drawCircle(x(picked),y(picked),r*.2f,paint);
    }
    @Override public boolean onTouchEvent(MotionEvent m) {
        if(m.getAction()==MotionEvent.ACTION_UP) {
            double best=Double.MAX_VALUE;
            for(Site s:points) {
                double d=hypot(x(s)-m.getX(),y(s)-m.getY());
                if(d<best){best=d;picked=s;}
            }
            choice.setText(picked.text());invalidate();performClick();
        }
        return true;
    }
}
