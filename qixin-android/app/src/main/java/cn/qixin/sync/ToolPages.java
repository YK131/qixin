package cn.qixin.sync;

import android.Manifest;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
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
import android.location.Location;
import android.location.LocationManager;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Html;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.Button;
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
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ToolPages {
    static final int MOCK_LOCATION_CHECK = 35;
    private TextView pendingLocationCheck;
    private final MainActivity app;
    private final JSONObject catalog;
    private final SharedPreferences preferences;
    private final ExecutorService network = Executors.newFixedThreadPool(2);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private MediaPlayer player;
    private String mood = "心流在线";
    private String activity = "阅读";
    private String weatherTag = "晴";
    final WeatherCities cities;
    private String loadingWeather;
    private Consumer<Boolean> weatherResult;
    private Runnable focusTick;
    private boolean closed;

    ToolPages(MainActivity app) {
        this.app = app;
        cities=new WeatherCities(app);
        preferences = DesktopData.tools(app);
        catalog = catalog(app);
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

    private static JSONObject library;
    private static synchronized JSONObject catalog(Context context) {
        if (library == null) {
            try (InputStream input = context.getAssets().open("catalog.json")) {
                library = readJson(input, 4 * 1024 * 1024);
            } catch (Exception error) { library = new JSONObject(); }
        }
        return library;
    }

    JSONObject quote(LocalDate day, int offset) { return quote(app, day, offset); }

    static JSONObject quote(Context context, LocalDate day, int offset) {
        JSONObject catalog = catalog(context);
        JSONArray quotes = catalog.optJSONArray("quotes");
        if (quotes == null || quotes.length() == 0) return new JSONObject();
        int index = Math.floorMod((int) (day.toEpochDay() + 719163) + offset, quotes.length());
        return quotes.optJSONObject(index);
    }

    private JSONObject customMoods() {
        try { return new JSONObject(preferences.getString("custom-moods", "{}")); }
        catch (Exception error) { return new JSONObject(); }
    }

    String[] moods() {
        List<String> names = new ArrayList<>();
        JSONObject defaults = catalog.optJSONObject("moods");
        if (defaults == null) {
            names.add("平静");
            names.add("开心");
            names.add("疲惫");
        } else {
            defaults.keys().forEachRemaining(names::add);
        }
        customMoods().keys().forEachRemaining(names::add);
        return names.toArray(new String[0]);
    }

    int moodColor(String name) {
        JSONObject defaults = catalog.optJSONObject("moods");
        JSONObject match = defaults == null ? null : defaults.optJSONObject(name);
        String color = match == null ? customMoods().optString(name, "#E4EEDF") : match.optString("soft", "#E4EEDF");
        try { return Color.parseColor(color); }
        catch (IllegalArgumentException error) { return 0xffe4eedf; }
    }

    boolean showHome(String key) { return preferences.getBoolean("home-" + key, true); }

    private void homeSettings() {
        start("首页显示", "选择首页显示的卡片");
        LinearLayout card = app.card(app.page());
        String[] keys = {"news", "reading", "agenda", "weather", "inbox"};
        String[] labels = {"学院公告", "今日一签", "下一件事", "本地天气", "待办收件箱"};
        for (int i = 0; i < keys.length; i++) {
            String key = keys[i];
            android.widget.Switch toggle = new android.widget.Switch(app);
            toggle.setText(labels[i]);
            toggle.setTextColor(app.look.ink);
            toggle.setMinHeight(app.dp(49));
            toggle.setChecked(showHome(key));
            toggle.setOnCheckedChangeListener((button, checked) ->
                    preferences.edit().putBoolean("home-" + key, checked).apply());
            card.addView(toggle);
            LakeUi.form(app, toggle);
        }
        app.button(card, "恢复默认显示", () -> {
            SharedPreferences.Editor edit = preferences.edit();
            for (String key : keys) edit.remove("home-" + key);
            edit.apply();
            homeSettings();
        }, false);
    }

    private void manageMoods() {
        start("自定义心情", "最多添加 3 个心情，可用于日历记录");
        LinearLayout card = app.card(app.page());
        JSONObject custom = customMoods();
        Iterator<String> names = custom.keys();
        while (names.hasNext()) {
            String name = names.next();
            LinearLayout line = app.row(card);
            TextView text = app.label(line, name, 15, app.look.ink);
            text.setBackground(app.background(moodColor(name), 10));
            text.setTextColor(0xff1e2c28);
            text.setPadding(app.dp(10), app.dp(8), app.dp(10), app.dp(8));
            text.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            app.button(line, "移除", () -> {
                custom.remove(name);
                preferences.edit().putString("custom-moods", custom.toString()).apply();
                manageMoods();
            }, false);
        }
        if (custom.length() < 3) app.button(card, "添加心情", () -> {
            EditText input = new EditText(app);
            input.setSingleLine(true);
            input.setHint("心情名称");
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(18)});
            new LakeDialog.Builder(app).setTitle("添加心情").setView(input)
                    .setNegativeButton("取消", null).setPositiveButton("选颜色", (dialog, which) -> {
                        String name = MainActivity.value(input).trim();
                        if (name.isEmpty() || java.util.Arrays.asList(moods()).contains(name)) {
                            toast("请输入一个新的心情名称");
                            return;
                        }
                        String[] colors = {"#DDEDEA", "#E9E0F5", "#F6E3DE", "#F6EDCC", "#DFE9F8"};
                        new LakeDialog.Builder(app).setTitle("心情颜色")
                                .setSwatches(i -> Color.parseColor(colors[i]))
                                .setItems(new String[]{"薄荷绿", "浅紫", "萱草粉", "浅金", "雾蓝"}, (d, index) -> {
                            try { custom.put(name, colors[index]); }
                            catch (Exception ignored) { return; }
                            preferences.edit().putString("custom-moods", custom.toString()).apply();
                            manageMoods();
                        }).show();
                    }).show();
        }, true);
    }

    private JSONArray inbox() {
        try { return new JSONArray(preferences.getString("inbox", "[]")); }
        catch (Exception error) { return new JSONArray(); }
    }

    void inboxCard(LinearLayout parent, Runnable redraw) {
        LinearLayout card = app.card(parent);
        app.title(card, "待办收件箱");
        JSONArray drafts = inbox();
        if (drafts.length() == 0) app.label(card, "随手记一条，稍后再安排。", 14, app.look.muted);
        for (int i = 0; i < drafts.length(); i++) {
            String text = drafts.optString(i);
            int index = i;
            app.label(card, text, 16, app.look.ink);
            LinearLayout actions = app.row(card);
            app.button(actions, "移入今日待办", () -> app.moveDraft(text, () -> removeDraft(index)), true);
            app.button(actions, "移除草稿", () -> { removeDraft(index); redraw.run(); }, false);
        }
        app.button(card, "随手记一下", () -> draft(redraw), false);
    }

    void inboxPage() {
        start("待办收件箱", "保存在本机，稍后可以移入待办");
        inboxCard(app.page(), this::inboxPage);
    }

    void draft() { draft(this::inboxPage); }

    private void draft(Runnable redraw) {
        EditText input = new EditText(app);
        input.setSingleLine(true);
        input.setHint("想记住什么？");
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(500)});
        new LakeDialog.Builder(app).setTitle("随手记一下").setView(input).setNegativeButton("取消", null)
                .setPositiveButton("保存草稿", (dialog, which) -> {
                    String text = MainActivity.value(input).trim();
                    JSONArray current = inbox();
                    if (text.isEmpty()) return;
                    if (current.length() >= 30) { toast("收件箱已满，请先整理草稿"); return; }
                    preferences.edit().putString("inbox", current.put(text).toString()).apply();
                    DesktopWidget.refresh(app, DesktopWidget.Kind.INBOX);
                    redraw.run();
                }).show();
    }

    private void removeDraft(int index) {
        JSONArray drafts = inbox();
        drafts.remove(index);
        preferences.edit().putString("inbox", drafts.toString()).apply();
        DesktopWidget.refresh(app, DesktopWidget.Kind.INBOX);
    }

    void menu() {
        app.toolScreen("栖心工具", "为一天留一点可自由安排的时间。");
        LinearLayout daily = app.card(app.page());
        app.title(daily, "日常");
        pair(daily, "情境歌单", this::music, "吃什么转盘", this::wheel);
        pair(daily, "专注计时", this::focus, "情绪周报", this::report);
        pair(daily, "学院公告", this::news, "天气", this::weather);
        app.button(daily, "校园通知 · 讲座 / 竞赛 / 选课 / 考试 / 学院", () -> campus(0,false), true);
        app.button(daily, "模拟定位", this::mockLocation, false);
        LinearLayout setup = app.card(app.page());
        app.title(setup, "数据与设置");
        app.label(setup, app.signedIn() ? app.person() + " · 设备同步已连接" : "登录后可同步四类记录", 14, app.look.muted);
        app.button(setup, "桌面小组件", () -> new WidgetGallery(app).show(), true);
        app.button(setup, "打开设置", this::settings, false);
    }

    private void mockLocation() {
        start("模拟定位", "自选坐标并通过 Android 模拟位置。");
        LinearLayout card = app.card(app.page());
        TextView status = app.label(card, MockLocationService.status(), 15, app.look.ink);
        app.label(card, "首次使用时，请在开发者选项的「选择模拟位置信息应用」中选择栖心，并打开系统定位。",
                14, app.look.muted);
        app.button(card, "打开开发者选项", () -> {
            try {
                app.startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
            } catch (android.content.ActivityNotFoundException error) {
                Toast.makeText(app, "请从手机设置中打开开发者选项。", Toast.LENGTH_LONG).show();
            }
        }, false);

        int number = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED;
        EditText name = app.field(card, "地点名称（选填）", preferences.getString("mock-name", ""), InputType.TYPE_CLASS_TEXT, false);
        EditText latitude = app.field(card, "纬度（−90 至 90）", preferences.getString("mock-latitude", "32.0603"), number, false);
        EditText longitude = app.field(card, "经度（−180 至 180）", preferences.getString("mock-longitude", "118.7969"), number, false);
        LinearLayout presets = app.row(card);
        app.button(presets, "南京", () -> setMockFields(name, latitude, longitude, "南京", "32.0603", "118.7969"), false);
        app.button(presets, "北京", () -> setMockFields(name, latitude, longitude, "北京", "39.9042", "116.4074"), false);
        app.button(presets, "上海", () -> setMockFields(name, latitude, longitude, "上海", "31.2304", "121.4737"), false);

        Button enable = app.button(card, "开启模拟", () -> {
            double lat = mockCoordinate(latitude, 90);
            double lon = mockCoordinate(longitude, 180);
            if (!Double.isFinite(lat) || !Double.isFinite(lon)) return;
            String place = MainActivity.value(name).trim();
            preferences.edit().putString("mock-name", place).putString("mock-latitude", Double.toString(lat))
                    .putString("mock-longitude", Double.toString(lon)).apply();
            Intent intent = new Intent(app, MockLocationService.class).setAction(MockLocationService.START)
                    .putExtra("name", place).putExtra("latitude", lat).putExtra("longitude", lon);
            try {
                app.startForegroundService(intent);
            } catch (IllegalStateException | SecurityException error) {
                status.setText("系统暂时无法启动模拟定位，请返回此页面后重试。");
            }
        }, true);
        Button stop = app.button(card, "停止模拟", () -> app.stopService(new Intent(app, MockLocationService.class)), false);
        app.button(card, "在地图打开坐标", () -> {
            double lat = mockCoordinate(latitude, 90);
            double lon = mockCoordinate(longitude, 180);
            if (!Double.isFinite(lat) || !Double.isFinite(lon)) return;
            String coordinates = lat + "," + lon;
            Uri point = Uri.parse("geo:" + coordinates + "?q=" + Uri.encode(coordinates));
            try {
                app.startActivity(new Intent(Intent.ACTION_VIEW, point));
            } catch (android.content.ActivityNotFoundException error) {
                Toast.makeText(app, "此设备没有可打开坐标的地图应用。", Toast.LENGTH_LONG).show();
            }
        }, false);
        app.label(card, "切到其他应用后仍会继续。可在这里停止，允许栖心通知后也可从通知栏停止。划掉栖心任务会停止模拟。",
                14, app.look.muted);
        Runnable render = () -> {
            status.setText(MockLocationService.status());
            enable.setText(MockLocationService.running() ? "应用新坐标" : "开启模拟");
            stop.setEnabled(MockLocationService.running());
        };
        status.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { MockLocationService.observeStatus(render); }
            @Override public void onViewDetachedFromWindow(View view) { MockLocationService.removeStatusObserver(render); }
        });
        if (status.isAttachedToWindow()) MockLocationService.observeStatus(render);

        LinearLayout check = app.card(app.page());
        app.title(check, "系统定位自检");
        app.label(check, "读取手机系统最近一次定位。结果不包含你的实际坐标。", 14, app.look.muted);
        TextView checkOutput = app.label(check, "", 14, app.look.ink);
        app.button(check, "读取系统定位", () -> checkMockLocation(checkOutput), true);
        app.button(check, "复制自检结果", () -> {
            if (checkOutput.length() == 0) {
                Toast.makeText(app, "请先读取系统定位。", Toast.LENGTH_SHORT).show();
                return;
            }
            ClipboardManager clipboard = app.getSystemService(ClipboardManager.class);
            clipboard.setPrimaryClip(ClipData.newPlainText("栖心系统定位自检", checkOutput.getText()));
            Toast.makeText(app, "已复制自检结果。", Toast.LENGTH_SHORT).show();
        }, false);
    }

    private void checkMockLocation(TextView output) {
        if (app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            pendingLocationCheck = output;
            app.requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, MOCK_LOCATION_CHECK);
            return;
        }
        showMockLocationCheck(output);
    }

    void onMockLocationPermissionResult() {
        TextView output = pendingLocationCheck;
        pendingLocationCheck = null;
        if (output == null || !output.isAttachedToWindow()) return;
        if (app.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            showMockLocationCheck(output);
        } else {
            output.setText("系统定位读取权限未开启。可在手机设置的栖心权限中开启，再点击自检。");
        }
    }

    private void showMockLocationCheck(TextView output) {
        LocationManager locations = app.getSystemService(LocationManager.class);
        boolean precise = app.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean running = MockLocationService.running();
        double latitude = Double.parseDouble(preferences.getString("mock-latitude", "32.0603"));
        double longitude = Double.parseDouble(preferences.getString("mock-longitude", "118.7969"));
        StringBuilder report = new StringBuilder("Android ").append(Build.VERSION.RELEASE)
                .append(" · 读取权限 ").append(precise ? "精确" : "大致")
                .append("\n开发者模拟授权 · ").append(MockLocationService.authorized(app) ? "已授权" : "未授权")
                .append("\n栖心模拟服务 · ").append(running ? "运行中" : "已停止");
        report.append("\nGPS · ").append(mockSample(locations, LocationManager.GPS_PROVIDER, running, precise, latitude, longitude))
                .append("\n网络 · ").append(mockSample(locations, LocationManager.NETWORK_PROVIDER, running, precise, latitude, longitude))
                .append("\n系统融合 · ").append(mockSample(locations, LocationManager.FUSED_PROVIDER, running, precise, latitude, longitude));
        try {
            boolean enabled = app.getPackageManager().getApplicationInfo("com.google.android.gms", 0).enabled;
            report.append("\nGoogle Play 服务 · ").append(enabled ? "已启用" : "已停用");
        } catch (PackageManager.NameNotFoundException error) {
            report.append("\nGoogle Play 服务 · 未安装");
        }
        output.setText(report);
    }

    private static String mockSample(LocationManager manager, String provider, boolean running, boolean precise,
                                     double latitude, double longitude) {
        try {
            Location sample = manager.getLastKnownLocation(provider);
            if (sample == null) return "无最近定位";
            long age = Math.max(0, (SystemClock.elapsedRealtimeNanos() - sample.getElapsedRealtimeNanos()) / 1000000000L);
            boolean mock = Build.VERSION.SDK_INT >= 31 ? sample.isMock() : sample.isFromMockProvider();
            String result = (mock ? "模拟位置" : "非模拟位置") + " · " + age + " 秒前";
            if (running && mock && precise && age <= 10) {
                float[] distance = new float[1];
                Location.distanceBetween(latitude, longitude, sample.getLatitude(), sample.getLongitude(), distance);
                result += distance[0] <= 30 ? " · 与设定点一致" : " · 与设定点不一致";
            }
            return result;
        } catch (IllegalArgumentException error) {
            return "系统未提供此来源";
        } catch (SecurityException error) {
            return "当前权限无法读取";
        }
    }

    private static void setMockFields(EditText name, EditText latitude, EditText longitude,
                                      String place, String lat, String lon) {
        name.setText(place);
        latitude.setText(lat);
        longitude.setText(lon);
    }

    private static double mockCoordinate(EditText field, double limit) {
        try {
            double value = Double.parseDouble(MainActivity.value(field).trim().replace(',', '.'));
            if (MockLocationService.validCoordinate(value, limit)) return value;
        } catch (NumberFormatException ignored) { }
        field.setError("请输入 −" + (int) limit + " 至 " + (int) limit + " 之间的十进制坐标");
        return Double.NaN;
    }

    private void pair(LinearLayout parent, String first, Runnable action, String second, Runnable other) {
        LinearLayout row = app.row(parent);
        app.button(row, first, action, true);
        app.button(row, second, other, false);
    }

    private void start(String title, String subtitle) {
        app.toolScreen(title, subtitle);
        app.button(app.page(), "‹ 返回工具", this::menu, false);
    }

    void settings() {
        start("数据与设置", "账号、显示和应用更新");
        LinearLayout account = app.card(app.page());
        app.title(account, "账号与设备同步");
        if (app.signedIn()) {
            app.label(account, app.person(), 16, app.look.ink);
            app.label(account, app.serverOrigin(), 13, app.look.muted);
            app.bindSyncStatus(app.label(account, "", 13, app.look.muted));
            pair(account, "立即同步", app::syncNow, "退出账号", app::logout);
        } else {
            app.label(account, "使用电脑端的账号，双向同步待办、日程、心情与随笔。", 14, app.look.muted);
            app.button(account, "连接云服务器并登录", app::login, true);
        }
        LinearLayout reading = app.card(app.page());
        app.title(reading, "阅读与显示");
        Appearance style = app.look;
        app.label(reading, Appearance.NAMES[style.theme] + "  ·  " + Appearance.MODES[style.mode] + "  ·  "
                + Appearance.FONTS[style.font] + "  " + style.size + "%", 14, style.muted);
        app.button(reading, "外观与动效", () -> new AppearanceEditor(app).show(), true);
        pair(reading, "首页显示", this::homeSettings, "自定义心情", this::manageMoods);
        pair(reading, "更换背景", app::pickBackground, "恢复默认背景", app::resetBackground);
        app.button(reading, "配置天气地点", this::weatherLocation, false);
        LinearLayout updates = app.card(app.page());
        app.title(updates, "应用更新");
        String version;
        try { version = app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException error) { version = ""; }
        String installed = version;
        TextView update = app.label(updates, "当前版本 " + version, 14, app.look.muted);
        pair(updates, "检查更新", () -> checkUpdate(installed, update), "GitHub 发行页", () -> open(GithubUpdate.RELEASES));
    }

    private void checkUpdate(String installed, TextView label) {
        if (Boolean.TRUE.equals(label.getTag())) return;
        label.setTag(true);
        label.setText("正在检查 GitHub 更新…");
        load(() -> {
            JSONObject latest = getJson(GithubUpdate.LATEST_API);
            String version = latest.getString("tag_name");
            return new JSONObject().put("version", version).put("apk", GithubUpdate.apk(latest))
                    .put("newer", GithubUpdate.isNewer(version, installed));
        }, result -> {
            label.setTag(false);
            if (!label.isAttachedToWindow()) return;
            String version = result.optString("version");
            String apk = result.optString("apk");
            if (!result.optBoolean("newer")) label.setText("当前 " + installed + " · GitHub 最新 " + version);
            else if (apk.isEmpty()) label.setText(version + " 暂无 Android 安装包");
            else {
                label.setText("发现新版本 " + version);
                new LakeDialog.Builder(app).setTitle("栖心 " + version)
                        .setMessage("在浏览器中下载正式安装包，按系统提示安装。")
                        .setNegativeButton("稍后", null)
                        .setPositiveButton("下载 APK", (dialog, which) -> open(apk)).show();
            }
        }, () -> {
            label.setTag(false);
            label.setText("暂时无法检查更新，可在 GitHub 发行页查看。");
        });
    }

    private void choose(String title, String[] choices, Consumer<String> set) {
        new LakeDialog.Builder(app).setTitle(title).setItems(choices,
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
            app.label(card, track.optString("subtitle"), 14, app.look.muted);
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
        TextView result = app.label(card, "转盘停下后显示结果。", 17, app.look.ink);
        app.button(card, "转一次", () -> {
            if (disk.spinning) return;
            int selected = random.nextInt(options.length());
            disk.spinning = true;
            float step = 360f / options.length();
            float end = disk.angle - disk.angle % 360f + 1440f - (selected + 0.5f) * step;
            android.animation.ValueAnimator animation = android.animation.ValueAnimator.ofFloat(disk.angle, end);
            animation.setDuration(app.look.animate() ? 1250 : 0);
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
                paint.setColor(0xff1e2c28);
                paint.setTextSize(Math.max(app.dp(9), radius / 13));
                paint.setTextAlign(Paint.Align.RIGHT);
                canvas.drawText(options.optString(i), x+radius-app.dp(8), y+paint.getTextSize()/3, paint);
                canvas.restoreToCount(saved);
            }
            paint.setColor(app.look.accent);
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
        start("专注计时", "在专注和休息之间切换");
        LinearLayout card = app.card(app.page());
        TextView clock = app.label(card, "", 56, app.look.ink);
        clock.setTypeface(android.graphics.Typeface.create("serif", android.graphics.Typeface.NORMAL));
        TextView status = app.label(card, "", 15, app.look.muted);
        LinearLayout presets = app.row(card);
        app.button(presets, "专注 25 分钟", () -> focusCommand("start"), true);
        app.button(presets, "休息 5 分钟", () -> focusCommand("rest"), false);
        LinearLayout controls = app.row(card);
        Button pause = app.button(controls, "暂停", () -> focusCommand(preferences.getLong("focus-paused-ms", 0) > 0 ? "resume" : "pause"), true);
        app.button(controls, "停止", () -> focusCommand("stop"), false);
        Runnable tick = new Runnable() {
            private boolean wasRunning;

            @Override public void run() {
                long due = preferences.getLong("focus-deadline", 0);
                long paused = preferences.getLong("focus-paused-ms", 0);
                long millis = due > 0 ? Math.max(due - System.currentTimeMillis(), 0) : paused;
                long seconds = (millis + 999) / 1000;
                String title = preferences.getString("focus-title", "专注结束");
                clock.setText(due == 0 && paused == 0 ? "25:00" :
                        String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60));
                status.setText(paused > 0 ? "已暂停" : millis > 0 ? ("休息结束".equals(title) ? "休息中" : "专注中")
                        : due > 0 ? title : "选择专注或休息");
                pause.setText(paused > 0 ? "继续" : "暂停");
                controls.setVisibility(millis > 0 ? View.VISIBLE : View.GONE);
                presets.setVisibility(millis > 0 ? View.GONE : View.VISIBLE);
                if (wasRunning && due > 0 && millis == 0) toast(title);
                wasRunning = due > 0 && millis > 0;
                if (wasRunning) handler.postDelayed(this, (millis - 1) % 1000 + 1);
            }
        };
        clock.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { focusTick = tick; refreshFocus(); }
            @Override public void onViewDetachedFromWindow(View view) {
                handler.removeCallbacks(tick);
                if (focusTick == tick) focusTick = null;
            }
        });
        if (clock.isAttachedToWindow()) { focusTick = tick; refreshFocus(); }
    }

    private void focusCommand(String command) {
        FocusTimer.command(app, command);
        if (preferences.getLong("focus-deadline", 0) > 0 && Build.VERSION.SDK_INT >= 33
                && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            app.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        refreshFocus();
    }

    void suspendFocus() { if (focusTick != null) handler.removeCallbacks(focusTick); }

    void refreshFocus() {
        suspendFocus();
        if (focusTick != null) focusTick.run();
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
        app.label(overview, "完成 " + finished + " / " + plans + " 项待办，写了 " + notes + " 篇随笔。", 15, app.look.ink);
        if (!app.signedIn()) app.button(overview, "登录后查看记录", app::login, true);
        LinearLayout moods = app.card(app.page());
        app.title(moods, "心情分布");
        if (moodCount.isEmpty()) app.label(moods, "本周暂无心情记录。", 14, app.look.muted);
        for (Map.Entry<String, Integer> item : moodCount.entrySet()) {
            app.label(moods, item.getKey() + " · " + item.getValue() + " 次", 15, app.look.ink);
        }
        JSONObject quote = quote(first, 0);
        if (quote.length() > 0) {
            LinearLayout reading = app.card(app.page());
            app.title(reading, "留给这一周");
            app.label(reading, quote.optString("text"), 21, app.look.ink);
            app.label(reading, quote.optString("source"), 13, app.look.muted);
        }
    }

    void homeWeather(LinearLayout page) {
        LinearLayout area = app.column();
        page.addView(area);
        showWeather(area,true);
    }

    void glow() {
        WeatherForecast f=WeatherForecast.cached(preferences);
        GlowForecast.Event next=f==null ? null : f.sky().next(f.sky().localNow());
        if(next==null) { weather(); return; }
        new GlowPanel(app,preferences.getString("weather-city","南京"),f,this::weather).open(next);
    }

    void weather() {
        app.toolScreen("天气", "当地时间  ·  气温 °C  ·  降水概率 %");
        LinearLayout area = app.column();
        app.page().addView(area);
        showWeather(area,false);
    }

    private void showWeather(LinearLayout area, boolean home) {
        String city = preferences.getString("weather-city", "南京");
        WeatherPanel panel = new WeatherPanel(app,city,this::weatherLocation,this::weather);
        WeatherForecast cached = WeatherForecast.cached(preferences);
        long age = System.currentTimeMillis() - preferences.getLong("weather-fetched",0);
        boolean refresh = !home || cached != null && (age < 0 || age >= 3600000);
        panel.render(area,cached,home,refresh ? "正在更新天气…" : "");
        if (!refresh) return;
        String endpoint = WeatherForecast.endpoint(preferences);
        weatherResult = ok -> {
            if (!area.isAttachedToWindow()) return;
            panel.render(area,WeatherForecast.cached(preferences),home,ok ? "" :
                    cached == null ? "获取天气失败，请检查网络后重试。" : "更新失败，以下为上次保存的预报。");
        };
        if (endpoint.equals(loadingWeather)) return;
        loadingWeather = endpoint;
        load(() -> GlowData.fetch(endpoint),
                data -> finishWeather(endpoint,data), () -> finishWeather(endpoint,null));
    }

    private void finishWeather(String endpoint, JSONObject raw) {
        if (!endpoint.equals(loadingWeather) || !endpoint.equals(WeatherForecast.endpoint(preferences))) return;
        loadingWeather = null;
        Consumer<Boolean> callback = weatherResult;
        weatherResult = null;
        if (raw != null) WeatherForecast.store(app,raw);
        if (callback != null) callback.accept(raw != null);
    }

    void weatherLocation() {
        app.toolScreen("天气地点","按城市名搜索，或输入经纬度指定观赏地点。");
        app.button(app.page(),"‹ 返回天气",this::weather,false);
        cities.show();
        LinearLayout search = app.card(app.page());
        EditText query = app.field(search,"搜索城市","",InputType.TYPE_CLASS_TEXT,false);
        query.setHint("例如南京、杭州或 Tokyo");
        Button submit = app.button(search,"搜索",()->{},true);
        LinearLayout results = app.column();
        search.addView(results);
        submit.setOnClickListener(v -> {
            String key=MainActivity.value(query).trim();
            if (key.length()<2) { toast("请至少输入两个字符"); return; }
            results.removeAllViews();
            submit.setEnabled(false);
            submit.setText("搜索中…");
            Runnable ready=()->{ submit.setEnabled(true); submit.setText("搜索"); };
            load(()->getJson("https://geocoding-api.open-meteo.com/v1/search?name="+Uri.encode(key)
                    +"&count=8&language=zh&format=json"), json -> {
                ready.run();
                if (!results.isAttachedToWindow()) return;
                JSONArray rows=json.optJSONArray("results");
                if (rows!=null) for (int i=0;i<rows.length();i++) {
                    JSONObject place=rows.optJSONObject(i);
                    if (place==null) continue;
                    String name=place.optString("name").trim();
                    double x=place.optDouble("latitude"), y=place.optDouble("longitude");
                    if (name.isEmpty() || !(Math.abs(x)<=90 && Math.abs(y)<=180)) continue;
                    String region=place.optString("admin1");
                    String country=place.optString("country");
                    String label=name+(region.isEmpty() || region.equals(name) ? "" : " · "+region)
                            +(country.isEmpty() ? "" : " · "+country);
                    app.button(results,label,()->saveLocation(name,x,y),false);
                }
                if (results.getChildCount()==0) app.label(results,"未找到地点，试试其他名称或手动填写坐标。",14,app.look.muted);
            },()->{
                ready.run();
                if (results.isAttachedToWindow()) app.label(results,"搜索暂不可用，请检查网络。",14,app.look.muted);
            });
        });
        app.label(search,"搜索词发送至 Open-Meteo，地点数据来自 GeoNames。点选结果后切换。",12,app.look.muted);
        LinearLayout card = app.card(app.page());
        app.title(card,"自定义地点");
        EditText city = app.field(card, "城市", preferences.getString("weather-city", "南京"), 1, false);
        int number = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED;
        EditText lat = app.field(card, "纬度", preferences.getString("weather-lat", "32.0603"), number, false);
        EditText lon = app.field(card, "经度", preferences.getString("weather-lon", "118.7969"), number, false);
        app.button(card, "保存并获取天气", () -> {
            try {
                saveLocation(MainActivity.value(city).trim(),Double.parseDouble(MainActivity.value(lat)),
                        Double.parseDouble(MainActivity.value(lon)));
            } catch (NumberFormatException error) { toast("请输入有效的经纬度"); }
        }, true);
    }

    void saveLocation(String name,double x,double y) {
        if (name.isEmpty() || !Double.isFinite(x) || !Double.isFinite(y) || Math.abs(x)>90 || Math.abs(y)>180) {
            toast("请输入地点和有效的经纬度");
            return;
        }
        cities.cancel();
        if(x==Double.parseDouble(preferences.getString("weather-lat","32.0603")) &&
                y==Double.parseDouble(preferences.getString("weather-lon","118.7969"))) {
            preferences.edit().putString("weather-city",name).apply();
            weather();return;
        }
        WeatherSession.stop(app);
        SevereWeather.clear(app);
        app.getSystemService(android.app.NotificationManager.class).cancel(GlowAlerts.ID);
        app.getSystemService(android.app.NotificationManager.class).cancel(1810);
        preferences.edit().putString("weather-city", name).putString("weather-lat", Double.toString(x))
                .putString("weather-lon", Double.toString(y)).remove("weather-now").remove("weather-time")
                .remove(WeatherForecast.CACHE).remove("weather-fetched")
                .remove("snow-event").remove("snow-sent").apply();
        GlowAlerts.update(app,null);
        DesktopWidget.refresh(app, DesktopWidget.Kind.WEATHER, DesktopWidget.Kind.GLOW, DesktopWidget.Kind.TODAY);
        weather();
    }

    private boolean loadingNews;
    private Consumer<JSONObject> newsResult;
    private long lastNewsAttempt;

    private JSONObject cachedNews() {
        try { return new JSONObject(preferences.getString("campus-news-cache", "")); }
        catch (org.json.JSONException ignored) { return null; }
    }

    private JSONObject fetchNews() throws Exception {
        int id = app.getResources().getIdentifier("news_origin", "string", app.getPackageName());
        if (id != 0) try {
            JSONObject cloud = getJson(app.getString(id) + "/api/news");
            JSONArray items = cloud.optJSONArray("items");
            if (cloud.optBoolean("live") && items != null && items.length() > 0) return cloud;
        } catch (Exception ignored) { }
        return officialNews();
    }

    private void requestNews(Consumer<JSONObject> callback) {
        newsResult = callback;
        if (loadingNews) return;
        loadingNews = true;
        lastNewsAttempt = SystemClock.elapsedRealtime();
        load(this::fetchNews, this::finishNews, () -> finishNews(null));
    }

    private void finishNews(JSONObject data) {
        loadingNews = false;
        Consumer<JSONObject> callback = newsResult;
        newsResult = null;
        if (data != null) {
            String stored = data.toString();
            if (stored.length() <= 512 * 1024) preferences.edit().putString("campus-news-cache", stored).apply();
            DesktopWidget.refresh(app, DesktopWidget.Kind.NEWS);
        }
        callback.accept(data);
    }

    void homeNews(LinearLayout area) {
        LinearLayout card = app.card(area);
        app.homeHeading(card, "学院公告", "查看全部  ›", this::news);
        LinearLayout entries = app.column();
        card.addView(entries, new LinearLayout.LayoutParams(-1, -2));
        boolean refresh = loadingNews || lastNewsAttempt == 0 ||
                SystemClock.elapsedRealtime() - lastNewsAttempt >= 10 * 60 * 1000L;
        JSONObject cached = cachedNews();
        if (!drawNewsPreview(entries, cached)) {
            app.label(entries, refresh ? "正在获取学院公告…" : "暂时无法获取公告，点击查看全部重试。", 14, app.look.muted);
        }
        if (refresh) requestNews(data -> {
            if (area != app.page()) return;
            if (drawNewsPreview(entries, data)) return;
            if (cached == null) {
                entries.removeAllViews();
                app.label(entries, "暂时无法获取公告，点击查看全部重试。", 14, app.look.muted);
            } else {
                app.label(entries, "暂时无法更新，显示上次同步的公告。", 12, app.look.muted);
            }
        });
    }

    private boolean drawNewsPreview(LinearLayout entries, JSONObject data) {
        JSONArray items = data == null ? null : data.optJSONArray("items");
        if (items == null || items.length() == 0) return false;
        List<JSONObject> latest = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item != null && !item.optString("title").trim().isEmpty()) latest.add(item);
        }
        if (latest.isEmpty()) return false;
        latest.sort(Comparator.comparing((JSONObject item) -> item.optString("published")).reversed());
        entries.removeAllViews();
        for (int i = 0; i < Math.min(3, latest.size()); i++) {
            JSONObject item = latest.get(i);
            String date = item.optString("published");
            if (date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}.*")) date = date.substring(5, 10).replace('-', '/');
            LinearLayout line = app.row(entries);
            line.setGravity(android.view.Gravity.CENTER_VERTICAL);
            line.setMinimumHeight(app.dp(48));
            TextView title = app.label(line, item.optString("title"), 15, app.look.ink);
            title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView stamp = app.label(line, date, 12, app.look.muted);
            stamp.setPadding(app.dp(10), 0, 0, 0);
            line.setFocusable(true);
            line.setOnClickListener(view -> {
                String url = item.optString("url");
                if (url.isEmpty()) news();
                else open(url);
            });
        }
        return true;
    }

    void campus(int tab, boolean refresh) {
        start("校园通知", "东南大学 · " + Campus.LABELS[tab]);
        LinearLayout area = app.page();
        LinearLayout panel = app.card(area);
        LinearLayout line = panel;
        for (int j=0;j<Campus.LABELS.length;j++) {
            final int index=j;
            if (j%3==0) line=app.row(panel);
            app.button(line, Campus.LABELS[j], () -> campus(index,false), j==tab);
        }
        pair(panel, "刷新", () -> campus(tab,true), "官网栏目", () -> open(Campus.home(tab)));
        CampusJob.controls(app,panel);
        TextView status=app.label(panel,"正在读取官网…",14,app.look.muted);
        load(() -> Campus.load(preferences,tab,refresh), data -> {
            if (!panel.isAttachedToWindow()) return;
            JSONArray items=data.optJSONArray("items");
            long at=data.optLong("time");
            status.setText((data.optBoolean("failed")?"部分栏目未更新，可能包含缓存。":"")
                +(at==Long.MAX_VALUE?"暂时无法连接官网":"抓取于 "+java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(at))));
            if (items.length()==0) app.label(area,"暂未获取相关通知，请查看官网",15,app.look.muted);
            for (int j=0;j<items.length();j++) {
                JSONObject item=items.optJSONObject(j);
                LinearLayout card=app.card(area);
                app.label(card,item.optString("date")+"  ·  "+(tab==4?"吴健雄学院":"教务处"),13,app.look.muted);
                app.label(card,item.optString("title"),16,app.look.ink);
                app.button(card,"查看原文  ›",() -> open(item.optString("url")),false);
            }
        }, () -> status.setText("暂时无法读取，请查看官网"));
    }

    void news() {
        start("学院公告", "东南大学吴健雄学院");
        LinearLayout area = app.page();
        TextView state = app.label(area, "正在同步最新公告…", 15, app.look.muted);
        LinearLayout actions = app.row(area);
        app.button(actions, "重新同步", this::news, false);
        app.button(actions, "学院官网", () -> open("https://wjx.seu.edu.cn/"), false);
        requestNews(data -> {
            if (area != app.page()) return;
            if (data != null && renderNews(area, state, data, false)) return;
            JSONObject cached = cachedNews();
            if (cached != null && renderNews(area, state, cached, true)) return;
            state.setText("公告服务暂不可用，可以从学院官网查看原文。");
        });
    }

    private boolean renderNews(LinearLayout area, TextView state, JSONObject data, boolean cached) {
        JSONArray items = data.optJSONArray("items");
        if (items == null || items.length() == 0) return false;
        List<JSONObject> sorted = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item != null && !item.optString("title").isEmpty()) sorted.add(item);
        }
        if (sorted.isEmpty()) return false;
        sorted.sort(Comparator.comparing((JSONObject item) -> !item.optBoolean("needs_reminder")));
        String fetched = data.optString("fetched_at").replace('T', ' ');
        String label = cached ? "暂时无法更新，显示缓存 " :
                "college".equals(data.optString("source")) ? "来自学院官网首页 · " : "已同步 ";
        state.setText(label + sorted.size()
                + " 条公告" + (fetched.isEmpty() ? "" : "\n" + fetched));
        for (JSONObject item : sorted) {
            LinearLayout card = app.card(area);
            app.title(card, item.optString("title"));
            app.label(card, item.optString("kind") + " · " + item.optString("published"), 13, app.look.muted);
            for (String field : new String[]{"when_text", "place", "signup_text", "summary"}) {
                String line = item.optString(field).trim();
                if (!line.isEmpty()) app.label(card, line, 14, app.look.ink);
            }
            LinearLayout controls = app.row(card);
            String original = item.optString("url");
            String signup = item.optString("signup_url");
            if (!original.isEmpty()) app.button(controls, "打开原文", () -> open(original), true);
            if (!signup.isEmpty() && !signup.equals(original)) app.button(controls, "报名链接", () -> open(signup), false);
            if (item.optBoolean("needs_reminder")) app.button(controls, "设报名提醒", () -> remindNews(item), false);
        }
        return true;
    }

    private static JSONObject officialNews() throws Exception {
        URI home = URI.create("https://wjx.seu.edu.cn/");
        HttpURLConnection connection = (HttpURLConnection) home.toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(12000);
        connection.setReadTimeout(16000);
        connection.setRequestProperty("User-Agent", "Mozilla/5.0");
        String source;
        try (InputStream input = connection.getInputStream()) {
            source = new String(AiApi.readLimited(input, 2 * 1024 * 1024), StandardCharsets.UTF_8);
        } finally {
            connection.disconnect();
        }
        Pattern anchor = Pattern.compile("<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a\\s*>",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
        Pattern dated = Pattern.compile("^(\\d{4})(?:-|\\s+)(\\d{2})-(\\d{2})\\s+(.+)$");
        String[] categories = {"通知", "公告", "公示", "讲座", "导师交流", "报名"};
        Matcher links = anchor.matcher(source);
        HashSet<URI> seen = new HashSet<>();
        List<JSONObject> found = new ArrayList<>();
        while (links.find() && found.size() < 40) {
            URI url;
            try { url = home.resolve(Uri.decode(links.group(1).replace("&amp;", "&"))); }
            catch (IllegalArgumentException error) { continue; }
            if (!"https".equals(url.getScheme()) || !home.getHost().equals(url.getHost()) || url.getUserInfo() != null) continue;
            String label = Html.fromHtml(links.group(2), Html.FROM_HTML_MODE_LEGACY).toString()
                    .replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
            Matcher entry = dated.matcher(label);
            if (!entry.matches()) continue;
            String title = entry.group(4);
            for (String category : categories) if (title.contains(category)) {
                if (seen.add(url)) found.add(new JSONObject().put("key", url.toString()).put("url", url.toString())
                        .put("title", title).put("kind", category)
                        .put("published", entry.group(1) + "-" + entry.group(2) + "-" + entry.group(3)));
                break;
            }
        }
        if (found.isEmpty()) throw new java.io.IOException("No matching college announcements");
        found.sort(Comparator.comparing((JSONObject item) -> item.optString("published")).reversed());
        return new JSONObject().put("live", true).put("source", "college")
                .put("fetched_at", java.time.OffsetDateTime.now(ZoneId.of("Asia/Shanghai")).toString())
                .put("items", new JSONArray(found));
    }

    void remindSchedule(JSONObject row) {
        JSONObject data = row.optJSONObject("data");
        if (data != null) setScheduleReminder(row.optString("id"), data);
    }

    boolean reminderEnabled(String id) {
        return preferences.getLong("schedule-alert-" + id, 0) > System.currentTimeMillis();
    }

    void setScheduleReminder(String id, JSONObject data) { setScheduleReminder(id, data, true); }

    void refreshScheduleReminder(String id, JSONObject data) { setScheduleReminder(id, data, false); }

    private void setScheduleReminder(String id, JSONObject data, boolean feedback) {
        try {
            long due = LocalDate.parse(data.optString("local_date")).atTime(LocalTime.parse(data.optString("start_time")))
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            if (due <= System.currentTimeMillis()) {
                clearScheduleReminder(id);
                if (feedback) toast("日程开始时间已过");
                return;
            }
            scheduleReminder("schedule-" + id, due, data.optString("title"), "", feedback);
            preferences.edit().putLong("schedule-alert-" + id, due).apply();
        } catch (Exception error) {
            if (!feedback) clearScheduleReminder(id);
            else toast("请先选择一个有效的开始时间");
        }
    }

    void clearScheduleReminder(String id) {
        preferences.edit().remove("schedule-alert-" + id).apply();
        cancelReminder("schedule-" + id);
    }

    private void remindNews(JSONObject item) {
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        LocalDate now = LocalDate.now(zone);
        new LakePickers.Date(app, (picker, year, month, day) ->
                new LakePickers.Time(app, (time, hour, minute) -> {
                    long when = LocalDate.of(year,month+1,day).atTime(hour,minute).atZone(zone).toInstant().toEpochMilli();
                    if (when <= System.currentTimeMillis()) { toast("请选择晚于现在的北京时间"); return; }
                    String url = item.optString("signup_url");
                    scheduleReminder("news-" + item.optString("key"), when, item.optString("title"),
                            url.isEmpty() ? item.optString("url") : url, true);
                }, 12, 0, true).show(),
                now.getYear(), now.getMonthValue()-1, now.getDayOfMonth()).show();
    }

    private PendingIntent alarmIntent(String id, String title, String link, long due, int flags) {
        Intent intent = new Intent(app, ReminderReceiver.class).setData(Uri.parse("qixin://reminder/" + Uri.encode(id)));
        intent.putExtra("title", title).putExtra("link", link).putExtra("deadline", due);
        return PendingIntent.getBroadcast(app, id.hashCode(), intent,
                flags | PendingIntent.FLAG_IMMUTABLE);
    }

    private void scheduleReminder(String id, long when, String title, String link, boolean feedback) {
        AlarmManager alarms = app.getSystemService(AlarmManager.class);
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, alarmIntent(id, title, link, when, PendingIntent.FLAG_UPDATE_CURRENT));
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            app.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
            if (feedback) toast("允许通知后，手机才会显示提醒");
        } else if (feedback) toast("已设置手机提醒");
    }

    private void cancelReminder(String id) {
        PendingIntent pending = alarmIntent(id, "", "", 0, PendingIntent.FLAG_NO_CREATE);
        if (pending != null) {
            app.getSystemService(AlarmManager.class).cancel(pending);
            pending.cancel();
        }
    }

    private void open(String address) {
        try {
            Uri uri = Uri.parse(address);
            if (!"https".equals(uri.getScheme()) || uri.getHost() == null) throw new IllegalArgumentException();
            app.startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (Exception error) { toast("无法打开这个链接"); }
    }

    private void toast(String message) { Toast.makeText(app, message, Toast.LENGTH_SHORT).show(); }

    void load(Callable<JSONObject> work, Consumer<JSONObject> success, Runnable failure) {
        network.execute(() -> {
            try {
                JSONObject value = work.call();
                handler.post(() -> { if (!closed) success.accept(value); });
            } catch (Exception error) {
                handler.post(() -> { if (!closed) failure.run(); });
            }
        });
    }

    static JSONObject getJson(String url) throws Exception {
        return new JSONObject(getText(url,12000,16000));
    }

    static String getText(String url,int connectTimeout,int readTimeout) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) URI.create(url).toURL().openConnection();
        conn.setInstanceFollowRedirects(false);
        if (GithubUpdate.LATEST_API.equals(url)) {
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "Qixin-Android");
        }
        conn.setConnectTimeout(connectTimeout);
        conn.setReadTimeout(readTimeout);
        try (InputStream input = conn.getInputStream()) {
            return readText(input, 1024 * 1024);
        } finally { conn.disconnect(); }
    }

    private static JSONObject readJson(InputStream input, int limit) throws Exception {
        return new JSONObject(readText(input,limit));
    }

    private static String readText(InputStream input,int limit) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (output.size() + count > limit) throw new IllegalArgumentException("数据大小超出限制");
            output.write(buffer,0,count);
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }
}
