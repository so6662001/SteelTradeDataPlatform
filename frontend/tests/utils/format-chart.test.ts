/* 工具函数和图表选项辅助：与原型 app.js 里的同名函数逐个输入对照。 */
import { describe, expect, it } from 'vitest'
import { COLORS, axisStyle, baseGrid, chart, tipFmt } from '@/utils/chart'
import { MASK_TIP, band, coverBand, dateStr, fmt, pct } from '@/utils/format'
import { loadPrototype, readSrc } from '../helpers/prototype'

const { STP } = loadPrototype()

describe('展示函数与原型一致', () => {
  it('fmt：千分位、小数位、空值显示“—”', () => {
    const inputs: [unknown, number?][] = [[null], [undefined], [''], [0], [5], [1234], [1234567.891], [1234.5, 1], [1234.567, 2], [-98765.4321, 2], ['86'], ['1234.5', 1], [0.004, 2]]
    for (const [n, d] of inputs) {
      const args = d === undefined ? [n] : [n, d]
      expect((fmt as (...a: unknown[]) => string)(...args), JSON.stringify(args)).toBe(STP.fmt(...args))
    }
    expect(fmt(null)).toBe('—')
    expect(fmt(1234567)).toBe('1,234,567')
  })

  it('pct：正数带“+”，空值显示“—”', () => {
    const inputs: [unknown, number?][] = [[null], [undefined], [0], [2.345], [-2.345], [12, 0], [0.05, 2], [-0.04]]
    for (const [n, d] of inputs) {
      const args = d === undefined ? [n] : [n, d]
      expect((pct as (...a: unknown[]) => string)(...args), JSON.stringify(args)).toBe(STP.pct(...args))
    }
    expect(pct(2.345)).toBe('+2.3%')
    expect(pct(0)).toBe('0.0%')
  })

  it('band：贡献企业数的区间，不足 5 家没有区间', () => {
    for (const n of [null, undefined, 0, 1, 4, 5, 9, 10, 19, 20, 49, 50, 51, 10000]) expect(band(n), String(n)).toBe(STP.band(n))
    expect([4, 5, 9, 10, 19, 20, 49, 50].map((n) => band(n))).toEqual([null, '5–9', '5–9', '10–19', '10–19', '20–49', '20–49', '50+'])
  })

  it('coverBand：价格覆盖率的区间', () => {
    for (const r of [null, undefined, 0, 0.1, 0.299, 0.3, 0.45, 0.6, 0.601, 1]) expect(coverBand(r), String(r)).toBe(STP.coverBand(r))
    expect([0.29, 0.3, 0.6, 0.61].map((r) => coverBand(r))).toEqual(['低于 30%', '30%–60%', '30%–60%', '高于 60%'])
  })

  it('dateStr、MASK_TIP', () => {
    for (const d of [new Date(2026, 10, 24), new Date(2026, 0, 1), new Date(2025, 11, 31, 23, 59)]) expect(dateStr(d)).toBe(STP.dateStr(d))
    expect(MASK_TIP).toBe(STP.MASK_TIP)
  })
})

/** 把选项对象里的函数换成记号，其余原样，便于整体比较 */
function plain(x: unknown): unknown {
  if (typeof x === 'function') return '[函数]'
  if (Array.isArray(x)) return x.map(plain)
  if (x && typeof x === 'object') {
    const o: Record<string, unknown> = {}
    for (const [k, v] of Object.entries(x)) if (v !== undefined) o[k] = plain(v)
    return o
  }
  return x
}

