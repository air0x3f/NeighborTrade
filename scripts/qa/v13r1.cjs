const { chromium } = require("playwright-core"),
  assert = require("node:assert/strict"),
  fs = require("fs");
const j = require("json-bigint")({ storeAsString: true });
// Only the local R1 stack, with the isolated history fixtures loaded.
const port = Number(fs.readFileSync(".secrets/v13r1/port", "utf8"));
assert(Number.isInteger(port) && port >= 1024 && port <= 65535);
const base = "http://127.0.0.1:" + port,
  folder = ".secrets/v13r1/",
  users = JSON.parse(fs.readFileSync(folder + "demo-accounts.json")),
  data = JSON.parse(fs.readFileSync(folder + "demo-products.json"));
const run = "history",
  wait = (ms) => new Promise((r) => setTimeout(r, ms));
const txt = (p, s) => p.getByText(s, { exact: true }).first(),
  btn = (p, s) => p.getByRole("button", { name: s, exact: true }).first();
async function go(p, path) {
  await p.goto(base + path);
  await p.waitForSelector("main");
  await wait(720);
}
async function login(p, key) {
  await go(p, "/login");
  await p.locator("input[autocomplete=username]").fill(users[key].username);
  await p.locator("input[type=password]").fill(users[key].password);
  await p.locator(".auth-panel button[type=submit]").click();
  await p.waitForURL(base + "/");
  await wait(610);
}
const api = async (p, path, method = "GET", body, expected = 200) => {
  const token = await p.evaluate(() => sessionStorage.getItem("nt_access"));
  const res = await p.request.fetch(base + "/api" + path, {
    method,
    headers: token ? { Authorization: "Bearer " + token } : {},
    data: body,
  });
  const json = j.parse(await res.text());
  assert.equal(
    res.status(),
    expected,
    method + " " + path + " " + res.status() + " " + json.code,
  );
  return json.data;
};
const check = async (p, w) =>
  assert(
    (await p.evaluate(() => document.documentElement.scrollWidth)) <= w,
    "overflow " + w + " " + new URL(p.url()).pathname,
  );
const shot = async (p, target) => {
  const dir = "work/v13r1/screens";
  fs.mkdirSync(dir, { recursive: true });
  await wait(360);
  await p.screenshot({
    path: dir + "/" + target + ".png",
    maskColor: "#dbe9e2",
    mask: [
      p.locator(
        ".user-chip,.profile-panel .muted,.el-overlay .el-input__inner[readonly]",
      ),
    ],
    animations: "disabled",
  });
};
(async () => {
  const browser = await chromium.launch({ channel: "chrome", headless: true });
  const pages = [],
    failures = [],
    pushes = [];
  async function page(key, width = 1440) {
    const p = await browser.newPage({
      viewport: { width, height: 980 },
      locale: "zh-CN",
    });
    p.setDefaultTimeout(16000);
    pages.push(p);
    p.on("pageerror", (e) => failures.push(e.message.slice(0, 90)));
    p.on("response", (r) => {
      if (r.status() >= 400)
        failures.push(r.status() + " " + new URL(r.url()).pathname);
    });
    p.on("console", (m) => {
      if (m.type() === "error") failures.push(m.text().slice(0, 80));
    });
    p.on("websocket", (ws) => ws.on("framereceived", (e) => pushes.push(key)));
    if (key) await login(p, key);
    return p;
  }
  try {
    const a = await page("buyer"),
      s = await page("seller");

    const second = await page("seller2"),
      guest = await page(null);
    await go(guest, "/");
    const count = Number(process.argv[2] || 237);
    assert([237, 238].includes(count));
    const cases = [
      [s, "/negotiations/prices/81101/page", count, "revision"],
      [a, "/demands/81201/replies", count, "id"],
      [s, "/demands/81201/replies", 119, "id"],
      [second, "/demands/81201/replies", count - 119, "id"],
    ];
    for (const [p, path, total, key] of cases) {
      const got = [];
      let cursor = "";
      do {
        const data = await api(
          p,
          path + "?size=29" + (cursor ? "&before=" + cursor : ""),
        );
        assert.equal(Number(data.total), total);
        for (const row of data.content) got.push(Number(row[key]));
        cursor = data.nextCursor;
      } while (cursor);
      const expected = Array.from({ length: count }, (_, i) => count - i)
        .filter((i) => total === count || i % 2 === (p === s ? 1 : 0))
        .map((n) => (key === "revision" ? n : 82000 + n));
      assert.deepEqual(got, expected);
      console.log("scoped", path, total, got.at(-1));
    }
    assert.equal((await api(guest, "/demands/81201")).replies, undefined);
    assert.equal((await api(a, "/negotiations/prices/81101")).length, 0);
    for (const [p, url, label] of [
      [s, "/negotiations?tab=received&product=81101", "价格"],
      [a, "/demands/81201", "响应"],
    ]) {
      await go(p, url);
      if (p === s) await p.locator("details.deal-box summary").first().click();
      const more = btn(p, "加载更早" + label);
      await more.waitFor();
      for (let n = 0; n < 6 && (await more.isVisible()); n++) {
        await more.click();
        await wait(440);
      }
      const rows =
        p === s
          ? p.locator("details.deal-box p")
          : p.locator("article.deal-card");
      console.log(label, await rows.count(), "loaded");
      assert.equal(await rows.count(), count);
      for (const width of [1440, 1024, 768, 390, 320]) {
        await p.setViewportSize({ width, height: 900 });
        await wait(250);
        await rows.last().scrollIntoViewIfNeeded();
        await check(p, width);
        if (width === 1440 || width === 390)
          await shot(p, (p === s ? "prices" : "replies") + width);
      }
    }
    await a.setViewportSize({ width: 1440, height: 900 });
    await btn(a, "退出").click();
    await wait(800);
    await login(a, "seller2");
    await go(a, "/demands/81201");
    assert.equal(await a.getByText(/演示响应1$/).count(), 0);
    const mine = await api(a, "/demands/81201/replies?size=1");
    assert.equal(Number(mine.total), count - 119);
    await a.goBack();
    await wait(500);
    assert.equal(await a.getByText(/演示响应1$/).count(), 0);
    console.log("websocket frames", pushes.length, "errors", failures);
    assert.equal(failures.length, 0);
    console.log("PASS", run);
  } catch (e) {
    console.error(e.name, "history check failed", failures.length);
    process.exitCode = 1;
  } finally {
    await browser.close();
  }
})();
