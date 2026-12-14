package cn.qixin.sync;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** A single snapshot shared by every size of one widget. */
final class WidgetSchedule {
    final LocalDate date, focusDate;
    final LocalDateTime now;
    final int week, index;
    final boolean today;
    final boolean[] occupied = new boolean[7];
    final List<List<Course>> days = new ArrayList<>();
    final List<Course> all, daily;
    final List<StudyItem> exams = new ArrayList<>();
    final List<Course> rows = new ArrayList<>();
    final Course focus;
    final String nextSelection;
    private final int automatic;

    WidgetSchedule(List<Course> all, LocalDate anchor, LocalDate date, LocalDateTime now,
                   String account, String selection) {
        this(all, anchor, date, now, account, selection, Collections.emptyList());
    }

    WidgetSchedule(List<Course> all, LocalDate anchor, LocalDate date, LocalDateTime now,
                   String account, String selection, List<StudyItem> study) {
        for (StudyItem item : study) {
            if (item.exam && !item.done && item.due.isAfter(now)) exams.add(item);
        }
        exams.sort(Comparator.comparing(item -> item.due));
        this.all = all;
        this.date = date;
        this.now = now;
        today = date.equals(now.toLocalDate());
        week = Course.week(anchor, date);
        for (int i = 0; i < 7; i++) days.add(new ArrayList<>());
        for (Course c : all) {
            if (!c.active(week)) continue;
            occupied[c.day - 1] = true;
            days.get(c.day - 1).add(c);
        }
        for (List<Course> lessons : days) lessons.sort(Comparator.comparing(c -> c.start));
        daily = days.get(date.getDayOfWeek().getValue() - 1);

        // Expire manual browsing when the date, account, schedule or class phase changes.
        int signature = account.hashCode();
        int first = 0;
        for (Course c : daily) {
            signature = 31 * signature + c.key().hashCode();
            signature = 31 * signature + (ended(c) ? 2 : inProgress(c) ? 1 : 0);
        }
        while (first < daily.size() && ended(daily.get(first))) first++;
        automatic = first;
        String prefix = now.toLocalDate() + "/" + date + "/" + signature + "/";
        int chosen = automatic;
        for (int i = 0; i < daily.size(); i++) {
            if ((prefix + i).equals(selection)) { chosen = i; break; }
        }
        index = chosen;
        // After the last class the default page previews the next school day.
        int pages = daily.size() + (automatic == daily.size() ? 1 : 0);
        int next = (index + 1) % pages;
        nextSelection = pages == 1 ? null : next == automatic ? "" : prefix + next;

        Course visible = index < daily.size() ? daily.get(index) : null;
        LocalDate target = date;
        if (today && visible == null) {
            LocalDateTime soonest = LocalDateTime.MAX;
            for (Course c : all) {
                LocalDateTime start = c.next(anchor, now);
                if (start != null && start.isBefore(soonest)) {
                    soonest = start;
                    visible = c;
                    target = start.toLocalDate();
                }
            }
        }
        focus = visible;
        focusDate = target;
        for (Course c : daily) if (c != focus || !date.equals(focusDate)) rows.add(c);
        rows.sort(Comparator.comparing(this::ended));
    }

    int weekPages(int slots) {
        int count = 0;
        for (List<Course> lessons : days) count = Math.max(count, lessons.size());
        return Math.max(1, (count + slots - 1) / slots);
    }

    boolean ended(Course c) { return today && !now.toLocalTime().isBefore(c.end); }
    boolean inProgress(Course c) { return today && !ended(c) && !now.toLocalTime().isBefore(c.start); }

    boolean current() {
        return focus != null && focusDate.equals(date) && inProgress(focus);
    }

    long countdownMillis() {
        if (!today || focus == null || !focusDate.equals(date) || ended(focus)) return 0;
        return Duration.between(now, date.atTime(current() ? focus.end : focus.start)).toMillis();
    }

    int percent() {
        if (!current()) return 0;
        long duration = Duration.between(focus.start, focus.end).getSeconds();
        long elapsed = Duration.between(focus.start, now.toLocalTime()).getSeconds();
        return (int) (100 * elapsed / duration);
    }

    String status() {
        if (index == daily.size()) return today ? (daily.isEmpty() ? "今日无课" : "今日已结束") : "无课";
        if (!today) return daily.size() == 1 ? "共 1 节" : "";
        if (ended(focus)) return "已结束";
        if (inProgress(focus)) return "上课中";
        return index == automatic ? "下一节" : "待上课";
    }
}
