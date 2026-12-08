import { api, getSessionVersion } from "./api";
import type { Notice } from "./models";

export async function readPage(items: Notice[]) {
  const session = getSessionVersion();
  const unread = items.filter((n) => !n.readAt && n.deliveryStatus === "SENT");
  let saved = 0;
  // Bound the pressure on the API and stop on the first error or account change.
  for (const item of unread) {
    if (session !== getSessionVersion()) break;
    await api("/api/my/notifications/" + item.id + "/read", "POST");
    item.readAt = new Date().toISOString();
    saved++;
  }
  return saved;
}
