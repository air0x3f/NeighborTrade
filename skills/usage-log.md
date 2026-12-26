# NeighborTrade Skill 真实使用记录

## V20

执行 arch-doc-sync 的 inventory.py --root . 并与运行时合同对照。静态清单不能替代运行时路由。

## 2026-12-19 V12

执行 project-scaffold 的只读校验和 arch-doc-sync 源码清单。26 个冻结文件一致。静态候选 203，运行时 OpenAPI 204 项，依据运行时导出更新接口文档。静态图仅反映编译依赖，另查连接握手与事务测试。

记录从 2026-12-05 开始。此前开发阶段没有这些 Skill 的执行证据，不补写历史调用。
以下为本轮 Codex 实际调用与核查记录，不冒充学生本人修改或教师批准。学生须复核并补充本人理解。

## 1. 2026-12-05：交付前初始化既有规范

- Skill：project-scaffold。
- 实际命令：`python skills/project-scaffold/scripts/scaffold.py --root .`，退出 0。
- 场景：准备容器密钥目录前检查源码边界。
- 生成物：`.editorconfig`、生成的迁移基线清单，向 `.gitignore` 追加 `.secrets` 忽略和示例配置保留规则。
- 依据：两份 V1–V7 共 14 个哈希与固定基线相同；未覆盖现有业务文件。
- 反思与修正：既有规则没有覆盖即将使用的 `.secrets`，只追加具体目录规则，避免笼统忽略所有配置。初始化成功不代表 Docker 已运行。
- 证据：`docs/quality/skill-evidence/01-scaffold.json`。

## 2. 2026-12-05：首次反向盘点发现真实依赖问题

- Skill：arch-doc-sync。
- 实际命令：`python skills/arch-doc-sync/scripts/inventory.py --root .`，退出 1。
- 生成物：6 个有代码的业务包、57 条模块路由候选及依赖清单；未把 dispute 空包计为模块。
- 发现：商品的占用判断引用预约包状态枚举，形成 product→reservation→product；商品 Repository 还引用 service 包的查询值对象。
- 反思与修正：不能把文档矩阵画成无环来掩盖源码。将共享不可变状态词汇移到 common/contract，将商品查询值对象移入 product/domain；状态值和 SQL 不改变。通知业务回调已采用显式端口适配。
- 证据：`docs/quality/skill-evidence/02-inventory-before.json`，保留了失败清单；后续重跑另行记录。

## 3. 2026-12-05：治理查询分层参考生成

- Skill：module-generator。
- 实际命令：`python skills/module-generator/scripts/generate.py --root . --module admin --feature CancellationReview --role ADMIN --route /api/admin/cancellation-reviews --output work/generated/cancellation-review`，退出0。
- 生成物：work内四类Java骨架，含Controller方法级角色约束、Service与Repository分层。
- 修正与反思：这是针对已手工实现查询的参考核对，不声称生产功能来自本模板；Repository明确抛未实现异常，不能拿空列表充数。真实实现另有分页、平台状态过滤、最新attempt和全部任务关联查询。模板未自动覆盖生产文件。
- 后续核查又发现逐文件检查存在“前三个写完、第四个已存在才失败”的部分生成风险，改为先检查全部目标再写；负向测试见06-generator-check.json。

## 4. 2026-12-05：源码修正后重新反向同步

- Skill：arch-doc-sync；实际命令：`python skills/arch-doc-sync/scripts/inventory.py --root .`，退出0。
- 修正内容：ReservationStatus移到common/contract；AvailabilityFilter、PublicProductQuery移到product/domain；更新引用。
- 结果：6个有真实代码的业务包、136个Java文件、8条模块边，无循环及Controller/Repository越层导入。
- 反思：静态正则只发现57个模块路由候选，不当作完整接口覆盖；完整OpenAPI测试使用Spring运行时映射比较58个操作。
- 证据：docs/quality/skill-evidence/04-inventory-after.json。

## 5. 2026-12-05：部署准备后只读检查冻结边界

- Skill：project-scaffold；实际命令：`python skills/project-scaffold/scripts/scaffold.py --root . --check`，退出0。
- 结果：14份V1–V7与基线一致，changed为空，密钥忽略规则齐全；未创建V8。
- 反思：只读检查不等于Docker已运行或数据库已恢复；部署的config静态校验、原生迁移和后续容器启动应分别留证。
- 证据：docs/quality/skill-evidence/05-scaffold-check.json。

## 6. 2026-12-09：验收修复后的实际源码盘点

- Skill：arch-doc-sync。实际执行 `python skills/arch-doc-sync/scripts/inventory.py --root .`，退出0。
- 结果：7个实际业务模块、167个模块Java文件、11条无环业务依赖边、117个候选路由；无分层导入违规。
- 正式接口由真实Spring运行时契约覆盖测试核对，118操作/109路径；静态清单不证明运行正确或安全。
- 修正：同步结构化交易意向V9、治理缺陷修复、当前字典、预约顺序与换物状态图；用户批准仅限六列，不包含被拒绝的原字段扩长。

## 7. 2026-12-10：修复 CI 迁移门禁

- Skill 为 project-scaffold。实际运行 `python skills/project-scaffold/scripts/scaffold.py --root . --check`，首次退出 1，因为旧允许列表只认 V1–V7。
- 改用审批范围内的 V1–V9 文件名和既有 SHA256，保留历史 SQL 字节。Git 属性固定这两套迁移的原始字节，避免不同平台换行转换。
- 重新执行初始化与只读检查，18 份迁移通过。另在隔离临时副本检查追加 V10、重命名以及任一副本内容变化会被拒绝。
- 反思：放宽规则到“至少七份迁移”会让未经批准的新增文件混入。显式名单修复发布阻断，同时保留失败检查与具名诊断。
- 证据见 `docs/quality/skill-evidence/07-course-migration-guard.json`。远程 CI 仍需真实仓库运行记录。

## 2026-12-17 · V11-B

运行 project-scaffold 的只读检查，两个目录共 22 个迁移文件一致。运行 arch-doc-sync 的 inventory.py，盘点 8 个模块包、182 个模块 Java 文件、13 条依赖边和 152 个静态候选，未报告违规。正式 OpenAPI 按运行时导出核对 153 个操作。人工补充商品到通知的依赖、个人历史和匿名统计生命周期、推荐规则、降价时序及 ADR-020 至 023。

## 2026-12-20 V13

project-scaffold 执行生成与 --check，28 项冻结文件无变化。arch-doc-sync 生成源码盘点，219 个静态候选，未发现越层依赖。动态路由以 OpenAPI 为准。

## 2026-12-21 V13-R1

project-scaffold 首次发现 V15 缺少冻结登记，补充哈希后生成并检查 30 文件。arch-doc-sync 记录 221 个静态路由候选，违规 0。运行时 222 个 HTTP 操作。
