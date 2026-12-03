/* 价格上传开关、范围、清除（T-M2-05）的 mock：下游经销端“上传设置”页（PG-D05）的“价格与金额上传”区块的九个接口。页面是 T-M2-23 的。
 *
 * 规则照后端（backend/README.md“价格上传与字段丢弃”），状态机是 PRD 04 的 SM-11：
 *   - 默认关闭。开启要确认《价格数据授权条款》（3972）；“仅用于本企业自查与行业对标”本版暂未开放（3973）；
 *   - 关着的时候不能改范围和口径默认值（3974），不能再关、不能改用途（3970）；开着的时候不能再开（3970）；
 *   - 范围里的大类只能是受理范围内的钢材大类，品牌要在品牌字典里，品名只看写法，仓库是 ERP 自己的编码（3975）；
 *   - 和现在的一样不用保存（3976）；清除范围和日期要配得上、日期不晚于今天（3978）；
 *   - 只经营非钢材的企业没有这一块（applicable 是 false，六个修改接口都是 3979）；
 *   - 只有企业管理员看得到、改得了（权限表“价格上传开关、范围、清除”一行），别的下游角色九个接口都是 1102。
 *
 * 示例数据：开始时是关闭（和后端一样，价格上传默认关闭，没有变更记录）。要看“已开启”的样子用 setPriceUploadMockOpened：
 * 照抄原型页面 docs/prototype/downstream/upload-settings.html 的页面脚本（2026-10-20 09:12 开启、参与披露，
 * 范围是建筑钢材、热轧板卷里品牌为东岳、金江的；两条变更记录）。这些数据只写在那个页面文件里，proto() 取不到，所以抄在这里。
 *
 * 和原型页面不一样的地方（规则以后端为准）：
 *   - 原型的范围里放的是名称；接口里是编码（大类编码、品名编码、品牌编码、ERP 的仓库编码），和上传条件规则用的是同一套，
 *     名称由页面拿字典去配；
 *   - 原型的变更记录文字是页面拼的；接口返回后端写好的一句话说明，改范围、改口径的记录另带改成了什么；
 *   - 原型的“查看价格与金额”权限成员一块不在这九个接口里（不是 T-M2-05 的交付项）；
 *   - 清除请求只有登记和状态，不返回清了多少行；mock 里提交的请求停在 REQUESTED（后端在没有接上数据处理服务以前也是）。
 * 开启、关闭、修改会改这里的内存状态，刷新页面就恢复。 */
import type {
  PricePurge,
  PriceUploadChange,
  PriceUploadDefaults,
  PriceUploadScope,
  PriceUploadStatus,
  PriceUploadView,
} from '@/api/sdp-downstream-api'
import type { OperationTypes } from '@/api/operations'
import { ROLE, type RoleCode } from '@/config/roles'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'
import { readMockSession, writeMockSession } from '../session-state'
import { mockSessionOf } from './session'

const NOT_LOGGED_IN = '未登录或登录已失效'
const FORBIDDEN = '没有权限执行该操作'

/** 受理范围内的钢材大类（种子主数据的大类编码）；非钢材的大类不能放进范围 */
const STEEL_CATEGORIES = ['CONSTRUCTION_STEEL', 'HOT_ROLLED_COIL', 'MEDIUM_PLATE', 'COLD_ROLLED_COATED', 'PIPE', 'SECTION_STEEL', 'SPECIAL_STEEL', 'STAINLESS_STEEL']
/** 品牌字典里有的品牌编码：无品牌、东岳、金江 */
const BRANDS = ['730000', '730001', '730002']

const MAX_CATEGORIES = 50
const MAX_VALUES = 100
const MAX_VALUE_LENGTH = 64

interface MockState {
  status: PriceUploadStatus
  scope: PriceUploadScope
  defaults: PriceUploadDefaults
  termsConfirmedAt?: string
  openedAt?: string
  openedByName?: string
  closedAt?: string
}

let state: MockState | null = null
let changes: PriceUploadChange[] = []
let purges: PricePurge[] = []
let seq = 0
let role: RoleCode | null = null
let nonSteelOnly = false

const today = (): string => proto<string>('M.TODAY')
const me = (): string => mockSessionOf('downstream').userName
const now = (): string => `${today()}T14:30:${String(seq % 60).padStart(2, '0')}+08:00`
const nextId = (): string => String(7650000000000001000n + BigInt(++seq))

const emptyScope = (): PriceUploadScope => ({ categories: [], products: [], mills: [], warehouses: [] })
const initialDefaults = (): PriceUploadDefaults => ({ taxIncluded: true, priceTerm: 'EX_WAREHOUSE', weightMode: 'THEORETICAL' })

