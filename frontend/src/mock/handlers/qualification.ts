/* 厂家资格认证（T-M1-08）的 mock：运营后台的厂家资格审核（PG-O03），上游厂家端的厂家资格认证（PG-U10）。
 *
 * 示例数据：
 *   - 上游厂家端“本企业”是原型的示例厂家 STP.MFRS.steel（资格品类、自产品名、品牌、关联企业、通过的日期、有效期至都取它的）；
 *     它的资格状态跟着原型的 STP.state.qual 走（和会话的 mock 一样），默认是已通过；
 *   - 别的申请企业的名称取原型公共脚本里的 M.enterprises（只是示例，和别的页面的 mock 重名与否保证不了）；
 *   - 钢材大类和品名取 M.categories，非钢材大类取 STP.NS_CAT，它下面的品名取 STP.MFRS.ns 的自产品名；
 *   - 材料清单的八项、暂停撤销的原因、两位运营（林若彤、赵启明）只写在原型的页面文件 admin/qualification-review.html 里，
 *     公共脚本里没有，这里照抄；
 *   - 大类编码、品名标识、申请编号、各个标识原型没有，大类编码用的是后端内存清单里的编码，别的按顺序编。
 * 提交、审核、暂停这些操作会改这里的内存状态，刷新页面就恢复。 */
import type {
  Qualification,
  QualificationApplication as BizApplication,
  QualificationApplicationDetail,
  QualificationApplicationListItem,
  QualificationApplicationMaterial,
  QualificationApplicationStatus,
  QualificationApplicationType,
  QualificationBrand,
  QualificationBrandDictionaryLink,
  QualificationBrandProofType,
  QualificationCategoryOption,
  QualificationCategoryStat,
  QualificationCheckResult,
  QualificationDeclaredCategory,
  QualificationDetail,
  QualificationListItem,
  QualificationMaterialItem,
  QualificationMaterialItemRequest,
  QualificationProduct,
  QualificationRecord as BizRecord,
  QualificationRecordStep,
  QualificationRegisteredCategory,
  QualificationRevokeProposal,
  QualificationStatus,
  QualificationSuspendReason,
} from '@/api/sdp-biz-api'
import type { QualificationApplication as MineApplication, QualificationMine, QualificationRecord as MineRecord } from '@/api/sdp-upstream-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'
import { readMockSession, writeMockSession } from '../session-state'

interface MockCategory {
  code: string
  name: string
  steel: boolean
  products: QualificationProduct[]
}

interface MockDeclared {
  code: string
  productIds: string[]
  decision?: 'REGISTER' | 'NOT_REGISTER'
  verifiedIds: string[]
}

interface MockApplication {
  applicationId: string
  applicationNo: string
  qualificationId: string
  type: QualificationApplicationType
  status: QualificationApplicationStatus
  submitSeq: number
  submittedByName: string
  firstSubmittedAt: string
  submittedAt: string
  categories: MockDeclared[]
  brands: QualificationBrand[]
  materials: QualificationApplicationMaterial[]
  affiliates: string[]
  reviewNote?: string
  grantedValidTo?: string
  decidedAt?: string
  firstReviewerName?: string
  firstReviewedAt?: string
  secondReviewerName?: string
  secondReviewedAt?: string
  checks: QualificationCheckResult[]
  registeredAffiliates: string[]
}

interface MockQualification {
  qualificationId: string
  enterpriseId: string
  enterpriseName: string
  status: QualificationStatus
  validFrom?: string
  validTo?: string
  reasonCode?: QualificationSuspendReason
  statusNote?: string
  affiliates: string[]
  statusChangedAt: string
  revokeProposal?: QualificationRevokeProposal
  /** 登记着的大类：编码 → 核实的自产品名的标识 */
  categories: { code: string; productIds: string[] }[]
}

interface MockUpload {
  materialId: string
  fileName: string
  contentType: string
  sizeBytes: number
  uploadedAt: string
}

interface MockState {
  categories: MockCategory[]
  items: QualificationMaterialItem[]
  qualifications: MockQualification[]
  applications: MockApplication[]
  records: BizRecord[]
  /** 本企业上传了、还没有随申请提交的材料 */
  uploads: MockUpload[]
  seq: number
}

/** 原型公共脚本 STP.MFRS 里的一个示例厂家（只列这里用到的字段） */
interface ProtoMfr {
  org: string
  brands: string[]
  quals: string[]
  prods: Record<string, string[]>
  members: string[]
  validTo: string
  passedAt: string
}

const STEEL_CODES = ['CONSTRUCTION_STEEL', 'HOT_ROLLED_COIL', 'MEDIUM_PLATE', 'COLD_ROLLED_COATED', 'PIPE', 'SECTION_STEEL', 'SPECIAL_STEEL', 'STAINLESS_STEEL']
const NON_STEEL_CODE = 'AUX_MATERIAL'
const MINE_ID = '7500000000000000100'
const MINE_ENTERPRISE = 'E100001'
const ME = '林若彤'
const OTHER_REVIEWER = '赵启明'
const MILL_ADMIN = '企业管理员'
const REMIND_DAYS = [60, 30, 7]
/** 通过率、在审时长、按品类的统计看最近多少天（后端 QualificationStatistics.RECENT_DAYS） */
const RECENT_DAYS = 90
const CHECKS: QualificationCheckResult['check'][] = ['CAPACITY', 'IN_SCOPE', 'BRAND_OWNED', 'AFFILIATES_CHECKED']
const REASONS: QualificationSuspendReason[] = ['MATERIAL_EXPIRED', 'PRODUCTION_STOPPED', 'FALSE_DECLARATION', 'SCOPE_CHANGED', 'OTHER']
const PROOFS: QualificationBrandProofType[] = ['TRADEMARK_CERTIFICATE', 'TRADEMARK_LICENSE', 'QUALITY_CERTIFICATE']
const CONTENT_TYPES = ['application/pdf', 'image/jpeg', 'image/png']
const MAX_BYTES = 10 * 1024 * 1024
/* 原型的 qual（ok、none、wait、rejected）对应的资格状态 */
const STATUS_FROM_PROTO: Record<string, QualificationStatus> = { ok: 'APPROVED', none: 'NONE', wait: 'PENDING_FIRST', rejected: 'REJECTED' }

const SEED_ITEMS: [QualificationMaterialItem['scope'], string, string, string | undefined][] = [
  ['ALL', '营业执照', '经营范围含相应产品的生产、制造或加工', undefined],
  ['ALL', '排污许可证或排污登记回执', '生产能力的证明；登记的生产经营场所与申报的品类相符', '生产能力的证明'],
  ['ALL', '工业产品生产许可证', '生产能力的证明；产品属于发证目录的提供', '生产能力的证明'],
  ['ALL', '行业主管部门的规范或准入公告', '生产能力的证明；公告名单中有该企业', '生产能力的证明'],
  ['ALL', '商标注册证或授权文件', '自有品牌的证明；每个品牌一份', '自有品牌的证明'],
  ['ALL', '产品质量证明书或合格证样本', '自有品牌的证明；带本厂厂名和品牌', '自有品牌的证明'],
  ['STEEL_EACH', '近一年的产品质量证明书样本', '每个资格品类至少一份，核对自产品类', undefined],
  ['NON_STEEL_EACH', '产品检验报告或型式检验报告', '每个申报的品名至少一份，核对自产品类', undefined],
]

let state: MockState | null = null
/** 示例请求用：把本企业的资格摆成某个状态，不跟原型的 qual 走 */
let mineOverride: QualificationStatus | null = null

const today = (): string => proto<string>('M.TODAY')
const at = (date: string, time: string): string => `${date}T${time}+08:00`
const now = (): string => at(today(), '10:00:00')
const addDays = (date: string, n: number): string => proto<(d: string, n: number) => string>('STP.addDays')(date, n)
const daysBetween = (from: string, to: string): number => Math.round((Date.parse(to) - Date.parse(from)) / 86_400_000)

