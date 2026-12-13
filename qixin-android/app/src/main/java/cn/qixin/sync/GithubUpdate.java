package cn.qixin.sync;

import org.json.JSONArray;
import org.json.JSONObject;

final class GithubUpdate {
    static final String LATEST_API = "https://api.github.com/repos/YK131/qixin/releases/latest";
    static final String RELEASES = "https://github.com/YK131/qixin/releases";

    static boolean isNewer(String tag, String installed) {
        String[] release = version(tag);
        String[] current = version(installed);
        for (int i = 0; i < release.length; i++) {
            int comparison = Integer.compare(Integer.parseInt(release[i]), Integer.parseInt(current[i]));
            if (comparison != 0) return comparison > 0;
        }
        return false;
    }

    private static String[] version(String value) {
        if (!value.matches("v?[0-9]{1,9}\\.[0-9]{1,9}\\.[0-9]{1,9}")) {
            throw new IllegalArgumentException("无法识别版本号");
        }
        return value.replaceFirst("^v", "").split("\\.");
    }

    static String apk(JSONObject release) {
        String tag = release.optString("tag_name");
        version(tag);
        String filename = "Qixin-Android-" + tag.replaceFirst("^v", "") + ".apk";
        String expected = RELEASES + "/download/" + tag + "/" + filename;
        JSONArray assets = release.optJSONArray("assets");
        if (assets == null) return "";
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset != null && filename.equals(asset.optString("name"))
                    && expected.equals(asset.optString("browser_download_url"))) return expected;
        }
        return "";
    }
}
