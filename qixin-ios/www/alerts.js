import { iso, add, lessons, call } from "./core.js";
import { report } from "./weather.js";

// iOS limits the pending queue. Keep separate IDs from the running timer.
export function plan(table, events, weather, at = new Date()) {
  const list = [];
  const enqueue = (date, title, body) => {
    if (date > at && Number.isFinite(date.getTime()))
      list.push({ title, body, schedule: { at: date.toISOString() } });
  };
  for (let k = 0; k < 7; k++) {
    const day = add(iso(at), k);
    for (const c of table ? lessons(table, day) : []) {
      const start = new Date(day + "T" + c.start);
      const lead = c.lead >= 0 ? c.lead : 10;
      enqueue(
        new Date(+start - lead * 60000),
        "课程提醒",
        [c.start, c.title, c.room].join(" "),
      );
    }
  }
  for (const d of events) {
    if (
      d.start_time &&
      d.local_date >= iso(at) &&
      d.local_date < add(iso(at), 7)
    )
      enqueue(new Date(d.local_date + "T" + d.start_time), "日程提醒", d.title);
  }
  if (weather) {
    const toDate = (t) =>
      new Date(Date.parse(t + "Z") - weather.utc_offset_seconds * 1000);
    const now = toDate(weather.current.time);
    if (Math.abs(at - now) < 3600000) {
      const city = weather.site.name,
        r = report(weather);
      for (const e of weather.events)
        if (e.score >= 75)
          enqueue(
            new Date(+toDate(e.day + "T" + e.peak) - 7200000),
            city + " · " + (e.dawn ? "朝霞" : "晚霞"),
            e.peak + " 观赏指数 " + e.score + " 分 · 仅供参考",
          );
      const idx = weather.hourly.snowfall.findIndex((v, i) => i > r.i && v > 0);
      if (idx >= 0)
        enqueue(
          new Date(+toDate(weather.hourly.time[idx]) - 7200000),
          city + " · 降雪提示",
          r.snow,
        );
    }
  }
  return list
    .sort((a, b) => a.schedule.at.localeCompare(b.schedule.at))
    .slice(0, 48)
    .map((n, i) => ({ ...n, id: 3000 + i }));
}
export async function schedule(list) {
  const plugin = "LocalNotifications";
  if (
    list.length &&
    (await call(plugin, "requestPermissions")).display !== "granted"
  )
    throw Error("请在系统设置中允许通知");
  const pending = (await call(plugin, "getPending")).notifications
    .filter((n) => n.id >= 3000 && n.id < 3048)
    .map(({ id }) => ({ id }));
  if (pending.length) await call(plugin, "cancel", { notifications: pending });
  if (list.length) await call(plugin, "schedule", { notifications: list });
}
