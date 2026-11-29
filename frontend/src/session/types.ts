/* 会话：当前是谁、哪家企业、在哪一端、什么角色、厂家资格是什么状态。
 * 会话只用来决定页面上显示什么（菜单、按钮、水印、拦截页），不是权限的依据：
 * 企业标识、角色不作为参数传给后端，后端从登录态自己取。 */
import type { Portal } from '@/config/roles'

/** 厂家资格的状态（PRD 04 的 SM-01） */
export type QualStatus =
  | 'none' /* 未申请 */
  | 'wait1' /* 待初审 */
  | 'more' /* 待补充 */
  | 'wait2' /* 待复核 */
  | 'rejected' /* 已驳回 */
  | 'ok' /* 已通过 */
  | 'paused' /* 已暂停 */
  | 'expired' /* 已到期 */
  | 'revoked' /* 已撤销 */

export interface UpstreamContext {
  qualStatus: QualStatus
  /** 资格大类里有没有钢材。没有钢材的厂家没有量价视图（UP-114、UP-115） */
  hasSteelQual: boolean
  /** 上游价格功能闸口是否已开放。默认关闭，关闭时上游没有任何价格入口（UP-70） */
  priceGateOpen: boolean
}

export interface SessionInfo {
  /** 显示用的姓名 */
  userName: string
  /** 登录账号，页面水印用 */
  account: string
  /** 企业全称。平台运营人员没有所属企业，这里是所在部门的名称 */
  orgName: string
  /** 企业简称，水印优先用它 */
  orgShortName?: string
  /** 当前所在的端 */
  portal: Portal
  /** 这个账号有哪几种身份，切换须显式操作（AUTH-02） */
  portals: Portal[]
  /** 在当前端里的角色编码 */
  roles: string[]
  /** 显示用的角色名称，没有时按角色编码取中文名 */
  roleName?: string
  /** 上游身份才有 */
  upstream?: UpstreamContext
  /** 未读消息数（消息中心是货袋子平台已有的功能） */
  unreadCount?: number
}

/** 会话来源：会话从哪里来。正式的是调后端会话接口的 api-source.ts；开发时可以换成本地的开发会话（dev/） */
export interface SessionSource {
  /** 取当前会话。没有登录时返回 null */
  load(): Promise<SessionInfo | null>
  /** 显式切换身份，返回切换后的会话 */
  switchPortal(portal: Portal): Promise<SessionInfo | null>
  /** 去登录。redirect 是登录后要回到的站内地址。返回 false 表示登录入口还没有接入，没有跳转 */
  login(redirect: string): boolean
}
