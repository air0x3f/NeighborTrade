import { expect, it } from "vitest";
import { createSSRApp, h } from "vue";
import { renderToString } from "vue/server-renderer";
import IntentHelp from "../components/IntentHelp.vue";
import ListingHelp from "../components/ListingHelp.vue";
import ElementPlus from "element-plus";
it.each([true, false])("route context swap=%s", async (swap) => {
  const html = await renderToString(
    createSSRApp({ render: () => h(IntentHelp, { swap }) }).use(ElementPlus),
  );
  expect(html).toContain(swap ? "一句话整理换物条件" : "自然语言搜索");
  expect(html).not.toContain("填入意愿草稿");
});
it("a gift should never be priced", async () => {
  const form = {
    title: "台灯",
    description: "掉漆",
    defects: "掉漆",
    categoryId: "",
    conditionCode: "GOOD",
    price: 0,
    intentType: "GIFT",
  };
  const html = await renderToString(
    createSSRApp({
      render: () => h(ListingHelp, { form, categories: [], busy: false }),
    }).use(ElementPlus),
  );
  expect(html).not.toContain("查看挂牌参考");
  expect(html).toContain("生成建议");
  expect(form.price).toBe(0);
});
