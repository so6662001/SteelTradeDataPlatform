/* 上架、画像与经营大类（T-M1-11）的 mock：下游经销端的“名称可见性设置”（PG-D08，8 个操作），
 * 运营后台的上架审核、下架、匿名编号对应关系（PG-O04、PG-O02，6 个操作）和申报核对（PG-O05，3 个操作）。
 *
 * 示例数据：
 *   - “本企业”是原型的示例经销企业 STP.ENTS.steel：已经实名上架，画像照原型页面 downstream/visibility.html 的 PROFILE；
 *   - 省、市的名单取 M.provinces，大类取 M.categories 和 STP.NS_CAT，规模档取 M.SCALE、M.SCALE_NS，可以指定的厂家取 M.MILLS；
 *   - 运营后台列表里的企业取 M.enterprises（和别的页面是同一个函数，种子不同）；
 *   - 变更记录、厂家的资格大类、申报核对的四家企业只写在原型的页面文件里（downstream/visibility.html、admin/ns-downstream.html），
 *     公共脚本里没有，读原型文件只许经过 src/mock/prototype.ts，所以照页面的脚本转写在下面（PROTO_ 开头的常量）；原型那两页改了，这里要跟着改；
 *   - 原型没有的东西是这里编的，只是示例：省级行政区划代码用的是国标代码，市级代码是“省的前两位 + 在原型名单里的顺序”，不是真的国标代码；
 *     大类编码用后端内存清单里的编码；品牌编码、企业和购买主体的标识、匿名编号的序号、各个时间按原型的“今天”推出来。
 * 申请、换方式、改画像、审核、下架、提醒、记录说明会改这里的内存状态，刷新页面就恢复。 */
import type {
  ListingAdminDetail,
  ListingAdminItem,
  ListingCheck,
  ListingCheckStatus,
  ListingRemindChannel,
} from '@/api/sdp-biz-api'
import type {
  ListingChange,
  ListingCoverage,
  ListingDelistReason,
  ListingMine,
  ListingMode,
  ListingNonSteelBand,
  ListingProfile,
  ListingProfileInput,
  ListingStatus,
  ListingSteelScaleBand,
  ListingTarget,
} from '@/api/sdp-downstream-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'
import { readMockSession, writeMockSession } from '../session-state'

interface ProtoProvince {
  name: string
  region: string
  cities: [string, number, number][]
}

interface MockCategory {
  code: string
  name: string
  steel: boolean
}

interface MockProfile {
  version: number
  provinceCode: string
  cityCode: string
  /** 申报的大类编码，第一个是主营 */
  categories: string[]
  brandCodes: string[]
  steelScaleBand?: ListingSteelScaleBand
  nonSteelBand?: { lowerWan: number; upperWan?: number }
  coverage: ListingCoverage
  confirmedAt: string
}

interface MockListing {
  enterpriseId: string
  enterpriseName: string
  status: ListingStatus
  mode: ListingMode
  requestedMode?: ListingMode
  statusChangedAt: string
  targets: string[]
  profile?: MockProfile
  pendingProfile?: MockProfile
  appliedAt?: string
  reviewedAt?: string
  reviewNote?: string
  listedAt?: string
  delistedAt?: string
  delistReason?: ListingDelistReason
  delistNote?: string
  changes: ListingChange[]
}

interface MockState {
  mine: MockListing
  listings: MockListing[]
  checks: ListingCheck[]
}

/* 后端内存清单里钢材大类的编码，顺序和原型 M.categories 的八个钢材大类一致 */
const STEEL_CODES = ['CONSTRUCTION_STEEL', 'HOT_ROLLED_COIL', 'MEDIUM_PLATE', 'COLD_ROLLED_COATED', 'PIPE', 'SECTION_STEEL', 'SPECIAL_STEEL', 'STAINLESS_STEEL']
const NS_CODE = 'AUX_MATERIAL'
const STEEL_BANDS: ListingSteelScaleBand[] = ['BELOW_5', 'FROM_5_TO_20', 'FROM_20_TO_50', 'FROM_50_TO_100', 'ABOVE_100']
const NS_BANDS: { lowerWan: number; upperWan?: number }[] = [{ lowerWan: 0, upperWan: 500 }, { lowerWan: 500, upperWan: 2000 }, { lowerWan: 2000, upperWan: 10000 }, { lowerWan: 10000 }]
const COVERAGES: ListingCoverage[] = ['FULL', 'MAIN_CATEGORY', 'DESIGNATED_WAREHOUSE', 'DESIGNATED_BRAND', 'MAIN_CATEGORY_AND_WAREHOUSE', 'MAIN_CATEGORY_AND_BRAND']
const MAX_TARGETS = 200

/* 国标的省级行政区划代码（原型没有代码）；原型名单里的 18 个省份 */
const PROVINCE_CODES: Record<string, string> = {
  江苏: '320000', 浙江: '330000', 上海: '310000', 山东: '370000', 广东: '440000', 河北: '130000', 安徽: '340000', 河南: '410000', 天津: '120000',
  湖北: '420000', 福建: '350000', 四川: '510000', 湖南: '430000', 陕西: '610000', 辽宁: '210000', 江西: '360000', 重庆: '500000', 甘肃: '620000',
}

