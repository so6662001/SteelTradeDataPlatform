/* 平台运营后台“企业管理”页（PG-O02）里运营能操作的部分的 mock（T-M1-12）：状态管理、限流配额调整、关联企业维护。
 *
 * 企业和购买主体用的是 ./admin-enterprises 里那一份示例数据（和原型的企业管理页同一份），这里不另造。
 * 操作会改这份数据里的板块状态，所以暂停、恢复以后，列表和详情（listAdminEnterprises、getAdminEnterprise）上的状态跟着变；
 * 详情里“是谁暂停的”“状态版本号”那两个 mock 是按状态推出来的，不跟着这里走，以本文件的 getEnterpriseOpsPanel 为准。
 *
 * 和原型页面不一样的地方（规则以后端为准，逐处写明）：
 * - 原型点了按钮只弹一个确认框；这里和后端一样，暂停、恢复、办理退出、调整配额都必须写依据。
 * - 原型的“办理退出”对任何没退出的企业都能点；后端只给已经申请退出、冷静期已满的企业办结。原型的列表里没有
 *   “退出冷静期”的示例企业，所以这里平时没有哪家企业能办理退出，只有示例请求里临时造了一家。
 * - 原型的限流配额写的是“默认 600 次/分钟”；后端的默认值取自参数中心（每秒 20 次，也就是每分钟 1200 次；单批 1000 行）。
 *   原型里每家企业现在的配额值写在页面脚本里，取不到，这里都从默认值起。
 * - 原型登记关联关系以后直接生效；后端是登记以后待复核，另一个人复核通过才生效。mock 里只有一个运营身份，
 *   自己登记的自己复核不了（3677），只能撤回；示例请求里临时造了一条别人登记的。
 * - 后端的“运营暂停板块服务”有开关，默认不启用；这里按已启用来回，页面才看得到完整的流程。 */
import type {
  BuyerAffiliationBasis,
  EnterpriseOpsAffiliateRole,
  EnterpriseOpsAffiliation,
  EnterpriseOpsPanel,
  EnterpriseOpsQuota,
  EnterpriseOpsStatus,
  EnterpriseOpsStatusAction,
  EnterpriseOpsStatusChange,
  EnterpriseSectorStatus,
} from '@/api/sdp-biz-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'
import { readMockSession, writeMockSession } from '../session-state'
import { prototypeEnterprisePage } from './admin-enterprises'

type MockEnterprise = ReturnType<typeof prototypeEnterprisePage>['enterprises'][number]
type MockBuyer = ReturnType<typeof prototypeEnterprisePage>['buyers'][number]

/** 一家企业在状态管理里多出来的东西；没有操作过的企业没有 */
interface StatusExtra {
  version: number
  changedAt: string
  pausedBy?: 'ENTERPRISE' | 'OPERATOR'
  exitRequestedAt?: string
  coolingOffEndsAt?: string
}

interface QuotaRow {
  rate?: number
  batch?: number
  version: number
  updatedAt: string
}

/* 取值范围照原型的输入框；默认值照后端（参数中心的每秒 20 次乘 60、单批 1000 行） */
const RATE_MIN = 60
const RATE_MAX = 6000
const BATCH_MIN = 500
const BATCH_MAX = 5000
const DEFAULT_RATE = 1200
const DEFAULT_BATCH = 1000
const REASON_MAX = 500
const COOLING_OFF_DAYS = 7
const DAY_MS = 86400000

/* mock 里现在登录的运营和“另一个运营”的用户标识 */
const SELF = 'op-1'
const OTHER = 'op-2'

let statusExtra = new Map<string, StatusExtra>()
let changes = new Map<string, EnterpriseOpsStatusChange[]>()
let quotas = new Map<string, QuotaRow>()
/* 这里登记、改过的关联关系，按关系标识。示例数据里原有的（都已生效）不在里面，解除它们的时候才放进来 */
let affiliations = new Map<string, EnterpriseOpsAffiliation & { registeredBy: string }>()
/* 示例数据开始时的样子（各家企业的板块状态和关联集团、各购买主体的成员），还原用 */
interface Initial {
  enterprises: Map<string, { status: EnterpriseSectorStatus; groupId?: string }>
  members: Map<string, MockBuyer['members']>
}
let initial: Initial | null = null
let seq = 0

const today = (): string => proto<string>('M.TODAY')
const atMidnight = (date: string): string => `${date}T00:00:00+08:00`
/** mock 的“现在”：原型的“今天”上午十点 */
const now = (): string => `${today()}T10:00:00+08:00`
const daysBefore = (days: number): string => atMidnight(new Date(Date.parse(atMidnight(today())) - days * DAY_MS + 8 * 3600000).toISOString().slice(0, 10))

/** 示例数据，第一次用的时候记下它开始时的样子 */
function pageData(): ReturnType<typeof prototypeEnterprisePage> {
  const page = prototypeEnterprisePage()
  initial ??= {
    enterprises: new Map(page.enterprises.map((e) => [e.id, { status: e.status, groupId: e.groupId }])),
    members: new Map(page.buyers.map((b) => [b.id, [...b.members]])),
  }
  return page
}

