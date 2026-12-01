/* 主数据变更单（SM-25）在页面上要用的纯函数：状态的叫法、主数据编辑器的表单怎么拼成变更单的操作（MasterChangeOpBody
 * 是 28 种操作摊平的，每种用哪几个字段见 backend/README.md“主数据变更流程”）、草稿的操作怎么填回表单、
 * 修改清单的文字（照原型 docs/prototype/admin/master-category.html 的 edDiff）。这里不发请求，也不碰页面。 */
import { valDiff, valOps, valUnsupported, type ValForm } from './values'
import type {
  Category,
  CategoryDim2Type,
  CategoryKgBasis,
  DimensionBandKind,
  MasterChangeDraftRequest,
  MasterChangeHistoryTreatment,
  MasterChangeOp,
  MasterChangeOpBand,
  MasterChangeStatus,
} from '@/api/sdp-biz-api'
import { bandChanged, bandResult, FIRST_ID, type BandForm } from './bands'
import { DIM2_NAMES, KG_BASIS_NAMES, NO_DATA } from './text'

export type EditorKind = 'tpl' | 'unit' | 'sec' | 'band' | 'val' | 'brand'

export const KIND_NAMES: Record<EditorKind, string> = { tpl: '统计维度模板', unit: '品名归属与计量单位', sec: '型材第二维度', band: '分段字典', val: '标准取值表', brand: '生产厂家与品牌' }

export interface TplForm {
  kind: 'tpl'
  target: string
  code: string
  name: string
  dims: { seq: number; name: string; valueKind: string; unit: string; apiField: string; required: boolean; note: string }[]
  path: string
  branch: boolean
  categoryIds: string[]
}

export interface UnitRow {
  productId: string
  name: string
  unit: string
  convs: { from: string; k: number | null }[]
}

export interface UnitForm {
  kind: 'unit'
  target: string
  categoryId: string
  categoryName: string
  products: string
  steel: boolean
  templateCode: string
  was: string
  units: UnitRow[]
}

export interface SecForm {
  kind: 'sec'
  target: string
  productId: string
  dim: CategoryDim2Type | ''
  basis: CategoryKgBasis
}

export interface BandKindForm {
  kind: 'band'
  target: string
  productId: string
  dimId: string
  bandKind: DimensionBandKind | null
  productName: string
  dimName: string
  second: boolean
  blankLabel: string
  versionNo: number | null
  current: string[]
  /** 这个维度没有可以编辑的分段时是 null */
  bands: BandForm | null
}

export interface BrandForm {
  kind: 'brand'
  target: string
  id: string
  fixed: boolean
  millId: string
  mill: string
  groupName: string
  brand: string
  aliases: string[]
  categoryCodes: string[]
  ownerEnterpriseId: string
  ownerName: string
  basis: string
}

export type EditorForm = TplForm | UnitForm | SecForm | BandKindForm | ValForm | BrandForm

/* ---- 状态 ---- */

export const STATUS_NAMES: Record<MasterChangeStatus, string> = {
  draft: '草稿',
  assessing: '影响评估',
  in_review: '待复核',
  pending_effective: '待生效',
  effective: '已生效',
  rejected: '已驳回',
  withdrawn: '已撤回',
}

/** 状态标签的颜色（照原型：待复核橙色，已驳回和草稿灰色，待生效蓝色，其余绿色；原型没有的两个状态按草稿的灰色） */
export function statusTagType(status: MasterChangeStatus): 'warning' | 'info' | 'primary' | 'success' {
  if (status === 'in_review') return 'warning'
  if (status === 'pending_effective') return 'primary'
  if (status === 'effective') return 'success'
  return 'info'
}

/** “草稿与待复核的变更”里列哪几种状态：还没有生效的全部列出来；已生效的在变更日志里 */
export const OPEN_STATUSES: MasterChangeStatus[] = ['draft', 'assessing', 'in_review', 'pending_effective', 'rejected', 'withdrawn']

/** 历史数据怎么办的标签颜色（照原型：不重算灰色，可以申请重算绿色，其余橙色） */
export function historyTagType(treatment: MasterChangeHistoryTreatment): 'info' | 'success' | 'warning' {
  if (treatment === 'none' || treatment === 'no_recalc') return 'info'
  if (treatment === 'recalc_on_request') return 'success'
  return 'warning'
}

/* ---- 表单拼成操作 ---- */

