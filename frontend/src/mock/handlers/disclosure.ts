/* 分品类披露粒度的 mock（T-M4-03；T-M4-24、T-M4-25 加了两条规则）。
 * 示例数据取自原型 mock.js 的 M.categories 和 M.nonSteel（各大类的标准化深度、最细地区、最细时间；后端的起步值也是九个大类）和 M.DIM_OPT.d2Combo
 * （其中的时间就是“品名以下查询的整周期”；地区那一项按原型的说明暂时用不上，品名以下只到全国），和原型“防反推参数”页
 * （docs/prototype/admin/privacy-params.html）的“分品类披露粒度”表是同一份。
 * 和原型不一样的地方：
 * - 大类编码是后端品类树里的编码，原型没有编码，按名称一一对应（CATEGORY_CODE）；
 * - 原型那张表是只读的，这里和后端一样可以提交变更：进入待复核，由另一个人复核。mock 里只有一个运营身份，
 *   自己提交的自己复核不了，所以提交以后这个大类一直带着一条在途的变更；
 * - 规则以后端为准：品名以下可组合的地区只能是全国（带省、地级市的 3980，需求 21.21）；整周期分两层（需求 21.23）：
 *   全平台默认值取 d2Combo.def 的时间（旬），各大类可以不单独设（wholePeriod 是 null，跟默认值）或者单独设成旬、月、季、年，
 *   单独设的不能比默认值更细（3981）、不能比品名一级的最细时间粒度更细（2822）；实际执行的是默认值和单独设的值里更粗的。
 *   原型里各大类的整周期和默认值一样（都是旬），所以示例数据里都不单独设；d2Combo.byCat 里哪个大类写得比默认值粗，就是单独设；
 * - 默认值改粗的变更生效时，已单独设、比新默认值更细的大类，单独设的值随着改成新默认值、仍算单独设，多一个版本（followUp）；
 *   以后默认值再改细，它们不跟着变细（业务方 2026-12-03 确认）。受影响的大类在提交时算出来存进变更单（ParamChange.impact）；
 * - 全平台默认值是参数中心的平台参数 disclosure.wholePeriod，改它走参数中心。参数中心的 mock（params.ts）提交这个参数的变更时
 *   用这里的 mockWholePeriodImpact 算受影响的大类，生效时调这里的 setMockWholePeriodDefault；这里的默认值是这个文件自己的一份，
 *   测试也可以直接用 setMockWholePeriodDefault 改（这样改的参数中心的 mock 不知道）。
 *   列表里默认值在途的变更（wholePeriodDefault.inFlight）这里不返回，要看在途的变更查参数中心的 mock；
 * - mock 里只有一个运营身份，大类自己的变更复核不了、生效不了，测试用 setMockOwnWholePeriod 直接让一个大类单独设；
 * - 公告的规则只照了一部分：放宽的至少提前 7 天、不能关闭（2532），关闭要填原因（2533）。
 *   后端还有“收紧的不关闭公告就默认提前 7 天、所以不能复核通过后即生效（2531）”，这里没有照：
 *   全品类主数据工作台的弹窗现在还是按老办法提交收紧的变更，照了它就提交不了，要等页面跟上（见任务报告）。 */
