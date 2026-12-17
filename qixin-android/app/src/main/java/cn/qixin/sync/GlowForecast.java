package cn.qixin.sync;

import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static java.lang.Math.*;

/** Experimental viewing index. Cloud fractions are not calibrated probabilities. */
final class GlowForecast {
    private static final double R = 6371; // km
    static final double[] DISTANCES = {30,60,120,200,300};
    private static final String[] COMPASS = {"北","东北","东","东南","南","西南","西","西北"};
    static final String RAYS = "qixin_solar_path";
    final List<Event> events = new ArrayList<>();
    final LocalDateTime issued;
    final String zone;
    final JSONObject observation;
    final double lat,lon;

    GlowForecast(JSONObject raw, WeatherForecast weather) {
        issued = weather.now.time;
        zone = weather.zone;
        observation=raw.optJSONObject("satellite");
        double latitude = raw.optDouble("latitude");
        lat=latitude; lon=raw.optDouble("longitude");
        JSONObject hourly = raw.optJSONObject("hourly");
        JSONArray rays = raw.optJSONArray(RAYS);
        for (WeatherForecast.Day day : weather.days) {
            for (boolean dawn : new boolean[]{true,false}) {
                try {
                    LocalDateTime at = day.date.atTime(LocalTime.parse(dawn ? day.sunrise : day.sunset));
                    Geometry sun = new Geometry(day.date,latitude,dawn);
                    if (!Double.isFinite(sun.azimuth)) continue;
                    Sky sky = Sky.at(hourly,at);
                    Sky[][] path=new Sky[3][15];
                    Sky[] local=new Sky[3];
                    for (int t=0;t<3;t++) {
                        LocalDateTime when=at.plusHours(t-1);
                        local[t]=Sky.at(hourly,when);
                        if(rays!=null && rays.length()==30)
                            for(int k=0;k<15;k++) path[t][k]=ray(rays,(dawn?0:15)+k,when);
                    }
                    events.add(new Event(dawn,at,sun,sky,local,path,new GlowAir(raw,at)));
                } catch (DateTimeException absent) { /* Polar day/night or missing sunrise. */ }
            }
        }
    }

    LocalDateTime localNow() {
        try { return LocalDateTime.now(ZoneId.of(zone)); }
        catch (DateTimeException unknown) { return issued; }
    }

    Event next(LocalDateTime now) {
        for (Event e : events) if (!e.end.isBefore(now) && e.score >= 0) return e;
        return null;
    }

    private static Sky ray(JSONArray rays, int index, LocalDateTime time) {
        JSONObject point = rays == null ? null : rays.optJSONObject(index);
        return point == null ? null : Sky.at(point.optJSONObject("hourly"),time);
    }

    // Approximate the seven days' rays with the middle day's horizon bearings.
    static String pathUrl(JSONObject raw) {
        double lat = raw.optDouble("latitude"), lon = raw.optDouble("longitude");
        JSONObject current = raw.optJSONObject("current");
        String zone = raw.optString("timezone","");
        if (!Double.isFinite(lat) || !Double.isFinite(lon) || current == null || zone.isEmpty()) return null;
        LocalDate middle = LocalDateTime.parse(current.optString("time")).toLocalDate().plusDays(3);
        double phi = toRadians(lat);
        StringBuilder lats = new StringBuilder(), lons = new StringBuilder();
        for (boolean dawn : new boolean[]{true,false}) {
            for (int offset : new int[]{-12,0,12}) {
                double az = toRadians(new Geometry(middle,lat,dawn).azimuth+offset);
                if (!Double.isFinite(az)) return null;
                for (double km : DISTANCES) {
                    double arc = km/R;
                    double p = asin(sin(phi)*cos(arc) + cos(phi)*sin(arc)*cos(az));
                    double l = lon + toDegrees(atan2(sin(az)*sin(arc)*cos(phi),cos(arc)-sin(phi)*sin(p)));
                    if (lats.length()>0) { lats.append(','); lons.append(','); }
                    lats.append(String.format(Locale.ROOT,"%.4f",toDegrees(p)));
                    lons.append(String.format(Locale.ROOT,"%.4f",(l+540)%360-180));
                }
            }
        }
        return "https://api.open-meteo.com/v1/forecast?latitude="+lats+"&longitude="+lons
                +"&hourly=cloud_cover_low,cloud_cover_mid,cloud_cover_high&timezone="+Uri.encode(zone)
                +"&forecast_days=7&models="+WeatherForecast.IFS;
    }