describe('图表选项辅助与原型一致', () => {
  const x = ['11-17', '11-18', '11-19', '11-20', '11-21', '11-22', '11-23']
  const s1 = { name: '销量', data: [120, 132, null, 134, 90, 230, 210] }
  const s2 = { name: '库存', data: [820, 932, 901, 934, 1290, 1330, 1320], yAxisIndex: 1, unit: '吨' }

  it('配色、网格、坐标轴样式', () => {
    expect(COLORS).toEqual(STP.chart.COLORS)
    expect(baseGrid).toEqual(STP.chart.baseGrid)
    expect(axisStyle).toEqual(STP.chart.axisStyle)
  })

  it('折线图：默认、面积、双轴、标线、不带图例、不平滑、自定义网格、混合柱状、点多于 16 个', () => {
    const many = Array.from({ length: 30 }, (_, i) => String(i + 1))
    const cases: Record<string, unknown>[] = [
      { x, series: [s1], unit: '吨' },
      { x, series: [s1, s2], unit: '吨', area: true, yName: '吨', y2: '库存（吨）' },
      { x, series: [s1], marks: [{ x: '11-20', name: '调价' }], legend: false, smooth: false },
      { x, series: [s1], grid: { top: 48, left: 0 } },
      { x, series: [{ ...s1, type: 'bar' }, s2], unit: '吨' },
      { x: many, series: [{ name: '销量', data: many.map((_, i) => i * 3) }] },
    ]
    for (const c of cases) {
      const mine = (chart.line as (a: unknown) => unknown)(c)
      expect(plain(mine), JSON.stringify(c).slice(0, 80)).toEqual(plain(STP.chart.line(c)))
    }
  })

  it('折线图的提示框：单位取所在系列的单位，没有就用统一的单位', () => {
    const args = { x, series: [s1, s2], unit: '件' }
    const ps = [
      { axisValueLabel: '11-19', marker: '●', seriesName: '销量', seriesIndex: 0, value: null },
      { axisValueLabel: '11-19', marker: '●', seriesName: '库存', seriesIndex: 1, value: 901 },
    ]
    const mine = (chart.line(args).tooltip as { formatter: (p: unknown) => string }).formatter(ps)
    expect(mine).toBe(STP.chart.line(args).tooltip.formatter(ps))
    expect(mine).toContain('（样本不足，不予披露）')
    expect(mine).toContain('<b>901</b> 吨')
  })

  it('柱状图：默认、横向、堆叠、多系列的图例、不带图例', () => {
    const cases: Record<string, unknown>[] = [
      { x, series: [s1], unit: '吨' },
      { x, series: [s1], unit: '吨', horizontal: true },
      { x, series: [s1, { name: '退货', data: [1, 2, 3, 4, 5, 6, 7] }], stack: true },
      { x, series: [s1, { name: '退货', data: [1, 2, 3, 4, 5, 6, 7] }], horizontal: true, stack: true, grid: { right: 40 } },
      { x, series: [s1, { name: '退货', data: [1, 2, 3, 4, 5, 6, 7] }], legend: false },
    ]
    for (const c of cases) {
      const mine = (chart.bar as (a: unknown) => unknown)(c)
      expect(plain(mine), JSON.stringify(c).slice(0, 80)).toEqual(plain(STP.chart.bar(c)))
    }
  })

  it('饼图：默认位置和半径、自定义位置和半径，提示框文案', () => {
    const data = [
      { name: '螺纹钢', value: 6800 },
      { name: '盘螺', value: 2000 },
    ]
    for (const c of [{ data, unit: '吨', name: '品名结构' }, { data, center: ['50%', '50%'], radius: ['0%', '60%'] }] as Record<string, unknown>[]) {
      const mine = (chart.pie as (a: unknown) => { tooltip: { formatter: (p: unknown) => string } })(c)
      const proto = STP.chart.pie(c)
      expect(plain(mine)).toEqual(plain(proto))
      const p = { marker: '●', name: '螺纹钢', value: 6800, percent: 77.27 }
      expect(mine.tooltip.formatter(p)).toBe(proto.tooltip.formatter(p))
    }
  })

  it('提示框文案：标题、各系列、数组取值、空值按屏蔽显示、小数、单位是函数', () => {
    const cases: [unknown, unknown][] = [
      ['吨', [{ axisValueLabel: '11-19', marker: '●', seriesName: '销量', value: 1234 }]],
      ['吨', { name: '华东', marker: '●', seriesName: '销量', value: 12.5 }],
      [undefined, [{ name: '华东', marker: '●', seriesName: '销量', value: ['11-19', 88] }]],
      ['吨', [{ name: '华东', marker: '●', seriesName: '销量', value: null }, { name: '华东', marker: '●', seriesName: '库存', value: undefined }]],
      ['吨', [{ name: '华东', marker: '●', seriesName: '销量', value: '-' }, { name: '华东', marker: '●', seriesName: '库存', value: NaN }]],
      ['元/吨', [{ name: '华东', marker: '●', seriesName: '均价', value: 3420.5 }, { name: '华东', marker: '●', seriesName: '涨跌', value: -0.5 }]],
      [(p: { seriesName?: string }) => (p.seriesName === '均价' ? '元/吨' : '吨'), [{ name: 'A', marker: '', seriesName: '均价', value: 10 }, { name: 'A', marker: '', seriesName: '销量', value: 20 }]],
    ]
    for (const [unit, ps] of cases) {
      const mine = (tipFmt as (u: unknown) => (p: unknown) => string)(unit)(ps)
      expect(mine).toBe(STP.chart.tipFmt(unit)(ps))
    }
    expect(tipFmt('吨')([{ name: '华东', marker: '', seriesName: '销量', value: null }])).toBe('<b>华东</b><br>销量：— <span style="color:#999">（样本不足，不予披露）</span>')
  })
})

describe('ECharts 按需引入', () => {
  it('工程里没有任何地方引入整个 echarts', () => {
    const files = import.meta.glob('/src/**/*.{ts,vue}', { query: '?raw', import: 'default', eager: true }) as Record<string, string>
    expect(Object.keys(files).length).toBeGreaterThan(40)
    for (const [file, code] of Object.entries(files)) {
      expect(/from\s+['"]echarts['"]/.test(code), file).toBe(false)
      expect(/import\s+['"]echarts['"]/.test(code), file).toBe(false)
      expect(/from\s+['"]element-plus['"]\s*;?\s*$/m.test(code) && /import\s+ElementPlus\b/.test(code), file).toBe(false)
    }
    const reg = readSrc('src/charts/echarts.ts')
    expect(reg).toContain("from 'echarts/core'")
    expect(reg).toContain("from 'echarts/charts'")
  })
})
