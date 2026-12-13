package cn.qixin.sync;

import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class FriendsPage {
    private enum Page { CONTACTS, CHAT, SCHEDULE }

    private final MainActivity app;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private Page page = Page.CONTACTS;
    private String peer = "";
    private String draft = "";
    private String pendingBody = "";
    private String pendingNonce = "";
    private String notice = "";
    private JSONObject data = new JSONObject();
    private boolean active;
    private boolean busy;
    private boolean expanded;
    private boolean older;
    private boolean scrollAfterSend;
    private boolean closed;
    private long generation;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!active || closed) return;
            if (app.isFriendsScreen() && app.signedIn() && !busy && !older && draft.isEmpty() && page != Page.SCHEDULE) refresh(false);
            handler.postDelayed(this, 6500);
        }
    };

    FriendsPage(MainActivity app) { this.app = app; }

    void resume() {
        active = true;
        handler.removeCallbacks(poll);
        handler.postDelayed(poll, 6500);
    }

    void suspend() {
        active = false;
        handler.removeCallbacks(poll);
    }

    void close() {
        closed = true;
        handler.removeCallbacksAndMessages(null);
        network.shutdownNow();
    }

    void reset() {
        generation++;
        busy = false;
        peer = "";
        draft = "";
        pendingBody = "";
        pendingNonce = "";
        page = Page.CONTACTS;
        data = new JSONObject();
        notice = "";
        older = false;
        scrollAfterSend = false;
    }

    void open() {
        draw();
        if (app.signedIn() && !busy) refresh(true);
    }

    private void draw() {
        app.friendsScreen(page == Page.CONTACTS ? "" : peer);
        if (!app.signedIn()) {
            LinearLayout card = app.card(app.page());
            app.label(card, "用栖心账号添加好友、发送消息和分享日程。", 16, MainActivity.INK);
            app.button(card, "连接云服务器并登录", app::login, true);
            return;
        }
        if (page == Page.CONTACTS) {
            LinearLayout actions = app.row(app.page());
            app.button(actions, "添加好友", this::invite, true).setEnabled(!busy);
            app.button(actions, "刷新", () -> refresh(true), false).setEnabled(!busy);
        } else {
            LinearLayout actions = app.row(app.page());
            app.button(actions, "‹ 好友列表", () -> switchPage(Page.CONTACTS, ""), false);
            Page target = page == Page.CHAT ? Page.SCHEDULE : Page.CHAT;
            app.button(actions, target == Page.SCHEDULE ? "时间表" : "私聊", () -> switchPage(target, peer), true);
        }
        if (!notice.isEmpty()) app.label(app.page(), notice, 14, MainActivity.MUTED);
        switch (page) {
            case CONTACTS: drawContacts(); break;
            case CHAT: drawChat(); break;
            case SCHEDULE: drawSchedule(); break;
        }
    }

    private void switchPage(Page target, String person) {
        generation++;
        busy = false;
        if (!peer.equals(person) && target != Page.CONTACTS) {
            draft = "";
            pendingBody = "";
            pendingNonce = "";
        }
        page = target;
        if (target != Page.CONTACTS) peer = person;
        data = new JSONObject();
        notice = "";
        expanded = false;
        older = false;
        open();
    }

    private void drawContacts() {
        JSONArray people = data.optJSONArray("contacts");
        if (people == null || people.length() == 0) {
            app.label(app.card(app.page()), "按栖心用户名添加好友。对方接受后，即可私聊或共享日程。", 15, MainActivity.MUTED);
            return;
        }
        for (int i = 0; i < people.length(); i++) {
            JSONObject item = people.optJSONObject(i);
            if (item == null) continue;
            String person = item.optString("user");
            LinearLayout card = app.card(app.page());
            app.title(card, person);
            LinearLayout actions = app.row(card);
            switch (item.optString("state")) {
                case "friend":
                    app.button(actions, "私聊", () -> switchPage(Page.CHAT, person), true);
                    app.button(actions, "时间表", () -> switchPage(Page.SCHEDULE, person), false);
                    app.button(actions, "移除", () -> confirmRemove(person), false);
                    break;
                case "received":
                    app.button(actions, "接受邀请", () -> mutate("accept", person, "已添加好友"), true);
                    app.button(actions, "拒绝", () -> mutate("remove", person, "已拒绝邀请"), false);
                    break;
                default:
                    app.label(card, "等待对方接受", 13, MainActivity.MUTED);
                    app.button(card, "取消邀请", () -> mutate("remove", person, "已取消邀请"), false);
            }
        }
    }

    private void confirmRemove(String person) {
        new AlertDialog.Builder(app).setTitle("移除 " + person + "？")
                .setMessage("双方的私聊记录和时间表分享将一起删除。")
                .setNegativeButton("取消", null)
                .setPositiveButton("移除", (dialog, which) -> mutate("remove", person, "已移除好友")).show();
    }

    private void invite() {
        EditText name = new EditText(app);
        name.setSingleLine();
        name.setHint("栖心用户名");
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        AlertDialog dialog = new AlertDialog.Builder(app).setTitle("添加好友").setView(name)
                .setNegativeButton("取消", null).setPositiveButton("发送邀请", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String user = MainActivity.value(name).trim();
            if (!user.matches("[A-Za-z0-9][A-Za-z0-9_.-]{2,31}")) {
                name.setError("请输入正确的栖心用户名");
                return;
            }
            dialog.dismiss();
            mutate("invite", user, "好友邀请已发送");
        });
    }

    private void drawChat() {
        JSONArray messages = data.optJSONArray("messages");
        if (data.optBoolean("more") && messages != null && messages.length() > 0) {
            JSONObject first = messages.optJSONObject(0);
            app.button(app.page(), "较早的消息", () -> {
                older = true;
                ask(request("chat", peer, "before", first.optLong("seq")), result -> data = result, true);
            }, false);
        }
        if (older) app.button(app.page(), "回到最新消息", () -> { older = false; refresh(true); }, false);
        if (messages != null) for (int i = 0; i < messages.length(); i++) {
            JSONObject message = messages.optJSONObject(i);
            if (message == null) continue;
            LinearLayout card = app.card(app.page());
            boolean mine = message.optBoolean("mine");
            String time = Instant.ofEpochSecond(message.optLong("sent")).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"));
            app.label(card, (mine ? "你" : peer) + " · " + time, 13, MainActivity.MUTED);
            app.label(card, message.optString("body"), 16, MainActivity.INK).setTextIsSelectable(true);
        }
        LinearLayout compose = app.card(app.page());
        EditText input = app.field(compose, "消息", draft, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, true);
        input.setMinHeight(app.dp(58));
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4000)});
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { draft = text.toString(); }
            @Override public void afterTextChanged(Editable text) {}
        });
        app.button(compose, "发送消息", () -> send(input), true).setEnabled(!busy);
    }

    private void send(EditText input) {
        String body = MainActivity.value(input).trim();
        if (body.isEmpty()) { input.setError("请输入消息"); return; }
        if (!body.equals(pendingBody)) {
            pendingBody = body;
            pendingNonce = UUID.randomUUID().toString().replace("-", "");
        }
        String person = peer;
        ask(request("send", person, "body", body, "nonce", pendingNonce), result -> {
            if (draft.trim().equals(body)) draft = "";
            pendingBody = "";
            pendingNonce = "";
            older = false;
            scrollAfterSend = true;
            refresh(true);
        }, true);
    }

    private void drawSchedule() {
        JSONObject sent = data.optJSONObject("outgoing");
        LinearLayout own = app.card(app.page());
        app.title(own, "我分享的时间表");
        app.label(own, sent == null ? "还没有向这位好友分享日程。" : range(sent), 14, MainActivity.MUTED);
        LinearLayout controls = app.row(own);
        app.button(controls, sent == null ? "选择日期并分享" : "调整分享日期", this::share, true).setEnabled(!busy);
        if (sent != null) app.button(controls, "停止分享", () -> mutate("unshare", peer, "已停止分享"), false).setEnabled(!busy);

        LinearLayout received = app.card(app.page());
        app.title(received, peer + " 的时间表");
        JSONObject share = data.optJSONObject("incoming");
        if (share == null) {
            app.label(received, "对方还没有向你分享日程。", 14, MainActivity.MUTED);
            app.button(received, "刷新时间表", () -> refresh(true), false);
            return;
        }
        JSONArray events = share.optJSONArray("events");
        int count = events == null ? 0 : events.length();
        app.label(received, range(share) + " · " + count + " 项日程", 14, MainActivity.MUTED);
        Button handle = app.button(received, expanded ? "收起详细时间表  ↑" : "下拉展开详细时间表  ↓", () -> {}, true);
        LinearLayout content = app.column();
        received.addView(content);
        String lastDate = "";
        for (int i = 0; i < count; i++) {
            JSONObject event = events.optJSONObject(i);
            if (event == null) continue;
            String date = event.optString("local_date");
            if (!date.equals(lastDate)) {
                app.title(content, date);
                lastDate = date;
            }
            String start = event.optString("start_time");
            app.label(content, (start.isEmpty() ? "全天" : start) + "  ·  " + event.optString("title"), 15, MainActivity.INK);
        }
        if (count == 0) app.label(content, "这个范围内没有日程。", 14, MainActivity.MUTED);
        if (share.optBoolean("more")) app.label(content, "当前显示前 120 项日程。", 13, MainActivity.MUTED);
        content.setVisibility(expanded ? View.VISIBLE : View.GONE);
        installDisclosure(handle, content);
        app.button(received, "刷新时间表", () -> refresh(true), false);
    }

    private static String range(JSONObject share) {
        return share.optString("starts") + " 至 " + share.optString("ends");
    }

    private void installDisclosure(Button handle, LinearLayout content) {
        final ValueAnimator[] running = {null};
        final Runnable toggle = () -> {
            int start = content.getVisibility() == View.VISIBLE ? content.getHeight() : 0;
            expanded = !expanded;
            handle.setText(expanded ? "收起详细时间表  ↑" : "下拉展开详细时间表  ↓");
            if (running[0] != null) running[0].cancel();
            if (!ValueAnimator.areAnimatorsEnabled()) {
                content.setVisibility(expanded ? View.VISIBLE : View.GONE);
                return;
            }
            content.setVisibility(View.VISIBLE);
            content.measure(View.MeasureSpec.makeMeasureSpec(handle.getWidth(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int end = expanded ? content.getMeasuredHeight() : 0;
            ValueAnimator animator = ValueAnimator.ofInt(start, end);
            running[0] = animator;
            animator.setInterpolator(new DecelerateInterpolator(1.5f));
            animator.setDuration(250);
            animator.addUpdateListener(tick -> {
                int height = (int) tick.getAnimatedValue();
                content.getLayoutParams().height = height;
                content.setAlpha(Math.max(0.15f, (float) height / Math.max(1, Math.max(start, end))));
                if (tick.getAnimatedFraction() >= 1) {
                    content.getLayoutParams().height = -2;
                    content.setAlpha(1f);
                    if (!expanded) content.setVisibility(View.GONE);
                }
                content.requestLayout();
            });
            animator.start();
        };
        handle.setOnClickListener(view -> toggle.run());
        int slop = ViewConfiguration.get(app).getScaledTouchSlop();
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float down;
            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        down = event.getRawY();
                        view.getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    case MotionEvent.ACTION_MOVE: return true;
                    case MotionEvent.ACTION_UP:
                        view.getParent().requestDisallowInterceptTouchEvent(false);
                        float movement = event.getRawY() - down;
                        if (Math.abs(movement) < slop || (movement > 0 && !expanded) || (movement < 0 && expanded))
                            view.performClick();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        view.getParent().requestDisallowInterceptTouchEvent(false);
                        return true;
                    default: return false;
                }
            }
        });
    }

    private void share() {
        LocalDate today = LocalDate.now();
        datePicker(today, "分享起始日期", start -> datePicker(start.plusDays(6), "分享结束日期", end -> {
            if (end.isBefore(start) || end.isAfter(start.plusDays(30))) {
                notice = "请选择有效日期，最多分享 31 天";
                draw();
                return;
            }
            new AlertDialog.Builder(app).setTitle("与 " + peer + " 共享时间表？")
                    .setMessage(start + " 至 " + end + " 的日程标题、日期和时间会对这位好友可见。")
                    .setNegativeButton("取消", null).setPositiveButton("共享", (dialog, which) ->
                            ask(request("share", peer, "starts", start.toString(), "ends", end.toString()),
                                    result -> { notice = "已共享时间表"; refresh(false); }, true)).show();
        }));
    }

    private void datePicker(LocalDate initial, String title, Consumer<LocalDate> select) {
        DatePickerDialog dialog = new DatePickerDialog(app, (view, y, m, d) -> select.accept(LocalDate.of(y, m+1, d)),
                initial.getYear(), initial.getMonthValue()-1, initial.getDayOfMonth());
        dialog.setTitle(title);
        dialog.show();
    }

    private void mutate(String action, String person, String success) {
        ask(request(action, person), result -> { notice = success; refresh(false); }, true);
    }

    private void refresh(boolean visible) {
        String action = page == Page.CONTACTS ? "contacts" : page == Page.CHAT ? "chat" : "schedule";
        ask(request(action, peer), result -> data = result, visible);
    }

    private static JSONObject request(String action, String recipient, Object... extra) {
        try {
            JSONObject request = new JSONObject().put("action", action).put("user", recipient);
            for (int i = 0; i < extra.length; i += 2) request.put((String) extra[i], extra[i+1]);
            return request;
        } catch (JSONException impossible) { throw new IllegalArgumentException(impossible); }
    }

    private void ask(JSONObject dataToSend, Consumer<JSONObject> success, boolean redraw) {
        if (busy || !app.signedIn() || closed) return;
        String account = app.socialSession();
        Callable<JSONObject> request = app.socialRequest(dataToSend);
        long stamp = generation;
        busy = true;
        if (redraw) { notice = "正在连接…"; draw(); }
        network.execute(() -> {
            JSONObject reply = null;
            String problem = null;
            try { reply = request.call(); }
            catch (SyncApi.Failure error) {
                problem = error.status == 404 && "地址不存在".equals(error.getMessage())
                        ? "当前同步服务器需升级后才能使用好友功能。" : error.getMessage();
            } catch (Exception error) { problem = "无法连接服务器，请重试。"; }
            JSONObject result = reply;
            String failure = problem;
            handler.post(() -> {
                if (closed || generation != stamp || !account.equals(app.socialSession())) return;
                busy = false;
                String previous = data.toString();
                if (failure != null) {
                    notice = failure;
                } else {
                    if (redraw || "无法连接服务器，请重试。".equals(notice)) notice = "";
                    success.accept(result);
                }
                if (app.isFriendsScreen() && (redraw || failure != null || !data.toString().equals(previous))) {
                    draw();
                    if (scrollAfterSend && "chat".equals(dataToSend.optString("action"))) {
                        scrollAfterSend = false;
                        app.scrollPageToEnd();
                    }
                }
            });
        });
    }
}
