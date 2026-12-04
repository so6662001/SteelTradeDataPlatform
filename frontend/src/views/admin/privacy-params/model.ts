/* “防反推参数”页面上不碰界面的那部分：把接口的参数、变更排成页面上的行，提交前照原型的写法校验，
 * 一张“一起改”的变更单（接口里是连着的两条或三条变更，一个申请编号）折成一行，公告预览要用的内容。 */
import type {
  DisclosureGranularityList,
  ParamChange,
  ParamChangeDirection,
  ParamChangeStatus,
  ParamEffectiveMode,
  ParamItem,
} from '@/api/sdp-biz-api'
import {
  BATCH_CODE,
  GRANULARITY_TYPE,
  K_CODE,
  K_PRICE_CODE,
  N_MIN_CODE,
  NO_DATA,
  PAIR_ITEM_NAME,
  PAIR_ITEM_SHORT,
  PAIR_ORDER,
  PARAM_COPY,
  PLATFORM_PARAM,
  WAITING,
  WHOLE_DEFAULT,
  addDays,
  dateText,
  pairName,
  startOfDay,
  timeText,
  type GroupKey,
  type ParamCopy,
} from './text'

// ---------------------------------------------------------------- 参数表的行

export type Dir = '' | '放宽' | '收紧' | '调整'

export const DIR_TEXT: Record<ParamChangeDirection, Exclude<Dir, ''>> = { LOOSEN: '放宽', TIGHTEN: '收紧', ADJUST: '调整' }
export const DIR_TAG: Record<Exclude<Dir, ''>, 'danger' | 'success' | 'info'> = { 放宽: 'danger', 收紧: 'success', 调整: 'info' }

export interface ParamRow {
  id: string
  g: GroupKey
  copy: ParamCopy
  /** 接口里的这项参数；从分品类披露粒度汇总出来的两行、接口没返回的参数是 null */
  item: ParamItem | null
  valueText: string
  defaultText: string
  /** 偏离建议值 */
  off: boolean
  /** “某日起改为某值”：有一条已复核、待生效的变更（撤销待复核的也算，复核前仍按原定时间生效） */
  nextText: string
  /** 有一条变更待复核 */
  pending: boolean
  /** 有一条变更已复核、待生效（含撤销待复核）：不能再提交，点“修改”时提示先做生效前撤销 */
  queued: boolean
  /** 最近一次复核通过的修改；没有改过是 null（初始配置） */
  last: { t: string; by: string; rv: string } | null
  canEdit: boolean
  /** 不能改的原因，鼠标停在按钮上看得到 */
  editTip: string
}

/** 数值加单位：百分号紧跟数字，别的单位前面空一格（原型的“20 家”“50%”） */
export function withUnit(value: string, unit: string | undefined): string {
  if (!unit) return value
  return unit === '%' ? `${value}%` : `${value} ${unit}`
}

/** 建议默认值在页面上的写法。接口只给了默认值的原文：选项找它的文字，数值加单位，区间类的和现行值一样时借现行值的写法 */
export function defaultLabel(item: ParamItem): string {
  if (item.valueType === 'CHOICE') return item.options?.find((o) => o.value === item.defaultValue)?.label ?? item.defaultValue
  if (item.valueType === 'INTEGER' || item.valueType === 'DECIMAL') return withUnit(item.defaultValue, item.unit)
  return item.value === item.defaultValue ? item.valueLabel : withUnit(item.defaultValue, item.unit)
}

/* 复核通过过、没有撤销的：撤销待复核的在撤销复核通过以前仍算 */
const APPROVED: ParamChangeStatus[] = ['PENDING_EFFECTIVE', 'CANCEL_REVIEW', 'EFFECTIVE', 'SUPERSEDED']
const QUEUED: ParamChangeStatus[] = ['PENDING_EFFECTIVE', 'CANCEL_REVIEW']

function lastOf(item: ParamItem, changes: ParamChange[]): ParamRow['last'] {
  const approved = changes
    .filter((c) => c.paramType === PLATFORM_PARAM && c.objectKey === item.code && APPROVED.includes(c.status) && c.reviewedAt)
    .sort((a, b) => Date.parse(b.reviewedAt!) - Date.parse(a.reviewedAt!))[0]
  if (approved) return { t: timeText(approved.reviewedAt), by: approved.submitterName, rv: approved.reviewerName ?? '' }
  /* 生效过变更、但那条变更不在已经取到的记录里：只知道什么时候起生效 */
  if (!item.usingDefault && item.effectiveFrom) return { t: timeText(item.effectiveFrom), by: '', rv: '' }
  return null
}

