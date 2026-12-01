/* “全品类主数据工作台”页面上把接口的值写成页面文字的地方：深度、计量、模板的维度和披露层级路径、
 * 兼容性规则、变更日志，以及现在没有接口的数据位和操作的说明。 */
import type {
  Category,
  CategoryCompatHandling,
  CategoryCompatVerdict,
  CategoryDim2Type,
  CategoryKgBasis,
  CategoryMeasureType,
  CategoryTemplateDim,
  DimensionBandKind,
  DimensionRollupLevel,
} from '@/api/sdp-biz-api'
import { fmt } from '@/utils/format'

/** 没有接口的数、接口给 null 的数在页面上的写法，不写成 0 */
export const NO_DATA = '—'

export interface Level {
  k: string
  t: string
}

/** 标准化深度的五级（PRD 02 的 US-O10；叫法照原型） */
export const LEVELS: Level[] = [
  { k: 'L1', t: '大类' },
  { k: 'L2', t: '品名' },
  { k: 'L3', t: '材质' },
  { k: 'L4', t: '规格段' },
  { k: 'L5', t: '单规格' },
]

/** 模板第二维度的段从这个深度起对上游披露（MD-23） */
export const OPEN_DEPTH = 4

export function levelName(depth: number | null | undefined): string {
  return depth !== null && depth !== undefined && LEVELS[depth - 1] ? LEVELS[depth - 1].t : NO_DATA
}

export const MEASURE_NAMES: Record<CategoryMeasureType, string> = { tonnage: '吨位', quantity: '数量' }

export const VALUE_KIND_NAMES: Record<CategoryTemplateDim['valueKind'], string> = { discrete: '离散', continuous: '连续' }

export const DIM2_NAMES: Record<CategoryDim2Type, string> = { kg: '公斤', neg_tolerance: '负差' }

export const KG_BASIS_NAMES: Record<CategoryKgBasis, string> = { per_meter: '每米', per_piece: '单支' }

/** 型材第二维度对应的下游必填字段 */
export const DIM2_FIELDS: Record<CategoryDim2Type, string> = { kg: 'unitWeightKg', neg_tolerance: 'negTolerancePct' }

export const BAND_KIND_NAMES: Record<DimensionBandKind, string> = { cut: '连续分段', group: '规格归组', ratio: '连续分段' }

export const VERDICT_NAMES: Record<CategoryCompatVerdict, string> = { legal: '合法组合', illegal: '不合法组合' }

export const HANDLING_TEXT: Record<CategoryCompatHandling, string> = {
  none: NO_DATA,
  fail_row: '该行校验失败，进入失败明细，提示企业核对品名或材质',
  to_mapping_queue: '规格解析结果置空，进入待映射队列',
}

/** 一个维度的分段在页面上叫什么：第一维度是“规格段”“厚度段”，型材的第二维度是“公斤段”或“负差段” */
export function bandDimName(def: { seq: number; name: string }, dim2Type: CategoryDim2Type | null): string {
  if (def.seq === 1) return `${def.name}段`
  return dim2Type ? `${DIM2_NAMES[dim2Type]}段` : def.name
}

/** 可能还没有的数：有就写成千分位，没有写“—” */
export function countText(n: number | null | undefined): string {
  return n === null || n === undefined ? NO_DATA : fmt(n)
}

/** 百分数（接口给的是 0 到 100），一位小数 */
export function percentText(n: number | null | undefined): string {
  return n === null || n === undefined ? NO_DATA : `${n.toFixed(1)}%`
}

/** 指标卡的数值：没有数时给空串，指标卡显示“—”而不是屏蔽格 */
export function cardValue(n: number | null | undefined): number | string {
  return n === null || n === undefined ? '' : n
}

/** 披露层级路径：最细到最粗，同一级里并列的几条走法写在【】里（PV-113） */
export function rollupText(rollup: DimensionRollupLevel[]): string {
  const levels = new Map<number, DimensionRollupLevel[]>()
  for (const r of rollup) levels.set(r.levelNo, [...(levels.get(r.levelNo) ?? []), r])
  return [...levels.keys()]
    .sort((a, b) => a - b)
    .map((no) => {
      const branches = (levels.get(no) as DimensionRollupLevel[]).slice().sort((a, b) => a.branchNo - b.branchNo)
      return branches.length > 1 ? `【${branches.map((b) => b.label).join('、')}】` : branches[0].label
    })
    .join(' → ')
}

