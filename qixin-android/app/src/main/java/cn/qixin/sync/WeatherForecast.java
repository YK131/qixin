package cn.qixin.sync;

import android.content.SharedPreferences;
import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Times in a response are local to the requested city, independent of the device zone. */
final class WeatherForecast {
    static final String CACHE = "weather-forecast";
    static final String IFS = "ecmwf_ifs";
    static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("MM/dd HH:mm", Locale.CHINA);
    private static final String FIELDS =
            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,wind_direction_10m,pressure_msl,is_day"
            + "&hourly=temperature_2m,weather_code,precipitation,precipitation_probability,wind_speed_10m,relative_humidity_2m,is_day,cloud_cover_low,cloud_cover_mid,cloud_cover_high,total_column_integrated_water_vapour,visibility,snowfall,wind_gusts_10m,snow_depth,rain"
            + "&minutely_15=precipitation,rain,snowfall&forecast_minutely_15=16"
            + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,precipitation_probability_max,sunrise,sunset"
            + "&timezone=auto&forecast_days=7&models=";

    interface Request { JSONObject get(String url) throws Exception; }

    static String point(SharedPreferences prefs) {
        return "https://api.open-meteo.com/v1/forecast?latitude=" + prefs.getString("weather-lat", "32.0603")
                + "&longitude=" + prefs.getString("weather-lon", "118.7969");
    }

    static String endpoint(SharedPreferences prefs) {
        return point(prefs) + FIELDS;
    }

    static JSONObject fetch(String endpoint, Request request) throws Exception {
        return checked(request.get(endpoint + IFS), IFS);
    }

    private static JSONObject checked(JSONObject raw, String model) throws JSONException {
        raw.put("qixin_model", model);
        new WeatherForecast(raw);
        return raw;
    }

    static void store(Context context, JSONObject raw) {
        WeatherForecast f;
        SharedPreferences prefs = DesktopData.tools(context);
        try {
            if(raw.has("satellite")) {
                JSONArray rows=DesktopData.array(prefs.getString(GlowLog.KEY,"[]"));
                raw.put("qixin_proxy_bias",new GlowLog.Stats(rows,GlowLog.location(prefs)).bias());
            }
            f = new WeatherForecast(raw);
        }
        catch (JSONException | RuntimeException invalid) { return; }
        prefs.edit().putString(CACHE,raw.toString()).putLong("weather-fetched",System.currentTimeMillis())
                .remove("weather-now").remove("weather-time").apply();
        SnowJob.notifyIfNeeded(context,f);
        SevereWeather.check(context,f);
        GlowAlerts.update(context,f);
        DesktopWidget.refresh(context, DesktopWidget.Kind.WEATHER, DesktopWidget.Kind.TODAY, DesktopWidget.Kind.GLOW);
    }

    static WeatherForecast cached(SharedPreferences prefs) {
        String raw = prefs.getString(CACHE, "");
        if (raw.isEmpty()) return null;
        try {
            JSONObject json=new JSONObject(raw);
            return IFS.equals(json.optString("qixin_model")) ? new WeatherForecast(json) : null;
        }
        catch (JSONException | RuntimeException ignored) { return null; }
    }

    static class Hour {
        final LocalDateTime time;
        final int code;
        final boolean day;
        final double temp, wind, humidity, chance, amount, visibility, gust, snowfall;
        Hour(JSONObject data, int index, LocalDateTime time) {
            this.time = time;
            temp = number(data, "temperature_2m", index);
            double value = number(data, "weather_code", index);
            code = Double.isFinite(value) ? (int) value : -1;
            double light = number(data, "is_day", index);
            day = Double.isFinite(light) ? light == 1 : time.getHour() >= 6 && time.getHour() < 18;
            wind = number(data, "wind_speed_10m", index);
            humidity = number(data, "relative_humidity_2m", index);
            chance = number(data, "precipitation_probability", index);
            amount = number(data, "precipitation", index);
            visibility = number(data,"visibility",index);
            gust = number(data,"wind_gusts_10m",index);
            snowfall = number(data,"snowfall",index);
        }
        String rain() { return Double.isFinite(chance) ? unit(chance, "%") : mm(amount); }
        String label() { return time.toLocalTime().format(Course.CLOCK); }
    }

    static class Day {
        final LocalDate date;
        final double min, max, chance, amount;
        final int code;
        final String sunrise, sunset;
        Day(JSONObject data, int index) throws JSONException {
            date = LocalDate.parse(data.getJSONArray("time").getString(index));
            min = number(data, "temperature_2m_min", index);
            max = number(data, "temperature_2m_max", index);
            chance = number(data, "precipitation_probability_max", index);
            amount = number(data, "precipitation_sum", index);
            JSONArray codes = data.optJSONArray("weather_code");
            code = codes == null ? -1 : codes.optInt(index, -1);
            sunrise = clock(data.optJSONArray("sunrise"), index);
            sunset = clock(data.optJSONArray("sunset"), index);
        }
        private String clock(JSONArray times, int i) {
            String iso = times == null ? "" : times.optString(i);
            return iso.length() >= 16 ? iso.substring(11,16) : "—";
        }
    }

