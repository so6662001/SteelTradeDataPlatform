# 单机测试环境

一台机器、一条命令，把开发和测试要用的数据库、中间件都起起来；再加一条命令，把六个后端应用和前端也打成容器起起来。开发也用这一套。方案见 `docs/dev/architecture.md` 第 12 节。

整套环境里没有 MySQL。交易库是 TiDB，分析库是 StarRocks，XXL-Job 的调度库也放在 TiDB。

## 怎么用

```bash
deploy/env.sh up          # 启动数据库和中间件，并完成初始化，最后逐项自检。第一次要下载镜像，约 14 GB
deploy/env.sh start       # 只做 up 的启动和初始化，不自检（流水线用：自检另作一步 check）
deploy/env.sh up-all      # up 做的事都做，再把六个后端应用和前端打成容器一起启动
deploy/env.sh up-apps     # 只构建并启动六个后端应用和前端（数据库和中间件要已经在运行，不会动它们）
deploy/env.sh down-apps   # 只停掉并删除六个后端应用和前端的容器
deploy/env.sh check       # 逐项检查，打印访问地址、三个端的页面地址和种子账号
deploy/env.sh down        # 全部停止，数据保留
deploy/env.sh reset       # 清空数据，重新初始化
deploy/env.sh status      # 看各容器的状态和内存占用
deploy/env.sh logs tidb   # 看某个容器的日志
```

`up` 和 `up-all` 做完会自动跑一遍 `check`。镜像下载好以后，`reset` 约 1 分 20 秒，`up` 约 45 秒，`check` 约 20 至 25 秒（应用也起着的时候约 35 秒），`up-apps` 约 40 秒到 1 分钟（代码已经编译过的情况下；从头编译要更久）。都是实测，4 核机器。第一次执行迁移时还要下载 Flyway 的镜像。

全部检查（`scripts/check-all.sh`）和持续集成只需要 `up`，说明见 `scripts/README.md`。

平时开发只要 `up`。要在浏览器里看三个端、或者要对着跑起来的应用做测试时，用 `up-all`，或者在 `up` 之后再 `up-apps`。应用和前端的说明见下面“六个后端应用和前端”。

**同一台机器上有几份代码时（比如几个 git 工作区共用一套环境），`up`、`up-all`、`down`、`reset` 只能在最初启动这套环境的那个目录里执行。** 在别的目录里执行，脚本会拒绝并说明原因：配置文件是按绝对路径挂进容器的，换一个目录执行 `up`，Docker 会认为配置变了，把 TiDB 和消息队列的容器重建一遍，数据库账号和授权也会按那个目录里的脚本重建。`up-apps`、`down-apps`、`check`、`status`、`logs` 不受这个限制。原来的目录不用了、确实要换成从新目录管理时，加上 `SDP_ENV_TAKEOVER=1` 再执行。

### 机器要求

| 项 | 要求 |
|---|---|
| 软件 | Docker，带 Compose 插件（2.24 或更新）。本机不用装数据库客户端。`up-all`、`up-apps` 还要 JDK 17 或更新、Node.js 22、pnpm：后端的 jar 和前端的产物在本机上构建，镜像里不编译。`up`、`reset` 灌造数数据也要 JDK 17 或更新，没有时跳过这一步（见“造数数据”） |
| 内存 | 16 GB。数据库和中间件实际占用约 5 GB，各容器的内存上限加起来约 10.4 GB。六个后端应用和前端另外占约 1.1 GB，内存上限加起来约 2.4 GB |
| 磁盘 | 镜像约 14 GB，另加数据。应用和前端的镜像另外约 0.9 GB（六个应用的镜像共用一个约 380 MB 的基础层，每个应用自己的部分约 60 MB） |
| 处理器 | 实测用的是 4 核 |

## 里面有什么

