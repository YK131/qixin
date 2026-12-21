package cn.qixin.sync;

import android.content.SharedPreferences;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import org.json.*;

final class Campus {
    static final String[] LABELS = {"讲座", "竞赛", "选课", "考试", "吴健雄学院"};
    private static final String[] ACADEMIC = {"jwxx","jwxx2","jwxx3"};
    private static final String[][] GROUPS = {{"cbxx","kwyxjz","xyfdjz"},{"jsxm"},ACADEMIC,ACADEMIC,{"tzgg"}};
    private static final String[] MATCH = {"讲座|讲堂|报告会|论坛", "赛|比拼",
        "选课|补选|退选|改选|选修|停开|重修|预选|课容量|课程调整",
        "考试|补考|缓考|考核|考场|考务|准考证|查分|成绩复核|考级","."};

    static String source(String key) {
        return "https://" + (key.equals("tzgg") ? "wjx" : "jwc") + ".seu.edu.cn/"
            + key.replaceAll("[23]$","") + "/list" + key.replaceAll("[a-z]","") + ".htm";
    }

    static int category(String key,String title) {
        for(int tab=0;tab<GROUPS.length;tab++)
            if(Arrays.asList(GROUPS[tab]).contains(key) && Pattern.compile(MATCH[tab]).matcher(title).find()) return tab;
        return -1;
    }
    static String home(int tab) { return source(GROUPS[tab][0]); }

    private static String match(String text,String regex) {
        Matcher m = Pattern.compile(regex).matcher(text);
        return m.find() ? m.group(1).trim() : "";
    }

    static JSONArray parse(String key,String html) throws Exception {
        boolean college = key.equals("tzgg");
        String[] blocks = html.split(college ? "<li\\b" : "class=\"news-item-title\"");
        JSONArray result = new JSONArray();
        for (int i=1;i<blocks.length;i++) {
            String block = blocks[i];
            String url = match(block,"<a\\s+href=['\"]([^'\"]+)['\"]").replace("&amp;","&");
            if (!url.matches("(?:/(?!/)|https://(?:mp[.]weixin[.]qq[.]com|(?:wjx|jwc)[.]seu[.]edu[.]cn)/).*")) continue;
            String title = college ? match(block,"class=\"news_title[^\"]*\">([^<]+)")
                : match(block," title='([^']+)'");
            if (!college && title.isEmpty()) title = match(block," title=\"([^\"]+)\"");
            String date = college ? match(block,"news_year\">([0-9]{4})<")+"-"+match(block,"news_day\">([0-9]{2}[.][0-9]{2})<").replace('.','-')
                : match(block,"news-item-date-ym\">\\s*([0-9-]{10})");
            if (title.isEmpty() || date.length()!=10) continue;
            try {
                result.put(new JSONObject().put("title",title.replace("&amp;","&").replace("&nbsp;"," "))
                    .put("date",date).put("url",URI.create(source(key)).resolve(url).toString()));
            } catch (IllegalArgumentException invalid) { /* skip malformed article links */ }
        }
        if (result.length()==0) throw new java.io.IOException("栏目解析失败");
        return result;
    }

    static JSONArray fetch(String key) throws Exception {
        HttpURLConnection c=(HttpURLConnection)URI.create(source(key)).toURL().openConnection();
        c.setConnectTimeout(5000);
        c.setReadTimeout(7000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("User-Agent","Mozilla/5.0");
        try (InputStream in=c.getInputStream()) {
            return parse(key,new String(AiApi.readLimited(in,2097152),StandardCharsets.UTF_8));
        } finally { c.disconnect(); }
    }

    static JSONObject load(SharedPreferences prefs,int tab,boolean refresh) throws Exception {
        Map<String,JSONObject> unique=new LinkedHashMap<>();
        long oldest=Long.MAX_VALUE;
        boolean failed=false;
        Pattern filter=Pattern.compile(MATCH[tab]);
        for (String key:GROUPS[tab]) {
            String id="campus."+key;
            JSONObject part=new JSONObject(prefs.getString(id,"{}"));
            if (refresh || System.currentTimeMillis()-part.optLong("time")>=900000) {
                try {
                    JSONArray fresh=fetch(key);
                    part=new JSONObject().put("items",fresh).put("time",System.currentTimeMillis());
                    prefs.edit().putString(id,part.toString()).apply();
                } catch (Exception offline) { failed=true; }
            }
            JSONArray items=part.optJSONArray("items");
            if (items==null) continue;
            oldest=Math.min(oldest,part.optLong("time"));
            for(int j=0;j<items.length();j++) {
                JSONObject item=items.getJSONObject(j);
                if (filter.matcher(item.getString("title")).find()) unique.put(item.getString("url"),item);
            }
        }
        List<JSONObject> rows=new ArrayList<>(unique.values());
        rows.sort((a,b)->b.optString("date").compareTo(a.optString("date")));
        return new JSONObject().put("failed",failed).put("time",oldest).put("items",new JSONArray(rows));
    }
}
