---
cursor:
  subagentId: "bc-231b2ae0-3297-531b-abc4-80bfa9280d3d"
---

# 06 时序图

依据：需求文档 V0.11 的第 12 章（接口）、13.3（后端服务划分）、13.5 至 13.7；业务流程见 [03](./03-business-flows.md)，状态见 [04](./04-state-machines.md)。 2026-11-30 已按需求文档 V0.13 同步：三处跨范围和回补的防反推处理（PV-132 至 PV-134），名称（下游经销端、经销企业、生产厂家），集团主体的范围。

## 0. 约定

- 参与者取自需求文档 13.3 的服务划分。服务怎么拆、是否合并部署由研发决定，这里的重点是**谁调用谁、哪些数据不能跨过哪条边界**。
- 前端页面与后端之间的接口遵循货袋子现有的网关和鉴权约定（待货袋子答复），图中不画货袋子网关。
- 实线箭头是同步调用，虚线箭头是返回；经消息队列的异步处理在图中写明。
- 审计日志的写入每一步都有，图中只在关键处画出。
- 图中的调用顺序是〔PRD 细化〕；规则本身都有需求编号，写在图后的说明里。

参与者与存储：

| 参与者 | 职责 | 能读写的数据 |
|---|---|---|
| 开放接入网关 | 签名、防重放、限流、幂等 | Redis |
| 接入服务 | 接入校验、二次过滤、丢弃禁止字段、写消息队列 | 业务库（批次）、消息队列 |
| 数据处理服务 | 字段校验、映射、业务校验、落明细、归档 | 明细层、原始归档、业务库（批次、报送行为记录） |
| 规则服务 | 上传条件规则、上传设置 | 业务库 |
| 主数据服务 | 字典、映射、模板、分段、取值表 | 业务库 |
| 聚合引擎 | 事实生成、两级聚合、披露判定、上卷 | 事实层、预聚合层 |
| 上游查询服务 | 语义化查询、缓存、审计 | 披露结果缓存。对明细层无权限 |
| 下游自查服务 | 汇总、明细自查、报送状态 | 明细层（强制带企业标识）、报送行为记录 |
| 交易服务 | 商品、订单、名额、数据池、台账 | 业务库 |
| 渠道带动服务 | 名单、邀请、带动关系、达标、奖励 | 业务库、报送行为记录。对明细层、事实层、预聚合层无权限 |
| 导出服务 | 异步生成文件、水印、指纹 | 对象存储 |
| 通知服务 | 站内信、短信、邮件、微信 | — |
| 运营后台服务 | 审核、配置、监控、审计查询 | 业务库 |

| 编号 | 场景 | 对应流程 |
|---|---|---|
| SQ-01 | 销售明细上传（行级） | FL-03 |
| SQ-02 | 销售日汇总上传（分片、整批替换） | FL-03 |
| SQ-03 | 库存快照上传与当日报送判定 | FL-03、FL-11 |
| SQ-04 | 更正、作废与重算 | FL-03、FL-04 |
| SQ-05 | 每日聚合与发布 | FL-04 |
| SQ-06 | 上游查询与披露判定 | FL-08 |
| SQ-07 | 导出 | FL-09 |
| SQ-08 | 厂家资格认证 | FL-05 |
| SQ-09 | 首次购买 | FL-06 |
| SQ-10 | 加购与数据池周期生效 | FL-07 |
| SQ-11 | 协议户邀请与确认 | FL-10 |
| SQ-12 | 报送达标评定与发布 | FL-11 |
| SQ-13 | 无库存经营的申报与核实 | FL-13 |
| SQ-14 | 下游暂停、退出与上游补偿 | FL-14 |
| SQ-15 | 可见范围减少的执行 | FL-15 |
| SQ-16 | 主数据变更的生效与字典下发 | FL-16 |
| SQ-17 | 上游价格功能闸口的开启与关闭 | FL-17 |
| SQ-18 | 平台人员查看下游明细 | FL-18 |
| SQ-19 | 带动奖励的核算与发放 | FL-12 |

---

## SQ-01 销售明细上传（行级）

```mermaid
sequenceDiagram
  autonumber
  participant ERP as 下游 ERP
  participant GW as 开放接入网关
  participant IN as 接入服务
  participant RULE as 规则服务
  participant MQ as 消息队列
  participant DP as 数据处理服务
  participant MD as 主数据服务
  participant DB as 明细层与原始归档
  participant BIZ as 业务库

  ERP->>GW: POST /openapi/v1/sales/batch（签名头、幂等键）
  GW->>GW: 校验签名、时间戳偏差、随机串是否重复、IP 白名单
  alt 鉴权不通过
    GW-->>ERP: 1xxx 错误码，整批拒绝
  else 超过限流
    GW-->>ERP: 429 和 Retry-After
  else 幂等键已受理过
    GW-->>ERP: 返回首次受理的结果
  else 通过
    GW->>IN: 转发请求
    IN->>BIZ: 读企业板块状态、协议签署状态
    IN->>RULE: 读上传设置和当前生效的上传条件
    RULE-->>IN: 粒度、价格开关与范围、规则版本
    alt 企业已暂停或已退出，或粒度不是行级，或超出补传窗口
      IN-->>ERP: 3xxx 错误码，整批拒绝
    else 格式、批量大小、必填项、类型不合格
      IN-->>ERP: 2xxx 错误码，整批拒绝
    else 接入校验通过
      IN->>IN: 按上传条件二次过滤，被过滤的行只计数
      IN->>IN: 丢弃禁止字段和未定义字段
      IN->>IN: 价格开关关闭或超出范围时丢弃价格字段
      IN->>BIZ: 创建批次，状态为已受理，记录平台受理时间
      IN->>MQ: 写入待处理消息
      IN-->>ERP: 202 和批次号
    end
  end

  MQ->>DP: 消费批次
  DP->>DB: 原始报文归档
  loop 逐行
    DP->>DP: 字段校验
    DP->>MD: 映射品名、材质、规格、品牌、仓库、地区
    MD-->>DP: 标准值，或无法映射
    DP->>DP: 模板维度与计量类型校验
    DP->>DP: 业务校验：重复、突变、价格合理性
    DP->>DB: 按业务主键写入明细层，重复的取更新时间最新的一条
  end
  DP->>BIZ: 更新批次计数和状态，写逐行结果
  DP->>BIZ: 该业务日期有实际数据时，更新报送行为记录
  ERP->>GW: GET /openapi/v1/batches/{batchId}
  GW->>IN: 查询
  IN-->>ERP: 批次状态、各项计数、逐行结果和提示码
```

