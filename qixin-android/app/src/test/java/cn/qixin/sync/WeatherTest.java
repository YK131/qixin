package cn.qixin.sync;

import android.app.Application;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.ViewFlipper;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import static org.junit.Assert.*;
import static cn.qixin.sync.WeatherForecast.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, qualifiers="zh-rCN-w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WeatherTest {
    final Application context = RuntimeEnvironment.getApplication();

    JSONObject sample() throws Exception {
        LocalDateTime first = LocalDateTime.of(2026,12,31,23,0);
        JSONObject raw = new JSONObject().put("qixin_model",IFS).put("timezone","Asia/Shanghai");
        raw.put("current",new JSONObject().put("time",first.plusMinutes(45).toString()).put("temperature_2m",-2.0)
                .put("weather_code",1).put("is_day",0).put("apparent_temperature",-5).put("relative_humidity_2m",65)
                .put("wind_direction_10m",315).put("wind_speed_10m",14).put("pressure_msl",1014));
        JSONObject hourly = new JSONObject(), daily = new JSONObject();
        for (int i=-23;i<52;i++) {
            LocalDateTime time=first.plusHours(i);
            hourly.accumulate("time",time.toString()).accumulate("temperature_2m",Math.cos(i*.3)*6-2)
                    .accumulate("weather_code",i==1 ? 85 : 0).accumulate("precipitation_probability",i==1?100:0);
        }
        for (int i=0;i<7;i++)
            daily.accumulate("time",first.toLocalDate().plusDays(i).toString()).accumulate("weather_code",i==4 ? 75 : 1)
                    .accumulate("temperature_2m_min",-7+i).accumulate("temperature_2m_max",3+i);
        return raw.put("hourly",hourly).put("daily",daily);
    }

    @Test public void timeZoneAndSnow() throws Exception {
        JSONObject raw = sample();
        WeatherForecast w=new WeatherForecast(raw);
        assertEquals("西北风",w.direction);
        assertEquals(48,w.hours.size());
        assertEquals("23:00",w.hours.get(0).label());
        assertEquals("00:00",w.hours.get(1).label());
        assertEquals("1月1日 00:00  阵雪",w.snowNotice());
        assertTrue(w.snowOn(w.days.get(1).date));
        raw.getJSONObject("hourly").getJSONArray("weather_code").put(24,66);
        assertEquals("1月4日  大雪",new WeatherForecast(raw).snowNotice());
        raw.getJSONObject("daily").getJSONArray("weather_code").put(4,0);
        assertEquals("",new WeatherForecast(raw).snowNotice());
        for (int code : new int[]{71,73,75,77,85,86}) {
            raw.getJSONObject("current").put("weather_code",code);
            assertTrue(new WeatherForecast(raw).snowNotice().contains(condition(code)));
        }
        for (int code : new int[]{-1,56,61,66,67,80,96,99}) assertFalse(snowy(code));
    }

    @Test public void ecOnly() throws Exception {
        String endpoint = endpoint(DesktopData.tools(context));
        assertTrue(endpoint.contains("timezone=auto"));
        assertTrue(endpoint.contains("precipitation_probability"));
        int[] calls={0};
        try {
            fetch(endpoint,url -> {
                calls[0]++;
                assertTrue(url.endsWith(IFS));
                return sample().put("hourly",new JSONObject());
            });
            fail("Invalid EC data should fail");
        } catch (org.json.JSONException expected) { assertEquals(1,calls[0]); }
        assertEquals("ECMWF IFS",new WeatherForecast(fetch(endpoint,url -> {
            assertTrue(url.endsWith(IFS));
            return sample();
        })).source);
        DesktopData.tools(context).edit().putString(CACHE,"bad data").apply();
        assertNull(cached(DesktopData.tools(context)));
    }

    @Test public void legacyAutomaticForecastIsIgnoredOnDesktop() throws Exception {
        android.content.SharedPreferences prefs=DesktopData.tools(context);
        prefs.edit().putString(CACHE,sample().put("qixin_model","auto").toString())
                .putString("weather-now","旧版天气").apply();
        assertNull(cached(prefs));
        DesktopUiTest ui=new DesktopUiTest();
        View card=ui.card(new DesktopData(context),DesktopWidget.Kind.WEATHER,100,330,148);
        assertFalse(ui.text(card).contains("旧版天气"));
        WeatherForecast.store(context,sample());
        assertNotNull(cached(prefs));
        assertFalse(prefs.contains("weather-now"));
    }

    @Test public void optInAndDuplicateSnowNotifications() throws Exception {
        MainActivity main=Robolectric.buildActivity(MainActivity.class).setup().get();
        android.app.NotificationManager manager=main.getSystemService(android.app.NotificationManager.class);
        android.app.job.JobScheduler jobs=main.getSystemService(android.app.job.JobScheduler.class);
        WeatherForecast w=new WeatherForecast(sample());
        SnowJob.notifyIfNeeded(main,w);
        assertEquals(0,Shadows.shadowOf(manager).size());
        SnowJob.configure(main,true);
        assertTrue(DesktopData.tools(main).getBoolean(SnowJob.ENABLED,false));
        assertNotNull(jobs.getPendingJob(1810));
        JSONObject far=sample();
        far.getJSONObject("hourly").getJSONArray("weather_code").put(24,0).put(49,73);
        SnowJob.notifyIfNeeded(main,new WeatherForecast(far));
        assertEquals(0,Shadows.shadowOf(manager).size());
        WeatherForecast.store(main,sample());
        assertEquals(1,Shadows.shadowOf(manager).size());
        assertEquals("2027-01-01",DesktopData.tools(main).getString("snow-event",""));
        manager.cancelAll();
        SnowJob.notifyIfNeeded(main,w);
        assertEquals(0,Shadows.shadowOf(manager).size());
        SnowJob.configure(main,false);
        assertNull(jobs.getPendingJob(1810));
        assertFalse(DesktopData.tools(main).getBoolean(SnowJob.ENABLED,true));
    }

    @Test public void flatPlot() throws Exception {
        JSONObject raw=sample();
        JSONArray temps=raw.getJSONObject("hourly").getJSONArray("temperature_2m");
        for (int i=0;i<temps.length();i++) temps.put(i,-3);
        WeatherForecast w=new WeatherForecast(raw);
        for (float y : HourlyChart.coordinates(w.hours,0,48,40,80)) assertEquals(60,y,.01);
    }

    JSONObject fixture() throws Exception {
        String path=System.getProperty("weather.fixture");
        if (path==null) return sample();
        return new JSONObject(new String(Files.readAllBytes(Paths.get(path)),java.nio.charset.StandardCharsets.UTF_8))
                .put("qixin_model",IFS);
    }

    static void measure(View v, int width, int height) {
        v.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        v.layout(0,0,width,height);
    }

    static void save(View v, String name) throws Exception {
        if (!Boolean.getBoolean("desktop.screenshots")) return;
        Bitmap bitmap=Bitmap.createBitmap(v.getWidth(),v.getHeight(),Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);
        canvas.drawColor(0xff92adba);
        v.draw(canvas);
        try(FileOutputStream file=new FileOutputStream("w23-"+name+".png")) {
            bitmap.compress(Bitmap.CompressFormat.PNG,100,file);
        }
    }

    @Test public void timeline() throws Exception {
        MainActivity app=Robolectric.buildActivity(MainActivity.class).setup().get();
        WeatherForecast f=new WeatherForecast(fixture());
        app.toolScreen("天气","当地时间  ·  气温 °C  ·  降水概率 %");
        WeatherPanel panel=new WeatherPanel(app,"南京",()->{},()->{});
        LinearLayout area=app.column();
        app.page().addView(area);
        panel.render(area,f,false,"");
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(410));
        View root=((ViewGroup)app.findViewById(android.R.id.content)).getChildAt(0);
        measure(root,390,844);
        save(root,"forecast");
        int chartAt=0;
        while(chartAt<area.getChildCount() && !(area.getChildAt(chartAt) instanceof LinearLayout &&
                ((LinearLayout)area.getChildAt(chartAt)).getChildAt(1) instanceof HorizontalScrollView)) chartAt++;
        assertTrue(chartAt<area.getChildCount());
        LinearLayout chart=(LinearLayout)area.getChildAt(chartAt);
        HorizontalScrollView scroll=(HorizontalScrollView)chart.getChildAt(1);
        HourlyChart hours=(HourlyChart)scroll.getChildAt(0);
        assertEquals(48,hours.getChildCount());
        assertTrue(scroll.canScrollHorizontally(1));
        scroll.scrollTo(57*8,0);
        hours.getChildAt(9).performClick();
        assertTrue(((TextView)chart.getChildAt(2)).getText().toString().contains(f.hours.get(9).label()));
        assertTrue(hours.getChildAt(9).isSelected());
        measure(root,390,844);
        save(root,"hours");
        if (Boolean.getBoolean("weather.frames")) {
            for (int i=0; i<96; i++) {
                double fraction = .5-.5*Math.cos(Math.PI*Math.min(1,Math.max(0,(i-10)/64d)));
                scroll.scrollTo((int)(57*(6+12*fraction)),0);
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
                save(root,"motion-"+i);
            }
        }
        scroll.scrollTo(5000,0);
        assertFalse(scroll.canScrollHorizontally(1));
        ((LinearLayout)chart.getChildAt(0)).getChildAt(1).performClick();
        assertEquals(0,scroll.getScrollX());
        ScrollView outer = (ScrollView)app.page().getParent();
        int offset=area.getTop()-8;
        outer.scrollTo(0,offset+area.getChildAt(chartAt+1).getTop());
        save(root,"insights");
        outer.scrollTo(0,offset+area.getChildAt(chartAt+4).getTop());
        save(root,"snow");
        outer.scrollTo(0,offset+area.getChildAt(chartAt+7).getTop());
        save(root,"week");
        outer.scrollTo(0,5000);
        save(root,"alerts");
        outer.scrollTo(0,0);
        app.look.mode=2;
        app.look.palette(app);
        app.toolScreen("天气","当地时间  ·  气温 °C  ·  降水概率 %");
        area=app.column();
        app.page().addView(area);
        panel.render(area,f,false,"");
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(410));
        root=((ViewGroup)app.findViewById(android.R.id.content)).getChildAt(0);
        measure(root,390,844);
        save(root,"dark");
        panel.render(area,new WeatherForecast(sample()),true,"");
        measure(root,310,710);
        save(root,"compact");
    }

    View widget(DesktopData data,int width,int height) {
        View v = new DesktopCard(context,data,DesktopWidget.Kind.WEATHER,99,width,height)
                .render().apply(context,new FrameLayout(context));
        measure(v,width,height);
        return v;
    }

    @Test public void widgetFramesAndPaging() throws Exception {
        DesktopData.tools(context).edit().putString(CACHE,fixture().toString()).apply();
        DesktopData data = new DesktopData(context);
        data.look.motion=true;
        Shadows.shadowOf(AppWidgetManager.getInstance(context)).bindAppWidgetId(99,new ComponentName(context,DesktopWidget.Weather.class));
        View wide=widget(data,330,150);
        assertEquals(16,((ViewFlipper)wide.findViewById(R.id.weather_motion)).getChildCount());
        save(wide,"widget");
        save(widget(data,148,110),"small");
        save(widget(data,110,96),"mini");
        wide.findViewById(R.id.desk_next).performClick();
        List<Intent> sent=Shadows.shadowOf(context).getBroadcastIntents();
        new DesktopWidget.Weather().onReceive(context,sent.get(sent.size()-1));
        assertEquals(1,DesktopWidget.offset(data.state,99,data.today));
        assertEquals(0,DesktopWidget.offset(data.state,101,data.today));
        save(widget(data,330,150),"later");
        data=new DesktopData(context);
        data.look.motion=false;
        assertEquals(1,((ViewFlipper)widget(data,260,140).findViewById(R.id.weather_motion)).getChildCount());
    }

    @Test @Config(sdk=26) @GraphicsMode(GraphicsMode.Mode.LEGACY)
    public void legacyWidget() throws Exception {
        DesktopData.tools(context).edit().putString(CACHE,sample().toString()).apply();
        View widget=widget(new DesktopData(context),300,140);
        assertTrue(((TextView)widget.findViewById(R.id.weather_detail)).getText().toString().contains("降雪提醒"));
    }
}
