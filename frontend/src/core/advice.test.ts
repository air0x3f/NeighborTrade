import { describe, it, expect } from "vitest";
import {
  topics,
  interpret,
  itemName,
  compose,
  mergeDraft,
  readPhotoAdvice,
  swapDraft,
} from "./advice";
import { marketSearch } from "./market";
const cases = {
  calibration: [
    ["键盘", "电脑办公"],
    ["手机", "手机通讯"],
    ["台灯", "家居生活"],
    ["书籍", "图书"],
    ["耳机", "数码电子"],
    ["鼠标", "电脑办公"],
  ],
  holdout: [
    ["蓝牙背包", "服饰鞋包"],
    ["六弦吉他", "乐器"],
    ["羽毛球拍", "运动户外"],
    ["实木书桌", "家具"],
    ["曲面显示器", "电脑办公"],
    ["小电饭锅", "厨房用品"],
    ["平板电脑", "电脑办公"],
  ],
};
const queries = [
  [
    "本校 200 元以内、近七天发布、可以面交的九成新显示器",
    {
      keyword: "显示器",
      maxPrice: "200",
      publishedDays: "7",
      deliveryMode: "MEET",
      conditionCode: "LIKE_NEW",
    },
  ],
  ["80至150元键盘", { minPrice: "80", maxPrice: "150", keyword: "键盘" }],
  ["至少50元的耳机", { minPrice: "50", keyword: "耳机" }],
  ["同城免费台灯", { intentType: "GIFT", keyword: "台灯" }],
  [
    "近3天邮寄的书籍",
    { publishedDays: "3", deliveryMode: "MAIL", keyword: "书籍" },
  ],
  ["最新出售的球拍", { sort: "newest", intentType: "SALE", keyword: "球拍" }],
  ["价格从低到高的手机", { sort: "price_asc", keyword: "手机" }],
  [
    "300元以上交换的吉他",
    { minPrice: "300", intentType: "EXCHANGE", keyword: "吉他" },
  ],
] as const;
describe("R16.1 independent labels", () => {
  for (const [name, pairs] of Object.entries(cases))
    it(name, () => {
      for (const [x, c] of pairs) {
        expect(topics[itemName(x)]).toBe(c);
        const text = x + " 2 件 80 元 换物";
        for (const style of ["润色", "精简", "分段"]) {
          const draft = compose(text, "边缘缺口", style);
          expect(draft).toContain(text);
          expect(draft).toContain("边缘缺口");
        }
      }
    });
  it.each(queries)("%s", (input, expected) => {
    const result = interpret(input);
    expect(result.errors).toEqual([]);
    expect(result.values).toEqual(expected);
    expect(marketSearch({ ...result.values, page: "2" })).toMatchObject({
      page: 2,
      filters: expected,
    });
  });
  it("20 passes of holdout", () => {
    const start = performance.now();
    for (let i = 0; i < 20; i++)
      for (const [s] of queries.slice(4)) interpret(s);
    console.log("R16.1 holdout 80 calls ms", performance.now() - start);
  });
  it.each([
    "500至10元鼠标",
    "拒绝面交键盘",
    "-30元以内键盘",
    "至少10元以内耳机",
    "免费100元以上耳机",
    "1.234元以内吉他",
    "面交邮寄手机",
    "999999999元以内台灯",
    "",
  ])("reject %s", (s) => expect(interpret(s).errors.length).toBeGreaterThan(0));
  it("limits", () => {
    expect(interpret("同城近九天耳机").notes.length).toBe(2);
    expect(swapDraft("想换两件九成新耳机，可以面交").draft).toEqual({
      keywords: "耳机",
      minimum: 4,
      count: 2,
      mode: "MEET",
    });
    expect(swapDraft("想换6件手机").errors.length).toBeGreaterThan(0);
  });
});

it("avoids repeating the same facts after punctuation changes", () => {
  const text = "白色台灯，灯座有划痕。附充电线。";
  expect(mergeDraft(text, "白色台灯，灯座有划痕，附充电线。")).toBe(text);
  expect(mergeDraft(text, "白色台灯，灯座有划痕\n附充电线")).toBe(text);
});
it("keeps omitted damage, negation and decimal differences", () => {
  expect(mergeDraft("无划痕", "划痕")).toContain("本人补充：划痕");
  for (const original of ["台灯有划痕", "台灯不含线", "线长1.5米"]) {
    expect(mergeDraft("台灯含线，线长15米", original)).toContain(
      "本人补充：" + original,
    );
  }
});

it("projects only read-only photo hints from legacy model replies", () => {
  const hints = {
    category: "图书",
    observation: "可能是书",
    verify: "请核实书名",
  };
  const old = {
    ...hints,
    title: "推测标题",
    description: "推测描述",
    categoryId: "99",
  };
  expect(readPhotoAdvice(old)).toEqual(hints);
  expect(readPhotoAdvice({ ...old, observation: "  " })).toBeUndefined();
});
