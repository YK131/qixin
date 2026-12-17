package cn.qixin.sync;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.LocalDateTime;
import java.util.List;

import static cn.qixin.sync.WeatherForecast.*;
import static cn.qixin.sync.GlowViews.*;
import static cn.qixin.sync.GlowForecast.*;

final class GlowPanel {
    private final MainActivity app;
    private final String city;
    private final Appearance look;
    private final GlowForecast forecast;
    private final List<Event> events;
    private final Runnable refresh;
    private LinearLayout content;

    GlowPanel(MainActivity app,String city,WeatherForecast weather,Runnable refresh) {
        this.app=app;
        this.city=city;
        look=app.look;
        forecast=weather.sky();
        events=forecast.events;
        this.refresh=refresh;
    }

    void banner(LinearLayout parent) {
        LocalDateTime now=forecast.localNow();
        Event next=forecast.next(now);
        if (next==null) {
            LinearLayout card=app.card(parent);
            app.homeHeading(card,"火烧云预报","更新天气  ›",refresh);
            String reason = events.isEmpty() ? "暂无可用的日出日落时间" :
                    events.get(events.size()-1).end.isBefore(now) ? "预报时段已过" : "暂缺分层云量数据";
            app.label(card,reason,13,look.muted);
            return;
        }
        FrameLayout box=scene(parent,next,"火烧云预报   ›",date(next.at.toLocalDate())+" "+next.name()
                +"   "+next.score+" 分",next.window()+"   "+next.direction());
        box.setFocusable(true);
        box.setContentDescription("查看七天火烧云预报，"+next.name()+next.score+"分，"+next.window());
        look.feedback(box);
        box.setOnClickListener(v -> open(next));
    }

    private FrameLayout scene(LinearLayout parent,Event e,String heading,String main,String sub) {
        FrameLayout box=new FrameLayout(app);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.setMargins(0,app.dp(4),0,app.dp(10));
        parent.addView(box,params);
        box.addView(new GlowArt(app,e,parent==content),new FrameLayout.LayoutParams(-1,-1));
        LinearLayout labels=app.column();
        labels.setPadding(app.dp(17),app.dp(10),app.dp(8),app.dp(11));
        box.addView(labels,new FrameLayout.LayoutParams(-1,-2));
        line(labels,heading,14,0xffffd8b6);
        line(labels,main,21,0xffffffff);
        line(labels,sub,13,0xffffefda);
        return box;
    }

    private void line(LinearLayout parent,String text,int size,int color) {
        TextView label=app.label(parent,text,size,color);
        look.text(label,size,size>13);
        label.setShadowLayer(app.dp(4),0,1,0xc029192c);
    }

    void open(Event selected) {
        app.toolScreen("火烧云预报",city+"  ·  当地时间  ·  "+forecast.issued.format(STAMP)+" 预报");
        content=app.column();
        app.page().addView(content);
        select(selected);
    }

