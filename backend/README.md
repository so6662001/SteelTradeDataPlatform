# 后端工程

Maven 多模块工程。Java 17，Spring Boot 3.5。技术选型和模块划分的依据是 `docs/dev/architecture.md` 第 2 节，编码规范是 `.cursor/rules/10-backend-java.mdc`。

## 需要的软件

- JDK 17 或更新的版本（编译目标是 17）。
- 不用单独装 Maven，用工程自带的 `./mvnw`，第一次运行会自己下载 Maven 3.9.16。

- 跑测试要先把测试环境起起来：`deploy/env.sh up`（见 `deploy/README.md`）。涉及数据库的测试连的是真的 TiDB、StarRocks，不用 H2，不用 MySQL 代替。环境没起来时这些测试会失败并提示“先运行 deploy/env.sh up”，不会悄悄跳过。

## 常用命令

都在 `backend/` 目录下执行。

| 要做什么 | 命令 |
|---|---|
| 编译并跑完全部测试 | `./mvnw verify` |
| 只编译打包，不跑测试 | `./mvnw package -DskipTests` |
| 只跑某个模块的测试（连同它依赖的模块） | `./mvnw verify -pl sdp-common -am` |
| 只跑架构测试 | `./mvnw verify -Dtest='*ArchitectureTest,SdpArch*,SdpApp*' -Dsurefire.failIfNoSpecifiedTests=false` |
| 启动某个应用 | `java -jar sdp-biz-api/target/sdp-biz-api-0.1.0-SNAPSHOT.jar`（先打包） |
| 启动并打开接口文档 | `SDP_API_DOCS_ENABLED=true java -jar sdp-biz-api/target/sdp-biz-api-0.1.0-SNAPSHOT.jar` |

全部测试大约跑 1 分半钟（其中 7 个集成测试类连测试环境）。机器内存紧张时先 `export MAVEN_OPTS=-Xmx768m`，不要同时开几个 Maven 进程。

只跑一个测试类时要带上它依赖的模块：`./mvnw test -pl sdp-engine -am -Dtest='StreamLoad*' -Dsurefire.failIfNoSpecifiedTests=false`。

启动以后：

- 健康检查：`http://127.0.0.1:端口/actuator/health`
- 接口文档（打开了才有）：`http://127.0.0.1:端口/v3/api-docs`

## 模块

库模块（被应用引用，自己不能单独运行）：

| 模块 | 包 | 内容 | 可以依赖 |
|---|---|---|---|
| `sdp-common` | `com.sdp.common` | 统一响应、错误码、异常处理、请求追踪号、请求上下文、各应用共用的默认配置；交易库多数据源、批量写入、键集分页、雪花标识、字段加密 | 不依赖其他模块 |
| `sdp-ports` | `com.sdp.ports` | 货袋子能力的八个端口、本地替身、按配置选实现。用法见 [`sdp-ports/README.md`](sdp-ports/README.md) | common |
| `sdp-masterdata` | `com.sdp.masterdata` | 主数据（现在是空壳） | common、ports |
| `sdp-disclosure` | `com.sdp.disclosure` | 披露判定内核，纯函数（现在是空壳） | 不依赖其他模块，也不依赖 Spring 和数据库 |
| `sdp-engine` | `com.sdp.engine` | 聚合引擎，事实库只有它能访问。现在有分析库的访问组件（查询、Stream Load 导入），引擎本身还没做 | common、ports、masterdata、disclosure |
| `sdp-detail` | `com.sdp.detail` | 需要访问明细库的公共代码。现在只有企业数据密钥的存取（字段加密用）。只有能访问明细库的三个应用引用它 | common |
| `sdp-test-support` | `com.sdp.testsupport` | 只在测试时用：架构规则、应用冒烟测试的公共部分、连测试环境的支持、大表 SQL 守卫 | common |

六个可部署应用：

| 应用 | 包 | 默认端口 | 能用的库 |
|---|---|---|---|
| `sdp-open-gateway` | `com.sdp.app.gateway` | 8101 | 业务库 |
| `sdp-processor` | `com.sdp.app.processor` | 8102 | 业务库、审计库、明细库 |
| `sdp-aggregator` | `com.sdp.app.aggregator` | 8103 | 业务库、审计库、明细库、数据池结果库、事实库 |
| `sdp-upstream-api` | `com.sdp.app.upstream` | 8104 | 业务库、审计库、数据池结果库、事实库 |
| `sdp-downstream-api` | `com.sdp.app.downstream` | 8105 | 业务库、审计库、明细库 |
| `sdp-biz-api` | `com.sdp.app.biz` | 8106 | 业务库、审计库 |