| 组成 | 容器 | 镜像 | 本机端口 | 内存上限 | 空载实测 |
|---|---|---|---|---|---|
| 交易库 TiDB：调度 | `pd` | `pingcap/pd:v8.5.8` | 不对外 | 512 MB | 68 MB（2026-11-30 业务库到 100 多张表以后约 250 MB） |
| 交易库 TiDB：存储 | `tikv` | `pingcap/tikv:v8.5.8` | 不对外 | 4 GB | 2.0 GB（跑测试时到 2.9 GB 以上） |
| 交易库 TiDB：计算 | `tidb` | `pingcap/tidb:v8.5.8` | 4000 | 2 GB | 200 至 460 MB |
| 分析库 StarRocks | `starrocks` | `starrocks/allin1-ubuntu:3.3.22` | 9030、8030、8035 | 3 GB | 1.5 GB |
| 缓存 | `redis` | `redis:7.4.9-alpine` | 6379 | 256 MB | 3 MB |
| 消息队列：名称服务 | `rocketmq-namesrv` | `apache/rocketmq:5.3.4` | 9876 | 256 MB | 152 MB |
| 消息队列：消息服务 | `rocketmq-broker` | `apache/rocketmq:5.3.4` | 8081 | 768 MB | 467 MB |
| 对象存储 | `minio` | 见下面的说明 | 9000、9001 | 256 MB | 68 MB |
| 任务调度 | `xxl-job` | `xuxueli/xxl-job-admin:3.5.0` | 8088 | 384 MB | 187 MB |

“空载实测”是 2026-11-28 在一台 4 核、16 GB 内存的机器上，环境刚初始化完、没有业务数据时量的。合计约 5 GB。

2026-11-30 调过两个上限：`pd` 从 256 MB 调到 512 MB，`tikv` 从 3 GB 调到 4 GB。原因：五份代码同时在这套环境上跑测试的一个小时里，`tikv` 三次、`pd` 四次、`tidb` 一次被内存上限杀掉重启（内核日志里是 Memory cgroup out of memory），正在跑的测试会连接中断或者被取消。`pd` 重启以后空着就占 253 MB，原来的上限已经不够；`tikv` 自己的 `memory-usage-limit` 是 2600 MB，实际会冲到 3.1 GB。在跑着的环境上可以不重启直接调：`docker update --memory 4g --memory-swap 4g sdp-test-tikv-1`。

2026-12-01 又调了一个：`tidb` 从 1 GB 调到 2 GB（OQ-264）。原因：四份代码同时在这套环境上跑测试，08:19 UTC `tidb` 被内存上限杀掉重启了一次（内核日志里是 Memory cgroup out of memory，当时进程占 1044 MB）；此前同一天 `AuditQueryPlanIT` 的 `ANALYZE TABLE` 被 TiDB 自己的内存上限取消过（错误码 8176）。TiDB 自己的上限 `tidb_server_memory_limit` 是容器上限的 80%，原来约 819 MB，几个带 `ANALYZE TABLE` 的集成测试同时跑就不够。这次是在跑着的环境上调的，没有重启：`docker update --memory 2g --memory-swap 2g sdp-test-tidb-1`，一分钟以后 TiDB 自己看到的上限跟着变成 1.6 GB（`SELECT * FROM information_schema.memory_usage`）。这只是本机测试环境的上限，不是容量结论：跑性能门禁用多大的上限仍照下面“已知的限制”里说的另行实测。带 `ANALYZE TABLE` 的集成测试仍然不要几份代码同时跑。

两套数据库都是单机单副本。端口只绑在 `127.0.0.1` 上，别的机器连不进来。

几点说明：

- **TiKV 一启动就占 2 GB**。这个版本的 TiKV 启动时会把自带的调试信息全部读进内存，跟数据量和缓存设置无关。把缓存调小、关掉堆内存分析都试过，没有用。所以它的内存上限给到 3 GB，不能再小。
- **对象存储的镜像**。MinIO 官方已经不再发布容器镜像。这里用的是按官方最后一版源码（2025-10-15）构建的社区镜像 `coollabsio/minio`，并按摘要固定。应用只通过 S3 协议访问对象存储，以后要换别的实现，改 `env.defaults` 里的一行就行。这件事记在 `docs/dev/progress/open-questions.md` 的 OQ-010。
- **Redis 不会自动丢数据**。内存上限 160 MB，满了以后拒绝写入，不淘汰旧数据，因为里面有幂等键和防重放的记录。

## 六个后端应用和前端

`up-all` 和 `up-apps` 起的七个容器。它们和数据库、中间件在同一个容器网络里，定义放在单独的 `docker-compose.apps.yml`，`docker-compose.yml` 一个字没动。

