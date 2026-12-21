import jsQR from "jsqr";
export type Point = { lat: number; lng: number };
export function estimate(origin: Point, point: Point) {
  const r = Math.PI / 180;
  const a =
    Math.sin(((point.lat - origin.lat) * r) / 2) ** 2 +
    Math.cos(origin.lat * r) *
      Math.cos(point.lat * r) *
      Math.sin(((point.lng - origin.lng) * r) / 2) ** 2;
  return 12742017.6 * Math.asin(Math.sqrt(Math.min(1, a)));
}
export function relative(o: Point, p: Point, km: number) {
  return {
    left:
      50 +
      (47 *
        (((p.lng - o.lng + 540) % 360) - 180) *
        111.195 *
        Math.cos((o.lat * Math.PI) / 180)) /
        km,
    top: 50 - (47 * (p.lat - o.lat) * 111.195) / km,
  };
}
export function readMeet(text: string) {
  const m = /^ntmeet:([a-f0-9-]{36}):([0-9]{6})$/.exec(text);
  return m ? { challenge: m[1], code: m[2] } : null;
}
export function imageCode(
  source: CanvasImageSource,
  width: number,
  height: number,
) {
  const scale = Math.min(1, 1000 / Math.max(width, height));
  const c = document.createElement("canvas");
  c.width = width * scale;
  c.height = height * scale;
  const ctx = c.getContext("2d")!;
  ctx.drawImage(source, 0, 0, c.width, c.height);
  return readMeet(
    jsQR(ctx.getImageData(0, 0, c.width, c.height).data, c.width, c.height)
      ?.data || "",
  );
}
export function fits(spot: any, start: Date | null, end: Date | null) {
  if (!start || !spot.active) return false;
  const finish = end || new Date(start.getTime() + 1800000);
  const local = (v: Date) => new Date(v.getTime() + 28800000).toISOString();
  const a = local(start),
    b = local(finish);
  return (
    (!spot.closedUntil || Date.parse(spot.closedUntil) <= +start) &&
    a.slice(0, 10) === b.slice(0, 10) &&
    a.slice(11, 19) >= spot.opens &&
    b.slice(11, 19) <= spot.closes &&
    finish > start
  );
}

export function mapAdapter(provider?: string) {
  return {
    label:
      provider && provider !== "local"
        ? "外部地图不可用，使用本地相对位置图"
        : "本地相对位置图",
    project: relative,
  };
}