说明：

| 点 | 规则 | 需求 |
|---|---|---|
| 步骤 2 | 时间戳偏差超过 5 分钟拒绝；随机串在有效期内不得重复 | 12.1 |
| 限流 | 默认每秒 20 次，可按企业调整 | 12.1、OP-03 |
| 单次大小 | 不超过 1000 行且不超过 5 MB | 12.1 |
| 二次过滤 | ERP 端应先过滤，平台再过滤一次；被过滤的行不落盘 | 7.3 |
| 价格字段 | 在写消息队列之前丢弃，原始归档里也没有 | 13.7 |
| 受理时间 | 以平台受理时间为准，用于当日报送判定 | PV-94 |
| 实际数据 | 已入库且量不为零、待映射、隔离的行算；被过滤、校验失败、整批被拒不算 | PV-93 |
| 响应 | 受理 P99 不超过 1 秒；常态 5 分钟内可在自查中查到 | NFR-02、NFR-03 |

---

## SQ-02 销售日汇总上传（分片、整批替换）

```mermaid
sequenceDiagram
  autonumber
  participant ERP as 下游 ERP
  participant GW as 开放接入网关
  participant IN as 接入服务
  participant MQ as 消息队列
  participant DP as 数据处理服务
  participant DB as 明细层
  participant BIZ as 业务库
  participant AGG as 聚合引擎

  Note over ERP: 上传条件中依赖单据信息的条件须在 ERP 汇总之前执行
  loop 每个分片
    ERP->>GW: POST /openapi/v1/sales/daily-summary（汇总批次号、序号、是否末片）
    GW->>IN: 鉴权、限流、幂等通过后转发
    IN->>IN: 接入校验，粒度须为日汇总
    IN->>BIZ: 记录分片，批次状态为待补齐
    IN->>MQ: 写入待处理消息
    IN-->>ERP: 202 和批次号
  end
  MQ->>DP: 收到末片后开始处理整个批次
  DP->>DP: 校验分片是否完整、批内汇总键是否唯一
  alt 分片不完整或汇总键重复
    DP->>BIZ: 批次不生效，沿用上一个完整批次
  else 校验通过
    DP->>DP: 逐条做字段校验、映射、业务校验
    DP->>DB: 写入日汇总表
    DP->>BIZ: 新批次标为当前生效批次，同一业务日期的旧批次标为已替换
    DP->>BIZ: 有实际数据时更新报送行为记录
    DP->>AGG: 登记该企业该业务日期需要重算
  end
```

说明：

| 点 | 规则 | 需求 |
|---|---|---|
| 语义 | 每次上传都是该业务日期的完整集合，以最新的完整批次为准。没有单条更新和单条作废 | 12.7、DN-85 |
| 汇总键 | 不得粗于事实层的必备维度；按品名的统计维度模板展开 | 12.7、12.8 |
| 不完整批次 | 不生效，也不算实际数据 | DQ-10、PV-93 |
| 一致性 | 同一份业务数据用行级和日汇总两种方式上传，对上游的聚合结果必须完全一致 | NFR-15 |

---

## SQ-03 库存快照上传与当日报送判定

```mermaid
sequenceDiagram
  autonumber
  participant ERP as 下游 ERP
  participant IN as 开放接入网关与接入服务
  participant DP as 数据处理服务
  participant BIZ as 业务库（报送行为记录）
  participant JOB as 调度任务
  participant NT as 通知服务
  participant SELF as 下游自查服务
  participant DN as 下游企业用户

  ERP->>IN: POST /openapi/v1/inventory/snapshot（快照日期、批次号、序号、是否末片）
  IN-->>ERP: 202 和批次号
  IN->>DP: 经消息队列
  DP->>DP: 分片完整后处理，同一日期以最新完整批次为准
  alt 批次里有至少一条实际数据
    DP->>BIZ: 记录该业务日期已收到库存快照的实际数据及到达时间
  else 空批次，或全部被过滤，或全部校验失败
    DP->>BIZ: 不记为收到实际数据，记下原因
  end

  JOB->>BIZ: 截止时点前若干小时，找出应报送日里仍未收到实际数据的企业
  JOB->>NT: 提醒企业
  NT-->>DN: 今日尚未计为报送

  JOB->>BIZ: 到截止时点，逐家判定该业务日期
  alt 截止前收到过库存快照或销售的实际数据
    BIZ->>BIZ: 记为已报送
  else 没有
    BIZ->>BIZ: 记为缺报，写明原因
  end
  Note over BIZ: 截止时点之后补传的数据照常入库，但当日的判定不再改变

  DN->>SELF: 打开每日上传汇总
  SELF->>BIZ: 读本企业的报送行为记录
  SELF-->>DN: 当日是否已计为报送，库存和销售各自是否已收到实际数据
```

