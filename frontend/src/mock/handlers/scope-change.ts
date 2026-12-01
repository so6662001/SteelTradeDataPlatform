/* 可见范围变更（T-M1-09）的 mock：运营后台的可见范围管理（PG-O04），上游厂家端厂家资格认证里的“提交变更”（PG-U10）。17 个操作。
 *
 * 示例数据照原型页面 docs/prototype/admin/scope.html 自己的脚本转写（PROTO_ 开头的常量）：购买主体和各大类的来源、
 * 变更单、操作记录、范围外品类的请求、反复增减的厂家。这些只写在那个页面里，公共脚本里没有；原型那一页改了，这里要跟着改。
 * 上游厂家端的“本企业”是原型的示例厂家（东岳钢铁集团有限公司）。
 *
 * 和后端现在的行为对齐的地方：
 * - 变更类型只有增加、减少资格大类两种。原型里“资格到期”“撤销全部资格”“集团关联”“解除集团关联”的变更单后端这一批不出，
 *   这里也不放。
 * - 状态和转换照 SM-02：待资格审核、待复核、待生效、已执行、已驳回、已撤回。增加的变更单由厂家提交，资格审核在厂家资格审核
 *   那一页做，这里没有“资格审核通过”的操作；待生效的到生效日由后端的调度任务执行，没有接口。原型的“模拟到生效日”
 *   “撤销待生效的范围变更”后端没有。
 * - 复核人不能是发起人（3921）；只有发起的一方能撤回（3919）；驳回要写原因（3922）；不能移出全部大类（3914）；
 *   同一个大类不能同时有两张没有办完的变更单（3916）。
 * - 受影响的内容：后端在数据池、导出、查询方案做出来以前没有来源（available 是 false，四个数是 null）；
 *   这里照原型给出数来，页面两种都要能显示。品类有效池、池内企业数同理。
 * - 监控里的“处理”“提醒厂家”后端这一批没有接口。 */
import type {
  ScopeChangeAdminDetail,
  ScopeChangeAdminItem,
  ScopeChangeBuyerCategory,
  ScopeChangeBuyerScope,
  ScopeChangeCategory,
  ScopeChangeFrequentItem,
  ScopeChangeImpact,
  ScopeChangeImpactPreview,
  ScopeChangeOutOfScopeItem,
  ScopeChangeRecord,
  ScopeChangeRecordAction,
  ScopeChangeStatus,
  ScopeChangeType,
} from '@/api/sdp-biz-api'
import type { ScopeChangeView } from '@/api/sdp-upstream-api'
import type { OperationTypes } from '@/api/operations'
import { mockError, type MockRegistry } from '../registry'
import { mockSessionOf } from './session'

/* ---- 以下到 PROTO_FLIPS 为止，照原型页面的脚本转写 ---- */

const TODAY = '2026-11-24'
const NEXT = '2026-12-01'
const DY = '东岳钢铁集团有限公司'
const NS = '配套辅材'

interface ProtoQual {
  cat: string
  src: string
  grp: boolean
  no: string
  prods: string
  from: string
  to: string
  pool: number
  st?: '申请中' | '待移除'
}

interface ProtoBuyer {
  id: string
  entId: string
  name: string
  group: boolean
  members: number
  pool: number
  quals: ProtoQual[]
}

const PROTO_BUYERS: ProtoBuyer[] = [
  {
    id: '8800001', entId: '9200001', name: DY, group: true, members: 4, pool: 186,
    quals: [
      { cat: '建筑钢材', src: DY, grp: false, no: 'QA-20260318-001', prods: '螺纹钢、盘螺、高线', from: '2026-03-18', to: '2027-03-17', pool: 75 },
      { cat: '热轧板卷', src: DY, grp: false, no: 'QA-20260318-001', prods: '热轧卷板、热轧带钢', from: '2026-03-18', to: '2027-03-17', pool: 65 },
      { cat: '中厚板', src: DY, grp: false, no: 'QA-20260318-001', prods: '普碳中厚板、低合金中厚板', from: '2026-03-18', to: '2027-03-17', pool: 63 },
      { cat: '不锈钢', src: '东岳特钢有限公司', grp: true, no: 'QA-20261008-006', prods: '不锈钢冷轧卷板', from: '2026-10-08', to: '2027-10-07', pool: 11 },
      { cat: '冷轧及涂镀', src: DY, grp: false, no: 'QA-20260318-001', prods: '冷轧卷板', from: '2026-03-18', to: '2027-03-17', pool: 34, st: '待移除' },
      { cat: NS, src: DY, grp: false, no: 'QA-20261124-003', prods: '钢筋连接套筒', from: '', to: '', pool: 0, st: '申请中' },
    ],
  },
  {
    id: '8800417', entId: '9200417', name: '华固连接件制造有限公司', group: false, members: 1, pool: 24,
    quals: [{ cat: NS, src: '华固连接件制造有限公司', grp: false, no: 'QA-20261116-004', prods: '钢筋连接套筒、脚手架扣件', from: '2026-11-18', to: '2027-11-17', pool: 24 }],
  },
  {
    id: '8800005', entId: '9200005', name: '北辰钢铁有限责任公司', group: false, members: 1, pool: 1168,
    quals: [
      { cat: '中厚板', src: '北辰钢铁有限责任公司', grp: false, no: 'QA-20260511-004', prods: '普碳中厚板', from: '2026-05-11', to: '2027-05-10', pool: 486 },
      { cat: '型钢', src: '北辰钢铁有限责任公司', grp: false, no: 'QA-20260511-004', prods: 'H 型钢、角钢', from: '2026-05-11', to: '2027-05-10', pool: 412 },
    ],
  },
]

