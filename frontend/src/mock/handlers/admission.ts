/* 下游准入与入驻（T-M1-10）的 mock：运营后台的准入审核和意向登记（PG-O02、PG-O05），下游经销端的准入申请、协议确认、入驻进度（PG-D01）。
 *
 * 示例数据：
 *   - 申请企业的名称取原型公共脚本里的 M.enterprises（和企业管理页的 mock 是同一批函数，种子不同，不和已入驻的那 59 家重名的保证不了，只是示例）；
 *     下游经销端“本企业”是原型的示例经销企业 STP.ENTS.steel，它已经入驻，所以申请是已通过；
 *   - 钢材大类的名称取 M.categories，非钢材大类取 STP.NS_CAT；不在受理范围内的五个示例大类（水泥、五金工具、电线电缆、砂石、焊材）
 *     只写在原型的页面文件 admin/ns-downstream.html 里，公共脚本里没有，这里照抄名称；
 *   - 大类编码原型没有，用的是后端内存清单（InMemoryAcceptedCategoryLookup）里的编码；
 *   - 原型没有的字段（申请标识、提交次数、协议版本号、各个时间）按原型的“今天”推出来。
 * 审核、提交、确认会改这里的内存状态，刷新页面就恢复。 */
import type {
  AdmissionAgreementSigning as BizSigning,
  AdmissionApproveBlocker,
  AdmissionCategory,
  AdmissionConclusion,
  AdmissionDetail,
  AdmissionListItem,
  AdmissionOnboardingStep,
  AdmissionOnboardingStepCode,
  AdmissionStatus,
  AdmissionSupplementItem,
  AdmissionBusinessForm,
} from '@/api/sdp-biz-api'
import type { AdmissionAgreement, AdmissionApplication, AdmissionMine } from '@/api/sdp-downstream-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'
import { readMockSession, writeMockSession } from '../session-state'

interface MockCategory {
  code: string
  name: string
  steel: boolean
  accepted: boolean
}

interface MockApplication {
  applicationId: string
  enterpriseId: string
  enterpriseName: string
  status: AdmissionStatus
  businessForm: AdmissionBusinessForm
  /** 申报的大类编码，第一个是主营 */
  categories: string[]
  submittedAt: string
  submitCount: number
  certified: boolean
  agreed: boolean
  contactName: string
  conclusion?: AdmissionConclusion
  supplementItems?: AdmissionSupplementItem[]
  reviewNote?: string
  reviewedAt?: string
  scopeNoticedAt?: string
}

interface MockState {
  categories: MockCategory[]
  applications: MockApplication[]
  /** 下游经销端“本企业”的申请 */
  mine: MockApplication
}

const AGREEMENT_VERSION = 'V1.0'
const AGREEMENT_TITLE = '数据授权协议'

/* 后端内存清单里钢材大类的编码，顺序和原型 M.categories 的八个钢材大类一致 */
const STEEL_CODES = ['CONSTRUCTION_STEEL', 'HOT_ROLLED_COIL', 'MEDIUM_PLATE', 'COLD_ROLLED_COATED', 'PIPE', 'SECTION_STEEL', 'SPECIAL_STEEL', 'STAINLESS_STEEL']
const OUT_OF_SCOPE: [string, string][] = [
  ['NS_CEMENT', '水泥'],
  ['NS_HARDWARE', '五金工具'],
  ['NS_CABLE', '电线电缆'],
  ['NS_AGGREGATE', '砂石'],
  ['NS_WELDING', '焊材'],
]

const STEP_TITLES: [AdmissionOnboardingStepCode, string, boolean][] = [
  ['CERTIFICATION', '企业认证', false],
  ['AGREEMENT', '签署《数据授权协议》', false],
  ['UPLOAD_SETTINGS', '粒度与价格设置', false],
  ['APP_KEY', '创建应用与密钥', true],
  ['SANDBOX', '沙箱联调', true],
  ['UPLOAD_RULES', '设置上传条件规则', false],
  ['MAPPING', '物料与仓库映射', true],
  ['FIRST_UPLOAD', '首次上传', false],
]

let state: MockState | null = null

