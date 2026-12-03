/* 上传条件规则的 mock（src/mock/handlers/upload-rule.ts）：返回的结构由 conformance.test.ts 按契约核对，这里看两件事。
 * 一是示例数据和原型对得上：现在执行的规则、版本历史、近 7 日已上传的基数都只写在原型“上传条件规则”页自己的脚本里，
 * mock 里是照着转写的。这里每次读原型的那一页逐项比，原型改了就失败，回去照着改 mock。
 * 原型和后端不一样的地方（销售、库存各排各的版本号 OQ-332；“按 ERP 内部编码排除”是二期的 DN-23，后端没有）照后端，
 * 下面一处一处写明是怎么对上的，不是把不一样的地方略过去。
 * 二是九个接口各自的规则和后端一样，页面照着 mock 做出来换到后端不用改。 */
import { beforeEach, describe, expect, it } from 'vitest'
import type {
  ListingOptions,
  UploadRuleCondition,
  UploadRuleConditionInput,
  UploadRuleDataType,
  UploadRuleDimensions,
  UploadRuleOverview,
  UploadRuleTrial,
  UploadRuleVersion,
  UploadRuleVersionPage,
  UploadSettingGrainList,
} from '@/api/sdp-downstream-api'
import { mocks } from '@/mock/handlers'
import { resetUploadRuleMock } from '@/mock/handlers/upload-rule'
import { writeMockSession } from '@/mock/session-state'
import { callMock } from '@/mock/transport'
import { readProto } from '../helpers/prototype'

const page = readProto('downstream/upload-rules.html')

// ---------------------------------------------------------------- 原型页面脚本里的示例数据

interface ProtoRule { mode: 'in' | 'ex'; dim: string; op: string; vals: string[] }
interface ProtoVersion { v: string; by: string; role: string; at: string; eff: string; sum: string; status: string; snap: string }
interface ProtoBase { cat?: string; name: string; unit?: string; sales: [number, number]; stock: [number, number] }
interface ProtoData { V7: { sales: ProtoRule[]; stock: ProtoRule[] }; HISTORY: ProtoVersion[]; BASE: ProtoBase[]; NS_BASE: ProtoBase[] }

/* 原型页面的脚本是普通的对象字面量和几个小函数，只能这样取值；内容来自仓库里的文件，不是外来输入 */
function protoData(): ProtoData {
  const m = /(let seq = 100;\n[\s\S]*?)\n\s*const TPL_OF = /.exec(page)
  if (!m) throw new Error('原型的上传条件规则页里找不到示例数据那一段，页面的结构可能变了')
  return new Function(`${m[1]}\nreturn { V7, HISTORY, BASE, NS_BASE }`)() as ProtoData
}

const PROTO = protoData()
/** 原型里“按 ERP 内部编码排除”的那一条：二期的（DN-23），后端和 mock 都没有 */
const isErpCode = (r: ProtoRule): boolean => r.dim === 'ERP 客户编码'
const ROLE_OF: Record<string, string> = { 企业管理员: 'DN_ADMIN', 数据管理员: 'DN_DATA' }

/** 条件的自然语言写法拆回原型的四段。取值按名称排了序再比：后端按编码排序，名称的先后和原型不一样 */
function shape(c: UploadRuleCondition): ProtoRule {
  const [mode, dim, op, ...rest] = c.text.split(' ')
  return { mode: mode === '只上传' ? 'in' : 'ex', dim, op, vals: rest.join(' ').split('、').sort() }
}
const protoShape = (r: ProtoRule): ProtoRule => ({ mode: r.mode, dim: r.dim, op: r.op, vals: [...r.vals].sort() })
const snapOf = (v: ProtoVersion): { sales: ProtoRule[]; stock: ProtoRule[] } => JSON.parse(v.snap) as { sales: ProtoRule[]; stock: ProtoRule[] }
const stamp = (text: string): string => `${text.replace(' ', 'T')}:00+08:00`

// ---------------------------------------------------------------- 调 mock

interface Reply<T> { status: number; code: number; data: T }

async function call<T = unknown>(operationId: string, req: { params?: unknown; body?: unknown } = {}): Promise<Reply<T>> {
  const res = await callMock(mocks, operationId, req)
  const body = res.body as { code: number; data?: T }
  return { status: res.status, code: body.code, data: body.data as T }
}

