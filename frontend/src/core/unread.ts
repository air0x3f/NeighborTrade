import { latestRequest } from "./latest";

export function unreadCounter(
  load: () => Promise<number>,
  update: (count: number) => void,
) {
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

// Only visible, authenticated inboxes own a timer. Repeated events never stack timers.
export function unreadPolling(sync: (enabled: boolean) => void) {
  let timer: ReturnType<typeof setInterval> | undefined;
  function stop() {
    clearInterval(timer);
    timer = undefined;
  }
  function refresh(enabled: boolean, hidden: boolean) {
    if (!enabled || hidden) {
      stop();
      if (!enabled) sync(false);
      return;
    }
    timer ??= setInterval(() => sync(true), 30_000);
    sync(true);
  }
  return { refresh, stop };
}