/** 从分品类披露粒度汇总的一行：各大类都一样就写那个取值，不一样写“按大类配置” */
function summary(list: DisclosureGranularityList | null, pick: 'wholePeriod' | 'specLevel'): string {
  if (!list || !list.items.length) return NO_DATA
  const labels = list.items.map((i) => list.options[pick].find((o) => o.value === i.value[pick])?.label ?? i.value[pick])
  const same = labels.every((l) => l === labels[0])
  if (pick === 'wholePeriod') return same ? `全部大类${labels[0]}` : '按大类配置'
  if (same) return labels[0]
  /* 选项从细到粗：最细的是各大类里排在最前面的那一档 */
  const finest = list.options.specLevel.find((o) => list.items.some((i) => i.value.specLevel === o.value))
  return `按大类配置，最细到${finest?.label ?? labels[0]}`
}

export function buildRows(items: ParamItem[], granularity: DisclosureGranularityList | null, changes: ParamChange[]): ParamRow[] {
  return PARAM_COPY.map((copy): ParamRow => {
    const base = { id: copy.id, g: copy.g, copy, nextText: '', pending: false, queued: false, last: null, canEdit: false }
    if (copy.code === null) {
      const whole = copy.id === 'whole'
      const valueText = summary(granularity, whole ? 'wholePeriod' : 'specLevel')
      const defaultText = whole ? WHOLE_DEFAULT : NO_DATA
      return { ...base, item: null, valueText, defaultText, off: whole && valueText !== NO_DATA && valueText !== defaultText, editTip: whole ? WAITING.wholeByCategory : WAITING.noSpecParam }
    }
    const item = items.find((i) => i.code === copy.code) ?? null
    if (!item) return { ...base, item: null, valueText: NO_DATA, defaultText: NO_DATA, off: false, editTip: WAITING.noParam }
    const flight = item.inFlight
    const queued = !!flight && QUEUED.includes(flight.status)
    const pending = flight?.status === 'IN_REVIEW'
    return {
      ...base,
      item,
      valueText: item.valueLabel,
      defaultText: defaultLabel(item),
      off: item.value !== item.defaultValue,
      nextText: queued ? `${dateText(flight!.effectiveAt)} 起改为 ${flight!.afterLabel}` : '',
      pending,
      queued,
      last: lastOf(item, changes),
      /* 照原型：待复核时按钮不可点；待生效时可以点，点了提示先做生效前撤销（busyMsg） */
      canEdit: item.canSubmit && !pending,
      editTip: !item.canSubmit ? WAITING.readonly : pending ? WAITING.inReview : '',
    }
  })
}

// ---------------------------------------------------------------- 在途的变更（原型的 busyMsg、busyNote、lim）

/** 副标题是不是参数的代号：只有字母开头的（k、k_价、N_min）是；“量指标”“价格指标”“数值修约”这类不是（原型的 isCode） */
export const isCode = (sub: string): boolean => /^[a-z]/i.test(sub)

/** 提示里怎么称呼这项参数：有代号的用代号，别的用带引号的名称 */
function callName(code: string, fallback: string): string {
  const copy = PARAM_COPY.find((p) => p.code === code)
  if (!copy) return `“${fallback}”`
  return isCode(copy.sub) ? `${copy.sub} ` : `“${copy.name}”`
}

/** 这项参数有在途的变更时不能再提交：待复核的等复核完成；已复核待生效的先做生效前撤销。没有在途的返回空串 */
export function busyMsg(item: ParamItem | null | undefined): string {
  const flight = item?.inFlight
  if (!item || !flight) return ''
  const n = callName(item.code, item.name)
  if (flight.status === 'IN_REVIEW') return `${n}有变更待复核（${flight.changeNo}），复核完成后才能再提交`
  const head = `${n}有已复核、待生效的变更（${flight.changeNo}，${dateText(flight.effectiveAt)} 生效），`
  /* 撤销申请已经提了、在等另一人复核的 */
  if (flight.status === 'CANCEL_REVIEW') return `${head}它的撤销申请正在等另一人复核，现在不能再提交新变更。撤销复核通过以后才能重新提交；复核通过前这项变更仍按原定时间生效${flight.pair ? `；${flight.changeNo} 是一张一起改的变更单，整单撤销` : ''}`
  return `${head}不能再提交新变更。请先到“待生效变更”做生效前撤销，撤销后再重新提交${flight.pair ? `；${flight.changeNo} 是一张一起改的变更单，只能整单撤销` : ''}`
}

