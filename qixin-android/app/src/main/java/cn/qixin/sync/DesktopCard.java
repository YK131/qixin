package cn.qixin.sync;

import android.app.PendingIntent;
import android.content.Context;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.TypefaceSpan;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import cn.qixin.sync.DesktopWidget.Kind;
import static cn.qixin.sync.WeatherForecast.*;

final class DesktopCard {
    private static final int[] CELLS = {R.id.desk_c1, R.id.desk_c2, R.id.desk_c3, R.id.desk_c4,
            R.id.desk_c5, R.id.desk_c6, R.id.desk_c7};
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("M/d", Locale.CHINA);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("M月d日 E", Locale.CHINA);
    private final Context context;
    private final DesktopData data;
    private final Appearance style;
    private final Kind kind;
    private final int id, width, height, offset, slots;
    private final boolean mini;
    private final RemoteViews root;
    private final LocalDate today;

    DesktopCard(Context context, DesktopData data, Kind kind, int id, int width, int height) {
        this.context = context;
        this.data = data;
        style = data.look;
        this.kind = kind;
        this.id = id;
        this.width = width;
        this.height = height;
        mini = width < 205;
        slots = Math.max(1, Math.min(8, (height - 44) / 26));
        today = data.today;
        offset = DesktopWidget.offset(data.state, id, today);
        root = view(R.layout.desk_widget);
    }

    private RemoteViews view(int layout) { return new RemoteViews(context.getPackageName(), layout); }
    private void add(RemoteViews child) { root.addView(R.id.desk_body, child); }

