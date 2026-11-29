/* 由契约生成前端的类型和请求方法：生成的内容只由契约决定；仓库里提交的生成结果和契约一致；
 * 生成的请求方法发出去的请求（地址、方法、参数、请求体）和契约对得上，返回的是解开统一响应以后的 data。 */
import { readFileSync, readdirSync } from 'node:fs'
import { join } from 'node:path'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { type ApiError, setApiErrorHandler } from '@/request'
import { OPERATIONS as MAIN_OPERATIONS } from '@/api/operations'
import { getSession, switchPortal } from '@/api/sdp-biz-api'
import { describeOperations, generateApp, generateSet } from '../../scripts/contract/generate.mjs'
import { parseContract } from '../../scripts/contract/load.mjs'
import { OPERATIONS as FIXTURE_OPERATIONS } from '../fixtures/api/operations'
import { fixtureCancelOrder, fixtureGetOrder, fixtureListOrders, fixtureStats, fixtureSubmitOrder, type FixtureOrder } from '../fixtures/api/sdp-fixture-api'
import { FIXTURE_SET, GOOD, MAIN_SET, fixtureContracts, mainContracts, type Doc } from '../helpers/contracts'

const good = () => parseContract(GOOD, 'sdp-biz-api', 'contracts/openapi/sdp-biz-api.yaml')