/** 把操作过的都还原成示例数据原来的样子（示例请求之间互不影响用） */
export function resetEnterpriseOpsMock(): void {
  const page = pageData()
  for (const e of page.enterprises) {
    const was = initial!.enterprises.get(e.id)
    if (!was) continue
    e.status = was.status
    if (was.groupId === undefined) delete e.groupId
    else e.groupId = was.groupId
  }
  for (const b of page.buyers) b.members = [...(initial!.members.get(b.id) ?? b.members)]
  statusExtra = new Map()
  changes = new Map()
  quotas = new Map()
  affiliations = new Map()
  seq = 0
}

function requireOperator(): void {
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, '未登录或登录已失效，请重新登录')
  if (s.portal !== 'admin') throw mockError(1102, '没有权限执行该操作')
}

function enterpriseOf(id: string): MockEnterprise {
  const found = pageData().enterprises.find((e) => e.id === id)
  if (!found) throw mockError(3660, '企业还没有板块档案', 404)
  return found
}

function buyerOf(id: string | undefined): MockBuyer | undefined {
  return pageData().buyers.find((b) => b.id === id)
}

function reasonOf(text: string | undefined, required: boolean): string | undefined {
  const reason = text?.trim()
  if (!reason) {
    if (required) throw mockError(3665, '须写明依据')
    return undefined
  }
  if (reason.length > REASON_MAX) throw mockError(2003, `依据或说明最长 ${REASON_MAX} 个字符`)
  return reason
}

/* 原型没有状态版本号、状态变化时间：没操作过的企业按“走到这个状态最少要变几次”给，时间用入驻日期（和 ./admin-enterprises 一样） */
const BASE_VERSION: Record<EnterpriseSectorStatus, number> = { ONBOARDING: 1, NORMAL: 2, PAUSED: 3, EXITING: 3, EXITED: 4 }

function extraOf(e: MockEnterprise): StatusExtra {
  const extra = statusExtra.get(e.id)
  if (extra) return extra
  const base: StatusExtra = { version: BASE_VERSION[e.status], changedAt: atMidnight(e.joined) }
  /* 示例数据里已暂停的都当作企业自己暂停的；已退出的按冷静期 7 天、到今天结束 */
  if (e.status === 'PAUSED') base.pausedBy = 'ENTERPRISE'
  if (e.status === 'EXITED') {
    base.exitRequestedAt = daysBefore(COOLING_OFF_DAYS)
    base.coolingOffEndsAt = atMidnight(today())
  }
  return base
}

function actionsOf(e: MockEnterprise, extra: StatusExtra): EnterpriseOpsStatusAction[] {
  if (e.status === 'NORMAL') return ['PAUSE']
  if (e.status === 'PAUSED' && extra.pausedBy === 'OPERATOR') return ['RESUME']
  if (e.status === 'EXITING' && extra.coolingOffEndsAt !== undefined && Date.parse(extra.coolingOffEndsAt) <= Date.parse(now())) return ['COMPLETE_EXIT']
  return []
}

function statusOf(e: MockEnterprise): EnterpriseOpsStatus {
  const extra = extraOf(e)
  const status: EnterpriseOpsStatus = {
    sectorStatus: e.status,
    statusVersion: extra.version,
    statusChangedAt: extra.changedAt,
    availableActions: actionsOf(e, extra),
    operatorPauseEnabled: true,
  }
  if (extra.pausedBy) status.pausedBy = extra.pausedBy
  if (extra.exitRequestedAt) status.exitRequestedAt = extra.exitRequestedAt
  if (extra.coolingOffEndsAt) status.coolingOffEndsAt = extra.coolingOffEndsAt
  return status
}

/** 没操作过的企业的状态变更记录：原型没有，按它开始时的状态推出最少的几步，时间都用入驻日期 */
function baseChanges(e: MockEnterprise): EnterpriseOpsStatusChange[] {
  pageData()
  const was = initial?.enterprises.get(e.id)?.status ?? e.status
  const at = atMidnight(e.joined)
  const list: EnterpriseOpsStatusChange[] = [{ statusVersion: 1, transition: 'ADMIT', toStatus: 'ONBOARDING', actor: 'OPERATOR', actorUserId: OTHER, occurredAt: at }]
  if (was === 'ONBOARDING') return list
  list.push({ statusVersion: 2, transition: 'FIRST_VALID_REPORT', fromStatus: 'ONBOARDING', toStatus: 'NORMAL', actor: 'SYSTEM', occurredAt: at })
  if (was === 'PAUSED') list.push({ statusVersion: 3, transition: 'PAUSE', fromStatus: 'NORMAL', toStatus: 'PAUSED', actor: 'ENTERPRISE', occurredAt: at })
  if (was === 'EXITING' || was === 'EXITED') {
    list.push({ statusVersion: 3, transition: 'REQUEST_EXIT', fromStatus: 'NORMAL', toStatus: 'EXITING', actor: 'ENTERPRISE', occurredAt: daysBefore(COOLING_OFF_DAYS) })
  }
  if (was === 'EXITED') list.push({ statusVersion: 4, transition: 'COMPLETE_EXIT', fromStatus: 'EXITING', toStatus: 'EXITED', actor: 'SYSTEM', occurredAt: atMidnight(today()) })
  return list
}

