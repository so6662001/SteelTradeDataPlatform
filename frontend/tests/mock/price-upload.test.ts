/* 价格上传的 mock（src/mock/handlers/price-upload.ts）：返回的结构由 conformance.test.ts 按契约核对，这里看规则和后端一样——
 * 状态机 SM-11（默认关闭；开启要确认条款；关着不能改范围、口径、用途；开着不能再开）、“仅自查与对标”暂未开放、
 * 范围取值的核对、关闭并清除、清除范围、只经营非钢材的企业没有这一块、只有企业管理员看得到。
 * 页面（T-M2-23）照着 mock 做出来，换到后端不用改。 */
import { beforeEach, describe, expect, it } from 'vitest'
import type { PricePurge, PriceUploadChange, PriceUploadView } from '@/api/sdp-downstream-api'
import { ROLE, type RoleCode } from '@/config/roles'
import { mocks } from '@/mock/handlers'
import { resetPriceUploadMock, setPriceUploadMockNonSteelOnly, setPriceUploadMockOpened, setPriceUploadMockRole } from '@/mock/handlers/price-upload'
import { writeMockSession } from '@/mock/session-state'
import { callMock } from '@/mock/transport'

const GET = 'getDownstreamPriceUpload'
const OPEN = 'openDownstreamPriceUpload'
const CLOSE = 'closeDownstreamPriceUpload'
const USAGE = 'changeDownstreamPriceUploadUsage'
const SCOPE = 'changeDownstreamPriceUploadScope'
const DEFAULTS = 'changeDownstreamPriceUploadDefaults'
const CHANGES = 'listDownstreamPriceUploadChanges'
const PURGES = 'listDownstreamPricePurges'
const PURGE = 'submitDownstreamPricePurge'

interface Reply {
  status: number
  code: number
  data: unknown
}

async function call(operationId: string, req: { params?: unknown; body?: unknown } = {}): Promise<Reply> {
  const res = await callMock(mocks, operationId, req)
  const body = res.body as { code: number; data?: unknown }
  return { status: res.status, code: body.code, data: body.data }
}

async function ok<T>(operationId: string, req: { params?: unknown; body?: unknown } = {}): Promise<T> {
  const res = await call(operationId, req)
  expect([res.status, res.code], JSON.stringify(res)).toEqual([200, 0])
  return res.data as T
}

async function denied(operationId: string, req: { params?: unknown; body?: unknown }, status: number, code: number): Promise<void> {
  const res = await call(operationId, req)
  expect([res.status, res.code], JSON.stringify(res)).toEqual([status, code])
}

const view = (): Promise<PriceUploadView> => ok<PriceUploadView>(GET)
const changeTypes = async (): Promise<string[]> => (await ok<{ items: PriceUploadChange[] }>(CHANGES)).items.map((c) => c.type)
const purgeList = async (): Promise<PricePurge[]> => (await ok<{ items: PricePurge[] }>(PURGES)).items
const scope = (categories: string[], products: string[] = [], mills: string[] = [], warehouses: string[] = []): { body: unknown } => ({
  body: { categories, products, mills, warehouses },
})

function as(role: RoleCode | null): void {
  resetPriceUploadMock()
  writeMockSession({ loggedIn: true, portal: 'downstream' })
  setPriceUploadMockRole(role)
}

