# V19 回归与发布检查

[第二轮专项复验](v19-r1.md)补充登录接口对照、消息恢复、移动端、导出与百炼联调。最终发布结果见交付目录 17-V19-R1。

|检查|V18|V19|
|---|---|---|
|Windows 后端|619 项，615 通过，4 跳过|620 项，616 通过，0 失败，0 错误，4 跳过|
|JaCoCo 行|87.39%|7716 / 8829，87.39%|
|分支|67.78%|4429 / 6530，67.83%|
|Vitest|182 通过|29 文件，182 通过，类型和生产构建通过|
|Prettier|38 份提示|首轮 38 份提示，第二轮全部通过|

隔离 MySQL 8.4.13、JDK 17.0.20、Node 24.21。第一次使用 3319，受保护测试拒绝目标，且迁移身份无测试触发器权限，共 245 错误。只给本轮测试库的迁移身份补充 TRIGGER，原测试保护不变。将专用测试卷挂到 3308 容器重跑。测试完成恢复原 3308 容器。运行前需要 TEST_DB 和 TEST_FLYWAY_DB 两套 URL、USERNAME、PASSWORD 与测试 JWT_SECRET，不得指向业务环境。

```powershell
.\mvnw.cmd -q -f backend/pom.xml -Pcoverage verify
python scripts/test_repository_check.py
python scripts/test_deployment_helpers.py
python scripts/test_production_preflight.py
python skills/project-scaffold/scripts/scaffold.py --root . --check
python skills/arch-doc-sync/scripts/inventory.py --root .
Set-Location frontend
npm.cmd ci --no-fund --no-audit
npm.cmd test -- --maxWorkers=2
npm.cmd run build
.
ode_modules\.bin\prettier.cmd --check src vite.config.ts
```

仓库、部署、预检分别 3、16、22 项通过。38 份迁移核验无变化。运行时导出与 OpenAPI YAML 解析后相同，237 条路径、269 项操作。聊天协议无变更。例 `GET /api/products?size=12&intentType=GIFT&minPrice=0&sort=price_asc`，仍使用 content 和 totalElements。

## 缺陷与风险

|编号|等级|影响及原因|处置与复验|
|---|---|---|---|
|Q19-1|P2|V18 短页重复过滤计数|e44739e，满页 1 件及 20 件均 3 次 SELECT，非空短页少一次，越界总数正确|
|Q19-2|P2|V18 移动导航关闭后仍可能进入焦点顺序|2c80ba9 加跳转和焦点，首次开菜单焦点仍在按钮，c03cd4d 修复。320px 按键复验通过|
|Q19-3|P2|V18 未延迟公开封面，互动计数旧响应可能覆盖新状态|2c80ba9。Chrome 滚动后 12 张封面均已加载，原鉴权不变。受保护 Blob 暂无带宽收益|
|Q19-4|P3|V19 对账脚本把无报表时的平均时长转成浮点数|工作区脚本保留 NULL 后复核成功，业务代码未改|
|Q19-5|待评估|单机并行构建会影响长尾数据|以交付目录独立复测为准。不可将某一路由收益外推到其他页面|

[场景与边界](v19-verification.md) · [架构](../architecture/v19.md)。发布须核对同 SHA CI、恢复、归档和所有必要证据。未完成的场景不计通过。
