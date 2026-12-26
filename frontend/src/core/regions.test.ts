import { expect, it } from "vitest";
import { marketRegion } from "./regions";

it("can search a province, a city, or clear both", () => {
  expect(marketRegion(["310000", "310100"])).toEqual({
    provinceCode: "310000",
    cityCode: "310100",
  });
  expect(marketRegion(["310000", "110100"]).cityCode).toBeUndefined();
  expect(marketRegion(["310000"]).provinceCode).toBe("310000");
  expect(marketRegion(null).provinceCode).toBeUndefined();
});