    static final class Geometry {
        final double azimuth,base,amp,angle;
        final int darkMinutes, lightMinutes;
        Geometry(LocalDate day, double latitude, boolean dawn) {
            // NOAA fractional-year approximation for solar declination at local noon.
            double g = 2*PI*(day.getDayOfYear()-1)/day.lengthOfYear();
            double delta = .006918-.399912*cos(g)+.070257*sin(g)-.006758*cos(2*g)
                    +.000907*sin(2*g)-.002697*cos(3*g)+.00148*sin(3*g);
            double phi = toRadians(latitude), altitude = toRadians(-.833);
            double cosine = (sin(delta)-sin(phi)*sin(altitude))/(cos(phi)*cos(altitude));
            base=sin(phi)*sin(delta);
            amp=cos(phi)*cos(delta);
            angle=acos((sin(altitude)-base)/amp)*(dawn ? -1 : 1);
            double horizon=acos(cosine);
            azimuth = dawn ? toDegrees(horizon) : 360-toDegrees(horizon);
            // d(altitude)/dt near the horizon. Bound windows when the sun grazes it.
            double rate = max(.065,.25*cos(phi)*sin(horizon));
            darkMinutes = (int)round((3.3-.833)/rate);
            lightMinutes = (int)round((1.5+.833)/rate);
        }
    }

    static final class Sky {
        final double low,mid,high,visibility,rain;
        Sky(double low,double mid,double high,double visibility,double rain) {
            this.low=low; this.mid=mid; this.high=high; this.visibility=visibility; this.rain=rain;
        }
        static Sky at(JSONObject data, LocalDateTime at) {
            JSONArray times = data == null ? null : data.optJSONArray("time");
            if (times==null) return null;
            LocalDateTime start = at.withMinute(0).withSecond(0).withNano(0);
            String key=start.toString();
            int i=0;
            while (i<times.length() && !key.equals(times.optString(i))) i++;
            if (i==times.length()) return null;
            double fraction = at.getMinute()/60d;
            if (fraction>0 && !start.plusHours(1).toString().equals(times.optString(i+1))) return null;
            double low = mix(data,"cloud_cover_low",i,fraction);
            double mid = mix(data,"cloud_cover_mid",i,fraction);
            double high = mix(data,"cloud_cover_high",i,fraction);
            if (!(low>=0 && mid>=0 && high>=0 && low<=100 && mid<=100 && high<=100)) return null;
            double visibility = mix(data,"visibility",i,fraction);
            // Precipitation is accumulated over the preceding hour, not an instantaneous value.
            JSONArray rain = data.optJSONArray("precipitation");
            return new Sky(low/100,mid/100,high/100,visibility,
                    rain==null ? Double.NaN : rain.optDouble(fraction==0 ? i : i+1));
        }
        static double mix(JSONObject data,String name,int i,double t) {
            JSONArray a = data.optJSONArray(name);
            if (a==null) return Double.NaN;
            return t==0 ? a.optDouble(i) : (1-t)*a.optDouble(i)+t*a.optDouble(i+1);
        }

        double blocking(double altitude) {
            if (altitude<=0) return 1;
            // Smooth transitions between the approximate low, middle and high decks.
            double lm = clamp((altitude-1)/2), mh = clamp((altitude-5)/2);
            return (1-lm)*low*.95 + (lm-mh)*mid*.83 + mh*high*.55;
        }
    }

    static double clamp(double v) { return max(0,min(1,v)); }

    // Broken cover can pick up colour while a continuous deck loses contrast.
    private static double texture(double cover) {
        return clamp(cover/.50)*(1-.70*clamp((cover-.72)/.28));
    }

    static Sky lerp(Sky a,Sky b,double t) {
        if(a==null) return b;
        if(b==null || t==0) return a;
        if(t==1) return b;
        double u=1-t;
        return new Sky(a.low*u+b.low*t,a.mid*u+b.mid*t,a.high*u+b.high*t,
                a.visibility*u+b.visibility*t,a.rain*u+b.rain*t);
    }

    // Refracted ray with standard effective Earth radius, integrated at five ranges.
    static double light(double height,double elevation,Sky[] path,int offset) {
        double radius=R*7/6, slope=tan(toRadians(elevation));
        if(slope<0 && height<radius*slope*slope/2) return 0;
        double attenuation=0;
        int n=0;
        for(int k=0;k<5;k++) {
            Sky s=path[offset+k];
            if(s==null) continue;
            double x=DISTANCES[k], z=height+x*slope+x*x/(2*radius);
            if(z<13) attenuation+=s.blocking(z);
            n++;
        }
        return exp(-.60*attenuation)*(.73+.27*n/5);
    }