function load(): MockState {
  const steel = proto<{ name: string; products: { name: string }[] }[]>('M.categories')
  const nsMfr = proto<ProtoMfr>('STP.MFRS.ns')
  const nsName = proto<string>('STP.NS_CAT')
  const product = (code: string, name: string, j: number): QualificationProduct => ({ productId: `${code}-${j + 1}`, name, enabled: true })
  const categories: MockCategory[] = [
    ...STEEL_CODES.map((code, i) => ({ code, name: steel[i]?.name ?? code, steel: true, products: (steel[i]?.products ?? []).map((p, j) => product(code, p.name, j)) })),
    { code: NON_STEEL_CODE, name: nsName, steel: false, products: (nsMfr.prods[nsName] ?? []).map((n, j) => product(NON_STEEL_CODE, n, j)) },
  ]
  const s: MockState = {
    categories,
    items: SEED_ITEMS.map(([scope, name, checkPoint, groupName], i) => ({
      itemId: String(i + 1),
      scope,
      name,
      checkPoint,
      requirement: groupName ? 'ANY_OF_GROUP' : 'REQUIRED',
      ...(groupName ? { groupName } : {}),
      enabled: true,
      sortNo: (i + 1) * 10,
      rowVersion: 1,
    })),
    qualifications: [],
    applications: [],
    records: [],
    uploads: [],
    seq: 0,
  }
  state = s

  const names = proto<(n: number, seed: number) => { name: string }[]>('M.enterprises')(8, 20261208).map((e) => e.name)
  const seed = (i: number, codes: string[], upTo: 'PENDING_FIRST' | 'PENDING_SECOND' | 'SUPPLEMENT' | 'REJECTED' | 'APPROVED', daysAgo: number, validTo?: string): MockQualification => {
    const q = newQualification(`E3000${i + 1}`, names[i])
    const day = addDays(today(), -daysAgo)
    const a = newApplication(q, 'FIRST', declaredOf(codes), [brandOf(names[i].slice(0, 2), codes)], materialsOf(codes, at(day, '09:00:00')), [], at(day, '09:30:00'))
    record(q, a, 'SUBMIT', 'NONE', 'PENDING_FIRST', { actor: 'ENTERPRISE_ADMIN', createdAt: a.submittedAt })
    if (upTo === 'PENDING_FIRST') return q
    if (upTo === 'SUPPLEMENT' || upTo === 'REJECTED') {
      const basis = upTo === 'REJECTED' ? '只做贸易，没有生产场所；质量证明书厂名为其他企业' : '请补充排污许可证，登记的生产经营场所要与申报的品类一致'
      applyFirst(q, a, upTo === 'REJECTED' ? 'REJECT' : 'SUPPLEMENT', basis, OTHER_REVIEWER, at(day, '15:00:00'))
      return q
    }
    passFirst(q, a, '排污许可证登记的生产场所与申报一致；商标注册人为本企业', OTHER_REVIEWER, at(day, '15:00:00'), validTo ?? addDays(day, 365))
    if (upTo === 'APPROVED') applySecond(q, a, 'PASS', '复核无异议', ME, at(day, '17:00:00'))
    return q
  }
  seed(0, ['CONSTRUCTION_STEEL', 'HOT_ROLLED_COIL'], 'PENDING_FIRST', 0)
  seed(1, [NON_STEEL_CODE], 'PENDING_FIRST', 1)
  seed(2, ['PIPE'], 'PENDING_SECOND', 2)
  seed(3, ['MEDIUM_PLATE', NON_STEEL_CODE], 'SUPPLEMENT', 3)
  seed(4, ['SECTION_STEEL'], 'REJECTED', 9)
  seed(5, ['STAINLESS_STEEL'], 'APPROVED', 330, addDays(today(), 35))
  const suspended = seed(6, ['PIPE'], 'APPROVED', 120)
  change(suspended, 'SUSPEND', 'SUSPENDED', 'SCOPE_CHANGED', '工商登记的经营范围已去掉“制造”，通知企业 10 个工作日内补充材料', OTHER_REVIEWER, at(addDays(today(), -3), '16:40:00'))

  loadMine(s)

  /* 资格变更：已经有资格的厂家申请增加一个大类（随可见范围变更单来的）。申请里只有要增加的大类和它的自产证明，
   * 没有品牌；在审的时候资格照常有效。放在最后建，前面那些样例的标识不变 */
  const changing = seed(7, ['HOT_ROLLED_COIL'], 'APPROVED', 200)
  const changeDay = addDays(today(), -1)
  const added = newApplication(changing, 'CHANGE', declaredOf(['MEDIUM_PLATE']), [], materialsOf(['MEDIUM_PLATE'], at(changeDay, '11:00:00'), false), [], at(changeDay, '11:20:00'))
  record(changing, added, 'SUBMIT', changing.status, changing.status, { actor: 'ENTERPRISE_ADMIN', createdAt: added.submittedAt })
  return s
}

/** 本企业（原型的示例厂家）：按要摆的状态建资格和申请 */
function loadMine(s: MockState): void {
  const status = mineOverride ?? STATUS_FROM_PROTO[proto<Record<string, string>>('STP.state').qual] ?? 'NONE'
  if (status === 'NONE') return
  const mfr = proto<ProtoMfr>('STP.MFRS.steel')
  const codes = mfr.quals.map((name) => s.categories.find((c) => c.name === name)?.code).filter((c): c is string => !!c)
  const q = newQualification(MINE_ENTERPRISE, mfr.org, MINE_ID)
  const declared = declaredOf(codes).map((d) => {
    const cat = s.categories.find((c) => c.code === d.code)
    const made = (mfr.prods[cat?.name ?? ''] ?? []).map((n) => cat?.products.find((p) => p.name === n)?.productId).filter((p): p is string => !!p)
    return made.length ? { ...d, productIds: made } : d
  })
  const submitDay = addDays(mfr.passedAt, -2)
  const a = newApplication(q, 'FIRST', declared, mfr.brands.map((b) => brandOf(b, codes)), materialsOf(codes, at(submitDay, '09:00:00')), mfr.members, at(submitDay, '09:30:00'))
  record(q, a, 'SUBMIT', 'NONE', 'PENDING_FIRST', { actor: 'ENTERPRISE_ADMIN', createdAt: a.submittedAt })
  if (status === 'PENDING_FIRST') return
  if (status === 'REJECTED') {
    applyFirst(q, a, 'REJECT', '质量证明书样本的厂名与申请企业不一致', OTHER_REVIEWER, at(addDays(submitDay, 1), '11:00:00'))
    return
  }
  passFirst(q, a, '排污许可证登记的生产场所与申报一致；商标注册人为本企业', OTHER_REVIEWER, at(addDays(submitDay, 1), '11:00:00'), mfr.validTo)
  applySecond(q, a, 'PASS', '复核无异议', ME, at(mfr.passedAt, '15:00:00'))
}

const data = (): MockState => state ?? load()

const reset = (mine: QualificationStatus | null = null): void => {
  state = null
  mineOverride = mine
}

/** 测试用：示例数据回到初始的样子 */
export function resetQualificationMock(): void {
  reset()
}

// ---------------------------------------------------------------- 造数据用的小函数

const nextId = (base: bigint): string => String(base + BigInt(++data().seq))

function newQualification(enterpriseId: string, enterpriseName: string, id?: string): MockQualification {
  const q: MockQualification = { qualificationId: id ?? nextId(7500000000000000000n), enterpriseId, enterpriseName, status: 'NONE', affiliates: [], statusChangedAt: now(), categories: [] }
  data().qualifications.push(q)
  return q
}

const declaredOf = (codes: string[]): MockDeclared[] =>
  codes.map((code) => ({ code, productIds: (data().categories.find((c) => c.code === code)?.products ?? []).slice(0, 2).map((p) => p.productId), verifiedIds: [] }))

const brandOf = (name: string, codes: string[], proofType: QualificationBrandProofType = 'TRADEMARK_CERTIFICATE', aliases: string[] = []): QualificationBrand => ({
  brandId: nextId(7520000000000000000n),
  name,
  categoryCodes: codes,
  proofType,
  aliases,
  registered: false,
})

function materialsOf(codes: string[], uploadedAt: string, withCommon = true): QualificationApplicationMaterial[] {
  const file = (itemId: string, fileName: string, categoryCode?: string): QualificationApplicationMaterial => ({
    materialId: nextId(7530000000000000000n),
    fileName,
    contentType: 'application/pdf',
    sizeBytes: 482_113,
    uploadedAt,
    itemId,
    ...(categoryCode ? { categoryCode } : {}),
  })
  const each = codes.map((code) => {
    const cat = data().categories.find((c) => c.code === code)
    return file(cat?.steel ? '7' : '8', `${cat?.name ?? code}-${cat?.steel ? '质量证明书样本' : '检验报告'}.pdf`, code)
  })
  return withCommon ? [file('1', '营业执照.pdf'), file('2', '排污许可证.pdf'), file('5', '商标注册证.pdf'), ...each] : each
}

function newApplication(q: MockQualification, type: QualificationApplicationType, categories: MockDeclared[], brands: QualificationBrand[], materials: QualificationApplicationMaterial[], affiliates: string[], submittedAt: string): MockApplication {
  const a: MockApplication = {
    applicationId: nextId(7510000000000000000n),
    applicationNo: `QA${submittedAt.slice(0, 10).replaceAll('-', '')}${String(data().applications.length + 1).padStart(4, '0')}`,
    qualificationId: q.qualificationId,
    type,
    status: 'PENDING_FIRST',
    submitSeq: 1,
    submittedByName: MILL_ADMIN,
    firstSubmittedAt: submittedAt,
    submittedAt,
    categories,
    brands,
    materials,
    affiliates,
    checks: [],
    registeredAffiliates: [],
  }
  data().applications.push(a)
  if (type === 'FIRST') setStatus(q, 'PENDING_FIRST', submittedAt)
  return a
}