interface ProtoChange {
  no: string
  type: ScopeChangeType
  ent: string
  cats: string[]
  why: string
  eff: string
  st: ScopeChangeStatus
  by: string
  at: string
  aff: [number, number, number, number] | null
  reviewer?: string
  qa?: string
}

const PROTO_CHANGES: ProtoChange[] = [
  { no: 'SC-20261124-003', type: 'ADD', ent: DY, cats: [NS], why: '新增钢筋连接套筒产线', eff: '', st: 'PENDING_QUALIFICATION', by: '周立明', at: '2026-11-24 10:05', aff: null, qa: 'QA-20261124-003' },
  { no: 'SC-20261123-001', type: 'REDUCE', ent: '北辰钢铁有限责任公司', cats: ['型钢'], why: '年度复核不通过：型钢产线已出租', eff: NEXT, st: 'PENDING_REVIEW', by: '赵启明', at: '2026-11-23 14:20', aff: [9, 3, 1, 2] },
  { no: 'SC-20261121-002', type: 'REDUCE', ent: DY, cats: ['冷轧及涂镀'], why: '厂家主动申请：冷轧产线 2026-10 停产', eff: NEXT, st: 'PENDING_EFFECTIVE', by: '周立明', at: '2026-11-21 15:30', aff: [6, 4, 1, 3], reviewer: '林若彤' },
  { no: 'SC-20261118-001', type: 'ADD', ent: '华固连接件制造有限公司', cats: [NS], why: '新增脚手架扣件', eff: '2026-11-18', st: 'EXECUTED', by: '钱立新', at: '2026-11-16 09:12', aff: null, reviewer: '林若彤', qa: 'QA-20261116-004' },
]

const PROTO_OUT: { at: string; ent: string; acc: string; cat: string; via: string; n: number }[] = [
  { at: '2026-11-24 10:42', ent: '苏北建筑扣件厂', acc: '接口应用 app-3391', cat: '建筑钢材', via: '数据拉取接口', n: 46 },
  { at: '2026-11-23 16:18', ent: DY, acc: '陈志远', cat: '冷轧及涂镀', via: '保存的查询方案', n: 7 },
  { at: '2026-11-22 09:05', ent: '中州钢管制造有限公司', acc: '吴海峰', cat: '型钢', via: '改过的页面链接', n: 3 },
  { at: '2026-11-20 14:31', ent: '华固连接件制造有限公司', acc: '接口应用 app-4170', cat: '管材', via: '导出接口', n: 12 },
]

const PROTO_FLIPS: { ent: string; cat: string; trail: [string, ScopeChangeType, string][]; exp: number }[] = [
  { ent: '苏北建筑扣件厂', cat: '管材', trail: [['SC-20260902-001', 'ADD', '2026-09-02'], ['SC-20260919-002', 'REDUCE', '2026-09-19'], ['SC-20261028-001', 'ADD', '2026-10-28']], exp: 14 },
  { ent: '皖南型材有限公司', cat: '中厚板', trail: [['SC-20260830-003', 'ADD', '2026-08-30'], ['SC-20261008-001', 'REDUCE', '2026-10-08'], ['SC-20261111-002', 'ADD', '2026-11-11']], exp: 9 },
]

/* ---- 照原型转写的到这里为止 ---- */

/** 大类编码用的是后端内存清单里的编码（和厂家资格的 mock 一样） */
const CODE_OF: Record<string, string> = {
  建筑钢材: 'CONSTRUCTION_STEEL', 热轧板卷: 'HOT_ROLLED_COIL', 中厚板: 'PLATE', 冷轧及涂镀: 'COLD_ROLLED_COATED', 管材: 'PIPE',
  型钢: 'SECTION', 不锈钢: 'STAINLESS', 优特钢: 'SPECIAL_STEEL', [NS]: 'ACCESSORY',
}
const NAME_OF = Object.fromEntries(Object.entries(CODE_OF).map(([name, code]) => [code, name]))
/** 最小池规模 N_min 的默认值（PV-119） */
const N_MIN = 20
const FREQUENT_WINDOW_DAYS = 90
const FREQUENT_THRESHOLD = 2
const NO_IMPACT: ScopeChangeImpact = { available: false, poolEnterprises: null, exportFiles: null, scheduledTasks: null, queryPlans: null }

