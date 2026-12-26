import { it, expect, vi, afterEach } from "vitest";
import { imageUpload } from "./upload";

afterEach(() => vi.restoreAllMocks());
it("reuses a request key only for an explicit retry of the same upload", async () => {
  const file = new File(["test"], "test.png", { type: "image/png" });
  const base = "/api/my/products/1";
  const fetcher = vi
    .spyOn(globalThis, "fetch")
    .mockRejectedValueOnce(new Error("lost reply"))
    .mockImplementation(async () => new Response('{"code":"OK","data":{}}'));
  const send = imageUpload(base, file);
  await expect(send()).rejects.toMatchObject({ code: "NETWORK" });
  expect(fetcher).toHaveBeenCalledTimes(1);
  await send();
  await imageUpload(base, file)();
  const keys = fetcher.mock.calls.map(([, init]) =>
    new Headers(init?.headers).get("Idempotency-Key"),
  );
  expect(keys[0]).toBeTruthy();
  expect(keys[1]).toBe(keys[0]);
  expect(keys[2]).not.toBe(keys[0]);
});
it("rejects an empty image before attempting a write", () => {
  expect(() =>
    imageUpload(
      "/api/my/products/1",
      new File([], "empty.png", { type: "image/png" }),
    ),
  ).toThrow();
});
