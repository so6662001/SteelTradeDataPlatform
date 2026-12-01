---
cursor:
  subagentId: "bc-231b2ae0-3297-531b-abc4-80bfa9280d3d"
---

# 05 ER 图与数据模型

依据：需求文档 V0.11 的附录 B、12.3、12.4、12.7、13.5、13.7；原型各页的字段。 2026-11-30 已按需求文档 V0.13 同步：三处跨范围和回补的防反推处理（PV-132 至 PV-134），名称（下游经销端、经销企业、生产厂家），集团主体的范围；实体名和字段名不变。

## 0. 说明

- 这是概念模型，供研发做库表设计时参考，不是建表语句。表怎么拆、字段类型、索引、分区由研发决定。
- 附录 B 列出的实体照用。附录 B 没有列出、但需求条目和原型里有的对象，由 PRD 补上，在对照表里标〔PRD 细化〕。
- 图里的实体名和属性名用英文，是〔PRD 细化〕，只为画图，不是命名规定。中文名见每节的对照表。
- 账号、角色、企业认证、支付流水、电子签章复用货袋子的能力（INT-01 至 INT-16），这里只画本板块自己的对象，引用货袋子对象时只保留标识。
- 属性只列关键的。审计字段（创建人、创建时间、修改人、修改时间）每个实体都有，不重复列。

### 总览

```mermaid
flowchart LR
  subgraph A["企业与资格"]
    A1["企业板块档案"]
    A2["厂家资格与资格品类"]
    A3["下游上架信息与经营大类申报"]
  end
  subgraph B["接入与上传"]
    B1["接入应用与上传设置"]
    B2["上传批次"]
    B3["销售明细、日汇总、库存快照"]
    B4["报送行为记录"]
  end
  subgraph C["主数据"]
    C1["大类、品名、模板、分段、取值表"]
    C2["品牌、地区、仓库"]
    C3["映射关系"]
  end
  subgraph D["聚合与披露"]
    D1["企业日粒度事实"]
    D2["数据池预聚合"]
    D3["查询审计与导出任务"]
  end
  subgraph E["交易"]
    E1["订单与名额"]
    E2["数据池成员版本"]
    E3["名额日台账"]
  end
  subgraph F["渠道带动"]
    F1["协议户名单、邀请、带动关系"]
    F2["达标周期结果"]
    F3["无库存经营标记"]
    F4["带动奖励"]
  end
  A1 --> B1
  B1 --> B2 --> B3
  C3 --> B3
  C1 --> B3
  B3 --> D1
  B2 --> B4
  A2 --> E1
  A3 --> E2
  E1 --> E2
  E2 --> D1
  A2 --> D1
  D1 --> D2 --> D3
  A1 --> F1
  B4 --> F2
  F3 --> F2
  F2 --> F4
  F4 --> E1
```

读法：销售和库存数据从左到右流动，经主数据标准化后进入企业日粒度事实；上游能看到什么，由“数据池成员版本”和“厂家资格”两处共同限定；渠道带动只读“报送行为记录”，不读任何销售和库存数据。

---

## 1. 企业与资格

```mermaid
erDiagram
  BUYER ||--|{ ENTERPRISE : "包含成员企业"
  ENTERPRISE ||--o| MILL_QUALIFICATION : "申请"
  MILL_QUALIFICATION ||--|{ QUALIFICATION_CATEGORY : "含资格品类"
  MILL_QUALIFICATION ||--o{ QUALIFICATION_REVIEW : "审核记录"
  BUYER ||--o{ SCOPE_CHANGE : "范围变更"
  QUALIFICATION_CATEGORY }o--|| CATEGORY : "属于大类"
  ENTERPRISE ||--o{ BRAND : "名下品牌"
  ENTERPRISE ||--o{ AGREEMENT_SIGNING : "签署"
  ENTERPRISE ||--o| DOWNSTREAM_ADMISSION : "下游准入"
  ENTERPRISE ||--o| LISTING : "上架"
  LISTING ||--o{ LISTING_TARGET : "定向可见名单"
  LISTING ||--o{ ANONYMOUS_CODE : "按上游生成匿名编号"
  ENTERPRISE ||--o{ CATEGORY_DECLARATION : "经营大类申报"
  CATEGORY_DECLARATION }o--|| CATEGORY : "申报的大类"

  ENTERPRISE {
    string enterprise_id PK "企业标识，取自货袋子"
    string identity_type "身份类型：上游、下游"
    string enterprise_type "企业类型"
    string buyer_id FK "所属购买主体，上游才有"
    string sector_status "板块状态"
    date joined_at "入驻时间"
    string source "入驻来源"
  }
  BUYER {
    string buyer_id PK "购买主体标识"
    string buyer_type "单一企业或关联集团"
    string name "名称"
  }
  MILL_QUALIFICATION {
    string qualification_id PK
    string enterprise_id FK
    string status "资格状态，见 SM-01"
    date valid_from "生效日"
    date valid_to "有效期至"
    string reject_reason "驳回原因"
  }
  QUALIFICATION_CATEGORY {
    string id PK
    string qualification_id FK
    string category_id FK "资格大类"
    string own_products "核实的自产品名"
    string materials "证明材料"
    string status "该大类的状态"
    date valid_to "该大类的有效期"
  }
  QUALIFICATION_REVIEW {
    string id PK
    string qualification_id FK
    string step "初审、复核、到期复核"
    string result "结论"
    string reviewer "审核人"
    string basis "依据"
  }
  SCOPE_CHANGE {
    string change_id PK
    string buyer_id FK
    string change_type "增加、减少、到期、撤销、集团关联变化、品类树调整"
    string categories "涉及的大类"
    string impact "受影响清单"
    string status "见 SM-02"
    date effective_date "生效日"
  }
  DOWNSTREAM_ADMISSION {
    string id PK
    string enterprise_id FK
    string status "见 SM-03"
    string conclusion "审核结论"
  }
  LISTING {
    string listing_id PK
    string enterprise_id FK
    string mode "实名、匿名、只对指定厂家可见、不上架"
    string status "见 SM-05"
    string region "地区"
    string agent_brands "代理品牌"
    string steel_scale_band "钢材规模档，按吨位"
    string nonsteel_scale_band "非钢材规模档，按销售额"
    string coverage_statement "覆盖声明"
    boolean provides_price "是否提供价格数据"
  }
  LISTING_TARGET {
    string id PK
    string listing_id FK
    string buyer_id FK "指定可见的厂家"
  }
  ANONYMOUS_CODE {
    string id PK
    string listing_id FK
    string buyer_id FK
    string code "匿名编号"
  }
  CATEGORY_DECLARATION {
    string id PK
    string enterprise_id FK
    string category_id FK
    boolean is_main "是否主营大类"
    int version "版本"
    date effective_from "生效日"
    date effective_to "失效日"
  }
  AGREEMENT_SIGNING {
    string id PK
    string enterprise_id FK
    string agreement_type "数据授权协议、数据服务协议、价格数据授权条款等"
    string agreement_version "协议版本"
    string signer "签署人"
    datetime signed_at "签署时间"
  }
```

