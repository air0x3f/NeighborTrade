import { reactive, watch } from "vue";
import { auth } from "./auth";
import { api, getSessionVersion } from "./api";
import type { Identity } from "./community";
export const people = reactive<Record<string, Identity>>({});
export const pending = reactive(new Set<string>());
let queue = new Set<string>(),
  epoch = 0;
watch(
  () => auth.user?.id,
  () => {
    epoch++;
    queue.clear();
    pending.clear();
    for (const k of Object.keys(people)) delete people[k];
  },
  { flush: "sync" },
);
export function updateIdentity(item: Identity) {
  if (!pending.has(item.userId)) people[item.userId] = item;
}
export function lookup(id: string) {
  if (!/^[1-9]\d*$/.test(id) || queue.has(id)) return;
  if (!queue.size) queueMicrotask(flush);
  queue.add(id);
}
async function flush() {
  const ids = Array.from(queue),
    session = getSessionVersion(),
    stamp = epoch;
  queue.clear();
  for (let i = 0; i < ids.length; i += 50) {
    if (session !== getSessionVersion()) return;
    const batch = ids.slice(i, i + 50);
    try {
      const rows = await api<Identity[]>(
        "/api/people/identities?ids=" + batch.join(","),
      );
      if (session !== getSessionVersion() || epoch !== stamp) return;
      for (const id of batch)
        if (!pending.has(id) && !rows.some((row) => row.userId === id))
          delete people[id];
      rows.forEach(updateIdentity);
    } catch {
      /* Keep the server-rendered nickname fallback. */
    }
  }
}
export function changed() {
  epoch++;
  window.dispatchEvent(new Event("nt-community"));
}