/** 披露层级路径里有没有并存的层级 */
export function rollupHasBranch(rollup: DimensionRollupLevel[]): boolean {
  return new Set(rollup.map((r) => r.levelNo)).size < rollup.length
}

/** 披露层级路径下面的一句话：只有一个维度的模板没有别的路径；两个维度都按实际取值披露的模板不分段。别的模板没有这句话 */
export function rollupNote(dims: CategoryTemplateDim[], defs: { discloseMode: string }[]): string {
  if (dims.length === 1) return '单维度模板，只有这一条路径'
  if (dims.length === 2 && defs.length > 0 && defs.every((d) => d.discloseMode === 'actual')) {
    const [a, b] = dims.slice().sort((x, y) => x.seq - y.seq)
    return `不分段：厂家直接看${a.valueKind === 'discrete' ? '单一' : '实际'}${a.name} × 实际${b.name}，没有${a.name}段、${b.name}段一层`
  }
  return ''
}

/** 模板维度那一行灰字：取值类型 · 单位 · 接口字段 · 说明 · 必填 */
export function dimMetaText(d: CategoryTemplateDim): { before: string; field: string; after: string } {
  return {
    before: ` · ${VALUE_KIND_NAMES[d.valueKind]}${d.unit ? ` · ${d.unit}` : ''} · `,
    field: d.apiField,
    after: `${d.note ? ` · ${d.note}` : ''} · ${d.required ? '必填' : '选填'}`,
  }
}

/** 可换算的上传单位写成一句话 */
export function conversionText(list: { uploadUnit: string; factor: number }[]): string {
  return list.length ? list.map((c) => `“${c.uploadUnit}”按 1:${c.factor} 换算`).join('，') : '未维护换算关系，其他单位拒收'
}

/** 公斤段各段的每米公斤数：段的上下界是“实际重量 ÷ 理论重量”的比值，乘上理论重量就是公斤数。段没有带上下界时给空的 */
export function kgRangeText(bands: { lower: number | null; upper: number | null }[], kgPerMeter: number): string[] {
  if (!bands.length || bands.some((b) => b.lower === null && b.upper === null)) return []
  const kg = (ratio: number): string => (ratio * kgPerMeter).toFixed(2)
  return bands.map((b) => (b.upper === null ? `${kg(b.lower as number)} 以上` : b.lower === null ? `${kg(b.upper)} 以下` : `${kg(b.lower)}–${kg(b.upper)}`))
}

/** 大类的计量单位：钢材写“吨”，非钢材写“数量” */
export function categoryUnit(c: Pick<Category, 'measureType'>): string {
  return c.measureType === 'tonnage' ? '吨' : '数量'
}

const TIME_FORMAT = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
})

/** 接口里带时区的时间写成“2026-11-23 15:40”，一律按北京时间 */
export function timeText(iso: string): string {
  const t = new Date(iso)
  if (Number.isNaN(t.getTime())) return iso
  const p = Object.fromEntries(TIME_FORMAT.formatToParts(t).map((x) => [x.type, x.value]))
  return `${p.year}-${p.month}-${p.day} ${p.hour}:${p.minute}`
}

/** 一般的变更，生效日期不早于提交后第几日（原型的口径；接口出来以后以后端的校验为准） */
export const EFFECT_LEAD_DAYS = 7

/** 大类变更要留出的提前通知期（原型标的是“示例”；接口出来以后以后端的校验为准） */
export const CATEGORY_CHANGE_LEAD_DAYS = 30

/** 今天（北京时间）往后第几日，写成 YYYY-MM-DD */
export function dateAfter(days: number, now: Date = new Date()): string {
  const beijing = new Date(now.getTime() + 8 * 3600_000 + days * 86_400_000)
  return beijing.toISOString().slice(0, 10)
}

/** 日期选择器里早于最早生效日期的不给选 */
export function beforeDate(min: string): (d: Date) => boolean {
  return (d) => d < new Date(`${min}T00:00:00`)
}

