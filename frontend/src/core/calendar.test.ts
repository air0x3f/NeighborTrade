import { expect, it } from "vitest";
import { handoverCalendar } from "./calendar";
const slot = {
  id: "9007199254740993",
  title: "private title",
  handoverLocation: "private address",
  handoverAt: "2026-12-13T08:00:00+08:00",
  handoverEndAt: "2026-12-13T00:30:00",
};
it("exports a private UTC calendar event with a reminder and no user text", () => {
  const content = handoverCalendar(slot);
  expect(content).toContain(
    "DTSTART:20261213T000000Z\r\nDTEND:20261213T003000Z",
  );
  expect(content).toContain("TRIGGER:-PT15M");
  expect(content).not.toContain("private");
  expect(content.endsWith("END:VCALENDAR\r\n")).toBe(true);
});
it("refuses invalid intervals and non-numeric event ids", () => {
  expect(() =>
    handoverCalendar({ ...slot, handoverEndAt: slot.handoverAt }),
  ).toThrow();
  expect(() => handoverCalendar({ ...slot, id: "x\n" })).toThrow();
});
