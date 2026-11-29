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
  listParamChangeTypes: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/param-change-types', status: 200, tags: ['params'], summary: '可复核的变更类型' },
  listParams: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/params', status: 200, tags: ['params'], summary: '平台参数和此刻生效的取值' },
  getParamObject: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/param-objects/current', status: 200, tags: ['params'], summary: '一个对象此刻生效的内容' },
  listParamVersions: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/param-objects/versions', status: 200, tags: ['params'], summary: '一个对象的历史版本' },
  listParamChanges: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/param-changes', status: 200, tags: ['params'], summary: '变更记录' },
  submitParamChange: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/param-changes', status: 200, tags: ['params'], summary: '提交变更' },
  getParamChange: { app: 'sdp-biz-api', method: 'GET', path: '/api/biz/param-changes/{changeId}', status: 200, tags: ['params'], summary: '一条变更的详情' },
  approveParamChange: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/param-changes/{changeId}/approve', status: 200, tags: ['params'], summary: '复核通过' },
  rejectParamChange: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/param-changes/{changeId}/reject', status: 200, tags: ['params'], summary: '复核驳回' },
  withdrawParamChange: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/param-changes/{changeId}/withdraw', status: 200, tags: ['params'], summary: '提交人撤回' },
  cancelParamChange: { app: 'sdp-biz-api', method: 'POST', path: '/api/biz/param-changes/{changeId}/cancel', status: 200, tags: ['params'], summary: '生效前撤销' },
}
