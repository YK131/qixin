package cn.qixin.sync;

import android.app.Activity;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.BackgroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.View;
import android.view.WindowInsets;
import android.view.animation.PathInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Locale;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class MainActivity extends Activity {
    private static final int BACKGROUND_PICKER = 21;
    private static final String CHAT_OPEN = "ai-chat-open";
    private static final String[] KINDS = {"task", "schedule", "mood", "note"};
    private static final String[] LABELS = {"待办", "日程", "心情", "随笔"};

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, JSONObject> records = new LinkedHashMap<>();
    private SyncApi api;
    private SavedSession session;
    private String token = "";
    private String username = "";
    private long cursor = 0;
    private boolean hasSynced;
    private boolean busy = false;
    private boolean editing = false;
    private Dialog activeEditor;
    private int category = 0;
    private int section = 0;
    private LocalDate day = LocalDate.now();
    private CalendarPanel.Mode calendarMode = CalendarPanel.Mode.MONTH;
    private int quoteOffset = 0;
    private TextView syncLabel;
    private String syncStatus = "等待首次同步";
    private String lastScreen = "";
    private int slideDirection;
    private ScrollView pageScroll;
    private String noteQuery = "";
    private boolean authenticating;
    private Glass glass;
    private ToolPages tools;
    private CourseTable courses;
    private LocalDate homeDate;
    private final Runnable homeClock = new Runnable() {
        @Override public void run() {
            if (!authenticating && section == 0) {
                if (!LocalDate.now().equals(homeDate)) showRecords();
                else courses.refresh();
            }
            handler.postDelayed(this, 60000 - System.currentTimeMillis() % 60000);
        }
    };
    private AiChat ai;
    private AiWorkspace workspace;
    private FriendsPage friends;
    private static final String STATE_WORKSPACE_VISIBLE = "workspace-visible";
    private boolean workspaceVisible;
    private LinearLayout layout;
    private LinearLayout bottomNavigation;
    Appearance look;
    private LinearLayout page;
    private TextView status;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!token.isEmpty() && !busy && !editing) refresh(false);
            handler.postDelayed(this, 30000);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        look = new Appearance(this);
        glass = new Glass(this);
        tools = new ToolPages(this);
        ai = new AiChat(this);
        workspace = new AiWorkspace(this, ai);
        workspace.restoreState(state);
        friends = new FriendsPage(this);
        SharedPreferences preferences = getPreferences(MODE_PRIVATE);
        session = new SavedSession(preferences);
        restoreSession(preferences);
        courses = new CourseTable(this, ai);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        systemBars();
        if (state != null) section = state.getInt("section", 0);
        if (look.followWidget) CourseWidget.refresh(this);
        if (DesktopWidget.OPEN.equals(getIntent().getAction())) openDesktop(getIntent());
        else if (CourseWidget.OPEN.equals(getIntent().getAction())) openWidget(getIntent());
        else if (state != null && state.getBoolean(STATE_WORKSPACE_VISIBLE)) workspace.open();
        else if (preferences.getBoolean(CHAT_OPEN, false)) ai.show();
        else showRecords();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (DesktopWidget.OPEN.equals(intent.getAction())) openDesktop(intent);
        else if (CourseWidget.OPEN.equals(intent.getAction())) openWidget(intent);
    }

    private void openDesktop(Intent intent) {
        intent.setAction(null);
        if (editing) {
            Toast.makeText(this, "请先完成当前编辑", Toast.LENGTH_SHORT).show();
            return;
        }
        String target = intent.getStringExtra("page");
        LocalDate today = LocalDate.now();
        long epoch = intent.getLongExtra("date", today.toEpochDay());
        LocalDate date = epoch < today.minusYears(11).toEpochDay() || epoch > today.plusYears(11).toEpochDay()
                ? today : LocalDate.ofEpochDay(epoch);
        lastScreen = "";
        section = 0;
        switch (target == null ? "" : target) {
            case "DAY": case "MONTH": case "AGENDA":
                section = 1;
                selectCalendarDay(date, "MONTH".equals(target) ? CalendarPanel.Mode.MONTH : CalendarPanel.Mode.DAY);
                showRecords();
                break;
            case "HOMEWORK": case "EXAMS": case "ADD_WORK": case "ADD_EXAM":
                showRecords();
                StudyPanel panel = new StudyPanel(this, courses);
                if (target.startsWith("ADD_")) panel.edit(null, "ADD_EXAM".equals(target));
                else panel.show();
                break;
            case "FOCUS": tools.focus(); break;
            case "GLOW": tools.glow(); break;
            case "WEATHER": tools.weather(); break;
            case "CAMPUS": tools.campus(Math.max(0,Math.min(4,intent.getIntExtra("category",0))),true); break;
            case "NEWS": tools.news(); break;
            case "MOOD": tools.report(); break;
            case "INBOX": tools.inboxPage(); break;
            case "DRAFT": tools.inboxPage(); tools.draft(); break;
            case "AI": ai.show(); break;
            case "QUICK":
                tools.menu();
                new LakeDialog.Builder(this).setTitle("快捷操作")
                        .setItems(new String[]{"加待办", "加日程", "记心情", "写随笔", "随手记草稿", "专注计时", "栖心 AI"},
                                (dialog, which) -> {
                                    if (which < 4) newRecord(which);
                                    else if (which == 4) tools.draft();
                                    else if (which == 5) tools.focus();
                                    else ai.show();
                                }).show();
                break;
            case "TASK": case "SCHEDULE": case "ADD_MOOD": case "NOTE":
                showRecords();
                newRecord("TASK".equals(target) ? 0 : "SCHEDULE".equals(target) ? 1 : "ADD_MOOD".equals(target) ? 2 : 3);
                break;
            case "READING":
                quoteOffset = intent.getIntExtra("offset", 0);
                showRecords();
                JSONObject quote = tools.quote(today, quoteOffset);
                new LakeDialog.Builder(this).setTitle("今日一签")
                        .setMessage(quote.optString("text") + "\n" + quote.optString("source") + "\n\n"
                                + quote.optString("explanation") + "\n\n" + quote.optString("western"))
                        .setPositiveButton("关闭", null).show();
                break;
            case "TASKS":
                if (!signedIn()) { login(); break; }
                showRecords();
                break;
            default:
                courses.selectDate("COURSE".equals(target) ? date : today);
                showRecords();
        }
    }

    private void openWidget(Intent intent) {
        LocalDate today = LocalDate.now();
        long day = intent.getLongExtra("date", today.toEpochDay());
        // Upcoming classes can be more than a year away. Match the timetable's navigation range.
        if (day < today.minusWeeks(520).toEpochDay() || day > today.plusWeeks(520).toEpochDay())
            day = today.toEpochDay();
        courses.selectDate(LocalDate.ofEpochDay(day));
        section = 0;
        lastScreen = "";
        showRecords();
        intent.setAction(null);
        if (intent.getBooleanExtra("study", false)) new StudyPanel(this, courses).show();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("section", section);
        state.putBoolean(STATE_WORKSPACE_VISIBLE, isWorkspaceScreen());
        workspace.saveState(state);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if(requestCode==CampusJob.ID) CampusJob.configure(this,grantResults.length>0 && grantResults[0]==0);
        if(requestCode==WeatherCities.REQUEST) tools.cities.locate();
        if(requestCode==SevereWeather.ID) SevereWeather.enable(this,grantResults.length>0 && grantResults[0]==android.content.pm.PackageManager.PERMISSION_GRANTED);
        if(requestCode==WeatherSession.ID) WeatherSession.permission(this,grantResults.length>0 && grantResults[0]==android.content.pm.PackageManager.PERMISSION_GRANTED);
        if(requestCode==GlowAlerts.ID) GlowAlerts.enable(this,grantResults.length>0 && grantResults[0]==android.content.pm.PackageManager.PERMISSION_GRANTED);
        if (requestCode == SnowJob.PERMISSION)
            SnowJob.configure(this,grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED);
        if (requestCode == 121) courses.refresh();
        if (requestCode == ToolPages.MOCK_LOCATION_CHECK) tools.onMockLocationPermissionResult();
    }
    @Override protected void onStart() {
        super.onStart();
        courses.refresh();
        homeClock.run();
        tools.refreshFocus();
        friends.resume();
        if (signedIn() && !editing) refresh(false);
        handler.postDelayed(poll, 30000);
    }

    @Override protected void onStop() {
        ai.saveDraft();
        tools.suspendFocus();
        tools.cities.cancel();
        friends.suspend();
        handler.removeCallbacks(homeClock);
        handler.removeCallbacks(poll);
        super.onStop();
    }

    @Override public void onBackPressed() {
        if (authenticating && busy) return;
        if (isWorkspaceScreen()) { ai.show(); return; }
        if ("天气地点".equals(lastScreen) || "火烧云预报".equals(lastScreen)) { tools.weather(); return; }
        if (authenticating || section != 0) {
            section = 0;
            showRecords();
        } else {
            super.onBackPressed();
        }
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        courses.importer.cancel();
        worker.shutdownNow();
        if (tools != null) tools.close();
        if (ai != null) ai.close();
        if (workspace != null) workspace.close();
        if (friends != null) friends.close();
        super.onDestroy();
    }

    int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    LinearLayout column() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    GradientDrawable background(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(Math.min(look.radius, radius)));
        return drawable;
    }

    TextView label(LinearLayout target, CharSequence text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        look.text(view, size, false);
        view.setTextColor(color);
        view.setPadding(0, dp(5), 0, dp(6));
        target.addView(view);
        return view;
    }

    void screen(String title, String detail) {
        screen(title, detail, false);
    }

    private void screen(String title, String detail, boolean chat) {
        SharedPreferences preferences = getPreferences(MODE_PRIVATE);
        if (preferences.getBoolean(CHAT_OPEN, false) != chat) preferences.edit().putBoolean(CHAT_OPEN, chat).apply();
        courses.detach();
        boolean samePage = title.equals(lastScreen);
        int scrollOffset = samePage && pageScroll != null ? pageScroll.getScrollY() : 0;
        boolean animate = !lastScreen.isEmpty() && !samePage && look.animate();
        lastScreen = title;
        syncLabel = null;
        int direction = slideDirection;
        slideDirection = 0;
        FrameLayout root = new FrameLayout(this);
        root.addView(glass.wallpaper(this), new FrameLayout.LayoutParams(-1, -1));
        layout = column();
        bottomNavigation = null;
        root.addView(layout, new FrameLayout.LayoutParams(-1, -1));
        layout.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                int keyboard = chat ? insets.getInsets(WindowInsets.Type.ime()).bottom : 0;
                view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard));
                if (chat && bottomNavigation != null && view == layout) {
                    int visibility = insets.isVisible(WindowInsets.Type.ime()) ? View.GONE : View.VISIBLE;
                    if (bottomNavigation.getVisibility() != visibility) bottomNavigation.setVisibility(visibility);
                }
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        ScrollView scroll = new ScrollView(this);
        pageScroll = scroll;
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        layout.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        page = column();
        int side = section == 1 && !authenticating ? 12 : 21;
        page.setPadding(dp(side), dp(chat ? 8 : 12), dp(side), dp(chat ? 12 : 22));
        scroll.addView(page);
        if (chat) {
            status = new TextView(this);
        } else if (section == 0 && !authenticating && "今日栖居".equals(title)) {
            LinearLayout top = row(page);
            top.setGravity(android.view.Gravity.CENTER_VERTICAL);
            top.setPadding(dp(2), dp(3), dp(2), dp(9));
            TextView today = label(top, title, 27, look.ink);
            look.text(today, 27, true);
            status = label(top, detail, 14, look.muted);
            float available = dp(getResources().getConfiguration().screenWidthDp - 60);
            if (today.getPaint().measureText(title) + status.getPaint().measureText(detail) > available) {
                top.setOrientation(LinearLayout.VERTICAL);
                status.setPadding(0, 0, 0, dp(4));
            } else today.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        } else {
            TextView heading = label(page, title, 32, look.ink);
            look.text(heading, 30, true);
            heading.setPadding(0, dp(7), 0, 0);
            status = label(page, detail, 13, look.muted);
            status.setPadding(0, dp(4), 0, dp(16));
        }
        setContentView(root);
        layout.requestApplyInsets();
        if (scrollOffset > 0) scroll.post(() -> scroll.scrollTo(0, scrollOffset));
        if (animate) {
            scroll.setAlpha(0f);
            if (direction == 0) scroll.setTranslationY(dp(20));
            else scroll.setTranslationX(direction * dp(29));
            scroll.animate().alpha(1f).translationX(0f).translationY(0f).setDuration(285)
                    .setInterpolator(new PathInterpolator(0.2f, 0.78f, 0.24f, 1f)).start();
        }
    }

    LinearLayout page() { return page; }
    boolean signedIn() { return !token.isEmpty(); }
    String person() { return username; }
    Map<String, JSONObject> records() { return records; }
    private void systemBars() {
        getWindow().getDecorView().setSystemUiVisibility(look.dark ? 0 :
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    Bitmap previewImage() { return glass.previewImage(); }

    void applyAppearance(Appearance next) {
        next.save(this);
        look = next;
        glass.update(look);
        systemBars();
        tools.settings();
        CourseWidget.refresh(this);
        DesktopWidget.refresh(this);
    }

    LinearLayout card(LinearLayout parent) {
        return card(parent, 0);
    }

    LinearLayout card(LinearLayout parent, int landscapeHeight) {
        LinearLayout card = glass.pane(this, dp(look.radius), dp(landscapeHeight));
        card.setPadding(dp(16), dp(10), dp(16), dp(12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(4), 0, dp(9));
        parent.addView(card, params);
        return card;
    }

    TextView title(LinearLayout parent, String text) {
        TextView view = label(parent, text, 19, look.ink);
        look.text(view, 19, true);
        return view;
    }

    LinearLayout row(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private void navigation() {
        LinearLayout nav = glass.pane(this, dp(look.radius), 0);
        bottomNavigation = nav;
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setPadding(dp(5), dp(4), dp(2), dp(4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(12), dp(2), dp(12), dp(8));
        layout.addView(nav, lp);
        String[] names = {"今日", "日历", "随笔", "工具", "AI", "好友"};
        int[] icons = {R.drawable.nav_today, R.drawable.nav_calendar, R.drawable.nav_notes,
                R.drawable.nav_tools, R.drawable.nav_ai, R.drawable.nav_friends};
        for (int i = 0; i < names.length; i++) {
            int target = i;
            Button tab = button(nav, names[i], () -> {
                slideDirection = Integer.compare(target, section);
                section = target;
                showRecords();
            }, false);
            tab.setSelected(section == i);
            int color = section == i ? look.accent : look.muted;
            android.graphics.drawable.Drawable icon = getDrawable(icons[i]).mutate();
            icon.setTint(color);
            tab.setCompoundDrawablesRelativeWithIntrinsicBounds(null, icon, null, null);
            tab.setCompoundDrawablePadding(dp(2));
            tab.setTextSize(12);
            tab.setTextColor(color);
            tab.setPadding(0, dp(4), 0, dp(4));
            tab.setSingleLine(true);
            tab.setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
            LinearLayout.LayoutParams cell = (LinearLayout.LayoutParams) tab.getLayoutParams();
            cell.setMargins(0, dp(1), dp(3), dp(1));
            tab.setBackground(new RippleDrawable(ColorStateList.valueOf(0x16396552),
                    background(section == i ? look.soft : Color.TRANSPARENT, 16), background(Color.WHITE, 16)));
        }
    }

    void toolScreen(String title, String detail) {
        section = 3;
        authenticating = false;
        screen(title, detail);
        navigation();
    }

    void aiScreen() {
        workspaceVisible = false;
        section = 4;
        authenticating = false;
        screen("栖心 AI", "", true);
    }

    LinearLayout chatHeader() {
        LinearLayout header = glass.pane(this, dp(look.radius), 0);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.setMargins(dp(12), dp(8), dp(12), dp(2));
        layout.addView(header, 0, size);
        return header;
    }

    LinearLayout chatComposer() {
        LinearLayout composer = glass.pane(this, dp(look.radius), 0);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.setMargins(dp(12), 0, dp(12), dp(6));
        layout.addView(composer, size);
        navigation();
        layout.requestApplyInsets();
        return composer;
    }

    boolean chatNearEnd() {
        ScrollView scroll = pageScroll;
        return scroll != null && scroll.getChildAt(0).getHeight() - scroll.getScrollY() - scroll.getHeight() < dp(100);
    }

    boolean isAiScreen() { return section == 4 && !authenticating && !workspaceVisible; }

    void openWorkspace() { workspace.open(); }

    boolean isWorkspaceScreen() { return section == 4 && !authenticating && workspaceVisible; }

    void workspaceScreen() {
        workspaceVisible = true;
        section = 4;
        authenticating = false;
        screen("AI 文件工作区", "导入文件、交给 AI 处理并导出");
        navigation();
    }

    void showCurrentAi() {
        if (isWorkspaceScreen()) workspace.open();
        else if (isAiScreen()) ai.show();
    }

    void friendsScreen(String person) {
        section = 5;
        authenticating = false;
        screen(person.isEmpty() ? "好友" : person, person.isEmpty() ? "私聊与共享时间表" : "好友对话与日程分享");
        navigation();
    }

    boolean isFriendsScreen() { return section == 5 && !authenticating; }

    String socialSession() { return token; }

    Callable<JSONObject> socialRequest(JSONObject data) {
        SyncApi endpoint = api;
        String sessionToken = token;
        return () -> endpoint.post("/v1/social", data, sessionToken);
    }

    void scrollPageToStart() {
        ScrollView current = pageScroll;
        if (current != null) current.post(() -> current.scrollTo(0, 0));
    }

    void scrollPageToEnd() {
        ScrollView current = pageScroll;
        if (current == null) return;
        android.view.ViewTreeObserver observer = current.getViewTreeObserver();
        observer.addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                current.getViewTreeObserver().removeOnPreDrawListener(this);
                current.scrollTo(0, current.getChildAt(0).getHeight());
                return true;
            }
        });
        current.invalidate();
    }

    void login() { showLogin(false, ""); }
    void logout() { signOut(); }
    boolean owns(CourseTable table) { return courses == table; }
    void syncCourses() { refresh(false); }
    boolean hasSynced() { return hasSynced; }
    void updateDesktop() { if (hasSynced) DesktopData.sync(this); }

    private void switchCourses() {
        hasSynced = false;
        DesktopData.clear(this);
        courses.importer.cancel();
        courses.detach();
        courses = new CourseTable(this, ai);
    }
    void syncNow() { refresh(true); }
    ToolPages tools() { return tools; }

    void pickBackground() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(picker, BACKGROUND_PICKER);
    }

    void resetBackground() {
        File image = new File(getFilesDir(), "wallpaper.jpg");
        if (image.exists() && !image.delete()) return;
        glass = new Glass(this);
        tools.settings();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == CourseImport.PICK) {
            courses.importer.receive(result == RESULT_OK && data != null ? data.getData() : null);
            return;
        }
        if (request == AiChat.FILE_PICKER) {
            if (result == RESULT_OK) ai.receiveFiles(data);
            return;
        }
        if (request == AiWorkspace.IMPORT || request == AiWorkspace.EXPORT) {
            workspace.receive(request, result == RESULT_OK && data != null ? data.getData() : null);
            return;
        }
        if (request != BACKGROUND_PICKER || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        worker.execute(() -> {
            File temporary = new File(getFilesDir(), "wallpaper-new.jpg");
            try {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    BitmapFactory.decodeStream(input, null, options);
                }
                if (options.outWidth < 1 || options.outHeight < 1) throw new IllegalArgumentException();
                options.inSampleSize = 1;
                while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 2000) options.inSampleSize *= 2;
                options.inJustDecodeBounds = false;
                Bitmap image;
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    image = BitmapFactory.decodeStream(input, null, options);
                }
                if (image == null) throw new IllegalArgumentException();
                try (FileOutputStream output = new FileOutputStream(temporary)) {
                    if (!image.compress(Bitmap.CompressFormat.JPEG, 88, output)) throw new IllegalStateException();
                } finally { image.recycle(); }
                android.system.Os.rename(temporary.getPath(), new File(getFilesDir(), "wallpaper.jpg").getPath());
                handler.post(() -> {
                    if (isDestroyed()) return;
                    glass = new Glass(this);
                    tools.settings();
                });
            } catch (Exception error) {
                temporary.delete();
                handler.post(() -> {
                    if (!isDestroyed()) Toast.makeText(this, "无法读取这张背景图片", Toast.LENGTH_SHORT).show();
                });
            }
        });
    }
    String serverOrigin() { return api == null ? "" : api.origin; }

    void bindSyncStatus(TextView label) {
        syncLabel = label;
        label.setText(syncStatus);
    }

    private void showSyncStatus(String message) {
        syncStatus = message;
        if (syncLabel != null && syncLabel.isAttachedToWindow()) syncLabel.setText(message);
    }

    void selectCalendarDay(LocalDate date, CalendarPanel.Mode mode) {
        day = date;
        calendarMode = mode;
    }

    Button button(LinearLayout target, String title, Runnable action, boolean filled) {
        Button view = new Button(this);
        view.setText(title);
        view.setTag(R.id.panel_primary, filled);
        look.text(view, 15, false);
        view.setAllCaps(false);
        view.setTextColor(filled ? look.onSolid : look.ink);
        look.feedback(view);
        view.setPadding(dp(3), dp(5), dp(3), dp(5));
        view.setMinWidth(0);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(filled ? 0x39ffffff : 0x18396654),
                background(filled ? look.solid : look.soft, 16), null));
        view.setMinHeight(dp(48));
        view.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = target.getOrientation() == LinearLayout.HORIZONTAL
                ? new LinearLayout.LayoutParams(0, -2, 1)
                : new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(5), target.getOrientation() == LinearLayout.HORIZONTAL ? dp(5) : 0, dp(5));
        target.addView(view, lp);
        return view;
    }

    EditText field(LinearLayout parent, String name, String value, int type, boolean multiline) {
        TextView caption = label(parent, name, 14, look.muted);
        if (look.font == 0) caption.setTypeface(LakeUi.MEDIUM);
        caption.setPadding(dp(2), dp(10), 0, dp(6));
        EditText entry = new EditText(this);
        entry.setInputType(type | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        entry.setSingleLine(!multiline);
        entry.setMinHeight(dp(multiline ? 120 : 50));
        LakeUi.input(this, entry);
        entry.setId(View.generateViewId());
        caption.setLabelFor(entry.getId());
        entry.setText(value);
        parent.addView(entry, new LinearLayout.LayoutParams(-1, -2));
        return entry;
    }

    static String value(EditText entry) { return entry.getText().toString(); }

    private void showLogin(boolean register, String message) {
        authenticating = true;
        screen(register ? "创建栖心账号" : "登录栖心", message.isEmpty() ? "在电脑与手机之间同步你的记录。" : message);
        LinearLayout form = card(page);
        int urlId = getResources().getIdentifier("sync_url", "string", getPackageName());
        String fallback = urlId == 0 ? "" : getString(urlId);
        String origin = getPreferences(MODE_PRIVATE).getString("origin", fallback);
        EditText originField = field(form, "同步服务器", origin, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, false);
        EditText account = field(form, "用户名", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, false);
        EditText password = field(form, "密码", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, false);
        EditText invite = register ? field(form, "邀请码", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, false) : null;
        button(form, register ? "创建账号" : "登录", () -> {
            if (busy) return;
            try {
                SyncApi endpoint = new SyncApi(value(originField));
                JSONObject credentials = new JSONObject().put("username", value(account).trim())
                        .put("password", value(password));
                if (invite != null) credentials.put("invite", value(invite));
                status.setText("正在连接…");
                run(() -> endpoint.post(register ? "/v1/register" : "/v1/login", credentials, ""), result -> {
                    String receivedToken = result.optString("token");
                    String owner = result.optString("username");
                    if (receivedToken.isEmpty() || owner.isEmpty()) {
                        status.setText("服务器未返回有效的账号会话");
                        return;
                    }
                    api = endpoint;
                    token = receivedToken;
                    username = owner;
                    switchCourses();
                    getPreferences(MODE_PRIVATE).edit().putString("origin", api.origin).apply();
                    try { session.save(api.origin, username, token); }
                    catch (Exception error) {
                        session.clear();
                        Toast.makeText(this, "本设备重启后需重新登录", Toast.LENGTH_LONG).show();
                    }
                    showRecords();
                    refresh(true);
                });
            } catch (Exception error) {
                status.setText("请输入有效的同步服务器地址");
            }
        }, true);
        button(form, "测试服务器连接", () -> {
            if (busy) return;
            try {
                SyncApi endpoint = new SyncApi(value(originField));
                status.setText("正在测试连接…");
                run(() -> {
                    endpoint.checkConnection();
                    return new JSONObject();
                }, result -> status.setText("已连接栖心同步服务器"));
            } catch (IllegalArgumentException error) {
                status.setText("请输入同步服务器的 HTTPS 根地址");
            }
        }, false);
        button(form, register ? "返回登录" : "使用邀请码注册", () -> {
            if (!busy) showLogin(!register, "");
        }, false);
        button(form, "返回栖心", () -> { if (!busy) showRecords(); }, false);
    }

    private void restoreSession(SharedPreferences preferences) {
        String owner = preferences.getString("cloud-user", "");
        if (owner.isEmpty()) return;
        try {
            SyncApi endpoint = new SyncApi(preferences.getString("origin", ""));
            String restored = session.load(endpoint.origin, owner);
            if (!restored.isEmpty()) {
                api = endpoint;
                token = restored;
                username = owner;
            }
        } catch (Exception error) {
            session.clear();
        }
    }

    void showRecords() {
        authenticating = false;
        if (section == 5) {
            friends.open();
            return;
        }
        if (section == 4) {
            if (workspaceVisible) workspace.open();
            else ai.show();
            return;
        }
        if (section == 3) {
            tools.menu();
            return;
        }
        String[] headings = {"今日栖居", "情绪日历", "随笔记录"};
        String date = LocalDate.now().format(DateTimeFormatter.ofPattern("M月d日 EEEE", java.util.Locale.CHINA));
        screen(headings[section], section == 0 ? date : (signedIn() ? person() + " · 云端同步" : "登录后同步电脑记录"));
        navigation();
        switch (section) {
            case 0: drawToday(); break;
            case 1: drawCalendar(); break;
            default: drawNotes();
        }
    }

    void newRecord(int kind) {
        if (!signedIn()) { login(); return; }
        if (!busy) { category = kind; editor(null); }
    }

    private List<JSONObject> listed(String kind, LocalDate onDate) {
        List<JSONObject> rows = new ArrayList<>();
        for (JSONObject row : records.values()) {
            JSONObject data = row.optJSONObject("data");
            if (data != null && kind.equals(row.optString("kind")) &&
                    (onDate == null || onDate.toString().equals(data.optString("local_date")))) rows.add(row);
        }
        rows.sort(Comparator.comparing((JSONObject r) -> r.optJSONObject("data").optString("local_date")).reversed());
        if ("schedule".equals(kind) && onDate != null) rows.sort(Comparator.comparing(
                r -> r.optJSONObject("data").optString("start_time", "")));
        return rows;
    }

    TextView homeHeading(LinearLayout card, String name, String action, Runnable open) {
        LinearLayout bar = row(card);
        bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView heading = label(bar, name, 18, look.ink);
        look.text(heading, 18, true);
        heading.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        TextView link = label(bar, action, 14, look.accent);
        link.setMinHeight(dp(42));
        link.setGravity(android.view.Gravity.CENTER);
        link.setPadding(dp(8), 0, dp(3), 0);
        link.setFocusable(true);
        look.feedback(link);
        link.setOnClickListener(view -> open.run());
        return heading;
    }

    private void drawToday() {
        LocalDate today = LocalDate.now();
        homeDate = today;
        courses.show(page);
        drawTodayTasks(today);
        if (tools.showHome("news")) tools.homeNews(page);
        LinearLayout actions = row(page);
        button(actions, "记心情", () -> newRecord(2), false);
        button(actions, "加日程", () -> newRecord(1), false);
        button(actions, "加待办", () -> newRecord(0), false);
        if (tools.showHome("agenda") && signedIn()) drawNextSchedule();
        if (signedIn()) drawList("今日日程", listed("schedule", today), "今天还没有安排。");
        if (tools.showHome("reading")) drawReading(today);
        if (tools.showHome("inbox")) tools.inboxCard(page, this::showRecords);
        if (tools.showHome("weather")) tools.homeWeather(page);
    }

    private void drawTodayTasks(LocalDate today) {
        List<JSONObject> tasks = signedIn() ? listed("task", today) : new ArrayList<>();
        LinearLayout card = card(page);
        TextView title = homeHeading(card, "今日待办", signedIn() ? "＋ 加待办" : "登录  ›", () -> newRecord(0));
        int completed = 0;
        for (JSONObject task : tasks) if (task.optJSONObject("data").optInt("done") == 1) completed++;
        if (!tasks.isEmpty()) title.setText("今日待办  " + completed + "/" + tasks.size());
        if (!signedIn()) {
            label(card, "登录后可添加待办，并在手机和电脑间同步。", 14, look.muted);
        } else if (tasks.isEmpty()) {
            label(card, "今天还没有待办。", 14, look.muted);
        }
        for (JSONObject row : tasks) {
            JSONObject data = row.optJSONObject("data");
            boolean done = data.optInt("done") == 1;
            LinearLayout line = row(card);
            line.setGravity(android.view.Gravity.CENTER_VERTICAL);
            android.widget.CheckBox check = new android.widget.CheckBox(this);
            check.setChecked(done);
            check.setButtonTintList(ColorStateList.valueOf(look.accent));
            String name = data.optString("title");
            check.setContentDescription((done ? "恢复待办 " : "标记完成 ") + name);
            check.setOnClickListener(view -> {
                check.setChecked(done);
                setTaskDone(row, !done);
            });
            line.addView(check, new LinearLayout.LayoutParams(dp(46), dp(48)));
            TextView task = label(line, name, 16, done ? look.muted : look.ink);
            task.setGravity(android.view.Gravity.CENTER_VERTICAL);
            task.setMinHeight(dp(48));
            if (done) task.setPaintFlags(task.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
            task.setFocusable(true);
            task.setOnClickListener(v -> { if (!busy) editor(row); });
            task.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        }
    }

    private void drawReading(LocalDate today) {
        JSONObject quote = tools.quote(today, quoteOffset);
        LinearLayout reading = card(page);
        title(reading, "今日一签");
        TextView text = label(reading, quote.optString("text", "留一点时间，听见自己。"), 23, look.ink);
        if (look.font == 0) text.setTypeface(getResources().getFont(R.font.lake_song));
        text.setLineSpacing(dp(4), 1f);
        label(reading, quote.optString("source"), 13, look.gold);
        String explanation = quote.optString("explanation");
        if (!explanation.isEmpty()) label(reading, explanation, 14, look.ink);
        LinearLayout actions = row(reading);
        button(actions, "换一签", () -> { quoteOffset++; showRecords(); }, false);
        String western = quote.optString("western");
        if (!western.isEmpty()) button(actions, "哲思解读", () -> new LakeDialog.Builder(this)
                .setTitle(quote.optString("concept", "哲思解读")).setMessage(western)
                .setPositiveButton("关闭", null).show(), false);
    }

    private void drawNextSchedule() {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime closest = LocalDateTime.MAX;
        JSONObject next = null;
        for (JSONObject record : listed("schedule", null)) {
            JSONObject data = record.optJSONObject("data");
            try {
                LocalDate date = LocalDate.parse(data.optString("local_date"));
                String time = data.optString("start_time");
                LocalDateTime starts = date.atTime(time.isEmpty() ? LocalTime.MAX : LocalTime.parse(time));
                if (!starts.isBefore(now) && starts.isBefore(closest)) {
                    closest = starts;
                    next = data;
                }
            } catch (Exception ignored) {}
        }
        if (next == null) return;
        LocalDate target = closest.toLocalDate();
        LinearLayout card = card(page);
        title(card, "下一件事");
        label(card, next.optString("title"), 18, look.ink);
        String time = next.optString("start_time");
        label(card, target.format(DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)) +
                (time.isEmpty() ? " · 全天" : " · " + time), 13, look.muted);
        button(card, "查看当天日历", () -> {
            section = 1;
            slideDirection = 1;
            selectCalendarDay(target, calendarMode);
            showRecords();
        }, true);
    }

    void moveDraft(String text, Runnable removeOnSuccess) {
        if (!signedIn()) {
            login();
            return;
        }
        if (busy) return;
        try {
            LocalDate today = LocalDate.now();
            JSONObject data = new JSONObject().put("title", text).put("local_date", today.toString())
                    .put("created_at", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME))
                    .put("quote_id", "").put("done", 0).put("completed_at", JSONObject.NULL);
            save(UUID.randomUUID().toString().replace("-", ""), new long[]{0}, "task", data, null, removeOnSuccess);
        } catch (Exception error) {
            Toast.makeText(this, "待办无法保存", Toast.LENGTH_SHORT).show();
        }
    }

    private void drawCalendar() {
        new CalendarPanel(this, day, calendarMode).draw();
        LinearLayout actions = row(page);
        button(actions, "新建日程", () -> newRecord(1), true);
        button(actions, "记录心情", () -> newRecord(2), false);
        drawList(day.format(DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.CHINA)), listed("schedule", day), "这天没有日程。");
        drawList("当日心情", listed("mood", day), "这天没有心情记录。");
        List<JSONObject> notes = listed("note", day);
        if (!notes.isEmpty()) drawList("这天的随笔", notes, "");
    }

    private void drawNotes() {
        button(page, "写一篇随笔", () -> newRecord(3), true);
        EditText search = field(page, "搜索随笔", noteQuery,
                InputType.TYPE_CLASS_TEXT, false);
        search.setHint("标题或正文");
        LinearLayout matches = column();
        page.addView(matches);
        renderNotes(matches);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                noteQuery = text.toString();
                renderNotes(matches);
            }
            @Override public void afterTextChanged(Editable text) {}
        });
    }

    private void renderNotes(LinearLayout target) {
        target.removeAllViews();
        List<JSONObject> notes = listed("note", null);
        String query = noteQuery.trim().toLowerCase(Locale.ROOT);
        if (!query.isEmpty()) notes.removeIf(row -> {
            JSONObject data = row.optJSONObject("data");
            return !data.optString("title").toLowerCase(Locale.ROOT).contains(query) &&
                    !noteText(data.optString("body_json")).toString().toLowerCase(Locale.ROOT).contains(query);
        });
        drawList(target, "我的随笔", notes, query.isEmpty() ? "保存的随笔会在这里显示。" : "没有找到匹配的随笔。");
    }

    private void drawList(String heading, List<JSONObject> visible, String empty) {
        drawList(page, heading, visible, empty);
    }

    private void drawList(LinearLayout parent, String heading, List<JSONObject> visible, String empty) {
        LinearLayout list = card(parent);
        title(list, heading);
        if (visible.isEmpty()) label(list, empty, 14, look.muted);
        for (JSONObject row : visible) {
            JSONObject data = row.optJSONObject("data");
            LinearLayout item = column();
            item.setPadding(dp(11), dp(6), dp(11), dp(6));
            item.setBackground(background(Appearance.alpha(look.field, 210), 15));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, dp(5), 0, dp(4));
            list.addView(item, lp);
            String kind = row.optString("kind");
            String name = data.optString(kind.equals("mood") ? "mood" : "title");
            if (name.isEmpty()) name = "未命名随笔";
            if (data.optInt("done") == 1) name = "✓ " + name;
            label(item, name, 17, look.ink).setTypeface(look.face(this, true), Typeface.BOLD);
            String detail = data.optString("local_date");
            String time = data.optString("start_time");
            if (!time.isEmpty()) detail += "  " + time;
            if (!data.optString("activity").isEmpty()) detail += "  " + data.optString("activity");
            if (!data.optString("weather").isEmpty()) detail += "  " + data.optString("weather");
            if (!data.isNull("temperature")) detail += "  " + data.optString("temperature") + "℃";
            label(item, detail, 12, look.muted);
            CharSequence preview = kind.equals("note") ? noteText(data.optString("body_json")) : data.optString("note");
            if (preview.length() > 0) {
                TextView brief = label(item, preview, 14, look.ink);
                brief.setMaxLines(3);
                brief.setEllipsize(android.text.TextUtils.TruncateAt.END);
            }
            item.setContentDescription(name + "，打开编辑");
            item.setOnClickListener(v -> { if (!busy) editor(row); });
            item.setFocusable(true);
            if ("task".equals(kind)) {
                boolean done = data.optInt("done") == 1;
                button(item, done ? "恢复待办" : "标记完成", () -> setTaskDone(row, !done), false);
            }
            if ("schedule".equals(kind) && !time.isEmpty()) {
                boolean reminded = tools.reminderEnabled(row.optString("id"));
                button(item, reminded ? "取消手机提醒" : "设手机提醒", () -> {
                    if (reminded) tools.clearScheduleReminder(row.optString("id"));
                    else tools.remindSchedule(row);
                    showRecords();
                }, false);
            }
        }
    }

    private void run(Callable<JSONObject> work, Consumer<JSONObject> ready) {
        if (busy) return;
        busy = true;
        worker.execute(() -> {
            try {
                JSONObject result = work.call();
                handler.post(() -> { if (!isDestroyed()) { busy = false; ready.accept(result); } });
            } catch (Exception error) {
                handler.post(() -> {
                    if (isDestroyed()) return;
                    busy = false;
                    if (error instanceof SyncApi.Failure && ((SyncApi.Failure) error).status == 401 && !token.isEmpty()) {
                        clearSession("登录已失效，请重新登录。");
                    } else {
                        String msg = error instanceof SyncApi.Failure ? error.getMessage() : "连接失败，请稍后重试。";
                        status.setText(msg);
                        showSyncStatus(msg);
                        if (activeEditor instanceof ScheduleSheet) {
                            ScheduleSheet sheet = (ScheduleSheet) activeEditor;
                            sheet.pending(false);
                            sheet.error(msg);
                        }
                        if (editing) Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private void applyRows(JSONArray rows) {
        if (rows == null) return;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            String id = row.optString("id");
            if (courses.consume(row, false)) continue;
            JSONObject known = records.get(id);
            if (known != null && known.optLong("revision") > row.optLong("revision")) continue;
            if (row.isNull("data")) {
                records.remove(id);
                if ("schedule".equals(row.optString("kind"))) tools.clearScheduleReminder(id);
            } else {
                records.put(id, row);
                if ("schedule".equals(row.optString("kind")) && tools.reminderEnabled(id))
                    tools.refreshScheduleReminder(id, row.optJSONObject("data"));
            }
        }
    }

    private JSONObject fetchPages(JSONObject change) throws Exception {
        long after = cursor;
        JSONArray pages = new JSONArray();
        JSONArray changes = change == null ? new JSONArray() : new JSONArray().put(change);
        JSONObject result;
        long conflictRevision = -1;
        JSONObject courseResult = null;
        do {
            result = api.post("/v1/sync", new JSONObject().put("after", after).put("changes", changes), token);
            JSONArray outcomes = result.getJSONArray("results");
            for (int i = 0; i < outcomes.length(); i++) {
                JSONObject outcome = outcomes.getJSONObject(i);
                if (CourseStore.ID.equals(outcome.getJSONObject("row").optString("id"))) courseResult = outcome;
                if (!outcome.getBoolean("applied"))
                    conflictRevision = outcome.getJSONObject("row").getLong("revision");
            }
            JSONArray rows = result.getJSONArray("rows");
            for (int i = 0; i < rows.length(); i++) pages.put(rows.getJSONObject(i));
            after = result.getLong("after");
            changes = new JSONArray();
        } while (result.optBoolean("more"));
        return new JSONObject().put("rows", pages).put("after", after).put("conflict_revision", conflictRevision)
                .put("course_result", courseResult);
    }

    private void consume(JSONObject result) {
        JSONObject outcome = result.optJSONObject("course_result");
        if (outcome != null) courses.consume(outcome.optJSONObject("row"), outcome.optBoolean("applied"));
        JSONArray rows = result.optJSONArray("rows");
        applyRows(rows);
        boolean changed = !hasSynced || (rows != null && rows.length() > 0)
                || DesktopData.state(this).getLong("snapshot-day", -1) != LocalDate.now().toEpochDay();
        hasSynced = true;
        if (changed) updateDesktop();
        cursor = result.optLong("after", cursor);
    }

    private void refresh(boolean visible) {
        if (busy || token.isEmpty()) return;
        if (visible) status.setText("正在同步…");
        JSONObject pending = courses.pending();
        run(() -> fetchPages(pending), result -> {
            consume(result);
            showSyncStatus("上次同步 " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm")) +
                    " · " + records.size() + " 条记录");
            if (!authenticating && section < 3 && (visible || result.optJSONArray("rows").length() > 0))
                showRecords();
            else if ("情绪周报".equals(lastScreen) && result.optJSONArray("rows").length() > 0) tools.report();
            else if (visible && section == 3) status.setText("已与云端同步");
        });
    }

    private void signOut() {
        if (busy) return;
        run(() -> api.post("/v1/logout", new JSONObject(), token), result -> clearSession("已退出账号。"));
    }

    private void clearSession(String message) {
        if (activeEditor != null) activeEditor.dismiss();
        session.clear();
        api = null;
        token = "";
        username = "";
        switchCourses();
        cursor = 0;
        records.clear();
        friends.reset();
        showSyncStatus("等待首次同步");
        if (!isAiScreen() && !isWorkspaceScreen()) showLogin(false, message);
    }

    private void editor(JSONObject row) {
        String kind = row == null ? KINDS[category] : row.optString("kind");
        JSONObject existing = row == null ? new JSONObject() : row.optJSONObject("data");
        String identifier = row == null ? UUID.randomUUID().toString().replace("-", "") : row.optString("id");
        long[] revision = {row == null ? 0 : row.optLong("revision")};
        if ("schedule".equals(kind)) {
            scheduleEditor(row, existing, identifier, revision);
            return;
        }
        LinearLayout form = column();
        form.setPadding(dp(18), 0, dp(18), dp(12));
        ScrollView scroller = new ScrollView(this);
        scroller.addView(form);
        LocalDate initial = section == 1 ? day : LocalDate.now();
        LinearLayout dates = row(form);
        dates.setGravity(android.view.Gravity.BOTTOM);
        LinearLayout dateField = column();
        dates.addView(dateField, new LinearLayout.LayoutParams(0, -2, 1));
        EditText date = field(dateField, "日期", existing.optString("local_date", initial.toString()),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, false);
        date.setHint("YYYY-MM-DD");
        android.widget.ImageButton pickDate = new android.widget.ImageButton(this);
        pickDate.setImageResource(R.drawable.lake_calendar);
        pickDate.setColorFilter(look.accent);
        look.feedback(pickDate);
        pickDate.setContentDescription("选择日期");
        pickDate.setBackground(LakeUi.ripple(this, look.soft, 0, false));
        pickDate.setOnClickListener(v -> {
            LocalDate selected = initial;
            try { selected = LocalDate.parse(value(date).trim()); }
            catch (java.time.DateTimeException invalid) { /* Let the picker correct an incomplete date. */ }
            new LakePickers.Date(this, (picker, y, m, d) -> date.setText(LocalDate.of(y, m + 1, d).toString()),
                    selected.getYear(), selected.getMonthValue() - 1, selected.getDayOfMonth()).show();
        });
        LinearLayout.LayoutParams calendarSize = new LinearLayout.LayoutParams(dp(50), dp(50));
        calendarSize.leftMargin = dp(8);
        dates.addView(pickDate, calendarSize);
        boolean mood = "mood".equals(kind);
        LinearLayout titleRow = mood ? row(form) : form;
        LinearLayout titleField = mood ? column() : form;
        if (mood) {
            titleRow.setGravity(android.view.Gravity.BOTTOM);
            titleRow.addView(titleField, new LinearLayout.LayoutParams(0, -2, 1));
        }
        EditText title = field(titleField, mood ? "心情" : "标题",
                existing.optString(mood ? "mood" : "title"), InputType.TYPE_CLASS_TEXT, false);
        EditText detail = null;
        EditText subfield = null;
        EditText moodWeather = null;
        EditText moodTemperature = null;
        android.widget.CheckBox done = null;
        if ("task".equals(kind)) {
            done = new android.widget.CheckBox(this);
            done.setText("已完成");
            done.setChecked(existing.optInt("done") == 1);
            form.addView(done);
        } else if ("mood".equals(kind)) {
            subfield = field(form, "活动", existing.optString("activity"), InputType.TYPE_CLASS_TEXT, false);
            moodWeather = field(form, "天气", existing.optString("weather"), InputType.TYPE_CLASS_TEXT, false);
            moodTemperature = field(form, "气温（℃，可留空）",
                    existing.isNull("temperature") ? "" : existing.optString("temperature"),
                    InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED | InputType.TYPE_NUMBER_FLAG_DECIMAL, false);
            detail = field(form, "备注", existing.optString("note"), InputType.TYPE_CLASS_TEXT, true);
            Button chooser = button(titleRow, "选择心情", () -> {
                String[] choices = tools.moods();
                new LakeDialog.Builder(this).setTitle("今天感觉如何").setSwatches(i -> tools.moodColor(choices[i]))
                        .setSingleChoiceItems(choices, java.util.Arrays.asList(choices).indexOf(value(title)),
                                (alert, index) -> title.setText(choices[index])).show();
            }, false);
            LinearLayout.LayoutParams choiceSize = new LinearLayout.LayoutParams(dp(100), -2);
            choiceSize.leftMargin = dp(8);
            chooser.setLayoutParams(choiceSize);
        } else {
            detail = field(form, "正文", "", 1, true);
            detail.setText(noteText(existing.optString("body_json")), TextView.BufferType.EDITABLE);
            EditText noteEditor = detail;
            LinearLayout formatting = row(form);
            button(formatting, "粗体", () -> formatSelection(noteEditor, "bold", true), false);
            button(formatting, "斜体", () -> formatSelection(noteEditor, "italic", true), false);
            button(formatting, "高亮", () -> noteHighlight(noteEditor), false);
            LinearLayout font = row(form);
            button(font, "字号", () -> noteSize(noteEditor), false);
            button(font, "字体", () -> noteFont(noteEditor), false);
        }
        final EditText finalDetail = detail;
        final EditText finalSubfield = subfield;
        final EditText finalWeather = moodWeather;
        final EditText finalTemperature = moodTemperature;
        final android.widget.CheckBox finalDone = done;
        LakeDialog.Builder builder = new LakeDialog.Builder(this)
                .setTitle(row == null ? "新建" + LABELS[category] : "编辑记录")
                .setView(scroller).setNegativeButton("取消", null).setPositiveButton("保存", null);
        if (row != null) builder.setNeutralButton("删除", null);
        LakeDialog dialog = builder.create();
        activeEditor = dialog;
        editing = true;
        dialog.setOnDismissListener(v -> {
            activeEditor = null;
            editing = false;
        });
        dialog.show();
        dialog.getButton(LakeDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                String day = LocalDate.parse(value(date).trim()).toString();
                String text = value(title).trim();
                if (text.isEmpty() && !"note".equals(kind)) throw new IllegalArgumentException("请填写标题或心情");
                String now = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
                JSONObject data = new JSONObject(existing.toString());
                data.put("local_date", day).put("created_at", data.optString("created_at", now));
                switch (kind) {
                    case "task":
                        boolean checked = finalDone.isChecked();
                        data.put("title", text).put("quote_id", data.optString("quote_id", ""));
                        data.put("done", checked ? 1 : 0);
                        Object completed = existing.opt("completed_at");
                        data.put("completed_at", !checked ? JSONObject.NULL :
                                completed instanceof String ? completed : now);
                        break;
                    case "mood":
                        String temperature = value(finalTemperature).trim();
                        data.put("mood", text).put("activity", value(finalSubfield)).put("note", value(finalDetail))
                                .put("weather", value(finalWeather).trim()).put("temperature",
                                        temperature.isEmpty() ? JSONObject.NULL : Double.parseDouble(temperature));
                        break;
                    default:
                        data.put("title", text).put("updated_at", now)
                                .put("body_json", noteRuns(finalDetail.getText()).toString());
                }
                save(identifier, revision, kind, data, dialog);
            } catch (Exception error) {
                Toast.makeText(this, error instanceof IllegalArgumentException ? error.getMessage() : "请检查日期和内容格式",
                        Toast.LENGTH_LONG).show();
            }
        });
        if (row != null) dialog.getButton(LakeDialog.BUTTON_NEUTRAL).setOnClickListener(v ->
                new LakeDialog.Builder(this).setTitle("删除这条记录？").setMessage("删除会同步到其他设备。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("删除", (d, w) -> save(identifier, revision, kind, null, dialog)).show());
    }

    private void noteHighlight(EditText editor) {
        String[] names = {"暖黄", "浅绿", "浅粉", "浅蓝", "清除"};
        String[] colors = {"#F9E3AB", "#D4EBCE", "#F3D5DD", "#D6E7FB", ""};
        new LakeDialog.Builder(this).setTitle("高亮颜色")
                .setSwatches(i -> colors[i].isEmpty() ? Color.TRANSPARENT : Color.parseColor(colors[i])).setItems(names,
                (dialog, which) -> formatSelection(editor, "highlight", colors[which])).show();
    }

    private void noteSize(EditText editor) {
        String[] names = {"12", "15", "18", "22", "28"};
        new LakeDialog.Builder(this).setTitle("字号").setItems(names,
                (dialog, which) -> formatSelection(editor, "size", Integer.parseInt(names[which]))).show();
    }

    private void noteFont(EditText editor) {
        String[] names = {"系统默认", "衬线", "等宽"};
        String[] values = {"", "serif", "monospace"};
        new LakeDialog.Builder(this).setTitle("字体").setItems(names,
                (dialog, which) -> formatSelection(editor, "family", values[which])).show();
    }

    private void setTaskDone(JSONObject row, boolean done) {
        if (busy) return;
        try {
            JSONObject data = new JSONObject(row.getJSONObject("data").toString());
            data.put("done", done ? 1 : 0).put("completed_at", done ?
                    LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) : JSONObject.NULL);
            save(row.getString("id"), new long[]{row.getLong("revision")}, "task", data, null);
        } catch (Exception error) {
            Toast.makeText(this, "待办状态无法更新", Toast.LENGTH_SHORT).show();
        }
    }

    private void scheduleEditor(JSONObject row, JSONObject existing, String id, long[] revision) {
        LocalDate initial = section == 1 ? day : LocalDate.now();
        ScheduleSheet sheet = new ScheduleSheet(this, existing, initial, row != null,
                tools.reminderEnabled(id), (date, time, name, note, remind) -> {
            if (busy) return;
            try {
                JSONObject data = new JSONObject().put("title", name).put("note", note)
                        .put("local_date", date.toString()).put("start_time", time == null ? "" : time.format(
                                DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)))
                        .put("created_at", existing.optString("created_at",
                                LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)));
                ScheduleSheet current = (ScheduleSheet) activeEditor;
                current.pending(true);
                save(id, revision, "schedule", data, current, () -> {
                    if (remind) tools.setScheduleReminder(id, data);
                    else tools.clearScheduleReminder(id);
                    if (section == 1) day = date;
                });
            } catch (Exception error) {
                if (activeEditor instanceof ScheduleSheet) {
                    ((ScheduleSheet) activeEditor).pending(false);
                    ((ScheduleSheet) activeEditor).error("日程无法保存");
                }
            }
        }, () -> new LakeDialog.Builder(this).setTitle("删除这条日程？")
                .setMessage("删除会同步到其他设备。").setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) ->
                        save(id, revision, "schedule", null, activeEditor, () -> tools.clearScheduleReminder(id)))
                .show());
        activeEditor = sheet;
        editing = true;
        sheet.setOnDismissListener(dialog -> {
            activeEditor = null;
            editing = false;
        });
        sheet.show();
    }

    private void save(String identifier, long[] revision, String kind, JSONObject data, Dialog dialog) {
        save(identifier, revision, kind, data, dialog, () -> {});
    }

    private void save(String identifier, long[] revision, String kind, JSONObject data, Dialog dialog, Runnable saved) {
        if (busy) return;
        try {
            JSONObject change = new JSONObject().put("id", identifier)
                    .put("kind", kind).put("revision", revision[0])
                    .put("data", data == null ? JSONObject.NULL : data);
            run(() -> fetchPages(change), result -> {
                consume(result);
                long conflictRevision = result.optLong("conflict_revision", -1);
                if (dialog instanceof ScheduleSheet) ((ScheduleSheet) dialog).pending(false);
                if (conflictRevision >= 0 && dialog == null) {
                    Toast.makeText(this, "这条记录已更新，请重试", Toast.LENGTH_SHORT).show();
                    showRecords();
                } else if (conflictRevision >= 0) {
                    new LakeDialog.Builder(this).setTitle("这条记录已在另一台设备更新")
                            .setMessage("你的编辑还在。可查看云端版本，或保留当前内容重新保存。")
                            .setNegativeButton("保留我的编辑", (d, w) -> revision[0] = conflictRevision)
                            .setPositiveButton("查看云端版本", (d, w) -> { dialog.dismiss(); showRecords(); })
                            .show();
                } else {
                    if (dialog != null) dialog.dismiss();
                    saved.run();
                    showRecords();
                }
            });
        } catch (Exception error) {
            if (dialog instanceof ScheduleSheet) ((ScheduleSheet) dialog).pending(false);
            Toast.makeText(this, "记录无法保存", Toast.LENGTH_LONG).show();
        }
    }

    private static final class RunStyle {
        final JSONObject style;
        RunStyle(JSONObject style) { this.style = style; }
    }

    private SpannableStringBuilder noteText(String source) {
        SpannableStringBuilder output = new SpannableStringBuilder();
        try {
            JSONArray runs = new JSONArray(source);
            for (int i = 0; i < runs.length(); i++) {
                JSONObject run = runs.getJSONObject(i);
                int start = output.length();
                output.append(run.optString("text"));
                int end = output.length();
                if (end == start) continue;
                int flags = Spannable.SPAN_EXCLUSIVE_EXCLUSIVE;
                output.setSpan(new RunStyle(run), start, end, flags);
                int style = (run.optBoolean("bold") ? Typeface.BOLD : 0) | (run.optBoolean("italic") ? Typeface.ITALIC : 0);
                if (style != 0) output.setSpan(new StyleSpan(style), start, end, flags);
                int size = Math.max(10, Math.min(48, run.optInt("size", 15)));
                if (size != 15) output.setSpan(new RelativeSizeSpan(size / 15f), start, end, flags);
                String family = run.optString("family");
                if (!family.isEmpty()) output.setSpan(new TypefaceSpan(family), start, end, flags);
                String highlight = run.optString("highlight");
                if (highlight.matches("#[0-9a-fA-F]{6}")) {
                    int color = Color.parseColor(highlight);
                    // Keep the stored highlight unchanged when reading on a dark surface.
                    if (look.dark) color = Appearance.mix(look.page, color, 28);
                    output.setSpan(new BackgroundColorSpan(color), start, end, flags);
                }
            }
        } catch (Exception ignored) { }
        return output;
    }

    private void formatSelection(EditText field, String key, Object value) {
        int start = field.getSelectionStart(), end = field.getSelectionEnd();
        if (start < 0 || end <= start) {
            Toast.makeText(this, "先选中要设置的文字", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Spannable text = field.getText();
            JSONArray updated = new JSONArray();
            for (int from = 0; from < text.length();) {
                int to = text.nextSpanTransition(from, text.length(), RunStyle.class);
                if (from < start && start < to) to = start;
                if (from < end && end < to) to = end;
                RunStyle[] spans = text.getSpans(from, to, RunStyle.class);
                JSONObject style = spans.length == 0 ? new JSONObject() : new JSONObject(spans[spans.length - 1].style.toString());
                if (from >= start && to <= end) style.put(key, value);
                updated.put(style.put("text", text.subSequence(from, to).toString()));
                from = to;
            }
            field.setText(noteText(updated.toString()), TextView.BufferType.EDITABLE);
            field.setSelection(start, end);
        } catch (Exception error) {
            Toast.makeText(this, "无法设置该段格式", Toast.LENGTH_SHORT).show();
        }
    }

    private static JSONArray noteRuns(Spannable text) throws Exception {
        JSONArray runs = new JSONArray();
        for (int start = 0; start < text.length();) {
            int end = text.nextSpanTransition(start, text.length(), RunStyle.class);
            RunStyle[] styles = text.getSpans(start, end, RunStyle.class);
            JSONObject data = styles.length == 0 ? new JSONObject() : new JSONObject(styles[styles.length - 1].style.toString());
            data.put("text", text.subSequence(start, end).toString());
            runs.put(data);
            start = end;
        }
        return runs;
    }
}