/** 一起改的弹窗里，这一项为什么不能放进变更单；能放进返回空串 */
export function busyNote(item: ParamItem | null | undefined): string {
  const status = item?.inFlight?.status
  if (!status) return ''
  if (status === 'IN_REVIEW') return '有变更待复核，不能放进'
  return status === 'CANCEL_REVIEW' ? '有变更待生效，撤销申请在等另一人复核，不能放进' : '有变更待生效，先撤销才能放进'
}

export interface Limit {
  v: number
  /** “当前 5 家”或“在途变更 6 家” */
  text: string
}

/** 参数之间的约束比的是对方的现行值和在途值（待复核、待生效的变更），取更严的一个：生效后的结果也要满足约束 */
export function lim(items: ParamItem[], code: string, pick: 'max' | 'min'): Limit | null {
  const item = items.find((i) => i.code === code)
  if (!item) return null
  const now = Number(item.value)
  const next = item.inFlight ? Number(item.inFlight.afterValue) : null
  const stricter = next !== null && (pick === 'max' ? next > now : next < now)
  const v = stricter ? next : now
  return { v, text: `${stricter ? '在途变更' : '当前'} ${withUnit(String(v), item.unit)}` }
}

// ---------------------------------------------------------------- 提交前的校验（照原型的 submit、submitBoth）

/** 两个弹窗共用的那部分表单：原因、提前公告、生效时间 */
export interface CommonForm {
  reason: string
  notice: boolean
  /** 关闭提前公告的原因；开着公告时不用 */
  noNoticeReason: string
  /** 提前公告的天数；输入框清空了是 undefined，提交时按 7 天 */
  days: number | undefined
  effMode: 'date' | 'now'
  /** 生效日期，YYYY-MM-DD */
  eff: string
  /** 生效日期是不是手选过的：没有手选过的跟着默认值变（原型的 effPicked） */
  effPicked: boolean
}

/** 公告期之外留给复核的天数：默认的生效日期 = 今天 + 提前公告的天数 + 这么多天（业务方 2026-12-04 13:46 UTC，照后端；OQ-325） */
export const REVIEW_DAYS = 3
export const DEFAULT_NOTICE_DAYS = 7
/** 放宽的、既不算收紧也不算放宽的变更至少提前公告的天数（后端同样拦） */
export const LOOSEN_MIN_DAYS = 7

export function newCommonForm(todayText: string): CommonForm {
  return { reason: '', notice: true, noNoticeReason: '', days: DEFAULT_NOTICE_DAYS, effMode: 'date', eff: addDays(todayText, DEFAULT_NOTICE_DAYS + REVIEW_DAYS), effPicked: false }
}

/** 这次改动的方向：整数看这项参数改小是放宽还是改大是放宽，选项越靠前越宽，别的说不清方向 */
export function dirOf(row: ParamRow, value: string): Dir {
  const item = row.item
  if (!item || value === '' || value === item.value) return ''
  if (item.valueType === 'CHOICE') {
    const at = (v: string): number => (item.options ?? []).findIndex((o) => o.value === v)
    return at(value) < at(item.value) ? '放宽' : '收紧'
  }
  if ((item.valueType === 'INTEGER' || item.valueType === 'DECIMAL') && row.copy.loose) {
    return Number(value) < Number(item.value) === (row.copy.loose === 'down') ? '放宽' : '收紧'
  }
  return '调整'
}

/** 提前公告的天数：没填按 7 天（原型提交时也是这样补的） */
export const daysOf = (form: Pick<CommonForm, 'days'>): number => form.days || DEFAULT_NOTICE_DAYS

/** 算生效日期用的提前天数：关闭提前公告的按 0 算（原型的 effLead）。只用来算日期，请求里不提前公告时不带天数 */
const leadDays = (form: Pick<CommonForm, 'notice' | 'days'>): number => (form.notice ? daysOf(form) : 0)

/** 最早可选的生效日期：今天加提前天数再加 1 天。后端要求生效时刻（按 0 点送）晚于现在、不早于现在加公告天数，所以要再往后一天 */
export function earliestDate(form: Pick<CommonForm, 'notice' | 'days'>, todayText: string): string {
  return addDays(todayText, leadDays(form) + 1)
}

/** 默认的生效日期：今天加提前天数再加 3 天，多出来的几天留给复核 */
export function defaultDate(form: Pick<CommonForm, 'notice' | 'days'>, todayText: string): string {
  return addDays(todayText, leadDays(form) + REVIEW_DAYS)
}

