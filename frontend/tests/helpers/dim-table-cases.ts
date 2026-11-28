/* 维度表对照的公共部分：按原型模拟数据列出要对照的情形，分别用原型和工程里的组件渲染。 */
import { mount } from '@vue/test-utils'
import { expect } from 'vitest'
import DimTable from '@/components/DimTable.vue'
import type { DimSpec, DimTree } from '@/components/dim-table'
import { loadPrototype, normalizeHtml, renderProto, type ProtoVariant } from './prototype'

let M: ReturnType<typeof loadPrototype>['M']

export function useVariant(variant: ProtoVariant): ReturnType<typeof loadPrototype> {
  const p = loadPrototype(variant)
  M = p.M
  return p
}

export const productNames = (): string[] => {
  const out: string[] = []
  M.allCats.forEach((c: { products: { name: string }[] }) => c.products.forEach((p) => out.push(p.name)))
  return out
}

export interface Case {
  name: string
  total: number
  n: number
  level: string
  seed?: string
  pick?: string
  extra?: Record<string, unknown>
}

const protoAttrs = (c: Case): Record<string, unknown> => ({ name: c.name, total: c.total, n: c.n, level: c.level, seed: c.seed ?? '', pick: c.pick ?? '', ...c.extra })

export function treeOf(c: Case): { dims: DimSpec; tree: DimTree } {
  const segOnly = (c.extra?.segOnly as string | undefined) ?? ''
  return {
    dims: M.dimsOf(c.name) as DimSpec,
    tree: M.dimTree(c.name, c.total, c.n, { level: c.level, seed: c.seed ?? '', pick: c.pick || segOnly }) as DimTree,
  }
}

export async function protoHtml(c: Case): Promise<string> {
  const r = await renderProto('<dim-table v-bind="p"></dim-table>', { p: protoAttrs(c) })
  return normalizeHtml(r.html)
}

export function mineHtml(c: Case, patch?: (t: DimTree) => DimTree): string {
  const { dims, tree } = treeOf(c)
  const w = mount(DimTable, { props: { name: c.name, dims, tree: patch ? patch(tree) : tree, ...c.extra } })
  const html = normalizeHtml(w.element.outerHTML)
  w.unmount()
  return html
}

/** 这个情形走的是模板里的哪一种表、哪些分支 */
export function shapeOf(c: Case): string[] {
  const { dims, tree: t } = treeOf(c)
  const kind = t.prodRolled ? '' : t.kind || ''
  const grouped = t.groups.some((g) => g.seg)
  const out: string[] = []
  if (t.colwise && !t.prodRolled) out.push('表:逐列判定')
  else if (kind === 'sv') out.push('表:规格段×取值')
  else out.push('表:通用')
  if (kind) out.push('取值:' + kind)
  if (t.prodRolled) out.push('整个品名上卷')
  if (t.hasOther) out.push('有合并披露')
  if (t.anyRolled) out.push('有上卷')
  if (t.both) out.push('两层并存')
  if (grouped) out.push('分组')
  if (!grouped && t.cols.length) out.push('不分组的交叉表')
  if (!t.cols.length) out.push('没有第二维度')
  if (dims.flat && !kind && t.cols.length > 0 && !grouped) out.push('不分段的表头')
  if (!dims.steel) out.push('非钢材')
  if (t.groups.some((g) => g.rolled)) out.push('整组上卷')
  if (t.groups.some((g) => g.merged)) out.push('整组合并')
  if (t.groups.some((g) => (g.rows || []).some((r) => r.merged))) out.push('行合并')
  if (t.groups.some((g) => (g.rows || []).some((r) => r.state === 'rolled'))) out.push('行上卷')
  if (t.groups.some((g) => (g.rows || []).some((r) => r.state === 'closed'))) out.push('行不展开')
  if (t.groups.some((g) => (g.rows || []).some((r) => r.na))) out.push('行不适用')
  if (t.groups.some((g) => (g.rows || []).some((r) => (r.cells || []).some((x) => x.state !== 'ok')))) out.push('格子不单独披露')
  return out
}

export const TOTALS: [number, number][] = [
  [5210, 34],
  [126000, 320],
  [640, 9],
  [48, 3],
]

export function baseCases(): Case[] {
  const out: Case[] = []
  for (const name of productNames()) {
    const d = M.dimsOf(name)
    for (const lv of d.levels as { k: string; pick?: string }[]) {
      const picks: string[] = lv.pick === 'd1' ? [d.d1.bands[0], d.d1.bands[d.d1.bands.length - 1]] : lv.pick === 'd2' ? [d.d2.bands[0], d.d2.bands[1]] : ['']
      for (const [total, n] of TOTALS) for (const pick of picks) out.push({ name, total, n, level: lv.k, pick })
    }
  }
  return out
}

/** 展示上的各种开关：紧凑、不带说明、只看一段、可下钻、各种筛选 */
export function variantCases(): Case[] {
  const out: Case[] = []
  for (const name of productNames()) {
    const d = M.dimsOf(name)
    const seg0: string = d.d1.bands[0]
    const seg1: string = d.d1.bands[d.d1.bands.length - 1]
    const col0: string | undefined = d.d2 ? d.d2.bands[0] : undefined
    const v1: string[] = d.d1.fine && d.d1.valOpen ? [d.d1.fine[0][0], d.d1.fine[d.d1.fine.length - 1][0]].filter((x) => x) : []
    const v2: string[] = d.d2 && d.d2.vals ? [d.d2.vals[0]?.[0], d.d2.vals[1]?.[0]].filter((x) => x) : []
    for (const lv of d.levels as { k: string; pick?: string }[]) {
      const pick = lv.pick === 'd1' ? seg0 : lv.pick === 'd2' ? (col0 as string) : ''
      const base = { name, total: 5210, n: 34, level: lv.k, pick, seed: 'v' }
      const extras: Record<string, unknown>[] = [
        { compact: true },
        { note: false },
        { metric: '期末库存' },
        { drill: true },
        { segOnly: seg0 },
        { segOnly: seg1, drill: true },
        { segFilter: [seg0] },
        { segFilter: [seg0, seg1], compact: true },
      ]
      if (col0) extras.push({ d2Filter: [col0] }, { d2Filter: [col0], segFilter: [seg1] })
      if (v1.length) extras.push({ v1Filter: v1 }, { v1Filter: [v1[0]], segFilter: [seg0] })
      if (v2.length) extras.push({ v2Filter: v2 }, { v2Filter: [v2[0]], d2Filter: [col0] })
      for (const extra of extras) out.push({ ...base, extra })
    }
  }
  return out
}

export const label = (c: Case): string => [c.name, c.level, c.total + '/' + c.n, c.pick || '', c.extra ? JSON.stringify(c.extra) : ''].filter((x) => x).join(' ')


/** 逐个情形对照，返回走到过的分支 */
export async function compareAll(cases: Case[], seen: Set<string>): Promise<void> {
  for (const c of cases) {
    shapeOf(c).forEach((s) => seen.add(s))
    expect(mineHtml(c), label(c)).toBe(await protoHtml(c))
  }
}