/** 还原成示例数据开始时的样子：关闭，没有变更记录，身份照会话，企业经营钢材 */
export function resetPriceUploadMock(): void {
  state = { status: 'OFF', scope: emptyScope(), defaults: initialDefaults() }
  changes = []
  purges = []
  seq = 0
  role = null
  nonSteelOnly = false
}

/** 换成原型“已开启”的样子：2026-10-20 开启、参与披露，范围是建筑钢材、热轧板卷里品牌为东岳、金江的 */
export function setPriceUploadMockOpened(): void {
  resetPriceUploadMock()
  const scope: PriceUploadScope = { categories: ['CONSTRUCTION_STEEL', 'HOT_ROLLED_COIL'], products: [], mills: ['730001', '730002'], warehouses: [] }
  state = {
    status: 'ON_SHARE',
    scope,
    defaults: initialDefaults(),
    termsConfirmedAt: '2026-10-20T09:12:00+08:00',
    openedAt: '2026-10-20T09:12:00+08:00',
    openedByName: me(),
  }
  changes = [
    { changeId: '7650000000000000002', type: 'SCOPE', summary: '上传范围改为：大类 2 个、品名 不限、品牌 2 个、仓库 不限', scope, changedAt: '2026-10-20T09:14:00+08:00', operatorName: me() },
    { changeId: '7650000000000000001', type: 'SWITCH', summary: '开启价格上传（参与对上游的聚合披露）', changedAt: '2026-10-20T09:12:00+08:00', operatorName: me() },
  ]
}

/** 按哪个下游角色调这九个接口。null 是照会话里的角色（示例身份是企业管理员） */
export function setPriceUploadMockRole(next: RoleCode | null): void {
  role = next
}

/** 当前企业是不是只经营非钢材（没有价格上传这一块） */
export function setPriceUploadMockNonSteelOnly(value: boolean): void {
  nonSteelOnly = value
}

function current(): MockState {
  if (!state) resetPriceUploadMock()
  return state!
}

/** 九个接口都要：登录了、在下游经销端、是企业管理员 */
function requireAdmin(): void {
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, NOT_LOGGED_IN)
  if (s.portal !== 'downstream') throw mockError(1102, FORBIDDEN)
  const roleNow = role ?? (mockSessionOf('downstream').roles[0] as RoleCode)
  if (roleNow !== ROLE.DN_ADMIN) throw mockError(1102, FORBIDDEN)
}

/** 六个修改接口还要：企业有价格上传这一块 */
function requireApplicable(): void {
  requireAdmin()
  if (nonSteelOnly) throw mockError(3979, '只经营非钢材的企业没有价格上传设置', 409)
}

function view(): PriceUploadView {
  const s = current()
  const v: PriceUploadView = {
    status: s.status,
    enabled: s.status !== 'OFF',
    scope: s.scope,
    defaults: s.defaults,
    applicable: !nonSteelOnly,
    selfUsageAvailable: false,
    canOperate: true,
  }
  if (s.status === 'ON_SHARE') v.usage = 'SHARE'
  if (s.status === 'ON_SELF') v.usage = 'SELF'
  if (s.termsConfirmedAt) v.termsConfirmedAt = s.termsConfirmedAt
  if (s.openedAt) v.openedAt = s.openedAt
  if (s.openedByName) v.openedByName = s.openedByName
  if (s.closedAt) v.closedAt = s.closedAt
  return v
}

const invalidScope = (): never => {
  throw mockError(3975, '价格上传范围里有不对的取值')
}

/** 和后端一样：去掉两头的空白、去重、排序；写法不对、大类和品牌字典里没有的拒绝 */
function normalizedScope(input: PriceUploadScope): PriceUploadScope {
  const clean = (values: string[], max: number, pattern: RegExp): string[] => {
    if (!Array.isArray(values) || values.length > max) return invalidScope()
    const out = [...new Set(values.map((v) => (typeof v === 'string' ? v.trim() : '')))].sort()
    if (out.some((v) => !v || v.length > MAX_VALUE_LENGTH || !pattern.test(v))) return invalidScope()
    return out
  }
  const scope: PriceUploadScope = {
    categories: clean(input.categories, MAX_CATEGORIES, /^[A-Z][A-Z0-9_]{0,63}$/),
    products: clean(input.products, MAX_VALUES, /^[1-9][0-9]{0,18}$/),
    mills: clean(input.mills, MAX_VALUES, /^[1-9][0-9]{0,18}$/),
    // eslint-disable-next-line no-control-regex
    warehouses: clean(input.warehouses, MAX_VALUES, /^[^\u0000-\u001f\u007f]+$/),
  }
  if (scope.categories.some((c) => !STEEL_CATEGORIES.includes(c)) || scope.mills.some((m) => !BRANDS.includes(m))) return invalidScope()
  return scope
}