interface MockChange extends ScopeChangeAdminDetail {
  submittedByAdmin: boolean
}

interface State {
  changes: MockChange[]
  records: ScopeChangeRecord[]
  seq: number
}

let state: State | null = null

function iso(minuteText: string): string {
  return `${minuteText.replace(' ', 'T')}:00+08:00`
}

function impact(n: [number, number, number, number]): ScopeChangeImpact {
  return { available: true, poolEnterprises: n[0], exportFiles: n[1], scheduledTasks: n[2], queryPlans: n[3] }
}

function sum(list: ScopeChangeImpact[]): ScopeChangeImpact {
  if (!list.length || list.some((x) => !x.available)) return NO_IMPACT
  const add = (pick: (x: ScopeChangeImpact) => number | null): number => list.reduce((a, x) => a + (pick(x) ?? 0), 0)
  return { available: true, poolEnterprises: add((x) => x.poolEnterprises), exportFiles: add((x) => x.exportFiles), scheduledTasks: add((x) => x.scheduledTasks), queryPlans: add((x) => x.queryPlans) }
}

function buyerOf(name: string): ProtoBuyer {
  return PROTO_BUYERS.find((b) => b.name === name) ?? PROTO_BUYERS[0]
}

function categoryOf(buyer: ProtoBuyer, cat: string, withImpact?: ScopeChangeImpact): ScopeChangeCategory {
  const q = buyer.quals.find((x) => x.cat === cat)
  const names = q ? q.prods.split('、') : []
  const code = CODE_OF[cat] ?? cat
  return {
    categoryCode: code, categoryName: cat, steel: cat !== NS, productIds: names.map((_, i) => `${code}-${i + 1}`), productNames: names,
    ...(withImpact && { impact: withImpact }),
  }
}

/** 示例里的受影响数：按企业和大类算一个固定的数，和原型一样只是示例 */
function sampleImpact(buyer: ProtoBuyer, code: string): ScopeChangeImpact {
  const h = [...(buyer.id + code)].reduce((a, ch) => (a * 31 + ch.charCodeAt(0)) % 9973, 7)
  return impact([3 + (h % 7), 2 + (h % 5), h % 3, 1 + (h % 4)])
}

function seed(): State {
  const admin = mockSessionOf('admin').userName
  const changes: MockChange[] = PROTO_CHANGES.map((c, i) => {
    const buyer = buyerOf(c.ent)
    const whole = c.aff ? impact(c.aff) : undefined
    return {
      changeId: String(9630900 - i), changeNo: c.no, type: c.type, origin: c.by === '赵启明' ? 'OPERATOR' : 'MILL', status: c.st,
      buyerId: buyer.id, buyerName: buyer.name, enterpriseId: buyer.entId, enterpriseName: buyer.name,
      categories: c.cats.map((cat) => categoryOf(buyer, cat, c.cats.length === 1 ? whole : undefined)),
      reason: c.why, ...(whole && { impact: whole }), ...(c.eff && { effectiveDate: c.eff }),
      ...(c.qa && { applicationId: String(7530000 + i), applicationNo: c.qa }),
      submittedAt: iso(c.at), submittedByName: c.by,
      ...(c.reviewer && { reviewerName: c.reviewer, reviewedAt: iso(c.at.slice(0, 10) + ' 16:02') }),
      ...(c.st === 'EXECUTED' && { executedAt: `${c.eff}T00:10:00+08:00` }),
      reviewable: c.st === 'PENDING_REVIEW' && c.by !== admin, withdrawable: c.st === 'PENDING_REVIEW' && c.by === admin,
      records: [], submittedByAdmin: c.by === admin,
    }
  })
  const s: State = { changes, records: [], seq: 0 }
  for (const c of [...changes].reverse()) {
    log(s, c, 'SUBMIT', c.submittedByName, c.submittedAt, c.reason)
    if (c.type === 'ADD' && c.status !== 'PENDING_QUALIFICATION') log(s, c, 'QUALIFICATION_PASS', '赵启明', c.submittedAt, `资格审核通过（${c.applicationNo}）`)
    if (c.reviewerName && c.reviewedAt) log(s, c, 'REVIEW_APPROVE', c.reviewerName, c.reviewedAt, `复核通过，${c.effectiveDate} 生效`)
    if (c.executedAt) log(s, c, 'EXECUTE', '系统', c.executedAt, '到生效日自动执行，已通知企业管理员')
  }
  return s
}

