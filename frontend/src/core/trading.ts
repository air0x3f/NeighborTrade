import { onMounted, onBeforeUnmount, ref } from "vue";
export const terms: Record<string, string> = {
  ACTIVE: "协商中",
  PENDING: "待回应",
  ACCEPTED: "已达成",
  REJECTED: "已拒绝",
  WITHDRAWN: "已撤回",
  CLOSED: "已结束",
  EXPIRED: "已过期",
  COUNTERED: "已被还价替代",
  INVALIDATED: "已失效",
  COMPLETED: "已完成",
  CANCELLED: "已取消",
  CANCEL_PENDING: "取消处理中",
  PLATFORM_REVIEW: "平台审查",
  FORCE_TERMINATED: "已终止",
  PUBLISHED: "公开中",
  PAUSED: "暂停",
  DRAFT: "草稿",
  PENDING_REVIEW: "待审核",
  FULFILLED: "已满足",
  SENT: "已响应",
  LINKED: "已转交易",
};
export function cents(value: unknown): bigint | null {
  const found = /^(\d{1,10})(?:\.(\d{1,2}))?$/.exec(String(value).trim());
  return found
    ? BigInt(found[1]!) * 100n + BigInt((found[2] || "").padEnd(2, "0"))
    : null;
}
export function format(n: bigint) {
  return (
    (n < 0n ? "-" : "") +
    (n < 0n ? -n : n) / 100n +
    "." +
    String((n < 0n ? -n : n) % 100n).padStart(2, "0")
  );
}
export function yuan(value: unknown) {
  const n = cents(value);
  return n === null ? "—" : "¥" + format(n);
}
export function discount(value: bigint, rate: number) {
  return format((value * BigInt(rate) + 50n) / 100n);
}
export function remaining(when: string, now: number) {
  const ms =
    Date.parse(
      /Z|[+-]\d\d:\d\d$/.test(when) ? when : when.replace(" ", "T") + "Z",
    ) - now;
  if (!(ms > 0)) return "已到期";
  const s = Math.ceil(ms / 1000);
  return [Math.floor(s / 3600), Math.floor(s / 60) % 60, s % 60]
    .map((x) => String(x).padStart(2, "0"))
    .join(":");
}
export function stamp(when?: string) {
  return when
    ? new Date(
        /Z|[+-]\d\d:\d\d$/.test(when) ? when : when.replace(" ", "T") + "Z",
      ).toLocaleString("zh-CN", { hour12: false })
    : "—";
}
export function useTrading(sync?: () => void) {
  const now = ref(Date.now());
  let task = 0,
    latest = 0;
  function update() {
    clearTimeout(latest);
    latest = window.setTimeout(() => sync?.(), 260);
  }
  onMounted(() => {
    task = window.setInterval(() => {
      now.value = Date.now();
      if (sync && !document.hidden && Math.floor(now.value / 1000) % 20 === 0)
        update();
    }, 1000);
    if (sync) window.addEventListener("nt-chat", update);
  });
  onBeforeUnmount(() => {
    clearTimeout(latest);
    clearInterval(task);
    window.removeEventListener("nt-chat", update);
  });
  return now;
}
export interface Part {
  id: string;
  title: string;
  price: number;
  tradeVersion: number;
  negotiable?: boolean;
  bundleOffer?: boolean;
  coverImageUrl?: string;
}
export interface Round {
  turn: number;
  author: string;
  amount: number;
  state: string;
  note?: string;
  sent: string;
  expires: string;
}
export interface Deal {
  id: string;
  buyer: string;
  seller: string;
  buyerName: string;
  sellerName: string;
  productId: string;
  coverId?: string;
  title: string;
  original: number;
  latest: number;
  turn: number;
  recipient: string;
  state: string;
  revision: number;
  trade_id?: string;
  tradeState?: string;
  actionable: boolean;
  created: string;
  changed: string;
  expires: string;
  reason?: string;
  rounds?: Round[];
  items?: {
    delivery_mode?: string;
    product_id: string;
    title: string;
    price: number;
    final_price?: number;
  }[];
}
export function canAct(d: Deal, me: string, now: number) {
  return (
    !!d.actionable &&
    d.state === "ACTIVE" &&
    remaining(d.expires, now) !== "已到期" &&
    (d.buyer === me || d.seller === me)
  );
}
export function validOffer(n: bigint | null, original: bigint, d?: Deal) {
  if (n === null || n <= 0n || n >= original) return false;
  if (!d) return true;
  const last = cents(d.latest)!;
  const prior = d.rounds?.at(-2)?.amount;
  if (d.turn >= 10) return false;
  return d.recipient === d.buyer
    ? n < last && n > (cents(prior) ?? 0n)
    : n > last && n < (cents(prior) ?? original);
}
export const picture = (product: string, id?: string) =>
  id ? "/api/products/" + product + "/images/" + id : undefined;
