package cn.qixin.sync;

import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RemoteViews;
import android.widget.Switch;

import static cn.qixin.sync.DesktopWidget.Kind.*;

final class WidgetGallery {
    private final MainActivity app;
    private int tab;
    private LinearLayout list;
    private static final DesktopWidget.Kind[][] GROUPS = {
            {TODAY, MONTH, TASKS, AGENDA},
            {HOMEWORK, EXAMS, FOCUS, NEWS},
            {READING, MOOD, WEATHER, GLOW, INBOX, QUICK}
    };

    WidgetGallery(MainActivity app) { this.app = app; }

    void show() {
        app.toolScreen("桌面小组件", "长按桌面空白处，也可以从系统小组件列表添加。");
        LinearLayout top = app.card(app.page());
        Switch privacy = new Switch(app);
        privacy.setText("隐藏桌面记录标题");
        privacy.setTextColor(app.look.ink);
        app.look.text(privacy, 16, true);
        privacy.setMinHeight(app.dp(46));
        privacy.setChecked(DesktopData.state(app).getBoolean("private", false));
        top.addView(privacy, new LinearLayout.LayoutParams(-1, -2));
        app.label(top, "隐藏概览、待办、日程、作业、考试和草稿中的标题与考场。原课表仍使用独立设置。", 13, app.look.muted);
        privacy.setOnCheckedChangeListener((v, checked) -> {
            DesktopData.state(app).edit().putBoolean("private", checked).apply();
            DesktopData.clear(app);
            app.updateDesktop();
            DesktopWidget.refresh(app);
            draw();
        });
        list = app.column();
        app.page().addView(list);
        draw();
    }

    private void draw() {
        list.removeAllViews();
        LinearLayout filters = app.row(list);
        String[] names = {"日程", "学习", "生活"};
        for (int i = 0; i < names.length; i++) {
            int index = i;
            app.button(filters, names[i], () -> { tab = index; draw(); }, i == tab);
        }
        DesktopData data = new DesktopData(app);
        if (app.signedIn() && app.hasSynced()) data.preview(app.records().values());
        if (tab == 1) {
            LinearLayout card = app.card(list);
            app.homeHeading(card, "栖心课表", "添加  ＋", () -> CourseWidget.pin(app));
            app.label(card, "按日、按周浏览课程与考试", 13, app.look.muted);
            WidgetSchedule page = data.timetable();
            preview(card, CourseWidget.render(app, -1, page, page.all.isEmpty(), 276, 170), 170);
            app.button(card, "课表小组件外观", () -> WidgetStyle.settings(app), false);
        }
        for (DesktopWidget.Kind kind : GROUPS[tab]) {
            LinearLayout card = app.card(list);
            app.homeHeading(card, kind.label, "添加  ＋", () -> DesktopWidget.pin(app, kind));
            app.label(card, app.getString(kind.description), 13, app.look.muted);
            int height = kind == MONTH ? 236 : kind == QUICK ? 56 : 138;
            preview(card, new DesktopCard(app, data, kind, -1, 276, height).render(), height);
        }
    }

    private void preview(LinearLayout card, RemoteViews views, int height) {
        FrameLayout holder = new FrameLayout(app);
        holder.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        holder.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        holder.addView(views.apply(app, holder), new FrameLayout.LayoutParams(-1, -1));
        // A preview must never start a timer, open an editor or page a real widget.
        View guard = new View(app);
        guard.setClickable(true);
        holder.addView(guard, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, app.dp(height));
        size.topMargin = app.dp(10);
        card.addView(holder, size);
    }
}
