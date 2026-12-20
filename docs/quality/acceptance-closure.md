# 最终验收缺口修复与复核

## V13 版本说明

以[功能与证据组](v13-acceptance-checklist.md)、[回归结果](v13-regression-report.md)和[安全审查](v13-security-privacy-review.md)为当前依据。未核验项保留，不能由旧版测试替代。

## 历史记录

## V12 · 2026-12-19

本轮新增聊天、平台记录与实时未读。[18 项矩阵](v12-acceptance-checklist.md)和[自审限制](v12-security-privacy-review.md)为最新证据。

---

日期：2026-12-09。用户在只读审查后授权“缺少的部分，直接补齐”，并单独批准交易意向六列迁移。本记录依据当前源码、真实MySQL测试、当前容器和浏览器结果，不将历史报告当作本次运行结果。

## 已修复的代码缺陷

| 编号 | 原问题 | 当前状态 | 实现证据 | 本次验证 |
|---|---|---|---|---|
| D01 / P1 | 已被申诉撤销的旧责任仍能创建处罚 | PASS | GovernanceCaseService.currentDecision/requireCurrentDecision；PunishmentService.propose/approve | supersededViolationCannotCreateAnotherPunishment；永久限制独立复核及原有申诉处罚回归 |
| D02 / P1 | 多轮复审仍从旧决定推进，允许重叠复审 | PASS | AppealService.requestReexam/latest；AssociationService.requestReexam | threeChangingReexaminationRoundsFollowTheLatestDecision；aSecondActiveReviewCannotBeOpenedOnTheSameResponsibilityChain；关联复审既有全链路 |
| D04 / P2 | 部分结果未通知双方、关联复审详情缺结论 | PASS | AppealService.notifyParties；AssociationService.reviewAppeal/resolveReexam/reexamDetail；GovernanceNoticeService.validRecipient | 三轮复审每轮2条SENT通知；associationReviewApiPreservesBasisAndPublishesBothFinalNotices；案件责任记录另给对方案件提示，不替其错误开启申诉期 |
| D05 / P2 | 前端填写的关联申诉/复审判断依据被忽略 | PASS | GovernanceController.AssociationReview；GovernanceDetailView | 真实HTTP入口检查governance_outcomes保留distinct basis；相同DTO用于两类关联审核接口 |
| D06 / P2 | 已审核材料被重复请求写入相反审计 | PASS | EvidenceService.review在父对象锁后锁证据并检查当前状态、条件更新 | evidenceReviewReplayCannotWriteAContradictoryAudit验证相同结果幂等、相反结果409、仅一条审计 |
| D07 / P2 | 换物历史固定100条截断 | PASS | ExchangeService.mine分页及count；ExchangeController；ExchangesView | exchangeHistoryCanReadBeyondOneHundredRecordsWithoutLeakingOtherUsers：101条、跨页、他人为空、非法分页拒绝 |
| D08 / P2 | PDF只检查文件头 | PASS | EvidencePdfValidator使用PDFBox严格解析、完整结尾、页数和主动内容检查、解码大小上限；EvidenceService调用 | 4项PDF测试：正常静态接受、伪头拒绝、脚本/零页拒绝、截断拒绝；不声称已作恶意软件扫描或对所有PDF攻击的证明 |
| D09 / P2 | API接受没有执行效果的预留处罚类型 | PASS | PunishmentService仅接受3类已实现限制，DDL预留值不改 | unsupportedPunishmentTypesAreRejectedWithoutCreatingFalseEffects；不把预留WARNING/CONTENT_REMOVAL宣称为已实施能力 |
| D11 / P2 | 不存在的复审ID被当成内部不变量错误 | PASS | GovernanceCaseService.reviewKind先检查真实存在性 | missingReviewKindIsNotFoundRatherThanAnInternalInvariantFailure返回404；歧义ID仍告警拒绝 |

源码位置统一位于 backend/src/main/java/com/neighbortrade/module，测试分别在integration/FullScopeIntegrationTest、module/dispute/service/EvidencePdfValidatorTest及module/product/ProductManagementIntegrationTest。所有上述测试均在最终全量回归执行，未删除失败测试、未降低断言。

## 已补齐的功能与交付材料