端口可以用环境变量 `SERVER_PORT` 改。“能用的库”照 `docs/dev/architecture.md` 第 2.2 节和第 3.2 节，写在 `sdp-common` 的 `SdpApp` 里（`com.sdp.common.app`），全工程只有这一份：架构测试按它检查代码，应用启动时按它检查数据源配置。

库模块要交给应用的组件，用 Spring Boot 的自动配置登记（照 `sdp-common` 的做法：`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`）。应用的启动类只扫描自己的包。

## 接口的统一约定

### 响应结构

所有接口的响应都是这四个字段（PRD 08 第 10.3 节），成功和失败一样：

```json
{ "code": 0, "message": "成功", "requestId": "req-bb554e2e5cf49e88", "data": { } }
```

控制器返回 `ApiResponse.ok(数据)`；出错时抛 `BizException(错误码)`，不要自己拼失败的响应。

### 错误码

| 分段 | 含义 |
|---|---|
| 0 | 成功 |
| 1xxx | 鉴权与签名 |
| 2xxx | 请求格式 |
| 3xxx | 业务状态 |
| 4xxx | 限流与配额 |
| 5xxx | 平台内部 |

每个错误码带一个 HTTP 状态和一句对外的提示。各模块自己的错误码写成枚举，实现 `ErrorCode` 接口。

- 开放接口的错误码以原型“接口文档”页（`docs/prototype/downstream/api-docs.html`）为准，编号、HTTP 状态、含义都不能改。其中各应用都会用到的 2002、2003、2004、4001、5001、5002 在 `CommonErrorCode` 里；开放接口专用的（签名、粒度冲突、重复提交等）由网关的任务加。
- 页面接口用的错误码原型没有列，放在 x1xx 子段，避开原型已经占用的编号〔开发设计〕：1101 未登录、1102 没有权限、2101 地址不存在、2102 请求方法不支持、2103 内容类型不支持、3101 数据不存在、3102 当前状态不允许这个操作。新加错误码时沿用这个办法，并且有测试检查不和原型的编号撞车。
- 货袋子适配端口的错误码放在 x2xx 子段〔开发设计〕，在 `sdp-ports` 的 `PortErrorCode` 里，共 43 个：1201；3201、3202（公共），3211 到 3218（支付），3221 到 3227（对公核销），3231 到 3234（发票），3241 到 3244（签约），3251 到 3255（通知），3261 到 3264（存储），3271 到 3274（邀请），3281（认证）；4201；5201、5202。每个编号的含义和 HTTP 状态见 [`sdp-ports/README.md`](sdp-ports/README.md) 第 6 节。

已经占用的子段：x0xx 是原型的开放接口，x1xx 是页面接口的公共错误码，x2xx 是适配端口。别的模块新加错误码时另起一个子段，并把占用的范围登记到这里。

### 出错时对外说什么

- 参数校验失败：只说是哪个字段，不回显字段的值。
- 没预料到的异常：对外只说“平台内部错误”，细节只进日志。
- `BizException` 的提示会原样返回给调用方，不要放内部细节；上游接口的提示里不要带企业名称和数量。

### 请求追踪号

每个请求有一个追踪号，格式是 `req-` 加 16 位十六进制，同时出现在响应体的 `requestId`、响应头 `X-Request-Id` 和这个请求的每一行日志里。请求头带了格式正确的 `X-Request-Id` 就沿用（服务之间调用时传下去），格式不对的不用。

### 当前登录的人

企业标识、用户、角色一律从 `RequestContext` 取，不从请求体、查询参数、请求头取：

```java
long enterpriseId = RequestContext.requireEnterpriseId();   // 没登录报 1101，平台运营人员没有所属企业报 1102
CurrentUser user = RequestContext.requireSide(PortalSide.UPSTREAM);  // 不是这一端的人报 1102
```

现在只有这个容器和取用方法，还没有人往里填登录的人，所以所有需要登录的接口都会报 1101。谁来填由 T-M0-05（身份、角色与数据范围）做。

