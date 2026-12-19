# V12 运行、代理与恢复

在项目根目录打开 PowerShell。先保持 Docker Desktop 的 Linux 引擎启动。要求 Python 3.10 以上，首次构建需网络。

```powershell
python scripts/v12.py up
python scripts/v12.py status
```

等待 db、backend、frontend 均 healthy，migrate 应退出 0。首装空库且需要样例时再执行一次 `python scripts/v12.py demo`。已初始化的演示库无需再跑。入口 http://127.0.0.1:18013/ 。停止使用 `python scripts/v12.py stop`，重启执行 up，保留 .secrets/v12 与专用数据卷。启动期间几秒至数十秒可能出现代理 502，应等待健康检查完成。聊天附件存于此版 MySQL 的 chat_media。

|位置|核验|
|---|---|
|scripts/v12.py|固定 neighbortrade-v12、18013、独立凭据和镜像标签|
|frontend/nginx.conf|精确匹配 /api/chat/socket，HTTP/1.1，保留 Host 和 Upgrade，75 秒读取超时，关闭该位置访问日志|
|frontend/vite.config.ts|开发代理开启 ws，联调验证使用构建后的 Nginx|
|deploy/production/Caddyfile|保留外部域名与端口，HTTPS 站点必须使用 wss，仅有配置，未在公网部署|
|数据库|Flyway V13，独立 72 张业务表，应用无迁移权限。主机 3308 仅作隔离测试，演示站数据库无对外端口|

若 101 未出现，先检查登录、短票据和 Origin/Host，再检查两层反向代理是否传递升级头。不要在日志暴露子协议、Authorization、Cookie 或聊天内容。手机直接访问本机回环地址无效，真实异机使用应单独部署 HTTPS 域名。禁止将本分支直接连接旧版卷或生产数据库。

[协议](../api/websocket-protocol-v12.md) · [迁移与恢复](../database/v12-messaging-migration.md) · [演示](../user/双用户演示.md)
