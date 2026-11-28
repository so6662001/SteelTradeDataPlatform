# 后端工程

Maven 多模块工程。Java 17，Spring Boot 3.5。技术选型和模块划分的依据是 `docs/dev/architecture.md` 第 2 节，编码规范是 `.cursor/rules/10-backend-java.mdc`。

## 需要的软件

- JDK 17 或更新的版本（编译目标是 17）。
- 不用单独装 Maven，用工程自带的 `./mvnw`，第一次运行会自己下载 Maven 3.9.16。

现在的测试不需要数据库和中间件。从 T-M0-04 起，涉及数据库的测试要用 Docker 起真的 TiDB、StarRocks。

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

全部测试大约跑 40 秒。

启动以后：

- 健康检查：`http://127.0.0.1:端口/actuator/health`
- 接口文档（打开了才有）：`http://127.0.0.1:端口/v3/api-docs`

## 模块

库模块（被应用引用，自己不能单独运行）：

| 模块 | 包 | 内容 | 可以依赖 |
|---|---|---|---|
| `sdp-common` | `com.sdp.common` | 统一响应、错误码、异常处理、请求追踪号、请求上下文、各应用共用的默认配置 | 不依赖其他模块 |
| `sdp-ports` | `com.sdp.ports` | 货袋子能力的端口和本地替身（现在是空壳） | common |
| `sdp-masterdata` | `com.sdp.masterdata` | 主数据（现在是空壳） | common、ports |
| `sdp-disclosure` | `com.sdp.disclosure` | 披露判定内核，纯函数（现在是空壳） | 不依赖其他模块，也不依赖 Spring 和数据库 |
| `sdp-engine` | `com.sdp.engine` | 聚合引擎，事实库只有它能访问（现在是空壳） | common、ports、masterdata、disclosure |
| `sdp-test-support` | `com.sdp.testsupport` | 只在测试时用：架构规则、应用冒烟测试的公共部分 | common |

六个可部署应用：

| 应用 | 包 | 默认端口 | 能用的库 |
|---|---|---|---|
| `sdp-open-gateway` | `com.sdp.app.gateway` | 8101 | 业务库 |
| `sdp-processor` | `com.sdp.app.processor` | 8102 | 业务库、审计库、明细库 |
| `sdp-aggregator` | `com.sdp.app.aggregator` | 8103 | 业务库、审计库、明细库、数据池结果库、事实库 |
| `sdp-upstream-api` | `com.sdp.app.upstream` | 8104 | 业务库、审计库、数据池结果库、事实库 |
| `sdp-downstream-api` | `com.sdp.app.downstream` | 8105 | 业务库、审计库、明细库 |
| `sdp-biz-api` | `com.sdp.app.biz` | 8106 | 业务库、审计库 |

端口可以用环境变量 `SERVER_PORT` 改。“能用的库”照 `docs/dev/architecture.md` 第 2.2 节和第 3.2 节，写在 `sdp-test-support` 的 `SdpApp` 里，由架构测试执行。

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
- 数据源本身的配置放在 `com.sdp.common.datasource`（T-M0-04 建）。
- 事实库的访问代码只能在 `sdp-engine` 里（`com.sdp.engine..persistence.fact`），也只有 `sdp-engine` 能用；其他模块要查事实数据，调引擎对外的接口。

## 架构测试

规则在 `sdp-test-support` 的 `SdpArchRules` 里，每个应用有一个 `XxxArchitectureTest`，检查这个应用类路径上的全部正式代码：

- 模块依赖方向：见上面“模块”表的“可以依赖”一列；库模块不依赖应用；应用之间互不依赖；正式代码不依赖测试支持模块。
- 披露判定内核不依赖 Spring、不依赖数据库。
- 访问数据库的代码只在 `persistence.库名` 的包里，包名必须写明是哪个库。
- 每个应用的类路径上不能有它不该用的库的访问代码，它自己的代码也不能引用。比如往 `sdp-masterdata` 里加了访问明细库的代码，`sdp-upstream-api` 和 `sdp-biz-api` 的测试就会失败，因为这两个应用都引用了 `sdp-masterdata`。
- 事实库的访问代码只在引擎模块里，只有引擎模块能用。

另外两个测试保证规则本身靠得住：

- `SdpArchRulesTest`：拿一组故意违规的类去检查，每条规则都要拦住预期的那个类；再拿一组守规矩的类检查，不能误报。新加规则时必须补一个违规的例子，否则这个测试失败。
- `SdpAppMatrixTest`：`SdpApp` 里“哪个应用能用哪个库”要和 `deploy/init/` 的数据库账号授权脚本对得上，授权不能超出代码规则允许的范围。

这些是守卫测试，和数据库账号授权是两道闸，都不能去掉。要改“哪个应用能用哪个库”，先改架构文档。

## 新加一个接口时

1. 控制器放在应用的包里，返回 `ApiResponse`。
2. 参数用 Bean Validation 注解校验（`@Valid`、`@NotNull` 等），校验失败由统一异常处理返回 2002 或 2003。
3. 需要登录的，从 `RequestContext` 取当前的人和企业。
4. 出错抛 `BizException`，错误码用已有的，没有合适的就在本模块的错误码枚举里加。
5. 写测试：正常情况、校验失败、没登录、换一个企业或角色拿不到。
