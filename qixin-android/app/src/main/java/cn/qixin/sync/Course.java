package cn.qixin.sync;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class Course {
    static final String[] DAYS = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
    static final String[] PATTERNS = {"每周", "单周", "双周"};
    static final int[] LEADS = {-1, 0, 5, 10, 15, 30, 60};
    static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    final int day, parity, first, last, lead;
    final LocalTime start, end;
    final String title, room;

    Course(int day, LocalTime start, LocalTime end, String title, String room,
           int parity, int first, int last, int lead) {
        this.day = day;
        this.start = start;
        this.end = end;
        this.title = title.trim();
        this.room = room.trim();
        this.parity = parity;
        this.first = first;
        this.last = last;
        this.lead = lead;
        boolean validLead = false;
        for (int value : LEADS) if (value == lead) validLead = true;
        if (!validLead || day < 1 || day > 7 || parity < 0 || parity > 2 ||
                first < 1 || first > 99 || (last != 0 && (last < first || last > 99)) ||
                (first == last && !active(first)) || this.title.isEmpty() ||
                this.title.length() > 100 || this.room.length() > 100 ||
                !end.isAfter(start) || !start.equals(start.truncatedTo(ChronoUnit.MINUTES))
                || !end.equals(end.truncatedTo(ChronoUnit.MINUTES))) throw new IllegalArgumentException();
    }

    static LocalDate monday(LocalDate date) { return date.minusDays(date.getDayOfWeek().getValue() - 1); }

    static int week(LocalDate anchor, LocalDate date) {
        return 1 + (int) ChronoUnit.WEEKS.between(anchor, monday(date));
    }

    boolean active(int week) {
        return week >= first && (last == 0 || week <= last) &&
                (parity == 0 || (week % 2 == parity % 2));
    }

    LocalDateTime next(LocalDate anchor, LocalDateTime now) {
        int week = Math.max(first, week(anchor, now.toLocalDate()));
        LocalDateTime at = anchor.plusWeeks(week - 1).plusDays(day - 1).atTime(start);
        if (at.isBefore(now)) { at = at.plusWeeks(1); week++; }
        if (!active(week)) { at = at.plusWeeks(1); week++; }
        return active(week) ? at : null;
    }

    static String reminder(int lead) {
        return lead < 0 ? "不提醒" : lead == 0 ? "上课时" : "提前 " + lead + " 分钟";
    }

    String pattern() {
        return PATTERNS[parity] + (first == 1 && last == 0 ? "" :
                last == 0 ? " · 第" + first + "周起" : " · " + first + "–" + last + "周");
    }

    String time() { return start.format(CLOCK) + " – " + end.format(CLOCK); }

    String key() { return day + "/" + start + "/" + end + "/" + parity + "/" + first + "/" + last
            + "/" + title.length() + ":" + title + room; }

    JSONObject json() throws JSONException {
        return new JSONObject().put("day", day).put("start", start.toString()).put("end", end.toString())
                .put("title", title).put("room", room).put("parity", parity)
                .put("first", first).put("last", last).put("lead", lead);
    }

    static Course parse(JSONObject row) throws JSONException {
        return new Course(row.getInt("day"), LocalTime.parse(row.getString("start")),
                LocalTime.parse(row.getString("end")), row.getString("title"), row.optString("room"),
                row.optInt("parity", 0), row.optInt("first", 1), row.optInt("last", 0), row.optInt("lead", -1));
    }

    static List<Course> parseAll(JSONArray rows) throws JSONException {
        List<Course> courses = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) courses.add(parse(rows.getJSONObject(i)));
        return courses;
    }
}