| 图中名称 | 中文名 | 来源 | 说明 |
|---|---|---|---|
| ENTERPRISE | 企业板块档案 | 附录 B | 一家企业在本板块的档案。企业认证信息在货袋子 |
| BUYER | 购买主体 | D-04、AUTH-13〔PRD 细化〕 | 上游的计费和可见范围都按购买主体算。可以是单一企业，也可以是关联集团。集团怎么归并〔待确认 D-04〕 |
| MILL_QUALIFICATION | 厂家资格 | 附录 B（V0.10）、UP-113 | 一家企业一份 |
| QUALIFICATION_CATEGORY | 资格品类 | UP-113、OP-25 | 每个资格大类一行，带核实的自产品名。大类拆分或品名移动时按自产品名重新对应（MD-32） |
| QUALIFICATION_REVIEW | 资格审核记录 | OP-25 | 初审、复核、到期复核 |
| SCOPE_CHANGE | 可见范围变更单 | OP-26、UP-117 | 可见范围本身不单独存一张表，由购买主体下全部成员企业的有效资格品类实时得出；变更单记录每一次变化和连带处理 |
| DOWNSTREAM_ADMISSION | 下游准入申请 | AUTH-14、OP-27〔PRD 细化〕 | |
| LISTING | 下游上架信息 | 附录 B | 画像字段都是区间或枚举，不含精确经营数据 |
| LISTING_TARGET | 定向可见名单 | 附录 B、DN-02 | 只在“只对指定厂家可见”时有 |
| ANONYMOUS_CODE | 匿名编号 | PV-73 | 按上游主体分别生成，不同厂家看到的编号不同 |
| CATEGORY_DECLARATION | 经营大类申报 | DN-129、附录 B（V0.11） | 留版本和生效日期。品类有效池按业务日期当日有效的申报计算 |
| AGREEMENT_SIGNING | 协议签署记录 | 附录 B、16.2 | 记录协议版本，协议更新后须重新签署的场景靠它判断 |
| BRAND | 品牌 | MD、附录 B（V0.10） | 见第 3 节。品牌关联到名下的厂家 |
| CATEGORY | 大类 | MD | 见第 3 节 |

关键约束：

1. 可见品类范围 = 购买主体下各成员企业有效资格品类所在大类的并集（AUTH-13〔集团主体取并集已确认 N-80〕）。服务端按登录主体读取，不接受前端传入。
2. 一家企业可以同时有上游和下游两种身份（两份档案或一份档案两个身份，由研发定），两种身份的数据权限互不相通。
3. 匿名编号在同一厂家下保持稳定，不随企业改名变化；企业从匿名改实名后编号是否保留〔PRD 细化，建议保留对应关系只在平台内部〕。
4. 经营大类申报“去掉”的生效日是下一个数据池调整周期的生效日，不是提交日（DN-129）。

---

## 2. 接入与上传

```mermaid
erDiagram
  ENTERPRISE ||--o{ ACCESS_APP : "创建"
  ENTERPRISE ||--o{ UPLOAD_SETTING : "按来源系统设置"
  ENTERPRISE ||--o{ SPEC_WRITING_DECLARATION : "规格写法声明"
  ENTERPRISE ||--o{ UPLOAD_RULE : "上传条件"
  ACCESS_APP ||--o{ UPLOAD_BATCH : "上传"
  UPLOAD_BATCH ||--o{ SALES_LINE : "含"
  UPLOAD_BATCH ||--o{ SALES_DAILY_SUMMARY : "含"
  UPLOAD_BATCH ||--o{ INVENTORY_SNAPSHOT_LINE : "含"
  UPLOAD_BATCH ||--o{ BATCH_ROW_RESULT : "逐行结果"
  ENTERPRISE ||--o{ MAPPING : "映射关系"
  ENTERPRISE ||--o{ QUARANTINE_ITEM : "隔离数据"
  ENTERPRISE ||--o{ BACKFILL_REQUEST : "补传申请"
  ENTERPRISE ||--o{ REPORTING_RECORD : "每个业务日期一行"
  ENTERPRISE ||--o{ RECONCILE_DECLARATION : "对账申报"

  ACCESS_APP {
    string app_key PK "应用标识"
    string enterprise_id FK
    string source_system "来源系统"
    string secret_cipher "密钥，加密保存"
    string ip_whitelist "IP 白名单"
    int rate_limit "限流配额"
    string status "见 SM-06"
  }
  UPLOAD_SETTING {
    string id PK
    string enterprise_id FK
    string source_system "来源系统"
    string granularity "上传粒度：行级、日汇总"
    date granularity_effective_date "粒度生效业务日期"
    string price_switch "价格上传开关，见 SM-11"
    string price_scope "价格上传范围"
    string price_usage "价格披露用途"
    string default_price_basis "默认价格口径"
  }
  SPEC_WRITING_DECLARATION {
    string id PK
    string enterprise_id FK
    string product_id "适用的品名：焊管、镀锌管"
    string env "正式、沙箱（待确认）"
    string declaration "自动识别、公称口径、外径"
    datetime effective_at "生效时间"
  }
  UPLOAD_RULE {
    string rule_id PK
    string enterprise_id FK
    string data_type "销售、库存"
    string mode "白名单、黑名单"
    string conditions "条件集合"
    int version "版本号"
    datetime effective_at "生效时间"
    string status "见 SM-09"
  }
  UPLOAD_BATCH {
    string batch_id PK "批次号"
    string app_key FK
    string api "接口"
    date biz_date "业务日期，日汇总和快照才有"
    string idempotency_key "幂等键"
    int received "接收数"
    int accepted "入库数"
    int filtered "过滤数"
    int rejected "失败数"
    int pending_mapping "待映射数"
    int quarantined "隔离数"
    boolean is_current "是否当前生效批次"
    string status "见 SM-07"
    datetime accepted_at "平台受理时间"
  }
  SALES_LINE {
    string enterprise_id PK
    string source_system PK
    string doc_no PK "单据号"
    string line_no PK "行号"
    string doc_type "销售出库、销售退货"
    date biz_date "出库日期"
    string raw_fields "品名、材质、规格、产地等原文"
    string std_product_id "标准品名"
    string std_material "标准材质"
    string std_brand_id "标准品牌"
    string warehouse_city "仓库所在市"
    string dest_city "流向市"
    string dim1_value "第一维度取值"
    string dim2_raw "第二维度原始值"
    string dim2_band "第二维度所属段"
    decimal weight "重量，吨"
    decimal quantity "数量"
    string quantity_unit "数量单位"
    decimal amount_cipher "含税金额，加密"
    string price_basis "价格口径"
    string row_status "见 SM-08"
    datetime updated_at "ERP 最后修改时间"
  }
  SALES_DAILY_SUMMARY {
    string id PK
    string batch_id FK "汇总批次"
    date biz_date "业务日期"
    string summary_key "汇总键，各维度取值"
    decimal weight "销售净量"
    decimal quantity "数量"
    decimal priced_weight "有价销量"
    decimal amount_cipher "含税金额，加密"
    string row_status "见 SM-08"
  }
  INVENTORY_SNAPSHOT_LINE {
    string id PK
    string batch_id FK "快照批次"
    date snapshot_date "快照日期"
    string std_product_id "标准品名"
    string std_brand_id "标准品牌"
    string warehouse_city "仓库所在市"
    decimal weight "库存重量"
    decimal quantity "数量"
    string stock_type "库存类型"
    string age_band "库龄段"
    string row_status "见 SM-08"
  }
  BATCH_ROW_RESULT {
    string id PK
    string batch_id FK
    string row_ref "行的定位"
    string row_status "逐行结果状态"
    string reason_code "原因码"
    string hints "逐行提示码"
  }
  MAPPING {
    string id PK
    string enterprise_id FK
    string mapping_type "品名、材质、规格、品牌、仓库等"
    string raw_value "原始值"
    string std_value "标准值"
    string source "自动、人工"
    decimal confidence "置信度"
  }
  QUARANTINE_ITEM {
    string id PK
    string enterprise_id FK
    string scope "整行或只有价格字段"
    string rule_code "命中的业务校验规则"
    string status "待企业确认、已更正、确认属实待复核、已释放、已丢弃"
  }
  BACKFILL_REQUEST {
    string id PK
    string enterprise_id FK
    date date_from "补传起始业务日期"
    date date_to "补传截止业务日期"
    string reason "原因"
    string status "待审批、已批准、已驳回"
  }
  REPORTING_RECORD {
    string enterprise_id PK
    date biz_date PK "业务日期"
    boolean is_due_day "是否应报送日"
    boolean inventory_received "截止前是否收到库存快照的实际数据"
    datetime inventory_arrived_at "到达时间"
    boolean sales_received "截止前是否收到销售的实际数据"
    datetime sales_first_arrived_at "最早到达时间"
    boolean reported "是否计为已报送"
    string miss_reason "缺报原因"
  }
  RECONCILE_DECLARATION {
    string id PK
    string enterprise_id FK
    date biz_date "业务日期"
    int declared_rows "企业申报的行数"
    decimal declared_weight "企业申报的重量"
    string diff_status "对账结果"
  }
```

