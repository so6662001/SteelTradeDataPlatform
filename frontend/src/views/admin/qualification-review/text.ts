/* “厂家资格审核”页面上把接口的值写成页面文字的地方：申请和资格的状态、申请的种类、审核内容、材料清单、
 * 操作记录、时间，以及现在没有接口的那些数据位各自等什么。页面上的叫法照原型。 */
import type {
  Qualification,
  QualificationApplication,
  QualificationApplicationStatus,
  QualificationApplicationType,
  QualificationBrand,
  QualificationBrandDictionaryLink,
  QualificationCertificationStatus,
  QualificationListItem,
  QualificationMaterialRequirement,
  QualificationMaterialScope,
  QualificationRecord,
  QualificationReviewCheck,
  QualificationReviewResult,
  QualificationSuspendReason,
} from '@/api/sdp-biz-api'

/** 现在没有数据的数据位在页面上的写法 */
export const NO_DATA = '—'

type TagType = 'primary' | 'success' | 'warning' | 'danger' | 'info'

// ---------------------------------------------------------------- 申请

export const APP_STATUS_TEXT: Record<QualificationApplicationStatus, string> = {
  PENDING_FIRST: '待初审',
  SUPPLEMENT: '待补充',
  PENDING_SECOND: '待复核',
  APPROVED: '已通过',
  REJECTED: '已驳回',
}

/* 颜色照原型；原型没有“待补充”，用灰色 */
export const APP_STATUS_TAG: Record<QualificationApplicationStatus, TagType> = {
  PENDING_FIRST: 'warning',
  SUPPLEMENT: 'info',
  PENDING_SECOND: 'primary',
  APPROVED: 'success',
  REJECTED: 'danger',
}

/** 状态筛选的选项：原型的四种照原型的顺序，“待补充”是状态机（SM-01）里有、原型没有列的，放在最后 */
export const APP_STATUS_OPTIONS: { value: QualificationApplicationStatus; label: string }[] = (['PENDING_FIRST', 'PENDING_SECOND', 'APPROVED', 'REJECTED', 'SUPPLEMENT'] as const).map((value) => ({
  value,
  label: APP_STATUS_TEXT[value],
}))

export const APP_TYPE_TEXT: Record<QualificationApplicationType, string> = { FIRST: '首次申请', CHANGE: '资格变更', RENEWAL: '到期复核' }

/** 种类筛选的选项，顺序照原型 */
export const APP_TYPE_OPTIONS: { value: QualificationApplicationType; label: string }[] = (['FIRST', 'CHANGE', 'RENEWAL'] as const).map((value) => ({ value, label: APP_TYPE_TEXT[value] }))

/** 有了结论的申请不再等人处理 */
export const decided = (a: Pick<QualificationApplication, 'status'>): boolean => a.status === 'APPROVED' || a.status === 'REJECTED'

/** 列表里“操作”一列的按钮：待初审是初审，待复核是复核，别的只能看 */
export function actionText(a: Pick<QualificationApplication, 'status'>): '初审' | '复核' | '查看' {
  return a.status === 'PENDING_FIRST' ? '初审' : a.status === 'PENDING_SECOND' ? '复核' : '查看'
}

/** 申报的品牌：名称去重以后用顿号连起来 */
export function brandNames(brands: Pick<QualificationBrand, 'name'>[]): string {
  return [...new Set(brands.map((b) => b.name))].join('、') || NO_DATA
}

const HOUR = 3_600_000

function hoursBetween(from: string | undefined, to: number): number | null {
  const t = from ? Date.parse(from) : Number.NaN
  return Number.isNaN(t) ? null : Math.max(0, Math.floor((to - t) / HOUR))
}

/** 提交时间下面那一行：有了结论的写用了多久，别的写已经等了多久 */
export function waitText(a: Pick<QualificationApplication, 'status' | 'firstSubmittedAt' | 'submittedAt' | 'decidedAt'>, now: number = Date.now()): string {
  if (decided(a)) {
    const end = a.decidedAt ? Date.parse(a.decidedAt) : Number.NaN
    const used = Number.isNaN(end) ? null : hoursBetween(a.firstSubmittedAt, end)
    return used === null ? `用时 ${NO_DATA}` : `用时 ${used} 小时`
  }
  const waited = hoursBetween(a.submittedAt, now)
  return waited === null ? `已等待 ${NO_DATA}` : `已等待 ${waited} 小时`
}

/** 指标卡“最早一项已等待多少小时”；没有待初审的写“—” */
export function oldestWaitText(oldest: string | undefined, now: number = Date.now()): string {
  const waited = hoursBetween(oldest, now)
  return waited === null ? NO_DATA : String(waited)
}

