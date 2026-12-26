import { expect, it, vi } from "vitest";
import { unreadCounter, unreadPolling } from "./unread";

it("keeps the latest count after network errors and ignores stale replies on logout", async () => {
  let finish!: (count: number) => void;
  const load = vi
    .fn<() => Promise<number>>()
    .mockResolvedValueOnce(3)
    .mockRejectedValueOnce(new Error("offline"))
    .mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          finish = resolve;
        }),
    );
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

it("owns one 30s timer only while the inbox is visible and signed in", () => {
  vi.useFakeTimers();
  try {
    const sync = vi.fn();
    const poll = unreadPolling(sync);
    poll.refresh(false, false);
    expect(vi.getTimerCount()).toBe(0);
    poll.refresh(true, false);
    poll.refresh(true, false);
    expect(vi.getTimerCount()).toBe(1);
    sync.mockClear();
    vi.advanceTimersByTime(29_999);
    expect(sync).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1);
    expect(sync.mock.calls).toEqual([[true]]);
    poll.refresh(true, true);
    vi.advanceTimersByTime(60_000);
    expect(sync).toHaveBeenCalledTimes(1);
    poll.refresh(true, false);
    expect(sync).toHaveBeenCalledTimes(2);
    poll.refresh(false, true);
    vi.advanceTimersByTime(60_000);
    expect(sync.mock.calls).toEqual([[true], [true], [false]]);
    poll.refresh(true, false);
    poll.stop();
    expect(vi.getTimerCount()).toBe(0);
  } finally {
    vi.useRealTimers();
  }
});
