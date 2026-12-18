# V11-C 代码复核与隐私边界

## 从访问者可见结果反查

|冲突|实现与复核|证据|
|---|---|---|
|私有信息被旧入口公开|Community.Settings 与 PublicProfile 分离，旧账户简介不批量导入。复核时补齐旧昵称编辑入口 PublicText 校验。公开响应不返回登录名、邮箱、详细区域，关掉简介后重新读取生效|legacyNameCannotBypassPublicTextRules、publicFieldsOptInAndPrivateLists、L|
|旧头像审批覆盖新上传|AvatarService 按用户串行，每人最多一个待审和一个通过版本。按所有者、版本与状态查图，返回 no-store。解码验证格式、尺寸与像素后重编码，回滚清理新文件|concurrentUploadsOnlyOneCanBeApproved、pendingPrivateStaleRejectedOldRetainedAndRevoked、rejectImpostors、B|
|并发重复关注或退订后推送|锁双方用户时按 ID 升序，方向主键防重复。上架只写发布事实和任务，每批 50，发送前重读关系和订阅状态|concurrentFollowAndCooldown、unsubscribeBeforeDeliverySuppressesOldNotice、D–F|
|评分经旧列表、交易或信用提前暴露|ReviewRead、ReviewRepository、ProductReadRepository 使用可见性判断。首评只允许作者查看，历史无窗口沿用旧交易可见性，未推断历史正文公开同意|noSideChannelAndAtomicReveal、oldOrderHasPrivateTextNoNewRatingOrWindow、G|
|第二条提交和到期竞争|事务取同一 review_windows 行，库时间判断截止。任务校验租约，写解锁时间与通知同事务。禁止逾期补交及伪造好评|bothRaceAndAppendRaceWithRemoval、deadlineAndLateWriterRaceDoNotDoubleNotify、H|
|回复与治理竞争|ReviewDiscussion 锁原评价。只准对应身份各发一次，隐藏须有理由，隐藏公开正文不消除已生效评分|replyAddHideAndRetainScore、expiredAddendumAndChangedConsentRejected、K|
|复合交易放大指标|主预约校验与统计统一。换物取 first_reservation_id，组合取 bundle_id 对应记录|I、J、M|
|跨账号和异步页面残留|核对身份批量查询、页面请求结果与账号切换。修正卖家页商品容器定位，补充收藏按钮边界断言|CLO 五档、mobile、N|

## 已处理问题与保留风险

- OpenAPI 同名模型覆盖旧定义，改用 AvatarDecision 和 ReviewDetail 并重新核验。卖家主页复用了旧六条上限的风险由 storefrontPagesBeyondSixAndLegacyRailStaysShort 覆盖。
- 关注断网会影响按钮状态，浏览器中断请求后实测可重新提交。原始 A/B 脚本在头像选择器处超时，修正定位后单跑 B 成功。热搜用三账号搜索可统计的“图书”验证。脚本定位和样例选择问题未当作业务通过证据。
- PublicText 只过滤已知模式。公开文字和头像仍需要人工治理，匿名不阻止作者在正文中主动披露。已分享链接受当前权限约束，无法回收已被他人保存的截图。
- 文件系统不参加 MySQL 事务。进程硬中断可能遗留无主文件，应对照对象清单盘点，不自动删除未知文件。任务租约不能承诺故障下的固定送达时间。单机测试未覆盖掉电、跨机故障与大粉丝量压测。
- 查询分页在同一排序键下按 ID 稳定排序，跨请求并发变更仍可能移动分页边界。批量身份查询避免每卡单独查身份，未将小库 EXPLAIN 当成全站固定 SQL 次数证明。见[查询计划](../database/v11c-query-plans.md)。
- 本轮是代码复核与受控回归，没有外部渗透测试、生产合规认证、实体手机矩阵或公网分享验证。