/** 状态下面那一行：谁初审的、谁复核的 */
export function reviewersText(a: Pick<QualificationApplication, 'firstReviewerName' | 'secondReviewerName'>): string {
  if (!a.firstReviewerName) return ''
  return `初审 ${a.firstReviewerName}${a.secondReviewerName ? ` · 复核 ${a.secondReviewerName}` : ''}`
}

/** 弹窗的标题 */
export function dialogTitle(a: Pick<QualificationApplication, 'status' | 'enterpriseName'>, canOperate: boolean): string {
  const action = canOperate ? actionText(a) : '查看'
  return `${action} · ${a.enterpriseName}`
}

export const CERTIFICATION_TEXT: Record<QualificationCertificationStatus, string> = {
  NOT_SUBMITTED: '未提交',
  IN_REVIEW: '审核中',
  CERTIFIED: '已认证',
  INVALIDATED: '已失效',
}

// ---------------------------------------------------------------- 审核内容

export interface CheckText {
  check: QualificationReviewCheck
  title: string
  desc: string
  yes: string
  no: string
}

/** 四项审核内容，文字照原型 */
export const CHECKS: CheckText[] = [
  { check: 'CAPACITY', title: '是否有自己的生产能力', desc: '有自己的生产场所，申报的货物由本企业生产；只做贸易、委托他人生产的不通过。各大类是否自产在下面逐个核实', yes: '是', no: '否' },
  { check: 'IN_SCOPE', title: '资格品类是否在受理范围内', desc: '申报的品类属于平台受理的大类（钢材和非钢材都可以）', yes: '在', no: '不在' },
  { check: 'BRAND_OWNED', title: '品牌是否归其所有', desc: '以商标注册或授权文件为准；委托加工的货物归品牌方', yes: '是', no: '否' },
  { check: 'AFFILIATES_CHECKED', title: '集团关联企业是否已核对', desc: '核对企业认证里的关联关系；同一集团归并为一个购买主体，共用一个数据池', yes: '已核对', no: '有疑问' },
]

/** 初审的结论在记录里、结论框里的写法 */
export const FIRST_RESULT_TEXT: Record<QualificationReviewResult, string> = { PASS: '初审通过', REJECT: '初审驳回', SUPPLEMENT: '初审要求补充', RETURN: '初审退回' }
export const SECOND_RESULT_TEXT: Record<QualificationReviewResult, string> = { PASS: '复核通过', REJECT: '复核驳回', SUPPLEMENT: '复核要求补充', RETURN: '复核退回' }

/** 结论框的颜色：通过是绿的，要求补充是橙的，驳回、退回是红的 */
export function resultBox(result: QualificationReviewResult | undefined): 'green' | 'orange' | 'red' {
  return result === 'PASS' ? 'green' : result === 'SUPPLEMENT' ? 'orange' : 'red'
}

/** 品牌在品牌字典（生产厂家与品牌）那边的情况 */
export const DICTIONARY_LINK_TEXT: Record<QualificationBrandDictionaryLink, string> = {
  LINKED: '已关联到品牌字典里的同名品牌',
  UNLINKED: '字典里有同名品牌，尚未关联',
  NOT_FOUND: '字典里没有同名的启用的品牌',
  NO_CATEGORY_OVERLAP: '字典里同名品牌适用的大类和有效的资格大类没有重合',
  OWNED_BY_OTHER: '字典里的同名品牌已登记在别的企业名下',
  AMBIGUOUS: '字典里有不止一个同名品牌，定不了是哪一个',
}

/** 关联品牌表里“品牌主数据”一格：冲突的写已关联到谁，登记着的写字典那边的情况，别的写通过以后怎么办 */
export function brandDictionaryText(b: Pick<QualificationBrand, 'clashWith' | 'registered' | 'dictionaryLink'>): string {
  if (b.clashWith) return `已关联到 ${b.clashWith}`
  if (b.registered) return b.dictionaryLink ? DICTIONARY_LINK_TEXT[b.dictionaryLink] : NO_DATA
  return '复核通过时关联字典里的同名品牌'
}

// ---------------------------------------------------------------- 资格

export const SUSPEND_REASON_TEXT: Record<QualificationSuspendReason, string> = {
  MATERIAL_EXPIRED: '材料过期',
  PRODUCTION_STOPPED: '已停产',
  FALSE_DECLARATION: '申报不实',
  SCOPE_CHANGED: '经营范围变更，不再生产',
  OTHER: '其他',
}

/** 暂停、撤销弹窗里“原因”的选项，顺序照原型 */
export const SUSPEND_REASON_OPTIONS: { value: QualificationSuspendReason; label: string }[] = (['MATERIAL_EXPIRED', 'PRODUCTION_STOPPED', 'FALSE_DECLARATION', 'SCOPE_CHANGED', 'OTHER'] as const).map((value) => ({
  value,
  label: SUSPEND_REASON_TEXT[value],
}))

