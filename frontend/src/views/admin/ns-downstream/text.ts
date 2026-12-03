/* “非钢材下游准入与申报核对”里的文字和不依赖页面的小算法：各种状态怎么写、时间怎么写、规模档的档位怎么写。
 * 页面上的字照原型 docs/prototype/admin/ns-downstream.html；契约里没有的数据位的说明集中在 WAITING。 */
import type {
  AdmissionApproveBlocker,
  AdmissionCategory,
  AdmissionCertificationStatus,
  AdmissionConclusion,
  AdmissionDetail,
  AdmissionListItem,
  AdmissionStatus,
  AdmissionSupplementItem,
  EnterpriseSource,
  ListingCheck,
  ListingCheckStatus,
  ListingExplainOutcome,
  ListingRemindChannel,
  ParamChangeStatus,
} from '@/api/sdp-biz-api'

export const NO_DATA = '—'

/* 参数中心里这一页用到的三个对象（后端 NonSteelScaleBandChangeType、PlatformParams） */
export const BAND_TYPE = 'NS_SCALE_BAND'
export const BAND_KEY = 'default'
export const PLATFORM_PARAM = 'PLATFORM_PARAM'
export const CHECK_MONTHS_CODE = 'other.declarationCheckMonths'
export const CHECK_SHARE_CODE = 'other.declarationCheckSharePercent'

/** 契约里几个说明、依据的上限 */
export const MAX_NOTE = 500

/** 契约里现在没有、等后端提供的数据位。页面上写“—”，鼠标移上去或者旁边的小字说明等什么 */
export const WAITING = {
  nsEnterprises: '申报的经营大类里有非钢材大类的已接入企业。这个数等后端提供按大类统计的接口，现在没有',
  backlog: '上传了但品名字典里没有的非钢材品名，数据进待映射，不参与聚合。待映射的统计等数据接入（M2）做出来以后才有，现在没有',
  addIntent: '运营手工登记意向的接口后端还没有做（T-M1-10 只做了“准入申请转入”这一条路），等接口',
  stat: '按大类统计（申报企业数、在传企业数、待映射积压）和待映射的原文品名要等数据接入（M2）有了上传数据以后才有，接口还没有。',
  bandCount: '各档的申报企业数等后端提供统计接口',
  readonly: '当前角色只能查看',
}

// ---------------------------------------------------------------- 时间

const pad = (n: number): string => String(n).padStart(2, '0')

/** 东八区的年月日时分 */
function parts(iso: string | undefined): { date: string; time: string } | null {
  if (!iso) return null
  const ms = Date.parse(iso)
  if (Number.isNaN(ms)) return null
  const d = new Date(ms + 8 * 3600 * 1000)
  return { date: `${d.getUTCFullYear()}-${pad(d.getUTCMonth() + 1)}-${pad(d.getUTCDate())}`, time: `${pad(d.getUTCHours())}:${pad(d.getUTCMinutes())}` }
}

export const dateText = (iso: string | undefined): string => parts(iso)?.date ?? NO_DATA
export const timeText = (iso: string | undefined): string => {
  const p = parts(iso)
  return p ? `${p.date} ${p.time}` : NO_DATA
}
/** 原型里“11-10”这种月-日的写法 */
export const monthDayText = (iso: string | undefined): string => parts(iso)?.date.slice(5) ?? NO_DATA

// ---------------------------------------------------------------- 准入申请

export const STATUS_TEXT: Record<AdmissionStatus, string> = {
  PENDING: '待审核',
  RETURNED: '已退回',
  APPROVED: '已通过',
  INTENT: '已登记意向',
  DEFERRED: '暂缓',
}

export const statusTag = (s: AdmissionStatus): 'warning' | 'success' | 'info' => (s === 'PENDING' ? 'warning' : s === 'APPROVED' ? 'success' : 'info')

/** 状态下面那一行小字，照原型各状态的写法；原型的日期是示例，这里用审核的日期 */
export function statusNote(a: AdmissionListItem): string {
  const day = a.reviewedAt ? `${dateText(a.reviewedAt)} ` : ''
  switch (a.status) {
    case 'APPROVED':
      return `${day}通过，已通知企业`
    case 'RETURNED':
      return `${day}退回，等企业补充`
    case 'INTENT':
      return '已转入意向登记'
    case 'DEFERRED':
      return '等业务方确认 N-82'
    default:
      return a.submitCount > 1 ? `第 ${a.submitCount} 次提交` : ''
  }
}