const sameScope = (a: PriceUploadScope, b: PriceUploadScope): boolean => JSON.stringify(a) === JSON.stringify(b)
const sameDefaults = (a: PriceUploadDefaults, b: PriceUploadDefaults): boolean =>
  a.taxIncluded === b.taxIncluded && a.priceTerm === b.priceTerm && a.weightMode === b.weightMode

const countText = (values: string[]): string => (values.length ? `${values.length} 个` : '不限')
function scopeSummary(scope: PriceUploadScope): string {
  if (!scope.categories.length && !scope.products.length && !scope.mills.length && !scope.warehouses.length) return '上传范围改为：不限'
  return `上传范围改为：大类 ${countText(scope.categories)}、品名 ${countText(scope.products)}、品牌 ${countText(scope.mills)}、仓库 ${countText(scope.warehouses)}`
}
const defaultsSummary = (d: PriceUploadDefaults): string =>
  `口径默认值改为：${d.taxIncluded ? '含税' : '不含税'}、${d.priceTerm === 'DELIVERED' ? '送到价' : '仓库自提价'}、${d.weightMode === 'SCALE' ? '磅计' : '理计'}`

function record(type: PriceUploadChange['type'], summary: string, extra: Partial<PriceUploadChange> = {}): void {
  changes.unshift({ changeId: nextId(), type, summary, ...extra, changedAt: now(), operatorName: me() })
}

function newPurge(range: PricePurge['range'], beforeDate?: string): PricePurge {
  const purge: PricePurge = { requestId: nextId(), range, status: 'REQUESTED', requestedAt: now(), requestedByName: me() }
  if (beforeDate) purge.beforeDate = beforeDate
  purges.unshift(purge)
  return purge
}

function page<T>(rows: T[], cursor: string | undefined, pageSize: number | undefined): { items: T[]; nextCursor?: string } {
  const size = pageSize ?? 20
  if (!Number.isInteger(size) || size < 1 || size > 100) throw mockError(2003, '请求参数格式不正确：pageSize')
  const from = cursor === undefined ? 0 : Number(cursor)
  if (!Number.isInteger(from) || from < 0) throw mockError(2003, '分页游标无效')
  const result: { items: T[]; nextCursor?: string } = { items: rows.slice(from, from + size) }
  if (from + size < rows.length) result.nextCursor = String(from + size)
  return result
}

const asAdmin = (): void => {
  resetPriceUploadMock()
  writeMockSession({ loggedIn: true, portal: 'downstream' })
}
const asOpened = (): void => {
  asAdmin()
  setPriceUploadMockOpened()
}
const asRole = (next: RoleCode) => (): void => {
  asAdmin()
  setPriceUploadMockRole(next)
}
const asNonSteel = (): void => {
  asAdmin()
  setPriceUploadMockNonSteelOnly(true)
}
const loggedOut = (): void => {
  writeMockSession({ loggedIn: false })
}
const asUpstream = (): void => {
  writeMockSession({ loggedIn: true, portal: 'upstream' })
}

