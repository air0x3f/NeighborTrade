import { api } from "./api";

export function imageUpload(base: string, file: File) {
  if (
    !file.size ||
    !["image/jpeg", "image/png"].includes(file.type) ||
    file.size > 10 * 1024 * 1024
  )
    throw new Error("请选择非空且不超过 10 MiB 的 JPEG 或 PNG 图片");
  const key = crypto.randomUUID();
  return () => {
    const body = new FormData();
    body.append("file", file);
    return api(base + "/images", "POST", body, { "Idempotency-Key": key });
  };
}