    private static double number(JSONObject object, String field, int i) {
        if (i < 0) return object.optDouble(field);
        JSONArray array = object.optJSONArray(field);
        return array == null ? Double.NaN : array.optDouble(i);
    }

    final JSONObject forecast;
    private GlowForecast sky;
    GlowForecast sky() {
        if (sky==null) sky=new GlowForecast(forecast,this);
        return sky;
    }
    final Hour now;
    final double apparent, pressure;
    final String direction, source, zone;
    final List<Hour> hours = new ArrayList<>(48);
    final List<Day> days = new ArrayList<>(7);

    WeatherForecast(JSONObject raw) throws JSONException {
        forecast = raw;
        source = "ECMWF IFS";
        zone = raw.optString("timezone", "");
        JSONObject current = raw.getJSONObject("current");
        now = new Hour(current, -1, LocalDateTime.parse(current.getString("time")));
        if (!Double.isFinite(now.temp) || now.code < 0) throw new JSONException("缺少当前天气");
        apparent = current.optDouble("apparent_temperature");
        pressure = current.optDouble("pressure_msl");
        double bearing = current.optDouble("wind_direction_10m");
        direction = Double.isFinite(bearing) ? new String[]{"北","东北","东","东南","南","西南","西","西北"}
                [Math.floorMod((int)Math.round(bearing/45), 8)] + "风" : "风速";
        JSONObject hourly = raw.getJSONObject("hourly");
        JSONArray times = hourly.getJSONArray("time");
        LocalDateTime first = now.time.withMinute(0).withSecond(0).withNano(0);
        for (int i=0; i<times.length() && hours.size()<48; i++) {
            LocalDateTime time = LocalDateTime.parse(times.getString(i));
            if (time.isBefore(first)) continue;
            Hour hour = new Hour(hourly, i, time);
            if (!Double.isFinite(hour.temp)) throw new JSONException("小时气温缺失");
            hours.add(hour);
        }
        if (hours.size() < 24 || !hours.get(0).time.equals(first)) throw new JSONException("逐小时预报不完整");
        JSONObject daily = raw.getJSONObject("daily");
        for (int i=0; i<Math.min(7, daily.getJSONArray("time").length()); i++) {
            Day day = new Day(daily, i);
            if (!Double.isFinite(day.min) || !Double.isFinite(day.max)) throw new JSONException("缺少日温度范围");
            days.add(day);
        }
        if (days.isEmpty() || !days.get(0).date.equals(first.toLocalDate())) throw new JSONException("缺少当天预报");
    }

    static boolean snowy(int code) {
        return code == 71 || code == 73 || code == 75 || code == 77 || code == 85 || code == 86;
    }

    static String date(LocalDate day) {
        return day.getMonthValue() + "月" + day.getDayOfMonth() + "日";
    }

    boolean snowOn(LocalDate day) {
        if (day.equals(now.time.toLocalDate()) && snowy(now.code)) return true;
        for (Hour h : hours) if (day.equals(h.time.toLocalDate()) && snowy(h.code)) return true;
        for (Day d : days) if (d.date.equals(day) && snowy(d.code)) return true;
        return false;
    }

    Hour nextSnow() {
        if (snowy(now.code)) return now;
        for (Hour h : hours) if (h.time.isAfter(now.time) && snowy(h.code)) return h;
        return null;
    }

    // Do not infer a future start time from a daily maximum or a past hour.
    String snowNotice() {
        Hour h = nextSnow();
        if (h != null) return date(h.time.toLocalDate()) + " " + h.label() + "  " + condition(h.code);
        for (Day d : days) {
            if (snowy(d.code) && d.date.isAfter(now.time.toLocalDate()))
                return date(d.date) + "  " + condition(d.code);
        }
        return "";
    }

    static String unit(double value, String suffix) {
        return Double.isFinite(value) ? Math.round(value) + suffix : "—";
    }
    static String degrees(double n) { return unit(n, "°"); }
    static String mm(double n) {
        return Double.isFinite(n) ? String.format(Locale.ROOT, "%.1f mm", n) : "—";
    }

    static String condition(int code) {
        switch (code) {
            case 0: return "晴";
            case 1: return "少云";
            case 2: return "多云";
            case 3: return "阴";
            case 45: case 48: return "雾";
            case 51: case 53: case 55: return "毛毛雨";
            case 56: case 57: case 66: case 67: return "冻雨";
            case 61: return "小雨";
            case 63: return "中雨";
            case 65: return "大雨";
            case 71: return "小雪";
            case 73: return "中雪";
            case 75: return "大雪";
            case 77: return "雪粒";
            case 85: case 86: return "阵雪";
            case 80: case 81: case 82: return "阵雨";
            case 95: return "雷阵雨";
            case 96: case 99: return "冰雹";
            default: return "未知";
        }
    }
}
