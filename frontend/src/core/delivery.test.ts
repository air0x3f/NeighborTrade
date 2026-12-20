import { it, expect } from "vitest";
import { deliveryLabel } from "./delivery";
import { matches } from "./demands";
it("未知与已知限制同时保留", () => {
  expect(deliveryLabel("ANY", true)).toBe("待双方确认");
  expect(deliveryLabel("MAIL", true)).toBe("仅自行邮寄 · 待双方确认");
  expect(deliveryLabel("MEET")).toBe("仅当面交接");
  expect(
    matches({
      id: "1",
      title: "演示",
      price: 1,
      delivery_mode: "MAIL",
      unknownMode: true,
    }),
  ).not.toContain("相符");
});
