import { it, expect } from "vitest";
import { latestRequest } from "./latest";

it("isolates separate lists and ignores out-of-order replies", async () => {
  const search = latestRequest();
  const notices = latestRequest()();
  const applied: string[] = [];
  const slow = search();
  const done = Promise.resolve().then(() => {
    if (slow()) applied.push("stale");
  });
  const fast = search();
  if (fast()) applied.push("current");
  await done;
  expect(applied).toEqual(["current"]);
  expect(notices()).toBe(true);
});
