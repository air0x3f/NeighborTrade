export function validSet(a: string[], b: string[]) {
  return (
    a.length >= 1 &&
    a.length <= 5 &&
    b.length >= 1 &&
    b.length <= 5 &&
    new Set([...a, ...b]).size === a.length + b.length
  );
}
export function filterCards<T extends { mutual: boolean; saved: boolean }>(
  cards: T[],
  tab: string,
) {
  return cards.filter(
    (c) =>
      tab === "all" ||
      (tab === "both" ? c.mutual : tab === "one" ? !c.mutual : c.saved),
  );
}
