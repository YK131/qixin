import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import {
  iso,
  monday,
  add,
  lessons,
  merge,
  sync,
  noteBody,
  tableID,
} from "../www/core.js";
import { event, paths, condition, report, clock } from "../www/weather.js";
import { plan } from "../www/alerts.js";
const course = {
  day: 1,
  first: 1,
  last: 7,
  start: "08:00",
  end: "09:30",
  parity: 1,
  lead: -1,
  title: "数学",
  room: "302",
};
const table = { monday: "2026-12-28", weekly: [course] };
test("日期和单双周跨年", () => {
  assert.equal(monday("2027-01-03"), table.monday);
  assert.equal(add(table.monday, 4), "2027-01-01");
  assert.equal(lessons(table, "2027-01-04").length, 0);
  assert.equal(lessons(table, "2027-01-11").length, 1);
});
test("Android 调课与停课", () => {
  const v = {
    ...table,
    weekly: [
      {
        ...course,
        changes: [
          { week: 1, offset: 9, start: "14:00", room: "201" },
          { week: 3, cancelled: true },
        ],
      },
    ],
  };
  assert.equal(lessons(v, "2026-12-28").length, 0);
  assert.equal(lessons(v, "2027-01-06")[0].room, "201");
  assert.equal(lessons(v, "2027-01-11").length, 0);
});
test("旧修订不能覆盖删除记录", () => {
  const rows = {};
  merge(rows, [
    { id: tableID, revision: 3, data: null },
    { id: tableID, revision: 1, data: {} },
  ]);
  assert.equal(rows[tableID].data, null);
  assert.equal(
    noteBody({ body_json: '[{"text":"你"},{"text":"好"}]' }),
    "你好",
  );
});
test("多页同步和冲突处理", async () => {
  const row = { id: tableID, revision: 3, data: null };
  let seen = [];
  global.window = {
    Capacitor: {
      isNativePlatform: () => true,
      nativePromise: async (p, m, { data }) => {
        seen.push(data.changes.length);
        return {
          status: 200,
          data: {
            results: [{ row, applied: false }],
            rows: [],
            more: !data.after,
            after: data.after ? 3 : 2,
          },
        };
      },
    },
  };
  const session = { rows: {}, after: 0 };
  await assert.rejects(sync(session, { ...row, revision: 1 }), /另一设备/);
  assert.deepEqual(seen, [1, 0]);
  assert.equal(session.rows[tableID].revision, 3);
});
test("提醒使用本地时间与课程提前量", () => {
  const queue = plan(
    table,
    [{ local_date: table.monday, start_time: "07:30", title: "早餐" }],
    null,
    new Date("2026-12-28T06:10"),
  );
  assert.equal(queue.length, 2);
  assert.equal(new Date(queue[1].schedule.at).getMinutes(), 50);
  assert.equal(queue[0].id, 3000);
});
const day = "2026-12-17",
  site = { lat: 32.06, lon: 118.8 };
const all = (n) => Array(24).fill(n);
const hourly = {
  time: all().map((_, i) => day + "T" + clock(i * 60)),
  cloud_cover_low: all(0),
  cloud_cover_mid: all(51),
  cloud_cover_high: all(56),
  visibility: all(21000),
  precipitation: all(0),
  snowfall: all(0),
  rain: all(0),
  temperature_2m: all(8),
  wind_speed_10m: all(5),
  wind_gusts_10m: all(10),
  weather_code: all(0),
};
const f = {
  site,
  hourly,
  current: { time: day + "T10:00", temperature_2m: 8 },
  daily: {
    time: all(day),
    sunset: [day + "T17:02"],
    sunrise: [day + "T06:58"],
  },
};
test("朝晚霞各十五个光路点", () => {
  const rays = paths(f, site);
  assert.equal(rays.length, 30);
  assert.ok(+rays[0][1] > site.lon);
  assert.ok(+rays[15][1] < site.lon);
});
test("太阳方位、五分钟曲线和云量缺失", () => {
  const e = event(f, null, 0, false);
  assert.ok(e.bearing >= 241 && e.bearing <= 245);
  assert.equal(e.curve.length, 25);
  assert.equal(e.score, Math.max(...e.curve));
  assert.ok(e.score > 0);
  assert.equal(
    event(
      { ...f, hourly: { ...hourly, cloud_cover_low: all(100) } },
      null,
      0,
      false,
    ).score,
    0,
  );
  assert.equal(
    event(
      { ...f, hourly: { ...hourly, cloud_cover_high: all(null) } },
      null,
      0,
      true,
    ),
    null,
  );
});
test("预报风险与连续降雪时段", () => {
  const g = {
    ...f,
    hourly: {
      ...hourly,
      temperature_2m: all(-4),
      precipitation: all(1),
      snowfall: all(0),
    },
  };
  g.hourly.snowfall[12] = 1;
  g.hourly.snowfall[13] = 1.5;
  assert.match(report(g).snow, /2.5 cm/);
  assert.ok(report(g).warnings.includes("道路结冰"));
  assert.equal(condition(75), "雪");
});
test("分时降雨与小时回退", () => {
  const g = {
    ...f,
    minutely_15: {
      time: all().map((_, i) => day + "T" + clock(600 + 15 * i)),
      rain: [0, 0, 0.8, 0.5, 0, 0, 0, 0, 0],
    },
  };
  assert.match(report(g).summary, /10:15.*10:45/);
  g.minutely_15.rain[1] = null;
  assert.equal(report(g).fine, false);
});
test("本地音频完整", () => {
  for (const t of JSON.parse(readFileSync("www/catalog.json")).tracks) {
    if (t.platform_only) {
      assert.ok(t.playlists.some((p) => p.url.startsWith("https://")));
      continue;
    }
    assert.equal(
      readFileSync("www/" + t.audio).toString("ascii", 0, 4),
      "RIFF",
    );
  }
});

import { gunzipSync } from "node:zlib";
import { bias } from "../www/weather.js";
test("南京 EC 七天朝晚霞与 Android 0.23.0 一致", () => {
  const data = JSON.parse(
    gunzipSync(readFileSync(new URL("./nanjing.json.gz", import.meta.url))),
  );
  data.site = { lat: data.latitude, lon: data.longitude };
  data.air = data.cams;
  const expected = JSON.parse(
    readFileSync(new URL("./android-glow.json", import.meta.url)),
  );
  assert.equal(expected.length, 14);
  expected.forEach((row, i) => {
    const { peak, score, bearing, window, curve } = event(
      data,
      data.qixin_solar_path,
      i >> 1,
      i % 2 === 0,
    );
    assert.deepEqual({ peak, score, bearing, window, curve }, row);
  });
});
test("卫星时效与本地偏差上限", () => {
  const rows = Array(5).fill({
    site: site.lat + "," + site.lon,
    residual: 0.4,
  });
  assert.equal(bias(rows.slice(1), site), 0);
  assert.equal(bias(rows, site), 0.15);
  const adjust = (time) =>
    event(
      { ...f, obs: { local: Date.parse(day + "T" + time + "Z"), bright: 0 } },
      null,
      0,
      false,
    ).sat;
  assert.ok(adjust("16:50") < 0);
  assert.equal(adjust("10:00"), 0);
});
