import { it, expect } from "vitest";
import { offerTimer } from "./waitlist";
it("uses an exclusive offer deadline and never renders a negative countdown", () => {
  const end = "2026-12-13T08:00:00";
  const now = Date.parse(end + "Z");
  expect(offerTimer(end, now - 1800000).text).toContain("30 分 00 秒");
  expect(offerTimer(end, now - 1).open).toBe(true);
  expect(offerTimer(end, now).open).toBe(false);
  expect(offerTimer(null, now).open).toBe(false);
});
