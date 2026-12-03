/* 上传条件规则（T-M2-04）的 mock：下游经销端“上传条件规则”页（PG-D04）的九个接口。页面本身是 T-M2-22 的。
 *
 * 示例数据照原型页面 docs/prototype/downstream/upload-rules.html 的页面脚本（现在执行的规则 V7、版本历史 HISTORY、近 7 日已上传的基数 BASE）。
 * 这些数据只写在那个页面文件里，公共脚本里没有，proto() 取不到，所以抄在这里。原型没有的东西是编的：版本的标识、
 * 大类和品牌的编码（都用上架画像的 mock 里的写法，页面上这两个条件的可选项就是从上架画像的选项接口取的）、仓库的编码。
 *
 * 和原型页面不一样的地方（规则以后端为准）：
 *   - 原型里销售和库存共用一个版本号（v1 到 v7）；后端是销售、库存各一套版本、各自编号。这里销售有 v1 到 v6、库存有 v1 到 v4；
 *   - 原型的“按 ERP 内部编码排除”是二期的（DN-23），后端没有，这里也没有；
 *   - 原型的“规格范围”在后端是建材的直径、板材的厚度和宽度三个维度；
 *   - 原型有“从模板开始”，后端没有模板的接口：模板就是页面上预填的几份条件，用保存草稿的接口提交；
 *   - 原型在有待生效的版本时再保存会自动顶掉它；后端要先取消待生效的版本（3965）；
 *   - 取值是编码、名称另给（labels），原型里只有名称。
 *
 * 试算：后端现在还没有“已上传数据”的来源（T-M2-06 以后才有），两项估算都返回 available=false、NO_DATA_SOURCE。
 * mock 两种样子都给：销售规则的试算照原型的基数给出算得出来的样子（新增的大类、品名条件按整条算，别的条件按不影响算，只是示例）；
 * 库存规则的试算是后端现在真实的样子（算不了）。页面两种都要能显示。
 * 改草稿、试算、保存、取消、回滚会改这里的内存状态，刷新页面就恢复。 */
import type {
  UploadRuleCondition,
  UploadRuleConditionInput,
  UploadRuleDataType,
  UploadRuleDim,
  UploadRuleDimension,
  UploadRuleMode,
  UploadRuleOp,
  UploadRuleTrial,
  UploadRuleVersion,
} from '@/api/sdp-downstream-api'
import type { OperationTypes } from '@/api/operations'
import { proto } from '../prototype'
import { mockError, type MockRegistry } from '../registry'
import { readMockSession, writeMockSession } from '../session-state'
import { mockSessionOf } from './session'

const NOT_LOGGED_IN = '未登录或登录已失效'
const FORBIDDEN = '没有权限执行该操作'
const MAX_CONDITIONS = 50
const MAX_VALUES = 200
const MAX_VALUE_LENGTH = 64

const today = (): string => proto<string>('M.TODAY')
const addDays = (date: string, n: number): string => proto<(d: string, n: number) => string>('STP.addDays')(date, n)
const now = (): string => `${today()}T14:30:00+08:00`
const me = (): string => mockSessionOf('downstream').userName

interface DimDef {
  dim: UploadRuleDim
  apiName: string
  label: string
  kind: UploadRuleDimension['kind']
  ops: UploadRuleOp[]
  unit?: string
  template?: string
  salesOnly?: boolean
  checked?: boolean
  options?: { value: string; label: string }[]
}

const TEMPLATE_NAMES: Record<string, string> = { CONSTRUCTION: '建材', PLATE: '板材', PIPE: '管材', SECTION: '型材' }
const MEASURES = [
  { value: 'TONNAGE', label: '吨位（钢材）' },
  { value: 'QUANTITY', label: '数量（非钢材）' },
]

