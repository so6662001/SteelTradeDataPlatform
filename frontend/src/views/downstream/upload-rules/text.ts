/* PG-D04 上传条件规则：页面上的固定文字、枚举的中文名和几个小的换算函数。
 * 文字照原型 docs/prototype/downstream/upload-rules.html；原型里的版本、条件、试算的数是示例数据，不在这里。 */
import type {
  UploadRuleCondition,
  UploadRuleConditionInput,
  UploadRuleDataType,
  UploadRuleDim,
  UploadRuleDimKind,
  UploadRuleDimension,
  UploadRuleMode,
  UploadRuleStatus,
  UploadRuleTrialImpact,
  UploadRuleVersion,
  UploadSettingGrain,
} from '@/api/sdp-downstream-api'
import { roleNames } from '@/config/roles'

/** 没有数据的位置写它 */
export const NO_DATA = '—'

export const DATA_TYPES: UploadRuleDataType[] = ['SALES', 'INVENTORY']
export const TYPE_NAME: Record<UploadRuleDataType, string> = { SALES: '销售', INVENTORY: '库存' }
export const MODE_NAME: Record<UploadRuleMode, string> = { INCLUDE: '只上传', EXCLUDE: '排除' }
export const STATUS_NAME: Record<UploadRuleStatus, string> = { DRAFT: '草稿', PENDING: '待生效', ACTIVE: '生效中', RETIRED: '已失效' }
export const GRAIN_NAME: Record<UploadSettingGrain, string> = { LINE: '行级模式', DAILY_SUMMARY: '日汇总模式' }

/** 统计维度模板的中文名（规格类的条件只对这个模板的品名生效） */
export const TEMPLATE_NAME: Record<string, string> = { CONSTRUCTION: '建材', PLATE: '板材', PIPE: '管材', SECTION: '型材' }

/* 等接口的地方，鼠标停上去的说明 */
export const WAITING = {
  filtered: '昨日被规则过滤的条数由每日上传汇总给出，上传接口和每日汇总做出来以后才有',
  volume: '来源系统每天大约上传多少，等上传接口做出来以后才有',
  fileTrial: '上传样例文件试算还没有做：文件的格式、列怎么对应到条件还没有定',
}

export const READONLY_TIP = '当前角色只能查看，修改规则由企业管理员或数据管理员操作'

// ---------------------------------------------------------------- 维度

interface DimMeta {
  label: string
  kind: UploadRuleDimKind
  unit?: string
  template?: string
}

/* 每个维度的名称、取值的样子、单位：维度清单（接口）没有取到、或者历史版本里有现在用不了的维度时，条件照样读得出来。
 * 接口给了的以接口为准。写成 Record 是为了契约加了维度而这里没有跟上时，类型检查过不去。 */
export const DIM_META: Record<UploadRuleDim, DimMeta> = {
  CATEGORY: { label: '大类', kind: 'VALUES' },
  PRODUCT: { label: '品名', kind: 'VALUES' },
  MATERIAL: { label: '材质', kind: 'VALUES' },
  MILL: { label: '品牌', kind: 'VALUES' },
  WAREHOUSE: { label: '仓库', kind: 'VALUES' },
  WAREHOUSE_REGION: { label: '仓库所在地', kind: 'REGIONS' },
  DEST_REGION: { label: '流向地', kind: 'REGIONS' },
  CUSTOMER_TYPE: { label: '客户类型', kind: 'VALUES' },
  BIZ_DATE_FROM: { label: '业务日期', kind: 'DATE' },
  LINE_WEIGHT: { label: '单笔吨位', kind: 'THRESHOLD', unit: '吨' },
  LINE_QUANTITY: { label: '单笔数量', kind: 'THRESHOLD' },
  MEASURE_TYPE: { label: '计量类型', kind: 'VALUES' },
  DIAMETER: { label: '直径', kind: 'RANGE', unit: 'mm', template: 'CONSTRUCTION' },
  THICKNESS: { label: '厚度', kind: 'RANGE', unit: 'mm', template: 'PLATE' },
  WIDTH: { label: '宽度', kind: 'RANGE', unit: 'mm', template: 'PLATE' },
  WALL_THICKNESS: { label: '壁厚', kind: 'RANGE', unit: 'mm', template: 'PIPE' },
  NEG_TOLERANCE_PCT: { label: '负差', kind: 'RANGE', unit: '%', template: 'SECTION' },
  UNIT_WEIGHT_KG: { label: '公斤数', kind: 'RANGE', unit: 'kg/m', template: 'SECTION' },
}

