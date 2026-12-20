# A 至 X 联调记录

独立 Chrome 上下文通过 127.0.0.1:18014 连接 V13 代理、后端和数据库。仅使用标记的演示账号。脚本 scripts/qa/trading_demo.py seed 造样，scripts/qa/v13.cjs 依次使用 ABC、J、MN、OP、more、proof、devices。OP 后用 trading_demo.py A O J 通过业务接口双向履约。重跑用新样品，旧交易不会自动回退。Playwright Core 使用项目本地 QA 工具目录，Chrome 为本机安装。脚本含页面操作和浏览器身份下的 API 调用。ABC 37 帧，J 16，MN 20，OP 19，more 69，proof 6，devices 复测 58。帧数不是成交次数。

|组|方式|观察|
|---|---|---|
|A|API+页面|样品通过正式 HTTP 发布审核上架，浏览器查看卖家设置与买家出价入口。|
|B|页面|浏览器出价 400，卖家聊天收到卡片并查看待办。|
|C|页面|四轮金额依次为 400、470、430、450，买家接受。|
|D|页面+API|成交为 450，详情与交易凭证一致，双边交接完成。|
|E|API+SQL|第三用户订阅，成交未改动 500 标价，公开降价通知与私价分离。|
|F|API|HTTP 拒绝后另开会话撤回，核对两个终态。|
|G|MySQL 集成|隔离库推进 12 笔期限并执行真实任务，另测到期接受失败。未用浏览器等待 30 分钟。|
|H|API|两个身份报价，接受其一，另一会话失效。|
|I|API|普通预约占用后原报价失效。|
|J|页面+SQL|浏览器选三件合计 350，报价 275 再还至 300，逐件核验分摊。|
|K|API|一件被预约后组合失效，另一件仍 FREE。|
|L|API+SQL|公开 500 改为 460，重新审核上架，旧报价失效，库内有已发送降价通知。|
|M|页面|买家发布求购，审核后按标题搜索。|
|N|页面|卖家响应，买家从响应出价 90，卖家接受，关联 LINKED。|
|O|页面|求换双方选择本人商品，正式提案建立。|
|P|API|接受后有两条预约，双方确认完成，需求已满足。|
|Q|页面+API|双盲评价后查看金额、交接与评价时间轴。|
|R|页面+PDF|浏览器下载三份 PDF 并提取中文，初次 Accept 不匹配返回 500，修正后复测。|
|S|API|取消协商完成，130 元留存，状态 CANCELLED。|
|T|页面+API|正式成交进入审查，受派管理员核对 140 元。未完整演练案件裁决。|
|U|页面|卖家两个上下文，一端接受，另一端对应报价卡按钮消失。|
|V|页面|主动断网时捕获预期网络错误，联网后显示 180 元还价。|
|W|页面+SQL|数据库与看板核对两笔完成合计 750，取消 130 不计入。|
|X|自动回归|运行历史自动化套件，覆盖收藏、关注、聊天、治理和交易等。没有逐项重录全部旧版浏览器场景。|

## 实际画面

- [01-pricing](v13/screens/01-pricing.png)
- [02-market](v13/screens/02-market.png)
- [03-product](v13/screens/03-product.png)
- [04-offer](v13/screens/04-offer.png)
- [05-bid](v13/screens/05-bid.png)
- [06-counter](v13/screens/06-counter.png)
- [07-rounds](v13/screens/07-rounds.png)
- [08-center](v13/screens/08-center.png)
- [09-inbox](v13/screens/09-inbox.png)
- [10-success](v13/screens/10-success.png)
- [11-bundle-prices](v13/screens/11-bundle-prices.png)
- [11-bundle](v13/screens/11-bundle.png)
- [12-buy](v13/screens/12-buy.png)
- [13-exchange](v13/screens/13-exchange.png)
- [13-swap](v13/screens/13-swap.png)
- [14-response](v13/screens/14-response.png)
- [15-progress](v13/screens/15-progress.png)
- [16-price](v13/screens/16-price.png)
- [17-confirmation](v13/screens/17-confirmation.png)
- [18-pdf](v13/screens/18-pdf.png)
- [19-analytics](v13/screens/19-analytics.png)
- [20-mobile](v13/screens/20-mobile.png)

## 补充复核

在同一隔离栈另用两个独立 Chrome 上下文打开商品分享图、收藏、足迹、关注、评价、消息、候补与交易协调、换物、预约、卖家公开主页以及已售商品协商详情。逐页检查实际路由和主内容非空。双方互发演示文字和 PNG，核对接收端文本和图片消息数量。记录 33 个 WebSocket 帧，无非预期请求或页面错误。只检查页面可达性和这些交互，未执行全部旧版治理操作。

首次断网及改价联合演练出现失效封面 404。隔离动作后发现已售商品也会请求历史公开图，改由交易查询复用 ProductVisibilityPolicy。对新样本按协商链接定位同一张卡，复核另一设备不再提供接受按钮，断网后恢复到最新 180 元还价，重新审核后旧报价失效。复测只出现主动离线触发的预期网络错误。

确认单三组样本均检查受保护快照图片加载和下载。卖家经营分析复测近 7 天、近 30 天，按日期补零后分别断言趋势图显示 7 和 30 个点。
