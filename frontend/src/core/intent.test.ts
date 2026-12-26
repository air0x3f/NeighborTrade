import { it, expect } from "vitest";
import { activeIntent } from "./intent";

it("never sends hidden exchange terms after a change of intent", () => {
  expect(activeIntent("SALE", 12, "old terms").exchangeTerms).toBeNull();
  expect(activeIntent("GIFT", 12, "old terms")).toMatchObject({
    price: 0,
    exchangeTerms: null,
  });
  expect(activeIntent("EXCHANGE", 0, "  旧书  ").exchangeTerms).toBe("旧书");
});
it("rejects a cleared price or missing required terms before submitting", () => {
  expect(() => activeIntent("SALE", undefined, "")).toThrow();
  expect(() => activeIntent("EXCHANGE", 12, "   ")).toThrow();
});