const today = (): string => proto<string>('M.TODAY')
const at = (date: string, time: string): string => `${date}T${time}+08:00`

function load(): MockState {
  const addDays = proto<(d: string, n: number) => string>('STP.addDays')
  const steelNames = proto<{ name: string }[]>('M.categories').map((c) => c.name)
  const categories: MockCategory[] = [
    ...STEEL_CODES.map((code, i) => ({ code, name: steelNames[i] ?? code, steel: true, accepted: true })),
    { code: 'AUX_MATERIAL', name: proto<string>('STP.NS_CAT'), steel: false, accepted: true },
    ...OUT_OF_SCOPE.map(([code, name]) => ({ code, name, steel: false, accepted: false })),
  ]
  const names = proto<(n: number, seed: number) => { id: string; name: string }[]>('M.enterprises')(6, 20261130).map((e) => e.name)
  const row = (i: number, status: AdmissionStatus, form: AdmissionBusinessForm, cats: string[], extra: Partial<MockApplication> = {}): MockApplication => ({
    applicationId: String(7400000000000000001n + BigInt(i)),
    enterpriseId: `E2000${i + 1}`,
    enterpriseName: names[i],
    status,
    businessForm: form,
    categories: cats,
    submittedAt: at(addDays(today(), -i), '09:30:00'),
    submitCount: 1,
    certified: true,
    agreed: true,
    contactName: `联系人${i + 1}`,
    ...extra,
  })
  const applications = [
    row(0, 'PENDING', 'TRADER', ['CONSTRUCTION_STEEL', 'AUX_MATERIAL']),
    row(1, 'PENDING', 'TRADER', ['AUX_MATERIAL', 'NS_HARDWARE']),
    row(2, 'PENDING', 'TRADER', ['NS_CEMENT', 'NS_AGGREGATE'], { agreed: false }),
    row(3, 'PENDING', 'PROCESSOR', ['MEDIUM_PLATE']),
    row(4, 'RETURNED', 'TRADER', ['PIPE'], { certified: false, conclusion: 'RETURN', supplementItems: ['CERTIFICATION'], reviewedAt: at(today(), '10:00:00') }),
    row(5, 'INTENT', 'TRADER', ['NS_CABLE'], { conclusion: 'REGISTER_INTENT', reviewedAt: at(today(), '10:00:00') }),
  ]
  const mine: MockApplication = {
    applicationId: '7400000000000000100',
    enterpriseId: 'E100000',
    enterpriseName: proto<string>('STP.ENTS.steel.org'),
    status: 'APPROVED',
    businessForm: 'TRADER',
    categories: ['CONSTRUCTION_STEEL', 'HOT_ROLLED_COIL', 'AUX_MATERIAL'],
    submittedAt: at(proto<string>('M.REF.hy.confirmedAt'), '09:00:00'),
    submitCount: 1,
    certified: true,
    agreed: true,
    contactName: '企业管理员',
    conclusion: 'APPROVE',
    reviewedAt: at(proto<string>('M.REF.hy.confirmedAt'), '15:00:00'),
  }
  return { categories, applications, mine }
}

const data = (): MockState => (state ??= load())

/** 把示例数据恢复成刚打开页面的样子（示例请求之间互不影响；页面的组件测试也用） */
export const resetAdmissionMock = (): void => {
  state = null
}
const reset = resetAdmissionMock

const NOT_LOGGED_IN = '未登录或登录已失效，请重新登录'
const FORBIDDEN = '没有权限执行该操作'

function requirePortal(portal: 'admin' | 'downstream'): void {
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, NOT_LOGGED_IN)
  if (s.portal !== portal) throw mockError(1102, FORBIDDEN)
}

const asAdmin = (): void => {
  reset()
  writeMockSession({ loggedIn: true, portal: 'admin' })
}
const asDownstream = (): void => {
  reset()
  writeMockSession({ loggedIn: true, portal: 'downstream' })
}

function categoriesOf(a: MockApplication): AdmissionCategory[] {
  return a.categories.map((code, i) => {
    const c = data().categories.find((x) => x.code === code)
    return { categoryCode: code, name: c?.name ?? code, steel: c?.steel ?? false, accepted: c?.accepted ?? false, main: i === 0 }
  })
}