const DIMS: DimDef[] = [
  { dim: 'CATEGORY', apiName: 'category', label: '大类', kind: 'VALUES', ops: ['IN'], checked: true },
  { dim: 'PRODUCT', apiName: 'product', label: '品名', kind: 'VALUES', ops: ['IN'] },
  { dim: 'MATERIAL', apiName: 'material', label: '材质', kind: 'VALUES', ops: ['IN'] },
  { dim: 'MILL', apiName: 'mill', label: '品牌', kind: 'VALUES', ops: ['IN'], checked: true },
  { dim: 'WAREHOUSE', apiName: 'warehouse', label: '仓库', kind: 'VALUES', ops: ['IN'] },
  { dim: 'WAREHOUSE_REGION', apiName: 'warehouseRegion', label: '仓库所在地', kind: 'REGIONS', ops: ['IN'], checked: true },
  { dim: 'DEST_REGION', apiName: 'destRegion', label: '流向地', kind: 'REGIONS', ops: ['IN'], checked: true, salesOnly: true },
  { dim: 'CUSTOMER_TYPE', apiName: 'customerType', label: '客户类型', kind: 'VALUES', ops: ['IN'], salesOnly: true, options: [{ value: '终端', label: '终端' }, { value: '贸易商', label: '贸易商' }] },
  { dim: 'BIZ_DATE_FROM', apiName: 'bizDate', label: '业务日期', kind: 'DATE', ops: ['GTE'] },
  { dim: 'LINE_WEIGHT', apiName: 'lineWeight', label: '单笔吨位', kind: 'THRESHOLD', ops: ['GT', 'LT'], unit: '吨', salesOnly: true },
  { dim: 'LINE_QUANTITY', apiName: 'lineQuantity', label: '单笔数量', kind: 'THRESHOLD', ops: ['GT', 'LT'], salesOnly: true },
  { dim: 'MEASURE_TYPE', apiName: 'measureType', label: '计量类型', kind: 'VALUES', ops: ['IN'], options: MEASURES },
  { dim: 'DIAMETER', apiName: 'diameter', label: '直径', kind: 'RANGE', ops: ['BETWEEN'], unit: 'mm', template: 'CONSTRUCTION' },
  { dim: 'THICKNESS', apiName: 'thickness', label: '厚度', kind: 'RANGE', ops: ['BETWEEN'], unit: 'mm', template: 'PLATE' },
  { dim: 'WIDTH', apiName: 'width', label: '宽度', kind: 'RANGE', ops: ['BETWEEN'], unit: 'mm', template: 'PLATE' },
  { dim: 'WALL_THICKNESS', apiName: 'wallThickness', label: '壁厚', kind: 'RANGE', ops: ['BETWEEN'], unit: 'mm', template: 'PIPE' },
  { dim: 'NEG_TOLERANCE_PCT', apiName: 'negTolerancePct', label: '负差', kind: 'RANGE', ops: ['BETWEEN'], unit: '%', template: 'SECTION' },
  { dim: 'UNIT_WEIGHT_KG', apiName: 'unitWeightKg', label: '公斤数', kind: 'RANGE', ops: ['BETWEEN'], unit: 'kg/m', template: 'SECTION' },
]

const defOf = (dim: UploadRuleDim): DimDef => DIMS.find((d) => d.dim === dim) as DimDef
const modesOf = (def: DimDef): UploadRuleMode[] => (def.dim === 'BIZ_DATE_FROM' ? ['INCLUDE'] : ['INCLUDE', 'EXCLUDE'])
const dimsOf = (dataType: UploadRuleDataType): DimDef[] => DIMS.filter((d) => dataType === 'SALES' || !d.salesOnly)

/** 一个条件的自然语言写法，和后端的写法一样 */
function describe(c: Omit<UploadRuleCondition, 'text'>): string {
  const def = defOf(c.dim)
  if (def.kind === 'VALUES' || def.kind === 'REGIONS') {
    const names = c.dim === 'MEASURE_TYPE' ? c.values.map((v) => MEASURES.find((m) => m.value === v)?.label ?? v) : c.labels ?? c.values
    return `${def.label} ${c.mode === 'EXCLUDE' && names.length === 1 ? '为' : '属于'} ${names.join('、')}`
  }
  if (def.kind === 'DATE') return `${def.label} 不早于 ${c.values[0]}`
  if (def.kind === 'THRESHOLD') {
    return `${def.label}${c.op === 'GT' ? ' 大于 ' : ' 小于 '}${c.values[0]}${c.dim === 'LINE_QUANTITY' ? '（按品名的数量单位，只对非钢材生效）' : ` ${def.unit}`}`
  }
  return `${def.label} 介于 ${c.values[0]}–${c.values[1]} ${def.unit}（只对${TEMPLATE_NAMES[def.template as string]}生效）`
}

function cond(mode: UploadRuleMode, dim: UploadRuleDim, op: UploadRuleOp, values: string[], labels?: string[]): UploadRuleCondition {
  const c: Omit<UploadRuleCondition, 'text'> = { mode, dim, op, values }
  if (labels && labels.length) c.labels = labels
  return { ...c, text: `${mode === 'INCLUDE' ? '只上传' : '排除'} ${describe(c)}` }
}

function describeAll(conditions: UploadRuleCondition[]): string {
  if (!conditions.length) return '全量上传'
  const part = (mode: UploadRuleMode): string[] => conditions.filter((c) => c.mode === mode).map(describe)
  const out: string[] = []
  if (part('INCLUDE').length) out.push(`只上传：${part('INCLUDE').join('，且')}`)
  if (part('EXCLUDE').length) out.push(`排除：${part('EXCLUDE').join('，或')}`)
  return out.join('；')
}

