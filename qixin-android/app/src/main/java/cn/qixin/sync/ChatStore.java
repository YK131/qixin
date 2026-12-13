package cn.qixin.sync;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class ChatStore extends SQLiteOpenHelper {
    private static final String UNTITLED = "新对话";
    private static final int PAGE_SIZE = 16;
    private static final int CONTEXT_TURNS = 24;
    private static final int CHUNK = 128 * 1024;

    static final class Conversation {
        final long id;
        final String title;
        final long updated;

        Conversation(long id, String title, long updated) {
            this.id = id;
            this.title = title;
            this.updated = updated;
        }
    }

    static final class Turn {
        final long id;
        final String prompt;
        final List<String> filenames;
        final String reply;

        Turn(long id, String prompt, List<String> filenames, String reply) {
            this.id = id;
            this.prompt = prompt;
            this.filenames = filenames;
            this.reply = reply;
        }
    }

    static final class Page {
        final List<Turn> turns;
        final boolean hasOlder;

        Page(List<Turn> turns, boolean hasOlder) {
            this.turns = turns;
            this.hasOlder = hasOlder;
        }
    }

    static final class Session {
        final long id;
        final String draft;
        final Page page;

        Session(long id, String draft, Page page) {
            this.id = id;
            this.draft = draft;
            this.page = page;
        }
    }

    ChatStore(Context context) {
        super(context, "ai_chats.db", null, 1);
    }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE conversations (id INTEGER PRIMARY KEY, title TEXT NOT NULL, " +
                "updated INTEGER NOT NULL, draft TEXT NOT NULL DEFAULT '')");
        db.execSQL("CREATE TABLE current_chat (slot INTEGER PRIMARY KEY CHECK(slot = 1), " +
                "conversation_id INTEGER NOT NULL REFERENCES conversations(id))");
        db.execSQL("CREATE TABLE turns (id INTEGER PRIMARY KEY, conversation_id INTEGER NOT NULL " +
                "REFERENCES conversations(id), prompt TEXT NOT NULL, filenames TEXT NOT NULL, " +
                "endpoint TEXT NOT NULL, request BLOB NOT NULL, answer BLOB NOT NULL)");
        db.execSQL("CREATE INDEX turns_conversation ON turns(conversation_id,id)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Unsupported chat database upgrade");
    }

    Session resume() throws IOException, JSONException {
        long id = 0;
        try (Cursor cursor = getReadableDatabase().rawQuery("SELECT conversation_id FROM current_chat", null)) {
            if (cursor.moveToFirst()) id = cursor.getLong(0);
        }
        return id == 0 ? activate(0) : load(id);
    }

    Session activate(long id) throws IOException, JSONException {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            long target = id;
            if (target == 0) {
                ContentValues values = new ContentValues();
                values.put("title", UNTITLED);
                values.put("updated", System.currentTimeMillis());
                target = db.insertOrThrow("conversations", null, values);
            }
            Session session = load(target);
            db.execSQL("INSERT OR REPLACE INTO current_chat(slot,conversation_id) VALUES (1,?)",
                    new Object[]{target});
            db.setTransactionSuccessful();
            return session;
        } finally {
            db.endTransaction();
        }
    }

    private Session load(long id) throws IOException, JSONException {
        String draft;
        try (Cursor cursor = getReadableDatabase().rawQuery("SELECT draft FROM conversations WHERE id=?", args(id))) {
            if (!cursor.moveToFirst()) throw new IOException("会话找不到了");
            draft = cursor.getString(0);
        }
        return new Session(id, draft, page(id, Long.MAX_VALUE));
    }

    List<Conversation> list() {
        List<Conversation> result = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT id,title,updated FROM conversations ORDER BY updated DESC,id DESC", null)) {
            while (cursor.moveToNext()) {
                result.add(new Conversation(cursor.getLong(0), cursor.getString(1), cursor.getLong(2)));
            }
        }
        return result;
    }

    void saveDraft(long id, String draft) {
        if (id == 0) return;
        ContentValues values = new ContentValues();
        values.put("draft", draft);
        getWritableDatabase().update("conversations", values, "id=?", args(id));
    }

    Page page(long id, long before) throws IOException, JSONException {
        SQLiteDatabase db = getReadableDatabase();
        List<Turn> turns = new ArrayList<>();
        try (Cursor rows = db.rawQuery(
                "SELECT id,prompt,filenames,length(answer) FROM turns WHERE conversation_id=? AND id<? " +
                "ORDER BY id DESC LIMIT " + (PAGE_SIZE + 1), args(id, before))) {
            while (turns.size() < PAGE_SIZE && rows.moveToNext()) {
                long turnId = rows.getLong(0);
                JSONArray names = new JSONArray(rows.getString(2));
                List<String> filenames = new ArrayList<>();
                for (int i = 0; i < names.length(); i++) filenames.add(names.getString(i));
                String answer = read(db, "answer", turnId, rows.getInt(3));
                turns.add(new Turn(turnId, rows.getString(1), filenames, new JSONObject(answer).getString("content")));
            }
            Collections.reverse(turns);
            return new Page(turns, turns.size() == PAGE_SIZE && rows.moveToNext());
        }
    }

    JSONArray messages(long id, String endpoint, JSONObject user) throws IOException, JSONException {
        SQLiteDatabase db = getReadableDatabase();
        int remaining = AiApi.MAX_REQUEST_BYTES - 2048 - bytes(user.toString()).length;
        List<JSONObject> newestFirst = new ArrayList<>();
        try (Cursor rows = db.rawQuery(
                "SELECT id,endpoint,length(request),length(answer) FROM turns WHERE conversation_id=? " +
                "ORDER BY id DESC LIMIT " + CONTEXT_TURNS, args(id))) {
            while (rows.moveToNext()) {
                long turn = rows.getLong(0);
                int requestSize = rows.getInt(2);
                int answerSize = rows.getInt(3);
                if (!endpoint.equals(rows.getString(1)) || requestSize + answerSize + 2 > remaining) break;
                remaining -= requestSize + answerSize + 2;
                newestFirst.add(new JSONObject(read(db, "answer", turn, answerSize)));
                newestFirst.add(new JSONObject(read(db, "request", turn, requestSize)));
            }
        }
        JSONArray messages = new JSONArray();
        for (int i = newestFirst.size() - 1; i >= 0; i--) messages.put(newestFirst.get(i));
        return messages.put(user);
    }

    Turn append(long id, String endpoint, String prompt, List<String> filenames, JSONObject user, String reply)
            throws JSONException {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            values.put("conversation_id", id);
            values.put("prompt", prompt);
            values.put("filenames", new JSONArray(filenames).toString());
            values.put("endpoint", endpoint);
            values.put("request", bytes(user.toString()));
            JSONObject answer = new JSONObject().put("role", "assistant").put("content", reply);
            values.put("answer", bytes(answer.toString()));
            long turn = db.insertOrThrow("turns", null, values);
            String title = title(prompt, filenames);
            db.execSQL("UPDATE conversations SET title=CASE WHEN (SELECT COUNT(*) FROM turns " +
                    "WHERE conversation_id=?)=1 THEN ? ELSE title END, updated=?, draft='' WHERE id=?",
                    new Object[]{id, title, System.currentTimeMillis(), id});
            db.setTransactionSuccessful();
            return new Turn(turn, prompt, filenames, reply);
        } finally {
            db.endTransaction();
        }
    }

    private static String title(String prompt, List<String> filenames) {
        String value = (prompt.isEmpty() && !filenames.isEmpty() ? filenames.get(0) : prompt)
                .replaceAll("\\s+", " ").trim();
        if (value.isEmpty()) return UNTITLED;
        int length = value.codePointCount(0, value.length());
        return length > 40 ? value.substring(0, value.offsetByCodePoints(0, 40)) + "…" : value;
    }

    private static String read(SQLiteDatabase db, String column, long id, int length) throws IOException {
        byte[] data = new byte[length];
        for (int start = 0; start < length;) {
            int size = Math.min(CHUNK, length - start);
            // CursorWindow on older Android versions cannot hold an entire large attachment.
            try (Cursor row = db.rawQuery("SELECT substr(" + column + ",?,?) FROM turns WHERE id=?",
                    args(start + 1, size, id))) {
                if (!row.moveToNext()) throw new EOFException();
                byte[] chunk = row.getBlob(0);
                if (chunk.length != size) throw new EOFException();
                System.arraycopy(chunk, 0, data, start, size);
                start += size;
            }
        }
        return new String(data, StandardCharsets.UTF_8);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String[] args(long... values) {
        String[] result = new String[values.length];
        for (int i = 0; i < values.length; i++) result[i] = Long.toString(values[i]);
        return result;
    }
}

