# 浏览器验收 A–T

2026-12-18 至 19 日。仅测试独立 V12 演示站。Chrome 无头模式下为每个身份创建独立浏览器上下文，使用真实登录页、WebSocket 和 HTTP。[自动化脚本](../../scripts/qa/v12.cjs)通过 playwright-core 和 json-bigint 执行。[准备脚本](../../scripts/qa/chat_demo.py)通过正式 API 创建样品、审核上架和履约。七个账号包括两组买卖双方、审核员及两个管理员。截图均为演示数据，右上账号区域遮盖。流程按阶段执行，部分样本已成交、举报或立案，复现应另备样品。

|编号|实际操作及核对|结论与证据|
|---|---|---|
|A|买家从详情点联系卖家，问绘本内页，卖家端收到后回复，买家看到原文。最终长会话复测双向均收到|PASS [买家](v12/screens/01-desktop.png) · [卖家](v12/screens/02-seller.png)|
|B|买家发 [商品卡](v12/screens/03-card.png)，HTTP 下架编辑并重新审核上架，卖家重新载入后同时显示发送时 88 元和当前 60 元|PASS [两种价格](v12/screens/04-price.png)|
|C|卖家通过文件输入上传演示图，买家打开大图，买家乙用相同资源 ID 收到 404|PASS [图片](v12/screens/05-picture.png)|
|D|卖家新增常用语，在另一浏览器选择、编辑并发送。测量 1440、1280、1024、768、390、320 像素页面宽度，未横向溢出|PASS [回复面板](v12/screens/06-quick.png) · [手机](v12/screens/07-mobile.png) · [窄屏表情](v12/screens/08-emoji.png)|
|E|卖家读至末尾关闭页面，买家发 5 条，重新登录列表未读 5，进入后顺序一致|PASS [离线消息](v12/screens/10-offline.png)|
|F|断开卖家网络和已建立的连接，买家继续发 3 条。恢复后重新收到就绪帧，按内容比对三条各一次|PASS [计时](v12-messaging-performance.md)|
|G|重启隔离后端，两端自动重连，旧内容与重连后的回复均只有一份，私聊未读回到零|PASS [服务重启](v12-messaging-performance.md)|
|H|仅打开会话列表时买家看不到已读，卖家进入后收到已读回执|PASS [阅读状态](v12/screens/09-read.png)|
|I|两个卖家浏览器同时看到未读，设备一阅读后设备二角标消失。再发送一条，两端都收到|PASS 脚本 I 的双上下文断言|
|J|卖家发原文，买家引用，卖家撤回，双方引用显示原消息已撤回且搜索结果为空|PASS [引用](v12/screens/11-quote.png) · [撤回](v12/screens/12-recall.png)|
|K|关键词搜索后点击命中项，核对定位高亮，再返回最新消息|PASS [搜索](v12/screens/13-search.png) · [上翻](v12/screens/22-scroll.png)|
|L|置顶、静音、隐藏，收到新消息恢复，核对原设置再取消|PASS [个人设置](v12/screens/14-settings.png)|
|M|拉黑后双方发消息均被 403 拒绝，卖家仍能进入交易中心。解除后新消息到达。未在此窗口完成整笔履约|PASS [黑名单](v12/screens/15-blocks.png)|
|N|买家选择卖家发言并举报，管理员领取、核验、处理，举报人查看反馈并确认 CHAT_REPORT_RESULT 通知|PASS [提交](v12/screens/16-report.png) · [处理](v12/screens/17-review.png)|
|O|使用 Q 的真实交易，买家发送关联信息，通过 HTTP 创建案件与分配独立管理员，卖家在本人窗口内从界面选择并提交记录|PASS [选择证据](v12/screens/20-evidence.png)|
|P|提交后买家撤回，普通界面不显示原文，承办管理员仍能核对同一条材料|PASS [案件核验](v12/screens/21-preserved.png)|
|Q|从卡片进详情预约，卖家在交易页接受，HTTP 提交约定、双方确认和完成，随后浏览器查看聊天进度与评价区。记录到 7 条系统进度|PASS [交易](v12/screens/18-trade.png) · [评价入口](v12/screens/19-completion.png)|
|R|HTTP 改为仅关注人可联系，买家乙无法发送，卖家关注后重开会话可发，再恢复隐私设置|PASS 脚本 R 的 403 与实际收信断言|
|S|买家填写草稿、退出，确认连接关闭，原页登录买家乙。无原草稿和错误会话图片，按新账号各会话求和核对导航与接口|PASS 脚本 S。买家乙有 26 条真实测试未读，不能断言所有账号都为零|
|T|验证关注、相似推荐、分享、足迹、收藏，开启降价后 88→60 通知跳转、经营数据。双盲首评未公开，互评解锁。头像拒绝再通过，公开图宽 320。治理见 N–P|PASS [裁剪](v12/screens/03-crop.png) · [审核](v12/screens/04-queue.png) · [退回](v12/screens/05-rejection.png) · [评价](v12/screens/11-compose.png)|

## 执行记录与限制

脚本阶段依次包括 A、D、I、E、G、J、L、N、Q、O、R、S、T、avatar。新站先执行 python scripts/qa/chat_demo.py P T。脚本验收使用隔离机既有 NODE_PATH 指向 work/qa/node_modules 与 frontend/node_modules。阶段 G 调用 docker restart neighbortrade-v12-backend-1，其他环境不执行。最后用 check、E、scroll 复核新消息跟随、主动上翻、重连与确认丢失。scroll 在已成功提交后中止一次浏览器响应，原号重试后 HTTP 和页面各查到一份。

运行中出现过启动期间 502、引用定位选择器误中摘要、账号切换错误期望、旧历史干扰未读基线以及图片解码影响滚动定位。分别修正后重跑。成功阶段未捕获页面未处理异常。没有以浏览器回归替代全部权限或数据库测试。未覆盖实体手机软键盘、真实外网、多实例及所有历史治理分支。截图反映各实际执行阶段，后续样品状态会发生变化。
