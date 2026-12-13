package cn.qixin.sync;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.json.JSONArray;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class AiWorkspace {
    static final int IMPORT = 53;
    static final int EXPORT = 54;
    private static final int PREVIEW_MAX = 12000;
    private static final int FILENAME_MAX = 150;
    private static final String RESULT_SUFFIX = "-处理结果.md";
    private static final String STATE_EXPORT_ID = "workspace-export-id";
    private final MainActivity app;
    private final AiChat chat;
    private final WorkspaceStore store;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private List<WorkspaceStore.Entry> files = Collections.emptyList();
    private long exportingId;
    private boolean listing;
    private boolean busy;
    private boolean closed;
    private String status = "";
    private String result;
    private String outputFilename;
    private boolean revealResult;

    AiWorkspace(MainActivity app, AiChat chat) {
        this.app = app;
        this.chat = chat;
        store = new WorkspaceStore(app);
    }

    void close() {
        closed = true;
        main.removeCallbacksAndMessages(null);
        worker.execute(store::close);
        worker.shutdown();
    }

    void saveState(Bundle state) {
        state.putLong(STATE_EXPORT_ID, exportingId);
    }

    void restoreState(Bundle state) {
        if (state != null) exportingId = state.getLong(STATE_EXPORT_ID);
    }

    void open() {
        if (!busy) reload();
        draw();
    }

    private void draw() {
        app.workspaceScreen();
        LinearLayout controls = app.row(app.page());
        app.button(controls, "‹ AI 对话", chat::show, false);
        app.button(controls, "API 设置", chat::settings, false).setEnabled(!busy);
        app.button(controls, "导入文件", this::importFile, true).setEnabled(!busy);
        if (!status.isEmpty()) app.label(app.page(), status, 14, MainActivity.MUTED);
        if (result != null) {
            LinearLayout output = app.card(app.page());
            app.title(output, "处理结果");
            app.label(output, preview(result), 15, MainActivity.INK).setTextIsSelectable(true);
            LinearLayout actions = app.row(output);
            app.button(actions, "编辑并保存", this::saveResult, true).setEnabled(!busy);
            app.button(actions, "关闭结果", () -> { result = null; draw(); }, false).setEnabled(!busy);
            if (revealResult) {
                revealResult = false;
                app.scrollPageToStart();
            }
        }
        if (files.isEmpty() && !busy && !listing) {
            app.label(app.card(app.page()), "导入 PDF、图片、Word 或文本，选中文件后可交给已配置的 AI 处理。", 15, MainActivity.MUTED);
        }
        for (WorkspaceStore.Entry entry : files) {
            LinearLayout card = app.card(app.page());
            app.title(card, entry.name);
            app.label(card, (entry.generated ? "AI 生成" : "已导入") + " · " +
                    String.format(Locale.ROOT, "%.1f KiB", entry.size / 1024f), 13, MainActivity.MUTED);
            LinearLayout actions = app.row(card);
            app.button(actions, "AI 处理", () -> process(entry), true).setEnabled(!busy);
            app.button(actions, "预览", () -> openFile(entry), false).setEnabled(!busy);
            LinearLayout file = app.row(card);
            app.button(file, "导出到手机", () -> export(entry), false).setEnabled(!busy);
            app.button(file, "移除", () -> remove(entry), false).setEnabled(!busy);
        }
    }

    private void reload() {
        if (listing || closed) return;
        listing = true;
        worker.execute(() -> {
            List<WorkspaceStore.Entry> snapshot;
            try { snapshot = store.list(); }
            catch (RuntimeException error) { snapshot = null; }
            List<WorkspaceStore.Entry> entries = snapshot;
            main.post(() -> {
                if (closed) return;
                listing = false;
                if (entries != null) files = entries;
                else if (!busy) status = "无法读取工作区文件列表";
                if (!busy && app.isWorkspaceScreen()) draw();
            });
        });
    }

    private void importFile() {
        if (busy) return;
        try {
            app.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE), IMPORT);
        } catch (android.content.ActivityNotFoundException error) {
            status = "这台设备没有可用的文件选择器";
            draw();
        }
    }

    void receive(int operation, Uri uri) {
        if (operation == IMPORT) {
            if (uri == null) return;
            execute("正在导入文件…", () -> {
                AiAttachment.Source input = AiAttachment.readSource(app.getContentResolver(), uri, AiAttachment.MAX_BYTES);
                input.decode();
                String mime = input.mime == null ? "application/octet-stream" : input.mime;
                store.insert(input.name, mime, input.bytes, false);
                return store.list();
            }, entries -> { files = entries; status = "文件已导入"; });
            return;
        }
        if (operation != EXPORT) return;
        long id = exportingId;
        exportingId = 0;
        if (uri == null || id == 0) return;
        execute("正在导出…", () -> {
            WorkspaceStore.Entry item = store.list().stream().filter(entry -> entry.id == id).findFirst()
                    .orElseThrow(() -> new IOException("文件已移除"));
            byte[] bytes = store.read(item);
            try (OutputStream output = app.getContentResolver().openOutputStream(uri, "wt")) {
                if (output == null) throw new IOException("无法打开导出位置");
                output.write(bytes);
            }
            return item.name;
        }, name -> status = "已导出 " + name);
    }

    private void export(WorkspaceStore.Entry entry) {
        exportingId = entry.id;
        Intent picker = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(entry.mime).putExtra(Intent.EXTRA_TITLE, entry.name);
        try { app.startActivityForResult(picker, EXPORT); }
        catch (android.content.ActivityNotFoundException error) {
            exportingId = 0;
            status = "这台设备没有可用的文件保存界面";
            draw();
        }
    }

    private void openFile(WorkspaceStore.Entry entry) {
        execute("正在读取…", () -> {
            byte[] bytes = store.read(entry);
            if (entry.generated) return new String(bytes, StandardCharsets.UTF_8);
            AiAttachment file = AiAttachment.decode(entry.name, entry.mime, bytes);
            return file.isText() ? file.textBody() : null;
        }, text -> {
            if (!app.isWorkspaceScreen()) return;
            if (text == null) {
                new AlertDialog.Builder(app).setTitle(entry.name).setMessage("可以导出后查看原文件，或交给 AI 阅读。")
                        .setNeutralButton("AI 处理", (dialog, which) -> process(entry))
                        .setPositiveButton("关闭", null).show();
                return;
            }
            new AlertDialog.Builder(app).setTitle(entry.name).setMessage(preview(text))
                    .setPositiveButton("关闭", null).show();
        });
    }

    private void process(WorkspaceStore.Entry entry) {
        AiApi.Config config = chat.config();
        if (config == null) { chat.settings(); return; }
        LinearLayout form = app.column();
        form.setPadding(app.dp(16), 0, app.dp(16), app.dp(8));
        String[] instructions = {"总结要点并保留必要细节。", "校对并润色全文，保留原意。", "翻译成中文，保留原有结构。"};
        EditText prompt = app.field(form, "处理要求", "", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, true);
        prompt.setMinHeight(app.dp(68));
        prompt.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4000)});
        LinearLayout shortcuts = app.row(form);
        String[] names = {"总结", "润色", "翻译"};
        for (int i = 0; i < names.length; i++) {
            String instruction = instructions[i];
            app.button(shortcuts, names[i], () -> prompt.setText(instruction), false);
        }
        app.label(form, "将把所选文件发送到 " + config.destination() + "。", 13, MainActivity.MUTED);
        AlertDialog confirm = new AlertDialog.Builder(app).setTitle("处理 " + entry.name).setView(form)
                .setNegativeButton("取消", null).setPositiveButton("开始处理", null).create();
        confirm.show();
        confirm.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            String instruction = MainActivity.value(prompt).trim();
            if (instruction.isEmpty()) { prompt.setError("请填写处理要求"); return; }
            confirm.dismiss();
            execute("AI 正在处理文件…", () -> {
                AiAttachment file = AiAttachment.decode(entry.name, entry.mime, store.read(entry));
                return AiApi.reply(config, new JSONArray().put(AiChat.buildMessage(
                        instruction + "\n请直接输出适合保存为文件的内容。", Collections.singletonList(file))));
            }, response -> {
                result = response;
                outputFilename = resultFilename(entry.name);
                revealResult = true;
                status = "处理完成";
            });
        });
    }

    private void saveResult() {
        if (result == null) return;
        LinearLayout form = app.column();
        form.setPadding(app.dp(16), 0, app.dp(16), app.dp(8));
        EditText name = app.field(form, "文件名", outputFilename, InputType.TYPE_CLASS_TEXT, false);
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(FILENAME_MAX)});
        EditText content = app.field(form, "内容", result, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, true);
        content.setMaxLines(12);
        ScrollView scroll = new ScrollView(app);
        scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(app).setTitle("保存为新文件").setView(scroll)
                .setNegativeButton("取消", null).setPositiveButton("保存到工作区", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            String filename = MainActivity.value(name).trim().replaceAll("[\\\\/\\p{Cntrl}]", "_");
            String text = MainActivity.value(content);
            if (!filename.toLowerCase(Locale.ROOT).matches(".+\\.(md|txt|csv|json)")) {
                name.setError("请使用 .md、.txt、.csv 或 .json 后缀");
                return;
            }
            if (text.trim().isEmpty()) { content.setError("请填写文件内容"); return; }
            String kind = filename.toLowerCase(Locale.ROOT);
            String mime = kind.endsWith(".json") ? "application/json" :
                    kind.endsWith(".csv") ? "text/csv" : kind.endsWith(".md") ? "text/markdown" : "text/plain";
            result = text;
            outputFilename = filename;
            dialog.dismiss();
            execute("正在保存…", () -> {
                store.insert(filename, mime, text.getBytes(StandardCharsets.UTF_8), true);
                return store.list();
            }, list -> {
                files = list;
                result = null;
                status = "已保存 " + filename;
            });
        });
    }

    private void remove(WorkspaceStore.Entry entry) {
        new AlertDialog.Builder(app).setTitle("从工作区移除 " + entry.name + "？")
                .setNegativeButton("取消", null).setPositiveButton("移除", (dialog, which) ->
                        execute("正在移除…", () -> {
                            store.delete(entry);
                            return store.list();
                        }, list -> { files = list; status = "已移除"; })).show();
    }

    private static String preview(String text) {
        return text.length() > PREVIEW_MAX ? text.substring(0, PREVIEW_MAX) + "\n…（预览已截断）" : text;
    }

    static String resultFilename(String name) {
        int extension = name.lastIndexOf('.');
        String stem = extension > 0 ? name.substring(0, extension) : name;
        int limit = FILENAME_MAX - RESULT_SUFFIX.length();
        if (stem.length() > limit) {
            if (Character.isHighSurrogate(stem.charAt(limit - 1))) limit--;
            stem = stem.substring(0, limit);
        }
        return stem + RESULT_SUFFIX;
    }

    private <T> void execute(String progress, Callable<T> work, Consumer<T> success) {
        if (busy || closed) return;
        busy = true;
        status = progress;
        if (app.isWorkspaceScreen()) draw();
        worker.execute(() -> {
            T outcome = null;
            String problem = null;
            try { outcome = work.call(); }
            catch (Exception error) {
                problem = (error instanceof IOException || error instanceof IllegalArgumentException) &&
                        error.getMessage() != null ? error.getMessage() : "操作失败，请检查文件和 API 后重试。";
            }
            T value = outcome;
            String failure = problem;
            main.post(() -> {
                if (closed) return;
                busy = false;
                status = failure == null ? "" : failure;
                if (failure == null) success.accept(value);
                if (app.isWorkspaceScreen()) draw();
            });
        });
    }
}