/** 一家企业的状态变更记录，旧的在前 */
function changesOf(e: MockEnterprise): EnterpriseOpsStatusChange[] {
  return [...baseChanges(e), ...(changes.get(e.id) ?? [])]
}

/** 运营做了一次状态变更：改示例数据里的状态，记一条变更记录 */
function transit(e: MockEnterprise, transition: 'PAUSE' | 'RESUME' | 'COMPLETE_EXIT', to: EnterpriseSectorStatus, reason: string): EnterpriseOpsStatus {
  const before = extraOf(e)
  const next: StatusExtra = { version: before.version + 1, changedAt: now() }
  if (transition === 'PAUSE') next.pausedBy = 'OPERATOR'
  if (transition === 'COMPLETE_EXIT') {
    next.exitRequestedAt = before.exitRequestedAt
    next.coolingOffEndsAt = before.coolingOffEndsAt
  }
  const record: EnterpriseOpsStatusChange = { statusVersion: next.version, transition, fromStatus: e.status, toStatus: to, actor: 'OPERATOR', actorUserId: SELF, reason, occurredAt: now() }
  changes.set(e.id, [...(changes.get(e.id) ?? []), record])
  statusExtra.set(e.id, next)
  e.status = to
  return statusOf(e)
}

function quotaOf(id: string): EnterpriseOpsQuota {
  const row = quotas.get(id)
  const quota: EnterpriseOpsQuota = {
    ratePerMinute: row?.rate ?? DEFAULT_RATE,
    batchMaxRows: row?.batch ?? DEFAULT_BATCH,
    rateCustomized: row?.rate !== undefined,
    batchCustomized: row?.batch !== undefined,
    defaultRatePerMinute: DEFAULT_RATE,
    defaultBatchMaxRows: DEFAULT_BATCH,
    minRatePerMinute: RATE_MIN,
    maxRatePerMinute: RATE_MAX,
    minBatchMaxRows: BATCH_MIN,
    maxBatchMaxRows: BATCH_MAX,
    quotaVersion: row?.version ?? 0,
  }
  if (row) quota.updatedAt = row.updatedAt
  return quota
}

/** 关系标识：示例数据里原有的是“购买主体编号-企业编号”（和 ./admin-enterprises 一样）；这里新登记的是 M 加序号 */
const baseMemberId = (buyerId: string, enterpriseId: string): string => `${buyerId}-${enterpriseId}`

/** 示例数据里原有的一条已生效的关联关系；企业没有归并在集团下时没有 */
function baseAffiliation(e: MockEnterprise): (EnterpriseOpsAffiliation & { registeredBy: string }) | undefined {
  const buyer = buyerOf(e.groupId)
  if (!buyer) return undefined
  return {
    memberId: baseMemberId(buyer.id, e.id),
    buyerId: buyer.id,
    buyerName: buyer.name,
    enterpriseId: e.id,
    enterpriseName: e.name,
    role: 'AFFILIATED_TRADER',
    /* 原型写的来源是“企业申报，运营核实” */
    basis: 'SELF_DECLARED',
    status: 'ACTIVE',
    registeredAt: atMidnight(e.joined),
    registeredBySelf: false,
    reviewedAt: atMidnight(e.joined),
    registeredBy: OTHER,
  }
}

const viewOf = (a: EnterpriseOpsAffiliation & { registeredBy: string }): EnterpriseOpsAffiliation => {
  const { registeredBy, ...view } = a
  return { ...view, registeredBySelf: registeredBy === SELF }
}

/** 一家企业没结束的关联关系（待复核或已生效） */
function openAffiliationOf(e: MockEnterprise): (EnterpriseOpsAffiliation & { registeredBy: string }) | undefined {
  for (const a of affiliations.values()) if (a.enterpriseId === e.id && (a.status === 'ACTIVE' || a.status === 'PENDING_REVIEW')) return a
  const base = baseAffiliation(e)
  return base && !affiliations.has(base.memberId) ? base : undefined
}

function affiliationById(memberId: string): EnterpriseOpsAffiliation & { registeredBy: string } {
  const changed = affiliations.get(memberId)
  if (changed) return changed
  for (const e of pageData().enterprises) {
    const base = baseAffiliation(e)
    if (base?.memberId === memberId) return base
  }
  throw mockError(3672, '关联关系不存在', 404)
}

function register(e: MockEnterprise, buyer: MockBuyer, role: EnterpriseOpsAffiliateRole, basis: BuyerAffiliationBasis, note: string | undefined, by: string): EnterpriseOpsAffiliation {
  if (openAffiliationOf(e)) throw mockError(3673, '这家企业已经登记在一个购买主体下，须先解除原来的关联关系', 409)
  const created: EnterpriseOpsAffiliation & { registeredBy: string } = {
    memberId: `M${++seq}`,
    buyerId: buyer.id,
    buyerName: buyer.name,
    enterpriseId: e.id,
    enterpriseName: e.name,
    role,
    basis,
    status: 'PENDING_REVIEW',
    registeredAt: now(),
    registeredBySelf: by === SELF,
    registeredBy: by,
  }
  const text = reasonOf(note, false)
  if (text) created.note = text
  affiliations.set(created.memberId, created)
  /* 和后端一样：待复核的登记在购买主体的详情里看得到（排在最后），复核通过以前不算归并 */
  buyer.members.push({ enterpriseId: e.id, name: e.name, role, identities: ['DOWNSTREAM'], memberId: created.memberId, registered: today(), pending: true })
  return viewOf(created)
}

