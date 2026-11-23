import { areaList } from "@vant/area-data";
export interface RegionOption {
  value: string;
  label: string;
  children?: RegionOption[];
}
export const regions: RegionOption[] = Object.entries(areaList.province_list)
  .map(([province, name]) => ({
    value: province,
    label: name,
    children: Object.entries(areaList.city_list)
      .filter(([code]) => code.startsWith(province.slice(0, 2)))
      .map(([city, label]) => ({
        value: city,
        label,
        children: Object.entries(areaList.county_list)
          .filter(([code]) => code.startsWith(city.slice(0, 4)))
          .map(([value, label]) => ({ value, label })),
      })),
  }))
  .filter((p) => p.children?.length);
export function regionName(codes: string[]): string {
  return [
    areaList.province_list[codes[0] || ""],
    areaList.city_list[codes[1] || ""],
    areaList.county_list[codes[2] || ""],
  ]
    .filter(Boolean)
    .filter((value, index, array) => index === 0 || value !== array[index - 1])
    .join(" ");
}