| 组成 | 容器 | 本机端口 | 内存上限 | 空载实测 |
|---|---|---|---|---|
| 开放接口网关 | `sdp-open-gateway` | 8101 | 384 MB | 172 MB |
| 处理服务 | `sdp-processor` | 8102 | 384 MB | 199 MB |
| 聚合服务 | `sdp-aggregator` | 8103 | 384 MB | 177 MB |
| 上游查询服务 | `sdp-upstream-api` | 8104 | 384 MB | 170 MB |
| 下游服务 | `sdp-downstream-api` | 8105 | 384 MB | 173 MB |
| 业务后台服务 | `sdp-biz-api` | 8106 | 384 MB | 187 MB |
| 前端（网页服务器 Nginx） | `frontend` | 8100 | 64 MB | 5 MB |

“空载实测”是 2026-11-29 在一台 4 核、16 GB 内存的机器上，容器启动 3 分钟以后、只有健康检查在访问时量的。七个容器合计约 1.1 GB，内存上限合计 2368 MB。这时应用里还没有业务功能，功能加进来以后要重新量。

端口同样只绑在 `127.0.0.1` 上。

### 三个端从哪里进

| 入口 | 地址 |
|---|---|
| 上游厂家端 | `http://127.0.0.1:8100/upstream` |
| 下游经销端 | `http://127.0.0.1:8100/downstream` |
| 平台运营后台 | `http://127.0.0.1:8100/admin` |
| 登录（本地替身的登录页） | `http://127.0.0.1:8100/stub/identity/login` |
| 各应用的接口文档 | `http://127.0.0.1:8101/v3/api-docs` 到 `8106` |

`check` 会把这些地址打印出来；`deploy/seed-accounts.txt` 存在的话，也把里面的种子账号打印出来。

### 登录

有页面接口的三个应用（`sdp-upstream-api`、`sdp-downstream-api`、`sdp-biz-api`）的身份端口配成本地替身（`stub`）：打开登录页，点一个种子账号就登录，没有密码。只用于开发和测试。用哪个实现是 `deploy/env.defaults` 里的 `APP_IDENTITY_PROVIDER`，替身给登录 Cookie 签名的密钥是同一个文件里的 `SDP_PORTS_IDENTITY_STUB_SIGNINGKEY`。

没登录时进任何一个端都到“尚未登录”页，点“去登录”到替身登录页，点一个种子账号就回到对应的端，看到这个角色的菜单；没有厂家资格的账号落在资格认证页；下游的账号进运营后台是“没有权限”。种子账号在 `deploy/seed-accounts.txt`，`check` 会打印，并用清单里第一个账号经前端真的登录一次（登录页打得开、登录、带着登录 Cookie 取会话、不带 Cookie 回“未登录”）。

两点要知道：

- 每次登录、退出、切换身份都会在这套环境的审计表（`sdp_audit.audit_log`）里留一行，`check` 的那一次登录也是。这是应用的正常行为。
- 审计库不可用时，三个页面应用里登录不了、也切换不了身份（错误码 5401）：留不了痕就不发登录凭据。排查“登录不上”时先看 TiDB 和审计库的迁移是不是正常。

### 镜像是怎么来的

镜像在本机构建，镜像里不编译。`up-all`、`up-apps` 依次做：

1. 后端：`cd backend && ./mvnw -DskipTests -Dcheckstyle.skip=true package`（不跑测试，也不做代码规范检查，这些由 `scripts/check-all.sh` 跑；和别的 Maven 命令排队，用同一把锁 `/tmp/sdp-mvn.lock`）。
2. 把每个应用的 jar 按 `deploy/apps/backend/Dockerfile` 做成镜像 `sdp-test/<应用名>:local`：jar 拆成几层，依赖一层、应用自己的代码一层；用普通用户运行。
3. 前端：`pnpm exec vite build`，登录入口（`VITE_LOGIN_URL`）设成 `/stub/identity/login`，产物放在 `deploy/.runtime/frontend/dist`，不动 `frontend/dist`；再跑一遍前端自己的产物检查（`frontend/scripts/check-dist.mjs`）。
4. 把产物和站点配置按 `deploy/apps/frontend/Dockerfile` 做成镜像 `sdp-test/frontend:local`。
5. 重建这七个容器（只动这七个），等它们的健康检查通过。后端应用的健康检查是它的就绪检查，数据库连得上才算就绪。有哪个应用启动失败（比如缺配置，它会反复重启），脚本马上停下来，打印它日志的最后 40 行，并把七个容器都停掉（不删，日志还能看），不会干等到超时。