function setStatus(q: MockQualification, status: QualificationStatus, at: string, reasonCode?: QualificationSuspendReason, note?: string): void {
  q.status = status
  q.statusChangedAt = at
  q.reasonCode = reasonCode
  q.statusNote = note
}

function record(q: MockQualification, a: MockApplication | null, step: QualificationRecordStep, from: QualificationStatus, to: QualificationStatus, more: Partial<BizRecord>): void {
  data().records.unshift({
    recordId: nextId(7540000000000000000n),
    qualificationId: q.qualificationId,
    ...(a ? { applicationId: a.applicationId } : {}),
    enterpriseId: q.enterpriseId,
    enterpriseName: q.enterpriseName,
    step,
    renewal: a?.type === 'RENEWAL',
    fromStatus: from,
    toStatus: to,
    actor: 'OPERATOR',
    createdAt: now(),
    ...more,
  })
}

/** 初审驳回、要求补充 */
function applyFirst(q: MockQualification, a: MockApplication, result: 'REJECT' | 'SUPPLEMENT', basis: string, by: string, when: string): void {
  const from = q.status
  a.status = result === 'REJECT' ? 'REJECTED' : 'SUPPLEMENT'
  a.reviewNote = basis
  a.firstReviewerName = by
  a.firstReviewedAt = when
  if (result === 'REJECT') a.decidedAt = when
  if (a.type === 'FIRST') setStatus(q, a.status, when, undefined, basis)
  record(q, a, 'FIRST_REVIEW', from, q.status, { result, basis, operatorName: by, createdAt: when })
}

/** 初审通过：材料都相符、四项都满足、申报的大类都登记、品牌都关联 */
function passFirst(q: MockQualification, a: MockApplication, basis: string, by: string, when: string, validTo?: string): void {
  const from = q.status
  a.status = 'PENDING_SECOND'
  a.reviewNote = basis
  a.firstReviewerName = by
  a.firstReviewedAt = when
  if (validTo) a.grantedValidTo = validTo
  if (!a.checks.length) {
    a.checks = CHECKS.map((check) => ({ check, satisfied: true }))
    a.materials.forEach((m) => (m.verdict = 'MATCHED'))
    a.categories.forEach((c) => {
      c.decision = 'REGISTER'
      c.verifiedIds = c.productIds
    })
    a.brands.forEach((b) => (b.linkDecision = true))
    a.registeredAffiliates = a.affiliates
  }
  if (a.type === 'FIRST') setStatus(q, 'PENDING_SECOND', when)
  record(q, a, 'FIRST_REVIEW', from, q.status, { result: 'PASS', basis, operatorName: by, createdAt: when })
}

function applySecond(q: MockQualification, a: MockApplication, result: 'PASS' | 'REJECT' | 'RETURN', basis: string, by: string, when: string): void {
  const from = q.status
  a.secondReviewerName = by
  a.secondReviewedAt = when
  a.reviewNote = basis
  if (result === 'RETURN') {
    a.status = 'PENDING_FIRST'
    if (a.type === 'FIRST') setStatus(q, 'PENDING_FIRST', when)
  } else if (result === 'REJECT') {
    a.status = 'REJECTED'
    a.decidedAt = when
    if (a.type === 'FIRST') setStatus(q, 'REJECTED', when, undefined, basis)
  } else if (a.type === 'CHANGE') {
    /* 资格变更通过了资格也不动：新大类由可见范围变更单在生效日登记 */
    a.status = 'APPROVED'
    a.decidedAt = when
  } else {
    a.status = 'APPROVED'
    a.decidedAt = when
    q.categories = a.categories.filter((c) => c.decision === 'REGISTER').map((c) => ({ code: c.code, productIds: c.verifiedIds }))
    q.validFrom = when.slice(0, 10)
    q.validTo = a.grantedValidTo
    q.affiliates = a.registeredAffiliates
    a.brands.forEach((b) => (b.registered = b.linkDecision === true))
    setStatus(q, 'APPROVED', when)
  }
  record(q, a, 'SECOND_REVIEW', from, q.status, { result, basis, operatorName: by, createdAt: when })
}

function change(q: MockQualification, step: QualificationRecordStep, to: QualificationStatus, reasonCode: QualificationSuspendReason | undefined, basis: string, by: string, when: string): void {
  const from = q.status
  if (to !== from) setStatus(q, to, when, reasonCode, basis)
  record(q, null, step, from, to, { ...(reasonCode ? { reasonCode } : {}), basis, operatorName: by, createdAt: when })
}

// ---------------------------------------------------------------- 登录、查找

const NOT_LOGGED_IN = '未登录或登录已失效，请重新登录'
const FORBIDDEN = '没有权限执行该操作'

function requirePortal(portal: 'admin' | 'upstream'): void {
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, NOT_LOGGED_IN)
  if (s.portal !== portal) throw mockError(1102, FORBIDDEN)
}

const asAdmin = (): void => {
  reset()
  writeMockSession({ loggedIn: true, portal: 'admin' })
}
const asUpstream = (mine: QualificationStatus = 'APPROVED') => (): void => {
  reset(mine)
  writeMockSession({ loggedIn: true, portal: 'upstream' })
}
const loggedOut = (): void => {
  writeMockSession({ loggedIn: false })
}
const asDownstream = (): void => {
  writeMockSession({ loggedIn: true, portal: 'downstream' })
}

function idOf(text: string, name: string): string {
  if (!/^[1-9]\d{0,18}$/.test(text)) throw mockError(2003, `请求参数格式不正确：${name}`)
  return text
}

function findApplication(id: string): MockApplication {
  const a = data().applications.find((x) => x.applicationId === idOf(id, 'applicationId'))
  if (!a) throw mockError(3752, '没有这份资格申请', 404)
  return a
}

function findQualification(id: string): MockQualification {
  const q = data().qualifications.find((x) => x.qualificationId === idOf(id, 'qualificationId'))
  if (!q) throw mockError(3751, '没有这份厂家资格', 404)
  return q
}

const qualificationOf = (a: MockApplication): MockQualification => findQualification(a.qualificationId)

function basisOf(text: string | undefined): string {
  const basis = text?.trim()
  if (!basis) throw mockError(3761, '须写明依据')
  return basis
}

const notAllowed = (message: string): Error => mockError(3753, message, 409)

function pageOf<T>(all: T[], cursor: string | undefined, pageSize: number | undefined): { items: T[]; nextCursor?: string } {
  const size = pageSize ?? 20
  if (!Number.isInteger(size) || size < 1 || size > 100) throw mockError(2003, '请求参数格式不正确：pageSize')
  const from = cursor === undefined ? 0 : Number(cursor)
  if (!Number.isInteger(from) || from < 0) throw mockError(2003, '分页游标无效')
  const items = all.slice(from, from + size)
  return from + size < all.length ? { items, nextCursor: String(from + size) } : { items }
}

// ---------------------------------------------------------------- 返回的结构

const categoryOf = (code: string): MockCategory => data().categories.find((c) => c.code === code) ?? { code, name: code, steel: false, products: [] }

const productsOf = (code: string, ids: string[]): QualificationProduct[] =>
  ids.map((id) => categoryOf(code).products.find((p) => p.productId === id) ?? { productId: id, name: id, enabled: false })

const optionOf = (c: MockCategory): QualificationCategoryOption => ({ categoryCode: c.code, name: c.name, steel: c.steel, accepted: true, products: c.products })

const declaredView = (d: MockDeclared): QualificationDeclaredCategory => {
  const c = categoryOf(d.code)
  return {
    categoryCode: d.code,
    name: c.name,
    steel: c.steel,
    accepted: true,
    declaredProducts: productsOf(d.code, d.productIds),
    ...(d.decision ? { decision: d.decision } : {}),
    verifiedProducts: productsOf(d.code, d.verifiedIds),
  }
}

const registeredOf = (q: MockQualification): QualificationRegisteredCategory[] =>
  q.categories.map((r) => {
    const c = categoryOf(r.code)
    return { categoryCode: r.code, name: c.name, steel: c.steel, products: productsOf(r.code, r.productIds), validFrom: q.validFrom ?? today(), validTo: q.validTo ?? today() }
  })

/** 两个应用的申请都有的那一部分 */
function mineApplicationOf(a: MockApplication): MineApplication {
  return {
    applicationId: a.applicationId,
    applicationNo: a.applicationNo,
    type: a.type,
    status: a.status,
    hasSteel: a.categories.some((c) => categoryOf(c.code).steel),
    hasNonSteel: a.categories.some((c) => !categoryOf(c.code).steel),
    submitSeq: a.submitSeq,
    submittedByName: a.submittedByName,
    firstSubmittedAt: a.firstSubmittedAt,
    submittedAt: a.submittedAt,
    categories: a.categories.map(declaredView),
    brands: a.brands.map((b) => ({ ...b })),
    materials: a.materials.map((m) => ({ ...m })),
    affiliates: a.affiliates,
    ...(a.reviewNote ? { reviewNote: a.reviewNote } : {}),
    ...(a.grantedValidTo ? { grantedValidTo: a.grantedValidTo } : {}),
    ...(a.decidedAt ? { decidedAt: a.decidedAt } : {}),
  }
}

