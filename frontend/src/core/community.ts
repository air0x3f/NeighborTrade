import { asId } from "./api";
export const root = "/api/my/community";
export const profileLink = (origin: string, id: string) =>
  new URL("/people/" + asId(id), origin).href;
export const portrait = (uid: string, version: string, small = true) =>
  "/api/people/" + asId(uid) + "/avatar/" + asId(version) + "?small=" + small;
export interface Relation {
  following: boolean;
  fan: boolean;
  alerts: boolean;
}
export function followLabel(r: Relation) {
  return r.following
    ? r.fan
      ? "互相关注"
      : "已关注"
    : r.fan
      ? "回关"
      : "关注";
}
export interface Identity {
  userId: string;
  displayName: string;
  avatarId: string | null;
  signature?: string;
  listed: number;
  latest: string | null;
  relation: Relation;
  badges: string[];
}
export interface Member {
  user: Identity;
  followedAt: string;
}
export interface Profile {
  user: Identity;
  joinedAt: string;
  bio?: string;
  city?: string;
  interests?: string[];
  followingCount?: number;
  fanCount?: number;
  showFollowing: boolean;
  showFans: boolean;
}
export const toggles = {
  showBio: "公开个人简介",
  showCity: "公开所在城市",
  showSignature: "公开个性签名",
  showInterests: "公开兴趣分类",
  showFollowingCount: "公开关注数量",
  showFanCount: "公开粉丝数量",
  showFollowing: "公开关注明细",
  showFans: "公开粉丝明细",
  notifyFans: "新增粉丝通知",
  notifyItems: "关注卖家上新通知",
  anonymousReviews: "评价默认匿名",
  publicReviews: "评价正文默认公开",
};
export type Settings = Record<keyof typeof toggles, boolean> & {
  displayName: string;
  bio: string;
  signature: string;
  province: string;
  city: string;
  area: string;
  interests: string[];
  preference: string;
};
export interface Mine {
  settings: Settings;
  favorites: number;
  unread: number;
  followingCount: number;
  fanCount: number;
  avatarId: string | null;
}
export const intents: Record<string, string> = {
  ALL: "全部意向",
  SALE: "出售",
  GIFT: "赠送",
  EXCHANGE: "交换",
};
export const dims = {
  accuracy: "描述准确度",
  conditionMatch: "成色符合度",
  communication: "沟通态度",
  punctuality: "交接守时",
  fulfillment: "履约表现",
};
export type Dimension = keyof typeof dims;
export const tags: Record<string, string> = {
  ACCURATE: "描述准确",
  FAST: "回复及时",
  FRIENDLY: "沟通友好",
  PUNCTUAL: "准时交接",
  PACKED: "包装仔细",
  CLEAN: "商品干净",
  SMOOTH: "交易爽快",
  TRUST: "值得信赖",
  SWAP: "换物愉快",
  SLOW: "回复偏慢",
  DELAY: "交接延迟",
  DETAIL: "细节待补充",
};
export type Scores = Partial<Record<Dimension, number>>;
interface Note {
  body: string;
  createdAt: string;
}
export type Detail = Scores & {
  rating: number;
  content?: string;
  createdAt: string;
  tags: string[];
  reply?: Note;
  addendum?: Note;
};
export interface Published {
  authorId?: string;
  tradeType: string;
  role: string;
  detail: Detail;
}
export interface PrivateReview {
  id: string;
  anonymous: boolean;
  publicBody: boolean;
  hidden: boolean;
  canReply: boolean;
  canAdd: boolean;
  detail: Detail | null;
}
export interface Trade {
  reservationId: string;
  partnerId: string;
  title: string;
  tradeType: string;
  buyer: boolean;
  mail: boolean;
  dueAt: string | null;
  unlockedAt: string | null;
  canWrite: boolean;
  waiting: boolean;
  sent?: PrivateReview;
  received?: PrivateReview;
}
export function dimensions(buyer: boolean, tradeType: string, mail: boolean) {
  return (Object.keys(dims) as Dimension[]).filter(
    (key) =>
      key === "communication" ||
      (key === "punctuality"
        ? !mail
        : key === "fulfillment"
          ? !buyer && tradeType !== "EXCHANGE"
          : buyer || tradeType === "EXCHANGE"),
  );
}
export function remaining(due: string, now: number) {
  const delta = Date.parse(due) - now;
  if (!Number.isFinite(delta)) return "";
  if (delta <= 0) return "已截止，等待系统更新";
  const minutes = Math.ceil(delta / 60000);
  return (
    "剩余 " +
    Math.floor(minutes / 1440) +
    " 天 " +
    Math.floor((minutes % 1440) / 60) +
    " 小时 " +
    (minutes % 60) +
    " 分钟"
  );
}
export function progress(row: Trade) {
  if (row.unlockedAt)
    return row.sent && row.received ? "双方已解锁" : "评价期已结束";
  if (!row.dueAt) return row.canWrite ? "历史交易 · 待评价" : "历史交易";
  if (row.canWrite) return "待评价";
  return row.sent ? "等待解锁" : "评价期已结束";
}
export const reviewTabs = {
  PENDING: "待评价",
  SENT: "已发出",
  RECEIVED: "收到的评价",
  WAITING: "等待解锁",
  ADDABLE: "可追加",
  ADDED: "已追加",
  ALL: "全部交易",
};
export function cropBox(
  width: number,
  height: number,
  zoom: number,
  x: number,
  y: number,
) {
  const size = Math.min(width, height) / Math.min(4, Math.max(1, zoom));
  const offset = (v: number) => (Math.max(-100, Math.min(100, v)) + 100) / 200;
  return {
    size,
    left: (width - size) * offset(x),
    top: (height - size) * offset(y),
  };
}
export function restoredPage(value: unknown) {
  const n = Number(value);
  return Number.isInteger(n) && n >= 1 && n <= 100001 ? n : 1;
}
export function shareText(name: string, count: number) {
  return name + "的闲置主页 · " + count + " 件在售";
}
