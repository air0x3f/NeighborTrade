import { it, expect, vi } from "vitest";
import { createSSRApp } from "vue";
import { renderToString } from "vue/server-renderer";
import { auth } from "./auth";
import { windowDays } from "./operations";
import OperationsView from "../views/OperationsView.vue";
vi.mock("vue-router", async (original) => {
  const real = await original<typeof import("vue-router")>();
  return {
    ...real,
    createWebHistory: real.createMemoryHistory,
    useRoute: () => ({ path: "/operations", query: {} }),
    useRouter: () => ({}),
  };
});
it("computes Shanghai windows across New Year", () => {
  expect(windowDays(7, Date.parse("2026-12-31T16:00Z"))).toEqual({
    start: "2026-12-26",
    end: "2027-01-01",
  });
});
it("keeps reporter and staff routes separate", async () => {
  const { router } = await import("./router");
  expect(router.resolve("/operations").meta.roles).toEqual([
    "ADMIN",
    "AUDITOR",
    "OPERATOR",
  ]);
  expect(router.resolve("/my/reports").meta.roles).toEqual(["USER"]);
});
it.each([
  ["OPERATOR", "数据概览", "导出 CSV"],
  ["ADMIN", "导出 CSV", "我的举报"],
  ["AUDITOR", "审核待办", "数据概览"],
])("limits %s controls", async (role, visible, hidden) => {
  auth.user = { roles: [role] } as any;
  try {
    const app = createSSRApp(OperationsView);
    app.component("ElButton", { render: () => null });
    const html = await renderToString(app);
    expect(html).toContain(visible);
    expect(html).not.toContain(hidden);
  } finally {
    auth.user = null;
  }
});
