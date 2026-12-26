type Item = { id: string; price: number };

export function bundleSummary(
  main: Item | null,
  choices: Item[],
  selected: string[],
) {
  if (!main || !selected.length || selected.length > 4) return null;
  const ids = new Set([main.id, ...selected]);
  if (ids.size !== selected.length + 1) return null;
  const products = [main, ...choices.filter((p) => selected.includes(p.id))];
  if (
    products.length !== ids.size ||
    new Set(products.map((p) => p.id)).size !== ids.size
  )
    return null;
  const cents = products.reduce((sum, p) => sum + Math.round(p.price * 100), 0);
  return { ids: [...ids].sort(), price: cents / 100 };
}
