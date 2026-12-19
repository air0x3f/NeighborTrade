import { describe, it, expect, vi, afterEach } from "vitest";
import {
  connect,
  delivery,
  drafts,
  ordered,
  retryDelay,
  validText,
  messageLabel,
  validPhoto,
  quick,
  sendKey,
  shouldAlert,
  risk,
  moment,
  pending,
  counts,
  type Msg,
  type Peer,
  type Thread,
} from "./chat";

const msg = (seq: number, body?: string, recalled?: string) =>
  ({ seq, body, recalled }) as Msg;
const key = { key: "Enter", shiftKey: false, keyCode: 13, isComposing: false };
describe("私聊输入与展示", () => {
  it.each(["", " \n\t　", "\u200b", "x".repeat(2001)])(
    "拒绝空白、不可见或超长输入 %#",
    (value) => expect(validText(value)).toBe(false),
  );
  it("按 Unicode 码点而非 UTF16 单元计数", () =>
    expect(validText("🙂".repeat(2000))).toBe(true));
  it("允许中文组合与换行", () =>
    expect(validText("自提\n👌🏽e\u0301")).toBe(true));
  it("中文输入法确认不能误发", () => {
    expect(sendKey({ ...key, isComposing: true })).toBe(false);
    expect(sendKey({ ...key, keyCode: 229 })).toBe(false);
  });
  it("换行与发送区分", () => {
    expect(sendKey({ ...key, shiftKey: true })).toBe(false);
    expect(sendKey(key)).toBe(true);
  });
  it("图片格式和四兆上限", () => {
    expect(validPhoto({ type: "image/jpeg", size: 4194304 })).toBe(true);
    expect(validPhoto({ type: "image/png", size: 4194305 })).toBe(false);
    expect(validPhoto({ type: "image/svg+xml", size: 117 })).toBe(false);
    expect(validPhoto({ type: "image/png", size: 0 })).toBe(false);
  });
  it("提示站外风险", () => {
    expect(risk("https://example.com")).toBe(true);
    expect(risk("验证码")).toBe(true);
    expect(risk("在吗")).toBe(false);
  });
  it("常用语保留购物场景", () => {
    expect(quick.length).toBe(15);
    expect(quick.every(validText)).toBe(true);
  });
  it("区分卡片与真实事件", () => {
    expect(messageLabel("PRODUCT")).toBe("[商品]");
    expect(messageLabel("TEXT", "RESERVATION_ACCEPTED")).toBe(
      "RESERVATION_ACCEPTED",
    );
    expect(messageLabel("SYSTEM", "RESERVATION_ACCEPTED")).toContain("接受");
  });
  it("昨天可跨年", () => {
    const old = new Date(2025, 11, 31, 12);
    expect(moment(old.toISOString(), new Date(2026, 0, 1, 12))).toContain(
      "昨天",
    );
  });
});
describe("聊天状态", () => {
  it("按会话序号合并补拉，忽略同一消息的重复推送", () =>
    expect(
      ordered([msg(1), msg(4)], [msg(3), msg(2), msg(4)]).map((m) => m.seq),
    ).toEqual([1, 2, 3, 4]));
  it("迟到响应不能复活已经撤回的文字", () =>
    expect(
      ordered([msg(1, undefined, "removed")], [msg(1, "旧消息")])[0]?.body,
    ).toBeUndefined());
  it("回执关闭后不展示已读", () => {
    const p = { delivered: 3, peerRead: 2 } as Peer;
    expect(delivery(2, p)).toBe("已读");
    expect(delivery(3, p)).toBe("已送达");
    expect(delivery(4, p)).toBe("已发送");
    expect(delivery(2, { ...p, peerRead: undefined })).toBe("已送达");
  });
  it("会话免打扰和当前窗口不另行提示", () => {
    const r = { unread: 1, peerId: "7", muted: 0 } as Thread;
    expect(shouldAlert(r, "")).toBe(true);
    expect(shouldAlert(r, "7")).toBe(false);
    expect(shouldAlert({ ...r, muted: 1 }, "")).toBe(false);
    expect(shouldAlert({ ...r, unread: 0 }, "")).toBe(false);
  });
  it("指数退避封顶", () =>
    expect([0, 1, 2, 4, 5, 50].map(retryDelay)).toEqual([
      1000, 2000, 4000, 16000, 30000, 30000,
    ]));
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });
  it("网络失败后只保留一个重连定时器，退出时取消并清理私人状态", async () => {
    vi.useFakeTimers();
    vi.stubGlobal(
      "window",
      Object.assign(new EventTarget(), { setInterval, setTimeout }),
    );
    vi.stubGlobal(
      "document",
      Object.assign(new EventTarget(), { hidden: false }),
    );
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new Error("offline")));
    const stop = connect("5");
    drafts["5:6"] = "只属于自己";
    pending["5:6"] = [];
    counts.value = { chat: 3 };
    expect(drafts["6:5"]).toBeUndefined();
    await vi.advanceTimersByTimeAsync(50);
    expect(vi.getTimerCount()).toBe(3);
    stop();
    expect(vi.getTimerCount()).toBe(0);
    expect([pending, drafts, counts.value]).toEqual([{}, {}, {}]);
  });
});