import type {
  DisclosureGranularityEffective,
  DisclosureGranularityInFlight,
  DisclosureGranularityItem,
  DisclosureGranularityOption,
  DisclosureGranularityValue,
  DisclosureGranularityVersion,
  DisclosureRegionGrain,
  DisclosureSpecLevel,
  DisclosureSubProductRegion,
  DisclosureTimeGrain,
  DisclosureWholePeriod,
  DisclosureWholePeriodBasis,
  DisclosureWholePeriodImpactItem,
  DisclosureWholePeriodStatus,
  ParamChangeDirection,
  ParamChangeImpact,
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
/* 省、地级市只为了认得 2026-12 以前的历史版本；能选、能提交的只有全国 */
const SUB_REGION_LABEL: Record<DisclosureSubProductRegion, string> = { NATIONAL: '全国', PROVINCE: '省', CITY: '地级市' }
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
/* 整周期的全平台默认值在参数中心里的参数编码 */
const WHOLE_PERIOD_PARAM = 'disclosure.wholePeriod'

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
  /* 整周期的全平台默认值 */
  wholeDefault: DisclosureWholePeriod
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
  const wholeDefault = mapped(WHOLE, combo.def.time, '整周期')
  const categories = [...proto<ProtoCategory[]>('M.categories'), ...proto<ProtoCategory[]>('M.nonSteel')].map((c): MockCategory => {
    const own = mapped(WHOLE, (combo.byCat[c.name] ?? combo.def).time, '整周期')
    const value: DisclosureGranularityValue = {
      finestRegion: mapped(REGION, c.geo, '地区粒度'),
      finestTime: mapped(TIME, c.time, '时间粒度'),
      specLevel: SPEC[c.depth],
      /* 原型 d2Combo 里的地区（省、市）按它自己的说明暂时用不上：品名以下只到全国 */
      subProductRegion: 'NATIONAL',
      /* 和默认值一样的不单独设；比默认值粗的是单独设。单独设的不能比默认值细，原型要是那样写了按不单独设 */
      wholePeriod: DAYS[own] > DAYS[wholeDefault] ? own : null,
    }
    return {
      code: mapped(CATEGORY_CODE, c.name, '大类'),
      name: c.name,
      depth: SPEC_DEPTH[SPEC[c.depth]],
      value,
      versions: [{ versionNo: 0, value, valueLabel: labelOf(value), initial: true }],
    }
  })
  state = { categories, wholeDefault, seq: 0 }
  return state
}

/** 测试和示例请求用：回到原型的初始数据 */
export function resetDisclosureMocks(): void {
  state = null
}

/* 已单独设、比这个默认值更细的大类，按大类编码的先后（后端按编码查） */
function finerThan(st: MockState, next: DisclosureWholePeriod): MockCategory[] {
  return st.categories
    .filter((c) => c.value.wholePeriod != null && DAYS[c.value.wholePeriod] < DAYS[next])
    .sort((a, b) => (a.code < b.code ? -1 : a.code > b.code ? 1 : 0))
}

/* 给一个大类加一个新版本，成为现行的 */
function pushVersion(c: MockCategory, value: DisclosureGranularityValue, more: Partial<DisclosureGranularityVersion>): void {
  c.value = value
  c.versions.unshift({ versionNo: c.versions[0].versionNo + 1, value, valueLabel: labelOf(value), initial: false, effectiveFrom: now(), ...more })
}

/**
 * 整周期的全平台默认值改成另一档的那条变更生效了（参数中心的 mock 在变更生效时调；测试和示例请求也直接用）。
 * 改粗时，已单独设、比新默认值更细的大类单独设的值随着改成新默认值、仍算单独设，各多一个版本，
 * 版本上记着带它变粗的那条变更；改细时各大类单独设的值都不动。返回随着变粗的大类的编码。
 */
export function setMockWholePeriodDefault(value: DisclosureWholePeriod, by?: { changeId: string; changeNo: string }): string[] {
  const st = load()
  const coarsened = finerThan(st, value)
  coarsened.forEach((c) => pushVersion(c, { ...c.value, wholePeriod: value }, { followUp: true, ...by }))
  st.wholeDefault = value
  return coarsened.map((c) => c.code)
}

/** 测试和示例请求用：让一个大类单独设整周期（真的环境里是这个大类的一条变更复核通过、生效了；mock 里只有一个人，复核不了） */
export function setMockOwnWholePeriod(categoryCode: string, own: DisclosureWholePeriod | null): void {
  const c = categoryOf(load(), categoryCode)
  pushVersion(c, { ...c.value, wholePeriod: own }, {})
}

/**
 * 默认值改成 next 的变更单上要带的“受影响的大类”：已单独设、比新默认值更细的，各自从哪一档变到哪一档。
 * 没有受影响的是空清单。参数中心的 mock 提交 disclosure.wholePeriod 的变更时用。
 */
export function mockWholePeriodImpact(next: DisclosureWholePeriod): ParamChangeImpact {
  return {
    items: finerThan(load(), next).map((c) => {
      const own = c.value.wholePeriod as DisclosureWholePeriod
      return { objectKey: c.code, objectName: c.name, from: own, fromLabel: WHOLE_LABEL[own], to: next, toLabel: WHOLE_LABEL[next] }
    }),
  }
}

