/* 由契约生成，不要手改。
 * 来源：contracts/openapi/sdp-biz-api.yaml
 * 要改接口：先改契约，再在 frontend/ 下运行 pnpm gen:api。 */
import { request, type ApiCallOptions } from '@/request'

/** 端。upstream 上游厂家端，downstream 下游经销端，admin 平台运营后台 */
export type Portal = 'upstream' | 'downstream' | 'admin'

/**
 * 厂家资格的状态（PRD 04 的 SM-01）。none 未申请，wait1 待初审，more 待补充，wait2 待复核，
 * rejected 已驳回，ok 已通过，paused 已暂停，expired 已到期，revoked 已撤销
 */
export type QualStatus = 'none' | 'wait1' | 'more' | 'wait2' | 'rejected' | 'ok' | 'paused' | 'expired' | 'revoked'

/** 上游身份才有的会话内容 */
export interface UpstreamContext {
  qualStatus: QualStatus
  /** 资格大类里有没有钢材。没有钢材的厂家没有量价视图（UP-114、UP-115） */
  hasSteelQual: boolean
  /** 上游价格功能闸口是否已开放。默认关闭（UP-70） */
  priceGateOpen: boolean
}

export interface Session {
  /** 显示用的姓名 */
  userName: string
  /** 登录账号，页面水印用 */
  account: string
  /** 企业全称。平台运营人员没有所属企业，这里是所在部门的名称 */
  orgName: string
  /** 企业简称，水印优先用它 */
  orgShortName?: string
  portal: Portal
  /** 这个账号有哪几种身份 */
  portals: Portal[]
  /** 在当前端里的角色编码 */
  roles: string[]
  /** 显示用的角色名称 */
  roleName?: string
  upstream?: UpstreamContext
  /** 未读消息数。消息中心是货袋子平台已有的功能，取不到时不返回 */
  unreadCount?: number
}

export interface SwitchPortalRequest {
  portal: Portal
}

/** 行政区划的层级。province 省级，city 地级，district 县级 */
export type RegionLevel = 'province' | 'city' | 'district'

/** 行政区划代码的状态。enabled 启用，disabled 停用（撤并后停用，不删除） */
export type RegionStatus = 'enabled' | 'disabled'

/**
 * 对上游披露到不到这一级。disclosed 可披露（省级），finest 可披露并且是最细的地区粒度（地级），
 * hidden 不披露，只用于仓库地址归属（县级）
 */
export type RegionDisclosure = 'disclosed' | 'finest' | 'hidden'

/** 一个行政区划代码 */
export interface Region {
  /** 行政区划代码，6 位数字 */
  regionCode: string
  /** 名称。直辖市下面地级这一层的名称是“市辖区”“县” */
  name: string
  /** 带上级的全称，例如“江苏省 · 苏州市”“上海市（市辖区）” */
  fullName: string
  level: RegionLevel
  /** 上级的代码；省级没有上级，是 null */
  parentCode: string | null
  status: RegionStatus
}

export interface RegionList {
  items: Region[]
}

/** 一个行政区划代码的详情 */
export interface RegionDetail {
  regionCode: string
  name: string
  fullName: string
  level: RegionLevel
  parentCode: string | null
  /** 上级的名称；省级没有上级，是 null */
  parentName: string | null
  status: RegionStatus
  /** 停用以后并入了哪个代码；没有停用、或者不知道并入了哪里时是 null */
  successorCode: string | null
  disclosure: RegionDisclosure
  /** 这个地区里启用和停用的标准仓库数（不含已合并的） */
  warehouseCount: number
  /** 在这个地区有仓库的企业数。要等企业的仓库映射做出来以后才有，现在是 null */
  enterpriseCount: number | null
}

/** 行政区划概况 */
export interface RegionSummary {
  /** 启用的省级代码数 */
  provinceCount: number
  /** 启用的地级代码数（包括直辖市的“市辖区”这类地级一层的节点） */
  cityCount: number
  /** 启用的县级代码数 */
  districtCount: number
  /** 字典现在的版本标签 */
  version: string
  /** 数据来源的说明 */
  sourceNote: string
  /** 是不是已经用官方清单同步过。false 表示还只是没有对照官方文件核对过的初始数据 */
  verified: boolean
  /** 这个版本生效的时间 */
  syncedAt: string
}

/** 官方清单里的一个行政区划代码 */
export interface RegionSyncEntry {
  regionCode: string
  name: string
  level: RegionLevel
  /** 上级的代码。省级不写；地级的上级是省级，县级的上级是地级 */
  parentCode?: string
}

/** 明确要停用的一个代码，以及它并入了哪个代码 */
export interface RegionSyncRetire {
  regionCode: string
  /** 并入了哪个代码；不知道就不写 */
  successorCode?: string
}

/** 一份用来比对的行政区划清单。比对和生效用同一个请求体 */
export interface RegionSyncRequest {
  /** 版本标签，给人看的，例如 2025 */
  version: string
  /** 数据来源的说明，例如官方文件的名称和发布日期 */
  sourceNote: string
  /** 清单是不是完整的。true 时，清单里出现了的上级下面、字典里启用而清单里没有的下级会被停用；false 时只做新增、更名、改上级和 retired 里写明的停用 */
  full: boolean
  items: RegionSyncEntry[]
  /** 明确要停用的代码，可以带上它并入了哪个代码。不能同时出现在 items 里 */
  retired?: RegionSyncRetire[]
  /** 比对时返回的 baseSyncId。比对时不用给；生效时必须给 */
  baseSyncId?: string
}

/** 一个代码的变化。added 新增，renamed 更名，moved 改了上级，disabled 停用，reenabled 重新启用 */
export type RegionSyncChangeType = 'added' | 'renamed' | 'moved' | 'disabled' | 'reenabled'

/** 一次同步里一个代码的一种变化 */
export interface RegionSyncChange {
  regionCode: string
  changeType: RegionSyncChangeType
  level: RegionLevel
  /** 变化之前的名称；新增的是 null */
  oldName: string | null
  /** 变化之后的名称 */
  newName: string | null
  oldParentCode: string | null
  newParentCode: string | null
  /** 停用时并入了哪个代码；不是停用、或者不知道时是 null */
  successorCode: string | null
  /** 比对时给出：这个地区里现在有多少个标准仓库（影响评估用）。变更记录里不保存，是 null */
  warehouseCount: number | null
}

/** 比对的结果 */
export interface RegionSyncDiff {
  /** 比对时字典所在的批次。生效时原样带上 */
  baseSyncId: string
  addedCount: number
  renamedCount: number
  movedCount: number
  disabledCount: number
  reenabledCount: number
  /** 变化的总条数 */
  changeCount: number
  /** 逐条的变化，按代码升序，最多 500 条 */
  changes: RegionSyncChange[]
  /** 变化超过 500 条，changes 里只有前 500 条 */
  truncated: boolean
}

/** 批次的来历。seed 初始数据（没有对照官方文件核对过），import 用官方清单同步 */
export type RegionSyncOrigin = 'seed' | 'import'

/** 一个行政区划同步批次 */
export interface RegionSyncBatch {
  syncId: string
  version: string
  origin: RegionSyncOrigin
  sourceNote: string
  addedCount: number
  renamedCount: number
  movedCount: number
  disabledCount: number
  reenabledCount: number
  /** 操作人的姓名 */
  operatorName: string
  appliedAt: string
}

/** 同步批次的一页，从新到旧 */
export interface RegionSyncBatchPage {
  items: RegionSyncBatch[]
  /** 取下一页用的游标；没有下一页时是 null */
  nextCursor: string | null
}

/** 一个批次里逐条变化的一页，按代码升序 */
export interface RegionSyncChangePage {
  items: RegionSyncChange[]
  /** 取下一页用的游标；没有下一页时是 null */
  nextCursor: string | null
}

/** 变更的是什么。region 行政区划，warehouse 标准仓库 */
export type RegionChangeObject = 'region' | 'warehouse'

/** 做了什么。create 新增，update 修改，enable 启用，disable 停用，merge 合并，sync 同步行政区划 */
export type RegionChangeAction = 'create' | 'update' | 'enable' | 'disable' | 'merge' | 'sync'

/** 变更日志的一条 */
export interface RegionChangeLog {
  logId: string
  occurredAt: string
  /** 操作人的姓名 */
  operatorName: string
  objectType: RegionChangeObject
  /** 标准仓库标识，或者同步批次标识 */
  objectId: string
  /** 仓库名称，或者“行政区划” */
  objectName: string
  action: RegionChangeAction
  /** 变更内容 */
  content: string
  /** 影响评估；没有时是 null */
  impact: string | null
}

/** 变更日志的一页，从新到旧 */
export interface RegionChangeLogPage {
  items: RegionChangeLog[]
  /** 取下一页用的游标；没有下一页时是 null */
  nextCursor: string | null
}

/** 标准仓库的状态。enabled 启用，disabled 停用，merged 已合并到别的仓库 */
export type WarehouseStatus = 'enabled' | 'disabled' | 'merged'

/** 新增、修改时可以选的状态。enabled 启用，disabled 停用 */
export type WarehouseEditableStatus = 'enabled' | 'disabled'

/** 一个标准仓库 */
export interface Warehouse {
  warehouseId: string
  /** 仓库编码，例如 WH-320500-001 */
  warehouseCode: string
  /** 标准名称 */
  name: string
  /** 详细地址，可以是空串 */
  address: string
  provinceCode: string
  provinceName: string
  /** 所在的地级代码。销量和库存的地区口径按它统计 */
  cityCode: string
  /** 所在市的显示名称。直辖市显示成直辖市的名称（例如“上海市”），不显示“市辖区” */
  cityName: string
  /** 所在的县级代码，只用于地址归属；没有填时是 null */
  districtCode: string | null
  districtName: string | null
  /** 所在地区的全称，例如“江苏省 · 苏州市 · 相城区” */
  regionName: string
  /** 别名 */
  aliases: string[]
  aliasCount: number
  /** 使用这个仓库的企业数。要等企业的仓库映射做出来以后才有，现在是 null */
  enterpriseCount: number | null
  status: WarehouseStatus
  /** 是不是疑似重复：地址和同市另一个启用的仓库基本一样 */
  suspectedDuplicate: boolean
  /** 疑似和哪个仓库重复；不是疑似重复时是 null */
  duplicateOfId: string | null
  /** 已合并到哪个仓库；没有合并时是 null */
  mergedIntoId: string | null
  updatedAt: string
}

/** 标准仓库的一页，按仓库编码升序 */
export interface WarehousePage {
  items: Warehouse[]
  /** 取下一页用的游标；没有下一页时是 null */
  nextCursor: string | null
  /** 关键字匹配到的仓库太多，只在前一部分里筛选和翻页。没有用关键字时是 false */
  keywordTruncated: boolean
}

export interface WarehouseCreateRequest {
  /** 标准名称 */
  name: string
  /** 所在的地级代码，必须是启用的。建好以后不能改 */
  cityCode: string
  /** 所在的县级代码，必须是 cityCode 的下级；可以不填 */
  districtCode?: string
  address?: string
  aliases?: string[]
  status?: WarehouseEditableStatus
}

export interface WarehouseUpdateRequest {
  name: string
  address: string
  /** 修改以后的全部别名 */
  aliases: string[]
  status: WarehouseEditableStatus
}

export interface WarehouseMergeRequest {
  /** 合并到哪个标准仓库 */
  targetId: string
}

/** 合并的影响评估 */
export interface WarehouseMergePreview {
  source: Warehouse
  target: Warehouse
  /** 要迁到目标仓库的词数：被合并仓库的名称加上它的别名 */
  aliasMoveCount: number
  /** 受影响的企业数。要等企业的仓库映射做出来以后才有，现在是 null */
  enterpriseCount: number | null
  /** 要改指的企业侧映射条数。现在是 null */
  mappingCount: number | null
  /** 涉及的历史数据量。现在是 null */
  historyRowCount: number | null
}

/** 标准仓库概况 */
export interface WarehouseSummary {
  /** 标准仓库数：启用的加停用的，不含已合并的 */
  total: number
  enabledCount: number
  /** 启用的仓库里疑似重复的个数 */
  suspectedCount: number
  disabledCount: number
  mergedCount: number
  /** 别名的个数（不含标准名称） */
  aliasCount: number
  /** 仓库映射率。要等企业的仓库映射做出来以后才有，现在是 null */
  mappingRate: number | null
  /** 待确认的仓库映射数。现在是 null */
  pendingMappingCount: number | null
}

/** 通知通道。INBOX 站内信（本板块自己的），SMS 短信，EMAIL 邮件，WECHAT 微信（后三个经货袋子的通知通道发） */
export type NotifyChannelCode = 'INBOX' | 'SMS' | 'EMAIL' | 'WECHAT'

/** 一条通知要人注意的程度。INFO 知会，WARN 需要留意或尽快处理，ERROR 出了问题 */
export type NotifyLevelCode = 'INFO' | 'WARN' | 'ERROR'

/** 通知事件的一个变量，模板里写成 {name} */
export interface NotifyVariable {
  /** 变量名 */
  name: string
  /** 这个变量是什么 */
  label: string
  /** WORD 固定的几个词之一，NAME 名称，CODE 编号，DATE 日期，DAYS 天数。没有数量、价格、金额这类变量 */
  type: 'WORD' | 'NAME' | 'CODE' | 'DATE' | 'DAYS'
  /** type 是 WORD 时可以取的词 */
  allowed?: string[]
}

/** 一个通知事件在一个通道上现在的设置 */
export interface NotifyChannelSetting {
  channel: NotifyChannelCode
  /** 通道的名称 */
  channelName: string
  /** 这个通道发不发 */
  enabled: boolean
  /** 能不能在后台开关。站内信一定发，不能关 */
  switchable: boolean
  /** 站内信的标题模板；外部通道没有 */
  title?: string
  /** 站内信的正文模板；外部通道没有 */
  body?: string
  /** 外部通道在货袋子那边报备的模板编码；站内信没有 */
  channelTemplateCode?: string
  /** 后台改过没有。没改过的是默认设置 */
  customized: boolean
  /** 版本号，保存和恢复默认时原样带回来；没改过的是 0 */
  version: number
  /** 上一次是什么时候改的；没改过时不返回 */
  updatedAt?: string
}

/** 一个通知事件（PRD 08 第 8 节的一行）和它在各通道上的设置 */
export interface NotifyEventSetting {
  /** 事件编码 */
  eventCode: string
  portal: Portal
  /** 事件的名称 */
  name: string
  /** 什么时候发；给平台人员的事件没有写触发条件，是空串 */
  trigger: string
  /** 发给谁（角色名称） */
  recipients: string
  level: NotifyLevelCode
  /** 接收人点开以后去的页面（PRD 07 的页面编号）；没有时不返回 */
  linkPage?: string
  /** 模板里能用的变量 */
  variables: NotifyVariable[]
  /** 这个事件能配的通道，各一项 */
  channels: NotifyChannelSetting[]
}

export interface NotifyEventList {
  events: NotifyEventSetting[]
}

export interface NotifySaveTemplateRequest {
  /** 这个通道发不发。站内信只能是 true */
  enabled: boolean
  /** 站内信的标题模板，最长 120 个字符，一行。外部通道不传 */
  title?: string
  /** 站内信的正文模板，最长 1000 个字符。外部通道不传 */
  body?: string
  /** 外部通道在货袋子那边报备的模板编码，字母、数字、下划线、点、连字符，最长 64 个字符。站内信不传 */
  channelTemplateCode?: string
  /** 页面上看到的版本号 */
  expectedVersion: number
}

export interface NotifyResetTemplateRequest {
  /** 页面上看到的版本号 */
  expectedVersion: number
}

/** 一条站内信 */
export interface NotifyInboxMessage {
  /** 消息标识，标已读时原样带回来 */
  messageId: string
  /** 通知事件编码 */
  eventCode: string
  level: NotifyLevelCode
  title: string
  body: string
  /** 点开以后去的页面（PRD 07 的页面编号）；没有时不返回 */
  linkPage?: string
  /** 读过没有 */
  read: boolean
  /** 什么时候发的 */
  createdAt: string
  /** 什么时候读的；没读过时不返回 */
  readAt?: string
}

export interface NotifyInboxPage {
  items: NotifyInboxMessage[]
  /** 取下一页时带上；没有下一页时不返回 */
  nextCursor?: string
}

export interface NotifyUnreadCount {
  /** 未读条数，最多 999 */
  count: number
  /** 实际比 count 还多 */
  more: boolean
}

export interface NotifyMarkReadRequest {
  /** 要标成已读的消息标识，1 到 100 个 */
  messageIds: string[]
}

export interface NotifyMarkReadResult {
  /** 这一次标了几条 */
  updated: number
}

/**
 * 平台参数的分组，对应 PRD 08 第 7 节的各小节。DISCLOSURE 披露参数（7.1），PRICE 价格参数（7.2），
 * COMPLIANCE 报送达标参数（7.3），NO_INVENTORY 无库存经营标记的参数（7.4），INGEST 接入与数据质量参数（7.5），
 * TRADE 交易参数（7.6），OTHER 其他参数（7.7）
 */
export type ParamGroup = 'DISCLOSURE' | 'PRICE' | 'COMPLIANCE' | 'NO_INVENTORY' | 'INGEST' | 'TRADE' | 'OTHER'

/**
 * 参数取值的类型。INTEGER 整数，DECIMAL 小数，CHOICE 从选项里选一个，TIME 时点（HH:mm），
 * INT_LIST 一组整数（逗号分隔）。取值在接口里一律是字符串
 */
export type ParamValueType = 'INTEGER' | 'DECIMAL' | 'CHOICE' | 'TIME' | 'INT_LIST'

/** 变更类型的种类。KEY_VALUE 键值型参数，RULE 整份规则 */
export type ParamKind = 'KEY_VALUE' | 'RULE'

/**
 * 改了以后什么时候起作用。NEXT_PUBLISH_BATCH 生效后的下一个发布批次起按新值计算，
 * NEXT_CYCLE 生效后开始的下一个周期起按新值评定（已发布的周期不改），IMMEDIATE 生效后马上按新值处理
 */
export type ParamEffect = 'NEXT_PUBLISH_BATCH' | 'NEXT_CYCLE' | 'IMMEDIATE'

/**
 * 变更的状态（PRD 04 的 SM-26）。IN_REVIEW 待复核，PENDING_EFFECTIVE 待生效，EFFECTIVE 已生效，
 * REJECTED 已驳回，WITHDRAWN 已撤回，SUPERSEDED 已被取代
 */
export type ParamChangeStatus = 'IN_REVIEW' | 'PENDING_EFFECTIVE' | 'EFFECTIVE' | 'REJECTED' | 'WITHDRAWN' | 'SUPERSEDED'

/** 变更的方向。LOOSEN 放宽披露，TIGHTEN 收紧披露，ADJUST 调整（看不出放宽还是收紧） */
export type ParamChangeDirection = 'LOOSEN' | 'TIGHTEN' | 'ADJUST'

/** 生效方式。AT_TIME 指定生效时间，ON_APPROVAL 复核通过后即生效（不须复核的是提交后即生效） */
export type ParamEffectiveMode = 'AT_TIME' | 'ON_APPROVAL'

/** 变更记录的范围。ALL 全部，TO_REVIEW 待我复核，MINE 我提交的 */
export type ParamChangeScope = 'ALL' | 'TO_REVIEW' | 'MINE'

