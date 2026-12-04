/* 原型留作参考的那一支（GEO.open 为 true，V0.21 “分地区只出到品名”的画法）：样本说明条、维度表下方的说明。
 * 工程里 GEO.open 是写死的 false，这一支在页面上走不到。组件里保留它只为和原型的模板一一对应；
 * 这里只在测试里把两边的常量都换成 true 来对照（原型一边改内存里的对象，工程一边用 vi.mock 换掉模块），
 * 不改原型文件，也不给工程加任何开关。走的确实是 false 的那一支由 geo.test.ts、notes.test.ts、DimTable.test.ts 守住。 */
import { mount } from '@vue/test-utils'
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'
import GeoHold from '@/components/GeoHold.vue'
import SampleNote from '@/components/SampleNote.vue'
import { GEO } from '@/components/geo'
import { makeApp, resetApp, sessionOf, type TestApp } from '../helpers/app'
import { TOTALS, compareAll, mineHtml, useVariant, type Case } from '../helpers/dim-table-cases'
import { mapLinks, mineHtmlOf, protoHtmlOf } from '../helpers/parity'

vi.mock('@/components/geo', async (importOriginal) => {
  const real = await importOriginal<typeof import('@/components/geo')>()
  return { GEO: { ...real.GEO, open: true } }
})

const { STP, M } = useVariant('default')

let app: TestApp

beforeAll(() => {
  STP.GEO.open = true
})

afterAll(() => {
  STP.GEO.open = false
})

beforeEach(async () => {
  app = await makeApp(sessionOf('upstream'), '/upstream/dashboard')
})

afterEach(() => {
  resetApp()
})

const plugins = () => ({ global: { plugins: [app.pinia, app.router] } })

describe('GEO.open 为 true 的那一支（只在测试里替换常量来对照，工程里走不到）', () => {
  it('这个文件里两边的常量都被换成了 true；没换过的模块仍是 false', async () => {
    expect(GEO.open).toBe(true)
    expect(STP.GEO.open).toBe(true)
    const real = await vi.importActual<typeof import('@/components/geo')>('@/components/geo')
    expect(real.GEO.open).toBe(false)
    expect(Object.isFrozen(real.GEO)).toBe(true)
  })

  it('SampleNote 与原型渲染一致：销量口径写按哪个地区', async () => {
    const cases: Record<string, unknown>[] = [
      { date: '2026-11-23', pool: 186 },
      { date: '2026-11-23', pool: 186, demo: true },
      { date: '2026-11-23', pool: 186, price: true },
      { date: '2026-10-31', pool: '50+', region: '买方所在地' },
      { date: '2026-11-23', pool: 42, demo: true, price: true, region: '仓库所在地' },
    ]
    for (const p of cases) {
      const proto = mapLinks(await protoHtmlOf('sample-note', p), 'upstream')
      expect(mineHtmlOf(SampleNote, p, plugins()), JSON.stringify(p)).toBe(proto)
    }
    const w = mount(SampleNote, { props: { date: '2026-10-31', pool: 186, region: '买方所在地' }, ...plugins() })
    expect(w.text()).toContain('销量：销售出库 − 退货，按买方所在地；')
    expect(w.text()).not.toContain('全国合计')
  })

  it('DimTable 与原型渲染一致：表格下方的说明写“放宽地区、时间范围”', async () => {
    const cases: Case[] = []
    for (const name of ['螺纹钢', '热轧卷板', '焊管', 'H 型钢', '角钢', '钢筋连接套筒']) {
      for (const lv of M.dimsOf(name).levels as { k: string }[]) {
        for (const [total, n] of TOTALS) cases.push({ name, total, n, level: lv.k })
      }
    }
    expect(cases.length).toBeGreaterThan(30)
    await compareAll(cases, new Set<string>())
    const notes = cases.map((c) => mineHtml(c)).filter((html) => html.includes('tip-box orange'))
    expect(notes.length).toBeGreaterThan(10)
    for (const html of notes) expect(html).toContain('扩大数据池，或放宽地区、时间范围，')
  }, 120_000)

  it('GeoHold 的说明不随这个常量变化', async () => {
    for (const p of [{}, { what: '地区分布', brief: true, to: '原因见上面。' }] as Record<string, unknown>[]) {
      expect(mineHtmlOf(GeoHold, p, { global: { stubs: { transition: false, 'transition-group': false } } }), JSON.stringify(p)).toBe(await protoHtmlOf('geo-hold', p))
    }
  })
})
