package cn.qixin.sync;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteException;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.format.DateUtils;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class AiChat {
    static final int FILE_PICKER = 52;

    private final MainActivity app;
    private final SharedPreferences preferences;
    private final SavedSession secrets;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ChatStore store;
    private final List<ChatStore.Turn> turns = new ArrayList<>();
    private final Runnable draftSaver = this::saveDraft;
    private final List<AiAttachment> files = new ArrayList<>();
    private AiApi.Config config;
    private String draft = "";
    private String status = "";
    private boolean sending;
    private boolean reading;
    private volatile boolean closed;
    private boolean started;
    private boolean loading;
    private boolean hasOlder;
    private long active;
    private String savedDraft = "";
    private LinearLayout transcript;
    private LinearLayout attachments;
    private TextView notice;
    private EditText input;
    private Button sendButton;
    private Button filesButton;
    private Button settingsButton;
    private Button historyButton;
    private Button newButton;
    private Button workspaceButton;

    AiChat(MainActivity app) {
        this.app = app;
        store = new ChatStore(app.getApplicationContext());
        preferences = app.getSharedPreferences("qixin-ai", Context.MODE_PRIVATE);
        secrets = new SavedSession(preferences, "qixin-ai-api");
        try {
            String address = preferences.getString("origin", "");
            String model = preferences.getString("cloud-user", "");
            if (!address.isEmpty() && !model.isEmpty()) {
                String key = secrets.load(address, model);
                if (!key.isEmpty()) config = new AiApi.Config(address, model, key);
            }
        } catch (Exception error) {
            secrets.clear();
            status = "无法读取已保存的密钥，请重新配置 API。";
        }
    }

    void close() {
        saveDraft();
        closed = true;
        main.removeCallbacksAndMessages(null);
        worker.execute(store::close);
        worker.shutdown();
    }

    void saveDraft() {
        main.removeCallbacks(draftSaver);
        if (closed || sending || active == 0 || draft.equals(savedDraft)) return;
        long id = active;
        String text = draft;
        savedDraft = text;
        worker.execute(() -> {
            try { store.saveDraft(id, text); }
            catch (SQLiteException error) {
                main.post(() -> {
                    if (closed || id != active || !text.equals(savedDraft)) return;
                    savedDraft = null;
                    status = "草稿暂时无法保存";
                    refresh();
                });
            }
        });
    }

    void show() {
        if (!started) {
            started = true;
            loadConversation(store::resume);
        }
        app.aiScreen();
        transcript = app.page();

        LinearLayout head = app.chatHeader();
        head.setPadding(app.dp(10), app.dp(1), app.dp(6), app.dp(1));
        LinearLayout bar = app.row(head);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView mark = app.label(bar, "栖", 16, app.look.accent);
        mark.setGravity(Gravity.CENTER);
        mark.setTypeface(app.look.face(app, true), Typeface.BOLD);
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        mark.setPadding(0, 0, 0, 0);
        mark.setBackground(app.background(app.look.soft, 13));
        bar.setWeightSum(1);
        LinearLayout.LayoutParams markSize = new LinearLayout.LayoutParams(app.dp(36), app.dp(36));
        markSize.setMarginEnd(app.dp(8));
        mark.setLayoutParams(markSize);

        LinearLayout identity = app.column();
        bar.addView(identity, new LinearLayout.LayoutParams(0, -2, 1));
        TextView name = app.label(identity, "栖心 AI", 18, app.look.ink);
        name.setTypeface(app.look.face(app, true), Typeface.BOLD);
        name.setPadding(0, 0, 0, 0);
        TextView model = app.label(identity, config == null ? "连接 API 开始聊天" : config.model, 11, app.look.muted);
        model.setSingleLine(true);
        model.setEllipsize(TextUtils.TruncateAt.END);
        model.setPadding(0, 0, 0, 0);
        historyButton = compactButton(bar, "历史", this::history);
        historyButton.setContentDescription("历史会话");
        newButton = compactButton(bar, "新对话", () -> switchConversation(0));

        LinearLayout compose = app.chatComposer();
        compose.setPadding(app.dp(10), app.dp(4), app.dp(10), app.dp(3));
        notice = app.label(compose, "", 13, app.look.muted);
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        notice.setPadding(app.dp(5), 0, app.dp(5), app.dp(2));
        attachments = app.column();
        compose.addView(attachments);

        LinearLayout message = app.row(compose);
        message.setGravity(Gravity.BOTTOM);
        input = new EditText(app);
        int type = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
        input.setInputType(type);
        input.setTextColor(app.look.ink);
        input.setHintTextColor(app.look.muted);
        app.look.text(input, 16, false);
        input.setHintTextColor(app.look.muted);
        input.setHint("输入消息");
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setPadding(app.dp(10), app.dp(11), app.dp(8), app.dp(10));
        input.setBackground(app.background(app.look.field, 16));
        input.setMinHeight(app.dp(48));
        input.setMaxLines(4);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12000)});
        input.setText(draft);
        input.setSelection(input.length());
        LinearLayout.LayoutParams entrySize = new LinearLayout.LayoutParams(0, -2, 1);
        entrySize.setMargins(0, app.dp(5), app.dp(6), app.dp(5));
        message.addView(input, entrySize);
        sendButton = app.button(message, "发送", this::send, true);
        sendButton.setLayoutParams(new LinearLayout.LayoutParams(app.dp(62), app.dp(48)));
        LinearLayout.LayoutParams sendSize = (LinearLayout.LayoutParams) sendButton.getLayoutParams();
        sendSize.bottomMargin = app.dp(5);

        LinearLayout tools = app.row(compose);
        filesButton = compactButton(tools, "添加附件", this::pickFiles);
        workspaceButton = compactButton(tools, "文件工作区", app::openWorkspace);
        settingsButton = compactButton(tools, "API 设置", this::settings);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                draft = text.toString();
                main.removeCallbacks(draftSaver);
                if (!sending) main.postDelayed(draftSaver, 350);
                updateSend();
            }
            @Override public void afterTextChanged(Editable text) {}
        });

        renderTranscript();
        renderComposer();
        if (!turns.isEmpty() || sending) app.scrollPageToEnd();
    }

    private Button compactButton(LinearLayout parent, String text, Runnable action) {
        Button button = app.button(parent, text, action, false);
        button.setTextSize(13);
        button.setMinWidth(app.dp(48));
        button.setPadding(app.dp(10), 0, app.dp(10), 0);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, app.dp(48));
        size.setMarginEnd(app.dp(4));
        button.setLayoutParams(size);
        return button;
    }

    private void renderTranscript() {
        transcript.removeAllViews();
        if (active == 0) {
            if (!loading) app.button(transcript, "重新载入会话", () -> loadConversation(store::resume), false);
            return;
        }
        if (hasOlder) app.button(transcript, "更早消息", this::older, false)
                .setEnabled(!loading && !sending && !reading);
        if (turns.isEmpty() && !sending) {
            LinearLayout empty = app.column();
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(app.dp(12), app.dp(16), app.dp(12), app.dp(28));
            transcript.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
            TextView intro = app.label(empty, "聊点什么？", 30, app.look.ink);
            intro.setGravity(Gravity.CENTER);
            intro.setTypeface(app.look.face(app, true), Typeface.BOLD);
            TextView detail = app.label(empty, "发送一条消息，或添加文件一起讨论。", 14, app.look.muted);
            detail.setGravity(Gravity.CENTER);
            return;
        }
        for (ChatStore.Turn turn : turns) {
            userMessage(turn.prompt, turn.filenames);
            LinearLayout answer = bubble(false);
            app.label(answer, "栖心 AI", 12, app.look.accent).setTypeface(app.look.face(app, true), Typeface.BOLD);
            TextView reply = app.label(answer, turn.reply, 16, app.look.ink);
            reply.setLineSpacing(app.dp(4), 1f);
            reply.setTextIsSelectable(true);
            compactButton(app.row(answer), "复制回复", () -> copy(turn.reply));
        }
        if (sending) {
            userMessage(draft.trim(), filenames(files));
            TextView pending = app.label(bubble(false), "正在回复…", 14, app.look.muted);
            pending.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        }
    }

    private void userMessage(String prompt, List<String> names) {
        LinearLayout bubble = bubble(true);
        if (!prompt.isEmpty()) {
            TextView text = app.label(bubble, prompt, 16, app.look.ink);
            text.setLineSpacing(app.dp(3), 1f);
            text.setTextIsSelectable(true);
        }
        for (String name : names) app.label(bubble, name, 13, app.look.muted);
    }

    private LinearLayout bubble(boolean user) {
        LinearLayout box = app.column();
        box.setBackground(app.background(user ? app.look.soft : app.look.field, 19));
        box.setPadding(app.dp(13), app.dp(6), app.dp(13), app.dp(6));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(user ? -2 : -1, -2);
        size.gravity = user ? Gravity.END : Gravity.START;
        size.setMargins(user ? app.dp(42) : 0, app.dp(4), user ? 0 : app.dp(22), app.dp(7));
        transcript.addView(box, size);
        return box;
    }

    private void renderComposer() {
        String message = loading ? "正在载入会话…" : reading ? "正在读取附件…" : status;
        notice.setText(message);
        notice.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        attachments.removeAllViews();
        if (!sending) for (AiAttachment file : files) {
            LinearLayout row = app.row(attachments);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = app.label(row, file.name, 13, app.look.ink);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
            Button remove = compactButton(row, "移除", () -> {
                files.remove(file);
                renderComposer();
            });
            remove.setContentDescription("移除附件 " + file.name);
            remove.setEnabled(!reading);
        }
        boolean idle = !sending && !reading && !loading;
        input.setEnabled(active != 0 && !sending && !loading);
        filesButton.setEnabled(idle && active != 0);
        settingsButton.setEnabled(idle);
        historyButton.setEnabled(idle && active != 0);
        newButton.setEnabled(idle && active != 0);
        workspaceButton.setEnabled(idle);
        updateSend();
    }

    private void updateSend() {
        boolean enabled = active != 0 && !loading && !sending && !reading &&
                (!draft.trim().isEmpty() || !files.isEmpty());
        sendButton.setEnabled(enabled);
        sendButton.setAlpha(enabled ? 1f : .53f);
    }

    private static List<String> filenames(List<AiAttachment> files) {
        List<String> names = new ArrayList<>(files.size());
        for (AiAttachment file : files) names.add(file.name);
        return names;
    }

    private void copy(String reply) {
        ClipboardManager clipboard = app.getSystemService(ClipboardManager.class);
        clipboard.setPrimaryClip(ClipData.newPlainText("栖心 AI 回复", reply));
        Toast.makeText(app, "已复制回复", Toast.LENGTH_SHORT).show();
    }

    AiApi.Config config() { return config; }

    void settings() {
        LinearLayout form = app.column();
        form.setPadding(app.dp(18), 0, app.dp(18), app.dp(12));
        EditText address = app.field(form, "API 地址", config == null ?
                preferences.getString("origin", AiApi.DEFAULT_ADDRESS) : config.endpoint.toString(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, false);
        EditText model = app.field(form, "模型", config == null ? "" : config.model, InputType.TYPE_CLASS_TEXT, false);
        model.setHint("服务商提供的模型名称");
        EditText secret = app.field(form, "API 密钥", "", InputType.TYPE_CLASS_TEXT |
                InputType.TYPE_TEXT_VARIATION_PASSWORD, false);
        secret.setHint(config == null ? "输入 API 密钥" : "留空保留当前密钥");
        Button discover = app.button(form, "获取模型", () -> {}, false);
        android.widget.TextView note = app.label(form,
                "使用兼容 Chat Completions 的接口。消息和附件只会发送到上方配置的 API。", 13, app.look.muted);
        ScrollView scroll = new ScrollView(app);
        scroll.setFillViewport(false);
        scroll.addView(form);
        LakeDialog.Builder builder = new LakeDialog.Builder(app).setTitle("AI API 设置").setView(scroll)
                .setNegativeButton("取消", null).setPositiveButton("保存", null);
        if (config != null) builder.setNeutralButton("清除配置", null);
        LakeDialog dialog = builder.create();
        dialog.show();
        discover.setOnClickListener(view -> fetchModels(dialog, discover, address, model, secret, note));
        dialog.getButton(LakeDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                AiApi.Access access = enteredAccess(address, secret);
                AiApi.Config next = new AiApi.Config(access.endpoint.toString(), MainActivity.value(model), access.key);
                boolean destinationChanged = config != null && !next.endpoint.equals(config.endpoint);
                if (destinationChanged && (!turns.isEmpty() || !files.isEmpty())) {
                    new LakeDialog.Builder(app).setTitle("切换 AI 接口")
                            .setMessage("会保留本机聊天记录。新接口只接收在该地址继续发送的内容，已选附件会取消。")
                            .setNegativeButton("继续编辑", null)
                            .setPositiveButton("确认切换", (confirm, which) -> saveConfig(next, true, dialog, note)).show();
                } else saveConfig(next, false, dialog, note);
            } catch (IllegalArgumentException error) {
                note.setText(error.getMessage());
            }
        });
        if (config != null) dialog.getButton(LakeDialog.BUTTON_NEUTRAL).setOnClickListener(view ->
                new LakeDialog.Builder(app).setTitle("清除 AI 配置？")
                        .setMessage("将从这台设备移除 API 密钥。已保存的对话仍可查看。")
                        .setNegativeButton("取消", null).setPositiveButton("清除", (confirm, which) -> {
                            secrets.clear();
                            preferences.edit().remove("origin").apply();
                            config = null;
                            files.clear();
                            status = "";
                            dialog.dismiss();
                            app.showCurrentAi();
                        }).show());
    }

    private AiApi.Access enteredAccess(EditText address, EditText secret) {
        String target = MainActivity.value(address);
        String supplied = MainActivity.value(secret).trim();
        if (supplied.isEmpty() && config != null) {
            if (!AiApi.chatEndpoint(target).equals(config.endpoint))
                throw new IllegalArgumentException("更换 API 地址时，请重新输入该服务的密钥");
            supplied = config.key;
        }
        return new AiApi.Access(target, supplied);
    }

    private void fetchModels(LakeDialog settings, Button button, EditText address, EditText model,
                             EditText secret, TextView status) {
        AiApi.Access access;
        try {
            access = enteredAccess(address, secret);
        } catch (IllegalArgumentException error) {
            status.setText(error.getMessage());
            return;
        }
        app.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(secret.getWindowToken(), 0);
        button.setEnabled(false);
        button.setText("正在获取…");
        status.setText("正在向 " + access.destination() + " 请求模型列表");
        worker.execute(() -> {
            List<String> models = null;
            String failure = null;
            try {
                models = AiApi.models(access);
            } catch (Exception error) {
                failure = error instanceof IOException && error.getMessage() != null && error.getMessage().startsWith("接口") ?
                        error.getMessage() : "无法获取模型，请检查网络和 API 地址，或手动填写模型名称";
            }
            List<String> available = models;
            String message = failure;
            main.post(() -> {
                if (closed || !settings.isShowing()) return;
                button.setEnabled(true);
                button.setText("获取模型");
                try {
                    AiApi.Access current = enteredAccess(address, secret);
                    if (!current.endpoint.equals(access.endpoint) || !current.key.equals(access.key)) {
                        status.setText("API 配置已修改，请重新获取模型");
                        return;
                    }
                } catch (IllegalArgumentException error) {
                    status.setText(error.getMessage());
                    return;
                }
                if (message != null) {
                    status.setText(message);
                } else if (available.isEmpty()) {
                    status.setText("服务商没有返回模型，可手动填写模型名称");
                } else {
                    status.setText("获取到 " + available.size() + " 个模型");
                    chooseModel(available, model);
                }
            });
        });
    }

    private void chooseModel(List<String> models, EditText model) {
        LinearLayout form = app.column();
        form.setPadding(app.dp(16), 0, app.dp(16), 0);
        EditText search = app.field(form, "搜索模型", "", InputType.TYPE_CLASS_TEXT, false);
        search.setHint("输入模型名");
        ListView list = new ListView(app);
        list.setId(android.R.id.list);
        list.setDivider(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        list.setDividerHeight(app.dp(6));
        int height = Math.min(app.dp(300), app.getResources().getDisplayMetrics().heightPixels / 3);
        form.addView(list, new LinearLayout.LayoutParams(-1, height, 1));
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(app, R.layout.lake_model, new ArrayList<>(models)) {
            @Override public View getView(int position, View view, android.view.ViewGroup parent) {
                android.widget.TextView row = (android.widget.TextView) super.getView(position, view, parent);
                LakeUi.option(app, row, false);
                return row;
            }
        };
        list.setAdapter(adapter);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                String fragment = text.toString().trim().toLowerCase(java.util.Locale.ROOT);
                adapter.setNotifyOnChange(false);
                adapter.clear();
                for (String id : models) if (id.toLowerCase(java.util.Locale.ROOT).contains(fragment)) adapter.add(id);
                adapter.notifyDataSetChanged();
            }
            @Override public void afterTextChanged(Editable text) {}
        });
        LakeDialog selector = new LakeDialog.Builder(app).setTitle("选择模型").setView(form)
                .setNegativeButton("取消", null).create();
        list.setOnItemClickListener((parent, row, position, id) -> {
            model.setText(adapter.getItem(position));
            selector.dismiss();
        });
        selector.show();
    }

    private void saveConfig(AiApi.Config next, boolean clearAttachments, LakeDialog dialog, android.widget.TextView note) {
        try {
            secrets.save(next.endpoint.toString(), next.model, next.key);
            config = next;
            if (clearAttachments) files.clear();
            status = "API 配置已保存";
            dialog.dismiss();
            app.showCurrentAi();
        } catch (Exception error) {
            note.setText("系统密钥服务不可用，无法安全保存 API 密钥。");
        }
    }

    private void switchConversation(long id) {
        if ((id != 0 && id == active) || sending || reading || loading) return;
        saveDraft();
        loadConversation(() -> store.activate(id));
    }

    private void loadConversation(Callable<ChatStore.Session> action) {
        loadLocal(action, "无法载入会话，请重试。", session -> {
            active = session.id;
            draft = session.draft;
            savedDraft = draft;
            turns.clear();
            turns.addAll(session.page.turns);
            hasOlder = session.page.hasOlder;
            files.clear();
            if (app.isAiScreen()) show();
        });
    }

    private void history() {
        loadLocal(store::list, "无法读取历史会话，请重试。", conversations -> {
            if (!app.isAiScreen()) return;
            String[] entries = new String[conversations.size()];
            int selected = -1;
            long now = System.currentTimeMillis();
            for (int i = 0; i < entries.length; i++) {
                ChatStore.Conversation conversation = conversations.get(i);
                if (conversation.id == active) selected = i;
                String date = DateUtils.getRelativeTimeSpanString(conversation.updated, now,
                        DateUtils.MINUTE_IN_MILLIS).toString();
                entries[i] = conversation.title + "\n" + date;
            }
            new LakeDialog.Builder(app).setTitle("历史会话")
                    .setSingleChoiceItems(entries, selected, (dialog, which) -> {
                        dialog.dismiss();
                        switchConversation(conversations.get(which).id);
                    })
                    .setNegativeButton("关闭", null)
                    .setPositiveButton("新对话", (dialog, which) -> switchConversation(0)).show();
        });
    }

    private void older() {
        if (!hasOlder || turns.isEmpty()) return;
        long id = active;
        long before = turns.get(0).id;
        loadLocal(() -> store.page(id, before), "无法读取更早消息，请重试。", page -> {
            turns.addAll(0, page.turns);
            hasOlder = page.hasOlder;
            if (app.isAiScreen()) app.scrollPageToStart();
        });
    }

    private <T> void loadLocal(Callable<T> action, String failure, java.util.function.Consumer<T> done) {
        if (loading || sending || reading) return;
        loading = true;
        // The view may not exist yet when the first conversation is loaded.
        if (transcript != null && app.isAiScreen()) renderComposer();
        worker.execute(() -> {
            try {
                T outcome = action.call();
                main.post(() -> {
                    if (closed) return;
                    loading = false;
                    status = "";
                    done.accept(outcome);
                    if (app.isAiScreen()) {
                        renderTranscript();
                        renderComposer();
                    }
                });
            } catch (Exception error) {
                main.post(() -> {
                    if (closed) return;
                    loading = false;
                    status = failure;
                    refresh();
                });
            }
        });
    }

    private void pickFiles() {
        if (files.size() == AiAttachment.MAX_FILES) {
            status = "一条消息最多添加 3 个附件";
            refresh();
            return;
        }
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/pdf", "image/*", "text/*",
                        "application/json", "application/xml", "application/octet-stream",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"});
        try { app.startActivityForResult(picker, FILE_PICKER); }
        catch (android.content.ActivityNotFoundException error) {
            status = "这台设备没有可用的文件选择器";
            refresh();
        }
    }

    void receiveFiles(Intent selection) {
        if (selection == null || sending || reading || closed) return;
        Set<Uri> uris = new LinkedHashSet<>();
        if (selection.getData() != null) uris.add(selection.getData());
        ClipData clip = selection.getClipData();
        if (clip != null) for (int i = 0; i < clip.getItemCount(); i++) {
            Uri uri = clip.getItemAt(i).getUri();
            if (uri != null) uris.add(uri);
        }
        if (uris.isEmpty()) return;
        int count = AiAttachment.MAX_FILES - files.size();
        if (uris.size() > count) {
            status = "还可添加 " + count + " 个附件，请减少文件数量";
            refresh();
            return;
        }
        int available = AiAttachment.MAX_BATCH_BYTES;
        for (AiAttachment file : files) available -= file.size;
        int budget = available;
        reading = true;
        status = "";
        refresh();
        worker.execute(() -> {
            List<AiAttachment> loaded = new ArrayList<>();
            String error = null;
            int left = budget;
            try {
                for (Uri uri : uris) {
                    AiAttachment file = AiAttachment.from(app.getContentResolver(), uri, left);
                    loaded.add(file);
                    left -= file.size;
                }
            } catch (Exception failure) {
                error = failure instanceof IOException ? failure.getMessage() : "附件无法读取，请检查文档格式";
            }
            String issue = error;
            main.post(() -> {
                if (closed) return;
                reading = false;
                files.addAll(loaded);
                status = issue == null ? "" : issue;
                refresh();
            });
        });
    }

    private void send() {
        if (active == 0 || loading || sending || reading || (draft.trim().isEmpty() && files.isEmpty())) return;
        if (config == null) { settings(); return; }

        app.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(), 0);
        saveDraft();
        long sessionId = active;
        String prompt = draft.trim();
        List<AiAttachment> selected = new ArrayList<>(files);
        AiApi.Config selectedConfig = config;
        String endpoint = config.endpoint.toString();
        sending = true;
        status = "";
        refresh();
        app.scrollPageToEnd();
        worker.execute(() -> {
            try {
                JSONObject user = buildMessage(prompt, selected);
                String reply = AiApi.reply(selectedConfig, store.messages(sessionId, endpoint, user));
                if (closed) return;
                ChatStore.Turn turn = store.append(sessionId, endpoint, prompt, filenames(selected), user, reply);
                main.post(() -> {
                    if (closed) return;
                    turns.add(turn);
                    draft = "";
                    savedDraft = "";
                    files.clear();
                    sending = false;
                    if (app.isAiScreen()) input.setText("");
                    refresh();
                });
            } catch (Exception error) {
                String message = error instanceof SQLiteException ? "无法保存对话，请检查设备空间后重试。" :
                        error instanceof SocketTimeoutException ? "等待 AI 回复超时，可以重试。" :
                        error instanceof IOException && error.getMessage() != null && error.getMessage().startsWith("接口") ?
                                error.getMessage() : error instanceof IllegalArgumentException ? error.getMessage() :
                                "连接失败，请检查网络和 API 地址后重试。";
                main.post(() -> {
                    if (closed) return;
                    sending = false;
                    status = message;
                    refresh();
                });
            }
        });
    }

    static JSONObject buildMessage(String prompt, List<AiAttachment> selected) throws Exception {
        if (selected.isEmpty()) return new JSONObject().put("role", "user").put("content", prompt);
        String request = prompt.isEmpty() ? "请阅读并概括所附文件。" : prompt;
        if (selected.stream().allMatch(AiAttachment::isText)) {
            StringBuilder contents = new StringBuilder(request);
            for (AiAttachment file : selected) contents.append("\n\n").append(file.asText());
            return new JSONObject().put("role", "user").put("content", contents.toString());
        }
        JSONArray parts = new JSONArray();
        parts.put(new JSONObject().put("type", "text").put("text", request));
        for (AiAttachment file : selected) file.addTo(parts);
        return new JSONObject().put("role", "user").put("content", parts);
    }

    private void refresh() {
        if (!app.isAiScreen() || transcript == null) return;
        boolean follow = app.chatNearEnd();
        renderTranscript();
        renderComposer();
        if (follow) app.scrollPageToEnd();
    }
}