async function ok<T>(operationId: string, req: { params?: unknown; body?: unknown } = {}): Promise<T> {
  const res = await call<T>(operationId, req)
  expect(res.status, `${operationId}：${JSON.stringify(res)}`).toBe(200)
  return res.data
}

async function fails(operationId: string, req: { params?: unknown; body?: unknown }, status: number, code: number): Promise<void> {
  const res = await call(operationId, req)
  expect([res.status, res.code], operationId).toEqual([status, code])
}

const overview = (dataType: UploadRuleDataType): Promise<UploadRuleOverview> => ok('getDownstreamUploadRule', { params: { dataType } })
const versions = async (dataType: UploadRuleDataType): Promise<UploadRuleVersion[]> => (await ok<UploadRuleVersionPage>('listDownstreamUploadRuleVersions', { params: { dataType, pageSize: 100 } })).items
const put = (dataType: UploadRuleDataType, conditions: UploadRuleConditionInput[]): Promise<UploadRuleVersion> => ok('putDownstreamUploadRuleDraft', { body: { dataType, conditions } })
const trial = (dataType: UploadRuleDataType): Promise<UploadRuleTrial> => ok('trialDownstreamUploadRuleDraft', { body: { dataType } })
const save = (dataType: UploadRuleDataType, timing: string, more: Record<string, unknown> = {}): Promise<UploadRuleVersion> => ok('saveDownstreamUploadRuleDraft', { body: { dataType, timing, ...more } })

const inputOf = ({ text: _text, ...rest }: UploadRuleCondition): UploadRuleConditionInput => rest
const current = async (dataType: UploadRuleDataType): Promise<UploadRuleConditionInput[]> => ((await overview(dataType)).effective?.conditions ?? []).map(inputOf)

const NO_COIL: UploadRuleConditionInput = { mode: 'EXCLUDE', dim: 'CATEGORY', op: 'IN', values: ['HOT_ROLLED_COIL'], labels: ['热轧板卷'] }
const NO_TRADER: UploadRuleConditionInput = { mode: 'EXCLUDE', dim: 'CUSTOMER_TYPE', op: 'IN', values: ['贸易商'] }

/** 销售规则在现在执行的条件上加一条，存成草稿 */
const draftWith = async (extra: UploadRuleConditionInput = NO_COIL): Promise<UploadRuleVersion> => put('SALES', [...(await current('SALES')), extra])

/** 销售规则有一个明天零点生效的版本 */
async function pendingSales(): Promise<UploadRuleVersion> {
  await draftWith()
  await trial('SALES')
  return save('SALES', 'NEXT_DAY')
}

beforeEach(() => {
  resetUploadRuleMock()
  writeMockSession({ loggedIn: true, portal: 'downstream' })
})

// ---------------------------------------------------------------- 示例数据和原型一致

