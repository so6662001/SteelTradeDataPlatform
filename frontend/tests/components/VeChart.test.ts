/* 图表组件：对照原型 app.js 的 VeChart（挂载、选项变化、点击、重排、卸载）。
 * jsdom 里没有画布，这里把 ECharts 的 init 换成记录调用的替身，只验证组件怎么用它。 */
import { mount } from '@vue/test-utils'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import VeChart from '@/components/VeChart.vue'
import { normalizeHtml, renderProto } from '../helpers/prototype'

interface FakeChart {
  el: HTMLElement
  setOption: ReturnType<typeof vi.fn>
  on: ReturnType<typeof vi.fn>
  resize: ReturnType<typeof vi.fn>
  dispose: ReturnType<typeof vi.fn>
  handlers: Record<string, (p: unknown) => void>
}

const charts: FakeChart[] = []

function fakeInit(el: HTMLElement): FakeChart {
  const c: FakeChart = {
    el,
    handlers: {},
    setOption: vi.fn(),
    on: vi.fn((name: string, fn: (p: unknown) => void) => {
      c.handlers[name] = fn
    }),
    resize: vi.fn(),
    dispose: vi.fn(),
  }
  charts.push(c)
  return c
}

vi.mock('@/charts/echarts', () => ({ init: (el: HTMLElement) => fakeInit(el), registerMap: vi.fn(), use: vi.fn() }))

class RecordingObserver {
  static all: RecordingObserver[] = []
  observed: Element[] = []
  disconnected = false
  constructor(public cb: () => void) {
    RecordingObserver.all.push(this)
  }
  observe(el: Element): void {
    this.observed.push(el)
  }
  unobserve(): void {}
  disconnect(): void {
    this.disconnected = true
  }
}

beforeEach(() => {
  charts.length = 0
  RecordingObserver.all.length = 0
  vi.stubGlobal('ResizeObserver', RecordingObserver)
})

const option = { series: [{ type: 'line', data: [1, 2, 3] }] }

describe('VeChart 图表', () => {
  it('容器与原型一致：宽 100%，高度默认 300px，可以改', async () => {
    /* 原型的 ve-chart 用全局的 echarts，这里给原型也放一个替身 */
    vi.stubGlobal('echarts', { init: (el: HTMLElement) => fakeInit(el), registerMap: vi.fn() })
    for (const p of [{}, { height: '420px' }, { option, height: '200px' }] as Record<string, unknown>[]) {
      const proto = normalizeHtml((await renderProto('<ve-chart v-bind="p"></ve-chart>', { p })).html)
      const w = mount(VeChart, { props: p })
      expect(normalizeHtml(w.element.outerHTML)).toBe(proto)
      w.unmount()
    }
    expect(mount(VeChart).attributes('style')).toBe('height: 300px; width: 100%;')
  })

  it('挂载时在容器上初始化图表；给了选项就画出来，没给就不画', () => {
    const w = mount(VeChart, { props: { option } })
    expect(charts).toHaveLength(1)
    expect(charts[0].el).toBe(w.element)
    expect(charts[0].setOption).toHaveBeenCalledTimes(1)
    expect(charts[0].setOption).toHaveBeenCalledWith(option)

    mount(VeChart)
    expect(charts).toHaveLength(2)
    expect(charts[1].setOption).not.toHaveBeenCalled()
  })

  it('选项变了就整体替换（不与旧选项合并）；选项变成空的不处理', async () => {
    const w = mount(VeChart, { props: { option } })
    const next = { series: [{ type: 'bar', data: [3, 2, 1] }] }
    await w.setProps({ option: next })
    expect(charts[0].setOption).toHaveBeenCalledTimes(2)
    expect(charts[0].setOption).toHaveBeenLastCalledWith(next, true)
    await w.setProps({ option: undefined })
    expect(charts[0].setOption).toHaveBeenCalledTimes(2)
  })

  it('点图上的元素时触发 chart-click，带上 ECharts 给的参数', () => {
    const w = mount(VeChart, { props: { option } })
    expect(charts[0].on).toHaveBeenCalledWith('click', expect.any(Function))
    const p = { name: '华东', value: 12 }
    charts[0].handlers.click(p)
    expect(w.emitted('chart-click')).toEqual([[p]])
  })

  it('窗口或容器大小变化时重排', () => {
    const w = mount(VeChart, { props: { option } })
    window.dispatchEvent(new Event('resize'))
    expect(charts[0].resize).toHaveBeenCalledTimes(1)
    expect(RecordingObserver.all).toHaveLength(1)
    expect(RecordingObserver.all[0].observed).toEqual([w.element])
    RecordingObserver.all[0].cb()
    expect(charts[0].resize).toHaveBeenCalledTimes(2)
  })

  it('卸载时销毁图表，不再监听窗口和容器', () => {
    const w = mount(VeChart, { props: { option } })
    w.unmount()
    expect(charts[0].dispose).toHaveBeenCalledTimes(1)
    expect(RecordingObserver.all[0].disconnected).toBe(true)
    window.dispatchEvent(new Event('resize'))
    expect(charts[0].resize).not.toHaveBeenCalled()
  })
})