const STATUS_AFTER: Record<ScopeChangeRecordAction, ScopeChangeStatus | null> = {
  SUBMIT: null, QUALIFICATION_PASS: 'PENDING_REVIEW', QUALIFICATION_REJECT: 'REJECTED', REVIEW_APPROVE: 'PENDING_EFFECTIVE',
  REVIEW_REJECT: 'REJECTED', WITHDRAW: 'WITHDRAWN', EXECUTE: 'EXECUTED',
}

function log(s: State, c: MockChange, action: ScopeChangeRecordAction, who: string, at: string, note?: string): void {
  const toStatus = STATUS_AFTER[action] ?? (c.type === 'ADD' ? 'PENDING_QUALIFICATION' : 'PENDING_REVIEW')
  const record: ScopeChangeRecord = {
    recordId: String(9631000 + ++s.seq), changeId: c.changeId, changeNo: c.changeNo, buyerName: c.buyerName, enterpriseName: c.enterpriseName,
    action, toStatus, operatorName: who, ...(note && { note }), createdAt: at,
  }
  s.records.unshift(record)
  c.records.push(record)
}

function st(): State {
  return (state ??= seed())
}

export function resetScopeChangeMock(): void {
  state = null
}

function open(c: ScopeChangeAdminItem): boolean {
  return c.status === 'PENDING_QUALIFICATION' || c.status === 'PENDING_REVIEW' || c.status === 'PENDING_EFFECTIVE'
}

function find(changeId: string): MockChange {
  const c = st().changes.find((x) => x.changeId === changeId)
  if (!c) throw mockError(3910, '没有这张范围变更单', 404)
  return c
}

function itemOf(c: MockChange): ScopeChangeAdminItem {
  const { records: _records, submittedByAdmin: _mine, ...item } = c
  return item
}

function detailOf(c: MockChange): ScopeChangeAdminDetail {
  const { submittedByAdmin: _mine, ...detail } = c
  return detail
}

function page<T>(rows: T[], idOf: (row: T) => string, params: { cursor?: string; pageSize?: number }, max = 100): { items: T[]; nextCursor: string | null } {
  const size = params.pageSize ?? 20
  if (!Number.isInteger(size) || size < 1 || size > max) throw mockError(2003, '每页条数不对')
  let from = 0
  if (params.cursor) {
    const at = rows.findIndex((r) => idOf(r) === params.cursor)
    if (at < 0) throw mockError(2003, '游标不对')
    from = at + 1
  }
  const items = rows.slice(from, from + size)
  return { items, nextCursor: from + size < rows.length ? idOf(items[items.length - 1]) : null }
}

function liveCodes(buyer: ProtoBuyer): string[] {
  return buyer.quals.filter((q) => q.st !== '申请中').map((q) => CODE_OF[q.cat])
}

function preview(buyer: ProtoBuyer, codes: string[]): ScopeChangeImpactPreview {
  if (!codes.length) throw mockError(2002, '必填字段缺失：categoryCodes')
  const live = liveCodes(buyer)
  if (codes.some((code) => !live.includes(code))) throw mockError(3913, '只能减少现在有效的资格大类')
  const categories = codes.map((code) => categoryOf(buyer, NAME_OF[code], sampleImpact(buyer, code)))
  return { categories, total: sum(categories.map((c) => c.impact ?? NO_IMPACT)) }
}

function submitReduce(buyer: ProtoBuyer, body: { categoryCodes: string[]; reason?: string; effectiveDate?: string; impactConfirmed: boolean }, byAdmin: boolean): MockChange {
  const shown = preview(buyer, body.categoryCodes)
  if (!body.impactConfirmed) throw mockError(3915, '要先确认已经看过受影响的内容')
  if (byAdmin && body.reason == null) throw mockError(2002, '必填字段缺失：reason')
  if (byAdmin && !body.reason?.trim()) throw mockError(3924, '须写明原因')
  if (byAdmin && !body.effectiveDate) throw mockError(2002, '必填字段缺失：effectiveDate')
  if (body.effectiveDate && body.effectiveDate < TODAY) throw mockError(3920, '生效日期不能早于今天')
  if (liveCodes(buyer).every((code) => body.categoryCodes.includes(code))) throw mockError(3914, '不能移出全部资格大类；要全部移出请撤销资格', 409)
  const s = st()
  if (s.changes.some((c) => open(c) && c.enterpriseId === buyer.entId && c.categories.some((x) => body.categoryCodes.includes(x.categoryCode)))) {
    throw mockError(3916, '这个大类已经有一张没有办完的变更单', 409)
  }
  const n = s.changes.length + 1
  const who = mockSessionOf(byAdmin ? 'admin' : 'upstream').userName
  const change: MockChange = {
    changeId: String(9630900 + n), changeNo: `SC-${TODAY.replaceAll('-', '')}-${String(n).padStart(3, '0')}`, type: 'REDUCE',
    origin: byAdmin ? 'OPERATOR' : 'MILL', status: 'PENDING_REVIEW', buyerId: buyer.id, buyerName: buyer.name, enterpriseId: buyer.entId,
    enterpriseName: buyer.name, categories: shown.categories, ...(body.reason?.trim() && { reason: body.reason.trim() }), impact: shown.total,
    ...(body.effectiveDate && { effectiveDate: body.effectiveDate }), submittedAt: iso(`${TODAY} 11:30`), submittedByName: who,
    reviewable: !byAdmin, withdrawable: byAdmin, records: [], submittedByAdmin: byAdmin,
  }
  s.changes.unshift(change)
  log(s, change, 'SUBMIT', who, change.submittedAt, change.reason)
  return change
}