/** 生效日期下面的那一行说明（原型的 effHint） */
export function effHint(form: Pick<CommonForm, 'notice' | 'days'>, todayText: string): string {
  const def = defaultDate(form, todayText)
  const min = earliestDate(form, todayText)
  if (!form.notice) return `默认 ${def}（今天加 3 天），最早可选 ${min}（今天加 1 天）；不提前公告的，提前天数按 0 算。`
  return `默认 ${def}（今天加提前公告的 ${leadDays(form)} 天再加 3 天），最早可选 ${min}（再加 1 天）。多出来的几天留给复核：复核通过的时刻已经过了公告发出时间（生效日 0 点减提前天数）的，不能通过。改了提前天数以后日期不够的，改回默认值。`
}

/** 提前天数或者公告开关变了以后：没有手选过的生效日期跟着默认值变；手选过但早于最早可选日期的改回默认值（原型的 effSync） */
export function syncEff(form: CommonForm, todayText: string): void {
  if (form.effMode !== 'date') return
  if (form.effPicked && form.eff >= earliestDate(form, todayText)) return
  form.eff = defaultDate(form, todayText)
  form.effPicked = false
}

function dateProblem(form: CommonForm, todayText: string): string {
  if (form.effMode !== 'date' && !form.notice) return ''
  const earliest = earliestDate(form, todayText)
  if (form.eff >= earliest) return ''
  return form.notice ? `生效日期最早可选 ${earliest}（今天加提前公告的 ${daysOf(form)} 天再加 1 天）；默认是 ${defaultDate(form, todayText)}` : `生效日期最早可选 ${earliest}（今天加 1 天）`
}

const num = (items: ParamItem[], code: string): number | null => {
  const item = items.find((i) => i.code === code)
  return item ? Number(item.value) : null
}

/** 公告和关闭公告的原因填得对不对（两个弹窗共用）：放宽的、既不算收紧也不算放宽的，必须提前不少于 7 天公告 */
function noticeProblem(form: CommonForm, dir: Dir): string {
  if (dir === '放宽' && (!form.notice || daysOf(form) < LOOSEN_MIN_DAYS)) return '放宽类变更必须提前不少于 7 天公告全部下游企业'
  if (dir === '调整' && (!form.notice || daysOf(form) < LOOSEN_MIN_DAYS)) return '既不算收紧也不算放宽的变更，提前公告按放宽类：必须提前不少于 7 天公告全部下游企业，不能关闭'
  if (!form.notice && !form.noNoticeReason.trim()) return '关闭提前公告须填写原因'
  return ''
}

/** 代号是字母开头的（k_价）前面空一格，照原型的写法 */
const sp = (name: string): string => (/^[a-z]/i.test(name) ? ' ' : '')

/** 单项修改提交前的校验；通过返回空串。参数之间的约束对着别的参数现行的值和在途的值查，取更严的一个（原型的 submit） */
export function checkSingle(row: ParamRow, value: string, form: CommonForm, items: ParamItem[], todayText: string): string {
  const item = row.item
  if (!item) return WAITING.noParam
  const busy = busyMsg(item)
  if (busy) return busy
  if (value === '' || value === item.value) return '新值与当前值相同，无需提交'
  if (!form.reason.trim()) return '请填写变更原因'
  const notice = noticeProblem(form, dirOf(row, value))
  if (notice) return notice
  const v = Number(value)
  const code = item.code
  const kMax = lim(items, K_CODE, 'max')
  if (code === K_PRICE_CODE && kMax && v < kMax.v) return `k_价不得低于 k（${kMax.text}）`
  if (code === K_CODE) {
    const hit = ([['k_价', lim(items, K_PRICE_CODE, 'min'), K_PRICE_CODE], ['最小回补批量', lim(items, BATCH_CODE, 'min'), BATCH_CODE]] as const).filter((h) => h[1] && v > h[1].v)
    if (hit.length) {
      const head = `k 不得高于${sp(hit[0][0])}${hit.map((h) => `${h[0]}（${h[1]!.text}）`).join('、')}。`
      /* 被越过的那一项自己有在途变更时，一起改同样提交不了，不提示可以一起改 */
      const stuck = hit.filter((h) => busyNote(items.find((i) => i.code === h[2])))
      if (stuck.length) return `${head}${stuck.map((h) => h[0]).join('、')}有变更在途（待复核或待生效），现在不能一起改`
      return `${head}可以用“一起改”，在一张变更单里把 k 和${sp(hit[0][0])}${hit.map((h) => h[0]).join('、')}一起调大`
    }
  }
  if (code === BATCH_CODE && kMax && v < kMax.v) return `最小回补批量不得小于 k（${kMax.text}）`
  const nMin = lim(items, N_MIN_CODE, 'min')
  if (code === K_CODE && nMin && v > nMin.v) return `k 不得高于最小数据池企业数（${nMin.text}）`
  if (code === N_MIN_CODE && kMax && v < kMax.v) return `最小数据池企业数不得低于 k（${kMax.text}）`
  const dom1 = num(items, 'disclosure.dominance1')
  const dom2 = num(items, 'disclosure.dominance2')
  if ((code === 'disclosure.dominance1' && dom2 !== null && v > dom2) || (code === 'disclosure.dominance2' && dom1 !== null && v < dom1)) return '优势度 1 不得高于优势度 2'
  const pDom1 = num(items, 'price.dominance1')
  const pDom2 = num(items, 'price.dominance2')
  if ((code === 'price.dominance1' && pDom2 !== null && v > pDom2) || (code === 'price.dominance2' && pDom1 !== null && v < pDom1)) return '价格优势度 1 不得高于价格优势度 2'
  return dateProblem(form, todayText)
}