describe('价格上传的 mock：状态机和规则', () => {
  beforeEach(() => as(null))

  it('默认关闭：范围不限、默认口径、没有变更记录', async () => {
    const v = await view()
    expect(v).toEqual({
      status: 'OFF',
      enabled: false,
      scope: { categories: [], products: [], mills: [], warehouses: [] },
      defaults: { taxIncluded: true, priceTerm: 'EX_WAREHOUSE', weightMode: 'THEORETICAL' },
      applicable: true,
      selfUsageAvailable: false,
      canOperate: true,
    })
    expect(await changeTypes()).toEqual([])
    expect(await purgeList()).toEqual([])
  })

  it('开启：要确认条款（3972）；仅自查与对标暂未开放（3973）；开了以后不能再开（3970）', async () => {
    await denied(OPEN, { body: { termsConfirmed: false, usage: 'SHARE' } }, 400, 3972)
    await denied(OPEN, { body: { termsConfirmed: true, usage: 'SELF' } }, 409, 3973)
    expect((await view()).status).toBe('OFF')

    const opened = await ok<PriceUploadView>(OPEN, { body: { termsConfirmed: true, usage: 'SHARE' } })

    expect(opened).toMatchObject({ status: 'ON_SHARE', enabled: true, usage: 'SHARE', openedByName: '陈海峰' })
    expect(opened.termsConfirmedAt).toBe(opened.openedAt)
    expect(opened.closedAt).toBeUndefined()
    expect(await view()).toEqual(opened)
    expect(await changeTypes()).toEqual(['SWITCH'])
    await denied(OPEN, { body: { termsConfirmed: true, usage: 'SHARE' } }, 409, 3970)
    await denied(USAGE, { body: { usage: 'SELF' } }, 409, 3973)
    await denied(USAGE, { body: { usage: 'SHARE' } }, 409, 3970)
  })

  it('关着的时候：不能改范围和口径（3974），不能再关、不能改用途（3970），可以提交清除', async () => {
    await denied(SCOPE, scope(['PIPE']), 409, 3974)
    await denied(DEFAULTS, { body: { taxIncluded: false, priceTerm: 'DELIVERED', weightMode: 'SCALE' } }, 409, 3974)
    await denied(CLOSE, { body: {} }, 409, 3970)
    await denied(USAGE, { body: { usage: 'SHARE' } }, 409, 3970)

    const purge = await ok<PricePurge>(PURGE, { body: { range: 'ALL' } })

    expect(purge).toMatchObject({ range: 'ALL', status: 'REQUESTED' })
    expect((await view()).status).toBe('OFF')
    expect(await changeTypes()).toEqual(['PURGE'])
  })

  it('改范围：取值规整（去重、排序）；非钢材大类、字典里没有的品牌、写法不对的拒绝（3975）；和现在一样（3976）', async () => {
    setPriceUploadMockOpened()
    await denied(SCOPE, scope(['AUX_MATERIAL']), 400, 3975)
    await denied(SCOPE, scope(['pipe']), 400, 3975)
    await denied(SCOPE, scope([], ['螺纹钢']), 400, 3975)
    await denied(SCOPE, scope([], [], ['739999']), 400, 3975)
    await denied(SCOPE, scope([], [], ['0730001']), 400, 3975)
    await denied(SCOPE, scope(['HOT_ROLLED_COIL', 'CONSTRUCTION_STEEL'], [], ['730002', '730001']), 400, 3976)
    expect(await changeTypes()).toEqual(['SCOPE', 'SWITCH'])

    const changed = await ok<PriceUploadView>(SCOPE, scope(['PIPE', 'MEDIUM_PLATE', 'PIPE'], ['700501'], ['730001'], [' WH02 ', 'WH01']))

    expect(changed.scope).toEqual({ categories: ['MEDIUM_PLATE', 'PIPE'], products: ['700501'], mills: ['730001'], warehouses: ['WH01', 'WH02'] })
    const log = (await ok<{ items: PriceUploadChange[] }>(CHANGES)).items
    expect(log[0]).toMatchObject({ type: 'SCOPE', summary: '上传范围改为：大类 2 个、品名 1 个、品牌 1 个、仓库 2 个', scope: changed.scope })

    const all = await ok<PriceUploadView>(SCOPE, scope([]))
    expect(all.scope).toEqual({ categories: [], products: [], mills: [], warehouses: [] })
    expect((await ok<{ items: PriceUploadChange[] }>(CHANGES)).items[0].summary).toBe('上传范围改为：不限')
  })

  it('改口径默认值：和现在一样（3976）；改了留一条记录，带着改成了什么', async () => {
    setPriceUploadMockOpened()
    await denied(DEFAULTS, { body: { taxIncluded: true, priceTerm: 'EX_WAREHOUSE', weightMode: 'THEORETICAL' } }, 400, 3976)

    const changed = await ok<PriceUploadView>(DEFAULTS, { body: { taxIncluded: false, priceTerm: 'DELIVERED', weightMode: 'SCALE' } })

    expect(changed.defaults).toEqual({ taxIncluded: false, priceTerm: 'DELIVERED', weightMode: 'SCALE' })
    const latest = (await ok<{ items: PriceUploadChange[] }>(CHANGES)).items[0]
    expect(latest).toMatchObject({ type: 'DEFAULTS', summary: '口径默认值改为：不含税、送到价、磅计', defaults: changed.defaults })
  })

  it('关闭并清除：变成关闭，范围留着，登记一个清除请求，一条变更记录；再开启范围带出来', async () => {
    setPriceUploadMockOpened()

    const closed = await ok<{ setting: PriceUploadView; purge?: PricePurge }>(CLOSE, { body: { purgeUploaded: true } })

    expect(closed.setting).toMatchObject({ status: 'OFF', enabled: false })
    expect(closed.setting.usage).toBeUndefined()
    expect(closed.setting.closedAt).toBeDefined()
    expect(closed.setting.scope.categories).toEqual(['CONSTRUCTION_STEEL', 'HOT_ROLLED_COIL'])
    expect(closed.purge).toMatchObject({ range: 'ALL', status: 'REQUESTED' })
    expect(await purgeList()).toEqual([closed.purge])
    expect(await changeTypes()).toEqual(['SWITCH', 'SCOPE', 'SWITCH'])

    const reopened = await ok<PriceUploadView>(OPEN, { body: { termsConfirmed: true, usage: 'SHARE' } })
    expect(reopened.scope.mills).toEqual(['730001', '730002'])
    expect(reopened.closedAt).toBeUndefined()
  })

  it('关闭不选清除：没有清除请求', async () => {
    setPriceUploadMockOpened()
    const closed = await ok<{ setting: PriceUploadView; purge?: PricePurge }>(CLOSE, { body: {} })
    expect(closed.purge).toBeUndefined()
    expect(await purgeList()).toEqual([])
  })

  it('提交清除：范围和日期要配得上，日期不晚于今天（3978）；不改开关；新的在前', async () => {
    setPriceUploadMockOpened()
    await denied(PURGE, { body: { range: 'BEFORE_DATE' } }, 400, 3978)
    await denied(PURGE, { body: { range: 'ALL', beforeDate: '2026-11-01' } }, 400, 3978)
    await denied(PURGE, { body: { range: 'BEFORE_DATE', beforeDate: '2027-01-01' } }, 400, 3978)

    await ok<PricePurge>(PURGE, { body: { range: 'ALL' } })
    const dated = await ok<PricePurge>(PURGE, { body: { range: 'BEFORE_DATE', beforeDate: '2026-11-01' } })

    expect(dated).toMatchObject({ range: 'BEFORE_DATE', beforeDate: '2026-11-01', status: 'REQUESTED' })
    expect((await purgeList()).map((p) => p.range)).toEqual(['BEFORE_DATE', 'ALL'])
    expect((await view()).status).toBe('ON_SHARE')
    expect((await ok<{ items: PriceUploadChange[] }>(CHANGES)).items[0].summary).toBe('清除已上传的价格与金额（业务日期早于 2026-11-01 的）')
  })

  it('变更记录翻页：一页一条，游标接着翻', async () => {
    setPriceUploadMockOpened()
    const first = await ok<{ items: PriceUploadChange[]; nextCursor?: string }>(CHANGES, { params: { pageSize: 1 } })
    expect(first.items.map((c) => c.type)).toEqual(['SCOPE'])
    const second = await ok<{ items: PriceUploadChange[]; nextCursor?: string }>(CHANGES, { params: { pageSize: 1, cursor: first.nextCursor } })
    expect(second.items.map((c) => c.type)).toEqual(['SWITCH'])
    expect(second.nextCursor).toBeUndefined()
  })
})