const keyOf = (c: UploadRuleCondition): string => JSON.stringify([c.mode, c.dim, c.op, c.values])
const sameRule = (a: UploadRuleCondition[], b: UploadRuleCondition[]): boolean => a.length === b.length && a.every((c) => b.some((o) => keyOf(o) === keyOf(c)))
const diffOf = (before: UploadRuleCondition[], after: UploadRuleCondition[]): { added: UploadRuleCondition[]; removed: UploadRuleCondition[] } => ({
  added: after.filter((c) => !before.some((o) => keyOf(o) === keyOf(c))),
  removed: before.filter((o) => !after.some((c) => keyOf(c) === keyOf(o))),
})

/* 原型里现在执行的规则（V7）用到的几个条件 */
const C = {
  build: () => cond('INCLUDE', 'CATEGORY', 'IN', ['CONSTRUCTION_STEEL'], ['建筑钢材']),
  cat: () => cond('INCLUDE', 'CATEGORY', 'IN', ['AUX_MATERIAL', 'CONSTRUCTION_STEEL', 'HOT_ROLLED_COIL'], ['配套辅材', '建筑钢材', '热轧板卷']),
  wh: () => cond('INCLUDE', 'WAREHOUSE', 'IN', ['WH01', 'WH02', 'WH03'], ['苏州望亭库', '上海宝山库', '无锡惠山库']),
  date: () => cond('INCLUDE', 'BIZ_DATE_FROM', 'GTE', ['2025-10-01']),
  brand: () => cond('EXCLUDE', 'MILL', 'IN', ['BR_05'], ['北辰']),
  ton: () => cond('EXCLUDE', 'LINE_WEIGHT', 'GT', ['500']),
}

interface Draft {
  versionId: string
  conditions: UploadRuleCondition[]
  trialed: boolean
  rollbackOfVersionNo?: number
  editedAt: string
}

let versions: UploadRuleVersion[] | null = null
let drafts: Partial<Record<UploadRuleDataType, Draft>> = {}
let seq = 0

function saved(dataType: UploadRuleDataType, no: number, conditions: UploadRuleCondition[], by: string, role: string, at: string, eff: string, summary: string): UploadRuleVersion {
  return {
    versionId: String(7650000000000000000n + BigInt((dataType === 'SALES' ? 100 : 200) + no)),
    dataType,
    versionNo: no,
    status: 'RETIRED',
    conditions,
    text: describeAll(conditions),
    trialed: true,
    changeSummary: summary,
    effectiveAt: `${eff}:00+08:00`.replace(' ', 'T'),
    editedByName: by,
    editedByRole: role,
    editedAt: `${at}:00+08:00`.replace(' ', 'T'),
    cancellable: false,
    canRollback: true,
  }
}

/** 还原成示例数据开始时的样子 */
export function resetUploadRuleMock(): void {
  const boss = me()
  versions = [
    saved('SALES', 1, [], boss, 'DN_ADMIN', '2025-09-25 16:02', '2025-09-25 16:02', '首次设置：全量上传'),
    saved('SALES', 2, [C.build()], boss, 'DN_ADMIN', '2025-10-08 15:46', '2025-10-09 00:00', '新增只上传“大类 属于 建筑钢材”'),
    saved('SALES', 3, [C.cat()], boss, 'DN_ADMIN', '2025-12-02 11:20', '2025-12-03 00:00', '新增只上传“大类 属于 配套辅材、建筑钢材、热轧板卷”；移除只上传“大类 属于 建筑钢材”'),
    saved('SALES', 4, [C.cat(), C.wh(), C.date()], boss, 'DN_ADMIN', '2026-03-16 14:08', '2026-03-17 00:00', '新增只上传“仓库 属于 苏州望亭库、上海宝山库、无锡惠山库”；新增只上传“业务日期 不早于 2025-10-01”'),
    saved('SALES', 5, [C.cat(), C.wh(), C.date(), C.brand()], '刘雯', 'DN_DATA', '2026-06-22 09:30', '2026-06-23 00:00', '新增排除“品牌 为 北辰”'),
    saved('SALES', 6, [C.cat(), C.wh(), C.date(), C.brand(), C.ton()], boss, 'DN_ADMIN', '2026-11-09 16:42', '2026-11-10 00:00', '新增排除“单笔吨位 大于 500 吨”'),
    saved('INVENTORY', 1, [], boss, 'DN_ADMIN', '2025-09-25 16:02', '2025-09-25 16:02', '首次设置：全量上传'),
    saved('INVENTORY', 2, [C.cat()], boss, 'DN_ADMIN', '2025-12-02 11:20', '2025-12-03 00:00', '新增只上传“大类 属于 配套辅材、建筑钢材、热轧板卷”'),
    saved('INVENTORY', 3, [C.cat(), C.wh()], boss, 'DN_ADMIN', '2026-03-16 14:08', '2026-03-17 00:00', '新增只上传“仓库 属于 苏州望亭库、上海宝山库、无锡惠山库”'),
    saved('INVENTORY', 4, [C.cat(), C.wh(), C.brand()], '刘雯', 'DN_DATA', '2026-06-22 09:30', '2026-06-23 00:00', '新增排除“品牌 为 北辰”'),
  ]
  for (const dataType of ['SALES', 'INVENTORY'] as const) {
    const last = versions.filter((v) => v.dataType === dataType).pop() as UploadRuleVersion
    last.status = 'ACTIVE'
    last.canRollback = false
  }
  drafts = {}
  seq = 0
}