const MEASURE_NAME: Record<string, string> = { TONNAGE: '吨位（钢材）', QUANTITY: '数量（非钢材）' }

/** “添加条件”里维度下拉的顺序，照原型；清单里没有的排在后面 */
const PICK_ORDER: UploadRuleDim[] = [
  'CATEGORY', 'PRODUCT', 'MATERIAL', 'DIAMETER', 'THICKNESS', 'WIDTH', 'WALL_THICKNESS', 'NEG_TOLERANCE_PCT', 'UNIT_WEIGHT_KG',
  'MEASURE_TYPE', 'MILL', 'WAREHOUSE', 'WAREHOUSE_REGION', 'DEST_REGION', 'CUSTOMER_TYPE', 'BIZ_DATE_FROM', 'LINE_WEIGHT', 'LINE_QUANTITY',
]

export function sortDims(items: UploadRuleDimension[]): UploadRuleDimension[] {
  const at = (d: UploadRuleDimension): number => {
    const i = PICK_ORDER.indexOf(d.dim)
    return i < 0 ? PICK_ORDER.length : i
  }
  return [...items].sort((a, b) => at(a) - at(b))
}

/** 维度在“添加条件”下拉里的名字（照原型：规格类带上模板，几个阈值类的写全） */
export function pickName(d: Pick<UploadRuleDimension, 'dim' | 'label' | 'kind' | 'template'>): string {
  if (d.kind === 'RANGE') return `${d.label}范围（${TEMPLATE_NAME[d.template ?? ''] ?? d.template ?? ''}）`
  if (d.dim === 'BIZ_DATE_FROM') return '业务日期起点'
  if (d.dim === 'LINE_WEIGHT') return '单笔吨位上下限'
  if (d.dim === 'LINE_QUANTITY') return '单笔数量上下限（非钢材）'
  return d.label
}

/** 型材的两个规格维度各自对应的“第二维度” */
export const SECTION_SECOND: Partial<Record<UploadRuleDim, string>> = { NEG_TOLERANCE_PCT: '负差', UNIT_WEIGHT_KG: '公斤' }

/** 数值类条件打开时预填的数和步长（照原型） */
export const RANGE_DEFAULT: Partial<Record<UploadRuleDim, { lo: number; hi: number; step: number }>> = {
  DIAMETER: { lo: 12, hi: 25, step: 1 },
  THICKNESS: { lo: 2, hi: 6, step: 0.5 },
  WIDTH: { lo: 1250, hi: 1500, step: 50 },
  WALL_THICKNESS: { lo: 2, hi: 4.5, step: 0.5 },
  NEG_TOLERANCE_PCT: { lo: 3, hi: 8, step: 1 },
  UNIT_WEIGHT_KG: { lo: 40, hi: 50, step: 1 },
}
export const THRESHOLD_DEFAULT: Partial<Record<UploadRuleDim, { value: number; step: number; max: number }>> = {
  LINE_WEIGHT: { value: 300, step: 50, max: 5000 },
  LINE_QUANTITY: { value: 5000, step: 100, max: 1000000 },
}

/** 取值没有可选项、要自己填编码的维度：填什么 */
export const FREE_ENTRY_HINT: Partial<Record<UploadRuleDim, string>> = {
  PRODUCT: '填品名编码（和 ERP 上传时用的一样，见接口文档的品名字典），输入后回车，可以填多个。平台现在不核对这一项，填什么存什么。',
  MATERIAL: '填标准牌号（和 ERP 上传时用的一样，见接口文档的材质字典），输入后回车，可以填多个。平台现在不核对这一项，填什么存什么。',
  WAREHOUSE: '填 ERP 上传时用的仓库编码，输入后回车，可以填多个。仓库是本企业自己的编码，平台不核对。',
}

// ---------------------------------------------------------------- 条件怎么读

export type DimMap = Partial<Record<UploadRuleDim, UploadRuleDimension>>

export const dimMapOf = (items: UploadRuleDimension[] | null | undefined): DimMap => Object.fromEntries((items ?? []).map((d) => [d.dim, d]))

function metaOf(dim: UploadRuleDim, dims: DimMap): DimMeta {
  const fromApi = dims[dim]
  const fixed = DIM_META[dim] ?? { label: dim, kind: 'VALUES' as const }
  return fromApi ? { label: fromApi.label, kind: fromApi.kind, unit: fromApi.unit ?? fixed.unit, template: fromApi.template ?? fixed.template } : fixed
}

