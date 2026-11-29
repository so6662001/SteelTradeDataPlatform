/* 由契约生成，不要手改。
 * 来源：夹具契约（contracts/fixtures/sdp-fixture-api.yaml）
 * 要改接口：先改契约，再在 frontend/ 下运行 pnpm gen:api。
 * 这里是全部操作的清单，mock 层和测试用；页面发请求用各应用文件里的请求方法。 */
import type { Operations as SdpFixtureApi } from './sdp-fixture-api'

/** 每个操作的参数、请求体、成功时返回的 data，键是 operationId */
export type OperationTypes = SdpFixtureApi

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
  fixtureListOrders: { app: 'sdp-fixture-api', method: 'GET', path: '/api/fixture/orders', status: 200, tags: ['fixture'], summary: '订单列表（带查询参数的分页列表）' },
  fixtureSubmitOrder: { app: 'sdp-fixture-api', method: 'POST', path: '/api/fixture/orders', status: 200, tags: ['fixture'], summary: '提交订单（带请求体的提交类操作）' },
  fixtureGetOrder: { app: 'sdp-fixture-api', method: 'GET', path: '/api/fixture/orders/{orderId}', status: 200, tags: ['fixture'], summary: '订单详情（带路径参数）' },
  fixtureCancelOrder: { app: 'sdp-fixture-api', method: 'POST', path: '/api/fixture/orders/{orderId}/cancel', status: 200, tags: ['fixture'], summary: '取消订单（没有请求体，也没有返回内容）' },
  fixtureStats: { app: 'sdp-fixture-api', method: 'GET', path: '/api/fixture/stats', status: 200, tags: ['fixture'], summary: '聚合结果（带屏蔽值和区间）' },
}
