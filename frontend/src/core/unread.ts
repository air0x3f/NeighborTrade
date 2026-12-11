import { latestRequest } from "./latest";

export function unreadCounter(load: () => Promise<number>, update: (count: number) => void) {
  const begin = latestRequest();
  return async (enabled: boolean) => {
    const current = begin();
    if (!enabled) {
      update(0);
      return;
    }
    try {
      const total = await load();
      if (current()) update(total);
    } catch {
      // An unavailable server is not proof that the inbox is empty.
    }
  };
}