| 图中名称 | 中文名 | 来源 | 说明 |
|---|---|---|---|
| ACCESS_APP | 接入应用 | 附录 B、DN-10 | 密钥加密保存，只在创建时完整展示一次 |
| UPLOAD_SETTING | 企业上传设置 | 附录 B（V0.2） | 按企业 × 来源系统。粒度和价格开关的变更留记录 |
| SPEC_WRITING_DECLARATION | 规格写法声明（V1.3） | 附录 B“规格写法声明”（V0.12）、DN-131、PV-131 | 企业、适用的品名、声明、生效时间。没有声明过的按自动识别。每次变更留一行记录，不改旧行；归一时取这批数据到平台那一刻生效的那一条。V1.4（已确认，需求文档 V0.15 的 DN-131）：按企业 + 环境 + 品名，不分来源系统；正式、沙箱各设各的；生效时间取保存的时间 |
| UPLOAD_RULE | 上传规则 | 附录 B、DN-20 至 DN-26 | 同一企业同一数据类型同时只有一个版本生效 |
| UPLOAD_BATCH | 上传批次 | 附录 B | |
| SALES_LINE | 销售明细 | 附录 B、12.3 | 行级模式。业务主键：企业 + 来源系统 + 单据号 + 行号（DQ-02） |
| SALES_DAILY_SUMMARY | 销售日汇总记录 | 附录 B（V0.2）、12.7 | 日汇总模式，按日整批替换。同一业务日期内汇总键不得重复 |
| INVENTORY_SNAPSHOT_LINE | 库存快照 | 附录 B、12.4 | 不设价格、金额、成本字段 |
| BATCH_ROW_RESULT | 逐行结果 | 12.5、12.8〔PRD 细化〕 | 被过滤的行只计数，不保存内容 |
| MAPPING | 映射关系 | 附录 B | |
| QUARANTINE_ITEM | 隔离数据 | DQ、OP-16〔PRD 细化〕 | 只隔离价格字段时，该行的量照常入库 |
| BACKFILL_REQUEST | 补传申请 | DQ、OP〔PRD 细化〕 | 超出补传窗口时才需要 |
| REPORTING_RECORD | 报送行为记录 | 附录 B（V0.4）、DQ-22 | 不含任何数量。达标评定的唯一输入 |
| RECONCILE_DECLARATION | 对账申报 | 12.2 的对账接口、一致性校验〔PRD 细化〕 | 企业申报当日应有的行数和合计，平台与实收比对 |

关键约束：

1. 禁止字段（客户名称、客户联系方式、业务员姓名、成本价、毛利、报价）和未定义字段在接口处丢弃，任何一层都不落盘（12.3）。
2. 价格上传关闭或超出范围时，价格字段在写消息队列之前丢弃，原始归档里也没有（13.7）。
3. 价格与金额列单独加密保存（SEC-11）。
4. 同一企业、同一来源系统、同一业务日期，只有当时生效粒度的那张表的数据有效（13.6 第 7 条）。
5. 报送行为记录放在业务库，与明细层物理分开；它只有“有没有、几点到”，没有任何数量。
6. 明细按日分区、按企业分桶；默认保留 3 年（NFR）。企业退出后按协议在时限内删除明细〔待确认 D-12〕。

---

## 3. 主数据

