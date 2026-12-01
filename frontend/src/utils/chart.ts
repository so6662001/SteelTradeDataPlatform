/* 图表选项的辅助函数，照原型 assets/js/app.js 的“图表选项辅助”一节搬运：配色、网格、坐标轴样式、提示框，
 * 以及折线、柱状、饼图三种常用图的选项。返回的是普通对象，交给 VeChart 的 option 属性。 */
import { MASK_TIP, fmt } from './format'

export const COLORS = ['#409eff', '#36cfc9', '#f7b500', '#ff7a45', '#9254de', '#73d13d', '#ff85c0', '#5c6bc0', '#8c9bb0']
export const baseGrid = { left: 8, right: 16, top: 36, bottom: 8, containLabel: true }
export const axisStyle = {
  axisLine: { lineStyle: { color: '#d5dbe3' } },
  axisLabel: { color: '#6b7787' },
  splitLine: { lineStyle: { color: '#eef1f5' } },
}

/** 提示框里的一个数据点（ECharts 回调参数里用到的部分） */
export interface TipParam {
  axisValueLabel?: string
  name?: string
  marker?: string
  seriesName?: string
  seriesIndex?: number
  value?: unknown
  percent?: number
}

type Unit = string | ((p: TipParam) => string | undefined) | undefined

/** 提示框文案。空值按屏蔽显示：“—（样本不足，不予披露）” */
export const tipFmt = (unit?: Unit) => (input: TipParam | TipParam[]): string => {
  const ps = Array.isArray(input) ? input : [input]
  const first = ps[0]
  let s = '<b>' + ((first && (first.axisValueLabel || first.name)) ?? '') + '</b>'
  ps.forEach((p) => {
    const v = Array.isArray(p.value) ? p.value[1] : p.value
    const u = typeof unit === 'function' ? unit(p) : unit || ''
    const masked = v === null || v === undefined || v === '-' || Number.isNaN(v)
    s +=
      '<br>' + (p.marker ?? '') + (p.seriesName ?? '') + '：' +
      (masked
        ? '— <span style="color:#999">（' + MASK_TIP + '）</span>'
        : '<b>' + fmt(v as number, Math.abs(v as number) < 100 && (v as number) % 1 ? 1 : 0) + '</b> ' + u)
  })
  return s
}

type Dict = Record<string, unknown>
export interface SeriesInput extends Dict {
  name?: string
  type?: string
  unit?: string
  data?: unknown[]
}

export interface LineInput {
  x: string[]
  series: SeriesInput[]
  unit?: string
  area?: boolean
  yName?: string
  y2?: string
  smooth?: boolean
  marks?: { x: string; name: string }[]
  legend?: boolean
  grid?: Dict
}

export function line({ x, series, unit, area, yName, y2, smooth = true, marks, legend = true, grid }: LineInput): Dict {
  /* 有标注线时（口径变更、历史数据回补）：标注文字单独占一行，放在坐标轴名称和绘图区之间，
   * 不与两端的坐标轴名称叠在一起（回补生效日每旬一次，最近几次总是落在图的右端） */
  const mk = !!(marks && marks.length)
  const g: Dict = Object.assign({}, baseGrid, grid)
  const gap: Dict = mk ? { nameGap: 31 } : {}
  if (mk) g.top = (g.top as number) + 16
  return {
    color: COLORS,
    grid: g,
    tooltip: {
      trigger: 'axis',
      formatter: tipFmt((p) => (p.seriesIndex != null && series[p.seriesIndex] && series[p.seriesIndex]!.unit) || unit),
    },
    legend: legend ? { top: 0, right: 0, icon: 'roundRect', itemWidth: 12, itemHeight: 4, textStyle: { color: '#6b7787' } } : undefined,
    xAxis: Object.assign({ type: 'category', data: x, boundaryGap: series.some((s) => s.type === 'bar') }, axisStyle, { splitLine: { show: false } }),
    yAxis: [Object.assign({ type: 'value', name: yName, nameTextStyle: { color: '#8a94a3', align: 'left' }, scale: true }, axisStyle, gap) as Dict].concat(
      y2 ? [Object.assign({ type: 'value', name: y2, nameTextStyle: { color: '#8a94a3', align: 'right' }, scale: true }, axisStyle, { splitLine: { show: false } }, gap)] : [],
    ),
    series: series.map((s, i) =>
      Object.assign(
        {
          type: 'line',
          smooth,
          symbol: 'circle',
          symbolSize: 4,
          showSymbol: x.length <= 16,
          connectNulls: false,
          lineStyle: { width: 2 },
          areaStyle: area && i === 0 ? { opacity: 0.08 } : undefined,
          markLine:
            marks && i === 0
              ? {
                  symbol: 'none',
                  silent: false,
                  lineStyle: { color: '#9254de', type: 'dashed' },
                  label: { formatter: '{b}', color: '#7044c4', fontSize: 11 },
                  data: marks.map((m) => ({ xAxis: m.x, name: m.name })),
                }
              : undefined,
        },
        s,
      ),
    ),
  }
}

export interface BarInput {
  x: string[]
  series: SeriesInput[]
  unit?: Unit
  horizontal?: boolean
  stack?: boolean
  legend?: boolean
  grid?: Dict
}

export function bar({ x, series, unit, horizontal, stack, legend = true, grid }: BarInput): Dict {
  const cat: Dict = Object.assign({ type: 'category', data: x }, axisStyle, { splitLine: { show: false } })
  const val: Dict = Object.assign({ type: 'value' }, axisStyle)
  return {
    color: COLORS,
    grid: Object.assign({}, baseGrid, grid),
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' }, formatter: tipFmt(unit) },
    legend: legend && series.length > 1 ? { top: 0, right: 0, icon: 'roundRect', itemWidth: 12, itemHeight: 8, textStyle: { color: '#6b7787' } } : undefined,
    xAxis: horizontal ? val : cat,
    yAxis: horizontal ? Object.assign(cat, { inverse: true }) : val,
    series: series.map((s) =>
      Object.assign(
        {
          type: 'bar',
          barMaxWidth: 22,
          stack: stack ? 'a' : undefined,
          itemStyle: { borderRadius: stack ? 0 : horizontal ? [0, 3, 3, 0] : [3, 3, 0, 0] },
        },
        s,
      ),
    ),
  }
}

export interface PieInput {
  data: { name: string; value: number }[]
  unit?: string
  name?: string
  center?: [string, string]
  radius?: [string, string]
}

export function pie({ data, unit, name, center = ['38%', '52%'], radius = ['48%', '72%'] }: PieInput): Dict {
  return {
    color: COLORS,
    tooltip: {
      trigger: 'item',
      formatter: (p: TipParam) => (p.marker ?? '') + (p.name ?? '') + '<br><b>' + fmt(p.value as number) + '</b> ' + (unit || '') + '（' + p.percent + '%）',
    },
    legend: { orient: 'vertical', right: 0, top: 'middle', icon: 'circle', itemWidth: 8, itemHeight: 8, textStyle: { color: '#4a5568' } },
    series: [{ name, type: 'pie', center, radius, avoidLabelOverlap: true, itemStyle: { borderColor: '#fff', borderWidth: 2 }, label: { show: false }, data }],
  }
}

export const chart = { COLORS, baseGrid, axisStyle, tipFmt, line, bar, pie }
