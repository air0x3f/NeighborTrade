import { expect, it } from "vitest";
import { sellerTrust } from "./sellerTrust";

const stats = {
  sellerCompletedCount: 5,
  sellerAverageRating: 4.6,
  sellerPositiveRate: 80,
};

it("uses the same completed sales and positive rate in both views", () => {
  expect(sellerTrust(stats, "card")).toBe("5 笔成交 · 好评率 80%");
  expect(sellerTrust(stats, "detail")).toBe(
    "已成交 5 笔 · 平均 4.6 · 好评率 80%",
  );
});

it("distinguishes unrated sellers from a genuine zero positive rate", () => {
  for (const value of [
    {},
    { ...stats, sellerPositiveRate: null },
    { ...stats, sellerAverageRating: null },
    { ...stats, sellerAverageRating: NaN },
  ]) {
    expect(sellerTrust(value, "card")).toBe("暂无成交评价");
    expect(sellerTrust(value, "detail")).toBe("暂无成交评价");
  }
  expect(
    sellerTrust(
      { ...stats, sellerPositiveRate: 0, sellerAverageRating: 2 },
      "detail",
    ),
  ).toBe("已成交 5 笔 · 平均 2.0 · 好评率 0%");
});
