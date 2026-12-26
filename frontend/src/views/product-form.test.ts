import { it, expect, vi } from "vitest";
import ProductForm from "./ProductFormView.vue";

const api = vi.hoisted(() => vi.fn());
vi.mock("../core/api", () => ({ api }));
vi.mock("vue-router", () => ({
  useRoute: () => ({ params: {}, query: {} }),
  useRouter: () => ({ replace: vi.fn() }),
}));
vi.mock("element-plus", () => ({ ElMessage: { success: vi.fn() } }));
vi.mock("vue", async (load) => ({
  ...(await load<typeof import("vue")>()),
  onMounted: vi.fn(),
  useSSRContext: () => ({ modules: new Set<string>() }),
}));

it("blocks early, failed-load and concurrent product writes", async () => {
  const vm = (ProductForm as unknown as { setup: Function }).setup(
    {},
    { expose: vi.fn() },
  );
  Object.assign(vm.form, {
    title: "台灯",
    description: "完好",
    categoryId: "1002",
  });
  vm.area.value = ["310000", "310100", "310101"];
  await vm.save();
  expect(api).not.toHaveBeenCalled();
  api.mockRejectedValueOnce(new Error("offline"));
  await vm.initialize();
  await vm.save();
  expect(api).toHaveBeenCalledTimes(1);
  api.mockResolvedValueOnce([]);
  await vm.initialize();
  api.mockResolvedValueOnce({ id: "1" });
  await Promise.all([vm.save(), vm.save()]);
  expect(api.mock.calls.filter(([, method]) => method === "POST")).toHaveLength(
    1,
  );
});