function labelOf(v: DisclosureGranularityValue): string {
  return `品名一级：${REGION_LABEL[v.finestRegion]}、${TIME_LABEL[v.finestTime]}；规格层级：${SPEC_LABEL[v.specLevel]}；`
    + `品名以下：${SUB_REGION_LABEL[v.subProductRegion]}、${v.wholePeriod ? `整${WHOLE_LABEL[v.wholePeriod]}` : '整周期跟全平台默认值'}`
}

const coarser = (a: DisclosureWholePeriod, b: DisclosureWholePeriod): DisclosureWholePeriod => (DAYS[b] > DAYS[a] ? b : a)

/* 不比这个时间粒度细的整周期里最细的那个：日、周、旬对应旬，月对应月 */
const atLeast = (time: DisclosureTimeGrain): DisclosureWholePeriod => WHOLE_ORDER.find((w) => DAYS[w] >= DAYS[time]) ?? 'YEAR'

/* 默认值和单独设的值里更粗的；没有单独设就是默认值 */
function byDefaultAndOwn(v: DisclosureGranularityValue, wholeDefault: DisclosureWholePeriod): DisclosureWholePeriod {
  return v.wholePeriod ? coarser(wholeDefault, v.wholePeriod) : wholeDefault
}

/* 实际执行的整周期：全平台默认值、单独设的值、不比品名一级的最细时间粒度细的最细整周期，三者里最粗的 */
function executedWhole(v: DisclosureGranularityValue, wholeDefault: DisclosureWholePeriod): DisclosureWholePeriod {
  return coarser(byDefaultAndOwn(v, wholeDefault), atLeast(v.finestTime))
}

/* 实际执行的披露粒度。原型里全平台的最细粒度是地级市和日，不比哪个大类粗，前三项就是大类自己的配置；
 * 品名以下可组合的地区不管配置里写的是什么都是全国 */
function effectiveOf(v: DisclosureGranularityValue, wholeDefault: DisclosureWholePeriod): DisclosureGranularityEffective {
  return { finestRegion: v.finestRegion, finestTime: v.finestTime, specLevel: v.specLevel, subProductRegion: 'NATIONAL', wholePeriod: executedWhole(v, wholeDefault) }
}

