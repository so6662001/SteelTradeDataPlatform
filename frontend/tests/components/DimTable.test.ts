/* 分品类统计维度表：与原型的 dim-table 逐个情形对照（原型现在的配置：管材、板材不分段）。
 * 做法：用原型的模拟数据算出某个品名、某个层级的披露结果（M.dimsOf、M.dimTree），
 * 一边交给原型的 dim-table 渲染，一边作为 dims、tree 交给工程里的 DimTable 渲染，两边的 HTML 必须一样。
 * 分段配置下才有的几种表在 DimTable.banded.test.ts、DimTable.banded-noval.test.ts 里对照。 */
import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import DimTable from '@/components/DimTable.vue'
import type { DimTree } from '@/components/dim-table'
import { TOTALS, baseCases, compareAll, label, mineHtml, treeOf, useVariant, variantCases, type Case } from '../helpers/dim-table-cases'

const { M, STP } = useVariant('default')
const seen = new Set<string>()

describe('DimTable 与原型逐个情形对照：原型现在的配置', () => {
  it('各品名、各披露层级、不同数量规模下渲染结果与原型一致', async () => {
    const cases = baseCases()
    expect(cases.length).toBeGreaterThan(100)
    await compareAll(cases, seen)
  }, 240_000)

  it('紧凑、不带说明、只看一段、可下钻、各种筛选下渲染结果与原型一致', async () => {
    const cases = variantCases()
    expect(cases.length).toBeGreaterThan(200)
    await compareAll(cases, seen)
  }, 240_000)

  it('上面的对照确实走到了这些分支', () => {
    for (const s of ['表:通用', '整个品名上卷', '有合并披露', '有上卷', '两层并存', '分组', '不分组的交叉表', '没有第二维度', '不分段的表头', '非钢材', '行合并', '行上卷', '行不展开', '格子不单独披露']) {
      expect([...seen], '没有走到：' + s).toContain(s)
    }
  })
})

describe('DimTable 的显示规则', () => {
  it('服务端只给贡献企业数的区间、不给家数时，显示结果不变', () => {
    const { band } = STP
    /* 把结果里所有的家数 n 换成区间 band，模拟正式接口的返回 */
    const toBand = (x: unknown): unknown => {
      if (Array.isArray(x)) return x.map(toBand)
      if (x && typeof x === 'object') {
        const o: Record<string, unknown> = {}
        for (const [k, v] of Object.entries(x)) {
          if (k === 'd') continue
          if (k === 'n' && (typeof v === 'number' || v == null)) o.band = band(v)
          else o[k] = toBand(v)
        }
        return o
      }
      return x
    }
    let checked = 0
    for (const name of ['螺纹钢', '热轧卷板', '焊管', 'H 型钢', '角钢', '钢筋连接套筒']) {
      for (const lv of M.dimsOf(name).levels as { k: string }[]) {
        for (const [total, n] of TOTALS) {
          const c: Case = { name, total, n, level: lv.k }
          expect(mineHtml(c, (t) => toBand(t) as DimTree), label(c)).toBe(mineHtml(c))
          checked++
        }
      }
    }
    expect(checked).toBeGreaterThan(30)
    /* 六个品名、各个层级、各种规模，每种渲染两遍：平时 2 到 3 秒，机器忙的时候接近默认的 5 秒上限，所以写明上限 */
  }, 60_000)

  it('分地区的数暂不提供期间，表格下方的说明只写“放宽时间范围”，不提“放宽地区”', () => {
    let orange = 0
    for (const name of ['螺纹钢', '热轧卷板', '焊管', 'H 型钢', '角钢', '钢筋连接套筒']) {
      for (const lv of M.dimsOf(name).levels as { k: string }[]) {
        for (const [total, n] of TOTALS) {
          const c: Case = { name, total, n, level: lv.k }
          const html = mineHtml(c)
          expect(html.includes('放宽地区'), label(c)).toBe(false)
          expect(/地区[、，]?时间范围/.test(html), label(c)).toBe(false)
          if (!html.includes('tip-box orange')) continue
          orange++
          expect(html, label(c)).toMatch(/扩大数据池，或放宽时间范围，可以看到(更多单独列出的格子|更细的层级|更多具体取值)。/)
        }
      }
    }
    expect(orange).toBeGreaterThan(10)
  }, 60_000)

  it('样本不足的格子显示“—”，不显示 0，也不显示空白', () => {
    const c: Case = { name: 'H 型钢', total: 640, n: 9, level: 'x' }
    const { dims, tree } = treeOf(c)
    const w = mount(DimTable, { props: { name: c.name, dims, tree } })
    const masked = w.findAll('.mask-cell')
    expect(masked.length).toBeGreaterThan(0)
    masked.forEach((m) => expect(m.text()).toBe('—'))
    w.unmount()
  })

  it('点可下钻的规格段，触发 drill 事件并带上规格段的名称；不开 drill 时没有下钻链接', async () => {
    const c: Case = { name: '螺纹钢', total: 5210, n: 34, level: 'seg' }
    const { dims, tree } = treeOf(c)
    const w = mount(DimTable, { props: { name: c.name, dims, tree, drill: true } })
    const links = w.findAll('a.drill-link')
    expect(links.length).toBeGreaterThan(0)
    await links[0].trigger('click')
    expect(w.emitted('drill')).toEqual([[links[0].text().replace(/ ›$/, '')]])
    expect(dims.d1.bands).toContain(w.emitted('drill')![0][0])
    w.unmount()

    const w2 = mount(DimTable, { props: { name: c.name, dims, tree } })
    expect(w2.findAll('a.drill-link')).toHaveLength(0)
    w2.unmount()

    /* 没有单规格层级的品名不能下钻 */
    const c3: Case = { name: '盘螺', total: 5210, n: 34, level: 'seg' }
    const t3 = treeOf(c3)
    const w3 = mount(DimTable, { props: { name: c3.name, dims: t3.dims, tree: t3.tree, drill: true } })
    expect(w3.findAll('a.drill-link')).toHaveLength(0)
    w3.unmount()
  })

  it('筛选只收窄展示的行和列，合计不变', () => {
    const c: Case = { name: '螺纹钢', total: 5210, n: 34, level: 'seg' }
    const { dims, tree } = treeOf(c)
    const all = mount(DimTable, { props: { name: c.name, dims, tree } })
    const some = mount(DimTable, { props: { name: c.name, dims, tree, segFilter: [dims.d1.bands![0]] } })
    expect(some.findAll('tbody tr').length).toBeLessThan(all.findAll('tbody tr').length)
    const last = (w: typeof all) => w.findAll('tbody tr').at(-1)!.text()
    expect(last(all)).toBe('螺纹钢合计5,210100%20–49 家')
    expect(last(some)).toBe('螺纹钢合计（全部规格，不随筛选变化）5,210100%20–49 家')
    all.unmount()
    some.unmount()
  })
})
