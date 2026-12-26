export const privacyLabels = {
  search: "保存账号搜索记录",
  footprints: "保存浏览足迹",
  preview: "消息预览",
  receipts: "发送已读回执",
  ai: "允许逐次确认 AI 出站",
};
export type Privacy = Record<keyof typeof privacyLabels, boolean> & {
  version: number;
};
export function privacyFrom(row: Record<string, unknown>): Privacy {
  function enabled(value: unknown) {
    return value === true || value === 1 || value === "1";
  }
  return {
    search: enabled(row.search),
    footprints: enabled(row.footprints),
    preview: enabled(row.preview),
    receipts: enabled(row.receipts),
    ai: enabled(row.ai),
    version: Number(row.version),
  };
}
export function reviewActions(
  state: string,
  queue: boolean,
  previous: boolean,
  live: boolean,
) {
  if (!live) return [];
  if (!queue) return state === "WARNED" ? ["APPEALED"] : [];
  if (state === "OPEN") return ["WARNED", "REVERSED"];
  return state === "APPEALED" && !previous ? ["REVERSED", "UPHELD"] : [];
}
