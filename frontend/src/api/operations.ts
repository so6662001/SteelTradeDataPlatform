/* 由契约生成，不要手改。
 * 来源：正式契约（contracts/openapi/sdp-biz-api.yaml）
 * 要改接口：先改契约，再在 frontend/ 下运行 pnpm gen:api。
 * 这里是全部操作的清单，mock 层和测试用；页面发请求用各应用文件里的请求方法。 */
import type { Operations as SdpBizApi } from './sdp-biz-api'

/** 每个操作的参数、请求体、成功时返回的 data，键是 operationId */
export type OperationTypes = SdpBizApi

export type OperationId = keyof OperationTypes

export interface OperationMeta {
  /** 哪个后端应用的接口 */
  app: string
  method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE'
  /** 契约里的完整地址 */
  path: string
  /** 成功时的 HTTP 状态 */
  status: number
  tags: readonly string[]
  summary: string
}

export const OPERATIONS: { readonly [K in OperationId]: OperationMeta } = {
  getSession: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/session', status: 200, tags: ['session'], summary: '取当前会话' },
  switchPortal: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/session/switch-portal', status: 200, tags: ['session'], summary: '显式切换身份' },
  listNotifyEvents: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/admin/notify/events', status: 200, tags: ['notify'], summary: '通知事件和它们的模板、通道设置' },
  saveNotifyTemplate: { app: 'sdp-biz-api', method: 'PUT', path: '/api/biz/admin/notify/events/{eventCode}/channels/{channel}', status: 200, tags: ['notify'], summary: '保存一个通知事件在一个通道上的模板和开关' },
  resetNotifyTemplate: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/admin/notify/events/{eventCode}/channels/{channel}/reset', status: 200, tags: ['notify'], summary: '把一个通知事件在一个通道上的设置恢复成默认' },
  listNotifyInbox: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/notify/inbox', status: 200, tags: ['notify'], summary: '我的站内信' },
  getNotifyInboxUnreadCount: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/notify/inbox/unread-count', status: 200, tags: ['notify'], summary: '我有多少条未读的站内信' },
  markNotifyInboxRead: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/notify/inbox/read', status: 200, tags: ['notify'], summary: '把几条站内信标成已读' },
  markAllNotifyInboxRead: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/notify/inbox/read-all', status: 200, tags: ['notify'], summary: '把我的站内信全部标成已读' },
}
