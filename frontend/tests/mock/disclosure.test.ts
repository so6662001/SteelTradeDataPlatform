/* 分品类披露粒度的 mock（src/mock/handlers/disclosure.ts）：返回的结构由 conformance.test.ts 按契约核对，这里看规则和后端一样——
 * 品名以下可组合的地区只能是全国（T-M4-24，3980）；整周期分全平台默认值和按品类单独设两层（T-M4-25）：
 * 可以不单独设，单独设的不能比默认值更细（3981），实际执行的是两者里更粗的，默认值改粗以后单独设的记录不动。 */
import { beforeEach, describe, expect, it } from 'vitest'
import type {
  DisclosureGranularityChange,
  DisclosureGranularityItem,
  DisclosureGranularityList,
  DisclosureGranularityValue,
  DisclosureGranularityVersion,
  DisclosureWholePeriod,
  DisclosureWholePeriodImpact,
} from '@/api/sdp-biz-api'
import { mocks } from '@/mock/handlers'
import { resetDisclosureMocks, setMockWholePeriodDefault } from '@/mock/handlers/disclosure'
import { writeMockSession } from '@/mock/session-state'
import { callMock } from '@/mock/transport'

const LIST = 'listDisclosureGranularity'
const VERSIONS = 'listDisclosureGranularityVersions'
const SUBMIT = 'submitDisclosureGranularityChange'
const IMPACT = 'getDisclosureWholePeriodImpact'

interface Reply {
  status: number
  code: number
  message: string
  data: unknown
}

async function call(operationId: string, req: { params?: unknown; body?: unknown } = {}): Promise<Reply> {
  const res = await callMock(mocks, operationId, req)
  const body = res.body as { code: number; message: string; data?: unknown }
  return { status: res.status, code: body.code, message: body.message, data: body.data }
}

async function ok<T>(operationId: string, req: { params?: unknown; body?: unknown } = {}): Promise<T> {
  const res = await call(operationId, req)
  expect([res.status, res.code], JSON.stringify(res)).toEqual([200, 0])
  return res.data as T
}

const list = (): Promise<DisclosureGranularityList> => ok<DisclosureGranularityList>(LIST)
const itemOf = async (code: string): Promise<DisclosureGranularityItem> => {
  const found = (await list()).items.find((i) => i.categoryCode === code)
  if (!found) throw new Error(`列表里没有大类 ${code}`)
  return found
}
const impact = (defaultValue: string): Promise<DisclosureWholePeriodImpact> => ok<DisclosureWholePeriodImpact>(IMPACT, { params: { defaultValue } })

/* 管材的示例配置：地级市、日、规格段、全国、不单独设 */
const pipe = (change: Partial<Record<keyof DisclosureGranularityValue, string | null>> = {}): unknown => ({
  finestRegion: 'CITY',
  finestTime: 'DAY',
  specLevel: 'SPEC_BAND',
  subProductRegion: 'NATIONAL',
  wholePeriod: null,
  ...change,
})

const submit = (code: string, value: unknown, more: Record<string, unknown> = {}): Promise<Reply> =>
  call(SUBMIT, { params: { categoryCode: code }, body: { value, reason: '测试提交', effectiveMode: 'ON_APPROVAL', ...more } })
const AT = { effectiveMode: 'AT_TIME', effectiveAt: '2099-01-01T00:00:00+08:00' }

beforeEach(() => {
  resetDisclosureMocks()
  writeMockSession({ loggedIn: true, portal: 'admin' })
})

describe('披露粒度的 mock：品名以下可组合的地区固定为全国（T-M4-24）', () => {
  it('示例数据里九个大类都是全国，实际执行的也是全国；可选的只有全国一项', async () => {
    const data = await list()
    expect(data.items).toHaveLength(9)
    expect(data.items.map((i) => i.value.subProductRegion)).toEqual(Array(9).fill('NATIONAL'))
    expect(data.items.map((i) => i.effective.subProductRegion)).toEqual(Array(9).fill('NATIONAL'))
    expect(data.options.subProductRegion).toEqual([{ value: 'NATIONAL', label: '全国' }])
    expect(data.items[1].valueLabel).toBe('品名一级：地级市、日；规格层级：规格段；品名以下：全国、整周期跟全平台默认值')
  })

  it('带省、地级市提交的拒绝（3980）并说明原因；复核通过后即生效、指定生效时间都一样；没有留下在途的变更', async () => {
    for (const region of ['PROVINCE', 'CITY']) {
      for (const more of [{}, AT]) {
        const res = await submit('PIPE', pipe({ subProductRegion: region, wholePeriod: 'MONTH' }), more)
        expect([res.status, res.code], region).toEqual([409, 3980])
        expect(res.message).toBe('品名以下的层级只出全国的数，可组合的地区只能选全国，不能配到省、地级市')
      }
    }
    const item = await itemOf('PIPE')
    expect(item.inFlight).toBeUndefined()
    expect(item.canSubmit).toBe(true)
  })
})

