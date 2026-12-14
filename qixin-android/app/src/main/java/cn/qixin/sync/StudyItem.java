package cn.qixin.sync;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

final class StudyItem {
    final String id, title, course, room, seat, notes;
    final boolean exam, done;
    final LocalDateTime due;

    StudyItem(String id, boolean exam, String title, String course, LocalDateTime due, String room,
              String seat, String notes, boolean done) {
        this.id = id;
        this.exam = exam;
        this.title = title.trim();
        this.course = course.trim();
        this.due = due.truncatedTo(ChronoUnit.MINUTES);
        this.room = room.trim();
        this.seat = seat.trim();
        this.notes = notes.trim();
        this.done = done;
        if (id.isEmpty() || this.title.isEmpty() || this.title.length() > 100 || this.course.length() > 100 ||
                this.room.length() > 100 || this.seat.length() > 40 || this.notes.length() > 2000)
            throw new IllegalArgumentException();
    }

    StudyItem toggle() {
        return new StudyItem(id, exam, title, course, due, room, seat, notes, !done);
    }

    String state(LocalDateTime now) {
        if (done) return "已完成";
        if (due.isBefore(now.truncatedTo(ChronoUnit.MINUTES))) return exam ? "已开考" : "已逾期";
        long days = ChronoUnit.DAYS.between(now.toLocalDate(), due.toLocalDate());
        return days == 0 ? "今天" : days == 1 ? "明天" : "还有 " + days + " 天";
    }

    static void sort(List<StudyItem> items) {
        items.sort(Comparator.comparing((StudyItem item) -> item.done).thenComparing(item -> item.due));
    }

    static JSONArray json(List<StudyItem> items) throws JSONException {
        JSONArray rows = new JSONArray();
        for (StudyItem i : items) rows.put(new JSONObject().put("id", i.id).put("exam", i.exam)
                .put("title", i.title).put("course", i.course).put("due", i.due.toString())
                .put("room", i.room).put("seat", i.seat).put("notes", i.notes).put("done", i.done));
        return rows;
    }

    static List<StudyItem> parse(JSONArray rows) throws JSONException {
        List<StudyItem> items = new ArrayList<>();
        HashSet<String> ids = new HashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject r = rows.getJSONObject(i);
            String id = r.getString("id");
            if (!ids.add(id)) throw new JSONException("Duplicate study item");
            items.add(new StudyItem(id, r.getBoolean("exam"), r.getString("title"), r.getString("course"),
                    LocalDateTime.parse(r.getString("due")), r.getString("room"), r.getString("seat"),
                    r.getString("notes"), r.getBoolean("done")));
        }
        sort(items);
        return items;
    }
}
