# NeighborTrade V11-A 体验升级与验收

2026-12-14 · S26051405 孙鹏 · 基于本地 V10 开发版 `e15f951`

本轮只涉及消息中心计数、同卖家商品和卖家成交评价。V11-A 是体验升级代号，数据库仍为 V10。未改交易状态机、依赖、图片白名单、迁移、冻结交付包或 PDF。

## 1. 改动和使用方法

### 消息中心

登录普通用户后，停留在任意页面即可观察侧栏的未读数字。已有的 60 秒计时器改为 30 秒，仅在有 USER 权限且页面可见时运行。切换到后台停止计时，返回时立即刷新。保留路由变化和已读事件触发的刷新。退出、当前会话 401 或组件卸载会停止计时并使旧响应失效。未读请求遇到网络异常保留原数字，未读接口 401 静默清理会话，其他接口的过期提示保留。

计数继续调用 `GET /api/my/notifications/unread-count`，只计算已发送且未读的站内通知。30 秒是轮询间隔，后台投递、网络延迟与浏览器调度也会影响从业务操作到数字出现的时间。

### TA 的其他闲置

打开公开商品详情，在主内容下方横滑并点击物品卡片。没有其他公开可预约物品时不显示整个区域。附加请求失败不会阻断商品详情和预约操作。跳转保留原大厅筛选参数。

```http
GET /api/products?sellerId={sellerId}&excludeProductId={productId}&size=6
```

沿用原公开接口及分页响应。未传新参数时原分页、筛选和排序规则保留。两个 ID 均须为正数，排除商品时须同时提供卖家 ID。按卖家筛选每页最多 6 件，按发布时间及 ID 倒序排列。沿用大厅可见性及默认 FREE 条件，先排除当前商品再计数和分页。3 件在售含当前时展示 2 件，若当前以外还有 3 件则展示 3 件。

### 卖家成交评价

商品大厅和详情使用同一组追加字段，旧响应构造器继续可用。详情不再单独请求账户的双向评价摘要。公开账户评价接口保持原状。

| 字段 | 口径 |
|---|---|
| `sellerCompletedCount` | 该用户作为卖家的 COMPLETED 预约，商品属于该卖家且已 SOLD。含尚未收到评价的成交，每个预约计一笔。 |
| `sellerAverageRating` | 上述成交中，实际买家在成交时间或之后给该卖家的有效评价均分，保留一位小数。 |
| `sellerPositiveRate` | 有效评价中四星和五星数量除以有效评价总数，换算为百分比并四舍五入到整数。 |

有成交但无有效评价时，两个页面均显示“暂无成交评价”。有评价且全部不足四星时显示真实的 0%。买家身份收到的评价、独立换物记录不计入卖家指标。列表先分页，再按页内卖家聚合，详情复用相同 SQL 口径。

## 2. 回归验证

在 Windows 本地项目根目录执行。后端通过项目本地环境变量注入隔离账号，`TEST_DB_URL` 和 `TEST_FLYWAY_DB_URL` 均指向 `127.0.0.1:3308/neighbortrade_backend_test`，使用 MySQL 8.4.13 和 Java 17。仓库的 Maven Wrapper 位于根目录。前端使用 Node 24.21.0。

```powershell
Set-Location backend
..\mvnw.cmd -q test
..\mvnw.cmd -q -Dtest=ProductPublicApiIntegrationTest test
Set-Location ../frontend
npm.cmd test
npm.cmd run build
Set-Location ..
python scripts/run_stack.py up
```

| 范围 | 总数 | 通过 | 失败 | 错误 | 跳过 |
|---|---:|---:|---:|---:|---:|
| 任务指定的历史参考 | 471 | 467 | — | — | 4 |
| 改前后端实测 | 473 | 469 | 0 | 0 | 4 |
| 改后后端实测 | 479 | 475 | 0 | 0 | 4 |
| 改前前端实测 | 78 | 78 | 0 | 0 | 0 |
| 改后前端实测 | 82 | 82 | 0 | 0 | 0 |

- 前后 4 项跳过均来自 `LocalProductImageStorageTest`，当前 Windows 环境不支持这些测试需要的符号链接。未改断言和跳过条件。
- 公开商品接口专项 21 项全部通过，已计入后端总数。MockMvc 使用真实 Spring 服务及隔离 MySQL。通过同一事务连接的 `SHOW SESSION STATUS LIKE 'Com_select'` 读取前后增量，单件与 20 位不同卖家的 20 件商品均为 **3 次 SELECT**。未将此结果外推为大规模吞吐量结论。
- 验证 4 星计入好评、12.5% 取整为 13%、未评价成交与平均分分母分离、未评价时不显示零分。前端新增纯逻辑用例，覆盖计时、过期、无评价和真实零好评率。构建含 `vue-tsc --noEmit` 与 Vite，均成功。
- 本地日志位于忽略目录 `work/v11a-*.log`。不提交账号凭据、临时联调脚本或构建产物。

## 3. 浏览器实测

本地访问 `http://127.0.0.1:18000`，使用独立 Compose 项目 `neighbortrade-v11a` 的数据卷。使用本地演示账号文件中相同的用户名和密码，在隔离环境注册对应身份，账号 ID 由该库生成。买家、卖家分别登录独立的 Chrome 浏览器上下文。通过真实接口构造商品与交易，未修改日常演示库的业务记录。

