import { categories, notices } from "./campus.js";
import { plan, schedule } from "./alerts.js";
import {
  iso,
  add,
  monday,
  index,
  offset,
  lessons,
  tableID,
  noteBody,
  uid,
  native,
  call,
  request,
  sync,
  pad,
} from "./core.js";
import { condition, clock, loadWeather, report } from "./weather.js";
const $ = (q) => document.querySelector(q),
  page = $("main"),
  shade = $("#shade"),
  sheet = $("section");
const esc = (t) =>
  String(t ?? "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
let tab = 0,
  day = iso(),
  session = null,
  local = JSON.parse(localStorage.records || "{}"),
  weather = JSON.parse(localStorage.forecast || "null"),
  catalog,
  serial = 0,
  bindings = new Map(),
  saving = false,
  toastID;
const labels = ["今日", "日历", "课表", "随笔", "天气", "工具"],
  weekdays = [..."一二三四五六日"];
const paths = [
  "M3 11L12 3L21 11V21H15V14H9V21H3Z",
  "M3 5H21V21H3ZM3 10H21M8 3V7M16 3V7M8 15H11",
  "M3 4H21V20H3ZM3 10H21M3 15H21M10 4V20",
  "M20 12V21H3V4H12M8 16L9 12L18 3L21 6L12 15Z",
  "M7 18A5 5 0 1 1 8 8A7 7 0 0 1 21 12A5 5 0 0 1 17 18ZM4 3L6 5M14 1V4",
  "M3 3H10V10H3ZM14 3H21V10H14ZM3 14H10V21H3ZM14 17H21M17.5 14V21",
];
const btn = (text, fn, cls = "") => {
  bindings.set(++serial, fn);
  return `<button type="button" class="${cls}" data-id="${serial}">${text}</button>`;
};
const box = (title, body, action = "", cls = "") =>
  `<article class="${cls}"><header><h2>${title}</h2>${action}</header>${body}</article>`;
const field = (name, label, value = "", type = "text", attrs = "") =>
  `<label>${label}<input name="${name}" type="${type}" value="${esc(value)}" ${attrs}></label>`;
const pick = (name, label, values, selected) =>
  `<label>${label}<select name="${name}">${values.map((x, i) => `<option value="${i}" ${i == selected ? "selected" : ""}>${esc(x)}</option>`).join("")}</select></label>`;
const area = (name, title, value = "") =>
  `<label>${title}<textarea name="${name}" maxlength="12000">${esc(value)}</textarea></label>`;
const empty = (t) => `<div class="empty">${t}</div>`;
const rows = () => session?.rows ?? local;
const records = (kind) =>
  Object.values(rows())
    .filter((r) => r.data && r.kind === kind && r.id !== tableID)
    .sort((a, b) =>
      ((a.data.local_date || "") + (a.data.start_time || "")).localeCompare(
        b.data.local_date + (b.data.start_time || ""),
      ),
    );
function toast(s) {
  const out = $("output");
  out.textContent = s;
  out.hidden = false;
  clearTimeout(toastID);
  toastID = setTimeout(() => (out.hidden = true), 3500);
}
function close() {
  stopCompass();
  shade.hidden = true;
  sheet.replaceChildren();
  document.body.style.overflow = "";
}
function modal(title, html, submit, label = "保存") {
  stopCompass();
  sheet.innerHTML = `<header><h2>${esc(title)}</h2>${btn("关闭", close, "plain")}</header><form>${html}${submit ? `<div class="stack"><button class="primary">${label}</button></div>` : ""}</form>`;
  shade.hidden = false;
  sheet.scrollTop = 0;
  document.body.style.overflow = "hidden";
  const form = $("form");
  form.onsubmit = (e) => {
    e.preventDefault();
    if (submit)
      run(() => submit(Object.fromEntries(new FormData(form))), e.submitter);
  };
}
async function run(fn, b) {
  if (saving || !fn) return;
  if (b) b.disabled = true;
  try {
    await fn();
  } catch (e) {
    toast(e.message || "操作失败");
  } finally {
    if (b) b.disabled = false;
  }
}
document.onclick = (e) => {
  if (e.target === shade) return close();
  let b = e.target.closest("button[data-id]");
  if (b) run(bindings.get(+b.dataset.id), b);
};
document.onkeydown = (e) => {
  if (e.key === "Escape") close();
};
function go(i) {
  $("output").hidden = true;
  tab = i;
  close();
  render();
  scrollTo(0, 0);
}
function render() {
  bindings.clear();
  const mode = localStorage.theme || "auto";
  document.documentElement.dataset.theme =
    mode === "auto"
      ? matchMedia("(prefers-color-scheme:dark)").matches
        ? "dark"
        : "light"
      : mode;
  page.innerHTML =
    `<header><div><small>${tab === 0 ? iso() + "　星期" + weekdays[index(iso())] : "栖心　/　QIXIN"}</small><h1>${tab === 0 ? "今日栖居" : labels[tab]}</h1></div>${btn(session ? esc(session.name) : "本机 · 登录", account)}</header>` +
    [home, calendar, courses, notes, sky, tools][tab]();
  $("nav").innerHTML = labels
    .map((t, i) =>
      btn(
        `<svg viewBox="0 0 24 24"><path d="${paths[i]}"/></svg>${t}`,
        () => go(i),
        tab === i ? "active" : "",
      ),
    )
    .join("");
  tick();
  if (native() && localStorage.widget === "on") updateWidget().catch(() => {});
}
async function save(kind, data, r) {
  const change = { id: r?.id || uid(), revision: r?.revision || 0, kind, data };
  saving = true;
  try {
    if (session) {
      try {
        await sync(session, change);
      } catch (e) {
        if (session.rows[change.id]?.revision > change.revision) {
          close();
          render();
        }
        throw e;
      }
    } else {
      const next = { ...local, [change.id]: change };
      if (!data) delete next[change.id];
      localStorage.records = JSON.stringify(next);
      local = next;
    }
    close();
    render();
  } finally {
    saving = false;
  }
}
async function post(path, data) {
  return request(session.origin + "/v1/" + path, data, session.token);
}
function account() {
  if (session)
    return modal(
      session.name,
      `<p>${esc(session.origin)}</p><small>云端记录与本机分开。结束会话后回到本机。</small><div class="stack">${btn(
        "刷新云端记录",
        async () => {
          saving = true;
          try {
            await sync(session);
            close();
            render();
            toast("已同步");
          } finally {
            saving = false;
          }
        },
        "primary",
      )}${btn("好友与私聊", friends)}${btn("退出账号", async () => {
        try {
          if (native())
            await schedule([]).catch(() => toast("请检查系统通知设置"));
          await post("logout", {});
        } finally {
          session = null;
          go(0);
        }
      })}</div>`,
    );
  modal(
    "栖心账号",
    field(
      "origin",
      "同步服务 HTTPS 根地址",
      localStorage.server || "",
      "url",
      "required",
    ) +
      field(
        "username",
        "账号",
        "",
        "text",
        'required autocomplete="username"',
      ) +
      field(
        "password",
        "密码",
        "",
        "password",
        'required autocomplete="current-password"',
      ) +
      field("invite", "邀请码（仅注册时填写）") +
      "<p><small>只连接可信的栖心服务。登录后使用云端记录，不上传本机笔记。关闭应用进程后需要重新登录。</small></p>",
    async (d) => {
      const url = new URL(d.origin);
      if (
        url.protocol !== "https:" ||
        url.username ||
        url.password ||
        url.search ||
        url.hash ||
        url.pathname !== "/"
      )
        throw Error("请使用 HTTPS 根地址");
      delete d.origin;
      saving = true;
      try {
        const user = await request(
          url.origin + "/v1/" + (d.invite ? "register" : "login"),
          d,
        );
        if (!user.token || !user.username) throw Error("登录失败");
        const next = {
          origin: url.origin,
          token: user.token,
          name: user.username,
          rows: {},
          after: 0,
        };
        await sync(next);
        session = next;
        localStorage.server = url.origin;
        go(0);
      } finally {
        saving = false;
      }
    },
    "登录 / 注册",
  );
}
const names = { task: "待办", schedule: "日程", mood: "心情", note: "随笔" };
const now = () => iso() + "T" + new Date().toTimeString().slice(0, 8);
function edit(kind, r, date = iso()) {
  const d = r?.data || {},
    moods = Object.keys(catalog.moods);
  if (d.mood && !moods.includes(d.mood)) moods.push(d.mood);
  let html = field(
    "local_date",
    "日期",
    d.local_date || date,
    "date",
    "required",
  );
  html +=
    kind === "mood"
      ? pick("mood", "心情", moods, Math.max(0, moods.indexOf(d.mood))) +
        field("activity", "活动", d.activity || "")
      : field("title", "标题", d.title || "", "text", "required maxlength=500");
  if (kind === "note")
    html += area("body", "正文 · 以纯文本编辑", r ? noteBody(d) : "");
  if (kind === "schedule")
    html += field("start_time", "开始时间", d.start_time || "", "time");
  if (["schedule", "mood"].includes(kind))
    html += area("note", "补充记录", d.note);
  if (r)
    html += btn(
      "删除",
      () => {
        if (confirm("删除这条记录？")) return save(kind, null, r);
      },
      "danger",
    );
  modal((r ? "编辑" : "新建") + names[kind], html, async (data) => {
    const stamp = now();
    if (kind === "task")
      data = { quote_id: "", done: 0, completed_at: null, ...d, ...data };
    if (kind === "mood")
      data = {
        weather: "",
        temperature: null,
        ...d,
        ...data,
        mood: moods[data.mood],
      };
    if (kind === "note") {
      if (
        r &&
        data.body !== noteBody(d) &&
        JSON.parse(d.body_json).some((x) => Object.keys(x).length > 1) &&
        !confirm("修改正文将去除原有富文本格式。继续吗？")
      )
        return;
      data.body_json =
        r && data.body === noteBody(d)
          ? d.body_json
          : JSON.stringify([{ text: data.body }]);
      delete data.body;
      data.updated_at = stamp;
    }
    data.created_at = d.created_at || stamp;
    await save(kind, data, r);
  });
}
function entries(kind, date) {
  return (
    records(kind)
      .filter((r) => !date || r.data.local_date === date)
      .map((r) => {
        const d = r.data;
        return `<div class="list">${kind === "task" ? btn(d.done ? "✓" : "○", () => save(kind, { ...d, done: +!d.done, completed_at: d.done ? null : now() }, r)) : ""}${btn(esc([d.start_time, d.title || d.mood].filter(Boolean).join("　")) + `<small>${esc(d.note || d.activity)}</small>`, () => edit(kind, r), "item " + (d.done ? "done" : ""))}</div>`;
      })
      .join("") || empty("还没有" + names[kind])
  );
}
function daily(date) {
  return ["task", "schedule", "mood"]
    .map((k) =>
      box(
        names[k],
        entries(k, date),
        btn("＋ 添加", () => edit(k, null, date), "plain"),
      ),
    )
    .join("");
}
let quote = Math.floor(Date.now() / 86400000);
function home() {
  const q = catalog.quotes[quote % catalog.quotes.length];
  return (
    box(
      "今日一读",
      `<blockquote>${esc(q.text)}</blockquote><small>${esc(q.source)}</small>`,
      btn(
        "解读",
        () =>
          modal(
            q.concept,
            `<p>${esc(q.explanation)}</p>${btn("再读一篇", () => {
              quote++;
              go(0);
            })}`,
          ),
        "plain",
      ),
    ) +
    (weather
      ? hero(weather)
      : box(
          "当地天气",
          "<small>查看 EC 预报、空气质量与朝晚霞</small>",
          btn("选择地点", cities),
        )) +
    box(
      "今日课程",
      lessonList(iso(), false),
      btn("周课表 ›", () => go(2), "plain"),
    ) +
    daily(iso())
  );
}
function calendar() {
  const first = day.slice(0, 8) + "01",
    start = monday(first),
    days = Array.from({ length: 42 }, (_, i) => add(start, i));
  const change = (n) => {
    day = iso(new Date(+day.slice(0, 4), +day.slice(5, 7) - 1 + n, 1));
    render();
  };
  return (
    box(
      day.slice(0, 7),
      `<div class="grid">${weekdays.map((d) => "<small>" + d + "</small>").join("")}${days
        .map((d) =>
          d.slice(0, 7) !== day.slice(0, 7)
            ? "<span></span>"
            : btn(
                +d.slice(8),
                () => {
                  day = d;
                  render();
                },
                (day === d ? "primary " : "") +
                  (Object.values(rows()).some(
                    (r) => r.id !== tableID && r.data?.local_date === d,
                  )
                    ? "dot"
                    : ""),
              ),
        )
        .join("")}</div>`,
      `<div class="wrap">${btn("‹", () => change(-1))}${btn("今天", () => {
        day = iso();
        render();
      })}${btn("›", () => change(1))}</div>`,
    ) +
    box(day, lessonList(day, false)) +
    daily(day)
  );
}
function notes() {
  return box(
    "随笔集",
    records("note")
      .reverse()
      .map((r) =>
        btn(
          `<small>${esc(r.data.local_date)}</small><b>${esc(r.data.title || "无题")}</b><p>${esc(noteBody(r.data).slice(0, 100))}</p>`,
          () => edit("note", r),
          "item",
        ),
      )
      .join("<hr>") || empty("记下今天想留住的片刻。"),
    btn("＋ 写随笔", () => edit("note"), "primary"),
  );
}

function table() {
  const r = rows()[tableID];
  if (!r?.data)
    return { version: 2, weekly: [], study: [], monday: monday(iso()) };
  try {
    const v = JSON.parse(r.data.body_json)[0].qixin_timetable;
    if ([1, 2].includes(v.version) && Array.isArray(v.weekly) && v.monday)
      return { ...v, study: v.study || [] };
  } catch {}
  return null;
}
function setTable(t) {
  const stamp = now();
  return save(
    "note",
    {
      title: "栖心课程表 · 同步数据",
      created_at: stamp,
      updated_at: stamp,
      local_date: iso(),
      body_json: JSON.stringify([
        {
          text: "请在栖心课程表中编辑。",
          qixin_timetable: { ...t, version: 2 },
        },
      ]),
    },
    rows()[tableID] || { id: tableID, revision: 0 },
  );
}
function lessonList(d, editable = true) {
  const t = table();
  if (!t) return empty("课表版本暂不兼容");
  return (
    lessons(t, d)
      .map(
        (c) =>
          `<div class="list">${btn(`<small>${esc(c.start)} – ${esc(c.end)}　${esc(c.room)}</small>${esc(c.title)}${c.moved ? " · 调课" : ""}`, () => (editable ? course(c.i) : go(2)), "item")}</div>`,
      )
      .join("") || empty("今天没有课")
  );
}
function course(i = -1) {
  const t = table(),
    c = t.weekly[i] || {
      day: index(day) + 1,
      start: "08:00",
      end: "09:35",
      first: 1,
      last: 0,
      parity: 0,
      lead: -1,
    };
  const del =
    i < 0
      ? ""
      : btn(
          "删除整门课程",
          () => {
            if (confirm("删除所有周次及调课记录？")) {
              t.weekly.splice(i, 1);
              return setTable(t);
            }
          },
          "danger",
        );
  modal(
    i < 0 ? "添加课程" : "编辑整门课程",
    field("title", "课程", c.title, "text", "required maxlength=100") +
      field("room", "教室", c.room, "text", "maxlength=100") +
      `<div class="row">${pick("day", "星期", weekdays, c.day - 1)}${pick("parity", "重复", ["每周", "单周", "双周"], c.parity)}</div><div class="row">${field("start", "开始", c.start, "time", "required")}${field("end", "结束", c.end, "time", "required")}</div><div class="row">${field("first", "起始周", c.first, "number", "required min=1 max=99")}${field("last", "结束周 · 0 不限", c.last, "number", "required min=0 max=99")}</div>` +
      del,
    (d) => {
      const next = {
        ...c,
        ...d,
        title: d.title.trim(),
        day: +d.day + 1,
        first: +d.first,
        last: +d.last,
        parity: +d.parity,
      };
      if (
        !next.title ||
        next.start >= next.end ||
        (next.last && next.first > next.last) ||
        (next.first === next.last &&
          next.parity &&
          next.parity % 2 !== next.first % 2)
      )
        throw Error("请检查名称、上课时间和周次");
      if (
        c.changes?.some(
          (e) =>
            e.week < next.first ||
            (next.last && e.week > next.last) ||
            (next.parity && e.week % 2 !== next.parity % 2),
        )
      )
        throw Error("该范围与已有调课记录冲突");
      t.weekly[i < 0 ? t.weekly.length : i] = next;
      return setTable(t);
    },
  );
}
function study(i = -1) {
  const t = table(),
    s = t.study[i] || {
      id: uid(),
      due: day + "T18:00",
      course: "",
      room: "",
      seat: "",
      notes: "",
      done: false,
    };
  modal(
    "学习安排",
    pick("exam", "类别", ["作业", "考试"], +!!s.exam) +
      field("title", "名称", s.title, "text", "required maxlength=100") +
      field("course", "课程", s.course, "text", "maxlength=100") +
      field("due", "时间", s.due, "datetime-local", "required") +
      field("room", "地点", s.room, "text", "maxlength=100") +
      field("seat", "座位", s.seat, "text", "maxlength=40") +
      area("notes", "备注", s.notes) +
      (i < 0
        ? ""
        : btn(
            "删除",
            () => {
              if (confirm("删除学习安排？")) {
                t.study.splice(i, 1);
                return setTable(t);
              }
            },
            "danger",
          )),
    (d) => {
      if (!d.title.trim() || d.notes.length > 2000)
        throw Error("请填写名称，备注限 2000 字");
      t.study[i < 0 ? t.study.length : i] = {
        ...s,
        ...d,
        exam: d.exam === "1",
      };
      return setTable(t);
    },
  );
}
async function shareWeek() {
  const text =
    "栖心课表 · " +
    monday(day) +
    "\n" +
    weekdays
      .map((w, i) => {
        let d = add(monday(day), i);
        return (
          "周" +
          w +
          " " +
          d +
          "\n" +
          (lessons(table(), d)
            .map((c) => c.start + "–" + c.end + " " + c.title + " " + c.room)
            .join("\n") || "无课")
        );
      })
      .join("\n\n");
  if (native()) return call("Share", "share", { text });
  if (navigator.share) return navigator.share({ text });
  modal("复制课表", area("share", "本周课程", text));
}
function courses() {
  const t = table();
  if (!t) return empty("请先用安卓端检查课表版本");
  let w = Math.floor(offset(t.monday, day) / 7) + 1;
  const shift = (n) => {
    day = add(day, n);
    render();
  };
  return (
    box(
      w > 0 ? "第 " + w + " 周" : "开学前",
      `<div class="row">${btn("‹ 上周", () => shift(-7))}${btn("今天", () => {
        day = iso();
        render();
      })}${btn("下周 ›", () => shift(7))}</div><p class="grid">${weekdays
        .map((x, i) => {
          const d = add(monday(day), i);
          return btn(
            x + "<br>" + d.slice(8),
            () => {
              day = d;
              render();
            },
            day === d ? "primary" : lessons(t, d).length ? "dot" : "",
          );
        })
        .join("")}</p>`,
      btn(
        "设置开学日",
        () =>
          modal(
            "学期设置",
            field("date", "第一周内任意一天", t.monday, "date", "required"),
            (d) => setTable({ ...t, monday: monday(d.date) }),
          ),
        "plain",
      ),
    ) +
    box(
      day,
      lessonList(day) +
        `<div class="row">${btn("全部课程", () => modal("全部课程", t.weekly.map((c, i) => btn(esc(c.title) + " · 周" + weekdays[c.day - 1], () => course(i))).join(" ") || empty("暂无课程")))}${btn("分享本周", shareWeek)}</div>`,
      btn("＋ 课程", () => course(), "primary"),
    ) +
    box(
      "作业与考试",
      t.study
        .map(
          (s, i) =>
            `<div class="list">${btn(s.done ? "✓" : "○", () => {
              s.done = !s.done;
              return setTable(t);
            })}${btn((s.exam ? "考试" : "作业") + " · " + esc(s.title) + "<small>" + esc(s.due.replace("T", " ")) + " " + esc(s.room) + "</small>", () => study(i), "item " + (s.done ? "done" : ""))}</div>`,
        )
        .join("") || empty("暂无学习安排"),
      btn("＋ 添加", () => study(), "plain"),
    )
  );
}
async function friends() {
  if (!session) return account();
  const who = session;
  const social = (action, user = "", extra = {}) =>
    post("social", { action, user, ...extra });
  const contacts = (await social("contacts")).contacts || [];
  if (session !== who) return;
  const mutate = async (a, u) => {
    await social(a, u);
    await friends();
  };
  const chat = async (user) => {
    const { messages } = await social("chat", user);
    if (session !== who) return;
    modal(
      user,
      messages
        .map((m) =>
          box(m.mine ? "我" : esc(user), "<p>" + esc(m.body) + "</p>"),
        )
        .join("") + area("msg", "消息"),
      async (d) => {
        if (d.msg.trim()) {
          await social("send", user, { body: d.msg.trim(), nonce: uid() });
          await chat(user);
        }
      },
      "发送",
    );
  };
  modal(
    "好友",
    contacts
      .map(({ user, state }) =>
        box(
          esc(user),
          state === "friend"
            ? btn("私聊", () => chat(user))
            : state === "received"
              ? btn("接受", () => mutate("accept", user))
              : "等待对方接受",
          btn(
            "移除",
            () => confirm("确认移除？") && mutate("remove", user),
            "plain",
          ),
        ),
      )
      .join("") + field("name", "邀请好友", "", "text", "required"),
    (d) => mutate("invite", d.name.trim()),
    "发送邀请",
  );
}
function hero(f) {
  return box(
    esc(f.site.name),
    `<div class="big">${Math.round(f.current.temperature_2m)}°　${condition(f.current.weather_code)}</div><small>体感 ${Math.round(f.current.apparent_temperature)}°　湿度 ${+f.current.relative_humidity_2m}%　风速 ${+f.current.wind_speed_10m} km/h</small><small>ECMWF IFS · ${esc(f.current.time.replace("T", " "))} 当地时间</small>`,
    btn(tab === 4 ? "刷新" : "查看天气", () =>
      tab === 4 ? refreshWeather(f.site) : go(4),
    ),
    "sky " +
      ({ 晴: "clear", 雨: "wet", 雪: "snow", 雷雨: "storm" }[
        condition(f.current.weather_code)
      ] || "cloud"),
  );
}
const favorites = () => JSON.parse(localStorage.cities || "[]");
let weatherBusy = false;
async function refreshWeather(site) {
  if (weatherBusy) return toast("天气更新中…");
  const from = tab;
  weatherBusy = true;
  toast("正在获取 EC 预报…");
  try {
    const f = await loadWeather(site);
    f.fetched = Date.now();
    localStorage.forecast = JSON.stringify(f);
    weather = f;
    if (tab !== from) return toast("天气已更新");
    go(4);
  } finally {
    weatherBusy = false;
  }
}
function cities() {
  const places = favorites(),
    site = weather?.site;
  const choose = (s) => btn(esc(s.name), () => refreshWeather(s), "item");
  modal(
    "天气地点",
    `<small>使用 Open-Meteo 查询所选位置及周边光路，定位仅在点击时请求。</small><div class="row">${btn("南京", () => refreshWeather({ name: "南京", lat: 32.0603, lon: 118.7969 }))}${btn(
      "定位当前位置",
      async () => {
        let p = native()
          ? await call("Geolocation", "getCurrentPosition", { timeout: 15000 })
          : await new Promise((r, j) =>
              navigator.geolocation.getCurrentPosition(r, j),
            );
        await refreshWeather({
          name: "当前位置",
          lat: +p.coords.latitude.toFixed(2),
          lon: +p.coords.longitude.toFixed(2),
        });
      },
    )}</div>` +
      places
        .map(
          (s, i) =>
            `<div class="list">${choose(s)}${btn(
              "移除",
              () => {
                places.splice(i, 1);
                localStorage.cities = JSON.stringify(places);
                cities();
              },
              "plain",
            )}</div>`,
        )
        .join("") +
      (site && !places.some((p) => p.lat === site.lat && p.lon === site.lon)
        ? btn("收藏 " + esc(site.name), () => {
            localStorage.cities = JSON.stringify([...places, site]);
            cities();
          })
        : "") +
      field("q", "城市名称", "", "search", "required minlength=2") +
      '<div id="results" class="stack"></div>',
    async (d) => {
      const el = $("#results"),
        r = await request(
          "https://geocoding-api.open-meteo.com/v1/search?language=zh&count=8&name=" +
            encodeURIComponent(d.q),
        );
      el.innerHTML =
        r.results
          ?.map((p) =>
            choose({
              name: [p.name, p.admin1, p.country].filter(Boolean).join(" · "),
              lat: p.latitude,
              lon: p.longitude,
            }),
          )
          .join("") || empty("没有找到地点");
    },
    "搜索城市",
  );
}
function line(values, labels, width = 310) {
  const lo = Math.min(...values),
    hi = Math.max(...values),
    dx = (width - 40) / (values.length - 1);
  const pts = values.map((v, i) => [
    20 + i * dx,
    76 - ((v - lo) * 48) / Math.max(hi - lo, 1),
  ]);
  return `<div class="scroll"><svg width="${width}" height="110" style="min-width:${width}px"><polyline points="${pts.join(" ")}" stroke="var(--accent)" stroke-width="2" fill="none"/>${pts.map(([x, y], i) => `<circle cx="${x}" cy="${y}" r="3" fill="var(--accent)"/><g text-anchor="middle" font-size="11" fill="currentColor"><text x="${x}" y="${y - 10}">${values[i]}</text><text x="${x}" y="102">${esc(labels[i])}</text></g>`).join("")}</svg></div>`;
}
import { satellite, historyRows, region } from "./weather.js";
import { CITIES, PARKS } from "./places.js";
const fmt = (x, suffix = "") =>
  Number.isFinite(x) ? x.toFixed(2) + suffix : "—";
let stopCompass = () => {};
async function compass(e) {
  stopCompass();
  const label = $("#compass");
  if (!window.DeviceOrientationEvent)
    throw Error("无方向传感器，请用系统指南针查看真北方位");
  if (
    DeviceOrientationEvent.requestPermission &&
    (await DeviceOrientationEvent.requestPermission()) !== "granted"
  )
    throw Error("未获得方向权限");
  if (!label.isConnected) return;
  label.textContent = "请平放手机，远离金属物体";
  const update = (o) => {
    if (!Number.isFinite(o.webkitCompassHeading)) return;
    const d = Math.round(
      ((e.bearing - o.webkitCompassHeading + 540) % 360) - 180,
    );
    label.textContent =
      "磁北参考 · " +
      (Math.abs(d) < 5
        ? "方向接近"
        : (d < 0 ? "← 左转 " : "右转 → ") + Math.abs(d) + "°") +
      " · 真北目标 " +
      e.bearing +
      "°";
  };
  window.addEventListener("deviceorientation", update);
  stopCompass = () => window.removeEventListener("deviceorientation", update);
}
async function showSatellite() {
  const container = $("#region");
  container.textContent = "加载葵花卫星 B13 红外图…";
  try {
    const s = await satellite(weather.site);
    container.innerHTML =
      '<img style="width:100%;border-radius:18px" alt="葵花卫星红外图" src="' +
      s.image +
      '"><small>日本气象厅 · ' +
      new Date(s.utc).toISOString().slice(0, 16).replace("T", " ") +
      " UTC · 橙圈为所选位置，亮区占比 " +
      Math.round(s.bright * 100) +
      "%。冷云亮度不能直接当成云量。</small>";
  } catch (err) {
    container.textContent = "卫星图暂不可用，请检查覆盖范围和网络。";
  }
}
async function mapView(e, near) {
  const el = $("#region"),
    s = weather.site;
  el.textContent = "正在获取区域预报…";
  let points = CITIES;
  if (near) {
    const dist = (p) =>
      111 *
      Math.hypot(
        s.lat - p.lat,
        (s.lon - p.lon) * Math.cos((s.lat * Math.PI) / 180),
      );
    points = PARKS.map((p) => ({ ...p, d: dist(p) })).filter((p) => p.d <= 35);
  }
  try {
    const list = await region(
      points,
      e,
      near ? weather.timezone : "Asia/Shanghai",
    );
    if (!list.length) {
      el.textContent = near
        ? "附近暂无内置观赏点，建议寻找朝向 " + e.bearing + "° 的开阔地。"
        : "当天暂无城市预报";
      return;
    }
    const text = (p) =>
      p.name +
      "　" +
      p.score +
      " 分　" +
      p.window +
      (near ? " · " + p.d.toFixed(1) + " km" : "");
    const dots = list
      .map(
        (p, i) =>
          '<circle data-city="' +
          i +
          '" cx="' +
          (p.lon - 72) * 5 +
          '" cy="' +
          (56 - p.lat) * 5 +
          '" fill="' +
          (p.score >= 75
            ? "#ff714f"
            : p.score >= 55
              ? "#ffaf56"
              : p.score >= 30
                ? "#f8de77"
                : "#81b9ea") +
          '" r="4"/>',
      )
      .join("");
    el.innerHTML =
      "<p>" +
      e.day +
      (e.dawn ? " 朝霞" : " 晚霞") +
      (near ? " · 附近观赏点" : " · 全国热力图") +
      "</p>" +
      (near
        ? ""
        : '<svg style="background:#162b44;border-radius:15px" viewBox="0 0 315 205">' +
          dots +
          '</svg><b id="picked">' +
          esc(text(list[0])) +
          "</b>") +
      "<small>仅按当地 EC 基础数据粗排，未计算远方光路。" +
      (near
        ? "请核实开放时间及现场视野。"
        : "北京时间 · 点选城市查看时段，蓝色偏弱、橙红较佳。") +
      "</small>" +
      list
        .slice(0, 5)
        .map((p) => "<p>" + esc(text(p)) + "</p>")
        .join("");
    el.onclick = (ev) => {
      const p = list[ev.target.dataset.city];
      if (p) el.querySelector("#picked").textContent = text(p);
    };
  } catch {
    el.textContent = "区域预报暂不可用，请稍后重试。";
  }
}
function logView() {
  const rows = historyRows().reverse();
  modal(
    "本机霞光记录",
    "<small>保留最近 60 场。每个地点积累 5 组卫星对照后修正云层偏差，不代表霞光命中率。</small>" +
      btn(
        "清空记录",
        () => {
          if (confirm("清空所有地点的本机霞光记录？")) {
            localStorage.removeItem("glowLog");
            logView();
          }
        },
        "plain",
      ) +
      (rows
        .map((r) =>
          box(
            esc(r.name),
            esc(r.day) +
              " " +
              (r.dawn ? "朝霞" : "晚霞") +
              " " +
              esc(r.peak) +
              " · " +
              Number(r.score) +
              " 分" +
              (r.residual != null
                ? "<small>卫星亮区偏差 " +
                  Math.round(r.residual * 100) +
                  " 个百分点</small>"
                : ""),
          ),
        )
        .join("") || empty("暂无记录，临近日出日落时刷新天气可尝试卫星对照。")),
  );
}
function insight(e) {
  if (!e.air) return empty("请刷新天气以获取新版评分");
  const a = e.air,
    s = e.sky;
  const wind = a.winds
    .filter((w) => Number.isFinite(w[1]) && Number.isFinite(w[2]))
    .map(
      ([p, v, d]) =>
        "<p>" +
        p +
        " hPa　" +
        Math.round(d) +
        "°　" +
        Math.round(v) +
        " km/h</p>",
    )
    .join("");
  const trend =
    e.trend == null
      ? "上游缺少有效取样，未进行移流修正"
      : e.trend > 0.57
        ? "上游云层移入后可能改善"
        : e.trend < 0.43
          ? "上游云层移入后可能变差"
          : "上游云量变化较小";
  return (
    box(
      "云层与光路",
      "<p>低云 " +
        Math.round(s.l * 100) +
        "%　中云 " +
        Math.round(s.m * 100) +
        "%　高云 " +
        Math.round(s.h * 100) +
        "%</p><small>左 / 中 / 右透光指数　" +
        e.directions.map((x) => Math.round(x * 100)).join(" / ") +
        "</small><p>中高云代表高度 " +
        fmt(a.mid) +
        " / " +
        fmt(a.high, " km") +
        "</p><small>缺测时采用典型高度 · 湿层跨度 " +
        fmt(a.depth, " km") +
        "</small><p>气溶胶光学厚度 " +
        fmt(a.aod) +
        "</p><small>PM2.5 " +
        fmt(a.pm) +
        " · 沙尘 " +
        fmt(a.dust, " μg/m³") +
        "</small>",
    ) +
    box("高空风场", wind + "<small>" + trend + "</small>") +
    box(
      "观赏方向",
      '<p id="compass">面向真北顺时针 ' +
        e.bearing +
        "°，避开高楼。磁北与真北有偏差，请用系统指南针核对。</p><small>提前 15 分钟到场，建议低 ISO、曝光补偿 −0.7 EV。避免直视太阳。</small>",
      btn("开启指南针", () => compass(e)),
    ) +
    box(
      "卫星与区域",
      "<p>" +
        (e.sat < 0
          ? "红外一致性修正项 " + fmt(e.sat, " 分")
          : "临近日出、日落刷新天气可尝试红外修正。") +
        '</p><div class="wrap">' +
        btn("卫星云图", showSatellite) +
        btn("48 城", () => mapView(e, false)) +
        btn("附近观赏点", () => mapView(e, true)) +
        '</div><div id="region"></div>' +
        btn("本地记录", logView, "plain"),
    )
  );
}

function glow(e) {
  modal(
    e.day + " " + (e.dawn ? "朝霞" : "晚霞"),
    box(
      e.score + " 分 · " + e.window,
      `<p>峰值约 ${e.peak}　面向真北顺时针 ${e.bearing}°</p><small>黄金时刻 ${e.gold} · 光路取样 ${e.samples}/15</small>`,
      "",
      "sunset",
    ) +
      box(
        "观赏趋势",
        line(
          e.curve,
          e.curve.map((_, i) => clock(e.t + (i - 12) * 5)),
          1250,
        ) +
          "<small>左右滑动查看每 5 分钟的推算值。基于小时预报与太阳高度推算。指数不代表发生概率。</small>",
      ) +
      insight(e),
  );
  const graph = sheet.querySelector(".scroll");
  if (graph) graph.scrollLeft = Math.max(0, 605 - graph.clientWidth / 2);
}
function sky() {
  const manage = btn("切换 / 收藏", cities);
  if (!weather)
    return box(
      "选择天气地点",
      "<p>选择城市后查看七天天气、朝晚霞和空气质量。</p>" +
        btn("选择城市", cities, "primary"),
    );
  const f = weather,
    h = f.hourly,
    d = f.daily,
    a = f.air,
    r = report(f),
    i = Math.max(0, r.i),
    k = a?.time.indexOf(h.time[i]),
    t = h.temperature_2m.slice(i, i + 48);
  return (
    hero(f) +
    (Date.now() - (f.fetched || 0) > 3600000
      ? box("上次保存的预报", "数据已超过一小时，请刷新后再安排出行。")
      : "") +
    `<div class="row">${manage}${btn("户外计时", () => timer("户外"))}</div>` +
    (r.warnings.length
      ? box(
          "未来 24 小时出行风险",
          esc(r.warnings.join(" · ")) +
            "<small>模型估算，以气象台预警为准。</small>",
        )
      : "") +
    box(
      "短时降雨",
      "<p>" +
        esc(r.summary) +
        "</p><small>基于页面所示预报时间 · " +
        (r.fine ? "15 分钟插值估算" : "小时估算") +
        "</small>",
    ) +
    box(
      "小时气温 · °C",
      line(
        t.map(Math.round),
        h.time.slice(i, i + t.length).map((x) => x.slice(11)),
        t.length * 49,
      ),
    ) +
    box(
      "朝霞与晚霞",
      `<p>点选时段查看光路、卫星和观赏方向</p><div class="scroll">${f.events.map((e) => btn(esc(e.day.slice(5)) + "<br>" + (e.dawn ? "朝霞" : "晚霞") + " " + e.score, () => glow(e))).join("") || "暂无资料"}</div>`,
      "",
      "sunset",
    ) +
    box(
      "空气与防晒",
      `<p>美标 AQI　${+a?.us_aqi[k] || "—"}　紫外线　${esc(a?.uv_index[k] ?? "—")}</p><small>PM2.5　${esc(a?.pm2_5[k] ?? "—")} μg/m³ · ECMWF CAMS</small>`,
    ) +
    solar(f) +
    box(
      "降雪专题",
      `<p>${esc(r.snow)}</p><small>积雪深度　${h.snow_depth[i] == null ? "—" : (h.snow_depth[i] * 100).toFixed(1) + " cm"}</small>`,
    ) +
    box(
      "未来七天",
      d.time
        .map(
          (date, j) =>
            `<div class="list"><div class="item">${esc(date.slice(5))}　${condition(d.weather_code[j])}<small>日出 ${esc(d.sunrise[j]?.slice(11))}　日落 ${esc(d.sunset[j]?.slice(11))}</small></div>${Math.round(d.temperature_2m_min[j])}° / ${Math.round(d.temperature_2m_max[j])}°</div>`,
        )
        .join(""),
    ) +
    "<small>数据来自 Open-Meteo · ECMWF · GeoNames。离线时保留上次预报。</small>"
  );
}

let countdown = JSON.parse(localStorage.timer || "null");
function tick() {
  if (!countdown) return;
  const n = Math.ceil((countdown.until - Date.now()) / 1000);
  if (n <= 0) {
    toast(countdown.title + "计时完成");
    countdown = null;
    delete localStorage.timer;
    live();
    if (tab === 5 && shade.hidden) render();
    return;
  }
  const el = $("#clock");
  if (el) el.textContent = pad(Math.floor(n / 60)) + ":" + pad(n % 60);
}
function timer(title) {
  if (countdown) return go(5);
  modal(
    title + "计时",
    field(
      "minutes",
      "分钟",
      title === "户外" ? 30 : 25,
      "number",
      "required min=1 max=180",
    ),
    async (d) => {
      const until = Date.now() + 60000 * Number(d.minutes);
      let notified = false;
      if (native()) {
        try {
          const p = await call("LocalNotifications", "requestPermissions");
          if (p.display === "granted") {
            await call("LocalNotifications", "schedule", {
              notifications: [
                {
                  id: 230,
                  title: title + "时间到",
                  body: "休息一下，看看远处。",
                  schedule: { at: new Date(until).toISOString() },
                },
              ],
            });
            notified = true;
          }
        } catch {}
      }
      countdown = { title, until, notified };
      localStorage.timer = JSON.stringify(countdown);
      live();
      go(5);
    },
    "开始计时",
  );
}
function music() {
  const mood = records("mood").slice(-1)[0]?.data.mood;
  const tracks = catalog.tracks
    .slice()
    .sort(
      (a, b) => Number(b.moods.includes(mood)) - Number(a.moods.includes(mood)),
    );
  modal(
    "情境音乐",
    "<small>优先推荐与最近心情匹配的音乐</small><audio controls loop></audio>" +
      tracks
        .map(
          (t) =>
            `<div class="list">${btn(
              esc(t.title) +
                (t.platform_only ? " ↗" : "") +
                "<small>" +
                esc(t.subtitle) +
                "</small>",
              () => {
                if (t.platform_only) {
                  const links = t.playlists
                    .filter((p) => p.url.startsWith("https://"))
                    .map(
                      (p) =>
                        '<a target="_blank" rel="noopener noreferrer" href="' +
                        esc(p.url) +
                        '">' +
                        esc(p.platform) +
                        " · " +
                        esc(p.label) +
                        "</a>",
                    );
                  return modal(
                    t.title,
                    "<p>此曲目仅提供平台搜索入口。</p>" +
                      links.join("<br><br>"),
                  );
                }
                let player = $("audio");
                player.src = t.audio;
                return player.play();
              },
              "item",
            )}</div>`,
        )
        .join(""),
  );
}
function meal(k = 1) {
  const keys = Object.keys(catalog.meals),
    list = catalog.meals[keys[k]];
  modal(
    "吃什么",
    `<div class="row">${keys.map((v, i) => btn(esc(v), () => meal(i), i === k ? "primary" : "")).join("")}</div><blockquote>${esc(list[Math.floor(Math.random() * list.length)])}</blockquote>${btn("再选一次", () => meal(k))}`,
  );
}
let messages = [],
  aiURL = "",
  model = "",
  apiKey = "";
function ai() {
  modal(
    "AI 对话",
    messages
      .map((m) =>
        box(m.role === "user" ? "我" : "助手", "<p>" + esc(m.content) + "</p>"),
      )
      .join("") +
      `<details ${aiURL ? "" : "open"}><summary>连接设置</summary><small>只使用可信的兼容服务。密钥及对话仅保留在当前进程，发送时包含本次历史消息。</small>${field("url", "完整 HTTPS 对话地址", aiURL, "url", 'required placeholder="https://…/v1/chat/completions"')}${field("model", "模型", model, "text", "required")}${field("key", "API 密钥", apiKey, "password", "autocomplete=off")}</details>` +
      area("prompt", "消息") +
      btn(
        "清除会话与密钥",
        () => {
          messages = [];
          aiURL = model = apiKey = "";
          ai();
        },
        "plain",
      ),
    async (d) => {
      const u = new URL(d.url);
      if (
        u.protocol !== "https:" ||
        u.username ||
        u.password ||
        !d.prompt.trim()
      )
        throw Error("请检查服务地址和消息");
      if (aiURL && aiURL !== u.href) {
        if (apiKey && apiKey === d.key) throw Error("更换地址后请重新配置密钥");
        messages = [];
      }
      aiURL = u.href;
      model = d.model;
      apiKey = d.key;
      const history = [...messages, { role: "user", content: d.prompt }];
      const res = await request(
        aiURL,
        { model, messages: history, stream: false },
        apiKey,
      );
      const content = res.choices?.[0]?.message?.content;
      if (!content) throw Error("未收到回复");
      messages = [...history, { role: "assistant", content }];
      ai();
    },
    "发送",
  );
}
function tools() {
  return (
    (countdown
      ? box(
          esc(countdown.title) + "计时",
          '<div id="clock" class="big"></div><small>' +
            (countdown.notified ? "结束时发送本地通知" : "仅应用内提醒") +
            "</small>",
          btn("结束", async () => {
            if (native() && countdown.notified)
              await call("LocalNotifications", "cancel", {
                notifications: [{ id: 230 }],
              });
            countdown = null;
            delete localStorage.timer;
            live();
            render();
          }),
        )
      : "") +
    box(
      "常用工具",
      `<div class="tools">${btn("校园通知", () => campus())}${btn("专注计时", () => timer("专注"))}${btn("户外计时", () => timer("户外"))}${btn("情境音乐", music)}${btn("吃什么", () => meal())}${btn("AI 对话", ai)}${btn("好友与私聊", friends)}${btn("记录心情", () => edit("mood"))}${btn("写随笔", () => edit("note"))}</div>`,
    ) +
    (native()
      ? box(
          "未来七天提醒",
          "<small>按当前课表、定时日程及最新预报安排本地通知。课程默认提前 10 分钟，霞光达到 75 分提前两小时。最多保留 48 条，变更后请重新安排。退出登录时会清除这些提醒。</small><div class='row'>" +
            btn("安排提醒", async () => {
              const list = plan(
                table(),
                records("schedule").map((r) => r.data),
                weather,
              );
              if (
                !confirm(
                  "用当前安排替换原有课程、日程和天气提醒？锁屏上可能显示标题。",
                )
              )
                return;
              await schedule(list);
              toast("已安排 " + list.length + " 条提醒");
            }) +
            btn("清除提醒", async () => {
              await schedule([]);
              toast("已清除提醒");
            }) +
            "</div>",
        )
      : "") +
    widgetControl() +
    box(
      "最近七天",
      ["task", "mood", "note"]
        .map((k) => {
          let a = records(k).filter(
            (r) =>
              r.data.local_date >= add(iso(), -6) && r.data.local_date <= iso(),
          );
          return (
            "<p>" +
            names[k] +
            "　" +
            a.length +
            (k === "task"
              ? " · 已完成 " + a.filter((r) => r.data.done).length
              : "") +
            "</p>"
          );
        })
        .join(""),
    ) +
    box(
      "外观",
      `<div class="row">${["auto", "light", "dark"]
        .map((m, i) =>
          btn(
            ["跟随系统", "浅色", "深色"][i],
            () => {
              localStorage.theme = m;
              render();
            },
            m === (localStorage.theme || "auto") ? "primary" : "",
          ),
        )
        .join("")}</div>`,
    ) +
    "<small>栖心 iOS · 0.24.1 预览版</small>"
  );
}
matchMedia("(prefers-color-scheme: dark)").addEventListener("change", () => {
  if (shade.hidden && catalog) render();
});
setInterval(tick, 1000);
fetch("./catalog.json")
  .then((r) => r.json())
  .then((c) => {
    catalog = c;
    live();
    render();
  })
  .catch((e) => {
    page.textContent = "无法启动栖心，请检查本地资源。" + e.message;
  });

function updateWidget() {
  if (!native()) return Promise.resolve();
  const t = table(),
    date = iso();
  if (localStorage.widget !== "on") return call("QixinCards", "snapshot");
  const f =
    weather?.current?.time?.startsWith(date) &&
    Date.now() - weather.fetched < 3600000
      ? weather
      : null;
  const next = f?.events.find(
    (e) => e.day === date && e.peak >= f.current.time.slice(11),
  );
  const summary = {
    day: date,
    lessons: t ? lessons(t, date).map((c) => c.start + " " + c.title) : [],
    pending: records("task").filter(
      (r) => r.data.local_date === date && !r.data.done,
    ).length,
    weather: f
      ? f.site.name +
        " " +
        Math.round(f.current.temperature_2m) +
        "° " +
        condition(f.current.weather_code) +
        " · " +
        f.current.time.slice(11)
      : "",
    glow: next
      ? (next.dawn ? "朝霞 " : "晚霞 ") + next.score + " 分 · " + next.peak
      : "",
  };
  return call("QixinCards", "snapshot", { value: JSON.stringify(summary) });
}
function widgetControl() {
  if (!native()) return "";
  const enabled = localStorage.widget === "on";
  return box(
    "今日小组件",
    "<small>iOS 17 及以上。开启后在桌面显示本次打开的课表、待办数量、城市天气和霞光摘要。回到栖心时更新。</small>",
    btn(enabled ? "关闭" : "开启", async () => {
      localStorage.widget = enabled ? "off" : "on";
      try {
        await updateWidget();
      } catch (e) {
        localStorage.widget = enabled ? "on" : "off";
        throw e;
      }
      render();
    }),
  );
}
function live() {
  if (native())
    call("QixinCards", "timer", countdown || {}).catch(() =>
      toast("未能显示实时活动，应用内计时继续"),
    );
}
document.addEventListener("visibilitychange", () => {
  if (!document.hidden && catalog) {
    tick();
    live();
    if (shade.hidden && !saving) render();
  }
});
function solar(f) {
  const rise = f.daily.sunrise[0],
    set = f.daily.sunset[0];
  if (!rise || !set) return "";
  const parse = (t) => Date.parse(t + "Z");
  const progress = Math.max(
    0,
    Math.min(
      1,
      (parse(f.current.time) - parse(rise)) / (parse(set) - parse(rise)),
    ),
  );
  const phase =
    ((parse(f.current.time) - f.utc_offset_seconds * 1000) / 1000 - 947182440) /
    (86400 * 29.530588853);
  const moon = [
    "新月",
    "娥眉月",
    "上弦月",
    "盈凸月",
    "满月",
    "亏凸月",
    "下弦月",
    "残月",
  ][Math.round(phase * 8) % 8];
  const x = 12 + 276 * progress,
    y = 80 - 260 * progress * (1 - progress);
  return box(
    "日月时光",
    '<svg viewBox="0 0 300 90" width="100%"><path d="M12 80 Q150 -50 288 80" fill="none" stroke="var(--accent)" stroke-width="2" stroke-dasharray="4 4"/><circle fill="#f1a344" r="9" cx="' +
      x +
      '" cy="' +
      y +
      '"/></svg><div class="spread"><b>日出 ' +
      esc(rise.slice(11)) +
      "</b><b>日落 " +
      esc(set.slice(11)) +
      "</b></div><small>按预报时刻示意 · 黄金时刻见朝晚霞详情</small>",
    moon + " · " + Math.round(50 * (1 - Math.cos(2 * Math.PI * phase))) + "%",
  );
}

async function campus(i = 0, force = false) {
  modal(
    "校园通知",
    '<div class="row" style="flex-wrap:wrap">' +
      categories
        .map((name, j) => btn(name, () => campus(j), i === j ? "primary" : ""))
        .join("") +
      '</div><div id="campus-alerts"></div><div id="bulletins">正在读取东南大学官网…</div>',
  );
  const el = $("#bulletins");
  if (native()) {
    const panel = $("#campus-alerts");
    const toggle = async (options = {}) => {
      const state = await call("QixinCards", "campusAlerts", options);
      if (panel.isConnected)
        panel.innerHTML =
          btn(state.enabled ? "关闭后台提醒" : "开启后台提醒", () =>
            toggle({ enabled: !state.enabled }),
          ) +
          "<p><small>首次检查不提醒。检查六个栏目首页，时间由系统安排，请允许后台 App 刷新。" +
          esc(state.status) +
          "</small></p>";
    };
    toggle().catch(() => {
      panel.textContent = "后台提醒暂不可用";
    });
  }
  const { rows, failed, at, url } = await notices(i, force);
  if (!el.isConnected) return;
  const link = (url, text) =>
    `<a target="_blank" rel="noopener noreferrer" href="${esc(url)}">${esc(text)}</a>`;
  el.innerHTML =
    '<div class="row">' +
    btn("刷新", () => campus(i, true)) +
    link(url, i === 4 ? "学院官网" : "教务处官网") +
    "</div><small>" +
    (failed ? "部分栏目未更新，可能包含缓存。" : "") +
    (Number.isFinite(at)
      ? "抓取于 " + new Date(at).toLocaleString()
      : "暂时无法连接官网") +
    "</small>" +
    (rows.map((r) => box(r.date, link(r.url, r.title))).join("") ||
      empty("暂未获取相关通知，请查看官网"));
}
