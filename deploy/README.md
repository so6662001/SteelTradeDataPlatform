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

`up` 做完会自动跑一遍 `check`。镜像下载好以后，`reset` 约 1 分钟，`up` 约 40 秒，`check` 约 15 秒（实测，4 核机器）。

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

现在只有库级授权。架构文档里按表区分的权限（例如网关只能读业务库里的某几张表），要等表建出来才能授。在那之前一律不给，所以现在 `sdp_gateway` 什么都访问不了，这是正常的。表级授权以后写在 `init/tidb/90-table-grants.sql`，在迁移之后执行。

## 初始化做了什么

`up` 和 `reset` 都会执行，可以重复执行，按这个顺序：

1. 起数据库和中间件，等两套数据库就绪。
2. TiDB：设管理员密码；建库（`init/tidb/01-databases.sql`）；建账号并授权（`02-accounts.sql`）；建 XXL-Job 的调度库表（`03-xxl-job.sql`）。
3. 交易库的迁移，以及迁移之后的表级授权。**现在这一步是空的**，由 T-M0-04 接进来。
4. StarRocks：设管理员密码；建库（`init/starrocks/01-database.sql`）；建账号并授权（`02-accounts.sql`）。
5. 起 XXL-Job。
6. 跑一遍 `check`。

账号每次都是先删掉再重建，所以账号的权限就是授权脚本里写的那些，手工多给的权限会在下一次 `up` 时被收回。

## 数据库迁移的规矩

Flyway 在 TiDB 上能用，但**迁移只能由一个地方执行**：由 `deploy/env.sh` 的初始化步骤（上线时是部署步骤）用 `sdp_migrator` 账号执行。六个应用启动时不执行迁移，它们的账号也没有建表改表的权限。

原因是实测发现 Flyway 在 TiDB 上挡不住两个进程同时迁移：同一个版本会被记两次，两个进程都报错退出，之后要手工修复。验证过程见下面的 `verify/oq007.sh`。

另外，TiDB 的建表改表语句不能回滚。一个迁移脚本执行到一半失败，已经执行的部分会留下来，要手工清理后再用 Flyway 的 repair 修复历史表。所以一个迁移脚本里尽量只做一件事。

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
| `deploy/env.sh check` | 检查容器、内存上限、有没有异常重启、镜像版本、库、单副本；用每个账号真的去读、写、改、删，跟授权清单逐格对照；检查中间件 | 约 15 秒 |
| `deploy/verify/selftest.sh` | 把 `reset`、`down`、`up` 真的跑一遍：数据保留、重复执行、故意多给权限后 `check` 能不能查出来。**会清空数据** | 约 4 分钟 |
| `deploy/verify/oq007.sh` | 验证 Flyway 和 XXL-Job 在 TiDB 上能正常工作。升级这三者任何一个的版本以后重新跑 | 约 1 分钟 |

`check` 里账号那一部分的读法：`biz=R audit=W detail=- pool=RWUD` 表示这个账号对业务库只能查，对审计库只能追加，对明细库没有任何权限，对数据池结果库能查、能写、能改、能删。

## 出了问题

| 现象 | 多半是什么原因 |
|---|---|
| `check` 报某个容器异常重启 | 内存不够被系统杀掉，或者启动后崩溃。用 `deploy/env.sh logs 容器名` 看日志。查清以后 `down` 再 `up`，计数清零 |
| TiDB 一直等不到就绪，日志里是连不上 `pd` | 容器之间的网络不通，是 Docker 所在机器的防火墙规则问题，跟这套环境无关。先用两个临时容器互相 ping 一下确认 |
| StarRocks 容器反复重启 | 管理员密码和元数据卷里的标记对不上。通常是改了 `STARROCKS_ROOT_PASSWORD` 却没有 `reset` |
| 端口被占用 | 在 `deploy/.env` 里改端口，见上面 |

## 目录

```text
deploy/
  env.sh               统一入口
  env.defaults         默认设置：版本、端口、内存上限、密码
  docker-compose.yml   容器编排
  config/              各组件的配置文件
  init/tidb/           交易库的建库、账号授权、XXL-Job 调度库表
  init/starrocks/      分析库的建库、账号授权
  verify/              验证脚本
```