基础镜像写明了版本和摘要，在 `deploy/env.defaults` 里：后端是 `eclipse-temurin:17.0.21.1_2-jre-jammy`（Java 17 的运行环境），前端是 `nginx:1.28.3-alpine`。只在 x86-64 的 Linux 上验证过。

代码没变、只想重启容器时，加 `APPS_SKIP_BUILD=1`，不重新打包和构建前端（镜像还是会用现有的 jar 和产物重新做一遍，很快）。

启动之前脚本会看可用内存够不够七个容器的内存上限之和，不够就不启动。确认没有问题可以用 `APPS_SKIP_MEM_CHECK=1` 跳过。

### 应用的环境变量

| 放在哪 | 放什么 |
|---|---|
| `deploy/apps.env` | 六个应用都一样、不是密码的：数据库的地址（用容器的服务名）、打开接口文档、时区。只有某几个应用要的不要写在这里（身份端口就是：写在这里，另外三个应用也会去认登录，然后因为没有签名密钥而启动失败） |
| `deploy/apps.env.local` | 本机临时要改的，同名的变量盖掉上面的。不进版本库，没有这个文件也行 |
| `deploy/docker-compose.apps.yml` 里每个服务的 `environment` | 这个应用自己的数据库账号的密码、字段加密的本地主密钥（只给能访问明细库的三个应用）、身份端口用哪个实现和替身登录的签名密钥（只给有页面接口的三个应用）、企业认证端口用哪个实现和替身里登记的两家种子企业（只给业务后台和下游业务服务，下游准入要用）、Java 的内存参数。值来自 `deploy/env.defaults` 和 `deploy/.env` |
| `deploy/env.defaults`（本机要改就写 `deploy/.env`） | 上面这些值本身：`APP_IDENTITY_PROVIDER`（`stub` 是本地替身；接上货袋子以后改成 `huodaizi`，接入之前配了应用会启动失败）、`SDP_PORTS_IDENTITY_STUB_SIGNINGKEY`、`APP_CERTIFICATION_PROVIDER`（企业认证，`stub` 是本地替身）、各账号的密码、`APP_JAVA_OPTS`、`MEM_APP` 等 |

密码和密钥不写进镜像。每个应用只拿到它自己那个账号的密码。改了环境变量以后要 `deploy/env.sh up-apps` 重建容器才生效。

每个应用的 Java 内存参数是 `env.defaults` 里的 `APP_JAVA_OPTS`：堆最大 160 MB，元数据区最大 128 MB，用串行的垃圾回收器。内存不够时进程直接退出，由容器重启，`check` 会报“异常重启”。要调大，在 `deploy/.env` 里同时改 `APP_JAVA_OPTS` 和 `MEM_APP`。

### 前端容器做了什么

站点配置在 `deploy/apps/frontend/default.conf.template`。

| 请求的地址 | 怎么处理 |
|---|---|
| `/api/biz/` 开头 | 原样转给 `sdp-biz-api`，不改写地址 |
| `/api/upstream/` 开头 | 原样转给 `sdp-upstream-api` |
| `/api/downstream/` 开头 | 原样转给 `sdp-downstream-api` |
| `/stub/` 开头 | 原样转给 `sdp-biz-api`（替身专用的地址，例如替身登录页） |
| `/api/` 下别的前缀 | 回 404 和统一格式的“请求的地址不存在”（2101），不回页面 |
| `/assets/` 开头（文件名带哈希的脚本和样式） | 有就给，带一年的缓存和 `immutable`；没有就 404 |
| 其余 | 有这个文件就给文件，没有就给 `index.html`，由前端的路由决定显示哪个页面。`Cache-Control: no-cache`：浏览器每次用之前都向服务器确认有没有变 |