```mermaid
erDiagram
  CATEGORY ||--|{ PRODUCT : "含品名"
  PRODUCT }o--|| DIMENSION_TEMPLATE : "使用模板"
  PRODUCT ||--o{ BAND_DICT : "分段方案"
  PRODUCT ||--o{ STANDARD_VALUE : "标准取值表"
  PRODUCT ||--o| PRODUCT_CONFIG : "标准化与披露配置"
  PRODUCT ||--o{ MATERIAL_GRADE : "适用材质"
  MATERIAL_GRADE ||--o{ MATERIAL_ALIAS : "别名"
  BRAND ||--o{ BRAND_ALIAS : "别名"
  REGION ||--o{ STD_WAREHOUSE : "所在地"
  MASTER_CHANGE }o--|| CATEGORY : "可涉及"

  CATEGORY {
    string category_id PK
    string name "大类名称"
    string measure_type "计量类型：吨位、数量"
    boolean accepted "是否在受理范围内"
    int min_pool_size "品类有效池的最小规模"
  }
  PRODUCT {
    string product_id PK
    string category_id FK
    string name "品名"
    string template_id FK "统计维度模板"
    string std_quantity_unit "标准数量单位"
    string dim2_type "型材第二维度类型：公斤段、负差段"
  }
  DIMENSION_TEMPLATE {
    string template_id PK
    string name "管材、板材、建材、型材、其他"
    string dimensions "维度定义：名称、类型、单位、是否必填"
    string rollup_path "披露层级路径"
    int version "版本"
  }
  BAND_DICT {
    string id PK
    string product_id FK "品名或品名族"
    string dimension "维度"
    string bands "各段边界"
    int version "版本"
    date effective_date "生效日期"
  }
  STANDARD_VALUE {
    string id PK
    string product_id FK
    string dimension "维度"
    string value "标准取值"
    string merge_group "合并组"
    string status "候选、已启用、停用"
  }
  PRODUCT_CONFIG {
    string product_id PK
    string std_depth "标准化深度 L1 到 L5"
    string finest_region "最细地区粒度"
    string finest_time "最细时间粒度"
    string finest_spec "最细规格层级"
    string quality_rule_set "质量规则集"
    string price_range "合理价格区间"
  }
  MATERIAL_GRADE {
    string id PK
    string name "材质（牌号）"
    string standard "执行标准"
  }
  MATERIAL_ALIAS {
    string id PK
    string grade_id FK
    string alias "别名"
  }
  BRAND {
    string brand_id PK
    string name "生产厂家或品牌"
    string owner_enterprise_id FK "名下的厂家"
    string group_name "所属集团"
  }
  BRAND_ALIAS {
    string id PK
    string brand_id FK
    string alias "别名"
  }
  REGION {
    string region_code PK "行政区划代码"
    string name "名称"
    string level "省、市、区县"
    string parent_code "上级"
  }
  STD_WAREHOUSE {
    string warehouse_id PK
    string name "标准仓库"
    string region_code FK "所在市"
  }
  MASTER_CHANGE {
    string change_id PK
    string object_type "变更对象类型"
    string content "变更内容"
    string impact "影响评估"
    string reason "原因"
    date effective_date "生效日期"
    string status "见 SM-25"
    string submitter "提交人"
    string reviewer "复核人"
  }
```

| 图中名称 | 中文名 | 来源 | 说明 |
|---|---|---|---|
| CATEGORY | 大类 | MD、MD-32 | 大类是权限边界。非钢材按产品门类划分，不设笼统的“非钢材”大类 |
| PRODUCT | 品名 | MD | 品名归属到大类，并指定统计维度模板 |
| DIMENSION_TEMPLATE | 统计维度模板 | 附录 B（V0.4） | 五个模板：管材、板材、建材、型材、其他 |
| BAND_DICT | 分段字典 | 附录 B（V0.4） | 管材、板材按原型不分段后，只有型材的公斤段或负差段、各模板的规格段还用到（G-01） |
| STANDARD_VALUE | 标准取值表 | MD-26 至 MD-28、原型的“规格归一”〔PRD 细化〕 | 管材的规格与壁厚、板材的厚度与宽度的标准取值。含方矩管的合并组、焊管公称口径与外径的对照（G-05） |
| NORM_BACKFILL_BATCH、NORM_BACKFILL_ITEM（V0.13） | 归一回补批次、待回补项 | MD-42、PV-134〔PRD 细化〕 | 批次：回补生效日、状态（待执行、执行中、已发布、检查未通过）、执行时间。待回补项：品名、规格写法或清单变更、去向的规格、处理人和复核人、涉及的企业数和行数；逐个历史格子的判定结果（已回补、未达条件）只在平台内部可查，不对厂家和下游显示企业数 |
| PRODUCT_CONFIG | 品类标准化配置 | 附录 B（V0.2） | 附录 B 按“品类”写，PRD 细到品名 |
| MATERIAL_GRADE、MATERIAL_ALIAS | 材质（牌号）与别名 | MD | 非钢材的材质选填 |
| BRAND、BRAND_ALIAS | 生产厂家与品牌、别名 | MD、MD-31 | 数据维度叫“生产厂家”，主数据叫“生产厂家与品牌”（V0.12 及以前称“钢厂”“钢厂与品牌”，已确认 N-78）；实体名和接口字段名 `millName` 不变。非钢材没有品牌的填“无品牌” |
| REGION | 地区 | MD | 行政区划，最细披露到地级市 |
| STD_WAREHOUSE | 标准仓库 | MD | 企业的仓库映射到标准仓库后取所在市 |
| MASTER_CHANGE | 主数据变更 | MD-29、MD-30 | 草稿、影响评估、提交、另一人复核、到生效日期生效 |

关键约束：

1. 已启用过的模板、分段方案、取值表，每次修改都出新版本，旧版本保留（MD-29）。
2. 事实层同时保存连续维度的原始值和按当前字典归并的标识，字典换版后可以按新版本重新归并（13.6 第 10 条）。
3. 吨位和数量是两种计量类型，不同数量单位之间不能求和（13.6 第 11 条）。
4. 字典通过 `GET /openapi/v1/dicts/{type}` 下发给 ERP，变更生效时同步。V1.7 补记：需求写的是“字典查询与版本比对”（MD-08、12.2），没有写增量。接口契约的做法是：ERP 带上本地已有的版本号，和平台现行的一样时不返回条目，不一样或没有带时返回这种字典的全部条目，不分页，不给增量；版本号只比相同不相同〔PRD 细化〕。原型接口文档页原来的“只在字典更新时拉取增量”一句 2026-12-01 已照契约改正。V1.4：字典一共九种，见下表（需求文档 12.2 接口清单“字典查询”一行、12.8“字典接口新增的类型”、MD-08、MD-26；类型名和键名在需求文档里是建议，联调前定稿）。

| 类型 | 内容 | 出处 |
|---|---|---|
| `category` | 品类：大类和品名 | 12.2 |
| `material` | 材质 | 12.2 |
| `mill` | 生产厂家与品牌 | 12.2 |
| `region` | 地区 | 12.2 |
| `enum` | 枚举 | 12.2 |
| `dimension-templates` | 统计维度模板：各品名的模板、必备维度、计量类型；型材品名另有第二维度类型 `secondDim` 和公斤数口径 `unitWeightBasis`，配置为公斤段的品名另下发各型号的公斤数区间（MD-25，暂定，随 N-45 确定）；各品名各维度的披露粒度 | 12.8（V0.4、V0.5、V0.6、V0.8）、MD-08、MD-25 |
| `bands` | 分段字典及版本；不含管材、板材的分段（这两类不分段） | 12.8（V0.4、V0.12） |
| `units` | 数量单位及换算关系 | 12.8（V0.4） |
| `dimension-values` | 标准取值表（每个取值有数值、显示写法和等价写法），以及管材的标准规格清单、规格合并组、公称口径与外径对照表和匹配容差 | 12.8（V0.8、V0.12）、MD-08、MD-26 |