function all(): UploadRuleVersion[] {
  if (!versions) resetUploadRuleMock()
  return versions!
}

const ofType = (dataType: UploadRuleDataType): UploadRuleVersion[] => all().filter((v) => v.dataType === dataType)
const effectiveOf = (dataType: UploadRuleDataType): UploadRuleVersion | undefined => ofType(dataType).find((v) => v.status === 'ACTIVE')
const pendingOf = (dataType: UploadRuleDataType): UploadRuleVersion | undefined => ofType(dataType).find((v) => v.status === 'PENDING')
const currentOf = (dataType: UploadRuleDataType): UploadRuleCondition[] => effectiveOf(dataType)?.conditions ?? []

function draftView(dataType: UploadRuleDataType, d: Draft): UploadRuleVersion {
  const view: UploadRuleVersion = {
    versionId: d.versionId,
    dataType,
    status: 'DRAFT',
    conditions: d.conditions,
    text: describeAll(d.conditions),
    trialed: d.trialed,
    editedByName: me(),
    editedByRole: 'DN_ADMIN',
    editedAt: d.editedAt,
    cancellable: false,
    canRollback: false,
  }
  if (d.rollbackOfVersionNo !== undefined) view.rollbackOfVersionNo = d.rollbackOfVersionNo
  return view
}

function requireDownstream(): void {
  all()
  const s = readMockSession()
  if (!s.loggedIn) throw mockError(1101, NOT_LOGGED_IN)
  if (s.portal !== 'downstream') throw mockError(1102, FORBIDDEN)
}

function requireNoPending(dataType: UploadRuleDataType): void {
  if (pendingOf(dataType)) throw mockError(3965, '有一个待生效的版本，要先取消它才能修改规则', 409)
}

const invalid = (detail: string): Error => mockError(3969, `上传条件不对：${detail}`)

/** 校验并整理页面填的条件，规则和后端一样（只是不查字典） */
function normalize(dataType: UploadRuleDataType, raw: UploadRuleConditionInput[]): UploadRuleCondition[] {
  if (raw.length > MAX_CONDITIONS) throw invalid(`一份规则最多 ${MAX_CONDITIONS} 个条件`)
  const seen = new Set<string>()
  const out = raw.map((each) => {
    const def = dimsOf(dataType).find((d) => d.dim === each.dim)
    if (!def) throw invalid(`${dataType === 'SALES' ? '销售' : '库存'}规则不能用“${defOf(each.dim).label}”这个条件`)
    if (!modesOf(def).includes(each.mode)) throw invalid(`“${def.label}”不能用作“${each.mode === 'INCLUDE' ? '只上传' : '排除'}”条件`)
    if (!def.ops.includes(each.op)) throw invalid(`“${def.label}”不支持这种运算`)
    const key = `${each.mode}/${each.dim}/${each.op}`
    if (seen.has(key)) throw invalid(`同一种条件类型下，“${def.label}”的同一种运算只能有一条`)
    seen.add(key)
    const values = each.values.map((v) => v.trim())
    if (def.kind === 'VALUES' || def.kind === 'REGIONS') {
      if (!values.length) throw invalid(`“${def.label}”至少选一个取值`)
      if (values.length > MAX_VALUES) throw invalid(`“${def.label}”最多 ${MAX_VALUES} 个取值`)
      if (values.some((v) => !v || v.length > MAX_VALUE_LENGTH)) throw invalid(`“${def.label}”的取值不能为空，也不能超过 ${MAX_VALUE_LENGTH} 个字`)
      if (def.kind === 'REGIONS' && values.some((v) => !/^\d{6}$/.test(v))) throw invalid(`“${def.label}”的取值要是 6 位行政区划代码`)
      if (def.options && values.some((v) => !def.options!.some((o) => o.value === v))) throw invalid(`“${def.label}”只能是${def.options.map((o) => o.label).join('、')}`)
      const labelOf = new Map(values.map((v, i) => [v, each.labels?.[i]?.trim() || v]))
      const sorted = Array.from(labelOf.keys()).sort()
      return cond(each.mode, each.dim, each.op, sorted, each.labels?.length ? sorted.map((v) => labelOf.get(v) as string) : undefined)
    }
    if (def.kind === 'DATE') {
      if (values.length !== 1 || !/^\d{4}-\d{2}-\d{2}$/.test(values[0])) throw invalid(`“${def.label}”要填一个日期`)
      return cond(each.mode, each.dim, each.op, values)
    }
    const numbers = values.map(Number)
    if (numbers.some((n) => !Number.isFinite(n)) || values.some((v) => !v)) throw invalid(`“${def.label}”要填数字`)
    if (def.kind === 'THRESHOLD') {
      if (numbers.length !== 1) throw invalid(`“${def.label}”要填一个取值`)
      if (numbers[0] <= 0) throw invalid(`“${def.label}”要大于零`)
    } else if (numbers.length !== 2) {
      throw invalid(`“${def.label}”要填下限和上限两个数`)
    } else if (numbers[0] < 0 || numbers[0] >= numbers[1]) {
      throw invalid(`“${def.label}”的下限不能小于零，上限要大于下限`)
    }
    return cond(each.mode, each.dim, each.op, numbers.map(String))
  })
  return [...out.filter((c) => c.mode === 'INCLUDE'), ...out.filter((c) => c.mode === 'EXCLUDE')]
}

