package cn.qixin.sync;

import android.net.Uri;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.*;

final class GlowData {
    private static final String WIND="wind_speed_925hPa,wind_direction_925hPa,wind_speed_850hPa,wind_direction_850hPa,wind_speed_700hPa,wind_direction_700hPa,wind_speed_500hPa,wind_direction_500hPa,wind_speed_300hPa,wind_direction_300hPa,wind_speed_250hPa,wind_direction_250hPa,relative_humidity_700hPa,relative_humidity_500hPa,relative_humidity_300hPa,geopotential_height_700hPa,geopotential_height_500hPa,geopotential_height_300hPa,temperature_700hPa,temperature_500hPa,temperature_300hPa,cloud_cover_700hPa,cloud_cover_500hPa,cloud_cover_300hPa";
    private static final ExecutorService pool=Executors.newFixedThreadPool(4);
    private static volatile JSONObject previous;
    private static volatile long fetched;
    private static volatile String location;

    static JSONObject fetch(String endpoint) throws Exception {
        JSONObject result=WeatherForecast.fetch(endpoint,ToolPages::getJson);
        String point=endpoint.substring(0,endpoint.indexOf("&current="));
        if(result.optString("timezone").isEmpty()) return result;
        Uri site=Uri.parse(point);
        result.put("latitude",Double.parseDouble(site.getQueryParameter("latitude")));
        result.put("longitude",Double.parseDouble(site.getQueryParameter("longitude")));
        String zone="&timezone="+Uri.encode(result.getString("timezone"));
        String path=GlowForecast.pathUrl(result);
        String air=point.replace("api.open-meteo.com/v1/forecast","air-quality-api.open-meteo.com/v1/air-quality")
                +"&hourly=aerosol_optical_depth,pm2_5,dust,us_aqi,uv_index&domains=cams_global"+zone+"&forecast_days=5";
        String wind=point+"&hourly="+WIND+zone+"&forecast_days=7&models=ecmwf_ifs025";
        String[] keys={GlowForecast.RAYS,"cams","pressure"};
        String[] urls={path,air,wind};
        JSONObject cached;
        synchronized(GlowData.class) {
            cached=point.equals(location) && android.os.SystemClock.elapsedRealtime()-fetched<1800000 ? previous : null;
        }
        java.util.List<Future<String>> tasks=new java.util.ArrayList<>();
        for(int i=0;i<urls.length;i++) {
            String url=urls[i];
            tasks.add(url==null || cached!=null && cached.has(keys[i]) ? null :
                    pool.submit(()->ToolPages.getText(url,4500,5500)));
        }
        Future<JSONObject> sat=pool.submit(()->Satellite.observeIfClose(result));
        JSONObject extras=new JSONObject();
        for(int i=0;i<keys.length;i++) {
            try {
                if(tasks.get(i)==null) {
                    if(cached!=null) extras.put(keys[i],cached.opt(keys[i]));
                } else {
                    String source=tasks.get(i).get();
                    if(i==0) {
                        JSONArray rays=new JSONArray(source);
                        if(rays.length()==30) extras.put(keys[i],rays);
                    } else extras.put(keys[i],new JSONObject(source).getJSONObject("hourly"));
                }
            } catch(ExecutionException | org.json.JSONException missing) { /* Optional observation. */ }
        }
        try { result.put("satellite",sat.get()); } catch(ExecutionException missing) { /* No satellite correction. */ }
        synchronized(GlowData.class) {
            if(cached==null) fetched=android.os.SystemClock.elapsedRealtime();
            previous=extras; location=point;
        }
        for(String key:keys) result.put(key,extras.opt(key));
        return result;
    }
}
