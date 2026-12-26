import { expect, it } from "vitest";
import { eventWindow } from "./handover";

const start = Date.UTC(2026, 11, 13);
const end = start + 3600000;
const slot = {
  handoverAt: new Date(start).toISOString(),
  handoverEndAt: new Date(end).toISOString(),
};
it("opens check-in 15 minutes early and switches to reports at the exclusive end", () => {
  const action = (now: number) => eventWindow(slot, now)?.action;
  expect(action(start - 900001)).toBeNull();
  expect(action(start - 900000)).toBe("CHECK_IN");
  expect(action(end - 1)).toBe("CHECK_IN");
  expect(action(end)).toBe("NO_SHOW");
  expect(action(end + 48 * 3600000 - 1)).toBe("NO_SHOW");
  expect(action(end + 48 * 3600000)).toBeNull();
});
it("uses the legacy 30 minute default only for a missing end", () => {
  expect(
    eventWindow({ ...slot, handoverEndAt: null }, start + 1800000)?.action,
  ).toBe("NO_SHOW");
  expect(eventWindow({ ...slot, handoverEndAt: "wrong" }, start)).toBeNull();
});