describe('上传条件规则的 mock 用的是原型页面的示例数据', () => {
  it('现在执行的规则：销售是原型 V7 的销售规则去掉“按 ERP 内部编码排除”（二期，后端没有），库存和原型一样', async () => {
    expect(PROTO.V7.sales.filter(isErpCode)).toHaveLength(1)
    expect(PROTO.V7.stock.filter(isErpCode)).toHaveLength(0)

    const sales = await overview('SALES')
    const stock = await overview('INVENTORY')

    expect(sales.effective?.conditions.map(shape)).toEqual(PROTO.V7.sales.filter((r) => !isErpCode(r)).map(protoShape))
    expect(stock.effective?.conditions.map(shape)).toEqual(PROTO.V7.stock.map(protoShape))
    for (const o of [sales, stock]) {
      expect(o.effective?.status).toBe('ACTIVE')
      expect([o.pending, o.draft, o.draftAdded, o.draftRemoved]).toEqual([undefined, undefined, [], []])
    }
  })

  it('版本历史：原型七个版本里销售规则变过的六个、库存规则变过的四个，各排各的版本号（OQ-332），修改人、时间、内容都是原型的', async () => {
    /* 原型的版本从新到旧；倒过来从旧到新，一个一个看销售、库存的规则相对上一版变没变（“按 ERP 内部编码排除”不算） */
    const oldFirst = [...PROTO.HISTORY].reverse()
    expect(oldFirst.map((v) => v.v)).toEqual(['v1', 'v2', 'v3', 'v4', 'v5', 'v6', 'v7'])
    const rulesOf = (v: ProtoVersion, side: 'sales' | 'stock'): ProtoRule[] => snapOf(v)[side].filter((r) => !isErpCode(r)).map(protoShape)
    const changedIn = (side: 'sales' | 'stock'): ProtoVersion[] =>
      oldFirst.filter((v, i) => i === 0 || JSON.stringify(rulesOf(v, side)) !== JSON.stringify(rulesOf(oldFirst[i - 1], side)))
    /* 原型 v6 只加了“按 ERP 内部编码排除”，去掉它以后销售规则没有变，所以 mock 里没有这一版；库存规则在 v6、v7 没有变。
     * 原型 v2 的库存快照写的是“仅建材”，mock 的库存规则那时还是全量上传（原型的摘要只写了套用模板，没有说库存），这一版不比。 */
    expect(changedIn('sales').map((v) => v.v)).toEqual(['v1', 'v2', 'v3', 'v4', 'v5', 'v7'])
    expect(changedIn('stock').map((v) => v.v)).toEqual(['v1', 'v2', 'v3', 'v4', 'v5'])
    const stockShown = changedIn('stock').filter((v) => v.v !== 'v2')

    for (const [dataType, side, expected] of [['SALES', 'sales', changedIn('sales')], ['INVENTORY', 'stock', stockShown]] as const) {
      const got = (await versions(dataType)).reverse()
      expect(got.map((v) => v.versionNo), dataType).toEqual(expected.map((_, i) => i + 1))
      expect(got.map((v) => [v.editedByName, v.editedByRole, v.editedAt, v.effectiveAt]), dataType).toEqual(expected.map((v) => [v.by, ROLE_OF[v.role], stamp(v.at), stamp(v.eff)]))
      expect(got.map((v) => v.conditions.map(shape)), dataType).toEqual(expected.map((v) => rulesOf(v, side)))
      expect(got.map((v) => v.status), dataType).toEqual([...expected.slice(1).map(() => 'RETIRED'), 'ACTIVE'])
      expect(got.map((v) => [v.canRollback, v.cancellable]), dataType).toEqual([...expected.slice(1).map(() => [true, false]), [false, false]])
    }
  })

  it('试算的基数：销售规则近 7 日已上传的条数、吨位和数量是原型 BASE、NS_BASE 的销售一列', async () => {
    await draftWith()

    const t = await trial('SALES')

    expect(t.impact.available).toBe(true)
    expect(t.impact.steel?.map((p) => [p.categoryName, p.productName, p.uploadedRows, p.uploadedTons])).toEqual(PROTO.BASE.map((p) => [p.cat, p.name, ...p.sales]))
    expect(t.impact.nonSteel?.map((p) => [p.productName, p.unit, p.uploadedRows, p.uploadedQuantity])).toEqual(PROTO.NS_BASE.map((p) => [p.name, p.unit, ...p.sales]))
    /* 排除热轧板卷：那两个品名整条不再上传，别的不变 */
    expect(t.impact.steel?.map((p) => [p.productName, p.droppedRows, p.droppedTons])).toEqual(PROTO.BASE.map((p) => [p.name, ...(p.cat === '热轧板卷' ? p.sales : [0, 0])]))
    expect(t.impact.nonSteel?.map((p) => [p.droppedRows, p.droppedQuantity])).toEqual([[0, 0]])
  })

  it('来源系统：上传粒度的 mock 里是原型的两个来源系统，一个行级、一个日汇总', async () => {
    const m = /sources: (\[.*\]),\n/.exec(page)
    expect(m, '原型的上传条件规则页里找不到来源系统那一行').not.toBeNull()
    const sources = new Function(`return ${m![1]}`)() as { k: string; name: string; grain: string; since: string }[]

    const grains = await ok<UploadSettingGrainList>('listDownstreamUploadSettingGrains', { params: { env: 'PROD' } })

    expect(grains.items.map((g) => [g.sourceSystem, g.sourceSystemName, g.grain, g.grain === 'DAILY_SUMMARY' ? g.grainEffectiveFrom : ''])).toEqual(
      sources.map((s) => [s.k, s.name, s.grain === 'daily' ? 'DAILY_SUMMARY' : 'LINE', s.since]),
    )
  })

  it('大类、品牌的编码是上架画像选项接口里有的，名称也一样（页面这两个条件的可选项从那里取）', async () => {
    const options = await ok<ListingOptions>('getDownstreamListingOptions')
    const nameOf = new Map<string, string>([...options.categories.map((c) => [`CATEGORY/${c.categoryCode}`, c.name] as const), ...options.brands.map((b) => [`MILL/${b.brandCode}`, b.name] as const)])
    const used = [...(await versions('SALES')), ...(await versions('INVENTORY'))].flatMap((v) => v.conditions).filter((c) => c.dim === 'CATEGORY' || c.dim === 'MILL')

    expect(used.length).toBeGreaterThan(0)
    for (const c of used) expect(c.values.map((v) => nameOf.get(`${c.dim}/${v}`)), c.text).toEqual(c.labels)
  })
})

