# V12 需求分析、功能清单与追踪矩阵

目标用户仍是全国普通社会用户。买卖双方从闲置物品或既有交易发起沟通，管理员只因具体任务查阅有限材料。所有 V11-C 交易规则继续生效。下面的结论限定于本机演示和明确列出的测试。自动化包括 [MySQL 集成测试](../../backend/src/test/java/com/neighbortrade/module/chat/ChatIntegrationTest.java)、[前端逻辑测试](../../frontend/src/core/chat.test.ts)和[Chrome 脚本](../../scripts/qa/v12.cjs)。编号对应[实测记录](v12-verification.md)。

|功能|后端|前端|数据库|自动化测试|双用户联调|结论|
|---|---|---|---|---|---|---|
|01 即时私聊|ChatMessages.state/send|ContactLink、ChatRoom|chat_threads、chat_members|同时首发唯一、空会话|A|通过|
|02 实时通信|ChatSocket|chat.connect|chat_events|握手、过期、重放、来源与心跳|A、F、G|通过，单节点|
|03 统一消息中心|ChatController、NotificationController|ChatNav、ChatView、MessagesView|成员与 notifications|未读接口、通知跳转|E、T|通过|
|04 文字与表情|ChatStore.text|输入区、表情面板|chat_messages.body|空白、上限、输入法、幂等|A、D|通过|
|05 私有图片|prepare、file|ChatImage、上传预览|chat_media|越权、大小、撤回、保护与回收|C|通过，未实测所有拖放设备|
|06 商品卡片|product、messages|ChatPicker、SecureImage|card、product_id|快照、下架与越权|B、Q|通过|
|07 交易关联|TradeTimeline|交易进度与预约关联|trade_id、client_key|系统事件不可撤回且无重复未读|Q|预约通过，组合及换物提示未逐个走页面|
|08 顺序与回执|advance、mark|delivery、ordered|seq、delivered、read_seq|并发、乱序、关闭回执|H、I|通过|
|09 离线补拉|messages|ChatRoom.sync|uq_seq|千条与重连|E、F、G|通过|
|10 快捷回复|ChatStore.save|ChatSettings|phrases、version|偏好冲突、模板|D|通过|
|11 引用和撤回|recall|引用定位与撤回|quote_seq、recalled|时限、并发与摘要遮蔽|J、P|通过|
|12 搜索和历史|search|ChatView、goTo|成员与消息范围|关键字撤回、游标|J、K|通过，关键词查询非全文索引|
|13 置顶免打扰隐藏|flags|会话设置|pinned、muted、hidden|个人切换与新消息唤醒|L|通过|
|14 黑名单|block、CommunityService|设置和个人主页|chat_blocks、user_follows|重复拉黑、并发发送|M|通过|
|15 举报|ChatSafety.report/process|ChatReports、ChatRecords|chat_reports、chat_records、chat_audit|授权、并发领取、重复处理|N|通过|
|16 案件举证|ChatSafety.submit、EvidenceService|ChatEvidence、ChatRecords|evidences、chat_records|范围、冻结与撤回竞争|O、P|初次举证窗口通过|
|17 隐私与防骚扰|permitted、ChatMessages|ChatSettings|chat_settings、关系表|身份、频率与关系变化|R、S|通过，声音受浏览器授权影响|
|18 跨端未读|summary、markAll|App、ChatNav|成员游标、原站内通知|未读不回退、批量与发送竞争|E、H、I、S|通过|

没有将普通 IM 的“可以”转换为报价、修改售价或自动履约。支付、物流和交易价格协商仍不在本版范围。
