# 单机测试环境

一台机器、一条命令，把开发和测试要用的数据库、中间件都起起来。开发也用这一套。方案见 `docs/dev/architecture.md` 第 12 节。

整套环境里没有 MySQL。交易库是 TiDB，分析库是 StarRocks，XXL-Job 的调度库也放在 TiDB。

## 怎么用

```bash
deploy/env.sh up       # 启动，并完成初始化。第一次要下载镜像，约 14 GB
deploy/env.sh check    # 逐项检查，打印访问地址和账号
deploy/env.sh down     # 停止，数据保留
deploy/env.sh reset    # 清空数据，重新初始化
deploy/env.sh status   # 看各容器的状态和内存占用
deploy/env.sh logs tidb   # 看某个容器的日志
```

`up` 做完会自动跑一遍 `check`。镜像下载好以后，`reset` 约 1 分 20 秒，`up` 约 45 秒，`check` 约 20 秒（实测，4 核机器）。第一次执行迁移时还要下载 Flyway 的镜像。

`up-all`（再起六个后端应用和前端）还没有，由 T-M0-09 加进来。

### 机器要求

| 项 | 要求 |
|---|---|
| 软件 | Docker，带 Compose 插件（2.24 或更新）。本机不用装数据库客户端 |
| 内存 | 16 GB。数据库和中间件实际占用约 5 GB，各容器的内存上限加起来约 9.1 GB |
| 磁盘 | 镜像约 14 GB，另加数据 |
| 处理器 | 实测用的是 4 核 |

## 里面有什么

| 组成 | 容器 | 镜像 | 本机端口 | 内存上限 | 空载实测 |
|---|---|---|---|---|---|
| 交易库 TiDB：调度 | `pd` | `pingcap/pd:v8.5.8` | 不对外 | 256 MB | 68 MB |
| 交易库 TiDB：存储 | `tikv` | `pingcap/tikv:v8.5.8` | 不对外 | 3 GB | 2.0 GB |
| 交易库 TiDB：计算 | `tidb` | `pingcap/tidb:v8.5.8` | 4000 | 1 GB | 200 至 460 MB |
| 分析库 StarRocks | `starrocks` | `starrocks/allin1-ubuntu:3.3.22` | 9030、8030、8035 | 3 GB | 1.5 GB |
| 缓存 | `redis` | `redis:7.4.9-alpine` | 6379 | 256 MB | 3 MB |
| 消息队列：名称服务 | `rocketmq-namesrv` | `apache/rocketmq:5.3.4` | 9876 | 256 MB | 152 MB |
| 消息队列：消息服务 | `rocketmq-broker` | `apache/rocketmq:5.3.4` | 8081 | 768 MB | 467 MB |
| 对象存储 | `minio` | 见下面的说明 | 9000、9001 | 256 MB | 68 MB |
| 任务调度 | `xxl-job` | `xuxueli/xxl-job-admin:3.5.0` | 8088 | 384 MB | 187 MB |

“空载实测”是 2026-11-28 在一台 4 核、16 GB 内存的机器上，环境刚初始化完、没有业务数据时量的。合计约 5 GB。

两套数据库都是单机单副本。端口只绑在 `127.0.0.1` 上，别的机器连不进来。

几点说明：

- **TiKV 一启动就占 2 GB**。这个版本的 TiKV 启动时会把自带的调试信息全部读进内存，跟数据量和缓存设置无关。把缓存调小、关掉堆内存分析都试过，没有用。所以它的内存上限给到 3 GB，不能再小。
- **对象存储的镜像**。MinIO 官方已经不再发布容器镜像。这里用的是按官方最后一版源码（2025-10-15）构建的社区镜像 `coollabsio/minio`，并按摘要固定。应用只通过 S3 协议访问对象存储，以后要换别的实现，改 `env.defaults` 里的一行就行。这件事记在 `docs/dev/progress/open-questions.md` 的 OQ-010。
- **Redis 不会自动丢数据**。内存上限 160 MB，满了以后拒绝写入，不淘汰旧数据，因为里面有幂等键和防重放的记录。

## 应用怎么连