    private void text(RemoteViews v, int field, String value, int color, int size) {
        CharSequence shown = value;
        if (style.font == 1 || kind == Kind.READING && field == R.id.desk_main && style.font == 0) {
            SpannableString serif = new SpannableString(value);
            serif.setSpan(new TypefaceSpan("serif"), 0, value.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            shown = serif;
        }
        v.setTextViewText(field, shown);
        v.setTextColor(field, color);
        v.setTextViewTextSize(field, TypedValue.COMPLEX_UNIT_DIP, size);
    }

    private PendingIntent open(String page) { return open(page, today); }
    private PendingIntent open(String page, LocalDate date) {
        return DesktopWidget.open(context, id, page, date, kind == Kind.READING ? offset : 0);
    }
    private PendingIntent command(String action) { return DesktopWidget.button(context, kind, id, action); }
    private static void visible(RemoteViews v, int field, boolean visible) {
        v.setViewVisibility(field, visible ? View.VISIBLE : View.GONE);
    }

    private void heading(String title) {
        text(root, R.id.desk_heading, title, style.accent, mini ? 13 : 15);
    }

    private void action(String title, PendingIntent intent) {
        visible(root, R.id.desk_action, true);
        text(root, R.id.desk_action, title, style.accent, "＋".equals(title) ? 20 : 13);
        root.setContentDescription(R.id.desk_action, "＋".equals(title) ? "添加到" + kind.label : title);
        root.setOnClickPendingIntent(R.id.desk_action, intent);
    }

    private void line(String tag, String title, PendingIntent tap) {
        RemoteViews row = view(R.layout.desk_line);
        visible(row, R.id.desk_tag, !tag.isEmpty());
        text(row, R.id.desk_tag, tag, style.accent, mini ? 11 : 12);
        text(row, R.id.desk_text, title, style.ink, mini ? 13 : Math.min(17, style.size * 15 / 100));
        if (tap != null) row.setOnClickPendingIntent(R.id.desk_line, tap);
        add(row);
    }

    private RemoteViews feature(String title, String subtitle, int size) {
        RemoteViews hero = view(R.layout.desk_feature);
        text(hero, R.id.desk_main, title, style.ink, size);
        visible(hero, R.id.desk_sub, !subtitle.isEmpty());
        text(hero, R.id.desk_sub, subtitle, style.muted, mini ? 11 : 13);
        add(hero);
        return hero;
    }

    private void empty(String message, String hint) {
        feature(message, hint, mini ? 14 : 18);
    }

    RemoteViews render() {
        int background = style.radius == 0 ? R.drawable.course_glass_square :
                style.radius <= 16 ? R.drawable.course_glass_soft : R.drawable.course_glass;
        root.setImageViewResource(R.id.desk_back, background);
        root.setInt(R.id.desk_back, "setColorFilter", Appearance.mix(style.panel, style.accent, 4));
        root.setInt(R.id.desk_back, "setImageAlpha", Math.round(255 * (.7f + .003f * style.opacity)));
        root.setImageViewResource(R.id.desk_icon, kind.icon);
        root.setInt(R.id.desk_icon, "setColorFilter", style.accent);
        boolean scene = kind == Kind.READING || kind == Kind.TODAY || kind == Kind.WEATHER || kind == Kind.GLOW || kind == Kind.FOCUS;
        visible(root, R.id.desk_scene, scene);
        visible(root, R.id.desk_icon, !mini && (kind != Kind.MONTH || width >= 260));
        visible(root, R.id.desk_header, kind != Kind.QUICK);
        visible(root, R.id.desk_action, false);
        visible(root, R.id.desk_prev, kind == Kind.MONTH);
        visible(root, R.id.desk_next, kind == Kind.MONTH);
        if (mini || kind == Kind.QUICK) {
            float density = context.getResources().getDisplayMetrics().density;
            int x = Math.round(8 * density), y = Math.round(5 * density);
            root.setViewPadding(R.id.desk_inner, x, y, x, y);
        }
        root.removeAllViews(R.id.desk_body);
        root.setOnClickPendingIntent(R.id.desk_root, open(kind.name()));
        heading(kind.label);
        switch (kind) {
            case TODAY: overview(); break;
            case MONTH: calendar(); break;
            case TASKS: tasks(); break;
            case AGENDA: agenda(); break;
            case HOMEWORK: case EXAMS: study(); break;
            case FOCUS: focus(); break;
            case READING: reading(); break;
            case WEATHER: weather(); break;
            case GLOW:
                WeatherForecast wf=data.weather().forecast;
                GlowForecast.Event e=wf==null ? null : wf.sky().next(wf.sky().localNow());
                if(e==null) { empty("火烧云预报","点此更新天气"); break; }
                heading((mini ? "" : data.tools.getString("weather-city","南京")+"  ")+e.name()+" "+e.score+"分");
                feature(e.peak.format(Course.CLOCK)+"  "+e.direction(),date(e.at.toLocalDate())+" "+e.rating(),mini ? 13 : 18);
                if(height>=130) line("",e.window(),open("GLOW"));
                break;
            case NEWS: news(); break;
            case MOOD: mood(); break;
            case INBOX: inbox(); break;
            case QUICK: quick(); break;
        }
        return root;
    }

    private void overview() {
        heading(today.format(DATE));
        WidgetSchedule page = data.timetable();
        Course c = page.focus;
        String lesson = c == null ? "今天的课程已结束" :
                (page.current() ? "上课中" : page.focusDate.equals(today) ? c.start.format(Course.CLOCK)
                        : page.focusDate.format(SHORT)) + "  " + (data.privateMode ? "课程" : c.title);
        if (page.daily.isEmpty() && c == null) lesson = "今日无课";
        JSONObject day = data.day(today);
        String progress = data.synced ? "待办 " + day.optInt("done") + "/" + day.optInt("task")
                + "   日程 " + day.optInt("schedule") : "";
        if (width >= 260) action(progress.isEmpty() ? "日历" : progress, open("MONTH"));
        RemoteViews hero = feature("", lesson, 16);
        visible(hero, R.id.desk_main, false);
        visible(hero, R.id.desk_clock, true);
        hero.setTextColor(R.id.desk_clock, style.ink);
        hero.setTextViewTextSize(R.id.desk_clock, TypedValue.COMPLEX_UNIT_DIP, height < 122 ? 24 : 32);
        hero.setOnClickPendingIntent(R.id.desk_feature, open("COURSE", page.focusDate));
        if (height >= 148) {
            List<DesktopData.Event> agenda = data.agenda();
            if (!agenda.isEmpty()) event(agenda.get(0));
            else {
                WeatherForecast current=data.weather().forecast;
                String today=current==null ? "点此查看本地天气" : condition(current.now.code)+" · "+unit(current.now.temp," °C");
                line("天气",today,open("WEATHER"));
            }
        }
    }

    private void calendar() {
        LocalDate first = today.withDayOfMonth(1).plusMonths(offset);
        heading(width < 260 ? first.getYear() + "." + first.getMonthValue() : first.getYear() + " 年 " + first.getMonthValue() + " 月");
        root.setOnClickPendingIntent(R.id.desk_root, open("MONTH", offset == 0 ? today : first));
        for (int button : new int[]{R.id.desk_prev, R.id.desk_next}) {
            boolean prev = button == R.id.desk_prev;
            text(root, button, prev ? "‹" : "›", style.accent, 23);
            root.setOnClickPendingIntent(button, command(prev ? "prev" : "next"));
        }
        action("今", command("reset"));
        root.setContentDescription(R.id.desk_action, "回到本月");
        LocalDate monday = Course.monday(first);
        int rows = (first.getDayOfWeek().getValue() - 1 + first.lengthOfMonth() + 6) / 7;
        for (int r = -1; r < rows; r++) {
            RemoteViews week = view(R.layout.desk_strip);
            for (int i = 0; i < 7; i++) {
                int cell = CELLS[i];
                LocalDate date = monday.plusDays(7L * r + i);
                if (r == -1) {
                    text(week, cell, Course.DAYS[i].substring(1), style.accent, 12);
                    continue;
                }
                if (date.getMonth() != first.getMonth()) continue;
                boolean current = date.equals(today);
                boolean planned = data.day(date).optInt("schedule") > 0;
                int color = current ? 0xffffffff : planned || i >= 5 ? style.accent : style.ink;
                if (current) week.setInt(cell, "setBackgroundResource", WidgetStyle.FOCUS[style.theme]);
                text(week, cell, date.getDayOfMonth() + (planned ? "·" : ""), color, height >= 230 ? 15 : 13);
                week.setContentDescription(cell, date.format(DATE) + (planned ? " 有日程" : ""));
                week.setOnClickPendingIntent(cell, open("DAY", date));
            }
            add(week);
        }
    }

    private boolean unavailable() {
        if (data.synced) return false;
        empty(data.signedIn ? "等待同步" : "登录后查看", "点此打开栖心");
        return true;
    }

    private void tasks() {
        action("＋", open("TASK"));
        if (unavailable()) return;
        JSONObject day = data.day(today);
        int total = day.optInt("task"), done = day.optInt("done");
        heading((mini ? "待办 " : "今日待办  ") + done + "/" + total);
        JSONArray items = day.optJSONArray("tasks");
        if (total == 0) empty("今天还没有待办", "点 ＋ 添加");
        else if (done == total) empty("全部完成", "给自己留点时间");
        else if (data.privateMode || items == null) empty((total - done) + " 项待完成", "点此查看");
        else for (int i = 0; i < Math.min(items.length(), slots); i++)
            line("○", items.optJSONObject(i).optString("title"), null);
    }

    private void agenda() {
        action("＋", open("SCHEDULE"));
        if (unavailable()) return;
        List<DesktopData.Event> list = data.agenda();
        if (list.isEmpty()) empty("暂无近期日程", "点 ＋ 安排时间");
        for (int i = 0; i < Math.min(slots, list.size()); i++) event(list.get(i));
    }

    private void event(DesktopData.Event event) {
        LocalDate date = event.start.toLocalDate();
        String label = date.equals(today) ? event.time : date.format(SHORT) + (mini ? "" : " " + event.time);
        line(label, data.privateMode ? "日程" : event.title, open("DAY", date));
    }

    private void study() {
        boolean exam = kind == Kind.EXAMS;
        action("＋", open(exam ? "ADD_EXAM" : "ADD_WORK"));
        List<StudyItem> list = new ArrayList<>();
        for (StudyItem item : data.study)
            if (!item.done && item.exam == exam && (!exam || item.due.isAfter(data.now))) list.add(item);
        if (list.isEmpty()) {
            empty(exam ? "暂无考试" : "暂无待交作业", "点 ＋ 添加");
            return;
        }
        StudyItem first = list.get(0);
        String when = first.state(data.now);
        String detail = first.due.format(SHORT) + " " + first.due.format(Course.CLOCK);
        if (!mini && !data.privateMode && !first.room.isEmpty()) detail += "  ·  " + first.room;
        String title = data.privateMode ? list.size() + " 项" + (exam ? "考试" : "作业") : first.title;
        if (mini) heading(when);
        feature((mini ? "" : when + "  ·  ") + title, detail, mini ? 15 : 18);
        for (int i = 1; i < Math.min(slots - 1, list.size()); i++) {
            StudyItem item = list.get(i);
            line(item.due.format(SHORT), data.privateMode ? item.state(data.now) : item.title, null);
        }
    }

    private void focus() {
        long paused = data.tools.getLong("focus-paused-ms", 0);
        long deadline = data.tools.getLong("focus-deadline", 0);
        long remaining = deadline - System.currentTimeMillis();
        boolean running = remaining > 0;
        boolean rest = "休息结束".equals(data.tools.getString("focus-title", ""));
        String state = paused > 0 ? "已暂停" : running ? (rest ? "休息中" : "专注中")
                : deadline > 0 ? (rest ? "休息结束" : "专注结束") : "专注";
        heading(mini && deadline > 0 && !running ? "已结束" : state);
        action(running ? "暂停" : paused > 0 ? "继续" : "开始",
                command(running ? "pause" : paused > 0 ? "resume" : "start"));
        long seconds = paused > 0 ? (paused + 999) / 1000 : deadline > 0 ? 0 : 1500;
        String time = String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
        int size = mini ? 27 : 32;
        RemoteViews hero = feature(time, "", size);
        visible(hero, R.id.desk_main, !running);
        visible(hero, R.id.desk_count, running);
        hero.setChronometerCountDown(R.id.desk_count, true);
        hero.setChronometer(R.id.desk_count, SystemClock.elapsedRealtime() + Math.max(remaining, 0), null, running);
        hero.setTextColor(R.id.desk_count, style.ink);
        hero.setTextViewTextSize(R.id.desk_count, TypedValue.COMPLEX_UNIT_DIP, size);
        if (height >= 126) {
            if (running || paused > 0) line("", "停止计时", command("stop"));
            else line("", "休息 5 分钟", command("rest"));
        }
    }

    private void reading() {
        action(mini ? "换" : "换一签", command("next"));
        JSONObject quote = ToolPages.quote(context, today, offset);
        String content = quote.optString("text", "留一点时间，听见自己。");
        int size = mini ? 14 : height < 115 ? 16 : 19;
        RemoteViews hero = feature(content, quote.optString("source"), size);
        hero.setInt(R.id.desk_main, "setMaxLines", Math.max(1, (height - 66) / (size + 5)));
    }

    private void weather() {
        heading(data.tools.getString("weather-city", "南京"));
        WeatherWidget artwork = data.weather();
        WeatherForecast f = artwork.forecast;
        if (f == null) {
            feature("点此获取天气","ECMWF IFS",mini ? 14 : 21);
            return;
        }
        boolean chart = width >= 250 && height >= 138;
        boolean tiny = width < 155;
        String snow = f.snowNotice();
        String current = degrees(f.now.temp) + " " + condition(f.now.code);
        visible(root,R.id.desk_icon,false);
        visible(root,R.id.desk_scene,false);
        RemoteViews weather = view(R.layout.desk_weather);
        weather.removeAllViews(R.id.weather_motion);
        for (android.graphics.Bitmap bitmap : artwork.frames) {
            RemoteViews frame = view(R.layout.desk_weather_icon);
            frame.setImageViewBitmap(R.id.weather_frame, bitmap);
            weather.addView(R.id.weather_motion,frame);
        }
        String detail = "体感 " + degrees(f.apparent) + "  ·  湿度 " + unit(f.now.humidity,"%");
        if (!snow.isEmpty()) detail = "降雪提醒  " + snow;
        if (tiny) {
            detail = snow.isEmpty() ? "体感 " + degrees(f.apparent) : "降雪提醒";
            if (width < 130) visible(weather,R.id.weather_motion,false);
        }
        text(weather,R.id.weather_temp,current,style.ink,mini ? 15 : 18);
        text(weather,R.id.weather_detail,detail,snow.isEmpty() ? style.muted : style.dark ? 0xffa6dbff : 0xff195b92,mini ? 11 : 12);
        visible(weather,R.id.weather_line,chart);
        if (chart) {
            int start = Math.floorMod(offset, (f.hours.size()+5)/6)*6;
            int count = Math.min(6,f.hours.size()-start);
            Hour first = f.hours.get(start);
            action(start == 0 ? f.now.time.format(STAMP) : date(first.time.toLocalDate()),open("WEATHER"));
            for (int button : new int[]{R.id.desk_prev,R.id.desk_next}) {
                boolean prev = button == R.id.desk_prev;
                visible(root,button,true);
                text(root,button,prev ? "‹" : "›",style.accent,23);
                root.setContentDescription(button,prev ? "前六小时" : "后六小时");
                root.setOnClickPendingIntent(button,command(prev ? "prev" : "next"));
            }
            weather.setImageViewBitmap(R.id.weather_line,artwork.plot(start,count,width-24,Math.min(86,(height-44)*6/10)));
            StringBuilder description = new StringBuilder();
            for (Hour h : f.hours.subList(start,start+count))
                description.append(h.label()).append(" ").append(degrees(h.temp)).append(" ");
            weather.setContentDescription(R.id.weather_line,description.toString());
        } else {
            String stamp = f.now.time.format(STAMP);
            action(mini ? stamp.substring(0,5) : stamp,open("WEATHER"));
            if (mini) text(root,R.id.desk_action,stamp.substring(0,5),style.accent,11);
        }
        add(weather);
    }

    private void news() {
        if (!mini) action("查看全部", open("NEWS"));
        JSONArray items = DesktopData.object(data.tools.getString("campus-news-cache", "")).optJSONArray("items");
        List<JSONObject> list = new ArrayList<>();
        if (items != null) for (int i = 0; i < items.length(); i++) {
            JSONObject row = items.optJSONObject(i);
            if (row != null && !row.optString("title").trim().isEmpty()) list.add(row);
        }
        list.sort(Comparator.comparing((JSONObject row) -> row.optString("published")).reversed());
        if (list.isEmpty()) empty("点此获取公告", "查看最近通知");
        for (int i = 0; i < Math.min(slots, list.size()); i++) {
            JSONObject row = list.get(i);
            String date = row.optString("published");
            line(date.length() >= 10 ? date.substring(5, 10).replace('-', '/') : "", row.optString("title"), null);
        }
    }

    private void mood() {
        action(mini ? "＋" : "记心情", open("ADD_MOOD"));
        if (unavailable()) return;
        LocalDate first = Course.monday(today);
        RemoteViews week = view(R.layout.desk_strip);
        int total = 0;
        for (int i = 0; i < 7; i++) {
            LocalDate date = first.plusDays(i);
            int count = data.day(date).optInt("mood");
            if (count > 0) {
                total++;
                week.setInt(CELLS[i], "setBackgroundResource", WidgetStyle.FOCUS[style.theme]);
            }
            text(week, CELLS[i], Course.DAYS[i].substring(1), count > 0 ? 0xffffffff : style.muted, mini ? 11 : 14);
            week.setContentDescription(CELLS[i], date.format(DATE) + " 记录 " + count + " 次");
            week.setOnClickPendingIntent(CELLS[i], open("DAY", date));
        }
        add(week);
        line("", "本周记录 " + total + " 天", open("MOOD"));
    }

    private void inbox() {
        if (mini) heading("收件箱");
        action("＋", open("DRAFT"));
        JSONArray drafts = DesktopData.array(data.tools.getString("inbox", "[]"));
        if (drafts.length() == 0) empty("随手记一条", "存到本机收件箱");
        else if (data.privateMode) empty(drafts.length() + " 条草稿", "点此查看");
        else for (int i = 0; i < Math.min(slots, drafts.length()); i++)
            line("·", drafts.optString(drafts.length() - 1 - i), null);
    }

    private void quick() {
        String[] labels = {"待办", "心情", "随笔", "日程", "草稿", "专注", "AI"};
        String[] pages = {"TASK", "ADD_MOOD", "NOTE", "SCHEDULE", "DRAFT", "FOCUS", "AI"};
        int columns = Math.min(7, Math.max(2, (width - 16) / 49));
        int rows = Math.min((labels.length + columns - 1) / columns, Math.max(1, (height - 10) / 40));
        int count = Math.min(labels.length, columns * rows);
        for (int r = 0; r < rows; r++) {
            RemoteViews row = view(R.layout.desk_strip);
            for (int i = 0; i < CELLS.length; i++) {
                int index = r * columns + i, cell = CELLS[i];
                boolean show = i < columns && index < count;
                visible(row, cell, show);
                if (!show) continue;
                boolean more = index == count - 1 && count < labels.length;
                text(row, cell, more ? "更多" : labels[index], style.accent, 14);
                row.setOnClickPendingIntent(cell, open(more ? "QUICK" : pages[index]));
            }
            add(row);
        }
    }
}
