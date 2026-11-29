/* 夹具契约（contracts/fixtures/sdp-fixture-api.yaml）的 mock：一个带查询参数的分页列表、一个提交、一个详情、
 * 一个没有返回内容的操作、一个带屏蔽值和区间的聚合结果。它们不是产品接口，只用来证明 mock 这一套对一般的页面接口成立，
 * 写法就是做新页面时写 mock 的写法：示例数据用 proto() 从原型取，不另外造。 */
import { proto } from '@/mock/prototype'
import { createMockRegistry, mockError, type MockRegistry } from '@/mock/registry'
import { OPERATIONS, type OperationTypes } from '../fixtures/api/operations'
import type { FixtureOrder, FixtureOrderStatus } from '../fixtures/api/sdp-fixture-api'

interface ProtoProduct {
  name: string
  price?: number
}
interface ProtoCategory {
  name: string
  products: ProtoProduct[]
}
interface ProtoProvince {
  name: string
  share: number
  ent: number
  cities: [string, number, number][]
}

const STATUSES: FixtureOrderStatus[] = ['pending', 'paid', 'canceled']

/** 用原型的品名和价格拼出一批订单：每个品名一单，日期从原型的数据日期往前排 */
export function protoOrders(): FixtureOrder[] {
  const hash = proto<(s: string) => number>('M.hash')
  const addDays = proto<(d: string, n: number) => string>('STP.addDays')
  const dataDate = proto<string>('M.DATA_DATE')
  const products = proto<ProtoCategory[]>('M.categories').flatMap((c) => c.products)
  return products.map((p, i) => {
    const quantity = 10 + (hash(p.name) % 90)
    return {
      orderId: String(7300000000000000000n + BigInt(hash(p.name))),
      status: STATUSES[i % STATUSES.length],
      lines: [{ productName: p.name, quantity }],
      /* 原型里没有价格的品名，金额还算不出来 */
      amount: typeof p.price === 'number' ? p.price * quantity : null,
      createdAt: addDays(dataDate, -(i % 30)) + 'T08:00:00+08:00',
    }
  })
}

export function fixtureMocks(): MockRegistry<OperationTypes> {
  const mocks = createMockRegistry<OperationTypes>(OPERATIONS)
  const orders = protoOrders()
  const dataDate = proto<string>('M.DATA_DATE')

  mocks.define('fixtureListOrders', {
    handler({ params }) {
      if (params.dateFrom > params.dateTo) throw mockError(2002, '开始日期不能晚于结束日期')
      const size = params.pageSize ?? 20
      const hit = orders.filter(
        (o) =>
          (!params.status || o.status === params.status) &&
          (!params.keyword || o.lines.some((l) => l.productName.includes(params.keyword!))) &&
          o.createdAt.slice(0, 10) >= params.dateFrom &&
          o.createdAt.slice(0, 10) <= params.dateTo,
      )
      return { total: hit.length, items: hit.slice((params.page - 1) * size, params.page * size) }
    },
    examples: [
      { name: '第一页', params: { dateFrom: '2026-10-01', dateTo: dataDate, page: 1 } },
      { name: '按状态和品名筛选，每页 5 条', params: { dateFrom: '2026-10-01', dateTo: dataDate, page: 1, pageSize: 5, status: 'paid', keyword: '管' } },
      { name: '翻到没有数据的一页', params: { dateFrom: '2026-10-01', dateTo: dataDate, page: 99 } },
      { name: '日期写反了', params: { dateFrom: dataDate, dateTo: '2026-10-01', page: 1 }, error: 2002 },
    ],
  })

  mocks.define('fixtureSubmitOrder', {
    handler({ body }) {
      if (!body.lines.length) throw mockError(2002, '至少要有一行')
      const order: FixtureOrder = { orderId: '7309999999999999999', status: 'pending', lines: body.lines, amount: null, createdAt: dataDate + 'T09:30:00+08:00' }
      if (body.remark) order.remark = body.remark
      return order
    },
    examples: [
      { name: '提交一行', body: { lines: [{ productName: orders[0].lines[0].productName, quantity: 32 }] } },
      { name: '带备注', body: { lines: [{ productName: orders[1].lines[0].productName, quantity: 5.5 }], remark: '月底前到货' } },
      { name: '一行都没有', body: { lines: [] }, error: 2002 },
    ],
  })

  const find = (orderId: string): FixtureOrder => {
    const hit = orders.find((o) => o.orderId === orderId)
    if (!hit) throw mockError(3101, '订单不存在')
    return hit
  }

  mocks.define('fixtureGetOrder', {
    handler: ({ params }) => find(params.orderId),
    examples: [
      { name: '有金额的订单', params: { orderId: orders.find((o) => o.amount !== null)!.orderId } },
      { name: '订单不存在', params: { orderId: '1' }, error: 3101 },
    ],
  })

  mocks.define('fixtureCancelOrder', {
    handler({ params }) {
      find(params.orderId)
      return null
    },
    examples: [
      { name: '取消', params: { orderId: orders[0].orderId } },
      { name: '订单不存在', params: { orderId: '1' }, error: 3101 },
    ],
  })

  mocks.define('fixtureStats', {
    handler({ params }) {
      const category = proto<ProtoCategory[]>('M.categories').find((c) => c.name === params.category)
      if (!category) throw mockError(2002, '没有这个大类')
      /* 贡献企业数只给区间；不到披露门槛的，数量和区间都是 null。门槛和区间用原型的 band()，不在这里另写 */
      const band = proto<(n: number) => string | null>('STP.band')
      const total = proto<number>('M.KPI.sales')
      const provinces = proto<ProtoProvince[]>('M.provinces')
      const only = params.regions?.length ? provinces.filter((p) => params.regions!.includes(p.name)) : provinces
      const rows =
        only.length === 1
          ? only[0].cities.map(([name, share, ent]) => ({ name, share: only[0].share * share, ent }))
          : only.map((p) => ({ name: p.name, share: p.share, ent: p.ent }))
      const unitOf = proto<(name: string) => string>('M.unitOf')
      return {
        dataDate,
        rows: rows.map((r) => {
          const contribBand = band(r.ent)
          return { name: r.name, quantity: contribBand === null ? null : Math.round(total * r.share), contribBand }
        }),
        units: Object.fromEntries(category.products.map((p) => [p.name, unitOf(p.name)])),
      }
    },
    examples: [
      { name: '全国，按省', params: { category: '建筑钢材' } },
      { name: '一个省，按市（有不到披露门槛的市）', params: { category: '建筑钢材', regions: ['江苏'] } },
      { name: '几个省', params: { category: '管材', regions: ['江苏', '浙江'] } },
      { name: '没有这个大类', params: { category: '不存在的大类' }, error: 2002 },
    ],
  })

  return mocks
}
