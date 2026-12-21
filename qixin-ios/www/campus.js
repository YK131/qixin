import { call, native } from "./core.js";
export const categories = ["讲座", "竞赛", "选课", "考试", "吴健雄学院"];
const groups = [
  ["cbxx", "kwyxjz", "xyfdjz"],
  ["jsxm"],
  ["jwxx", "jwxx2", "jwxx3"],
  ["jwxx", "jwxx2", "jwxx3"],
  ["tzgg"],
];
export function source(k) {
  return (
    "https://" +
    (k === "tzgg" ? "wjx" : "jwc") +
    ".seu.edu.cn/" +
    k.replace(/\d$/, "") +
    "/list" +
    (k.match(/\d$/)?.[0] || "") +
    ".htm"
  );
}
const filters = [
  /讲座|讲堂|报告会|论坛/,
  /赛|比拼/,
  /选课|补选|退选|改选|选修|停开|重修|预选|课容量|课程调整/,
  /考试|补考|缓考|考核|考场|考务|准考证|查分|成绩复核|考级/,
  /./,
];
export function parse(k, html) {
  const rows = [];
  for (const block of html
    .split(k === "tzgg" ? /<li\b/i : /class="news-item-title"/i)
    .slice(1)) {
    const href = block.match(/<a\s+href=['"]([^'"]+)['"]/i)?.[1];
    let title, date;
    if (k === "tzgg") {
      title = block.match(/class="news_title[^"]*">([^<]+)/)?.[1];
      date = block
        .match(/news_year">(\d{4})<[^]*?news_day">(\d\d)\.(\d\d)</)
        ?.slice(1)
        .join("-");
    } else {
      title = block.match(/\btitle=(['"])(.*?)\1/i)?.[2];
      date = block.match(/news-item-date-ym">\s*(\d{4}-\d\d-\d\d)/)?.[1];
    }
    if (
      !title ||
      !date ||
      !href ||
      !/^(?:\/(?!\/)|https:\/\/(?:mp\.weixin\.qq\.com|(?:wjx|jwc)\.seu\.edu\.cn)\/)/.test(
        href,
      ) ||
      href.includes("\\")
    )
      continue;
    rows.push({
      title: title.replaceAll("&amp;", "&").replaceAll("&nbsp;", " ").trim(),
      date,
      url: new URL(href.replaceAll("&amp;", "&"), source(k)).href,
    });
  }
  if (!rows.length) throw Error("栏目解析失败");
  return rows;
}
async function load(k, force) {
  const key = "seu:" + k;
  let cache;
  try {
    cache = JSON.parse(localStorage.getItem(key));
  } catch {}
  if (!force && cache && Date.now() - cache.at < 900000) return cache;
  try {
    const url = source(k);
    const r = native()
      ? await call("CapacitorHttp", "request", {
          url,
          method: "GET",
          responseType: "text",
          readTimeout: 10000,
          connectTimeout: 6000,
        })
      : await fetch(url);
    if (r.status !== 200) throw Error();
    const result = {
      rows: parse(k, native() ? r.data : await r.text()),
      at: Date.now(),
    };
    try {
      localStorage.setItem(key, JSON.stringify(result));
    } catch {}
    return result;
  } catch {
    return { ...cache, failed: true };
  }
}
export async function notices(i, force) {
  const parts = await Promise.all(groups[i].map((k) => load(k, force)));
  const rows = [
    ...new Map(
      parts
        .flatMap((p) => p.rows || [])
        .filter((r) => filters[i].test(r.title))
        .map((r) => [r.url, r]),
    ).values(),
  ].sort((a, b) => b.date.localeCompare(a.date));
  return {
    rows,
    failed: parts.some((p) => p.failed),
    at: Math.min(...parts.map((p) => p.at || Infinity)),
    url: source(groups[i][0]),
  };
}