/** 运算的写法。只排除一个取值时写“为”，照原型（“排除：品牌 为 北辰”） */
export function opText(c: Pick<UploadRuleConditionInput, 'mode' | 'op' | 'values'>): string {
  if (c.op === 'IN') return c.mode === 'EXCLUDE' && c.values.length === 1 ? '为' : '属于'
  return { GTE: '不早于', GT: '大于', LT: '小于', BETWEEN: '介于' }[c.op]
}

export interface ConditionView {
  /** 维度的名称 */
  dim: string
  op: string
  /** 取值，一个一个的 */
  vals: string[]
  /** 括号里的补充说明；没有是空串 */
  note: string
}

/** 把一个条件拆成页面上的几段：维度、运算、取值、补充说明 */
export function conditionView(c: UploadRuleConditionInput, dims: DimMap = {}): ConditionView {
  const meta = metaOf(c.dim, dims)
  const base = { dim: meta.label, op: opText(c) }
  if (meta.kind === 'VALUES' || meta.kind === 'REGIONS') {
    const options = dims[c.dim]?.options
    const nameOf = (v: string, i: number): string => {
      if (c.dim === 'MEASURE_TYPE') return options?.find((o) => o.value === v)?.label ?? MEASURE_NAME[v] ?? v
      return c.labels?.[i] || options?.find((o) => o.value === v)?.label || v
    }
    return { ...base, vals: c.values.map(nameOf), note: '' }
  }
  if (meta.kind === 'DATE') return { ...base, vals: [c.values[0] ?? ''], note: '' }
  if (meta.kind === 'THRESHOLD') {
    if (c.dim === 'LINE_QUANTITY') return { ...base, vals: [`${c.values[0] ?? ''}（按品名的数量单位）`], note: '只对非钢材生效' }
    return { ...base, vals: [`${c.values[0] ?? ''} ${meta.unit ?? ''}`.trim()], note: '' }
  }
  const template = TEMPLATE_NAME[meta.template ?? ''] ?? meta.template
  return { ...base, vals: [`${c.values[0] ?? ''}–${c.values[1] ?? ''} ${meta.unit ?? ''}`.trim()], note: template ? `只对${template}生效` : '' }
}

/** “本次修改”里的一行：只上传 大类 属于 建筑钢材、热轧板卷 */
export function conditionLine(c: UploadRuleConditionInput, dims: DimMap = {}): string {
  const v = conditionView(c, dims)
  return `${MODE_NAME[c.mode]} ${v.dim} ${v.op} ${v.vals.join('、')}`
}

/** 条件前面的词：排除的写“排除：”，第一个只上传的写“只上传：”，后面的写“且” */
export function prefixOf(list: Pick<UploadRuleCondition, 'mode'>[], index: number): string {
  if (list[index].mode === 'EXCLUDE') return '排除：'
  return list.findIndex((x) => x.mode === 'INCLUDE') === index ? '只上传：' : '且'
}

/** 两个条件是不是同一条（条件类型、维度、运算、取值都一样） */
export const conditionKey = (c: UploadRuleConditionInput): string => JSON.stringify([c.mode, c.dim, c.op, c.values])
/** 后端规定同一种条件类型、同一个维度、同一种运算只能有一条：这三样一样就是“同一格” */
export const slotKey = (c: Pick<UploadRuleConditionInput, 'mode' | 'dim' | 'op'>): string => `${c.mode}/${c.dim}/${c.op}`

/** 条件交回后端时的样子（去掉自然语言写法） */
export function inputOf(c: UploadRuleCondition): UploadRuleConditionInput {
  const out: UploadRuleConditionInput = { mode: c.mode, dim: c.dim, op: c.op, values: [...c.values] }
  if (c.labels?.length) out.labels = [...c.labels]
  return out
}

/** 草稿相对现在执行的规则改了什么：“新增 1 个条件、移除 1 个条件”；没有改是空串 */
export function diffText(added: number, removed: number): string {
  return `${added ? `新增 ${added} 个条件` : ''}${added && removed ? '、' : ''}${removed ? `移除 ${removed} 个条件` : ''}`
}

// ---------------------------------------------------------------- 版本

export const versionName = (v: Pick<UploadRuleVersion, 'versionNo'> | null | undefined): string => (v?.versionNo === undefined || v?.versionNo === null ? NO_DATA : `v${v.versionNo}`)

