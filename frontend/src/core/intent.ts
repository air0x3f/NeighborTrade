export function activeIntent(
  type: string,
  price: number | null | undefined,
  terms: string,
) {
  const amount = type === "GIFT" ? 0 : price;
  if (
    amount == null ||
    !Number.isFinite(amount) ||
    amount < 0 ||
    amount > 99999999.99
  )
    throw new Error("请输入有效的物品价格");
  const exchangeTerms = type === "EXCHANGE" ? terms.trim() : null;
  if (exchangeTerms === "" || (exchangeTerms && exchangeTerms.length > 2000))
    throw new Error("请填写 1–2000 字的交换条件");
  return { price: amount, intentType: type, exchangeTerms };
}