| 连什么 | 应用跑在本机 | 应用跑在容器里 |
|---|---|---|
| TiDB（MySQL 协议） | `127.0.0.1:4000` | `tidb:4000` |
| StarRocks 查询（MySQL 协议） | `127.0.0.1:9030` | `starrocks:9030` |
| StarRocks 导入（Stream Load） | `http://127.0.0.1:8035` | `http://starrocks:8080` |
| Redis | `127.0.0.1:6379` | `redis:6379` |
| RocketMQ | `127.0.0.1:8081` | `rocketmq-broker:8081` |
| 对象存储（S3 协议） | `http://127.0.0.1:9000` | `http://minio:9000` |
| XXL-Job 调度中心 | `http://127.0.0.1:8088/xxl-job-admin` | `http://xxl-job:8080/xxl-job-admin` |

- **StarRocks 导入只能走上表的导入端口**，不要走 8030。8030 会把请求转到一个只有容器内部才认得的地址上。
- **RocketMQ 连的是代理端口**，应用要用 RocketMQ 5 的客户端。这样从本机和从容器里连都能用，不用关心消息服务登记的是哪个地址。
- RocketMQ 不允许发送时自动创建主题，对象存储里也还没有桶。主题和桶由第一次用到它们的任务加到初始化里。

## 账号

每个应用用自己的数据库账号，不用管理员账号。清单和授权照 `docs/dev/architecture.md` 第 3.2 节。

| 应用 | TiDB 账号 | StarRocks 账号 |
|---|---|---|
| `sdp-open-gateway` | `sdp_gateway` | 没有 |
| `sdp-processor` | `sdp_processor` | 没有 |
| `sdp-aggregator` | `sdp_aggregator` | `sdp_fact_writer` |
| `sdp-upstream-api` | `sdp_upstream` | `sdp_fact_reader` |
| `sdp-downstream-api` | `sdp_downstream` | 没有 |
| `sdp-biz-api` | `sdp_biz` | 没有 |

另有两个不属于任何应用的 TiDB 账号：

- `sdp_migrator`：只给数据库迁移用，只有它能建表、改表。应用运行时不用它。
- `xxl_job`：只给 XXL-Job 用，只能访问 `xxl_job` 库。

密码在 `deploy/env.defaults`。这些密码只用于本机的测试环境。XXL-Job 调度中心的登录账号是 `admin`，初始密码 `123456`。

授权分两层：

- 库级授权在 `init/tidb/02-accounts.sql`。
- 表级授权在 `init/tidb/90-table-grants.sql`，在迁移之后执行（表要先建出来）。架构文档里按表区分的权限（例如网关只能读业务库里的某几张表）写在这里，哪个任务建了表，哪个任务来加。写法：一条 `GRANT` 写在一行里，对象写成 `库名.表名`；只授业务确实需要的表和操作。

现在唯一的表级授权是雪花标识的机器号租约表 `sdp_biz.sys_worker_lease`：六个应用都要占用和续租机器号，所以对业务库没有读写权限的五个账号各有这一张表的查询、插入、更新权限，没有删除权限。除此以外 `sdp_gateway` 什么都访问不了，这是正常的。

应用的账号没有建表、改表、建索引、删表的权限，也不要为了方便给它们加。审计库对所有账号只允许追加。

## 初始化做了什么

`up` 和 `reset` 都会执行，可以重复执行，按这个顺序：

1. 起数据库和中间件，等两套数据库就绪。
2. TiDB：设管理员密码；建库（`init/tidb/01-databases.sql`）；建账号并授权（`02-accounts.sql`）；建 XXL-Job 的调度库表（`03-xxl-job.sql`）。
3. 交易库的迁移和月分区维护（`migrate.sh`，用 `sdp_migrator` 账号），然后是表级授权（`init/tidb/90-table-grants.sql`）。
4. StarRocks：设管理员密码；建库（`init/starrocks/01-database.sql`）；建账号并授权（`02-accounts.sql`）；按版本号顺序执行建表脚本（`starrocks-ddl.sh apply`）。
5. 起 XXL-Job。
6. 跑一遍 `check`。

账号每次都是先删掉再重建，所以账号的权限就是授权脚本里写的那些，手工多给的权限会在下一次 `up` 时被收回。

## 数据库迁移的规矩

