import { api, getSessionVersion, getAccessToken } from "./api";
import { onBeforeUnmount, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
export type Row = Record<string, any>;
export const kinds: Record<string, string> = {
  EVENT: "社区活动",
  NOTICE: "公告",
  FEATURE: "运营推荐",
};
export const labels: Record<string, string> = {
  OPEN: "待领取",
  CLAIMED: "处理中",
  CLOSED: "已答复",
  APPEAL: "待复核",
  DRAFT: "草稿",
  LIVE: "已发布",
  WITHDRAWN: "已撤回",
  SCHEDULED: "待生效",
  EXPIRED: "已过期",
  CURRENT: "当前时段",
  PUBLISH: "发布",
  WITHDRAW: "撤回",
  JOIN: "报名",
  LEAVE: "取消报名",
  READ: "标为已读",
  CLAIM: "领取",
  TRANSFER: "转交",
  DECIDE: "提交处理意见",
  APPEAL_ACTION: "申请复核",
  CATEGORY: "确认更新分类",
  SAVE: "保存草稿",
  REPORT: "提交举报",
};
export function windowDays(n: number, now = Date.now()) {
  const day = (delta: number) =>
    new Date(now + 28800000 - delta * 86400000).toISOString().slice(0, 10);
  return { start: day(n - 1), end: day(0) };
}
export function task() {
  const busy = ref(false),
    error = ref("");
  const session = getSessionVersion();
  let alive = true;
  onBeforeUnmount(() => {
    alive = false;
  });
  const current = () => alive && session === getSessionVersion();
  const keys = new Map<string, string>();
  async function command(data: Row) {
    const body = JSON.stringify(data);
    const key = keys.get(body) || crypto.randomUUID();
    keys.set(body, key);
    const result = await api<string>("/api/ops/commands", "POST", {
      ...data,
      key,
    });
    keys.delete(body);
    return result;
  }
  async function run(fn: () => Promise<void>, confirm?: string) {
    if (busy.value || !current()) return;
    busy.value = true;
    error.value = "";
    try {
      if (confirm)
        await ElMessageBox.confirm(confirm, "确认操作", {
          confirmButtonText: "确认",
          cancelButtonText: "返回",
        });
      if (!current()) return;
      await fn();
    } catch (e) {
      if (current() && e !== "cancel" && e !== "close")
        error.value =
          e instanceof Error ? e.message : "请求未完成，请刷新后重试。";
    } finally {
      busy.value = false;
    }
  }
  return { run, busy, error, command, current };
}
export async function download(filter: Row, format: string) {
  const session = getSessionVersion();
  const ticket = await api<string>(
    "/api/ops/exports?format=" + format + "&request=" + crypto.randomUUID(),
    "POST",
    filter,
  );
  if (session !== getSessionVersion()) return;
  const res = await fetch("/api/ops/exports/" + encodeURIComponent(ticket), {
    headers: { Authorization: "Bearer " + getAccessToken() },
    cache: "no-store",
  });
  if (!res.ok) throw Error("下载授权已失效，请重新导出。");
  const blob = await res.blob();
  if (session !== getSessionVersion()) return;
  const link = document.createElement("a");
  link.href = URL.createObjectURL(blob);
  link.download = "运营汇总." + format;
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 2000);
  ElMessage.success("已生成脱敏汇总");
}
