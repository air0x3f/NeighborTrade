import { reactive } from "vue";
import { api, getAccessToken, getSessionVersion, setAccessToken } from "./api";
import type { User } from "./models";
export const auth = reactive({ user: null as User | null, ready: false });
let boot: Promise<void> | null = null;
export async function bootstrap() {
  if (boot) return boot;
  boot = (async () => {
    if (getAccessToken()) {
      const version = getSessionVersion();
      try {
        const user = await api<User>("/api/auth/me");
        if (version === getSessionVersion()) auth.user = user;
      } catch {
        if (version === getSessionVersion()) auth.user = null;
      }
    }
    auth.ready = true;
  })();
  return boot;
}
export async function login(identifier: string, password: string) {
  const data = await api<{ accessToken: string; user: User }>(
    "/api/auth/login",
    "POST",
    { identifier, password },
  );
  setAccessToken(data.accessToken);
  auth.user = data.user;
  auth.ready = true;
  boot = Promise.resolve();
}
export function logout() {
  setAccessToken("");
  auth.user = null;
  auth.ready = true;
  boot = Promise.resolve();
}
export const hasRole = (...roles: string[]) =>
  !!auth.user?.roles.some((role) => roles.includes(role));
export function safeReturnPath(value: unknown): string {
  return typeof value === "string" &&
    value.startsWith("/") &&
    !value.startsWith("//") &&
    !value.includes("\\")
    ? value
    : "/";
}