说明：

| 点 | 规则 | 需求 |
|---|---|---|
| 任一即可 | 库存快照或销售数据任一；多个来源系统任一 | PV-94〔已确认 N-53〕 |
| 空快照 | 没有库存的日子可以上传空批次表示无库存，但它不算实际数据，不能用它代替报送 | 12.4、PV-93 |
| 截止时点 | 建议值次日 06:00，与数据截取时点相同 | 9.10〔待确认 N-34〕 |
| 提醒提前量 | 默认 2 小时，可配置 | DN-104 |
| 缺报原因 | 未上传、全部被上传条件过滤、整批被拒、超过截止时点。只对企业自己可见 | DQ-22 |
| 无库存经营的企业 | 照常记录报送行为；周期结果为不适用 | PV-102 |

---

## SQ-04 更正、作废与重算

```mermaid
sequenceDiagram
  autonumber
  participant DN as 下游企业用户或 ERP
  participant IN as 接入服务
  participant DP as 数据处理服务
  participant DB as 明细层
  participant AGG as 聚合引擎
  participant FACT as 事实层与预聚合层
  participant CACHE as 披露结果缓存
  participant OPS as 运营后台服务

  alt 行级模式
    DN->>IN: 同一业务主键再次上传（更新），或 opType 为 VOID（作废）
  else 日汇总模式
    DN->>IN: 重传该业务日期的完整批次
  end
  IN->>IN: 检查业务日期是否在补传窗口内
  opt 超出补传窗口
    DN->>OPS: 提交补传申请
    OPS-->>DN: 审批结果
  end
  IN->>DP: 经消息队列
  DP->>DB: 更新或作废，保留作废记录
  DP->>AGG: 登记受影响的企业和业务日期
  AGG->>FACT: 在每日聚合窗口内重算受影响日期的事实和预聚合，生成新的数据版本
  AGG->>CACHE: 清除受影响的缓存
  Note over AGG,CACHE: 重算后同一查询的结果可能变化，变化有版本记录可查
```

依据：DQ-02、DQ-03、DN-34、13.6 第 4、5 条。已发布的达标周期结果不因补传改变（PV-67）。

---

## SQ-05 每日聚合与发布

```mermaid
sequenceDiagram
  autonumber
  participant JOB as 调度任务
  participant AGG as 聚合引擎
  participant DB as 明细层
  participant FACT as 事实层
  participant TX as 交易服务
  participant OPS as 运营后台服务（资格登记）
  participant PRE as 预聚合层
  participant CACHE as 披露结果缓存
  participant DQ as 数据处理服务（质量）
  participant NT as 通知服务

  JOB->>AGG: 到达数据截取时点，启动每日聚合
  AGG->>DB: 取昨日数据，以及有补传、更正、作废的日期
  AGG->>AGG: 粒度归一：每个企业、来源系统、业务日期只取当时生效粒度的数据
  AGG->>FACT: 生成企业日粒度事实，吨位与数量分列，价格度量单列
  AGG->>TX: 读各数据池当日生效的成员版本
  AGG->>OPS: 读各购买主体的可见品类范围
  AGG->>TX: 读各下游企业当日有效的经营大类申报
  AGG->>AGG: 计算各资格大类的品类有效池家数
  loop 每个数据池、每个范围内且达到最小规模的大类
    AGG->>FACT: 两级聚合：先到单元格和企业，再到单元格
    AGG->>AGG: 披露判定：贡献企业数、优势度，不满足的按固定路径合并或上卷后重新聚合
    AGG->>PRE: 写入预聚合和判定结果
  end
  AGG->>CACHE: 清除受影响的缓存
  AGG->>JOB: 完成，标记数据日期
  alt 发布时点前完成
    JOB->>JOB: 对上游可见
  else 未按时完成
    JOB->>NT: 告警给运营，工作台显示未准时
  end
  JOB->>DQ: 更新质量评分、活跃等级、断传判定
  DQ->>TX: 断传的企业：成员冻结，名额冻结
  JOB->>TX: 生成名额日台账并做勾稽校验
```

说明：

| 点 | 规则 | 需求 |
|---|---|---|
| 时效 | T+1，建议早 8 点前可见 | NFR-04〔待确认 D-11〕 |
| 可见范围 | 引擎从资格登记读取，不接受调用方传入；预聚合只生成范围内的大类 | PV-118、13.6 第 13 条 |
| 品类有效池 | 按日期计算并缓存；不足最小规模的大类在该日期不返回数据 | PV-119 |
| 预聚合的层级 | 只到段及更粗的层级 | 13.5 |
| 价格 | 只统计有价企业，判定用 k_价和价格优势度；与量分开判定、分开缓存 | 13.6 第 8 条 |
| 断传 | 连续 N 天无有效上传，建议值 10；无库存经营企业单独配置 | 8.6、PV-102 |
| 台账勾稽 | 名额日台账合计与订单实收可勾稽 | BL-11、NFR-18 |

---

## SQ-06 上游查询与披露判定