| 检查 | 操作 | 实测结果 |
|---|---|---|
| 未读自动更新 | 卖家停留在详情页，买家在另一上下文点击发起预约 | 从点击到侧栏由 0 变成 1 用时 29.585 秒，卖家未刷新或切换路由。 |
| 离线与恢复 | 仅将卖家上下文断网 60.518 秒，买家撤回该预约 | 两次轮询失败，原数字 1 保留。恢复联网 29.487 秒后变为 2。路由未变，页面异常及错误提示均为 0。 |
| 同卖家筛选 | 当前商品另有 3 件在售、1 件待审核、1 件已下架，并有另一卖家的商品 | 仅展示该卖家另外 3 件，按最新优先排列，点击进入对应商品。另一卖家只有 1 件时整块隐藏。 |
| 移动布局 | 浏览器切换为 390 × 844 视口 | 横滑区内容宽 666 像素、可视宽 358 像素，文档宽 390 像素。 |
| 无评价 | 注册后、成交前查看大厅和详情 | 两处均显示“暂无成交评价”。 |
| 已成交 | 通过真实接口完成 5 件样例的预约、接受、约定、双方确认成交和买家评价，给出四条 5 星、一条 3 星 | 大厅显示“5 笔成交 · 好评率 80%”，详情显示“已成交 5 笔 · 平均 4.6 · 好评率 80%”。 |

快速批量准备第 4 笔成交时，读取约定列表遇到一次 Nginx 429。保留已完成记录，临时验收脚本把后续请求间隔调到至少 120 毫秒后继续成功。没有调整产品限流。401、隐藏和卸载清理通过前端逻辑测试及源码核对，未把这些场景记作真实会话过期或设备休眠测试。

联调完成后已停止隔离 Compose 项目、保留数据卷，并停止本轮启动的 3308 测试实例。原有 `neighbortrade` 项目已通过 `python scripts/run_stack.py up` 重新构建启动，分类、3 条页面路由及 3 条鉴权检查通过。原演示库的 seller 和 buyer 也已分别通过 Chrome 登录并加载大厅。本轮未更新公网服务器。

## 4. 建议但未做

支付托管、物流、IM 聊天、推荐流、缩略图尺寸参数、AI 定价、实名认证均留待独立评审。图片继续通过现有 SecureImage 和 imageBlob 规则读取。若以后引入缩略图参数，需同时评审服务端和两处客户端白名单。

## 5. 变更清单

| 仓库相对路径 | 变更 |
|---|---|
| `frontend/src/App.vue` | 绑定角色、页面可见性、路由和过期事件，卸载时释放监听与定时器。 |
| `frontend/src/core/unread.ts` | 管理可见登录态下唯一的 30 秒定时器。 |
| `frontend/src/core/unread.test.ts` | 用虚拟时钟验证启停、恢复刷新与清理。 |
| `frontend/src/core/api.ts` | 仅给未读请求的会话过期事件附带静默标志，保留图片校验。 |
| `frontend/src/core/request-lifecycle.test.ts` | 验证未读请求收到 401 时清除凭据并静默通知。 |
| `frontend/src/core/models.ts` | 为商品追加可选的卖家统计字段。 |
| `frontend/src/core/sellerTrust.ts` | 共用徽章格式化，区分无评价与真实零好评。 |
| `frontend/src/core/sellerTrust.test.ts` | 验证两种文案、缺失值和零好评率。 |
| `frontend/src/views/MarketView.vue` | 在大厅卡片中展示卖家成交与好评率。 |
| `frontend/src/views/ProductView.vue` | 展示同卖家横滑卡片和卖家徽章，移除重复的账户评价请求。 |
| `backend/src/main/java/com/neighbortrade/module/product/controller/PublicProductController.java` | 为公开列表接收两个可选的 ID 参数。 |
| `backend/src/main/java/com/neighbortrade/module/product/domain/PublicProductQuery.java` | 透传卖家与排除商品条件，保留旧签名。 |
| `backend/src/main/java/com/neighbortrade/module/product/dto/PublicProductSummaryResponse.java` | 为列表追加统计结果并兼容旧构造器。 |
| `backend/src/main/java/com/neighbortrade/module/product/dto/PublicProductDetailResponse.java` | 为详情追加同口径统计结果并兼容旧构造器。 |
| `backend/src/main/java/com/neighbortrade/module/product/service/PublicProductService.java` | 校验参数，限制卖家查询页大小及排序，在可见性确认后读取详情指标。 |
| `backend/src/main/java/com/neighbortrade/module/product/repository/ProductReadRepository.java` | 复用公开可见性、按页聚合成交和评价，并共享统计 SQL。 |
| `backend/src/test/java/com/neighbortrade/module/product/ProductPublicApiIntegrationTest.java` | 新增 6 项 MySQL 集成测试，覆盖卖家筛选、隐藏、排序、评分和查询次数。 |
| `docs/quality/v11a-ui-polish.md` | 记录决策、验证步骤、实测数据、限制与文件清单。 |

三个实现提交为 `dc33a85`、`fdd502d`、`5d30aed`。文档独立提交。按负责人确认，推送包含此前已在本地 main 上的 22 个提交。未重写已有历史。

提交前仅文档尚未跟踪。以下为 `git status --short` 在本页创建后、暂存前的原始输出。

```text
?? docs/quality/v11a-ui-polish.md
```
