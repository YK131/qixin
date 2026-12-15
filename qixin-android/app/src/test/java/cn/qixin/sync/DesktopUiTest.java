package cn.qixin.sync;

import android.app.Application;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import android.widget.TextView;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;
import static cn.qixin.sync.DesktopWidget.Kind.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers="zh-rCN-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class DesktopUiTest {
    final Application app = RuntimeEnvironment.getApplication();
    android.app.Activity host;
    final LocalDate today = LocalDate.now();

    JSONObject row(String kind, String title, int days, String time) throws Exception {
        return new JSONObject().put("kind", kind).put("data", new JSONObject()
                .put("title", title).put("local_date", today.plusDays(days).toString()).put("start_time", time));
    }

    List<JSONObject> records() throws Exception {
        JSONObject done = row("task", "已做完的事情", 0, "");
        done.getJSONObject("data").put("done", 1);
        return Arrays.asList(row("task", "整理高数复习笔记", 0, ""), done,
                row("task", "归还图书馆的书", 0, ""), row("task", "和小组确认汇报分工", 0, ""),
                row("mood", "私密心情", 0, ""), row("mood", "", -1, ""), row("note", "私密随笔", 1, ""),
                row("schedule", "英语口语练习", 2, "09:00"), row("schedule", "实验室组会", 1, "14:30"),
                row("schedule", "提交选课申请", 0, ""));
    }

    DesktopData seed() throws Exception {
        CourseStore store = new CourseStore(app, "test", "user");
        Course course = new Course(today.getDayOfWeek().getValue(), LocalTime.of(18, 0),
                LocalTime.of(19, 30), "高等数学", "教学楼 201", 0, 1, 0, -1);
        StudyItem exam = new StudyItem("1",true,"大学英语","",today.plusDays(5).atTime(9,0),"教三 201","","",false);
        StudyItem work = new StudyItem("2",false,"线性代数习题","",today.plusDays(1).atTime(21,30),"","","",false);
        StudyItem past = new StudyItem("3",true,"过去考试","",today.minusDays(2).atTime(8,0),"","","",false);
        assertTrue(store.save(Course.monday(today), Arrays.asList(course), Arrays.asList(exam, work, past)));
        DesktopData.state(app).edit().putString("owner",store.scope)
                .putString("days",DesktopData.summarize(records(),today,false).toString()).apply();
        DesktopData.tools(app).edit().putString("weather-now", "晴 · 12 °C")
                .putString("weather-time",today + " 11:30").putString("inbox","['预约自习室','取快递']")
                .putString("campus-news-cache","{items:[{published:'2026-12-11',title:'关于期末考试安排的通知'},"
                        + "{published:'2026-12-14',title:'图书馆延长开放时间公告'}]}").apply();
        return new DesktopData(app);
    }

    View card(DesktopData data, DesktopWidget.Kind kind, int id, int width, int height) {
        RemoteViews layout = new DesktopCard(app, data, kind, id, width, height).render();
        View v = layout.apply(app, new FrameLayout(app));
        if (host != null) host.setContentView(v);
        v.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        v.layout(0,0,width,height);
        assertTrue(v.hasOnClickListeners());
        assertTrue(((ViewGroup)v.findViewById(R.id.desk_body)).getChildCount() > 0);
        return v;
    }

    String text(View v) {
        if (v.getVisibility() != View.VISIBLE) return "";
        if (v instanceof TextView) return ((TextView) v).getText().toString();
        StringBuilder s = new StringBuilder();
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup)v;
            for (int i=0; i<g.getChildCount(); i++) s.append(text(g.getChildAt(i))).append(' ');
        }
        return s.toString();
    }

    @Test public void snapshots() throws Exception {
        host=Robolectric.buildActivity(android.app.Activity.class).setup().get();
        DesktopData data = seed();
        for (DesktopWidget.Kind kind : DesktopWidget.Kind.values()) {
            int h = kind==MONTH ? 264 : kind==QUICK ? 60 : 144;
            int w = kind==MONTH ? 220 : 110;
            int small = kind==MONTH ? 182 : kind==QUICK ? 48 : 96;
            data.look.mode=1; data.look.theme=0; data.look.palette(app);
            View full = card(data, kind, 11, 330, h);
            if (kind == TODAY) assertTrue(((TextView)full.findViewById(R.id.desk_clock)).length() > 0);
            save(full, "wide-" + kind);
            save(card(data,kind,11,w,small),"mini-" + kind);
            data.look.mode=2; data.look.theme=2; data.look.palette(app);
            save(card(data,kind,11,330,h),"dark-" + kind);
        }
        assertTrue(text(card(data,EXAMS,11,300,140)).contains("大学英语"));
        assertFalse(text(card(data,EXAMS,11,300,140)).contains("过去考试"));
        assertTrue(text(card(data,TASKS,11,300,140)).contains("1/4"));
        assertTrue(text(card(data,NEWS,11,300,140)).contains("图书馆延长"));
        assertTrue(text(card(data,AGENDA,11,300,140)).contains("组会"));
    }

    private void save(View view, String name) throws Exception {
        if (!Boolean.getBoolean("desktop.screenshots")) return;
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(view.getWidth(),view.getHeight(),
                android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas=new android.graphics.Canvas(bitmap);
        canvas.drawColor(0xff71998c);
        view.draw(canvas);
        try (java.io.FileOutputStream out=new java.io.FileOutputStream("d17-"+name+".png")) {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
        }
    }

    @Test @Config(sdk=26) @GraphicsMode(GraphicsMode.Mode.LEGACY)
    public void legacy() {
        DesktopData data = new DesktopData(app);
        for (DesktopWidget.Kind kind : DesktopWidget.Kind.values()) card(data, kind, 12, 268, kind==MONTH ? 250 : 110);
    }

    @Test public void accountAndPrivacy() throws Exception {
        DesktopData data = seed();
        assertEquals(3,data.agenda().size());
        assertEquals("提交选课申请",data.agenda().get(0).title);
        assertFalse(data.days.toString().contains("私密"));
        assertFalse(DesktopData.summarize(records(), today, true).toString().contains("组会"));
        DesktopData.state(app).edit().putBoolean("private", true).apply();
        data = new DesktopData(app);
        assertFalse(text(card(data, INBOX, 11, 320, 140)).contains("快递"));
        assertFalse(text(card(data, TASKS, 11, 320, 140)).contains("高数"));
        assertFalse(text(card(data, EXAMS, 11, 320, 140)).contains("教三"));
        new CourseStore(app,"test","other");
        assertFalse(new DesktopData(app).synced);
        assertFalse(DesktopData.state(app).contains("days"));
        new CourseStore(app,"","");
        assertFalse(new DesktopData(app).signedIn);
    }

    @Test public void timer() {
        FocusTimer.command(app,"start");
        long due = DesktopData.tools(app).getLong("focus-deadline",0);
        assertTrue(due>System.currentTimeMillis());
        FocusTimer.command(app,"rest");
        assertEquals(due,DesktopData.tools(app).getLong("focus-deadline",0));
        View clock = card(new DesktopData(app),FOCUS,22,140,140);
        assertEquals(View.VISIBLE,clock.findViewById(R.id.desk_count).getVisibility());
        FocusTimer.command(app,"pause");
        assertTrue(DesktopData.tools(app).getLong("focus-paused-ms",0)>0);
        FocusTimer.command(app,"resume");
        assertEquals(0,DesktopData.tools(app).getLong("focus-paused-ms",0));
        FocusTimer.command(app,"stop");
        assertEquals(0,DesktopData.tools(app).getLong("focus-deadline",0));
        FocusTimer.command(app,"rest");
        assertEquals("休息结束",DesktopData.tools(app).getString("focus-title",""));
    }

    @Test public void independentDates() {
        Shadows.shadowOf(AppWidgetManager.getInstance(app)).bindAppWidgetId(11,new ComponentName(app,MONTH.provider));
        DesktopData data = new DesktopData(app);
        View month = card(data,MONTH,11,340,250);
        month.findViewById(R.id.desk_next).performClick();
        List<Intent> sent = Shadows.shadowOf(app).getBroadcastIntents();
        DesktopWidget.Month receiver = new DesktopWidget.Month();
        receiver.onReceive(app,sent.get(sent.size()-1));
        assertEquals(1,DesktopWidget.offset(data.state,11,today));
        assertEquals(0,DesktopWidget.offset(data.state,12,today));
        assertEquals(0,DesktopWidget.offset(data.state,11,today.plusDays(1)));
        receiver.onDeleted(app,new int[]{11});
        assertEquals(0,DesktopWidget.offset(data.state,11,today));
    }

    @Test public void calendarDateLinks() {
        View calendar = card(new DesktopData(app),MONTH,11,220,182);
        TextView title = calendar.findViewById(R.id.desk_heading);
        assertEquals(0, title.getLayout().getEllipsisCount(0));
        ViewGroup rows = calendar.findViewById(R.id.desk_body);
        int dates = 0;
        for (int i=1; i<rows.getChildCount(); i++) {
            ViewGroup row=(ViewGroup)rows.getChildAt(i);
            for (int j=0; j<row.getChildCount(); j++) {
                View cell=row.getChildAt(j);
                if (!cell.hasOnClickListeners()) continue;
                cell.performClick();
                Intent click=Shadows.shadowOf(app).getNextStartedActivity();
                assertEquals("DAY",click.getStringExtra("page"));
                assertEquals(today.withDayOfMonth(++dates).toEpochDay(),click.getLongExtra("date", -1));
            }
        }
        assertEquals(today.lengthOfMonth(),dates);
    }

    @Test public void separateQuotes() {
        Shadows.shadowOf(AppWidgetManager.getInstance(app)).bindAppWidgetId(14,new ComponentName(app,READING.provider));
        DesktopData data = new DesktopData(app);
        View original=card(data,READING,14,300,160);
        original.findViewById(R.id.desk_action).performClick();
        List<Intent> sent=Shadows.shadowOf(app).getBroadcastIntents();
        new DesktopWidget.Reading().onReceive(app,sent.get(sent.size()-1));
        View changed=card(data,READING,14,300,160);
        assertNotEquals(text(original),text(changed));
        assertEquals(text(original),text(card(data,READING,15,300,160)));
        changed.performClick();
        assertEquals(1,Shadows.shadowOf(app).getNextStartedActivity().getIntExtra("offset",0));
    }

    @Test public void links() {
        DesktopData data = new DesktopData(app);
        View card = card(data,HOMEWORK,1,310,124);
        card.findViewById(R.id.desk_action).performClick();
        Intent intent = Shadows.shadowOf(app).getNextStartedActivity();
        assertEquals("ADD_WORK",intent.getStringExtra("page"));
        MainActivity main = Robolectric.buildActivity(MainActivity.class,intent).setup().get();
        assertTrue(org.robolectric.shadows.ShadowDialog.getLatestDialog().isShowing());
        org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss();
        View quick = card(data,QUICK,22,360,60);
        quick.findViewById(R.id.desk_c5).performClick();
        Intent draft = Shadows.shadowOf(app).getNextStartedActivity();
        assertEquals("DRAFT",draft.getStringExtra("page"));
        main.onNewIntent(draft);
        assertTrue(org.robolectric.shadows.ShadowDialog.getLatestDialog().isShowing());
    }

    @Test @Config(qualifiers="zh-rCN-w390dp-h844dp-mdpi")
    public void gallery() throws Exception {
        MainActivity main = Robolectric.buildActivity(MainActivity.class).setup().get();
        new WidgetGallery(main).show();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(450));
        View root=((ViewGroup)main.findViewById(android.R.id.content)).getChildAt(0);
        root.measure(View.MeasureSpec.makeMeasureSpec(390,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(844,View.MeasureSpec.EXACTLY));
        root.layout(0,0,390,844);
        assertTrue(text(root).contains("近日日程"));
        save(root,"gallery");
    }
}