/** 一起改的弹窗里填的：k 的新值，k_价、最小回补批量各自放不放进变更单和新值 */
export interface PairInput {
  k: number
  p: number
  b: number
  incP: boolean
  incB: boolean
}

/** 打开一起改的弹窗时的默认值：新值先等于现行值；默认放进现在就卡住 k 的那一项（它的现行值不比 k 大，k 一调大就越过它） */
export function newPairInput(items: ParamItem[]): PairInput {
  const k = num(items, K_CODE) ?? 0
  const p = num(items, K_PRICE_CODE) ?? 0
  const b = num(items, BATCH_CODE) ?? 0
  const free = (code: string): boolean => !busyNote(items.find((i) => i.code === code))
  return { k, p, b, incP: free(K_PRICE_CODE) && p <= k, incB: free(BATCH_CODE) && b <= k }
}

/** 一起改的变更单上有哪几项（参数编码），k 在前 */
export function pairCodes(input: Pick<PairInput, 'incP' | 'incB'>): string[] {
  return [K_CODE, ...(input.incP ? [K_PRICE_CODE] : []), ...(input.incB ? [BATCH_CODE] : [])]
}

/** 一起改的两类问题（原型的 bothCheck）。inc：放进变更单的项对不对（至少一项、每项都调大）；rule：提交后的组合是否满足全部既有约束 */
export function checkPairItems(input: PairInput, items: ParamItem[]): { inc: string[]; rule: string[] } {
  const inc: string[] = []
  const rule: string[] = []
  const unit = (code: string): string | undefined => items.find((i) => i.code === code)?.unit
  const shown = (code: string, v: number): string => withUnit(String(v), unit(code))
  const k = num(items, K_CODE)
  const kPrice = num(items, K_PRICE_CODE)
  const batch = num(items, BATCH_CODE)
  if (k === null || kPrice === null || batch === null) return { inc: [WAITING.noParam], rule }
  if (!input.incP && !input.incB) inc.push('变更单里除了 k，还要放进 k_价、最小回补批量中的至少一项。只改 k 的，请在参数表里单项修改')
  if (input.k <= k) inc.push(`k 的新值必须比现行值（${shown(K_CODE, k)}）大`)
  if (input.incP && input.p <= kPrice) inc.push(`k_价的新值必须比现行值（${shown(K_PRICE_CODE, kPrice)}）大；不调大 k_价的，不要把它放进变更单`)
  if (input.incB && input.b <= batch) inc.push(`最小回补批量的新值必须比现行值（${shown(BATCH_CODE, batch)}）大；不调大最小回补批量的，不要把它放进变更单`)
  const P: Limit | null = input.incP ? { v: input.p, text: `新值 ${shown(K_PRICE_CODE, input.p)}` } : lim(items, K_PRICE_CODE, 'min')
  const B: Limit | null = input.incB ? { v: input.b, text: `新值 ${shown(BATCH_CODE, input.b)}` } : lim(items, BATCH_CODE, 'min')
  const N = lim(items, N_MIN_CODE, 'min')
  const newK = shown(K_CODE, input.k)
  if (P && input.k > P.v) rule.push(`k 不得高于 k_价：新的 k（${newK}）高于 k_价（${P.text}）${input.incP ? '' : '。可以把 k_价也放进这张变更单一起调大'}`)
  if (B && B.v < input.k) rule.push(`最小回补批量不得小于 k：最小回补批量（${B.text}）小于新的 k（${newK}）${input.incB ? '' : '。可以把最小回补批量也放进这张变更单一起调大'}`)
  if (N && input.k > N.v) rule.push(`k 不得高于最小数据池企业数（${N.text}）`)
  return { inc, rule }
}