### 接口文档

六个应用都接了 springdoc，输出 `/v3/api-docs`。默认关闭，用环境变量 `SDP_API_DOCS_ENABLED=true` 打开，只在测试环境打开。

### 共用的默认配置

在 `sdp-common/src/main/resources/sdp-defaults.properties`，优先级最低，应用的 `application.yml`、环境变量、启动参数都能覆盖。里面定了：管理端点只开健康检查，错误响应不带异常信息，接口文档默认关闭，日志每行带追踪号。

## 访问数据库的代码放哪

- 访问数据库的代码（Mapper、JdbcTemplate、数据源的使用）只能放在名字带 `persistence.库名` 的包里，库名是 `biz`、`audit`、`detail`、`pool`、`fact` 之一。例如主数据访问业务库的代码放在 `com.sdp.masterdata.persistence.biz`。
- 数据源本身的配置放在 `com.sdp.common.datasource`。
- 事实库的访问代码只能在 `sdp-engine` 里（`com.sdp.engine..persistence.fact`），也只有 `sdp-engine` 能用；其他模块要查事实数据，调引擎对外的接口。

## 数据访问基座

依据是 `docs/dev/architecture.md` 第 3 节。建表、迁移、月分区、授权在部署侧，见 `deploy/README.md`。

### 配置数据源

每个库一组配置，配了哪个库才建哪个库的连接池。六个应用的 `application.yml` 已经按各自能用的库配好：

```yaml
sdp:
  datasource:
    biz:                       # 库：biz、audit、detail、pool（交易库），fact（分析库）
      url: jdbc:mysql://${SDP_TIDB_ADDRESS:127.0.0.1:4000}/sdp_biz
      username: sdp_processor  # 这个应用自己的账号，写死在配置里
      password: ${SDP_TIDB_PASSWORD:}
      max-pool-size: 10        # 以下几项可以不写，这里是默认值
      min-idle: 2
      connection-timeout: 5s
      query-timeout: 30s
```

部署时要给的环境变量：

| 环境变量 | 含义 | 默认值 |
|---|---|---|
| `SDP_TIDB_ADDRESS` | 交易库的地址和端口 | `127.0.0.1:4000` |
| `SDP_TIDB_PASSWORD` | 这个应用的交易库账号的密码 | 没有默认值，不给就启动失败 |
| `SDP_STARROCKS_ADDRESS` | 分析库查询端口的地址（只有聚合、上游查询两个应用用） | `127.0.0.1:9030` |
| `SDP_STARROCKS_PASSWORD` | 分析库账号的密码 | 没有默认值 |
| `SDP_STARROCKS_LOAD_URL` | Stream Load 的地址（只有聚合应用用） | `http://127.0.0.1:8035` |
| `SDP_CRYPTO_LOCAL_MASTER_KEY` | 本地主密钥替身的密钥，只用于本地和测试环境（见“字段加密”） | 没有默认值 |

启动时的检查（第二道闸，第一道是架构测试，第三道是数据库账号的授权）。下面任何一条不满足，应用启动失败：

- 配置了这个应用不该用的库。比如给 `sdp-upstream-api` 配 `sdp.datasource.detail`，哪怕借一个有权限的账号也不行。
- 账号不是这个应用自己的账号，或者用了管理员账号、迁移账号。
- 没有给密码。
- 地址里的库名和配置的库对不上。

数据库连不上时应用照样能启动（连接池是用到时才连），`/actuator/health/readiness` 返回 503 和 `{"status":"DOWN"}`，不带地址、账号、原因；`/actuator/health/liveness` 仍然是正常。就绪检查只看交易库；分析库连不上只影响 `/actuator/health` 的总状态。

应用启动时不跑数据库迁移，类路径上也没有 Flyway。迁移只由部署步骤执行（`deploy/migrate.sh`）。应用的账号没有建表、改表的权限。

### 每个库有什么组件

每个配置了的交易库有一套组件，名字以库名开头。常量在 `SdpDataSources` 里：

