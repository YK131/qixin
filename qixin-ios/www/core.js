export const pad = (x) => String(x).padStart(2, "0");
export function iso(d = new Date()) {
  return d.getFullYear() + "-" + pad(d.getMonth() + 1) + "-" + pad(d.getDate());
}
export function add(day, n) {
  let d = new Date(day + "T12:00");
  d.setDate(d.getDate() + n);
  return iso(d);
}
export const index = (d) => (new Date(d + "T12:00").getDay() + 6) % 7;
export const monday = (d) => add(d, -index(d));
export const offset = (a, b) =>
  Math.round((Date.parse(b) - Date.parse(a)) / 86400000);
export const tableID = "f718b57c8fa24b95bb65f1694a6ff2b9";
export function lessons(table, day) {
  const n = offset(table.monday, day),
    week = Math.floor(n / 7) + 1,
    out = [];
  table.weekly.forEach((c, i) => {
    const changes = c.changes || [];
    if (
      index(day) + 1 === c.day &&
      week >= (c.first || 1) &&
      (!c.last || week <= c.last) &&
      (!c.parity || week % 2 === c.parity % 2) &&
      !changes.some((e) => e.week === week)
    )
      out.push({ ...c, i });
    for (const e of changes)
      if (!e.cancelled && e.offset === n)
        out.push({ ...c, ...e, i, moved: true });
  });
  return out.sort((a, b) => a.start.localeCompare(b.start));
}
export const uid = () =>
  Array.from(crypto.getRandomValues(new Uint8Array(16)), (x) =>
    x.toString(16).padStart(2, "0"),
  ).join("");
export function merge(rows, incoming) {
  for (const r of incoming)
    if (
      /^[a-f0-9]{32}$/.test(r.id) &&
      (!rows[r.id] || rows[r.id].revision < r.revision)
    )
      rows[r.id] = r;
  return rows;
}
export function noteBody(d) {
  try {
    return JSON.parse(d.body_json)
      .map((v) => v.text)
      .join("");
  } catch {
    return "";
  }
}
export const native = () => window.Capacitor?.isNativePlatform?.();
export const call = (plugin, method, options = {}) =>
  window.Capacitor.nativePromise(plugin, method, options);
export async function request(url, body, token) {
  const method = body ? "POST" : "GET",
    headers = body ? { "Content-Type": "application/json" } : {};
  if (token) headers.Authorization = "Bearer " + token;
  let status, data;
  if (native()) {
    const r = await call("CapacitorHttp", "request", {
      url,
      method,
      headers,
      ...(body ? { data: body } : {}),
      connectTimeout: 12000,
      readTimeout: 25000,
      disableRedirects: true,
      responseType: "json",
    });
    status = r.status;
    data = r.data;
  } else {
    const controller = new AbortController(),
      timer = setTimeout(() => controller.abort(), 25000);
    try {
      const r = await fetch(url, {
        method,
        headers,
        body: body ? JSON.stringify(body) : undefined,
        redirect: "error",
        signal: controller.signal,
      });
      status = r.status;
      data = await r.json();
    } finally {
      clearTimeout(timer);
    }
  }
  if (status < 200 || status >= 300 || !data)
    throw Error(data?.error || "服务暂时不可用，请检查地址与网络");
  return data;
}
export async function sync(session, change) {
  let after = session.after,
    rows = [],
    result;
  do {
    const r = await request(
      session.origin + "/v1/sync",
      { after, changes: change ? [change] : [] },
      session.token,
    );
    if (change) result = r.results[0];
    if (
      !Array.isArray(r.rows) ||
      !Number.isSafeInteger(r.after) ||
      (r.more && r.after <= after)
    )
      throw Error("同步响应异常");
    rows.push(...r.rows);
    after = r.after;
    change = null;
    if (!r.more) break;
  } while (true);
  if (result) rows.push(result.row);
  merge(session.rows, rows);
  session.after = after;
  if (result && !result.applied)
    throw Error("另一设备已更新此记录。已取回新版，请重新打开后再编辑。");
}
