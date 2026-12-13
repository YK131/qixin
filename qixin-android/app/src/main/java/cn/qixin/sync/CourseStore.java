package cn.qixin.sync;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

final class CourseStore {
    // One revisioned record per account on the existing /v1/sync server.
    static final String ID = "f718b57c8fa24b95bb65f1694a6ff2b9";
    private static final String LOCAL = "qixin-timetable";
    private static final String DEVICE = "qixin-course-device";
    private final SharedPreferences prefs;
    final boolean cloud;
    final String scope;

    CourseStore(Context context, String origin, String person) {
        cloud = !person.isEmpty();
        scope = cloud ? LOCAL + "-" + UUID.nameUUIDFromBytes((origin + "\n" + person)
                .getBytes(StandardCharsets.UTF_8)) : LOCAL;
        prefs = context.getSharedPreferences(scope, Context.MODE_PRIVATE);
        context.getSharedPreferences(DEVICE, Context.MODE_PRIVATE).edit().putString("active", scope).apply();
        anchor(prefs);
    }

    static SharedPreferences active(Context context) {
        String key = context.getSharedPreferences(DEVICE, Context.MODE_PRIVATE).getString("active", LOCAL);
        return context.getSharedPreferences(key, Context.MODE_PRIVATE);
    }

    static LocalDate anchor(SharedPreferences storage) {
        String date = storage.getString("monday", null);
        if (date != null) return LocalDate.parse(date);
        LocalDate monday = Course.monday(LocalDate.now());
        storage.edit().putString("monday", monday.toString()).apply();
        return monday;
    }

    static List<Course> read(SharedPreferences storage) throws JSONException {
        return Course.parseAll(new JSONArray(storage.getString("weekly", "[]")));
    }

    static SharedPreferences local(Context context) {
        return context.getSharedPreferences(LOCAL, Context.MODE_PRIVATE);
    }

    LocalDate monday() { return anchor(prefs); }
    List<Course> courses() throws JSONException { return read(prefs); }
    boolean conflict() { return prefs.contains("remote"); }
    long revision() { return prefs.getLong("revision", 0); }
    boolean dirty() { return prefs.getBoolean("dirty", false); }

    String status() {
        if (!cloud) return "仅本机";
        if (conflict()) return "处理冲突";
        if (dirty()) return "待同步";
        return revision() == 0 ? "云同步" : "已同步";
    }

    private static JSONObject change(String payload, String updated, long revision) throws JSONException {
        JSONObject run = new JSONObject().put("text", "请在栖心 Android 0.12 及以上版本的课程表中编辑。")
                .put("qixin_timetable", new JSONObject(payload));
        JSONObject data = new JSONObject().put("created_at", updated).put("updated_at", updated)
                .put("local_date", updated.substring(0, 10)).put("title", "栖心课程表 · 同步数据")
                .put("body_json", new JSONArray().put(run).toString());
        return new JSONObject().put("id", ID).put("kind", "note").put("revision", revision).put("data", data);
    }

    boolean save(LocalDate anchor, List<Course> courses) {
        try {
            JSONArray rows = new JSONArray();
            for (Course c : courses) rows.put(c.json());
            String payload = new JSONObject().put("version", 1).put("monday", anchor.toString())
                    .put("weekly", rows).toString();
            String updated = LocalDateTime.now().toString();
            if (change(payload, updated, revision()).toString().getBytes(StandardCharsets.UTF_8).length > 94000)
                return false;
            prefs.edit().putString("weekly", rows.toString()).putString("monday", anchor.toString())
                    .putString("snapshot", payload).putString("updated", updated).putBoolean("dirty", cloud).apply();
            return true;
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    JSONObject pending() {
        if (!cloud || !dirty() || conflict()) return null;
        try { return change(prefs.getString("snapshot", ""), prefs.getString("updated", ""), revision()); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    // A successful upload may acknowledge an older local edit. Advance its base without
    // replacing newer changes made while the request was in flight.
    boolean replaceFromCloud(JSONObject row, boolean acknowledged) {
        long remote = row.optLong("revision");
        if (!cloud || remote <= revision()) return false;
        boolean replaced = false;
        SharedPreferences.Editor edit = prefs.edit().putLong("revision", remote);
        try {
            String body = row.getJSONObject("data").getString("body_json");
            JSONObject payload = new JSONArray(body).getJSONObject(0).getJSONObject("qixin_timetable");
            LocalDate date = LocalDate.parse(payload.getString("monday"));
            if (payload.getInt("version") != 1 || date.getYear() < 1900 || date.getYear() > 9999 ||
                    date.getDayOfWeek().getValue() != 1) throw new JSONException("Invalid term");
            Course.parseAll(payload.getJSONArray("weekly"));
            String incoming = payload.toString();
            if (incoming.equals(prefs.getString("snapshot", ""))) {
                edit.remove("remote").putBoolean("dirty", false);
            } else if (dirty() || conflict()) {
                if (!acknowledged) edit.putString("remote", incoming);
            } else {
                install(edit, payload);
                replaced = true;
            }
        } catch (JSONException | RuntimeException invalid) {
            // An old note client may have removed the custom field or deleted the note.
            edit.putString("remote", "");
        }
        edit.apply();
        return replaced;
    }

    private static void install(SharedPreferences.Editor edit, JSONObject payload) throws JSONException {
        edit.putString("snapshot", payload.toString()).putString("monday", payload.getString("monday"))
                .putString("weekly", payload.getJSONArray("weekly").toString())
                .putBoolean("dirty", false).remove("remote");
    }

    String remote() { return prefs.getString("remote", ""); }

    void useRemote() throws JSONException {
        SharedPreferences.Editor edit = prefs.edit();
        install(edit, new JSONObject(remote()));
        edit.apply();
    }

    void keepLocal() {
        prefs.edit().remove("remote").apply();
    }
}
