import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

beforeEach(() => vi.resetModules());
afterEach(() => vi.restoreAllMocks());

function deferredResponse() {
  let resolve!: (value: Response) => void;
  const promise = new Promise<Response>((done) => {
    resolve = done;
  });
  return { promise, resolve };
}
const user = (id: string) => ({
  id,
  username: "user-" + id,
  displayName: "用户" + id,
  roles: ["USER"],
});
const ok = (data: unknown) =>
  new Response(JSON.stringify({ code: "OK", data }));

describe("authentication state during overlapping requests", () => {
  it.each([200, 401])(
    "a late bootstrap HTTP %s cannot erase a newer login",
    async (status) => {
      const transport = await import("./api");
      const session = await import("./auth");
      const old = deferredResponse();
      vi.spyOn(globalThis, "fetch")
        .mockReturnValueOnce(old.promise)
        .mockResolvedValueOnce(
          ok({ accessToken: "new-session", user: user("2") }),
        );
      transport.setAccessToken("old-session");
      const bootstrap = session.bootstrap();
      await session.login("user-2", "test-password");
      old.resolve(
        status === 200
          ? ok(user("1"))
          : new Response('{"code":"UNAUTHORIZED"}', { status }),
      );
      await bootstrap;
      expect(session.auth.user).toEqual(user("2"));
      expect(transport.getAccessToken()).toBe("new-session");
      expect(session.hasRole("USER")).toBe(true);
    },
  );

  it("a late bootstrap cannot restore the user after logout", async () => {
    const transport = await import("./api");
    const session = await import("./auth");
    const old = deferredResponse();
    vi.spyOn(globalThis, "fetch").mockReturnValue(old.promise);
    transport.setAccessToken("old-session");
    const bootstrap = session.bootstrap();
    session.logout();
    old.resolve(ok(user("1")));
    await bootstrap;
    expect(session.auth.user).toBeNull();
    expect(transport.getAccessToken()).toBe("");
    expect(session.hasRole("USER")).toBe(false);
  });

  it("a pending login cannot undo logout", async () => {
    const transport = await import("./api");
    const session = await import("./auth");
    const response = deferredResponse();
    vi.spyOn(globalThis, "fetch").mockReturnValue(response.promise);
    const failure = expect(
      session.login("user-1", "test-password"),
    ).rejects.toMatchObject({ code: "SESSION_CHANGED" });
    session.logout();
    response.resolve(ok({ accessToken: "late-session", user: user("1") }));
    await failure;
    expect(session.auth.user).toBeNull();
    expect(transport.getAccessToken()).toBe("");
  });
});