const nonSteelOnly = (a: MockApplication): boolean => categoriesOf(a).every((c) => !c.steel)

function blockersOf(a: MockApplication): AdmissionApproveBlocker[] {
  const out: AdmissionApproveBlocker[] = []
  if (categoriesOf(a).every((c) => !c.accepted)) out.push('NO_ACCEPTED_CATEGORY')
  if (a.businessForm !== 'TRADER') out.push('FORM_NOT_ADMITTED')
  if (!a.certified) out.push('NOT_CERTIFIED')
  if (!a.agreed) out.push('AGREEMENT_NOT_CONFIRMED')
  return out
}

/** 和后端一样的规则：全部不在受理范围内只能登记意向；企业类型没纳入只能暂缓；其余看能不能通过；退回补充总是可以 */
function allowedOf(a: MockApplication): AdmissionConclusion[] {
  if (a.status !== 'PENDING') return []
  const blockers = blockersOf(a)
  if (blockers.includes('NO_ACCEPTED_CATEGORY')) return ['REGISTER_INTENT', 'RETURN']
  if (blockers.includes('FORM_NOT_ADMITTED')) return ['DEFER', 'RETURN']
  return blockers.length ? ['RETURN'] : ['APPROVE', 'RETURN']
}

function signingsOf(a: MockApplication): BizSigning[] {
  if (!a.agreed) return []
  return [{ signingId: `${a.applicationId}1`, agreementType: 'DATA_AUTHORIZATION', agreementVersion: AGREEMENT_VERSION, signerName: a.contactName, signedAt: a.submittedAt, current: true }]
}

function listItemOf(a: MockApplication): AdmissionListItem {
  const item: AdmissionListItem = {
    applicationId: a.applicationId,
    enterpriseId: a.enterpriseId,
    enterpriseName: a.enterpriseName,
    status: a.status,
    businessForm: a.businessForm,
    nonSteelOnly: nonSteelOnly(a),
    categories: categoriesOf(a),
    source: 'SELF_REGISTERED',
    certifiedAtSubmit: a.certified,
    agreementConfirmed: a.agreed,
    submittedAt: a.submittedAt,
    submitCount: a.submitCount,
    contactName: a.contactName,
  }
  if (a.reviewedAt) item.reviewedAt = a.reviewedAt
  if (a.scopeNoticedAt) item.scopeNoticedAt = a.scopeNoticedAt
  return item
}

function detailOf(a: MockApplication): AdmissionDetail {
  const detail: AdmissionDetail = {
    applicationId: a.applicationId,
    enterpriseId: a.enterpriseId,
    enterpriseName: a.enterpriseName,
    status: a.status,
    businessForm: a.businessForm,
    nonSteelOnly: nonSteelOnly(a),
    categories: categoriesOf(a),
    source: 'SELF_REGISTERED',
    certificationStatus: a.certified ? 'CERTIFIED' : 'IN_REVIEW',
    agreementConfirmed: a.agreed,
    submittedAt: a.submittedAt,
    firstSubmittedAt: a.submittedAt,
    submitCount: a.submitCount,
    contactName: a.contactName,
    allowedConclusions: allowedOf(a),
    approveBlockers: a.status === 'PENDING' ? blockersOf(a) : [],
    signings: signingsOf(a),
  }
  if (a.conclusion) detail.conclusion = a.conclusion
  if (a.supplementItems) detail.supplementItems = a.supplementItems
  if (a.reviewNote) detail.reviewNote = a.reviewNote
  if (a.reviewedAt) detail.reviewedAt = a.reviewedAt
  if (a.scopeNoticedAt) detail.scopeNoticedAt = a.scopeNoticedAt
  return detail
}

function find(applicationId: string): MockApplication {
  if (!/^\d+$/.test(applicationId)) throw mockError(2003, '请求参数格式不正确：applicationId')
  const hit = [...data().applications, data().mine].find((a) => a.applicationId === applicationId)
  if (!hit) throw mockError(3640, '准入申请不存在', 404)
  return hit
}

