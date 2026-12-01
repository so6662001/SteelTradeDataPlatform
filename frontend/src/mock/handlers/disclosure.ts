/* 分品类披露粒度的 mock（T-M4-03）。
 * 示例数据取自原型 mock.js 的 M.categories 和 M.nonSteel（各大类的标准化深度、最细地区、最细时间；后端的起步值也是九个大类）和 M.DIM_OPT.d2Combo
 * （品名以下层级可组合的最细地区和时间，其中的时间就是“品名以下查询的整周期”），和原型“防反推参数”页
 * （docs/prototype/admin/privacy-params.html）的“分品类披露粒度”表是同一份。
 * 和原型不一样的地方：
 * - 大类编码是后端品类树里的编码，原型没有编码，按名称一一对应（CATEGORY_CODE）；
 * - 原型那张表是只读的，这里和后端一样可以提交变更：进入待复核，由另一个人复核。mock 里只有一个运营身份，
 *   自己提交的自己复核不了，所以提交以后这个大类一直带着一条在途的变更；
 * - 规则以后端为准：整周期只能是旬、月、季、年；品名以下不能比品名一级更细；规格层级不能超出标准化深度。 */
import type {
  DisclosureGranularityInFlight,
  DisclosureGranularityItem,
  DisclosureGranularityOption,
  DisclosureGranularityValue,
  DisclosureGranularityVersion,
  DisclosureRegionGrain,
  DisclosureSpecLevel,
  DisclosureTimeGrain,
  DisclosureWholePeriod,
  ParamChangeDirection,
} from '@/api/sdp-biz-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'
import { readMockSession, writeMockSession } from '../session-state'

interface ProtoCategory {
  name: string
  depth: 'L2' | 'L3' | 'L4'
  geo: string
  time: string
}

interface ProtoCombo {
  geo: string
  time: string
}

/* 原型的大类名称对应的后端大类编码 */
const CATEGORY_CODE: Record<string, string> = {
  建筑钢材: 'CONSTRUCTION_STEEL',
  热轧板卷: 'HOT_ROLLED_COIL',
  中厚板: 'MEDIUM_PLATE',
  冷轧及涂镀: 'COLD_ROLLED_COATED',
  管材: 'PIPE',
  型钢: 'SECTION_STEEL',
  优特钢: 'SPECIAL_STEEL',
  不锈钢: 'STAINLESS_STEEL',
  配套辅材: 'AUX_MATERIAL',
}

const REGION: Record<string, DisclosureRegionGrain> = { 市: 'CITY', 省: 'PROVINCE' }
const TIME: Record<string, DisclosureTimeGrain> = { 日: 'DAY', 周: 'WEEK', 旬: 'TEN_DAY', 月: 'MONTH' }
const WHOLE: Record<string, DisclosureWholePeriod> = { 旬: 'TEN_DAY', 月: 'MONTH', 季: 'QUARTER', 年: 'YEAR' }
const SPEC: Record<ProtoCategory['depth'], DisclosureSpecLevel> = { L2: 'PRODUCT', L3: 'MATERIAL', L4: 'SPEC_BAND' }
const DEPTH_NAME: Record<number, string> = { 2: '品名', 3: '材质', 4: '规格段', 5: '单规格' }

const REGION_LABEL: Record<DisclosureRegionGrain, string> = { CITY: '地级市', PROVINCE: '省' }
const TIME_LABEL: Record<DisclosureTimeGrain, string> = { DAY: '日', WEEK: '周', TEN_DAY: '旬', MONTH: '月' }
const SPEC_LABEL: Record<DisclosureSpecLevel, string> = { PRODUCT: '品名', MATERIAL: '材质', SPEC_BAND: '规格段' }
const WHOLE_LABEL: Record<DisclosureWholePeriod, string> = { TEN_DAY: '旬', MONTH: '月', QUARTER: '季', YEAR: '年' }