    static final class Event {
        final boolean dawn,fullPath;
        final LocalDateTime at,start,end,peak;
        final double bearing,transmission,colour,coverage,trend;
        final int score,samples;
        final Sky sky;
        final GlowAir air;
        final String reason;
        final int[] curve=new int[25];
        final double[] directions=new double[3];
        final int bestRay;
        Event(boolean dawn,LocalDateTime at,Geometry geometry,Sky sky,Sky[] local,Sky[][] path,GlowAir air) {
            this.dawn=dawn; this.at=at; this.sky=sky; this.air=air;
            bearing=geometry.azimuth;
            int n=0;
            for(Sky p:path[1]) if(p!=null) n++;
            samples=n;
            fullPath=n==15;
            if(sky==null) {
                score=-1; transmission=coverage=colour=trend=Double.NaN; bestRay=1;
                reason="缺少分层云量，暂不评分"; start=end=peak=at;
                java.util.Arrays.fill(curve,-1); return;
            }
            coverage=1-(1-sky.mid)*(1-sky.high);
            colour=air.colour(sky.visibility);
            double change=0; int winds=0;
            for(int layer=0;layer<3;layer++) {
                double incoming=air.incoming(path[0],bearing,layer);
                if(!Double.isFinite(incoming)) continue;
                winds++;
                change+=layer==0 ? sky.low-incoming : texture(incoming)-texture(layer==1 ? sky.mid : sky.high);
            }
            trend=winds==0 ? Double.NaN : clamp(.5+change/winds);
            double flow=Double.isFinite(trend) ? trend : .50;
            int top=12;
            double maxValue=-1, pass=0;
            double[] rays=new double[3];
            Sky[] strip=new Sky[15];
            for(int i=0;i<25;i++) {
                int minutes=(i-12)*5;
                double alt=toDegrees(asin(geometry.base+geometry.amp*cos(geometry.angle+toRadians(.25*minutes))));
                double t=abs(minutes)/60d;
                int side=minutes<0 ? 0 : 2;
                Sky s=lerp(sky,local[side],t);
                for(int j=0;j<15;j++) strip[j]=lerp(path[1][j],path[side][j],t);
                double mid=texture(s.mid),high=texture(s.high)*(1-.55*s.mid);
                double canvas=1-(1-mid*.94)*(1-high);
                double sum=0, spread=0, mean=0;
                for(int k=0;k<3;k++) {
                    double m=light(air.midBase,alt,strip,k*5), h=light(air.highBase,alt,strip,k*5);
                    rays[k]=(mid+high)>0 ? (mid*m+high*h)/(mid+high) : 0;
                    sum+=rays[k]*(k==1?.5:.25);
                    Sky nearby=strip[k*5];
                    if(nearby!=null) {
                        spread+=abs(nearby.high-s.high)+abs(nearby.mid-s.mid);
                        mean+=nearby.low;
                    }
                }
                double pattern=fullPath ? clamp(.62+spread*.17-mean*.14) : .5;
                double sight=Double.isFinite(s.visibility) ? clamp((s.visibility-500)/13000) : .68;
                double view=(1-s.low)*(.25+.75*sight);
                double rain=Double.isFinite(s.rain) ? max(0,s.rain) : .15;
                double total=25*canvas+25*sum+15*colour+15*view+10*pattern+10*flow;
                if(air.depth>4) total-=6;
                // The additive terms cannot compensate for a missing screen or a fully blocked path.
                double limit=min(100,min(125*canvas,135*sum));
                limit=min(limit,min(120*(1-s.low),12+100*sight));
                double twilight=exp(-pow((alt+1.25)/(alt< -1.25?2.35:3.3),2));
                double value=max(0,min(limit,total+air.satellite))*twilight*exp(-.85*rain);
                curve[i]=(int)round(value);
                if(value>maxValue || value==maxValue && i==12) {
                    top=i; maxValue=value; pass=sum;
                    System.arraycopy(rays,0,directions,0,3);
                }
            }
            transmission=pass;
            int best=1;
            for(int i=0;i<3;i++) if(directions[i]>directions[best]+.03) best=i;
            bestRay=best;
            score=curve[top];
            peak=at.plusMinutes((top-12)*5L);
            int l=top,r=top;
            while(l>0 && curve[l-1]>=max(10,score*.58)) l--;
            while(r<24 && curve[r+1]>=max(10,score*.58)) r++;
            start=score<10 ? at.minusMinutes(dawn?geometry.darkMinutes:geometry.lightMinutes) : at.plusMinutes((l-12)*5L);
            end=score<10 ? at.plusMinutes(dawn?geometry.lightMinutes:geometry.darkMinutes) : at.plusMinutes((r-12)*5L);
            if (sky.rain>=.5) reason="降水可能遮住天边的霞光";
            else if (sky.low>.55) reason="低云较厚，视线容易被遮挡";
            else if (sky.visibility<5000) reason="能见度偏低，远处色彩可能较淡";
            else if (sky.mid+sky.high<.16) reason="中高云较少，天边可能只有渐变色";
            else if (transmission<.50) reason="太阳方向云层偏厚，斜射光易受阻";
            else if (air.aod>.8) reason="气溶胶较多，远处色彩可能较淡";
            else if (sky.mid>.9 || sky.high>.9) reason="云层较连片，霞光层次可能偏弱";
            else if (score>=65) reason="中高云错落，低空较通透，适合观赏";
            else if (sky.low>.25) reason="局部低云可能遮挡，留意云隙";
            else reason="可着色的云层有限，留意局部霞光";
        }
        String name() { return dawn ? "朝霞" : "晚霞"; }
        String rating() { return score<0 ? "暂无数据" : score>=75 ? "很值得看" : score>=55 ? "值得期待" : score>=30 ? "可以留意" : "条件偏弱"; }
        double target() {return (bearing+360+(bestRay-1)*12)%360;}
        String direction() {return COMPASS[(int)round(target()/45)%8]+"方 "+round(target())%360+"°";}
        String window() {return start.equals(end) ? "约 "+peak.format(Course.CLOCK) : start.format(Course.CLOCK)+" – "+end.format(Course.CLOCK);}
    }
}