export const CONCLUSION_TEXT: Record<AdmissionConclusion, string> = {
  APPROVE: '通过',
  RETURN: '退回补充',
  REGISTER_INTENT: '登记意向（暂不接入）',
  DEFER: '暂缓（待业务方确认）',
}

export const SUPPLEMENT_TEXT: Record<AdmissionSupplementItem, string> = {
  CERTIFICATION: '货袋子企业认证',
  AGREEMENT: '签署《数据授权协议》',
  CATEGORY_NOTE: '经营大类的说明',
  OTHER: '其他',
}

export const SUPPLEMENT_OPTIONS = (Object.keys(SUPPLEMENT_TEXT) as AdmissionSupplementItem[]).map((value) => ({ value, label: SUPPLEMENT_TEXT[value] }))

export const CERTIFICATION_TEXT: Record<AdmissionCertificationStatus, string> = {
  NOT_SUBMITTED: '未通过（没有提交认证）',
  IN_REVIEW: '未通过（认证审核中）',
  CERTIFIED: '已通过',
  INVALIDATED: '未通过（认证已失效）',
  UNKNOWN: '查不到认证状态',
}

export const BLOCKER_TEXT: Record<AdmissionApproveBlocker, string> = {
  NO_ACCEPTED_CATEGORY: '申报的经营大类都不在受理范围内',
  FORM_NOT_ADMITTED: '这类企业还没有纳入接入范围',
  NOT_CERTIFIED: '货袋子企业认证没有通过',
  AGREEMENT_NOT_CONFIRMED: '没有签署现行的《数据授权协议》',
}

/** 企业名称下面“类型”那几个字，照原型：只经营非钢材、钢材和非钢材都经营、加工企业 */
export function kindText(a: Pick<AdmissionListItem, 'businessForm' | 'nonSteelOnly' | 'categories'>): string {
  if (a.businessForm === 'PROCESSOR') return '加工企业'
  if (a.businessForm === 'END_USER') return '终端用户'
  if (a.nonSteelOnly) return '只经营非钢材'
  return a.categories.some((c) => !c.steel) ? '钢材和非钢材都经营' : '只经营钢材'
}

/** 申报的经营大类下面那一行小字 */
export function acceptanceText(categories: AdmissionCategory[]): string {
  if (categories.every((c) => !c.accepted)) return '全部不在受理范围内'
  return categories.some((c) => !c.accepted) ? '部分不在受理范围内，只接收范围内的' : '全部在受理范围内'
}

export const categoryTip = (c: AdmissionCategory): string => (c.accepted ? '在受理范围内' : '不在受理范围内：这类货物的数据暂不接收')

/** 审核弹窗里“申报的经营大类”那一行 */
export function categoriesLine(categories: AdmissionCategory[]): string {
  const main = categories.find((c) => c.main)
  return `${categories.map((c) => `${c.name}${c.accepted ? '' : '（不在受理范围）'}`).join('、')}${main ? `；主营 ${main.name}` : ''}`
}

/* 规模档（钢材）的档位：契约 ListingSteelScaleBand 的五档。准入申请里的档位编码契约没有规定取值，
 * 和画像用的是同一套编码时按这里写，对不上的原样显示编码 */
const STEEL_TIER_TEXT: Record<string, string> = {
  BELOW_5: '5 万吨以下',
  FROM_5_TO_20: '5–20 万吨',
  FROM_20_TO_50: '20–50 万吨',
  FROM_50_TO_100: '50–100 万吨',
  ABOVE_100: '100 万吨以上',
}

/** 规模档两行：非钢材在上，钢材在下。没有填的那一行不出现 */
export function scaleLines(a: Pick<AdmissionListItem, 'steelScaleTier' | 'nonSteelScaleTier'>): string[] {
  const lines: string[] = []
  if (a.nonSteelScaleTier) lines.push(`非钢材 ${a.nonSteelScaleTier}`)
  if (a.steelScaleTier) lines.push(`钢材 ${STEEL_TIER_TEXT[a.steelScaleTier] ?? a.steelScaleTier}`)
  return lines
}

