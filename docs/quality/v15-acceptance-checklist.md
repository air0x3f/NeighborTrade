# V15 验收矩阵

|编号|要求与预期|角色、入口、前提|证据|
|---|---|---|---|
| V15-01 | 键盘换耳机双方互相满足，显示准确理由。改成单向满足、硬条件冲突、资料不足分别检验分组。 |双方／换物中心／互补在售品|通过 · SwapMatcher、swap_wishes、GET /api/my/swaps，matching 和 quantityAndHardRequirements|
| V15-02 | 同样输入重复运行结果稳定。用标注的小型样本集逐项核对候选、排序、误荐、漏荐和忽略效果。 |发起人／推荐／标注样例|通过 · swap_feedback、decide、matching、labelledPopulation|
| V15-03 | 用户退出社区、拉黑、关订阅、商品占用、需求过期后不得推送失效或非公开商品。 |双方／推荐提醒／有效订阅|通过 · controlledReminderAndExpiry、subscriptionAndBlocking、NotificationService 发送门禁|
| V15-04 | 两端完成 1 换 1、1 换 3、3 换 1、2 换 3，自动化覆盖单侧 5 件及超限、同件重复和非本人商品。 |双方／提案／多件商品|通过 · ExchangeController、exchange_snapshots、两浏览器四组接受和 limitsAndRevision|
| V15-05 | 并行改组合、撤回、过期和接受，只有合法最新版本生效。旧聊天卡不得接受。 |接收方／版本／待处理|通过 · exchange_proposals、concurrentCounter、wrongVersionOrExpired、浏览器旧版 409|
| V15-06 | 两份组合部分重叠并反向选件，竞争接受。验证唯一占用、无部分成功；模拟复制失败后无残留。 |双方／接受／重叠商品|通过 · ExchangeCoordination、reverseOverlap 和 failedCopyLeavesNoSet|
| V15-07 | 整组面交核销、取消释放、未到场、争议、两方完成、评价与统计去重，验证 V13 原始确认单和旧提案可读。 |双方／交易／已接受|通过 · 主预约、TradeReceiptService、MeetController、双向核销与旧接口复演|
| V15-08 | 大量合成需求下记录候选规模、查询计划、耗时、上限和实际召回，重跑通知任务无重复。 |测试用户／候选接口／合成数据|通过 · labelledPopulation、EXPLAIN、controlledReminderAndExpiry|

[逐项观测与限制](v15-verification.md) · [回归口径](v15-regression-report.md) · [规则和图](../architecture/v15.md)