第九种 `dimension-values` 对 ERP 开放，需求里有依据（12.8、MD-08、MD-26）；原型的接口文档页 2026-12-01 已补上。需求的 12.8、MD-08 没有列下发条目的字段；MD-26 写的“数值、单位、显示写法、等价写法和启停状态”是主数据里每个取值有什么，不是下发的字段。仍待确认的三处：匹配容差是否随字典下发（它是平台参数，调整时字典版本号不变）；条目的字段；型材各型号的公斤数区间放在哪一种字典里、下发区间还是理论重量。

---

## 4. 聚合与披露

```mermaid
erDiagram
  ENTERPRISE ||--o{ ENTERPRISE_DAILY_FACT : "每日事实"
  BUYER ||--o{ POOL_PREAGG : "数据池预聚合"
  BUYER ||--o{ CATEGORY_POOL_DAILY : "品类有效池"
  BUYER ||--o{ QUERY_AUDIT : "查询留痕"
  BUYER ||--o{ EXPORT_TASK : "导出"
  BUYER ||--o{ SAVED_QUERY : "查询方案"
  BUYER ||--o{ SCHEDULED_DELIVERY : "定时发送"
  DISCLOSURE_PARAM ||--o{ QUERY_AUDIT : "按当时的参数版本判定"
  EXPORT_TASK }o--|| QUERY_AUDIT : "对应一次查询"

  ENTERPRISE_DAILY_FACT {
    string enterprise_id PK
    date biz_date PK "日期"
    string warehouse_city PK "仓库所在市"
    string dest_city PK "流向市"
    string std_item PK "标准物料，到规格"
    string brand_id PK "品牌"
    string customer_type PK "客户类型"
    string dim1_value "第一维度取值"
    string dim2_raw "第二维度原始值"
    string dim2_band "第二维度段标识"
    decimal sales_weight "销量，吨"
    decimal inventory_weight "库存量，吨"
    decimal sales_quantity "销售数量"
    decimal inventory_quantity "库存数量"
    string quantity_unit "数量单位"
    decimal priced_weight "有价销量"
    decimal amount "含税金额"
    string price_basis "价格口径"
  }
  POOL_PREAGG {
    string buyer_id PK
    date biz_date PK
    string dimension_combo PK "常用维度组合"
    string measure_type "吨位或数量"
    decimal total "合计"
    int contributors "贡献企业数"
    decimal top1 "最大值"
    decimal top2_sum "前两大之和"
    string disclosure_result "披露判定结果"
    int data_version "数据版本"
  }
  CATEGORY_POOL_DAILY {
    string buyer_id PK
    string category_id PK
    date biz_date PK
    int effective_members "品类有效池家数"
    boolean available "是否达到最小规模"
  }
  DISCLOSURE_PARAM {
    int version PK "参数版本"
    int n_min "最小数据池规模"
    int k "最少贡献企业数"
    string dominance "优势度门槛"
    int k_price "价格的最少有价企业数"
    string price_dominance "价格优势度门槛"
    datetime effective_at "生效时间"
  }
  QUERY_AUDIT {
    string id PK
    string buyer_id FK
    string account "账号"
    datetime queried_at "时间"
    string conditions "查询条件"
    int hit_cells "命中的单元格数"
    int masked_cells "屏蔽的单元格数"
    string channel "出口类型"
    int param_version FK "参数版本"
  }
  EXPORT_TASK {
    string task_id PK
    string buyer_id FK
    string account "账号"
    string conditions "查询条件"
    string categories "含的大类"
    int row_count "行数"
    string file_fingerprint "文件指纹"
    string status "见 SM-17"
    datetime expire_at "过期时间"
  }
  SAVED_QUERY {
    string id PK
    string buyer_id FK
    string account "账号"
    string conditions "查询条件"
    boolean invalid "是否有条件已失效"
  }
  SCHEDULED_DELIVERY {
    string id PK
    string buyer_id FK
    string conditions "查询条件"
    string schedule "发送周期"
    string channel "邮件、接口等"
    string status "启用、停用、因范围变更失效"
  }
```

| 图中名称 | 中文名 | 来源 | 说明 |
|---|---|---|---|
| ENTERPRISE_DAILY_FACT | 企业日粒度事实 | 附录 B、13.5 | 只有聚合引擎能读。不保留“来源粒度” |
| POOL_PREAGG | 数据池预聚合 | 13.5 | 只到段及更粗的层级，吨位与数量分开，只生成可见范围内的大类 |
| CATEGORY_POOL_DAILY | 品类有效池（按日） | PV-119、13.6 第 13 条〔PRD 细化〕 | 不足最小规模的大类在该日期不返回数据 |
| DISCLOSURE_PARAM | 披露参数版本 | 9.1、OP-09〔PRD 细化〕 | 分品类的披露粒度在 PRODUCT_CONFIG |
| QUERY_AUDIT | 查询审计 | 附录 B、PV-40 至 PV-43 | 引擎层统一记录，页面、导出、定时发送、接口四个出口都有 |
| EXPORT_TASK | 导出任务 | 附录 B | 文件带水印和指纹 |
| SAVED_QUERY | 查询方案 | UP、UP-117〔PRD 细化〕 | 范围减少后涉及的条件失效并提示 |
| SCHEDULED_DELIVERY | 定时发送任务 | UP、UP-117〔PRD 细化〕 | P1 |

关键约束：

1. 上游只能通过聚合引擎取数；上游查询服务的数据库账号对明细层没有权限（13.7）。
2. 披露判定用的四个量（合计、贡献企业数、最大值、前两大之和）必须由“单元格 + 企业”的两级聚合得到。上卷后的格子要重新做两级聚合，不能用子格子的结果推算（13.6 第 2、10 条）。
3. 同一数据池、同一数据日期、同一查询条件，任何时间、任何出口的结果相同；下游更正触发重算时有版本记录（13.6 第 4 条）。
4. 价格度量与量度量分开判定、分开缓存；均价由金额之和除以有价销量之和得到，不对均价再取平均（13.6 第 8 条）。
5. 披露结果缓存在 Redis，键含数据池、数据版本、参数版本和查询条件〔PRD 细化〕；范围变更、参数变更、数据重算时失效。