function wholeStatusOf(v: DisclosureGranularityValue, wholeDefault: DisclosureWholePeriod): DisclosureWholePeriodStatus {
  const own = v.wholePeriod ?? null
  const effective = executedWhole(v, wholeDefault)
  const finer = own !== null && DAYS[own] < DAYS[wholeDefault]
  let basis: DisclosureWholePeriodBasis = own === null ? 'DEFAULT' : finer ? 'DEFAULT_OVER_OWN' : 'OWN'
  if (effective !== byDefaultAndOwn(v, wholeDefault)) basis = 'FINEST_TIME'
  return { ownSet: own !== null, own, defaultValue: wholeDefault, effective, effectiveLabel: WHOLE_LABEL[effective], basis, ownFinerThanDefault: finer }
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

function toItem(c: MockCategory, wholeDefault: DisclosureWholePeriod): DisclosureGranularityItem {
  const current = c.versions[0]
  const item: DisclosureGranularityItem = {
    categoryCode: c.code,
    categoryName: c.name,
    categoryEnabled: true,
    depth: c.depth,
    depthName: DEPTH_NAME[c.depth],
    value: c.value,
    valueLabel: labelOf(c.value),
    effective: effectiveOf(c.value, wholeDefault),
    wholePeriodStatus: wholeStatusOf(c.value, wholeDefault),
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

/* 整周期比的是实际执行的值：从单独设改回不单独设、实际执行的变细了，也算放宽。
 * 品名以下可组合的地区不参与比较（能提交的只有全国，实际执行的永远是全国） */
function directionOf(before: DisclosureGranularityValue, after: DisclosureGranularityValue, wholeDefault: DisclosureWholePeriod): ParamChangeDirection {
  const steps = [
    REGION_ORDER.indexOf(after.finestRegion) - REGION_ORDER.indexOf(before.finestRegion),
    DAYS[after.finestTime] - DAYS[before.finestTime],
    SPEC_ORDER.indexOf(after.specLevel) - SPEC_ORDER.indexOf(before.specLevel),
    DAYS[executedWhole(after, wholeDefault)] - DAYS[executedWhole(before, wholeDefault)],
  ]
  return steps.some((s) => s < 0) ? 'LOOSEN' : 'TIGHTEN'
}

const now = (): string => `${proto<string>('M.DATA_DATE')}T09:00:00+08:00`

const asAdmin = (): void => {
  resetDisclosureMocks()
  writeMockSession({ loggedIn: true, portal: 'admin' })
}

/* 热轧板卷原来不单独设（跟默认值旬），单独设成月：实际执行的从旬变成月，是收紧 */
const TIGHTER_HOT_ROLLED: DisclosureGranularityValue = {
  finestRegion: 'CITY',
  finestTime: 'DAY',
  specLevel: 'SPEC_BAND',
  subProductRegion: 'NATIONAL',
  wholePeriod: 'MONTH',
}

/* 管材单独设月，然后默认值改粗到季的变更生效：管材随着变成单独设季 */
const pipeOwnMonthThenQuarter = (): void => {
  asAdmin()
  setMockOwnWholePeriod('PIPE', 'MONTH')
  setMockWholePeriodDefault('QUARTER', { changeId: '7410000000000000901', changeNo: 'CHG-20261203-01' })
}

export function disclosureMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('listDisclosureGranularity', {
    handler() {
      const st = requireAdmin()
      const items = st.categories.map((c) => toItem(c, st.wholeDefault))
      return {
        items,
        options: {
          finestRegion: options(REGION_ORDER, REGION_LABEL),
          finestTime: options(TIME_ORDER, TIME_LABEL),
          specLevel: options(SPEC_ORDER, SPEC_LABEL),
          /* 只有全国一个选项 */
          subProductRegion: options<DisclosureSubProductRegion>(['NATIONAL'], SUB_REGION_LABEL),
          wholePeriod: options(WHOLE_ORDER, WHOLE_LABEL),
        },
        globalFinestRegion: 'CITY',
        globalFinestTime: 'DAY',
        wholePeriodDefault: { paramCode: WHOLE_PERIOD_PARAM, value: st.wholeDefault, label: WHOLE_LABEL[st.wholeDefault] },
        loosenAnnounceMinDays: LOOSEN_ANNOUNCE_MIN_DAYS,
        revision: items.reduce((sum, i) => sum + i.versionNo, 0),
      }
    },
    examples: [
      { name: '运营人员看各大类的披露粒度：品名以下只到全国，整周期都不单独设、按默认值旬执行', before: asAdmin },
      {
        name: '全平台默认值改粗到季以后：各大类按季执行',
        before: () => {
          asAdmin()
          setMockWholePeriodDefault('QUARTER')
        },
      },
      { name: '管材单独设月，默认值改粗到季以后：管材随着变成单独设季', before: pipeOwnMonthThenQuarter },
      { name: '没有登录', before: () => writeMockSession({ loggedIn: false }), error: 1101 },
      { name: '不是运营后台的人', before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })

  mocks.define('getDisclosureWholePeriodImpact', {
    handler({ params }) {
      const st = requireAdmin()
      const next = params.defaultValue
      if (!WHOLE_ORDER.includes(next)) throw mockError(2821, '整周期只能是旬、月、季、年，不能配到日，也不提供周')
      const items = st.categories.map((c): DisclosureWholePeriodImpactItem => {
        const own = c.value.wholePeriod ?? null
        const before = executedWhole(c.value, st.wholeDefault)
        const after = executedWhole(c.value, next)
        const overridden = own !== null && DAYS[own] < DAYS[next]
        return {
          categoryCode: c.code,
          categoryName: c.name,
          categoryEnabled: true,
          ownSet: own !== null,
          own,
          /* 单独设的比新默认值更细：默认值的变更生效时它单独设的值随着改成新默认值，仍算单独设 */
          ownAfter: overridden ? next : own,
          effectiveBefore: before,
          effectiveAfter: after,
          changed: before !== after,
          overridden,
        }
      })
      return {
        currentDefault: st.wholeDefault,
        currentDefaultLabel: WHOLE_LABEL[st.wholeDefault],
        newDefault: next,
        newDefaultLabel: WHOLE_LABEL[next],
        direction: next === st.wholeDefault ? null : DAYS[next] < DAYS[st.wholeDefault] ? 'LOOSEN' : 'TIGHTEN',
        changedCount: items.filter((i) => i.changed).length,
        overriddenCount: items.filter((i) => i.overridden).length,
        items,
      }
    },
    examples: [
      { name: '默认值从旬改成月：没有单独设的大类都变成月', params: { defaultValue: 'MONTH' }, before: asAdmin },
      { name: '和现在的默认值一样：谁都不变', params: { defaultValue: 'TEN_DAY' }, before: asAdmin },
      {
        name: '管材单独设月的时候问改成季：管材单独设的值会随着变成季',
        params: { defaultValue: 'QUARTER' },
        before: () => {
          asAdmin()
          setMockOwnWholePeriod('PIPE', 'MONTH')
        },
      },
      {
        name: '默认值是季的时候问改回旬：是放宽',
        params: { defaultValue: 'TEN_DAY' },
        before: () => {
          asAdmin()
          setMockWholePeriodDefault('QUARTER')
        },
      },
      { name: '不是旬、月、季、年', params: { defaultValue: 'WEEK' as DisclosureWholePeriod }, before: asAdmin, error: 2821 },
      { name: '没有登录', params: { defaultValue: 'MONTH' }, before: () => writeMockSession({ loggedIn: false }), error: 1101 },
    ],
  })

  mocks.define('listDisclosureGranularityVersions', {
    handler({ params }) {
      return categoryOf(requireAdmin(), params.categoryCode).versions
    },
    examples: [
      { name: '热轧板卷的历史版本', params: { categoryCode: 'HOT_ROLLED_COIL' }, before: asAdmin },
      { name: '管材的历史版本：最新的一版是随默认值的变更变粗的', params: { categoryCode: 'PIPE' }, before: pipeOwnMonthThenQuarter },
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
      /* 不给和给 null 都是不单独设 */
      const own = v.wholePeriod ?? null
      if (own !== null && !WHOLE_ORDER.includes(own)) throw mockError(2821, '整周期只能是旬、月、季、年，不能配到日，也不提供周')
      if (v.subProductRegion !== 'NATIONAL') throw mockError(3980, '品名以下的层级只出全国的数，可组合的地区只能选全国，不能配到省、地级市', 409)
      if (own !== null && DAYS[own] < DAYS[v.finestTime]) throw mockError(2822, '单独设的整周期不能比品名一级的最细时间粒度更细')
      if (SPEC_DEPTH[v.specLevel] > c.depth) throw mockError(3822, '规格层级不能超出这个大类的标准化深度', 409)
      if (own !== null && DAYS[own] < DAYS[st.wholeDefault]) {
        throw mockError(3981, `单独设的整周期不能比全平台默认值更细：现在的默认值是${WHOLE_LABEL[st.wholeDefault]}，可以不单独设，或者设得和默认值一样、比默认值更粗`, 409)
      }
      if (c.inFlight) throw mockError(3531, '这个大类已有一条在途的变更，请先处理完再提交新的', 409)
      if (labelOf({ ...v, wholePeriod: own }) === labelOf(c.value)) throw mockError(3532, '新的配置和现行的配置相同', 409)
      if (body.effectiveMode === 'AT_TIME' && !body.effectiveAt) throw mockError(2531, '请填写生效时间')
      const direction = directionOf(c.value, v, st.wholeDefault)
      if (body.announceOff && direction === 'LOOSEN') throw mockError(2532, '放宽披露的变更必须提前公告，不能关闭')
      if (body.announceOff && !body.announceOffReason?.trim()) throw mockError(2533, '关闭提前公告要填写原因')
      const announceDays = body.announceOff ? 0 : body.announceDays ?? (direction === 'LOOSEN' ? LOOSEN_ANNOUNCE_MIN_DAYS : 0)
      if (direction === 'LOOSEN' && announceDays < LOOSEN_ANNOUNCE_MIN_DAYS) throw mockError(2532, '放宽披露的变更至少提前 7 天公告')
      st.seq += 1
      const changeId = String(7420000000000000000n + BigInt(st.seq))
      const changeNo = `DSG-${now().slice(0, 10).replaceAll('-', '')}-${String(st.seq).padStart(2, '0')}`
      const value: DisclosureGranularityValue = { ...v, wholePeriod: own }
      c.inFlight = { changeId, changeNo, status: 'IN_REVIEW', direction, value, valueLabel: labelOf(value), submittedByMe: true }
      if (body.effectiveAt) c.inFlight.effectiveAt = body.effectiveAt
      return body.effectiveAt
        ? { changeId, changeNo, status: 'IN_REVIEW', direction, effectiveAt: body.effectiveAt, announceDays }
        : { changeId, changeNo, status: 'IN_REVIEW', direction, announceDays }
    },
    examples: [
      {
        name: '给热轧板卷单独设整周期：从跟默认值（旬）收紧到月',
        params: { categoryCode: 'HOT_ROLLED_COIL' },
        body: { value: TIGHTER_HOT_ROLLED, reason: '近 30 日屏蔽率偏高，先收紧', effectiveMode: 'ON_APPROVAL' },
        before: asAdmin,
      },
      {
        name: '不单独设整周期（wholePeriod 给 null），只把最细地区收到省',
        params: { categoryCode: 'PIPE' },
        body: {
          value: { finestRegion: 'PROVINCE', finestTime: 'DAY', specLevel: 'SPEC_BAND', subProductRegion: 'NATIONAL', wholePeriod: null },
          reason: '管材在地级市的屏蔽率过高',
          effectiveMode: 'ON_APPROVAL',
          announceOff: true,
          announceOffReason: '按监管要求尽快收紧',
        },
        before: asAdmin,
      },
      {
        name: '规格层级超出标准化深度',
        params: { categoryCode: 'STAINLESS_STEEL' },
        body: {
          value: { finestRegion: 'PROVINCE', finestTime: 'TEN_DAY', specLevel: 'SPEC_BAND', subProductRegion: 'NATIONAL', wholePeriod: 'MONTH' },
          reason: '想开放到规格段',
          effectiveMode: 'ON_APPROVAL',
        },
        before: asAdmin,
        error: 3822,
      },
      {
        name: '品名以下可组合的地区带了地级市：只能是全国',
        params: { categoryCode: 'SPECIAL_STEEL' },
        body: {
          value: { finestRegion: 'PROVINCE', finestTime: 'TEN_DAY', specLevel: 'MATERIAL', subProductRegion: 'CITY', wholePeriod: 'MONTH' },
          reason: '想把品名以下开放到地级市',
          effectiveMode: 'ON_APPROVAL',
        },
        before: asAdmin,
        error: 3980,
      },
      {
        name: '品名以下可组合的地区带了省：也不行',
        params: { categoryCode: 'SPECIAL_STEEL' },
        body: {
          value: { finestRegion: 'PROVINCE', finestTime: 'TEN_DAY', specLevel: 'MATERIAL', subProductRegion: 'PROVINCE', wholePeriod: 'MONTH' },
          reason: '想把品名以下开放到省',
          effectiveMode: 'AT_TIME',
          effectiveAt: '2099-01-01T00:00:00+08:00',
        },
        before: asAdmin,
        error: 3980,
      },
      {
        name: '单独设的整周期比全平台默认值更细',
        params: { categoryCode: 'HOT_ROLLED_COIL' },
        body: {
          value: { finestRegion: 'CITY', finestTime: 'DAY', specLevel: 'SPEC_BAND', subProductRegion: 'NATIONAL', wholePeriod: 'MONTH' },
          reason: '默认值已经是季，想单独设成月',
          effectiveMode: 'AT_TIME',
          effectiveAt: '2099-01-01T00:00:00+08:00',
        },
        before: () => {
          asAdmin()
          setMockWholePeriodDefault('QUARTER')
        },
        error: 3981,
      },
      {
        name: '单独设的整周期比品名一级的最细时间粒度更细',
        params: { categoryCode: 'SPECIAL_STEEL' },
        body: {
          value: { finestRegion: 'PROVINCE', finestTime: 'MONTH', specLevel: 'MATERIAL', subProductRegion: 'NATIONAL', wholePeriod: 'TEN_DAY' },
          reason: '品名一级收到月，整周期还想留在旬',
          effectiveMode: 'ON_APPROVAL',
        },
        before: asAdmin,
        error: 2822,
      },
      {
        name: '放宽的变更不能关闭提前公告',
        params: { categoryCode: 'STAINLESS_STEEL' },
        body: {
          value: { finestRegion: 'CITY', finestTime: 'TEN_DAY', specLevel: 'PRODUCT', subProductRegion: 'NATIONAL', wholePeriod: null },
          reason: '样本够了，最细地区放到地级市',
          effectiveMode: 'ON_APPROVAL',
          announceOff: true,
          announceOffReason: '想马上生效',
        },
        before: asAdmin,
        error: 2532,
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