describe('披露粒度的 mock：整周期的全平台默认值和按品类单独设（T-M4-25）', () => {
  it('示例数据：默认值是旬，各大类都不单独设，实际执行的是旬', async () => {
    const data = await list()
    expect(data.wholePeriodDefault).toEqual({ paramCode: 'disclosure.wholePeriod', value: 'TEN_DAY', label: '旬' })
    expect(data.options.wholePeriod.map((o) => o.value)).toEqual(['TEN_DAY', 'MONTH', 'QUARTER', 'YEAR'])
    for (const item of data.items) {
      expect(item.value.wholePeriod, item.categoryCode).toBeNull()
      expect(item.effective.wholePeriod, item.categoryCode).toBe('TEN_DAY')
      expect(item.wholePeriodStatus, item.categoryCode).toEqual({ ownSet: false, own: null, defaultValue: 'TEN_DAY', effective: 'TEN_DAY', effectiveLabel: '旬', basis: 'DEFAULT', ownFinerThanDefault: false })
    }
  })

  it('单独设：和默认值一样粗、更粗的收，比默认值更细的拒绝（3981），提示里有现在的默认值', async () => {
    setMockWholePeriodDefault('QUARTER')
    for (const finer of ['TEN_DAY', 'MONTH']) {
      const res = await submit('PIPE', pipe({ wholePeriod: finer }), AT)
      expect([res.status, res.code], finer).toEqual([409, 3981])
      expect(res.message).toBe('单独设的整周期不能比全平台默认值更细：现在的默认值是季，可以不单独设，或者设得和默认值一样、比默认值更粗')
    }
    expect((await submit('PIPE', pipe({ wholePeriod: 'QUARTER' }))).code).toBe(0)
    expect((await submit('SECTION_STEEL', pipe({ wholePeriod: 'YEAR' }))).code).toBe(0)
    /* 不在四档里的写法 */
    expect((await submit('MEDIUM_PLATE', pipe({ wholePeriod: 'WEEK' }))).code).toBe(2821)
    expect((await submit('MEDIUM_PLATE', pipe({ wholePeriod: 'DAY' }))).code).toBe(2821)
  })

  it('不单独设：wholePeriod 给 null 和不给是一回事；和现行的一样是 3532', async () => {
    expect((await submit('PIPE', pipe())).code).toBe(3532)
    const absent = pipe() as Record<string, unknown>
    delete absent.wholePeriod
    expect((await submit('PIPE', absent)).code).toBe(3532)
    /* 换一项来改：在途的变更里整周期还是 null */
    const res = await submit('PIPE', { ...absent, finestRegion: 'PROVINCE' })
    expect(res.code).toBe(0)
    expect((res.data as DisclosureGranularityChange).direction).toBe('TIGHTEN')
    const item = await itemOf('PIPE')
    expect(item.inFlight?.value.wholePeriod).toBeNull()
    expect(item.inFlight?.valueLabel).toBe('品名一级：省、日；规格层级：规格段；品名以下：全国、整周期跟全平台默认值')
  })

  it('方向按实际执行的值算：单独设得更粗是收紧；默认值是季时单独设季，实际执行的没有变，也是收紧', async () => {
    const tighter = await submit('PIPE', pipe({ wholePeriod: 'MONTH' }))
    expect((tighter.data as DisclosureGranularityChange).direction).toBe('TIGHTEN')
    setMockWholePeriodDefault('QUARTER')
    const same = await submit('SECTION_STEEL', pipe({ wholePeriod: 'QUARTER' }))
    expect((same.data as DisclosureGranularityChange).direction).toBe('TIGHTEN')
  })

  it('放宽的至少提前 7 天、不能关闭提前公告（2532）；关闭要填原因（2533）', async () => {
    /* 不锈钢：省、旬、品名。最细地区放到地级市是放宽 */
    const looser = { finestRegion: 'CITY', finestTime: 'TEN_DAY', specLevel: 'PRODUCT', subProductRegion: 'NATIONAL', wholePeriod: null }
    expect((await submit('STAINLESS_STEEL', looser, { ...AT, announceOff: true, announceOffReason: '想马上生效' })).code).toBe(2532)
    expect((await submit('STAINLESS_STEEL', looser, { ...AT, announceDays: 3 })).code).toBe(2532)
    expect((await submit('PIPE', pipe({ wholePeriod: 'MONTH' }), { announceOff: true })).code).toBe(2533)
    const off = await submit('PIPE', pipe({ wholePeriod: 'MONTH' }), { announceOff: true, announceOffReason: '按监管要求尽快收紧' })
    expect(off.data).toMatchObject({ direction: 'TIGHTEN', announceDays: 0 })
    const loosen = await submit('STAINLESS_STEEL', looser, AT)
    expect(loosen.data).toMatchObject({ direction: 'LOOSEN', announceDays: 7 })
  })

  it('实际执行的是默认值和单独设的值里更粗的；品名一级的最细时间粒度比它们都粗的按它', async () => {
    setMockWholePeriodDefault('MONTH')
    const data = await list()
    expect(data.wholePeriodDefault).toEqual({ paramCode: 'disclosure.wholePeriod', value: 'MONTH', label: '月' })
    expect(data.items.map((i) => i.effective.wholePeriod)).toEqual(Array(9).fill('MONTH'))
    expect(data.items.map((i) => i.wholePeriodStatus.basis)).toEqual(Array(9).fill('DEFAULT'))
    /* 单独设的记录、版本号都没有动 */
    expect(data.items.map((i) => i.value.wholePeriod)).toEqual(Array(9).fill(null))
    expect(data.revision).toBe(0)
    const versions = await ok<DisclosureGranularityVersion[]>(VERSIONS, { params: { categoryCode: 'PIPE' } })
    expect(versions).toHaveLength(1)
    expect(versions[0].value.wholePeriod).toBeNull()
  })

  it('单独设的比品名一级的最细时间粒度更细的拒绝（2822）', async () => {
    const res = await submit('SPECIAL_STEEL', { finestRegion: 'PROVINCE', finestTime: 'MONTH', specLevel: 'MATERIAL', subProductRegion: 'NATIONAL', wholePeriod: 'TEN_DAY' })
    expect([res.status, res.code]).toEqual([400, 2822])
    expect(res.message).toBe('单独设的整周期不能比品名一级的最细时间粒度更细')
  })
})