- 转给后端时主机名原样带过去，另带 `X-Real-IP`、`X-Forwarded-For`、`X-Forwarded-Proto`。
- 后端连不上或者没有应答时，回 503 和统一格式的“服务暂不可用”（5002）。
- 网页服务器自己给出的响应（页面和静态文件）带四个安全响应头：`X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`、`Referrer-Policy: strict-origin-when-cross-origin`，以及一条内容安全策略。转给后端的请求不加，响应头由后端负责。
- **内容安全策略现在是最小的一版**：只限制不许被别的网站嵌入、不许改基准地址、不许插件、表单只能提交到本站。脚本、样式、图片、请求的来源还没有限制，因为页面还没做出来，限制了也验证不了。页面做出来以后再收紧，收紧时要在浏览器里把三个端都点一遍，看控制台有没有被策略拦下的东西。
- 上传文件的大小上限是网页服务器的默认值 1 MB。有了上传资质文件之类的功能以后要按需要调大。
- 日志里每一行记了请求转给了哪个后端（`upstream=地址:端口`），`deploy/env.sh logs frontend` 能看到。`check` 就是靠它核对转发有没有转对。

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
  例外（T-M2-02，待确认，见 OQ-230）：开放接入网关和数据处理服务现在用的是 `sdp-common` 里手写的最小收发，走名称服务（`SDP_MQ_NAME_SERVER`，容器里是 `rocketmq-namesrv:9876`，本机是 `127.0.0.1:9876`），再直接连消息服务登记的地址，所以应用要连得到那个地址。
- RocketMQ 不允许发送时自动创建主题，对象存储里也还没有桶。主题和桶由第一次用到它们的任务加到初始化里。
  现在初始化会建三个主题（`env.sh` 的 `MQ_TOPICS`，各 4 个队列）：`SDP_INGEST`、`SDP_INGEST_SANDBOX`（网关受理的上传数据，正式、沙箱各一个）、`SDP_ACCESS_CALL_LOG`（网关的调用记录，数据处理服务收下来写进调用日志表）。`deploy/env.sh check` 会核对这三个主题在不在、队列数对不对。
- 在消息服务的容器里跑管理工具不要用镜像自带的 `mqadmin` 脚本：它把堆写死成 1 GB，占的内存算在这个容器的上限里，消息服务会因为内存超限被杀。用 `env.sh` 里的 `mq_admin`（同一个入口类，堆最多 96 MB）。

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

密码在 `deploy/env.defaults`。**这组口令只用于本机和流水线（GitHub Actions）里的临时测试环境**，仓库是公开的，它们也是公开的：不得用于任何能从外网访问的环境，不得用于生产；生产和任何对外环境的口令另行生成、另行保管，不进版本库（业务方 2026-12-04 认可的做法）。XXL-Job 调度中心的登录账号是 `admin`，初始密码 `123456`（镜像自带的默认值，只在测试环境的回环口上；`env.sh up` 的输出里不再打印它）。

授权分两层：

- 库级授权在 `init/tidb/02-accounts.sql`。
- 表级授权在 `init/tidb/90-table-grants.sql`，在迁移之后执行（表要先建出来）。架构文档里按表区分的权限（例如网关只能读业务库里的某几张表）写在这里，哪个任务建了表，哪个任务来加。写法：一条 `GRANT` 写在一行里，对象写成 `库名.表名`；只授业务确实需要的表和操作。

现在唯一的表级授权是雪花标识的机器号租约表 `sdp_biz.sys_worker_lease`：六个应用都要占用和续租机器号，所以对业务库没有读写权限的五个账号各有这一张表的查询、插入、更新权限，没有删除权限。除此以外 `sdp_gateway` 什么都访问不了，这是正常的。

应用的账号没有建表、改表、建索引、删表的权限，也不要为了方便给它们加。审计库对所有账号只允许追加。

**已知风险（2026-12-04 登记，T-M0-02 验收发现；业务方 2026-12-04 15:01 UTC 定：维持 v8.5.8，不回退、不用 nightly 或 beta，登记为已知风险）**：环境里的 TiDB v8.5.8 对两类查询不检查查询权限——一列都不引用的查询（`SELECT COUNT(*) FROM 表`、`SELECT 1 FROM 表`），以及列只出现在 `GROUP BY` 里的查询（`SELECT COUNT(*) FROM 表 GROUP BY (列 = 值)`）。后一种能把没有授权的表、没有授权的列的内容一位一位问出来，列级授权（`sdp_gateway` 对 `md_brand`、`md_dim_std_alias`）同样挡不住。这是上游已登记并修了的缺陷：pingcap/tidb#71495，修复 PR #71490 于 2026-10-02 合入 `release-8.5` 分支，但截至 2026-12-04 没有发布含它的版本（最新的 v8.5.8 发布于 2026-08-27，之后的 `v8.5.8-2026xxxx-*` 热修镜像也都不含这个提交）；v9.0 只有 beta 和每日构建。本机用单机镜像复现过：v8.5.5 及之前不受影响，v8.5.6、v8.5.7、v8.5.8 受影响，`nightly`（v9.0.0-beta.2.pre）已修。授权本身是对的，应用只发 Mapper 里写好的语句，正常使用不会漏；漏的是拿到应用账号或找到拼 SQL 的地方的人。`./env.sh check` 里有两条探测专门盯这件事（没有授权的账号对别的库的表执行 `SELECT COUNT(*)` 和 `GROUP BY (列 = 值)` 都应当被拒），在现在的版本上这两条是失败的，换到含修复的版本以后应当转为通过。这两条不许标成“可忽略”、不许从失败计数里剔除。**上线门槛（业务方 2026-12-04 15:01 UTC）**：在装上含上游修复提交 `f6bed7b2d19c55851951562f46ad5a5a0025c350` 的 TiDB 发布版、并且这两条探测都通过以前，真实的企业明细数据不进库、系统不上线；在那以前测试环境只放样例数据。上线前检查单里对应的一项在 `docs/dev/tasks/M9.md` 的 T-M9-07。

