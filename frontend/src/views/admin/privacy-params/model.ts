/* “防反推参数”页面上不碰界面的那部分：把接口的参数、变更排成页面上的行，提交前照原型的写法校验，
 * 一张“两项一起改”的变更单（接口里是连着的两条变更）折成一行，公告预览要用的内容。 */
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
  PAIR_NAME,
  PARAM_COPY,
  PLATFORM_PARAM,
  WAITING,
  WHOLE_DEFAULT,
  addDays,
  dateText,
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
  /** “某日起改为某值”：有一条已复核、待生效的变更 */
  nextText: string
  /** 有一条变更待复核 */
  pending: boolean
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

const APPROVED: ParamChangeStatus[] = ['PENDING_EFFECTIVE', 'EFFECTIVE', 'SUPERSEDED']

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
  /* 整周期按实际执行的汇总：大类自己可以不单独设（value.wholePeriod 是 null） */
  const labels = list.items.map((i) => {
    const picked = pick === 'wholePeriod' ? i.effective.wholePeriod : i.value.specLevel
    return list.options[pick].find((o) => o.value === picked)?.label ?? picked
  })
  const same = labels.every((l) => l === labels[0])
  if (pick === 'wholePeriod') return same ? `全部大类${labels[0]}` : '按大类配置'
  if (same) return labels[0]
  /* 选项从细到粗：最细的是各大类里排在最前面的那一档 */
  const finest = list.options.specLevel.find((o) => list.items.some((i) => i.value.specLevel === o.value))
  return `按大类配置，最细到${finest?.label ?? labels[0]}`
}

export function buildRows(items: ParamItem[], granularity: DisclosureGranularityList | null, changes: ParamChange[]): ParamRow[] {
  return PARAM_COPY.map((copy): ParamRow => {
    const base = { id: copy.id, g: copy.g, copy, nextText: '', pending: false, last: null, canEdit: false }
    if (copy.code === null) {
      const whole = copy.id === 'whole'
      const valueText = summary(granularity, whole ? 'wholePeriod' : 'specLevel')
      const defaultText = whole ? WHOLE_DEFAULT : NO_DATA
      return { ...base, item: null, valueText, defaultText, off: whole && valueText !== NO_DATA && valueText !== defaultText, editTip: whole ? WAITING.wholeByCategory : WAITING.noSpecParam }
    }
    const item = items.find((i) => i.code === copy.code) ?? null
    if (!item) return { ...base, item: null, valueText: NO_DATA, defaultText: NO_DATA, off: false, editTip: WAITING.noParam }
    const flight = item.inFlight
    return {
      ...base,
      item,
      valueText: item.valueLabel,
      defaultText: defaultLabel(item),
      off: item.value !== item.defaultValue,
      nextText: flight?.status === 'PENDING_EFFECTIVE' ? `${dateText(flight.effectiveAt)} 起改为 ${flight.afterLabel}` : '',
      pending: flight?.status === 'IN_REVIEW',
      last: lastOf(item, changes),
      canEdit: item.canSubmit && !flight,
      editTip: !item.canSubmit ? WAITING.readonly : flight ? WAITING.inFlight : '',
    }
  })
}

// ---------------------------------------------------------------- 提交前的校验（照原型的 submit、submitBoth）

/** 两个弹窗共用的那部分表单：原因、提前公告、生效时间 */
export interface CommonForm {
  reason: string
  notice: boolean
  days: number
  effMode: 'date' | 'now'
  /** 生效日期，YYYY-MM-DD */
  eff: string
}

/** 公告期之外留给复核的天数：默认的生效日期 = 今天 + 公告天数 + 这么多天（和全品类主数据工作台的披露粒度一样） */
export const REVIEW_DAYS = 3
export const DEFAULT_NOTICE_DAYS = 7
/** 放宽的、说不清方向的变更至少提前公告的天数（后端同样拦） */
export const LOOSEN_MIN_DAYS = 7

