package cn.qixin.sync;

import android.Manifest;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.PendingIntent;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class ToolPages {
    private final MainActivity app;
    private final JSONObject catalog;
    private final SharedPreferences preferences;
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private MediaPlayer player;
    private String mood = "心流在线";
    private String activity = "阅读";
    private String weatherTag = "晴";
    private String summary = "";
    private int countdownGeneration;
    private boolean closed;

    ToolPages(MainActivity app) {
        this.app = app;
        preferences = app.getSharedPreferences("qixin-tools", Context.MODE_PRIVATE);
        JSONObject value;
        try (InputStream input = app.getAssets().open("catalog.json")) {
            value = readJson(input, 4 * 1024 * 1024);
        } catch (Exception error) {
            value = new JSONObject();
        }
        catalog = value;
        mood = preferences.getString("music-mood", mood);
        activity = preferences.getString("music-activity", activity);
        weatherTag = preferences.getString("music-weather", weatherTag);
    }

    void close() {
        closed = true;
        stopAudio();
        network.shutdownNow();
        handler.removeCallbacksAndMessages(null);
    }

    JSONObject quote(LocalDate day, int offset) {
        JSONArray quotes = catalog.optJSONArray("quotes");
        if (quotes == null || quotes.length() == 0) return new JSONObject();
        int index = Math.floorMod((int) (day.toEpochDay() + 719163) + offset, quotes.length());
        return quotes.optJSONObject(index);
    }

    String[] moods() {
        JSONObject definitions = catalog.optJSONObject("moods");
        if (definitions == null) return new String[]{"平静", "开心", "疲惫"};
        List<String> names = new ArrayList<>();
        Iterator<String> keys = definitions.keys();
        while (keys.hasNext()) names.add(keys.next());
        return names.toArray(new String[0]);
    }

    void menu() {
        app.toolScreen("栖心工具", "为一天留一点可自由安排的时间。");
        LinearLayout daily = app.card(app.page());
        app.title(daily, "日常");
        pair(daily, "情境歌单", this::music, "吃什么转盘", this::wheel);
        pair(daily, "专注计时", this::focus, "情绪周报", this::report);
        pair(daily, "学院新闻", this::news, "本地天气", this::weather);
        LinearLayout setup = app.card(app.page());
        app.title(setup, "数据与设置");
        app.label(setup, app.signedIn() ? app.person() + " · 设备同步已连接" : "登录后可同步四类记录", 14, MainActivity.MUTED);
        app.button(setup, "打开设置", this::settings, true);
    }

    private void pair(LinearLayout parent, String first, Runnable action, String second, Runnable other) {
        LinearLayout row = app.row(parent);
        app.button(row, first, action, true);
        app.button(row, second, other, false);
    }

    private void start(String title, String subtitle) {
        countdownGeneration++;
        app.toolScreen(title, subtitle);
        app.button(app.page(), "‹ 返回工具", this::menu, false);
    }

    void settings() {
        start("数据与设置", "阅读显示和账号状态");
        LinearLayout account = app.card(app.page());
        app.title(account, "账号与同步");
        app.label(account, app.signedIn() ? app.person() : "当前以访客身份浏览", 16, MainActivity.INK);
        if (app.signedIn()) pair(account, "立即同步", app::syncNow, "退出账号", app::logout);
        else app.button(account, "登录或注册", app::login, true);
        LinearLayout reading = app.card(app.page());
        app.title(reading, "阅读字号");
        LinearLayout sizes = app.row(reading);
        for (int percent : new int[]{100, 115, 130}) {
            app.button(sizes, percent + "%", () -> app.scale(percent), percent == 100);
        }
        app.button(reading, "配置天气地点", this::weatherLocation, false);
    }

    private void choose(String title, String[] choices, Consumer<String> set) {
        new AlertDialog.Builder(app).setTitle(title).setItems(choices,
                (dialog, position) -> set.accept(choices[position])).show();
    }

    void music() {
        start("情境歌单", "按心情、活动、天气和时间推荐");
        LinearLayout filters = app.card(app.page());
        app.title(filters, "此刻的情境");
        LinearLayout choices = app.row(filters);
        app.button(choices, mood, () -> choose("选择心情", moods(), selected -> {
            mood = selected;
            preferences.edit().putString("music-mood", mood).apply();
            music();
        }), true);
        JSONArray activities = catalog.optJSONArray("activities");
        String[] names = activities == null ? new String[]{"阅读","放空","运动"} : new String[activities.length()];
        if (activities != null) for (int i = 0; i < names.length; i++) names[i] = activities.optString(i);
        app.button(choices, activity, () -> choose("选择活动", names, selected -> {
            activity = selected;
            preferences.edit().putString("music-activity", activity).apply();
            music();
        }), false);
        app.button(choices, weatherTag, () -> choose("选择天气", new String[]{"晴","多云","阴","雨","雪"}, selected -> {
            weatherTag = selected;
            preferences.edit().putString("music-weather", weatherTag).apply();
            music();
        }), false);
        if (player != null) app.button(filters, "停止试听", () -> { stopAudio(); music(); }, false);
        JSONArray tracks = catalog.optJSONArray("tracks");
        if (tracks == null) return;
        List<JSONObject> ranked = new ArrayList<>();
        int hour = LocalTime.now().getHour();
        String period = hour < 6 ? "深夜" : hour < 12 ? "上午" : hour < 18 ? "下午" : "夜晚";
        for (int i = 0; i < tracks.length(); i++) ranked.add(tracks.optJSONObject(i));
        ranked.sort(Comparator.comparingInt((JSONObject track) ->
                match(track, "moods", mood) * 4 + match(track, "activities", activity) * 3
                        + match(track, "weathers", weatherTag) * 2 + match(track, "times", period)).reversed());
        for (JSONObject track : ranked) {
            LinearLayout card = app.card(app.page());
            app.title(card, track.optString("title"));
            app.label(card, track.optString("subtitle"), 14, MainActivity.MUTED);
            String audio = track.optString("audio");
            if (!audio.isEmpty()) app.button(card, "试听 18 秒", () -> play(audio), true);
            JSONArray links = track.optJSONArray("playlists");
            if (links == null || links.length() == 0) continue;
            LinearLayout external = app.row(card);
            for (int i = 0; i < Math.min(2, links.length()); i++) {
                JSONObject link = links.optJSONObject(i);
                app.button(external, link.optString("platform"), () -> open(link.optString("url")), false);
            }
        }
    }

    private static int match(JSONObject track, String field, String value) {
        JSONArray candidates = track.optJSONArray(field);
        if (candidates == null) return 0;
        for (int i = 0; i < candidates.length(); i++) if (value.equals(candidates.optString(i))) return 1;
        return 0;
    }

    private void play(String asset) {
        stopAudio();
        try (AssetFileDescriptor file = app.getAssets().openFd(asset)) {
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build());
            player.setDataSource(file.getFileDescriptor(), file.getStartOffset(), file.getLength());
            player.setLooping(true);
            player.setOnPreparedListener(current -> { if (player == current) current.start(); });
            player.setOnErrorListener((current, what, extra) -> {
                if (player == current) stopAudio();
                toast("暂时无法播放");
                return true;
            });
            player.prepareAsync();
            music();
        } catch (Exception error) {
            stopAudio();
            toast("暂时无法播放");
        }
    }

    private void stopAudio() {
        if (player == null) return;
        player.release();
        player = null;
    }

    void wheel() {
        start("今天吃什么", "从桌面版的 64 道菜里抽一份");
        drawWheel(preferences.getString("meal", "午餐"));
    }

    private void drawWheel(String meal) {
        LinearLayout card = app.card(app.page());
        JSONObject meals = catalog.optJSONObject("meals");
        if (meals == null) return;
        JSONArray options = meals.optJSONArray(meal);
        if (options == null || options.length() == 0) return;
        LinearLayout tabs = app.row(card);
        for (String type : new String[]{"早餐", "午餐", "晚餐", "夜宵"}) {
            app.button(tabs, type, () -> {
                preferences.edit().putString("meal", type).apply();
                wheel();
            }, meal.equals(type));
        }
        Wheel disk = new Wheel(options);
        card.addView(disk, new LinearLayout.LayoutParams(-1, app.dp(300)));
        TextView result = app.label(card, "转盘停下后显示结果。", 17, MainActivity.INK);
        app.button(card, "转一次", () -> {
            if (disk.spinning) return;
            int selected = random.nextInt(options.length());
            disk.spinning = true;
            float step = 360f / options.length();
            float end = disk.angle - disk.angle % 360f + 1440f - (selected + 0.5f) * step;
            android.animation.ValueAnimator animation = android.animation.ValueAnimator.ofFloat(disk.angle, end);
            animation.setDuration(1250);
            animation.setInterpolator(new android.view.animation.DecelerateInterpolator(1.45f));
            animation.addUpdateListener(update -> {
                disk.angle = (float) update.getAnimatedValue();
                disk.invalidate();
            });
            animation.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator item) {
                    disk.spinning = false;
                    result.setText(options.optString(selected));
                }
            });
            animation.start();
        }, true);
    }

    private final class Wheel extends View {
        final JSONArray options;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final int[] palette = {0xffdfeddf,0xffeedfc0,0xffe3e5f4,0xffe9d7ce,0xffd1e7e4,0xfff1ead2};
        float angle;
        boolean spinning;

        Wheel(JSONArray options) {
            super(app);
            this.options = options;
            setContentDescription("吃什么转盘");
        }

        @Override protected void onDraw(Canvas canvas) {
            float x = getWidth() / 2f, y = getHeight() / 2f + app.dp(4);
            float radius = Math.min(getWidth(), getHeight()) / 2f - app.dp(13);
            if (radius < 1) return;
            RectF box = new RectF(x-radius, y-radius, x+radius, y+radius);
            float step = 360f / options.length();
            for (int i = 0; i < options.length(); i++) {
                float start = -90 + i * step + angle;
                paint.setColor(palette[i % palette.length]);
                canvas.drawArc(box, start, step + 0.2f, true, paint);
                float middle = start + step / 2;
                int saved = canvas.save();
                canvas.rotate(middle, x, y);
                paint.setColor(MainActivity.INK);
                paint.setTextSize(Math.max(app.dp(9), radius / 13));
                paint.setTextAlign(Paint.Align.RIGHT);
                canvas.drawText(options.optString(i), x+radius-app.dp(8), y+paint.getTextSize()/3, paint);
                canvas.restoreToCount(saved);
            }
            paint.setColor(MainActivity.ACCENT);
            canvas.drawCircle(x, y, radius * 0.105f, paint);
            Path tip = new Path();
            tip.moveTo(x-app.dp(9), y-radius-app.dp(2));
            tip.lineTo(x+app.dp(9), y-radius-app.dp(2));
            tip.lineTo(x, y-radius+app.dp(16));
            tip.close();
            canvas.drawPath(tip, paint);
        }
    }

    void focus() {
        start("专注计时", "安排一段专注，给自己留一段休息。");
        LinearLayout card = app.card(app.page());
        TextView clock = app.label(card, "", 56, MainActivity.INK);
        clock.setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL));
        LinearLayout controls = app.row(card);
        app.button(controls, "专注 25 分钟", () -> setTimer(25, "专注结束"), true);
        app.button(controls, "休息 5 分钟", () -> setTimer(5, "休息结束"), false);
        app.button(card, "停止计时", () -> {
            preferences.edit().remove("focus-deadline").apply();
            cancelReminder("focus");
            focus();
        }, false);
        updateClock(clock, countdownGeneration);
    }

    private void setTimer(int minutes, String message) {
        long when = System.currentTimeMillis() + minutes * 60_000L;
        preferences.edit().putLong("focus-deadline", when).putString("focus-title", message).apply();
        scheduleReminder("focus", when, message, "", false);
        focus();
    }

    private void updateClock(TextView clock, int generation) {
        if (generation != countdownGeneration || closed || !clock.isAttachedToWindow()) {
            if (!closed && generation == countdownGeneration) handler.postDelayed(() -> {
                if (clock.isAttachedToWindow()) updateClock(clock, generation);
            }, 100);
            return;
        }
        long due = preferences.getLong("focus-deadline", 0);
        long remaining = Math.max(0, (due - System.currentTimeMillis() + 999) / 1000);
        clock.setText(due == 0 ? "25:00" : String.format(Locale.ROOT, "%02d:%02d", remaining / 60, remaining % 60));
        if (remaining > 0) handler.postDelayed(() -> updateClock(clock, generation), 250);
        else if (due > 0) {
            preferences.edit().remove("focus-deadline").apply();
            toast(preferences.getString("focus-title", "计时结束"));
        }
    }

    void report() {
        start("情绪周报", "从本周记录回看时间和情绪。");
        LocalDate first = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate last = first.plusDays(6);
        Map<String,Integer> moodCount = new TreeMap<>();
        int plans = 0;
        int finished = 0;
        int notes = 0;
        for (JSONObject row : app.records().values()) {
            JSONObject data = row.optJSONObject("data");
            LocalDate date;
            try { date = LocalDate.parse(data.optString("local_date")); }
            catch (Exception error) { continue; }
            if (date.isBefore(first) || date.isAfter(last)) continue;
            switch (row.optString("kind")) {
                case "mood": moodCount.merge(data.optString("mood"), 1, Integer::sum); break;
                case "task": plans++; finished += data.optInt("done"); break;
                case "note": notes++; break;
            }
        }
        LinearLayout overview = app.card(app.page());
        app.title(overview, first + " 至 " + last);
        app.label(overview, "完成 " + finished + " / " + plans + " 项待办，写了 " + notes + " 篇随笔。", 15, MainActivity.INK);
        if (!app.signedIn()) app.button(overview, "登录后查看记录", app::login, true);
        LinearLayout moods = app.card(app.page());
        app.title(moods, "心情分布");
        if (moodCount.isEmpty()) app.label(moods, "本周暂无心情记录。", 14, MainActivity.MUTED);
        for (Map.Entry<String, Integer> item : moodCount.entrySet()) {
            app.label(moods, item.getKey() + " · " + item.getValue() + " 次", 15, MainActivity.INK);
        }
        JSONObject quote = quote(first, 0);
        if (quote.length() > 0) {
            LinearLayout reading = app.card(app.page());
            app.title(reading, "留给这一周");
            app.label(reading, quote.optString("text"), 21, MainActivity.INK);
            app.label(reading, quote.optString("source"), 13, MainActivity.MUTED);
        }
    }

    String weatherText() {
        return summary.isEmpty() ? preferences.getString("weather-city", "南京") + " · 点击查看天气" : summary;
    }

    void weather() {
        start("本地天气", "来自 Open-Meteo");
        LinearLayout card = app.card(app.page());
        String city = preferences.getString("weather-city", "南京");
        app.title(card, city);
        TextView current = app.label(card, summary.isEmpty() ? "正在获取天气…" : summary, 24, MainActivity.INK);
        app.button(card, "刷新天气", this::weather, true);
        app.button(card, "更改城市坐标", this::weatherLocation, false);
        String lat = preferences.getString("weather-lat", "32.0603");
        String lon = preferences.getString("weather-lon", "118.7969");
        load(() -> getJson("https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon
                + "&current=temperature_2m,weather_code&timezone=auto"), data -> {
            JSONObject values = data.optJSONObject("current");
            if (values == null) { current.setText("没有收到当前天气"); return; }
            int code = values.optInt("weather_code", -1);
            String condition = code < 0 ? "天气未知" : code == 0 ? "晴" : code < 4 ? "多云" :
                    code < 50 ? "雾" : code >= 71 && code <= 77 || code == 85 || code == 86 ? "雪" :
                    code >= 95 ? "雷阵雨" : "雨";
            summary = city + " · " + condition + " · " + values.optString("temperature_2m") + " °C";
            current.setText(summary);
        }, () -> current.setText("天气暂不可用，可以稍后重试。"));
    }

    private void weatherLocation() {
        start("天气地点", "输入城市名称和十进制坐标。");
        LinearLayout card = app.card(app.page());
        EditText city = app.field(card, "城市", preferences.getString("weather-city", "南京"), 1, false);
        int number = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED;
        EditText lat = app.field(card, "纬度", preferences.getString("weather-lat", "32.0603"), number, false);
        EditText lon = app.field(card, "经度", preferences.getString("weather-lon", "118.7969"), number, false);
        app.button(card, "保存并获取天气", () -> {
            try {
                String name = MainActivity.value(city).trim();
                double x = Double.parseDouble(MainActivity.value(lat)), y = Double.parseDouble(MainActivity.value(lon));
                if (name.isEmpty() || !Double.isFinite(x) || !Double.isFinite(y) || Math.abs(x) > 90 || Math.abs(y) > 180)
                    throw new IllegalArgumentException();
                preferences.edit().putString("weather-city", name).putString("weather-lat", Double.toString(x))
                        .putString("weather-lon", Double.toString(y)).apply();
                summary = "";
                weather();
            } catch (Exception error) { toast("请输入城市和有效的经纬度"); }
        }, true);
    }

    void news() {
        start("学院新闻", "东南大学吴健雄学院公告");
        LinearLayout area = app.page();
        TextView state = app.label(area, "正在同步最新公告…", 15, MainActivity.MUTED);
        app.button(area, "重新同步", this::news, false);
        int id = app.getResources().getIdentifier("news_origin", "string", app.getPackageName());
        if (id == 0) { state.setText("未配置新闻接入地址"); return; }
        load(() -> getJson(app.getString(id) + "/api/news"), data -> {
            if (area != app.page()) return;
            JSONArray items = data.optJSONArray("items");
            if (items == null || items.length() == 0) { state.setText("没有可显示的公告"); return; }
            state.setText("已同步 " + items.length() + " 条公告");
            List<JSONObject> sorted = new ArrayList<>();
            for(int index = 0; index < items.length(); index++) sorted.add(items.optJSONObject(index));
            sorted.sort(Comparator.comparing((JSONObject item) -> !item.optBoolean("needs_reminder")));
            for (JSONObject item : sorted) {
                LinearLayout card = app.card(area);
                app.title(card, item.optString("title"));
                app.label(card, item.optString("kind") + " · " + item.optString("published"), 13, MainActivity.MUTED);
                for (String field : new String[]{"when_text", "place", "signup_text", "summary"}) {
                    String line = item.optString(field).trim();
                    if (!line.isEmpty()) app.label(card, line, 14, MainActivity.INK);
                }
                LinearLayout controls = app.row(card);
                app.button(controls, "打开原文", () -> open(item.optString("url")), true);
                if (item.optBoolean("needs_reminder")) app.button(controls, "设报名提醒", () -> remindNews(item), false);
            }
        }, () -> state.setText("云端新闻暂不可用，可以稍后重试。"));
    }

    void remindSchedule(JSONObject row) {
        JSONObject data = row.optJSONObject("data");
        try {
            long when = LocalDate.parse(data.optString("local_date")).atTime(LocalTime.parse(data.optString("start_time")))
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            if (when <= System.currentTimeMillis()) { toast("日程开始时间已过"); return; }
            scheduleReminder("schedule-" + row.optString("id"), when, data.optString("title"), "", true);
        } catch (Exception error) { toast("请先给日程填写开始时间"); }
    }

    private void remindNews(JSONObject item) {
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        LocalDate now = LocalDate.now(zone);
        new DatePickerDialog(app, (picker, year, month, day) ->
                new TimePickerDialog(app, (time, hour, minute) -> {
                    long when = LocalDate.of(year,month+1,day).atTime(hour,minute).atZone(zone).toInstant().toEpochMilli();
                    if (when <= System.currentTimeMillis()) { toast("请选择晚于现在的北京时间"); return; }
                    String url = item.optString("signup_url");
                    scheduleReminder("news-" + item.optString("key"), when, item.optString("title"),
                            url.isEmpty() ? item.optString("url") : url, true);
                }, 12, 0, true).show(),
                now.getYear(), now.getMonthValue()-1, now.getDayOfMonth()).show();
    }

    private PendingIntent alarmIntent(String id, String title, String link) {
        Intent intent = new Intent(app, ReminderReceiver.class).setData(Uri.parse("qixin://reminder/" + Uri.encode(id)));
        intent.putExtra("title", title).putExtra("link", link);
        return PendingIntent.getBroadcast(app, id.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void scheduleReminder(String id, long when, String title, String link, boolean feedback) {
        AlarmManager alarms = app.getSystemService(AlarmManager.class);
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, alarmIntent(id,title,link));
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            app.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
            if (feedback) toast("允许通知后，手机才会显示提醒");
        } else if (feedback) toast("已设置手机提醒");
    }

    private void cancelReminder(String id) {
        app.getSystemService(AlarmManager.class).cancel(alarmIntent(id, "", ""));
    }

    private void open(String address) {
        try {
            Uri uri = Uri.parse(address);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null) throw new IllegalArgumentException();
            app.startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Exception error) { toast("无法打开这个链接"); }
    }

    private void toast(String message) { Toast.makeText(app, message, Toast.LENGTH_SHORT).show(); }

    private void load(Callable<JSONObject> work, Consumer<JSONObject> success, Runnable failure) {
        network.execute(() -> {
            try {
                JSONObject value = work.call();
                handler.post(() -> { if (!closed) success.accept(value); });
            } catch (Exception error) {
                handler.post(() -> { if (!closed) failure.run(); });
            }
        });
    }

    private static JSONObject getJson(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) URI.create(url).toURL().openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(16000);
        try (InputStream input = conn.getInputStream()) {
            return readJson(input, 1024 * 1024);
        } finally { conn.disconnect(); }
    }

    private static JSONObject readJson(InputStream input, int limit) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > limit) throw new IllegalArgumentException("数据大小超出限制");
            output.write(buffer,0,count);
        }
        return new JSONObject(new String(output.toByteArray(), StandardCharsets.UTF_8));
    }
}
