import { utcDate, date } from "./display";
import type { Arrangement } from "./models";

export function eventWindow(
  slot: Pick<Arrangement, "handoverAt" | "handoverEndAt">,
  now: number,
) {
  const start = utcDate(slot.handoverAt)?.getTime();
  if (start == null) return null;
  const end = slot.handoverEndAt
    ? utcDate(slot.handoverEndAt)?.getTime()
    : start + 30 * 60_000;
  if (end == null || end <= start) return null;
  const open = start - 15 * 60_000;
  const close = end + 48 * 3_600_000;
  const format = (time: number) => date(new Date(time).toISOString());
  if (now < open) return { action: null, text: format(open) + " 开放签到" };
  if (now < end)
    return { action: "CHECK_IN", text: "请在 " + format(end) + " 前签到" };
  if (now < close)
    return { action: "NO_SHOW", text: "未到场说明截止 " + format(close) };
  return { action: null, text: "本次交接的签到和说明时段均已结束" };
}