export function newCommonForm(todayText: string): CommonForm {
  return { reason: '', notice: true, days: DEFAULT_NOTICE_DAYS, effMode: 'date', eff: addDays(todayText, DEFAULT_NOTICE_DAYS + REVIEW_DAYS) }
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

/** 要提前公告并且指定日期的最早生效日期：后端要求生效时刻不早于现在加公告天数，按 0 时生效算要再往后一天 */
export function earliestDate(form: Pick<CommonForm, 'notice' | 'days'>, todayText: string): string {
  return addDays(todayText, form.notice ? form.days + 1 : 1)
}

function dateProblem(form: CommonForm, todayText: string): string {
  if (form.effMode !== 'date' && !form.notice) return ''
  const earliest = earliestDate(form, todayText)
  if (form.eff >= earliest) return ''
  return form.notice ? `生效日期须不早于 ${earliest}（今天起满 ${form.days} 天公告期）` : '生效日期须晚于今天'
}

const num = (items: ParamItem[], code: string): number | null => {
  const item = items.find((i) => i.code === code)
  return item ? Number(item.value) : null
}
const shown = (items: ParamItem[], code: string): string => items.find((i) => i.code === code)?.valueLabel ?? NO_DATA

/** 单项修改提交前的校验；通过返回空串。参数之间的约束只对着别的参数现行的值查，在途的值由后端兜底 */
export function checkSingle(row: ParamRow, value: string, form: CommonForm, items: ParamItem[], todayText: string): string {
  const item = row.item
  if (!item) return WAITING.noParam
  if (value === '' || value === item.value) return '新值与当前值相同，无需提交'
  if (!form.reason.trim()) return '请填写变更原因'
  const v = Number(value)
  const k = num(items, K_CODE)
  const kPrice = num(items, K_PRICE_CODE)
  const batch = num(items, BATCH_CODE)
  const nMin = num(items, N_MIN_CODE)
  const code = item.code
  if (code === K_PRICE_CODE && k !== null && v < k) return `k_价不得低于 k（当前 ${shown(items, K_CODE)}）`
  if (code === K_CODE && kPrice !== null && v > kPrice) return `k 不得高于 k_价（当前 ${shown(items, K_PRICE_CODE)}），请先调高 k_价`
  if (code === BATCH_CODE && k !== null && v < k) return `最小回补批量不得小于 k（当前 ${shown(items, K_CODE)}）`
  if (code === K_CODE && batch !== null && v > batch) return `k 不得高于最小回补批量（当前 ${shown(items, BATCH_CODE)}）。可以用“两项一起改”，在一张变更单里同时调大 k 和最小回补批量`
  if (code === K_CODE && nMin !== null && v > nMin) return `k 不得高于最小数据池企业数（当前 ${shown(items, N_MIN_CODE)}）`
  const dom1 = num(items, 'disclosure.dominance1')
  const dom2 = num(items, 'disclosure.dominance2')
  if ((code === 'disclosure.dominance1' && dom2 !== null && v > dom2) || (code === 'disclosure.dominance2' && dom1 !== null && v < dom1)) return '优势度 1 不得高于优势度 2'
  const pDom1 = num(items, 'price.dominance1')
  const pDom2 = num(items, 'price.dominance2')
  if ((code === 'price.dominance1' && pDom2 !== null && v > pDom2) || (code === 'price.dominance2' && pDom1 !== null && v < pDom1)) return '价格优势度 1 不得高于价格优势度 2'
  return dateProblem(form, todayText)
}

/** 两项一起改提交前的校验；通过返回空串 */
export function checkPair(kValue: number, batchValue: number, form: CommonForm, items: ParamItem[], todayText: string): string {
  const k = num(items, K_CODE)
  const batch = num(items, BATCH_CODE)
  if (k === null || batch === null) return WAITING.noParam
  if (kValue <= k || batchValue <= batch) return '两项一起改用于同时调大这两项。只改其中一项或要调小的，请在参数表里分别修改'
  if (batchValue < kValue) return `最小回补批量不得小于 k：新的最小回补批量（${batchValue} 家）小于新的 k（${kValue} 家）`
  const kPrice = num(items, K_PRICE_CODE)
  const nMin = num(items, N_MIN_CODE)
  if (kPrice !== null && kValue > kPrice) return `k 不得高于 k_价（当前 ${shown(items, K_PRICE_CODE)}），请先调高 k_价`
  if (nMin !== null && kValue > nMin) return `k 不得高于最小数据池企业数（当前 ${shown(items, N_MIN_CODE)}）`
  if (!form.reason.trim()) return '请填写变更原因'
  return dateProblem(form, todayText)
}

/** 表单里的公告和生效时间写成接口要的三项。开着提前公告就一定是指定日期（原型提交时也是这样改过来的） */
export function effectiveOf(form: CommonForm): { effectiveMode: ParamEffectiveMode; effectiveAt?: string; announceDays: number } {
  if (form.notice || form.effMode === 'date') return { effectiveMode: 'AT_TIME', effectiveAt: startOfDay(form.eff), announceDays: form.notice ? form.days : 0 }
  return { effectiveMode: 'ON_APPROVAL', announceDays: 0 }
}

// ---------------------------------------------------------------- 变更：一张变更单一行

export interface ChangeItem {
  key: string
  name: string
  from: string
  to: string
}

export interface ChangeRow {
  /** 变更单的标识：两项一起改是 pair.pairId，单项是变更标识 */
  key: string
  /** 申请编号：两项一起改显示变更单编号 pair.pairNo */
  no: string
  /** 复核、驳回、撤回、撤销拿它的标识去做；两项一起改拿哪一条都是整张变更单一起 */
  change: ParamChange
  pair: boolean
  name: string
  from: string
  to: string
  /** 逐项的前后值：单项一条，两项一起改两条（k 在前） */
  items: ChangeItem[]
  dir: Exclude<Dir, ''>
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

/** 接口按变更一条一条给；同一张两项一起改的变更单的两条折成一行，位置在先出现的那一条上 */
export function foldChanges(changes: ParamChange[]): ChangeRow[] {
  const rows: ChangeRow[] = []
  const seen = new Set<string>()
  for (const c of changes) {
    if (!c.pair) {
      rows.push({ key: c.changeId, no: c.changeNo, change: c, pair: false, name: singleName(c), from: c.beforeLabel ?? '', to: c.afterLabel, items: [{ key: c.changeId, name: singleName(c), from: c.beforeLabel ?? '', to: c.afterLabel }], dir: DIR_TEXT[c.direction] })
      continue
    }
    if (seen.has(c.pair.pairId)) continue
    seen.add(c.pair.pairId)
    const mine: ChangeItem & { code: string } = { key: c.changeId, code: c.objectKey, name: PAIR_ITEM_NAME[c.objectKey] ?? c.objectName, from: c.beforeLabel ?? '', to: c.afterLabel }
    const p = c.pair.partner
    const other: ChangeItem & { code: string } = { key: p.changeId, code: p.objectKey, name: PAIR_ITEM_NAME[p.objectKey] ?? p.objectName, from: p.beforeLabel ?? '', to: p.afterLabel }
    const items = c.pair.lead ? [mine, other] : [other, mine]
    const sentence = (side: 'from' | 'to'): string => items.map((it) => `${PAIR_ITEM_SHORT[it.code] ?? it.name} ${it[side]}`).join('；')
    rows.push({
      key: c.pair.pairId,
      no: c.pair.pairNo,
      change: changes.find((x) => x.changeId === c.pair!.pairId) ?? c,
      pair: true,
      name: PAIR_NAME,
      from: sentence('from'),
      to: sentence('to'),
      items: items.map(({ key, name, from, to }) => ({ key, name, from, to })),
      dir: DIR_TEXT[c.direction],
    })
  }
  return rows
}

export interface StatusTag {
  text: string
  type: 'success' | 'danger' | 'info' | 'warning'
}

/** 变更历史里的状态。“已被取代”原型的示例里没有，是 SM-26 的状态名 */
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
    default:
      return { text: '已复核，待生效', type: 'warning' }
  }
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
}

export function noticeOfRow(row: ChangeRow): NoticeModel {
  const c = row.change
  return { items: row.items, dir: row.dir, reason: c.reason, effMode: c.effectiveMode === 'AT_TIME' ? 'date' : 'now', eff: dateText(c.effectiveAt), notice: c.announceDays > 0, days: c.announceDays }
}

/** 公告什么时候发：指定日期的是生效日往前数公告天数，复核后即生效的是今天（原型的 noticeDate） */
export function noticeDate(n: Pick<NoticeModel, 'effMode' | 'eff' | 'days'>, todayText: string): string {
  return n.effMode === 'now' ? todayText : addDays(n.eff, -n.days)
}

export const NOTICE_DIR_TEXT: Record<Exclude<Dir, ''>, string> = { 放宽: '披露门槛放宽', 收紧: '披露门槛收紧（保护更强）', 调整: '展示方式调整' }
