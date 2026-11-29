/* mock 这一套对一般的页面接口成立：用夹具契约（带查询参数的列表、提交类操作、路径参数、没有返回内容、聚合结果）证明——
 *   开了 mock 的请求不发后端，由登记的 mock 按契约返回，经过的是和真请求一样的请求层；
 *   每个 mock 的返回符合契约，契约改了而 mock 没跟上会被查出来；
 *   可以整体开、整体关、只对某几个页面开；
 *   能模拟 1101、1102、5xxx，能延迟，能被取消。 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, cancelPageRequests, http, setApiErrorHandler, setRequestInterceptor, type ApiErrorContext } from '@/request'
import { MockError, createMockRegistry, mockError, statusOf } from '@/mock/registry'
import type { MockFault } from '@/mock/settings'
import { mockApplies, parseMockSwitch } from '@/mock/switch'
import { callMock, createMockTransport } from '@/mock/transport'
import { OPERATIONS } from '../fixtures/api/operations'
import { fixtureCancelOrder, fixtureGetOrder, fixtureListOrders, fixtureStats, fixtureSubmitOrder } from '../fixtures/api/sdp-fixture-api'
import { fixtureContracts, type Doc } from '../helpers/contracts'
import { alteredContracts, checkMocks } from '../helpers/mock-conformance'
import { fixtureMocks, protoOrders } from './fixture-mocks'

const contracts = fixtureContracts()
const fetchMock = vi.fn<(url: string, init: RequestInit) => Promise<Response>>()
const handled: [ApiError, ApiErrorContext][] = []
const LIST = { dateFrom: '2026-10-01', dateTo: '2026-11-23', page: 1 }

/** 装上 mock。sw 是开关的写法（和 VITE_MOCK 一样），page 是“现在所在的页面” */
function install(sw: string, opts: { page?: () => string | undefined; fault?: MockFault | null; delay?: number; registry?: ReturnType<typeof fixtureMocks> } = {}) {
  const log: string[] = []
  const registry = opts.registry ?? fixtureMocks()
  setRequestInterceptor(
    createMockTransport({
      registry,
      applies: (tags) => mockApplies(parseMockSwitch(sw), opts.page?.(), tags),
      fault: () => opts.fault ?? null,
      delay: () => opts.delay ?? 0,
      log: (line) => void log.push(line),
    }),
  )
  return { log, registry }
}

async function failure(p: Promise<unknown>): Promise<ApiError> {
  try {
    await p
  } catch (e) {
    expect(e).toBeInstanceOf(ApiError)
    return e as ApiError
  }
  throw new Error('应当失败，却成功了')
}

beforeEach(() => {
  fetchMock.mockReset()
  fetchMock.mockImplementation(async () => new Response(JSON.stringify({ code: 0, message: 'OK', requestId: 'req-backend', data: { total: 0, items: [] } }), { status: 200 }))
  vi.stubGlobal('fetch', fetchMock)
  handled.length = 0
  setApiErrorHandler((err, ctx) => void handled.push([err, ctx]))
})

afterEach(() => {
  setRequestInterceptor(null)
  setApiErrorHandler(null)
  vi.useRealTimers()
})

