/* 屏蔽单元格、数值单元格、贡献企业数标签、价格覆盖率标签、指标卡：对照原型 app.js 的各个分支。 */
import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import ContribTag from '@/components/ContribTag.vue'
import CoverTag from '@/components/CoverTag.vue'
import MaskCell from '@/components/MaskCell.vue'
import StatCard from '@/components/StatCard.vue'
import VNum from '@/components/VNum.vue'
import { Coin } from '@element-plus/icons-vue'
import { ElTooltip } from 'element-plus'
import { mineHtmlOf, protoHtmlOf } from '../helpers/parity'
import { ICONS } from '@/utils/icons'
import { loadPrototype, protoHtmlFiles, readProto } from '../helpers/prototype'

const { STP } = loadPrototype()

type Props = Record<string, unknown>

async function sameAsProto(tag: string, comp: Parameters<typeof mineHtmlOf>[0], cases: Props[], slot = ''): Promise<void> {
  expect(cases.length).toBeGreaterThan(0)
  for (const p of cases) {
    const mine = mineHtmlOf(comp, p, slot ? { slots: { default: slot } } : {})
    expect(mine, tag + ' ' + JSON.stringify(p)).toBe(await protoHtmlOf(tag, p, slot))
  }
}

describe('MaskCell 屏蔽单元格', () => {
  it('与原型渲染一致：默认、大号、自定义提示', async () => {
    await sameAsProto('mask-cell', MaskCell, [{}, { lg: true }, { tip: '价格样本不足' }, { tip: '', lg: false }])
  })

  it('显示“—”，不显示 0，也不显示空白；大号多一个 lg 类', () => {
    const cell = mount(MaskCell).find('.mask-cell')
    expect(cell.text()).toBe('—')
    expect(cell.classes()).not.toContain('lg')
    expect(mount(MaskCell, { props: { lg: true } }).find('.mask-cell').classes()).toContain('lg')
  })

  it('提示文字默认是“样本不足，不予披露”（与原型的 MASK_TIP 相同），传了 tip 就用 tip', () => {
    const tipOf = (props: Props): unknown => mount(MaskCell, { props }).findComponent(ElTooltip).props('content')
    expect(tipOf({})).toBe('样本不足，不予披露')
    expect(tipOf({})).toBe(STP.MASK_TIP)
    expect(tipOf({ tip: '价格样本不足' })).toBe('价格样本不足')
    expect(mount(MaskCell).findComponent(ElTooltip).props('placement')).toBe('top')
  })
})

describe('各标签的提示文字与原型一字不差', () => {
  const appJs = readProto('assets/js/app.js')
  const tipOf = (comp: Parameters<typeof mount>[0], props: Props): string => String(mount(comp, { props }).findComponent(ElTooltip).props('content'))

  it('贡献企业数标签', () => {
    const tip = tipOf(ContribTag, { n: 12 })
    expect(tip).toBe('贡献企业数只展示区间，不展示精确家数与企业名称')
    expect(appJs).toContain('content="' + tip + '"')
  })

  it('价格覆盖率标签', () => {
    const tip = tipOf(CoverTag, { r: 0.5 })
    expect(tip).toBe('价格覆盖率 = 有价样本销量 ÷ 全部销量，只展示区间；不披露有价样本的精确销量与金额合计')
    expect(appJs).toContain('content="' + tip + '"')
  })

  it('指标卡的问号提示用传入的 tip', () => {
    expect(tipOf(StatCard, { label: '销量', value: 1, tip: '销售出库减退货' })).toBe('销售出库减退货')
  })
})

describe('VNum 数值单元格', () => {
  it('与原型渲染一致：屏蔽、普通数值、小数位、后缀、带正负号', async () => {
    await sameAsProto('v-num', VNum, [
      {},
      { v: null },
      { v: undefined },
      { v: null, tip: '样本不足，已并入上一级' },
      { v: 0 },
      { v: 1234567 },
      { v: 1234.567, d: 2 },
      { v: 12.3, d: 1, suffix: '%' },
      { v: 5, signed: true },
      { v: -5, signed: true },
      { v: 0, signed: true },
      { v: 3.25, d: 1, suffix: '%', signed: true },
      { v: -3.25, d: 1, suffix: '%', signed: true },
      { v: '' },
      { v: '86' },
    ])
  })

  it('null 和 undefined 是被屏蔽，显示屏蔽单元格；0 是真实的 0，照常显示', () => {
    expect(mount(VNum, { props: { v: null } }).find('.mask-cell').exists()).toBe(true)
    expect(mount(VNum).find('.mask-cell').exists()).toBe(true)
    const zero = mount(VNum, { props: { v: 0 } })
    expect(zero.find('.mask-cell').exists()).toBe(false)
    expect(zero.text()).toBe('0')
    expect(zero.classes()).toEqual(['num'])
  })

  it('带正负号时：正数加“+”和 up 类，负数是 down 类，0 两个都没有；不带正负号时不加类', () => {
    const cls = (props: Props): string[] => mount(VNum, { props }).classes()
    expect(mount(VNum, { props: { v: 5, signed: true } }).text()).toBe('+5')
    expect(cls({ v: 5, signed: true })).toEqual(['num', 'up'])
    expect(mount(VNum, { props: { v: -5, signed: true } }).text()).toBe('-5')
    expect(cls({ v: -5, signed: true })).toEqual(['num', 'down'])
    expect(cls({ v: 0, signed: true })).toEqual(['num'])
    expect(cls({ v: 5 })).toEqual(['num'])
    expect(mount(VNum, { props: { v: 5 } }).text()).toBe('5')
  })
})