export function priceUploadMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('getDownstreamPriceUpload', {
    handler() {
      requireAdmin()
      return view()
    },
    examples: [
      { name: '默认关闭：从来没有设过', before: asAdmin },
      { name: '已开启：参与披露，有范围', before: asOpened },
      { name: '只经营非钢材的企业：没有这一块', before: asNonSteel },
      { name: '数据管理员看不到', before: asRole(ROLE.DN_DATA), error: 1102 },
      { name: '没有登录', before: loggedOut, error: 1101 },
      { name: '上游厂家端的人拿不到', before: asUpstream, error: 1102 },
    ],
  })

  mocks.define('openDownstreamPriceUpload', {
    handler({ body }) {
      requireApplicable()
      if (body.termsConfirmed !== true) throw mockError(3972, '开启价格上传须先阅读并确认《价格数据授权条款》')
      if (body.usage === 'SELF') throw mockError(3973, '“仅用于本企业自查与行业对标”暂未开放', 409)
      const s = current()
      if (s.status !== 'OFF') throw mockError(3970, '价格上传当前的状态不允许这个操作', 409)
      if (body.scope) s.scope = normalizedScope(body.scope)
      if (body.defaults) s.defaults = { ...body.defaults }
      const at = now()
      s.status = 'ON_SHARE'
      s.termsConfirmedAt = at
      s.openedAt = at
      s.openedByName = me()
      delete s.closedAt
      record('SWITCH', '开启价格上传（参与对上游的聚合披露）')
      return view()
    },
    examples: [
      { name: '确认条款后开启，范围不限', body: { termsConfirmed: true, usage: 'SHARE' }, before: asAdmin },
      {
        name: '开启时带范围和口径默认值',
        body: {
          termsConfirmed: true,
          usage: 'SHARE',
          scope: { categories: ['CONSTRUCTION_STEEL', 'HOT_ROLLED_COIL'], products: [], mills: ['730001', '730002'], warehouses: ['WH01'] },
          defaults: { taxIncluded: false, priceTerm: 'DELIVERED', weightMode: 'SCALE' },
        },
        before: asAdmin,
      },
      { name: '没有确认条款', body: { termsConfirmed: false, usage: 'SHARE' }, before: asAdmin, error: 3972 },
      { name: '仅自查与对标暂未开放', body: { termsConfirmed: true, usage: 'SELF' }, before: asAdmin, error: 3973 },
      { name: '已经开启了', body: { termsConfirmed: true, usage: 'SHARE' }, before: asOpened, error: 3970 },
      { name: '只经营非钢材的企业', body: { termsConfirmed: true, usage: 'SHARE' }, before: asNonSteel, error: 3979 },
      { name: '接口对接员不能开', body: { termsConfirmed: true, usage: 'SHARE' }, before: asRole(ROLE.DN_INTEGRATOR), error: 1102 },
    ],
  })

  mocks.define('closeDownstreamPriceUpload', {
    handler({ body }) {
      requireApplicable()
      const s = current()
      if (s.status === 'OFF') throw mockError(3970, '价格上传当前的状态不允许这个操作', 409)
      s.status = 'OFF'
      s.closedAt = now()
      const result: OperationTypes['closeDownstreamPriceUpload']['data'] = { setting: view() }
      if (body.purgeUploaded === true) {
        record('SWITCH', '关闭价格上传，并清除已上传的价格与金额（全部）')
        result.purge = newPurge('ALL')
      } else {
        record('SWITCH', '关闭价格上传')
      }
      return result
    },
    examples: [
      { name: '关闭，已上传的价格保留', body: {}, before: asOpened },
      { name: '关闭并清除已上传的价格', body: { purgeUploaded: true }, before: asOpened },
      { name: '本来就是关闭的', body: {}, before: asAdmin, error: 3970 },
      { name: '只读成员不能关', body: {}, before: asRole(ROLE.DN_READONLY), error: 1102 },
    ],
  })

  mocks.define('changeDownstreamPriceUploadUsage', {
    handler({ body }) {
      requireApplicable()
      if (body.usage === 'SELF') throw mockError(3973, '“仅用于本企业自查与行业对标”暂未开放', 409)
      // 本版只有“参与披露”一种用途能选：关着的不能改，开着的已经是它
      throw mockError(3970, '价格上传当前的状态不允许这个操作', 409)
    },
    examples: [
      { name: '仅自查与对标暂未开放', body: { usage: 'SELF' }, before: asOpened, error: 3973 },
      { name: '已经是参与披露', body: { usage: 'SHARE' }, before: asOpened, error: 3970 },
      { name: '关着的时候不能改用途', body: { usage: 'SHARE' }, before: asAdmin, error: 3970 },
    ],
  })

  mocks.define('changeDownstreamPriceUploadScope', {
    handler({ body }) {
      requireApplicable()
      const s = current()
      if (s.status === 'OFF') throw mockError(3974, '价格上传没有开启，不能修改范围和口径默认值', 409)
      const scope = normalizedScope(body)
      if (sameScope(scope, s.scope)) throw mockError(3976, '和现在的设置相同，无需保存')
      s.scope = scope
      record('SCOPE', scopeSummary(scope), { scope })
      return view()
    },
    examples: [
      { name: '只带管材、东岳、一个仓库的价格', body: { categories: ['PIPE'], products: ['700501'], mills: ['730001'], warehouses: ['WH01'] }, before: asOpened },
      { name: '改成不限', body: { categories: [], products: [], mills: [], warehouses: [] }, before: asOpened },
      { name: '和现在的范围一样', body: { categories: ['HOT_ROLLED_COIL', 'CONSTRUCTION_STEEL'], products: [], mills: ['730002', '730001'], warehouses: [] }, before: asOpened, error: 3976 },
      { name: '非钢材的大类不能放进范围', body: { categories: ['AUX_MATERIAL'], products: [], mills: [], warehouses: [] }, before: asOpened, error: 3975 },
      { name: '品牌字典里没有的品牌', body: { categories: [], products: [], mills: ['739999'], warehouses: [] }, before: asOpened, error: 3975 },
      { name: '没有开启不能改范围', body: { categories: ['PIPE'], products: [], mills: [], warehouses: [] }, before: asAdmin, error: 3974 },
    ],
  })

  mocks.define('changeDownstreamPriceUploadDefaults', {
    handler({ body }) {
      requireApplicable()
      const s = current()
      if (s.status === 'OFF') throw mockError(3974, '价格上传没有开启，不能修改范围和口径默认值', 409)
      if (sameDefaults(body, s.defaults)) throw mockError(3976, '和现在的设置相同，无需保存')
      s.defaults = { taxIncluded: body.taxIncluded, priceTerm: body.priceTerm, weightMode: body.weightMode }
      record('DEFAULTS', defaultsSummary(s.defaults), { defaults: s.defaults })
      return view()
    },
    examples: [
      { name: '改成不含税、送到价、磅计', body: { taxIncluded: false, priceTerm: 'DELIVERED', weightMode: 'SCALE' }, before: asOpened },
      { name: '和现在的一样', body: { taxIncluded: true, priceTerm: 'EX_WAREHOUSE', weightMode: 'THEORETICAL' }, before: asOpened, error: 3976 },
      { name: '没有开启不能改口径', body: { taxIncluded: false, priceTerm: 'DELIVERED', weightMode: 'SCALE' }, before: asAdmin, error: 3974 },
    ],
  })

  mocks.define('listDownstreamPriceUploadChanges', {
    handler({ params }) {
      requireAdmin()
      current()
      return page(changes, params.cursor, params.pageSize)
    },
    examples: [
      { name: '默认关闭：没有变更记录', before: asAdmin },
      { name: '已开启：开关、范围各一条，新的在前', before: asOpened },
      { name: '一页一条，还有下一页', params: { pageSize: 1 }, before: asOpened },
      { name: '一页的大小超出范围', params: { pageSize: 500 }, before: asOpened, error: 2003 },
      { name: '数据管理员看不到', before: asRole(ROLE.DN_DATA), error: 1102 },
    ],
  })

  mocks.define('listDownstreamPricePurges', {
    handler({ params }) {
      requireAdmin()
      current()
      return page(purges, params.cursor, params.pageSize)
    },
    examples: [
      { name: '没有提交过清除', before: asOpened },
      {
        name: '提交过两次',
        before: () => {
          asOpened()
          newPurge('ALL')
          newPurge('BEFORE_DATE', '2026-11-01')
        },
      },
      { name: '游标无效', params: { cursor: 'xyz' }, before: asOpened, error: 2003 },
    ],
  })

  mocks.define('submitDownstreamPricePurge', {
    handler({ body }) {
      requireApplicable()
      current()
      const dated = body.range === 'BEFORE_DATE'
      if (dated !== (body.beforeDate !== undefined)) throw mockError(3978, '清除范围不对')
      if (dated && !/^\d{4}-\d{2}-\d{2}$/.test(body.beforeDate!)) throw mockError(2003, '请求参数格式不正确：beforeDate')
      if (dated && body.beforeDate! > today()) throw mockError(3978, '清除范围不对')
      const purge = newPurge(body.range, body.beforeDate)
      record('PURGE', dated ? `清除已上传的价格与金额（业务日期早于 ${body.beforeDate} 的）` : '清除已上传的价格与金额（全部）')
      return purge
    },
    examples: [
      { name: '清除全部已上传的价格', body: { range: 'ALL' }, before: asOpened },
      { name: '清除指定业务日期之前的', body: { range: 'BEFORE_DATE', beforeDate: '2026-11-01' }, before: asOpened },
      { name: '关着的时候也可以提交', body: { range: 'ALL' }, before: asAdmin },
      { name: '指定日期之前却没有给日期', body: { range: 'BEFORE_DATE' }, before: asOpened, error: 3978 },
      { name: '日期晚于今天', body: { range: 'BEFORE_DATE', beforeDate: '2027-01-01' }, before: asOpened, error: 3978 },
      { name: '只经营非钢材的企业', body: { range: 'ALL' }, before: asNonSteel, error: 3979 },
    ],
  })
}
