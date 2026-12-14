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
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Locale;

final class Course {
    static final String[] DAYS = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
    static final String[] PATTERNS = {"每周", "单周", "双周"};
    static final int[] LEADS = {-1, 0, 5, 10, 15, 30, 60};
    static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    final int day, parity, first, last, lead;
    final LocalTime start, end;
    final String title, room;

    // Only a projected, one-off class refers back to its editable series.
    final Course original;
    final int originalWeek;

    // Keyed by the original teaching week. A null value cancels that occurrence.
    final Map<Integer, Move> changes;

    static final class Move {
        final int dayOffset;
        final LocalTime start, end;
        final String room;

        Move(int dayOffset, LocalTime start, LocalTime end, String room) {
            this.dayOffset = dayOffset;
            this.start = start;
            this.end = end;
            this.room = room.trim();
            if (dayOffset < -3660000 || dayOffset > 3660000 || !validSlot(start, end, this.room))
                throw new IllegalArgumentException();
        }
    }

    private static boolean validSlot(LocalTime start, LocalTime end, String room) {
        return room.length() <= 100 && end.isAfter(start) && start.equals(start.truncatedTo(ChronoUnit.MINUTES))
                && end.equals(end.truncatedTo(ChronoUnit.MINUTES));
    }

    Course(int day, LocalTime start, LocalTime end, String title, String room,
           int parity, int first, int last, int lead) {
        this(day, start, end, title, room, parity, first, last, lead, Collections.emptyMap());
    }

    private Course(int day, LocalTime start, LocalTime end, String title, String room,
                   int parity, int first, int last, int lead, Map<Integer, Move> changes) {
        original = null;
        originalWeek = 0;
        this.changes = Collections.unmodifiableMap(changes);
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
                (first == last && !scheduled(first)) || this.title.isEmpty() ||
                this.title.length() > 100 || !validSlot(start, end, this.room)) throw new IllegalArgumentException();
        for (int week : changes.keySet())
            if (!scheduled(week) || week > 523000) throw new IllegalArgumentException();
    }

    private Course(Course series, int week, Move move) {
        original = series;
        originalWeek = week;
        changes = Collections.emptyMap();
        title = series.title;
        lead = series.lead;
        day = Math.floorMod(move.dayOffset, 7) + 1;
        first = last = Math.floorDiv(move.dayOffset, 7) + 1;
        parity = 0;
        start = move.start;
        end = move.end;
        room = move.room;
    }

    // Project once at the read boundary. Store only the original series with its exceptions.
    static List<Course> effective(List<Course> series) {
        List<Course> lessons = new ArrayList<>(series);
        for (Course c : series) {
            for (Map.Entry<Integer, Move> edit : c.changes.entrySet()) {
                if (edit.getValue() != null) lessons.add(new Course(c, edit.getKey(), edit.getValue()));
            }
        }
        lessons.sort(Comparator.comparingInt((Course c) -> c.day).thenComparing(c -> c.start));
        return lessons;
    }

    Course withChanges(Map<Integer, Move> edits) {
        return new Course(day, start, end, title, room, parity, first, last, lead, new TreeMap<>(edits));
    }

    Course change(int week, Move move) {
        Map<Integer, Move> edits = new TreeMap<>(changes);
        edits.put(week, move);
        return withChanges(edits);
    }

    Course restore(int week) {
        Map<Integer, Move> edits = new TreeMap<>(changes);
        edits.remove(week);
        return withChanges(edits);
    }

    LocalDate originalDate(LocalDate anchor, int week) {
        return anchor.plusWeeks(week - 1L).plusDays(day - 1);
    }

    static LocalDate monday(LocalDate date) { return date.minusDays(date.getDayOfWeek().getValue() - 1); }

    static int week(LocalDate anchor, LocalDate date) {
        return 1 + (int) ChronoUnit.WEEKS.between(anchor, monday(date));
    }

    boolean active(int week) {
        return scheduled(week) && !changes.containsKey(week);
    }

    LocalDateTime next(LocalDate anchor, LocalDateTime now) {
        if (original != null) {
            // The week before term is numbered 0, also the open-ended series sentinel.
            LocalDateTime only = originalDate(anchor, first).atTime(start);
            return only.isBefore(now) ? null : only;
        }
        int week = Math.max(first, week(anchor, now.toLocalDate()));
        if (originalDate(anchor, week).atTime(start).isBefore(now)) week++;
        while (last == 0 || week <= last) {
            if (active(week)) return originalDate(anchor, week).atTime(start);
            week++;
        }
        return null;
    }

    private boolean scheduled(int week) {
        if (original != null) return week == first;
        return week >= first && (last == 0 || week <= last) &&
                (parity == 0 || (week % 2 == parity % 2));
    }

    static String reminder(int lead) {
        return lead < 0 ? "不提醒" : lead == 0 ? "上课时" : "提前 " + lead + " 分钟";
    }

    String pattern() {
        if (original != null) return "调课 · 原第" + originalWeek + "周" + DAYS[original.day - 1];
        return PATTERNS[parity] + (first == 1 && last == 0 ? "" :
                last == 0 ? " · 第" + first + "周起" : " · " + first + "–" + last + "周");
    }

    String time() { return start.format(CLOCK) + " – " + end.format(CLOCK); }

    String key() { return day + "/" + start + "/" + end + "/" + parity + "/" + first + "/" + last
            + "/" + title.length() + ":" + title + room; }

    JSONObject json() throws JSONException {
        if (original != null) throw new IllegalStateException("Save the series, not its occurrence");
        JSONObject row = new JSONObject().put("day", day).put("start", start.toString()).put("end", end.toString())
                .put("title", title).put("room", room).put("parity", parity)
                .put("first", first).put("last", last).put("lead", lead);
        if (!changes.isEmpty()) {
            JSONArray edits = new JSONArray();
            for (Map.Entry<Integer, Move> entry : changes.entrySet()) {
                JSONObject edit = new JSONObject().put("week", entry.getKey());
                Move move = entry.getValue();
                if (move == null) edit.put("cancelled", true);
                else edit.put("offset", move.dayOffset).put("start", move.start.toString())
                        .put("end", move.end.toString()).put("room", move.room);
                edits.put(edit);
            }
            row.put("changes", edits);
        }
        return row;
    }

    static Course parse(JSONObject row) throws JSONException {
        Course course = new Course(row.getInt("day"), LocalTime.parse(row.getString("start")),
                LocalTime.parse(row.getString("end")), row.getString("title"), row.optString("room"),
                row.optInt("parity", 0), row.optInt("first", 1), row.optInt("last", 0), row.optInt("lead", -1));
        if (!row.has("changes")) return course;
        JSONArray edits = row.getJSONArray("changes");
        Map<Integer, Move> changes = new TreeMap<>();
        for (int i = 0; i < edits.length(); i++) {
            JSONObject edit = edits.getJSONObject(i);
            int week = edit.getInt("week");
            if (changes.containsKey(week)) throw new JSONException("Duplicate teaching week");
            changes.put(week, edit.optBoolean("cancelled") ? null : new Move(edit.getInt("offset"),
                    LocalTime.parse(edit.getString("start")), LocalTime.parse(edit.getString("end")),
                    edit.getString("room")));
        }
        return course.withChanges(changes);
    }

    static List<Course> parseAll(JSONArray rows) throws JSONException {
        List<Course> courses = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) courses.add(parse(rows.getJSONObject(i)));
        return courses;
    }
}
