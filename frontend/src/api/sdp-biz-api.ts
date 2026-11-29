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

/** 这份契约里每个操作的参数、请求体、成功时返回的 data */
export interface Operations {
  getSession: { params: undefined; body: undefined; data: Session }
  switchPortal: { params: undefined; body: SwitchPortalRequest; data: Session }
  listNotifyEvents: { params: undefined; body: undefined; data: NotifyEventList }
  saveNotifyTemplate: { params: SaveNotifyTemplateParams; body: NotifySaveTemplateRequest; data: NotifyChannelSetting }
  resetNotifyTemplate: { params: ResetNotifyTemplateParams; body: NotifyResetTemplateRequest; data: NotifyChannelSetting }
  listNotifyInbox: { params: ListNotifyInboxParams; body: undefined; data: NotifyInboxPage }
  getNotifyInboxUnreadCount: { params: undefined; body: undefined; data: NotifyUnreadCount }
  markNotifyInboxRead: { params: undefined; body: NotifyMarkReadRequest; data: NotifyMarkReadResult }
  markAllNotifyInboxRead: { params: undefined; body: undefined; data: NotifyMarkReadResult }
}