/** 一起改提交前的校验，先后照原型的 submitBoth；通过返回空串 */
export function checkPair(input: PairInput, form: CommonForm, items: ParamItem[], todayText: string): string {
  const { inc, rule } = checkPairItems(input, items)
  if (inc.length) return inc[0]
  if (rule.length) return rule[0]
  const busy = pairCodes(input)
    .map((code) => busyMsg(items.find((i) => i.code === code)))
    .find(Boolean)
  if (busy) return busy
  if (!form.reason.trim()) return '请填写变更原因'
  const notice = noticeProblem(form, '收紧')
  if (notice) return notice
  return dateProblem(form, todayText)
}

/** 表单里的公告和生效时间写成接口要的几项。开着提前公告就一定是指定日期（原型提交时也是这样改过来的）；
 * 不提前公告的唯一写法是 announceOff 加原因，天数不带（后端不收填 0 的天数） */
export function effectiveOf(form: CommonForm): { effectiveMode: ParamEffectiveMode; effectiveAt?: string; announceDays?: number; announceOff?: boolean; announceOffReason?: string } {
  if (form.notice) return { effectiveMode: 'AT_TIME', effectiveAt: startOfDay(form.eff), announceDays: daysOf(form) }
  const off = { announceOff: true, announceOffReason: form.noNoticeReason.trim() }
  return form.effMode === 'date' ? { effectiveMode: 'AT_TIME', effectiveAt: startOfDay(form.eff), ...off } : { effectiveMode: 'ON_APPROVAL', ...off }
}

// ---------------------------------------------------------------- 变更：一张变更单一行

export interface ChangeItem {
  key: string
  name: string
  from: string
  to: string
}

export interface ChangeRow {
  /** 变更单的标识：一起改是 pair.pairId，单项是变更标识 */
  key: string
  /** 申请编号：一张变更单一个，一起改的各条相同 */
  no: string
  /** 复核、驳回、撤回、申请撤销、复核撤销拿它的标识去做；一起改拿哪一条都是整张变更单一起 */
  change: ParamChange
  pair: boolean
  name: string
  from: string
  to: string
  /** 逐项的前后值：单项一条，一起改两条或三条（k 在前，其余 k_价、最小回补批量） */
  items: ChangeItem[]
  dir: Exclude<Dir, ''>
  /** 开着提前公告 */
  notice: boolean
  /** 公告排在哪天发出（接口给的；接口没给时按生效日减提前天数）。没有开提前公告、没有生效时间的是“—” */
  noticeDate: string
  /** 公告发出了没有：用接口给的，不按日期自己算 */
  noticeSent: boolean
}

const copyName = (code: string): string | undefined => PARAM_COPY.find((p) => p.code === code)?.name

/** 这条变更是不是这一页管的：本页列出的平台参数，和分品类披露粒度 */
export function isPageChange(c: ParamChange): boolean {
  if (c.paramType === GRANULARITY_TYPE) return true
  return c.paramType === PLATFORM_PARAM && PARAM_COPY.some((p) => p.code === c.objectKey)
}

function singleName(c: ParamChange): string {
  if (c.paramType === GRANULARITY_TYPE) return `分品类披露粒度：${c.objectName}`
  return copyName(c.objectKey) ?? c.objectName
}

/** 这条变更开着提前公告没有 */
export const noticeOn = (c: Pick<ParamChange, 'announceOff' | 'announceDays'>): boolean => !c.announceOff && c.announceDays > 0

function plannedDate(c: ParamChange): string {
  if (!noticeOn(c)) return NO_DATA
  if (c.announcePlannedAt) return dateText(c.announcePlannedAt)
  return c.effectiveAt ? addDays(dateText(c.effectiveAt), -c.announceDays) : NO_DATA
}

const noticeFields = (c: ParamChange): Pick<ChangeRow, 'notice' | 'noticeDate' | 'noticeSent'> => ({ notice: noticeOn(c), noticeDate: plannedDate(c), noticeSent: noticeOn(c) && c.announced === true })

