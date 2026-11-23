# 本地部署与验证

在本项目根目录使用Docker Desktop Linux容器模式和Python3.10+：

```text
python scripts/run_stack.py up
python scripts/create_demo_accounts.py
python scripts/seed_demo_products.py
python scripts/run_stack.py status
```

打开http://127.0.0.1:18000。只有前端映射回环18000，不映射主机数据库端口。五个演示身份（买家、卖家、审核员和两名独立管理员）的随机密码在本机.secrets/demo-accounts.json；不得提交或公开。样例商品明确标记为示意用途，不是真实交易。seed脚本亦核验固定官方日历来源，网络失败不修改业务期限。

停止使用python scripts/run_stack.py stop，保留卷与原密钥。禁止用down -v修复启动失败。首次下载依赖需要网络，没有全新机器10分钟内启动的计时承诺。

迁移目标为 V10，V1–V9 保持字节不变。V10 增加候补、交接事件、组合预约和案件分派的结构。运行账号获 47 张业务表的 DML 权限，迁移身份由独立的迁移容器使用。Shell 脚本使用 LF，换行规则由 `.gitattributes` 固定。

2026-12-10 使用本项目 Docker Compose 验证 V10 迁移、健康检查、站内路由和普通用户、管理员的 API 权限。历史浏览器全流程录制证据对应 V9，当前 V10 验证记录见 `docs/quality`。

原生3308测试只使用neighbortrade_backend_test及TEST_DB_*、TEST_FLYWAY_DB_*、JWT_SECRET；原生neighbortrade_dev仍是旧V7，未获准升级，不能用新后端直接启动它。主机MySQL80/3306不操作。

正式契约见docs/api/openapi.yaml。远程CI、TLS公网部署、灾备恢复与持续性能测试尚无验证。完整记录见docs/quality/release-verification.md。
