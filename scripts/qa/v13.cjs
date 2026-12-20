const { chromium } = require("playwright-core"),
  assert = require("node:assert/strict"),
  fs = require("fs");
const j = require("json-bigint")({ storeAsString: true });
const base = "http://127.0.0.1:18014",
  folder = ".secrets/v13/",
  users = JSON.parse(fs.readFileSync(folder + "demo-accounts.json")),
  data = JSON.parse(fs.readFileSync(folder + "demo-products.json"));
const state = () => JSON.parse(fs.readFileSync(folder + "trading.json"));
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
  const dir = "docs/quality/v13/screens";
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
const q = state();
function save(k, v) {
  q[k] = String(v);
  fs.writeFileSync(folder + "trading.json", JSON.stringify(q));
  return q[k];
}
const confirm = async (p) => {
  await p.locator(".el-message-box .el-button--primary").click();
  await wait(680);
};
const submit = async (p, n, counter = false, screen) => {
  await p.getByPlaceholder("输入金额，最多两位小数").fill(String(n));
  if (screen) await shot(p, screen);
  await btn(p, counter ? "确认还价" : "确认出价").click();
  await wait(900);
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
    p.setDefaultTimeout(6500);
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
    if (run === "ABC") {
      await go(s, "/chat?peer=" + bid);
      const detail = await api(a, "/products/" + q.A);
      assert.equal(detail.price, 500);
      assert(detail.pricing.negotiable);
      assert(!detail.pricing.minOffer);
      if (!q.AD) {
        const c = await page("buyer3");
        await api(c, "/my/favorites/" + q.A, "PUT");
        await api(c, "/my/favorites/" + q.A + "/alert", "PUT", {
          enabled: true,
        });
        await go(a, "/?negotiable=true");
        await shot(a, "02-market");
        await go(a, "/products/" + q.A);
        await shot(a, "03-product");
        await btn(a, "我要砍价").click();
        await submit(a, 400, false, "04-offer");
        await a.waitForURL("**/negotiations/*");
        save("AD", a.url().split("/").at(-1));
      }
      const id = q.AD,
        url = "/negotiations/" + id;
      let d = await api(a, url);
      console.log("deal", d.turn, d.state);
      if (d.turn === 1) {
        await s.locator(".im-offer").last().waitFor();
        await shot(s, "05-bid");
        assert(pushes.includes("seller"));
        await go(s, "/negotiations?tab=received");
        await btn(s, "还价").waitFor();
        await shot(s, "09-inbox");
        await go(a, "/chat?peer=" + sid);
        await btn(s, "还价").click();
        await submit(s, 470, true);
        await a.locator(".im-offer").filter({ hasText: "470.00" }).waitFor();
        await shot(a, "06-counter");
        d = await api(a, url);
      }
      if (d.turn === 2) {
        await go(a, url);
        await btn(a, "还价").click();
        await submit(a, 430, true);
        d = await api(a, url);
      }
      if (d.turn === 3) {
        await go(s, url);
        await btn(s, "还价").click();
        await submit(s, 450, true);
        d = await api(a, url);
      }
      if (d.state === "ACTIVE") {
        await go(a, url);
        await shot(a, "07-rounds");
        await a.setViewportSize({ width: 390, height: 844 });
        await check(a, 390);
        await shot(a, "20-mobile");
        await a.setViewportSize({ width: 1440, height: 980 });
        await btn(a, "接受报价").click();
        await confirm(a);
        d = await api(a, url);
      }
      assert.equal(d.state, "ACCEPTED");
      assert.equal(d.latest, 450);
      assert.equal(d.rounds.length, 4);
      save("AId", d.trade_id);
      await go(a, url);
      await shot(a, "10-success");
      await go(a, "/trades/" + q.AId);
      await txt(a, "¥450.00").waitFor();
      await shot(a, "16-price");
      const r = await api(a, "/trading/" + q.AId);
      assert.equal(r.amount, 450);
      assert.equal(r.original, 500);
      assert.equal((await api(a, "/products/" + q.A)).price, 500);
      await go(s, "/negotiations");
      await shot(s, "08-center");
    }
    if (run === "J") {
      if (!q.JD) {
        await go(a, "/products/" + q.J1);
        await btn(a, "组合预约同卖家物品").click();
        const choose = a.locator(".el-dialog .el-select");
        await choose.click();
        for (const label of ["轻便水壶", "运动腕表"])
          await a
            .locator(".el-select-dropdown__item:visible")
            .filter({ hasText: label })
            .click();
        await a.keyboard.press("Escape");
        await btn(a, "打包议价").click();
        await submit(a, 275, false, "11-bundle");
        await a.waitForURL("**/negotiations/*");
        save("JD", a.url().split("/").at(-1));
      }
      const url = "/negotiations/" + q.JD;
      let d = await api(a, url);
      assert.equal(d.original, 350);
      if (d.turn === 1) {
        await go(s, url);
        await btn(s, "还价").click();
        await submit(s, 300, true);
      }
      if (d.state === "ACTIVE") {
        await go(a, url);
        await btn(a, "接受报价").click();
        await confirm(a);
      }
      d = await api(a, url);
      assert.equal(d.state, "ACCEPTED");
      assert.equal(d.latest, 300);
      assert.equal(
        d.items.reduce((t, i) => t + Math.round(i.final_price * 100), 0),
        30000,
      );
      save("JId", d.trade_id);
      await go(a, "/confirmation/" + q.JId);
      await txt(a, "¥300.00").waitFor();
      await shot(a, "11-bundle-prices");
    }
    if (run === "MN" || run === "OP") {
      const swap = run === "OP",
        k = swap ? "O" : "N",
        title = swap ? "演示求换 · 笔记本" : "演示求购 · 收纳盒";
      const auditor = await page("auditor");
      const find = async () =>
        (
          await api(
            a,
            "/demands?page=0&tab=mine&q=" + encodeURIComponent(title),
          )
        ).content[0];
      let d = await find();
      if (!d) {
        await go(a, "/demands");
        await btn(a, "发布需求").click();
        const form = a.locator(".el-dialog");
        if (swap) await form.getByText("求换", { exact: true }).click();
        await form.getByPlaceholder("想找什么物品").fill(title);
        await form.locator(".el-select").first().click();
        await a.locator(".el-select-dropdown__item:visible").first().click();
        if (swap) {
          await form.locator(".el-select").last().click();
          await a
            .locator(".el-select-dropdown__item:visible")
            .filter({ hasText: "签字笔" })
            .click();
        } else await form.getByPlaceholder("必填，单位元").fill("120");
        await form
          .locator("textarea")
          .fill("本地演示需求，物品完好，可当面交接。");
        await btn(a, "保存草稿").click();
        await wait(950);
        d = await find();
      }
      const url = "/demands/" + save(k + "Demand", d.id);
      if (d.state === "DRAFT") {
        await go(a, url);
        await btn(a, "提交审核").click();
        await confirm(a);
      }
      if ((await api(a, url)).state === "PENDING_REVIEW") {
        await go(auditor, "/demands?tab=audit");
        await txt(auditor, title).click();
        await btn(auditor, "审核通过").click();
        await confirm(auditor);
      }
      d = await api(a, url);
      if (!d.replies.length) {
        await go(s, "/demands?kind=" + d.kind);
        await s.getByPlaceholder("搜索标题、品牌或型号").fill(title);
        await btn(s, "搜索").click();
        await wait(650);
        await txt(s, title).waitFor();
        await shot(s, swap ? "13-swap" : "12-buy");
        await txt(s, title).click();
        await s.locator(".deal-box .el-select").click();
        await s
          .locator(".el-select-dropdown__item:visible")
          .filter({ hasText: swap ? "折页笔记本" : "收纳盒" })
          .click();
        await s
          .getByPlaceholder("补充说明（选填）")
          .fill("物品完整，可按约定时间交接");
        await btn(s, "提交响应").click();
        await confirm(s);
        d = await api(a, url);
      }
      assert(d.replies.length);
      await go(a, url);
      if (!swap) {
        if (!q.ND) {
          await btn(a, "我要砍价").waitFor();
          await shot(a, "14-response");
          await btn(a, "我要砍价").click();
          await submit(a, 90);
          await a.waitForURL("**/negotiations/*");
          save("ND", a.url().split("/").at(-1));
        }
        const path = "/negotiations/" + q.ND;
        if ((await api(s, path)).state === "ACTIVE") {
          await go(s, path);
          await btn(s, "接受报价").click();
          await confirm(s);
        }
        assert.equal((await api(a, url)).replies[0].state, "LINKED");
      } else {
        if (!d.replies[0].proposal_id) {
          await btn(a, "发起换物").click();
          await confirm(a);
        }
        const path = "/exchanges/" + (await api(a, url)).replies[0].proposal_id;
        let proposal = await api(s, path);
        if (!proposal.firstReservationId) {
          await api(s, path + "/accept", "POST");
          proposal = await api(s, path);
        }
        assert(proposal.firstReservationId && proposal.secondReservationId);
        save("OId", proposal.firstReservationId);
        await go(s, path);
        await shot(s, "13-exchange");
      }
    }
    if (run === "more") {
      const b = await page("buyer2");
      const offer = async (p, k, keys, amount) => {
        if (!q[k]) {
          const products = keys.map((x) => q[x]),
            versions = [];
          for (const id of products)
            versions.push(
              (await api(p, "/products/" + id)).pricing.tradeVersion,
            );
          save(
            k,
            (
              await api(p, "/negotiations", "POST", {
                request: crypto.randomUUID(),
                products,
                versions,
                action: "OPEN",
                amount,
                minutes: 30,
                revision: 0,
                turn: 0,
              })
            ).id,
          );
        }
        return "/negotiations/" + q[k];
      };
      async function change(p, url, action) {
        let d = await api(p, url);
        if (d.state === "ACTIVE")
          d = await api(p, url, "POST", {
            request: crypto.randomUUID(),
            action,
            revision: d.revision,
            turn: d.turn,
          });
        return d;
      }
      assert.equal(
        (await change(s, await offer(a, "FD", ["F"], 110), "REJECT")).state,
        "REJECTED",
      );
      assert.equal(
        (await change(a, await offer(a, "FD2", ["F"], 120), "WITHDRAW")).state,
        "WITHDRAWN",
      );
      await offer(a, "GD", ["G"], 100);
      const h = await offer(a, "HD", ["H"], 160),
        other = await offer(b, "HB", ["H"], 180);
      assert.equal((await change(s, h, "ACCEPT")).state, "ACCEPTED");
      for (const [k, keys, amount] of [
        ["I", ["I"], 170],
        ["K2", ["K1", "K2"], 105],
      ]) {
        await offer(a, k + "D", keys, amount);
        if (!q[k + "R"])
          save(
            k + "R",
            (
              await api(b, "/reservations", "POST", {
                productId: q[k],
                requestMessage: "演示原价预约",
              })
            ).summary.id,
          );
      }
      const cancel = await change(
        s,
        await offer(a, "SD", ["S"], 130),
        "ACCEPT",
      );
      const id = save("SId", cancel.trade_id),
        path = "/reservations/" + id + "/cancellation-requests";
      if (!(await api(a, path)).length)
        await api(a, path, "POST", { reason: "演示取消协商" });
      let cr = (await api(s, path))[0];
      if (cr.status === "PENDING")
        await api(s, "/cancellation-requests/" + cr.id + "/approve", "POST");
      const receipt = await api(a, "/trading/" + id);
      assert.equal(receipt.amount, 130);
      assert.equal(receipt.status, "CANCELLED");
      const t = await change(s, await offer(a, "TD", ["T"], 140), "ACCEPT");
      save("TId", t.trade_id);
      if (!q.case)
        save(
          "case",
          await api(a, "/cases", "POST", {
            reservationId: q.TId,
            title: "演示交易争议",
            reason: "核对演示议价快照和交接约定",
          }),
        );
      for (const k of ["HB", "ID", "K2D"]) {
        const d = await api(s, "/negotiations/" + q[k]);
        assert.equal(d.state, "INVALIDATED");
      }
      assert.equal((await api(a, "/products/" + q.K1)).availability, "FREE");
      assert.equal((await api(a, "/demands/" + q.ODemand)).state, "FULFILLED");
      await go(s, "/publish/" + q.live);
      await shot(s, "01-pricing");
    }
    if (run === "proof") {
      for (const key of ["A", "J", "S"]) {
        const id = q[key + "Id"];
        if (key === "A" && !q.reviewed) {
          for (const [role, p] of [
            ["buyer", a],
            ["seller", s],
          ])
            if (!q[role + "rated"]) {
              await api(p, "/reservations/" + id + "/reviews", "POST", {
                rating: 5,
                content: "演示交接顺利",
                tags: [],
                anonymous: true,
                publicBody: true,
              });
              save(role + "rated", 1);
            }
          save("reviewed", 1);
        }
        await go(a, "/confirmation/" + id);
        await a.locator("#confirmation img").first().waitFor();
        await a.waitForFunction(() =>
          Array.from(document.querySelectorAll("#confirmation img")).every(
            (el) => el.naturalWidth > 0,
          ),
        );
        const dl = a.waitForEvent("download", { timeout: 30000 });
        await btn(a, "下载 PDF").click();
        await (await dl).saveAs("work/v13/" + key + ".pdf");
        if (key === "A") {
          await shot(a, "17-confirmation");
          await txt(a, "交易时间轴").scrollIntoViewIfNeeded();
          await shot(a, "15-progress");
        }
      }
      await go(s, "/analytics");
      await txt(s, "议价与实际成交").evaluate((el) =>
        el.scrollIntoView({ block: "start" }),
      );
      await wait(700);
      await s
        .locator('svg[aria-label="每日收到报价次数折线图"] circle')
        .first()
        .waitFor();
      assert.equal(
        await s
          .locator('svg[aria-label="每日收到报价次数折线图"] circle')
          .count(),
        7,
      );
      await shot(s, "19-analytics");
      await txt(s, "近 30 天").last().click();
      await wait(900);
      assert.equal(
        await s
          .locator('svg[aria-label="每日收到报价次数折线图"] circle')
          .count(),
        30,
      );
      console.log(
        "summary",
        JSON.stringify(await api(s, "/negotiations/analytics?days=7")).split(
          "ranking",
        )[0],
      );
    }
    if (run === "devices") {
      const admin = await page("admin");
      const info = await api(admin, "/cases/" + q.case);
      if (!info.assignedAuditorId)
        await api(admin, "/admin/cases/" + q.case + "/assignment", "POST", {
          assigneeId: null,
          reason: "演示本人接单核查议价",
          assignmentVersion: info.assignmentVersion,
        });
      assert.equal((await api(admin, "/trading/" + q.TId)).amount, 140);
      await go(admin, "/confirmation/" + q.TId);
      await txt(admin, "¥140.00").waitFor();
      const s2 = await page("seller");
      for (const k of ["U", "V", "L"]) {
        const id = q[k + "Final"] || q[k + "Again"] || q[k];
        const cache =
          id === q[k] ? k + "D" : k + (q[k + "Final"] ? "FinalD" : "AgainD");
        if (!q[cache]) {
          const v = (await api(a, "/products/" + id)).pricing.tradeVersion;
          save(
            cache,
            (
              await api(a, "/negotiations", "POST", {
                request: crypto.randomUUID(),
                products: [id],
                versions: [v],
                action: "OPEN",
                amount: 145,
                minutes: 30,
                revision: 0,
                turn: 0,
              })
            ).id,
          );
        }
        const url = "/negotiations/" + q[cache];
        const d = await api(s, url);
        if (k === "U" && d.state === "ACTIVE") {
          await go(s, url);
          await go(s2, "/chat?peer=" + bid);
          const card = s2
            .locator(".im-offer")
            .filter({ has: s2.locator('a[href="' + url + '"]') });
          await card.getByText("接受报价").waitFor();
          await btn(s, "接受报价").click();
          await confirm(s);
          await card.getByText("查看交易").first().waitFor();
          await card.getByText("接受报价").waitFor({ state: "detached" });
          assert.equal(await card.getByText("接受报价").count(), 0);
        }
        if (k === "V" && d.turn === 1) {
          await go(a, url);
          await go(s, url);
          await a.context().setOffline(true);
          const beforeOffline = failures.length;
          await btn(s, "还价").click();
          await submit(s, 180, true);
          await a.context().setOffline(false);
          for (let i = failures.length - 1; i >= beforeOffline; i--)
            if (failures[i].includes("ERR_INTERNET_DISCONNECTED"))
              console.log("offline", failures.splice(i, 1)[0]);
          await a
            .locator(".deal-amount")
            .filter({ hasText: "180.00" })
            .waitFor({ timeout: 27000 });
        }
        if (k === "L" && d.state === "ACTIVE") {
          await go(s2, "/negotiations/" + q.AD);
          await go(a, "/demands");
          await go(s, "/demands");
          const path = "/my/products/" + id;
          await api(a, "/my/favorites/" + id, "PUT");
          await api(a, "/my/favorites/" + id + "/alert", "PUT", {
            enabled: true,
          });
          await api(s, path + "/delist", "POST");
          const p = await api(s, path);
          await api(s, "/products/" + id, "PUT", {
            title: p.title,
            description: p.description,
            conditionCode: "GOOD",
            categoryId: "1105",
            price: 460,
            negotiable: true,
            bundleOffer: true,
            intentType: "SALE",
            provinceCode: "310000",
            cityCode: "310100",
            districtCode: "310101",
            locationText: "上海市 黄浦区",
            expectedUpdatedAt: p.updatedAt,
          });
          await api(s, path + "/submit-audit", "POST");
          const aud = await page("auditor");
          await api(aud, "/auditor/products/" + id + "/approve", "POST", {
            note: "演示改价复审",
          });
          await api(s, path + "/list", "POST");
          await wait(5500);
          assert.equal((await api(a, "/products/" + id)).price, 460);
          assert.equal((await api(s, url)).state, "INVALIDATED");
        }
      }
    }
    // next scenario
    console.log("websocket frames", pushes.length, "errors", failures);
    assert.equal(failures.length, 0);
    console.log("PASS", run);
  } catch (e) {
    console.log("errors", failures);
    for (const p of pages)
      if (!p.isClosed() && !p.url().includes("login"))
        console.log(
          new URL(p.url()).pathname,
          (
            await p
              .locator("main")
              .innerText({ timeout: 1200 })
              .catch(() => "")
          ).slice(-260),
        );
    console.log(
      String(e).slice(0, 450),
      e.stack
        ?.split("\n")
        .filter((x) => x.includes("v13.cjs"))
        .at(-1),
    );
    process.exitCode = 1;
  } finally {
    await browser.close();
  }
})();