/**
 * 运营看的品牌：现在登记着的带上它在品牌字典那边的情况。mock 里资格和品牌字典不联动：
 * 种子数据里本企业（原型里的那家厂家）的品牌算已经关联，页面上新审核通过的一律算“字典里没有同名的启用的品牌”。
 */
const withDictionaryLink = (q: MockQualification, b: QualificationBrand): QualificationBrand => {
  const dictionaryLink: QualificationBrandDictionaryLink = q.qualificationId === MINE_ID ? 'LINKED' : 'NOT_FOUND'
  return { ...b, ...(b.registered ? { dictionaryLink } : {}) }
}

function applicationOf(a: MockApplication, withMaterials = true): BizApplication {
  const q = qualificationOf(a)
  const base = mineApplicationOf(a)
  return {
    ...base,
    brands: a.brands.map((b) => withDictionaryLink(q, b)),
    materials: withMaterials ? base.materials : [],
    qualificationId: a.qualificationId,
    enterpriseId: q.enterpriseId,
    enterpriseName: q.enterpriseName,
    ...(a.firstReviewerName ? { firstReviewerName: a.firstReviewerName } : {}),
    ...(a.firstReviewedAt ? { firstReviewedAt: a.firstReviewedAt } : {}),
    ...(a.secondReviewerName ? { secondReviewerName: a.secondReviewerName } : {}),
    ...(a.secondReviewedAt ? { secondReviewedAt: a.secondReviewedAt } : {}),
    checks: a.checks,
    registeredAffiliates: a.registeredAffiliates,
  }
}

function summaryOf(q: MockQualification): Qualification {
  const granted = q.status === 'APPROVED' || q.status === 'SUSPENDED' || q.status === 'EXPIRED'
  return {
    qualificationId: q.qualificationId,
    enterpriseId: q.enterpriseId,
    enterpriseName: q.enterpriseName,
    status: q.status,
    hasSteel: q.categories.some((c) => categoryOf(c.code).steel),
    hasNonSteel: q.categories.some((c) => !categoryOf(c.code).steel),
    ...(granted && q.validFrom ? { validFrom: q.validFrom } : {}),
    ...(granted && q.validTo ? { validTo: q.validTo, remainingDays: daysBetween(today(), q.validTo) } : {}),
    ...(q.reasonCode ? { reasonCode: q.reasonCode } : {}),
    ...(q.statusNote ? { statusNote: q.statusNote } : {}),
    affiliates: q.affiliates,
    statusChangedAt: q.statusChangedAt,
    ...(q.revokeProposal ? { revokeProposal: q.revokeProposal } : {}),
    categories: registeredOf(q),
  }
}

const applicationsOf = (q: MockQualification): MockApplication[] => data().applications.filter((a) => a.qualificationId === q.qualificationId)
const latestOf = (q: MockQualification): MockApplication | undefined => applicationsOf(q).at(-1)
const openOf = (q: MockQualification): MockApplication | undefined => applicationsOf(q).find((a) => a.status !== 'APPROVED' && a.status !== 'REJECTED')
/** 还没有结论的到期复核；同时在审的资格变更不算 */
const openRenewalOf = (q: MockQualification): MockApplication | undefined => applicationsOf(q).find((a) => a.type === 'RENEWAL' && a.status !== 'APPROVED' && a.status !== 'REJECTED')
const registeredBrands = (q: MockQualification): QualificationBrand[] => applicationsOf(q).flatMap((a) => a.brands.filter((b) => b.registered).map((b) => ({ ...b })))

function hintsOf(a: MockApplication): string[] {
  const hints: string[] = []
  if (a.type === 'RENEWAL') hints.push('到期复核：材料照上一份通过的申请，厂家可以补交新的')
  if (a.submitSeq > 1) hints.push(`这是第 ${a.submitSeq} 次提交`)
  return hints
}

function applicationDetail(a: MockApplication): QualificationApplicationDetail {
  const s = data()
  return {
    application: applicationOf(a),
    qualification: summaryOf(qualificationOf(a)),
    items: s.items.filter((i) => i.enabled),
    options: a.categories.map((c) => optionOf(categoryOf(c.code))),
    hints: hintsOf(a),
    certificationStatus: 'CERTIFIED',
    /* T-M1-23：营业执照经营范围，取自企业认证，只读。模拟数据里每家都给同一段 */
    businessScope: '（模拟数据）钢铁冶炼、钢压延加工；金属制品制造、销售',
    records: s.records.filter((r) => r.applicationId === a.applicationId),
  }
}

function qualificationDetail(q: MockQualification): QualificationDetail {
  const latest = latestOf(q)
  return {
    qualification: summaryOf(q),
    brands: registeredBrands(q).map((b) => withDictionaryLink(q, b)),
    ...(latest ? { application: applicationOf(latest) } : {}),
    records: data().records.filter((r) => r.qualificationId === q.qualificationId),
  }
}

function listItemOf(q: MockQualification): QualificationListItem {
  const open = openRenewalOf(q)
  const signals: string[] = []
  if (q.revokeProposal) signals.push(`${q.revokeProposal.proposedByName} 已提出撤销，等另一人确认`)
  return { qualification: summaryOf(q), ...(open ? { openRenewalId: open.applicationId, openRenewalStatus: open.status } : {}), signals }
}

const mineOf = (): MockQualification | undefined => data().qualifications.find((q) => q.qualificationId === MINE_ID)

function mineView(): QualificationMine {
  const q = mineOf()
  const latest = q ? latestOf(q) : undefined
  const status = q?.status ?? 'NONE'
  const open = q ? openOf(q) : undefined
  const submitKind = status === 'NONE' ? 'FIRST' : open?.status === 'SUPPLEMENT' ? (open.type === 'RENEWAL' ? 'RENEWAL' : 'SUPPLEMENT') : status === 'REJECTED' || status === 'REVOKED' ? 'REAPPLY' : undefined
  const summary = q ? summaryOf(q) : undefined
  const records: MineRecord[] = data()
    .records.filter((r) => r.qualificationId === q?.qualificationId)
    .map((r) => ({
      recordId: r.recordId,
      step: r.step,
      renewal: r.renewal,
      ...(r.result ? { result: r.result } : {}),
      fromStatus: r.fromStatus,
      toStatus: r.toStatus,
      actor: r.actor,
      ...(r.reasonCode ? { reasonCode: r.reasonCode } : {}),
      ...(r.basis ? { basis: r.basis } : {}),
      createdAt: r.createdAt,
    }))
  return {
    status,
    canSubmit: submitKind !== undefined,
    ...(submitKind ? { submitKind } : {}),
    ...(q ? { qualificationId: q.qualificationId } : {}),
    hasSteel: summary?.hasSteel ?? false,
    hasNonSteel: summary?.hasNonSteel ?? false,
    ...(summary?.validFrom ? { validFrom: summary.validFrom } : {}),
    ...(summary?.validTo ? { validTo: summary.validTo } : {}),
    ...(summary?.remainingDays !== undefined ? { remainingDays: summary.remainingDays } : {}),
    remindDays: REMIND_DAYS,
    ...(q?.reasonCode ? { reasonCode: q.reasonCode } : {}),
    ...(q?.statusNote ? { statusNote: q.statusNote } : {}),
    affiliates: q?.affiliates ?? [],
    categories: q ? registeredOf(q) : [],
    brands: q ? registeredBrands(q) : [],
    ...(latest ? { application: mineApplicationOf(latest) } : {}),
    records,
  }
}

/* T-M1-23：驳回的主要原因的说法，和后端一样：这一项审核要点的叫法加上不满足时的答案 */
const REJECT_REASON_LABELS: Record<QualificationCheckResult['check'], string> = {
  CAPACITY: '是否有自己的生产能力：否',
  IN_SCOPE: '资格品类是否在受理范围内：不在',
  BRAND_OWNED: '品牌是否归其所有：否',
  AFFILIATES_CHECKED: '集团关联企业是否已核对：有疑问',
}

/** T-M1-23：和后端同一个算法。驳回的申请在四项审核要点上各被判为不满足几次，次数最多的是主要原因，并列的都给；
 * 一项不满足的都没有记的算“归不了类”。 */
function rejectReasonsOf(rejected: MockApplication[]): Pick<QualificationCategoryStat, 'mainRejectReasons' | 'rejectedUnclassified'> {
  const counts = CHECKS.map((check) => ({
    check,
    label: REJECT_REASON_LABELS[check],
    count: rejected.filter((a) => a.checks.some((c) => c.check === check && !c.satisfied)).length,
  }))
  const top = Math.max(0, ...counts.map((c) => c.count))
  return {
    mainRejectReasons: top ? counts.filter((c) => c.count === top) : [],
    rejectedUnclassified: rejected.filter((a) => !a.checks.some((c) => !c.satisfied)).length,
  }
}

