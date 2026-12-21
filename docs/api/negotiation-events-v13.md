# V13 聊天与通知

R1 不新增帧。聊天与通知共用未读刷新窗口，跨设备仍以 HTTP 拉取为准。见 [R1 契约](v13r1.md)。

沿用 [V12 十种服务端帧](websocket-protocol-v12.md)，包括连接就绪与 pong，没有增加新的帧类型。发送成功后产生 CONVERSATION_UPDATED。收到信号用 HTTP 补拉消息。推送内容不能直接授权交易。

系统卡片由 CommerceCards.project 写入，ChatMessages 查询 dealId、dealTurn、offerAmount、offerAuthor、offerState、offerExpires、dealRevision、dealTrade，需求响应关联 demandId。拒绝、过期、撤回后历史轮次保留，按钮按当前授权与期限显示。客户端普通消息不能提交这些字段作为正式命令。站内通知与聊天更新分别承担未读计数和视图刷新。任务失败会重试，过时的提醒在发送前复核。
