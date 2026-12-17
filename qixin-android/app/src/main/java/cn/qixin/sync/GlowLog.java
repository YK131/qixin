package cn.qixin.sync;

import android.content.SharedPreferences;
import org.json.*;
import java.time.*;

import static java.lang.Math.*;
import static cn.qixin.sync.GlowForecast.*;

/** Local event snapshots. Only a cloud proxy can be compared with IR, never a colour score. */
final class GlowLog {
    static final String KEY="glow-log";
    static String location(SharedPreferences p) {
        return p.getString("weather-lat","32.0603")+","+p.getString("weather-lon","118.7969");
    }

    static double proxy(Sky s) { return 1-(1-s.high)*(1-.5*s.mid); }

    static final class Stats {
        int count;
        double signed,absolute;
        Stats(JSONArray rows,String site) {
            for(int i=0;i<rows.length();i++) {
                JSONObject row=rows.optJSONObject(i);
                if(row==null || !site.equals(row.optString("site"))) continue;
                double delta=row.optDouble("residual");
                if(!Double.isFinite(delta)) continue;
                count++; signed+=delta; absolute+=abs(delta);
            }
        }
        double bias() { return count<5 ? 0 : max(-.15,min(.15,signed/count)); }
    }

    static void update(SharedPreferences prefs,GlowForecast forecast,LocalDateTime now) {
        JSONArray rows=DesktopData.array(prefs.getString(KEY,"[]"));
        String site=location(prefs);
        for(Event e:forecast.events) {
            if(e.score<0 || e.at.isBefore(now.minusMinutes(15)) || !e.at.isBefore(now.plusDays(1))) continue;
            String key=site+"|"+e.at.toLocalDate()+e.name();
            try {
                JSONObject row=null;
                for(int i=0;i<rows.length();i++) {
                    JSONObject old=rows.optJSONObject(i);
                    if(old!=null && key.equals(old.optString("key"))) {row=old;break;}
                }
                if(now.isBefore(e.at)) {
                    if(row==null) {row=new JSONObject().put("key",key).put("site",site);rows.put(row);}
                    row.put("place",prefs.getString("weather-city","南京")).put("time",e.at.toString())
                            .put("type",e.name()).put("score",e.score).put("issued",forecast.issued.toString())
                            .put("peak",e.peak.toString()).put("sat",e.air.satellite).put("high",e.sky.high).put("low",e.sky.low);
                    // Freeze the last prediction available at least one hour in advance.
                    if(!now.isAfter(e.at.minusHours(1))) row.put("proxy",proxy(e.sky));
                }
                JSONObject obs=forecast.observation;
                if(row==null || !row.has("proxy") || obs==null) continue;
                LocalDateTime local=LocalDateTime.parse(obs.getString("utc")).atOffset(ZoneOffset.UTC)
                        .atZoneSameInstant(ZoneId.of(forecast.zone)).toLocalDateTime();
                long gap=abs(Duration.between(local,e.at).getSeconds());
                double observed=obs.optDouble("bright");
                if(gap<=1200 && gap<row.optLong("gap",Long.MAX_VALUE) && observed>=0 && observed<=1)
                    row.put("gap",gap).put("residual",observed-row.getDouble("proxy"));
            } catch(JSONException | DateTimeException invalid) { /* Skip incomplete samples. */ }
        }
        while(rows.length()>60) rows.remove(0);
        prefs.edit().putString(KEY,rows.toString()).apply();
    }
}