/* 照 downstream/visibility.html：页面上的 coverOpts（和 COVERAGES 一一对应）、两家非钢材厂家、厂家的资格大类（MILL_Q）、变更记录（logs） */
const PROTO_COVER_LABELS = ['全量上传', '部分上传：仅主营大类', '部分上传：指定仓库', '部分上传：指定品牌', '部分上传：仅主营大类、指定仓库', '部分上传：仅主营大类、指定品牌']
const PROTO_NS_MILLS = ['华固连接件', '苏北建筑扣件厂']
const PROTO_NS_BRANDS = ['华固', '苏北扣件']
const PROTO_MILL_QUALS: Record<string, string[] | 'ALL_STEEL'> = {
  东岳钢铁: 'ALL_STEEL', 金江钢铁: ['建筑钢材', '型钢'], 海川特钢: ['优特钢', '不锈钢'], 云岭钢铁: ['建筑钢材'], 北辰钢铁: ['热轧板卷', '中厚板', '冷轧及涂镀'], 瀚阳钢铁: ['管材'],
  昆仑钢铁: ['建筑钢材', '热轧板卷'], 南粤钢铁: ['冷轧及涂镀'], 中洲钢铁: ['中厚板'], 汉江钢铁: ['建筑钢材', '优特钢'], 华固连接件: ['配套辅材'], 苏北建筑扣件厂: ['配套辅材'],
}
const PROTO_ME = '陈海峰（企业管理员）'
const PROTO_LOGS: [string, 'PROFILE' | 'MODE', string, string | null, 'ENTERPRISE' | 'SYSTEM'][] = [
  ['2026-03-18 02:00', 'PROFILE', '平台迁移：原“主营大类”迁移为可多选的“经营大类”（建筑钢材、热轧板卷、配套辅材），主营标为建筑钢材；已请企业确认', '2026-03-18 02:00', 'SYSTEM'],
  ['2026-03-17 09:20', 'PROFILE', '数据覆盖声明：“部分上传：仅主营大类” → “部分上传：仅主营大类、指定仓库”（随上传条件规则 v4 同步）', '2026-03-17 09:20', 'ENTERPRISE'],
  ['2026-01-12 15:36', 'PROFILE', '规模档：“年销量 20–50 万吨” → “年销量 50–100 万吨”', '2026-01-12 15:36', 'ENTERPRISE'],
  ['2025-12-03 10:05', 'PROFILE', '主营大类：增加“热轧板卷”（随上传条件规则 v3 同步）', '2025-12-03 10:05', 'ENTERPRISE'],
  ['2025-10-09 09:12', 'PROFILE', '数据覆盖声明：“全量上传” → “部分上传：仅主营大类”（随上传条件规则 v2 同步）', '2025-10-09 09:12', 'ENTERPRISE'],
  ['2025-09-26 08:40', 'MODE', '首次上架：实名上架', '2025-09-26 00:00', 'ENTERPRISE'],
  ['2025-09-19 15:22', 'PROFILE', '首次申报并确认：江苏 · 苏州市；建筑钢材；东岳、金江；年销量 20–50 万吨；全量上传；不提供价格数据', null, 'ENTERPRISE'],
]

/* 照 admin/ns-downstream.html 的 mis：企业、所在地（市）、申报的大类、上传数据的大类分布、连续没有数据的大类、提醒次数、最近提醒的日期、状态、说明 */
const PROTO_MISMATCHES: [string, string, string[], [string, number][], string[], number, string, ListingCheckStatus, string][] = [
  ['昆山正大钢铁有限公司', '苏州市', ['建筑钢材'], [['建筑钢材', 82], ['配套辅材', 18]], [], 0, '', 'FOLLOW_UP', ''],
  ['泰州华东五金有限公司', '泰州市', ['配套辅材', '管材'], [['配套辅材', 100]], ['管材'], 0, '', 'FOLLOW_UP', ''],
  ['嘉兴永信物资有限公司', '嘉兴市', ['型钢', '配套辅材'], [['型钢', 100]], ['配套辅材'], 2, '11-10', 'REMINDED', ''],
  ['镇江鼎盛建筑配件有限公司', '镇江市', ['配套辅材', '建筑钢材'], [['配套辅材', 71], ['建筑钢材', 29]], [], 1, '11-05', 'CORRECTED', '11-12 企业补充申报“建筑钢材”'],
]

let state: MockState | null = null

const today = (): string => proto<string>('M.TODAY')
const at = (date: string, time: string): string => `${date}T${time}+08:00`
const stamp = (text: string): string => at(text.slice(0, 10), `${text.slice(11)}:00`)
const now = (): string => at(today(), '14:30:00')

const provinces = (): ProtoProvince[] => proto<ProtoProvince[]>('M.provinces')
const cityCode = (province: ProtoProvince, index: number): string => `${PROVINCE_CODES[province.name].slice(0, 2)}${String(index + 1).padStart(2, '0')}00`

function categories(): MockCategory[] {
  const steel = proto<{ name: string }[]>('M.categories').map((c, i) => ({ code: STEEL_CODES[i], name: c.name, steel: true }))
  return [...steel.filter((c) => c.code), { code: NS_CODE, name: proto<string>('STP.NS_CAT'), steel: false }]
}
const codeOfCategory = (name: string): string => categories().find((c) => c.name === name)?.code ?? name

const mills = (): string[] => [...proto<string[]>('M.MILLS'), ...PROTO_NS_MILLS]
const buyerIdOf = (index: number): string => String(9300001 + index)
const brandNames = (): string[] => [...proto<string[]>('M.MILLS').map((m) => (m === '海川特钢' ? m : m.replace('钢铁', ''))), ...PROTO_NS_BRANDS]
const brandCodeOf = (index: number): string => `BR_${String(index + 1).padStart(2, '0')}`

function bandLabel(band: { lowerWan: number; upperWan?: number }): string {
  const i = NS_BANDS.findIndex((b) => b.lowerWan === band.lowerWan && b.upperWan === band.upperWan)
  return proto<string[]>('M.SCALE_NS')[i] ?? `${band.lowerWan} 万元起`
}