function statOf(name: string, steel: boolean, codes: string[], categoryCode?: string): QualificationCategoryStat {
  const s = data()
  const apps = s.applications.filter((a) => a.categories.some((c) => codes.includes(c.code)))
  return {
    ...(categoryCode ? { categoryCode } : {}),
    name,
    steel,
    applied: apps.length,
    passed: apps.filter((a) => a.status === 'APPROVED').length,
    rejected: apps.filter((a) => a.status === 'REJECTED').length,
    inReview: apps.filter((a) => a.status !== 'APPROVED' && a.status !== 'REJECTED').length,
    ...(apps.some((a) => a.decidedAt) ? { averageReviewHours: 7.5 } : {}),
    qualifiedMills: s.qualifications.filter((q) => q.status === 'APPROVED' && q.categories.some((c) => codes.includes(c.code))).length,
    ...rejectReasonsOf(apps.filter((a) => a.status === 'REJECTED')),
  }
}

function checkItem(body: QualificationMaterialItemRequest, itemId?: string): void {
  if (!body.name?.trim() || !body.scope || !body.requirement) throw mockError(2002, '必填字段缺失')
  if (body.requirement === 'ANY_OF_GROUP' && !body.groupName?.trim()) throw mockError(3768, '“同组任选其一”的材料要写组名')
  const same = data().items.find((i) => i.itemId !== itemId && i.scope === body.scope && i.name === body.name.trim())
  if (same) throw mockError(3768, '同一个适用范围里已经有同名的材料')
}

// ---------------------------------------------------------------- 登记