describe('价格上传的 mock：谁看得到、哪些企业有', () => {
  beforeEach(() => as(null))

  it('数据管理员、接口对接员、只读成员：九个接口都是 1102，设置没有变', async () => {
    for (const role of [ROLE.DN_DATA, ROLE.DN_INTEGRATOR, ROLE.DN_READONLY]) {
      as(role)
      setPriceUploadMockRole(role)
      const calls: Array<[string, { params?: unknown; body?: unknown }]> = [
        [GET, {}],
        [CHANGES, {}],
        [PURGES, {}],
        [OPEN, { body: { termsConfirmed: true, usage: 'SHARE' } }],
        [CLOSE, { body: {} }],
        [USAGE, { body: { usage: 'SHARE' } }],
        [SCOPE, scope(['PIPE'])],
        [DEFAULTS, { body: { taxIncluded: false, priceTerm: 'DELIVERED', weightMode: 'SCALE' } }],
        [PURGE, { body: { range: 'ALL' } }],
      ]
      for (const [operationId, req] of calls) await denied(operationId, req, 403, 1102)
      setPriceUploadMockRole(null)
      expect((await view()).status).toBe('OFF')
      expect(await changeTypes()).toEqual([])
    }
  })

  it('只经营非钢材的企业：看得到“没有这一块”，六个修改接口都是 3979', async () => {
    setPriceUploadMockNonSteelOnly(true)
    expect(await view()).toMatchObject({ applicable: false, status: 'OFF' })
    await denied(OPEN, { body: { termsConfirmed: true, usage: 'SHARE' } }, 409, 3979)
    await denied(CLOSE, { body: {} }, 409, 3979)
    await denied(USAGE, { body: { usage: 'SHARE' } }, 409, 3979)
    await denied(SCOPE, scope(['PIPE']), 409, 3979)
    await denied(DEFAULTS, { body: { taxIncluded: false, priceTerm: 'DELIVERED', weightMode: 'SCALE' } }, 409, 3979)
    await denied(PURGE, { body: { range: 'ALL' } }, 409, 3979)
    expect(await changeTypes()).toEqual([])
  })

  it('没有登录是 1101；上游厂家端的人是 1102', async () => {
    writeMockSession({ loggedIn: false })
    await denied(GET, {}, 401, 1101)
    await denied(OPEN, { body: { termsConfirmed: true, usage: 'SHARE' } }, 401, 1101)
    writeMockSession({ loggedIn: true, portal: 'upstream' })
    await denied(GET, {}, 403, 1102)
  })

  it('换回示例数据以后，角色、企业、设置都换回开始的样子', async () => {
    setPriceUploadMockOpened()
    setPriceUploadMockRole(ROLE.DN_READONLY)
    setPriceUploadMockNonSteelOnly(true)
    resetPriceUploadMock()
    expect(await view()).toMatchObject({ status: 'OFF', applicable: true, canOperate: true })
  })
})