## 初始化做了什么

`up` 和 `reset` 都会执行，可以重复执行，按这个顺序：

1. 起数据库和中间件，等两套数据库就绪。
2. TiDB：设管理员密码；建库（`init/tidb/01-databases.sql`）；建账号并授权（`02-accounts.sql`）；建 XXL-Job 的调度库表（`03-xxl-job.sql`）。
3. 交易库的迁移和月分区维护（`migrate.sh`，用 `sdp_migrator` 账号），然后是表级授权（`init/tidb/90-table-grants.sql`）、种子数据（`seed/tidb/*.sql`，见“种子数据”）和造数数据（`datagen.sh seed`，见“造数数据”）。
4. StarRocks：设管理员密码；建库（`init/starrocks/01-database.sql`）；建账号并授权（`02-accounts.sql`）；按版本号顺序执行建表脚本（`starrocks-ddl.sh apply`）。
5. 起 XXL-Job。
6. 跑一遍 `check`。

账号每次都是先删掉再重建，所以账号的权限就是授权脚本里写的那些，手工多给的权限会在下一次 `up` 时被收回。

## 种子数据

`deploy/seed/tidb/` 下的脚本是测试环境用的种子数据，`env.sh up`、`reset` 在迁移之后按文件名顺序执行（用管理员账号连 `sdp_biz`），可以重复执行。现在有四个：

| 脚本 | 内容 |
|---|---|
| `10-enterprise.sql` | 种子账号（`seed-accounts.txt`）所在的企业：企业档案、下游企业的板块状态。企业标识是 92 开头的 7 位数，全部是虚构的 |
| `20-agreement.sql` | 《数据授权协议》V1.0 的一行协议版本（正文地址留空）。下游准入要求企业确认现行的协议，没有这一行时确认协议和通过准入都做不了 |
| `30-mill-brand.sql` | 原型里的 7 个生产厂家、8 个品牌（连同别名和适用的大类），都没有关联企业。运营后台“生产厂家与品牌”列表的示例数据 |
| `40-mill-qualification.sql` | 上游种子企业的厂家资格，状态和登录替身里写的一致：甲 9200001 已通过（建筑钢材、热轧板卷）、乙 9200002 已通过（配套辅材）、丙 9200003 没有申请（没有行）、丁 9200004 待初审、戊 9200005 初审驳回、辛 9200021 已通过（管材），有效期至 2031-12-31。连同申请、申报的大类和品牌、材料、资格大类、审核记录共八张表，行的标识在 9410001 至 9410048。脚本是由种子账号真的走一遍申请、初审、复核导出来的，有测试保证脚本和重新生成的一致（`QualificationSeedScriptIT`）；会话接口返回的上游资格状态现在读这些行（T-M1-08） |

不要种子数据时在 `.env` 里写 `SEED_TEST_DATA=0`。`env.sh check` 有一项核对种子企业的行数和脚本里的一致；关掉种子数据时这一项不查。种子数据只进测试环境，迁移脚本里不放测试数据。

## 造数数据

`deploy/datagen.sh` 调测试数据生成器（`backend/sdp-datagen`）往测试环境里灌成批的虚构数据，用法和造的是什么见 `backend/README.md` 的“测试数据生成器”一节。

```bash
deploy/datagen.sh plan S M L   # 只算不写：每一档要造多少行
deploy/datagen.sh load S       # 灌 S 档
deploy/datagen.sh status       # 库里现在有多少造数的行
deploy/datagen.sh clean        # 清掉造数工具造的数据
```

