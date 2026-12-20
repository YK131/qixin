import { native, call } from "./core.js";
import { request, pad } from "./core.js";
const { sin, cos, acos, asin, atan2, tan, PI, exp, round, max, min, abs } =
    Math,
  R = 6371,
  rad = PI / 180,
  D = [30, 60, 120, 200, 300];
const clamp = (n) => max(0, min(1, n));
export const clock = (n) =>
  pad(Math.floor(((n + 1440) % 1440) / 60)) + ":" + pad((n + 1440) % 60);
const minute = (t) => +t.slice(11, 13) * 60 + +t.slice(14, 16);
export function condition(n) {
  return n == null
    ? "—"
    : n === 0
      ? "晴"
      : n <= 2
        ? "多云"
        : n === 3
          ? "阴"
          : n <= 48
            ? "雾"
            : [56, 57, 66, 67].includes(n)
              ? "冻雨"
              : n >= 95
                ? "雷雨"
                : (n >= 71 && n <= 77) || n >= 85
                  ? "雪"
                  : "雨";
}
function geometry(date, lat, dawn) {
  const day =
      (Date.parse(date) - Date.parse(date.slice(0, 4) + "-01-01")) / 86400000,
    g =
      (2 * PI * day) /
      (new Date(Date.UTC(+date.slice(0, 4), 1, 29)).getUTCDate() === 29
        ? 366
        : 365);
  const delta =
    0.006918 -
    0.399912 * cos(g) +
    0.070257 * sin(g) -
    0.006758 * cos(2 * g) +
    0.000907 * sin(2 * g) -
    0.002697 * cos(3 * g) +
    0.00148 * sin(3 * g);
  const p = lat * rad,
    a = -0.833 * rad,
    base = sin(p) * sin(delta),
    amp = cos(p) * cos(delta);
  const az = acos((sin(delta) - sin(p) * sin(a)) / (cos(p) * cos(a))) / rad;
  const hour = (alt) => (dawn ? -1 : 1) * acos((sin(alt * rad) - base) / amp);
  return { bearing: dawn ? az : 360 - az, base, amp, hour };
}
export function paths(f, site) {
  const points = [],
    p = site.lat * rad;
  for (const dawn of [true, false])
    for (const shift of [-12, 0, 12])
      for (const d of D) {
        const a =
            rad * (geometry(f.daily.time[3], site.lat, dawn).bearing + shift),
          u = d / R;
        const q = asin(sin(p) * cos(u) + cos(p) * sin(u) * cos(a));
        points.push([
          (q / rad).toFixed(4),
          (
            ((site.lon +
              atan2(sin(a) * sin(u) * cos(p), cos(u) - sin(p) * sin(q)) / rad +
              540) %
              360) -
            180
          ).toFixed(4),
        ]);
      }
  return points;
}
const root = "https://api.open-meteo.com/v1/forecast?",
  cloud = "cloud_cover_low,cloud_cover_mid,cloud_cover_high";
