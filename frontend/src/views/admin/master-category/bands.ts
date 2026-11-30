/* 分段点编辑器的计算：把接口给的一套分段变成可以编辑的样子，由分段点实时生成各段，并做校验（PV-79、US-O10）。
 * 算法照原型 docs/prototype/admin/master-category.html 的 buildF 和 bandSegs，两处不同：分段点取接口给的上下界，
 * 不从段名里猜数字；还没填的分段点写成“?”，不当成开口的一头。两种编辑方式：
 * - cut：数值段，一行一个分段点。新增分段点是把一段拆成两段，删除是把相邻两段合并，改数值是移动边界；
 * - group：按规格归组的段，没有数值边界，每一段是一组规格。
 * 这里都是不碰页面的纯函数。 */
import type { DimensionProductDim } from '@/api/sdp-biz-api'

/** 变更类型：新旧分段是不是互相嵌套，决定历史数据能不能申请重算 */
export type Nest = 'same' | 'merge' | 'split' | 'none'

export const NEST_TEXT: Record<Nest, string> = {
  same: '只改显示名称，分段点没有变化',
  merge: '只合并相邻段（新旧分段互相嵌套），可以申请重算历史数据',
  split: '只在既有边界内拆分（新旧分段互相嵌套），可以申请重算历史数据',
  none: '移动了边界（新旧分段不嵌套），历史数据不重算，按当时生效的版本展示',
}

export interface CutPoint {
  id: string
  v: number | null
}

export interface BandGroup {
  id: string
  name: string
  members: string[]
}

export interface CutBandForm {
  mode: 'cut'
  /** 首段的起点；null 是不设起点（开口） */
  first: number | null
  /** 分段点，除最小一段以外各段的起点 */
  cuts: CutPoint[]
  /** 另起的显示名称：键是这一段起点的分段点的 id，首段是 FIRST_ID；留空按分段点自动生成 */
  names: Record<string, string>
  unit: string
  /** 分段点保留几位小数 */
  dec: number
  step: number
  /** 自动生成的段名前面的字，如 Φ、DN、理重 */
  prefix: string
  /** 第一维度是一个个规格（不是连续的数值）：自动生成的段名写成“从……至……之前” */
  discrete: boolean
  /** 现行的分段是从大到小排的（如公斤段）：给出的段名顺序跟着倒过来 */
  desc: boolean
  /** 接口里的上下界乘上它是编辑器里的数：按比值的段（公斤段）是 100，别的是 1 */
  scale: number
  /** 现行各段的名称，从小到大 */
  asc: string[]
}

export interface GroupBandForm {
  mode: 'group'
  /** 这个品名的全部规格；没有配置单规格时是空的，按上传的规格文本归组 */
  all: string[]
  groups: BandGroup[]
}

export type BandForm = CutBandForm | GroupBandForm

export const FIRST_ID = '0'

const decimalsOf = (v: number): number => {
  const text = String(Number(v.toFixed(6)))
  const at = text.indexOf('.')
  return at < 0 ? 0 : Math.min(2, text.length - at - 1)
}