describe('披露粒度的 mock：默认值改成另一档的影响说明', () => {
  it('改粗：没有单独设的大类都跟着变；和现在一样的谁都不变；只算不写', async () => {
    const month = await impact('MONTH')
    expect(month).toMatchObject({ currentDefault: 'TEN_DAY', currentDefaultLabel: '旬', newDefault: 'MONTH', newDefaultLabel: '月', direction: 'TIGHTEN', changedCount: 9, overriddenCount: 0 })
    expect(month.items).toHaveLength(9)
    expect(month.items[4]).toEqual({ categoryCode: 'PIPE', categoryName: '管材', categoryEnabled: true, ownSet: false, own: null, effectiveBefore: 'TEN_DAY', effectiveAfter: 'MONTH', changed: true, overridden: false })

    const same = await impact('TEN_DAY')
    expect(same).toMatchObject({ direction: null, changedCount: 0, overriddenCount: 0 })

    /* 查完默认值没有变 */
    expect((await list()).wholePeriodDefault.value).toBe('TEN_DAY')
  })

  it('改细是放宽；不是旬、月、季、年的拒绝（2821）；没有登录是 1101', async () => {
    setMockWholePeriodDefault('QUARTER')
    const back = await impact('TEN_DAY')
    expect(back).toMatchObject({ currentDefault: 'QUARTER', direction: 'LOOSEN', changedCount: 9 })
    expect(back.items.every((i) => i.effectiveBefore === 'QUARTER' && i.effectiveAfter === 'TEN_DAY')).toBe(true)

    for (const bad of ['DAY', 'WEEK', 'month'] as unknown as DisclosureWholePeriod[]) {
      expect((await call(IMPACT, { params: { defaultValue: bad } })).code, String(bad)).toBe(2821)
    }
    writeMockSession({ loggedIn: false })
    expect((await call(IMPACT, { params: { defaultValue: 'MONTH' } })).code).toBe(1101)
  })
})
