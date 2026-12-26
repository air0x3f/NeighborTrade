import { expect, it } from "vitest";
import { bundleSummary } from "./bundle";
const main = { id: "9007199254740993", price: 0.1 };
const choices = [
  { id: "1", price: 0.2 },
  { id: "2", price: 0 },
];
it("totals a two-to-five item selection in cents including gifts", () => {
  expect(bundleSummary(main, choices, ["2", "1"])).toEqual({
    ids: ["1", "2", main.id],
    price: 0.3,
  });
});
it.each(
  [[], ["1", "1"], [main.id], ["3"], ["1", "2", "3", "4", "5"]].map((ids) => ({
    ids,
  })),
)("rejects duplicate, stale or invalid size selections $ids", ({ ids }) => {
  expect(bundleSummary(main, choices, ids)).toBeNull();
});
