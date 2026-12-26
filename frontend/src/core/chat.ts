import { ref, reactive } from "vue";
import {
  api,
  getAccessToken,
  getSessionVersion,
  parseResponse,
  ApiError,
  asId,
} from "./api";
export const base = "/api/chat";
export const online = ref("未连接");
export const counts = ref<Record<string, number>>({});
export interface Pref {
  audience: string;
  images: boolean;
  alerts: boolean;
  preview: boolean;
  sound: boolean;
  receipts: boolean;
  phrases: string[];
  version: number;
}
export interface Thread {
  id: string;
  peerId: string;
  name: string;
  latest: number;
  seen: number;
  unread: number;
  muted: number;
  pinned: number;
  hidden: number;
  summary: string;
  bumped: string;
  productId?: string;
  coverId?: string;
}
export interface Peer extends Thread {
  canSend: boolean;
  canImage: boolean;
  blocked: boolean;
  peerRead?: number;
  delivered: number;
  trades: { id: string; status: string; productId: string }[];
}
export interface Msg {
  dealId?: string;
  dealTurn?: number;
  demandId?: string;
  offerOriginal?: number;
  dealRevision?: number;
  dealTrade?: string;
  offerAmount?: number;
  offerState?: string;
  offerExpires?: string;
  offerAuthor?: string;
  offerTitle?: string;
  negotiable?: boolean;
  tradeVersion?: number;
  offerNote?: string;
  offerItems?: number;
  id: string;
  seq: number;
  authorId?: string;
  peerId?: string;
  body?: string;
  kind: string;
  quote?: number;
  quoted?: string;
  quotedById?: string;
  sent: string;
  recalled?: string;
  card?: string;
  productId?: string;
  tradeId?: string;
  coverId?: string;
  liveId?: string;
  currentPrice?: number;
  available?: number;
}
export type Job = {
  request: string;
  body?: string;
  quote?: number;
  productId?: string;
  tradeId?: string;
  card?: boolean;
  file?: File;
  error?: string;
  progress?: number;
};
export const drafts = reactive<Record<string, string>>({}),
  pending = reactive<Record<string, Job[]>>({});
export const myPrefs = ref<Pref>();
export const quick = [
  "你好，请问这个商品还在吗？",
  "可以便宜一点吗？",
  "商品有没有明显瑕疵？",
  "可以发几张细节图吗？",
  "大概使用了多久？",
  "可以在哪里自提？",
  "支持邮寄吗？",
  "可以交换其他物品吗？",
  "你好，商品还在。",
  "商品目前可以预约。",
  "可以当面检查商品。",
  "暂时不考虑降价。",
  "可以在约定地点交接。",
  "我稍后给你补充细节图片。",
  "商品情况已经在详情中说明。",
];
export function ordered(previous: Msg[], rows: Msg[]) {
  const by = new Map(previous.map((m) => [m.seq, m]));
  for (const m of rows)
    if (!by.get(m.seq)?.recalled || m.recalled) by.set(m.seq, m);
  return Array.from(by.values()).sort((a, b) => a.seq - b.seq);
}
export function moment(time: string, now = new Date()) {
  const d = new Date(/(Z|[+-]\d\d:\d\d)$/.test(time) ? time : time + "Z");
  const t = d.toLocaleTimeString("zh-CN", {
    hour: "2-digit",
    minute: "2-digit",
    hour12: false,
  });
  const y = new Date(now);
  y.setDate(y.getDate() - 1);
  return (
    (d.toDateString() === now.toDateString()
      ? "今天"
      : d.toDateString() === y.toDateString()
        ? "昨天"
        : d.toLocaleDateString("zh-CN")) +
    " " +
    t
  );
}
export function messageLabel(kind: string, code?: string): string | undefined {
  if (kind !== "SYSTEM")
    return kind === "IMAGE" ? "[图片]" : kind === "PRODUCT" ? "[商品]" : code;
  const swap = code?.match(/^(EXCHANGE_[A-Z_]+):(\d+):([1-5]):([1-5])$/);
  if (swap)
    return (
      messageLabel(kind, swap[1]) +
      " · " +
      swap[3] +
      " 换 " +
      swap[4] +
      " · 查看双方清单"
    );
  const names: Record<string, string> = {
    RESERVATION_CREATED: "买家已发起预约",
    RESERVATION_ACCEPTED: "卖家已接受预约",
    RESERVATION_REJECTED: "卖家拒绝预约",
    RESERVATION_WITHDRAWN: "买家撤回预约",
    RESERVATION_EXPIRED: "预约响应超时",
    RESERVATION_COMPLETED: "交易完成，双方可以评价",
    RESERVATION_COMPLETION_REQUESTED: "一方已确认完成",
    TRADE_ARRANGEMENT_PROPOSED: "已提交新的交接约定",
    TRADE_ARRANGEMENT_CONFIRMED: "双方已确认交接约定",
    TRADE_ARRANGEMENT_PARTY_CONFIRMED: "一方已确认交接约定",
    TRADE_ARRANGEMENT_NOTES_UPDATED: "交接备注已更新",
    EXCHANGE_OFFERED: "收到换物提案",
    EXCHANGE_EXPIRED: "换物提案已过期",
    EXCHANGE_WITHDRAWN: "换物提案已撤回",
    TRADE_ARRANGEMENT_REJECTED: "交接约定被拒绝",
    CANCELLATION_ESCALATED: "取消申请已进入平台审查",
    CANCELLATION_REMINDER_24H: "取消协商尚待处理",
    CANCELLATION_REMINDER_40H: "取消协商即将到期",
    EXCHANGE_ACCEPTED: "换物已接受",
    EXCHANGE_REJECTED: "换物已拒绝",
    CANCELLATION_REQUESTED: "已发起取消协商",
    CANCELLATION_APPROVED: "双方同意取消",
    CANCELLATION_REJECTED: "取消申请被拒绝",
    CANCELLATION_WITHDRAWN: "取消申请已撤回",
  };
  return (
    (code?.startsWith("BUNDLE_") ? "组合交易 · " : "") +
    (names[(code || "").replace(/^BUNDLE_/, "")] || "交易进度有变化")
  );
}
export const retryDelay = (n: number) => Math.min(30000, 1000 * 2 ** n);
export const validText = (s: string) =>
  !!s.replace(/[\s\p{Cf}]/gu, "") && Array.from(s).length <= 2000;