/** 一种可复核的变更类型 */
export interface ParamChangeType {
  /** 变更类型编码 */
  paramType: string
  /** 名称 */
  name: string
  kind: ParamKind
  /** 当前登录的人能不能提交这类变更（类型里至少有一个对象他能提交） */
  canSubmit: boolean
  /** 当前登录的人能不能复核这类变更（类型里至少有一个对象他能复核） */
  canReview: boolean
}

/** CHOICE 类型的一个选项 */
export interface ParamOption {
  /** 选项的取值 */
  value: string
  /** 显示的文字 */
  label: string
}

/** 一个对象在途的变更（待复核或待生效） */
export interface ParamInFlight {
  /** 变更标识 */
  changeId: string
  /** 申请编号 */
  changeNo: string
  status: ParamChangeStatus
  /** 变更后的取值原文 */
  afterValue: string
  /** 变更后的取值，显示用 */
  afterLabel: string
  /** 生效时间。复核通过后即生效的变更在复核之前没有 */
  effectiveAt?: string
  /** 是不是当前登录的人提交的。是的话页面上禁用复核并说明原因 */
  submittedByMe: boolean
}

/** 一个键值型参数：定义和此刻生效的取值 */
export interface ParamItem {
  /** 参数编码 */
  code: string
  group: ParamGroup
  /** 分组的名称 */
  groupName: string
  /** 参数的名称 */
  name: string
  valueType: ParamValueType
  /** 此刻生效的取值原文 */
  value: string
  /** 此刻生效的取值，显示用（带单位，选项是选项的文字） */
  valueLabel: string
  /** 默认值原文 */
  defaultValue: string
  /** 单位 */
  unit?: string
  /** 取值范围的下限 */
  min?: string
  /** 取值范围的上限 */
  max?: string
  /** CHOICE 类型的选项 */
  options?: ParamOption[]
  /** 修改是否须双人复核 */
  reviewRequired: boolean
  /** 修改是否要在生效前公告并通知全部下游 */
  announceBeforeEffective: boolean
  effect: ParamEffect
  /** 默认值是不是业务方还没有确认的暂定值 */
  tentative: boolean
  /** 此刻用的是不是默认值（还没有生效过任何变更） */
  usingDefault: boolean
  /** 此刻生效的版本号；用默认值时是 0 */
  versionNo: number
  /** 此刻生效的版本从什么时候起生效；用默认值时没有 */
  effectiveFrom?: string
  /** 当前登录的人能不能提交这个参数的变更 */
  canSubmit: boolean
  inFlight?: ParamInFlight
}

export interface ParamList {
  /** 整套平台参数的版本号：各参数生效过的变更次数之和，每生效一条变更加一 */
  revision: number
  items: ParamItem[]
}

/** 一个对象此刻生效的内容 */
export interface ParamObject {
  /** 变更类型编码 */
  paramType: string
  /** 对象键 */
  objectKey: string
  /** 对象的名称 */
  objectName: string
  /** 此刻生效的版本号；从来没有生效过的是 0 */
  versionNo: number
  /** 此刻生效的内容原文；从来没有生效过、也没有默认值的没有 */
  value?: string
  /** 此刻生效的内容，显示用 */
  valueLabel?: string
  /** 从什么时候起生效 */
  effectiveFrom?: string
  inFlight?: ParamInFlight
}

/** 一个对象生效过的一个版本 */
export interface ParamVersion {
  /** 版本号，从 1 起 */
  versionNo: number
  /** 这一版的内容原文 */
  value: string
  /** 这一版的内容，显示用 */
  valueLabel: string
  status: ParamChangeStatus
  /** 实际生效的时刻 */
  effectiveFrom: string
  /** 被新版本取代的时刻；现行的版本没有 */
  supersededAt?: string
  /** 对应的变更标识 */
  changeId: string
  /** 对应的申请编号 */
  changeNo: string
}

/** 一条变更 */
export interface ParamChange {
  /** 变更标识 */
  changeId: string
  /** 申请编号，例如 CHG-20261123-01 */
  changeNo: string
  /** 变更类型编码 */
  paramType: string
  /** 变更类型的名称 */
  paramTypeName: string
  /** 对象键 */
  objectKey: string
  /** 对象的名称 */
  objectName: string
  status: ParamChangeStatus
  direction: ParamChangeDirection
  /** 变更前的内容，显示用；之前没有内容的没有 */
  beforeLabel?: string
  /** 变更后的内容，显示用 */
  afterLabel: string
  /** 变更原因 */
  reason: string
  effectiveMode: ParamEffectiveMode
  /** 生效时间。复核通过后即生效的变更在复核之前没有 */
  effectiveAt?: string
  /** 提前公告的天数；0 是不要求提前天数 */
  announceDays: number
  /** 这条变更是否须双人复核 */
  reviewRequired: boolean
  /** 生效后得到的版本号；没有生效过的没有 */
  versionNo?: number
  /** 提交人的姓名 */
  submitterName: string
  /** 提交时间 */
  submittedAt: string
  /** 是不是当前登录的人提交的 */
  submittedByMe: boolean
  /** 复核人的姓名 */
  reviewerName?: string
  /** 复核时间 */
  reviewedAt?: string
  /** 复核意见；驳回时必有 */
  reviewComment?: string
  /** 撤回或撤销的人的姓名 */
  withdrawnByName?: string
  /** 撤回或撤销的时间 */
  withdrawnAt?: string
  /** 生效前撤销的原因 */
  withdrawReason?: string
  /** 实际生效的时刻 */
  activatedAt?: string
  /** 被新版本取代的时刻 */
  supersededAt?: string
  /** 当前登录的人现在能不能复核（通过或驳回）这条变更。提交人自己一定是 false */
  canApprove: boolean
  /** 当前登录的人现在能不能撤回这条变更（只有提交人，并且还在待复核） */
  canWithdraw: boolean
  /** 当前登录的人现在能不能在生效前撤销这条变更 */
  canCancel: boolean
}

/** 一条变更的详情：在列表项的基础上带变更前后的内容原文 */
export interface ParamChangeDetail {
  change: ParamChange
  /** 变更前的内容原文；之前没有内容的没有 */
  beforeValue?: string
  /** 变更后的内容原文 */
  afterValue: string
}

export interface ParamChangePage {
  items: ParamChange[]
  /** 取下一页用的游标；没有下一页时没有 */
  nextCursor?: string
}

export interface ParamSubmitRequest {
  /** 变更类型编码 */
  paramType: string
  /** 对象键。平台参数是参数编码 */
  objectKey: string
  /** 变更后的内容原文 */
  value: string
  /** 变更原因 */
  reason: string
  effectiveMode: ParamEffectiveMode
  /** 生效时间。生效方式是 AT_TIME 时必填，必须晚于现在；ON_APPROVAL 时不填 */
  effectiveAt?: string
  /** 提前公告的天数；不填是 0。放宽披露的变更有最少天数的要求，生效时间不能早于现在加这么多天 */
  announceDays?: number
}

export interface ParamApproveRequest {
  /** 复核意见，可以不填 */
  comment?: string
}

export interface ParamRejectRequest {
  /** 驳回的意见 */
  comment: string
}

export interface ParamCancelRequest {
  /** 撤销的原因 */
  reason: string
}

/**
 * 下游企业的板块状态（PRD 04 的 SM-04）。ONBOARDING 入驻中，NORMAL 正常，PAUSED 已暂停，
 * EXITING 退出冷静期，EXITED 已退出
 */
export type EnterpriseSectorStatus = 'ONBOARDING' | 'NORMAL' | 'PAUSED' | 'EXITING' | 'EXITED'

/**
 * 入驻来源。MILL_REFERRAL 厂家带动，AGENT_REFERRAL 一级代理带动，PLATFORM_INVITE 平台运营邀请，
 * SELF_REGISTERED 自主注册
 */
export type EnterpriseSource = 'MILL_REFERRAL' | 'AGENT_REFERRAL' | 'PLATFORM_INVITE' | 'SELF_REGISTERED'

/**
 * 企业类型，由运营认定（PRD 05 第 1 节）。UNDETERMINED 尚未认定，MANUFACTURER 生产厂家，
 * AFFILIATED_TRADER 厂家关联贸易公司，TRADER 贸易企业
 */
export type EnterpriseType = 'UNDETERMINED' | 'MANUFACTURER' | 'AFFILIATED_TRADER' | 'TRADER'

/** 企业在本板块的身份。UPSTREAM 上游，DOWNSTREAM 下游。一家企业可以两种都有 */
export type EnterpriseIdentity = 'UPSTREAM' | 'DOWNSTREAM'

/** 是谁暂停的。ENTERPRISE 企业管理员，OPERATOR 运营 */
export type EnterpriseStatusActor = 'ENTERPRISE' | 'OPERATOR'

/** 企业已生效归并到的购买主体（关联集团） */
export interface EnterpriseGroupRef {
  buyerId: string
  /** 购买主体的名称，取本部企业的名称 */
  name: string
}

export interface EnterpriseListItem {
  enterpriseId: string
  /** 企业名称，取自货袋子的企业认证 */
  name: string
  sectorStatus: EnterpriseSectorStatus
  /** 最近一次板块状态变化的时间 */
  statusChangedAt: string
  /** 入驻时间 */
  joinedAt: string
  source?: EnterpriseSource
  enterpriseType: EnterpriseType
  /** 有哪几种身份 */
  identities: EnterpriseIdentity[]
  group?: EnterpriseGroupRef
}

export interface EnterpriseListPage {
  items: EnterpriseListItem[]
  /** 还有下一页时有值，下一次原样传回；没有下一页时不返回 */
  nextCursor?: string
}

/** 企业没结束的集团归并关系（待复核或已生效） */
export interface EnterpriseAffiliation {
  /** 归并关系的标识 */
  memberId: string
  buyerId: string
  buyerName: string
  role: BuyerMemberRole
  basis: BuyerAffiliationBasis
  status: BuyerMemberStatus
  /** 登记时间 */
  registeredAt: string
}

export interface EnterpriseDetail {
  enterpriseId: string
  name: string
  /** 统一社会信用代码的掩码：只留前 4 位和后 4 位 */
  creditCodeMasked: string
  sectorStatus: EnterpriseSectorStatus
  /** 状态版本号，每变一次加 1 */
  statusVersion: number
  statusChangedAt: string
  /** 这个状态下开放接口收不收这家企业的数据 */
  uploadAccepted: boolean
  pausedBy?: EnterpriseStatusActor
  /** 申请退出的时间，只在退出冷静期和已退出时有 */
  exitRequestedAt?: string
  /** 冷静期结束的时间，只在退出冷静期和已退出时有 */
  coolingOffEndsAt?: string
  joinedAt: string
  /** 货袋子企业认证通过的时间 */
  certifiedAt: string
  source?: EnterpriseSource
  enterpriseType: EnterpriseType
  identities: EnterpriseIdentity[]
  affiliation?: EnterpriseAffiliation
}

/** 购买主体的类型。SINGLE 单一企业，GROUP 关联集团 */
export type BuyerType = 'SINGLE' | 'GROUP'

/** 企业在购买主体里的角色。PRINCIPAL 集团本部，AFFILIATED_TRADER 关联贸易公司，AFFILIATED_MILL 关联生产企业 */
export type BuyerMemberRole = 'PRINCIPAL' | 'AFFILIATED_TRADER' | 'AFFILIATED_MILL'

/** 归并关系的状态。ACTIVE 已生效，PENDING_REVIEW 已登记、待另一人复核（还不算归并） */
export type BuyerMemberStatus = 'ACTIVE' | 'PENDING_REVIEW'

/**
 * 关联依据。EQUITY 工商登记的股权关系，SAME_CONTROLLER 同一实际控制人，
 * SELF_DECLARED 企业自行申报并提供证明，CONTRACT_CONTROL 协议控制
 */
export type BuyerAffiliationBasis = 'EQUITY' | 'SAME_CONTROLLER' | 'SELF_DECLARED' | 'CONTRACT_CONTROL'

export interface BuyerListItem {
  buyerId: string
  name: string
  buyerType: BuyerType
  /** 本部企业 */
  principalEnterpriseId: string
  /** 归并在这个购买主体下的企业数：本部加已生效的关联企业 */
  enterpriseCount: number
}

export interface BuyerListPage {
  items: BuyerListItem[]
  /** 还有下一页时有值，下一次原样传回；没有下一页时不返回 */
  nextCursor?: string
}

/** 购买主体下的一家企业。本部企业没有 memberId、basis、registeredAt */
export interface BuyerMember {
  enterpriseId: string
  name: string
  role: BuyerMemberRole
  status: BuyerMemberStatus
  identities: EnterpriseIdentity[]
  /** 归并关系的标识 */
  memberId?: string
  basis?: BuyerAffiliationBasis
  registeredAt?: string
}

export interface BuyerDetail {
  buyerId: string
  name: string
  buyerType: BuyerType
  principalEnterpriseId: string
  /** 本部加已生效的关联企业 */
  enterpriseCount: number
  /** 本部在最前，然后是已生效的关联企业，最后是待复核的 */
  members: BuyerMember[]
}

/** 计量类型。tonnage 按吨位，quantity 按数量。由主数据决定，不由上传方选择；吨位和数量分列，不互相换算 */
export type CategoryMeasureType = 'tonnage' | 'quantity'

/** 大类或品名的状态。enabled 启用，disabled 停用 */
export type CategoryStatus = 'enabled' | 'disabled'

/** 型材的第二维度用哪一种。kg 公斤段，neg_tolerance 负差段。一个品名只用一种 */
export type CategoryDim2Type = 'kg' | 'neg_tolerance'

/** 公斤数的口径。per_meter 每米重量，per_piece 单支重量 */
export type CategoryKgBasis = 'per_meter' | 'per_piece'

/** 维度的取值是哪一类。discrete 离散，continuous 连续 */
export type CategoryDimValueKind = 'discrete' | 'continuous'

/** 兼容性规则的判定。legal 合法组合，illegal 不合法组合 */
export type CategoryCompatVerdict = 'legal' | 'illegal'

/**
 * 不符合时怎么处理。none 不处理（合法组合），fail_row 该行校验失败、进入失败明细，
 * to_mapping_queue 规格解析结果置空、进入待映射队列
 */
export type CategoryCompatHandling = 'none' | 'fail_row' | 'to_mapping_queue'

/** 一个标准品名 */
export interface CategoryProduct {
  productId: string
  /** 标准品名；归口项固定叫“其他品名” */
  name: string
  /** 是不是这个大类的“其他品名”归口。归口项只参与大类级的聚合，不开放下钻 */
  longTail: boolean
  /** 归属的统计维度模板的编码 */
  templateCode: string
  templateName: string
  measureType: CategoryMeasureType
  /** 标准数量单位；按吨位计量的品名和归口项没有，是 null */
  quantityUnit: string | null
  /** 标准化深度：1 大类，2 品名，3 材质，4 规格段，5 单规格。归口项固定是 1 */
  depth: number
  /** 型材的第二维度；不是型材模板的品名，或者还没有配置时是 null（没有配置的只披露到规格） */
  dim2Type: CategoryDim2Type | null
  /** 第二维度是公斤段时的公斤数口径；别的情况是 null */
  kgBasis: CategoryKgBasis | null
  status: CategoryStatus
}

/** 一个大类和它的品名 */
export interface Category {
  categoryId: string
  /** 大类的编码，大写字母、数字、下划线，建好以后不变 */
  categoryCode: string
  name: string
  /** 是不是钢材。非钢材按产品门类各自是一个大类 */
  steel: boolean
  measureType: CategoryMeasureType
  /** 在不在平台的受理范围内 */
  accepted: boolean
  status: CategoryStatus
  /** 当前标准化深度：启用的品名（不算归口项）里最低的那个；没有这样的品名时是 null */
  depth: number | null
  /** 目标深度 */
  targetDepth: number
  /** 这个大类的品名（不算归口项）用到的统计维度模板的编码 */
  templateCodes: string[]
  /** 品名，按排序号；归口项在最后 */
  products: CategoryProduct[]
  /** 映射率，百分数（0 到 100）。要等映射做出来以后才有，现在是 null */
  mappingRate: number | null
  /** 待映射积压。要等映射做出来以后才有，现在是 null */
  mappingBacklog: number | null
  /** “其他品名”占比，百分数（0 到 100）。要等映射做出来以后才有，现在是 null */
  otherShare: number | null
}

export interface CategoryTree {
  /** 全部大类，按排序号 */
  categories: Category[]
}

/** 模板里的一个统计维度 */
export interface CategoryTemplateDim {
  /** 在模板里排第几，从 1 起 */
  seq: number
  /** 维度的编码，在一个模板里不重复 */
  dimCode: string
  name: string
  valueKind: CategoryDimValueKind
  /** 单位；没有单位的是 null */
  unit: string | null
  /** 下游上传时用的字段名 */
  apiField: string
  /** 是不是必备维度 */
  required: boolean
  /** 说明；没有时是 null */
  note: string | null
}

/** 一个统计维度模板 */
export interface CategoryTemplate {
  templateCode: string
  name: string
  /** 这个模板能用于哪些计量类型 */
  measureTypes: CategoryMeasureType[]
  /** 模板的维度，按顺序 */
  dims: CategoryTemplateDim[]
}

export interface CategoryTemplateList {
  templates: CategoryTemplate[]
}

/** 一个可以换算的上传单位 */
export interface CategoryUnitConversion {
  /** 上传时的单位写法 */
  uploadUnit: string
  /** 1 个上传单位等于多少个标准数量单位 */
  factor: number
}

/** 一条品名与材质的兼容性规则 */
export interface CategoryCompatRule {
  ruleId: string
  /** 材质的标准牌号 */
  materialCode: string
  /** 规格取值范围的说明；不限规格时是 null */
  specRange: string | null
  verdict: CategoryCompatVerdict
  handling: CategoryCompatHandling
}

/** 一个品名的详情 */
export interface CategoryProductDetail {
  product: CategoryProduct
  categoryId: string
  categoryCode: string
  categoryName: string
  steel: boolean
  /** 所属的大类在不在受理范围内 */
  accepted: boolean
  template: CategoryTemplate
  /** 可换算的上传单位；按吨位计量的品名是空的。上传单位和标准单位不同、又不在这里的，拒收 */
  unitConversions: CategoryUnitConversion[]
  /** 品名与材质的兼容性规则，按牌号排序 */
  compatRules: CategoryCompatRule[]
}

/** 变更的是什么。category 大类，product 品名 */
export type CategoryChangeObject = 'category' | 'product'

/**
 * 做了什么。create 新增，update 修改，enable 启用，disable 停用，move 品名移到别的大类，
 * accept 纳入受理范围，unaccept 移出受理范围，compat 保存兼容性规则
 */
export type CategoryChangeAction = 'create' | 'update' | 'enable' | 'disable' | 'move' | 'accept' | 'unaccept' | 'compat'

/** 变更日志的一条 */
export interface CategoryChangeLog {
  logId: string
  /** 生效的时间 */
  occurredAt: string
  /** 提交这次变更的人的姓名 */
  operatorName: string
  objectType: CategoryChangeObject
  /** 大类标识或品名标识 */
  objectId: string
  objectName: string
  action: CategoryChangeAction
  /** 变更内容 */
  content: string
  /** 影响评估；没有时是 null */
  impact: string | null
  /** 变更单号；没有时是 null */
  changeRef: string | null
}

/** 变更日志的一页，从新到旧 */
export interface CategoryChangeLogPage {
  items: CategoryChangeLog[]
  /** 取下一页用的游标；没有下一页时是 null */
  nextCursor: string | null
}

