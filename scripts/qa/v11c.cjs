const { chromium } = require("playwright-core"),
  assert = require("node:assert/strict"),
  fs = require("fs");
const j = require("json-bigint")({ storeAsString: true });
const base = "http://127.0.0.1:18012",
  folder = ".secrets/v11c/",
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
  const dir = "docs/quality/v11c/screens";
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
    ["scripts/qa/community_demo.py", key],
    { stdio: "inherit" },
  );
const confirm = async (p) => {
  await p.locator(".el-message-box .el-button--primary").click();
  await wait(710);
};
const notice = async (p, type, id) =>
  (await api(p, "/my/notifications?status=SENT&size=50")).content.find(
    (n) => n.notificationType === type && (!id || n.businessId === id),
  );
const dlgInput = async (p, text) => {
  await p.locator(".el-message-box :is(input,textarea)").fill(text);
  await confirm(p);
};
(async () => {
  const browser = await chromium.launch({ channel: "chrome", headless: true }),
    errors = [],
    statuses = {};
  const page = async (role, w = 1440) => {
    const p = await browser.newPage({
      viewport: { width: w, height: 970 },
      locale: "zh-CN",
    });
    p.setDefaultTimeout(5500);
    p.on("response", (r) => {
      if (r.url().includes("/api/")) {
        statuses[r.status()] = (statuses[r.status()] || 0) + 1;
        if (r.status() >= 400)
          console.log(r.status(), new URL(r.url()).pathname);
      }
    });
    p.on("pageerror", (e) => errors.push(e.message.slice(0, 100)));
    p.on("console", (m) => {
      if (m.type() === "error" && !m.text().includes("Failed to load resource"))
        errors.push(m.text().slice(0, 100));
    });
    if (role) await login(p, role);
    return p;
  };
  try {
    const p = await page("buyer"),
      s = await page("seller"),
      g = await page();
    await go(g, "/");
    if (run === "AB") {
      await go(s, "/account");
      await txt(s, "编辑资料").click();
      const form = s.locator(".nt-stack form").first();
      await form.locator("input").first().fill("演示卖家 · 小林");
      await form.locator("textarea").fill("喜欢阅读和整理，周末交换闲置书籍。");
      await form.locator("input").nth(1).fill("旧书与文具");
      await txt(s, "隐私设置").click();
      for (const i of [0, 2, 4, 5]) {
        const toggle = s.locator(".nt-switch .el-switch").nth(i);
        if (!(await toggle.getAttribute("class")).includes("is-checked"))
          await toggle.click();
      }
      await btn(s, "保存资料与隐私设置").click();
      await wait(650);
      await go(s, "/account");
      assert((await s.locator(".profile-panel").innerText()).includes("小林"));
      await shot(s, "01-account");
      await txt(s, "隐私设置").click();
      await shot(s, "02-privacy");
      await txt(s, "预览公开主页").click();
      await s
        .getByText(/喜欢阅读和整理/)
        .first()
        .waitFor();
      assert.equal(
        (await api(g, "/people/" + sid)).user.displayName,
        "演示卖家 · 小林",
      );
      console.log("A OK");
    }
    if (["AB", "B"].includes(run)) {
      const a = await page("auditor");
      for (const accept of [false, true]) {
        await go(s, "/account");
        await txt(s, "头像").click();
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

    if (run === "CLO") {
      await go(g, "/products/" + data[1].id);
      await g.locator(".seller-card .nt-person").click();
      await g.waitForURL(base + store);
      await g
        .locator(".nt-grid input[placeholder=搜索这位卖家的闲置]")
        .first()
        .fill("演示");
      await btn(g, "筛选").click();
      await wait(700);
      await g.locator(".catalog-item .product-card").first().click();
      await txt(g, "返回卖家主页").click();
      await g.locator(".catalog-item .product-card").first().waitFor();
      assert(g.url().includes("keyword="));
      console.log("C OK");
      await go(g, store);
      await btn(g, "分享主页").click();
      const href = await g
        .locator('a[download="主页二维码.png"]')
        .getAttribute("href");
      const png = require("pngjs").PNG.sync.read(
        Buffer.from(href.split(",")[1], "base64"),
      );
      const url = require("jsqr")(png.data, png.width, png.height).data;
      assert.equal(url, base + store);
      await shot(g, "06-share");
      await go(s, "/account");
      await txt(s, "隐私设置").click();
      const sw = s.locator(".nt-switch .el-switch").first();
      for (const visible of [false, true]) {
        if ((await sw.getAttribute("class")).includes("is-checked") !== visible)
          await sw.click();
        await btn(s, "保存资料与隐私设置").click();
        await wait(650);
        for (const v of [g, p]) {
          await go(v, new URL(url).pathname);
          assert.equal(
            (await v.locator(".nt-hero").innerText()).includes("喜欢阅读"),
            visible,
          );
          const user = await api(v, store);
          assert.equal(!!user.bio, visible);
          assert(!user.area && !user.email && !user.username);
        }
      }
      console.log("L O OK");
      for (const width of [1440, 1024, 768, 390, 320]) {
        await g.setViewportSize({ width, height: 900 });
        await go(g, store);
        await check(g, width);
        await g.locator(".catalog-item .heart").first().waitFor();
        assert(
          await g.locator(".catalog-item .heart").evaluateAll((items) =>
            items.every((b) => {
              const a = b.closest(".catalog-item").getBoundingClientRect(),
                r = b.getBoundingClientRect();
              return a.top <= r.top && a.right >= r.right;
            }),
          ),
        );
        if ([1440, 390].includes(width)) await shot(g, "07-profile-" + width);
        await txt(g, "收到的评价").click();
        await wait(760);
        await check(g, width);
        await p.setViewportSize({ width, height: 900 });
        for (const path of [
          "/account",
          "/reviews?tab=ALL",
          "/social?tab=following",
          "/social",
          "/",
        ]) {
          await go(p, path);
          await check(p, width);
        }
        console.log(width, "layout OK");
      }
      await g.route("**/api/people/" + sid, (r) => r.abort(), { times: 1 });
      await go(g, store);
      await btn(g, "重新加载").click();
      await g.locator(".nt-hero").waitFor();
      console.log("network retry OK");
    }
    if (run === "DEF") {
      const follow = "/my/community/following/";
      await api(p, follow + sid, "DELETE");
      await api(s, follow + bid, "DELETE");
      await go(p, store);
      const count = (await api(s, "/my/community")).fanCount;
      await p.route("**/api" + follow + sid, (r) => r.abort(), { times: 1 });
      await btn(p, "关注").click();
      await wait(600);
      await btn(p, "关注").click();
      await btn(p, "已关注").waitFor();
      assert.equal((await api(s, "/my/community")).fanCount, count + 1);
      await wait(1900);
      assert(await notice(s, "NEW_FOLLOWER", bid));
      await go(s, "/social?tab=fans");
      await btn(s, "回关").click();
      await btn(s, "互相关注").waitFor();
      await shot(s, "08-fans");
      await go(p, "/social?tab=following");
      await btn(p, "互相关注").waitFor();
      await p.locator(".nt-member .el-switch").first().click();
      await wait(620);
      await shot(p, "09-following");
      console.log("D mutual OK");
      step("E");
      await wait(3200);
      await go(p, "/social");
      await p
        .getByText(/上新日记本/)
        .first()
        .waitFor();
      assert(await notice(p, "FOLLOWED_PRODUCT", state().E));
      await shot(p, "10-feed");
      await go(p, "/messages");
      await p
        .locator(".notice-row")
        .filter({ hasText: "关注的卖家上新了" })
        .first()
        .locator("button")
        .click();
      await p.waitForURL(base + "/products/" + state().E);
      const heart = p.locator(".engage .heart").first();
      if ((await heart.getAttribute("aria-pressed")) !== "true")
        await heart.click();
      await wait(700);
      assert.equal(await heart.getAttribute("aria-pressed"), "true");
      console.log("E OK");
    }
    if (["DEF", "F"].includes(run)) {
      await go(p, "/social?tab=following");
      const sw = p.locator(".nt-member .el-switch").first();
      if ((await sw.getAttribute("class")).includes("is-checked"))
        await sw.click();
      await wait(650);
      step("F");
      await wait(3000);
      await go(p, "/social");
      await p
        .getByText(/静默上新画册/)
        .first()
        .waitFor();
      assert(!(await notice(p, "FOLLOWED_PRODUCT", state().F)));
      await go(p, store);
      await btn(p, "互相关注").click();
      await btn(p, "回关").waitFor();
      assert.equal((await api(s, "/people/" + bid)).user.relation.fan, false);
      step("OFF");
      await wait(2900);
      await go(p, "/social");
      assert(!(await p.locator(".catalog-item").count()));
      assert(!(await notice(p, "FOLLOWED_PRODUCT", state().OFF)));
      await api(p, "/my/community/following/" + sid, "PUT");
      console.log("D unfollow F OK");
    }

    if (run === "GM" || run === "K" || run === "N") {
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
      if (run === "GM") {
        const before = await report();
        assert.equal(before.trades.completed, 4);
        assert.equal(before.trades.exchanges, 1);
        assert.equal(before.trades.sold, 3);
        assert(
          before.badges.includes("初次成交") &&
            !before.badges.includes("好评卖家"),
        );
        console.log("M completed 4, seller 3, exchange 1");
        for (const key of ["G", "I", "J", "H"]) {
          const first = await status(p, key);
          const old = await report();
          if (!first.unlockedAt) {
            await grade(p, key, 5, "演示评价 · " + key + " · 描述和实物一致");
            const hidden = await status(s, key);
            assert(!hidden.received && hidden.canWrite);
            assert.deepEqual(await report(), old);
            assert.equal(
              (
                await api(
                  s,
                  "/reservations/" + first.reservationId + "/reviews",
                )
              ).length,
              0,
            );
            if (key === "G" || key === "H") {
              await go(p, "/reviews?tab=WAITING");
              await p.locator(".nt-review").first().waitFor();
              await shot(p, "12-waiting");
            }
            if (key === "H") {
              console.log("H real browser single rating hidden");
              continue;
            }
            await grade(s, key, 4, "演示评价 · " + key + " · 交接顺利");
            assert.equal(
              (await report()).summary.totalCount,
              old.summary.totalCount + 1,
            );
          }
          const row = await status(s, key);
          assert(row.unlockedAt && row.received.detail.rating === 5);
          assert.equal(
            (await api(s, "/reservations/" + first.reservationId + "/reviews"))
              .length,
            2,
          );
          console.log(key, "unlocked once", row.tradeType);
        }
        const rep = await report();
        assert.equal(rep.summary.totalCount, 3);
        assert.equal(rep.ratings.published, 3);
        assert.equal((await reviews()).totalElements, 3);
        assert(!rep.badges.includes("好评卖家"));
      }
      if (run !== "N") {
        const trade = await status(p, "G"),
          id = trade.sent.id;
        for (const [user, reply, body] of [
          [s, true, "感谢如实反馈"],
          [p, false, "使用一周，纸张完好"],
        ]) {
          const action = reply ? "reply" : "addendum";
          const detail = (await status(p, "G")).sent.detail;
          if (!detail[action]) {
            await go(user, "/trades/" + trade.reservationId);
            await txt(user, "完成与评价").click();
            await btn(user, reply ? "回复评价" : "追加评价").click();
            await dlgInput(user, body);
          }
          assert.equal((await status(p, "G")).sent.detail[action].body, body);
          await api(
            user,
            "/reviews/" + id + "/" + action,
            "POST",
            { text: body },
            409,
          );
        }
        await go(g, store + "?tab=reviews");
        await g.getByText("使用一周，纸张完好", { exact: true }).waitFor();
        await g
          .getByText("感谢如实反馈", { exact: true })
          .scrollIntoViewIfNeeded();
        await shot(g, "13-discussion");
        await g
          .locator(".rating-distribution")
          .first()
          .scrollIntoViewIfNeeded();
        await shot(g, "14-credit");
        await go(p, "/messages");
        assert(await notice(p, "REVIEW_REPLY", id));
        assert(await notice(s, "REVIEW_ADDENDUM", id));
        await shot(p, "15-notices");
        console.log("K OK");
      }
      await go(p, "/reviews?tab=ALL");
      await p.locator(".nt-review").first().waitFor();
      await p.locator("button.text-button").filter({ hasText: "退出" }).click();
      await wait(500);
      await login(p, "buyer2");
      await go(p, "/reviews?tab=ALL");
      assert(!(await p.locator(".nt-review").count()));
      assert.equal((await api(p, "/my/community")).followingCount, 0);
      console.log("N OK");
    }

    if (run === "P") {
      step("peer");
      const id = state().P,
        path = "/products/" + id;
      for (const v of [p, s, await page("buyer2")]) {
        await go(v, "/");
        const input = v.getByPlaceholder("搜索物品名称或描述");
        await input.fill("图书");
        const recorded = v.waitForResponse(
          (r) =>
            r.url().endsWith("/api/my/searches") &&
            r.request().method() === "POST",
        );
        await input.press("Enter");
        assert.equal((await recorded).status(), 200);
        await wait(690);
      }
      await go(p, "/");
      await p
        .locator(".hot button")
        .filter({ hasText: "图书" })
        .first()
        .waitFor();
      await go(p, "/?keyword=演示&minPrice=60&maxPrice=90");
      await p
        .locator('a.product-card[href*="' + id + '"]')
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
      step("discount");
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
      console.log(
        "P OK: search, hot, price, similar, share, footprints, saved, 88 to 60, seller analytics",
      );
    }

    if (run === "H") {
      const id = state().HId;
      await go(s, "/trades/" + id);
      await txt(s, "完成与评价").click();
      await s
        .getByText("演示评价 · H · 描述和实物一致", { exact: true })
        .waitFor();
      const row = (await api(s, "/my/review-center?reservationId=" + id))
        .content[0];
      assert(
        row.received.detail.rating === 5 &&
          !row.sent &&
          !row.canWrite &&
          row.unlockedAt,
      );
      assert.equal(
        (await api(s, "/reservations/" + id + "/reviews")).length,
        1,
      );
      await api(
        s,
        "/reservations/" + id + "/reviews",
        "POST",
        { rating: 5 },
        409,
      );
      await s.locator(".nt-review").first().scrollIntoViewIfNeeded();
      await shot(s, "16-expired");
      console.log("H OK");
    }
    if (run === "mobile") {
      await p.setViewportSize({ width: 390, height: 844 });
      await go(p, "/social?tab=following");
      const sw = p.locator(".nt-member .el-switch").first();
      await sw.waitFor();
      const before = !!(await api(p, store)).user.relation.alerts;
      for (const target of [!before, before]) {
        const response = p.waitForResponse(
          (r) => r.url().includes("/alerts?") && r.request().method() === "PUT",
        );
        await sw.click();
        assert.equal((await response).status(), 200);
        await wait(450);
        assert.equal((await api(p, store)).user.relation.alerts, target);
      }
      await go(p, store);
      await btn(p, "分享主页").click();
      await p.locator(".el-dialog").first().waitFor();
      await check(p, 390);
      await go(p, store);
      await txt(p, "收到的评价").click();
      await p.locator(".rating-distribution").first().waitFor();
      await check(p, 390);
      await go(g, store);
      await g
        .locator(".catalog-item .product-card")
        .first()
        .scrollIntoViewIfNeeded();
      await shot(g, "17-shop");
      await go(g, store + "?tab=reviews");
      await g
        .getByText("演示评价 · H · 描述和实物一致", { exact: true })
        .first()
        .scrollIntoViewIfNeeded();
      await shot(g, "18-public-review");
      console.log("mobile OK");
    }
    assert.deepEqual(errors, []);
  } finally {
    console.log("http", statuses, "errors", errors);
    await browser.close();
  }
})().catch((e) => {
  console.error(
    e.message?.slice(0, 760),
    e.stack
      ?.split("\n")
      .filter((l) => l.includes(".cjs:"))
      .slice(-2),
  );
  process.exitCode = 1;
});
