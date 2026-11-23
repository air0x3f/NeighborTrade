import { api } from "./api";
import type { Page, Product } from "./models";

// The product API limits a page to 50. Keep older listed items selectable too.
export async function ownedProducts(): Promise<Product[]> {
  const first = await api<Page<Product>>("/api/my/products?page=0&size=50");
  const products = [...first.content];
  for (let page = 1; page < first.totalPages; page++) {
    const next = await api<Page<Product>>(
      `/api/my/products?page=${page}&size=50`,
    );
    products.push(...next.content);
  }
  return products;
}
