import JSONbig from "json-bigint";
const lossless = JSONbig({
  storeAsString: true,
  protoAction: "error",
  constructorAction: "error",
});
let token =
  typeof sessionStorage === "undefined"
    ? ""
    : sessionStorage.getItem("nt_access") || "";
export const getAccessToken = () => token;
let sessionVersion = 0;
export const getSessionVersion = () => sessionVersion;
export function setAccessToken(value: string) {
  sessionVersion++;
  token = value;
  if (typeof sessionStorage !== "undefined")
    value
      ? sessionStorage.setItem("nt_access", value)
      : sessionStorage.removeItem("nt_access");
}
export function asId(value: unknown): string {
  if (typeof value === "number" && !Number.isSafeInteger(value))
    throw new Error("Unsafe numeric identifier");
  const text = String(value);
  if (!/^[1-9]\d*$/.test(text)) throw new Error("Invalid identifier");
  return text;
}
function normalize(value: unknown, key = "", trading = false): unknown {
  if (value == null) return value;
  if (Array.isArray(value))
    return value.map((item) => normalize(item, "", trading));
  if (typeof value === "object")
    return Object.fromEntries(
      Object.entries(value).map(([k, v]) => [k, normalize(v, k, trading)]),
    );
  if (
    trading &&
    (/_id$/.test(key) ||
      ["buyer", "seller", "recipient", "author", "responder"].includes(key))
  )
    return asId(value);
  return key === "id" || key.endsWith("Id") ? asId(value) : value;
}
export function parseResponse(text: string): unknown {
  return normalize(lossless.parse(text));
}
const messages: Record<string, string> = {
  INVALID_CREDENTIALS: "账号或密码不正确",
  UNAUTHORIZED: "登录已过期，请重新登录",
  FORBIDDEN: "你没有权限进行此操作",
  NOT_FOUND: "内容不存在或暂不可见",
  VALIDATION_ERROR: "请检查必填项、格式及字数限制",
  ACCOUNT_RESTRICTED: "账户当前受限，仍可查看通知、历史和申诉入口",
  ACCOUNT_ALREADY_EXISTS: "用户名、邮箱或手机号已被使用",
  CONFLICT: "当前状态不支持此操作，请刷新查看",
  PRODUCT_VERSION_CONFLICT: "商品已发生变化，请重新打开编辑页面",
  PRODUCT_STATE_CONFLICT: "当前商品状态不允许此操作",
  PRODUCT_RESERVED: "商品已有有效预约，暂不能修改",
  PRODUCT_AUDIT_LOCKED: "商品已提交审核，请等待处理",
  PRODUCT_ALREADY_SUBMITTED: "商品已在审核中",
  PRODUCT_SELF_REVIEW_NOT_ALLOWED: "不能审核自己发布的商品",
  RESERVATION_STATE_CONFLICT: "预约状态已变化，请刷新查看",
  RESERVATION_ALREADY_ACTIVE: "商品已被预约，请选择其他物品",
  WAITLIST_PRIORITY: "商品正在按顺序处理候补，请在「我的候补」查看最新状态。",
  HANDOVER_TIME_CONFLICT:
    "该时段与一方已确认的交接重叠，请另提约定。原已确认约定继续有效。",
  RESERVATION_SELF_NOT_ALLOWED: "不能预约自己的商品",
  RESERVATION_PRODUCT_NOT_AVAILABLE: "该商品暂不可预约",
  RESERVATION_RESPONSE_EXPIRED: "卖家响应期限已过",
  RESERVATION_FORBIDDEN: "仅交易双方可以进行此操作",
  CANCELLATION_STATE_CONFLICT: "取消申请已处理或当前状态不支持申请",
  CANCELLATION_DEADLINE_PASSED: "申请已进入平台审查，请查看最新状态",
  TRADE_ARRANGEMENT_VERSION_CONFLICT: "约定已有新版本，请刷新后重新填写",
  TRADE_ARRANGEMENT_STATE_CONFLICT: "请先处理待确认提案，或检查预约状态",
  COMPLETION_CONTEXT_CONFLICT: "约定或协商状态已变化，请重新查看后确认",
  COMPLETION_STATE_CONFLICT: "当前交易还不能确认完成",
  REVIEW_NOT_ALLOWED: "双方完成交易后才能评价",
  REVIEW_ALREADY_EXISTS: "评价已提交，不能覆盖原内容",
  PAYLOAD_TOO_LARGE: "图片超过大小限制",
  IDEMPOTENCY_CONFLICT: "这次上传与此前请求不一致，请重新选择文件",
  NETWORK: "服务暂不可用，请稍后重试",
  TIMEOUT: "请求超时，结果可能已生效，请先刷新确认后再操作",
  SESSION_CHANGED: "登录身份已变化，请刷新后查看",
  RATE_LIMITED: "操作过于频繁，请稍后重试",
  ASSISTANT_NOT_CONFIGURED: "AI 模型尚未启用，请联系项目维护者。",
  ASSISTANT_UNAVAILABLE: "暂时无法获取模型回复，请稍后再试。",
  ASSISTANT_BUSY: "AI 助手正在处理其他问题，请稍后再试。",
};
export class ApiError extends Error {
  constructor(
    public code: string,
    public status = 0,
  ) {
    super(messages[code] || "操作未完成，请刷新后重试");
  }
}
function headers(body: unknown): Headers {
  const h = new Headers({ Accept: "application/json" });
  if (token) h.set("Authorization", "Bearer " + token);
  if (body != null && !(body instanceof FormData))
    h.set("Content-Type", "application/json");
  return h;
}
function expire(
  status: number,
  version: number,
  authorization: string | null,
  path: string,
) {
  if (
    status === 401 &&
    token &&
    version === sessionVersion &&
    authorization === "Bearer " + token
  ) {
    setAccessToken("");
    if (typeof window !== "undefined")
      window.dispatchEvent(
        new CustomEvent("nt-session-expired", {
          detail: { silent: path === "/api/my/notifications/unread-count" },
        }),
      );
  }
}

