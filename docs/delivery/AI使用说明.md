# AI使用说明（本人待复核）

项目：NeighborTrade　S26051405 孙鹏　更新日期：2026-12-10

完整换物、平台治理、法定日历、结构化交易意向和前端请求修订均有 Codex 辅助。学生需核对关键设计和修改案例，补充本人实际参与的内容，再提交本人声明。

## 工具与用途

本次账号交接后由Codex承担交接阅读、后端和前端实现/修订、SQL与权限核查、真实MySQL测试、CUA浏览器联调、Skill脚本、图表、接口和提交材料生成。此前存在GPT沟通与源码，本轮无法可靠重建每行历史作者，不虚构早期人工开发记录。图表由PlantUML生成；PDF用ReportLab排版；答辩稿采用可编辑原生演示工具，页面图表与表格仍可编辑。未替本人发消息、代签教师意见或制造六周Git记录。

## 生成比例的诚实估计

本轮新增和重构的代码大部分由Codex编写，按编辑过程估计90%–100%，这不是精确逐行作者归因。全项目源码的AI比例无法从无Git历史的交接目录可靠测量，学生应核对旧版交接材料后补充范围，不能直接宣称“全部独立手写”。有效代码行数统计仅衡量规模，不能作为作者比例证明。

## 三个可核对的初版与终版案例

以下修订均由Codex在本轮检查/测试中完成，供本人复核解释；在本人确认前，不能称作“孙鹏亲手修改AI代码”的证据。

### 案例1：可空SYSTEM关联被错误映射为0

初版片段（NotificationRepository）：
```java
rs.getLong("business_id")
```
终版片段：
```java
rs.getObject("business_id", Long.class)
```
原因：JDBC getLong对SQL NULL返回0，若不检查wasNull会把SYSTEM通知的空关联伪造为业务ID0。终版保留Long空值；响应OpenAPI标记nullable，并增加真实通知查询测试。不能把这次变化解释成更换业务主键。

### 案例2：商品与预约的真实包依赖环

初版依赖：
```text
product -> reservation.domain.ReservationStatus
reservation -> product
```
终版依赖：
```text
product -> common.contract.ReservationStatus
reservation -> common.contract.ReservationStatus
reservation -> product
```
另将商品Repository引用的AvailabilityFilter/PublicProductQuery从service移到domain。不是只改文档箭头；实际import已更改，arch-doc-sync首次失败和修正后成功的两份JSON保留，七业务包十一条边无环，后端完整测试通过。

### 案例3：固定睡眠没有稳定制造真实1205

初版测试的锁持有者在Thread.sleep(1500)后释放；调度差异可能使请求晚到，从未发生预期1205，清理/复制次数断言偶发失败。
```java
Thread.sleep(1500);
blocker.rollback();
```
终版以CountDownLatch观测实际失败事务已进入文件清理，再释放真实JDBC行锁；清理侧等待锁释放后再允许完整事务重试。终版不是Mock数据库异常，也不是盲目加长sleep。真实MySQL的回滚、补偿清理及第二次复制被一起验证。

### 补充案例4：模块生成器先检查所有目标

初版边生成边检查文件存在，若最后一个DTO已存在会留下前三个半成品。终版预检四个目标后再写，并验证已有末文件不变、无部分Java集合及work外路径被拒绝。该生成物仍只在work暂存，不计生产功能。

## 验证与限制

2026-12-09 后端历史回归 458 项，454 通过、4 跳过。本地 Docker 验证项目自有示意环境。2026-12-10 前端 53 项全部通过，类型检查和生产构建通过。后端本轮覆盖率与分层证据见提交清单。V1–V8 保留基线，V9 只包含获准的六列交易意向修改。扩大既有字段长度的旧方案仍为提案。

## 视频与配音披露

历史材料中曾生成 6 分 30 秒的 AI 配音讲解草稿，使用 Windows Microsoft Huihui 系统 TTS 和界面关键帧。正式提交目录当前提供讲稿和录制清单。本人操作及口播 MP4 待录制。

## 本人声明（待本人确认并签署）

以下为任务书要求的声明文本，工具不替本人作出承诺：

“核心架构决策由本人做出；本人已复核、理解并能解释全部提交代码，已如实披露AI辅助范围。”

本人签名：待填写　日期：待填写。若尚不能解释某段实现，应先学习与核查再签署，不以自动生成材料替代答辩理解。
