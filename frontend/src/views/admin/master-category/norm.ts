/* 规格归一和归一回补批次页面上要算的东西（纯函数）：公称口径与外径对照表按公称口径归拢、方矩管的规格和合并组排成表、
 * “试一试”的例子、回补周期的文字、对照表和合并组的修改拼成变更单的操作。文字照原型。 */
import type {
  DimensionDnEntry,
  DimensionMergeGroup,
  DimensionNormRules,
  DimensionSpecNorm,
  DimensionTrial,
  MasterChangeOp,
  NormBackfillBatchStatus,
  NormBackfillFrequency,
} from '@/api/sdp-biz-api'

/* ---- 试一试 ---- */

/** 各种归一方式的例子（原型 M.flatRule 的 eg） */
export const TRY_EXAMPLES: Partial<Record<DimensionSpecNorm, string[]>> = {
  numeric: ['2.0*1250*C', '5.75*1500*C'],
  square_tube: ['50*100*2.75', '100*50*2.75', '60*60*2.75'],
  nominal_dn: ['DN50*3.5', '60.3*3.5', '2寸*3.5'],
  outer_diameter: ['Φ108*4.5'],
}

export interface TrialView {
  /** 没有自动归一的原因；归一成了是空串 */
  fail: string
  /** 入库了，但有一项不在清单或取值表内 */
  warn: boolean
  d1Name: string
  d1: string
  d2Name: string
  d2: string
  extra: string
  steps: string[]
}

export function trialView(t: DimensionTrial): TrialView {
  const [a, b] = t.dims
  return {
    fail: t.pending ? (t.pendingReason ?? '没有归一成，进入待归一队列') : '',
    warn: !t.pending && t.dims.some((d) => d.kind !== 'matched'),
    d1Name: a?.dimName ?? '',
    d1: a?.label ?? '',
    d2Name: b?.dimName ?? '',
    d2: b?.label ?? '',
    extra: t.extra ?? '',
    steps: t.steps,
  }
}

/* ---- 公称口径与外径对照表 ---- */

export interface DnRow {
  dn: string
  /** 标准外径；对照表里没有给时是 null */
  std: number | null
  /** 企业常报的外径写法 */
  ods: { mapId: string; text: string; value: number | null }[]
  /** 英制、俗称 */
  names: { mapId: string; text: string }[]
}

/** 对照表按公称口径归拢，先后照接口给的 */
export function dnRows(entries: DimensionDnEntry[]): DnRow[] {
  const rows = new Map<string, DnRow>()
  for (const e of entries) {
    let row = rows.get(e.dnCode)
    if (!row) rows.set(e.dnCode, (row = { dn: e.dnCode, std: null, ods: [], names: [] }))
    if (e.kind === 'std_od') row.std = e.numValue
    else if (e.kind === 'od') row.ods.push({ mapId: e.mapId, text: e.text, value: e.numValue })
    else row.names.push({ mapId: e.mapId, text: e.text })
  }
  return [...rows.values()]
}

/** 归一示例：有企业常报的外径写法就用第一个，没有就用标准外径 */
export function dnExample(row: DnRow): string {
  const od = row.ods[0]?.text ?? (row.std === null ? '' : String(row.std))
  return od ? `${od}*3.5 → ${row.dn} × 3.5` : ''
}

/** 新加一个外径写法行不行：不能重复，也不能和别的公称口径的外径太近（两倍容差以内会同时对上两个）。行就返回空串 */
export function dnOdProblem(value: number, dn: string, current: number[], rows: DnRow[], tolerance: number): string {
  if (current.includes(value)) return `${value} 已在列表里`
  for (const row of rows) {
    if (row.dn === dn) continue
    for (const o of [row.std, ...row.ods.map((x) => x.value)]) {
      if (o !== null && Math.abs(o - value) <= 2 * tolerance + 1e-9) return `${value} 与 ${row.dn} 的外径 ${o} 太近，容差内会同时对上两个公称口径，不能加入`
    }
  }
  return ''
}

export interface DnDraft {
  ods: string[]
  names: string[]
}

const added = (now: string[], was: string[]): string[] => now.filter((v) => !was.includes(v))

/** 对照表一行改了什么（照原型 submitDn 的文字） */
export function dnDiff(row: DnRow, draft: DnDraft): string[] {
  const ods = row.ods.map((o) => o.text)
  const names = row.names.map((n) => n.text)
  const parts: string[] = []
  if (added(draft.ods, ods).length) parts.push(`外径写法新增 ${added(draft.ods, ods).join('、')}`)
  if (added(ods, draft.ods).length) parts.push(`外径写法去掉 ${added(ods, draft.ods).join('、')}`)
  if (added(draft.names, names).length) parts.push(`英制、俗称新增 ${added(draft.names, names).join('、')}`)
  if (added(names, draft.names).length) parts.push(`英制、俗称去掉 ${added(names, draft.names).join('、')}`)
  return parts
}