function settle(c: MockChange, status: ScopeChangeStatus): void {
  c.status = status
  c.reviewable = false
  c.withdrawable = false
}

function review(changeId: string, body: { approve: boolean; effectiveDate?: string; note?: string }): ScopeChangeAdminDetail {
  const c = find(changeId)
  if (c.status !== 'PENDING_REVIEW') throw mockError(3911, '范围变更单现在的状态不能这样操作', 409)
  if (c.submittedByAdmin) throw mockError(3921, '复核人不能是发起人', 409)
  const who = mockSessionOf('admin').userName
  const at = iso(`${TODAY} 16:00`)
  if (!body.approve) {
    if (!body.note?.trim()) throw mockError(3922, '驳回要写原因')
    settle(c, 'REJECTED')
    Object.assign(c, { reviewerName: who, reviewedAt: at, reviewNote: body.note.trim() })
    log(st(), c, 'REVIEW_REJECT', who, at, body.note.trim())
    return detailOf(c)
  }
  const effective = body.effectiveDate ?? c.effectiveDate ?? (c.type === 'ADD' ? TODAY : undefined)
  if (!effective || effective < TODAY) throw mockError(3920, '生效日期不能早于今天')
  settle(c, 'PENDING_EFFECTIVE')
  Object.assign(c, { reviewerName: who, reviewedAt: at, effectiveDate: effective })
  log(st(), c, 'REVIEW_APPROVE', who, at, `复核通过，${effective} 生效`)
  return detailOf(c)
}

function withdraw(changeId: string, byAdmin: boolean): MockChange {
  const c = find(changeId)
  if (c.status !== 'PENDING_REVIEW') throw mockError(3911, '范围变更单现在的状态不能这样操作', 409)
  if (byAdmin ? !c.submittedByAdmin : c.origin !== 'MILL') throw mockError(3919, '只有发起的一方可以撤回', 409)
  settle(c, 'WITHDRAWN')
  log(st(), c, 'WITHDRAW', mockSessionOf(byAdmin ? 'admin' : 'upstream').userName, iso(`${TODAY} 16:30`))
  return c
}

function mineOf(c: MockChange): ScopeChangeView {
  return {
    changeId: c.changeId, changeNo: c.changeNo, type: c.type, origin: c.origin, status: c.status, categories: c.categories,
    ...(c.reason && { reason: c.reason }), ...(c.impact && { impact: c.impact }), ...(c.effectiveDate && { effectiveDate: c.effectiveDate }),
    ...(c.applicationNo && { applicationNo: c.applicationNo }), submittedAt: c.submittedAt,
    ...(c.origin === 'MILL' && { submittedByName: c.submittedByName }), ...(c.reviewedAt && { reviewedAt: c.reviewedAt }),
    ...(c.reviewNote && { reviewNote: c.reviewNote }), ...(c.executedAt && { executedAt: c.executedAt }),
    withdrawable: c.origin === 'MILL' && c.status === 'PENDING_REVIEW',
  }
}

function me(): ProtoBuyer {
  return PROTO_BUYERS[0]
}

function buyerOfEnterprise(enterpriseId: string): ProtoBuyer {
  const buyer = PROTO_BUYERS.find((b) => b.entId === enterpriseId)
  if (!buyer) throw mockError(3918, '这家企业没有厂家资格', 404)
  return buyer
}

