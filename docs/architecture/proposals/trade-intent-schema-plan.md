# 结构化交易意向补充提案

日期：2026-12-09。状态：用户已于本聊天批准本次六列交易意向方案；实施迁移为 V9__add_structured_trade_intents.sql。此前字段长度扩展仍未获批准，不实施。

商品赠送、出售、交换需要可查询的真实字段，不能用描述前缀假装结构化实现。

拟新增一个迁移：products、reservation_snapshots、exchange_snapshots 各增加 intent_type VARCHAR(16) NOT NULL DEFAULT 'SALE' 和 exchange_terms VARCHAR(2000) NULL，共6列。intent_type CHECK仅允许SALE/GIFT/EXCHANGE；GIFT价格必须为0；EXCHANGE需提供交换条件。既有0元商品回填GIFT，其余回填SALE；历史快照从自身价格推导原始意向，不从可变商品反推。现有字段长度完全不变。

配套实现：商品表单选择意向、公开详情及搜索筛选、交换条件显示；预约/换物创建保存快照。纯EXCHANGE商品通过完整双商品提案交易；商品资料改变使旧提案失效，双方需重新核对。出售/赠送仍支持普通预约，可主动提出完整换物。

V1–V8保持字节不变，不实施此前未获批准的字段长度扩展。只迁移隔离3308测试库和本项目Docker库；不访问原MySQL80/3306或原生neighbortrade_dev。数据库角色仍只授权既有43张表。

验收：三类意向均可创建、审核、展示和筛选；GIFT零价格、EXCHANGE条件及普通预约门禁由服务端校验；两类快照保存意向、旧记录不被修改；原预约/换物并发、取消、完成和评价回归通过。迁移失败不改历史迁移文件。