/**
 * 运营对一家下游企业的板块状态能做的操作。PAUSE 暂停板块服务（正常变成已暂停），
 * RESUME 恢复为正常（运营暂停的才能由运营恢复），
 * COMPLETE_EXIT 办理退出（企业已申请退出、冷静期已满，办结为已退出）
 */
export type EnterpriseOpsStatusAction = 'PAUSE' | 'RESUME' | 'COMPLETE_EXIT'

/**
 * 板块状态的一次转换（PRD 04 的 SM-04）。ADMIT 准入通过，FIRST_VALID_REPORT 首次有效报送，PAUSE 暂停，RESUME 恢复，
 * REQUEST_EXIT 申请退出，WITHDRAW_EXIT 冷静期内撤回，COMPLETE_EXIT 退出完成，READMIT 重新入驻
 */
export type EnterpriseOpsStatusTransition = 'ADMIT' | 'FIRST_VALID_REPORT' | 'PAUSE' | 'RESUME' | 'REQUEST_EXIT' | 'WITHDRAW_EXIT' | 'COMPLETE_EXIT' | 'READMIT'

/** 这次状态变化是谁操作的。ENTERPRISE 企业管理员，OPERATOR 运营，SYSTEM 系统自动（首次有效报送、冷静期结束等） */
export type EnterpriseOpsStatusChangeActor = 'ENTERPRISE' | 'OPERATOR' | 'SYSTEM'

/** 关联企业在购买主体里是什么。AFFILIATED_TRADER 关联贸易公司，AFFILIATED_MILL 关联生产企业 */
export type EnterpriseOpsAffiliateRole = 'AFFILIATED_TRADER' | 'AFFILIATED_MILL'

/** 关联关系的状态。PENDING_REVIEW 已登记、待另一人复核，ACTIVE 已生效，REJECTED 复核不通过，REMOVED 已解除或已撤回 */
export type EnterpriseOpsAffiliationStatus = 'PENDING_REVIEW' | 'ACTIVE' | 'REJECTED' | 'REMOVED'

/** 一家下游企业现在的板块状态，和运营现在能做的操作 */
export interface EnterpriseOpsStatus {
  sectorStatus: EnterpriseSectorStatus
  /** 状态版本号，每变一次加 1 */
  statusVersion: number
  statusChangedAt: string
  pausedBy?: EnterpriseStatusActor
  /** 申请退出的时间，只在退出冷静期和已退出时有 */
  exitRequestedAt?: string
  /** 冷静期结束的时间，只在退出冷静期和已退出时有 */
  coolingOffEndsAt?: string
  /** 运营现在能做的操作，页面按它决定按钮能不能点。提交时服务端还会再判断一遍 */
  availableActions: EnterpriseOpsStatusAction[]
  /** “运营暂停板块服务”有没有启用。没启用时 availableActions 里不会有 PAUSE */
  operatorPauseEnabled: boolean
}

/** 一家下游企业的限流配额：现在的取值、平台默认值、运营能填的范围 */
export interface EnterpriseOpsQuota {
  /** 每分钟调用上限（次），现在生效的值 */
  ratePerMinute: number
  /** 单批最大行数，现在生效的值 */
  batchMaxRows: number
  /** 每分钟调用上限是不是运营单独定的；不是就是跟随平台默认值 */
  rateCustomized: boolean
  /** 单批最大行数是不是运营单独定的；不是就是跟随平台默认值 */
  batchCustomized: boolean
  /** 平台默认的每分钟调用上限（参数中心“限流：每秒次数”乘 60） */
  defaultRatePerMinute: number
  /** 平台默认的单批最大行数（参数中心“单次批量上限：行数”） */
  defaultBatchMaxRows: number
  minRatePerMinute: number
  maxRatePerMinute: number
  minBatchMaxRows: number
  maxBatchMaxRows: number
  /** 配额的版本号：从来没有调整过是 0，每调整一次加 1 */
  quotaVersion: number
  /** 最近一次调整的时间；从来没有调整过的没有 */
  updatedAt?: string
}

/** 一条关联关系（集团归并关系）：一家关联企业登记在一个购买主体下 */
export interface EnterpriseOpsAffiliation {
  /** 关联关系的标识 */
  memberId: string
  buyerId: string
  buyerName: string
  /** 被登记为关联企业的那家企业 */
  enterpriseId: string
  enterpriseName: string
  role: EnterpriseOpsAffiliateRole
  basis: BuyerAffiliationBasis
  status: EnterpriseOpsAffiliationStatus
  /** 登记时写的说明 */
  note?: string
  /** 登记时间 */
  registeredAt: string
  /** 是不是现在登录的这个人登记的。是的话他不能复核，只能撤回 */
  registeredBySelf: boolean
  /** 复核时间；还没有复核的没有 */
  reviewedAt?: string
  /** 解除或撤回的时间；没有解除的没有 */
  endedAt?: string
  /** 解除或复核不通过的依据 */
  endReason?: string
}

export interface EnterpriseOpsPanel {
  enterpriseId: string
  name: string
  status: EnterpriseOpsStatus
  quota: EnterpriseOpsQuota
  affiliation?: EnterpriseOpsAffiliation
}

/** 板块状态的一次变化 */
export interface EnterpriseOpsStatusChange {
  /** 变化以后的状态版本号 */
  statusVersion: number
  transition: EnterpriseOpsStatusTransition
  fromStatus?: EnterpriseSectorStatus
  toStatus: EnterpriseSectorStatus
  actor: EnterpriseOpsStatusChangeActor
  /** 操作的那个人的用户标识；系统自动的没有 */
  actorUserId?: string
  /** 运营写的依据；企业管理员和系统的没有 */
  reason?: string
  occurredAt: string
}

export interface EnterpriseOpsStatusChangePage {
  items: EnterpriseOpsStatusChange[]
  /** 还有下一页时有，取下一页时原样传回 */
  nextCursor?: string
}

export interface EnterpriseOpsStatusRequest {
  /** 依据，必须写。记入审计和这家企业的状态变更记录 */
  reason: string
}

export interface EnterpriseOpsQuotaRequest {
  /** 每分钟调用上限（次） */
  ratePerMinute: number
  /** 单批最大行数 */
  batchMaxRows: number
  /** 调整原因，必须写。记入审计 */
  reason: string
}

export interface EnterpriseOpsAffiliationRequest {
  /** 它所属集团（厂家）本部企业的全称，要和企业档案上的名称完全一样 */
  groupEnterpriseName: string
  basis: BuyerAffiliationBasis
  /** 说明 */
  note?: string
}

export interface EnterpriseOpsAffiliateRequest {
  /** 关联企业的营业执照全称，要和企业档案上的名称完全一样 */
  enterpriseName: string
  /** 关联企业的统一社会信用代码，18 位 */
  creditCode: string
  relation: EnterpriseOpsAffiliateRole
  basis: BuyerAffiliationBasis
  /** 说明 */
  note?: string
}

export interface EnterpriseOpsAffiliationRejectRequest {
  /** 复核不通过的依据，必须写 */
  reason: string
}

export interface EnterpriseOpsAffiliationRemoveRequest {
  /** 解除的依据。解除已生效的关系必须写；撤回待复核的登记可以不写 */
  reason?: string
}

/**
 * 下游准入申请的状态（PRD 04 的 SM-03）。PENDING 待审核，RETURNED 退回补充，APPROVED 已通过，
 * INTENT 登记意向（经营大类全部不在受理范围内，暂不接入），DEFERRED 暂缓（企业类型还没有纳入）
 */
export type AdmissionStatus = 'PENDING' | 'RETURNED' | 'APPROVED' | 'INTENT' | 'DEFERRED'

/**
 * 企业申报的企业类型（AUTH-14）。TRADER 贸易、经销企业，PROCESSOR 加工企业，END_USER 终端用户。
 * 本版只纳入贸易、经销企业
 */
export type AdmissionBusinessForm = 'TRADER' | 'PROCESSOR' | 'END_USER'

/** 审核结论。APPROVE 通过，RETURN 退回补充，REGISTER_INTENT 登记意向，DEFER 暂缓 */
export type AdmissionConclusion = 'APPROVE' | 'RETURN' | 'REGISTER_INTENT' | 'DEFER'

/**
 * 退回补充时要企业补充的内容。CERTIFICATION 货袋子企业认证，AGREEMENT 签署《数据授权协议》，
 * CATEGORY_NOTE 经营大类的说明，OTHER 其他（写在说明里）
 */
export type AdmissionSupplementItem = 'CERTIFICATION' | 'AGREEMENT' | 'CATEGORY_NOTE' | 'OTHER'

/** 协议的种类。DATA_AUTHORIZATION 数据授权协议 */
export type AdmissionAgreementType = 'DATA_AUTHORIZATION'

/**
 * 入驻引导的步骤（DN-04）。REFERRAL_CONFIRM 确认带动关系（经厂家邀请入驻的才有），CERTIFICATION 企业认证，
 * AGREEMENT 签署《数据授权协议》，UPLOAD_SETTINGS 粒度与价格设置，APP_KEY 创建应用与密钥，SANDBOX 沙箱联调，
 * UPLOAD_RULES 设置上传条件规则，MAPPING 物料与仓库映射，FIRST_UPLOAD 首次上传
 */
export type AdmissionOnboardingStepCode = 'REFERRAL_CONFIRM' | 'CERTIFICATION' | 'AGREEMENT' | 'UPLOAD_SETTINGS' | 'APP_KEY' | 'SANDBOX' | 'UPLOAD_RULES' | 'MAPPING' | 'FIRST_UPLOAD'

/** 一个入驻步骤的状态。TODO 未开始，DOING 进行中，DONE 已完成 */
export type AdmissionOnboardingStepStatus = 'TODO' | 'DOING' | 'DONE'

/** 申请里申报的一个经营大类，加上它现在在不在受理范围内 */
export interface AdmissionCategory {
  /** 大类编码 */
  categoryCode: string
  /** 大类名称；品类里已经没有这个编码时就是编码本身 */
  name: string
  /** 是不是钢材 */
  steel: boolean
  /** 现在在不在受理范围内（MD-16） */
  accepted: boolean
  /** 是不是主营大类 */
  main: boolean
}

/** 一条协议签署记录（在线确认） */
export interface AdmissionAgreementSigning {
  signingId: string
  agreementType: AdmissionAgreementType
  /** 确认的是哪个版本 */
  agreementVersion: string
  /** 确认人的姓名 */
  signerName: string
  /** 确认的时间，服务端记的 */
  signedAt: string
  /** 确认的是不是现行版本 */
  current: boolean
}

export interface AdmissionOnboardingStep {
  stepCode: AdmissionOnboardingStepCode
  /** 步骤的名称。只经营非钢材的企业“粒度与价格设置”一步显示为“粒度设置” */
  title: string
  status: AdmissionOnboardingStepStatus
  /** 是不是技术步骤（可以交给接口对接员办） */
  technical: boolean
  startedAt?: string
  completedAt?: string
}

/**
 * 企业在货袋子的企业认证状态。NOT_SUBMITTED 没有提交认证，IN_REVIEW 审核中，CERTIFIED 已认证，
 * INVALIDATED 已失效，UNKNOWN 查不到（货袋子没有这家企业，或者认证服务没有接入）
 */
export type AdmissionCertificationStatus = 'NOT_SUBMITTED' | 'IN_REVIEW' | 'CERTIFIED' | 'INVALIDATED' | 'UNKNOWN'

/**
 * 现在不能通过的原因。NO_ACCEPTED_CATEGORY 申报的经营大类都不在受理范围内，FORM_NOT_ADMITTED 企业类型没有纳入，
 * NOT_CERTIFIED 企业认证没有通过，AGREEMENT_NOT_CONFIRMED 没有确认现行的《数据授权协议》
 */
export type AdmissionApproveBlocker = 'NO_ACCEPTED_CATEGORY' | 'FORM_NOT_ADMITTED' | 'NOT_CERTIFIED' | 'AGREEMENT_NOT_CONFIRMED'

export interface AdmissionListItem {
  applicationId: string
  enterpriseId: string
  /** 提交申请时企业在货袋子认证的名称 */
  enterpriseName: string
  status: AdmissionStatus
  businessForm: AdmissionBusinessForm
  /** 是不是只经营非钢材（申报的大类里没有钢材） */
  nonSteelOnly: boolean
  /** 最近一次提交申报的经营大类，主营的在最前 */
  categories: AdmissionCategory[]
  /** 所在地的行政区划代码 */
  regionCode?: string
  /** 规模档（钢材，按年销量）的档位编码 */
  steelScaleTier?: string
  /** 规模档（非钢材，按年销售额）的档位编码 */
  nonSteelScaleTier?: string
  source: EnterpriseSource
  /** 最近一次提交时企业认证是不是已通过。现在的状态看详情 */
  certifiedAtSubmit: boolean
  /** 是不是已经确认了现行的《数据授权协议》 */
  agreementConfirmed: boolean
  /** 最近一次提交的时间 */
  submittedAt: string
  /** 一共提交了几次 */
  submitCount: number
  /** 提交申请的人的姓名（意向登记页签的联系人） */
  contactName?: string
  /** 最近一次审核的时间 */
  reviewedAt?: string
  /** 登记意向以后最近一次通知“可以接入”的时间 */
  scopeNoticedAt?: string
}

export interface AdmissionListPage {
  items: AdmissionListItem[]
  /** 还有下一页时有值，下一次原样传回；没有下一页时不返回 */
  nextCursor?: string
}

export interface AdmissionDetail {
  applicationId: string
  enterpriseId: string
  enterpriseName: string
  status: AdmissionStatus
  businessForm: AdmissionBusinessForm
  nonSteelOnly: boolean
  /** 最近一次提交申报的经营大类，主营的在最前 */
  categories: AdmissionCategory[]
  regionCode?: string
  steelScaleTier?: string
  nonSteelScaleTier?: string
  source: EnterpriseSource
  certificationStatus: AdmissionCertificationStatus
  /** 认证通过的时间 */
  certifiedAt?: string
  /** 是不是已经确认了现行的《数据授权协议》 */
  agreementConfirmed: boolean
  submittedAt: string
  firstSubmittedAt: string
  submitCount: number
  /** 提交申请的人的姓名 */
  contactName: string
  conclusion?: AdmissionConclusion
  /** 最近一次退回补充时要补充的内容 */
  supplementItems?: AdmissionSupplementItem[]
  /** 最近一次审核写的说明 */
  reviewNote?: string
  reviewedAt?: string
  scopeNoticedAt?: string
  /** 现在能下的结论；申请不在待审核时是空的 */
  allowedConclusions: AdmissionConclusion[]
  /** 现在不能通过的原因；可以通过或者申请不在待审核时是空的 */
  approveBlockers: AdmissionApproveBlocker[]
  /** 协议签署记录，新的在前 */
  signings: AdmissionAgreementSigning[]
}

export interface AdmissionReviewRequest {
  conclusion: AdmissionConclusion
  /** 退回补充时必填，至少一项；别的结论不用 */
  supplementItems?: AdmissionSupplementItem[]
  /** 审核说明，可以不写；会留审计 */
  note?: string
}

export interface AdmissionReopenRequest {
  /** 依据（业务方确定纳入的结论） */
  reason: string
}

export interface AdmissionScopeNoticeRequest {
  /** 刚纳入受理范围的经营大类编码，1 到 50 个 */
  categoryCodes: string[]
}

export interface AdmissionScopeNotice {
  /** 这一次通知了多少家企业 */
  noticedCount: number
}

/** 一家企业的入驻进度和协议签署记录 */
export interface AdmissionOnboarding {
  admissionStatus?: AdmissionStatus
  /** 是不是只经营非钢材；还没有提交过申请时是 false */
  nonSteelOnly: boolean
  /** 已完成几步 */
  doneCount: number
  /** 一共几步 */
  totalCount: number
  /** 按引导的先后排 */
  steps: AdmissionOnboardingStep[]
  /** 协议签署记录，新的在前 */
  signings: AdmissionAgreementSigning[]
}

/**
 * 厂家资格的状态（PRD 04 的 SM-01）。NONE 未申请，PENDING_FIRST 待初审，SUPPLEMENT 待补充，PENDING_SECOND 待复核，
 * REJECTED 已驳回，APPROVED 已通过，SUSPENDED 已暂停，EXPIRED 已到期，REVOKED 已撤销
 */
export type QualificationStatus = 'NONE' | 'PENDING_FIRST' | 'SUPPLEMENT' | 'PENDING_SECOND' | 'REJECTED' | 'APPROVED' | 'SUSPENDED' | 'EXPIRED' | 'REVOKED'

/**
 * 一份申请（首次申请或到期复核）的状态。PENDING_FIRST 待初审，SUPPLEMENT 待补充，PENDING_SECOND 待复核，
 * APPROVED 已通过，REJECTED 已驳回
 */
export type QualificationApplicationStatus = 'PENDING_FIRST' | 'SUPPLEMENT' | 'PENDING_SECOND' | 'APPROVED' | 'REJECTED'

/** 申请的种类。FIRST 首次申请（含驳回、撤销后重新申请），RENEWAL 到期复核 */
export type QualificationApplicationType = 'FIRST' | 'RENEWAL'

/** 一个申报的大类的审核结论。REGISTER 登记，NOT_REGISTER 不登记 */
export type QualificationCategoryDecision = 'REGISTER' | 'NOT_REGISTER'

/** 一份证明材料核对的结论。MATCHED 相符，UNMATCHED 不符 */
export type QualificationMaterialVerdict = 'MATCHED' | 'UNMATCHED'

/**
 * 品牌归属证明的种类。TRADEMARK_CERTIFICATE 商标注册证，TRADEMARK_LICENSE 商标授权文件，
 * QUALITY_CERTIFICATE 质量证明书或合格证样本
 */
export type QualificationBrandProofType = 'TRADEMARK_CERTIFICATE' | 'TRADEMARK_LICENSE' | 'QUALITY_CERTIFICATE'

/**
 * 材料清单的一项适用于哪些大类。ALL 全部品类（一份申请交一份），STEEL_EACH 钢材各大类（每个申报的钢材大类各交一份），
 * NON_STEEL_EACH 非钢材各大类
 */
export type QualificationMaterialScope = 'ALL' | 'STEEL_EACH' | 'NON_STEEL_EACH'

/** 材料清单的一项要不要交。REQUIRED 必传，ANY_OF_GROUP 同组任选其一 */
export type QualificationMaterialRequirement = 'REQUIRED' | 'ANY_OF_GROUP'

/**
 * 审核与变更记录是哪一步。SUBMIT 提交，FIRST_REVIEW 初审，SECOND_REVIEW 复核，RENEWAL_START 发起到期复核，SUSPEND 暂停，
 * RESUME 恢复，EXPIRE 到期，REVOKE_PROPOSE 提出撤销，REVOKE_DECLINE 不同意撤销，REVOKE 撤销
 */
export type QualificationRecordStep = 'SUBMIT' | 'FIRST_REVIEW' | 'SECOND_REVIEW' | 'RENEWAL_START' | 'SUSPEND' | 'RESUME' | 'EXPIRE' | 'REVOKE_PROPOSE' | 'REVOKE_DECLINE' | 'REVOKE'

/** 审核的结论。PASS 通过，REJECT 驳回，SUPPLEMENT 要求补充，RETURN 退回初审（只有复核能用） */
export type QualificationReviewResult = 'PASS' | 'REJECT' | 'SUPPLEMENT' | 'RETURN'

