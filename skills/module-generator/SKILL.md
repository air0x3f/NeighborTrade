---
name: module-generator
description: 为 NeighborTrade 新业务查询或接口生成 Controller、Service、Repository、DTO 分层参考骨架时使用，也用于反向核对既有模块的鉴权与分层。只生成到暂存目录，不自动替换生产实现。
---

## 适用场景
新增业务接口、梳理模块边界，或检查某个已实现查询是否遗漏身份/分页门禁。

## 前置条件
先确认所属模块、角色、请求/响应字段和数据归属。现有模块为 user/product/reservation/review/notification/admin。
具备 Python 3；已有任务授权继续有效，不因使用骨架额外要求确认。

## 执行步骤
1. 读业务契约及相关 DDL；不要从模板推导新的业务规则。
2. 执行 `python scripts/generate.py --root <根目录> --module admin --feature ExampleQuery --role ADMIN --route /api/admin/example --output work/generated/example`。
3. 输出只在 work 下，不能覆盖现有文件。明确填写查询、对象级鉴权、事务和响应 DTO；暂存骨架本身不可作为已实现功能。
4. Controller 调用 Service；Service 验证角色/参与者/状态；Repository 使用参数化 SQL。
5. 涉及交易写入时继续使用既有全局锁序和重试边界，补真实 MySQL 测试，再按任务授权整合。
6. 执行 arch-doc-sync 盘点并更新接口文档、真实使用记录。

## 项目强制约束
- V1–V9 为已冻结基线，模块模板仅生成 Java 暂存骨架。后续数据库变更单独评审与批准。
- 不把商品状态门禁或交易参与者校验仅放在页面。
- 全局锁序 products→reservations→cancellation_requests→case_deadlines→notifications；通知与任务为 notifications→scheduled_tasks。
- 单独 claim 短事务；旧 leaseToken 不可写回；attempt 只表示真实交付或受控抑制，数据库错误不伪装为渠道失败。
- 沿用 ApiResponse、PageResponse、ApiException；日志不含凭据/私密地址。
- 跨模块调用优先公开应用接口/端口；预约事务协调器获取商品锁是已有的显式例外，不扩散成任意跨模块写入。

## 输出物
暂存的四类 Java 参考文件与清单；没有路由上线、没有数据库写入。

## 自检
检查角色、所有权、边界、参数化、状态机和事务；检查无反向模块依赖；删除或实现暂存占位后方可整合。

## 常见错误与反例
不要返回空列表假装功能完成；不要把普通查询复制成多个“一级模块”；不要在 Controller 注入 Repository；不要从相同模板推导同意或取消规则。