| 组件 | 名字（以业务库为例） | 用途 |
|---|---|---|
| 连接池 | `bizDataSource` | 一般不直接用 |
| 事务管理器 | `bizTransactionManager` | `@Transactional(transactionManager = SdpDataSources.BIZ_TX)` |
| 事务模板 | `bizTransactionTemplate` | 编程式事务，`BatchWriter` 用 |
| JdbcTemplate | `bizJdbcTemplate`、`bizNamedJdbcTemplate` | 直接写 SQL |
| MyBatis-Plus | `bizSqlSessionFactory`、`bizSqlSessionTemplate` | Mapper 用 |

- 一个事务只管一个库，没有跨库事务。`@Transactional` 必须写明用哪个库的事务管理器。
- Mapper 接口放在 `com.sdp.模块.….persistence.库名` 包里，加 `@Mapper` 注解，就会绑到这个库上；XML 放在 `src/main/resources/mapper/库名/` 下。
- MyBatis-Plus 的 `BaseMapper` 只用于业务库的小表（见下面“守卫测试”）。
- 主键由应用生成（雪花标识），不用数据库自增。
- 一个事务不超过 1000 行写入。

```java
package com.sdp.masterdata.persistence.biz;

@Mapper
public interface SkuMapper extends BaseMapper<SkuRow> {
}
```

### 批量写入：BatchWriter

一条语句多行（默认 500 行），一个事务不超过 1000 行，不逐行提交。

```java
BatchWriter<SalesLine> writer = BatchWriter
        .<SalesLine>insertInto("sales_line", "enterprise_id", "biz_date", "line_id", "qty")
        .onDuplicateKeyUpdate("qty")          // 主键或唯一键冲突时覆盖这几列；或者 .ignoreDuplicates() 跳过
        .build(detailJdbcTemplate, detailTransactionTemplate,
                line -> new Object[] {line.enterpriseId(), line.bizDate(), line.lineId(), line.qty()});

writer.write(lines);                      // 每 1000 行一个事务，自己开事务
writer.writeInCurrentTransaction(lines);  // 在调用方的事务里写，最多 1000 行（明细和待重算清单要在同一个事务里时用）
```

### 键集分页：KeysetSpec、KeysetCursor

列表不用 `OFFSET`。按排序键接着上一页的最后一行往下取：

```java
KeysetSpec spec = KeysetSpec.descending("biz_date", "line_id");   // 排序键要能唯一确定一行

String sql = "SELECT biz_date, line_id, qty FROM sales_line WHERE enterprise_id = ? AND biz_date >= ? AND biz_date < ?";
List<Object> args = new ArrayList<>(List.of(enterpriseId, from, to));
if (cursor != null) {
    sql += " AND " + spec.predicate();                                         // (biz_date, line_id) < (?, ?)
    args.addAll(KeysetCursor.decode(cursor, LocalDate.class, Long.class));     // 游标不合法报 2003
}
sql += " ORDER BY " + spec.orderBy() + " LIMIT " + spec.fetchSize(pageSize);  // 多取一行，用来判断还有没有下一页
List<Row> rows = detailJdbcTemplate.query(sql, mapper, args.toArray());

KeysetPage<Row> page = spec.page(rows, pageSize, row -> List.of(row.bizDate(), row.lineId()));
// page.items() 是这一页；page.nextCursor() 给前端，下一次原样传回来；没有下一页时是 null
```

每页最多 1000 行。游标只是排序键的编码，不是权限凭证：企业标识一律从 `RequestContext` 取，不放进游标。

### 雪花标识：IdGenerator

注入 `IdGenerator`，`nextId()` 得到一个 `long`。配置了业务库的应用自动有这个组件。

- 结构：41 位毫秒时间（从 2026-01-01 起，够用约 69 年）、10 位机器号、12 位序号。
- 机器号不用配：实例第一次生成标识时在业务库的 `sys_worker_lease` 表里租一个（0 到 1023），定时续租，停机时归还。同一时刻没有两个实例用同一个机器号。
- 时钟回拨：回拨期间沿用上一次的时间继续发号，不会重复；领先真实时钟超过 5 秒（`sdp.id.max-clock-ahead`）时报错，不硬发。
- 业务库连不上、租约续不上时 `nextId()` 抛 `IdGenerationException`，不会发出可能重复的标识。
- 标识超过了 JavaScript 能精确表示的整数范围。给前端的接口里标识怎么传还没有定，见 T-M0-04 的汇报。
- 大表的主键不要以雪花标识开头（写入热点），它排在企业标识和业务日期后面。

