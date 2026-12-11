import { expect, it, vi } from "vitest";
import { unreadCounter } from "./unread";

it("keeps the latest count after network errors and ignores stale replies on logout", async () => {
  let finish!: (count: number) => void;
  const load = vi.fn<() => Promise<number>>()
    .mockResolvedValueOnce(3)
    .mockRejectedValueOnce(new Error("offline"))
    .mockImplementationOnce(() => new Promise((resolve) => { finish = resolve; }));
  const display = vi.fn();
  const refresh = unreadCounter(load, display);
  await refresh(true);
  await refresh(true);
  expect(display.mock.calls).toEqual([[3]]);
  const pending = refresh(true);
  await refresh(false);
  finish(7);
  await pending;
  expect(display.mock.calls).toEqual([[3], [0]]);
});