/* 从细到粗 */
const REGION_ORDER: DisclosureRegionGrain[] = ['CITY', 'PROVINCE']
const TIME_ORDER: DisclosureTimeGrain[] = ['DAY', 'WEEK', 'TEN_DAY', 'MONTH']
const SPEC_ORDER: DisclosureSpecLevel[] = ['SPEC_BAND', 'MATERIAL', 'PRODUCT']
const WHOLE_ORDER: DisclosureWholePeriod[] = ['TEN_DAY', 'MONTH', 'QUARTER', 'YEAR']
/* 时间粒度和整周期放在一条尺子上比粗细：一段有多少天 */
const DAYS: Record<DisclosureTimeGrain | DisclosureWholePeriod, number> = { DAY: 1, WEEK: 7, TEN_DAY: 10, MONTH: 30, QUARTER: 90, YEAR: 365 }
const SPEC_DEPTH: Record<DisclosureSpecLevel, number> = { PRODUCT: 2, MATERIAL: 3, SPEC_BAND: 4 }

const LOOSEN_ANNOUNCE_MIN_DAYS = 7

interface MockCategory {
  code: string
  name: string
  depth: number
  value: DisclosureGranularityValue
  versions: DisclosureGranularityVersion[]
  inFlight?: DisclosureGranularityInFlight
}

interface MockState {
  categories: MockCategory[]
  seq: number
}

let state: MockState | null = null

function mapped<T>(table: Record<string, T>, key: string, what: string): T {
  const value = table[key]
  if (value === undefined) throw new Error(`原型里的${what}“${key}”这里不认识，照原型补上对应关系`)
  return value
}

function load(): MockState {
  if (state) return state
  const combo = proto<{ def: ProtoCombo; byCat: Record<string, ProtoCombo> }>('M.DIM_OPT.d2Combo')
  const categories = [...proto<ProtoCategory[]>('M.categories'), ...proto<ProtoCategory[]>('M.nonSteel')].map((c): MockCategory => {
    const sub = combo.byCat[c.name] ?? combo.def
    const value: DisclosureGranularityValue = {
      finestRegion: mapped(REGION, c.geo, '地区粒度'),
      finestTime: mapped(TIME, c.time, '时间粒度'),
      specLevel: SPEC[c.depth],
      subProductRegion: mapped(REGION, sub.geo, '地区粒度'),
      wholePeriod: mapped(WHOLE, sub.time, '整周期'),
    }
    return {
      code: mapped(CATEGORY_CODE, c.name, '大类'),
      name: c.name,
      depth: SPEC_DEPTH[SPEC[c.depth]],
      value,
      versions: [{ versionNo: 0, value, valueLabel: labelOf(value), initial: true }],
    }
  })
  state = { categories, seq: 0 }
  return state
}

/** 测试和示例请求用：回到原型的初始数据 */
export function resetDisclosureMocks(): void {
  state = null
}

function labelOf(v: DisclosureGranularityValue): string {
  return `品名一级：${REGION_LABEL[v.finestRegion]}、${TIME_LABEL[v.finestTime]}；规格层级：${SPEC_LABEL[v.specLevel]}；`
    + `品名以下：${REGION_LABEL[v.subProductRegion]}、整${WHOLE_LABEL[v.wholePeriod]}`
}

function requireAdmin(): MockState {
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, '未登录或登录已失效，请重新登录')
  if (s.portal !== 'admin') throw mockError(1102, '没有权限执行这个操作')
  return load()
}

function categoryOf(st: MockState, code: string): MockCategory {
  const c = st.categories.find((x) => x.code === code)
  if (!c) throw mockError(3820, '没有这个大类', 404)
  return c
}

function toItem(c: MockCategory): DisclosureGranularityItem {
  const current = c.versions[0]
  const item: DisclosureGranularityItem = {
    categoryCode: c.code,
    categoryName: c.name,
    categoryEnabled: true,
    depth: c.depth,
    depthName: DEPTH_NAME[c.depth],
    value: c.value,
    valueLabel: labelOf(c.value),
    /* 原型里全平台的最细粒度是地级市和日，不比哪个大类粗，实际起作用的就是大类自己的配置 */
    effective: c.value,
    specBandDrillOpen: c.value.specLevel === 'SPEC_BAND' && c.depth >= 4,
    versionNo: current.versionNo,
    initial: current.initial,
    canSubmit: !c.inFlight,
  }
  if (current.effectiveFrom) item.effectiveFrom = current.effectiveFrom
  if (c.inFlight) item.inFlight = c.inFlight
  return item
}

