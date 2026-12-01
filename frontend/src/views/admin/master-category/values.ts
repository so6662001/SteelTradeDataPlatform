/* 标准取值表（MD-27）在本页上的纯函数：取值表的行、候选取值、取值表编辑器的表单、修改清单和变更单的操作。
 * 接口里有的：每个品名每个维度的标准取值（含候选和已停用的）、等价写法、现行的分段。
 * 接口里没有的：上传过某个数值的企业数、占比、纳入门槛、取值表的版本号——页面上写“—”，不编数。 */
import type { DimensionProduct, DimensionProductDim, MasterChangeOp } from '@/api/sdp-biz-api'

export interface ValRow {
  /** 已有的取值的标识；新增的是空串 */
  valueId: string
  /** 显示的写法 */
  code: string
  num: number
  /** 所在的段；不分段的是“不分段”，落不到任何一段是“—” */
  band: string
  /** 等价写法，用顿号连起来 */
  alias: string
  on: boolean
  isNew: boolean
}

export interface ValForm {
  kind: 'val'
  target: string
  productId: string
  productName: string
  dimId: string
  dimName: string
  unit: string
  /** 这个维度不分段 */
  flat: boolean
  rows: ValRow[]
  /** 打开时每个取值已有的等价写法（对全部企业生效的），去掉时要用它的标识 */
  aliasIds: Record<string, { aliasId: string; text: string }[]>
  /** 这个品名这个维度的候选取值 */
  candidates: { valueId: string; code: string; num: number }[]
  /** 现行分段的上下界，新加的数值用它找所在的段 */
  bands: { name: string; lower: number | null; upper: number | null }[]
}

/** 数值的写法（照原型的 fmtVal）：100 以上不带小数，其余两位小数去掉末尾一个 0 */
export function fmtVal(v: number): string {
  return v >= 100 ? String(v) : v.toFixed(2).replace(/0$/, '')
}

export const splitAlias = (text: string): string[] => [...new Set(text.split(/[\s,，、;；]+/).map((x) => x.trim()).filter(Boolean))]

/** 一个数值落在现行分段的哪一段（左闭右开） */
export function bandOf(form: Pick<ValForm, 'flat' | 'bands'>, num: number): string {
  if (form.flat) return '不分段'
  const hit = form.bands.find((b) => (b.lower === null || num >= b.lower) && (b.upper === null || num < b.upper) && (b.lower !== null || b.upper !== null))
  return hit ? hit.name : '—'
}

/** 取值在这里维护的维度（标准取值表） */
export const valueDims = (product: DimensionProduct): DimensionProductDim[] => product.dims.filter((d) => d.def.valueSource === 'value_table')

export function buildValForm(product: DimensionProduct, dim: DimensionProductDim): ValForm {
  const flat = dim.def.discloseMode === 'actual'
  const aliasIds: ValForm['aliasIds'] = {}
  for (const a of dim.aliases) {
    if (a.enterpriseId !== null) continue
    ;(aliasIds[a.valueId] ??= []).push({ aliasId: a.aliasId, text: a.aliasText })
  }
  const rows = dim.values
    .filter((v) => v.status !== 'candidate' && v.numValue !== null)
    .map((v): ValRow => ({
      valueId: v.valueId,
      code: v.displayName,
      num: v.numValue as number,
      band: flat ? '不分段' : (v.bandName ?? '—'),
      alias: (aliasIds[v.valueId] ?? []).map((a) => a.text).join('、'),
      on: v.status === 'enabled',
      isNew: false,
    }))
  return {
    kind: 'val',
    target: `${product.productName} · ${dim.def.name}`,
    productId: product.productId,
    productName: product.productName,
    dimId: dim.def.dimId,
    dimName: dim.def.name,
    unit: dim.def.unit ?? '',
    flat,
    rows,
    aliasIds,
    candidates: dim.values.filter((v) => v.status === 'candidate' && v.numValue !== null).map((v) => ({ valueId: v.valueId, code: v.displayName, num: v.numValue as number })),
    bands: dim.bands.map((b) => ({ name: b.name, lower: b.lower, upper: b.upper })),
  }
}

/** 往表单里加数值（一个、批量粘贴、从候选纳入都走这里）。返回加了几个、已存在几个、认不出几项 */
export function addValues(form: ValForm, raws: (string | number | null | undefined)[]): { added: number; dup: number; bad: number } {
  let added = 0
  let dup = 0
  let bad = 0
  for (const raw of raws) {
    const n = Number(raw)
    if (raw === undefined || raw === null || raw === '' || !(n > 0)) {
      bad++
      continue
    }
    if (form.rows.some((x) => x.num === n)) {
      dup++
      continue
    }
    form.rows.push({ valueId: '', code: fmtVal(n), num: n, band: bandOf(form, n), alias: '', on: true, isNew: true })
    added++
  }
  return { added, dup, bad }
}

export const pasteMessage = (r: { added: number; dup: number; bad: number }): string => `加入 ${r.added} 个${r.dup ? `，已存在 ${r.dup} 个` : ''}${r.bad ? `，无法识别 ${r.bad} 项` : ''}`