export async function loadWeather(site) {
  const pos = "latitude=" + site.lat + "&longitude=" + site.lon;
  const f = await request(
    root +
      pos +
      "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m&hourly=temperature_2m,precipitation,rain,snowfall,snow_depth,weather_code,wind_speed_10m,wind_gusts_10m,visibility,total_column_integrated_water_vapour,relative_humidity_2m," +
      cloud +
      "&minutely_15=rain&forecast_minutely_15=16&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset,weather_code&timezone=auto&forecast_days=7&models=ecmwf_ifs",
  );
  if (
    f.current?.temperature_2m == null ||
    !f.daily?.time?.length ||
    !f.hourly?.time?.length
  )
    throw Error("EC 预报不完整");
  const points = paths(f, site),
    zone = "&timezone=" + encodeURIComponent(f.timezone);
  const [rays, air, pressure, obs] = await Promise.all([
    request(
      root +
        "latitude=" +
        points.map((x) => x[0]).join(",") +
        "&longitude=" +
        points.map((x) => x[1]).join(",") +
        "&hourly=" +
        cloud +
        zone +
        "&forecast_days=7&models=ecmwf_ifs",
    ).catch(() => null),
    request(
      "https://air-quality-api.open-meteo.com/v1/air-quality?" +
        pos +
        zone +
        "&hourly=us_aqi,pm2_5,uv_index,dust,aerosol_optical_depth&domains=cams_global&forecast_days=5",
    ).catch(() => null),
    request(
      root +
        pos +
        zone +
        "&hourly=" +
        windKeys +
        "&forecast_days=7&models=ecmwf_ifs025",
    ).catch(() => null),
    observe(f, site).catch(() => null),
  ]);
  f.pressure = pressure?.hourly;
  f.obs = obs;
  f.bias = bias(historyRows(), site);
  f.air = air?.hourly;
  f.site = site;
  f.events = f.daily.time
    .flatMap((day, i) => [true, false].map((dawn) => event(f, rays, i, dawn)))
    .filter(Boolean);
  logForecast(f);
  delete f.pressure;
  return f;
}
function sample(h, iso) {
  if (!h?.time) return null;
  const i = h.time.indexOf(iso.slice(0, 13) + ":00"),
    t = (minute(iso) % 60) / 60;
  if (i < 0) return null;
  const get = (k) => {
    const a = h[k];
    return a?.[i] == null || (t && a[i + 1] == null)
      ? null
      : a[i] + t * ((a[i + 1] ?? a[i]) - a[i]);
  };
  const c = cloud.split(",").map(get);
  return c.some((x) => x == null)
    ? null
    : {
        l: c[0] / 100,
        m: c[1] / 100,
        h: c[2] / 100,
        v: get("visibility"),
        rain: h.precipitation?.[i + (t ? 1 : 0)],
      };
}
function light(height, alt, row) {
  const radius = (R * 7) / 6,
    slope = tan(alt * rad);
  if (slope < 0 && height < (radius * slope * slope) / 2) return 0;
  let n = 0,
    sum = 0;
  row.forEach((s, i) => {
    if (!s) return;
    n++;
    const x = D[i],
      z = height + x * slope + (x * x) / (2 * radius),
      l = clamp((z - 1) / 2),
      h = clamp((z - 5) / 2);
    if (z < 13)
      sum +=
        z <= 0
          ? 1
          : (1 - l) * s.l * 0.95 + (l - h) * s.m * 0.83 + h * s.h * 0.55;
  });
  return exp(-0.6 * sum) * (0.73 + (0.27 * n) / 5);
}
const levels = [925, 850, 700, 500, 300, 250];
const windKeys = levels
  .flatMap((p) =>
    [
      "wind_speed",
      "wind_direction",
      ...([700, 500, 300].includes(p)
        ? [
            "relative_humidity",
            "temperature",
            "cloud_cover",
            "geopotential_height",
          ]
        : []),
    ].map((k) => k + "_" + p + "hPa"),
  )
  .join(",");
