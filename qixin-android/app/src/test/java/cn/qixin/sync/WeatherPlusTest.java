package cn.qixin.sync;

import android.app.*;
import android.app.job.JobScheduler;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import java.time.*;

import static cn.qixin.sync.WeatherInsights.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,qualifiers="zh-rCN-w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WeatherPlusTest {
    final WeatherTest t=new WeatherTest();
    final LocalDateTime now=LocalDateTime.of(2026,12,31,23,45);
    JSONObject mixed() throws Exception {
        JSONObject raw=t.sample(),data=raw.getJSONObject("hourly"),fine=new JSONObject();
        for(int i=0;i<10;i++) {
            double rain=i==2?.3:i==3?1.2:0;
            fine.accumulate("time",now.plusMinutes(15*i).toString()).accumulate("rain",rain)
                    .accumulate("precipitation",rain).accumulate("snowfall",0);
        }
        for(int i=0;i<data.getJSONArray("time").length();i++) {
            data.accumulate("snow_depth",.04).accumulate("snowfall",i==24 || i==25?.7:0)
                    .accumulate("precipitation",i==30?22:0).accumulate("wind_gusts_10m",i==29?71:8);
        }
        data.getJSONArray("temperature_2m").put(24,-10).put(27,37);
        return raw.put("minutely_15",fine).put("latitude",32.06).put("longitude",118.80);
    }
    @Test public void accumulationEndsAndGaps() throws Exception {
        JSONObject raw=mixed();
        Rain r=new Rain(new WeatherForecast(raw),now.plusMinutes(2));
        assertEquals(15,r.step);assertEquals(1,r.first);assertEquals(3,r.end);
        assertTrue(r.headline(now.plusMinutes(2)).contains("13 分钟"));
        assertTrue(r.headline(now.plusMinutes(2)).contains("00:30"));
        JSONObject fine=raw.getJSONObject("minutely_15");
        fine.getJSONArray("precipitation").put(2,1.4);fine.getJSONArray("snowfall").put(2,1);
        fine.getJSONArray("rain").put(2,0);
        assertEquals(2,new Rain(new WeatherForecast(raw),now).first);
        fine.getJSONArray("time").put(2,"missing");
        assertEquals(60,new Rain(new WeatherForecast(raw),now).step);
        assertNull(new Rain(new WeatherForecast(t.sample()),now).amount);
    }
    @Test public void snowDepthAndDuration() throws Exception {
        WeatherForecast f=new WeatherForecast(mixed());
        Snow s=new Snow(f);
        assertEquals(2,s.hours);assertEquals(1.4,s.amount,.001);assertEquals(4,s.depth,.001);
        assertEquals(LocalDate.of(2027,1,1),s.end.toLocalDate());
        assertTrue(s.summary(f).contains("1月1日"));
        assertFalse(new Snow(new WeatherForecast(t.sample())).known);
    }
    @Test public void skyAndAir() throws Exception {
        JSONObject raw=mixed();
        raw.getJSONObject("daily").put("sunrise",new JSONArray().put("2026-12-31T07:01"))
                .put("sunset",new JSONArray().put("2026-12-31T17:12"));
        raw.put("cams",new JSONObject("{time:['2026-12-31T23:00','2027-01-01T00:00'],pm2_5:[24,28],us_aqi:[151,155],uv_index:[0,0]}"));
        WeatherForecast f=new WeatherForecast(raw);
        Sun sun=new Sun(f);
        assertTrue(sun.morning.startsWith("06:"));assertTrue(sun.evening.startsWith("16:"));
        assertTrue(sun.phase>=0 && sun.phase<1);
        assertEquals("不健康",new Air(f).quality());assertEquals(27,new Air(f).pm,.01);
        assertEquals("—",new Sun(new WeatherForecast(t.sample())).evening);
        assertTrue(Double.isNaN(new Air(new WeatherForecast(t.sample())).uv));
    }
    @Test public void risksAndDeduplication() throws Exception {
        WeatherForecast f=new WeatherForecast(mixed());
        assertEquals(5,SevereWeather.risks(f).size());
        MainActivity app=Robolectric.buildActivity(MainActivity.class).setup().get();
        NotificationManager nm=app.getSystemService(NotificationManager.class);
        SevereWeather.check(app,f);
        assertEquals(0,Shadows.shadowOf(nm).size());
        SevereWeather.enable(app,true);SevereWeather.check(app,f);
        assertEquals(1,Shadows.shadowOf(nm).size());
        nm.cancelAll();SevereWeather.check(app,f);assertEquals(0,Shadows.shadowOf(nm).size());
        SnowJob.configure(app,false);GlowAlerts.enable(app,false);
        assertNotNull(app.getSystemService(JobScheduler.class).getPendingJob(1810));
        SevereWeather.enable(app,false);
        assertNull(app.getSystemService(JobScheduler.class).getPendingJob(1810));
    }
    @Test @Config(sdk={26,34,36}) public void countdownAndCities() throws Exception {
        MainActivity app=Robolectric.buildActivity(MainActivity.class).setup().get();
        SharedPreferences prefs=DesktopData.tools(app);
        app.toolScreen("天气","户外");
        WeatherSession.show(app,app.page());
        WeatherSession.start(app,30);
        NotificationManager nm=app.getSystemService(NotificationManager.class);
        assertEquals(1,Shadows.shadowOf(nm).size());
        assertTrue(prefs.contains("trip-until"));
        Notification n=Shadows.shadowOf(nm).getNotification(WeatherSession.ID);
        assertTrue(n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER));
        assertTrue(n.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN));
        if(android.os.Build.VERSION.SDK_INT>=36) {
            assertEquals(nm.canPostPromotedNotifications(),n.extras.getBoolean("android.requestPromotedOngoing"));
            Notification promoted=WeatherSession.notification(Notification.Builder.recoverBuilder(app,n),true);
            assertTrue(promoted.extras.getBoolean("android.requestPromotedOngoing"));
            assertTrue(promoted.hasPromotableCharacteristics());
            assertTrue(promoted.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN));
        }
        app.findViewById(R.id.trip_end).performClick();
        assertFalse(prefs.contains("trip-until"));assertEquals(0,Shadows.shadowOf(nm).size());
        app.tools().weatherLocation();
        LinearLayout panel=(LinearLayout)app.page().getChildAt(4);
        panel.getChildAt(1).performClick();
        JSONArray rows=DesktopData.array(prefs.getString(WeatherCities.KEY,"[]"));
        assertEquals(0,WeatherCities.index(rows,32.0603,118.7969));
        assertEquals(-1,WeatherCities.index(rows,30,110));
        if(android.os.Build.VERSION.SDK_INT==34) capture(app,"cities");
        ((LinearLayout)panel.getChildAt(1)).getChildAt(1).performClick();
        assertEquals("[]",prefs.getString(WeatherCities.KEY,""));
    }
    void capture(MainActivity app,String name) throws Exception {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(410));
        View root=((ViewGroup)app.findViewById(android.R.id.content)).getChildAt(0);
        WeatherTest.measure(root,390,844);WeatherTest.save(root,name);
    }
    @Test public void stormPreview() throws Exception {
        MainActivity app=Robolectric.buildActivity(MainActivity.class).setup().get();
        JSONObject raw=mixed();
        raw.getJSONObject("current").put("weather_code",95);
        WeatherForecast f=new WeatherForecast(raw);
        app.toolScreen("天气","测试样例 · 跨年天气");
        LinearLayout area=app.column();app.page().addView(area);
        new WeatherPanel(app,"示例城市",()->{},()->{}).render(area,f,false,"");
        capture(app,"storm");
        WeatherCards cards=new WeatherCards(app,area,f);
        area.removeAllViews();
        cards.rain();cards.snow();cards.air();
        WeatherSession.show(app,area);WeatherSession.start(app,60);
        capture(app,"rain");
        WeatherSession.stop(app);
    }
}