function load(): MockState {
  const ent = proto<{ org: string; cats: string[]; main: string; brands: string[]; scale: string; scaleNs: string }>('STP.ENTS.steel')
  const jiangsu = provinces().find((p) => p.name === '江苏')!
  const mineProfile: MockProfile = {
    version: 7,
    provinceCode: PROVINCE_CODES.江苏,
    cityCode: cityCode(jiangsu, jiangsu.cities.findIndex((c) => c[0] === '苏州市')),
    categories: [ent.main, ...ent.cats.filter((c) => c !== ent.main)].map(codeOfCategory),
    brandCodes: ent.brands.map((b) => brandCodeOf(brandNames().indexOf(b))),
    steelScaleBand: STEEL_BANDS[proto<string[]>('M.SCALE').indexOf(ent.scale)],
    nonSteelBand: NS_BANDS[proto<string[]>('M.SCALE_NS').indexOf(ent.scaleNs)],
    coverage: 'MAIN_CATEGORY_AND_WAREHOUSE',
    confirmedAt: stamp('2026-03-17 09:20'),
  }
  const mine: MockListing = {
    enterpriseId: '100000',
    enterpriseName: ent.org,
    status: 'LISTED',
    mode: 'REAL_NAME',
    statusChangedAt: stamp('2025-09-26 08:40'),
    targets: [],
    profile: mineProfile,
    appliedAt: stamp('2025-09-19 15:22'),
    reviewedAt: stamp('2025-09-26 08:40'),
    listedAt: stamp('2025-09-26 08:40'),
    changes: PROTO_LOGS.map(([time, changeType, summary, effectiveAt, actorType], i) => {
      const change: ListingChange = { changeId: String(7500000000000000100n - BigInt(i)), changeType, summary, occurredAt: stamp(time), actorType }
      if (effectiveAt) change.effectiveAt = stamp(effectiveAt)
      if (actorType === 'ENTERPRISE') change.actorName = PROTO_ME
      return change
    }),
  }

  const addDays = proto<(d: string, n: number) => string>('STP.addDays')
  const samples = proto<(n: number, seed: number) => { id: string; name: string; mode: string; prov: string; city: string; scale: string; brands: string[]; cats: string[]; main: string; scaleNs?: string; cover: string }[]>('M.enterprises')(8, 20261124)
  const listings = samples.map((e, i): MockListing => {
    const province = provinces().find((p) => p.name === e.prov)!
    const profile: MockProfile = {
      version: 1,
      provinceCode: PROVINCE_CODES[e.prov],
      cityCode: cityCode(province, province.cities.findIndex((c) => c[0] === e.city)),
      categories: [e.main, ...e.cats.filter((c) => c !== e.main)].map(codeOfCategory),
      brandCodes: e.brands.map((b) => brandCodeOf(proto<string[]>('M.MILLS').indexOf(b))),
      steelScaleBand: STEEL_BANDS[proto<string[]>('M.SCALE').indexOf(e.scale)],
      coverage: COVERAGES[Math.max(0, PROTO_COVER_LABELS.indexOf(e.cover))],
      confirmedAt: at(addDays(today(), -i - 1), '10:20:00'),
    }
    if (e.scaleNs) profile.nonSteelBand = NS_BANDS[proto<string[]>('M.SCALE_NS').indexOf(e.scaleNs)]
    const mode: ListingMode = e.mode === '实名' ? 'REAL_NAME' : 'ANONYMOUS'
    const appliedAt = at(addDays(today(), -i - 1), '10:26:00')
    const base = { enterpriseId: e.id.slice(1), enterpriseName: e.name, targets: [], appliedAt }
    const applied: ListingChange = { changeId: String(7500000000000001000n + BigInt(i * 10)), changeType: 'STATUS', summary: `申请上架：${mode === 'REAL_NAME' ? '实名上架' : '匿名上架'}`, occurredAt: appliedAt, actorType: 'ENTERPRISE', actorName: '企业管理员' }
    if (i < 3) return { ...base, status: 'PENDING', mode: 'NONE', requestedMode: mode, statusChangedAt: appliedAt, pendingProfile: profile, changes: [applied] }
    const listedAt = at(addDays(today(), -i), '09:00:00')
    const approved: ListingChange = { changeId: String(7500000000000001001n + BigInt(i * 10)), changeType: 'STATUS', summary: '上架审核通过', occurredAt: listedAt, effectiveAt: listedAt, actorType: 'OPERATOR', actorName: '林若彤' }
    if (i === 7) {
      const delistedAt = at(today(), '11:00:00')
      const delisted: ListingChange = { changeId: String(7500000000000001002n + BigInt(i * 10)), changeType: 'STATUS', summary: '运营下架：连续三个月没有上传数据', occurredAt: delistedAt, effectiveAt: delistedAt, actorType: 'OPERATOR', actorName: '林若彤' }
      return { ...base, status: 'DELISTED', mode: 'NONE', statusChangedAt: delistedAt, profile, reviewedAt: listedAt, listedAt, delistedAt, delistReason: 'OPERATOR', delistNote: '连续三个月没有上传数据', changes: [delisted, approved, applied] }
    }
    return { ...base, status: 'LISTED', mode, statusChangedAt: listedAt, profile, reviewedAt: listedAt, listedAt, changes: [approved, applied] }
  })

  const year = today().slice(0, 4)
  const checks = PROTO_MISMATCHES.map(([name, city, declared, uploaded, empty, count, last, status, note], i): ListingCheck => {
    const check: ListingCheck = {
      enterpriseId: String(200001 + i),
      enterpriseName: name,
      cityName: city,
      months: 3,
      declared: declared.map((c) => ({ categoryCode: codeOfCategory(c), name: c, noData: empty.includes(c) })),
      distribution: uploaded.map(([c, p]) => ({ categoryCode: codeOfCategory(c), name: c, sharePercent: p, declared: declared.includes(c) })),
      undeclaredUploaded: uploaded.some(([c]) => !declared.includes(c)),
      declaredNoData: empty.length > 0,
      status,
      remindCount: count,
      checkedAt: at(today(), '02:00:00'),
    }
    if (last) {
      check.lastRemindedAt = at(`${year}-${last}`, '10:00:00')
      check.lastRemindChannels = ['SITE_MESSAGE']
    }
    if (note) check.note = note
    return check
  })
  return { mine, listings, checks }
}

const data = (): MockState => (state ??= load())

/** 把示例数据恢复成刚打开页面的样子（示例请求之间互不影响） */
export function resetListingMock(): void {
  state = null
}