可调的参数：`sdp.id.lease-ttl`（租期，默认 3 分钟）、`sdp.id.max-clock-ahead`（默认 5 秒）。

### 字段加密：FieldCrypto

明细库的单价、金额列在应用里加密后再存（architecture.md 第 3.5 节）。能访问明细库的三个应用（数据处理、聚合、下游自查）自动有 `FieldCrypto`。

```java
byte[] cipher = fieldCrypto.encryptDecimal(enterpriseId, "sales_line.unit_price", price);   // 写入前
BigDecimal price = fieldCrypto.decryptDecimal(enterpriseId, "sales_line.unit_price", cipher); // 按权限点解密后
```

- 算法是 AES-256-GCM。每家企业一把数据密钥，数据密钥由主密钥加密后存在明细库的 `enterprise_data_key` 表里，库里没有明文密钥。
- 密文绑定了企业、字段名、密钥版本：拿到别的企业、别的字段上解不开；被改过的密文解不开。同一个值每次加密出来的密文都不一样。
- 字段名用“表名.列名”，定了以后不要改，改了旧数据就解不开。
- 列的类型用 `VARBINARY(64)`，列名以 `_enc` 结尾（一个金额的密文固定 53 个字节，看不出数值大小）。加密列不建索引，不在 SQL 里计算、比较、排序。
- 轮换：`fieldCrypto.rotateKey(enterpriseId)` 生成新版本的数据密钥，新数据用新版本，旧数据仍然能解。
- 日志和异常信息里不出现密钥、明文、密文。不要自己把价格、金额打到日志里。

主密钥通过端口 `MasterKeyPort` 获取（在 `com.sdp.common.crypto`）。生产环境的实现接密钥管理服务，还没有做。本地和测试环境用替身 `LocalMasterKeyPort`：只有给了环境变量 `SDP_CRYPTO_LOCAL_MASTER_KEY`（32 个字节的 Base64）才启用，代码里没有默认的密钥；启用时会打一行警告日志。能访问明细库的应用既没有密钥管理服务的实现、也没给这个环境变量时，启动失败。测试环境用的值在 `deploy/env.defaults` 里。

### 分析库访问：FactDatabase、StreamLoadClient、StreamLoadBatcher

都在 `sdp-engine` 的 `com.sdp.engine.persistence.fact` 包里，只有引擎模块能用（架构测试拦着）。聚合应用要查、要导入，调引擎对外的接口。

- 查询走 MySQL 协议：`factDatabase.jdbc()`、`factDatabase.namedJdbc()`。分析库的连接池不是 Spring 的 `DataSource` 组件，交易库的事务、Mapper 碰不到它。
- 导入走 Stream Load（聚合应用才有 `StreamLoadClient`，上游查询服务的只读账号没有）：

```java
FactTableSpec table = FactTableSpec.primaryKeyTable("fact_sales",
                List.of("biz_date", "enterprise_id", "dim_key"), List.of("qty", "amount"))
        .deleteFiller("qty", 0).deleteFiller("amount", 0);   // 删除行里不能为空的列填什么

StreamLoadBatcher batcher = new StreamLoadBatcher(streamLoadClient, table,
        () -> String.valueOf(idGenerator.nextId()),           // 批次号，标签由它生成
        settings.getBatchMaxRows(), settings.getBatchMaxDelay());

batcher.upsert(bizDate, enterpriseId, dimKey, qty, amount);  // 覆盖
batcher.delete(bizDate, enterpriseId, dimKey);               // 删除
batcher.flushIfDue();   // 攒够行数或者等够时间才真的导入；定时调用
batcher.flush();        // 收尾时把剩下的导进去
```

- 攒批：按行数（`batch-max-rows`，默认 5 万）或时间（`batch-max-delay`，默认 10 秒）攒成一批。不要为一家企业、一个数据池单独导一次。
- 标签幂等：一批一个标签 `sdp_表名_批次号`。导入失败重试时用同一个标签；分析库已经收下的批次不会再导一遍。
- 同一批里对同一个主键的多次操作，以最后一次为准（先删后写得到新值，先写后删就是删掉）。
- 同一张表两次导入的间隔不短于 5 秒（`min-load-interval`，起步值），不够时自动等。这是每个实例各自计的。
- 一次导入要么全部生效，要么全部不生效；有一行不合格就整批失败（`StreamLoadException`，`retryable()` 说明值不值得重试）。

