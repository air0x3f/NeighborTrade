# NeighborTrade 项目Skill包

三个Skill均包含YAML前置元数据和适用场景、前置条件、执行步骤、项目强制约束、输出物、自检、常见错误七节。它们是项目内技能源码，未安装到全局账户。

| Skill | 触发场景 | 可运行资产 |
|---|---|---|
| project-scaffold | 初始化规范或交付前检查冻结基线 | scripts/scaffold.py、assets/editorconfig、assets/migration-baseline.json |
| module-generator | 新接口分层参考或既有查询架构核对 | scripts/generate.py、四类Java模板 |
| arch-doc-sync | 实现后核对模块/路由/依赖 | scripts/inventory.py、生成的JSON/Markdown/Mermaid |

脚本使用Python3标准库，路径均传项目根目录；无需网络、数据库写权限或全局安装。module-generator只输出work下暂存文件，不自动整合；未知业务必须先读真实源码和契约。

实际调用见 `usage-log.md`，含首次发现依赖环和 CI 迁移白名单过期的案例。执行命令、证据及修正理由随记录交付。三个 Skill 的初版曾通过 frontmatter 校验，本轮另外执行了迁移与分层检查。
