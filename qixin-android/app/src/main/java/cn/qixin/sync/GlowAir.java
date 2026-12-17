package cn.qixin.sync;

import org.json.JSONArray;
import org.json.JSONObject;
import java.time.LocalDateTime;
import static java.lang.Math.*;
import static cn.qixin.sync.GlowForecast.*;

/** ECMWF vertical profile. Heights refer to the sampling site, not sea level. */
final class GlowAir {
    static final int[] LEVELS={925,850,700,500,300,250};
    final double[] speed=new double[6], from=new double[6];
    final double aod,pm,dust,water,rh,ice,midBase,highBase,depth;
    final String family;
    final double satellite;
    final boolean wind;

    GlowAir(JSONObject raw,LocalDateTime at) {
        Sample air=new Sample(raw.optJSONObject("cams"),at);
        Sample pressure=new Sample(raw.optJSONObject("pressure"),at);
        Sample local=new Sample(raw.optJSONObject("hourly"),at);
        aod=air.get("aerosol_optical_depth"); pm=air.get("pm2_5"); dust=air.get("dust");
        water=local.get("total_column_integrated_water_vapour");
        rh=local.get("relative_humidity_2m");
        boolean hasWind=false;
        for(int j=0;j<6;j++) {
            String level=LEVELS[j]+"hPa";
            speed[j]=pressure.get("wind_speed_"+level);
            // Nearest direction avoids averaging 359 and 1 to south.
            from[j]=pressure.nearest("wind_direction_"+level);
            if(Double.isFinite(speed[j]+from[j])) hasWind=true;
        }
        wind=hasWind;
        double ground=raw.optDouble("elevation",0)/1000;
        double low=Double.POSITIVE_INFINITY, high=0, cold=0, total=0;
        double[] height={3,5.5,9};
        for(int i=0;i<3;i++) {
            String level=LEVELS[i+2]+"hPa";
            double z=pressure.get("geopotential_height_"+level)/1000-ground;
            if(z>0) height[i]=z;
            double cloud=pressure.get("cloud_cover_"+level);
            double moist=pressure.get("relative_humidity_"+level);
            if(cloud>=25 || moist>=85) {
                low=min(low,height[i]); high=max(high,height[i]);
                double temp=pressure.get("temperature_"+level);
                if(Double.isFinite(temp)) { cold+=clamp((-temp-5)/30); total++; }
            }
        }
        ice=total>0 ? cold/total : Double.NaN;
        depth=high>low ? high-low : Double.NaN;
        midBase=max(1.5,(height[0]+height[1])/2);
        highBase=max(midBase+1,height[2]);
        family=depth>4 ? "多层湿云" : ice>.75 ? "冰相高云倾向" : high>0 ? "中层湿云倾向" : "云型不确定";
        satellite=Satellite.correction(raw,at);
    }

    double colour(double visibility) {
        double scatter=Double.isFinite(aod) ? (.82+.18*exp(-pow((aod-.22)/.21,2)))*exp(-max(0,aod-.35)*.95) : .78;
        if(pm>55) scatter*=.84;
        if(dust>70) scatter*=.82;
        if(rh>92 || water>50) scatter*=.88;
        if(ice>.7) scatter*=1.04;
        return clamp(scatter*(Double.isFinite(visibility) ? .5+.5*clamp(visibility/16000) : .85));
    }

    // Estimate incoming cloud fraction via inverse-distance interpolation of upwind samples.
    double incoming(Sky[] points, double bearing, int layer) {
        double east=0,north=0; int count=0;
        for(int j=layer*2;j<layer*2+2;j++) {
            if(!Double.isFinite(speed[j]+from[j])) continue;
            east+=speed[j]*sin(toRadians(from[j])); north+=speed[j]*cos(toRadians(from[j])); count++;
        }
        if(count==0) return Double.NaN;
        east/=count; north/=count;
        double step=hypot(east,north);
        if(step<5) return Double.NaN;
        double sum=0,weights=0;
        for(int k=0;k<points.length;k++) {
            Sky point=points[k];
            if(point==null) continue;
            double a=toRadians(bearing+12*(k/5-1)), d=DISTANCES[k%5];
            double gap=hypot(east-d*sin(a),north-d*cos(a));
            if(gap>max(22,step*.52)) continue;
            double weight=1/(gap*gap+100);
            sum+=weight*(layer==0 ? point.low : layer==1 ? point.mid : point.high);
            weights+=weight;
        }
        return weights>0 ? sum/weights : Double.NaN;
    }

    static final class Sample {
        final JSONObject data;
        int i=-1;
        final double t;
        Sample(JSONObject data,LocalDateTime at) {
            this.data=data;
            t=at.getMinute()/60d;
            JSONArray times=data==null ? null : data.optJSONArray("time");
            String key=at.withMinute(0).toString();
            if(times!=null) for(int j=0;j<times.length();j++) {
                if(key.equals(times.optString(j))) {i=j; break;}
            }
        }
        double get(String key) {return i<0 ? Double.NaN : Sky.mix(data,key,i,t);}
        double nearest(String key) {
            JSONArray a=i<0 ? null : data.optJSONArray(key);
            return a==null ? Double.NaN : a.optDouble(i+(t>=.5 ? 1 : 0));
        }
    }
}