/** 修改人当时的角色，中文名 */
export const editorRole = (v: Pick<UploadRuleVersion, 'editedByRole'>): string => (v.editedByRole ? roleNames(v.editedByRole.split(',').map((r) => r.trim()).filter(Boolean)) : '')

export const statusTag = (status: UploadRuleStatus): 'success' | 'warning' | 'info' => (status === 'ACTIVE' ? 'success' : status === 'PENDING' ? 'warning' : 'info')

/** 版本历史“变更摘要”一栏：后端按条件的增减写的摘要，保存时填了变更说明的接在后面 */
export function summaryOf(v: Pick<UploadRuleVersion, 'changeSummary' | 'changeNote'>): string {
  const summary = v.changeSummary || NO_DATA
  return v.changeNote ? `${summary}（说明：${v.changeNote}）` : summary
}

// ---------------------------------------------------------------- 时间（一律北京时间）

const TIME_FORMAT = new Intl.DateTimeFormat('zh-CN', { timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' })

function parts(t: Date): Record<string, string> {
  return Object.fromEntries(TIME_FORMAT.formatToParts(t).map((x) => [x.type, x.value]))
}

/** 接口里带时区的时间写成“2026-11-09 16:42” */
export function timeText(iso: string | null | undefined): string {
  if (!iso) return NO_DATA
  const t = new Date(iso)
  if (Number.isNaN(t.getTime())) return iso
  const p = parts(t)
  return `${p.year}-${p.month}-${p.day} ${p.hour}:${p.minute}`
}

/** 北京时间的今天再过 n 天的日期，yyyy-MM-dd */
export function dayAfter(n: number, now: Date = new Date()): string {
  const p = parts(new Date(now.getTime() + n * 86_400_000))
  return `${p.year}-${p.month}-${p.day}`
}

/** 选的“yyyy-MM-dd HH:mm”（北京时间）写成接口要的带时区的时间 */
export const toOffsetTime = (picked: string): string => `${picked.replace(' ', 'T')}:00+08:00`

export const NOTE_MAX = 200
/** 指定生效时间最晚多少天以后（后端 3967） */
export const EFFECTIVE_MAX_DAYS = 365

// ---------------------------------------------------------------- 试算

export interface ImpactTotals {
  uploadedRows: number
  uploadedTons: number
  droppedRows: number
  droppedTons: number
  nonSteelDroppedRows: number
  /** 不再上传的占近几日已上传的百分之几，一位小数；钢材按吨位，没有钢材时按条数；分母是零时为 null */
  pct: number | null
}

/** 试算算得出来时的几个合计。算不了（available 是 false）返回 null：页面这时不显示数，也不显示 0 */
export function impactTotals(impact: UploadRuleTrialImpact | null | undefined): ImpactTotals | null {
  if (!impact || !impact.available) return null
  const steel = impact.steel ?? []
  const nonSteel = impact.nonSteel ?? []
  const sum = <T>(list: T[], pick: (x: T) => number): number => list.reduce((a, x) => a + pick(x), 0)
  const totals = {
    uploadedRows: sum(steel, (p) => p.uploadedRows),
    uploadedTons: sum(steel, (p) => p.uploadedTons),
    droppedRows: sum(steel, (p) => p.droppedRows),
    droppedTons: sum(steel, (p) => p.droppedTons),
    nonSteelDroppedRows: sum(nonSteel, (p) => p.droppedRows),
  }
  const ratio = steel.length
    ? totals.uploadedTons > 0 ? totals.droppedTons / totals.uploadedTons : null
    : sum(nonSteel, (p) => p.uploadedRows) > 0 ? totals.nonSteelDroppedRows / sum(nonSteel, (p) => p.uploadedRows) : null
  return { ...totals, pct: ratio === null ? null : Number((ratio * 100).toFixed(1)) }
}

/** 试算算不了时写的话 */
export const TRIAL_UNAVAILABLE = '现在算不了：平台还没有接上已上传数据的来源，试算不出有多少条、多少吨会不再上传。这不是“0 条”。规则照样可以保存，生效后在每日汇总里看实际被过滤的条数。'
export const NO_DATA_UNAVAILABLE = '现在算不了：平台还没有接上已上传数据的来源，估算不出此规则下有多少天没有可报送的数据。'

/** 上传量减少到这个百分比以上，提醒同步更新数据覆盖声明（照原型） */
export const COVER_ALERT_PCT = 10