export function delivery(seq: number, p?: Peer) {
  return !p
    ? "已发送"
    : (p.peerRead ?? 0) >= seq
      ? "已读"
      : (p.delivered || 0) >= seq
        ? "已送达"
        : "已发送";
}
export function chatError(e: unknown) {
  if (e instanceof ApiError)
    return (
      (
        {
          CONFLICT: "状态已变化或操作已过期，请刷新后核对",
          FORBIDDEN: "当前暂时无法与对方私聊",
          RATE_LIMITED: "发送过于频繁，请稍后再试或等待对方回复",
          NOT_FOUND: "关联内容已失效，请重新选择",
          IDEMPOTENCY_CONFLICT: "相同请求内容不一致，请重新发送",
        } as Record<string, string>
      )[e.code] || e.message
    );
  return "操作未完成，请稍后重试";
}
export const risk = (s: string) =>
  /https?:\/\/|www\.|转账|定金|验证码|加微信|私下付款/i.test(s);

export function sendKey(
  e: Pick<KeyboardEvent, "key" | "shiftKey" | "isComposing" | "keyCode">,
) {
  return (
    e.key === "Enter" && !e.shiftKey && !e.isComposing && e.keyCode !== 229
  );
}
export const validPhoto = (file: Pick<File, "size" | "type">) =>
  file.size > 0 &&
  file.size <= 4194304 &&
  ["image/png", "image/jpeg"].includes(file.type);
