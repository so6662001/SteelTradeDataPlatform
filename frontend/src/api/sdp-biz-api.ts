/* 由契约生成，不要手改。
 * 来源：contracts/openapi/sdp-biz-api.yaml
 * 要改接口：先改契约，再在 frontend/ 下运行 pnpm gen:api。 */
import { request, type ApiCallOptions } from '@/request'

/** 端。upstream 上游厂家端，downstream 下游钢贸端，admin 平台运营后台 */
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

/** 这份契约里每个操作的参数、请求体、成功时返回的 data */
export interface Operations {
  getSession: { params: undefined; body: undefined; data: Session }
  switchPortal: { params: undefined; body: SwitchPortalRequest; data: Session }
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
}
