import { marketSearch } from "./market";
export const topics: Record<string, string> = {
  显示器: "电脑办公",
  键盘: "电脑办公",
  鼠标: "电脑办公",
  电脑: "电脑办公",
  手机: "手机通讯",
  耳机: "数码电子",
  书籍: "图书",
  台灯: "家居生活",
  书桌: "家具",
  吉他: "乐器",
  电饭锅: "厨房用品",
  球拍: "运动户外",
  背包: "服饰鞋包",
};
export function itemName(text: string) {
  return Object.keys(topics).find((x) => text.includes(x)) || "";
}
export function mergeDraft(generated: string, original: string) {
  // Only ignore sentence separators. Keep numbers, qualifiers and defect wording intact.
  const sentences = (s: string) =>
    s
      .trim()
      .replace(/[，。；\n]+/g, "。")
      .replace(/。$/, "");
  if (!original.trim() || sentences(generated) === sentences(original))
    return generated;
  return generated + "\n本人补充：" + original;
}

export function compose(text: string, defects: string, style: string) {
  const lines = text
    .trim()
    .split(/[\n]+/)
    .map((x) => x.trim())
    .filter(Boolean);
  const note = defects.trim();
  if (note && !text.includes(note)) lines.push("已知缺陷：" + note);
  if (style === "精简") return [...new Set(lines)].join("；");
  if (style === "分段") return lines.map((x) => "• " + x).join("\n");
  return lines.map((x) => (/[。！？]$/.test(x) ? x : x + "。")).join("\n");
}
const ranges: Record<string, string> = {
  一: "1",
  三: "3",
  七: "7",
  三十: "30",
};
const groups: Record<string, Record<string, string>> = {
  deliveryMode: { 面交: "MEET", 自提: "MEET", 邮寄: "MAIL", 快递: "MAIL" },
  intentType: {
    赠送: "GIFT",
    免费: "GIFT",
    出售: "SALE",
    购买: "SALE",
    换物: "EXCHANGE",
    交换: "EXCHANGE",
  },
  conditionCode: {
    近全新: "LIKE_NEW",
    九成新: "LIKE_NEW",
    "9成新": "LIKE_NEW",
    全新: "NEW",
    良好: "GOOD",
  },
  sort: {
    价格从低到高: "price_asc",
    最便宜: "price_asc",
    价格从高到低: "price_desc",
    最新: "newest",
  },
};
export function interpret(input: string) {
  const raw: Record<string, string> = {},
    notes: string[] = [],
    errors: string[] = [];
  let s = input.trim().normalize("NFKC");
  function set(k: string, v: string) {
    if (raw[k] && raw[k] !== v) errors.push("同一条件出现多个值，请拆分查询");
    raw[k] = v;
  }
  if (/不(要|能|支持|含)|拒绝|排除|非全新/.test(s))
    errors.push("否定条件需要手动设置");
  s = s
    .replace(/本校|同城|附近/g, (x) => {
      notes.push(x + "需要手动选择地区或社区，未使用定位");
      return "";
    })
    .replace(/近(\d+|三十|[一二三四五六七八九十])天(?:发布)?/g, (x, n) => {
      const d = ranges[n] || n;
      if (["1", "3", "7", "30"].includes(d)) set("publishedDays", d);
      else notes.push("未应用：" + x);
      return "";
    });
  if (/\d\s*(万|千|美元|美金)|(?:^|[^0-9\s])\s*-\s*\d+元|^\s*-\d+/.test(s))
    errors.push("请用非负人民币元填写金额");
  function money(k: string, v: string) {
    if (!/^\d{1,8}(\.\d{1,2})?$/.test(v))
      errors.push("金额超出范围或小数超过两位");
    else set(k, String(Number(v)));
  }
  s = s
    .replace(/([\d.]+)\s*元?\s*[~至到-]\s*([\d.]+)\s*元?/g, (_, a, b) => {
      money("minPrice", a);
      money("maxPrice", b);
      return "";
    })
    .replace(
      /(至少|不低于|最多|不超过|低于|高于)?\s*([\d.]+)\s*元\s*(以内|以下|以上|起)?/g,
      (x, a, n, b) => {
        if (
          ((a === "至少" || a === "不低于" || a === "高于") &&
            (b === "以内" || b === "以下")) ||
          ((a === "最多" || a === "不超过" || a === "低于") &&
            (b === "以上" || b === "起"))
        )
          errors.push("金额方向冲突");
        if (!a && !b) {
          notes.push("未指定上下限，请确认金额");
          return "";
        }
        if (a === "低于" || a === "高于") notes.push("边界按包含该金额处理");
        money(/至少|不低于|高于|以上|起/.test(x) ? "minPrice" : "maxPrice", n);
        return "";
      },
    );
  if (Number(raw.minPrice) > Number(raw.maxPrice))
    errors.push("最低价不能高于最高价");
  for (const [k, map] of Object.entries(groups))
    for (const [term, v] of Object.entries(map))
      if (s.includes(term)) {
        set(k, v);
        s = s.replaceAll(term, "");
      }
  if (raw.intentType === "GIFT" && Number(raw.minPrice) > 0)
    errors.push("赠送不能要求正价");
  s = s.replace(/可以|支持|想要|我想找|我想换|求换|[的、,。;，\s]/g, "");
  if (s.length > 100) errors.push("关键词过长");
  if (s) raw.keyword = s;
  if (/包邮|保修|自取|附近|公里|小时/.test(s))
    notes.push("未支持的条件仅作为关键词保留，请核对");
  const allowed = marketSearch(raw).filters;
  const values = Object.fromEntries(
    Object.entries(allowed).filter(([k, v]) => raw[k] && v === raw[k]),
  );
  if (!Object.keys(values).length) errors.push("请补充物品名称或筛选条件");
  return { values, notes, errors };
}
export function swapDraft(input: string) {
  const number = input.match(/(\d+|[一二两三四五])件/);
  const count = number
    ? Number(number[1]) ||
      "一二三四五".indexOf(number[1]!.replace("两", "二")) + 1
    : 1;
  const { values, notes, errors } = interpret(
    input.replace(/^(?:.*?想换|求换|换取)/, "").replace(number?.[0] || "", ""),
  );
  if (!values.keyword || count < 1 || count > 5)
    errors.push("请填写想换的物品和 1 至 5 件的数量");
  if (
    values.minPrice ||
    values.maxPrice ||
    values.publishedDays ||
    values.sort ||
    values.intentType
  )
    notes.push("价格、排序、发布时间和交易类型不写入换物条件");
  return {
    notes,
    errors,
    draft: {
      keywords: values.keyword || "",
      mode: values.deliveryMode || "ANY",
      minimum: ["", "POOR", "FAIR", "GOOD", "LIKE_NEW", "NEW"].indexOf(
        values.conditionCode || "",
      ),
      count,
    },
  };
}

// Do not spread model output here. Even a legacy reply may include generated copy.
export function readPhotoAdvice(data: {
  category: string;
  observation: string;
  verify: string;
}) {
  const { category, observation, verify } = data;
  if (
    ![category, observation, verify].every(
      (s) => typeof s === "string" && s.trim(),
    )
  )
    return undefined;
  return { category, observation, verify };
}
