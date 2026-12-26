import { it, expect } from "vitest";
import { privacyFrom, reviewActions } from "./safety";
it("does not coerce string false or missing consent to true", () => {
  expect(
    privacyFrom({ version: "2", preview: "0", search: 1, receipts: false }),
  ).toEqual({
    version: 2,
    preview: false,
    search: true,
    receipts: false,
    footprints: false,
    ai: false,
  });
});
it("keeps the original reviewer out of the appeal", () => {
  expect(reviewActions("APPEALED", true, true, true)).toEqual([]);
  expect(reviewActions("APPEALED", true, false, true)).toEqual([
    "REVERSED",
    "UPHELD",
  ]);
  expect(reviewActions("WARNED", false, false, true)).toEqual(["APPEALED"]);
  expect(reviewActions("WARNED", false, false, false)).toEqual([]);
});
