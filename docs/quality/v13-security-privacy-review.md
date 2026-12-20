# V13 审查与边界

|对象|检查及处理|证据|
|---|---|---|
|伪造与代操作|普通消息不能产生正式报价，服务核对双边身份、收件人、轮次、版本及期限。|ChatMessages.Draft、CommerceCards.project、control|
|重复预约和部分成交|商品编号升序锁定、候补复核、占用唯一、请求号及指纹重放，失败回滚。|tenBidders、waitingBuyerHasPriority、overlap、fallback|
|私价及公开价|公开详情不带底价，公开价格事件只随重新上架变化。核对取消后保持 130 元。|ABC、devices、more、receiptAndStatistics|
|历史资源|已售物品不再暴露无效公开封面，报价查询复用 PUBLIC_VISIBILITY_SQL。|修正前 404，修正后 devices 复测通过|
|求购审核与响应|响应须本人商品，审核不能处理自己的需求。旧版响应不能授权读取新草稿。图片经校验后存储。|DemandService.act、view、save，publishRespond、demandAudit|
|凭证|交易双方与受派案件管理员可以查询。无地址和明文账号，下载不缓存，版本用于核对内容。|TradeReceiptService、TradeReceiptController、PDF 提取和案件浏览器核验|
|账户和推送|会话变化丢弃旧请求，推送只提示刷新，不把待处理数重复计为未读。|api.ts、App.vue、两设备接受测试|
|运行边界|进程内限频不跨实例，聚合筛选存在扫描成本。应用级快照保护不能替代外部防篡改存档。|NegotiationService.rate、SellerAnalyticsService.offers|

未做生产配置、跨实例压测、真实支付、外部短信和第三方安全认证。未取得公网、实体移动设备与全量人工审查证据。