```mermaid
sequenceDiagram
  autonumber
  participant UP as 上游用户
  participant Q as 上游查询服务
  participant CACHE as 披露结果缓存
  participant AGG as 聚合引擎
  participant TX as 交易服务
  participant OPS as 运营后台服务（资格登记）
  participant FACT as 事实层与预聚合层
  participant AUD as 查询审计

  UP->>Q: 语义化查询：维度、指标、筛选、时间范围
  Q->>Q: 从登录态取购买主体，校验账号权限、订阅是否有效、资格是否有效
  Q->>Q: 查询形态检查：时间跨度下限、禁止的筛选组合、频率
  alt 形态不允许
    Q-->>UP: 拒绝并说明原因
  else 允许
    Q->>CACHE: 按数据池、数据版本、参数版本、查询条件查找
    alt 命中缓存
      CACHE-->>Q: 已判定的结果
    else 未命中
      Q->>AGG: 提交查询，不带企业标识
      AGG->>TX: 按业务日期读数据池成员版本
      AGG->>OPS: 读购买主体的可见品类范围
      AGG->>AGG: 去掉范围外的大类，去掉品类有效池不足最小规模的大类
      alt 看板常用维度
        AGG->>FACT: 读预聚合
      else 即席查询
        AGG->>FACT: 两级聚合，得到合计、贡献企业数、最大值、前两大之和
      end
      AGG->>AGG: 逐个单元格做披露判定
      loop 不满足门槛的单元格
        AGG->>AGG: 按固定路径合并或上卷，重新两级聚合后再判定
      end
      AGG->>AGG: 补充屏蔽，防止由合计倒推
      AGG->>AGG: 数值取整，企业数换成区间
      AGG-->>Q: 结果和每个单元格的披露层级
      Q->>CACHE: 写缓存
    end
    Q->>AUD: 记录账号、条件、命中与屏蔽的单元格数、出口类型
    Q-->>UP: 结果。范围外的大类不出现，也不以已屏蔽占位
  end
```

说明：

| 点 | 规则 | 需求 |
|---|---|---|
| 入参 | 只接受语义化查询参数，不接受任何形式的自由查询 | 12.6 |
| 判定顺序 | 数据池成员 → 可见范围 → 品类有效池 → 两级聚合 → 门槛判定 → 合并或上卷 → 补充屏蔽 → 取整 | PV-01 至 PV-12、PV-117 至 PV-120 |
| 追加屏蔽与整周期（V0.13） | 补充屏蔽之后，品名以下的格子在上下级地区之间追加屏蔽；品名以下的查询只接受整周期，跨多个周期时逐个周期判定。都在预聚合时完成，查询时不再临时计算 V1.10（已确认，业务方 2026-12-01，需求文档 V0.21 的 21.21）：品名以下的数只在全国这一级预聚合和发布，分省、分市、分销售大区只到品名，追加屏蔽这一步暂时用不上 | PV-132、PV-133 |
| 上卷 | 上卷后的格子要重新做两级聚合，不能用子格子的结果推算。路径见 [08 第 3 节](./08-business-rules.md) | 13.6 第 10 条 |
| 一致性 | 同一数据池、同一数据日期、同一条件，任何时间、任何出口的结果相同 | 13.6 第 4 条 |
| 不带企业标识 | 上游查询服务与渠道带动服务之间不提供可把企业标识带入聚合查询的接口 | 13.6 第 12 条 |
| 价格 | 闸口关闭时，查询服务不接受价格指标，接口不返回价格字段 | UP-70 |
| 性能 | 看板首屏 P95 不超过 3 秒；即席查询 P95 不超过 5 秒、P99 不超过 15 秒 | NFR |

---

## SQ-07 导出

```mermaid
sequenceDiagram
  autonumber
  participant UP as 上游用户
  participant Q as 上游查询服务
  participant EX as 导出服务
  participant AGG as 聚合引擎
  participant OSS as 对象存储
  participant AUD as 导出审计
  participant NT as 通知服务

  UP->>Q: 提交导出：查询条件、格式
  Q->>Q: 校验导出权限和配额
  alt 超出配额
    Q-->>UP: 需企业管理员审批
  else 未超
    Q->>EX: 创建导出任务，状态为排队中
    Q-->>UP: 任务已创建，到导出中心查看
    EX->>AGG: 用与页面相同的入口取数
    AGG-->>EX: 已做披露判定的结果
    EX->>EX: 生成文件，加水印和指纹，写明数据日期、披露层级、使用限制
    EX->>OSS: 保存文件，设过期时间
    EX->>AUD: 记录账号、条件、行数、文件指纹
    EX->>NT: 通知用户
    UP->>Q: 下载
    Q->>Q: 再次校验：任务未过期、资格有效、文件含的大类仍在可见范围内
    alt 校验通过
      Q-->>UP: 限时下载地址
    else 不通过
      Q-->>UP: 已停止下载，说明原因
    end
  end
```

依据：UP-40 至 UP-45、UP-117、PV-40 至 PV-43。导出和页面走同一个聚合引擎，结果一致。文件保留期建议 7 天；10 万行在 1 分钟内生成（NFR）。

---

## SQ-08 厂家资格认证