describe('每个 mock 的返回符合契约', () => {
  it('夹具契约的五个操作都有 mock，示例请求和返回都符合契约', async () => {
    const registry = fixtureMocks()
    expect(registry.ids().sort()).toEqual(Object.keys(OPERATIONS).sort())
    expect(await checkMocks(registry, contracts)).toEqual([])
  })

  it('示例数据取自原型：品名、价格、数据日期都是原型里的', () => {
    const orders = protoOrders()
    expect(orders.length).toBeGreaterThan(20)
    expect(orders.map((o) => o.lines[0].productName)).toEqual(expect.arrayContaining(['螺纹钢', '盘螺', '热轧卷板', '焊管']))
    expect(orders[0].createdAt.slice(0, 10)).toBe('2026-11-23')
    expect(orders.every((o) => /^\d{19}$/.test(o.orderId))).toBe(true)
  })

  const changes: [string, (d: Doc) => void, RegExp][] = [
    ['契约给返回加了一个必有的字段', (d) => { d.components.schemas.FixtureOrder.properties.buyerName = { type: 'string' }; d.components.schemas.FixtureOrder.required.push('buyerName') }, /fixtureGetOrder「有金额的订单」 的返回：响应 200\.data\.buyerName：契约里是必有的，现在没有/],
    ['契约删掉了一个字段', (d) => { delete d.components.schemas.FixtureOrder.properties.amount; d.components.schemas.FixtureOrder.required = d.components.schemas.FixtureOrder.required.filter((x: string) => x !== 'amount') }, /data\.amount：契约里没有这个字段/],
    ['契约改了字段的类型', (d) => (d.components.schemas.FixtureOrderPage.properties.total = { type: 'string' }), /data\.total：类型是 integer，契约里是 string/],
    ['契约规定某个字段不能再是 null', (d) => (d.components.schemas.FixtureStatRow.properties.quantity = { type: 'number' }), /quantity：是 null，契约里它不能是 null/],
    ['契约改了枚举', (d) => (d.components.schemas.FixtureOrderStatus.enum = ['pending', 'paid']), /值 "canceled" 不在契约的枚举里/],
    ['契约给请求加了一个必填的参数', (d) => d.paths['/api/fixture/orders'].get.parameters.push({ name: 'sort', in: 'query', required: true, schema: { type: 'string' } }), /fixtureListOrders「第一页」 的示例请求：参数 sort：契约里是必填的，现在没有/],
    ['契约改了参数的名字', (d) => (d.paths['/api/fixture/orders'].get.parameters.find((p: Doc) => p.name === 'keyword').name = 'q'), /的示例请求：参数 keyword：契约里没有这个参数/],
    ['契约改了请求体', (d) => { d.components.schemas.FixtureOrderSubmit.properties.items = d.components.schemas.FixtureOrderSubmit.properties.lines; delete d.components.schemas.FixtureOrderSubmit.properties.lines; d.components.schemas.FixtureOrderSubmit.required = ['items'] }, /fixtureSubmitOrder「提交一行」 的示例请求：请求体\.items：契约里是必有的，现在没有/],
    ['契约把“没有返回内容”改成了返回订单', (d) => (d.paths['/api/fixture/orders/{orderId}/cancel'].post.responses['200'].content['application/json'].schema = { $ref: '#/components/schemas/FixtureOrderResponse' }), /fixtureCancelOrder「取消」 的返回：响应 200\.data：是 null/],
    ['契约改了成功时的状态码', (d) => { const r = d.paths['/api/fixture/orders'].post.responses; r['201'] = r['200']; delete r['200'] }, /fixtureSubmitOrder「提交一行」 的返回：响应 200：契约里这个操作成功时的状态不是它/],
    ['契约删掉了一个操作', (d) => delete d.paths['/api/fixture/stats'], /fixtureStats：契约里没有这个操作，mock 却还登记着/],
  ]
  it.each(changes)('契约改了而 mock 没跟上会被查出来：%s', async (_name, change, expected) => {
    const problems = await checkMocks(fixtureMocks(), alteredContracts(contracts, change))
    expect(problems.join('\n')).toMatch(expected)
  })

  it('mock 返回了契约里没有的内容也会被查出来', async () => {
    const registry = fixtureMocks()
    const bad = createMockRegistry<typeof OPERATIONS extends Record<infer K, unknown> ? { [P in K & string]: { params: unknown; body: unknown; data: unknown } } : never>(OPERATIONS)
    bad.define('fixtureGetOrder', {
      handler: async (req) => ({ ...((await registry.get('fixtureGetOrder')!.handler(req as never)) as object), orderId: 123, secret: 'x' }),
      examples: registry.get('fixtureGetOrder')!.examples.slice(0, 1),
    })
    bad.define('fixtureCancelOrder', { handler: () => null, examples: [] })
    expect(await checkMocks(bad, contracts)).toEqual([
      'fixtureGetOrder「有金额的订单」 的返回：响应 200.data.orderId：类型是 integer，契约里是 string',
      'fixtureGetOrder「有金额的订单」 的返回：响应 200.data.secret：契约里没有这个字段',
      'fixtureCancelOrder：没有示例请求，没法核对它的返回',
    ])
  })

  it('示例标了预期成功或预期出错，mock 的表现不一样也会被查出来', async () => {
    const registry = fixtureMocks()
    registry.get('fixtureGetOrder')!.examples.push({ name: '标错了', params: { orderId: '1' } }, { name: '也标错了', params: { orderId: protoOrders()[0].orderId }, error: 3101 })
    const problems = await checkMocks(registry, contracts)
    expect(problems).toContain('fixtureGetOrder「标错了」：预期成功，mock 却返回了出错 3101')
    expect(problems).toContain('fixtureGetOrder「也标错了」：预期出错 3101，mock 返回的是 0')
  })

  it('契约里没有的操作登记不了 mock；同一个操作不能登记两次', () => {
    const registry = fixtureMocks()
    expect(() => registry.define('fixtureNothing' as never, { handler: () => null as never, examples: [] })).toThrow('契约里没有 fixtureNothing 这个操作')
    expect(() => registry.define('fixtureCancelOrder', { handler: () => null, examples: [] })).toThrow('已经登记过 mock')
  })
})

