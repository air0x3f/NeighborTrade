# V13 功能和需求追踪

|功能|服务|页面或组件|数据|证据组|实际结论|
|---|---|---|---|---|---|
|1 商品议价模式与一口价设置|ProductManagementService|ProductFormView/ProductView|products|A|主路径已验证|
|2 买家正式出价|NegotiationService|OfferDialog|offer_rounds|B|主路径已验证|
|3 卖家接受、拒绝及还价|NegotiationService|DealActions|negotiations|CF|主路径已验证|
|4 多轮价格协商状态机|NegotiationService|NegotiationsView|offer_rounds|C|主路径已验证|
|5 报价有效期及自动失效|NegotiationService|OfferCard|scheduled_tasks|G|任务通过，浏览器过期未单测|
|6 报价撤回与议价终止|NegotiationService|DealActions|negotiations|F|主路径已验证|
|7 聊天正式报价卡片|CommerceCards|ChatRoom/OfferCard|chat_messages|BUV|主路径已验证|
|8 我的出价与收到的报价|NegotiationService|NegotiationsView|negotiations|B|主路径已验证|
|9 议价成功自动生成正式交易|ReservationService|TradeView|reservations|DHI|主路径已验证|
|10 最终成交价格及不可变价格快照|TradeReceiptService|TradeProof|negotiation_items|DE|主路径已验证|
|11 同卖家多商品组合议价|PriceAllocation|ProductView|reservation_bundle_items|JK|主路径已验证|
|12 公开降价及议价关系协调|NegotiationService|ManageProductView|listing_prices|L|主路径已验证|
|13 求购信息发布与求购大厅|DemandService|DemandsView|demands|M|主路径已验证|
|14 求换信息发布与求换大厅|DemandService|DemandForm|demands|OP|主路径已验证|
|15 求购求换响应及商品匹配|DemandLinks|DemandsView|demand_replies|NOP|分类、同城、预算匹配，交接由双方确认|
|16 交易进度时间轴|TradeReceiptService|TradeProof|trade_arrangements|Q|主路径已验证|
|17 交易确认单及交易凭证|ReceiptPdf|ConfirmationView|reservation_snapshots|RST|主路径已验证|
|18 价格协商历史|NegotiationService|NegotiationsView|listing_prices|CL|价格和轮次可查，公开历史上限 100|
|19 议价通知及消息中心整合|OfferDelivery|MessagesView|notifications|BU|站内通知，未重演所有断线时序|
|20 卖家议价经营分析|SellerAnalyticsService|NegotiationAnalytics|negotiations|W|已核对核心金额，未逐指标对账|

对应 [A 至 X 验证方式](v13-verification.md) 和 [回归数字](v13-regression-report.md)。页面与 API 共同构成流程，测试组不表示所有边界都已覆盖。