// ---------------------------------------------------------------- 九个接口各自的行为

describe('getDownstreamUploadRule', () => {
  it('没有登录是 1101；别的端的人是 1102', async () => {
    writeMockSession({ loggedIn: false })
    await fails('getDownstreamUploadRule', { params: { dataType: 'SALES' } }, 401, 1101)
    writeMockSession({ loggedIn: true, portal: 'upstream' })
    await fails('getDownstreamUploadRule', { params: { dataType: 'SALES' } }, 403, 1102)
  })

  it('有草稿时带上草稿，并说出相对现在执行的规则加了什么、去了什么', async () => {
    const before = await current('SALES')
    await put('SALES', [...before.filter((c) => c.dim !== 'WAREHOUSE'), NO_COIL])

    const o = await overview('SALES')

    expect(o.draft).toMatchObject({ status: 'DRAFT', trialed: false, cancellable: false, canRollback: false })
    expect(o.draft?.versionNo).toBeUndefined()
    expect(o.draftAdded.map((c) => c.text)).toEqual(['排除 大类 为 热轧板卷'])
    expect(o.draftRemoved.map((c) => c.text)).toEqual(['只上传 仓库 属于 苏州望亭库、上海宝山库、无锡惠山库'])
    expect(o.effective?.versionNo).toBe(6)
    /* 库存规则不受影响 */
    expect((await overview('INVENTORY')).draft).toBeUndefined()
  })
})

describe('listDownstreamUploadRuleDimensions', () => {
  it('销售规则 18 个维度；库存规则没有流向地、客户类型、单笔吨位、单笔数量', async () => {
    const sales = await ok<UploadRuleDimensions>('listDownstreamUploadRuleDimensions', { params: { dataType: 'SALES' } })
    const stock = await ok<UploadRuleDimensions>('listDownstreamUploadRuleDimensions', { params: { dataType: 'INVENTORY' } })

    expect(sales.items).toHaveLength(18)
    expect(sales.items.map((d) => d.dim).filter((d) => !stock.items.some((s) => s.dim === d))).toEqual(['DEST_REGION', 'CUSTOMER_TYPE', 'LINE_WEIGHT', 'LINE_QUANTITY'])
    expect([sales.nonSteelOnly, sales.maxConditions, sales.maxValues, sales.maxValueLength]).toEqual([false, 50, 200, 64])
  })

  it('业务日期只能做“只上传”；单笔吨位和数量在日汇总下只在 ERP 端执行；规格范围各有模板和单位', async () => {
    const { items } = await ok<UploadRuleDimensions>('listDownstreamUploadRuleDimensions', { params: { dataType: 'SALES' } })
    const of = (dim: string): (typeof items)[number] => items.find((d) => d.dim === dim)!

    expect(of('BIZ_DATE_FROM')).toMatchObject({ kind: 'DATE', modes: ['INCLUDE'], ops: ['GTE'] })
    expect(items.filter((d) => d.erpOnlyInDailySummary).map((d) => d.dim)).toEqual(['LINE_WEIGHT', 'LINE_QUANTITY'])
    expect(of('LINE_WEIGHT')).toMatchObject({ kind: 'THRESHOLD', ops: ['GT', 'LT'], unit: '吨' })
    expect(items.filter((d) => d.kind === 'RANGE').map((d) => [d.dim, d.template, d.unit])).toEqual([
      ['DIAMETER', 'CONSTRUCTION', 'mm'],
      ['THICKNESS', 'PLATE', 'mm'],
      ['WIDTH', 'PLATE', 'mm'],
      ['WALL_THICKNESS', 'PIPE', 'mm'],
      ['NEG_TOLERANCE_PCT', 'SECTION', '%'],
      ['UNIT_WEIGHT_KG', 'SECTION', 'kg/m'],
    ])
    expect(of('CUSTOMER_TYPE').options).toEqual([{ value: '终端', label: '终端' }, { value: '贸易商', label: '贸易商' }])
    expect(of('MEASURE_TYPE').options?.map((o) => o.value)).toEqual(['TONNAGE', 'QUANTITY'])
  })
})