const NOT_LOGGED_IN = '未登录或登录已失效，请重新登录'
const FORBIDDEN = '没有权限执行该操作'

function requirePortal(portal: 'admin' | 'downstream'): void {
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, NOT_LOGGED_IN)
  if (s.portal !== portal) throw mockError(1102, FORBIDDEN)
}

const asAdmin = (): void => {
  resetListingMock()
  writeMockSession({ loggedIn: true, portal: 'admin' })
}
const asDownstream = (): void => {
  resetListingMock()
  writeMockSession({ loggedIn: true, portal: 'downstream' })
}
const loggedOut = (): void => {
  writeMockSession({ loggedIn: false })
}
/** 示例经销企业还没有上架时的样子 */
const asNotListed = (): void => {
  asDownstream()
  const mine = data().mine
  Object.assign(mine, { status: 'NOT_LISTED', mode: 'NONE', profile: undefined, listedAt: undefined, reviewedAt: undefined, appliedAt: undefined, changes: [] })
}

function profileOf(p: MockProfile | undefined, state: ListingProfile['state']): ListingProfile | undefined {
  if (!p) return undefined
  const province = provinces().find((x) => PROVINCE_CODES[x.name] === p.provinceCode)!
  const city = province.cities.find((_, i) => cityCode(province, i) === p.cityCode)
  const profile: ListingProfile = {
    version: p.version,
    state,
    region: { provinceCode: p.provinceCode, provinceName: province.name, cityCode: p.cityCode, cityName: city?.[0] ?? p.cityCode, area: province.region },
    categories: p.categories.map((code, i) => {
      const c = categories().find((x) => x.code === code)
      return { categoryCode: code, name: c?.name ?? code, steel: c?.steel ?? false, main: i === 0 }
    }),
    brands: p.brandCodes.map((code) => ({ brandCode: code, name: brandNames()[Number(code.slice(3)) - 1] ?? code })),
    coverage: p.coverage,
    confirmedAt: p.confirmedAt,
  }
  if (p.steelScaleBand) profile.steelScaleBand = p.steelScaleBand
  if (p.nonSteelBand) profile.nonSteelScaleBand = bandOf(p.nonSteelBand)
  return profile
}

function bandOf(band: { lowerWan: number; upperWan?: number }): ListingNonSteelBand {
  const out: ListingNonSteelBand = { lowerWan: band.lowerWan, label: bandLabel(band), current: true }
  if (band.upperWan !== undefined) out.upperWan = band.upperWan
  return out
}

const targetsOf = (l: MockListing): ListingTarget[] => l.targets.map((id) => ({ buyerId: id, name: mills()[Number(id) - 9300001] ?? id }))

/** 可以没有的字段没有值时不放进返回里（和后端一样不返回，而不是返回 null） */
function optional<T extends object>(target: T, extra: Partial<T>): T {
  for (const [k, v] of Object.entries(extra)) if (v !== undefined) (target as Record<string, unknown>)[k] = v
  return target
}

function mineOf(l: MockListing): ListingMine {
  const mine: ListingMine = {
    status: l.status,
    mode: l.mode,
    canApply: l.status === 'NOT_LISTED' || l.status === 'DELISTED',
    canChange: l.status === 'LISTED',
    targets: targetsOf(l),
    retiringCategories: [],
  }
  const shown = l.profile ?? l.pendingProfile
  return optional(mine, {
    requestedMode: l.requestedMode,
    anonymousCode: l.status === 'LISTED' && shown ? `${profileOf(shown, 'EFFECTIVE')!.region.area}·${proto<Record<string, string>>('M.CAT_ABBR')[profileOf(shown, 'EFFECTIVE')!.categories[0].name] ?? '综合'}·*****` : undefined,
    profile: profileOf(l.profile, 'EFFECTIVE'),
    pendingProfile: profileOf(l.pendingProfile, 'PENDING'),
    appliedAt: l.appliedAt,
    reviewedAt: l.reviewedAt,
    reviewNote: l.reviewNote,
    listedAt: l.listedAt,
    delistedAt: l.delistedAt,
    delistReason: l.delistReason,
    delistNote: l.delistNote,
  })
}

function adminItemOf(l: MockListing): ListingAdminItem {
  const shown = profileOf(l.pendingProfile, 'PENDING') ?? profileOf(l.profile, 'EFFECTIVE')
  const item: ListingAdminItem = { enterpriseId: l.enterpriseId, enterpriseName: l.enterpriseName, status: l.status, mode: l.mode, statusChangedAt: l.statusChangedAt }
  return optional(item, { requestedMode: l.requestedMode, region: shown?.region, mainCategoryName: shown?.categories[0]?.name, appliedAt: l.appliedAt })
}

function adminDetailOf(l: MockListing): ListingAdminDetail {
  const detail: ListingAdminDetail = {
    enterpriseId: l.enterpriseId,
    enterpriseName: l.enterpriseName,
    status: l.status,
    mode: l.mode,
    statusChangedAt: l.statusChangedAt,
    canReview: l.status === 'PENDING',
    canDelist: l.status === 'LISTED',
    targets: targetsOf(l),
    retiringCategories: [],
  }
  return optional(detail, {
    requestedMode: l.requestedMode,
    profile: profileOf(l.profile, 'EFFECTIVE'),
    pendingProfile: profileOf(l.pendingProfile, 'PENDING'),
    appliedAt: l.appliedAt,
    reviewedAt: l.reviewedAt,
    reviewNote: l.reviewNote,
    listedAt: l.listedAt,
    delistedAt: l.delistedAt,
    delistReason: l.delistReason,
    delistNote: l.delistNote,
  })
}

/** 运营后台按企业标识找上架情况：示例经销企业和列表里的八家 */
function findListing(enterpriseId: string): MockListing {
  if (!/^[1-9]\d{0,18}$/.test(enterpriseId)) throw mockError(2003, '请求参数格式不正确：enterpriseId')
  const hit = [data().mine, ...data().listings].find((l) => l.enterpriseId === enterpriseId)
  if (!hit) throw mockError(3770, '这家企业没有上架记录', 404)
  return hit
}

