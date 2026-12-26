import { utcDate } from "./display";
import { asId } from "./api";

interface Appointment {
  id: string;
  handoverAt: string;
  handoverEndAt: string;
}

function stamp(d: Date) {
  return d
    .toISOString()
    .replace(/[-:]/g, "")
    .replace(/\.\d{3}/, "");
}

// Calendar providers may sync files to another device. Omit addresses and names.
export function handoverCalendar(slot: Appointment, now = new Date()) {
  const start = utcDate(slot.handoverAt);
  const end = utcDate(slot.handoverEndAt);
  if (!start || !end || end <= start)
    throw new Error("交接起止时间无效，请刷新日程");
  return [
    "BEGIN:VCALENDAR",
    "VERSION:2.0",
    "PRODID:-//NeighborTrade//Handover//ZH",
    "BEGIN:VEVENT",
    "UID:handover-" + asId(slot.id) + "@neighbortrade.invalid",
    "DTSTAMP:" + stamp(now),
    "DTSTART:" + stamp(start),
    "DTEND:" + stamp(end),
    "SUMMARY:邻里易物 · 线下交接",
    "CLASS:PRIVATE",
    "BEGIN:VALARM",
    "TRIGGER:-PT15M",
    "ACTION:DISPLAY",
    "DESCRIPTION:请在邻里易物核对交接安排",
    "END:VALARM",
    "END:VEVENT",
    "END:VCALENDAR",
    "",
  ].join("\r\n");
}