/** 把接口给的一套现行分段变成编辑器的初始内容。没有分段的维度返回 null */
export function buildBandForm(dim: DimensionProductDim): BandForm | null {
  const bands = dim.bands.slice().sort((a, b) => a.seq - b.seq)
  if (!bands.length || dim.bandKind === null) return null
  if (dim.bandKind === 'group' || bands.every((b) => b.lower === null && b.upper === null)) {
    const enabled = dim.values.filter((v) => v.status === 'enabled').map((v) => v.code)
    const members = bands.flatMap((b) => b.members)
    return {
      mode: 'group',
      all: enabled.length ? enabled : [...new Set(members)],
      groups: bands.map((b, i) => ({ id: `g${i}`, name: b.name, members: [...b.members] })),
    }
  }
  const scale = dim.bandKind === 'ratio' ? 100 : 1
  const num = (v: number | null): number | null => (v === null ? null : Number((v * scale).toFixed(6)))
  const desc = bands.length > 1 && bands[0].upper === null
  const asc = desc ? bands.slice().reverse() : bands
  const cuts = asc.slice(1).map((b, i) => ({ id: `c${i + 1}`, v: num(b.lower) }))
  const values = [num(asc[0].lower), ...cuts.map((c) => c.v)].filter((v): v is number => v !== null)
  const dec = values.length ? Math.max(...values.map(decimalsOf)) : 0
  const text = asc.map((b) => b.name).join(' ')
  const unit = dim.bandKind === 'ratio' ? '%' : ((text.match(/mm|%|#/) ?? [''])[0] as string)
  const last = values.length ? values[values.length - 1] : 0
  return {
    mode: 'cut',
    first: num(asc[0].lower),
    cuts,
    names: {},
    unit,
    dec,
    step: dec ? 0.5 : unit === 'mm' && last >= 500 ? 50 : 1,
    prefix: (asc[asc.length - 1].name.match(/^[^\d]*/) ?? [''])[0],
    discrete: dim.def.valueSource === 'spec_list',
    desc,
    scale,
    asc: asc.map((b) => b.name),
  }
}

export interface BandCheck {
  t: string
  ok: boolean
  why?: string
}

export interface BandSegment {
  label: string
  /** 留空时自动生成的名称 */
  auto: string
  range: string
  chg: boolean
}

export interface BandResult {
  segs: BandSegment[]
  checks: BandCheck[]
  /** 哪几行要标红：cut 是分段点那几行，group 是各段 */
  bad: boolean[]
  /** 各分段点起的那一段自动生成的名称，键是分段点的 id */
  auto: Record<string, string>
  nest: Nest
  /** 修改后各段的名称，按现行分段的顺序 */
  labels: string[]
}

const key3 = (v: number | null): string => (v === null ? 'x' : Number(v).toFixed(3))

function cutResult(f: CutBandForm, o: CutBandForm): BandResult {
  const fm = (v: number | null): string => (v === null ? '?' : f.dec ? Number(v).toFixed(f.dec) : String(v))
  const cuts = f.cuts.map((c) => c.v)
  const u = f.unit
  const pre = f.prefix
  const bad = cuts.map((v, i) => v === null || (i > 0 && v <= (cuts[i - 1] ?? Number.NEGATIVE_INFINITY)) || (i === 0 && f.first !== null && v <= f.first) || cuts.indexOf(v) !== i)
  const oc = o.cuts.map((c) => c.v)
  const oldKeys = oc.map((v, i) => `${key3(i ? oc[i - 1] : o.first)}~${key3(v)}`).concat([`${key3(oc.length ? oc[oc.length - 1] : o.first)}~x`])
  const oldLabel: Record<string, string> = {}
  oldKeys.forEach((k, i) => {
    oldLabel[k] = o.asc[i]
  })
  /* 段的两头：只有首段可以不设起点、只有末段不设终点。别的地方的 null 是分段点还没填，写成“?”，不当成开口 */
  const ids = [FIRST_ID, ...f.cuts.map((c) => c.id)]
  const lo = [f.first, ...cuts]
  const hi = [...cuts, null]
  const last = ids.length - 1
  const openLo = (i: number): boolean => i === 0 && f.first === null
  const segKey = (i: number): string => `${openLo(i) ? 'x' : lo[i] === null ? '?' : key3(lo[i])}~${i === last ? 'x' : hi[i] === null ? '?' : key3(hi[i])}`
  const label = (i: number): string => {
    const a = lo[i]
    const b = hi[i]
    if (openLo(i)) return `${pre}${fm(b)}${u} 以下`
    if (i === last) return `${pre}${fm(a)}${u} 以上`
    if (f.discrete) return `${pre}${fm(a)} 至 ${pre}${fm(b)} 之前`
    return u === '%' ? `${pre}${fm(a)}%–${fm(b)}%` : `${pre}${fm(a)}–${fm(b)}${u}`
  }
  const auto: Record<string, string> = {}
  const segs = ids.map((id, i): BandSegment => {
    const old = oldLabel[segKey(i)]
    const au = old ?? label(i)
    auto[id] = au
    const own = (f.names[id] ?? '').trim()
    return {
      label: own || au,
      auto: au,
      range: openLo(i) ? `小于 ${fm(hi[i])}` : i === last ? `大于等于 ${fm(lo[i])}` : `大于等于 ${fm(lo[i])}，小于 ${fm(hi[i])}`,
      chg: !old || !!own,
    }
  })
  const labels = segs.map((s) => s.label)
  const dupName = labels.some((l, i) => labels.indexOf(l) !== i)
  const A = oc.map(key3)
  const B = cuts.map(key3)
  const firstSame = key3(o.first) === key3(f.first)
  const inA = B.every((x) => A.includes(x))
  const inB = A.every((x) => B.includes(x))
  const nest: Nest = !firstSame ? 'none' : inA && inB ? 'same' : inA ? 'merge' : inB ? 'split' : 'none'
  const sorted = !bad.some((x) => x)
  return {
    segs,
    bad,
    auto,
    nest,
    labels: f.desc ? labels.slice().reverse() : labels,
    checks: [
      { t: '分段点从小到大排列，没有重复', ok: sorted, why: '标红的行需要修改，或点“按数值排序”' },
      { t: '各段互不重叠', ok: sorted },
      { t: `覆盖全部取值（末段开口${f.first === null ? '，首段开口' : `，首段从 ${fm(f.first)} 起，小于它的数据进入待映射`}）`, ok: true },
      { t: '显示名称不重复', ok: !dupName },
    ],
  }
}

function groupResult(f: GroupBandForm, o: GroupBandForm): BandResult {
  const names = f.groups.map((g) => g.name.trim())
  const dup = names.map((n, i) => !n || names.indexOf(n) !== i)
  const count: Record<string, number> = {}
  f.groups.forEach((g) => g.members.forEach((m) => (count[m] = (count[m] ?? 0) + 1)))
  const lost = f.all.filter((m) => !count[m])
  const multi = f.all.filter((m) => count[m] > 1)
  const key = (gs: BandGroup[]): string[] => gs.map((g) => g.members.slice().sort().join(','))
  const a = key(o.groups)
  const b = key(f.groups)
  const sub = (xs: string[], ys: string[]): boolean => xs.every((x) => ys.some((y) => x.split(',').every((m) => y.split(',').includes(m))))
  const same = a.join('|') === b.join('|')
  const nest: Nest = same ? 'same' : !f.all.length ? (f.groups.length < o.groups.length ? 'merge' : 'none') : sub(a, b) ? 'merge' : sub(b, a) ? 'split' : 'none'
  return {
    segs: f.groups.map((g, i) => ({
      label: g.name || '（未命名）',
      auto: '',
      range: f.all.length ? `${g.members.length} 个规格` : '',
      chg: !o.groups[i] || o.groups[i].name !== g.name || key([o.groups[i]])[0] !== key([g])[0],
    })),
    bad: dup,
    auto: {},
    nest,
    labels: names,
    checks: [
      { t: '各段都有名称，且不重复', ok: !dup.some((x) => x) },
      { t: '每个规格只属于一个段', ok: !multi.length, why: multi.join('、') },
      { t: '覆盖全部规格', ok: !lost.length, why: `未归入任何段：${lost.join('、')}` },
    ],
  }
}

/** 由编辑中的内容生成各段并校验。base 是打开编辑器时的内容（现行版本） */
export function bandResult(form: BandForm, base: BandForm): BandResult {
  if (form.mode === 'cut' && base.mode === 'cut') return cutResult(form, base)
  if (form.mode === 'group' && base.mode === 'group') return groupResult(form, base)
  return { segs: [], checks: [], bad: [], auto: {}, nest: 'same', labels: [] }
}

/** 和现行版本比有没有改动（分段点、起点、显示名称、各段的规格） */
export function bandChanged(form: BandForm, base: BandForm): boolean {
  const result = bandResult(form, base)
  return result.nest !== 'same' || result.segs.some((s) => s.chg)
}

/** 新增一个分段点：放在最后一个分段点后面隔开一段的地方 */
export function nextCut(f: CutBandForm): number {
  const last = f.cuts.length ? (f.cuts[f.cuts.length - 1].v ?? 0) : (f.first ?? 0)
  const gap = f.step * (f.dec ? 3 : f.step >= 50 ? 5 : 10)
  return Number((last + gap).toFixed(f.dec))
}

/** 把规格选进一段时从别的段移出（一个规格只属于一个段） */
export function takeMembers(f: GroupBandForm, group: BandGroup, picked: string[]): void {
  f.groups.forEach((g) => {
    if (g !== group) g.members = g.members.filter((m) => !picked.includes(m))
  })
}

/** 删除一段：它的规格并入上一段（删的是第一段时并入下一段） */
export function dropGroup(f: GroupBandForm, index: number): void {
  if (f.groups.length <= 1) return
  const target = f.groups[index ? index - 1 : 1]
  target.members = [...target.members, ...f.groups[index].members]
  f.groups.splice(index, 1)
}