function findCheck(enterpriseId: string): ListingCheck {
  if (!/^[1-9]\d{0,18}$/.test(enterpriseId)) throw mockError(2003, '请求参数格式不正确：enterpriseId')
  const hit = data().checks.find((c) => c.enterpriseId === enterpriseId)
  if (!hit) throw mockError(3784, '这家企业没有申报核对的结果', 404)
  return hit
}

/** mock 的游标就是从第几条开始 */
function pageOf<T>(all: T[], cursor: string | undefined, pageSize: number | undefined): { items: T[]; nextCursor?: string } {
  const size = pageSize ?? 20
  if (!Number.isInteger(size) || size < 1 || size > 100) throw mockError(2003, '请求参数格式不正确：pageSize')
  const from = cursor === undefined ? 0 : Number(cursor)
  if (!Number.isInteger(from) || from < 0) throw mockError(2003, '分页游标无效')
  const items = all.slice(from, from + size)
  return from + size < all.length ? { items, nextCursor: String(from + size) } : { items }
}

/** 和后端一样的核对顺序：所在地、大类、主营、规模档、品牌 */
function checkedProfile(input: ListingProfileInput, version: number): MockProfile {
  const province = provinces().find((p) => p.cities.some((_, i) => cityCode(p, i) === input.cityCode))
  if (!province) throw mockError(3780, '所在地不存在、已停用，或者没有选到市')
  const known = categories()
  if (!input.categories.length || input.categories.some((c) => !known.some((k) => k.code === c.categoryCode))) throw mockError(3777, '申报的经营大类不存在、已停用或不在受理范围内')
  if (input.categories.filter((c) => c.main).length !== 1) throw mockError(3778, '须从申报的经营大类里标出一个主营大类')
  const steel = input.categories.some((c) => known.find((k) => k.code === c.categoryCode)?.steel)
  const nonSteel = input.categories.some((c) => !known.find((k) => k.code === c.categoryCode)?.steel)
  const band = input.nonSteelScaleBand
  const bandKnown = band && NS_BANDS.some((b) => b.lowerWan === band.lowerWan && b.upperWan === band.upperWan)
  if (steel !== Boolean(input.steelScaleBand) || nonSteel !== Boolean(band) || (band && !bandKnown)) throw mockError(3779, '规模档和申报的经营大类对不上，或者不是现行的档位')
  const brandCodes = input.brandCodes ?? []
  if (brandCodes.some((code) => !brandNames()[Number(code.slice(3)) - 1])) throw mockError(3781, '代理品牌不存在或已停用')
  const main = input.categories.find((c) => c.main)!
  const profile: MockProfile = {
    version,
    provinceCode: PROVINCE_CODES[province.name],
    cityCode: input.cityCode,
    categories: [main.categoryCode, ...input.categories.filter((c) => !c.main).map((c) => c.categoryCode)],
    brandCodes,
    coverage: input.coverage,
    confirmedAt: now(),
  }
  if (input.steelScaleBand) profile.steelScaleBand = input.steelScaleBand
  if (band) profile.nonSteelBand = band.upperWan === undefined ? { lowerWan: band.lowerWan } : { lowerWan: band.lowerWan, upperWan: band.upperWan }
  return profile
}

function checkedTargets(mode: ListingMode, ids: string[] | undefined): string[] {
  if (mode !== 'DESIGNATED') {
    if (ids?.length) throw mockError(3775, '指定厂家的名单不对')
    return []
  }
  if (!ids?.length || ids.length > MAX_TARGETS || new Set(ids).size !== ids.length) throw mockError(3775, '指定厂家的名单不对')
  if (ids.some((id) => !/^\d+$/.test(id))) throw mockError(2003, '请求参数格式不正确：targetBuyerIds')
  if (ids.some((id) => !mills()[Number(id) - 9300001])) throw mockError(3775, '指定厂家的名单不对')
  return ids
}

const MODE_NAMES: Record<ListingMode, string> = { REAL_NAME: '实名上架', ANONYMOUS: '匿名上架', DESIGNATED: '只对指定厂家可见', NONE: '不上架' }

function record(l: MockListing, changeType: ListingChange['changeType'], summary: string, actorType: ListingChange['actorType'], actorName: string, effectiveAt?: string): void {
  const change: ListingChange = { changeId: String(7500000000000002000n + BigInt(l.changes.length)), changeType, summary, occurredAt: now(), actorType, actorName }
  if (effectiveAt) change.effectiveAt = effectiveAt
  l.changes.unshift(change)
}

const SAMPLE_PROFILE: ListingProfileInput = {
  cityCode: '3201' + '00',
  categories: [{ categoryCode: 'CONSTRUCTION_STEEL', main: true }, { categoryCode: 'HOT_ROLLED_COIL', main: false }],
  brandCodes: ['BR_01'],
  steelScaleBand: 'FROM_20_TO_50',
  coverage: 'FULL',
}