    private void select(Event event) {
        content.removeAllViews();
        if(app.page().getParent() instanceof android.widget.ScrollView)
            ((android.widget.ScrollView)app.page().getParent()).scrollTo(0,0);
        LocalDateTime now=forecast.localNow();
        boolean expired=event.end.isBefore(now);
        String stamp = expired ? "已结束" : now.isBefore(event.start) ? event.rating() : "观赏时段内";
        scene(content,event,date(event.at.toLocalDate())+" "+event.name()+"  ·  "+stamp+"  ·  天空示意",
                event.score<0 ? "暂无评分" : "观赏指数 "+event.score+" 分",event.window()+"   "+event.direction());

        if(event.sky!=null) chart(app,content,event);
        LinearLayout choices=app.card(content);
        app.homeHeading(choices,"七天霞光日历","评分说明  ›",this::explain);
        Event best=null;
        LinearLayout row=null;
        java.time.LocalDate rowDate=null;
        for (Event e:events) {
            if (!e.end.isBefore(now) && e.score>=0 && (best==null || e.score>best.score)) best=e;
            if (!e.at.toLocalDate().equals(rowDate)) {
                row=app.row(choices);
                rowDate=e.at.toLocalDate();
            }
            String label = e.at.getMonthValue()+"/"+e.at.getDayOfMonth()+" "+e.name()+"  "
                    +(e.score<0 ? "—" : e.score+"分");
            TextView item=app.button(row,label,()->select(e),e==event);
            look.text(item,13,e==event);
            item.setMinHeight(app.dp(43));
            item.setContentDescription(label+(e.end.isBefore(now) ? " 已结束" : "")+(e==event ? " 已选" : ""));
            if (e.end.isBefore(now) && e!=event) item.setAlpha(.65f);
        }
        if (best!=null) {
            final Event target=best;
            TextView tip=app.label(choices,best.score>=55 ? "优先看  "+date(best.at.toLocalDate())+" "+best.name()+"   "+best.window()+"  ›"
                    : "未来几个时段条件一般，可临近时再刷新。",14,look.accent);
            if (best.score>=55) {
                tip.setFocusable(true);
                tip.setOnClickListener(v->select(target));
            }
        }
        LinearLayout info=app.card(content);
        app.title(info,event.dawn ? "朝霞观赏条件" : "晚霞观赏条件");
        app.label(info,(event.dawn ? "日出 " : "日落 ")+event.at.format(Course.CLOCK)+"  ·  面向"+event.direction(),14,look.accent);
        app.label(info,event.reason,15,look.ink);
        Sky sky=event.sky;
        if (sky!=null) {
            bar(info,"高云",sky.high,look.dark ? 0xffffbf98 : 0xffb65439);
            bar(info,"中云",sky.mid,look.dark ? 0xffd4afff : 0xff935ba6);
            bar(info,"低云",sky.low,look.dark ? 0xff99cffa : 0xff48749d);
            String sight=Double.isFinite(sky.visibility) ? unit(sky.visibility/1000," km") : "暂无";
            app.label(info,"能见度 "+sight+"   ·   小时降水 "+mm(sky.rain),13,look.muted);
            app.label(info,event.samples==0?"仅本地估算，远方光路缺测":"透光指数 "+Math.round(100*event.transmission)
                    +"  ·  已采样 "+event.samples+"/15 个点",13,look.muted);
            if(event.samples>0) app.label(info,"左侧 / 中心 / 右侧透光指数    "+Math.round(event.directions[0]*100)+"  /  "
                    +Math.round(event.directions[1]*100)+"  /  "+Math.round(event.directions[2]*100),13,look.muted);
            app.label(info,"云面覆盖估算 "+unit(100*event.coverage,"%")+"  ·  色彩潜力 "+unit(100*event.colour*event.transmission*event.coverage," 分"),14,look.ink);
            GlowAir a=event.air;
            LinearLayout air=app.card(content);
            app.title(air,"大气与云层");
            app.label(air,"ECMWF CAMS  ·  气溶胶光学厚度 "+num(a.aod,""),14,look.ink);
            app.label(air,"PM2.5 "+unit(a.pm," μg/m³")+"   ·   沙尘 "+unit(a.dust," μg/m³")
                    +"\n相对湿度 "+unit(a.rh,"%")+"   ·   整层水汽 "+unit(a.water," kg/m²"),13,look.muted);
            app.label(air,a.family+"  ·  湿层跨度 "+num(a.depth," km"),14,look.ink);
            app.label(air,"代表高度 "+num(a.midBase," km")+" / "+num(a.highBase," km")
                    +"\n根据气压层和温湿度估算。缺测用典型高度，— 表示无资料。",12,look.muted);
            if(a.wind) {
                app.title(air,"高空风场");
                for(int i=0;i<6;i++)
                    app.label(air,GlowAir.LEVELS[i]+" hPa     来向 "+unit(a.from[i],"°")+"     "+unit(a.speed[i]," km/h"),14,look.ink);
                app.label(air,Double.isFinite(event.trend) ? (event.trend>.57?"上游云层移入后，条件可能改善":event.trend<.43?
                        "上游云层移入后，条件可能变差":"上游云量变化较小"):"上游不在取样区域，未做移流修正",13,look.accent);
            }
            LinearLayout guide=app.card(content);
            app.title(guide,"观赏与拍摄");
            guide.addView(new Compass(app,forecast,event),new LinearLayout.LayoutParams(-1,-2));
            app.label(guide,"角度从真北顺时针计算，磁偏角按所选地点估算。请远离金属并保持手机水平，避免直视太阳。",12,look.muted);
            app.label(guide,"建议提前 15 分钟到场。低感光度 ISO 50–100，曝光补偿 −0.7 EV，优先保留亮部。天色偏暗时用三脚架。",14,look.ink);
            app.label(guide,"附近查询将所选坐标发给 OpenStreetMap 的 Overpass 服务。",12,look.muted);
            LinearLayout nearby=app.column();
            app.button(guide,"附近观赏点",()->GlowMap.load(app,nearby,event,forecast,true),false);
            guide.addView(nearby);
        }
        LinearLayout region=app.card(content);
        app.title(region,"卫星与区域预报");
        app.label(region,event.air.satellite<0 ? "红外观测与预报有偏差，限幅前修正项 "+num(event.air.satellite," 分")
                :"日出日落临近时更新天气，可尝试获取红外修正。本次无修正。",13,look.muted);
        LinearLayout map=app.column();
        LinearLayout actions=app.row(region);
        app.button(actions,"卫星云图",()->Satellite.show(app,map,forecast.lat,forecast.lon,forecast.zone),false);
        app.button(actions,"全国热力图",()->GlowMap.load(app,map,event,forecast,false),false);
        region.addView(map);
        LinearLayout prefs=app.card(content);
        GlowAlerts.control(app,prefs);
        app.button(prefs,"查看本地预报记录",()->history(app),false);
        app.label(content,"仅使用 ECMWF IFS 预报，辅以 ECMWF CAMS 大气数据和葵花卫星观测。分数为经验指数，不代表发生概率。",13,look.muted);
        app.button(content,"返回天气",refresh,false);
    }