export function qualificationMocks(mocks: MockRegistry<OperationTypes>): void {
  const pendingFirst = (): MockApplication => data().applications.find((a) => a.status === 'PENDING_FIRST') as MockApplication
  const pendingSecond = (): MockApplication => data().applications.find((a) => a.status === 'PENDING_SECOND') as MockApplication
  const granted = (): MockQualification => data().qualifications.find((q) => q.status === 'APPROVED' && q.qualificationId !== MINE_ID) as MockQualification
  const suspended = (): MockQualification => data().qualifications.find((q) => q.status === 'SUSPENDED') as MockQualification
  /* 示例请求里的标识要在登记时就定下来：这里先造一遍数据取出标识，每个示例跑之前 asAdmin 会重造，标识不变 */
  reset()
  const ids = { first: pendingFirst().applicationId, second: pendingSecond().applicationId, change: (data().applications.find((a) => a.type === 'CHANGE') as MockApplication).applicationId, material: pendingFirst().materials[0].materialId, granted: granted().qualificationId, suspended: suspended().qualificationId }
  reset()

  // ---------------------------------------------------------------- 运营后台：申请

  mocks.define('listAdminQualificationApplications', {
    handler({ params }) {
      requirePortal('admin')
      const kw = params.keyword?.trim()
      const rows = data()
        .applications.filter((a) => !params.status || a.status === params.status)
        .filter((a) => !params.type || a.type === params.type)
        .filter((a) => params.steel === undefined || a.categories.some((c) => categoryOf(c.code).steel === params.steel))
        .filter((a) => !kw || qualificationOf(a).enterpriseName.includes(kw))
        .sort((x, y) => (x.submittedAt < y.submittedAt ? 1 : -1))
      return pageOf(rows.map((a): QualificationApplicationListItem => ({ application: applicationOf(a, false), hints: hintsOf(a) })), params.cursor, params.pageSize)
    },
    examples: [
      { name: '全部', before: asAdmin },
      { name: '待初审，每页 1 份', params: { status: 'PENDING_FIRST', pageSize: 1 }, before: asAdmin },
      { name: '只看非钢材的首次申请', params: { steel: false, type: 'FIRST' }, before: asAdmin },
      { name: '游标不对', params: { cursor: 'x' }, before: asAdmin, error: 2003 },
      { name: '没有登录', before: loggedOut, error: 1101 },
      { name: '下游经销端的人拿不到', before: asDownstream, error: 1102 },
    ],
  })

  mocks.define('getAdminQualificationApplication', {
    handler({ params }) {
      requirePortal('admin')
      return applicationDetail(findApplication(params.applicationId))
    },
    examples: [
      { name: '待初审的', params: { applicationId: ids.first }, before: asAdmin },
      { name: '待复核的', params: { applicationId: ids.second }, before: asAdmin },
      { name: '资格变更的', params: { applicationId: ids.change }, before: asAdmin },
      { name: '没有这份申请', params: { applicationId: '7599999999999999999' }, before: asAdmin, error: 3752 },
      { name: '标识不对', params: { applicationId: 'abc' }, before: asAdmin, error: 2003 },
    ],
  })

  mocks.define('getAdminQualificationMaterialLink', {
    handler({ params }) {
      requirePortal('admin')
      const a = findApplication(params.applicationId)
      const m = a.materials.find((x) => x.materialId === idOf(params.materialId, 'materialId'))
      if (!m) throw mockError(3758, '这份材料不属于这份申请')
      return { url: `/mock/qualification-materials/${m.materialId}/${encodeURIComponent(m.fileName)}`, expireAt: at(today(), '10:05:00') }
    },
    examples: [
      { name: '看营业执照', params: { applicationId: ids.first, materialId: ids.material }, before: asAdmin },
      { name: '别的申请的材料', params: { applicationId: ids.second, materialId: ids.material }, before: asAdmin, error: 3758 },
    ],
  })

  mocks.define('firstReviewAdminQualificationApplication', {
    handler({ params, body }) {
      requirePortal('admin')
      const a = findApplication(params.applicationId)
      const q = qualificationOf(a)
      if (!body.result) throw mockError(2002, '必填字段缺失：result')
      if (body.result === 'RETURN') throw mockError(2003, '初审不能退回')
      if (a.status !== 'PENDING_FIRST') throw notAllowed('这份申请现在不在待初审')
      const change = a.type === 'CHANGE'
      if (change && body.result === 'SUPPLEMENT') throw notAllowed('资格变更的申请不能要求补充：材料不够就驳回，由厂家重新申请')
      const basis = basisOf(body.basis)
      if (body.result !== 'PASS') {
        applyFirst(q, a, body.result, basis, ME, now())
        return applicationDetail(a)
      }
      const blockers: string[] = []
      if (CHECKS.some((check) => !body.checks?.some((c) => c.check === check && c.satisfied))) blockers.push('四项审核要点须逐项满足')
      if (a.materials.some((m) => body.materials?.find((x) => x.materialId === m.materialId)?.verdict !== 'MATCHED')) blockers.push('每份材料须核对相符')
      if (a.categories.some((c) => !body.categories?.some((x) => x.categoryCode === c.code))) blockers.push('每个申报的大类须有结论')
      if (!body.categories?.some((x) => x.decision === 'REGISTER' && x.productIds?.length)) blockers.push('至少登记一个大类并核实自产品名')
      /* 资格变更只增加大类，品牌和有效期不在这里定 */
      if (!change && !body.brands?.some((b) => b.link)) blockers.push('至少关联一个品牌')
      if (!change && (!body.validTo || body.validTo <= today())) blockers.push('有效期至须晚于今天')
      if (blockers.length) throw mockError(3762, `初审通过的条件还没有满足：${blockers.join('；')}`, 409)
      a.checks = body.checks ?? []
      a.materials.forEach((m) => (m.verdict = 'MATCHED'))
      a.categories.forEach((c) => {
        const x = body.categories?.find((y) => y.categoryCode === c.code)
        c.decision = x?.decision
        c.verifiedIds = x?.decision === 'REGISTER' ? (x.productIds ?? []) : []
      })
      a.brands.forEach((b) => (b.linkDecision = body.brands?.find((x) => x.brandId === b.brandId)?.link ?? false))
      a.registeredAffiliates = change ? [] : (body.affiliates ?? [])
      passFirst(q, a, basis, ME, now(), change ? undefined : (body.validTo as string))
      return applicationDetail(a)
    },
    examples: [
      { name: '驳回', params: { applicationId: ids.first }, body: { result: 'REJECT', basis: '只做贸易，没有生产场所' }, before: asAdmin },
      { name: '要求补充', params: { applicationId: ids.first }, body: { result: 'SUPPLEMENT', basis: '请补充排污许可证' }, before: asAdmin },
      { name: '没有写依据', params: { applicationId: ids.first }, body: { result: 'REJECT' }, before: asAdmin, error: 3761 },
      { name: '通过的内容不全', params: { applicationId: ids.first }, body: { result: 'PASS', basis: '核对相符' }, before: asAdmin, error: 3762 },
      { name: '不在待初审', params: { applicationId: ids.second }, body: { result: 'REJECT', basis: '不让审' }, before: asAdmin, error: 3753 },
      { name: '资格变更不能要求补充', params: { applicationId: ids.change }, body: { result: 'SUPPLEMENT', basis: '请补充检验报告' }, before: asAdmin, error: 3753 },
      { name: '资格变更驳回', params: { applicationId: ids.change }, body: { result: 'REJECT', basis: '质量证明书厂名为其他企业' }, before: asAdmin },
    ],
  })

  mocks.define('secondReviewAdminQualificationApplication', {
    handler({ params, body }) {
      requirePortal('admin')
      const a = findApplication(params.applicationId)
      if (!body.result) throw mockError(2002, '必填字段缺失：result')
      if (body.result === 'SUPPLEMENT') throw mockError(2003, '复核不能要求补充，可以退回初审')
      if (a.status !== 'PENDING_SECOND') throw notAllowed('这份申请现在不在待复核')
      const basis = basisOf(body.basis)
      if (a.firstReviewerName === ME) throw mockError(3763, '复核人不能是初审人', 409)
      if (a.type === 'CHANGE' && body.result === 'PASS' && qualificationOf(a).status !== 'APPROVED') throw notAllowed('厂家资格现在不是有效的，资格变更不能通过')
      applySecond(qualificationOf(a), a, body.result, basis, ME, now())
      return applicationDetail(a)
    },
    examples: [
      { name: '复核通过，资格生效', params: { applicationId: ids.second }, body: { result: 'PASS', basis: '复核无异议' }, before: asAdmin },
      { name: '退回初审', params: { applicationId: ids.second }, body: { result: 'RETURN', basis: '有效期再核一下' }, before: asAdmin },
      { name: '没有写依据', params: { applicationId: ids.second }, body: { result: 'PASS' }, before: asAdmin, error: 3761 },
      { name: '不在待复核', params: { applicationId: ids.first }, body: { result: 'PASS', basis: '同意' }, before: asAdmin, error: 3753 },
    ],
  })

  // ---------------------------------------------------------------- 运营后台：资格

  mocks.define('listAdminQualifications', {
    handler({ params }) {
      requirePortal('admin')
      if (!params.scope) throw mockError(2002, '必填字段缺失：scope')
      const within = (q: MockQualification): boolean => !!q.validTo && daysBetween(today(), q.validTo) <= REMIND_DAYS[0]
      const rows = data().qualifications.filter((q) => {
        if (params.scope === 'GRANTED') return q.status === 'APPROVED'
        if (params.scope === 'EXPIRING') return q.status === 'APPROVED' && within(q)
        return q.status === params.scope
      })
      return pageOf(rows.map(listItemOf), params.cursor, params.pageSize)
    },
    examples: [
      { name: '有效的资格', params: { scope: 'GRANTED' }, before: asAdmin },
      { name: '快到期的', params: { scope: 'EXPIRING' }, before: asAdmin },
      { name: '已暂停的', params: { scope: 'SUSPENDED' }, before: asAdmin },
      { name: '每页条数不对', params: { scope: 'GRANTED', pageSize: 0 }, before: asAdmin, error: 2003 },
      { name: '上游厂家端的人拿不到', params: { scope: 'GRANTED' }, before: asUpstream(), error: 1102 },
    ],
  })

  mocks.define('getAdminQualification', {
    handler({ params }) {
      requirePortal('admin')
      return qualificationDetail(findQualification(params.qualificationId))
    },
    examples: [
      { name: '已通过的', params: { qualificationId: ids.granted }, before: asAdmin },
      { name: '已暂停的', params: { qualificationId: ids.suspended }, before: asAdmin },
      { name: '没有这份资格', params: { qualificationId: '7599999999999999999' }, before: asAdmin, error: 3751 },
    ],
  })

  mocks.define('startAdminQualificationRenewal', {
    handler({ params }) {
      requirePortal('admin')
      const q = findQualification(params.qualificationId)
      if (q.status !== 'APPROVED' && q.status !== 'EXPIRED') throw notAllowed('只有已通过、已到期的资格可以发起到期复核')
      if (openRenewalOf(q)) throw mockError(3766, '已经有一份到期复核在审', 409)
      /* 材料照上一份首次申请或到期复核的抄；资格变更的申请只有新增大类的证明，不算 */
      const last = applicationsOf(q).filter((x) => x.type !== 'CHANGE').at(-1)
      const categories = q.categories.map((c): MockDeclared => ({ code: c.code, productIds: c.productIds, verifiedIds: [] }))
      const brands = registeredBrands(q).map((b) => brandOf(b.name, b.categoryCodes, b.proofType, b.aliases))
      const materials = (last?.materials ?? []).map(({ verdict: _verdict, ...m }) => m)
      const a = newApplication(q, 'RENEWAL', categories, brands, materials, q.affiliates, now())
      a.submittedByName = ME
      record(q, a, 'RENEWAL_START', q.status, q.status, { operatorName: ME })
      return applicationDetail(a)
    },
    examples: [
      { name: '发起到期复核', params: { qualificationId: ids.granted }, before: asAdmin },
      { name: '已暂停的不能发起', params: { qualificationId: ids.suspended }, before: asAdmin, error: 3753 },
    ],
  })

  mocks.define('suspendAdminQualification', {
    handler({ params, body }) {
      requirePortal('admin')
      const q = findQualification(params.qualificationId)
      if (!body.reason || !body.basis?.trim()) throw mockError(2002, '必填字段缺失')
      if (!REASONS.includes(body.reason)) throw mockError(2003, '请求参数格式不正确：reason')
      if (q.status !== 'APPROVED') throw notAllowed('只有已通过的资格可以暂停')
      change(q, 'SUSPEND', 'SUSPENDED', body.reason, body.basis.trim(), ME, now())
      return qualificationDetail(q)
    },
    examples: [
      { name: '暂停', params: { qualificationId: ids.granted }, body: { reason: 'MATERIAL_EXPIRED', basis: '生产许可证已过期' }, before: asAdmin },
      { name: '已经暂停了', params: { qualificationId: ids.suspended }, body: { reason: 'OTHER', basis: '再暂停一次' }, before: asAdmin, error: 3753 },
    ],
  })

  mocks.define('resumeAdminQualification', {
    handler({ params, body }) {
      requirePortal('admin')
      const q = findQualification(params.qualificationId)
      if (!body.basis?.trim()) throw mockError(2002, '必填字段缺失：basis')
      if (q.status !== 'SUSPENDED') throw notAllowed('只有已暂停的资格可以恢复')
      change(q, 'RESUME', 'APPROVED', undefined, body.basis.trim(), ME, now())
      q.statusNote = undefined
      return qualificationDetail(q)
    },
    examples: [
      { name: '恢复', params: { qualificationId: ids.suspended }, body: { basis: '已补交新的营业执照，经营范围含制造' }, before: asAdmin },
      { name: '没有暂停过', params: { qualificationId: ids.granted }, body: { basis: '恢复' }, before: asAdmin, error: 3753 },
    ],
  })

  mocks.define('proposeAdminQualificationRevoke', {
    handler({ params, body }) {
      requirePortal('admin')
      const q = findQualification(params.qualificationId)
      if (!body.reason || !body.basis?.trim()) throw mockError(2002, '必填字段缺失')
      if (q.status !== 'APPROVED' && q.status !== 'SUSPENDED') throw notAllowed('只有已通过、已暂停的资格可以撤销')
      if (q.revokeProposal) throw notAllowed('已经有人提出了撤销，正在等另一人确认')
      q.revokeProposal = { proposedByName: ME, proposedAt: now(), reason: body.reason, basis: body.basis.trim() }
      change(q, 'REVOKE_PROPOSE', q.status, body.reason, body.basis.trim(), ME, now())
      return qualificationDetail(q)
    },
    examples: [
      { name: '提出撤销', params: { qualificationId: ids.granted }, body: { reason: 'FALSE_DECLARATION', basis: '核实不是生产厂家' }, before: asAdmin },
      { name: '没有写依据', params: { qualificationId: ids.granted }, body: { reason: 'OTHER', basis: ' ' }, before: asAdmin, error: 2002 },
    ],
  })

  const proposedByOther = (): void => {
    asAdmin()
    const q = findQualification(ids.suspended)
    q.revokeProposal = { proposedByName: OTHER_REVIEWER, proposedAt: at(addDays(today(), -1), '14:00:00'), reason: 'SCOPE_CHANGED', basis: '经营范围已不含制造，限期内没有补充材料' }
  }

  mocks.define('decideAdminQualificationRevoke', {
    handler({ params, body }) {
      requirePortal('admin')
      const q = findQualification(params.qualificationId)
      if (typeof body.confirm !== 'boolean') throw mockError(2002, '必填字段缺失：confirm')
      const proposal = q.revokeProposal
      if (!proposal) throw notAllowed('没有待确认的撤销')
      if (proposal.proposedByName === ME) throw mockError(3763, '撤销须由提出的人以外的另一人确认', 409)
      q.revokeProposal = undefined
      if (!body.confirm) {
        change(q, 'REVOKE_DECLINE', q.status, proposal.reason, basisOf(body.basis), ME, now())
        return qualificationDetail(q)
      }
      applicationsOf(q).forEach((a) => a.brands.forEach((b) => (b.registered = false)))
      change(q, 'REVOKE', 'REVOKED', proposal.reason, proposal.basis, ME, now())
      return qualificationDetail(q)
    },
    examples: [
      { name: '确认撤销', params: { qualificationId: ids.suspended }, body: { confirm: true }, before: proposedByOther },
      { name: '不同意', params: { qualificationId: ids.suspended }, body: { confirm: false, basis: '企业已在补充材料' }, before: proposedByOther },
      { name: '不同意要写依据', params: { qualificationId: ids.suspended }, body: { confirm: false }, before: proposedByOther, error: 3761 },
      { name: '还没有人提出', params: { qualificationId: ids.granted }, body: { confirm: true }, before: asAdmin, error: 3753 },
    ],
  })

  // ---------------------------------------------------------------- 运营后台：记录、指标卡、统计、材料清单

  mocks.define('listAdminQualificationRecords', {
    handler({ params }) {
      requirePortal('admin')
      const rows = [...data().records].sort((x, y) => (x.createdAt < y.createdAt ? 1 : -1))
      return pageOf(rows, params.cursor, params.pageSize)
    },
    examples: [
      { name: '第一页', before: asAdmin },
      { name: '每页 3 条', params: { pageSize: 3 }, before: asAdmin },
      { name: '没有登录', before: loggedOut, error: 1101 },
    ],
  })

  mocks.define('getAdminQualificationOverview', {
    handler() {
      requirePortal('admin')
      const s = data()
      const first = s.applications.filter((a) => a.status === 'PENDING_FIRST')
      const grantedRows = s.qualifications.filter((q) => q.status === 'APPROVED').map(summaryOf)
      const recent = s.applications.filter((a) => a.decidedAt && daysBetween(a.decidedAt.slice(0, 10), today()) <= RECENT_DAYS)
      return {
        pendingFirst: first.length,
        ...(first.length ? { oldestPendingFirst: first.map((a) => a.submittedAt).sort()[0] } : {}),
        pendingSecond: s.applications.filter((a) => a.status === 'PENDING_SECOND').length,
        expiringSoon: grantedRows.filter((q) => (q.remainingDays ?? Infinity) <= REMIND_DAYS[0]).length,
        expiringWindowDays: REMIND_DAYS[0],
        renewalInProgress: s.applications.filter((a) => a.type === 'RENEWAL' && a.status !== 'APPROVED' && a.status !== 'REJECTED').length,
        grantedSteelOnly: grantedRows.filter((q) => q.hasSteel && !q.hasNonSteel).length,
        grantedNonSteelOnly: grantedRows.filter((q) => !q.hasSteel && q.hasNonSteel).length,
        grantedBoth: grantedRows.filter((q) => q.hasSteel && q.hasNonSteel).length,
        recentDays: RECENT_DAYS,
        recentPassed: recent.filter((a) => a.status === 'APPROVED').length,
        recentRejected: recent.filter((a) => a.status === 'REJECTED').length,
        ...(recent.length ? { averageReviewHours: 7.5 } : {}),
        recentTruncated: false,
        /* T-M1-23：按购买主体归并以后的数。模拟数据里没有集团归并，所以和上面按企业数的三个数一样 */
        grantedBuyers: {
          total: grantedRows.filter((q) => q.hasSteel || q.hasNonSteel).length,
          steelOnly: grantedRows.filter((q) => q.hasSteel && !q.hasNonSteel).length,
          nonSteelOnly: grantedRows.filter((q) => !q.hasSteel && q.hasNonSteel).length,
          both: grantedRows.filter((q) => q.hasSteel && q.hasNonSteel).length,
          truncated: false,
        },
      }
    },
    examples: [
      { name: '指标卡', before: asAdmin },
      { name: '下游经销端的人拿不到', before: asDownstream, error: 1102 },
    ],
  })

  mocks.define('getAdminQualificationStats', {
    handler() {
      requirePortal('admin')
      const cats = data().categories
      return {
        days: RECENT_DAYS,
        categories: cats.map((c) => statOf(c.name, c.steel, [c.code], c.code)),
        steelTotal: statOf('钢材小计', true, cats.filter((c) => c.steel).map((c) => c.code)),
        nonSteelTotal: statOf('非钢材小计', false, cats.filter((c) => !c.steel).map((c) => c.code)),
        /* T-M1-23：合计一行，每份申请只算一次（statOf 按“申报了这些大类里的任何一个”取申请，本来就不重复）；steel 固定 true，没有意义 */
        total: statOf('合计', true, cats.map((c) => c.code)),
        truncated: false,
      }
    },
    examples: [
      { name: '按资格品类的统计', before: asAdmin },
      {
        /* T-M1-23：模拟数据里那份驳回的申请原来只写了依据（归不了类）；这个例子里给它记上两项不满足，看得到“驳回的主要原因” */
        name: '驳回的申请记了哪几项审核要点不满足',
        before: () => {
          asAdmin()
          const rejected = data().applications.find((a) => a.status === 'REJECTED')
          if (rejected) rejected.checks = CHECKS.map((check) => ({ check, satisfied: check !== 'CAPACITY' && check !== 'BRAND_OWNED' }))
        },
      },
    ],
  })

  mocks.define('listAdminQualificationMaterialItems', {
    handler() {
      requirePortal('admin')
      return { items: [...data().items].sort((x, y) => x.sortNo - y.sortNo) }
    },
    examples: [
      { name: '材料清单', before: asAdmin },
      { name: '没有登录', before: loggedOut, error: 1101 },
    ],
  })

  mocks.define('createAdminQualificationMaterialItem', {
    handler({ body }) {
      requirePortal('admin')
      checkItem(body)
      const s = data()
      const item: QualificationMaterialItem = {
        itemId: String(Math.max(...s.items.map((i) => Number(i.itemId))) + 1),
        scope: body.scope,
        name: body.name.trim(),
        checkPoint: body.checkPoint?.trim() ?? '',
        requirement: body.requirement,
        ...(body.requirement === 'ANY_OF_GROUP' && body.groupName ? { groupName: body.groupName.trim() } : {}),
        enabled: body.enabled ?? true,
        sortNo: body.sortNo ?? Math.max(...s.items.map((i) => i.sortNo)) + 10,
        rowVersion: 1,
      }
      s.items.push(item)
      return item
    },
    examples: [
      { name: '新增一项必传的', body: { scope: 'NON_STEEL_EACH', name: '产品认证证书', checkPoint: '属于强制认证目录的提供', requirement: 'REQUIRED' }, before: asAdmin },
      { name: '同组任选其一没有组名', body: { scope: 'ALL', name: '环评批复', requirement: 'ANY_OF_GROUP' }, before: asAdmin, error: 3768 },
      { name: '同名', body: { scope: 'ALL', name: '营业执照', requirement: 'REQUIRED' }, before: asAdmin, error: 3768 },
    ],
  })

  mocks.define('updateAdminQualificationMaterialItem', {
    handler({ params, body }) {
      requirePortal('admin')
      const item = data().items.find((i) => i.itemId === idOf(params.itemId, 'itemId'))
      if (!item) throw mockError(3101, '没有这一项材料')
      if (body.rowVersion === undefined) throw mockError(2002, '必填字段缺失：rowVersion')
      checkItem(body, item.itemId)
      if (body.rowVersion !== item.rowVersion) throw mockError(3769, '这一项刚被别人改过，请刷新后再改', 409)
      /* 钢材各大类、非钢材各大类各至少留一项启用的：每个申报的大类都要有证明材料（后端 requireEachKindCovered） */
      const after = data().items.map((i) => (i.itemId === item.itemId ? { scope: body.scope, enabled: body.enabled ?? item.enabled } : i))
      for (const [scope, label] of [['STEEL_EACH', '钢材各大类'], ['NON_STEEL_EACH', '非钢材各大类']] as const) {
        if (!after.some((i) => i.enabled && i.scope === scope)) throw mockError(3768, `“${label}”至少要留一项启用的材料：每个申报的大类都要有证明材料`)
      }
      item.scope = body.scope
      item.name = body.name.trim()
      item.checkPoint = body.checkPoint?.trim() ?? ''
      item.requirement = body.requirement
      if (body.requirement === 'ANY_OF_GROUP' && body.groupName) item.groupName = body.groupName.trim()
      else delete item.groupName
      item.enabled = body.enabled ?? item.enabled
      item.sortNo = body.sortNo ?? item.sortNo
      item.rowVersion += 1
      return item
    },
    examples: [
      { name: '改核对要点', params: { itemId: '1' }, body: { scope: 'ALL', name: '营业执照', checkPoint: '经营范围含相应产品的生产、制造或加工；在有效期内', requirement: 'REQUIRED', rowVersion: 1 }, before: asAdmin },
      { name: '行版本是旧的', params: { itemId: '1' }, body: { scope: 'ALL', name: '营业执照', requirement: 'REQUIRED', rowVersion: 9 }, before: asAdmin, error: 3769 },
      { name: '钢材各大类只剩这一项启用的，不能停', params: { itemId: '7' }, body: { scope: 'STEEL_EACH', name: '近一年的产品质量证明书样本', requirement: 'REQUIRED', enabled: false, rowVersion: 1 }, before: asAdmin, error: 3768 },
      { name: '没有这一项', params: { itemId: '99' }, body: { scope: 'ALL', name: '营业执照副本', requirement: 'REQUIRED', rowVersion: 1 }, before: asAdmin, error: 3101 },
    ],
  })

  // ---------------------------------------------------------------- 上游厂家端

  mocks.define('getUpstreamQualification', {
    handler() {
      requirePortal('upstream')
      return mineView()
    },
    examples: [
      { name: '已通过', before: asUpstream() },
      { name: '还没有申请', before: asUpstream('NONE') },
      { name: '待初审', before: asUpstream('PENDING_FIRST') },
      { name: '已驳回', before: asUpstream('REJECTED') },
      { name: '没有登录', before: loggedOut, error: 1101 },
      { name: '运营后台的人拿不到', before: asAdmin, error: 1102 },
    ],
  })

  mocks.define('getUpstreamQualificationOptions', {
    handler() {
      requirePortal('upstream')
      const s = data()
      return { categories: s.categories.map(optionOf), items: s.items.filter((i) => i.enabled).sort((x, y) => x.sortNo - y.sortNo), materialMaxBytes: MAX_BYTES, materialContentTypes: CONTENT_TYPES }
    },
    examples: [
      { name: '可以申报的大类和要交的材料', before: asUpstream('NONE') },
      { name: '下游经销端的人拿不到', before: asDownstream, error: 1102 },
    ],
  })

  mocks.define('uploadUpstreamQualificationMaterial', {
    handler({ body }) {
      requirePortal('upstream')
      if (!body.fileName?.trim() || !body.contentType || !body.contentBase64) throw mockError(2002, '必填字段缺失')
      if (!CONTENT_TYPES.includes(body.contentType)) throw mockError(3767, '只能上传 PDF、JPG、PNG 文件')
      if (!/^[A-Za-z0-9+/]+={0,2}$/.test(body.contentBase64)) throw mockError(2003, '请求参数格式不正确：contentBase64')
      const sizeBytes = Math.floor((body.contentBase64.length * 3) / 4)
      if (sizeBytes > MAX_BYTES) throw mockError(3767, '文件太大')
      const file: MockUpload = { materialId: nextId(7530000000000000000n), fileName: body.fileName.trim(), contentType: body.contentType, sizeBytes, uploadedAt: now() }
      data().uploads.push(file)
      return file
    },
    examples: [
      { name: '上传一份 PDF', body: { fileName: '营业执照.pdf', contentType: 'application/pdf', contentBase64: 'JVBERi0xLjQK' }, before: asUpstream('NONE') },
      { name: '文件类型不对', body: { fileName: '说明.docx', contentType: 'application/msword', contentBase64: 'JVBERi0xLjQK' }, before: asUpstream('NONE'), error: 3767 },
    ],
  })

  mocks.define('submitUpstreamQualification', {
    handler({ body }) {
      requirePortal('upstream')
      const s = data()
      if (!body.categories?.length) throw mockError(2002, '必填字段缺失：categories')
      if (body.committed !== true) throw mockError(3760, '须确认申报内容属实')
      const view = mineView()
      if (!view.canSubmit) throw notAllowed('现在不能提交申请')
      const declared = body.categories.map((c): MockDeclared => {
        const cat = s.categories.find((x) => x.code === c.categoryCode)
        if (!cat) throw mockError(3755, '申报的大类不在可以申报的范围里')
        if (!c.productIds?.length || c.productIds.some((id) => !cat.products.some((p) => p.productId === id))) throw mockError(3756, '每个大类至少选一个它下面的品名')
        return { code: cat.code, productIds: c.productIds, verifiedIds: [] }
      })
      const codes = declared.map((d) => d.code)
      if (!body.brands?.length) throw mockError(3759, '至少申报一个自有品牌')
      const brands = body.brands.map((b) => {
        if (!b.name?.trim() || !b.categoryCodes?.length || b.categoryCodes.some((c) => !codes.includes(c)) || (b.proofType && !PROOFS.includes(b.proofType))) throw mockError(3759, '品牌要写名称，适用的大类要在申报的大类里')
        return brandOf(b.name.trim(), b.categoryCodes, b.proofType, b.aliases ?? [])
      })
      const materials = (body.materials ?? []).map((m): QualificationApplicationMaterial => {
        const file = s.uploads.find((u) => u.materialId === m.materialId) ?? latestMaterial(m.materialId)
        if (!file) throw mockError(3758, '材料不是本企业上传的')
        if (!s.items.some((i) => i.itemId === m.itemId && i.enabled)) throw mockError(3758, '材料对应的清单项不对')
        return { materialId: file.materialId, fileName: file.fileName, contentType: file.contentType, sizeBytes: file.sizeBytes, uploadedAt: file.uploadedAt, itemId: m.itemId, ...(m.categoryCode ? { categoryCode: m.categoryCode } : {}) }
      })
      const has = (itemId: string, code?: string): boolean => materials.some((m) => m.itemId === itemId && (!code || m.categoryCode === code))
      const required = s.items.filter((i) => i.enabled && i.requirement === 'REQUIRED')
      const missing = required.some((i) => (i.scope === 'ALL' ? !has(i.itemId) : declared.some((d) => categoryOf(d.code).steel === (i.scope === 'STEEL_EACH') && !has(i.itemId, d.code))))
      const groups = [...new Set(s.items.filter((i) => i.enabled && i.requirement === 'ANY_OF_GROUP').map((i) => i.groupName))]
      if (missing || groups.some((g) => !s.items.some((i) => i.groupName === g && has(i.itemId)))) throw mockError(3757, '证明材料不齐')

      const q = mineOf() ?? newQualification(MINE_ENTERPRISE, proto<ProtoMfr>('STP.MFRS.steel').org, MINE_ID)
      const open = openOf(q)
      const from = q.status
      let a: MockApplication
      if (open) {
        a = open
        Object.assign(a, { status: 'PENDING_FIRST', submitSeq: a.submitSeq + 1, submittedAt: now(), categories: declared, brands, materials, affiliates: body.affiliates ?? [], checks: [] })
        if (a.type === 'FIRST') setStatus(q, 'PENDING_FIRST', now())
      } else {
        a = newApplication(q, 'FIRST', declared, brands, materials, body.affiliates ?? [], now())
      }
      s.uploads = []
      record(q, a, 'SUBMIT', from, q.status, { actor: 'ENTERPRISE_ADMIN' })
      return mineView()
    },
    examples: [
      {
        name: '第一次提交',
        before: () => {
          asUpstream('NONE')()
          data().uploads = ['7530000000000000901', '7530000000000000902', '7530000000000000903', '7530000000000000904'].map((materialId) => ({ materialId, fileName: '证明.pdf', contentType: 'application/pdf', sizeBytes: 1024, uploadedAt: now() }))
        },
        body: {
          categories: [{ categoryCode: 'CONSTRUCTION_STEEL', productIds: ['CONSTRUCTION_STEEL-1'] }],
          brands: [{ name: '东岳', categoryCodes: ['CONSTRUCTION_STEEL'], proofType: 'TRADEMARK_CERTIFICATE' }],
          materials: [
            { materialId: '7530000000000000901', itemId: '1' },
            { materialId: '7530000000000000902', itemId: '2' },
            { materialId: '7530000000000000903', itemId: '5' },
            { materialId: '7530000000000000904', itemId: '7', categoryCode: 'CONSTRUCTION_STEEL' },
          ],
          affiliates: ['东岳特钢有限公司'],
          committed: true,
        },
      },
      { name: '没有确认申报属实', before: asUpstream('NONE'), body: { categories: [{ categoryCode: 'PIPE', productIds: ['PIPE-1'] }], committed: false }, error: 3760 },
      { name: '材料不齐', before: asUpstream('NONE'), body: { categories: [{ categoryCode: 'PIPE', productIds: ['PIPE-1'] }], brands: [{ name: '东岳', categoryCodes: ['PIPE'] }], committed: true }, error: 3757 },
      { name: '已通过的不能再提交', before: asUpstream(), body: { categories: [{ categoryCode: 'PIPE', productIds: ['PIPE-1'] }], committed: true }, error: 3753 },
    ],
  })
}

/** 补充以后重新提交时，可以接着用上一次提交的材料 */
function latestMaterial(materialId: string): MockUpload | undefined {
  const q = mineOf()
  return q ? latestOf(q)?.materials.find((m) => m.materialId === materialId) : undefined
}