const convText = (convs: UnitRow['convs'], unit: string): string => (convs.length ? convs.map((c) => `1 ${c.from} = ${c.k} ${unit}`).join('、') : NO_DATA)

const sameList = (a: string[], b: string[]): boolean => a.length === b.length && a.every((x) => b.includes(x))

/** 模板编辑器里接口现在改不了的部分（名称、维度定义）有没有动过 */
export function templateDefinitionChanged(f: TplForm, o: TplForm): boolean {
  return f.name !== o.name || JSON.stringify(f.dims) !== JSON.stringify(o.dims)
}

/** 型材第二维度从已经配置改回“不配置”：接口没有这个操作 */
export function secCleared(f: SecForm, o: SecForm): boolean {
  return f.dim === '' && o.dim !== ''
}

/** 分段点编辑器的内容拼成“分段字典发布新版本”要的各段，按显示的顺序 */
export function bandDrafts(form: BandForm, base: BandForm): MasterChangeOpBand[] {
  if (form.mode === 'group') return form.groups.map((g) => ({ name: g.name.trim(), members: [...g.members] }))
  const result = bandResult(form, base)
  const lows = [form.first, ...form.cuts.map((c) => c.v)]
  const asc = lows.map((v, i): MasterChangeOpBand => {
    const name = result.segs[i].label
    return v === null ? { name } : { name, lower: Number((v / form.scale).toFixed(6)) }
  })
  return form.desc ? asc.reverse() : asc
}

export interface OpsContext {
  categories: Category[]
  /** 归不到别的模板的大类用的模板（“其他品类”）；品类树里找不到时是空串 */
  otherTemplateCode: string
}

const productsOf = (c: Category) => c.products.filter((p) => !p.longTail)

/** 表单和打开时的内容比，拼出变更单的操作。接口表达不了的改动不在这里出操作（见 unsupported） */
export function editorOps(f: EditorForm, o: EditorForm, ctx: OpsContext): MasterChangeOp[] {
  if (f.kind === 'tpl' && o.kind === 'tpl') {
    const added = f.categoryIds.filter((id) => !o.categoryIds.includes(id))
    const removed = o.categoryIds.filter((id) => !f.categoryIds.includes(id))
    const move = (ids: string[], templateCode: string): MasterChangeOp[] =>
      ctx.categories
        .filter((c) => ids.includes(c.categoryId))
        .flatMap(productsOf)
        .map((p) => ({ kind: 'product_update' as const, body: { productId: p.productId, templateCode } }))
    return [...move(added, f.code), ...move(removed, ctx.otherTemplateCode)]
  }
  if (f.kind === 'unit' && o.kind === 'unit') {
    const category = ctx.categories.find((c) => c.categoryId === f.categoryId)
    const ops: MasterChangeOp[] = []
    for (const p of category ? productsOf(category) : []) {
      const body: MasterChangeOp['body'] = { productId: p.productId }
      if (f.templateCode !== o.templateCode) body.templateCode = f.templateCode
      const u = f.units.find((x) => x.productId === p.productId)
      const was = o.units.find((x) => x.productId === p.productId)
      if (u && was && (u.unit !== was.unit || JSON.stringify(u.convs) !== JSON.stringify(was.convs))) {
        body.quantity = { unit: u.unit, conversions: u.convs.map((c) => ({ uploadUnit: c.from.trim(), factor: c.k ?? 0 })) }
      }
      if (Object.keys(body).length > 1) ops.push({ kind: 'product_update', body })
    }
    return ops
  }
  if (f.kind === 'sec' && o.kind === 'sec') {
    if (!f.dim || (f.dim === o.dim && !(f.dim === 'kg' && f.basis !== o.basis))) return []
    return [{ kind: 'product_update', body: { productId: f.productId, dim2: f.dim === 'kg' ? { type: 'kg', basis: f.basis } : { type: f.dim } } }]
  }
  if (f.kind === 'band' && o.kind === 'band') {
    if (!f.bands || !o.bands || !f.bandKind || !bandChanged(f.bands, o.bands)) return []
    return [{ kind: 'band_publish', body: { productId: f.productId, dimId: f.dimId, kind: f.bandKind, bands: bandDrafts(f.bands, o.bands) } }]
  }
  if (f.kind === 'brand' && o.kind === 'brand') {
    const aliases = f.aliases.map((a) => a.trim()).filter(Boolean)
    if (!f.id) {
      if (!f.millId) return []
      return [{ kind: 'brand_create', body: { millId: f.millId, name: f.brand.trim(), categoryCodes: [...f.categoryCodes], aliases } }]
    }
    const ops: MasterChangeOp[] = []
    if (!f.fixed && f.millId && f.mill.trim() !== o.mill.trim()) {
      ops.push({ kind: 'mill_update', body: { millId: f.millId, name: f.mill.trim(), ...(f.groupName ? { groupName: f.groupName } : {}) } })
    }
    if (!sameList(aliases, o.aliases) || !sameList(f.categoryCodes, o.categoryCodes)) {
      ops.push({ kind: 'brand_matching', body: { brandId: f.id, categoryCodes: [...f.categoryCodes], aliases } })
    }
    if (f.ownerEnterpriseId && f.basis.trim() && f.basis.trim() !== o.basis.trim()) {
      ops.push({ kind: 'brand_link', body: { brandId: f.id, ownerEnterpriseId: f.ownerEnterpriseId, ownerBasis: f.basis.trim() } })
    }
    return ops
  }
  if (f.kind === 'val' && o.kind === 'val') return valOps(f, o)
  return []
}

