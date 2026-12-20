# V13 回归结果

|环境及命令|总数|通过|失败|错误|跳过|
|---|---:|---:|---:|---:|---:|
|V12 交付基线，Windows|537|533|0|0|4|
|Windows Java 17，隔离 MySQL 8.4.13，mvnw.cmd -q -f backend/pom.xml -Pcoverage verify|558|554|0|0|4|
|Linux 构建镜像，mvn -B -Dtest=LocalProductImageStorageTest test|15|15|0|0|0|
|frontend 下 npm test -- --maxWorkers=2|139|139|0|0|0|
|三个 Python 脚本|35|35|0|0|0|

Linux 子集与 Windows 重叠，不合并计数。首轮 553 项有 1 项表结构断言失败及 4 项商品审核清理外键错误。补全 V14 精确约束数，先清理当次测试产品对应的 listing_prices 再删测试行。第二轮 553 项无失败。新增 5 项并发与规模测试后最终 558 项。JaCoCo 行 6426/7483（85.87%），分支 3372/5176（65.15%）。保留原门槛。四项 Windows 跳过由 Linux 图片存储测试单独验证。

前端生产构建包含 vue-tsc。Python 分别执行 scripts/test_repository_check.py、test_deployment_helpers.py、test_production_preflight.py，3、10、22 项通过。scaffold --check 28 项无变化，inventory 无越层违规。正式测试库仅用隔离 3308，Docker 演示数据不作为测试库清理对象。