/** 待复核的登记作废了（复核不通过、撤回）：从购买主体的成员里拿掉 */
function dropPending(a: EnterpriseOpsAffiliation): void {
  const buyer = buyerOf(a.buyerId)
  if (buyer) buyer.members = buyer.members.filter((m) => m.memberId !== a.memberId)
}

/** 已生效的归并在 ./admin-enterprises 的示例数据里是企业上的“关联集团”和购买主体的成员，生效、解除时一起改 */
function applyGrouping(a: EnterpriseOpsAffiliation, active: boolean): void {
  const e = pageData().enterprises.find((x) => x.id === a.enterpriseId)
  const buyer = buyerOf(a.buyerId)
  if (!e || !buyer) return
  buyer.members = buyer.members.filter((m) => m.enterpriseId !== e.id)
  if (active) {
    e.groupId = buyer.id
    buyer.members.push({ enterpriseId: e.id, name: e.name, role: a.role, identities: ['DOWNSTREAM'], memberId: a.memberId, registered: today() })
  } else {
    delete e.groupId
  }
}

/* 示例请求用的准备：都先还原，再切到运营身份 */
const asAdmin = (): void => {
  resetEnterpriseOpsMock()
  writeMockSession({ loggedIn: true, portal: 'admin' })
}

/* 示例经销企业：状态正常，没有归并在集团下。名称和统一社会信用代码（按详情里掩码露出来的几位）写在这里，
 * 示例请求要的是写死的值；它们和示例数据对不对得上，由一致性测试每次核对（对不上示例请求就不成功） */
const EXAMPLE = 'E100000'
const EXAMPLE_NAME = '苏州恒运钢铁贸易有限公司'
const EXAMPLE_CREDIT_CODE = '91320000000000000X'
/* 示例厂家所在的购买主体 */
const EXAMPLE_BUYER = 'U20001'
const EXAMPLE_BUYER_NAME = '东岳钢铁集团有限公司'
/* 示例数据里归并在集团下的一家（和 ./admin-enterprises 的示例用的是同一家） */
const GROUPED = 'E100003'
const GROUPED_MEMBER = 'U20007-E100003'
/* 示例请求里临时造的那条待复核的关联关系的标识：还原以后登记的第一条 */
const SEEDED_MEMBER = 'M1'

/** 临时把一家企业变成“企业自己暂停的” */
function seedPausedByEnterprise(id: string): void {
  const e = enterpriseOf(id)
  const extra = extraOf(e)
  changes.set(id, [{ statusVersion: extra.version + 1, transition: 'PAUSE', fromStatus: e.status, toStatus: 'PAUSED', actor: 'ENTERPRISE', occurredAt: daysBefore(1) }])
  statusExtra.set(id, { version: extra.version + 1, changedAt: daysBefore(1), pausedBy: 'ENTERPRISE' })
  e.status = 'PAUSED'
}

/** 临时造一家在退出冷静期的企业。ended：冷静期满了没有 */
function seedExiting(id: string, ended: boolean): void {
  const e = enterpriseOf(id)
  const extra = extraOf(e)
  const requested = daysBefore(ended ? COOLING_OFF_DAYS + 1 : 1)
  changes.set(id, [{ statusVersion: extra.version + 1, transition: 'REQUEST_EXIT', fromStatus: e.status, toStatus: 'EXITING', actor: 'ENTERPRISE', occurredAt: requested }])
  statusExtra.set(id, { version: extra.version + 1, changedAt: requested, exitRequestedAt: requested, coolingOffEndsAt: new Date(Date.parse(requested) + COOLING_OFF_DAYS * DAY_MS + 8 * 3600000).toISOString().slice(0, 19) + '+08:00' })
  e.status = 'EXITING'
}

/** 临时造一条待复核的关联关系（示例经销企业登记到示例厂家的购买主体下），标识是 SEEDED_MEMBER。by：谁登记的 */
function seedPending(by: string): void {
  const buyer = buyerOf(EXAMPLE_BUYER)
  if (!buyer) throw new Error(`示例数据里没有购买主体 ${EXAMPLE_BUYER}`)
  register(enterpriseOf(EXAMPLE), buyer, 'AFFILIATED_TRADER', 'EQUITY', undefined, by)
}

/** 页面的组件测试用：临时造几种示例数据里平时没有的情形（先调 resetEnterpriseOpsMock 还原） */
export const enterpriseOpsMockSeeds = {
  /** 一家企业变成“企业自己暂停的” */
  pausedByEnterprise: seedPausedByEnterprise,
  /** 一家企业在退出冷静期；ended：冷静期满了没有 */
  exiting: seedExiting,
  /** 示例经销企业登记到示例厂家的购买主体下、待复核；bySelf：是不是现在登录的这个人登记的 */
  pendingAffiliation: (bySelf: boolean): void => seedPending(bySelf ? SELF : OTHER),
}