function submitAdd(body: { categories: { categoryCode: string; productIds: string[] }[]; materials: { categoryCode: string }[]; reason?: string; committed: boolean }): ScopeChangeView {
  const buyer = me()
  if (!body.categories.length) throw mockError(2002, '必填字段缺失：categories')
  if (!body.committed) throw mockError(3760, '要先勾选承诺')
  const codes = body.categories.map((c) => c.categoryCode)
  if (codes.some((code) => !NAME_OF[code] || liveCodes(buyer).includes(code))) throw mockError(3917, '只能增加还没有登记的资格大类')
  if (codes.some((code) => !body.materials.some((m) => m.categoryCode === code))) throw mockError(3757, '材料不齐')
  const s = st()
  if (s.changes.some((c) => open(c) && c.enterpriseId === buyer.entId && c.categories.some((x) => codes.includes(x.categoryCode)))) {
    throw mockError(3916, '这个大类已经有一张没有办完的变更单', 409)
  }
  const n = s.changes.length + 1
  const no = `${TODAY.replaceAll('-', '')}-${String(n).padStart(3, '0')}`
  const who = mockSessionOf('upstream').userName
  const change: MockChange = {
    changeId: String(9630900 + n), changeNo: `SC-${no}`, type: 'ADD', origin: 'MILL', status: 'PENDING_QUALIFICATION', buyerId: buyer.id,
    buyerName: buyer.name, enterpriseId: buyer.entId, enterpriseName: buyer.name,
    categories: body.categories.map((c) => ({
      categoryCode: c.categoryCode, categoryName: NAME_OF[c.categoryCode], steel: NAME_OF[c.categoryCode] !== NS, productIds: c.productIds,
      productNames: c.productIds.map((id) => `品名 ${id}`),
    })),
    ...(body.reason?.trim() && { reason: body.reason.trim() }), applicationId: String(7530100 + n), applicationNo: `QA-${no}`,
    submittedAt: iso(`${TODAY} 11:30`), submittedByName: who, reviewable: false, withdrawable: false, records: [], submittedByAdmin: false,
  }
  s.changes.unshift(change)
  log(s, change, 'SUBMIT', who, change.submittedAt, change.reason)
  return mineOf(change)
}

function buyerScope(b: ProtoBuyer): ScopeChangeBuyerScope {
  const pending = st().changes.filter((c) => open(c) && c.buyerId === b.id)
  const categories: ScopeChangeBuyerCategory[] = b.quals.map((q) => {
    const code = CODE_OF[q.cat]
    const change = pending.find((c) => c.categories.some((x) => x.categoryCode === code))
    const names = q.prods.split('、')
    return {
      categoryCode: code, categoryName: q.cat, steel: q.cat !== NS, sourceEnterpriseId: q.grp ? `${b.entId}9` : b.entId,
      sourceEnterpriseName: q.src, sourceKind: q.grp ? 'GROUP_MEMBER' : 'SELF', applicationNo: q.no,
      productIds: names.map((_, i) => `${code}-${i + 1}`), productNames: names, ...(q.from && { validFrom: q.from, validTo: q.to }),
      state: q.st === '申请中' ? 'APPLYING' : q.st === '待移除' ? 'PENDING_REMOVAL' : 'EFFECTIVE',
      ...(q.st && change && { pendingChangeId: change.changeId }), ...(q.st === '待移除' && { pendingEffectiveDate: NEXT }),
      categoryPool: q.st === '申请中' ? null : q.pool,
    }
  })
  return {
    buyerId: b.id, buyerName: b.name, buyerType: b.group ? 'GROUP' : 'SINGLE', memberCount: b.members, categories, poolEnterprises: b.pool,
    pendingChanges: pending.length,
  }
}

function entId(name: string): string {
  return PROTO_BUYERS.find((b) => b.name === name)?.entId ?? String(9630000 + [...name].reduce((a, ch) => (a + ch.charCodeAt(0)) % 4000, 0))
}

function outOfScope(): ScopeChangeOutOfScopeItem[] {
  return PROTO_OUT.map((o) => ({
    enterpriseId: entId(o.ent), enterpriseName: o.ent, account: o.acc, categoryCode: CODE_OF[o.cat], categoryName: o.cat, entry: o.via,
    count: o.n, lastAt: iso(o.at),
  }))
}

function frequent(): ScopeChangeFrequentItem[] {
  return PROTO_FLIPS.map((f) => ({
    enterpriseId: entId(f.ent), enterpriseName: f.ent, categoryCode: CODE_OF[f.cat], categoryName: f.cat,
    steps: f.trail.map(([changeNo, type, executedOn]) => ({ changeNo, type, executedOn })), exportFiles: f.exp,
  }))
}

function lowPools(): { buyer: ProtoBuyer; q: ProtoQual }[] {
  return PROTO_BUYERS.flatMap((buyer) => buyer.quals.filter((q) => !q.st && q.pool < N_MIN).map((q) => ({ buyer, q })))
}

const ADD_EXAMPLE = {
  categories: [{ categoryCode: 'PIPE', productIds: ['PIPE-1', 'PIPE-2'] }],
  materials: [{ materialId: '7530000000000000911', itemId: '7', categoryCode: 'PIPE' }],
  reason: '新增焊管产线',
  committed: true,
}

