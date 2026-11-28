// @vitest-environment node
/* 按需引入的 ECharts 确实够用：用工程里注册的那些部分，把图表选项辅助函数生成的折线、柱状、饼图真的画出来。
 * 测试环境里没有画布，测试时另外注册 SVG 渲染器，按服务端渲染的方式输出 SVG 字符串；缺了哪个部分 ECharts 会报错或画不出来。
 * 这个文件不需要页面环境，在 node 环境里跑。 */
import { SVGRenderer } from 'echarts/renderers'
import { describe, expect, it, vi } from 'vitest'
import { init, use } from '@/charts/echarts'
import { chart } from '@/utils/chart'

use([SVGRenderer])

function draw(option: unknown): string {
  const errors: unknown[] = []
  const spy = vi.spyOn(console, 'error').mockImplementation((...a) => void errors.push(a))
  const warn = vi.spyOn(console, 'warn').mockImplementation((...a) => void errors.push(a))
  const c = init(null, null, { renderer: 'svg', ssr: true, width: 600, height: 300 })
  c.setOption(option as Parameters<typeof c.setOption>[0])
  const svg = c.renderToSVGString()
  c.dispose()
  spy.mockRestore()
  warn.mockRestore()
  expect(errors).toEqual([])
  return svg
}

const x = ['11-17', '11-18', '11-19', '11-20', '11-21']

describe('按需引入的 ECharts', () => {
  it('折线图（带面积、双轴、标线、图例）能画出来', () => {
    const svg = draw(
      chart.line({
        x,
        series: [
          { name: '销量', data: [120, 132, null, 134, 90] },
          { name: '库存', data: [820, 932, 901, 934, 1290], yAxisIndex: 1 },
        ],
        unit: '吨',
        area: true,
        yName: '吨',
        y2: '库存',
        marks: [{ x: '11-20', name: '调价' }],
      }),
    )
    expect(svg.startsWith('<svg')).toBe(true)
    expect(svg).toContain('销量')
    expect(svg).toContain('库存')
    expect(svg).toContain('调价')
    expect(svg).toContain('11-17')
  })

  it('柱状图（堆叠、横向）能画出来', () => {
    const svg = draw(chart.bar({ x, series: [{ name: '销量', data: [5, 4, 3, 2, 1] }, { name: '退货', data: [1, 1, 1, 1, 1] }], unit: '吨', stack: true, horizontal: true }))
    expect(svg).toContain('销量')
    expect(svg).toContain('退货')
    expect(svg).toContain('11-21')
  })

  it('饼图能画出来', () => {
    const svg = draw(chart.pie({ data: [{ name: '螺纹钢', value: 68 }, { name: '盘螺', value: 20 }], unit: '吨', name: '品名结构' }))
    expect(svg).toContain('螺纹钢')
    expect(svg).toContain('盘螺')
  })
})
