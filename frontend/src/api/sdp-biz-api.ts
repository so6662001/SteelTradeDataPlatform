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
 * 变更的状态（PRD 04 的 SM-26）。IN_REVIEW 待复核，PENDING_EFFECTIVE 待生效，
 * CANCEL_REVIEW 撤销待复核（有人申请了生效前撤销、等另一个人复核；仍是在途，到了原定的生效时间照常生效），
 * EFFECTIVE 已生效，REJECTED 已驳回，WITHDRAWN 已撤回，SUPERSEDED 已被取代
 */
export type ParamChangeStatus = 'IN_REVIEW' | 'PENDING_EFFECTIVE' | 'CANCEL_REVIEW' | 'EFFECTIVE' | 'REJECTED' | 'WITHDRAWN' | 'SUPERSEDED'

/**
 * 一条变更最近一次生效前撤销申请走到哪了。APPLIED 待复核，APPROVED 复核通过（变更已撤销），
 * REJECTED 已驳回（变更回到待生效），CLOSED 还没复核、变更到了原定的生效时间照常生效，申请随之关闭
 */
export type ParamCancelStatus = 'APPLIED' | 'APPROVED' | 'REJECTED' | 'CLOSED'

/** 变更的方向。LOOSEN 放宽披露，TIGHTEN 收紧披露，ADJUST 调整（看不出放宽还是收紧） */
export type ParamChangeDirection = 'LOOSEN' | 'TIGHTEN' | 'ADJUST'

/** 生效方式。AT_TIME 指定生效时间，ON_APPROVAL 复核通过后即生效（不须复核的是提交后即生效） */
export type ParamEffectiveMode = 'AT_TIME' | 'ON_APPROVAL'

/** 变更记录的范围。ALL 全部，TO_REVIEW 待我复核（待复核的变更和待复核的撤销申请），MINE 我提交的 */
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

/** 一个对象在途的变更（待复核、待生效或撤销待复核） */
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
  pair?: ParamPairInfo
}

/** 已向下游公示的披露门槛的当前值 */
export interface DisclosureNotice {
  /** 按公示页（下游透明账本“披露规则公示”）的次序，清单见 getDisclosureNotice 的说明 */
  items: DisclosureNoticeItem[]
}

/** 公示的一项：只有编码、名称和此刻生效的值 */
export interface DisclosureNoticeItem {
  /** 参数编码，和参数中心的一致（disclosure.k 等） */
  code: string
  /** 参数名称 */
  name: string
  /** 此刻生效的取值 */
  value: string
  /** 取值的显示写法（带单位） */
  valueLabel: string
  /** 单位；没有的不给 */
  unit?: string
  /** 此刻生效的版本从什么时候起生效；用默认值时没有 */
  effectiveFrom?: string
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
  pair?: ParamPairInfo
  impact?: ParamChangeImpact
}

/** 一条变更生效时会跟着改的一个别的对象 */
export interface ParamChangeImpactItem {
  /** 受影响的对象的键。整周期默认值的变更里是大类编码 */
  objectKey: string
  /** 提交那一刻对象的名称。整周期默认值的变更里是大类名称 */
  objectName: string
  /** 原来的取值。整周期默认值的变更里是这个大类原来单独设的那一档（TEN_DAY、MONTH、QUARTER、YEAR） */
  from: string
  /** 原来的取值，显示用（旬、月、季、年） */
  fromLabel: string
  /** 跟着改成的取值。整周期默认值的变更里是新默认值那一档 */
  to: string
  /** 跟着改成的取值，显示用 */
  toLabel: string
}

/**
 * 一条变更的影响说明：它生效时会跟着改的别的对象，各自从什么改成什么。提交时算出来、随变更单存下，
 * 待复核、待生效、变更历史里看到的都是提交那一刻的这一份，之后不再改。
 * 现在只有“品名以下查询的整周期”的全平台默认值（PLATFORM_PARAM 的 disclosure.wholePeriod）的变更带它：
 * items 是已单独设、并且比新默认值更细的大类，默认值生效时它们单独设的值随着改成新默认值（仍算单独设）
 * 〔已确认，业务方 2026-12-03〕。没有受影响的大类时 items 是空数组；别的变更没有这个字段。
 * 提交到生效之间大类的设置又变了的，生效时按那一刻的实际情况改，实际改了哪些大类记在审计和各大类的历史版本里
 */