/** “到期复核与资格状态”里一行是哪种情况。原型有前四种；已到期、已撤销是状态机（SM-01）里有、原型没有画的 */
export type QualState = 'VALID' | 'RENEWING' | 'SUSPENDED' | 'REVOKE_PENDING' | 'EXPIRED' | 'REVOKED' | 'OTHER'

export function qualState(row: Pick<QualificationListItem, 'openRenewalId'> & { qualification: Pick<Qualification, 'status' | 'revokeProposal'> }): QualState {
  const q = row.qualification
  if (q.status === 'REVOKED') return 'REVOKED'
  if (q.revokeProposal) return 'REVOKE_PENDING'
  if (q.status === 'SUSPENDED') return 'SUSPENDED'
  if (q.status === 'EXPIRED') return 'EXPIRED'
  if (q.status === 'APPROVED') return row.openRenewalId ? 'RENEWING' : 'VALID'
  return 'OTHER'
}

export const QUAL_STATE_TEXT: Record<QualState, string> = {
  VALID: '有效',
  RENEWING: '复核中',
  SUSPENDED: '已暂停',
  REVOKE_PENDING: '撤销待复核',
  EXPIRED: '已到期',
  REVOKED: '已撤销',
  OTHER: NO_DATA,
}

/* 颜色照原型：有效是绿的，复核中是橙的，别的是红的 */
export const QUAL_STATE_TAG: Record<QualState, TagType> = {
  VALID: 'success',
  RENEWING: 'warning',
  SUSPENDED: 'danger',
  REVOKE_PENDING: 'danger',
  EXPIRED: 'danger',
  REVOKED: 'danger',
  OTHER: 'info',
}

/** 资格状态下面那一行说明 */
export function qualStateNote(q: Pick<Qualification, 'status' | 'revokeProposal' | 'reasonCode' | 'statusChangedAt'>): string {
  if (q.status !== 'REVOKED' && q.revokeProposal) return `${q.revokeProposal.proposedByName} 提交撤销，待另一人复核`
  if (q.status === 'SUSPENDED') return `${dateText(q.statusChangedAt)} 暂停${q.reasonCode ? `：${SUSPEND_REASON_TEXT[q.reasonCode]}` : ''}`
  if (q.status === 'REVOKED') return `${dateText(q.statusChangedAt)} 撤销${q.reasonCode ? `：${SUSPEND_REASON_TEXT[q.reasonCode]}` : ''}`
  return ''
}

/** 有效期至下面那一行：还有几天、过期几天；没有有效期的不写 */
export function remainingText(days: number | undefined): string {
  if (days === undefined) return ''
  return days >= 0 ? `还有 ${days} 天` : `已过期 ${-days} 天`
}

/** 剩余天数的颜色，照原型：30 天以内是红的，别的是橙的 */
export function remainingColor(days: number | undefined): string {
  return days !== undefined && days <= 30 ? '#d03050' : '#b25e00'
}

// ---------------------------------------------------------------- 材料清单

export const MATERIAL_SCOPE_TEXT: Record<QualificationMaterialScope, string> = { ALL: '全部品类', STEEL_EACH: '钢材各大类', NON_STEEL_EACH: '非钢材各大类' }
export const MATERIAL_SCOPE_OPTIONS: { value: QualificationMaterialScope; label: string }[] = (['ALL', 'STEEL_EACH', 'NON_STEEL_EACH'] as const).map((value) => ({ value, label: MATERIAL_SCOPE_TEXT[value] }))
export const MATERIAL_REQUIREMENT_TEXT: Record<QualificationMaterialRequirement, string> = { REQUIRED: '必传', ANY_OF_GROUP: '同组任选其一' }

// ---------------------------------------------------------------- 操作记录

/** “对象”一列：企业 · 是哪一类的事 */
export function recordObject(r: Pick<QualificationRecord, 'enterpriseName' | 'step' | 'renewal'>): string {
  const review = r.step === 'SUBMIT' || r.step === 'FIRST_REVIEW' || r.step === 'SECOND_REVIEW'
  /* 记录上只分得出是不是到期复核，首次申请和资格变更分不出来，都写“资格申请” */
  const kind = r.step === 'RENEWAL_START' || r.renewal ? '到期复核' : review ? '资格申请' : '资格状态'
  return `${r.enterpriseName} · ${kind}`
}

const sentence = (action: string, label: string, basis: string | undefined): string => (basis ? `${action}。${label}：${basis}` : action)