/* 原型里近 7 日已上传的基数：[条数, 吨位或数量] */
const STEEL_BASE = [
  { category: 'CONSTRUCTION_STEEL', categoryName: '建筑钢材', productName: '螺纹钢', sales: [1190, 7350] },
  { category: 'CONSTRUCTION_STEEL', categoryName: '建筑钢材', productName: '盘螺', sales: [263, 1624] },
  { category: 'CONSTRUCTION_STEEL', categoryName: '建筑钢材', productName: '高线', sales: [95, 587] },
  { category: 'HOT_ROLLED_COIL', categoryName: '热轧板卷', productName: '热轧卷板', sales: [254, 1567] },
  { category: 'HOT_ROLLED_COIL', categoryName: '热轧板卷', productName: '热轧带钢', sales: [101, 624] },
]
const QUANTITY_BASE = [{ category: 'AUX_MATERIAL', categoryName: '配套辅材', productName: '钢筋连接套筒', unit: '个', sales: [32, 10500] }]

/** 示例用的估算：新增的大类条件把整个大类拦下或放行，别的条件按不影响算 */
function dropped(added: UploadRuleCondition[], category: string): boolean {
  return added.some((c) => c.dim === 'CATEGORY' && (c.mode === 'INCLUDE' ? !c.values.includes(category) : c.values.includes(category)))
}

/** 原型的估算办法：新规则下每天还剩多少条销售数据。一条都不剩，30 天全没有；剩得越少，出现“一天一条都没有”的日子越多 */
function salesNoDataDays(added: UploadRuleCondition[]): number {
  if (!added.length) return 0
  const perDay = [...STEEL_BASE, ...QUANTITY_BASE].reduce((sum, p) => sum + (dropped(added, p.category) ? 0 : p.sales[0]), 0) / 7
  return perDay < 0.05 ? 30 : Math.min(30, Math.round(30 * Math.exp(-perDay)))
}

function trialOf(dataType: UploadRuleDataType, d: Draft): UploadRuleTrial {
  const { added, removed } = diffOf(currentOf(dataType), d.conditions)
  const yesterday = addDays(today(), -1)
  const window = { lookbackDays: 7, from: addDays(yesterday, -6), to: yesterday }
  const noDataWindow = { windowDays: 30, from: addDays(yesterday, -29), to: yesterday }
  const base = { dataType, conditions: d.conditions, added, removed, trialedAt: now() }
  if (dataType === 'INVENTORY') {
    return {
      ...base,
      impact: { available: false, unavailableReason: 'NO_DATA_SOURCE', ...window },
      noData: { hidden: false, available: false, unavailableReason: 'NO_DATA_SOURCE', ...noDataWindow },
    }
  }
  const part = (p: { category: string; sales: number[] }): [number, number] => (dropped(added, p.category) ? [p.sales[0], p.sales[1]] : [0, 0])
  return {
    ...base,
    impact: {
      available: true,
      ...window,
      steel: STEEL_BASE.map((p) => ({ categoryName: p.categoryName, productName: p.productName, uploadedRows: p.sales[0], uploadedTons: p.sales[1], droppedRows: part(p)[0], droppedTons: part(p)[1] })),
      nonSteel: QUANTITY_BASE.map((p) => ({ categoryName: p.categoryName, productName: p.productName, unit: p.unit, uploadedRows: p.sales[0], uploadedQuantity: p.sales[1], droppedRows: part(p)[0], droppedQuantity: part(p)[1] })),
    },
    /* 库存规则没有动，库存快照每天都有：两者都没有的日子是 0 */
    noData: { hidden: false, available: true, ...noDataWindow, salesDays: salesNoDataDays(added), inventoryDays: 0, bothDays: 0, dueDays: 22, bothDueDays: 0 },
  }
}