describe('ContribTag 贡献企业数标签', () => {
  it('与原型渲染一致：各个区间、不足门槛、直接给区间、带前缀', async () => {
    await sameAsProto('contrib-tag', ContribTag, [
      {},
      { n: null },
      { n: 0 },
      { n: 4 },
      { n: 5 },
      { n: 9 },
      { n: 10 },
      { n: 19 },
      { n: 20 },
      { n: 49 },
      { n: 50 },
      { n: 3200 },
      { band: '5–9' },
      { band: '20–49' },
      { band: '50+', label: '贡献企业 ' },
      { n: 3, band: '10–19' },
      { n: 12, label: '样本 ' },
    ])
  })

  it('只显示区间，不显示精确家数', () => {
    const w = mount(ContribTag, { props: { n: 37 } })
    expect(w.text()).toBe('20–49 家')
    expect(w.text()).not.toContain('37')
  })

  it('不足 5 家或没有数据时显示屏蔽单元格；区间是 5–9 时多一个 b1 类', () => {
    expect(mount(ContribTag, { props: { n: 4 } }).find('.mask-cell').exists()).toBe(true)
    expect(mount(ContribTag).find('.contrib-tag').exists()).toBe(false)
    expect(mount(ContribTag, { props: { n: 7 } }).find('.contrib-tag').classes()).toContain('b1')
    expect(mount(ContribTag, { props: { band: '5–9' } }).find('.contrib-tag').classes()).toContain('b1')
    expect(mount(ContribTag, { props: { n: 12 } }).find('.contrib-tag').classes()).not.toContain('b1')
  })

  it('服务端给了区间就用区间，不再看家数', () => {
    expect(mount(ContribTag, { props: { n: 3, band: '10–19' } }).text()).toBe('10–19 家')
  })
})

describe('CoverTag 价格覆盖率标签', () => {
  it('与原型渲染一致：三个区间的边界、没有数据、直接给区间', async () => {
    await sameAsProto('cover-tag', CoverTag, [
      {},
      { r: null },
      { r: 0 },
      { r: 0.29 },
      { r: 0.3 },
      { r: 0.6 },
      { r: 0.61 },
      { r: 1 },
      { band: '30%–60%' },
      { r: 0.1, band: '高于 60%' },
    ])
  })

  it('只显示区间：低于 30%、30%–60%、高于 60%；没有数据时显示屏蔽单元格', () => {
    const text = (props: Props): string => mount(CoverTag, { props }).text()
    expect(text({ r: 0.2 })).toBe('覆盖率 低于 30%')
    expect(text({ r: 0.45 })).toBe('覆盖率 30%–60%')
    expect(text({ r: 0.9 })).toBe('覆盖率 高于 60%')
    expect(mount(CoverTag).find('.mask-cell').exists()).toBe(true)
    expect(mount(CoverTag).find('.cover-tag').exists()).toBe(false)
  })
})