function options<T extends string>(order: T[], labels: Record<T, string>): DisclosureGranularityOption[] {
  return order.map((value) => ({ value, label: labels[value] }))
}

function directionOf(before: DisclosureGranularityValue, after: DisclosureGranularityValue): ParamChangeDirection {
  const steps = [
    REGION_ORDER.indexOf(after.finestRegion) - REGION_ORDER.indexOf(before.finestRegion),
    DAYS[after.finestTime] - DAYS[before.finestTime],
    SPEC_ORDER.indexOf(after.specLevel) - SPEC_ORDER.indexOf(before.specLevel),
    REGION_ORDER.indexOf(after.subProductRegion) - REGION_ORDER.indexOf(before.subProductRegion),
    DAYS[after.wholePeriod] - DAYS[before.wholePeriod],
  ]
  return steps.some((s) => s < 0) ? 'LOOSEN' : 'TIGHTEN'
}

const now = (): string => `${proto<string>('M.DATA_DATE')}T09:00:00+08:00`

const asAdmin = (): void => {
  resetDisclosureMocks()
  writeMockSession({ loggedIn: true, portal: 'admin' })
}

const TIGHTER_HOT_ROLLED: DisclosureGranularityValue = {
  finestRegion: 'CITY',
  finestTime: 'DAY',
  specLevel: 'SPEC_BAND',
  subProductRegion: 'PROVINCE',
  wholePeriod: 'MONTH',
}

