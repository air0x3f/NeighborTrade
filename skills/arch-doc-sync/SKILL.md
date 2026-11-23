---
name: arch-doc-sync
description: NeighborTrade 修改接口、模块依赖或目录后，将真实 Java 源码反向同步为路由清单、模块依赖和文档校核证据时使用。也用于发布前发现循环依赖或 Controller 越层。
---

## 适用场景
模块迁移、接口变更、架构视图更新和课程交付前的一致性核查。

## 前置条件
已有真实 Java 源码和 Python 3。正式接口契约使用应用 opt-in 的 `/v3/api-docs` 导出，不能用源码正则代替运行时覆盖测试。

## 执行步骤
1. 执行 `python scripts/inventory.py --root <项目根目录>`。
2. 阅读输出的源码数量、路由候选和模块边，核查真实模块而非 package-info 占位包。
3. 处理业务模块循环依赖或 Controller 直接访问 Repository，再重跑。组合根的 Spring 装配不算业务依赖边。
4. 将生成清单与完整 OpenAPI 导出、真实数据库字典、五视图和 ADR 对照。补充业务语义，不能只复制图。
5. 使用记录中说明哪些是自动盘点、哪些需要源码/运行时验证，记录本次实际修订。

## 项目强制约束
- 不修改 Java/SQL；只写 `docs/architecture/generated` 下自己的清单与 Mermaid 源文件。
- 当前实际模块为 user/product/reservation/review/notification/admin/dispute；以含实际源码的包为准，不把占位包计入模块。
- 通知/任务模块通过端口调用预约模块提供的适配，不反向导入预约业务 Service。
- Controller→Service→Repository；Repository 不依赖 Controller/Service。DTO 不直接暴露实体、密码或私密交接地址。
- 真实锁序、fencing、状态门禁和业务例外以源码与 MySQL 测试为准，静态清单不证明运行正确。

## 输出物
`code-inventory.json`、`code-inventory.md`、`module-dependencies.mmd`，并给出需要人工解释的边界。

## 自检
确认路由候选与运行时 OpenAPI 覆盖测试一致；确认字典与冻结 SQL 相同；确认未将生成文件、测试或空包计入业务模块/有效源码。

## 常见错误与反例
不要只修改文档掩盖循环依赖；区分旧只读取消队列与新版独立案件处理入口；不要声称 DTO 正则扫描等价于完整 AST 或安全审计。