分析库的配置在 `sdp.datasource.fact` 下，除了连接的几项，还有 `stream-load-url`、`min-load-interval`、`load-timeout`、`batch-max-rows`、`batch-max-delay`。

### 守卫测试：大表的 SQL 纪律

`docs/dev/architecture.md` 第 3.3、3.4 节的规则由 `sdp-test-support` 的 `com.sdp.testsupport.guard` 自动检查。全部规则列在 `GuardRule` 里。

`RepoGuardTest` 对整个仓库检查，不用给新写的代码单独登记：

- **迁移脚本**（`MigrationLint`）：不用外键、触发器、存储过程、事件；时间用 `DATETIME(3)`；大表用企业标识开头的聚簇主键，不用自增，索引不以时间列开头，二级索引不超过 3 个；分区表的主键和唯一键包含分区列，分区写法合乎约定并且登记在 `partitions.conf`；加密列是 `VARBINARY` 且不建索引，明细库不出现明文的价格、金额列；等等。
- **代码里的 SQL**（`SqlSourceScanner` 找，`SqlGuard` 查）：Mapper XML 和 `persistence` 包里 Java 源码的 SQL 字符串。访问大表必须带 `enterprise_id = ?`（或 `IN`），分区表还要带业务日期范围；不写 `SELECT *`；不用 `OFFSET`；大表与大表不关联；删除大表的数据要带 `LIMIT` 分批删；不用 `${}`；加密列不参与计算；审计库只追加；等等。

哪些算大表：明细库、审计库、数据池结果库的表都是大表；分区表都是大表；业务库里不分区的大表（企业物料映射这一类）在建表语句前面加一行注释 `-- sdp:big-table 原因` 来声明。只能加，没有办法把一张表从大表里拿掉。

文本检查看不出执行计划。**新写的大表查询要再用 `ExplainGuard` 连测试环境看一次**：造几万行数据，`ANALYZE TABLE`，然后

```java
ExplainGuard guard = new ExplainGuard((sql, args) -> jdbcTemplate.queryForList(sql, args));
guard.analyze(sql, enterpriseId, from, to).assertOk(2_000);   // 没有全表扫描、做了分区裁剪、扫描行数不超过 2000
```

`analyze` 会真的执行一遍，只用于查询；写入语句用 `explain`（只看计划，用估计行数）。例子见 `ExplainGuardIT`。

这些是守卫测试，不许删、不许跳过、不许放宽。几点要知道的：

- 明细库、审计库、数据池结果库的 Mapper 不继承 `BaseMapper`（也不用 `IService`、`ServiceImpl`）：通用方法生成的 SQL 不带企业标识，而且是运行时生成的，文本检查看不到。这三个库的 SQL 一律明确写出来（XML、注解或 JdbcTemplate）。业务库的 Mapper 可以继承 `BaseMapper`，但业务库里的大表（企业物料映射、名额日台账、报送行为记录）同样不要用通用方法和条件构造器去查。
- 文本检查是保守的近似，只认直接写出来的条件。表名要直接写在 SQL 里；为了测试要换成临时表而把表名做成字段 `table` 的，在同一个类里放一个 `DEFAULT_TABLE` 常量。
- 批量写入的行数、事务的行数靠 `BatchWriter` 保证，不靠扫描。
- 分析库的 SQL 这里只查 `SELECT *`；日期范围、数据池成员条件、扫描预算由查询执行器自己保证（architecture.md 第 7 节）。
- 加规则时在 `GuardRule` 里加一项，并在 `GuardRuleExamplesTest` 里补一个违规的例子和一个合规的例子，否则测试失败。

### 写集成测试

集成测试直接连 `deploy/env.sh up` 起好的环境，不用 Testcontainers 再起一套（机器内存不够；Testcontainers 的编排留给 T-M0-09）。

