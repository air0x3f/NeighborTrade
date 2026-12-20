import { conditions } from "./display";
import { marketRegion } from "./regions";

export function marketSearch(q: Record<string, unknown>) {
  const text = (key: string) => (typeof q[key] === "string" ? q[key] : "");
  const pick = (key: string, options: string[], fallback = "") =>
    options.includes(text(key)) ? text(key) : fallback;
  const region = marketRegion([text("provinceCode"), text("cityCode")]);
  const id = text("categoryId");
  return {
    page: /^[1-9]\d{0,4}$/.test(text("page")) ? Number(q.page) : 1,
    area: [region.provinceCode, region.cityCode].filter(
      (c): c is string => !!c,
    ),
    filters: {
      keyword: text("keyword").trim().slice(0, 100),
      minPrice: text("minPrice"),
      maxPrice: text("maxPrice"),
      publishedDays: pick("publishedDays", ["1", "3", "7", "30"]),
      categoryId:
        /^[1-9]\d{0,18}$/.test(id) &&
        BigInt(id) <= BigInt("9223372036854775807")
          ? id
          : "",
      deliveryMode: pick("deliveryMode", ["MEET", "MAIL", "ANY"]),
      negotiable: pick("negotiable", ["true"]),
      intentType: pick("intentType", ["SALE", "GIFT", "EXCHANGE"]),
      availability: pick("availability", ["FREE", "RESERVED", "ALL"], "FREE"),
      sort: pick(
        "sort",
        ["newest", "oldest", "price_asc", "price_desc"],
        "newest",
      ),
      conditionCode: pick("conditionCode", Object.keys(conditions)),
    },
  };
}