/** 现在没有接口的数据位和操作各等哪个任务。页面上显示“—”、空表或不可点的地方都从这里取说明 */
export const WAITING = {
  dict: '字典版本号、发布和导出字典还没有接口，等“主数据变更流程”（T-M1-05）和“字典接口与缓存”（T-M1-06）',
  stats:
    '指标卡里显示“—”的数现在没有接口：全品类的映射率、待映射积压、“其他品名”占比等映射做出来以后才有（“标准化与映射”，T-M2-09）；上线门槛还没有定参数；别名总数、规格段方案套数没有汇总的接口。',
  overview:
    '映射率、待映射积压、“其他品名”占比等映射做出来以后才有（“标准化与映射”，T-M2-09）；上线门槛还没有定参数。这几列现在没有接口的写“—”。',
  templateVersion: '模板的版本和生效日期还没有接口（等“主数据变更流程”，T-M1-05），写“—”。',
  bandHistory: '上一版本、已失效版本保留几个还没有接口，写“—”。',
  template: '模板的名称、维度定义、披露层级路径的修改还没有接口：主数据变更流程的 28 种操作里没有改模板定义的。“归属的大类”的增减可以提交（是把这些大类的品名改归到这个模板）。',
  depth: '受影响的企业数、要回补的数据量和前置条件的检查还没有接口，等“主数据变更流程”（T-M1-05）的影响评估。',
  split: '归口项里出现最多的原始品名还没有接口，等“标准化与映射”（T-M2-09）；拆分的提交等“主数据变更流程”（T-M1-05）。',
  categoryStats: '以它为资格大类的厂家、申报经营它的下游企业、在用的导出文件、定时任务现在没有接口，写“—”。',
  categoryOps: '拆分、合并、新增大类现在提交不了：接口新建大类要给大类编码、目标深度、是否受理，合并还要说明原来的大类怎么处理，原型的表单里没有这几项，等产品确认表单以后再接。“品名调到另一个大类”可以评估和提交。',
  notifyAll: '“全部厂家公告”现在没有接口：变更生效前只通知受影响的厂家和下游企业。',
  scope: '不受理的范围、范围外拒收的行数和企业数现在没有接口：品类树只给出每个大类在不在受理范围内。',
  productAlias: '品名的别名还没有接口：主数据变更流程的操作里没有登记品名别名的，这一栏现在填不了。',
  alias: '别名的增加和去掉要走变更流程，还没有接口，等“主数据变更流程”（T-M1-05）',
  attrs: '规格属性模板（属性、单位、取值范围、文本解析）还没有接口，也还没有任务认领，见 T-M1-13 的汇报。',
  scheme: '评审状态还没有接口，写“—”。',
  formula: '常用计量单位和理论重量换算规则的文字还没有接口，写“—”；型材的理论重量表在接口里有，列在下面。',
  rules: '分品类质量规则集还没有接口，等“数据校验与隔离”（T-M2-10）。',
  logColumns: '字典版本一列等“主数据变更流程”（T-M1-05）；这里只有已经生效的变更，草稿和待复核的在“草稿与待复核的变更”里。',
  paths: '可以改选的其他合法路径还没有接口，等“主数据变更流程”（T-M1-05）；现在只列出在用的这一条。',
  avail: '可得率还没有接口，等“主数据变更流程”（T-M1-05）的影响评估',
  owner: '可以关联的购买主体（已取得厂家资格的）还没有可供选择的接口，等“主数据变更流程”（T-M1-05）；现在只显示已经关联的。',
  valueStats: '上传过某个数值的企业数、占比、纳入门槛现在没有接口，写“—”；够不够纳入由后端在影响评估时判断。',
  valueVersion: '取值表的版本号和生效日期现在没有接口，写“—”。',
  candidateTips: '候选取值的企业数、占该维度量的比例和建议现在没有接口（要等上传数据的统计，“标准化与映射”T-M2-09），写“—”。',
  openEdit: '各品名各维度开放到实际取值还是只到段（MD-28）现在只有只读的接口：主数据变更流程的操作里没有改它的，“配置”现在提交不了。',
  openCombo: '按实际取值设条件时可以组合到多细的地区和时间（PV-112）现在没有接口，写“—”。',
  tolerance: '外径匹配容差是平台参数（ingest.outerDiameterToleranceMm），不在主数据变更流程的操作里，这里只显示现在生效的值，调整的入口还没有接口。',
  normQueue: '待归一的规格写法还没有接口：没有自动对上的写法、涉及的企业数等“标准化与映射”（T-M2-09）给出队列以后才有；“新增为标准规格”“确认按哪一种处理”“登记为某个公称口径的外径写法”“纳入取值表”“忽略”这几个处理的入口跟着队列一起做。',
  queue: '待映射队列现在没有接口：企业上传的原文、出现企业数、影响行数、系统推荐的标准值和置信度，以及“确认”“改选”“批量确认”，都等“标准化与映射”（T-M2-09）。',
} as const