/** 企业是怎么来的（契约 EnterpriseSource）；说法照原型意向登记“来源”一列能对上的两个，对不上的照企业管理页 */
export const ENTERPRISE_SOURCE_TEXT: Record<EnterpriseSource, string> = {
  MILL_REFERRAL: '厂家邀请',
  AGENT_REFERRAL: '一级代理邀请',
  PLATFORM_INVITE: '平台运营邀请',
  SELF_REGISTERED: '自行登记',
}

/** 审核弹窗上面那段说明：全部不在受理范围、企业类型没纳入、部分不在受理范围三种情况，照原型 */
export function reviewDesc(d: Pick<AdmissionDetail, 'approveBlockers' | 'categories' | 'businessForm'>): string {
  if (d.approveBlockers.includes('NO_ACCEPTED_CATEGORY')) return '申报的经营大类全部不在受理范围内：按现在的口径暂不接入，只能登记意向，受理范围扩大后通知（推断，待确认 N-82）。'
  if (d.approveBlockers.includes('FORM_NOT_ADMITTED')) return `${d.businessForm === 'END_USER' ? '终端用户' : '加工企业'}能不能以下游身份接入，业务方还没有说（N-82）。这里先不通过。`
  if (d.categories.some((c) => !c.accepted)) return '部分经营大类不在受理范围内：可以接入，只接收受理范围内的货物数据，范围外的拒收并提示。'
  return ''
}

/** 审核弹窗下面的提示，照原型 */
export function reviewTip(d: Pick<AdmissionDetail, 'approveBlockers'>): string {
  const b = d.approveBlockers
  const other = b.includes('NO_ACCEPTED_CATEGORY') || b.includes('FORM_NOT_ADMITTED')
  return !other && (b.includes('NOT_CERTIFIED') || b.includes('AGREEMENT_NOT_CONFIRMED')) ? '企业认证没有通过或协议没有签署的，不能通过。' : '准入条件与经营钢材的经销企业相同，不另加材料。通过后企业可以配置数据源并开始上传。'
}

/** 退回补充时默认勾上的：缺什么补什么 */
export function defaultSupplements(d: Pick<AdmissionDetail, 'approveBlockers'>): AdmissionSupplementItem[] {
  const out: AdmissionSupplementItem[] = []
  if (d.approveBlockers.includes('NOT_CERTIFIED')) out.push('CERTIFICATION')
  if (d.approveBlockers.includes('AGREEMENT_NOT_CONFIRMED')) out.push('AGREEMENT')
  return out
}

export const REVIEW_DONE_TEXT: Record<AdmissionConclusion, string> = {
  APPROVE: '已通过，企业可以开始配置数据源',
  RETURN: '已退回，并通知企业补充',
  REGISTER_INTENT: '已登记意向，受理范围扩大后通知',
  DEFER: '已标为暂缓',
}

// ---------------------------------------------------------------- 意向登记

/** 意向还在等受理范围扩大（没有通知过） */
export const intentWaiting = (a: AdmissionListItem): boolean => a.status === 'INTENT' && !a.scopeNoticedAt

export interface GoodsRank {
  code: string
  name: string
  count: number
  accepted: boolean
}

/** “意向里出现最多的货物”：还在等的意向里，每个大类有几家登记，多的在前 */
export function goodsRank(intents: AdmissionListItem[]): GoodsRank[] {
  const map = new Map<string, GoodsRank>()
  intents.filter(intentWaiting).forEach((a) =>
    a.categories.forEach((c) => {
      const found = map.get(c.categoryCode)
      if (found) found.count += 1
      else map.set(c.categoryCode, { code: c.categoryCode, name: c.name, count: 1, accepted: c.accepted })
    }),
  )
  return Array.from(map.values()).sort((a, b) => b.count - a.count)
}

// ---------------------------------------------------------------- 申报核对

export const CHECK_STATUS_TEXT: Record<ListingCheckStatus, string> = {
  FOLLOW_UP: '待跟进',
  REMINDED: '已提醒',
  CORRECTED: '企业已更正',
  EXPLAINED: '已说明',
}