- 测试类加 `@SdpIntegrationTest`。环境没起来时测试失败并提示怎么起。
- 连接信息从 `SdpTestEnv` 取：先看环境变量，再看 `deploy/.env`，最后是 `deploy/env.defaults`。`SdpTestEnv.get().dataSourceProperties(SdpApp.PROCESSOR)` 给出某个应用的全套数据源配置。
- 测试自己建的表、导的数据，表名一律以 `it_` 开头，结束时清掉；不动正式的表。应用账号没有建表权限，建临时表用迁移账号（照 `sdp-test-support` 测试代码里的 `ItDb`）。要用正式表的结构时，照着迁移脚本建一张 `it_` 表（`ItDb.createLike`）。
- 测试跑完以后 `deploy/env.sh check` 仍然要全部通过。
- 每个应用有三组公共测试，继承 `sdp-test-support` 里的基类：`XxxSmokeTest`（能启动、健康检查、统一响应）、`XxxDefaultConfigTest`、`XxxBoundaryTest`（配了不该用的库、没给密码、换成迁移账号，启动失败）。

## 架构测试

规则在 `sdp-test-support` 的 `SdpArchRules` 里，每个应用有一个 `XxxArchitectureTest`，检查这个应用类路径上的全部正式代码：

- 模块依赖方向：见上面“模块”表的“可以依赖”一列；库模块不依赖应用；应用之间互不依赖；正式代码不依赖测试支持模块。
- 披露判定内核不依赖 Spring、不依赖数据库。
- 访问数据库的代码只在 `persistence.库名` 的包里，包名必须写明是哪个库。
- 每个应用的类路径上不能有它不该用的库的访问代码，它自己的代码也不能引用。比如往 `sdp-masterdata` 里加了访问明细库的代码，`sdp-upstream-api` 和 `sdp-biz-api` 的测试就会失败，因为这两个应用都引用了 `sdp-masterdata`。
- 事实库的访问代码只在引擎模块里，只有引擎模块能用。
- `sdp-detail` 只能依赖 `sdp-common`；引擎模块不能依赖 `sdp-detail`（上游查询服务引用了引擎模块，它碰不到明细库）。
- 适配端口的本地替身（`com.sdp.ports..stub..`）只能由端口模块自己按配置登记，其他模块只能用端口接口。

另外两个测试保证规则本身靠得住：

- `SdpArchRulesTest`：拿一组故意违规的类去检查，每条规则都要拦住预期的那个类；再拿一组守规矩的类检查，不能误报。新加规则时必须补一个违规的例子，否则这个测试失败。
- `SdpAppMatrixTest`：`SdpApp` 里“哪个应用能用哪个库”要和 `deploy/init/` 的数据库账号授权脚本对得上，授权不能超出代码规则允许的范围。

这些是守卫测试，和数据库账号授权是两道闸，都不能去掉。要改“哪个应用能用哪个库”，先改架构文档。

## 契约一致性测试

页面接口的契约在仓库根目录的 `contracts/openapi/`，一个应用一个文件（约定见 `contracts/README.md`）。契约先行：先改契约，再改实现；前端的类型和请求方法由契约生成。后端这边由测试保证实现和契约一致。

### 每个应用的测试

`sdp-upstream-api`、`sdp-downstream-api`、`sdp-biz-api` 各有一个 `XxxApiContractTest`，继承 `sdp-test-support` 的 `AbstractContractConformanceTest`：把应用起起来，取它输出的接口文档（`/v3/api-docs`），和 `contracts/openapi/<应用名>.yaml` 比对。

```java
class BizApiContractTest extends AbstractContractConformanceTest {
    BizApiContractTest() {
        super("sdp-biz-api");   // 应用名，也就是契约的文件名
    }
}
```

比什么：

- 契约里的每个地址和方法，后端都实现了。
- 后端 `/api/` 下的每个地址和方法，契约里都有。不在 `/api/` 下的不看：`/stub/` 下替身专用的地址、管理端点都不进契约。
- 参数：名字、位置、类型、必填与否。
- 请求体、成功响应里 `data` 的内容：字段名、类型（包括能不能是 `null`、枚举的取值、契约写了的 `format`）、必填与否，逐层往下比。后端多返回一个字段、少一个字段都算不一致。
- 成功时的 HTTP 状态，以及返回的是统一结构。

不比：说明文字、示例、长度和取值范围这类约束、出错的响应（出错的响应由统一的异常处理给出）。

两边的写法不必一样，意思一样就行：用不用 `$ref`、schema 叫什么名字、“可以是 null”怎么写，都不算差异。

应用还没有契约文件时（现在的 `sdp-upstream-api`、`sdp-downstream-api`），这个测试要求它也没有 `/api/` 下的接口：先有契约，再有接口。