function reader(h, at) {
  const i = h?.time?.indexOf(at.slice(0, 13) + ":00") ?? -1,
    t = (minute(at) % 60) / 60;
  return (k, nearest = false) => {
    const a = h?.[k];
    if (i < 0 || !a) return NaN;
    if (nearest) return a[i + round(t)] ?? NaN;
    if (a[i] == null || (t && a[i + 1] == null)) return NaN;
    return t ? a[i] * (1 - t) + a[i + 1] * t : a[i];
  };
}
function profile(f, at, s) {
  const p = reader(f.pressure, at),
    a = reader(f.air, at),
    local = reader(f.hourly, at);
  const winds = levels.map((v) => [
    v,
    p("wind_speed_" + v + "hPa"),
    p("wind_direction_" + v + "hPa", true),
  ]);
  const heights = [3, 5.5, 9],
    wet = [],
    cold = [];
  for (let k = 0; k < 3; k++) {
    const suffix = "_" + levels[k + 2] + "hPa",
      z = (p("geopotential_height" + suffix) - (f.elevation || 0)) / 1000;
    if (z > 0) heights[k] = z;
    if (
      p("cloud_cover" + suffix) >= 25 ||
      p("relative_humidity" + suffix) >= 85
    ) {
      wet.push(heights[k]);
      const temp = p("temperature" + suffix);
      if (Number.isFinite(temp)) cold.push(clamp((-temp - 5) / 30));
    }
  }
  const mid = (heights[0] + heights[1]) / 2,
    high = max(mid + 1, heights[2]),
    depth = wet.length > 1 ? max(...wet) - min(...wet) : NaN;
  const ice = cold.reduce((x, y) => x + y, 0) / cold.length,
    aod = a("aerosol_optical_depth"),
    pm = a("pm2_5"),
    dust = a("dust");
  let scatter = Number.isFinite(aod)
    ? (0.82 + 0.18 * exp(-(((aod - 0.22) / 0.21) ** 2))) *
      exp(-max(0, aod - 0.35) * 0.95)
    : 0.78;
  if (pm > 55) scatter *= 0.84;
  if (dust > 70) scatter *= 0.82;
  if (
    local("relative_humidity_2m") > 92 ||
    local("total_column_integrated_water_vapour") > 50
  )
    scatter *= 0.88;
  if (ice > 0.7) scatter *= 1.04;
  return {
    mid: max(1.5, mid),
    high: max(2.5, high),
    depth,
    ice,
    aod,
    pm,
    dust,
    winds,
    colour: clamp(
      scatter * (s.v == null ? 0.85 : 0.5 + 0.5 * clamp(s.v / 16000)),
    ),
  };
}
function incoming(points, bearing, winds, layer) {
  const pair = winds
    .slice(layer * 2, layer * 2 + 2)
    .filter(([, v, a]) => Number.isFinite(v + a));
  if (!pair.length) return NaN;
  const mean = (fn) =>
    pair.reduce((n, [, v, a]) => n + v * fn(a * rad), 0) / pair.length;
  const x = mean(sin),
    y = mean(cos),
    step = Math.hypot(x, y);
  if (step < 5) return NaN;
  let total = 0,
    weights = 0;
  points.forEach((s, k) => {
    if (!s) return;
    const a = (bearing + 12 * (Math.floor(k / 5) - 1)) * rad,
      d = D[k % 5],
      gap = Math.hypot(x - d * sin(a), y - d * cos(a));
    if (gap > max(22, step * 0.52)) return;
    const w = 1 / (gap * gap + 100);
    total += w * [s.l, s.m, s.h][layer];
    weights += w;
  });
  return total / weights;
}
function mix(a, b, t) {
  if (!a) return b;
  if (!b || !t) return a;
  if (t === 1) return b;
  const s = {};
  for (const k of ["l", "m", "h", "v", "rain"])
    s[k] = a[k] == null || b[k] == null ? null : a[k] * (1 - t) + b[k] * t;
  return s;
}
export function event(f, rays, i, dawn) {
  const at = f.daily[dawn ? "sunrise" : "sunset"][i],
    day = f.daily.time[i];
  if (!at) return null;
  const g = geometry(day, f.site.lat, dawn),
    center = g.hour(-0.833);
  if (!Number.isFinite(center + g.bearing)) return null;
  const t = minute(at),
    texture = (x) => clamp(x / 0.5) * (1 - 0.7 * clamp((x - 0.72) / 0.28));
  const golden = [dawn ? -4 : 6, dawn ? 6 : -4].map((a) =>
    round(t + (4 * (g.hour(a) - center)) / rad),
  );
  const hours = [-1, 0, 1].map((dt) =>
    new Date(Date.parse(at + "Z") + 3600000 * dt).toISOString().slice(0, 16),
  );
  const local = hours.map((stamp) => sample(f.hourly, stamp)),
    sky = local[1];
  if (!sky) return null;
  const path = hours.map((stamp) =>
    Array.from({ length: 15 }, (_, k) =>
      sample(
        rays?.length === 30 ? rays[k + (dawn ? 0 : 15)]?.hourly : null,
        stamp,
      ),
    ),
  );
  const samples = path[1].filter(Boolean).length,
    air = profile(f, at, sky);
  const shifts = [0, 1, 2]
    .map((layer) => {
      const v = incoming(path[0], g.bearing, air.winds, layer);
      return !Number.isFinite(v)
        ? NaN
        : layer === 0
          ? sky.l - v
          : texture(v) - texture(layer === 1 ? sky.m : sky.h);
    })
    .filter(Number.isFinite);
  const trend = shifts.length
    ? clamp(0.5 + shifts.reduce((a, b) => a + b, 0) / shifts.length)
    : null;
  const sat = correction(f, at);
  let top = 12,
    best = -1,
    directions = [];
  const curve = [];
  for (let j = -60; j <= 60; j += 5) {
    const alt = asin(g.base + g.amp * cos(center + j * 0.25 * rad)) / rad;
    const side = j < 0 ? 0 : 2,
      u = abs(j) / 60,
      s = mix(sky, local[side], u);
    const strip = path[1].map((a, k) => mix(a, path[side][k], u));
    const mid = texture(s.m),
      high = texture(s.h) * (1 - 0.55 * s.m),
      canvas = 1 - (1 - mid * 0.94) * (1 - high);
    let spread = 0,
      mean = 0;
    const passes = [0, 1, 2].map((k) => {
      const row = strip.slice(5 * k, 5 * k + 5),
        near = row[0];
      if (near) {
        spread += abs(near.h - s.h) + abs(near.m - s.m);
        mean += near.l;
      }
      return mid + high
        ? (mid * light(air.mid, alt, row) + high * light(air.high, alt, row)) /
            (mid + high)
        : 0;
    });
    const pass = (passes[0] + 2 * passes[1] + passes[2]) / 4;
    const sight = s.v == null ? 0.68 : clamp((s.v - 500) / 13000);
    const pattern =
      samples === 15 ? clamp(0.62 + spread * 0.17 - mean * 0.14) : 0.5;
    const total =
      25 * canvas +
      25 * pass +
      15 * air.colour +
      15 * (1 - s.l) * (0.25 + 0.75 * sight) +
      10 * pattern +
      10 * (trend ?? 0.5) -
      (air.depth > 4 ? 6 : 0);
    const value =
      max(
        0,
        min(
          100,
          total + sat,
          125 * canvas,
          135 * pass,
          120 * (1 - s.l),
          12 + 100 * sight,
        ),
      ) *
      exp(
        -(((alt + 1.25) / (alt < -1.25 ? 2.35 : 3.3)) ** 2) -
          0.85 * max(0, s.rain ?? 0.15),
      );
    if (value > best || (value === best && !j)) {
      best = value;
      top = curve.length;
      directions = passes;
    }
    curve.push(round(value));
  }
  let ray = 1;
  for (let k = 0; k < 3; k++)
    if (directions[k] > directions[ray] + 0.03) ray = k;
  const score = curve[top],
    bearing = round(g.bearing + 12 * (ray - 1) + 360) % 360;
  let left = top,
    right = top;
  while (curve[left - 1] >= max(10, score * 0.58)) left--;
  while (curve[right + 1] >= max(10, score * 0.58)) right++;
  const label = (k) => clock(t + 5 * (k - 12));
  const rate = max(
      0.065,
      0.25 * cos(f.site.lat * rad) * abs(sin(g.bearing * rad)),
    ),
    dark = round(2.467 / rate),
    bright = round(2.333 / rate);
  const window =
    score < 10
      ? clock(t - (dawn ? dark : bright)) +
        " – " +
        clock(t + (dawn ? bright : dark))
      : label(left) + " – " + label(right);
  return {
    day,
    dawn,
    t,
    at,
    score,
    curve,
    bearing,
    peak: label(top),
    window,
    gold: golden.every(Number.isFinite) ? golden.map(clock).join(" – ") : "—",
    samples,
    air,
    trend,
    sky,
    directions,
    sat,
  };
}
export function report(f) {
  const h = f.hourly,
    t = f.current.time,
    m = f.minutely_15,
    i = h.time.indexOf(t.slice(0, 13) + ":00"),
    warnings = new Set();
  let snow = 0,
    start = -1,
    hours = 0,
    rain = 0;
  for (let k = i + 1; k < h.time.length; k++) {
    const n = h.temperature_2m[k],
      p = h.rain[k],
      code = h.weather_code[k];
    if (h.snowfall[k] > 0 && (start < 0 || k === start + hours)) {
      if (start < 0) start = k;
      snow += h.snowfall[k];
      hours++;
    }
    if (k > i + 24) continue;
    rain += p || 0;
    if (n >= 35) warnings.add("高温");
    if (n != null && n <= 4 && f.current.temperature_2m - n >= 8)
      warnings.add("寒潮");
    if (h.wind_gusts_10m[k] >= 62 || h.wind_speed_10m[k] >= 39)
      warnings.add("大风");
    if (p >= 20 || rain >= 50) warnings.add("暴雨");
    if (
      [56, 57, 66, 67].includes(code) ||
      (n != null && n <= 0 && h.precipitation[k] > 0)
    )
      warnings.add("道路结冰");
  }
  const fine =
    m?.time?.length >= 9 &&
    m.time[0] === t &&
    m.rain?.slice(1, 9).every(Number.isFinite);
  const a = fine ? m : h,
    base = fine ? 0 : i,
    len = fine ? 8 : 3,
    amount = a.rain.slice(base + 1, base + 1 + len);
  const j = amount.findIndex((v) => v > 0),
    end = amount.findIndex((v, k) => k > j && v === 0);
  const summary =
    amount.length < len || !amount.every(Number.isFinite)
      ? "暂无分时数据"
      : j < 0
        ? "暂无明显降雨"
        : (j === 0 ? "当前时段有雨" : a.time[base + j].slice(11) + " 起有雨") +
          (end < 0
            ? " · 停雨待定"
            : " · 约 " + a.time[base + end].slice(11) + " 停雨");
  return {
    i,
    summary,
    fine,
    warnings: [...warnings],
    snow:
      start < 0
        ? "暂无连续降雪预报"
        : h.time[start - 1].slice(5).replace("T", " ") +
          " 起约 " +
          hours +
          " 小时 · " +
          snow.toFixed(1) +
          " cm",
  };
}
const proxy = (s) => 1 - (1 - s.h) * (1 - 0.5 * s.m);
function correction(f, at) {
  const o = f.obs;
  if (!o) return 0;
  const gap = (Date.parse(at + "Z") - o.local) / 60000;
  const s = sample(f.hourly, new Date(o.local).toISOString().slice(0, 16));
  return gap < -15 || gap > 95 || !s
    ? 0
    : -min(6, abs(o.bright - clamp(proxy(s) + (f.bias || 0))) * 8);
}
const jma = "https://www.jma.go.jp/bosai/himawari/data/satimg/";
export async function satellite({ lat, lon }) {
  if (!(lat >= -60 && lat <= 65 && lon > 76 && lon < 180))
    throw Error("所选地点超出卫星取样范围");
  const times = await request(jma + "targetTimes_fd.json");
  const t = times
    .map((o) => o.basetime)
    .filter((v) => /^\d{14}$/.test(v))
    .sort()
    .pop();
  if (!t) throw Error("暂无有效卫星图");
  const utc = Date.UTC(
    +t.slice(0, 4),
    +t.slice(4, 6) - 1,
    +t.slice(6, 8),
    +t.slice(8, 10),
    +t.slice(10, 12),
    +t.slice(12),
  );
  const u = ((lon + 180) / 360) * 32,
    v = (1 - Math.log(tan(PI / 4 + (lat * rad) / 2)) / PI) * 16;
  const x = Math.floor((u % 1) * 256),
    y = Math.floor((v % 1) * 256);
  const url =
    jma +
    t +
    "/fd/" +
    t +
    "/B13/TBB/5/" +
    Math.floor(u) +
    "/" +
    Math.floor(v) +
    ".jpg";
  const img = new Image();
  if (native()) {
    const r = await call("CapacitorHttp", "request", {
      url,
      method: "GET",
      responseType: "arraybuffer",
      readTimeout: 6000,
      connectTimeout: 5000,
    });
    if (r.status !== 200) throw Error("卫星图暂不可用");
    img.src = "data:image/jpeg;base64," + r.data;
  } else {
    img.crossOrigin = "anonymous";
    img.src = url;
  }
  await img.decode();
  if (img.width !== 256 || img.height !== 256) throw Error("图块尺寸异常");
  const canvas = document.createElement("canvas");
  canvas.width = canvas.height = 256;
  const ctx = canvas.getContext("2d");
  ctx.drawImage(img, 0, 0);
  const pixel = ctx.getImageData(0, 0, 256, 256).data;
  let n = 0,
    lit = 0;
  for (let j = max(0, y - 10); j <= min(y + 10, 255); j++)
    for (let i = max(0, x - 10); i <= min(x + 10, 255); i++) {
      const red = pixel[4 * (j * 256 + i)];
      if (red < 5) continue;
      n++;
      if (red > 138) lit++;
    }
  if (n < 90) throw Error("可用卫星像素不足");
  ctx.strokeStyle = "#ff9b21";
  ctx.lineWidth = 2;
  ctx.beginPath();
  ctx.arc(x, y, 6, 0, 2 * PI);
  ctx.stroke();
  return { utc, bright: lit / n, image: canvas.toDataURL("image/jpeg", 0.92) };
}
async function observe(f, site) {
  const offset = f.utc_offset_seconds * 1000;
  const due = [f.daily.sunrise[0], f.daily.sunset[0]].some((t) => {
    const left = (Date.parse(t + "Z") - offset - Date.now()) / 60000;
    return left >= -15 && left <= 60;
  });
  if (!due) return null;
  const { utc, bright } = await satellite(site);
  const age = Date.now() - utc;
  return age >= 0 && age <= 2400000
    ? { bright, utc, local: utc + offset }
    : null;
}
const siteKey = (s) => s.lat + "," + s.lon;
export function historyRows() {
  try {
    return JSON.parse(localStorage.glowLog || "[]");
  } catch {
    return [];
  }
}
export function bias(rows, site) {
  const pairs = rows.filter(
    (r) => r.site === siteKey(site) && Number.isFinite(r.residual),
  );
  return pairs.length < 5
    ? 0
    : min(
        0.15,
        max(-0.15, pairs.reduce((a, r) => a + r.residual, 0) / pairs.length),
      );
}
export function logForecast(f) {
  const rows = historyRows(),
    site = siteKey(f.site),
    now = Date.now() + f.utc_offset_seconds * 1000;
  for (const e of f.events) {
    const at = Date.parse(e.at + "Z"),
      left = (at - now) / 60000;
    if (left < -15 || left >= 1440) continue;
    const key = site + e.day + e.dawn;
    let row = rows.find((r) => r.key === key);
    if (left > 0) {
      if (!row) {
        row = { key, site, name: f.site.name, day: e.day, dawn: e.dawn };
        rows.push(row);
      }
      Object.assign(row, { score: e.score, peak: e.peak });
      if (left >= 60) row.proxy = proxy(e.sky);
    }
    if (f.obs && row?.proxy != null) {
      const gap = abs(f.obs.local - at);
      if (gap <= 1200000 && gap < (row.gap ?? Infinity))
        Object.assign(row, { gap, residual: f.obs.bright - row.proxy });
    }
  }
  try {
    localStorage.glowLog = JSON.stringify(rows.slice(-60));
  } catch {}
}
export async function region(points, e, zone) {
  if (!points.length) return [];
  const raw = await request(
    root +
      "latitude=" +
      points.map((p) => p.lat).join(",") +
      "&longitude=" +
      points.map((p) => p.lon).join(",") +
      "&hourly=" +
      cloud +
      ",precipitation,visibility&daily=sunrise,sunset&forecast_days=7&timezone=" +
      encodeURIComponent(zone) +
      "&models=ecmwf_ifs",
  );
  return [raw]
    .flat()
    .flatMap((f, k) => {
      const i = f.daily?.time.indexOf(e.day);
      if (!(i >= 0) || !points[k]) return [];
      f.site = points[k];
      const match = event(f, null, i, e.dawn);
      return match ? [{ ...points[k], ...match }] : [];
    })
    .sort((a, b) => b.score - a.score);
}
