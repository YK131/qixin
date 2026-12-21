import { test } from "node:test";
import assert from "node:assert/strict";
import { parse, source } from "../www/campus.js";
test("学院公告和教务列表", () => {
  assert.equal(source("jwxx2"), "https://jwc.seu.edu.cn/jwxx/list2.htm");
  assert.equal(
    parse(
      "tzgg",
      '<li><a href="/a"><span class="news_year">2026</span><span class="news_day">11.12</span><div class="news_title line1">院系通知</div></a></li>',
    )[0].date,
    "2026-11-12",
  );
  const html =
    '<div class="news-item-title"><a href="/ok" title="选课安排">选课</a></div><div class="news-item-date-ym">2026-12-03</div>';
  assert.equal(parse("jwxx", html)[0].title, "选课安排");
  assert.throws(() => parse("jwxx", html.replace("/ok", "//example.com")));
});
