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

全部测试大约跑 2 分钟（118 个测试类、1783 个测试，其中类名以 `IT` 结尾的连测试环境）。机器内存紧张时先 `export MAVEN_OPTS=-Xmx768m`，不要同时开几个 Maven 进程。

只跑一个测试类时要带上它依赖的模块：`./mvnw test -pl sdp-engine -am -Dtest='StreamLoad*' -Dsurefire.failIfNoSpecifiedTests=false`。

启动以后：

- 健康检查：`http://127.0.0.1:端口/actuator/health`
- 接口文档（打开了才有）：`http://127.0.0.1:端口/v3/api-docs`

## 模块

库模块（被应用引用，自己不能单独运行）：

| 模块 | 包 | 内容 | 可以依赖 |
|---|---|---|---|
| `sdp-common` | `com.sdp.common` | 统一响应、错误码、异常处理、请求追踪号、请求上下文、各应用共用的默认配置；交易库多数据源、批量写入、键集分页、雪花标识、字段加密 | 不依赖其他模块 |
| `sdp-ports` | `com.sdp.ports` | 货袋子能力的九个端口（八项业务能力加身份）、本地替身、按配置选实现。用法见 [`sdp-ports/README.md`](sdp-ports/README.md) | common |
| `sdp-masterdata` | `com.sdp.masterdata` | 主数据。现在有行政区划字典与同步、标准仓库与别名（见“地区与标准仓库”），品类树、品名、计量与换算、品名和材质的兼容性规则（见“品类树、品名与计量”），统计维度、分段、标准取值表、规格归一和理论重量（见“统计维度、分段与取值表”），材质牌号、生产厂家与品牌（见“材质、生产厂家与品牌”），给 ERP 的字典查询与多级缓存（见“字典接口与缓存”） | common、ports |
| `sdp-disclosure` | `com.sdp.disclosure` | 披露判定内核，纯函数（两级聚合的第二级、门槛判定、比率类指标、取整和企业数区间），见“披露判定内核”；子包 `rollup` 是合并、上卷与补充屏蔽，见“合并、上卷与补充屏蔽” | 不依赖其他模块，也不依赖 Spring 和数据库 |
| `sdp-engine` | `com.sdp.engine` | 聚合引擎，事实库只有它能访问。现在有分析库的访问组件（查询、Stream Load 导入）和查询准入（子包 `admission`：查询形态校验、可见范围、品类有效池，见“查询准入”），查询执行器还没做 | common、ports、masterdata、disclosure |
| `sdp-detail` | `com.sdp.detail` | 需要访问明细库的公共代码。现在只有企业数据密钥的存取（字段加密用）。只有能访问明细库的三个应用引用它 | common |
| `sdp-audit` | `com.sdp.audit` | 审计组件的实现和审计库的访问代码。只有能用审计库的五个应用引用它，网关不引用。用法见下面“审计留痕” | common |
| `sdp-notify` | `com.sdp.notify` | 通知组件的实现：发件箱、投递、站内信、外部通道的发送和重试、模板配置。业务代码发布通知用 `com.sdp.common.notify` 的接口，不引用这个模块。业务后台、数据处理、上游查询、下游业务四个应用引用它。用法见下面“通知组件” | common、ports |
| `sdp-params` | `com.sdp.params` | 参数中心与双人复核的实现：变更单的状态机、到时间生效、带缓存的读取。别的模块读参数、登记可复核的变更类型用 `com.sdp.common.params` 的接口。六个应用都引用它。用法见下面“参数中心与双人复核”。分品类披露粒度（包 `com.sdp.params.disclosure`，T-M4-03）也在这个模块里，见“披露参数与分品类披露粒度” | common |
| `sdp-enterprise` | `com.sdp.enterprise` | 企业档案、下游企业板块状态机和状态变更事件、购买主体与集团归并（见“企业与购买主体”），运营侧的企业状态管理（见“企业状态管理（运营侧）”），下游准入与入驻（见“下游准入与入驻”），上架、画像与经营大类（见“上架、画像与经营大类”），厂家资格认证（见“厂家资格认证”），可见范围变更（包 `com.sdp.enterprise.scope`，见“可见范围变更”）。业务后台、下游业务服务、上游查询服务引用它：下游业务服务只用准入和上架，上游查询服务只用厂家资格认证和可见范围变更 | common、ports |
| `sdp-access` | `com.sdp.access` | 接入应用、密钥与沙箱：应用的状态机、密钥的生成和加密保存、IP 白名单、调用日志的写入入口和查询，给开放接入网关的只读入口（`com.sdp.access.gateway`）。下游业务服务、业务后台服务引用它，开放接入网关以后也引用。见“接入应用、密钥与沙箱” | common、ports |
| `sdp-datagen` | `com.sdp.datagen` | 测试数据生成器，命令行程序，不随应用部署，任何模块和应用都不引用它。见“测试数据生成器” | common、ports、masterdata、enterprise |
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

已经占用的子段：x0xx 是原型的开放接口，x1xx 是页面接口的公共错误码，x2xx 是适配端口，x3xx 是身份与权限（`AuthErrorCode`，见“身份、角色与数据范围”），x4xx 是审计组件（`AuditErrorCode`，见“审计留痕”）。

子段不够每个模块占一个，x5xx 起按业务域分，一个子段里再按后两位分给各模块〔开发设计〕：

| 子段 | 业务域 | 后两位 | 模块 | 错误码在哪 |
|---|---|---|---|---|
| x5xx | 平台基础组件 | 01 至 29 | 通知组件 | `NotifyErrorCode`，见“通知组件” |
| x5xx | 平台基础组件 | 30 至 59 | 参数中心与双人复核 | `ParamErrorCode`，见“参数中心与双人复核” |
| x6xx | 主数据与企业 | 01 至 19 | 地区与标准仓库 | `RegionErrorCode`，见“地区与标准仓库” |
| x6xx | 主数据与企业 | 20 至 39 | 品类树、品名与计量 | `CategoryErrorCode`，见“品类树、品名与计量” |
| x6xx | 主数据与企业 | 40 至 59 | 下游准入与入驻 | `AdmissionErrorCode`，见“下游准入与入驻” |
| x6xx | 主数据与企业 | 60 至 99 | 企业与购买主体 | `EnterpriseErrorCode`，60 至 80 见“企业与购买主体”，81 至 87 见“企业状态管理（运营侧）” |
| x7xx | 主数据与企业（续） | 01 至 29 | 统计维度、分段与取值表 | `DimensionErrorCode`（现在用到 01 至 20），见“统计维度、分段与取值表” |
| x7xx | 主数据与企业（续） | 30 至 49 | 材质、生产厂家与品牌 | `MaterialErrorCode`（现在用到 30 至 42），见“材质、生产厂家与品牌” |
| x7xx | 主数据与企业（续） | 50 至 69 | 厂家资格认证 | `QualificationErrorCode`（50 至 69），见“厂家资格认证” |
| x7xx | 主数据与企业（续） | 70 至 89 | 上架、画像与经营大类 | `ListingErrorCode`（现在用到 70 至 87），见“上架、画像与经营大类” |
| x7xx | 主数据与企业（续） | 90 至 99 | 没有分出去 | 第五批给厂家资格认证、上架的收尾留的，收尾没有新加错误码，这一段空着 |
| x8xx | 主数据变更、披露参数与接入 | 01 至 19 | 主数据变更流程 | `MasterChangeErrorCode`（现在用到 2801、2802、3801 至 3810），见“主数据变更流程” |
| x8xx | 主数据变更、披露参数与接入 | 20 至 39 | 披露参数与分品类披露粒度 | `DisclosureParamErrorCode`（现在用到 2820 至 2823、3820 至 3823、5820），见“披露参数与分品类披露粒度” |
| x8xx | 主数据变更、披露参数与接入 | 40 至 69 | 接入应用、密钥与沙箱 | `AccessErrorCode`（现在用到 3840 至 3856、5840），见“接入应用、密钥与沙箱” |
| x8xx | 主数据变更、披露参数与接入 | 70 至 99 | 没有分出去 | 空着 |
| x9xx | 字典、范围变更、网关与上传设置 | 01 至 09 | 字典接口与缓存，现在用到 2901、2902、2903、3901 | `DictErrorCode`；对外由网关换成 2003、3007，见“字典接口与缓存” |
| x9xx | 字典、范围变更、网关与上传设置 | 10 至 29 | 可见范围变更，现在用到 3910 至 3924 | `ScopeChangeErrorCode`，见“可见范围变更” |
| x9xx | 字典、范围变更、网关与上传设置 | 30 至 39 | 开放接入网关内部用的（只进日志），现在用到 5930 至 5934 | `GatewayErrorCode`；开放接口对外的错误码是原型定的 x0xx（`OpenErrorCode`），不在这一段，见“开放接入网关” |
| x9xx | 字典、范围变更、网关与上传设置 | 40 至 59 | 上传设置与粒度，现在用到 3940 至 3949 | `UploadSettingErrorCode` |
| x9xx | 字典、范围变更、网关与上传设置 | 60 至 69 | 上传条件规则，现在用到 3960 至 3969（这一段用完了） | `UploadRuleErrorCode`，见“上传条件规则” |
| x9xx | 字典、范围变更、网关与上传设置 | 70 至 79 | 价格上传与字段丢弃，现在用到 3970 至 3979（这一段用完了） | `PriceUploadErrorCode`，见“价格上传与字段丢弃” |
| x9xx | 字典、范围变更、网关与上传设置 | 80 至 89 | 披露粒度的两条规则（T-M4-24、T-M4-25），现在用到 3980、3981 | `DisclosureRuleErrorCode`，见“披露参数与分品类披露粒度”。x8xx 的 20 至 39 归披露参数，但这两个任务分到的是这一段 |
| x9xx | 字典、范围变更、网关与上传设置 | 90 至 99 | 没有分出去 | 空着 |

别的模块新加错误码时，在所属业务域的子段里取一段没人用的后两位（没有合适的业务域就另起一个子段），并登记到这张表里。每个模块的错误码枚举都有测试检查不出自己的范围、不和别的编号撞。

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

登录的人由三个有页面接口的应用在每个请求开始时填进去、请求结束时清掉，页面接口还必须声明权限，见下面“身份、角色与数据范围”一节。开放网关、数据处理、聚合三个应用不接登录，在它们里面 `RequestContext` 里没有登录的人。

### 接口文档

六个应用都接了 springdoc，输出 `/v3/api-docs`。默认关闭，用环境变量 `SDP_API_DOCS_ENABLED=true` 打开，只在测试环境打开。

### 共用的默认配置

在 `sdp-common/src/main/resources/sdp-defaults.properties`，优先级最低，应用的 `application.yml`、环境变量、启动参数都能覆盖。里面定了：管理端点只开健康检查，错误响应不带异常信息，接口文档默认关闭，日志每行带追踪号。

## 身份、角色与数据范围

对应 PRD 01 第 3 节（三种身份、板块角色、功能权限矩阵）、AUTH-01、AUTH-02、SEC-01。代码在 sdp-common 的 `com.sdp.common.auth`；登录态从哪里来由 sdp-ports 的账号与登录端口提供（[`sdp-ports/README.md`](sdp-ports/README.md) 第 5.9 节）。

### 一个请求进来以后发生什么

只有 sdp-upstream-api、sdp-downstream-api、sdp-biz-api 三个应用接了登录（`SdpApp.servesPages()`）。每个请求由 `AccessInterceptor` 处理：

1. 通过账号与登录端口验证请求带的登录凭据，得到 `LoginAccount`：用户、所属企业、有哪几种身份（上游、下游、平台）、每种身份下的角色。
2. 定下这次请求**在哪一端**（`LoginSessions`）：只有一种身份的就是那一端；同时有上游和下游身份的，看业务库的 `identity_active_portal` 表里记的是哪一端，没切换过的先进下游经销端。
3. 定下**生效的角色**：只取当前这一端的角色；不认识的角色编码丢掉；同一个账号同时带了安全审计员和运营，两个都不生效（见下面“互斥”）。
4. 把结果填进 `RequestContext`，再按控制器方法上的声明检查权限。请求结束时清掉。

出错时的响应：

| 情形 | HTTP | 错误码 |
|---|---|---|
| 没有登录，或者登录凭据是伪造的、被改过、过期了 | 401 | 1101 |
| 已经登录，但不是这一端的人，或者角色没有声明的权限点 | 403 | 1102 |
| 账号没有开通上下游数据板块的任何身份 | 403 | 1102 |
| 想切换到自己没有的身份 | 403 | 1102 |
| 改数据的请求不是本站页面发起的 | 403 | 1301 |

### 怎么声明权限

`/api/` 下的每个页面接口都必须在控制器方法（或控制器类）上写一种声明，**没写的启动就失败**，启动日志里指出是哪个接口；地址不以本应用的前缀（`/api/upstream/`、`/api/downstream/`、`/api/biz/`）开头的也启动失败。每个应用有一个 `XxxAccessTest` 守卫测试把这件事放进构建里。

```java
@RequirePermission(feature = Feature.UP_DASHBOARD, level = AccessLevel.READ)     // 能看聚合看板的角色
@GetMapping("/api/upstream/dashboard/summary")
public ApiResponse<SummaryView> summary() { … }

@RequirePermission(feature = Feature.UP_MEMBERS, level = AccessLevel.OPERATE)    // 能管成员的角色
@PostMapping("/api/upstream/members")
public ApiResponse<Void> addMember(@Valid @RequestBody AddMemberRequest request) { … }

@RequirePermission(feature = Feature.OP_PRICE_CONTROL, level = AccessLevel.OPERATE, action = FeatureAction.REVIEW)
@PostMapping("/api/biz/admin/price-gate/reviews")                                // 矩阵里写“●（复核）”的格子
public ApiResponse<Void> review(…) { … }

@RequireAnyPermission({                                                          // 几个权限点满足其一
        @RequirePermission(feature = Feature.DN_DAILY_SUMMARY, level = AccessLevel.READ),
        @RequirePermission(feature = Feature.DN_DATA_CHECK, level = AccessLevel.READ)})

@RequireLogin                                                                    // 只要登录，不看角色
```

- **权限点**是“功能 × 可操作或只读”。`Feature` 的每一项对应 PRD 01 第 3.4 节矩阵的一行（`title()` 就是那一行的原文），`AccessLevel.READ` 是只读、`OPERATE` 是可操作；可操作包含只读。
- 15 个角色各有哪些权限点写在 `RolePermissions` 这一张表里。`RolePermissionsMatrixTest` 读 PRD 的三张表逐格核对，PRD 改了矩阵、代码没跟着改，构建失败。**不要在别处另写“哪个角色能做什么”的判断。**
- 2026-12-03 平台运营后台加了一行 `OP_EXPORT_TAKEDOWN`“导出文件下架”（业务方 2026-12-03 12:54 UTC 确认：运营也可以申请，复核仍须是安全审计员或超级管理员）：运营 `Grant.operateOnly(APPLY)`，安全审计员、超级管理员可操作，其余角色没有。接口上申请用 `action = FeatureAction.APPLY`，复核（通过、驳回）用 `FeatureAction.REVIEW`；申请人本人不能复核在业务里按用户标识判。“防反推参数”一行没有动，运营对它仍只读。现在一共 54 行功能。
- 矩阵里带括号的格子（“●（申请）”“●（隔离）”“●（复核）”“●（配置）”“●（审计）”“●（打款复核）”）只允许括号里那一个动作，声明时用 `action` 指明；没指明动作的 `OPERATE` 对这些格子不放行。带星号的格子（受配额、不含业务数值、默认）权限点照给，附带的限制（`Grant.note()`）由对应的业务功能去落实。“○（经授权）”（下游数据管理员看价格与金额列）按角色默认不给，成员级的授权由做 AUTH-07 的任务加。
- 声明了具体权限点的接口自然只有那一端的人能进（权限点分属三端）。`@RequireLogin` 的接口三端的人都能进，要限定在某一端时在方法里调 `RequestContext.requireSide(...)`。
- 同一个接口只能写一种声明；`@RequireAnyPermission` 里至少要有一个权限点。写错了启动失败。
- 现在没有“不用登录就能访问”的页面接口，也没有对应的声明。以后确实需要时再加，并且要过评审。
- `/api/` 以外的地址（健康检查、接口文档）不归这里管；`/stub/` 下只有替身的登录页。

方法里还要细分时（比如同一个接口，有的字段只给某些角色）：

```java
if (Permissions.has(Feature.DN_PRICE_COLUMNS, AccessLevel.READ)) { … }           // 问一下，不抛错
Permissions.require(Feature.UP_EXPORT, AccessLevel.OPERATE);                     // 没有就抛 1102
```

### 怎么取当前的人，数据范围怎么保证

```java
long enterpriseId = RequestContext.requireEnterpriseId();            // 当前企业。查数据、写数据都用它限定范围
CurrentUser user = RequestContext.requireSide(PortalSide.UPSTREAM);  // 当前的人，并确认在上游厂家端
```

`CurrentUser` 里有用户标识、登录账号、姓名、企业标识（平台运营人员没有）、当前所在的端、生效的角色编码。需要企业名称、这个账号有哪几种身份时，控制器方法加一个 `LoginSession` 参数就能拿到（会话接口就是这样做的）。

**企业标识、用户标识、角色、所在的端一律只从登录态来。**请求参数、请求体、请求头里带这些东西不起作用——不是因为有什么过滤，而是因为没有任何代码去读它们：

- 请求的数据结构里不要放 `enterpriseId`、`userId`、`roles` 这类字段；前端也不会传（契约约定）。
- 要操作“别的企业”的数据的接口（只有平台运营后台有），那个企业标识是业务参数，叫它实际的名字（例如 `targetEnterpriseId`），并且接口声明的必须是平台的权限点。
- 每个接口的测试要有反向用例：换一个企业、换一个角色、换一端、改参数，确认拿不到。可以照 `UpstreamApiAccessTest`、`DownstreamApiAccessTest`、`SessionApiTest` 的写法。

### 双身份和显式切换

- 一个账号同一时间只在一个端里。同时有上游和下游身份的企业，必须调 `POST /api/biz/session/switch-portal` 显式切换（契约 `contracts/openapi/sdp-biz-api.yaml`）；在请求里说“我现在在上游”没有用。
- 切换的结果记在业务库的 `identity_active_portal` 表（迁移脚本 `biz/V10`），按账号记，不按登录凭据记：切换以后这个账号所有的登录凭据、在三个应用里的下一次请求都按新的身份处理，旧身份的接口返回 1102；重新登录也不会回到原来的端。
- 只能切到自己有的身份，否则 1102；切到当前所在的端原样返回。
- 这张表只有业务后台能写（sdp_biz 账号），上游查询服务、下游业务服务的账号只有查询权限。只有双身份的账号才会查这张表，按主键点查。
- 平台运营人员没有企业身份，不参与切换。“平台角色默认不能打开下游企业的明细”是访问工单的事，由后面的任务做。

### 安全审计员与运营互斥

PRD 要求安全审计员与运营角色互斥。角色是在货袋子那边分配的，本板块拦不住分配，所以在生效的时候处理：**同一个账号同时带了 `OP_AUDITOR` 和 `OP_OPERATOR`，两个都不生效**，账号上别的角色照常生效，并记一条 `ROLE_CONFLICT` 留痕事件（同一个账号十分钟内只记一次）。这是保守的做法〔开发设计〕：不替业务方决定“以哪个为准”，让这个账号用不了这两个角色的功能，直到有人去改正角色分配。种子账号 `op_conflict` 可以看到效果。

### 跨站请求的防护

登录态放在浏览器自动携带的 Cookie 里，所以要防别的网站替用户发请求。一共三层：

1. 登录 Cookie 带 `HttpOnly` 和 `SameSite=Lax`：页面脚本读不到；别的网站发起的 POST 请求，浏览器不带这个 Cookie。
2. 服务端检查（`CrossSiteRequestGuard`）：`/api/` 和 `/stub/` 下 GET、HEAD、OPTIONS 以外的请求，看浏览器自己加的、页面脚本改不了的请求头。有 `Sec-Fetch-Site` 时只放行 `same-origin` 和 `none`；没有它但有 `Origin` 时，`Origin` 的主机和端口要和 `Host` 一样。不满足的返回 1301。两个头都没有的放行（脚本、测试工具，它们不会自动带上用户的 Cookie）。
3. 写接口的规矩：**改数据的接口一律不用 GET**；请求体用 JSON（页面表单发不出 `application/json`）。

所以前端的非 GET 请求必须是同源的（经同一个域名和端口的反向代理转到三个应用）。反向代理如果改写了 `Host`，把页面的来源配到 `sdp.auth.trusted-origins`（例如 `https://sdp.example.com`，多个用逗号分隔），默认是空。

### 需要留痕的事

SEC-04 要求登录、权限变更留痕。身份和权限这一块需要留痕的事都从一个地方发出来：`SecurityEventPublisher`，事件是 `SecurityEvent`（类型、时刻、请求追踪号、用户、账号、企业、所在的端、生效的角色、补充说明；不带姓名、企业名称、登录凭据）。

每个事件有两个去处，各由一个监听者（`SecurityEventListener`）负责：

- **审计库**（正式的留痕）：`AuditingSecurityEventListener`，调审计组件（见下面“审计留痕”一节）写进 `sdp_audit.audit_log`。排在前面。
- **应用日志**：`LoggingSecurityEventListener`，写进名叫 `sdp.security` 的日志，每一次事件都写，不限频。排查问题用，不是留痕的依据。

三个有页面接口的应用都接了。**没有审计组件（`AuditLogger`）时应用启动失败**，不会退回“只写日志”。

**每种事件在审计里记成什么**（操作类型和动作见“审计留痕”一节的表）：

| 事件 | 什么时候发 | 审计动作（操作类型） | 记成 | 对象 | 前后值 |
|---|---|---|---|---|---|
| `LOGIN_SUCCEEDED` | 替身登录页登录成功。真的登录发生在货袋子那边 | `LOGIN`（登录） | 一行成功 | 账号 | 无 |
| `LOGIN_REJECTED` | 替身登录页上填了不存在的账号 | `LOGIN`（登录） | 一行失败 1101 | 无（对方填的账号不记） | 无 |
| `LOGOUT` | 替身登录页退出 | `LOGOUT`（登录） | 一行成功 | 账号 | 无 |
| `CREDENTIAL_REJECTED` | 请求带了登录凭据但验不过（伪造、被改、过期） | `CREDENTIAL_REJECTED`（登录） | 一行失败 1101 | 无；依据里是原因的类别 | 无 |
| `PORTAL_SWITCHED` | 显式切换身份 | `PORTAL_SWITCH`（登录） | 两行：先“开始”，做完再记成功或失败 | 要切换到的端 | 前：所在的端、生效的角色；后：切换以后的 |
| `PORTAL_SWITCH_DENIED` | 想切换到自己没有的身份 | `PORTAL_SWITCH`（登录） | 一行失败 1102 | 要切换到的端 | 无 |
| `ACCESS_DENIED` | 已经登录，但不是这一端的人或角色没有权限点（包括业务代码里用 `Permissions.require`、`requireSide` 拒绝的） | `ACCESS_DENIED`（登录） | 一行失败 1102 | 接口：方法加地址模式；依据里是需要的权限点 | 无 |
| `CROSS_SITE_REJECTED` | 改数据的请求来自别的站点 | `CROSS_SITE_REJECTED`（登录） | 一行失败 1301 | 接口 | 无 |
| `ROLE_CONFLICT` | 账号同时带了安全审计员和运营 | `ROLE_CONFLICT`（权限变更） | 一行成功 | 账号 | 前：账号带的角色；后：生效的角色 |

没有新增操作类型〔自行决定〕：审计日志页的原型里“登录失败”本来就归在“登录”类下，被拒绝的几种都照这个归；角色冲突改变的是“哪些角色生效”，归“权限变更”。没有登录就没带凭据的 1101 不留痕（每个没登录的页面请求都是这样，不是安全事件）。

**操作主体和企业怎么填**：

- 已经确定在某一端里的人：主体是这个人——用户标识、**登录账号**（`actor_name`）、所属企业、当时**所在的端**、那一端里**生效的角色**。切换身份记的是切换之前的样子，切换以后的在“后值”里。审计行的企业（`enterprise_id`）和被操作企业都是他自己的企业；平台运营人员没有企业，记 0。
- 不知道是谁的（登录被拒绝、凭据验不过、跨站请求——跨站的请求不解析登录态）：主体是“没有登录”（`ANONYMOUS`），企业记 0。
- 登录凭据有效、但账号在本板块没有任何身份的：主体也记“没有登录”，但带上账号名，并把被操作企业填成他所属的企业，这家企业才查得到。
- “没有登录”的主体不知道在哪一端，按应用所在的一端记〔自行决定〕：上游查询服务记上游，下游业务服务记下游，业务后台记平台运营后台。是哪个应用另有 `app_name` 一列。

**留痕写不进去时**（审计库不可用等，错误码 5401）：

| 事 | 怎么办 |
|---|---|
| 切换身份 | “开始”写不进去：**不切换**，返回 5401（503）。写“现在在哪一端”的表失败：审计里记失败，异常照旧 |
| 登录（替身登录页） | **不发登录凭据**，返回 5401（503） |
| 退出（替身登录页） | 登录凭据照样清掉（不能因为留痕失败不让人退出），返回 503 的页面写明“这次退出没有留痕”，并打错误日志 |
| 被拒绝的五种、角色冲突 | 拒绝照旧（1101、1102、1301 不变），两个互斥的角色照旧不生效；打错误日志。不会因为留痕失败把该拒绝的放行，也不把错误码换成 5401（那等于告诉攻击者审计坏了） |
| 请求结束时补记的“访问被拒绝”（业务代码里拒绝的） | 这时响应（403）已经发出去了，只打错误日志；应用日志里的那一条还在 |

**被拒绝的事件限频**〔开发设计〕。被拒绝的事件谁都能大量制造（不用登录就能发伪造的凭据），不限频的话审计库会被写爆。`AuditingSecurityEventListener` 对五种被拒绝的事件：**同样的拒绝一分钟里只记一行，其余的只计数，下一次记的那一行在操作内容里带上“上一条之后另有 N 次同样的拒绝没有逐条记”**。

- “同样的”怎么算：知道是谁的，按人、所在的端、接口（或要切换到的端）分；不知道是谁的，只按事件的种类分（凭据验不过的再按原因的类别分）。对方能随便改的东西（地址、来源、填的账号）都不参与，换着花样发请求绕不过去。
- 这样，没有登录的人不管发多少请求，每个应用实例每分钟最多写进审计库几行；登录的人每分钟最多“他撞过的接口数”行。记着的“同样的”最多一万种，再多就挤掉最久没出现的（被挤掉的下次出现时重新记一行：只会多记，不会少记）。
- 审计库写不进去的那一次不算记过，次数留着；同样的拒绝一分钟里只去写一次，不会在审计库出问题的时候每个请求都去撞。
- 登录成功、退出、切换身份成功**不限频**，每次都记。角色冲突沿用原来的“同一个账号十分钟一次”。
- 计数在应用实例的内存里：几个实例各记各的；重启以后重新计，重启前攒着没带出去的次数就丢了（应用日志里每一次都有）。

**不进审计、也不进日志的东西**：登录凭据（Cookie）、签名密钥本来就不在事件里。审计里只放写死的文字、标识和编码：原因的类别只认大写字母、数字、下划线组成的编码（别的记成 `OTHER`）；接口只记匹配到的地址模式（例如 `/api/biz/t/enterprises/{enterpriseId}/pool`），没有匹配到接口的地址不记；登录被拒绝时对方填的账号不记。

**同一次拒绝只留一条**：想切换到没有的身份，业务代码已经发了 `PORTAL_SWITCH_DENIED`，请求结束时就不再补一条 `ACCESS_DENIED`。

角色的分配和回收发生在货袋子的权限体系里，本板块看不到，所以没有“角色变更”事件；以后如果改成板块内自建角色，要补上。要加一种事件：在 `SecurityEventType` 里加一项，并在 `AuditingSecurityEventListener` 里写明它记成什么（漏了会有测试失败）。

### 本地替身怎么登录

开发和测试环境把身份端口配成本地替身：

```bash
export SDP_PORTS_IDENTITY_PROVIDER=stub
export SDP_PORTS_IDENTITY_STUB_SIGNINGKEY="$(openssl rand -base64 32)"   # 三个应用用同一个值
```

- 浏览器打开 `/stub/identity/login?redirect=/要回到的站内地址`，页面列出种子账号，点一个就以它的身份登录并跳回去。退出是 `POST /stub/identity/logout`。
- 命令行：

  ```bash
  curl -i -X POST -d 'account=dual_admin' http://localhost:8106/stub/identity/login      # 响应头里有 Set-Cookie
  curl -H 'Cookie: SDP_STUB_LOGIN=…' http://localhost:8106/api/biz/session
  curl -H 'Cookie: SDP_STUB_LOGIN=…' http://localhost:8106/stub/identity/whoami          # 服务端看到的是谁
  ```

- **种子账号清单**在 [`deploy/seed-accounts.txt`](../deploy/seed-accounts.txt)：15 个角色各一个账号，一家同时有上游和下游身份的企业，上游企业的各种资格状态，平台运营人员。企业和人都是虚构的。数据写死在 `sdp-ports` 的 `StubSeedAccounts`，有测试保证清单和代码一致。
- 应用级的测试（继承 `sdp-test-support` 基类、或用 `SdpTestEnvInitializer` 的）已经配好替身和一个随机的签名密钥，不用另外配置。
- 替身没有密码，**不能用在生产环境**。`/stub/` 下的地址只在配成替身时才存在，不进契约、不进接口文档。

会话接口里上游的三项（资格状态、有没有钢材大类、价格闸口是否开放）是本板块自己的业务数据，对应的表要到后面才建。现在由 `ProvisionalUpstreamContextProvider` **临时**从替身的种子数据里取（取不到时给最保守的：未申请、没有钢材、闸口关闭）；资格状态和钢材大类由做厂家资格的任务（T-M1-08）换成读真的表，价格闸口由做价格闸口的任务（T-M4-08、T-M4-16）换。换的时候实现 `UpstreamContextProvider`，删掉临时的那个类。这三项只决定页面显示什么，不是权限和披露的依据。

### 配置项和环境变量

| 配置项 | 环境变量 | 默认值 | 说明 |
|---|---|---|---|
| `sdp.ports.identity.provider` | `SDP_PORTS_IDENTITY_PROVIDER` | **无** | `stub` 或 `huodaizi`。三个有页面接口的应用必须给，不给启动失败；`huodaizi` 的实现还没有接入，现在配了也启动失败，不会退回替身 |
| `sdp.ports.identity.stub.signing-key` | `SDP_PORTS_IDENTITY_STUB_SIGNINGKEY` | **无** | 替身登录 Cookie 的签名密钥，Base64，解码后至少 32 字节。配成替身时必须给 |
| `sdp.ports.identity.stub.session-ttl` | `SDP_PORTS_IDENTITY_STUB_SESSIONTTL` | `12h` | 替身登录 Cookie 的有效期 |
| `sdp.ports.identity.stub.cookie-secure` | `SDP_PORTS_IDENTITY_STUB_COOKIESECURE` | `false` | 替身登录 Cookie 要不要带 `Secure`（走 HTTPS 的环境改成 `true`） |
| `sdp.auth.trusted-origins` | `SDP_AUTH_TRUSTEDORIGINS` | 空 | 反向代理改写了 `Host` 时，页面的来源 |

应用的 `application.yml` 里没有这些项的默认值，也不要加“默认用替身”的兜底（守卫测试会拦）。

### 错误码（x3xx 子段）

身份与权限自己的错误码放在 x3xx 子段〔开发设计〕，在 sdp-common 的 `AuthErrorCode` 里。有测试检查编号在 x3xx 子段、不和 x0xx、x1xx、x2xx 已经占用的编号撞车，并且和下面这张表一致。

| 编号 | HTTP | 提示 |
|---|---|---|
| 1301 | 403 | 请求来源不是本站，已拒绝 |

没登录、没有权限沿用公共的 1101、1102。

### 以后接真实的货袋子登录要做什么

1. 在 `sdp-ports` 里写 `IdentityPort` 的货袋子适配实现并登记（步骤见 [`sdp-ports/README.md`](sdp-ports/README.md) 第 8 节），部署配置改成 `SDP_PORTS_IDENTITY_PROVIDER=huodaizi`。**业务代码、权限声明、权限矩阵都不用改。**
2. 登录页、退出换成货袋子的；前端把没登录的人带去货袋子的登录页。
3. 确认货袋子的登录 Cookie 带 `HttpOnly` 和 `SameSite`，页面和三个应用同源；做不到同源时重新评估上面“跨站请求的防护”。
4. 板块角色如果货袋子的角色权限体系承载不了，按 PRD 的兜底在板块内自建角色：角色从本板块的表来，并补上“角色变更”的留痕。
5. 上游身份、下游身份由谁认定，等业务方和货袋子确认；确认以后 `LoginAccount` 里“有哪几种身份”的来源随之调整。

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

集成测试直接连 `deploy/env.sh up` 起好的环境，不用 Testcontainers 再起一套。T-M0-09 评估后决定不用：再起一套要多占 3.5 GB 以上内存；账号、授权、迁移、建表的初始化要再接一遍，两套迟早不一致；StarRocks 没有官方模块。持续集成里也是先起环境再跑测试（OQ-011，待确认）。

- 测试类加 `@SdpIntegrationTest`。环境没起来时测试失败并提示怎么起。
- 连接信息从 `SdpTestEnv` 取：先看环境变量，再看 `deploy/.env`，最后是 `deploy/env.defaults`。`SdpTestEnv.get().dataSourceProperties(SdpApp.PROCESSOR)` 给出某个应用的全套数据源配置。
- 测试自己建的表、导的数据，表名一律以 `it_` 开头，结束时清掉；不动正式的表。应用账号没有建表权限，建临时表用迁移账号（照 `sdp-test-support` 测试代码里的 `ItDb`）。要用正式表的结构时，照着迁移脚本建一张 `it_` 表（`ItDb.createLike`）。
- 测试跑完以后 `deploy/env.sh check` 仍然要全部通过。
- 每个应用有三组公共测试，继承 `sdp-test-support` 里的基类：`XxxSmokeTest`（能启动、健康检查、统一响应）、`XxxDefaultConfigTest`、`XxxBoundaryTest`（配了不该用的库、没给密码、换成迁移账号，启动失败）。

## 审计留痕

登录、权限变更、规则变更、密钥操作、查询、导出、数据池变更、后台参数变更、带动关系的建立与解除、协议户名单的导入与导出这些关键操作都要留痕（SEC-04、US-S13）。留痕由 `sdp-audit` 模块写进审计库，只追加，不能改、不能删。

### 代码在哪

| 位置 | 内容 |
|---|---|
| `sdp-common` 的 `com.sdp.common.audit` | 业务代码用的那一面：`AuditLogger`、`@Audited`、`AuditEvent`、`AuditValues`、操作类型的枚举、`QueryAuditRecorder`。不碰数据库，哪个模块都能引用 |
| `sdp-audit`（包 `com.sdp.audit`，只依赖 `sdp-common`） | 实现：先后和失败处理、摘要链、查询审计的缓冲、注解的拦截器、自动配置。访问审计库的代码在 `com.sdp.audit.persistence.audit` |

能用审计库的五个应用（数据处理、聚合、上游查询、下游、业务后台）引用了 `sdp-audit`，启动后自动有 `AuditLogger` 和 `QueryAuditRecorder` 两个组件，带 `@Audited` 的方法自动留痕。开放接入网关不能用审计库，不引用这个模块。

架构测试多了一条规则：**审计库的访问代码只能在 `sdp-audit` 里**。以后的审计检索、完整性校验（T-M7-02）、明细访问记录的读写也放在这个模块的 `persistence.audit` 包里，别的模块通过它提供的组件用。

### 怎么给一个操作加审计

**写法一：注解。** 适合“一个方法就是一次操作”。

```java
@Audited(action = AuditAction.ROLE_CHANGE, objectType = "ROLE", objectId = "#command.roleId()",
        summary = "修改角色的权限点", reason = "#command.reason()")
@Transactional(transactionManager = SdpDataSources.BIZ_TX)
public void changeRole(ChangeRoleCommand command) {
    Role before = roles.get(command.roleId());
    // ……改数据……
    AuditScope.require()
            .before(AuditValues.builder().putCodes("权限点", before.permissions()).build())
            .after(AuditValues.builder().putCodes("权限点", command.permissions()).build());
}
```

- `objectId`、`targetEnterpriseId`、`reason`、`refNo` 是表达式，用 `#参数名` 取方法的参数；`summary`、`objectType` 是固定的文字。表达式在方法执行前算，算不出来方法不执行。
- 方法做到一半才知道的内容（新生成的标识、前后值）在方法里用 `AuditScope.require()` 补。
- 和 `@Transactional` 一样，只对从外面调进来的公开方法起作用，同一个类里互相调用不经过它。
- 平台人员动某一家企业的数据时，一定要填 `targetEnterpriseId`（被操作的数据属于哪家企业），这家企业以后在“数据使用透明账本”里靠它看到这条记录。

**写法二：编程。** 适合一个方法里有几次操作，或者要自己决定记成功还是失败。

```java
auditLogger.run(AuditEvent.of(AuditAction.KEY_ROTATE).object("API_KEY", keyId).reason(reason).build(),
        operation -> {
            // ……轮换密钥……
            operation.after(AuditValues.builder().keyRef("新密钥", newKeyId).build());
        });
```

**写法三：一次记完。** 登录这类没有“动手之前”的事，结果出来以后记一行：`auditLogger.record(event)` 记成功，`auditLogger.recordFailure(event, 错误码)` 记失败。先记，再把结果告诉对方。

**操作主体是谁。** 默认取 `RequestContext` 里登录的人（用户、所属企业、端、角色）。定时任务、消息消费没有登录的人，要写明是哪个系统任务，否则按“未登录”报错、操作不执行：

```java
AuditActors.runAs(AuditActor.system("pool-refresh-job"), () -> poolService.refresh(poolId));
// 系统任务替某一家企业做事：AuditActor.systemOnBehalfOf(enterpriseId, "任务名")
// 还没有登录的人（登录失败）：AuditActor.anonymous(AuditSide.DOWNSTREAM)
```

取“现在是谁”的代码集中在 `AuditActors` 一处，`CurrentUser` 以后加了字段（账号名等）只改这一处。

**查询审计**（上游每次查询、导出）走另一个组件，记在另一张表里：

```java
queryAuditRecorder.record(QueryAuditEntry.builder(QueryChannel.MULTIDIM_QUERY, conditions)
        .includesPrice(true).buyer(buyerId).memberVersion(memberVersion).paramVersion(paramVersion)
        .cells(hitCells, maskedCells).maskedBreakdown(byReason).build());
```

查询被拒绝也要记（`.rejected(错误码)`）。导出、定时发送用同一个方法，组件会当场写进去而不是攒批。接进聚合引擎是 T-M4-11 的事。

### 操作类型

`AuditCategory` 是操作类型（审计日志页的筛选项），`AuditAction` 是具体动作，每个动作属于一个类型。SEC-04 列的十类一个不少，有测试对着需求文档逐项核对；另外三类（可见范围变更、价格闸口操作、奖励规则变更）来自 US-S13 和审计日志页的原型。

| 操作类型 | 动作 |
|---|---|
| 登录 `LOGIN` | `LOGIN`、`LOGOUT`、`PORTAL_SWITCH`（切换身份）、`CREDENTIAL_REJECTED`、`CROSS_SITE_REJECTED`、`ACCESS_DENIED`（后面四个由登录和权限检查自动记，见“身份、角色与数据范围”的“需要留痕的事”） |
| 权限变更 `PERMISSION_CHANGE` | `ACCOUNT_CHANGE`、`ROLE_CHANGE`、`DETAIL_ACCESS_AUTHORIZATION`、`ROLE_CONFLICT`（互斥的角色同时出现，自动记）、`ENTERPRISE_PROFILE_CHANGE`（企业板块档案的建立，身份类型、企业类型的变更）、`ENTERPRISE_STATUS_CHANGE`（下游企业板块状态变更） |
| 规则变更 `RULE_CHANGE` | `UPLOAD_RULE_CHANGE`、`UPLOAD_SETTING_CHANGE` |
| 密钥操作 `KEY_OPERATION` | `KEY_CREATE`、`KEY_ROTATE`、`KEY_DISABLE` |
| 查询 `QUERY` | `DATA_QUERY`、`PRICE_QUERY`（上游的查询记在查询审计表，这两个动作留给不走查询审计的场合） |
| 导出 `EXPORT` | `DATA_EXPORT`、`PRICE_EXPORT`、`AUDIT_EXPORT` |
| 数据池变更 `POOL_CHANGE` | `POOL_CHANGE` |
| 后台参数变更 `PARAM_CHANGE` | `PARAM_CHANGE`、`MASTER_DATA_CHANGE`（主数据变更）、`NOTIFY_TEMPLATE_CHANGE`（通知模板和通知通道的变更）、`INGEST_QUOTA_CHANGE`（下游企业限流配额的调整） |
| 带动关系的建立与解除 `REFERRAL_RELATION` | `REFERRAL_ESTABLISH`、`REFERRAL_TERMINATE` |
| 协议户名单的导入与导出 `ROSTER_TRANSFER` | `ROSTER_IMPORT`、`ROSTER_EXPORT` |
| 可见范围变更 `VISIBLE_SCOPE_CHANGE` | `VISIBLE_SCOPE_CHANGE`、`BUYER_GROUPING_CHANGE`（集团归并关系的登记、复核、解除） |
| 价格闸口操作 `PRICE_GATE` | `PRICE_GATE_OPERATION` |
| 奖励规则变更 `REWARD_RULE_CHANGE` | `REWARD_RULE_CHANGE` |

要加动作就在 `AuditAction` 里加一项并归到一个类型下；加类型要先有需求依据。企业档案、板块状态、主数据、通知模板、集团归并这五个动作在 SEC-04 的十类里没有专门的类型，归到了最接近的一类〔自行决定〕，要不要单列类型见 open-questions.md。

### 哪些内容不许记

审计库不是放业务数据的地方。下面这些由组件挡住，挡不住的靠写代码的人守规矩：

- **查询结果不记。** 查询审计只有查询条件、范围、命中多少格、屏蔽多少格、导出多少行。`QueryAuditEntry`、`QueryConditions` 上没有任何能放“结果数值”的方法，有测试守着这两个类的形状；表里也没有放结果的列。
- **密钥、口令、令牌不记。** 密钥操作只记密钥的编号：对象标识填编号，前后值里用 `keyRef(名字, 编号)`。名字像密钥（含 secret、password、token、密钥、口令等）的项，值一律换成“[已屏蔽]”。
- **价格、金额、单家企业的数量、客户名称不记。** 前后值只能用 `AuditValues` 装。名字像这几类（含 price、amount、qty、customer、价、金额、数量、吨、客户等）的项，或者值是带小数的数字的项，一律换成“[已屏蔽]”：只留下“改过”，不留下“改成了多少”。平台自己的参数（比如披露门槛）不是企业的数据，要原样记下来的用 `platformParam(名字, 值)`，它只屏蔽密钥类的名字。
- **`summary`、`reason` 是自由文字，组件不检查。** 不要往里拼价格、数量、客户名称、密钥。`@Audited` 的 `summary` 只能写固定的文字，就是为了不让参数的值混进去。
- **应用日志里也不打。** 审计组件自己的日志只有动作、操作标识、结果和失败的类别（异常类名、数据库错误号），不打操作内容、事由、前后值、查询条件。`AuditEvent`、`AuditValues`、`QueryAuditEntry` 的 `toString()` 不带内容，误打进日志也看不到。

每项最长 200 字，前后值最多 40 项，超出的截断并注明。

### 先后和失败时的行为

审计库和业务库是两个库、两条连接，不在一个事务里。所以先后是定死的：**先留痕，再动手**。

| 情况 | 结果 |
|---|---|
| 动手之前的“开始”行写不进去 | 抛 5401，业务操作不执行。不会有“做了却没有留痕” |
| 业务操作抛异常 | 写“失败”行，带错误码；异常原样抛出 |
| 业务操作做完，事务提交了 | 写“成功”行 |
| 方法正常返回，但事务回滚了（代码把事务标成了只能回滚） | 写“失败”行，原因是“所在的事务已回滚”。成功是按事务的真实结果记的，不是按方法有没有抛异常 |
| 事务提交时出错，不知道提交了没有 | 写“结果不确定”行 |
| “结果”行写不进去 | 重试两次（隔 50 毫秒、200 毫秒），还不行只打错误日志，不改变业务结果。审计里这次操作只有“开始” |
| 进程在“开始”和“结果”之间被杀掉 | 审计里这次操作只有“开始” |
| 没有登录、也没有指定系统任务 | 抛 1101，业务操作不执行，不留痕 |

所以会有“留了痕却没有做成”，但看得出来：同一个 `op_id` 的“开始”行后面跟着“失败”，或者后面什么都没有。**只有“开始”、没有结果的操作，意思是“结果没有记下来”，要当作可能做了去核实**。

查询审计：

| 情况 | 结果 |
|---|---|
| 页面上的查询 | 先放进内存里的缓冲，攒够 500 条或者过 1 秒写一批 |
| 导出、定时发送（数据离开平台） | 当场写进去；写不进去抛 5402，不给数据 |
| 缓冲满了（审计库长时间写不进去，默认 1 万条） | 抛 5402，查询不放行。宁可不让查，也不让没有留痕的查询继续 |
| 应用正常关闭 | 先把缓冲写完再停（排在 Web 服务器停止接收请求之后） |
| 进程被强行杀掉 | 丢掉缓冲里还没写的：最多是最近一个写入间隔（默认 1 秒）加上当时的积压 |

### 表在哪，保留多久

审计库 `sdp_audit` 里两张表，迁移脚本在 `deploy/migration/tidb/audit/`，每一列的含义写在脚本的列注释里：

| 表 | 内容 |
|---|---|
| `audit_log` | 操作审计。一次有副作用的操作两行（开始、结果），`op_id` 相同；一次记完的一行 |
| `query_audit` | 查询审计。一次查询或导出一行。含价格的用 `includes_price = 1` 单独筛出来（SEC-11） |

- 都按月分区（分区列 `audit_date`），主键是 `(enterprise_id, audit_date, audit_id)`。
- `enterprise_id` 是**操作主体所属的企业**。平台人员、平台级的系统任务、没有登录的人没有所属企业，记 0。被操作的数据属于谁看 `target_enterprise_id`。
- 保留 36 个月（3 年），过期的月分区先归档再删除，由 `deploy/migrate.sh partitions` 按 `deploy/migration/tidb/partitions.conf` 里的登记维护；下个月起的分区提前 3 个月建好。
- 明细访问记录（工单的每次查看）不在这里，由后面工单的任务建表。

查这两张表时（审计检索接口 T-M7-02 要做的）：

- 一定带 `enterprise_id = ?` 和 `audit_date` 的范围，守卫测试会检查。看平台人员和系统任务的操作用 `enterprise_id = 0`。
- 按操作人、操作类型、被操作企业筛选，对应三个索引 `idx_actor`、`idx_category`、`idx_target`，都以 `(audit_date, audit_id)` 结尾。排序写 `ORDER BY audit_date DESC, audit_id DESC`，翻页用上一页最后一行的 `(audit_date, audit_id)` 接着取。
- 一家企业的“数据使用透明账本”要查两处：自己人的操作（`enterprise_id = 这家企业`），和平台动过它数据的操作（`enterprise_id = 0 AND target_enterprise_id = 这家企业`）。
- 取一次操作的各行：`op_id = ?`，日期范围取“开始那天和后一天”（结果行可能跨了零点）。
- 按操作类型筛选时，优化器有时不选 `idx_category`（它按全表估这个类型有多常见），这时扫的是“这家企业这段时间”的全部行。行数多的时候用 `/*+ USE_INDEX(audit_log, idx_category) */` 指定。
- “不选企业，看全平台最近的操作”一条 SQL 做不到（主键以企业开头），怎么做留给 T-M7-02 定。

### 只追加，做到了哪一步

三道闸：

1. **数据库账号。** 五个应用的账号对审计库只有 INSERT（业务后台服务的账号另有 SELECT），没有 UPDATE、DELETE，也不能清空、改表、删分区。有集成测试用每个应用的真实账号逐项去试。
2. **代码。** 守卫测试不许代码里出现对审计库的 UPDATE、DELETE、REPLACE、TRUNCATE；审计表的写入只有 `BatchWriter` 拼出来的 INSERT 一种。
3. **每行带摘要，连成链。** 每行的 `row_digest` 是“本行全部内容 + 同一条链上一行的摘要”的 SHA-256，`chain_seq` 在链里连续。一个应用实例对一张表是一条链，写失败以后另起一条。有人绕过应用直接改了一行，这一行的摘要对不上；删了链中间的一行，序号断开、下一行的 `prev_digest` 对不上。校验的方法在 `AuditDigest`（`matchesLog`、`matchesQuery`、`firstBreak`）。

没有做到的：

- 摘要不带密钥。能直接写库、又知道算法的人可以改完把后面的摘要全部重算；删掉一条链的末尾几行或者整条链也发现不了。要防这个，需要带密钥的校验值或者把每天的链尾摘要存到库外面，现在没有做。
- 定期跑完整性校验的任务没有做，归 T-M7-02。
- 审计日志页原型里的“全局序号”，现在对应的是 `chain_id` 加 `chain_seq`（每条链自己的序号），不是全库一个序号。

### 配置项

都有默认值，一般不用配。

| 配置项 | 默认 | 含义 |
|---|---|---|
| `sdp.audit.lock-wait` | 3s | 同一个实例对同一张审计表的写入是一行接一行的。等前一行等得比这久，按写入失败处理 |
| `sdp.audit.query.buffer-capacity` | 10000 | 查询审计的缓冲最多放多少条，满了查询不放行 |
| `sdp.audit.query.batch-size` | 500 | 攒够多少条写一批，最多 1000 |
| `sdp.audit.query.flush-interval` | 1s | 没攒够一批时隔多久也写一次 |

没有新的环境变量和端口。审计行的标识用雪花标识，所以审计写入要求业务库可用（机器号在业务库里领）。

### 错误码

审计组件的错误码占 **x4xx** 子段，在 `AuditErrorCode` 里，有测试检查不和别的子段撞号：

| 编号 | HTTP 状态 | 含义 |
|---|---|---|
| 5401 | 503 | 操作留痕暂时不可用，操作没有执行，请稍后再试 |
| 5402 | 503 | 查询留痕暂时不可用，请稍后再试 |

### 测试

- 单元测试在 `sdp-common`（`com.sdp.common.audit`）和 `sdp-audit` 里，审计表用内存里的替身。
- 集成测试（`sdp-audit` 里类名以 `IT` 结尾的）连真的 TiDB，用和正式表结构相同的临时表（`it_audit_` 开头，跑完删掉）：真实账号的授权、写进去读回来、动手脚能发现、执行计划和耗时（结果写到 `sdp-audit/target/audit-perf-report.txt`）。
- `sdp-biz-api` 的 `BizApiAuditEndToEndIT` 把应用真的起起来，调用带 `@Audited` 的方法，到正式表里看。每跑一次留下 6 行操作审计、1 行查询审计，`enterprise_id` 是 9400900，对象类型或视图编码是 `IT_AUDIT_E2E`。审计表只能追加，这些行不删。
- 登录和权限检查的留痕另有三个往正式表里写的测试：`sdp-biz-api` 的 `SessionAuditEndToEndIT`（每跑一次 5 行：登录、切换身份的开始和成功、访问被拒绝、凭据验证不通过）、`sdp-upstream-api` 的 `UpstreamApiLoginAuditIT`、`sdp-downstream-api` 的 `DownstreamApiLoginAuditIT`（各 2 行）。这些行的 `request_id` 都以 `req-a05e2e` 开头，企业和账号是替身的种子数据（企业标识 92000xx，虚构的；主体是“没有登录”的那一行企业是 0）。往正式表里写的测试只有这四个。
- 别的要登录的测试（各应用的 `XxxApiAccessTest`、`SessionApiTest` 等）在测试类上写 `@Import(InMemoryAuditConfig.class)`，把审计换成放在内存里的，不往正式表里写。新写要登录的测试也这样做。

## 地区与标准仓库

省、市、区县的行政区划字典，平台级的标准仓库和别名（T-M1-04）。代码在 `sdp-masterdata` 的 `com.sdp.masterdata.region`，访问数据库的在它下面的 `persistence.biz`；运营后台的页面接口在 `sdp-biz-api` 的 `com.sdp.app.biz.region`（契约 `contracts/openapi/sdp-biz-api.yaml` 里 `Region`、`Warehouse` 开头的结构，15 个操作）。

### 表

都在业务库 `sdp_biz`，迁移脚本 `deploy/migration/tidb/biz/V40` 至 `V46`，每一列的含义写在脚本的列注释里。都不是大表，不分区。

| 表 | 内容 | 主键 |
|---|---|---|
| `md_region` | 行政区划字典：代码、名称、层级（1 省级、2 地级、3 县级）、上级、状态、撤并后并入的代码 | 六位行政区划代码 |
| `md_region_sync` | 字典每同步一批记一行：版本标签、来源说明、各类变化的条数、谁在什么时候生效的 | 雪花标识；`sync_seq` 连续递增、唯一 |
| `md_region_sync_item` | 一批同步里逐条的变化（新增、更名、调整上级、停用、重新启用） | `(sync_id, region_code, change_type)` |
| `md_warehouse` | 标准仓库：编码、名称、地址、所在的省级、地级、县级、状态、合并到哪个仓库、疑似和哪个仓库重复 | 雪花标识 |
| `md_warehouse_alias` | 标准仓库的词表：标准名称和别名各一行，带归一以后的写法 | 雪花标识；`(city_code, alias_norm)` 唯一 |
| `md_region_change_log` | 地区和仓库的变更日志（页面上“变更日志”那张表）：谁、什么时候、对哪个对象、做了什么、影响 | 雪花标识 |

### 行政区划的初始数据：没有对照官方文件核对过

`V46` 写进去 376 行：34 个省级、342 个地级一层的节点（293 个地级市、7 个地区、30 个自治州、3 个盟，加上 9 个国家标准里“市辖区”“县”“省直辖县级行政区划”“自治区直辖县级行政区划”这样的虚拟节点）。**这份清单是开发时凭记忆写的，开发的机器连不了外网，没有对照民政部或国家统计局公布的文件逐条核对过。** 批次记录（`md_region_sync` 的第一行）的来源说明里也写着这句话，页面上的 `verified` 是 `false`。

- 县级一个都没有放：三千个左右的县级代码凭记忆写不准。新增仓库时区县可以不选。
- 香港、澳门、台湾只有省级，没有地级，所以现在不能在这三个地方建标准仓库。
- 直辖市照“省级加市辖区”处理（原型 PG-O08 的地区口径说明）：北京是 `110000`，下面的地级节点是 `110100` 市辖区；重庆另有 `500200` 县。显示所在市时用直辖市自己的名称（`RegionNames`）。

拿到官方文件以后的校正办法：把文件整理成清单（代码、名称、层级、上级），用运营后台的“同步行政区划”（`previewRegionSync` 比对、`applyRegionSync` 生效）导入。规则在 `RegionSyncPlanner`：

- 代码是稳定的，不改、不删。字典里没有的代码是新增；有的，名称和上级以清单为准；一个代码的层级不许变。
- 撤并只停用，不删除：在 `retired` 里列出，可以写明并入了哪个代码（`successor_code`）。清单声明是完整的（`full`）时，清单里出现了的上级下面、字典里启用而清单里没有的下级也停用；省级只能在 `retired` 里明确停用。
- 停用一个代码时，它下面启用的下级要在同一份清单里一并停用或者改到别的上级；停用不会自动带上下级。停用的地区里还有标准仓库时照样能停用，比对结果里给出仓库数，仓库不动。
- 生效是一个事务。比对时拿到的 `baseSyncId` 生效时要带上，字典在这中间被别人同步过就报 3609。
- 一份清单最多 6000 个代码、1000 个停用项。一次导入不完整（比如只导了一个省）也会让 `verified` 变成 `true`：它只表示“最新的一批是导入的”，不表示全国都核对过。

行政区划没有单条新增、修改、停用的接口，只能整批同步〔自行决定〕。

### 标准仓库的规则

依据 PRD 05 第 3 节、US-O12、原型 PG-O08；业务方没有说的地方标了〔自行决定〕，在类注释里也有。

- **所在地区**：新增时要选到启用的地级，区县可选、要是所选地级的下级；建好以后不能改（改了会改变历史数据的地区归属），要调整走合并或者新建。
- **编码**：`WH-<地级代码>-<三位序号>`，序号在一个地级市里递增，不回收。并发新增撞了唯一键自动重试，最多 5 次〔自行决定〕。
- **名称和别名**：归一以后比较（`WarehouseNames.normalize`：全角转半角、去掉空白、字母转小写）。同一个地级市里，标准名称和别名归一以后都不能重复；不同的市可以有同名的仓库〔自行决定〕。由 `md_warehouse_alias` 的唯一键保证，并发时也挡得住。一个仓库最多 50 个别名，名称最长 64 个字，地址最长 200 个字。
- **改名**：旧名称自动留作别名，企业以前按旧名称报上来的还对得上〔自行决定〕。
- **停用**：不再作为自动匹配的候选，不能作为合并的目标；名称和别名仍然占着（别的仓库不能用）；可以重新启用；历史数据的地区归属不变。
- **合并**：只许同一个地级市里的两个仓库；目标要是启用的；被合并的仓库变成“已合并”，是终态，不可撤销；它的名称和别名全部迁到目标仓库；以前合并到它的仓库改指到新的目标（合并关系始终只有一层）。
- **疑似重复**（`WarehouseDuplicates`）：同一个地级市里两个启用的仓库，归一以后的地址一个是另一个的开头，而且较短的至少 8 个字符〔自行决定〕。只是提示，不拦新增；真的重复就合并。
- **状态变更**用带条件的更新（`WHERE status = 原状态`）：读出来以后被别人改了，报 3608；不允许的转换各有错误码。

这一批没有做、接口里一律给 `null`（不给 0）的：使用企业数、仓库映射率、待确认的映射数、合并影响评估里的企业侧映射条数和历史数据量。它们要等企业的仓库映射（T-M2-09）。仓库映射待确认队列、上游自定义销售大区也不在这里。

### 谁能改，要不要复核

权限点是矩阵里“平台运营后台 · 主数据”那一行（`Feature.OP_MASTER_DATA`），没有加新的：运营专员只读；主数据管理员、超级管理员可操作；其余角色和别的端的人没有权限。行政区划的比对也算操作（只给可操作的角色）。

这一批是**有权限的人直接改，直接生效，留痕**；没有做复核。主数据的“提交、复核、发布”是 T-M1-05 的事，到时候要不要把仓库的新增、合并和行政区划的同步纳进去由那个任务定，入口是 `WarehouseAdminService`、`RegionSyncService` 的几个方法。

### 留痕和事件

- **审计**：每次变更一条操作审计，操作类型是 `MASTER_DATA_CHANGE`（主数据变更，归在“后台参数变更”一类：现有的类别里没有专门的主数据类）。对象类型是 `WAREHOUSE`（对象标识是仓库标识）或 `REGION_SYNC`（批次标识），变更前后的值里是名称、地址、别名、状态。在动手之前就被拒绝的（重名、已合并、参数不对等）不留痕。
- **变更日志**：同一个事务里往 `md_region_change_log` 写一行，是给页面看的；审计库是给审计员看的，两处都有。
- **领域事件**（`RegionWarehouseEvent`）：`WarehouseChanged`、`WarehouseMerged`、`RegionSynced`，在事务提交以后经 `ApplicationEventPublisher` 发出。PRD 08 第 8 节的通知事件清单里没有针对地区或标准仓库的事件，所以现在只有 `RegionWarehouseEventLogger` 在听，只写日志。以后字典下发（T-M1-06）、合并后通知企业、企业侧映射改指（T-M2-09）听这些事件。

### 给后面的任务用的查询入口

配置了业务库的应用里自动有这两个组件（`SdpRegionAutoConfiguration`），直接注入：

| 要做的事 | 方法 |
|---|---|
| **销量、库存按哪个地区统计（已确认 D-20：按仓库所在地）** | `WarehouseDirectory.statRegionOf(long warehouseId)`，返回 `StatRegion(provinceCode, cityCode)`。全系统的“仓库所在地”口径只有这一处。仓库已经合并的，沿着合并关系给出现在那个仓库的所在地（只许同市合并，所以不变）；停用的照样给 |
| 仓库所在的省、市、区县 | `WarehouseDirectory.locate(long)`，返回 `WarehouseLocation` |
| 按企业上传的仓库名找标准仓库 | `WarehouseDirectory.matchByName(String rawName, String cityCode)`：归一以后和标准名称、别名精确比对，只返回启用的。不给地级代码时不同的市可能各有一个，返回几个就不能当成确定的匹配。要把停用的也算进来用三个参数的那个 |
| 上报的数据自带行政区划代码时归到省、地级 | `RegionDirectory.statRegionOf(String regionCode)`：县级归到上级地级 |
| 查行政区划 | `RegionDirectory.find`、`findAll`、`children`、`upTo`、`search` |

企业自己的映射、待映射队列、模糊匹配和推荐不在这里，是 T-M2-09 的事。

管理用的组件（`RegionAdminService`、`RegionSyncService`、`WarehouseAdminService`）不自动装配，哪个应用要用就 `@Import(RegionWarehouseAdminConfiguration.class)`，现在只有 `sdp-biz-api` 引入。

**表级授权。** 这一批没有加：现在真的读这几张表的只有 `sdp-biz-api`（账号 `sdp_biz`，对业务库整库可读写）和将来的 `sdp-aggregator`（整库只读）。别的应用要用上面的查询入口时，要在 `deploy/init/tidb/90-table-grants.sql` 里给它的账号加只读授权，建议是：`sdp_processor`、`sdp_gateway`、`sdp_upstream`、`sdp_downstream` 对 `md_region`、`md_warehouse`、`md_warehouse_alias` 三张表 `SELECT`（T-M1-06 字典下发、T-M2 数据接收和映射开始用的时候再加）。没有授权时这两个组件在那些应用里照样会装配出来，调用时报数据库没有权限。

### 错误码（x6xx 子段）

在 `RegionErrorCode` 里，用了 x6xx 子段后两位的 01 至 19 这一段，有测试检查不和别的子段撞号、每个编号都登记在这里：

| 编号 | HTTP 状态 | 含义 |
|---|---|---|
| 2601 | 400 | 行政区划清单不合法（提示里说明是哪个代码、哪里不对） |
| 3601 | 404 | 行政区划代码不存在 |
| 3602 | 409 | 所在地区不能用：要选到启用的地级，区县要是所选地级的下级 |
| 3603 | 409 | 同一个地级市里已经有同名的标准仓库或别名（提示里说明是哪个仓库） |
| 3604 | 404 | 标准仓库不存在 |
| 3605 | 409 | 仓库已经合并到别的仓库，不能再操作 |
| 3606 | 409 | 只能合并同一个地级市里的仓库 |
| 3607 | 409 | 合并的目标要是另一个启用的仓库 |
| 3608 | 409 | 仓库的状态已经被别人改了，请刷新后再试 |
| 3609 | 409 | 行政区划已经被更新过，请重新比对 |
| 3610 | 409 | 清单和字典一致，没有需要生效的变化 |

没有新的配置项、环境变量、端口、第三方库。

### 查询走不走索引

`RegionWarehousePlanIT` 在和正式表结构相同的临时表上（行政区划 3454 行、仓库 3900 行其中一个市 400 个、词表 15600 行）逐条看执行计划、量耗时，结果打印在测试输出里。下面的行数是执行计划实际扫描的行数，走二级索引再回表的两边都算。

走索引的：

| 查询 | 怎么走 | 扫描行数 |
|---|---|---|
| 按代码取一个地区、取一批（20 个） | 主键点查 | 1、20 |
| 一个上级的下级 | `idx_md_region_parent` | 26（13 个下级，回表） |
| 省级和地级的全部 | `idx_md_region_level` | 752 |
| 按标识取一个仓库、取一批（50 个） | 主键点查 | 1、50 |
| 仓库列表一页（不限地区、按省、按市、按区县） | `idx_md_warehouse_list`、`_province`、`_city`、`_district` | 53 |
| 一个市里只看停用的、只看疑似重复的 | `idx_md_warehouse_city` | 245、422（400 个仓库的市） |
| 一个市里启用仓库的地址（判断疑似重复用） | `idx_md_warehouse_city` | 779 |
| 按上传的仓库名找（给市、不给市） | `uk_md_warehouse_alias_city_norm` 点查、`idx_md_warehouse_alias_norm` | 2 |
| 一页仓库的全部词 | `idx_md_warehouse_alias_wh` | 160 |
| 同步的最新一批、批次列表、逐条记录 | `uk_md_region_sync_seq`、主键范围 | 2、2、51 |
| 变更日志一页 | 主键范围 | 51 |

**读整张表或者整个索引的（和“查询走索引”有出入，如实列出）：**

| 查询 | 怎么走 | 扫描行数 | 为什么这样 |
|---|---|---|---|
| 地区按名称里包含的字找 | 全表 | 3454 | 包含匹配（`LIKE '%字%'`）用不上索引。全国到县级也就三千多行 |
| 地区各级各有多少个 | `idx_md_region_level` 整个读完 | 3454 | 数的就是全部 |
| 同步时读出全部代码来比对 | 全表 | 3454 | 比对的就是全部 |
| 仓库按名称、编码、别名里包含的字找 | 词表的 `idx_md_warehouse_alias_norm` 整个读完 | 15600 | 包含匹配。只读索引不回表；命中的仓库最多取 500 个，超过时接口返回 `keywordTruncated = true` |
| 仓库各状态各有多少个 | `idx_md_warehouse_list` 整个读完 | 3900 | 数的就是全部 |
| 别名一共多少个 | `idx_md_warehouse_alias_wh` 整个读完 | 15600 | 数的就是全部 |

不分地区、只按“已合并”或“疑似重复”筛选仓库列表时，最坏会把 `idx_md_warehouse_list` 读完（没有单独量）。仓库到了几十万个、或者关键字查找成了常用的操作，这几条要换做法（比如单独的搜索表），到时候再定。

两点要知道的：

- 这几张表只有几千行，TiDB 的优化器经常觉得全表扫描更省。几条语句用 `/*+ USE_INDEX(表, 索引) */` 把计划固定下来（`JdbcRegionStore`、`JdbcRegionSyncStore`、`JdbcWarehouseStore`）。其中“省级和地级的全部”固定走索引以后比全表扫描慢一点（一次量到的是 7 毫秒对 4 毫秒），为的是不出现全表扫描。
- 变更日志第一页的条件里加了 `log_id > 0`，只是让执行计划成为主键范围扫描而不是被标成全表扫描，实际扫描的行数没有变（都是一页 51 行）。

一次量到的耗时（p50 / p95，毫秒；共用的开发机器，只能当量级看）：`statRegionOf` 0.9 / 1.4；按上传名找仓库 2.1 / 2.8；省级和地级的全部 7.2 / 8.9；仓库列表一页 6.0 / 7.2；按关键字找仓库 13.8 / 20.9；新增仓库 14.8 / 16.2；修改 17.5 / 20.0；合并 20.1 / 20.5；同步比对一份 3454 行的清单 24.3 / 37.2；同步生效 3078 条更名约 3.4 秒（一个事务，逐行更新）。

### 测试

- 单元测试在 `sdp-masterdata`（`com.sdp.masterdata.region`）：名称归一、疑似重复、同步的比对规则、错误码。
- 集成测试在 `sdp-masterdata` 的 `com.sdp.masterdata.region.persistence.biz`，连真的 TiDB，用和正式表结构相同的临时表（`it_region_` 开头，跑完删掉）：`RegionDictionaryIT`（初始数据自检、字典查询）、`RegionSyncServiceIT`、`WarehouseAdminServiceIT`（含并发新增、并发合并、D-20 的口径）、`RegionWarehousePlanIT`（执行计划和耗时）。
- `sdp-biz-api` 的 `RegionWarehouseApiTest` 把应用真的起起来走 HTTP：没有登录、没有权限、只读角色、可操作角色，参数校验，仓库的新增到合并。它往正式的 `md_warehouse` 等表里写的仓库都建在阿拉善盟、名称以 `IT-T-M1-04` 开头，每个用例前后清掉；行政区划的同步只走到比对，不在正式表上生效。

## 通知组件

审核结果、到期提醒、待办提醒这些通知（PRD 08 第 8 节）由通知组件统一发：业务代码只说“发生了哪件事、发给哪家企业、变量是什么”，接收人是谁、用哪个模板、走哪些通道、失败了怎么重试都在组件里。

### 代码在哪

| 位置 | 内容 |
|---|---|
| `sdp-common` 的 `com.sdp.common.notify` | 业务代码用的那一面：`NotificationPublisher`、`NotificationRequest`、通知事件的清单 `NotifyEvent`、内容规则 `NotifyContentRules`、错误码。不碰数据库，哪个模块都能引用 |
| `sdp-ports` 的 `com.sdp.ports.identity.IdentityDirectoryPort` | 找接收人用：一家企业有哪些账号、平台有哪些账号，各带什么角色。本地替身已经实现 |
| `sdp-notify`（包 `com.sdp.notify`，只依赖 `sdp-common`、`sdp-ports`） | 实现：发件箱、投递、站内信、外部通道的发送和重试、模板配置、自动配置。访问业务库的代码在 `com.sdp.notify.persistence.biz` |
| `sdp-biz-api` 的 `com.sdp.app.biz.notify` | 页面接口：平台运营后台配置模板和通道；三个端的人看自己的站内信 |
| `sdp-test-support` 的 `com.sdp.testsupport.notify` | 测试用的放在内存里的发布器 |

架构测试多了两条规则：**`sdp-notify` 只能依赖 `sdp-common`、`sdp-ports`**；**通知组件的实现只能由应用引用**，别的库模块要发通知只认 `com.sdp.common.notify` 里的接口。

### 通知事件

`NotifyEvent` 里一项对应 PRD 08 第 8 节三张表里的一行（给上游厂家 17 项、给下游企业 26 项、给平台人员 12 项），每一项登记了：事件编码（就是枚举名，`UP_`、`DN_`、`OP_` 开头）、接收对象、级别、接收人点开以后去的页面、变量、默认的站内信标题和正文。事件有哪些、发给哪些角色、有哪些变量以代码为准，后台改不了；后台能改的只有模板和通道开关。

`NotifyEventPrdTest` 把代码和 PRD 逐行对照（事件名、触发、接收角色、需求编号一字不差，接收角色按角色名推出来的要和登记的一致）。PRD 的表增了行、删了行、改了字，这个测试失败：回来对着 PRD 改 `NotifyEvent`，不是改测试。

接收对象有三种：

| 种类 | 怎么找接收人 |
|---|---|
| 按角色（绝大多数） | 给企业的：这家企业里在事件那一端有任一接收角色的账号。给平台人员的：有任一接收角色的平台账号 |
| 发布方指定用户（导出文件已生成的“提交人”、预警的“订阅人”、每日汇总的“按推送设置”） | 发布时列出用户标识；只留下确实属于这家企业、在事件那一端有生效角色的 |
| 联系人（邀请短信、受理范围扩大的通知） | 发布时给手机号（未注册的人），或者指定已注册的用户 |

“哪些角色生效”和登录时是同一套规则：角色编码不认识的、不属于那一端的不算；运营和安全审计员同时带着的两个都不算。

### 怎么发布一个通知

注入 `NotificationPublisher`，在**业务事务里**调用：

```java
publisher.publish(NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT)
        .enterprise(enterpriseId)                 // 发给哪家企业；给平台人员的事件不写
        .dedupKey("qual-review-" + reviewId)      // 同一件事的幂等键
        .variable("result", "通过")
        .build());
```

- **跟着业务事务走**：发布只是往业务库的发件箱表里插一行，和业务数据在同一个事务里。事务提交了，通知一定会投递；事务回滚了，通知也没有了。不要在事务外面、事务提交以后再发布。
- **幂等键**：同一家企业、同一个事件、同一天（`occurredOn`，不写就是发布那天）、同一个幂等键只投递一次。用业务单据的标识拼，不要用随机数。同一件事可能隔天重试的，把 `occurredOn` 写成事情发生的那天（只收最近 31 天到明天）。
- **变量**要和事件登记的一个不多、一个不少，取值按类型检查（见下面“内容规则”）。不合规时 `build()` 抛 5501，业务事务应当回滚：这是代码的问题，不是用户的问题。
- 一次发很多家企业（公告类）用 `publishAll`，一批最多 500 个，每家企业一个请求。
- 发布不查接收人、不调外部服务，只有一次插入。

### 把一个领域事件接到通知组件上

各模块把“要通知”的地方做成自己的 Spring 领域事件，再在应用里（或者模块自己的配置里）写一个监听者把它翻译成通知。监听者和发布领域事件的代码在同一个事务里执行：

```java
@Component
class QualificationNotifications {

    private final NotificationPublisher publisher;

    QualificationNotifications(NotificationPublisher publisher) {
        this.publisher = publisher;
    }

    // 默认就在发布领域事件的那个线程、那个事务里执行；不要写成 AFTER_COMMIT，那样业务提交了通知却可能丢
    @EventListener
    void on(QualificationReviewed event) {
        publisher.publish(NotificationRequest.of(NotifyEvent.UP_QUALIFICATION_REVIEW_RESULT)
                .enterprise(event.enterpriseId())
                .dedupKey("qual-review-" + event.reviewId())
                .variable("result", event.approved() ? "通过" : "驳回")
                .build());
    }
}
```

要点：领域事件要在业务事务里发布（`ApplicationEventPublisher.publishEvent` 写在带事务的方法里）；监听者只依赖 `com.sdp.common.notify`，放在库模块里也不违反架构规则；用 `@TransactionalEventListener` 的话阶段写 `BEFORE_COMMIT`。

业务不是在一个事务里完成的、或者一件事要通知很多家企业时，不要硬塞进一个事务：照参数中心的做法，把“还有通知没发”记在业务行上（和状态同一条语句），由定时任务按标记发、发完清标记，靠固定的幂等键和发生日期去重。见下面“参数中心与双人复核”的“通知事件”。

测试里要看“这一步发布了哪个通知”，在测试类上写 `@Import(InMemoryNotifyConfig.class)`，然后注入 `InMemoryNotificationPublisher` 看 `published()`；它同样是事务提交了才算发布。

### 哪些应用能发布

发布要往业务库的 `notify_outbox` 插入，按数据库账号的边界：

| 应用 | 能不能发布 | 依据 |
|---|---|---|
| 业务后台 `sdp-biz-api` | 能；投递、发送、站内信、模板配置也都在这里 | 账号 `sdp_biz` 对业务库整库可读写 |
| 上游查询 `sdp-upstream-api`、下游 `sdp-downstream-api`、数据处理 `sdp-processor` | 能发布，别的都不能 | `deploy/init/tidb/90-table-grants.sql` 里各一条：对 `sdp_biz.notify_outbox` 只有 `INSERT`。读不了、改不了、删不了发件箱，别的通知表碰不了 |
| 聚合 `sdp-aggregator` | 现在不能 | 账号对业务库只读（architecture.md 第 3.2 节）。没有带 `sdp-notify`，注入 `NotificationPublisher` 应用起不来 |
| 开放接入网关 `sdp-open-gateway` | 现在不能 | 账号对业务库只有个别表的授权；现在也没有要它发的通知 |

三个只能发布的应用里，发布接口和业务后台一模一样；它们不投递（`sdp.notify.dispatcher.enabled` 默认是 false）。

聚合服务以后要发通知（“每日聚合后”的数据池低于最小规模、每日发布任务未按时完成等）有两个接法，定了以后再做：

1. 给它也加一条 `GRANT INSERT ON sdp_biz.notify_outbox`，应用加上 `sdp-notify` 的依赖。发布接口不变。先例是 `sys_worker_lease`（聚合服务对这一张表有写的授权）。
2. 不给授权：聚合服务把“要通知的事”发到消息队列，由业务后台消费以后调 `NotificationPublisher`。发布接口对聚合服务的业务代码仍然不变（换一个 `NotificationPublisher` 的实现）。

### 一个通知从发布到送达

```
业务事务：INSERT notify_outbox（PENDING）
   │  业务后台的定时线程每 5 秒看一次
   ▼
投递（一个事件一个事务）：抢到发件箱的行 → 找接收人 → 写 notify_event、notify_delivery、
   站内信写 notify_inbox（直接已送达），外部通道写 notify_send_queue → 删发件箱的行
   ▼
外部通道的发送：从 notify_send_queue 取到期的行 → 调通知端口 → 每一次在 notify_delivery_attempt 追加一行
   → 已送达或确定失败时改 notify_delivery、从队列里拿掉；否则按退避间隔留在队列里
```

状态转换：

| 对象 | 状态 | 怎么变 |
|---|---|---|
| 发件箱 `notify_outbox.state` | `PENDING` → 删除 | 投递成功，或者发现是重复的（同一个幂等键已经投递过） |
| | `PENDING` → `DEAD` | 内容不合规（绕过发布接口写进去的）马上标；别的错误试满 `sdp.notify.dispatcher.max-attempts` 次以后标。`DEAD` 的行留着等人看，不再自动处理 |
| 事件 `notify_event.outcome` | `DISPATCHED`、`NO_RECIPIENT`、`NO_CHANNEL` | 投递时写一次，不再变。没有找到接收人、没有打开的通道都不算出错 |
| 发送记录 `notify_delivery.status` | `PENDING` → `DELIVERED` | 站内信一写就是 `DELIVERED`；外部通道送达 |
| | `PENDING` → `ACCEPTED` → `DELIVERED` / `FAILED` | 通道已受理，等回执 |
| | `PENDING` / `ACCEPTED` → `FAILED` | 确定失败，原因在 `failure_code` |
| 站内信 `notify_inbox.read_flag` | 0 → 1 | 接收人标已读，不能改回未读 |

账号目录暂时查不了（货袋子不可用）时，事件留在发件箱里等，不算次数、不会变成 `DEAD`，恢复以后照常投递。

### 外部通道的重试

外部通道（短信、邮件、微信）一律走通知端口 `NotificationChannelPort`，现在是本地替身。发一次以后：

| 结果 | 怎么办 |
|---|---|
| 已送达 | 完成 |
| 已受理 | 每 `sdp.notify.receipt.poll-interval` 查一次回执；超过 `sdp.notify.receipt.timeout` 没有回执，标失败（`RECEIPT_TIMEOUT`），不重发：通道已经受理，再发可能发出两条 |
| 调用出错（货袋子不可用、超时、限流、意外的异常） | 这一条没有发出去，用**同一个**幂等键按退避间隔重试，端口那边不会发出两条 |
| 通道说发送失败，原因是通道拒绝或其他 | 换一个幂等键（轮次加一）按退避间隔重发 |
| 通道说接收人不可达、已退订；端口报通道没有开通、模板没有报备、不支持发给未注册的联系人 | 标失败，不重试 |
| 发满 `sdp.notify.retry.max-attempts` 次 | 标失败 |
| 应用没有配置通知端口 | 标失败（`CHANNEL_NOT_CONNECTED`），不退回替身、不假装发了 |

退避间隔默认是 1 分钟、5 分钟、30 分钟、2 小时。端口的幂等键是 `n{发送记录标识}r{轮次}`。

**谁来触发**：业务后台里的一个定时线程（`NotifyScheduler`），不是 XXL-Job：通知要在几秒内发出去，而且只是“看一眼两张小表”。**多个实例不重复发**靠数据库：投递时先在事务里删发件箱的行，删到的那个实例才投递，事件表上还有幂等键的唯一约束兜底；发送时对发送队列行的 `next_attempt_at` 做“读到的值没变才改”的更新当租约（`sdp.notify.send.lease`），实例发出去以后没来得及记结果就死了，租约到期后别的实例用同一个幂等键接手。

通道的回执现在靠轮询端口的 `queryDelivery`。货袋子回调我们的 HTTP 入口没有做（回调的格式和验证方式还没有定，OQ-018）。

### 模板和通道

- 发给本板块用户的事件：**站内信一定发，后台不能关**，标题和正文可以改；短信、邮件、微信默认不发，平台运营后台填了货袋子那边报备的模板编码并打开以后才发（外部通道的文字在货袋子报备的模板里，本板块只传模板编码和变量）。
- 发给联系人的两个事件：只有短信，默认打开，用代码里登记的模板编码（`SDP_INVITE`、`SDP_ACCEPTANCE_SCOPE_OPENED`）；可以在后台关掉或换编码。
- 后台改过的存在 `notify_template`（一个事件一个通道一行，带版本号）；没有改过的没有行，用代码里的默认值。改模板要带页面上看到的版本号，别人先改过报 3505。
- 模板变更进审计：操作类型 `NOTIFY_TEMPLATE_CHANGE`（归在“后台参数变更”），对象类型 `NOTIFY_TEMPLATE`，对象标识是 `事件编码/通道`，记修改前后的内容。
- 谁能配：接口上的权限点是矩阵里“运营工作台”那一行（PRD 01 第 3.4 节没有单独的“通知模板”一行，没有加新的权限点）；那一行六个平台角色都能进，所以 `NotifyTemplateService` 里再收紧到**运营和超级管理员**，看和改都是。
- 库里的模板以后用不了了（事件的变量在代码里改了名）时，投递按默认模板发并记一条告警，不会发不出去。
- 和 PRD 的一处差别：PRD 08 第 8 节写“其他通道由接收人在个人设置里选择〔PRD 细化〕”。现在外部通道是平台运营后台按事件打开，打开以后这个事件的接收人都发，接收人自己不能选；个人设置里的通道选择还没有做。

### 内容规则

通知内容不带价格、金额、单家企业的数量（PRD 08 第 8 节、PV-74），在三处拦：

1. **变量的类型里没有数量和金额**。只有五种：固定的几个词之一（`WORD`，取值在事件里列出来）、名称（`NAME`，最长 64 个字符）、编号（`CODE`）、日期（`DATE`）、天数（`DAYS`，0 到 366 的整数）。
2. **发布时检查变量的值**：名称、词里出现“数字加重量或货币单位”“百分比”“货币符号”“带小数的数字”的拒绝（5501）。
3. **保存模板时检查模板的文字**：同样的规则；还把变量换成数字再查一遍，所以“{days}吨”这种写法也过不了（3504）。投递时渲染出来的文字再查一遍，不合规的不发。

给厂家的通知不透露下游企业的上传条件、缺报原因、申报材料：事件的变量里没有放这些内容的地方，发布方也不要把它们塞进名称里。

### 表在哪，存什么不存什么

业务库 `sdp_biz` 里七张表，迁移脚本是 `deploy/migration/tidb/biz/` 的 V20 至 V26，每一列的含义写在脚本的列注释里：

| 表 | 内容 | 大小 |
|---|---|---|
| `notify_template` | 后台改过的模板和通道开关 | 小表，最多“事件数 × 4” 行 |
| `notify_outbox` | 发件箱：发布了还没有投递的事件 | 小表，投递完就删 |
| `notify_event` | 投递过的事件，一个事件一行，带幂等键的唯一约束 | 按月分区 |
| `notify_delivery` | 发送记录：一个事件、一个接收人、一个通道一行 | 按月分区 |
| `notify_delivery_attempt` | 外部通道每一次发送、每一次有结果的回执一行，只追加 | 按月分区 |
| `notify_send_queue` | 外部通道还没有发完的 | 小表，发完就删 |
| `notify_inbox` | 站内信 | 按月分区 |

- 四张按月分区的表主键都以 `enterprise_id` 开头，接着是日期和行标识，登记在 `partitions.conf`，保留 14 个月，过期先归档再删。`enterprise_id` 是**接收企业**；给平台人员的、平台发给未注册联系人的记 0。
- 事件、发送记录、发送尝试的日期列是事件的日期（`event_date`）；站内信的日期列是投递那天（`msg_date`）。
- **发送记录里存的**：事件编码、通道、接收人（用户标识，或者打过码的手机号 `138****5555`）、状态、次数、失败原因的编码、端口返回的发送标识、时间。事件记录里存变量（都是通过了内容规则的词、名称、编号、日期、天数）。
- **不存的**：渲染以后的短信、邮件正文（文字在货袋子报备的模板里）；手机号明文；端口返回的错误原文（只存编码）；接收人的姓名。站内信的标题和正文存在 `notify_inbox` 里，那是站内信本身。
- 手机号明文只在两张临时的小表里（`notify_outbox`、`notify_send_queue` 的 `payload`），发短信要用，处理完整行删掉。标成 `DEAD` 的发件箱行会留着，清理的办法还没有定。
- 站内信按“企业 + 用户 + 端”归属。两种身份都有的账号在哪一端就只看得到哪一端的。接口只返回最近 `sdp.notify.inbox.visible-days` 天的。
- 站内信现在只有接口，没有页面。外壳上的“消息中心”入口指向的是货袋子平台的消息中心（OQ-024），会话接口的 `unreadCount` 也是留给货袋子那边的未读数的，这里都没有动；本板块的站内信和货袋子的消息中心怎么合，由做页面的任务定。

列注释里有两处和代码不一致，以代码为准：`notify_template.channel`、`notify_delivery.channel` 的注释把站内信写成 `IN_APP`，库里存的是 `INBOX`（`NotifyChannel` 的枚举名）；`notify_event.outcome` 的注释没有列出 `NO_CHANNEL`。迁移脚本执行过就不能改，要订正得另加一个只改注释的脚本。

查这几张表的 SQL 都带 `enterprise_id = ?` 和日期范围，守卫测试会检查。站内信列表按 `(msg_date, message_id)` 倒序用键集分页；对外的消息标识是 `yyyyMMdd-消息标识`，带着日期是因为按标识找一条消息要先知道它在哪个月分区。

### 配置项

PRD 08 第 7 节的后台参数里，和通知沾边的有三条：续费提醒（到期前 30、7、1 天，7.6）、缺报提醒提前量（截止前 2 小时，7.3）、邀请链接有效期、重发次数上限、催办频率上限（7.7）。它们定的都是“什么时候该发、还能不能再发”，归发布通知的业务模块（订单、报送达标、邀请），由那些模块做成各自的参数；通知组件不知道续费日、截止时间、邀请被拒绝了没有，这里没有对应的配置项。邀请短信的频率上限分两层：货袋子通道一侧的限流由通知端口报 `NOTIFICATION_RATE_LIMITED`，发送时按“这一条没有发出去”退避重试；“同一个手机号最多重发几次、多久能催一次、拒绝后不再发”由邀请模块在发布之前判断。

通知组件自己的配置项都是开发设计定的默认值，写在各应用的配置里（前缀 `sdp.notify`）：

| 配置项 | 默认 | 含义 |
|---|---|---|
| `dispatcher.enabled` | false | 这个应用跑不跑投递和发送。只有业务后台的 `application.yml` 里是 true |
| `dispatcher.scheduling` | true | 起不起定时线程。业务后台的测试里关掉了（见下面“测试”） |
| `dispatcher.poll-interval` | 5s | 多久看一次发件箱和发送队列 |
| `dispatcher.batch-size` | 50 | 一次最多处理发件箱里的多少行 |
| `dispatcher.max-attempts` | 10 | 一个事件投递不了，最多试几次 |
| `dispatcher.retry-backoff` | 30s | 投递失败以后等多久再试：第 n 次失败等 n 个这么长，最长 30 分钟 |
| `dispatcher.max-recipients` | 200 | 一个事件最多多少个接收人（上限 200），超过了不投递 |
| `send.batch-size` | 50 | 一次最多处理发送队列里的多少行 |
| `send.lease` | 2m | 抢到一行以后占多久，要比调一次通知端口的最长时间长 |
| `retry.max-attempts` | 5 | 一条发送记录最多发几次（含第一次） |
| `retry.backoff` | 1m,5m,30m,2h | 第 1、2、3……次失败以后各等多久，次数多了用最后一项 |
| `receipt.poll-interval` | 1m | 多久查一次回执 |
| `receipt.timeout` | 24h | 受理以后最多等多久的回执 |
| `inbox.visible-days` | 90 | 站内信接口返回最近多少天的 |
| `inbox.unread-cap` | 999 | 未读数最多数到多少 |

配置写错了（比如间隔是 0），打开了投递的应用启动失败。业务后台要发外部通道，还要配置通知端口（`sdp.ports.notification.provider`）；要找接收人，身份端口的实现要同时实现 `IdentityDirectoryPort`（本地替身已经实现；接真实的货袋子时要一起做）。

### 错误码（x5xx 子段的 01 至 29）

| 编号 | HTTP 状态 | 含义 |
|---|---|---|
| 3501 | 404 | 没有这个通知事件或通道 |
| 3502 | 409 | 这个通知事件的这个通道不能这样配置（站内信不能关；发给联系人的事件只有短信；外部通道不收标题正文） |
| 3503 | 422 | 模板里用了这个通知事件没有的变量 |
| 3504 | 422 | 模板内容不符合要求：空的、太长、带数量、价格、金额；外部通道打开了却没有合规的模板编码 |
| 3505 | 409 | 模板已经被别人修改，请刷新后再改 |
| 5501 | 500 | 发布通知时给的内容不合规，通知没有发布（代码的问题，业务事务应当回滚） |

### 测试

- 单元测试：`sdp-common` 的 `com.sdp.common.notify`（对着 PRD 的核对、内容规则、发布请求、错误码），`sdp-notify` 里类名以 `Test` 结尾的（接收人解析、模板合成、消息标识、配置项）。
- 集成测试（`sdp-notify` 里类名以 `IT` 结尾的）连真的 TiDB，用照迁移脚本建的临时表（`it_notify_` 开头，跑完删掉）：发布和投递（提交、回滚、重复发布、两个实例同时投递）、外部通道的发送和重试（用端口的本地替身造各种结果）、站内信、模板、各应用账号的授权边界、执行计划和耗时（结果写到 `sdp-notify/target/notify-perf-report.txt`）。
- 往正式表里写的测试只有 `NotifyGrantsIT`：用三个应用的账号各往 `notify_outbox` 插一行再由迁移账号删掉，企业标识 9509901，`source_app` 是 `it-notify-grants`，`next_attempt_at` 在 2099 年，不会被任何实例取走。
- `sdp-biz-api` 的 `NotifyApiTest` 把应用真的起起来，用种子账号走页面接口；通知的七张表换成一套临时表（往容器里放一个 `NotifyTables` 的组件就换了）。
- **业务后台的测试里不起通知的定时线程**（`sdp-biz-api/src/test/resources/config/application.properties`）：测试环境是共用的，后台线程会把别的测试写进发件箱的行取走。要看投递结果的测试自己注入 `NotifyDispatcher`、`NotifySender` 调 `runOnce()`，并且换成临时表。
- 只想看“业务代码发布了什么”的测试用 `@Import(InMemoryNotifyConfig.class)`，不碰通知的表。

## 参数中心与双人复核

平台参数（PRD 08 第 7 节）和要走“提交、另一人复核、到时间生效、留版本”这套流程的规则（PRD 04 的 SM-26），都由参数中心管。它只管参数怎么登记、怎么改、怎么读，不实现参数背后的业务：门槛怎么判、达标怎么评在各自的任务里做，那里只管读。

### 代码在哪

| 位置 | 内容 |
|---|---|
| `sdp-common` 的 `com.sdp.common.params` | 别的模块用的那一面：读参数的 `ParamReader`、`ParamSnapshot`，参数的登记 `PlatformParams`、`ParamDefinition`、`ParamGroup`，可复核的变更类型 `ReviewableChangeType`、`SingleObjectChangeType`、`ChangeAccess`，读规则内容的 `EffectiveContentReader`，查历史版本的 `ParamHistory`，领域事件（`event` 包），错误码 `ParamErrorCode`。不碰数据库，哪个模块都能引用 |
| `sdp-params`（包 `com.sdp.params`，只依赖 `sdp-common`） | 实现：变更的流程 `ParamChangeService`、状态和转换 `ParamTransition`、生效任务 `ParamActivator` 和 `ParamActivationScheduler`、带缓存的读取 `CachedParamReader`、平台参数这一种变更类型 `PlatformParamChangeType`、自动配置。访问业务库的代码在 `com.sdp.params.persistence.biz` |
| `sdp-biz-api` 的 `com.sdp.app.biz.params` | 页面接口，十四个，都在 `/api/biz/` 下（契约里的 `param-change-types`、`params`、`param-objects`、`param-changes`，加上“一起改”的 `param-change-pairs`、复核撤销申请的 `param-changes/{changeId}/cancel/approve` 和 `…/cancel/reject`） |

六个应用都引用了 `sdp-params`，各自装上的组件跟着数据库账号的权限走（见下面“数据库表和授权”）。架构测试多了两条规则：**`sdp-params` 只能依赖 `sdp-common`**；**参数中心的实现只能由应用引用**，别的库模块读参数、登记变更类型只认 `com.sdp.common.params` 里的接口。

### 怎么读参数

注入 `ParamReader`，用 `PlatformParams` 里的常量取：

```java
ParamSnapshot params = paramReader.snapshot();
int k = params.intValue(PlatformParams.DISCLOSURE_K);
LocalTime cutoff = params.time(PlatformParams.COMPLIANCE_CUTOFF_TIME);
```

- 读到的是**此刻生效的版本**。待复核、待生效的变更读不到；从来没有改过的参数是登记的默认值（`EffectiveParam.usingDefault()` 为真，版本号是 0）。
- `snapshot()` 走进程内的缓存，最多旧一个缓存有效期（默认 5 秒）；`fresh()` 不走缓存，直接读库。
- **一段处理里前后要用同一版参数的**（一次聚合批次、一次达标评定）：开始时调用一次 `fresh()`，整段都用这一份，把 `revision()`（各参数版本号之和，每生效一条变更加一）记进结果里，以后查得到当时用的是哪一版。不要在处理中途再取。
- **读不到时不放宽**：缓存过了有效期而库又读不到，或者库里的值按现在的定义读不懂，抛 5530（`ParamErrorCode.PARAMS_UNAVAILABLE`）。不返回默认值（默认值可能比现行值宽），也不返回过期的缓存（里面可能是已经被收紧掉的旧值）。**调用的一方不要接住这个异常以后自己拿一个值继续算**：披露门槛读不到，这一批就不发布。
- 参数什么时候起作用是给读的一方的约定，登记在 `ParamDefinition.effect()` 里：披露和价格参数是“下一个发布批次”，达标和无库存经营标记的参数是“下一个周期”（已发布的周期不改，OP-21），其余是“马上”。参数中心只保证“到了生效时间才读得到”，批次、周期的边界由读的一方按上面的办法取快照来保证。
- 规则型变更（整份规则）此刻生效的内容用 `EffectiveContentReader.current(类型编码, 对象键)` 读，不走缓存，每次按主键读一行；只有业务后台和聚合服务有这个组件。
- 按“当时生效的规则”重算历史（BL-24）用 `ParamHistory.versionAt(类型编码, 对象键, 时刻)`；只有业务后台有这个组件。
- **已向下游公示的门槛值**不算秘密，清单在 `PublishedDisclosureParams`：需求 DN-52（V0.28，以下游透明账本为准；OQ-481：账本上画着的参数项都算）的二十项，次序照公示页——`disclosure.nMin`、`disclosure.k`、`disclosure.dominance1`、`disclosure.dominance2`、`disclosure.contributorBands`、`disclosure.tonnageRounding`、`disclosure.finestRegion`、`disclosure.finestTime`、`disclosure.poolChangeFrequency`、`trade.replaceRatioMax`、`disclosure.backfillFrequency`、`disclosure.minBackfillBatch`、`price.kPrice`、`price.dominance1`、`price.dominance2`、`price.otherBrandMinBrands`、`price.otherBrandMaxShare`、`price.rounding`、`price.coverageBands`、`price.finestTime`。业务后台的 `GET /api/biz/disclosure-notice`（契约的 `getDisclosureNotice`，`DisclosureNoticeController`）给运营后台里任何登录的人这二十项此刻生效的值（每项只有编码、名称、值、显示文字、单位、生效起点），别的页面要写门槛数值的从它取；参数列表、参数页的各接口不因此放开，没有“防反推参数”权限的角色照旧拿不到防反推参数各项、看不到在途变更、历史、默认值和版本号（业务方 2026-12-04 13:46、14:39、14:55 UTC 确认；需求 21.27、21.28）。下游侧的公示页（T-M5-10）要用同一份清单，走下游应用自己的接口，不要另抄一份编码。没有公示的参数（`disclosure.minChangeBatch` 最小变更批量、`disclosure.rollupMinStandalone`、`price.reviewCycleMonths` 等）不在清单里，页面上写到它们的，没有权限的角色只给不带数值的说法；最小变更批量对厂家也只给“已达到 / 未达到”，上游侧的接口不带门槛值（PV-33 V0.28）。公示的是哪些项已定，各项的数值仍是示例、待业务方定，不要把现值写死到文案里。分品类披露粒度算公开信息（业务方 15:15 UTC），要在同一个接口的响应里另成一节给各大类已生效的粒度（OQ-482、T-M4-27，还没有做）。

### 缓存、生效和多实例

- **生效**：业务后台里的生效任务隔一会儿（默认 30 秒）找一次到了生效时间的待生效变更，一条变更在一个事务里做三件事：这条变更改成“已生效”并得到版本号；这个对象原来生效的那一条改成“已被取代”；把新内容写进“此刻生效的内容”表（`param_effective` 或 `param_rule_effective`）。三件事一起成或者一起不成。所以实际生效的时刻比填的生效时间最多晚一个间隔，**不会早**；没到时间的内容根本不在读的一方读的那张表里。
- **多个业务后台实例**都在跑生效任务，不选主：第一件事是带条件的更新（状态还是待生效、生效时间已经到了），同一条变更只有一个实例改得动。判断“到没到时间”用的是应用所在机器的钟，各实例的钟要对时。
- **缓存怎么失效**：只靠有效期，没有跨实例的失效通知。各实例各读各的，都以库为准，所以一条变更生效以后最晚一个缓存有效期（默认 5 秒，最长只能配到 60 秒）之后所有实例都读到新值；这中间不同实例读到的可能差一版。不能容忍的地方用 `fresh()`。
- 整套平台参数一次读出来，是一条按主键前缀的范围查询，现在 61 行（T-M4-25 登记了“品名以下查询的整周期”的全平台默认值 `disclosure.wholePeriod`：选项，披露类，默认旬，调细是放宽，见“披露参数与分品类披露粒度”一节；T-M0-12 返工登记了“上卷保留成员数”`disclosure.rollupMinStandalone`：整数，披露类，默认 3，调小是放宽；取值范围 1 至 10 是开发自行定的，OQ-322。上卷的计算什么时候读它不在这一项里，见“披露层级上卷”一节的 `RollupParams`）。

### 怎么登记一个新参数

在 `PlatformParams` 里加一个常量并放进 `ALL`。现有的一个：

```java
public static final ParamDefinition INGEST_BATCH_MAX_ROWS = ParamDefinition.integer("ingest.batchMaxRows", INGEST, "单次批量上限（行数）")
        .defaultValue(1000).unit("行").range(1, 10000, DEV).prd("单次批量上限", "1000 行").build();
```

- 分组（`ParamGroup`，对应 PRD 08 第 7.1 至 7.7 小节）带着这一组默认的规矩：归权限矩阵的哪一项功能管、须不须双人复核、要不要生效前公告、什么时候起作用。个别参数不一样的，用 `feature(...)`、`reviewRequired(...)`、`announce(...)`、`effect(...)` 另外指定。
- 类型有整数、小数、选项、时刻、整数列表（`ParamValueType`）。取值范围写明出处：`PRD`（PRD 给了范围）、`PROTOTYPE`（原型参数页上的范围）、`DEV`（PRD 和原型都没有，开发定的保护性范围）。
- 改大是放宽还是改小是放宽，用 `loosenWhen(HIGHER)` 或 `loosenWhen(LOWER)` 说明；不说明的按“说不清方向”处理，要公告的参数说不清方向时按放宽对待。
- `prd(行名, 原文)` 写这个参数对应 PRD 那张表的哪一行、“建议值”一格的原文；PRD 标了〔待确认〕或“示例”的加 `tentative(问题编号)`，取暂定值。
- 两个参数之间有大小关系的（k 不能大于 N_min 这类），在 `CONSTRAINTS` 里加一条 `ParamConstraint`。
- `PlatformParamsPrdTest` 读 PRD 的原文逐行核对：PRD 第 7 节的每一行要么登记成了参数，要么列在 `PlatformParams.unregistered()` 里并写明留给哪个任务。加了参数要在这个测试里补上它对应的行；把一行从“没登记”改成登记，同时从 `UNREGISTERED` 里去掉。PRD 改了，这个测试失败：回来对着 PRD 改登记，不是改测试。
- 参数的编码会写进库里，定了以后不要改。不用写迁移脚本：没有生效过变更的参数就是默认值。
- 加了参数以后，页面接口、提交、复核、生效、审计、事件都不用动。

### 登记一种新的可复核的变更类型

整份规则（带动奖励规则、商品与价格、非钢材规模档这类“一整份一起改”的内容）也走这套流程。登记一种新类型只要实现 `ReviewableChangeType` 并登记成 Spring 组件；只有一个对象的用基类 `SingleObjectChangeType`，只写内容的检查：

```java
/** 带动奖励规则：运营配置，财务不参与；矩阵里这一格是“●（配置、审核）”。 */
public final class RewardRuleChangeType extends SingleObjectChangeType {

    public static final String CODE = "REWARD_RULE";

    public RewardRuleChangeType() {
        super(CODE, "带动奖励规则", "RWD",
                new ChangeAccess(Feature.OP_REFERRAL_REWARDS, FeatureAction.CONFIGURE, FeatureAction.AUDIT));
    }

    @Override
    protected String normalize(String rawValue) {
        RewardRule rule = RewardRule.parse(rawValue);   // 解析不了、不合规则时抛 BizException(ParamErrorCode.VALUE_INVALID, 给提交的人看的说明)
        return rule.toCanonicalJson();                  // 整理以后的写法：存进库里、以后原样给读的一方
    }

    @Override
    public AuditAction auditAction() {
        return AuditAction.REWARD_RULE_CHANGE;
    }
}
```

```java
// 在业务后台的配置类里（或者库模块的自动配置里）登记成组件
@Bean
RewardRuleChangeType rewardRuleChangeType() {
    return new RewardRuleChangeType();
}

// 读的一方（业务后台、聚合服务）
Optional<EffectiveContent> rule = effectiveContentReader.current(RewardRuleChangeType.CODE, SingleObjectChangeType.OBJECT_KEY);
```

做完这些，这一类变更就有了：页面接口（除了平台参数列表和“一起改”以外的十二个，`paramType` 传类型编码）、申请编号（`RWD-日期-当日序号`）、提交人不能复核自己提交的变更、同一个对象同时只能有一条在途的变更、到时间生效、历史版本、审计留痕、领域事件。不用加表、不用加接口、不用改 `sdp-params`。

- 类型的实现放在它所属的业务模块或业务后台里，只依赖 `sdp-common`，不要引用 `sdp-params`（架构规则会拦）。
- **权限只能挂到权限矩阵已有的一行上**（`ChangeAccess`）。矩阵里那一格带限定的（“●（复核）”“●（申请）”），写明提交、复核各要哪个动作：只有“复核”动作的人提交不了，只有“申请”动作的人复核不了。不要为了一类变更加矩阵里没有的权限点。
- 一个类型下面有多个对象的（比如按品类各一份）直接实现 `ReviewableChangeType`：`objectKeys()` 列出对象，`access(objectKey)` 说明每个对象归谁管；对象列不出来的要自己实现 `accesses()`。
- 可以按需要覆盖：`describe`（给人看的写法）、`defaultValue`（从来没生效过时的内容）、`reviewRequired`（默认须复核）、`direction`（放宽还是收紧）、`announces` 和 `minAnnounceDays`（要不要生效前公告、至少提前几天）、`check`（和同一类里别的对象冲突不冲突，提交和复核时各查一次）。
- 内容里带着某一家企业的价格、金额这类经营数据的（例如合同价），`auditValues()` 返回 false，审计里只记“变过”，不记内容。
- 类型编码（大写字母、数字、下划线，最长 32 个字符）和申请编号前缀（2 到 8 个大写字母，各类型不能重复）会写进库里，定了以后不要改。编码或前缀重复时业务后台启动失败。
- 规则的内容存在 `param_rule_effective`，现在只有业务后台和聚合服务的账号读得到。别的应用要读某一类规则：先定授权（见下面），再改 `ParamAppConditions.OnRuleReadingApp` 和那个应用的接线测试。这张表按表授权，授了就是所有规则类型都读得到，内容敏感的规则不要这样做。
- 写法可以照 `sdp-biz-api` 测试里的 `ParamApiTest.ApiTestRule`，那个测试把一种规则型变更从提交走到了生效。

### 变更的流程和强制的规则

状态和转换照 SM-26，写在 `ParamTransition` 里，`ParamTransitionTest` 读 PRD 的状态图核对。七个状态：待复核、待生效、撤销待复核、已生效、已驳回、已撤回、已被取代。

| 转换 | 从 | 到 | 谁做 |
|---|---|---|---|
| 提交变更 | （新建） | 待复核 | 有提交权限的人，填原因和生效方式 |
| 复核通过 | 待复核 | 待生效 | 有复核权限的另一个人 |
| 复核驳回 | 待复核 | 已驳回 | 有复核权限的另一个人，意见必填 |
| 提交人撤回 | 待复核 | 已撤回 | 只有提交人 |
| 到达生效时间 | 待生效 | 已生效 | 系统（生效任务） |
| 申请生效前撤销 | 待生效 | 撤销待复核 | 对这个对象有提交权限的人（不限原提交人），原因必填 |
| 复核通过撤销 | 撤销待复核 | 已撤回 | 有复核权限、不是申请撤销的人，意见选填 |
| 驳回撤销 | 撤销待复核 | 待生效 | 有复核权限、不是申请撤销的人，意见必填 |
| 到达生效时间 | 撤销待复核 | 已生效 | 系统（生效任务）；撤销申请随之关闭 |
| 新版本生效 | 已生效 | 已被取代 | 系统，和生效在同一个事务里 |

SM-26 以外有两条，都只用于不须复核的参数（7.5、7.7 的参数 PRD 没有要求复核）：**提交以后直接进入待生效**〔自行决定〕；**生效前撤销一个人就能做**，直接进入已撤回〔暂定，OQ-304〕。

服务端强制的规则（都有反向测试）：

- **提交人不能复核（通过或驳回）自己提交的变更**，报 1530。按用户标识比，不看角色：同一个账号换了角色还是同一个人。服务层先判一次，更新语句的条件里再带一次（`submitter_id <> ?`），提交人这样的尝试也留痕。
- 改状态都是带条件的更新（状态还是原来那个才改），改不到就是别人先动过了，报 3102。并发复核同一条只有一个成。
- 同一个对象同时只能有一条在途（待复核、待生效、撤销待复核）的变更，靠唯一键保证，报 3531。提示按那一条在途变更的状态说该怎么办：待复核的等它处理完，待生效的要先撤销，撤销待复核的等撤销复核通过。
- 生效方式两种：指定时间（要晚于现在，最晚 366 天以后）；复核通过后即生效（不须复核的就是提交即生效）。
- 参数之间的约束，新值要同时满足相关参数现行的取值和在途的变更，提交和复核时各查一次：不管两条变更谁先生效，任何时刻生效的一组取值都满足约束。
- 生效以后的版本不能改，要改只能再提交一条新的变更；变更单不删。
- 申请编号是“前缀-日期-当日序号”，序号是当日已经用掉的编号个数加一；撞了号重新数，重数出来的还是撞了的那个号（当日序号中间有空号，见下面 V273）就往后挪一个（`ParamChangeService.nextSequence`）。

**提前公告**（`ParamChangeService.announce`，需求文档 21.17 至 21.20，业务方 2026-12-01 确认；`ParamAnnounceTest`）。只对要公告的变更（披露和价格参数、分品类披露粒度）有意义：

- 收紧类：默认提前 7 天公告，天数可以改；可以关闭（`announceOff`），关闭必须填原因（`announceOffReason`，没填报 2533），原因记在变更单上、随变更单给复核人看、写进审计。
- 放宽类、说不清方向的：至少提前 7 天，不填取 7 天，不能关闭（2532）。
- 天数 1 到 60，范围以外、填 0 都按格式不对拒绝（2003）：不提前公告的唯一填法是关闭并填原因。关了公告又填天数、没关公告却填了关闭原因，也是 2003。不用公告的参数这三样都不用填，填了 2003。
- 开着公告的必须指定生效时间（2531），并且不早于现在加提前的天数（2531）。公告的发出日是“生效时间减提前天数”，提交时算好记在 `announce_at` 上。
- 复核拖过了公告发出日的不能通过（3534），只能驳回或由提交人撤回以后重新提交：公告期不缩短，生效时间不顺延（OQ-305）。关闭了公告的，生效时间以前都可以通过。

**生效前撤销要另一人复核**（OQ-063、OQ-294 至 OQ-296；`ParamCancelReviewTest`）：

- 申请撤销的人要对这个对象有提交变更的权限，不限原提交人；须复核的变更进入“撤销待复核”，变更单上记下最近一次撤销申请（`ParamCancelRequest`：谁、什么时候、为什么；复核以后是谁、什么时候、意见）。
- 复核（通过或驳回）撤销申请的人要有复核权限，并且不是申请撤销的人自己（1530，尝试留痕，更新语句的条件里也带着 `cancel_applicant_id <> ?`）。只排除申请人：原变更的提交人、复核人都可以复核别人提出的撤销申请。
- 撤销待复核仍是在途：到了原定的生效时间**照常生效**，撤销申请随之关闭（`cancel_status = CLOSED`，意见里记“变更已按原定时间生效，撤销申请关闭”，审计各记一条），之后再去复核撤销报 3102。
- 驳回以后回到待生效，生效时间不变，可以再次申请（变更单上只留最近一次申请）〔暂定，OQ-304〕。没有“申请人撤回自己的撤销申请”这个动作〔暂定，OQ-304〕。
- 变更记录的列表按“待生效”筛的时候把撤销待复核的一起带出来（它们仍排在待生效的变更里），按“撤销待复核”筛只出它自己；“待我复核”里既有待复核的变更，也有不是我申请的撤销申请。

### 一起改（格子阈值 k 和 k_价、最小回补批量）

**为什么要有。** 最小回补批量的默认值等于 k（都是 5），约束是“最小回补批量不能小于 k”“k_价不能低于 k”，并且新值要同时满足对方现行的取值和在途的变更。所以在默认值上 k 一步也调不大（单项变更报 3533），先调别的再调 k 要走几轮复核。业务方的决定（OQ-206、OQ-282，2026-12-01）：可以在一张变更单里把 k 和 k_价、最小回补批量一起调大，一个申请编号，照常复核；约束保留，披露阈值不放宽。

**怎么用。** `POST /api/biz/param-change-pairs`（契约的 `submitParamPairChange`），请求里是 k 的新值（必填）、k_价的新值 `kPriceValue` 和最小回补批量的新值 `minBackfillBatchValue`（至少填一项，没放进变更单的不填）、原因、生效方式、提前公告（和 k 的单项变更一样）；代码里是 `ParamChangeService.submitPair(PairSubmitCommand)`。返回主的那一条变更（k）的详情，`change.pair` 里是变更单的标识、编号和别的各条变更（`partners`，主的一条在前，其余按 k_价、最小回补批量的顺序；`partner` 是其中第一条，留给只认两条的调用方）。之后没有另外的接口：复核、驳回、撤回、申请撤销、复核撤销还是 `param-changes/{changeId}/…` 那几个，拿变更单里哪一条的标识去做都是**整张变更单**一起动。变更、在途变更、版本历史三处都带可选的 `pair`，单项变更没有这一项。

**怎么落的。** 一张变更单就是 `param_change` 里连在一起的两条或三条变更（主的一条是 k，随行的是 k_价、最小回补批量），用 `pair_id` 这一列连起来（各条都填主的那一条的变更标识），不另起一套流程、不加表。这样落是因为已有的东西原样管用：

- 各条各占自己那个对象的在途键，在途互斥还是靠原来那个唯一键，并发时由数据库挡；
- 别的参数（N_min）提交和复核时查约束，经原来的“在途的变更”就看得到在途的 k，不用改；
- 生效以后各是自己那个参数的一个版本，版本历史、被取代、`param_effective`、缓存、参数快照、历史版本的读法都不用改，读参数的一方看到的和几条单项变更先后生效以后一样。

**一个申请编号**：各行的 `change_no` 相同，`change_no_holder` 标出哪一行占着这个编号（单项变更和主的一行是 1，随行的各行是 NULL），唯一索引建在（`change_no`，`change_no_holder`）上，唯一索引不管 NULL，所以随行的行不和主的一行相撞、而一个编号仍然只能被一张变更单占着。数当日序号时只数占着编号的行，一张变更单只占一个序号。

提交是一条插几行的语句；复核、驳回、撤回、申请撤销、复核通过撤销、驳回撤销是一个事务里一条按 `pair_id` 改几行的带条件更新（各行都改到才算成，一行都没改到是别人先动过了报 3102，只改到一部分说明各条的状态对不上，回滚并报 3102）；生效是 `ParamActivator` 的一个事务里各条一起（随行的在前、k 在后，和几条单项变更合法的先后一样），哪一步出错整个回滚，没有只生效一部分的中间状态。

**规则**（`ParamPairChanges`，每一条都有测试守着：`ParamPairChangeTest`、`ParamGroupChangeTest`、连真库的 `ParamPairChangeIT`、走真 HTTP 的 `ParamPairApiTest`）：

- **只用于调大**：k 的新值必须大于现行值，否则 3535；放进变更单的 k_价、最小回补批量的新值小于现行值 3535，等于现行值 3532（不调的那一项不要放进变更单）；k_价和最小回补批量一项都没放报 2002（只调大 k 走 k 的单项变更）。调小仍走各自的单项变更和原来的规则，披露阈值不能经这条路放宽。
- **生效后的一组取值仍满足全部已有约束**：约束的检查没有动，还是 `PlatformParamChangeType.check` 那一份（k≤N_min、k_价≥k、最小回补批量≥k，对相关参数的现行值和在途值都要满足），提交和复核时各查一次；放进变更单的各项互相用变更单里的新值比（`ParamPairCheck`），没放进来的那一项按它的现行值和在途值比。例如 k 5→8、最小回补批量 5→6 报 3533；k_价是 8、没放进变更单时把 k 和最小回补批量都改成 9 报 3533。
- **各项同时生效**：同一个事务，各留一个版本，生效时刻相同，版本历史的 `pair` 里看得出来自同一张变更单。生效那一刻事务里再查一遍这组新值和别的参数现行的取值，不成立就不生效、整个回滚，各条留在原来的状态（可以申请生效前撤销）〔自行决定〕。
- **在途互斥**：变更单在途期间，单上的各个参数都不能再有别的在途变更（单项的、另一张一起改的都不行）；任一项已有在途的单项变更时不能提交一起改。都报 3531。
- **提交人不能复核自己的变更单**（1530，对哪一条做都一样，更新语句的条件里也带着）；撤回只有提交人；一律须复核。**生效前撤销**照单项变更的规矩：整张单一起申请、另一人复核通过后一起撤销、驳回后一起回到待生效；撤销待复核时到了生效时间整张单照常生效，各行的撤销申请一起关闭。
- 生效方式、提前公告照 k 的单项变更的规则（默认提前 7 天，可以关闭并填原因；关闭了的可以复核通过后即生效）；各条的原因、生效方式、生效时间、公告天数、关闭公告的原因、提交人相同。
- **单项变更的提示**：k 的单项变更提交时被“最小回补批量不能小于 k”或“k_价不能低于 k”拦住的，提示后面接一句“可以用“一起改”，在一张变更单里把 k 和 k_价、最小回补批量一起调大”（`ParamPairChanges.withPairHint`）。只改提示，拦不拦、错误码（3533）都照原来的。别的约束（N_min）拦住的、别的参数的单项变更被拦住的、复核时再查被拦住的，提示都照原样；对方那一项有在途的变更时也不接这一句（这时候一起改同样提交不了）。
- 留痕和事件：每一步各条变更各记一条审计（说明里带“（一起改）”，前后内容里带变更单编号 `pairChangeNo`），各发一条领域事件；**待复核通知、撤销申请待复核通知、公告、生效时通知、公告作废通知一张变更单只发一次**（记在主的那一条上）。生效任务一轮的返回值里一张变更单有几条算几条。

### 权限

权限只有 `RolePermissions` 那一份矩阵，参数中心没有加权限点。每个对象归矩阵的哪一行管由变更类型说了算：看要这一行的“只读”，提交要“可操作”加提交的动作，复核、驳回要“可操作”加复核的动作。平台参数各组归哪一行：

| PRD 小节 | 归哪一行 | 须复核 | 说明 |
|---|---|---|---|
| 7.1 披露参数、7.2 价格参数 | 防反推参数 | 是 | 矩阵里运营只读，安全审计员、超级管理员可操作 |
| 7.3 报送达标参数、7.4 无库存经营标记的参数 | 报送达标参数、无库存经营核实 | 是 | 7.4 须复核是跟着达标参数走的〔自行决定〕 |
| 7.5 接入与数据质量参数 | 数据质量监控、隔离处置、补传审批 | 否 | 〔自行决定〕 |
| 7.6 交易参数 | 订单与计费、核销、退款、发票 | 是 | 〔自行决定〕；每周期可替换比例上限归防反推参数并要公告，续费提醒不须复核，导出文件保留期归审计日志、不须复核 |
| 7.7 其他参数 | 企业管理、名录管理 | 否 | 〔自行决定〕；审计日志保留期、明细在线保留期归审计日志并须复核，大类变更公示期归主数据，申报核对的阈值归非钢材下游准入与申报核对 |

页面接口里只有“平台参数列表”在接口上声明了权限（登记的参数所属的功能里有任一项只读就能进），其余十三个只声明要登录，权限在 `ParamChangeService` 里按对象判断：列表里只有看得到的对象的变更，直接取一个没有查看权限的对象或变更报 1102，上游、下游的人一律 1102。

### 审计留痕

提交、复核通过、驳回、撤回、申请生效前撤销、复核通过撤销、驳回撤销、不须复核的变更的生效前撤销、到时间生效、撤销申请随生效关闭各记一条，先留痕再动手（`AuditLogger`）。动作是变更类型的 `auditAction()`（平台参数是 `PARAM_CHANGE`），对象是“类型编码 + 对象键”，关联单号是申请编号。平台参数的变更前后内容用 `AuditValues.platformParam` 原样记；类型声明了内容里有企业经营数据的不记内容。提前公告的天数、关闭公告和关闭的原因记在提交那一条的变更后内容里。到时间生效由系统做，主体是任务 `param-activation`。提交人复核自己的变更、申请人复核自己的撤销申请，这两种被拒绝的尝试也各留一条失败的记录。没有加新的审计类别。

### 通知事件

PRD 08 第 8 节里和参数变更有关的五种通知已经接到通知组件上，做到“这件事成了，通知一定发，而且只发一次”：

| 通知 | 什么时候 | 通知组件的事件 | 发给谁 |
|---|---|---|---|
| 待复核（`REVIEW_PENDING`） | 提交了一条须复核的变更 | 8.3“参数变更待复核”`OP_SECURITY_REVIEW_PENDING`，变量 `item` 是“参数变更待复核” | 安全审计员，一条 |
| 撤销申请待复核（`CANCEL_REVIEW_PENDING`） | 有人申请在生效前撤销一条须复核的变更 | 沿用 8.3 那一行，`item` 是“参数变更的撤销申请待复核”〔暂定，OQ-304：PRD 没有单列这一种〕 | 安全审计员，一条 |
| 生效前公告（`ANNOUNCEMENT`） | 开着提前公告的变更到了公告的发出日（生效时间减提前天数） | 8.2“披露参数将调整”`DN_DISCLOSURE_PARAM_NOTICE`，变量 `effectiveDate` 是生效日期 | 全部下游企业的企业管理员，一家企业一条 |
| 生效时通知（`EFFECTIVE_NOTICE`） | 关闭了提前公告的变更已经生效 | 8.2“披露参数已调整（未提前公告）”`DN_DISCLOSURE_PARAM_CHANGED`，变量 `effectiveDate` 是实际生效的日期 | 同上 |
| 公告作废（`ANNOUNCE_VOID`） | 已经发过公告的变更在生效前撤销了（撤销复核通过，或者不须复核的变更被撤销） | 8.2“披露参数调整公告作废”`DN_DISCLOSURE_PARAM_NOTICE_VOID`，变量 `effectiveDate` 是原定的生效日期 | 同上 |

通知里不带参数的名称和取值：给下游的三种都只有日期（公告没有说是哪一项，公告作废也不说；同一天有两条公告、只撤销了一条时下游分不清是哪一条，要不要写明是哪一项待业务方确认）。

怎么做到不丢：

1. 前面表里除了撤销申请待复核以外的四种，要发的通知是变更单上的一个标记（`param_change.notice_pending`，迁移脚本 V60、V61）。标记和状态在同一条语句里一起写（提交、复核通过、生效、撤销复核通过）或者一起清（驳回、撤回、没发过公告的变更被撤销），不存在“状态改了、通知没记下来”。撤销申请待复核不占这个标记（那时候公告可能正排着队等发出日），看的是“撤销待复核并且这一次申请还没通知过”（`cancel_notified_at` 为空）。
2. `ParamNoticeDispatcher` 找要发的，交给 `ParamNoticeHandler`（接口在 `com.sdp.common.params.event`），它正常返回了才清标记（或者记上通知过的时刻）；出错了、进程停了，标记还在，下一轮从头再发。
3. 业务后台里的实现是 `com.sdp.app.biz.params.ParamNotifications`：幂等键只和变更有关（`param-review-变更标识`、`param-announce-变更标识`、`param-effective-变更标识`、`param-announce-void-变更标识`；撤销申请可以先后提几次，是 `param-cancel-review-变更标识-申请时刻`），发生日期用这件事发生的那一天，所以重发的在通知组件眼里是同一件事，不会多发。业务后台有多个实例同时发同一条也一样。

什么时候发：待复核、撤销申请待复核只有一条，在提交、申请撤销的请求里顺手发，没发成等定时任务；给全部下游企业的三种要一家一家通知，只由定时任务发（和生效任务是同一个，`sdp.params.activation.interval`，默认 30 秒），不占操作人的请求，所以最多晚一个间隔。分批发布，一批 500 家一个事务；发到一半出错，下一轮整个重来，已经发布的被去重。

**公告到发出日才发**（OQ-296）：定时任务只找发出日已到的公告；动手发以前先在变更单上记下“开始发了”（`announce_started_at`，`ParamChangeStore.startAnnouncement`），从这一刻起算“发过公告”，发完记 `announced_at`。页面上的“公告排在哪天”“发没发出”取的就是这几列（接口的 `announcePlannedAt`、`announced`、`announcedAt`）。

“全部下游企业”由 `DownstreamAudience` 列出，现在的实现（`SectorDownstreamAudience`）是有下游身份、板块状态不是“已退出”的企业〔开发设计：PRD 只写“全部下游的企业管理员”〕。

几个边界：

- 待复核的通知还没发出去变更就被驳回、撤回了：作废，不发。
- 公告还没到发出日变更就被撤销了：公告不发，也不发公告作废。公告开始发了以后（哪怕只发到一半）变更被撤销：发公告作废，可能有下游两条都收到。
- 公告一直发不成不耽误变更到时间生效；生效以后公告还会补发（迟发）。
- 撤销申请被驳回以后再次申请，再通知一次（幂等键里的申请时刻不同）。
- 返工以前的老数据里“收紧、天数 0、没有关闭原因”的变更不算“关闭了提前公告”，生效时不发通知（那时候没有这条规则）。
- 以后新登记的可复核变更类型如果有自己的通知事件（例如价格闸口的 `OP_PRICE_GATE_EVENT`），在 `ParamNotifications` 里按 `ParamNotice.paramType()` 分开发；现在所有类型的待复核都按“参数变更待复核”发。

另外还有九种领域事件（`ParamChangeEvent`），由 `ParamEventPublisher` 在事务提交以后写一行日志、再用 Spring 的事件机制发出，给进程内想知道“参数变了”的代码用：`SUBMITTED`、`APPROVED`、`REJECTED`、`WITHDRAWN`、`CANCEL_REQUESTED`、`CANCEL_REJECTED`、`CANCELLED`、`ANNOUNCED`（公告已排定，不是公告发出的那一刻）、`ACTIVATED`。它们可能丢（进程正好在那一刻停了），不能丢的事不要挂在上面。复核通过、驳回、撤回、撤销被驳回这四种在 PRD 08 第 8 节没有对应的通知事件，没有发通知。

### 数据库表和授权

三张表都在业务库，迁移脚本 V30 至 V32（V60、V61 给变更单加了待发通知的标记和索引；V240、V241 给变更单加了“一起改”的变更单标识 `pair_id` 和它的索引，没有加表，也没有加授权）。T-M0-12 返工加了五个脚本，都只动 `param_change`，没有加表、没有加授权：

| 脚本 | 做什么 |
|---|---|
| V270 | 加列：`change_no_holder`（哪一行占着申请编号）、`announce_off_reason`、`announce_at`、`announce_started_at`、`announced_at`、撤销申请的 `cancel_` 开头各列和 `cancel_notified_at`。都可空，原有的行不受影响。`status` 多一个取值 `CANCEL_REVIEW`（列的类型没变） |
| V271、V272 | 申请编号的唯一索引从（`change_no`）换成（`change_no`，`change_no_holder`）：先建新的再去掉旧的 |
| V273 | 改数据：已有的“两项一起改”变更单并成一个申请编号（随行的一行改成主的编号并让出编号）。被让出的序号不再用，那一天的序号中间留一个空号。可以重复执行 |
| V274 | 改数据：给已有的、要提前公告的变更补上公告的发出日，已经进入过待生效并且待发标记已经清掉的记成“发过公告”。可以重复执行 |

V273、V274 在临时表上有测试（`ParamReworkMigrationIT`）。

| 表 | 内容 | 谁读写 |
|---|---|---|
| `param_change` | 变更单：一条变更从提交到生效的全过程，也是历史版本。只增不删 | 只有业务后台（`sdp_biz`，库级读写）；聚合的账号整库只读，读得到但不装组件 |
| `param_effective` | 平台参数此刻生效的取值，每个参数最多一行 | 业务后台写；六个应用的账号都能读 |
| `param_rule_effective` | 规则型变更此刻生效的内容，每个对象最多一行 | 业务后台写；业务后台和聚合服务读 |

表级授权只有四条（`deploy/init/tidb/90-table-grants.sql`），都是只给查询：

| 账号 | 授权 | 理由 |
|---|---|---|
| `sdp_gateway` | `SELECT ON sdp_biz.param_effective` | 网关要读接入参数（时间戳允许偏差、单次批量上限、限流） |
| `sdp_processor` | 同上 | 数据处理要读接入与数据质量参数（补传窗口、外径匹配容差这些） |
| `sdp_upstream` | 同上 | 上游查询服务要读披露参数和价格参数 |
| `sdp_downstream` | 同上 | 下游业务服务要读报送达标、无库存经营标记的参数，披露规则公示也要展示披露参数 |

这张表里是平台自己定的参数，不是任何一家企业的数据，而且只有已经生效的值。变更单（里面有没生效的内容、原因、提交人和复核人）和规则内容不授给这四个账号。`ParamGrantsIT` 用六个真账号在三张正式表上逐个试读和写；授权脚本里参数中心的表多了一条或者少了一条，这个测试失败。

各应用装了哪些组件，由 `ParamAppConditions` 按应用名决定，各应用有一个 `XxxParamWiringTest` 守着：

| 应用 | `ParamReader` | `EffectiveContentReader` | 变更管理（`ParamChangeService`、生效任务、`ParamHistory`） |
|---|---|---|---|
| `sdp-biz-api` | 有 | 有 | 有 |
| `sdp-aggregator` | 有 | 有 | 没有 |
| `sdp-open-gateway`、`sdp-processor`、`sdp-upstream-api`、`sdp-downstream-api` | 有 | 没有 | 没有 |

### 配置项

| 配置项 | 默认值 | 说明 |
|---|---|---|
| `sdp.params.cache-ttl` | `5s` | 参数缓存的有效期，0 到 60 秒；0 是不缓存。配到范围以外应用启动失败 |
| `sdp.params.activation.enabled` | `true` | 要不要跑生效任务。只在业务后台有意义；关掉以后到时间的变更不会生效 |
| `sdp.params.activation.interval` | `30s` | 生效任务的间隔，1 秒到 10 分钟 |

没有新增环境变量和端口。

### 错误码（x5xx 子段的 30 至 59）

参数中心的错误码在 sdp-common 的 `ParamErrorCode` 里，占各分段 x5xx 子段里后两位 30 至 59 的号〔开发设计〕。有测试检查编号在这个范围里、不和别的子段撞号，并且和下面这张表一致。变更不存在用公共的 3101，当前状态不允许这个操作用公共的 3102，没有权限用公共的 1102。

| 编号 | HTTP 状态 | 含义 |
|---|---|---|
| 1530 | 403 | 提交人不能复核（通过或驳回）自己提交的变更；申请撤销的人不能复核自己提出的撤销申请 |
| 2530 | 400 | 取值不合类型、不在取值范围或选项里，或者规则的内容没有通过那一类规则自己的检查 |
| 2531 | 400 | 生效方式和生效时间对不上，或者生效时间不晚于现在、早于公告期满的时刻 |
| 2532 | 400 | 这条变更必须提前公告，填的公告天数不够；或者放宽类的变更要关闭提前公告（只有收紧类的可以关闭） |
| 2533 | 400 | 关闭提前公告没有填原因 |
| 3530 | 404 | 没有这个变更类型，或者这个类型里没有这个对象 |
| 3531 | 409 | 这个对象已经有一条待复核、待生效或撤销待复核的变更 |
| 3532 | 409 | 新的内容和现行的内容相同 |
| 3533 | 409 | 和相关参数的现行取值或在途变更冲突 |
| 3534 | 409 | 复核时生效时间已过，或者已经过了公告的发出日（生效时间减提前公告的天数） |
| 3535 | 409 | “一起改”只用于调大：格子阈值 k 的新值没有比现行的大，或者一起放进变更单的 k_价、最小回补批量的新值比现行的小 |
| 5530 | 503 | 参数读不到或者读到的内容不认识；不用默认值顶替，也不用过期的缓存 |

### 测试

- 单元测试在 `sdp-common`（`com.sdp.common.params`：参数的定义、和 PRD 逐行核对、错误码）和 `sdp-params` 里（提交、提前公告的规则、复核、撤回、撤销复核、一起改、生效、通知、查询、缓存、事件、状态机和 PRD 状态图核对），表用内存里的替身；内存替身和真的存取跑同一套契约测试（`ParamChangeStoreContract`）。
- 集成测试（`sdp-params` 里类名以 `IT` 结尾的）连真的 TiDB，用照迁移脚本建的临时表（`it_params_` 开头，跑完删掉）：存取、并发（八个人同时复核同一条变更或同一条撤销申请、提交人和别人同时复核、两个实例同时跑生效任务、生效和复核通过撤销同时发生、生效和申请撤销同时发生）、六个真账号的授权、执行计划和耗时（结果写到 `sdp-params/target/params-perf-report.txt`）、两条改数据的迁移脚本（`ParamReworkMigrationIT`）。测试里用的用户标识在 9510000 至 9519999 这一段。
- `sdp-biz-api` 的 `ParamApiTest` 把应用真的起起来走单项变更的那些接口（含复核撤销申请的两个），三张表换成 `it_params_api_` 开头的临时表，不往正式表里写。“一起改”的那一个接口在 `ParamPairApiTest` 里（临时表 `it_par_api_` 开头）。
- “一起改”连真库的测试是 `ParamPairChangeIT`（临时表 `it_par_pair_` 开头）：一起改和单项变更同时提交只能成一个、多人同时提交或复核、两个实例同时生效、生效和复核通过撤销或申请撤销同时发生、生效到一半出错整个回滚、只改到一部分行整个回滚、整张单一个申请编号。
- 六个应用各有一个 `XxxParamWiringTest`，和冒烟测试共用一个已经起好的应用：装了哪些组件，用这个应用自己的账号读不读得到正式表。这些测试只读正式表。

## 企业与购买主体

模块 `sdp-enterprise`（包 `com.sdp.enterprise`，T-M1-07）：企业板块档案和身份类型、下游企业的板块状态机（PRD 04 的 SM-04）和状态变更事件、购买主体和集团归并。数据库访问在 `com.sdp.enterprise.persistence.biz`，表在业务库 `sdp_biz`（迁移 V50 至 V54）。只依赖 `sdp-common`、`sdp-ports`；别的库模块不依赖它，只有应用引用它（现在只有 `sdp-biz-api`），两条都有架构规则。

接口拒收、名额冻结、带动显示不在这个模块里做，由后面的任务订阅状态变更事件去做。运营侧暂停、恢复、办理退出、关联企业、限流配额的页面接口见“企业状态管理（运营侧）”一节（T-M1-12）；这里只有服务。

### 表

| 表 | 主键和唯一约束 | 说明 |
|---|---|---|
| `enterprise` | 主键 `enterprise_id`；唯一 `credit_code` | 企业板块档案。`enterprise_id` 就是货袋子的企业标识（PRD 05：取自货袋子），和登录态里的企业标识是同一个，不另发号：主键保证一家货袋子企业只有一份档案。名称、统一社会信用代码从企业认证端口带入 |
| `enterprise_downstream_status` | 主键 `enterprise_id` | 下游企业现在的板块状态、状态版本号、谁暂停的、冷静期到什么时候。只有有下游身份的企业有行 |
| `enterprise_status_event` | 主键（`enterprise_id`，`status_version`）；唯一 `event_id` | 状态变更事件，同时是发件箱。主键保证同一个旧状态只能变一次 |
| `buyer` | 主键 `buyer_id`（雪花）；唯一 `principal_enterprise_id` | 购买主体。一家有上游身份的企业一个 |
| `buyer_member` | 主键 `member_id`（雪花）；唯一（`enterprise_id`，`open_marker`） | 集团归并关系。唯一约束保证一家企业同一时间最多一条没结束的关系 |

五张表里除了开放接入网关只读 `enterprise_downstream_status` 一张以外，没有给别的账号授权（`deploy/init/tidb/90-table-grants.sql`）。上游查询服务的账号五张表都读不了，有测试（`EnterpriseGrantsIT`）。

### 身份类型存在哪，和登录态是什么关系

- **存在档案上，一份档案两个身份**（PRD 05 第 1 节关键约束 2 留给研发定的那一项）：`enterprise` 的 `upstream_identity`、`downstream_identity` 两列。取得上游身份（厂家资格通过时调 `EnterpriseProfileService.grantUpstreamIdentity`）时同一个事务里建购买主体；取得下游身份（准入通过，`SectorStatusService.admit`）时同一个事务里建板块状态。两种身份的数据互不相通：下游的板块状态和上游的购买主体是两张表，查询入口也分开。
- **登录的人能进哪一端，这一批仍然由身份端口决定**（T-M0-05 的登录和权限判断没有动，OQ-028 的暂定口径）。这个模块不参与登录，也不改登录态。
- **两边不一致时**：登录、进哪一端、角色，以身份端口为准；板块里的业务数据（有没有板块状态、有没有购买主体、家数、运营后台的企业列表）以档案为准。具体到两种情形：
  - 身份端口说这家企业有下游身份、档案上没有：人能登录下游经销端，但企业管理员暂停、申请退出这些入口报 3660（没有档案）或 3661（不是下游企业），不会凭登录态自动建档。建档只发生在准入通过时；
  - 档案上有、身份端口没有：登录不进那一端，档案和板块状态照常，运营后台看得到。
- 本地替身的种子企业两边是一致的：`deploy/seed/tidb/10-enterprise.sql` 里每家企业的身份和 `deploy/seed-accounts.txt` 一致，有测试。

企业名称、统一社会信用代码不在本板块维护：建档时从企业认证端口（`EnterpriseCertificationPort`）带入，之后用 `refreshFromCertification` 同步。认证没有通过（或已失效）的不建档、不准入，报端口的 3281；应用没有接企业认证端口报 5660。

### 板块状态机

五个状态：`ONBOARDING` 入驻中、`NORMAL` 正常、`PAUSED` 已暂停、`EXITING` 退出冷静期、`EXITED` 已退出。只有下表的转换能走，其余一律拒绝（`SectorStateMachineTest` 对着 PRD 04 的状态表和状态图逐条核对）。

| 转换 | 从 | 到 | 谁能触发 | 条件 |
|---|---|---|---|---|
| `ADMIT` 准入通过 | 还没有板块状态 | `ONBOARDING` | 平台人员、系统任务 | 企业认证已通过 |
| `FIRST_VALID_REPORT` 首次有效报送 | `ONBOARDING` | `NORMAL` | 系统任务 | |
| `PAUSE` 暂停 | `NORMAL` | `PAUSED` | 企业管理员；运营 | 企业管理员要“已阅读影响提示”（3664）；运营要写依据（3665） |
| `RESUME` 恢复 | `PAUSED` | `NORMAL` | 企业管理员；运营 | 谁暂停的谁恢复（3666）；运营要写依据 |
| `REQUEST_EXIT` 申请退出 | `ONBOARDING`、`NORMAL`、`PAUSED` | `EXITING` | 企业管理员 | 开始计冷静期 |
| `WITHDRAW_EXIT` 冷静期内撤回 | `EXITING` | `PAUSED` | 企业管理员 | 冷静期还没结束（3668）。回到已暂停，不是直接回到正常 |
| `COMPLETE_EXIT` 冷静期结束 | `EXITING` | `EXITED` | 系统任务 | 冷静期已经结束（3667） |
| `READMIT` 重新认证、签约、联调 | `EXITED` | `ONBOARDING` | 平台人员、系统任务 | 企业认证已通过 |

- 从现在的状态出发没有这条转换报 3662；这一方不能触发这条转换报 1102。
- 改状态是带条件的更新（`WHERE enterprise_id = ? AND status = ? AND status_version = ?`），几个请求同时改，只有一个成功，其余报 3663。
- 运营暂停是 SM-04 的说明里保留的操作，效果和“已暂停”相同。运营恢复是开发时定的（运营暂停的总得有人能恢复）。运营可以给已经申请退出、冷静期已满的企业办结，见“企业状态管理（运营侧）”一节。
- 冷静期的天数是配置项，默认 7 天。办结到期的退出有入口（`SectorStatusService.completeDueExits`，给调度任务用），**调度任务本身这一批没有接**。
- 每次状态变化留一条审计（`ENTERPRISE_STATUS_CHANGE`），被操作企业填这家企业；运营写的依据进审计和事件表，不随事件发出去。

入口都在 `SectorStatusService`：企业管理员的四个（`pauseByEnterpriseAdmin`、`resumeByEnterpriseAdmin`、`requestExitByEnterpriseAdmin`、`withdrawExitByEnterpriseAdmin`）只动登录的人自己的企业，企业标识取自登录态；运营的三个（`pauseByOperator`、`resumeByOperator`、`completeExitByOperator`）要“企业管理、名录管理”的操作权限；内部的四个（`admit`、`markFirstValidReport`、`completeExit`、`completeDueExits`）给准入流程、报送处理和调度任务调用。

只要读一家企业现在的状态（例如网关决定收不收数据），用 `SectorStatusReader`：一次主键点查，只读，不需要审计。

### 状态变更事件

状态每变一次有一个事件，**结构定稿**如下。字段名和顺序由 `SectorStatusChangedEvent.toPayload()` 给出，有测试锁住（`SectorStatusChangedEventTest`，包括这张表和代码对不对得上）。

| 字段 | 类型 | 说明 |
|---|---|---|
| `eventId` | 字符串 | 事件标识（雪花）。订阅方按它去重 |
| `enterpriseId` | 字符串 | 企业标识 |
| `transition` | 字符串 | 发生的转换：`ADMIT`、`FIRST_VALID_REPORT`、`PAUSE`、`RESUME`、`REQUEST_EXIT`、`WITHDRAW_EXIT`、`COMPLETE_EXIT`、`READMIT` |
| `fromStatus` | 字符串或 null | 变化前的状态；第一次进入板块时是 null |
| `toStatus` | 字符串 | 变化后的状态 |
| `statusVersion` | 整数 | 变化后的状态版本号，从 1 起，每变一次加 1 |
| `occurredAt` | 字符串 | 状态变化的时间，带东八区偏移，到毫秒，例如 `2026-11-29T10:00:00.000+08:00` |
| `actorType` | 字符串 | 哪一方触发的：`ENTERPRISE` 企业管理员、`OPERATOR` 运营、`SYSTEM` 系统任务 |
| `pausedBy` | 字符串或 null | 变化后“是谁暂停的”：`ENTERPRISE` 或 `OPERATOR` |
| `coolingOffEndsAt` | 字符串或 null | 变化后冷静期结束的时间，格式同 `occurredAt` |
| `effects.uploadAccepted` | 布尔 | 变化后开放接口收不收这家企业的数据（SM-04 状态表“接口”一列） |
| `effects.subscriberEffect` | 字符串 | 对订阅厂家（SM-04 状态表“对订阅厂家”一列）：`NOT_IN_POOL` 未上架或未入池、`IN_POOL` 在池、`QUOTA_FROZEN` 名额冻结、`QUOTA_RELEASED` 名额释放 |
| `effects.referrerDisplay` | 字符串 | 对带动厂家显示什么（SM-04 状态表“对带动厂家”一列）：`NOT_CONNECTED` 未接入或接入中、`CONNECTED` 已接入、`PAUSED` 已暂停、`EXITED` 已退出 |

三项影响放在 `effects` 这一个对象里（`effects` 是事件的最后一个字段）。没有的项是 null，不省略。事件里没有企业名称、没有运营写的依据、没有触发人是谁，要这些去查企业档案和审计。

**订阅方要知道的三件事**：至少一次，同一个事件可能收到不止一次，按 `eventId` 去重；同一家企业的事件按 `statusVersion` 从小到大交付，前一个没交付成就不交付后一个；收到版本号不大于已经处理过的，丢掉。

**进程内怎么保证不丢、不误发**：事件和状态更新在同一个事务里写进 `enterprise_status_event`（发件箱）。状态改成了，事件一定在表里；状态没改成（被拒绝、并发输了、事务回滚），表里没有，也就不会发。事务提交以后马上交给订阅方（实现 `SectorStatusListener` 的 Bean），全部订阅方处理完才标成已发出；有一个抛异常就算没发成，留在表里，由 `SectorStatusRedispatcher` 每隔一段时间补发。发不成不影响改状态的一方（状态已经改了）。几个实例同时运行时靠事件表上的“占用到什么时候”互相让开。

**跨进程（RocketMQ）这一批没有做**：没有发消息的代码，主题、标签、消费组都没有定。已经做好的是它的两个前提：定稿的事件结构，和发件箱。后面要发到 RocketMQ 时，写一个 `SectorStatusListener` 把 `toPayload()` 发出去就行（发送成功才返回，发送失败抛异常，补发会再来），不用动改状态的代码。现在订阅事件只能在业务后台这个进程里。

**状态变化对应的通知**（PRD 08 第 8 节）统一由 `SectorStatusNotifier` 发出，它自己就是一个订阅方：

| 转换 | 通知 |
|---|---|
| `PAUSE`（企业或运营）、`REQUEST_EXIT`、`COMPLETE_EXIT` | 8.1“池内企业状态异常”（暂停、退出），类型 `POOL_ENTERPRISE_STATUS_ABNORMAL` |
| `RESUME`、`WITHDRAW_EXIT`、`FIRST_VALID_REPORT` | 第 8 节没有对应的通知，不发 |
| `ADMIT`、`READMIT` | 8.2 的“准入审核结果”由准入流程发，不从状态变化发 |

现在只写日志（`SectorStatusNotifier.Logging`）。通知组件接进来时提供一个 `SectorNoticeListener` 的 Bean，写日志的那个自动让位。发给哪些厂家（这家企业在谁的池里）要到数据池做好以后才知道，通知里只带企业、状态、事件标识和时间。

### 购买主体和集团归并

- 一家企业取得上游身份时建一个以它为本部的购买主体（`buyer`，类型 `SINGLE`）。
- 集团归并是把一家关联企业归到另一个购买主体下（`buyer_member`）：登记以后是待复核，**另一个人**复核通过才生效（登记人自己复核报 3677）；可以复核不通过、登记人撤回、解除。入口在 `BuyerService`，都要“企业管理、名录管理”的操作权限，每一步留一条审计（`BUYER_GROUPING_CHANGE`），被操作企业填被归并的那家。
- 约束：一家企业同一时间只能有一条没结束的归并关系（待复核的也占着，3673，库里有唯一约束兜底）；本部企业不能登记成自己的关联企业（3674）；集团不套集团（3675）；一个购买主体下最多 200 家关联企业（3680）。
- **对“家数”的影响**：归并生效时，被归并企业如果自己有购买主体，这个购买主体变成 `MERGED`（记下并进了谁），接收方变成 `GROUP`；解除时恢复原来的购买主体，标识不变。“家数”数的是 `ACTIVE` 的购买主体，所以一个集团只算一家，待复核的不影响家数。被归并的企业没有上游身份（关联贸易公司）时不涉及家数，只是能查到它属于哪个集团。
- 查询入口在 `BuyerQueries`：`buyerOf`（一家企业现在算在哪个购买主体名下，已归并的返回集团的）、`affiliationOf`、`membersOf`、`enterpriseIdsOf`（一个购买主体名下的全部企业）、`countActiveBuyers`（家数）、`pageActiveBuyers`。同一集团“同一时间只有一个生效数据池”由数据池的任务按 `buyerOf` 的结果去保证，这里不管数据池。

### 页面接口

运营后台“企业管理”页（PG-O02）基础部分，在 `sdp-biz-api`（`AdminEnterpriseController`），契约 `contracts/openapi/sdp-biz-api.yaml`：

| 接口 | 说明 |
|---|---|
| `GET /api/biz/admin/enterprises` | 下游企业列表。可按名称的开头或企业标识找，可筛状态、入驻来源；键集分页。一页可能不满，只要 `nextCursor` 有值就还有下一页 |
| `GET /api/biz/admin/enterprises/{enterpriseId}` | 下游企业详情。统一社会信用代码只给掩码 |
| `GET /api/biz/admin/buyers` | 有效的购买主体列表 |
| `GET /api/biz/admin/buyers/{buyerId}` | 购买主体详情：本部、已生效和待复核的关联企业 |

四个接口都要“企业管理、名录管理”的查看权限（只有平台运营、超级管理员有），控制器上声明一遍，`EnterpriseAdminQueries` 里再查一遍。上游、下游的人进不来，所以上游在这里看不到任何一家下游企业。平台的人看一家企业的详情留一条查询审计（`DATA_QUERY`），被操作企业填这家企业（购买主体填它的本部企业）；留痕写不进去就不给看。列表不逐次留痕。

### 配置项

| 配置项 | 默认 | 说明 |
|---|---|---|
| `sdp.enterprise.exit-cooling-off-days` | 7 | 退出冷静期的天数（PRD 08 参数总表“退出冷静期”，示例值）。后台参数管理做好以后改成从那里读 |
| `sdp.enterprise.status-event.redispatch-interval` | 30s | 隔多久补发一遍没发成的事件。配成 0 是这个应用不补发 |
| `sdp.enterprise.status-event.claim-timeout` | 60s | 一个实例开始发一个事件以后，别的实例多久之内不碰它。要比订阅方处理一个事件的时间长 |

### 错误码

占 **x6xx** 子段的后两位 60 至 99，在 `EnterpriseErrorCode` 里，有测试检查不撞号。

| 编号 | HTTP 状态 | 提示语 |
|---|---|---|
| 3660 | 404 | 企业还没有板块档案 |
| 3661 | 409 | 这家企业没有下游身份，没有板块状态 |
| 3662 | 409 | 企业当前的板块状态不允许这个操作 |
| 3663 | 409 | 企业的板块状态刚刚被别的操作改过，请刷新后再试 |
| 3664 | 409 | 暂停之前须先阅读并确认影响提示 |
| 3665 | 400 | 须写明依据 |
| 3666 | 409 | 这次暂停不是由这一方发起的，不能由这一方恢复 |
| 3667 | 409 | 退出冷静期还没有结束 |
| 3668 | 409 | 退出冷静期已经结束，不能撤回 |
| 3669 | 409 | 企业档案刚刚被别的操作改过，请刷新后再试 |
| 3670 | 404 | 购买主体不存在 |
| 3671 | 409 | 这家企业没有上游身份，没有购买主体 |
| 3672 | 404 | 关联关系不存在 |
| 3673 | 409 | 这家企业已经登记在一个购买主体下，须先解除原来的关联关系 |
| 3674 | 409 | 购买主体的本部企业不能登记为它自己的关联企业 |
| 3675 | 409 | 集团之间不能层层归并，须先解除原有的关联关系 |
| 3676 | 409 | 这条关联关系当前的状态不允许这个操作 |
| 3677 | 409 | 复核人不能是登记人 |
| 3678 | 409 | 购买主体已经归并到别的购买主体下，不能办理这个操作 |
| 3679 | 409 | 统一社会信用代码已经登记在另一家企业名下 |
| 3680 | 409 | 这个购买主体下登记的关联企业已经到上限 |
| 5660 | 503 | 企业认证服务没有接入，暂时不能办理 |

企业认证没有通过用的是企业认证端口的 3281，不在这张表里。

### 种子数据

本地替身的种子企业（`deploy/seed-accounts.txt` 里有身份的七家）在这五张表里的行不在迁移脚本里，在 `deploy/seed/tidb/10-enterprise.sql`：只用于开发和测试环境。可以重复执行：企业档案按脚本里的定义覆盖（名称、统一社会信用代码、身份以脚本为准）；板块状态、状态变更事件、购买主体已经有行的不动，测试时改过的状态不会被冲掉。

```bash
cd deploy && bash -c '. ./lib.sh; load_env; tidb_root sdp_biz < seed/tidb/10-enterprise.sql'
```

`deploy/env.sh` 现在不会自动执行它：换了新的测试环境、或者数据卷重建以后，要在迁移之后手工执行一次。

### 测试

- 单元测试：状态机（`SectorStateMachineTest`）、事件结构、事件的分发和补发、通知的对应关系、错误码、种子脚本和种子账号的一致性。
- 集成测试（类名以 `IT` 结尾）连真的 TiDB，用和正式表结构相同的临时表（`it_ent_` 开头，跑完删掉）；被测代码用业务后台服务的真实账号。
- `sdp-biz-api` 的 `AdminEnterpriseApiTest` 把应用起起来走真的 HTTP，往正式表里写六家企业（企业标识 9538001 至 9538006，名称以“接口测试”开头），跑完删掉。测试往正式表里写的企业标识都在 9530000 至 9539999 里。
- **性能自检** `EnterpriseQueryPlanIT`：在临时表上看每一条查询的执行计划（该走哪个索引、扫描多少行、多少毫秒），结果写到 `sdp-enterprise/target/enterprise-perf-report.txt`。平时的 `verify` 里只造 2 万家企业（五张临时表合起来约 6 万行，一条语句最多写 500 行，单连接顺序写）。**20 万家要手工触发**，不要放进平时的 `verify`：

  ```bash
  flock /tmp/sdp-mvn.lock ./mvnw test -pl sdp-enterprise -am -Dtest='EnterpriseQueryPlanIT' -Dsurefire.failIfNoSpecifiedTests=false -Dsdp.perf.enterprises=200000
  ```

  `sdp.perf.enterprises` 只认 2 万到 20 万之间、4000 的整倍数。共用测试环境的 TiKV 内存上限是 4 GB，跑 20 万家之前先看 `free -m`（可用内存 3 GB 以上）和 TiKV 容器的占用（2.3 GB 以下），不满足就不要跑。

## 品类树、品名与计量

经营大类、标准品名、每个大类的“其他品名”归口，每个品名归哪个统计维度模板、按吨位还是按数量、标准数量单位、标准化深度，品名与材质的兼容性规则（T-M1-01）。代码在 `sdp-masterdata` 的 `com.sdp.masterdata.category`，访问数据库的在它下面的 `persistence.biz`；运营后台的页面接口在 `sdp-biz-api` 的 `com.sdp.app.biz.category`（契约 `contracts/openapi/sdp-biz-api.yaml` 里 `Category` 开头的结构，4 个操作，都是查询）。

### 表

都在业务库 `sdp_biz`，迁移脚本 `deploy/migration/tidb/biz/V70` 至 `V78`，每一列的含义写在脚本的列注释里。都是小表，不分区。

| 表 | 内容 | 主键和唯一键 |
|---|---|---|
| `md_category` | 经营大类：编码、名称、是不是钢材、计量类型、在不在受理范围内、目标深度、排序号、状态 | 雪花标识；`category_code` 唯一；名称唯一 |
| `md_dimension_template` | 五个统计维度模板（建材、板材、管材、型材、其他品类）；能不能用于按数量计量的品名 | 标识；`template_code` 唯一 |
| `md_dimension_template_dim` | 模板的维度槽位：第几个、维度编码、名称、离散还是连续、单位、开放接口里的字段、是否必填 | 标识；`(template_id, seq)`、`(template_id, dim_code)` 唯一 |
| `md_product` | 标准品名：所属大类、名称、模板、标准数量单位、型材第二维度（公斤段或负差段）和公斤数口径、是不是归口项、排序号、状态 | 雪花标识；`name_key` 唯一（见下）；`(category_id, sort_no)` 索引 |
| `md_product_config` | 品名的标准化配置，现在只有标准化深度（ER 的 PRODUCT_CONFIG，别的列留给后面的任务加） | 品名标识 |
| `md_product_unit_conv` | 按数量计量的品名可以换算的上传单位和比例 | 标识；`(product_id, upload_unit)` 唯一 |
| `md_product_compat` | 品名与材质的兼容性规则：品名、标准牌号、合法还是不合法、规格取值范围的说明、不符合时怎么处理 | 标识；`(product_id, material_code, verdict)` 唯一 |
| `md_category_change_log` | 品类树的变更日志（页面上“变更日志”那张表）：谁、什么时候、对哪个对象、做了什么、影响、变更单号 | 雪花标识 |

`name_key` 是判重用的：普通品名就是名称（全平台不重名，停用的也占着名字），归口项是“#”加大类标识（每个大类只能有一个）。两个变更同时抢一个名字、同时给一个大类建归口项，都由这个唯一键拦下。

ER 里 CATEGORY 的 `min_pool_size` 没有建列：披露门槛归参数中心管，不在主数据里再存一份。

### 初始数据：照原型抄的，没有经过主数据评审

`V78` 里是 5 个模板和 8 个维度槽位、9 个大类（8 个钢材大类和“配套辅材”）、38 个品名（29 个加 9 个归口项）、3 条换算关系、47 条合法的兼容性规则。脚本由 `docs/dev/acceptance/T-M1-01/gen-seed.mjs` 从原型生成，脚本头逐部分写了出处：

- **原型 `mock.js` 里有的**：大类和品名的名称、各品名的合法材质、标准化深度、配套辅材的品名和数量单位、模板和维度、型材各品名的第二维度；
- **原型页面脚本里有的**：各大类的目标深度、配套辅材的单位换算；
- **凭经验写的，没有对照来源核对**：大类和模板的英文编码、排序号、各行的标识、配套辅材的目标深度、归口项挂“其他品类”模板、深度 1、没有数量单位。

原型自己写着“演示数据”。上线前品类树、非钢材怎么划分大类（N-48）、型材各品名用公斤段还是负差段、兼容性规则，都要由主数据评审定稿，定稿后走主数据变更流程改，不要改 `V78`。

原型里“不受理”的门类（钢坯及原料、有色金属、深加工件）没有建成大类：那是说明文字，计量类型这些没有来源。表结构支持“存在但不在受理范围内”（`accepted = 0`）；编码不存在的按不受理看。

### 规则

都在 `CategoryRules` 里，是不碰数据库的纯函数，校验和生效用同一套。没有写出处的是这一批自己定的口径。

| 规则 | 出处 |
|---|---|
| 大类编码：大写字母开头，大写字母、数字、下划线，不超过 32 位，建好以后不改 | 和别的线的约定 |
| 品名不超过 20 个字，全平台不重名 | PG-O07“新增标准品名” |
| 钢材只能按吨位；计量类型放在大类上，建好以后不能改 | MD-18、ER |
| 前四个模板只用于吨位；按数量计量的品名只能归“其他品类”模板 | 需求 10.5、原型的模板表 |
| 按数量计量的品名必须有一个标准数量单位，按吨位的不能有；上传单位和标准单位不同又没有换算关系的拒收 | MD-22 |
| 换算关系：上传单位不能就是标准单位，不重复，比例大于 0，最多 20 条 | |
| 每个大类有且只有一个“其他品名”归口，只参与大类级聚合：深度固定 1，不能改名、停用、移动、改模板、配规则、当参照品名 | MD-15 |
| 标准化深度 1 到 5；新品名从 2（品名级）起；一次只升一级，不能降 | 需求 10.4、原型只有“提升” |
| 型材的第二维度按品名固定用公斤段或负差段之一，只有归属型材模板的品名能配；公斤段要有公斤数口径，没给按每米；模板从型材改走时配置跟着清掉 | 已确认 2026-11-25 |
| 品名只能移到另一个启用的、计量类型相同的大类；新增品名的大类要是启用的 | 计量类型不能改的推论 |
| 兼容性规则：合法组合不带处理方式，不合法组合必须带（该行校验失败，或规格置空进待映射队列）；同一个牌号最多一条合法、一条不合法；最多 500 条 | MD-13 |
| 大类、品名的状态只有启用、停用两个，来回切 | PRD 04 没有针对它们自身的状态机 |

大类的合并和拆分（MD-32）不单做一种改动：拆分是“新增大类”加若干个“品名移到别的大类”，合并是若干个“品名移到别的大类”加“停用原来的大类”。

### 改动怎么生效：没有直接改的接口

PG-O07 规定全部对象的编辑统一为“保存草稿 → 影响评估 → 填写原因和生效日期后提交 → 另一人复核 → 到生效日期生效”（MD-29，状态机 SM-25），那是主数据变更流程（T-M1-05）的事。所以这一批**没有做改数据的 HTTP 接口，也不要加**：加一个“有权限的人直接改”的接口就是绕过复核的后门。

留给变更流程的是模块内的两个入口，在 `CategoryChangeService` 上：

| 方法 | 做什么 |
|---|---|
| `check(CategoryChange change)` | 按现在的数据把规则走一遍，不合规则就抛带 `CategoryErrorCode` 的异常，不改任何东西。保存草稿、提交、复核通过时都可以调 |
| `apply(CategoryChange change, ChangeContext context)` | 到生效日期时调。重新把规则走一遍，然后在一个业务库事务里改数据、写变更日志；外面包着审计；提交以后发领域事件。返回涉及的大类、品名标识 |

`CategoryChange` 有七种：`CreateCategory`（同时建好归口项）、`UpdateCategory`（名称、目标深度、排序号、启停）、`ChangeAcceptance`（哪些大类纳入、移出受理范围）、`CreateProduct`（参照同大类的品名，或者直接给模板）、`UpdateProduct`（名称、模板、数量单位和换算、第二维度、深度、排序号、启停）、`MoveProduct`、`SaveCompatRules`（整个换掉）。

`ChangeContext` 是“这次变更凭什么生效”：变更单号、提交人的标识和姓名、变更原因、影响评估的结论。单号记进变更日志的 `change_ref` 和审计的关联单号，这就是变更流程的状态和品类树之间的连接点；草稿、待复核、待生效这些状态存在变更流程自己的表里，品类树的表里只有已经生效的内容。

谁能提交、谁能复核、什么时候生效、大类变更的公示期（参数 `OTHER_CATEGORY_CHANGE_NOTICE_DAYS`）、有厂家会失去范围时拦住，都由变更流程管。这一批也没有接参数中心的通用复核（SM-26），免得品类树上有两套复核。

同时进行的两个变更：大类、品名每一行有 `row_version`，带着读出来时的版本号改，后到的改不到行，报 3631，整个事务回滚。

### 留痕和事件

- **审计**：每次生效一条操作审计，操作类型 `MASTER_DATA_CHANGE`（归在“后台参数变更”一类）。对象类型 `CATEGORY`（大类标识）、`CATEGORY_PRODUCT`（品名标识）、`CATEGORY_SCOPE`（调整受理范围）；带变更原因和变更单号；前后值是编码、名称、计量类型、单位、深度这些平台自己定的配置，照原样记。先留痕再动手：审计写不进去就不生效。操作主体是登录的人；到生效日期由定时任务执行时，调用方要用 `AuditActors.runAs(AuditActor.system("任务名"), …)` 指明，都没有时拒绝。在动手之前就被规则拒绝的不留痕。
- **变更日志**：同一个事务里往 `md_category_change_log` 写，给页面看。
- **领域事件**（`CategoryEvent`）：`AcceptanceChanged(acceptedCodes, removedCodes)`、`CategoryChanged`、`ProductChanged`、`ProductMoved`，在事务提交以后经 `ApplicationEventPublisher` 发出（进程内，不保证送达）。现在只有 `CategoryEventLogger` 在听，只写日志。
- **通知**：这一批没有直接发的通知。PRD 08 第 8 节里和品类树有关的事件都在别的任务手里：“受理范围扩大，可以接入”由下游准入那一边听 `AcceptanceChanged` 去发；“大类调整后请确认经营大类申报”“主数据变更待复核”“披露粒度或分段变更公告”属于主数据变更流程（T-M1-05）。

### 给后面的任务用的查询入口

配置了业务库的应用里自动有 `CategoryDirectory`（`SdpCategoryAutoConfiguration`），直接注入。每次调用都查库，不带缓存。

| 要做的事 | 方法 |
|---|---|
| **一组大类编码能不能用**（下游准入的经营大类、厂家资格的品类范围） | `Map<String, CategoryFacts> lookup(Collection<String> categoryCodes)`。存在的编码才在结果里；`CategoryFacts(categoryId, code, name, enabled, accepted, steel, measureType)`，`usable()` 是启用而且在受理范围内 |
| 全部大类的情况（只读大类表，不读品名和模板） | `List<CategoryFacts> categories()`：按排序号，停用的、不在受理范围内的也在里面。下游准入的“可以申报的经营大类”用它 |
| 整棵品类树一次读出来 | `CategoryTree tree()`：全部大类按排序号，每个大类带它的品名，归口项在最后 |
| 一个品名用哪些统计维度 | `Optional<ProductInfo> product(long productId)`：品名、所属大类（计量类型在大类上）、模板和它的维度槽位（顺序、是否必填） |
| 五个模板 | `List<DimensionTemplate> templates()` |
| 上传的数量单位对不对得上 | `Optional<UnitMatch> matchUnit(long productId, String uploadUnit)`：`SAME`、`CONVERTIBLE`（带比例）、`MISMATCH`（按 MD-22 拒收）、`NOT_APPLICABLE` |
| 品名配材质合不合法 | `Optional<CompatCheck> checkCompat(long productId, String materialCode)`：`LEGAL`、`ILLEGAL`（带怎么处理）、`NO_RULE`（没有规则说到，放行还是进人工由用的地方定） |

和相邻任务怎么接：

- **维度取值、分段、理论重量（T-M1-02）**：这里只到“品名 → 模板 → 维度槽位”。取值表、分段规则按 `md_dimension_template_dim` 的 `dim_id`（或模板编码加 `dim_code`）挂；型材的第二维度看 `md_product.dim2_type`、`kg_basis`。要给模板加维度、改维度的定义，加迁移改这两张表。
- **材质、品牌与别名（T-M1-03）**：兼容性规则里存的是标准牌号的文字 `material_code`，所以材质字典要让标准牌号保持唯一，别名要先归到标准牌号再来问。材质字典做出来以后登记一个 `MaterialGradeLookup` 的组件（回答“这些牌号里哪些不存在”），保存规则时就会核对，这边不用改；现在没有这个组件，不核对。
- **主数据变更流程（T-M1-05）**：见上一节。
- **字典接口与缓存（T-M1-06）**：从 `CategoryDirectory` 读；缓存失效听 `CategoryEvent`。

管理用的组件（`CategoryAdminService`、`CategoryChangeService`）不自动装配，哪个应用要用就 `@Import(CategoryAdminConfiguration.class)`，现在只有 `sdp-biz-api` 引入。

**表级授权。** 读这几张表的主要是 `sdp-biz-api`（账号 `sdp_biz`，对业务库整库可读写）。`sdp-downstream-api` 为下游准入读大类（`lookup`、`categories`），它的账号 `sdp_downstream` 对 `md_category` 一张表有只读授权，别的方法（要读品名、模板、换算、兼容性规则）它调不了。别的应用要用 `CategoryDirectory`、或者下游业务服务要用别的方法时，要在 `deploy/init/tidb/90-table-grants.sql` 里给它的账号加用得到的那几张表（变更日志除外）的只读授权。没有授权时组件照样装配出来，调用时报数据库没有权限。

### 页面接口

都要 `Feature.OP_MASTER_DATA` 的只读权限：运营专员、主数据管理员、超级管理员能看，其余角色和别的端的人没有权限。

| 接口 | 内容 |
|---|---|
| `GET /api/biz/admin/categories` | 品类树 |
| `GET /api/biz/admin/category-products/{productId}` | 品名详情：模板和维度、换算关系、兼容性规则 |
| `GET /api/biz/admin/category-templates` | 五个模板和各自的维度 |
| `GET /api/biz/admin/category-change-logs` | 变更日志，从新到旧，键集分页 |

这一批没有做、接口里一律给 `null`（不给 0）的：大类的映射率、待映射积压、“其他品名”占比，要等映射（M2）。

### 错误码（x6xx 子段）

在 `CategoryErrorCode` 里，用了 x6xx 子段后两位的 20 至 39 这一段，有测试检查不和别的子段撞号、每个编号都登记在这里：

| 编号 | HTTP 状态 | 含义 |
|---|---|---|
| 2620 | 400 | 变更的内容不对（编码或名称的写法、深度的范围、单位的写法、换算比例；提示里说明是哪一条） |
| 3620 | 404 | 大类不存在 |
| 3621 | 409 | 已经有相同编码或相同名称的大类 |
| 3622 | 404 | 品名不存在 |
| 3623 | 409 | 已经有同名的标准品名 |
| 3624 | 409 | 统计维度模板不能用（不存在，或者不能用于按数量计量的品名） |
| 3625 | 409 | 计量类型或数量单位不符合规则 |
| 3626 | 409 | “其他品名”归口不能这样改 |
| 3627 | 409 | 标准化深度一次只能提升一级，不能降低 |
| 3628 | 409 | 只有型材模板的品名能配置第二维度 |
| 3629 | 409 | 品名只能移到另一个启用的、计量类型相同的大类 |
| 3630 | 409 | 大类已经停用，不能在里面新增品名 |
| 3631 | 409 | 数据已经被别的变更改过，请重新校验 |
| 3632 | 409 | 和现在的内容一样，没有需要生效的变化 |
| 3633 | 409 | 兼容性规则不对（同一个牌号重复、判定和处理方式对不上、牌号在材质字典里不存在） |

页面接口现在只会返回其中的 3622（品名不存在，路径里的标识不是数字也按它）；其余的是变更流程调 `check`、`apply` 时拿到的。没有新的配置项、环境变量、端口、权限点、参数、第三方库。

### 查询走不走索引

表很小（上线时 9 个大类、38 个品名）。`CategoryPlanIT` 在和正式表结构相同的临时表上灌了远大于它的数据（大类 209 行、品名 6238 行、兼容性规则 18047 行、变更日志 3000 行），逐条看执行计划、量耗时，一次的完整输出存在 `docs/dev/acceptance/T-M1-01/plan.txt`。

- **走索引的 14 条**（按标识、按编码、按名称取大类；按标识、按大类、按名称取品名；取配置、换算、兼容性规则；变更日志翻页）：都是点查或索引范围扫描，扫描行数等于返回行数（走二级索引再回表的两边都算）。表小的时候优化器按代价宁可扫全表，所以“一个大类的品名”那一条用提示指明了索引。
- **整棵树一次读出来的 5 条**（全部大类、全部品名、全部配置、全部模板、全部维度）：本来就是要把表读一遍，写成主键上的范围（`TableRangeScan`），扫描行数等于表的行数，在程序里拼成树。

一次量到的耗时（p50 / p95，毫秒；共用的开发机器，只能当量级看）：整棵树一次读出来（209 个大类、6238 个品名）24.9 / 38.6；按 5 个大类编码回答 1.5 / 3.0；一个品名的详情 9.2 / 16.3；上传单位比对 3.0 / 4.5；品名配牌号 3.3 / 5.2；变更日志一页 2.3 / 5.2；生效一次新增品名 16.8 / 21.7、改名 13.9 / 20.1、保存 20 条兼容性规则 38.5 / 55.5、调整 2 个大类的受理范围 10.3 / 20.1。

### 测试

- 单元测试在 `sdp-masterdata`（`com.sdp.masterdata.category`）：`CategoryRulesTest`（每条规则和每个不允许的改动）、`CategoryErrorCodeTest`。
- 集成测试在 `sdp-masterdata` 的 `com.sdp.masterdata.category.persistence.biz`，连真的 TiDB，用照迁移脚本建的临时表（`it_cat_` 开头，带着 `V78` 的初始数据，跑完删掉）：`CategoryChangeServiceIT`（七种改动的生效、被拒绝、留痕、事件、版本号冲突、事务回滚，初始数据自检）、`CategoryDirectoryIT`（查询入口）、`CategoryPlanIT`（执行计划和耗时）。
- `sdp-biz-api` 的 `CategoryApiTest` 把应用真的起起来走 HTTP：没有登录、没有权限、只读角色、可操作角色；四个接口返回的内容和初始数据对得上；经 `CategoryChangeService` 在正式表上生效一次（大类编码以 `IT_T_M1_01` 开头、变更单号以 `IT-T-M1-01` 开头，每个用例前后清掉），看页面、审计、事件、查询入口。契约一致性由 `BizApiContractTest` 自动比对。
## 企业状态管理（运营侧）

包 `com.sdp.enterprise.ops`（在模块 `sdp-enterprise` 里，T-M1-12）：平台运营后台“企业管理”页里运营能操作的三块：状态管理（暂停板块服务、恢复为正常、办理退出）、限流配额调整、关联企业维护。数据库访问在 `com.sdp.enterprise.ops.persistence.biz`。页面接口在 `sdp-biz-api` 的 `EnterpriseOpsController`，契约是 `contracts/openapi/sdp-biz-api.yaml` 里 `EnterpriseOps` 开头的十一个操作。

状态机、状态变更事件、集团归并都是上一节（T-M1-07）的，这里不另写一套，只在外面加运营的规则和页面接口。企业管理员自己的暂停、恢复、申请退出、撤回不在这里（T-M2-17）。

### 接口

都要“企业管理、名录管理”（`Feature.OP_ENTERPRISES`）的权限：只有平台运营和超级管理员进得来，查询要查看权限，操作要操作权限；控制器和模块里的服务各检查一遍。操作人取自登录态。

| 接口 | 做什么 |
|---|---|
| `GET /api/biz/admin/enterprises/{enterpriseId}/ops` | 一家下游企业的操作面板：现在的状态、运营现在能做哪些操作、生效的限流配额、没结束的关联关系 |
| `GET /api/biz/admin/enterprises/{enterpriseId}/status-changes` | 这家企业的板块状态变更记录，新的在前，键集翻页（一页最多 100 条）。每条有是谁操作的（企业、运营、系统）、操作人、依据 |
| `POST …/enterprises/{enterpriseId}/sector-status/pause` | 暂停板块服务 |
| `POST …/enterprises/{enterpriseId}/sector-status/resume` | 恢复为正常 |
| `POST …/enterprises/{enterpriseId}/sector-status/complete-exit` | 办理退出 |
| `PUT …/enterprises/{enterpriseId}/ingest-quota` | 调整限流配额 |
| `POST …/enterprises/{enterpriseId}/affiliation` | 给一家下游企业登记所属集团（填集团本部企业的全称） |
| `POST /api/biz/admin/buyers/{buyerId}/affiliates` | 给一个购买主体新增关联企业（填名称和统一社会信用代码） |
| `POST /api/biz/admin/affiliations/{memberId}/confirm`、`/reject`、`/remove` | 复核通过、复核不通过、解除（还在待复核的是撤回） |

### 状态管理

三个操作都走 `SectorStatusService`（SM-04 的状态机），都必须写依据（空白报 3665，超过 500 个字符报 2003）。依据、操作人、时间、前后状态留在两处：审计（`ENTERPRISE_STATUS_CHANGE`，填被操作企业）和这家企业的状态变更记录（事件表的 `actor_user_id`、`reason`）。

| 操作 | 什么时候能做 | 做了以后 |
|---|---|---|
| 暂停板块服务 | 企业是正常，而且开关开着（见下） | 已暂停，记着是运营暂停的。发的事件和企业自己暂停的一样，只有触发方不同 |
| 恢复为正常 | 企业是已暂停，而且是运营暂停的。企业自己暂停的运营不能恢复（3666）；反过来运营暂停的企业管理员也不能自己恢复 | 正常 |
| 办理退出 | 企业自己已经申请退出，而且冷静期已经结束（没结束报 3667）。运营不能替没申请的企业退出（3662），不能跳过冷静期，办结以后不能撤回 | 已退出。走的是 SM-04“冷静期结束”这条转换，事件和到期自动办结的一样（触发方是系统）；是运营办的、依据是什么，看状态变更记录和审计 |

- **运营暂停有开关**：`sdp.enterprise.ops.operator-pause-enabled`，默认 `false`。关着时暂停报 3681，面板上也不列“暂停”这个操作；恢复、办理退出不受影响。原因：PRD 09 第 6.4 节第 1 条“运营能否直接暂停一家企业”还没定，定之前不启用。没有权限的人调暂停，看到的是 1102，不是 3681。
- 入口：`OperatorStatusService`（`pause`、`resume`、`completeExit`、`availableActions`）。`SectorStatusService` 上为办理退出加了一个方法 `completeExitByOperator`，别的没动。
- 到期自动办结的调度任务仍然没有接（T-M2-17）。接上以前，运营办理退出是“退出冷静期”变成“已退出”的唯一途径。

### 限流配额

每家下游企业两项：每分钟调用上限、单批最大行数。表 `enterprise_ingest_quota`（迁移 V90，主键 `enterprise_id`）：一家企业最多一行，只有运营调整过的企业有行；某一列为空就是这一项跟随平台默认值。

- 默认值从参数中心读：`ingest.rateLimitPerSecond` 乘 60、`ingest.batchMaxRows`（登记的默认值是每秒 20 次、1000 行，所以是每分钟 1200 次、1000 行）。参数改了，跟随默认值的企业跟着变，运营定过的不变。
- 运营能填的范围照原型的输入框：每分钟 60 至 6000 次，单批 500 至 5000 行（超出报 3682）；填的值正好等于默认值总是可以，存成空，以后跟随默认值。
- 调整必须写原因（3665）；和现在存的一样报 3684；两个人同时改，后到的报 3683（按版本号带条件更新）。不走双人复核。
- 留痕：审计动作 `INGEST_QUOTA_CHANGE`（归在“后台参数变更”），填被操作企业、原因、调整前后的两项取值和版本号。不另建日志表。
- **给开放接入网关的读入口**：`IngestQuotaReader.quotaOf(enterpriseId)`，返回这家企业现在生效的两项取值和版本号（没有行时版本号是 0）。不查权限、不留痕。一次主键点查（约 0.6 毫秒），默认值来自参数读取器的缓存，不另外查库。网关的账号 `sdp_gateway` 对这张表有只读的表级授权（`deploy/init/tidb/90-table-grants.sql`）。下游业务服务的账号 `sdp_downstream` 也有只读的表级授权（T-M2-01 加的，下游页面显示本企业现在生效的配额用同一个入口，待用户确认，OQ-182）。网关真正按它限流是 M2 的事；到时候可以按 `quota_version` 做几秒的本地缓存。

### 关联企业

“关联企业”就是上一节的集团归并（`buyer_member`），是同一份关系，没有另建表。这里加的是页面上两种登记方式的规则：

- 在购买主体下新增：名称要和档案上的名称完全一样（3685），统一社会信用代码要是 18 位（2003）而且已经在本板块建档（3660）。
- 给下游企业登记所属集团：按集团本部企业的全称找，找不到报 3686，同名不止一家报 3687，那家企业没有上游身份报 3671；登记成“关联贸易公司”。
- 登记以后待复核，另一个人复核通过才生效（上一节的规则）。复核不通过必须写依据；解除已经生效的必须写依据；登记人撤回还没复核的可以不写（都是 3665）。
- 每一步留一条审计（`BUYER_GROUPING_CHANGE`，填被归并的那家企业）。
- 给披露门槛“关联企业合并计算”（M4）留的查询入口是上一节的 `BuyerQueries`：`affiliationOf(企业)`、`enterpriseIdsOf(购买主体)`、`affiliationsOf(一批企业)`。关系变化现在不发事件，可见范围、名录标注、带动奖励排除由后面的任务来读。

### 通知

没有新加通知事件。运营暂停、办理退出会经上一节的 `SectorStatusNotifier` 发出 8.1“池内企业状态异常”（接收人要查数据池成员，等 T-M3-07 接）；运营恢复、配额调整、关联关系变化在 PRD 08 第 8 节没有对应的通知，不发。

### 错误码

| 错误码 | HTTP 状态 | 提示 |
|---|---|---|
| 3681 | 409 | 运营暂停板块服务还没有启用 |
| 3682 | 400 | 限流配额的取值超出允许的范围 |
| 3683 | 409 | 限流配额刚刚被别的操作改过，请刷新后再试 |
| 3684 | 409 | 限流配额和现在的取值一样，没有变化 |
| 3685 | 409 | 企业名称和统一社会信用代码对不上 |
| 3686 | 404 | 按这个名称找不到企业 |
| 3687 | 409 | 有不止一家企业叫这个名称，请改为在购买主体下新增关联企业 |

其余用上一节的 3660 至 3680。

### 测试

- 单元测试：`OperatorStatusRulesTest`（三个操作在每个状态下允许还是不允许）、`IngestQuotaTest`、`EnterpriseOpsModelTest`。
- 集成测试连真的 TiDB，临时表以 `it_entops_` 开头（照迁移脚本建，跑完删掉）：`EnterpriseOpsServiceIT`（规则、留痕、事件、通知）、`EnterpriseOpsGrantsIT`（网关账号只能读配额表）、`EnterpriseOpsQueryPlanIT`（性能自检：配额点查、状态变更记录翻页的执行计划和耗时，结果写到 `sdp-enterprise/target/enterprise-ops-perf-report.txt`，造 1.4 万行）。
- `sdp-biz-api` 的 `EnterpriseOpsApiTest`（开关打开）和 `EnterpriseOpsPauseSwitchApiTest`（默认配置，开关关着）把应用起起来走真的 HTTP，往正式表里写十几家企业（企业标识 9561001 至 9562003，在 L 线专用段 9560000 至 9569999 里），跑完删掉。

## 下游准入与入驻

T-M1-10。下游企业提交准入申请、运营审核，企业在线确认协议，入驻引导每一步的进度。代码在 `sdp-enterprise` 的 `com.sdp.enterprise.admission`（访问库的在它下面的 `persistence.biz`），自动配置是 `SdpAdmissionAutoConfiguration` 和 `SdpAdmissionStoreAutoConfiguration`。接口在两个应用里：运营的在 `sdp-biz-api` 的 `AdminAdmissionController`，企业自己的在 `sdp-downstream-api` 的 `DownstreamAdmissionController`。

`sdp-downstream-api` 为了这几个接口引入了 `sdp-enterprise`。企业模块的自动配置是整个带进来的，所以这个应用里也有板块状态、购买主体的服务，但没有接口用它们，这个应用的数据库账号对那些表也没有权限；带定时任务的只有状态事件补发，在这个应用的 `application.yml` 里关掉了，`DownstreamAdmissionWiringTest` 看着。以后往企业模块的自动配置里加带定时任务或启动时访问库的组件，要想到下游服务也会带上。

### 表

都在 `sdp_biz`，都不是大表（一家企业一份申请）。

| 表 | 迁移 | 存什么 |
|---|---|---|
| `downstream_admission` | V80 | 准入申请，一家企业一份（`enterprise_id` 唯一）。重新提交改的是同一行，`submit_seq` 加一 |
| `downstream_admission_category` | V81 | 每一次提交申报的经营大类，主键是（申请、第几次提交、大类编码）。历次申报都留着 |
| `agreement_version` | V82 | 协议的版本。生效时间不晚于现在的里面最新的一个是“现行版本” |
| `agreement_signing` | V83 | 企业对某个版本的确认：版本、确认人、时间。同一家企业对同一个版本只有一条 |
| `enterprise_onboarding_step` | V84 | 企业的入驻步骤，办过的步骤才有行；没有行就是未开始 |

表级授权（`deploy/init/tidb/90-table-grants.sql` 末尾）：`sdp_downstream` 对申请表能查、插、改，对大类、协议确认、入驻步骤能查、插，对协议版本只能查；都没有删除。业务后台服务用的是库级读写。

协议版本没有登记的后台功能（不在这个任务里）。测试环境的种子在 `deploy/seed/tidb/20-agreement.sql`，放了一个《数据授权协议》V1.0，换了新环境要在迁移之后手工执行一次：

```bash
cd deploy && bash -c '. ./lib.sh; load_env; tidb_root sdp_biz < seed/tidb/20-agreement.sql'
```

### 准入状态机

照 PRD 的 SM-03，在 `AdmissionStateMachine`，`AdmissionStateMachineTest` 对着 PRD 文本逐条核对，并把每个状态 × 转换 × 触发方穷举了一遍。

| 从 | 到 | 谁 | 条件 |
|---|---|---|---|
| （没有申请） | 待审核 | 企业 | 提交 |
| 待审核 | 已通过 | 运营 | 至少一个申报的大类在受理范围内（3645）、企业类型已纳入（3646）、企业认证通过（3281）、已确认现行的《数据授权协议》（3647） |
| 待审核 | 退回补充 | 运营 | 要列出补充什么（3651） |
| 待审核 | 登记意向 | 运营 | 申报的大类全部不在受理范围内，否则 3648 |
| 待审核 | 暂缓 | 运营 | 企业类型没有纳入、而且不是“大类全部不受理”，否则 3649 |
| 退回补充 | 待审核 | 企业 | 重新提交 |
| 登记意向 | 待审核 | 企业 | 重新提交，这一次申报的大类里至少一个已经受理（3650） |
| 暂缓 | 待审核 | 运营 | 放回待审核：要写依据（3652），这类企业现在已经纳入（3646） |

别的转换一律 3641。同一份申请被两个人同时操作，后到的是 3642（按状态版本号比对后更新）。

提交一律进待审核，登记意向和暂缓由运营下结论，不由系统在提交时自动分流〔自行决定：SM-03 这两条边的起点是“待审核”〕。通过时在同一个事务里把企业放进板块（`SectorStatusService.admit`，板块状态“入驻中”），并把“企业认证”一步标成完成。只经营非钢材的经销商走同一条流程：申请上 `non_steel_only` 是按申报的大类算出来的，不由企业填。

### 受理范围从哪里问：AcceptedCategoryLookup

这个模块不依赖品类主数据，申报的大类存不存在、是不是钢材、在不在受理范围内，都通过一个接口问：

```java
public interface AcceptedCategoryLookup {
    Map<String, CategoryAcceptance> lookup(Collection<String> categoryCodes);   // 每个编码都有一项，没有的回 unknown
    List<CategoryAcceptance> declarable();                                      // 申报时的可选项，顺序就是显示的顺序
}
public record CategoryAcceptance(String categoryCode, String name, boolean exists, boolean enabled,
        boolean accepted, boolean steel)
```

**两个应用里问的都是品类树**（“品类树、品名与计量”的 `CategoryDirectory`）：企业模块和主数据模块互相不依赖，所以适配器放在应用里，`sdp-biz-api`、`sdp-downstream-api` 各有一个 `CategoryDirectoryAcceptedLookup`（内容一样），由各自的 `AdmissionCategoryConfiguration` 登记。大类存不存在、启用没有、在不在受理范围内、是不是钢材都以品类树为准；品类树里停用的大类不能申报，也不算受理。下游业务服务的账号为此对 `sdp_biz.md_category` 有只读授权（只这一张表）。受理范围是每次现问的：申请存的只有大类编码，受理范围变了，看申请和审核时就按新的算。

企业模块自己还带一份照原型抄的固定清单 `InMemoryAcceptedCategoryLookup.prototypeCatalog()`（14 个大类：8 个钢材和“配套辅材”受理，编码和品类树的一样；另外 5 个非钢材不受理，品类树里现在没有这样的大类）。应用里没有登记别的 `AcceptedCategoryLookup` 时才用它（`@ConditionalOnMissingBean`）；把配置项 `sdp.enterprise.admission.category-source` 配成 `prototype`，两个应用就不登记适配器、退回这份清单。它只给测试和演示用：两个应用的准入接口测试要有“不在受理范围内”的大类，用的就是它。

入驻来源（自主注册还是厂家邀请）同样通过 `AdmissionSourceLookup` 问，默认都当自主注册；邀请流程做好以后登记一个 Bean，或者在带动关系确认时调 `AdmissionApplicationService.recordSource(enterpriseId, source)`。

### 受理范围扩大以后通知登记意向的企业

`AdmissionReviewService` 有三个入口，都只发通知（`DN_ACCEPTANCE_SCOPE_OPENED`，发给登记的联系人）并记下通知时间，**申请状态不变**，等企业自己重新提交：

- `onCategoriesAccepted(Collection<String> categoryCodes)`：内部入口，给“品类受理范围变更”的事件调用。操作主体必须是平台人员或系统任务（`AuditActors.runAs(AuditActor.system("…"), …)`）。给的大类品类里没有或已停用报 3643，其中有现在还不受理的报 3650——先改受理范围，再来通知。返回通知了几家。
- `noticeScopeOpenedByCategories(categoryCodes)`：运营在后台手工触发，多一道操作权限。
- `noticeScopeOpened(applicationId)`：只通知一家。

第一个入口已经接上：`sdp-biz-api` 的 `AdmissionScopeOpenedListener` 听品类树的 `CategoryEvent.AcceptanceChanged`，把新纳入受理范围、现在确实启用而且受理的大类交给 `onCategoriesAccepted`，操作主体记系统任务 `admission-scope-opened`。品类树的事件是进程内的、不保证送达，只在变更生效的那个应用（现在是业务后台）里发，所以监听器只放在业务后台；没送到的由运营用第二个入口按大类补发。通知不成只记日志，不影响品类变更本身。品类树的变更现在还没有页面入口（等 T-M1-05），所以这条线现在只有单元测试走过，没有从一次真的品类变更走到通知。

### 入驻步骤由谁来标

步骤在 `OnboardingStep`，先后就是枚举的顺序。状态不是人手工勾的，由办理那一步的业务动作调 `OnboardingProgressService` 的 `markStarted`、`markCompleted`、`reopen`（内部入口，权限由调用方负责；都是幂等的）。准入通过以前调后六步的会报 3656。

| 步骤 | 已经接上的 | 还要谁来接 |
|---|---|---|
| `REFERRAL_CONFIRM` 确认带动关系 | 没有。有了行才显示这一步 | 邀请与带动关系（T-M6-02、T-M6-03） |
| `CERTIFICATION` 企业认证 | 提交申请时开始，准入通过时完成 | — |
| `AGREEMENT` 签署《数据授权协议》 | 在线确认协议时完成 | — |
| `UPLOAD_SETTINGS` 粒度与价格设置 | 没有 | 上传设置与粒度（T-M2-03） |
| `APP_KEY` 创建应用与密钥 | 没有 | 应用、密钥与沙箱（T-M2-01） |
| `SANDBOX` 沙箱联调 | 没有 | 应用、密钥与沙箱（T-M2-01） |
| `UPLOAD_RULES` 设置上传条件规则 | 没有 | 上传条件规则（T-M2-04） |
| `MAPPING` 物料与仓库映射 | 没有 | 标准化与映射（T-M2-09）；又出现没处理的条目时调 `reopen` |
| `FIRST_UPLOAD` 首次上传 | 没有 | 销售、库存上传（T-M2-06 至 T-M2-08）里第一次成功的那一次 |

### 协议在线确认

`AgreementService.confirm(type, version, acknowledged)`：只有企业管理员能做（`DN_AGREEMENT_SIGN`）；要主动勾选同意（3655）；确认的必须是现行版本（3654）；确认人取登录态、时间取服务器。同一个版本确认第二次返回原来那一条，不再写。协议出了新版本以后，企业对新版本显示“未确认”，旧的确认记录留着；已经通过准入的企业不会因此被拦住〔自行决定：PRD 没有写新版本要强制重签〕。

### 页面接口

| 接口 | 谁能用 |
|---|---|
| `GET /api/biz/admin/admissions`、`GET …/{applicationId}`、`GET /api/biz/admin/enterprises/{enterpriseId}/onboarding` | `OP_ENTERPRISES` 或 `OP_NS_DOWNSTREAM` 有查看权限的 |
| `POST …/{applicationId}/review`、`…/reopen`、`…/scope-notice`、`POST /api/biz/admin/admission-scope-notices` | 这两项里任一项有操作权限的（运营、超级管理员） |
| `GET /api/downstream/admission/category-options`、`GET /api/downstream/admission` | `DN_LISTING_PROFILE` 查看（企业管理员、数据管理员） |
| `POST /api/downstream/admission/submit` | `DN_LISTING_PROFILE` 操作（企业管理员） |
| `GET /api/downstream/agreements/current`、`POST /api/downstream/agreements/confirm` | `DN_AGREEMENT_SIGN`（企业管理员） |
| `GET /api/downstream/onboarding` | `DN_WORKBENCH` 查看（下游四个角色） |

企业一侧的接口不接受企业标识，企业和操作人只取登录态；企业名称取货袋子的企业认证，不由企业填。申请列表按状态筛时按最近提交时间从新到旧，不筛时按申请标识从大到小，都是键集分页。看申请详情、看企业入驻进度留痕（`DATA_QUERY`），提交、审核、确认协议各有审计动作（`ADMISSION_SUBMIT`、`ADMISSION_REVIEW`、`AGREEMENT_CONFIRM`）。

通知用的都是 PRD 08 第 8 节已有的事件：进入待审核发 `OP_PENDING_REVIEW`，有了结论发 `DN_ADMISSION_REVIEW_RESULT`，受理范围扩大发 `DN_ACCEPTANCE_SCOPE_OPENED`。

### 配置项

| 配置项 | 默认 | 说明 |
|---|---|---|
| `sdp.enterprise.admission.admitted-forms` | `TRADER` | 已经纳入下游接入范围的企业类型。本版只有贸易、经销企业；业务方确定纳入加工企业、终端用户以后在这里加 |
| `sdp.enterprise.admission.category-source` | `masterdata` | 准入的受理范围从哪里来：`masterdata` 问品类树；`prototype` 用照原型抄的固定清单，只给测试和演示用。在 `sdp-biz-api`、`sdp-downstream-api` 里起作用 |
| `sdp.enterprise.status-event.redispatch-interval` | 30s | `sdp-downstream-api` 里配成了 0：这个应用引入企业模块只为用准入这一部分，它的账号读不了状态事件表，补发只在业务后台做 |

提交申请和通过准入都要问企业认证端口（`sdp.ports.enterprise-certification.*`）；应用里没有接这个端口时报 5660。测试环境部署的两个应用配的是替身，里面登记了能登录下游经销端的两家种子企业（`deploy/docker-compose.apps.yml`）。

### 错误码

占 **x6xx** 子段的后两位 40 至 59，在 `AdmissionErrorCode` 里，`AdmissionErrorCodeTest` 检查不撞号、不出段。3657、3658 没有用。

| 编号 | HTTP 状态 | 提示语 |
|---|---|---|
| 3640 | 404 | 准入申请不存在 |
| 3641 | 409 | 准入申请当前的状态不允许这个操作 |
| 3642 | 409 | 准入申请刚刚被别的操作改过，请刷新后再试 |
| 3643 | 400 | 申报的经营大类不存在或已停用 |
| 3644 | 400 | 须从申报的经营大类里标出一个主营大类 |
| 3645 | 409 | 申报的经营大类都不在受理范围内，不能通过 |
| 3646 | 409 | 这类企业本版没有纳入接入范围 |
| 3647 | 409 | 企业还没有确认现行的数据授权协议，不能通过 |
| 3648 | 409 | 申报的经营大类里有在受理范围内的，不能登记意向 |
| 3649 | 409 | 这份申请不符合暂缓的条件 |
| 3650 | 409 | 申报的经营大类还都不在受理范围内 |
| 3651 | 400 | 退回补充须列出需要补充的内容 |
| 3652 | 400 | 须写明依据 |
| 3653 | 409 | 协议还没有发布，暂时不能确认 |
| 3654 | 409 | 协议已经更新，请阅读最新版本后再确认 |
| 3655 | 400 | 须阅读并勾选同意后才能确认 |
| 3656 | 409 | 准入通过以后才能办理这一步 |
| 3659 | 400 | 规模档和申报的经营大类对不上 |

企业认证没有通过用的是企业认证端口的 3281，企业认证服务没有接入用的是 5660，都不在这张表里。

### 测试

- 单元测试：状态机对照 PRD（`AdmissionStateMachineTest`）、申报和审核的规则（`AdmissionRulesTest`）、错误码、内存的受理范围清单、通知、入驻步骤。
- 集成测试（类名以 `IT` 结尾）连真的 TiDB，用和正式表结构相同的临时表（`it_adm_` 开头，跑完删掉）。`AdmissionGrantsIT` 例外：它看的是正式表上各个应用账号的权限，往正式表里写企业 9553001 至 9553003 的几行，跑完删掉。
- `sdp-biz-api` 的 `AdminAdmissionApiTest` 把应用起起来走真的 HTTP，往正式表里写六份申请（企业标识 9554001 至 9554006，名称以“接口测试准入”开头），跑完删掉。
- `sdp-downstream-api` 的 `DownstreamAdmissionApiTest` 同样走真的 HTTP。替身登录的账号固定在两家种子企业上（9200011、9200021），所以它写的是这两家在准入五张表里的行——这两家在这些表里本来没有行，每个测试开头和全部结束时删干净（应用账号没有删除权限，用测试环境的管理员删）。`DownstreamAdmissionWiringTest` 看这个应用里企业模块接成了什么样，以及这个应用的账号读得到品类树的大类。
- 这两个接口测试把 `sdp.enterprise.admission.category-source` 配成 `prototype`（用例里要有不受理的大类）。默认配置下问品类树的那条线另有测试：两个应用各一个 `CategoryDirectoryAcceptedLookupTest`（不连库），`sdp-biz-api` 的 `AdmissionCategoryWiringTest`（连真的 TiDB，读品类树的正式表）和 `AdmissionScopeOpenedListenerTest`（不连库）。
- 测试往正式表里写的测试企业标识都在 9550000 至 9559999 里。
- **性能自检** `AdmissionQueryPlanIT`：在临时表上造 3000 份申请（连大类、确认、步骤共约 1.7 万行，一条语句最多写 500 行），看每一条查询的执行计划和用时，结果写到 `sdp-enterprise/target/admission-perf-report.txt`，交付时的那一份存在 `docs/dev/acceptance/T-M1-10/`。按状态的列表指定了索引 `idx_da_status_submitted`；不筛状态的列表条件里写了 `application_id > 0`——只有“小于最大值”一个条件时优化器会把它当成全表扫描。

## 统计维度、分段与取值表

五个统计维度模板里每个维度怎么披露、取值从哪里来、上报的写法怎么归一；型材、建材和其他品类的分段字典；管材、板材的标准规格清单和标准取值表（含候选取值）；规格归一（方矩管的规格合并组、公称口径与外径对照表、外径匹配容差）；型材的理论重量表；归一规则的变更日志（T-M1-02）。代码在 `sdp-masterdata` 的 `com.sdp.masterdata.dimension`，访问数据库的在它下面的 `persistence.biz`；运营后台的页面接口在 `sdp-biz-api` 的 `com.sdp.app.biz.dimension`。模板、维度槽位、品名本身在“品类树、品名与计量”那一节，这里只在它们上面往下挂。

### 表

都在业务库 `sdp_biz`，迁移脚本 `deploy/migration/tidb/biz/V110` 至 `V118`，每一列的含义写在脚本的列注释里。都是小表，不分区，没有加表级授权。

| 表 | 内容 | 主键和唯一键 |
|---|---|---|
| `md_dim_def` | 维度的定义补充：分段披露还是按实际取值、取值来源、归一方式、数值修约到几位、“其他”“未填”成员的叫法。`product_id = 0` 是模板默认的，别的是只对一个品名的 | `(dim_id, product_id)` |
| `md_dim_rollup` | 各模板的披露层级路径：第几级、同一级里的第几条走法、叫法、两个维度各到多细 | `(template_id, level_no, branch_no)` |
| `md_dim_band_scheme` | 分段字典：一个品名一个维度的一版分段（按分段点、按规格归组、按比值），版本号、生效日期、现行还是已失效 | 标识；`(product_id, dim_id, version_no)` 唯一 |
| `md_dim_band` | 一版分段里的段：序号、名称、下界（含）、上界（不含） | 标识；`(scheme_id, seq)` 唯一 |
| `md_dim_band_member` | 按规格归组的段里有哪些规格 | `(scheme_id, match_key)` |
| `md_dim_std_value` | 标准规格清单和标准取值表：标准写法、匹配用的写法、数值、显示写法、排序号、状态（候选、已启用、已停用） | 标识；`(product_id, dim_id, match_key)` 唯一 |
| `md_dim_std_alias` | 标准规格的别名、标准取值的等价写法；`enterprise_id = 0` 对全部企业，别的只对一家经销企业 | 标识；`(product_id, dim_id, match_key, enterprise_id)` 唯一；`value_id` 索引 |
| `md_dim_dn_map` | 公称口径与外径对照表：一个公称口径的标准外径、企业常报的外径写法、英制和俗称 | 标识；`match_key` 唯一；`dn_code` 索引 |
| `md_dim_merge_group` | 规格合并组的成员，按品名族（现在只有方矩管一族） | `(spec_norm, match_key)`；`group_id` 索引 |
| `md_dim_theory_weight` | 型材理论重量表：品名、型号、每米千克数、依据的标准 | 标识；`(product_id, match_key)` 唯一 |
| `md_dim_change_log` | 变更日志：变更类型、对象、涉及的写法、去向的规格、历史数据怎么办、复核时间、变更单号 | 雪花标识；`(history_handling, log_id)` 索引 |

`match_key` 是匹配用的写法（`SpecKeys.key`）：乘号统一成 `*`、直径符号统一成 `Φ`、去掉空白、字母大写。一个规格只在一个合并组里、一种写法在对照表里只出现一次、同一个取值不重复，都靠带 `match_key` 的唯一键拦住同时进行的两个变更。

### 初始数据：照原型抄的，没有经过主数据评审

`V118` 里是 13 行维度定义补充、17 行披露层级路径、256 个标准规格和标准取值、20 套分段（56 段、47 个按规格归组的成员）、61 行对照表、3 个合并组、13 行理论重量。脚本由 `docs/dev/acceptance/T-M1-02/gen-seed.mjs` 从原型的 `mock.js` 生成，脚本头逐部分写了出处：

- **原型里有的**：管材、板材各品名的标准规格和取值，螺纹钢、H 型钢、角钢、钢筋连接套筒的规格和归段，各品名的规格段、公斤段、负差段，对照表，合并组，理论重量，各模板披露层级的叫法；
- **PRD 08 第 3.2 节**：披露层级路径有哪几级；
- **凭记忆写的，没有对照来源核对**：修约的小数位（厚度、壁厚 2 位，宽度 0 位）；只有段名、没有成员的规格段怎么落到数值上（分段点取下一段段名里的第一个数）；工字钢、槽钢型号的写法；各行的标识和排序号。理论重量的数值照抄原型，没有对照国标核对。

原型自己标的是“示例”“首批内容待主数据评审”。上线前要由主数据负责人评审（N-64、N-85），定稿后走主数据变更流程改，不要改 `V118`。别名、候选取值没有初始数据；盘螺、高线、工字钢、槽钢、优特钢、不锈钢、法兰只有规格段，没有单规格清单。

### 披露方式和披露层级路径

| 模板 | 第一维度 | 第二维度 | 路径（最细 → 最粗） |
|---|---|---|---|
| 建材 | 规格：标准规格清单，分段 | 没有 | 规格 → 规格段 → 品名 |
| 板材 | 厚度：标准取值表，按实际取值 | 宽度：标准取值表，按实际取值 | 厚度 × 宽度 → 厚度（不分宽度）→ 品名 |
| 管材 | 规格：标准规格清单，按实际取值 | 壁厚：标准取值表，按实际取值 | 规格 × 壁厚 → 规格（不分壁厚）→ 品名 |
| 型材 | 规格：标准规格清单，分段 | 公斤段或负差段（按品名固定） | 规格 × 段 →【规格（不分段）、规格段 × 段】→ 规格段 → 品名 |
| 其他品类 | 规格：标准规格清单，分段 | 没有 | 规格 → 规格段（如已定义）→ 品名 |

管材、板材不分段（G-01）：没有分段字典，`PublishBandScheme` 对它们报 3716。型材第二级是两条并列的走法，在 `md_dim_rollup` 里是同一个 `level_no` 的两行。这里只存路径，“格子不足时走到哪一级”是披露引擎（M4）的事。

### 规格归一

`DimensionDirectory.normalize(品名, 上报的写法, 企业)` 把一种写法拆成模板的两个维度并归到标准取值，结果是 `NormalizedSpec`。算法在 `SpecNormalizer`，和原型的 `parseSpec` 逐行对过（`docs/dev/acceptance/T-M1-02/norm-vectors.tsv` 的 90 条写法，`DimensionDirectoryIT` 每次都比）。

| 归一方式 | 用在 | 怎么归 |
|---|---|---|
| `SQUARE_TUBE` | 方矩管、镀锌带方矩管、热镀锌方矩管 | “边长*边长*壁厚”：小边在前（MD-36），再看在不在规格合并组里；在的话对上游显示组名（MD-37），壁厚仍按实际数值 |
| `NOMINAL_DN` | 焊管、镀锌管 | 写了 DN 的直接对照；英制、俗称查对照表；只写数值的先看是不是容差内的外径，再看是不是公称口径的数值；两边都对得上的（如 20）不自动归一（MD-38） |
| `OUTER_DIAMETER` | 管材别的品名（无缝管等） | 按外径和清单精确匹配 |
| `NUMERIC` | 板材的厚度、宽度，管材的壁厚 | 修约以后和取值表精确匹配，不就近归并（PV-110）；表外的归“其他厚度”这样的成员并带提示码 `DIM_VALUE_UNLISTED`（DQ-26），没填的归“未填宽度” |
| `EXACT` | 建材、型材、其他品类的规格 | 统一写法以后和清单精确匹配（含别名）；清单里没有的按原写法保留，只参与规格段及以上的层级 |

第一维度对不上清单、识别不出来、两边都对得上时 `pending = true`：这样的行进待归一队列、不参与聚合（上传那边记 `PENDING_MAPPING`，DQ-29）。别名先看这家企业自己的，再看对全部企业的。型材的第二维度不在规格写法里，另有 `ProductDimensions.dim2Band(型号, 报的数, 长度)`：负差段直接按报的百分数归段；公斤段按“实际单重 ÷ 理论单重”归段，理论重量表里没有这个型号、单支重量缺长度的归“未分段”并带提示码 `DIM_UNBANDED`（DQ-16）。

**外径匹配容差**不在这几张表里，从参数中心读 `ingest.outerDiameterToleranceMm`（默认 0.5 毫米），每次归一时取当时的值。

已知的限制：方矩管的别名要么是不带数字的叫法（整串对上），要么是“边长*边长”的另一种写法；“叫法*壁厚”这种写法认不出来（原型也是这样）。

### 规则

都在 `DimensionRules` 里，是不碰数据库的纯函数，校验和生效用同一套。没有写出处的是这一批自己定的口径。

| 规则 | 出处 |
|---|---|
| 只有取值来源是标准规格清单、标准取值表的维度能加取值；归口项没有清单 | MD-26 |
| 取值写法不超过 64 个字；方矩管的规格要是“小边*大边”，公称口径要是对照表里有的，数值要在修约位数以内（多出小数位的拒绝，不悄悄修约） | MD-36、MD-38、PV-110 |
| 候选取值只有标准取值表的维度能登记（管材的规格对不上清单的进待归一队列，不进候选）；候选可以忽略，以后再出现可以再登记 | MD-27、MD-34 |
| 已启用过的取值不能删，只能停用；在合并组里的规格停用前先调整合并组 | PG-O07 取值表编辑器、需求 10.7 |
| 别名不能和一个标准写法相同，同一个范围（全部企业或某一家）里不重复；只能对到已启用的取值 | MD-35 |
| 对照表：一个公称口径只有一个标准外径，建了以后不能改、不能去掉；新加的外径在容差内不能和别的公称口径的外径重叠；英制、俗称要带“寸”“分”或英寸的引号，不超过 32 个字，不能带 `*`、不能是 DN 开头；外径最多 3 位小数 | MD-38、原型的对照表编辑器 |
| 容差 0 到 10 毫米；新容差下不同公称口径的外径范围不能重叠 | 参数的范围、原型的容差对话框 |
| 合并组 2 到 20 个规格；成员要是这一族里至少一个品名已启用的规格；一个规格只能在一个组里 | MD-37 |
| 分段 2 到 50 段；数值段左闭右开、首段和末段开口、互不重叠且覆盖全部取值；按规格归组的段每个规格只能在一段里，一套最多 500 个规格；和现行的一样不发布 | PV-79、MD-19 |
| 分段每发布一次版本号加一，上一版变成已失效、保留着给历史数据回看 | PV-91 |
| 理论重量只有型材模板的品名有；每米千克数大于 0、小于 10 万，最多 3 位小数 | MD-25 |

### 改动怎么生效：没有直接改的接口

和品类树一样（OQ-095）：PG-O07 的每一种改动都走“保存草稿 → 影响评估 → 提交 → 另一人复核 → 到生效日期生效”（MD-29），那是主数据变更流程（T-M1-05）的事。这一批**没有做改数据的 HTTP 接口，也不要加**。留给变更流程的是 `DimensionChangeService` 上的两个入口：

| 方法 | 做什么 |
|---|---|
| `check(DimensionChange change)` | 按现在的数据把规则走一遍，不合规则就抛带 `DimensionErrorCode` 的异常，不改任何东西 |
| `apply(DimensionChange change, DimensionChangeContext context)` | 到生效日期时调。重新把规则走一遍，在一个业务库事务里改数据、写变更日志；外面包着审计；提交以后发领域事件。返回 `Outcome(logId, objectId)` |

`DimensionChange` 有十三种：`AddStdValue`（新增标准规格、标准取值，含候选入表）、`RegisterCandidate`、`DropCandidate`、`SetStdValueStatus`、`AddAlias`、`RemoveAlias`、`AddDnEntry`、`RemoveDnEntry`、`SaveMergeGroup`、`DissolveMergeGroup`、`AdjustTolerance`、`PublishBandScheme`、`SaveTheoryWeight`。

`DimensionChangeContext` 是“这次变更凭什么生效”：变更单号、提交人的标识和姓名、变更原因、影响评估的结论、**复核通过的时间**。上传时自动登记候选取值这样不经过复核的，复核时间给 null。

`AdjustTolerance` 不改容差的值（值在参数中心，由参数的变更流程改）：它校验新容差下对照表不重叠，生效时记一条变更日志。变更流程在参数生效的同时调它。

同时进行的两个变更：取值、理论重量每一行有 `row_version`，带着读出来时的版本号改；别的靠唯一键。后到的报 3719 或对应的“已经有了”，整个事务回滚。

### 变更日志和归一回补批次（V0.13）

每次生效在同一个事务里往 `md_dim_change_log` 写一条：变更类型（`change_type`，15 种）、是不是处理待归一队列得来的、对象、品名和维度、只对哪家企业、涉及的写法（`raw_text`）、**去向的规格**（`target_code`）、**复核时间**（`reviewed_at`）、变更单号，以及已经入库的历史数据怎么办（`history_handling`，PRD 08 第 1.7 节）：

| 取值 | 含义 | 哪些变更 |
|---|---|---|
| `BACKFILL` | 在历史回补的范围内：等回补生效日按批处理，达到最小回补批量的才回补（PV-134、MD-42） | 清单新增标准规格、给标准规格登记别名、对照表新增公称口径或写法、容差调大 |
| `RECALC` | 不在回补的范围内：默认不重算，可以另行申请（PV-91、PV-128） | 取值表新增取值和等价写法、启用和停用、合并组的新建调整解散、分段发布新版本、公斤段品名的理论重量 |
| `KEEP` | **容差调小：已经入库的数据不移出**，只对之后的数据起作用 | 容差调小 |
| `NONE` | 不涉及历史数据 | 登记和忽略候选取值、去掉别名、对照表去掉写法、负差段品名的理论重量 |

归一回补批次（T-M1-05 的流程、T-M4-10 的执行）按 `log_id` 引用其中要回补的：`JdbcDimensionChangeLogStore.backfillAfter(afterLogId, limit)` 从某一条之后按顺序取 `BACKFILL` 的日志（一次最多 500 条），记住取到的最后一个 `log_id` 下次接着取；`find(logId)` 按标识取一条。回补哪些周期和地区、够不够最小批量，是批次那一边算的，这里只给“有哪些变更要回补、各自的写法和去向”。

### 留痕和事件

- **审计**：每次生效一条操作审计，操作类型 `MASTER_DATA_CHANGE`，没有新加操作类型。对象类型 `DIM_STD_VALUE`、`DIM_STD_ALIAS`、`DIM_DN_MAP`、`DIM_MERGE_GROUP`、`DIM_TOLERANCE`、`DIM_BAND_SCHEME`、`DIM_THEORY_WEIGHT`；带变更原因和变更单号；前后值是规格、取值、分段这些平台自己定的配置，照原样记。只对一家企业的别名填了被操作的企业。先留痕再动手：审计写不进去就不改。
- **领域事件**（`DimensionEvent`）：事务提交以后经 `ApplicationEventPublisher` 发出（进程内，不保证送达），带变更日志的标识、对象、品名。现在只有 `DimensionEventLogger` 在听，只写日志。
- **通知**：这一批没有发通知。PRD 08 第 8 节里和它有关的“披露粒度或分段变更公告”“主数据变更待复核”属于主数据变更流程（T-M1-05）。

### 给后面的任务用的查询入口

配置了业务库的应用里自动有 `DimensionDirectory`（`SdpDimensionAutoConfiguration`），直接注入。每次调用都查库，不带缓存。

| 要做的事 | 方法 |
|---|---|
| 一个品名的统计维度一次读出来 | `Optional<ProductDimensions> product(long productId)`：各维度的定义、标准取值、别名、现行的分段，合并组、对照表、理论重量。拿到以后在它上面归一不再读库，一批数据同一个品名的取一次就行 |
| 把一种上报的写法归一 | `normalize(productId, rawSpec, enterpriseId)`，或者 `product(...)` 取一次以后调它的 `normalize` |
| 某品名某维度已启用的标准取值 | `stdValues(productId, dimCode)` |
| 一个模板的披露层级路径 | `rollup(templateId)` |
| 一个型号每米的理论重量 | `theoryWeight(productId, model)` |

和相邻任务怎么接：

- **主数据变更流程（T-M1-05）**：见上面两节。待归一队列、候选取值清单的“出现过的企业数、占比”是上传数据统计出来的（M2），这里只有候选取值本身。
- **字典接口与缓存（T-M1-06）**：从 `DimensionDirectory` 读；缓存失效听 `DimensionEvent`。
- **上传校验和归一（M2）**：归一用 `normalize`，`pending` 的进待归一队列，`hasUnlistedValue()` 的照常入库并调 `RegisterCandidate`；提示码 `DIM_VALUE_UNLISTED`、`DIM_UNBANDED`。
- **披露引擎（M4）**：分段用 `ProductDimensions` 里各维度的 `scheme()`，路径用 `rollup`；按业务日期看当时生效的版本要读 `md_dim_band_scheme` 里已失效的版本，现在的查询入口只给现行的。
- **测试数据生成器**：现在不造这几张表的数据（初始数据在迁移里）。以后要造销量、库存的规格时，规格要从 `md_dim_std_value` 里取，不然归一不了。

管理用的组件（`DimensionAdminService`、`DimensionChangeService`、变更日志）不自动装配，哪个应用要用就 `@Import(DimensionAdminConfiguration.class)`，现在只有 `sdp-biz-api` 引入。

**表级授权。** 读这几张表的现在只有 `sdp-biz-api`（账号 `sdp_biz`，对业务库整库可读写），没有加授权。别的应用要用 `DimensionDirectory`（它还要读品类树的品名、模板几张表），先在 `deploy/migration/tidb/90-table-grants.sql` 里给它的账号加这几张表的只读授权。

### 页面接口

都要 `Feature.OP_MASTER_DATA` 的只读权限：运营专员、主数据管理员、超级管理员能看，其余角色和别的端的人没有权限。

| 接口 | 内容 |
|---|---|
| `GET /api/biz/admin/dimension-templates` | 五个模板每个维度的定义（含个别品名另有的）和披露层级路径 |
| `GET /api/biz/admin/dimension-products/{productId}` | 一个品名各维度的标准取值（含候选、停用）、别名、现行的分段，合并组，理论重量 |
| `GET /api/biz/admin/dimension-norm-rules` | 此刻的容差、对照表、合并组、哪些品名按什么归一 |
| `GET /api/biz/admin/dimension-trial?productId=&spec=` | “试一试”：按现在的规则把一种写法归一一遍，不改数据 |
| `GET /api/biz/admin/dimension-change-logs` | 变更日志，从新到旧，键集分页 |

这一批没有做的：候选取值“上传过它的企业数、占比、建议”、待归一队列、归一回补批次的页面（要等 M2 和 T-M1-05）；页面本身。

### 错误码（x7xx 子段）

在 `DimensionErrorCode` 里，用了 x7xx 子段后两位的 01 至 29 这一段，有测试检查不和别的子段撞号、每个编号都登记在这里：

| 编号 | HTTP 状态 | 含义 |
|---|---|---|
| 2701 | 400 | 变更的内容不对（写法、数值、长度、依据；提示里说明是哪一条） |
| 3701 | 404 | 这个品名没有这个统计维度 |
| 3702 | 404 | 标准规格或标准取值不存在 |
| 3703 | 409 | 已经有相同写法的标准规格或标准取值 |
| 3704 | 409 | 这个维度的取值不在标准规格清单或标准取值表里维护 |
| 3705 | 409 | 取值现在的状态不能这样改 |
| 3706 | 409 | 规格在合并组里，先调整合并组 |
| 3707 | 409 | 这种写法已经登记过，或者和一个标准写法相同 |
| 3708 | 404 | 别名不存在 |
| 3709 | 404 | 对照表里没有这个公称口径 |
| 3710 | 409 | 这个外径或叫法已经在对照表里 |
| 3711 | 409 | 标准外径不能改，也不能去掉 |
| 3712 | 409 | 外径在容差内和别的公称口径冲突 |
| 3713 | 404 | 对照表里没有这一行 |
| 3714 | 409 | 规格合并组不符合规则 |
| 3715 | 404 | 规格合并组不存在 |
| 3716 | 409 | 这个维度不能这样分段 |
| 3717 | 409 | 分段不符合规则 |
| 3718 | 409 | 只有型材模板的品名有理论重量表 |
| 3719 | 409 | 数据已经被别的变更改过，请重新校验 |
| 3720 | 409 | 和现在的内容一样，没有需要生效的变化 |

品名不存在用品类树的 3622。页面接口现在只会返回 3622（品名标识不是数字也按它）和通用的 2002、2003；其余的是变更流程调 `check`、`apply` 时拿到的。没有新的配置项、环境变量、端口、权限点、参数、通知、审计操作类型、第三方库、表级授权。

### 查询走不走索引

表很小（上线时 256 个取值、61 行对照表）。`DimensionPlanIT` 在和正式表结构相同的临时表上灌了远大于它的数据（标准取值 12256 行、别名 3000 行、分段版本 1220 行、段 7256 行、段的成员 6047 行、理论重量 4513 行、对照表 661 行、合并组成员 906 行、变更日志 3000 行），逐条看执行计划、量耗时，一次的完整输出存在 `docs/dev/acceptance/T-M1-02/plan.txt`。

- **走索引的 23 条**：按标识、按品名、按写法取标准取值和别名，取一个品名的维度定义、一个模板的披露路径，取分段、段和成员，取理论重量，变更日志翻页和取要回补的；都是点查或范围扫描，扫描行数等于返回行数（走二级索引再回表的两边都算）。
- **要回补的变更日志**用提示指明了索引 `idx_md_dim_change_log_history`：不指明时优化器沿主键往后扫、边扫边筛，取 100 条扫了 992 行和 1499 行，日志越多、要回补的越稀扫得越多；指明以后是 200 行。
- **整张读出来的 3 条**（全部维度定义、全部披露路径、整张对照表）和**一族的全部合并组 2 条**：本来就是要读一遍，写成主键上的范围（`TableRangeScan`），扫描行数等于表（或这一族）的行数。

一次量到的耗时（p50 / p95，毫秒；共用的开发机器，只能当量级看）：一个品名的维度一次读出来（方矩管、焊管、H 型钢）11.1 至 13.3 / 13.6 至 22.2；已经取出来的品名上归一一行（不读库）0.1 / 0.8；页面的模板 3.8 / 4.2、归一规则 6.2 / 7.3、试一试 10.6 / 11.3、变更日志一页 1.7 / 2.6；取 500 条要回补的日志 4.0 / 4.8；生效一次新增标准规格 12.9 / 14.7、登记别名 11.5 / 13.8、调整合并组 15.6 / 16.8。

### 测试

- 单元测试在 `sdp-masterdata`（`com.sdp.masterdata.dimension`）：`SpecKeysTest`（写法统一、分段）、`DimensionRulesTest`（每条规则）、`DimensionErrorCodeTest`。
- 集成测试在 `sdp-masterdata` 的 `com.sdp.masterdata.dimension.persistence.biz`，连真的 TiDB，用照迁移脚本建的临时表（`it_dim_` 开头，带着 `V118` 的初始数据，跑完删掉），品名和模板读品类树的正式表（只读）：`DimensionDirectoryIT`（初始数据自检、和原型逐行对照的 90 条归一用例、查询入口、页面查询）、`DimensionChangeServiceIT`（十三种改动的生效、被拒绝、留痕、事件、冲突、事务回滚、容差调小不移出）、`DimensionPlanIT`（执行计划和耗时）。
- `sdp-biz-api` 的 `DimensionApiTest` 把应用真的起起来走 HTTP：没有登录、没有权限、只读角色、可操作角色；五个接口返回的内容和初始数据对得上；经 `DimensionChangeService` 在正式表上登记再去掉一个别名（写法以“集成测试N线”开头，只对测试企业 9590101 生效，变更单号以 `IT-T-M1-02` 开头，每个用例前后清掉），看页面、变更日志、审计、事件、查询入口。契约一致性由 `BizApiContractTest` 管。
- 测试用的标识都在 N 线的 9590000 至 9592999 里。

## 材质、生产厂家与品牌

材质牌号和它的别名，生产厂家、品牌和品牌的别名、适用的大类、登记在哪家企业名下，以及“一个品牌在一个大类里是不是某个购买主体的本厂品牌”（T-M1-03，US-O12、MD-02、MD-31）。代码在 `sdp-masterdata` 的两个包里：`com.sdp.masterdata.material`（材质牌号与别名）和 `com.sdp.masterdata.mill`（生产厂家与品牌），访问数据库的在各自下面的 `persistence.biz`；运营后台的页面接口在 `sdp-biz-api` 的 `com.sdp.app.biz.material`（契约 `contracts/openapi/sdp-biz-api.yaml` 里 `Material`、`Mill` 开头的结构，4 个操作，都是查询）。

数据维度叫“生产厂家”，这份主数据叫“生产厂家与品牌”（需求 V0.13；以前叫“钢厂”“钢厂与品牌”）；包名 `mill`、表名 `md_mill`、接口字段 `millName` 这些标识符不改。

### 表

都在业务库 `sdp_biz`，迁移脚本 `deploy/migration/tidb/biz/V120` 至 `V127`（`V128`、`V129` 没有用），每一列的含义写在脚本的列注释里。都是小表（全平台几千到几万行），不分区。

| 表 | 内容 | 主键和唯一键、索引 |
|---|---|---|
| `md_material_grade` | 材质牌号：标准牌号、钢种（归并）、执行标准、国标美标日标欧标的对照牌号、状态 | 雪花标识；`grade_code` 唯一 |
| `md_material_alias` | 牌号的匹配词：标准牌号自己一行（`NAME`），每个别名一行（`ALIAS`）；原样和归一以后的写法 | 标识；`alias_norm` 唯一；`(grade_id, kind)` 索引 |
| `md_mill` | 生产厂家：标准名、所属集团 | 雪花标识；`name_norm` 唯一 |
| `md_brand` | 品牌：所属的生产厂家、名称、是不是标准值“无品牌”、登记在哪家企业名下和归属依据、没有关联的说明、状态 | 雪花标识；`(owner_enterprise_id, brand_id)`、`(mill_id, brand_id)` 索引 |
| `md_brand_category` | 品牌适用的大类（品类树的大类编码），一个大类一行 | 标识；`(category_code, brand_id)` 唯一；`brand_id` 索引 |
| `md_brand_alias` | 品牌的匹配词：每个适用的大类里，品牌名称一行、每个别名一行 | 标识；`(category_code, alias_norm)` 唯一；`(brand_id, kind)` 索引 |
| `md_material_change_log` | 这几样的变更日志：谁、什么时候、对哪个对象（牌号、生产厂家、品牌）、做了什么、影响、变更单号 | 雪花标识 |

为什么把标准名也放进词表：上报的写法要么是标准名、要么是别名，放在一张表里一次点查就能归到标准值，“一个写法只能归到一个标准值”也就由一个唯一键保证（两个变更同时抢一个词时兜底）。牌号的词全平台唯一；品牌的词按大类唯一，因为品牌的识别和别名匹配在大类内进行，不同大类的同名品牌互不相干（MD-31 第 3 点）。停用的牌号、品牌的词仍然占着。

品牌归属记的是货袋子的企业标识（PRD 05 的 `BRAND.owner_enterprise_id`“名下的厂家”），不建外键，这个模块也不读企业表。

### 初始数据：照原型抄的，没有经过主数据评审

- `V127`（每个环境都有）：23 个材质牌号、79 个别名（连同标准牌号自己共 102 个匹配词），品牌的标准值“无品牌”和它的 5 个别名（无、/、空、杂牌、散件），适用的大类是配套辅材。22 个牌号的钢种、别名、对照牌号取自原型页面 `docs/prototype/admin/master-category.html` 的脚本（原型标的是“近似对应”，“—”存成空）；还有 1 个（KTH330-08）只在原型的品名材质里出现，只有名字。品名与材质的兼容性规则（`V78`）用到的牌号这里都有。执行标准一列全部空着（原型没有给值）。
- `deploy/seed/tidb/30-mill-brand.sql`（只给测试环境）：原型里的 7 个生产厂家、8 个品牌。原型写明“企业名称均为虚构”，所以不放进迁移。原型里有 5 个品牌关联了购买主体，测试环境的种子企业里没有这些企业，种子里一律不关联。
- 两个脚本都由 `docs/dev/acceptance/T-M1-03/gen-seed.mjs` 从原型生成，脚本头逐部分写了出处。各行的标识是开发时定的固定小数字。

这些都是原型的示例，**没有对照国家标准和各国标准的原文核对过**。上线前牌号、别名、各标准的对照要由主数据负责人评审，定稿后走主数据变更流程改，不要改 `V127`。

“无品牌”照原型只适用于配套辅材：钢材大类的行里品牌填“无”现在归不到它（没有哪个钢材大类登记了这个词）。要让它在别的大类里也认得，用 `SaveBrandMatching` 给它加适用的大类。

### 规则

写法的规则在 `MaterialRules`、`MillRules` 里，是不碰数据库的纯函数，校验和生效用同一套；要查库才能判断的（重名、大类存在不存在、企业有没有资格）在两个变更服务里。没有写出处的是这一批自己定的口径。

| 规则 | 出处 |
|---|---|
| 写法怎么比（`MatchText.normalize`）：全角转半角、去掉所有空白、字母转小写，标点不动（`DX51D+Z`、`20#` 里的符号正是牌号之间的区别）。归一只用来比较和查找，显示的还是登记时的原样 | 和仓库名称的归一是同一个办法 |
| 标准牌号、生产厂家名称、品牌名称、别名：不能为空，不超过 64 个字符，不带控制字符；前后的空白去掉，中间连续的空白收成一个 | |
| 一个标准值最多 200 个别名；别名归一以后不能和自己的标准名相同，同一组里不能互相相同 | MD-02 只说“可以有多个” |
| 标准牌号全平台唯一，建好以后不改；一个写法（标准牌号或别名）只能归到一个牌号 | T-M1-01 的兼容性规则按标准牌号的文字存 |
| 牌号的状态只有启用、停用。停用的牌号上报的写法归不到它，它的词仍然占着；停用时不看它有没有被兼容性规则引用（已有的规则不动，再保存带着它的规则时按“牌号不存在”拦下） | |
| 生产厂家的标准名归一以后全平台唯一；可以改名、改所属集团；没有停用，也没有删除 | |
| 品牌必须挂在一个生产厂家名下（“无品牌”除外）；名称建好以后不改（要改名就新增品牌，把旧名登记成别名） | 原型的编辑表单 |
| 品牌至少一个适用的大类，最多 30 个，不重复；新加的大类要是品类树里有的（停用的、不在受理范围内的也行） | 原型的校验；MD-31 |
| 同一个大类里，品牌的名称和别名不能和别的品牌的名称、别名相同；不同大类里可以同名 | MD-31 第 3 点 |
| “无品牌”是标准值，全平台只有一个：不能再建一个，别的品牌的名称、别名不能是“无品牌”；它不能停用、不能关联企业、不写“没有关联的说明”，只能维护别名和适用的大类 | MD-31 第 5 点、原型 |
| 品牌关联到企业：品牌要是启用的；必须填归属依据（商标注册号或授权文件，不超过 200 个字）；企业要至少有一个有效的资格大类。不要求资格大类和品牌适用的大类有交集（没有交集的关联不会让任何品牌变成本厂品牌，而资格大类以后可能扩） | MD-31 第 2、4 点，原型的校验；后半句是自己定的 |
| 改关联到另一家企业是一次 `LinkBrand`（不用先解除）；解除关联可以写一句“没有关联的说明”（不超过 100 个字）；已经关联的品牌不写这个说明 | |
| 企业后来失去资格，关联不自动解除；从那时起它名下的品牌都不再算本厂品牌 | 本厂品牌只在资格大类内识别 |

**本厂品牌**（`MillRules.ownBrand`，MD-31、UP-24、UP-115）。一个品牌在一个大类里是一个购买主体的本厂品牌，要同时满足四条：品牌是启用的，而且不是“无品牌”；品牌登记在这个购买主体的某一家成员企业名下（含归并的关联企业，由调用方把成员企业都给进来）；这个大类在品牌适用的大类里；这个大类在这些企业现在有效的资格大类里。有一条不满足就不是，按“其他品牌”看。这里只回答“是不是”，披露什么、怎么合并“其他品牌”不在这里。

### 改动怎么生效：没有直接改的接口

和品类树一样（见“品类树、品名与计量”）：PG-O07 规定主数据的编辑统一走“草稿、影响评估、提交、另一人复核、到生效日期生效”（MD-29，SM-25），那是主数据变更流程（T-M1-05）的事，所以这一批**没有做改数据的 HTTP 接口，也不要加**。品牌和企业的关联更是这样：关联错了，一家厂家会把别家的品牌看成本厂品牌，是披露事故（MD-31 第 4 点：变更须双人复核）。

留给变更流程的是模块内的入口，两个服务各有一对：

| 服务 | 方法 | 改动的种类 |
|---|---|---|
| `MaterialChangeService` | `check(MaterialChange)`、`apply(MaterialChange, MaterialChangeContext)` | `CreateGrade`（连同别名）、`UpdateGrade`（钢种、执行标准、对照牌号、启停）、`SaveGradeAliases`（整个换掉） |
| `MillChangeService` | `check(MillChange)`、`apply(MillChange, MaterialChangeContext)` | `CreateMill`、`UpdateMill`、`CreateBrand`（连同适用的大类和别名）、`SaveBrandMatching`（适用的大类和别名整个换掉）、`UpdateBrand`（启停、没有关联的说明）、`LinkBrand`、`UnlinkBrand` |

`check` 按现在的数据把规则走一遍，不合规则就抛带 `MaterialErrorCode` 的异常，不改任何东西。`apply` 重新把规则走一遍，在一个业务库事务里改数据、写变更日志，外面包着审计，提交以后发领域事件，返回涉及的标识。`MaterialChangeContext` 是“这次变更凭什么生效”：变更单号、提交人的标识和姓名、变更原因、影响评估的结论；单号记进变更日志的 `change_ref` 和审计的关联单号。草稿、待复核、待生效这些状态存在变更流程自己的表里，这里的表里只有已经生效的内容。

同时进行的两个变更：牌号、生产厂家、品牌每一行有 `row_version`，带着读出来时的版本号改（只改别名、适用的大类也会加 1），后到的改不到行；两个变更抢同一个词、同一个名称由唯一键兜底。都报 3733，整个事务回滚。

### 留痕和事件

- **审计**：每次生效一条操作审计，操作类型 `MASTER_DATA_CHANGE`。对象类型 `MATERIAL_GRADE`（牌号标识）、`MILL`（生产厂家标识）、`MILL_BRAND`（品牌标识）；带变更原因和变更单号；前后值是牌号、名称、别名、适用的大类、归属这些平台自己定的配置，照原样记（没有值的一项审计组件记成“（空）”）。关联、解除关联、启停一个已经关联的品牌时，审计上带被操作的企业（`targetEnterprise`）。先留痕再动手：审计写不进去就不生效。操作主体是登录的人；到生效日期由定时任务执行时，调用方要用 `AuditActors.runAs(AuditActor.system("任务名"), …)` 指明。在动手之前就被规则拒绝的不留痕。
- **变更日志**：同一个事务里往 `md_material_change_log` 写，给页面看。
- **领域事件**：`MaterialEvent.GradeChanged(gradeId, gradeCode, action)`；`MillEvent.MillChanged`、`BrandChanged(brandId, categoryCodes, action)`、`BrandOwnerChanged(brandId, fromEnterpriseId, toEnterpriseId)`。在事务提交以后经 `ApplicationEventPublisher` 发出（进程内，不保证送达）。现在只有 `MaterialEventLogger` 在听，只写日志。
- **通知**：这一批没有直接发的通知。PRD 08 第 8 节里和这几样有关的只有“主数据变更待复核”一类，属于主数据变更流程（T-M1-05）；品牌归属变了以后上游看到的范围跟着变，要不要告知、怎么告知是披露那一边的事（听 `BrandOwnerChanged`）。

### 给后面的任务用的查询入口

配置了业务库的应用里自动有 `MaterialDictionary`、`BrandDictionary`（`SdpMaterialAutoConfiguration`），直接注入。每次调用都查库，不带缓存（缓存是 T-M1-06 的事，失效听上面的事件）。

| 要做的事 | 方法 |
|---|---|
| 上报的材质写法归到标准牌号 | `MaterialDictionary.resolve(reported)`；一批一起归用 `resolveAll(reported)`（一次最多 1000 个，结果里只有归得到的）。停用的牌号归不到 |
| 按标准牌号取一个牌号 | `MaterialDictionary.findByCode(gradeCode)` |
| 上报的生产厂家或品牌写法，在一个大类里归到品牌 | `BrandDictionary.resolve(categoryCode, reported)`、`resolveAll(categoryCode, reported)`：`BrandMatch(brandId, brandName, millId, millName, noBrand)`。停用的品牌归不到；`noBrand` 是不是归到了“无品牌” |
| 一个品牌在一个大类里是不是本厂品牌 | `BrandDictionary.isOwnBrand(enterpriseIds, brandId, categoryCode)`（只有一家企业时有个少一层集合的写法） |
| 一个购买主体在一个大类里的全部本厂品牌 | `BrandDictionary.ownBrandIds(enterpriseIds, categoryCode)`：按企业走索引取它们名下的品牌再筛，没有的返回空集合 |
| 取一个品牌，或者翻页看全部 | `BrandDictionary.find(brandId)`、`page(categoryCode, cursor, pageSize)` |
| 只要品牌叫什么、启用没有 | `BrandNameQueries.find(brandIds)`、`page(cursor, pageSize)`：只读 `md_brand` 一张表，给数据库账号只对这一张表有只读权限的应用用（下游业务服务的画像） |

和相邻任务怎么接：

- **品类树（T-M1-01）**：`DefaultMaterialDictionary` 同时是品类树要的 `MaterialGradeLookup`。有了它，保存兼容性规则（`SaveCompatRules`）时会核对牌号，材质字典里没有的、停用的牌号过不了校验。
- **厂家资格（T-M1-08）**：“一家企业现在有效的资格大类”经 `QualifiedCategoryLookup` 问。主数据模块不能依赖企业模块，所以模块里默认登记的是一个空的内存实现（`InMemoryQualifiedCategoryLookup`）：谁都没有资格大类，品牌关联不上企业，也没有任何本厂品牌。`sdp-biz-api` 里已经接上了厂家资格认证（`com.sdp.app.biz.material.MaterialLookupConfiguration` 登记 `QualificationScopeCategoryLookup`，问 `QualificationScopeQueries.ownCategoriesOf`，只算这家企业自己的资格，每次现查）；配置项 `sdp.masterdata.mill.qualification-source` 配成 `memory` 时退回内存实现，只给测试用（`MaterialApiTest` 这样配）。别的应用要判断本厂品牌时照这个样子再接一次，并给它的账号加厂家资格表的只读授权。
- **企业档案**：品牌列表里归属企业的名称经 `BrandOwnerNameLookup` 问（`namesOf(enterpriseIds)`）。`sdp-biz-api` 里已经接到企业档案上（同一个配置类，问 `EnterpriseProfileService.namesOf`，按主键分批取）；应用里没有登记这个组件时名称一律是 `null`。
- **主数据变更流程（T-M1-05）**：见上一节。品牌列表里的“版本”现在是 `null`，等变更流程有了版本再给。
- **字典接口与缓存（T-M1-06）**：从两个字典读；缓存失效听 `MaterialEvent`、`MillEvent`。
- **上传校验、映射、披露**：材质、品牌归不到标准值时进不进待映射队列、非钢材品牌缺失时填“无品牌”（DQ-27）、“其他品牌”怎么合并（D-08），都是用的地方的事，这里只管字典。

管理用的组件（`MaterialAdminService`、`MillAdminService`、`MaterialChangeService`、`MillChangeService`）不自动装配，哪个应用要用就 `@Import(MaterialAdminConfiguration.class)`，现在只有 `sdp-biz-api` 引入。

**表级授权。** 现在读写这几张表的只有 `sdp-biz-api`（账号 `sdp_biz`，对业务库整库可读写），这一批没有加授权。别的应用（上传、上游查询）要用这两个字典时，要在 `deploy/init/tidb/90-table-grants.sql` 里给它的账号加用得到的表的只读授权：归写法要 `md_material_grade`、`md_material_alias`、`md_mill`、`md_brand`、`md_brand_alias`，判断本厂品牌还要 `md_brand_category`。没有授权时组件照样装配出来，调用时报数据库没有权限。

### 页面接口

都要 `Feature.OP_MASTER_DATA` 的只读权限：运营专员、主数据管理员、超级管理员能看，其余角色和别的端的人没有权限。列表都是键集分页，一页默认 20 条、最多 100 条。

| 接口 | 内容 |
|---|---|
| `GET /api/biz/admin/material-grades` | 全部牌号，带别名，按牌号标识从小到大 |
| `GET /api/biz/admin/category-products/{productId}/material-grades` | 一个品名用到的牌号（它的兼容性规则里出现的、材质字典里有的），带别名。页面上品名详情的“材质（牌号）与别名库”页签用 |
| `GET /api/biz/admin/mill-brands` | 品牌列表，带所属的生产厂家、别名、适用的大类、归属；可以按大类编码筛 |
| `GET /api/biz/admin/material-change-logs` | 牌号、生产厂家、品牌的变更日志，从新到旧 |

品牌列表里现在一律给 `null` 的一项：版本（`version`，等主数据变更流程）。归属企业的名称（`ownerName`）取企业档案里的名称，企业档案里没有这家企业时是 `null`。

### 错误码（x7xx 子段）

在 `MaterialErrorCode` 里，用了 x7xx 子段后两位的 30 至 49 这一段，有测试检查不和别的子段撞号、每个编号都登记在这里：

| 编号 | HTTP 状态 | 含义 |
|---|---|---|
| 2730 | 400 | 变更的内容不对（牌号、名称、别名的写法，别名重复，没有适用的大类，没有归属依据；提示里说明是哪一条） |
| 3730 | 404 | 材质牌号不存在 |
| 3731 | 409 | 这个牌号已经登记过了（和已有的标准牌号或别名是同一个写法） |
| 3732 | 409 | 这个别名已经登记在别的牌号下 |
| 3733 | 409 | 数据已经被别的变更改过，请重新校验 |
| 3734 | 409 | 和现在的内容一样，没有需要生效的变化 |
| 3735 | 404 | 生产厂家不存在 |
| 3736 | 409 | 已经有同名的生产厂家 |
| 3737 | 404 | 品牌不存在 |
| 3738 | 409 | 同一个大类里已经有相同的品牌名称或别名 |
| 3739 | 409 | 品牌适用的大类不存在 |
| 3740 | 409 | 标准值“无品牌”不能这样改 |
| 3741 | 409 | 只能关联到已经取得厂家资格的企业 |
| 3742 | 409 | 品牌已经停用（要先启用再关联） |

页面接口现在不会返回其中任何一个（品名不存在用的是品类树的 3622）；它们是变更流程调 `check`、`apply` 时拿到的。没有新的配置项、环境变量、端口、权限点、参数、通知事件、审计操作类型、第三方库、表级授权。

### 查询走不走索引

上线时牌号 23 个、品牌几个到几十个。`MaterialPlanIT`、`MillPlanIT` 在和正式表结构相同的临时表上灌了远大于它的数据（牌号 2023 行、牌号的词 8102 行、变更日志 2000 行；生产厂家 507 行、品牌 2009 行、适用的大类 4013 行、品牌的词 12043 行；每个测试写进共用环境的不超过 2 万行，**只在这个规模上看过**），逐条看执行计划、量耗时，一次的完整输出存在 `docs/dev/acceptance/T-M1-03/plan.txt`。

- 30 条查询都走索引：按标识、按标准牌号、按写法是点查（`Point_Get`、`Batch_Point_Get`）；一个牌号或品牌的词、一个品牌适用的大类、一家企业名下的品牌、一个大类的品牌翻页是索引范围扫描；牌号、品牌、变更日志翻页是主键上的范围扫描。扫描行数都等于返回行数（走二级索引再回表的两边都算，翻页多看一行）。没有整表读的查询。
- 表小的时候优化器按代价宁可扫全表，所以“一个牌号的词”“一个品牌的词”“一个品牌适用的大类”“一家企业名下的品牌”“一个大类的品牌翻页”这五条用提示指明了索引。

一次量到的耗时（p50 / p95，毫秒；共用的开发机器，只能当量级看）：一个写法归到牌号 1.9 / 2.3；100 个写法一起归 4.1 / 6.7；兼容性规则核对 20 个牌号 0.9 / 1.0；牌号列表一页 50 个 4.2 / 5.2；一个写法在大类里归到品牌 2.6 / 3.2；是不是本厂品牌 2.1 / 2.4；一个购买主体（3 家企业）在一个大类里的本厂品牌 3.2 / 3.6；品牌列表一页 50 个 8.6 / 11.4；生效一次保存牌号的别名 9.2 / 10.8、品牌关联到企业 9.0 / 11.7、保存品牌适用的大类和别名 29.6 / 42.2。

### 测试

- 单元测试在 `sdp-masterdata`：`MaterialRulesTest`、`MillRulesTest`（每条写法规则，本厂品牌四个条件逐个不满足）、`MaterialErrorCodeTest`、`MaterialSeedScriptTest`（两个初始数据脚本：别名归一以后不重复、脚本里写的归一结果和程序算的一样、兼容性规则用到的牌号都有、迁移里的品牌只有“无品牌”一个）。
- 集成测试在 `sdp-masterdata` 的两个 `persistence.biz` 包里，连真的 TiDB，用照迁移脚本建的临时表（`it_mat_` 开头，带着 `V127` 和种子的数据，跑完删掉）：`MaterialChangeServiceIT`（三种改动的生效、被拒绝、留痕、事件、版本号冲突、事务回滚，字典的归一和批量）、`MillChangeServiceIT`（七种改动，“无品牌”的保护，关联的条件）、`BrandDictionaryIT`（大类内匹配、本厂品牌、资格变化以后的结果、翻页）、`MaterialPlanIT`、`MillPlanIT`（执行计划和耗时）。
- `sdp-biz-api` 的 `MaterialApiTest` 把应用真的起起来走 HTTP：没有登录、没有权限、只读角色、可操作角色；四个接口返回的内容和初始数据、种子对得上；应用里的接线（材质字典回答品类树的牌号核对，资格大类默认是空的）；经两个变更服务在正式表上生效一次（牌号、生产厂家、品牌的名称和变更单号都以 `IT-T-M1-03` 开头，每个用例前后清掉），看页面、审计、事件、查询入口。契约一致性由 `BizApiContractTest` 自动比对。

## 上架、画像与经营大类

T-M1-11。下游企业选上架方式（实名、匿名带编号、只对指定厂家可见、不上架）、填写并确认企业画像、申报经营大类；运营审核上架、下架；平台按上传数据核对申报。代码在 `sdp-enterprise` 的 `com.sdp.enterprise.listing`（访问库的在它下面的 `persistence.biz`），自动配置是 `SdpListingStoreAutoConfiguration` 和 `SdpListingAutoConfiguration`。

企业自己的一半（`ListingService`）在每个配置了业务库的应用里都有，接口在 `sdp-downstream-api`；运营的一半（`ListingReviewService`、`AnonymousCodeService`、`DeclarationCheckService`、退出时自动下架的 `ListingExitListener`、规模档副本的同步）只在 `sdp-biz-api` 里登记。别的模块要读上架情况、画像、某个时刻生效的经营大类，注入 `ListingQueries`，不要直接查表。

### 表

都在 `sdp_biz`，迁移 V140 至 V147。

| 表 | 迁移 | 存什么 |
|---|---|---|
| `listing` | V140 | 一家企业一行：上架状态、现行的上架方式、申请的方式、现行和等待审核的画像版本号、审核和下架的情况。没有行就是“未上架” |
| `listing_target` | V141 | “只对指定厂家可见”的名单，主键（企业、购买主体）。名单整份替换时旧的标成不在名单里，不删行 |
| `listing_anonymous_code` | V142 | 匿名编号：一家企业在一个购买主体那里一个序号（一个字母加四位数字），同一个购买主体下面不重复。声明了 `-- sdp:big-table`（企业数 × 购买主体数），主键以企业标识开头 |
| `listing_profile_version` | V143 | 画像的每一版：所在地、品牌、两种规模档、上传覆盖范围、状态（等待审核、现行、已被取代、审核没过） |
| `listing_category_declaration` | V144 | 经营大类申报，带生效和失效时间。去掉的大类不删，失效时间写成下一个数据池调整周期的开始 |
| `listing_change_log` | V145 | 上架方式和画像的变更记录，只插入 |
| `listing_declaration_check` | V146 | 申报核对：一家对不上的企业一行，核对的结果和跟进的情况 |
| `listing_scale_band` | V147 | 规模档（非钢材）现行分界值的副本，只有一行。业务后台在分界值生效时抄写，下游业务服务读 |

表级授权（`deploy/init/tidb/90-table-grants.sql` 末尾 T-M1-11 一段）：`sdp_downstream` 对 `listing`、`listing_target`、`listing_profile_version`、`listing_category_declaration` 能查、插、改，对 `listing_change_log` 能查、插，对 `listing_scale_band` 只能查；另外对已有的 `enterprise_downstream_status`、`buyer`、`md_region` 只能查（申请上架要看企业是不是在退出、列出可以指定的厂家、列出省市）；对 `md_brand`、`buyer_member`、`mill_qualification`、`qualification_category` 只能查（“T-M1-11 交付项 2”一段：代理品牌的名称；大类重合提示要知道一个购买主体有哪些成员企业、它们的资格是不是已通过、登记了哪些大类）。品牌字典别的三张表、资格的申请、材料、审核记录，下游业务服务读不了（`DownstreamListingGrantsIT`）。都没有删除。匿名编号表、申报核对表不给下游业务服务：实名和编号的对应只在业务后台。

### 上架状态机（SM-05）

`ListingStateMachine`、`ListingTransition`。四个状态：未上架、待审核、已上架、已下架。

| 转换 | 从 → 到 | 谁 | 条件和副作用 |
|---|---|---|---|
| 申请上架 `APPLY` / 重新申请 `REAPPLY` | 未上架、已下架 → 待审核 | 企业管理员 | 准入已通过、企业没有在退出（3773、3783）；画像和名单一起提交；通知运营“有待审核事项” |
| 通过 `APPROVE` | 待审核 → 已上架 | 运营 | 画像生效、大类申报生效、给每个有效的购买主体生成匿名编号；通知企业 |
| 不通过 `REJECT` | 待审核 → 未上架 | 运营 | 要写原因（3782）；通知企业 |
| 变更 `CHANGE` | 已上架 → 已上架 | 企业管理员 | 换上架方式、改名单、改画像，立即生效，不用再审 |
| 下架 `DELIST` | 已上架 → 已下架 | 企业（改为不上架）、运营（要写原因）、系统（企业退出板块） | 记下是哪一种；以后可以重新申请 |

状态不允许是 3771，被别的操作抢先改了是 3772（带状态和版本号的条件更新）。每一次转换都留审计（`LISTING_CHANGE`、`LISTING_REVIEW`）并写变更记录。

### 画像和经营大类的规则

`ListingRules`。所在地要选到启用的地级；经营大类要是启用并在受理范围内的，正好标一个主营；申报了钢材要选钢材规模档（年销量五档），申报了非钢材要选非钢材规模档（年销售额，分界值是参数中心的规则型变更“规模档（非钢材）”，默认四档）；代理品牌可以不填。去掉一个大类，它到下一个数据池调整周期开始时才失效（`PoolCycleCalendar`，现在按参数“池变更频率”自己算，数据池做出来以后换成它的日历）。

别的模块的东西经小接口进来，应用里没有登记实现时用模块自带的默认：

| 接口 | 问什么 | 现在的实现 |
|---|---|---|
| `AcceptedCategoryLookup`（准入那边的） | 大类存不存在、受不受理 | 两个应用都接了品类树 |
| `ListingRegionLookup` | 省、市 | 两个应用各一个 `RegionDirectoryListingLookup`，接行政区划字典；配置项 `sdp.enterprise.listing.region-source=prototype` 时退回模块自带的固定清单（只给测试和演示用） |
| `ListingBrandLookup` | 品牌 | 两个应用各一个 `BrandNameListingLookup`，接品牌字典（`BrandNameQueries`，只读 `md_brand` 一张表）；配置项 `sdp.enterprise.listing.brand-source=none` 时不接，可选项是空的 |
| `PriceUploadLookup` | 企业提供不提供价格数据 | 没有实现，画像里不显示这一项（上传设置还没有做，等 T-M2-03） |
| `TargetOverlapLookup` | 厂家的资格大类和企业的经营大类有没有重合 | `sdp-downstream-api` 里的 `QualificationTargetOverlapLookup`，接厂家资格（`QualificationScopeQueries.categoryCodesOfBuyers`）；配置项 `sdp.enterprise.listing.overlap-source=none` 时不接，不提示。业务后台没有“可以指定的厂家”这个接口，不接 |

代理品牌：品牌的编码就是品牌字典里品牌标识的十进制写法（例如 `730001`）。可选项是字典里启用的品牌，按品牌标识排，最多列 5000 个（超了记一条告警）；标准值“无品牌”不是可以代理的品牌，不在可选项里，提交时选它和选一个不存在的编码一样报 3781；停用的品牌新提交时不能选，已经选了它的画像照样显示名称。

大类重合提示：`listListingTargetOptions` 的每一行带 `categoryOverlap`——这个购买主体现在有效的资格大类（集团取各成员的并集，和上游看得到的范围是同一个口径）和本企业等待审核的画像（没有等待审核的就是现行的）里申报的经营大类有没有相同的。企业还没有画像时不带这个字段。只回答有没有，不把厂家的资格大类、资格状态、集团成员交给下游；购买主体现在没有有效资格的答没有。一页 N 个购买主体要查 2N 次成员（走主键和索引的点查）加两条整批的查询。

### 匿名编号

完整的编号是“大区·主营大类简称·序号”，例如“华东·建材·K4821”。存的只有序号；大区由所在省份算（`ListingAreas`，主数据里没有大区这一层），大类简称由看的那一方按自己的资格范围定。企业自己只看得到打码以后的样子（`华东·建材·*****`）；实名和序号的对应只有运营能看（`listAdminListingAnonymousCodes`，每看一次留一条 `DATA_QUERY` 审计）。上游的页面要显示编号时调 `AnonymousCodeService.codeOf(企业, 购买主体)`。

审核通过时给当时每个有效的购买主体各生成一个。以后才成为有效的购买主体，在它成为有效的那一刻给已上架的企业补上，已有的编号不动：

- 购买主体那边留了回调点 `com.sdp.enterprise.buyer.BuyerActivationListener`，由 `BuyerActivations` 在那次改动的事务提交以后调用（回滚了不调）。“成为有效”只有两个时刻：企业第一次取得上游身份（运营开通，或者厂家资格复核通过）、新建出来的购买主体一建就是有效的（`EnterpriseProfileService`）；解除一条已生效的归并以后，被归并企业自己的购买主体从“已归并”恢复（`BuyerService.removeAffiliate`）。归并生效、撤回待复核的登记、建出来就是“已归并”的都不算。
- 上架这边的订阅方是 `ListingBuyerActivationListener`（只在业务后台登记），在自己的事务里调 `AnonymousCodeService.backfillForBuyer(购买主体)`。订阅方出错只记日志、不重发，也不影响那次改动。
- 兜底：种子脚本、造数工具直接往表里写的购买主体不经过回调；回调没做成、或者企业审核通过和购买主体生效刚好同时发生互相没看到的，读的时候 `codeOf` 发现没有会当场补一个（前提是企业上架过、购买主体有效）。

### 申报核对

`DeclarationCheckRules`、`DeclarationCheckService`。连续若干个月（参数 `OTHER_DECLARATION_CHECK_MONTHS`）上传了没有申报的大类而且占比达到阈值（`OTHER_DECLARATION_CHECK_SHARE_PERCENT`），或者申报了的大类连续没有数据，这家企业进核对清单。运营可以提醒（站内信、短信经通知组件发“经营大类申报与上传数据不符”，电话回访只记一笔）、记录企业的说明；平台不代企业改申报。

核对的入口是 `DeclarationCheckService.check(企业, 各月的大类分布)`，各月的分布要由算上传数据的那一方给——**现在还没有地方调它**（明细数据的加工在 M2），所以正式环境里清单是空的。

### 页面接口

| 应用 | 接口 | 权限 |
|---|---|---|
| `sdp-downstream-api` | `/api/downstream/listing` 下面 8 个：看本企业的上架情况、可选项、省市、可以指定的厂家、申请上架、换上架方式、改画像、变更记录 | “上架方式、企业画像、经营大类”：企业管理员能改，数据管理员只能看 |
| `sdp-biz-api` | `/api/biz/admin/listings` 下面 6 个：列表、详情、审核、下架、变更记录、匿名编号对应关系 | “企业管理、名录管理”：运营专员、超级管理员 |
| `sdp-biz-api` | `/api/biz/admin/declaration-checks` 下面 3 个：清单、提醒、记录说明 | “非钢材下游管理”：看要查看权限，提醒、记录说明要操作权限 |

企业一律取登录态，请求里没有企业标识。

### 错误码

`ListingErrorCode`，3770 至 3787：3770 没有上架记录、3771 状态不允许、3772 被别的操作抢先、3773 准入没通过、3774 上架方式不对、3775 名单不对、3776 没有勾选确认、3777 大类不对、3778 主营不对、3779 规模档不对、3780 所在地不对、3781 品牌不对、3782 没有写原因、3783 企业在退出、3784 没有核对结果、3785 核对结果被抢先改了、3786 没有写说明、3787 已经结束跟进。

### 测试

- 单元测试：状态机对照 PRD（`ListingStateMachineTest`）、内容规则、申报核对的判断、匿名编号、数据池周期、规模档、错误码、通知。
- 集成测试连真的 TiDB，用和正式表结构相同的临时表（`it_lst_` 开头，照迁移脚本建，跑完删掉）：`ListingServiceIT`、`ListingReviewIT`、`DeclarationCheckServiceIT`。`ListingBuyerActivationIT`（临时表 `it_cls_act_` 开头）用真的企业档案服务和购买主体服务走“取得上游身份”“解除归并”，看后来才有效的购买主体那里已上架的企业补上了编号、已有的编号不变、回滚不补、订阅方出错不影响改动。
- `sdp-downstream-api` 的 `DownstreamListingApiTest` 走真的 HTTP、用应用自己的数据库账号。替身登录的账号固定在种子企业 9200011 上，所以它往正式表里写的是这家企业的准入申请（标识 9525000011）和上架各表的行，每个测试开头和全部结束时删干净。代理品牌那一条往品牌字典里写一个停用的品牌（9600401），大类重合提示那一条读种子企业的资格（先照种子脚本补缺的行），并给种子的购买主体 9300002 临时挂一家有资格的关联企业（9600421 起的四个标识），都是测试里写、测试里删。`DownstreamListingGrantsIT` 核对下游业务服务的账号在品牌、归并关系、厂家资格这几组表上只有四条只读授权。
- `sdp-biz-api` 的 `AdminListingApiTest` 走真的 HTTP，往正式表里写三家企业（9525901 至 9525903，名称以“接口测试上架”开头），跑完删掉。运营看画像时代理品牌带品牌字典里的名称也在这里看。“后来才有效的购买主体”那一条让厂家 9600311 取得上游身份（档案、购买主体、别人在它那里的编号跑完删掉），看应用里回调真的接上了。
- **性能自检** `ListingQueryPlanIT`：在临时表上造 2000 家企业约 1.6 万行，看每一条查询的执行计划和用时，结果写到 `sdp-enterprise/target/listing-perf-report.txt`，交付时的那一份存在 `docs/dev/acceptance/T-M1-11/listing-perf-report.txt`。

## 厂家资格认证

T-M1-08。厂家申请资格、交证明材料、运营初审和另一人复核、补充、到期复核、暂停、恢复、撤销；没有有效资格的厂家只能用资格认证和演示看板；可见范围等于有效资格大类，集团取并集。代码在 `sdp-enterprise` 的 `com.sdp.enterprise.qualification`（访问库的在它下面的 `persistence.biz`），自动配置是 `SdpQualificationAutoConfiguration` 和 `SdpQualificationStoreAutoConfiguration`。接口在两个应用里：厂家的在 `sdp-upstream-api` 的 `UpstreamQualificationController`（`com.sdp.app.upstream.qualification`），运营的在 `sdp-biz-api` 的 `AdminQualificationController`（`com.sdp.app.biz.qualification`）。

`sdp-upstream-api` 为了这几个接口引入了 `sdp-enterprise`。企业模块的自动配置是整个带进来的，这个应用的数据库账号只对资格的九张表、品类树的五张表有权限，购买主体和集团归并关系两张表只读，别的服务没有接口用；带定时任务的状态事件补发在这个应用的 `application.yml` 里关掉了。

### 表

迁移脚本 V130 至 V139，九张表，都在 `sdp_biz`。

| 表 | 放什么 |
|---|---|
| `mill_qualification` | 一家企业一份资格：状态、有效期、暂停撤销的原因、登记的关联企业、待确认的撤销（`revoke_` 五列）。没有行就是未申请 |
| `qualification_application` | 一份申请：首次申请（`FIRST`，含驳回、撤销以后重新申请）或到期复核（`RENEWAL`）；审核人、结论、拟定的有效期至 |
| `qualification_application_category` | 申请里申报的大类、自产品名，初审的结论和核实的品名 |
| `qualification_application_brand` | 申报的品牌和适用的大类、初审的关联结论、现在是不是登记在这家名下 |
| `qualification_material` | 厂家上传的一份证明材料（文件在对象存储里，这里是对象键和文件信息） |
| `qualification_application_material` | 一份申请用了哪些材料、各对应清单的哪一项、核对的结论 |
| `qualification_category` | 登记着的资格大类和自产品名、有效期。可见范围查的就是它 |
| `qualification_review` | 审核与变更记录，只增不改 |
| `qualification_material_item` | 材料清单的配置。初始 8 项照原型抄的（N-71 待确认） |

### 状态机

资格的状态严格按 PRD 04 的 SM-01，九个：未申请、待初审、待补充、待复核、已驳回、已通过、已暂停、已到期、已撤销。转换表写在 `QualificationStateMachine` 里，每一条的起点、终点、谁能做都对着 PRD 原文有单元测试；不在表里的转换一律报 3753。

- 复核人不能是初审人（3763）。没有接通用的复核流程（那一套管的是“内容到时间生效”），模块里自己强制。
- 初审通过要逐项填：四项审核要点都满足、每份材料核对相符、每个申报的大类有结论并且至少登记一个、至少关联一个品牌、有效期至晚于今天；不满足报 3762 并列出还差什么。初审、复核的三种结论都要写依据（3761）。
- 复核通过在同一个事务里：登记大类和品牌、写有效期、给企业建上游的企业档案和购买主体（`EnterpriseProfileService.ensureIdentityInTransaction`）。
- 到期复核是另一份申请（`RENEWAL`），审的过程中资格的状态不变；通过以后换成新的有效期，已到期的回到已通过。
- 撤销要两个人：一人提出（记在资格行上，状态不变），另一人确认才改成已撤销；不同意就把提议清掉。提出的人自己确认报 3763。
- 到期由 `QualificationExpiryJob` 做：到期前 60、30、7 天各提醒一次，过了有效期至改成已到期。任务没来得及改的，查询时也按已到期算。

### 没有资格时只开放什么

`sdp-upstream-api` 里的 `QualificationGateInterceptor` 对 `com.sdp.app.upstream` 包（含子包）下的每个接口默认拦：登录的是上游一侧的人、他的企业现在没有有效资格（不是已通过，或者过了有效期至），就报 3750（403）。不拦的接口在类或方法上标 `@QualificationExempt`——现在只有资格认证的四个接口。**以后在这个应用里加接口：默认就要有资格才能用；演示看板这一类没有资格也能用的，标 `@QualificationExempt`。** 只看本企业自己的资格，集团里别的成员有资格不算。

### 可见范围：QualificationScopeQueries

别的模块要知道一家厂家能看哪些大类，注入 `QualificationScopeQueries`：

| 方法 | 给什么 |
|---|---|
| `statusOf(enterpriseId)` | 这家企业自己的资格状态 |
| `qualified(enterpriseId)` | 这家企业自己现在有没有有效资格 |
| `ownCategoriesOf(enterpriseId)` | 这家企业自己有效的资格大类 |
| `categoriesOfEnterprise(enterpriseId)`、`categoryCodesOfEnterprise(enterpriseId)` | 这家企业的可见大类：所在购买主体各成员有效资格大类的并集 |
| `categoriesOfBuyer(buyerId)` | 一个购买主体各成员的并集 |
| `categoryCodesOfBuyers(buyerIds)` | 一批购买主体各自的并集，只给大类编码；成员逐个查，资格和大类整批查。没有这个购买主体的不在结果里 |
| `enterprisesQualifiedFor(categoryCode)`、`enterprisesQualifiedFor(categoryCode, cursor, batch)` | 按大类反查：现在在这个大类上有有效资格的企业（只看企业自己的资格，不按集团展开）。带游标的一次看 `batch` 份已通过的资格（1 到 200，新的在前），一批里可能一家都没有，`nextCursor` 为空才是看完了；不带游标的翻到底。走 `mill_qualification` 的“状态、标识”索引和资格大类表的主键，没有另加索引——已通过的资格到了几万份、又要频繁反查时再给资格大类表加“大类、企业”的索引 |

有效是指资格已通过并且今天在大类的有效期内。这些方法不查权限：企业标识取登录态，不接受前端传入。谁是成员问 `QualificationGroupLookup`：默认按购买主体和已生效的集团归并查（`BuyerGroupLookup`，待复核、已解除的归并不算），`sdp-upstream-api`、`sdp-biz-api` 用的都是这个默认实现——上游查询服务的数据库账号为此对 `buyer`、`buyer_member` 两张表有只读权限。读出来的成员只用来定“算哪几家的资格大类”，不出现在接口的返回里。资格前置（`qualified`）不取并集：企业自己没有有效资格，集团里别的成员有也进不来。

大类和品名从哪里来问 `QualificationCategoryLookup`。两个应用里默认接品类树（`CategoryDirectory`，长尾归并的品名不算）；`sdp.enterprise.qualification.category-source=prototype` 时用模块里照原型写的内存清单。

### 会话里的资格状态

`sdp-biz-api` 的会话接口给上游的人带 `qualStatus`、`hasSteelQual`，默认读资格表（`QualificationUpstreamContextProvider`，`sdp.biz.session.qualification-source=qualification`）：状态是 `QualificationScopeQueries.statusOf`，“有没有钢材资格”只看现在有效的资格大类。配成 `provisional` 时还是原来的临时替身（身份替身按种子企业给的固定值），只留给测试用（`SessionQualificationSourceTest`）。价格闸口不归资格管，两种配法下都还是问临时替身。

### 复核通过时把品牌关联到品牌字典

资格这边登记的自有品牌（`qualification_application_brand` 的“已登记”）和品牌字典（`md_brand` 的归属企业）是两份数据；披露时判断“本厂品牌”看的是品牌字典。复核通过时把两边对上（PRD 04 SM-01“另一人复核通过”的动作“品牌关联到购买主体”，OQ-130〔开发设计，暂定口径〕）：

- 企业模块：`QualificationReviewService.secondReview` 结论是通过（首次申请、到期复核都算）时，在那次复核的事务提交以后发领域事件 `QualificationApproved`（企业、申请编号、登记的大类、登记的品牌），经 Spring 的事件发布；在复核人的请求线程里同步发。订阅方出错只记日志，复核已经生效，不重发。
- `sdp-biz-api`：`QualificationBrandLinker` 订阅这个事件，逐个品牌到品牌字典里找同名的品牌，只做**第一次**关联——字典里的同名品牌现在没有登记在任何企业名下时，调 `MillChangeService.apply(LinkBrand)` 直接生效，不另开主数据变更单。归属依据写“厂家资格申请 某某 复核通过，归属证明：商标注册证”，关联单号是申请编号，提交人是复核的人；主数据那边照常写变更日志、留 `MASTER_DATA_CHANGE` 审计、发 `BrandOwnerChanged` 事件。
- 不关联的几种情况（只记日志，要关联的另走主数据变更流程）：字典里没有同名的启用的品牌（同名指品牌**名称**归一以后相同，只是别名相同不算）；同名品牌适用的大类和企业现在有效的资格大类没有重合（OQ-131）；同名品牌已经登记在别的企业名下；有不止一个符合条件的同名品牌。关联没做成（主数据的规则没过、并发改动）也只记日志。
- 运营看得到：资格详情、申请详情里现在登记着的品牌带 `dictionaryLink`（契约 `QualificationBrandDictionaryLink`）：`LINKED` 已关联、`UNLINKED` 字典里有可以关联的同名品牌但还没有关联、`NOT_FOUND`、`NO_CATEGORY_OVERLAP`、`OWNED_BY_OTHER`、`AMBIGUOUS`。这一项是看的时候现查品牌字典算出来的（每个大类一条整批的查询），不落库，所以品牌字典后来变了它跟着变；字典查不了时不带这一项。
- 资格被暂停、撤销、到期，或者到期复核以后品牌不再登记：**不**自动解除字典里的关联（主数据那边判断本厂品牌时还要看企业现在有效的资格大类，失去资格以后这些品牌自然不再算本厂品牌）；要解除走主数据变更流程。
- 种子企业的资格是种子脚本直接写表的，不经过复核，所以它们申报的品牌没有走这一步；这些品牌名（“虚构甲钢”等）品牌字典里也没有同名的，资格详情里显示 `NOT_FOUND`。共用环境里现在仍然谁都没有本厂品牌。

### 种子企业的资格

替身登录的种子企业各家的资格在种子脚本 `deploy/seed/tidb/40-mill-qualification.sql` 里，和登录替身（`StubSeedAccounts`、`deploy/seed-accounts.txt`）给的一一对应，所以会话换成读表以后登录进去看到的状态没有变：

| 企业 | 账号 | 资格 |
|---|---|---|
| 9200001 虚构甲钢铁 | `up_admin` 等五个 | 已通过，资格大类建筑钢材、热轧板卷（有钢材） |
| 9200002 虚构乙五金制造 | `up2_admin` | 已通过，资格大类配套辅材（没有钢材） |
| 9200003 虚构丙建材 | `up3_admin` | 没有申请过，资格表里一行都没有 |
| 9200004 虚构丁机电 | `up4_admin` | 提交了申请，待初审 |
| 9200005 虚构戊化工 | `up5_admin` | 初审驳回 |
| 9200021 虚构辛实业 | `dual_admin` | 已通过，资格大类管材（有钢材） |

- 脚本是生成的，不手改：测试里的 `QualificationSeedScenario` 用种子账号把上传材料、提交、初审、复核真的走一遍（时钟固定、标识从 9410001 起连号），把写进八张表的行原样导出来。`QualificationSeedScriptIT` 保证提交的脚本和生成的一致（不一致时把新生成的全文写到 `sdp-enterprise/target/40-mill-qualification.generated.sql`，核对以后拿它替换），也看执行两遍不变、各个入口读出来对得上、种子的行接着能往下办；`QualificationSeedScriptTest` 不连库，保证各家的状态、有没有钢材和登录替身一致。
- 脚本每张表都是 `INSERT IGNORE`：可以重复执行，测试时改过的状态不会被冲回去，少了的行补回来。`deploy/env.sh up`、`reset` 会按文件名顺序执行 `deploy/seed/tidb/` 下的脚本；已经起着的环境单独执行一遍：`cd deploy && bash -c '. ./lib.sh; load_env; tidb_root sdp_biz < seed/tidb/40-mill-qualification.sql'`。
- 已通过的三家有效期至 2031-12-31，故意给得远。证明材料只有表里的行，对象存储里没有对应的文件，页面上列得出来、打不开。申报的品牌名带“虚构”二字，品牌字典里没有它们。
- 要读种子行的接口测试在读之前调 `SeedScripts.ensure(SeedScripts.MILL_QUALIFICATION)`（`sdp-test-support`）把缺的行补回来；测试不改、不删种子行，自己要写的用种子里没有资格的 9200003，或者 S 线专用段里的企业。

### 页面接口

契约在 `contracts/openapi/sdp-upstream-api.yaml`（4 个操作）和 `sdp-biz-api.yaml`（18 个操作）。

| 应用 | 地址 | 做什么 | 权限 |
|---|---|---|---|
| upstream | `GET /api/upstream/qualification` | 本企业的资格、最近一份申请、记录 | `UP_QUALIFICATION` 读 |
| upstream | `GET /api/upstream/qualification/options` | 可以申报的大类和品名、材料清单、上传的限制 | 读 |
| upstream | `POST /api/upstream/qualification/materials` | 上传一份证明材料（JSON 里带 Base64） | 操作 |
| upstream | `POST /api/upstream/qualification/submit` | 提交：首次申请、补充以后重新提交、重新申请、到期复核的材料 | 操作 |
| biz | `GET /api/biz/admin/qualification-applications`、`/{applicationId}` | 申请的列表（游标翻页）和详情 | `OP_QUALIFICATION_REVIEW` 读 |
| biz | `GET …/{applicationId}/materials/{materialId}/link` | 看一份材料：限时地址，留痕 | 读 |
| biz | `POST …/{applicationId}/first-review`、`/second-review` | 初审、复核 | 操作 |
| biz | `GET /api/biz/admin/qualifications`、`/{qualificationId}` | 资格的列表（快到期、有效、已暂停、已到期、已撤销）和详情 | 读 |
| biz | `POST …/{qualificationId}/renewal`、`/suspend`、`/resume`、`/revoke-proposal`、`/revoke-decision` | 发起到期复核、暂停、恢复、提出撤销、确认或不同意撤销 | 操作 |
| biz | `GET /api/biz/admin/qualification-records`、`/qualification-overview`、`/qualification-stats` | 审核记录、指标卡、按资格品类的统计 | 读 |
| biz | `GET`、`POST /api/biz/admin/qualification-material-items`、`POST …/{itemId}` | 材料清单：看、新增、修改（带行版本） | 读、操作 |

留痕：提交 `QUALIFICATION_SUBMIT`，初审和复核 `QUALIFICATION_REVIEW`，暂停、恢复、撤销、到期 `QUALIFICATION_STATUS_CHANGE`，改材料清单 `QUALIFICATION_CHECKLIST_CHANGE`，运营看申请详情、资格详情、证明材料 `DATA_QUERY`。通知：提交以后给运营 `OP_PENDING_REVIEW`，有了结论给企业 `UP_QUALIFICATION_REVIEW_RESULT`，暂停、撤销、到期提醒给企业 `UP_QUALIFICATION_STATUS_CHANGED`。“已到期”“恢复”在通知词表里没有对应的事件，不发。

### 审核页要的三样补充数据（T-M1-23）

都是只读、只加字段，没有加表、加迁移脚本、加错误码，也没有新的读申请、读资格的语句：在统计本来就读出来的行上算。

**一、申请详情里的营业执照经营范围**（`QualificationApplicationDetail.businessScope`）。取自企业认证端口 `EnterpriseCertification.businessScope`，每次看详情时现读，不落库；应用里没有接企业认证、认证那边没有这家企业、或者认证结果里没有经营范围时，这个字段不带。现在企业认证是替身：没有配的企业给一段带“（替身数据）”字样的固定文字，要别的内容就配 `sdp.ports.enterprise-certification.stub.enterprises[n].business-scope`。真的来源在 T-M9-04 接。

**二、按资格品类统计**（`GET /api/biz/admin/qualification-stats`）多了每一行的“驳回的主要原因”和一行“合计”。

- 驳回的主要原因（`mainRejectReasons`、`rejectedUnclassified`）〔自行决定，依据里没有写“主要”怎么定〕：看这一行里驳回的申请上记着的四项审核内容（`ReviewCheck`），数每一项被判为不满足的次数，次数最多的那一项就是主要原因；并列最多的都给，按四项固定的先后排；一份申请有几项不满足的，每一项各计一次。说法（`label`）是这一项的叫法加上不满足时的答案，例如“是否有自己的生产能力：否”。驳回的申请里没有记哪一项不满足的（初审只写了依据，或者初审四项都满足、复核驳回的）归不了类，单独数在 `rejectedUnclassified` 里，不进排名。原型那一列里的“经营范围以销售为主”之类是自由文字的示例，系统里没有对应的结构化数据，给不出来。
- 去重的办法：一份申请申报几个品类就在几个品类各计一次；申报了钢材的在“钢材小计”计一次，申报了非钢材的在“非钢材小计”计一次（两类都报的两边各一次）；“合计”（`total`）里每份申请只计一次。所以合计不等于各品类之和，有两类都报的申请时也不等于两行小计之和。厂家数同理：合计是现在资格有效、至少登记着一个有效大类的企业数，一家只算一次。合计那一行的 `steel` 固定是 `true`，没有意义，不要用。合计的通过、驳回和指标卡的 `recentPassed`、`recentRejected` 是同一批申请，对得上。

**三、指标卡“已取得资格的厂家”按购买主体归并的数**（`QualificationOverview.grantedBuyers`：`total`、`steelOnly`、`nonSteelOnly`、`both`、`truncated`）。原来按企业数的三个数（`grantedSteelOnly`、`grantedNonSteelOnly`、`grantedBoth`）照旧保留。

- 看的是同一批资格（状态是已通过的，钢材、非钢材看资格上的两个标记）。企业有**已生效**的集团归并关系的，算在那个购买主体的本部企业名下；同一个购买主体下的几家算一个，钢材、非钢材取并集（一家只有钢材、另一家只有非钢材，合起来是“两类都有”）。登记了还没有复核的、复核不通过的、已解除的归并不算。没有被归并的企业自己算一个。所以归并以后的数不会比企业数大，没有集团归并时两边相等。
- 怎么读：已通过的资格一批 200 份、按（状态，资格标识）索引翻，最多 5000 份（超过时 `truncated` 为真）；每批再读两条按键取的语句——归并关系按“企业、未结束标记”的唯一键（`uk_bm_enterprise_open`），购买主体按主键。入口是 `QualificationGroupLookup.principalsOf`。
- 应用读不到购买主体时（没有 `BuyerQueries` 的应用用的是 `OwnEnterpriseGroupLookup`）答不了，`grantedBuyers` 不带，不拿企业数顶替。`sdp-biz-api` 读得到。

原型里第五样“付费与在订名额”是 T-M3-06 的，这里没有做。

### 配置项

| 配置项 | 默认 | 说明 |
|---|---|---|
| `sdp.enterprise.qualification.expiry-remind-days` | `60,30,7` | 到期前几天各提醒一次；最大的那个也是“快到期”的窗口 |
| `sdp.enterprise.qualification.expiry-check-interval` | `0`（不跑） | 到期检查隔多久跑一遍。`sdp-biz-api` 里配成 `1h`，别的应用不跑 |
| `sdp.enterprise.qualification.material-max-bytes` | 10 MB | 一份证明材料最大多少字节 |
| `sdp.enterprise.qualification.material-content-types` | PDF、JPEG、PNG | 证明材料允许的文件类型 |
| `sdp.enterprise.qualification.material-link-ttl` | `10m` | 运营看材料的限时地址有效多久 |
| `sdp.enterprise.qualification.category-source` | `masterdata` | 两个应用里：大类和品名接品类树，还是用内存清单（`prototype`） |
| `sdp.biz.session.qualification-source` | `qualification` | `sdp-biz-api` 里：会话的资格状态读资格表（`qualification`）还是用临时替身（`provisional`，只给测试用） |
| `sdp.biz.qualification.brand-link` | `dictionary` | `sdp-biz-api` 里：复核通过时把登记的品牌关联到品牌字典、详情里带品牌在字典那边的情况（`dictionary`）；`none` 时不登记 `QualificationBrandLinker`，两样都没有 |

这些都不是参数中心的参数：PRD 08 第 7 节没有列资格这一块的参数。

### 错误码

P 线的 3750 至 3769，都在 `QualificationErrorCode`。

| 编码 | HTTP | 含义 |
|---|---|---|
| 3750 | 403 | 还没有有效的厂家资格，只能用资格认证和演示看板 |
| 3751、3752 | 404 | 没有这份资格、没有这份申请 |
| 3753 | 409 | 现在的状态不能做这个操作 |
| 3754 | 409 | 状态刚被别人改过，刷新再试 |
| 3755、3756 | 400 | 申报的大类、品名不对 |
| 3757、3758 | 400 | 证明材料不齐、材料不对（不是本企业的、不属于这份申请、清单项不对） |
| 3759 | 400 | 品牌不对 |
| 3760 | 400 | 没有确认申报内容属实 |
| 3761 | 400 | 没有写依据 |
| 3762 | 409 | 初审通过的条件还没有满足 |
| 3763 | 409 | 复核人就是初审人；确认撤销的人就是提出的人 |
| 3764 | 409 | 品牌已经登记在别的厂家名下（同名并且适用的大类有重叠） |
| 3765 | 400 | 有效期至不晚于今天 |
| 3766 | 409 | 已经有一份到期复核在审 |
| 3767 | 400 | 上传的文件不对（类型、大小、空文件） |
| 3768、3769 | 400、409 | 材料清单的一项不对、刚被别人改过 |

### 数据库账号的授权

`sdp_biz_app` 靠库级授权。`sdp_upstream` 逐表授权，写在 `deploy/init/tidb/90-table-grants.sql` 里（16 条）：`mill_qualification`、`qualification_application` 读、插、改；`qualification_application_category`、`qualification_application_brand`、`qualification_material`、`qualification_application_material`、`qualification_review` 读、插；`qualification_category`、`qualification_material_item` 只读；品类树的 `md_category`、`md_product`、`md_product_config`、`md_dimension_template`、`md_dimension_template_dim` 只读；购买主体 `buyer`、集团归并关系 `buyer_member` 只读（可见范围按集团取并集要查成员，`EnterpriseGrantsIT` 看着：能读、不能写，企业档案、板块状态、状态变更事件仍然读不了）。

### 测试

- 单元测试：状态机对照 PRD（`QualificationStateMachineTest`）、申报和审核的规则（`QualificationRulesTest`）、错误码（`QualificationErrorCodeTest`）。
- 集成测试（类名以 `IT` 结尾）连真的 TiDB，用和正式表结构相同的临时表（`it_qual_` 开头，照迁移脚本建，跑完删掉）：`QualificationLifecycleIT`（申请到通过的全过程）、`QualificationStatusIT`（暂停、恢复、撤销、到期、到期复核）、`QualificationOpsIT`（运营的列表、材料清单、可见范围、统计）。
- `sdp-upstream-api` 的 `UpstreamQualificationApiTest` 把应用起起来走真的 HTTP，用这个应用自己的数据库账号。集团并集的两条给种子的购买主体（9300001、9300004）临时挂关联企业（企业、资格、归并关系的标识在 9600201 至 9600299 里），看“已生效的关联企业有效的资格大类算进可见范围，待复核和已解除的归并、暂停的资格、过期的大类不算，资格前置不取并集”，跑完删掉。替身登录的账号固定在种子企业上。种子企业各家的资格是种子脚本给的，这个测试只读、不改、不删（有用例核对种子行前后一模一样）；要写的地方都用 `up3_admin` 所在的 9200003——种子里这家没有申请过，每个测试开头和全部结束时把它在资格九张表里的行删干净。
- `sdp-biz-api` 的 `AdminQualificationApiTest` 同样走真的 HTTP，写的是企业 9520201 至 9520204（名称以“接口测试资格”开头）在资格九张表、企业档案、购买主体里的行，跑完删掉；材料清单里测试加的项（名称以“T-M1-08 接口测试”开头）也删掉。会话那一条给 9200003 临时写一份资格（标识 9600101），测试里写、测试里删。
- 品牌关联到品牌字典：`QualificationOpsIT` 看领域事件（通过才发、带什么、订阅方出错复核照样生效）；`QualificationBrandLinkerTest`（替身）看六种情况各自怎么判、只关联没有归属的同名品牌、出错不往外抛；`AdminQualificationApiTest` 里有一条走真的 HTTP 和真的品牌字典：往 `md_mill`、`md_brand` 等四张表里写一个生产厂家、四个品牌（标识 9600501 至 9600599），四家企业复核通过以后一个关联上、三个各因一种原因没关联，跑完连同变更日志一起删掉。
- 测试用的企业标识在 9520000 至 9524999 里（上面说的种子企业除外）；种子脚本和它的测试用临时表 `it_cls_seed_` 开头。
- **性能自检** `QualificationQueryPlanIT`：在临时表上造 1500 家厂家的资格和申请，看每一条查询的执行计划和用时，结果写到 `sdp-enterprise/target/qualification-perf-report.txt`，交付时的那一份存在 `docs/dev/acceptance/T-M1-08/perf-report.txt`。
- T-M1-23 补的：`QualificationStatisticsTest`（不连库）看“驳回的主要原因”怎么定、按购买主体怎么归并；`QualificationOpsIT` 多了三条（驳回原因和合计的去重、按购买主体归并随归并关系的登记、复核、解除和资格暂停怎么变、详情里的经营范围），原来“指标卡和按品类统计”那一条补了合计和归并的断言；`QualificationQueryPlanIT` 在临时表里另造 150 个集团，量指标卡和按品类统计带上新数据以后的用时，`EnterpriseQueryPlanIT` 多看一条“按主键取一组购买主体”的计划；`AdminQualificationApiTest` 走真的 HTTP 看三个接口的新字段（业务库是共用的，数只和操作之前比）。端口那边 `EnterpriseCertificationPortContract` 多一条经营范围的。这一次的性能自检结果存在 `docs/dev/acceptance/T-M1-23/perf-report.txt`。

## 披露参数与分品类披露粒度

T-M4-03，T-M4-24、T-M4-25 在它上面加了两条规则（见下面“品名以下可组合的地区固定为全国”“整周期：全平台默认值和按品类单独设”）。T-M4-03 做了两件事：一是核对全平台的披露参数（标量，登记在 `PlatformParams` 的“防反推参数”一组，含 V0.13 的 `disclosure.backfillFrequency`、`disclosure.minBackfillBatch`）走的是参数中心的版本、复核、生效前公告；二是“各品类最细可查的地区、时间、规格层级”和“品名以下查询的整周期”这张按大类的配置表，做成参数中心登记的一种规则型变更。

### 全平台的披露参数：核对的结果

这些参数的提交、另一人复核、生效前公告、到时间生效、历史版本都是参数中心（上面“参数中心与双人复核”一节）已有的，这个任务没有改它们，只加了针对两个回补参数的测试（`BackfillParamsReviewTest`）：

- 复核：`PlatformParams` 里“防反推参数”一组全部须复核，提交人不能复核自己提交的。
- 公告：到了公告的发出日（生效时间减提前天数）发 PRD 08 第 8.2 节“披露参数将调整”（`DN_DISCLOSURE_PARAM_NOTICE`）给全部下游企业的企业管理员；放宽的、说不清方向的至少提前 7 天、不能关闭，收紧的默认提前 7 天、可以关闭并填原因（关闭了的在生效时发“披露参数已调整（未提前公告）”）。待复核发 8.3“参数变更待复核”给安全审计员。规则见“参数中心与双人复核”一节的“提前公告”（T-M0-12 返工改的）。
- 最小回补批量不得小于 k：`PlatformParams.CONSTRAINTS` 里已经有这一条，现行值和在途的变更都要满足。单项变更一条只改一个对象：k 调大到超过最小回补批量（现行的或者在途的）不收，最小回补批量调小到低于 k（现行的或者在途的）不收，复核时再查一遍。要把 k 调大到超过最小回补批量，用参数中心的“一起改”（一张变更单把 k 和 k_价、最小回补批量一起调大，见“参数中心与双人复核”一节的“一起改”），约束本身没有放宽。

### 表

| 表 | 迁移脚本 | 主键 | 内容 |
|---|---|---|---|
| `disclosure_granularity` | V180 | `category_code` | 各大类现行的披露粒度，一个大类一行。查询引擎读的就是它 |
| `disclosure_granularity_version` | V181 | `(category_code, version_no)` | 生效过的每一版，只增不改；0 版是起步值 |

五项取值（两张表的列相同）：

| 列 | 含义 | 取值 |
|---|---|---|
| `finest_region` | 品名一级最细可查的地区 | `CITY` 地级市、`PROVINCE` 省 |
| `finest_time` | 品名一级最细可查的时间 | `DAY` 日、`WEEK` 周、`TEN_DAY` 旬、`MONTH` 月 |
| `spec_level` | 最细可查的规格层级 | `PRODUCT` 品名、`MATERIAL` 材质、`SPEC_BAND` 规格段 |
| `sub_product_region` | 品名以下层级可组合的地区 | 只能是 `NATIONAL` 全国（T-M4-24）。`CITY`、`PROVINCE` 只会留在 2026-12 以前生效的历史版本里，读得出来，不再按它执行 |
| `whole_period` | 这个大类单独设的“品名以下查询的整周期”，也就是品名以下层级可组合的最细时间粒度（V0.13，同一个参数） | `TEN_DAY` 旬、`MONTH` 月、`QUARTER` 季、`YEAR` 年；不能配到日，不提供周。为空是不单独设，跟全平台默认值（T-M4-25） |

起步值是 V182、V190、V282 先后执行的结果（九个大类各一行，版本号 0）：前三项照原型“防反推参数”页的示例〔待确认〕；品名以下可组合的地区都是全国（需求 21.21）；整周期都不单独设，跟全平台默认值，默认值起步是旬（需求 21.23，业务方 2026-12-01 确认的“所有大类都是旬”就落在默认值上）。V182 原来写的是省、地级市和月、旬，V190 把还停在起步值的大类的整周期改成旬；已经执行过的脚本不能改，所以由 V282 再改一次（见下面“迁移”）。表里没有行的大类（以后新加的）按兜底的一组：省、旬、品名、全国、不单独设（`DisclosureGranularity.FALLBACK`；前三项取最粗的常用档〔开发设计〕）。

两张表都没有给别的应用的账号加表级授权：业务后台（`sdp_biz_app`，整库读写）读写，聚合服务（`sdp_aggregator`，整库只读）只读，其余四个应用的账号读不到。

### 取值的规则

内容本身的（`DisclosureGranularityCodec.parse`，提交和复核时查）：

- 前四项都要有，取值在上表的选项里；整周期可以不给或者给 `null`（不单独设），给了只收旬、月、季、年（2821）。
- 品名以下可组合的地区只能是全国，带省、地级市的拒绝（3980）。
- 单独设的整周期不能比品名一级的最细时间粒度更细（2822）。

和别处有关的（`DisclosureGranularityChangeType.check`，提交和复核时各查一遍）：

- 大类要存在（3820）、启用（3821）。
- 规格层级不能超出大类现在的标准化深度（PV-63）：材质要深度 3、规格段要深度 4；大类下面没有启用的品名时只能到品名（3822）。
- 最细地区、时间不能比全平台的 `disclosure.finestRegion`、`disclosure.finestTime` 更细（3823）；全平台的“日，T+1”“日，T+3”都算日。
- 单独设的整周期不能比全平台默认值 `disclosure.wholePeriod` 更细（3981）；默认值现查，不走缓存。

读已经存下来的内容（历史版本、变更单上“变更前”的内容、在途的老变更单、生效时写表）用 `DisclosureGranularityCodec.parseStored`：不查 3980、2822 这两条后来才有的规则，别的照查。否则 2026-12 以前的记录读不出来。

方向：比的是实际执行的值。品名一级的地区、时间、规格层级有任何一项变细，或者实际执行的整周期（单独设的和当时的全平台默认值里更粗的）变细，算放宽（至少提前 7 天公告、不能关闭、必须指定生效时间）；只变粗、或者实际执行的没有变的算收紧（默认提前 7 天公告；关闭提前公告并填原因以后可以复核通过后即生效）；原来没有内容的算说不清（按放宽的要求）。品名以下可组合的地区不参与比较（实际执行的永远是全国）。提交的请求里有选填的 `announceOff`、`announceOffReason`，返回里有 `announceOff`、`announcePlannedAt`。

### 品名以下可组合的地区固定为全国（T-M4-24）

依据：需求 21.21（PV-61、PV-112）：品名以下的层级只出全国的数，分省、分市只出到品名。

- 取值类型 `DisclosureSubProductRegion` 有三个值：`NATIONAL`、`PROVINCE`、`CITY`。后两个只为了读得出历史，`selectable()` 只有全国为真。
- 实际执行的值写死在 `DisclosureGranularity.cappedBy` 里：不管表里存的是什么、全平台的参数怎么配，`effective(...).subProductRegion()` 都是 `NATIONAL`。**没有任何配置项、平台参数、环境变量能把它改成省、地级市**；要改只能改代码，而且那是改需求。
- 提交带省、地级市的变更在 `DisclosureGranularityCodec.parse` 拒绝（3980），从这一页的接口和参数中心的通用提交接口进来都一样；复核时再查一遍，2026-12 以前提交、还在待复核的老变更单过不了复核。
- 页面接口的可选项里这一项只有全国。
- 这个任务只管配置能配成什么、读取入口给出什么。查询时“品名以下 × 省、市、销售大区”不出数由查询引擎那边的任务（T-M4-06 等）落实；这里没有打开任何出数路径。

### 整周期：全平台默认值和按品类单独设（T-M4-25）

依据：需求 21.23（PV-133）。两层：

| 层 | 存在哪 | 怎么改 |
|---|---|---|
| 全平台默认值 | 平台参数 `disclosure.wholePeriod`（`PlatformParams.DISCLOSURE_WHOLE_PERIOD`，“防反推参数”一组，选项旬、月、季、年，起步是旬） | 参数中心的平台参数变更（`submitParamChange`）：须另一人复核；调细是放宽（至少提前 7 天公告、不能关闭），调粗是收紧 |
| 按品类单独设 | `disclosure_granularity.whole_period`，为空是不单独设 | 这个大类的披露粒度变更（`DISCLOSURE_GRANULARITY`）；不得比默认值更细（3981） |

实际执行的值（`DisclosureGranularity.executedWholePeriod`、`cappedBy`）= 下面三个里最粗的：全平台默认值；单独设的值（设了的话）；不比品名一级实际执行的最细时间粒度更细的最细整周期（例如品名一级到月的大类，整周期至少是月）。

#### 默认值改粗时，单独设得更细的大类随着变粗（业务方 2026-12-03 确认，OQ-350、OQ-351、OQ-410）

- 默认值的变更和披露粒度别的变更一样：另一人复核，生效前公告。
- 默认值改粗的变更**生效时**，已单独设、比新默认值更细的大类，它单独设的值改成新默认值，**仍算单独设**（不改回不单独设）；原来更细的值只留在这个大类的历史版本和审计里。
- 以后默认值再改细，这些大类**不跟着变细**，停在变粗后的那一档；要变细得另提这个大类自己的变更单（放宽类：另一人复核，至少提前 7 天公告）。这一条不用专门写代码：它们是单独设的，实际执行的取默认值和单独设的值里更粗的。
- 实际执行的值的算法没有变（上面三个里最粗的），所以从默认值生效到大类的记录改过来之间不会有更细的值漏出去；而且两步在同一个事务里。

做法（`DisclosureWholePeriodFollowUp`，登记成参数中心的一个 `ParamChangeFollowUp`）：

| 时候 | 做什么 |
|---|---|
| 提交默认值变更（`ParamChangeService.submit`） | 算出受影响的大类（已单独设、比新默认值更细的），连同各自从哪一档变到哪一档存进变更单的 `param_change.impact`（V283，JSON：`{"items":[{"objectKey","objectName","from","fromLabel","to","toLabel"}]}`）。没有受影响的存空清单 `{"items":[]}`；别的参数、别的类型的变更这一列是空。只算不写大类的记录 |
| 查询 | 参数中心的变更单（`ParamChange.impact`：待复核、待生效、变更记录的列表和详情）、版本（`ParamVersion.impact`）、披露粒度列表里默认值在途的变更（`wholePeriodDefault.inFlight.impact`）都带着 |
| 默认值变更生效（`ParamActivator.activateMember`，同一个事务） | **按生效那一刻的实际情况重新算一遍**：现行表里单独设得比新默认值更细的每个大类，各写一个新版本（单独设的值 = 新默认值，别的项不动），现行表、版本表、`param_rule_effective` 一起换。新版本的 `change_id` 记的是默认值的那条变更；每个大类一条审计（`PARAM_CHANGE`，对象是 `DISCLOSURE_GRANULARITY` 的这个大类，编号是默认值那条变更的，前后的内容都在），默认值那条变更的生效审计上记着带了几个、哪几个（`followUpCount`、`followUpObjects`）。有一个大类写不进去，默认值也不生效，下一轮一起重试 |
| 一条大类的变更生效 | 它是在默认值改粗以前复核通过的、生效时单独设的值已经比现行默认值细：生效后紧接着按现行默认值变粗（多一个版本，同一个事务）。提交和复核时拦不住这种情形（那时默认值还没变） |

清单和实际不一致的情形（提交到生效之间大类的单独设置又变了）：变更单上的清单是提交时算的，**生效以后不改写**；实际变粗了哪些以审计和大类的历史版本为准。提交以后才单独设得更细的大类照样随着变粗；提交以后自己已经变粗、改回不单独设的大类不动。

别的要知道的：

- 随着变粗得来的版本没有这个大类自己的变更单，所以参数中心里这个大类的变更单的版本号会跳号（例如 1、3），以 `disclosure_granularity_version` 的为准。`listDisclosureGranularityVersions` 在这样的版本上标 `followUp: true`，`changeId`、`changeNo` 给的是带着它变粗的那条变更。
- `wholePeriodStatus.basis` 的 `DEFAULT_OVER_OWN`（单独设的值比默认值细、按默认值执行）正常情况下不会再出现；留着是因为实际执行的值仍然按“取更粗的”算，万一出现（例如默认值的变更和一条大类的变更在两个事务里前后脚生效）也不会出更细的数，页面能看出来。
- 提交默认值变更以前想看影响，用 `getDisclosureWholePeriodImpact`（`DisclosureWholePeriods.impact`，只算不存；`ownAfter` 是生效以后这个大类单独设的值）。
- 大类变更的方向（放宽还是收紧）按提交那一刻现行的默认值算，不看默认值在途的变更。
- `ParamChangeFollowUp` 是参数中心新加的一个通用的接口（`appliesTo`、`impactAtSubmit`、`onActivated`），由 `ChangeTypeRegistry` 汇总；现在只有整周期这一个实现。别的参数要在生效的同一个事务里带着别的对象一起改，照这个做。

`PlatformParams` 里这个参数标了 `.tentative("N-101")`，是为了过 `PlatformParamsPrdTest` 的对账（PRD 参数表 7.1 那一行的值带着待确认的标记）；起步值旬本身业务方已经确认。

### 迁移（V280 至 V283）

| 脚本 | 做什么 |
|---|---|
| V280 | `disclosure_granularity`：`whole_period` 改成可空，两列的注释改成现在的含义 |
| V281 | `disclosure_granularity_version`：同上 |
| V282 | 改数据：`sub_product_region` 不是全国的改成全国；`whole_period` 等于旬的改成空（不单独设）。现行表全部行都改；版本表只改还停在起步值（版本号 0）的大类的 0 版，生效过变更的大类的历史版本不动 |
| V283 | 参数中心的变更单表 `param_change` 加一列 `impact`（可空的文本）：提交时算出的影响说明。只加列，已有的行是空 |

- 执行前后各大类实际执行的值不变：品名以下的地区实际执行的本来就是全国（代码写死）；默认值是旬时，单独设旬和不单独设是一回事，而且旬是最细的一档，以后默认值怎么改，“单独设旬”和“不单独设”实际执行的都一样。`DisclosureGranularityMigrationIT` 在临时表上逐个大类比过。
- 新代码读执行以前和执行以后的数据都对（省、地级市认得，实际执行的照样是全国）。**老代码读不了执行以后的数据**（不认得 `NATIONAL` 和空的整周期，读取入口会报 5820），所以脚本要和带这两个任务的程序一起上：先停老程序或者先上新程序，再执行脚本。
- V282 可以重复执行，第二次一行都不改。
- V283 也要和程序一起上：带这两个任务的程序读写 `param_change` 时带着 `impact` 列，没有执行 V283 的库上参数中心的提交、查询都会失败；老程序读写加了列的表不受影响（它不提这一列）。不涉及新的库级、表级授权。
- 生效过变更的大类（版本号大于 0）执行以后现行表的那一行和它最新的历史版本、参数中心 `param_rule_effective` 里的内容会不一样（后两者留着当时的写法）；实际执行的不受影响，下次生效新的一版时对齐。

### 审计和通知

这两个任务没有新加审计动作和通知事件：按品类单独设走的是披露粒度的变更，默认值走的是平台参数的变更，提交、复核、驳回、撤回、撤销、生效各自的审计（`PARAM_CHANGE`）和通知（8.3 待复核、8.2 披露参数将调整、未提前公告、公告作废）都是参数中心已有的。被拒绝的提交（3980、3981）不进变更单表，不发通知。

多出来的审计记录用的还是 `PARAM_CHANGE`：大类随默认值变粗时每个大类一条（见上面）；提交、复核、生效的审计在变更单带着影响说明时多记 `impactCount`、`impactObjects`，生效的那一条再记 `followUpCount`、`followUpObjects`。大类随着变粗不另发通知：默认值的变更本身按参数中心的规则公告过了〔开发设计〕。

### 变更怎么走

登记成参数中心的一种规则型变更：类型 `DISCLOSURE_GRANULARITY`（`DisclosureGranularityChangeType`），对象键是大类编码，申请编号以 `DSG` 开头，权限是权限矩阵的“防反推参数”一行（运营只读，安全审计员、超级管理员可操作）。提交、另一人复核、驳回、撤回、生效前撤销（申请以后要另一人复核）、到时间生效、审计留痕、通知全部是参数中心的那一套，没有另做。

生效时的写入：业务后台里参数中心的 `EffectiveStores` 被这里登记的一个顶替（`SdpDisclosureParamsAutoConfiguration`，排在参数中心的装配前面；参数中心默认的那一个标了“没有别人登记才装”），区别只是规则内容的存取外面包了一层 `GranularityRecordingStore`：这种类型的变更生效时，在参数中心生效的同一个事务里往 `disclosure_granularity_version` 加一行、把 `disclosure_granularity` 换成新的一版。两边一起成、一起不成（`DisclosureGranularityActivationIT` 有故意让它写不进去的测试）。不用领域事件抄写是因为事件可能丢：收紧的变更参数中心认为生效了而现行表还是旧的，等于放宽。

通知：照参数中心的做法发 8.3“参数变更待复核”和 8.2“披露参数将调整”（`DN_DISCLOSURE_PARAM_NOTICE`，全部下游企业的企业管理员），关闭了提前公告的生效时发“披露参数已调整（未提前公告）”，发过公告以后撤销的发“披露参数调整公告作废”。PRD 08 第 8 节里另有两个名字相近的事件这里没有发：8.1“披露粒度或分段变更公告”（`UP_DISCLOSURE_GRAIN_NOTICE`，来源 MD-28，给上游的企业管理员、数据分析员）和 8.2“披露粒度将开放到更细”（`DN_DISCLOSURE_GRAIN_NOTICE`，来源 DN-52、MD-28）。前一个按统计维度一节的说法属于主数据变更流程，发给哪些厂家这里也定不了；后一个和“披露参数将调整”的接收人、时机相同，要改成它得在 `ParamNotifications` 里按变更类型分开发（那个类不归这个任务）。已登记待确认问题；领域事件 `ParamChangeEvent`（`paramType` 是 `DISCLOSURE_GRANULARITY`）是接入点。

### 给后面的任务用的读取入口

`com.sdp.common.params.disclosure.DisclosureGranularityReader`（接口和值类型在 sdp-common，库模块可以直接用）：

```java
DisclosureGranularitySnapshot snapshot = reader.snapshot();          // 带缓存
DisclosureGranularity granularity = snapshot.effective("PIPE");      // 实际执行的：已经按全平台的参数取粗
DisclosureWholePeriod wholePeriod = granularity.wholePeriod();       // 这个大类实际执行的整周期，一定有值
CategoryDisclosureGranularity configured = snapshot.configured("PIPE"); // 配置的原样，带版本号、生效时间
```

- `effective` 是大类的配置和全平台 `disclosure.finestRegion`、`disclosure.finestTime`、`disclosure.wholePeriod` 合并以后的结果；全平台的收紧了而大类的还没跟着改时，按全平台的。查询引擎用这个。
- **读“某个大类实际执行的整周期”就用 `snapshot.effective(categoryCode).wholePeriod()`**，入口和方法的签名和 T-M4-03 的一样，只是返回的值现在已经把全平台默认值算进去了（默认值和单独设的值里更粗的，再不比品名一级的最细时间粒度细）。`effective(...).subProductRegion()` 一定是 `NATIONAL`。别的模块不要自己读 `disclosure_granularity.whole_period` 或者 `disclosure.wholePeriod` 再去比。
- `configured(...).granularity().wholePeriod()` 是这个大类单独设的值，**没有单独设时是 `null`**（T-M4-25 以前一定有值）；要用它先看 `wholePeriodSet()`。`snapshot.defaultWholePeriod()` 是全平台默认值。
- 类型上变了的两处：`DisclosureGranularity` 的第四个分量从 `DisclosureRegionGrain` 换成了 `DisclosureSubProductRegion`；`DisclosureGranularitySnapshot` 的构造器多了一个默认值的参数。`DisclosureGranularityReader` 的三个方法没有变。
- 规格层级和标准化深度的关系只在提交和复核时查。生效以后大类的标准化深度降了、或者具体某个品名的深度比大类的浅，引擎要自己按品名的深度再限一次，这里不知道品名。
- 缓存的做法和 `CachedParamReader` 一样：存活时间取 `sdp.params.cache-ttl`（最长 60 秒），多实例各自到期重读；读不到或者读到不认识的取值就报错（5820），不用起步值顶替，也不用过期的缓存。`fresh()` 不走缓存。
- “某个时刻生效的是哪一版”在 `DisclosureGranularityHistory.at`（只在业务后台）。它按版本的生效时刻找，给运营看历史用。查询引擎出结果时用查询时刻的现行配置（`snapshot()`）：PRD 05 的数据模型写的是查询审计“按当时的参数版本判定”、披露结果缓存的键含参数版本、参数变更时缓存失效〔开发设计：按这几句理解成按查询时刻，不按数据所属的日期；已登记待确认问题〕。要记进查询审计和缓存键的“参数版本”用 `snapshot.revision()`（各大类版本号之和）加上平台参数快照的 `ParamSnapshot.revision()`，前者不含全平台参数的版本——整周期的全平台默认值变了，`snapshot.revision()` 不变，变的是后者。

装在哪个应用里跟着数据库账号的权限走：读取入口装在业务后台和聚合服务；变更类型、历史版本、生效时的写入只在业务后台。以后别的应用（上游查询服务、数据处理）要读：先在 `deploy/init/tidb/90-table-grants.sql` 给它的账号加 `disclosure_granularity` 的只读授权，再把它加进 `SdpDisclosureParamsStoreAutoConfiguration` 的条件（现在借用的是参数中心的 `OnRuleReadingApp`，到时要换成自己的条件），同时它还要读得到 `param_effective`（读全平台的最细粒度）。

大类从哪来：参数模块只认 `DisclosureCategoryLookup` 这个小接口，业务后台里的适配器 `CategoryDirectoryDisclosureLookup` 接到主数据的 `CategoryDirectory`（现查，不缓存；变更类型里只把大类的名称记 5 秒）。

### 页面接口

都在业务后台，契约在 `contracts/openapi/sdp-biz-api.yaml`，结构名以 `Disclosure` 开头。看要有“防反推参数”的查看权限，提交要有操作权限。

| 操作 | 地址 | 说明 |
|---|---|---|
| `listDisclosureGranularity` | `GET /api/biz/disclosure/granularity` | 各大类现行的配置（不走缓存）、实际执行的、整周期的两层取值（`wholePeriodStatus`）、在途的变更、可选的取值、全平台的最细粒度、整周期的全平台默认值和它在途的变更（`wholePeriodDefault`） |
| `listDisclosureGranularityVersions` | `GET /api/biz/disclosure/granularity/{categoryCode}/versions` | 一个大类的历史版本，新的在前，最后是起步值 |
| `getDisclosureGranularityAt` | `GET /api/biz/disclosure/granularity/{categoryCode}/at?time=` | 某个时刻生效的是哪一版；时刻不能晚于现在 |
| `submitDisclosureGranularityChange` | `POST /api/biz/disclosure/granularity/{categoryCode}/changes` | 提交一个大类的变更，交给参数中心。`value.wholePeriod` 给 `null` 或者不给是不单独设 |
| `getDisclosureWholePeriodImpact` | `GET /api/biz/disclosure/whole-period/impact?defaultValue=` | 提交以前的预览：全平台默认值改成另一档以后各大类实际执行的整周期、单独设的值怎么变；只算不存（T-M4-25 加的）。变更单上存着的那一份清单在参数中心的变更单上（`impact`） |

复核、驳回、撤回、撤销、变更记录用参数中心的接口（`/api/biz/param-changes…`）。整周期的全平台默认值也用参数中心的接口提交（变更类型 `PLATFORM_PARAM`，对象键 `disclosure.wholePeriod`），这里没有另开提交入口。

接口上分了两个结构：`DisclosureGranularityValue` 是大类自己配置的（整周期可以是 `null`），`DisclosureGranularityEffective` 是实际执行的（五项都有值，地区一定是全国）。

### 错误码（x8xx 子段的 20 至 39，x9xx 子段的 80 至 89）

T-M4-03 的在 `DisclosureParamErrorCode` 里〔开发设计〕，T-M4-24、T-M4-25 的两个在 `DisclosureRuleErrorCode` 里（分到的是 3980 至 3989）。流程上的错误用参数中心的（1530、2531、2532、3531、3532、3534），没有权限用公共的 1102。

| 编号 | HTTP 状态 | 含义 |
|---|---|---|
| 2820 | 400 | 披露粒度的内容不是约定的写法：缺项、多了不认识的项、取值不在选项里 |
| 2821 | 400 | 整周期不是旬、月、季、年（配到日、周的都是这个） |
| 2822 | 400 | 单独设的整周期比品名一级的最细时间粒度更细 |
| 2823 | 400 | 查某个时刻的版本时给的时刻晚于现在 |
| 3820 | 404 | 大类不存在 |
| 3821 | 409 | 大类已停用，不能调整披露粒度 |
| 3822 | 409 | 规格层级超出这个大类现在的标准化深度 |
| 3823 | 409 | 比全平台的最细地区、时间粒度更细 |
| 3980 | 409 | 品名以下可组合的地区不是全国（带了省、地级市） |
| 3981 | 409 | 单独设的整周期比全平台默认值更细 |
| 5820 | 503 | 披露粒度读不到或者读到的内容不认识（含全平台默认值读到不认识的取值） |

### 查询走不走索引

两张表都是小表（一个大类一行；版本表一个大类生效一版多一行）。四条查询、两条写入的执行计划在 `JdbcDisclosureGranularityStoreIT` 里自检，结果写到 `sdp-params/target/disclosure-granularity-plan-report.txt`：现行表整张读按主键范围读并带行数上限（1000），一个大类的全部版本按主键前缀范围读（上限 500），一个版本是主键点查，没有全表扫描。

### 测试

- 单元测试：取值类型和取粗（sdp-common 的 `DisclosureGranularityTest`）、内容的写法和合法范围（`DisclosureGranularityCodecTest`）、变更类型的规则和全流程（`DisclosureGranularityChangeTest`，内存里的存取）、读取入口的缓存和保底（`CachedDisclosureGranularityReaderTest`）、整周期按哪一条定和影响说明（`DisclosureWholePeriodsTest`）、默认值改粗时大类随着变粗和变更单上的清单（`DisclosureWholePeriodFollowUpTest`）、错误码（`DisclosureParamErrorCodeTest`、`DisclosureRuleErrorCodeTest`）、装配的条件（`SdpDisclosureParamsAutoConfigurationTest`）、两个回补参数（`BackfillParamsReviewTest`）。
- 集成测试连真的 TiDB、用业务后台自己的账号，表是照迁移脚本建的临时表（`it_dsc_` 开头，跑完删掉）：`JdbcDisclosureGranularityStoreIT`（起步值、读写、执行计划、各应用账号的授权现状；正式的两张表只读，执行 V280 至 V282 以前和以后都读得出来）、`DisclosureGranularityActivationIT`（提交到生效的全过程、生效事务一起成一起不成、默认值经参数中心改了以后实际执行的值、默认值改粗时大类在同一个事务里随着变粗、带着变粗时有一个大类写不进去默认值也不生效）、`DisclosureGranularityMigrationIT`（V280 至 V282：在照老结构建的临时表 `it_dsc_7l_mig_` 上执行，核对改了哪些行、历史版本不动、可以重复执行、执行前后实际执行的值一样、新代码读老数据）。
- `sdp-biz-api` 的 `DisclosureGranularityApiTest` 把应用起起来走真的 HTTP，披露粒度的两张表和参数中心的三张表都换成临时表（`it_dsc_api_` 开头），品类树用真的（只读），另加两个不进库的测试大类（编码以 `T_M4_03_` 开头）；通知的接收企业固定成 9620001 至 9620003（不进库）。`sdp-aggregator` 的 `AggregatorDisclosureGranularityWiringTest` 核对聚合服务用自己的账号读得到正式表。
- 测试不改正式表里的现行配置。

## 接入应用、密钥与沙箱

T-M2-01。经销企业给自己的 ERP 建接入应用、拿密钥、轮换、配 IP 白名单、停用和重新启用，正式环境和沙箱环境各一套；看接口调用日志；运营在企业详情里看应用与密钥状态、停用和重新启用。代码在 `sdp-access`（包 `com.sdp.access`），只依赖 `sdp-common`、`sdp-ports`，不依赖 `sdp-enterprise`。`sdp-downstream-api`（包 `com.sdp.app.downstream.access`，七个接口）和 `sdp-biz-api`（包 `com.sdp.app.biz.access`，三个接口）引用它；开放接入网关以后也引用（T-M2-02），所以模块里没有审计库、通知的实现这些网关用不上的东西，给网关的只读入口单独放在 `com.sdp.access.gateway`。

这一批**没有做**的：开放接口本身和验签的执行、限流的执行、调用日志由谁落库（都是 T-M2-02）；联调状态清单和入驻步骤里的“沙箱联调”；上传粒度；明细数据按环境隔离（上传的任务做）；造数。

### 表

迁移脚本 V170 至 V172，三张表，都在 `sdp_biz`。

| 表 | 放什么 |
|---|---|
| `access_app` | 一个应用一行：哪家企业、哪个环境（`PROD` 正式、`SANDBOX` 沙箱）、应用标识（全局唯一）、名称、来源系统、状态、IP 白名单、并行期到什么时候、谁停用的、版本号（每改一次加 1，网关的缓存靠它失效） |
| `access_app_secret` | 一把密钥一行：属于哪个应用、第几把、状态（`ACTIVE` 现行、`RETIRING` 并行期里的旧密钥、`RETIRED` 已失效）、密文、末四位、有效期、并行期到什么时候 |
| `access_call_log` | 接口调用日志，一次调用一行。按月分区的大表，登记在 `deploy/migration/tidb/partitions.conf`（提前建 3 个月的分区；留 2 个月，过期的分区只列出来，归档还是删由运维定；页面只让看近 30 天）。主键 `(enterprise_id, env, call_date, call_id)` |

数据库账号：`sdp_biz` 对业务库本来就能读写；`sdp_downstream` 加了四条表级授权（`deploy/init/tidb/90-table-grants.sql` 末尾）：`access_app`、`access_app_secret` 能查、插、改，`access_call_log` 只能查，另外 `enterprise_ingest_quota`（T-M1-12 的企业配额表）只能查，用来显示本企业生效的配额。都不给删除。`sdp_gateway` 这一批没有加授权。`AccessGrantsIT` 用各个账号实际连库核对三张表，配额表的在 `EnterpriseOpsGrantsIT`。

### 状态机

照 PRD 04 的 SM-06，三个状态：启用（`ENABLED`）、轮换中（`ROTATING`）、已停用（`DISABLED`）。创建以后是启用；转换只有五条，写在 `AccessAppStateMachine` 里，`AccessAppStateMachineTest` 逐条对着：

| 从 | 做什么 | 到 | 谁做 |
|---|---|---|---|
| 启用 | 轮换密钥 | 轮换中 | 企业 |
| 轮换中 | 并行期到 | 启用 | 系统（到时间执行） |
| 启用 | 停用 | 已停用 | 企业或运营 |
| 轮换中 | 停用 | 已停用 | 企业或运营 |
| 已停用 | 重新启用 | 启用 | 企业或运营（谁停用的谁启用） |

- 别的转换报 3841（比如轮换中再轮换、已停用的轮换）。改状态都是带条件的更新（比着状态和版本号），被别的操作抢先了报 3842。
- 企业暂停或退出时应用的状态不变（SM-06）：这个模块不订阅企业状态的事件。暂停的企业调用被拒是网关按企业状态判断的事。
- 轮换中停用，并行期里的旧密钥当场失效；重新启用以后只有新密钥能用。
- 谁停用的谁启用〔自行决定〕：运营停用的企业自己启用不了（3854），企业自己停用的运营不替它启用（3855）。
- **并行期到了**：`AccessRotationFinisher.finishDue` 把到期的应用改回启用、旧密钥改成已失效并清掉密文。`AccessRotationScheduler` 按 `sdp.access.rotation.finish-interval` 定时调它，只有 `sdp-biz-api` 配了（5 分钟），别的应用不配就不跑；多个实例一起跑没关系，靠带条件的更新只有一个改得动。**旧密钥能不能用不靠这个任务**：每把密钥带着自己的失效时刻，验签时过了时刻就不认，任务晚几分钟只是状态和密文晚几分钟收尾。
- 并行期的天数：轮换时可以填 1 至 14 天，不填用参数 `ingest.keyRotationParallelDays`（PRD 08 第 7.2 节“密钥轮换并行期”，默认 7 天）。

### 密钥

- 应用标识是环境的开头（正式 `hy`，沙箱 `sbx`）加 14 位十六进制，密钥是前缀（正式 `sk_live_`，沙箱 `sk_test_`）加 32 位十六进制（128 位随机数，`SecureRandom`）。两个环境的应用和密钥各是各的，互不通用。
- **明文只在创建和轮换的返回里出现一次**，之后任何接口都只有前缀和末四位。日志、审计、事件里都没有明文；装明文的类（`AccessSecretPlain`、接口的返回结构）的 `toString` 不输出它。
- **库里存的是密文，不是单向摘要**（PRD 05 的接入应用实体写的就是“密钥，加密保存”）。原因：开放接口的签名是 `HMAC-SHA256(密钥, 签名串)`，验的一方必须拿得到密钥本身，存摘要验不了。密文用 `MasterKeyPort`（主密钥）加密，和企业、密钥标识、序号绑在一起，把一个应用的密文挪到另一个应用的行上解不开。密钥失效（并行期到、停用时的旧密钥）时密文清空。
- 有效期：创建时选 1 年或 2 年，轮换出来的新密钥 1 年〔自行决定〕。过了有效期的密钥验签时不认。
- 都是 JDK 自带的算法（HMAC-SHA256、SHA-256、主密钥端口里的 AES-GCM），没有加第三方库。

### IP 白名单

`IpWhitelist`：一条是一个 IPv4 地址、IPv6 地址或者网段（`地址/前缀长度`），最多 20 条。从严收：IPv4 要四段十进制、不许前导零；网段的主机位必须是零（`10.8.3.7/16` 不收，要写 `10.8.0.0/16`）；`0.0.0.0/0`、`::/0` 这样放开全部的不收；不收主机名。保存的是规范写法（IPv6 压缩成最短的小写形式），重复的去掉。开启白名单时至少一条（3852）。格式和匹配的单元测试在 `IpWhitelistTest`（85 个）。

### 限流配额

应用自己没有配额字段〔自行决定〕：PRD 08 的限流是按企业的，企业级配额已经有了（`enterprise_ingest_quota`，T-M1-12，运营在企业详情里调）。页面上显示的配额通过小接口 `AccessQuotaLookup` 取。下游经销端页面显示的是**这家企业现在生效的配额**：`sdp-downstream-api` 的 `AccessWiringConfiguration` 把它接到企业模块的 `IngestQuotaReader` 上，和运营在企业管理页看到的“生效值”是同一个读取入口，运营单独调过的那一项用调过的值，没调过的那一项跟随平台参数（每秒次数乘 60、单批行数）。为此给 `sdp_downstream` 加了配额表的查询授权（只读）。模块里的默认实现只给平台默认值，是给没有适配器的应用兜底的；给企业看配额的应用必须提供适配器。限流的执行在网关。

### 创建应用的前提

正式和沙箱都要求下游准入已经通过（3843）〔自行决定，PRD 没有写沙箱可以提前建〕。模块不依赖 `sdp-enterprise`，通过小接口 `AccessAdmissionLookup` 问，`sdp-downstream-api` 的 `AccessWiringConfiguration` 用入驻进度的服务实现它；同一个类里还有一个 `AccessAppListener`，应用创建成功时把入驻步骤“应用与密钥”标成完成。别的限制：一个环境里一个来源系统只有一个应用（3846），一个环境最多 20 个应用（3847）。

### 调用日志

- **谁写**：网关受理完一次调用以后攒成批，交给 `AccessCallLogWriter.write`。约定写在那个类的注释里：攒批写；调用标识在受理时生成（雪花标识，越晚越大，同一天里的日志就按它排）；只交技术信息（接口、批次号、行数、HTTP 状态、错误码和固定文案、提示码、耗时、请求追踪号），不带吨位、金额、客户名称、密钥，不带请求和响应的内容。
- **谁读**：企业自己，在“ERP 接口接入”页，按环境看，可以按来源系统、成功失败筛选，键集分页。`AccessCallLogQueries` 固定带企业、环境和近 30 天的日期范围。应用列表上的“最近调用时间”也从这张表取。运营后台这一批不看日志明细。
- **量**：一次调用一行，网关的持续处理能力要求是每秒一千次以上（performance.md 第 2.1 节），是大表，所以按月分区、只留 2 个月。查询的执行计划自检在 `AccessQueryPlanIT`，结果在 `docs/dev/acceptance/T-M2-01/perf-report.txt`。
- 这张表放在业务库〔开发设计〕。现在网关的数据库账号没有它的写权限；是网关自己写，还是交给数据处理服务落库，留给 T-M2-02 定。

### 给网关的入口

`com.sdp.access.gateway` 里三个类，只读，不留痕，不依赖审计和通知：

| 类 | 做什么 |
|---|---|
| `AccessCredentialReader` | `find(应用标识)`：一次唯一索引的点查取应用，一次取还没失效的密钥并用主密钥解开，得到 `AccessCredential`；`versionOf(应用标识)`：只取版本号，用来判断缓存要不要重读 |
| `AccessCredential` | 一个应用验签要用的全部：企业、环境、来源系统、状态、版本号、白名单、能用的密钥（轮换中是两把，各带失效时刻）。`enabled()`、`ipAllowed(来源地址)`、`signatureValid(签名串, 签名, 此刻)` |
| `AccessSignature` | 签名串怎么拼、签名怎么算、怎么比（固定时间的比较）。写法照原型“接口文档”页的“鉴权签名” |

每次调用怎么验得够快：`AccessCredentialReader` 是缓存没命中时用的。网关把 `AccessCredential` 放在本地缓存里，命中时一次调用只算一次 HMAC-SHA256 加一次固定时间的比较（轮换中两次），都在内存里；隔一小段时间用 `versionOf` 看版本号变没变，变了重读。停用、改白名单、轮换都会让版本号加 1。

T-M2-02 接的时候要做的事：

1. `sdp-open-gateway` 引用 `sdp-access`，给 `sdp_gateway` 加 `access_app`、`access_app_secret` 的查询授权。
2. 给网关配主密钥的来源（现在网关和业务后台的部署配置里都没有主密钥）。没有 `MasterKeyPort` 的应用里不会有 `AccessCredentialReader`。
3. 做本地缓存和按版本号失效；定调用日志由谁落库，并给写的那个账号加 `access_call_log` 的插入授权。
4. 企业状态（暂停、退出）、限流、防重放都在网关判断，这个模块不管。

### 接口和权限

| 应用 | 接口 | 权限 |
|---|---|---|
| 下游业务服务 | `GET /api/downstream/access/apps?env=`、`GET /api/downstream/access/call-logs` | “ERP 接口接入”能看：企业管理员、接口对接员、数据管理员 |
| 下游业务服务 | `POST …/apps`（创建）、`POST …/apps/{appId}/rotate`、`PUT …/apps/{appId}/whitelist`、`POST …/apps/{appId}/disable`、`POST …/apps/{appId}/enable` | “ERP 接口接入”能操作：企业管理员、接口对接员 |
| 业务后台服务 | `GET /api/biz/admin/enterprises/{enterpriseId}/access-apps` | “企业管理”能看 |
| 业务后台服务 | `POST …/access-apps/{appId}/disable`、`POST …/access-apps/{appId}/enable`（都要写原因） | “企业管理”能操作：平台运营、超级管理员 |

下游的接口请求里没有企业标识，企业取自登录态，别的企业的应用按“应用不存在”处理（3840）。运营看到的应用标识是打了码的（开头四位和末四位），看不到密钥的任何部分和白名单的内容。权限点用的都是 PRD 01 第 3.4 节矩阵里已有的，没有新加。

留痕（`AuditAction`）：创建 `KEY_CREATE`、轮换和并行期结束 `KEY_ROTATE`、停用 `KEY_DISABLE`、重新启用 `KEY_ENABLE`、改白名单 `KEY_WHITELIST_CHANGE`，运营查看 `DATA_QUERY`（填被查看的企业）。后两个密钥动作是这个任务新加的。PRD 08 的通知事件表里没有轮换、停用这类事件，所以不发通知。

### 错误码（x8xx 子段的 40 至 69）

`AccessErrorCode`，现在用到 3840 至 3856 和 5840。

| 错误码 | HTTP | 含义 |
|---|---|---|
| 3840 | 404 | 应用不存在（包括不是自己企业的） |
| 3841 | 409 | 应用当前的状态不允许这个操作 |
| 3842 | 409 | 应用刚刚被别的操作改过 |
| 3843 | 409 | 准入通过以后才能创建应用 |
| 3844 | 400 | 应用名称没填或者超过二十个字 |
| 3845 | 400 | 来源系统编码或名称不合规范 |
| 3846 | 409 | 这个来源系统在这个环境里已经有应用了 |
| 3847 | 409 | 这个环境里的应用数量到上限了 |
| 3848 | 400 | 密钥有效期只能选一年或两年 |
| 3849 | 400 | 并行期的天数不在允许的范围内 |
| 3850 | 400 | 白名单里有不合规范的地址或网段 |
| 3851 | 400 | 白名单的条数超过上限 |
| 3852 | 400 | 开启白名单时至少要有一条 |
| 3853 | 400 | 须写明原因（运营停用、启用） |
| 3854 | 409 | 应用是平台停用的，须由平台重新启用 |
| 3855 | 409 | 应用是企业自己停用的，须由企业重新启用 |
| 3856 | 400 | 调用日志的筛选条件不对 |
| 5840 | 500 | 密钥保护组件暂时不可用 |

### 参数

这个任务在 `PlatformParams` 里登记了一个参数 `ingest.keyRotationParallelDays`（密钥轮换并行期，默认 7 天，1 至 14）。所以整套平台参数那时是 59 个（之后 T-M0-12 返工登记了“上卷保留成员数”、T-M4-25 登记了整周期的全平台默认值，现在是 61 个，“参数中心与双人复核”一节里写的是现在的数）。

### 测试

- 单元测试：状态机对照 PRD（`AccessAppStateMachineTest`）、白名单（`IpWhitelistTest`）、错误码（`AccessErrorCodeTest`）、密钥的生成和加解密（`AccessKeyGeneratorTest`、`AccessSecretVaultTest`）、签名和验签（`AccessSignatureTest`、`AccessCredentialTest`）、调用日志的截断（`AccessCallLogWriterTest`）。
- 集成测试（类名以 `IT` 结尾）连真的 TiDB，用和正式表结构相同的临时表（`it_acc_` 开头，照迁移脚本建，跑完删掉）：`AccessAppServiceIT`（创建到停用启用的全流程、并行期到时、两个环境互不相通、网关入口读到的东西）、`AccessCallLogIT`（写入、筛选、翻页）、`AccessQueryPlanIT`（执行计划自检）。`AccessGrantsIT` 用正式表核对各个数据库账号的权限。
- `sdp-downstream-api` 的 `DownstreamAccessApiTest`、`sdp-biz-api` 的 `AdminAccessApiTest` 把应用起起来走真的 HTTP，用应用自己的数据库账号，权限正反两面都测。下游的替身登录账号固定在种子企业上（9200011、9200021），测试只删自己写的行。
- 测试用的企业标识在 9615000 至 9619999 里（上面说的两家种子企业除外）。

## 主数据变更流程

T-M1-05。品类树、统计维度（标准规格清单、标准取值表、对照表、合并组、分段字典、理论重量）、材质、生产厂家与品牌的变更不再直接生效：
先建变更单，做影响评估，填原因和生效日期提交，另一个人复核，到生效日期由定时任务整单生效并给字典出新版本号（SM-25、SQ-16、FL-16、US-O10、US-O11）。
规格归一类变更复核通过后不立即回补历史，生成待回补项挂到归一回补批次上（V0.13，MD-42、US-O29）。地区与标准仓库不走变更单（它们没有复核和生效日期的要求，见 OQ-071）。

代码在 `sdp-masterdata` 的 `com.sdp.masterdata.change`，页面接口在 `sdp-biz-api` 的 `com.sdp.app.biz.masterchange`。
四个模块原有的改动入口（`CategoryChangeService`、`DimensionChangeService`、`MaterialChangeService`、`MillChangeService`）一行没改：变更单生效时调用的就是它们的 `apply`。

### 表

迁移脚本 V160 至 V165，五张表，都在 `sdp_biz`，都不是大表，不分区。

| 表 | 放什么 | 备注 |
|---|---|---|
| `master_change` | 变更单：单号（`MDC-年月日-三位序号`）、对象、操作内容（JSON）、影响评估（JSON）、状态、修订号、起草人、原因、生效日期、复核人、生效时间 | `notice_pending` 按位记还没发出去的通知；`apply_attempts`、`apply_error`、`next_attempt_at` 是生效没成时的退避 |
| `md_dict_version` | 九种字典现在的版本号，一种一行 | V163 放了初始的九行（`2026.11.01`） |
| `md_dict_version_log` | 每种字典出过的每一个版本、哪张变更单带来的 | 主键（字典、序号） |
| `norm_backfill_batch` | 归一回补批次：回补生效日（唯一）、状态、开始和结束时间 | 状态 `PENDING`、`RUNNING`、`PUBLISHED`、`CHECK_FAILED`；后三个由 T-M4-10 写 |
| `norm_backfill_item` | 待回补项：哪个批次、哪张变更单的第几个操作、变更类型、品名、变更内容、去向的规格、处理人、复核人 | 结果列（影响企业数、影响行数、已回补和未达量的说明）由 T-M4-10 写；`dim_log_id` 在变更生效时补上 |

没有新增表级授权：这五张表只有业务后台用，`sdp_biz` 账号对业务库是整库授权。

### 状态和转换（SM-25）

七个状态：草稿、影响评估、待复核、待生效、已生效、已驳回、已撤回。十二条转换登记在 `MasterChangeTransition`，状态图以外的一律按 3802 拒绝：

| 转换 | 谁 | 接口 |
|---|---|---|
| 无 → 草稿：编辑并保存 | 主数据管理员 | `createMasterChange`；草稿可以反复改（`updateMasterChange`，带修订号） |
| 草稿 → 影响评估：查看影响评估 | 起草人 | `assessMasterChange` |
| 影响评估 → 草稿：返回修改 | 起草人 | `reviseMasterChange` |
| 影响评估 → 待复核：填写原因和生效日期后提交 | 起草人 | `submitMasterChange` |
| 草稿 → 无：放弃 | 起草人 | `discardMasterChange`（删掉这一行） |
| 待复核 → 待生效：另一人复核通过 | 提交人以外的主数据管理员 | `approveMasterChange` |
| 待复核 → 已驳回：复核驳回 | 同上 | `rejectMasterChange`（意见必填） |
| 待复核 → 已撤回：提交人撤回 | 提交人 | `withdrawMasterChange` |
| 已驳回 → 草稿、已撤回 → 草稿：修改后重新提交 | 起草人 | `reopenMasterChange` |
| 待生效 → 已生效：到生效日期，下发字典 | 定时任务 | 没有接口 |
| 已生效 → 结束 | | |

和参数中心的通用双人复核（SM-26）是并排做的，没有登记成 `ReviewableChangeType`：SM-26 没有“影响评估”这个状态，没有“返回修改”“放弃”“修改后重新提交”这几条转换，
已驳回、已撤回在那边是终态；它的生效是“复核通过时或到生效时间由登记的类型自己写”，这里要整单一个事务调四个模块的入口、给字典出版本号、补待回补项。
硬套上去要么改 SM-26 的状态图，要么两边状态对不上。相同的做法照搬了：提交人不能复核（服务里判一次，更新语句的条件里再判一次）、修订号防并发、状态条件更新。

权限用矩阵里已有的 `Feature.OP_MASTER_DATA`：运营专员只读，主数据管理员和超级管理员可操作。没有加新的权限点。

### 操作内容

一张变更单是一组操作（最多 `ChangeJson.MAX_OPS` 个），一个操作是“种类 + 字段”。28 种，`ChangeOpKind` 里各自对应四个模块的一个改动类型：

| 对象 | 种类（契约里小写） | 必给的字段 |
|---|---|---|
| 大类 | `category_create`、`category_update`、`category_acceptance` | `code` `name` `steel` `measureType` `accepted` `targetDepth`；`categoryId`；`acceptance` |
| 品名 | `product_create`、`product_update`、`product_move` | `name`；`productId`；`productId` |
| 品名与材质的合法组合 | `compat_save` | `productId` `rules` |
| 标准规格清单、标准取值表 | `std_value_add`、`candidate_drop`、`std_value_status`、`alias_add`、`alias_remove` | `productId` `dimId` `value`；`valueId`；`valueId` `enabled`；`valueId` `aliasText`；`aliasId` |
| 公称口径与外径对照表 | `dn_entry_add`、`dn_entry_remove` | `dnCode` `kind` `text`；`mapId` |
| 规格合并组 | `merge_group_save`、`merge_group_dissolve` | `family` `members`；`family` `groupId` |
| 分段字典 | `band_publish` | `productId` `dimId` `kind` `bands` |
| 理论重量 | `theory_weight_save` | `productId` `modelCode` `kgPerMeter` |
| 材质 | `grade_create`、`grade_update`、`grade_aliases` | `code`；`gradeId`；`gradeId` `aliases` |
| 生产厂家 | `mill_create`、`mill_update` | `name`；`millId` |
| 品牌 | `brand_create`、`brand_matching`、`brand_update`、`brand_link`、`brand_unlink` | `millId` `name`；`brandId`；`brandId`；`brandId` `ownerEnterpriseId`；`brandId` |

- 字段的名字和含义就是对应改动类型的字段（见各模块的 `…Change`），契约里摊平放在 `MasterChangeOpBody` 里，都是选填，用不到的不带。
  标识一律是文字；枚举一律小写（模块里不分大小写）。指大类可以给 `categoryId`，也可以给 `categoryCode`（同一张单里新建的大类只能用编码）。
- 建草稿、改草稿时只查形状：种类认不认识、必给的字段在不在、有没有这种操作不认的字段、类型对不对，不对按 2801 拒绝并说明是第几个操作。合不合主数据的规则在影响评估时才知道。
- 分段字典新版本的生效日期就是变更单的生效日期，操作里不许另给 `effectiveDate`。
- 只有三个字段有默认值：`alias_add` 的 `enterpriseId`（不给就是对全部企业生效）和 `fromPending`、`dn_entry_add` 的 `fromPending`（不给按不是处理待归一写法）。别的开关（`enabled`、`steel`、`accepted` 这些）不给就是内容不对，不当成 false。
- 详情里的影响评估（`impact`）、影响评估里的权限影响（`permission`）、回补概览里的批次（`batch`）是“可以没有的字段”：没有时不输出，不是 null。
- 一张单的对象类型取第一个操作的；大类变更（新增大类、品名改归别的大类、大类的启用停用）自动标成“按权限变更管理”。

### 试做和整单生效

影响评估、提交、复核通过各把整张单的操作在一个只回滚的事务里**试做**一遍（`ModuleChangeOpExecutor`，调的是四个模块真的 `apply`，另建了一套不留痕、不发事件的实例），
从各模块自己的变更日志里拿到“改了什么、历史怎么办”，然后回滚。所以评估结果和将来生效时做的是同一套规则；主数据在评估以后又变了，提交和复核时会重新发现。
哪个操作不合规则，报的是那个模块自己的错误码，提示里带“第 N 个操作”，变更单的状态不变。

到生效日期，`MasterChangeScheduler`（默认 30 秒一轮）让 `MasterChangeActivator` 逐张生效：整张单的操作、状态改成已生效、字典版本号、待回补项补上变更日志标识，在一个业务库事务里。
各模块自己的审计、变更日志照常写，`change_ref` 是变更单号，操作人是提交人，复核时间是变更单的复核时间；领域事件在事务提交以后才发。
生效没成（比如主数据在复核以后又被改了）整单回滚，状态仍是待生效，原因记在 `apply_error`（详情接口能看到），按 1、2、4……分钟退避重试，最长 1 小时；SM-25 没有“生效失败”这个状态，没有另加。
多个实例同时跑没关系：状态条件更新只有一个成功。

配置项：`sdp.masterdata.change.activation.enabled`（默认 true）、`sdp.masterdata.change.activation.interval`（默认 30s）。

### 大类变更按权限变更管理（MD-32）

规则在 `PermissionImpactRules`，纯函数：

- 受影响的厂家：对涉及的大类（被改的和去向的）现在有有效资格的厂家，逐家列出自产品名、变更前后的资格大类。按自产品名迁移——自产品名被移到别的大类，资格跟着品名走；原大类里还有别的自产品名（或者一个都没被移走）时原大类保留。
- 失去范围〔自行决定，待确认〕：迁移以后有一个现有的资格大类既不保留也没有去向，或者一个资格大类都没有了。有这样的厂家，提交和复核都按 3806 拦住，提示里写是哪家。只是看不到被移走的别家品名算范围缩小，列出来、不拦。
- 提交时要勾“已核对权限影响评估”（3808）；生效日期不能早于“今天 + 公示期”（3807，提交和复核时各判一次），公示期读参数 `other.categoryChangeNoticeDays`。
- 影响评估里资格大类给的是编码，页面用品类树对成名称。

“哪些厂家有资格、哪些下游申报了这些大类”是模块里的小接口 `MasterChangeAudience`（主数据模块不能依赖企业模块）。业务后台里的实现是 `QualificationMasterChangeAudience`：
厂家侧把已通过的资格逐页走一遍、逐家问 `QualificationScopeQueries.ownCategoriesOf`（有效与否以它为准）；下游侧按 `DownstreamAudience` 一批一批走、用 `ListingQueries.declaredByProfileAt` 看申报。
配置项 `sdp.masterdata.change.audience-source`：`enterprise`（默认）；`memory` 时不登记这个实现，退回模块自带的空名单 `InMemoryMasterChangeAudience`，只给测试用。

### 历史数据怎么处理、在不在归一回补范围内

明确的分类规则在 `HistoryRules`（PRD 08 第 1.7 节“历史回补”一组的最后两行、MD-42），一张单取各个操作里最要紧的一种：

| 处理方式 | 哪些操作 |
|---|---|
| 进归一回补批次 | 规格归一引起的：标准规格清单新增规格、给标准规格登记别名或等价写法（待归一写法经处理）、对照表新增公称口径或写法。统计维度模块在变更日志里记成 `BACKFILL` 的才算，这里不另外猜 |
| 默认不重算，可以申请重算 | 启用停用、去掉别名、合并组、取值表新增取值和等价写法、分段发布、理论重量（PV-91、PV-128）。提交时可以勾“申请重算”，别的变更勾了按 3809 拒绝；申请只记在变更单上，执行不在这个任务 |
| 整层开放的回补，按原规则 | 标准化深度调整（MD-11），不进归一回补批次 |
| 一律不重算 | 第二维度的类型改了 |
| 不重算 | 品名改归、大类启停、品名换模板 |
| 不涉及 | 其余的 |

数据池成员变更、待映射数据映射后的回补、补传和更正后的重算不是主数据变更，不经过这里，照旧。

### 归一回补批次

- 复核通过时（不是生效时），给在回补范围内的操作各生成一条待回补项，挂到批次上：晚于今天、并且不早于这张变更单生效日期的第一个回补生效日（`BackfillCalendar`）。
  回补生效日取整周期的首日，周期读参数 `disclosure.backfillFrequency`：默认每旬 1 次，生效日是每月 1 日、11 日、21 日（需求文档 V0.14；每旬 1 次业务方已确认，取旬首日是推断 N-89）；也可以配成每月 1 日，或 1、4、7、10 月 1 日。算法在 `BackfillCalendar`。那一天的批次已经开始执行了就挂到再下一个。
  这里算的是全平台的回补生效日；整周期配得比旬粗的大类只在同时是它的整周期首日的那个回补生效日回补（推断 N-89），这一条在批次执行时按大类判断，留给 T-M4-10（OQ-204）。
- 页面最上面一栏（`getNormBackfillOverview`）给下一个回补生效日、周期、最小回补批量（`disclosure.minBackfillBatch`）、k、这个批次现在的待回补项数。
- 只有查询：概览、批次列表、一个批次的待回补项和结果。**没有、也不要加“提前回补”“单项强制回补”的入口**（MD-42），有测试看着。
- 给 T-M4-10（批次的执行）的约定：按 `norm_backfill_item.dim_log_id` 找统计维度变更日志的那一条；`dim_log_id` 为空说明变更还没生效（接口里 `changeActivated` 为 false），这一批要跳过、留到下一批（`carried_from_batch_id` 记是从哪一批带过来的）；
  批次的状态和结果列由它写；逐个历史格子的结果表归它。

### 字典版本号

九种字典各有一个版本号（`DictType`：`category`、`material`、`mill`、`region`、`enum`、`dimension-templates`、`bands`、`units`、`dimension-values`），写法“年.月.当月第几版”。
变更单生效时，它的操作涉及哪几种字典（`ChangeOpKind.dicts()`），这几种就在同一个事务里各出一个新版本，记下是哪张变更单带来的。

给 T-M1-06（字典接口与缓存）用的入口是 `DictVersions`（已经是 Bean）：`current(type)`、`all()`、`changedSince(type, 版本号)`、`history(type, limit)`，都是点查。
地区和枚举两种字典现在没有人给它们出新版本（地区与标准仓库不走变更单，枚举在代码里）：要出的时候在改动的那个业务库事务里调 `DictVersionService.bump`。

### 通知和审计

通知只用通知组件里已经登记的事件：提交时给主数据管理员 `OP_MASTER_DATA_TASK_PENDING`（和提交同一个事务）；大类变更复核通过后给受影响的厂家 `UP_SCOPE_CHANGE_PROGRESS`、
给申报了这些大类的下游 `DN_CATEGORY_TREE_CHANGE_CONFIRM`，生效后再给厂家发一次 `UP_SCOPE_CHANGE_PROGRESS`；分段发布复核通过后给有这个品名所在大类资格的厂家 `UP_DISCLOSURE_GRAIN_NOTICE`。
复核通过和生效以后的通知不在那个事务里发，变更单上有“还没发完”的标记，中途失败的下一轮接着发，幂等键不变。

审计：提交、复核通过、驳回、撤回、生效各一条 `MASTER_DATA_CHANGE`（对象 `MASTER_CHANGE`，带变更单号）；草稿阶段的保存、评估、放弃不留痕。生效时四个模块自己的留痕照常。

### 页面接口

都在 `/api/biz/admin` 下，契约里的结构以 `MasterChange`、`NormBackfill` 开头。

| 接口 | 做什么 |
|---|---|
| `GET /master-changes` | 变更记录，从新到旧，可以按状态筛，键集分页 |
| `POST /master-changes` | 建草稿 |
| `GET /master-changes/{changeId}` | 详情：操作内容、影响评估、原因、复核意见、生效没成的原因 |
| `POST /master-changes/{changeId}` | 改草稿（带修订号） |
| `POST /master-changes/{changeId}/discard`、`/assess`、`/revise`、`/submit`、`/approve`、`/reject`、`/withdraw`、`/reopen` | 上面那张转换表里的各个动作 |
| `GET /norm-backfill` | 归一回补概览 |
| `GET /norm-backfill/batches` | 批次，回补生效日从新到旧 |
| `GET /norm-backfill/batches/{batchId}/items` | 一个批次的待回补项和执行结果 |

### 错误码（x8xx 子段的 01 至 19）

| 编号 | HTTP | 含义 |
|---|---|---|
| 2801 | 400 | 变更单的内容不对（提示里写第几个操作、哪里不对） |
| 2802 | 400 | 生效日期不对（必填，不能早于今天） |
| 3801 | 404 | 变更单不存在 |
| 3802 | 409 | 变更单现在的状态不能这样操作 |
| 3803 | 409 | 变更单已经被处理过或者改过（修订号对不上、并发） |
| 3804 | 409 | 只有起草人可以做这个操作 |
| 3805 | 409 | 提交人不能复核自己的变更 |
| 3806 | 409 | 有厂家会失去范围，不能提交 |
| 3807 | 409 | 生效日期没有留出公示期 |
| 3808 | 409 | 要先确认已经核对权限影响评估 |
| 3809 | 409 | 这张变更不能申请重算历史数据 |
| 3810 | 404 | 回补批次不存在 |

### 查询走不走索引

`MasterChangePlanIT` 在临时表上造 6000 张变更单、60 个批次、1.2 万条待回补项、每种字典 200 个版本，看每一条语句的执行计划和用时，结果在 `docs/dev/acceptance/T-M1-05/plan.txt`。
全部走主键或索引，扫描行数都在预算内。p95：变更记录一页 2.8 毫秒、详情 1.3、回补概览 2.6、待回补项一页 4.9、定时任务一轮 2.3；提交 8.2、复核通过 22.0、到期生效 12.0（这三个是用替身执行器量的，不含四个模块自己写库的时间）。

### 测试

- 单元测试：状态和转换对照 SM-25（`MasterChangeTransitionTest`）、操作内容的形状（`ChangeJsonTest`）、历史处理的分类（`HistoryRulesTest`）、权限影响和失去范围（`PermissionImpactRulesTest`）、
  回补生效日（`BackfillCalendarTest`）、版本号的写法（`DictVersionLabelTest`）、错误码（`MasterChangeErrorCodeTest`）。
- 集成测试连真的 TiDB，用和正式表结构相同的临时表（`it_mdc_` 开头，照迁移脚本建，跑完删掉），四个模块的入口换成替身：`MasterChangeServiceIT`（每个状态下每个不允许的操作、并发复核和并发生效、
  生效失败回滚和退避、大类变更、通知、待回补项挂批次、字典版本号）、`MasterChangePlanIT`（性能自检）。
- `sdp-biz-api` 的 `MasterChangeApiTest` 把应用起起来走真的 HTTP，用正式表和四个模块真的入口：真正生效的只有一件事——给方矩管“50*100”登记一个只对测试企业 9605101 生效的别名，
  变更单的对象都以 `IT_T_M1_05` 开头，跑完把变更单、待回补项、别名、变更日志删掉，字典版本号退回原来的。这个测试把定时任务关了、钟由测试拨，生效日期填的是明天，别处的定时任务不会碰这几张单。
- `MasterChangeAudienceWiringTest` 看默认配置下受众接的是企业模块；`QualificationMasterChangeAudienceTest` 是适配器的单元测试。
- 二十八种操作逐种在真库上执行，分两层：
  - `MasterChangeModuleOpsIT`（`sdp-masterdata`）：把四个模块的 26 张表按迁移脚本原文建成 `it_mdc_ops_` 开头的临时表、灌同样的初始数据，用正式的 `ModuleChangeOpExecutor` 和四个模块真的改动入口，
    每一种操作都从草稿走到生效：试做以后 26 张表逐行比一行不变；生效以后变了的表正好是这种操作该动的那几张，再看具体的行、变更日志、字典版本号、留痕、待回补项。
    加一种操作要在这个测试里登记怎么测，不登记有一条测试会红。
  - `MasterChangeModuleOpsApiTest`（`sdp-biz-api`）：真的应用、正式的表。二十八种每一种都经页面接口试做一次，前后把 26 张主数据表和字典版本号的两张表逐行比；
    真的生效只落在测试自己建的对象上（名称以“集成测试T线”开头、牌号以 `ITT05-` 开头），共十九种；剩下九种只试做——新增大类、修改大类、调整受理范围（九个大类各条线都在读）、
    公称通径对照表和合并组的四种（全平台共用、不分品名）、品牌关联和解除关联（要有有效厂家资格的企业，只有种子企业有）。每个用例前后清干净、字典版本号退回，结束时逐行比过和开始时一样。
    生效日期填的是后天（大类变更是今天加公示期再加一天）、定时任务关着。
- 测试用的企业标识在 9605000 至 9609999 里。

## 披露判定内核

`backend/sdp-disclosure`（包 `com.sdp.disclosure`）是披露判定的纯函数库（T-M4-04）：给它一个单元格里各家企业的贡献和一套门槛，它说这个格子能不能披露、能披露的话给上游看什么。它不连数据库、不读参数中心、不记日志、不依赖别的模块，同样的输入永远得到同样的输出。合并上卷（T-M4-05）、查询执行器（T-M4-07）、价格聚合（T-M4-08）、归一回补（T-M4-10）都调它，判定的口径只在这里写一遍。

### 怎么调

入口是 `DisclosureKernel` 的静态方法。引擎的正常流程分步调，中间插进它自己的步骤：

```java
DisclosureParams params = …;                                  // 从参数中心读出来填，见下面的对应表

PoolVerdict pool = DisclosureKernel.judgePool(有效企业数, params);   // 第 3、5 步：不少于 N_min
CellContributions sales = CellContributions.of(Measure.salesTonnage(), 各企业的销量);   // 第 6 步第一级的结果
CellStats stats = DisclosureKernel.aggregate(sales);           // 第 6 步第二级：合计、贡献企业数、最大值、前两大之和
Verdict verdict = DisclosureKernel.judge(stats, params);       // 第 7 步
// 第 8、9、9a 步由引擎做（已有，见“合并、上卷与补充屏蔽”一节）：用 CellContributions.combine(…)、a.minus(b) 得到新格子的贡献，再回到 aggregate、judge
Verdict days = DisclosureKernel.judgeDerived(List.of(库存的结果, 销量的结果));   // 第 10 步
// 第 11 步由引擎做
CellDisclosure shown = DisclosureKernel.present(stats, 最后的结果, params);     // 第 12 步
```

只有一个格子、不用合并时，`DisclosureKernel.disclose(sales, params)` 一次做完第 6、7、12 步。

### 入参

- `EnterpriseContribution(enterpriseId, amount)`：一家企业在一个格子、一个度量上的净贡献，`BigDecimal`。可以是负数（退货冲红）。
- `Measure`：度量。销量、库存量、有价销量（`MeasureKind`）各算各的；吨位和数量各算各的，不同的数量单位也各算各的（`Metering`）。
- `CellContributions`：一个格子在一个度量上的全部贡献。建的时候同一家企业的多行先相加，净额为零的企业去掉。`combine` 把几个格子按企业相加（合并、上卷、“其他（合并披露）”用），`minus` 按企业相减（上级地区减去可见下级、回补前后的差用）；度量不同的合不到一起，会报错。
- `DisclosureParams`：全部门槛。**内核里没有默认值**，门槛只能来自参数中心；取值讲不通（k 小于 2、k 大于 N_min、k_价小于 k、优势度 1 大于优势度 2、优势度不在 1 到 100 之间、吨位修约不是整数吨、区间表不是升序）当场报错，不出任何结果。

`DisclosureParams` 的九个字段和参数中心登记的九个参数一一对应，类型就是 `ParamSnapshot` 取出来的类型，照着填：

| 字段 | 参数编码（`DisclosureParams.ParamCodes`） | `PlatformParams` 的常量 | 怎么取 | 默认值 |
|---|---|---|---|---|
| `nMin` | `disclosure.nMin` | `DISCLOSURE_N_MIN` | `intValue` | 20 |
| `k` | `disclosure.k` | `DISCLOSURE_K` | `intValue` | 5 |
| `dominance1Percent` | `disclosure.dominance1` | `DISCLOSURE_DOMINANCE_1` | `intValue` | 50 |
| `dominance2Percent` | `disclosure.dominance2` | `DISCLOSURE_DOMINANCE_2` | `intValue` | 80 |
| `tonnageRounding` | `disclosure.tonnageRounding` | `DISCLOSURE_TONNAGE_ROUNDING` | `choice`（选项的编码 `"1"`、`"10"`、`"100"`） | `"1"` |
| `contributorBands` | `disclosure.contributorBands` | `DISCLOSURE_CONTRIBUTOR_BANDS` | `intList`（各区间的下界） | 5、10、20、50 |
| `kPrice` | `price.kPrice` | `PRICE_K` | `intValue` | 8 |
| `priceDominance1Percent` | `price.dominance1` | `PRICE_DOMINANCE_1` | `intValue` | 50 |
| `priceDominance2Percent` | `price.dominance2` | `PRICE_DOMINANCE_2` | `intValue` | 80 |

```java
ParamSnapshot s = paramReader.snapshot();
DisclosureParams params = new DisclosureParams(
        s.intValue(PlatformParams.DISCLOSURE_N_MIN), s.intValue(PlatformParams.DISCLOSURE_K),
        s.intValue(PlatformParams.DISCLOSURE_DOMINANCE_1), s.intValue(PlatformParams.DISCLOSURE_DOMINANCE_2),
        s.choice(PlatformParams.DISCLOSURE_TONNAGE_ROUNDING), s.intList(PlatformParams.DISCLOSURE_CONTRIBUTOR_BANDS),
        s.intValue(PlatformParams.PRICE_K),
        s.intValue(PlatformParams.PRICE_DOMINANCE_1), s.intValue(PlatformParams.PRICE_DOMINANCE_2));
```

一次查询从头到尾用同一份快照填出来的同一个 `DisclosureParams`。内核不能依赖 `sdp-common`，这张表靠 `ParamCodesMatchPlatformParamsTest` 核对：它读 `PlatformParams.java` 的源文件，编码、类型、默认值有一样对不上就红。

别的参数不在这里：最细时间和地区粒度、整周期是查询形态校验的事（T-M4-06）；最小回补批量（`disclosure.minBackfillBatch`）由回补（T-M4-10）自己读了填进 `CellThresholds`；价格修约（`price.rounding`）、其他品牌构成、覆盖率区间由价格聚合（T-M4-08）自己读，取整可以用 `RoundingRule.ofStep(选项的编码)`。数量的取整精度按品名配置，没有登记成参数，由调用方给 `RoundingRule`。

### 出参

- `PoolVerdict(sufficient, shortfall)`：池够不够 N_min，不够时差几家（池里有几家是厂家自己选的，可以告诉它）。
- `CellStats`：四个精确的量。**只在引擎内部和预聚合的存储里用**，不放进给上游的响应、导出、日志、审计；`toString` 不带数值。它没有“两份合成一份”的方法，合并以后的格子只能回到 `CellContributions.combine` 重新聚合。预聚合存下来的四个量可以直接建成 `CellStats` 再判，建的时候会检查四个量互相对不对得上。
- `Verdict`：`DISCLOSABLE` 或 `SUPPRESSED`，没有原因、没有差几家。
- `CellDisclosure`：给上游看的样子，只有两种。`Shown(value, contributorBand)` 是取整以后的数和企业数区间（区间可能没有）；`Masked` 什么都不带——没有数值、没有企业数、没有原因，样本不足、占比过高、被后面的步骤改成不单独显示，出来的是同一个对象，分不出来。

### 判定顺序和 PRD 08 第 1.1 节的对照

| 步骤 | PRD 写的 | 归谁 | 内核里是什么 |
|---|---|---|---|
| 1 | 身份与订阅 | 查询执行器的入口（T-M4-07），订阅和资格在 M3 | 没有 |
| 2 | 查询形态 | T-M4-06 | 没有 |
| 3 | 数据池不少于 N_min | 按业务日期数当日生效的成员归 T-M4-07 | `judgePool`：只做“不少于 N_min”的比较 |
| 4 | 可见范围 | T-M4-06 | 没有 |
| 5 | 品类有效池不少于 N_min | 数各大类有效池的家数归 T-M4-06 | `judgePool`，同第 3 步 |
| 6 | 两级聚合 | 第一级（在分析库里取“单元格 + 企业”）归 T-M4-07 | `aggregate`：第二级 |
| 7 | 门槛判定 | 内核 | `judge`（量，用 k）、`judgePrice`（价格，用 k_价）、`judgeAgainst`（给定门槛） |
| 8 | 合并与上卷 | T-M4-05（走哪条路径、合哪几个格子） | `CellContributions.combine`，合完回到第 6、7 步 |
| 9 | 补充屏蔽 | T-M4-05 | 同上；“合计可见”“最小的可见项”由引擎看 |
| 9a | 地区方向的追加屏蔽 | T-M4-05 | `CellContributions.minus` 得到差值的贡献，差值照样用 `judge` 判 |
| 10 | 比率类指标 | 算比率的数归引擎（T-M4-05、T-M4-07） | `judgeDerived`：任一操作数屏蔽则屏蔽。只判不算 |
| 11 | 时间序列用同一层级 | T-M4-05、T-M4-07 | 没有 |
| 12 | 展示处理 | 内核 | `present`（取整、企业数区间）、`presentContributorBand`（只给区间） |
| 13 | 留痕 | 查询审计（T-M4-11） | 没有。内核不记任何东西 |

顺序由调用方保证；内核把得住的只有两处：`present` 出数之前会按门槛再判一次，调用方说“可以披露”而聚合结果过不了门槛的照样屏蔽——后面的步骤只能把格子从“可以披露”改成“不披露”，改不回来；`judgePrice` 要传进量的最后结果，量被屏蔽的格子价格一并屏蔽。

### 判定的口径

- 贡献企业数小于 k 屏蔽，等于 k 就过（PV-02）。贡献企业数只数净额不为零的企业。
- 最大一家占比大于优势度 1、或前两家合计占比大于优势度 2 屏蔽，正好等于就过（PV-03）。用乘法比（最大值 × 100 和 合计 × 优势度），不做除法，没有精度损失；判定用没取整的数。
- 销量和库存各调一次，互不影响（PV-05）；吨位和数量也是（PV-89）。
- 价格（PV-50 至 PV-53）：`judgePrice` 用有价销量的贡献、k_价和两个价格优势度，量被屏蔽则价格屏蔽；价格被屏蔽不改量的结果。有价销量的合计不披露，`present` 遇到它会报错，只能用 `presentContributorBand` 给有价企业数的区间。均价怎么算、其他品牌、覆盖率、闸口都归 T-M4-08。
- 取整只在展示时做，取到单位的整数倍，正好在中间的四舍五入。PRD 只写了“取整到 1 吨”，四舍五入是这里定的。
- 企业数只给区间（UP-51）。区间和门槛凑在一起会露出精确家数时（比如 k 调到 9 而第一档还是 5–9，能露出来的格子落在这一档的只可能是 9 家），**整张表都不给区间**，数值照给：只对那一档不给的话，“没有区间”本身就说明了家数。
- 有负数贡献时 PRD 没有写，取严的一边：净额为负的企业算贡献企业；合计不是正数的格子屏蔽；最大一家、前两家按绝对值取，占比的分母是合计。没有负数时和 PRD 的写法完全一样；有负数时，内核放行的格子按“分子分母都带符号”“分子分母都按绝对值”两种读法也都放行，反过来不一定（穷举测试里逐个比过）。
- 没有数据的格子（没有企业、或者全是零）按屏蔽处理，不显示 0。

### 测试

都是单元测试，不用数据库，`./mvnw -o -pl sdp-disclosure -am test` 十来秒跑完。

- `ThresholdBoundaryTest`、`NegativeContributionTest`、`MeasureSeparationTest`、`PriceJudgmentTest`、`PresentationTest`：每个门槛的两侧和各种特殊情形。
- `ExhaustiveJudgmentTest`：0 到 6 家企业、每家从八个数里取一个的全部 299,593 种输入，各判 75 组门槛，和测试里另写的一份参考实现逐个比。参考实现用整数、先排序再取前两个、照 PRD 的句子一句一句判，和内核不共用代码。带负数的一组还检查内核不比另外两种读法宽。
- `RoundingRuleTest`、`ContributorBandsTest`：同样有穷举对照。
- `CellContributionsTest`：合并、相减以后重新聚合。
- `UsS06AcceptanceTest`：US-S06 的验收标准和附录 C 的反推用例里落在内核的部分。
- `ParamCodesMatchPlatformParamsTest`：上面那张对应表。

## 上传设置与粒度

T-M2-03。经销企业的企业管理员按来源系统设置销售数据的上传粒度（行级、日汇总），切换按业务日期生效，有频率限制；另有按业务日期取粒度的只读入口（给开放接入网关和后面的上传任务用）和给 ERP 查上传设置的开放接口 `GET /openapi/v1/settings`（第二步接进了网关）。第二步还加了**规格写法声明**（PRD V1.3）：企业声明焊管、镀锌管只写数值的规格报的是公称口径还是外径，和给规格归一用的只读入口。代码在 `sdp-access` 的包 `com.sdp.access.setting`，和接入应用一样只依赖 `sdp-common`、`sdp-ports`。`sdp-downstream-api`（包 `com.sdp.app.downstream.uploadsetting`，粒度四个接口、声明三个接口）引用它；到期生效的定时任务在 `sdp-biz-api` 里跑；开放接口在 `sdp-open-gateway`。

“来源系统”就是接入应用上登记的来源系统（`access_app.source_system`，一个环境里一个来源系统一个应用）。企业在一个环境里建了哪些应用，这个环境里就有哪些来源系统可以设粒度；应用停用了也能设〔自行决定〕。正式环境和沙箱环境各设各的〔自行决定〕。

**没有做**的：上传时“粒度不符”（开放接口的 3004）的执行（上传接口是 T-M2-04 的事，办法见“按业务日期取粒度”）；价格上传的开关和范围（T-M2-05，位置留好了，见“给 ERP 的上传设置查询”）；规格归一用上声明（T-M2-09，`SpecNormalizer` 没有动）；运营对单家企业确认的写法和声明谁优先、已经在待归一队列里的行怎么办（N-92，OQ-225）；声明出现在开放接口里（N-93，OQ-223）；“连续维度的取值方式”不做成设置（OQ-220）；上传设置页的前端（T-M2-23，这里只有契约、生成的接口代码和 mock）；入驻步骤“上传设置”的完成标记（OQ）；造数。

### 表

迁移脚本 V230，一张表 `upload_grain_switch`，在 `sdp_biz`。一次切换一行：哪家企业、哪个环境、哪个来源系统、从什么粒度切到什么粒度、生效业务日期、状态、谁什么时候提交的、谁什么时候撤销的、什么时候标成已生效的。

- 没有切换过的来源系统没有行，粒度是行级（`UploadGrain.INITIAL`）〔自行决定：原型上新登记的来源系统默认行级〕。
- `pending_marker`：待生效时是 1，别的状态是空。唯一索引 `(enterprise_id, env, source_system, pending_marker)` 保证一个来源系统同时最多一条待生效的（空值不参与唯一），两个人同时提交只有一个插得进去。
- 按企业查的四条语句写了索引提示（指明用上面这个唯一索引）：一家企业的行在表里占得多的时候，优化器按代价算宁可扫全表，`UploadGrainQueryPlanIT` 查出来的。

数据库账号：`sdp_biz` 对业务库本来就能读写；`sdp_downstream` 加了一条表级授权（`deploy/init/tidb/90-table-grants.sql` 末尾）：`upload_grain_switch` 能查、插、改，不给删除。第二步给 `sdp_gateway` 加了这张表的查询（只读，给开放接口用）。`sdp_upstream` 没有授权。`UploadSettingGrantsIT` 用各个账号实际连库核对。

### 状态机

照 PRD 04 的 SM-10，三个状态：待生效（`PENDING`）、已生效（`ACTIVE`）、已取消（`CANCELLED`）。转换只有三条，写在 `UploadGrainSwitchStateMachine` 里，`UploadGrainSwitchStateMachineTest` 逐条对着：

| 从 | 做什么 | 到 | 谁做 |
|---|---|---|---|
| （无） | 提交粒度切换 | 待生效 | 企业管理员 |
| 待生效 | 到生效业务日期 | 已生效 | 系统（到时间执行） |
| 待生效 | 生效前取消 | 已取消 | 企业管理员〔自行决定：SM-10 没写谁取消〕 |

- 别的转换报 3942（已取消的再撤销、已生效的撤销）。改状态都是带条件的更新：撤销比着“待生效而且生效业务日期晚于今天”，标成已生效比着“待生效而且生效业务日期不晚于今天”，被别的操作抢先了报 3943。
- **某个业务日期用哪种粒度不靠定时任务**：一律按没取消的切换的生效业务日期判断（`UploadGrainTimeline`），业务日期在生效业务日期之前用原粒度，当天和之后用新粒度（DN-82、DN-84）。任务晚几分钟只是状态晚几分钟标成已生效、通知晚几分钟发。
- 所以到了生效业务日期、任务还没来得及标的那几分钟里：新粒度已经在用；这条切换不能撤销了（3948）；页面上不再把它当“待生效的切换”；这个来源系统暂时提交不了新的切换（3946），最多等任务一个间隔。
- **到期生效**：`UploadGrainActivator.activateDue` 把到了生效业务日期的待生效切换标成已生效，逐条留痕（记在系统任务 `upload-grain-activate` 名下，替这家企业做的），正式环境的发通知“粒度切换生效提醒”（`NotifyEvent.DN_GRAIN_SWITCH_EFFECTIVE`，给企业管理员和接口对接员，变量是生效业务日期）。沙箱环境的只留痕不发通知〔自行决定：通知的内容分不出环境，沙箱的切换发出去会让人以为正式环境变了〕。`UploadGrainScheduler` 按 `sdp.access.setting.activate-interval` 定时调它，只有 `sdp-biz-api` 配了（5 分钟），别的应用不配就不跑；多个实例一起跑没关系，靠带条件的更新只有一个改得动，通知在同一个事务里发布，改不动的不发。
- 提交、撤销不发通知：PRD 08 第 8 节里和粒度切换有关的通知事件只有“粒度切换生效提醒”一条。

### 规则

- 生效业务日期不早于明天（DN-84，3944）。“今天”“明天”都按东八区算。
- 切换后的粒度要和生效业务日期那天本来用的不一样（3945）。
- 一个来源系统同时只有一条待生效的切换（3946）；要改先撤销。
- **频率限制**（N-09）：同一个企业、同一个环境、同一个来源系统，一个自然月里最多提交参数规定的次数（3947）。参数是 `ingest.granularitySwitchPerMonth`（PRD 08 第 7.2 节“粒度切换频率”，默认每月 1 次），每次提交时从参数中心读（`ParamReader`）。按**提交时间**所在的自然月算，**撤销了的也算**〔自行决定：不然可以靠反复提交又撤销绕过限制〕。两个人同时提交时，插入以后在同一个事务里再数一遍，超了整个回滚。
- 留痕：提交、撤销、到期生效各一条 `UPLOAD_SETTING_CHANGE`（先留痕再动手），对象是这条切换，记环境、来源系统、原粒度、新粒度、生效业务日期、状态的前后值。
- 权限照 PRD 01 第 3.4 节“上传粒度切换”（`Feature.DN_UPLOAD_GRAIN`）：企业管理员能操作，数据管理员、接口对接员只能看，只读成员进不来。企业标识只取登录态；别的企业的切换按不存在处理（3941）。上游看不到（PV-60）：这些接口只在下游经销端，上游的账号对这张表没有授权。

### 错误码

x9xx 段的 40 至 59 归这里，现在用到 3940 至 3952，定义在 `UploadSettingErrorCode`：

| 码 | HTTP | 什么时候 |
|---|---|---|
| 3940 | 404 | 这家企业在这个环境里没有这个来源系统 |
| 3941 | 404 | 没有这条粒度切换（或者不是本企业的） |
| 3942 | 409 | 状态机不允许的转换 |
| 3943 | 409 | 带条件的更新没改动（被别的操作抢先了） |
| 3944 | 400 | 生效业务日期早于明天 |
| 3945 | 400 | 切换后的粒度和那天本来用的一样 |
| 3946 | 409 | 这个来源系统已经有一条待生效的切换 |
| 3947 | 409 | 这个来源系统本月的切换次数到上限了 |
| 3948 | 409 | 已经到了生效业务日期，不能撤销 |
| 3949 | 400 | 没有写明环境、来源系统、粒度或生效业务日期（服务被直接调用时；页面接口缺字段报 2002） |
| 3950 | 400 | 这个品名不能声明规格写法（只有焊管、镀锌管） |
| 3951 | 400 | 选的品名的声明已经是要改成的那一种（“与当前声明相同，无需保存”） |
| 3952 | 409 | 规格写法声明刚被别的操作改过（两个人同时改同一个品名，后到的） |

### 页面接口

下游经销端“上传设置”页（PG-D05），契约里 `UploadSetting` 开头的四个操作，都在 `DownstreamUploadSettingController`：

| 接口 | 做什么 | 权限 |
|---|---|---|
| `GET /api/downstream/upload-settings/grain?env=` | 一个环境里各来源系统今天的粒度、现在的粒度从哪天起用的、待生效的切换、本月已提交几次、现在能不能提交；外加最早能选的生效业务日期和每月上限 | 看 |
| `GET /api/downstream/upload-settings/grain/switches?env=&sourceSystem=&cursor=&pageSize=` | 切换记录，新提交的在前，键集分页 | 看 |
| `POST /api/downstream/upload-settings/grain/switches` | 提交切换 | 操作 |
| `POST /api/downstream/upload-settings/grain/switches/{switchId}/cancel` | 撤销还没生效的切换 | 操作 |

没有切换过的来源系统，“现在的粒度从哪天起用的”取登记这个来源系统（创建应用）的那一天〔自行决定〕。

### 按业务日期取粒度（给网关和上传任务）

`UploadGrainReader`，只读，不看登录态，企业标识由调用的一方给（网关从验签通过的应用上取）：

```java
UploadGrain grain = reader.grainAt(enterpriseId, env, sourceSystem, bizDate);   // 这个业务日期用哪种粒度
UploadGrainTimeline timeline = reader.timeline(enterpriseId, env, sourceSystem); // 一批里有多个业务日期时取一次，再逐个 timeline.grainAt(bizDate)
```

- 一次按“企业、环境、来源系统”走索引的查询，读的是这个来源系统没取消的全部切换（每月最多一次，一年十几行）。
- 它不核对这个来源系统有没有应用（网关验签时已经知道）；没有切换过的一律是行级。
- 要缓存的话：对不晚于今天的业务日期，结果只会在有人提交、撤销切换时变，而提交的切换最早明天生效、撤销只能撤还没到生效业务日期的，所以**不晚于今天的业务日期的粒度当天之内不会变**；晚于今天的业务日期不能用缓存。
- 切换日前后的边界测试在 `UploadGrainTimelineTest`、`UploadGrainServiceIT`（“切换日前一天是原粒度，当天和后一天是新粒度，不等任务跑”“切过去下个月又切回来”）。

### 给 ERP 的上传设置查询（开放接口）

`GET /openapi/v1/settings`（US-D09 第 7 条，需求文档 12.2），第二步照“开放接入网关”一节的“怎么加一个开放接口”接进了网关：契约在 `contracts/open/sdp-open-gateway.yaml` 末尾（`openGetUploadSettings`，结构名 `OpenUploadSetting` 开头），控制器是 `sdp-open-gateway` 的 `UploadSettingController`。

- 没有入参。企业、环境、来源系统都取自验签通过的应用，请求里带什么都不看。
- 返回的字段照原型 `downstream/api-docs.html` 的“上传设置查询”：`sourceSystem`、`grain`、`grainEffectiveFrom`、`pendingSwitch`（`toGrain`、`effectiveDate`；没有时明写 null）、`priceUpload`（`enabled`、`scope`、`defaults`；没有开启时后两个是 null）。到了生效业务日期、任务还没标成已生效的切换不算“尚未生效”，`grain` 已经是新粒度。
- **没有放规格写法声明**（需求文档 N-93 待确认，OQ-223）。原型里标“v1.2 计划”的 `reporting`（报送达标）也没有。
- `priceUpload` 通过小接口 `UploadSettingPriceLookup` 取，默认实现恒返回“未开启”。**价格上传的开关和范围没有做**，T-M2-05 做的时候声明一个这个类型的 Bean 就替换掉默认的，开放接口不用改。
- 错误码只用开放接口已有的：验签 1001、1002，限流 4001，企业状态 3002 等都由网关的过滤器给。已暂停的企业能查（不是上传数据的接口）。验签通过以后应用恰好被删了，答 1001〔自行决定：模块里的 3940 不漏给对方〕。
- 网关怎么用到 `com.sdp.access.setting`：经 `com.sdp.access.gateway.UploadSettingGatewayReader`（放在网关本来就能用的那个只读包里，返回的是这个包自己的类型）。架构规则没有放宽，新加了一条：`access.gateway` 包对上传设置只能用 `UploadSettingQueryService` 和它返回的值（`UploadSettingPrice`、`UploadGrain`），不能用改设置的类和数据访问类；`SdpArchRulesTest` 里有两个故意违规的例子。
- 网关的账号读两张表：`access_app`（T-M2-02 已有授权）和 `upload_grain_switch`（第二步加的 SELECT）。
- 接口文档里“一个对象或者 null”的字段：字段上标 `@Schema(types = {"object", "null"})`，`OpenNullableRefDocConfiguration` 把生成的文档改成“这个结构或者 null 任选其一”，和契约的写法一致。以后别的开放接口有这样的字段照这个办法。

### 规格写法声明

第二步（DN-131、PV-131；PRD V1.3 的 US-D36、PG-D05 的“规格写法声明”）。企业声明本企业焊管、镀锌管只写数值的规格报的是什么：自动识别（`AUTO`，默认，没有声明过就是它）、公称口径（`NOMINAL`）、外径（`OUTER_DIAMETER`）。

**以下四点业务方 2026-12-01 确认**（需求文档 V0.15 的 DN-131 和 21.15；PRD V1.4 的 US-D36、PG-D05、08 第 3.3 节、09 第 6.4 节第 14 至 17 项；N-91 已由待确认改为已确认）。逐条和实现对过：

| 确认的规则 | 实现在哪 | 对得上吗 |
|---|---|---|
| 1. 按企业设置，焊管、镀锌管各一条，不分来源系统 | 表的唯一键是（企业、环境、品名、第几次变更），没有来源系统一列；能声明的品名只有 `SpecWritingProduct` 的两个；三个接口的入参里没有来源系统；可以两个品名一起设 | 一致 |
| 2. 正式环境、沙箱环境各设各的，沙箱的声明只影响沙箱的数据 | 表里有环境一列；看、改、只读入口都带环境；`SpecWritingReader` 按调用的一方给的环境取 | 一致 |
| 3. 企业管理员和数据管理员都能改，接口对接员只能看 | 权限矩阵里单独的一行“规格写法声明”（`Feature.DN_SPEC_WRITING`，PRD 01 第 3.4 节：操作、操作、只读、不可见）；控制器三处、`SpecWritingService` 三处只认这一行，代码里没有写死“只有企业管理员”；不和上传粒度共用一行（上传粒度数据管理员只能看） | 一致（V1.3 的暂定做法是只有企业管理员能改，2026-12-01 改过来了） |
| 4. “之后上传”按平台收到数据的时间算；改声明后再补传或更正的历史业务日期的数据按新声明归类（残余风险归 N-90，不另加限制） | 保存即生效，生效时间取保存的时间；改声明只往声明表里插一行，不碰任何已入库的数据、不触发重算；`SpecWritingReader.writingAt` 只拿平台收到数据的时间和生效时间比，不看业务日期，也没有另加限制 | 一致。**归一时用上声明还没有做**（T-M2-09），所以“按新声明归类”现在只到只读入口为止 |

- 只读成员：业务方这次没有提到，**暂按看不到，OQ-261**（权限行第四格是不可见，三个接口都是 1102）。
- 看声明的接口返回 `canChange`：当前登录的人能不能改（有“规格写法声明”的操作权限）。数据管理员对上传粒度只能看、对声明能改，页面（T-M2-23）按这个字段决定给不给修改的入口，不用自己再抄一份权限表〔自行决定〕。
- 迁移脚本 V231 开头的注释还写着“暂定做法，待确认”：脚本已经执行，不能再改；以这里为准。

存法：迁移脚本 V231，一张表 `spec_writing_declaration`，只插入：一家企业在一个环境里对一个品名的一次变更一行（第几次变更、原声明、新声明、生效时间、操作人），旧行不改不删；没有行就是自动识别。

- 没有状态机：保存即生效，生效时间就是保存的时间（到毫秒），而且一定晚于同一个品名上一次的（同一毫秒里连着改、几台机器的钟差一点，都往后挪一毫秒）。
- 同一个品名的“第几次变更”唯一：两个人同时改，后到的插不进去，报 3952；两个品名一起设的在一个事务里，要么都存上要么都不存。
- 选的品名里声明已经是这一种的跳过；一个都不用改报 3951。改回自动识别也是一次变更。
- 品名用主数据的品名标识（`md_product.product_id`）。`sdp-access` 不能引用 `sdp-masterdata`，所以焊管、镀锌管的标识（700501、700502，迁移 V78 的初始数据）写死在 `SpecWritingProduct` 里〔自行决定〕；`sdp-downstream-api` 的 `SpecWritingProductGuardTest` 对着库核对这两个标识确实是焊管、镀锌管，而且规格按公称口径归一的品名正好是这两个，主数据改了它会红。
- 留痕：一次保存一条 `UPLOAD_SETTING_CHANGE`（对象类型 `SPEC_WRITING_DECLARATION`），记环境、每个改了的品名的原声明和新声明、生效时间。不发通知（PRD 08 第 8 节没有这样的通知事件）。
- 只经营非钢材的企业页面上没有这一块；后端不认企业经营什么，这样的企业调了接口也只是存了一条用不上的声明〔没有做，见未决问题〕。
- 数据库账号：`sdp_downstream` 对这张表能查、能插入，不能改、不能删；`sdp_gateway`、`sdp_upstream` 没有授权。`SpecWritingGrantsIT` 用各个账号实际连库核对。

页面接口（契约里 `UploadSettingSpecWriting` 开头的三个操作，`DownstreamSpecWritingController`）：

| 接口 | 做什么 | 权限 |
|---|---|---|
| `GET /api/downstream/upload-settings/spec-writing?env=` | 一个环境里焊管、镀锌管现在的声明和生效时间（没有声明过的没有生效时间），焊管在前；`canChange` 说明当前登录的人能不能改 | 看：企业管理员、数据管理员、接口对接员 |
| `POST /api/downstream/upload-settings/spec-writing/changes` | 改声明：环境、品名标识（一个或两个）、改成哪一种；返回改完以后的声明 | 操作：企业管理员、数据管理员；接口对接员 1102 |
| `GET /api/downstream/upload-settings/spec-writing/changes?env=&cursor=&pageSize=` | 变更记录，新的在前，键集分页；不写环境两个环境的都有；状态恒为已生效 | 看：企业管理员、数据管理员、接口对接员 |

只读成员三个接口都是 1102（暂按看不到，OQ-261）。

给规格归一的只读入口 `SpecWritingReader`（T-M2-09 来用；**`SpecNormalizer` 现在没有用它**）：

```java
SpecWriting writing = reader.writingAt(enterpriseId, env, productId, receivedAt);          // 平台收到这批数据的那一刻，这个品名生效的声明
Map<SpecWritingProduct, SpecWriting> both = reader.writingsAt(enterpriseId, env, receivedAt); // 一批里问一次，焊管、镀锌管都取出来
```

- 不看登录态，企业、环境由调用的一方从验签通过的应用上取；`receivedAt` 是平台收到这批数据的时间。
- 收到的时间不早于生效时间（正好相等也算〔开发设计〕）就用这条声明；那一刻还没有声明过的、不是焊管和镀锌管的品名，都是自动识别。所以声明只管之后收到的数据，已经入库的数据的归类不会变（PV-131）。
- 一次查询在“企业、环境、品名、生效时间”的索引上只读一行。过去某一刻的结果以后不会变，可以按“企业、环境、收到的时间”记住；收到的时间比现在晚的不能记。
- 数据处理服务要用它的时候：给处理服务的账号加这张表的 SELECT，架构规则里处理服务对 `sdp-access` 的白名单加上 `SpecWritingReader`、`SpecWriting`、`SpecWritingProduct`（都是 T-M2-09 的事）。

**T-M2-09 接手时照这些做**（第 4 点业务方 2026-12-01 确认，PRD V1.4 的 08 第 3.3 节）：

1. 归一一批数据时，拿**平台收到这批数据的时间**问 `writingsAt`，不拿业务日期。企业、环境取自验签通过的应用：沙箱的数据只用沙箱的声明。
2. 企业改声明以后再补传或更正的历史业务日期的数据，收到的时间在新声明之后，就按新声明归类。这是业务方知道后果以后选的，前后差是残余风险，归 N-90，**不要另加限制**（不要按业务日期挡，也不要去找旧声明）。
3. 已经入库的数据不重新归类：改声明不触发重算、不回补（PV-131）。重算、重放已入库的数据时如果要重新归一，要用这批数据当初收到的时间问，不能用重算时的时间，否则等于按新声明重新归类了。
4. 结构化字段 `nominalSize`、`outerDiameter` 已分别填写的不受声明影响；方矩管、板材不看声明（`writingAt` 对别的品名一律答自动识别）。
5. 还没有定的（不在这次确认里，PRD 08 第 3.3 节写着待确认，需求文档 N-92）：运营只对某一家企业确认的写法（MD-40）优先于企业的声明；企业改声明以后已经在待归一队列里的行不因声明自动放出。这两点 `SpecWritingReader` 都不管，归一的任务自己处理。

### 测试

- `UploadGrainSwitchStateMachineTest`、`UploadSettingErrorCodeTest`、`UploadGrainTimelineTest`：不连库。
- `UploadGrainServiceIT`：真的 TiDB，照迁移脚本建的 `it_ups_svc_` 临时表，时钟可以拨。全部规则、并发、通知、留痕、只读入口的边界、给 ERP 的查询。
- `UploadGrainQueryPlanIT`：`it_ups_perf_` 临时表，一万多行，逐条语句看执行计划和耗时，报告写到 `sdp-access/target/upload-setting-perf-report.txt`。
- `UploadSettingGrantsIT`：正式表，各个账号实际连库。
- `UploadSettingOpenApiIT`（`sdp-open-gateway`）：照 `GatewayOpenApiIT` 的办法起真的网关（真的 TiDB、Redis、RocketMQ），真的签名调 `GET /openapi/v1/settings`。企业标识 9640600 起，Redis 键带 `it:ups:`，主题和消费组带 `IT_UPS_`，后面再带这一次运行的 8 位随机串（每次运行都不同，跑完删掉）。`UploadSettingControllerTest`：不起网关，直接调处理方法（找不到来源系统答 1001、价格上传开启以后的字段、待生效的切换）。
- `SpecWritingServiceIT`：`it_ups_spec_` 临时表，时钟可以拨。声明的全部规则、权限、并发、留痕、变更记录、只读入口的时间边界；另有一条直接看编译出来的类：服务里引用的权限点只有 `DN_SPEC_WRITING`。
- `SpecWritingQueryPlanIT`：`it_ups_sperf_` 临时表，一万六千行，逐条语句看执行计划和耗时，报告写到 `sdp-access/target/spec-writing-perf-report.txt`。
- `SpecWritingGrantsIT`：正式表，各个账号实际连库。
- `DownstreamSpecWritingApiTest`、`SpecWritingProductGuardTest`、`DownstreamSpecWritingPermissionTest`（`sdp-downstream-api`）：声明的三个接口在真的应用上走真的 HTTP；写死的品名标识对着主数据核对；三个接口声明的权限点是 `DN_SPEC_WRITING`（“规格写法声明”和“上传粒度”两行现在一样，走 HTTP 分不出用的是哪一行，所以直接看控制器上的标注）。
- `DownstreamUploadSettingApiTest`（`sdp-downstream-api`）：真的应用、真的 HTTP、替身登录、正式表、应用自己的账号。替身登录的账号固定在两家种子企业上，种子企业没有接入应用，来源系统由测试自己造、自己删。
- `UploadGrainActivateJobTest`（`sdp-biz-api`）：真的业务后台应用里，定时任务装上了、到时间执行的入口在正式表上把到期的标成已生效。
- 测试用的企业标识在 9640000 至 9644999 里。

## 开放接入网关

T-M2-02。经销企业的 ERP 调的开放接口都从 `sdp-open-gateway` 进来，走独立的域名，地址都在 `/openapi/v1/` 下。这一批做的是**所有开放接口共用的那一部分**和一个接口 `GET /openapi/v1/ping`（连通性检查）；字典、上传设置、上传、对账这些接口由后面的任务照“怎么加一个开放接口”接进来：上传设置查询 `GET /openapi/v1/settings`（T-M2-03，见“上传设置与粒度”一节）和字典下发 `GET /openapi/v1/dicts/{type}`（T-M1-06，见“字典接口与缓存”一节）已经接进来，上传、对账还没有。网关因此依赖 `sdp-access`（验签的只读入口、上传设置的只读查询）和 `sdp-masterdata`（只用字典查询的入口），都有架构规则管着。规格以原型“接口文档”页（`docs/prototype/downstream/api-docs.html`）为准，契约在 `contracts/open/sdp-open-gateway.yaml`。

网关的账号 `sdp_gateway` 对业务库只读：它读接入应用和密钥（验签）、企业的板块状态和限流配额、平台参数，不写任何业务表。调用日志它不自己写，攒批发到消息队列，由数据处理服务落库（OQ-184）。网关不引用审计组件。

### 代码在哪

| 包 | 放什么 |
|---|---|
| `com.sdp.app.gateway.open` | 给写开放接口的人用的：`@OpenApi`（声明要哪些检查）、`OpenCaller`（验签通过后的调用方）、`OpenCall`（这次调用：请求体、幂等键、行数、批次号）、`OpenErrorCode`（原型的错误码）、`OpenIngestPublisher`（受理后写消息队列）、`OpenClock` |
| `com.sdp.app.gateway.pipeline` | 过滤器 `OpenApiFilter` 和它用到的：接口登记表、应用凭证的本地缓存、企业状态和配额、来源地址、数行数、调用记录、计数、装配 |
| `com.sdp.app.gateway.redis` | 随机串去重、幂等键、限流用的 Redis 存取（`GatewayStore`），和一个只实现了用到的几条命令的 Redis 客户端 |
| `com.sdp.app.gateway.persistence.biz` | 读企业的板块状态和限流配额（两张表，只读） |
| `com.sdp.app.gateway.web` | 开放接口的控制器：`PingController`、`UploadSettingController`（T-M2-03）、`DictController`（T-M1-06） |
| `com.sdp.common.mq`（`sdp-common`） | 消息队列的最小收发：`MqProducer`、`MqConsumer`，配了 `sdp.mq.name-server` 的应用自动有 |
| `com.sdp.access.gateway`（`sdp-access`） | 给网关的只读入口（T-M2-01 写的）和调用记录在消息里的写法 `AccessCallLogCodec` |
| `com.sdp.app.processor.accesslog`（`sdp-processor`） | 从消息队列里收调用记录，写进调用日志表 |

### 一个请求进来以后发生什么

过滤器按下面的顺序检查，哪一步不过就在哪一步返回，后面的不做。先做便宜的、不用查 Redis 的，验签通过以前不为这个请求花大的代价。

| 顺序 | 查什么 | 不过时 |
|---|---|---|
| 1 | 地址和方法是不是登记过的开放接口 | 2101（HTTP 404）、2102（405） |
| 2 | `X-App-Key`：有没有、格式、库里有没有这个应用 | 1001 |
| 3 | 应用的环境和调用的地址是不是一个环境（配了沙箱域名才查）；应用是不是停用了；有没有还能用的密钥 | 1001 |
| 4 | `X-Timestamp`：没带 2002，不是 13 位数字 2003，和平台时间差得超过参数“时间戳允许偏差” 1003 | |
| 5 | `X-Nonce`：没带 2002，不是 16 至 32 位的字母数字下划线连字符 2003 | |
| 6 | `X-Signature`：没带或者不是 64 位十六进制 | 1002 |
| 7 | 来源地址在不在应用的 IP 白名单里（白名单空着就不限） | 1005 |
| 8 | 请求体的大小：边读边数，超了就不读了 | 2001（HTTP 413） |
| 9 | 验签：现行密钥和并行期里的旧密钥各试一次，恒定时间比较 | 1002 |
| 10 | 随机串在有效期内用过没有（Redis） | 1004 |
| 11 | 限流：一家企业一个环境一个令牌桶（Redis），额度是运营给这家企业单独定的值，没定用平台参数 | 4001，带 `Retry-After` |
| 12 | 幂等键（接口声明了才查）：没带 2002，格式不对 2003；这个键受理过，原样返回第一次的响应，不进处理方法；同一个键的另一个请求还在处理 | 5002，带 `Retry-After: 1` |
| 13 | 企业的板块状态：收数据的接口在已暂停、退出冷静期、已退出时拒收；别的接口只在已退出时拒绝；没有板块状态的企业一律拒绝 | 3002 |
| 14 | 行数（接口声明了数哪个数组才数）：请求体不是合法的 JSON 2004；超过这家企业的单批最大行数 2001 | |
| 15 | 进处理方法 | 处理方法抛的 `BizException` 照统一的错误格式返回 |

要点：

- **签名串**是 `方法 + "\n" + 路径（含查询串，原样）+ "\n" + 时间戳 + "\n" + 随机串 + "\n" + 请求体的 SHA-256（十六进制小写）`，用应用密钥做 HMAC-SHA256，十六进制小写。算法在 `sdp-access` 的 `AccessSignature`，和下游经销端“试算签名”用的是同一个。
- **应用凭证的本地缓存**：密钥解密一次以后留在内存里，不是每个请求都查库、都解密。每隔 `credential-check-interval`（默认 5 秒）用应用的版本号去库里核对一次，变了才重读。所以停用、轮换、改白名单最迟 5 秒生效。核对时库不可用，这个请求返回 5002，不拿旧的凑合。
- **Redis、业务库、消息队列不可用时不放行**：一律 5002（HTTP 503，带 `Retry-After`），对方照原型的说明退避重试。日志里记内部的原因码（5930 Redis、5931 消息队列、5932 业务库、5934 没有主密钥），对外不说。
- **沙箱和正式**：数据进哪个主题只看应用的环境，处理方法传不了主题名，沙箱应用发的数据进不了正式的主题。配了 `sdp.gateway.sandbox-hosts` 以后还多一道：用沙箱域名调的只收沙箱应用，别的域名只收正式应用，串了返回 1001。
- **没有主密钥也能启动**（各应用共用的边界测试要求不处理价格的应用没有主密钥能启动），但解不开应用密钥：启动时打一行 ERROR，所有开放接口返回 5002。部署时网关必须配主密钥。
- 统一的响应结构和别的应用一样：`code`、`message`、`requestId`、`data`。被网关拒绝的请求也带请求追踪号。

### 怎么加一个开放接口

在 `com.sdp.app.gateway`（或者被网关引用的模块）里写一个普通的控制器方法，地址写全（`/openapi/v1/...`），标上 `@OpenApi`。`/openapi/` 下的处理方法没标 `@OpenApi`、没写请求方法、不在 `/openapi/v1/` 下，应用启动失败。

```java
@PostMapping("/openapi/v1/sales/batch")
@OpenApi(acceptsData = true, idempotent = true, rowsField = "items")
@Operation(operationId = "openUploadSales", summary = "上传销售明细")
public ResponseEntity<ApiResponse<OpenUploadAccepted>> upload(OpenCall call) {
    OpenCaller caller = call.caller();          // 哪家企业、哪个应用、哪个环境、来源系统：都来自验签，不来自请求
    byte[] body = call.body();                  // 请求体的原始字节，网关已经读过、验过签
    // ……解析、校验；不合规则抛 new BizException(OpenErrorCode.GRANULARITY_MISMATCH) 这一类
    publisher.publish(caller, "SALES", call.batchNo(), payload);   // 消息队列收下了才返回
    return ResponseEntity.accepted().body(ApiResponse.ok(new OpenUploadAccepted(call.batchNo()), "已受理"));
}
```

- **`@OpenApi` 要声明的**：`acceptsData`（是不是收数据的接口，决定企业暂停时拒不拒）、`idempotent`（要不要幂等键）、`rateLimited`（算不算限流，默认算，只有连通性检查不算）、`maxBodyBytes`（请求体上限；不写时收数据的接口用平台参数“单次批量上限（大小）”，别的 64 KB）、`rowsField`（请求体顶层装明细行的数组叫什么，写了才数行数）。验签、时间戳、随机串、白名单每个开放接口都做，不用声明也关不掉。
- **怎么取调用方**：方法参数写 `OpenCaller` 或者 `OpenCall`。企业标识、应用、环境只能从这里取，请求体和请求头里即使带了也不要用。
- **成功的响应**：返回 `ApiResponse.ok(...)`；要 202 就包一层 `ResponseEntity.accepted()`。声明了幂等键的接口，网关把第一次的响应（状态和内容，64 KB 以内）记 24 小时，同一个键再来原样返回；没有受理成功的（返回的不是 2xx）不记，对方改好以后可以用同一个键重发。
- **出错**：抛 `BizException`，错误码用 `OpenErrorCode`（原型的 1001 至 1005、2001、2005、3001 至 3008）和 `CommonErrorCode` 里原型也有的那几个（2002、2003、2004、4001、5001、5002）。**不要自己编新的对外错误码**：原型没列又确实要的，先提出来。
- **受理后写消息队列**：注入 `OpenIngestPublisher`。同一家企业的消息进同一个队列，消费方按受理的顺序处理。价格这类不该进消息队列的字段，调用前去掉。消息有上限，见下面“没有做的和要知道的”。
- **批次号**：`call.batchNo()` 默认是幂等键；接口另有批次号时用 `call.batchNo(批次号)` 改掉，调用日志里记的就是它。
- **契约和文档**：先在 `contracts/open/sdp-open-gateway.yaml` 里加这个操作（四个签名用的请求头照 ping 抄一遍，要幂等键的再加 `X-Idempotency-Key`；`operationId` 以 `open` 开头，结构名以 `Open` 开头），再写实现。接口文档里的请求头由网关统一补，处理方法不用写。`GatewayOpenContractTest` 逐项比对。
- **字典、上传设置这类已经写在别的模块里的服务**：在网关里加一个薄的控制器调它，不要让那个模块自己认请求头。那个模块要先能被网关引用（不带审计库、明细库的访问代码），并且在架构规则里放行。

### 调用日志

每次调用（通过的和被拒的）记一条技术记录：哪家企业、哪个应用、环境、接口、批次号、行数、HTTP 状态、错误码和固定文案、耗时、请求追踪号。不记请求和响应的内容。

网关把记录放进内存里的队列（最多 1 万条），后台线程攒够 200 条或者过 1 秒发一条消息到 `SDP_ACCESS_CALL_LOG`。队列满了、消息队列发不出去，这些记录丢掉并计数（指标 `sdp.gateway.calllog.dropped`），**不拖慢也不拖垮受理**。所以调用日志在消息队列长时间不可用时会缺。应用标识都对不上的请求没法记到哪家企业名下，只进网关的日志和计数；对得上应用但没通过验签的，每个应用每分钟最多记 60 条，防止有人拿别人的应用标识刷日志。

数据处理服务（`com.sdp.app.processor.accesslog`）从这个主题收，用 `sdp-access` 的 `AccessCallLogWriter` 写进 `access_call_log`，写完才提交消费位置。库写不进去就不提交、隔 5 秒再来；重复投递的靠调用标识（主键）认出来跳过；读不懂的消息记 ERROR 后丢掉。

异常的调用（鉴权类的拒绝）网关打 WARN 日志，并按错误码计数（指标 `sdp.gateway.calls`，标签 `code`）。**往运营或者企业发告警这一批没有做。**

### 消息队列和 Redis 里有什么

| 主题 | 队列数 | 谁发 | 谁收 | 内容 |
|---|---|---|---|---|
| `SDP_INGEST` | 测试里用 4 | 网关 | 后面的上传处理任务（`sdp-processor`） | 正式环境受理的数据。属性里有 `env`、`enterpriseId`、`appId`、`sourceSystem`、`dataType`、`requestId`，业务键是批次号，标签是数据种类 |
| `SDP_INGEST_SANDBOX` | 测试里用 4 | 网关 | 后面的沙箱处理任务 | 沙箱环境受理的数据，结构同上 |
| `SDP_ACCESS_CALL_LOG` | 测试里用 4 | 网关 | `sdp-processor`（消费组 `GID_SDP_PROCESSOR_CALL_LOG`） | 调用记录，一条消息一批，JSON，带版本号 |

测试环境的消息服务不自动建主题，这三个要先建好；没建时发送失败，上传类接口返回 5002，调用记录丢掉并计数。

Redis 里的键（前缀 `gw:`，可配）：`gw:nonce:环境:应用标识:随机串`（保留两倍的时间戳允许偏差再加 1 分钟）、`gw:rate:环境:企业`（令牌桶）、`gw:idem:环境:企业:应用:接口:幂等键`（处理中 60 秒，受理后 24 小时）。

### 配置项和环境变量

| 配置项 | 环境变量 | 默认 | 含义 |
|---|---|---|---|
| `sdp.gateway.redis.address` | `SDP_REDIS_ADDRESS` | `127.0.0.1:6379` | Redis 的地址 |
| `sdp.gateway.redis.password` | `SDP_REDIS_PASSWORD` | 空 | Redis 的密码 |
| `sdp.mq.name-server` | `SDP_MQ_NAME_SERVER` | `127.0.0.1:9876` | 消息队列名称服务的地址（网关和数据处理服务都有） |
| `sdp.gateway.sandbox-hosts` | `SDP_GATEWAY_SANDBOX_HOSTS` | 空 | 沙箱环境的域名，逗号分隔。空着就不核对应用的环境和调用地址 |
| `sdp.gateway.trusted-proxies` | `SDP_GATEWAY_TRUSTED_PROXIES` | 空 | 网关前面的反向代理的地址或网段。对端是它们时才看 `X-Forwarded-For`、`X-Forwarded-Host`；空着只认直接连过来的地址 |
| 主密钥 | `SDP_CRYPTO_LOCAL_MASTER_KEY` | 无 | 解开库里的应用密钥用。现在只有本地替身这一种来源，生产环境要接密钥管理服务 |
| `sdp.gateway.credential-check-interval` | | 5 秒 | 应用凭证隔多久去库里核对一次版本号 |
| `sdp.gateway.enterprise-cache-ttl` | | 5 秒 | 企业的板块状态和配额缓存多久 |
| `sdp.gateway.idempotency.retention` | | 24 小时 | 幂等键记多久 |
| `sdp.gateway.rate-burst-seconds` | | 1 | 令牌桶最多攒几秒的额度 |
| `sdp.gateway.ingest.topic`、`.sandbox-topic`、`sdp.gateway.call-log.topic` | | 见上表 | 三个主题的名字 |
| `sdp.processor.access-log.enabled` | `SDP_PROCESSOR_ACCESS_LOG_ENABLED` | `true` | 数据处理服务收不收调用记录 |

字典下发的缓存（`sdp-masterdata` 的字典缓存）也放在同一个 Redis 里，用的是同一组环境变量 `SDP_REDIS_ADDRESS`、`SDP_REDIS_PASSWORD`，键前缀是字典缓存默认的 `sdp:dict:`，和网关自己的 `gw:` 分开。

其余的（连接数、超时、攒批的大小）见 `GatewayProperties`、`AccessCallLogConsumerProperties` 里的注释。时间戳允许偏差、限流、单批行数和大小来自平台参数，不在这里配。

### 错误码

对外的错误码是原型定的，`OpenErrorCodeTest` 从原型的 HTML 里把错误码表读出来，逐条对照编号、HTTP 状态和含义。网关内部用的在 x9xx 子段的 30 至 39（`GatewayErrorCode`：5930 Redis 不可用、5931 消息队列不可用、5932 业务库不可用、5933 同一个幂等键还在处理、5934 没有主密钥），只进日志，对外一律是 5002。

原型没有列、这一批暂时这样处理的（都登记成了待确认问题）：地址不存在和方法不支持用的是页面接口的 2101、2102；企业已退出、没有板块状态用 3002；同一个幂等键并发提交用 5002。

### 数据库授权

`deploy/init/tidb/90-table-grants.sql` 末尾新增三条：`sdp_gateway` 对 `access_app`、`access_app_secret` 的 SELECT；`sdp_processor` 对 `access_call_log` 的 INSERT。网关对这三张表没有任何写权限，对调用日志连读都不行；数据处理服务读不了应用和密钥。`AccessGatewayGrantsIT` 用真的账号逐条核对。

后来接进来的两个接口各加了网关的只读授权（都写在同一个脚本里，都要用户确认）：上传设置查询要读粒度切换表 `upload_grain_switch`（T-M2-03 第二步，OQ-265）；字典下发要读字典用到的 23 张 `md_` 主数据表，其中 `md_brand`、`md_dim_std_alias` 按列给（T-M1-06 第二步，OQ-276）。网关对业务库仍然只读。

### 没有做的和要知道的

- **消息队列的客户端是手写的最小实现**（`RemotingMqClient`，没有引入官方客户端）：只有同步发送、加锁拉取、提交位置。同一个消费组的几个实例不平分队列，先加上锁的占着，停了别的才接手；连接中途断了会重发一次，所以消费方要能认出重复的消息；应用要连得到消息服务登记的地址。不用弹出式消费：测试环境的消息服务只有 128 MB 堆外内存，弹出式消费会把它占满。
- **Redis 的客户端也是手写的**（`RedisClient`）：只有 RESP2、密码登录、选库和用到的几条命令，单节点，没有集群和哨兵。
- **单条消息的上限**：平台的单批上限是 5 MB，消息服务默认一条消息最多 4 MB。客户端对大于 4 KB 的消息会压缩，JSON 一般压得下去；压完还超过 4 MB 的发不出去，返回 5002。上传的任务要么拆开发，要么把消息服务的上限调大。
- 上传、对账的开放接口（字典、上传设置已经接进来）；异常调用的告警投递；按接口分别限流；调用日志缺口的补偿。

### 测试

| 测试 | 查什么 |
|---|---|
| `OpenApiFilterTest` | 过滤器的每一步和先后顺序，用内存里的替身和能拨的钟 |
| `GatewayOpenApiIT` | 起真的网关，用只读账号连 TiDB，连真的 Redis 和 RocketMQ，每种拒绝各走一遍并对照原型的错误码表；沙箱分流、同一家企业保序、调用记录进了消息队列 |
| `RedisGatewayStoreIT`、`RedisGatewayStoreTest` | 占位、过期、令牌桶；脚本缓存没了退回去重新装（替身） |
| `CredentialCacheTest`、`OpenEndpointRegistryTest`、`MqIngestPublisherTest`、`MqCallLogSinkTest`、`OpenErrorCodeTest` | 缓存按版本号失效、接口登记的启动校验、主题按环境分、调用记录攒批和丢弃、错误码对照原型 |
| `GatewayOpenContractTest`、`GatewayApiContractTest` | 实现和开放接口的契约一致；网关没有页面接口 |
| `AccessGatewayGrantsIT`（`sdp-access`） | 三条授权逐条核对 |
| `RemotingMqClientIT`（`sdp-common`） | 真的消息服务上发送、取、提交、重复投递、保序 |
| `ItMqRunsTest`、`ItMqSweepIT`（`sdp-test-support`） | 测试用的主题名每次运行不同；被强杀的测试进程留下的主题和消费组由下一个测试进程删掉，还在跑的不动 |
| `AccessCallLogConsumerTest`、`AccessCallLogConsumerIT`（`sdp-processor`） | 调用记录落库：写完才提交、重复的跳过、读不懂的丢掉；起真的数据处理服务从消息队列收到写进表 |

集成测试往共用环境里放的东西都带自己的记号，跑完删掉：企业标识 9635000 至 9639999、Redis 键 `it:gw:` 开头、主题 `IT_GW_` 开头、消费组 `GID_IT_GW_` 开头。

主题名和消费组名不写死，用 `ItMq.topicName("IT_GW_…")`、`ItMq.groupName("GID_IT_GW_…")` 起：它们在后面接上这个测试进程的记号（形如 `IT_GW_MQ_BASIC_R261201063512K7Q`：字母 R、UTC 的年月日时分秒、三位随机字符），每次运行的名字都不同。别的模块的测试要用消息队列，也这样起名。

- 为什么：消息服务异常重启（被强杀、内存超限）以后，会把提交日志里已经删掉的主题的旧消息重新分发出来，主题配置里却没有这个主题。名字写死的话，下一次建同名主题就取到前几次运行发的消息（2026-12-01 出过）。
- `ItMq.deleteTopic` 不看主题配置里有没有，一律发删除，这样恢复出来的旧队列也清得掉。
- 测试进程被强杀、来不及删的主题和消费组，由下一个测试进程第一次 `ItMq.connect()` 时删掉。用过的名字记在本机临时目录的 `sdp-it-mq/` 下，一个测试进程一个记录文件，进程活着的时候锁着它：没人锁着的就是进程已经不在了，照记录删；还锁着的是别人正在跑的，不动。带记号、本机却没有记录的名字（别的机器上跑的），记号里的时间过了 6 小时才删。不带记号的名字（写死的）分不清有没有人在用，不动。
- 没有解决的：正常删掉的主题，消息服务异常重启以后旧队列还是会回到磁盘上（名字不会再用，取不到，也不在主题清单里），要等消息服务按保留时间自己清。

## 字典接口与缓存

T-M1-06。给 ERP 同步平台的标准字典（US-D09、原型“接口文档”页的 `GET /openapi/v1/dicts/{type}`），带版本号；服务内有多级缓存，主数据变更生效时按版本号失效（SQ-16、architecture.md 第 4 节“缓存”）。
分两步做的。第一步是服务这一层：代码在 `sdp-masterdata` 的 `com.sdp.masterdata.dict`，不依赖登录态，也不依赖网关的类。第二步把它接进了 `sdp-open-gateway`，ERP 调得到了（本节“第二步：接进开放接入网关”）。
这里只读品类树、统计维度、材质、生产厂家与品牌、地区几个模块的表，一行不改；版本号用主数据变更流程的那一套（`md_dict_version`）。没有新表，没有迁移。

### 入口

`DictQueryService`（已经是 Bean，有业务库的应用里都有）：

| 方法 | 用途 |
|---|---|
| `query(DictCaller, 字典类型的编码, sinceVersion)` | 字典查询。返回 `DictResult(type, version, changed, items)`，字段名和原型的返回示例一样。`sinceVersion` 和现行版本一样时 `changed` 是 false、`items` 是空列表 |
| `currentVersion(DictType)` | 这种字典现行的版本号（给 ERP 的写法） |
| `checkBandVersion(bandDictVersion)` | 上传时带的分段字典版本是不是现行的，返回 `BandVersionCheck(valid, currentVersion)` |
| `requireBandVersion(bandDictVersion)` | 同上，不是现行的就抛 3901（对外是 3007“分段字典版本失效”） |

`DictCaller` 是调用方：企业标识、环境（`PROD`、`SANDBOX`）、来源系统。字典是平台级的，谁来查都一样（正式和沙箱也一样），这三样现在只做合法性校验，留着给网关记调用日志、以后按企业限制字典范围用。

### 九种字典各下发什么

键名照原型的返回示例（`code`、`name`、`products`）和“接口文档”页的说明（`secondDim`、`unitWeightBasis`）；原型没有给出条目结构的几种是开发时定的〔开发设计〕。条目的类型都在 `DictItems` 里。

| 类型 | 一条是什么 | 内容 |
|---|---|---|
| `category` | 一个大类 | `code` 大类编码、`name`、`products`（`code` 品名标识的文字、`name`）。只有启用的、在受理范围内的大类和里面启用的品名，包括“其他品名”归口 |
| `material` | 一个材质牌号 | `code` 标准牌号、`steelFamily` 钢种、`standard` 执行标准、`aliases` 别名。只有启用的 |
| `mill` | 一个品牌 | `code` 品牌标识的文字、`name`、`noBrand` 是不是“无品牌”、`millCode`、`millName`、`groupName` 所属的生产厂家和集团、`categoryCodes` 适用的大类、`aliases`（`categoryCode`、`alias`）。只有启用的；品牌关联到哪家企业不下发 |
| `region` | 一个行政区划 | `code` 6 位代码、`name`、`level`（1 省级、2 地级、3 县级）、`parentCode`（省级为 null）。只有启用的 |
| `enum` | 一个枚举字段 | `field`、`values`（`value`、`label`）。内容在代码里（`DictEnums`），照原型“接口文档”页“数据字典”的枚举表，11 个字段 |
| `dimension-templates` | 一个启用的品名 | `productCode`、`productName`、`template`、`templateName`、`measureType`（`TONNAGE`、`QUANTITY`）、`dims`（`seq`、`code`、`name`、`apiField`、`valueKind`、`unit`、`required`、`discloseMode`）、`secondDim`（`KG_BAND`、`NEG_BAND` 或 null）、`unitWeightBasis`（`PER_METER`、`PER_PIECE` 或 null） |
| `bands` | 一个品名一个维度现行的一套分段 | `productCode`、`dimCode`、`apiField`、`kind`、`schemeVersion`、`effectiveDate`、`bands`（`seq`、`name`、`lower` 含、`upper` 不含、`specs` 按规格归组的成员）。按实际取值披露的维度（管材、板材，需求 V0.12）不下发 |
| `units` | 一个按数量计量的启用品名 | `productCode`、`productName`、`standardUnit`、`conversions`（`uploadUnit`、`factor`） |
| `dimension-values` | 四种条目，看 `kind` | `VALUES` 一个品名一个维度的标准规格或标准取值（`values`：`code`、`displayName`、`numValue`、`aliases`，另有 `specNorm`、`otherLabel`、`blankLabel`）；`DN_MAP` 公称口径与外径对照表；`MERGE_GROUPS` 规格合并组；`THEORY_WEIGHTS` 一个品名的型材理论重量。只下发启用的取值；只对一家企业起作用的别名不下发；外径的匹配容差没有下发 |

九种都对 ERP 开放，已确认（OQ-236；依据需求文档 12.8“字典接口新增的类型”、MD-08、MD-26；原型“接口文档”页列的也是这九种）。

下发的内容和需求、原型的说明有五处对不上。上表写的是代码现在实际下发的，**实现没有改**，要不要照需求改待确认（OQ-262）：

1. 匹配容差：需求 12.8 和原型写 `dimension-values` 含“公称口径与外径对照表和匹配容差”，代码没有下发容差。它是参数中心的平台参数 `ingest.outerDiameterToleranceMm`，改它不走主数据变更单、不涨字典版本号，放进字典以后 ERP 按版本号比对发现不了它变了；
2. 标准取值的条目：是 `code`、`displayName`、`numValue`、`aliases`，没有单位（单位在 `dimension-templates` 的维度上）、没有启停状态（只下发启用的）；
3. `dimension-values` 里多下发一种 `THEORY_WEIGHTS`（型材各型号的理论重量），需求和原型的说明里没有；
4. 类型名和键名：需求里写的是“建议，联调前定稿”，上表的写法是开发时定的；
5. 型材的公斤数区间：需求（12.8、MD-25，暂定）把“各型号的公斤数区间”放在 `dimension-templates` 里；代码下发的是各型号的理论重量（不是区间），放在 `dimension-values` 的 `THEORY_WEIGHTS` 里，公斤数区间没有下发。

一条规矩：**每种字典的内容只依赖“会让这种字典的版本号变”的数据**。所以分段、标准取值的条目里只有品名的标识，没有品名名称；数量单位、统计维度模板不看大类启用没有；数量单位按品名的标识排序、不按大类排。
`MasterChangeModuleOpsIT` 里有一条测试把变更单的二十八种操作各真的生效一遍，看“内容变了的字典、版本号一定变”。以后加新的操作种类、或者往条目里加字段，这条测试会拦住漏掉的。

### 给 ERP 的版本号

六种（`category`、`material`、`mill`、`bands`、`units`、`dimension-values`）直接是 `md_dict_version.version_label`，例如 `2026.11.02`。另外三种在后面拼一段（`DictVersionRule`）：

| 类型 | 写法 | 为什么 |
|---|---|---|
| `region` | `标签-r最近一批行政区划同步的序号`，例如 `2026.11.01-r3` | 行政区划同步不走变更单，没有人给它涨版本号（OQ-196）。同步批次和内容是一个事务里写的 |
| `enum` | `标签-e内容指纹`（8 位十六进制） | 枚举的内容在代码里，发版才会变 |
| `dimension-templates` | `标签-c品类字典的版本序号`，例如 `2026.11.01-c4` | “新增品名”只涨品类、数量单位两种（`ChangeOpKind.PRODUCT_CREATE`），而新品名在这种字典里也有一条；大类的计量类型也在这里 |

`sinceVersion`、`bandDictVersion` 的写法：1 到 40 个字符，字母、数字开头，后面可以有点、横线、下划线；不合写法的按 2902 拒绝。版本号只比“一样不一样”，不比先后。
以后凡是新加的、会改字典内容的入口，都要在同一个业务库事务里调 `DictVersionService.bump` 涨对应的版本号，不然 ERP 和缓存都发现不了。

### 分段字典版本失效（3007）

ERP 按分段字典归段后上传时带 `bandDictVersion`。只有和现行的 `bands` 版本一样才有效；不一样就是 3007，HTTP 409，处理办法是重新拉取 `GET /dicts/bands` 后重传（原型）。新版本生效以后旧版本没有宽限期〔自行决定〕。
上传接口（T-M3 的任务）在校验时调 `requireBandVersion`；它走的也是缓存，所以分段字典在别的实例上发了新版本以后，这个实例最迟一个信任期（默认 1 秒）以后开始拒绝旧版本。

### 多级缓存

`DictCache`，三级，从快到慢：

1. 进程内：每种字典留着最近用的那一版。核对过版本号以后的“信任期”（默认 1 秒）里直接用，不读不写；
2. Redis：装配好的内容，键是 `{前缀}data:{条目结构的修订号}:{类型}:{版本号}`，值是 JSON，带到期时间（默认 1 小时）。键里带版本号，所以一个键下面的内容不会变，没有“删掉旧内容”这回事，旧版本的键到期自己消失；
3. 业务库：版本号和内容的出处。版本号和内容在一个事务里读（同一时刻的），不会把新内容存到旧版本号下面。

失效靠版本号，不靠通知：过了信任期就到业务库核对一次现行的版本号（按主键取一行）。一样就续上信任期；不一样就按新版本号到 Redis 取，没有再读库装配并写回 Redis。
主数据变更在哪个实例、哪个应用上生效都一样：别的实例最迟一个信任期以后用上新版本，而且多半不用自己读库。变更生效的那个进程会听到四个模块的领域事件和行政区划同步的事件（`DictCacheInvalidator`），下一次查马上核对，不等信任期。没有用 Redis 的发布订阅。

出错的时候：Redis 用不了只是少一级——记一次、歇 5 秒再试，各实例各自读库，查字典的人感觉不到。业务库核对不了版本号时，手里的内容上次核对成功还在 60 秒以内就先用着，超过了或者手里没有就报错。
Redis 里的内容类型或版本对不上、读不懂的不认，读库以后用对的盖掉。发版改了条目的结构时把 `DictJson.FORMAT_REVISION` 加一（`DictJsonTest` 里钉着结构的指纹，忘了会红），新旧程序各用各的键。
`DictCache.stats()` 是各条路径走了多少次（信任期内命中、核对版本号、从 Redis 取、读库、Redis 出错等），现在只在测试里用，还没有接到监控上。

### Redis 客户端

仓库里和本机的 Maven 仓库里都没有 Redis 客户端库，而构建要求离线，所以用 JDK 的 Socket 写了一个最小的（`com.sdp.masterdata.dict.redis`，RESP2）：单点地址、`AUTH`、`SELECT`、`GET`、带到期时间的 `SET`，空闲连接最多留 2 条。
不支持集群、哨兵、TLS、发布订阅。它藏在 `DictSharedCache` 接口后面；以后全系统统一引入 Redis 客户端库时换掉 `RedisDictSharedCache` 一个类就行。没有新增第三方库。

### 配置项

前缀 `sdp.masterdata.dict`，都是部署时定的，不进参数中心。

| 配置项 | 默认 | 含义 |
|---|---|---|
| `cache.local-trust` | `1s` | 信任期。配成 0 是每次查都核对版本号 |
| `cache.max-stale` | `60s` | 业务库核对不了时，手里的内容最多再用多久 |
| `cache.shared-ttl` | `1h` | Redis 里一个版本的内容留多久 |
| `cache.shared-max-chars` | `4000000` | 文字超过这么多个字符的内容不往 Redis 里存 |
| `cache.shared-retry-after` | `5s` | Redis 出错以后歇多久再试 |
| `redis.address` | 空 | `主机:端口`。空着就不用 Redis，只有进程内和业务库两级 |
| `redis.username`、`redis.password` | 空 | 只有密码时只填密码 |
| `redis.database` | `0` | 第几个库 |
| `redis.timeout` | `500ms` | 连接和等一个回复各自最多多久 |
| `redis.key-prefix` | `sdp:dict:` | 键的前缀 |

只有开放接入网关的 `application.yml` 配了 `redis.address`、`redis.password`，用的是网关已有的环境变量 `SDP_REDIS_ADDRESS`、`SDP_REDIS_PASSWORD`（没有另加环境变量）。别的应用没有配，只有进程内和业务库两级。

### 错误码（x9xx 子段的 01 至 09）

| 编号 | HTTP | 含义 | 网关对外映射成 |
|---|---|---|---|
| 2901 | 400 | 字典类型不对 | 2003 |
| 2902 | 400 | 字典版本号的写法不对 | 2003 |
| 2903 | 400 | 调用方的信息不全（企业标识、环境） | 5001（这是网关自己传错了，不是 ERP 的错） |
| 3901 | 409 | 分段字典版本失效 | 3007 |

### 第二步：接进开放接入网关（已经做了）

ERP 调的地址是 `GET /openapi/v1/dicts/{type}`，在 `sdp-open-gateway` 的 `com.sdp.app.gateway.web.DictController`，照“开放接入网关”一节“怎么加一个开放接口”声明的（`@OpenApi`，都用默认值）。

- **开哪几种**（已确认，OQ-236）：九种都开，`type` 取 `category`、`material`、`mill`、`region`、`enum`、`dimension-templates`、`bands`、`units`、`dimension-values`。原型写的 `GET /dicts/bands` 就是 `type` 为 `bands`，不另有一个接口。外径的匹配容差没有下发（和需求对不上的几处见上面“九种字典各下发什么”，OQ-262）。
- **入参**：`type` 是路径里的一段；`sinceVersion` 是查询参数，选填。企业标识、环境、来源系统取自验签以后的 `OpenCaller`，组成 `DictCaller` 传给 `DictQueryService.query`；请求里带什么企业标识都不认。
- **出参**：统一响应的 `data` 里是 `type`、`version`、`changed`、`items` 四个字段。`sinceVersion` 和现行的版本号一样时 `changed` 是 false、`items` 是空数组；不一样或者没有带，给全部条目（不分页、没有增量）。
- **契约**：`contracts/open/sdp-open-gateway.yaml` 的 `openQueryDict` 和 21 个 `OpenDict` 开头的结构。九种条目结构不一样，而契约比对器不认“几种结构任选其一”的写法，所以 `items` 在契约里只写成“对象的数组”，九种条目各有一个结构（`OpenDictCategoryItem` 等，对应关系写在接口的说明里）〔自行决定，待确认〕。
  `GatewayOpenContractTest` 比得到的是地址、参数、`data` 的四个字段；条目的结构由 `OpenDictContractTest`（契约和 `DictItems` 的记录逐个字段比）和 `DictOpenApiIT`（真实返回的每一条按契约核对）来比。**改 `DictItems` 的字段要同时改契约里对应的结构**，这两个测试会拦住漏改的。
- **错误码**：对外只用原型错误码表里有的，字典模块自己的编号不出网关（`DictErrorTranslator`）。

  | 字典模块 | 对外 | HTTP | 提示 |
  |---|---|---|---|
  | 2901 字典类型不对 | 2003 | 400 | `字段类型或格式错误：type` |
  | 2902 版本号的写法不对 | 2003 | 400 | `字段类型或格式错误：sinceVersion`（上传接口用的时候是 `bandDictVersion`） |
  | 3901 分段字典版本失效 | 3007 | 409 | `分段字典版本失效` |
  | 2903 调用方的信息不全 | 5001 | 500 | `平台内部错误`（这是网关自己没有传对，不是 ERP 的错） |

  3901 换 3007 这一条现在还没有接口用得到：上传接口核对 `bandDictVersion`（`DictQueryService.requireBandVersion`）是 T-M2-06 的事，到时候直接用 `DictErrorTranslator.toOpen(e, "bandDictVersion")`。
  业务库读不了、而且手里的内容已经超过 `max-stale` 时，字典服务抛的是数据库的异常，没有另做转换，照统一的异常处理是 5001（这是读代码得出的，没有测过；该不该是 5002 见任务汇报里的待确认问题）。
  不过这种时候网关多半在前面验签那几步就已经因为业务库不可用返回 5002 了。
- **限流**〔自行决定〕：算（`@OpenApi` 的默认值）。原型里这个接口的错误码有 4001；和别的接口共用这家企业这个环境的令牌桶（OQ-229）。
- **企业状态**：不是收数据的接口，所以企业已暂停上传、在退出冷静期时仍然可以查；已退出的返回 3002。这是网关公共部分已有的规矩，不是这里定的。
- **调用日志**：和别的开放接口一样记，接口名是 `GET /dicts/{type}`（带占位的地址，不是实际的类型）。
- **依赖和架构规则**：`sdp-open-gateway` 依赖了 `sdp-masterdata`。新增一条架构规则：网关自己的代码对 `masterdata` 只能用 `com.sdp.masterdata.dict` 这一个包里点了名的六个类（`DictQueryService`、`DictCaller`、`DictResult`、`DictItems`、`DictErrorCode`、`BandVersionCheck`），字典的缓存和数据访问、主数据别的包都不能用。
- **数据库授权**：`sdp_gateway` 对上面说的 23 张表只读（`deploy/init/tidb/90-table-grants.sql` 末尾 T-M1-06 第二步的一段，待用户确认）。其中 21 张整表只读，2 张按列：

  | 表 | 给了哪几列 | 没给的 |
  |---|---|---|
  | `md_brand` | `brand_id`、`mill_id`、`name`、`standard_value`、`status` | 品牌归属企业的三列 `owner_enterprise_id`、`owner_basis`、`link_note`，还有版本号、操作人、时间 |
  | `md_dim_std_alias` | `alias_id`、`alias_text`、`enterprise_id`、`value_id` | `product_id`、`dim_id`、`match_key`、操作人、时间 |

  TiDB（v8.5.8）的列级授权实测是生效的：没有授权的列，读、放在筛选条件里、拿来排序、`COUNT(列)` 都报 1143，`SELECT *` 报 1142。
  `md_dim_std_alias` 里只对一家企业起作用的行（`enterprise_id` 不是 0）授权管不到，靠 `JdbcDictSourceStore` 里的条件 `enterprise_id = 0`（`DictGatewayGrantsIT` 盯着这个条件还在）。
  **以后 `JdbcDictSourceStore` 读这两张表时多读一列，要同时在授权脚本里加上这一列**，否则网关查这种字典会报错（`DictGatewayGrantsIT`、`DictOpenApiIT` 会红）。脚本里列要按字母顺序写，`deploy/env.sh check` 逐条对照时才对得上。
  字典的版本记录表 `md_dict_version_log`、品名配置、仓库这些字典用不到的主数据表没有给。
- **配置**：网关的 `application.yml` 里 `sdp.masterdata.dict.redis.address`、`.password` 用网关已有的环境变量 `SDP_REDIS_ADDRESS`、`SDP_REDIS_PASSWORD`，没有加新的环境变量。字典的键在 `sdp:dict:` 下面，和网关自己的 `gw:` 分开。别的项用上面“配置项”里的默认值。
  网关是唯一一个给字典缓存配了 Redis 的应用。主数据变更在业务后台生效，网关听不到那边的事件，靠核对版本号发现：最迟过 `local-trust`（默认 1 秒）用上新版本。
- **两套 Redis 客户端**：网关自己一套（`com.sdp.app.gateway.redis`），字典缓存一套（`com.sdp.masterdata.dict.redis`），各连各的，这一步没有统一（OQ-240）。

### 查询走不走索引

`DictPlanIT` 在临时表上逐条看 `JdbcDictSourceStore` 的 24 条语句，结果在 `docs/dev/acceptance/T-M1-06/plan.txt`。
核对版本号是按主键取一行（地区多一条按唯一索引倒着取一行）。读内容是“整张读出来在内存里拼”：字典本来就是小表，写成主键范围，扫描的行数就是表里的行数；
分段的段按 `uk_md_dim_band_seq` 取现行那几套的（语句里指定了索引，历史版本攒多了也不会扫全表）。只有 `md_dim_band_scheme` 是连历史版本一起读再挑现行的（一年几十行）。
耗时（p50，毫秒；初始数据和“行政区划 3376 行、标准取值 5256 行、分段 1020 套”两种数据量，都是测试环境单机的 TiDB 和 Redis，不是生产的量级和网络）见 `plan.txt`：信任期内不到 0.001；核对版本号 0.7 到 3；从 Redis 取 1 到 7；读库装配 3 到 27。每次跑都会有些出入，看数量级。

### 测试

- 单元测试（替身出处、可以拨的钟）：`DictCacheTest`（命中、信任期、版本一致和不一致、多实例经共用缓存、失效通知、核对期间来通知、Redis 出错和内容对不上、业务库出错、并发只读一次库）、
  `DictQueryServiceTest`（入参、版本比对、3007）、`DictContentBuilderTest`（九种的装配规则、内容只依赖会涨版本号的数据）、`DictJsonTest`、`DictEnumsTest`（对照原型的枚举表）、
  `DictVersionRuleTest`、`DictErrorCodeTest`（对照原型的 3007）、`DictCacheInvalidatorTest`（五类事件经 Spring 的事件机制）、`RespConnectionTest`（协议，对面是测试里起的假服务）。
- 集成测试（真的 TiDB，临时表 `it_dic_` 开头；真的 Redis，键 `it:dic:` 开头，跑完都删）：`DictSourceStoreIT`（九种字典从库里读出来对不对、版本号的拼法、版本号和内容是同一时刻的）、
  `RedisDictSharedCacheIT`（自己写的客户端连真的 Redis）、`DictCacheRedisIT`（两个实例共用一个 Redis：变更生效以后一个听事件、一个核对版本号后从 Redis 取、不读内容的表；Redis 连不上、密码不对）、`DictPlanIT`。
- `MasterChangeModuleOpsIT` 里加的一条：二十八种操作各真的生效一遍，内容变了的字典版本号一定变，缓存听到真的事件以后就是新内容。
- 第二步的测试：
  - `DictOpenApiIT`（在 `sdp-open-gateway`）：起真的网关，网关用自己的账号 `sdp_gateway` 连 TiDB，真的 Redis 和消息队列，从验签到拿到字典整条路。九种各查一次（版本号、条目和用迁移账号独立读出来的一样，每一条按契约核对）、
    `sinceVersion`、类型不对和版本号写法不对（2003）、签名不对（1002）、企业状态、限流（4001）、调用日志、字典的键在 Redis 的什么地方。
    它有自己的基座 `DictGatewayItStack`：主题 `IT_DIC_GW_<每次不同>_…`、消费组 `GID_IT_DIC_GW_…`、Redis 键 `it:dic:gw:<每次不同>:`，企业标识 9626600 至 9626699，跑完自己清并核对没有残留。
  - `OpenDictContractTest`（不起应用）：九种类型在 `DictType`、契约、控制器的文档三处一样；契约里九种条目的结构和 `DictItems` 的记录逐个字段一样。
  - `DictErrorTranslatorTest`：字典模块的每个错误码换完以后都在对外的清单里。
  - `DictRedisConfigTest`：网关的 `application.yml` 里字典缓存的 Redis 地址、密码和网关自己用的是同一组环境变量（`DictOpenApiIT` 自己注册了这几项，盖住了文件里的，所以另外看着）。
  - `DictGatewayGrantsIT`（在 `sdp-masterdata`）：用 `sdp_gateway` 的真账号对正式表只读地核对授权——九种字典装配得出来；23 张表各自插入、更新、删除、清空、改表结构都被拒绝；两张按列授权的表里没给的列读不了；字典用不到的主数据表读不了；`SHOW GRANTS` 里 `md_` 开头的正好是脚本里那 23 条。
    试“读不了”的语句要点到列：这个版本的 TiDB 对一列都不引用的查询（`SELECT 1 FROM 表`、`SELECT COUNT(*) FROM 表`）不检查表的查询权限（OQ-064），没有授权的账号数得出行数、读不到内容。
- 没有测的：业务库读不了时网关的接口返回什么；上传接口用 3007（还没有接口用到）；Redis 集群、哨兵、TLS；多个 JVM 进程（“两个实例”是一个进程里两套缓存加两条 Redis 连接）；生产量级下的耗时；起两个网关共用一个 Redis（两个实例共用缓存只在第一步的 `DictCacheRedisIT` 里用两套缓存测过）。
- 测试用的企业标识在 9625000 至 9629999 里。

## 可见范围变更

T-M1-09。已经有资格的厂家增加、减少资格大类的变更单（PRD 04 的 SM-02）、到生效日执行、执行以后发“范围变更”事件、范围异常的监控数据。代码在 `sdp-enterprise` 的 `com.sdp.enterprise.scope`（访问库的在它下面的 `persistence.biz`），自动配置是 `SdpScopeAutoConfiguration` 和 `SdpScopeStoreAutoConfiguration`。接口在两个应用里：厂家的五个在 `sdp-upstream-api` 的 `UpstreamScopeChangeController`（`com.sdp.app.upstream.scope`），运营的十二个在 `sdp-biz-api` 的 `AdminScopeController`（`com.sdp.app.biz.scope`）。

这里说的是“厂家增减资格大类”。品类树自己的大类、品名变更是主数据变更流程（T-M1-05），不是一回事。

### 表

迁移脚本 V210 至 V214，四张新表，都在 `sdp_biz`；V214 只给 `qualification_application.type` 的列注释补上新的取值。

| 表 | 放什么 |
|---|---|
| `scope_change` | 一张变更单：哪家企业、增加还是减少、谁发起的、状态、生效日、复核人；增加的带着对应的资格申请 |
| `scope_change_category` | 变更单涉及的大类、自产品名、发起时算的受影响内容。`open_enterprise_id` 在变更单没办完时等于企业标识，办完置空，和大类一起做唯一键：同一家企业的同一个大类同时只能有一张没办完的变更单 |
| `scope_change_record` | 操作记录，只增不改 |
| `scope_out_request_daily` | 对范围外品类的请求，按天、企业、账号、大类、入口合计 |

### 状态机

严格按 SM-02，六个状态：待资格审核、待复核、待生效、已执行、已驳回、已撤回。八条转换写在 `ScopeChangeTransition` 里，起点、终点、谁能做都对着 PRD 原文有单元测试（`ScopeChangeStateMachineTest`）；不在表里的一律报 3911。改状态都是带原状态和版本号条件的更新，没改到报 3912。

- 减少：厂家自己提交（要先确认看过受影响的内容，3915）或者运营发起（要写原因 3924、填生效日 3920），直接进待复核。不能把有效的资格大类减到一个不剩（3914，要全部移出走撤销资格）。
- 增加：厂家提交时在同一个事务里生成一份“资格变更”的资格申请（`ApplicationType.CHANGE`，只含要增加的大类和各大类的自产证明），变更单进待资格审核。运营在厂家资格审核里照常初审、另一人复核；结论出来时 `QualificationReviewService` 经 `QualificationChangeReviewHook` 告诉这边：通过进待复核，不通过进已驳回。这种申请不改资格的状态和有效期，不支持“要求补充”。
- 复核：复核人不能是发起人（3921），没有接通用的复核流程，模块里自己强制。通过时定生效日（减少的用发起时填的或者复核时改的，增加的不填就是当天），进待生效；生效日已经到了的当场执行。驳回要写原因（3922）。
- 撤回：只在待复核时，谁发起的谁撤（3919）；运营发起的只有发起的那个人能撤。
- 执行（`ScopeChangeExecutor`）：到生效日把大类登记进资格（增加）或者从资格里移出（减少），同一个事务里改变更单的状态、记操作记录；提交以后通知厂家、发事件。资格暂停期间到了生效日也照常执行：登记的大类照变更单改，恢复以后看到的是变更后的范围（有效的可见范围本来就要求资格是已通过的，暂停期间看不到任何大类）。新加的大类有效期跟着资格现在的有效期走。一张没执行成（例如资格刚被别的操作改了）整张回滚，下一轮再试。
- 调度：`sdp.enterprise.scope.execute-interval` 大于 0 的应用里 `ScopeChangeExecuteScheduler` 按这个间隔把到了生效日的待生效变更单执行掉，一批 100 张，一轮里一批一批取到没有为止。只有 `sdp-biz-api` 配了（5 分钟）；别的应用不配，就不跑。

### 范围变更事件

执行的事务提交以后，在执行的线程里同步发 `VisibleScopeChanged`（购买主体、企业、变更单、增加还是减少、涉及的大类、生效日、执行以后这个购买主体的可见范围），经 Spring 的事件发布。订阅方出错只记日志，不重发。给后面的任务用：统计引擎的预聚合和缓存、导出文件和定时任务、查询方案、数据池（PRD 04 的联动表）。**这一批没有订阅方。** 订阅方要最新的范围问 `QualificationScopeQueries`，不要把事件里的当成现在的。

`QualificationScopeQueries` 读的是登记的资格大类，执行以后它读到的跟着变，执行以前不变（`ScopeChangeLifecycleIT`、`AdminScopeApiTest` 里有测试）。

### 受影响的内容、品类有效池从哪里来

减少之前要给发起的人看“只因这个大类入池的企业数、含这个大类的导出文件、定时任务、查询方案”，这四个数由 `ScopeImpactLookup` 给；监控里的“品类有效池不足”由 `CategoryPoolLookup` 给。数据池、导出、查询方案都还没有做，两个应用里用的都是默认实现：如实回答“没有来源”，接口里 `available` 是 `false`、数是 `null`，不编数。后面的任务做出来以后各提供一个实现的 Bean 换掉默认的。

### 范围异常的监控

三项，都在 `ScopeChangeQueries` 里，运营后台的三个 `monitor` 接口和指标卡读它：

- 对范围外品类的请求：近 N 天（`out-of-scope-window-days`，默认 7，含今天）记下的次数，按企业、账号、大类、入口合计。记录的入口是 `ScopeOutOfScopeRecorder.record(...)`：一天里同一个键第一次出现时通知安全审计员（`OP_SECURITY_REVIEW_PENDING`），以后只加次数。**现在没有调用方**——上游查询、导出、拉取接口做的时候，在挡住范围外请求的地方调它；调它的应用的数据库账号要有 `scope_out_request_daily` 的插入、更新权限（现在只有业务后台有）。
- 短期内反复增减资格大类：近 N 天（`frequent-window-days`，默认 90，含今天，按生效日算）里同一家厂家的同一个大类，已执行的增加和减少合起来达到 M 次（`frequent-threshold`，默认 2）。
- 品类有效池不足：见上一节，现在没有来源。

### 通知和审计

- 通知（PRD 08 第 8 节）：厂家提交减少、运营发起减少、资格审核通过进待复核时通知运营有新的复核（`OP_PENDING_REVIEW`）；复核通过、到生效日执行时通知厂家的企业管理员（`UP_SCOPE_CHANGE_PROGRESS`）；范围外请求通知安全审计员（`OP_SECURITY_REVIEW_PENDING`）。没有加新的通知事件。
- 审计：提交、发起、复核、撤回、执行都留 `VISIBLE_SCOPE_CHANGE`；平台的人动的，填被操作的企业。留痕写不进去时操作不生效。

### 权限和数据库账号

厂家的接口用 `UP_QUALIFICATION`（企业管理员能操作，别的角色只读），并且受资格前置的限制（没有有效资格报 3750，没有标 `@QualificationExempt`）；运营的接口用 `OP_VISIBLE_SCOPE`（运营、超级管理员能操作，安全审计员只读）。没有加新的权限点。

上游查询服务的账号 `sdp_upstream` 对 `scope_change`、`scope_change_category` 有查询、插入、更新，对 `scope_change_record` 有查询、插入（`deploy/init/tidb/90-table-grants.sql`）；都不能删除。

### 错误码

`ScopeChangeErrorCode`，3910 至 3924：3910 没有这张变更单；3911 状态不允许；3912 并发时没改到；3913 选的不是现在有效的资格大类（或者选重了）；3914 减完一个不剩；3915 没有确认受影响的内容；3916 这个大类已经有一张没办完的；3917 要增加的已经登记着；3918 这家企业没有厂家资格；3919 不是发起的一方；3920 生效日不对；3921 复核人就是发起人；3922 驳回没写原因；3923 资格现在不是有效的；3924 没写原因。

### 测试

```bash
cd backend && export MAVEN_OPTS=-Xmx768m
./mvnw -B -o test -pl sdp-enterprise -am -Dtest='Scope*Test,Scope*IT' -Dsurefire.failIfNoSpecifiedTests=false
./mvnw -B -o test -pl sdp-biz-api,sdp-upstream-api -am -Dtest='AdminScopeApiTest,UpstreamScopeChangeApiTest' -Dsurefire.failIfNoSpecifiedTests=false
```

模块里的集成测试用 `it_scp_` 开头的临时表（照迁移脚本建），不动正式的表。两个接口测试写正式的表：运营的用 9630201 起的几家企业；厂家的因为替身登录的账号固定在种子企业上，写的是 9200001 名下的变更单和“资格变更”的申请，用完按标识删掉，种子脚本写的行不动。

## 合并、上卷与补充屏蔽

`backend/sdp-disclosure` 的子包 `com.sdp.disclosure.rollup`（T-M4-05）接着“披露判定内核”做 PRD 08 第 1.1 节的第 8、9、9a、11 步：样本不足的格子沿模板的固定路径并入“其他（合并披露）”或上卷、上下级地区之间的追加屏蔽（PV-132）、时间序列和跨周期范围用同一组格子。它和内核一样是纯函数：不连数据库、不读参数中心、不依赖别的模块，相同的入参得到相同的结果；每一次“能不能显示”都回到内核的 `aggregate`、`judge`，给上游的数都经过内核的 `present`，门槛只在内核里写一遍。内核的类一行没有改。

只处理销量和库存量。有价销量（价格）的合并要带着量的结果按 k_价判定，归 T-M4-08，传进来会报错。

### 怎么调

```java
RollupPath path = RollupPath.of(各层级);                          // 主数据 md_dim_rollup 的行逐行转成 PathLevel
RollupNode tree = path.tree(品名标识, 品名排序号, 最细一级的各个格子);   // 一个地区、一个整周期、一个度量一棵树
RollupParams params = new RollupParams(披露门槛, 上卷保留成员数);

ResolvedTree one = TreeRollup.resolve(tree, params);               // 只有一个地区、一个周期
RegionalResult byRegion = RegionalRollup.resolve(上下级关系, 各地区的树, params);          // 分地区：第 9a 步一起做
List<RegionalResult> series = RegionalRollup.resolveSeries(上下级关系, 各时间点的各地区的树, params);   // 趋势
RegionalRollup.RangeResult range = RegionalRollup.resolveRange(上下级关系, 各整周期的各地区的树, params);  // 跨周期的范围
// 不分地区时用 PeriodRollup.resolveSeries、resolveRange，规则相同

CellDisclosure cell = one.present(NodePath.of("DN50", "3.5"));     // 不单独显示的一律是 MASKED，不带原因
Optional<CellDisclosure> other = one.presentOther(NodePath.of("DN50"));   // 这一行的“其他（合并披露）”
ResolvedTree.PickResult picked = one.pick(所选的格子);              // 条件取数：可见的相加，其余数出“X 项未计入”
```

品名一级的地区行、时间行（第 9 步的补充屏蔽）不排成树，直接调 `SiblingGroup.resolveSupplementary(成员, 余下的数据, 指定隐藏的成员, 披露门槛)`：它不会因为剩下的成员少而上卷（地区、时间不自动变粗，PV-84）。

### 入参从哪来

| 入参 | 怎么填 |
|---|---|
| `RollupPath` | `DimensionDirectory.rollup(templateId)` 读出来的每一行转成一个 `PathLevel`，`Grain` 按名字对应（这个模块不能依赖主数据模块）。“其他品类”的品名没有定义规格段时用 `path.without(2)` 去掉“规格段（如已定义）”那一级，去不去看主数据，不看某个范围里有没有数据。`StandardPaths` 里有五个模板的标准路径，测试逐行和 `V118__md_dim_seed.sql` 核对 |
| `LeafFact` | 第 6 步第一级的结果：最细一级的一个格子上各企业的贡献（`CellContributions`），加上它在两个维度上的成员（取值、段各一个 `DimMember`，标识和排序号取主数据的）。“其他壁厚”“未填壁厚”“未分段”这些在主数据里都是成员，照普通成员给（PV-123）。路径用得到而给不出的成员传 null：这一行数据只算到给得出的那一级，在下一级永远不单独显示（建材里清单以外的规格） |
| `RollupParams` | `DisclosureParams` 照“披露判定内核”一节的对应表填；“上卷保留成员数”业务方 2026-12-01 确认取 3（PRD 08 第 3.2 节、7.1 节），参数中心登记成了 `disclosure.rollupMinStandalone`（默认 3，T-M0-12 返工）；这个库自己不读参数中心、没有默认值，由调用方给，小于 1 报错。调用方什么时候改成从参数中心读，在用它的任务里做 |
| `RegionHierarchy` | 上级地区的编码 → 它的直接下级的编码。全国、自定义销售大区没有行政区划代码，由调用方给一个不相撞的编码。数值相同时按编码的字符串顺序取小的，所以同一级的编码要等长 |
| 各地区的树 | 一个上级的**全部**直接下级都要传，不能只传查询条件里选中的（没传的只能当成没有数据）；传了下级就要传上级。上级的树用 `RollupNode.combine(各下级的树)` 得到，或者单独聚合出来。品名以下的层级不能和这一级地区组合的大类（PV-127），不传那一级的树和上下级关系即可 |
| 整周期 | 一棵树是一个整周期的数据（旬、月、季、年，按大类配置，PV-133）。跨几个整周期的范围传各周期的树，库里按企业相加出范围的树 |

### 规则

- **一组同父成员**（`SiblingGroup`，PRD 08 第 3.1 节、PV-82、PV-122）：自己不满足门槛的、被指定隐藏的、没有数据的成员，连同落不到任何成员头上的数据，和数值最小的可见成员并成“其他（合并披露）”；合并项从企业一级重新聚合再判（不用子格子的结果推算），不满足就接着并下一个最小的；合并以后可单独显示的成员少于“上卷保留成员数”，或者并完仍不满足，整组上卷。数值相同按主数据排序号、再按标识。
- **一棵树**（`TreeRollup`）：从品名往下一级一级判。品名不满足，整个品名屏蔽。并进“其他”的成员和已上卷的行不再往下展开。请求到哪一级不影响上面各级的结果（PV-87）。
- **上下级地区**（`RegionalRollup`，PV-132）：品名以下的每个格子，对每一对“上级、它的全部直接下级”先上后下地检查，上级的数减去各可见下级的数（按企业相减）要么没有任何企业的数据，要么重新聚合后满足 k 和优势度；不满足就把这个格子在数值最小的可见下级里也隐藏。被追加隐藏的格子在它自己的地区里当作样本不足重新合并或上卷，这又可能牵动别的格子，所以反复做到不再有变化为止。销量和库存、按仓库所在地和按流向地各调一次。追加的隐藏只增不减，次数不超过各地区格子数之和；代码里数着轮数，每次追加以后断言那个格子确实不再单独显示，不成立就抛 `IllegalStateException`，不会一直转。
- **时间**：一条系列里，一个格子只要在一个时间点不单独显示，各时间点都不单独显示（PV-86、PV-127）。跨周期的范围里，有一个周期不单独显示的格子在范围里不单独显示（PV-133）。品名一级不在此列。
- **结果**：`NodeState` 有单独显示、已合并、已上卷、未展开、已屏蔽五种，供页面决定标“已合并”还是“已上卷”；因为样本不足还是因为追加隐藏、时间序列而不显示，结果里分不出来（PV-88）。`toString` 都不带数值。

### 比 PRD 的字面更严的地方

拿不准的地方都取了显示得更少的一种，等业务方或协调者确认（待确认问题里有对应的条目）：

1. 没有数据的成员和样本不足的一样并进“其他”，不显示成 0；时间序列里某个时间点没有数据的格子，整条系列不单独显示。
2. “其他（合并披露）”里只有一个有数据的成员时，哪怕它自己满足门槛，也再并一个：否则合计减其余就是它。
3. 地区方向除了差值要满足 k 和优势度，被隐藏的有数据的下级还不能正好只有一个。PRD 的字面只在差值不满足门槛时追加，但那个下级的格子可能是陪别的格子并进“其他”的，露出它就露出了被保护的格子。
4. 上级地区的格子不单独显示（不论原因）时，各下级的同一个格子都不单独显示；下级全部隐藏以后上级的格子仍然等于唯一那个有数据的下级时，上级的格子也隐藏。
5. 第 9 步 PRD 只写了“只有一个格子被屏蔽”；被屏蔽的不止一个、合起来仍不满足时同样接着合并。
6. 型材并存的“规格段 × 段”不提供，只走“规格（不分段）”这一支：同时提供要先做 PV-114、PV-115 的联立检查，这里没有做。

### 没有做的、已知的缺口

- **行和地区两个方向联立**：每一行、每一对上下级单独看都满足要求时，把“某省这一行的其他”和“全国减各可见省”几个等式联立，仍可能解出几个被隐藏格子的合计，而这个合计不满足门槛。`RegionalRollupTest` 里 `knownGap_…` 一条用发布出来的数把它减了出来。PRD 的规则（逐行合并加逐对追加屏蔽）挡不住这种减法，要对“地区 × 成员”整张表做联立检查才行，等业务方定。
- **一个地区有两个上级**（省既在全国之下、又在销售大区之下）：逐对检查挡不住“全国 − 大区 − 大区以外各可见省”。大区由整省组成时把关系列成一棵树（全国 → 大区和不属于大区的省 → 省 → 市）就安全，`RegionHierarchy.isTree()` 可以查；大区里有别的省的个别地级市时列不成树，这种情形不保证安全。
- 归一回补的处理（PV-134）、比率类指标（第 10 步）、价格的合并不在这里。
- 这个库只算“哪些格子怎么显示”，不落库、不记审计；预聚合怎么存、各出口怎么读归 T-M4-06、T-M4-07。

### 测试

`sdp-disclosure/src/test/java/com/sdp/disclosure/rollup/`：`SiblingGroupTest`、`TreeRollupTest`、`RegionalRollupTest`、`PeriodRollupTest`、`RollupPathTest` 按 PRD 的条文和附录 C“不分段”一组逐条举例；`SiblingGroupExhaustiveTest` 把一组成员的近五十万种组合和另写的一份算法逐个对照；`RollupPropertyTest` 用固定种子随机造树、造地区关系、造周期，其中 `parentRegionCellMinusVisibleChildren_isZeroOrMeetsKAndDominance` 是 PV-132 要的断言：上级地区的格子减去各可见下级的同一格子，要么是零，要么满足 k 和优势度。`RollupInvariants` 是这些测试共用的检查，重新调内核算，不看被测代码记下的中间结果。

```bash
cd backend && flock /tmp/sdp-mvn.lock ./mvnw -B -o -pl sdp-disclosure -am test \
    -Dtest='com.sdp.disclosure.rollup.*Test' -Dsurefire.failIfNoSpecifiedTests=false
```

## 查询准入：查询形态、可见范围与品类有效池

T-M4-06（US-S07、US-U23、US-S16；PRD 08 第 1.1 节第 2、4、5 步，第 1.4、1.7 节，第 2 节）。给上游出数以前先过的**一处**检查：这个查询的形态能不能接受、这个主体能看到哪些大类、每个大类在查询的日期里品类有效池够不够。看板、多维查询、量价视图、导出、保存的查询方案、定时发送、拉取接口都调同一个入口，所以同一个请求从哪个出口来结果都一样，不依赖前端的控件。

代码在 `sdp-engine` 的 `com.sdp.engine.admission` 包（规则在子包 `rule`）。**它不出数，也没有 HTTP 接口**：不读事实库、不读预聚合，只读品类树、分品类披露粒度、平台参数和两个端口。出数的接口是 T-M4-07、T-M4-09 等后面的任务。注意别和 `com.sdp.enterprise.admission`（下游企业的准入与入驻）混了，两者没有关系。

### 怎么用

```java
QuerySubject subject = new QuerySubject(购买主体所在企业的标识, 账号的键);   // 都取自登录态，不取自请求
AdmittedQuery query = queryAdmission.admit(subject, new QueryShapeRequest(
        QueryExit.MULTI_DIM_QUERY, rows, cols, filters, from, to, timeGrain));
// 不合要求的抛 QueryRejectedException（2003，参数不合法）；点名了范围外或不存在的品类抛 3101“无此品类”
```

`QueryShapeRequest` 里没有企业、没有范围的字段，请求带不进来。`AdmittedQuery` 是出数代码往下做的依据，只有准入组件造得出来（构造器包内可见）：

| 取什么 | 是什么 |
| --- | --- |
| `visibleCategories()` | 主体的可见范围（资格大类里品类树上还在的） |
| `categories()`、`products()`、`singleProduct()` | 这次查询涉及的大类、点名的品名；只在这个范围里取数 |
| `granularities()` | 涉及的每个大类此刻实际执行的披露粒度 |
| `availability(大类)` | 这个大类在查询范围里哪些日期能出数（品类有效池不少于 N_min 的日期）；不能出数的日期这个大类不返回数据，别的大类不受影响，跨大类合计只含能出数的 |
| `disclosureParams()`、`rollupParams()` | 披露门槛和上卷保留成员数，取自参数中心此刻生效的值，直接交给披露内核和 `rollup` |
| `judgementPeriods()` | 用到品名以下的层级时，范围拆成的各个整周期（逐个周期判定用，推断 N-89）；没有用到时是空的 |
| `paramRevision()`、`granularityRevision()`、`revisionKey()` | 参数和披露粒度的修订号；记进查询审计、拼进缓存键 |

准入只做 PRD 08 第 1.1 节的第 2、4、5 步。第 1 步（企业可用、厂家资格有效）、第 3 步（权限、购买的服务）在调它以前由调用方做；第 6 步以后是执行器和披露内核的事。

### 规则清单

只看形态就能判断的（`QueryRules.SHAPE`，在读可见范围以前判，被拒绝的提示里不带任何数据）：

| 规则 | 类 | 拒绝原因 | 来历 |
| --- | --- | --- | --- |
| 不提供企业维度 | `ForbiddenDimensions`（解析时） | `ENTERPRISE_DIMENSION` | 08 第 1.4 节 |
| 不提供排除筛选 | `FilterModes`（解析时） | `EXCLUDE_FILTER`、`FILTER_MODE_UNSUPPORTED` | 08 第 1.4 节 |
| 不提供带动属性维度 | `ForbiddenDimensions` | `DRIVE_ATTRIBUTE_DIMENSION` | 08 第 1.4 节 |
| 不提供上传粒度维度 | `ForbiddenDimensions` | `UPLOAD_GRANULARITY_DIMENSION` | 08 第 1.4 节 |
| 不认识的维度、重复的维度、不能筛选的维度、空的条件 | `QueryShapeParser` | `UNKNOWN_DIMENSION` 等 | 只收清单里有的（`QueryDim`） |
| 品名以下 × 省、市：拒绝 | `SubProductProvinceCityRule` | `SUB_PRODUCT_WITH_PROVINCE_CITY` | 需求 21.21，**临时限制** |
| 品名以下 × 销售大区：拒绝 | `SubProductSalesRegionRule` | `SUB_PRODUCT_WITH_SALES_REGION` | 需求 21.21，**定稿**（以后放开省、市时这一条不动） |
| 品名 ×（省、市、销售大区）：拒绝 | `ProductRegionCrossProvisionalRule` | `PRODUCT_WITH_REGION_PROVISIONAL` | **暂定**，OQ-303、OQ-347，见下 |
| 只要用到省、市、销售大区，不管品类到哪一级：拒绝；地区只接受全国 | `SubNationalRegionProvisionalRule` | `SUB_NATIONAL_REGION_PROVISIONAL` | **暂定，临时限制**（OQ-412 已确认，业务方 2026-12-03：实现联立检查并批准以前全部保持，需求 21.25），见下 |
| 用到品名以下的层级时必须选定恰好一个品名 | `SubProductSingleProductRule` | `SUB_PRODUCT_NEEDS_SINGLE_PRODUCT` | 自行决定：整周期取哪一级、规格层级开不开放都按大类和品名定 |

要对着大类的配置判断的（`QueryRules.SCOPED`，在可见范围定了以后判，只看涉及的大类）：

| 规则 | 类 | 拒绝原因 | 来历 |
| --- | --- | --- | --- |
| 规格层级不超过大类开放的层级，也不超过品名当前的标准化深度；维度要在品名的模板里 | `SpecLevelRule` | `SPEC_LEVEL_NOT_OPEN`、`SPEC_LEVEL_BEYOND_DEPTH`、`DIMENSION_NOT_IN_TEMPLATE` | 08 第 1.1 节第 2 步，OQ-175 |
| 品名以下：起点是整周期的首日、终点是整周期的末日；整周期是旬、月、季、年，不含周；取哪一级读大类的配置；按时间展开不能比它细 | `WholePeriodRule` | `WHOLE_PERIOD_REQUIRED`、`WHOLE_PERIOD_TIME_GRAIN` | PV-133，US-S16 第 1、2 条 |
| 品名以下：当期未结束的周期不接受 | `UnfinishedPeriodRule` | `PERIOD_NOT_FINISHED` | 推断 N-89，单独一个类 |
| 地区不细于大类开放的粒度 | `OpenRegionGrainRule` | `REGION_GRAIN_NOT_OPEN` | 08 第 1.1 节第 2 步。规则还在；`SubNationalRegionProvisionalRule` 在的期间分地区的查询到不了这里 |
| 时间不细于大类开放的粒度 | `OpenTimeGrainRule` | `TIME_GRAIN_NOT_OPEN` | 同上 |
| 大类最细时间粒度比日粗时，范围由这个粒度的已结束的整周期拼成 | `OpenTimeRangeRule` | `TIME_RANGE_NOT_OPEN` | 自行决定，从严，待确认 |

“跨多个周期逐个周期判定”（推断 N-89）在 `WholePeriods.split`，准入只负责拆，判定归执行器。

几点要知道的：

- **材质一级算品名以下**（V0.14）：`QueryDim` 里 `MATERIAL`、`SPEC`、`THICKNESS`、`WIDTH`、`WALL_THICKNESS`、`DIM2` 都是；作行、作列、设条件都算。
- **分品类披露粒度里的 `subProductRegion` 准入不读**：种子里它是省或地级市，和已确认的规则不一致（T-M4-24 要把它改成只能是全国）。品名以下 × 地区一律拒绝，不看这一项。
- **省市和销售大区是两条规则、两个拒绝原因、两份测试**，不共用开关。清单 `QueryRules.SHAPE`、`QueryRules.SCOPED` 写死在代码里，没有配置项，从外面关不掉；`QueryRulesTest` 守着这份清单。
- **和地区有关的规则一共四条，互不依赖，各自可以单独拿掉**：品名以下 × 省、市（21.21 临时限制）、品名以下 × 销售大区（21.21 定稿）、品名 × 地区（暂定，等业务方选品名一级的补法）、只要用到地区（暂定，平台加的临时限制）。**同时命中几条时报更具体的那个**，顺序就是 `QueryRules.SHAPE` 里的顺序：品名以下 × 省、市 → 品名以下 × 销售大区 → 品名 × 地区 → 只要用到地区。例如“规格 × 省”报 `SUB_PRODUCT_WITH_PROVINCE_CITY`，“品名 × 省”报 `PRODUCT_WITH_REGION_PROVISIONAL`，“大类 × 省”“只按省”报 `SUB_NATIONAL_REGION_PROVISIONAL`。顺序只决定报哪个原因，不决定拦不拦得住。
- **整周期取哪一级**读的是 `DisclosureGranularityReader.snapshot().effective(大类).wholePeriod()`，不直接读表、不写死成旬。
- **拒绝一律是 2003（参数不合法，HTTP 400）**，不新增错误码；`QueryRejectedException.reason()` 给出是哪一条，提示是固定的话，不带数字、不带被屏蔽的内容。

### 暂定规则：品名 ×（省、市、销售大区）也拒绝

品名一级的联立已被试算证实（OQ-303、OQ-347，T-M4-19 的 `ProductLevelProbeTest`）：照现有规则，“省 × 品名”的表和销售大区在品名一级的数能用发布出来的数加减出不够门槛的合计。联立检查覆盖到品名一级、反推测试通过、业务方确认以前，这种交叉不出数。

`ProductRegionCrossProvisionalRule` 判的是：查询用到了品名（作行、作列，或设了品名条件），同时用到了省、市、销售大区（作行、作列或设条件）。它和 21.21 的两条互不依赖：删掉它，“品名以下 × 地区”照旧拒绝。业务方定了怎么补以后，改或删这一个类和 `QueryRules.SHAPE` 里的一行、它的测试 `ProductRegionCrossProvisionalRuleTest`。**没有做成配置开关，没有实现联立检查。**

它现在挡掉的（所有出口）：看板和多维查询里按品名看地区分布、选定品名以后按省、市、销售大区展开或只看某几个省市、量价视图里选定品名的分地区量价、销售大区 × 品名的全部查询。还能出的：全国的品名、大类 ×（省、市、销售大区）、不分品类的地区合计、全国的品名以下明细。

它**没有**挡住的、同样可能有问题的形态（不在已登记的禁令里，没有自己加）：大类只有一个品名在用时“大类 × 省”实质上就是“品名 × 省”；“全国的品名 × 时间”的联立。见 T-M4-06 的待确认问题。

上面“还能出的”里带地区的两种（大类 ×（省、市、销售大区）、不分品类的地区合计），**现在被下面一条暂定规则挡住了**；“大类只有一个品名在用时的大类 × 省”也随之被挡住。

### 暂定规则：分省、分市、销售大区的数一律暂不提供（平台加的临时限制）

T-M4-19 证实，凡是两个方向都出合计、每个方向三个以上成员的表都有同样的联立问题，“省 × 大类”也在内（OQ-412）；只按省、不分品类的合计，联立检查通过以前同样不打开。原型 2026-12-03 的定稿把上游所有分省、分市、销售大区的出数都标成“暂不提供”，全国照常（需求 N-103，待确认）。**这是平台加的临时限制，不是业务方的选择。**这条限制落在准入里，不靠“出数的功能还没有开发”守着。

`SubNationalRegionProvisionalRule` 判的是：查询用到了省、地级市、销售大区里的任何一个——作行、作列，或者设了条件（只设条件、不展开也算）。**不看品类到哪一级**：不分品类、大类、品名、品名以下都一样。拒绝是 2003，提示固定是“分省、分市、销售大区的数暂不提供”。全国（`NATION`）不拦，不带地区维度的查询不拦。

它是单独的一个类、单独的拒绝原因 `SUB_NATIONAL_REGION_PROVISIONAL`、单独的测试 `SubNationalRegionProvisionalRuleTest`，写死在 `QueryRules.SHAPE` 里，**不是配置开关，从外面关不掉**；没有实现联立检查，没有选修补办法。另外三条和地区有关的规则没有删、没有改，四条互不依赖（`QueryRulesTest` 守着）：拿掉这一条，那三条照旧拦各自的形态、原因不变；拿掉那三条，这一条自己也拦得住它们的形态。放开的条件是联立检查覆盖到分地区的表、反推测试通过、业务方确认；到时候删这一个类、`QueryRules.SHAPE` 里的一行、枚举里的一个原因和它的测试，并把 `QueryAdmissionTest`、`AggregatorQueryAdmissionIT` 里断言“分地区被拒绝”的用例改回去。

这条规则在的期间，**上游能出的只有全国的数**（所有出口：看板、多维查询、量价视图、导出、查询方案、定时发送、拉取接口）：

| | 现在 |
| --- | --- |
| 全国的合计、全国按大类、全国按品名、全国按品牌、全国按时间 | 能过准入 |
| 全国的品名以下（材质、规格等），选定一个品名、整周期 | 能过准入 |
| 按省、按地级市、按销售大区的任何数：不分品类的地区合计、大类 × 地区、品名 × 地区、品名以下 × 地区 | **拒绝** |
| 只看某一个或某几个省、市、销售大区（地区只作筛选条件），不管再按什么展开 | **拒绝** |
| 地区分布图、地区排名、分地区的量价、分地区的走势 | **拒绝**（都要用到地区维度） |

“能过准入”不等于现在能出数：品类有效池还没有数据来源（见下），出数的接口也还没有。

几件要照实说的事：

- `OpenRegionGrainRule`（地区不细于大类开放的粒度）还在清单里，但分地区的查询在它前面就被拒绝了，现在从准入的入口走不到它；它自己的测试（`OpenGrainRulesTest`）照旧。分品类披露粒度里“最细地区”那一项配成什么，现在对出数没有影响。
- 另外两条的提示里还留着现在走不通的建议：`SUB_PRODUCT_WITH_PROVINCE_CITY` 的“或者保留地区只看到品名”、`PRODUCT_WITH_REGION_PROVISIONAL` 的“或者按大类看地区”。照建议改了以后会被这一条拒绝。没有改这两句（那两条规则不动；这一条拿掉以后它们又是对的），登记在待确认问题里。
- **全国范围的表这一条不拦**，例如全国的“品名 × 时间”“大类 × 时间”。T-M4-19 认为它们也有同样的联立问题，但业务方没有表态、原型没有改，没有由开发线扩大（OQ-431）。

### 可见范围

- 范围只从 `VisibleScopeSource` 来，入参是登录态里的主体。上游查询服务里的实现是 `com.sdp.app.upstream.query.QualificationVisibleScopeSource`，读厂家资格登记（`QualificationScopeQueries.categoryCodesOfEnterprise`，集团取并集）。引擎模块依赖不到企业模块，所以用端口接。别的应用没有实现时用默认的 `VisibleScopeSource.NONE`：什么都看不到。
- 资格里登记着、品类树上已经没有的大类不算在范围里。
- 请求点名的大类或品名不在范围里、不存在、写法不对：都是 3101“无此品类”，同一个错误码、同一句话，分不出是哪一种。点名的是存在但在范围以外的大类时，另外交给 `OutOfScopeRequestSink` 记一笔（US-S07 第 7 条）；记不上不影响拒绝。
- 没有点名时，涉及的大类就是整个可见范围；点名只能收窄。范围外的大类不出现在 `AdmittedQuery` 的任何一处，也不去问它的有效池。
- 主体一个大类都看不到时抛 1102。正常到不了这里（没有有效资格的厂家在第 1 步就被拦了）。
- 可见范围变更（T-M1-09）做完以后接在 `VisibleScopeSource` 的实现里；准入组件不缓存范围，每次都问。
- `OutOfScopeRequestSink` 默认的实现只写日志（`LoggingOutOfScopeRequestSink`）。要记进 `scope_out_request_daily`（T-M1-09 的 `ScopeOutOfScopeRecorder`），上游查询服务的数据库账号要有这张表的写权限，现在没有，没有自己加。

### 品类有效池

- 家数从 `CategoryPoolSource` 来，够不够由披露内核判：每个涉及的资格大类、每一段日期各调一次 `DisclosureKernel.judgePool(家数, 参数)`，N_min 取自参数中心。
- **数据池还没有做（T-M3-11），现在没有家数的来源。默认的实现 `CategoryPoolSource.UNAVAILABLE` 哪一天都答“不知道”，准入对不知道的日期一律按不足处理：不返回数据。** 也就是说 T-M3-11 接上以前，任何大类任何日期都不出数。这是有意的，不编数、不当作够。
- T-M3-11 要做的：提供一个 `CategoryPoolSource` 的 Bean（会顶掉默认的），口径写在接口的注释里：按业务日期当日生效的池成员，不含冻结的，只数当日申报经营这个大类的；家数不变的日期合成一段；没有把握的日期不要返回。
- 来源答的日期段重叠、越出所问的范围：整个大类按不可用处理。

### 装配

`SdpQueryAdmissionAutoConfiguration`：三个端口各有一个默认的 Bean（应用自己登记了就用应用的）；`QueryAdmission` 只在同时有 `ParamReader`、`DisclosureGranularityReader`、`CategoryDirectory` 的应用里有。

| 应用 | 现在有没有 `QueryAdmission` | 说明 |
| --- | --- | --- |
| 聚合服务 | 有 | 三样都有；可见范围是默认的“什么都看不到” |
| 上游查询服务 | **没有** | 可见范围已经接了资格登记，但这个应用没有 `DisclosureGranularityReader`：它的数据库账号没有 `disclosure_granularity` 的授权，`SdpDisclosureParamsStoreAutoConfiguration` 也没有把它算进去。这两样在披露粒度那条线手里，授权不由各线自己加。加上以后 `QueryAdmission` 自动就有，不用再改这边的代码 |
| 业务后台 | 没有 | 不依赖引擎模块 |

没有 `QueryAdmission` 就没法出数，不会退回成不校验。参数或披露粒度读不到时抛 5820，不用默认值顶替。

### 没有做的

- 地区、销售大区、规格、材质这些条件里的成员合不合法（存在不存在、在不在范围里）不在这里查，由出数的代码查。品牌只收 `OWN`、`OTHER` 两个值。
- PV-23 的差集检查不在这里，也没有因为这个任务去动它；销售大区的功能本身还没有做，做的时候要先有 PV-23 的检查才能给成员。
- 企业管理员在企业内部再收窄可见范围（推断）没有做。
- 历史日期按哪一版参数判定没有定（OQ-172），现在给的是查询时刻的现行版本。
- 周期最后一天的数据发布了没有，由执行器查；准入只按日历判断周期结束没有（时区 Asia/Shanghai）。

### 测试

- `sdp-engine/src/test/java/com/sdp/engine/admission/`：每条规则一个测试类（`rule/` 下，含 `SubNationalRegionProvisionalRuleTest`），`QueryShapeParserTest`（不提供的维度和筛选）、`QueryAdmissionTest`（可见范围、有效池、参数、各出口一致）、`AdmissionStoryAcceptanceTest`（US-S07、US-U23、US-S16 逐条）、`QueryRulesTest`（清单写死）。都不连库。
- `sdp-aggregator` 的 `AggregatorQueryAdmissionIT`：真的 TiDB 上的品类树、参数、披露粒度；带性能自检。
- `sdp-upstream-api` 的 `UpstreamQueryAdmissionWiringTest`：可见范围接的是资格登记，范围外和不存在一模一样。

```bash
cd backend && flock /tmp/sdp-mvn.lock ./mvnw -B -o -pl sdp-upstream-api,sdp-aggregator -am test \
    -Dtest='com.sdp.engine.admission.**,UpstreamQueryAdmissionWiringTest,AggregatorQueryAdmissionIT' \
    -Dsurefire.failIfNoSpecifiedTests=false
```

## 上传条件规则

T-M2-04（SM-09；US-D11、US-D12、US-D13、US-S02；页面 PG-D04）。经销企业自己定“哪些数据上传到平台”：销售、库存各一套规则，每次保存生成一个新版本，可以指定生效时间、取消待生效、回滚到历史版本；ERP 经开放接口 `GET /openapi/v1/rules/effective` 拉当前执行的规则在本地先过滤，平台入口在写消息队列之前按同一份规则再过滤一次。代码在 `sdp-access` 的 `com.sdp.access.rule` 包，页面接口在 `sdp-downstream-api` 的 `com.sdp.app.downstream.uploadrule` 包，开放接口在 `sdp-open-gateway` 的 `RuleController`。

**没有做**的：

- **上传接口**（T-M2-06）。“写消息队列之前过滤”这一批做成了上传接口可以直接调的入口（见“给上传接口的入口”），上传接口做出来以前没有任何数据经过它。`OpenIngestPublisher` 没有动。
- **试算的数字**。试算要拿最近若干天已经上传的数据来算，现在没有这样的数据来源（上传、每日汇总都还没有）。留了接口 `UploadRuleTrialSource`，默认实现回答“现在没有来源”；试算的结果里 `available` 为 false、原因 `NO_DATA_SOURCE`，**不拿 0 充数**，“算出来是 0”和“现在算不了”分得开。做出上传和每日汇总的任务声明一个这个类型的 Bean 就接上了，页面接口和契约不用改。
- 页面（T-M2-22）。页面接口、契约、mock 这一批做了。
- 品名、材质的取值不核对（下游业务服务的账号对品名、材质的主数据表没有授权，这一批没有加）；“无库存经营标记”没有来源（一律按没有标记）；DN-23、DN-27、DN-28 是二期的。

### 表

迁移脚本 V250，一张表 `upload_rule_version`，在 `sdp_biz`。一家企业一种数据类型的一个版本一行，草稿也是一行。

- `conditions` 是条件集合的 JSON 数组，每个条件有 `mode`（`INCLUDE` 只上传、`EXCLUDE` 排除）、`dim` 维度、`op` 运算、`values` 取值（字典编码、ERP 的仓库编码、日期、十进制数字，都是字符串）、`labels` 取值的名称（保存时从主数据取的，只用来给人看）。`content_digest` 是判定用得到的那部分内容的指纹（SHA-256），`trial_digest` 是最近一次试算时的指纹，两个一样才算“试算过”。
- `open_marker`：草稿、待生效时是 1，别的状态是空。唯一索引 `(enterprise_id, data_type, open_marker)` 保证一种数据类型同时最多一份“没定下来的”（一份草稿或者一个待生效的版本），两个人同时建草稿只有一个插得进去。
- `version_no` 保存时才有，按企业和数据类型从 1 起编，不重用；取消待生效退回草稿的行留着原来的号，再保存时换新号。唯一索引 `(enterprise_id, data_type, version_no)`。
- `effective_at` 是生效时间（东八区）。**某一刻执行哪个版本只看这一列**，不看 `status`。
- 不分正式环境和沙箱环境、不分来源系统〔自行决定，待确认〕。

数据库账号：`sdp_biz` 对业务库本来就能读写（到期生效的任务在业务后台服务里）；这一批加了两条表级授权（`deploy/init/tidb/90-table-grants.sql` 末尾，**待确认**）：`sdp_downstream` 对这张表能查、插、改，不给删除；`sdp_gateway` 只能查。`sdp_upstream` 没有授权（PV-71：平台不向厂家披露企业是否设置了上传条件及其内容）。`UploadRuleGrantsIT` 用各个账号实际连库核对。

### 状态机

照 PRD 04 的 SM-09，四个状态：草稿（`DRAFT`）、待生效（`PENDING`）、生效中（`ACTIVE`）、已失效（`RETIRED`）。转换七条，写在 `UploadRuleStateMachine` 里，`UploadRuleStateMachineTest` 逐条对着：

| 从 | 做什么 | 到 | 谁做 |
|---|---|---|---|
| （无） | 新建或基于历史版本编辑 | 草稿 | 企业管理员、数据管理员 |
| 草稿 | 试算后保存，生效时间在将来 | 待生效 | 企业管理员、数据管理员 |
| 草稿 | 试算后保存，立即生效 | 生效中 | 企业管理员、数据管理员 |
| 待生效 | 到生效时间 | 生效中 | 系统（到时间执行） |
| 待生效 | 取消待生效 | 草稿 | 企业管理员、数据管理员 |
| 生效中 | 新版本生效 | 已失效 | 系统 |
| 已失效 | 回滚，以该版本内容新建草稿 | 草稿 | 企业管理员、数据管理员 |

- 别的转换报 3962。改状态都是带条件的更新，被别的操作抢先了报 3963。
- **某一刻执行哪个版本不靠定时任务**：过滤和给 ERP 的查询一律取“已保存、生效时间不晚于这一刻”里生效时间最晚的那个版本（`UploadRuleQueryService.effectiveAt`）。任务晚几分钟只是状态晚几分钟改、留痕晚几分钟记。页面上的状态也按时间算（`UploadRuleVersion.statusAt`），不等任务。
- **到期生效**：`UploadRuleActivator.activateDue` 把到了生效时间的待生效版本标成生效中、把原来生效中的标成已失效，逐条留痕（记在系统任务 `upload-rule-activate` 名下，替这家企业做的）。`UploadRuleScheduler` 按 `sdp.access.rule.activate-interval` 定时调，只有业务后台服务配了（五分钟）。几个实例同时跑没事（带条件的更新只有一个改得成）。企业自己改规则以前，服务也会先把本企业到期的标掉（`settle`）。
- 回滚不是把旧版本改回生效：已失效的那一行不动，另出一份内容相同的草稿（已经有草稿就换掉），试算、保存以后成为新版本。
- 不发通知：PRD 08 第 8 节没有上传条件规则的通知事件。

### 规则

- 条件（`UploadRuleConditions`）：一个条件是“只上传”或“排除”加一个维度、一种运算、一组取值。维度 18 个：核心的 12 个（大类、品名、材质、品牌、仓库、仓库所在地、流向地、客户类型、业务日期起点、单笔吨位、单笔数量、计量类型）和按品类模板的规格维度 6 个（直径、厚度、宽度、壁厚、负差、公斤数）。库存规则没有流向地、客户类型、单笔吨位、单笔数量（14 个）。业务日期起点只能是“只上传”。同一种条件类型、同一个维度、同一种运算只能有一条〔自行决定〕。一份规则最多 50 个条件，一个条件最多 200 个取值，一个取值最长 64 个字符。区间下限含、上限不含，按原始值判断，和平台的分段无关。不对的报 3969。
- 没有条件就是全量上传。从来没有保存过规则的企业也是全量上传。
- 取值核对（`UploadRuleValueLookup`，由应用提供）：下游业务服务里核对大类、品牌、仓库所在地、流向地在主数据里有没有，并把名称记进 `labels`；别的维度照存。
- 一种数据类型有待生效的版本时，不能改草稿、试算、保存、回滚（3965），要先取消它〔自行决定：原型是新保存的自动顶掉旧的待生效，待确认〕。
- 保存前必须试算（DN-24）：草稿的内容试算以后又改了的要重新试算（3964）。试算没有数据来源时也记“试算过”。
- 生效时间三种：立即、明天零点、指定的时刻（要晚于现在、不超过 365 天以后，3967）。同一种数据类型两个版本的生效时间不能一样（3963）。
- 和现在执行的规则内容一样的草稿不能保存（3968）；从来没有设过规则的企业可以把“全量上传”存成第一个版本。
- 取消待生效只能在生效时间到来以前（3966）；取消以后这一行变回草稿，试算的记录还在。
- 只经营非钢材的企业（准入时只选了非钢材品类）：能用的条件里没有钢材的规格维度和单笔吨位（US-D04 第 4 条）。
- 留痕：改草稿、保存、取消、回滚、到期生效各一条 `UPLOAD_RULE_CHANGE`（先留痕再动手），对象是这个版本，记数据类型、条件、版本号、状态、生效时间的前后值。试算不留痕。
- 权限照 PRD 01 第 3.4 节“上传条件规则”（`Feature.DN_UPLOAD_RULES`）：企业管理员、数据管理员能操作，接口对接员只能看，只读成员进不来。企业标识只取登录态；别的企业的版本按不存在处理（3960）。
- 入驻进度：准入已通过、入驻步骤“上传条件规则”还没完成的企业第一次保存规则时，把这一步标成已完成（`UploadRuleListener`，下游业务服务里接的线）。

### 一行数据留不留

`UploadRuleEvaluator`，纯函数。一个条件对一行有四种结果：符合、不符合、不适用（规格条件只管对应模板的品名，单笔吨位只管钢材、单笔数量只管非钢材；销售日汇总记录的单笔吨位、单笔数量只能在 ERP 端执行，平台这头一律不适用）、判断不了（条件管得到，但行上没有这个维度的值，例如品名还没对上标准品名）。

- 命中任何一个“排除”条件就过滤（排除优先，DN-22）；有一个“只上传”条件不符合也过滤；其余的留下。
- 不适用、判断不了的条件都不让这一行被过滤；判断不了而留下的行会数出来（`undetermined`）〔自行决定：平台不拿猜的结果丢数据；对上标准值以后要不要再判一次待确认〕。

### 错误码

x9xx 段的 60 至 69 归这里，定义在 `UploadRuleErrorCode`：

| 码 | HTTP | 什么时候 |
|---|---|---|
| 3960 | 404 | 没有这个规则版本（或者不是本企业的） |
| 3961 | 404 | 这种数据类型现在没有规则草稿（试算、保存时） |
| 3962 | 409 | 状态机不允许的转换 |
| 3963 | 409 | 带条件的更新没改动（被别的操作抢先了）；两个版本的生效时间一样 |
| 3964 | 409 | 保存前没有试算，或者试算以后草稿又改了 |
| 3965 | 409 | 这种数据类型已经有一个待生效的版本 |
| 3966 | 409 | 已经到了生效时间，不能取消 |
| 3967 | 400 | 指定的生效时间不晚于现在，或者太远 |
| 3968 | 400 | 请求内容不完整或者不对（包括和现在执行的规则一样的草稿） |
| 3969 | 400 | 条件不对（维度、运算、取值的个数或写法，主数据里没有的取值） |

### 页面接口

下游经销端“上传条件规则”页（PG-D04），契约里 `UploadRule` 开头的九个操作，都在 `DownstreamUploadRuleController`：

| 接口 | 做什么 | 权限 |
|---|---|---|
| `GET /api/downstream/upload-rules?dataType=` | 一种数据类型现在的样子：生效中的版本、待生效的版本、草稿，草稿相对现在执行的规则增减了哪些条件 | 看 |
| `GET /api/downstream/upload-rules/dimensions?dataType=` | 能用哪些条件：维度、运算、单位、适用的模板、固定的可选值、取值核不核对；条件个数、取值个数的上限 | 看 |
| `PUT /api/downstream/upload-rules/draft` | 把草稿换成给定的条件（没有草稿就建）。“放弃修改”就是把草稿换回现在执行的条件 | 操作 |
| `POST /api/downstream/upload-rules/draft/trial` | 试算草稿：近若干天的影响（参数 `ingest.ruleTrialLookbackDays`，默认 7 天）、无数据日提示 | 操作 |
| `POST /api/downstream/upload-rules/draft/save` | 把试算过的草稿保存成新版本，选生效时间，可以填变更说明（最长 200 字） | 操作 |
| `GET /api/downstream/upload-rules/versions?dataType=&cursor=&pageSize=` | 已保存的版本，版本号大的在前，键集分页（一页最多 100） | 看 |
| `GET /api/downstream/upload-rules/versions/{versionId}` | 一个版本 | 看 |
| `POST /api/downstream/upload-rules/versions/{versionId}/cancel` | 取消待生效的版本 | 操作 |
| `POST /api/downstream/upload-rules/versions/{versionId}/rollback` | 回滚：拿这个已失效版本的内容生成草稿 | 操作 |

试算的返回里，`impact`（影响）和 `noData`（无数据日）各有 `available`：为 false 时带 `unavailableReason`（现在只有 `NO_DATA_SOURCE`），数字字段不出现。mock（`frontend/src/mock/handlers/upload-rule.ts`）里销售的试算给的是“算得出来”的样子、库存给的是“算不了”的样子，页面两种都要处理；真的后端现在一律是“算不了”。

### 给 ERP 的生效规则拉取（开放接口）

`GET /openapi/v1/rules/effective`（US-S02，需求文档 DN-29），照“开放接入网关”一节的“怎么加一个开放接口”接进了网关：契约在 `contracts/open/sdp-open-gateway.yaml` 末尾（`openGetEffectiveRules`，结构名 `OpenRule` 开头），控制器是 `sdp-open-gateway` 的 `RuleController`。

- 入参两个，都可以不传：`dataType`（`SALES` 或 `INVENTORY`，不传是销售）、`at`（查哪一刻执行的规则，不传是现在；带时区的时刻，或者不带时区的东八区时刻；可以是将来，那时会生效的已保存版本也算）。写得不对报 2003。企业取自验签通过的应用，请求里带什么都不看。
- 返回 `version`（`v7` 这样的字符串；没有规则时明写 null）、`effectiveFrom`（没有规则时 null）、`dataType`、`include`、`exclude`。每个条件有 `dim`（`category`、`warehouse`、`bizDate`、`lineWeight` 这样的写法）、`op`、`values`（都是字符串，字典编码）、`labels`（有名称的条件才有）、`erpOnly`。和原型示例不一样的地方（取值是编码不是名称、数字写成字符串）写在契约的说明里〔自行决定，待确认〕。
- `erpOnly`：这个条件是不是只能在 ERP 端执行。只有“调用的来源系统今天按日汇总上传销售数据”而且条件是单笔吨位、单笔数量时为 true（DN-83：日汇总记录里没有单笔的量，平台入口没法再过滤）。来源系统今天的粒度问的是“上传设置查询”用的同一个只读入口。
- 草稿不算。执行哪个版本只看生效时间。规则按企业配置，沙箱的应用拿到的是同一份。
- 照样验签、算限流、看企业的板块状态（已暂停的能查，已退出的 3002）、记调用记录（接口名 `GET /rules/effective`）。
- 网关怎么用到 `com.sdp.access.rule`：经 `com.sdp.access.gateway.UploadRuleGatewayReader`（放在网关本来就能用的那个只读包里，收的、返回的都是这个包自己的类型）。架构规则没有放宽，新加了一条：`access.gateway` 包对上传条件规则只能用 `UploadRuleQueryService` 和几个值类型（`UploadRuleVersion`、`UploadRuleCondition`、`UploadRuleRow`、`UploadRuleDataType`、`UploadRuleDim`、`UploadRuleMode`、`UploadRuleOp`），不能用改规则的服务、到期生效的任务、状态机和数据访问类。
- 网关的账号只读一张表：`upload_rule_version`（这一批加的 SELECT）。

### 给上传接口的入口

上传接口（T-M2-06）在解析完一批数据、写消息队列之前调 `UploadRuleGatewayReader.filter`（网关里注入这个 Bean 就行）：

```java
UploadRuleGatewayReader.Filtered<Line> result = rules.filter(caller.enterpriseId(), UploadRuleGatewayReader.SALES,
        dailySummary,          // 这一批是不是销售日汇总记录；行级销售、库存快照是 false
        receivedAt,            // 平台收到这批数据的时间（东八区）
        lines,                 // 解析好的行
        line -> new UploadRuleGatewayReader.Row(line.bizDate(), categoryCode, productCode, materialCode, millCode,
                line.warehouseCode(), warehouseRegionCode, destRegionCode, line.customerType(), measureType,
                template, secondDim, line.weight(), line.quantity(), specValues));
// result.kept()          留下的，顺序不变：只有这些往消息队列里写
// result.filtered()      被规则过滤的条数：只把这个数记进批次结果
// result.undetermined()  留下的里面，有几条是有条件判断不了的
// result.versionNo()     用的是哪个版本；没有规则为 null
```

- **被过滤的数据不落盘只计数**（US-S02 第 1 条）：入口只返回留下的行和被过滤的条数，被过滤的行不许再往消息队列、归档、日志里放。
- 一批只读一次库（按“企业、数据类型、生效时间”走索引，读一行）。用的是**收到这批数据那一刻**执行的版本，不是业务日期那天的。
- `Row` 里的编码用字典下发给 ERP 的那一套（规则里存的也是它们）：大类编码、品名标识的文字、标准牌号、品牌标识的文字、6 位行政区划代码；仓库是 ERP 自己的仓库编码。对不上标准值、没有传的填 null——这样的行遇到要看这个值的条件是“判断不了”，留下并计数。`specValues` 的键是上传报文里 `specAttrs` 的字段名（`diameter`、`thickness`、`width`、`wallThickness`、`negTolerancePct`、`unitWeightKg`）。
- 先后顺序：按规则过滤要看的是这一行的原始内容，所以要在别的任务（例如价格上传的字段裁剪）改动行的内容之前做；过滤掉的行后面的步骤就不用再看了。
- 要缓存的话：不晚于现在的时刻，结果只会在有人立即生效地保存、或者待生效的版本到了时间时变，缓存的时间不要长过对“规则多久生效”的承诺；这一批没有做缓存。

### 查询走不走索引

`UploadRuleQueryPlanIT` 在一张 18,001 行的临时表上（其中一家企业 2,000 个版本）逐条看执行计划和扫描行数：某一刻执行的版本、草稿或待生效的版本、最大版本号、版本历史翻页、到期的待生效版本都走索引，扫描行数不随这家企业的版本数涨；几条按企业查的语句写了索引提示（一家企业的行在表里占得多的时候，优化器按代价算会改成扫全表）。结果写在 `backend/sdp-access/target/upload-rule-perf-report.txt`。

### 测试

- `sdp-access`：`UploadRuleConditionsTest`、`UploadRuleEvaluatorTest`、`UploadRuleStateMachineTest`、`UploadRuleErrorCodeTest`（纯逻辑）；`UploadRuleServiceIT`（照迁移脚本建的 `it_rul_svc_` 临时表，全部规则、并发、留痕、过滤）；`UploadRuleQueryPlanIT`（`it_rul_perf_` 临时表）；`UploadRuleGrantsIT`（正式表，企业 9655301 至 9655304，各账号的授权，网关账号经只读入口拉规则、过滤）。
- `sdp-downstream-api`：`DownstreamUploadRuleApiTest`（九个接口走 HTTP；替身登录的账号固定在两家种子企业，用例前后清这两家在规则版本表、入驻步骤表、准入表里的行）。
- `sdp-open-gateway`：`RuleControllerTest`（参数怎么认、结果怎么转）、`RuleOpenApiIT`（带签名走 HTTP，网关自己的只读账号读正式表；企业 9657000 至 9657099，Redis 键 `it:rul:gw:`，主题 `IT_RUL_GW_`）。
- `sdp-biz-api`：`UploadRuleActivateJobTest`（到期生效的任务在真的业务后台应用里；企业 9655400 至 9655499）。
- 架构规则“给网关的只读入口对上传条件规则只用只读的查询”和它的反例在 `SdpArchRules`、`SdpArchRulesTest`。

## 价格上传与字段丢弃

T-M2-05（SM-11；US-D14、US-D15、US-S03；DN-70 至 DN-78；页面 PG-D05 的“价格与金额上传”一块）。价格上传是企业一级的开关，默认关闭、自愿开启：开着的时候，范围以内的钢材行的价格和金额才收；关着、范围以外、非钢材的行，价格和金额字段在平台入口就丢弃，不进消息队列、不进原始归档。清单以外的字段（客户名称、业务员、成本、毛利一类）一律丢弃并在批次结果里提示。代码在 `sdp-access` 的 `com.sdp.access.price` 包，给网关的入口在 `com.sdp.access.gateway` 包（`PriceFieldGate`、`UploadIntakeGate`），页面接口在 `sdp-downstream-api` 的 `com.sdp.app.downstream.priceupload` 包。

**没有做**的：

- **上传接口**（T-M2-06）。“写消息队列之前丢弃字段”做成了上传接口可以直接调的入口（见“给上传接口的入口”），上传接口做出来以前没有任何数据经过它。`OpenIngestPublisher` 没有动。
- **清除的执行**。“清除已上传的价格”做到请求登记、状态、留痕、消息的结构和发布入口；真的去清明细在数据处理服务那一头（T-M2-06、T-M2-11）。应用里没有配清除消息的主题（`sdp.access.price.purge-topic`）时请求停在“已登记”，配了以后由 `PricePurgeDispatcher.redispatch` 补发。请求从“已交出去”推到“已清除完”的入口（`JdbcPricePurgeStore.markCompleted`）留着，现在没有人调。
- **“仅用于本企业自查与行业对标”**这个用途登记在状态机里，但本版不开放（选它报 3973）：行业对标还没有，开放了也没有地方用〔自行决定，待确认〕。
- 页面（T-M2-23）。页面接口、契约、mock 这一批做了。原型页面上“查看价格与金额权限成员”一块不是这个任务的交付项，没有做。
- 入驻步骤“上传设置”什么时候算完成没有定（OQ-219），这里不标。
- 品名、仓库的取值不核对（下游业务服务的账号读不到品名表；仓库是 ERP 自己的编码，平台没有清单）。

### 表

迁移脚本 V260、V261、V262，三张表，都在 `sdp_biz`。

- `price_upload_setting`（V260）：一家企业一行，主键 `enterprise_id`。**没有行就是关闭**；第一次开启时插入，以后只更新。范围四个维度（大类、品名、品牌、仓库）各存一个 JSON 字符串数组，空数组是这个维度不限；口径默认值三项；最近一次确认条款、开启、关闭的时间和开启的人；`setting_version` 每变更一次加 1。关闭以后范围和口径留着，再开启时带出来。
- `price_upload_change_log`（V261）：一次变更一行，只插入。类型 `SWITCH` 开关、`SCOPE` 范围、`USAGE` 用途、`DEFAULTS` 口径默认值、`PURGE` 清除；`summary` 一句话说明；改范围、改口径的在 `detail` 里记下改成了什么。索引 `(enterprise_id, change_id)`。
- `price_purge_request`（V262）：一个清除请求一行。范围 `ALL` 全部、`BEFORE_DATE` 业务日期早于某一天的；状态只往前走：`REQUESTED` 已登记 → `DISPATCHED` 已交给数据处理服务 → `COMPLETED` 已清除完。索引 `(enterprise_id, request_id)`、`(status, request_id)`。

设置是**企业一级**的，不分正式环境和沙箱环境、不分来源系统（DN-70 写的是“企业级开关”）。范围里用的编码和上传条件规则是同一套，也就是字典下发给 ERP 的写法：大类编码、品名编码（品名标识的十进制写法）、品牌编码（品牌标识的十进制写法）、ERP 自己的仓库编码。

数据库账号：这一批加了四条表级授权（`deploy/init/tidb/90-table-grants.sql` 末尾，**待确认**）：`sdp_downstream` 对设置表能查、插、改，对变更记录表能查、插，对清除请求表能查、插、改，三张表都不给删除；`sdp_gateway` 只能查设置表。`sdp_upstream` 没有授权（价格上传设置不对上游披露）。`PriceUploadGrantsIT` 用各个账号实际连库核对，并且核对库里这三张表上的授权和脚本里写的一条不多一条不少。

### 状态机

照 PRD 04 的 SM-11，三个状态：关闭（`OFF`，默认）、开启·参与披露（`ON_SHARE`）、开启·仅自查与对标（`ON_SELF`）。转换写在 `PriceUploadStateMachine` 里，`PriceUploadStateMachineTest` 逐条对着：

| 从 | 动作 | 到 |
| --- | --- | --- |
| 关闭 | 开启（参与披露） | 开启·参与披露 |
| 关闭 | 开启（仅自查与对标） | 开启·仅自查与对标 |
| 开启·参与披露 | 用途改为仅自查与对标 | 开启·仅自查与对标 |
| 开启·仅自查与对标 | 用途改为参与披露 | 开启·参与披露 |
| 开启·参与披露、开启·仅自查与对标 | 关闭 | 关闭 |
| 三个状态 | 清除已上传的价格 | 不变 |

别的都不允许（3970）：开着再开、关着再关、关着改用途、改成现在的用途。改设置是带版本号和原状态条件的更新，两个人同时改只有一个改得动，另一个报 3971。

### 规则

- **开启**要确认《价格数据授权条款》（3972），平台记下确认的时间。开启时可以带范围和口径默认值，不带就用上次留下的（从来没有设过：四个维度都不限；含税、仓库自提价、理计）。条款的文本和版本号现在没有地方存，只记了确认的时间〔待确认〕。
- **范围**（DN-71）：四个维度之间是“并且”，一个维度里的多个取值是“或者”。大类最多 50 个，其余每个维度最多 100 个，每个取值最多 64 个字符；取值去掉两头的空白、去重、排序以后存。大类要是启用、在受理范围内的钢材大类，品牌要在品牌字典里（在 `sdp-downstream-api` 里问主数据），品名和仓库只核对写法。不对的报 3975。只有开着的时候能改（3974），和现在的一样不用保存（3976）。
- **口径默认值**（DN-76）：是否含税、价格条件（仓库自提价、送到价）、计重方式（理计、磅计）。只有开着的时候能改（3974），和现在的一样不用保存（3976）。
- **关闭**即时生效；可以同时提交“清除全部已上传的价格”，这时关闭和登记清除请求在一个事务里，留一条变更记录。
- **清除**（US-D15 第 2 条）：什么状态下都可以提交，不改开关。范围是“指定业务日期之前”时要带日期、日期不晚于今天，“全部”时不带（3978）。事务里登记请求、写变更记录；事务提交以后才发消息，发出去了把状态推到“已交出去”，没发出去（没有配主题、消息队列连不上）请求留在“已登记”，接口照样成功。**任何地方都不返回清了多少行。**
- 只经营非钢材的企业没有价格上传设置（US-D04）：看设置时 `applicable` 是 false，六个修改接口都拒绝（3979）。是不是只经营非钢材在 `sdp-downstream-api` 里问企业模块的准入申请。
- 权限照 PRD 01 第 3.4 节“价格上传开关、范围、清除”（`Feature.DN_PRICE_UPLOAD`）：只有企业管理员能看、能改，别的下游角色看不到。企业标识只取登录态。
- **审计**：每次变更一条 `UPLOAD_SETTING_CHANGE`，对象是这家企业的价格上传设置（`PRICE_UPLOAD_SETTING`），单独提交的清除对象是清除请求（`PRICE_PURGE_REQUEST`）；前后值里是状态、范围、口径、清除范围，没有任何价格数据。**通知**：开关、范围、用途变了发 `DN_PRICE_SETTING_CHANGED`（DN-78）给本企业的企业管理员，事务提交以后才发；改口径默认值、提交清除不发（事件的变量只有开关、范围、用途三种）。

### 一行的字段留不留

`IngestFieldFilter` 是纯函数，`IngestFieldCatalog` 是每种数据（行级销售、销售日汇总、库存快照）收哪些字段的清单，照原型“接口文档”页的字段表。

- **白名单**：清单以外的字段一律丢弃（`FIELD_DROPPED`，“收到禁止字段或未定义字段，已丢弃不落盘”）。用白名单不用黑名单，是因为禁止字段叫什么各家 ERP 不一样，列不全；接口加字段时要在清单里加，不加就会被丢弃。清单里的字段值只收文字、数字、真假；`specAttrs` 只收认得的键。报文最外层的字段同样处理（`filterEnvelope`）。
- **价格组**（行级：`unitPrice`、`amount`、`taxIncluded`、`taxRate`、`priceTerm`、`provisional`、`paymentTerm`；日汇总：`amount`、`taxIncluded`、`priceTerm`、`provisional`；库存快照没有）整组留或者整组丢（`PRICE_DROPPED`）。丢的原因按这个先后判断：开关关着；不知道这一行是不是钢材（品名还没有映射）；非钢材；超出范围。**判断不了就丢**：行的大类、品名、品牌对不上标准值而范围限定了这个维度，算范围以外〔取最保守的做法，待确认〕。
- 提示里只有字段的名字（最多列 20 个）和条数，**没有字段的值**；被丢弃的值不出现在返回的任何地方，也不进日志。批次提示每种原因一条。

### 错误码

x9xx 段的 70 至 79 归这里，3970 至 3979 都用了，定义在 `PriceUploadErrorCode`：

| 错误码 | HTTP | 什么时候 |
| --- | --- | --- |
| 3970 | 409 | 状态机不允许的转换 |
| 3971 | 409 | 带条件的更新没改动（被别的操作抢先了） |
| 3972 | 400 | 开启时没有确认《价格数据授权条款》 |
| 3973 | 409 | “仅用于本企业自查与行业对标”暂未开放 |
| 3974 | 409 | 价格上传没有开启，不能改范围和口径默认值 |
| 3975 | 400 | 范围里有不对的取值 |
| 3976 | 400 | 和现在的设置相同，无需保存 |
| 3977 | 400 | 请求内容不完整或者不对（服务被直接调用时；页面接口缺字段报 2002） |
| 3978 | 400 | 清除范围不对 |
| 3979 | 409 | 只经营非钢材的企业没有价格上传设置 |

### 页面接口

九个，契约在 `contracts/openapi/sdp-downstream-api.yaml`（`PriceUpload`、`PricePurge` 开头的结构），控制器 `DownstreamPriceUploadController`：

| 接口 | 做什么 |
| --- | --- |
| `GET /api/downstream/upload-settings/price` | 现在的设置 |
| `POST /api/downstream/upload-settings/price/open` | 开启 |
| `POST /api/downstream/upload-settings/price/close` | 关闭，可以同时清除 |
| `POST /api/downstream/upload-settings/price/usage` | 改披露用途 |
| `PUT /api/downstream/upload-settings/price/scope` | 改范围 |
| `PUT /api/downstream/upload-settings/price/defaults` | 改口径默认值 |
| `GET /api/downstream/upload-settings/price/changes` | 变更记录 |
| `GET /api/downstream/upload-settings/price/purges` | 清除请求 |
| `POST /api/downstream/upload-settings/price/purges` | 提交清除 |

`PriceUploadWiringConfiguration` 把价格上传和主数据、企业模块接起来（非钢材企业、范围取值核对），并且接上了挂牌画像的“是否提供价格数据”（`com.sdp.enterprise.listing.PriceUploadLookup`，T-M1-11 留的）：开着而且参与披露才算提供。

### 给 ERP 的上传设置查询

`GET /openapi/v1/settings` 的 `priceUpload` 原来恒返回未开启；这一批声明了 `UploadSettingPriceLookup` 的 Bean（`PriceUploadSettingLookup`），开放接口没有改：开着的时候给出范围和口径默认值（价格条件是 `EX_WAREHOUSE`、`DELIVERED`，计重方式是“理计”“磅计”，和上传报文里的写法一样），关着的时候范围和口径是 null。

### 给上传接口的入口

上传链路里**上传条件规则过滤在前、字段丢弃在后**：先按规则决定这一行收不收，再对收下的行丢弃没开的价格字段和禁止字段。两步合在一个入口 `UploadIntakeGate` 里，上传接口（T-M2-06）解析完一批数据、写消息队列之前调它一次就行（网关里注入这个 Bean）：

```java
UploadIntakeGate.Outcome outcome = intake.apply(caller.enterpriseId(), PriceFieldGate.DataType.SALES_LINE,
        receivedAt,            // 平台收到这批数据的时间（东八区）
        lines.stream().map(line -> new UploadIntakeGate.Row(
                line.fields(),     // 这一行解析出来的字段（原样）
                ruleFactsOf(line)  // 给规则过滤看的事实：UploadRuleGatewayReader.Row，见“上传条件规则”
        )).toList());
// outcome.rows()           留下的行，已经丢掉了不收的字段：只有这些往消息队列和原始归档里写
// outcome.sourceIndexes()  留下的每一行是原来的第几行
// outcome.filtered()       被规则过滤的条数；outcome.undetermined() 留下的里面有条件判断不了的条数
// outcome.rowHints()       留下的每一行的提示（PRICE_DROPPED、FIELD_DROPPED）；outcome.hints() 批次提示
// 报文最外层的字段另外过一遍：fields.applyEnvelope(type, envelope)
```

- 第一步原样调 7A 的 `UploadRuleGatewayReader.filter`（日汇总记录带上日汇总的标志，库存快照按库存规则）。**被规则过滤的行到此为止**：不进第二步，不计入 `PRICE_DROPPED`、`FIELD_DROPPED` 的条数，内容不出现在返回里。
- 第二步只对留下的行调 `PriceFieldGate.apply`。是不是钢材、大类、品名、品牌直接用第一步那份事实里的（计量类型是吨位的算钢材，是数量的算非钢材，没有的算不知道），上传接口不用给两遍。
- 这个先后有测试守着（`UploadIntakeGateIT`，用真实的规则服务和价格服务）：五行里两行被规则过滤，字段丢弃只拿到留下的三行，被过滤的行带的价格和客户名称不计进丢弃的条数、不出现在返回里；反过来做的话丢弃条数会是另一组数。
- 一批读两次库：规则一次、价格上传设置一次（都是按主键或索引的点查）。用的是收到这批数据那一刻的设置。
- 只要字段丢弃、不要规则过滤的地方（例如沙箱里只想看提示）可以单独用 `PriceFieldGate`。
- 架构规则管着：`access.gateway` 包对 `access.price` 只能用只读的读取和丢弃字段的纯函数，改设置、提交清除的类和数据访问类到不了网关手里。

### 查询走不走索引

`PriceQueryPlanIT` 在三张共 19,000 行的临时表上（设置 5,000 行；变更记录 9,000 行其中一家企业 3,000 行；清除请求 5,000 行其中一家企业 2,000 行、300 行停在已登记）逐条看执行计划和扫描行数：设置按主键点查（上传接口每批问一次的就是它，扫描 1 行）；变更记录、清除请求的翻页走企业和标识的索引，一页 20 条扫描 42 行、最大的一页 100 条扫描 202 行，不随这家企业的行数涨；停在已登记的清除请求走状态索引；三条更新都按主键定位。按企业翻页的语句写了索引提示。结果写在 `backend/sdp-access/target/price-upload-perf-report.txt`，交任务时的一份在 `docs/dev/acceptance/T-M2-05/`。

### 测试

- `sdp-access`：`PriceUploadStateMachineTest`、`PriceUploadErrorCodeTest`、`PriceScopeTest`、`PricePurgeMessageTest`、`IngestFieldFilterTest`（纯逻辑）；`PriceUploadServiceIT`（照迁移脚本建的 `it_prc_svc_` 临时表，全部规则、并发、留痕、通知）；`UploadIntakeGateIT`（`it_prc_ord_` 临时表，规则过滤在前、字段丢弃在后）；`PricePurgeDispatchIT`（`it_prc_mq_` 临时表，清除消息经真实的 RocketMQ，主题 `IT_PRC_PURGE`）；`PriceQueryPlanIT`（`it_prc_perf_` 临时表）；`PriceUploadGrantsIT`（正式表，企业 9660901 至 9660904，各账号的授权）。测试企业在 9660000 至 9664999 里。
- `sdp-downstream-api`：`DownstreamPriceUploadApiTest`（九个接口走 HTTP；替身登录的账号固定在两家种子企业，用例前后清这两家在三张表里的行和这个测试写的准入申请）、`DownstreamPriceUploadPermissionTest`。
- `sdp-open-gateway`：`UploadSettingOpenApiIT` 里补了“价格上传开着的企业”一个用例（网关自己的只读账号读设置表）。
- 架构规则“给网关的只读入口对价格上传只用只读的读取和丢弃字段的纯函数”和它的反例在 `SdpArchRules`、`SdpArchRulesTest`。

## 测试数据生成器

`backend/sdp-datagen`（包 `com.sdp.datagen`）是给测试环境和压测造数据的命令行程序（T-M0-13）。它不是六个应用之一，不随应用部署：只依赖 `sdp-common`、`sdp-ports`、`sdp-masterdata`、`sdp-enterprise`，任何模块、任何应用都不许引用它（架构规则和 `DatagenArchitectureTest` 把着）。

平时不直接调它，用 `deploy/datagen.sh`：它负责打包、从测试环境的配置里取地址和密码。

### 用法

```bash
deploy/datagen.sh plan [S|M|L]...   # 只算不写：每一档每个域要造多少行。不连数据库
deploy/datagen.sh load S            # 灌入 S 档现在能造的数据
deploy/datagen.sh status            # 库里现在有多少造数的行、断点文件记着什么
deploy/datagen.sh clean             # 把造数工具造的数据清掉
deploy/datagen.sh seed              # 环境初始化完以后调用：灌 S 档，已经灌过就什么都不做；SEED_DATAGEN=0 时跳过
```

`load` 的选项：

| 选项 | 意思 | 默认 |
|---|---|---|
| `--seed 数字` | 种子 | 20260101 |
| `--as-of 年-月-日` | 基准日期：数据就像是这一天看到的样子，所有时间都在它之前 | 今天（东八区） |
| `--batch-rows 数字` | 每批（一条语句、一个事务）多少行，1 到 1000。`clean` 也有 | 500 |
| `--threads 数字` | 几个线程同时写，1 到 16 | 1 |
| `--rows-per-second 数字` | 每秒最多写（删）多少行，0 是不限。`clean` 也有 | 0 |
| `--not-shared-env` | M、L 两档必须加，见下面“M、L 两档” | |

退出码：0 成功；1 执行失败，或者做完以后库里的行数和计划的对不上；2 用法不对，或者被拦住了。

`deploy/datagen.sh` 认的环境变量：`SEED_DATAGEN=0`（`seed` 什么都不做，写在 `deploy/.env` 里）、`DATAGEN_SKIP_BUILD=1`（不重新打包）、`DATAGEN_JAVA_OPTS`（默认 `-Xmx256m -XX:+UseSerialGC`）、`MAVEN_ARGS=-o`（打包时不联网）。造数工具在宿主机上运行，要 JDK 17 以上；第一次执行会排队打包（`flock /tmp/sdp-mvn.lock`），之后代码没变就不再打。断点文件在 `deploy/.runtime/datagen/checkpoint.properties`。

程序自己认的环境变量（脚本会设好）：`SDP_TIDB_ADDRESS`（交易库的地址）、`SDP_DATAGEN_BIZ_PASSWORD`（`sdp_biz` 账号的密码）、`SDP_DATAGEN_CHECKPOINT`（断点文件放哪）。

### 三档规模

规模照 `docs/dev/performance.md` 第 4 节，行数按第 1 节的假设算（下游企业小、中、大型占 70%、25%、5%，单家日均销售 30、250、1,300 行，库存 200、1,500、6,000 行）：

| 档 | 下游企业 | 数据池 | 历史 | 模型算出来的明细行数 | 第 4 节写的 | 差 |
|---|---|---|---|---|---|---|
| S | 200 | 5 | 30 天 | 5,781,000 | 约 600 万 | -3.7% |
| M | 2,000 | 50 | 90 天 | 173,430,000 | 约 1.7 亿 | +2.0% |
| L | 20,000 | 500 | 400 天 | 7,708,000,000 | 约 76 亿 | +1.4% |

差出来的几个百分点是文档自己取整造成的：按第 1 节的比例，单家日均是 963.5 行，第 4 节是按约 950 行再取整写的。模型以第 1 节为准，`ScaleProfileTest` 把这几个数钉住了。

第 1 节没有写的量，造数工具要么自己定了一个（代码和 `plan` 的输出里都标着“自定”），要么没有算（`plan` 里写“没有算”）。按非基线规模折算的办法也是自定的：企业物料映射、企业日粒度事实按下游企业数折算，名额日台账按数据池数折算。

### 现在造什么

只造表已经有了的域，都在业务库 `sdp_biz` 里：

| 域 | 表 | S | M | L |
|---|---|---|---|---|
| 企业 `enterprise` | `enterprise` | 205 | 2,049 | 20,490 |
| | `enterprise_downstream_status` | 200 | 2,000 | 20,000 |
| | `enterprise_status_event` | 427 | 4,270 | 42,700 |
| 购买主体和集团归并 `buyer` | `buyer` | 6 | 51 | 510 |
| | `buyer_member` | 7 | 31 | 304 |
| 标准仓库 `warehouse` | `md_warehouse` | 30 | 300 | 3,000 |
| | `md_warehouse_alias` | 60 | 600 | 6,000 |
| 合计 | | 935 | 9,301 | 93,004 |

造出来的行和企业模块、主数据模块自己写出来的一样（用的是它们的枚举、状态机、名称归一和疑似重复的判断），各种状态都有：

- **企业**：下游企业数、有效的上游企业数（等于数据池数）是第 4 节的数。自定的部分：数据池数的 4%（至少 1 家）是又有上游又有下游身份的企业；板块状态是正常 90%（其中 5% 暂停过又恢复）、入驻中 4%、已暂停 3%（企业自己暂停的和运营暂停的二比一）、退出冷静期 1.5%、已退出 1.5%；入驻来源是厂家带动 50%、一级代理带动 20%、平台运营邀请 15%、自主注册 15%。每家企业的状态变更事件是用状态机一步步走出来的，都标成“已经发出”，补发器不会拿它们去发通知。
- **购买主体和集团归并**：每家有上游身份的企业一个购买主体。自定的部分：数据池数的 20%（至少 1 个）是集团，每个集团名下 2 到 3 家已生效的关联贸易公司，每五个集团里有一个另带待复核、已解除、复核不通过的各一条；数据池数的 2%（至少 1 家）是已经归并进集团的关联钢厂（它自己的购买主体是“已归并”），所以有上游身份的企业比数据池数多这几家。
- **标准仓库**：数量是自定的（第 1 节没有写）：下游企业数的 15%，至少 20 个，平均每个城市 6 个。挂在库里现有的、启用的地级行政区下面（只读行政区划，不造也不改）。每个城市的第一个仓库是启用的，其余的 85% 启用、5% 启用但疑似和第一个重复、7% 停用、3% 已经合并到第一个；每个仓库一个标准名称，另有 0 到 2 个别名。

企业名称都以“造数”开头，统一社会信用代码以 `XXGEN` 开头，仓库名称以“造数”开头、地址是“某省某市造数大道几号”，一看就是假的。“谁操作的”这类列填的是三个虚构的用户标识（8,900,001 至 8,900,003），没有对应的账号。

造数工具不写审计库（审计库只能追加，造进去就清不掉了），也不往行政区划的变更记录里写。

### 还造不了的

表或者接口契约还没有的域，只在 `plan` 里列出要造多少行、在等哪个任务。表做出来以后照下面“怎么加一个生成器”补上：

| 域 | 等哪个任务 | 行数 |
|---|---|---|
| 品类、统计维度、材质和品牌 | T-M1-01、T-M1-02、T-M1-03 | 没有算（第 1 节没有给假设） |
| 下游企业的应用和密钥 | T-M2-01 | 没有算（同上） |
| 企业物料映射 | T-M2-09 | 每家下游企业 2,000 条 |
| 销售明细 | T-M2-06、T-M2-07 | 见“三档规模” |
| 库存明细 | T-M2-08 | 见“三档规模” |
| 上传报文（走上传接口灌入） | T-M2-01、T-M2-02（网关的接口契约）、T-M2-06、T-M2-08 | 按批算：每家每天报一次，一批不超过 1,000 行 |
| 数据池、成员和名额日台账 | T-M3-06、T-M3-07 | 数据池成员没有算（第 1 节没有写每个数据池有多少成员） |
| 企业日粒度事实 | T-M4-01、T-M4-02 | 每家下游企业每天 475 行 |

所以现在 `load S` 灌进去的只有 935 行，不是第 4 节说的约 600 万行：明细表还没有。

### 标识段

造数工具的标识是按“第几个”直接算出来的，不用雪花标识。段是它专用的，别的数据不要用：

| 什么 | 范围 | 怎么算 |
|---|---|---|
| 企业、购买主体 | 8,000,001 至 8,999,999 | 有上游身份的从 8,000,001 起，只有下游身份的从 8,100,001 起；购买主体的标识等于它本部企业的标识 |
| 标准仓库 | 8,000,001 至 8,999,999 | 第几个仓库 |
| 集团归并关系 | 80,000,010 至 89,999,999 | 企业标识乘 10 加序号 |
| 状态变更事件 | 800,000,100 至 899,999,999 | 企业标识乘 100 加版本号 |
| 仓库的名称和别名 | 800,000,100 至 899,999,999 | 仓库标识乘 100 加序号 |

和别人不重叠：种子企业从 9,200,001 起，自动化测试用 9,500,000 至 9,599,999，真实的雪花标识是 17 位以上。选比它们都小的段，是因为后台的列表按标识从大到小排，种子和测试的数据排在前面，不会被造数企业挤到后面的页里。这些数在 `GenIds` 里，定了以后不要改：清理只认这些范围，改了以前造的数据就清不掉了。

### 可重现、重复执行、断点续造

- **可重现**：档位、种子、基准日期都一样，造出来的数据就一模一样，和哪一次执行、单元按什么顺序造、几个线程一起造都没有关系。标准仓库落在哪些城市还取决于库里现有的行政区划：行政区划变了，选出来的城市会不一样。`ReproducibilityTest` 把 S 档默认种子的数据钉住了：改了算法、分布、名称的写法它就会失败，这时要在交付说明里写明“以前造的数据复现不出来了”。
- **重复执行**：写入一律是“主键或唯一键冲突就跳过”，不覆盖、不改已经有的行。全部造完以后一张表一张表地数库里造数的行，和计划的行数核对，对不上退出码是 1。所以原样再执行一次 `load`，一行都不会多。
- **断点续造**：每个域分成若干单元（比如每 200 家企业一个单元），造完一个记一个，记在断点文件里，连同档位、种子、基准日期。断了以后原样再执行一次 `load`，只补没造完的单元。不写 `--as-of` 时用的是断点里记的基准日期，隔了一天接着造也对得上。
- 几种对不上的情况会被拦住，免得两批不同的数据混在一起：库里有造数的行，这一次指定的档位、种子、基准日期和断点里记的不一样；库里有造数的行，但断点文件找不到了。提示都是“先执行 clean”。
- 断点文件还在、库里已经没有造数的行（`deploy/env.sh reset` 以后就是这样），当成环境重建过，从头造。

### 清理清什么

`clean` 只认造数工具自己的标识段，和库里是哪一档、有没有断点文件都没有关系，按和灌入相反的顺序一张表一张表、一批一批地删：

- 企业：标识在造数段里，而且统一社会信用代码以 `XXGEN` 开头，两个条件都满足才删；
- 板块状态、状态变更事件、购买主体、归并关系：企业标识在造数段里的。有人在页面上操作过造数企业多出来的行（标识是雪花的）也跟着删，企业没了它们没有留着的道理；
- 标准仓库：标识在造数段里的；名称和别名：造数的，以及指向造数仓库的。

种子企业、自动化测试的企业、雪花标识的数据不在这些范围里，`DatagenLoadCleanIT` 有一条测试专门证明清理前后它们一行不少、一列不变。

### 写库的方式

- 账号：业务后台服务的 `sdp_biz`。企业、购买主体、标准仓库这些表本来就是业务后台负责写的。造数工具不建账号、不加授权。
- 写入走数据访问基座的 `BatchWriter`，一条语句、一个事务最多 1,000 行，默认 500 行；访问数据库的代码都在 `com.sdp.datagen.persistence.biz` 里。
- 并发和速度可以限：`--threads`、`--rows-per-second`。默认一个线程、不限速，S 档现在这点数据用不着调。

### M、L 两档

共用测试环境的 TiKV 内存上限只有 4 GB，空闲时就占到 2.5 GB 上下。**M、L 两档在共用环境上只许 `plan`**。`load M`、`load L` 不加 `--not-shared-env` 会被拦住（脚本拦一道，程序自己再拦一道），加了表示“我确认连的不是共用环境”。

### 已知的限制

- 造数用的企业标识、仓库的市内序号被别的数据占了（比如有人先在同一个城市手工建了仓库），那几行会被跳过，不会覆盖别人的行；做完以后的行数核对会报出来。先 `clean` 再处理占位的数据。环境重建以后表是空的，不会碰到。
- 别人手工建的、指向造数仓库或造数购买主体的数据（比如把一家真的测试企业归并到造数的集团名下），`clean` 以后会悬空或者被一起删掉（归并关系按购买主体标识删）。不要拿造数的行当别的测试数据的上级。
- 造数段里如果有信用代码不是 `XXGEN` 开头的企业，企业那一行不会删，但挂在它名下的状态、事件、购买主体会被删：这一段是造数专用的，别的数据不要放进来。
- 造出来的是“基准日期那天的样子”。应用和定时任务会把它们当真的数据接着处理：退出冷静期的那几家，到期以后会被定时任务办成已退出。
- 造数工具不经过业务接口，不留审计、不发通知、不发状态变更的领域事件。要测这些，走页面或者接口。

### 怎么加一个生成器

新的表做出来以后（例如 T-M2-06 做了销售明细表）：

1. 在 `com.sdp.datagen.domain.某个域` 下写一个类实现 `DomainGenerator`。它只管算出要写的行，交给 `RowSink`；分批、限速、落库、断点、清理都由框架做。要守的四条规矩写在 `DomainGenerator` 的注释里：一行的内容只由档位、种子、基准日期和“第几个”决定（随机数从 `GenContext.random()` 取，不用当前时间、`java.util.Random`、雪花标识）；主键在 `GenIds` 的标识段里自己算；分成互不相干的单元，每个单元几千行以内；同一个单元里被引用的表先写。
2. 行数从 `ScaleProfile` 取（销售、库存明细的行数已经在里面），在 `plan()` 里返回每张表的行数和依据。
3. 在 `Domains.generators()` 里登记，被别的域引用的排在前面；把 `Domains.planned()` 里对应的那一项删掉。
4. 落库的那一半：表在业务库里，就在 `JdbcBizGenStore` 里补上这张表数行数和清理的 SQL（表名字段要配一个 `DEFAULT_XXX` 常量，SQL 守卫靠它认表）；表在别的库里（明细库、数据池结果库、事实库），照 `persistence.biz` 的样子加一个 `persistence.库名` 的包，实现 `GenStore`，再到 `DatagenCli.stores()` 里接上。用哪个账号：本来负责写这张表的应用的账号，查 `SdpApp`。
5. 要多依赖一个模块（比如明细库的公共代码 `sdp-detail`），在 `sdp-datagen/pom.xml` 里加，并且在 `SdpArchRules` 的 `datagenDependsOnlyOnCommonPortsMasterdataEnterprise` 里把它放进允许的清单，同时改规则的描述和 `SdpArchRulesTest` 里登记的那一条。
6. 测试：照 `EnterpriseAndBuyerGeneratorTest` 写不连库的规则测试；把新表加进 `DatagenItDb` 的建表清单和 `DatagenLoadCleanIT`；`PlanReportTest`、`ReproducibilityTest` 里钉住的行数和摘要跟着改。
7. 走上传接口灌入（不直接写库）的生成器还没有先例：等网关的接口契约定了（T-M2-02），它的 `GenStore` 换成调接口的实现，行数在 `plan` 里已经按批算好了。

### 测试

- 不连库的：规模模型（`ScaleProfileTest`、`PlanReportTest`）、框架（`CoreBuildingBlocksTest`、`LoadAndCleanRunnerTest`）、三个域的规则（`EnterpriseAndBuyerGeneratorTest`、`WarehouseGeneratorTest`）、可重现性（`ReproducibilityTest`）、命令行的用法和拦截（`DatagenCliTest`）、架构规则（`DatagenArchitectureTest`）。
- 连真的 TiDB 的（类名以 `IT` 结尾）：`DatagenLoadCleanIT`、`DatagenCliIT`。用照迁移脚本建的临时表（`it_datagen_` 开头，跑完删掉），不往正式的表里写；被测代码用 `sdp_biz` 账号。一条测试最多写七千行上下。内容是造、查（行数、逐列的内容、用企业模块和主数据模块自己的读法读回来）、重复执行、断点续造、四个线程一起造、清、查干净，以及清理不动别人的数据。
- 正式表上的效果不在自动化测试里：`deploy/datagen.sh load S`、`clean` 要手工跑。

## 架构测试

规则在 `sdp-test-support` 的 `SdpArchRules` 里，每个应用有一个 `XxxArchitectureTest`，检查这个应用类路径上的全部正式代码：

- 模块依赖方向：见上面“模块”表的“可以依赖”一列；库模块不依赖应用；应用之间互不依赖；正式代码不依赖测试支持模块。
- 披露判定内核不依赖 Spring、不依赖数据库。
- 访问数据库的代码只在 `persistence.库名` 的包里，包名必须写明是哪个库。
- 每个应用的类路径上不能有它不该用的库的访问代码，它自己的代码也不能引用。比如往 `sdp-masterdata` 里加了访问明细库的代码，`sdp-upstream-api` 和 `sdp-biz-api` 的测试就会失败，因为这两个应用都引用了 `sdp-masterdata`。
- 事实库的访问代码只在引擎模块里，只有引擎模块能用。
- `sdp-detail` 只能依赖 `sdp-common`；引擎模块不能依赖 `sdp-detail`（上游查询服务引用了引擎模块，它碰不到明细库）。
- 适配端口的本地替身（`com.sdp.ports..stub..`）只能由端口模块自己按配置登记，其他模块只能用端口接口。
- `sdp-audit` 只能依赖 `sdp-common`；审计库的访问代码只在 `sdp-audit` 里，业务代码通过 `com.sdp.common.audit` 的接口留痕。
- `sdp-notify` 只能依赖 `sdp-common`、`sdp-ports`；通知组件的实现只能由应用引用，其他模块发布通知用 `com.sdp.common.notify` 的发布接口。
- `sdp-params` 只能依赖 `sdp-common`；参数中心的实现只能由应用引用，其他模块读参数、登记变更类型用 `com.sdp.common.params` 的接口。
- `sdp-enterprise` 只能依赖 `sdp-common`、`sdp-ports`；其他库模块不依赖它，只有应用和造数工具引用。
- `sdp-datagen` 只能依赖 `sdp-common`、`sdp-ports`、`sdp-masterdata`、`sdp-enterprise`；任何模块和应用都不能引用它。
- `sdp-access` 只能依赖 `sdp-common`、`sdp-ports`；其他库模块不依赖它，只有应用引用。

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

1. 先在 `contracts/openapi/<应用>.yaml` 里写契约（约定见 `contracts/README.md`），前端重新生成。
1. 控制器放在应用的包里，写完整的地址（带本应用的前缀），返回 `ApiResponse`。
1. 在控制器方法上声明权限（见“怎么声明权限”），不声明启动失败。
1. 参数用 Bean Validation 注解校验（`@Valid`、`@NotNull` 等），校验失败由统一异常处理返回 2002 或 2003。
1. 当前的人和企业从 `RequestContext` 取，不从请求里取。
1. 出错抛 `BizException`，错误码用已有的，没有合适的就在本模块的错误码枚举里加。
1. PRD 要求留痕的操作加 `@Audited` 或用 `AuditLogger`（见“审计留痕”）。
1. 写测试：正常情况、校验失败、没登录、换一个企业或角色拿不到；要登录的应用级测试写 `@Import(InMemoryAuditConfig.class)`。跑本应用的 `*ApiContractTest`。

## 代码规范检查

`./mvnw verify`（以及 `package`、`test`）在每个模块的最开始用 Checkstyle 检查主代码和测试代码，有一处不合就失败，报出文件、行号和原因。只想跑这一项：`./mvnw checkstyle:check`，全部模块大约 5 秒。

规则在 `config/checkstyle/checkstyle.xml`，只有“一定是写错了”或者项目明文规定的那几类，不管排版风格（缩进几格、一行多长、花括号放哪），所以不需要批量改代码：

| 规则 | 说明 |
|---|---|
| 不用制表符；行尾不留空白；文件以换行结尾 | |
| 没用到的引入、重复的引入不留；不用 `import xxx.*`（静态引入一个枚举的全部常量可以） | |
| 不用 `@Disabled` | 测试不许跳过，见 `.cursor/rules/10-backend-java.mdc`“测试” |
| 主代码不用 `System.out`、`System.err`、`printStackTrace()` | 用日志组件；测试代码不查这一条（性能自检要打印测到的数字） |
| 一定是写错了的 | 类名和文件名不一致、只改写了 `equals` 没改写 `hashCode`、字符串用 `==` 比较、空语句、`switch` 漏了 `break`、`if`/`for` 不带花括号、长整型用小写 `l`、数组写成 `int a[]`、修饰符顺序不对等 |

要加规则：先在全部模块上跑一遍，现有代码一处都不违反再加，或者把违反的地方一起改掉；不要加排版风格的规则。

分层、依赖方向、数据库访问纪律不在这里，那些由上面的架构测试和守卫测试管。

后端、前端、端到端的检查一次跑完：仓库根目录下 `scripts/check-all.sh`，用法见脚本开头的说明。
