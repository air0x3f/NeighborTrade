import { utcDate } from "./display";

export function offerTimer(until: string | null, now: number) {
  const end = utcDate(until)?.getTime();
  if (end == null) return { open: false, text: "截止时间不可用，请刷新" };
  const remaining = Math.ceil((end - now) / 1000);
  if (remaining <= 0)
    return { open: false, text: "确认时间已到，请刷新核对排队状态" };
  return {
    open: true,
    text:
      "还剩 " +
      Math.floor(remaining / 60) +
      " 分 " +
      String(remaining % 60).padStart(2, "0") +
      " 秒",
  };
}