---

## 5. 交易

```mermaid
erDiagram
  BUYER ||--o{ ORDERS : "下单"
  SKU ||--o{ ORDERS : "商品"
  ORDERS ||--o| CONTRACT : "合同"
  ORDERS ||--o{ PAYMENT : "支付或核销"
  ORDERS ||--o{ INVOICE_REQUEST : "开票申请"
  ORDERS ||--o{ REFUND : "退款"
  ORDERS ||--o{ QUOTA : "生成名额"
  REWARD_RECORD ||--o{ QUOTA : "生成奖励名额"
  QUOTA ||--o{ QUOTA_DAILY_LEDGER : "每日台账"
  QUOTA }o--o| ENTERPRISE : "分配给下游企业"
  BUYER ||--o{ POOL_MEMBER_VERSION : "数据池成员"
  ENTERPRISE ||--o{ POOL_MEMBER_VERSION : "成为成员"
  BUYER ||--o{ POOL_CHANGE : "变更申请"
  POOL_CHANGE ||--o{ POOL_MEMBER_VERSION : "生成版本"
  QUOTA ||--o{ COMPENSATION : "补偿事项"

  SKU {
    string sku_id PK
    string form "商品形态：单选订阅、名额包"
    string period "周期"
    decimal unit_price "单价"
    string tiers "数量阶梯"
    string level_factor "企业等级系数"
    date valid_from "有效期起"
    date valid_to "有效期止"
  }
  ORDERS {
    string order_no PK "订单号"
    string buyer_id FK "购买主体"
    string sku_id FK
    string order_type "首次购买、续费、加购"
    int quota_count "名额数"
    int reward_quota_used "抵用的奖励名额数"
    string period "周期"
    date planned_effective_date "计划生效日"
    date billing_from "计费起始日"
    date billing_to "计费截止日"
    decimal amount "应付金额"
    string pay_method "在线支付、对公转账"
    string status "见 SM-12"
  }
  CONTRACT {
    string contract_id PK
    string order_no FK
    string template_version "合同模板版本"
    string sign_status "签署状态"
  }
  PAYMENT {
    string id PK
    string order_no FK
    string method "方式"
    decimal amount "金额"
    string voucher "转账凭证"
    string verify_status "核销状态"
    string verifier "核销人"
  }
  INVOICE_REQUEST {
    string id PK
    string order_no FK
    string title "抬头"
    decimal amount "金额"
    string status "见 SM-16"
  }
  REFUND {
    string id PK
    string order_no FK
    decimal amount "金额"
    string reason "原因"
    string status "待审核、已通过、已驳回、已退款"
  }
  QUOTA {
    string quota_id PK
    string order_no FK "所属订单，奖励名额为空"
    string reward_id FK "对应的奖励记录，付费名额为空"
    string source "来源：付费、奖励"
    string enterprise_id FK "分配的下游企业"
    string status "见 SM-13"
    date billing_from "计费起始日"
    date effective_from "生效日"
    date expire_at "到期日"
  }
  QUOTA_DAILY_LEDGER {
    string quota_id PK
    date ledger_date PK "日期"
    string order_no "所属订单"
    string source "名额来源"
    string enterprise_id "对应下游企业"
    string status "当日状态"
    boolean is_reversal "是否冲正行"
  }
  POOL_MEMBER_VERSION {
    string id PK
    string buyer_id FK "购买主体"
    string enterprise_id FK "下游企业"
    string quota_id FK "占用的名额"
    date effective_from "生效日"
    date effective_to "失效日"
    string change_batch "变更批次"
    string leave_reason "移出原因"
  }
  POOL_CHANGE {
    string id PK
    string buyer_id FK
    string change_type "替换、增加、补偿替换、范围原因移出"
    string out_enterprise "移出的企业"
    string in_enterprise "选入的企业"
    string cycle "调整周期"
    string status "见 SM-15"
  }
  COMPENSATION {
    string id PK
    string quota_id FK
    string cause "断传、暂停、退出"
    date from_date "起始日"
    int days "影响天数"
    string choice "免费替换、顺延"
    string status "待厂家选择、已处理"
  }
```

| 图中名称 | 中文名 | 来源 | 说明 |
|---|---|---|---|
| SKU | 商品与价格 | 附录 B | 只向上游收费。价格数据是否单独计价〔待确认 N-04〕 |
| ORDERS | 订单 | 附录 B | 购买主体是 BUYER |
| CONTRACT | 合同 | BL、INT〔PRD 细化〕 | 优先复用货袋子的电子签章 |
| PAYMENT | 支付与对公核销 | BL-02、OP-07〔PRD 细化〕 | 在线支付流水在货袋子，这里只记结果 |
| INVOICE_REQUEST | 开票申请 | UP-63、BL-03〔PRD 细化〕 | 优先复用货袋子 |
| REFUND | 退款 | BL-07〔PRD 细化〕 | 规则〔待确认 D-18〕 |
| QUOTA | 名额 | 附录 B | 一个名额对应一家企业在一个计费周期内、属于厂家资格大类的数据的使用权（BL-36） |
| QUOTA_DAILY_LEDGER | 名额日台账 | 附录 B（V0.2） | 不可修改，只能冲正。加购名额的台账行数等于计费天数（BL-23） |
| POOL_MEMBER_VERSION | 数据池成员版本 | 附录 B、PV-31 | 聚合时按业务日期关联当日有效的版本 |
| POOL_CHANGE | 数据池变更申请 | UP-12、UP-13〔PRD 细化〕 | 每自然月一次，最小变更批量见披露参数 |
| COMPENSATION | 补偿事项 | 8.6、OP-08〔PRD 细化〕 | 规则〔待确认 D-17〕 |
| REWARD_RECORD | 带动奖励记录 | 见第 6 节 | |

关键约束：

1. 数据池成员版本在同一购买主体、同一下游企业上，生效区间不能重叠。
2. 任一业务日期，生效中的名额数 ≥ 该日生效的成员数；每个成员版本对应一个名额。
3. 历史不重算：成员变更只影响生效日之后的数据，之前各日期的数值按当日的成员计算（PV-31、PV-36）。
4. 名额只能分配给名录范围内的企业，即与厂家至少有一个共同大类、且按上架方式对该厂家可见的企业（BL-36）。
5. 订单金额 = Σ（名额数 × 周期数 × 阶梯单价 × 企业等级系数）− 优惠；加购按日折算，含首尾。奖励名额不计费，不计入已购名额数和数量阶梯（BL-32）。
6. 分成规则、分成计提、结算单三个实体在 V0.4 已取消，不建。

---

## 6. 渠道带动