单独跑：

```bash
flock /tmp/sdp-mvn.lock ./mvnw test -pl sdp-biz-api -am -Dtest='BizApiContractTest' -Dsurefire.failIfNoSpecifiedTests=false
```

它和 `XxxSmokeTest` 的启动方式完全一样，同一个模块里共用一个已经起好的应用，不会多起一次。

### 没通过时怎么办

失败信息逐条列出不一致的地方，例如：

```
sdp-biz-api 的实现和契约 contracts/openapi/sdp-biz-api.yaml 有 2 处不一致。契约先行：先改契约，再改实现。
  - 契约里有，后端没有实现：GET /api/biz/session
  - 类型不一样：GET /api/biz/session 响应 200 data.unreadCount（契约：integer（int32）；后端：integer（int64））
```

- 实现没有照契约做：改实现。
- 契约该改：先改 `contracts/openapi/` 下的文件，在 `frontend/` 下运行 `pnpm check:contracts` 和 `pnpm gen:api`，再改实现。
- 这是守卫测试，不要删、不要跳过、不要加条件。

### 后端怎么写才和契约对得上

接口文档是 springdoc 按代码生成的，下面几处要写明，否则生成出来的和契约对不上（例子见 `sdp-test-support` 测试代码里的 `ContractFixtureApp`）：

| 契约里的写法 | 后端的写法 |
|---|---|
| 返回内容里必有的字段（`required`） | 字段上标 `@Schema(requiredMode = RequiredMode.REQUIRED)` |
| 请求体里必填的字段 | Bean Validation 的 `@NotNull`、`@NotBlank`、`@NotEmpty`（springdoc 认得它们），不用再标 `@Schema` |
| 可以是 `null` 的字段（`type: [number, 'null']`），例如被屏蔽的数值 | `@Schema(types = {"number", "null"})`；字符串是 `{"string", "null"}` |
| 可选的字段（不在 `required` 里） | 什么都不标 |
| 标识（名字以 `Id` 结尾，契约里是 `string`） | Java 里用 `String`，不要用 `long`（雪花标识超出了 JavaScript 能精确表示的整数范围） |
| 枚举 | Java 的 `enum`，常量名和契约里的取值一字不差 |
| `format: date`、`format: date-time` | `LocalDate`、`OffsetDateTime` |
| `format: int32` 的整数 | `int` 或 `Integer`；`long` 生成出来是 `int64`，对不上 |
| 没有返回内容（`data` 是 `null`） | 返回 `ApiResponse<Void>` |
| 必填的查询参数 | `@RequestParam`；可选的写 `@RequestParam(required = false)` |

控制器直接返回 `ApiResponse<T>`，不要返回 `ResponseEntity<?>` 或 `Object`，否则接口文档里看不出 `data` 的结构。

### 比对器自己靠不靠得住

`ContractComparatorTest`（在 `sdp-test-support` 里）用一份夹具契约 `contracts/fixtures/sdp-fixture-api.yaml` 和照它实现的夹具应用 `ContractFixtureApp` 证明：

- 一致的时候不误报（比的是 springdoc 真实输出的接口文档，不是手写的样例）。
- 不一致的时候逐个报出来：多一个接口、少一个接口、字段类型不同、少一个必填字段、多返回一个字段、必填与否不同、能不能是 `null` 不同、枚举不同、参数不同、请求体不同、成功状态不同、返回的不是统一结构。
- 读不懂的写法（例如 `allOf` 合并多个 schema）报出来，不当成一致。

读契约用的是 Spring Boot 自带的 SnakeYAML，没有加新的库。契约的写法限制在比对器、前端的生成器、mock 的校验三处都认识的范围内，由前端的 `pnpm check:contracts` 检查（`frontend/README.md`“契约检查”）。

## 新加一个接口时

1. 控制器放在应用的包里，返回 `ApiResponse`。
2. 参数用 Bean Validation 注解校验（`@Valid`、`@NotNull` 等），校验失败由统一异常处理返回 2002 或 2003。
3. 需要登录的，从 `RequestContext` 取当前的人和企业。
4. 出错抛 `BizException`，错误码用已有的，没有合适的就在本模块的错误码枚举里加。
5. 写测试：正常情况、校验失败、没登录、换一个企业或角色拿不到。
