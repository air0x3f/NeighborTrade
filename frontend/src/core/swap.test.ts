import { it, expect } from "vitest";
import { validSet, filterCards } from "./swap";
import { messageLabel } from "./chat";
it("requires two distinct nonempty sets", () => {
  expect(validSet([], ["1"])).toBe(false);
  expect(validSet(["1"], ["1"])).toBe(false);
  expect(validSet(["1"], ["2", "2"])).toBe(false);
});
it("allows five on either side", () => {
  expect(validSet(["1", "2", "3", "4", "5"], ["6", "7"])).toBe(true);
  expect(validSet(["0", "1", "2", "3", "4", "5"], ["6"])).toBe(false);
});
it("separates one-way matches and saved cards", () => {
  const a = { mutual: true, saved: false },
    b = { mutual: false, saved: true };
  expect(filterCards([a, b], "both")).toEqual([a]);
  expect(filterCards([a, b], "one")).toEqual([b]);
  expect(filterCards([a, b], "saved")).toEqual([b]);
});
it("preserves the old exchange message while presenting a version-specific group", () => {
  expect(messageLabel("SYSTEM", "EXCHANGE_ACCEPTED:123:2:3")).toContain(
    "2 换 3",
  );
  expect(messageLabel("SYSTEM", "EXCHANGE_ACCEPTED")).toBe("换物已接受");
});