/** 入驻步骤：已通过的示例企业做到了“物料与仓库映射”，和原型工作台的示例一致（映射进行中，其余已完成）；没通过的只有前两步有进展 */
function stepsOf(a: MockApplication | undefined): AdmissionOnboardingStep[] {
  return STEP_TITLES.map(([stepCode, title, technical]) => {
    let status: AdmissionOnboardingStep['status'] = 'TODO'
    if (a?.status === 'APPROVED') status = stepCode === 'MAPPING' ? 'DOING' : 'DONE'
    else if (a && stepCode === 'CERTIFICATION') status = 'DOING'
    else if (a?.agreed && stepCode === 'AGREEMENT') status = 'DONE'
    const shown = stepCode === 'UPLOAD_SETTINGS' && a && nonSteelOnly(a) ? '粒度设置' : title
    return { stepCode, title: shown, status, technical }
  })
}

const TRANSITION: Record<AdmissionConclusion, AdmissionStatus> = { APPROVE: 'APPROVED', RETURN: 'RETURNED', REGISTER_INTENT: 'INTENT', DEFER: 'DEFERRED' }

function mineOf(a: MockApplication | undefined): AdmissionMine {
  if (!a) return { submitted: false, canSubmit: true }
  const application: AdmissionApplication = {
    applicationId: a.applicationId,
    status: a.status,
    businessForm: a.businessForm,
    nonSteelOnly: nonSteelOnly(a),
    categories: categoriesOf(a),
    submittedAt: a.submittedAt,
    submitCount: a.submitCount,
  }
  if (a.conclusion) application.conclusion = a.conclusion
  if (a.supplementItems) application.supplementItems = a.supplementItems
  if (a.reviewNote) application.reviewNote = a.reviewNote
  if (a.reviewedAt) application.reviewedAt = a.reviewedAt
  return { submitted: true, canSubmit: a.status === 'RETURNED' || a.status === 'INTENT', application }
}