/** 这一步是谁做的。ENTERPRISE_ADMIN 企业管理员，OPERATOR 运营，SCHEDULER 调度任务 */
export type QualificationActor = 'ENTERPRISE_ADMIN' | 'OPERATOR' | 'SCHEDULER'

/**
 * 暂停、撤销的原因。MATERIAL_EXPIRED 材料过期，PRODUCTION_STOPPED 已停产，FALSE_DECLARATION 申报不实，
 * SCOPE_CHANGED 经营范围变更不再生产，OTHER 其他
 */
export type QualificationSuspendReason = 'MATERIAL_EXPIRED' | 'PRODUCTION_STOPPED' | 'FALSE_DECLARATION' | 'SCOPE_CHANGED' | 'OTHER'

/**
 * 初审的四项审核内容。CAPACITY 是否有自己的生产能力，IN_SCOPE 资格品类是否在受理范围内，BRAND_OWNED 品牌是否归其所有，
 * AFFILIATES_CHECKED 集团关联企业是否已核对
 */
export type QualificationReviewCheck = 'CAPACITY' | 'IN_SCOPE' | 'BRAND_OWNED' | 'AFFILIATES_CHECKED'

/**
 * “到期复核与资格状态”看哪一部分。EXPIRING 已通过、快到期的（最早到期的在前），GRANTED 取得过资格的全部，SUSPENDED 已暂停的，
 * EXPIRED 已到期的，REVOKED 已撤销的
 */
export type QualificationListScope = 'EXPIRING' | 'GRANTED' | 'SUSPENDED' | 'EXPIRED' | 'REVOKED'

/** 企业在货袋子的认证状态。NOT_SUBMITTED 未提交，IN_REVIEW 审核中，CERTIFIED 已认证，INVALIDATED 已失效 */
export type QualificationCertificationStatus = 'NOT_SUBMITTED' | 'IN_REVIEW' | 'CERTIFIED' | 'INVALIDATED'

/** 一个品名 */
export interface QualificationProduct {
  /** 品名标识 */
  productId: string
  /** 品名；品类树里已经没有时就是标识本身 */
  name: string
  /** 现在是不是启用 */
  enabled: boolean
}

/** 可以申报的一个资格大类和它下面可以选的自产品名 */
export interface QualificationCategoryOption {
  /** 大类编码 */
  categoryCode: string
  /** 大类名称 */
  name: string
  /** 是不是钢材 */
  steel: boolean
  /** 现在在不在受理范围内 */
  accepted: boolean
  /** 这个大类下的品名 */
  products: QualificationProduct[]
}

/** 材料清单的一项（按资格品类配置的证明材料） */
export interface QualificationMaterialItem {
  /** 清单项标识 */
  itemId: string
  scope: QualificationMaterialScope
  /** 材料名称 */
  name: string
  /** 审核要点；没有写是空串 */
  checkPoint: string
  requirement: QualificationMaterialRequirement
  /** “同组任选其一”的组名；同一个适用范围里组名相同的项交一份就行 */
  groupName?: string
  /** 是不是启用 */
  enabled: boolean
  /** 排列的先后 */
  sortNo: number
  /** 行版本；修改时带回来，别人改过了就拒绝 */
  rowVersion: number
}

/** 登记着的一个资格大类 */
export interface QualificationRegisteredCategory {
  /** 大类编码 */
  categoryCode: string
  /** 大类名称；品类树里已经没有这个编码时就是编码本身 */
  name: string
  /** 是不是钢材 */
  steel: boolean
  /** 核实的自产品名 */
  products: QualificationProduct[]
  /** 从哪天起有效 */
  validFrom: string
  /** 有效期至 */
  validTo: string
}

/** 申请里申报的一个资格大类和审核的结论 */
export interface QualificationDeclaredCategory {
  /** 大类编码 */
  categoryCode: string
  /** 大类名称；品类树里已经没有这个编码时就是编码本身 */
  name: string
  /** 是不是钢材 */
  steel: boolean
  /** 现在在不在受理范围内 */
  accepted: boolean
  /** 申报的自产品名 */
  declaredProducts: QualificationProduct[]
  decision?: QualificationCategoryDecision
  /** 初审核实的自产品名；还没有初审时是空的 */
  verifiedProducts: QualificationProduct[]
}

/** 申报的一个自有品牌 */
export interface QualificationBrand {
  /** 品牌行标识 */
  brandId: string
  /** 品牌名称 */
  name: string
  /** 适用的资格大类的编码 */
  categoryCodes: string[]
  proofType: QualificationBrandProofType
  /** 品牌的别名、简称 */
  aliases: string[]
  /** 初审的结论：关联（true）还是不关联（false）；还没有初审时没有 */
  linkDecision?: boolean
  /** 现在是不是登记在这家厂家名下 */
  registered: boolean
  /** 这个品牌名已经登记在别的厂家名下时，那家厂家的名称 */
  clashWith?: string
}

/** 申请里的一份证明材料 */
export interface QualificationApplicationMaterial {
  /** 材料标识 */
  materialId: string
  /** 文件名 */
  fileName: string
  /** 文件类型 */
  contentType: string
  /** 大小，字节 */
  sizeBytes: number
  /** 上传的时间 */
  uploadedAt: string
  /** 对应材料清单的哪一项 */
  itemId: string
  /** 分大类的清单项对应哪个申报的大类 */
  categoryCode?: string
  verdict?: QualificationMaterialVerdict
}

/** 一项审核内容的结论 */
export interface QualificationCheckResult {
  check: QualificationReviewCheck
  /** 满足不满足 */
  satisfied: boolean
}

/** 一份资格申请（首次申请或到期复核）连同最近一次提交申报的内容 */
export interface QualificationApplication {
  /** 申请标识 */
  applicationId: string
  /** 申请编号 */
  applicationNo: string
  /** 所属资格的标识 */
  qualificationId: string
  /** 企业标识 */
  enterpriseId: string
  /** 企业名称 */
  enterpriseName: string
  type: QualificationApplicationType
  status: QualificationApplicationStatus
  /** 申报的大类里有没有钢材 */
  hasSteel: boolean
  /** 申报的大类里有没有非钢材 */
  hasNonSteel: boolean
  /** 这是第几次提交（补充以后重新提交加一） */
  submitSeq: number
  /** 最近一次提交的人 */
  submittedByName: string
  /** 第一次提交的时间 */
  firstSubmittedAt: string
  /** 最近一次提交的时间 */
  submittedAt: string
  /** 最近一次提交申报的资格大类 */
  categories: QualificationDeclaredCategory[]
  /** 最近一次提交申报的自有品牌 */
  brands: QualificationBrand[]
  /** 最近一次提交的证明材料；列表里不带，是空的 */
  materials: QualificationApplicationMaterial[]
  /** 申报的集团关联企业名称 */
  affiliates: string[]
  /** 最近一次审核写的依据（驳回的理由、要补充的内容） */
  reviewNote?: string
  /** 初审拟定、复核通过时生效的有效期至 */
  grantedValidTo?: string
  /** 有了结论（通过、驳回）的时间 */
  decidedAt?: string
  /** 初审人 */
  firstReviewerName?: string
  /** 初审的时间 */
  firstReviewedAt?: string
  /** 复核人 */
  secondReviewerName?: string
  /** 复核的时间 */
  secondReviewedAt?: string
  /** 初审时四项审核内容的结论；还没有初审时是空的 */
  checks: QualificationCheckResult[]
  /** 初审核对后登记的集团关联企业名称 */
  registeredAffiliates: string[]
}

/** 一条审核与变更记录 */
export interface QualificationRecord {
  /** 记录标识 */
  recordId: string
  /** 资格标识 */
  qualificationId: string
  /** 相关的申请 */
  applicationId?: string
  /** 企业标识 */
  enterpriseId: string
  /** 企业名称 */
  enterpriseName: string
  step: QualificationRecordStep
  /** 是不是到期复核里的一步 */
  renewal: boolean
  result?: QualificationReviewResult
  fromStatus: QualificationStatus
  toStatus: QualificationStatus
  actor: QualificationActor
  /** 操作人；调度任务做的没有 */
  operatorName?: string
  reasonCode?: QualificationSuspendReason
  /** 依据、理由 */
  basis?: string
  /** 时间 */
  createdAt: string
}

/** 已经提出、还没有人确认的撤销 */
export interface QualificationRevokeProposal {
  /** 提出的人 */
  proposedByName: string
  /** 提出的时间 */
  proposedAt: string
  reason: QualificationSuspendReason
  /** 依据 */
  basis: string
}

/** 一份厂家资格 */
export interface Qualification {
  /** 资格标识 */
  qualificationId: string
  /** 企业标识 */
  enterpriseId: string
  /** 企业名称 */
  enterpriseName: string
  status: QualificationStatus
  /** 登记的资格大类里有没有钢材 */
  hasSteel: boolean
  /** 登记的资格大类里有没有非钢材 */
  hasNonSteel: boolean
  /** 资格从哪天起有效 */
  validFrom?: string
  /** 有效期至 */
  validTo?: string
  /** 离有效期至还有几天，过了是负数 */
  remainingDays?: number
  reasonCode?: QualificationSuspendReason
  /** 现在这个状态的说明 */
  statusNote?: string
  /** 登记的集团关联企业名称 */
  affiliates: string[]
  /** 状态最近一次变化的时间 */
  statusChangedAt: string
  revokeProposal?: QualificationRevokeProposal
  /** 现在登记着的资格大类 */
  categories: QualificationRegisteredCategory[]
}

/** 申请列表里的一行 */
export interface QualificationApplicationListItem {
  application: QualificationApplication
  /** 系统提示，一条一句话 */
  hints: string[]
}

/** 申请列表的一页 */
export interface QualificationApplicationPage {
  items: QualificationApplicationListItem[]
  /** 取下一页用；没有下一页时没有 */
  nextCursor?: string
}

/** 一份申请的详情（审核弹窗） */
export interface QualificationApplicationDetail {
  application: QualificationApplication
  qualification: Qualification
  /** 材料清单的全部项（停用的也在） */
  items: QualificationMaterialItem[]
  /** 申报的、登记的大类和各自全部的品名，核实自产品名时用 */
  options: QualificationCategoryOption[]
  /** 系统提示，一条一句话 */
  hints: string[]
  certificationStatus?: QualificationCertificationStatus
  /** 这份资格的审核与变更记录，新的在前 */
  records: QualificationRecord[]
}

/** “到期复核与资格状态”里的一行 */
export interface QualificationListItem {
  qualification: Qualification
  /** 还没有结论的到期复核的申请标识 */
  openRenewalId?: string
  openRenewalStatus?: QualificationApplicationStatus
  /** 复核信号，一条一句话 */
  signals: string[]
}

/** 资格列表的一页 */
export interface QualificationPage {
  items: QualificationListItem[]
  /** 取下一页用；没有下一页时没有 */
  nextCursor?: string
}

/** 一份资格的详情 */
export interface QualificationDetail {
  qualification: Qualification
  /** 现在登记的品牌 */
  brands: QualificationBrand[]
  application?: QualificationApplication
  /** 审核与变更记录，新的在前 */
  records: QualificationRecord[]
}

/** 审核与变更记录的一页 */
export interface QualificationRecordPage {
  items: QualificationRecord[]
  /** 取下一页用；没有下一页时没有 */
  nextCursor?: string
}

/** 看一份证明材料用的临时地址 */
export interface QualificationMaterialLink {
  /** 下载地址，带访问凭据，过期作废 */
  url: string
  /** 什么时候过期 */
  expireAt: string
}

/** 页面顶上的指标卡 */
export interface QualificationOverview {
  /** 待初审的申请数 */
  pendingFirst: number
  /** 待初审里最早的一份是什么时候提交的 */
  oldestPendingFirst?: string
  /** 待复核的申请数 */
  pendingSecond: number
  /** 已通过、有效期至在提醒期以内的资格数 */
  expiringSoon: number
  /** 提醒期是到期前几天 */
  expiringWindowDays: number
  /** 还没有结论的到期复核数 */
  renewalInProgress: number
  /** 已通过的资格里只有钢材大类的 */
  grantedSteelOnly: number
  /** 只有非钢材大类的 */
  grantedNonSteelOnly: number
  /** 两类都有的 */
  grantedBoth: number
  /** 通过率、平均在审时长看最近多少天提交的申请 */
  recentDays: number
  /** 这些天里通过的份数 */
  recentPassed: number
  /** 这些天里驳回的份数 */
  recentRejected: number
  /** 这些天里有了结论的申请平均在审多少小时 */
  averageReviewHours?: number
  /** 申请太多、只按最近的一部分算的 */
  recentTruncated: boolean
}

/** 一个资格品类（或者一行小计）的统计 */
export interface QualificationCategoryStat {
  /** 大类编码；小计没有 */
  categoryCode?: string
  /** 大类名称；小计是“钢材小计”“非钢材小计” */
  name: string
  /** 是不是钢材 */
  steel: boolean
  /** 申请量 */
  applied: number
  /** 通过 */
  passed: number
  /** 驳回 */
  rejected: number
  /** 在审（待初审、待补充、待复核） */
  inReview: number
  /** 有了结论的申请平均在审多少小时 */
  averageReviewHours?: number
  /** 现在资格有效、登记了这个大类的厂家数 */
  qualifiedMills: number
}

/** 按资格品类的统计。一份申请申报多个品类的，在每个品类各计一次；小计按申请份数去重 */
export interface QualificationStats {
  /** 看最近多少天提交的申请 */
  days: number
  categories: QualificationCategoryStat[]
  steelTotal: QualificationCategoryStat
  nonSteelTotal: QualificationCategoryStat
  /** 申请或资格太多、只按一部分算的 */
  truncated: boolean
}

/** 材料清单的全部项 */
export interface QualificationMaterialItemList {
  items: QualificationMaterialItem[]
}

/** 新增或修改材料清单的一项 */
export interface QualificationMaterialItemRequest {
  scope: QualificationMaterialScope
  /** 材料名称 */
  name: string
  /** 审核要点 */
  checkPoint?: string
  requirement: QualificationMaterialRequirement
  /** “同组任选其一”的组名 */
  groupName?: string
  /** 是不是启用；不给是启用 */
  enabled?: boolean
  /** 排列的先后；不给排在最后 */
  sortNo?: number
  /** 修改时必须带上读到的行版本；新增不用 */
  rowVersion?: number
}

/** 一份材料核对的结论 */
export interface QualificationMaterialCheck {
  /** 材料标识 */
  materialId: string
  verdict: QualificationMaterialVerdict
}

/** 一个申报的大类的结论 */
export interface QualificationCategoryConclusion {
  /** 大类编码 */
  categoryCode: string
  decision: QualificationCategoryDecision
  /** 核实的自产品名的标识；结论是登记时要给 */
  productIds?: string[]
}

/** 一个申报的品牌关联不关联 */
export interface QualificationBrandLink {
  /** 品牌行标识 */
  brandId: string
  /** 关联（true）还是不关联（false） */
  link: boolean
}

/** 初审。结论是通过（转复核）时各项都要给全；驳回、要求补充时只有依据必填 */
export interface QualificationFirstReviewRequest {
  result: QualificationReviewResult
  /** 依据，三种结论都要写，空的报 3761。驳回写理由，要求补充写要补什么 */
  basis?: string
  /** 四项审核内容各自满足不满足 */
  checks?: QualificationCheckResult[]
  /** 证明材料逐项核对的结论 */
  materials?: QualificationMaterialCheck[]
  /** 逐个申报的大类的结论 */
  categories?: QualificationCategoryConclusion[]
  /** 每个申报的品牌关联不关联 */
  brands?: QualificationBrandLink[]
  /** 核对后登记的集团关联企业名称 */
  affiliates?: string[]
  /** 有效期至；结论是通过时要给 */
  validTo?: string
}

/** 复核。复核人不能是初审人 */
export interface QualificationSecondReviewRequest {
  result: QualificationReviewResult
  /** 依据，三种结论都要写，空的报 3761 */
  basis?: string
}

/** 暂停、提出撤销 */
export interface QualificationSuspendRequest {
  reason: QualificationSuspendReason
  /** 依据 */
  basis: string
}

/** 恢复 */
export interface QualificationResumeRequest {
  /** 依据 */
  basis: string
}

/** 确认或者不同意撤销。做决定的人不能是提出的人 */
export interface QualificationRevokeDecisionRequest {
  /** 确认撤销（true）还是不同意（false） */
  confirm: boolean
  /** 依据；不同意时必填 */
  basis?: string
}

/**
 * 取当前会话。GET /api/biz/session
 *
 * 返回当前登录的人在当前所在端的会话。会话只用来决定页面上显示什么（菜单、按钮、水印、拦截页），
 * 不是权限的依据：权限和数据范围由服务端按登录态判断。
 */
export function getSession(options?: ApiCallOptions): Promise<Session> {
  return request<Session>('/biz/session', { ...options, method: 'GET', operationId: 'getSession' })
}

/**
 * 显式切换身份。POST /api/biz/session/switch-portal
 *
 * 同时有上游和下游身份的企业，切换须显式操作（AUTH-02）。切换以后，这个登录态后续的请求都按新的身份处理。
 * 只能切到这个账号已有的身份，否则报 1102。
 */
export function switchPortal(body: SwitchPortalRequest, options?: ApiCallOptions): Promise<Session> {
  return request<Session>('/biz/session/switch-portal', { ...options, method: 'POST', operationId: 'switchPortal', body })
}

/** listRegions 的参数 */
export interface ListRegionsParams {
  /** 上级的行政区划代码，取它的直接下级 */
  parentCode?: string
  /** 名称里包含的字，或者代码的开头几位 */
  keyword?: string
  /** 最细到哪一级：1 省级，2 地级，3 县级。只在按关键字查找和取全部时起作用 */
  maxLevel?: number
}

/**
 * 行政区划列表。GET /api/biz/admin/regions
 *
 * 行政区划字典（国家标准行政区划代码，省、市、区县），给页面的地区树和级联选择用。返回的是平铺的列表，按代码升序。
 * 三种用法：给了 parentCode，返回它的直接下级；给了 keyword，按名称包含或代码开头查找，最多返回 200 条；
 * 两个都没给，返回省级和地级的全部（maxLevel 给 1 时只有省级），县级要按上级去取。
 * 停用的代码（撤并后停用，不删除）也在里面，由 status 区分。
 */
export function listRegions(params: ListRegionsParams = {}, options?: ApiCallOptions): Promise<RegionList> {
  return request<RegionList>('/biz/admin/regions', { ...options, method: 'GET', operationId: 'listRegions', query: { parentCode: params.parentCode, keyword: params.keyword, maxLevel: params.maxLevel } })
}

/** getRegion 的参数 */
export interface GetRegionParams {
  regionCode: string
}

/**
 * 行政区划详情。GET /api/biz/admin/regions/{regionCode}
 *
 * 一个行政区划代码的详情：层级、上级、状态、这个地区里的标准仓库数、对上游披露到不到这一级。
 * “在该地区有仓库的企业数”要等企业的仓库映射做出来以后才有，现在是 null。
 */
export function getRegion(params: GetRegionParams, options?: ApiCallOptions): Promise<RegionDetail> {
  return request<RegionDetail>(`/biz/admin/regions/${encodeURIComponent(String(params.regionCode))}`, { ...options, method: 'GET', operationId: 'getRegion', pathParams: { regionCode: String(params.regionCode) } })
}

/**
 * 行政区划概况。GET /api/biz/admin/region-summary
 *
 * 页面指标卡用：省级、地级、县级各有多少个启用的代码，字典现在是哪个版本、来源是什么。
 * verified 为 false 表示字典还只是没有对照官方文件核对过的初始数据。
 */