/** 把一个写法填进数值最接近的取值的等价写法里（“登记为等价写法”）；没有取值时返回 null */
export function aliasToNearest(form: ValForm, text: string): ValRow | null {
  const n = Number(text)
  const near = form.rows.filter((r) => !r.isNew).sort((a, b) => Math.abs(a.num - n) - Math.abs(b.num - n))[0]
  if (!near) return null
  near.alias = near.alias ? `${near.alias}、${text}` : text
  return near
}

export const valSorted = (form: ValForm): ValRow[] => [...form.rows].sort((a, b) => a.num - b.num)

/** 校验（照原型的 valChecks；企业数门槛接口里没有，由后端在影响评估时判断） */
export function valChecks(form: ValForm): { t: string; ok: boolean; why: string }[] {
  const nums = form.rows.map((r) => r.num)
  const out = form.rows.filter((r) => r.band === '—')
  return [
    { t: '数值不重复', ok: new Set(nums).size === nums.length, why: '' },
    ...(form.flat ? [] : [{ t: '每个取值都落在某一段内', ok: !out.length, why: out.map((r) => r.code).join('、') }]),
  ]
}

const baseRow = (o: ValForm, row: ValRow): ValRow | undefined => (row.valueId ? o.rows.find((x) => x.valueId === row.valueId) : undefined)

/** 本次修改（照原型的 edDiff） */
export function valDiff(f: ValForm, o: ValForm): string[] {
  const a: string[] = []
  const rows = valSorted(f)
  const add = rows.filter((x) => x.isNew).map((x) => x.code)
  const off = rows.filter((x) => baseRow(o, x)?.on === true && !x.on).map((x) => x.code)
  const on = rows.filter((x) => baseRow(o, x)?.on === false && x.on).map((x) => x.code)
  if (add.length) a.push(`${f.productName} · ${f.dimName} 新增取值：${add.join('、')}`)
  if (off.length) a.push(`停用取值：${off.join('、')}`)
  if (on.length) a.push(`重新启用：${on.join('、')}`)
  for (const x of rows) {
    const y = baseRow(o, x)
    if (!y) continue
    const now = splitAlias(x.alias)
    const was = splitAlias(y.alias)
    if (now.join() !== was.join()) a.push(`${x.code} 的等价写法：${now.join('、') || '（清空）'}`)
  }
  return a
}

/** 变更单的操作：新增取值、启用停用、等价写法的登记和去掉 */
export function valOps(f: ValForm, o: ValForm): MasterChangeOp[] {
  const ops: MasterChangeOp[] = []
  const rows = valSorted(f)
  for (const x of rows) if (x.isNew) ops.push({ kind: 'std_value_add', body: { productId: f.productId, dimId: f.dimId, value: String(x.num) } })
  for (const x of rows) {
    const y = baseRow(o, x)
    if (y && y.on !== x.on) ops.push({ kind: 'std_value_status', body: { valueId: x.valueId, enabled: x.on } })
  }
  for (const x of rows) {
    const y = baseRow(o, x)
    if (!y) continue
    const now = splitAlias(x.alias)
    const was = o.aliasIds[x.valueId] ?? []
    for (const text of now) if (!was.some((w) => w.text === text)) ops.push({ kind: 'alias_add', body: { valueId: x.valueId, aliasText: text } })
    for (const w of was) if (!now.includes(w.text)) ops.push({ kind: 'alias_remove', body: { aliasId: w.aliasId } })
  }
  return ops
}

/** 新增的取值上填了等价写法：要等取值生效、有了标识才能登记 */
export function valUnsupported(f: ValForm): string {
  const hit = f.rows.filter((x) => x.isNew && x.alias.trim())
  return hit.length ? `新增的取值（${hit.map((x) => x.code).join('、')}）要等生效以后才能登记等价写法` : ''
}

/** “标准取值表”页签的一行：一个品名的一个维度 */
export interface ValTableRow {
  productId: string
  productName: string
  dimId: string
  dimName: string
  unit: string
  flat: boolean
  /** 这个品名自己单独开放到实际取值的 */
  opened: boolean
  groups: { seg: string; vals: { code: string; on: boolean }[] }[]
  count: number
  candidates: { valueId: string; code: string }[]
}

export function valTableRows(product: DimensionProduct): ValTableRow[] {
  return valueDims(product).map((dim): ValTableRow => {
    const flat = dim.def.discloseMode === 'actual' && dim.def.productId === null
    const vals = dim.values.filter((v) => v.status !== 'candidate')
    const item = (v: (typeof vals)[number]) => ({ code: v.displayName, on: v.status === 'enabled' })
    const banded = dim.bands.length > 0 && dim.def.discloseMode !== 'actual'
    const groups = banded
      ? dim.bands.map((b) => ({ seg: b.name, vals: vals.filter((v) => v.bandName === b.name).map(item) }))
      : [{ seg: '', vals: vals.map(item) }]
    return {
      productId: product.productId,
      productName: product.productName,
      dimId: dim.def.dimId,
      dimName: dim.def.name,
      unit: dim.def.unit ?? '',
      flat,
      opened: dim.def.discloseMode === 'actual' && dim.def.productId !== null,
      groups,
      count: vals.filter((v) => v.status === 'enabled').length,
      candidates: dim.values.filter((v) => v.status === 'candidate').map((v) => ({ valueId: v.valueId, code: v.displayName })),
    }
  })
}

export function removeRow(form: ValForm, row: ValRow): void {
  const at = form.rows.indexOf(row)
  if (at >= 0) form.rows.splice(at, 1)
}