`env.sh up`、`reset` 在种子数据之后执行 `deploy/datagen.sh seed`，灌 S 档；已经灌过就什么都不做。现在灌的是 205 家企业、6 个购买主体、30 个标准仓库，共 935 行，约 1 秒。企业标识是 8 开头的 7 位数，名称以“造数”开头。

造数工具在宿主机上运行，要 JDK 17 或更新；第一次执行会打包（约 15 秒）。宿主机没有 JDK 时 `up`、`reset` 提示一句然后跳过这一步，环境照样起来，装好以后运行 `deploy/datagen.sh seed` 补灌。不要造数数据时在 `.env` 里写 `SEED_DATAGEN=0`。

M、L 两档不许灌进共用的测试环境（TiKV 的内存上限只有 4 GB），脚本会拦住。

## 数据库迁移的规矩

Flyway 在 TiDB 上能用，但**迁移只能由一个地方执行**：由 `deploy/env.sh` 的初始化步骤（上线时是部署步骤）用 `sdp_migrator` 账号执行。六个应用启动时不执行迁移，它们的账号也没有建表改表的权限。

原因是实测发现 Flyway 在 TiDB 上挡不住两个进程同时迁移：同一个版本会被记两次，两个进程都报错退出，之后要手工修复。验证过程见下面的 `verify/oq007.sh`。

迁移脚本、导入工具改了字典内容的表（`md_` 开头、字典接口下发的那 21 张，清单见 `backend/README.md`“字典接口与缓存”），要在同一个事务里把 `md_dict_version` 里对应字典的版本号涨上去：ERP 和各实例的缓存只认版本号，不涨就一直是旧的（OQ-242）。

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

### 几份代码共用一套环境并行开发时

几个 git 工作区共用一套测试环境、各自往同一个库加迁移脚本时，每份代码只带着自己的脚本，库里却已经有别人执行过的版本，正常的迁移和校验会报“已执行的版本本地没有”。这时：

```bash
SDP_MIGRATE_PARALLEL=1 deploy/migrate.sh migrate biz     # 只执行自己目录里有、库里还没执行的版本
SDP_MIGRATE_PARALLEL=1 deploy/migrate.sh validate biz
```

这个开关做三件事：本地没有而库里已经执行的版本不算错；允许补执行比库里最新版本小的版本；整台机器上只让一个 `migrate.sh` 在执行。前提是开工前把版本号的范围分好，各用各的，不撞号。

只给并行开发用。`deploy/env.sh` 不认这个开关；合并以后在主目录不带开关再执行一遍迁移和校验，并跑 `deploy/verify/selftest.sh`（从空库按版本号顺序重新执行全部脚本）。

业务库（`sdp_biz`）版本号的分配记在 `migration/tidb/biz/VERSIONS.md`，新任务开工前先在那里登记一段。几条线合并以后再加脚本，用比已有的都大的号，不往前面各段的空号里插：已经迁移过的库不带开关是按版本号顺序执行的，插在前面的执行不到。

写改表的脚本时注意：TiDB 不能在同一条 `ALTER TABLE` 里给刚加的列建索引（报“column does not exist”），加列和建索引分成两个脚本。脚本执行失败以后，先确认库里没有留下半截的改动，再运行 `deploy/migrate.sh repair <库>` 把失败记录清掉，改好脚本重新执行。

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

默认值在 `deploy/env.defaults`，不要直接改。要改某一项，在 `deploy/.env` 里写同名的变量（这个文件不进版本库）。六个后端应用的环境变量另见上面“应用的环境变量”。例如端口被占用：

```bash
echo 'TIDB_PORT=14000' >> deploy/.env
```

- 改了管理员密码或账号密码以后，要 `reset` 才生效。
- 默认的内存上限是能跑起来的最小配置，够开发、自动化测试和 S 档数据用。跑 M 档性能门禁要更大的机器和更大的上限：在 `deploy/.env` 里调大 `MEM_TIKV`、`MEM_TIDB`、`MEM_STARROCKS`、`STARROCKS_FE_HEAP`、`STARROCKS_BE_MEM_LIMIT`，另写一份调大的 TiKV 配置并用 `TIKV_CONFIG` 指过去。具体取值在做第一个性能门禁时实测后补到这里。