export function getRegionSummary(options?: ApiCallOptions): Promise<RegionSummary> {
  return request<RegionSummary>('/biz/admin/region-summary', { ...options, method: 'GET', operationId: 'getRegionSummary' })
}

/**
 * 同步行政区划：比对。POST /api/biz/admin/region-sync/preview
 *
 * 拿一份官方的行政区划清单和字典比对，列出差异（新增、更名、改了上级、停用、重新启用），不改任何数据。
 * 清单由操作的人从官方文件整理成请求体里的样子；代码是不变的，名称和上级以清单为准。
 * full 为 true 表示清单是完整的：清单里出现了某个上级时，字典里它下面启用而清单里没有的下级会被停用（不删除）；
 * 省级代码不会因为清单里没有而停用，只能写在 retired 里明确停用。停用一个代码时，它下面启用的下级要一并停用或者改到别的上级。
 * 返回的 baseSyncId 要在“生效”时原样带上。
 */
export function previewRegionSync(body: RegionSyncRequest, options?: ApiCallOptions): Promise<RegionSyncDiff> {
  return request<RegionSyncDiff>('/biz/admin/region-sync/preview', { ...options, method: 'POST', operationId: 'previewRegionSync', body })
}

/**
 * 同步行政区划：生效。POST /api/biz/admin/region-sync/apply
 *
 * 把比对出来的差异写进字典，并记一个同步批次。请求体和“比对”时一样，另外必须带上比对时返回的 baseSyncId：
 * 比对以后字典被别人更新过的，报 3609，要重新比对。没有任何差异时报 3610，不生成批次。
 * 代码只增不删：清单里没有的代码只停用；有标准仓库的地区被停用以后，仓库仍然指着原来的代码。
 */
export function applyRegionSync(body: RegionSyncRequest, options?: ApiCallOptions): Promise<RegionSyncBatch> {
  return request<RegionSyncBatch>('/biz/admin/region-sync/apply', { ...options, method: 'POST', operationId: 'applyRegionSync', body })
}