/** “操作与依据”一列，写法照原型的操作记录 */
export function recordWhat(r: Pick<QualificationRecord, 'step' | 'result' | 'reasonCode' | 'basis' | 'toStatus'>): string {
  const reason = r.reasonCode ? `原因：${SUSPEND_REASON_TEXT[r.reasonCode]}` : ''
  const withReason = (action: string): string => [action + (reason || r.basis ? '。' : ''), [reason, r.basis ? `依据：${r.basis}` : ''].filter(Boolean).join('；')].join('')
  switch (r.step) {
    case 'SUBMIT':
      return sentence('企业提交申请', '说明', r.basis)
    case 'FIRST_REVIEW':
      if (r.result === 'PASS') return sentence('初审通过，转复核', '依据', r.basis)
      if (r.result === 'SUPPLEMENT') return sentence('要求补充', '要补充的内容', r.basis)
      return sentence('驳回', '依据', r.basis)
    case 'SECOND_REVIEW':
      if (r.result === 'PASS') return sentence(r.toStatus === 'APPROVED' ? '复核通过，资格生效' : '复核通过', '依据', r.basis)
      if (r.result === 'RETURN') return sentence('复核退回初审', '原因', r.basis)
      return sentence('复核驳回', '依据', r.basis)
    case 'RENEWAL_START':
      return sentence('发起到期复核', '依据', r.basis)
    case 'SUSPEND':
      return withReason('暂停资格')
    case 'RESUME':
      return sentence('恢复资格', '依据', r.basis)
    case 'EXPIRE':
      return sentence('有效期届满，资格到期', '说明', r.basis)
    case 'REVOKE_PROPOSE':
      return withReason('提交撤销资格，待另一人复核')
    case 'REVOKE_DECLINE':
      return sentence('不同意撤销，资格状态不变', '依据', r.basis)
    case 'REVOKE':
      return withReason('确认撤销资格')
  }
}

/** “操作人”一列：调度任务做的没有人，写“系统”；企业提交的没有带名字时写“企业管理员” */
export function recordOperator(r: Pick<QualificationRecord, 'actor' | 'operatorName'>): string {
  return r.operatorName ?? (r.actor === 'SCHEDULER' ? '系统' : r.actor === 'ENTERPRISE_ADMIN' ? '企业管理员' : NO_DATA)
}

// ---------------------------------------------------------------- 时间

const TIME_FORMAT = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
})

function parts(value: string | number): Record<string, string> | null {
  const t = new Date(value)
  if (Number.isNaN(t.getTime())) return null
  return Object.fromEntries(TIME_FORMAT.formatToParts(t).map((x) => [x.type, x.value]))
}

/** 接口里带时区的时间写成“2026-11-23 15:40”，一律按北京时间 */
export function timeText(iso: string): string {
  const p = parts(iso)
  return p ? `${p.year}-${p.month}-${p.day} ${p.hour}:${p.minute}` : iso
}

/** 只要日期：“2026-11-23”，按北京时间；本来就只有日期的原样给 */
export function dateText(iso: string): string {
  if (/^\d{4}-\d{2}-\d{2}$/.test(iso)) return iso
  const p = parts(iso)
  return p ? `${p.year}-${p.month}-${p.day}` : iso
}

/** 北京时间的今天 */
export function todayText(now: number = Date.now()): string {
  const p = parts(now)
  return p ? `${p.year}-${p.month}-${p.day}` : ''
}

/** 一个日期往后多少天 */
export function addDays(date: string, days: number): string {
  const t = new Date(`${date}T00:00:00Z`)
  if (Number.isNaN(t.getTime())) return date
  t.setUTCDate(t.getUTCDate() + days)
  return t.toISOString().slice(0, 10)
}

/** 审核弹窗里“有效期至”的起步值：一年，和原型一样是今天往后一年的前一天 */
export function defaultValidTo(today: string = todayText()): string {
  const t = new Date(`${today}T00:00:00Z`)
  if (Number.isNaN(t.getTime())) return today
  t.setUTCFullYear(t.getUTCFullYear() + 1)
  t.setUTCDate(t.getUTCDate() - 1)
  return t.toISOString().slice(0, 10)
}

// ---------------------------------------------------------------- 等接口的数据位

/** 原型上有、接口现在没有的数据：页面上写“—”，这里是各处的说明 */
export const WAITING = {
  paid: '是否付费、在订名额要等订单与名额（M3）的接口',
  licenseScope: '营业执照经营范围现在没有接口（企业认证的资料在货袋子平台），审核时请在企业认证里核对',
  rejectReasons: '“驳回的主要原因”现在没有接口（驳回的依据是自由填写的，没有归类）',
  grandTotal: '“合计”一行（按申请份数去重）现在没有接口，近期的通过率和平均在审时长看上面的指标卡',
  buyers: '接口给的是取得资格的企业数，同一集团的成员各算一家；按购买主体归并的数现在没有接口',
}