/** 接口按变更一条一条给；同一张一起改的变更单的几条折成一行，位置在先出现的那一条上 */
export function foldChanges(changes: ParamChange[]): ChangeRow[] {
  const rows: ChangeRow[] = []
  const seen = new Set<string>()
  for (const c of changes) {
    if (!c.pair) {
      rows.push({ key: c.changeId, no: c.changeNo, change: c, pair: false, name: singleName(c), from: c.beforeLabel ?? '', to: c.afterLabel, items: [{ key: c.changeId, name: singleName(c), from: c.beforeLabel ?? '', to: c.afterLabel }], dir: DIR_TEXT[c.direction], ...noticeFields(c) })
      continue
    }
    if (seen.has(c.pair.pairId)) continue
    seen.add(c.pair.pairId)
    type Line = ChangeItem & { code: string }
    const line = (x: { changeId: string; objectKey: string; objectName: string; beforeLabel?: string; afterLabel: string }): Line => ({ key: x.changeId, code: x.objectKey, name: PAIR_ITEM_NAME[x.objectKey] ?? x.objectName, from: x.beforeLabel ?? '', to: x.afterLabel })
    const at = (code: string): number => (PAIR_ORDER.includes(code) ? PAIR_ORDER.indexOf(code) : PAIR_ORDER.length)
    /* partners 是别的各条；老的调用方只认 partner（两条的变更单） */
    const items = [line(c), ...(c.pair.partners ?? [c.pair.partner]).map(line)].sort((x, y) => at(x.code) - at(y.code))
    const sentence = (side: 'from' | 'to'): string => items.map((it) => `${PAIR_ITEM_SHORT[it.code] ?? it.name} ${it[side]}`).join('；')
    const lead = changes.find((x) => x.changeId === c.pair!.pairId) ?? c
    rows.push({
      key: c.pair.pairId,
      no: c.pair.pairNo,
      change: lead,
      pair: true,
      name: pairName(items.map((it) => it.code)),
      from: sentence('from'),
      to: sentence('to'),
      items: items.map(({ key, name, from, to }) => ({ key, name, from, to })),
      dir: DIR_TEXT[c.direction],
      ...noticeFields(lead),
    })
  }
  return rows
}

export interface StatusTag {
  text: string
  type: 'success' | 'danger' | 'info' | 'warning'
}

/** 变更历史里的状态。“已被取代”原型的示例里没有，是 SM-26 的状态名；
 * “撤销待复核”是单独的状态，在列表里仍和待生效的放在一起，标签照原型写“已复核，待生效”，下面另有一行“撤销待复核”（statusNote） */
export function statusTag(status: ParamChangeStatus): StatusTag {
  switch (status) {
    case 'EFFECTIVE':
      return { text: '已生效', type: 'success' }
    case 'REJECTED':
      return { text: '已驳回', type: 'danger' }
    case 'WITHDRAWN':
      return { text: '已撤回', type: 'info' }
    case 'SUPERSEDED':
      return { text: '已被取代', type: 'info' }
    case 'IN_REVIEW':
      return { text: '待复核', type: 'warning' }
    case 'PENDING_EFFECTIVE':
    case 'CANCEL_REVIEW':
      return { text: '已复核，待生效', type: 'warning' }
  }
}

/** 是不是生效前撤销撤掉的（撤销申请由另一人复核通过）；提交人在复核以前自己撤回的不算 */
export const revoked = (c: Pick<ParamChange, 'status' | 'cancelStatus'>): boolean => c.status === 'WITHDRAWN' && c.cancelStatus === 'APPROVED'

export interface StatusNote {
  text: string
  tone: 'muted' | 'danger'
}

/** 状态标签下面的那一行小字：生效前撤销撤掉的、撤销申请在等复核的、撤销申请没等到复核就到了生效时间的 */
export function statusNote(c: Pick<ParamChange, 'status' | 'cancelStatus'>): StatusNote | null {
  if (revoked(c)) return { text: '生效前撤销', tone: 'muted' }
  if (c.status === 'CANCEL_REVIEW') return { text: '撤销待复核', tone: 'danger' }
  if (c.cancelStatus === 'CLOSED') return { text: '撤销申请已自动关闭', tone: 'muted' }
  return null
}

export interface HistoryNote {
  kind: 'reject' | 'no-notice' | 'revoked' | 'closed' | 'withdraw-reason'
  text: string
}

