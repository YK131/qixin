package cn.qixin.sync;

import org.json.*;
import java.time.*;
import java.util.*;
import static java.lang.Math.*;
import static cn.qixin.sync.WeatherForecast.*;

/** All event times use the forecast location's clock. Amounts belong to intervals ending at each timestamp. */
final class WeatherInsights {
    static double value(JSONObject data,String key,int i) {
        JSONArray a=data==null ? null : data.optJSONArray(key);
        return a==null || a.isNull(i) ? Double.NaN : a.optDouble(i);
    }

    static String time(LocalDateTime t) {return t.format(Course.CLOCK);}
    static String decimal(double v,String suffix) {
        return Double.isFinite(v) ? String.format(Locale.CHINA,"%.1f",v)+suffix : "—";
    }

    static final class Rain {
        final int step;
        final double[] amount;
        final LocalDateTime base;
        int first=-1,end=-1;
        Rain(WeatherForecast f,LocalDateTime now) {
            double[] fine=read(f.forecast.optJSONObject("minutely_15"),now,15);
            step=fine==null?60:15;
            amount=fine!=null?fine:read(f.forecast.optJSONObject("hourly"),now,60);
            base=now.withMinute(now.getMinute()/step*step).withSecond(0).withNano(0);
            if(amount==null) return;
            for(int i=0;i<amount.length;i++) {
                if(amount[i]>=.01) {if(first<0) first=i;}
                else if(first>=0) {end=i;break;}
            }
        }
        static double[] read(JSONObject data,LocalDateTime now,int step) {
            JSONArray times=data==null?null:data.optJSONArray("time");
            if(times==null) return null;
            LocalDateTime start=now.withMinute(now.getMinute()/step*step).withSecond(0).withNano(0);
            double[] slots=new double[step==15?8:3];
            int index=0;
            while(index<times.length() && !start.plusMinutes(step).toString().equals(times.optString(index))) index++;
            for(int j=0;j<slots.length;j++,index++) {
                if(!start.plusMinutes((j+1)*step).toString().equals(times.optString(index))) return null;
                double rain=value(data,"rain",index),snow=value(data,"snowfall",index),total=value(data,"precipitation",index);
                if(snow==0 && total>=0 && !(rain>total)) rain=total;
                if(!(snow>=0) && total>0 && rain==0) return null;
                if(!(rain>=0)) return null;
                slots[j]=rain;
            }
            return slots;
        }
        String headline(LocalDateTime now) {return headline(now,false);}
        String headline(LocalDateTime now,boolean old) {
            if(amount==null) return "暂无分时降雨资料";
            if(first<0) return time(base.plusMinutes(step*amount.length))+" 前暂无明显降雨";
            LocalDateTime start=base.plusMinutes(first*step);
            long delay=Duration.between(now,start).toMinutes();
            String when=first==0 && !old ? "当前时段有雨" : !old && step==15 && delay>0 ? "约 "+delay+" 分钟后有雨" : time(start)+" 起可能有雨";
            return when+(end<0?" · 停雨时间待定":" · 约 "+time(base.plusMinutes(end*step))+" 停雨");
        }
    }

    static final class Snow {
        double depth=Double.NaN,amount;
        int hours;
        boolean complete=true,known=true,hasData;
        LocalDateTime start,end;
        Snow(WeatherForecast f) {
            JSONObject data=f.forecast.optJSONObject("hourly");
            JSONArray times=data.optJSONArray("time");
            LocalDateTime floor=f.now.time.withMinute(0).withSecond(0).withNano(0);
            for(int i=0;i<times.length();i++) {
                LocalDateTime t=LocalDateTime.parse(times.optString(i));
                if(t.equals(floor)) depth=value(data,"snow_depth",i)*100;
                if(!t.isAfter(f.now.time)) continue;
                double cm=value(data,"snowfall",i),code=value(data,"weather_code",i);
                boolean available=cm>=0 || code>=0;
                hasData|=available;
                if(hours>0 && (!t.equals(end.plusHours(1)) || !available)) {complete=false;break;}
                if(!(cm>0 || snowy((int)code))) {
                    if(hours>0) break;
                    continue;
                }
                if(hours==0) start=t.minusHours(1);
                end=t;
                hours++;
                if(cm>=0) amount+=cm; else known=false;
                if(i==times.length()-1) complete=false;
            }
        }
        String summary(WeatherForecast f) {
            if(hours==0) return !f.snowNotice().isEmpty()?f.snowNotice()+" · 暂无连续时段":
                    hasData?"预报时段内暂无明显降雪":"暂无逐时降雪资料";
            String until=start.toLocalDate().equals(end.toLocalDate())?"":date(end.toLocalDate())+" ";
            return date(start.toLocalDate())+" "+time(start)+" – "+until+time(end)+(complete?"":" 起仍可能持续");
        }
    }

    static final class Air {
        final double aqi,pm,uv;
        Air(WeatherForecast f) {
            GlowAir.Sample sample=new GlowAir.Sample(f.forecast.optJSONObject("cams"),f.now.time);
            aqi=sample.get("us_aqi");pm=sample.get("pm2_5");uv=sample.get("uv_index");
        }
        String quality() {
            if(!Double.isFinite(aqi)) return "暂无数据";
            long n=round(aqi);
            return n<=50?"优":n<=100?"中等":n<=150?"敏感人群不健康":n<=200?"不健康":n<=300?"很不健康":"危险";
        }
        String sunRisk() {return !Double.isFinite(uv)?"—":uv<3?"低":uv<6?"中等":uv<8?"高":uv<11?"很高":"极高";}
    }

    static final class Sun {
        final LocalDateTime rise,set;
        final double phase;
        final String morning,evening;
        final ZoneId zone;
        final LocalDate day;
        Sun(WeatherForecast f) {
            Day d=f.days.get(0);
            day=d.date;
            ZoneId z;
            try {z=ZoneId.of(f.zone);} catch(DateTimeException unknown) {z=ZoneOffset.UTC;}
            zone=z;
            rise=parse(d.sunrise);set=parse(d.sunset);
            double lat=f.forecast.optDouble("latitude");
            morning=gold(rise,lat,true);
            evening=gold(set,lat,false);
            double cycles=(f.now.time.atZone(zone).toEpochSecond()-947182440L)/(86400*29.530588853);
            phase=cycles-floor(cycles);
        }
        LocalDateTime parse(String time) {
            try {return day.atTime(LocalTime.parse(time));} catch(DateTimeException missing) {return null;}
        }
        String phaseName() {return new String[]{"新月","娥眉月","上弦月","盈凸月","满月","亏凸月","下弦月","残月"}[(int)round(phase*8)%8];}
        String gold(LocalDateTime at,double lat,boolean dawn) {
            if(at==null || !Double.isFinite(lat)) return "—";
            GlowForecast.Geometry g=new GlowForecast.Geometry(day,lat,dawn);
            double before=acos((sin(toRadians(dawn?-4:6))-g.base)/g.amp);
            double after=acos((sin(toRadians(dawn?6:-4))-g.base)/g.amp);
            if(!Double.isFinite(before+after+g.angle)) return "—";
            int sign=dawn?-1:1;
            return time(at.plusMinutes(round(toDegrees(sign*before-g.angle)*4)))+" – "+
                    time(at.plusMinutes(round(toDegrees(sign*after-g.angle)*4)));
        }
    }
}