```mermaid
erDiagram
  BUYER ||--o{ DEALER_LIST_ITEM : "协议户名单"
  DEALER_LIST_ITEM ||--o{ INVITATION : "邀请"
  INVITATION ||--o| REFERRAL_RELATION : "确认后成立"
  ENTERPRISE ||--o{ REFERRAL_RELATION : "作为被邀请企业"
  REFERRAL_RELATION ||--o{ COMPLIANCE_RESULT : "每个周期一条"
  COMPLIANCE_PARAM ||--o{ COMPLIANCE_RESULT : "按参数版本评定"
  COMPLIANCE_RESULT ||--o{ COMPLIANCE_DISPUTE : "异议"
  ENTERPRISE ||--o| NO_STOCK_FLAG : "无库存经营标记"
  NO_STOCK_FLAG ||--o{ NO_STOCK_FLAG_LOG : "申报、核实、撤销记录"
  REWARD_RULE ||--o{ REWARD_RECORD : "按规则版本核算"
  BUYER ||--o{ REWARD_RECORD : "获得"
  DUE_DAY_CALENDAR ||--o{ COMPLIANCE_PARAM : "应报送日"

  DEALER_LIST_ITEM {
    string id PK
    string buyer_id FK "厂家"
    string enterprise_name "企业名称"
    string credit_code "统一社会信用代码"
    string contact "联系人"
    string mobile "手机号"
    string sales_region "销售大区"
    string agreement_year "协议年度"
    boolean has_reporting_clause "是否约定报送条款"
    string import_batch "导入批次"
  }
  INVITATION {
    string id PK
    string inviter_id FK "邀请方：厂家或一级代理"
    string invitee_ref "被邀请企业"
    string level "协议户、下级经销商"
    string method "邀请方式"
    string token "令牌或邀请码"
    datetime expire_at "有效期"
    string status "见 SM-18"
    int resend_count "重发次数"
  }
  REFERRAL_RELATION {
    string relation_id PK
    string inviter_id FK "邀请方"
    string enterprise_id FK "被邀请企业"
    string level "协议户、下级经销商"
    datetime confirmed_at "确认时间"
    string confirmed_by "确认人，须为企业管理员"
    string status "见 SM-19"
    datetime ended_at "解除时间"
    boolean anonymous_linked "匿名编号是否对应的确认"
  }
  COMPLIANCE_PARAM {
    int version PK "参数版本"
    string cycle "达标周期"
    string cutoff_time "截止时点"
    decimal timely_rate "及时率阈值"
    int max_consecutive_miss "最长连续缺报天数"
    int min_due_days "最少应报送天数"
    int publish_day "发布日"
    int min_dealers_for_rate "汇总达标率最小户数"
  }
  DUE_DAY_CALENDAR {
    date day PK "日期"
    boolean is_due_day "是否应报送日"
    string exempt_reason "免评原因"
  }
  COMPLIANCE_RESULT {
    string id PK
    string relation_id FK "带动关系"
    string cycle "达标周期"
    string result "达标、未达标、不适用"
    string na_reason "不适用的原因类别"
    int param_version FK "参数版本"
    datetime published_at "发布时间"
    string correction "更正记录"
  }
  COMPLIANCE_DISPUTE {
    string id PK
    string result_id FK
    string raised_by "提出人"
    string content "异议内容"
    string conclusion "复核结论"
  }
  NO_STOCK_FLAG {
    string enterprise_id PK
    string status "见 SM-23"
    string notice_version "告知文案版本"
    string effective_cycle "生效的达标周期"
    date expire_at "到期日"
  }
  NO_STOCK_FLAG_LOG {
    string id PK
    string enterprise_id FK
    string action "申报、核实、驳回、撤销、到期确认、复核、异议"
    string operator "操作人"
    string basis "依据或原因"
    datetime acted_at "时间"
  }
  REWARD_RULE {
    int version PK "版本"
    string form "奖励形式"
    string tiers "奖励量与分档"
    string cap "上限"
    string assessment_period "考核期"
    string valid_referral_def "有效带动的认定"
    string usage "归属、使用与叠加"
    string expiry "失效与收回"
    date effective_date "生效日期"
  }
  REWARD_RECORD {
    string reward_id PK
    string buyer_id FK "厂家"
    string assessment_period "考核期"
    int valid_referrals "有效带动户数"
    string reward_type "奖励类型"
    int reward_amount "数量"
    int rule_version FK "规则版本"
    string status "见 SM-24"
    date expire_at "有效期"
    string review_log "审核记录"
  }
```

| 图中名称 | 中文名 | 来源 | 说明 |
|---|---|---|---|
| DEALER_LIST_ITEM | 协议户名单 | 附录 B（V0.4） | 按厂家隔离。名单由厂家提供 |
| INVITATION | 邀请记录 | 附录 B（V0.4） | 厂家邀请协议户（一期），下游邀请下级经销商（二期） |
| REFERRAL_RELATION | 带动关系 | 附录 B（V0.4） | 多对多。须由被邀请企业的企业管理员确认 |
| COMPLIANCE_PARAM | 报送达标参数 | 9.10、OP-21〔PRD 细化〕 | 取值〔待确认 N-34〕 |
| DUE_DAY_CALENDAR | 应报送日日历与免评日 | 9.10、OP-21〔PRD 细化〕 | |
| COMPLIANCE_RESULT | 达标周期结果 | 附录 B（V0.4） | 厂家只看到结果和不适用的原因类别。及时率和缺报日期只在企业自己的视图里 |
| COMPLIANCE_DISPUTE | 达标异议 | 9.10〔PRD 细化〕 | 由企业提出，运营复核 |
| NO_STOCK_FLAG | 无库存经营标记 | 附录 B（V0.6） | 企业一级，一家企业一个状态。对厂家只提供“当前是否生效” |
| NO_STOCK_FLAG_LOG | 标记的操作记录 | 附录 B（V0.6）〔PRD 细化〕 | 申报内容和材料、核实依据都在这里，不对厂家开放 |
| REWARD_RULE | 带动奖励规则 | 附录 B（V0.4） | 取值〔待确认 N-30 至 N-33〕 |
| REWARD_RECORD | 带动奖励记录 | 附录 B（V0.4） | 发放后生成奖励名额或折扣 |

关键约束：

1. 渠道带动服务的数据库账号对明细层、事实层、预聚合层都没有权限（13.7）。达标评定只读报送行为记录。
2. 上游查询服务和渠道带动服务之间不提供可以把企业标识带入聚合查询的接口（13.6 第 12 条）。也就是说，厂家不能把“某家协议户”作为条件去查销售或库存数据。
3. 达标周期结果不保存及时率、缺报天数、缺报日期；这些只在企业侧视图所用的数据里（附录 B）。
4. 带动关系不构成数据授权。协议户的数据要进入厂家的数据池，仍须上架、被选入并占用名额（PV-64）。
5. 协议户名单按厂家隔离，下级经销商名单按邀请方企业隔离（13.7）。