export function shouldAlert(item: Thread, activePeer: string) {
  return !item.muted && item.unread > 0 && item.peerId !== activePeer;
}
export function connect(me: string | undefined) {
  const ver = getSessionVersion();
  const current = () => !stop && getSessionVersion() === ver;
  let connecting = false,
    stop = false,
    ws: WebSocket | undefined,
    retry = 0,
    timer = 0,
    heartbeat = 0,
    fallback = 0,
    clock = 0,
    flush = 0,
    last = "",
    deadline = 0;
  const seen = new Set<string>();
  async function alertThread(thread: string) {
    if (
      !myPrefs.value?.alerts ||
      !current() ||
      document.hidden ||
      !document.hasFocus()
    )
      return;
    try {
      // Never show cached preview consent when another device has disabled it.
      const permission = await api<Pref>(base + "/settings");
      if (!current() || !permission.alerts) return;
      const list = await api<Thread[]>(base + "/inbox?unread=true");
      if (!current() || !myPrefs.value?.alerts) return;
      const activePeer =
        location.pathname === "/chat"
          ? new URLSearchParams(location.search).get("peer") || ""
          : "";
      const item = list.find(
        (r) => r.id === thread && shouldAlert(r, activePeer),
      );
      if (item)
        window.dispatchEvent(
          new CustomEvent("nt-chat-alert", {
            detail:
              permission.preview && myPrefs.value.preview
                ? item.summary
                : "收到新的私聊消息",
          }),
        );
    } catch {
      /* Next inbox refresh remains authoritative. */
    }
  }
  function reload(type = "SYNC_REQUIRED", thread = "") {
    if (!current()) return;
    if (type === "MESSAGE_CREATED") last = thread;
    if (!flush)
      flush = window.setTimeout(() => {
        flush = 0;
        if (!current()) return;
        window.dispatchEvent(new CustomEvent("nt-chat", { detail: last }));
        if (last) void alertThread(last);
        last = "";
        window.dispatchEvent(new Event("nt-notice-read"));
      }, 100);
  }
  async function prefs() {
    try {
      const p = await api<Pref>(base + "/settings");
      if (current() && p.version >= (myPrefs.value?.version || 0))
        myPrefs.value = p;
    } catch {}
  }
  function again() {
    if (!current() || timer) return;
    online.value = "连接中断，正在重试";
    timer = window.setTimeout(() => {
      timer = 0;
      void start();
    }, retryDelay(retry++));
  }
  async function start() {
    if (
      !current() ||
      !me ||
      connecting ||
      ws?.readyState === 0 ||
      ws?.readyState === 1
    )
      return;
    connecting = true;
    try {
      const ticket = await api<string>(base + "/ticket", "POST");
      if (!current()) return;
      const bus = new WebSocket(
        (location.protocol === "https:" ? "wss://" : "ws://") +
          location.host +
          base +
          "/socket",
        ["nt.v1", ticket],
      );
      ws = bus;
      deadline = Date.now() + 15000;
      heartbeat = window.setInterval(() => {
        if (Date.now() > deadline) bus.close();
        else if (bus.readyState === 1) bus.send("ping");
      }, 12000);
      bus.onmessage = (e) => {
        if (!current()) return;
        deadline = Date.now() + 34000;
        const data = JSON.parse(e.data);
        if (data.type === "pong" || data.v !== 1) return;
        if (data.type === "CONNECTION_READY") {
          online.value = "实时在线";
          retry = 0;
          void prefs();
        }
        if (data.type === "NOTICES_CHANGED") {
          window.dispatchEvent(new Event("nt-notice-read"));
          return;
        }
        if (data.type === "PREFERENCES_CHANGED") void prefs();
        if (data.id) {
          if (seen.has(data.id)) return;
          seen.add(data.id);
          if (seen.size > 256) seen.delete(seen.values().next().value!);
        }
        reload(data.type, data.threadId);
      };
      bus.onclose = () => {
        clearInterval(heartbeat);
        again();
      };
      bus.onerror = () => bus.close();
    } catch (e) {
      if (e instanceof ApiError && e.status === 401) return;
      again();
    } finally {
      connecting = false;
    }
  }
  function resume() {
    if (current() && !document.hidden) {
      reload();
      if (!ws || ws.readyState === 3) {
        clearTimeout(timer);
        timer = 0;
        void start();
      }
    }
  }
  if (me) {
    window.addEventListener("online", resume);
    document.addEventListener("visibilitychange", resume);
    online.value = "正在连接";
    void prefs();
    void start();
    fallback = window.setInterval(() => {
      if (!document.hidden && online.value !== "实时在线") {
        reload();
        void prefs();
      }
    }, 8000);
    clock = window.setInterval(() => {
      if (!document.hidden) reload();
    }, 60000);
  }
  return () => {
    stop = true;
    window.removeEventListener("online", resume);
    document.removeEventListener("visibilitychange", resume);
    clearTimeout(timer);
    clearInterval(heartbeat);
    clearInterval(fallback);
    clearInterval(clock);
    clearTimeout(flush);
    ws?.close();
    online.value = "未连接";
    myPrefs.value = undefined;
    counts.value = {};
    for (const obj of [pending, drafts]) for (const key in obj) delete obj[key];
    for (const req of uploads.values()) req.abort();
    uploads.clear();
  };
}
const uploads = new Map<string, XMLHttpRequest>();
export function cancel(key: string) {
  uploads.get(key)?.abort();
}
export function upload(peer: string, j: Job) {
  return new Promise((resolve, reject) => {
    const data = new FormData(),
      xhr = new XMLHttpRequest();
    for (const key of ["request", "productId", "tradeId", "quote"] as const)
      if (j[key]) data.set(key, String(j[key]));
    data.set("file", j.file!);
    xhr.open("POST", base + "/peers/" + asId(peer) + "/images");
    xhr.setRequestHeader("Authorization", "Bearer " + getAccessToken());
    xhr.timeout = 45000;
    uploads.set(j.request, xhr);
    xhr.upload.onprogress = (e) => {
      if (e.lengthComputable)
        j.progress = Math.round((e.loaded * 100) / e.total);
    };
    xhr.onloadend = () => uploads.delete(j.request);
    xhr.onload = () => {
      try {
        const r = parseResponse(xhr.responseText) as {
          code: string;
          data: unknown;
        };
        if (r.code === "OK") resolve(r.data);
        else reject(new ApiError(r.code, xhr.status));
      } catch {
        reject(new Error());
      }
    };
    xhr.onerror = xhr.ontimeout = xhr.onabort = () => reject(new Error());
    xhr.send(data);
  });
}
