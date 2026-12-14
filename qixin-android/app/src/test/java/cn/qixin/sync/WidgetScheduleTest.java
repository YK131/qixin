package cn.qixin.sync;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** JVM regression checks. Run with the Android platform jar on the classpath. */
public final class WidgetScheduleTest {
    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 14);
    private static final Course EARLY = course(1, 8, 0);
    private static final Course LATE = course(1, 14, 0);
    private static final Course ODD = course(2, 10, 1);
    private static final List<Course> ALL = Arrays.asList(LATE, ODD, EARLY);

    private static Course course(int day, int hour, int parity) {
        return new Course(day, LocalTime.of(hour, 0), LocalTime.of(hour + 1, 0),
                "课程 " + hour, "教室", parity, 1, 2, -1);
    }

    private static WidgetSchedule at(int hour, String selection) {
        return new WidgetSchedule(ALL, MONDAY, MONDAY, MONDAY.atTime(hour, 0), "local", selection);
    }

    private static void check(boolean ok, String description) {
        if (!ok) throw new AssertionError(description);
    }

    public static void main(String[] args) {
        WidgetSchedule morning = at(7, "");
        check(morning.focus == EARLY && morning.status().equals("下一节"), "chronological first class");
        WidgetSchedule manual = at(7, morning.nextSelection);
        check(manual.focus == LATE && manual.status().equals("待上课"), "browse second class");
        check(at(7, manual.nextSelection).focus == EARLY, "wrap to automatic selection");
        check(at(8, morning.nextSelection).status().equals("上课中"), "reset at start");
        check(at(9, "").focus == LATE && at(9, "").ended(EARLY), "end is exclusive");
        check(at(9, at(9, "").nextSelection).status().equals("已结束"), "review ended class");
        WidgetSchedule evening = at(15, "");
        check(evening.focus == ODD && evening.focusDate.equals(MONDAY.plusDays(1)), "next day target");
        check(evening.rows.size() == 2 && at(15, evening.nextSelection).focus == EARLY, "review after school");
        check(new WidgetSchedule(ALL, MONDAY, MONDAY, MONDAY.atTime(7, 0), "account",
                morning.nextSelection).focus == EARLY, "selection isolated by account");
        WidgetSchedule nextWeek = new WidgetSchedule(ALL, MONDAY, MONDAY.plusWeeks(1),
                MONDAY.atTime(7, 0), "local", morning.nextSelection);
        check(nextWeek.focus == EARLY && !nextWeek.occupied[1], "week parity and date isolation");
        WidgetSchedule nextDay = new WidgetSchedule(ALL, MONDAY, MONDAY,
                MONDAY.plusDays(1).atTime(7, 0), "local", morning.nextSelection);
        check(nextDay.focus == EARLY, "ignore stale selection after midnight");
        WidgetSchedule single = new WidgetSchedule(Collections.singletonList(EARLY), MONDAY, MONDAY,
                MONDAY.atTime(15, 0), "local", "");
        check(single.focusDate.equals(MONDAY.plusWeeks(1)) && single.rows.contains(EARLY),
                "same recurring course is still listed today");
        WidgetSchedule last = new WidgetSchedule(ALL, MONDAY, MONDAY.plusWeeks(1),
                MONDAY.plusWeeks(1).atTime(15, 0), "local", "");
        check(last.focus == null && last.nextSelection != null, "final class of term remains browsable");
        WidgetSchedule empty = new WidgetSchedule(Collections.emptyList(), MONDAY, MONDAY,
                MONDAY.atStartOfDay(), "local", "");
        check(empty.focus == null && empty.nextSelection == null && empty.rows.isEmpty(), "empty timetable");
        check(morning.countdownMillis() == 3600000, "countdown until class");
        WidgetSchedule halfway = new WidgetSchedule(ALL, MONDAY, MONDAY, MONDAY.atTime(8, 30), "local", "");
        check(halfway.current() && halfway.percent() == 50 && halfway.countdownMillis() == 1800000,
                "elapsed progress and remaining time");
        check(evening.countdownMillis() == 0 && nextWeek.countdownMillis() == 0, "never count down a past slot");

        Course changed = EARLY.change(1, new Course.Move(9, LocalTime.of(10, 0), LocalTime.of(12, 0), "新教室"))
                .change(2, null);
        List<Course> projected = Course.effective(Collections.singletonList(changed));
        check(projected.size() == 2 && changed.next(MONDAY, MONDAY.atStartOfDay()) == null,
                "suppress original slots including cancelled last week");
        Course moved = projected.get(1);
        check(moved.original == changed && moved.originalWeek == 1 && moved.active(2)
                && !moved.active(3) && moved.day == 3 && moved.room.equals("新教室"), "cross-week class");
        check(moved.next(MONDAY, MONDAY.atStartOfDay()).equals(MONDAY.plusDays(9).atTime(10, 0)),
                "rescheduled date used by reminders");
        check(moved.next(MONDAY, MONDAY.plusDays(9).atTime(10, 1)) == null, "never repeat a moved class");
        check(changed.restore(2).active(2) && !changed.restore(2).active(1), "restore only one change");
        Course shifted = ODD.change(1, new Course.Move(-1, LocalTime.NOON, LocalTime.of(13, 0), ""));
        Course sunday = Course.effective(Collections.singletonList(shifted)).get(1);
        check(sunday.day == 7 && sunday.active(0) && !sunday.active(1), "one-off before term");
        check(sunday.next(MONDAY, MONDAY.atStartOfDay()) == null, "past pre-term move expires");
        Course unlimited = new Course(1, LocalTime.NOON, LocalTime.of(14, 0), "双周", "", 2, 1, 0, 5);
        check(unlimited.change(2, null).change(4, null).next(MONDAY, MONDAY.atStartOfDay())
                .equals(MONDAY.plusWeeks(5).atTime(12, 0)), "consecutive cancellations on even weeks");
        check(morning.days.size() == 7 && morning.days.get(0).equals(Arrays.asList(EARLY, LATE))
                && morning.days.get(1).equals(Collections.singletonList(ODD)), "seven sorted day columns");
        check(morning.weekPages(1) == 2 && morning.weekPages(2) == 1 && empty.weekPages(1) == 1,
                "week paging based on busiest day");
        WidgetSchedule adjusted = new WidgetSchedule(projected, MONDAY, MONDAY.plusWeeks(1),
                MONDAY.atTime(7, 0), "local", "");
        check(adjusted.days.get(0).isEmpty() && adjusted.days.get(2).get(0) == moved,
                "week includes moved lesson only on target day");
        StudyItem early = new StudyItem("a", true, "物理", "", MONDAY.atTime(9, 30), "", "", "", false);
        StudyItem later = new StudyItem("b", true, "数学", "", MONDAY.plusDays(2).atTime(14, 0), "", "", "", false);
        StudyItem homework = new StudyItem("c", false, "习题", "", MONDAY.atTime(8, 0), "", "", "", false);
        StudyItem complete = new StudyItem("d", true, "英语", "", MONDAY.atTime(8, 30), "", "", "", true);
        List<StudyItem> study = Arrays.asList(later, early, homework, complete);
        WidgetSchedule before = new WidgetSchedule(ALL, MONDAY, MONDAY.plusWeeks(1),
                MONDAY.atTime(7, 0), "local", "", study);
        check(before.exams.equals(Arrays.asList(early, later)), "exams independent of selected week and sorted");
        WidgetSchedule after = new WidgetSchedule(ALL, MONDAY, MONDAY, early.due, "local", "", study);
        check(after.exams.equals(Collections.singletonList(later)), "advance at exam start");
        check(new WidgetSchedule(ALL, MONDAY, MONDAY, later.due, "local", "", study).exams.isEmpty(),
                "expired exams never displayed");
        System.out.println("WidgetSchedule checks passed");
    }
}