/** 表单里改了、但是接口现在表达不了的改动；没有时是空串。有这样的改动就不能保存草稿，免得存下来的和填的不一样 */
export function unsupported(f: EditorForm, o: EditorForm): string {
  if (f.kind === 'tpl' && o.kind === 'tpl' && templateDefinitionChanged(f, o)) return '模板的名称和维度定义的修改还没有接口'
  if (f.kind === 'sec' && o.kind === 'sec' && secCleared(f, o)) return '已经配置的第二维度改回“暂不配置”还没有接口'
  if (f.kind === 'brand' && o.kind === 'brand') {
    if (!f.id && f.mill.trim() && !f.millId) return '这个生产厂家还没有登记，在没有登记的厂家名下新增品牌还没有接口'
    if (f.id && !f.ownerEnterpriseId && f.basis.trim()) return '还没有关联购买主体，归属依据要和关联一起提交'
  }
  if (f.kind === 'val') return valUnsupported(f)
  return ''
}

/* ---- 修改清单的文字（照原型的 edDiff） ---- */

export interface DiffContext {
  categoryName: (categoryId: string) => string
  categoryNameByCode: (code: string) => string
  templateName: (code: string) => string
}

export function editorDiff(f: EditorForm, o: EditorForm, ctx: DiffContext): string[] {
  const a: string[] = []
  if (f.kind === 'tpl' && o.kind === 'tpl') {
    if (f.name !== o.name) a.push(`模板名称：${o.name} → ${f.name}`)
    f.dims.forEach((d, i) => {
      const x = o.dims[i]
      const w = i === 0 ? '第一维度' : '第二维度'
      if (!x) return
      if (d.name !== x.name) a.push(`${w}名称：${x.name} → ${d.name}`)
      if (d.unit !== x.unit) a.push(`${w}单位：${x.unit || '无'} → ${d.unit || '无'}`)
      if (d.required !== x.required) a.push(w + (d.required ? '改为必填' : '改为选填'))
      if (d.note !== x.note) a.push(`${w}说明：${d.note || '（清空）'}`)
    })
    const add = f.categoryIds.filter((c) => !o.categoryIds.includes(c))
    const del = o.categoryIds.filter((c) => !f.categoryIds.includes(c))
    if (add.length) a.push(`归属的大类增加：${add.map(ctx.categoryName).join('、')}`)
    if (del.length) a.push(`归属的大类移出：${del.map(ctx.categoryName).join('、')}（改归“其他品类”模板）`)
  } else if (f.kind === 'unit' && o.kind === 'unit') {
    if (f.templateCode !== o.templateCode) a.push(`${f.categoryName}：统计维度模板 ${ctx.templateName(o.templateCode)} → ${ctx.templateName(f.templateCode)}`)
    f.units.forEach((u, i) => {
      const x = o.units[i]
      if (!x) return
      if (u.unit !== x.unit) a.push(`${u.name}：标准数量单位 ${x.unit} → ${u.unit}`)
      if (convText(u.convs, u.unit) !== convText(x.convs, x.unit)) a.push(`${u.name}：可换算的上传单位改为 ${convText(u.convs, u.unit)}`)
    })
  } else if (f.kind === 'sec' && o.kind === 'sec') {
    if (f.dim !== o.dim) a.push(`${f.target}：第二维度 ${o.dim ? `${DIM2_NAMES[o.dim]}段` : '尚未配置'} → ${f.dim ? `${DIM2_NAMES[f.dim]}段` : '不配置'}`)
    if (f.dim === 'kg' && (f.basis !== o.basis || o.dim !== 'kg')) a.push(`${f.target}：公斤数口径 ${KG_BASIS_NAMES[f.basis]}重量`)
  } else if (f.kind === 'band' && o.kind === 'band') {
    if (f.bands && o.bands && bandChanged(f.bands, o.bands)) {
      const s = bandResult(f.bands, o.bands)
      a.push(`${f.productName} · ${f.dimName}：${f.current.length} 段 → ${s.labels.length} 段（${s.labels.join('、')}）`)
      if (f.bands.mode === 'cut' && o.bands.mode === 'cut') {
        const K = (v: number | null): string => (v === null ? '' : Number(v).toFixed(3))
        const A = o.bands.cuts.map((c) => K(c.v))
        const B = f.bands.cuts.map((c) => K(c.v))
        const add = f.bands.cuts.filter((c) => !A.includes(K(c.v))).map((c) => c.v)
        const del = o.bands.cuts.filter((c) => !B.includes(K(c.v))).map((c) => c.v)
        if (add.length) a.push(`新增分段点：${add.join('、')}`)
        if (del.length) a.push(`删除分段点：${del.join('、')}`)
        if (o.bands.first !== f.bands.first) a.push(`首段起点：${o.bands.first ?? '不设'} → ${f.bands.first ?? '不设'}`)
      }
    }
  } else if (f.kind === 'brand' && o.kind === 'brand') {
    if (!f.id) a.push(`新增品牌：${f.brand.trim() || '（未命名）'}${f.mill.trim() ? `，生产厂家 ${f.mill.trim()}` : ''}`)
    else if (f.mill !== o.mill) a.push(`所属的生产厂家：${o.mill} → ${f.mill}`)
    const add = f.aliases.filter((x) => !o.aliases.includes(x))
    const del = o.aliases.filter((x) => !f.aliases.includes(x))
    if (add.length) a.push(`增加别名：${add.join('、')}`)
    if (del.length) a.push(`删除别名：${del.join('、')}`)
    if (f.categoryCodes.join() !== o.categoryCodes.join()) a.push(`适用的大类：${o.categoryCodes.map(ctx.categoryNameByCode).join('、') || NO_DATA} → ${f.categoryCodes.map(ctx.categoryNameByCode).join('、') || NO_DATA}`)
    if (f.basis !== o.basis && f.basis) a.push(`归属依据：${f.basis}`)
  } else if (f.kind === 'val' && o.kind === 'val') {
    a.push(...valDiff(f, o))
  }
  return a
}

