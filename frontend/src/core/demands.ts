import { regionName } from "./regions";
import { yuan } from "./trading";
export interface Reply {
  delivery_mode?: string;
  id: string;
  product_id: string;
  title: string;
  price: number;
  state: string;
  note?: string;
  negotiable: boolean;
  responder: string;
  trade_version: number;
  validItem: boolean;
  linkedTrade?: string;
  tradeStatus?: string;
  proposal_id?: string;
  exchangeStatus?: string;
}
export interface Demand {
  id: string;
  title: string;
  categoryName: string;
  category_id: string;
  details: string;
  brand: string;
  model_name: string;
  quality: string;
  province: string;
  city: string;
  area_name: string;
  kind: string;
  delivery: string;
  budget_min?: number;
  budget_max?: number;
  quantity: number;
  offered_id?: string;
  offeredTitle?: string;
  coverId?: string;
  published: string;
  expires: string;
  owner_id: string;
  ownerName: string;
  reason?: string;
  revision: number;
  hasPhoto: boolean;
  state: string;
  visible: boolean;
  remaining: number;
  processing: number;
  completed: number;
  replies?: Reply[];
  replyCursor?: string;
  replyTotal?: number;
  reports?: { note: string; happened: string }[];
}
export interface Option {
  delivery_mode?: string;
  unknownMode?: boolean;
  id: string;
  title: string;
  price: number;
  sameQuality?: boolean;
  keywordMatch?: boolean;
  budgetMatch?: boolean;
  sameCategory?: boolean;
  sameCity?: boolean;
}
export const methods: Record<string, string> = {
  ANY: "均可",
  MAIL: "邮寄",
  MEET: "面交",
};
export function area(d: Demand) {
  return regionName([d.province, d.city, d.area_name]) || "不限地区";
}
export function budget(d: Demand) {
  return d.kind === "SWAP"
    ? "可换 · " + d.offeredTitle
    : (d.budget_min ? yuan(d.budget_min) + " 至 " : "预算上限 ") +
        yuan(d.budget_max);
}
export function matches(o: Option) {
  return (
    [
      o.unknownMode
        ? "交付方式待双方确认"
        : o.delivery_mode
          ? "✓ 交付方式相符"
          : "",
      o.sameCategory && "同分类",
      o.keywordMatch && "关键词相关",
      o.sameQuality && "成色相同",
      o.sameCity && "同城",
      o.budgetMatch && "预算内",
    ]
      .filter(Boolean)
      .join(" · ") || "其他可选商品"
  );
}