/** 变更历史“原因 / 复核意见”一格里，原因下面的几行 */
export function historyNotes(c: ParamChange): HistoryNote[] {
  const notes: HistoryNote[] = []
  if (c.status === 'REJECTED' && c.reviewComment) notes.push({ kind: 'reject', text: `驳回意见：${c.reviewComment}` })
  if (c.announceOff && c.announceOffReason) notes.push({ kind: 'no-notice', text: `不提前公告的原因：${c.announceOffReason}` })
  /* 撤销申请还没复核就到了生效时间：变更照常生效，申请自动关闭 */
  if (c.cancelStatus === 'CLOSED') notes.push({ kind: 'closed', text: `生效前撤销申请：${c.cancelReason ?? ''}（${c.cancelApplicantName ?? ''} 申请，${timeText(c.cancelAppliedAt)}）。到生效时间还没有复核，变更照常生效，这张撤销申请自动关闭并记入审计，没有通知下游。` })
  if (revoked(c)) {
    notes.push({ kind: 'revoked', text: `生效前撤销：${c.cancelReason ?? c.withdrawReason ?? ''}（${c.cancelApplicantName ?? ''} 申请，${c.cancelReviewerName ?? ''} 复核，${timeText(c.cancelReviewedAt)}）。${c.announced ? '已发过公告，已通知全部下游原公告作废' : '没发过公告，不通知下游'}` })
  } else if (c.status === 'WITHDRAWN' && c.withdrawReason) {
    /* 撤销改成要另一人复核以前撤掉的老记录：只有原因 */
    notes.push({ kind: 'withdraw-reason', text: `撤销原因：${c.withdrawReason}` })
  }
  return notes
}

/** 变更历史“公告”一格：生效前撤销时公告还没发出的写“未发出”；复核通过过、开着提前公告的写提前几天；别的是“—” */
export function historyNotice(c: ParamChange): { text: string; muted: boolean } {
  if (revoked(c) && !c.announced) return { text: '未发出', muted: true }
  if (noticeOn(c) && c.reviewerName && c.status !== 'REJECTED') return { text: `提前 ${c.announceDays} 天`, muted: false }
  return { text: NO_DATA, muted: true }
}

/** “待生效变更”里状态一格下面的说明：上一次撤销申请被驳回了的写一句（原型的 revokeNote） */
export function rejectedCancelNote(c: ParamChange): string {
  if (c.status !== 'PENDING_EFFECTIVE' || c.cancelStatus !== 'REJECTED') return ''
  return `${c.cancelApplicantName ?? ''} 的撤销申请被 ${c.cancelReviewerName ?? ''} 驳回：${c.cancelReviewComment ?? ''}`
}

/** 复核的这一刻是不是已经过了公告的发出时刻：过了的后端不让通过（3534），页面先拦住并说明。没有开提前公告的不受这一条限制 */
export function pastNoticeDate(row: Pick<ChangeRow, 'notice' | 'change'>, now: Date = new Date()): boolean {
  const planned = row.change.announcePlannedAt
  return row.notice && row.change.effectiveMode === 'AT_TIME' && !!planned && now.getTime() > Date.parse(planned)
}

// ---------------------------------------------------------------- 公告预览

export interface NoticeModel {
  items: { name: string; from: string; to: string }[]
  dir: Exclude<Dir, ''>
  reason: string
  effMode: 'date' | 'now'
  /** 生效日期 */
  eff: string
  notice: boolean
  days: number
  /** 已经提交了的变更：接口给的公告发出日。还在弹窗里填的没有，按生效日减提前天数算 */
  sendDate?: string
}

export function noticeOfRow(row: ChangeRow): NoticeModel {
  const c = row.change
  return { items: row.items, dir: row.dir, reason: c.reason, effMode: c.effectiveMode === 'AT_TIME' ? 'date' : 'now', eff: dateText(c.effectiveAt), notice: row.notice, days: c.announceDays, sendDate: row.notice && row.noticeDate !== NO_DATA ? row.noticeDate : undefined }
}

/** 弹窗里正在填的表单写成公告预览要的那部分 */
export function noticeOfForm(form: CommonForm): Pick<NoticeModel, 'reason' | 'effMode' | 'eff' | 'notice' | 'days'> {
  return { reason: form.reason || '（未填写）', effMode: form.effMode, eff: form.eff, notice: form.notice, days: daysOf(form) }
}

/** 公告什么时候发：指定日期的是生效日往前数公告天数，复核后即生效的是今天（原型的 noticeDate） */
export function noticeDate(n: Pick<NoticeModel, 'effMode' | 'eff' | 'days' | 'sendDate'>, todayText: string): string {
  if (n.sendDate) return n.sendDate
  return n.effMode === 'now' ? todayText : addDays(n.eff, -n.days)
}

export const NOTICE_DIR_TEXT: Record<Exclude<Dir, ''>, string> = { 放宽: '披露门槛放宽', 收紧: '披露门槛收紧（保护更强）', 调整: '展示方式调整' }