| 缺口 | 当前状态 | 证据与边界 |
|---|---|---|
| 出售/赠送/交换独立数据、选择、筛选 | PASS | V9只加六列；TradeIntent校验；商品前后端与公开过滤；GIFT价格0、EXCHANGE条件必填，有服务和数据库两层约束 |
| 两类快照交易意向 | PASS | 普通预约和双商品换物快照同事务复制意向/条件，测试修改源商品后快照仍保留原值 |
| 纯交换普通预约门禁 | PASS | ReservationService拒绝；前端只引导完整换物，实际容器HTTP错误入口409 |
| 已完成商品安全复制重发 | PASS | ManageProductView的SOLD复制入口、ProductFormView仅复制文字并创建新ID草稿；图片需重新上传；数据库测试保留原SOLD记录，实际浏览器复制样例产生新草稿 |
| 用户及管理员手册 | PASS | docs/user/使用说明.md；docs/admin/管理员操作说明.md；说明可执行流程、状态、期限、角色、证据与运维边界 |
| 字典、API、架构与图一致性 | PASS | 本次真实information_schema：43表534列、101外键约束、190个CHECK；运行时118操作109路径；16条ADR；字典43个独立表标题 |
| D03 / P1 旧源码包缺V8/治理/完整换物 | PASS | 当前包按源码重新生成并逐文件SHA256核对，含V8/V9、完整换物及治理；外部核验见delivery-package-verification.json |
| D10 / P2 旧说明和讲稿范围过期 | PARTIAL | 当前README、手册、架构、测试记录、11页可编辑答辩稿和讲稿已更新；本人真实视频及正式签署仍需本人完成 |

## 真实验证汇总

| 类型 | 实际执行 | PASS | FAIL | ERROR | SKIP |
|---|---:|---:|---:|---:|---:|
| 后端最终全量（真实MySQL与非数据库测试合计） | 458 | 454 | 0 | 0 | 4 |
| Linux文件存储同源补验（与Windows有重叠） | 15 | 15 | 0 | 0 | 0 |
| 前端Vitest工具层 | 26 | 26 | 0 | 0 | 0 |
| 当前容器HTTP分组检查 | 7 | 7 | 0 | 0 | 0 |

另外执行vue-tsc/vite严格构建、容器镜像构建、Flyway9迁移校验、健康及SPA/401网关检查、真实浏览器交易意向和复制新ID流程。HTTP分组包含多个断言，不把它与JUnit用例混加成同一种测试数量；浏览器操作不计成自动端到端覆盖率。4个SKIP为Windows符号链接权限场景。

日志在本机work/acceptance-full-backend-final.log、acceptance-ui-tests.log、acceptance-ui-build.log及acceptance-docker-final.log；脱敏摘要、逐套件统计、迁移哈希、实际栈检查和截图在docs/quality，可随源码交付。原MySQL80/3306和原生旧neighbortrade_dev未升级。

## 尚不能由本轮代码修复完成的课程条件

| 项目 | 状态 | 原因 / 下一步 | 是否需要结构迁移或批准 |
|---|---|---|---|
| 教师可访问公网环境、域名与TLS | BLOCKED | 尚无云服务器/IP/域名/凭据；本机127.0.0.1不可冒充公网。按既有云端路线准备服务器后才能部署和实测 | 不需本次数据库新结构；购买、账号和公开暴露需负责人实际选择及授权 |
| 本人5–8分钟连续操作口播 | BLOCKED | 已提供当前范围讲稿；工具无法代表本人理解或冒充本人连续演示 | 本人录制，不涉及迁移 |
| 选题审批、原创性声明及答辩理解 | BLOCKED | 教师及本人真实行为，不能代签 | 本人/教师确认 |
| ≥25次且覆盖≥6周的真实Git历史 | UNVERIFIED | 当前交接目录无可证明的长期历史；不能补造过去的提交 | 应提交真实已有仓库或如实解释，今后正常维护 |
| 远程CI、性能与恢复实测 | UNVERIFIED | Windows全量仍明确记录4跳过；Linux存储15项单独通过。本次没有远程CI或持续压测/恢复计时 | 后续独立环境验证，不需要本次结构迁移 |

当前代码可以本机课程演示和继续扩展；在公网、本人演示及课程签署等条件尚缺时，不声称整个课程最终验收已经通过。IN_APP之外的邮件/短信、支付托管、实物鉴真和多物对多物交换仍是后续版本，未用数据库预留枚举冒充实现。

## 2026-12-10 前端请求可靠性补充

补齐旧请求迟到401不能注销新登录、跨会话私有响应丢弃、初始化用户请求不能覆盖后续登录、请求与响应体30秒超时、图片取消和证据下载保护、网关429提示、异常响应格式处理，以及登录表单重复提交保护。新增27项工具层回归，前端共53项全部通过，严格构建通过。原始17项问题复现用例在修复前14失败、3通过，修复后全部通过。详情见[前端请求验证](frontend-request-verification.md)。本轮不涉及数据库结构、系统设置或运行容器更新，未将工具层测试记为浏览器或数据库测试。
