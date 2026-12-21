package cn.qixin.sync;

import java.util.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class CampusAlertTest {
    @Test public void baselineAndNewItems() throws Exception {
        Map<String,String> fresh=new LinkedHashMap<>();
        JSONArray rows=new JSONArray().put(new JSONObject().put("url","a").put("title","选课通知"));
        JSONArray old=CampusJob.compare(new JSONArray(),rows,"jwxx",fresh);
        Assert.assertTrue(fresh.isEmpty());
        rows.put(new JSONObject().put("url","b").put("title","考试时间"));
        rows.put(new JSONObject().put("url","c").put("title","座谈会"));
        JSONArray next=CampusJob.compare(old,rows,"jwxx",fresh);
        Assert.assertEquals(Collections.singletonMap("b","考试时间"),fresh);
        fresh.clear();
        CampusJob.compare(next,rows,"jwxx",fresh);
        Assert.assertTrue(fresh.isEmpty());
        Assert.assertEquals(3,Campus.category("jwxx","考试时间"));
        Assert.assertEquals(4,Campus.category("tzgg","院内通知"));
    }
}