describe('生成的内容', () => {
  it('仓库里提交的生成结果和契约重新生成的一样（正式契约和夹具契约）', () => {
    for (const [set, contracts] of [[MAIN_SET, mainContracts()], [FIXTURE_SET, fixtureContracts()]] as const) {
      const files = generateSet(contracts, set.name)
      expect(readdirSync(set.out).sort()).toEqual(Object.keys(files).sort())
      for (const [name, content] of Object.entries(files)) expect(readFileSync(join(set.out, name), 'utf-8'), name).toBe(content)
    }
  })

  it('同一份契约每次生成的结果相同', () => {
    expect(generateApp(good())).toBe(generateApp(good()))
  })

  it('文件头写明是生成的、不要手改，以及来源', () => {
    for (const set of [MAIN_SET, FIXTURE_SET]) {
      for (const name of readdirSync(set.out)) {
        const head = readFileSync(join(set.out, name), 'utf-8').split('\n').slice(0, 3).join('\n')
        expect(head, name).toContain('由契约生成，不要手改')
        expect(head, name).toMatch(/contracts\/(openapi|fixtures)\//)
      }
    }
  })

  it('类型：必填与可选、可以是 null、枚举、数组、引用、键值表', () => {
    const c = good()
    const s = (c.doc as Doc).components.schemas
    s.Thing.properties.status = { type: 'string', enum: ['on', 'off'], description: '状态' }
    s.Thing.properties.tags = { type: 'array', items: { type: ['string', 'null'] } }
    s.Thing.properties.units = { type: 'object', additionalProperties: { type: 'string' } }
    s.Thing.properties.parent = { oneOf: [{ $ref: '#/components/schemas/Thing' }, { type: 'null' }] }
    s.Thing.properties['x-y'] = { type: 'boolean' }
    const code = generateApp(c)
    expect(code).toContain('export interface Thing {\n  thingId: string\n  name: string\n  weight?: number | null\n')
    expect(code).toContain("  /** 状态 */\n  status?: 'on' | 'off'\n")
    expect(code).toContain('  tags?: (string | null)[]\n')
    expect(code).toContain('  units?: Record<string, string>\n')
    expect(code).toContain('  parent?: Thing | null\n')
    expect(code).toContain("  'x-y'?: boolean\n")
    /* 嵌在里面的对象直接写成内联的类型 */
    expect(code).toContain('  parts?: {\n    partName?: string\n  }[]\n')
  })

  it('统一响应结构不生成类型：请求方法直接返回 data', () => {
    const code = generateApp(good())
    expect(code).not.toContain('ThingResponse')
    expect(code).not.toContain('ErrorResponse')
    expect(code).toContain('): Promise<Thing[]> {')
    expect(code).toContain('): Promise<Thing> {')
  })

  it('请求方法：名字取 operationId，地址去掉 /api，路径参数填进地址，查询参数和请求体分开传', () => {
    const code = generateApp(good())
    expect(code).toContain('export function listThings(params: ListThingsParams, options?: ApiCallOptions): Promise<Thing[]> {')
    expect(code).toContain("return request<Thing[]>('/biz/things', { ...options, method: 'GET', operationId: 'listThings', query: { keyword: params.keyword, page: params.page } })")
    expect(code).toContain('export interface ListThingsParams {\n  keyword?: string\n  page: number\n}')
    expect(code).toContain('export function updateThing(params: UpdateThingParams, body: ThingUpdate, options?: ApiCallOptions): Promise<Thing> {')
    expect(code).toContain("request<Thing>(`/biz/things/${encodeURIComponent(String(params.thingId))}`, { ...options, method: 'POST', operationId: 'updateThing', pathParams: { thingId: String(params.thingId) }, body })")
  })

  it('调用方的选项不能盖掉方法、地址上的内容：生成的字段写在 ...options 后面', () => {
    for (const line of generateApp(good()).split('\n').filter((l) => l.includes('return request<'))) {
      expect(line).toMatch(/\{ \.\.\.options, method: '[A-Z]+', operationId: '/)
    }
  })

  it('参数全是可选的时候，参数对象可以不传', () => {
    const c = good()
    ;(c.doc as Doc).paths['/api/biz/things'].get.parameters[1].required = false
    expect(generateApp(c)).toContain('export function listThings(params: ListThingsParams = {}, options?: ApiCallOptions)')
  })

  it('说明文字带进注释；说明里的 */ 不会把注释提前结束', () => {
    const c = good()
    ;(c.doc as Doc).paths['/api/biz/things'].get.description = '第一行\n第二行 */ alert(1)'
    const code = generateApp(c)
    expect(code).toContain('/**\n * 列表。GET /api/biz/things\n *\n * 第一行\n * 第二行 *\\/ alert(1)\n */\nexport function listThings')
  })

  it('名字撞了就报错，不悄悄生成出重名的类型', () => {
    const c = good()
    ;(c.doc as Doc).components.schemas.ListThingsParams = { type: 'string' }
    expect(() => generateApp(c)).toThrow('ListThingsParams')
    const d = good()
    ;(d.doc as Doc).components.schemas.Operations = { type: 'string' }
    expect(() => generateApp(d)).toThrow('Operations')
  })

  it('操作清单：每个操作的应用、方法、地址、成功状态、标签', () => {
    expect(MAIN_OPERATIONS.getSession).toEqual({ app: 'sdp-biz-api', method: 'GET', path: '/api/biz/session', status: 200, tags: ['session'], summary: '取当前会话' })
    expect(MAIN_OPERATIONS.switchPortal).toMatchObject({ method: 'POST', path: '/api/biz/session/switch-portal', tags: ['session'] })
    expect(Object.keys(FIXTURE_OPERATIONS)).toEqual(['fixtureListOrders', 'fixtureSubmitOrder', 'fixtureGetOrder', 'fixtureCancelOrder', 'fixtureStats'])
    const all = mainContracts().flatMap((c) => describeOperations(c.doc).map((o) => o.id))
    expect(Object.keys(MAIN_OPERATIONS).sort()).toEqual(all.sort())
  })

  it('还没有任何契约时也能生成（操作清单是空的）', () => {
    const files = generateSet([], '正式契约')
    expect(Object.keys(files)).toEqual(['operations.ts'])
    expect(files['operations.ts']).toContain('export type OperationTypes = Record<never, never>')
  })
})

describe('生成的请求方法', () => {
  const fetchMock = vi.fn<(url: string, init: RequestInit) => Promise<Response>>()
  const ok = (data: unknown): Response => new Response(JSON.stringify({ code: 0, message: 'OK', requestId: 'req-1', data }), { status: 200, headers: { 'Content-Type': 'application/json' } })
  const fail = (status: number, code: number, message: string): Response =>
    new Response(JSON.stringify({ code, message, requestId: 'req-2', data: null }), { status, headers: { 'Content-Type': 'application/json' } })
  const order: FixtureOrder = { orderId: '7301234567890123456', status: 'pending', lines: [{ productName: '螺纹钢', quantity: 30 }], amount: null, createdAt: '2026-11-23T08:00:00+08:00' }
  const handled: ApiError[] = []

  beforeEach(() => {
    fetchMock.mockReset()
    handled.length = 0
    vi.stubGlobal('fetch', fetchMock)
    setApiErrorHandler((err) => void handled.push(err))
  })
  afterEach(() => setApiErrorHandler(null))

  const sent = () => {
    const [url, init] = fetchMock.mock.calls[0]
    return { url, method: init.method, body: init.body === undefined ? undefined : JSON.parse(init.body as string), headers: init.headers as Record<string, string>, credentials: init.credentials }
  }

  it('带查询参数的列表：参数进查询串，没给的可选参数不出现，返回解开以后的 data', async () => {
    fetchMock.mockResolvedValue(ok({ total: 1, items: [order] }))
    const page = await fixtureListOrders({ dateFrom: '2026-11-01', dateTo: '2026-11-23', page: 2, status: 'pending' })
    expect(page).toEqual({ total: 1, items: [order] })
    expect(sent()).toMatchObject({ url: '/api/fixture/orders?status=pending&dateFrom=2026-11-01&dateTo=2026-11-23&page=2', method: 'GET', body: undefined, credentials: 'same-origin' })
  })

  it('数组参数写成重复的参数名', async () => {
    fetchMock.mockResolvedValue(ok({ dataDate: '2026-11-23', rows: [], units: {} }))
    await fixtureStats({ category: '建筑钢材', regions: ['江苏', '浙江'] })
    expect(sent().url).toBe('/api/fixture/stats?category=' + encodeURIComponent('建筑钢材') + '&regions=' + encodeURIComponent('江苏') + '&regions=' + encodeURIComponent('浙江'))
  })

  it('提交类操作：请求体是 JSON', async () => {
    fetchMock.mockResolvedValue(ok(order))
    expect(await fixtureSubmitOrder({ lines: [{ productName: '螺纹钢', quantity: 30 }] })).toEqual(order)
    expect(sent()).toMatchObject({ url: '/api/fixture/orders', method: 'POST', body: { lines: [{ productName: '螺纹钢', quantity: 30 }] } })
    expect(sent().headers['Content-Type']).toBe('application/json')
  })

  it('路径参数填进地址并转义', async () => {
    fetchMock.mockResolvedValue(ok(order))
    await fixtureGetOrder({ orderId: 'a/b c' })
    expect(sent()).toMatchObject({ url: '/api/fixture/orders/a%2Fb%20c', method: 'GET' })
  })

  it('没有返回内容的操作返回 null', async () => {
    fetchMock.mockResolvedValue(ok(null))
    expect(await fixtureCancelOrder({ orderId: '1' })).toBeNull()
    expect(sent()).toMatchObject({ url: '/api/fixture/orders/1/cancel', method: 'POST', body: undefined })
  })

  it('请求里不带任何身份：没有令牌、企业标识、用户标识、角色', async () => {
    fetchMock.mockResolvedValue(ok(order))
    await fixtureSubmitOrder({ lines: [{ productName: '螺纹钢', quantity: 30 }], remark: '加急' })
    const { url, headers, body } = sent()
    expect(Object.keys(headers).sort()).toEqual(['Accept', 'Content-Type'])
    expect(url + JSON.stringify(body)).not.toMatch(/token|enterprise|user|role/i)
  })

  it('出错走统一的错误处理：抛出 ApiError，并且已经提示过', async () => {
    fetchMock.mockResolvedValue(fail(403, 1102, '没有权限'))
    await expect(fixtureSubmitOrder({ lines: [] })).rejects.toMatchObject({ kind: 'forbidden', code: 1102, requestId: 'req-2', handled: true })
    expect(handled).toHaveLength(1)
    fetchMock.mockResolvedValue(fail(500, 5001, '系统内部错误'))
    await expect(fixtureListOrders({ dateFrom: '2026-11-01', dateTo: '2026-11-23', page: 1 })).rejects.toMatchObject({ kind: 'server', code: 5001 })
    expect(handled).toHaveLength(2)
  })

  it('调用方可以带选项（例如不做统一提示），但改不了方法和地址', async () => {
    fetchMock.mockResolvedValue(fail(400, 2002, '请求参数不正确'))
    await expect(fixtureSubmitOrder({ lines: [] }, { silent: true })).rejects.toMatchObject({ kind: 'biz', handled: false })
    expect(handled).toHaveLength(0)
    fetchMock.mockResolvedValue(ok(order))
    await fixtureGetOrder({ orderId: '1' }, { method: 'DELETE', operationId: 'x' } as never)
    expect(fetchMock.mock.calls[1][1].method).toBe('GET')
  })

  it('正式契约的两个会话方法', async () => {
    const session = { userName: '甲', account: 'a', orgName: '乙', portal: 'upstream', portals: ['upstream'], roles: ['UP_ADMIN'] }
    fetchMock.mockImplementation(async () => ok(session))
    expect(await getSession()).toEqual(session)
    expect(sent()).toMatchObject({ url: '/api/biz/session', method: 'GET' })
    fetchMock.mockClear()
    await switchPortal({ portal: 'downstream' })
    expect(sent()).toMatchObject({ url: '/api/biz/session/switch-portal', method: 'POST', body: { portal: 'downstream' } })
  })
})