function putDraft(dataType: UploadRuleDataType, conditions: UploadRuleCondition[], rollbackOfVersionNo?: number): UploadRuleVersion {
  requireNoPending(dataType)
  const old = drafts[dataType]
  if (old && rollbackOfVersionNo === undefined && sameRule(old.conditions, conditions)) return draftView(dataType, old)
  const d: Draft = { versionId: old?.versionId ?? String(7650000000000001000n + BigInt(++seq)), conditions, trialed: false, editedAt: now() }
  if (rollbackOfVersionNo !== undefined) d.rollbackOfVersionNo = rollbackOfVersionNo
  drafts[dataType] = d
  return draftView(dataType, d)
}

function findVersion(versionId: string): UploadRuleVersion {
  if (!/^\d+$/.test(versionId)) throw mockError(2003, '请求参数格式不正确：versionId')
  const hit = all().find((v) => v.versionId === versionId)
  if (hit) return hit
  for (const dataType of ['SALES', 'INVENTORY'] as const) {
    const d = drafts[dataType]
    if (d && d.versionId === versionId) return draftView(dataType, d)
  }
  throw mockError(3960, '没有这个规则版本', 404)
}

const asDownstream = (): void => {
  resetUploadRuleMock()
  writeMockSession({ loggedIn: true, portal: 'downstream' })
}

const NEW_EXCLUDE: UploadRuleConditionInput = { mode: 'EXCLUDE', dim: 'CATEGORY', op: 'IN', values: ['HOT_ROLLED_COIL'], labels: ['热轧板卷'] }
const inputsOf = (conditions: UploadRuleCondition[]): UploadRuleConditionInput[] => conditions.map(({ text: _text, ...rest }) => rest)

/** 摆出“销售规则有一份改过的草稿”的局面；trialed 为真时已经试算过 */
const withDraft = (trialed: boolean) => (): void => {
  asDownstream()
  putDraft('SALES', normalize('SALES', [...inputsOf(currentOf('SALES')), NEW_EXCLUDE]))
  drafts.SALES!.trialed = trialed
}

/** 摆出“销售规则有一个明天生效的版本”的局面 */
const withPending = (): void => {
  withDraft(true)()
  saveDraft('SALES', 'NEXT_DAY')
}

function saveDraft(dataType: UploadRuleDataType, timing: 'NOW' | 'NEXT_DAY' | 'AT', effectiveAt?: string, note?: string): UploadRuleVersion {
  requireNoPending(dataType)
  const d = drafts[dataType]
  if (!d) throw mockError(3961, '没有草稿，先修改规则', 404)
  if (!d.trialed) throw mockError(3964, '保存前要先试算；规则改过以后要重新试算', 409)
  const current = effectiveOf(dataType)
  const diff = diffOf(currentOf(dataType), d.conditions)
  if (current && !diff.added.length && !diff.removed.length) throw mockError(3968, '规则没有修改，无需保存')
  if (timing === 'AT' && (!effectiveAt || effectiveAt <= now())) throw mockError(3967, '生效时间要晚于现在，最晚一年以后')
  const at = timing === 'NOW' ? now() : timing === 'NEXT_DAY' ? `${addDays(today(), 1)}T00:00:00+08:00` : (effectiveAt as string)
  const no = Math.max(0, ...ofType(dataType).map((v) => v.versionNo ?? 0)) + 1
  const changes = [
    ...diff.added.map((c) => `新增${c.mode === 'INCLUDE' ? '只上传' : '排除'}“${describe(c)}”`),
    ...diff.removed.map((c) => `移除${c.mode === 'INCLUDE' ? '只上传' : '排除'}“${describe(c)}”`),
  ].join('；')
  const created: UploadRuleVersion = {
    versionId: d.versionId,
    dataType,
    versionNo: no,
    status: timing === 'NOW' ? 'ACTIVE' : 'PENDING',
    conditions: d.conditions,
    text: describeAll(d.conditions),
    trialed: true,
    changeSummary: d.rollbackOfVersionNo !== undefined ? `回滚到 v${d.rollbackOfVersionNo}：${changes}` : current ? changes : `首次设置：${describeAll(d.conditions)}`,
    effectiveAt: at,
    editedByName: me(),
    editedByRole: 'DN_ADMIN',
    editedAt: now(),
    cancellable: timing !== 'NOW',
    canRollback: false,
  }
  if (d.rollbackOfVersionNo !== undefined) created.rollbackOfVersionNo = d.rollbackOfVersionNo
  if (note && note.trim()) created.changeNote = note.trim()
  if (timing === 'NOW' && current) {
    current.status = 'RETIRED'
    current.canRollback = true
  }
  all().push(created)
  delete drafts[dataType]
  return created
}