describe('StatCard 指标卡', () => {
  it('与原型渲染一致：数值、屏蔽、环比同比、提示、图标、备注', async () => {
    await sameAsProto('stat-card', StatCard, [
      { label: '昨日销量', value: 128640, unit: '吨' },
      { label: '昨日销量', value: null, unit: '吨' },
      { label: '昨日销量' },
      { label: '含税均价', value: 3420.5, d: 1, unit: '元/吨' },
      { label: '昨日销量', value: 128640, unit: '吨', mom: 2.35, yoy: -4.1 },
      { label: '昨日销量', value: 128640, unit: '吨', mom: 0, yoy: 0 },
      { label: '昨日销量', value: 128640, unit: '吨', mom: null, yoy: null },
      { label: '昨日销量', value: 128640, unit: '吨', mom: -1.2, momLabel: '较上周' },
      { label: '昨日销量', value: 128640, unit: '吨', yoy: 3 },
      { label: '数据池企业', value: 186, unit: '家', tip: '本厂数据池里的企业数' },
      { label: '数据池企业', value: 186, unit: '家', icon: 'Coin' },
      { label: '数据池企业', value: 186, unit: '家', note: '较上月 +6 家' },
      { label: '数据池企业', value: 186, unit: '家', tip: '说明', icon: 'OfficeBuilding', note: '备注', mom: 1.5, yoy: null },
      { label: '数量', value: 0, unit: '个' },
      { label: '名称', value: '86', unit: '%' },
    ])
  })

  it('与原型渲染一致：页脚里可以放自己的内容', async () => {
    await sameAsProto('stat-card', StatCard, [{ label: '昨日销量', value: 12, unit: '吨' }, { label: '昨日销量', value: null, mom: 1 }], '<em class="extra">自定义内容</em>')
  })

  it('数值为 null 时显示大号屏蔽单元格，不显示单位；数值为 0 时照常显示', () => {
    const masked = mount(StatCard, { props: { label: '销量', value: null, unit: '吨' } })
    expect(masked.find('.value .mask-cell.lg').exists()).toBe(true)
    expect(masked.find('.value .unit').exists()).toBe(false)
    const zero = mount(StatCard, { props: { label: '销量', value: 0, unit: '吨' } })
    expect(zero.find('.value .mask-cell').exists()).toBe(false)
    expect(zero.find('.value').text()).toBe('0吨')
  })

  it('环比、同比：不传不显示，传 null 显示屏蔽单元格，不小于 0 是 up，小于 0 是 down', () => {
    const none = mount(StatCard, { props: { label: '销量', value: 1 } })
    expect(none.find('.foot').text()).toBe('')
    const both = mount(StatCard, { props: { label: '销量', value: 1, mom: 2.35, yoy: -4.1 } })
    const b = both.findAll('.foot b')
    expect(b.map((x) => x.text())).toEqual(['+2.4%', '-4.1%'])
    expect(b.map((x) => x.classes())).toEqual([['up'], ['down']])
    const masked = mount(StatCard, { props: { label: '销量', value: 1, mom: null, yoy: null } })
    expect(masked.findAll('.foot .mask-cell')).toHaveLength(2)
    expect(masked.findAll('.foot b')).toHaveLength(0)
    expect(mount(StatCard, { props: { label: '销量', value: 1, mom: 0 } }).find('.foot b').classes()).toEqual(['up'])
  })

  it('图标既可以给名称也可以给图标组件，渲染结果一样；不认识的名称不显示图标', () => {
    const byName = mineHtmlOf(StatCard, { label: '企业', value: 1, icon: 'Coin' })
    const byComp = mineHtmlOf(StatCard, { label: '企业', value: 1, icon: Coin })
    expect(byComp).toBe(byName)
    expect(byName).toContain('class="ico"')
    expect(mineHtmlOf(StatCard, { label: '企业', value: 1 })).not.toContain('class="ico"')
    expect(mineHtmlOf(StatCard, { label: '企业', value: 1, icon: 'NoSuchIcon' })).not.toContain('class="ico"')
  })
})

describe('指标卡按名称取图标', () => {
  /* 原型里 <stat-card … icon="名称"> 用到的全部图标名称：各页面的 HTML，以及页面共用的脚本里的模板 */
  const sources = [...protoHtmlFiles(), 'assets/js/upstream-board.js', 'assets/js/upstream-directory.js', 'assets/js/app.js']
  const used = Array.from(
    new Set(
      sources.flatMap((file) =>
        Array.from(readProto(file).matchAll(/<stat-card\b[^>]*?\sicon="([^"]+)"/g)).map((m) => m[1]),
      ),
    ),
  ).sort()

  it('原型的指标卡用到的图标名称，工程里都登记了', () => {
    expect(used.length).toBeGreaterThanOrEqual(30)
    expect(used.filter((name) => !ICONS[name])).toEqual([])
  })

  it('登记的图标不多于原型用到的（不把整套图标打进产物）', () => {
    expect(Object.keys(ICONS).sort()).toEqual(used)
  })

  it.each(used.map((name) => [name]))('图标 %s 画出来与原型一致', async (name) => {
    const props = { label: '企业', value: 1, icon: name }
    expect(mineHtmlOf(StatCard, props)).toBe(await protoHtmlOf('stat-card', props))
  })
})
