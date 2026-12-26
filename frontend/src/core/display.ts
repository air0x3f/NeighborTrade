export const conditions: Record<string, string> = {
  NEW: "全新",
  LIKE_NEW: "近全新",
  GOOD: "良好",
  FAIR: "正常使用痕迹",
  POOR: "明显使用痕迹",
};
export const statuses: Record<string, string> = {
  PENDING: "待处理",
  ACCEPTED: "已接受",
  CANCEL_PENDING: "取消协商中",
  PLATFORM_REVIEW: "平台审查中",
  REJECTED: "已拒绝",
  EXPIRED: "已过期",
  CANCELLED: "已取消",
  COMPLETED: "已完成",
  FORCE_TERMINATED: "已终止",
  APPROVED: "已通过",
  DRAFT: "草稿",
  LISTED: "已上架",
  DELISTED: "已下架",
  SOLD: "已售出",
  FREE: "可预约",
  RESERVED: "已预约",
  PENDING_CONFIRMATION: "待双方确认",
  CONFIRMED: "已生效",
  SUPERSEDED: "已被替代",
  WITHDRAWN: "已撤回",
  SENT: "已发送",
  FAILED: "未送达",
  RUNNING: "执行中",
  SUCCEEDED: "已完成",
  DEAD: "已停止重试",
  OFFERED: "待对方处理",
  OPEN: "已立案",
  UNDER_REVIEW: "审查中",
  WAITING_EVIDENCE: "等待双方材料",
  DECIDED: "已作出责任决定",
  APPEALED: "申诉处理中",
  CLOSED: "已结案",
  SUBMITTED: "已提交",
  IN_PROGRESS: "处理中",
  ACTIVE: "生效中",
  PENDING_APPROVAL: "待独立复核",
  PROPOSED: "已提议",
  PAUSED: "已暂停",
  REVOKED: "已撤销",
  OVERDUE: "已超期，待人工处理",
  INVESTIGATING: "人工调查中",
  DISMISSED: "不成立",
  SUSPENDED: "暂时受限",
  BANNED: "永久受限",
  DEACTIVATED: "已停用",
};
export function money(value: unknown) {
  return new Intl.NumberFormat("zh-CN", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(Number(value || 0));
}
export function utcDate(value: string | null | undefined): Date | null {
  if (!value) return null;
  const text = /Z$|[+-]\d\d:\d\d$/.test(value) ? value : value + "Z";
  const d = new Date(text);
  return Number.isNaN(d.getTime()) ? null : d;
}

export function date(value: string | null | undefined) {
  return utcDate(value)?.toLocaleString("zh-CN", { hour12: false }) ?? "—";
}
export const errorText = (error: unknown) =>
  error instanceof Error ? error.message : "操作未完成，请稍后重试";
export function passwordIssue(password: string): string {
  const length = [...password].length;
  if (
    length < 8 ||
    length > 64 ||
    new TextEncoder().encode(password).length > 72
  )
    return "密码需8—64个字符，UTF-8编码不超过72字节";
  return "";
}

export const intentLabel = (type: string) =>
  (
    ({ SALE: "出售", GIFT: "赠送", EXCHANGE: "交换" }) as Record<string, string>
  )[type] || type;

export function tradePrice(price: number, intent?: string) {
  if (intent === "GIFT") return "免费赠送";
  if (intent === "EXCHANGE")
    return price > 0 ? "换物 · 参考 ¥" + money(price) : "以物换物";
  return "¥" + money(price);
}