function httpError(status: number): ApiError {
  const codes: Record<number, string> = {
    401: "UNAUTHORIZED",
    403: "FORBIDDEN",
    404: "NOT_FOUND",
    429: "RATE_LIMITED",
  };
  return new ApiError(codes[status] || "NETWORK", status);
}

// The deadline covers both headers and body. Never retry writes automatically:
// a lost response does not prove the server rolled the operation back.
async function request<T>(
  path: string,
  init: RequestInit,
  read: (response: Response) => Promise<T>,
  signal?: AbortSignal,
): Promise<T> {
  const version = sessionVersion;
  const authorization = new Headers(init.headers).get("Authorization");
  const controller = new AbortController();
  let timedOut = false;
  const abort = () => controller.abort(signal?.reason);
  if (signal?.aborted) abort();
  else signal?.addEventListener("abort", abort, { once: true });
  const timer = setTimeout(() => {
    timedOut = true;
    controller.abort();
  }, 30_000);
  let rejectAbort!: () => void;
  const aborted = new Promise<never>((_, reject) => {
    rejectAbort = () => reject(controller.signal.reason);
    if (controller.signal.aborted) rejectAbort();
    else
      controller.signal.addEventListener("abort", rejectAbort, { once: true });
  });
  function checkSession() {
    controller.signal.throwIfAborted();
    if (version !== sessionVersion) throw new ApiError("SESSION_CHANGED");
  }
  async function execute() {
    controller.signal.throwIfAborted();
    const response = await fetch(path, {
      ...init,
      signal: controller.signal,
      cache: "no-store",
      credentials: "omit",
    });
    checkSession();
    expire(response.status, version, authorization, path);
    const result = await read(response);
    checkSession();
    return result;
  }
  try {
    return await Promise.race([execute(), aborted]);
  } catch (error) {
    if (timedOut) throw new ApiError("TIMEOUT");
    if (signal?.aborted) throw signal.reason;
    if (error instanceof ApiError) throw error;
    throw new ApiError("NETWORK");
  } finally {
    clearTimeout(timer);
    signal?.removeEventListener("abort", abort);
    controller.signal.removeEventListener("abort", rejectAbort);
  }
}
export async function api<T>(
  path: string,
  method = "GET",
  body?: unknown,
  extra?: Record<string, string>,
  signal?: AbortSignal,
): Promise<T> {
  if (!path.startsWith("/api/") || path.startsWith("//"))
    throw new Error("Only same-origin API paths are allowed");
  const h = headers(body);
  for (const [k, v] of Object.entries(extra || {})) h.set(k, v);
  // A rejected password is not evidence that the existing session expired.
  if (/^\/api\/auth\/(login|register)$/.test(path.split("?")[0]!))
    h.delete("Authorization");
  return request(
    path,
    {
      method,
      headers: h,
      body:
        body == null
          ? undefined
          : body instanceof FormData
            ? body
            : JSON.stringify(body),
    },
    async (response) => {
      let envelope: unknown;
      try {
        envelope = /^\/api\/(demands|negotiations)(\/|\?|$)/.test(path)
          ? normalize(lossless.parse(await response.text()), "", true)
          : parseResponse(await response.text());
      } catch {
        throw httpError(response.status);
      }
      if (
        !envelope ||
        typeof envelope !== "object" ||
        Array.isArray(envelope) ||
        !("code" in envelope) ||
        typeof envelope.code !== "string"
      )
        throw httpError(response.status);
      if (!response.ok || envelope.code !== "OK")
        throw new ApiError(
          envelope.code === "OK"
            ? httpError(response.status).code
            : envelope.code,
          response.status,
        );
      if (!("data" in envelope)) throw httpError(response.status);
      if (
        typeof window !== "undefined" &&
        method === "POST" &&
        token &&
        /^[/]api[/](products|chat[/]peers[/][0-9]+[/]messages|negotiations(?:[/][0-9]+)?)$/.test(
          path,
        )
      ) {
        const version = getSessionVersion();
        window.setTimeout(() => {
          if (version === getSessionVersion() && token)
            void api("/api/safety/risks/check", "POST").catch(() => {});
        }, 500);
      }
      return envelope.data as T;
    },
    signal,
  );
}
export async function pendingAvatar(
  owner: string,
  id: string,
  signal: AbortSignal,
) {
  const path = "/api/avatars/" + asId(owner) + "/pending/" + asId(id);
  return request(
    path,
    { headers: headers(null) },
    async (response) => {
      if (!response.ok) throw httpError(response.status);
      return response.blob();
    },
    signal,
  );
}
export async function imageBlob(
  path: string,
  signal: AbortSignal,
): Promise<Blob> {
  if (
    !/^\/api\/(my\/products|auditor\/products|reservations)\/\d+\/(images|snapshot-images)\/\d+\/content$/.test(
      path,
    ) &&
    !/^\/api\/exchanges\/\d+\/snapshots\/\d+\/images\/\d+\/content$/.test(path)
  )
    throw new Error("Unsupported private image URL");
  return loadImage(path, signal);
}
export function listingImage(path: string, signal: AbortSignal): Promise<Blob> {
  if (!/^\/api\/products\/\d+\/images\/\d+$/.test(path))
    throw new Error("Unsupported listing image URL");
  return loadImage(path, signal);
}
function loadImage(path: string, signal: AbortSignal): Promise<Blob> {
  const h = headers(null);
  h.set("Accept", "image/*");
  return request(
    path,
    { headers: h },
    async (result) => {
      if (!result.ok) throw httpError(result.status);
      return result.blob();
    },
    signal,
  );
}
export function query(values: Record<string, unknown>): string {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(values))
    if (value !== "" && value != null) params.set(key, String(value));
  return params.size ? "?" + params.toString() : "";
}

export async function downloadEvidence(id: string): Promise<void> {
  const path = "/api/evidences/" + asId(id) + "/content";
  const blob = await request(
    path,
    { headers: headers(null) },
    async (response) => {
      if (!response.ok) throw httpError(response.status);
      return response.blob();
    },
  );
  const url = URL.createObjectURL(blob),
    link = document.createElement("a");
  link.href = url;
  link.download = "evidence-" + id;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export function privateDocument(kind: "receipt" | "photo", id: string) {
  const path =
    kind === "receipt"
      ? "/api/trading/" + asId(id) + "/receipt.pdf"
      : "/api/demands/" + asId(id) + "/photo";
  const binary = headers(null);
  binary.set(
    "Accept",
    kind === "receipt"
      ? "application/pdf, application/json"
      : "image/*, application/json",
  );
  return request(path, { headers: binary }, async (response) => {
    if (!response.ok) throw httpError(response.status);
    return response.blob();
  });
}