describe('putDownstreamUploadRuleDraft', () => {
  it('取值按编码排序、名称跟着走；只上传的条件排在排除的前面；自然语言写法由 mock 给', async () => {
    const d = await put('SALES', [
      { mode: 'EXCLUDE', dim: 'LINE_WEIGHT', op: 'GT', values: ['300'] },
      { mode: 'INCLUDE', dim: 'CATEGORY', op: 'IN', values: ['HOT_ROLLED_COIL', 'CONSTRUCTION_STEEL'], labels: ['热轧板卷', '建筑钢材'] },
      { mode: 'INCLUDE', dim: 'THICKNESS', op: 'BETWEEN', values: ['2', '6'] },
    ])

    expect(d.conditions.map((c) => [c.mode, c.dim, c.values, c.labels])).toEqual([
      ['INCLUDE', 'CATEGORY', ['CONSTRUCTION_STEEL', 'HOT_ROLLED_COIL'], ['建筑钢材', '热轧板卷']],
      ['INCLUDE', 'THICKNESS', ['2', '6'], undefined],
      ['EXCLUDE', 'LINE_WEIGHT', ['300'], undefined],
    ])
    expect(d.conditions.map((c) => c.text)).toEqual(['只上传 大类 属于 建筑钢材、热轧板卷', '只上传 厚度 介于 2–6 mm（只对板材生效）', '排除 单笔吨位 大于 300 吨'])
    expect(d.text).toBe('只上传：大类 属于 建筑钢材、热轧板卷，且厚度 介于 2–6 mm（只对板材生效）；排除：单笔吨位 大于 300 吨')
    expect(d.trialed).toBe(false)
  })

  it('没有条件就是全量上传；再存一份一样的不换草稿，改了就要重新试算', async () => {
    const first = await put('INVENTORY', [])
    expect([first.conditions, first.text]).toEqual([[], '全量上传'])
    expect((await trial('INVENTORY')).conditions).toEqual([])
    expect((await put('INVENTORY', [])).trialed).toBe(true)

    const changed = await put('INVENTORY', [NO_COIL])

    expect([changed.versionId, changed.trialed]).toEqual([first.versionId, false])
  })

  it.each<[string, UploadRuleDataType, UploadRuleConditionInput[]]>([
    ['库存规则不能用单笔吨位', 'INVENTORY', [{ mode: 'EXCLUDE', dim: 'LINE_WEIGHT', op: 'GT', values: ['500'] }]],
    ['业务日期不能做排除条件', 'SALES', [{ mode: 'EXCLUDE', dim: 'BIZ_DATE_FROM', op: 'GTE', values: ['2026-01-01'] }]],
    ['同一种条件类型、同一个维度、同一种运算只能有一条', 'SALES', [NO_COIL, { ...NO_COIL, values: ['AUX_MATERIAL'], labels: ['配套辅材'] }]],
    ['取值一个都没有', 'SALES', [{ mode: 'INCLUDE', dim: 'MILL', op: 'IN', values: [] }]],
    ['地区不是 6 位代码', 'SALES', [{ mode: 'INCLUDE', dim: 'DEST_REGION', op: 'IN', values: ['无锡市'] }]],
    ['客户类型不在可选值里', 'SALES', [{ mode: 'INCLUDE', dim: 'CUSTOMER_TYPE', op: 'IN', values: ['其他'] }]],
    ['日期的格式不对', 'SALES', [{ mode: 'INCLUDE', dim: 'BIZ_DATE_FROM', op: 'GTE', values: ['2026/01/01'] }]],
    ['阈值不大于零', 'SALES', [{ mode: 'EXCLUDE', dim: 'LINE_WEIGHT', op: 'GT', values: ['0'] }]],
    ['范围的上限不大于下限', 'SALES', [{ mode: 'INCLUDE', dim: 'DIAMETER', op: 'BETWEEN', values: ['25', '12'] }]],
    ['运算和维度对不上', 'SALES', [{ mode: 'INCLUDE', dim: 'CATEGORY', op: 'GT', values: ['1'] }]],
  ])('%s：3969，草稿不变', async (_name, dataType, conditions) => {
    await fails('putDownstreamUploadRuleDraft', { body: { dataType, conditions } }, 400, 3969)
    expect((await overview(dataType)).draft).toBeUndefined()
  })

  it('一份规则最多 50 个条件', async () => {
    const many = Array.from({ length: 51 }, (): UploadRuleConditionInput => NO_COIL)
    await fails('putDownstreamUploadRuleDraft', { body: { dataType: 'SALES', conditions: many } }, 400, 3969)
  })

  it('有待生效的版本时不能改（3965）；另一种数据类型不受影响', async () => {
    await pendingSales()

    await fails('putDownstreamUploadRuleDraft', { body: { dataType: 'SALES', conditions: [] } }, 409, 3965)
    expect((await put('INVENTORY', [])).status).toBe('DRAFT')
  })
})