/** listRegionSyncs 的参数 */
export interface ListRegionSyncsParams {
  /** 上一页返回的 nextCursor，取下一页时原样传回；不传是第一页 */
  cursor?: string
  /** 每页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 区划变更记录：同步批次。GET /api/biz/admin/region-syncs
 *
 * 历次行政区划同步的批次，从新到旧。第一批是初始数据。
 */
export function listRegionSyncs(params: ListRegionSyncsParams = {}, options?: ApiCallOptions): Promise<RegionSyncBatchPage> {
  return request<RegionSyncBatchPage>('/biz/admin/region-syncs', { ...options, method: 'GET', operationId: 'listRegionSyncs', query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/** listRegionSyncChanges 的参数 */
export interface ListRegionSyncChangesParams {
  syncId: string
  /** 上一页返回的 nextCursor，取下一页时原样传回；不传是第一页 */
  cursor?: string
  /** 每页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 区划变更记录：一个批次里的逐条变化。GET /api/biz/admin/region-syncs/{syncId}/changes
 *
 * 一个同步批次里每个代码的变化（撤并、更名等），按代码升序。停用的代码带着它并入了哪个代码（知道的话）。
 * 初始数据那一批没有逐条的记录。
 */
export function listRegionSyncChanges(params: ListRegionSyncChangesParams, options?: ApiCallOptions): Promise<RegionSyncChangePage> {
  return request<RegionSyncChangePage>(`/biz/admin/region-syncs/${encodeURIComponent(String(params.syncId))}/changes`, { ...options, method: 'GET', operationId: 'listRegionSyncChanges', pathParams: { syncId: String(params.syncId) }, query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/** listRegionChangeLogs 的参数 */
export interface ListRegionChangeLogsParams {
  /** 上一页返回的 nextCursor，取下一页时原样传回；不传是第一页 */
  cursor?: string
  /** 每页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 地区与标准仓库的变更日志。GET /api/biz/admin/region-change-logs
 *
 * 行政区划同步和标准仓库的新增、修改、启用、停用、合并，从新到旧。
 */
export function listRegionChangeLogs(params: ListRegionChangeLogsParams = {}, options?: ApiCallOptions): Promise<RegionChangeLogPage> {
  return request<RegionChangeLogPage>('/biz/admin/region-change-logs', { ...options, method: 'GET', operationId: 'listRegionChangeLogs', query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/**
 * 标准仓库概况。GET /api/biz/admin/warehouse-summary
 *
 * 页面指标卡用：标准仓库和别名的个数。仓库映射率、待确认的仓库映射数要等企业的仓库映射做出来以后才有，现在是 null。
 */
export function getWarehouseSummary(options?: ApiCallOptions): Promise<WarehouseSummary> {
  return request<WarehouseSummary>('/biz/admin/warehouse-summary', { ...options, method: 'GET', operationId: 'getWarehouseSummary' })
}

/** listWarehouses 的参数 */
export interface ListWarehousesParams {
  /** 只看这个地区里的仓库，可以是省级、地级、县级代码 */
  regionCode?: string
  /** 仓库名称或别名里包含的字，或者仓库编码的开头几位 */
  keyword?: string
  /** 只看这个状态的；不传是启用和停用的，不含已合并的 */
  status?: WarehouseStatus
  /** 只看疑似重复的 */
  suspectedOnly?: boolean
  /** 上一页返回的 nextCursor，取下一页时原样传回；不传是第一页 */
  cursor?: string
  /** 每页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 标准仓库列表。GET /api/biz/admin/warehouses
 *
 * 平台级的标准仓库，按仓库编码升序。可以按地区、关键字、状态筛选。
 * 关键字匹配到的仓库太多时只取前一部分（keywordTruncated 为 true），要把关键字写得更具体或者加上地区。
 */
export function listWarehouses(params: ListWarehousesParams = {}, options?: ApiCallOptions): Promise<WarehousePage> {
  return request<WarehousePage>('/biz/admin/warehouses', { ...options, method: 'GET', operationId: 'listWarehouses', query: { regionCode: params.regionCode, keyword: params.keyword, status: params.status, suspectedOnly: params.suspectedOnly, cursor: params.cursor, pageSize: params.pageSize } })
}

/**
 * 新增标准仓库。POST /api/biz/admin/warehouses
 *
 * 新增一个标准仓库，保存即生效并留痕。所在地区至少选到地级，定下来以后不能改（会改变历史数据的地区口径）。
 * 同一个地级市里，标准名称和别名不能和已有的重复（比较时忽略全角半角、空白和大小写）。
 * 地址和同市另一个启用的仓库基本一样时仍然能建，但会标成疑似重复。
 */
export function createWarehouse(body: WarehouseCreateRequest, options?: ApiCallOptions): Promise<Warehouse> {
  return request<Warehouse>('/biz/admin/warehouses', { ...options, method: 'POST', operationId: 'createWarehouse', body })
}

/** getWarehouse 的参数 */
export interface GetWarehouseParams {
  warehouseId: string
}

/**
 * 标准仓库详情。GET /api/biz/admin/warehouses/{warehouseId}
 *
 * 一个标准仓库的详情，已合并的也查得到。
 */
export function getWarehouse(params: GetWarehouseParams, options?: ApiCallOptions): Promise<Warehouse> {
  return request<Warehouse>(`/biz/admin/warehouses/${encodeURIComponent(String(params.warehouseId))}`, { ...options, method: 'GET', operationId: 'getWarehouse', pathParams: { warehouseId: String(params.warehouseId) } })
}

/** updateWarehouse 的参数 */
export interface UpdateWarehouseParams {
  warehouseId: string
}

/**
 * 修改标准仓库。POST /api/biz/admin/warehouses/{warehouseId}
 *
 * 修改名称、地址、别名、状态（启用或停用），保存即生效并留痕。所在地区不能改。
 * aliases 是修改以后的全部别名：不在里面的别名会被去掉。改了名称的，原来的名称自动留作别名。
 * 停用以后不再作为自动匹配的候选，也不能作为合并的目标；名称和别名仍然占着，可以重新启用。
 * 已合并的仓库不能再改。
 */
export function updateWarehouse(params: UpdateWarehouseParams, body: WarehouseUpdateRequest, options?: ApiCallOptions): Promise<Warehouse> {
  return request<Warehouse>(`/biz/admin/warehouses/${encodeURIComponent(String(params.warehouseId))}`, { ...options, method: 'POST', operationId: 'updateWarehouse', pathParams: { warehouseId: String(params.warehouseId) }, body })
}

/** previewWarehouseMerge 的参数 */
export interface PreviewWarehouseMergeParams {
  warehouseId: string
  /** 合并到哪个标准仓库 */
  targetId: string
}

/**
 * 合并标准仓库：影响评估。GET /api/biz/admin/warehouses/{warehouseId}/merge-preview
 *
 * 把路径里的仓库合并到 targetId 指的仓库之前，先看影响：要迁移多少个名称和别名。
 * 受影响的企业数、企业侧映射条数、历史数据量要等企业的仓库映射和数据接收做出来以后才有，现在是 null。
 * 不能合并的（不是同一个地级市、目标不是启用的、合并到自己、已经合并过）在这里就报错。
 */
export function previewWarehouseMerge(params: PreviewWarehouseMergeParams, options?: ApiCallOptions): Promise<WarehouseMergePreview> {
  return request<WarehouseMergePreview>(`/biz/admin/warehouses/${encodeURIComponent(String(params.warehouseId))}/merge-preview`, { ...options, method: 'GET', operationId: 'previewWarehouseMerge', pathParams: { warehouseId: String(params.warehouseId) }, query: { targetId: params.targetId } })
}

/** mergeWarehouse 的参数 */
export interface MergeWarehouseParams {
  warehouseId: string
}

/**
 * 合并标准仓库。POST /api/biz/admin/warehouses/{warehouseId}/merge
 *
 * 把路径里的仓库合并到 targetId 指的仓库：被合并仓库的名称和别名全部迁到目标仓库的别名里，被合并的仓库变成“已合并”。
 * 只允许同一个地级市里的仓库合并，目标必须是启用的。留痕，不能撤销。返回合并以后的目标仓库。
 */
export function mergeWarehouse(params: MergeWarehouseParams, body: WarehouseMergeRequest, options?: ApiCallOptions): Promise<Warehouse> {
  return request<Warehouse>(`/biz/admin/warehouses/${encodeURIComponent(String(params.warehouseId))}/merge`, { ...options, method: 'POST', operationId: 'mergeWarehouse', pathParams: { warehouseId: String(params.warehouseId) }, body })
}

/**
 * 通知事件和它们的模板、通道设置。GET /api/biz/admin/notify/events
 *
 * 平台运营后台配置通知模板用（OP-12）。返回 PRD 08 第 8 节的全部通知事件，以及每个事件在每个能配的通道上现在的设置。
 * 事件有哪些、发给哪些角色、有哪些变量是固定的，后台只能改站内信的标题和正文，以及短信、邮件、微信的开关和
 * 货袋子那边报备的模板编码。只有运营和超级管理员能用。
 */
export function listNotifyEvents(options?: ApiCallOptions): Promise<NotifyEventList> {
  return request<NotifyEventList>('/biz/admin/notify/events', { ...options, method: 'GET', operationId: 'listNotifyEvents' })
}

/** saveNotifyTemplate 的参数 */
export interface SaveNotifyTemplateParams {
  /** 通知事件编码，取自 listNotifyEvents */
  eventCode: string
  /** 通道，INBOX、SMS、EMAIL、WECHAT 之一 */
  channel: string
}

/**
 * 保存一个通知事件在一个通道上的模板和开关。PUT /api/biz/admin/notify/events/{eventCode}/channels/{channel}
 *
 * 站内信：只能改标题和正文，不能关。短信、邮件、微信：只能改开关和通道一侧的模板编码，打开时必须填编码。
 * 模板里只能用这个事件登记了的变量（写成 {变量名}），不能写数量、价格、金额。
 * 要带上页面上看到的版本号，别人先改过时报 3505。修改记入审计日志。
 */
export function saveNotifyTemplate(params: SaveNotifyTemplateParams, body: NotifySaveTemplateRequest, options?: ApiCallOptions): Promise<NotifyChannelSetting> {
  return request<NotifyChannelSetting>(`/biz/admin/notify/events/${encodeURIComponent(String(params.eventCode))}/channels/${encodeURIComponent(String(params.channel))}`, { ...options, method: 'PUT', operationId: 'saveNotifyTemplate', pathParams: { eventCode: String(params.eventCode), channel: String(params.channel) }, body })
}

/** resetNotifyTemplate 的参数 */
export interface ResetNotifyTemplateParams {
  /** 通知事件编码，取自 listNotifyEvents */
  eventCode: string
  /** 通道，INBOX、SMS、EMAIL、WECHAT 之一 */
  channel: string
}

/**
 * 把一个通知事件在一个通道上的设置恢复成默认。POST /api/biz/admin/notify/events/{eventCode}/channels/{channel}/reset
 *
 * 恢复以后版本号回到 0。本来就没有改过的，什么都不做。记入审计日志。
 */
export function resetNotifyTemplate(params: ResetNotifyTemplateParams, body: NotifyResetTemplateRequest, options?: ApiCallOptions): Promise<NotifyChannelSetting> {
  return request<NotifyChannelSetting>(`/biz/admin/notify/events/${encodeURIComponent(String(params.eventCode))}/channels/${encodeURIComponent(String(params.channel))}/reset`, { ...options, method: 'POST', operationId: 'resetNotifyTemplate', pathParams: { eventCode: String(params.eventCode), channel: String(params.channel) }, body })
}

/** listNotifyInbox 的参数 */
export interface ListNotifyInboxParams {
  /** 上一页返回的 nextCursor；第一页不传 */
  cursor?: string
  /** 一页多少条，1 到 100，默认 20 */
  limit?: number
  /** 只要未读的，默认 false */
  unreadOnly?: boolean
}

/**
 * 我的站内信。GET /api/biz/notify/inbox
 *
 * 当前登录的人在当前所在端收到的站内信，新的在前。只看得到自己的：是谁、哪家企业、在哪一端都从登录态来，
 * 请求里没有这些参数。只返回最近一段时间的（默认 90 天）。翻页用上一页返回的游标。
 */
export function listNotifyInbox(params: ListNotifyInboxParams = {}, options?: ApiCallOptions): Promise<NotifyInboxPage> {
  return request<NotifyInboxPage>('/biz/notify/inbox', { ...options, method: 'GET', operationId: 'listNotifyInbox', query: { cursor: params.cursor, limit: params.limit, unreadOnly: params.unreadOnly } })
}

/**
 * 我有多少条未读的站内信。GET /api/biz/notify/inbox/unread-count
 *
 * 最多数到 999；实际更多时 more 为 true，页面显示成“999+”。
 */
export function getNotifyInboxUnreadCount(options?: ApiCallOptions): Promise<NotifyUnreadCount> {
  return request<NotifyUnreadCount>('/biz/notify/inbox/unread-count', { ...options, method: 'GET', operationId: 'getNotifyInboxUnreadCount' })
}

/**
 * 把几条站内信标成已读。POST /api/biz/notify/inbox/read
 *
 * 一次 1 到 100 条。不是自己的、已经读过的、不存在的消息不算数，也不报错。
 */
export function markNotifyInboxRead(body: NotifyMarkReadRequest, options?: ApiCallOptions): Promise<NotifyMarkReadResult> {
  return request<NotifyMarkReadResult>('/biz/notify/inbox/read', { ...options, method: 'POST', operationId: 'markNotifyInboxRead', body })
}

/**
 * 把我的站内信全部标成已读。POST /api/biz/notify/inbox/read-all
 *
 * 只标当前所在端的。一次最多标一万条，更多时再调一次。
 */
export function markAllNotifyInboxRead(options?: ApiCallOptions): Promise<NotifyMarkReadResult> {
  return request<NotifyMarkReadResult>('/biz/notify/inbox/read-all', { ...options, method: 'POST', operationId: 'markAllNotifyInboxRead' })
}

/**
 * 可复核的变更类型。GET /api/biz/param-change-types
 *
 * 参数中心登记了哪些“可复核的变更类型”（平台参数，以及带动奖励规则、商品价格、规模档这类整份规则），
 * 只返回当前登录的人有查看权限的那些，并说明他能不能提交、能不能复核。
 * 能不能只用来决定页面上显示什么，提交和复核时服务端按权限矩阵再判断。
 */
export function listParamChangeTypes(options?: ApiCallOptions): Promise<ParamChangeType[]> {
  return request<ParamChangeType[]>('/biz/param-change-types', { ...options, method: 'GET', operationId: 'listParamChangeTypes' })
}

/** listParams 的参数 */
export interface ListParamsParams {
  /** 只看某一组；不传是全部 */
  group?: ParamGroup
}

/**
 * 平台参数和此刻生效的取值。GET /api/biz/params
 *
 * PRD 08 第 7 节登记的键值型参数：定义（类型、取值范围、默认值、单位、是否须双人复核、改了以后什么时候生效）、
 * 此刻生效的取值和版本、有没有在途的变更。只返回当前登录的人有查看权限的参数。
 * 还没有生效过任何变更的参数，取值是默认值，版本号是 0。
 */
export function listParams(params: ListParamsParams = {}, options?: ApiCallOptions): Promise<ParamList> {
  return request<ParamList>('/biz/params', { ...options, method: 'GET', operationId: 'listParams', query: { group: params.group } })
}

/** getParamObject 的参数 */
export interface GetParamObjectParams {
  /** 变更类型编码，取自 listParamChangeTypes */
  paramType: string
  /** 对象键。平台参数是参数编码，规则型变更是那一类规则自己定的对象键 */
  objectKey: string
}

/**
 * 一个对象此刻生效的内容。GET /api/biz/param-objects/current
 *
 * 一个参数或一份规则此刻生效的版本和内容，以及有没有在途的变更。平台参数和规则型变更都能查。
 * 从来没有生效过的对象，版本号是 0，没有内容（平台参数给默认值）。
 */
export function getParamObject(params: GetParamObjectParams, options?: ApiCallOptions): Promise<ParamObject> {
  return request<ParamObject>('/biz/param-objects/current', { ...options, method: 'GET', operationId: 'getParamObject', query: { paramType: params.paramType, objectKey: params.objectKey } })
}

/** listParamVersions 的参数 */
export interface ListParamVersionsParams {
  /** 变更类型编码，取自 listParamChangeTypes */
  paramType: string
  /** 对象键。平台参数是参数编码，规则型变更是那一类规则自己定的对象键 */
  objectKey: string
}

/**
 * 一个对象的历史版本。GET /api/biz/param-objects/versions
 *
 * 一个参数或一份规则生效过的全部版本，新的在前。生效以后的版本不能改，只能出新版本（SM-26）。
 */
export function listParamVersions(params: ListParamVersionsParams, options?: ApiCallOptions): Promise<ParamVersion[]> {
  return request<ParamVersion[]>('/biz/param-objects/versions', { ...options, method: 'GET', operationId: 'listParamVersions', query: { paramType: params.paramType, objectKey: params.objectKey } })
}

/** listParamChanges 的参数 */
export interface ListParamChangesParams {
  /** 范围；不传是 ALL */
  scope?: ParamChangeScope
  /** 只看某一种变更类型 */
  paramType?: string
  /** 只看某一个对象；要和 paramType 一起传 */
  objectKey?: string
  /** 只看某一种状态 */
  status?: ParamChangeStatus
  /** 取下一页用的游标，上一页返回的 nextCursor 原样传回 */
  cursor?: string
  /** 一页多少条，1 至 100；不传是 20 */
  pageSize?: number
}

/**
 * 变更记录。GET /api/biz/param-changes
 *
 * 参数和规则的变更记录，新的在前，键集分页。只返回当前登录的人有查看权限的变更类型。
 * scope 取 TO_REVIEW 是“待我复核”：状态是待复核、我有复核权限、并且不是我提交的。
 */
export function listParamChanges(params: ListParamChangesParams = {}, options?: ApiCallOptions): Promise<ParamChangePage> {
  return request<ParamChangePage>('/biz/param-changes', { ...options, method: 'GET', operationId: 'listParamChanges', query: { scope: params.scope, paramType: params.paramType, objectKey: params.objectKey, status: params.status, cursor: params.cursor, pageSize: params.pageSize } })
}

/**
 * 提交变更。POST /api/biz/param-changes
 *
 * 提交一条变更，填写原因和生效时间（SM-26）。须双人复核的进入“待复核”，等另一个人复核；
 * 不须复核的直接进入“待生效”。同一个对象同时只能有一条在途的变更（待复核或待生效）。
 * 取值在服务端按参数的类型和取值范围检查；放宽披露的变更必须提前公告。
 */
export function submitParamChange(body: ParamSubmitRequest, options?: ApiCallOptions): Promise<ParamChangeDetail> {
  return request<ParamChangeDetail>('/biz/param-changes', { ...options, method: 'POST', operationId: 'submitParamChange', body })
}

/** getParamChange 的参数 */
export interface GetParamChangeParams {
  /** 变更标识 */
  changeId: string
}

/**
 * 一条变更的详情。GET /api/biz/param-changes/{changeId}
 *
 * 一条变更的全部内容，含变更前后的取值原文。
 */
export function getParamChange(params: GetParamChangeParams, options?: ApiCallOptions): Promise<ParamChangeDetail> {
  return request<ParamChangeDetail>(`/biz/param-changes/${encodeURIComponent(String(params.changeId))}`, { ...options, method: 'GET', operationId: 'getParamChange', pathParams: { changeId: String(params.changeId) } })
}

/** approveParamChange 的参数 */
export interface ApproveParamChangeParams {
  /** 变更标识 */
  changeId: string
}

/**
 * 复核通过。POST /api/biz/param-changes/{changeId}/approve
 *
 * 另一个人复核通过，变更进入“待生效”，到生效时间由系统生效（SM-26）。
 * 提交人不能复核自己提交的变更，换一个角色也不行（1530）。
 */
export function approveParamChange(params: ApproveParamChangeParams, body: ParamApproveRequest, options?: ApiCallOptions): Promise<ParamChangeDetail> {
  return request<ParamChangeDetail>(`/biz/param-changes/${encodeURIComponent(String(params.changeId))}/approve`, { ...options, method: 'POST', operationId: 'approveParamChange', pathParams: { changeId: String(params.changeId) }, body })
}

/** rejectParamChange 的参数 */
export interface RejectParamChangeParams {
  /** 变更标识 */
  changeId: string
}

/**
 * 复核驳回。POST /api/biz/param-changes/{changeId}/reject
 *
 * 另一个人复核驳回，必须填写意见。变更进入“已驳回”，不再变化；要改的重新提交一条。提交人不能驳回自己提交的变更（1530）。
 */
export function rejectParamChange(params: RejectParamChangeParams, body: ParamRejectRequest, options?: ApiCallOptions): Promise<ParamChangeDetail> {
  return request<ParamChangeDetail>(`/biz/param-changes/${encodeURIComponent(String(params.changeId))}/reject`, { ...options, method: 'POST', operationId: 'rejectParamChange', pathParams: { changeId: String(params.changeId) }, body })
}

/** withdrawParamChange 的参数 */
export interface WithdrawParamChangeParams {
  /** 变更标识 */
  changeId: string
}

/**
 * 提交人撤回。POST /api/biz/param-changes/{changeId}/withdraw
 *
 * 提交人在复核之前撤回自己提交的变更，变更进入“已撤回”。只有提交人本人能撤回。
 */
export function withdrawParamChange(params: WithdrawParamChangeParams, options?: ApiCallOptions): Promise<ParamChangeDetail> {
  return request<ParamChangeDetail>(`/biz/param-changes/${encodeURIComponent(String(params.changeId))}/withdraw`, { ...options, method: 'POST', operationId: 'withdrawParamChange', pathParams: { changeId: String(params.changeId) } })
}

/** cancelParamChange 的参数 */
export interface CancelParamChangeParams {
  /** 变更标识 */
  changeId: string
}

/**
 * 生效前撤销。POST /api/biz/param-changes/{changeId}/cancel
 *
 * 已经复核通过、还没有到生效时间的变更，在生效前撤销，必须填写原因。变更进入“已撤回”，现行的取值不变。
 * 提交人本人和对这类变更有复核权限的人可以撤销。已经生效的不能撤销，只能出新版本。
 */
export function cancelParamChange(params: CancelParamChangeParams, body: ParamCancelRequest, options?: ApiCallOptions): Promise<ParamChangeDetail> {
  return request<ParamChangeDetail>(`/biz/param-changes/${encodeURIComponent(String(params.changeId))}/cancel`, { ...options, method: 'POST', operationId: 'cancelParamChange', pathParams: { changeId: String(params.changeId) }, body })
}

/** listAdminEnterprises 的参数 */
export interface ListAdminEnterprisesParams {
  /** 全是数字时按企业标识精确找；否则按企业名称的开头找（不是“包含”） */
  keyword?: string
  /** 只看这个板块状态的 */
  status?: EnterpriseSectorStatus
  /** 只看这个入驻来源的 */
  source?: EnterpriseSource
  /** 上一页返回的 nextCursor，原样传回；第一页不传 */
  cursor?: string
  /** 一页多少家，不传是 20 */
  pageSize?: number
}

/**
 * 平台运营后台 · 下游企业列表。GET /api/biz/admin/enterprises
 *
 * 企业管理页（PG-O02）“下游企业”的列表，只有平台运营、超级管理员能看（PRD 01 第 3.4 节“企业管理、名录管理”）。
 * 只含企业资料、板块状态、入驻来源、关联集团，不含任何销量、库存、价格数值。
 * 没有关键字时按企业标识从大到小（新入驻的在前）；按名称找时按名称排。
 * 一页可能不满，甚至是空的：只要 nextCursor 有值就还有下一页（筛选是在取出候选以后做的，一次请求看的候选有上限）。
 * 换了筛选条件要从第一页重新取。
 */
export function listAdminEnterprises(params: ListAdminEnterprisesParams = {}, options?: ApiCallOptions): Promise<EnterpriseListPage> {
  return request<EnterpriseListPage>('/biz/admin/enterprises', { ...options, method: 'GET', operationId: 'listAdminEnterprises', query: { keyword: params.keyword, status: params.status, source: params.source, cursor: params.cursor, pageSize: params.pageSize } })
}

/** getAdminEnterprise 的参数 */
export interface GetAdminEnterpriseParams {
  /** 要看的企业 */
  enterpriseId: string
}

/**
 * 平台运营后台 · 下游企业详情。GET /api/biz/admin/enterprises/{enterpriseId}
 *
 * 企业管理页（PG-O02）下游企业详情的基础部分：企业资料、板块状态、集团归并。
 * 平台的人看一家企业的资料属于“动这家企业的数据”，每次查看留一条审计，被操作企业是这家企业。
 * 统一社会信用代码只给掩码。
 */
export function getAdminEnterprise(params: GetAdminEnterpriseParams, options?: ApiCallOptions): Promise<EnterpriseDetail> {
  return request<EnterpriseDetail>(`/biz/admin/enterprises/${encodeURIComponent(String(params.enterpriseId))}`, { ...options, method: 'GET', operationId: 'getAdminEnterprise', pathParams: { enterpriseId: String(params.enterpriseId) } })
}

/** listAdminBuyers 的参数 */
export interface ListAdminBuyersParams {
  /** 上一页返回的 nextCursor，原样传回；第一页不传 */
  cursor?: string
  /** 一页多少个，不传是 20 */
  pageSize?: number
}

/**
 * 平台运营后台 · 购买主体列表。GET /api/biz/admin/buyers
 *
 * 企业管理页（PG-O02）“上游厂家”的列表里和购买主体、集团归并有关的部分：有效的购买主体，新建的在前。
 * 同一集团的关联企业按同一购买主体归并，一个集团只算一家，被归并的企业不另列。
 * 只有平台运营、超级管理员能看。
 */
export function listAdminBuyers(params: ListAdminBuyersParams = {}, options?: ApiCallOptions): Promise<BuyerListPage> {
  return request<BuyerListPage>('/biz/admin/buyers', { ...options, method: 'GET', operationId: 'listAdminBuyers', query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/** getAdminBuyer 的参数 */
export interface GetAdminBuyerParams {
  /** 要看的购买主体 */
  buyerId: string
}

/**
 * 平台运营后台 · 购买主体详情。GET /api/biz/admin/buyers/{buyerId}
 *
 * 一个购买主体和它的集团归并关系：本部企业，已生效和待复核的关联企业。
 * 每次查看留一条审计，被操作企业是购买主体的本部企业。
 */
export function getAdminBuyer(params: GetAdminBuyerParams, options?: ApiCallOptions): Promise<BuyerDetail> {
  return request<BuyerDetail>(`/biz/admin/buyers/${encodeURIComponent(String(params.buyerId))}`, { ...options, method: 'GET', operationId: 'getAdminBuyer', pathParams: { buyerId: String(params.buyerId) } })
}

/**
 * 品类树：全部大类和品名。GET /api/biz/admin/categories
 *
 * 运营后台“全品类主数据工作台”用（PG-O07）。一次返回整棵品类树：全部大类，每个大类带它的品名，
 * 大类和品名都按排序号排好。每个大类里有一个“其他品名”归口（longTail 为 true），排在最后。
 * 停用的大类、品名和不在受理范围内的大类也在里面，由 status、accepted 区分。
 * 品类树只读：新增品名、改归属和计量、提升深度、维护受理范围这些改动都要走主数据变更流程
 * （提交、另一人复核、到生效日期生效），这里没有直接改的接口。
 * 映射率、待映射积压、“其他品名”占比要等映射做出来以后才有，现在是 null。
 */
export function listCategories(options?: ApiCallOptions): Promise<CategoryTree> {
  return request<CategoryTree>('/biz/admin/categories', { ...options, method: 'GET', operationId: 'listCategories' })
}

/** getCategoryProduct 的参数 */
export interface GetCategoryProductParams {
  productId: string
}

/**
 * 一个品名的归属、计量和兼容性规则。GET /api/biz/admin/category-products/{productId}
 *
 * 一个品名的详情：所属大类、统计维度模板和它的维度、计量类型、标准数量单位、可换算的上传单位、
 * 标准化深度、型材的第二维度、品名与材质的兼容性规则。
 */
export function getCategoryProduct(params: GetCategoryProductParams, options?: ApiCallOptions): Promise<CategoryProductDetail> {
  return request<CategoryProductDetail>(`/biz/admin/category-products/${encodeURIComponent(String(params.productId))}`, { ...options, method: 'GET', operationId: 'getCategoryProduct', pathParams: { productId: String(params.productId) } })
}

/**
 * 统计维度模板。GET /api/biz/admin/category-templates
 *
 * 五个统计维度模板，每个模板有哪些维度、顺序、是不是必填、下游上传时用哪个字段。
 * 每个品名归属其中一个模板。维度的取值表、分段、披露路径不在这里。
 */
export function listCategoryTemplates(options?: ApiCallOptions): Promise<CategoryTemplateList> {
  return request<CategoryTemplateList>('/biz/admin/category-templates', { ...options, method: 'GET', operationId: 'listCategoryTemplates' })
}

/** listCategoryChangeLogs 的参数 */
export interface ListCategoryChangeLogsParams {
  /** 上一页返回的 nextCursor，取下一页时原样传回；不传是第一页 */
  cursor?: string
  /** 每页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 品类树的变更日志。GET /api/biz/admin/category-change-logs
 *
 * 已经生效的品类树变更，从新到旧：大类和品名的新增、修改、启用、停用，品名移到别的大类，
 * 受理范围的调整，兼容性规则的保存。还在复核、还没到生效日期的变更不在这里。
 */
export function listCategoryChangeLogs(params: ListCategoryChangeLogsParams = {}, options?: ApiCallOptions): Promise<CategoryChangeLogPage> {
  return request<CategoryChangeLogPage>('/biz/admin/category-change-logs', { ...options, method: 'GET', operationId: 'listCategoryChangeLogs', query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/** getEnterpriseOpsPanel 的参数 */
export interface GetEnterpriseOpsPanelParams {
  /** 要看的企业 */
  enterpriseId: string
}

/**
 * 平台运营后台 · 下游企业的状态管理、限流配额和关联企业。GET /api/biz/admin/enterprises/{enterpriseId}/ops
 *
 * 企业管理页（PG-O02）下游企业详情里运营能操作的三块（T-M1-12）：状态管理（现在的板块状态、现在能做哪些操作）、
 * 限流配额（现在的取值、平台默认值、能填的范围）、关联企业维护（这家企业没结束的关联关系）。
 * 只有平台运营、超级管理员能看。每次查看留一条审计，被操作企业是这家企业。
 */
export function getEnterpriseOpsPanel(params: GetEnterpriseOpsPanelParams, options?: ApiCallOptions): Promise<EnterpriseOpsPanel> {
  return request<EnterpriseOpsPanel>(`/biz/admin/enterprises/${encodeURIComponent(String(params.enterpriseId))}/ops`, { ...options, method: 'GET', operationId: 'getEnterpriseOpsPanel', pathParams: { enterpriseId: String(params.enterpriseId) } })
}

/** listEnterpriseOpsStatusChanges 的参数 */
export interface ListEnterpriseOpsStatusChangesParams {
  /** 要看的企业 */
  enterpriseId: string
  /** 上一页返回的 nextCursor，原样传回；第一页不传 */
  cursor?: string
  /** 一页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 平台运营后台 · 下游企业的板块状态变更记录。GET /api/biz/admin/enterprises/{enterpriseId}/status-changes
 *
 * 一家下游企业板块状态的每一次变化，新的在前：从什么状态到什么状态、是谁发起的（企业管理员、运营、系统）、
 * 运营写的依据、时间。运营暂停、恢复、办理退出都看得出是运营操作的。
 */
export function listEnterpriseOpsStatusChanges(params: ListEnterpriseOpsStatusChangesParams, options?: ApiCallOptions): Promise<EnterpriseOpsStatusChangePage> {
  return request<EnterpriseOpsStatusChangePage>(`/biz/admin/enterprises/${encodeURIComponent(String(params.enterpriseId))}/status-changes`, { ...options, method: 'GET', operationId: 'listEnterpriseOpsStatusChanges', pathParams: { enterpriseId: String(params.enterpriseId) }, query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/** pauseEnterpriseOpsSector 的参数 */
export interface PauseEnterpriseOpsSectorParams {
  /** 被操作的企业 */
  enterpriseId: string
}

/**
 * 平台运营后台 · 暂停板块服务。POST /api/biz/admin/enterprises/{enterpriseId}/sector-status/pause
 *
 * 运营暂停一家“正常”的下游企业的板块服务（SM-04 的说明、PRD 09 第 6.4 节第 1 条）。必须写依据，留痕。
 * 暂停后的效果和企业自己暂停相同：接口拒收，订阅它的名额冻结，带动厂家看到“已暂停”。
 * 运营暂停的只能由运营恢复，企业管理员恢复不了。
 * 这个操作有开关，默认不启用（PRD：触发情形、复核和达标的算法定下来之前不建议启用）；没启用时报 3681。
 */
export function pauseEnterpriseOpsSector(params: PauseEnterpriseOpsSectorParams, body: EnterpriseOpsStatusRequest, options?: ApiCallOptions): Promise<EnterpriseOpsStatus> {
  return request<EnterpriseOpsStatus>(`/biz/admin/enterprises/${encodeURIComponent(String(params.enterpriseId))}/sector-status/pause`, { ...options, method: 'POST', operationId: 'pauseEnterpriseOpsSector', pathParams: { enterpriseId: String(params.enterpriseId) }, body })
}

/** resumeEnterpriseOpsSector 的参数 */
export interface ResumeEnterpriseOpsSectorParams {
  /** 被操作的企业 */
  enterpriseId: string
}

/**
 * 平台运营后台 · 恢复为正常。POST /api/biz/admin/enterprises/{enterpriseId}/sector-status/resume
 *
 * 运营把自己暂停的企业恢复为正常。必须写依据，留痕。企业管理员自己暂停的不能由运营恢复（3666）。
 * 不受“运营暂停”开关的影响：开关关掉以前暂停的企业照样能恢复。
 */
export function resumeEnterpriseOpsSector(params: ResumeEnterpriseOpsSectorParams, body: EnterpriseOpsStatusRequest, options?: ApiCallOptions): Promise<EnterpriseOpsStatus> {
  return request<EnterpriseOpsStatus>(`/biz/admin/enterprises/${encodeURIComponent(String(params.enterpriseId))}/sector-status/resume`, { ...options, method: 'POST', operationId: 'resumeEnterpriseOpsSector', pathParams: { enterpriseId: String(params.enterpriseId) }, body })
}

/** completeEnterpriseOpsExit 的参数 */
export interface CompleteEnterpriseOpsExitParams {
  /** 被操作的企业 */
  enterpriseId: string
}

/**
 * 平台运营后台 · 办理退出。POST /api/biz/admin/enterprises/{enterpriseId}/sector-status/complete-exit
 *
 * 给已经申请退出、冷静期已满的企业办结退出（原型：此操作需企业已完成退出流程）。必须写依据，留痕。
 * 效果和冷静期结束后系统自动办结相同：名额释放，带动厂家看到“已退出”。
 * 运营不能替没有申请退出的企业发起退出（3662），也不能在冷静期结束之前办结（3667）；
 * 办结以后不能撤回，企业要重新认证、签约、联调才能再进来。
 */
export function completeEnterpriseOpsExit(params: CompleteEnterpriseOpsExitParams, body: EnterpriseOpsStatusRequest, options?: ApiCallOptions): Promise<EnterpriseOpsStatus> {
  return request<EnterpriseOpsStatus>(`/biz/admin/enterprises/${encodeURIComponent(String(params.enterpriseId))}/sector-status/complete-exit`, { ...options, method: 'POST', operationId: 'completeEnterpriseOpsExit', pathParams: { enterpriseId: String(params.enterpriseId) }, body })
}

/** adjustEnterpriseOpsQuota 的参数 */
export interface AdjustEnterpriseOpsQuotaParams {
  /** 被操作的企业 */
  enterpriseId: string
}

/**
 * 平台运营后台 · 调整限流配额。PUT /api/biz/admin/enterprises/{enterpriseId}/ingest-quota
 *
 * 调整一家下游企业的限流配额（OP-03）：每分钟调用上限、单批最大行数。必须写调整原因，立即生效，留痕。
 * 填的值和平台默认值相同，就是让这一项跟随默认值（以后默认值变了它跟着变）。
 * 能填的范围见 getEnterpriseOpsPanel 返回的上下限。两项都和现在的一样时报 3684。
 */
export function adjustEnterpriseOpsQuota(params: AdjustEnterpriseOpsQuotaParams, body: EnterpriseOpsQuotaRequest, options?: ApiCallOptions): Promise<EnterpriseOpsQuota> {
  return request<EnterpriseOpsQuota>(`/biz/admin/enterprises/${encodeURIComponent(String(params.enterpriseId))}/ingest-quota`, { ...options, method: 'PUT', operationId: 'adjustEnterpriseOpsQuota', pathParams: { enterpriseId: String(params.enterpriseId) }, body })
}

/** registerEnterpriseOpsAffiliation 的参数 */
export interface RegisterEnterpriseOpsAffiliationParams {
  /** 被登记为关联企业的下游企业 */
  enterpriseId: string
}

/**
 * 平台运营后台 · 给一家下游企业登记关联关系。POST /api/biz/admin/enterprises/{enterpriseId}/affiliation
 *
 * 企业管理页下游企业详情里的“登记关联关系”：填它所属集团（厂家）的企业全称，把这家下游企业登记为那个购买主体的关联贸易公司。
 * 登记以后是待复核，另一个人复核通过才生效；生效以后名录里标注“关联企业”。留痕，被操作企业是这家下游企业。
 */
export function registerEnterpriseOpsAffiliation(params: RegisterEnterpriseOpsAffiliationParams, body: EnterpriseOpsAffiliationRequest, options?: ApiCallOptions): Promise<EnterpriseOpsAffiliation> {
  return request<EnterpriseOpsAffiliation>(`/biz/admin/enterprises/${encodeURIComponent(String(params.enterpriseId))}/affiliation`, { ...options, method: 'POST', operationId: 'registerEnterpriseOpsAffiliation', pathParams: { enterpriseId: String(params.enterpriseId) }, body })
}

/** registerEnterpriseOpsAffiliate 的参数 */
export interface RegisterEnterpriseOpsAffiliateParams {
  /** 登记到哪个购买主体下 */
  buyerId: string
}

/**
 * 平台运营后台 · 给一个购买主体新增关联企业。POST /api/biz/admin/buyers/{buyerId}/affiliates
 *
 * 企业管理页上游企业详情里的“新增关联企业”：填关联企业的全称和统一社会信用代码、角色、关联依据、说明。
 * 登记以后是待复核，另一个人复核通过才按同一购买主体归并。关联企业要已经在本板块建档（3660）。
 * 留痕，被操作企业是被登记的那家关联企业。
 */
export function registerEnterpriseOpsAffiliate(params: RegisterEnterpriseOpsAffiliateParams, body: EnterpriseOpsAffiliateRequest, options?: ApiCallOptions): Promise<EnterpriseOpsAffiliation> {
  return request<EnterpriseOpsAffiliation>(`/biz/admin/buyers/${encodeURIComponent(String(params.buyerId))}/affiliates`, { ...options, method: 'POST', operationId: 'registerEnterpriseOpsAffiliate', pathParams: { buyerId: String(params.buyerId) }, body })
}

/** confirmEnterpriseOpsAffiliation 的参数 */
export interface ConfirmEnterpriseOpsAffiliationParams {
  /** 关联关系的标识 */
  memberId: string
}

/**
 * 平台运营后台 · 复核通过关联企业登记。POST /api/biz/admin/affiliations/{memberId}/confirm
 *
 * 另一个人复核通过，归并生效。复核人不能是登记人（3677）。留痕。
 */
export function confirmEnterpriseOpsAffiliation(params: ConfirmEnterpriseOpsAffiliationParams, options?: ApiCallOptions): Promise<EnterpriseOpsAffiliation> {
  return request<EnterpriseOpsAffiliation>(`/biz/admin/affiliations/${encodeURIComponent(String(params.memberId))}/confirm`, { ...options, method: 'POST', operationId: 'confirmEnterpriseOpsAffiliation', pathParams: { memberId: String(params.memberId) } })
}

/** rejectEnterpriseOpsAffiliation 的参数 */
export interface RejectEnterpriseOpsAffiliationParams {
  /** 关联关系的标识 */
  memberId: string
}

/**
 * 平台运营后台 · 复核不通过关联企业登记。POST /api/biz/admin/affiliations/{memberId}/reject
 *
 * 另一个人复核不通过，必须写依据。复核人不能是登记人（3677）。留痕。
 */
export function rejectEnterpriseOpsAffiliation(params: RejectEnterpriseOpsAffiliationParams, body: EnterpriseOpsAffiliationRejectRequest, options?: ApiCallOptions): Promise<EnterpriseOpsAffiliation> {
  return request<EnterpriseOpsAffiliation>(`/biz/admin/affiliations/${encodeURIComponent(String(params.memberId))}/reject`, { ...options, method: 'POST', operationId: 'rejectEnterpriseOpsAffiliation', pathParams: { memberId: String(params.memberId) }, body })
}

/** removeEnterpriseOpsAffiliation 的参数 */
export interface RemoveEnterpriseOpsAffiliationParams {
  /** 关联关系的标识 */
  memberId: string
}

/**
 * 平台运营后台 · 解除关联关系。POST /api/biz/admin/affiliations/{memberId}/remove
 *
 * 解除一条关联关系；还在待复核的，就是撤回这条登记。解除已生效的必须写依据（3665），撤回待复核的可以不写。
 * 解除已生效的归并以后，购买主体没有别的已生效关联企业了就变回单一企业，被归并企业自己的购买主体恢复。留痕。
 */
export function removeEnterpriseOpsAffiliation(params: RemoveEnterpriseOpsAffiliationParams, body: EnterpriseOpsAffiliationRemoveRequest, options?: ApiCallOptions): Promise<EnterpriseOpsAffiliation> {
  return request<EnterpriseOpsAffiliation>(`/biz/admin/affiliations/${encodeURIComponent(String(params.memberId))}/remove`, { ...options, method: 'POST', operationId: 'removeEnterpriseOpsAffiliation', pathParams: { memberId: String(params.memberId) }, body })
}

/** listAdminAdmissions 的参数 */
export interface ListAdminAdmissionsParams {
  /** 只看这个状态的 */
  status?: AdmissionStatus
  /** 上一页返回的 nextCursor，原样传回；第一页不传 */
  cursor?: string
  /** 一页多少份，不传是 20 */
  pageSize?: number
}

/**
 * 平台运营后台 · 下游准入申请列表。GET /api/biz/admin/admissions
 *
 * 下游准入申请（SM-03）的列表：PG-O05“准入审核”页签看全部或某个状态的，“意向登记”页签看 status=INTENT 的，
 * PG-O02“待审核”页签的准入一类看 status=PENDING 的。只含申请内容，不含任何销量、库存、价格数值。
 * 带状态时按最近一次提交的时间从新到旧；不带状态时按申请标识从大到小（新建的在前）。
 * 只要 nextCursor 有值就还有下一页；换了筛选条件要从第一页重新取。
 */
export function listAdminAdmissions(params: ListAdminAdmissionsParams = {}, options?: ApiCallOptions): Promise<AdmissionListPage> {
  return request<AdmissionListPage>('/biz/admin/admissions', { ...options, method: 'GET', operationId: 'listAdminAdmissions', query: { status: params.status, cursor: params.cursor, pageSize: params.pageSize } })
}

/** getAdminAdmission 的参数 */
export interface GetAdminAdmissionParams {
  /** 要看的申请 */
  applicationId: string
}

/**
 * 平台运营后台 · 下游准入申请详情。GET /api/biz/admin/admissions/{applicationId}
 *
 * 一份准入申请的全部内容，加上审核要核对的几样：申报的每个经营大类在不在受理范围内、企业认证现在的状态、
 * 协议签署记录、现在能下哪几种结论、为什么不能通过。
 * 平台的人看一家企业的申请属于“动这家企业的数据”，每次查看留一条审计，被操作企业是申请企业。
 */
export function getAdminAdmission(params: GetAdminAdmissionParams, options?: ApiCallOptions): Promise<AdmissionDetail> {
  return request<AdmissionDetail>(`/biz/admin/admissions/${encodeURIComponent(String(params.applicationId))}`, { ...options, method: 'GET', operationId: 'getAdminAdmission', pathParams: { applicationId: String(params.applicationId) } })
}

/** reviewAdminAdmission 的参数 */
export interface ReviewAdminAdmissionParams {
  /** 要审核的申请 */
  applicationId: string
}

/**
 * 平台运营后台 · 审核下游准入申请。POST /api/biz/admin/admissions/{applicationId}/review
 *
 * 对一份待审核的申请下结论（SM-03）：通过、退回补充、登记意向、暂缓。
 * 通过：申报的经营大类至少有一个在受理范围内、企业类型已纳入、企业认证已通过、已确认现行的《数据授权协议》，
 * 缺一样都不能通过；通过以后企业的板块状态进入“入驻中”，两件事要么都成要么都不成。
 * 登记意向：只在申报的经营大类全部不在受理范围内时能选。
 * 暂缓：只在企业类型还没有纳入（加工企业、终端用户）而且不是“全部不在受理范围内”时能选。
 * 退回补充：任何待审核的申请都能选，须列出要补充的内容。
 * 结论和说明留审计，并通知申请企业的企业管理员。
 */
export function reviewAdminAdmission(params: ReviewAdminAdmissionParams, body: AdmissionReviewRequest, options?: ApiCallOptions): Promise<AdmissionDetail> {
  return request<AdmissionDetail>(`/biz/admin/admissions/${encodeURIComponent(String(params.applicationId))}/review`, { ...options, method: 'POST', operationId: 'reviewAdminAdmission', pathParams: { applicationId: String(params.applicationId) }, body })
}

/** reopenAdminAdmission 的参数 */
export interface ReopenAdminAdmissionParams {
  /** 要放回待审核的申请 */
  applicationId: string
}

/**
 * 平台运营后台 · 把暂缓的准入申请放回待审核。POST /api/biz/admin/admissions/{applicationId}/reopen
 *
 * 业务方确定纳入这类企业以后，把暂缓的申请放回待审核（SM-03 的“暂缓 → 待审核”）。须写明依据，留审计。
 */
export function reopenAdminAdmission(params: ReopenAdminAdmissionParams, body: AdmissionReopenRequest, options?: ApiCallOptions): Promise<AdmissionDetail> {
  return request<AdmissionDetail>(`/biz/admin/admissions/${encodeURIComponent(String(params.applicationId))}/reopen`, { ...options, method: 'POST', operationId: 'reopenAdminAdmission', pathParams: { applicationId: String(params.applicationId) }, body })
}

/** notifyAdminAdmissionScopeOpened 的参数 */
export interface NotifyAdminAdmissionScopeOpenedParams {
  /** 登记意向的申请 */
  applicationId: string
}

/**
 * 平台运营后台 · 通知一家登记意向的企业可以接入。POST /api/biz/admin/admissions/{applicationId}/scope-notice
 *
 * 意向登记页签的“通知可以接入”：这家企业申报的经营大类里已经有在受理范围内的，通知它重新提交申请。
 * 通知发给提交申请的人（PRD 08 第 8.2 节“受理范围扩大，可以接入”）。申请仍是登记意向，等企业重新提交。
 * 同一天对同一份申请重复通知只送达一次。
 */
export function notifyAdminAdmissionScopeOpened(params: NotifyAdminAdmissionScopeOpenedParams, options?: ApiCallOptions): Promise<AdmissionScopeNotice> {
  return request<AdmissionScopeNotice>(`/biz/admin/admissions/${encodeURIComponent(String(params.applicationId))}/scope-notice`, { ...options, method: 'POST', operationId: 'notifyAdminAdmissionScopeOpened', pathParams: { applicationId: String(params.applicationId) } })
}

/**
 * 平台运营后台 · 受理范围扩大后批量通知。POST /api/biz/admin/admission-scope-notices
 *
 * 意向登记页签的“受理范围扩大后批量通知”：给出刚纳入受理范围的经营大类，通知登记意向时申报过其中任一个的企业。
 * 给出的大类必须现在已经在受理范围内。返回通知了多少家。
 */
export function notifyAdminAdmissionScopeOpenedByCategories(body: AdmissionScopeNoticeRequest, options?: ApiCallOptions): Promise<AdmissionScopeNotice> {
  return request<AdmissionScopeNotice>('/biz/admin/admission-scope-notices', { ...options, method: 'POST', operationId: 'notifyAdminAdmissionScopeOpenedByCategories', body })
}

/** getAdminEnterpriseOnboarding 的参数 */
export interface GetAdminEnterpriseOnboardingParams {
  /** 要看的企业 */
  enterpriseId: string
}

/**
 * 平台运营后台 · 一家下游企业的入驻进度和协议签署记录。GET /api/biz/admin/enterprises/{enterpriseId}/onboarding
 *
 * 企业详情里的“接入进度”和“协议签署记录”（US-O02）。还没有提交过准入申请的企业也能查，步骤都是未开始。
 * 每次查看留一条审计，被操作企业是这家企业。
 */
export function getAdminEnterpriseOnboarding(params: GetAdminEnterpriseOnboardingParams, options?: ApiCallOptions): Promise<AdmissionOnboarding> {
  return request<AdmissionOnboarding>(`/biz/admin/enterprises/${encodeURIComponent(String(params.enterpriseId))}/onboarding`, { ...options, method: 'GET', operationId: 'getAdminEnterpriseOnboarding', pathParams: { enterpriseId: String(params.enterpriseId) } })
}

/** listAdminQualificationApplications 的参数 */
export interface ListAdminQualificationApplicationsParams {
  /** 只看这个状态的 */
  status?: QualificationApplicationStatus
  /** 只看这一种 */
  type?: QualificationApplicationType
  /** true 只看申报了钢材大类的，false 只看申报了非钢材大类的 */
  steel?: boolean
  /** 企业名称里含这几个字 */
  keyword?: string
  /** 上一页返回的 nextCursor；不给是第一页 */
  cursor?: string
  /** 一页多少条，1 到 100，不给是 20 */
  pageSize?: number
}

/**
 * 平台运营后台 · 厂家资格申请列表。GET /api/biz/admin/qualification-applications
 *
 * 厂家资格申请（首次申请和到期复核）的列表，新提交的在前，可以按状态、种类、钢材非钢材筛。每行带系统提示。
 * 要“厂家资格审核”的权限（运营、超级管理员）。
 */
export function listAdminQualificationApplications(params: ListAdminQualificationApplicationsParams = {}, options?: ApiCallOptions): Promise<QualificationApplicationPage> {
  return request<QualificationApplicationPage>('/biz/admin/qualification-applications', { ...options, method: 'GET', operationId: 'listAdminQualificationApplications', query: { status: params.status, type: params.type, steel: params.steel, keyword: params.keyword, cursor: params.cursor, pageSize: params.pageSize } })
}

/** getAdminQualificationApplication 的参数 */
export interface GetAdminQualificationApplicationParams {
  /** 申请标识 */
  applicationId: string
}

/**
 * 平台运营后台 · 厂家资格申请详情。GET /api/biz/admin/qualification-applications/{applicationId}
 *
 * 一份申请的详情：申报的内容、证明材料、材料清单、系统提示、品牌冲突、企业认证状态、审核与变更记录。
 * 要“厂家资格审核”的权限（运营、超级管理员）。
 */
export function getAdminQualificationApplication(params: GetAdminQualificationApplicationParams, options?: ApiCallOptions): Promise<QualificationApplicationDetail> {
  return request<QualificationApplicationDetail>(`/biz/admin/qualification-applications/${encodeURIComponent(String(params.applicationId))}`, { ...options, method: 'GET', operationId: 'getAdminQualificationApplication', pathParams: { applicationId: String(params.applicationId) } })
}

/** getAdminQualificationMaterialLink 的参数 */
export interface GetAdminQualificationMaterialLinkParams {
  /** 申请标识 */
  applicationId: string
  /** 材料标识 */
  materialId: string
}

/**
 * 平台运营后台 · 看一份证明材料。GET /api/biz/admin/qualification-applications/{applicationId}/materials/{materialId}/link
 *
 * 拿一份证明材料的临时下载地址，过期作废。每次查看都留痕。
 * 要“厂家资格审核”的权限（运营、超级管理员）。
 */
export function getAdminQualificationMaterialLink(params: GetAdminQualificationMaterialLinkParams, options?: ApiCallOptions): Promise<QualificationMaterialLink> {
  return request<QualificationMaterialLink>(`/biz/admin/qualification-applications/${encodeURIComponent(String(params.applicationId))}/materials/${encodeURIComponent(String(params.materialId))}/link`, { ...options, method: 'GET', operationId: 'getAdminQualificationMaterialLink', pathParams: { applicationId: String(params.applicationId), materialId: String(params.materialId) } })
}

/** firstReviewAdminQualificationApplication 的参数 */
export interface FirstReviewAdminQualificationApplicationParams {
  /** 申请标识 */
  applicationId: string
}

/**
 * 平台运营后台 · 初审厂家资格申请。POST /api/biz/admin/qualification-applications/{applicationId}/first-review
 *
 * 初审（SM-01）：通过（转复核）、驳回、要求补充。通过时四项审核内容、材料逐项核对、逐个大类的结论、
 * 每个品牌关联不关联、有效期至都要给全，并且至少一个大类登记；品牌已登记在别的厂家名下的不能关联。
 * 要“厂家资格审核”的操作权限。
 */
export function firstReviewAdminQualificationApplication(params: FirstReviewAdminQualificationApplicationParams, body: QualificationFirstReviewRequest, options?: ApiCallOptions): Promise<QualificationApplicationDetail> {
  return request<QualificationApplicationDetail>(`/biz/admin/qualification-applications/${encodeURIComponent(String(params.applicationId))}/first-review`, { ...options, method: 'POST', operationId: 'firstReviewAdminQualificationApplication', pathParams: { applicationId: String(params.applicationId) }, body })
}

/** secondReviewAdminQualificationApplication 的参数 */
export interface SecondReviewAdminQualificationApplicationParams {
  /** 申请标识 */
  applicationId: string
}

/**
 * 平台运营后台 · 复核厂家资格申请。POST /api/biz/admin/qualification-applications/{applicationId}/second-review
 *
 * 复核（SM-01）：通过、驳回、退回初审。复核人不能是初审人。通过以后资格生效：登记资格大类和品牌，
 * 企业没有上游身份的给它建上游档案和购买主体，并通知企业。
 * 要“厂家资格审核”的操作权限。
 */
export function secondReviewAdminQualificationApplication(params: SecondReviewAdminQualificationApplicationParams, body: QualificationSecondReviewRequest, options?: ApiCallOptions): Promise<QualificationApplicationDetail> {
  return request<QualificationApplicationDetail>(`/biz/admin/qualification-applications/${encodeURIComponent(String(params.applicationId))}/second-review`, { ...options, method: 'POST', operationId: 'secondReviewAdminQualificationApplication', pathParams: { applicationId: String(params.applicationId) }, body })
}

/** listAdminQualifications 的参数 */
export interface ListAdminQualificationsParams {
  /** 看哪一部分 */
  scope: QualificationListScope
  /** 上一页返回的 nextCursor；不给是第一页 */
  cursor?: string
  /** 一页多少条，1 到 100，不给是 20 */
  pageSize?: number
}

/**
 * 平台运营后台 · 到期复核与资格状态。GET /api/biz/admin/qualifications
 *
 * 厂家资格的列表，按 scope 看快到期的、取得过资格的全部、已暂停、已到期、已撤销的。每行带复核信号。
 * 要“厂家资格审核”的权限（运营、超级管理员）。
 */
export function listAdminQualifications(params: ListAdminQualificationsParams, options?: ApiCallOptions): Promise<QualificationPage> {
  return request<QualificationPage>('/biz/admin/qualifications', { ...options, method: 'GET', operationId: 'listAdminQualifications', query: { scope: params.scope, cursor: params.cursor, pageSize: params.pageSize } })
}

/** getAdminQualification 的参数 */
export interface GetAdminQualificationParams {
  /** 资格标识 */
  qualificationId: string
}

/**
 * 平台运营后台 · 一份厂家资格。GET /api/biz/admin/qualifications/{qualificationId}
 *
 * 一份资格的详情：状态、有效期、登记的资格大类和品牌、最近一份申请、审核与变更记录。
 * 要“厂家资格审核”的权限（运营、超级管理员）。
 */
export function getAdminQualification(params: GetAdminQualificationParams, options?: ApiCallOptions): Promise<QualificationDetail> {
  return request<QualificationDetail>(`/biz/admin/qualifications/${encodeURIComponent(String(params.qualificationId))}`, { ...options, method: 'GET', operationId: 'getAdminQualification', pathParams: { qualificationId: String(params.qualificationId) } })
}

/** startAdminQualificationRenewal 的参数 */
export interface StartAdminQualificationRenewalParams {
  /** 资格标识 */
  qualificationId: string
}

/**
 * 平台运营后台 · 发起到期复核。POST /api/biz/admin/qualifications/{qualificationId}/renewal
 *
 * 给一份已通过的资格发起到期复核（SM-01）：建一份到期复核的申请，内容照现在登记的大类、品牌和上一份通过的申请的材料，
 * 直接进待初审。已经有没结论的到期复核时不能再发起。
 * 要“厂家资格审核”的操作权限。
 */
export function startAdminQualificationRenewal(params: StartAdminQualificationRenewalParams, options?: ApiCallOptions): Promise<QualificationApplicationDetail> {
  return request<QualificationApplicationDetail>(`/biz/admin/qualifications/${encodeURIComponent(String(params.qualificationId))}/renewal`, { ...options, method: 'POST', operationId: 'startAdminQualificationRenewal', pathParams: { qualificationId: String(params.qualificationId) } })
}

/** suspendAdminQualification 的参数 */
export interface SuspendAdminQualificationParams {
  /** 资格标识 */
  qualificationId: string
}

/**
 * 平台运营后台 · 暂停厂家资格。POST /api/biz/admin/qualifications/{qualificationId}/suspend
 *
 * 把已通过的资格暂停（SM-01），要选原因、写依据，并通知企业。
 * 要“厂家资格审核”的操作权限。
 */
export function suspendAdminQualification(params: SuspendAdminQualificationParams, body: QualificationSuspendRequest, options?: ApiCallOptions): Promise<QualificationDetail> {
  return request<QualificationDetail>(`/biz/admin/qualifications/${encodeURIComponent(String(params.qualificationId))}/suspend`, { ...options, method: 'POST', operationId: 'suspendAdminQualification', pathParams: { qualificationId: String(params.qualificationId) }, body })
}

/** resumeAdminQualification 的参数 */
export interface ResumeAdminQualificationParams {
  /** 资格标识 */
  qualificationId: string
}

/**
 * 平台运营后台 · 恢复厂家资格。POST /api/biz/admin/qualifications/{qualificationId}/resume
 *
 * 把已暂停的资格恢复成已通过（SM-01），要写依据。已经过了有效期的不能恢复。
 * 要“厂家资格审核”的操作权限。
 */
export function resumeAdminQualification(params: ResumeAdminQualificationParams, body: QualificationResumeRequest, options?: ApiCallOptions): Promise<QualificationDetail> {
  return request<QualificationDetail>(`/biz/admin/qualifications/${encodeURIComponent(String(params.qualificationId))}/resume`, { ...options, method: 'POST', operationId: 'resumeAdminQualification', pathParams: { qualificationId: String(params.qualificationId) }, body })
}

/** proposeAdminQualificationRevoke 的参数 */
export interface ProposeAdminQualificationRevokeParams {
  /** 资格标识 */
  qualificationId: string
}

/**
 * 平台运营后台 · 提出撤销厂家资格。POST /api/biz/admin/qualifications/{qualificationId}/revoke-proposal
 *
 * 对已通过、已暂停的资格提出撤销，要选原因、写依据。提出以后状态不变，等另一位运营确认。
 * 要“厂家资格审核”的操作权限。
 */
export function proposeAdminQualificationRevoke(params: ProposeAdminQualificationRevokeParams, body: QualificationSuspendRequest, options?: ApiCallOptions): Promise<QualificationDetail> {
  return request<QualificationDetail>(`/biz/admin/qualifications/${encodeURIComponent(String(params.qualificationId))}/revoke-proposal`, { ...options, method: 'POST', operationId: 'proposeAdminQualificationRevoke', pathParams: { qualificationId: String(params.qualificationId) }, body })
}

/** decideAdminQualificationRevoke 的参数 */
export interface DecideAdminQualificationRevokeParams {
  /** 资格标识 */
  qualificationId: string
}

/**
 * 平台运营后台 · 确认或者不同意撤销厂家资格。POST /api/biz/admin/qualifications/{qualificationId}/revoke-decision
 *
 * 对别人提出的撤销做决定：确认以后资格是“已撤销”（SM-01）并通知企业；不同意就取消这次提出，状态不变。
 * 做决定的人不能是提出的人。
 * 要“厂家资格审核”的操作权限。
 */
export function decideAdminQualificationRevoke(params: DecideAdminQualificationRevokeParams, body: QualificationRevokeDecisionRequest, options?: ApiCallOptions): Promise<QualificationDetail> {
  return request<QualificationDetail>(`/biz/admin/qualifications/${encodeURIComponent(String(params.qualificationId))}/revoke-decision`, { ...options, method: 'POST', operationId: 'decideAdminQualificationRevoke', pathParams: { qualificationId: String(params.qualificationId) }, body })
}

/** listAdminQualificationRecords 的参数 */
export interface ListAdminQualificationRecordsParams {
  /** 上一页返回的 nextCursor；不给是第一页 */
  cursor?: string
  /** 一页多少条，1 到 100，不给是 20 */
  pageSize?: number
}

/**
 * 平台运营后台 · 厂家资格的审核记录。GET /api/biz/admin/qualification-records
 *
 * 全部厂家资格的审核与变更记录，新的在前。
 * 要“厂家资格审核”的权限（运营、超级管理员）。
 */
export function listAdminQualificationRecords(params: ListAdminQualificationRecordsParams = {}, options?: ApiCallOptions): Promise<QualificationRecordPage> {
  return request<QualificationRecordPage>('/biz/admin/qualification-records', { ...options, method: 'GET', operationId: 'listAdminQualificationRecords', query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/**
 * 平台运营后台 · 厂家资格审核的指标卡。GET /api/biz/admin/qualification-overview
 *
 * 待初审、待复核、快到期、到期复核中的数量，已通过的资格按钢材非钢材的分布，最近一段时间的通过、驳回和平均在审时长。
 * 要“厂家资格审核”的权限（运营、超级管理员）。
 */
export function getAdminQualificationOverview(options?: ApiCallOptions): Promise<QualificationOverview> {
  return request<QualificationOverview>('/biz/admin/qualification-overview', { ...options, method: 'GET', operationId: 'getAdminQualificationOverview' })
}

/**
 * 平台运营后台 · 按资格品类的统计。GET /api/biz/admin/qualification-stats
 *
 * 按资格品类看申请量、通过、驳回、在审、平均在审时长、现在资格有效的厂家数，另有钢材、非钢材两行小计。
 * 要“厂家资格审核”的权限（运营、超级管理员）。
 */
export function getAdminQualificationStats(options?: ApiCallOptions): Promise<QualificationStats> {
  return request<QualificationStats>('/biz/admin/qualification-stats', { ...options, method: 'GET', operationId: 'getAdminQualificationStats' })
}

/**
 * 平台运营后台 · 资格材料清单。GET /api/biz/admin/qualification-material-items
 *
 * 按资格品类配置的证明材料清单的全部项，停用的也在。
 * 要“厂家资格审核”的权限（运营、超级管理员）。
 */
export function listAdminQualificationMaterialItems(options?: ApiCallOptions): Promise<QualificationMaterialItemList> {
  return request<QualificationMaterialItemList>('/biz/admin/qualification-material-items', { ...options, method: 'GET', operationId: 'listAdminQualificationMaterialItems' })
}

/**
 * 平台运营后台 · 新增一项资格材料。POST /api/biz/admin/qualification-material-items
 *
 * 给材料清单加一项。对以后提交的申请生效。
 * 要“厂家资格审核”的操作权限。
 */
export function createAdminQualificationMaterialItem(body: QualificationMaterialItemRequest, options?: ApiCallOptions): Promise<QualificationMaterialItem> {
  return request<QualificationMaterialItem>('/biz/admin/qualification-material-items', { ...options, method: 'POST', operationId: 'createAdminQualificationMaterialItem', body })
}

/** updateAdminQualificationMaterialItem 的参数 */
export interface UpdateAdminQualificationMaterialItemParams {
  /** 清单项标识 */
  itemId: string
}

/**
 * 平台运营后台 · 修改一项资格材料。POST /api/biz/admin/qualification-material-items/{itemId}
 *
 * 修改材料清单的一项（含启用、停用）。要带上读到的行版本，别人改过了就拒绝。对以后提交的申请生效。
 * 要“厂家资格审核”的操作权限。
 */
export function updateAdminQualificationMaterialItem(params: UpdateAdminQualificationMaterialItemParams, body: QualificationMaterialItemRequest, options?: ApiCallOptions): Promise<QualificationMaterialItem> {
  return request<QualificationMaterialItem>(`/biz/admin/qualification-material-items/${encodeURIComponent(String(params.itemId))}`, { ...options, method: 'POST', operationId: 'updateAdminQualificationMaterialItem', pathParams: { itemId: String(params.itemId) }, body })
}

/** 这份契约里每个操作的参数、请求体、成功时返回的 data */
export interface Operations {
  getSession: { params: undefined; body: undefined; data: Session }
  switchPortal: { params: undefined; body: SwitchPortalRequest; data: Session }
  listRegions: { params: ListRegionsParams; body: undefined; data: RegionList }
  getRegion: { params: GetRegionParams; body: undefined; data: RegionDetail }
  getRegionSummary: { params: undefined; body: undefined; data: RegionSummary }
  previewRegionSync: { params: undefined; body: RegionSyncRequest; data: RegionSyncDiff }
  applyRegionSync: { params: undefined; body: RegionSyncRequest; data: RegionSyncBatch }
  listRegionSyncs: { params: ListRegionSyncsParams; body: undefined; data: RegionSyncBatchPage }
  listRegionSyncChanges: { params: ListRegionSyncChangesParams; body: undefined; data: RegionSyncChangePage }
  listRegionChangeLogs: { params: ListRegionChangeLogsParams; body: undefined; data: RegionChangeLogPage }
  getWarehouseSummary: { params: undefined; body: undefined; data: WarehouseSummary }
  listWarehouses: { params: ListWarehousesParams; body: undefined; data: WarehousePage }
  createWarehouse: { params: undefined; body: WarehouseCreateRequest; data: Warehouse }
  getWarehouse: { params: GetWarehouseParams; body: undefined; data: Warehouse }
  updateWarehouse: { params: UpdateWarehouseParams; body: WarehouseUpdateRequest; data: Warehouse }
  previewWarehouseMerge: { params: PreviewWarehouseMergeParams; body: undefined; data: WarehouseMergePreview }
  mergeWarehouse: { params: MergeWarehouseParams; body: WarehouseMergeRequest; data: Warehouse }
  listNotifyEvents: { params: undefined; body: undefined; data: NotifyEventList }
  saveNotifyTemplate: { params: SaveNotifyTemplateParams; body: NotifySaveTemplateRequest; data: NotifyChannelSetting }
  resetNotifyTemplate: { params: ResetNotifyTemplateParams; body: NotifyResetTemplateRequest; data: NotifyChannelSetting }
  listNotifyInbox: { params: ListNotifyInboxParams; body: undefined; data: NotifyInboxPage }
  getNotifyInboxUnreadCount: { params: undefined; body: undefined; data: NotifyUnreadCount }
  markNotifyInboxRead: { params: undefined; body: NotifyMarkReadRequest; data: NotifyMarkReadResult }
  markAllNotifyInboxRead: { params: undefined; body: undefined; data: NotifyMarkReadResult }
  listParamChangeTypes: { params: undefined; body: undefined; data: ParamChangeType[] }
  listParams: { params: ListParamsParams; body: undefined; data: ParamList }
  getParamObject: { params: GetParamObjectParams; body: undefined; data: ParamObject }
  listParamVersions: { params: ListParamVersionsParams; body: undefined; data: ParamVersion[] }
  listParamChanges: { params: ListParamChangesParams; body: undefined; data: ParamChangePage }
  submitParamChange: { params: undefined; body: ParamSubmitRequest; data: ParamChangeDetail }
  getParamChange: { params: GetParamChangeParams; body: undefined; data: ParamChangeDetail }
  approveParamChange: { params: ApproveParamChangeParams; body: ParamApproveRequest; data: ParamChangeDetail }
  rejectParamChange: { params: RejectParamChangeParams; body: ParamRejectRequest; data: ParamChangeDetail }
  withdrawParamChange: { params: WithdrawParamChangeParams; body: undefined; data: ParamChangeDetail }
  cancelParamChange: { params: CancelParamChangeParams; body: ParamCancelRequest; data: ParamChangeDetail }
  listAdminEnterprises: { params: ListAdminEnterprisesParams; body: undefined; data: EnterpriseListPage }
  getAdminEnterprise: { params: GetAdminEnterpriseParams; body: undefined; data: EnterpriseDetail }
  listAdminBuyers: { params: ListAdminBuyersParams; body: undefined; data: BuyerListPage }
  getAdminBuyer: { params: GetAdminBuyerParams; body: undefined; data: BuyerDetail }
  listCategories: { params: undefined; body: undefined; data: CategoryTree }
  getCategoryProduct: { params: GetCategoryProductParams; body: undefined; data: CategoryProductDetail }
  listCategoryTemplates: { params: undefined; body: undefined; data: CategoryTemplateList }
  listCategoryChangeLogs: { params: ListCategoryChangeLogsParams; body: undefined; data: CategoryChangeLogPage }
  getEnterpriseOpsPanel: { params: GetEnterpriseOpsPanelParams; body: undefined; data: EnterpriseOpsPanel }
  listEnterpriseOpsStatusChanges: { params: ListEnterpriseOpsStatusChangesParams; body: undefined; data: EnterpriseOpsStatusChangePage }
  pauseEnterpriseOpsSector: { params: PauseEnterpriseOpsSectorParams; body: EnterpriseOpsStatusRequest; data: EnterpriseOpsStatus }
  resumeEnterpriseOpsSector: { params: ResumeEnterpriseOpsSectorParams; body: EnterpriseOpsStatusRequest; data: EnterpriseOpsStatus }
  completeEnterpriseOpsExit: { params: CompleteEnterpriseOpsExitParams; body: EnterpriseOpsStatusRequest; data: EnterpriseOpsStatus }
  adjustEnterpriseOpsQuota: { params: AdjustEnterpriseOpsQuotaParams; body: EnterpriseOpsQuotaRequest; data: EnterpriseOpsQuota }
  registerEnterpriseOpsAffiliation: { params: RegisterEnterpriseOpsAffiliationParams; body: EnterpriseOpsAffiliationRequest; data: EnterpriseOpsAffiliation }
  registerEnterpriseOpsAffiliate: { params: RegisterEnterpriseOpsAffiliateParams; body: EnterpriseOpsAffiliateRequest; data: EnterpriseOpsAffiliation }
  confirmEnterpriseOpsAffiliation: { params: ConfirmEnterpriseOpsAffiliationParams; body: undefined; data: EnterpriseOpsAffiliation }
  rejectEnterpriseOpsAffiliation: { params: RejectEnterpriseOpsAffiliationParams; body: EnterpriseOpsAffiliationRejectRequest; data: EnterpriseOpsAffiliation }
  removeEnterpriseOpsAffiliation: { params: RemoveEnterpriseOpsAffiliationParams; body: EnterpriseOpsAffiliationRemoveRequest; data: EnterpriseOpsAffiliation }
  listAdminAdmissions: { params: ListAdminAdmissionsParams; body: undefined; data: AdmissionListPage }
  getAdminAdmission: { params: GetAdminAdmissionParams; body: undefined; data: AdmissionDetail }
  reviewAdminAdmission: { params: ReviewAdminAdmissionParams; body: AdmissionReviewRequest; data: AdmissionDetail }
  reopenAdminAdmission: { params: ReopenAdminAdmissionParams; body: AdmissionReopenRequest; data: AdmissionDetail }
  notifyAdminAdmissionScopeOpened: { params: NotifyAdminAdmissionScopeOpenedParams; body: undefined; data: AdmissionScopeNotice }
  notifyAdminAdmissionScopeOpenedByCategories: { params: undefined; body: AdmissionScopeNoticeRequest; data: AdmissionScopeNotice }
  getAdminEnterpriseOnboarding: { params: GetAdminEnterpriseOnboardingParams; body: undefined; data: AdmissionOnboarding }
  listAdminQualificationApplications: { params: ListAdminQualificationApplicationsParams; body: undefined; data: QualificationApplicationPage }
  getAdminQualificationApplication: { params: GetAdminQualificationApplicationParams; body: undefined; data: QualificationApplicationDetail }
  getAdminQualificationMaterialLink: { params: GetAdminQualificationMaterialLinkParams; body: undefined; data: QualificationMaterialLink }
  firstReviewAdminQualificationApplication: { params: FirstReviewAdminQualificationApplicationParams; body: QualificationFirstReviewRequest; data: QualificationApplicationDetail }
  secondReviewAdminQualificationApplication: { params: SecondReviewAdminQualificationApplicationParams; body: QualificationSecondReviewRequest; data: QualificationApplicationDetail }
  listAdminQualifications: { params: ListAdminQualificationsParams; body: undefined; data: QualificationPage }
  getAdminQualification: { params: GetAdminQualificationParams; body: undefined; data: QualificationDetail }
  startAdminQualificationRenewal: { params: StartAdminQualificationRenewalParams; body: undefined; data: QualificationApplicationDetail }
  suspendAdminQualification: { params: SuspendAdminQualificationParams; body: QualificationSuspendRequest; data: QualificationDetail }
  resumeAdminQualification: { params: ResumeAdminQualificationParams; body: QualificationResumeRequest; data: QualificationDetail }
  proposeAdminQualificationRevoke: { params: ProposeAdminQualificationRevokeParams; body: QualificationSuspendRequest; data: QualificationDetail }
  decideAdminQualificationRevoke: { params: DecideAdminQualificationRevokeParams; body: QualificationRevokeDecisionRequest; data: QualificationDetail }
  listAdminQualificationRecords: { params: ListAdminQualificationRecordsParams; body: undefined; data: QualificationRecordPage }
  getAdminQualificationOverview: { params: undefined; body: undefined; data: QualificationOverview }
  getAdminQualificationStats: { params: undefined; body: undefined; data: QualificationStats }
  listAdminQualificationMaterialItems: { params: undefined; body: undefined; data: QualificationMaterialItemList }
  createAdminQualificationMaterialItem: { params: undefined; body: QualificationMaterialItemRequest; data: QualificationMaterialItem }
  updateAdminQualificationMaterialItem: { params: UpdateAdminQualificationMaterialItemParams; body: QualificationMaterialItemRequest; data: QualificationMaterialItem }
}