describe('开了 mock：请求不发后端，由 mock 按契约返回', () => {
  it('带查询参数的列表', async () => {
    const { log } = install('all')
    const all = await fixtureListOrders(LIST)
    expect(all.total).toBe(protoOrders().filter((o) => o.createdAt.slice(0, 10) >= '2026-10-01').length)
    expect(all.items).toHaveLength(20)
    const paid = await fixtureListOrders({ ...LIST, status: 'paid', pageSize: 3 })
    expect(paid.items).toHaveLength(3)
    expect(paid.items.every((o) => o.status === 'paid')).toBe(true)
    const pipes = await fixtureListOrders({ ...LIST, keyword: '管' })
    expect(pipes.total).toBeGreaterThan(0)
    expect(pipes.items.every((o) => o.lines[0].productName.includes('管'))).toBe(true)
    expect(fetchMock).not.toHaveBeenCalled()
    expect(log).toEqual(['fixtureListOrders → 200', 'fixtureListOrders → 200', 'fixtureListOrders → 200'])
  })

  it('提交类操作：mock 拿到的是请求体，返回新建的内容', async () => {
    install('all')
    const order = await fixtureSubmitOrder({ lines: [{ productName: '螺纹钢', quantity: 32 }], remark: '月底前到货' })
    expect(order).toMatchObject({ status: 'pending', lines: [{ productName: '螺纹钢', quantity: 32 }], amount: null, remark: '月底前到货' })
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('路径参数、没有返回内容的操作', async () => {
    install('all')
    const first = protoOrders()[0]
    expect(await fixtureGetOrder({ orderId: first.orderId })).toEqual(first)
    expect(await fixtureCancelOrder({ orderId: first.orderId })).toBeNull()
  })

  it('聚合结果：不到披露门槛的是 null，贡献企业数只有区间', async () => {
    install('all')
    const stats = await fixtureStats({ category: '建筑钢材', regions: ['江苏'] })
    expect(stats.dataDate).toBe('2026-11-23')
    const masked = stats.rows.filter((r) => r.quantity === null)
    expect(masked.length).toBeGreaterThan(0)
    expect(masked.every((r) => r.contribBand === null)).toBe(true)
    expect(stats.rows.filter((r) => r.quantity !== null).every((r) => ['5–9', '10–19', '20–49', '50+'].includes(r.contribBand!))).toBe(true)
    expect(stats.units).toMatchObject({ 螺纹钢: '吨' })
  })

  it('mock 返回的业务出错，走的是请求层统一的错误处理', async () => {
    install('all')
    const err = await failure(fixtureGetOrder({ orderId: '1' }))
    expect(err).toMatchObject({ kind: 'biz', code: 3101, status: 404, message: '订单不存在', handled: true })
    expect(err.requestId).toMatch(/^mock-\d{6}$/)
    expect(handled).toHaveLength(1)
    expect(handled[0][1]).toMatchObject({ method: 'GET', path: '/fixture/orders/1' })
  })

  it('mock 拿到的请求体像真请求一样过了一遍 JSON', async () => {
    const registry = fixtureMocks()
    const seen: unknown[] = []
    const real = registry.get('fixtureSubmitOrder')!.handler
    registry.get('fixtureSubmitOrder')!.handler = (req) => {
      seen.push(req.body)
      return real(req)
    }
    install('all', { registry })
    const body = { lines: [{ productName: '螺纹钢', quantity: 1 }], remark: undefined }
    await fixtureSubmitOrder(body)
    expect(seen[0]).toEqual({ lines: [{ productName: '螺纹钢', quantity: 1 }] })
    expect(seen[0]).not.toBe(body)
    expect('remark' in (seen[0] as object)).toBe(false)
  })

  it('没有用生成的方法、手写地址发的请求，也按方法和地址在契约里找到对应的 mock', async () => {
    install('all')
    const first = protoOrders()[0]
    expect(await http.get('/fixture/orders/' + first.orderId)).toEqual(first)
    expect(await http.post(`/fixture/orders/${first.orderId}/cancel`)).toBeNull()
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('接口在契约里、但还没有 mock：明确报出来，不悄悄发给后端', async () => {
    const registry = createMockRegistry(OPERATIONS)
    install('all', { registry: registry as never })
    const err = await failure(fixtureListOrders(LIST))
    expect(err).toMatchObject({ kind: 'server', status: 501 })
    expect(err.message).toContain('接口 fixtureListOrders 还没有 mock')
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('请求的接口不在契约里：明确报出来，不悄悄发给后端', async () => {
    const { log } = install('all')
    const err = await failure(http.get('/fixture/unknown'))
    expect(err.message).toContain('契约里没有这个接口：GET /fixture/unknown')
    expect(fetchMock).not.toHaveBeenCalled()
    expect(log).toEqual(['GET /fixture/unknown → 501（契约里没有）'])
  })

  it('mock 自己的代码出错：当作系统错误返回，不会让页面一直等', async () => {
    const registry = fixtureMocks()
    registry.get('fixtureCancelOrder')!.handler = () => {
      throw new TypeError('写错了')
    }
    install('all', { registry })
    const quiet = vi.spyOn(console, 'error').mockImplementation(() => undefined)
    const err = await failure(fixtureCancelOrder({ orderId: '1' }))
    expect(err).toMatchObject({ kind: 'server', code: 5001, status: 500 })
    expect(err.message).toContain('mock 自己出错了：写错了')
    expect(quiet).toHaveBeenCalled()
  })
})

describe('开关：整体开、整体关、只对某几个页面开', () => {
  it('关着的时候请求都发给后端', async () => {
    install('off')
    await fixtureListOrders(LIST)
    await fixtureSubmitOrder({ lines: [{ productName: '螺纹钢', quantity: 1 }] }).catch(() => undefined)
    expect(fetchMock).toHaveBeenCalledTimes(2)
    expect(fetchMock.mock.calls[0][0]).toBe('/api/fixture/orders?dateFrom=2026-10-01&dateTo=2026-11-23&page=1')
  })

  it('没有装 mock 层的时候（生产构建就是这样）请求都发给后端', async () => {
    await fixtureListOrders(LIST)
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('只对某几个页面开：这些页面发的请求走 mock，别的页面发的照常发给后端', async () => {
    let page: string | undefined = 'upstream-dashboard'
    install('upstream-dashboard, downstream-home', { page: () => page })
    expect((await fixtureListOrders(LIST)).total).toBeGreaterThan(0)
    expect(fetchMock).not.toHaveBeenCalled()

    page = 'upstream-query'
    expect((await fixtureListOrders(LIST)).total).toBe(0)
    expect(fetchMock).toHaveBeenCalledTimes(1)

    page = 'downstream-home'
    await fixtureSubmitOrder({ lines: [{ productName: '螺纹钢', quantity: 1 }] })
    expect(fetchMock).toHaveBeenCalledTimes(1)

    /* 还没进到哪个页面（例如正在进入第一个页面）时，不走 mock */
    page = undefined
    await fixtureListOrders(LIST)
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('只对某几个页面开的时候，不在契约里的请求在别的页面照常发给后端', async () => {
    let page = 'upstream-dashboard'
    install('upstream-dashboard', { page: () => page })
    await failure(http.get('/fixture/unknown'))
    expect(fetchMock).not.toHaveBeenCalled()
    page = 'upstream-query'
    await http.get('/fixture/unknown')
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })
})

describe('模拟出错', () => {
  it.each([
    [1101, 'unauthenticated', 401],
    [1102, 'forbidden', 403],
    [1301, 'crossSite', 403],
    [5001, 'server', 500],
    [5002, 'server', 503],
  ] as const)('模拟 %i：请求层归到 %s，HTTP 状态 %i', async (code, kind, status) => {
    install('all', { fault: { code } })
    const err = await failure(fixtureListOrders(LIST))
    expect(err).toMatchObject({ kind, code, status, handled: true })
    expect(err.message).toContain('mock 模拟')
    expect(handled).toHaveLength(1)
    expect(fetchMock).not.toHaveBeenCalled()
  })

  it('1102：查询类请求交给统一处理去转无权限页，提交类请求只提示', async () => {
    install('all', { fault: { code: 1102 } })
    await failure(fixtureListOrders(LIST))
    await failure(fixtureSubmitOrder({ lines: [{ productName: '螺纹钢', quantity: 1 }] }))
    expect(handled.map(([, ctx]) => ctx.onForbidden)).toEqual(['page', 'message'])
  })

  it('可以只让一个操作出错', async () => {
    const { log } = install('all', { fault: { code: 5001, operationId: 'fixtureSubmitOrder' } })
    expect((await fixtureListOrders(LIST)).total).toBeGreaterThan(0)
    expect(await failure(fixtureSubmitOrder({ lines: [{ productName: '螺纹钢', quantity: 1 }] }))).toMatchObject({ kind: 'server', code: 5001 })
    expect(log).toEqual(['fixtureListOrders → 200', 'fixtureSubmitOrder → 500（模拟出错）'])
  })

  it('出错编码对应的 HTTP 状态和后端一致', () => {
    expect([1101, 1102, 1301, 2002, 2101, 3101, 3102, 4001, 5001, 5002, 5999, 3001].map(statusOf)).toEqual([401, 403, 403, 400, 404, 404, 409, 429, 500, 503, 500, 400])
    expect(mockError(3102, '状态已经变了')).toBeInstanceOf(MockError)
    expect(mockError(3102, '状态已经变了')).toMatchObject({ code: 3102, status: 409, message: '状态已经变了' })
    expect(mockError(3001, '自定的状态', 422).status).toBe(422)
  })

  it('模拟出错的响应也是统一结构', async () => {
    const registry = fixtureMocks()
    const transport = createMockTransport({ registry, applies: () => true, fault: () => ({ code: 5002 }) })
    const res = await transport({ method: 'GET', path: '/fixture/stats', url: '/api/fixture/stats', operationId: 'fixtureStats', signal: new AbortController().signal })
    expect(res!.status).toBe(503)
    expect(res!.headers.get('X-Request-Id')).toMatch(/^mock-/)
    expect(await res!.json()).toEqual({ code: 5002, message: '服务暂不可用（mock 模拟）', requestId: expect.stringMatching(/^mock-\d{6}$/), data: null })
    expect((await callMock(registry, 'fixtureCancelOrder', { params: { orderId: protoOrders()[0].orderId } })).body).toMatchObject({ code: 0, data: null })
  })
})

describe('延迟和取消', () => {
  it('可以让响应晚一点回来', async () => {
    vi.useFakeTimers()
    install('all', { delay: 800 })
    let done = false
    const p = fixtureListOrders(LIST).then((r) => {
      done = true
      return r
    })
    await vi.advanceTimersByTimeAsync(799)
    expect(done).toBe(false)
    await vi.advanceTimersByTimeAsync(1)
    expect((await p).total).toBeGreaterThan(0)
  })

  it('等着的时候切换了页面：请求被取消，不提示', async () => {
    vi.useFakeTimers()
    install('all', { delay: 800 })
    const p = failure(fixtureListOrders(LIST))
    await vi.advanceTimersByTimeAsync(100)
    cancelPageRequests()
    expect(await p).toMatchObject({ kind: 'canceled', handled: true })
    expect(handled).toHaveLength(0)
  })

  it('延迟超过了请求的超时：按超时处理', async () => {
    vi.useFakeTimers()
    install('all', { delay: 800 })
    const p = failure(fixtureListOrders(LIST, { timeout: 300 }))
    await vi.advanceTimersByTimeAsync(300)
    expect(await p).toMatchObject({ kind: 'timeout' })
    expect(handled).toHaveLength(1)
  })
})
