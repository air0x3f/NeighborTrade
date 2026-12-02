import { it, expect } from "vitest";
import { tradePrice } from "./display";

it("distinguishes cash prices, gifts and indicative exchange values", () => {
  expect(tradePrice(0, "GIFT")).toBe("免费赠送");
  expect(tradePrice(0, "EXCHANGE")).toBe("以物换物");
  expect(tradePrice(32, "EXCHANGE")).toContain("参考 ¥32.00");
  expect(tradePrice(12.1)).toBe("¥12.10");
});
