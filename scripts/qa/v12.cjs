const { chromium } = require("playwright-core"),
  assert = require("node:assert/strict"),
  fs = require("fs");
const j = require("json-bigint")({ storeAsString: true });
const base = "http://127.0.0.1:18013",
  folder = ".secrets/v12/",
  users = JSON.parse(fs.readFileSync(folder + "demo-accounts.json")),
  data = JSON.parse(fs.readFileSync(folder + "demo-products.json"));
const state = () => JSON.parse(fs.readFileSync(folder + "qa.json"));
const run = process.argv[2],
  sid = users.seller.id,
  bid = users.buyer.id,
  store = "/people/" + sid,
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
  const dir = "docs/quality/v12/screens";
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
const step = (key) =>
  require("node:child_process").execFileSync(
    "python",
    ["scripts/qa/chat_demo.py", key],
    { stdio: "inherit" },
  );
const confirm = async (p) => {
  await p.locator(".el-message-box .el-button--primary").click();
  await wait(710);
};
(async () => {
  const browser = await chromium.launch({ channel: "chrome", headless: true });
  const errors = [],
    events = {},
    pages = [];
  let failed = false;
  async function page(role, width = 1440) {
    const p = await browser.newPage({
      viewport: { width, height: 960 },
      locale: "zh-CN",
    });
    if (run === "E" && role === "seller")
      await p.addInitScript(() => {
        window.WebSocket = class extends WebSocket {
          constructor(...args) {
            super(...args);
            window.breakChat = () => this.close();
          }
        };
      });
    pages.push(p);
    p.setDefaultTimeout(7000);
    p.on("response", (r) => {
      if (r.status() >= 400)
        console.log(
          r.status(),
          new URL(r.url()).pathname.replace(/\d{8,}/g, "#"),
        );
    });
    p.on("pageerror", (e) => {
      errors.push(e.message.slice(0, 80));
      console.log(errors.at(-1));
    });
    p.on("websocket", (ws) => {
      ws.on("framereceived", (r) => {
        const k = JSON.parse(r.payload).type;
        events[k] = (events[k] || 0) + 1;
      });
      ws.on("socketerror", () => console.log("socket error"));
    });
    await login(p, role);
    return p;
  }
  const chat = async (p, id) => {
    await go(p, "/chat" + (id ? "?peer=" + id : ""));
    await txt(p, "实时在线").waitFor();
  };
  const send = async (p, s) => {
    await p.locator(".im-compose textarea").fill(s);
    await btn(p, "发送").click();
    await txt(p, s).waitFor();
  };
  const uid = String(Date.now()).slice(-5);
  const row = (p, s) =>
    p
      .locator("article")
      .filter({ has: p.locator(".im-bubble").filter({ hasText: s }) })
      .last();
  const duel = async () => {
    const a = await page("buyer"),
      b = await page("seller", 1280);
    await Promise.all([chat(a, sid), chat(b, bid)]);
    return [a, b];
  };
  try {
    if (run === "A" || run === "check") {
      const a = await page("buyer"),
        b = await page("seller", 1280);
      await chat(b, bid);
      await go(a, "/products/" + (run === "check" ? state().T : state().P));
      await btn(a, "联系卖家").click();
      await txt(a, "实时在线").waitFor();
      const q = "你好，请问绘本的内页有笔记吗？ · " + uid,
        r = "只有扉页写了名字，内页都很干净。 · " + uid;
      await send(a, q);
      await txt(b, q).waitFor();
      await send(b, r);
      await txt(a, r).waitFor();
      await wait(680);
      await shot(a, "01-desktop");
      await shot(b, "02-seller");
      console.log("A received both");
      if (run === "A") {
        await btn(a, "发送商品").click();
        await b.locator(".im-product").last().waitFor();
        await shot(b, "03-card");
        step("discount");
        await b.reload();
        await b.locator(".im-product").last().getByText(/现价/).waitFor();
        await shot(b, "04-price");
        console.log(
          "B snapshot",
          await b.locator(".im-product").last().innerText(),
        );
        await b
          .locator(".im-compose input[type=file]")
          .setInputFiles("demo/assets/illustration-2.png");
        await btn(b, "发送").click();
        await a.locator(".im-photo img").last().waitFor();
        await a.locator(".im-photo").last().click();
        await txt(a, "图片详情").waitFor();
        await shot(a, "05-picture");
        const x = await page("buyer2"),
          pic = (await api(a, "/chat/peers/" + sid + "/messages")).find(
            (m) => m.kind === "IMAGE",
          );
        await api(x, "/chat/images/" + pic.id, "GET", undefined, 404);
        console.log("C private image");
      }
    }
    if (run === "D") {
      const [a, b] = await duel();
      const phrase = "晚上六点后可以自提 " + uid;
      await go(b, "/chat?tab=settings");
      await btn(b, "新增常用语").click();
      await b.getByPlaceholder("输入常用语").last().fill(phrase);
      await btn(b, "保存私聊设置").click();
      await wait(680);
      await b.reload();
      assert.equal(
        await b.getByPlaceholder("输入常用语").last().inputValue(),
        phrase,
      );
      const d = await page("seller", 390);
      await chat(d, bid);
      await btn(d, "快捷回复").click();
      await btn(d, phrase).waitFor();
      await shot(d, "06-quick");
      await btn(d, phrase).click();
      const text = phrase + "，请提前联系。";
      assert.equal(
        await d.locator(".im-compose textarea").inputValue(),
        phrase,
      );
      await send(d, text);
      await txt(a, text).waitFor();
      for (const w of [1440, 1280, 1024, 768, 390, 320]) {
        await d.setViewportSize({ width: w, height: w < 500 ? 844 : 960 });
        await wait(270);
        await check(d, w);
        if (w === 390) await shot(d, "07-mobile");
        if (w === 320) {
          await btn(d, "☺ 表情").click();
          await check(d, w);
          await shot(d, "08-emoji");
        }
      }
      console.log("D custom phrase sync, six widths");
    }
    if (run === "I") {
      const a = await page("buyer"),
        b = await page("seller"),
        d = await page("seller", 1024);
      await chat(a, sid);
      await chat(b);
      await chat(d);
      const q = "明天方便吗？ " + uid;
      await send(a, q);
      await wait(1300);
      for (const p of [b, d]) await p.locator(".im-entry b").first().waitFor();
      assert(!(await row(a, q).getByText("已读").count()));
      await b.locator(".im-entry").first().click();
      await txt(b, q).waitFor();
      await row(a, q).getByText("已读").waitFor();
      await d.locator(".im-entry b").first().waitFor({ state: "hidden" });
      await shot(a, "09-read");
      await d.locator(".im-entry").first().click();
      await txt(d, q).waitFor();
      const r = "同时送达 " + uid;
      await send(a, r);
      await Promise.all([txt(b, r).waitFor(), txt(d, r).waitFor()]);
      console.log("H I read, two devices");
    }
    if (run === "E") {
      const before = await page("seller");
      await chat(before, bid);
      await wait(950);
      assert.equal(
        (await api(before, "/chat/peers/" + bid)).seen,
        (await api(before, "/chat/peers/" + bid)).latest,
      );
      await before.close();
      const a = await page("buyer");
      await chat(a, sid);
      const offline = Array.from(
        { length: 5 },
        (_, i) => "离线留言 " + uid + " · " + (i + 1),
      );
      for (const q of offline) await send(a, q);
      const b = await page("seller");
      await chat(b);
      assert.equal(await b.locator(".im-entry b").first().innerText(), "5");
      await shot(b, "10-offline");
      await b.locator(".im-entry").first().click();
      await txt(b, offline.at(-1)).waitFor();
      assert.deepEqual(
        (await b.locator(".im-bubble").allTextContents()).slice(-5),
        offline,
      );
      await send(b, "收到这五条留言 " + uid);
      console.log("E five recovered");
      const ready = events.CONNECTION_READY;
      await b.context().setOffline(true);
      await b.evaluate(() => window.breakChat());
      await txt(b, "连接中断，正在重试").waitFor();
      const batch = [1, 2, 3].map((i) => "恢复测试 " + uid + " · " + i);
      for (const q of batch) await send(a, q);
      const t = Date.now();
      await b.context().setOffline(false);
      await txt(b, batch.at(-1)).waitFor({ timeout: 72000 });
      assert.deepEqual(
        (await b.locator(".im-bubble").allTextContents()).filter((x) =>
          batch.includes(x),
        ),
        batch,
      );
      const duration = Date.now() - t;
      await txt(b, "实时在线").waitFor({ timeout: 40000 });
      assert(events.CONNECTION_READY > ready);
      console.log("F reconnected and rendered ms", duration);
    }
    if (run === "G") {
      const [a, b] = await duel(),
        q = "服务重启后核对 " + uid;
      await send(b, q);
      await txt(a, q).waitFor();
      const old = events.CONNECTION_READY,
        t = Date.now();
      await new Promise((ok, no) =>
        require("node:child_process").execFile(
          "docker",
          ["restart", "neighbortrade-v12-backend-1"],
          (e) => (e ? no(e) : ok()),
        ),
      );
      for (let n = 0; n < 150 && events.CONNECTION_READY < old + 2; n++)
        await wait(1000);
      assert(events.CONNECTION_READY >= old + 2);
      console.log("G both reconnected ms", Date.now() - t);
      const next = "重连成功 " + uid;
      await send(a, next);
      await txt(b, next).waitFor();
      for (const p of [a, b]) {
        assert.equal(await p.getByText(q, { exact: true }).count(), 1);
        assert.equal(await p.getByText(next, { exact: true }).count(), 1);
      }
      await wait(1300);
      assert.equal((await api(a, "/chat/unread")).chat, 0);
      assert.equal((await api(b, "/chat/unread")).chat, 0);
    }
    if (run === "J") {
      const [a, b] = await duel();
      const q = "演示撤回 " + uid,
        r = "好的，等你重新确认。 " + uid;
      await send(b, q);
      await txt(a, q).waitFor();
      await row(a, q).getByText("引用", { exact: true }).click();
      await send(a, r);
      await row(b, r).locator(".im-quoted").waitFor();
      await shot(b, "11-quote");
      await row(b, q).getByText("撤回", { exact: true }).click();
      await confirm(b);
      for (const p of [a, b]) {
        await row(p, r)
          .locator(".im-quoted")
          .filter({ hasText: "原消息已撤回" })
          .waitFor();
        assert.equal(await txt(p, q).count(), 0);
        assert.equal(
          (await api(p, "/chat/search?q=" + encodeURIComponent(q))).length,
          0,
        );
      }
      await shot(a, "12-recall");
      console.log("J recalled");
      await a.locator(".im-room header").getByText("查记录").click();
      await a.getByPlaceholder("消息内容或商品标题").fill("重新确认");
      await btn(a, "搜索").click();
      await a.locator(".im-result").first().waitFor();
      await shot(a, "13-search");
      await a.locator(".im-result").first().click();
      await a.locator("article.spot").waitFor();
      await a.locator(".im-jump button").click();
      await a.locator(".im-bubble").first().waitFor();
      console.log("K returned");
    }
    if (run === "L") {
      const [a, b] = await duel();
      await btn(a, "会话设置").click();
      const panel = a.locator(".im-switches");
      for (const sw of await panel.locator(".el-switch").all()) {
        await sw.click();
        await wait(450);
      }
      await shot(a, "14-settings");
      await btn(a, "隐藏会话").click();
      await a.waitForURL(base + "/chat");
      await a.locator(".im-entry").first().waitFor({ state: "hidden" });
      await send(b, "有货，可以安排自提 " + uid);
      await a.locator(".im-entry").first().click();
      await btn(a, "会话设置").click();
      for (const sw of await panel.locator(".el-switch").all()) {
        assert((await sw.getAttribute("class")).includes("is-checked"));
        await sw.click();
        await wait(480);
      }
      console.log("L restored");
      await btn(a, "拉黑对方").click();
      await confirm(a);
      for (const [p, id] of [
        [a, sid],
        [b, bid],
      ])
        await api(
          p,
          "/chat/peers/" + id + "/messages",
          "POST",
          { request: crypto.randomUUID(), body: "演示拦截" },
          403,
        );
      await go(a, "/chat?tab=settings");
      await shot(a, "15-blocks");
      await go(b, "/trades");
      await b.locator("main").waitFor();
      await btn(a, "解除拉黑").click();
      await wait(450);
      await chat(a, sid);
      await chat(b, bid);
      await send(a, "已解除拉黑 " + uid);
      await txt(b, "已解除拉黑 " + uid).waitFor();
      console.log("M restored");
    }
    if (run === "N") {
      const [a, b] = await duel(),
        x = await page("admin");
      const q = "举报流程演示样例 " + uid;
      await send(b, q);
      await row(a, q).getByText("选择", { exact: true }).click();
      await btn(a, "举报消息").click();
      await a
        .getByPlaceholder("请说明举报原因")
        .fill("这是课程用的模拟广告举报，请核对选定的记录。");
      await shot(a, "16-report");
      await btn(a, "提交举报").click();
      await confirm(a);
      await go(x, "/chat-reports");
      await btn(x, "领取处理").click();
      await btn(x, "核验聊天材料").click();
      await txt(x, q).waitFor();
      await shot(x, "17-review");
      await x.keyboard.press("Escape");
      await btn(x, "已处理").click();
      const note = "已核验为课程演示材料，无需进一步处理。" + uid;
      await x.locator(".el-message-box textarea").fill(note);
      await confirm(x);
      await go(a, "/chat?tab=reports");
      await txt(a, note).waitFor();
      for (let n = 0; n < 20; n++) {
        if (
          (await api(a, "/my/notifications?status=SENT&size=50")).content.some(
            (m) => m.notificationType === "CHAT_REPORT_RESULT",
          )
        )
          break;
        if (n === 19) throw Error("missing notification");
        await wait(1100);
      }
      console.log("N report reviewed");
    }

    if (run === "O") {
      const [a, b] = await duel(),
        x = await page("admin2");
      const id = state().QId;
      assert(id);
      await go(a, "/chat?peer=" + sid + "&trade=" + id);
      const q = "交接时检查过绘本，封底有一处折角。 " + uid;
      await send(a, q);
      await txt(b, q).waitFor();
      let cid = process.argv[3];
      if (!cid)
        cid = await api(b, "/cases", "POST", {
          reservationId: id,
          title: "演示案件 · 交接时物品状态",
          reason: "仅供课程测试，核对交接时的封底情况",
        });
      console.log("O case", cid);
      await api(x, "/admin/cases/" + cid + "/assignment", "POST", {
        assignmentVersion: (await api(x, "/cases/" + cid)).assignmentVersion,
        reason: "独立演示管理员核验平台材料",
      });
      for (let n = 0; n < 24; n++) {
        if ((await api(b, "/cases/" + cid)).windows.length >= 2) break;
        await wait(1000);
      }
      await go(b, "/governance/cases/" + cid);
      await btn(b, "选择站内聊天记录").click();
      await b
        .locator(".el-dialog .im-proof")
        .filter({ hasText: q })
        .first()
        .locator(".el-checkbox")
        .click();
      await b
        .getByPlaceholder("说明聊天记录与本案的关系")
        .fill("本条站内消息直接说明交接时的物品状况。");
      await shot(b, "20-evidence");
      await btn(b, "提交选定证据").click();
      await confirm(b);
      await btn(b, "核验聊天材料").first().waitFor();
      await row(a, q).getByText("撤回", { exact: true }).click();
      await confirm(a);
      assert.equal(await txt(a, q).count(), 0);
      await go(x, "/governance/cases/" + cid);
      await btn(x, "核验聊天材料").first().click();
      await txt(x, q).waitFor();
      await shot(x, "21-preserved");
      console.log("O P protected");
    }
    if (run === "Q") {
      const [a, b] = await duel();
      let id = state().QId || process.argv[3];
      if (!id) {
        await a.locator(".im-product a").first().click();
        await btn(a, "发起预约").click();
        await a.waitForURL(/trades\/\d+/);
        id = new URL(a.url()).pathname.split("/").at(-1);
        console.log("Q reservation", id);
      }
      if ((await api(a, "/reservations/" + id)).summary.status === "PENDING") {
        await go(b, "/trades/" + id);
        await btn(b, "接受预约").click();
        await confirm(b);
      }
      await chat(a, sid);
      await chat(b, bid);
      require("node:child_process").execFileSync(
        "python",
        ["scripts/qa/chat_demo.py", "complete", id],
        { stdio: "inherit" },
      );
      await wait(1100);
      const history = await api(a, "/chat/peers/" + sid + "/messages");
      const progress = history
        .filter((m) => m.tradeId === id && m.kind === "SYSTEM")
        .map((m) => m.body);
      console.log(progress);
      assert(progress.length >= 3);
      await shot(a, "18-trade");
      await go(a, "/trades/" + id);
      await txt(a, "完成与评价").click();
      await txt(a, "交易评价").waitFor();
      await shot(a, "19-completion");
    }
    if (run === "R") {
      const a = await page("buyer2"),
        b = await page("seller");
      const saved = await api(b, "/chat/settings");
      const follow = "/my/community/following/" + users.buyer2.id;
      await api(b, follow, "DELETE");
      try {
        await api(b, "/chat/settings", "PUT", {
          ...saved,
          audience: "FOLLOWING",
        });
        await chat(a, sid);
        assert.equal(await a.locator(".im-compose").count(), 0);
        await api(
          a,
          "/chat/peers/" + sid + "/messages",
          "POST",
          { request: crypto.randomUUID(), body: "不符合权限" },
          403,
        );
        await api(b, follow, "PUT");
        await chat(a, sid);
        await chat(b, users.buyer2.id);
        await send(a, "获得关注后可咨询 " + uid);
        await txt(b, "获得关注后可咨询 " + uid).waitFor();
        console.log("R allowed");
      } finally {
        await api(b, "/chat/settings", "PUT", {
          ...saved,
          version: (await api(b, "/chat/settings")).version,
        });
      }
    }
    if (run === "S") {
      const a = await page("buyer");
      await chat(a, sid);
      const q = "私有草稿 " + uid;
      await a.locator(".im-compose textarea").fill(q);
      let closed = false;
      a.on("websocket", (ws) => ws.on("close", () => (closed = true)));
      await a.reload();
      await txt(a, "实时在线").waitFor();
      await a.locator(".im-compose textarea").fill(q);
      await btn(a, "退出").click();
      await wait(1200);
      assert(closed);
      await login(a, "buyer2");
      await chat(a, sid);
      assert.equal(await a.locator(".im-compose textarea").inputValue(), "");
      await chat(a, bid);
      assert.equal(await a.locator(".im-bubble").count(), 0);
      assert.equal(await a.locator(".im-photo").count(), 0);
      const expected = (await api(a, "/chat/inbox")).reduce(
        (sum, r) => sum + r.unread,
        0,
      );
      assert.equal((await api(a, "/chat/unread")).chat, expected);
      assert.equal(
        Number(await a.locator(".im-nav a").first().locator("b").textContent()),
        expected,
      );
      console.log("S account isolation");
    }

    if (run === "T") {
      const p = await page("buyer"),
        s = await page("seller"),
        g = await browser.newPage();
      await go(g, "/");
      step("peer");
      step("G");
      const path = "/products/" + state().T;
      const id = state().T;
      await api(p, "/my/community/following/" + sid, "PUT");
      await go(p, "/social?tab=following");
      await p
        .locator('a[href="/people/' + sid + '"]')
        .first()
        .waitFor();
      await go(p, path);
      await p.waitForSelector(".recommend a");
      assert(!(await p.locator('.recommend a[href="' + path + '"]').count()));
      await btn(p, "分享商品").click();
      await p.waitForSelector('img[alt="商品分享卡片"]');
      await go(p, "/footprints");
      await p.locator('a[href="' + path + '"].item').waitFor();
      await go(p, path);
      const heart = p.locator(".engage .heart").first();
      if ((await heart.getAttribute("aria-pressed")) !== "true")
        await heart.click();
      await wait(660);
      await go(p, "/favorites");
      const item = p
        .locator(".entry")
        .filter({ has: p.locator('a[href="' + path + '"]') });
      await item.waitFor();
      await api(p, "/my/favorites/" + id + "/alert", "PUT", { enabled: true });
      step("discountT");
      await wait(3800);
      await go(p, "/messages");
      const drop = p
        .locator(".notice-row")
        .filter({ hasText: "88.00" })
        .first();
      assert((await drop.innerText()).includes("60.00"));
      await drop.locator("button").click();
      await p.waitForURL(base + path);
      await go(s, "/analytics?productId=" + id);
      await s.locator(".numbers strong").first().waitFor();
      assert(
        (await s.locator(".numbers strong").allTextContents())
          .map(Number)
          .some((x) => x > 0),
      );

      console.log("T followed + favorite + price + notice");
      const status = async (user, key) =>
        (
          await api(
            user,
            "/my/review-center?reservationId=" + state()[key + "Id"],
          )
        ).content[0];
      const report = () => api(g, store + "/credit");
      const reviews = () => api(g, store + "/reviews");
      const grade = async (v, key, n, content) => {
        const role = await status(v, key);
        if (role.sent) return;
        await go(v, "/trades/" + role.reservationId);
        await txt(v, "完成与评价").click();
        const form = v.locator(".nt-compose");
        await form
          .locator(".el-rate")
          .first()
          .locator(".el-rate__item")
          .nth(n - 1)
          .click();
        await form
          .locator(".el-rate")
          .nth(1)
          .locator(".el-rate__item")
          .nth(3)
          .click();
        await form.getByText("沟通友好", { exact: true }).click();
        await form.locator("textarea").fill(content);
        const consent = form
          .locator(".el-checkbox")
          .filter({ hasText: "解锁后公开" });
        if (!(await consent.getAttribute("class")).includes("is-checked"))
          await consent.click();
        await form.scrollIntoViewIfNeeded();
        if (key === "G" && n === 5) await shot(v, "11-compose");
        await btn(form, "提交评价").click();
        await confirm(v);
        assert((await status(v, key)).sent, "submission missing");
      };

      const key = "G";
      const initial = await status(s, key);
      if (!initial.unlockedAt) {
        await grade(p, key, 5, "课程演示 · 绘本保存得很好");
        const hidden = await status(s, key);
        assert(!hidden.received && hidden.canWrite);
        await grade(s, key, 4, "课程演示 · 按时交接");
      }
      assert((await status(s, key)).unlockedAt);
      console.log("T blind reviews unlocked");
    }
    if (run === "avatar") {
      const dlgInput = async (p, text) => {
        await p.locator(".el-message-box :is(input,textarea)").fill(text);
        await confirm(p);
      };
      const s = await page("seller"),
        p = await page("buyer"),
        g = await browser.newPage();
      await go(g, "/");
      const a = await page("auditor");
      for (const accept of [false, true]) {
        await go(s, "/account");
        await txt(s, "头像").click();
        if (!(await s.locator("img.nt-preview").count())) {
          await s
            .locator("input[type=file]")
            .setInputFiles(
              "demo/assets/illustration-" + (accept ? "1" : "3") + ".png",
            );
          await s.locator("canvas.nt-crop").waitFor();
          await wait(480);
          await s
            .locator(".el-slider__button-wrapper")
            .first()
            .press("ArrowRight");
          await shot(s, "03-crop");
          await btn(s, "提交审核").click();
          await s.locator("img.nt-preview").waitFor();
        }
        await go(a, "/moderation");
        await a.locator("img.nt-preview").first().waitFor();
        await shot(a, "04-queue");
        await btn(a, accept ? "通过" : "拒绝").click();
        if (!accept) await dlgInput(a, "演示审核，请更换清晰图案");
        else await confirm(a);
        await go(s, "/account");
        await txt(s, "头像").click();
        if (!accept) {
          await s
            .getByText(/请更换清晰图案/)
            .first()
            .waitFor();
          await shot(s, "05-rejection");
        } else {
          await go(g, store);
          await g.locator(".nt-hero .nt-face img").waitFor();
          assert(
            await g
              .locator(".nt-hero .nt-face img")
              .evaluate((i) => i.naturalWidth === 320),
          );
        }
      }
      console.log("B OK");
    }

    if (run === "scroll") {
      const [a, b] = await duel();
      const s = b.locator(".im-stream");
      await wait(1050);
      const measure = () =>
        s.evaluate((el) => el.scrollHeight - el.scrollTop - el.clientHeight);
      assert((await measure()) < 45);
      await s.evaluate((el) => (el.scrollTop -= 540));
      await wait(200);
      const q = "浏览历史时的新消息 " + uid;
      await send(a, q);
      await b.locator(".im-jump button").waitFor();
      assert((await measure()) > 360);
      await shot(b, "22-scroll");
      await b.locator(".im-jump button").click();
      await txt(b, q).waitFor();
      await wait(500);
      assert((await measure()) < 45);
      const z = "确认丢失后原请求重试 " + uid;
      await b.route("**/api/chat/peers/*/messages", async (route) => {
        if (route.request().method() !== "POST") return route.continue();
        const response = await route.fetch();
        assert(response.ok());
        await route.abort();
        await b.unroute("**/api/chat/peers/*/messages");
      });
      await b.locator(".im-compose textarea").fill(z);
      await btn(b, "发送").click();
      await btn(b, "重试").click();
      await txt(a, z).waitFor();
      await wait(700);
      assert.equal(
        (await api(a, "/chat/peers/" + sid + "/messages")).filter(
          (r) => r.body === z,
        ).length,
        1,
      );
      assert.equal(await a.getByText(z, { exact: true }).count(), 1);
      console.log("stable reading and lost ACK retry");
    }
    assert.deepEqual(errors, []);
    console.log("OK", run);
  } catch (e) {
    console.log(String(e).slice(0, 520));
    for (const p of pages)
      if (!p.isClosed()) {
        console.log(
          new URL(p.url()).pathname,
          (
            await p
              .locator("main")
              .innerText({ timeout: 1400 })
              .catch(() => "")
          ).slice(-220),
        );
        await p
          .screenshot({ path: "work/v12/error" + pages.indexOf(p) + ".png" })
          .catch(() => {});
      }
    failed = true;
  } finally {
    console.log(JSON.stringify({ events, errors: errors.length }));
    await browser.close();
    if (failed) process.exitCode = 1;
  }
})();