    private void bar(LinearLayout parent,String title,double fraction,int color) {
        LinearLayout row=app.row(parent);
        row.setGravity(Gravity.CENTER_VERTICAL);
        app.label(row,title,13,look.ink).setLayoutParams(new LinearLayout.LayoutParams(app.dp(48),-2));
        LinearLayout track=app.row(row);
        track.setLayoutParams(new LinearLayout.LayoutParams(0,app.dp(7),1));
        track.setBackground(app.background(look.stroke,5));
        track.setWeightSum(1);
        View fill=new View(app);
        fill.setBackground(app.background(color,5));
        track.addView(fill,new LinearLayout.LayoutParams(0,-1,(float)fraction));
        TextView label=app.label(row,unit(100*fraction,"%"),13,look.ink);
        label.setGravity(Gravity.END);
        label.setLayoutParams(new LinearLayout.LayoutParams(app.dp(60),-2));
    }

    private void explain() {
        new LakeDialog.Builder(app).setTitle("火烧云评分说明").setMessage(
                "栖心根据预报地点的日出日落时间，按 5 分钟步长估算太阳高度、云层着色、气溶胶散射、视线、云型与移动趋势。高峰附近达到峰值约 58% 的连续区间为建议时段，弱霞光仅给出日出日落附近参考窗口。方位角从正北顺时针算起。"
                +"\n\n中高云为霞光提供着色面，过少或过密都会失分。低云、降水和较差的能见度会降低观赏指数。"
                +"\n\n在太阳方向和左右 12° 各取 30、60、120、200、300 公里处的云量，估计斜射光穿过云层后能否照亮本地中高云。仅有本地资料时保守估算。"
                +"\n\n75 分以上很值得看，55–74 分值得期待，30–54 分可以留意，低于 30 分条件偏弱。建议提前到达视野开阔处，避免直视太阳。")
                .setPositiveButton("知道了",null).show();
    }
}