export const checkTag = (s: ListingCheckStatus): 'warning' | 'primary' | 'success' => (s === 'FOLLOW_UP' ? 'warning' : s === 'REMINDED' ? 'primary' : 'success')
export const checkOpen = (s: ListingCheckStatus): boolean => s === 'FOLLOW_UP' || s === 'REMINDED'

export const CHANNEL_OPTIONS: { value: ListingRemindChannel; label: string }[] = [
  { value: 'SITE_MESSAGE', label: '站内信' },
  { value: 'SMS', label: '短信' },
  { value: 'PHONE', label: '电话回访' },
]

export const OUTCOME_OPTIONS: { value: ListingExplainOutcome; label: string }[] = [
  { value: 'CORRECTED', label: '企业已更正申报' },
  { value: 'EXPLAINED', label: '企业说明了原因，申报不用改' },
  { value: 'FOLLOW_UP', label: '继续跟进' },
]

/** “不符的地方”：接口给的是两个标记和各大类的情况，这里拼成原型那样的一句话 */
export function mismatchText(c: ListingCheck): string {
  const out: string[] = []
  const undeclared = c.distribution.filter((d) => !d.declared).map((d) => `“${d.name}”`)
  if (c.undeclaredUploaded && undeclared.length) out.push(`连续 ${c.months} 个月上传了没有申报的${undeclared.join('、')}`)
  const empty = c.declared.filter((d) => d.noData).map((d) => `“${d.name}”`)
  if (c.declaredNoData && empty.length) out.push(`申报的${empty.join('、')}连续 ${c.months} 个月没有任何数据`)
  return out.join('；') || NO_DATA
}

export const remindText = (c: ListingCheck): string => (c.remindCount ? `${c.remindCount} 次，最近 ${monthDayText(c.lastRemindedAt)}` : '没有提醒过')

// ---------------------------------------------------------------- 规模档

const isYi = (wan: number): boolean => wan >= 10000 && wan % 10000 === 0
const money = (wan: number): string => (isYi(wan) ? `${wan / 10000} 亿元` : `${wan} 万元`)

/** 一档的写法，和后端 NonSteelBand.label 一样：500 万元以下、500–2000 万元、2000 万–1 亿元、1–5 亿元、1 亿元以上 */
export function bandLabel(lower: number, upper: number | undefined): string {
  if (upper === undefined) return `${money(lower)}以上`
  if (lower === 0) return `${money(upper)}以下`
  if (isYi(lower) === isYi(upper)) return `${isYi(lower) ? lower / 10000 : lower}–${money(upper)}`
  return `${isYi(lower) ? `${lower / 10000} 亿` : `${lower} 万`}–${money(upper)}`
}

/** 分界值（万元）对应的各档，从低到高 */
export function bandTexts(cuts: number[]): string[] {
  return [0, ...cuts].map((lower, i) => bandLabel(lower, cuts[i]))
}

const MAX_BOUNDARIES = 9
export const MAX_BOUNDARY_WAN = 10_000_000

/** 接口里分界值的写法（JSON 数组，也认逗号分开的）读成数；读不出来返回 null */
export function parseCuts(value: string | undefined): number[] | null {
  const text = (value ?? '').trim().replace(/^\[(.*)\]$/, '$1')
  if (!text) return null
  const list = text.split(/[,，]/).map((s) => (s.trim() ? Number(s.trim()) : NaN))
  if (list.length > MAX_BOUNDARIES || list.some((n, i) => !Number.isInteger(n) || n <= 0 || n > MAX_BOUNDARY_WAN || (i > 0 && n <= list[i - 1]))) return null
  return list
}

/** 一组分界值写成“500 万元以下 / 500–2000 万元 / …”；读不出来的原样显示接口给的写法 */
export function bandsLine(value: string | undefined, fallback?: string): string {
  const cuts = parseCuts(value)
  return cuts ? bandTexts(cuts).join(' / ') : (fallback ?? value ?? NO_DATA)
}

export const CHANGE_STATUS_TEXT: Record<ParamChangeStatus, string> = {
  IN_REVIEW: '待复核',
  PENDING_EFFECTIVE: '待生效',
  CANCEL_REVIEW: '撤销待复核',
  EFFECTIVE: '已生效',
  REJECTED: '已驳回',
  WITHDRAWN: '已撤回',
  SUPERSEDED: '已被取代',
}
