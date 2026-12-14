import { afterEach, describe, expect, it, vi } from "vitest";
import {
  api,
  downloadEvidence,
  getAccessToken,
  imageBlob,
  setAccessToken,
} from "./api";

function deferred<T>() {
  let resolve!: (value: T) => void;
  const promise = new Promise<T>((done) => {
    resolve = done;
  });
  return { promise, resolve };
}
const ok = (data: unknown) =>
  new Response(JSON.stringify({ code: "OK", data }));
const unauthorized = () =>
  new Response('{"code":"UNAUTHORIZED","data":null}', { status: 401 });

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  setAccessToken("");
});

describe("request lifetime and session ownership", () => {
  it("does not treat a rejected login as expiry of an existing session", async () => {
    const fetcher = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValue(
        new Response('{"code":"INVALID_CREDENTIALS","data":null}', {
          status: 401,
        }),
      );
    setAccessToken("existing-session");
    await expect(
      api("/api/auth/login", "POST", {
        identifier: "other",
        password: "wrong-password",
      }),
    ).rejects.toMatchObject({ code: "INVALID_CREDENTIALS", status: 401 });
    expect(
      new Headers(fetcher.mock.calls[0]![1]!.headers).has("Authorization"),
    ).toBe(false);
    expect(getAccessToken()).toBe("existing-session");
  });

  it("silently expires a rejected inbox poll", async () => {
    const browser = new EventTarget();
    const dispatch = vi.spyOn(browser, "dispatchEvent");
    vi.stubGlobal("window", browser);
    vi.spyOn(globalThis, "fetch").mockResolvedValue(unauthorized());
    setAccessToken("current-session");
    await expect(api("/api/my/notifications/unread-count")).rejects.toMatchObject({ status: 401 });
    expect(getAccessToken()).toBe("");
    expect(dispatch.mock.calls[0]![0]).toMatchObject({
      type: "nt-session-expired", detail: { silent: true },
    });
  });

  it("emits session expiry once for a current authenticated 401", async () => {
    const browser = new EventTarget();
    const dispatch = vi.spyOn(browser, "dispatchEvent");
    vi.stubGlobal("window", browser);
    vi.spyOn(globalThis, "fetch").mockResolvedValue(unauthorized());
    setAccessToken("current-session");
    await expect(api("/api/auth/me")).rejects.toMatchObject({
      code: "UNAUTHORIZED",
      status: 401,
    });
    expect(getAccessToken()).toBe("");
    expect(dispatch).toHaveBeenCalledTimes(1);
    expect(dispatch.mock.calls[0]![0].type).toBe("nt-session-expired");
  });

  it.each(["image", "evidence"])(
    "bounds a stalled %s download",
    async (kind) => {
      vi.useFakeTimers();
      const fetcher = vi
        .spyOn(globalThis, "fetch")
        .mockImplementation(() => new Promise(() => {}));
      const result =
        kind === "image"
          ? imageBlob(
              "/api/reservations/1/snapshot-images/2/content",
              new AbortController().signal,
            )
          : downloadEvidence("3");
      const failure = expect(result).rejects.toMatchObject({ code: "TIMEOUT" });
      await vi.advanceTimersByTimeAsync(30_000);
      await failure;
      expect(fetcher.mock.calls[0]![1]!.signal?.aborted).toBe(true);
      expect(vi.getTimerCount()).toBe(0);
    },
  );

  it("does not fetch an image whose owner has already cancelled loading", async () => {
    vi.useFakeTimers();
    const fetcher = vi.spyOn(globalThis, "fetch");
    const controller = new AbortController();
    controller.abort();
    await expect(
      imageBlob(
        "/api/reservations/1/snapshot-images/2/content",
        controller.signal,
      ),
    ).rejects.toMatchObject({ name: "AbortError" });
    expect(fetcher).not.toHaveBeenCalled();
    expect(vi.getTimerCount()).toBe(0);
  });

  it("does not start a file download after the session changes during body reading", async () => {
    const body = deferred<Blob>();
    const create = vi.fn();
    vi.stubGlobal("document", { createElement: create });
    vi.spyOn(globalThis, "fetch").mockResolvedValue({
      ok: true,
      status: 200,
      blob: () => body.promise,
    } as Response);
    setAccessToken("old-session");
    const failure = expect(downloadEvidence("3")).rejects.toMatchObject({
      code: "SESSION_CHANGED",
    });
    await Promise.resolve();
    setAccessToken("new-session");
    body.resolve(new Blob(["private evidence"]));
    await failure;
    expect(create).not.toHaveBeenCalled();
  });

  it.each(["json", "image", "evidence"])(
    "a late %s 401 cannot clear a new login",
    async (kind) => {
      const response = deferred<Response>();
      vi.spyOn(globalThis, "fetch").mockReturnValue(response.promise);
      setAccessToken("old-session");
      const result =
        kind === "json"
          ? api("/api/auth/me")
          : kind === "image"
            ? imageBlob(
                "/api/reservations/1/snapshot-images/2/content",
                new AbortController().signal,
              )
            : downloadEvidence("3");
      const failure = expect(result).rejects.toMatchObject({
        code: "SESSION_CHANGED",
      });
      setAccessToken("new-session");
      response.resolve(unauthorized());
      await failure;
      expect(getAccessToken()).toBe("new-session");
    },
  );

  it("does not return private data from a previous session", async () => {
    const response = deferred<Response>();
    vi.spyOn(globalThis, "fetch").mockReturnValue(response.promise);
    setAccessToken("old-session");
    const failure = expect(api("/api/auth/me")).rejects.toMatchObject({
      code: "SESSION_CHANGED",
    });
    setAccessToken("new-session");
    response.resolve(ok({ id: "1", username: "old-user" }));
    await failure;
    expect(getAccessToken()).toBe("new-session");
  });

  it("recognizes a new session even when its token text is identical", async () => {
    const response = deferred<Response>();
    vi.spyOn(globalThis, "fetch").mockReturnValue(response.promise);
    setAccessToken("same-token");
    const failure = expect(api("/api/auth/me")).rejects.toMatchObject({
      code: "SESSION_CHANGED",
    });
    setAccessToken("");
    setAccessToken("same-token");
    response.resolve(unauthorized());
    await failure;
    expect(getAccessToken()).toBe("same-token");
  });

  it("checks ownership again after reading the response body", async () => {
    const body = deferred<string>();
    vi.spyOn(globalThis, "fetch").mockResolvedValue({
      ok: true,
      status: 200,
      text: () => body.promise,
    } as Response);
    setAccessToken("old-session");
    const result = api("/api/auth/me");
    const failure = expect(result).rejects.toMatchObject({
      code: "SESSION_CHANGED",
    });
    await Promise.resolve();
    setAccessToken("new-session");
    body.resolve('{"code":"OK","data":{"id":"1"}}');
    await failure;
  });

  it("bounds a stalled request without retrying a write or clearing the session", async () => {
    vi.useFakeTimers();
    const fetcher = vi
      .spyOn(globalThis, "fetch")
      .mockImplementation(() => new Promise(() => {}));
    setAccessToken("current-session");
    const failure = expect(
      api("/api/reservations", "POST", { productId: "7" }),
    ).rejects.toMatchObject({ code: "TIMEOUT" });
    await vi.advanceTimersByTimeAsync(30_000);
    await failure;
    expect(fetcher).toHaveBeenCalledTimes(1);
    expect(fetcher.mock.calls[0]![1]!.signal?.aborted).toBe(true);
    expect(getAccessToken()).toBe("current-session");
    expect(vi.getTimerCount()).toBe(0);
  });

  it("also bounds a stalled body after headers arrive", async () => {
    vi.useFakeTimers();
    vi.spyOn(globalThis, "fetch").mockResolvedValue({
      ok: true,
      status: 200,
      text: () => new Promise(() => {}),
    } as Response);
    const failure = expect(api("/api/products")).rejects.toMatchObject({
      code: "TIMEOUT",
    });
    await vi.advanceTimersByTimeAsync(30_000);
    await failure;
    expect(vi.getTimerCount()).toBe(0);
  });

  it("cancels private image loading when its component is disposed", async () => {
    vi.useFakeTimers();
    const fetcher = vi
      .spyOn(globalThis, "fetch")
      .mockImplementation(() => new Promise(() => {}));
    const controller = new AbortController();
    const failure = expect(
      imageBlob(
        "/api/reservations/1/snapshot-images/2/content",
        controller.signal,
      ),
    ).rejects.toMatchObject({ name: "AbortError" });
    controller.abort();
    await failure;
    expect(fetcher.mock.calls[0]![1]!.signal?.aborted).toBe(true);
    expect(vi.getTimerCount()).toBe(0);
  });

  it.each([429, 502, 503])(
    "preserves HTTP %s when the gateway returns a non-JSON error",
    async (status) => {
      vi.spyOn(globalThis, "fetch").mockResolvedValue(
        new Response("<html>gateway</html>", { status }),
      );
      await expect(api("/api/products")).rejects.toMatchObject({
        code: status === 429 ? "RATE_LIMITED" : "NETWORK",
        status,
      });
    },
  );

  it.each(["null", "[]", '{"data":[]}', '{"code":"OK"}'])(
    "rejects malformed API envelopes %s with a controlled error",
    async (body) => {
      vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response(body));
      await expect(api("/api/products")).rejects.toMatchObject({
        code: "NETWORK",
        status: 200,
      });
    },
  );

  it("cleans up the deadline after a successful request", async () => {
    vi.useFakeTimers();
    vi.spyOn(globalThis, "fetch").mockResolvedValue(ok([]));
    await expect(api("/api/products")).resolves.toEqual([]);
    expect(vi.getTimerCount()).toBe(0);
  });
});