export function listingMocks(mocks: MockRegistry<OperationTypes>): void {
  // ---------------------------------------------------------------- 下游经销端

  mocks.define('getDownstreamListing', {
    handler() {
      requirePortal('downstream')
      return mineOf(data().mine)
    },
    examples: [
      { name: '已经实名上架的示例经销企业', before: asDownstream },
      { name: '还没有上架', before: asNotListed },
      { name: '没有登录', before: loggedOut, error: 1101 },
      { name: '运营后台的人拿不到', before: asAdmin, error: 1102 },
    ],
  })

  mocks.define('getDownstreamListingOptions', {
    handler() {
      requirePortal('downstream')
      return {
        categories: categories().map((c) => ({ categoryCode: c.code, name: c.name, steel: c.steel })),
        steelScaleBands: STEEL_BANDS.map((band, i) => ({ band, label: proto<string[]>('M.SCALE')[i] })),
        nonSteelScaleBands: NS_BANDS.map(bandOf),
        coverages: COVERAGES.map((coverage, i) => ({ coverage, label: PROTO_COVER_LABELS[i] })),
        brands: brandNames().map((name, i) => ({ brandCode: brandCodeOf(i), name })),
        maxTargets: MAX_TARGETS,
      }
    },
    examples: [{ name: '填画像时的可选项', before: asDownstream }],
  })

  mocks.define('listDownstreamListingRegions', {
    handler({ params }) {
      requirePortal('downstream')
      if (!params.provinceCode) return { items: provinces().map((p) => ({ regionCode: PROVINCE_CODES[p.name], name: p.name, area: p.region })) }
      const province = provinces().find((p) => PROVINCE_CODES[p.name] === params.provinceCode)
      if (!province) throw mockError(3780, '所在地不存在、已停用，或者没有选到市')
      return { items: province.cities.map((c, i) => ({ regionCode: cityCode(province, i), name: c[0] })) }
    },
    examples: [
      { name: '省', before: asDownstream },
      { name: '江苏的市', params: { provinceCode: '320000' }, before: asDownstream },
      { name: '没有这个省', params: { provinceCode: '990000' }, before: asDownstream, error: 3780 },
    ],
  })

  mocks.define('listDownstreamListingTargetOptions', {
    handler({ params }) {
      requirePortal('downstream')
      const mine = data().mine
      const declared = (mine.pendingProfile ?? mine.profile)?.categories.map((code) => categories().find((c) => c.code === code)?.name) ?? []
      const all = mills().map((name, i) => {
        const quals = PROTO_MILL_QUALS[name]
        const overlap = quals === 'ALL_STEEL' ? declared.some((c) => c !== proto<string>('STP.NS_CAT')) : (quals ?? []).some((c) => declared.includes(c))
        return declared.length ? { buyerId: buyerIdOf(i), name, categoryOverlap: overlap } : { buyerId: buyerIdOf(i), name }
      })
      return pageOf(all, params.cursor, params.pageSize)
    },
    examples: [
      { name: '全部厂家，带和本企业经营大类有没有重合', before: asDownstream },
      { name: '每页 5 家', params: { pageSize: 5 }, before: asDownstream },
      { name: '一页的大小超出范围', params: { pageSize: 101 }, before: asDownstream, error: 2003 },
    ],
  })

  mocks.define('applyDownstreamListing', {
    handler({ body }) {
      requirePortal('downstream')
      const mine = data().mine
      if (!body.acknowledged || !body.confirmed) throw mockError(3776, '请先勾选确认')
      if (body.mode === 'NONE') throw mockError(3774, '上架方式不对')
      if (mine.status !== 'NOT_LISTED' && mine.status !== 'DELISTED') throw mockError(3771, '当前的上架状态不允许这个操作', 409)
      const targets = checkedTargets(body.mode, body.targetBuyerIds)
      const profile = checkedProfile(body.profile, (mine.profile?.version ?? 0) + 1)
      Object.assign(mine, { status: 'PENDING', requestedMode: body.mode, targets, pendingProfile: profile, appliedAt: now(), statusChangedAt: now() })
      record(mine, 'STATUS', `申请上架：${MODE_NAMES[body.mode]}`, 'ENTERPRISE', PROTO_ME)
      return mineOf(mine)
    },
    examples: [
      { name: '还没有上架的企业申请实名上架', body: { mode: 'REAL_NAME', profile: SAMPLE_PROFILE, acknowledged: true, confirmed: true }, before: asNotListed },
      { name: '申请只对指定厂家可见', body: { mode: 'DESIGNATED', targetBuyerIds: ['9300001', '9300003'], profile: SAMPLE_PROFILE, acknowledged: true, confirmed: true }, before: asNotListed },
      { name: '已经上架的不能再申请', body: { mode: 'ANONYMOUS', profile: SAMPLE_PROFILE, acknowledged: true, confirmed: true }, before: asDownstream, error: 3771 },
      { name: '没有勾选确认', body: { mode: 'REAL_NAME', profile: SAMPLE_PROFILE, acknowledged: true, confirmed: false }, before: asNotListed, error: 3776 },
      { name: '没有标出主营大类', body: { mode: 'REAL_NAME', profile: { ...SAMPLE_PROFILE, categories: [{ categoryCode: 'CONSTRUCTION_STEEL', main: false }] }, acknowledged: true, confirmed: true }, before: asNotListed, error: 3778 },
    ],
  })

  mocks.define('changeDownstreamListingMode', {
    handler({ body }) {
      requirePortal('downstream')
      const mine = data().mine
      if (!body.acknowledged) throw mockError(3776, '请先勾选确认')
      const targets = checkedTargets(body.mode, body.targetBuyerIds)
      if (mine.status === 'PENDING') throw mockError(3771, '当前的上架状态不允许这个操作', 409)
      if (mine.status !== 'LISTED') {
        if (body.mode !== 'NONE') throw mockError(3774, '上架方式不对')
        return mineOf(mine)
      }
      if (body.mode === 'NONE') {
        Object.assign(mine, { status: 'DELISTED', mode: 'NONE', targets: [], delistedAt: now(), delistReason: 'ENTERPRISE', statusChangedAt: now() })
        record(mine, 'STATUS', `${MODE_NAMES.REAL_NAME} → 不上架`, 'ENTERPRISE', PROTO_ME, now())
      } else {
        record(mine, 'MODE', `${MODE_NAMES[mine.mode]} → ${MODE_NAMES[body.mode]}`, 'ENTERPRISE', PROTO_ME, now())
        Object.assign(mine, { mode: body.mode, targets })
      }
      return mineOf(mine)
    },
    examples: [
      { name: '实名改成匿名', body: { mode: 'ANONYMOUS', acknowledged: true }, before: asDownstream },
      { name: '改成只对指定厂家可见', body: { mode: 'DESIGNATED', targetBuyerIds: ['9300001', '9300003'], acknowledged: true }, before: asDownstream },
      { name: '改为不上架', body: { mode: 'NONE', acknowledged: true }, before: asDownstream },
      { name: '指定厂家却没有给名单', body: { mode: 'DESIGNATED', acknowledged: true }, before: asDownstream, error: 3775 },
      { name: '没有上架的不能直接换方式', body: { mode: 'ANONYMOUS', acknowledged: true }, before: asNotListed, error: 3774 },
    ],
  })

  mocks.define('confirmDownstreamListingProfile', {
    handler({ body }) {
      requirePortal('downstream')
      const mine = data().mine
      if (!body.confirmed) throw mockError(3776, '请先勾选确认')
      if (mine.status !== 'LISTED') throw mockError(3771, '当前的上架状态不允许这个操作', 409)
      mine.profile = checkedProfile(body.profile, (mine.profile?.version ?? 0) + 1)
      record(mine, 'PROFILE', '修改画像并重新确认', 'ENTERPRISE', PROTO_ME, now())
      return mineOf(mine)
    },
    examples: [
      { name: '改画像并确认', body: { profile: SAMPLE_PROFILE, confirmed: true }, before: asDownstream },
      { name: '申报了非钢材却没有选非钢材的规模档', body: { profile: { ...SAMPLE_PROFILE, categories: [{ categoryCode: 'CONSTRUCTION_STEEL', main: true }, { categoryCode: 'AUX_MATERIAL', main: false }] }, confirmed: true }, before: asDownstream, error: 3779 },
      { name: '没有上架的改画像要走申请上架', body: { profile: SAMPLE_PROFILE, confirmed: true }, before: asNotListed, error: 3771 },
    ],
  })

  mocks.define('listDownstreamListingChanges', {
    handler({ params }) {
      requirePortal('downstream')
      /* 给企业看的记录里，运营人员和系统不显示姓名 */
      const shown = data().mine.changes.map((c) => {
        if (c.actorType === 'ENTERPRISE') return c
        const { actorName: _hidden, ...rest } = c
        return rest
      })
      return pageOf(shown, params.cursor, params.pageSize)
    },
    examples: [
      { name: '示例经销企业的七条变更记录', before: asDownstream },
      { name: '每页 3 条', params: { pageSize: 3 }, before: asDownstream },
      { name: '游标不对', params: { cursor: 'x' }, before: asDownstream, error: 2003 },
    ],
  })

  // ---------------------------------------------------------------- 运营后台：上架

  mocks.define('listAdminListings', {
    handler({ params }) {
      requirePortal('admin')
      const rows = data().listings.filter((l) => !params.status || l.status === params.status)
      return pageOf(rows.map(adminItemOf), params.cursor, params.pageSize)
    },
    examples: [
      { name: '全部', before: asAdmin },
      { name: '待审核', params: { status: 'PENDING' }, before: asAdmin },
      { name: '已上架，每页 2 家', params: { status: 'LISTED', pageSize: 2 }, before: asAdmin },
      { name: '没有登录', before: loggedOut, error: 1101 },
      { name: '下游经销端的人拿不到', before: asDownstream, error: 1102 },
    ],
  })

  mocks.define('getAdminListing', {
    handler({ params }) {
      requirePortal('admin')
      return adminDetailOf(findListing(params.enterpriseId))
    },
    examples: [
      { name: '待审核的', params: { enterpriseId: '100001' }, before: asAdmin },
      { name: '已上架的', params: { enterpriseId: '100004' }, before: asAdmin },
      { name: '被运营下架的', params: { enterpriseId: '100008' }, before: asAdmin },
      { name: '没有上架记录', params: { enterpriseId: '199999' }, before: asAdmin, error: 3770 },
      { name: '标识的格式不对', params: { enterpriseId: 'E100001' }, before: asAdmin, error: 2003 },
    ],
  })

  mocks.define('reviewAdminListing', {
    handler({ params, body }) {
      requirePortal('admin')
      const l = findListing(params.enterpriseId)
      if (body.conclusion === 'REJECT' && !body.note?.trim()) throw mockError(3782, '请填写原因')
      if (l.status !== 'PENDING') throw mockError(3771, '当前的上架状态不允许这个操作', 409)
      const mode = l.requestedMode ?? 'REAL_NAME'
      if (body.conclusion === 'APPROVE') {
        Object.assign(l, { status: 'LISTED', mode, requestedMode: undefined, profile: l.pendingProfile, pendingProfile: undefined, listedAt: now() })
        record(l, 'STATUS', '上架审核通过', 'OPERATOR', '林若彤', now())
      } else {
        Object.assign(l, { status: 'NOT_LISTED', requestedMode: undefined, pendingProfile: undefined, targets: [] })
        record(l, 'STATUS', `上架审核不通过：${body.note!.trim()}`, 'OPERATOR', '林若彤')
      }
      Object.assign(l, { reviewedAt: now(), statusChangedAt: now() })
      if (body.note?.trim()) l.reviewNote = body.note.trim()
      return adminDetailOf(l)
    },
    examples: [
      { name: '通过', params: { enterpriseId: '100001' }, body: { conclusion: 'APPROVE' }, before: asAdmin },
      { name: '不通过', params: { enterpriseId: '100002' }, body: { conclusion: 'REJECT', note: '画像里的所在地和企业认证的不一致' }, before: asAdmin },
      { name: '不通过没有写原因', params: { enterpriseId: '100002' }, body: { conclusion: 'REJECT' }, before: asAdmin, error: 3782 },
      { name: '不是待审核的', params: { enterpriseId: '100004' }, body: { conclusion: 'APPROVE' }, before: asAdmin, error: 3771 },
    ],
  })

  mocks.define('delistAdminListing', {
    handler({ params, body }) {
      requirePortal('admin')
      const l = findListing(params.enterpriseId)
      if (!body.reason.trim()) throw mockError(3782, '请填写原因')
      if (l.status !== 'LISTED') throw mockError(3771, '当前的上架状态不允许这个操作', 409)
      Object.assign(l, { status: 'DELISTED', mode: 'NONE', targets: [], delistedAt: now(), delistReason: 'OPERATOR', delistNote: body.reason.trim(), statusChangedAt: now() })
      record(l, 'STATUS', `运营下架：${body.reason.trim()}`, 'OPERATOR', '林若彤', now())
      return adminDetailOf(l)
    },
    examples: [
      { name: '下架一家已上架的', params: { enterpriseId: '100004' }, body: { reason: '连续三个月没有上传数据' }, before: asAdmin },
      { name: '没有写原因', params: { enterpriseId: '100004' }, body: { reason: ' ' }, before: asAdmin, error: 3782 },
      { name: '待审核的不能下架', params: { enterpriseId: '100001' }, body: { reason: '测试' }, before: asAdmin, error: 3771 },
    ],
  })

  mocks.define('listAdminListingChanges', {
    handler({ params }) {
      requirePortal('admin')
      if (!/^[1-9]\d{0,18}$/.test(params.enterpriseId)) throw mockError(2003, '请求参数格式不正确：enterpriseId')
      const l = [data().mine, ...data().listings].find((x) => x.enterpriseId === params.enterpriseId)
      return pageOf(l?.changes ?? [], params.cursor, params.pageSize)
    },
    examples: [
      { name: '示例经销企业的变更记录', params: { enterpriseId: '100000' }, before: asAdmin },
      { name: '已上架的一家，申请和审核各一条', params: { enterpriseId: '100004' }, before: asAdmin },
      { name: '没有记录的企业是空的', params: { enterpriseId: '199999' }, before: asAdmin },
    ],
  })

  mocks.define('listAdminListingAnonymousCodes', {
    handler({ params }) {
      requirePortal('admin')
      const l = findListing(params.enterpriseId)
      /* 审核通过以后才有编号；每家厂家看到的序号不一样 */
      const all = l.listedAt ? mills().map((name, i) => ({ buyerId: buyerIdOf(i), buyerName: name, code: `A${String((Number(l.enterpriseId) * 37 + i * 911) % 10000).padStart(4, '0')}` })) : []
      return pageOf(all, params.cursor, params.pageSize)
    },
    examples: [
      { name: '已上架的一家在各厂家那里的编号', params: { enterpriseId: '100004' }, before: asAdmin },
      { name: '待审核的还没有编号', params: { enterpriseId: '100001' }, before: asAdmin },
      { name: '没有上架记录', params: { enterpriseId: '199999' }, before: asAdmin, error: 3770 },
    ],
  })

  // ---------------------------------------------------------------- 运营后台：申报核对

  mocks.define('listAdminDeclarationChecks', {
    handler({ params }) {
      requirePortal('admin')
      return pageOf(data().checks.filter((c) => !params.status || c.status === params.status), params.cursor, params.pageSize)
    },
    examples: [
      { name: '原型里的四家', before: asAdmin },
      { name: '待跟进', params: { status: 'FOLLOW_UP' }, before: asAdmin },
      { name: '上游厂家端的人拿不到', before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })

  mocks.define('remindAdminDeclarationCheck', {
    handler({ params, body }) {
      requirePortal('admin')
      const check = findCheck(params.enterpriseId)
      const channels: ListingRemindChannel[] = [...new Set(body.channels)]
      if (!channels.length) throw mockError(2002, '必填字段缺失：channels')
      if (check.status === 'CORRECTED' || check.status === 'EXPLAINED') throw mockError(3787, '这家企业的申报核对已经结束跟进', 409)
      Object.assign(check, { status: 'REMINDED', remindCount: check.remindCount + 1, lastRemindedAt: now(), lastRemindChannels: channels })
      if (body.message?.trim()) check.note = body.message.trim()
      return check
    },
    examples: [
      { name: '站内信加电话回访', params: { enterpriseId: '200001' }, body: { channels: ['SITE_MESSAGE', 'PHONE'], message: '请核对并更新经营大类' }, before: asAdmin },
      { name: '再提醒一次已提醒过的', params: { enterpriseId: '200003' }, body: { channels: ['SMS'] }, before: asAdmin },
      { name: '已经结束跟进的不能再提醒', params: { enterpriseId: '200004' }, body: { channels: ['SITE_MESSAGE'] }, before: asAdmin, error: 3787 },
      { name: '没有核对结果', params: { enterpriseId: '299999' }, body: { channels: ['SITE_MESSAGE'] }, before: asAdmin, error: 3784 },
    ],
  })

  mocks.define('explainAdminDeclarationCheck', {
    handler({ params, body }) {
      requirePortal('admin')
      const check = findCheck(params.enterpriseId)
      if (!body.note.trim()) throw mockError(3786, '请填写说明')
      if (check.status === 'CORRECTED' || check.status === 'EXPLAINED') throw mockError(3787, '这家企业的申报核对已经结束跟进', 409)
      if (body.outcome !== 'FOLLOW_UP') check.status = body.outcome
      check.note = body.note.trim()
      return check
    },
    examples: [
      { name: '企业说明了原因', params: { enterpriseId: '200002' }, body: { outcome: 'EXPLAINED', note: '管材业务今年暂停，明年恢复' }, before: asAdmin },
      { name: '企业已更正', params: { enterpriseId: '200003' }, body: { outcome: 'CORRECTED', note: '企业已去掉配套辅材' }, before: asAdmin },
      { name: '只记一笔，继续跟进', params: { enterpriseId: '200001' }, body: { outcome: 'FOLLOW_UP', note: '电话没有打通，下周再联系' }, before: asAdmin },
      { name: '没有写说明', params: { enterpriseId: '200001' }, body: { outcome: 'EXPLAINED', note: ' ' }, before: asAdmin, error: 3786 },
    ],
  })
}
