import { afterEach, it, expect, vi } from "vitest";
import { api } from "./api";
import { marketSearch } from "./market";
import {
  changeFavorite,
  removeItems,
  counters,
  groupDate,
  publicLink,
  noticeProduct,
  validPriceRange,
  guestSearches,
  debounceLatest,
  recordVisit,
  setAlert,
} from "./engagement";
vi.mock("./api", () => ({
  api: vi.fn(),
  query: ({ ids }: { ids: string }) => "?ids=" + ids,
}));
const request = vi.mocked(api);
afterEach(() => {
  vi.useRealTimers();
  vi.resetAllMocks();
  vi.unstubAllGlobals();
});
it("uses the committed server state and deduplicates batch removal", async () => {
  request.mockResolvedValueOnce({ favorite: true });
  expect(await changeFavorite("7", false)).toBe(true);
  expect(request).toHaveBeenCalledWith("/api/my/favorites/7", "PUT");
  expect(await changeFavorite("7", true)).toBe(false);
  await removeItems("footprints", ["1", "1", "9"]);
  expect(request).toHaveBeenLastCalledWith(
    "/api/my/footprints/remove",
    "POST",
    { productIds: ["1", "9"] },
  );
});
it("does not commit a failed favorite or alert", async () => {
  let saved = true;
  request.mockRejectedValue(Error("offline"));
  await expect(
    changeFavorite("7", true).then((v) => (saved = v)),
  ).rejects.toThrow("offline");
  expect(saved).toBe(true);
  await expect(setAlert("7", true)).rejects.toThrow();
});
it("uses one lookup for a recommendation list and none for empty results", async () => {
  expect(await counters([])).toEqual({});
  request.mockResolvedValue([
    { productId: "9", favorite: true },
    { productId: "8", favorite: false },
  ]);
  expect((await counters(["8", "9"]))["9"].favorite).toBe(true);
  expect(request).toHaveBeenCalledTimes(1);
});
it("groups footprints over year boundaries in device time", () => {
  const now = new Date(2026, 0, 1, 12);
  expect(
    ["2026-01-01T08:00", "2025-12-31T23:59", "2025-12-30T03:00"].map((s) =>
      groupDate(s, now),
    ),
  ).toEqual(["今天", "昨天", "更早"]);
});
it("does not forward guest identifiers on member visits", () => {
  vi.stubGlobal("localStorage", { getItem: () => "visitor", setItem: vi.fn() });
  recordVisit("9", false);
  recordVisit("9", true);
  expect(request.mock.calls[0][3]).toEqual({ "X-Visit-Key": "visitor" });
  expect(request.mock.calls[1][3]).toBeUndefined();
});
it("keeps twenty distinct explicit guest searches and rejects junk", () => {
  let log: string[] = [];
  for (let i = 0; i < 23; i++) log = guestSearches(log, " Book " + i);
  for (const v of [" book   6 ", "!!!", " ", "a".repeat(101)])
    log = guestSearches(log, v);
  expect(log).toHaveLength(20);
  expect(log[0]).toBe("book 6");
  expect(log).not.toContain("Book 6");
});
it("debounces, drops late results and hides errors", async () => {
  vi.useFakeTimers();
  let finish!: (rows: string[]) => void;
  const fetcher = vi
    .fn()
    .mockReturnValueOnce(new Promise<string[]>((r) => (finish = r)))
    .mockResolvedValueOnce(["新"])
    .mockRejectedValueOnce(Error());
  const show = vi.fn(),
    input = debounceLatest<string>(fetcher, show);
  input("a");
  input("ab");
  await vi.advanceTimersByTimeAsync(249);
  expect(fetcher).not.toHaveBeenCalled();
  await vi.advanceTimersByTimeAsync(1);
  input("abc");
  await vi.advanceTimersByTimeAsync(250);
  finish(["旧"]);
  await Promise.resolve();
  expect(show).toHaveBeenLastCalledWith(["新"]);
  input("err");
  await vi.advanceTimersByTimeAsync(250);
  expect(show).toHaveBeenLastCalledWith([]);
  input("cancel");
  input("");
  await vi.advanceTimersByTimeAsync(300);
  expect(fetcher).toHaveBeenCalledTimes(3);
});
it("restores the search page, price, intent and publication window", () => {
  const route = {
    minPrice: "0",
    maxPrice: "99.50",
    intentType: "SALE",
    publishedDays: "7",
    sort: "price_asc",
  };
  const result = marketSearch({ ...route, page: "2" });
  expect(result.filters).toMatchObject(route);
  expect(result.page).toBe(2);
  expect(marketSearch({ publishedDays: "2" }).filters.publishedDays).toBe("");
});
it("uses exact cent bounds for sale and zero for gifts", () => {
  for (const pair of [
    ["", "0"],
    ["0", ""],
    ["99.9", "99.90"],
    ["0", "99999999.99"],
  ])
    expect(validPriceRange(pair[0], pair[1])).toBe(true);
  for (const pair of [
    ["100", "99.99"],
    ["-1", "0"],
    ["1.001", ""],
    ["", "100000000"],
  ])
    expect(validPriceRange(pair[0], pair[1])).toBe(false);
});
it("shares only a clean public URL and routes price notices by product", () => {
  expect(publicLink("https://example.org:8010/old?secret=1", "123")).toBe(
    "https://example.org:8010/products/123",
  );
  expect(() => publicLink("https://example.org", "1?token=x")).toThrow();
  const n = {
    notificationType: "PRODUCT_PRICE_DROP",
    businessType: "PRODUCT",
    businessId: "8",
  };
  expect(noticeProduct(n)).toBe("/products/8");
  expect(noticeProduct({ ...n, businessType: "RESERVATION" })).toBeNull();
});