Flyway 在 TiDB 上能用，但**迁移只能由一个地方执行**：由 `deploy/env.sh` 的初始化步骤（上线时是部署步骤）用 `sdp_migrator` 账号执行。六个应用启动时不执行迁移，它们的账号也没有建表改表的权限。

原因是实测发现 Flyway 在 TiDB 上挡不住两个进程同时迁移：同一个版本会被记两次，两个进程都报错退出，之后要手工修复。验证过程见下面的 `verify/oq007.sh`。

另外，TiDB 的建表改表语句不能回滚。一个迁移脚本执行到一半失败，已经执行的部分会留下来，要手工清理后再用 `deploy/migrate.sh repair 库` 修复历史表。所以一个迁移脚本里尽量只做一件事。

### 迁移入口：migrate.sh

全系统只有这一处执行建表、改表。Flyway 用容器跑（镜像版本在 `env.defaults` 的 `FLYWAY_VERSION`），本机不用装。

```bash
deploy/migrate.sh                    # 先迁移，再做一遍月分区维护（deploy/env.sh up 调的就是这个）
deploy/migrate.sh migrate [库]       # 执行迁移。库是 biz、audit、detail、pool 之一，不写就是全部
deploy/migrate.sh info [库]          # 看每个版本的执行情况
deploy/migrate.sh validate [库]      # 校验已执行的脚本有没有被改动
deploy/migrate.sh repair 库          # 迁移脚本执行到一半失败、手工清理以后，修复历史表
```

- 同一台机器上第二个 `migrate.sh` 会被拒绝。这把锁只管得了同一台机器；上线时由部署流程保证只有一个地方在执行。
- 每个库有自己的历史表 `flyway_schema_history`，在各自的库里。

### 怎么写迁移脚本

脚本按库分目录，一个库一套版本号：

```text
deploy/migration/tidb/
  biz/      业务库 sdp_biz      V1__sys_worker_lease.sql
  audit/    审计库 sdp_audit
  detail/   明细库 sdp_detail   V1__enterprise_data_key.sql
  pool/     数据池结果库 sdp_pool
  partitions.conf               月分区的维护规则
```

1. 文件名是 `V<版本号>__<说明>.sql`，放到表所在的库的目录里。版本号在这个库里接着往下排。
2. 脚本里表名不带库名，不写 `USE`，不建库，不建账号，不授权。
3. 已经执行过的脚本不能再改（`validate` 会报错），要改表就新加一个版本。
4. 表要给应用账号用的，在 `init/tidb/90-table-grants.sql` 里加表级授权（库级已经覆盖的不用加）。
5. 跑 `deploy/env.sh up`，再跑后端的 `RepoGuardTest`。建表的规则由它检查，不满足的不能合入：

| 规则 | 说明 |
|---|---|
| 不用外键、触发器、存储过程、自定义函数、事件 | |
| 只用 TiDB 支持的写法 | 不用全文索引、空间索引、非 InnoDB 引擎、`CREATE TABLE ... SELECT`、`CREATE TABLE ... LIKE` |
| 建表写明 `DEFAULT CHARSET = utf8mb4` | |
| 不用 `FLOAT`、`DOUBLE` | 数量、金额用 `DECIMAL` |
| 时间用 `DATETIME(3)`，日期用 `DATE` | 不用 `TIMESTAMP`、`TIME`、`YEAR` 和别的精度 |
| 大表的主键 | 聚簇主键（写明 `CLUSTERED`），以 `enterprise_id` 开头；只有单列主键的用 `AUTO_RANDOM` |
| 大表不用 `AUTO_INCREMENT` | 行标识用雪花标识，由应用生成 |
| 大表的主键和索引不以时间列开头 | 写入热点 |
| 每张大表的二级索引不超过 3 个 | |
| 分区表的主键和唯一键包含分区列 | |
| 加密列 | 列名以 `_enc` 结尾，`VARBINARY(64)`，不建索引；明细库里不出现明文的价格、金额列 |

哪些算大表：明细库、审计库、数据池结果库的表都是；分区表都是；业务库里不分区的大表（企业物料映射这一类）在建表语句前面加一行注释 `-- sdp:big-table 原因` 来声明。只能加，没有办法把一张表从大表里拿掉。