export function scopeChangeMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('listUpstreamScopeChanges', {
    handler: () => ({ items: st().changes.filter((c) => c.enterpriseId === me().entId).slice(0, 50).map(mineOf) }),
    examples: [{ name: '本企业的变更单', before: resetScopeChangeMock }],
  })

  mocks.define('previewUpstreamScopeReduce', {
    handler: ({ body }) => preview(me(), body.categoryCodes),
    examples: [
      { name: '去掉中厚板', body: { categoryCodes: ['PLATE'] }, before: resetScopeChangeMock },
      { name: '不是本企业的资格大类', body: { categoryCodes: ['PIPE'] }, error: 3913 },
    ],
  })

  mocks.define('submitUpstreamScopeReduce', {
    handler: ({ body }) => mineOf(submitReduce(me(), body, false)),
    examples: [
      { name: '去掉中厚板', body: { categoryCodes: ['PLATE'], reason: '中厚板产线停产', impactConfirmed: true }, before: resetScopeChangeMock },
      { name: '没有确认受影响的内容', body: { categoryCodes: ['HOT_ROLLED_COIL'], impactConfirmed: false }, error: 3915 },
      { name: '这个大类已经有一张在办', body: { categoryCodes: ['COLD_ROLLED_COATED'], impactConfirmed: true }, error: 3916 },
    ],
  })

  mocks.define('submitUpstreamScopeAdd', {
    handler: ({ body }) => submitAdd(body),
    examples: [
      { name: '申请增加管材', body: ADD_EXAMPLE, before: resetScopeChangeMock },
      { name: '已经登记着的大类', body: { ...ADD_EXAMPLE, categories: [{ categoryCode: 'PLATE', productIds: ['PLATE-1'] }] }, error: 3917 },
      { name: '没有勾选承诺', body: { ...ADD_EXAMPLE, committed: false }, error: 3760 },
    ],
  })

  mocks.define('withdrawUpstreamScopeChange', {
    handler: ({ params }) => mineOf(withdraw(params.changeId, false)),
    examples: [
      {
        name: '撤回自己刚提交的',
        params: { changeId: '9630905' },
        before: () => {
          resetScopeChangeMock()
          submitReduce(me(), { categoryCodes: ['PLATE'], impactConfirmed: true }, false)
        },
      },
      { name: '待生效的不能撤回', params: { changeId: '9630898' }, before: resetScopeChangeMock, error: 3911 },
      { name: '不存在', params: { changeId: '404' }, error: 3910 },
    ],
  })

  mocks.define('getAdminScopeOverview', {
    handler: () => {
      const s = st()
      const count = (status: ScopeChangeStatus): number => s.changes.filter((c) => c.status === status).length
      const out = outOfScope()
      return {
        pendingQualification: count('PENDING_QUALIFICATION'), pendingReview: count('PENDING_REVIEW'), pendingEffective: count('PENDING_EFFECTIVE'),
        outOfScopeRequests: out.reduce((a, o) => a + o.count, 0), outOfScopeEnterprises: new Set(out.map((o) => o.enterpriseId)).size,
        frequentChangeEnterprises: new Set(frequent().map((f) => f.enterpriseId)).size, lowPoolAvailable: true,
        lowPoolBuyers: new Set(lowPools().map((x) => x.buyer.id)).size,
      }
    },
    examples: [{ name: '指标卡', before: resetScopeChangeMock }],
  })

  mocks.define('listAdminScopeBuyers', {
    handler: ({ params }) => page(PROTO_BUYERS.map(buyerScope), (b) => b.buyerId, params, 50),
    examples: [
      { name: '第一页', before: resetScopeChangeMock },
      { name: '一页两个', params: { pageSize: 2 } },
      { name: '接着取', params: { pageSize: 2, cursor: '8800417' } },
      { name: '每页条数不对', params: { pageSize: 0 }, error: 2003 },
      { name: '一页最多五十个', params: { pageSize: 51 }, error: 2003 },
    ],
  })

  mocks.define('listAdminScopeChanges', {
    handler: ({ params }) => {
      const k = params.keyword?.trim()
      const rows = st().changes.filter((c) => (!k || c.buyerName.includes(k) || c.enterpriseName.includes(k)) && (!params.type || c.type === params.type) && (!params.status || c.status === params.status))
      return page(rows.map(itemOf), (c) => c.changeId, params)
    },
    examples: [
      { name: '全部，从新到旧', before: resetScopeChangeMock },
      { name: '只看待复核的', params: { status: 'PENDING_REVIEW' } },
      { name: '只看减少的、名称里有“东岳”的', params: { type: 'REDUCE', keyword: '东岳' } },
      { name: '游标不对', params: { cursor: 'x' }, error: 2003 },
    ],
  })

  mocks.define('getAdminScopeChange', {
    handler: ({ params }) => detailOf(find(params.changeId)),
    examples: [
      { name: '待生效的减少', params: { changeId: '9630898' }, before: resetScopeChangeMock },
      { name: '待资格审核的增加', params: { changeId: '9630900' } },
      { name: '不存在', params: { changeId: '404' }, error: 3910 },
    ],
  })

  mocks.define('previewAdminScopeReduce', {
    handler: ({ params, body }) => preview(buyerOfEnterprise(params.enterpriseId), body.categoryCodes),
    examples: [
      { name: '移出北辰的中厚板', params: { enterpriseId: '9200005' }, body: { categoryCodes: ['PLATE'] }, before: resetScopeChangeMock },
      { name: '这家企业没有厂家资格', params: { enterpriseId: '404' }, body: { categoryCodes: ['PLATE'] }, error: 3918 },
    ],
  })

  mocks.define('submitAdminScopeReduce', {
    handler: ({ params, body }) => detailOf(submitReduce(buyerOfEnterprise(params.enterpriseId), body, true)),
    examples: [
      {
        name: '移出东岳的热轧板卷',
        params: { enterpriseId: '9200001' },
        body: { categoryCodes: ['HOT_ROLLED_COIL'], reason: '年度复核不通过', effectiveDate: NEXT, impactConfirmed: true },
        before: resetScopeChangeMock,
      },
      {
        name: '不能移出全部大类',
        params: { enterpriseId: '9200417' },
        body: { categoryCodes: ['ACCESSORY'], reason: '已停产', effectiveDate: NEXT, impactConfirmed: true },
        error: 3914,
      },
      {
        name: '生效日期早于今天',
        params: { enterpriseId: '9200005' },
        body: { categoryCodes: ['PLATE'], reason: '已停产', effectiveDate: '2026-11-01', impactConfirmed: true },
        error: 3920,
      },
      {
        name: '原因是空白的',
        params: { enterpriseId: '9200005' },
        body: { categoryCodes: ['PLATE'], reason: '  ', effectiveDate: NEXT, impactConfirmed: true },
        error: 3924,
      },
    ],
  })

  mocks.define('reviewAdminScopeChange', {
    handler: ({ params, body }) => review(params.changeId, body),
    examples: [
      { name: '复核通过别人发起的', params: { changeId: '9630899' }, body: { approve: true }, before: resetScopeChangeMock },
      { name: '驳回没有写原因', params: { changeId: '9630899' }, body: { approve: false }, before: resetScopeChangeMock, error: 3922 },
      { name: '驳回', params: { changeId: '9630899' }, body: { approve: false, note: '停产的证明不够' } },
      { name: '已经复核过的不能再复核', params: { changeId: '9630899' }, body: { approve: true }, error: 3911 },
    ],
  })

  mocks.define('withdrawAdminScopeChange', {
    handler: ({ params }) => detailOf(withdraw(params.changeId, true)),
    examples: [
      {
        name: '撤回自己刚发起的',
        params: { changeId: '9630905' },
        before: () => {
          resetScopeChangeMock()
          submitReduce(buyerOfEnterprise('9200005'), { categoryCodes: ['PLATE'], reason: '已停产', effectiveDate: NEXT, impactConfirmed: true }, true)
        },
      },
      { name: '不是自己发起的', params: { changeId: '9630899' }, before: resetScopeChangeMock, error: 3919 },
    ],
  })

  mocks.define('listAdminScopeChangeRecords', {
    handler: ({ params }) => page(st().records, (r) => r.recordId, params),
    examples: [
      { name: '第一页', before: resetScopeChangeMock },
      { name: '一页三条', params: { pageSize: 3 } },
    ],
  })

  mocks.define('listAdminScopeOutOfScopeRequests', {
    handler: () => ({ windowDays: 7, items: outOfScope() }),
    examples: [{ name: '近 7 日' }],
  })

  mocks.define('listAdminScopeFrequentChanges', {
    handler: () => ({ windowDays: FREQUENT_WINDOW_DAYS, threshold: FREQUENT_THRESHOLD, items: frequent() }),
    examples: [{ name: '近 90 天' }],
  })

  mocks.define('listAdminScopeLowPools', {
    handler: () => ({
      available: true,
      items: lowPools().map(({ buyer, q }) => ({
        buyerId: buyer.id, buyerName: buyer.name, categoryCode: CODE_OF[q.cat], categoryName: q.cat, poolEnterprises: buyer.pool,
        categoryPool: q.pool, shortfall: N_MIN - q.pool, directoryCandidates: 40 + ((buyer.pool + q.pool) % 160),
      })),
    }),
    examples: [{ name: '不足的购买主体和大类' }],
  })
}