```mermaid
sequenceDiagram
  autonumber
  participant ADM as 厂家企业管理员
  participant OPS as 运营后台服务
  participant R1 as 运营专员（初审）
  participant R2 as 运营主管（复核）
  participant MD as 主数据服务
  participant NT as 通知服务

  ADM->>OPS: 提交申请：资格品类、自有品牌、证明材料
  OPS->>OPS: 按品类的材料清单检查是否齐全
  OPS->>R1: 进入待初审
  R1->>OPS: 逐个大类给出结论，记录核实的自产品名
  alt 要求补充
    OPS->>NT: 通知企业补充
    ADM->>OPS: 补充后重新提交
  else 初审驳回
    OPS->>NT: 通知企业并说明原因
  else 初审通过
    OPS->>R2: 进入待复核
    R2->>OPS: 复核，复核人不能是初审人
    alt 复核通过
      OPS->>OPS: 登记资格品类和有效期
      OPS->>MD: 把品牌关联到购买主体
      OPS->>OPS: 计算可见品类范围
      OPS->>NT: 通知企业已通过
    else 复核驳回或退回
      OPS->>NT: 通知
    end
  end
  Note over ADM,OPS: 通过后企业才能浏览名录、下单。只做贸易的企业不能购买
```

依据：UP-113、OP-25、AUTH-12、AUTH-13、MD-31。材料清单的内容是推断〔待确认 N-71〕。

---

## SQ-09 首次购买

```mermaid
sequenceDiagram
  autonumber
  participant UP as 厂家采购人员
  participant TX as 交易服务
  participant SIGN as 货袋子电子签约
  participant PAY as 货袋子支付
  participant FIN as 平台财务
  participant NT as 通知服务

  UP->>TX: 浏览名录（只列申报经营本厂至少一个资格大类的已上架企业）
  UP->>TX: 把企业加入购物清单，或选择名额包
  TX->>TX: 校验：资格有效、不少于最小购买量、所选企业都在名录范围内
  TX->>TX: 计价：名额数 × 周期数 × 阶梯单价 × 企业等级系数 − 优惠
  TX-->>UP: 订单确认页：金额明细、服务期、各资格大类的品类有效池家数
  UP->>TX: 确认下单
  TX->>SIGN: 生成电子合同
  SIGN-->>TX: 签署完成
  TX->>TX: 订单状态为待支付
  alt 在线支付
    UP->>PAY: 支付
    PAY-->>TX: 支付成功回调
  else 对公转账
    UP->>TX: 上传转账凭证
    TX->>FIN: 进入待核销
    FIN->>TX: 核销到账
  end
  TX->>TX: 订单状态为已支付（待生效），生成名额
  TX->>TX: 到服务期起始日：订单生效，成员版本生效，开始生成名额日台账
  TX->>NT: 通知厂家数据已可用
  Note over TX: 某个资格大类的品类有效池不足最小规模时，该大类暂不提供数据，页面提示差多少家
```

依据：BL-01、BL-02、BL-36、UP-01 至 UP-11、UP-116、PV-119。最小购买量等于最小数据池规模，建议值 20 家。退款规则〔待确认 D-18〕。

---

## SQ-10 加购与数据池周期生效

```mermaid
sequenceDiagram
  autonumber
  participant UP as 厂家采购人员
  participant TX as 交易服务
  participant PAY as 支付或财务核销
  participant JOB as 调度任务
  participant AGG as 聚合引擎
  participant NT as 通知服务

  UP->>TX: 在订阅期内选择要增加的企业
  TX->>TX: 按使用顺序占用名额：已购未分配、奖励名额、加购
  TX->>TX: 计算计划生效日（下一个调整周期）、计费起止日、计费天数、应付金额
  TX-->>UP: 下单页展示以上四项
  UP->>TX: 确认下单
  UP->>PAY: 支付或提交对公转账
  PAY-->>TX: 支付成功或核销完成
  TX->>TX: 订单为已支付（待生效），名额为已分配（待生效），成员为待生效

  JOB->>TX: 到调整周期生效日，执行周期生效任务
  TX->>TX: 检查截单时点前是否已完成支付
  alt 未完成
    TX->>TX: 顺延到下一个生效日并重新计价
    TX->>NT: 通知厂家
  else 已完成
    TX->>TX: 校验本周期全部变更：替换比例、最小变更批量、变更后池规模、企业仍在名录范围内
    alt 校验通过
      TX->>TX: 写入新的成员版本，旧版本写失效日
      TX->>TX: 名额生效，从当日起生成台账
      TX->>AGG: 通知数据池成员已变化
      AGG->>AGG: 重建受影响的预聚合，清除缓存
      TX->>NT: 通知厂家变更已生效
    else 校验不通过
      TX->>NT: 告警给运营，变更标为未通过校验
    end
  end
  Note over TX,AGG: 历史不重算：生效日之前各日期的数值仍按当日的成员计算
```

依据：8.9、BL-05、BL-21 至 BL-23、BL-32、UP-12、PV-30 至 PV-36、OP-08。加购从新增企业的生效日起计费，按日折算，含首尾。截单时点和差额处理〔待确认 N-27〕；替换上限〔待确认 D-16〕。

---

## SQ-11 协议户邀请与确认

```mermaid
sequenceDiagram
  autonumber
  participant MILL as 厂家渠道管理员
  participant REF as 渠道带动服务
  participant NT as 通知服务
  participant DEALER as 协议户联系人
  participant HDZ as 货袋子注册与企业认证
  participant ADM as 协议户企业管理员
  participant SELF as 下游自查服务

  MILL->>REF: 导入协议户名单
  REF->>REF: 校验格式和重复。不回显企业是否已在平台
  MILL->>REF: 发送邀请
  REF->>NT: 按固定模板发短信或邮件，带专属链接
  NT-->>DEALER: 邀请
  REF-->>MILL: 状态为已发送
  DEALER->>REF: 打开落地页：邀请方是谁、要做什么、对方能看到什么和看不到什么
  alt 企业尚未注册
    DEALER->>HDZ: 注册并完成企业认证
    HDZ-->>REF: 注册完成，带出邀请方
  end
  ADM->>REF: 确认带动关系，并选择是否对该厂家上架可见
  alt 拒绝
    REF-->>MILL: 状态为已拒绝
  else 确认
    REF->>REF: 带动关系成立，写审计日志
    REF->>NT: 通知企业管理员
    REF-->>MILL: 状态为已确认带动关系，开始显示接入状态
  end
  ADM->>SELF: 签署数据授权协议，创建应用，联调，首次上传
  REF->>REF: 每日一次更新接入状态：未接入、接入中、已接入
  REF-->>MILL: 接入状态，不含任何数量
```

