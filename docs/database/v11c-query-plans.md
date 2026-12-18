# V11-C 查询计划与索引

2026-12-18，独立演示库 MySQL 8.4.13。下表是对各查询核心谓词执行 EXPLAIN 的结果。实际用户标识已替换，未采集生产数据。小样本计划不能推算生产吞吐。

|查询|表|访问方式|选择索引|估算行数|备注|
|---|---|---|---|---:|---|
|关注者游标|user_follows|ref|idx_fans_feed|1|Using index condition; Using where; Using filesort|
|关注列表|user_follows|range|idx_following_feed|1|Using where; Backward index scan; Using index|
|审核队列|avatar_versions|ref|idx_avatar_queue|1|Using index|
|发布流|community_publications|ref|idx_publication_feed|11|Backward index scan; Using index|
|交易评分|d|ALL|NULL|7|Using where; Using temporary; Using filesort|
|交易评分|r|eq_ref|PRIMARY|1|Using where|
|交易评分|w|eq_ref|PRIMARY|1|Using where|
|期限核对|review_windows|range|idx_review_due|1|Using where; Using index|

分页使用主键作为同时间的次排序键。关注投递按关注者 ID 前进，最多 50。用户列表以一次批量身份查询补全。公开评分按用户聚合，维度使用 AVG 忽略缺省值。需用大样本复核混合筛选的排序和深页 OFFSET。

完整索引及生成式见[数据字典](../architecture/数据字典-全部62表.md)。
