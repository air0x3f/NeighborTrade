import type { Product } from "./models";

type SellerStats = Pick<
  Product,
  "sellerCompletedCount" | "sellerAverageRating" | "sellerPositiveRate"
>;

export function sellerTrust(
  stats: SellerStats,
  view: "card" | "detail",
): string {
  const {
    sellerCompletedCount: count,
    sellerAverageRating: average,
    sellerPositiveRate: rate,
  } = stats;
  if (
    !count ||
    !Number.isSafeInteger(count) ||
    count < 1 ||
    average == null ||
    !Number.isFinite(average) ||
    average < 1 ||
    average > 5 ||
    rate == null ||
    !Number.isInteger(rate) ||
    rate < 0 ||
    rate > 100
  )
    return "暂无成交评价";

  const sales =
    view === "detail"
      ? `已成交 ${count} 笔 · 平均 ${average.toFixed(1)}`
      : `${count} 笔成交`;
  return `${sales} · 好评率 ${rate}%`;
}
