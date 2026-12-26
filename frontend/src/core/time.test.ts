import { expect, it } from "vitest";
import { date, utcDate } from "./display";

it("reopening a UTC arrangement for editing keeps the originally confirmed instant", () => {
  for (const input of [
    "2026-12-13T00:30:00",
    "2026-12-13T00:30:00Z",
    "2026-12-13T08:30:00+08:00",
  ]) {
    expect(utcDate(input)?.toISOString()).toBe("2026-12-13T00:30:00.000Z");
    expect(date(input)).toBe(date("2026-12-13T00:30:00Z"));
  }
  expect(utcDate(null)).toBeNull();
  expect(date("invalid")).toBe("—");
});
