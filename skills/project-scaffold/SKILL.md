---
name: project-scaffold
description: 在 NeighborTrade 初始化或核对已有项目规范、目录、忽略规则和冻结迁移基线时使用。适用于接手工作区、准备新环境和发布前盘点，不重建既有业务代码。
---

## 适用场景
接手已有 NeighborTrade，或在交付前检查本机工具、临时目录和密钥不会混入源码。

## 前置条件
传入包含 backend/pom.xml、frontend/package.json、database/migration 的项目根目录。Python 3 可用。
读取现有 README 和任务授权；此 Skill 不扩大业务或数据库变更范围。

## 执行步骤
1. 在本 Skill 目录运行 `python scripts/scaffold.py --root <项目根目录>`。
2. 核对两套 V1–V9 的文件名及 SHA256 与 `assets/migration-baseline.json` 一致。出现缺失、额外文件或哈希漂移时报告具体名称。
3. 初始化仅补充缺失的 `.editorconfig`、忽略规则及生成的基线清单，保留已有文件内容。
4. 用 `--check` 重跑只读检查；阅读输出，不把配置文件存在当作环境已经运行。
5. 在 `skills/usage-log.md` 记录本次实际场景、生成物和修正依据。

## 项目强制约束
- 保护已冻结的 V1–V9。新增迁移须有单独的方案和批准，届时再将新文件名及 SHA256 登记到基线。
- 不操作 MySQL80/3306。测试默认只连接独立 3308 的专用测试库。
- `.secrets`、work、.tools、target、node_modules、实际 `.env` 不进入交付包；保留示例配置。
- Controller 接收请求并调用应用 Service；事务/业务门禁在 Service，SQL 在 Repository，错误由统一 ApiResponse/异常处理转换。
- 不记录密码、令牌、图片正文和私人交接地址。

## 输出物
`docs/architecture/generated/project-baseline.json`、缺失时生成的 `.editorconfig`、必要的忽略规则。

## 自检
确认未覆盖既有源码；检查哈希、根目录及新文件列表；分别记录“已配置”和“已运行”。

## 常见错误与反例
不要清空目录后重建；不要将本机 `.tools` 或私有 `work/test-secrets.json` 打包；不要认为示例口令是可用账号。