/** 对照表一行的修改拼成操作：新增的各一条“对照表新增写法”，去掉的各一条“对照表去掉一行” */
export function dnOps(row: DnRow, draft: DnDraft): MasterChangeOp[] {
  const ods = row.ods.map((o) => o.text)
  const names = row.names.map((n) => n.text)
  return [
    ...added(draft.ods, ods).map((text): MasterChangeOp => ({ kind: 'dn_entry_add', body: { dnCode: row.dn, kind: 'od', text } })),
    ...added(draft.names, names).map((text): MasterChangeOp => ({ kind: 'dn_entry_add', body: { dnCode: row.dn, kind: 'inch', text } })),
    ...row.ods.filter((o) => !draft.ods.includes(o.text)).map((o): MasterChangeOp => ({ kind: 'dn_entry_remove', body: { mapId: o.mapId } })),
    ...row.names.filter((n) => !draft.names.includes(n.text)).map((n): MasterChangeOp => ({ kind: 'dn_entry_remove', body: { mapId: n.mapId } })),
  ]
}

/* ---- 方矩管：标准规格和规格合并组 ---- */

export const SQUARE: DimensionSpecNorm = 'square_tube'

export interface SqRow {
  /** 厂家端显示为 */
  name: string
  members: string[]
  /** 合并组的标识；单独规格是空串 */
  groupId: string
  /** 在哪些品名里有 */
  products: string[]
}

/** 另一种边长写法：50*100 → 100*50；方管（两边一样）没有另一种写法 */
export function flipped(spec: string): string {
  const [a, b] = spec.split('*')
  return a !== undefined && b !== undefined && a !== b ? `${b}*${a}` : ''
}

/** 边长的先后：先按两条边加起来的长度，一样长的小边短的在前（原型 M.sqCmp）：40*80、60*60、50*100、80*80、60*120 */
export function sqCompare(a: string, b: string): number {
  const [a1 = 0, a2 = 0] = a.split('*').map(Number)
  const [b1 = 0, b2 = 0] = b.split('*').map(Number)
  return a1 + a2 - b1 - b2 || a1 - b1
}

/** 各品名的标准规格并在一起，按边长排 */
export function sqBase(specsByProduct: { name: string; specs: string[] }[]): string[] {
  return [...new Set(specsByProduct.flatMap((p) => p.specs))].sort(sqCompare)
}

/** 规格和合并组排成表：一个合并组一行，不在组里的规格各一行，先后照规格的先后 */
export function sqRows(base: string[], groups: DimensionMergeGroup[], specsByProduct: { name: string; specs: string[] }[]): SqRow[] {
  const out: SqRow[] = []
  const seen = new Set<string>()
  for (const spec of base) {
    const group = groups.find((g) => g.members.includes(spec))
    const members = group ? group.members : [spec]
    const name = group ? group.name : spec
    if (seen.has(name)) continue
    seen.add(name)
    out.push({ name, members, groupId: group?.groupId ?? '', products: specsByProduct.filter((p) => members.some((m) => p.specs.includes(m))).map((p) => p.name) })
  }
  return out
}

/** 按边长归一的合并组 */
export const squareGroups = (rules: DimensionNormRules | null): DimensionMergeGroup[] => (rules ? rules.mergeGroups.filter((g) => g.family === SQUARE) : [])

/** 两条边拼成标准规格：小边在前 */
export function sqName(a: number | null | undefined, b: number | null | undefined): string {
  return `${Math.min(a ?? 0, b ?? 0)}*${Math.max(a ?? 0, b ?? 0)}`
}

/* ---- 归一回补批次 ---- */

/** 回补生效周期的文字（原型 BF_CYCLE）：周期怎么叫、生效日取哪一天 */
export const FREQUENCY_TEXT: Record<NormBackfillFrequency, { text: string; dayText: string }> = {
  ten_day: { text: '每旬 1 次', dayText: '每旬首日（1 日、11 日、21 日）' },
  monthly: { text: '每自然月 1 次', dayText: '每月 1 日' },
  quarterly: { text: '每季度 1 次', dayText: '每季度首月 1 日' },
}

/** 最小回补批量下面的那句话 */
export function minBatchNote(minBatch: number, k: number): string {
  return `${minBatch === k ? `等于格子阈值 k（${k}），不得小于 k` : `不得小于 k（${k}）`}；按格子数企业，并要满足优势度门槛`
}

/** 历次批次的结果标签。原型只有“已发布”“整批未发布”两种；正在执行的批次原型没有画，写“执行中” */
export function batchTag(status: NormBackfillBatchStatus): { text: string; type: 'success' | 'danger' | 'info' } {
  if (status === 'published') return { text: '已发布', type: 'success' }
  if (status === 'check_failed') return { text: '整批未发布', type: 'danger' }
  return { text: status === 'running' ? '执行中' : '待执行', type: 'info' }
}
