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
}
