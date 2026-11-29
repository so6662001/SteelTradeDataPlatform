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

/** 这份契约里每个操作的参数、请求体、成功时返回的 data */
export interface Operations {
  getSession: { params: undefined; body: undefined; data: Session }
  switchPortal: { params: undefined; body: SwitchPortalRequest; data: Session }
}
