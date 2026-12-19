# V12 查询与索引

## 核心查询计划

2026-12-19 在本机 V12 演示库选取最长会话并执行 EXPLAIN。下表保留优化器估算，省略用户和会话编号。

### 会话列表

|选择类型|别名|访问|索引|估计行|备注|
|---|---|---|---|---:|---|
|PRIMARY|t|ALL|NULL|3|Using temporary; Using filesort|
|PRIMARY|h|eq_ref|PRIMARY|1|Using where|
|PRIMARY|pref|const|PRIMARY|1|NULL|
|PRIMARY|m|eq_ref|uq_seq|1|NULL|
|PRIMARY|p|eq_ref|PRIMARY|1|Using where|
|PRIMARY|s|eq_ref|PRIMARY|1|Using where|
|PRIMARY|c|eq_ref|PRIMARY|1|Using where|
|PRIMARY|completed_r|ref|idx_reservations_product_status|1|Using where; Not exists; Using index|
|PRIMARY|u|eq_ref|PRIMARY|1|Using where|
|DEPENDENT SUBQUERY|u|ref|uq_seq|569|Using index condition; Using where|
|DEPENDENT SUBQUERY|i|ref|uk_product_images_sort|1|Using filesort|

### 未读总计

|选择类型|别名|访问|索引|估计行|备注|
|---|---|---|---|---:|---|
|PRIMARY|h|ref|ix_inbox|2|NULL|
|DEPENDENT SUBQUERY|u|ref|uq_seq|569|Using index condition; Using where|

### 翻页 40 条

|选择类型|别名|访问|索引|估计行|备注|
|---|---|---|---|---:|---|
|PRIMARY|m|range|uq_seq|1000|Using index condition; Backward index scan|
|PRIMARY|q|eq_ref|uq_seq|1|NULL|
|PRIMARY|p|eq_ref|PRIMARY|1|Using where|
|PRIMARY|s|eq_ref|PRIMARY|1|Using where|
|PRIMARY|c|eq_ref|PRIMARY|1|Using where|
|PRIMARY|<subquery4>|eq_ref|<auto_distinct_key>|1|Using where; Not exists|
|MATERIALIZED|completed_r|ref|idx_reservations_status_respond_by|2|NULL|
|DEPENDENT SUBQUERY|r|eq_ref|uk_reservations_active_product|1|Using index|
|DEPENDENT SUBQUERY|i|ref|uk_product_images_sort|1|Using filesort|

会话列表需要跨会话按置顶与更新时间排序。未读数按参与者的高水位统计，离线积压越大，需计数的索引条目越多。历史翻页使用会话与序号的复合键。全文关键词过滤使用 LOCATE，无全文索引，未来应按成员范围评估检索方案。