describe('trialDownstreamUploadRuleDraft', () => {
  it('销售规则：算得出来的样子，带回草稿、增减的条件、回看的窗口和“会不会多出无数据日”', async () => {
    await draftWith()

    const t = await trial('SALES')

    expect(t.added.map((c) => c.text)).toEqual(['排除 大类 为 热轧板卷'])
    expect(t.removed).toEqual([])
    expect(t.conditions).toHaveLength(6)
    expect(t.impact).toMatchObject({ available: true, lookbackDays: 7, from: '2026-11-17', to: '2026-11-23' })
    expect(t.impact.unavailableReason).toBeUndefined()
    expect(t.noData).toMatchObject({ hidden: false, available: true, windowDays: 30, from: '2026-10-25', to: '2026-11-23', salesDays: 0, inventoryDays: 0, bothDays: 0, dueDays: 22 })
    expect((await overview('SALES')).draft?.trialed).toBe(true)
  })

  it('销售规则：新规则把销售数据全拦下时，30 天都没有可报送的销售数据（原型的估算办法）；库存快照还在，两者都没有的是 0 天', async () => {
    await put('SALES', [{ mode: 'INCLUDE', dim: 'CATEGORY', op: 'IN', values: ['COLD_ROLLED'], labels: ['冷轧'] }])

    const t = await trial('SALES')

    expect(t.impact.steel?.every((p) => p.droppedRows === p.uploadedRows)).toBe(true)
    expect(t.noData).toMatchObject({ available: true, salesDays: 30, inventoryDays: 0, bothDays: 0, bothDueDays: 0 })
  })

  it('库存规则：后端现在真实的样子——算不了，原因是 NO_DATA_SOURCE，一个数都不给', async () => {
    await put('INVENTORY', [])

    const t = await trial('INVENTORY')

    expect(t.impact).toEqual({ available: false, unavailableReason: 'NO_DATA_SOURCE', lookbackDays: 7, from: '2026-11-17', to: '2026-11-23' })
    expect(t.noData).toEqual({ hidden: false, available: false, unavailableReason: 'NO_DATA_SOURCE', windowDays: 30, from: '2026-10-25', to: '2026-11-23' })
    /* 算不了也算试算过，可以保存 */
    expect((await overview('INVENTORY')).draft?.trialed).toBe(true)
  })

  it('没有草稿是 3961；有待生效的版本是 3965', async () => {
    await fails('trialDownstreamUploadRuleDraft', { body: { dataType: 'SALES' } }, 404, 3961)
    await pendingSales()
    await fails('trialDownstreamUploadRuleDraft', { body: { dataType: 'SALES' } }, 409, 3965)
  })
})

