import { api, query } from "./api";
import type { Product } from "./models";
export interface Counter {
  productId: string;
  sellerId: string;
  displayName: string;
  views: number;
  favorites: number;
  favorite: boolean;
  alert: boolean;
}
export type SavedItem = Pick<
  Product,
  | "title"
  | "price"
  | "conditionCode"
  | "intentType"
  | "locationText"
  | "coverImageUrl"
> & {
  productId: string;
  status: string;
  savedAt: string;
  favorite: boolean;
  alert: boolean;
};
export const statuses: Record<string, string> = {
  FREE: "可预约",
  RESERVED: "已预约",
  SOLD: "已售出",
  DELISTED: "已下架",
  INVALID: "已失效",
};
export function available(item: SavedItem) {
  return ["FREE", "RESERVED"].includes(item.status);
}
export function groupDate(value: string, now = new Date()) {
  const day = (d: Date) => Date.UTC(d.getFullYear(), d.getMonth(), d.getDate());
  const delta = day(now) - day(new Date(value));
  return delta === 0 ? "今天" : delta === 86400000 ? "昨天" : "更早";
}
export function counterIndex(items: Counter[]) {
  return Object.fromEntries(items.map((c) => [c.productId, c]));
}
export async function counters(ids: string[]) {
  if (!ids.length) return {};
  return counterIndex(
    await api<Counter[]>(
      "/api/products/engagement" + query({ ids: ids.join(",") }),
    ),
  );
}
export function removeItems(
  kind: "favorites" | "footprints",
  productIds: string[],
) {
  return api("/api/my/" + kind + "/remove", "POST", {
    productIds: [...new Set(productIds)],
  });
}
export async function changeFavorite(id: string, saved: boolean) {
  if (saved) {
    await removeItems("favorites", [id]);
    return false;
  }
  return (await api<Counter>("/api/my/favorites/" + id, "PUT")).favorite;
}
export const setAlert = (id: string, enabled: boolean) =>
  api("/api/my/favorites/" + id + "/alert", "PUT", { enabled });
export function recordVisit(id: string, loggedIn: boolean) {
  let key = "";
  if (!loggedIn) {
    key = localStorage.getItem("nt_guest_view") || crypto.randomUUID();
    localStorage.setItem("nt_guest_view", key);
  }
  return api<Counter>(
    "/api/products/" + id + "/views",
    "POST",
    undefined,
    loggedIn ? undefined : { "X-Visit-Key": key },
  );
}
export function publicLink(origin: string, id: string) {
  if (!/^[1-9]\d*$/.test(id)) throw Error("无效商品");
  return new URL("/products/" + id, origin).href;
}
export function noticeProduct(n: {
  notificationType: string;
  businessType: string;
  businessId: string | null;
}) {
  return n.notificationType === "PRODUCT_PRICE_DROP" &&
    n.businessType === "PRODUCT" &&
    n.businessId
    ? "/products/" + n.businessId
    : null;
}
export function validPriceRange(min: string, max: string) {
  const cents = (s: string) => {
    const [a, b = ""] = s.split(".");
    return BigInt(a + (b + "00").slice(0, 2));
  };
  return (
    [min, max].every((v) => !v || /^\d{1,8}(\.\d{1,2})?$/.test(v)) &&
    (!min || !max || cents(min) <= cents(max))
  );
}
export function guestSearches(list: string[], raw: string) {
  const term = raw.trim().replace(/\s+/g, " ");
  if (!term || term.length > 100 || !/[\p{L}\p{N}]/u.test(term)) return list;
  return [
    term,
    ...list.filter((s) => s.toLowerCase() !== term.toLowerCase()),
  ].slice(0, 20);
}
export function debounceLatest<T>(
  fetcher: (term: string) => Promise<T[]>,
  show: (rows: T[]) => void,
) {
  let serial = 0,
    timer: ReturnType<typeof setTimeout> | undefined;
  return (term: string) => {
    clearTimeout(timer);
    const current = ++serial;
    show([]);
    if (term.trim())
      timer = setTimeout(async () => {
        try {
          const result = await fetcher(term.trim());
          if (current === serial) show(result);
        } catch {
          if (current === serial) show([]);
        }
      }, 250);
  };
}