/** 一张变更单的内容摘要拆回一条一条的（保存时是用“；”连起来的） */
export function contentLines(content: string): string[] {
  return content.split('；').map((x) => x.trim()).filter(Boolean)
}

/** 编辑器的表单拼成新建、修改草稿的请求 */
export function editorDraft(f: EditorForm, ops: MasterChangeOp[], diff: string[], ctx: OpsContext): MasterChangeDraftRequest {
  const categoryCode = draftCategoryCode(f, ctx)
  return { ...(categoryCode ? { categoryCode } : {}), target: `${KIND_NAMES[f.kind]} · ${f.target}`, content: diff.join('；'), ops }
}

function draftCategoryCode(f: EditorForm, ctx: OpsContext): string {
  if (f.kind === 'unit') return ctx.categories.find((c) => c.categoryId === f.categoryId)?.categoryCode ?? ''
  if (f.kind === 'sec' || f.kind === 'band' || f.kind === 'val') return ctx.categories.find((c) => c.products.some((p) => p.productId === f.productId))?.categoryCode ?? ''
  return ''
}

/* ---- 草稿的操作填回表单 ---- */

/** 一张变更单是在主数据编辑器的哪一种表单里填的；认不出来（别的弹窗提交的、别的入口建的）是 null */
export type RestoreSource =
  | { kind: 'unit'; categoryId: string }
  | { kind: 'sec'; productId: string }
  | { kind: 'band'; productId: string; dimId: string }
  | { kind: 'brand'; brandId: string }
  | { kind: 'brand-new' }