说明：

| 点 | 规则 | 需求 |
|---|---|---|
| 不回显 | 对方确认之前，厂家端一律显示已发送，不论对方是否已入驻 | UP-82、PV-72 |
| 确认人 | 只能是被邀请企业的企业管理员；平台和厂家不能代为确认 | AUTH-10 |
| 落地页 | 写明厂家能看到的三项和看不到的内容 | DN-100、PV-65 |
| 不是数据授权 | 进入厂家的数据池仍须上架、被选入并占用名额 | PV-64 |
| 匿名上架的企业 | 是否对带动厂家以实名出现须单独确认 | DN-106、PV-73 |
| 短信 | 向未注册手机号发送，须货袋子短信通道支持 | INT-15〔Q-25 未答复〕 |
| 更新频率 | 每日一次，不实时 | PV-74 |

---

## SQ-12 报送达标评定与发布

```mermaid
sequenceDiagram
  autonumber
  participant JOB as 调度任务
  participant REF as 渠道带动服务
  participant REC as 报送行为记录
  participant NT as 通知服务
  participant ADM as 协议户企业管理员
  participant MILL as 厂家渠道管理员
  participant OPS as 运营专员

  JOB->>REF: 达标周期结束后启动评定
  REF->>REF: 读参数版本、应报送日日历、免评日
  loop 每条有效的带动关系
    REF->>REC: 读该企业本周期每个应报送日是否已报送
    REF->>REF: 先判不适用：尚未接入、中途成立或天数不足、无库存经营标记在本周期生效
    alt 适用
      REF->>REF: 计算及时率和最长连续缺报天数，得出达标或未达标
    end
    REF->>REF: 保存结果，状态为待发布
  end
  Note over REF: 发布前无库存经营标记生效或被撤销的，重新评定

  JOB->>REF: 到发布日
  REF->>REF: 同时对厂家和协议户发布
  REF->>NT: 通知双方
  NT-->>ADM: 本期结果，及时率、缺报日期和原因
  NT-->>MILL: 各协议户的结果和不适用的原因类别
  REF->>REF: 计算厂家的汇总达标率，分母不含不适用的户；户数不足最小值时不显示

  opt 企业有异议
    ADM->>REF: 提出异议
    REF->>OPS: 进入复核
    OPS->>REF: 复核结论
    alt 需更正
      REF->>REF: 记录更正，结果为已更正
      REF->>NT: 通知双方
    end
  end
```

说明：

| 点 | 规则 | 需求 |
|---|---|---|
| 数据来源 | 只读报送行为记录。渠道带动服务对明细层、事实层、预聚合层没有权限 | 13.6 第 12 条、13.7 |
| 判定 | 及时率不低于阈值，且最长连续缺报不超过上限 | 9.10、PV-66 |
| 厂家能看到的 | 达标、未达标、不适用，以及不适用的原因类别。看不到及时率、缺报天数和日期 | PV-65、PV-66 |
| 同时发布 | 厂家和协议户在同一天看到结果 | 9.10 |
| 发布后 | 不因补传自动改变；企业提出异议的，经运营复核后更正并留痕 | PV-67、OP-20 |
| 缺报原因 | 只在下游端展示，厂家端不区分原因 | PV-96 |
| 汇总达标率 | 达标户数 ÷ 参与评定的户数，不适用的户不计入分子和分母；参与评定的户数不足最小值时不显示，只显示户数 | PV-97 |
| 参数 | 起步建议值见 [08 第 5 节](./08-business-rules.md) | 〔待确认 N-34〕 |

---

## SQ-13 无库存经营的申报与核实

```mermaid
sequenceDiagram
  autonumber
  participant ADM as 下游企业管理员
  participant REF as 渠道带动服务
  participant OPS as 运营专员
  participant SIG as 平台内的汇总信号
  participant NT as 通知服务
  participant MILL as 厂家渠道管理员

  ADM->>REF: 打开申报页
  REF-->>ADM: 完整展示告知文案，含当前有带动关系的厂家数
  ADM->>REF: 逐项勾选确认，填写说明并上传材料，提交
  REF->>REF: 记录文案版本、确认人、时间，状态为待核实
  REF->>OPS: 进入待核实队列，开始计核实时限
  OPS->>SIG: 查看登记的仓库数、近几个月收到库存快照实际数据的天数、销售记录中带本企业仓库的比例
  Note over OPS,SIG: 不打开明细。确需查看时走明细访问工单
  alt 核实通过
    OPS->>REF: 通过，写明依据
    REF->>REF: 状态为已生效，确定生效的达标周期和到期日
    REF->>NT: 通知企业
  else 驳回
    OPS->>REF: 驳回，写明原因
    REF->>NT: 通知企业，可补充后重新提交
  end
  Note over REF,MILL: 待核实、已驳回对厂家不可见。已生效的标签只随周期结果在发布日更新

  opt 标记期间收到含实际数据的库存快照
    REF->>OPS: 触发复核
    OPS->>NT: 通知企业并听取申辩
    OPS->>REF: 维持，或撤销
  end
```

