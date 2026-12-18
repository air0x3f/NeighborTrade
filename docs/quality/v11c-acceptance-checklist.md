# V11-C 需求分析、功能结构与追踪矩阵

买家希望在交易前了解对方履约表现，卖家希望订阅者看见新品。双方都需要在不受对方评分影响的条件下表达意见。管理员需能处理不当内容且保留真实交易统计。按身份与资料、关注与动态、评价与信用三个场景组织 14 项能力。参阅[结构图](../architecture/images/36-community.svg)、[五视图](../architecture/user-community-credit-v11c.md)、[接口](../api/v11c.md)。

|功能名称|后端|前端|数据库|自动化测试|真实联调|完成状态|
|---|---|---|---|---|---|---|
|头像上传及管理|AvatarService|AvatarUploader、AvatarPreview|avatar_versions|C 并发上传、伪图、尺寸、版本替换|B 拒绝再通过|通过|
|个人中心及资料|CommunityService、ProfileService|PersonalHub|community_profiles、users|C 旧昵称校验|A 保存刷新|通过|
|公开主页|PeopleController|PeopleView|community_profiles|C 字段授权|C、L 游客和他人|通过|
|卖家商品主页|PublicProductService、ProductReadRepository|SocialProducts|products|C 超过六条与旧推荐栏|C 筛选返回|通过|
|关注及取消|CommunityService|FollowButton|user_follows|C 竞争和冷却|D 断网回滚、互关|通过|
|关注与粉丝列表|PeopleController.members|MembersPanel|user_follows|C 私有列表|D 两个方向|通过|
|动态与上新提醒|SocialNotices|SocialView、SocialProducts|community_publications、scheduled_tasks|C 取消和禁用|E、F 推送开关|通过|
|公开交易评价|ReviewRead.published|ReviewCard|review_details|R 公开过滤|G、H、K 访客读取|通过|
|多维评价|ReviewService|ReviewComposer|review_details|R 维度与标签|G、I、J 双方提交|通过|
|双盲与到期|ReviewPeriods|ReviewCenter|review_windows|R 并发提交和超时竞争|G、H、I、J|通过|
|回复与追加|ReviewDiscussion|ReviewCard、ModerationView|review_messages|R 重复、隐藏、期限|K 回复与追加|通过|
|交易表现与信用|PublicCredit|PeopleView|reviews、reservations|R 阈值和泄露检查|M 首单及样本门槛|通过|
|个人隐私设置|CommunityService|PersonalHub|community_profiles|C 授权、限制状态|L、N 关闭、恢复、切号|通过|
|分享与跨页身份|PeopleController.identities|PersonLink、ProfileShare|users、avatar_versions|C 可见性与前端逻辑|A、B、C、O 解码二维码|通过|

C 为 CommunityIntegrationTest，R 为 BlindReviewIntegrationTest。类名对应 backend/src/main/java/com/neighbortrade/module 下的 product/engagement、review/community 等包，组件在 frontend/src/components 或 views。C 和 R 各 12 项含参数化用例。表中的通过指本地样例及所列断言，不代表每个边界均有浏览器自动化，实际证据见[联调](v11c-verification.md)、[回归](v11c-regression-report.md)、[审查及剩余风险](v11c-security-privacy-review.md)。
