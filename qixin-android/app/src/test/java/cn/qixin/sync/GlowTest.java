package cn.qixin.sync;

import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static cn.qixin.sync.GlowForecast.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34, qualifiers="zh-rCN-w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GlowTest {
    private final LocalDateTime sunset=LocalDateTime.of(2026,12,17,17,2);
    private final Sky clear=new Sky(0,0,0,20000,0);
    private final Sky good=new Sky(0,.5,.52,20000,0);

    private Event event(Sky local,Sky path) {
        Sky[][] rays=new Sky[3][15];
        for(Sky[] ray:rays) java.util.Arrays.fill(ray,path);
        return new Event(false,sunset,new Geometry(sunset.toLocalDate(),32,false),local,new Sky[]{local,local,local},rays,new GlowAir(new JSONObject(),sunset));
    }

    @Test public void geometryAndWindow() {
        Event set=event(good,clear);
        assertEquals(243,set.bearing,2);
        assertTrue(set.start.isBefore(sunset));
        assertTrue(set.end.isAfter(sunset));
        assertEquals(360-set.bearing,new Geometry(sunset.toLocalDate(),32,true).azimuth,.01);
        assertEquals(90,new Geometry(LocalDate.of(2026,3,21),0,true).azimuth,1);
        assertFalse(Double.isFinite(new Geometry(sunset.toLocalDate(),80,true).azimuth));
    }

    @Test public void clearLightNeedsCloudsAndVisibility() {
        int best=event(good,clear).score;
        assertTrue(best>=85 && best<=100);
        assertEquals(0,event(clear,clear).score);
        assertEquals(0,event(new Sky(1,.6,.6,15000,0),clear).score);
        assertTrue(event(new Sky(0,.6,.6,500,0),clear).score<20);
        assertTrue(event(new Sky(0,.6,.6,20000,3),clear).score<10);
        assertTrue(event(good,new Sky(1,1,1,0,1)).score<30);
        assertTrue(event(new Sky(0,1,1,18000,0),clear).score<best);
    }

    @Test public void missingDataDoesNotInventScores() {
        Event missing=event(null,clear);
        assertEquals(-1,missing.score);
        assertFalse(event(good,null).fullPath);
        assertTrue(event(good,null).score<event(good,clear).score);
    }

    @Test public void interpolatesAndChecksMissingHours() throws Exception {
        JSONObject a=new JSONObject("{time:['2026-12-17T17:00','2026-12-17T18:00'],cloud_cover_low:[20,60],"
                +"cloud_cover_mid:[40,80],cloud_cover_high:[0,100],precipitation:[10,0]}");
        Sky s=Sky.at(a,sunset.withMinute(15));
        assertEquals(.30,s.low,.001);
        assertEquals(.50,s.mid,.001);
        assertEquals(.25,s.high,.001);
        assertEquals(0,s.rain,0);
        a.getJSONArray("cloud_cover_high").put(1,JSONObject.NULL);
        assertNull(Sky.at(a,sunset));
        assertNotNull(Sky.at(a,sunset.withMinute(0)));
        assertNull(Sky.at(a,sunset.minusHours(1)));
    }

    private JSONObject sample() throws Exception {
        JSONObject raw=new WeatherTest().sample().put("latitude",32.06).put("longitude",118.79);
        JSONObject daily=raw.getJSONObject("daily"),hourly=raw.getJSONObject("hourly");
        for (int i=0; i<3; i++) {
            String date=daily.getJSONArray("time").getString(i);
            daily.accumulate("sunrise",date+"T06:58").accumulate("sunset",date+"T17:04");
        }
        for(int i=0;i<hourly.getJSONArray("time").length();i++) {
            hourly.accumulate("cloud_cover_low",2).accumulate("cloud_cover_mid",45)
                    .accumulate("cloud_cover_high",68).accumulate("visibility",16800).accumulate("precipitation",0);
        }
        return raw;
    }

    @Test public void datesAndFallback() throws Exception {
        JSONObject raw=sample();
        GlowForecast forecast=new WeatherForecast(raw).sky();
        assertEquals(6,forecast.events.size());
        assertEquals(LocalDate.of(2027,1,1),forecast.next(forecast.issued).at.toLocalDate());
        assertTrue(forecast.next(forecast.issued).dawn);
        assertNull(forecast.next(forecast.issued.plusDays(3)));
        assertTrue(pathUrl(raw).contains("Asia%2FShanghai"));
        raw.getJSONObject("daily").remove("sunrise");
        assertEquals(3,new WeatherForecast(raw).sky().events.size());
        raw.getJSONObject("hourly").remove("cloud_cover_mid");
        assertNull(new WeatherForecast(raw).sky().next(forecast.issued));
    }

    private View screen(MainActivity app, int w,int h) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(410));
        View root=((ViewGroup)app.findViewById(android.R.id.content)).getChildAt(0);
        WeatherTest.measure(root,w,h);
        return root;
    }

    @Test public void trendAndAltitude() {
        Event e=event(good,clear);
        assertEquals(25,e.curve.length);
        assertEquals(15,e.samples);
        int max=0;
        for(int v:e.curve) {assertTrue(v>=0 && v<=100);max=Math.max(max,v);}
        assertEquals(e.score,max);
        assertEquals(0,e.curve[24]);
        assertTrue(e.curve[12]>e.curve[0]);
    }

    @Test public void satelliteWindow() throws Exception {
        JSONObject raw=sample();
        raw.put("satellite",new JSONObject().put("utc","2026-12-31T08:45").put("bright",0));
        assertTrue(Satellite.correction(raw,LocalDateTime.of(2026,12,31,17,4))<0);
        assertEquals(0,Satellite.correction(raw,LocalDateTime.of(2027,1,1,17,4)),0);
        assertTrue(new Satellite(32.06,118.8,"20261217063000").url.endsWith("/5/26/12.jpg"));
    }

    @Test public void comparesOnlyPriorForecastsAtSameSite() throws Exception {
        MainActivity app=Robolectric.buildActivity(MainActivity.class).setup().get();
        android.content.SharedPreferences prefs=DesktopData.tools(app);
        JSONObject raw=sample();
        GlowForecast before=new WeatherForecast(raw).sky();
        LocalDateTime at=LocalDateTime.of(2027,1,1,6,58);
        GlowLog.update(prefs,before,at.minusMinutes(75));
        raw.put("satellite",new JSONObject().put("utc","2026-12-31T22:55").put("bright",0));
        GlowForecast observed=new WeatherForecast(raw).sky();
        GlowLog.update(prefs,observed,at.plusMinutes(2));
        GlowLog.update(prefs,observed,at.plusMinutes(4));
        String site=GlowLog.location(prefs);
        org.json.JSONArray rows=DesktopData.array(prefs.getString(GlowLog.KEY,"[]"));
        GlowLog.Stats stats=new GlowLog.Stats(rows,site);
        assertEquals(1,stats.count);
        assertTrue(stats.absolute>.6);
        assertEquals(0,stats.bias(),0);
        for(int i=0;i<4;i++) rows.put(new JSONObject().put("site",site).put("residual",-.9));
        assertEquals(-.15,new GlowLog.Stats(rows,site).bias(),.0001);
        assertEquals(0,new GlowLog.Stats(rows,"other").count);
    }

    @Test public void advectsFromUpwindOnly() {
        GlowAir air=new GlowAir(new JSONObject(),sunset);
        Sky[] points=new Sky[15];
        java.util.Arrays.fill(points,good);
        air.speed[4]=60;air.from[4]=240;
        assertEquals(.52,air.incoming(points,240,2),.001);
        assertTrue(Double.isNaN(air.incoming(points,60,2)));
    }

    @Test public void region() throws Exception {
        java.util.List<GlowMap.Site> points=GlowMap.sites(GlowMap.CITIES);
        String path=System.getProperty("map.fixture");
        assertEquals(48,points.size());
        assertTrue(GlowMap.url(points,"Asia/Shanghai").endsWith("models=ecmwf_ifs"));
        if(path==null) return;
        org.json.JSONArray raw=new org.json.JSONArray(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)),java.nio.charset.StandardCharsets.UTF_8));
        GlowMap.estimate(points,raw,event(good,clear));
        for(GlowMap.Site s:points) assertNotNull(s.name,s.event);
        MainActivity app=Robolectric.buildActivity(MainActivity.class).setup().get();
        app.toolScreen("火烧云预报","全国城市热力图 · EC");
        LinearLayout area=app.card(app.page());
        area.addView(new GlowMap(app,points,area),0,new LinearLayout.LayoutParams(-1,240));
        WeatherTest.save(screen(app,390,844),"map");
    }

    @Test public void optIn() {
        MainActivity app=Robolectric.buildActivity(MainActivity.class).setup().get();
        GlowAlerts.enable(app,true);
        assertTrue(DesktopData.tools(app).getBoolean(GlowAlerts.ENABLED,false));
        SnowJob.configure(app,false);
        assertNotNull(app.getSystemService(android.app.job.JobScheduler.class).getPendingJob(1810));
        GlowAlerts.enable(app,false);
        assertNull(app.getSystemService(android.app.job.JobScheduler.class).getPendingJob(1810));
    }

    @Test public void pathDirectionsAndCacheRoundTrip() throws Exception {
        JSONObject raw=sample();
        String url=pathUrl(raw);
        String[] lons=android.net.Uri.parse(url).getQueryParameter("longitude").split(",");
        assertEquals(30,lons.length);
        assertTrue(Double.parseDouble(lons[1])>Double.parseDouble(lons[0]));
        assertTrue(Double.parseDouble(lons[0])>118.79 && Double.parseDouble(lons[15])<118.79);
        assertTrue(Double.parseDouble(lons[16])<Double.parseDouble(lons[15]));
        MainActivity app=Robolectric.buildActivity(MainActivity.class).setup().get();
        WeatherForecast.store(app,raw);
        GlowForecast cached=WeatherForecast.cached(DesktopData.tools(app)).sky();
        assertEquals(new WeatherForecast(raw).sky().events.get(1).score,cached.events.get(1).score);
    }

    @Test public void sceneAndChoices() throws Exception {
        JSONObject raw=System.getProperty("weather.fixture")==null ? sample() : new WeatherTest().fixture();
        WeatherForecast weather=new WeatherForecast(raw);
        GlowForecast glow=weather.sky();
        assertEquals(raw.has(RAYS)?14:6,glow.events.size());
        for(Event e:glow.events) {
            if (raw.has(RAYS)) assertTrue(e.fullPath);
            System.out.println(e.name()+" "+e.at+" "+e.window()+" "+e.direction()+" "+e.score+" "+e.reason);
        }
        MainActivity app=Robolectric.buildActivity(MainActivity.class).setup().get();
        GlowPanel panel=new GlowPanel(app,"南京",weather,()->{});
        panel.open(glow.events.get(1));
        View root=screen(app,390,844);
        WeatherTest.save(root,"sunset");
        LinearLayout content=(LinearLayout)app.page().getChildAt(2);
        LinearLayout choices=(LinearLayout)content.getChildAt(2);
        ((LinearLayout)choices.getChildAt(2)).getChildAt(0).performClick();
        WeatherTest.measure(root,390,844);
        assertTrue(new DesktopUiTest().text(content).contains("朝霞观赏条件"));
        WeatherTest.save(root,"sunrise");
        ((ScrollView)app.page().getParent()).scrollTo(0,999);
        WeatherTest.save(root,"layers");
        ((ScrollView)app.page().getParent()).scrollTo(0,1650);
        WeatherTest.save(root,"guide");
        ((ScrollView)app.page().getParent()).scrollTo(0,0);
        if(glow.events.size()==14) {
            panel.open(glow.events.get(11));
            WeatherTest.save(screen(app,390,844),"best");
            WeatherForecast.store(app,raw);
            View widget=new DesktopUiTest().card(new DesktopData(app),DesktopWidget.Kind.GLOW,100,330,148);
            WeatherTest.save(widget,"widget-glow");
        }
        app.look.mode=2;
        app.look.palette(app);
        panel.open(glow.events.get(3));
        WeatherTest.save(screen(app,320,700),"night");
    }
}
