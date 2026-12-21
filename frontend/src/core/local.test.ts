import { it, expect } from "vitest";
import { estimate, mapAdapter, relative, readMeet, fits } from "./local";
it("aggregates identical locations and wraps longitude", () => {
  const a = { lat: 0, lng: 180 },
    b = { lat: 0, lng: -179.999 };
  expect(estimate(a, a)).toBe(0);
  expect(estimate(a, b)).toBeCloseTo(111.195, 2);
  expect(relative(a, b, 1).left).toBeCloseTo(55.23, 2);
  expect(mapAdapter("unavailable").label).toContain("本地");
  expect(mapAdapter().project(a, a, 3)).toEqual({ left: 50, top: 50 });
});
it("only parses scoped meet QR values", () => {
  const challenge = "00000000-0000-0000-0000-000000000000";
  expect(readMeet("ntmeet:" + challenge + ":000001")?.code).toBe("000001");
  expect(readMeet("https://example.invalid")).toBeNull();
  expect(readMeet("ntmeet:" + challenge + ":1")).toBeNull();
});
it("recommends open public spots in China time including the exact closing boundary", () => {
  const a = { active: true, opens: "09:00:00", closes: "10:00:00" };
  const start = new Date("2026-05-01T01:30:00Z");
  expect(fits(a, start, null)).toBe(true);
  expect(fits(a, start, new Date(+start + 1801000))).toBe(false);
  expect(fits({ ...a, closedUntil: "2026-05-01T02:00:00Z" }, start, null)).toBe(
    false,
  );
  expect(fits({ ...a, active: false }, start, null)).toBe(false);
});
