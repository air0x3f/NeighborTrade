import { afterEach, describe, it, expect, vi } from "vitest";
import {
  api,
  asId,
  imageBlob,
  listingImage,
  downloadEvidence,
  parseResponse,
  setAccessToken,
  getAccessToken,
  query,
} from "./api";
import { safeReturnPath } from "./auth";
import { passwordIssue } from "./display";
import { regions } from "./regions";
afterEach(() => {
  vi.restoreAllMocks();
  setAccessToken("");
});
describe("precise identifiers and safe transport", () => {
  it("preserves real Snowflake identifiers without changing ordinary numeric values", () => {
    expect(
      parseResponse(
        '{"data":{"id":9223372036854775807,"sellerId":9007199254740993,"rating":5,"price":12.5,"totalElements":2,"children":[{"id":7}],"businessId":null}}',
      ),
    ).toEqual({
      data: {
        id: "9223372036854775807",
        sellerId: "9007199254740993",
        rating: 5,
        price: 12.5,
        totalElements: 2,
        children: [{ id: "7" }],
        businessId: null,
      },
    });
  });
  it.each([0, -1, 1.2, 9007199254740992, "01", "NaN", undefined])(
    "rejects invalid or already-rounded identifiers %s",
    (value) => {
      expect(() => asId(value)).toThrow();
    },
  );
  it("rejects prototype keys from a response", () => {
    expect(() => parseResponse('{"__proto__":{"x":1}}')).toThrow();
  });
  it("sends tokens only to the API and keeps long IDs as JSON strings", async () => {
    const fetcher = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValue(new Response('{"code":"OK","data":null}'));
    setAccessToken("unit-token");
    await api("/api/reservations", "POST", {
      productId: "9223372036854775807",
    });
    const init = fetcher.mock.calls[0]![1]!;
    expect(new Headers(init.headers).get("Authorization")).toBe(
      "Bearer unit-token",
    );
    expect(init.body).toBe('{"productId":"9223372036854775807"}');
    expect(init.credentials).toBe("omit");
    await expect(api("https://example.com/api/x")).rejects.toThrow();
    expect(fetcher).toHaveBeenCalledTimes(1);
  });
  it("leaves multipart boundaries to the browser", async () => {
    const fetcher = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValue(new Response('{"code":"OK","data":null}'));
    const body = new FormData();
    body.append("file", new Blob(["test"]), "test.png");
    await api("/api/my/products/1/images", "POST", body);
    expect(
      new Headers(fetcher.mock.calls[0]![1]!.headers).has("Content-Type"),
    ).toBe(false);
    expect(fetcher.mock.calls[0]![1]!.body).toBe(body);
  });
  it("clears an expired token on 401", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValue(
      new Response('{"code":"UNAUTHORIZED","data":null}', { status: 401 }),
    );
    setAccessToken("expired");
    await expect(api("/api/auth/me")).rejects.toMatchObject({ status: 401 });
    expect(getAccessToken()).toBe("");
  });
  it("rejects external or unexpected private images before fetching", async () => {
    const fetcher = vi.spyOn(globalThis, "fetch");
    await expect(
      imageBlob("https://example.com/image", new AbortController().signal),
    ).rejects.toThrow();
    expect(fetcher).not.toHaveBeenCalled();
  });
  it("sends member identity only to a validated listing image route", async () => {
    const fetcher = vi.spyOn(globalThis, "fetch").mockResolvedValue(
      new Response(new Uint8Array([1]), {
        headers: { "Content-Type": "image/png" },
      }),
    );
    setAccessToken("fixture");
    const signal = new AbortController().signal;
    expect(() =>
      listingImage("/api/products/1/images/2?redirect=1", signal),
    ).toThrow();
    await listingImage("/api/products/1/images/2", signal);
    expect(fetcher).toHaveBeenCalledTimes(1);
    expect(
      new Headers(fetcher.mock.calls[0]![1]!.headers).get("Authorization"),
    ).toBe("Bearer fixture");
  });
  it("loads only the exact authenticated exchange snapshot image route", async () => {
    const fetcher = vi.spyOn(globalThis, "fetch").mockResolvedValue(
      new Response(new Uint8Array([1, 2, 3]), {
        headers: { "Content-Type": "image/png" },
      }),
    );
    setAccessToken("private-token");
    const signal = new AbortController().signal;
    await imageBlob(
      "/api/exchanges/123/snapshots/456/images/789/content",
      signal,
    );
    expect(fetcher.mock.calls[0]![0]).toBe(
      "/api/exchanges/123/snapshots/456/images/789/content",
    );
    expect(
      new Headers(fetcher.mock.calls[0]![1]!.headers).get("Authorization"),
    ).toBe("Bearer private-token");
    expect(fetcher.mock.calls[0]![1]!.signal).toBeInstanceOf(AbortSignal);
    expect(fetcher.mock.calls[0]![1]!.signal?.aborted).toBe(false);
  });
  it.each([
    "//example.com/api/exchanges/1/snapshots/2/images/3/content",
    "/api/exchanges/1/snapshots/2/images/3/content?next=https://example.com",
    "/api/exchanges/../snapshots/2/images/3/content",
  ])("rejects a noncanonical private exchange route %s", async (path) => {
    const fetcher = vi.spyOn(globalThis, "fetch");
    await expect(
      imageBlob(path, new AbortController().signal),
    ).rejects.toThrow();
    expect(fetcher).not.toHaveBeenCalled();
  });
  it("rejects evidence path injection before attaching a token", async () => {
    const fetcher = vi.spyOn(globalThis, "fetch");
    await expect(downloadEvidence("../other-user")).rejects.toThrow();
    expect(fetcher).not.toHaveBeenCalled();
  });
  it("encodes filter values rather than interpolating queries", () => {
    expect(query({ keyword: "书&笔", page: 0, empty: "", absent: null })).toBe(
      "?keyword=%E4%B9%A6%26%E7%AC%94&page=0",
    );
  });
});
describe("form boundaries", () => {
  it.each(["https://example.com", "//example.com", "/\\example.com", null])(
    "rejects unsafe return destinations %s",
    (value) => expect(safeReturnPath(value)).toBe("/"),
  );
  it("retains a legitimate internal destination", () =>
    expect(safeReturnPath("/trades/123?tab=completion")).toBe(
      "/trades/123?tab=completion",
    ));
  it("matches the Unicode and BCrypt byte limits", () => {
    expect(passwordIssue("密".repeat(24))).toBe("");
    expect(passwordIssue("密".repeat(25))).not.toBe("");
    expect(passwordIssue("x".repeat(7))).not.toBe("");
    expect(passwordIssue("x".repeat(64))).toBe("");
  });
  it("provides a real province-city-county path", () => {
    const sh = regions.find((x) => x.value === "310000");
    expect(
      sh?.children
        ?.find((x) => x.value === "310100")
        ?.children?.some((x) => x.value === "310101"),
    ).toBe(true);
  });
});