describe('saveDownstreamUploadRuleDraft', () => {
  it('立即生效：新版本生效，原来的失效、可以回滚，草稿没有了；摘要按条件的增减写，说明另存', async () => {
    await draftWith()
    await trial('SALES')

    const v = await save('SALES', 'NOW', { note: ' 热轧板卷改由分公司上传 ' })

    expect(v).toMatchObject({ versionNo: 7, status: 'ACTIVE', changeSummary: '新增排除“大类 为 热轧板卷”', changeNote: '热轧板卷改由分公司上传', cancellable: false, canRollback: false })
    const o = await overview('SALES')
    expect([o.effective?.versionNo, o.pending, o.draft]).toEqual([7, undefined, undefined])
    expect((await versions('SALES')).slice(0, 2).map((x) => [x.versionNo, x.status, x.canRollback])).toEqual([[7, 'ACTIVE', false], [6, 'RETIRED', true]])
    /* 库存规则的版本号不跟着走（OQ-332） */
    expect((await overview('INVENTORY')).effective?.versionNo).toBe(4)
  })

  it('次日 00:00 生效：成了待生效的版本，可以取消；现在执行的还是原来那一版', async () => {
    const v = await pendingSales()

    expect(v).toMatchObject({ versionNo: 7, status: 'PENDING', effectiveAt: '2026-11-25T00:00:00+08:00', cancellable: true, canRollback: false })
    const o = await overview('SALES')
    expect([o.effective?.versionNo, o.pending?.versionNo, o.draft]).toEqual([6, 7, undefined])
  })

  it('指定时刻生效：照给的时刻；不晚于现在是 3967', async () => {
    await draftWith()
    await trial('SALES')

    await fails('saveDownstreamUploadRuleDraft', { body: { dataType: 'SALES', timing: 'AT', effectiveAt: '2026-11-01T00:00:00+08:00' } }, 400, 3967)
    await fails('saveDownstreamUploadRuleDraft', { body: { dataType: 'SALES', timing: 'AT' } }, 400, 3967)
    const v = await save('SALES', 'AT', { effectiveAt: '2026-12-01T08:00:00+08:00' })

    expect([v.status, v.effectiveAt]).toEqual(['PENDING', '2026-12-01T08:00:00+08:00'])
  })

  it('没有草稿 3961；没有试算、或试算以后又改过 3964；和现在执行的一样 3968；已有待生效的版本 3965', async () => {
    await fails('saveDownstreamUploadRuleDraft', { body: { dataType: 'SALES', timing: 'NOW' } }, 404, 3961)

    await draftWith()
    await fails('saveDownstreamUploadRuleDraft', { body: { dataType: 'SALES', timing: 'NOW' } }, 409, 3964)
    await trial('SALES')
    await draftWith(NO_TRADER)
    await fails('saveDownstreamUploadRuleDraft', { body: { dataType: 'SALES', timing: 'NOW' } }, 409, 3964)

    await put('SALES', await current('SALES'))
    await trial('SALES')
    await fails('saveDownstreamUploadRuleDraft', { body: { dataType: 'SALES', timing: 'NOW' } }, 400, 3968)

    await draftWith()
    await trial('SALES')
    await save('SALES', 'NEXT_DAY')
    await fails('saveDownstreamUploadRuleDraft', { body: { dataType: 'SALES', timing: 'NOW' } }, 409, 3965)
  })
})

describe('listDownstreamUploadRuleVersions', () => {
  it('版本号大的在前，草稿不在里面；一页一页给，没有下一页时不带游标', async () => {
    await draftWith()

    const first = await ok<UploadRuleVersionPage>('listDownstreamUploadRuleVersions', { params: { dataType: 'SALES', pageSize: 4 } })
    const second = await ok<UploadRuleVersionPage>('listDownstreamUploadRuleVersions', { params: { dataType: 'SALES', pageSize: 4, cursor: first.nextCursor } })

    expect(first.items.map((v) => v.versionNo)).toEqual([6, 5, 4, 3])
    expect(first.nextCursor).toBeDefined()
    expect(second.items.map((v) => v.versionNo)).toEqual([2, 1])
    expect(second.nextCursor).toBeUndefined()
    expect((await versions('INVENTORY')).map((v) => v.versionNo)).toEqual([4, 3, 2, 1])
  })

  it('一页的大小超出范围、游标不对是 2003', async () => {
    await fails('listDownstreamUploadRuleVersions', { params: { dataType: 'SALES', pageSize: 500 } }, 400, 2003)
    await fails('listDownstreamUploadRuleVersions', { params: { dataType: 'SALES', cursor: 'x' } }, 400, 2003)
  })
})

