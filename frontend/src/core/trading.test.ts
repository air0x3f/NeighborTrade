import { describe, it, expect } from "vitest";
import {
  type Deal,
  canAct,
  cents,
  discount,
  format,
  remaining,
  validOffer,
  yuan,
} from "./trading";
import { matches } from "./demands";
const now = Date.parse("2026-12-01T00:00:00Z");
const active = {
  actionable: true,
  state: "ACTIVE",
  buyer: "b",
  seller: "s",
  recipient: "b",
  turn: 2,
  latest: 470,
  expires: "2026-12-01T00:30:00",
  rounds: [{ amount: 400 }, { amount: 470 }],
} as Deal;
describe("正式报价", () => {
  it.each(["0.001", "-0.01", "1e3", "1.", "NaN", "", null])(
    "拒绝非金额 %s",
    (value) => expect(cents(value)).toBeNull(),
  );
  it("按分计算折扣和尾差", () => {
    expect(discount(101n, 85)).toBe("0.86");
    expect(format(cents("99999999.99")! * 5n)).toBe("499999999.95");
    expect(yuan(0)).toBe("¥0.00");
  });
  it("必须介于双方上一次报价之间", () => {
    for (const n of [40000n, 47000n, 50000n])
      expect(validOffer(n, 50000n, active)).toBe(false);
    expect(validOffer(43000n, 50000n, active)).toBe(true);
  });
  it("卖家只能下调", () => {
    const d = {
      ...active,
      turn: 3,
      recipient: "s",
      latest: 430,
      rounds: active.rounds!.concat([{ amount: 430 } as never]),
    };
    expect(validOffer(45000n, 50000n, d)).toBe(true);
    expect(validOffer(47000n, 50000n, d)).toBe(false);
  });
  it("第十轮不再还价", () =>
    expect(validOffer(43000n, 50000n, { ...active, turn: 10 })).toBe(false));
  it("到期边界使用 UTC", () => {
    expect(remaining(active.expires, now)).toBe("00:30:00");
    expect(canAct(active, "b", now + 1800000)).toBe(false);
  });
  it("第三方与旧卡片没有交易按钮", () => {
    expect(canAct(active, "other", now)).toBe(false);
    expect(canAct({ ...active, actionable: false }, "b", now)).toBe(false);
    expect(canAct(active, "s", now)).toBe(true);
  });
  it("匹配依据仅显示满足条件的项目", () =>
    expect(
      matches({
        id: "1",
        title: "背包",
        price: 300,
        budgetMatch: true,
        sameQuality: true,
      }),
    ).toBe("成色相同 · 预算内"));
});
