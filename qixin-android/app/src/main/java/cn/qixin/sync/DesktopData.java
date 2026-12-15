package cn.qixin.sync;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Only the fields used on the home screen leave the in-memory record list. */
final class DesktopData {
    final SharedPreferences tools, state;
    final LocalDateTime now;
    final LocalDate today;
    final Appearance look;
    final boolean privateMode;
    final List<StudyItem> study = new ArrayList<>();
    JSONObject days;
    final boolean signedIn;
    boolean synced;

    void preview(Iterable<JSONObject> records) {
        days = summarize(records, today, privateMode);
        synced = true;
    }
    private final Context context;
    private WidgetSchedule schedule;
    private WeatherWidget weather;

    WeatherWidget weather() {
        if (weather == null) weather = new WeatherWidget(WeatherForecast.cached(tools),look);
        return weather;
    }

    static SharedPreferences state(Context context) {
        return context.getSharedPreferences("qixin-desktop", Context.MODE_PRIVATE);
    }

    static SharedPreferences tools(Context context) {
        return context.getSharedPreferences("qixin-tools", Context.MODE_PRIVATE);
    }

    static JSONArray array(String source) {
        try { return new JSONArray(source); }
        catch (JSONException invalid) { return new JSONArray(); }
    }

    static JSONObject object(String source) {
        try { return new JSONObject(source); }
        catch (JSONException invalid) { return new JSONObject(); }
    }

    static void clear(Context context) {
        state(context).edit().remove("owner").remove("days").remove("snapshot-day").apply();
    }

    static void sync(MainActivity app) {
        if (!app.signedIn() || !DesktopWidget.needsRecords(app)) {
            clear(app);
            return;
        }
        SharedPreferences store = state(app);
        LocalDate today = LocalDate.now();
        String days = summarize(app.records().values(), today, store.getBoolean("private", false)).toString();
        store.edit().putString("owner", CourseStore.activeScope(app)).putString("days", days)
                .putLong("snapshot-day", today.toEpochDay()).apply();
        DesktopWidget.refreshRecords(app);
    }

    static JSONObject summarize(Iterable<JSONObject> records, LocalDate today, boolean hide) {
        JSONObject days = new JSONObject();
        LocalDate first = today.minusDays(31), last = today.plusDays(62);
        for (JSONObject record : records) {
            JSONObject data = record.optJSONObject("data");
            String kind = record.optString("kind");
            if (data == null || "note".equals(kind)) continue;
            LocalDate date;
            try { date = LocalDate.parse(data.optString("local_date")); }
            catch (java.time.DateTimeException badDate) { continue; }
            if (date.isBefore(first) || date.isAfter(last)) continue;
            try {
                String key = date.toString();
                JSONObject day = days.optJSONObject(key);
                if (day == null) days.put(key, day = new JSONObject());
                boolean task = "task".equals(kind);
                boolean done = task && data.optInt("done") == 1;
                day.put(kind, day.optInt(kind) + 1);
                if (done) day.put("done", day.optInt("done") + 1);
                if (done || date.isBefore(today) || date.isAfter(today.plusDays(14))
                        || (!task && !"schedule".equals(kind))) continue;
                String list = task ? "tasks" : "events";
                JSONArray items = day.optJSONArray(list);
                if (items == null) day.put(list, items = new JSONArray());
                String title = hide ? (task ? "待办" : "日程") : data.optString("title").trim();
                JSONObject row = new JSONObject().put("title", title.substring(0, Math.min(60, title.length())));
                if (!task) row.put("time", data.optString("start_time").trim());
                if (items.length() < 12) items.put(row);
                else if (!task) {
                    // Keep the earliest events even if cloud records arrive out of order.
                    int latest = 0;
                    for (int i = 1; i < items.length(); i++)
                        if (items.getJSONObject(i).optString("time").compareTo(items.getJSONObject(latest).optString("time")) > 0) latest = i;
                    if (row.optString("time").compareTo(items.getJSONObject(latest).optString("time")) < 0)
                        items.put(latest, row);
                }
            } catch (JSONException invalid) { /* Skip a malformed entry. */ }
        }
        return days;
    }

    DesktopData(Context context) {
        this.context = context;
        look = new Appearance(context);
        now = LocalDateTime.now();
        today = now.toLocalDate();
        state = state(context);
        tools = tools(context);
        privateMode = state.getBoolean("private", false);
        String scope = CourseStore.activeScope(context);
        signedIn = !CourseStore.isLocal(context);
        synced = signedIn && scope.equals(state.getString("owner", ""));
        if (!synced && state.contains("owner")) clear(context);
        days = synced ? object(state.getString("days", "")) : new JSONObject();
        try { study.addAll(CourseStore.study(CourseStore.active(context))); }
        catch (RuntimeException | JSONException invalid) { /* Other widgets can still render. */ }
    }

    WidgetSchedule timetable() {
        if (schedule == null) {
            SharedPreferences prefs = CourseStore.active(context);
            List<Course> courses = new ArrayList<>();
            try { courses = Course.effective(CourseStore.read(prefs)); }
            catch (RuntimeException | JSONException invalid) { /* Keep the clock visible. */ }
            schedule = new WidgetSchedule(courses, CourseStore.anchor(prefs), today, now,
                    CourseStore.activeScope(context), "");
        }
        return schedule;
    }

    JSONObject day(LocalDate date) {
        JSONObject value = days.optJSONObject(date.toString());
        return value == null ? new JSONObject() : value;
    }

    static final class Event {
        final LocalDateTime start;
        final String title, time;
        Event(LocalDate date, JSONObject row) {
            String value = row.optString("time");
            LocalTime clock = value.isEmpty() ? LocalTime.MAX : LocalTime.parse(value);
            start = date.atTime(clock);
            title = row.optString("title");
            time = value.isEmpty() ? "全天" : clock.format(Course.CLOCK);
        }
    }

    List<Event> agenda() {
        List<Event> events = new ArrayList<>();
        for (int i = 0; i <= 14; i++) {
            LocalDate date = today.plusDays(i);
            JSONArray rows = day(date).optJSONArray("events");
            if (rows == null) continue;
            for (int j = 0; j < rows.length(); j++) {
                try {
                    Event event = new Event(date, rows.getJSONObject(j));
                    if (!event.start.isBefore(now.withSecond(0).withNano(0))) events.add(event);
                } catch (JSONException | java.time.DateTimeException invalid) { /* Skip invalid times. */ }
            }
        }
        events.sort(Comparator.comparing(event -> event.start));
        return events;
    }

    LocalDateTime nextUpdate() {
        LocalDateTime next = today.plusDays(1).atStartOfDay();
        for (Event event : agenda()) {
            LocalDateTime at = event.start.plusMinutes(1);
            if (at.isBefore(next)) next = at;
        }
        for (StudyItem item : study) {
            if (item.done) continue;
            LocalDateTime at = item.exam ? item.due : item.due.plusMinutes(1);
            if (at.isAfter(now) && at.isBefore(next)) next = at;
        }
        WidgetSchedule page = timetable();
        if (page.focus != null && today.equals(page.focusDate)) {
            LocalDateTime at = today.atTime(page.current() ? page.focus.end : page.focus.start);
            if (at.isAfter(now) && at.isBefore(next)) next = at;
        }
        return next;
    }
}
