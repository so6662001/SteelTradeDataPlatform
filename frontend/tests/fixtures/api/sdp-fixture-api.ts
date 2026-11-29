/* 由契约生成，不要手改。
 * 来源：contracts/fixtures/sdp-fixture-api.yaml
 * 要改接口：先改契约，再在 frontend/ 下运行 pnpm gen:api。 */
import { request, type ApiCallOptions } from '@/request'

/** 订单状态。pending 待支付，paid 已支付，canceled 已取消 */
export type FixtureOrderStatus = 'pending' | 'paid' | 'canceled'

export interface FixtureOrderLine {
  /** 品名 */
  productName: string
  /** 数量 */
  quantity: number
}

export interface FixtureOrder {
  /** 订单标识 */
  orderId: string
  status: FixtureOrderStatus
  /** 订单里的各行 */
  lines: FixtureOrderLine[]
  /** 金额。还没有算出来时是 null */
  amount: number | null
  /** 下单时间 */
  createdAt: string
  /** 备注，没有填就不返回 */
  remark?: string
}

export interface FixtureOrderPage {
  /** 符合条件的总条数 */
  total: number
  items: FixtureOrder[]
}

export interface FixtureOrderSubmit {
  lines: FixtureOrderLine[]
  remark?: string
}

export interface FixtureStatRow {
  /** 这一行的名称 */
  name: string
  /** 数量。被屏蔽时是 null，不是 0 */
  quantity: number | null
  /** 贡献企业数的区间文案，只给区间，不给精确值。被屏蔽时是 null */
  contribBand: string | null
}

export interface FixtureStats {
  /** 数据日期 */
  dataDate: string
  rows: FixtureStatRow[]
  /** 各品名的数量单位 */
  units: Record<string, string>
}

/** fixtureListOrders 的参数 */
export interface FixtureListOrdersParams {
  /** 只看某个状态的订单，不传是全部 */
  status?: FixtureOrderStatus
  /** 按品名搜索 */
  keyword?: string
  /** 下单日期的起点（含） */
  dateFrom: string
  /** 下单日期的终点（含） */
  dateTo: string
  /** 第几页，从 1 开始 */
  page: number
  /** 每页多少条，不传是 20 */
  pageSize?: number
}

/** 订单列表（带查询参数的分页列表）。GET /api/fixture/orders */
export function fixtureListOrders(params: FixtureListOrdersParams, options?: ApiCallOptions): Promise<FixtureOrderPage> {
  return request<FixtureOrderPage>('/fixture/orders', { ...options, method: 'GET', operationId: 'fixtureListOrders', query: { status: params.status, keyword: params.keyword, dateFrom: params.dateFrom, dateTo: params.dateTo, page: params.page, pageSize: params.pageSize } })
}

/** 提交订单（带请求体的提交类操作）。POST /api/fixture/orders */
export function fixtureSubmitOrder(body: FixtureOrderSubmit, options?: ApiCallOptions): Promise<FixtureOrder> {
  return request<FixtureOrder>('/fixture/orders', { ...options, method: 'POST', operationId: 'fixtureSubmitOrder', body })
}

/** fixtureGetOrder 的参数 */
export interface FixtureGetOrderParams {
  orderId: string
}

/** 订单详情（带路径参数）。GET /api/fixture/orders/{orderId} */
export function fixtureGetOrder(params: FixtureGetOrderParams, options?: ApiCallOptions): Promise<FixtureOrder> {
  return request<FixtureOrder>(`/fixture/orders/${encodeURIComponent(String(params.orderId))}`, { ...options, method: 'GET', operationId: 'fixtureGetOrder', pathParams: { orderId: String(params.orderId) } })
}

/** fixtureCancelOrder 的参数 */
export interface FixtureCancelOrderParams {
  orderId: string
}

/** 取消订单（没有请求体，也没有返回内容）。POST /api/fixture/orders/{orderId}/cancel */
export function fixtureCancelOrder(params: FixtureCancelOrderParams, options?: ApiCallOptions): Promise<null> {
  return request<null>(`/fixture/orders/${encodeURIComponent(String(params.orderId))}/cancel`, { ...options, method: 'POST', operationId: 'fixtureCancelOrder', pathParams: { orderId: String(params.orderId) } })
}

/** fixtureStats 的参数 */
export interface FixtureStatsParams {
  /** 大类 */
  category: string
  /** 只看这几个省，可以传多个 */
  regions?: string[]
}

/** 聚合结果（带屏蔽值和区间）。GET /api/fixture/stats */
export function fixtureStats(params: FixtureStatsParams, options?: ApiCallOptions): Promise<FixtureStats> {
  return request<FixtureStats>('/fixture/stats', { ...options, method: 'GET', operationId: 'fixtureStats', query: { category: params.category, regions: params.regions } })
}

/** 这份契约里每个操作的参数、请求体、成功时返回的 data */
export interface Operations {
  fixtureListOrders: { params: FixtureListOrdersParams; body: undefined; data: FixtureOrderPage }
  fixtureSubmitOrder: { params: undefined; body: FixtureOrderSubmit; data: FixtureOrder }
  fixtureGetOrder: { params: FixtureGetOrderParams; body: undefined; data: FixtureOrder }
  fixtureCancelOrder: { params: FixtureCancelOrderParams; body: undefined; data: null }
  fixtureStats: { params: FixtureStatsParams; body: undefined; data: FixtureStats }
}