export function enterpriseOpsMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('getEnterpriseOpsPanel', {
    handler({ params }) {
      requireOperator()
      const e = enterpriseOf(params.enterpriseId)
      const panel: EnterpriseOpsPanel = { enterpriseId: e.id, name: e.name, status: statusOf(e), quota: quotaOf(e.id) }
      const open = openAffiliationOf(e)
      if (open) panel.affiliation = viewOf(open)
      return panel
    },
    examples: [
      { name: '示例经销企业：正常，可以暂停', params: { enterpriseId: EXAMPLE }, before: asAdmin },
      { name: '归并在集团下的关联企业', params: { enterpriseId: GROUPED }, before: asAdmin },
      {
        name: '企业自己暂停的：运营没有能做的操作',
        params: { enterpriseId: EXAMPLE },
        before: () => {
          asAdmin()
          seedPausedByEnterprise(EXAMPLE)
        },
      },
      {
        name: '调整过配额、有一条待复核的关联关系',
        params: { enterpriseId: EXAMPLE },
        before: () => {
          asAdmin()
          quotas.set(EXAMPLE, { rate: 2400, version: 1, updatedAt: now() })
          seedPending(OTHER)
        },
      },
      { name: '没有这家企业', params: { enterpriseId: 'E999999' }, before: asAdmin, error: 3660 },
      { name: '没有登录', params: { enterpriseId: EXAMPLE }, before: () => writeMockSession({ loggedIn: false }), error: 1101 },
      { name: '下游经销端的人拿不到', params: { enterpriseId: EXAMPLE }, before: () => writeMockSession({ loggedIn: true, portal: 'downstream' }), error: 1102 },
    ],
  })

  mocks.define('listEnterpriseOpsStatusChanges', {
    handler({ params }) {
      requireOperator()
      const all = changesOf(enterpriseOf(params.enterpriseId)).reverse()
      const size = params.pageSize ?? 20
      if (!Number.isInteger(size) || size < 1 || size > 100) throw mockError(2003, '请求参数格式不正确：pageSize')
      /* mock 的游标就是从第几条开始 */
      const from = params.cursor === undefined ? 0 : Number(params.cursor)
      if (!Number.isInteger(from) || from < 0) throw mockError(2003, '分页游标无效')
      const items = all.slice(from, from + size)
      return from + size < all.length ? { items, nextCursor: String(from + size) } : { items }
    },
    examples: [
      { name: '示例经销企业的记录', params: { enterpriseId: EXAMPLE }, before: asAdmin },
      { name: '每页 1 条，第二页', params: { enterpriseId: EXAMPLE, cursor: '1', pageSize: 1 }, before: asAdmin },
      {
        name: '运营暂停以后，最新的一条是运营操作的、带依据',
        params: { enterpriseId: EXAMPLE },
        before: () => {
          asAdmin()
          transit(enterpriseOf(EXAMPLE), 'PAUSE', 'PAUSED', '连续断传，按约定暂停')
        },
      },
      { name: '游标不对', params: { enterpriseId: EXAMPLE, cursor: 'x' }, before: asAdmin, error: 2003 },
      { name: '没有这家企业', params: { enterpriseId: 'E999999' }, before: asAdmin, error: 3660 },
      { name: '上游厂家端的人拿不到', params: { enterpriseId: EXAMPLE }, before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })

  mocks.define('pauseEnterpriseOpsSector', {
    handler({ params, body }) {
      requireOperator()
      const e = enterpriseOf(params.enterpriseId)
      const reason = reasonOf(body.reason, true)!
      if (e.status !== 'NORMAL') throw mockError(3662, '企业当前的板块状态不允许这个操作', 409)
      return transit(e, 'PAUSE', 'PAUSED', reason)
    },
    examples: [
      { name: '暂停示例经销企业', params: { enterpriseId: EXAMPLE }, body: { reason: '连续断传，按约定暂停' }, before: asAdmin },
      { name: '没写依据', params: { enterpriseId: EXAMPLE }, body: { reason: '  ' }, before: asAdmin, error: 3665 },
      {
        name: '已经暂停的不能再暂停',
        params: { enterpriseId: EXAMPLE },
        body: { reason: '再暂停一次' },
        before: () => {
          asAdmin()
          transit(enterpriseOf(EXAMPLE), 'PAUSE', 'PAUSED', '连续断传，按约定暂停')
        },
        error: 3662,
      },
      { name: '没有这家企业', params: { enterpriseId: 'E999999' }, body: { reason: '依据' }, before: asAdmin, error: 3660 },
      { name: '下游经销端的人不能操作', params: { enterpriseId: EXAMPLE }, body: { reason: '依据' }, before: () => writeMockSession({ loggedIn: true, portal: 'downstream' }), error: 1102 },
    ],
  })

  mocks.define('resumeEnterpriseOpsSector', {
    handler({ params, body }) {
      requireOperator()
      const e = enterpriseOf(params.enterpriseId)
      const reason = reasonOf(body.reason, true)!
      if (e.status !== 'PAUSED') throw mockError(3662, '企业当前的板块状态不允许这个操作', 409)
      if (extraOf(e).pausedBy !== 'OPERATOR') throw mockError(3666, '这次暂停不是由这一方发起的，不能由这一方恢复', 409)
      return transit(e, 'RESUME', 'NORMAL', reason)
    },
    examples: [
      {
        name: '恢复运营暂停的企业',
        params: { enterpriseId: EXAMPLE },
        body: { reason: '企业已恢复报送' },
        before: () => {
          asAdmin()
          transit(enterpriseOf(EXAMPLE), 'PAUSE', 'PAUSED', '连续断传，按约定暂停')
        },
      },
      {
        name: '企业自己暂停的，运营恢复不了',
        params: { enterpriseId: EXAMPLE },
        body: { reason: '企业来电要求恢复' },
        before: () => {
          asAdmin()
          seedPausedByEnterprise(EXAMPLE)
        },
        error: 3666,
      },
      { name: '正常的企业不用恢复', params: { enterpriseId: EXAMPLE }, body: { reason: '依据' }, before: asAdmin, error: 3662 },
      { name: '没写依据', params: { enterpriseId: EXAMPLE }, body: { reason: '' }, before: asAdmin, error: 3665 },
      { name: '没有登录', params: { enterpriseId: EXAMPLE }, body: { reason: '依据' }, before: () => writeMockSession({ loggedIn: false }), error: 1101 },
    ],
  })

  mocks.define('completeEnterpriseOpsExit', {
    handler({ params, body }) {
      requireOperator()
      const e = enterpriseOf(params.enterpriseId)
      const reason = reasonOf(body.reason, true)!
      if (e.status !== 'EXITING') throw mockError(3662, '企业当前的板块状态不允许这个操作', 409)
      const ends = extraOf(e).coolingOffEndsAt
      if (ends === undefined || Date.parse(ends) > Date.parse(now())) throw mockError(3667, '退出冷静期还没有结束', 409)
      return transit(e, 'COMPLETE_EXIT', 'EXITED', reason)
    },
    examples: [
      {
        name: '冷静期已满，办结退出',
        params: { enterpriseId: EXAMPLE },
        body: { reason: '企业已完成退出流程，明细已停止对外提供' },
        before: () => {
          asAdmin()
          seedExiting(EXAMPLE, true)
        },
      },
      {
        name: '冷静期还没满',
        params: { enterpriseId: EXAMPLE },
        body: { reason: '企业要求尽快退出' },
        before: () => {
          asAdmin()
          seedExiting(EXAMPLE, false)
        },
        error: 3667,
      },
      { name: '没有申请退出的企业，运营不能替它退出', params: { enterpriseId: EXAMPLE }, body: { reason: '依据' }, before: asAdmin, error: 3662 },
      { name: '没写依据', params: { enterpriseId: EXAMPLE }, body: { reason: ' ' }, before: asAdmin, error: 3665 },
      { name: '上游厂家端的人不能操作', params: { enterpriseId: EXAMPLE }, body: { reason: '依据' }, before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })

  mocks.define('adjustEnterpriseOpsQuota', {
    handler({ params, body }) {
      requireOperator()
      const e = enterpriseOf(params.enterpriseId)
      reasonOf(body.reason, true)
      if (!Number.isInteger(body.ratePerMinute) || body.ratePerMinute < RATE_MIN || body.ratePerMinute > RATE_MAX) {
        throw mockError(3682, `每分钟调用上限要在 ${RATE_MIN} 到 ${RATE_MAX} 之间`)
      }
      if (!Number.isInteger(body.batchMaxRows) || body.batchMaxRows < BATCH_MIN || body.batchMaxRows > BATCH_MAX) {
        throw mockError(3682, `单批最大行数要在 ${BATCH_MIN} 到 ${BATCH_MAX} 之间`)
      }
      const current = quotaOf(e.id)
      if (current.ratePerMinute === body.ratePerMinute && current.batchMaxRows === body.batchMaxRows) throw mockError(3684, '限流配额和现在的取值一样，没有变化', 409)
      /* 和后端一样：填的值等于平台默认值，就是让这一项跟随默认值 */
      const row: QuotaRow = { version: current.quotaVersion + 1, updatedAt: now() }
      if (body.ratePerMinute !== DEFAULT_RATE) row.rate = body.ratePerMinute
      if (body.batchMaxRows !== DEFAULT_BATCH) row.batch = body.batchMaxRows
      quotas.set(e.id, row)
      return quotaOf(e.id)
    },
    examples: [
      { name: '历史数据集中补传，调高', params: { enterpriseId: EXAMPLE }, body: { ratePerMinute: 2400, batchMaxRows: 5000, reason: '历史数据集中补传' }, before: asAdmin },
      { name: '只调单批行数', params: { enterpriseId: EXAMPLE }, body: { ratePerMinute: 1200, batchMaxRows: 2000, reason: '企业系统一次推送的行数多' }, before: asAdmin },
      { name: '超出范围', params: { enterpriseId: EXAMPLE }, body: { ratePerMinute: 60000, batchMaxRows: 1000, reason: '调高' }, before: asAdmin, error: 3682 },
      { name: '和现在的一样', params: { enterpriseId: EXAMPLE }, body: { ratePerMinute: 1200, batchMaxRows: 1000, reason: '没有变化' }, before: asAdmin, error: 3684 },
      { name: '没写调整原因', params: { enterpriseId: EXAMPLE }, body: { ratePerMinute: 2400, batchMaxRows: 1000, reason: '' }, before: asAdmin, error: 3665 },
      { name: '没有这家企业', params: { enterpriseId: 'E999999' }, body: { ratePerMinute: 2400, batchMaxRows: 1000, reason: '调高' }, before: asAdmin, error: 3660 },
      { name: '下游经销端的人不能操作', params: { enterpriseId: EXAMPLE }, body: { ratePerMinute: 2400, batchMaxRows: 1000, reason: '调高' }, before: () => writeMockSession({ loggedIn: true, portal: 'downstream' }), error: 1102 },
    ],
  })

  mocks.define('registerEnterpriseOpsAffiliation', {
    handler({ params, body }) {
      requireOperator()
      const e = enterpriseOf(params.enterpriseId)
      const name = body.groupEnterpriseName.trim()
      /* 后端按企业档案上的名称找本部企业；示例数据里购买主体的名称就是本部企业的名称 */
      const buyer = pageData().buyers.find((b) => b.name === name)
      if (!buyer) throw mockError(3686, '按这个名称找不到企业', 404)
      return register(e, buyer, 'AFFILIATED_TRADER', body.basis, body.note, SELF)
    },
    examples: [
      { name: '把示例经销企业登记到示例厂家的集团下', params: { enterpriseId: EXAMPLE }, body: { groupEnterpriseName: EXAMPLE_BUYER_NAME, basis: 'SAME_CONTROLLER', note: '同一实际控制人' }, before: asAdmin },
      { name: '已经归并在集团下的不能再登记', params: { enterpriseId: GROUPED }, body: { groupEnterpriseName: EXAMPLE_BUYER_NAME, basis: 'EQUITY' }, before: asAdmin, error: 3673 },
      { name: '找不到这个名称的企业', params: { enterpriseId: EXAMPLE }, body: { groupEnterpriseName: '不存在的集团有限公司', basis: 'EQUITY' }, before: asAdmin, error: 3686 },
      { name: '没有这家企业', params: { enterpriseId: 'E999999' }, body: { groupEnterpriseName: '不存在的集团有限公司', basis: 'EQUITY' }, before: asAdmin, error: 3660 },
      { name: '没有登录', params: { enterpriseId: EXAMPLE }, body: { groupEnterpriseName: '不存在的集团有限公司', basis: 'EQUITY' }, before: () => writeMockSession({ loggedIn: false }), error: 1101 },
    ],
  })

  mocks.define('registerEnterpriseOpsAffiliate', {
    handler({ params, body }) {
      requireOperator()
      const buyer = buyerOf(params.buyerId)
      if (!buyer) throw mockError(3670, '购买主体不存在', 404)
      if (!/^[0-9A-Z]{18}$/.test(body.creditCode)) throw mockError(2003, '请求参数格式不正确：creditCode')
      const name = body.enterpriseName.trim()
      const e = pageData().enterprises.find((x) => x.name === name)
      if (!e) throw mockError(3660, '企业还没有板块档案', 404)
      /* 示例数据里没有完整的统一社会信用代码，只有详情里的掩码（9132 开头，末四位是企业编号的后三位加 X）：按掩码露出来的几位核对 */
      if (!body.creditCode.startsWith('9132') || !body.creditCode.endsWith(`${e.id.slice(-3)}X`)) throw mockError(3685, '企业名称和统一社会信用代码对不上', 409)
      return register(e, buyer, body.relation, body.basis, body.note, SELF)
    },
    examples: [
      { name: '给示例厂家的购买主体新增一家关联贸易公司', params: { buyerId: EXAMPLE_BUYER }, body: { enterpriseName: EXAMPLE_NAME, creditCode: EXAMPLE_CREDIT_CODE, relation: 'AFFILIATED_TRADER', basis: 'EQUITY', note: '工商登记的全资子公司' }, before: asAdmin },
      { name: '名称和统一社会信用代码对不上', params: { buyerId: EXAMPLE_BUYER }, body: { enterpriseName: EXAMPLE_NAME, creditCode: '91320000000000999X', relation: 'AFFILIATED_TRADER', basis: 'EQUITY' }, before: asAdmin, error: 3685 },
      { name: '购买主体不存在', params: { buyerId: 'U99999' }, body: { enterpriseName: '某某贸易有限公司', creditCode: '91320000000000000X', relation: 'AFFILIATED_TRADER', basis: 'EQUITY' }, before: asAdmin, error: 3670 },
      { name: '这家企业还没有建档', params: { buyerId: EXAMPLE_BUYER }, body: { enterpriseName: '某某贸易有限公司', creditCode: '91320000000000000X', relation: 'AFFILIATED_TRADER', basis: 'EQUITY' }, before: asAdmin, error: 3660 },
      { name: '统一社会信用代码不是 18 位', params: { buyerId: EXAMPLE_BUYER }, body: { enterpriseName: '某某贸易有限公司', creditCode: '9132', relation: 'AFFILIATED_TRADER', basis: 'EQUITY' }, before: asAdmin, error: 2003 },
      { name: '上游厂家端的人不能操作', params: { buyerId: EXAMPLE_BUYER }, body: { enterpriseName: '某某贸易有限公司', creditCode: '91320000000000000X', relation: 'AFFILIATED_TRADER', basis: 'EQUITY' }, before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })

  mocks.define('confirmEnterpriseOpsAffiliation', {
    handler({ params }) {
      requireOperator()
      const a = affiliationById(params.memberId)
      if (a.status !== 'PENDING_REVIEW') throw mockError(3676, '这条关联关系当前的状态不允许这个操作', 409)
      if (a.registeredBy === SELF) throw mockError(3677, '复核人不能是登记人', 409)
      const next = { ...a, status: 'ACTIVE' as const, reviewedAt: now() }
      affiliations.set(a.memberId, next)
      applyGrouping(next, true)
      return viewOf(next)
    },
    examples: [
      {
        name: '别人登记的，复核通过',
        params: { memberId: SEEDED_MEMBER },
        before: () => {
          asAdmin()
          seedPending(OTHER)
        },
      },
      {
        name: '自己登记的不能自己复核',
        params: { memberId: SEEDED_MEMBER },
        before: () => {
          asAdmin()
          seedPending(SELF)
        },
        error: 3677,
      },
      { name: '已经生效的不能再复核', params: { memberId: GROUPED_MEMBER }, before: asAdmin, error: 3676 },
      { name: '没有这条关联关系', params: { memberId: 'M999' }, before: asAdmin, error: 3672 },
      { name: '下游经销端的人不能操作', params: { memberId: GROUPED_MEMBER }, before: () => writeMockSession({ loggedIn: true, portal: 'downstream' }), error: 1102 },
    ],
  })

  mocks.define('rejectEnterpriseOpsAffiliation', {
    handler({ params, body }) {
      requireOperator()
      const a = affiliationById(params.memberId)
      const reason = reasonOf(body.reason, true)!
      if (a.status !== 'PENDING_REVIEW') throw mockError(3676, '这条关联关系当前的状态不允许这个操作', 409)
      if (a.registeredBy === SELF) throw mockError(3677, '复核人不能是登记人', 409)
      const next = { ...a, status: 'REJECTED' as const, reviewedAt: now(), endReason: reason }
      affiliations.set(a.memberId, next)
      dropPending(next)
      return viewOf(next)
    },
    examples: [
      {
        name: '别人登记的，复核不通过',
        params: { memberId: SEEDED_MEMBER },
        body: { reason: '证明材料不全' },
        before: () => {
          asAdmin()
          seedPending(OTHER)
        },
      },
      { name: '已经生效的不能再复核', params: { memberId: GROUPED_MEMBER }, body: { reason: '证明材料不全' }, before: asAdmin, error: 3676 },
      { name: '没写依据', params: { memberId: GROUPED_MEMBER }, body: { reason: '' }, before: asAdmin, error: 3665 },
      { name: '没有这条关联关系', params: { memberId: 'M999' }, body: { reason: '证明材料不全' }, before: asAdmin, error: 3672 },
    ],
  })

  mocks.define('removeEnterpriseOpsAffiliation', {
    handler({ params, body }) {
      requireOperator()
      const a = affiliationById(params.memberId)
      if (a.status !== 'ACTIVE' && a.status !== 'PENDING_REVIEW') throw mockError(3676, '这条关联关系当前的状态不允许这个操作', 409)
      /* 解除已生效的要写依据；撤回待复核的可以不写 */
      const reason = reasonOf(body.reason, a.status === 'ACTIVE')
      const next = { ...a, status: 'REMOVED' as const, endedAt: now() }
      if (reason) next.endReason = reason
      affiliations.set(a.memberId, next)
      if (a.status === 'ACTIVE') applyGrouping(next, false)
      else dropPending(next)
      return viewOf(next)
    },
    examples: [
      { name: '解除一条已生效的关联关系', params: { memberId: GROUPED_MEMBER }, body: { reason: '股权已转让，不再是关联企业' }, before: asAdmin },
      {
        name: '撤回自己登记的、还没复核的，可以不写依据',
        params: { memberId: SEEDED_MEMBER },
        body: {},
        before: () => {
          asAdmin()
          seedPending(SELF)
        },
      },
      { name: '解除已生效的没写依据', params: { memberId: GROUPED_MEMBER }, body: {}, before: asAdmin, error: 3665 },
      { name: '没有这条关联关系', params: { memberId: 'M999' }, body: {}, before: asAdmin, error: 3672 },
      { name: '没有登录', params: { memberId: GROUPED_MEMBER }, body: {}, before: () => writeMockSession({ loggedIn: false }), error: 1101 },
    ],
  })
}