## 验证脚本

| 脚本 | 做什么 | 用时 |
|---|---|---|
| `deploy/env.sh check` | 检查容器、内存上限、有没有异常重启、镜像版本、库、单副本；迁移是不是执行到了最新、月分区是不是提前建好了；用每个账号真的去读、写、改、删、建表，跟授权清单逐格对照，授权和授权脚本逐条对照（含表级），另有两条探测盯 TiDB 查询权限的绕过口（见“账号”一节的已知风险，修复版发布前这两条是失败项）；分析库的建表脚本、有没有外部目录；检查中间件。六个后端应用和前端起着的时候再检查它们：容器健康、没有异常重启、就绪检查、接口文档、页面地址回的是 `index.html`、缓存和安全响应头、按前缀转发有没有转对。它们没起的时候这一组显示“跳过”，不算失败 | 约 20 至 25 秒；应用起着时约 35 秒 |
| `deploy/verify/selftest.sh` | 把 `reset`、`down`、`up` 真的跑一遍：迁移从空库执行到最新、数据保留、重复执行不重复迁移、故意多给权限（库级、表级、建表改表）后 `check` 能不能查出来；最后跑一遍 `migration.sh`。**会清空数据** | 约 6 分钟 |
| `deploy/verify/migration.sh` | 验证迁移入口、月分区维护（提前建、预切分、过期处理、重复执行）、分析库建表脚本执行器。验证用的表都以 `it_` 开头，跑完删掉 | 约 1 分钟 |
| `deploy/verify/oq007.sh` | 验证 Flyway 和 XXL-Job 在 TiDB 上能正常工作。升级这三者任何一个的版本以后重新跑 | 约 1 分钟 |

`selftest.sh` 现在不包含 `up-all`、`up-apps`。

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
| `up`、`down`、`reset` 说“这套测试环境是从别的目录启动的” | 见“怎么用”最后一段。到它说的那个目录去执行 |
| `up-apps` 说某个应用“没有起来”，并打印了它的日志 | 应用启动失败。日志里“Description”“Action”两段是应用自己的说明，照着改。常见的是缺配置（比如身份端口：`APP_IDENTITY_PROVIDER`、`SDP_PORTS_IDENTITY_STUB_SIGNINGKEY`）。这时七个容器都已经停掉，改好以后重新 `up-apps` |
| `up-apps` 等应用就绪时超时 | `deploy/env.sh logs 应用名` 看日志。常见的是数据库账号的授权和迁移不是最新（别的目录里改过），就绪检查一直不过 |
| `check` 的“登录”一组失败 | 身份端口没配成替身、签名密钥没给，或者 `deploy/seed-accounts.txt` 的格式变了（脚本取不是 `#` 开头的第二行的第一列当账号） |
| `check` 报某个应用“异常重启”，日志里有 `OutOfMemoryError` | Java 的内存不够。调大 `APP_JAVA_OPTS` 和 `MEM_APP`，见“应用的环境变量” |
| 浏览器里页面打开了，但请求都是“服务暂不可用” | 对应的后端应用没起来。`deploy/env.sh status` 看一下，再看它的日志 |
| 构建镜像时提示“legacy builder is deprecated” | Docker 没有装 buildx 插件时的提示，不影响构建。脚本只在构建失败时才把这些输出打印出来 |

## 目录

```text
deploy/
  env.sh               统一入口
  env.defaults         默认设置：版本、端口、内存上限、密码、按环境取值的量
  lib.sh               几个脚本共用的函数
  docker-compose.yml   容器编排：数据库和中间件
  docker-compose.apps.yml   容器编排：六个后端应用和前端
  apps.env             六个后端应用共用的环境变量（不含密码）
  apps/backend/        后端应用镜像的做法
  apps/frontend/       前端镜像的做法、网页服务器的站点配置
  config/              各组件的配置文件
  migrate.sh           交易库的迁移和月分区维护
  datagen.sh           测试数据生成器的入口
  migration/tidb/      交易库的迁移脚本，按库分目录；partitions.conf 是月分区的维护规则
  init/tidb/           交易库的建库、账号授权、XXL-Job 调度库表、表级授权
  starrocks-ddl.sh     分析库建表脚本的执行器
  init/starrocks/      分析库的建库、账号授权
  init/starrocks/ddl/  分析库的建表脚本，按版本号顺序执行
  verify/              验证脚本
```
