# 查询计划和验证边界

隔离 MySQL 的 EXPLAIN 结果如下。两条简化语句检查索引可达性，样本清理后估算均为一行，不能据此承诺生产吞吐。

|语句|访问|索引|额外信息|
|---|---|---|---|
|SELECT id FROM negotiations WHERE recipient=1 AND state='ACTIVE' ORDER BY expires LIMIT 20|ref|ix_pending|Using index|
|SELECT id FROM demands WHERE state='PUBLISHED' AND kind='BUY' ORDER BY published DESC LIMIT 20|ref|ix_demand_list|Backward index scan, Using index|

NegotiationService.list 和 DemandService.list 每页 20 条，关联明细读取包含相关子查询。LOCATE 搜索、深 OFFSET 与多字段排序可能增加扫描量。列表不返回图片字节，详细响应上限 100。实际千条分页测量见[并发验证](../quality/v13-concurrency-report.md)。
