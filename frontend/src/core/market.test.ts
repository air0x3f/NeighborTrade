import { it, expect } from "vitest";
import { marketSearch } from "./market";

it("restores a filtered result page without losing a long category id", () => {
  const term = marketSearch({
    page: "3",
    categoryId: "9007199254740993",
    keyword: " 灯 ",
    intentType: "GIFT",
    provinceCode: "310000",
  });
  expect(term.page).toBe(3);
  expect(term.area).toEqual(["310000"]);
  expect(term.filters).toMatchObject({
    categoryId: "9007199254740993",
    keyword: "灯",
    intentType: "GIFT",
  });
});
it("does not send malformed query parameters back to the API", () => {
  expect(
    marketSearch({
      page: "-1",
      categoryId: "9223372036854775808",
      keyword: ["a", "b"],
      sort: "other",
      availability: "off",
    }),
  ).toEqual(marketSearch({}));
});
