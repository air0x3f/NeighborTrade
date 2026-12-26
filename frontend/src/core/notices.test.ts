import { afterEach, it, expect, vi } from "vitest";
import type { Notice } from "./models";
import { readPage } from "./notices";

afterEach(() => vi.restoreAllMocks());
const notice = (id: string, readAt: string | null = null) =>
  ({ id, readAt, deliveryStatus: "SENT" }) as Notice;
it("marks only unread delivered notifications", async () => {
  const fetcher = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValue(new Response('{"code":"OK","data":null}'));
  const pending = { ...notice("3"), deliveryStatus: "PENDING" };
  expect(await readPage([notice("1", "read"), notice("2"), pending])).toBe(1);
  expect(fetcher).toHaveBeenCalledTimes(1);
  expect(fetcher.mock.calls[0]![0]).toBe("/api/my/notifications/2/read");
});
it("keeps confirmed progress and stops after a failed write", async () => {
  const rows = [notice("1"), notice("2"), notice("3")];
  const fetcher = vi
    .spyOn(globalThis, "fetch")
    .mockResolvedValueOnce(new Response('{"code":"OK","data":null}'))
    .mockRejectedValueOnce(new Error("offline"));
  await expect(readPage(rows)).rejects.toThrow();
  expect(rows.map((n) => !!n.readAt)).toEqual([true, false, false]);
  expect(fetcher).toHaveBeenCalledTimes(2);
});
