# MelodyBase · 每日挑战排行榜

当新成绩刚刚写入、缓存还没更新时，怎样避免继续展示旧榜？当缓存服务不可用时，怎样让用户仍能看到成绩？

这是从 MelodyBase 课程项目中独立整理的排行榜扩展。只包含读榜逻辑、模拟成绩、测试和配置。团队曲库、账号、音频和原应用不在本仓库。

## 先看结果

需要 JDK 21 和 Maven。以下命令在依赖已缓存时可加 `-o` 离线执行。

```sh
mvn package
java -jar target/daily-board.jar --server.address=127.0.0.1
```

在另一个终端执行 `curl http://127.0.0.1:8080/daily`。默认使用三条固定记录，无需启动缓存。前两条同为 921000 分，准确率 0.98 的记录在 0.95 之前。响应中的 `source` 区分 `fixture` 与 `cache`。

## 读榜路径

1. 应用层传入日期、谱面、最新有效成绩 ID 和按原规则排好序的记录。演示接口用固定数据替代业务数据库。
2. [DailyBoardCache](DailyBoardCache.java) 把日期、谱面和版本号组成缓存键，使用 Redis ZSet 的 `ZRANGE 0 49` 读取前 50 名。新成绩产生新版本，对应新键。旧键在 60 秒后过期。
3. 未命中时向数据源取榜单，用 `MULTI / EXEC` 提交删除旧快照、`ZADD` 与过期时间设置。分值取负数，以升序读出高分在前的结果。同分成员使用两位排名前缀，沿用原始查询中的准确率、连击、时间与 ID 顺序。
4. 连接失败、协议错误或成员校验失败时回到原数据源。写入缓存失败时复用刚取回的结果，避免再次查询。

### 适用范围

该版本面向每日挑战只收录首次成绩、记录按顺序追加的场景。版本号仍需访问数据源。更改已有记录或昵称不会提高最新 ID，可能短暂读到旧值。若支持改分或撤榜，需要增加独立版本号或主动失效机制。

演示只实现了所需的 RESP2 命令子集，采用短连接，未实现认证、TLS 或连接池。请仅在隔离的开发环境中使用。

## 验证范围

| 项目 | 如何检查 | 当前结果 |
| --- | --- | --- |
| 缓存命令 | [3 项 JUnit 测试](DailyBoardCacheTest.java)模拟本机 Redis 协议对端，检查禁用、未命中、同分、版本切换与故障回退 | 离线通过 |
| 数据库 | [SQL 测试](SqlTest.java)在 H2 的 MySQL 模式检查排名、索引计划、双连接锁等待和回滚 | 离线通过 |
| 应用 | 启动 Spring Boot JAR，读取 /daily | 固定数据模式通过 |
| MySQL 8.4 | [rank.sql](rank.sql) 对比复合索引前后的执行计划，[run.sh](run.sh) 在独立临时实例检查 NOWAIT 与回滚 | 尚未完成真实引擎验证 |
| Docker 和 Redis | [Dockerfile](Dockerfile) 打包 Java 服务，[Compose](compose.yaml) 编排应用与 Redis | 已提供配置，尚未实机联调 |

## 可选联调

在安装了 MySQL 8.4 服务端及客户端且相关命令可用的开发机上，可运行 `bash run.sh`。脚本建立临时目录与本地套接字，禁用 TCP，结束时清理临时数据。只在独立实验环境使用随附 SQL。

Linux 容器演示需先执行 `mvn package`。准备好 Docker、Compose、Java 21 和 Redis 7 对应镜像后执行以下命令。若镜像未缓存，Docker 可能访问镜像仓库。

```sh
docker compose up --build -d
curl http://127.0.0.1:8080/daily
curl http://127.0.0.1:8080/daily
docker compose stop redis
curl http://127.0.0.1:8080/daily
docker compose down
```

预期在服务就绪后首次请求取固定数据，第二次命中缓存。停掉 Redis 后，接口应回退到固定数据。该流程用于功能验证，不代表真实吞吐量或可用性指标。
