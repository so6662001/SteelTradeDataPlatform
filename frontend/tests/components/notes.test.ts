/* 样本说明条、可见范围说明：对照原型 app.js 的各个分支。 */
import { mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import SampleNote from '@/components/SampleNote.vue'
import ScopeNote from '@/components/ScopeNote.vue'
import { useScopeStore, type ScopeCategory } from '@/stores/scope'
import { makeApp, resetApp, sessionOf, type TestApp } from '../helpers/app'
import { mapLinks, mineHtmlOf, protoHtmlOf } from '../helpers/parity'
import { loadPrototype } from '../helpers/prototype'

const { STP, M } = loadPrototype()

let app: TestApp

beforeEach(async () => {
  app = await makeApp(sessionOf('upstream'), '/upstream/dashboard')
})

afterEach(() => {
  resetApp()
  M.applyScope(null)
})

const plugins = () => ({ global: { plugins: [app.pinia, app.router] } })

describe('SampleNote 样本说明条', () => {
  it('与原型渲染一致：普通、演示看板、带价格口径、换了地区口径', async () => {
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
  })

  it('分地区的数暂不提供期间，销量口径写“全国合计”；传了地区口径也不显示', () => {
    for (const p of [{ date: '2026-11-23', pool: 186 }, { date: '2026-10-31', pool: '50+', region: '买方所在地' }, { date: '2026-11-23', pool: 42, demo: true, price: true, region: '仓库所在地' }]) {
      const w = mount(SampleNote, { props: p, ...plugins() })
      expect(w.text(), JSON.stringify(p)).toContain('销量：销售出库 − 退货，全国合计；库存：日末账面实物库存；吨位取整到 1 吨')
      expect(w.text()).not.toContain('所在地')
      expect(w.findAll('b').map((x) => x.text())).toEqual([p.date, String(p.pool)])
      w.unmount()
    }
  })

  it('数据日期、数据池企业数由页面传入；没传时显示“—”，不显示原型里的示例数字', () => {
    const w = mount(SampleNote, plugins())
    const b = w.findAll('b').map((x) => x.text())
    expect(b.slice(0, 2)).toEqual(['—', '—'])
    expect(w.text()).not.toContain('2026-11-23')
    expect(w.text()).not.toContain('186')
  })

  it('演示看板不给名单入口，提示换成“演示用模拟数据”', () => {
    const demo = mount(SampleNote, { props: { date: '2026-11-23', pool: 186, demo: true }, ...plugins() })
    expect(demo.find('a').exists()).toBe(false)
    expect(demo.find('.warn').text()).toBe('演示用模拟数据，不代表任何真实企业或市场')
    const real = mount(SampleNote, { props: { date: '2026-11-23', pool: 186 }, ...plugins() })
    expect(real.find('.warn').text()).toBe('样本聚合数据，不代表全市场')
    expect(real.find('a').text()).toBe('数据来源企业名单')
  })

  it('价格口径只在 price 时显示', () => {
    const text = (price: boolean): string => mount(SampleNote, { props: { date: '2026-11-23', pool: 186, price }, ...plugins() }).text()
    expect(text(true)).toContain('价格：仅统计已选择上传价格的企业，含税加权均价，修约到 10 元/吨')
    expect(text(false)).not.toContain('价格：')
  })

  it('点名单入口走路由到“数据来源企业名单”', async () => {
    const w = mount(SampleNote, { props: { date: '2026-11-23', pool: 186 }, ...plugins() })
    expect(w.find('a').attributes('href')).toBe('/upstream/pool')
    await w.find('a').trigger('click')
    await vi.waitFor(() => expect(app.router.currentRoute.value.name).toBe('upstream-pool'))
  })
})

describe('ScopeNote 可见范围说明', () => {
  const EFFS: ScopeCategory[][] = [
    [
      { name: '建筑钢材', ok: true, ns: false, n: 96, min: 20, short: 0 },
      { name: '热轧板卷', ok: true, ns: false, n: 61, min: 20, short: 0 },
    ],
    [
      { name: '建筑钢材', ok: true, ns: false, n: 96, min: 20, short: 0 },
      { name: '不锈钢', ok: false, ns: false, n: 12, min: 20, short: 8 },
      { name: '配套辅材', ok: true, ns: true, n: 33, min: 20, short: 0 },
    ],
    [{ name: '配套辅材', ok: false, ns: true, n: 3, min: 20, short: 17 }],
    [],
  ]

  it('与原型渲染一致：全部满足、有的大类有效池不足、非钢材、没有大类；带卡片和不带卡片', async () => {
    for (const eff of EFFS) {
      for (const p of [{}, { plain: true }, { what: '量价视图' }, { what: '导出', plain: true }] as Record<string, unknown>[]) {
        STP.setScope(eff.map((c) => ({ ...c })))
        useScopeStore(app.pinia).setScope(eff)
        const proto = mapLinks(await protoHtmlOf('scope-note', p), 'upstream')
        expect(mineHtmlOf(ScopeNote, p, plugins()), JSON.stringify({ eff, p })).toBe(proto)
      }
    }
  })

  it('有效池不足的大类单独标出还差多少家，并说明暂不提供数据；非钢材大类多一个 ns 类', () => {
    useScopeStore(app.pinia).setScope(EFFS[1])
    const w = mount(ScopeNote, plugins())
    const pills = w.findAll('.unit-pill')
    expect(pills.map((x) => x.text())).toEqual(['建筑钢材', '不锈钢有效池差 8 家', '配套辅材'])
    expect(pills[1].classes()).toContain('off')
    expect(pills[2].classes()).toContain('ns')
    expect(pills[0].classes()).toEqual(['unit-pill'])
    expect(w.find('.sn-t').text()).toContain('标“有效池差 N 家”的大类暂不提供数据。')
  })

  it('没有不足的大类时不出现“有效池差 N 家”的说明', () => {
    useScopeStore(app.pinia).setScope(EFFS[0])
    const w = mount(ScopeNote, plugins())
    expect(w.find('.sn-t').text()).not.toContain('有效池差')
    expect(w.find('.sn-t').text().startsWith('本页只显示贵厂资格品类所在的大类')).toBe(true)
  })

  it('默认带卡片样式，plain 时不带；what 换掉“本页”', () => {
    useScopeStore(app.pinia).setScope(EFFS[0])
    expect(mount(ScopeNote, plugins()).classes()).toEqual(['scope-note', 'card'])
    expect(mount(ScopeNote, { props: { plain: true }, ...plugins() }).classes()).toEqual(['scope-note'])
    expect(mount(ScopeNote, { props: { what: '量价视图' }, ...plugins() }).find('.sn-t').text().startsWith('量价视图只显示')).toBe(true)
  })

  it('范围只来自服务端给的结果：不在结果里的大类不出现', () => {
    useScopeStore(app.pinia).setScope([{ name: '管材', ok: true }])
    const w = mount(ScopeNote, plugins())
    expect(w.findAll('.unit-pill').map((x) => x.text())).toEqual(['管材'])
  })

  it('“申请增加资格品类”走路由到厂家资格认证页', async () => {
    useScopeStore(app.pinia).setScope(EFFS[0])
    const w = mount(ScopeNote, plugins())
    const a = w.find('a.sn-a')
    expect(a.text()).toBe('申请增加资格品类 ›')
    expect(a.attributes('href')).toBe('/upstream/qualification')
    await a.trigger('click')
    await vi.waitFor(() => expect(app.router.currentRoute.value.name).toBe('upstream-qualification'))
  })
})
