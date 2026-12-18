import { describe, it, expect } from "vitest";
import {
  cropBox,
  progress,
  remaining,
  followLabel,
  dimensions,
  profileLink,
  portrait,
  restoredPage,
  shareText,
  type Trade,
} from "./community";
describe("社区入口与隐私", () => {
  it.each([
    [true, true, "互相关注"],
    [true, false, "已关注"],
    [false, true, "回关"],
    [false, false, "关注"],
  ] as const)("关系 %s / %s", (following, fan, label) => {
    expect(followLabel({ following, fan, alerts: true })).toBe(label);
  });
  it("分享链接严格使用公开路径并移除私人查询", () => {
    expect(
      profileLink(
        "https://example.test/account?private=1",
        "891234567890123456",
      ),
    ).toBe("https://example.test/people/891234567890123456");
    expect(shareText("小林", 3)).toBe("小林的闲置主页 · 3 件在售");
    expect(() => profileLink("https://example.test", "../1")).toThrow();
  });
  it("头像版本决定链接，不使用用户输入的文件路径", () => {
    expect(portrait("1", "2")).toBe("/api/people/1/avatar/2?small=true");
    expect(portrait("1", "2")).not.toBe(portrait("1", "3"));
    expect(() => portrait("1", "0")).toThrow();
  });
  it.each([
    [450, 320, 2, 50, 20],
    [320, 800, 1, -100, -100],
    [320, 320, 9, 150, 150],
    [50, 60, 0, 40, 40],
  ])("裁剪方框在图片范围内 %s×%s %s %s %s", (w, h, z, x, y) => {
    const box = cropBox(w, h, z, x, y);
    expect(box.left).toBeGreaterThanOrEqual(0);
    expect(box.top).toBeGreaterThanOrEqual(0);
    expect(box.size + box.left).toBeLessThanOrEqual(w);
    expect(box.size + box.top).toBeLessThanOrEqual(h);
  });
  it("还原列表的页码边界", () =>
    expect(
      ["0", "6", "-1", "0.5", "Infinity", "1e20"].map(restoredPage),
    ).toEqual([1, 6, 1, 1, 1, 1]));
});
describe("双盲评价", () => {
  it("只给适用交易开放维度", () => {
    expect(dimensions(true, "SALE", false)).toEqual([
      "accuracy",
      "conditionMatch",
      "communication",
      "punctuality",
    ]);
    expect(dimensions(false, "SALE", true)).toEqual([
      "communication",
      "fulfillment",
    ]);
    expect(dimensions(false, "EXCHANGE", false)).toEqual(
      dimensions(true, "EXCHANGE", false),
    );
  });
  it("倒计时不提前开放内容", () => {
    expect(
      remaining("2026-12-18T12:00Z", Date.parse("2026-12-17T11:59Z")),
    ).toBe("剩余 1 天 0 小时 1 分钟");
    expect(
      remaining("2026-12-18T12:00Z", Date.parse("2026-12-18T12:00Z")),
    ).toContain("等待系统");
    expect(remaining("", 0)).toBe("");
  });
  it("双方完成、单方提交及到期各有独立状态", () => {
    const row = { dueAt: "2026", canWrite: true } as Trade;
    expect(progress(row)).toBe("待评价");
    const sent = { ...row, sent: {}, canWrite: false } as Trade;
    expect(progress(sent)).toBe("等待解锁");
    expect(progress({ ...sent, unlockedAt: "2026" })).toBe("评价期已结束");
    expect(
      progress({ ...sent, unlockedAt: "2026", received: {} } as Trade),
    ).toBe("双方已解锁");
    expect(progress({ ...row, dueAt: null })).toContain("历史交易");
  });
});