### 加一张按月分区的表

1. 建表时按约定写分区：`PARTITION BY RANGE COLUMNS (业务日期列)`，分区名 `pYYYYMM`，上界是下个月的第一天，不建 `MAXVALUE` 分区。建表时至少建当月的分区。

```sql
CREATE TABLE sales_line (
    enterprise_id BIGINT NOT NULL,
    biz_date      DATE   NOT NULL,
    line_id       BIGINT NOT NULL,
    -- 其他列
    PRIMARY KEY (enterprise_id, biz_date, line_id) CLUSTERED
) DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin
PARTITION BY RANGE COLUMNS (biz_date) (
    PARTITION p202611 VALUES LESS THAN ('2026-12-01')
);
```

2. 在 `deploy/migration/tidb/partitions.conf` 里登记一行：提前建几个月、保留几个月、过期了怎么处理、怎么预切分。格式见文件头的说明。不登记的话 `RepoGuardTest` 失败。

```text
sdp_detail.sales_line   3   14   archive   1:100000000:32
```

3. 以后的分区由月分区维护自动建，不用再写迁移脚本。

### 月分区维护

〔开发设计〕应用的账号没有改表权限，所以月分区不由应用里的定时任务建，而是由迁移账号在部署侧执行：

```bash
deploy/migrate.sh partitions plan    # 只打印要做什么，不执行
deploy/migrate.sh partitions apply   # 执行：提前建分区、给新分区预切分、处理过期分区
deploy/migrate.sh partitions check   # 检查是不是都提前建好了，有没建的返回非零
deploy/migrate.sh partitions drop-archived 库名.表名 分区名   # 归档完成以后，删除一个已过期的分区
```

- 可以重复执行：已经有的分区不再建。`deploy/env.sh up` 每次都会执行一遍，`deploy/env.sh check` 会检查。
- 上线以后要定期执行 `partitions apply`（比如每天一次，由部署侧的定时任务调，不是应用）。提前量在 `partitions.conf` 里，默认的建议是提前 3 个月，所以漏跑几天不会出事。
- 过期处理写 `drop` 的直接整分区删除，只用于能重新算出来的数据；写 `archive` 的只列出来，不删，归档完成后用 `drop-archived` 删，而且只删得掉已经过期的分区。
- 预切分按企业标识的范围把新分区切成若干块，避免月初的写入集中在一小块上。范围和块数要按企业标识的实际分布定，在建第一张大表时确定。

## 分析库的建表脚本

分析库的表由部署脚本用管理员建，`sdp_fact_writer`、`sdp_fact_reader` 都不能建表、删表。

```bash
deploy/starrocks-ddl.sh apply    # 执行还没执行过的脚本（deploy/env.sh up 会调）
deploy/starrocks-ddl.sh status   # 只检查：有没有没执行的、已执行的有没有被改动
```

- 脚本放在 `deploy/init/starrocks/ddl/`，文件名 `V<三位版本号>__<说明>.sql`，按版本号顺序执行。
- 执行到哪个版本记在 `sdp_fact.schema_history` 表里（版本号、文件名、内容的校验值、执行时间）。可以重复执行；已执行的脚本被改动了会报错。
- 副本数、分桶数不写死，写成 `{{变量名}}`，变量在 `env.defaults` 里按环境取值（测试环境单副本）：`'replication_num' = '{{STARROCKS_REPLICATION_NUM}}'`、`BUCKETS {{STARROCKS_BUCKETS_TINY}}`。要新的分桶数变量就在 `env.defaults` 里加。写死了数字的脚本不会被执行。
- 不许建指向交易库的外部目录、外部表、外部资源（建了以后分析库的账号就能直接查到明细）。执行器会拒绝这样的脚本，`check` 也会查。
- StarRocks 的建表语句同样不能回滚，一个脚本里只做一件事。

## 改配置

默认值在 `deploy/env.defaults`，不要直接改。要改某一项，在 `deploy/.env` 里写同名的变量（这个文件不进版本库）。例如端口被占用：

```bash
echo 'TIDB_PORT=14000' >> deploy/.env
```

