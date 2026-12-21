# V14 验收矩阵

|编号|预期|角色、入口及前提|证据|
|---|---|---|---|
| V14-01 | 申请入校、拒绝重提、审核通过、切换常用社区、退出和停用，分别核对游客、同社区和跨社区权限。 |用户、管理员 / 我的社区 / 有效目录|通过 · SpaceController、space_members、SpaceIntegrationTest 与 Chrome 管理员审批|
| V14-02 | 仅成员商品从搜索、收藏、分享、聊天、图片和直接路由验证可见性，退出后立即失去新增访问，原交易仍可处理。 |成员、游客 / 大厅 / 专属商品|通过 · ProductVisibilityPolicy、products、GET /api/products、Chrome 分享与图片、退出后原预约完成|
| V14-03 | 选择同校区、免费赠送和毕业季专区，验证零价、分类、过期、返回页码及发布入口。 |成员 / 专区 / 活动有效|通过 · SpaceController.nearby、graduation_until、SpaceIntegrationTest 与浏览器返回、空专区|
| V14-04 | 手动定位、拒绝授权、缺少地图服务、地图点选及列表同步。用已知公共点核对边界距离、坐标系和近远排序。 |访客 / 附近 / 公共点|通过 · local.ts、SpacesView、/api/spaces/nearby、日期变更线和千件样例|
| V14-05 | 发布不同交付方式商品，确认邮寄不出现核销入口。停用点位、冲突重约，检查新旧安排生效边界。 |双方 / 约定 / 已接受|通过 · TradeArrangementService、public_spots、trade_arrangements、冲突重约与停用实测|
| V14-06 | 两个真实浏览器身份展示二维码并从图像解码核销；另做手输流程。核销后仍须双方完成。实体摄像头未测须说明。 |双方 / 面交 / 生效窗口|通过 · MeetPanel、POST /api/my/meet/{root}、二维码图像与组合手输实测|
| V14-07 | 旧码、过期码、跨交易、自己核销、并发重复、刷新竞争、错误次数限制、取消与核销竞争，核对仅一次有效写入。 |交易双方 / 核销 / 已签发|通过 · MeetIntegrationTest、meet_proofs、双线程实际 MySQL 行锁与两个真实交易串码|
| V14-08 | 组合主交易和换物双向交接，核对凭证、站内消息和案件权限。位置、认证资料及有效短码不出现在非授权输出。 |双方、管理员 / 交易记录 / 组合及换物|通过 · TradeReceiptService、MeetVerified、notifications、chat_messages、PDF 1/1/2 条与第三人拒绝|

[实测过程](v14-verification.md) · [回归结果](v14-regression-report.md) · [五视图](../architecture/v14.md)