function agreementOf(a: MockApplication): AdmissionAgreement {
  const agreement: AdmissionAgreement = {
    agreementType: 'DATA_AUTHORIZATION',
    version: AGREEMENT_VERSION,
    title: AGREEMENT_TITLE,
    effectiveAt: at('2026-01-01', '00:00:00'),
    confirmed: a.agreed,
  }
  const signing = signingsOf(a)[0]
  if (signing) agreement.signing = signing
  return agreement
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

export function admissionMocks(mocks: MockRegistry<OperationTypes>): void {
  // ---------------------------------------------------------------- 运营后台

  mocks.define('listAdminAdmissions', {
    handler({ params }) {
      requirePortal('admin')
      const rows = data().applications.filter((a) => !params.status || a.status === params.status)
      return pageOf(rows.map(listItemOf), params.cursor, params.pageSize)
    },
    examples: [
      { name: '全部', before: asAdmin },
      { name: '待审核，每页 2 份', params: { status: 'PENDING', pageSize: 2 }, before: asAdmin },
      { name: '意向登记', params: { status: 'INTENT' }, before: asAdmin },
      { name: '游标不对', params: { cursor: 'x' }, before: asAdmin, error: 2003 },
      { name: '没有登录', before: () => writeMockSession({ loggedIn: false }), error: 1101 },
      { name: '下游经销端的人拿不到', before: () => writeMockSession({ loggedIn: true, portal: 'downstream' }), error: 1102 },
    ],
  })

  mocks.define('getAdminAdmission', {
    handler({ params }) {
      requirePortal('admin')
      return detailOf(find(params.applicationId))
    },
    examples: [
      { name: '可以通过的', params: { applicationId: '7400000000000000001' }, before: asAdmin },
      { name: '全部不在受理范围内的', params: { applicationId: '7400000000000000003' }, before: asAdmin },
      { name: '加工企业', params: { applicationId: '7400000000000000004' }, before: asAdmin },
      { name: '退回补充的', params: { applicationId: '7400000000000000005' }, before: asAdmin },
      { name: '没有这份申请', params: { applicationId: '7499999999999999999' }, before: asAdmin, error: 3640 },
      { name: '上游厂家端的人拿不到', params: { applicationId: '7400000000000000001' }, before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })

  mocks.define('reviewAdminAdmission', {
    handler({ params, body }) {
      requirePortal('admin')
      const a = find(params.applicationId)
      if (a.status !== 'PENDING') throw mockError(3641, '准入申请当前的状态不允许这个操作', 409)
      if (body.conclusion === 'RETURN' && !body.supplementItems?.length) throw mockError(3651, '退回补充须列出需要补充的内容')
      if (!allowedOf(a).includes(body.conclusion)) {
        const blockers = blockersOf(a)
        if (body.conclusion === 'REGISTER_INTENT') throw mockError(3648, '申报的经营大类里有在受理范围内的，不能登记意向', 409)
        if (body.conclusion === 'DEFER') throw mockError(3649, '这份申请不符合暂缓的条件', 409)
        if (blockers.includes('NO_ACCEPTED_CATEGORY')) throw mockError(3645, '申报的经营大类都不在受理范围内，不能通过', 409)
        if (blockers.includes('FORM_NOT_ADMITTED')) throw mockError(3646, '这类企业本版没有纳入接入范围，不能通过', 409)
        if (blockers.includes('NOT_CERTIFIED')) throw mockError(3281, '企业还没有通过企业认证', 409)
        throw mockError(3647, '企业还没有确认现行的数据授权协议，不能通过', 409)
      }
      a.status = TRANSITION[body.conclusion]
      a.conclusion = body.conclusion
      a.reviewedAt = at(today(), '11:00:00')
      delete a.supplementItems
      delete a.reviewNote
      if (body.conclusion === 'RETURN') a.supplementItems = body.supplementItems
      if (body.note) a.reviewNote = body.note
      return detailOf(a)
    },
    examples: [
      { name: '通过', params: { applicationId: '7400000000000000001' }, body: { conclusion: 'APPROVE' }, before: asAdmin },
      { name: '退回补充', params: { applicationId: '7400000000000000002' }, body: { conclusion: 'RETURN', supplementItems: ['CATEGORY_NOTE', 'OTHER'], note: '请说明五金工具的具体品类' }, before: asAdmin },
      { name: '登记意向', params: { applicationId: '7400000000000000003' }, body: { conclusion: 'REGISTER_INTENT' }, before: asAdmin },
      { name: '暂缓', params: { applicationId: '7400000000000000004' }, body: { conclusion: 'DEFER', note: '加工企业，待业务方确认' }, before: asAdmin },
      { name: '全部不在受理范围内的不能通过', params: { applicationId: '7400000000000000003' }, body: { conclusion: 'APPROVE' }, before: asAdmin, error: 3645 },
      { name: '加工企业不能通过', params: { applicationId: '7400000000000000004' }, body: { conclusion: 'APPROVE' }, before: asAdmin, error: 3646 },
      { name: '有在受理范围内的大类不能登记意向', params: { applicationId: '7400000000000000001' }, body: { conclusion: 'REGISTER_INTENT' }, before: asAdmin, error: 3648 },
      { name: '退回补充没有列要补充的内容', params: { applicationId: '7400000000000000001' }, body: { conclusion: 'RETURN' }, before: asAdmin, error: 3651 },
      { name: '不在待审核的不能审核', params: { applicationId: '7400000000000000005' }, body: { conclusion: 'APPROVE' }, before: asAdmin, error: 3641 },
    ],
  })

  mocks.define('reopenAdminAdmission', {
    handler({ params, body }) {
      requirePortal('admin')
      const a = find(params.applicationId)
      if (!body.reason.trim()) throw mockError(3652, '须写明依据')
      if (a.status !== 'DEFERRED') throw mockError(3641, '准入申请当前的状态不允许这个操作', 409)
      a.status = 'PENDING'
      return detailOf(a)
    },
    examples: [
      {
        name: '暂缓的放回待审核',
        params: { applicationId: '7400000000000000004' },
        body: { reason: '业务方确认纳入加工企业' },
        before: () => {
          asAdmin()
          data().applications[3].status = 'DEFERRED'
        },
      },
      { name: '不在暂缓的不能放回', params: { applicationId: '7400000000000000001' }, body: { reason: '业务方确认' }, before: asAdmin, error: 3641 },
    ],
  })

  mocks.define('notifyAdminAdmissionScopeOpened', {
    handler({ params }) {
      requirePortal('admin')
      const a = find(params.applicationId)
      if (a.status !== 'INTENT') throw mockError(3641, '准入申请当前的状态不允许这个操作', 409)
      if (categoriesOf(a).every((c) => !c.accepted)) throw mockError(3650, '申报的经营大类还都不在受理范围内', 409)
      a.scopeNoticedAt = at(today(), '11:00:00')
      return { noticedCount: 1 }
    },
    examples: [
      {
        name: '电线电缆开始受理以后通知',
        params: { applicationId: '7400000000000000006' },
        before: () => {
          asAdmin()
          data().categories.find((c) => c.code === 'NS_CABLE')!.accepted = true
        },
      },
      { name: '申报的大类还都不在受理范围内', params: { applicationId: '7400000000000000006' }, before: asAdmin, error: 3650 },
    ],
  })

  mocks.define('notifyAdminAdmissionScopeOpenedByCategories', {
    handler({ body }) {
      requirePortal('admin')
      for (const code of body.categoryCodes) {
        const c = data().categories.find((x) => x.code === code)
        if (!c) throw mockError(3643, '申报的经营大类不存在或已停用')
        if (!c.accepted) throw mockError(3650, '申报的经营大类还都不在受理范围内', 409)
      }
      const hit = data().applications.filter((a) => a.status === 'INTENT' && a.categories.some((code) => body.categoryCodes.includes(code)))
      for (const a of hit) a.scopeNoticedAt = at(today(), '11:00:00')
      return { noticedCount: hit.length }
    },
    examples: [
      {
        name: '电线电缆开始受理',
        body: { categoryCodes: ['NS_CABLE'] },
        before: () => {
          asAdmin()
          data().categories.find((c) => c.code === 'NS_CABLE')!.accepted = true
        },
      },
      { name: '给的大类还不在受理范围内', body: { categoryCodes: ['NS_CEMENT'] }, before: asAdmin, error: 3650 },
      { name: '没有这个大类', body: { categoryCodes: ['NS_NOPE'] }, before: asAdmin, error: 3643 },
    ],
  })

  mocks.define('getAdminEnterpriseOnboarding', {
    handler({ params }) {
      requirePortal('admin')
      const a = [...data().applications, data().mine].find((x) => x.enterpriseId === params.enterpriseId)
      const steps = stepsOf(a)
      const progress: OperationTypes['getAdminEnterpriseOnboarding']['data'] = {
        nonSteelOnly: a ? nonSteelOnly(a) : false,
        doneCount: steps.filter((s) => s.status === 'DONE').length,
        totalCount: steps.length,
        steps,
        signings: a ? signingsOf(a) : [],
      }
      if (a) progress.admissionStatus = a.status
      return progress
    },
    examples: [
      { name: '已入驻的示例经销企业', params: { enterpriseId: 'E100000' }, before: asAdmin },
      { name: '还在待审核的企业', params: { enterpriseId: 'E20001' }, before: asAdmin },
      { name: '没有提交过申请的企业', params: { enterpriseId: 'E999999' }, before: asAdmin },
      { name: '下游经销端的人拿不到', params: { enterpriseId: 'E100000' }, before: () => writeMockSession({ loggedIn: true, portal: 'downstream' }), error: 1102 },
    ],
  })

  // ---------------------------------------------------------------- 下游经销端

  mocks.define('listDownstreamAdmissionCategoryOptions', {
    handler() {
      requirePortal('downstream')
      return { items: data().categories.map((c) => ({ categoryCode: c.code, name: c.name, steel: c.steel, accepted: c.accepted })) }
    },
    examples: [
      { name: '可以申报的大类', before: asDownstream },
      { name: '运营后台的人拿不到', before: () => writeMockSession({ loggedIn: true, portal: 'admin' }), error: 1102 },
    ],
  })

  mocks.define('getDownstreamAdmission', {
    handler() {
      requirePortal('downstream')
      return mineOf(data().mine)
    },
    examples: [
      { name: '已通过的示例经销企业', before: asDownstream },
      { name: '没有登录', before: () => writeMockSession({ loggedIn: false }), error: 1101 },
    ],
  })

  mocks.define('submitDownstreamAdmission', {
    handler({ body }) {
      requirePortal('downstream')
      const mine = data().mine
      if (mine.status !== 'RETURNED' && mine.status !== 'INTENT') throw mockError(3641, '准入申请当前的状态不允许这个操作', 409)
      const codes = body.categories.map((c) => c.categoryCode)
      if (!codes.length || codes.some((code) => !data().categories.some((c) => c.code === code))) throw mockError(3643, '申报的经营大类不存在或已停用')
      if (body.categories.filter((c) => c.main).length !== 1) throw mockError(3644, '须从申报的经营大类里标出一个主营大类')
      const main = body.categories.find((c) => c.main)!.categoryCode
      mine.categories = [main, ...codes.filter((code) => code !== main)]
      mine.businessForm = body.businessForm
      mine.status = 'PENDING'
      mine.submitCount += 1
      mine.submittedAt = at(today(), '11:00:00')
      return mineOf(mine)
    },
    examples: [
      {
        name: '退回补充以后重新提交',
        body: { categories: [{ categoryCode: 'CONSTRUCTION_STEEL', main: true }, { categoryCode: 'AUX_MATERIAL', main: false }], businessForm: 'TRADER' },
        before: () => {
          asDownstream()
          data().mine.status = 'RETURNED'
        },
      },
      {
        name: '主营标了两个',
        body: { categories: [{ categoryCode: 'CONSTRUCTION_STEEL', main: true }, { categoryCode: 'AUX_MATERIAL', main: true }], businessForm: 'TRADER' },
        before: () => {
          asDownstream()
          data().mine.status = 'RETURNED'
        },
        error: 3644,
      },
      { name: '已通过的不能再提交', body: { categories: [{ categoryCode: 'CONSTRUCTION_STEEL', main: true }], businessForm: 'TRADER' }, before: asDownstream, error: 3641 },
    ],
  })

  mocks.define('getDownstreamAgreement', {
    handler() {
      requirePortal('downstream')
      return agreementOf(data().mine)
    },
    examples: [
      { name: '已确认', params: { agreementType: 'DATA_AUTHORIZATION' }, before: asDownstream },
      {
        name: '还没有确认',
        params: { agreementType: 'DATA_AUTHORIZATION' },
        before: () => {
          asDownstream()
          data().mine.agreed = false
        },
      },
    ],
  })

  mocks.define('confirmDownstreamAgreement', {
    handler({ body }) {
      requirePortal('downstream')
      if (!body.acknowledged) throw mockError(3655, '须阅读并勾选同意后才能确认')
      if (body.version !== AGREEMENT_VERSION) throw mockError(3654, '协议已经更新，请阅读最新版本后再确认', 409)
      data().mine.agreed = true
      return agreementOf(data().mine)
    },
    examples: [
      {
        name: '确认现行版本',
        body: { agreementType: 'DATA_AUTHORIZATION', version: AGREEMENT_VERSION, acknowledged: true },
        before: () => {
          asDownstream()
          data().mine.agreed = false
        },
      },
      { name: '没有勾选同意', body: { agreementType: 'DATA_AUTHORIZATION', version: AGREEMENT_VERSION, acknowledged: false }, before: asDownstream, error: 3655 },
      { name: '读到的是旧版本', body: { agreementType: 'DATA_AUTHORIZATION', version: 'V0.9', acknowledged: true }, before: asDownstream, error: 3654 },
    ],
  })

  mocks.define('getDownstreamOnboarding', {
    handler() {
      requirePortal('downstream')
      const mine = data().mine
      const steps = stepsOf(mine)
      return {
        admissionStatus: mine.status,
        nonSteelOnly: nonSteelOnly(mine),
        doneCount: steps.filter((s) => s.status === 'DONE').length,
        totalCount: steps.length,
        steps,
      }
    },
    examples: [
      { name: '示例经销企业：做到物料与仓库映射', before: asDownstream },
      { name: '上游厂家端的人拿不到', before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })
}