export function uploadRuleMocks(mocks: MockRegistry<OperationTypes>): void {
  mocks.define('getDownstreamUploadRule', {
    handler({ params }) {
      requireDownstream()
      const d = drafts[params.dataType]
      const diff = d ? diffOf(currentOf(params.dataType), d.conditions) : { added: [], removed: [] }
      const view: OperationTypes['getDownstreamUploadRule']['data'] = { dataType: params.dataType, draftAdded: diff.added, draftRemoved: diff.removed }
      const effective = effectiveOf(params.dataType)
      const pending = pendingOf(params.dataType)
      if (effective) view.effective = effective
      if (pending) view.pending = pending
      if (d) view.draft = draftView(params.dataType, d)
      return view
    },
    examples: [
      { name: '销售规则：只有现在执行的版本', params: { dataType: 'SALES' }, before: asDownstream },
      { name: '库存规则', params: { dataType: 'INVENTORY' }, before: asDownstream },
      { name: '有一份改过的草稿', params: { dataType: 'SALES' }, before: withDraft(false) },
      { name: '有一个待生效的版本', params: { dataType: 'SALES' }, before: withPending },
      { name: '没有登录', params: { dataType: 'SALES' }, before: () => writeMockSession({ loggedIn: false }), error: 1101 },
      { name: '上游厂家端的人拿不到', params: { dataType: 'SALES' }, before: () => writeMockSession({ loggedIn: true, portal: 'upstream' }), error: 1102 },
    ],
  })

  mocks.define('listDownstreamUploadRuleDimensions', {
    handler({ params }) {
      requireDownstream()
      return {
        dataType: params.dataType,
        nonSteelOnly: false,
        maxConditions: MAX_CONDITIONS,
        maxValues: MAX_VALUES,
        maxValueLength: MAX_VALUE_LENGTH,
        items: dimsOf(params.dataType).map((def) => {
          const item: UploadRuleDimension = {
            dim: def.dim,
            apiName: def.apiName,
            label: def.label,
            kind: def.kind,
            modes: modesOf(def),
            ops: def.ops,
            erpOnlyInDailySummary: params.dataType === 'SALES' && (def.dim === 'LINE_WEIGHT' || def.dim === 'LINE_QUANTITY'),
            checked: def.checked === true,
          }
          if (def.unit) item.unit = def.unit
          if (def.template) item.template = def.template
          if (def.options) item.options = def.options
          return item
        }),
      }
    },
    examples: [
      { name: '销售规则能用的条件', params: { dataType: 'SALES' }, before: asDownstream },
      { name: '库存规则没有流向地、客户类型、单笔吨位和数量', params: { dataType: 'INVENTORY' }, before: asDownstream },
    ],
  })

  mocks.define('putDownstreamUploadRuleDraft', {
    handler({ body }) {
      requireDownstream()
      return putDraft(body.dataType, normalize(body.dataType, body.conditions))
    },
    examples: [
      { name: '加一个排除条件', body: { dataType: 'SALES', conditions: [...inputsOf([C.cat(), C.wh()]), NEW_EXCLUDE] }, before: asDownstream },
      { name: '全量上传（没有条件）', body: { dataType: 'INVENTORY', conditions: [] }, before: asDownstream },
      { name: '板材的厚度范围', body: { dataType: 'SALES', conditions: [{ mode: 'INCLUDE', dim: 'THICKNESS', op: 'BETWEEN', values: ['2', '6'] }] }, before: asDownstream },
      { name: '库存规则不能用单笔吨位', body: { dataType: 'INVENTORY', conditions: [{ mode: 'EXCLUDE', dim: 'LINE_WEIGHT', op: 'GT', values: ['500'] }] }, before: asDownstream, error: 3969 },
      { name: '业务日期起点不能做排除条件', body: { dataType: 'SALES', conditions: [{ mode: 'EXCLUDE', dim: 'BIZ_DATE_FROM', op: 'GTE', values: ['2026-01-01'] }] }, before: asDownstream, error: 3969 },
      { name: '有待生效的版本时不能改', body: { dataType: 'SALES', conditions: [] }, before: withPending, error: 3965 },
    ],
  })

  mocks.define('trialDownstreamUploadRuleDraft', {
    handler({ body }) {
      requireDownstream()
      requireNoPending(body.dataType)
      const d = drafts[body.dataType]
      if (!d) throw mockError(3961, '没有草稿，先修改规则', 404)
      d.trialed = true
      return trialOf(body.dataType, d)
    },
    examples: [
      { name: '销售规则：算得出来的样子', body: { dataType: 'SALES' }, before: withDraft(false) },
      {
        name: '库存规则：现在算不了（后端现在真实的样子）',
        body: { dataType: 'INVENTORY' },
        before: () => {
          asDownstream()
          putDraft('INVENTORY', [])
        },
      },
      { name: '没有草稿', body: { dataType: 'SALES' }, before: asDownstream, error: 3961 },
    ],
  })

  mocks.define('saveDownstreamUploadRuleDraft', {
    handler({ body }) {
      requireDownstream()
      return saveDraft(body.dataType, body.timing, body.effectiveAt, body.note)
    },
    examples: [
      { name: '立即生效', body: { dataType: 'SALES', timing: 'NOW', note: '热轧板卷改由分公司上传' }, before: withDraft(true) },
      { name: '明天零点生效', body: { dataType: 'SALES', timing: 'NEXT_DAY' }, before: withDraft(true) },
      { name: '指定时刻生效', body: { dataType: 'SALES', timing: 'AT', effectiveAt: '2026-12-01T00:00:00+08:00' }, before: withDraft(true) },
      { name: '还没有试算', body: { dataType: 'SALES', timing: 'NOW' }, before: withDraft(false), error: 3964 },
      { name: '生效时间不晚于现在', body: { dataType: 'SALES', timing: 'AT', effectiveAt: '2026-11-01T00:00:00+08:00' }, before: withDraft(true), error: 3967 },
      { name: '没有草稿', body: { dataType: 'SALES', timing: 'NOW' }, before: asDownstream, error: 3961 },
    ],
  })

  mocks.define('listDownstreamUploadRuleVersions', {
    handler({ params }) {
      requireDownstream()
      const size = params.pageSize ?? 20
      if (!Number.isInteger(size) || size < 1 || size > 100) throw mockError(2003, '请求参数格式不正确：pageSize')
      const from = params.cursor === undefined ? 0 : Number(params.cursor)
      if (!Number.isInteger(from) || from < 0) throw mockError(2003, '分页游标无效')
      const rows = ofType(params.dataType).sort((a, b) => (b.versionNo ?? 0) - (a.versionNo ?? 0))
      const page: OperationTypes['listDownstreamUploadRuleVersions']['data'] = { items: rows.slice(from, from + size) }
      if (from + size < rows.length) page.nextCursor = String(from + size)
      return page
    },
    examples: [
      { name: '销售规则的版本历史', params: { dataType: 'SALES' }, before: asDownstream },
      { name: '一页两个', params: { dataType: 'SALES', pageSize: 2 }, before: asDownstream },
      { name: '第二页', params: { dataType: 'SALES', pageSize: 2, cursor: '2' }, before: asDownstream },
      { name: '一页的大小超出范围', params: { dataType: 'SALES', pageSize: 500 }, before: asDownstream, error: 2003 },
    ],
  })

  mocks.define('getDownstreamUploadRuleVersion', {
    handler({ params }) {
      requireDownstream()
      return findVersion(params.versionId)
    },
    examples: [
      { name: '一个历史版本', params: { versionId: '7650000000000000104' }, before: asDownstream },
      { name: '没有这个版本', params: { versionId: '7659999999999999999' }, before: asDownstream, error: 3960 },
      { name: '标识的格式不对', params: { versionId: 'abc' }, before: asDownstream, error: 2003 },
    ],
  })

  mocks.define('cancelDownstreamUploadRuleVersion', {
    handler({ params }) {
      requireDownstream()
      const hit = findVersion(params.versionId)
      if (hit.status !== 'PENDING') throw mockError(3962, '这个规则版本当前的状态不允许这个操作', 409)
      versions = all().filter((v) => v !== hit)
      const d: Draft = { versionId: hit.versionId, conditions: hit.conditions, trialed: true, editedAt: now() }
      if (hit.rollbackOfVersionNo !== undefined) d.rollbackOfVersionNo = hit.rollbackOfVersionNo
      drafts[hit.dataType] = d
      return draftView(hit.dataType, d)
    },
    examples: [
      { name: '取消待生效的版本，变回草稿', params: { versionId: '7650000000000001001' }, before: withPending },
      { name: '生效中的不能取消', params: { versionId: '7650000000000000106' }, before: asDownstream, error: 3962 },
      { name: '没有这个版本', params: { versionId: '7659999999999999999' }, before: asDownstream, error: 3960 },
    ],
  })

  mocks.define('rollbackDownstreamUploadRuleVersion', {
    handler({ params }) {
      requireDownstream()
      const hit = findVersion(params.versionId)
      if (hit.status !== 'RETIRED') throw mockError(3962, '这个规则版本当前的状态不允许这个操作', 409)
      return putDraft(hit.dataType, hit.conditions, hit.versionNo)
    },
    examples: [
      { name: '回滚到 v4，生成草稿', params: { versionId: '7650000000000000104' }, before: asDownstream },
      { name: '生效中的不能回滚', params: { versionId: '7650000000000000106' }, before: asDownstream, error: 3962 },
      { name: '有待生效的版本时不能回滚', params: { versionId: '7650000000000000104' }, before: withPending, error: 3965 },
    ],
  })
}
