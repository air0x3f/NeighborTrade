# V13-R1 并发与容量复测

Windows Java 17，ActiveProcessorCount=3，隔离 MySQL 8.4.13。取最终本地覆盖率回归中 TradingIntegrationTest 的 V13_PERF 输出按最近秩计算。单机服务调用含事务，不含 HTTP 或浏览器，不能外推为生产容量。

|场景|样本|P50 毫秒|P95 毫秒|最大毫秒|
|---|---:|---:|---:|---:|
|同商品十名买家报价|10|553.185|851.447|851.447|
|卖家并发接受|10|336.110|530.994|530.994|
|1001 会话末页|20|20.629|30.061|31.247|
|1001 需求检索|20|20.983|39.921|51.103|

tenBidders 用不同用户并发，接受产生单一成交。重复操作及异常回滚的断言见 [TradingIntegrationTest](../../backend/src/test/java/com/neighbortrade/module/negotiation/TradingIntegrationTest.java)。[复验说明](v13r1-verification.md)给出浏览器操作、授权范围和断线重连证据。末页测试用于既有列表，两组新游标另做同秒和插入验证。