依据：DN-120 至 DN-126、PV-99 至 PV-105、OP-23、AUTH-11、DQ-25。只有企业管理员能申报、确认和撤销；平台不提供由厂家或平台人员代为申报的途径。参数〔待确认 N-58〕。

---

## SQ-14 下游暂停、退出与上游补偿

```mermaid
sequenceDiagram
  autonumber
  participant ADM as 下游企业管理员
  participant SELF as 下游自查服务
  participant IN as 接入服务
  participant TX as 交易服务
  participant REF as 渠道带动服务
  participant NT as 通知服务
  participant UP as 订阅厂家
  participant DP as 数据处理服务

  ADM->>SELF: 点击暂停上传
  SELF-->>ADM: 影响提示：有多少家订阅厂家、有多少家带动厂家会看到此状态、暂停期间按未报送计
  ADM->>SELF: 确认
  SELF->>IN: 企业状态改为已暂停，接口开始拒收
  SELF->>TX: 通知
  TX->>TX: 该企业在各数据池的成员冻结，对应名额冻结
  TX->>NT: 通知各订阅厂家
  NT-->>UP: 某企业已暂停，可选择免费替换或顺延
  SELF->>REF: 通知
  REF->>REF: 各带动厂家看到的接入状态改为已暂停（每日更新）
  UP->>TX: 选择免费替换，或顺延
  TX->>TX: 记录补偿事项。替换在下一个调整周期生效，不占替换额度

  ADM->>SELF: 申请退出
  SELF->>SELF: 进入冷静期，可撤回
  alt 冷静期内撤回
    ADM->>SELF: 撤回
    SELF->>SELF: 恢复为已暂停
  else 冷静期结束
    SELF->>TX: 退出完成
    TX->>TX: 成员写失效日，名额释放，名录下架
    SELF->>DP: 按协议在时限内删除明细数据
    SELF->>REF: 接入状态改为已退出
    Note over TX,DP: 已披露的历史聚合不回溯修改
  end
```

依据：DN-54、DN-55、DN-105、8.6、PV-36。暂停和退出的权利不因带动关系或代理协议受限。冷静期和删除时限是参数；补偿规则〔待确认 D-17〕；退出后的数据处理〔待确认 D-12〕。

---

## SQ-15 可见范围减少的执行

```mermaid
sequenceDiagram
  autonumber
  participant SRC as 发起方（厂家或运营）
  participant OPS as 运营后台服务
  participant R2 as 复核人
  participant JOB as 调度任务
  participant AGG as 聚合引擎
  participant EX as 导出服务
  participant Q as 上游查询服务
  participant TX as 交易服务
  participant NT as 通知服务

  SRC->>OPS: 发起减少资格大类（主动变更、复核不通过、停产、集团成员解除关联）
  OPS->>TX: 查只因该大类入池的企业
  OPS->>EX: 查含该大类的导出文件和定时任务
  OPS->>Q: 查涉及该大类的查询方案
  OPS-->>SRC: 受影响清单：池内企业数、导出文件数、定时任务数、查询方案数
  SRC->>OPS: 确认提交
  OPS->>R2: 待复核
  R2->>OPS: 复核通过，确定生效日
  OPS->>NT: 通知厂家生效日和影响

  JOB->>OPS: 到生效日
  OPS->>OPS: 更新资格登记，可见范围随之变化
  OPS->>AGG: 范围已变更
  AGG->>AGG: 该大类的预聚合和缓存失效。之后的查询不再返回该大类，包括历史
  OPS->>EX: 含该大类的文件停止下载，定时任务不再包含该大类
  OPS->>Q: 查询方案中涉及该大类的条件标为失效
  OPS->>TX: 只因该大类入池的企业列入下一个调整周期移出，名额释放
  OPS->>NT: 站内通知厂家
  Note over OPS,TX: 不退费、不减名额。释放的名额可以改分配给名录内的其他企业，不占替换额度
```

依据：UP-117、OP-26、PV-118、PV-120、BL-36。已经下载的文件平台收不回，按《数据服务协议》的使用限制约束。增加资格大类走 SQ-08 的审核，通过后生效，新大类可查的历史深度与订阅相同。以上口径是推断〔待确认 N-79、N-80〕。

---

## SQ-16 主数据变更的生效与字典下发

```mermaid
sequenceDiagram
  autonumber
  participant ED as 主数据管理员（提交）
  participant MD as 主数据服务
  participant AGG as 聚合引擎
  participant R2 as 另一位管理员（复核）
  participant JOB as 调度任务
  participant NT as 通知服务
  participant ERP as 下游 ERP

  ED->>MD: 编辑并保存草稿
  ED->>MD: 查看影响评估
  MD->>AGG: 用典型数据池试算变更前后的可披露比例
  AGG-->>MD: 对比结果
  MD-->>ED: 受影响的品名数、在传企业数、可披露比例对比、受影响的查询方案和导出任务数、历史数据如何处理、下游是否需要调整
  ED->>MD: 填写原因和生效日期，提交
  MD->>R2: 待复核
  R2->>MD: 复核通过，复核人不能是提交人
  MD->>NT: 需要下游调整上传的，提前通知全部下游并更新披露规则公示
  JOB->>MD: 到生效日期
  MD->>MD: 新版本生效，旧版本保留
  MD->>AGG: 字典已变更
  AGG->>AGG: 按新版本归并，在每日聚合窗口内完成需要的历史回补，重建预聚合
  ERP->>MD: GET /openapi/v1/dicts/{type}
  MD-->>ERP: 新版本字典
```

