package cn.qixin.sync;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class WorkspaceStore extends SQLiteOpenHelper {
    static final int LIMIT = 30;
    private static final long TOTAL_BYTES = 64L * 1024 * 1024;

    static final class Entry {
        final long id;
        final String name;
        final String mime;
        final long size;
        final boolean generated;

        Entry(Cursor row) {
            id = row.getLong(0);
            name = row.getString(1);
            mime = row.getString(2);
            size = row.getLong(3);
            generated = row.getInt(4) != 0;
        }
    }

    WorkspaceStore(Context context) { super(context, "ai_workspace.db", null, 1); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE entries (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, " +
                "mime TEXT NOT NULL, size INTEGER NOT NULL, generated INTEGER NOT NULL, content BLOB NOT NULL)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Unsupported workspace database upgrade");
    }

    List<Entry> list() {
        List<Entry> files = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery("SELECT id,name,mime,size,generated FROM entries ORDER BY id DESC", null)) {
            while (rows.moveToNext()) files.add(new Entry(rows));
        }
        return files;
    }

    void insert(String name, String mime, byte[] bytes, boolean generated) throws IOException {
        if (bytes.length == 0 || bytes.length > AiAttachment.MAX_BYTES) throw new IOException("文件应为 1 字节至 4 MiB");
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try (Cursor count = db.rawQuery("SELECT COUNT(*),COALESCE(SUM(size),0) FROM entries", null)) {
            if (!count.moveToFirst() || count.getInt(0) >= LIMIT || count.getLong(1) + bytes.length > TOTAL_BYTES)
                throw new IOException("工作区已满，最多可保存 30 个文件和 64 MiB");
            ContentValues values = new ContentValues();
            values.put("name", name);
            values.put("mime", mime);
            values.put("size", bytes.length);
            values.put("generated", generated ? 1 : 0);
            values.put("content", bytes);
            db.insertOrThrow("entries", null, values);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    byte[] read(Entry entry) throws IOException {
        // Read in chunks to fit Android CursorWindow even on devices with a 2 MiB window.
        SQLiteDatabase db = getReadableDatabase();
        byte[] bytes = new byte[(int) entry.size];
        for (int start = 0; start < bytes.length;) {
            int length = Math.min(128 * 1024, bytes.length - start);
            try (Cursor result = db.rawQuery("SELECT substr(content, ?, ?) FROM entries WHERE id=?",
                    new String[]{Integer.toString(start + 1), Integer.toString(length), Long.toString(entry.id)})) {
                if (!result.moveToFirst()) throw new IOException("文件已移除");
                byte[] chunk = result.getBlob(0);
                if (chunk.length != length) throw new IOException("工作区文件不完整");
                System.arraycopy(chunk, 0, bytes, start, length);
                start += length;
            }
        }
        return bytes;
    }

    void delete(Entry entry) {
        getWritableDatabase().delete("entries", "id=?", new String[]{Long.toString(entry.id)});
    }
}
