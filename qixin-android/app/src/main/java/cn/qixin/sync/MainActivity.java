package cn.qixin.sync;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.BackgroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.HashMap;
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
    static final int INK = 0xff223e34;
    static final int MUTED = 0xff49645a;
    static final int ACCENT = 0xff386153;
    static final int GOLD = 0xff79512c;
    private static final String[] KINDS = {"task", "schedule", "mood", "note"};
    private static final String[] LABELS = {"待办", "日程", "心情", "随笔"};

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, JSONObject> records = new LinkedHashMap<>();
    private SyncApi api;
    private String token = "";
    private String username = "";
    private long cursor = 0;
    private boolean busy = false;
    private boolean editing = false;
    private AlertDialog activeEditor;
    private int category = 0;
    private int section = 0;
    private LocalDate day = LocalDate.now();
    private YearMonth month = YearMonth.now();
    private int quoteOffset = 0;
    private boolean weekMode = false;
    private boolean authenticating;
    private Glass glass;
    private ToolPages tools;
    private LinearLayout layout;
    private int textScale;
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
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE);
        glass = new Glass(this);
        tools = new ToolPages(this);
        textScale = getPreferences(MODE_PRIVATE).getInt("text-scale", 100);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        showRecords();
        handler.postDelayed(poll, 30000);
    }

    @Override public void onBackPressed() {
        if (authenticating || section != 0) {
            section = 0;
            showRecords();
        } else {
            super.onBackPressed();
        }
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        if (tools != null) tools.close();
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
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    TextView label(LinearLayout target, CharSequence text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size * textScale / 100f);
        view.setTextColor(color);
        view.setPadding(0, dp(5), 0, dp(6));
        target.addView(view);
        return view;
    }

    void screen(String title, String detail) {
        FrameLayout root = new FrameLayout(this);
        root.addView(glass.wallpaper(this), new FrameLayout.LayoutParams(-1, -1));
        layout = column();
        root.addView(layout, new FrameLayout.LayoutParams(-1, -1));
        layout.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                            insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        layout.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        page = column();
        page.setPadding(dp(21), dp(12), dp(21), dp(22));
        scroll.addView(page);
        TextView heading = label(page, title, 35, INK);
        heading.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        heading.setPadding(0, dp(7), 0, 0);
        status = label(page, detail, 13, MUTED);
        status.setPadding(0, dp(4), 0, dp(16));
        setContentView(root);
        layout.requestApplyInsets();
    }

    LinearLayout page() { return page; }
    boolean signedIn() { return !token.isEmpty(); }
    String person() { return username; }
    Map<String, JSONObject> records() { return records; }
    void scale(int percent) {
        textScale = percent;
        getPreferences(MODE_PRIVATE).edit().putInt("text-scale", percent).apply();
        tools.settings();
    }

    LinearLayout card(LinearLayout parent) {
        LinearLayout card = glass.pane(this, dp(24), true);
        card.setPadding(dp(16), dp(10), dp(16), dp(12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(4), 0, dp(9));
        parent.addView(card, params);
        return card;
    }

    TextView title(LinearLayout parent, String text) {
        TextView view = label(parent, text, 19, INK);
        view.setTypeface(Typeface.create("serif", Typeface.BOLD));
        return view;
    }

    LinearLayout row(LinearLayout parent) {
        LinearLayout row = new LinearLayout(this);
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private void navigation() {
        LinearLayout nav = glass.pane(this, dp(27), true);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setPadding(dp(5), dp(4), dp(2), dp(4));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(15), dp(3), dp(15), dp(8));
        layout.addView(nav, lp);
        String[] names = {"今日", "日历", "随笔", "工具"};
        for (int i = 0; i < names.length; i++) {
            int target = i;
            button(nav, names[i], () -> { section = target; showRecords(); }, section == i);
        }
    }

    void toolScreen(String title, String detail) {
        section = 3;
        authenticating = false;
        screen(title, detail);
        navigation();
    }

    void login() { showLogin(false, ""); }
    void logout() { signOut(); }
    void syncNow() { refresh(true); }

    Button button(LinearLayout target, String title, Runnable action, boolean filled) {
        Button view = new Button(this);
        view.setText(title);
        view.setTextSize(15);
        view.setAllCaps(false);
        view.setTextColor(filled ? Color.WHITE : INK);
        view.setStateListAnimator(null);
        view.setPadding(dp(3), 0, dp(3), 0);
        view.setBackground(background(filled ? ACCENT : 0x91f8fbf5, 16));
        view.setMinHeight(dp(48));
        view.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = target.getOrientation() == LinearLayout.HORIZONTAL
                ? new LinearLayout.LayoutParams(0, dp(48), 1)
                : new LinearLayout.LayoutParams(-1, dp(48));
        lp.setMargins(0, dp(5), target.getOrientation() == LinearLayout.HORIZONTAL ? dp(5) : 0, dp(5));
        target.addView(view, lp);
        return view;
    }

    EditText field(LinearLayout parent, String name, String value, int type, boolean multiline) {
        label(parent, name, 15, INK);
        EditText entry = new EditText(this);
        entry.setTextColor(INK);
        entry.setTextSize(16);
        entry.setInputType(type | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        entry.setSingleLine(!multiline);
        entry.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        entry.setPadding(dp(12), dp(10), dp(12), dp(10));
        entry.setBackground(background(0xffffffff, 10));
        entry.setMinHeight(dp(multiline ? 120 : 48));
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
                    api = endpoint;
                    token = result.optString("token");
                    username = result.optString("username");
                    getPreferences(MODE_PRIVATE).edit().putString("origin", api.origin).apply();
                    showRecords();
                    refresh(true);
                });
            } catch (Exception error) {
                status.setText("请输入有效的同步服务器地址");
            }
        }, true);
        button(form, register ? "返回登录" : "使用邀请码注册", () -> {
            if (!busy) showLogin(!register, "");
        }, false);
        button(form, "返回栖心", () -> { if (!busy) showRecords(); }, false);
    }

    void showRecords() {
        authenticating = false;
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

    private void newRecord(int kind) {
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

    private void drawToday() {
        LocalDate today = LocalDate.now();
        JSONObject quote = tools.quote(today, quoteOffset);
        LinearLayout reading = card(page);
        title(reading, "今日一签");
        TextView text = label(reading, quote.optString("text", "留一点时间，听见自己。"), 23, INK);
        text.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        text.setLineSpacing(dp(4), 1f);
        label(reading, quote.optString("source"), 13, GOLD);
        String explanation = quote.optString("explanation");
        if (!explanation.isEmpty()) label(reading, explanation, 14, INK);
        button(reading, "换一签", () -> { quoteOffset++; showRecords(); }, false);

        LinearLayout actions = row(page);
        button(actions, "记心情", () -> newRecord(2), true);
        button(actions, "加待办", () -> newRecord(0), false);
        button(actions, "加日程", () -> newRecord(1), false);
        if (!signedIn()) {
            LinearLayout account = card(page);
            title(account, "设备同步");
            label(account, "登录后可查看电脑上的待办和日程。", 14, MUTED);
            button(account, "登录或注册", this::login, false);
        } else {
            drawList("今日待办", listed("task", today), "今天还没有待办。");
            drawList("今日日程", listed("schedule", today), "今天还没有安排。");
        }
        LinearLayout weather = card(page);
        title(weather, "本地天气");
        label(weather, tools.weatherText(), 14, MUTED);
        button(weather, "查看天气", tools::weather, false);
    }

    private void drawCalendar() {
        LinearLayout calendar = card(page);
        title(calendar, month.format(DateTimeFormatter.ofPattern("yyyy 年 M 月")));
        LinearLayout controls = row(calendar);
        button(controls, "‹ 上一页", () -> shiftCalendar(-1), false);
        button(controls, weekMode ? "周视图" : "月视图", () -> { weekMode = !weekMode; showRecords(); }, false);
        button(controls, "下一页 ›", () -> shiftCalendar(1), false);
        LinearLayout weekdays = row(calendar);
        for (String name : new String[]{"一","二","三","四","五","六","日"}) {
            TextView label = new TextView(this);
            label.setText(name);
            label.setTextColor(MUTED);
            label.setGravity(android.view.Gravity.CENTER);
            weekdays.addView(label, new LinearLayout.LayoutParams(0, dp(28), 1));
        }
        LocalDate first = weekMode ? day : month.atDay(1);
        LocalDate start = first.minusDays(first.getDayOfWeek().getValue() - 1);
        Map<String, Integer> dots = new HashMap<>();
        for (JSONObject record : records.values()) {
            JSONObject data = record.optJSONObject("data");
            String kind = record.optString("kind");
            if (data != null && ("mood".equals(kind) || "schedule".equals(kind)))
                dots.merge(data.optString("local_date"), 1, Integer::sum);
        }
        int cellCount = weekMode ? 7 : ((month.atDay(1).getDayOfWeek().getValue() - 1 + month.lengthOfMonth() + 6) / 7) * 7;
        LinearLayout cells = null;
        for (int i = 0; i < cellCount; i++) {
            if (i % 7 == 0) cells = row(calendar);
            LocalDate date = start.plusDays(i);
            boolean selected = date.equals(day);
            int count = dots.getOrDefault(date.toString(), 0);
            TextView cell = new TextView(this);
            cell.setText(date.getDayOfMonth() + (count == 0 ? "" : "\n·"));
            cell.setGravity(android.view.Gravity.CENTER);
            cell.setTextColor(selected ? Color.WHITE : month.equals(YearMonth.from(date)) ? INK : MUTED);
            cell.setBackground(background(selected ? ACCENT : 0x65ffffff, 10));
            cell.setContentDescription(date + (count > 0 ? "，" + count + " 条活动或心情" : ""));
            cell.setFocusable(true);
            cell.setOnClickListener(v -> { day = date; month = YearMonth.from(day); showRecords(); });
            LinearLayout.LayoutParams gridParams = new LinearLayout.LayoutParams(0, dp(44), 1);
            gridParams.setMargins(dp(1), dp(1), dp(1), dp(1));
            cells.addView(cell, gridParams);
        }
        LinearLayout actions = row(page);
        button(actions, "新建日程", () -> newRecord(1), true);
        button(actions, "记录心情", () -> newRecord(2), false);
        drawList(day.format(DateTimeFormatter.ofPattern("M月d日")) + "日程", listed("schedule", day), "这天没有日程。");
        drawList("当日心情", listed("mood", day), "这天没有心情记录。");
        List<JSONObject> notes = listed("note", day);
        if (!notes.isEmpty()) drawList("这天的随笔", notes, "");
    }

    private void shiftCalendar(int amount) {
        if (weekMode) day = day.plusWeeks(amount);
        else day = month.plusMonths(amount).atDay(1);
        month = YearMonth.from(day);
        showRecords();
    }

    private void drawNotes() {
        button(page, "写一篇随笔", () -> newRecord(3), true);
        drawList("我的随笔", listed("note", null), "保存的随笔会在这里显示。");
    }

    private void drawList(String heading, List<JSONObject> visible, String empty) {
        LinearLayout list = card(page);
        title(list, heading);
        if (visible.isEmpty()) label(list, empty, 14, MUTED);
        for (JSONObject row : visible) {
            JSONObject data = row.optJSONObject("data");
            LinearLayout item = column();
            item.setPadding(dp(11), dp(6), dp(11), dp(6));
            item.setBackground(background(0x90ffffff, 15));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, dp(5), 0, dp(4));
            list.addView(item, lp);
            String kind = row.optString("kind");
            String name = data.optString(kind.equals("mood") ? "mood" : "title");
            if (name.isEmpty()) name = "未命名随笔";
            if (data.optInt("done") == 1) name = "✓ " + name;
            label(item, name, 17, INK).setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            String detail = data.optString("local_date");
            String time = data.optString("start_time");
            if (!time.isEmpty()) detail += "  " + time;
            if (!data.optString("activity").isEmpty()) detail += "  " + data.optString("activity");
            label(item, detail, 12, MUTED);
            CharSequence preview = kind.equals("note") ? noteText(data.optString("body_json")) : data.optString("note");
            if (preview.length() > 0) {
                TextView brief = label(item, preview, 14, INK);
                brief.setMaxLines(3);
                brief.setEllipsize(android.text.TextUtils.TruncateAt.END);
            }
            item.setContentDescription(name + "，打开编辑");
            item.setOnClickListener(v -> { if (!busy) editor(row); });
            item.setFocusable(true);
            if ("schedule".equals(kind) && !time.isEmpty())
                button(item, "设手机提醒", () -> tools.remindSchedule(row), false);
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
            JSONObject known = records.get(id);
            if (known != null && known.optLong("revision") > row.optLong("revision")) continue;
            if (row.isNull("data")) records.remove(id);
            else records.put(id, row);
        }
    }

    private JSONObject fetchPages(JSONObject change) throws Exception {
        long after = cursor;
        JSONArray pages = new JSONArray();
        JSONArray changes = change == null ? new JSONArray() : new JSONArray().put(change);
        JSONObject result;
        long conflictRevision = -1;
        do {
            result = api.post("/v1/sync", new JSONObject().put("after", after).put("changes", changes), token);
            JSONArray outcomes = result.getJSONArray("results");
            for (int i = 0; i < outcomes.length(); i++) {
                JSONObject outcome = outcomes.getJSONObject(i);
                if (!outcome.getBoolean("applied"))
                    conflictRevision = outcome.getJSONObject("row").getLong("revision");
            }
            JSONArray rows = result.getJSONArray("rows");
            for (int i = 0; i < rows.length(); i++) pages.put(rows.getJSONObject(i));
            after = result.getLong("after");
            changes = new JSONArray();
        } while (result.optBoolean("more"));
        return new JSONObject().put("rows", pages).put("after", after).put("conflict_revision", conflictRevision);
    }

    private void consume(JSONObject result) {
        applyRows(result.optJSONArray("rows"));
        cursor = result.optLong("after", cursor);
    }

    private void refresh(boolean visible) {
        if (busy || token.isEmpty()) return;
        if (visible) status.setText("正在同步…");
        run(() -> fetchPages(null), result -> {
            consume(result);
            if (!authenticating && section != 3 && (visible || result.optJSONArray("rows").length() > 0))
                showRecords();
            else if (visible && section == 3) status.setText("已与云端同步");
        });
    }

    private void signOut() {
        if (busy) return;
        run(() -> api.post("/v1/logout", new JSONObject(), token), result -> clearSession("已退出账号。"));
    }

    private void clearSession(String message) {
        if (activeEditor != null) activeEditor.dismiss();
        token = "";
        username = "";
        cursor = 0;
        records.clear();
        showLogin(false, message);
    }

    private void editor(JSONObject row) {
        String kind = row == null ? KINDS[category] : row.optString("kind");
        JSONObject existing = row == null ? new JSONObject() : row.optJSONObject("data");
        String identifier = row == null ? UUID.randomUUID().toString().replace("-", "") : row.optString("id");
        long[] revision = {row == null ? 0 : row.optLong("revision")};
        LinearLayout form = column();
        form.setPadding(dp(18), 0, dp(18), dp(12));
        ScrollView scroller = new ScrollView(this);
        scroller.addView(form);
        EditText date = field(form, "日期（YYYY-MM-DD）", existing.optString("local_date", (section == 1 ? day : LocalDate.now()).toString()), 1, false);
        EditText title = field(form, kind.equals("mood") ? "心情" : "标题", existing.optString(
                kind.equals("mood") ? "mood" : "title"), 1, false);
        EditText detail = null;
        EditText subfield = null;
        android.widget.CheckBox done = null;
        if ("task".equals(kind)) {
            done = new android.widget.CheckBox(this);
            done.setText("已完成");
            done.setChecked(existing.optInt("done") == 1);
            form.addView(done);
        } else if ("schedule".equals(kind) || "mood".equals(kind)) {
            boolean schedule = "schedule".equals(kind);
            String key = schedule ? "start_time" : "activity";
            subfield = field(form, schedule ? "开始时间（HH:MM，可留空）" : "活动", existing.optString(key), 1, false);
            detail = field(form, "备注", existing.optString("note"), 1, true);
            if ("mood".equals(kind)) {
                button(form, "选择心情", () -> new AlertDialog.Builder(this).setTitle("今天感觉如何")
                        .setItems(tools.moods(), (alert, index) -> title.setText(tools.moods()[index])).show(), false);
            }
        } else {
            detail = field(form, "正文", "", 1, true);
            detail.setText(noteText(existing.optString("body_json")), TextView.BufferType.EDITABLE);
            EditText noteEditor = detail;
            LinearLayout formatting = row(form);
            button(formatting, "粗体", () -> formatSelection(noteEditor, "bold", true), false);
            button(formatting, "斜体", () -> formatSelection(noteEditor, "italic", true), false);
            button(formatting, "高亮", () -> formatSelection(noteEditor, "highlight", "#F9E3AB"), false);
        }
        final EditText finalDetail = detail;
        final EditText finalSubfield = subfield;
        final android.widget.CheckBox finalDone = done;
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(row == null ? "新建" + LABELS[category] : "编辑记录")
                .setView(scroller).setNegativeButton("取消", null).setPositiveButton("保存", null);
        if (row != null) builder.setNeutralButton("删除", null);
        AlertDialog dialog = activeEditor = builder.create();
        editing = true;
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(v -> {
            activeEditor = null;
            editing = false;
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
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
                    case "schedule":
                        data.put("title", text).put("note", value(finalDetail));
                        String time = value(finalSubfield).trim();
                        if (!time.isEmpty() && !time.matches("(?:[01][0-9]|2[0-3]):[0-5][0-9]")) {
                            throw new IllegalArgumentException("时间格式应为 HH:MM");
                        }
                        data.put("start_time", time);
                        break;
                    case "mood":
                        data.put("mood", text).put("activity", value(finalSubfield))
                                .put("note", value(finalDetail)).put("weather", data.optString("weather", ""))
                                .put("temperature", data.has("temperature") ? data.get("temperature") : JSONObject.NULL);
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
        if (row != null) dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v ->
                new AlertDialog.Builder(this).setTitle("删除这条记录？").setMessage("删除会同步到其他设备。")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("删除", (d, w) -> save(identifier, revision, kind, null, dialog)).show());
    }

    private void save(String identifier, long[] revision, String kind, JSONObject data, AlertDialog dialog) {
        if (busy) return;
        try {
            JSONObject change = new JSONObject().put("id", identifier)
                    .put("kind", kind).put("revision", revision[0])
                    .put("data", data == null ? JSONObject.NULL : data);
            run(() -> fetchPages(change), result -> {
                consume(result);
                long conflictRevision = result.optLong("conflict_revision", -1);
                if (conflictRevision >= 0) {
                    new AlertDialog.Builder(this).setTitle("这条记录已在另一台设备更新")
                            .setMessage("你的编辑还在。可查看云端版本，或保留当前内容重新保存。")
                            .setNegativeButton("保留我的编辑", (d, w) -> revision[0] = conflictRevision)
                            .setPositiveButton("查看云端版本", (d, w) -> { dialog.dismiss(); showRecords(); })
                            .show();
                } else {
                    dialog.dismiss();
                    showRecords();
                }
            });
        } catch (Exception error) {
            Toast.makeText(this, "记录无法保存", Toast.LENGTH_LONG).show();
        }
    }

    private static final class RunStyle {
        final JSONObject style;
        RunStyle(JSONObject style) { this.style = style; }
    }

    private static SpannableStringBuilder noteText(String source) {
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
                if (highlight.matches("#[0-9a-fA-F]{6}"))
                    output.setSpan(new BackgroundColorSpan(Color.parseColor(highlight)), start, end, flags);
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
