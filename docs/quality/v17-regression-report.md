# V17 回归与修复

下表为初验历史基线。R1 新增两个后端场景，详见[复验](v17-r1.md)。最终 verify 和 CI 数字见 15-V17-R1 交付报告。

|检查|V16 基线|V17 修订后|
|---|---|---|
|Windows 后端总计 / 通过 / 跳过|600 / 596 / 4|607 / 603 / 4，失败及错误 0|
|Linux 文件存储|15 通过|15 通过，重叠不相加|
|JaCoCo 行 / 分支|86.80% / 67.44%|7476/8576 = 87.17%，4285/6339 = 67.60%|
|Vitest|175 通过|180 通过，28 文件|

在独立 3308 测试容器准备 TEST_DB 和 TEST_FLYWAY_DB 两组变量，先由迁移用户运行 FlywayMigrationTest 再授予应用表权限。执行 `.\mvnw.cmd -q -f backend/pom.xml -Pcoverage verify`。包括既有上架审核、互动收藏、关注、盲评、私聊、预约候补、组合换物、议价、取消、治理、凭证及发布辅助套件。IM 断线不另记为双浏览器通过。Windows 符号链接分支由 Linux 镜像 build 阶段执行 `mvn -B -Dtest=LocalProductImageStorageTest test` 复核。

新增 OperationsIntegrationTest 六项与 MigrationCliTest 同卷重启一项。首次专项夹具缺少联系方式，补合成邮箱。到期测试原用 UPDATE 被最小权限拒绝，换为新建已过期文件与有效文件并存，未给应用扩权。首轮完整运行 606 项，后增迁移预检回归。空库 18 版通过，带合成账号库 17→18 后再次校验曾拒绝已装版本，修复为按目标产生名单，复跑两次并保留账号。独立备份恢复八个计数一致，用户 9、商品 13、预约 7、快照 7、投放 7、举报 2、命令 36、迁移 18。该备份早于混合负载，不含文件卷恢复演练。

前端执行 npm ci、npm test -- --maxWorkers=2 和 npm run build，类型检查与打包成功。变更文件 Prettier 通过，全 src 检查报告 39 个既有文件，未批量重排。脚本 test_repository_check 3、test_deployment_helpers 12、test_production_preflight 22 项通过。scaffold 冻结文件 36 项无变化，架构清单零违规。静态候选 251，实际 OpenAPI 252 操作，导出 JSON 和 YAML 解析一致。旧版 10 类 WS 帧保持不变。
