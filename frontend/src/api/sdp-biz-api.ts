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

/** 这份契约里每个操作的参数、请求体、成功时返回的 data */
export interface Operations {
  getSession: { params: undefined; body: undefined; data: Session }
  switchPortal: { params: undefined; body: SwitchPortalRequest; data: Session }
  listAdminEnterprises: { params: ListAdminEnterprisesParams; body: undefined; data: EnterpriseListPage }
  getAdminEnterprise: { params: GetAdminEnterpriseParams; body: undefined; data: EnterpriseDetail }
  listAdminBuyers: { params: ListAdminBuyersParams; body: undefined; data: BuyerListPage }
  getAdminBuyer: { params: GetAdminBuyerParams; body: undefined; data: BuyerDetail }
}