export function restoreSource(ops: MasterChangeOp[], categories: Category[]): RestoreSource | null {
  if (!ops.length) return null
  const kinds = new Set(ops.map((op) => op.kind))
  const only = (...allowed: MasterChangeOp['kind'][]): boolean => [...kinds].every((k) => allowed.includes(k))
  if (ops.length === 1 && ops[0].kind === 'band_publish' && ops[0].body.productId && ops[0].body.dimId) {
    return { kind: 'band', productId: ops[0].body.productId, dimId: ops[0].body.dimId }
  }
  if (only('product_update')) {
    if (ops.length === 1 && ops[0].body.dim2 && ops[0].body.productId) return { kind: 'sec', productId: ops[0].body.productId }
    if (ops.every((op) => op.body.dim2 === undefined && op.body.depth === undefined && op.body.name === undefined && op.body.status === undefined)) {
      const owners = new Set(ops.map((op) => categories.find((c) => c.products.some((p) => p.productId === op.body.productId))?.categoryId ?? ''))
      const [categoryId] = [...owners]
      if (owners.size === 1 && categoryId) return { kind: 'unit', categoryId }
    }
    return null
  }
  if (ops.length === 1 && ops[0].kind === 'brand_create') return { kind: 'brand-new' }
  if (only('mill_update', 'brand_matching', 'brand_link')) {
    const ids = new Set(ops.filter((op) => op.kind !== 'mill_update').map((op) => op.body.brandId ?? ''))
    const [brandId] = [...ids]
    if (ids.size === 1 && brandId) return { kind: 'brand', brandId }
  }
  return null
}

/** 把草稿里的操作填回表单（表单已经按现行的主数据建好）。填不回去的返回 false */
export function applyOps(f: EditorForm, o: EditorForm, ops: MasterChangeOp[]): boolean {
  if (f.kind === 'unit') {
    for (const op of ops) {
      if (op.body.templateCode) f.templateCode = op.body.templateCode
      const u = f.units.find((x) => x.productId === op.body.productId)
      if (op.body.quantity && u) {
        u.unit = op.body.quantity.unit ?? u.unit
        u.convs = (op.body.quantity.conversions ?? []).map((c) => ({ from: c.uploadUnit, k: c.factor }))
      }
    }
    return true
  }
  if (f.kind === 'sec') {
    const dim2 = ops[0].body.dim2
    if (!dim2 || (dim2.type !== 'kg' && dim2.type !== 'neg_tolerance')) return false
    f.dim = dim2.type
    if (dim2.basis === 'per_meter' || dim2.basis === 'per_piece') f.basis = dim2.basis
    return true
  }
  if (f.kind === 'band' && o.kind === 'band') {
    const bands = ops[0].body.bands
    if (!bands || !f.bands || !o.bands) return false
    if (f.bands.mode === 'group') {
      f.bands.groups = bands.map((b, i) => ({ id: `r${i}`, name: b.name, members: [...(b.members ?? [])] }))
      return true
    }
    const form = f.bands
    const asc = form.desc ? bands.slice().reverse() : bands
    const num = (v: number | undefined): number | null => (v === undefined ? null : Number((v * form.scale).toFixed(6)))
    form.first = num(asc[0]?.lower)
    form.cuts = asc.slice(1).map((b, i) => ({ id: `r${i + 1}`, v: num(b.lower) }))
    form.names = {}
    /* 和自动生成的名称不一样的，是另起的显示名称 */
    const auto = bandResult(form, o.bands).auto
    const ids = [FIRST_ID, ...form.cuts.map((c) => c.id)]
    asc.forEach((b, i) => {
      if (auto[ids[i]] !== b.name) form.names[ids[i]] = b.name
    })
    return true
  }
  if (f.kind === 'brand') {
    for (const op of ops) {
      if (op.kind === 'brand_create') {
        f.brand = op.body.name ?? ''
        f.millId = op.body.millId ?? ''
        f.aliases = [...(op.body.aliases ?? [])]
        f.categoryCodes = [...(op.body.categoryCodes ?? [])]
      } else if (op.kind === 'mill_update') {
        f.mill = op.body.name ?? f.mill
      } else if (op.kind === 'brand_matching') {
        f.aliases = [...(op.body.aliases ?? [])]
        f.categoryCodes = [...(op.body.categoryCodes ?? [])]
      } else if (op.kind === 'brand_link') {
        f.basis = op.body.ownerBasis ?? ''
      }
    }
    return true
  }
  return false
}