---

## 7. 审计、安全与通知

```mermaid
erDiagram
  ENTERPRISE ||--o{ DETAIL_ACCESS_TICKET : "被申请查看明细"
  DETAIL_ACCESS_TICKET ||--o{ DETAIL_ACCESS_LOG : "每次访问"
  PARAM_CHANGE }o--|| DISCLOSURE_PARAM : "可涉及"
  ENTERPRISE ||--o{ NOTIFICATION : "接收"
  AUDIT_LOG }o--o| ENTERPRISE : "可关联企业"
  PRICE_GATE ||--o{ PRICE_GATE_LOG : "操作记录"

  AUDIT_LOG {
    string id PK
    string actor "操作人"
    string actor_side "上游、下游、平台、系统"
    string action "动作"
    string object_type "对象类型"
    string object_id "对象标识"
    string detail "变更前后内容"
    datetime acted_at "时间"
  }
  DETAIL_ACCESS_TICKET {
    string ticket_id PK
    string enterprise_id FK "被访问的下游企业"
    string applicant "申请人"
    string purpose "用途"
    string scope "范围：日期、数据类型"
    boolean includes_price "是否含价格"
    int duration_hours "时限"
    string status "见 SM-28"
    string authorizer "授权人"
  }
  DETAIL_ACCESS_LOG {
    string id PK
    string ticket_id FK
    string accessor "访问人"
    datetime accessed_at "时间"
    string content_scope "查看的范围"
  }
  PARAM_CHANGE {
    string change_id PK
    string param_type "参数类型"
    string before_value "变更前"
    string after_value "变更后"
    string reason "原因"
    datetime effective_at "生效时间"
    string status "见 SM-26"
    string submitter "提交人"
    string reviewer "复核人"
  }
  PRICE_GATE {
    string gate_id PK
    string status "见 SM-27"
    string legal_opinion "法务书面意见"
    datetime opened_at "开启时间"
  }
  PRICE_GATE_LOG {
    string id PK
    string gate_id FK
    string action "申请、复核、开启、关闭、定期复核"
    string operator "操作人"
    datetime acted_at "时间"
  }
  NOTIFICATION {
    string id PK
    string event_code "通知事件"
    string receiver_enterprise FK "接收企业"
    string receiver_role "接收角色"
    string channel "站内信、短信、邮件、微信"
    string content "内容"
    datetime sent_at "发送时间"
    boolean read "是否已读"
  }
```

| 图中名称 | 中文名 | 来源 | 说明 |
|---|---|---|---|
| AUDIT_LOG | 审计日志（操作日志） | SEC-04 | 不可篡改。保留不少于 6 个月，建议业务审计日志保留 3 年 |
| DETAIL_ACCESS_TICKET | 明细访问工单 | AUTH-04、SEC-03、OP-10〔PRD 细化〕 | 须下游企业管理员授权，限时 |
| DETAIL_ACCESS_LOG | 明细访问记录 | DN-57〔PRD 细化〕 | 每次访问对下游企业可见 |
| PARAM_CHANGE | 参数与规则变更 | OP-09、OP-21 等〔PRD 细化〕 | 须双人复核的各类参数共用 |
| PRICE_GATE | 上游价格功能闸口 | UP-70、OP-16 | 全平台一个 |
| PRICE_GATE_LOG | 闸口操作记录 | OP-16 | 不可修改 |
| NOTIFICATION | 通知 | 通知服务〔PRD 细化〕 | 事件清单见 [08 第 8 节](./08-business-rules.md) |

---

## 8. 数据分层与访问边界

依据需求文档 13.5、13.7。这张表是权限设计的底线，研发做数据库账号和服务间接口时要逐行对照。

| 层 | 内容 | 粒度 | 存储 | 谁能读 | 谁不能读 |
|---|---|---|---|---|---|
| 原始归档层 | 通过上传条件后的原始报文 | 报文 | 对象存储 | 只有数据处理服务，用于重放 | 其他全部 |
| 明细层 | 标准化后的销售行、销售日汇总记录、库存快照行 | 单据行、日汇总记录、快照行 | 交易库 TiDB（原建议为分析型数据库） | 下游自查服务（强制带企业标识）、聚合计算任务 | 上游查询服务、渠道带动服务、平台人员（除非有已授权的工单） |
| 企业日粒度事实层 | 企业 × 日 × 各维度 | 企业日 | 分析库 StarRocks | 只有聚合引擎 | 其他全部 |
| 数据池预聚合层 | 每个数据池的常用看板指标 | 数据池 × 日 × 常用维度 | 交易库 TiDB（看板预计算结果；原建议为分析型数据库） | 聚合引擎 | 渠道带动服务 |
| 披露结果缓存 | 已通过披露判定的查询结果 | 查询 | Redis | 上游查询服务 | — |
| 报送行为记录 | 企业 × 业务日期的报送行为，不含数量 | 企业日 | 业务库 | 渠道带动服务、下游自查服务 | 上游查询服务 |
| 业务库 | 企业、资格、规则、订单、名额、数据池、主数据、带动关系、审计索引 | — | 交易库 TiDB | 各业务服务按职责 | — |

“存储”一列按用户 2026-11-28 确定的选型填写：交易部分用 TiDB，分析部分用 StarRocks，不使用 MySQL。各层放在哪里见 [开发文档的技术架构](../dev/architecture.md) 第 3.1 节。访问边界不变。

三条不能破的边界：

1. **上游碰不到单家企业的数据。** 上游的每一次取数都经过聚合引擎，引擎先按数据池成员、再按可见品类范围过滤，再做披露判定。
2. **下游只能看自己。** 明细查询的企业标识由服务端从登录态取，不接受前端传入。
3. **带动与数据分开。** 渠道带动服务读不到任何销售和库存数据；上游查询服务读不到报送行为记录。两边的企业标识不能互相带入查询。

---

## 9. 与货袋子的数据关系

| 货袋子的对象 | 本板块怎么用 | 对接点 |
|---|---|---|
| 账号、登录态 | 直接使用，不另建账号 | INT |
| 企业、企业认证 | 引用企业标识；企业名称、统一社会信用代码取自货袋子 | INT |
| 组织与角色 | 本板块的角色如何挂到货袋子的权限体系上，待货袋子答复 | Q-01 至 Q-28 |
| 支付、发票、电子签章 | 优先复用，本板块只记结果和关联的订单号 | INT-06 等 |
| 消息通道 | 站内信、短信、邮件、微信优先复用 | INT |

货袋子的现状问题（Q-01 至 Q-28）都还没有答复，上表在答复后可能调整，见 [09 第 6 节](./09-nfr-acceptance-open-issues.md)。