export interface ParamChangeImpact {
  /** 受影响的对象；没有时是空数组 */
  items: ParamChangeImpactItem[]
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
  /** 提前公告的天数，1 到 60；0 是不提前公告（这条变更不用公告，或者关闭了提前公告，见 announceOff） */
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
  /** 当前登录的人现在能不能申请在生效前撤销这条变更（待生效，并且对这个对象有提交变更的权限） */
  canCancel: boolean
  pair?: ParamPairInfo
  /** 是不是关闭了提前公告（只有收紧披露的变更可以关闭）。关闭了的在生效时通知全部下游 */
  announceOff?: boolean
  /** 关闭提前公告的原因；没有关闭的没有 */
  announceOffReason?: string
  /** 公告排在什么时候发出：生效时间减提前公告的天数。不提前公告的没有 */
  announcePlannedAt?: string
  /** 生效前公告是不是已经发出。按实际发没发记，不按日期算 */
  announced?: boolean
  /** 生效前公告实际发出的时刻；还没发出的没有 */
  announcedAt?: string
  cancelStatus?: ParamCancelStatus
  /** 最近一次申请撤销的人的姓名；没申请过撤销的没有（下面几个 cancel 开头的同样） */
  cancelApplicantName?: string
  /** 最近一次申请撤销的时间 */
  cancelAppliedAt?: string
  /** 最近一次申请撤销的原因 */
  cancelReason?: string
  /** 复核（通过或驳回）撤销申请的人的姓名；还没复核、或者申请随变更生效自动关闭的没有 */
  cancelReviewerName?: string
  /** 复核撤销申请的时间；自动关闭的是变更生效的时刻 */
  cancelReviewedAt?: string
  /** 复核撤销申请的意见；驳回时必有，自动关闭的是一句说明 */
  cancelReviewComment?: string
  /** 当前登录的人现在能不能复核（通过或驳回）这条变更的撤销申请。申请撤销的人自己一定是 false */
  canReviewCancel?: boolean
  impact?: ParamChangeImpact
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
  /** 提前公告的天数，1 到 60。不填时放宽披露的取最少的 7 天、收紧披露的取 7 天；生效时间不能早于现在加这么多天。关闭了提前公告、或者这条变更不用公告的不填；不能填 0 */
  announceDays?: number
  /** 是不是关闭提前公告；不填按不关闭。只有收紧披露的变更可以关闭 */
  announceOff?: boolean
  /** 关闭提前公告的原因；关闭时必填，没有关闭的不填 */
  announceOffReason?: string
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

export interface ParamCancelApproveRequest {
  /** 复核撤销申请的意见，可以不填 */
  comment?: string
}

export interface ParamCancelRejectRequest {
  /** 驳回撤销申请的意见 */
  comment: string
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

/** 一个维度对上游怎么披露。banded 有分段（建材、型材、其他品类），actual 不分段、按实际取值（管材、板材） */
export type DimensionDiscloseMode = 'banded' | 'actual'

/**
 * 一个维度的取值从哪里来。spec_list 标准规格清单，value_table 标准取值表，
 * product_dim2 按品名配置的公斤段或负差段（型材的第二维度），material_dict 材质字典，mill_brand_dict 生产厂家与品牌字典
 */
export type DimensionValueSource = 'spec_list' | 'value_table' | 'product_dim2' | 'material_dict' | 'mill_brand_dict'

/**
 * 上报的写法怎么归一。exact 统一写法以后和清单精确匹配（含别名）；numeric 数值修约以后和取值表精确匹配，不就近归并；
 * square_tube 方矩管的边长，小边在前，再看在不在规格合并组里；nominal_dn 公称口径，外径、英制和俗称按对照表归到公称口径；
 * outer_diameter 外径；none 不归一
 */
export type DimensionSpecNorm = 'exact' | 'numeric' | 'square_tube' | 'nominal_dn' | 'outer_diameter' | 'none'

/** 披露层级路径的某一级上，一个维度到多细。value 单一规格或实际取值，band 段，all 不分，none 模板没有这个维度 */
export type DimensionGrain = 'value' | 'band' | 'all' | 'none'

/** 标准规格、标准取值的状态。candidate 候选（上传里出现过、还没有评审入表），enabled 已启用，disabled 已停用 */
export type DimensionValueStatus = 'candidate' | 'enabled' | 'disabled'

/** 怎么分段。cut 按数值的分段点，group 把规格逐个归到段，ratio 按“实际单重 ÷ 理论单重”的比值分段（公斤段） */
export type DimensionBandKind = 'cut' | 'group' | 'ratio'

/** 公称口径与外径对照表里的一行是什么。std_od 标准外径，od 企业常报的外径写法，inch 英制或俗称 */
export type DimensionDnEntryKind = 'std_od' | 'od' | 'inch'

/**
 * 归一以后一个维度落到了哪里。matched 对上了清单或取值表里已启用的一个取值；other 数值不在标准取值表内，归“其他壁厚”这样的成员；
 * blank 没有填，归“未填宽度”这样的成员；unlisted 规格不在标准规格清单内，按原写法保留，只参与规格段及以上的层级
 */
export type DimensionTrialKind = 'matched' | 'other' | 'blank' | 'unlisted'

/**
 * 变更类型。spec_add 新增标准规格，value_add 新增标准取值（含候选入表），candidate_add 登记候选取值，candidate_drop 忽略候选取值，
 * value_enable 启用，value_disable 停用，alias_add 登记别名或等价写法，alias_remove 去掉别名，
 * dn_entry_add 对照表新增公称口径或写法，dn_entry_remove 对照表去掉一种写法，
 * merge_group_save 新建或调整规格合并组，merge_group_dissolve 解散规格合并组，tolerance_adjust 调整外径匹配容差，
 * band_publish 分段字典发布新版本，theory_weight_save 保存理论重量
 */
export type DimensionChangeType = 'spec_add' | 'value_add' | 'candidate_add' | 'candidate_drop' | 'value_enable' | 'value_disable' | 'alias_add' | 'alias_remove' | 'dn_entry_add' | 'dn_entry_remove' | 'merge_group_save' | 'merge_group_dissolve' | 'tolerance_adjust' | 'band_publish' | 'theory_weight_save'

/** 变更的是什么。std_value 标准规格或标准取值，alias 别名，dn_map 对照表，merge_group 规格合并组，tolerance 外径匹配容差，band_scheme 分段字典，theory_weight 理论重量 */
export type DimensionChangeObject = 'std_value' | 'alias' | 'dn_map' | 'merge_group' | 'tolerance' | 'band_scheme' | 'theory_weight'

/**
 * 已经入库的历史数据怎么办。backfill 在历史回补的范围内，等回补生效日按批处理；recalc 不在回补的范围内，默认不重算，可以另行申请；
 * keep 容差调小，已经入库的数据不移出；none 不涉及历史数据
 */
export type DimensionHistoryHandling = 'backfill' | 'recalc' | 'keep' | 'none'

/** 一个维度的定义 */
export interface DimensionDef {
  dimId: string
  /** 模板里的第几个维度 */
  seq: number
  /** 维度编码，如 SPEC、WALL_THICKNESS */
  dimCode: string
  name: string
  /** 单位；没有时是 null */
  unit: string | null
  /** 只对这一个品名的定义；模板默认的是 null */
  productId: string | null
  discloseMode: DimensionDiscloseMode
  valueSource: DimensionValueSource
  specNorm: DimensionSpecNorm
  /** 数值修约到小数点后几位；不是数值的维度是 null */
  roundScale: number | null
  /** 不在取值表里的数值归到的成员叫什么，如“其他厚度”；没有另起名字时是 null */
  otherLabel: string | null
  /** 没有填的归到的成员叫什么，如“未填宽度”；没有另起名字时是 null */
  blankLabel: string | null
}

/** 披露层级路径的一级。同一级可以有几条并列的走法（branchNo 不同） */
export interface DimensionRollupLevel {
  /** 第几级，1 最细，最后一级是品名 */
  levelNo: number
  branchNo: number
  /** 这一级叫什么，如“规格 × 壁厚” */
  label: string
  dim1Grain: DimensionGrain
  dim2Grain: DimensionGrain
}

/** 一个模板的维度定义和披露层级路径 */
export interface DimensionTemplate {
  templateCode: string
  name: string
  /** 各维度的定义，按维度的先后；模板默认的在前，个别品名另有的在后 */
  dims: DimensionDef[]
  /** 披露层级路径，从最细的一级到品名 */
  rollup: DimensionRollupLevel[]
}

export interface DimensionTemplateList {
  templates: DimensionTemplate[]
}

/** 标准规格清单或标准取值表里的一个取值 */
export interface DimensionStdValue {
  valueId: string
  /** 标准写法，如 DN50、50*100、2.75 */
  code: string
  /** 对上游显示成什么 */
  displayName: string
  /** 数值；不是数值的（规格）是 null */
  numValue: number | null
  sortNo: number
  status: DimensionValueStatus
  /** 落在现行分段的哪一段；这个维度不分段、或者落不到任何一段时是 null */
  bandName: string | null
}

/** 一个别名或等价写法 */
export interface DimensionAlias {
  aliasId: string
  aliasText: string
  /** 对到哪个标准取值 */
  valueId: string
  /** 只对这一家经销企业生效；对全部企业生效的是 null */
  enterpriseId: string | null
}

/** 分段字典里的一段。数值段左闭右开，首段和末段开口 */
export interface DimensionBand {
  bandId: string
  seq: number
  name: string
  /** 下界（含）；开口的首段、按规格归组的段是 null */
  lower: number | null
  /** 上界（不含）；开口的末段、按规格归组的段是 null */
  upper: number | null
  /** 按规格归组的段里的规格；数值段是空的 */
  members: string[]
}

/** 一个品名的一个维度 */
export interface DimensionProductDim {
  def: DimensionDef
  /** 标准规格或标准取值，含候选和已停用的，按排序号；取值不在这里维护的维度是空的 */
  values: DimensionStdValue[]
  aliases: DimensionAlias[]
  /** 现行的分段是哪一种；这个维度没有分段时是 null */
  bandKind: DimensionBandKind | null
  /** 现行分段的版本号；没有分段时是 null */
  bandVersionNo: number | null
  /** 现行分段的生效日期，YYYY-MM-DD；没有分段时是 null */
  bandEffectiveDate: string | null
  /** 现行分段的各段；没有分段时是空的 */
  bands: DimensionBand[]
}

/** 一个规格合并组。组里的规格对上游合为一行 */
export interface DimensionMergeGroup {
  groupId: string
  /** 对上游显示成什么：成员用“/”连起来，如 40*80/60*60 */
  name: string
  family: DimensionSpecNorm
  members: string[]
}

/** 理论重量表的一行 */
export interface DimensionTheoryWeight {
  weightId: string
  /** 型号 */
  modelCode: string
  /** 每米的理论重量，千克 */
  kgPerMeter: number
  /** 依据的标准；没有填时是 null */
  standard: string | null
}

/** 一个品名的统计维度 */
export interface DimensionProduct {
  productId: string
  productName: string
  templateCode: string
  templateName: string
  dims: DimensionProductDim[]
  /** 这个品名所在品名族的规格合并组；不按边长归一的品名是空的 */
  mergeGroups: DimensionMergeGroup[]
  /** 理论重量表；不是型材的品名是空的 */
  theoryWeights: DimensionTheoryWeight[]
}

/** 公称口径与外径对照表的一行 */
export interface DimensionDnEntry {
  mapId: string
  /** 公称口径，如 DN50 */
  dnCode: string
  kind: DimensionDnEntryKind
  /** 写法：外径的数值，或者英制、俗称 */
  text: string
  /** 外径，毫米；英制、俗称是 null */
  numValue: number | null
}

/** 一个品名的归一方式和模板默认的不一样 */
export interface DimensionNormFamily {
  productId: string
  dimId: string
  specNorm: DimensionSpecNorm
}

/** 规格归一的规则 */
export interface DimensionNormRules {
  /** 此刻生效的外径匹配容差，毫米（平台参数 ingest.outerDiameterToleranceMm） */
  toleranceMm: number
  dnEntries: DimensionDnEntry[]
  mergeGroups: DimensionMergeGroup[]
  families: DimensionNormFamily[]
}

/** 归一以后一个维度的结果 */
export interface DimensionTrialValue {
  /** 第几个维度，1 或 2 */
  seq: number
  dimId: string
  dimName: string
  kind: DimensionTrialKind
  /** 对上的标准取值；没有对上时是 null */
  valueId: string | null
  /** 对上的标准取值的标准写法；没有对上时是 null */
  code: string | null
  /** 对上游显示成什么：取值的显示写法、合并组的名称、“其他壁厚”“未填宽度”，或者原写法 */
  label: string
  /** 落在分段字典的哪一段；不分段、或者落不到任何一段时是 null */
  bandName: string | null
  /** 上传校验会给的提示码，如 DIM_VALUE_UNLISTED；没有时是 null */
  hint: string | null
}

/** 归一试算的结果 */
export interface DimensionTrial {
  productId: string
  /** 统一了乘号和直径符号以后的写法 */
  text: string
  /** 是不是没有归一成、要进待归一队列。是的话 dims 是空的 */
  pending: boolean
  /** 没有归一成的原因；归一成了是 null */
  pendingReason: string | null
  /** 各维度的结果，按维度的先后。规格写法里不带第二维度的模板只有一个 */
  dims: DimensionTrialValue[]
  /** 归到的那一个标准规格（合并以前的）；第一维度不是规格、或者不在清单里时是 null */
  specCode: string | null
  /** 所在规格合并组的名称；不在合并组里是 null */
  mergeGroup: string | null
  /** 按公称口径归一时这个公称口径的标准外径，毫米；别的情况是 null */
  stdOuterDiameter: number | null
  /** 规格写法里维度以外的内容，如板材的长度；没有时是 null */
  extra: string | null
  /** 每一步做了什么 */
  steps: string[]
}

/** 变更日志的一条 */
export interface DimensionChangeLog {
  /** 日志的标识。归一回补批次用它引用要回补的变更 */
  logId: string
  /** 生效的时间 */
  occurredAt: string
  /** 复核通过的时间；不经过复核的（如上传时自动登记的候选取值）是 null */
  reviewedAt: string | null
  /** 提交这次变更的人的姓名 */
  operatorName: string
  changeType: DimensionChangeType
  /** 是不是处理待归一队列里的写法得来的 */
  fromPending: boolean
  objectType: DimensionChangeObject
  objectId: string
  objectName: string
  /** 品名；不针对一个品名的（对照表、合并组、容差）是 null */
  productId: string | null
  /** 维度；不针对一个维度的是 null */
  dimId: string | null
  /** 只对这一家经销企业生效的别名是哪一家；别的情况是 null */
  enterpriseId: string | null
  /** 涉及的规格写法（企业上报的原样）；没有时是 null */
  rawText: string | null
  /** 去向的规格：这种写法归到哪个标准规格或标准取值；没有时是 null */
  targetCode: string | null
  historyHandling: DimensionHistoryHandling
  /** 变更内容 */
  content: string
  /** 影响评估；没有时是 null */
  impact: string | null
  /** 变更单号；没有时是 null */
  changeRef: string | null
}

/** 变更日志的一页，从新到旧 */
export interface DimensionChangeLogPage {
  items: DimensionChangeLog[]
  /** 取下一页用的游标；没有下一页时是 null */
  nextCursor: string | null
}

/** 材质牌号、品牌的状态。enabled 启用，disabled 停用（停用的不再匹配，它的词仍然占着） */
export type MaterialStatus = 'enabled' | 'disabled'

/** 一个材质牌号和它的别名 */
export interface MaterialGrade {
  gradeId: string
  /** 标准牌号，全平台唯一，建好以后不改 */
  code: string
  /** 钢种（归并）；没有时是 null */
  steelFamily: string | null
  /** 执行标准；没有登记时是 null */
  standard: string | null
  /** 国标的对照牌号（近似对应）；没有直接对应时是 null */
  gbGrade: string | null
  /** 美标的对照牌号（近似对应）；没有直接对应时是 null */
  astmGrade: string | null
  /** 日标的对照牌号（近似对应）；没有直接对应时是 null */
  jisGrade: string | null
  /** 欧标的对照牌号（近似对应）；没有直接对应时是 null */
  enGrade: string | null
  status: MaterialStatus
  /** 别名（用于自动匹配），按登记的先后；不含标准牌号自己 */
  aliases: string[]
}

/** 牌号的一页，按牌号标识从小到大 */
export interface MaterialGradePage {
  items: MaterialGrade[]
  /** 取下一页用的游标；没有下一页时是 null */
  nextCursor: string | null
}

/** 一个品名用到的牌号 */
export interface MaterialGradeList {
  items: MaterialGrade[]
}

/** 一个品牌，连同所属的生产厂家、别名、适用的大类和归属 */
export interface MillBrand {
  brandId: string
  /** 品牌名称，建好以后不改 */
  name: string
  /** 是不是标准值“无品牌”：不对应生产厂家、不关联企业，永远计入“其他品牌” */
  standardValue: boolean
  /** 所属的生产厂家的标识；标准值“无品牌”是 null */
  millId: string | null
  /** 所属的生产厂家的标准名；标准值“无品牌”是 null */
  millName: string | null
  /** 生产厂家所属的集团；没有登记时是 null */
  groupName: string | null
  /** 简称、别名（用于自动匹配），按登记的先后；不含品牌名称自己 */
  aliases: string[]
  /** 适用的大类的编码（品类树的 categoryCode），按登记的先后；品牌只在这些大类里识别和匹配 */
  categoryCodes: string[]
  /** 登记在哪家企业名下（企业标识）；没有关联时是 null */
  ownerEnterpriseId: string | null
  /** 归属企业的名称，取企业档案里的名称；没有关联、或者企业档案里没有这家企业时是 null */
  ownerName: string | null
  /** 归属依据（商标注册号或授权文件）；没有关联时是 null */
  ownerBasis: string | null
  /** 没有关联的说明，例如“该厂家尚未入驻”；已经关联或者没有说明时是 null */
  linkNote: string | null
  status: MaterialStatus
  /** 字典版本号；要等主数据变更流程做出来以后才有，现在是 null */
  version: string | null
}

/** 品牌的一页，按品牌标识从小到大 */
export interface MillBrandPage {
  items: MillBrand[]
  /** 取下一页用的游标；没有下一页时是 null */
  nextCursor: string | null
}

/** 变更的是什么。grade 材质牌号，mill 生产厂家，brand 品牌 */
export type MaterialChangeObject = 'grade' | 'mill' | 'brand'

/**
 * 做了什么。create 新增，update 修改，enable 启用，disable 停用，alias 保存别名（品牌的还包括适用的大类），
 * link 品牌关联到企业，unlink 品牌解除关联
 */
export type MaterialChangeAction = 'create' | 'update' | 'enable' | 'disable' | 'alias' | 'link' | 'unlink'

/** 变更日志的一条 */
export interface MaterialChangeLog {
  logId: string
  /** 生效的时间 */
  occurredAt: string
  /** 提交这次变更的人的姓名 */
  operatorName: string
  objectType: MaterialChangeObject
  /** 牌号标识、生产厂家标识或品牌标识 */
  objectId: string
  objectName: string
  action: MaterialChangeAction
  /** 变更内容 */
  content: string
  /** 影响评估；没有时是 null */
  impact: string | null
  /** 变更单号；没有时是 null */
  changeRef: string | null
}

/** 变更日志的一页，从新到旧 */
export interface MaterialChangeLogPage {
  items: MaterialChangeLog[]
  /** 取下一页用的游标；没有下一页时是 null */
  nextCursor: string | null
}

/**
 * 上架状态（PRD 04 的 SM-05）。NOT_LISTED 未上架（还没有选上架方式，或者选了“不上架”），PENDING 待审核，
 * LISTED 已上架，DELISTED 已下架（企业改为不上架、退出，或运营下架）
 */
export type ListingStatus = 'NOT_LISTED' | 'PENDING' | 'LISTED' | 'DELISTED'

/**
 * 上架方式（DN-02）。REAL_NAME 实名，ANONYMOUS 匿名带编号，DESIGNATED 只对指定厂家可见，NONE 不上架。
 * “对指定厂家不可见”是二期的，本版没有
 */
export type ListingMode = 'REAL_NAME' | 'ANONYMOUS' | 'DESIGNATED' | 'NONE'

/**
 * 规模档（钢材），按年销售吨位分五档：BELOW_5 5 万吨以下，FROM_5_TO_20 5–20 万吨，FROM_20_TO_50 20–50 万吨，
 * FROM_50_TO_100 50–100 万吨，ABOVE_100 100 万吨以上。各档含下界、不含上界
 */
export type ListingSteelScaleBand = 'BELOW_5' | 'FROM_5_TO_20' | 'FROM_20_TO_50' | 'FROM_50_TO_100' | 'ABOVE_100'

/**
 * 数据覆盖声明（DN-03）。FULL 全量上传，MAIN_CATEGORY 部分上传：仅主营大类，DESIGNATED_WAREHOUSE 部分上传：指定仓库，
 * DESIGNATED_BRAND 部分上传：指定品牌，MAIN_CATEGORY_AND_WAREHOUSE 部分上传：仅主营大类、指定仓库，
 * MAIN_CATEGORY_AND_BRAND 部分上传：仅主营大类、指定品牌
 */
export type ListingCoverage = 'FULL' | 'MAIN_CATEGORY' | 'DESIGNATED_WAREHOUSE' | 'DESIGNATED_BRAND' | 'MAIN_CATEGORY_AND_WAREHOUSE' | 'MAIN_CATEGORY_AND_BRAND'

/** 一版画像的状态。PENDING 随上架申请等待审核，EFFECTIVE 现行，SUPERSEDED 已被后一版取代，REJECTED 审核没有通过 */
export type ListingProfileState = 'PENDING' | 'EFFECTIVE' | 'SUPERSEDED' | 'REJECTED'

/** 为什么下架。ENTERPRISE 企业自己改为不上架，OPERATOR 运营下架，EXIT 企业退出板块 */
export type ListingDelistReason = 'ENTERPRISE' | 'OPERATOR' | 'EXIT'

/** 变更记录的类型。STATUS 上架状态（申请、审核、下架），MODE 上架方式，PROFILE 企业画像 */
export type ListingChangeType = 'STATUS' | 'MODE' | 'PROFILE'

/** 谁做的。ENTERPRISE 企业自己，OPERATOR 平台运营，SYSTEM 系统（企业退出板块时自动下架） */
export type ListingActorType = 'ENTERPRISE' | 'OPERATOR' | 'SYSTEM'

/** 画像里申报的一个经营大类 */
export interface ListingCategory {
  categoryCode: string
  name: string
  /** 是不是钢材大类 */
  steel: boolean
  /** 是不是主营大类；一版画像里正好一个 */
  main: boolean
}

/** 已经从申报里去掉、但还没有到失效时间的经营大类（DN-129：去掉的自下一个数据池调整周期起生效） */
export interface ListingRetiringCategory {
  categoryCode: string
  name: string
  /** 到这个时间为止仍然算申报了 */
  effectiveTo: string
}

/**
 * 规模档（非钢材）的一档，按年销售额，单位万元，含下界、不含上界。分界值由运营在后台调整（须复核），
 * 所以一档用上下界表示，不用固定的编码
 */
export interface ListingNonSteelBand {
  /** 下界（万元），最低一档是 0 */
  lowerWan: number
  /** 上界（万元）；最高一档没有上界，不返回 */
  upperWan?: number
  /** 给人看的写法，例如“500–2000 万元” */
  label: string
  /**
   * 是不是现行分界值下的一档。画像里申报的档在分界值调整以后可能不再是现行的一档：
   * 整个落在现行某一档里的按那一档返回（current 为 true）；落不进去的原样返回，current 为 false，企业须重新选择
   */
  current: boolean
}

/** 所在地，到市（PV-71：名录里披露到市） */
export interface ListingRegion {
  provinceCode: string
  provinceName: string
  cityCode: string
  cityName: string
  /** 所在的大区，例如“华东”；匿名编号的开头用它 */
  area: string
}

/** 代理品牌。不在名录卡片上展示，只用于厂家按代理品牌筛选名录 */
export interface ListingBrand {
  brandCode: string
  name: string
}

/** 一版企业画像（DN-03）。每确认一次产生一版 */
export interface ListingProfile {
  /** 版本号，从 1 起 */
  version: number
  state: ListingProfileState
  region: ListingRegion
  /** 申报的经营大类，主营的排在最前面 */
  categories: ListingCategory[]
  brands: ListingBrand[]
  steelScaleBand?: ListingSteelScaleBand
  nonSteelScaleBand?: ListingNonSteelBand
  coverage: ListingCoverage
  /** 是否提供价格数据。跟着价格上传开关走，不由企业在画像里填；开关的来源还没有接上、或者企业只经营非钢材时不返回 */
  providesPrice?: boolean
  /** 企业确认这一版的时间 */
  confirmedAt: string
}

/** “只对指定厂家可见”名单里的一家 */
export interface ListingTarget {
  /** 购买主体的标识（一个集团是一个购买主体） */
  buyerId: string
  name: string
}

/** 上架方式、企业画像、上架状态的一条变更记录 */
export interface ListingChange {
  changeId: string
  changeType: ListingChangeType
  /** 变更的内容，例如“上架方式：实名 → 匿名带编号” */
  summary: string
  occurredAt: string
  /** 对厂家什么时候生效；等审核的（还没有生效时间）不返回 */
  effectiveAt?: string
  actorType: ListingActorType
  /** 操作人的姓名；系统做的不返回。给企业看的记录里运营人员不显示姓名 */
  actorName?: string
}

export interface ListingChangePage {
  /** 新的在前 */
  items: ListingChange[]
  /** 还有下一页时有值 */
  nextCursor?: string
}

/** 上架审核的结论。APPROVE 通过，REJECT 不通过 */
export type ListingReviewConclusion = 'APPROVE' | 'REJECT'

/** 列表里的一家企业 */
export interface ListingAdminItem {
  enterpriseId: string
  enterpriseName: string
  status: ListingStatus
  mode: ListingMode
  /** 待审核时申请的上架方式 */
  requestedMode?: ListingMode
  /** 画像里的所在地（待审核的看等待审核的那一版）；没有画像的没有 */
  region?: ListingRegion
  /** 画像里的主营大类 */
  mainCategoryName?: string
  /** 进入现在这个状态的时间 */
  statusChangedAt: string
  appliedAt?: string
}

export interface ListingAdminPage {
  items: ListingAdminItem[]
  /** 还有下一页时有值 */
  nextCursor?: string
}

export interface ListingAdminDetail {
  enterpriseId: string
  enterpriseName: string
  status: ListingStatus
  mode: ListingMode
  requestedMode?: ListingMode
  statusChangedAt: string
  /** 现在能不能审核（待审核，而且登录的人有操作权限） */
  canReview: boolean
  /** 现在能不能下架（已上架，而且登录的人有操作权限） */
  canDelist: boolean
  /** “只对指定厂家可见”的名单（待审核时是申请的名单） */
  targets: ListingTarget[]
  /** 现行的画像 */
  profile?: ListingProfile
  /** 随上架申请等待审核的画像 */
  pendingProfile?: ListingProfile
  retiringCategories: ListingRetiringCategory[]
  appliedAt?: string
  reviewedAt?: string
  reviewNote?: string
  listedAt?: string
  delistedAt?: string
  delistReason?: ListingDelistReason
  delistNote?: string
}

export interface ListingReviewRequest {
  conclusion: ListingReviewConclusion
  /** 审核意见；不通过时必填，会给企业看 */
  note?: string
}

export interface ListingDelistRequest {
  /** 下架的原因，会给企业看 */
  reason: string
}

export interface ListingAnonymousCode {
  buyerId: string
  buyerName: string
  /** 这家厂家看到的匿名编号的序号部分，例如“K4821”。完整的编号开头还有大区和大类简称，随厂家的资格范围而定 */
  code: string
}

export interface ListingAnonymousCodePage {
  items: ListingAnonymousCode[]
  /** 还有下一页时有值 */
  nextCursor?: string
}

/** 申报核对的跟进状态。FOLLOW_UP 待跟进，REMINDED 已提醒，CORRECTED 企业已更正，EXPLAINED 已说明 */
export type ListingCheckStatus = 'FOLLOW_UP' | 'REMINDED' | 'CORRECTED' | 'EXPLAINED'

/** 提醒方式。SITE_MESSAGE 站内信，SMS 短信，PHONE 电话回访 */
export type ListingRemindChannel = 'SITE_MESSAGE' | 'SMS' | 'PHONE'

/** 跟进的结果。CORRECTED 企业已更正申报，EXPLAINED 企业说明了原因、申报不用改，FOLLOW_UP 继续跟进 */
export type ListingExplainOutcome = 'CORRECTED' | 'EXPLAINED' | 'FOLLOW_UP'

/** 企业申报的一个经营大类 */
export interface ListingCheckCategory {
  categoryCode: string
  name: string
  /** 核对的这几个月里这个大类一直没有上传数据 */
  noData: boolean
}

/** 核对的这几个月里一个大类在这家企业上传数据里的占比 */
export interface ListingCheckShare {
  categoryCode: string
  name: string
  /** 占比（百分比，一位小数），这几个月各月占比的平均 */
  sharePercent: number
  /** 这个大类申报了没有；没有申报的要标出来 */
  declared: boolean
}

/** 一家企业的申报核对结果和跟进情况 */
export interface ListingCheck {
  enterpriseId: string
  enterpriseName: string
  /** 画像里的所在地（市） */
  cityName?: string
  /** 这次核对看的是连续几个月 */
  months: number
  declared: ListingCheckCategory[]
  /** 上传数据的大类分布，占比高的在前 */
  distribution: ListingCheckShare[]
  /** 上传了没有申报的大类，而且占比连续达到阈值 */
  undeclaredUploaded: boolean
  /** 有申报了的大类连续没有数据 */
  declaredNoData: boolean
  status: ListingCheckStatus
  remindCount: number
  lastRemindedAt?: string
  /** 最近一次提醒用的方式（可以不止一种）；没有提醒过的不返回 */
  lastRemindChannels?: ListingRemindChannel[]
  /** 最近一次记录的说明或提醒的附言 */
  note?: string
  /** 最近一次核对的时间 */
  checkedAt: string
}

export interface ListingCheckPage {
  items: ListingCheck[]
  /** 还有下一页时有值 */
  nextCursor?: string
}

export interface ListingRemindRequest {
  /** 提醒的方式，至少一种，可以多选（PG-O05 的提醒弹窗是多选）。选了站内信或短信的经通知组件发给企业管理员；电话回访只记一笔 */
  channels: ListingRemindChannel[]
  /** 附言，可以不填 */
  message?: string
}

export interface ListingExplainRequest {
  outcome: ListingExplainOutcome
  /** 说明，必填 */
  note: string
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

/** 申请的种类。FIRST 首次申请（含驳回、撤销后重新申请），RENEWAL 到期复核，CHANGE 资格变更（增加资格大类，随可见范围变更单走） */
export type QualificationApplicationType = 'FIRST' | 'RENEWAL' | 'CHANGE'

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

/**
 * 登记在厂家名下的品牌，在品牌字典（生产厂家与品牌）那边的情况。复核通过时平台把它关联到字典里的同名品牌，
 * 关联不上的在这里说明原因；只有现在登记着的品牌才有。
 * LINKED 字典里的同名品牌已经登记在这家企业名下；UNLINKED 字典里有可以关联的同名品牌，还没有关联；
 * NOT_FOUND 字典里没有同名的启用的品牌；NO_CATEGORY_OVERLAP 同名品牌适用的大类和企业现在有效的资格大类没有重合；
 * OWNED_BY_OTHER 同名品牌已经登记在别的企业名下；AMBIGUOUS 有不止一个符合条件的同名品牌，定不了是哪一个。
 * 除了 LINKED，要关联的都走主数据变更流程。
 */
export type QualificationBrandDictionaryLink = 'LINKED' | 'UNLINKED' | 'NOT_FOUND' | 'NO_CATEGORY_OVERLAP' | 'OWNED_BY_OTHER' | 'AMBIGUOUS'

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
  dictionaryLink?: QualificationBrandDictionaryLink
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
  /**
   * 营业执照上的经营范围，取自企业认证，只读。应用里没有接企业认证、认证那边没有这家企业或者没有给经营范围时不带。
   * 现在企业认证是替身，给的是带“（替身数据）”字样的固定文字；真的来源在 T-M9-04 接
   */
  businessScope?: string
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
  grantedBuyers?: QualificationGrantedBuyers
}

/**
 * “已取得资格的厂家”按购买主体归并以后的数。看的是和 grantedSteelOnly、grantedNonSteelOnly、grantedBoth 同一批资格
 * （状态是已通过的）：企业有已生效的集团归并关系的，算在那个购买主体的本部企业名下，同一个购买主体下的几家算一个，
 * 钢材、非钢材取并集；没有被归并的企业自己算一个；登记了还没有复核的、已解除的归并不算。所以 total 不会比企业数大，
 * 没有集团归并时两边相等。读不到购买主体的归并关系时整个对象不带
 */
export interface QualificationGrantedBuyers {
  /** 归并以后一共几个，等于下面三个数之和 */
  total: number
  /** 归并以后只有钢材大类的 */
  steelOnly: number
  /** 归并以后只有非钢材大类的 */
  nonSteelOnly: number
  /** 归并以后两类都有的（包括集团里一家有钢材、另一家有非钢材的） */
  both: number
  /** 已通过的资格太多、只按最近的一部分归并的 */
  truncated: boolean
}

/** 驳回的一个主要原因：四项审核内容里的一项，和有几份驳回的申请在这一项上被判为不满足 */
export interface QualificationRejectReason {
  check: QualificationReviewCheck
  /** 给人看的说法：这一项的叫法加上不满足时的答案，例如“是否有自己的生产能力：否” */
  label: string
  /** 这一行里有几份驳回的申请在这一项上被判为不满足 */
  count: number
}

/** 一个资格品类（或者一行小计、合计）的统计 */
export interface QualificationCategoryStat {
  /** 大类编码；小计、合计没有 */
  categoryCode?: string
  /** 大类名称；小计是“钢材小计”“非钢材小计”，合计是“合计” */
  name: string
  /** 是不是钢材。合计一行固定是 true，没有意义，不要用 */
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
  /** 现在资格有效、登记了这个大类的厂家数；小计是有钢材（非钢材）大类的，合计是至少有一个有效大类的，一家只算一次 */
  qualifiedMills: number
  /**
   * 驳回的主要原因。数这一行里驳回的申请在四项审核内容上各被判为不满足几次，次数最多的那一项就是主要原因；
   * 并列最多的都给，按四项审核内容固定的先后排。一份申请有几项不满足的，每一项各计一次。
   * 没有驳回的，或者驳回的申请都没有记哪一项不满足时是空的
   */
  mainRejectReasons: QualificationRejectReason[]
  /** 这一行驳回的申请里，没有记哪一项审核内容不满足的份数（只写了依据，或者初审四项都满足、复核驳回的），归不了类 */
  rejectedUnclassified: number
}

/**
 * 按资格品类的统计。一份申请申报多个品类的，在每个品类各计一次；小计、合计按申请份数去重：
 * 申报了钢材的在钢材小计计一次，申报了非钢材的在非钢材小计计一次，合计里每份申请只计一次
 */
export interface QualificationStats {
  /** 看最近多少天提交的申请 */
  days: number
  categories: QualificationCategoryStat[]
  steelTotal: QualificationCategoryStat
  nonSteelTotal: QualificationCategoryStat
  total: QualificationCategoryStat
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

/** 品名一级及以上的地区粒度。CITY 地级市，PROVINCE 省 */
export type DisclosureRegionGrain = 'CITY' | 'PROVINCE'

/**
 * 品名以下层级（材质、规格、规格段和实际取值）可组合的地区。只能是 NATIONAL 全国：品名以下的数只出全国的，
 * 分省、分市只出到品名（需求 21.21，PV-61、PV-112）。PROVINCE 省、CITY 地级市只会出现在 2026-12 以前的历史版本
 * 和那时候提交的变更单里；提交的变更带这两个值的一律拒绝（3980），实际执行的永远是 NATIONAL
 */
export type DisclosureSubProductRegion = 'NATIONAL' | 'PROVINCE' | 'CITY'

/** 品名一级的时间粒度。DAY 日，WEEK 周，TEN_DAY 旬，MONTH 月 */
export type DisclosureTimeGrain = 'DAY' | 'WEEK' | 'TEN_DAY' | 'MONTH'

/**
 * 最细可查的规格层级。PRODUCT 品名，MATERIAL 材质，SPEC_BAND 规格段（管材、板材不分段，指规格和实际取值）。
 * 和标准化深度的 L2、L3、L4 对应（PV-63）
 */
export type DisclosureSpecLevel = 'PRODUCT' | 'MATERIAL' | 'SPEC_BAND'

/**
 * 品名以下查询的整周期，也就是品名以下层级可组合的最细时间粒度（PV-133）。TEN_DAY 旬，MONTH 月，QUARTER 季，YEAR 年。
 * 不能配到日，不提供周。从细到粗就是这个顺序：旬比月细，月比季细，季比年细
 */
export type DisclosureWholePeriod = 'TEN_DAY' | 'MONTH' | 'QUARTER' | 'YEAR'

/**
 * 一个大类实际执行的整周期是按哪一条定的。DEFAULT 没有单独设，跟全平台默认值；
 * OWN 单独设了，和默认值一样粗或者更粗，按单独设的；
 * DEFAULT_OVER_OWN 单独设了但比默认值更细，按默认值执行。正常情况下见不到：默认值改粗的变更生效时这样的大类
 * 单独设的值已经随着改成新默认值（之后是 OWN）；只有不走流程留下的数据才会是它；
 * FINEST_TIME 品名一级实际执行的最细时间粒度比上面两个都粗（例如到月），整周期不能比它细，按它执行
 */
export type DisclosureWholePeriodBasis = 'DEFAULT' | 'OWN' | 'DEFAULT_OVER_OWN' | 'FINEST_TIME'

/**
 * 一个大类自己配置的披露粒度（现行的配置、历史版本、在途的变更、提交的请求都是它）。
 * 前四项必有；wholePeriod 是这个大类单独设的整周期，不单独设（跟全平台默认值）的是 null，请求里不给这一项也一样
 */
export interface DisclosureGranularityValue {
  finestRegion: DisclosureRegionGrain
  finestTime: DisclosureTimeGrain
  specLevel: DisclosureSpecLevel
  subProductRegion: DisclosureSubProductRegion
  /** 这个大类单独设的整周期；null 是不单独设，跟全平台默认值。单独设的不得比默认值更细 */
  wholePeriod?: DisclosureWholePeriod | null
}

/**
 * 一个大类实际执行的披露粒度：自己的配置和全平台参数合并以后的结果，五项都有值。
 * subProductRegion 一定是 NATIONAL；wholePeriod 是实际执行的整周期（全平台默认值、单独设的值、
 * 不比品名一级的最细时间粒度细的最细整周期，三者里最粗的）
 */
export interface DisclosureGranularityEffective {
  finestRegion: DisclosureRegionGrain
  finestTime: DisclosureTimeGrain
  specLevel: DisclosureSpecLevel
  subProductRegion: DisclosureSubProductRegion
  wholePeriod: DisclosureWholePeriod
}

/** 一个大类“品名以下查询的整周期”的两层取值 */
export interface DisclosureWholePeriodStatus {
  /** 这个大类有没有单独设整周期 */
  ownSet: boolean
  /** 单独设的值；没有单独设是 null */
  own: DisclosureWholePeriod | null
  defaultValue: DisclosureWholePeriod
  effective: DisclosureWholePeriod
  /** 实际执行的值，显示用（旬、月、季、年） */
  effectiveLabel: string
  basis: DisclosureWholePeriodBasis
  /**
   * 单独设的值是不是比全平台默认值更细。是的话按默认值执行，页面上要提示。正常情况下是 false：
   * 默认值改粗的变更生效时，单独设得更细的大类已经随着变粗
   */
  ownFinerThanDefault: boolean
}

/** 全平台默认值在途的变更（待复核或待生效）。复核、撤回、撤销用参数中心的操作 */
export interface DisclosureWholePeriodDefaultInFlight {
  /** 变更标识 */
  changeId: string
  /** 申请编号 */
  changeNo: string
  status: ParamChangeStatus
  direction: ParamChangeDirection
  value: DisclosureWholePeriod
  /** 变更后的默认值，显示用 */
  valueLabel: string
  /** 生效时间。复核通过后即生效的变更在复核之前没有 */
  effectiveAt?: string
  /** 是不是当前登录的人提交的 */
  submittedByMe: boolean
  impact?: ParamChangeImpact
}

/**
 * “品名以下查询的整周期”的全平台默认值。它是平台参数，在这里只读；
 * 修改用参数中心的 submitParamChange（变更类型 PLATFORM_PARAM，对象键是 paramCode）
 */
export interface DisclosureWholePeriodDefault {
  /** 这个默认值在参数中心里的参数编码（disclosure.wholePeriod） */
  paramCode: string
  value: DisclosureWholePeriod
  /** 现在生效的默认值，显示用 */
  label: string
  inFlight?: DisclosureWholePeriodDefaultInFlight
}

/** 全平台默认值改成另一档以后一个大类的变化 */
export interface DisclosureWholePeriodImpactItem {
  /** 大类编码 */
  categoryCode: string
  /** 大类名称 */
  categoryName: string
  /** 大类启用没有 */
  categoryEnabled: boolean
  /** 这个大类有没有单独设整周期 */
  ownSet: boolean
  /** 单独设的值；没有单独设是 null */
  own: DisclosureWholePeriod | null
  /** 默认值的变更生效以后这个大类单独设的值：随着变粗的（overridden）是新默认值，别的和 own 一样；没有单独设是 null */
  ownAfter: DisclosureWholePeriod | null
  effectiveBefore: DisclosureWholePeriod
  effectiveAfter: DisclosureWholePeriod
  /** 实际执行的整周期变没变 */
  changed: boolean
  /** 单独设的值比新默认值更细：默认值的变更生效时，它单独设的值随着改成新默认值，仍算单独设 */
  overridden: boolean
}

/** 全平台默认值改成另一档的影响说明 */
export interface DisclosureWholePeriodImpact {
  currentDefault: DisclosureWholePeriod
  /** 现在生效的默认值，显示用 */
  currentDefaultLabel: string
  newDefault: DisclosureWholePeriod
  /** 打算改成的默认值，显示用 */
  newDefaultLabel: string
  /** 调细是 LOOSEN（放宽），调粗是 TIGHTEN（收紧）；和现在的默认值一样是 null */
  direction: ParamChangeDirection | null
  /** 实际执行的整周期会变的大类有几个 */
  changedCount: number
  /** 单独设得比新默认值更细、默认值生效时随着变粗的大类有几个 */
  overriddenCount: number
  /** 按品类树的顺序，每个大类一条，停用的大类也在里面 */
  items: DisclosureWholePeriodImpactItem[]
}

/** 一个大类在途的变更（待复核或待生效） */
export interface DisclosureGranularityInFlight {
  /** 变更标识，复核、撤回、撤销时用它调参数中心的操作 */
  changeId: string
  /** 申请编号 */
  changeNo: string
  status: ParamChangeStatus
  direction: ParamChangeDirection
  value: DisclosureGranularityValue
  /** 变更后的配置，显示用 */
  valueLabel: string
  /** 生效时间。复核通过后即生效的变更在复核之前没有 */
  effectiveAt?: string
  /** 是不是当前登录的人提交的。是的话页面上禁用复核并说明原因 */
  submittedByMe: boolean
}

/** 一个大类现行的披露粒度 */
export interface DisclosureGranularityItem {
  /** 大类编码 */
  categoryCode: string
  /** 大类名称 */
  categoryName: string
  /** 大类启用没有。停用的大类只能看，不能调整 */
  categoryEnabled: boolean
  /** 大类当前的标准化深度，2 到 5；大类下面没有启用的品名时没有 */
  depth?: number
  /** 标准化深度的名称（品名、材质、规格段、单规格） */
  depthName?: string
  value: DisclosureGranularityValue
  /** 现行的配置，显示用 */
  valueLabel: string
  effective: DisclosureGranularityEffective
  wholePeriodStatus: DisclosureWholePeriodStatus
  /** 规格段下钻开放没有：配置到了规格段，并且标准化深度达到了 L4 */
  specBandDrillOpen: boolean
  /** 现行的是第几个生效版本；0 是起步值，还没有生效过任何变更 */
  versionNo: number
  /** 现行的是不是起步值。起步值里品名以下可组合的地区是全国、整周期不单独设（跟全平台默认值，起步是旬），业务方已确认（需求 21.21、21.23，N-89）；其余三项照原型的示例，业务方还没有确认 */
  initial: boolean
  /** 现行版本实际生效的时间；起步值没有 */
  effectiveFrom?: string
  inFlight?: DisclosureGranularityInFlight
  /** 当前登录的人现在能不能提交这个大类的变更：有修改权限、大类启用、没有在途的变更 */
  canSubmit: boolean
}

/** 一个可选的取值 */
export interface DisclosureGranularityOption {
  /** 取值 */
  value: string
  /** 显示用的文字 */
  label: string
}

/**
 * 五项各自可选的取值，从细到粗。subProductRegion 只有全国一个选项；
 * wholePeriod 是单独设时可选的四档，不单独设（提交时给 null）不在选项里，由页面自己加一项
 */
export interface DisclosureGranularityOptions {
  finestRegion: DisclosureGranularityOption[]
  finestTime: DisclosureGranularityOption[]
  specLevel: DisclosureGranularityOption[]
  subProductRegion: DisclosureGranularityOption[]
  wholePeriod: DisclosureGranularityOption[]
}

/** 各大类现行的披露粒度 */
export interface DisclosureGranularityList {
  /** 按品类树的顺序，停用的大类也在里面 */
  items: DisclosureGranularityItem[]
  options: DisclosureGranularityOptions
  globalFinestRegion: DisclosureRegionGrain
  globalFinestTime: DisclosureTimeGrain
  wholePeriodDefault: DisclosureWholePeriodDefault
  /** 放宽的变更至少提前公告多少天 */
  loosenAnnounceMinDays: number
  /** 这一套配置的修订号：各大类版本号之和，任何一个大类有新版本生效它就变大。全平台默认值变了它不变 */
  revision: number
}

/** 一个大类披露粒度生效过的一个版本 */
export interface DisclosureGranularityVersion {
  /** 版本号；0 是起步值 */
  versionNo: number
  value: DisclosureGranularityValue
  /** 这一版的配置，显示用 */
  valueLabel: string
  /** 是不是起步值 */
  initial: boolean
  /** 这一版实际生效的时间；起步值没有 */
  effectiveFrom?: string
  /** 对应的变更标识；起步值没有 */
  changeId?: string
  /** 对应的申请编号；起步值没有 */
  changeNo?: string
  /**
   * 这一版是不是随别的变更变粗得来的：整周期的全平台默认值改粗的变更生效时，单独设得更细的大类随它变粗，
   * 多出这样的一版（或者一条大类变更在默认值改粗以前复核通过、改粗以后才生效，生效后紧接着按默认值变粗）。
   * 是的话为 true，changeId、changeNo 是带着它变粗的那一条变更（默认值的变更是 PLATFORM_PARAM 的）；不是的没有这个字段
   */
  followUp?: boolean
}

/** 一个大类在某个时刻生效的版本 */
export interface DisclosureGranularityAt {
  /** 大类编码 */
  categoryCode: string
  /** 查的是哪个时刻 */
  time: string
  version: DisclosureGranularityVersion
}

/** 提交一个大类披露粒度的变更。大类在地址里；谁提交的从登录态来 */
export interface DisclosureGranularitySubmitRequest {
  value: DisclosureGranularityValue
  /** 变更原因 */
  reason: string
  effectiveMode: ParamEffectiveMode
  /** 生效时间。生效方式是 AT_TIME 时必填，必须晚于现在；ON_APPROVAL 时不填 */
  effectiveAt?: string
  /** 提前公告的天数，1 到 60；不填时放宽和收紧都按 7 天。生效时间不能早于现在加这么多天。关闭了提前公告的不填；不能填 0 */
  announceDays?: number
  /** 是不是关闭提前公告；不填按不关闭。只有收紧的变更可以关闭 */
  announceOff?: boolean
  /** 关闭提前公告的原因；关闭时必填，没有关闭的不填 */
  announceOffReason?: string
}

/** 新建的变更。详情、复核、撤回、撤销用参数中心的操作 */
export interface DisclosureGranularityChange {
  /** 变更标识 */
  changeId: string
  /** 申请编号 */
  changeNo: string
  status: ParamChangeStatus
  direction: ParamChangeDirection
  /** 生效时间。复核通过后即生效的变更在复核之前没有 */
  effectiveAt?: string
  /** 提前公告的天数；0 是关闭了提前公告 */
  announceDays: number
  /** 是不是关闭了提前公告 */
  announceOff?: boolean
  /** 公告排在什么时候发出：生效时间减提前公告的天数。关闭了提前公告的没有 */
  announcePlannedAt?: string
}

/** 环境。PROD 正式环境，SANDBOX 沙箱环境 */
export type AccessOpsEnv = 'PROD' | 'SANDBOX'

/** 应用的状态（PRD 04 的 SM-06）。ENABLED 启用，ROTATING 轮换中，DISABLED 已停用 */
export type AccessOpsAppStatus = 'ENABLED' | 'ROTATING' | 'DISABLED'

/** 谁停用的。ENTERPRISE 企业自己，OPERATOR 平台运营。平台只能重新启用平台停用的 */
export type AccessOpsDisabledBy = 'ENTERPRISE' | 'OPERATOR'

/**
 * 页面上“密钥状态”一列。NORMAL 正常，EXPIRING_SOON 30 日内到期，EXPIRED 已过有效期（应用没停用，但密钥已经不能用），
 * DISABLED 已停用
 */
export type AccessOpsSecretState = 'NORMAL' | 'EXPIRING_SOON' | 'EXPIRED' | 'DISABLED'

/** 平台看到的一个应用。没有密钥的任何部分，应用标识是打了码的 */
export interface AccessOpsApp {
  /** 应用的标识，停用、启用用它 */
  appId: string
  env: AccessOpsEnv
  /** 应用名称 */
  name: string
  /** 来源系统编码 */
  sourceSystem: string
  /** 来源系统的名称 */
  sourceSystemName: string
  /** 打了码的应用标识：开头四位和末四位，中间是圆点 */
  appKeyMasked: string
  status: AccessOpsAppStatus
  /** 已停用时有 */
  disabledBy?: AccessOpsDisabledBy
  /** 平台现在能不能重新启用它（已停用，而且是平台停用的） */
  canEnable: boolean
  secretState: AccessOpsSecretState
  /** 现行密钥有效期的最后一天 */
  secretExpiresOn: string
  /** 轮换中时有：新旧密钥并行到这一天结束 */
  parallelUntil?: string
  /** 近 30 天里最近一次调用的时间；没有调用过不返回 */
  lastCalledAt?: string
}

export interface AccessOpsAppList {
  /** 正式环境的在前，各自按来源系统编码排 */
  items: AccessOpsApp[]
}

/** 停用、重新启用 */
export interface AccessOpsReasonRequest {
  /** 原因，必须写，最长 200 个字 */
  reason: string
}

/**
 * 变更单的状态（SM-25）：draft 草稿，assessing 影响评估，in_review 待复核，pending_effective 待生效，
 * effective 已生效，rejected 已驳回，withdrawn 已撤回
 */
export type MasterChangeStatus = 'draft' | 'assessing' | 'in_review' | 'pending_effective' | 'effective' | 'rejected' | 'withdrawn'

/**
 * 变更的对象类型（取第一个操作的）：category 大类，product 品名，compat 品名与材质的合法组合，
 * spec_value 标准规格清单与标准取值表，dn_map 公称口径与外径对照表，merge_group 规格合并组，band 分段字典，
 * theory_weight 理论重量表，material 材质牌号，mill 生产厂家，brand 品牌
 */
export type MasterChangeObject = 'category' | 'product' | 'compat' | 'spec_value' | 'dn_map' | 'merge_group' | 'band' | 'theory_weight' | 'material' | 'mill' | 'brand'

/** 操作的种类，28 种。每种用 MasterChangeOpBody 里的哪几个字段见 backend/README.md“主数据变更流程” */
export type MasterChangeOpKind = 'category_create' | 'category_update' | 'category_acceptance' | 'product_create' | 'product_update' | 'product_move' | 'compat_save' | 'std_value_add' | 'candidate_drop' | 'std_value_status' | 'alias_add' | 'alias_remove' | 'dn_entry_add' | 'dn_entry_remove' | 'merge_group_save' | 'merge_group_dissolve' | 'band_publish' | 'theory_weight_save' | 'grade_create' | 'grade_update' | 'grade_aliases' | 'mill_create' | 'mill_update' | 'brand_create' | 'brand_matching' | 'brand_update' | 'brand_link' | 'brand_unlink'

/**
 * 历史数据怎么办：none 不涉及；no_recalc 不重算；never_recalc 不能重算（负差段和公斤段互换）；
 * recalc_on_request 默认不重算、可以申请按新方案重算；layer_open 标准化深度调整，按原规则整层开放；
 * backfill_batch 规格归一类变更，进入归一回补批次，到回补生效日集中回补
 */
export type MasterChangeHistoryTreatment = 'none' | 'no_recalc' | 'never_recalc' | 'recalc_on_request' | 'layer_open' | 'backfill_batch'

/** 调整受理范围里的一行 */
export interface MasterChangeOpAcceptance {
  categoryCode: string
  /** 这个大类受理不受理 */
  accepted: boolean
}

/** 一条单位换算 */
export interface MasterChangeOpConversion {
  /** 上传时用的单位 */
  uploadUnit: string
  /** 1 个上传单位等于多少个标准数量单位 */
  factor: number
}

/** 修改品名时的数量单位和换算 */
export interface MasterChangeOpQuantity {
  unit?: string
  conversions?: MasterChangeOpConversion[]
}

/** 修改品名时的第二维度 */
export interface MasterChangeOpDim2 {
  /** 第二维度的类型，取值同品类树接口（小写） */
  type?: string
  /** 公斤段的理论单重按什么算，取值同品类树接口（小写） */
  basis?: string
}

/** 品名与材质的一条合法组合规则 */
export interface MasterChangeOpCompatRule {
  materialCode: string
  /** 结论，取值同品类树接口（小写） */
  verdict: string
  specRange?: string
  /** 不合规时怎么处理，取值同品类树接口（小写） */
  handling?: string
}

/** 分段字典新版本里的一段 */
export interface MasterChangeOpBand {
  name: string
  /** 这一段的下界（按数值分段时）；第一段不填 */
  lower?: number
  members?: string[]
}

/**
 * 操作的内容。28 种操作的字段并在一起，每种操作只用其中几个（见 backend/README.md“主数据变更流程”的表），
 * 没有用到的不传，输出时也不带；给了这种操作不认的字段按内容不对拒绝（2801）。
 * 标识一律是文字（数字的十进制写法）。status、measureType、kind、family 这些枚举的取值同对应的主数据接口（小写）。
 * 新增品名、品名改归可以不给大类的标识而给编码（categoryCode、targetCategoryCode），用来引用同一张单里新增的大类。
 * 分段字典新版本的生效日期就是变更单的生效日期，这里不单独给。
 */
export interface MasterChangeOpBody {
  categoryId?: string
  categoryCode?: string
  code?: string
  name?: string
  steel?: boolean
  measureType?: string
  accepted?: boolean
  targetDepth?: number
  sortNo?: number
  status?: string
  acceptance?: MasterChangeOpAcceptance[]
  productId?: string
  referenceProductId?: string
  templateCode?: string
  quantityUnit?: string
  conversions?: MasterChangeOpConversion[]
  quantity?: MasterChangeOpQuantity
  dim2?: MasterChangeOpDim2
  depth?: number
  targetCategoryId?: string
  targetCategoryCode?: string
  rules?: MasterChangeOpCompatRule[]
  dimId?: string
  value?: string
  displayName?: string
  pendingText?: string
  enterpriseCount?: number
  valueId?: string
  enabled?: boolean
  aliasText?: string
  enterpriseId?: string
  fromPending?: boolean
  aliasId?: string
  dnCode?: string
  kind?: string
  text?: string
  mapId?: string
  family?: string
  groupId?: string
  members?: string[]
  bands?: MasterChangeOpBand[]
  modelCode?: string
  kgPerMeter?: number
  standard?: string
  gradeId?: string
  steelFamily?: string
  gbGrade?: string
  astmGrade?: string
  jisGrade?: string
  enGrade?: string
  aliases?: string[]
  millId?: string
  groupName?: string
  brandId?: string
  categoryCodes?: string[]
  linkNote?: string
  ownerEnterpriseId?: string
  ownerBasis?: string
}

/** 变更单里的一个操作 */
export interface MasterChangeOp {
  kind: MasterChangeOpKind
  body: MasterChangeOpBody
}

export interface MasterChangeDraftRequest {
  /** 所属大类的编码；不属于某一个大类的不填 */
  categoryCode?: string
  /** 变更的对象，给人看的写法，例如“焊管 · 壁厚分段” */
  target: string
  /** 变更内容的摘要；不填时用各个操作的名称拼出来 */
  content?: string
  /** 要做的操作，按顺序做 */
  ops: MasterChangeOp[]
}

export interface MasterChangeUpdateRequest {
  /** 详情里拿到的修订号 */
  revision: number
  categoryCode?: string
  target: string
  content?: string
  ops: MasterChangeOp[]
}

export interface MasterChangeSubmitRequest {
  /** 变更原因 */
  reason: string
  /** 生效日期，不早于今天；大类变更还要留出公示期 */
  effectiveDate: string
  /** 是否申请按新方案重算历史数据；只有历史处理是 recalc_on_request 的变更能勾。不传按不申请 */
  recalcRequested?: boolean
  /** 是否已核对权限影响评估；大类变更必须是 true。不传按没有确认 */
  impactAcked?: boolean
}

export interface MasterChangeApproveRequest {
  /** 复核意见，可以不填 */
  comment?: string
}

export interface MasterChangeRejectRequest {
  /** 驳回意见 */
  comment: string
}

/** 变更记录里的一行 */
export interface MasterChangeSummary {
  changeId: string
  /** 变更单号，例如 MDC-20261124-002 */
  changeNo: string
  objectType: MasterChangeObject
  /** 所属大类的编码；不属于某一个大类的为 null */
  categoryCode: string | null
  /** 所属大类的名称；这个编码的大类还没有时（同一张单里新增的）就是编码 */
  categoryName: string | null
  /** 变更的对象 */
  target: string
  /** 变更内容的摘要 */
  content: string
  status: MasterChangeStatus
  /** 是不是大类变更（按权限变更管理） */
  permissionChange: boolean
  /** 起草人（也是提交人） */
  submitterName: string
  /** 是不是现在登录的人起草的 */
  mine: boolean
  createdAt: string
  /** 最近一次提交的时间 */
  submittedAt: string | null
  /** 生效日期；提交以前为 null */
  effectiveDate: string | null
  /** 复核人 */
  reviewerName: string | null
  /** 实际生效的时刻 */
  activatedAt: string | null
}

export interface MasterChangePage {
  items: MasterChangeSummary[]
  /** 还有下一页时给出，取下一页时原样传回 */
  nextCursor: string | null
}

export interface MasterChangeDetail {
  changeId: string
  changeNo: string
  objectType: MasterChangeObject
  categoryCode: string | null
  categoryName: string | null
  target: string
  content: string
  status: MasterChangeStatus
  /** 是不是大类变更（按权限变更管理） */
  permissionChange: boolean
  /** 内容的修订号，修改草稿时原样传回 */
  revision: number
  ops: MasterChangeOp[]
  /** 影响评估；没有做过影响评估时不带这个字段。提交以后不再变 */
  impact?: MasterChangeImpact
  /** 最近一次生成影响评估的时间 */
  assessedAt: string | null
  /** 变更原因 */
  reason: string | null
  effectiveDate: string | null
  /** 是否申请了按新方案重算历史数据 */
  recalcRequested: boolean
  /** 提交人是否确认已核对权限影响评估 */
  impactAcked: boolean
  /** 提交时的公示期天数；不是大类变更的为 null */
  noticeDays: number | null
  submitterName: string
  /** 是不是现在登录的人起草的 */
  mine: boolean
  createdAt: string
  submittedAt: string | null
  reviewerName: string | null
  reviewedAt: string | null
  /** 复核意见；驳回时必有 */
  reviewComment: string | null
  withdrawnAt: string | null
  /** 实际生效的时刻 */
  activatedAt: string | null
  /** 到了生效日期没能生效的原因；系统会过一会儿再试 */
  applyError: string | null
}

export interface MasterChangeDiscarded {
  changeId: string
}

/** 影响评估的一行 */
export interface MasterChangeImpactRow {
  /** 评估项 */
  item: string
  /** 变更前 */
  before: string
  /** 变更后 */
  after: string
  /** 说明 */
  note: string
}

/** 历史数据怎么办 */
export interface MasterChangeImpactHistory {
  treatment: MasterChangeHistoryTreatment
  /** treatment 的中文 */
  label: string
  /** 具体的说明 */
  detail: string
}

/** 大类变更受影响的一类对象 */
export interface MasterChangeImpactObject {
  /** 对象，例如“资格大类涉及的厂家” */
  object: string
  count: number
  /** 单位，例如“家” */
  unit: string
  /** 会怎么变 */
  change: string
}

/** 大类变更后一家厂家的范围变化 */
export interface MasterChangeImpactMill {
  enterpriseId: string
  name: string
  /** 它在涉及的大类里登记的自产品名 */
  ownProducts: string[]
  /** 现在的资格大类（编码） */
  before: string[]
  /** 生效后的资格大类（编码） */
  after: string[]
  note: string
  /** 会不会失去范围 */
  loss: boolean
}

/** 大类变更的权限影响评估 */
export interface MasterChangeImpactPermission {
  objects: MasterChangeImpactObject[]
  /** 按自产品名迁移后各厂家的范围变化 */
  mills: MasterChangeImpactMill[]
  /** 一句话的小结 */
  summary: string
  /** 会失去范围的情况；不是空的就不能提交 */
  losses: string[]
  /** 涉及的大类编码 */
  categoryCodes: string[]
  /** 公示期天数 */
  noticeDays: number
  /** 按评估当天算，最早可以填的生效日期 */
  earliestEffectiveDate: string
}

/** 复核通过后会生成的一条待回补项 */
export interface MasterChangeImpactBackfill {
  /** 第几个操作，从 0 起 */
  opIndex: number
  /** 变更种类，同统计维度变更日志（小写） */
  changeType: string
  /** 品名标识；不属于一个品名的（公称口径与外径对照表）为 null */
  productId: string | null
  productName: string
  /** 规格写法或清单变更 */
  changeText: string
  /** 去向的规格 */
  targetSpec: string | null
}

/** 一张变更单的影响评估 */
export interface MasterChangeImpact {
  rows: MasterChangeImpactRow[]
  history: MasterChangeImpactHistory
  /** 对下游的影响（字典接口） */
  downstream: string
  /** 版本怎么变 */
  version: string
  /** 要提醒提交人和复核人的事 */
  warnings: string[]
  /** 大类变更的权限影响评估；不是大类变更的不带这个字段 */
  permission?: MasterChangeImpactPermission
  /** 复核通过后会生成的待回补项；没有时是空的 */
  backfill: MasterChangeImpactBackfill[]
}

/** 归一回补批次的状态：pending 待执行，running 执行中，published 已发布，check_failed 发布前检查没过、整批未发布 */
export type NormBackfillBatchStatus = 'pending' | 'running' | 'published' | 'check_failed'

/** 回补生效周期：ten_day 每旬一次（每月 1 日、11 日、21 日，默认），monthly 每自然月一次，quarterly 每自然季度一次 */
export type NormBackfillFrequency = 'ten_day' | 'monthly' | 'quarterly'

export interface NormBackfillBatch {
  batchId: string
  /** 回补生效日 */
  effectiveDate: string
  status: NormBackfillBatchStatus
  startedAt: string | null
  finishedAt: string | null
  /** 执行结果的说明 */
  note: string | null
}

export interface NormBackfillBatchPage {
  items: NormBackfillBatch[]
  nextCursor: string | null
}

export interface NormBackfillOverview {
  /** 下一个回补生效日 */
  nextEffectiveDate: string
  frequency: NormBackfillFrequency
  /** 最小回补批量（家） */
  minBackfillBatch: number
  /** 单元格最小贡献企业数（家） */
  k: number
  /** 下一个回补生效日的批次；还没有待回补项时不带这个字段 */
  batch?: NormBackfillBatch
  /** 这个批次现在有多少待回补项 */
  itemCount: number
}

/** 一条待回补项，和它的回补结果 */
export interface NormBackfillItem {
  itemId: string
  batchId: string
  /** 来自哪张主数据变更 */
  changeId: string
  changeNo: string
  /** 变更种类，同统计维度变更日志（小写） */
  changeType: string
  /** 品名标识；不属于一个品名的为 null */
  productId: string | null
  productName: string
  /** 规格写法或清单变更 */
  changeText: string
  /** 去向的规格 */
  targetSpec: string | null
  /** 处理人 */
  handlerName: string
  /** 复核人 */
  reviewerName: string
  /** 复核时间 */
  reviewedAt: string
  /** 这项变更的生效日期 */
  changeEffectiveDate: string
  /** 这项变更是不是已经生效 */
  changeActivated: boolean
  /** 上一批没有达到条件、留到这一批的，是上一批的标识 */
  carriedFromBatchId: string | null
  /** 涉及企业数，只用于运营排查；批次执行以前为 null */
  enterpriseCount: number | null
  /** 影响行数；批次执行以前为 null */
  rowCount: number | null
  /** 已回补的范围；批次执行以前为 null */
  doneNote: string | null
  /** 未回补的范围和原因；批次执行以前为 null */
  missNote: string | null
}

export interface NormBackfillItemPage {
  items: NormBackfillItem[]
  nextCursor: string | null
}

/** 可见范围变更单的状态（PRD 04 的 SM-02）。PENDING_QUALIFICATION 待资格审核，PENDING_REVIEW 待复核，PENDING_EFFECTIVE 待生效，EXECUTED 已执行，REJECTED 已驳回，WITHDRAWN 已撤回 */
export type ScopeChangeStatus = 'PENDING_QUALIFICATION' | 'PENDING_REVIEW' | 'PENDING_EFFECTIVE' | 'EXECUTED' | 'REJECTED' | 'WITHDRAWN'

/** 变更类型。ADD 增加资格大类，REDUCE 减少资格大类 */
export type ScopeChangeType = 'ADD' | 'REDUCE'

/** 谁发起的。MILL 厂家的企业管理员，OPERATOR 平台运营 */
export type ScopeChangeOrigin = 'MILL' | 'OPERATOR'

/** 受影响的内容（UP-117、OP-26）。数字按提交时的情况统计，随变更单保存；available 是 false 时四个数都是 null：数据池、导出、定时任务、查询方案的来源还没有接入 */
export interface ScopeChangeImpact {
  /** 四个数有没有来源 */
  available: boolean
  /** 只因这些大类进入数据池的企业数 */
  poolEnterprises: number | null
  /** 内容含这些大类的导出文件数 */
  exportFiles: number | null
  /** 含这些大类的定时发送和拉取任务数 */
  scheduledTasks: number | null
  /** 涉及这些大类的查询方案数 */
  queryPlans: number | null
}

/** 变更单涉及的一个资格大类 */
export interface ScopeChangeCategory {
  /** 大类编码 */
  categoryCode: string
  /** 大类名称 */
  categoryName: string
  /** 是不是钢材 */
  steel: boolean
  /** 自产的品名的标识。增加：资格审核通过以前是申报的，通过以后是核实的；减少：现在登记着的 */
  productIds: string[]
  /** 自产的品名的名称，和 productIds 一一对应 */
  productNames: string[]
  impact?: ScopeChangeImpact
}

/** 做了什么。SUBMIT 发起，QUALIFICATION_PASS 资格审核通过，QUALIFICATION_REJECT 资格审核不通过，REVIEW_APPROVE 复核通过，REVIEW_REJECT 复核驳回，WITHDRAW 发起人撤回，EXECUTE 到生效日执行 */
export type ScopeChangeRecordAction = 'SUBMIT' | 'QUALIFICATION_PASS' | 'QUALIFICATION_REJECT' | 'REVIEW_APPROVE' | 'REVIEW_REJECT' | 'WITHDRAW' | 'EXECUTE'

/** 一条操作记录 */
export interface ScopeChangeRecord {
  /** 记录标识 */
  recordId: string
  /** 变更单标识 */
  changeId: string
  /** 变更单编号 */
  changeNo: string
  /** 购买主体 */
  buyerName: string
  /** 资格登记在哪家企业名下 */
  enterpriseName: string
  action: ScopeChangeRecordAction
  toStatus: ScopeChangeStatus
  /** 操作人；调度任务做的是“系统” */
  operatorName: string
  /** 原因、依据、执行的结果 */
  note?: string
  /** 时间 */
  createdAt: string
}

/** 列表里的一张范围变更单 */
export interface ScopeChangeAdminItem {
  /** 变更单标识 */
  changeId: string
  /** 变更单编号 */
  changeNo: string
  type: ScopeChangeType
  origin: ScopeChangeOrigin
  status: ScopeChangeStatus
  /** 购买主体标识 */
  buyerId: string
  /** 购买主体 */
  buyerName: string
  /** 资格登记在哪家成员企业名下 */
  enterpriseId: string
  /** 那家企业的名称 */
  enterpriseName: string
  /** 涉及的资格大类 */
  categories: ScopeChangeCategory[]
  /** 发起时写的原因 */
  reason?: string
  impact?: ScopeChangeImpact
  /** 生效日；还没有定的不带 */
  effectiveDate?: string
  /** 增加的变更单：对应的“资格变更”申请 */
  applicationId?: string
  /** 那份申请的编号 */
  applicationNo?: string
  /** 发起的时间 */
  submittedAt: string
  /** 发起的人 */
  submittedByName: string
  /** 复核的人 */
  reviewerName?: string
  /** 复核的时间 */
  reviewedAt?: string
  /** 驳回的原因；资格审核不通过时是审核的依据 */
  reviewNote?: string
  /** 执行的时间 */
  executedAt?: string
  /** 现在登录的人能不能复核（在待复核，他不是发起人，有操作权限） */
  reviewable: boolean
  /** 现在登录的人能不能撤回（在待复核，他是发起人） */
  withdrawable: boolean
}

/** 范围变更单的一页 */
export interface ScopeChangeAdminPage {
  /** 这一页 */
  items: ScopeChangeAdminItem[]
  /** 下一页的游标；没有下一页是 null */
  nextCursor: string | null
}

/** 一张范围变更单和它的操作记录 */
export interface ScopeChangeAdminDetail {
  /** 变更单标识 */
  changeId: string
  /** 变更单编号 */
  changeNo: string
  type: ScopeChangeType
  origin: ScopeChangeOrigin
  status: ScopeChangeStatus
  /** 购买主体标识 */
  buyerId: string
  /** 购买主体 */
  buyerName: string
  /** 资格登记在哪家成员企业名下 */
  enterpriseId: string
  /** 那家企业的名称 */
  enterpriseName: string
  /** 涉及的资格大类 */
  categories: ScopeChangeCategory[]
  /** 发起时写的原因 */
  reason?: string
  impact?: ScopeChangeImpact
  /** 生效日；还没有定的不带 */
  effectiveDate?: string
  /** 增加的变更单：对应的“资格变更”申请 */
  applicationId?: string
  /** 那份申请的编号 */
  applicationNo?: string
  /** 发起的时间 */
  submittedAt: string
  /** 发起的人 */
  submittedByName: string
  /** 复核的人 */
  reviewerName?: string
  /** 复核的时间 */
  reviewedAt?: string
  /** 驳回的原因；资格审核不通过时是审核的依据 */
  reviewNote?: string
  /** 执行的时间 */
  executedAt?: string
  /** 现在登录的人能不能复核（在待复核，他不是发起人，有操作权限） */
  reviewable: boolean
  /** 现在登录的人能不能撤回（在待复核，他是发起人） */
  withdrawable: boolean
  /** 这张变更单的操作记录，早的在前 */
  records: ScopeChangeRecord[]
}

/** 操作记录的一页 */
export interface ScopeChangeRecordPage {
  /** 这一页 */
  items: ScopeChangeRecord[]
  /** 下一页的游标；没有下一页是 null */
  nextCursor: string | null
}

/** 要移出哪些资格大类 */
export interface ScopeChangeReducePreviewRequest {
  /** 要移出的大类的编码 */
  categoryCodes: string[]
}

/** 减少资格大类受影响的内容 */
export interface ScopeChangeImpactPreview {
  /** 逐个大类，各带自己的 impact */
  categories: ScopeChangeCategory[]
  total: ScopeChangeImpact
}

/** 运营发起的减少资格大类 */
export interface ScopeChangeAdminReduceRequest {
  /** 要移出的大类的编码 */
  categoryCodes: string[]
  /** 原因，如“年度复核不通过”“该大类已停产” */
  reason: string
  /** 生效日期，不早于今天；复核的人可以改 */
  effectiveDate: string
  /** 已经核对受影响的内容；不是 true 不能提交 */
  impactConfirmed: boolean
}

/** 复核的结论 */
export interface ScopeChangeReviewRequest {
  /** true 复核通过，false 驳回 */
  approve: boolean
  /** 通过时定的生效日，不早于今天；不给就用发起时填的 */
  effectiveDate?: string
  /** 驳回的原因（驳回必填）；通过时的说明 */
  note?: string
}

/** 可见范围管理的指标卡 */
export interface ScopeChangeOverview {
  /** 待资格审核的变更单 */
  pendingQualification: number
  /** 待复核的变更单 */
  pendingReview: number
  /** 待生效的变更单 */
  pendingEffective: number
  /** 近 7 日范围外品类的请求次数 */
  outOfScopeRequests: number
  /** 近 7 日发起过范围外请求的厂家数 */
  outOfScopeEnterprises: number
  /** 反复增减资格大类的厂家数 */
  frequentChangeEnterprises: number
  /** 品类有效池有没有来源（数据池做出来以前是 false） */
  lowPoolAvailable: boolean
  /** 品类有效池不足的购买主体数；没有来源是 null */
  lowPoolBuyers: number | null
}

/** 购买主体的种类。SINGLE 单一企业，GROUP 关联集团 */
export type ScopeChangeBuyerType = 'SINGLE' | 'GROUP'

/** 这个大类在范围里的情况。EFFECTIVE 生效中，APPLYING 申请中（还不在范围里），PENDING_REMOVAL 已定移除、等生效日 */
export type ScopeChangeCategoryState = 'EFFECTIVE' | 'APPLYING' | 'PENDING_REMOVAL'

/** 资格来自谁。SELF 本部企业，GROUP_MEMBER 集团成员 */
export type ScopeChangeSourceKind = 'SELF' | 'GROUP_MEMBER'

/** 购买主体可见范围里的一个资格大类和它的来源 */
export interface ScopeChangeBuyerCategory {
  /** 大类编码 */
  categoryCode: string
  /** 大类名称 */
  categoryName: string
  /** 是不是钢材 */
  steel: boolean
  /** 资格登记在哪家成员企业名下 */
  sourceEnterpriseId: string
  /** 那家企业的名称 */
  sourceEnterpriseName: string
  sourceKind: ScopeChangeSourceKind
  /** 登记这个大类的那份资格申请的编号；申请中的是在审的那一份 */
  applicationNo?: string
  /** 核实的自产品名 */
  productIds: string[]
  /** 品名的名称 */
  productNames: string[]
  /** 范围生效日；申请中的不带 */
  validFrom?: string
  /** 资格有效期至；申请中的不带 */
  validTo?: string
  state: ScopeChangeCategoryState
  /** 申请中、待移除：是哪张变更单 */
  pendingChangeId?: string
  /** 待移除：哪天生效 */
  pendingEffectiveDate?: string
  /** 品类有效池的家数；没有来源是 null */
  categoryPool: number | null
}

/** 一个购买主体的可见范围 */
export interface ScopeChangeBuyerScope {
  /** 购买主体标识 */
  buyerId: string
  /** 购买主体 */
  buyerName: string
  buyerType: ScopeChangeBuyerType
  /** 成员企业数，含本部 */
  memberCount: number
  /** 可见范围里的大类，加上申请中的；同一个大类几家成员都有的各一行 */
  categories: ScopeChangeBuyerCategory[]
  /** 数据池内企业数；没有来源是 null */
  poolEnterprises: number | null
  /** 还没有办完的变更单数 */
  pendingChanges: number
}

/** 购买主体的一页 */
export interface ScopeChangeBuyerPage {
  /** 这一页 */
  items: ScopeChangeBuyerScope[]
  /** 下一页的游标；没有下一页是 null */
  nextCursor: string | null
}

/** 近 7 日一个账号对一个范围外大类的请求 */
export interface ScopeChangeOutOfScopeItem {
  /** 被变更可见范围的厂家（资格登记在它名下的那家成员企业） */
  enterpriseId: string
  /** 厂家名称 */
  enterpriseName: string
  /** 账号：人是姓名，接口应用是应用标识 */
  account: string
  /** 请求的大类 */
  categoryCode: string
  /** 大类名称 */
  categoryName: string
  /** 入口，如“数据拉取接口”“保存的查询方案” */
  entry: string
  /** 近 7 日的次数 */
  count: number
  /** 最近一次 */
  lastAt: string
}

/** 对范围外品类的请求 */
export interface ScopeChangeOutOfScope {
  /** 统计近几天 */
  windowDays: number
  /** 最近的在前 */
  items: ScopeChangeOutOfScopeItem[]
}

/** 轨迹里的一步 */
export interface ScopeChangeFrequentStep {
  /** 变更单编号 */
  changeNo: string
  type: ScopeChangeType
  /** 哪天执行的 */
  executedOn: string
}

/** 反复增减同一个大类的厂家 */
export interface ScopeChangeFrequentItem {
  /** 被变更可见范围的厂家（资格登记在它名下的那家成员企业） */
  enterpriseId: string
  /** 厂家名称 */
  enterpriseName: string
  /** 大类编码 */
  categoryCode: string
  /** 大类名称 */
  categoryName: string
  /** 窗口里已执行的增减，早的在前 */
  steps: ScopeChangeFrequentStep[]
  /** 期间的导出文件数；导出做出来以前是 null */
  exportFiles: number | null
}

/** 短期内反复增减资格大类的厂家 */
export interface ScopeChangeFrequent {
  /** 看近多少天 */
  windowDays: number
  /** 增减达到几次算 */
  threshold: number
  /** 厂家和大类 */
  items: ScopeChangeFrequentItem[]
}

/** 品类有效池不足的一个购买主体和大类 */
export interface ScopeChangeLowPoolItem {
  /** 购买主体标识 */
  buyerId: string
  /** 购买主体 */
  buyerName: string
  /** 资格大类 */
  categoryCode: string
  /** 大类名称 */
  categoryName: string
  /** 数据池内企业数 */
  poolEnterprises: number
  /** 品类有效池的家数 */
  categoryPool: number
  /** 离最小规模还差几家 */
  shortfall: number
  /** 名录里申报经营这个大类、可以选入的企业数 */
  directoryCandidates: number
}

/** 品类有效池不足的厂家 */
export interface ScopeChangeLowPool {
  /** 有没有来源 */
  available: boolean
  /** 购买主体和大类 */
  items: ScopeChangeLowPoolItem[]
}

/** 提交一起改的变更单：格子阈值 k 的新值，加上 k_价、最小回补批量里一项或两项的新值；原因、生效方式、提前公告各项共用 */
export interface ParamPairSubmitRequest {
  /** 格子阈值 k（disclosure.k）的新值，必须大于现行值 */
  kValue: string
  /** 最小回补批量（disclosure.minBackfillBatch）的新值，必须大于现行值并且不小于 k 的新值。这一项不放进变更单的不填；它和 kPriceValue 至少填一个 */
  minBackfillBatchValue?: string
  /** k_价（price.kPrice）的新值，必须大于现行值并且不低于 k 的新值。这一项不放进变更单的不填 */
  kPriceValue?: string
  /** 变更原因 */
  reason: string
  effectiveMode: ParamEffectiveMode
  /** 生效时间。生效方式是 AT_TIME 时必填，必须晚于现在；ON_APPROVAL 时不填 */
  effectiveAt?: string
  /** 提前公告的天数，1 到 60；不填按 7 天。生效时间不能早于现在加这么多天。关闭了提前公告的不填；不能填 0 */
  announceDays?: number
  /** 是不是关闭提前公告；不填按不关闭 */
  announceOff?: boolean
  /** 关闭提前公告的原因；关闭时必填，没有关闭的不填 */
  announceOffReason?: string
}

/**
 * 一条变更所属的“一起改”的变更单。一张变更单是连在一起的两条或三条变更（主的一条是格子阈值 k，
 * 其余是 k_价、最小回补批量里的一项或两项），一个申请编号，
 * 复核、驳回、撤回、申请撤销、复核撤销、生效都是整张单一起。单项变更没有这一项
 */
export interface ParamPairInfo {
  /** 变更单标识，就是主的那一条变更的变更标识 */
  pairId: string
  /** 变更单编号，就是整张单共用的那一个申请编号 */
  pairNo: string
  /** 这一条是不是主的那一条（k） */
  lead: boolean
  partner: ParamPairPartner
  /** 同一张变更单里别的各条变更：主的一条在前，其余按 k_价、最小回补批量的顺序。partner 是其中第一条，留给只认两条的调用方 */
  partners?: ParamPairPartner[]
}

/** “一起改”的变更单里别的一条变更 */
export interface ParamPairPartner {
  /** 另一条变更的变更标识 */
  changeId: string
  /** 另一条变更的申请编号（和整张单的一样） */
  changeNo: string
  /** 另一条变更的对象键（参数编码） */
  objectKey: string
  /** 另一条变更的对象的名称 */
  objectName: string
  status: ParamChangeStatus
  /** 另一条变更前的内容，显示用 */
  beforeLabel?: string
  /** 另一条变更后的内容，显示用 */
  afterLabel: string
  /** 另一条变更生效后得到的版本号；没有生效过的没有 */
  versionNo?: number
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

/**
 * 已向下游公示的披露参数的当前值。GET /api/biz/disclosure-notice
 *
 * 需求 DN-52（V0.28 修订）向下游透明账本公示的各项披露参数此刻生效的值，按账本的次序，共二十项：最小数据池规模、k 门槛、
 * 优势度 1、优势度 2、企业数展示区间、吨位修约、最细地区粒度、最细时间粒度、池变更频率、每周期可替换比例上限、
 * 回补生效周期、最小回补批量、k_价、价格优势度 1、价格优势度 2、“其他品牌”最少品牌数、“其他品牌”单一品牌占比上限、
 * 均价修约、价格覆盖率区间、价格最细时间粒度与延迟（价格类的现在就公示，不等上游价格功能开放）。
 * 清单以 sdp-common 的 PublishedDisclosureParams 为准。
 * 业务方 2026-12-04 确认（修订 OQ-466）：已经向下游公示的当前值不算秘密，可以出现在别的页面的说明文字里，
 * 所以运营后台里任何登录的人都能读；别的页面要写门槛数值的从这里取，不经参数列表。
 * 只给当前生效的值：在途的变更、历史版本、取值范围、默认值这些参数页才有的内容不在这里；
 * 公示清单以外的参数（最小变更批量、上卷保留成员数等）也不经这里出去。
 */
export function getDisclosureNotice(options?: ApiCallOptions): Promise<DisclosureNotice> {
  return request<DisclosureNotice>('/biz/disclosure-notice', { ...options, method: 'GET', operationId: 'getDisclosureNotice' })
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
 * scope 取 TO_REVIEW 是“待我复核”：状态是待复核、我有复核权限、并且不是我提交的；
 * 或者状态是撤销待复核、我有复核权限、并且不是我申请撤销的。
 * status 取 PENDING_EFFECTIVE 时把撤销待复核的也带出来（它们仍排在待生效的变更里）；取 CANCEL_REVIEW 只出撤销待复核的。
 */
export function listParamChanges(params: ListParamChangesParams = {}, options?: ApiCallOptions): Promise<ParamChangePage> {
  return request<ParamChangePage>('/biz/param-changes', { ...options, method: 'GET', operationId: 'listParamChanges', query: { scope: params.scope, paramType: params.paramType, objectKey: params.objectKey, status: params.status, cursor: params.cursor, pageSize: params.pageSize } })
}

/**
 * 提交变更。POST /api/biz/param-changes
 *
 * 提交一条变更，填写原因和生效时间（SM-26）。须双人复核的进入“待复核”，等另一个人复核；
 * 不须复核的直接进入“待生效”。同一个对象同时只能有一条在途的变更（待复核、待生效或撤销待复核）。
 * 取值在服务端按参数的类型和取值范围检查。要公告的变更（披露类参数）：放宽披露的至少提前 7 天公告、不能关闭；
 * 收紧披露的默认提前 7 天公告，可以关闭（announceOff），关闭必须填原因（announceOffReason）。
 * 开着公告的必须指定生效时间，并且不早于现在加提前的天数；公告在“生效时间减提前天数”那一刻发出。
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
 * 申请生效前撤销。POST /api/biz/param-changes/{changeId}/cancel
 *
 * 已经复核通过、还没有到生效时间的变更，申请在生效前撤销，必须填写原因。对这个对象有提交变更权限的人都可以申请，
 * 不限原提交人。须双人复核的变更进入“撤销待复核”，等另一个人复核（approveParamChangeCancel、rejectParamChangeCancel）；
 * 复核通过以前变更仍是在途，到了原定的生效时间照常生效、撤销申请随之关闭。不须复核的变更直接进入“已撤回”。
 * 已经生效的不能撤销，只能出新版本。“一起改”的变更单对其中哪一条申请都是整张单一起。
 */
export function cancelParamChange(params: CancelParamChangeParams, body: ParamCancelRequest, options?: ApiCallOptions): Promise<ParamChangeDetail> {
  return request<ParamChangeDetail>(`/biz/param-changes/${encodeURIComponent(String(params.changeId))}/cancel`, { ...options, method: 'POST', operationId: 'cancelParamChange', pathParams: { changeId: String(params.changeId) }, body })
}

/** approveParamChangeCancel 的参数 */
export interface ApproveParamChangeCancelParams {
  /** 变更标识 */
  changeId: string
}

/**
 * 复核通过撤销申请。POST /api/biz/param-changes/{changeId}/cancel/approve
 *
 * 复核通过一条生效前撤销申请：变更进入“已撤回”，现行的取值不变，到了原定的生效时间不再生效。
 * 要有这类变更的复核权限，并且不是申请撤销的人自己（原提交人可以复核别人提出的撤销申请）。
 * 此前已经发出过生效前公告的，通知全部下游原公告作废；没发过公告的不通知。
 * “一起改”的变更单对其中哪一条复核都是整张单一起。
 */
export function approveParamChangeCancel(params: ApproveParamChangeCancelParams, body: ParamCancelApproveRequest, options?: ApiCallOptions): Promise<ParamChangeDetail> {
  return request<ParamChangeDetail>(`/biz/param-changes/${encodeURIComponent(String(params.changeId))}/cancel/approve`, { ...options, method: 'POST', operationId: 'approveParamChangeCancel', pathParams: { changeId: String(params.changeId) }, body })
}

/** rejectParamChangeCancel 的参数 */
export interface RejectParamChangeCancelParams {
  /** 变更标识 */
  changeId: string
}

/**
 * 驳回撤销申请。POST /api/biz/param-changes/{changeId}/cancel/reject
 *
 * 驳回一条生效前撤销申请，必须填写意见：变更回到“待生效”，到了原定的生效时间照常生效；之后还可以再申请撤销。
 * 要有这类变更的复核权限，并且不是申请撤销的人自己。“一起改”的变更单对其中哪一条驳回都是整张单一起。
 */
export function rejectParamChangeCancel(params: RejectParamChangeCancelParams, body: ParamCancelRejectRequest, options?: ApiCallOptions): Promise<ParamChangeDetail> {
  return request<ParamChangeDetail>(`/biz/param-changes/${encodeURIComponent(String(params.changeId))}/cancel/reject`, { ...options, method: 'POST', operationId: 'rejectParamChangeCancel', pathParams: { changeId: String(params.changeId) }, body })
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

/**
 * 五个统计维度模板的维度定义和披露层级路径。GET /api/biz/admin/dimension-templates
 *
 * 运营后台“全品类主数据工作台”（PG-O07）的“统计维度模板”：每个模板的每个维度怎么披露（分段还是按实际取值）、
 * 取值从哪里来、上报的写法怎么归一、数值修约到几位，以及披露层级路径（格子不足时从最细的一级依次上卷到品名）。
 * 个别品名的归一方式和模板默认的不一样（如方矩管按边长、无缝管按外径），一并列出。
 * 只有查询。这些内容的改动走主数据变更流程（保存草稿、影响评估、另一人复核、到生效日期生效，MD-29）。
 */
export function listDimensionTemplates(options?: ApiCallOptions): Promise<DimensionTemplateList> {
  return request<DimensionTemplateList>('/biz/admin/dimension-templates', { ...options, method: 'GET', operationId: 'listDimensionTemplates' })
}

/** getDimensionProduct 的参数 */
export interface GetDimensionProductParams {
  productId: string
}

/**
 * 一个品名各维度的标准取值、别名、分段和理论重量。GET /api/biz/admin/dimension-products/{productId}
 *
 * 一个品名的每个维度：定义、标准规格清单或标准取值表（含候选取值和已停用的）、别名和等价写法、现行的分段；
 * 这个品名所在品名族的规格合并组；型材的理论重量表。管材、板材不分段，bands 是空的。
 * 候选取值只在运营后台可见（MD-27）。
 */
export function getDimensionProduct(params: GetDimensionProductParams, options?: ApiCallOptions): Promise<DimensionProduct> {
  return request<DimensionProduct>(`/biz/admin/dimension-products/${encodeURIComponent(String(params.productId))}`, { ...options, method: 'GET', operationId: 'getDimensionProduct', pathParams: { productId: String(params.productId) } })
}

/**
 * 规格归一的规则。GET /api/biz/admin/dimension-norm-rules
 *
 * “规格归一”页签要的内容：此刻生效的外径匹配容差、公称口径与外径对照表、规格合并组，
 * 以及哪些品名按边长、按公称口径、按外径归一。
 */
export function getDimensionNormRules(options?: ApiCallOptions): Promise<DimensionNormRules> {
  return request<DimensionNormRules>('/biz/admin/dimension-norm-rules', { ...options, method: 'GET', operationId: 'getDimensionNormRules' })
}

/** tryDimensionNorm 的参数 */
export interface TryDimensionNormParams {
  /** 品名 */
  productId: string
  /** 企业上报的规格写法，如 100*50*2.75 */
  spec: string
}

/**
 * 归一试算。GET /api/biz/admin/dimension-trial
 *
 * “试一试”：输入一种企业上报的规格写法，按现在生效的规则看它怎么拆、怎么归一（MD-41）。不改任何数据。
 * 只用对全部企业生效的别名，不看某一家企业自己的。
 */
export function tryDimensionNorm(params: TryDimensionNormParams, options?: ApiCallOptions): Promise<DimensionTrial> {
  return request<DimensionTrial>('/biz/admin/dimension-trial', { ...options, method: 'GET', operationId: 'tryDimensionNorm', query: { productId: params.productId, spec: params.spec } })
}

/** listDimensionChangeLogs 的参数 */
export interface ListDimensionChangeLogsParams {
  /** 上一页返回的 nextCursor，取下一页时原样传回；不传是第一页 */
  cursor?: string
  /** 每页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 取值表、分段和归一规则的变更日志。GET /api/biz/admin/dimension-change-logs
 *
 * 已经生效的变更，从新到旧：标准规格和标准取值的新增、启用、停用，候选取值的登记和忽略，别名的登记和去掉，
 * 公称口径与外径对照表、规格合并组、外径匹配容差的调整，分段字典发布新版本，理论重量的保存。
 * 每条有变更类型、复核通过的时间、去向的规格，以及已经入库的历史数据怎么办；
 * 归一回补批次按日志的标识引用其中要回补的（PV-134、MD-42）。还在复核、还没到生效日期的变更不在这里。
 */
export function listDimensionChangeLogs(params: ListDimensionChangeLogsParams = {}, options?: ApiCallOptions): Promise<DimensionChangeLogPage> {
  return request<DimensionChangeLogPage>('/biz/admin/dimension-change-logs', { ...options, method: 'GET', operationId: 'listDimensionChangeLogs', query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/** listMaterialGrades 的参数 */
export interface ListMaterialGradesParams {
  /** 上一页返回的 nextCursor，取下一页时原样传回；不传是第一页 */
  cursor?: string
  /** 每页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 材质牌号与别名：全部牌号。GET /api/biz/admin/material-grades
 *
 * 运营后台“全品类主数据工作台”用（PG-O07“材质（牌号）与别名库”，T-M1-03）。按牌号标识从小到大翻页，
 * 每个牌号带钢种（归并）、国标、美标、日标、欧标的对照牌号和它的别名；停用的牌号也在里面，由 status 区分。
 * 对照牌号是给人看的近似对应，没有直接对应时是 null；企业上报的写法按标准牌号和别名匹配。
 * 只读：新增牌号、改对照、维护别名、启用停用都要走主数据变更流程（提交、另一人复核、到生效日期生效），
 * 这里没有直接改的接口。
 */
export function listMaterialGrades(params: ListMaterialGradesParams = {}, options?: ApiCallOptions): Promise<MaterialGradePage> {
  return request<MaterialGradePage>('/biz/admin/material-grades', { ...options, method: 'GET', operationId: 'listMaterialGrades', query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/** listProductMaterialGrades 的参数 */
export interface ListProductMaterialGradesParams {
  productId: string
}

/**
 * 材质牌号与别名：一个品名用到的牌号。GET /api/biz/admin/category-products/{productId}/material-grades
 *
 * 工作台里选中一个品名以后，“材质（牌号）与别名库”页签列出的牌号（T-M1-03）：这个品名的兼容性规则里写到的标准牌号，
 * 按牌号标识从小到大，一次全给。兼容性规则里写了、材质字典里没有的牌号不在结果里。只读。
 */
export function listProductMaterialGrades(params: ListProductMaterialGradesParams, options?: ApiCallOptions): Promise<MaterialGradeList> {
  return request<MaterialGradeList>(`/biz/admin/category-products/${encodeURIComponent(String(params.productId))}/material-grades`, { ...options, method: 'GET', operationId: 'listProductMaterialGrades', pathParams: { productId: String(params.productId) } })
}

/** listMillBrands 的参数 */
export interface ListMillBrandsParams {
  /** 只要适用于这个大类的品牌；不传是全部。编码在品类树里不存在时结果是空的 */
  categoryCode?: string
  /** 上一页返回的 nextCursor，取下一页时原样传回；不传是第一页 */
  cursor?: string
  /** 每页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 生产厂家与品牌：品牌列表。GET /api/biz/admin/mill-brands
 *
 * 运营后台“全品类主数据工作台”用（PG-O07“生产厂家与品牌”，MD-31，T-M1-03）。按品牌标识从小到大翻页，
 * 每个品牌带所属的生产厂家、简称和别名、适用的大类、登记在哪家企业名下；停用的品牌也在里面，由 status 区分。
 * 钢材和非钢材的品牌都在这里；品牌只在它适用的大类里识别和匹配，不同大类里同名的品牌是两条。
 * 标准值“无品牌”（standardValue 为 true）不对应生产厂家、不关联企业。
 * 只读：新增品牌、维护别名和适用的大类、关联企业都要走主数据变更流程（关联的变更须另一人复核），这里没有直接改的接口。
 */
export function listMillBrands(params: ListMillBrandsParams = {}, options?: ApiCallOptions): Promise<MillBrandPage> {
  return request<MillBrandPage>('/biz/admin/mill-brands', { ...options, method: 'GET', operationId: 'listMillBrands', query: { categoryCode: params.categoryCode, cursor: params.cursor, pageSize: params.pageSize } })
}

/** listMaterialChangeLogs 的参数 */
export interface ListMaterialChangeLogsParams {
  /** 上一页返回的 nextCursor，取下一页时原样传回；不传是第一页 */
  cursor?: string
  /** 每页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 材质牌号、生产厂家与品牌的变更日志。GET /api/biz/admin/material-change-logs
 *
 * 已经生效的变更，从新到旧（T-M1-03）：牌号、生产厂家、品牌的新增、修改、启用、停用，别名和适用大类的保存，
 * 品牌关联企业和解除关联。还在复核、还没到生效日期的变更不在这里。
 */
export function listMaterialChangeLogs(params: ListMaterialChangeLogsParams = {}, options?: ApiCallOptions): Promise<MaterialChangeLogPage> {
  return request<MaterialChangeLogPage>('/biz/admin/material-change-logs', { ...options, method: 'GET', operationId: 'listMaterialChangeLogs', query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/** listAdminListings 的参数 */
export interface ListAdminListingsParams {
  /** 只看这个状态的 */
  status?: ListingStatus
  /** 上一页返回的 nextCursor，原样传回；第一页不传 */
  cursor?: string
  /** 一页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 平台运营后台 · 下游企业的上架情况列表。GET /api/biz/admin/listings
 *
 * 下游企业的上架情况（SM-05）：PG-O02“待审核”页签的上架审核一类看 status=PENDING 的。只含上架状态、上架方式和画像里的
 * 所在地、主营大类，不含任何销量、库存、价格数值，也不含匿名编号。
 * 带状态时按进入这个状态的时间从新到旧；不带状态时按企业标识从大到小。只要 nextCursor 有值就还有下一页；换了筛选条件要从第一页重新取。
 * 要“企业管理”的查看权限。
 */
export function listAdminListings(params: ListAdminListingsParams = {}, options?: ApiCallOptions): Promise<ListingAdminPage> {
  return request<ListingAdminPage>('/biz/admin/listings', { ...options, method: 'GET', operationId: 'listAdminListings', query: { status: params.status, cursor: params.cursor, pageSize: params.pageSize } })
}

/** getAdminListing 的参数 */
export interface GetAdminListingParams {
  /** 被操作的下游企业 */
  enterpriseId: string
}

/**
 * 平台运营后台 · 一家下游企业的上架情况。GET /api/biz/admin/listings/{enterpriseId}
 *
 * 一家企业的上架状态、上架方式、指定厂家名单、现行的画像和等待审核的画像，以及现在能不能审核、能不能下架。
 * 平台的人看一家企业的画像属于“动这家企业的数据”，每次查看留一条审计，被操作企业是这家企业。
 */
export function getAdminListing(params: GetAdminListingParams, options?: ApiCallOptions): Promise<ListingAdminDetail> {
  return request<ListingAdminDetail>(`/biz/admin/listings/${encodeURIComponent(String(params.enterpriseId))}`, { ...options, method: 'GET', operationId: 'getAdminListing', pathParams: { enterpriseId: String(params.enterpriseId) } })
}

/** reviewAdminListing 的参数 */
export interface ReviewAdminListingParams {
  /** 被操作的下游企业 */
  enterpriseId: string
}

/**
 * 平台运营后台 · 上架审核。POST /api/biz/admin/listings/{enterpriseId}/review
 *
 * 对待审核的上架申请下结论（SM-05）：通过是“待审核 → 已上架”，不通过是“待审核 → 未上架”，不通过须写原因。
 * 通过时随申请提交的画像成为现行的画像、经营大类申报生效，并按生产厂家（购买主体）分别生成匿名编号（PV-73）：
 * 不论哪种上架方式都生成，供企业以后切换为匿名时使用，编号以后不变。结果通知企业，操作留审计。
 * 要“企业管理”的操作权限。
 */
export function reviewAdminListing(params: ReviewAdminListingParams, body: ListingReviewRequest, options?: ApiCallOptions): Promise<ListingAdminDetail> {
  return request<ListingAdminDetail>(`/biz/admin/listings/${encodeURIComponent(String(params.enterpriseId))}/review`, { ...options, method: 'POST', operationId: 'reviewAdminListing', pathParams: { enterpriseId: String(params.enterpriseId) }, body })
}

/** delistAdminListing 的参数 */
export interface DelistAdminListingParams {
  /** 被操作的下游企业 */
  enterpriseId: string
}

/**
 * 平台运营后台 · 从名录下架。POST /api/biz/admin/listings/{enterpriseId}/delist
 *
 * 运营把一家已上架的企业从名录下架（SM-05 的“已上架 → 已下架”），须写原因；上架方式变成“不上架”。
 * 操作留审计，写进变更记录（企业在下游经销端看得到下架的原因）；PRD 08 第 8 节没有运营下架的通知事件，不发通知。企业以后可以重新申请上架，要再审核。已在数据池里的怎么处理是数据池的事，不在这里。
 */
export function delistAdminListing(params: DelistAdminListingParams, body: ListingDelistRequest, options?: ApiCallOptions): Promise<ListingAdminDetail> {
  return request<ListingAdminDetail>(`/biz/admin/listings/${encodeURIComponent(String(params.enterpriseId))}/delist`, { ...options, method: 'POST', operationId: 'delistAdminListing', pathParams: { enterpriseId: String(params.enterpriseId) }, body })
}

/** listAdminListingChanges 的参数 */
export interface ListAdminListingChangesParams {
  /** 被操作的下游企业 */
  enterpriseId: string
  /** 上一页返回的 nextCursor，原样传回；第一页不传 */
  cursor?: string
  /** 一页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 平台运营后台 · 一家下游企业上架方式与画像的变更记录。GET /api/biz/admin/listings/{enterpriseId}/changes
 *
 * 一家企业上架方式、画像、上架状态的变更记录，新的在前。只要 nextCursor 有值就还有下一页。
 */
export function listAdminListingChanges(params: ListAdminListingChangesParams, options?: ApiCallOptions): Promise<ListingChangePage> {
  return request<ListingChangePage>(`/biz/admin/listings/${encodeURIComponent(String(params.enterpriseId))}/changes`, { ...options, method: 'GET', operationId: 'listAdminListingChanges', pathParams: { enterpriseId: String(params.enterpriseId) }, query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/** listAdminListingAnonymousCodes 的参数 */
export interface ListAdminListingAnonymousCodesParams {
  /** 被操作的下游企业 */
  enterpriseId: string
  /** 上一页返回的 nextCursor，原样传回；第一页不传 */
  cursor?: string
  /** 一页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 平台运营后台 · 一家下游企业在各生产厂家那里的匿名编号。GET /api/biz/admin/listings/{enterpriseId}/anonymous-codes
 *
 * 一家企业在各个生产厂家（购买主体）那里的匿名编号（PV-73）：每家厂家一个，互不相同，定了以后不变。
 * 实名和编号的对应关系只在平台内部，不给任何厂家；每次查看留一条审计。按购买主体的标识升序，只要 nextCursor 有值就还有下一页。
 */
export function listAdminListingAnonymousCodes(params: ListAdminListingAnonymousCodesParams, options?: ApiCallOptions): Promise<ListingAnonymousCodePage> {
  return request<ListingAnonymousCodePage>(`/biz/admin/listings/${encodeURIComponent(String(params.enterpriseId))}/anonymous-codes`, { ...options, method: 'GET', operationId: 'listAdminListingAnonymousCodes', pathParams: { enterpriseId: String(params.enterpriseId) }, query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/** listAdminDeclarationChecks 的参数 */
export interface ListAdminDeclarationChecksParams {
  /** 只看这个跟进状态的 */
  status?: ListingCheckStatus
  /** 上一页返回的 nextCursor，原样传回；第一页不传 */
  cursor?: string
  /** 一页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 平台运营后台 · 经营大类申报核对的结果。GET /api/biz/admin/declaration-checks
 *
 * 申报的经营大类和上传的数据对不上的企业（PG-O05 的“申报核对”页签，DQ-28）：连续若干个月上传了没有申报的大类且占比达到阈值，
 * 或者申报了的大类连续若干个月没有数据。只做内部核对和提醒，不对上游展示，平台不代企业改申报。
 * 占比是各大类在这家企业上传数据里的比例，不含数量、金额。按企业标识从大到小，只要 nextCursor 有值就还有下一页。
 * 核对任务在有上传数据以后启用，启用以前这里是空的。要“非钢材下游管理”的查看权限。
 */
export function listAdminDeclarationChecks(params: ListAdminDeclarationChecksParams = {}, options?: ApiCallOptions): Promise<ListingCheckPage> {
  return request<ListingCheckPage>('/biz/admin/declaration-checks', { ...options, method: 'GET', operationId: 'listAdminDeclarationChecks', query: { status: params.status, cursor: params.cursor, pageSize: params.pageSize } })
}

/** remindAdminDeclarationCheck 的参数 */
export interface RemindAdminDeclarationCheckParams {
  /** 被操作的下游企业 */
  enterpriseId: string
}

/**
 * 平台运营后台 · 提醒企业核对经营大类申报。POST /api/biz/admin/declaration-checks/{enterpriseId}/remind
 *
 * 提醒一家申报与上传不符的企业核对并更新申报：记一次提醒（次数加一、记下时间和方式），状态变成“已提醒”，
 * 选了站内信或短信的给企业管理员发“经营大类申报与上传数据不符”的通知，只选电话回访的不发。附言只记在跟进记录里。要“非钢材下游管理”的操作权限。
 */
export function remindAdminDeclarationCheck(params: RemindAdminDeclarationCheckParams, body: ListingRemindRequest, options?: ApiCallOptions): Promise<ListingCheck> {
  return request<ListingCheck>(`/biz/admin/declaration-checks/${encodeURIComponent(String(params.enterpriseId))}/remind`, { ...options, method: 'POST', operationId: 'remindAdminDeclarationCheck', pathParams: { enterpriseId: String(params.enterpriseId) }, body })
}

/** explainAdminDeclarationCheck 的参数 */
export interface ExplainAdminDeclarationCheckParams {
  /** 被操作的下游企业 */
  enterpriseId: string
}

/**
 * 平台运营后台 · 记录企业对申报不符的说明。POST /api/biz/admin/declaration-checks/{enterpriseId}/explain
 *
 * 记下跟进的结果：企业已更正申报、企业说明了原因（申报不用改）、或者继续跟进；说明必填。
 * 平台不代企业改申报：企业已更正是指企业自己在下游经销端改了画像。
 */
export function explainAdminDeclarationCheck(params: ExplainAdminDeclarationCheckParams, body: ListingExplainRequest, options?: ApiCallOptions): Promise<ListingCheck> {
  return request<ListingCheck>(`/biz/admin/declaration-checks/${encodeURIComponent(String(params.enterpriseId))}/explain`, { ...options, method: 'POST', operationId: 'explainAdminDeclarationCheck', pathParams: { enterpriseId: String(params.enterpriseId) }, body })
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
 * 一份申请的详情：申报的内容、证明材料、材料清单、系统提示、品牌冲突、企业认证状态、营业执照经营范围、审核与变更记录。
 * 营业执照经营范围取自企业认证（只读，不落库）；应用里没有接企业认证、认证那边没有这家企业或者没有给经营范围时不带。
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
 * 已通过的资格给两套数：grantedSteelOnly、grantedNonSteelOnly、grantedBoth 是按企业数的；grantedBuyers 是按购买主体
 * 归并以后的（同一个集团下的几家算一个），读不到购买主体的归并关系时不带，不拿企业数顶替。
 * 要“厂家资格审核”的权限（运营、超级管理员）。
 */
export function getAdminQualificationOverview(options?: ApiCallOptions): Promise<QualificationOverview> {
  return request<QualificationOverview>('/biz/admin/qualification-overview', { ...options, method: 'GET', operationId: 'getAdminQualificationOverview' })
}

/**
 * 平台运营后台 · 按资格品类的统计。GET /api/biz/admin/qualification-stats
 *
 * 按资格品类看申请量、通过、驳回、在审、平均在审时长、驳回的主要原因、现在资格有效的厂家数，另有钢材、非钢材两行小计和一行合计。
 * 去重的办法：一份申请申报几个品类就在几个品类各计一次；申报了钢材的在钢材小计计一次、申报了非钢材的在非钢材小计计一次
 * （两类都报的两边各一次）；合计里每份申请只计一次，所以合计不等于各品类之和，也可能不等于两行小计之和。
 * 驳回的主要原因：驳回的申请上记着的四项审核内容里，被判为不满足的次数最多的那一项，并列的都给。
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

/**
 * 分品类披露粒度：各大类现行的配置。GET /api/biz/disclosure/granularity
 *
 * 防反推参数页（PG-O11）“分品类披露粒度”一块、全品类主数据工作台（PG-O07）按品类单独设整周期的一块：
 * 每个大类最细可查的地区、时间、规格层级，品名以下层级可组合的地区（只能是全国，需求 21.21），
 * 品名以下查询的整周期（就是品名以下层级可组合的最细时间粒度，PV-133）。
 * 每个大类带现行的配置、和全平台参数合并以后实际执行的粒度、标准化深度、在途的变更。
 * 整周期分两层（需求 21.23）：全平台默认值在 wholePeriodDefault 里（平台参数 disclosure.wholePeriod，
 * 改它用参数中心的 submitParamChange）；每个大类的 wholePeriodStatus 给出是否单独设、单独设的值、
 * 实际执行的值（默认值和单独设的值里更粗的）和它是按哪一条定的。
 * 修改走参数中心的双人复核：用 submitDisclosureGranularityChange 提交，复核、驳回、撤回、生效前撤销和变更记录
 * 用参数中心的操作（变更类型编码是 DISCLOSURE_GRANULARITY，对象键是大类编码）。
 */
export function listDisclosureGranularity(options?: ApiCallOptions): Promise<DisclosureGranularityList> {
  return request<DisclosureGranularityList>('/biz/disclosure/granularity', { ...options, method: 'GET', operationId: 'listDisclosureGranularity' })
}

/** getDisclosureWholePeriodImpact 的参数 */
export interface GetDisclosureWholePeriodImpactParams {
  /** 打算改成的默认值 */
  defaultValue: DisclosureWholePeriod
}

/**
 * 品名以下查询的整周期：全平台默认值改成另一档的影响说明。GET /api/biz/disclosure/whole-period/impact
 *
 * 全平台默认值（平台参数 disclosure.wholePeriod）改成 defaultValue 以后，各大类实际执行的整周期怎么变。
 * 提交默认值变更以前给人看的预览：默认值改粗的变更生效时，已单独设、比新默认值更细的大类单独设的值随着改成新默认值、
 * 仍算单独设（overridden 为 true 的那些，ownAfter 是改了以后的值）〔已确认，业务方 2026-12-03〕；以后默认值再改细，
 * 它们不跟着变细，要变细得另提这个大类的变更单（放宽类）。没有单独设的大类跟着默认值变。
 * 这个接口只算不存，看到的是查的那一刻的情况；defaultValue 和现在的默认值一样时各大类都没有变化。
 * 默认值的变更本身用参数中心的 submitParamChange 提交（调细是放宽类，至少提前 7 天公告；调粗是收紧类）；
 * 提交时受影响的大类会算出来存进变更单（ParamChange.impact），复核的人看那一份。
 */
export function getDisclosureWholePeriodImpact(params: GetDisclosureWholePeriodImpactParams, options?: ApiCallOptions): Promise<DisclosureWholePeriodImpact> {
  return request<DisclosureWholePeriodImpact>('/biz/disclosure/whole-period/impact', { ...options, method: 'GET', operationId: 'getDisclosureWholePeriodImpact', query: { defaultValue: params.defaultValue } })
}

/** listDisclosureGranularityVersions 的参数 */
export interface ListDisclosureGranularityVersionsParams {
  /** 大类编码 */
  categoryCode: string
}

/**
 * 分品类披露粒度：一个大类的历史版本。GET /api/biz/disclosure/granularity/{categoryCode}/versions
 *
 * 一个大类生效过的全部版本，新的在前；最后一条是起步值（版本号 0，没有对应的变更）。
 * 生效以后的版本不能改，只能出新版本（SM-26）。
 * 2026-12 以前生效的版本里，品名以下可组合的地区可能是省、地级市（那时候的规则），原样返回，只作历史，不再按它执行。
 */
export function listDisclosureGranularityVersions(params: ListDisclosureGranularityVersionsParams, options?: ApiCallOptions): Promise<DisclosureGranularityVersion[]> {
  return request<DisclosureGranularityVersion[]>(`/biz/disclosure/granularity/${encodeURIComponent(String(params.categoryCode))}/versions`, { ...options, method: 'GET', operationId: 'listDisclosureGranularityVersions', pathParams: { categoryCode: String(params.categoryCode) } })
}

/** getDisclosureGranularityAt 的参数 */
export interface GetDisclosureGranularityAtParams {
  /** 大类编码 */
  categoryCode: string
  /** 要查的时刻，不能晚于现在 */
  time: string
}

/**
 * 分品类披露粒度：某个时刻生效的是哪一版。GET /api/biz/disclosure/granularity/{categoryCode}/at
 *
 * 一个大类在给定的时刻生效的版本。那个时刻还没有生效过任何变更的，是起步值（版本号 0）。
 * 时刻不能晚于现在：待生效的变更可能被撤销，将来生效的是哪一版现在说不准。
 */
export function getDisclosureGranularityAt(params: GetDisclosureGranularityAtParams, options?: ApiCallOptions): Promise<DisclosureGranularityAt> {
  return request<DisclosureGranularityAt>(`/biz/disclosure/granularity/${encodeURIComponent(String(params.categoryCode))}/at`, { ...options, method: 'GET', operationId: 'getDisclosureGranularityAt', pathParams: { categoryCode: String(params.categoryCode) }, query: { time: params.time } })
}

/** submitDisclosureGranularityChange 的参数 */
export interface SubmitDisclosureGranularityChangeParams {
  /** 大类编码 */
  categoryCode: string
}

/**
 * 分品类披露粒度：提交一个大类的变更。POST /api/biz/disclosure/granularity/{categoryCode}/changes
 *
 * 提交一个大类披露粒度的变更，进入“待复核”，由另一个人复核通过后到生效时间生效（SM-26）。
 * 一次给出这个大类的整份配置。服务端强制的规则：品名以下可组合的地区只能是全国，带省、地级市的拒绝（3980）；
 * 整周期可以不单独设（wholePeriod 给 null 或者不给，跟全平台默认值），单独设只能是旬、月、季、年，不能配到日，不提供周，
 * 不能比全平台默认值更细（3981），也不能比这个大类品名一级的最细时间粒度更细；规格层级不能超出这个大类的标准化深度；
 * 不能比全平台的最细地区、时间粒度更细；停用的大类不能调整。
 * 有任何一项变细的算放宽（整周期比的是实际执行的值），至少提前 7 天公告并通知全部下游企业，不能关闭公告；
 * 只变粗的算收紧，默认提前 7 天公告，可以关闭公告并填原因。
 * 同一个大类同时只能有一条在途的变更。
 */
export function submitDisclosureGranularityChange(params: SubmitDisclosureGranularityChangeParams, body: DisclosureGranularitySubmitRequest, options?: ApiCallOptions): Promise<DisclosureGranularityChange> {
  return request<DisclosureGranularityChange>(`/biz/disclosure/granularity/${encodeURIComponent(String(params.categoryCode))}/changes`, { ...options, method: 'POST', operationId: 'submitDisclosureGranularityChange', pathParams: { categoryCode: String(params.categoryCode) }, body })
}

/** listEnterpriseAccessApps 的参数 */
export interface ListEnterpriseAccessAppsParams {
  /** 被查看的企业 */
  enterpriseId: string
}

/**
 * 平台运营后台 · 下游企业的接入应用与密钥状态。GET /api/biz/admin/enterprises/{enterpriseId}/access-apps
 *
 * 一家下游企业在正式环境和沙箱环境里的全部应用和密钥的状态（OP-02、US-O02），正式环境的在前，各自按来源系统编码排。
 * 平台只能看状态、停用和启用：这里没有密钥，应用标识也只给打了码的样子；平台不能替企业创建应用、轮换密钥、改白名单。
 * 查看会留一条痕。要“企业管理、名录管理”的查看权限。企业没有应用时 items 是空的。
 */
export function listEnterpriseAccessApps(params: ListEnterpriseAccessAppsParams, options?: ApiCallOptions): Promise<AccessOpsAppList> {
  return request<AccessOpsAppList>(`/biz/admin/enterprises/${encodeURIComponent(String(params.enterpriseId))}/access-apps`, { ...options, method: 'GET', operationId: 'listEnterpriseAccessApps', pathParams: { enterpriseId: String(params.enterpriseId) } })
}

/** disableEnterpriseAccessApp 的参数 */
export interface DisableEnterpriseAccessAppParams {
  /** 被操作的企业 */
  enterpriseId: string
  /** 应用的标识 */
  appId: string
}

/**
 * 平台运营后台 · 停用企业的应用。POST /api/biz/admin/enterprises/{enterpriseId}/access-apps/{appId}/disable
 *
 * 停用一家下游企业的一个应用：密钥立即失效，这个来源系统的上传被拒绝（SM-06 的“停用”）。必须写原因，留痕。
 * 平台停用的应用企业自己启用不了，要平台重新启用。
 */
export function disableEnterpriseAccessApp(params: DisableEnterpriseAccessAppParams, body: AccessOpsReasonRequest, options?: ApiCallOptions): Promise<AccessOpsApp> {
  return request<AccessOpsApp>(`/biz/admin/enterprises/${encodeURIComponent(String(params.enterpriseId))}/access-apps/${encodeURIComponent(String(params.appId))}/disable`, { ...options, method: 'POST', operationId: 'disableEnterpriseAccessApp', pathParams: { enterpriseId: String(params.enterpriseId), appId: String(params.appId) }, body })
}

/** enableEnterpriseAccessApp 的参数 */
export interface EnableEnterpriseAccessAppParams {
  /** 被操作的企业 */
  enterpriseId: string
  /** 应用的标识 */
  appId: string
}

/**
 * 平台运营后台 · 重新启用企业的应用。POST /api/biz/admin/enterprises/{enterpriseId}/access-apps/{appId}/enable
 *
 * 把平台停用的应用重新启用，原来的密钥接着用（SM-06 的“重新启用”）。必须写原因，留痕。
 * 企业自己停用的应用平台不替它启用。
 */
export function enableEnterpriseAccessApp(params: EnableEnterpriseAccessAppParams, body: AccessOpsReasonRequest, options?: ApiCallOptions): Promise<AccessOpsApp> {
  return request<AccessOpsApp>(`/biz/admin/enterprises/${encodeURIComponent(String(params.enterpriseId))}/access-apps/${encodeURIComponent(String(params.appId))}/enable`, { ...options, method: 'POST', operationId: 'enableEnterpriseAccessApp', pathParams: { enterpriseId: String(params.enterpriseId), appId: String(params.appId) }, body })
}

/** listMasterChanges 的参数 */
export interface ListMasterChangesParams {
  /** 只看这个状态的；不传是全部 */
  status?: MasterChangeStatus
  /** 上一页返回的 nextCursor，取下一页时原样传回；不传是第一页 */
  cursor?: string
  /** 每页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 主数据变更记录。GET /api/biz/admin/master-changes
 *
 * 运营后台“全品类主数据工作台”的变更记录，从新到旧。一行是一张变更单：一组对主数据的操作，一起评估、一起复核、
 * 到生效日期一起生效。状态照 PRD 04 的 SM-25：草稿、影响评估、待复核、待生效、已生效、已驳回、已撤回。
 * 列表里不带操作清单和影响评估，要看取详情。
 */
export function listMasterChanges(params: ListMasterChangesParams = {}, options?: ApiCallOptions): Promise<MasterChangePage> {
  return request<MasterChangePage>('/biz/admin/master-changes', { ...options, method: 'GET', operationId: 'listMasterChanges', query: { status: params.status, cursor: params.cursor, pageSize: params.pageSize } })
}

/**
 * 新建主数据变更（草稿）。POST /api/biz/admin/master-changes
 *
 * 建一张草稿。ops 是这张单要做的操作，按顺序做；每种操作用 MasterChangeOpBody 里的哪几个字段见 backend/README.md
 * “主数据变更流程”。这一步只检查内容本身（字段齐不齐、类型对不对），不查库；合不合主数据的规则在影响评估时才知道。
 * 草稿不是主数据的变更，不留痕。谁建的谁是起草人，只有起草人能改、能提交。
 */
export function createMasterChange(body: MasterChangeDraftRequest, options?: ApiCallOptions): Promise<MasterChangeDetail> {
  return request<MasterChangeDetail>('/biz/admin/master-changes', { ...options, method: 'POST', operationId: 'createMasterChange', body })
}

/** getMasterChange 的参数 */
export interface GetMasterChangeParams {
  changeId: string
}

/**
 * 主数据变更详情。GET /api/biz/admin/master-changes/{changeId}
 *
 * 一张变更单的全部内容：操作清单、影响评估（做过影响评估以后才有，提交以后不再变）、原因、生效日期、复核结论。
 * 大类变更（新增大类、品名改归别的大类、启用或停用大类）按权限变更管理，影响评估里带受影响的厂家名单。
 */
export function getMasterChange(params: GetMasterChangeParams, options?: ApiCallOptions): Promise<MasterChangeDetail> {
  return request<MasterChangeDetail>(`/biz/admin/master-changes/${encodeURIComponent(String(params.changeId))}`, { ...options, method: 'GET', operationId: 'getMasterChange', pathParams: { changeId: String(params.changeId) } })
}

/** updateMasterChange 的参数 */
export interface UpdateMasterChangeParams {
  changeId: string
}

/**
 * 修改草稿。POST /api/biz/admin/master-changes/{changeId}
 *
 * 只有草稿能改，只有起草人能改。revision 传详情里拿到的修订号，对不上说明草稿在别处被改过（3803）。改一次修订号加一。
 */
export function updateMasterChange(params: UpdateMasterChangeParams, body: MasterChangeUpdateRequest, options?: ApiCallOptions): Promise<MasterChangeDetail> {
  return request<MasterChangeDetail>(`/biz/admin/master-changes/${encodeURIComponent(String(params.changeId))}`, { ...options, method: 'POST', operationId: 'updateMasterChange', pathParams: { changeId: String(params.changeId) }, body })
}

/** discardMasterChange 的参数 */
export interface DiscardMasterChangeParams {
  changeId: string
}

/**
 * 放弃草稿。POST /api/biz/admin/master-changes/{changeId}/discard
 *
 * 只有草稿能放弃，只有起草人能放弃。放弃就是删掉，不留痕。
 */
export function discardMasterChange(params: DiscardMasterChangeParams, options?: ApiCallOptions): Promise<MasterChangeDiscarded> {
  return request<MasterChangeDiscarded>(`/biz/admin/master-changes/${encodeURIComponent(String(params.changeId))}/discard`, { ...options, method: 'POST', operationId: 'discardMasterChange', pathParams: { changeId: String(params.changeId) } })
}

/** assessMasterChange 的参数 */
export interface AssessMasterChangeParams {
  changeId: string
}

/**
 * 查看影响评估。POST /api/biz/admin/master-changes/{changeId}/assess
 *
 * 把草稿里的操作按现在的主数据试做一遍（做完全部回滚，主数据不变），得出影响评估：逐项的变更前后、历史数据怎么办、
 * 对下游字典的影响、版本怎么变；大类变更还有权限影响评估（受影响的厂家和下游、迁移后各厂家的范围、有没有厂家会失去范围）。
 * 状态从草稿变成影响评估。有操作不合主数据的规则时报那条规则自己的错误码，说明里写明是第几个操作，状态不变。
 */
export function assessMasterChange(params: AssessMasterChangeParams, options?: ApiCallOptions): Promise<MasterChangeDetail> {
  return request<MasterChangeDetail>(`/biz/admin/master-changes/${encodeURIComponent(String(params.changeId))}/assess`, { ...options, method: 'POST', operationId: 'assessMasterChange', pathParams: { changeId: String(params.changeId) } })
}

/** reviseMasterChange 的参数 */
export interface ReviseMasterChangeParams {
  changeId: string
}

/**
 * 从影响评估返回修改。POST /api/biz/admin/master-changes/{changeId}/revise
 *
 * 状态从影响评估回到草稿，修订号加一，之前的影响评估作废。
 */
export function reviseMasterChange(params: ReviseMasterChangeParams, options?: ApiCallOptions): Promise<MasterChangeDetail> {
  return request<MasterChangeDetail>(`/biz/admin/master-changes/${encodeURIComponent(String(params.changeId))}/revise`, { ...options, method: 'POST', operationId: 'reviseMasterChange', pathParams: { changeId: String(params.changeId) } })
}

/** submitMasterChange 的参数 */
export interface SubmitMasterChangeParams {
  changeId: string
}

/**
 * 提交复核。POST /api/biz/admin/master-changes/{changeId}/submit
 *
 * 填变更原因和生效日期，提交给另一个人复核。提交时重新评估一遍，存下来的影响评估是提交这一刻的，之后不再变。
 * 大类变更：要勾“已核对权限影响评估”（3808）；有厂家会失去范围的拦住（3806）；生效日期离今天不能少于公示期（3807，
 * 天数是参数 other.categoryChangeNoticeDays）。申请重算只有历史处理是“可以申请重算”的变更能勾（3809）。
 */
export function submitMasterChange(params: SubmitMasterChangeParams, body: MasterChangeSubmitRequest, options?: ApiCallOptions): Promise<MasterChangeDetail> {
  return request<MasterChangeDetail>(`/biz/admin/master-changes/${encodeURIComponent(String(params.changeId))}/submit`, { ...options, method: 'POST', operationId: 'submitMasterChange', pathParams: { changeId: String(params.changeId) }, body })
}

/** approveMasterChange 的参数 */
export interface ApproveMasterChangeParams {
  changeId: string
}

/**
 * 复核通过。POST /api/biz/admin/master-changes/{changeId}/approve
 *
 * 复核人不能是提交人（3805）。通过时再评估一遍：主数据在提交以后变了、操作做不成了的，通不过；大类变更再看一次失去范围和公示期。
 * 通过以后状态是待生效，到生效日期由系统让它生效，主数据在那时才变。规格归一类的操作（新增规格、登记别名、对照表新增写法）
 * 在这时生成待回补项，挂到下一个回补生效日的归一回补批次；历史数据不立即回补。
 */
export function approveMasterChange(params: ApproveMasterChangeParams, body: MasterChangeApproveRequest, options?: ApiCallOptions): Promise<MasterChangeDetail> {
  return request<MasterChangeDetail>(`/biz/admin/master-changes/${encodeURIComponent(String(params.changeId))}/approve`, { ...options, method: 'POST', operationId: 'approveMasterChange', pathParams: { changeId: String(params.changeId) }, body })
}

/** rejectMasterChange 的参数 */
export interface RejectMasterChangeParams {
  changeId: string
}

/**
 * 复核驳回。POST /api/biz/admin/master-changes/{changeId}/reject
 *
 * 复核人不能是提交人（3805）。驳回要写意见。驳回以后起草人可以退回草稿修改再提交。
 */
export function rejectMasterChange(params: RejectMasterChangeParams, body: MasterChangeRejectRequest, options?: ApiCallOptions): Promise<MasterChangeDetail> {
  return request<MasterChangeDetail>(`/biz/admin/master-changes/${encodeURIComponent(String(params.changeId))}/reject`, { ...options, method: 'POST', operationId: 'rejectMasterChange', pathParams: { changeId: String(params.changeId) }, body })
}

/** withdrawMasterChange 的参数 */
export interface WithdrawMasterChangeParams {
  changeId: string
}

/**
 * 撤回。POST /api/biz/admin/master-changes/{changeId}/withdraw
 *
 * 待复核的变更，提交人可以撤回。复核通过以后不能撤回。
 */
export function withdrawMasterChange(params: WithdrawMasterChangeParams, options?: ApiCallOptions): Promise<MasterChangeDetail> {
  return request<MasterChangeDetail>(`/biz/admin/master-changes/${encodeURIComponent(String(params.changeId))}/withdraw`, { ...options, method: 'POST', operationId: 'withdrawMasterChange', pathParams: { changeId: String(params.changeId) } })
}

/** reopenMasterChange 的参数 */
export interface ReopenMasterChangeParams {
  changeId: string
}

/**
 * 已驳回、已撤回的退回草稿。POST /api/biz/admin/master-changes/{changeId}/reopen
 *
 * 已驳回、已撤回的变更由起草人退回草稿，修订号加一，可以修改以后重新评估、提交。
 */
export function reopenMasterChange(params: ReopenMasterChangeParams, options?: ApiCallOptions): Promise<MasterChangeDetail> {
  return request<MasterChangeDetail>(`/biz/admin/master-changes/${encodeURIComponent(String(params.changeId))}/reopen`, { ...options, method: 'POST', operationId: 'reopenMasterChange', pathParams: { changeId: String(params.changeId) } })
}

/**
 * 归一回补概况。GET /api/biz/admin/norm-backfill
 *
 * 下一个回补生效日、回补生效周期和最小回补批量（参数 disclosure.backfillFrequency、disclosure.minBackfillBatch）、
 * 下一个回补生效日的批次和它现在有多少待回补项。规格归一引起的历史回补只在回补生效日由系统集中执行，
 * 没有手工提前回补、单项强制回补的入口。
 */
export function getNormBackfillOverview(options?: ApiCallOptions): Promise<NormBackfillOverview> {
  return request<NormBackfillOverview>('/biz/admin/norm-backfill', { ...options, method: 'GET', operationId: 'getNormBackfillOverview' })
}

/** listNormBackfillBatches 的参数 */
export interface ListNormBackfillBatchesParams {
  /** 上一页返回的 nextCursor，取下一页时原样传回；不传是第一页 */
  cursor?: string
  /** 每页多少条，不传是 20 */
  pageSize?: number
}

/**
 * 历次归一回补批次。GET /api/biz/admin/norm-backfill/batches
 *
 * 按回补生效日从新到旧。
 */
export function listNormBackfillBatches(params: ListNormBackfillBatchesParams = {}, options?: ApiCallOptions): Promise<NormBackfillBatchPage> {
  return request<NormBackfillBatchPage>('/biz/admin/norm-backfill/batches', { ...options, method: 'GET', operationId: 'listNormBackfillBatches', query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/** listNormBackfillItems 的参数 */
export interface ListNormBackfillItemsParams {
  batchId: string
  /** 上一页返回的 nextCursor，取下一页时原样传回；不传是第一页 */
  cursor?: string
  /** 每页多少条，不传是 50 */
  pageSize?: number
}

/**
 * 一个批次的待回补项和结果。GET /api/biz/admin/norm-backfill/batches/{batchId}/items
 *
 * 按生成的先后。涉及企业数、影响行数、已回补和未回补的范围要等批次执行以后才有，之前是 null。
 */
export function listNormBackfillItems(params: ListNormBackfillItemsParams, options?: ApiCallOptions): Promise<NormBackfillItemPage> {
  return request<NormBackfillItemPage>(`/biz/admin/norm-backfill/batches/${encodeURIComponent(String(params.batchId))}/items`, { ...options, method: 'GET', operationId: 'listNormBackfillItems', pathParams: { batchId: String(params.batchId) }, query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/**
 * 平台运营后台 · 可见范围管理的指标卡。GET /api/biz/admin/scope/overview
 *
 * 待处理的范围变更各有几张、近 7 日范围外品类的请求、反复增减资格大类的厂家数、品类有效池不足的厂家数。
 * 要“可见范围管理”的权限（运营、超级管理员可操作，安全审计员只读）。
 */
export function getAdminScopeOverview(options?: ApiCallOptions): Promise<ScopeChangeOverview> {
  return request<ScopeChangeOverview>('/biz/admin/scope/overview', { ...options, method: 'GET', operationId: 'getAdminScopeOverview' })
}

/** listAdminScopeBuyers 的参数 */
export interface ListAdminScopeBuyersParams {
  /** 上一页返回的 nextCursor；不给是第一页 */
  cursor?: string
  /** 一页多少条，1 到 50，不给是 20（每个购买主体都要另查成员和资格，一页给得少） */
  pageSize?: number
}

/**
 * 平台运营后台 · 各购买主体的可见范围。GET /api/biz/admin/scope/buyers
 *
 * 有效的购买主体一页：可见范围（各成员企业有效资格大类的并集）和每个大类的来源（哪家成员企业的哪份资格申请），加上还在办的变更带来的“申请中”“待移除”。范围由资格登记得出，这里只看，改只能走变更单。
 * 要“可见范围管理”的权限（运营、超级管理员可操作，安全审计员只读）。
 */
export function listAdminScopeBuyers(params: ListAdminScopeBuyersParams = {}, options?: ApiCallOptions): Promise<ScopeChangeBuyerPage> {
  return request<ScopeChangeBuyerPage>('/biz/admin/scope/buyers', { ...options, method: 'GET', operationId: 'listAdminScopeBuyers', query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/** listAdminScopeChanges 的参数 */
export interface ListAdminScopeChangesParams {
  /** 购买主体或企业名称里含这几个字 */
  keyword?: string
  /** 只看这种类型 */
  type?: ScopeChangeType
  /** 只看这个状态 */
  status?: ScopeChangeStatus
  /** 上一页返回的 nextCursor；不给是第一页 */
  cursor?: string
  /** 一页多少条，1 到 100，不给是 20 */
  pageSize?: number
}

/**
 * 平台运营后台 · 范围变更单的列表。GET /api/biz/admin/scope/changes
 *
 * 变更单一页，新的在前。可以按购买主体名称、类型、状态筛。
 * 要“可见范围管理”的权限（运营、超级管理员可操作，安全审计员只读）。
 */
export function listAdminScopeChanges(params: ListAdminScopeChangesParams = {}, options?: ApiCallOptions): Promise<ScopeChangeAdminPage> {
  return request<ScopeChangeAdminPage>('/biz/admin/scope/changes', { ...options, method: 'GET', operationId: 'listAdminScopeChanges', query: { keyword: params.keyword, type: params.type, status: params.status, cursor: params.cursor, pageSize: params.pageSize } })
}

/** getAdminScopeChange 的参数 */
export interface GetAdminScopeChangeParams {
  /** 变更单标识 */
  changeId: string
}

/**
 * 平台运营后台 · 一张范围变更单。GET /api/biz/admin/scope/changes/{changeId}
 *
 * 变更单的内容、受影响的内容和它的操作记录。
 * 要“可见范围管理”的权限（运营、超级管理员可操作，安全审计员只读）。
 */
export function getAdminScopeChange(params: GetAdminScopeChangeParams, options?: ApiCallOptions): Promise<ScopeChangeAdminDetail> {
  return request<ScopeChangeAdminDetail>(`/biz/admin/scope/changes/${encodeURIComponent(String(params.changeId))}`, { ...options, method: 'GET', operationId: 'getAdminScopeChange', pathParams: { changeId: String(params.changeId) } })
}

/** previewAdminScopeReduce 的参数 */
export interface PreviewAdminScopeReduceParams {
  /** 被变更可见范围的厂家（资格登记在它名下的那家成员企业） */
  enterpriseId: string
}

/**
 * 平台运营后台 · 发起减少以前看受影响的内容。POST /api/biz/admin/scope/enterprises/{enterpriseId}/reduce-preview
 *
 * 运营发起减少资格大类以前，按选的企业和大类算受影响的内容（OP-26）。只算不存。
 * 要“可见范围管理”的权限（运营、超级管理员可操作，安全审计员只读）。
 */
export function previewAdminScopeReduce(params: PreviewAdminScopeReduceParams, body: ScopeChangeReducePreviewRequest, options?: ApiCallOptions): Promise<ScopeChangeImpactPreview> {
  return request<ScopeChangeImpactPreview>(`/biz/admin/scope/enterprises/${encodeURIComponent(String(params.enterpriseId))}/reduce-preview`, { ...options, method: 'POST', operationId: 'previewAdminScopeReduce', pathParams: { enterpriseId: String(params.enterpriseId) }, body })
}

/** submitAdminScopeReduce 的参数 */
export interface SubmitAdminScopeReduceParams {
  /** 被变更可见范围的厂家（资格登记在它名下的那家成员企业） */
  enterpriseId: string
}

/**
 * 平台运营后台 · 发起减少资格大类的范围变更。POST /api/biz/admin/scope/enterprises/{enterpriseId}/reduce
 *
 * 运营发起（年度复核不通过、该大类已停产等）。提交以后是“待复核”（SM-02），须由另一人复核；复核以前发起人可以撤回。
 * 要写原因和生效日期（不早于今天），并确认已经核对受影响的内容。不能移出全部大类。这家企业的厂家资格现在要是有效的。留痕，记被操作的企业。
 * 要“可见范围管理”的权限（运营、超级管理员可操作，安全审计员只读）。
 */
export function submitAdminScopeReduce(params: SubmitAdminScopeReduceParams, body: ScopeChangeAdminReduceRequest, options?: ApiCallOptions): Promise<ScopeChangeAdminDetail> {
  return request<ScopeChangeAdminDetail>(`/biz/admin/scope/enterprises/${encodeURIComponent(String(params.enterpriseId))}/reduce`, { ...options, method: 'POST', operationId: 'submitAdminScopeReduce', pathParams: { enterpriseId: String(params.enterpriseId) }, body })
}

/** reviewAdminScopeChange 的参数 */
export interface ReviewAdminScopeChangeParams {
  /** 变更单标识 */
  changeId: string
}

/**
 * 平台运营后台 · 复核范围变更。POST /api/biz/admin/scope/changes/{changeId}/review
 *
 * 复核通过（SM-02“待复核 → 待生效”）或驳回（“待复核 → 已驳回”）。复核人不能是发起人。通过时确定生效日：不给就用发起时填的；增加的变更单都没有填时是当天。驳回要写原因。通过以后通知厂家的企业管理员；生效日已经到了的当场执行。留痕，记被操作的企业。
 * 要“可见范围管理”的权限（运营、超级管理员可操作，安全审计员只读）。
 */
export function reviewAdminScopeChange(params: ReviewAdminScopeChangeParams, body: ScopeChangeReviewRequest, options?: ApiCallOptions): Promise<ScopeChangeAdminDetail> {
  return request<ScopeChangeAdminDetail>(`/biz/admin/scope/changes/${encodeURIComponent(String(params.changeId))}/review`, { ...options, method: 'POST', operationId: 'reviewAdminScopeChange', pathParams: { changeId: String(params.changeId) }, body })
}

/** withdrawAdminScopeChange 的参数 */
export interface WithdrawAdminScopeChangeParams {
  /** 变更单标识 */
  changeId: string
}

/**
 * 平台运营后台 · 发起人撤回范围变更。POST /api/biz/admin/scope/changes/{changeId}/withdraw
 *
 * 发起的运营在复核以前撤回自己发起的变更单（SM-02“待复核 → 已撤回”）。厂家发起的由厂家自己撤回。留痕。
 * 要“可见范围管理”的权限（运营、超级管理员可操作，安全审计员只读）。
 */
export function withdrawAdminScopeChange(params: WithdrawAdminScopeChangeParams, options?: ApiCallOptions): Promise<ScopeChangeAdminDetail> {
  return request<ScopeChangeAdminDetail>(`/biz/admin/scope/changes/${encodeURIComponent(String(params.changeId))}/withdraw`, { ...options, method: 'POST', operationId: 'withdrawAdminScopeChange', pathParams: { changeId: String(params.changeId) } })
}

/** listAdminScopeChangeRecords 的参数 */
export interface ListAdminScopeChangeRecordsParams {
  /** 上一页返回的 nextCursor；不给是第一页 */
  cursor?: string
  /** 一页多少条，1 到 100，不给是 20 */
  pageSize?: number
}

/**
 * 平台运营后台 · 范围变更的操作记录。GET /api/biz/admin/scope/records
 *
 * 全部变更单的提交、资格审核结论、复核、撤回、执行记录，新的在前。
 * 要“可见范围管理”的权限（运营、超级管理员可操作，安全审计员只读）。
 */
export function listAdminScopeChangeRecords(params: ListAdminScopeChangeRecordsParams = {}, options?: ApiCallOptions): Promise<ScopeChangeRecordPage> {
  return request<ScopeChangeRecordPage>('/biz/admin/scope/records', { ...options, method: 'GET', operationId: 'listAdminScopeChangeRecords', query: { cursor: params.cursor, pageSize: params.pageSize } })
}

/**
 * 平台运营后台 · 监控：对范围外品类的请求。GET /api/biz/admin/scope/monitor/out-of-scope-requests
 *
 * 近 7 日厂家账号对资格大类之外的品类发起的请求（OP-26），按账号、大类、入口合计，最近的在前，最多 200 条。这些请求都已经被拒绝，没有数据返回。
 * 要“可见范围管理”的权限（运营、超级管理员可操作，安全审计员只读）。
 */
export function listAdminScopeOutOfScopeRequests(options?: ApiCallOptions): Promise<ScopeChangeOutOfScope> {
  return request<ScopeChangeOutOfScope>('/biz/admin/scope/monitor/out-of-scope-requests', { ...options, method: 'GET', operationId: 'listAdminScopeOutOfScopeRequests' })
}

/**
 * 平台运营后台 · 监控：短期内反复增减资格大类的厂家。GET /api/biz/admin/scope/monitor/frequent-changes
 *
 * 近若干天内（默认 90 天）对同一个大类已执行的增加、减少达到若干次（默认 2 次）的厂家和它的变更轨迹（OP-26）。
 * 要“可见范围管理”的权限（运营、超级管理员可操作，安全审计员只读）。
 */
export function listAdminScopeFrequentChanges(options?: ApiCallOptions): Promise<ScopeChangeFrequent> {
  return request<ScopeChangeFrequent>('/biz/admin/scope/monitor/frequent-changes', { ...options, method: 'GET', operationId: 'listAdminScopeFrequentChanges' })
}

/**
 * 平台运营后台 · 监控：品类有效池不足的厂家。GET /api/biz/admin/scope/monitor/low-pools
 *
 * 数据池里申报经营某个资格大类的企业不到最小规模的购买主体和大类（OP-26、PV-119）。数据池做出来以前没有来源：available 是 false，items 是空的。
 * 要“可见范围管理”的权限（运营、超级管理员可操作，安全审计员只读）。
 */
export function listAdminScopeLowPools(options?: ApiCallOptions): Promise<ScopeChangeLowPool> {
  return request<ScopeChangeLowPool>('/biz/admin/scope/monitor/low-pools', { ...options, method: 'GET', operationId: 'listAdminScopeLowPools' })
}

/**
 * 提交一起改的变更单。POST /api/biz/param-change-pairs
 *
 * 一张变更单调大格子阈值 k（disclosure.k），同时调大 k_价（price.kPrice）、最小回补批量（disclosure.minBackfillBatch）
 * 里的一项或两项，整张单一个申请编号，照常由另一个人复核，各项在同一时刻一起生效、各留一个版本（OQ-206、OQ-282）。
 * 只用于调大：放进变更单的每一项新值都要大于现行值；调小仍然提交各自的单项变更（submitParamChange），规则不变。
 * “最小回补批量不能小于 k”、“k 不能大于 N_min”、“k_价不能低于 k”这几条约束照旧检查（相关参数的现行值和在途值都要满足），
 * 只是放进变更单的各项按这张变更单上的新值互相比，没放进来的那一项按它的现行值和在途值比。
 * 变更单在途期间单上的各个参数都不能再有别的在途变更，反过来其中一个已有在途变更时也不能提交。
 * 提前公告的规则照 k 的单项变更：默认提前 7 天，可以关闭并填原因。
 * 返回主的那一条变更（k），它的 pair 里是别的各条；之后的复核、驳回、撤回、申请撤销、复核撤销用单项变更的那几个操作，
 * 对变更单里哪一条的标识做都是整张单一起。
 */
export function submitParamPairChange(body: ParamPairSubmitRequest, options?: ApiCallOptions): Promise<ParamChangeDetail> {
  return request<ParamChangeDetail>('/biz/param-change-pairs', { ...options, method: 'POST', operationId: 'submitParamPairChange', body })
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
  getDisclosureNotice: { params: undefined; body: undefined; data: DisclosureNotice }
  getParamObject: { params: GetParamObjectParams; body: undefined; data: ParamObject }
  listParamVersions: { params: ListParamVersionsParams; body: undefined; data: ParamVersion[] }
  listParamChanges: { params: ListParamChangesParams; body: undefined; data: ParamChangePage }
  submitParamChange: { params: undefined; body: ParamSubmitRequest; data: ParamChangeDetail }
  getParamChange: { params: GetParamChangeParams; body: undefined; data: ParamChangeDetail }
  approveParamChange: { params: ApproveParamChangeParams; body: ParamApproveRequest; data: ParamChangeDetail }
  rejectParamChange: { params: RejectParamChangeParams; body: ParamRejectRequest; data: ParamChangeDetail }
  withdrawParamChange: { params: WithdrawParamChangeParams; body: undefined; data: ParamChangeDetail }
  cancelParamChange: { params: CancelParamChangeParams; body: ParamCancelRequest; data: ParamChangeDetail }
  approveParamChangeCancel: { params: ApproveParamChangeCancelParams; body: ParamCancelApproveRequest; data: ParamChangeDetail }
  rejectParamChangeCancel: { params: RejectParamChangeCancelParams; body: ParamCancelRejectRequest; data: ParamChangeDetail }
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
  listDimensionTemplates: { params: undefined; body: undefined; data: DimensionTemplateList }
  getDimensionProduct: { params: GetDimensionProductParams; body: undefined; data: DimensionProduct }
  getDimensionNormRules: { params: undefined; body: undefined; data: DimensionNormRules }
  tryDimensionNorm: { params: TryDimensionNormParams; body: undefined; data: DimensionTrial }
  listDimensionChangeLogs: { params: ListDimensionChangeLogsParams; body: undefined; data: DimensionChangeLogPage }
  listMaterialGrades: { params: ListMaterialGradesParams; body: undefined; data: MaterialGradePage }
  listProductMaterialGrades: { params: ListProductMaterialGradesParams; body: undefined; data: MaterialGradeList }
  listMillBrands: { params: ListMillBrandsParams; body: undefined; data: MillBrandPage }
  listMaterialChangeLogs: { params: ListMaterialChangeLogsParams; body: undefined; data: MaterialChangeLogPage }
  listAdminListings: { params: ListAdminListingsParams; body: undefined; data: ListingAdminPage }
  getAdminListing: { params: GetAdminListingParams; body: undefined; data: ListingAdminDetail }
  reviewAdminListing: { params: ReviewAdminListingParams; body: ListingReviewRequest; data: ListingAdminDetail }
  delistAdminListing: { params: DelistAdminListingParams; body: ListingDelistRequest; data: ListingAdminDetail }
  listAdminListingChanges: { params: ListAdminListingChangesParams; body: undefined; data: ListingChangePage }
  listAdminListingAnonymousCodes: { params: ListAdminListingAnonymousCodesParams; body: undefined; data: ListingAnonymousCodePage }
  listAdminDeclarationChecks: { params: ListAdminDeclarationChecksParams; body: undefined; data: ListingCheckPage }
  remindAdminDeclarationCheck: { params: RemindAdminDeclarationCheckParams; body: ListingRemindRequest; data: ListingCheck }
  explainAdminDeclarationCheck: { params: ExplainAdminDeclarationCheckParams; body: ListingExplainRequest; data: ListingCheck }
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
  listDisclosureGranularity: { params: undefined; body: undefined; data: DisclosureGranularityList }
  getDisclosureWholePeriodImpact: { params: GetDisclosureWholePeriodImpactParams; body: undefined; data: DisclosureWholePeriodImpact }
  listDisclosureGranularityVersions: { params: ListDisclosureGranularityVersionsParams; body: undefined; data: DisclosureGranularityVersion[] }
  getDisclosureGranularityAt: { params: GetDisclosureGranularityAtParams; body: undefined; data: DisclosureGranularityAt }
  submitDisclosureGranularityChange: { params: SubmitDisclosureGranularityChangeParams; body: DisclosureGranularitySubmitRequest; data: DisclosureGranularityChange }
  listEnterpriseAccessApps: { params: ListEnterpriseAccessAppsParams; body: undefined; data: AccessOpsAppList }
  disableEnterpriseAccessApp: { params: DisableEnterpriseAccessAppParams; body: AccessOpsReasonRequest; data: AccessOpsApp }
  enableEnterpriseAccessApp: { params: EnableEnterpriseAccessAppParams; body: AccessOpsReasonRequest; data: AccessOpsApp }
  listMasterChanges: { params: ListMasterChangesParams; body: undefined; data: MasterChangePage }
  createMasterChange: { params: undefined; body: MasterChangeDraftRequest; data: MasterChangeDetail }
  getMasterChange: { params: GetMasterChangeParams; body: undefined; data: MasterChangeDetail }
  updateMasterChange: { params: UpdateMasterChangeParams; body: MasterChangeUpdateRequest; data: MasterChangeDetail }
  discardMasterChange: { params: DiscardMasterChangeParams; body: undefined; data: MasterChangeDiscarded }
  assessMasterChange: { params: AssessMasterChangeParams; body: undefined; data: MasterChangeDetail }
  reviseMasterChange: { params: ReviseMasterChangeParams; body: undefined; data: MasterChangeDetail }
  submitMasterChange: { params: SubmitMasterChangeParams; body: MasterChangeSubmitRequest; data: MasterChangeDetail }
  approveMasterChange: { params: ApproveMasterChangeParams; body: MasterChangeApproveRequest; data: MasterChangeDetail }
  rejectMasterChange: { params: RejectMasterChangeParams; body: MasterChangeRejectRequest; data: MasterChangeDetail }
  withdrawMasterChange: { params: WithdrawMasterChangeParams; body: undefined; data: MasterChangeDetail }
  reopenMasterChange: { params: ReopenMasterChangeParams; body: undefined; data: MasterChangeDetail }
  getNormBackfillOverview: { params: undefined; body: undefined; data: NormBackfillOverview }
  listNormBackfillBatches: { params: ListNormBackfillBatchesParams; body: undefined; data: NormBackfillBatchPage }
  listNormBackfillItems: { params: ListNormBackfillItemsParams; body: undefined; data: NormBackfillItemPage }
  getAdminScopeOverview: { params: undefined; body: undefined; data: ScopeChangeOverview }
  listAdminScopeBuyers: { params: ListAdminScopeBuyersParams; body: undefined; data: ScopeChangeBuyerPage }
  listAdminScopeChanges: { params: ListAdminScopeChangesParams; body: undefined; data: ScopeChangeAdminPage }
  getAdminScopeChange: { params: GetAdminScopeChangeParams; body: undefined; data: ScopeChangeAdminDetail }
  previewAdminScopeReduce: { params: PreviewAdminScopeReduceParams; body: ScopeChangeReducePreviewRequest; data: ScopeChangeImpactPreview }
  submitAdminScopeReduce: { params: SubmitAdminScopeReduceParams; body: ScopeChangeAdminReduceRequest; data: ScopeChangeAdminDetail }
  reviewAdminScopeChange: { params: ReviewAdminScopeChangeParams; body: ScopeChangeReviewRequest; data: ScopeChangeAdminDetail }
  withdrawAdminScopeChange: { params: WithdrawAdminScopeChangeParams; body: undefined; data: ScopeChangeAdminDetail }
  listAdminScopeChangeRecords: { params: ListAdminScopeChangeRecordsParams; body: undefined; data: ScopeChangeRecordPage }
  listAdminScopeOutOfScopeRequests: { params: undefined; body: undefined; data: ScopeChangeOutOfScope }
  listAdminScopeFrequentChanges: { params: undefined; body: undefined; data: ScopeChangeFrequent }
  listAdminScopeLowPools: { params: undefined; body: undefined; data: ScopeChangeLowPool }
  submitParamPairChange: { params: undefined; body: ParamPairSubmitRequest; data: ParamChangeDetail }
}