export function disclosureMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('listDisclosureGranularity', {
    handler() {
      const st = requireAdmin()
      const items = st.categories.map(toItem)
      return {
        items,
        options: {
          finestRegion: options(REGION_ORDER, REGION_LABEL),
          finestTime: options(TIME_ORDER, TIME_LABEL),
          specLevel: options(SPEC_ORDER, SPEC_LABEL),
          subProductRegion: options(REGION_ORDER, REGION_LABEL),
          wholePeriod: options(WHOLE_ORDER, WHOLE_LABEL),
        },
        globalFinestRegion: 'CITY',
        globalFinestTime: 'DAY',
        loosenAnnounceMinDays: LOOSEN_ANNOUNCE_MIN_DAYS,
        revision: items.reduce((sum, i) => sum + i.versionNo, 0),
      }
    },
    examples: [
      { name: '运营人员看各大类的披露粒度', before: asAdmin },
      { name: '没有登录', before: () => writeMockSession({ loggedIn: false }), error: 1101 },
      { name: '不是运营后台的人', before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })

  mocks.define('listDisclosureGranularityVersions', {
    handler({ params }) {
      return categoryOf(requireAdmin(), params.categoryCode).versions
    },
    examples: [
      { name: '热轧板卷的历史版本', params: { categoryCode: 'HOT_ROLLED_COIL' }, before: asAdmin },
      { name: '没有这个大类', params: { categoryCode: 'NO_SUCH_CATEGORY' }, before: asAdmin, error: 3820 },
    ],
  })

  mocks.define('getDisclosureGranularityAt', {
    handler({ params }) {
      const c = categoryOf(requireAdmin(), params.categoryCode)
      const at = Date.parse(params.time)
      if (Number.isNaN(at)) throw mockError(2003, '时刻的写法不对')
      if (at > Date.parse(now())) throw mockError(2823, '只能查现在和以前的时刻')
      const version = c.versions.find((v) => !v.effectiveFrom || Date.parse(v.effectiveFrom) <= at) ?? c.versions[c.versions.length - 1]
      return { categoryCode: c.code, time: params.time, version }
    },
    examples: [
      { name: '热轧板卷在某个时刻生效的版本', params: { categoryCode: 'HOT_ROLLED_COIL', time: '2026-01-01T00:00:00+08:00' }, before: asAdmin },
      { name: '查的时刻晚于现在', params: { categoryCode: 'HOT_ROLLED_COIL', time: '2099-01-01T00:00:00+08:00' }, before: asAdmin, error: 2823 },
    ],
  })

  mocks.define('submitDisclosureGranularityChange', {
    handler({ params, body }) {
      const st = requireAdmin()
      const c = categoryOf(st, params.categoryCode)
      const v = body.value
      if (!body.reason?.trim()) throw mockError(2002, '请填写变更原因')
      if (!WHOLE_ORDER.includes(v.wholePeriod)) throw mockError(2821, '整周期只能是旬、月、季、年，不能配到日，也不提供周')
      if (REGION_ORDER.indexOf(v.subProductRegion) < REGION_ORDER.indexOf(v.finestRegion) || DAYS[v.wholePeriod] < DAYS[v.finestTime]) {
        throw mockError(2822, '品名以下可组合的地区和时间不能比品名一级的更细')
      }
      if (SPEC_DEPTH[v.specLevel] > c.depth) throw mockError(3822, '规格层级不能超出这个大类的标准化深度', 409)
      if (c.inFlight) throw mockError(3531, '这个大类已有一条在途的变更，请先处理完再提交新的', 409)
      if (labelOf(v) === labelOf(c.value)) throw mockError(3532, '新的配置和现行的配置相同', 409)
      if (body.effectiveMode === 'AT_TIME' && !body.effectiveAt) throw mockError(2531, '请填写生效时间')
      const direction = directionOf(c.value, v)
      const announceDays = body.announceDays ?? (direction === 'LOOSEN' ? LOOSEN_ANNOUNCE_MIN_DAYS : 0)
      if (direction === 'LOOSEN' && announceDays < LOOSEN_ANNOUNCE_MIN_DAYS) throw mockError(2532, '放宽披露的变更至少提前 7 天公告')
      st.seq += 1
      const changeId = String(7420000000000000000n + BigInt(st.seq))
      const changeNo = `DSG-${now().slice(0, 10).replaceAll('-', '')}-${String(st.seq).padStart(2, '0')}`
      c.inFlight = { changeId, changeNo, status: 'IN_REVIEW', direction, value: v, valueLabel: labelOf(v), submittedByMe: true }
      if (body.effectiveAt) c.inFlight.effectiveAt = body.effectiveAt
      return body.effectiveAt
        ? { changeId, changeNo, status: 'IN_REVIEW', direction, effectiveAt: body.effectiveAt, announceDays }
        : { changeId, changeNo, status: 'IN_REVIEW', direction, announceDays }
    },
    examples: [
      {
        name: '把热轧板卷的整周期从旬收紧到月',
        params: { categoryCode: 'HOT_ROLLED_COIL' },
        body: { value: TIGHTER_HOT_ROLLED, reason: '近 30 日屏蔽率偏高，先收紧', effectiveMode: 'ON_APPROVAL' },
        before: asAdmin,
      },
      {
        name: '规格层级超出标准化深度',
        params: { categoryCode: 'STAINLESS_STEEL' },
        body: {
          value: { finestRegion: 'PROVINCE', finestTime: 'TEN_DAY', specLevel: 'SPEC_BAND', subProductRegion: 'PROVINCE', wholePeriod: 'MONTH' },
          reason: '想开放到规格段',
          effectiveMode: 'ON_APPROVAL',
        },
        before: asAdmin,
        error: 3822,
      },
      {
        name: '品名以下比品名一级更细',
        params: { categoryCode: 'SPECIAL_STEEL' },
        body: {
          value: { finestRegion: 'PROVINCE', finestTime: 'TEN_DAY', specLevel: 'MATERIAL', subProductRegion: 'CITY', wholePeriod: 'MONTH' },
          reason: '想把品名以下开放到地级市',
          effectiveMode: 'ON_APPROVAL',
        },
        before: asAdmin,
        error: 2822,
      },
      {
        name: '没有这个大类',
        params: { categoryCode: 'NO_SUCH_CATEGORY' },
        body: { value: TIGHTER_HOT_ROLLED, reason: '试一下', effectiveMode: 'ON_APPROVAL' },
        before: asAdmin,
        error: 3820,
      },
    ],
  })
}
