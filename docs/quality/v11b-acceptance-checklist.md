# V11-B 需求追踪与验收用例

后端路径基于模块 product/engagement，测试类为 backend/src/test/java/com/neighbortrade/module/product/EngagementIntegrationTest.java。前端测试入口为 frontend/src/core/engagement.test.ts。字母对应[真实操作记录](v11b-verification.md)。通过范围限本轮隔离环境。

|编号|需求与验收条件|后端与数据库|页面|验证及结果|
|---|---|---|---|---|
|FR23|他人公开商品能收藏，重复写与并发只留一条，批量只作用本人|EngagementService、product_favorites|MarketView、ProductView、SavedView|A、G，四线程屏障，失败回滚及批量参数，均通过|
|FR24|重复访问置顶，超过 500 淘汰最早，清理与停记独立|EngagementService、product_footprints、browsing_preferences|SavedView、AccountView|C、G，真实库第 501 件及已售脱敏通过|
|FR25|历史去重到最近 20 条，切换账号不会混用|DiscoveryService、search_history|SearchBox|G、第二浏览器和游客清空通过|
|FR26|三人分类词门槛，敏感词不公示，补全只读公开标题，过期响应丢弃|DiscoveryService、search_samples|SearchBox|三账号热搜、方向键与 Esc、Vitest 竞态通过|
|FR27|金额和时间独立校验，不破坏组合条件|PublicProductService、ProductReadRepository、products|MarketView|B、零价、超精度、负数、25 小时在一天外三天内均通过|
|FR28|卖家不计，访客和用户去重，删除足迹不改统计|EngagementService、product_view_guards、product_activity_daily|大厅、详情、我的发布|C、F、并发及窗口测试通过|
|FR29|分享仅含公开路径，二维码及卡片可解码|现有公开商品及图片接口|ProductShare|H 及三种屏宽通过，未向外部应用发送|
|FR30|可预约同分类，排除本人商品来源卖家、当前项、非公开和已占用商品|DiscoveryService、公开商品与预约表|ProductView|E、排序过滤及请求失败降级通过|
|FR31|只在公开降价后提醒，关闭、涨价、同价、赠送、冷却或重复任务不多发|ProductPriceAlerts、product_price_events、原通知任务表|详情、收藏、MessagesView|D，任务失败重试、关闭抑制与 24 小时冷却通过|
|FR32|仅本人可见，正确合并候补、组合及换物|SellerAnalyticsService、预约关联表及日统计|MyProductsView、AnalyticsView|F、非本人拒绝、混合场景普通/候补/组合/换物各 1、完成 2 通过|

回归范围覆盖原有交易、审批、争议、通知、鉴权及图片存储。跨浏览器上下文不等于跨真实设备。大流量及跨网络场景不在本次本机通过范围。详见[回归数字](v11b-regression-report.md)。