- 改了管理员密码或账号密码以后，要 `reset` 才生效。
- 默认的内存上限是能跑起来的最小配置，够开发、自动化测试和 S 档数据用。跑 M 档性能门禁要更大的机器和更大的上限：在 `deploy/.env` 里调大 `MEM_TIKV`、`MEM_TIDB`、`MEM_STARROCKS`、`STARROCKS_FE_HEAP`、`STARROCKS_BE_MEM_LIMIT`，另写一份调大的 TiKV 配置并用 `TIKV_CONFIG` 指过去。具体取值在做第一个性能门禁时实测后补到这里。

## 验证脚本

| 脚本 | 做什么 | 用时 |
|---|---|---|
| `deploy/env.sh check` | 检查容器、内存上限、有没有异常重启、镜像版本、库、单副本；迁移是不是执行到了最新、月分区是不是提前建好了；用每个账号真的去读、写、改、删、建表，跟授权清单逐格对照，授权和授权脚本逐条对照（含表级）；分析库的建表脚本、有没有外部目录；检查中间件 | 约 20 秒 |
| `deploy/verify/selftest.sh` | 把 `reset`、`down`、`up` 真的跑一遍：迁移从空库执行到最新、数据保留、重复执行不重复迁移、故意多给权限（库级、表级、建表改表）后 `check` 能不能查出来；最后跑一遍 `migration.sh`。**会清空数据** | 约 6 分钟 |
| `deploy/verify/migration.sh` | 验证迁移入口、月分区维护（提前建、预切分、过期处理、重复执行）、分析库建表脚本执行器。验证用的表都以 `it_` 开头，跑完删掉 | 约 1 分钟 |
| `deploy/verify/oq007.sh` | 验证 Flyway 和 XXL-Job 在 TiDB 上能正常工作。升级这三者任何一个的版本以后重新跑 | 约 1 分钟 |

`check` 里账号那一部分的读法：`biz=R audit=W detail=- pool=RWUD` 表示这个账号对业务库只能查，对审计库只能追加，对明细库没有任何权限，对数据池结果库能查、能写、能改、能删。

## 出了问题

| 现象 | 多半是什么原因 |
|---|---|
| `check` 报某个容器异常重启 | 内存不够被系统杀掉，或者启动后崩溃。用 `deploy/env.sh logs 容器名` 看日志。查清以后 `down` 再 `up`，计数清零 |
| TiDB 一直等不到就绪，日志里是连不上 `pd` | 容器之间的网络不通，是 Docker 所在机器的防火墙规则问题，跟这套环境无关。先用两个临时容器互相 ping 一下确认 |
| StarRocks 容器反复重启 | 管理员密码和元数据卷里的标记对不上。通常是改了 `STARROCKS_ROOT_PASSWORD` 却没有 `reset` |
| 端口被占用 | 在 `deploy/.env` 里改端口，见上面 |
| 迁移报校验失败 | 已经执行过的迁移脚本被改了。把脚本改回去，要改表就新加一个版本 |
| 迁移执行到一半失败 | 建表改表不能回滚。手工清理已经执行的部分，改好脚本，`deploy/migrate.sh repair 库`，再执行 |
| `migrate.sh` 说另一个正在执行 | 确实有就等它结束；上一次异常退出留下的锁会在下次执行时自动清掉 |
| 后端的集成测试提示“先运行 deploy/env.sh up” | 环境没起来，或者端口改过。测试从环境变量、`deploy/.env`、`deploy/env.defaults` 里取连接信息 |

## 目录

```text
deploy/
  env.sh               统一入口
  env.defaults         默认设置：版本、端口、内存上限、密码、按环境取值的量
  lib.sh               几个脚本共用的函数
  docker-compose.yml   容器编排
  config/              各组件的配置文件
  migrate.sh           交易库的迁移和月分区维护
  migration/tidb/      交易库的迁移脚本，按库分目录；partitions.conf 是月分区的维护规则
  init/tidb/           交易库的建库、账号授权、XXL-Job 调度库表、表级授权
  starrocks-ddl.sh     分析库建表脚本的执行器
  init/starrocks/      分析库的建库、账号授权
  init/starrocks/ddl/  分析库的建表脚本，按版本号顺序执行
  verify/              验证脚本
```
