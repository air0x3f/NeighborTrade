# V19 本轮实测及边界

以下数据取自本机 neighbortrade-v19 合成样例。Chrome 为桌面无头浏览器模拟视口，接口测试经回环地址，MySQL 集成测试另列。每项证据位于交付目录 07 的同名日志或后端套件表。

|编号|成功及拒绝路径|证据与限制|
|---|---|---|
|01|大厅、赠送加价格组合筛选，1、10、30、50 并发，预热后各三轮。短页少一次查询，越界页总数仍精确。|MarketProbe、ProductPublicApiIntegrationTest、CSV。未测路径不推算吞吐|
|02|买卖双方经 API 发布、审核、上架、接受、安排及双方确认，另验取消。收藏降价、关注、盲评、救济分套件检查。|flows、fulfill、EngagementIntegrationTest、BlindReviewIntegrationTest、FullScopeIntegrationTest。未完整录制一条移动端全链路|
|03|出售、赠送、组合、换物完成，另一笔协商取消。仪表盘、独立 SQL、CSV 和 XLSX 同一窗口均为 4 笔完成交易、6 件、114 元，换物价值不计入。竞争与拒绝由数据库用例复核。|measured、TradingIntegrationTest、SwapSetTest、TradeCoordinationIntegrationTest|
|04|两个合成账号交替发送 44 条。以相同请求标识重投首条，40+4 翻页，缺失与重复均为零。附件举报后撤回，举报仍可查询，拉黑后发送 403。|chat、matrix、ChatIntegrationTest。四上下文吊销一个设备，HTTP 探测 31ms，WS 关闭 334ms。旧票据与过期票据拒绝，仍有效设备重连成功。重投模拟确认丢失，未真实截断 TCP|
|05|交接、社区访问与凭证复用由 SpaceIntegrationTest 和 MeetIntegrationTest 覆盖。|地图回退、真机扫码和手工位置检查未全量重演|
|06|运营导出两种格式 200，普通用户 403，撤销后 401，重新登录旧票据 404。重置凭据不可重复使用。AI 拒绝授权后 403。|live、matrix、measured。无外部模型调用，未以本地替身宣称云服务通过|
|07|首次迁移与后续同卷启动，独立无网络 MySQL 从备份恢复。32.3 秒，版本记录、账号、商品、预约、已完成预约、消息分别为 19、14、116、9、6、2。|restore。此为后续消息演练之前的快照。V18 以来无结构差异|
|08|大厅和找回页优化前后 1440、1024、768、390、320 均无文档横向溢出，安全中心五档复查。跳过导航、菜单首焦点、Esc 返回、滚动载入 12 张封面通过。|before-ui、final-ui、keys2、sessions。CSS 放大 200% 未溢出。未以此替代浏览器原生缩放、实体机软键盘和跨浏览器验收|
|09|通过项按真实脚本记录，性能波动、未完成的设备和场景由交付说明列出。|不以单个成功套件或旧版报告代替全阶段确认|
