export function deliveryLabel(mode?: string, unknown = false) {
  const label =
    mode === "MAIL"
      ? "仅自行邮寄"
      : mode === "MEET"
        ? "仅当面交接"
        : mode === "ANY" && !unknown
          ? "面交或邮寄"
          : "";
  return [label, !label || unknown ? "待双方确认" : ""]
    .filter(Boolean)
    .join(" · ");
}
export interface History<T> {
  content: T[];
  nextCursor?: string;
  total: number;
}