describe('getDownstreamUploadRuleVersion', () => {
  it('按标识取一个版本，草稿也取得到；没有是 3960，标识不是数字是 2003', async () => {
    const [newest] = await versions('SALES')
    expect(await ok<UploadRuleVersion>('getDownstreamUploadRuleVersion', { params: { versionId: newest.versionId } })).toEqual(newest)
    const d = await draftWith()
    expect(await ok<UploadRuleVersion>('getDownstreamUploadRuleVersion', { params: { versionId: d.versionId } })).toMatchObject({ status: 'DRAFT', versionId: d.versionId })

    await fails('getDownstreamUploadRuleVersion', { params: { versionId: '7659999999999999999' } }, 404, 3960)
    await fails('getDownstreamUploadRuleVersion', { params: { versionId: 'abc' } }, 400, 2003)
  })
})

describe('cancelDownstreamUploadRuleVersion', () => {
  it('取消待生效的版本：它变回草稿（试算过的），版本历史里没有它了，又可以改', async () => {
    const p = await pendingSales()

    const d = await ok<UploadRuleVersion>('cancelDownstreamUploadRuleVersion', { params: { versionId: p.versionId } })

    expect(d).toMatchObject({ versionId: p.versionId, status: 'DRAFT', trialed: true })
    expect(d.versionNo).toBeUndefined()
    const o = await overview('SALES')
    expect([o.effective?.versionNo, o.pending, o.draft?.versionId]).toEqual([6, undefined, p.versionId])
    expect(o.draftAdded.map((c) => c.text)).toEqual(['排除 大类 为 热轧板卷'])
    expect((await versions('SALES')).map((v) => v.versionNo)).toEqual([6, 5, 4, 3, 2, 1])
    expect((await put('SALES', await current('SALES'))).status).toBe('DRAFT')
  })

  it('生效中的、已失效的不能取消（3962）；没有这个版本是 3960', async () => {
    const [active, retired] = await versions('SALES')
    await fails('cancelDownstreamUploadRuleVersion', { params: { versionId: active.versionId } }, 409, 3962)
    await fails('cancelDownstreamUploadRuleVersion', { params: { versionId: retired.versionId } }, 409, 3962)
    await fails('cancelDownstreamUploadRuleVersion', { params: { versionId: '7659999999999999999' } }, 404, 3960)
  })
})

describe('rollbackDownstreamUploadRuleVersion', () => {
  it('回滚已失效的版本：按它的内容生成草稿、记下回滚自哪一版，要试算、保存才成新版本', async () => {
    const v4 = (await versions('SALES')).find((v) => v.versionNo === 4)!

    const d = await ok<UploadRuleVersion>('rollbackDownstreamUploadRuleVersion', { params: { versionId: v4.versionId } })

    expect(d).toMatchObject({ status: 'DRAFT', trialed: false, rollbackOfVersionNo: 4 })
    expect(d.conditions).toEqual(v4.conditions)
    const o = await overview('SALES')
    expect(o.effective?.versionNo).toBe(6)
    expect(o.draftRemoved.map((c) => c.text)).toEqual(['排除 品牌 为 北辰', '排除 单笔吨位 大于 500 吨'])
    await fails('saveDownstreamUploadRuleDraft', { body: { dataType: 'SALES', timing: 'NOW' } }, 409, 3964)
    await trial('SALES')
    expect(await save('SALES', 'NOW')).toMatchObject({ versionNo: 7, rollbackOfVersionNo: 4, changeSummary: '回滚到 v4：移除排除“品牌 为 北辰”；移除排除“单笔吨位 大于 500 吨”' })
  })

  it('生效中的不能回滚（3962）；有待生效的版本时不能回滚（3965）；没有这个版本是 3960', async () => {
    const [active, retired] = await versions('SALES')
    await fails('rollbackDownstreamUploadRuleVersion', { params: { versionId: active.versionId } }, 409, 3962)
    await fails('rollbackDownstreamUploadRuleVersion', { params: { versionId: '7659999999999999999' } }, 404, 3960)
    await pendingSales()
    await fails('rollbackDownstreamUploadRuleVersion', { params: { versionId: retired.versionId } }, 409, 3965)
  })
})