依据：MD-29、MD-30、MD-32、NFR-17、DN-52。大类的变更（新增、合并、拆分、品名在大类间移动）是权限变更，影响评估要另列受影响的厂家和下游企业，并触发 SQ-15 的处理。 V0.13：规格归一引起的历史回补（待归一写法的处理、清单新增规格、对照表新增写法）不在字典生效时立即做。字典生效后，生效日及以后的业务日期按新规则归一；历史数据进入归一回补批次，到回补生效日由调度统一执行，逐个历史格子判定最小回补批量和优势度，回补后做发布前检查（PV-134、MD-42）。图中“在每日聚合窗口内完成需要的历史回补”对这一类变更指的是回补生效日当天的聚合窗口。

---

## SQ-17 上游价格功能闸口的开启与关闭

```mermaid
sequenceDiagram
  autonumber
  participant LEGAL as 法务
  participant A as 提交人
  participant OPS as 运营后台服务
  participant B as 复核人
  participant NT as 通知服务
  participant Q as 上游查询服务
  participant UP as 上游用户

  LEGAL->>OPS: 出具书面意见
  A->>OPS: 上传法务书面意见，逐项确认开启条件，提交开启申请
  OPS->>B: 待复核
  B->>OPS: 复核通过，提交人不能复核自己的申请
  OPS->>NT: 通知已申报提供价格数据的下游企业
  OPS->>Q: 闸口开启
  Q-->>UP: 出现量价视图、价格指标、价格导出列。名录和来源名单显示是否提供价格数据

  Note over OPS: 监管要求变化、法务结论变化或发现合规风险时
  A->>OPS: 立即关闭，单人确认
  OPS->>Q: 闸口关闭，即时生效
  OPS->>NT: 通知法务和安全审计员
  Q-->>UP: 页面、导出、定时发送、拉取接口都不再出现价格内容。接口不返回相关字段
  Note over OPS: 再次开启须重新走完整流程。下游的价格上传和自查不受闸口影响
```

依据：UP-70、OP-16〔已确认 R-02〕。由谁出具法务意见、由谁批准〔待确认 N-02〕；价格披露参数〔待确认 D-15、N-03〕。关闭由单人确认是原型的做法，见 [04 状态机](./04-state-machines.md) SM-27。

---

## SQ-18 平台人员查看下游明细

```mermaid
sequenceDiagram
  autonumber
  participant STAFF as 平台人员
  participant OPS as 运营后台服务
  participant NT as 通知服务
  participant ADM as 下游企业管理员
  participant SELF as 下游自查服务
  participant AUD as 审计日志

  STAFF->>OPS: 提交工单：企业、用途、范围、时限，是否含价格
  OPS->>NT: 通知企业管理员
  NT-->>ADM: 有一条明细访问申请
  alt 拒绝
    ADM->>OPS: 拒绝
    OPS-->>STAFF: 工单已拒绝
  else 授权
    ADM->>OPS: 授权
    OPS-->>STAFF: 在时限内开放指定范围
    loop 时限内每次查看
      STAFF->>SELF: 查看明细，带工单号
      SELF->>SELF: 校验工单有效、范围匹配，含价格须工单单独申请
      SELF->>AUD: 记录访问人、时间、范围
      SELF-->>STAFF: 明细
    end
    OPS->>OPS: 到期自动关闭
  end
  ADM->>SELF: 在数据使用透明账本查看每次访问记录
```

依据：AUTH-04、SEC-03、SEC-11、DN-57、OP-10。平台人员默认不能查看下游明细。

---

## SQ-19 带动奖励的核算与发放

```mermaid
sequenceDiagram
  autonumber
  participant JOB as 调度任务
  participant REF as 渠道带动服务
  participant OP1 as 运营专员（审核）
  participant OP2 as 运营主管（发放复核）
  participant TX as 交易服务
  participant NT as 通知服务
  participant MILL as 厂家

  JOB->>REF: 考核期结束后启动核算
  REF->>REF: 读当期生效的奖励规则版本
  REF->>REF: 按规则认定各厂家的有效带动户，依据带动关系和已发布的达标周期结果
  REF->>REF: 归属判定：同一协议户被多家厂家带动时按规则归属
  REF->>REF: 生成系统建议，命中反套取信号的标为暂缓发放
  REF->>OP1: 进入审核
  OP1->>REF: 审核通过或不予发放
  REF->>OP2: 待发放复核
  OP2->>REF: 复核通过，复核人与审核人不同，且不是规则的修改人
  REF->>TX: 生成奖励名额或折扣，带有效期和对应的奖励记录
  TX-->>REF: 完成
  REF->>NT: 通知厂家
  NT-->>MILL: 奖励已发放：数量、有效期、使用范围
  MILL->>TX: 把企业选入数据池时抵用奖励名额
  Note over TX: 奖励名额不计费，不计入已购名额数和数量阶梯
```

依据：8.10、BL-24 至 BL-33、SEC-14、NFR-18。每笔奖励可追溯到带动关系和达标周期结果；规则变更不影响已核算的考核期。奖励形式、数量、有效带动的认定、归属和失效规则〔待确认 N-30 至 N-33、N-42、N-59、N-74〕。
